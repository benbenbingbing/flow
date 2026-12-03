<template>
  <div class="cross-field-editor">
    <el-alert
      v-if="errors.length"
      type="error"
      :closable="false"
      :title="errors[0]"
      show-icon
    />
    <div v-for="(rule, index) in rules" :key="rule.id || index" class="cross-field-rule">
      <div class="cross-field-rule-heading">
        <div class="cross-field-rule-title">
          <strong>规则 {{ index + 1 }}</strong>
          <span class="cross-field-preview">{{ preview(rule) }}</span>
        </div>
        <el-button class="cross-field-rule-delete" type="danger" link :aria-label="`删除跨字段规则 ${index + 1}`" @click="remove(index)">删除</el-button>
      </div>
      <el-form-item label="规则设置">
        <div class="cross-field-rule-settings">
          <span class="cross-field-current-field" :title="fieldLabel">{{ fieldLabel }}</span>
          <el-select :model-value="rule.operator" aria-label="跨字段比较方式" @update:model-value="update(index, 'operator', $event)">
            <el-option v-for="item in CROSS_FIELD_OPERATORS" :key="item.value" :label="`${item.label} ${item.symbol}`" :value="item.value" />
          </el-select>
          <el-select :model-value="rule.targetFieldCode" filterable placeholder="请选择比较字段" aria-label="跨字段比较字段" @update:model-value="update(index, 'targetFieldCode', $event)">
            <el-option v-if="rule.targetFieldCode && !candidates.some(item => item.fieldCode === rule.targetFieldCode)" :value="rule.targetFieldCode" :label="`已失效：${rule.targetFieldCode}`" disabled />
            <el-option v-for="item in candidates" :key="item.fieldCode" :value="item.fieldCode" :label="`${label(item)}（${item.fieldCode}）`" />
          </el-select>
          <el-button type="primary" link aria-haspopup="dialog" :aria-label="`规则 ${index + 1} 的触发条件`"
            :aria-description="rule.condition ? '条件满足时校验' : '未设置条件，始终校验'"
            @click="openCondition(rule)">触发条件 · {{ rule.condition ? '满足时校验' : '始终校验' }}</el-button>
        </div>
      </el-form-item>
      <el-form-item label="错误提示">
        <el-input :model-value="rule.message || ''" maxlength="200" placeholder="留空时自动生成提示" aria-label="跨字段错误提示" @update:model-value="update(index, 'message', $event)" />
      </el-form-item>
    </div>
    <p class="cross-field-help">当前字段可见且可编辑时自动校验；隐藏、只读或禁用时跳过。任一值为空时跳过比较，必填由字段原有属性控制。</p>
    <el-button v-if="malformed" type="danger" plain @click="emit('update:modelValue', { version: 1, rules: [] })">清除无效跨字段配置</el-button>
    <el-button v-else :disabled="rules.length >= CROSS_FIELD_MAX_RULES" @click="add">＋添加规则</el-button>

    <el-dialog v-model="conditionDialogVisible" title="配置触发条件"
      width="min(800px, calc(100vw - 32px))" append-to-body destroy-on-close>
      <div class="cross-field-condition-body">
        <FormContextConditionInput v-model="conditionDraft" title="触发条件"
          description="未设置条件时，每次到达校验时机都会比较。启用后，条件满足时才比较。" :fields="fields"
          @update:model-value="conditionError = ''" />
        <el-alert v-if="conditionError" :title="conditionError" type="error" :closable="false" class="cross-field-condition-error" />
      </div>
      <template #footer>
        <el-button @click="conditionDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="confirmCondition">确定</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, ref, shallowRef, watch } from 'vue'
import { isFlowConditionGroupComplete, parseFlowConditionConfig } from '@flow/workflow-core/utils/flowConditionGroups'
import FormContextConditionInput from './FormContextConditionInput.vue'
import {
  CROSS_FIELD_MAX_RULES,
  CROSS_FIELD_OPERATORS,
  areCrossFieldTypesCompatible,
  validateCrossFieldConfiguration
} from '@flow/workflow-core/form-cross-field-validation'

