import FlowEmbed from '/vendor/flow-embed-sdk/index.js'

const elements = {
  hostOrigin: document.querySelector('#host-origin'),
  embedOrigin: document.querySelector('#embed-origin'),
  catalogSummary: document.querySelector('#catalog-summary'),
  catalogStatus: document.querySelector('#catalog-status'),
  refreshCatalog: document.querySelector('#refresh-catalog-button'),
  runtimeViewKey: document.querySelector('#runtime-view-key'),
  entity: document.querySelector('#embed-entity'),
  listField: document.querySelector('#list-field'),
  listKey: document.querySelector('#list-key'),
  listParameterField: document.querySelector('#list-parameter-field'),
  listParameters: document.querySelector('#list-parameters'),
  launchStatus: document.querySelector('#launch-status'),
  mode: document.querySelector('#entry-mode'),
  recordField: document.querySelector('#record-field'),
  recordId: document.querySelector('#record-id'),
  recordOptions: document.querySelector('#record-options-button'),
  recordStatus: document.querySelector('#record-options-status'),
  launch: document.querySelector('#launch-button'),
  destroy: document.querySelector('#destroy-button'),
  badge: document.querySelector('#connection-badge'),
  empty: document.querySelector('#embed-empty'),
  container: document.querySelector('#flow-embed-container'),
  eventLog: document.querySelector('#event-log'),
  commands: [...document.querySelectorAll('[data-command]')]
}

let config
let catalogLoading = false
let widget
let destroyPromise
let launchInProgress = false
let darkTheme = false
let recordQueryVersion = 0
let loadingRecordOptions = false

const modeLabels = {
  CREATE: '新建表单',
  VIEW: '查看记录',
  EDIT: '编辑记录',
  APPROVE: '审批待办',
  LIST: '列表'
}

function setStatus(text, kind = 'idle') {
  elements.badge.textContent = text
  elements.badge.className = `status-badge ${kind}`
}

function setCommandsEnabled(enabled) {
  elements.destroy.disabled = !widget || Boolean(destroyPromise)
  for (const button of elements.commands) button.disabled = !enabled
}

function setLaunchControlsDisabled(disabled = false) {
  disabled = disabled || catalogLoading || launchInProgress || Boolean(destroyPromise)
  elements.refreshCatalog.disabled = disabled
  elements.entity.disabled = disabled || !config?.entities.length
  elements.listKey.disabled = disabled || !selectedEntity()?.lists.length
  elements.listParameters.disabled = disabled || elements.mode.value !== 'LIST'
  elements.mode.disabled = disabled || !elements.mode.value
  elements.recordId.disabled = disabled || !selectedEntity()
  elements.recordOptions.disabled = elements.recordId.disabled || loadingRecordOptions || !elements.recordId.value.trim()
  elements.launch.disabled = disabled || !elements.mode.value
}

function selectedEntity() {
  return config?.entities.find(entity => entity.entityCode === elements.entity.value)
}

function safeEventSummary(event) {
  if (event.type === 'connected') return { launchId: event.launchId }
  if (event.type === 'resize') return { height: event.payload?.height }
  return event.payload || {}
}

function addEvent(type, details = {}) {
  if (elements.eventLog.firstElementChild?.classList.contains('muted')) {
    elements.eventLog.replaceChildren()
  }
  const item = document.createElement('li')
  const heading = document.createElement('div')
  const name = document.createElement('strong')
  const time = document.createElement('time')
  const payload = document.createElement('pre')
  name.textContent = type
  time.textContent = new Date().toLocaleTimeString('zh-CN', { hour12: false })
  payload.textContent = JSON.stringify(details, null, 2)
  heading.append(name, time)
  item.append(heading, payload)
  elements.eventLog.prepend(item)
  while (elements.eventLog.children.length > 12) elements.eventLog.lastElementChild.remove()
}

function publicError(error) {
  const code = error?.errorCode || error?.payload?.errorCode || 'FLOW_DEMO_ERROR'
  const message = error?.message || '嵌入启动失败'
  return { code, message, traceId: error?.traceId || error?.payload?.traceId || null }
}

