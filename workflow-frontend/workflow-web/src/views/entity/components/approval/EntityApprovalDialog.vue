<template>
  <ExcelActionDialog ref="excelActionDialog" @imported="emit('success')" />
  <el-dialog
    v-model="presentedDialogVisible"
    width="75%"
    :class="[
      'entity-form-dialog',
      'entity-approval-dialog',
      { 'entity-form-dialog--seamless': seamlessPresentation }
    ]"
    top="3vh"
    :fullscreen="seamlessPresentation"
    :modal="!seamlessPresentation"
    :lock-scroll="!seamlessPresentation"
    :close-on-click-modal="false"
    :before-close="beforeDialogClose"
    @closed="handleDialogClosed"
  >
    <template #header="{ titleId, titleClass }">
      <RuntimeVersionDiagnostics
        ref="runtimeDiagnosticsRef"
        :entries="dialogRuntimeDiagnosticEntries"
        :copy-entries="dialogRuntimeDiagnosticCopyEntries"
        copy-title="业务数据运行版本排障信息"
        :reset-key="dialogRuntimeDiagnosticResetKey"
      >
        <span
          :id="titleId"
          :class="[titleClass, 'approval-dialog-title']"
        >{{ approvalDialogTitle }}</span>
      </RuntimeVersionDiagnostics>
    </template>
    <div class="approval-dialog-body">
      <el-skeleton v-if="initialLoading" :rows="7" animated aria-label="正在加载数据" />
      <el-alert v-else-if="initialLoadError" :title="initialLoadError" type="error" :closable="false" />
      <template v-else>
        <el-alert
          v-if="approvalConflictMessage"
          :title="approvalConflictMessage"
          type="warning"
          show-icon
          :closable="false"
          class="approval-conflict-message"
        />
        <el-alert v-if="progressError" :title="progressError" type="error" :closable="false">
          <el-button @click="loadCurrentProgress">重试流程历史</el-button>
        </el-alert>
        <el-alert v-if="archiveLoadError" :title="archiveLoadError" type="error" :closable="false" />
        <el-tabs v-model="activeDialogTab" type="border-card" class="approval-tabs">
          <el-tab-pane v-if="approvalShowBasicTab" label="基本信息" name="basic">
            <EntityApprovalBasicInfo
              ref="basicInfoRef"
              v-model:entityData="entityData"
              :approvalNormalForm="approvalNormalForm"
              :formReadonly="approvalFormReadonly"
              :approval-required-field-codes="approvalRequiredFieldCodes"
              :mode="approvalRuntimeMode"
              :entityCode="effectiveEntityCode"
              :entityDefinition="entityDefinition"
              :entityFields="entityFields"
              :context="approvalRuntimeContext"
              :dataSourceRuntime="dataSourceRuntime"
              :excludedNodeIds="approvalLiftedRootNodeIds"
              :form-actions="formActions"
              :action-loading-key="actionLoadingKey"
              :entity-status-options="entityStatusOptions"
              @form-action="handleFormAction"
            />
          </el-tab-pane>

          <el-tab-pane
            v-for="tab in approvalNodeTabs"
            :key="tab.name"
            :label="tab.label"
            :name="tab.name"
          >
            <EntityApprovalBasicInfo
              :ref="(instance) => setNodeTabRef(tab.name, instance)"
              v-model:entityData="entityData"
              :approvalNormalForm="approvalNormalForm"
              :formReadonly="approvalFormReadonly"
              :approval-required-field-codes="approvalRequiredFieldCodes"
              :mode="approvalRuntimeMode"
              :entityCode="effectiveEntityCode"
              :entityDefinition="entityDefinition"
              :entityFields="entityFields"
              :context="approvalRuntimeContext"
              :dataSourceRuntime="dataSourceRuntime"
              :nodeRootParentId="tab.rootParentId"
              :form-actions="formActions"
              :action-loading-key="actionLoadingKey"
              :entity-status-options="entityStatusOptions"
              @form-action="handleFormAction"
            />
          </el-tab-pane>

          <!-- 延迟到页签可见后再创建 Viewer，避免在零尺寸隐藏容器中初始化。 -->
          <el-tab-pane
            v-if="hasProcessHistory"
            label="流程图"
            name="diagram"
            lazy
          >
            <EntityProcessRoundHistory v-loading="progressLoading" view="diagram" :bpmn-xml="bpmnXml" :progress-data="progressData"
              :process-instance-id="currentTask?.processInstanceId || ''" :process-history="processHistory"
              :archive-rounds="archiveRounds" :archive-form-context="archiveFormContext" />
          </el-tab-pane>

          <!-- 原生实例和迁入档案共用查看页签，没有流程历史的普通记录不显示。 -->
          <el-tab-pane v-if="hasProcessHistory" label="审批历史" name="history" lazy>
            <EntityProcessRoundHistory v-loading="progressLoading" view="history" :bpmn-xml="bpmnXml" :progress-data="progressData"
              :process-instance-id="currentTask?.processInstanceId || ''" :process-history="processHistory"
              :archive-rounds="archiveRounds" :archive-form-context="archiveFormContext" />
          </el-tab-pane>

          <el-tab-pane
            v-if="currentTask?.processInstanceId && userStore.isSuperAdmin"
            label="动作执行记录"
            name="actionExecutions"
          >
            <FlowActionExecutionLog
              :process-instance-id="currentTask.processInstanceId"
              :active="activeDialogTab === 'actionExecutions'"
            />
          </el-tab-pane>
        </el-tabs>

        <ApprovalDecisionPanel
          v-if="showApprovalDecisionSection"
          ref="approvalDecisionRef"
          v-model:action="approveForm.action"
          v-model:comment="approveForm.comment"
          v-model:expanded="approvalDecisionExpanded"
          :approval-config="effectiveApprovalConfig"
          :preview="nextApproverPreview"
          :loading="nextApproverPreviewLoading"
          :submitting="approveSubmitLoading"
          :task-id="currentTask?.taskId || ''"
          :action-label="selectedApprovalOption?.label || ''"
          :form-data="entityData || {}"
        />
      </template>
    </div>

    <template #footer>
      <div class="approval-dialog-footer">
        <ApprovalWorkflowMenu
          :task="isViewMode ? null : currentTask"
          :instance-id="String(currentTask?.processInstanceId || '')"
          :active="presentedDialogVisible && !initialLoading && !initialLoadError"
          :allow-return="canUseHistoryReturn"
          :dirty="Boolean(savedApprovalFingerprint) && savedApprovalFingerprint !== approvalFingerprint()"
          :form-reference="approvalActionFormContext"
          @completed="handleWorkflowOperationCompleted"
          @history-resubmit="applyHistoryResubmit"
        />
        <FormActionBar v-if="!initialLoading && !initialLoadError"
          class="approval-form-actions"
          :actions="footerActions"
          :loading-key="actionLoadingKey"
          @action="handleFormAction"
        />
      </div>
    </template>
  </el-dialog>
  <FormButtonActionHost v-if="processDialogVisible" ref="buttonActionHostRef" />
