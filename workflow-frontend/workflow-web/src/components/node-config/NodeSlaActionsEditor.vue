<script setup>
import { computed, ref, shallowRef, toRaw } from 'vue'
import { ElMessage } from 'element-plus'
import ConfigSchemaEditor from '@/components/ConfigSchemaEditor.vue'
import ExtensionCatalogOptionPicker from '@/components/ExtensionCatalogOptionPicker.vue'
import FlowActionHandlerPicker from '@/components/FlowActionHandlerPicker.vue'
import UserSelector from '@/components/UserSelector.vue'
import { extensionCatalogApi } from '@/api/system/extension'
import {
  generatorSchemaFields as jsonSchemaFields,
  generatorConfigDefaults as applyParamDefaults
} from '@/shared/entity-code-rule'

const actions = defineModel({ type: Array, required: true })
const props = defineProps({
  responseEnabled: Boolean,
  processConfigId: { type: String, required: true }
})
const customActionType = 'CUSTOM_ACTION'
const actionLabels = {
  NOTIFY: '发送提醒',
  ADD_CC: '增加知会',
  TRANSFER: '自动转办',
  ADD_SIGN: '自动加签',
  [customActionType]: '自定义动作'
}
const metricLabels = { RESPONSE: '首次响应', COMPLETION: '办结' }
const resolverUsages = {
  NOTIFY: 'SLA_RECIPIENT',
  ADD_CC: 'SLA_RECIPIENT',
  TRANSFER: 'SLA_TRANSFER',
  ADD_SIGN: 'SLA_ADD_SIGN'
}
const channelLabels = { IN_APP: '站内通知' }
const visible = ref(false)
const index = ref(-1)
const form = ref({})
const resolverOption = shallowRef(null)
const resolverState = ref('')
const resolverParamEditor = ref(null)
const handlerOption = shallowRef(null)
const handlerState = ref('')
const actionParamEditor = ref(null)
const timedNotice = computed(() => ['NOTIFY', 'ADD_CC'].includes(form.value.actionType))
const customAction = computed(() => form.value.actionType === customActionType)
const resolverUsage = computed(() => resolverUsages[form.value.actionType])
const showsResolver = computed(() => timedNotice.value || (resolverUsage.value && form.value.personSource === 'RESOLVER'))
const resolverSchema = computed(() => resolverOption.value?.extraParamSchema || resolverOption.value?.configSchema || {})
const resolverFields = computed(() => schemaFields(resolverSchema.value))
const dynamicFields = [{ key: 'params', label: '接口参数', type: 'json', jsonShape: 'object', placeholder: '{"team":"support"}' }]
const actionSchema = computed(() => handlerOption.value?.extraParamSchema || {})
const actionFields = computed(() => schemaFields(actionSchema.value))
const dynamicActionFields = [{ key: 'params', label: '动作参数', type: 'json', jsonShape: 'object', placeholder: '{"targetStatus":"ESCALATED"}' }]

function schemaFields(schema) {
  return jsonSchemaFields(schema).map(field => field.type === 'json'
    ? { ...field, jsonShape: schema.properties[field.key].type } : field)
}

function readConfig(json) {
  return json ? JSON.parse(json) : {}
}

async function openEditor(rowIndex = -1) {
  const rule = actions.value[rowIndex] || {}
  const target = readConfig(rule.targetConfigJson)
  const recipient = readConfig(rule.recipientConfigJson)
  const actionType = rule.actionType || 'NOTIFY'
  const resolver = ['TRANSFER', 'ADD_SIGN'].includes(actionType) ? target.personResolver : recipient.personResolver
  index.value = rowIndex
  resolverOption.value = null
  resolverState.value = ''
  handlerOption.value = null
  handlerState.value = ''
  form.value = {
    stepName: rule.stepName || '',
    templateCode: rule.templateCode || '',
    metricType: rule.metricType || 'COMPLETION',
    actionType,
    triggerType: rule.triggerType || 'AT_DUE',
    offsetMinutes: rule.offsetMinutes ?? 0,
    repeatIntervalMinutes: rule.repeatIntervalMinutes ?? undefined,
    maxExecutions: rule.maxExecutions ?? 1,
    includeAssignee: String(recipient.includeAssignee ?? (actionType === 'NOTIFY')) === 'true',
    includeFollowers: String(recipient.includeFollowers) === 'true',
    // 旧版可把指定接收人写在任一列；统一回显，避免编辑旧规则时丢失这些人员。
    userIds: [...new Set([...(recipient.userIds || []), ...(target.userIds || [])])],
    channels: recipient.channels?.length ? [...recipient.channels] : ['IN_APP'],
    resolverCode: resolver?.resolverCode || '',
    extraParams: { ...resolver?.extraParams },
    personSource: target.personResolver ? 'RESOLVER' : 'FIXED',
    targetUserId: target.userId || target.userIds?.[0] || '',
    targetUserIds: [...(target.userIds || [])],
    signType: target.type?.toUpperCase() || 'PARALLEL',
    handlerId: '',
    handlerCode: target.handlerCode || target.handlerName || '',
    actionParams: { ...target.extraParams }
  }
  visible.value = true
  if (customAction.value && form.value.handlerCode) {
    await loadActionHandler(form.value)
    return
  }
  if (showsResolver.value && form.value.resolverCode) await loadSavedResolver(form.value, resolverUsage.value)
}

