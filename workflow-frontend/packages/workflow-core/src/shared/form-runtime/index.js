export const SYSTEM_FIELD_CODES = [
  'id',
  'name',
  'code',
  'status',
  'processInstanceId',
  'processStatus',
  'processStartTime',
  'processEndTime',
  'currentTaskId',
  'currentTaskName',
  'currentTaskAssignee',
  'submitterId',
  'submitterName',
  'deptId',
  'submitTime',
  'create_time',
  'update_time',
  'create_by',
  'update_by',
  'deleted'
]

export const SYSTEM_FIELDS = new Set(SYSTEM_FIELD_CODES)

export function normalizeEntityRecordForForm(record = {}) {
  const result = {
    ...(record?.data && typeof record.data === 'object' ? record.data : {})
  }
  SYSTEM_FIELD_CODES.forEach((fieldCode) => {
    const value = record?.[fieldCode]
    if (value !== null && value !== undefined) {
      result[fieldCode] = value
    }
  })
  return result
}

export function filterRuntimeFormSubmissionData(
  data = {},
  form = {},
  entityFields = []
) {
  const result = {
    ...(data && typeof data === 'object' ? data : {})
  }
  const declaredFieldCodes = collectRuntimeFormFieldCodes(form)
  entityFields
    .filter(isRelationEntityField)
    .map(getFieldKey)
    .filter(Boolean)
    .forEach((fieldCode) => {
      if (!declaredFieldCodes.has(fieldCode)) {
        delete result[fieldCode]
      }
    })
  return result
}

export function getFieldKey(field) {
  return String(field?.fieldCode || field?.fieldKey || field?.fieldId || field?.id || '')
}

export function collectRuntimeFormFieldCodes(form = {}) {
  const fieldCodes = new Set()
  const addFieldCode = (value) => {
    const fieldCode = String(value || '').trim()
    if (fieldCode) fieldCodes.add(fieldCode)
  }

  ;(form?.fields || []).forEach((field) => {
    addFieldCode(getFieldKey(field))
  })
  ;(form?.nodes || []).forEach((node) => {
    const props = parseRuntimeObject(
      node?.propsDocument || node?.props || node?.legacyPropsDocument
    )
    addFieldCode(props?.fieldCode)
    if (String(node?.bindingType || '').toUpperCase() === 'ENTITY_FIELD') {
      addFieldCode(node?.bindingRef)
    }
  })
  return fieldCodes
}

export function parseRuntimeDefaultValue(value) {
  if (value == null || typeof value !== 'string') return value
  const normalized = value.trim()
  if (!normalized) return value
  try {
    return JSON.parse(normalized)
  } catch {
    return value
  }
}

/** 合并实体与表单字段初值。表单的显式来源可以取消实体静态值，给公式或接口留出取值机会。 */
export function applyRuntimeFieldDefaults(target = {}, form = {}, entityFields = [], { isNew = true } = {}) {
  const defaultsByField = new Map()
  const entityDefaults = new Map()
  const addFieldDefault = (field = {}) => {
    const fieldKey = getFieldKey(field)
    if (field.isDisplayOnly || !fieldKey) return
    const mode = field.defaultValueMode
    if (mode) {
      defaultsByField.delete(fieldKey)
      if (!isNew) return
      if (mode === 'inherit' && entityDefaults.has(fieldKey)) defaultsByField.set(fieldKey, entityDefaults.get(fieldKey))
      if (mode !== 'fixed') return
    }
    if (field.defaultValue != null && field.defaultValue !== '') {
      defaultsByField.set(fieldKey, mode === 'fixed' ? field.defaultValue : parseRuntimeDefaultValue(field.defaultValue))
    }
  }

  entityFields.forEach(addFieldDefault)
  defaultsByField.forEach((value, fieldKey) => entityDefaults.set(fieldKey, value))
  ;(form?.fields || []).forEach(addFieldDefault)
  ;(form?.nodes || []).forEach(node => {
    const nodeType = String(node?.nodeType || '').toUpperCase()
    if (!['FIELD', 'SUB_FORM', 'REPEATER'].includes(nodeType) || (nodeType === 'FIELD' && node.bindingType === 'NONE')) return
    const props = typeof node?.propsDocument === 'string'
      ? parseRuntimeDefaultValue(node.propsDocument)
      : (node?.propsDocument || node?.props || {})
    if (!props || typeof props !== 'object' || Array.isArray(props)) return
    addFieldDefault(props)
  })

  defaultsByField.forEach((value, fieldKey) => {
    if (target[fieldKey] == null || target[fieldKey] === '') {
      target[fieldKey] = value
    }
  })
  return target
}