</template>

<script setup lang="ts">
import { buildRuntimeContext } from '@flow/workflow-core/form-runtime/context'
import FormButtonActionHost from '@/components/FormButtonActionHost.vue'
import { uiExtensionRuntimeApi } from '@/api/uiConfig'
import { resolvePageParameters } from '@flow/workflow-core/page-parameters'
import { ref, reactive, computed, watch, nextTick } from 'vue'
import { useRouter } from 'vue-router'
import { useWorkspacePage } from '@/composables/useWorkspacePage'
import { showRequestError } from '@/shared/request'
import { applyFormEffects, confirmFormAction } from '@/shared/form-event-effects'
import { notifyFormClose } from '@/shared/form-close-event'
import ExcelActionDialog from '@/components/excel/ExcelActionDialog.vue'
const excelActionDialog = ref(null)
import { ElMessage } from 'element-plus'
import { entityDataApi } from '@/api/entity'
import { historyImportApi } from '@/api/historyImport'
import { completeTask } from '@/api/processTask'
import FormActionBar from '@/components/FormActionBar.vue'
import {
  isRuntimeFieldVisible,
  isRuntimeFormReadonly,
  createFormDataSourceRuntime,
  normalizeEntityRecordForForm,
  resolveRuntimeFormTabLayout
} from '@flow/workflow-core/form-runtime'
import { useProcessDetail } from '@/composables/useProcessDetail'
import { useNextApproverPreview } from '@/composables/useNextApproverPreview'
import { useUserStore } from '@/stores/user'
import EntityApprovalBasicInfo from './EntityApprovalBasicInfo.vue'
import EntityProcessRoundHistory from './EntityProcessRoundHistory.vue'
import ApprovalDecisionPanel from './ApprovalDecisionPanel.vue'
import ApprovalWorkflowMenu from './ApprovalWorkflowMenu.vue'
import FlowActionExecutionLog from '@/components/FlowActionExecutionLog.vue'
import RuntimeVersionDiagnostics from '@/components/RuntimeVersionDiagnostics.vue'
import {
  resolveApprovalDialogTitle,
  resolveApprovalEntityCode,
  resolveApprovalFormConfig
} from '@flow/workflow-core/workflow/approval-display'
import {
  runFormAction,
  executeCustomFormAction,
  resolveRuntimeFormActions
} from '@/shared/form-action-runtime'
import { footerFormActions } from '@flow/workflow-core/form-actions'
import { isWorkflowReady } from '@/shared/entity-design'
import {
  buildEntityStatusMap,
  withEntityStatusRuntimeForm
} from '@flow/workflow-core/entity-status-runtime'
import {
  hasNextApproverPresentation,
  normalizeNextApproverPreview
} from '@flow/workflow-core/next-approver'
import { BUSINESS_TRACE_HEADER } from '@/shared/request'
import { resolveActionableTaskId } from '@/utils/listButtonPermission'
import { formatRuntimeCodeVersion } from '@/shared/runtime-diagnostics'
import { isReservedApprovalActionCode } from '@flow/workflow-core/workflow-operation-guards'
import { taskApprovalConflictMessage } from '@flow/workflow-core/workflow-task-actions'

const buttonActionHostRef = ref<any>()
const props = withDefaults(defineProps<{
  entityCode?: string
  defaultForm?: any
  entityDefinition?: any
  entityFields?: any[]
  listKey?: string
  listConfigHash?: string
  entityStatusOptions?: any[]
  formPresentation?: 'seamless' | 'dialog'
}>(), {
  entityCode: '',
  defaultForm: null,
  entityDefinition: () => ({}),
  entityFields: () => [],
  listKey: '',
  listConfigHash: '',
  entityStatusOptions: () => [],
  formPresentation: 'dialog'
})

const emit = defineEmits<{
  success: []
  closed: []
}>()
const userStore = useUserStore()
const router = useRouter()
const launchRuntimeContext = ref<Record<string, any>>({})
const listReleaseContext = computed(() => ({
  listScopeEntry: launchRuntimeContext.value.listScopeEntry,
  configHash:
    props.listConfigHash || undefined,
  compositionContext:
    launchRuntimeContext.value?.compositionContext || undefined
}))

const processDialogVisible = ref(false)
const initialLoading = ref(false)
const initialLoadError = ref('')
const workspacePage = useWorkspacePage()
const presentedDialogVisible = workspacePage.visibleWhenActive(processDialogVisible)
const seamlessPresentation = computed(() => props.formPresentation === 'seamless')
const activeDialogTab = ref('basic')
const approveSubmitLoading = ref(false)
const approvalConflictMessage = ref('')
const formActions = ref<any[]>([])
const actionPendingKey = ref('')
const actionLoadingKey = ref('')
const currentTask = ref<any>(null)
const historyResubmit = ref(false)
const archiveRounds = ref<any[]>([])
const archiveLoadError = ref('')
const hasProcessHistory = computed(() => Boolean(currentTask.value?.processInstanceId) || archiveRounds.value.length > 0)
let archiveSession = 0
let closeNotifiedSession = 0

/** 关闭或切换记录时撤销旧查询，避免上一条业务记录的档案出现在新详情中。 */
function resetArchiveRounds() {
  archiveRounds.value = []
  archiveLoadError.value = ''
  return ++archiveSession
}