const requestErrorMessages = {
  EMBED_VIEW_NOT_GRANTED: '当前系统未获此实体的嵌入授权，请刷新资源。',
  EMBED_OPERATION_NOT_ALLOWED: '当前用户无法执行此操作，请刷新可用方式。',
  EMBED_ORIGIN_NOT_ALLOWED: '宿主来源校验失败，请检查接入设置。',
  EMBED_IDENTITY_ASSERTION_INVALID: '用户身份校验失败，请检查接入方后端配置。',
  EXTERNAL_IDENTITY_NOT_MAPPED: '当前用户在 Flow 中没有对应账号。',
  FLOW_USER_DISABLED: '当前用户对应的 Flow 账号已停用。',
  INVALID_CLIENT: '接入凭据校验失败，请检查接入方后端配置。',
  FLOW_DEMO_EMBED_ORIGIN_MISMATCH: 'Flow 的嵌入地址与示例配置不一致。',
  INTEGRATION_TEMPORARILY_UNAVAILABLE: 'Flow 暂不可用，请稍后重试。',
  FLOW_DEMO_UPSTREAM_UNAVAILABLE: '无法连接 Flow，请检查 Flow 服务是否已启动。',
  FLOW_DEMO_UPSTREAM_TIMEOUT: '连接 Flow 超时，请稍后重试。'
}

function requestErrorMessage({ code, message, traceId }, fallback) {
  const text = code === 'EMBED_LIST_PARAMETERS_INVALID' || code === 'FLOW_DEMO_LIST_PARAMETERS_INVALID'
    ? message : requestErrorMessages[code] || fallback
  return traceId ? `${text}（追踪 ID ${traceId}）` : text
}

function setLaunchMessage(message) {
  elements.launchStatus.textContent = message
  elements.launchStatus.hidden = !message
}

function resetEmbedSurface() {
  elements.container.replaceChildren()
  elements.empty.hidden = false
  setCommandsEnabled(false)
  elements.runtimeViewKey.textContent = selectedEntity()?.entityCode || '未选择'
}

/**
 * 复用同一次关闭请求，避免宿主重复注销。SDK 在成功和失败时均拆除 iframe，
 * 所以宿主也应清理引用。调用方负责提示注销是否得到服务端确认。
 */
async function destroyWidget({ showIdleStatus = true } = {}) {
  if (destroyPromise) return destroyPromise

  const retiringWidget = widget
  if (!retiringWidget) {
    resetEmbedSurface()
    if (showIdleStatus) setStatus('尚未挂载', 'idle')
    return
  }

  setLaunchControlsDisabled(true)
  elements.destroy.disabled = true
  for (const button of elements.commands) button.disabled = true
  setStatus('正在安全注销 Flow 会话…', 'loading')

  destroyPromise = Promise.resolve().then(() => retiringWidget.destroy())
  try {
    await destroyPromise
    if (showIdleStatus) setStatus('尚未挂载', 'idle')
  } finally {
    widget = undefined
    destroyPromise = undefined
    resetEmbedSurface()
    if (!launchInProgress) setLaunchControlsDisabled(false)
  }
}

async function readJson(response) {
  const text = await response.text()
  let document
  try {
    document = JSON.parse(text)
  } catch {
    throw Object.assign(new Error(`宿主后端返回 HTTP ${response.status}`), {
      errorCode: 'FLOW_DEMO_RESPONSE_INVALID'
    })
  }
  if (!response.ok) {
    throw Object.assign(new Error(document.message || `宿主后端返回 HTTP ${response.status}`), {
      errorCode: document.errorCode,
      traceId: document.traceId
    })
  }
  return document
}