export function isSystemField(fieldOrCode) {
  const fieldCode = typeof fieldOrCode === 'string' ? fieldOrCode : getFieldKey(fieldOrCode)
  return SYSTEM_FIELDS.has(fieldCode)
}

function isAuditUserReference(field) {
  return field?.isSystem !== false && String(field?.refEntityType).toUpperCase() === 'USER'
    && ['create_by', 'update_by'].includes(getFieldKey(field))
}

/** 审计列保留原始身份；用户目录缺少对应记录时仍可显示系统标记或历史值。 */
export function auditUserReferenceFallback(field, value) {
  if (!isAuditUserReference(field) || value == null || value === '') return undefined
  return value === 'system' ? '系统' : String(value)
}

/** 历史表单沿用发布时的布局和组件。审计回显使用当前实体目录的目标和写保护。 */
export function auditUserReferenceProps(metadata) {
  if (!isAuditUserReference(metadata) || metadata.isSystem !== true) return {}
  return { refEntityType: 'USER', refEntityId: metadata.refEntityId, isReadonly: 1 }
}

export function getFieldModelPath(fieldOrCode) {
  const fieldCode = typeof fieldOrCode === 'string' ? fieldOrCode : getFieldKey(fieldOrCode)
  return isSystemField(fieldCode) ? fieldCode : `data.${fieldCode}`
}

function isRelationEntityField(field = {}) {
  return [
    'SUB_FORM',
    'SUBFORM',
    'REPEATER'
  ].includes(String(field?.fieldType || '').trim().toUpperCase())
}

function parseRuntimeObject(value) {
  if (!value) return {}
  if (typeof value === 'object' && !Array.isArray(value)) return value
  if (typeof value !== 'string') return {}
  try {
    const parsed = JSON.parse(value)
    return parsed && typeof parsed === 'object' && !Array.isArray(parsed)
      ? parsed
      : {}
  } catch {
    return {}
  }
}

export function isRuntimeFormReadonly(form) {
  return form?.isReadonly === true || form?.isReadonly === 1 || form?.isReadonly === '1'
}

export function isRuntimeFieldReadonly(field, forceReadonly = false, mode = 'view') {
  return isFieldReadonlyForMode(field, mode, forceReadonly)
}

export function isRuntimeFieldVisible(field, mode = 'view') {
  return isFieldVisibleForMode(field, mode)
}

export { buildRuntimeFieldRules }
export {
  buildFormDataSourceExecutionRequest,
  createFormDataSourceRuntime,
  getClientBeforeSubmitBindings,
  isClientPrevalidationBinding,
  getFormDataSourceBindings
} from './dataSourceRuntime.js'
export {
  FORM_DATA_SOURCE_USAGE_OPTIONS,
  assertUniqueFormDataSourceOutputTargets,
  countFormDataSourceBindings,
  formatFormDataSourceBindingSummary,
  getFormDataSourceBindingStepLabel,
  totalFormDataSourceBindings
} from './formDataSourceBindings.js'
export { resolveRuntimeFormTabLayout } from './runtimeFormTabs.js'

export function normalizeRuntimeFormConfigs(progressRes) {
  if (Array.isArray(progressRes?.formConfigs) && progressRes.formConfigs.length > 0) {
    return [progressRes.formConfigs[0]]
  }
  return progressRes?.formConfig ? [progressRes.formConfig] : []
}

export function mergeRuntimeFormConfigs(configs) {
  if (!configs || configs.length === 0) return null
  return configs[0]
}
import {
  buildRuntimeFieldRules,
  isFieldReadonlyForMode,
  isFieldVisibleForMode
} from '../config-runtime/index.js'
