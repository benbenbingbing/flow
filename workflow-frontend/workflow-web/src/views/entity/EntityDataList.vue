<template>
  <ExcelActionDialog ref="excelActionDialog" @imported="loadDataList" />
  <div class="entity-data-list" :class="{ embedded }">
    <div v-if="loading" class="loading-container">
      <el-skeleton :rows="5" animated />
    </div>
    <PageState
      v-else-if="loadError"
      type="error"
      title="业务列表加载失败"
      :description="loadError"
      retryable
      @retry="loadEntityDefinition"
    />
    <el-empty v-else-if="!entityCode" description="未配置实体编码" />
    <el-empty v-else-if="!entityDefinition.id" description="实体不存在或未发布" />
    <PageState v-else-if="missingCustomList" type="error" title="列表扩展不可用" :description="missingCustomListMessage" />
    <template v-else>
      <RuntimeVersionDiagnostics
        v-if="showPageRuntimeDiagnostics && (dataError || usesCustomListComponent)"
        class="list-runtime-diagnostics list-runtime-diagnostics--fallback"
        :entries="listRuntimeDiagnosticEntries"
        :copy-entries="listRuntimeDiagnosticCopyEntries"
        copy-title="列表运行版本排障信息"
        :reset-key="listRuntimeDiagnosticResetKey"
      >
        <!-- 错误态或自定义列表没有默认 tbar，保留无标题的隐藏排障入口。 -->
        <span
          class="list-runtime-diagnostics__trigger"
          aria-hidden="true"
        />
      </RuntimeVersionDiagnostics>
      <PageState
        v-if="dataError"
        type="stale"
        title="列表数据未能刷新"
        :description="dataError"
        retryable
        compact
        @retry="loadDataList"
      />
      <el-alert
        v-if="pageSectionCompositions.length && !listSourceRecordId"
        title="请选择一条列表记录"
        description="选中左侧复选框后，下方关联内容会按该记录加载；切换选择会自动刷新。"
        type="info"
        :closable="false"
        show-icon
        class="master-detail-hint"
      />
      <template v-else>
        <RelatedContentRuntime
          v-for="item in pageSectionCompositions"
          :key="item.id || item.compositionKey"
          :composition="item"
          owner-type="LIST"
          :owner-id="listConfig.id"
          :source-record-id="listSourceRecordId"
          :source-data="selectedRows.length === 1 ? selectedRows[0] : (context.record?.data || {})"
          :source-parameters="relatedContentRuntimeContext.params || {}"
          :composition-context="compositionContext"
          :config-hash="listConfig.configHash || configHash"
          :runtime-context="relatedContentRuntimeContext"
          @target-saved="loadDataList"
        />
      </template>
      <component
        v-if="!dataError && usesCustomListComponent"
        :is="getCustomListComponent(customListComponent, listConfig.customComponentVersion || undefined)"
        :entityCode="entityCode"
        :entityDefinition="entityDefinition"
        :entityName="entityName"
        :listConfig="listConfig"
        :listConfigFields="listConfigFields"
        :listFields="listFields"
        :queryFields="queryFields"
        :queryForm="queryForm"
        :entityStatusMap="entityStatusMap"
        :entityStatusOptions="entityStatusOptions"
        :dataList="dataList"
        :loading="loading"
        :tableLoading="tableLoading"
        :total="total"
        :pageNum="pageNum"
        :pageSize="pageSize"
        :config="viewConfig.customComponentProps"
        :runtime="customListRuntime"
        @search="handleSearch"
        @reset="handleReset"
        @sizeChange="handleSizeChange"
        @pageChange="handlePageChange"
        @create="handleCreate"
        @view="handleView"
        @edit="handleEdit"
        @delete="handleDelete"
        @approve="handleApprove"
        @versions="handleVersions"
        :canAction="canAction"
        :getActionReason="getActionReason"
        :getStatusType="getStatusType"
        :getStatusText="getStatusText"
        :formatDate="formatDate"
      />
      <template v-else-if="!dataError">
        <EntityDataSearchForm
          v-if="queryFields.length > 0 && (!embedded || showSearch)"
          v-model:form="queryForm"
          :fields="queryFields"
          :useListConfig="useListConfig"
          :viewConfig="viewConfig"
          @search="handleSearch"
          @reset="handleReset"
        />
        <EntityDataTable
          :dataList="dataList"
          :loading="tableLoading"
          :total="total"
          :pageNum="pageNum"
          :pageSize="pageSize"
          :listFields="listFields"
          :sort-state="sortState"
          :toolbarButtons="toolbarButtons"
          :toolbarCapabilities="listConfig?.toolbarCapabilities || {}"
          :rowActionButtons="rowActionButtons"
          :showSelectionColumn="showSelectionColumn"
          :useListConfig="useListConfig"
          :entityCode="entityCode"
          :entityDefinition="entityDefinition"
          :entityStatusMap="entityStatusMap"
          :refEntityNameMap="refEntityNameMap"
          :refresh="reload"
          :viewConfig="viewConfig"
          :showVersionAction="showVersionAction"
          :show-pagination="!embedded || showPagination"
          :max-height="embedded && maxHeight > 0 ? maxHeight : undefined"
          :selection-mode="runtimeSelectionMode"
          :runtime-context="relatedContentRuntimeContext"
          :row-expand-compositions="rowExpandCompositions"
          :button-compositions="relatedButtonCompositions"
          :list-owner-id="listConfig?.id || ''"
          :list-config-hash="listConfig?.configHash || configHash || ''"
          :action-handlers="{
            create: handleCreate,
            view: handleView,
            edit: handleEdit,
            approve: handleApprove,
            delete: handleDelete,
            versions: handleVersions,
            'batch-delete': handleBatchDelete,
            'import-excel': () => handleExcelAction('import'),
            'export-selected': () => handleExport('SELECTED'),
            'export-all': () => handleExport('ALL'),
            'event-action': handleEventAction
          }"
          v-model:selectedRows="selectedRows"
          @create="handleCreate"
          @view="handleView"
          @edit="handleEdit"
          @delete="handleDelete"
          @approve="handleApprove"
          @versions="handleVersions"
          @batch-delete="handleBatchDelete"
          @import-excel="() => handleExcelAction('import')"
          @export-selected="() => handleExport('SELECTED')"
          @export-all="() => handleExport('ALL')"
          @event-action="handleEventAction"
          @size-change="handleSizeChange"
          @page-change="handlePageChange"
          @sort-change="handleSortChange"
        >
          <template v-if="showPageRuntimeDiagnostics" #toolbar-leading>
            <RuntimeVersionDiagnostics
              class="list-runtime-diagnostics"
              :entries="listRuntimeDiagnosticEntries"
              :copy-entries="listRuntimeDiagnosticCopyEntries"
              copy-title="列表运行版本排障信息"
              :reset-key="listRuntimeDiagnosticResetKey"
            >
              <!-- 复用 tbar 左侧空白区作为隐藏入口，避免为排障能力额外展示列表标题。 -->
              <span
                class="list-runtime-diagnostics__trigger"
                aria-hidden="true"
              />
            </RuntimeVersionDiagnostics>
          </template>
        </EntityDataTable>
      </template>
      <div v-if="selectionScene && showSelectionFooter" class="selection-footer">
        <span>已选择 {{ selectedRows.length }} 条</span>
        <div>
          <el-button @click="emit('cancel')">取消</el-button>
          <el-button
            type="primary"
            :disabled="selectedRows.length === 0"
            @click="confirmSelection"
          >
            确认选择
          </el-button>
        </div>
      </div>
    </template>
    <EntityDataFormDialog
      ref="formDialogRef"
      :entityCode="entityCode"
      :entityDefinition="entityDefinition"
      :entityFields="entityFields"
      :defaultForm="runtimeDefaultForm"
      :listKey="listConfig?.listKey"
      :list-config-hash="listConfig?.configHash || configHash"
      :entity-status-options="entityStatusOptions"
      :form-presentation="embeddedFormPresentation"
      @success="loadDataList"
    />
    <EntityApprovalDialog
      ref="approvalDialogRef"
      :entityCode="entityCode"
      :defaultForm="runtimeDefaultForm"
      :entityDefinition="entityDefinition"
      :entityFields="entityFields"
      :listKey="listConfig?.listKey"
      :list-config-hash="listConfig?.configHash || configHash"
      :entity-status-options="entityStatusOptions"
      :form-presentation="embeddedFormPresentation"
      @success="loadDataList"
    />
    <EntityRecordVersionDrawer
      ref="versionDrawerRef"
      :entityCode="entityCode"
      :runtimeEnabled="versionCapabilities.runtimeEnabled"
      :manualCaptureEnabled="versionCapabilities.manualCaptureEnabled"
    />
  </div>