/** 实体详情授权通过后查询其流程档案；失败保留基本信息，并明确提示历史未加载。 */
async function loadArchiveRounds(entityCode: string, recordId: string, session: number) {
  if (!entityCode || !recordId || session !== archiveSession) return
  try {
    const rounds = await historyImportApi.archives(entityCode, recordId, archiveFormContext.value)
    if (session === archiveSession) archiveRounds.value = rounds
  } catch {
    if (session === archiveSession) archiveLoadError.value = '流程历史加载失败，请重新打开查看'
  }
}
const isViewMode = ref(false)
const overrideForm = ref<any>(null)
const runtimeDiagnosticsRef = ref<InstanceType<typeof RuntimeVersionDiagnostics>>()
const formReleaseContext = computed(() => ({
  runtimeContext: buildRuntimeContext(launchRuntimeContext.value, overrideForm.value || {}),
  configHash:
    overrideForm.value?.configHash || undefined,
  compositionContext:
    launchRuntimeContext.value?.compositionContext || undefined
}))
// 迁入档案复用当前详情的表单入口，服务端按同一个用户和记录重新校验。
const archiveFormContext = computed(() => {
  const form = overrideForm.value || formConfig.value
  return {
    entityCode: effectiveEntityCode.value,
    recordId: entityData.value?.id,
    formId: form?.id || form?.formId,
    listKey: launchRuntimeContext.value.sourceListKey,
    listConfigHash: launchRuntimeContext.value.sourceListConfigHash,
    listScopeEntry: listReleaseContext.value.listScopeEntry,
    runtimeContext: buildRuntimeContext(launchRuntimeContext.value, form || {})
  }
})
const basicInfoRef = ref<any>()
const nodeTabRefs = ref<Record<string, any>>({})
const approvalDecisionRef = ref<any>()
const approvalDecisionExpanded = ref(true)

const approveForm = reactive({
  action: 'approve',
  comment: '',
  transferTo: ''
})

const {
  bpmnXml,
  progressData,
  processHistory,
  entityData,
  formConfig,
  formConfigs,
  approvalConfig,
  processRuntimeMetadata,
  loadProcessDetail,
  loadProcessFormRuntime,
  progressLoading,
  progressError,
  resetProcessDetail
} = useProcessDetail()

// 审批表单仍使用弹窗，但关闭所属标签时也必须保护已填写的数据和意见。
let savedApprovalFingerprint = ''
const approvalFingerprint = () => JSON.stringify([entityData.value, approveForm])
workspacePage.registerGuard(() => processDialogVisible.value && !isViewMode.value
  && Boolean(savedApprovalFingerprint) && savedApprovalFingerprint !== approvalFingerprint())

const approvalDialogTitle = computed(() => {
  // 迁入档案没有引擎运行态，不能将实体的“未发起”展示为旧流程状态；结束结果由档案展示。
  const titleData = archiveRounds.value.length > 0 && !currentTask.value?.processInstanceId
    ? { ...entityData.value, processStatus: null, process_status: null }
    : entityData.value
  return resolveApprovalDialogTitle(currentTask.value?.name, titleData, props.entityStatusOptions)
})

// 计算属性：获取当前有效的审批配置
const effectiveApprovalConfig = computed(() => {
  if (historyResubmit.value) {
    return { enabled: true, commentLabel: '重提说明', options: [
      { value: 'resubmit', label: '重新提交', type: 'primary', showComment: true }
    ] }
  }
  if (approvalConfig.value) {
    return approvalConfig.value
  }
  return {
    enabled: true,
    commentLabel: '审批意见',
    options: [
      { value: 'approve', label: '通过', type: 'primary', showComment: true },
      { value: 'reject', label: '驳回', type: 'danger', showComment: true }
    ]
  }
})

const workflowFormConfig = computed(() =>
  resolveApprovalFormConfig(formConfig.value, props.defaultForm)
)
const effectiveFormConfig = computed(() =>
  overrideForm.value || workflowFormConfig.value
)
// 查看按钮可指定实体表单，它的授权入口与用于展示流程图的实例无关。
// 查看请求只沿用表单接口返回的坐标；流程节点表单会自带实例和节点，不能仅补实例 ID，
// 否则关联子页面会被误按流程默认表单校验。办理请求仍使用本次实际授权的待办。
const formProcessContext = computed(() => isViewMode.value
  ? {
      taskId: effectiveFormConfig.value?.runtimeContext?.taskId,
      processInstanceId: effectiveFormConfig.value?.runtimeContext?.processInstanceId
    }
  : {
      taskId: currentTask.value?.taskId,
      processInstanceId: currentTask.value?.processInstanceId
    })
const approvalFormReadonly = computed(() => {
  return isViewMode.value
    || isRuntimeFormReadonly(workflowFormConfig.value)
    || isRuntimeFormReadonly(effectiveFormConfig.value)
})
const statusAwareFormConfig = computed(() =>
  withEntityStatusRuntimeForm(
    effectiveFormConfig.value,
    props.entityFields,
    props.entityStatusOptions
  )
)
const approvalRuntimeMode = computed(() => isViewMode.value ? 'view' : 'approve')
const effectiveEntityCode = computed(() =>
  resolveApprovalEntityCode(
    props.entityCode,
    entityData.value,
    currentTask.value
  )
)
const approvalInputParameters = computed(() => {
  // 弹窗常驻在列表中，等实际记录加载后再校验表单必填参数。
  if (!processDialogVisible.value || !entityData.value) return {}
  return resolvePageParameters(effectiveFormConfig.value?.viewConfig,
    launchRuntimeContext.value.params || launchRuntimeContext.value.parameters || {})
})
const approvalRuntimeContext = computed(() => ({
  ...launchRuntimeContext.value,
  params: approvalInputParameters.value,
  entityCode: effectiveEntityCode.value,
  mode: approvalRuntimeMode.value,
  record: entityData.value,
  task: currentTask.value,
  ...formProcessContext.value,
  runtimeContext: effectiveFormConfig.value?.runtimeContext,
  entityStatusMap: buildEntityStatusMap(props.entityStatusOptions),
  entityStatusOptions: props.entityStatusOptions,
  configHash: effectiveFormConfig.value?.configHash
}))
const dataSourceRuntime = createFormDataSourceRuntime({
  executeDataSource: uiExtensionRuntimeApi.execute,
  getRecord: () => entityData.value || {},
  getRecordId: () => entityData.value?.id,
  getListKey: () => props.listKey,
  getMode: () => approvalRuntimeMode.value,
  getForm: () => approvalNormalForm.value
}).withContext(() => ({ params: approvalRuntimeContext.value.params, context: approvalRuntimeContext.value }))

