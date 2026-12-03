<template>
  <div class="custom-validator-editor">
    <p class="help">自定义校验按当前表单字段配置。字段远程预检仅在填写阶段执行。</p>
    <el-alert v-for="error in errors" :key="error" :title="error" type="error" :closable="false" />
    <el-button v-if="malformed" type="danger" plain @click="save([])">清空无效配置</el-button>
    <div v-for="(rule, index) in rules" :key="index" class="validator-rule">
      <el-form-item label="校验器">
        <template #label>
          <ConfigHelpLabel label="校验器" :content="validatorHelp(rule)" />
        </template>
        <div class="validator-selection">
          <el-select :model-value="keyOf(rule)" placeholder="选择校验器" aria-label="校验器" @update:model-value="replace(index, $event)">
            <el-option v-if="!options.some(option => keyOf(option) === keyOf(rule))"
              :value="keyOf(rule)" :label="`${keyOf(rule)}（未安装或不适用）`" disabled />
            <el-option v-for="option in options" :key="keyOf(option)" :value="keyOf(option)"
              :label="`${option.label} · v${option.version}`"
              :disabled="rules.some((item, position) => position !== index && keyOf(item) === keyOf(option))" />
          </el-select>
          <el-button type="danger" link @click="remove(index)">删除</el-button>
        </div>
      </el-form-item>
      <el-form-item label="触发时机">
        <el-checkbox-group :model-value="rule.triggers || []" aria-label="触发时机" @update:model-value="update(index, { triggers: $event })">
          <el-checkbox value="BLUR">失去焦点</el-checkbox>
          <el-checkbox value="CHANGE">值变化</el-checkbox>
        </el-checkbox-group>
      </el-form-item>
      <FormCrossFieldRuleEditor v-if="rule.name === COMPARE_FIELDS_VALIDATOR"
        :field="field" :fields="fields" :model-value="{ version: 1, rules: rule.params?.rules }"
        @update:model-value="update(index, { params: { rules: $event.rules } })" />
      <template v-else-if="rule.name === REMOTE_FIELD_PRECHECK_VALIDATOR">
        <el-form-item label="预检接口">
          <template #label>
            <ConfigHelpLabel label="预检接口" help-key="entityForm.fieldPrecheckProvider" />
          </template>
          <el-select :model-value="providerKey(rule.params)" :loading="loadingProviders" filterable aria-label="预检接口"
            placeholder="选择已注册的接口" @visible-change="$event && loadProviders()" @update:model-value="selectProvider(index, $event)">
            <el-option v-if="rule.params?.providerCode && !providers.some(item => providerKey(item) === providerKey(rule.params))"
              :value="providerKey(rule.params)" :label="providerKey(rule.params)" disabled />
            <el-option v-for="item in providers" :key="providerKey(item)" :value="providerKey(item)"
              :label="`${item.label} · v${item.version}`" />
          </el-select>
        </el-form-item>
        <el-alert v-if="providerError" :title="providerError" type="error" :closable="false" />
        <p v-else-if="providersLoaded && !providers.length" class="help">暂无已注册的字段预检接口。</p>
        <el-form-item label="关联字段">
          <template #label>
            <ConfigHelpLabel label="关联字段" help-key="entityForm.fieldPrecheckRelatedFields" />
          </template>
          <el-select :model-value="rule.params?.fieldCodes || []" multiple filterable aria-label="关联字段"
            placeholder="选择需要同时送检的未保存字段" @update:model-value="updateParams(index, { fieldCodes: $event })">
            <el-option v-for="item in relatedFields" :key="item.fieldCode" :value="item.fieldCode"
              :label="`${item.fieldLabel || item.fieldName || item.fieldCode}（${item.fieldCode}）`" />
          </el-select>
        </el-form-item>
        <details v-if="providerSchema(rule)">
          <summary>接口参数说明</summary>
          <pre class="parameter-schema">{{ JSON.stringify(providerSchema(rule), null, 2) }}</pre>
        </details>
        <ConfigSchemaEditor :grouped="false" show-field-help
          :schema="descriptor(rule)?.configSchema.filter(item => item.key === 'configuration') || []"
          :model-value="rule.params || {}" @update:model-value="updateParams(index, { configuration: $event.configuration })" />
      </template>
      <ConfigSchemaEditor v-else-if="descriptor(rule)?.configSchema.length"
        class="validator-params" :grouped="false" show-field-help
        :schema="descriptor(rule).configSchema" :model-value="rule.params || {}"
        @update:model-value="update(index, { params: $event })" />
    </div>
    <el-select v-if="availableOptions.length" :model-value="null" :disabled="malformed"
      placeholder="添加校验器" aria-label="添加校验器" filterable @update:model-value="add">
      <el-option v-for="option in availableOptions" :key="keyOf(option)" :value="keyOf(option)"
        :label="`${option.label} · v${option.version}`" />
    </el-select>
    <p v-if="!options.length" class="help">当前实体和字段类型暂无适用校验器，请在项目扩展入口注册。</p>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { getFormFieldPrecheckProviders } from '@/api/entityForm'
