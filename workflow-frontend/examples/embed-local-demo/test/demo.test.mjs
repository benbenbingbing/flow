import assert from 'node:assert/strict'
import { createDecipheriv, randomBytes } from 'node:crypto'
import { readFileSync } from 'node:fs'
import path from 'node:path'
import { fileURLToPath } from 'node:url'
import test from 'node:test'
import {
  buildConfig, DemoConfigurationError, encryptIdentity, FlowRemoteError,
  isApprovedEmbedProxyRequest, normalizeLaunchIntent, normalizeLaunchRequest, validateLaunchDocument
} from '../server.mjs'

const demoDirectory = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..')
const entityCode = 'work_order'

test('示例使用独立的宿主和 Embed Origin', () => {
  const config = buildConfig({})
  assert.equal(config.hostOrigin, 'https://localhost:3443')
  assert.equal(config.embedOrigin, 'https://localhost:8443')
  assert.throws(() => buildConfig({ FLOW_DEMO_HOST_ORIGIN: config.embedOrigin }), DemoConfigurationError)
})

test('宿主校验资源坐标、入口模式和记录 ID', () => {
  assert.deepEqual(normalizeLaunchIntent({ mode: 'CREATE' }), { mode: 'CREATE' })
  assert.deepEqual(normalizeLaunchIntent({ mode: 'VIEW', recordId: 'record-1001' }), {
    mode: 'VIEW', recordId: 'record-1001'
  })
  for (const mode of ['EDIT', 'APPROVE']) {
    assert.deepEqual(normalizeLaunchRequest({ entityCode, mode, recordId: 'record-1001' }),
      { entityCode, mode, recordId: 'record-1001' })
    assert.throws(() => normalizeLaunchIntent({ mode }), FlowRemoteError)
  }
  assert.deepEqual(normalizeLaunchRequest({ entityCode, mode: 'LIST' }), { entityCode, mode: 'LIST' })
  assert.deepEqual(normalizeLaunchRequest({ entityCode, mode: 'LIST', parameters: { id: 'record-1001' } }),
    { entityCode, mode: 'LIST', parameters: { id: 'record-1001' } })
  assert.throws(() => normalizeLaunchRequest({ entityCode, mode: 'LIST', parameters: ['bad'] }), FlowRemoteError)
  assert.deepEqual(normalizeLaunchRequest({ entityCode, mode: 'LIST', listKey: 'picker' }),
    { entityCode, mode: 'LIST', listKey: 'picker' })
  for (const intent of [
    { entityCode, mode: 'CREATE', listKey: 'picker' },
    { entityCode, mode: 'VIEW' },
    { entityCode, mode: 'CREATE', recordId: null },
    { entityCode: 'invalid:coordinate', mode: 'LIST' }
  ]) {
    assert.throws(() => normalizeLaunchRequest(intent), FlowRemoteError)
  }
  for (const field of ['target', 'externalUserId', 'identityEnvelope', 'parentOrigin', 'flowUserId']) {
    assert.throws(() => normalizeLaunchRequest({ entityCode, mode: 'CREATE', [field]: 'override' }),
      FlowRemoteError)
  }
  assert.throws(() => normalizeLaunchRequest({ mode: 'LIST' }), FlowRemoteError)
})

test('后端身份信封可解密，且绑定应用、资源和宿主来源', () => {
  const input = {
    identityKey: randomBytes(32), applicationId: 'app-1', externalUserId: 'employee-1',
    requestBinding: ['OPEN', entityCode, 'LIST', '', 'picker', ''].join('\n'), parentOrigin: 'https://localhost:3443'
  }
  function decrypt(wire, applicationId) {
    const packed = Buffer.from(wire, 'base64url')
    const cipher = createDecipheriv('aes-256-gcm', input.identityKey, packed.subarray(0, 12))
    cipher.setAAD(Buffer.from(`flow-embed-identity/2\n${applicationId}`))
    cipher.setAuthTag(packed.subarray(-16))
    return JSON.parse(Buffer.concat([cipher.update(packed.subarray(12, -16)), cipher.final()]))
  }
  const wire = encryptIdentity(input)
  const proof = decrypt(wire, input.applicationId)
  assert.equal(proof.externalUserId, input.externalUserId)
  assert.equal(proof.requestBinding, input.requestBinding)
  assert.equal(proof.parentOrigin, input.parentOrigin)
  assert.ok(proof.expiresAt > Math.floor(Date.now() / 1000))
  assert.notEqual(proof.jti, decrypt(encryptIdentity(input), input.applicationId).jti)
  assert.throws(() => decrypt(wire, 'different-app'))
})

