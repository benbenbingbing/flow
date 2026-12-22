/**
 * 带字段联动功能的表单渲染组件
 * 支持显隐控制、值联动、选项联动、计算字段
 */

<template>
  <div
    ref="previewRoot"
    class="linkage-form-preview"
    :class="form?.layoutType"
    :style="previewStyle"
  >
    <div class="preview-header" v-if="showHeader">
      <h3>{{ form?.formName }}</h3>
    </div>
    
    <el-alert v-if="customSubmissionError" :title="customSubmissionError" type="error" :closable="false" show-icon />
    <el-alert v-if="missingCustomForm" :title="missingCustomFormMessage" type="error" :closable="false" show-icon />
    <template v-else-if="form?.customComponent">
      <el-alert
        v-if="approvalRequiredError || firstCrossFieldError || firstUniqueError"
        :title="approvalRequiredError || firstCrossFieldError || firstUniqueError"
        type="error"
        :closable="false"
        show-icon
        class="custom-form-unique-error"
      />
      <el-config-provider :size="componentSize">
        <component
          ref="customFormRef"
          :is="getCustomFormComponent(form.customComponent, form.customComponentVersion || undefined)"
          :form="form"
          :modelValue="formData"
          @update:modelValue="handleCustomFormUpdate"
          :readonly="readonly"
          :fields="processedFields"
          :linkageState="fieldLinkageState"
          :mode="mode"
          :config="formViewConfig.customComponentProps || {}"
          :context="runtimeContext"
          :entity-code="entityCode"
          :entity-definition="entityDefinition"
          :entity-fields="entityFields"
          :data-source-runtime="dataSourceRuntime"
          :form-action-slots="customFormActionSlots"
          @form-action="triggerCustomFormAction"
        />
      </el-config-provider>
    </template>
    <FormNodeRenderer
      v-else-if="hasNodeTree"
      ref="nodeFormRef"
      :nodes="form.nodes"
      :fields="processedFields"
      :model-value="formData"
      :linkage-state="fieldLinkageState"
      :readonly="readonly"
      :mode="mode"
      :context="runtimeContext"
      :data-source-runtime="dataSourceRuntime"
      :label-width="labelWidth"
      :label-position="labelPosition"
      :label-overflow="labelOverflow"
      :component-size="componentSize"
      :layout-type="form?.layoutType || 'vertical'"
      :root-parent-id="nodeRootParentId"
      :excluded-node-ids="excludedNodeIds"
      :cross-field-errors="crossFieldErrors"
      @update:model-value="handleCustomFormUpdate"
    >
      <template
        v-for="slotKey in actionSlotKeys"
        :key="slotKey"
        #[`action-${slotKey}`]
      >
        <FormActionBar
          :actions="slotFormActions(currentFormActions, slotKey)"
          :loading-key="actionLoadingKey"
          inline
          @action="$emit('form-action', $event)"
        />
      </template>
    </FormNodeRenderer>
    <el-form
      v-else
      ref="formRef"
      :model="formData"
      :label-width="labelWidth"
      :label-position="labelPosition"
      :size="componentSize"
      class="preview-form"
    >
      <div
        v-for="field in processedFields"
        :key="field.id"
        class="preview-field-wrapper"
        :class="{ 'section-preview': isSectionField(field) }"
        :style="isSectionField(field) ? { width: '100%' } : getFieldStyle(field)"
        v-show="linkageState.visibility[getFieldKey(field)] !== false"
      >
        <template v-if="isSectionField(field)">
          <SectionField :field="field" />
        </template>
        <ConfiguredFormFieldItem
          v-else
          :field="field"
          :label="isSubFormLayoutField(field) ? undefined : (field.fieldLabel || field.fieldName)"
          :label-width="isSubFormLayoutField(field) ? '0px' : undefined"
          :prop="getFieldKey(field)"
          :rules="getFieldRules(field)"
          :error="uniqueErrorFor(field)"
          :show-message="!crossValidation.errorFor(field)"
          :class="{ 'is-error': Boolean(crossValidation.errorFor(field)) }"
          :required="isFieldRequired(field)"
        >
          <FormFieldRendererLinkage
            :ref="instance => setFieldRendererRef(field, instance)"
            :field="field"
            :form-data="formData"
            :linkage-state="linkageState"
            :readonly="readonly"
            :mode="mode"
            @patch-form="applyFieldPatch"
            v-model="formData[getFieldKey(field)]"
            @update:model-value="crossValidation.touch(getFieldKey(field))"
            :disabled="isFieldDisabled(field)"
            :options="linkageState.options[getFieldKey(field)] || field.options"
            :context="{ ...runtimeContext, field }"
            :data-source-runtime="dataSourceRuntime"
            :attachment-item-required-state="attachmentItemRequiredState(field)"
          />
          <!-- 独立保留跨字段提示，避免 Element FormItem 的失焦校验覆盖外部错误状态。 -->
          <div v-if="crossValidation.errorFor(field)" class="el-form-item__error" role="alert">
            {{ crossValidation.errorFor(field) }}
          </div>
        </ConfiguredFormFieldItem>
      </div>
    </el-form>

    <template v-for="item in ownerRelatedContents" :key="item.id || item.compositionKey">
      <RelationContentDesignPreview v-if="designPreview" :composition="item" />
      <RelatedContentRuntime
        v-else
        :composition="item"
        owner-type="FORM"
        :owner-id="form.id"


        :source-record-id="sourceRecordId"
        :source-data="formData"
        :source-parameters="runtimeContext.params || runtimeContext.parameters || {}"
        :source-context-values="formRuleContext(form, mode, readonly, runtimeContext).contextValues"
        :mode="mode"
        :composition-context="runtimeCompositionContext"
        :config-hash="runtimeConfigHash"
        :runtime-context="runtimeContext"
      />
    </template>

    <template v-for="item in tabRelatedContents" :key="`tab-${item.id || item.compositionKey}`">
      <RelationContentDesignPreview v-if="designPreview" :composition="item" />
      <RelatedContentRuntime
        v-else
        :composition="item"
        owner-type="FORM"
        :owner-id="form.id"


        :source-record-id="sourceRecordId"
        :source-data="formData"
        :source-parameters="runtimeContext.params || runtimeContext.parameters || {}"
        :source-context-values="formRuleContext(form, mode, readonly, runtimeContext).contextValues"
        :mode="mode"
        :composition-context="runtimeCompositionContext"
        :config-hash="runtimeConfigHash"
        :runtime-context="runtimeContext"
      />
    </template>
  </div>
