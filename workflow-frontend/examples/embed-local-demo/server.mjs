import { spawnSync } from 'node:child_process'
import {
  chmodSync,
  existsSync,
  mkdirSync,
  readFileSync,
  statSync
} from 'node:fs'
import http from 'node:http'
import https from 'node:https'
import {
  createCipheriv,
  createHash,
  randomBytes,
  randomUUID,
  timingSafeEqual
} from 'node:crypto'
import path from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'

const demoDirectory = path.dirname(fileURLToPath(import.meta.url))
// npm 工作区位于 workflow-frontend，后端凭据与运行证据仍相对仓库根目录解析。
const frontendRoot = path.resolve(demoDirectory, '../..')
const repositoryRoot = path.resolve(frontendRoot, '..')
const MAX_HOST_REQUEST_BYTES = 16 * 1024
const MAX_FLOW_RESPONSE_BYTES = 2 * 1024 * 1024
const DEFAULT_REQUEST_TIMEOUT_MS = 15_000
const SAFE_RECORD_ID = /^[A-Za-z0-9][A-Za-z0-9_.:-]{0,63}$/
const RECORD_ENTRY_MODES = ['VIEW', 'EDIT', 'APPROVE']
const COORDINATE = /^[A-Za-z0-9_.-]{1,100}$/
const SDK_FILENAMES = new Set(['index.js', 'FlowEmbedWidget.js', 'protocol.js'])
const EMBED_CONTROL_PROXY_PREFIXES = [
  '/embed/v1/launches/',
  '/api/embed/v1/'
]
const EMBED_DELEGATED_DENIED_PREFIXES = [
  '/api/auth/',
  '/api/open/',
  '/api/integration-applications/'
]
const PASSTHROUGH_RESPONSE_HEADERS = new Set([
  'cache-control',
  'content-length',
  'content-security-policy',
  'content-type',
  'idempotent-replay',
  'location',
  'permissions-policy',
  'pragma',
  'referrer-policy',
  'retry-after',
  'x-business-trace-key',
  'x-content-type-options',
  'x-request-id',
  'x-trace-id'
])
const PASSTHROUGH_REQUEST_HEADERS = new Set([
  'accept',
  'accept-language',
  'authorization',
  'content-length',
  'content-type',
  'idempotency-key',
  'user-agent',
  'x-business-trace-key',
  'x-flow-embed-protocol',
  'x-request-id',
  'x-trace-id'
])

export class DemoConfigurationError extends Error {
  constructor(message) {
    super(message)
    this.name = 'DemoConfigurationError'
  }
}

export class FlowRemoteError extends Error {
  constructor(message, { status = 502, errorCode = 'FLOW_DEMO_UPSTREAM_ERROR', traceId } = {}) {
    super(message)
    this.name = 'FlowRemoteError'
    this.status = status
    this.errorCode = errorCode
    this.traceId = traceId
  }
}

function requiredText(value, label) {
  const normalized = String(value || '').trim()
  if (!normalized) throw new DemoConfigurationError(`${label} 未配置`)
  return normalized
}

function exactHttpsOrigin(value, label) {
  let parsed
  try {
    parsed = new URL(requiredText(value, label))
  } catch (cause) {
    if (cause instanceof DemoConfigurationError) throw cause
    throw new DemoConfigurationError(`${label} 必须是完整 HTTPS Origin`)
  }
  if (parsed.protocol !== 'https:'
    || parsed.username || parsed.password
    || parsed.pathname !== '/' || parsed.search || parsed.hash
    || !['localhost', '127.0.0.1'].includes(parsed.hostname)) {
    throw new DemoConfigurationError(`${label} 必须是 localhost/127.0.0.1 的完整 HTTPS Origin`)
  }
  return parsed.origin
}

function flowBaseUrl(value) {
  let parsed
  try {
    parsed = new URL(requiredText(value, 'FLOW_DEMO_FLOW_BASE_URL'))
  } catch (cause) {
    if (cause instanceof DemoConfigurationError) throw cause
    throw new DemoConfigurationError('FLOW_DEMO_FLOW_BASE_URL 格式无效')
  }
  if (!['http:', 'https:'].includes(parsed.protocol)
    || parsed.username || parsed.password
    || parsed.pathname !== '/' || parsed.search || parsed.hash) {
    throw new DemoConfigurationError('FLOW_DEMO_FLOW_BASE_URL 必须是无路径的 HTTP(S) Origin')
  }
  return parsed.origin
}

function resolveConfiguredPath(value, fallback) {
  const configured = String(value || '').trim()
  return path.resolve(repositoryRoot, configured || fallback)
}