const approvalNormalForm = computed(() => {
  const sourceForm = statusAwareFormConfig.value
  if (!sourceForm) return null
  const fields = (sourceForm.fields || [])
    .filter((f: any) => isRuntimeFieldVisible(f, approvalRuntimeMode.value))
  return {
    ...sourceForm,
    fields
  }
})
const approvalActionFormContext = computed(() => {
  const form = approvalNormalForm.value || effectiveFormConfig.value || {}
  return {
    formId: form.id || form.formId || undefined,
    configHash:
      form.configHash
      || formReleaseContext.value.configHash
  }
})
const canUseHistoryReturn = computed(() => !isViewMode.value && !approvalConflictMessage.value
  && (!effectiveFormConfig.value || formActions.value.some(action =>
    action.key === 'submitApproval' && action.visible !== false && action.enabled !== false)))
const resolvedDiagnosticForm = computed(() =>
  approvalNormalForm.value || effectiveFormConfig.value
)
const dialogRuntimeDiagnosticEntries = computed(() => {
  const process = processRuntimeMetadata.value || {}
  const form = resolvedDiagnosticForm.value
  const processValue = process.processInstanceId
    ? formatRuntimeCodeVersion(process.processKey, process.processVersion)
    : '未关联流程'
  const formValue = form
    ? form.formKey || form.name || '未记录运行表单'
    : '未记录运行表单'
  return [
    ...(process.processInstanceId
      ? [{ label: '流程', value: processValue }]
      : []),
    { label: '表单', value: formValue }
  ]
})
const dialogRuntimeDiagnosticCopyEntries = computed(() => {
  const process = processRuntimeMetadata.value || {}
  return [
    ...(props.listKey
      ? [{ label: '列表', value: props.listKey }]
      : []),
    ...dialogRuntimeDiagnosticEntries.value,
    { label: '记录 ID', value: entityData.value?.id },
    { label: '流程实例 ID', value: process.processInstanceId }
  ]
})
const dialogRuntimeDiagnosticResetKey = computed(() => [
  processDialogVisible.value ? 'open' : 'closed',
  isViewMode.value ? 'view' : 'approve',
  currentTask.value?.taskId || '',
  entityData.value?.id || '',
  processRuntimeMetadata.value?.processInstanceId || '',
  resolvedDiagnosticForm.value?.configHash
    || '',
].join(':'))

function handleDialogClosed() {
  if (processDialogVisible.value) return // 缓存页暂时隐藏弹窗时不丢弃审批上下文。
  resetArchiveRounds()
  resetProcessDetail()
  launchRuntimeContext.value = {} // 已关闭会话的迟到事件不得回填下一次打开的记录。
  runtimeDiagnosticsRef.value?.reset()
  approvalConflictMessage.value = ''
  processRuntimeMetadata.value = {}
  emit('closed')
}

/** 在清理流程上下文前通知本次关闭；审批完成后的任务已失效，改用同一实例的历史坐标。 */
function closeForm(reason: string, taskCompleted = false, done?: () => void) {
  if (!processDialogVisible.value) return
  const form = effectiveFormConfig.value
  if (closeNotifiedSession !== archiveSession && !initialLoading.value && !initialLoadError.value && form?.hasFormCloseBinding) {
    closeNotifiedSession = archiveSession
    const context = launchRuntimeContext.value
    const recordId = entityData.value?.id || undefined
    const runtimeContext = buildRuntimeContext({ ...context, ...formProcessContext.value, recordId }, form)
    if (taskCompleted && runtimeContext.processInstanceId) delete runtimeContext.taskId
    void notifyFormClose({
      form, entityCode: effectiveEntityCode.value, listKey: props.listKey,
      runtimeContext, mode: approvalRuntimeMode.value, reason, recordId,
      savedRecordId: reason === 'saved' ? recordId : undefined,
      params: context.params || context.parameters || {}
    })
  }
  if (done) done()
  else processDialogVisible.value = false
}

function beforeDialogClose(done: () => void) {
  if (approveSubmitLoading.value) return
  closeForm('dismiss', false, done)
}
const approvalTabLayout = computed(() =>
  resolveRuntimeFormTabLayout(approvalNormalForm.value, { data: entityData.value || {}, mode: approvalRuntimeMode.value, context: approvalRuntimeContext.value })
)
const approvalNodeTabs = computed(() => approvalTabLayout.value.tabs)
const approvalLiftedRootNodeIds = computed(() =>
  approvalTabLayout.value.liftedRootNodeIds
)
const approvalHasFormTabs = computed(() => approvalNodeTabs.value.length > 0)
const approvalShowBasicTab = computed(() =>
  approvalTabLayout.value.hasBaseContent || !approvalHasFormTabs.value
)
const approvalFormTabNames = computed(() => [
  ...(approvalShowBasicTab.value ? ['basic'] : []),
  ...approvalNodeTabs.value.map(tab => tab.name)
])
const firstApprovalFormTabName = computed(() =>
  approvalFormTabNames.value[0] || 'basic'
)
watch(approvalFormTabNames, names => {
  if ((activeDialogTab.value === 'basic' || String(activeDialogTab.value).startsWith('form_tab_')) && !names.includes(activeDialogTab.value)) {
    activeDialogTab.value = firstApprovalFormTabName.value
  }
})
const isApprovalFormTab = computed(() =>
  approvalFormTabNames.value.includes(activeDialogTab.value)
)
const selectedApprovalOption = computed(() =>
  effectiveApprovalConfig.value.options?.find(
    (option: any) => option.value === approveForm.action
  )
)
const approvalRequiredFieldCodes = computed<string[]>(() => effectiveApprovalConfig.value.enabled === false
  ? [] : selectedApprovalOption.value?.requiredFieldCodes || [])