</template>

<script setup>
import { isApprovalRequiredField, projectRuntimeFields, runtimeFieldState, validateRuntimeFields } from '@flow/workflow-core/form-runtime/formModel'
import { createFormNodeVisibility } from '@flow/workflow-core/form-runtime/nodeProjection'
import { isSubFormLayoutField, resolveFormLabelPosition, resolveFormLabelWidth } from '@/shared/form-layout'

import { ref, computed, watch, onMounted, nextTick, provide, defineAsyncComponent } from 'vue'
import FormFieldRendererLinkage from './FormFieldRendererLinkage.vue'
import ConfiguredFormFieldItem from './ConfiguredFormFieldItem.vue'
import FormNodeRenderer from './FormNodeRenderer.vue'
import FormActionBar from './FormActionBar.vue'
import RelatedContentRuntime from './related-content/RelatedContentRuntime.vue'
import { formRelatedContentsAt } from '@/shared/form-related-content'
import SectionField from '../../../packages/workflow-extensions/src/extensions/platform/fields/section/pc/SectionField.vue'
import LinkageEngine, { applyInitialFormulaDefaults, formRuleContext } from '@flow/workflow-core/utils/linkageEngine'
import { useFormCrossFieldValidation } from '@flow/workflow-core/vue/useFormCrossFieldValidation'
import { useFormCustomValidation } from '@flow/workflow-core/vue/useFormCustomValidation'
import { useFieldDictionaryOptions } from '@/composables/useFieldDictionaryOptions'
import { CROSS_FIELD_ERROR_CODE } from '@flow/workflow-core/form-cross-field-validation'
import { getCustomFormComponent, hasCustomFormComponent } from '@/extensions/core/registries/customComponentRegistry.js'
import { scrollToFormValidationError } from '@/shared/form-validation-scroll'
import { applyRuntimeFieldDefaults, auditUserReferenceProps, buildRuntimeFieldRules, getFieldKey, getFormDataSourceBindings } from '@flow/workflow-core/form-runtime'
import {
  createCustomFormActionSlotContract,
  formActionsForOwner,
  slotFormActions
} from '@flow/workflow-core/form-actions'
import { precheckFormField, precheckFormFieldUnique } from '@/api/entityForm'
import {
  createFormUniquePrecheckController,
  filterFormUniquenessFieldsForNodeScope,
  resolveFormFieldUniqueness,
  resolveFormUniqueRuntimeIdentity
} from '@flow/workflow-core/form-field-uniqueness'
import {
  appendFormUniqueBlurRule,
  createFormUniquePrecheckRuntime,
  FORM_UNIQUE_PRECHECK_CONTEXT_KEY
} from '@flow/workflow-core/form-runtime/uniquePrecheckContext'
import {
  FORM_LABEL_OVERFLOW_KEY,
  isFieldReadonlyForMode,
  isFieldVisibleForMode,
  resolveFormComponentSize,
  resolveFormLabelOverflow,
  safeParseConfig
} from '@flow/workflow-core/config-runtime'

