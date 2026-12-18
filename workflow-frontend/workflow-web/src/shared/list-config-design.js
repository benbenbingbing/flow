import { mappedFieldCode, supportsCellAction } from './list-cell-action.js'
import { toolbarSelectionRequirement } from './list-selection.js'

export function listScopeBindingFingerprint(policyIds = []) {
  return JSON.stringify(
    [...new Set((policyIds || []).filter(Boolean).map(String))].sort()
  )
}

export function listMetadataFingerprint(config, viewConfig) {
  return JSON.stringify({
    listName: config.listName || '',
    description: config.description || '',
    isDefault: Boolean(config.isDefault),
    customComponent: config.customComponent || '',
    dataScopeMode: config.dataScopeMode || 'INHERIT',
    accessPermissionCode: config.accessPermissionCode || '',
    selectionMode: config.selectionMode || 'NONE',
    selectionValueField: config.selectionValueField || 'id',
    selectionReturnMappingsText: config.selectionReturnMappingsText || '',
    fixedFilterConfig: config.fixedFilterConfig || '',
    viewConfig
  })
}

export function listMetadataDetailEntries(config, viewConfig) {
  return [
    { key: 'listName', label: '列表设置：列表名称', value: config.listName || '' },
    { key: 'description', label: '列表设置：列表说明', value: config.description || '' },
    { key: 'isDefault', label: '列表设置：默认列表', value: Boolean(config.isDefault) },
    { key: 'dataScopeMode', label: '列表设置：数据范围模式', value: config.dataScopeMode || 'INHERIT' },
    { key: 'accessPermissionCode', label: '列表设置：访问权限码', value: config.accessPermissionCode || '' },
    { key: 'selectionMode', label: '列表设置：选择模式', value: config.selectionMode || 'NONE' },
    { key: 'selectionValueField', label: '列表设置：返回值字段', value: config.selectionValueField || 'id' },
    { key: 'selectionReturnMappingsText', label: '列表设置：附加返回字段', value: config.selectionReturnMappingsText || '' },
    { key: 'fixedFilterConfig', label: '列表设置：访问范围／固定条件', value: config.fixedFilterConfig || '' },
    { key: 'search.defaultVisibleCount', label: '列表设置：收起时显示条件数', value: viewConfig.search.defaultVisibleCount },
    { key: 'search.collapsible', label: '列表设置：启用查询区折叠', value: viewConfig.search.collapsible },
    { key: 'search.labelWidth', label: '列表设置：查询区标签宽度', value: viewConfig.search.labelWidth },
    { key: 'table.stripe', label: '列表设置：斑马纹', value: viewConfig.table.stripe },
    { key: 'table.border', label: '列表设置：表格边框', value: viewConfig.table.border },
    { key: 'table.showIndex', label: '列表设置：序号列', value: viewConfig.table.showIndex },
    { key: 'table.size', label: '列表设置：表格尺寸', value: viewConfig.table.size },
    { key: 'table.headerStyle', label: '列表设置：表头样式', value: viewConfig.table.headerStyle || {} },
    { key: 'table.defaultSorts', label: '列表设置：默认排序', value: viewConfig.table.defaultSorts || [] },
    { key: 'pagination.pageSize', label: '列表设置：默认每页', value: viewConfig.pagination.pageSize },
    { key: 'pagination.pageSizes', label: '列表设置：分页选项', value: viewConfig.pagination.pageSizes },
    { key: 'customComponent', label: '列表设置：自定义列表组件', value: config.customComponent || '' },
    { key: 'customComponentProps', label: '列表设置：组件参数', value: viewConfig.customComponentProps }
  ]
}

const LIST_BUTTON_DEFAULT_TYPES = Object.freeze({
  create: 'primary',
  import: 'default',
  exportSelected: 'default',
  exportAll: 'default',
  batchDelete: 'danger',
  view: 'primary',
  edit: 'primary',
  approve: 'warning',
  delete: 'danger'
})

// 导入按实体默认 Excel 方案执行；模板只提供入口，必须由列表设计者主动启用。
export const LIST_IMPORT_BUTTON_PRESET = Object.freeze({
  key: 'import', type: 'built-in', label: '导入', icon: 'Upload',
  buttonType: 'default', sort: 5, enabled: false, perm: ''
})

/**
 * 仅在列表设计器中补齐历史草稿缺少的导入入口，不修改已发布列表的运行时按钮。
 * 保留已有按钮的启用状态、权限、顺序和稳定 ID，新增入口追加到末尾避免打乱用户排序。
 */