/** 按稳定编码回显当前环境的目录项，已有新选择时丢弃旧请求。 */
async function loadActionHandler(draft) {
  const { handlerCode } = draft
  handlerState.value = 'loading'
  try {
    const result = await extensionCatalogApi.flowActionOptions({
      processConfigId: props.processConfigId,
      taskSla: true,
      handlerCode,
      pageSize: 1
    })
    if (form.value !== draft || draft.handlerCode !== handlerCode || draft.handlerId) return
    handlerOption.value = result?.records?.[0] || null
    draft.handlerId = handlerOption.value?.id || ''
    handlerState.value = handlerOption.value ? '' : 'unavailable'
  } catch {
    if (form.value === draft && draft.handlerCode === handlerCode && !draft.handlerId) handlerState.value = 'unavailable'
  }
}

function selectActionHandler(option) {
  const code = option?.sourceName || ''
  handlerOption.value = toRaw(option)
  handlerState.value = ''
  if (code !== form.value.handlerCode) {
    form.value.actionParams = applyParamDefaults(actionSchema.value)
  }
  form.value.handlerCode = code
}

function fetchResolvers(query) {
  return extensionCatalogApi.personResolverOptions({ ...query, usage: resolverUsage.value })
}

/** 编辑已保存规则时按编码回显接口定义，切换动作或选择新接口后丢弃旧请求。 */
async function loadSavedResolver(draft, usage) {
  const { resolverCode } = draft
  resolverState.value = 'loading'
  try {
    const result = await fetchResolvers({ resolverCode, pageSize: 1 })
    if (form.value !== draft || resolverUsage.value !== usage || draft.resolverCode !== resolverCode
        || resolverState.value !== 'loading') return
    resolverOption.value = result?.records?.[0] || null
    resolverState.value = resolverOption.value ? '' : 'unavailable'
  } catch {
    if (form.value === draft && resolverUsage.value === usage && draft.resolverCode === resolverCode
        && resolverState.value === 'loading') resolverState.value = 'unavailable'
  }
}

function selectResolver(option) {
  const code = option?.key || ''
  resolverOption.value = toRaw(option)
  resolverState.value = ''
  if (code !== form.value.resolverCode) {
    form.value.extraParams = applyParamDefaults(resolverSchema.value)
  }
  form.value.resolverCode = code
}

/** 提醒与知会共用同一用途；切换到其他用途须重新绑定目录接口。 */
function changeAction(actionType) {
  if (resolverUsage.value !== resolverUsages[actionType]) {
    selectResolver(null)
    form.value.personSource = 'FIXED'
  }
  form.value.actionType = actionType
}