export function buildConfig(env = process.env) {
  const hostOrigin = exactHttpsOrigin(
    env.FLOW_DEMO_HOST_ORIGIN || 'https://localhost:3443',
    'FLOW_DEMO_HOST_ORIGIN'
  )
  const embedOrigin = exactHttpsOrigin(
    env.FLOW_DEMO_EMBED_ORIGIN || 'https://localhost:8443',
    'FLOW_DEMO_EMBED_ORIGIN'
  )
  if (hostOrigin === embedOrigin) {
    throw new DemoConfigurationError('宿主 Origin 与 Embed Origin 必须隔离')
  }
  const hostUrl = new URL(hostOrigin)
  const embedUrl = new URL(embedOrigin)
  const bindAddress = String(env.FLOW_DEMO_BIND_ADDRESS || '127.0.0.1').trim()
  if (!['127.0.0.1', '::1'].includes(bindAddress)) {
    throw new DemoConfigurationError('本地示例只允许绑定 127.0.0.1 或 ::1')
  }

  return Object.freeze({
    repositoryRoot,
    demoDirectory,
    bindAddress,
    hostOrigin,
    embedOrigin,
    hostPort: Number(hostUrl.port || 443),
    embedPort: Number(embedUrl.port || 443),
    hostHeader: hostUrl.host,
    embedHeader: embedUrl.host,
    flowBaseUrl: flowBaseUrl(env.FLOW_DEMO_FLOW_BASE_URL || 'http://127.0.0.1:8080'),
    flowCaFile: String(env.FLOW_DEMO_FLOW_CA_FILE || '').trim()
      ? resolveConfiguredPath(env.FLOW_DEMO_FLOW_CA_FILE, '')
      : '',
    applicationId: String(env.FLOW_DEMO_APPLICATION_ID || '').trim(),
    username: String(env.FLOW_DEMO_USERNAME || 'demo').trim(),
    externalUserId: String(env.FLOW_DEMO_EXTERNAL_USER_ID || ''),
    tlsCertificateFile: resolveConfiguredPath(
      env.FLOW_DEMO_TLS_CERT_FILE,
      'workflow-frontend/examples/embed-local-demo/.runtime/localhost-cert.pem'
    ),
    tlsPrivateKeyFile: resolveConfiguredPath(
      env.FLOW_DEMO_TLS_KEY_FILE,
      'workflow-frontend/examples/embed-local-demo/.runtime/localhost-key.pem'
    ),
    embedAssetsRoot: path.resolve(frontendRoot, 'workflow-web/dist/embed-assets'),
    sdkRoot: path.resolve(frontendRoot, 'workflow-web/packages/flow-embed-sdk/src'),
    publicRoot: path.resolve(demoDirectory, 'public'),
    clientId: String(env.FLOW_DEMO_CLIENT_ID || '').trim(),
    clientSecret: String(env.FLOW_DEMO_CLIENT_SECRET || ''),
    identityKey: String(env.FLOW_DEMO_IDENTITY_KEY || ''),
    hostPassword: String(env.FLOW_DEMO_PASSWORD || '')
  })
}

function assertPrivatePermissions(filename, label) {
  const mode = statSync(filename).mode & 0o777
  if ((mode & 0o077) !== 0) {
    throw new DemoConfigurationError(`${label} 权限过宽，请先执行 chmod 600`)
  }
}

/** 配置只在宿主服务端使用，外部用户由本地示例登录账号映射得到。 */
export function loadSecrets(config) {
  const clientId = requiredText(config.clientId, 'FLOW_DEMO_CLIENT_ID')
  const clientSecret = requiredText(config.clientSecret, 'FLOW_DEMO_CLIENT_SECRET')
  const applicationId = requiredText(config.applicationId, 'FLOW_DEMO_APPLICATION_ID')
  requiredText(config.externalUserId, 'FLOW_DEMO_EXTERNAL_USER_ID')
  const identityKey = Buffer.from(config.identityKey, 'base64')
  if (identityKey.length !== 32 || identityKey.toString('base64') !== config.identityKey) {
    throw new DemoConfigurationError('FLOW_DEMO_IDENTITY_KEY 必须是 32 字节密钥的标准 Base64')
  }
  const hostPassword = requiredText(config.hostPassword, 'FLOW_DEMO_PASSWORD')
  return Object.freeze({ clientId, clientSecret, applicationId, identityKey, hostPassword })
}

/** 将已认证宿主用户、目标和来源绑定到一个短效、一次性的 AES-GCM 信封。 */
export function encryptIdentity({ identityKey, applicationId, externalUserId, requestBinding, parentOrigin }) {
  const iv = randomBytes(12)
  const cipher = createCipheriv('aes-256-gcm', identityKey, iv)
  cipher.setAAD(Buffer.from(`flow-embed-identity/2\n${applicationId}`))
  const payload = Buffer.from(JSON.stringify({
    externalUserId, requestBinding, parentOrigin,
    jti: randomUUID(), expiresAt: Math.floor(Date.now() / 1000) + 45
  }))
  return Buffer.concat([iv, cipher.update(payload), cipher.final(), cipher.getAuthTag()]).toString('base64url')
}

function basic(username, password) {
  return `Basic ${Buffer.from(`${username}:${password}`).toString('base64')}`
}

function authenticatedUser(request, config, secrets) {
  const hash = value => createHash('sha256').update(value).digest()
  return timingSafeEqual(hash(request.headers.authorization || ''), hash(basic(config.username, secrets.hostPassword)))
    ? config.externalUserId
    : null
}

