<template>
  <VanField v-if="custom && (disabled ? custom.readonly : custom.editable)" class="mobile-form-field" :border="false" :label="fieldLabel" :help="field.helpText" :required="required" :label-align="labelPosition">
    <template #input><component ref="customRef" :is="custom.component" v-bind="fieldProps" @update:model-value="updateCustomValue" @patch-form="patchCustomForm" @change="$emit('change', $event)" @blur="$emit('blur', $event)" @focus="$emit('focus', $event)" /></template>
  </VanField>
  <div v-else-if="disabled ? !capability.readonly : !capability.editable" class="field-unsupported" role="alert">{{ capability.reason || '当前扩展不支持此操作' }}，请在电脑端查看或处理。</div>
  <MobileSubForm v-else-if="type === 'sub_form'" ref="subFormRef" v-bind="fieldProps" :services="services" :registry="registry" @update:model-value="handleChange" />
  <MobileSubList v-else-if="type === 'sub_list'" :field="field" :context="context" :services="services" />
  <MobileFileField v-else-if="['file', 'image'].includes(type)" ref="fileRef" v-bind="fieldProps" :services="services" @update:model-value="handleChange" />
  <MobileCascaderField v-else-if="type === 'cascader'" ref="cascaderRef" v-bind="fieldProps" :required="required" @update:model-value="handleChange" @focus="handleFocus" @blur="handleBlur" />
  <MobileDataPickerField v-else-if="type === 'data_picker'" ref="dataPickerRef" v-bind="fieldProps" :required="required" @patch-form="patchCustomForm" />
  <MobileReadonlyField v-else-if="disabled || (valuePicker && readonly)" :field="editorField" :model-value="modelValue" :options="choices" :context="context" :services="services" />
  <h3 v-else-if="type === 'section'" class="field-section">{{ fieldLabel }}</h3>
  <MobileRichTextEditor v-else-if="type === 'rich_text'" :label="fieldLabel" :help="field.helpText" :model-value="fieldValue" @update:model-value="input" @blur="blur" @focus="handleFocus" />
  <VanField v-else-if="type === 'switch'" class="mobile-form-field" :border="false" :label="fieldLabel" :help="field.helpText" :required="required" :label-align="labelPosition" :input-align="inputAlign" center><template #input><VanSwitch :model-value="Boolean(normalizeFieldDefaultValue(editorField, fieldValue))" size="24px" @update:model-value="handleChange" /></template></VanField>
  <VanField v-else-if="['radio', 'checkbox'].includes(type)" class="mobile-form-field" :border="false" :label="fieldLabel" :help="field.helpText" :required="required" :label-align="labelPosition"><template #input>
    <VanRadioGroup v-if="type === 'radio'" :model-value="fieldValue" @update:model-value="handleChange"><VanRadio v-for="choice in choices" :key="String(choice.value)" :name="choice.value" :disabled="choice.disabled">{{ choice.text }}</VanRadio></VanRadioGroup>
    <VanCheckboxGroup v-else :model-value="Array.isArray(fieldValue) ? fieldValue : []" @update:model-value="handleChange"><VanCheckbox v-for="choice in choices" :key="String(choice.value)" :name="choice.value" :disabled="choice.disabled">{{ choice.text }}</VanCheckbox></VanCheckboxGroup>
  </template></VanField>
  <VanField v-else-if="selectionType || dateType" class="mobile-form-field" :border="false" :label="fieldLabel" :help="field.helpText" :model-value="selectionLabel" :placeholder="`请选择${fieldLabel}`" :label-align="labelPosition" :input-align="inputAlign" center readonly is-link clickable :required="required" @click="openPicker" />
  <VanField v-else class="mobile-form-field" :class="{ 'is-multiline': type === 'textarea' }" :border="false" :label="fieldLabel" :help="field.helpText" :model-value="inputValue"
    :type="['textarea', 'password', 'number'].includes(type) && !exactNumber ? type : 'text'" :inputmode="exactNumber ? (field.fieldType === 'LONG' ? 'numeric' : 'decimal') : undefined"
    :error-message="exactNumber ? numberError : undefined" :placeholder="placeholder" :maxlength="parsedComponentProps.maxlength" :autosize="type === 'textarea'" :label-align="labelPosition" :input-align="inputAlign" :required="required" @update:model-value="input" @focus="handleFocus" @blur="blur" />
  <MobileDataPickerField v-if="valuePicker && !disabled && !readonly" ref="dataPickerRef" v-bind="fieldProps" @patch-form="patchCustomForm" />
  <p v-if="optionError" class="field-unsupported" role="alert">{{ optionError }}<button @click="loadOptions">重试</button></p>
  <p v-if="scriptConfigurationErrors.length" class="field-unsupported" role="alert">{{ scriptConfigurationErrors.join('；') }}</p>
  <MobileEntityPicker v-if="entityType" v-model:show="pickerOpen" :title="`选择${fieldLabel}`" :model-value="selectedRecords" :multiple="multiple" :load-options="loadEntityOptions" :identity="`${context.form?.id || ''}:${field.fieldCode}`" @confirm="selectRecords" />
  <VanPopup v-else-if="!['cascader', 'data_picker'].includes(type)" v-model:show="pickerOpen" position="bottom" round safe-area-inset-bottom>
    <template v-if="dateType">
      <VanNavBar :title="`选择${fieldLabel}`" left-text="取消" right-text="确定" @click-left="pickerOpen = false" @click-right="confirmDate" />
      <VanDatePicker v-if="type !== 'time'" v-model="dateParts" :show-toolbar="false" :min-date="minDate" :max-date="maxDate" />
      <VanTimePicker v-if="type !== 'date'" v-model="timeParts" :show-toolbar="false" :columns-type="['hour', 'minute', 'second']" />
    </template>
    <template v-else-if="multiple">
      <VanNavBar :title="`选择${fieldLabel}`" left-text="取消" right-text="确定" @click-left="pickerOpen = false" @click-right="confirmMultiple" />
      <div class="multi-options">
        <!-- 整行统一修改选择草稿，复选框仅回显，避免点击图标时重复切换或无 name 的分组覆盖回显。 -->
        <VanCell v-for="choice in choices" :key="String(choice.value)" :title="choice.text" :clickable="!choice.disabled" @click="toggleChoice(choice)">
          <template #right-icon><VanCheckbox :model-value="selectionDraft.includes(choice.value)" :disabled="choice.disabled" /></template>
        </VanCell>
      </div>
    </template>
    <VanPicker v-else :title="fieldLabel" :columns="choices" :model-value="[fieldValue]" @cancel="pickerOpen = false" @confirm="confirmChoice" />
  </VanPopup>