const {
  preview: nextApproverPreview,
  loading: nextApproverPreviewLoading,
  reset: resetNextApproverPreview,
  refresh: refreshNextApproverPreview,
  schedule: scheduleNextApproverPreview,
  ensureCurrent: ensureNextApproverPreviewCurrent,
  getCurrentTraceKey: getNextApproverPreviewTraceKey
} = useNextApproverPreview({
  getTaskId: () => currentTask.value?.taskId,
  getAction: () => approveForm.action,
  getActionLabel: () => selectedApprovalOption.value?.label,
  getComment: () => approveForm.comment,
  getFormData: () => entityData.value,
  isEnabled: () => !initialLoading.value
    && !initialLoadError.value
    && !isViewMode.value
    && processDialogVisible.value
    && !isReservedApprovalActionCode(approveForm.action)
})
const showApprovalDecisionSection = computed(() =>
  !initialLoading.value
  && !initialLoadError.value
  && !isViewMode.value
  && isApprovalFormTab.value
  && (
    effectiveApprovalConfig.value.enabled !== false
    || hasNextApproverPresentation(
      nextApproverPreview.value,
      nextApproverPreviewLoading.value
    )
  )
)
const footerActions = computed(() => {
  const actions = footerFormActions(formActions.value).filter(action =>
    action.key !== 'submitApproval' || isApprovalFormTab.value)
  if (!historyResubmit.value) return actions
  if (!effectiveFormConfig.value) {
    return [...actions, { key: 'submitApproval', label: '重新提交', type: 'built-in', buttonType: 'primary' }]
  }
  return actions.map(action => action.key === 'submitApproval' ? { ...action, label: '重新提交' } : action)
})

/** 发起人重提复用审批表单校验和审批人预览，提交仍绑定当前待办。 */
function applyHistoryResubmit(enabled: boolean) {
  if (!enabled || historyResubmit.value || isViewMode.value) return
  const wasClean = savedApprovalFingerprint === approvalFingerprint()
  historyResubmit.value = true
  approveForm.action = 'resubmit'
  if (wasClean) savedApprovalFingerprint = approvalFingerprint()
}

function handleWorkflowOperationCompleted(key: string) {
  if (['return', 'withdraw', 'terminate', 'transfer'].includes(key)) closeForm('event', true)
  emit('success')
}
const runtimeForms = computed(() => {
  if (overrideForm.value) {
    return [approvalNormalForm.value].filter(Boolean)
  }
  const configured = Array.isArray(formConfigs.value)
    ? formConfigs.value.filter(Boolean)
    : []
  return configured.length
    ? configured
    : [approvalNormalForm.value].filter(Boolean)
})

function setNodeTabRef(tabName: string, instance: any) {
  if (instance) {
    nodeTabRefs.value[tabName] = instance
  } else {
    delete nodeTabRefs.value[tabName]
  }
}

async function loadFormActions(session = archiveSession) {
  const actions = await resolveRuntimeFormActions(runtimeForms.value, {
    entityCode: effectiveEntityCode.value,
    listKey: props.listKey,
    mode: approvalRuntimeMode.value,
    recordId: entityData.value?.id || undefined,
    ...formProcessContext.value,
    workflowReady: isWorkflowReady(props.entityDefinition),
    hasProcessInstance: Boolean(currentTask.value?.processInstanceId),
    canApprove: !isViewMode.value && Boolean(currentTask.value?.taskId),
    systemEntity: props.entityDefinition?.storageMode === 'SYSTEM',
    compositionContext:
      launchRuntimeContext.value?.compositionContext || undefined
  })
  // 按钮结果也受打开会话约束，旧记录权限不能回填到新记录。
  if (session === archiveSession && processDialogVisible.value) formActions.value = actions
}

watch(
  () => approveForm.action,
  scheduleNextApproverPreview
)
watch(entityData, scheduleNextApproverPreview, { deep: true })
watch(processDialogVisible, visible => {
  if (!visible) {
    resetNextApproverPreview()
    resetArchiveRounds()
    resetProcessDetail()
  }
})

watch(
  () => [
    approvalNormalForm.value?.id,
    entityData.value?.id,
    approvalRuntimeMode.value
  ],
  async () => {
    if (!approvalNormalForm.value || !entityData.value) return
    try {
      await dataSourceRuntime.initialize({
        form: approvalNormalForm.value,
        fields: approvalNormalForm.value.fields || [],
        nodes: approvalNormalForm.value.nodes || []
      })
    } catch (error) {
      console.warn('审批表单数据源初始化失败:', error)
      showRequestError(error, '审批表单初始化失败')
    }
  }
)

// 打开审批弹窗
interface OpenApproveOptions {
  loadForm?: () => Promise<any>
  form?: any
  context?: Record<string, any>
  requireActionCapability?: boolean
}

