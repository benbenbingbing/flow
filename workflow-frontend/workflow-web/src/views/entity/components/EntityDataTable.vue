<template>
  <el-card>
    <div class="table-toolbar">
      <!-- 左侧扩展位与业务按钮分离，避免排障入口接收按钮点击事件。 -->
      <slot name="toolbar-leading" />
      <template v-for="btn in visibleToolbarButtons" :key="btn.key">
        <span
          v-if="btn.type === 'custom' && btn.customMode === 'component' && hasListButtonComponent(btn.customHandler)"
          class="custom-button-host"
          :class="{
            'custom-button-host--disabled': isToolbarDisabled(btn),
            'custom-button-host--loading': actionLoading.isLoading(btn)
          }"
          :title="getToolbarReason(btn)"
          :aria-disabled="isToolbarDisabled(btn)"
          @click.capture="event => guardCustomComponentAction(event, isToolbarDisabled(btn), getToolbarReason(btn))"
        >
          <el-icon v-if="actionLoading.isLoading(btn)" class="list-action-spinner is-loading"><Loading /></el-icon>
          <component
            :is="getListButtonComponent(btn.customHandler)"
            mode="toolbar"
            :disabled="isToolbarDisabled(btn)"
            :loading="actionLoading.isLoading(btn)"
            :reason="getToolbarReason(btn)"
            :context="{
              ...runtimeContext,
              selectedRows,
              entityCode: entityCode,
              entityDefinition: entityDefinition,
              refresh,
              canAction,
              getActionReason,
              runAction: task => runComponentAction(btn, undefined, task),
              disabled: isToolbarDisabled(btn),
              reason: getToolbarReason(btn)
            }"
          />
        </span>
        <el-button
          v-else
          class="list-action-button"
          :aria-label="btn.label"
          :type="btn.buttonType || 'default'"
          :disabled="isToolbarDisabled(btn)"
          :loading="actionLoading.isLoading(btn)"
          :title="getToolbarReason(btn)"
          @click="onToolbarClick(btn)"
        >
          <el-icon v-if="btn.icon && iconMap[btn.icon]"><component :is="iconMap[btn.icon]" /></el-icon>
          <span>{{ btn.label }}</span>
        </el-button>
      </template>
    </div>
    <el-table
      ref="tableRef"
      :data="dataList"
      v-loading="loading"
      row-key="id"
      :stripe="tableConfig.stripe !== false"
      :border="tableConfig.border === true"
      :size="tableConfig.size || 'default'"
      :max-height="maxHeight"
      :default-sort="tableSort"
      :header-cell-style="getHeaderCellStyle"
      @selection-change="handleSelectionChange"
      @sort-change="payload => emit('sort-change', payload)"
    >
      <el-table-column
        v-if="rowExpandCompositions.length > 0"
        type="expand"
        width="48"
        fixed="left"
      >
        <template #default="{ row }">
          <RelatedContentRuntime
            v-for="item in rowExpandCompositions"
            :key="item.id || item.compositionKey"
            :composition="item"
            owner-type="LIST"
            :owner-id="listOwnerId"
            :source-record-id="row.id"
            :source-data="row"
            :source-parameters="runtimeContext?.params || runtimeContext?.parameters || {}"
            :composition-context="compositionContext"
            :runtime-context="runtimeContext"
            @target-saved="refresh"
          />
        </template>
      </el-table-column>
      <el-table-column
        v-if="showSelectionColumn"
        type="selection"
        width="50"
        fixed="left"
      />
      <el-table-column v-if="tableConfig.showIndex !== false" type="index" width="50" />
      <!-- 使用列表配置时：完全动态列 -->
      <template v-if="useListConfig">
        <el-table-column v-for="field in listFields" :key="field.fieldCode"
          :prop="getListFieldProp(field.fieldCode)"
          :label="field.fieldName"
          :width="field.width > 0 ? field.width : undefined"
          :align="field.align"
          :sortable="isListColumnSortable(field) ? 'custom' : false"
          :fixed="getColumnConfig(field).fixed || undefined"
          :min-width="field.width > 0 ? undefined : (getColumnConfig(field).minWidth || 100)"
          :show-overflow-tooltip="getColumnConfig(field).showOverflowTooltip !== false">
          <template #header>
            <span class="list-column-header">
              <span>{{ field.fieldName }}</span>
              <el-tooltip
                v-if="getHeaderTooltip(field)"
                :content="getHeaderTooltip(field)"
                placement="top"
                :show-after="200"
              >
                <span class="list-column-header-tip" @click.stop @mousedown.stop>
                  <el-icon><QuestionFilled /></el-icon>
                </span>
              </el-tooltip>
            </span>
          </template>
          <template #default="{ row }">
            <ListQuickCopyCell
              :enabled="getColumnConfig(field).quickCopy === true"
              :value="getFieldDisplayValue(row, field)"
              :field-name="field.fieldName"
            >
              <ListCellAction
                :button="getCellAction(field, row)"
                :row="row"
                :text="getFieldDisplayValue(row, field)"
                :loading="isCellActionLoading(field, row)"
                :pending="isCellActionPending(field, row)"
                @action="onRowActionClick"
              >
                <!-- 自定义渲染组件 -->
                <ListCellRenderer
                  v-if="isListCellMaskingEnabled(field) || field.renderComponent || (field.dataSourceType && field.dataSourceType !== 'ENTITY_FIELD')"
                  :row="row"
                  :field="field"
                  :context="{
                    entityCode,
                    entityDefinition,
                    entityStatusMap,
                    getStatusText,
                    refresh,
                    refEntityNameMap
                  }"
                />
                <!-- 状态字段特殊渲染 -->
                <el-tag v-else-if="field.fieldCode === 'processStatus' || field.fieldCode === 'process_status'">{{ resolveProcessStatusLabel(row.processStatus) }}</el-tag>
                <el-tag v-else-if="field.fieldCode === 'status'" :type="getStatusType(row.status)">{{ getStatusText(row.status) }}</el-tag>
                <!-- 日期字段格式化 -->
                <span v-else-if="isDateFieldCode(field.fieldCode)">
                  {{ formatDate(row[field.fieldCode]) }}
                </span>
                <!-- 默认显示 -->
                <span v-else>{{ getFieldDisplayValue(row, field) }}</span>
              </ListCellAction>
            </ListQuickCopyCell>
          </template>
        </el-table-column>
      </template>
      <!-- 默认列 -->
      <template v-else>
        <el-table-column prop="code" label="编号" width="150" />
        <el-table-column prop="name" label="名称" min-width="120" show-overflow-tooltip />
        <el-table-column v-for="field in listFields" :key="field.fieldCode" 
                        :label="field.fieldName" min-width="120" show-overflow-tooltip>
          <template #header>
            <span class="list-column-header">
              <span>{{ field.fieldName }}</span>
              <el-tooltip
                v-if="getHeaderTooltip(field)"
                :content="getHeaderTooltip(field)"
                placement="top"
                :show-after="200"
              >
                <span class="list-column-header-tip" @click.stop @mousedown.stop>
                  <el-icon><QuestionFilled /></el-icon>
                </span>
              </el-tooltip>
            </span>
          </template>
          <template #default="{ row }">
            {{ getFieldDisplayValue(row, field) }}
          </template>
        </el-table-column>
        <el-table-column prop="submitterName" label="提交人" width="100" />
        <el-table-column prop="status" label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="getStatusType(row.status)">{{ getStatusText(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="create_time" label="创建时间" width="150">
          <template #default="{ row }">
            {{ formatDate(row.create_time) }}
          </template>
        </el-table-column>
      </template>
      <el-table-column v-if="hasVisibleRowActions" label="操作" min-width="180" fixed="right">
        <template #default="{ row }">
          <el-button
            v-if="showVersionAction"
            class="list-action-button"
            aria-label="版本"
            type="primary"
            link
            :loading="actionLoading.isLoading(versionButton, row)"
            :disabled="actionLoading.isDisabled(versionButton, row)"
            @click="runButton(versionButton, row, () => invokeAction('versions', row))"
          >
            版本
          </el-button>
          <template v-for="btn in visibleRowButtons(row)" :key="btn.key">
            <span
              v-if="btn.type === 'custom' && btn.customMode === 'component' && hasListButtonComponent(btn.customHandler)"
              class="custom-button-host"
              :class="{
                'custom-button-host--disabled': isRowActionDisabled(btn, row),
                'custom-button-host--loading': actionLoading.isLoading(btn, row)
              }"
              :title="getActionReason(row, btn.key)"
              :aria-disabled="isRowActionDisabled(btn, row)"
              @click.capture="event => guardCustomComponentAction(event, isRowActionDisabled(btn, row), getActionReason(row, btn.key))"
            >
              <el-icon v-if="actionLoading.isLoading(btn, row)" class="list-action-spinner is-loading"><Loading /></el-icon>
              <component
                :is="getListButtonComponent(btn.customHandler)"
                mode="row"
                :row="row"
                :disabled="isRowActionDisabled(btn, row)"
                :loading="actionLoading.isLoading(btn, row)"
                :reason="getActionReason(row, btn.key)"
                :context="{
                  ...runtimeContext,
                  entityCode: entityCode,
                  entityDefinition: entityDefinition,
                  refresh,
                  canAction,
                  getActionReason,
                  runAction: task => runComponentAction(btn, row, task),
                  disabled: isRowActionDisabled(btn, row),
                  reason: getActionReason(row, btn.key)
                }"
              />
            </span>
            <!-- 操作列沿用统一的文字链接样式；历史配置的 link=false 不能改变已有页面外观。 -->
            <el-button
              v-else
              class="list-action-button"
              :aria-label="btn.label"
              :type="btn.buttonType || 'primary'"
              link
              :disabled="isRowActionDisabled(btn, row)"
              :loading="actionLoading.isLoading(btn, row)"
              :title="getActionReason(row, btn.key)"
              @click="onRowActionClick(btn, row)"
            >
              <el-icon v-if="btn.icon && iconMap[btn.icon]"><component :is="iconMap[btn.icon]" /></el-icon>
              <span>{{ btn.label }}</span>
            </el-button>
          </template>
          <span
            v-if="!showVersionAction
              && visibleRowButtons(row).length === 0"
          >-</span>
        </template>
      </el-table-column>
    </el-table>
    
    <!-- 分页 -->
    <div v-if="showPagination !== false" class="pagination-container">
      <el-pagination
        :current-page="pageNum"
        :page-size="pageSize"
        :total="total"
        :page-sizes="paginationConfig.pageSizes || [10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next"
        @size-change="(val) => emit('size-change', val)"
        @current-change="(val) => emit('page-change', val)"
      />
    </div>

    <RelatedContentRuntime
      v-if="activeRelatedContent"
      :key="`${activeRelatedContent.composition.compositionKey}:${activeRelatedContent.recordId}`"
      ref="relatedContentRuntimeRef"
      :composition="activeRelatedContent.composition"
      owner-type="LIST"
      :owner-id="listOwnerId"
      :config-hash="listConfigHash || ''"
      :source-record-id="activeRelatedContent.recordId"
      :source-data="activeRelatedContent.data"
      :source-parameters="runtimeContext?.params || runtimeContext?.parameters || {}"
      :composition-context="compositionContext"
            :runtime-context="runtimeContext"
      :show-trigger="false"
      @target-saved="refresh"
    />

    <EntityListLauncher
      v-if="openListState.targetEntityCode && openListState.targetListKey"
      ref="entityListLauncherRef"
      :entity-code="openListState.targetEntityCode"
      :list-key="openListState.targetListKey"
      :config-hash="openListState.targetListConfigHash"
      :default-form-resolved="openListState.targetDefaultFormResolved"
      :default-form-id="openListState.targetDefaultFormId"
      :default-form-config-hash="openListState.targetDefaultFormConfigHash"
      :presentation="openListState.presentation"
      :selection-mode="openListState.selectionMode"
      :context="openListState.context"
      :title="openListState.title"
      @confirm="handleOpenListConfirm"
    >
      <template #default></template>
    </EntityListLauncher>
  </el-card>
</template>

<script setup lang="ts">
import { resolveProcessStatusLabel } from '@flow/workflow-core/entity-status-runtime'
import { computed, nextTick, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { Plus, Download, Delete, View, Edit, Check, Close, Printer, FolderChecked, Loading, QuestionFilled } from '@element-plus/icons-vue'
import { useListActionLoading } from '@/shared/list-action-loading'
import { showRequestError } from '@/shared/request'
import ListCellRenderer from '@/components/ListCellRenderer.vue'
import ListQuickCopyCell from '@/components/ListQuickCopyCell.vue'
import EntityListLauncher from '@/components/EntityListLauncher.vue'
import { mapPageParameters } from '@flow/workflow-core/page-parameters'
import RelatedContentRuntime from '@/components/related-content/RelatedContentRuntime.vue'
import { findButtonRelatedContent, isRelatedContentButton, relatedContentSelectionReason } from '@/shared/list-related-content'
import { isSelectionToolbarButton as isSelectionButton, toolbarSelectionReason } from '@/shared/list-selection'
import { hasListButtonComponent, getListButtonComponent } from '@/extensions/core/registries/listButtonComponentRegistry.js'
import { getListToolbarAction, getListRowAction } from '@/extensions/core/registries/listActionRegistry.js'
import { getFieldModelPath } from '@flow/workflow-core/form-runtime'
import { formatDateValue, formatListFieldValue, isDateFieldCode } from '@/shared/list-runtime'
import { formatMaskedListCellValue, isListCellMaskingEnabled } from '@/shared/list-cell-masking'
import { safeParseConfig } from '@flow/workflow-core/config-runtime'
import { resolveListHeaderCellStyle, resolveListHeaderTooltip } from '@/shared/list-header-style'
import { isListColumnSortable } from '@/shared/list-column-sort'
import ListCellAction from '@/components/ListCellAction.vue'
import { buildCellActionMap, hidesMappedRowButton } from '@/shared/list-cell-action'
import {
  refreshRecordPageSelection,
  reconcileRecordPageSelection,
  recordSelectionIds
} from '@flow/workflow-core/entity-record-selection'
import {
  canExecuteAction,
  getActionCapabilityReason,
  getSelectionActionState,
  isActionVisible
} from '@/utils/listButtonPermission'

const props = defineProps<{
  dataList: any[]
  loading: boolean
  total: number
  pageNum: number
  pageSize: number
  listFields: any[]
  toolbarButtons: any[]
  toolbarCapabilities: Record<string, any>
  rowActionButtons: any[]
  showSelectionColumn: boolean
  useListConfig: boolean
  entityCode: string
  entityDefinition: any
  entityStatusMap: Record<string, string>
  refEntityNameMap: Record<string, string>
  refresh: () => void
  viewConfig?: any
  showVersionAction?: boolean
  selectionMode?: 'NONE' | 'SINGLE' | 'MULTIPLE'
  showPagination?: boolean
  maxHeight?: number
  runtimeContext?: Record<string, any>
  rowExpandCompositions?: any[]
  buttonCompositions?: any[]
  listOwnerId?: string
  listConfigHash?: string
  sortState?: { sortField: string, sortDirection: string } | null
  // Vue emit 不返回父级异步结果；生产入口通过可等待的处理器衔接真实完成时机。
  actionHandlers?: Record<string, (...args: any[]) => any>
}>()

const actionLoading = useListActionLoading()
const versionButton = { key: '$versions', type: 'built-in' }
watch(() => [props.entityCode, props.listOwnerId], () => actionLoading.reset())

/** 旧宿主仍可监听事件；需要完整 loading 的宿主应传入返回 Promise 的 actionHandlers。 */
function invokeAction(action: string, ...args: any[]) {
  const handler = props.actionHandlers?.[action]
  if (handler) return handler(...args)
  return (emit as Function)(action, ...args)
}

async function runButton(button: any, row: any, task: Function) {
  try {
    return await actionLoading.run(button, row, task)
  } catch (error: any) {
    showRequestError(error, error?.message || '按钮操作执行失败')
  }
}

/** 组件自行执行点击逻辑，显式交给宿主等待，才能覆盖异步请求而不猜测其完成时间。 */
function runComponentAction(button: any, row: any, task: Function) {
  if (row ? isRowActionDisabled(button, row) : isToolbarDisabled(button)) return
  return runButton(button, row, task)
}

function isRowActionDisabled(button: any, row: any) {
  return !canAction(row, button.key) || actionLoading.isDisabled(button, row)
}

const rowExpandCompositions = computed(() => props.rowExpandCompositions || [])
const listOwnerId = computed(() => props.listOwnerId || '')
const compositionContext = computed(() => (
  props.runtimeContext?.compositionContext || ''
))

const tableConfig = computed(() => props.viewConfig?.table || {})
const paginationConfig = computed(() => props.viewConfig?.pagination || {})
// 错误重试会重建表格，使用当前服务端排序恢复表头箭头，避免显示与数据顺序脱节。
const tableSort = computed(() => props.sortState ? {
  prop: getFieldModelPath(props.sortState.sortField),
  order: props.sortState.sortDirection === 'asc' ? 'ascending' : 'descending'
} : {})

const emit = defineEmits<{
  create: [btn?: any]
  'import-excel': [btn: any]
  'export-selected': [btn: any]
  'export-all': [btn: any]
  'batch-delete': []
  view: [row: any, btn?: any]
  edit: [row: any, btn?: any]
  approve: [row: any, btn?: any]
  delete: [row: any, btn?: any]
  versions: [row: any]
  'selection-change': [rows: any[]]
  'size-change': [val: number]
  'page-change': [val: number]
  'sort-change': [payload: { prop?: string, order?: string | null }]
  'event-action': [payload: { button: any, row?: any, selectedRows: any[] }]
}>()

// 图标映射
const iconMap: Record<string, any> = {
  Plus,
  Download,
  Delete,
  View,
  Edit,
  Check,
  Close,
  Printer,
  FolderChecked
}

const getListFieldProp = (fieldCode: string) => {
  return getFieldModelPath(fieldCode)
}

const getColumnConfig = (field: any) => safeParseConfig(field?.columnConfig)

const listFieldsByProp = computed(() => {
  const map = new Map<string, any>()
  for (const field of props.listFields || []) {
    map.set(getListFieldProp(field.fieldCode), field)
  }
  return map
})

/** 合并全局与列级表头样式；Element Plus 对固定列克隆出的表头也会传入同一回调。 */
function getHeaderCellStyle({ column }: { column?: any }) {
  const field = listFieldsByProp.value.get(column?.property)
  return resolveListHeaderCellStyle(
    props.viewConfig?.table?.headerStyle,
    field ? getColumnConfig(field).headerStyle : null
  )
}

/** 运行时字段优先使用列级说明，其次后端解析结果；未配置时不显示提示。 */
function getHeaderTooltip(field: any) {
  return resolveListHeaderTooltip(field)
}

const cellActionMap = computed(() => props.useListConfig
  ? buildCellActionMap(props.rowActionButtons, props.listFields)
  : new Map())

/** 功能映射只改变动作入口；规则隐藏的按钮不提供链接，字段数据仍正常展示。 */
const getCellAction = (field: any, row: any) => {
  const button = cellActionMap.value.get(field.fieldCode)
  return button && isActionVisible(row, button.key) ? button : null
}

function isCellActionLoading(field: any, row: any) {
  const button = getCellAction(field, row)
  return button ? actionLoading.isLoading(button, row) : false
}

function isCellActionPending(field: any, row: any) {
  const button = getCellAction(field, row)
  return button ? actionLoading.isDisabled(button, row) : false
}

const getFieldDisplayValue = (row: any, field: any) => {
  // 复制兜底和动作 aria-label 也必须使用同一份脱敏文本，不能从其他展示分支露出原值。
  if (isListCellMaskingEnabled(field)) {
    return formatMaskedListCellValue(row, field, props.refEntityNameMap, props.entityStatusMap)
  }
  if (field?.fieldCode === 'currentTaskName' || field?.fieldCode === 'current_task_name') {
    const approve = row?.actionCapabilities?.approve
    const targetName = approve?.actionableTaskName
    if (approve?.visible && approve?.enabled && typeof targetName === 'string' && targetName.trim()) {
      const summaryName = row.currentTaskName ?? row.current_task_name
      const targetId = approve.actionableTaskId
      const summaryId = row.currentTaskId ?? row.current_task_id
      // 并行分支的实体摘要只能保存一个任务；同时展示入口目标与另一个分支，避免误办。
      if (targetId && summaryId && targetId !== summaryId && summaryName && summaryName !== targetName) {
        return `${targetName}（可办理；另有${summaryName}）`
      }
      return `${targetName}（可办理）`
    }
  }
  return formatListFieldValue(
    row,
    field,
    props.refEntityNameMap,
    props.entityStatusMap
  )
}

const getStatusType = (status: string) => {
  const map: Record<string, string> = {
    'DRAFT': 'info',
    'PENDING': 'warning',
    'APPROVED': 'success',
    'REJECTED': 'danger',
    'TERMINATED': 'danger',
    'WITHDRAWN': 'info',
    'COMPLETED': 'success'
  }
  return map[status]
}

const getStatusText = (status: string) => {
  if (!status) return ''
  return props.entityStatusMap[status] || status
}

const formatDate = (date: string) => {
  return formatDateValue(date)
}

const handleSelectionChange = (selection: any[]) => {
  if (restoringPageSelection.value) return

  // Keep the incoming selection visible to toolbar capability checks before
  // reconciling cross-page selections for MULTIPLE mode.
  if (props.selectionMode !== 'MULTIPLE') {
    selectedRows.value = selection
  }

  if (props.selectionMode === 'SINGLE') {
    const nextSelection = selection.length
      ? [selection[selection.length - 1]]
      : []
    selectedRows.value = nextSelection
    emit('selection-change', nextSelection)
    restoreCurrentPageSelection()
    return
  }

  if (props.selectionMode === 'MULTIPLE') {
    const nextSelection = reconcileRecordPageSelection(
      selectedRows.value,
      props.dataList,
      selection
    )
    selectedRows.value = nextSelection
    emit('selection-change', nextSelection)
    return
  }

  selectedRows.value = selection
  emit('selection-change', selection)
}

/** 工具栏和操作列共用异步入口；后续效果完成之前保留互斥状态。 */
const onToolbarClick = (btn: any) => {
  if (actionLoading.isDisabled(btn)) return
  if (isToolbarDisabled(btn)) {
    ElMessage.warning(getToolbarReason(btn) || '当前选择不满足操作条件')
    return
  }
  return runButton(btn, undefined, async (execution: any) => {
    if (btn.type === 'built-in') {
      const action = ({ create: 'create', import: 'import-excel', exportSelected: 'export-selected',
        exportAll: 'export-all', batchDelete: 'batch-delete' } as Record<string, string>)[btn.key]
      if (action) return invokeAction(action, btn, execution)
    } else if (btn.type === 'custom') {
      if (btn.customMode === 'event') {
        return invokeAction('event-action', { button: btn, selectedRows: [...selectedRows.value] })
      }
      if (isRelatedContentButton(btn)) return openRelatedContent(btn, selectedRows.value[0])
      if (btn.customMode === 'open-list') return openConfiguredList(btn)
      if (btn.customMode === 'open-form') return invokeAction('create', btn, execution)
      const handler = getListToolbarAction(btn.customHandler)
      if (!handler) {
        ElMessage.warning(`未找到自定义执行器：${btn.customHandler}`)
        return
      }
      return handler({
        ...(props.runtimeContext || {}), selectedRows: [...selectedRows.value],
        entityCode: props.entityCode, entityDefinition: props.entityDefinition,
        refresh: props.refresh, config: btn
      })
    }
  })
}

/** 参数映射单元格也进入本方法，共用按钮的 loading、权限和重复点击保护。 */
const onRowActionClick = (btn: any, row: any) => {
  if (actionLoading.isDisabled(btn, row)) return
  if (btn.enabled === false || !canAction(row, btn.key)) {
    ElMessage.warning(getActionReason(row, btn.key) || '当前数据不可操作')
    return
  }
  return runButton(btn, row, async (execution: any) => {
    if (btn.type === 'built-in') {
      const action = btn.key === 'restartProcess' ? 'edit' : btn.key
      if (['view', 'edit', 'approve', 'delete'].includes(action)) {
        return invokeAction(action, row, btn, execution)
      }
    } else if (btn.type === 'custom') {
      if (isRelatedContentButton(btn)) return openRelatedContent(btn, row)
      if (btn.customMode === 'event') {
        return invokeAction('event-action', { button: btn, row, selectedRows: [...selectedRows.value] })
      }
      if (btn.customMode === 'open-list') return openConfiguredList(btn, row)
      if (btn.customMode === 'open-form') {
        return invokeAction(btn.targetFormMode === 'EDIT' ? 'edit' : 'view', row, btn, execution)
      }
      const handler = getListRowAction(btn.customHandler)
      if (!handler) {
        ElMessage.warning(`未找到自定义执行器：${btn.customHandler}`)
        return
      }
      return handler({
        ...(props.runtimeContext || {}), row,
        entityCode: props.entityCode, entityDefinition: props.entityDefinition,
        refresh: props.refresh, config: btn
      })
    }
  })
}

// 当前选中行（由父组件通过 selection-change 同步）
const selectedRows = defineModel<any[]>('selectedRows', { default: () => [] })
const relatedContentRuntimeRef = ref<InstanceType<typeof RelatedContentRuntime>>()
const activeRelatedContent = ref<{ composition: any, recordId: string, data: any } | null>(null)
let relatedContentOpenSequence = 0

/** 只传当前行 ID；关联筛选、权限和固定发布版本仍由原有可信解析接口决定。 */
async function openRelatedContent(button: any, row: any) {
  const composition = findButtonRelatedContent(button, props.buttonCompositions)
  if (!composition || !row?.id) {
    ElMessage.warning(composition ? '请选择一条记录后打开关联内容' : '关联内容已停用或不存在，请检查按钮配置并重新发布')
    return
  }
  const sequence = ++relatedContentOpenSequence
  activeRelatedContent.value = { composition, recordId: String(row.id), data: row }
  await nextTick()
  if (sequence === relatedContentOpenSequence) await relatedContentRuntimeRef.value?.open()
}
const tableRef = ref<any>()
watch(() => props.sortState, value => {
  // 刷新配置后当前列可能禁用排序；clearSort 不触发新的数据请求。
  if (!value) tableRef.value?.clearSort()
})
const restoringPageSelection = ref(false)
const entityListLauncherRef = ref<InstanceType<typeof EntityListLauncher>>()
const pendingOpenListAction = ref<{ button: any, row?: any } | null>(null)
const openListState = reactive({
  targetEntityCode: '',
  targetListKey: '',
  targetListConfigHash: '',
  targetDefaultFormResolved: false,
  targetDefaultFormId: '',
  targetDefaultFormConfigHash: '',
  presentation: 'DIALOG' as 'DIALOG' | 'DRAWER',
  selectionMode: 'NONE' as 'NONE' | 'SINGLE' | 'MULTIPLE',
  title: '选择数据',
  context: {} as Record<string, any>
})

async function restoreCurrentPageSelection() {
  if (!['SINGLE', 'MULTIPLE'].includes(props.selectionMode || 'NONE')) return
  restoringPageSelection.value = true
  await nextTick()
  // 恢复期间 selection-change 被主动屏蔽，因此先用本页最新记录刷新已选对象，
  // 确保状态和动作能力不会继续引用翻页前的旧快照。
  selectedRows.value = refreshRecordPageSelection(
    selectedRows.value,
    props.dataList
  )
  tableRef.value?.clearSelection()
  const selectedIds = new Set(recordSelectionIds(selectedRows.value))
  props.dataList.forEach(row => {
    if (selectedIds.has(String(row.id))) {
      tableRef.value?.toggleRowSelection(row, true)
    }
  })
  await nextTick()
  restoringPageSelection.value = false
}

watch(
  () => props.dataList,
  () => {
    restoreCurrentPageSelection()
  },
  // 选择弹窗首次挂载时可能已带当前页数据，先恢复勾选才能正确合并后来新勾选的记录。
  { immediate: true, flush: 'sync' }
)

async function openConfiguredList(button: any, row?: any) {
  if (!row && (button.parameterMappings || []).some((item: any) => ['FIELD', 'RECORD_ID'].includes(item.sourceType))) {
    if (selectedRows.value.length !== 1) { ElMessage.warning('此按钮需要当前行数据，请先选择一条记录'); return }
    row = selectedRows.value[0]
  }
  let parameters
  try {
    parameters = mapPageParameters(button.parameterMappings, { data: row || {}, recordId: row?.id, params: props.runtimeContext?.params || props.runtimeContext?.parameters })
  } catch (error: any) { ElMessage.error(error.message); return }
  if (!button.targetEntityCode || !button.targetListKey) {
    ElMessage.warning('按钮未配置目标实体和列表')
    return
  }
  pendingOpenListAction.value = { button, row }
  openListState.targetEntityCode = button.targetEntityCode
  openListState.targetListKey = button.targetListKey
  // 目标选择由 Embed 会话的入口关系推导，浏览器只携带配置摘要检测变更。
  openListState.targetListConfigHash =
    button.targetListConfigHash || ''
  openListState.targetDefaultFormResolved =
    button.targetDefaultFormResolved === true
  openListState.targetDefaultFormId = button.targetDefaultFormId || ''
  openListState.targetDefaultFormConfigHash =
    button.targetDefaultFormConfigHash || ''
  openListState.presentation = button.presentation === 'DRAWER' ? 'DRAWER' : 'DIALOG'
  openListState.selectionMode = ['SINGLE', 'MULTIPLE'].includes(button.selectionMode)
    ? button.selectionMode
    : 'NONE'
  openListState.title = button.openListTitle || button.label || '选择数据'
  openListState.context = {
    ...(props.runtimeContext || {}),
    runtimeContext: props.listOwnerId ? {
      listScopeEntry: {
        entry: { ownerType: 'LIST_BUTTON', ownerId: props.listOwnerId, entryKey: button.key },
        context: { recordId: row?.id }
      }
    } : {},
    sourceEntityCode: props.entityCode,
    sourceRecordId: row?.id || null,
    relationKey:
      button.relationKey
      || props.runtimeContext?.relationKey
      || null,
    parameters: {
      ...(props.runtimeContext?.parameters || {}),
      ...parameters
    },
    params: { ...(props.runtimeContext?.parameters || {}), ...parameters }
  }
  await nextTick()
  await entityListLauncherRef.value?.open()
}

function handleOpenListConfirm(rows: any[]) {
  const pending = pendingOpenListAction.value
  if (!pending?.button?.selectionHandler) return
  const handler = pending.row
    ? getListRowAction(pending.button.selectionHandler)
    : getListToolbarAction(pending.button.selectionHandler)
  if (!handler) {
    ElMessage.warning(`未找到选择结果处理器：${pending.button.selectionHandler}`)
    return
  }
  // 打开阶段已经结束；选择后的异步回写是新一次执行，也必须等待并处理失败。
  return runButton(pending.button, pending.row, () => handler({
    ...(props.runtimeContext || {}),
    rows,
    row: pending.row,
    selectedRows: rows,
    entityCode: props.entityCode,
    entityDefinition: props.entityDefinition,
    refresh: props.refresh,
    config: pending.button
  }))
}

const hasVisibleRowActions = computed(() =>
  props.showVersionAction
  || props.dataList.some(row => visibleRowButtons(row).length > 0)
)

const visibleRowButtons = (row: any) => {
  // 不从原始按钮集合中移除映射动作，后续执行仍需使用同一按钮的参数和发布快照。
  return props.rowActionButtons.filter(btn => btn.enabled !== false && isActionVisible(row, btn.key)
    && !hidesMappedRowButton(btn, cellActionMap.value))
}

const canAction = (row: any, buttonKey: string) => {
  return canExecuteAction(row, buttonKey)
}

const getActionReason = (row: any, buttonKey: string) => {
  return getActionCapabilityReason(row, buttonKey)
}

/**
 * 工具栏先遵守列表级能力；选择集按钮再按当前选择行汇总 visibleWhen。
 * 空选择由 getSelectionActionState 保持可见，按钮随后进入“请先选择数据”的禁用态。
 */
const isToolbarVisible = (btn: any) => {
  if (props.toolbarCapabilities?.[btn.key]?.visible === false) {
    return false
  }
  if (!isSelectionButton(btn)) {
    return true
  }
  return getSelectionActionState(selectedRows.value, btn.key).visible
}

const visibleToolbarButtons = computed(() =>
  props.toolbarButtons.filter(isToolbarVisible)
)

const isToolbarDisabled = (btn: any) => {
  if (actionLoading.isDisabled(btn)) return true
  if (toolbarSelectionReason(btn, selectedRows.value)) return true
  if (isRelatedContentButton(btn) && relatedContentSelectionReason(selectedRows.value)) return true
  if (props.toolbarCapabilities?.[btn.key]?.enabled === false) return true
  if (!isSelectionButton(btn)) {
    return props.toolbarCapabilities?.[btn.key]?.enabled === false
  }
  return !getSelectionActionState(selectedRows.value, btn.key).enabled
}

const getToolbarReason = (btn: any) => {
  if (actionLoading.isDisabled(btn)) return '操作处理中，请稍候'
  const selectionReason = toolbarSelectionReason(btn, selectedRows.value)
  if (selectionReason) return selectionReason
  if (isRelatedContentButton(btn) && relatedContentSelectionReason(selectedRows.value)) {
    return relatedContentSelectionReason(selectedRows.value)
  }
  if (!isSelectionButton(btn)) {
    return props.toolbarCapabilities?.[btn.key]?.reason || ''
  }
  if (props.toolbarCapabilities?.[btn.key]?.enabled === false) return props.toolbarCapabilities[btn.key].reason || '当前操作不可用'
  return getSelectionActionState(selectedRows.value, btn.key).reason
}

/**
 * 自定义组件可以拥有自己的 DOM 点击处理器，必须在宿主捕获阶段阻断禁用动作；
 * disabled/reason props 是展示契约，不能替代平台这一层的强制守卫。
 */
const guardCustomComponentAction = (
  event: MouseEvent,
  disabled: boolean,
  reason: string
) => {
  if (!disabled) return
  event.preventDefault()
  event.stopImmediatePropagation()
  ElMessage.warning(reason || '当前数据不可操作')
}
</script>

<style scoped lang="scss">
.table-toolbar {
  display: flex;
  align-items: flex-start;
  justify-content: flex-end;
  margin-bottom: 8px;
}

.custom-button-host {
  display: inline-flex;
  position: relative;
  align-items: center;
}

// 保留原内容的排版尺寸，加载图标绝对居中，避免增减图标或文字时推动相邻按钮。
.list-action-button.is-loading > :deep(.el-icon.is-loading),
.custom-button-host > .list-action-spinner {
  position: absolute;
  inset: 0;
  margin: auto;
  z-index: 2;
}

.list-action-button.is-loading > :deep(span) {
  visibility: hidden;
  // Element Plus 会为“加载图标 + 文字”增加间距；图标改为覆盖展示后不再占据这段宽度。
  margin-left: 0;
}

.custom-button-host--loading > :deep(:not(.list-action-spinner)) {
  visibility: hidden;
}

.custom-button-host--disabled {
  cursor: not-allowed;
  opacity: 0.6;
}

.custom-button-host--disabled :deep(*) {
  pointer-events: none;
}

.pagination-container {
  display: flex;
  justify-content: flex-end;
  margin-top: 20px;
}

.list-column-header {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  max-width: 100%;
}

.list-column-header-tip {
  display: inline-flex;
  align-items: center;
  color: var(--el-text-color-secondary);
  cursor: help;
}
</style>