/** 浏览器可选择入口模式和记录，人员身份由已认证的宿主请求提供。 */
export function normalizeLaunchIntent(value, allowedEntryModes = ['LIST', 'CREATE', ...RECORD_ENTRY_MODES]) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw new FlowRemoteError('启动参数必须是 JSON 对象', {
      status: 400,
      errorCode: 'FLOW_DEMO_REQUEST_INVALID'
    })
  }
  const allowedKeys = new Set(['mode', 'recordId'])
  if (Object.keys(value).some(key => !allowedKeys.has(key))) {
    throw new FlowRemoteError('启动参数包含未开放字段', {
      status: 400,
      errorCode: 'FLOW_DEMO_REQUEST_INVALID'
    })
  }
  const mode = String(value.mode || '').trim().toUpperCase()
  if (!allowedEntryModes.includes(mode)) {
    throw new FlowRemoteError('未知的打开方式', {
      status: 400,
      errorCode: 'FLOW_DEMO_ENTRY_NOT_ALLOWED'
    })
  }
  const recordIdPresent = Object.prototype.hasOwnProperty.call(value, 'recordId')
  const recordId = typeof value.recordId === 'string' ? value.recordId.trim() : ''
  const existingRecord = RECORD_ENTRY_MODES.includes(mode)
  if (existingRecord && !SAFE_RECORD_ID.test(recordId)) {
    throw new FlowRemoteError('查看、编辑和审批必须提供合法 recordId', {
      status: 400,
      errorCode: 'FLOW_DEMO_RECORD_INVALID'
    })
  }
  if (!existingRecord && recordIdPresent) {
    throw new FlowRemoteError('LIST/CREATE 模式必须省略 recordId', {
      status: 400,
      errorCode: 'FLOW_DEMO_RECORD_FORBIDDEN'
    })
  }
  return Object.freeze({ mode, ...(existingRecord ? { recordId } : {}) })
}

/** 校验宿主请求形状。资源授权由 Flow 在查询记录和签发时实时检查。 */
export function normalizeLaunchRequest(value) {
  if (!value || typeof value !== 'object' || Array.isArray(value)) {
    throw new FlowRemoteError('启动参数必须是 JSON 对象', {
      status: 400,
      errorCode: 'FLOW_DEMO_REQUEST_INVALID'
    })
  }
  const { entityCode, listKey, parameters, ...rawIntent } = value
  if (typeof entityCode !== 'string' || !COORDINATE.test(entityCode)) {
    throw new FlowRemoteError('请选择有效的实体', { status: 400, errorCode: 'FLOW_DEMO_TARGET_INVALID' })
  }
  const intent = normalizeLaunchIntent(rawIntent)
  if (listKey !== undefined && (intent.mode !== 'LIST' || typeof listKey !== 'string' || !COORDINATE.test(listKey))) {
    throw new FlowRemoteError('列表标识只能用于打开列表', { status: 400, errorCode: 'FLOW_DEMO_TARGET_INVALID' })
  }
  // 这里只校验形状。Flow 使用精确的列表发布声明检查参数名、类型和默认值。
  if (parameters !== undefined && (intent.mode !== 'LIST' || !parameters
    || typeof parameters !== 'object' || Array.isArray(parameters) || Object.keys(parameters).length > 32)) {
    throw new FlowRemoteError('列表参数须为最多包含 32 项的 JSON 对象。', {
      status: 400, errorCode: 'FLOW_DEMO_LIST_PARAMETERS_INVALID'
    })
  }
  return Object.freeze({ entityCode, ...intent, ...(listKey === undefined ? {} : { listKey }),
    ...(parameters === undefined ? {} : { parameters }) })
}

function parseJsonBuffer(buffer, label) {
  try {
    return JSON.parse(buffer.toString('utf8'))
  } catch {
    throw new FlowRemoteError(`${label} 返回了非 JSON 响应`, {
      errorCode: 'FLOW_DEMO_UPSTREAM_RESPONSE_INVALID'
    })
  }
}

/** 调用 Flow 的小型 HTTP client：限制超时/响应体，不跟随重定向，也不关闭 TLS 校验。 */
function requestBuffer(url, {
  method,
  headers,
  body,
  timeoutMs = DEFAULT_REQUEST_TIMEOUT_MS,
  ca
}) {
  const transport = url.protocol === 'https:' ? https : http
  return new Promise((resolve, reject) => {
    const request = transport.request(url, {
      method,
      headers,
      ...(ca ? { ca } : {})
    }, response => {
      const chunks = []
      let total = 0
      response.on('data', chunk => {
        total += chunk.length
        if (total > MAX_FLOW_RESPONSE_BYTES) {
          response.destroy(new FlowRemoteError('Flow 响应超过本地示例限制', {
            errorCode: 'FLOW_DEMO_UPSTREAM_RESPONSE_TOO_LARGE'
          }))
          return
        }
        chunks.push(chunk)
      })
      response.on('end', () => resolve({
        status: response.statusCode || 502,
        headers: response.headers,
        body: Buffer.concat(chunks)
      }))
      response.on('error', error => reject(
        error instanceof FlowRemoteError
          ? error
          : new FlowRemoteError('读取 Flow 响应失败', {
              errorCode: 'FLOW_DEMO_UPSTREAM_RESPONSE_FAILED'
            })
      ))
    })
    request.setTimeout(timeoutMs, () => request.destroy(new FlowRemoteError(
      '连接 Flow 超时',
      { status: 504, errorCode: 'FLOW_DEMO_UPSTREAM_TIMEOUT' }
    )))
    request.on('error', error => reject(
      error instanceof FlowRemoteError
        ? error
        : new FlowRemoteError('无法连接 Flow', {
            errorCode: 'FLOW_DEMO_UPSTREAM_UNAVAILABLE'
          })
    ))
    if (body) request.write(body)
    request.end()
  })
}

