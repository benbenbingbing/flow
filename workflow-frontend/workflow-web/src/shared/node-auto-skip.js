import { buildFlowConditionExpression } from '@flow/workflow-core/utils/flowConditionGroups'

export const AUTO_SKIP_MODE = Object.freeze({
  OFF: 'OFF',
  ALWAYS: 'ALWAYS',
  CONDITIONAL: 'CONDITIONAL',
  INTERFACE: 'INTERFACE'
})

const AUTO_SKIP_DECISION_EXPRESSION = /^\$\{autoSkipDecisionEvaluator\.evaluate\(execution, '([A-Za-z_][A-Za-z0-9_.-]*)'\)\}$/
const AUTO_SKIP_NODE_ID = /^[A-Za-z_][A-Za-z0-9_.-]*$/

export const AUTO_SKIP_OPERATOR_OPTIONS = Object.freeze([
  { label: '等于 (==)', value: '==' },
  { label: '不等于 (!=)', value: '!=' },
  { label: '大于 (>)', value: '>' },
  { label: '小于 (<)', value: '<' },
  { label: '大于等于 (>=)', value: '>=' },
  { label: '小于等于 (<=)', value: '<=' },
  { label: '为空', value: 'empty' },
  { label: '不为空', value: 'notEmpty' }
])

const AUTO_SKIP_MODES = new Set(Object.values(AUTO_SKIP_MODE))

/**
 * 读取 Flowable 字符串属性，并兼容旧版前端错误写入的 FormalExpression 对象。
 * 新保存的数据始终使用字符串，避免 XML 被序列化为 "[object Object]"。
 */
export function normalizeSkipExpression(value) {
  if (typeof value === 'string') return value.trim()
  if (!value || typeof value !== 'object') return ''

  let body = value.body ?? value.$body
  if (body == null && typeof value.get === 'function') {
    try {
      body = value.get('body')
    } catch {
      return ''
    }
  }
  return typeof body === 'string' ? body.trim() : ''
}

/**
 * 识别发布端生成的恒真表达式和旧版全局跳过开关。
 * 这两种表达式在运行时都是“始终跳过”，不应误回显为可编辑的条件模式。
 */
export function isAlwaysSkipExpression(value) {
  return /^[#$]\{\s*(?:true|skipNodeEnabled)\s*}$/i.test(
    normalizeSkipExpression(value)
  )
}

/** 生成自动跳过接口的固定入口表达式；接口编码和参数存放在扩展属性中。 */
export function buildAutoSkipDecisionExpression(nodeId) {
  const id = String(nodeId || '').trim()
  if (!AUTO_SKIP_NODE_ID.test(id)) {
    throw new Error('自动跳过节点 ID 不合法')
  }
  return "${autoSkipDecisionEvaluator.evaluate(execution, '" + id + "')}"
}

/** 判断表达式是否为自动跳过接口的固定入口。 */
export function isAutoSkipDecisionExpression(value) {
  return AUTO_SKIP_DECISION_EXPRESSION.test(normalizeSkipExpression(value))
}

/** 解析扩展属性中的接口配置为编辑态；缺失或损坏时返回空配置，避免误回显。 */
export function parseAutoSkipDecisionConfig(value) {
  if (!value) return { providerCode: '', extraParamsText: '{}' }
  let config = value
  if (typeof value === 'string') {
    try {
      config = JSON.parse(value)
    } catch {
      return { providerCode: '', extraParamsText: '{}' }
    }
  }
  if (!config || typeof config !== 'object' || Array.isArray(config)) {
    return { providerCode: '', extraParamsText: '{}' }
  }
  const providerCode = typeof config.providerCode === 'string'
    ? config.providerCode.trim()
    : ''
  const extraParams = config.extraParams
  if (extraParams !== undefined
      && (!extraParams || typeof extraParams !== 'object' || Array.isArray(extraParams))) {
    return { providerCode, extraParamsText: '{}' }
  }
  return {
    providerCode,
    extraParamsText: JSON.stringify(extraParams || {}, null, 2)
  }
}

/** 校验并组装接口配置；参数必须是 JSON 对象，空接口不允许保存。 */
export function buildAutoSkipDecisionConfig(form = {}) {
  const providerCode = String(form.providerCode || '').trim()
  if (!providerCode) {
    throw new Error('请选择自动跳过判定接口')
  }
  let extraParams
  try {
    extraParams = JSON.parse(String(form.extraParamsText || '').trim() || '{}')
  } catch {
    throw new Error('自动跳过接口参数必须是合法 JSON 对象')
  }
  if (!extraParams || Array.isArray(extraParams) || typeof extraParams !== 'object') {
    throw new Error('自动跳过接口参数必须是 JSON 对象')
  }
  return { providerCode, extraParams }
}