</template>
<script setup lang="ts">
import ExcelActionDialog from '@/components/excel/ExcelActionDialog.vue'
import { entityExcelApi } from '@/api/entityExcel'
import { applyRuntimeEventEffects } from '@flow/workflow-core/form-runtime/eventEffects'
import { auditUserReferenceFallback } from '@flow/workflow-core/form-runtime'
import { useEntityVersionCapabilities } from './list/useEntityVersionCapabilities.js'

import { supportsEntityFieldQuery } from '@/shared/list-query-policy'
import { resolveListColumnSort } from '@/shared/list-column-sort'
import { ref, reactive, computed, watch, nextTick, toRefs } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { showRequestError } from '@/shared/request'
import { ElMessage, ElMessageBox } from 'element-plus'
import { entityApi, entityDataApi } from '@/api/entity'

import { entityListRuntimeApi } from '@/api/entityListRuntime'
import { uiEventBindingApi } from '@/api/uiConfig'
import { applySelectionReturnMappings } from '@/utils/selectionReturnMappings'
import { getFormForNewData } from '@/api/entityFormResolve'
import { useUserStore } from '@/stores/user'
import request from '@/utils/request'
import { getEntityStatusList } from '@/api/entityStatus'
import { getItemTreeByDictCode } from '@/api/system/dict'
import { getCustomListComponent, hasCustomListComponent } from '@/extensions/core/registries/customComponentRegistry.js'
import {
  canExecuteAction,
  getActionCapabilityReason,
  hasButtonPermission
} from '@/utils/listButtonPermission'
import {
  buildListRequestFilters,
  formatDateValue,
  getCellValue,
  isReferenceListField,
  resolveListQueryDefaultValue
} from '@/shared/list-runtime'
import { safeParseConfig } from '@flow/workflow-core/config-runtime'
import { filterRelatedContentButtons } from '@/shared/related-content-runtime'
import { isButtonRelatedContent } from '@/shared/list-related-content'
import { withListButtonTypeDefault } from '@/shared/list-config-design'
import { loadExplicitListButtonForm } from '@/shared/list-button-form-runtime'
import {
  buildEntityStatusMap,
  getEffectiveEntityStatusOptions,
  resolveEntityStatusLabel,
  withEntityStatusFieldOptions
} from '@flow/workflow-core/entity-status-runtime'
import EntityDataSearchForm from './components/EntityDataSearchForm.vue'
import EntityDataTable from './components/EntityDataTable.vue'
import EntityDataFormDialog from './components/EntityDataFormDialog.vue'
import EntityApprovalDialog from './components/approval/EntityApprovalDialog.vue'
import EntityRecordVersionDrawer from './components/EntityRecordVersionDrawer.vue'
import { useEntityDataSelectionState } from './composables/useEntityDataSelectionState'
import PageState from '@/components/PageState.vue'
import { mapPageParameters, resolveListFilterParameters } from '@flow/workflow-core/page-parameters'
import RelatedContentRuntime from '@/components/related-content/RelatedContentRuntime.vue'
import RuntimeVersionDiagnostics from '@/components/RuntimeVersionDiagnostics.vue'
import { formatRuntimeCodeVersion } from '@/shared/runtime-diagnostics'
import { canShowEntityVersionAction } from '@/shared/entity-version-capabilities'
const route = useRoute()
const router = useRouter()
const userStore = useUserStore()
const props = withDefaults(defineProps<{
  entityCode?: string
  listKey?: string
  configHash?: string
  compositionContext?: Record<string, unknown>
  relatedContentActions?: string[]
  showTargetListToolbarActions?: boolean
  scene?: string
  context?: Record<string, any>
  showSelectionFooter?: boolean
  selectionMode?: 'NONE' | 'SINGLE' | 'MULTIPLE'
  initialSelectedRows?: any[]
  mappedFilterParameters?: string[]
  embedded?: boolean
  showSearch?: boolean
  showPagination?: boolean
  showToolbar?: boolean
  showRowActions?: boolean
  fixedFilters?: Record<string, any>
  createInitialData?: Record<string, any>
  createContext?: Record<string, any>
  pageSize?: number
  maxHeight?: number
  defaultForm?: Record<string, any> | null
  allowDefaultFormResolve?: boolean
  formPresentation?: 'seamless' | 'dialog'
}>(), {
  entityCode: '',
  listKey: '',
  configHash: '',
  compositionContext: null,
  context: () => ({}),
  showSelectionFooter: true,
  selectionMode: 'NONE',
  initialSelectedRows: () => [],
  mappedFilterParameters: () => [],
  embedded: false,
  showSearch: true,
  showPagination: true,
  showToolbar: true,
  showRowActions: true,
  fixedFilters: () => ({}),
  createInitialData: () => ({}),
  createContext: () => ({}),
  pageSize: 10,
  maxHeight: 420,
  defaultForm: null,
  allowDefaultFormResolve: true,
  formPresentation: 'dialog'
})

const { embedded, showSearch, showPagination, maxHeight } = toRefs(props)
// 只有原生嵌入列表可以改变表单容器；后台列表始终保留既有 Dialog 展示。
const embeddedFormPresentation = computed(() =>
  embedded.value && props.formPresentation === 'seamless'
    ? 'seamless'
    : 'dialog'
)

