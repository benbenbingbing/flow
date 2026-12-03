import assert from 'node:assert/strict'
import { collectCrossFieldRuntimeFields, createCrossFieldController, resolveCrossFieldRuntimeState } from '@flow/workflow-core/form-cross-field-runtime'
import { normalizeFormFieldValidation } from '@flow/workflow-core/form-node-property-schema'

const comparison = (rules, triggers = ['CHANGE']) => ({
  customValidators: { version: 1, rules: [{ name: 'compare_fields', version: 1, triggers, params: { rules } }] }
})

const config = { version: 1, rules: [{ id: 'range', operator: 'GE', targetFieldCode: 'start', message: '结束不得早于开始' }] }
const start = { id: 's', fieldCode: 'start', fieldType: 'INTEGER', isHidden: 1 }
const end = { id: 'e', fieldCode: 'end', fieldType: 'INTEGER', validationRules: comparison(config.rules) }
let fields = [start, end]
let record = { start: 10, end: 5 }
let mode = 'edit'
let readonly = false
let form = { fields }
const state = field => resolveCrossFieldRuntimeState(field, { form, record, mode, readonly })
const controller = createCrossFieldController({ getFields: () => fields, getRecord: () => record, getState: state })

assert.equal(controller.refresh().valid, true, '初始化不提示')
controller.touch('start')
assert.equal(controller.refresh().valid, false, '改变比较来源也校验所属字段，来源隐藏不影响比较')
record.end = 10
assert.equal(controller.refresh().valid, true, '相等允许')
record.start = 11
assert.equal(controller.refresh().valid, false, '程序更新引用值刷新已有错误')
fields[1].isReadonly = 1
assert.equal(controller.refresh().valid, true)
fields[1].isReadonly = 0
assert.equal(controller.refresh().valid, false)
readonly = true
assert.equal(controller.validate().valid, true)
readonly = false
mode = 'view'
assert.equal(controller.validate().valid, true)
mode = 'approve'
fields[1].componentProps = { linkageRules: { visibilityRule: 'show == true', disabledRule: 'locked == true' } }
record.show = false
assert.equal(controller.refresh().valid, true)
record.show = true; record.locked = true
assert.equal(controller.refresh().valid, true)
record.locked = false
assert.equal(controller.refresh().valid, false)

record.end = 20
const serverError = { fieldCode: 'end', ruleId: 'range', targetFieldCode: 'start', message: '提交处理后的结束值过早' }
assert.equal(controller.applyServerErrors([serverError]).valid, false)
assert.equal(controller.refresh().valid, false, '未改变值时保留服务端错误')
record.end = 21
assert.equal(controller.refresh().valid, true, '程序或用户修正后清除过期服务端错误')
controller.applyServerErrors([serverError])
fields[1].validationRules = comparison([])
assert.equal(controller.refresh().valid, true, '删除规则后不残留错误')
fields[1].validationRules = comparison(config.rules)
record.end = 1
controller.reset()
assert.equal(controller.refresh().valid, true)
assert.equal(controller.validate().valid, false, '未触碰字段仍在提交时校验')
record.end = null
assert.equal(controller.validate().valid, true, '空值比较不产生必填限制')
delete record.start
assert.equal(controller.validate().deferred, true, '未加载的比较来源留给服务端终检')