const openApprove = async (
  row: any,
  options: OpenApproveOptions = {}
) => {
  const actionableTaskId = resolveActionableTaskId(row, 'approve', {
    requireActionCapability: options.requireActionCapability
  })
  if (!actionableTaskId) {
    ElMessage.error('未获取到当前用户可办理的审批任务，请刷新列表后重试')
    return false
  }
  runtimeDiagnosticsRef.value?.reset()
  approvalConflictMessage.value = ''
  const session = resetArchiveRounds()
  resetProcessDetail()
  savedApprovalFingerprint = ''
  historyResubmit.value = false
  // 审批任务可能复用同一流程实例，仍需先清空上一个任务的诊断坐标。
  processRuntimeMetadata.value = {}
  resetNextApproverPreview()
  // 每次打开审批任务都恢复完整审批信息，避免沿用上一次弹窗的折叠状态。
  approvalDecisionExpanded.value = true
  overrideForm.value = null
  formActions.value = []
  initialLoadError.value = ''
  initialLoading.value = true
  processDialogVisible.value = true
  launchRuntimeContext.value = { ...(options.context || {}) }
  isViewMode.value = false
  currentTask.value = {
    taskId: actionableTaskId,
    processInstanceId: row.processInstanceId,
    name: row.currentTaskName || row.name || '任务审批',
    startUserName: row.startUserName,
    processName: row.processName,
    code: row.code,
    entityCode: row.entityCode,
    ...(row.canClaim === undefined ? {} : { canClaim: row.canClaim }),
    claimRequired: row.claimRequired,
    nodeType: row.nodeType
  }
  approveForm.action = 'approve'
  approveForm.comment = ''
  activeDialogTab.value = 'basic'
  try {
    overrideForm.value = options.loadForm ? await options.loadForm() : options.form || null
    if (session !== archiveSession) return false
    const loaded = await loadProcessFormRuntime(row.processInstanceId, {
      startUserName: currentTask.value?.startUserName,
      taskId: currentTask.value?.taskId,
      onLoad: (progressRes: any) => {
        if (currentTask.value) {
          currentTask.value.processStatus = progressRes.status
          if (progressRes.processName) {
            currentTask.value.processName = progressRes.processName
          }
          // 并行/包容网关会同时产生多个任务；列表中的 currentTaskName 只是单值投影，
          // 审批标题必须以本次实际授权的 taskId 为准，避免用户误认自己正在办理另一分支。
          const actionableTask = Array.isArray(progressRes.tasks)
            ? progressRes.tasks.find((task: any) =>
              String(task?.taskId || '') === String(currentTask.value?.taskId || ''))
            : null
          if (actionableTask?.taskName) {
            currentTask.value.name = actionableTask.taskName
          }
          if (actionableTask?.canClaim !== undefined) currentTask.value.canClaim = actionableTask.canClaim
          if (actionableTask?.claimRequired !== undefined) currentTask.value.claimRequired = actionableTask.claimRequired
          if (actionableTask?.nodeType) currentTask.value.nodeType = actionableTask.nodeType
        }
        const config = progressRes.approvalConfig
        if (config && Array.isArray(config.options) && config.options.length > 0) {
          const firstOption = config.options[0]
          if (firstOption && firstOption.value) {
            approveForm.action = firstOption.value
          }
        }
        activeDialogTab.value = firstApprovalFormTabName.value
      }
    })
    if (session !== archiveSession) return false
    if (!loaded) throw new Error('加载最新流程表单失败，请重试')
    // 审批表单必须来自目标任务，按钮指定的详情事件仍按原业务入口执行一次。
    await reloadExplicitFormDetail(row, session)
    if (session !== archiveSession) return false
    savedApprovalFingerprint = approvalFingerprint()
    initialLoading.value = false
    void loadFormActions(session).catch(error => { if (session === archiveSession) showRequestError(error, '加载按钮失败') })
    await nextTick()
    if (session === archiveSession) await refreshNextApproverPreview()
    return true
  } catch (error: any) {
    if (session === archiveSession) initialLoadError.value = error?.message || '加载审批表单失败'
    return false
  } finally {
    if (session === archiveSession) initialLoading.value = false
  }
}

interface OpenViewOptions {
  loadForm?: () => Promise<any>
  defaultTab?: string
  startUserName?: string
  form?: any
  context?: Record<string, any>
}

/** 打开时立即展示空白加载面板；实体授权及 DETAIL_LOAD 成功后才展示数据，历史和按钮独立加载。 */
const openView = async (row: any, options: OpenViewOptions = {}) => {
  const session = resetArchiveRounds()
  resetProcessDetail()
  savedApprovalFingerprint = ''
  historyResubmit.value = false
  runtimeDiagnosticsRef.value?.reset()
  approvalConflictMessage.value = ''
  resetNextApproverPreview()
  overrideForm.value = null
  formActions.value = []
  launchRuntimeContext.value = {
    ...(options.context || {}),
    sourceListKey: props.listKey || undefined,
    sourceListConfigHash: props.listConfigHash || undefined
  }
  isViewMode.value = true
  currentTask.value = {
    processInstanceId: row.processInstanceId, name: row.name || row.currentTaskName || '数据详情',
    startUserName: options.startUserName || row.startUserName, processName: row.processName, entityCode: row.entityCode
  }
  activeDialogTab.value = options.defaultTab || 'basic'
  initialLoadError.value = ''
  initialLoading.value = true
  processDialogVisible.value = true
  try {
    overrideForm.value = options.loadForm ? await options.loadForm() : options.form || null
    if (session !== archiveSession) return false
    if (overrideForm.value || !row.processInstanceId) {
      // 指定表单沿用实体查看权限和详情事件，不加载另一套流程表单再覆盖。
      const detail = await entityDataApi.getDetail(effectiveEntityCode.value, row.id, props.listKey,
        overrideForm.value?.id, listReleaseContext.value, formReleaseContext.value)
      if (session !== archiveSession) return false
      entityData.value = normalizeEntityRecordForForm(detail)
      currentTask.value.processInstanceId = entityData.value?.processInstanceId || row.processInstanceId || ''
      const form = overrideForm.value || props.defaultForm
      formConfig.value = form || null
      formConfigs.value = form ? [form] : []
    }
    if (!overrideForm.value && currentTask.value.processInstanceId) {
      // 流程参与人不一定有普通实体详情权限，必须保留流程授权入口。
      const loaded = await loadProcessFormRuntime(currentTask.value.processInstanceId, {
        onLoad: result => {
          currentTask.value.processStatus = result.status
          if (result.processName) currentTask.value.processName = result.processName
        }
      })
      if (session !== archiveSession) return false
      if (!loaded) throw new Error('加载最新流程表单失败，请重试')
    }
    if (!options.defaultTab) activeDialogTab.value = firstApprovalFormTabName.value
    initialLoading.value = false
    // 档案摘要用于发现历史页签，可在后台探测；查询失败只影响历史展示。
    void loadArchiveRounds(effectiveEntityCode.value, entityData.value?.id || row.id, session)
    void loadFormActions(session).catch(error => { if (session === archiveSession) showRequestError(error, '加载按钮失败') })
    return true
  } catch (error: any) {
    if (session === archiveSession) initialLoadError.value = error?.message || '加载数据详情失败'
    return false
  } finally {
    if (session === archiveSession) initialLoading.value = false
  }
}

/** 只有显式表单才执行该入口的详情事件，过期会话只丢弃响应，不自动重放事件。 */
async function reloadExplicitFormDetail(row: any, session = archiveSession) {
  if (!overrideForm.value?.id || !row?.id) return
  const detail = await entityDataApi.getDetail(effectiveEntityCode.value, row.id, props.listKey,
    overrideForm.value.id, listReleaseContext.value, formReleaseContext.value)
  if (session !== archiveSession) return
  entityData.value = { ...(entityData.value || {}), ...normalizeEntityRecordForForm(detail) }
}