async function launchEmbed() {
  if (elements.launch.disabled || launchInProgress || destroyPromise) return
  launchInProgress = true
  setLaunchControlsDisabled(true)
  const entity = selectedEntity()
  const mode = elements.mode.value
  const intent = { entityCode: entity.entityCode, mode }
  if (['VIEW', 'EDIT', 'APPROVE'].includes(mode)) intent.recordId = elements.recordId.value.trim()
  setLaunchMessage('')
  try {
    if (mode === 'LIST') {
      if (elements.listKey.value) intent.listKey = elements.listKey.value
      const input = elements.listParameters.value.trim()
      if (input) {
        try {
          const parameters = JSON.parse(input)
          if (!parameters || typeof parameters !== 'object' || Array.isArray(parameters)) throw new Error()
          intent.parameters = parameters
        } catch {
          setLaunchMessage('列表参数须填写 JSON 对象，例如 {"id":"示例值"}。')
          return
        }
      }
    }
    try {
      // 等待旧 iframe 完成关闭，再用新的 Launch 打开所选资源。
      await destroyWidget({ showIdleStatus: false })
    } catch (error) {
      reportUnconfirmedLogout(error)
      return
    }

    setStatus('第三方后端签发中…', 'loading')
    const response = await fetch('/partner-api/embed-launch', {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(intent)
    })
    const launch = await readJson(response)
    elements.empty.hidden = true
    setStatus('等待安全握手…', 'loading')
    widget = FlowEmbed.mount({
      container: elements.container,
      embedUrl: launch.embedUrl,
      launchId: launch.launchId,
      launchCode: launch.launchCode,
      channelId: launch.channelId,
      targetOrigin: config.embedOrigin,
      title: entity.entityName,
      height: { mode: 'auto', min: 520, max: 1400, initial: 620 },
      onEvent(event) {
        addEvent(event.type, safeEventSummary(event))
        if (event.type === 'connected') {
          setStatus('安全通道已连接', 'connected')
        }
        if (event.type === 'initialized') {
          elements.runtimeViewKey.textContent = event.payload?.viewKey || entity.entityCode
          setStatus('Flow 已加载', 'connected')
          // connected 只确认通道；首屏初始化后再开放刷新，避免命令在兑换期间丢失。
          setCommandsEnabled(true)
        }
        if (event.type === 'form.saved') setStatus('表单已保存', 'success')
        if (event.type === 'close.requested') {
          // Published Form 的“关闭/取消”只提出宿主关闭请求；真正释放 Session 仍必须
          // 复用统一的 async destroy 链，不能由 iframe 直接删除宿主容器。
          setStatus('Flow 请求关闭，正在安全注销…', 'loading')
          void closeEmbed()
        }
        if (event.type === 'session.expired') {
          setStatus('会话已过期，请重新打开', 'error')
          setCommandsEnabled(false)
        }
        if (event.type === 'error') setStatus('嵌入运行错误', 'error')
      },
      onViolation(error) {
        addEvent('protocol.violation', publicError(error))
        setStatus('协议校验失败', 'error')
      }
    })
    // SDK 已复制一次性 code；立即清除宿主业务对象中的引用，且绝不写入 storage/URL/log。
    launch.launchCode = ''
    setCommandsEnabled(false)
    elements.destroy.disabled = false
  } catch (error) {
    const detail = publicError(error)
    addEvent('launch.failed', detail)
    setStatus('打开失败', 'error')
    setLaunchMessage(requestErrorMessage(detail, '无法打开嵌入，请重试或查看事件日志。'))
    elements.empty.hidden = false
  } finally {
    launchInProgress = false
    if (!destroyPromise) setLaunchControlsDisabled(false)
  }
}

async function closeEmbed() {
  if (launchInProgress || destroyPromise || !widget) return
  try {
    await destroyWidget()
    addEvent('host.destroyed', {})
  } catch (error) {
    reportUnconfirmedLogout(error)
  }
}

/** 旧会话由服务端按有效期回收，用户可主动重新打开。 */
function reportUnconfirmedLogout(error) {
  addEvent('host.destroy.failed', publicError(error))
  setStatus('旧会话注销未确认，可以重新打开', 'error')
}

function setRecordStatus(message) {
  elements.recordStatus.textContent = message
  elements.recordStatus.hidden = !message
}

function resetSelect(select, placeholder) {
  const option = document.createElement('option')
  option.value = ''
  option.textContent = placeholder
  select.replaceChildren(option)
}

/** 切换实体时清空记录和列表输入，避免把上一个实体的坐标带到新请求。 */
function updateEntityFields() {
  const entity = selectedEntity()
  elements.recordField.hidden = !entity
  elements.recordOptions.hidden = !entity
  elements.recordId.value = ''
  resetSelect(elements.listKey, '默认列表')
  elements.listParameters.value = ''
  setLaunchMessage('')
  for (const list of entity?.lists || []) {
    const option = document.createElement('option')
    option.value = list.listKey
    option.textContent = list.listName
    elements.listKey.append(option)
  }
  if (!widget) elements.runtimeViewKey.textContent = entity?.entityCode || '未选择'
  updateRecordFields()
}

function showModes(modes) {
  elements.mode.replaceChildren()
  for (const mode of modes) {
    const option = document.createElement('option')
    option.value = mode
    option.textContent = modeLabels[mode]
    elements.mode.append(option)
  }
}

/** 新建和列表是实体级入口，查询已有记录的操作时也沿用同一组候选项。 */
function entityModes(entity) {
  if (!entity) return []
  return entity.lists.length ? ['LIST', 'CREATE'] : ['CREATE']
}

/** 更换记录或目标时清除上次的权限结果，迟到的响应不得覆盖新选择。 */
function updateRecordFields() {
  recordQueryVersion++
  loadingRecordOptions = false
  const entity = selectedEntity()
  const hasRecord = Boolean(elements.recordId.value.trim())
  showModes(entityModes(entity))
  setRecordStatus(hasRecord && entity ? '查询后可选择查看、编辑或审批。' : '')
  updateModeFields()
  setLaunchControlsDisabled()
}

function updateModeFields() {
  const listMode = elements.mode.value === 'LIST'
  elements.listField.hidden = !listMode
  elements.listParameterField.hidden = !listMode
  elements.listParameters.disabled = !listMode || launchInProgress || catalogLoading || Boolean(destroyPromise)
}