const RelationContentDesignPreview = defineAsyncComponent(() => import('./form-designer/RelationContentDesignPreview.vue'))

const props = defineProps({
  // 设计器草稿仅展示目标布局；业务页面仍要求有效发布版本和记录上下文。
  designPreview: Boolean,
  form: {
    type: Object,
    required: true
  },
  modelValue: {
    type: Object,
    default: () => ({})
  },
  readonly: {
    type: Boolean,
    default: false
  },
  mode: {
    type: String,
    default: 'view'
  },
  approvalRequiredFieldCodes: {
    type: Array,
    default: () => []
  },
  showHeader: {
    type: Boolean,
    default: true
  },
  height: {
    type: String,
    default: '70vh'
  },
  entityCode: {
    type: String,
    default: ''
  },
  entityDefinition: {
    type: Object,
    default: null
  },
  entityFields: {
    type: Array,
    default: () => []
  },
  context: {
    type: Object,
    default: () => ({})
  },
  dataSourceRuntime: {
    type: Object,
    default: null
  },
  formActions: {
    type: Array,
    default: () => []
  },
  actionLoadingKey: {
    type: String,
    default: ''
  },
  nodeRootParentId: {
    type: [String, Number],
    default: ''
  },
  excludedNodeIds: {
    type: Array,
    default: () => []
  }
})

const emit = defineEmits(['update:modelValue', 'form-action'])
const dictionaryOptions = useFieldDictionaryOptions(() =>
  [...(props.form?.fields || []), ...props.entityFields].filter(field => field.runtimeOptions == null)
)
const formViewConfig = computed(() => safeParseConfig(props.form?.viewConfig))
const componentSize = computed(() => resolveFormComponentSize(formViewConfig.value))
const labelOverflow = computed(() => resolveFormLabelOverflow(formViewConfig.value))
provide(FORM_LABEL_OVERFLOW_KEY, labelOverflow)

// auto 表示随内容自然增高，由外层已有滚动容器统一滚动，避免嵌套出两条纵向滚动条。
const previewStyle = computed(() => {
  if (!props.height || props.height === 'auto') return {}
  return {
    height: props.height,
    overflowY: 'auto'
  }
})

// 自定义表单组件数据更新回调
function handleCustomFormUpdate(val) {
  crossValidation.touchChanged(formData.value, val)
  customValidation.touchChanged(formData.value, val)
  formData.value = { ...val }
  emit('update:modelValue', formData.value)
}

/**
 * 字段组件产生的回填补丁继续经过表单既有联动与校验链。
 */
function applyFieldPatch(patch) {
  if (!patch || typeof patch !== 'object' || Array.isArray(patch)) return
  formData.value = {
    ...formData.value,
    ...patch
  }
}

const formRef = ref(null)
const previewRoot = ref(null)
let validationFieldCode = ''
const approvalRequiredError = ref('')
const customFormRef = ref(null)
// 已发布表单的整表校验由扩展负责，缺失时不可用普通节点树替代。
const missingCustomForm = computed(() => Boolean(props.form?.customComponent
  && !hasCustomFormComponent(props.form.customComponent, props.form.customComponentVersion || undefined)))
