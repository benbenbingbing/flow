import { normalizeFormNodeType } from './form-node-hierarchy.js'
import { normalizeFormNodeFieldType } from '../extensions/core/fieldPolicy.js'
import {
  resolveFormContainerAppearance,
  supportsFormContainerAppearance
} from './form-container-appearance.js'
import {
  normalizeFormFieldUniqueness
} from './form-field-uniqueness.js'

const FIELD_DATA_SOURCE_USAGES = Object.freeze([
  'FIELD_OPTIONS',
  'FIELD_PICKER_SCHEMA',
  'FIELD_PICKER_QUERY',
  'FIELD_PICKER_RESOLVE',
  'FIELD_DEFAULT',
  'AFTER_LOAD',
  'BEFORE_SUBMIT'
])

const SUBFORM_DATA_SOURCE_USAGES = Object.freeze([
  'SUBFORM_ROWS',
  'AFTER_LOAD',
  'BEFORE_SUBMIT'
])

const LENGTH_VALIDATION_FIELD_TYPES = new Set(['STRING', 'TEXT'])
const RANGE_VALIDATION_FIELD_TYPES = new Set([
  'INTEGER',
  'LONG',
  'DECIMAL',
  'DOUBLE'
])
const FORMAT_VALIDATION_FIELD_TYPES = new Set(['STRING', 'TEXT'])
const PATTERN_VALIDATION_FIELD_TYPES = new Set(['STRING', 'TEXT'])

// 这些结构节点始终独占整行。ACTION_SLOT 是可布局的叶子节点，不能放进
// 该集合，否则设计器虽然能保存 gridSpan，运行时仍会被强制成 24/24。
const FIXED_FULL_WIDTH_NODE_TYPES = new Set([
  'SECTION',
  'GRID',
  'TAB_SET',
  'TAB',
  'COLLAPSE',
  'TEXT'
])

const schema = ({
  editable = [],
  configKeys = [],
  fieldProperties = false,
  rules = false,
  dataSourceUsages = [],
  binding = false,
  childForm = false,
  gridSpan = false,
  containerAppearance = false
}) => Object.freeze({
  editable: Object.freeze(fieldProperties || !editable.length ? editable : [...editable, 'modeAccess']),
  configKeys: Object.freeze(fieldProperties || !editable.length ? configKeys : [...configKeys, 'modeAccess', 'linkageRules']),
  fieldProperties,
  rules,
  dataSourceUsages: Object.freeze(dataSourceUsages),
  binding,
  childForm,
  gridSpan,
  containerAppearance
})

export const FORM_NODE_PROPERTY_SCHEMAS = Object.freeze({
  SECTION: schema({
    editable: ['label', 'parentId', 'showPadding', 'showBorder'],
    configKeys: ['showPadding', 'showBorder'],
    containerAppearance: true
  }),
  GRID: schema({
    editable: [
      'parentId',
      'gutter',
      'defaultSpan',
      'showPadding',
      'showBorder'
    ],
    configKeys: ['gutter', 'defaultSpan', 'showPadding', 'showBorder'],
    containerAppearance: true
  }),
  TAB_SET: schema({
    editable: [
      'parentId',
      'tabPosition',
      'defaultActiveTabKey',
      'showPadding',
      'showBorder'
    ],
    configKeys: [
      'tabPosition',
      'defaultActiveTabKey',
      'showPadding',
      'showBorder'
    ],
    containerAppearance: true
  }),
  TAB: schema({
    editable: ['label', 'parentId', 'showPadding', 'showBorder'],
    configKeys: ['showPadding', 'showBorder'],
    containerAppearance: true
  }),
  COLLAPSE: schema({
    editable: [
      'label',
      'parentId',
      'defaultExpanded',
      'accordion',
      'showPadding',
      'showBorder'
    ],
    configKeys: [
      'defaultExpanded',
      'accordion',
      'showPadding',
      'showBorder'
    ],
    containerAppearance: true
  }),
  TEXT: schema({
    editable: ['parentId', 'text', 'textStyle'],
    configKeys: ['text', 'textStyle']
  }),
  FIELD: schema({
    editable: [
      'label',
      'helpText',
      'helpTextMode',
      'parentId',
      'componentType',
      'required',
      'readonly',
      'hidden',
      'defaultValue',
      'placeholder',
      'dataSource',
      'componentProps',
      'validation',
      'modeAccess',
      'gridSpan',
      'events'
    ],
    fieldProperties: true,
    rules: true,
    dataSourceUsages: FIELD_DATA_SOURCE_USAGES,
    binding: true,
    gridSpan: true
  }),
  SUB_FORM: schema({
    editable: [
      'label',
      'parentId',
      'layout',
      'showPadding',
      'showBorder',
      'childFormRelease',
      'dataSource',
      'gridSpan',
      'componentType',
      'componentProps'
    ],
    configKeys: ['showPadding', 'showBorder'],
    dataSourceUsages: SUBFORM_DATA_SOURCE_USAGES,
    binding: true,
    childForm: true,
    gridSpan: true,
    containerAppearance: true
  }),
  REPEATER: schema({
    editable: [
      'label',
      'parentId',
      'layout',
      'showPadding',
      'showBorder',
      'childFormRelease',
      'dataSource',
      'gridSpan',
      'componentType',
      'componentProps'
    ],
    configKeys: ['showPadding', 'showBorder'],
    dataSourceUsages: SUBFORM_DATA_SOURCE_USAGES,
    binding: true,
    childForm: true,
    gridSpan: true,
    containerAppearance: true
  }),
  ACTION_SLOT: schema({
    editable: ['parentId', 'gridSpan'],
    configKeys: ['gridSpan'],
    gridSpan: true
  })
})

