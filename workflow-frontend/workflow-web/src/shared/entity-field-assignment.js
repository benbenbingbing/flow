/** 与内置处理器保持稳定编码；复杂字段由各自业务动作维护。 */
export const ENTITY_FIELD_ASSIGNMENT_HANDLER = 'entityFieldAssignmentFlowActionHandler'

const PROCESS_VARIABLE = /^[A-Za-z_][A-Za-z0-9_.-]{0,127}$/
const TEXT_TYPES = ['STRING', 'TEXT', 'SELECT', 'RADIO']
const BUILTIN_VARIABLES = [
  { name: 'entityCode', label: '实体编码' },
  { name: 'entityDataId', label: '实体记录 ID' },
  { name: 'code', label: '记录编号' },
  { name: 'submitterId', label: '发起人 ID' },
  { name: 'submitterName', label: '发起人姓名' },
  { name: 'action', label: '审批动作编码' },
  { name: 'approved', label: '审批路由结果' }
]

/** 展示流程已声明的来源。运行时仍需校验经过实际分支时变量是否有值、类型是否匹配。 */
export function assignmentVariableGroups(fieldType, upstreamVariables) {
  return [
    { label: '常用流程变量', options: TEXT_TYPES.includes(fieldType) ? BUILTIN_VARIABLES : [] },
    { label: '上游节点输出', options: upstreamVariables }
  ].filter(group => group.options.length)
}

/**
 * 只提示当前连线同一作用域可达的上游节点已声明的标量来源。
 * 节点可能位于不同分支，循环也可能重访，候选名称不代表每次触发时都已写入。
 */
export function assignmentUpstreamVariables(sequenceFlow, readProperties) {
  const source = sequenceFlow?.sourceRef
  if (!source) return []
  const pending = [source]
  const visited = new Set()
  const variables = new Map()
  while (pending.length) {
    const node = pending.pop()
    if (visited.has(node.id) || node.$parent !== source.$parent) continue
    visited.add(node.id)
    const properties = readProperties(node)
    // REST 映射的值是流程变量名。调用活动映射的键才是写回父流程的变量名。
    const rest = node.$type === 'bpmn:ServiceTask' ? readObject(properties.restConfig) : {}
    const call = node.$type === 'bpmn:CallActivity' ? readObject(properties.callConfig) : {}
    const names = [
      ...Object.values(readObject(rest.resultMapping)),
      ...Object.entries(readObject(call.outputParameters)).filter(([, value]) => typeof value === 'string' && value.trim())
        .map(([name]) => name)
    ]
    for (const name of names) {
      if (typeof name === 'string' && PROCESS_VARIABLE.test(name)
        && !BUILTIN_VARIABLES.some(variable => variable.name === name) && !variables.has(name)) {
        variables.set(name, { name, label: node.name || node.id })
      }
    }
    for (const flow of node.incoming || []) {
      if (flow.id !== sequenceFlow.id && flow.sourceRef) pending.push(flow.sourceRef)
    }
  }
  return [...variables.values()]
}

function readObject(raw) {
  try {
    const value = JSON.parse(raw || '{}')
    return value && typeof value === 'object' && !Array.isArray(value) ? value : {}
  } catch {
    return {}
  }
}

/** 保留原始字面值，尤其不能把 LONG/DECIMAL 转成 JavaScript 浮点数。非法配置明确报错。 */
export function parseFieldAssignments(raw) {
  if (!raw) return []
  let parsed
  try { parsed = JSON.parse(raw) }
  catch { throw new Error('字段赋值参数格式不合法，请检查原配置或重新配置。') }
  if (!parsed || Array.isArray(parsed) || Object.keys(parsed).length !== 1 || !Array.isArray(parsed.assignments)) {
    throw new Error('字段赋值参数格式不合法，请检查原配置或重新配置。')
  }
  return parsed.assignments.map(row => {
    if (!row || Array.isArray(row) || typeof row !== 'object'
      || Object.keys(row).some(key => !['fieldCode', 'operation', 'value', 'variableName'].includes(key))) {
      throw new Error('存在无法识别的字段赋值，请检查原配置或重新配置。')
    }
    return { ...row }
  })
}

/** 按赋值方式保存对应配置；流程变量在连线触发时才解析。 */
export function buildFieldAssignments(rows, fields) {
  if (!rows.length || rows.length > 50) throw new Error('请配置 1 至 50 个字段。')
  const seen = new Set()
  const assignments = rows.map(row => {
    const field = fields.find(field => field.fieldCode === row.fieldCode)
    if (!field) throw new Error(`字段 ${row.fieldCode || '（未选择）'} 不存在或当前不允许赋值。`)
    if (seen.has(row.fieldCode)) throw new Error(`字段「${field.fieldName}」不能重复配置。`)
    seen.add(row.fieldCode)
    if (row.operation === 'CLEAR') {
      if (field.required) throw new Error(`必填字段「${field.fieldName}」不能清空。`)
      if (row.value != null || 'variableName' in row) throw new Error('清空不能同时配置值来源。')
      return { fieldCode: row.fieldCode, operation: 'CLEAR' }
    }
    if (row.operation === 'VARIABLE') {
      const { variableName } = row
      if ('value' in row || typeof variableName !== 'string' || !PROCESS_VARIABLE.test(variableName)) {
        throw new Error(`请为「${field.fieldName}」选择或填写有效的流程变量名。`)
      }
      return { fieldCode: row.fieldCode, operation: 'VARIABLE', variableName }
    }
    if (row.operation !== 'SET' || row.value == null || 'variableName' in row) {
      throw new Error(`请填写「${field.fieldName}」的固定值。`)
    }
    const value = row.value
    if (field.fieldType === 'BOOLEAN') {
      if (typeof value !== 'boolean') throw new Error('布尔字段必须选择是或否。')
    } else if (field.fieldType === 'INTEGER') {
      if (!Number.isInteger(value) || value < -2147483648 || value > 2147483647) throw new Error('请输入32位整数。')
    } else {
      if (typeof value !== 'string') throw new Error(`字段「${field.fieldName}」的固定值必须为文本。`)
      if (field.required && !value.trim()) throw new Error(`必填字段「${field.fieldName}」不能为空。`)
      if (field.fieldType === 'LONG' && (!/^-?\d+$/.test(value)
        || BigInt(value) < -9223372036854775808n || BigInt(value) > 9223372036854775807n)) throw new Error('请输入64位长整数。')
      if (field.fieldType === 'DECIMAL' && !/^-?\d+(\.\d+)?$/.test(value)) throw new Error('请输入十进制小数。')
      if (['SELECT', 'RADIO'].includes(field.fieldType)
        && !field.options?.some(option => !option.disabled && option.value === value)) throw new Error('请选择当前可用的选项。')
    }
    return { fieldCode: row.fieldCode, operation: 'SET', value }
  })
  return JSON.stringify({ assignments })
}

export function initialAssignmentValue(field) {
  if (field?.fieldType === 'BOOLEAN') return false
  if (field?.fieldType === 'INTEGER') return null
  return ''
}