const missingCustomFormMessage = computed(() => `表单扩展 ${props.form?.customComponent} 未安装或当前版本不可用，请联系管理员启用对应业务模块。`)
const nodeFormRef = ref(null)
const fieldRendererRefs = ref({})
const formData = ref(props.modelValue || {})
const customValidation = useFormCustomValidation({
  requestPrecheck: precheckFormField,
  getDesignPreview: () => props.designPreview,
  onComparisonBlur: field => crossValidation.blur(field),
  getForm: () => props.form, getRecord: () => formData.value,
  getEntityFields: () => props.entityFields, getMode: () => props.mode,
  getReadonly: () => props.readonly, getContext: () => props.context,
  getEntityCode: () => props.entityCode || props.entityDefinition?.entityCode,
  getRootParentId: () => props.nodeRootParentId, getExcludedNodeIds: () => props.excludedNodeIds
})
// 字段错误由各输入框展示；顶部仅保留无法归属字段的提交状态提示。
const { firstError: firstCustomValidationError, submissionError: customSubmissionError } = customValidation
const crossValidation = useFormCrossFieldValidation({
  getForm: () => props.form,
  getRecord: () => formData.value,
  getEntityFields: () => props.entityFields,
  getMode: () => props.mode,
  getReadonly: () => props.readonly,
  getContext: () => props.context,
  getRootParentId: () => props.nodeRootParentId,
  getExcludedNodeIds: () => props.excludedNodeIds
})
const { errors: crossFieldErrors, firstError: firstCrossFieldError } = crossValidation
const linkageState = ref({
  visibility: {},
  disabled: {},
  required: {},
  attachmentItemRequired: {},
  options: {}
})
const hasNodeTree = computed(() => Array.isArray(props.form?.nodes) && props.form.nodes.length > 0)
const actionSlotKeys = computed(() =>
  (props.form?.nodes || [])
    .filter(node => String(node?.nodeType || '').toUpperCase() === 'ACTION_SLOT')
    .map(node => node.nodeKey)
    .filter(Boolean)
)
const currentFormActions = computed(() => {
  return formActionsForOwner(props.formActions, props.form)
})
const customFormActionSlots = computed(() =>
  createCustomFormActionSlotContract(
    currentFormActions.value,
    action => emit('form-action', action)
  )
)

function triggerCustomFormAction(actionOrKey) {
  return customFormActionSlots.value.trigger(actionOrKey)
}
const runtimeContext = computed(() => ({
  ...props.context,
  // 每个表单自行决定是否只预览布局，不能把设计态标记传染给嵌套目标表单。
  formDesignPreview: props.designPreview,
  getFormData: () => formData.value,
  setFormFieldValue: handleFieldChange,
  scriptFields: projectRuntimeFields(props.form, props.entityFields, { rootParentId: props.nodeRootParentId }).fields,
  rootParentId: props.nodeRootParentId,
  mode: props.mode,
  form: props.form,
  readonly: props.readonly,
  entityCode: props.entityCode,
  entityDefinition: props.entityDefinition,
  formUniqueErrors: uniqueErrors.value,
  formUniqueness: formUniquenessRuntime,
  formCustomValidation: customValidation.runtime
}))

const configHash = computed(() =>
  props.form?.configHash
  || ''
)
const sourceRecordId = computed(() => String(
  props.context?.record?.id
  || props.context?.recordId
  || ''
))
const runtimeCompositionContext = computed(() => (
  props.context?.compositionContext || ''
))
const runtimeConfigHash = computed(() => String(
  props.form?.configHash
  || props.context?.configHash
  || ''
))
const ownerRelatedContents = computed(() =>
  !props.nodeRootParentId
    && (props.designPreview || Boolean(configHash.value))
    ? formRelatedContentsAt(props.form?.viewCompositions, null, { preview: props.designPreview })
    : []
)

// 弹窗按页签拆分时（nodeRootParentId 指向 TAB 节点）只渲染页签的子节点，
// TAB 容器节点自身不会实例化，其锚定的关联内容需要在这里补齐；
// 整体渲染路径走 FormNodeRuntimeItem 的 TAB 分支，不会与此处重复。
const tabRelatedContents = computed(() => {
  if (!props.nodeRootParentId) return []
  if (!props.designPreview
      && !configHash.value) return []
  const tabNode = (props.form?.nodes || [])
    .find(node => String(node?.id || '') === String(props.nodeRootParentId))
  if (!tabNode || !createFormNodeVisibility(props.form?.nodes || [], { data: formData.value, mode: props.mode, context: runtimeContext.value })(tabNode)) return []
  return formRelatedContentsAt(
    props.form?.viewCompositions, tabNode, { preview: props.designPreview })
})