test('宿主只接受含服务端通道和短效凭据的 Launch', () => {
  const data = { launchId: 'lch_0123456789abcdef', launchCode: 'A'.repeat(43),
    protocolVersion: 'flow-embed/1', channelId: 'flow-channel',
    expiresAt: new Date(Date.now() + 45_000).toISOString() }
  const reply = item => ({ status: 201, body: Buffer.from(JSON.stringify({ code: 201, data: item })) })
  assert.deepEqual(validateLaunchDocument(reply(data)), data)
  assert.throws(() => validateLaunchDocument(reply({ ...data, channelId: null })), FlowRemoteError)
})

test('浏览器只把一次性 Launch 交给 SDK', () => {
  const browser = readFileSync(path.join(demoDirectory, 'public/app.js'), 'utf8')
  const server = readFileSync(path.join(demoDirectory, 'server.mjs'), 'utf8')
  assert.match(browser, /entityCode: entity\.entityCode/)
  assert.match(browser, /channelId: launch\.channelId/)
  assert.doesNotMatch(browser, /localStorage|sessionStorage|identityEnvelope|clientSecret/)
  assert.match(server, /\/api\/open\/v1\/embed-account-launches/)
  for (const statement of server.matchAll(/console\.(?:log|info|debug|warn|error)\(([^\n]*)/g)) {
    assert.doesNotMatch(statement[1], /clientSecret|identityEnvelope|identityKey|launchCode/)
  }
})

test('关闭和重新打开会等待 Session Logout 并阻止并发 Launch', () => {
  const browserSource = readFileSync(path.join(demoDirectory, 'public/app.js'), 'utf8')
  const destroyIndex = browserSource.indexOf('await destroyWidget({ showIdleStatus: false })')
  const launchIndex = browserSource.indexOf("fetch('/partner-api/embed-launch'")

  assert.match(browserSource, /await destroyPromise/)
  assert.match(browserSource, /if \(destroyPromise\) return destroyPromise/)
  assert.match(browserSource, /if \(elements\.launch\.disabled \|\| launchInProgress \|\| destroyPromise\) return/)
  assert.match(browserSource, /async function closeEmbed\(\)[\s\S]*await destroyWidget\(\)/)
  assert.match(
    browserSource,
    /event\.type === 'close\.requested'[\s\S]*void closeEmbed\(\)/
  )
  assert.match(
    browserSource,
    /await destroyWidget\(\{ showIdleStatus: false \}\)[\s\S]*?catch \(error\) \{\s*reportUnconfirmedLogout\(error\)\s*return\s*\}/
  )
  assert.ok(destroyIndex >= 0 && destroyIndex < launchIndex)
  assert.doesNotMatch(browserSource, /logoutSequence|embed-lifecycle/)
})

test('Embed Origin 只代理控制面或携带 opaque 委托身份的原生 Flow API', () => {
  const request = (headers, method = 'GET') => ({ headers, method })
  assert.equal(isApprovedEmbedProxyRequest(request({}), '/embed/v1/launches/lch_1'), true)
  assert.equal(isApprovedEmbedProxyRequest(request({}), '/api/embed/v1/runtime/bootstrap'), true)
  assert.equal(isApprovedEmbedProxyRequest(request({}), '/api/entity/code/ZDWREQ'), false)
  assert.equal(isApprovedEmbedProxyRequest(request({}), '/uploads/example.png'), true)
  assert.equal(isApprovedEmbedProxyRequest(request({}, 'POST'), '/uploads/example.png'), false)
  assert.equal(isApprovedEmbedProxyRequest(request({
    authorization: `Bearer ${'a'.repeat(43)}`,
    'x-flow-embed-protocol': '1'
  }), '/api/entity/code/ZDWREQ'), true)
  for (const controlPath of [
    '/api/auth/current',
    '/api/open/v1/embed-account-launches',
    '/api/open/v1/embed-account-record-entry-options',
    '/api/open/v1/embed-account-resources',
    '/api/integration-applications/app-1/credentials/rotate'
  ]) {
    assert.equal(isApprovedEmbedProxyRequest(request({
      authorization: `Bearer ${'a'.repeat(43)}`,
      'x-flow-embed-protocol': '1'
    }), controlPath), false)
  }
  assert.equal(isApprovedEmbedProxyRequest(request({
    authorization: 'Bearer normal jwt with spaces',
    'x-flow-embed-protocol': '1'
  }), '/api/entity/code/ZDWREQ'), false)
  assert.equal(isApprovedEmbedProxyRequest(request({
    authorization: `Bearer ${'a'.repeat(43)}`
  }), '/api/entity/code/ZDWREQ'), false)
  assert.equal(isApprovedEmbedProxyRequest(request({
    authorization: `Bearer ${'a'.repeat(43)}`,
    'x-flow-embed-protocol': '1'
  }), '/oauth2/token'), false)
})