const emit = defineEmits<{
  confirm: [rows: any[]]
  cancel: []
  'selection-change': [rows: any[]]
}>()
const entityCode = computed(() =>
  props.entityCode
  || route.params.entityCode as string
  || route.query.entityCode as string
)
const runtimeListKey = computed(() =>
  props.listKey
  || route.params.listKey as string
  || route.query.listKey as string
)
const runtimeScene = computed(() =>
  (props.scene || route.query.scene as string || 'PAGE').toUpperCase()
)
const scopeRuntimeContext = computed(() => {
  const runtimeContext = { ...(props.context?.runtimeContext || {}) }
  const menuId = route.query.listEntryMenu
  if (!props.entityCode && typeof menuId === 'string' && menuId && !runtimeContext.listScopeEntry) {
    runtimeContext.listScopeEntry = { entry: { ownerType: 'MENU', ownerId: menuId, entryKey: 'main' } }
  }
  return runtimeContext
})
const hasRelatedContentActionScope = computed(() =>
  Array.isArray(props.relatedContentActions)
)
const listConfig = ref<any>(null), listConfigFields = ref<any[]>([])
const publishedRelatedContents = computed(() =>
  (listConfig.value?.viewCompositions || []).filter(
    (item: any) => item?.config?.enabled !== false
  )
)
const pageSectionCompositions = computed(() =>
  publishedRelatedContents.value.filter((item: any) =>
    String(item?.anchorType || '').toUpperCase() === 'PAGE_SECTION'
  )
)
const rowExpandCompositions = computed(() =>
  publishedRelatedContents.value.filter((item: any) =>
    String(item?.anchorType || '').toUpperCase() === 'ROW_EXPAND'
  )
)
const relatedButtonCompositions = computed(() =>
  publishedRelatedContents.value.filter(isButtonRelatedContent))
const compositionContext = computed(() => (
  props.compositionContext
  || props.context?.compositionContext
  || ''
))
const resolvedInputParameters = ref({})
const relatedContentRuntimeContext = computed(() => ({
  ...props.context,
  runtimeContext: scopeRuntimeContext.value,
  listScopeEntry: scopeRuntimeContext.value.listScopeEntry,
  params: resolvedInputParameters.value,
  parameters: resolvedInputParameters.value,
  compositionContext:
    compositionContext.value
}))
const { effectiveSelectionMode, selectionScene, selectedRows } =
  useEntityDataSelectionState(props, runtimeScene, listConfig)