// 判断是否为 Tab 模式的子表单
function isSectionField(field) {
  return (field?.fieldType || '').toUpperCase() === 'SECTION' ||
    (field?.componentType || '').toLowerCase() === 'section'
}

// 同步外部数据（只在引用变化时同步，避免与内部 watcher 循环）
watch(() => props.modelValue, (val) => {
  if (val === formData.value) return
  formData.value = val || {}
  updateLinkageState()
})

// 同步内部数据到外部，并触发联动更新
watch(formData, (val) => {
  emit('update:modelValue', val)
  updateLinkageState()
  applyLinkageValues()
  applyCalculatedValues()
}, { deep: true })

// 处理后的字段列表（过滤掉隐藏的）
const processedFields = computed(() => {
  const fields = props.form?.fields || []
  return [...fields]
    .map(field => {
      const entityField = props.entityFields.find(item =>
        String(item?.id || '') === String(field?.fieldId || field?.id || '')
          || item?.fieldCode === field?.fieldCode
      )
      const dictType = field.dictType || entityField?.dictType
      const node = (props.form?.nodes || []).find(node =>
        node.bindingRef === field.fieldCode || String(node.bindingRef) === String(field.fieldId || field.id))
      const hasDynamicOptions = getFormDataSourceBindings(node || field, 'FIELD_OPTIONS').length > 0
      // 发布快照可能仍留有 options；只接受宿主本次解析结果或当前数据字典查询结果。
      // 节点动态绑定优先；预加载完成前不能用数据字典候选阻止组件加载该绑定。
      const options = hasDynamicOptions && field.runtimeOptionsSource !== 'DATA_SOURCE'
        ? undefined
        : field.runtimeOptions ?? entityField?.runtimeOptions ?? dictionaryOptions.value[dictType]
      return {
        ...(entityField || {}),
        ...field,
        ...auditUserReferenceProps(entityField),
        dictType,
        options,
        runtimeOptions: options,
        isRequired: entityField?.isRequired === true
          || entityField?.isRequired === 1
          || field?.isRequired === true
          || field?.isRequired === 1
          ? 1
          : 0,
        fileItems: field?.fileItems?.length
          ? field.fileItems
          : (entityField?.fileItems || []),
        entityFileItems: entityField?.fileItems || []
      }
    })
    .filter(field => isFieldVisibleForMode(field, props.mode))
    .sort((a, b) => (a.sortOrder || 0) - (b.sortOrder || 0))
})

const nodeVisibility = computed(() => createFormNodeVisibility(props.form?.nodes || [], {
  data: formData.value, mode: props.mode, context: runtimeContext.value, rootParentId: props.nodeRootParentId
}))
const visibleValidationFields = computed(() => processedFields.value.filter(field => {
  const node = (props.form?.nodes || []).find(node => String(node.id) === String(field.id) || node.bindingRef === field.fieldCode)
  return !node || nodeVisibility.value(node)
}))
const uniquePrecheckFields = computed(() =>
  hasNodeTree.value
    ? filterFormUniquenessFieldsForNodeScope(
        visibleValidationFields.value,
        props.form?.nodes || [],
        {
          rootParentId: props.nodeRootParentId,
          excludedNodeIds: props.excludedNodeIds
        }
      )
    : processedFields.value
)

const uniqueErrors = ref({})
const firstUniqueError = computed(() =>
  Object.values(uniqueErrors.value)[0] || ''
)
const firstUniqueErrorFieldCode = computed(() =>
  Object.keys(uniqueErrors.value)[0] || ''
)
const uniquePrecheckController = createFormUniquePrecheckController({
  request: precheckFormFieldUnique,
  getIdentity: () => resolveFormUniqueRuntimeIdentity(
    props.form,
    props.context
  ),
  onErrorsChange: errors => {
    uniqueErrors.value = errors
  }
})
const uniquePrecheckContext = {
  resolveRule: resolveFormFieldUniqueness,
  check: (field, reason) => uniquePrecheckController.check(
    field,
    formData.value,
    { reason }
  ),
  errorFor: fieldCode => uniqueErrors.value[String(fieldCode || '')] || ''
}
provide(FORM_UNIQUE_PRECHECK_CONTEXT_KEY, uniquePrecheckContext)
const formUniquenessRuntime = createFormUniquePrecheckRuntime({
  controller: uniquePrecheckController,
  getFields: () => uniquePrecheckFields.value,
  getRecord: () => formData.value,
  getErrors: () => uniqueErrors.value
})