const props = defineProps({
  modelValue: { default: null },
  field: { type: Object, required: true },
  fields: { type: Array, default: () => [] }
})
const emit = defineEmits(['update:modelValue'])
const label = field => field?.fieldLabel || field?.fieldName || field?.fieldCode || '当前字段'
const fieldLabel = computed(() => label(props.field))
const malformed = computed(() => props.modelValue != null && (
  props.modelValue.version !== 1 || !Array.isArray(props.modelValue.rules)
  || props.modelValue.rules.some(rule => !rule || typeof rule !== 'object' || Array.isArray(rule))
))
const rules = computed(() => malformed.value ? [] : (props.modelValue?.rules || []))
const errors = computed(() => validateCrossFieldConfiguration(props.modelValue, props.field, props.fields))
const candidates = computed(() => props.fields.filter(field => field.fieldCode !== props.field.fieldCode
  && areCrossFieldTypesCompatible(props.field.fieldType, field.fieldType)))
const conditionDialogVisible = ref(false)
const conditionDraft = ref(null)
const conditionError = ref('')
const editingRule = shallowRef(null)
watch(() => props.field, () => { conditionDialogVisible.value = false })

/** 条件编辑器会生成新的配置，弹窗确认前只更新本次编辑的草稿。 */
function openCondition(rule) {
  editingRule.value = rule
  conditionDraft.value = rule.condition ?? null
  conditionError.value = ''
  conditionDialogVisible.value = true
}

/** 规则被替换或删除后丢弃弹窗草稿，避免按旧位置覆盖其他规则。 */
function confirmCondition() {
  const index = rules.value.indexOf(editingRule.value)
  if (index !== -1) {
    if (conditionDraft.value && !isFlowConditionGroupComplete(parseFlowConditionConfig(conditionDraft.value))) {
      conditionError.value = '请填写完整的触发条件'
      return
    }
    if (conditionDraft.value !== (editingRule.value.condition ?? null)) {
      update(index, 'condition', conditionDraft.value)
    }
  }
  conditionDialogVisible.value = false
}

/** 保留数组顺序和稳定标识；空数组显式覆盖发布投影中的旧配置。 */
function persist(value) {
  emit('update:modelValue', { version: 1, rules: value })
}
function add() {
  if (rules.value.length >= CROSS_FIELD_MAX_RULES) return
  // 内网 HTTP 页面可能没有 randomUUID；规则标识用于稳定追踪，不作为安全凭证。
  const id = globalThis.crypto?.randomUUID?.().replaceAll('-', '')
    || `${Date.now().toString(36)}_${Math.random().toString(36).slice(2)}`
  persist([...rules.value, { id: `cf_${id}`, operator: 'GE', targetFieldCode: '', message: '' }])
}
function update(index, key, value) {
  persist(rules.value.map((rule, i) => {
    if (i !== index) return rule
    const updated = { ...rule, [key]: value }
    if (key === 'condition' && value == null) delete updated.condition
    return updated
  }))
}
function remove(index) {
  persist(rules.value.filter((_, i) => i !== index))
}
function preview(rule) {
  const target = props.fields.find(field => field.fieldCode === rule.targetFieldCode)
  const operator = CROSS_FIELD_OPERATORS.find(item => item.value === rule.operator)
  return `${fieldLabel.value} ${operator?.symbol || '？'} ${target ? label(target) : '请选择比较字段'}`
}
</script>

<style scoped>
.cross-field-editor { display: grid; gap: 12px; }
.cross-field-rule { padding: 12px; border: 1px solid var(--el-border-color-lighter); border-radius: 6px; }
.cross-field-rule-heading { display: flex; flex-wrap: wrap; align-items: center; gap: 8px 12px; margin-bottom: 12px; }
.cross-field-rule-title { display: flex; flex: 1 1 12rem; min-width: 0; align-items: center; gap: 8px; }
.cross-field-rule-title strong { white-space: nowrap; }
.cross-field-rule-delete { margin-left: auto; }
.cross-field-rule-settings {
  display: grid;
  grid-template-columns: fit-content(25%) minmax(0, 1fr) minmax(0, 1.5fr) max-content;
  align-items: center;
  gap: 8px;
  width: 100%;
}
.cross-field-current-field { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.cross-field-rule-settings :deep(.el-select) { min-width: 0; }
.cross-field-preview, .cross-field-help { margin: 0; color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; }
.cross-field-preview { overflow-wrap: anywhere; }
.cross-field-condition-body { max-height: 60vh; overflow: auto; }
.cross-field-condition-error { margin-top: 12px; }
</style>
