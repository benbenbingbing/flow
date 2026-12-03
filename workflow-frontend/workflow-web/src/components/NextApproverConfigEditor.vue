<template>
  <SettingsSection
    title="审批人预览与改选"
    description="流程即将进入本节点时，前序审批人可查看本节点的默认审批人。开启「允许改选」后，可在指定范围内改选。"
  >
    <template #summary>
      <el-tag :type="localConfig.visible ? 'success' : 'info'" size="small">
        {{ localConfig.visible ? (localConfig.editable ? '展示并可改选' : '仅展示') : '不展示' }}
      </el-tag>
    </template>

    <el-form-item label="前序审批时展示" label-width="120px" for="">
      <template #label>
        <ConfigHelpLabel label="前序审批时展示" content="当审批条件命中本节点时，前序审批页面以本节点名称为标签，显示系统解析的默认审批人。" />
      </template>
      <el-switch
        v-model="localConfig.visible"
        aria-label="前序审批时展示"
        @change="onVisibleChange"
      />
    </el-form-item>

    <template v-if="localConfig.visible">
      <el-form-item v-if="allowEditing" label="允许改选" for="">
        <template #label>
          <ConfigHelpLabel label="允许改选" content="前序审批人提交的人选用于本次流转到本节点时的任务分配。" />
        </template>
        <el-switch v-model="localConfig.editable" aria-label="允许改选" />
      </el-form-item>

      <el-form-item v-if="showCandidateSource" label="改选候选人来源" label-width="120px" for="" required>
        <template #label>
          <ConfigHelpLabel label="改选候选人来源" :content="sourceTypeHelp" />
        </template>
        <el-radio-group
          :model-value="localConfig.source.type"
          aria-label="改选候选人来源"
          @update:model-value="changeSourceType"
        >
          <el-radio-button value="NODE_ASSIGNMENT">使用本节点审批人</el-radio-button>
          <el-radio-button value="SCOPE">人员范围</el-radio-button>
          <el-radio-button value="RESOLVER">人员接口</el-radio-button>
        </el-radio-group>
      </el-form-item>

      <template v-if="showCandidateSource && localConfig.source.type === 'SCOPE'">
        <PersonScopeRuleEditor
          v-model="localConfig.source.rules"
          :organization-business-levels="organizationBusinessLevels"
        />
      </template>

      <template v-else-if="showCandidateSource && localConfig.source.type === 'RESOLVER'">
        <el-form-item label="人员接口" for="" required>
          <template #label>
            <ConfigHelpLabel
              label="人员接口"
              help-key="process.personResolver"
              :content="personResolverHelp"
            />
          </template>
          <ExtensionCapabilityPicker
            v-model="localConfig.source.resolverCode"
            capability-type="PERSON_RESOLVER"
            placeholder="输入名称或编码搜索下一审批人人员接口"
            :context-params="resolverContext"
            :current-option="resolverCurrentOption"
          />
        </el-form-item>

        <el-form-item v-if="localConfig.source.resolverCode === 'entityUserReferenceField'" label="关系路径">
          <EntityUserRelationPathSelector
            v-model="localConfig.source.extraParams"
            :process-id="processId"
            :entity-code="entityCode"
            @state="state => userPathState = state"
          />
        </el-form-item>
        <el-form-item v-else label="extraParams" for="">
          <template #label>
            <ConfigHelpLabel label="extraParams" content="仅填写该人员接口声明的扩展参数" />
          </template>
          <el-input
            v-model="extraParamsText"
            aria-label="extraParams"
            type="textarea"
            :rows="4"
            placeholder='JSON 对象，例如 {"level": 2}'
            @input="parseExtraParams"
          />
          <div v-if="extraParamsError" class="next-approver-config__error">
            {{ extraParamsError }}
          </div>
        </el-form-item>
      </template>
    </template>
  </SettingsSection>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import EntityUserRelationPathSelector from '@/components/EntityUserRelationPathSelector.vue'
import ConfigHelpLabel from '@/components/ConfigHelpLabel.vue'
import ExtensionCapabilityPicker from '@/components/ExtensionCapabilityPicker.vue'
import PersonScopeRuleEditor from '@/components/PersonScopeRuleEditor.vue'
import SettingsSection from '@/components/SettingsSection.vue'
import { getConfigFieldHelp } from '@/shared/config-field-help'
import {
  createNextApproverSelectionConfig,
  validateNextApproverSelectionConfig
} from '@flow/workflow-core/next-approver'

const props = defineProps({
  processId: { type: String, default: '' },
  entityCode: { type: String, default: '' },
  allowEditing: { type: Boolean, default: true },
  organizationBusinessLevels: { type: Array, default: () => [] },
  modelValue: {
    type: Object,
    default: () => ({})
  }
})