watch(
  formData,
  record => {
    uniquePrecheckController.handleRecordChange(
      uniquePrecheckFields.value,
      record || {}
    )
  },
  { deep: true, immediate: true }
)

watch(
  () => [
    props.form?.id,
    props.form?.configHash,
    props.form?.configHash,
    props.context?.record?.id || props.context?.recordId,
    props.context?.initializationKey
  ],
  () => uniquePrecheckController.reset(formData.value)
)

// 与设计器共用标签设置；缺少新配置的历史表单继续使用原来的位置。
const labelPosition = computed(() => resolveFormLabelPosition(props.form))
const labelWidth = computed(() => resolveFormLabelWidth(props.form))

// 获取字段样式
function getFieldStyle(field) {
  if (props.form?.layoutType === 'grid') {
    const span = field.gridSpan || 24
    return {
      width: `${(span / 24) * 100}%`,
      flex: `0 0 ${(span / 24) * 100}%`,
      padding: '8px',
      boxSizing: 'border-box'
    }
  }
  if (props.form?.layoutType === 'horizontal') {
    return {
      width: 'calc(50% - 10px)',
      flex: '0 0 calc(50% - 10px)'
    }
  }
  // vertical
  return {
    width: '100%',
    padding: '4px 0'
  }
}

// 判断字段是否禁用（实体引用字段不受 isReadonly 影响，需保持可交互以选择数据）
function isFieldDisabled(field) {
  const fieldKey = getFieldKey(field)
  if (linkageState.value.disabled[fieldKey]) return true
  return isFieldReadonlyForMode(field, props.mode, props.readonly)
}

// 判断字段是否必填（联动状态优先，未配置时回退到字段本身的 isRequired）
function isFieldRequired(field) {
  const fieldKey = getFieldKey(field)
  if (fieldLinkageState.value.required[fieldKey] !== undefined) {
    return Boolean(fieldLinkageState.value.required[fieldKey])
  }
  return Boolean(field.isRequired)
}

// 只为当前页签内可填写的字段合并审批项规则，保留隐藏容器和子表的作用域边界。
const approvalFieldScope = computed(() => ({
  form: props.form,
  record: formData.value,
  mode: props.mode,
  readonly: props.readonly,
  context: runtimeContext.value,
  rootParentId: props.nodeRootParentId,
  excludedNodeIds: props.excludedNodeIds,
  approvalRequiredFieldCodes: props.approvalRequiredFieldCodes
}))
const approvalFieldProjection = computed(() => projectRuntimeFields(
  { ...props.form, fields: processedFields.value }, [], { rootParentId: props.nodeRootParentId }
).fields)
const approvalRequiredFields = computed(() => {
  if (props.mode !== 'approve' || props.readonly || !props.approvalRequiredFieldCodes.length) return []
  const scope = approvalFieldScope.value
  return approvalFieldProjection.value.filter(field => props.approvalRequiredFieldCodes.includes(field.fieldCode)
    && isApprovalRequiredField(field, scope, runtimeFieldState(field, scope, linkageState.value)))
})
const fieldLinkageState = computed(() => {
  if (!approvalRequiredFields.value.length) return linkageState.value
  return {
    ...linkageState.value,
    required: {
      ...linkageState.value.required,
      ...Object.fromEntries(approvalRequiredFields.value.map(field => [field.fieldCode, true]))
    }
  }
})
watch(() => approvalRequiredFields.value.map(field => field.fieldCode), (codes, previous) => {
  const removed = previous.filter(code => !codes.includes(code))
  if (!removed.length) return
  formRef.value?.clearValidate(removed)
  nodeFormRef.value?.clearValidate(removed)
  approvalRequiredError.value = ''
})