const UNKNOWN_FORM_NODE_PROPERTY_SCHEMA = schema({})

const FIELD_PROP_KEYS = Object.freeze([
  'fieldId',
  'fieldCode',
  'fieldName',
  'label',
  'helpText',
  'helpTextMode',
  'fieldType',
  'componentType',
  'placeholder',
  'defaultValue',
  'defaultValueMode',
  'defaultFormula',
  'gridSpan',
  'required',
  'readonly',
  'hidden',
  'componentProps'
])

const SUBFORM_PROP_KEYS = Object.freeze([
  'fieldId',
  'fieldCode',
  'fieldName',
  'label',
  'fieldType',
  'componentType',
  'gridSpan',
  'componentProps'
])

const cleanObject = value => {
  const result = {}
  Object.entries(value || {}).forEach(([key, item]) => {
    if (item !== undefined) result[key] = item
  })
  return result
}

const parseObject = value => {
  if (!value) return {}
  if (typeof value === 'object' && !Array.isArray(value)) return { ...value }
  try {
    const parsed = JSON.parse(value)
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed)
      ? parsed
      : {}
  } catch {
    return {}
  }
}

const hasEntries = value => Object.keys(value || {}).length > 0

const cloneValue = value => {
  if (Array.isArray(value)) return value.map(cloneValue)
  if (value && typeof value === 'object') {
    return Object.fromEntries(
      Object.entries(value).map(([key, item]) => [key, cloneValue(item)])
    )
  }
  return value
}

const hasMeaningfulValue = value => {
  if (value == null || value === '') return false
  if (Array.isArray(value)) return value.some(hasMeaningfulValue)
  if (typeof value === 'object') {
    return Object.values(value).some(hasMeaningfulValue)
  }
  return true
}

export function getFormFieldValidationCapabilities(value) {
  const fieldType = String(value || '').trim().toUpperCase()
  return Object.freeze({
    length: LENGTH_VALIDATION_FIELD_TYPES.has(fieldType),
    range: RANGE_VALIDATION_FIELD_TYPES.has(fieldType),
    format: FORMAT_VALIDATION_FIELD_TYPES.has(fieldType),
    pattern: PATTERN_VALIDATION_FIELD_TYPES.has(fieldType)
  })
}

export function normalizeFormFieldValidation(fieldType, value, fieldCode = '') {
  const capabilities = getFormFieldValidationCapabilities(fieldType)
  const normalized = parseObject(value)
  if (!capabilities.length) {
    delete normalized.minLength
    delete normalized.maxLength
  }
  if (!capabilities.range) {
    delete normalized.min
    delete normalized.max
  }
  if (!capabilities.format) {
    delete normalized.format
  }
  if (!capabilities.pattern) {
    delete normalized.pattern
  } else if (normalized.pattern == null
      || String(normalized.pattern).length === 0) {
    delete normalized.pattern
  } else {
    normalized.pattern = String(normalized.pattern)
  }
  if (normalized.uniqueness) {
    normalized.uniqueness = normalizeFormFieldUniqueness(
      normalized.uniqueness,
      fieldCode
    )
  }
  return normalized
}