export function ensureListToolbarImportButton(buttons = []) {
  const result = buttons.map(button => ({ ...button }))
  if (!result.some(button => button.key === 'import')) {
    const maxSort = Math.max(0, ...result.map(button => Number(button.sort) || 0))
    result.push({
      ...LIST_IMPORT_BUTTON_PRESET,
      sort: maxSort + 1,
      orderKey: calculateListActionOrderKey(result, result.length)
    })
  }
  return result
}

export function getListButtonDefaultType(buttonOrKey) {
  const key = typeof buttonOrKey === 'string'
    ? buttonOrKey
    : buttonOrKey?.key || buttonOrKey?.buttonKey
  return LIST_BUTTON_DEFAULT_TYPES[key] || 'default'
}

export function resolveListButtonType(button = {}) {
  return button.buttonType
    || button.styleType
    || getListButtonDefaultType(button)
}

export function withListButtonTypeDefault(button = {}) {
  return {
    ...button,
    buttonType: resolveListButtonType(button)
  }
}

export function normalizeListActionForSave(button, position) {
  const actionParams = {}
  for (const key of [
    'targetEntityCode', 'targetListKey', 'presentation', 'selectionMode',
    'openListTitle', 'relationKey', 'selectionHandler',
    'targetFormId', 'targetFormMode', 'compositionKey', 'parameterMappings'
  ]) {
    if (button[key] !== undefined && button[key] !== '') actionParams[key] = button[key]
  }
  if (position === 'TOOLBAR' && button.type === 'custom') {
    actionParams.selectionRequirement = toolbarSelectionRequirement(button)
  }
  // 缺失即开启；只保存显式关闭，兼容旧配置且不产生批量默认值变更。
  if (button.type === 'custom' && button.showLoading === false) {
    actionParams.showLoading = false
  }
  // 映射属于行按钮；清空字段或切换为组件按钮时一并清除隐藏标记。
  if (position === 'ROW' && supportsCellAction(button) && mappedFieldCode(button)) {
    actionParams.mappedFieldCode = mappedFieldCode(button)
    actionParams.hideWhenMapped = button.hideWhenMapped === true
  }
  return {
    expectedRevision: button.id ? button.revision : null,
    position,
    buttonKey: button.key,
    buttonType: button.type,
    buttonLabel: button.label,
    icon: button.icon || '',
    styleType: resolveListButtonType(button),
    linkMode: button.link === true,
    customMode: button.customMode || '',
    handlerCode: button.customHandler || '',
    permissionCode: button.perm || '',
    enabled: button.enabled !== false,
    sortOrder: Number(button.sort || 0),
    orderKey: button.orderKey || (Number(button.sort || 0) + 1) * 1000000,
    actionParams,
    availabilityRule: button.availabilityRule || null,
    templateId: button.templateId || null,
    templateVersion: button.templateVersion || null,
    localOverridesDocument: button.localOverridesDocument || button.localOverrides || null,
    clearFields: [
      ...(button.templateId
        ? []
        : ['templateId', 'templateVersion', 'localOverridesDocument']),
      ...(!button.availabilityRule ? ['availabilityRuleDocument'] : [])
    ]
  }
}

export function listActionFingerprint(button, position) {
  const normalized = normalizeListActionForSave(button, position)
  delete normalized.expectedRevision
  return JSON.stringify(normalized)
}

export function listActionBaselineKey(button, position) {
  return `${position}:${button.id || button.key || button.buttonKey || 'new'}`
}

export function calculateListActionOrderKey(buttons, index) {
  const previous = buttons.slice(0, index).reverse()
    .map(item => Number(item.orderKey))
    .find(orderKey => Number.isFinite(orderKey) && orderKey > 0)
  const next = buttons.slice(index + 1)
    .map(item => Number(item.orderKey))
    .find(orderKey => Number.isFinite(orderKey) && orderKey > 0)
  if (previous && next && next - previous > 1) {
    return previous + Math.floor((next - previous) / 2)
  }
  if (previous) return previous + 1000000
  if (next) return Math.max(1, Math.floor(next / 2))
  return (index + 1) * 1000000
}

export function describeListPublishChanges(diff) {
  const labels = { ADDED: '新增：', UPDATED: '修改：', MOVED: '移动：', REMOVED: '删除：' }
  const items = (diff.changedItems || []).slice(0, 8)
    .map(item => `${labels[item.changeType] || '修改：'}${item.label || item.id}`)
  if (!items.length) return diff.changedSections?.join('、') || '当前列表草稿'
  const remaining = Math.max(0, (diff.changedItems?.length || 0) - items.length)
  return `${items.join('、')}${remaining ? `等 ${remaining + items.length} 项` : ''}`
}
