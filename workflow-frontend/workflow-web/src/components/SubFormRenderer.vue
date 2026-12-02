<template>
  <div class="sub-form-renderer" :class="containerAppearanceClasses">
    <div v-if="showHeader" class="sub-form-header">
      <span v-if="config.showHeaderTitle !== false" class="sub-form-title">
        {{ config.label || '明细' }}
      </span>
      <el-tag v-if="config.required" type="danger" size="small" effect="plain">必填</el-tag>
      <span class="sub-form-summary" v-if="showSummary">
        共 {{ rowData.length }} 条，
        <span v-for="(sum, key) in summaryData" :key="key" class="summary-item">
          {{ sum.label }}: {{ sum.value }}
        </span>
      </span>
      <BuiltInActionButton v-if="canAddRow && !hasCustomToolbarPlacement" action-key="add"
        :config="actionBar" :defaults="addDefaults" @click="addRow" />
    </div>

    <!-- 自定义位置仅移动新增入口；删除必须留在对应子行，避免操作对象不明确。 -->
    <div v-if="canAddRow && hasCustomToolbarPlacement && showTopActions" class="sub-form-actions" :style="actionBarStyle">
      <BuiltInActionButton action-key="add" :config="actionBar" :defaults="addDefaults" @click="addRow" />
    </div>

    <template v-if="config.layout === 'form'">
      <!-- 一对一关系：直接用表单渲染，不用列表 -->
      <template v-if="isOneToOne">
        <div v-if="rowData.length === 0" class="relation-row one-to-one-form">
          <el-empty v-if="disabled || readonly" description="暂无数据" :image-size="56" />
          <el-empty v-else description="暂无数据" :image-size="56">
            <BuiltInActionButton v-if="canAddRow && !hasCustomToolbarPlacement" action-key="add"
              :config="actionBar" :defaults="{ ...addDefaults, label: '添加数据', icon: '' }" @click="addRow" />
          </el-empty>
        </div>
        <div v-else :key="rowKey(rowData[0])" class="relation-row one-to-one-form">
          <div v-if="canRemoveRow" class="form-row-header">
            <span class="row-title">{{ config.label || '子数据' }}</span>
            <BuiltInActionButton action-key="remove" :config="actionBar"
              :defaults="{ ...removeDefaults, label: '移除数据' }" @click="removeRow(0)" />
          </div>
          <slot
            v-if="$slots.row"
            name="row"
            :row="rowData[0]"
            :index="0"
          />
          <div v-else class="form-row-body" :class="formLayoutClass">
            <div v-for="field in config.fields" :key="field.fieldKey" class="form-field-item" :class="{ 'is-multiline': isMultilineFormField(field) }" :style="getFieldItemStyle(field)">
              <label class="field-label" :class="{ required: field.isRequired }">
                <FormFieldLabel :text="field.fieldName || ''" />
                <el-tag v-if="field.isRequired" type="danger" size="small" effect="plain" class="required-tag">必填</el-tag>
              </label>
              <div class="field-control">
                <template v-if="!canEdit || isColumnReadonly(field)">
                  <span>{{ formatCellValue(rowData[0]?.[field.fieldKey], field) }}</span>
                </template>
                <template v-else>
                  <FormFieldRenderer
                    v-model="rowData[0][field.fieldKey]"
                    :field="field"
                    :form-data="rowData[0]"
                    :context="rowScriptContext(rowData[0])"
                    mode="edit"
                    @patch-form="applyRowPatch(rowData[0], 0, $event)"
                    @change="handleFieldChange(rowData[0], field, 0, $event)"
                    @blur="handleFieldBlur(rowData[0], field, 0, $event)"
                  />
                  <div v-if="getFieldError(0, field)" class="field-error">{{ getFieldError(0, field) }}</div>
                </template>
              </div>
            </div>
          </div>
        </div>
      </template>

      <!-- 一对多关系 -->
      <template v-else>
        <template v-if="rowData.length === 0">
          <template v-if="disabled || readonly">
            <el-empty description="暂无行" :image-size="56" />
          </template>
          <template v-else>
            <el-empty description="暂无行" :image-size="56">
              <BuiltInActionButton v-if="canAddRow && !hasCustomToolbarPlacement" action-key="add"
                :config="actionBar" :defaults="{ ...addDefaults, icon: '' }" @click="addRow" />
            </el-empty>
          </template>
        </template>

        <div v-for="(row, index) in rowData" :key="rowKey(row)" class="relation-row">
          <div v-if="showRowHeader" class="form-row-header">
            <span class="row-title">{{ isRepeatable ? `第 ${index + 1} 行` : (config.label || '明细') }}</span>
            <BuiltInActionButton v-if="canRemoveRow" action-key="remove" :config="actionBar"
              :defaults="removeDefaults" @click="removeRow(index)" />
          </div>
          <slot
            v-if="$slots.row"
            name="row"
            :row="row"
            :index="index"
          />
          <div v-else class="form-row-body" :class="formLayoutClass">
            <div v-for="field in config.fields" :key="field.fieldKey" class="form-field-item" :class="{ 'is-multiline': isMultilineFormField(field) }" :style="getFieldItemStyle(field)">
              <label class="field-label" :class="{ required: field.isRequired }">
                <FormFieldLabel :text="field.fieldName || ''" />
                <el-tag v-if="field.isRequired" type="danger" size="small" effect="plain" class="required-tag">必填</el-tag>
              </label>
              <div class="field-control">
                <!-- 只读模式 -->
                <template v-if="!canEdit || isColumnReadonly(field)">
                  <span>{{ formatCellValue(row[field.fieldKey], field) }}</span>
                </template>
                <!-- 编辑模式 -->
                <template v-else>
                  <FormFieldRenderer
                    v-model="row[field.fieldKey]"
                    :field="field"
                    :form-data="row"
                    :context="rowScriptContext(row)"
                    mode="edit"
                    @patch-form="applyRowPatch(row, index, $event)"
                    @change="handleFieldChange(row, field, index, $event)"
                    @blur="handleFieldBlur(row, field, index, $event)"
                  />
                  <div v-if="getFieldError(index, field)" class="field-error">{{ getFieldError(index, field) }}</div>
                </template>
              </div>
            </div>
          </div>
        </div>
      </template>
    </template>

    <template v-else>
      <el-table 
        :data="rowData" 
        :row-key="rowKey"
        :border="containerAppearance.showBorder"
        stripe
        size="small"
        class="sub-form-table"
        :max-height="config.maxHeight || 400"
      >
        <template #empty>
          <el-empty description="暂无行" :image-size="56">
            <BuiltInActionButton v-if="isRepeatable && canAddRow && !hasCustomToolbarPlacement" action-key="add"
              :config="actionBar" :defaults="{ ...addDefaults, icon: '' }" @click="addRow" />
          </el-empty>
        </template>
        <el-table-column type="index" width="50" align="center" />

        <el-table-column 
          v-for="field in config.fields" 
          :key="field.fieldKey"
          :prop="field.fieldKey"
          :label="field.fieldName"
          :min-width="field.width || 120"
          :show-overflow-tooltip="isColumnReadonly(field)"
        >
          <template #default="{ row, $index }">
            <template v-if="!canEdit || isColumnReadonly(field)">
              <span>{{ formatCellValue(row[field.fieldKey], field) }}</span>
            </template>

            <template v-else>
              <FormFieldRenderer
                v-model="row[field.fieldKey]"
                :field="field"
                :form-data="row"
                :context="rowScriptContext(row)"
                mode="edit"
                @patch-form="applyRowPatch(row, $index, $event)"
                @change="handleFieldChange(row, field, $index, $event)"
                @blur="handleFieldBlur(row, field, $index, $event)"
              />
              <div v-if="getFieldError($index, field)" class="field-error">
                {{ getFieldError($index, field) }}
              </div>
            </template>
          </template>
        </el-table-column>

        <el-table-column v-if="isRepeatable && !disabled && !readonly" label="" :width="tableRemoveWidth" align="center" fixed="right">
          <template #default="{ $index }">
            <BuiltInActionButton action-key="remove" :config="actionBar" :defaults="tableRemoveDefaults"
              :disabled="!canRemoveRow" aria-label="删除子表行" title="删除子表行" @click="removeRow($index)" />
          </template>
        </el-table-column>
      </el-table>
    </template>

    <div v-if="canAddRow && hasCustomToolbarPlacement && showBottomActions" class="sub-form-actions sub-form-actions--bottom" :style="actionBarStyle">
      <BuiltInActionButton action-key="add" :config="actionBar" :defaults="addDefaults" @click="addRow" />
    </div>

    <el-alert 
      v-if="validationErrors.length > 0" 
      type="error" 
      :closable="false"
      class="validation-summary"
    >
      <template #title>
        存在 {{ validationErrors.length }} 处错误，请修正
      </template>
    </el-alert>
  </div>