// 页级关联内容把当前选中行作为可信解析的来源标识；服务端仍会按 ID
// 重新读取并应用数据范围，前端整行不会成为筛选或授权依据。
const listSourceRecordId = computed(() => String(
  props.context?.sourceRecordId
  || props.context?.recordId
  || (selectedRows.value.length === 1 ? selectedRows.value[0]?.id : '')
  || ''
))
const runtimeSelectionMode = computed(() => {
  if (effectiveSelectionMode.value !== 'NONE') {
    return effectiveSelectionMode.value
  }
  // 页级关联内容仍需选择来源记录；工具栏按钮只校验条数，不替列表开启勾选入口。
  return pageSectionCompositions.value.length > 0 ? 'MULTIPLE' : 'NONE'
})
const loading = ref(false)
const tableLoading = ref(false)
const loadError = ref('')
const dataError = ref('')
const entityDefinition = ref<any>({})
const entityFields = ref<any[]>([])
const DEFAULT_VIEW_CONFIG = {
  search: { defaultVisibleCount: 4, collapsible: true, labelWidth: 100 },
  table: { stripe: true, border: false, showIndex: true, size: 'default' },
  pagination: { pageSize: 10, pageSizes: [10, 20, 50, 100] },
  customComponentProps: {}
}
const viewConfig = computed(() => {
  const saved = safeParseConfig(listConfig.value?.viewConfig)
  return {
    ...DEFAULT_VIEW_CONFIG,
    ...saved,
    search: { ...DEFAULT_VIEW_CONFIG.search, ...(saved.search || {}) },
    table: { ...DEFAULT_VIEW_CONFIG.table, ...(saved.table || {}) },
    pagination: { ...DEFAULT_VIEW_CONFIG.pagination, ...(saved.pagination || {}) },
    customComponentProps: saved.customComponentProps || {}
  }
})
const dataList = ref<any[]>([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const queryForm = reactive<Record<string, any>>({})
// 用户选择只属于当前列表，筛选和分页沿用它；取消排序时不传参数，由服务端恢复默认值。
const sortState = ref<{ sortField: string, sortDirection: string } | null>(null)
let dataRequestSequence = 0
const loadedDefaultForm = ref<any>(null)
const runtimeDefaultForm = computed(() =>
  props.defaultForm || loadedDefaultForm.value)
const createFormLoading = ref(false)
const dictOptionMap = ref<Record<string, any[]>>({})

const formDialogRef = ref<InstanceType<typeof EntityDataFormDialog>>()
const approvalDialogRef = ref<InstanceType<typeof EntityApprovalDialog>>()
const versionDrawerRef = ref<InstanceType<typeof EntityRecordVersionDrawer>>()
// 计算属性
const entityName = computed(() => entityDefinition.value?.entityName)
const showPageRuntimeDiagnostics = computed(() =>
  !props.embedded && runtimeScene.value === 'PAGE'
)
const listRuntimeDiagnosticEntries = computed(() => [{
  label: '列表',
  value: listConfig.value?.listKey || '未记录运行列表'
}])
const listRuntimeDiagnosticCopyEntries = computed(() => [
  ...listRuntimeDiagnosticEntries.value
])
const listRuntimeDiagnosticResetKey = computed(() => [
  listConfig.value?.listKey || '',
  listConfig.value?.configHash || ''
].join(':'))
const isSystemEntity = computed(() => entityDefinition.value?.storageMode === 'SYSTEM')
function hasVersionViewPermission(entityCodeValue: string) {
  const normalizedCode = String(entityCodeValue || '').trim().toLowerCase()
  return userStore.isSuperAdmin
    || userStore.permissions.includes('*')
    || (userStore.permissions.includes('entity:version:record:view')
      && userStore.permissions.includes(`entity:${normalizedCode}:view`))
}
const canViewVersions = computed(() =>
  hasVersionViewPermission(entityCode.value))

const {
  versionCapabilities,
  resetVersionCapabilities,
  loadVersionCapabilities
} = useEntityVersionCapabilities({ entityCode, entityDefinition, isSystemEntity, canViewVersions })

const showVersionAction = computed(() => canShowEntityVersionAction({
  selectionScene: selectionScene.value,
  isSystemEntity: isSystemEntity.value,
  canViewVersions: canViewVersions.value,
  runtimeEnabled: versionCapabilities.value.runtimeEnabled,
  historyReadable: versionCapabilities.value.historyReadable
}))

// 查询字段（使用列表配置）
const queryFields = computed(() => {
  if (listConfigFields.value.length > 0) {
    return listConfigFields.value
      .filter((f: any) => f.isQuery && supportsEntityFieldQuery(f))
      .map((f: any) => {
        const originField = entityFields.value.find((ef: any) => ef.fieldCode === f.fieldCode)
        const queryConfig = safeParseConfig(f.queryConfig)
        const dictType = originField?.dictType || f.dictType
        const dictOptions = dictType ? dictOptionMap.value[dictType] : null
        return withEntityStatusFieldOptions({
          ...f,
          componentType: queryConfig.componentType || originField?.componentType || f.componentType,
          placeholder: queryConfig.placeholder || f.placeholder,
          defaultValue: resolveListQueryDefaultValue(queryConfig, f.queryType),
          fieldType: originField?.fieldType || f.fieldType || 'STRING',
          isSystem: originField?.isSystem ?? f.isSystem,
          dictType,
          options: dictOptions || [],
          refEntityType: originField?.refEntityType,
          refEntityId: originField?.refEntityId,
          queryType: f.queryType || 'LIKE'
        }, entityStatusOptions.value, { allowMultiple: true })
      })
      .filter((f: any) => !['SUB_FORM', 'SUB_LIST'].includes((f.componentType || f.fieldType || '').toUpperCase()))
  }
  return entityFields.value
    .filter((f: any) => {
      const type = (f.componentType || f.fieldType || '').toUpperCase()
      return f.runtimeReadable !== false
        && !['SUB_FORM', 'SUB_LIST'].includes(type)
    })
    .map((field: any) => {
      const dictOptions = field.dictType
        ? dictOptionMap.value[field.dictType]
        : null
      return withEntityStatusFieldOptions(
        dictOptions
          ? { ...field, options: dictOptions }
          : { ...field, options: [] },
        entityStatusOptions.value
      )
    })
})
// 列表显示字段（使用列表配置）
const listFields = computed(() => {
  if (listConfigFields.value.length > 0) {
    return listConfigFields.value
      .filter((f: any) =>
        f.showInList
        && !['SUB_FORM', 'SUB_LIST'].includes(
          String(f.fieldType || '').toUpperCase()
        )
      )
      .map((f: any) => {
        const originField = entityFields.value.find((ef: any) => ef.fieldCode === f.fieldCode)
        const dictType = originField?.dictType || f.dictType
        const dictOptions = dictType ? dictOptionMap.value[dictType] : null
        return {
          ...f,
          fieldType: originField?.fieldType || 'STRING',
          dictType,
          options: dictOptions || [],
          refEntityType: originField?.refEntityType,
          refEntityId: originField?.refEntityId
        }
      })
  }
  return entityFields.value
    .filter((f: any) =>
      f.runtimeReadable !== false
      && !['SUB_FORM', 'SUB_LIST'].includes(
        String(f.fieldType || '').toUpperCase()
      )
    )
    .map((field: any) => {
      const dictOptions = field.dictType
        ? dictOptionMap.value[field.dictType]
        : null
      return dictOptions
        ? { ...field, options: dictOptions }
        : { ...field, options: [] }
    })
})

// 是否使用列表配置
const useListConfig = computed(() => listConfigFields.value.length > 0)
// 自定义列表组件名
// embedded 只是布局模式，不是降级渲染模式。Embed 入口会注册与
// Flow 主应用相同的扩展 registry，因此原生自定义列表也必须照常挂载。
const customListComponent = computed(() =>
  listConfig.value?.customComponent || ''
)
// 未装配业务模块时保持显式错误，防止配置好的业务列表静默变为标准列表。
const missingCustomList = computed(() => Boolean(customListComponent.value
  && !hasCustomListComponent(customListComponent.value, listConfig.value?.customComponentVersion || undefined)))
const missingCustomListMessage = computed(() => `列表扩展 ${customListComponent.value} 未安装或当前版本不可用，请联系管理员启用对应业务模块。`)
const usesCustomListComponent = computed(() => Boolean(customListComponent.value) && !missingCustomList.value)

const customListRuntime = computed(() => ({
  version: 2,
  viewConfig: viewConfig.value,
  reload,
  search: handleSearch,
  reset: handleReset,
  create: handleCreate,
  view: handleView,
  edit: handleEdit,
  restartProcess: handleEdit,
  delete: handleDelete,
  approve: handleApprove,
  versions: showVersionAction.value ? handleVersions : undefined,
  canViewVersions: showVersionAction.value,
  exportData: handleExport,
  canAction,
  getActionReason,
  entityStatusMap: entityStatusMap.value,
  entityStatusOptions: entityStatusOptions.value,
  getStatusText
}))
const listReleaseContext = computed(() => ({
  configHash: listConfig.value?.configHash || props.configHash || undefined,
  runtimeContext: scopeRuntimeContext.value,
  compositionContext: compositionContext.value || undefined,
}))
function buttonOrder(button: any) {
  const orderKey = Number(button?.orderKey)
  if (Number.isFinite(orderKey) && orderKey > 0) {
    return orderKey
  }
  return Number(button?.sort || 0) * 1000000
}
// 工具栏按钮（按配置 + 权限过滤）
const toolbarButtons = computed(() => {
  if (selectionScene.value || isSystemEntity.value) return []
  if (props.embedded && !props.showToolbar) return []
  const DEFAULT_TOOLBAR_BUTTONS = [
    { key: 'create', type: 'built-in', label: '新增数据', icon: 'Plus', buttonType: 'primary', sort: 1, enabled: true, perm: '' },
    { key: 'exportSelected', type: 'built-in', label: '导出选中', icon: 'Download', buttonType: 'default', sort: 2, enabled: true, perm: '' },
    { key: 'exportAll', type: 'built-in', label: '导出全部', icon: 'Download', buttonType: 'default', sort: 3, enabled: true, perm: '' },
    { key: 'batchDelete', type: 'built-in', label: '批量删除', icon: 'Delete', buttonType: 'danger', sort: 4, enabled: true, perm: '' }
  ]
  const config = safeParseConfig(listConfig.value?.toolbarConfig, null)
  const hasPublishedToolbarConfig = Array.isArray(config) && config.length > 0
  const buttons = (config && config.length > 0 ? config : DEFAULT_TOOLBAR_BUTTONS.map((b: any) => ({ ...b })))
    .map((button: any) => withListButtonTypeDefault(button))
    .filter((b: any) => b.enabled !== false)
    .filter((b: any) => hasButtonPermission(b))
    .filter((b: any) => listConfig.value?.toolbarCapabilities?.[b.key]?.visible !== false)
    .sort((a: any, b: any) => buttonOrder(a) - buttonOrder(b))
  // 关联内容只有在目标列表发布了明确按钮配置时才绕过关联动作筛选；默认按钮仍受关联动作授权约束。
  const usePublishedTargetToolbar =
    props.showTargetListToolbarActions && hasPublishedToolbarConfig
  return hasRelatedContentActionScope.value && !usePublishedTargetToolbar
    ? filterRelatedContentButtons(
        buttons,
        props.relatedContentActions,
        'TOOLBAR'
      )
    : buttons
})
// 操作列按钮（按配置 + 权限过滤）
const rowActionButtons = computed(() => {
  if (selectionScene.value) return []
  if (props.embedded && !props.showRowActions) return []
  if (isSystemEntity.value) {
    return [
      {
        key: 'view',
        type: 'built-in',
        label: '查看',
        buttonType: 'primary',
        link: true,
        sort: 1,
        enabled: true,
        perm: ''
      }
    ]
  }
  const DEFAULT_ROW_ACTION_BUTTONS = [
    { key: 'view', type: 'built-in', label: '查看', buttonType: 'primary', link: true, sort: 1, enabled: true, perm: '' },
    { key: 'edit', type: 'built-in', label: '编辑', buttonType: 'primary', link: true, sort: 2, enabled: true, perm: '' },
    { key: 'approve', type: 'built-in', label: '审批', buttonType: 'warning', link: true, sort: 3, enabled: true, perm: '' },
    { key: 'delete', type: 'built-in', label: '删除', buttonType: 'danger', link: true, sort: 4, enabled: true, perm: '' }
  ]
  const config = safeParseConfig(listConfig.value?.rowActionConfig, null)
  const buttons = (config && config.length > 0 ? config : DEFAULT_ROW_ACTION_BUTTONS.map((b: any) => ({ ...b })))
    .map((button: any) => withListButtonTypeDefault(button))
    .filter((b: any) => b.enabled !== false)
    .filter((b: any) => hasButtonPermission(b))
    .sort((a: any, b: any) => buttonOrder(a) - buttonOrder(b))
  return hasRelatedContentActionScope.value
    ? filterRelatedContentButtons(
        buttons,
        props.relatedContentActions,
        'ROW'
      )
    : buttons
})
// 是否显示选择列
const showSelectionColumn = computed(() => {
  if (isSystemEntity.value) return false
  return selectionScene.value
    || runtimeSelectionMode.value !== 'NONE'
})
// 引用实体名称缓存
const refEntityNameMap = ref<Record<string, string>>({})

function flattenDictItems(items: any[]): any[] {
  return (items || []).flatMap((item: any) => [
    {
      value: item.itemCode,
      label: item.itemLabel,
      disabled: item.status !== '0'
    },
    ...flattenDictItems(item.children || [])
  ])
}

watch(
  () => entityFields.value
    .map((field: any) => field.dictType)
    .filter(Boolean),
  async (dictCodes: string[]) => {
    const uniqueCodes = [...new Set(dictCodes)]
    const entries = await Promise.all(uniqueCodes.map(async dictCode => {
      try {
        const items = await getItemTreeByDictCode(dictCode)
        return [dictCode, flattenDictItems(items || [])]
      } catch {
        return [dictCode, []]
      }
    }))
    dictOptionMap.value = Object.fromEntries(entries)
  },
  { immediate: true }
)

// 加载引用实体名称
async function loadRefEntityNames(isCurrent = () => true) {
  if (!dataList.value.length) return
  const sourceFields = listFields.value.length > 0 ? listFields.value : entityFields.value
  if (!sourceFields.length) return

  const refFields = sourceFields.filter((field: any) =>
    isReferenceListField(field)
  )
  if (!refFields.length) return
  const groupMap = new Map<string, Set<string>>()
  for (const row of dataList.value) {
    for (const field of refFields) {
      const val = getCellValue(row, field, null)
      if (!val) continue
      if (val === 'system' && auditUserReferenceFallback(field, val)) continue
      const entityType = field.refEntityType || field.fieldType || 'CUSTOM'
      const refEntityId = field.refEntityId || ''
      const groupKey = `${entityType}:${refEntityId}`
      let idSet = groupMap.get(groupKey)
      if (!idSet) {
        idSet = new Set<string>()
        groupMap.set(groupKey, idSet)
      }
      if (field.fieldType === 'MULTI_REFERENCE') {
        let ids = val
        if (typeof ids === 'string') {
          try { ids = JSON.parse(ids) } catch { ids = [ids] }
        }
        if (Array.isArray(ids)) {
          ids.forEach((id: any) => id && idSet.add(String(id)))
        }
      } else {
        idSet.add(String(val))
      }
    }
  }
  const promises = []
  for (const [groupKey, idSet] of groupMap) {
    if (!idSet.size) continue
    const [entityType, refEntityId] = groupKey.split(':')
    const ids = Array.from(idSet)
    // 一页可同时包含创建人、更新人和业务用户字段，分批避免超出代理的 URL 长度限制。
    const batchSize = entityType === 'USER' ? 50 : ids.length
    for (let index = 0; index < ids.length; index += batchSize) {
      const params = new URLSearchParams({ ids: ids.slice(index, index + batchSize).join(',') })
      if (refEntityId) params.append('refEntityId', refEntityId)
      promises.push(
        request
          .get(`/entity-selector/${entityType}/batch?${params}`)
          .then((records: any[]) => {
            if (!isCurrent()) return
            for (const item of records || []) {
              const cacheKey = `${groupKey}:${item.id}`
              refEntityNameMap.value[cacheKey] = item.name || item.code || item.id
            }
          })
          .catch(err => console.error('加载引用实体名称失败:', err))
      )
    }
  }
  await Promise.all(promises)
}
// 实体状态码 -> 状态名称映射
const entityStatusOptions = ref<any[]>(getEffectiveEntityStatusOptions())
const entityStatusMap = ref<Record<string, string>>(
  buildEntityStatusMap(entityStatusOptions.value)
)

async function loadEntityStatusMap() {
  if (!entityCode.value) return
  try {
    const list = await getEntityStatusList(entityCode.value, {
      ...(props.context?.runtimeContext || {}),
      listKey: runtimeListKey.value,
      compositionContext:
        compositionContext.value || undefined
    })
    entityStatusOptions.value = getEffectiveEntityStatusOptions(list || [])
    entityStatusMap.value = buildEntityStatusMap(entityStatusOptions.value)
  } catch (e) {
    // 已签名的关联目标必须完整读取它自己的状态定义；
    // 不能回退根实体默认值，否则会与 Flow 原生界面不一致。
    if (compositionContext.value) throw e
    entityStatusOptions.value = getEffectiveEntityStatusOptions()
    entityStatusMap.value = buildEntityStatusMap(entityStatusOptions.value)
  }
}
// 获取状态样式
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
  return map[status] || ''
}
// 获取状态文本（优先读取实体状态配置）
const getStatusText = (status: string) => {
  return resolveEntityStatusLabel(status, entityStatusMap.value)
}
// 格式化日期
const formatDate = (date: string) => {
  return formatDateValue(date)
}
let entityLoadPromise: Promise<void> | null = null

/** 记录当前初始化任务，供宿主刷新等待，避免在 exact LIST 配置尚未加载时查询。 */
const loadEntityDefinition = (options: { throwOnError?: boolean } = {}) => {
  entityLoadPromise = prepareEntityDefinition(options)
  return entityLoadPromise
}

// 页面事件默认就地显示错误；宿主刷新需要原始错误以关联已有 error 事件。
const prepareEntityDefinition = async (options: { throwOnError?: boolean } = {}) => {
  if (!entityCode.value) return
  // 切换实体/列表立即作废旧查询，避免其响应在新配置准备期间重新写入旧数据。
  dataRequestSequence += 1
  sortState.value = null
  pageNum.value = 1
  const requestedEntityCode = entityCode.value
  const capabilitiesGeneration = resetVersionCapabilities()
  loading.value = true
  loadError.value = ''
  dataError.value = ''
  entityDefinition.value = {}
  entityFields.value = []
  listConfig.value = null
  listConfigFields.value = []
  dataList.value = []
  refEntityNameMap.value = {}
  dictOptionMap.value = {}
  total.value = 0
  loadedDefaultForm.value = null
  clearQueryForm()
  try {
    const res = await entityApi.getByCode(entityCode.value, {
      ...(props.context?.runtimeContext || {}),
      listKey: runtimeListKey.value,
      compositionContext:
        compositionContext.value || undefined
    })
    entityDefinition.value = res || {}
    entityFields.value = res?.fields || []
    await Promise.all([
      loadListConfig({ refreshConfig: true }),
      loadVersionCapabilities(requestedEntityCode, capabilitiesGeneration)
    ])
    if (!props.embedded
        || toolbarButtons.value.length > 0
        || rowActionButtons.value.length > 0) {
      await loadDefaultForm()
    }
    await loadEntityStatusMap()
    queryFields.value.forEach((field: any) => {
      queryForm[field.fieldCode] = field.defaultValue ?? ''
    })
    await loadDataList(options)
  } catch (error) {
    console.error('加载实体定义失败:', error)
    loadError.value = error?.message || '无法读取实体或列表配置，请检查发布状态后重试。'
    if (options?.throwOnError === true) throw error
  } finally {
    loading.value = false
  }
}
// 加载列表配置
const loadListConfig = async (options: { refreshConfig?: boolean } = {}) => {
  if (!entityDefinition.value?.id || !runtimeListKey.value) return
  try {
    const schema = await entityListRuntimeApi.getSchema(
      entityCode.value,
      runtimeListKey.value,
      runtimeScene.value,
      {
        // 初始化和用户显式刷新先读取当前配置；普通操作仍校验页面已加载的摘要。
        configHash: options.refreshConfig ? undefined : listConfig.value?.configHash || props.configHash,
        runtimeContext: scopeRuntimeContext.value,
        compositionContext: props.compositionContext,
      }
    )
    listConfig.value = schema || null
    listConfigFields.value = schema?.fields || []
    const configuredPageSize = Number(safeParseConfig(schema?.viewConfig)?.pagination?.pageSize)
    if (props.embedded && Number(props.pageSize) > 0) {
      pageSize.value = Number(props.pageSize)
    } else if (configuredPageSize > 0) {
      pageSize.value = configuredPageSize
    }
  } catch (e) {
    console.error('加载列表配置失败:', e)
    // 刷新失败保留原配置与用户筛选，允许再次刷新；首次加载由外层显示初始化错误。
    if (!options.refreshConfig || !listConfig.value) {
      listConfig.value = null
      listConfigFields.value = []
    }
    // 保留请求层的 errorCode、traceId 和 HTTP 状态，供嵌入宿主诊断与恢复判断。
    throw e || new Error('列表不存在、尚未发布，或当前账号没有访问权限。')
  }
}
// 加载新增数据表单
const loadDefaultForm = async (notifyOnError = false) => {
  if (!entityCode.value) return false
  if (props.defaultForm) {
    loadedDefaultForm.value = null
    return true
  }
  // Embed Session 已在启动时完成默认表单解析；没有固定表单就代表该
  // Session 不允许新增/编辑，不能再次查询当前 ACTIVE，否则旧会话会在
  // 管理员发布新表单后发生版本漂移。普通 Flow 页面仍保留原有动态解析。
  if (!props.allowDefaultFormResolve) {
    loadedDefaultForm.value = null
    if (notifyOnError) {
      ElMessage.error('当前固定列表版本没有可用的默认表单')
    }
    return false
  }
  try {
    const res = await getFormForNewData(entityCode.value, { silentError: true })
    loadedDefaultForm.value = res || null
    return true
  } catch (e) {
    console.error('加载新增数据表单失败:', e)
    loadedDefaultForm.value = null
    if (notifyOnError) {
      showRequestError(e, e?.message || '加载最新发布表单失败，请稍后重试')
    }
    return false
  }
}
/** 加载实际列表数据；throwOnError 仅供需要确认刷新结果的内部调用方使用。 */
const loadDataList = async (options: { throwOnError?: boolean } = {}) => {
  if (!entityCode.value) return
  const requestSequence = ++dataRequestSequence
  const isCurrent = () => requestSequence === dataRequestSequence
  tableLoading.value = true
  dataError.value = ''
  try {
    if (missingCustomList.value) throw new Error(missingCustomListMessage.value)
    // 发布配置可能撤销列排序；每次查询重新校验，不携带已失效的排序字段。
    if (sortState.value) {
      sortState.value = resolveListColumnSort(listFields.value, {
        prop: sortState.value.sortField,
        order: sortState.value.sortDirection === 'asc' ? 'ascending' : 'descending'
      })
    }
    resolvedInputParameters.value = resolveListFilterParameters(
      listConfig.value?.viewConfig,
      props.context?.params || props.context?.parameters || {},
      props.mappedFilterParameters
    )
    const params = buildRequestFilters()
    const res = await entityListRuntimeApi.query(
      entityCode.value,
      runtimeListKey.value,
      {
        pageNum: pageNum.value,
        pageSize: pageSize.value,
        scene: runtimeScene.value,
        configHash: listConfig.value?.configHash || props.configHash,
        runtimeContext: scopeRuntimeContext.value,
        compositionContext: props.compositionContext,
        ...(sortState.value || {}),
        filters: params,
        context: relatedContentRuntimeContext.value
      }
    )
    // 快速切换升降序或页码时，只接受最后一次请求，旧响应不得覆盖新顺序。
    if (!isCurrent()) return
    if (Array.isArray(res)) {
      total.value = res.length
      const start = (pageNum.value - 1) * pageSize.value
      dataList.value = res.slice(start, start + pageSize.value)
    } else {
      const pageRecords = res?.list || res?.records || res?.rows || []
      dataList.value = pageRecords
      total.value = Number(res?.total ?? pageRecords.length)
      pageNum.value = Number(res?.pageNum ?? res?.current ?? pageNum.value)
      pageSize.value = Number(res?.pageSize ?? res?.size ?? pageSize.value)
    }
    await loadRefEntityNames(isCurrent)
  } catch (error) {
    if (!isCurrent()) return
    console.error('加载数据列表失败:', error)
    if (props.mappedFilterParameters.length) {
      dataList.value = []
      selectedRows.value = []
      total.value = 0
    }
    dataError.value = error?.message || '无法读取列表数据；当前页面不会把错误显示成空列表。'
    if (options?.throwOnError === true) throw error
  } finally {
    if (isCurrent()) tableLoading.value = false
  }
}
/** 表头排序作用于全部筛选结果，每次改变后从第一页读取；重复初始化事件不重新查询。 */
const handleSortChange = (payload: { prop?: string, order?: string | null }) => {
  const next = resolveListColumnSort(listFields.value, payload)
  if (next?.sortField === sortState.value?.sortField
      && next?.sortDirection === sortState.value?.sortDirection) return
  sortState.value = next
  pageNum.value = 1
  loadDataList()
}
// 查询
const handleSearch = () => {
  // 普通业务列表的筛选语义已改变：旧选中行可能被隐藏，却仍能触发导出或删除。
  // 选择器场景需要跨查询收集数据且有“已选择”计数，保留其原有选择行为。
  if (!selectionScene.value) selectedRows.value = []
  pageNum.value = 1
  loadDataList()
}
// 重置
const handleReset = () => {
  clearQueryForm()
  queryFields.value.forEach((field: any) => {
    queryForm[field.fieldCode] = field.defaultValue ?? ''
  })
  handleSearch()
}
// 分页
const handleSizeChange = (val: number) => {
  pageSize.value = val
  pageNum.value = 1
  loadDataList()
}
const handlePageChange = (val: number) => {
  pageNum.value = val
  loadDataList()
}
/**
 * 删除确认和实际提交分开反馈；提交期间禁止关闭确认框，避免网络未结束便释放重复点击保护。
 * 删除成功后等待列表刷新，失败也关闭本次确认并恢复按钮，允许用户重新操作。
 */
async function confirmDeletion(message: string, title: string, remove: () => Promise<any>, execution?: any) {
  let submitting = false
  try {
    await ElMessageBox.confirm(message, title, {
      type: 'warning', confirmButtonText: '确认删除', cancelButtonText: '取消',
      closeOnClickModal: false, closeOnPressEscape: false,
      beforeClose: async (action: string, instance: any, done: () => void) => {
        if (submitting) return
        if (action !== 'confirm') { done(); return }
        submitting = true
        instance.confirmButtonLoading = true
        execution?.startLoading()
        try {
          await remove()
          ElMessage.success('删除成功')
          await loadDataList()
        } catch (error: any) {
          showRequestError(error, error?.message || '删除失败')
        } finally {
          instance.confirmButtonLoading = false
          done()
        }
      }
    })
  } catch (error: any) {
    if (error !== 'cancel' && error !== 'close') {
      showRequestError(error, error?.message || '删除失败')
    }
  }
}

const handleDelete = async (row: any, _button?: any, execution?: any) => {
  // 确认期间页面可能刷新，删除目标和发布上下文必须固定为点击时的值。
  const code = entityCode.value, listKey = listConfig.value?.listKey
  const releaseContext = { ...listReleaseContext.value }, recordId = row.id
  await confirmDeletion(
    '删除后该条业务数据将无法在列表中恢复，并可能影响关联表单、引用字段和流程记录。确定继续吗？',
    '删除业务数据',
    () => entityDataApi.delete(code, recordId, listKey, releaseContext),
    execution
  )
}

const handleBatchDelete = async (_button?: any, execution?: any) => {
  if (selectedRows.value.length === 0) {
    ElMessage.warning('请先选择数据')
    return
  }
  const recordIds = selectedRows.value.map(row => row.id)
  const code = entityCode.value, listKey = listConfig.value?.listKey
  const releaseContext = { ...listReleaseContext.value }
  await confirmDeletion(
    `将删除选中的 ${recordIds.length} 条业务数据，关联表单、引用字段和流程记录可能受影响。确定继续吗？`,
    '批量删除业务数据',
    async () => {
      await entityDataApi.batchDelete(code, recordIds, listKey, releaseContext)
      selectedRows.value = []
    },
    execution
  )
}
// 导出数据
const excelActionDialog = ref(null)
const excelPreparing = ref(false)
/** 默认入口只提交发布来源和标准按钮，方案始终由服务端解析当前默认设置。 */
async function handleExcelAction(buttonCode: string) {
  if (excelPreparing.value) return
  excelPreparing.value = true
  try {
    const recordIds = buttonCode === 'exportSelected' ? selectedRows.value.map(r => r.id) : []
    const filters = buildRequestFilters()
    const prepared = await entityExcelApi.prepare({
      ownerType: 'LIST', ownerId: String(listConfig.value?.id || ''), entityCode: entityCode.value,
      buttonCode, listKey: listConfig.value?.listKey, ...listReleaseContext.value,
      compositionContext: compositionContext.value || undefined, recordIds, filters
    })
    await excelActionDialog.value.open(prepared, { recordIds, filters })
  } catch (error: any) { showRequestError(error, error.message || 'Excel 操作失败') }
  finally { excelPreparing.value = false }
}
const handleExport = async (exportType: string) => {
  return handleExcelAction(exportType === 'SELECTED' ? 'exportSelected' : 'exportAll')
}
const handleEventAction = async ({
  button,
  row,
  selectedRows: actionRows = []
}: {
  button: any
  row?: any
  selectedRows?: any[]
}) => {
  if (!listConfig.value?.id || !button?.key) {
    ElMessage.warning('按钮缺少可执行的事件绑定来源')
    return
  }
  const eventCode = row ? 'ROW_BUTTON_CLICK' : 'TOOLBAR_BUTTON_CLICK'
  // 事件准备和实际导出使用同一份选择及筛选，避免等待响应时页面条件变化。
  const recordIds = actionRows.map(item => item.id).filter(Boolean)
  const filters = buildRequestFilters()
  try {
    const result = await uiEventBindingApi.execute(eventCode, {
      configType: 'LIST',
      configId: String(listConfig.value.id),
      configHash: listConfig.value?.configHash || props.configHash,
      runtimeContext: scopeRuntimeContext.value,
      compositionContext:
        compositionContext.value || undefined,
      entityCode: entityCode.value,
      listKey: listConfig.value.listKey,
      targetType: 'BUTTON',
      targetKey: String(button.key),
      recordId: row?.id,
      selectedIds: recordIds,
      // 按钮、记录与选择集由服务端按发布快照和 ID 重建；客户端不提交可伪造副本。
      input: { filters, params: resolvedInputParameters.value },
      context: {
        ...(props.context || {}),
        listId: String(listConfig.value.id),
        scene: runtimeScene.value
      }
    })
    await applyButtonEffects(result?.effects || [], { recordIds, recordId: row?.id, filters })
    if (result?.message) {
      ElMessage.success(result.message)
    }
  } catch (error: any) {
    showRequestError(error, '按钮操作执行失败')
  }
}
/** 与表单共用严格效果分发，未知能力明确报错，避免按钮点击被静默吞掉。 */
async function applyButtonEffects(effects: any[], context: any = {}) {
  await applyRuntimeEventEffects({ effects }, {
    excel: (effect: any) => excelActionDialog.value.open(effect, context),
    refresh: () => loadDataList(),
    message: (effect: any) => ElMessage({ type: effect.level || 'success', message: effect.message }),
    navigate: (effect: any) => router.push(effect.route),
    download: (effect: any) => ElMessage.success(effect.message || '下载任务已创建')
  })
}
// 判断是否可审批
const canAction = (row: any, buttonKey: string) => {
  return canExecuteAction(row, buttonKey)
}
const getActionReason = (row: any, buttonKey: string) => {
  return getActionCapabilityReason(row, buttonKey)
}
// 打开新增弹窗
/** 工具栏只有唯一选中行时才允许取行字段，避免多选时静默使用第一条。 */
function buttonParameters(button: any, row?: any) {
  const mappings = button?.parameterMappings || []
  if (!row && mappings.some((item: any) => ['FIELD', 'RECORD_ID'].includes(item.sourceType))) {
    if (selectedRows.value.length !== 1) throw new Error('此按钮需要当前行数据，请先选择一条记录')
    row = selectedRows.value[0]
  }
  return mapPageParameters(mappings, { data: row || {}, recordId: row?.id, params: relatedContentRuntimeContext.value.params })
}
const handleCreate = async (button?: any) => {
  if (createFormLoading.value) return
  createFormLoading.value = true
  try {
    const parameters = buttonParameters(button)
    await formDialogRef.value?.openCreate({
      loadForm: () => loadOpeningForm(button, 'TOOLBAR'),
      initialData: props.createInitialData,
      parameters: {
        ...(props.context?.parameters || {}),
        ...(props.createContext?.parameters || {}),
        ...(props.createContext?.params || {}),
        ...parameters
      },
      context: {
        ...relatedContentRuntimeContext.value,
        ...(props.createContext || {})
      }
    })
  } catch (error: any) {
    showRequestError(error, error?.message || '加载按钮指定表单失败')
  } finally {
    createFormLoading.value = false
  }
}
// 打开编辑弹窗
const handleEdit = async (row: any, button?: any) => {
  try {
    await formDialogRef.value?.openEdit(row, {
      loadForm: () => loadOpeningForm(button, 'ROW'),
      context: { ...relatedContentRuntimeContext.value, params: { ...relatedContentRuntimeContext.value.params, ...buttonParameters(button, row) } }
    })
  } catch (error: any) {
    showRequestError(error, error?.message || '加载按钮指定表单失败')
  }
}

/** 新打开重新解析发布指针；结果只交给对应面板，不回写共享默认表单，防止旧响应污染新入口。 */
async function loadOpeningForm(button: any, placement: 'TOOLBAR' | 'ROW') {
  if (button?.targetFormId) return loadRuntimeButtonForm(button, placement)
  if (props.defaultForm) return props.defaultForm
  if (!props.allowDefaultFormResolve) throw new Error('当前固定列表版本没有可用的默认表单')
  return getFormForNewData(entityCode.value, { silentError: true })
}

// 打开查看弹窗
const handleView = async (row: any, button?: any) => {
  try {
    await approvalDialogRef.value?.openView(row, {
      loadForm: () => loadRuntimeButtonForm(button, 'ROW'),
      context: { ...relatedContentRuntimeContext.value, params: { ...relatedContentRuntimeContext.value.params, ...buttonParameters(button, row) } }
    })
  } catch (error: any) {
    showRequestError(error, error?.message || '加载按钮指定表单失败')
  }
}

// 打开审批弹窗
const handleApprove = async (row: any, button?: any) => {
  try {
    await approvalDialogRef.value?.openApprove(row, {
      loadForm: () => loadRuntimeButtonForm(button, 'ROW'),
      context: relatedContentRuntimeContext.value,
      // 实体列表的审批目标必须来自服务端动作能力；即便旧响应或自定义数据源
      // 缺少 actionCapabilities，也不得回退到记录级 currentTaskId。
      requireActionCapability: true
    })
  } catch (error: any) {
    showRequestError(error, error?.message || '加载按钮指定表单失败')
  }
}

async function loadRuntimeButtonForm(
  button: any,
  placement: 'TOOLBAR' | 'ROW'
) {
  // 未指定表单时由详情入口解析流程节点表单或实体默认表单，按钮参数允许为空。
  if (!button?.targetFormId) return null
  await loadListConfig()
  const buttons = placement === 'TOOLBAR'
    ? toolbarButtons.value
    : rowActionButtons.value
  const runtimeButton = buttons.find((candidate: any) =>
    String(candidate?.key || '') === String(button?.key || '')
    && String(candidate?.targetFormId || '')
      === String(button?.targetFormId || '')
  )
  if (!runtimeButton) {
    throw new Error('列表按钮运行时配置已更新，请刷新页面后重试')
  }
  return loadExplicitListButtonForm(runtimeButton, { ...props.context?.runtimeContext, listKey: runtimeListKey.value, buttonId: runtimeButton.key, compositionContext: compositionContext.value || undefined })
}

const handleVersions = async (row: any) => {
  if (!showVersionAction.value) return
  await versionDrawerRef.value?.open(row)
}
const confirmSelection = () => {
  const rows = effectiveSelectionMode.value === 'SINGLE'
    ? selectedRows.value.slice(0, 1)
    : selectedRows.value
  const mappings = safeParseConfig(
    listConfig.value?.selectionConfig
  )?.returnMappings
  emit('confirm', rows.map(row =>
    applySelectionReturnMappings(row, mappings)))
}

// 监听实体编码变化
watch(() => [
  entityCode.value,
  runtimeListKey.value,
  props.configHash,
  props.entityCode ? undefined : route.query.listEntryMenu
], (_current, previous) => {
  if (previous?.length) selectedRows.value = []
  if (entityCode.value && runtimeListKey.value) {
    loadEntityDefinition()
  } else {
    dataRequestSequence += 1
    sortState.value = null
    resetVersionCapabilities()
  }
}, { immediate: true })

watch(
  () => runtimeInputFingerprint(),
  (value, previous) => {
    if (value === previous
        || loading.value
        || !entityDefinition.value?.id) {
      return
    }
    pageNum.value = 1
    loadDataList()
  }
)

function buildRequestFilters() {
  return buildListRequestFilters(
    queryForm,
    queryFields.value,
    props.fixedFilters
  )
}

function clearQueryForm() {
  Object.keys(queryForm).forEach(key => {
    delete queryForm[key]
  })
}

function runtimeInputFingerprint() {
  try {
    return JSON.stringify([props.fixedFilters || {}, props.context?.params || props.context?.parameters || {}])
  } catch {
    return 'unserializable-fixed-filters'
  }
}

watch(
  () => props.pageSize,
  value => {
    if (!props.embedded) return
    const next = Number(value)
    if (!Number.isFinite(next) || next <= 0 || next === pageSize.value) return
    pageSize.value = next
    pageNum.value = 1
    if (entityDefinition.value?.id) loadDataList()
  }
)

watch(
  () => selectedRows.value.map((row: any) => String(row?.id || '')).join('\u0000'),
  () => {
    // 这个事件只在 iframe 内交给 NativeEmbeddedListPage；跨域 Bridge
    // 会在 controller 边界再裁剪为 id + 空 values，不会泄露原生整行。
    emit('selection-change', [...selectedRows.value])
  }
)

function focus() {
  const control = globalThis.document?.querySelector?.(
    '.entity-data-list button:not([disabled]), '
      + '.entity-data-list input:not([disabled]), '
      + '.entity-data-list [tabindex="0"]'
  )
  control?.focus?.()
}

/**
 * 等待初始化后刷新；首次实体/配置加载失败时重走初始化，避免仅查询数据却保留错误页。
 * 普通父组件沿用就地提示，Embed 显式要求抛错后才能向宿主确认刷新成功。
 */
async function reload(options: { throwOnError?: boolean } = {}) {
  await entityLoadPromise?.catch(() => {})
  if (loadError.value || !entityDefinition.value?.id || !listConfig.value) {
    return loadEntityDefinition(options)
  }
  try {
    await loadListConfig({ refreshConfig: true })
    return loadDataList(options)
  } catch (error) {
    dataError.value = error?.message || '刷新列表配置失败，请稍后重试'
    if (options.throwOnError) throw error
  }
}

/** Excel 的表单批量入口只读取当前选择器的参数，不复用页面之外的残留选中状态。 */
function getExcelSelection() {
  if (loadError.value || dataError.value || tableLoading.value || !listConfig.value?.id) throw new Error('列表尚未准备就绪，请完成加载后重试')
  return { recordIds: selectedRows.value.map(row => row.id), filters: buildRequestFilters() }
}

defineExpose({ focus, reload, getExcelSelection })
</script>
<style scoped lang="scss">
.entity-data-list {
  padding: 10px;

  &.embedded {
    padding: 0;
  }
  
  .loading-container {
    padding: 10px;
  }
  .list-runtime-diagnostics {
    flex: 1 1 auto;
    min-width: 32px;
  }
  .list-runtime-diagnostics :deep(.runtime-version-diagnostics__trigger) {
    width: 100%;
  }
  .list-runtime-diagnostics__trigger {
    display: block;
    min-height: 32px;
  }
  .list-runtime-diagnostics--fallback {
    margin: 0 4px 8px;
  }
  .master-detail-hint {
    margin-bottom: 12px;
  }
  .selection-footer {
    display: flex;
    align-items: center;
    justify-content: space-between;
    margin-top: 12px;
    padding: 12px 4px 0;
    border-top: 1px solid var(--el-border-color-lighter);
  }
}
</style>