</template>
<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch, provide, getCurrentInstance } from 'vue'
import { FIELD_SCRIPT_EVENTS, readComponentScriptEvents } from '@flow/workflow-core/browser/field-script-metadata'
import { readFieldScripts, validateFieldScript } from '@flow/workflow-core/browser/field-event-scripts'
import { Switch as VanSwitch, RadioGroup as VanRadioGroup, Radio as VanRadio, CheckboxGroup as VanCheckboxGroup, Checkbox as VanCheckbox, Popup as VanPopup, Picker as VanPicker, DatePicker as VanDatePicker, TimePicker as VanTimePicker, NavBar as VanNavBar, Cell as VanCell, showFailToast } from 'vant'
import VanField from './MobileLabeledField.vue'
import { formFieldProps } from '@flow/workflow-core/extensions/contracts/form-field'
import { normalizeFieldDefaultValue, useFormField } from '@flow/workflow-core/vue/useFormField'
import { usePickerNumericInput } from '@flow/workflow-core/vue/useDataPickerFieldRuntime'
import { pickerNativeComponent } from '@flow/workflow-core/data-picker'
import { auditUserReferenceFallback, getFormDataSourceBindings } from '@flow/workflow-core/form-runtime'
import { getFieldOptionQueryKey } from '@flow/workflow-core/form-runtime/dataSourceRuntime'
import { referenceListParameterState } from '@flow/workflow-core/page-parameters'
import MobileReadonlyField from './MobileReadonlyField.vue'
import MobileCascaderField from './MobileCascaderField.vue'
import MobileDataPickerField from './MobileDataPickerField.vue'
import MobileFileField from './MobileFileField.vue'
import MobileRichTextEditor from './MobileRichTextEditor.vue'
import MobileSubForm from '../form/MobileSubForm.vue'
import MobileSubList from '../form/MobileSubList.vue'
import MobileEntityPicker from '../pickers/MobileEntityPicker.vue'
import { getMobileFieldExtension, mobileFieldCapability, mobileFieldType } from './registry.js'
import { resolveMobileLabelPosition } from './mobileFieldLayout.js'
// 移动端从自己的实现声明能力，不继承 PC 的鼠标、键盘和清空事件。
defineOptions({ scriptEvents: [
  { name: 'onChange', label: '值变化', description: '确认修改后触发', variants: ['input', 'password', 'textarea', 'number', 'date', 'datetime', 'time', 'select', 'select_multiple', 'radio', 'checkbox', 'switch', 'cascader', 'user', 'dept', 'role', 'group', 'entity', 'file', 'image', 'rich_text', 'sub_form'] },
  { name: 'onInput', label: '输入中', description: '输入文本时触发', variants: ['input', 'password', 'textarea', 'number', 'rich_text'] },
  { name: 'onFocus', label: '聚焦', description: '输入控件获得焦点时触发', variants: ['input', 'password', 'textarea', 'number', 'rich_text', 'cascader'] },
  { name: 'onBlur', label: '失焦', description: '输入控件失去焦点时触发', variants: ['input', 'password', 'textarea', 'number', 'rich_text', 'cascader'] }
] })
const props = defineProps({ ...formFieldProps, services: { type: Object, default: () => ({}) }, registry: { type: Object, default: () => ({}) }, required: Boolean })
const emit = defineEmits(['update:modelValue', 'patch-form', 'change', 'blur', 'focus'])
const componentOptions = getCurrentInstance().type
const mobileScriptEvents = computed(() => readComponentScriptEvents(componentOptions, mobileFieldType(props.field)))
const { fieldValue, fieldLabel, parsedComponentProps, placeholder, handleChange, handleInput, handleBlur, handleFocus, handleSelectionChange } = useFormField(props, emit, { applyDefaults: () => !props.disabled, scriptEvents: mobileScriptEvents })
const isDataPicker = computed(() => mobileFieldType(props.field) === 'data_picker')
const valuePicker = computed(() => isDataPicker.value && pickerNativeComponent(props.field))
const type = computed(() => valuePicker.value || mobileFieldType(props.field))
const editorField = computed(() => valuePicker.value ? { ...props.field, componentType: type.value } : props.field)
const exactNumber = computed(() => valuePicker.value === 'number' && ['LONG', 'DECIMAL'].includes(String(props.field.fieldType).toUpperCase()))
const { value: numberText, error: numberError, input: editNumber, reset: resetNumber } = usePickerNumericInput(props, value => {
  fieldValue.value = value
  handleInput(value)
})
const labelPosition = computed(() => resolveMobileLabelPosition(props.context.form))
const inputAlign = computed(() => labelPosition.value === 'top' ? 'left' : 'right')
const custom = computed(() => getMobileFieldExtension(props.field))
provide(FIELD_SCRIPT_EVENTS, computed(() => custom.value?.scriptEvents))
// PC 配置可能包含移动端没有的交互；明确显示不可用原因，不能让已配置事件看似会在本端执行。
const scriptConfigurationErrors = computed(() => {
  const declarations = custom.value ? custom.value.scriptEvents : mobileScriptEvents.value
  return Object.entries(readFieldScripts(props.field)).flatMap(([name, binding]) => {
    try {
      if (declarations !== undefined && !declarations.some(item => item.name === name)) throw new Error('移动组件不支持此事件')
      validateFieldScript(binding, props.field, name)
      return []
    } catch (error) { return [`${name}：${error.message}`] }
  })
})
const capability = computed(() => mobileFieldCapability(props.field))
const fieldProps = computed(() => ({ formData: props.formData, node: props.node || props.field.node, config: parsedComponentProps.value, readonly: props.readonly, mode: props.mode, field: props.field, modelValue: props.modelValue, disabled: props.disabled, options: props.options, context: props.context, services: props.services, dataSourceRuntime: props.dataSourceRuntime, attachmentItemRequiredState: props.attachmentItemRequiredState }))
/** 组件写入统一经过宿主，禁用/无绑定时不得生成假字段。 */
function updateCustomValue(value) {
  if (!props.disabled && !props.readonly && !props.field.isDisplayOnly) emit('update:modelValue', value)
}
function patchCustomForm(patch) {
  if (!props.disabled && !props.readonly) {
    if (exactNumber.value) resetNumber()
    emit('patch-form', patch)
  }
}
const entityType = computed(() => ['user', 'dept', 'role', 'group', 'entity', 'sub_list'].includes(type.value))
const dateType = computed(() => ['date', 'datetime', 'time'].includes(type.value))
const selectionType = computed(() => entityType.value || ['select', 'select_multiple'].includes(type.value))
const multiple = computed(() => type.value === 'select_multiple' || parsedComponentProps.value.multiple === true || ['MULTI_REFERENCE', 'MULTI_SELECT'].includes(String(props.field.fieldType).toUpperCase()))
const remoteOptions = ref(null), optionError = ref(''), pickerOpen = ref(false), selectionDraft = ref([]), selectedRecords = ref([])
const optionRecord = () => props.context.getFormData?.() ?? props.formData
const optionQueryKey = computed(() => getFormDataSourceBindings(props.field, 'FIELD_OPTIONS').length
  ? getFieldOptionQueryKey(props.field, optionRecord(), props.context.form, props.mode) : null)