// 获取字段验证规则
function getFieldRules(field) {
  const fieldKey = getFieldKey(field)
  const rules = buildRuntimeFieldRules(
    field,
    isFieldRequired(field),
    field.fieldLabel || field.fieldName,
    linkageState.value.attachmentItemRequired?.[fieldKey] || {}
  )
  appendFormUniqueBlurRule(rules, field, uniquePrecheckContext)
  // 所有可编辑字段都收集组件校验；业务模块缺失时 renderer 的 false 不能被整表校验忽略。
  if (!field.isDisplayOnly && !isFieldDisabled(field)) {
    rules.push({
      validator: (_rule, _value, callback) => {
        const renderer = fieldRendererRefs.value[fieldKey]
        Promise.resolve(renderer?.validate?.()).then(valid => {
          if (valid === false) {
            callback(new Error(
              `${field.fieldLabel || field.fieldName || '字段'}组件不可用或存在未通过校验的数据`
            ))
          } else {
            callback()
          }
        }).catch(error => callback(error))
      },
      // 只在整表提交校验时向下冒泡，避免子字段变化时重复执行预检。
      trigger: 'submit'
    })
  }
  return rules
}

function setFieldRendererRef(field, instance) {
  const fieldKey = getFieldKey(field)
  if (!fieldKey) return
  if (instance) {
    fieldRendererRefs.value[fieldKey] = instance
  } else {
    delete fieldRendererRefs.value[fieldKey]
  }
}

function uniqueErrorFor(field) {
  return uniquePrecheckContext.errorFor(getFieldKey(field))
}

function attachmentItemRequiredState(field) {
  return linkageState.value.attachmentItemRequired?.[getFieldKey(field)] || {}
}

function isLinkageStateEqual(a, b) {
  if (a === b) return true
  const keysA = Object.keys(a)
  const keysB = Object.keys(b)
  if (keysA.length !== keysB.length) return false
  return keysA.every(k => {
    const va = a[k]
    const vb = b[k]
    if (va === vb) return true
    if (typeof va === 'object' && typeof vb === 'object' && va !== null && vb !== null) {
      const subKeysA = Object.keys(va)
      const subKeysB = Object.keys(vb)
      if (subKeysA.length !== subKeysB.length) return false
      return subKeysA.every(sk => va[sk] === vb[sk])
    }
    return false
  })
}

// 更新联动状态（只更新 linkageState，不直接修改 formData，避免 watcher 递归）
function updateLinkageState() {
  const fields = processedFields.value
  const newState = LinkageEngine.processAllLinkages(fields, formData.value,
    formRuleContext(props.form, props.mode, props.readonly, props.context))
  if (!isLinkageStateEqual(linkageState.value, newState)) {
    linkageState.value = newState
  }
}

// 应用值联动和计算字段的结果（使用 nextTick 避免在 watcher 回调中递归）
function applyLinkageValues() {
  const values = linkageState.value.values
  if (!values) return
  const entries = Object.entries(values).filter(([key, val]) => val !== null && val !== undefined && formData.value[key] !== val)
  if (entries.length > 0) {
    nextTick(() => {
      entries.forEach(([key, val]) => {
        formData.value[key] = val
      })
    })
  }
}

// 应用计算字段值
function applyCalculatedValues() {
  const fields = processedFields.value
  nextTick(() => {
    fields.forEach(field => {
      const rules = LinkageEngine.getFieldLinkageRules(field)
      if (rules.calculationFormula && !rules.contextCalculation && rules.valueFormulaMode !== 'initial') {
        const fieldKey = field.fieldCode || field.fieldKey
        const calculatedValue = LinkageEngine.calculate(rules.calculationFormula, formData.value)
        if (calculatedValue !== null && formData.value[fieldKey] !== calculatedValue) {
          formData.value[fieldKey] = calculatedValue
        }
      }
    })
  })
}

// 处理字段值变化
function handleFieldChange(fieldKey, value) {
  // 更新当前字段值
  formData.value[fieldKey] = value

  // 重新计算联动状态并应用
  updateLinkageState()
  applyLinkageValues()
  applyCalculatedValues()
}