/** 将 BPMN/扩展属性组合还原成设计器的互斥四态。 */
export function createAutoSkipForm(skipNode, skipExpression, autoSkipDecision) {
  const expression = normalizeSkipExpression(skipExpression)
  const alwaysSkip = skipNode === true
    || String(skipNode).trim().toLowerCase() === 'true'
    || isAlwaysSkipExpression(expression)
  const interfaceSkip = !alwaysSkip
    && (isAutoSkipDecisionExpression(expression)
      || (autoSkipDecision != null && String(autoSkipDecision).trim() !== ''))

  return {
    skipMode: alwaysSkip
      ? AUTO_SKIP_MODE.ALWAYS
      : interfaceSkip
        ? AUTO_SKIP_MODE.INTERFACE
        : expression
          ? AUTO_SKIP_MODE.CONDITIONAL
          : AUTO_SKIP_MODE.OFF,
    // ALWAYS/INTERFACE 下的表达式由发布端或固定入口生成，不进入可编辑文本框。
    skipExpression: alwaysSkip || interfaceSkip ? '' : expression
  }
}

/**
 * 应用互斥的三态切换。只要离开当前模式，就不携带隐藏的旧表达式；
 * 返回条件模式时必须由用户明确重新配置条件。
 */
export function transitionAutoSkipMode(form = {}, nextMode) {
  const normalizedMode = AUTO_SKIP_MODES.has(nextMode)
    ? nextMode
    : AUTO_SKIP_MODE.OFF
  if (normalizedMode === form.skipMode) {
    return { ...form, skipMode: normalizedMode }
  }
  return {
    ...form,
    skipMode: normalizedMode,
    skipExpression: ''
  }
}

/**
 * 选择条件组回显来源。XML 表达式决定真实运行行为，因此只要它存在，
 * 即使无法解析也不能回退到可能陈旧的设计期元数据。
 */
export function resolveAutoSkipConditionRoot(expression, expressionRoot, savedRoot) {
  return normalizeSkipExpression(expression) ? expressionRoot : savedRoot
}

/**
 * 把编辑态三态映射为现有运行时契约；skipMode 本身不写入 BPMN。
 * null 表示必须移除旧属性，防止切换模式后残留规则继续生效。
 */
export function serializeAutoSkipForm(form = {}) {
  const expression = normalizeSkipExpression(form.skipExpression)
  if (form.skipMode === AUTO_SKIP_MODE.ALWAYS) {
    return { skipNode: 'true', skipExpression: null }
  }
  if (form.skipMode === AUTO_SKIP_MODE.CONDITIONAL) {
    return { skipNode: 'false', skipExpression: expression || null }
  }
  if (form.skipMode === AUTO_SKIP_MODE.INTERFACE) {
    return { skipNode: 'false', skipExpression: expression || null }
  }
  return { skipNode: null, skipExpression: null }
}

/** 全部条件填完整后再生成跳过表达式，避免漏掉未完成的条件而扩大跳过范围。 */
export function buildAutoSkipExpression(root, getFieldType) {
  return buildFlowConditionExpression(root, getFieldType, {
    requireComplete: true,
    useFlowableEmptyCheck: true
  })
}

/**
 * 按发布端的受控数据表达式边界做前置校验，避免设计器生成带属性访问、
 * 动态调用或脚本符号的表达式。只允许按固定变量名调用 Flowable 的空值检查。
 */
export function validateAutoSkipExpression(expression) {
  const source = normalizeSkipExpression(expression)
  if (!source.startsWith('${') || !source.endsWith('}') || source.length > 1002) {
    return { valid: false, message: '条件表达式必须使用 ${...} 格式，且长度不能超过 1002 个字符' }
  }

  const body = source.slice(2, -1)
  if (!body.trim()) {
    return { valid: false, message: '条件表达式不能为空' }
  }
  // 将两个内置空值检查按布尔字面量校验，跳过完整字符串以免误识别其内容。
  const withEmptyChecksReplaced = body.replace(
    /(?<![\w.])var:is(?:Not)?Empty\('[A-Za-z_]\w*'\)|'(?:\\.|[^'\\])*'|"(?:\\.|[^"\\])*"/gs,
    token => token.startsWith('var:') ? 'true' : token
  )
  const stripped = stripQuotedLiterals(withEmptyChecksReplaced)
  if (stripped == null) {
    return { valid: false, message: '条件表达式中的字符串引号未闭合' }
  }
  const withoutDecimals = stripped.replace(/(?<=\d)\.(?=\d)/g, '')
  if (/[.\[\]{};,:@?#\\]/.test(withoutDecimals)
      || /->|\)\s*\(/.test(withoutDecimals)
      || /(^|[^=!<>])=($|[^=])|={3,}|!={2,}|>={2,}|<={2,}/.test(withoutDecimals)
      || /\b[A-Za-z_][A-Za-z0-9_]*\s*\(/.test(withoutDecimals)
      || !/^[A-Za-z0-9_\s=!<>&|()+\-*/%]*$/.test(withoutDecimals)) {
    return {
      valid: false,
      message: '条件表达式仅支持变量、比较、空值判断、算术及 AND/OR 组合'
    }
  }
  return { valid: true, message: '' }
}

function stripQuotedLiterals(value) {
  let quote = ''
  let escaped = false
  let result = ''
  for (const char of value) {
    if (quote) {
      if (escaped) escaped = false
      else if (char === '\\') escaped = true
      else if (char === quote) quote = ''
      result += ' '
    } else if (char === "'" || char === '"') {
      quote = char
      result += ' '
    } else {
      result += char
    }
  }
  return quote ? null : result
}