function loadOptionalCa(config) {
  if (!config.flowCaFile) return undefined
  if (!existsSync(config.flowCaFile)) {
    throw new DemoConfigurationError(`Flow CA 文件不存在：${config.flowCaFile}`)
  }
  return readFileSync(config.flowCaFile)
}

export function validateLaunchDocument(response) {
  const document = parseJsonBuffer(response.body, 'Embed Launch endpoint')
  const data = document?.data
  if (response.status !== 201 || document?.code !== 201 || !data
    || !/^lch_[A-Za-z0-9_-]{16,60}$/.test(String(data.launchId || ''))
    || !/^[A-Za-z0-9_-]{43,128}$/.test(String(data.launchCode || ''))
    || typeof data.channelId !== 'string' || !data.channelId
    || data.protocolVersion !== 'flow-embed/1'
    || !(Date.parse(data.expiresAt) > Date.now())) {
    throw new FlowRemoteError(
      document?.message || `Flow Launch 被拒绝（HTTP ${response.status}）`,
      {
        status: response.status >= 400 && response.status < 500 ? response.status : 502,
        errorCode: document?.errorCode || 'FLOW_DEMO_LAUNCH_REJECTED',
        traceId: document?.traceId
      }
    )
  }
  return data
}

/** 本地 Demo 每次从 Flow 查询当前接入系统的发布目录，机器凭据始终留在宿主后端。 */
export async function loadResourceCatalog(config, secrets) {
  const response = await requestBuffer(new URL('/api/open/v1/embed-account-resources', config.flowBaseUrl), {
    method: 'GET',
    ca: loadOptionalCa(config),
    headers: {
      Accept: 'application/json',
      Authorization: basic(secrets.clientId, secrets.clientSecret),
      'X-Trace-Id': `embed-demo-${randomUUID()}`
    }
  })
  const document = parseJsonBuffer(response.body, 'Embed resource catalog endpoint')
  const entities = document?.data?.entities
  if (response.status !== 200 || document?.code !== 200 || !Array.isArray(entities)
    || !entities.every(entity => entity && typeof entity.entityCode === 'string'
      && COORDINATE.test(entity.entityCode) && typeof entity.entityName === 'string'
      && Array.isArray(entity.lists) && entity.lists.every(list => list && typeof list.listKey === 'string'
        && COORDINATE.test(list.listKey) && typeof list.listName === 'string'))) {
    throw new FlowRemoteError(document?.message || 'Flow 无法读取嵌入资源目录', {
      status: response.status >= 400 && response.status < 500 ? response.status : 502,
      errorCode: document?.errorCode || 'FLOW_DEMO_RESOURCE_CATALOG_FAILED',
      traceId: document?.traceId
    })
  }
  return entities.map(({ entityCode, entityName, lists }) => ({
    entityCode, entityName, lists: lists.map(({ listKey, listName }) => ({ listKey, listName }))
  }))
}

/** 每次宿主调用都用自己的登录用户生成新密文，查询的凭证不会用于签发。 */
function callFlow(config, secrets, externalUserId, intent, route) {
  // 固定换行字段顺序与 Flow 一致，同时绑定记录、动作与可选列表。
  const requestBinding = (intent.mode
    ? ['OPEN', intent.entityCode, intent.mode, intent.recordId || '', intent.listKey || '', '']
    : ['OPTIONS', intent.entityCode, intent.recordId]).join('\n')
  const identityEnvelope = encryptIdentity({
    identityKey: secrets.identityKey, applicationId: secrets.applicationId,
    externalUserId, requestBinding, parentOrigin: config.hostOrigin
  })
  const body = JSON.stringify({
    ...intent, parentOrigin: config.hostOrigin, identityEnvelope
  })
  return requestBuffer(
    new URL(route, config.flowBaseUrl),
    {
      method: 'POST',
      ca: loadOptionalCa(config),
      headers: {
        Accept: 'application/json',
        Authorization: basic(secrets.clientId, secrets.clientSecret),
        'Content-Type': 'application/json;charset=UTF-8',
        'Content-Length': Buffer.byteLength(body),
        'X-Trace-Id': `embed-demo-${randomUUID()}`
      },
      body
    }
  )
}