const hostOptions = computed(() => optionQueryKey.value === null ? props.options : undefined)
const referenceConfig = computed(() => parsedComponentProps.value.refConfig || {})
const pickerParameters = computed(() => type.value === 'entity'
  && String(props.field.refEntityType || referenceConfig.value.refEntityType || 'CUSTOM').toUpperCase() === 'CUSTOM'
  ? referenceListParameterState(referenceConfig.value.parameterMappings, props.formData, props.context.scriptFields, props.context.record)
  : null)
const pickerParameterKey = computed(() => pickerParameters.value
  ? JSON.stringify([props.field.refEntityId, referenceConfig.value.listKey || props.field.refListKey, pickerParameters.value])
  : '')
let openedPickerParameterKey = ''
// 与桌面一致，来源变化后关闭当前选择器，废弃旧候选和还在加载的请求。
watch(pickerParameterKey, () => { pickerOpen.value = false })
const customRef = ref(), cascaderRef = ref(), dataPickerRef = ref(), subFormRef = ref(), fileRef = ref(), numberDraft = ref(null)
const inputValue = computed(() => exactNumber.value ? numberText.value : (type.value === 'number' ? numberDraft.value ?? fieldValue.value : fieldValue.value))
function normalizeOptions(options) { return (Array.isArray(options) ? options : []).map(option => typeof option === 'object' ? { ...option, text: option.text ?? option.label ?? option.name ?? String(option.value ?? option.id), value: option.value ?? option.id, ...(option.children ? { children: normalizeOptions(option.children) } : {}) } : { text: String(option), value: option }) }
const choices = computed(() => normalizeOptions(hostOptions.value ?? remoteOptions.value ?? (entityType.value ? selectedRecords.value.map(item => ({ ...item, value: item.id, text: item.name || item.nickname || item.dataName || item.code || String(item.id) })) : [])))
const selectionLabel = computed(() => {
  if (dateType.value) return props.modelValue == null ? '' : String(props.modelValue).replace('T', ' ')
  const values = Array.isArray(fieldValue.value) ? fieldValue.value : fieldValue.value == null || fieldValue.value === '' ? [] : [fieldValue.value]
  return values.map(value => selectedRecords.value.find(item => String(item.id) === String(value))?.name || selectedRecords.value.find(item => String(item.id) === String(value))?.nickname || choices.value.find(item => String(item.value) === String(value))?.text || String(value)).join('、')
})
let optionGeneration = 0, committed = JSON.stringify(props.modelValue)
/** 候选只来自已发布的动态选项绑定或实体数据字典，缺少来源时提示重新配置。 */
async function loadOptions() {
  const generation = ++optionGeneration; optionError.value = ''; remoteOptions.value = null
  // 宿主已解析系统状态或动态候选时直接消费，包括明确的空结果，不重复请求或提示缺少来源。
  if (hostOptions.value != null) return
  // 级联与数据选择器有独立的查询、回显与重试流程，不能被旧选项绑定重复加载或影响校验。
  if (type.value === 'cascader' || isDataPicker.value) return
  try {
    let result
    if (props.dataSourceRuntime && getFormDataSourceBindings(props.field, 'FIELD_OPTIONS').length) {
      result = await props.dataSourceRuntime.loadOptions(props.field, { form: props.context.form, record: optionRecord(), context: props.context })
    } else if (['select', 'select_multiple', 'radio', 'checkbox'].includes(type.value) && props.field.dictType) {
      if (!props.services.loadDictionaryOptions) throw new Error('当前表单未提供数据字典查询能力')
      result = await props.services.loadDictionaryOptions(props.field.dictType)
    } else {
      if (['select', 'select_multiple', 'radio', 'checkbox'].includes(type.value)) throw new Error('选择字段未配置数据字典或动态数据源，请重新配置并发布')
      return
    }
    // 切换字段、数据字典或离开页面后，旧响应不得覆盖当前候选项。
    if (generation === optionGeneration) remoteOptions.value = result
  }
  catch (cause) { if (generation === optionGeneration) optionError.value = cause.message }
}
// 映射参数变化让已打开的选择器退出旧候选，数据字典仍只随来源变化重载。
watch(optionQueryKey, () => { pickerOpen.value = false })
watch([type, isDataPicker, () => props.field.id, () => props.field.dictType, hostOptions, optionQueryKey, () => props.context.form?.configHash], loadOptions, { immediate: true })
onBeforeUnmount(() => { optionGeneration++ })
function input(value) {
  if (exactNumber.value) { editNumber(value); return }
  if (type.value === 'number') {
    numberDraft.value = value
    // 保留小数点和负号的输入中间态；业务模型只持有 number/null。
    if (value !== '' && !Number.isFinite(Number(value))) return
    value = value === '' ? null : Number(value)
  }
  fieldValue.value = value; handleInput(value)
}
// 与桌面数字控件保持相同的 number/null 契约，避免 Vant 原始字符串绕过数值校验。
function normalizeNumber(value) {
  if (value == null || value === '') return null
  const number = Number(value)
  if (!Number.isFinite(number)) return null
  const precision = parsedComponentProps.value.precision ?? props.field.precision ?? (['decimal', 'double'].includes(String(props.field.fieldType).toLowerCase()) ? 2 : 0)
  const min = parsedComponentProps.value.min ?? props.field.min ?? -Infinity, max = parsedComponentProps.value.max ?? props.field.max ?? Infinity
  return Math.min(max, Math.max(min, Number(number.toFixed(Math.min(20, Math.max(0, precision))))))
}
let selectionGeneration = 0
watch(() => [props.modelValue, props.field.refEntityId, pickerParameterKey.value], async () => {
  const version = ++selectionGeneration
  // 审计回显由只读字段负责，主控件无需重复查询同一个用户。
  if (auditUserReferenceFallback(props.field, props.modelValue) !== undefined
      || !entityType.value || !props.services.resolveEntitySelection) return
  const values = (Array.isArray(props.modelValue) ? props.modelValue : [props.modelValue]).filter(value => value != null && value !== '')
  if (!values.length) { selectedRecords.value = []; return }
  try { const records = await props.services.resolveEntitySelection(props.field, values, props.context, pickerParameters.value?.parameters); if (version === selectionGeneration) selectedRecords.value = Array.isArray(records) ? records : [] }
  catch { /* 已保存值仍显示原 ID；查询失败不能清除记录。 */ }
}, { immediate: true })
async function blur() {
  if (type.value === 'number' && !exactNumber.value) { fieldValue.value = normalizeNumber(numberDraft.value ?? fieldValue.value); numberDraft.value = null; await nextTick() }
  if (committed !== JSON.stringify(fieldValue.value)) { await handleChange(fieldValue.value); committed = JSON.stringify(fieldValue.value) }
  await handleBlur()
}
function openPicker() {
  if (pickerParameters.value?.error) {
    showFailToast(pickerParameters.value.error)
    return
  }
  openedPickerParameterKey = pickerParameterKey.value
  selectionDraft.value = Array.isArray(fieldValue.value) ? [...fieldValue.value] : []
  initializeDate()
  pickerOpen.value = true
}
function confirmChoice({ selectedValues }) {
  // 空列的 Picker 可能返回 [undefined]；加载中或失败时点击确认不能清除已保存的编码。
  if (selectedValues[0] !== undefined) handleChange(selectedValues[0])
  pickerOpen.value = false
}
function toggleChoice({ value, disabled }) { if (disabled) return; selectionDraft.value = selectionDraft.value.includes(value) ? selectionDraft.value.filter(item => item !== value) : [...selectionDraft.value, value] }
function confirmMultiple() { handleChange([...selectionDraft.value]); pickerOpen.value = false }
async function loadEntityOptions(query) {
  if (!props.services.loadEntityOptions) throw new Error('当前表单未提供选择能力')
  if (pickerParameters.value?.error) throw new Error(pickerParameters.value.error)
  return props.services.loadEntityOptions(props.field, query, props.context, pickerParameters.value?.parameters)
}
async function selectRecords(records) {
  if (openedPickerParameterKey !== pickerParameterKey.value) return
  const nextValue = multiple.value ? records.map(item => item.id) : records[0]?.id ?? null
  if (pickerParameters.value) {
    if (!pickerOpen.value) return
    // 筛选只影响候选。多选需比较整组 ID，首条不变时仍可能新增或移除其他项。
    const current = props.modelValue
    const unchanged = multiple.value
      ? Array.isArray(current) && current.length === nextValue.length
        && current.every((id, index) => String(id) === String(nextValue[index]))
      : records.length > 0 && String(nextValue) === String(current)
    if (unchanged) return
  }
  selectedRecords.value = records
  fieldValue.value = nextValue
  await handleSelectionChange(multiple.value ? records : records[0] || null)
}
const dateParts = ref([]), timeParts = ref([])
const minDate = computed(() => new Date(parsedComponentProps.value.minDate || '1900-01-01'))
const maxDate = computed(() => new Date(parsedComponentProps.value.maxDate || '2100-12-31'))
function initializeDate() {
  const now = new Date(), raw = String(fieldValue.value || '')
  const date = raw.match(/^(\d{4})-(\d{2})-(\d{2})/)
  dateParts.value = date ? date.slice(1) : [String(now.getFullYear()), String(now.getMonth() + 1).padStart(2, '0'), String(now.getDate()).padStart(2, '0')]
  const time = raw.match(/(\d{2}):(\d{2})(?::(\d{2}))?/)
  timeParts.value = time ? [time[1], time[2], time[3] || '00'] : ['00', '00', '00']
}
function confirmDate() { handleChange(type.value === 'date' ? dateParts.value.join('-') : type.value === 'time' ? timeParts.value.join(':') : `${dateParts.value.join('-')} ${timeParts.value.join(':')}`); pickerOpen.value = false }
/**
 * 字段也可能由自定义整表单直接使用，不能只依赖 MobileFormRenderer 的提交预检。
 * 缺失或未声明编辑/校验能力的扩展没有组件实例，optional validate 不能将其当作成功。
 * 只读字段沿用展示策略，不承担本次编辑的组件校验职责。
 */
