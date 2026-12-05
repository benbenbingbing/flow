import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import vm from 'node:vm'

const browserSource = readFileSync(new URL('../public/app.js', import.meta.url), 'utf8')
  .replace(/^import FlowEmbed from [^\n]+\n/, '')
const listTarget = 'list:work_order:default'
const formTarget = 'form:example'
const workOrders = {
  entityCode: 'work_order',
  entityName: '工单',
  resources: [
    { target: listTarget, name: '工单列表', surfaceType: 'LIST' },
    { target: formTarget, name: '工单表单', surfaceType: 'FORM' }
  ]
}

/** 最小 DOM 仅驱动真实宿主脚本的事件，不复制宿主的生命周期判断。 */
function createElement() {
  const handlers = new Map()
  return {
    children: [],
    dataset: {},
    value: '',
    disabled: false,
    hidden: false,
    classList: { contains() { return false } },
    addEventListener(type, handler) { handlers.set(type, handler) },
    dispatch(type) { return handlers.get(type)?.() },
    append(...children) {
      if (!this.children.length && children[0]?.value) this.value = children[0].value
      this.children.push(...children)
    },
    prepend(child) { this.children.unshift(child) },
    replaceChildren(...children) { this.children = children; this.value = '' },
    get firstElementChild() { return this.children[0] }
  }
}

/** 加载真实 Demo 前端，并记录后端 Launch 次数和 SDK 调用。 */
async function createBrowserHarness(destroy = async () => {}, query = async () => ({ modes: ['VIEW'] }),
  { catalog = () => [workOrders], selectInitial = true } = {}) {
  const elements = new Map()
  const commands = ['refresh', 'focus', 'theme'].map(command => ({
    ...createElement(), dataset: { command }
  }))
  const mounted = []
  const launchRequests = []
  let launchCount = 0
  const document = {
    querySelector(selector) {
      if (!elements.has(selector)) {
        const element = createElement()
        if (selector === '#form-presentation') element.value = 'seamless'
        elements.set(selector, element)
      }
      return elements.get(selector)
    },
    querySelectorAll() { return commands },
    createElement,
    documentElement: { dataset: {} }
  }
  const context = vm.createContext({
    document,
    window: createElement(),
    FlowEmbed: {
      mount(options) {
        const instance = {
          options,
          refreshCount: 0,
          destroy,
          refresh() { this.refreshCount += 1 },
          focus() {},
          setTheme() {}
        }
        mounted.push(instance)
        return instance
      }
    },
    async fetch(url, options = {}) {
      if (url === '/partner-api/embed-launch') {
        launchRequests.push(JSON.parse(options.body))
      }
      if (url === '/partner-api/embed-form-entry-options') {
        const data = await query(JSON.parse(options.body))
        return { ok: true, async text() { return JSON.stringify(data) } }
      }
      const data = url === '/partner-api/demo-config'
        ? {
            hostOrigin: 'https://localhost:3443',
            embedOrigin: 'https://localhost:8443',
            entities: catalog()
          }
        : { launchId: `launch-${++launchCount}`, launchCode: 'one-time-code', channelId: 'channel-id' }
      return { ok: true, async text() { return JSON.stringify(data) } }
    }
  })
  vm.runInContext(browserSource, context)
  await new Promise(resolve => setImmediate(resolve))
  if (selectInitial) {
    elements.get('#embed-entity').value = workOrders.entityCode
    elements.get('#embed-entity').dispatch('change')
    elements.get('#embed-target').value = listTarget
    elements.get('#embed-target').dispatch('change')
  }
  return {
    commands,
    mounted,
    launchRequests,
    launchCount: () => launchCount,
    element: selector => elements.get(selector),
    launch: () => elements.get('#launch-button').dispatch('click'),
    close: () => elements.get('#destroy-button').dispatch('click')
  }
}