</template>

<script setup>
import { ref, computed, watch, onMounted, nextTick } from 'vue'
import BuiltInActionButton from '@/components/BuiltInActionButton.vue'
import FormFieldLabel from '@flow/workflow-core/vue/FormFieldLabel.vue'
import { normalizeBuiltInActionBar, builtInActionBarStyle, builtInActionBarHasPosition, resolveBuiltInButton } from '@flow/workflow-core/builtin-button-appearance'
import FormFieldRenderer from './FormFieldRenderer.vue'
import {
  areSubFormValuesEqual,
  cloneSubFormValue
} from '@flow/workflow-core/subform-value-sync'
import { resolveFormContainerAppearance } from '@flow/workflow-core/form-container-appearance'
import { hasOneToOneSubFormContent } from '@/shared/subform-row-presence'
import { useFieldDictionaryOptions } from '@/composables/useFieldDictionaryOptions'
import { isMultilineFormField } from '@/shared/form-layout'

const props = defineProps({
  config: {
    type: Object,
    default: () => ({
      label: '明细',
      fieldKey: 'detailList',
      required: false,
      minRows: 0,
      maxRows: 100,
      fields: [],
      showSummary: false,
      summaryFields: [],
      layout: 'table',
      repeatable: false
    })
  },
  modelValue: {
    type: [Array, Object],
    default: () => []
  },
  readonly: {
    type: Boolean,
    default: false
  },
  disabled: {
    type: Boolean,
    default: false
  },
  externalFieldError: {
    type: Function,
    default: null
  }
})