export function getFormNodePropertySchema(value) {
  const nodeType = normalizeFormNodeType(value)
  return FORM_NODE_PROPERTY_SCHEMAS[nodeType]
    || UNKNOWN_FORM_NODE_PROPERTY_SCHEMA
}

export function formNodeSupports(value, capability) {
  return getFormNodePropertySchema(value)[capability] === true
}

export function getFormNodeDataSourceUsages(value) {
  return [...getFormNodePropertySchema(value).dataSourceUsages]
}

/**
 * 统一计算节点在表单行中的 24 栅格占位。
 *
 * ACTION_SLOT 在 grid 布局或显式 GRID 容器内读取 gridSpan；在 vertical /
 * horizontal 布局下继续保持历史整行行为，避免旧表单升级后按钮位置突变。
 */
export function resolveFormNodeLayoutSpan(
  node,
  layoutType = 'vertical',
  fallback = 24
) {
  const nodeType = normalizeFormNodeType(node)
  if (FIXED_FULL_WIDTH_NODE_TYPES.has(nodeType)) return 24

  const normalizedLayout = String(layoutType || 'vertical').toLowerCase()
  if (nodeType === 'ACTION_SLOT' && normalizedLayout !== 'grid') return 24
  if (normalizedLayout === 'vertical') return 24
  if (normalizedLayout === 'horizontal') return 12

  const props = node?.props && typeof node.props === 'object'
    ? node.props
    : {}
  const configured = node?.gridSpan ?? props.gridSpan ?? props.span
  return validGridSpan(configured, fallback)
}

function validGridSpan(value, fallback) {
  const number = Number(value)
  if (Number.isInteger(number) && number >= 1 && number <= 24) {
    return number
  }
  const fallbackNumber = Number(fallback)
  return Number.isInteger(fallbackNumber)
    && fallbackNumber >= 1
    && fallbackNumber <= 24
    ? fallbackNumber
    : 24
}

export function extractFormNodeComponentConfig(value, propsValue) {
  const nodeType = normalizeFormNodeType(value)
  const nodeSchema = getFormNodePropertySchema(nodeType)
  const props = parseObject(propsValue)
  const nested = parseObject(props.componentProps)
  // 历史节点没有外观字段；读取时补齐旧版视觉，避免设计器再次保存后意外换样式。
  const appearance = supportsFormContainerAppearance(nodeType)
    ? resolveFormContainerAppearance(nodeType, props)
    : {}
  if (nodeSchema.fieldProperties || nodeSchema.childForm) {
    return {
      ...nested,
      ...appearance
    }
  }
  if (nodeType === 'TEXT') {
    const text = props.text
      ?? props.content
      ?? nested.text
      ?? nested.content
    const textStyle = props.textStyle ?? nested.textStyle
    return cleanObject({ text, textStyle, modeAccess: props.modeAccess ?? nested.modeAccess, linkageRules: props.linkageRules ?? nested.linkageRules })
  }
  const config = nodeSchema.configKeys.reduce((result, key) => {
    if (props[key] !== undefined) {
      result[key] = props[key]
    } else if (nested[key] !== undefined) {
      result[key] = nested[key]
    }
    return result
  }, {})
  return {
    ...config,
    ...appearance
  }
}

export function mergeFormNodeFieldMetadata(
  entityFieldsValue,
  legacyFieldValue,
  propsValue,
  nodeKeyValue
) {
  const entityFields = Array.isArray(entityFieldsValue)
    ? entityFieldsValue
    : []
  const legacyField = legacyFieldValue
    && typeof legacyFieldValue === 'object'
    && !Array.isArray(legacyFieldValue)
    ? legacyFieldValue
    : {}
  const props = parseObject(propsValue)
  const fieldIds = [props.fieldId, legacyField.fieldId]
    .filter(value => value != null && value !== '')
    .map(String)
  const fieldCodes = [
    props.fieldCode,
    legacyField.fieldCode,
    nodeKeyValue
  ].filter(Boolean)

  const entityField = entityFields.find(field =>
    fieldIds.some(id =>
      String(field?.id ?? field?.fieldId ?? '') === id
    )
  ) || entityFields.find(field =>
    fieldCodes.includes(field?.fieldCode)
  )

  return {
    ...(entityField || {}),
    ...legacyField
  }
}