/** 只把 Flow 已授权的打开方式返回给宿主页面，无须签发 Launch。 */
export async function queryRecordEntryOptions(config, secrets, externalUserId, request) {
  if (!request || typeof request !== 'object' || Array.isArray(request)
    || Object.keys(request).some(key => !['entityCode', 'recordId'].includes(key))) {
    throw new FlowRemoteError('记录查询参数无效', { status: 400, errorCode: 'FLOW_DEMO_REQUEST_INVALID' })
  }
  const { entityCode, recordId } = normalizeLaunchRequest({ ...request, mode: 'VIEW' })
  const response = await callFlow(config, secrets, externalUserId, { entityCode, recordId },
    '/api/open/v1/embed-account-record-entry-options')
  const document = parseJsonBuffer(response.body, 'Embed form entry options endpoint')
  const modes = document?.data?.modes
  if (response.status !== 200 || document?.code !== 200 || !Array.isArray(modes)
    || modes.some(mode => !RECORD_ENTRY_MODES.includes(mode))) {
    throw new FlowRemoteError(document?.message || 'Flow 无法读取记录可用方式', {
      status: response.status >= 400 && response.status < 500 ? response.status : 502,
      errorCode: document?.errorCode || 'FLOW_DEMO_ENTRY_OPTIONS_FAILED',
      traceId: document?.traceId
    })
  }
  return { modes: [...new Set(modes)] }
}

/** 使用接入凭据签发 Launch，只将一次性凭据交给宿主浏览器。 */
export async function createEmbedLaunch(config, secrets, externalUserId, rawIntent) {
  const intent = normalizeLaunchRequest(rawIntent)
  const response = await callFlow(config, secrets, externalUserId, intent, '/api/open/v1/embed-account-launches')
  const launch = validateLaunchDocument(response)
  let returnedOrigin
  try {
    returnedOrigin = new URL(launch.embedUrl).origin
  } catch {
    throw new FlowRemoteError('Flow 返回了无效 embedUrl', {
      errorCode: 'FLOW_DEMO_EMBED_URL_INVALID'
    })
  }
  if (returnedOrigin !== config.embedOrigin
    || launch.embedUrl !== `${config.embedOrigin}/embed/v1/launches/${launch.launchId}`) {
    throw new FlowRemoteError(
      `Flow 返回的 Embed Origin 为 ${returnedOrigin}，预期 ${config.embedOrigin}`,
      { errorCode: 'FLOW_DEMO_EMBED_ORIGIN_MISMATCH' }
    )
  }
  return Object.freeze({
    launchId: launch.launchId,
    embedUrl: launch.embedUrl,
    launchCode: launch.launchCode,
    expiresAt: launch.expiresAt,
    protocolVersion: launch.protocolVersion,
    channelId: launch.channelId,
    targetOrigin: config.embedOrigin
  })
}

/**
 * 为两个 localhost Origin 生成同一张短期开发证书。私钥只写入已忽略目录，
 * 不尝试导入系统信任库，避免示例擅自改变用户机器的安全状态。
 */
function generateDevelopmentCertificate(config) {
  const hasCertificate = existsSync(config.tlsCertificateFile)
  const hasPrivateKey = existsSync(config.tlsPrivateKeyFile)
  if (hasCertificate !== hasPrivateKey) {
    throw new DemoConfigurationError('TLS 证书和私钥必须同时存在或同时缺失')
  }
  if (hasCertificate) return

  mkdirSync(path.dirname(config.tlsCertificateFile), { recursive: true, mode: 0o700 })
  mkdirSync(path.dirname(config.tlsPrivateKeyFile), { recursive: true, mode: 0o700 })
  const result = spawnSync('openssl', [
    'req', '-x509', '-newkey', 'rsa:2048', '-nodes', '-sha256', '-days', '30',
    '-keyout', config.tlsPrivateKeyFile,
    '-out', config.tlsCertificateFile,
    '-subj', '/CN=localhost',
    '-addext', 'subjectAltName=DNS:localhost,IP:127.0.0.1'
  ], { stdio: 'pipe' })
  if (result.status !== 0) {
    throw new DemoConfigurationError('无法生成本地 HTTPS 证书，请确认 openssl 可用')
  }
  chmodSync(config.tlsPrivateKeyFile, 0o600)
  chmodSync(config.tlsCertificateFile, 0o644)
}

function loadTls(config) {
  generateDevelopmentCertificate(config)
  assertPrivatePermissions(config.tlsPrivateKeyFile, '本地 TLS 私钥')
  return {
    cert: readFileSync(config.tlsCertificateFile),
    key: readFileSync(config.tlsPrivateKeyFile)
  }
}

function ensureRuntimeFiles(config) {
  const files = [
    path.join(config.publicRoot, 'index.html'),
    path.join(config.publicRoot, 'app.js'),
    path.join(config.publicRoot, 'styles.css'),
    path.join(config.sdkRoot, 'index.js'),
    path.join(config.sdkRoot, 'FlowEmbedWidget.js'),
    path.join(config.sdkRoot, 'protocol.js')
  ]
  for (const filename of files) {
    if (!existsSync(filename)) throw new DemoConfigurationError(`示例依赖文件不存在：${filename}`)
  }
  for (const filename of ['embed-main.js', 'embed-main.css']) {
    const asset = path.join(config.embedAssetsRoot, filename)
    if (!existsSync(asset)) {
      throw new DemoConfigurationError(
        `Embed 资源不存在：${asset}；请先执行 cd workflow-frontend/workflow-web && npm run build:embed`
      )
    }
  }
}