const emit = defineEmits([
  'update:modelValue',
  'change',
  'validate',
  'field-change',
  'field-blur'
])

const rowData = ref([])
const dictionaryOptions = useFieldDictionaryOptions(() => props.config.fields || [])

const fieldErrors = ref({})

const canEdit = computed(() => !props.disabled && !props.readonly)

const rowKeys = new WeakMap()
let nextRowKey = 0

/** 删除或替换某行时销毁其字段组件，避免延迟完成的脚本回填到复用组件的另一行。 */
function rowKey(row) {
  if (!rowKeys.has(row)) rowKeys.set(row, ++nextRowKey)
  return rowKeys.get(row)
}

function isColumnReadonly(field) {
  return !field.isEditable || [true, 1, '1'].includes(field.isReadonly)
}

/** 旧版明细没有独立的表单宿主，字段脚本直接读写本行模型，由行监听器向父表同步。 */
function rowScriptContext(row) {
  return { getFormData: () => row, scriptFields: props.config.fields }
}

const isOneToOne = computed(() => props.config.relationType === 'ONE_TO_ONE')

const isRepeatable = computed(() => !isOneToOne.value && props.config.repeatable === true)

const containerAppearance = computed(() =>
  resolveFormContainerAppearance(
    props.config.nodeType || (isRepeatable.value ? 'REPEATER' : 'SUB_FORM'),
    props.config
  )
)

const containerAppearanceClasses = computed(() => ({
  'is-container-padded': containerAppearance.value.showPadding === true,
  'is-container-paddingless': containerAppearance.value.showPadding !== true,
  'is-container-bordered': containerAppearance.value.showBorder === true,
  'is-container-borderless': containerAppearance.value.showBorder !== true
}))

const maxRows = computed(() => isRepeatable.value ? (props.config.maxRows || 100) : 1)

const minRows = computed(() => props.config.minRows || 0)

const canAddRow = computed(() => canEdit.value && rowData.value.length < maxRows.value)

const canRemoveRow = computed(() => canEdit.value && rowData.value.length > minRows.value)