/**
 * 帮助说明三态决定渲染取哪一份文本：INHERIT 用实体字段说明、CUSTOM 用本节点文本、
 * NONE 本表单不展示。早期节点没有该属性，有自定义文本即视为 CUSTOM，避免升级后丢失配置。
 */
export function resolveHelpTextMode(mode, helpText) {
  if (mode === 'INHERIT' || mode === 'CUSTOM' || mode === 'NONE') return mode
  return helpText === undefined || helpText === null || helpText === '' ? 'INHERIT' : 'CUSTOM'
}

function buildFieldProps(field, componentProps) {
  const helpTextMode = resolveHelpTextMode(field.helpTextMode, field.helpText)
  const source = {
    fieldId: field.fieldId,
    fieldCode: field.fieldCode,
    fieldName: field.fieldName,
    label: field.fieldLabel,
    // 只有自定义模式才持久化文本；继承与不显示都清空，避免留下会让模式推断摇摆的旧值。
    helpText: helpTextMode === 'CUSTOM' ? field.helpText || undefined : undefined,
    helpTextMode,
    fieldType: normalizeFormNodeFieldType(
      field.fieldType,
      field.componentType
    ),
    componentType: field.componentType,
    placeholder: field.placeholder,
    // 显式来源清除旧静态值，防止兼容用的平铺字段继续继承上次发布的旧值。
    defaultValue: !field.defaultValueMode || field.defaultValueMode === 'fixed' ? field.defaultValue : null,
    defaultValueMode: field.defaultValueMode,
    defaultFormula: field.defaultFormula,
    gridSpan: field.gridSpan,
    required: field.isRequired === 1,
    readonly: field.isReadonly === 1,
    hidden: field.isHidden === 1,
    componentProps
  }
  return cleanObject(
    Object.fromEntries(
      FIELD_PROP_KEYS.map(key => [key, source[key]])
    )
  )
}

function buildSubFormProps(field, componentProps) {
  const nodeType = normalizeFormNodeType(field?.nodeType || field?.fieldType)
  const childFormId = field.childFormId || field.refFormId || ''
  const source = {
    fieldId: field.fieldId,
    fieldCode: field.fieldCode,
    fieldName: field.fieldName,
    label: field.fieldLabel,
    fieldType: 'SUB_FORM',
    componentType: field.componentType || 'sub_form',
    gridSpan: field.gridSpan,
    componentProps
  }
  return cleanObject({
    ...Object.fromEntries(
      SUBFORM_PROP_KEYS.map(key => [key, source[key]])
    ),
    ...(childFormId
      ? {
          childFormId,
          refFormId: childFormId,
          publishedFormId: childFormId
        }
      : {})
  })
}

/**
 * 保存时清除已下线的自由接口配置，即使用户未打开引用或联动面板也不会再次写回。
 * 仅处理平台拥有的配置层级，保留扩展组件的业务参数，并且不修改输入草稿。
 */
function omitRetiredFieldApiConfig(componentProps) {
  for (const key of ['childFormReleaseId', 'childFormReleaseVersion', 'refFormReleaseId', 'refFormReleaseVersion', 'publishedFormReleaseId', 'publishedFormReleaseVersion']) {
    delete componentProps[key]
    if (componentProps.subFormConfig) {
      componentProps.subFormConfig = { ...componentProps.subFormConfig }
      delete componentProps.subFormConfig[key]
    }
  }
  if (componentProps.refConfig && typeof componentProps.refConfig === 'object') {
    componentProps.refConfig = { ...componentProps.refConfig }
    delete componentProps.refConfig.apiUrl
    delete componentProps.refConfig.apiParams
    delete componentProps.refConfig.apiResultField
  }
  if (componentProps.linkageRules && typeof componentProps.linkageRules === 'object') {
    componentProps.linkageRules = { ...componentProps.linkageRules }
    delete componentProps.linkageRules.valueApi
  }
  return componentProps
    }