async function loadRecordOptions() {
  if (elements.recordOptions.disabled) return
  const entity = selectedEntity()
  const recordId = elements.recordId.value.trim()
  const version = ++recordQueryVersion
  loadingRecordOptions = true
  showModes([])
  updateModeFields()
  setRecordStatus('正在查询可用方式…')
  setLaunchControlsDisabled()
  try {
    const data = await readJson(await fetch('/partner-api/embed-record-entry-options', {
      method: 'POST',
      credentials: 'same-origin',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ entityCode: entity.entityCode, recordId })
    }))
    if (version !== recordQueryVersion) return
    const modes = data.modes
    showModes([...modes, ...entityModes(entity)])
    updateModeFields()
    setRecordStatus(modes.length ? '' : '当前用户无法打开这条记录。')
  } catch (error) {
    if (version !== recordQueryVersion) return
    const detail = publicError(error)
    addEvent('record.options.failed', detail)
    showModes(entityModes(entity))
    updateModeFields()
    setRecordStatus(requestErrorMessage(detail, '无法查询该记录的可用方式，请核对记录 ID 或重试。'))
  } finally {
    if (version === recordQueryVersion) {
      loadingRecordOptions = false
      setLaunchControlsDisabled()
    }
  }
}

async function loadConfig() {
  if (catalogLoading || launchInProgress || destroyPromise) return
  const previousEntity = elements.entity.value
  catalogLoading = true
  setLaunchControlsDisabled()
  elements.catalogStatus.textContent = '正在查询授权资源…'
  elements.catalogStatus.hidden = false
  try {
    config = await readJson(await fetch('/partner-api/demo-config', {
      credentials: 'same-origin',
      cache: 'no-store'
    }))
    elements.hostOrigin.textContent = config.hostOrigin
    elements.embedOrigin.textContent = config.embedOrigin
    elements.catalogSummary.textContent = `${config.entities.length} 个`
    resetSelect(elements.entity, '请选择实体')
    for (const entity of config.entities) {
      const option = document.createElement('option')
      option.value = entity.entityCode
      option.textContent = entity.entityName
      elements.entity.append(option)
    }
    elements.entity.value = config.entities.some(entity => entity.entityCode === previousEntity) ? previousEntity : ''
    updateEntityFields()
    elements.catalogStatus.textContent = config.entities.length ? '' : '这个接入系统还没有可用的嵌入授权。'
  } catch (error) {
    config = undefined
    elements.hostOrigin.textContent = '暂不可用'
    elements.embedOrigin.textContent = '暂不可用'
    elements.catalogSummary.textContent = '暂不可用'
    resetSelect(elements.entity, '请选择实体')
    updateEntityFields()
    const detail = publicError(error)
    addEvent('config.failed', detail)
    elements.catalogStatus.textContent = requestErrorMessage(detail, '无法加载授权资源，请刷新资源重试。')
  } finally {
    catalogLoading = false
    elements.catalogStatus.hidden = !elements.catalogStatus.textContent
    setLaunchControlsDisabled()
  }
}

elements.entity.addEventListener('change', () => updateEntityFields())
elements.refreshCatalog.addEventListener('click', loadConfig)
elements.mode.addEventListener('change', () => {
  setLaunchMessage('')
  updateModeFields()
})
elements.listKey.addEventListener('change', () => {
  elements.listParameters.value = ''
  setLaunchMessage('')
})
elements.recordId.addEventListener('input', updateRecordFields)
elements.recordId.addEventListener('keydown', event => {
  if (event.key === 'Enter') void loadRecordOptions()
})
elements.recordOptions.addEventListener('click', loadRecordOptions)
elements.launch.addEventListener('click', launchEmbed)
elements.destroy.addEventListener('click', closeEmbed)
for (const button of elements.commands) {
  button.addEventListener('click', () => {
    try {
      const command = button.dataset.command
      if (command === 'refresh') widget.refresh()
      if (command === 'focus') widget.focus()
      if (command === 'theme') {
        darkTheme = !darkTheme
        document.documentElement.dataset.theme = darkTheme ? 'dark' : 'light'
        widget.setTheme(darkTheme ? 'dark' : 'light')
      }
      addEvent(`host.${command}`, {})
    } catch (error) {
      addEvent('command.failed', publicError(error))
    }
  })
}
window.addEventListener('pagehide', () => {
  // pagehide 不能阻塞页面卸载；子端的 keepalive Logout 作为 best-effort 收尾。
  const pendingDestroy = destroyPromise || widget?.destroy()
  pendingDestroy?.catch(() => {})
}, { once: true })

setLaunchControlsDisabled(true)
loadConfig()