// 默认位置保留历史标题栏和空态入口；显式布局则使用独立操作栏，隐藏标题也不会影响新增。
const actionBar = computed(() => normalizeBuiltInActionBar(props.config.actionBar, ['add', 'remove']))
const hasCustomToolbarPlacement = computed(() =>
  (actionBar.value.position && actionBar.value.position !== 'DEFAULT')
  || (actionBar.value.align && actionBar.value.align !== 'DEFAULT')
)
const addDefaults = { label: '添加一行', icon: 'Plus', buttonType: 'primary', size: 'small' }
const removeDefaults = { label: '删除', icon: 'Delete', buttonType: 'danger', buttonAppearance: 'TEXT', size: 'small' }
const actionBarStyle = computed(() => builtInActionBarStyle(actionBar.value, 'LEFT', 8))
const showTopActions = computed(() => builtInActionBarHasPosition(actionBar.value, 'TOP'))
const showBottomActions = computed(() => builtInActionBarHasPosition(actionBar.value, 'BOTTOM'))
const tableRemoveDefaults = computed(() => {
  const button = resolveBuiltInButton(actionBar.value, 'remove', removeDefaults)
  // 表格历史入口只显示图标；清空图标时补回动作名，避免普通/圆形回退后出现空白按钮。
  return { ...removeDefaults, label: button.icon ? '' : '删除' }
})
const tableRemoveWidth = computed(() => {
  const button = resolveBuiltInButton(actionBar.value, 'remove', tableRemoveDefaults.value)
  // 历史纯图标操作列仍为 64px；自定义文案需要额外宽度，避免被固定操作列裁切。
  return Math.max(64, Math.min(640, (button.label?.length || 0) * 14 + 48))
})

const showSummary = computed(() => {
  return props.config.showSummary && props.config.summaryFields?.length > 0
})

const showHeader = computed(() => {
  if (isOneToOne.value) return false
  // 新增移出标题栏后，不保留没有标题、汇总或必填提示的空白栏。
  if (hasCustomToolbarPlacement.value) {
    return props.config.showHeaderTitle !== false || props.config.required || showSummary.value
  }
  return isRepeatable.value || showSummary.value || canAddRow.value
})

const showRowHeader = computed(() => {
  if (isOneToOne.value) return false
  if (!canRemoveRow.value) return false
  // 即使仅剩一行，只要未达到 minRows，也必须允许用户移除该行。
  // 否则可选的一对多关系无法从“一行”恢复为“零行”。
  if (isRepeatable.value) return true
  return !props.config.required
})

const summaryData = ref({})

const validationErrors = computed(() => {
  return Object.values(fieldErrors.value).filter(e => e)
})

const formLayoutClass = computed(() => {
  const type = props.config.layoutType
  if (type && type !== 'vertical') return `form-layout-${type}`
  return 'form-layout-vertical'
})

function outputValue() {
  if (!isOneToOne.value) return rowData.value
  const row = rowData.value[0]
  return hasOneToOneSubFormContent(row, props.config.fields) ? row : null
}

function resetRowData(newVal) {
  const normalized = Array.isArray(newVal)
    ? newVal
    : (newVal && typeof newVal === 'object' ? [newVal] : [])
  const comparable = isOneToOne.value
    ? (hasOneToOneSubFormContent(normalized[0], props.config.fields) ? normalized[0] : null)
    : normalized
  if (areSubFormValuesEqual(outputValue(), comparable)) {
    ensureMinRows()
    return
  }
  rowData.value = cloneSubFormValue(normalized)
  ensureMinRows()
}

watch(() => props.modelValue, (newVal) => {
  resetRowData(newVal)
}, { immediate: true, deep: true })

watch(() => [props.config.fields, props.config.fields?.length], ensureMinRows, { immediate: true })

watch(rowData, (newVal) => {
  const value = cloneSubFormValue(outputValue())
  if (areSubFormValuesEqual(value, props.modelValue)) {
    calculateSummary()
    return
  }
  emit('update:modelValue', value)
  emit('change', value)
  calculateSummary()
}, { deep: true })

onMounted(() => {
  nextTick(() => {
    ensureMinRows()
  })
})

function ensureMinRows() {
  if (!props.config.fields?.length) return
  // 必填关系要求用户明确添加子记录；自动补空白行会让“零条”提交伪装成一条空记录。
  if (props.config.autoAddMinRows === false) return
  if (isOneToOne.value) {
    // 可选一对一也只能由用户显式添加。预填的空白对象会被聚合保存
    // 当作真实子记录写入，造成“未填写”却多出一条只有外键的子数据。
    return
  }
  if (!canEdit.value) return
  const targetRows = Math.min(minRows.value, maxRows.value)
  while (rowData.value.length < targetRows) {
    appendBlankRow()
  }
}

// 计算汇总
function calculateSummary() {
  if (!showSummary.value) return
  
  const result = {}
  props.config.summaryFields.forEach(fieldKey => {
    const field = props.config.fields.find(f => f.fieldKey === fieldKey)
    if (!field) return
    
    const sum = rowData.value.reduce((acc, row) => {
      const val = parseFloat(row[fieldKey]) || 0
      return acc + val
    }, 0)
    
    result[fieldKey] = {
      label: field.fieldName,
      value: formatNumber(sum, field.precision || 2)
    }
  })
  
  summaryData.value = result
}