/** 图和审批历史共享同一进度读取，切换页签不会重载表单、触发详情事件或覆盖输入。 */
async function loadCurrentProgress() {
  if (initialLoading.value || !currentTask.value?.processInstanceId) return
  await loadProcessDetail(currentTask.value.processInstanceId, { startUserName: currentTask.value.startUserName })
}
watch([activeDialogTab, initialLoading, processDialogVisible], ([tab, pending, visible]) => {
  if (visible && !pending && ['diagram', 'history'].includes(String(tab))) void loadCurrentProgress()
})

interface ApprovalFormValidationResult {
  valid: boolean
  tabName?: string
  tabLabel?: string
  message?: string
}

/** 把服务端字段错误分发到所有表单页签，并定位第一个可操作的错误。 */
async function showServerValidationErrors(error: any) {
  const session = archiveSession
  let firstTarget: ReturnType<typeof approvalValidationTargets>[number] | undefined
  for (const target of approvalValidationTargets()) {
    const applied = await target.formRef.applyServerValidationError?.(error)
    if (session !== archiveSession) return
    if (applied) firstTarget ||= target
  }
  if (!firstTarget) return
  activeDialogTab.value = firstTarget.name
  await firstTarget.formRef.scrollToValidationError()
}

/** 包含未激活的表单页签，供本地校验与服务端错误定位共用。 */
function approvalValidationTargets() {
  return [
    ...(approvalShowBasicTab.value && basicInfoRef.value
      ? [{ name: 'basic', label: '基本信息', formRef: basicInfoRef.value }]
      : []),
    ...approvalNodeTabs.value
      .map(tab => ({
        name: tab.name,
        label: tab.label,
        formRef: nodeTabRefs.value[tab.name]
      }))
      .filter(target => Boolean(target.formRef))
  ]
}

/**
 * 逐页签校验并保留失败位置。唯一预检可能在非当前页签中失败，
 * 若只返回 boolean，用户既看不到错误字段，也只能得到误导性的“必填项”提示。
 */
async function validateApprovalForms(): Promise<ApprovalFormValidationResult> {
  const session = archiveSession
  for (const target of approvalValidationTargets()) {
    const valid = await target.formRef.validate?.()
    if (session !== archiveSession) return { valid: false }
    if (valid !== false) continue
    activeDialogTab.value = target.name
    await target.formRef.scrollToValidationError()
    return {
      valid: false,
      tabName: target.name,
      tabLabel: target.label,
      message: String(
        target.formRef.getValidationError?.() || ''
      ).trim()
    }
  }
  return { valid: true }
}

function approvalValidationMessage(result: ApprovalFormValidationResult) {
  const detail = result.message || '请检查当前页签中的表单校验错误'
  return result.tabLabel ? `${result.tabLabel}：${detail}` : detail
}

async function handleFormAction(action: any) {
  const context = launchRuntimeContext.value
  const isCurrent = () => launchRuntimeContext.value === context
  try {
    await runFormAction(action, {
      loadingState: actionPendingKey,
      confirm: confirmFormAction,
      isCurrent,
      async validate() {
        if (action.type !== 'custom') return true
        const validation = await validateApprovalForms()
        if (validation.valid) return true
        ElMessage.warning(approvalValidationMessage(validation))
        return false
      },
      async execute() {
        if (action.key === 'close') { closeForm('cancel'); return }
        actionLoadingKey.value = String(action.runtimeKey || action.key || '')
        if (action.key === 'submitApproval') return submitApprove()
        if (action.type !== 'custom') return
        return executeCustomFormAction(action, runtimeForms.value, {
          isCurrent,
          executeClientAction: (...args: any[]) => buttonActionHostRef.value.execute(...args),
          entityDefinition: props.entityDefinition,
          entityFields: props.entityFields,
          parameters: context?.parameters || {},
          params: approvalRuntimeContext.value.params,
          updateFormData: (value: any) => {
            if (isCurrent() && approvalRuntimeMode.value !== 'view') entityData.value = value
          },
          entityCode: effectiveEntityCode.value,
          listKey: props.listKey,
          mode: approvalRuntimeMode.value,
          recordId: entityData.value?.id || undefined,
          task: currentTask.value,
          ...formProcessContext.value,
          runtimeContext: effectiveFormConfig.value?.runtimeContext,
          formData: entityData.value,
          compositionContext: context?.compositionContext || undefined
        })
      },
      async applyResult(result: any) {
        if (action.type !== 'custom') return
        await applyFormEventResult(result, isCurrent)
        if (isCurrent() && result?.message) ElMessage.success(result.message)
      },
      settled: () => { actionLoadingKey.value = '' }
    })
  } catch (error: any) {
    await showServerValidationErrors(error)
    showRequestError(error, '按钮操作执行失败')
  }
}

async function applyFormEventResult(result: any, isCurrent = () => true) {
  await applyFormEffects(result, {
    excel: (effect: any) => excelActionDialog.value.open(effect),
    getRecord: () => entityData.value,
    setField: (key: string, value: any) => { entityData.value[key] = value },
    getFields: () => props.entityFields,
    isCurrent,
    navigate: (effect: any) => router.push(effect.route),
    close: () => closeForm('event'),
    refresh: () => emit('success')
  })
}

function isNextApprovalScopeChanged(error: any) {
  const codes = [
    error?.errorCode,
    error?.source?.errorCode,
    error?.source?.code,
    error?.response?.data?.errorCode,
    error?.response?.data?.code,
    error?.code
  ].map(value => String(value || '').toUpperCase())
  return codes.includes('NEXT_APPROVAL_SCOPE_CHANGED')
}

function isDeferredDefaultRequired(error: any) {
  const codes = [
    error?.errorCode,
    error?.source?.errorCode,
    error?.source?.code,
    error?.response?.data?.errorCode,
    error?.response?.data?.code,
    error?.code
  ].map(value => String(value || '').toUpperCase())
  return codes.includes('NEXT_APPROVER_DEFERRED_DEFAULT_REQUIRED')
}

