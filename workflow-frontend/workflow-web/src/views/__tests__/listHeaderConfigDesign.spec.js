import test from 'node:test'
import assert from 'node:assert/strict'
import { extractSfcFunctions } from '../../../scripts/test-sfc-functions.mjs'
import { normalizeListDefaultSorts, LIST_DEFAULT_SORT_LIMIT } from '../../shared/list-default-sort.js'
import { sanitizeListHeaderStyle, resolveListHeaderTooltip, resolveListHeaderCellStyle } from '../../shared/list-header-style.js'
import { listMetadataDetailEntries, listMetadataFingerprint } from '../../shared/list-config-design.js'

const sfc = new URL('../EntityListConfigDesign.vue', import.meta.url)
const ref = value => ({ value })

function designScope(viewConfig, overrides = {}) {
  const scope = {
    viewConfig,
    LIST_DEFAULT_SORT_LIMIT,
    normalizeListDefaultSorts,
    sanitizeListHeaderStyle,
    ...overrides
  }
  return {
    ...scope,
    ...extractSfcFunctions(sfc, [
      'createDefaultViewConfig',
      'mergeViewConfig',
      'prepareViewConfigForSave',
      'isDefaultSortFieldUsed',
      'addDefaultSort',
      'updateDefaultSortField',
      'updateDefaultSortDirection',
      'removeDefaultSort',
      'moveDefaultSort',
      'clearGlobalHeaderStyle',
      'resetGlobalHeaderStyle'
    ], scope)
  }
}

test('加载与保存列表视图配置时清理默认排序和全局表头样式', () => {
  const page = designScope(ref({}))
  const merged = page.mergeViewConfig({
    table: {
      headerStyle: { backgroundColor: '#F5F7FA', shadow: 'none', fontSize: 25 },
      defaultSorts: [
        { field: 'priority', direction: 'desc' },
        { field: 'priority', direction: 'ASC' },
        { field: '', direction: 'ASC' },
        { field: 'amount', direction: 'desc' },
        { field: 'extra', direction: 'ASC' }
      ]
    }
  })
  assert.deepEqual(merged.table.headerStyle, { backgroundColor: '#F5F7FA' })
  assert.deepEqual(merged.table.defaultSorts, [
    { field: 'priority', direction: 'DESC' },
    { field: 'amount', direction: 'DESC' },
    { field: 'extra', direction: 'ASC' }
  ])

  page.viewConfig.value = {
    table: {
      headerStyle: { textColor: 'url(x)', bold: true },
      defaultSorts: [{ field: '', direction: 'ASC' }, { field: ' priority ', direction: 'desc' }]
    }
  }
  const saved = page.prepareViewConfigForSave()
  assert.deepEqual(saved.table.headerStyle, { bold: true })
  assert.deepEqual(saved.table.defaultSorts, [{ field: 'priority', direction: 'DESC' }])
})

test('默认排序编辑限制 3 项、字段冲突检测、移动和删除保持顺序', () => {
  const page = designScope(ref({ table: { defaultSorts: [] } }))
  page.addDefaultSort()
  page.addDefaultSort()
  page.addDefaultSort()
  page.addDefaultSort()
  assert.equal(page.viewConfig.value.table.defaultSorts.length, 3)
  page.updateDefaultSortField(0, 'priority')
  page.updateDefaultSortDirection(0, 'DESC')
  page.updateDefaultSortField(1, 'priority')
  page.updateDefaultSortField(2, 'amount')
  assert.equal(page.isDefaultSortFieldUsed('priority', 0), true)
  assert.equal(page.isDefaultSortFieldUsed('amount', 0), true)
  assert.equal(page.isDefaultSortFieldUsed('missing', 0), false)
  page.updateDefaultSortDirection(2, 'ASC')
  assert.deepEqual(page.viewConfig.value.table.defaultSorts.map(item => item.direction), ['DESC', 'ASC', 'ASC'])
  page.moveDefaultSort(2, -1)
  assert.deepEqual(page.viewConfig.value.table.defaultSorts, [
    { field: 'priority', direction: 'DESC' },
    { field: 'amount', direction: 'ASC' },
    { field: 'priority', direction: 'ASC' }
  ])
  page.removeDefaultSort(1)
  assert.deepEqual(page.viewConfig.value.table.defaultSorts.map(item => item.field), ['priority', 'priority'])
})

test('全局表头样式可单项清除或整体恢复默认', () => {
  const page = designScope(ref({
    table: { headerStyle: { backgroundColor: '#F5F7FA', textColor: '#303133', bold: true, fontSize: 14 } }
  }))
  page.clearGlobalHeaderStyle('backgroundColor')
  assert.deepEqual(sanitizeListHeaderStyle(page.viewConfig.value.table.headerStyle), {
    textColor: '#303133', bold: true, fontSize: 14
  })
  page.resetGlobalHeaderStyle()
  assert.deepEqual(page.viewConfig.value.table.headerStyle, {})
})