import FormCrossFieldRuleEditor from './form-designer/FormCrossFieldRuleEditor.vue'
import ConfigHelpLabel from './ConfigHelpLabel.vue'
import ConfigSchemaEditor from './ConfigSchemaEditor.vue'
import { getCustomValidator, getCustomValidatorOptions } from '@flow/workflow-core/extensions/core/registries/validatorRegistry'
import { COMPARE_FIELDS_VALIDATOR, REMOTE_FIELD_PRECHECK_VALIDATOR, CUSTOM_VALIDATION_MAX_RULES, customValidatorDefaults, validateCustomValidationConfig } from '@flow/workflow-core/form-custom-validation'

const props = defineProps({
  modelValue: { default: undefined }, field: { type: Object, required: true },
  entityCode: { type: String, default: '' }, fields: { type: Array, default: () => [] },
  allowComparison: Boolean, allowRemote: Boolean
})
const emit = defineEmits(['update:modelValue'])
const keyOf = rule => `${rule?.name || ''}@${rule?.version || ''}`
const descriptor = rule => getCustomValidator(rule?.name, rule?.version)
function validatorHelp(rule) {
  const validator = descriptor(rule)
  if (!validator) return ''
  const entityScope = validator.supportedEntityCodes.join('、') || '全部实体'
  return [validator.description, `适用实体：${entityScope}`].filter(Boolean).join('\n')
}
const options = computed(() => getCustomValidatorOptions(props.entityCode, props.field.fieldType)
  .filter(option => (option.name !== COMPARE_FIELDS_VALIDATOR || props.allowComparison)
    && (option.name !== REMOTE_FIELD_PRECHECK_VALIDATOR || props.allowRemote)))
const relatedFields = computed(() => props.fields.filter(item => item.fieldCode !== props.field.fieldCode))
const providers = ref([])
const loadingProviders = ref(false)
const providersLoaded = ref(false)
const providerError = ref('')
const providerSchema = rule => {
  const schema = providers.value.find(item => providerKey(item) === providerKey(rule.params))?.configurationSchema
  return schema && Object.keys(schema).length ? schema : null
}
const providerKey = item => {
  const code = item?.providerCode || item?.code
  return code ? `${code}@${item.providerVersion || item.version || ''}` : ''
}
/** 按需加载已注册实现，打开普通字段校验配置无需访问预检接口目录。 */
async function loadProviders() {
  if (providersLoaded.value || loadingProviders.value) return
  loadingProviders.value = true
  providerError.value = ''
  try {
    providers.value = await getFormFieldPrecheckProviders() || []
    providersLoaded.value = true
  } catch (error) {
    providerError.value = error.message || '无法加载字段预检接口'
  } finally {
    loadingProviders.value = false
  }
}
function selectProvider(index, key) {
  const choice = providers.value.find(item => providerKey(item) === key)
  if (choice) updateParams(index, { providerCode: choice.code, providerVersion: choice.version, configuration: {} })
}
const malformed = computed(() => props.modelValue !== undefined && (!props.modelValue || props.modelValue.version !== 1
  || !Array.isArray(props.modelValue.rules) || props.modelValue.rules.some(rule => !rule || typeof rule !== 'object' || Array.isArray(rule))))
const rules = computed(() => malformed.value ? [] : props.modelValue?.rules || [])
const errors = computed(() => validateCustomValidationConfig(props.modelValue, props.field, props.entityCode))
const hasCapacity = option => option.name === COMPARE_FIELDS_VALIDATOR
  || rules.value.filter(rule => rule.name !== COMPARE_FIELDS_VALIDATOR).length < CUSTOM_VALIDATION_MAX_RULES
const availableOptions = computed(() => options.value.filter(option => hasCapacity(option)
  && !rules.value.some(rule => keyOf(rule) === keyOf(option))))
watch(() => rules.value.some(rule => rule.name === REMOTE_FIELD_PRECHECK_VALIDATOR), enabled => {
  if (enabled) void loadProviders()
}, { immediate: true })
// 显式空数组随草稿/发布保存，避免删除最后一条后旧字段投影恢复原规则。
const save = rules => emit('update:modelValue', { version: 1, rules })
const binding = option => ({ name: option.name, version: option.version, params: customValidatorDefaults(option), triggers: [option.name === COMPARE_FIELDS_VALIDATOR ? 'CHANGE' : 'BLUR'] })
function add(key) {
  const option = availableOptions.value.find(item => keyOf(item) === key)
  if (option) save([...rules.value, binding(option)])
}
function remove(index) { save(rules.value.filter((_rule, position) => position !== index)) }
function update(index, patch) { save(rules.value.map((rule, position) => position === index ? { ...rule, ...patch } : rule)) }
function updateParams(index, patch) {
  update(index, { params: { ...rules.value[index].params, ...patch } })
}
/** 更换实现时重置参数，防止旧校验器的参数被错误传给另一实现。 */
function replace(index, key) {
  const option = options.value.find(item => keyOf(item) === key)
  if (option && (rules.value[index].name !== COMPARE_FIELDS_VALIDATOR || hasCapacity(option))) update(index, binding(option))
}
</script>

<style scoped>
.help { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.6; }
.validator-rule { padding: 12px; margin: 12px 0; border: 1px solid var(--el-border-color); border-radius: 6px; }
.validator-selection { display: flex; width: 100%; gap: 12px; align-items: center; }
.validator-selection .el-select { flex: 1; min-width: 0; }
.validator-params { margin-top: 12px; }
.el-alert { margin-bottom: 8px; }
.parameter-schema { white-space: pre-wrap; overflow-wrap: anywhere; }
</style>