form = { fields, nodes: [
  { id: 'tab', nodeType: 'TAB_PANE', propsDocument: { active: false, collapsed: true } },
  { id: 's', nodeType: 'FIELD', bindingType: 'ENTITY_FIELD', bindingRef: 'start' },
  { id: 'e', parentId: 'tab', nodeType: 'FIELD', bindingType: 'ENTITY_FIELD', bindingRef: 'end', rulesDocument: { validation: comparison([]) } },
  { id: 'sub', nodeType: 'SUB_FORM' },
  { id: 'child', parentId: 'sub', nodeType: 'FIELD', bindingType: 'ENTITY_FIELD', bindingRef: 'child' }
] }
const projected = collectCrossFieldRuntimeFields(form)
assert.equal(projected.length, 2, '子表字段不进入主记录')
assert.deepEqual(projected[1].validationRules.customValidators.rules[0].params.rules, [], '节点显式清空覆盖旧投影')
assert.equal(state(end).visible, true, '未激活页签/折叠面板仍校验')
form.nodes[0].propsDocument.hidden = true
assert.equal(state(end).visible, false, '业务隐藏的父容器跳过')
form.nodes[0].propsDocument = { modeAccess: { approve: 'READONLY' } }
assert.equal(state(end).editable, false)
form.nodes[0].propsDocument = { permissionCode: 'admin' }
assert.equal(state(end).visible, false)
assert.equal(resolveCrossFieldRuntimeState(end, { form, mode, record, context: { permissions: ['admin'] } }).visible, true)
console.log('cross-field runtime: lifecycle, dependencies, field state and node scope passed')

for (const rules of [config.rules, []]) {
  const binding = comparison(rules)
  const validation = normalizeFormFieldValidation('INTEGER', { ...binding, min: 0 })
  assert.deepEqual(validation.customValidators, binding.customValidators, '保存与显式清空比较配置应保留')
}

// 实际草稿曾以 NONE 保存实体字段；发布后的规则仍需按节点属性参与校验。
const dateConfig = { version: 1, rules: [{ id: 'dates', operator: 'GE', targetFieldCode: 'processStartTime' }] }
const legacyNodes = ['processStartTime', 'processEndTime'].map(code => ({
  id: code, nodeType: 'FIELD', bindingType: 'NONE', bindingRef: null,
  props: { fieldId: `entity-${code}`, fieldCode: code, fieldType: 'DATETIME' },
  rules: code === 'processEndTime' ? { validation: comparison(dateConfig.rules) } : {}
}))
const legacyForm = { nodes: legacyNodes }
const legacyFields = collectCrossFieldRuntimeFields(legacyForm)
assert.equal(legacyFields.length, 2, 'NONE 占位绑定下的实体日期时间字段仍需识别')
const dates = { processStartTime: '2026-09-16 10:00:00', processEndTime: '2026-09-16 09:00:00' }
const legacyController = createCrossFieldController({
  getFields: () => legacyFields, getRecord: () => dates,
  getState: field => resolveCrossFieldRuntimeState(field, { form: legacyForm, record: dates, mode: 'edit' })
})
assert.equal(legacyController.validate().valid, false, '结束时间早于开始时间必须拦截')
dates.processEndTime = dates.processStartTime
assert.equal(legacyController.validate().valid, true, '相等允许提交')
for (const bindingType of [undefined, null, 'NONE']) {
  assert.equal(collectCrossFieldRuntimeFields({ nodes: legacyNodes.map(node => ({ ...node, bindingType })) }).length, 2)
}
assert.equal(collectCrossFieldRuntimeFields({ nodes: legacyNodes.map(node => ({
  ...node, props: { ...node.props, fieldId: null }
})) }).length, 0, '没有实体字段 ID 的未绑定字段不参与')
assert.equal(collectCrossFieldRuntimeFields({ nodes: legacyNodes.map(node => ({
  ...node, bindingType: 'CONTEXT'
})) }).length, 0, '上下文绑定不参与实体字段比较')
assert.equal(collectCrossFieldRuntimeFields({ nodes: [
  { id: 'child-form', nodeType: 'SUB_FORM' },
  ...legacyNodes.map(node => ({ ...node, parentId: 'child-form' }))
] }).length, 0, '历史绑定兼容不能引入子表字段')

// 仅失焦时，依赖字段变化不会主动执行。提交仍按最新值执行比较。
fields = [{ ...start }, { ...end, componentProps: {}, validationRules: comparison(config.rules, ['BLUR']) }]
form = { fields }; mode = 'edit'; record = { start: 10, end: 5 }
controller.reset()
controller.touch('start')
assert.equal(controller.refresh().valid, true)
assert.equal(controller.blur('end').valid, false)
record.end = 15
assert.equal(controller.blur('end').valid, true)
record.start = 20
assert.equal(controller.refresh().valid, true)
assert.equal(controller.validate().valid, false)