function editError() {
  const value = form.value
  if (value.metricType === 'RESPONSE' && !props.responseEnabled) return '所选 SLA 策略没有首次响应时限，请选择办结'
  if (value.triggerType !== 'AT_DUE' && value.offsetMinutes == null) return '请填写距离到期的分钟数'
  if (value.maxExecutions > 1 && !value.repeatIntervalMinutes) return '请填写重复执行间隔'
  if (customAction.value) {
    if (handlerState.value === 'loading') return '正在读取动作处理器，请稍后'
    if (handlerState.value === 'unavailable') return '当前处理器不可用，请重新选择动作处理器'
    if (!value.handlerId || !value.handlerCode) return '请选择动作处理器'
    if (actionParamEditor.value?.validationError) return actionParamEditor.value.validationError
    const params = applyParamDefaults(actionSchema.value, value.actionParams)
    if (actionFields.value.some(field => field.required
        && (params[field.key] == null || (typeof params[field.key] === 'string' && !params[field.key].trim())))) {
      return '请填写动作参数中的必填项'
    }
  }
  if (timedNotice.value) {
    if (!value.includeAssignee && !value.includeFollowers
        && !value.userIds.length && !value.resolverCode) return '请至少选择一种接收人来源'
  }
  if (showsResolver.value && value.resolverCode) {
    if (resolverState.value === 'loading') return '正在读取人员接口，请稍后'
    if (!resolverOption.value) return '当前人员接口不可用，请重新选择'
    if (resolverParamEditor.value?.validationError) return resolverParamEditor.value.validationError
    const params = applyParamDefaults(resolverSchema.value, value.extraParams)
    if (resolverFields.value.some(field => field.required
        && (params[field.key] == null || (typeof params[field.key] === 'string' && !params[field.key].trim())))) {
      return '请填写人员接口的必填参数'
    }
  }
  if (resolverUsage.value && !timedNotice.value) {
    if (value.personSource === 'RESOLVER') return value.resolverCode ? '' : '请选择自定义人员接口'
    if (value.actionType === 'TRANSFER' && !value.targetUserId) return '请选择一个转办人员'
    if (value.actionType === 'ADD_SIGN' && !value.targetUserIds.length) return '请至少选择一个加签人员'
  }
  return ''
}

function timingText(rule) {
  const metric = metricLabels[rule.metricType]
  if (rule.triggerType === 'AT_DUE') return `${metric}到期时`
  if (rule.triggerType === 'BEFORE_DUE') return `${metric}到期前 ${rule.offsetMinutes} 分钟`
  return `${metric}超时 ${rule.offsetMinutes} 分钟后`
}

function summary(rule) {
  const repetitions = rule.maxExecutions > 1
    ? `，共执行 ${rule.maxExecutions} 次` : ''
  let details = actionLabels[rule.actionType]
  if (rule.actionType === customActionType) {
    const target = readConfig(rule.targetConfigJson)
    if (target.handlerCode) details += ` · ${target.handlerCode}`
  }
  if (['NOTIFY', 'ADD_CC'].includes(rule.actionType)) {
    const recipient = readConfig(rule.recipientConfigJson)
    const target = readConfig(rule.targetConfigJson)
    const sources = []
    if (String(recipient.includeAssignee ?? (rule.actionType === 'NOTIFY')) === 'true') sources.push('当前办理人')
    if (String(recipient.includeFollowers) === 'true') sources.push('流程已知会人员')
    const count = new Set([...(recipient.userIds || []), ...(target.userIds || [])]).size
    if (count) sources.push(`指定人员 ${count} 位`)
    if (recipient.personResolver?.resolverCode) sources.push('自定义人员')
    if (sources.length) details += ` · ${sources.join('、')}`
  }
  if (['TRANSFER', 'ADD_SIGN'].includes(rule.actionType)
      && readConfig(rule.targetConfigJson).personResolver?.resolverCode) details += ' · 自定义人员'
  return `${timingText(rule)} · ${details}${repetitions}`
}

function saveEditor() {
  const error = editError()
  if (error) {
    ElMessage.warning(error)
    return
  }
  const value = form.value
  const recipient = {}
  const target = {}
  if (timedNotice.value) {
    Object.assign(recipient, {
      channels: value.channels.length ? value.channels : ['IN_APP'],
      includeAssignee: value.includeAssignee,
      includeFollowers: value.includeFollowers,
      userIds: value.userIds
    })
  }
  if (showsResolver.value && value.resolverCode) {
    const config = timedNotice.value ? recipient : target
    config.personResolver = {
      resolverCode: value.resolverCode,
      extraParams: applyParamDefaults(resolverSchema.value, value.extraParams)
    }
  }
  if (value.actionType === 'TRANSFER' && !target.personResolver) target.userId = value.targetUserId
  if (value.actionType === 'ADD_SIGN') {
    if (!target.personResolver) target.userIds = value.targetUserIds
    target.type = value.signType
  }
  if (customAction.value) {
    target.handlerCode = value.handlerCode
    target.extraParams = applyParamDefaults(actionSchema.value, value.actionParams)
  }
  const rule = {
    stepName: value.stepName.trim() || actionLabels[value.actionType],
    templateCode: value.templateCode,
    metricType: value.metricType,
    actionType: value.actionType,
    triggerType: value.triggerType,
    offsetMinutes: value.triggerType === 'AT_DUE' ? 0 : value.offsetMinutes,
    maxExecutions: value.maxExecutions || 1,
    repeatIntervalMinutes: value.maxExecutions > 1 ? value.repeatIntervalMinutes : null,
    recipientConfigJson: JSON.stringify(recipient),
    targetConfigJson: JSON.stringify(target)
  }
  actions.value = index.value < 0 ? [...actions.value, rule]
    : actions.value.map((item, i) => i === index.value ? rule : item)
  visible.value = false
}
</script>