function readRequestBody(request, maxBytes = MAX_HOST_REQUEST_BYTES) {
  return new Promise((resolve, reject) => {
    const declared = Number(request.headers['content-length'] || 0)
    if (declared > maxBytes) {
      reject(new FlowRemoteError('请求体过大', {
        status: 413,
        errorCode: 'FLOW_DEMO_PAYLOAD_TOO_LARGE'
      }))
      return
    }
    const chunks = []
    let total = 0
    request.on('data', chunk => {
      total += chunk.length
      if (total > maxBytes) {
        request.destroy(new FlowRemoteError('请求体过大', {
          status: 413,
          errorCode: 'FLOW_DEMO_PAYLOAD_TOO_LARGE'
        }))
        return
      }
      chunks.push(chunk)
    })
    request.on('end', () => resolve(Buffer.concat(chunks).toString('utf8')))
    request.on('error', reject)
  })
}

function send(response, status, body, headers = {}) {
  response.writeHead(status, {
    'Cache-Control': 'no-store',
    'X-Content-Type-Options': 'nosniff',
    ...headers
  })
  response.end(body)
}

function sendJson(response, status, value) {
  send(response, status, JSON.stringify(value), {
    'Content-Type': 'application/json;charset=UTF-8'
  })
}

function sendPublicError(response, error) {
  const status = Number(error?.status) >= 400 && Number(error?.status) <= 599
    ? Number(error.status)
    : 500
  sendJson(response, status, {
    code: status,
    message: error?.message || '本地嵌入示例暂不可用',
    errorCode: error?.errorCode || 'FLOW_DEMO_INTERNAL_ERROR',
    data: null,
    traceId: error?.traceId || null
  })
}

function hostSecurityHeaders(config, contentType) {
  return {
    'Content-Type': contentType,
    'Content-Security-Policy': [
      "default-src 'self'",
      "script-src 'self'",
      "style-src 'self' 'unsafe-inline'",
      "img-src 'self' data:",
      "connect-src 'self'",
      `frame-src ${config.embedOrigin}`,
      "object-src 'none'",
      "base-uri 'none'",
      "form-action 'self'",
      "frame-ancestors 'none'"
    ].join('; '),
    'Permissions-Policy': 'camera=(), microphone=(), geolocation=()',
    'Referrer-Policy': 'no-referrer'
  }
}

function serveFile(response, filename, contentType, headers = {}) {
  send(response, 200, readFileSync(filename), {
    'Content-Type': contentType,
    ...headers
  })
}

function hasExpectedHost(request, expected) {
  return String(request.headers.host || '').toLowerCase() === expected.toLowerCase()
}

/**
 * 3443 只暴露第三方宿主页、真实 SDK 源码和同源 Launch BFF；POST 还要求精确 Origin，
 * 浏览器因此无法直接接触 接入凭据或覆盖 Flow 资源坐标。
 */
function createHostHandler(config, secrets) {
  return async (request, response) => {
    if (!hasExpectedHost(request, config.hostHeader)) {
      send(response, 421, 'misdirected request', { 'Content-Type': 'text/plain;charset=UTF-8' })
      return
    }
    const url = new URL(request.url, config.hostOrigin)
    const externalUserId = authenticatedUser(request, config, secrets)
    if (!externalUserId) {
      send(response, 401, '请登录本地 Embed 示例', {
        'WWW-Authenticate': 'Basic realm="Flow Embed Demo", charset="UTF-8"'
      })
      return
    }
    if (request.method === 'GET' && url.pathname === '/') {
      serveFile(
        response,
        path.join(config.publicRoot, 'index.html'),
        'text/html;charset=UTF-8',
        hostSecurityHeaders(config, 'text/html;charset=UTF-8')
      )
      return
    }
    if (request.method === 'GET' && url.pathname === '/app.js') {
      serveFile(
        response,
        path.join(config.publicRoot, 'app.js'),
        'text/javascript;charset=UTF-8',
        hostSecurityHeaders(config, 'text/javascript;charset=UTF-8')
      )
      return
    }
    if (request.method === 'GET' && url.pathname === '/styles.css') {
      serveFile(
        response,
        path.join(config.publicRoot, 'styles.css'),
        'text/css;charset=UTF-8',
        hostSecurityHeaders(config, 'text/css;charset=UTF-8')
      )
      return
    }
    if (request.method === 'GET' && url.pathname.startsWith('/vendor/flow-embed-sdk/')) {
      const filename = path.basename(url.pathname)
      if (!SDK_FILENAMES.has(filename)
        || url.pathname !== `/vendor/flow-embed-sdk/${filename}`) {
        send(response, 404, 'not found', { 'Content-Type': 'text/plain;charset=UTF-8' })
        return
      }
      serveFile(
        response,
        path.join(config.sdkRoot, filename),
        'text/javascript;charset=UTF-8',
        hostSecurityHeaders(config, 'text/javascript;charset=UTF-8')
      )
      return
    }
    if (request.method === 'GET' && url.pathname === '/partner-api/demo-config') {
      try {
        sendJson(response, 200, {
          hostOrigin: config.hostOrigin,
          embedOrigin: config.embedOrigin,
          entities: await loadResourceCatalog(config, secrets)
        })
      } catch (error) {
        sendPublicError(response, error)
      }
      return
    }
    const isRecordOptions = url.pathname === '/partner-api/embed-record-entry-options'
    if (request.method === 'POST' && (url.pathname === '/partner-api/embed-launch' || isRecordOptions)) {
      if (String(request.headers.origin || '') !== config.hostOrigin) {
        sendPublicError(response, new FlowRemoteError('请求 Origin 不受信任', {
          status: 403,
          errorCode: 'FLOW_DEMO_ORIGIN_FORBIDDEN'
        }))
        return
      }
      if (!String(request.headers['content-type'] || '').toLowerCase()
        .startsWith('application/json')) {
        sendPublicError(response, new FlowRemoteError('Content-Type 必须是 application/json', {
          status: 415,
          errorCode: 'FLOW_DEMO_CONTENT_TYPE_INVALID'
        }))
        return
      }
      try {
        const text = await readRequestBody(request)
        let body
        try {
          body = JSON.parse(text)
        } catch {
          throw new FlowRemoteError('请求体不是合法 JSON', {
            status: 400,
            errorCode: 'FLOW_DEMO_REQUEST_INVALID'
          })
        }
        if (isRecordOptions) {
          sendJson(response, 200, await queryRecordEntryOptions(config, secrets, externalUserId, body))
        } else {
          sendJson(response, 201, await createEmbedLaunch(config, secrets, externalUserId, body))
        }
      } catch (error) {
        sendPublicError(response, error)
      }
      return
    }
    send(response, 404, 'not found', { 'Content-Type': 'text/plain;charset=UTF-8' })
  }
}