test('先选实体，再显示本实体的资源，刷新后能使用新授权', async () => {
  let entities = [workOrders]
  const browser = await createBrowserHarness(undefined, undefined, { catalog: () => entities, selectInitial: false })
  const entity = browser.element('#embed-entity')
  const target = browser.element('#embed-target')
  assert.equal(entity.value, '')
  assert.equal(target.disabled, true)
  assert.equal(browser.element('#launch-button').disabled, true)

  entity.value = workOrders.entityCode
  entity.dispatch('change')
  assert.deepEqual(target.children.map(option => option.value), ['', listTarget, formTarget])
  target.value = formTarget
  target.dispatch('change')
  const record = browser.element('#record-id')
  record.value = 'old-record'
  record.dispatch('input')

  entities = [workOrders, {
    entityCode: 'invoice', entityName: '发票',
    resources: [{ target: 'form:invoice', name: '发票表单', surfaceType: 'FORM' }]
  }]
  await browser.element('#refresh-catalog-button').dispatch('click')
  assert.deepEqual(entity.children.map(option => option.value), ['', 'work_order', 'invoice'])
  entity.value = 'invoice'
  entity.dispatch('change')
  assert.deepEqual(target.children.map(option => option.value), ['', 'form:invoice'])
  assert.equal(record.value, '')
  assert.equal(browser.element('#launch-button').disabled, true)
  target.value = 'form:invoice'
  target.dispatch('change')
  await browser.launch()
  assert.deepEqual(browser.launchRequests, [{ targetKey: 'form:invoice', mode: 'CREATE' }])
})

test('已有记录只显示 Flow 返回的方式，换记录后忽略迟到的权限响应', async () => {
  let finishFirstQuery
  const browser = await createBrowserHarness(undefined, ({ targetKey, recordId }) => {
    assert.equal(targetKey, formTarget)
    return recordId === 'record-1'
      ? new Promise(resolve => { finishFirstQuery = resolve })
      : Promise.resolve({ modes: ['VIEW', 'APPROVE'] })
  })
  const target = browser.element('#embed-target')
  const record = browser.element('#record-id')
  const mode = browser.element('#entry-mode')
  const query = browser.element('#record-options-button')
  target.value = formTarget
  target.dispatch('change')
  assert.equal(mode.value, 'CREATE')

  record.value = 'record-1'
  record.dispatch('input')
  assert.equal(browser.element('#launch-button').disabled, true)
  const firstQuery = query.dispatch('click')
  record.value = 'record-2'
  record.dispatch('input')
  await query.dispatch('click')
  finishFirstQuery({ modes: ['VIEW', 'EDIT'] })
  await firstQuery
  assert.deepEqual(mode.children.map(option => option.value), ['VIEW', 'APPROVE'])

  mode.value = 'APPROVE'
  await browser.launch()
  assert.deepEqual(browser.launchRequests, [{ targetKey: formTarget, mode: 'APPROVE', recordId: 'record-2' }])
})

test('安全通道 connected 时继续禁用命令，initialized 后才允许宿主刷新', async () => {
  const browser = await createBrowserHarness()
  await browser.launch()
  assert.equal(browser.launchCount(), 1)
  const widget = browser.mounted[0]
  widget.options.onEvent({ type: 'connected' })
  assert.ok(browser.commands.every(command => command.disabled))
  widget.options.onEvent({ type: 'initialized', payload: { viewKey: 'req-list' } })
  assert.ok(browser.commands.every(command => !command.disabled))
  browser.commands[0].dispatch('click')
  assert.equal(widget.refreshCount, 1)
})

test('注销确认在途时不允许额外 Launch，确认成功后才创建下一条', async () => {
  let acknowledgeLogout
  const browser = await createBrowserHarness(() => new Promise(resolve => { acknowledgeLogout = resolve }))
  await browser.launch()
  const reopening = browser.launch()
  await browser.launch()
  assert.equal(browser.launchCount(), 1)
  assert.equal(browser.element('#launch-button').disabled, true)
  assert.equal(browser.element('#entry-mode').disabled, true)
  acknowledgeLogout()
  await reopening
  assert.equal(browser.launchCount(), 2)
  assert.equal(browser.element('#launch-button').disabled, false)
  assert.equal(browser.element('#entry-mode').disabled, false)
})

for (const trigger of ['close', 'launch']) {
  test(`${trigger} 注销未确认时提示用户，主动重开会使用新的 Launch`, async () => {
    const browser = await createBrowserHarness(async () => {
      throw Object.assign(new Error('注销确认超时'), { errorCode: 'FLOW_EMBED_DESTROY_TIMEOUT' })
    })
    await browser.launch()
    await browser[trigger]()
    assert.match(browser.element('#connection-badge').textContent, /注销未确认，可以重新打开/)
    assert.equal(browser.element('#launch-button').disabled, false)
    assert.equal(browser.element('#refresh-catalog-button').disabled, false)
    assert.equal(browser.element('#destroy-button').disabled, true)
    assert.ok(browser.commands.every(command => command.disabled))
    assert.equal(browser.launchCount(), 1)

    await browser.launch()
    assert.equal(browser.launchCount(), 2)
    assert.deepEqual(browser.mounted.map(item => item.options.launchId), ['launch-1', 'launch-2'])
  })
}