function fieldEditor(field, editingColumnConfig, options = {}) {
  const saved = []
  const scope = {
    editingField: ref(field),
    editingColumnConfig: ref(editingColumnConfig),
    editingDataSourceConfig: ref({}),
    editingRenderConfig: ref({}),
    editingQueryConfig: ref({}),
    editingHeaderStyleEnabled: ref(options.headerStyleEnabled === true),
    fieldConfigDialogVisible: ref(true),
    supportsEntityFieldQuery: () => true,
    sanitizeListHeaderStyle,
    stringifyConfig: JSON.stringify,
    saveCurrentField: async value => { saved.push(JSON.parse(JSON.stringify(value))); return true }
  }
  return {
    ...extractSfcFunctions(sfc, ['saveFieldAdvancedConfig'], scope),
    saved,
    scope
  }
}

test('保存当前列写入列头说明并在未启用样式覆盖时移除列级样式', async () => {
  const field = { fieldId: 'field-1', fieldCode: 'amount', dataSourceType: 'ENTITY_FIELD' }
  const page = fieldEditor(field, {
    sortable: true,
    headerTooltip: '  含税金额，单位：元  ',
    headerStyle: { backgroundColor: '#ECF5FF', bold: true }
  })
  await page.saveFieldAdvancedConfig()
  assert.deepEqual(JSON.parse(page.saved[0].columnConfig), {
    sortable: true,
    headerTooltip: '含税金额，单位：元'
  })
  assert.equal('headerStyle' in JSON.parse(page.saved[0].columnConfig), false)

  const withStyle = fieldEditor(field, {
    sortable: true,
    headerTooltip: '   ',
    headerStyle: { backgroundColor: '#ECF5FF', textColor: 'url(x)', fontSize: 16 }
  }, { headerStyleEnabled: true })
  await withStyle.saveFieldAdvancedConfig()
  const saved = JSON.parse(withStyle.saved[0].columnConfig)
  assert.deepEqual(saved, { sortable: true, headerStyle: { backgroundColor: '#ECF5FF', fontSize: 16 } })
})

function previewHeaderScope(fields) {
  const scope = {
    viewConfig: ref({ table: { headerStyle: { backgroundColor: '#F5F7FA', textColor: '#303133' } } }),
    previewListFields: { value: fields },
    entityFields: ref([{ id: 'field-1', fieldCode: 'amount', helpText: '实体金额帮助' }]),
    safeParseConfig: value => value && typeof value === 'object' ? value : JSON.parse(value || '{}'),
    resolveListHeaderCellStyle,
    resolveListHeaderTooltip
  }
  return {
    ...scope,
    ...extractSfcFunctions(sfc, ['previewHeaderTooltip', 'getPreviewHeaderCellStyle'], scope)
  }
}

test('预览表头按列覆盖全局样式并使用草稿列说明', () => {
  const fields = [
    { fieldId: 'field-1', fieldCode: 'amount', fieldName: '金额', columnConfig: JSON.stringify({
      headerTooltip: '金额说明', headerStyle: { backgroundColor: '#ECF5FF' }
    }) },
    { fieldId: 'field-2', fieldCode: 'remark', fieldName: '备注', columnConfig: '{}' }
  ]
  const page = previewHeaderScope(fields)
  assert.deepEqual(page.getPreviewHeaderCellStyle({ column: { property: 'amount' } }), {
    backgroundColor: '#ECF5FF', color: '#303133'
  })
  assert.deepEqual(page.getPreviewHeaderCellStyle({ column: { property: 'remark' } }), {
    backgroundColor: '#F5F7FA', color: '#303133'
  })
  assert.equal(page.previewHeaderTooltip(fields[0]), '金额说明')
  assert.equal(page.previewHeaderTooltip(fields[1]), '')
  assert.equal(page.previewHeaderTooltip({ fieldId: 'missing', fieldCode: 'missing', columnConfig: '{}' }), '')
})

test('配置摘要与指纹包含表头样式和多列默认排序', () => {
  const config = { listName: '项目列表' }
  const viewConfig = {
    search: { defaultVisibleCount: 4, collapsible: true, labelWidth: 100 },
    table: {
      stripe: true,
      border: false,
      showIndex: true,
      size: 'default',
      headerStyle: { backgroundColor: '#F5F7FA' },
      defaultSorts: [{ field: 'priority', direction: 'DESC' }]
    },
    pagination: { pageSize: 20, pageSizes: [10, 20, 50] },
    customComponentProps: {}
  }
  const entries = listMetadataDetailEntries(config, viewConfig)
  assert.deepEqual(entries.find(item => item.key === 'table.headerStyle')?.value, { backgroundColor: '#F5F7FA' })
  assert.deepEqual(entries.find(item => item.key === 'table.defaultSorts')?.value, [
    { field: 'priority', direction: 'DESC' }
  ])
  assert.notEqual(
    listMetadataFingerprint(config, viewConfig),
    listMetadataFingerprint(config, { table: { ...viewConfig.table, defaultSorts: [] } })
  )
})