function filteredHeaders(source, allowed) {
  const result = {}
  for (const [name, value] of Object.entries(source || {})) {
    if (allowed.has(name.toLowerCase()) && value !== undefined) result[name] = value
  }
  return result
}

/**
 * 8443 到 8080 的受限反向代理。请求/响应头均使用白名单，明确丢弃 Cookie、
 * Proxy-Authorization、Set-Cookie 和其他跨边界状态。
 */
function proxyEmbedRequest(config, request, response) {
  const target = new URL(request.url, config.flowBaseUrl)
  const transport = target.protocol === 'https:' ? https : http
  const headers = filteredHeaders(request.headers, PASSTHROUGH_REQUEST_HEADERS)
  headers.host = target.host
  // 浏览器同源 GET 可以不带 Origin，且代理不能转发宿主
  // Origin。因此由隔离 Embed 反代固定注入自身 Origin，Flow 服务端
  // 再与 workflow.embed.publicBaseUrl 做字节级比较。
  headers.origin = config.embedOrigin
  const upstream = transport.request(target, {
    method: request.method,
    headers,
    ...(config.flowCaFile ? { ca: loadOptionalCa(config) } : {})
  }, upstreamResponse => {
    const responseHeaders = filteredHeaders(
      upstreamResponse.headers,
      PASSTHROUGH_RESPONSE_HEADERS
    )
    responseHeaders['cache-control'] ||= 'no-store'
    response.writeHead(upstreamResponse.statusCode || 502, responseHeaders)
    upstreamResponse.pipe(response)
  })
  upstream.setTimeout(DEFAULT_REQUEST_TIMEOUT_MS, () => upstream.destroy(new Error('timeout')))
  upstream.on('error', () => {
    if (response.headersSent) {
      response.destroy()
      return
    }
    sendJson(response, 502, {
      code: 502,
      message: 'Embed 代理无法连接 Flow',
      errorCode: 'FLOW_DEMO_PROXY_UNAVAILABLE',
      data: null,
      traceId: null
    })
  })
  request.on('aborted', () => upstream.destroy())
  request.pipe(upstream)
}

/**
 * 判断独立 Embed Origin 是否可以把请求转发给 Flow。
 *
 * Embed 控制面使用固定前缀；原生表单的数据面则与 Flow 主站共用 `/api/**`，但只有
 * 已携带 opaque Embed Bearer 和协议头的委托请求才能进入代理。真正的端点授权仍由
 * Flow 服务端的声明式 delegated policy 默认拒绝完成，示例代理不再复制一份会随新
 * 组件漂移的逐端点清单，同时也不会转发 Cookie 或普通 Flow 登录会话。
 */
export function isApprovedEmbedProxyRequest(request, pathname) {
  if (EMBED_CONTROL_PROXY_PREFIXES.some(prefix => pathname.startsWith(prefix))) {
    return true
  }
  // Flow 本地主站会把已上传文件暴露在 /uploads/**。原生表单中的图片、
  // 附件预览和下载使用相对 URL，隔离的 8443 Origin 必须保持同一路径；
  // 这里只透传只读静态资源，不开放任意非 API 路由。
  if (pathname.startsWith('/uploads/')) {
    return ['GET', 'HEAD'].includes(String(request.method || 'GET').toUpperCase())
  }
  if (!pathname.startsWith('/api/') || pathname.startsWith('/api/embed/')) {
    return false
  }
  if (EMBED_DELEGATED_DENIED_PREFIXES.some(prefix => pathname.startsWith(prefix))) {
    return false
  }
  const protocol = String(request.headers['x-flow-embed-protocol'] || '')
  const authorization = String(request.headers.authorization || '')
  return protocol === '1'
    && /^Bearer [A-Za-z0-9_-]{43,128}$/.test(authorization)
}