// 提交审批
const submitApprove = async () => {
  if (!currentTask.value?.taskId || approveSubmitLoading.value) return
  const session = archiveSession
  // 兼容历史已保存配置：保留码既不能进入预览，也不能作为普通审批结果提交。
  if (isReservedApprovalActionCode(approveForm.action)) {
    ElMessage.warning('当前审批选项占用了系统操作保留编码，请联系流程管理员修正配置')
    return
  }
  approveSubmitLoading.value = true
  try {
    const validation = await validateApprovalForms()
    if (!validation.valid) {
      ElMessage.warning(approvalValidationMessage(validation))
      return
    }
    await dataSourceRuntime.prevalidateBeforeSubmit({
      form: approvalNormalForm.value,
      fields: approvalNormalForm.value?.fields || [],
      nodes: approvalNormalForm.value?.nodes || []
    })
    await ensureNextApproverPreviewCurrent()
    const decisionValidation = approvalDecisionRef.value?.validate?.()
      || { valid: true, message: '' }
    if (!decisionValidation.valid) {
      ElMessage.warning(decisionValidation.message)
      return
    }
    const changedSelections =
      approvalDecisionRef.value?.getChangedSelections?.() || []
    const completePayload: Record<string, any> = {
      taskId: currentTask.value.taskId,
      action: approveForm.action,
      actionLabel: selectedApprovalOption.value?.label,
      comment: approveForm.comment,
      formData: entityData.value,
      entityCode: effectiveEntityCode.value,
      recordId: entityData.value?.id,
      listKey: props.listKey || undefined,
      formId: approvalActionFormContext.value.formId,


      runtimeContext: formReleaseContext.value.runtimeContext,
      formConfigHash:
        approvalActionFormContext.value.configHash
    }
    if (changedSelections.length > 0) {
      completePayload.nextApprovalScopeKey = nextApproverPreview.value.scopeKey
      completePayload.nextApproverSelections = changedSelections
    }
    const previewTraceKey = getNextApproverPreviewTraceKey()
    await completeTask(completePayload, {
      silentError: true,
      ...(previewTraceKey
        ? { headers: { [BUSINESS_TRACE_HEADER]: previewTraceKey } }
        : {})
    })
    if (session !== archiveSession) return
    ElMessage.success(historyResubmit.value ? '重新提交成功' : '审批成功')
    closeForm('saved', true)
    emit('success')
  } catch (e: any) {
    console.error('审批失败:', e)
    await showServerValidationErrors(e)
    const conflictMessage = taskApprovalConflictMessage(e)
    if (conflictMessage) {
      // 其他候选人可能已抢先提交；保留当前输入及弹窗，不能通过刷新详情覆盖未提交内容。
      approvalConflictMessage.value = conflictMessage
      ElMessage.warning(conflictMessage)
      return
    }
    if (isDeferredDefaultRequired(e)) {
      const message = e?.message
        || '延迟解析的下一审批节点必须配置可用默认审批人，请联系流程管理员'
      nextApproverPreview.value = normalizeNextApproverPreview({
        status: 'BLOCKED',
        message
      })
      ElMessage.error(message)
      return
    }
    if (isNextApprovalScopeChanged(e)) {
      ElMessage.warning('下一审批人范围已变化，请确认刷新后的人员后再次提交')
      await refreshNextApproverPreview()
      return
    }
    ElMessage.error(e?.message || '审批失败')
  } finally {
    approveSubmitLoading.value = false
  }
}

defineExpose({
  openApprove,
  openView
})
</script>

<style scoped lang="scss">
:global(.el-dialog.entity-approval-dialog) {
  --approval-dialog-margin: clamp(12px, 2.2vh, 24px);
  box-sizing: border-box;
  margin-top: var(--approval-dialog-margin) !important;
  margin-bottom: var(--approval-dialog-margin) !important;
  height: calc(100vh - var(--approval-dialog-margin) * 2);
  height: calc(100dvh - var(--approval-dialog-margin) * 2);
  max-height: calc(100vh - var(--approval-dialog-margin) * 2);
  max-height: calc(100dvh - var(--approval-dialog-margin) * 2);
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

:global(.entity-approval-dialog .el-dialog__header) {
  flex: 0 0 auto;
}

:global(.entity-approval-dialog .el-dialog__body) {
  flex: 1 1 auto;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  box-sizing: border-box;
}

:global(.entity-approval-dialog .el-dialog__footer) {
  position: relative;
  z-index: 2;
  flex: 0 0 auto;
  padding-bottom: calc(16px + env(safe-area-inset-bottom));
  border-top: 1px solid #e4e7ed;
  background: #ffffff;
}

.approval-dialog-body {
  flex: 1 1 auto;
  display: flex;
  flex-direction: column;
  min-height: 0;
  overflow: hidden;
}

.approval-conflict-message {
  flex: 0 0 auto;
  margin-bottom: 12px;
}

.approval-dialog-title {
  display: inline-block;
  max-width: min(720px, 72vw);
  overflow: hidden;
  color: var(--el-text-color-primary);
  font-size: var(--el-dialog-title-font-size);
  line-height: var(--el-dialog-font-line-height);
  text-overflow: ellipsis;
  vertical-align: top;
  white-space: nowrap;
}

.approval-tabs {
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow: hidden;
  min-height: 0;
}
.approval-tabs :deep(.el-tabs__content) {
  flex: 1;
  overflow-y: auto;
  min-height: 0;
}
.approval-tabs :deep(.el-tab-pane) {
  height: 100%;
}

.approval-dialog-footer {
  min-height: 32px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.approval-form-actions {
  margin-left: auto;
}

@media (max-width: 900px) {
  :global(.el-dialog.entity-approval-dialog:not(.entity-form-dialog--seamless)) {
    --approval-dialog-margin: 12px;
    width: calc(100vw - 24px) !important;
  }
}

// Embed seamless 模式铺满 iframe，且不改变审批确认等二级弹窗的遮罩行为。
:global(.el-dialog.entity-approval-dialog.entity-form-dialog--seamless) {
  --approval-dialog-margin: 0px;
  width: 100% !important;
  max-width: none;
  height: 100vh;
  height: 100dvh;
  max-height: none;
  margin: 0 !important;
  border-radius: 0;
  box-shadow: none;
}

</style>