async function validate() {
  if (!props.disabled && !props.readonly && (!capability.value.editable || !capability.value.validate)) return false
  return !optionError.value && (props.disabled || props.readonly || !exactNumber.value || !numberError.value)
    && (await customRef.value?.validate?.()) !== false
    && (await subFormRef.value?.validate?.()) !== false && (await fileRef.value?.validate?.()) !== false
    && (await cascaderRef.value?.validate?.()) !== false
    && (await dataPickerRef.value?.validate?.()) !== false
}
defineExpose({ validate })
</script>
<style scoped>
/* 字段本身是多根模板中的根节点，显式类才能命中根上的 Vant 单元格，且不会影响选择弹层的搜索框。
   内边距、标签宽度和整行分隔线与只读字段一致，避免编辑/只读字段混排时出现缩进。 */
.mobile-form-field {
  --van-field-label-width: 92px;
  --van-field-label-margin-right: 16px;
  padding: var(--flow-mobile-form-field-padding, 14px) 0;
  min-height: 44px;
  background: transparent;
  font-size: var(--flow-mobile-form-field-font-size, 14px);
  line-height: 1.65;
  border-bottom: 1px solid var(--flow-mobile-border);
}
.mobile-form-field :deep(.van-field__label) { color: var(--flow-mobile-muted); font-size: var(--flow-mobile-form-label-font-size, 13px); }
.mobile-form-field.is-multiline:not(.van-field--label-top) { align-items: flex-start; }
/* 顶部标签明确独占一行，避免清除侧边距后，flex 把值压成零宽仍排在标签旁边。 */
.mobile-form-field.van-field--label-top { display: grid; grid-template-columns: minmax(0, 1fr) auto; }
.mobile-form-field :deep(.van-field__label--top) { grid-column: 1 / -1; margin-right: 0; }
:deep(.van-radio), :deep(.van-checkbox) { margin: 10px 0; }.field-section { font-size: 16px; padding: 12px 0; }.field-unsupported { color: #a94833; background: #fff5ed; padding: 12px; border-radius: 8px; font-size: 13px; line-height: 1.6; }.field-unsupported button { border: 0; color: inherit; text-decoration: underline; background: none; min-height: 44px; }.multi-options { max-height: 55dvh; overflow-y: auto; }.mobile-rich-editor { padding: 14px 0; }.mobile-rich-editor label { display: block; color: var(--flow-mobile-muted); font-size: 14px; margin-bottom: 8px; }.mobile-rich-editor textarea { width: 100%; min-height: 140px; border: 1px solid var(--flow-mobile-border); border-radius: 8px; padding: 10px; }.mobile-rich-editor small { color: var(--flow-mobile-muted); }
</style>