// 格式化数字
function formatNumber(num, precision) {
  return num.toFixed(precision)
}

function getFieldItemStyle(field) {
  if (props.config.layoutType === 'grid') {
    const span = field.gridSpan || 24
    return {
      width: `${(span / 24) * 100}%`,
      flex: `0 0 ${(span / 24) * 100}%`
    }
  }
  if (props.config.layoutType === 'horizontal') {
    return {
      width: 'calc(50% - 10px)',
      flex: '0 0 calc(50% - 10px)'
    }
  }
  return {}
}

// 格式化单元格显示
function formatCellValue(value, field) {
  if (value == null || value === '') return '-'
  
  if (field.fieldType === 'NUMBER' || field.fieldType === 'number') {
    return formatNumber(value, field.precision || 2)
  }
  
  if (field.fieldType === 'SELECT' || field.fieldType === 'select') {
    const options = getFieldOptions(field)
    const option = options.find(o => o.value === value)
    return option?.label || value
  }
  
  if (field.fieldType === 'MULTI_SELECT' || field.fieldType === 'select_multiple') {
    const options = getFieldOptions(field)
    if (Array.isArray(value)) {
      const labels = value.map(v => {
        const option = options.find(o => o.value === v)
        return option?.label || v
      })
      return labels.join(', ') || '-'
    }
    const option = options.find(o => o.value === value)
    return option?.label || value || '-'
  }
  
  return value
}

// 只读子表同样使用数据字典名称；没有绑定时保留原始值，不解析历史字段选项。
function getFieldOptions(field) {
  return field.runtimeOptions ?? dictionaryOptions.value[field.dictType] ?? []
}

// 添加行
function addRow() {
  if (rowData.value.length >= maxRows.value) {
    return
  }
  appendBlankRow()
}

function appendBlankRow() {
  const newRow = {}
  props.config.fields.forEach(field => {
    // 支持显式关闭默认值，为公式和接口来源保留空字段，交给行初始化处理。
    const usesFixedValue = !field.defaultValueMode || ['fixed', 'inherit'].includes(field.defaultValueMode)
    if (usesFixedValue && field.defaultValue != null) {
      newRow[field.fieldKey] = field.defaultValue
    } else {
      newRow[field.fieldKey] = ''
    }
  })
  
  rowData.value.push(newRow)
}

// 删除行
function removeRow(index) {
  if (rowData.value.length <= minRows.value) {
    return
  }
  
  rowData.value.splice(index, 1)
  clearRowErrors(index)
}

// 数字变化处理
function handleNumberChange(row, field, index) {
  if (props.config.summaryFields?.includes(field.fieldKey)) {
    calculateSummary()
  }
}

// 字段校验
function validateField(row, field, index) {
  const key = `${index}_${field.fieldKey}`
  let error = null
  
  const value = row[field.fieldKey]
  
  if (field.required && (value == null || value === '')) {
    error = `${field.fieldName}不能为空`
  }
  
  if ((field.fieldType === 'NUMBER' || field.fieldType === 'number') && value != null) {
    const num = parseFloat(value)
    if (field.min != null && num < field.min) {
      error = `${field.fieldName}不能小于${field.min}`
    }
    if (field.max != null && num > field.max) {
      error = `${field.fieldName}不能大于${field.max}`
    }
  }
  
  if (error) {
    fieldErrors.value[key] = error
  } else {
    delete fieldErrors.value[key]
  }
  
  return !error
}

/** 组件补丁可回填本行只读列，先合并数据，再逐列通知宿主。 */
function applyRowPatch(row, index, patch) {
  if (!canEdit.value || !patch || typeof patch !== 'object' || Array.isArray(patch)) return
  const changes = Object.entries(patch).flatMap(([key, value]) => {
    if (['__proto__', 'constructor', 'prototype'].includes(key)) return []
    const field = props.config.fields.find(item => (item.fieldKey || item.fieldCode) === key)
    return field && !field.isDisplayOnly ? [{ field, key, value }] : []
  })
  for (const { key, value } of changes) row[key] = value
  for (const { field, value } of changes) handleFieldChange(row, field, index, value)
}