export function buildFormNodeProps(field, componentPropsValue = {}) {
  const nodeType = normalizeFormNodeType(field?.nodeType || field?.fieldType)
  const nodeSchema = getFormNodePropertySchema(nodeType)
  const parsedComponentProps = omitRetiredFieldApiConfig(parseObject(componentPropsValue))
  const componentProps = nodeType === 'TEXT'
    ? extractFormNodeComponentConfig(nodeType, parsedComponentProps)
    : parsedComponentProps
  if (nodeType === 'FIELD') {
    return buildFieldProps(field, componentProps)
  }
  if (nodeType === 'SUB_FORM' || nodeType === 'REPEATER') {
    return buildSubFormProps(field, componentProps)
  }
  const label = field.fieldLabel || field.fieldName || field.fieldCode || field.nodeKey
  const props = { label }
  nodeSchema.configKeys.forEach(key => {
    // 栅格滑块编辑的是节点顶层投影；它必须覆盖加载时保留在 componentProps
    // 里的旧值，否则 ACTION_SLOT 调整后保存仍会写回原宽度。
    const value = key === 'gridSpan' && nodeSchema.gridSpan
      ? (field.gridSpan ?? componentProps[key])
      : componentProps[key]
    if (value !== undefined) props[key] = value
  })
  return cleanObject(props)
}

function buildDataSourceBindings(field, allowedUsages, componentProps) {
  const allowed = new Set(allowedUsages)
  const existingBindings = Object.entries(
    parseObject(field.dataSourceBindings)
  ).reduce((result, [key, binding]) => {
    const usage = String(key || '').trim().toUpperCase()
    if (allowed.has(usage) && hasMeaningfulValue(binding)
        && binding && typeof binding === 'object' && !Array.isArray(binding)) {
      const normalized = cloneValue(binding)
      delete normalized.serviceId
      delete normalized.operationCode
      // 历史 pair 只能读取；没有完成 ID 迁移的绑定不会被再次保存。
      if (normalized.extensionId) result[usage] = normalized
    }
    return result
  }, {})
  const requestedUsage = String(field.dataSourceUsage || '').toUpperCase()
  const usage = allowed.has(requestedUsage) ? requestedUsage : ''
  function applyDraft(key, extensionId, inputMappingText, outputMappingText) {
    if (extensionId) {
      existingBindings[key] = {
        ...existingBindings[key],
        extensionId,
        inputMapping: parseObject(inputMappingText),
        outputMapping: parseObject(outputMappingText)
      }
    } else {
      delete existingBindings[key]
    }
  }
  if (usage) {
    applyDraft(usage, field.interfaceExtensionId, field.dataSourceInputMappingText, field.dataSourceOutputMappingText)
  }
  // 默认值弹窗独立编辑，但发布时仍需保留原绑定的模式和扩展元数据。
  if (allowed.has('FIELD_DEFAULT') && field.defaultDataSourceDraft) {
    const { extensionId, inputMappingText, outputMappingText } = field.defaultDataSourceDraft
    applyDraft('FIELD_DEFAULT', extensionId, inputMappingText, outputMappingText)
  }
  if (allowed.has('FIELD_OPTIONS') && field.componentType === 'cascader') {
    // 级联专用编辑器仍写入发布契约中的 FIELD_OPTIONS；静态树不会附带接口。
    const draft = field.cascaderDataSourceDraft
    if (parseObject(componentProps).cascaderSource !== 'INTERFACE') delete existingBindings.FIELD_OPTIONS
    else if (draft) applyDraft('FIELD_OPTIONS', draft.extensionId, draft.inputMappingText, draft.outputMappingText)
  }
  return existingBindings
}

function buildClearFields(
  nodeSchema,
  payload,
  bindingType,
  clearParentId
) {
  const clearFields = new Set()
  if (clearParentId) clearFields.add('parentId')
  if (!payload.componentVersion) {
    clearFields.add('componentVersion')
    clearFields.add('snapshotVersion')
  }
  if (!nodeSchema.rules) clearFields.add('rules')
  if (!nodeSchema.dataSourceUsages.length || !payload.dataSourceBindings) {
    clearFields.add('dataSourceBindings')
  }
  if (!nodeSchema.childForm || !payload.childFormId) {
    clearFields.add('childFormId')
  }
  if (!nodeSchema.childForm || !payload.childFormReleaseId) {
    clearFields.add('childFormReleaseId')
    clearFields.add('childFormReleaseVersion')
  }
  if (!nodeSchema.binding || bindingType === 'NONE') {
    clearFields.add('bindingRef')
  }
  return [...clearFields]
}