<template>
  <div class="sla-actions">
    <div class="sla-actions-heading">
      <strong>提醒与升级</strong>
      <el-button type="primary" link @click="openEditor()">添加规则</el-button>
    </div>
    <p v-if="!actions.length" class="sla-action-summary">到期时记录超时。添加规则可发送提醒、知会、转办、加签或执行自定义动作。</p>
    <ul v-else class="sla-action-list">
      <li v-for="(rule, rowIndex) in actions" :key="rowIndex">
        <div>
          <div>{{ rule.stepName }}</div>
          <div class="sla-action-summary">{{ summary(rule) }}</div>
        </div>
        <div class="sla-action-controls">
          <el-button link type="primary" @click="openEditor(rowIndex)">编辑</el-button>
          <el-button link type="danger" @click="actions = actions.filter((item, i) => i !== rowIndex)">删除</el-button>
        </div>
      </li>
    </ul>
  </div>

  <el-dialog
    v-model="visible"
    :title="index < 0 ? '添加 SLA 规则' : '编辑 SLA 规则'"
    width="min(620px, 94vw)"
    append-to-body
    destroy-on-close
  >
    <el-form :model="form" label-width="120px">
      <el-form-item label="规则名称">
        <el-input v-model="form.stepName" placeholder="可留空，默认使用动作名称" />
      </el-form-item>
      <el-form-item label="SLA 指标">
        <el-radio-group v-model="form.metricType">
          <el-radio value="RESPONSE" :disabled="!responseEnabled">首次响应</el-radio>
          <el-radio value="COMPLETION">办结</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item label="触发时机">
        <el-select v-model="form.triggerType">
          <el-option label="到期前" value="BEFORE_DUE" />
          <el-option label="到期时" value="AT_DUE" />
          <el-option label="超时后" value="AFTER_DUE" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="form.triggerType !== 'AT_DUE'" label="相隔分钟" required>
        <el-input-number v-model="form.offsetMinutes" :min="0" />
      </el-form-item>
      <el-form-item label="执行次数">
        <el-input-number v-model="form.maxExecutions" :min="1" :max="20" />
      </el-form-item>
      <el-form-item v-if="form.maxExecutions > 1" label="间隔分钟" required>
        <el-input-number v-model="form.repeatIntervalMinutes" :min="1" />
      </el-form-item>
      <el-form-item label="执行动作">
        <el-select :model-value="form.actionType" @change="changeAction">
          <el-option v-for="(label, value) in actionLabels" :key="value" :label="label" :value="value" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="customAction" label="动作处理器" required>
        <FlowActionHandlerPicker
          v-model="form.handlerId"
          :process-config-id="processConfigId"
          :current-option="handlerOption || (form.handlerCode ? { key: form.handlerCode } : null)"
          task-sla
          @selected="selectActionHandler"
        />
        <small v-if="handlerState === 'unavailable'" class="sla-action-summary">当前处理器不可用，请重新选择。</small>
      </el-form-item>
      <template v-if="timedNotice">
        <el-form-item label="接收人">
          <div class="sla-recipient-options">
            <el-checkbox v-model="form.includeAssignee">当前办理人</el-checkbox>
            <el-checkbox v-model="form.includeFollowers">流程已知会人员</el-checkbox>
          </div>
        </el-form-item>
        <el-form-item label="指定人员">
          <UserSelector v-model="form.userIds" multiple placeholder="选择接收人" />
        </el-form-item>
      </template>
      <el-form-item v-if="resolverUsage && !timedNotice" label="人员来源">
        <el-radio-group v-model="form.personSource">
          <el-radio value="FIXED">指定人员</el-radio>
          <el-radio value="RESOLVER">自定义人员接口</el-radio>
        </el-radio-group>
      </el-form-item>
      <el-form-item v-if="showsResolver" label="自定义人员接口" :required="!timedNotice">
        <ExtensionCatalogOptionPicker
          :key="resolverUsage"
          :model-value="form.resolverCode"
          :current-option="resolverOption"
          capability-label="人员接口"
          title="选择自定义人员接口"
          placeholder="请选择人员接口"
          value-field="key"
          no-options-text="暂无支持当前动作且已启用的人员接口"
          :fetch-page="fetchResolvers"
          @selected="selectResolver"
        />
        <small v-if="resolverState === 'unavailable'" class="sla-action-summary">当前人员接口不可用，请重新选择。</small>
        <small v-if="form.actionType === 'TRANSFER'" class="sla-action-summary">接口须返回一名可用用户。</small>
        <small v-if="form.actionType === 'ADD_SIGN'" class="sla-action-summary">接口可返回多名可用用户。</small>
      </el-form-item>
      <el-form-item v-if="timedNotice" label="通知渠道">
        <el-select v-model="form.channels" multiple filterable allow-create default-first-option
          placeholder="选择站内通知，或输入已注册的渠道编码">
          <el-option v-for="(label, value) in channelLabels" :key="value" :label="label" :value="value" />
        </el-select>
      </el-form-item>
      <el-form-item v-if="form.actionType === 'TRANSFER' && form.personSource === 'FIXED'" label="转办给" required>
        <UserSelector v-model="form.targetUserId" placeholder="选择转办人员" />
      </el-form-item>
      <template v-if="form.actionType === 'ADD_SIGN'">
        <el-form-item v-if="form.personSource === 'FIXED'" label="加签人员" required>
          <UserSelector v-model="form.targetUserIds" multiple placeholder="选择加签人员" />
        </el-form-item>
        <el-form-item label="加签方式">
          <el-select v-model="form.signType">
            <el-option label="前加签" value="BEFORE" />
            <el-option label="后加签" value="AFTER" />
            <el-option label="并行加签" value="PARALLEL" />
          </el-select>
        </el-form-item>
      </template>
    </el-form>
    <template v-if="customAction && handlerOption">
      <div v-if="actionFields.length">
        <div class="sla-action-param-title">动作参数</div>
        <ConfigSchemaEditor
          :key="form.handlerId"
          ref="actionParamEditor"
          v-model="form.actionParams"
          :schema="actionFields"
          :grouped="false"
          show-field-help
        />
      </div>
      <ConfigSchemaEditor
        v-else-if="handlerOption.dynamicExtraParams"
        :key="form.handlerId"
        ref="actionParamEditor"
        :model-value="{ params: form.actionParams }"
        :schema="dynamicActionFields"
        :grouped="false"
        @update:model-value="form.actionParams = $event.params || {}"
      />
    </template>
    <template v-if="showsResolver && resolverOption">
      <ConfigSchemaEditor
        v-if="resolverFields.length"
        :key="form.resolverCode"
        ref="resolverParamEditor"
        v-model="form.extraParams"
        :schema="resolverFields"
        :grouped="false"
        show-field-help
      />
      <ConfigSchemaEditor
        v-else-if="resolverOption?.dynamicExtraParams"
        :key="form.resolverCode"
        ref="resolverParamEditor"
        :model-value="{ params: form.extraParams }"
        :schema="dynamicFields"
        :grouped="false"
        @update:model-value="form.extraParams = $event.params || {}"
      />
    </template>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="saveEditor">确定</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.sla-actions { border-top: 1px solid var(--el-border-color-light); margin-top: 16px; padding-top: 12px; }
.sla-actions-heading, .sla-action-list li { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.sla-action-list { list-style: none; margin: 8px 0 0; padding: 0; }
.sla-action-list li { border-bottom: 1px solid var(--el-border-color-lighter); padding: 8px 0; }
.sla-action-summary { color: var(--el-text-color-secondary); font-size: 12px; margin: 4px 0 0; }
.sla-action-controls { display: flex; flex-shrink: 0; }
.sla-recipient-options { display: flex; flex-wrap: wrap; }
.sla-action-param-title { margin: 0 0 12px; font-weight: 600; }
</style>