const emit = defineEmits(['update:modelValue'])
const localConfig = ref(createNextApproverSelectionConfig(props.modelValue))
// 关闭改选只隐藏候选配置，留在当前面板内重新开启时可继续编辑。
const showCandidateSource = computed(() =>
  props.allowEditing && localConfig.value.visible && localConfig.value.editable
)
const extraParamsText = ref(JSON.stringify(
  localConfig.value.source.type === 'RESOLVER'
    ? localConfig.value.source.extraParams || {}
    : {},
  null,
  2
))
const extraParamsError = ref('')
const userPathState = ref({ valid: false, loading: false })
const resolverContext = { usage: 'CANDIDATE' }
let syncingFromProps = false

// 来源切换后同步展示对应规则，避免隐藏正文后仍显示上一种来源的说明。
const sourceTypeHelp = computed(() => ({
  NODE_ASSIGNMENT: '直接引用本节点已配置的审批人规则；规则修改后同步生效，不复制人员名单',
  SCOPE: '候选人员只会从配置范围的并集中加载；如需全员，必须显式添加“全部启用用户”规则。',
  RESOLVER: '候选人员由平台受控人员解析器返回，不支持填写任意 URL。'
}[localConfig.value.source.type] || '选择本节点审批人规则、人员范围或受控人员接口作为候选人员来源。'))
const personResolverHelp = `候选人员由平台受控人员解析器返回，不支持填写任意 URL。${getConfigFieldHelp('process.personResolver')}`

const resolverCurrentOption = computed(() => {
  const code = localConfig.value.source?.resolverCode
  return code ? { key: code, displayName: code } : null
})

function stable(value) {
  return JSON.stringify(value)
}

function resetFromProps(value) {
  const normalized = createNextApproverSelectionConfig(value)
  if (stable(normalized) === stable(localConfig.value)) return
  syncingFromProps = true
  localConfig.value = normalized
  extraParamsText.value = JSON.stringify(
    normalized.source.type === 'RESOLVER'
      ? normalized.source.extraParams || {}
      : {},
    null,
    2
  )
  extraParamsError.value = ''
  syncingFromProps = false
}

watch(
  () => props.modelValue,
  resetFromProps,
  { deep: true }
)

watch(
  localConfig,
  value => {
    if (syncingFromProps) return
    const normalized = createNextApproverSelectionConfig(value)
    if (stable(normalized) !== stable(createNextApproverSelectionConfig(props.modelValue))) {
      emit('update:modelValue', normalized)
    }
  },
  { deep: true }
)

function onVisibleChange(visible) {
  if (!visible) localConfig.value.editable = false
}

function changeSourceType(type) {
  if (type === localConfig.value.source.type) return
  if (type === 'NODE_ASSIGNMENT') {
    localConfig.value.source = { type: 'NODE_ASSIGNMENT' }
  } else if (type === 'RESOLVER') {
    localConfig.value.source = {
      type: 'RESOLVER',
      resolverCode: '',
      extraParams: {}
    }
  } else {
    localConfig.value.source = { type: 'SCOPE', rules: [] }
  }
  extraParamsText.value = '{}'
  extraParamsError.value = ''
}

function parseExtraParams() {
  try {
    const parsed = extraParamsText.value?.trim()
      ? JSON.parse(extraParamsText.value)
      : {}
    if (!parsed || typeof parsed !== 'object' || Array.isArray(parsed)) {
      throw new Error('extraParams 必须是 JSON 对象')
    }
    extraParamsError.value = ''
    if (localConfig.value.source.type === 'RESOLVER') {
      localConfig.value.source.extraParams = parsed
    }
  } catch (error) {
    extraParamsError.value = error?.message || 'extraParams JSON 格式错误'
  }
}

/** 应用节点配置前校验已启用的候选接口，包括尚未写入表单对象的输入状态。 */
function validate() {
  if (showCandidateSource.value && localConfig.value.source.type === 'RESOLVER') {
    if (localConfig.value.source.resolverCode === 'entityUserReferenceField'
        && (!userPathState.value.valid || userPathState.value.loading)) {
      return { valid: false, message: '下一审批人：请选择有效且以用户结束的关系路径，并等待校验完成' }
    }
    if (extraParamsError.value) {
      return { valid: false, message: `下一审批人人员接口：${extraParamsError.value}` }
    }
  }
  return validateNextApproverSelectionConfig(localConfig.value)
}

defineExpose({ validate })
</script>

<style scoped>
.next-approver-config__error {
  color: var(--el-color-danger);
  font-size: 12px;
  line-height: 1.5;
}
</style>