// 初始化
onMounted(() => {
  // 设计预览不参加新增弹窗生命周期，使用当前草稿单独演示公式初值。
  if (props.designPreview && props.mode === 'create' && !props.readonly) {
    applyRuntimeFieldDefaults(formData.value, props.form, props.entityFields)
    const parameterSchema = safeParseConfig(props.form.viewConfig).inputParameterSchema
    const defaultParams = Object.fromEntries(
      Object.entries(parameterSchema?.properties || {}).map(([key, definition]) => [key, definition.default])
    )
    const params = { ...defaultParams, ...(props.context.params || props.context.parameters) }
    applyInitialFormulaDefaults(runtimeContext.value.scriptFields, formData.value, {
      ...formRuleContext(props.form, props.mode, props.readonly, props.context), params
    })
  }
  updateLinkageState()
  applyLinkageValues()
  applyCalculatedValues()
})

/** 校验当前作用域并记录失败字段，宿主切换外层页签后再滚动。 */
async function validate() {
  validationFieldCode = ''
  approvalRequiredError.value = ''
  if (missingCustomForm.value) return false
  const crossResult = await crossValidation.validate()
  if (!crossResult.valid) {
    await revealValidationField(crossResult.errors[0]?.fieldCode)
    return false
  }
  // 提交级查重必须先于 Element Form 的整表校验。后者也会执行 BLUR 规则；若先前
  // 缓存过“重复”，先跑整表校验会被旧结果拦住，用户即使消除冲突也无法再次提交。
  const uniqueResult = await uniquePrecheckController.checkAll(
    uniquePrecheckFields.value,
    () => formData.value
  )
  if (!uniqueResult.valid) {
    await revealValidationField(firstUniqueErrorFieldCode.value)
    return false
  }
  // 自定义表单可能自行维护规则，宿主仍负责应用审批项追加的必填要求。
  if (props.form?.customComponent && approvalRequiredFields.value.length) {
    const errors = await validateRuntimeFields(approvalRequiredFields.value, formData.value,
      approvalFieldScope.value, linkageState.value)
    approvalRequiredError.value = Object.values(errors)[0] || ''
    if (approvalRequiredError.value) return false
  }
  if (customFormRef.value?.validate) {
    if ((await customFormRef.value.validate()) === false) return false
  } else if (hasNodeTree.value) {
    if ((await nodeFormRef.value?.validate()) === false) return false
  } else if (formRef.value) {
    try {
      await formRef.value.validate()
    } catch (invalidFields) {
      validationFieldCode = Object.keys(invalidFields || {})[0] || ''
      return false
    }
  }
  const customResult = await customValidation.validate()
  if (!customResult.valid) {
    await revealValidationField(customResult.errors[0]?.fieldCode)
    return false
  }
  return true
}

/** 本地规则和服务端错误共用字段定位，节点表单同时展开对应的容器。 */
async function revealValidationField(fieldCode) {
  validationFieldCode = fieldCode || ''
  if (nodeFormRef.value) await nodeFormRef.value.revealValidationField?.(fieldCode)
}

function scrollToValidationError() {
  const field = nodeFormRef.value?.getValidationField()
    || formRef.value?.getField(validationFieldCode)?.$el
  return scrollToFormValidationError(previewRoot.value, field)
}

async function applyServerValidationError(error) {
  if (error?.errorCode !== CROSS_FIELD_ERROR_CODE) return false
  const result = crossValidation.applyServerErrors(error.currentData?.fieldErrors || [])
  if (result.errors.length) await revealValidationField(result.errors[0].fieldCode)
  return result.errors.length > 0
}

// 暴露方法
defineExpose({
  validate,
  applyServerValidationError,
  scrollToValidationError,
  getData: () => formData.value,
  getValidationError: () => (missingCustomForm.value ? missingCustomFormMessage.value : '') || approvalRequiredError.value || firstCustomValidationError.value || firstCrossFieldError.value || firstUniqueError.value
})
</script>

<style scoped>
.linkage-form-preview {
  width: 100%;
}

.preview-header h3 {
  margin: 0 0 20px 0;
  padding-bottom: 10px;
  border-bottom: 1px solid #e4e7ed;
}

.preview-form {
  display: flex;
  flex-wrap: wrap;
}

.preview-field-wrapper {
  transition: all 0.3s ease;
}

.preview-field-wrapper[v-show="false"] {
  display: none !important;
}
</style>
