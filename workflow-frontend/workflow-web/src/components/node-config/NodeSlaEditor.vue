<script setup>
import { computed, ref, watch } from 'vue'
import SettingsSection from '../SettingsSection.vue'
import ConfigHelpLabel from '../ConfigHelpLabel.vue'
import NodeSlaActionsEditor from './NodeSlaActionsEditor.vue'
import { withoutSlaManager } from './slaActions'
import { taskSlaPolicyApi } from '@/api/sla'
import { getProcessConditionFieldCode } from '@/shared/process-config'
// 受控编辑当前节点的 SLA 草稿；切换节点和应用到命令栈仍由父级会话负责。
const slaForm = defineModel({ type: Object, required: true })
const props = defineProps({
  processConfigId: { type: String, required: true },
  slaPolicyOptions: { type: Array, default: () => [] },
  workCalendarOptions: { type: Array, default: () => [] },
  entityFields: { type: Array, default: () => [] }
})
const selectedPolicy = computed(() => props.slaPolicyOptions.find(
  item => item.policyCode === slaForm.value.policyCode))
const legacyPolicyId = computed(() => slaForm.value.enabled && slaForm.value.escalationSteps === null
  ? selectedPolicy.value?.id : undefined)
const legacyState = ref('')

// 旧节点首次打开时复制策略动作，切换节点或策略后丢弃上一条请求的响应。
watch(legacyPolicyId, async (id, previous, onCleanup) => {
  if (!id) return
  let cancelled = false
  onCleanup(() => { cancelled = true })
  legacyState.value = 'loading'
  try {
    const detail = await taskSlaPolicyApi.get(id)
    if (cancelled || slaForm.value.escalationSteps !== null) return
    const actions = detail.snapshot?.escalationSteps || []
    slaForm.value.escalationSteps = withoutSlaManager(actions)
    legacyState.value = slaForm.value.escalationSteps.length ? 'copied' : ''
  } catch {
    if (!cancelled) legacyState.value = 'failed'
  }
}, { immediate: true })
</script>
<template>
  <SettingsSection
    title="任务 SLA"
    description="选择计时策略，配置本节点何时提醒或升级"
    :default-expanded="slaForm.enabled"
  >
    <template #summary>
      <el-tag :type="slaForm.enabled ? 'success' : 'info'" size="small">
        {{ slaForm.enabled ? selectedPolicy?.policyName || '已启用' : '未启用' }}
      </el-tag>
    </template>
    <el-form-item label="启用 SLA">
      <el-switch v-model="slaForm.enabled" />
    </el-form-item>
    <template v-if="slaForm.enabled">
      <el-form-item label="SLA 策略" for="" required>
        <template #label>
          <ConfigHelpLabel label="SLA 策略" content="发布时冻结策略与日历快照；转办不会重新计算截止时间。" />
        </template>
        <el-select
          v-model="slaForm.policyCode"
          aria-label="SLA 策略"
          filterable
          placeholder="选择已发布策略"
          style="width: 100%"
        >
          <el-option
            v-for="policy in slaPolicyOptions"
            :key="policy.policyCode"
            :label="`${policy.policyName}（v${policy.version}）`"
            :value="policy.policyCode"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="日历来源">
        <template #label>
          <ConfigHelpLabel
            label="日历来源"
            help-key="process.slaCalendarSource"
          />
        </template>
        <el-select v-model="slaForm.calendarSource" style="width: 100%">
          <el-option label="节点指定" value="NODE" />
          <el-option label="流程指定" value="PROCESS" />
          <el-option label="业务归属部门" value="BUSINESS_DEPT" />
          <el-option label="发起人部门" value="STARTER_DEPT" />
          <el-option label="系统默认" value="SYSTEM_DEFAULT" />
        </el-select>
      </el-form-item>
      <el-form-item
        v-if="slaForm.calendarSource === 'NODE'"
        label="节点日历"
        required
      >
        <el-select v-model="slaForm.calendarCode" filterable style="width: 100%">
          <el-option
            v-for="calendar in workCalendarOptions"
            :key="calendar.calendarCode"
            :label="`${calendar.calendarName}（${calendar.timezoneId}）`"
            :value="calendar.calendarCode"
          />
        </el-select>
      </el-form-item>
      <el-form-item
        v-if="slaForm.calendarSource === 'PROCESS'"
        label="流程日历"
        required
      >
        <el-select v-model="slaForm.processCalendarCode" filterable style="width: 100%">
          <el-option
            v-for="calendar in workCalendarOptions"
            :key="calendar.calendarCode"
            :label="`${calendar.calendarName}（${calendar.timezoneId}）`"
            :value="calendar.calendarCode"
          />
        </el-select>
      </el-form-item>
      <el-form-item
        v-if="slaForm.calendarSource === 'BUSINESS_DEPT'"
        label="部门字段"
        required
      >
        <el-select
          v-model="slaForm.businessFieldCode"
          filterable
          placeholder="选择业务数据中的部门字段"
          style="width: 100%"
        >
          <el-option
            v-for="field in entityFields"
            :key="getProcessConditionFieldCode(field)"
            :label="field.fieldName || field.fieldLabel || field.fieldCode"
            :value="getProcessConditionFieldCode(field)"
          />
        </el-select>
      </el-form-item>
      <el-alert
        v-if="legacyState === 'copied'"
        title="已复制旧策略的动作。应用到画布后，由本节点维护这些规则。"
        type="info"
        :closable="false"
      />
      <el-alert
        v-if="legacyState === 'failed' && slaForm.escalationSteps === null"
        title="暂时无法读取旧策略动作。重新打开节点可重试，发布时系统也会转换这些动作。"
        type="warning"
        :closable="false"
      />
      <NodeSlaActionsEditor
        v-if="selectedPolicy && Array.isArray(slaForm.escalationSteps)"
        v-model="slaForm.escalationSteps"
        :process-config-id="processConfigId"
        :response-enabled="Boolean(selectedPolicy.responseTargetMinutes)"
      />
    </template>
  </SettingsSection>
</template>
