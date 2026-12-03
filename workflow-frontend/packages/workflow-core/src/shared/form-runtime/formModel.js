import AsyncValidator from 'async-validator'
import { auditUserReferenceProps, getFieldKey, buildRuntimeFieldRules } from './index.js'
import { normalizeRuntimeNodes, resolveRuntimeNodeField } from './nodeProjection.js'
import { resolveCrossFieldRuntimeState } from '../form-cross-field-runtime.js'
import LinkageEngine from '../../utils/linkageEngine.js'

const Schema = AsyncValidator.default || AsyncValidator
const flag = value => value === true || value === 1 || value === '1'

/** 补齐实体字段信息，仍以发布表单规则为准；根表单不混入子表字段。 */
export function projectRuntimeFields(form = {}, entityFields = [], { rootParentId = '' } = {}) {
  const fields = (form.fields || []).map(field => {
    const metadata = entityFields.find(item => (field.fieldCode && item.fieldCode === field.fieldCode) || ((field.fieldId || field.id) != null && String(item.id) === String(field.fieldId || field.id))) || {}
    // 原始字段中的 options 可能来自旧发布快照；只有宿主本次解析的候选才参与联动。
    const options = field.runtimeOptions ?? metadata.runtimeOptions
    return { ...metadata, ...field, ...auditUserReferenceProps(metadata), options, runtimeOptions: options, isRequired: flag(metadata.isRequired) || flag(field.isRequired), fileItems: field.fileItems?.length ? field.fileItems : metadata.fileItems || [], entityFileItems: metadata.fileItems || [] }
  }).sort((a, b) => Number(a.sortOrder || 0) - Number(b.sortOrder || 0))
  const nodes = normalizeRuntimeNodes(form.nodes || [])
  if (!nodes.length) return { fields, nodes }
  const descendants = id => {
    const found = [], seen = new Set([String(id)])
    const visit = parent => {
      for (const node of nodes.filter(item => String(item.parentId || '') === String(parent))) {
        if (seen.has(String(node.id))) throw new Error('表单节点存在循环引用')
        seen.add(String(node.id)); found.push(node); visit(node.id)
      }
    }
    visit(id); return found
  }
  const projected = []
  const seen = new Set()
  const visit = parent => {
    for (const node of nodes.filter(item => String(item.parentId || '') === String(parent))) {
      if (seen.has(String(node.id))) throw new Error('表单节点存在循环引用')
      seen.add(String(node.id))
      const field = resolveRuntimeNodeField(node, fields, descendants(node.id))
      if (field) projected.push(field)
      // 子表有独立记录、发布上下文和校验作用域，不能当成父表扁平字段。
      if (!['SUB_FORM', 'REPEATER'].includes(node.nodeType)) visit(node.id)
    }
  }
  visit(rootParentId)
  return { fields: projected, nodes }
}

/** 计算规则到稳定状态；循环联动明确失败，避免持续触发 UI watcher。 */
export function settleRuntimeLinkages(fields, record, context = {}) {
  const result = { ...record }
  for (let round = 0; round < 32; round++) {
    const linkage = LinkageEngine.processAllLinkages(fields, result, context)
    let changed = false
    for (const [key, value] of Object.entries(linkage.values || {})) {
      if (value == null || JSON.stringify(result[key]) === JSON.stringify(value)) continue
      result[key] = value; changed = true
    }
    if (!changed) return { record: result, linkage }
  }
  throw new Error('表单联动未能收敛，请联系管理员检查循环计算规则')
}

/** 审批选项只给本次办理可填写的表单字段追加必填，不覆盖表单原有规则。 */
export function isApprovalRequiredField(field, { mode, approvalRequiredFieldCodes }, { visible, editable }) {
  return mode === 'approve' && visible && editable && !field?.isDisplayOnly
    && Boolean(field?.fieldCode) && Array.isArray(approvalRequiredFieldCodes)
    && approvalRequiredFieldCodes.includes(field.fieldCode)
}

/** 折叠只影响布局，不改变字段的业务可见性、可编辑性及必填状态。 */
export function runtimeFieldState(field, options = {}, linkage = {}) {
  const key = getFieldKey(field)
  const state = resolveCrossFieldRuntimeState(field, options)
  const visible = state.visible && linkage.visibility?.[key] !== false
  const editable = state.editable && linkage.disabled?.[key] !== true
  return {
    ...state,
    visible,
    editable,
    canBackfill: state.canBackfill && linkage.disabled?.[key] !== true,
    required: isApprovalRequiredField(field, options, { visible, editable })
      || (linkage.required?.[key] ?? flag(field.isRequired)),
    attachmentItemRequiredState: linkage.attachmentItemRequired?.[key] || {}
  }
}

/** 使用 PC 相同的规则构造器及 async-validator，对未挂载字段同样执行校验。 */
export async function validateRuntimeFields(fields, record, options, linkage = {}) {
  const errors = {}
  await Promise.all(fields.map(async field => {
    const key = getFieldKey(field), state = runtimeFieldState(field, options, linkage)
    if (!key || field.isDisplayOnly || !state.visible || !state.editable) return
    const rules = buildRuntimeFieldRules(field, state.required, field.fieldLabel || field.fieldName, state.attachmentItemRequiredState)
    if (!rules.length) return
    try { await new Schema({ [key]: rules }).validate(record, { firstFields: true }) }
    catch (error) { errors[key] = error.errors?.[0]?.message || error.message || '字段校验失败' }
  }))
  // 异步任务的完成顺序不应改变“第一个错误”的定位顺序。
  return Object.fromEntries(fields.map(field => getFieldKey(field)).filter(key => errors[key]).map(key => [key, errors[key]]))
}

/**
 * 组件跨字段补丁可回填当前表单或子表行的只读字段。目标须可见、未禁用且绑定到当前记录。
 * 返回实际变化的字段及值，宿主先一次合并，再逐字段触发与普通输入相同的事件和校验。
 */
export function resolveComponentFormPatch(patch, fields, record = {}, options = {}, linkage = {}) {
  if (!patch || typeof patch !== 'object' || Array.isArray(patch) || options.readonly) return []
  return Object.entries(patch).flatMap(([code, value]) => {
    if (['__proto__', 'constructor', 'prototype'].includes(code)) return []
    const field = fields.find(item => getFieldKey(item) === code)
    if (!field || field.isDisplayOnly) return []
    const state = runtimeFieldState(field, { ...options, record }, linkage)
    if (!state.visible || !state.canBackfill || JSON.stringify(record[code]) === JSON.stringify(value)) return []
    return [{ field, code, value }]
  })
}
