import assert from 'node:assert/strict'
import { readFileSync } from 'node:fs'
import test from 'node:test'
import vm from 'node:vm'

const browserSource = readFileSync(new URL('../public/app.js', import.meta.url), 'utf8')
  .replace(/^import FlowEmbed from [^\n]+\n/, '')
const workOrders = {
  entityCode: 'work_order',
  entityName: '工单',
  lists: [{ listKey: 'main', listName: '工单列表' }, { listKey: 'picker', listName: '选择工单' }]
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
      if (url === '/partner-api/embed-record-entry-options') {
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

test('先选实体，列表可使用默认或指定编码，刷新后能打开新授权实体', async () => {
  let entities = [workOrders]
  const browser = await createBrowserHarness(undefined, undefined, { catalog: () => entities, selectInitial: false })
  const entity = browser.element('#embed-entity')
  const listKey = browser.element('#list-key')
  assert.equal(entity.value, '')
  assert.equal(listKey.disabled, true)
  assert.equal(browser.element('#launch-button').disabled, true)

  entity.value = workOrders.entityCode
  entity.dispatch('change')
  assert.deepEqual(listKey.children.map(option => [option.value, option.textContent]),
    [['', '默认列表'], ['main', '工单列表'], ['picker', '选择工单']])
  await browser.launch()
  listKey.value = 'picker'
  await browser.launch()

  entities = [workOrders, { entityCode: 'invoice', entityName: '发票', lists: [] }]
  await browser.element('#refresh-catalog-button').dispatch('click')
  assert.deepEqual(entity.children.map(option => option.value), ['', 'work_order', 'invoice'])
  entity.value = 'invoice'
  entity.dispatch('change')
  assert.equal(listKey.value, '')
  assert.equal(listKey.disabled, true)
  assert.equal(browser.element('#record-id').value, '')
  const mode = browser.element('#entry-mode')
  assert.equal(mode.value, 'CREATE')
  assert.equal(browser.element('#list-field').hidden, true)
  await browser.launch()
  assert.deepEqual(browser.launchRequests, [
    { entityCode: 'work_order', mode: 'LIST' },
    { entityCode: 'work_order', mode: 'LIST', listKey: 'picker' },
    { entityCode: 'invoice', mode: 'CREATE' }
  ])
})

test('已有记录只显示 Flow 返回的方式，换记录后忽略迟到的权限响应', async () => {
  let finishFirstQuery
  const browser = await createBrowserHarness(undefined, ({ entityCode, recordId }) => {
    assert.equal(entityCode, workOrders.entityCode)
    return recordId === 'record-1'
      ? new Promise(resolve => { finishFirstQuery = resolve })
      : Promise.resolve({ modes: ['VIEW', 'APPROVE'] })
  })
  const record = browser.element('#record-id')
  const mode = browser.element('#entry-mode')
  const query = browser.element('#record-options-button')
  assert.equal(mode.value, 'LIST')

  record.value = 'record-1'
  record.dispatch('input')
  assert.deepEqual(mode.children.map(option => option.value), ['LIST', 'CREATE'])
  const firstQuery = query.dispatch('click')
  record.value = 'record-2'
  record.dispatch('input')
  await query.dispatch('click')
  finishFirstQuery({ modes: ['VIEW', 'EDIT'] })
  await firstQuery
  assert.deepEqual(mode.children.map(option => option.value), ['VIEW', 'APPROVE', 'LIST', 'CREATE'])

  mode.value = 'APPROVE'
  await browser.launch()
  assert.deepEqual(browser.launchRequests, [{ entityCode: workOrders.entityCode, mode: 'APPROVE', recordId: 'record-2' }])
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

test('只有表单的实体查询成功或失败都不提供列表入口', async () => {
  const entity = { ...workOrders, lists: [] }
  const browser = await createBrowserHarness(undefined, ({ recordId }) => {
    if (recordId === 'retry') throw new Error('资源查询暂不可用')
    return { modes: ['APPROVE'] }
  }, { catalog: () => [entity] })
  const record = browser.element('#record-id')
  const modes = () => browser.element('#entry-mode').children.map(option => option.value)
  record.value = 'pending'
  record.dispatch('input')
  await browser.element('#record-options-button').dispatch('click')
  assert.deepEqual(modes(), ['APPROVE', 'CREATE'])

  record.value = 'retry'
  record.dispatch('input')
  await browser.element('#record-options-button').dispatch('click')
  assert.deepEqual(modes(), ['CREATE'])
  assert.equal(browser.element('#list-field').hidden, true)
})

test('已选列表允许传入 JSON 参数，换列表后清空旧参数', async () => {
  const browser = await createBrowserHarness()
  const parameters = browser.element('#list-parameters')
  assert.equal(browser.element('#list-parameter-field').hidden, false)
  parameters.value = '["invalid"]'
  await browser.launch()
  assert.equal(browser.launchCount(), 0)
  assert.match(browser.element('#launch-status').textContent, /JSON 对象/)

  parameters.value = '{"id":"record-1"}'
  await browser.launch()
  assert.deepEqual(browser.launchRequests, [
    { entityCode: 'work_order', mode: 'LIST', parameters: { id: 'record-1' } }
  ])
  browser.element('#list-key').value = 'picker'
  browser.element('#list-key').dispatch('change')
  assert.equal(parameters.value, '')
})