export function resolveFormNodeBinding(field, nodeTypeValue) {
  const nodeType = normalizeFormNodeType(
    nodeTypeValue || field?.nodeType || field?.fieldType
  )
  const nodeSchema = getFormNodePropertySchema(nodeType)
  if (!nodeSchema.binding) {
    return {
      bindingType: 'NONE',
      bindingRef: null
    }
  }

  const explicitBindingType = String(field?.bindingType || '')
    .trim()
    .toUpperCase()
  const explicitBindingRef = field?.bindingRef || null
  const relationRef = field?.relationCode
    || (explicitBindingType === 'RELATION' ? explicitBindingRef : null)

  // 子表单的数据语义来自实体关系；旧的 ENTITY_FIELD 绑定不能覆盖关系元数据。
  if (nodeType === 'SUB_FORM' || nodeType === 'REPEATER') {
    return relationRef
      ? {
          bindingType: 'RELATION',
          bindingRef: relationRef
        }
      : {
          bindingType: 'NONE',
          bindingRef: null
        }
  }

  const inferredBindingType = field?.relationCode
    ? 'RELATION'
    : (field?.fieldId ? 'ENTITY_FIELD' : 'NONE')
  // 只为尚未保存的新实体字段补齐占位绑定。历史节点的 NONE 是已持久化的身份，
  // 加载或全量保存时改成 ENTITY_FIELD 会触发后端绑定锁；历史字段由运行时兼容读取。
  const newEntityBinding = !(Number(field?.revision) > 0)
    && nodeType === 'FIELD' && explicitBindingType === 'NONE'
    && field?.fieldId && field?.fieldCode && !field?.relationCode
  const bindingType = newEntityBinding ? 'ENTITY_FIELD' : (explicitBindingType || inferredBindingType)
  const inferredBindingRef = bindingType === 'RELATION'
    ? field?.relationCode
    : field?.fieldCode
  return {
    bindingType,
    bindingRef: bindingType === 'NONE'
      ? null
      : (newEntityBinding ? field.fieldCode : (explicitBindingRef || inferredBindingRef || null))
  }
}

export function buildFormNodePayload(
  field,
  {
    componentProps = {},
    forPatch = false
  } = {}
) {
  const nodeType = normalizeFormNodeType(field?.nodeType || field?.fieldType)
  const nodeSchema = getFormNodePropertySchema(nodeType)
  const { bindingType, bindingRef } =
    resolveFormNodeBinding(field, nodeType)
  const childFormId = nodeSchema.childForm
    ? (field.childFormId || field.refFormId || '')
    : ''
  const dataSourceBindings = buildDataSourceBindings(
    field,
    nodeSchema.dataSourceUsages,
    componentProps
  )
  const hasParentId = Object.prototype.hasOwnProperty.call(field, 'parentId')
  const payload = {
    props: buildFormNodeProps(field, componentProps),
    orderKey: field.orderKey
  }
  if (!forPatch || hasParentId) {
    payload.parentId = field.parentId || null
  }
  if (!forPatch) {
    Object.assign(payload, {
      id: field.id,
      nodeKey: field.nodeKey || field.fieldCode || `node_${field.id}`,
      nodeType,
      bindingType,
      bindingRef,
      legacyProps: field.legacyProps || {}
    })
  }
  // 所有可选组件共用 componentType；版本只锁定所选实现，不再保存第二个组件名称。
  if (nodeSchema.editable.includes('componentType') && field.componentVersion) {
    payload.componentVersion = field.componentVersion
    payload.snapshotVersion = field.snapshotVersion || 1
  }
  if (nodeSchema.rules) {
    const rules = {
      validation: normalizeFormFieldValidation(
        field.fieldType,
        field.validationRules,
        field.fieldCode || field.bindingRef || field.nodeKey
      ),
      extension: parseObject(field.extensionConfig)
    }
    if (hasMeaningfulValue(rules)) {
      payload.rules = rules
    }
  }
  if (hasEntries(dataSourceBindings)) {
    payload.dataSourceBindings = dataSourceBindings
  }
  if (nodeSchema.childForm && childFormId) {
    payload.childFormId = childFormId
  }
  if (forPatch) {
    payload.clearFields = buildClearFields(
      nodeSchema,
      payload,
      bindingType,
      hasParentId && payload.parentId == null
    )
    if (nodeSchema.rules && !payload.rules) {
      payload.clearFields.push('rules')
    }
  }
  return payload
}