function dialogScope(viewConfig, entityFields) {
  const scope = {
    viewConfig,
    entityFields: ref(entityFields),
    headerStyleDialogVisible: ref(false),
    columnHeaderStyleDialogVisible: ref(false),
    defaultSortDialogVisible: ref(false),
    headerStyleSnapshot: null,
    columnHeaderStyleSnapshot: null,
    defaultSortsSnapshot: null,
    editingColumnConfig: ref({ headerStyle: {} }),
    LIST_DEFAULT_SORT_LIMIT,
    sanitizeListHeaderStyle,
    normalizeListDefaultSorts,
    computed: fn => ({ get value() { return fn() } })
  }
  return {
    ...scope,
    ...extractSfcFunctions(sfc, [
      'openHeaderStyleDialog',
      'confirmHeaderStyleDialog',
      'restoreHeaderStyleIfCancelled',
      'openColumnHeaderStyleDialog',
      'confirmColumnHeaderStyleDialog',
      'restoreColumnHeaderStyleIfCancelled',
      'editingHeaderStyleSummary',
      'openDefaultSortDialog',
      'confirmDefaultSortDialog',
      'restoreDefaultSortsIfCancelled',
      'headerStyleSummary',
      'defaultSortSummary',
      'addDefaultSort'
    ], scope)
  }
}

test('表头样式与默认排序在弹窗中编辑，未确认关闭会恢复打开前配置', () => {
  const page = dialogScope(ref({
    table: {
      headerStyle: { backgroundColor: '#F5F7FA', bold: true },
      defaultSorts: [{ field: 'priority', direction: 'DESC' }]
    }
  }), [
    { fieldCode: 'priority', fieldName: '优先级' },
    { fieldCode: 'createdAt', fieldName: '创建时间' }
  ])

  assert.equal(page.headerStyleSummary.value, '背景 #F5F7FA · 加粗')
  assert.equal(page.defaultSortSummary.value, '优先级 降序')

  page.openHeaderStyleDialog()
  assert.equal(page.headerStyleDialogVisible.value, true)
  page.viewConfig.value.table.headerStyle.textColor = '#303133'
  page.headerStyleDialogVisible.value = false
  page.restoreHeaderStyleIfCancelled()
  assert.deepEqual(page.viewConfig.value.table.headerStyle, { backgroundColor: '#F5F7FA', bold: true })

  page.openHeaderStyleDialog()
  page.viewConfig.value.table.headerStyle.fontSize = 16
  page.confirmHeaderStyleDialog()
  assert.equal(page.headerStyleDialogVisible.value, false)
  // 确定后关闭弹窗触发的 close 事件不能再次回滚。
  page.restoreHeaderStyleIfCancelled()
  assert.deepEqual(page.viewConfig.value.table.headerStyle, { backgroundColor: '#F5F7FA', bold: true, fontSize: 16 })

  page.openDefaultSortDialog()
  assert.equal(page.defaultSortDialogVisible.value, true)
  page.addDefaultSort()
  page.viewConfig.value.table.defaultSorts[1].field = 'createdAt'
  page.defaultSortDialogVisible.value = false
  page.restoreDefaultSortsIfCancelled()
  assert.deepEqual(page.viewConfig.value.table.defaultSorts, [{ field: 'priority', direction: 'DESC' }])

  page.openDefaultSortDialog()
  page.addDefaultSort()
  page.viewConfig.value.table.defaultSorts[0].direction = 'ASC'
  page.confirmDefaultSortDialog()
  assert.equal(page.defaultSortDialogVisible.value, false)
  assert.deepEqual(page.viewConfig.value.table.defaultSorts, [{ field: 'priority', direction: 'ASC' }])

  page.viewConfig.value.table.defaultSorts = []
  assert.equal(page.defaultSortSummary.value, '平台默认（创建时间倒序）')
})

test('列头样式通过弹窗编辑，未确认关闭会恢复打开前配置', () => {
  const page = dialogScope(ref({ table: {} }), [])
  page.editingColumnConfig.value.headerStyle = { backgroundColor: '#ECF5FF', bold: true }
  assert.equal(page.editingHeaderStyleSummary.value, '背景 #ECF5FF · 加粗')

  page.openColumnHeaderStyleDialog()
  assert.equal(page.columnHeaderStyleDialogVisible.value, true)
  page.editingColumnConfig.value.headerStyle.textColor = '#303133'
  page.columnHeaderStyleDialogVisible.value = false
  page.restoreColumnHeaderStyleIfCancelled()
  assert.deepEqual(page.editingColumnConfig.value.headerStyle, { backgroundColor: '#ECF5FF', bold: true })

  page.openColumnHeaderStyleDialog()
  page.editingColumnConfig.value.headerStyle.fontSize = 16
  page.confirmColumnHeaderStyleDialog()
  assert.equal(page.columnHeaderStyleDialogVisible.value, false)
  // 确定后关闭弹窗触发的 close 事件不能再次回滚。
  page.restoreColumnHeaderStyleIfCancelled()
  assert.deepEqual(page.editingColumnConfig.value.headerStyle, {
    backgroundColor: '#ECF5FF', bold: true, fontSize: 16
  })

  page.editingColumnConfig.value.headerStyle = {}
  assert.equal(page.editingHeaderStyleSummary.value, '默认样式')
})