/** 独立 Embed Origin 只开放 Embed 构建资源、控制面及已认证的原生 Flow 委托请求。 */
function createEmbedHandler(config) {
  return (request, response) => {
    if (!hasExpectedHost(request, config.embedHeader)) {
      send(response, 421, 'misdirected request', { 'Content-Type': 'text/plain;charset=UTF-8' })
      return
    }
    const url = new URL(request.url, config.embedOrigin)
    if (request.method === 'GET' && url.pathname.startsWith('/embed-assets/')) {
      // Vite 会生成带哈希的 JS 分包和独立样式，只从 Embed 构建目录读取同层的脚本和样式。
      const filename = url.pathname.slice('/embed-assets/'.length)
      const asset = path.join(config.embedAssetsRoot, filename)
      if (!/^[A-Za-z0-9_-]+\.(?:js|css)$/.test(filename)
        || !statSync(asset, { throwIfNoEntry: false })?.isFile()) {
        send(response, 404, 'not found', { 'Content-Type': 'text/plain;charset=UTF-8' })
        return
      }
      serveFile(
        response,
        asset,
        filename.endsWith('.js')
          ? 'text/javascript;charset=UTF-8'
          : 'text/css;charset=UTF-8'
      )
      return
    }
    if (isApprovedEmbedProxyRequest(request, url.pathname)) {
      proxyEmbedRequest(config, request, response)
      return
    }
    send(response, 404, 'Embed origin only exposes approved runtime routes', {
      'Content-Type': 'text/plain;charset=UTF-8'
    })
  }
}

function listen(server, port, address) {
  return new Promise((resolve, reject) => {
    server.once('error', reject)
    server.listen(port, address, () => {
      server.off('error', reject)
      resolve()
    })
  })
}

export async function startDemo(config = buildConfig(), secrets = loadSecrets(config)) {
  ensureRuntimeFiles(config)
  const tls = loadTls(config)
  const hostServer = https.createServer(tls, createHostHandler(config, secrets))
  const embedServer = https.createServer(tls, createEmbedHandler(config))
  try {
    await listen(hostServer, config.hostPort, config.bindAddress)
    await listen(embedServer, config.embedPort, config.bindAddress)
  } catch (error) {
    hostServer.close()
    embedServer.close()
    throw error
  }
  return Object.freeze({ hostServer, embedServer })
}

/** 准备本地 HTTPS 和 Embed 静态资源。 */
export function setupDemo(config = buildConfig()) {
  ensureRuntimeFiles(config)
  loadTls(config)
  return Object.freeze({
    certificateFile: config.tlsCertificateFile,
    hostOrigin: config.hostOrigin,
    embedOrigin: config.embedOrigin
  })
}

export async function checkDemo(config = buildConfig(), secrets = loadSecrets(config)) {
  ensureRuntimeFiles(config)
  loadTls(config)
  const entities = await loadResourceCatalog(config, secrets)
  return Object.freeze({
    hostOrigin: config.hostOrigin,
    embedOrigin: config.embedOrigin,
    entities
  })
}

async function main() {
  const config = buildConfig()
  if (process.argv.includes('--setup')) {
    const prepared = setupDemo(config)
    console.log(
      `本地 HTTPS 已准备：host=${prepared.hostOrigin}，embed=${prepared.embedOrigin}，`
        + '证书仅保存在示例 .runtime 目录，未写入系统 Keychain。'
    )
    return
  }
  const secrets = loadSecrets(config)
  if (process.argv.includes('--check')) {
    const checked = await checkDemo(config, secrets)
    console.log(
      `配置检查通过：host=${checked.hostOrigin}，embed=${checked.embedOrigin}，`
        + `授权实体 ${checked.entities.length} 个，共 ${checked.entities
          .reduce((count, entity) => count + entity.lists.length, 0)} 个已发布列表`
    )
    return
  }
  const { hostServer, embedServer } = await startDemo(config, secrets)
  console.log(`第三方宿主页：${config.hostOrigin}`)
  console.log(`独立 Embed Origin：${config.embedOrigin}`)
  console.log('机器凭据、Access Token、人员断言和一次性 Launch Code 均不会写入日志。')

  let closing = false
  const close = () => {
    if (closing) return
    closing = true
    hostServer.close()
    embedServer.close()
  }
  process.once('SIGINT', close)
  process.once('SIGTERM', close)
}

const isMain = process.argv[1]
  && pathToFileURL(path.resolve(process.argv[1])).href === import.meta.url
if (isMain) {
  main().catch(error => {
    console.error(`启动失败：${error.message}`)
    process.exitCode = 1
  })
}