/** 唯一预检需要子表发布身份，由宿主子表处理字段变化。 */
function handleFieldChange(row, field, index, event) {
  emit('field-change', { row, field, index, event })
}

function handleFieldBlur(row, field, index, event) {
  validateField(row, field, index)
  emit('field-blur', { row, field, index, event })
}

// 获取字段错误
function getFieldError(index, field) {
  const fieldKey = field?.fieldKey || field?.fieldCode || field?.id || ''
  const localError = fieldErrors.value[`${index}_${fieldKey}`]
  if (localError || !props.externalFieldError) return localError
  return props.externalFieldError(index, field) || ''
}

// 清除行错误
function clearRowErrors(index) {
  Object.keys(fieldErrors.value).forEach(key => {
    if (key.startsWith(`${index}_`)) {
      delete fieldErrors.value[key]
    }
  })
}

// 校验整个子表单
function validate() {
  let isValid = true
  
  rowData.value.forEach((row, index) => {
    props.config.fields.forEach(field => {
      if (field.isEditable !== false) {
        const valid = validateField(row, field, index)
        if (!valid) isValid = false
      }
    })
  })
  
  if (rowData.value.length < minRows.value) {
    isValid = false
  }
  
  emit('validate', isValid)
  return isValid
}

// 暴露方法
defineExpose({
  validate,
  getData: () => rowData.value
})
</script>

<style scoped>
.sub-form-renderer {
  width: 100%;
}

.sub-form-header {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 10px;
  padding-bottom: 8px;
  border-bottom: 1px solid #ebeef5;
}

.sub-form-renderer.is-container-paddingless .sub-form-header {
  padding-bottom: 0;
}

.sub-form-renderer.is-container-borderless .sub-form-header {
  border-bottom-color: transparent;
}

.sub-form-title {
  font-weight: 500;
  font-size: 14px;
}

.sub-form-summary {
  flex: 1;
  font-size: 12px;
  color: #606266;
}

.summary-item {
  margin-left: 15px;
  color: #409eff;
  font-weight: 500;
}

.sub-form-actions {
  display: flex;
  flex-wrap: wrap;
  margin-bottom: 10px;
}

.sub-form-actions--bottom {
  margin-top: 10px;
  margin-bottom: 0;
}

.sub-form-table {
  width: 100%;
}

.field-error {
  color: #f56c6c;
  font-size: 12px;
  margin-top: 4px;
}

.validation-summary {
  margin-top: 10px;
}

.relation-row {
  padding: 0;
  border-top: 0 solid #ebeef5;
}

.sub-form-renderer.is-container-padded .relation-row:not(.one-to-one-form) {
  padding: 12px 0;
}

.sub-form-renderer.is-container-bordered .relation-row:not(.one-to-one-form) {
  border-top-width: 1px;
}

.one-to-one-form {
  padding: 0;
  border-top: none;
}

.one-to-one-form:first-of-type {
  padding-top: 0;
}

.form-row-header {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 10px;
}

.row-title {
  font-weight: 500;
  font-size: 14px;
  color: #303133;
}

.form-field-item {
  margin-bottom: 12px;
}

.field-label {
  display: flex;
  align-items: baseline;
  margin-bottom: 5px;
  font-size: 13px;
  color: #606266;
  line-height: 1.4;
}

.field-label.required {
  font-weight: 500;
}

.required-tag {
  flex: none;
  margin-left: 4px;
  font-size: 10px;
  height: 18px;
  line-height: 16px;
}

.field-control {
  width: 100%;
}

.form-row-body.form-layout-horizontal,
.form-row-body.form-layout-grid {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 0;
}

.form-row-body.form-layout-horizontal .form-field-item,
.form-row-body.form-layout-grid .form-field-item {
  display: flex;
  align-items: center;
  box-sizing: border-box;
  padding: 0 8px;
  margin-bottom: 8px;
}

.form-row-body:is(.form-layout-horizontal, .form-layout-grid) .form-field-item.is-multiline {
  align-items: flex-start;
}

.form-row-body.form-layout-horizontal .field-label,
.form-row-body.form-layout-grid .field-label {
  width: 120px;
  justify-content: flex-end;
  text-align: right;
  padding-right: 12px;
  flex-shrink: 0;
  margin-bottom: 0;
}

.form-row-body.form-layout-horizontal .field-control,
.form-row-body.form-layout-grid .field-control {
  flex: 1;
  min-width: 0;
}

:deep(.el-table__body-wrapper) {
  overflow-x: auto;
}

</style>
