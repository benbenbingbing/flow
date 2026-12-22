<template>
  <el-alert
    v-if="showStartProcess && entityDefinition.lifecycleMode === 'WORKFLOW' && !canStartProcess"
    :title="workflowReadinessMessage"
    type="warning"
    :closable="false"
    show-icon
    class="workflow-readiness-alert"
  />
  <el-alert v-if="customSubmissionError" :title="customSubmissionError" type="error" :closable="false" show-icon />
  <el-alert v-if="missingCustomForm" :title="missingCustomFormMessage" type="error" :closable="false" show-icon />
  <div v-else-if="showCustomForm" ref="customFormRoot">
    <el-alert
      v-if="firstCustomCrossFieldError || firstCustomUniqueError"
      :title="firstCustomCrossFieldError || firstCustomUniqueError"
      type="error"
      :closable="false"
      show-icon
      class="custom-form-unique-error"
    />
    <component
      ref="customFormRef"
      :is="getCustomFormComponent(defaultForm.customComponent, defaultForm.customComponentVersion || undefined)"
      :form="defaultForm"
      :entityCode="entityCode"
      :entityDefinition="entityDefinition"
      :entityFields="runtimeEntityFields"
      :fields="runtimeFormFields"
      :linkageState="linkageState"
      :model-value="formData.data"
      @update:model-value="handleCustomCrossFieldUpdate"
      :readonly="false"
      :mode="isEdit ? 'edit' : 'create'"
      :config="formViewConfig.customComponentProps || {}"
      :context="{
        ...runtimeContext,
        entityCode,
        entityDefinition,
        mode: isEdit ? 'edit' : 'create',
        record: formData,
        entityStatusMap,
        entityStatusOptions,
        formUniqueErrors: customUniqueErrors,
        formUniqueness: formUniquenessRuntime,
        formCustomValidation: customValidation.runtime,
        configHash: defaultForm?.configHash
      }"
      :data-source-runtime="dataSourceRuntime"
      :form-action-slots="customFormActionSlots"
      @form-action="triggerCustomFormAction"
    />
  </div>
  <template v-else-if="hasConfiguredForm">
    <!-- 有表单配置时：用 FormPreviewLinkage 渲染节点树和联动 -->
    <FormPreviewLinkage
      ref="previewRef"
      :form="runtimeForm"
      v-model="formData.data"
      :show-header="false"
      height="auto"
      :node-root-parent-id="nodeRootParentId"
      :excluded-node-ids="excludedNodeIds"
      :mode="isEdit ? 'edit' : 'create'"
      :entity-code="entityCode"
      :entity-definition="entityDefinition"
      :entity-fields="runtimeEntityFields"
      :context="{
        ...runtimeContext,
        entityCode,
        entityDefinition,
        mode: isEdit ? 'edit' : 'create',
        record: formData,
        entityStatusMap,
        entityStatusOptions,
        configHash: defaultForm?.configHash
      }"
      :data-source-runtime="dataSourceRuntime"
      :form-actions="formActions"
      :action-loading-key="actionLoadingKey"
      @form-action="$emit('form-action', $event)"
    />
  </template>
  <el-form v-else ref="formRef" :model="formData" label-width="100px">
    <template v-for="field in renderFields" :key="field.fieldCode">
      <div v-if="isSectionField(field)" class="form-section-row">
        <SectionField :field="field" />
      </div>
      <el-form-item
        v-else
        v-show="isFieldVisible(field)"
        :label="isSubFormLayoutField(field) ? undefined : field.fieldName"
        :label-width="isSubFormLayoutField(field) ? '0px' : undefined"
        :prop="`data.${field.fieldCode}`"
        :rules="getFieldRules(field)"
      >
        <!-- 使用 FormFieldRendererLinkage 统一渲染 -->
        <FormFieldRendererLinkage
          :ref="instance => setFieldRendererRef(field, instance)"
          v-model="formData.data[field.fieldCode]"
          :field="field"
          :form-data="formData.data"
          :mode="isEdit ? 'edit' : 'create'"
          :linkage-state="linkageState"
          @patch-form="patch => Object.assign(formData.data, patch)"
          :disabled="isFieldDisabled(field)"
          :options="getFieldOptions(field)"
          :attachment-item-required-state="linkageState.attachmentItemRequired?.[field.fieldCode] || {}"
          :context="{
            ...runtimeContext,
            entityCode,
            entityDefinition,
            form: defaultForm,
            scriptFields: renderFields,
            mode: isEdit ? 'edit' : 'create',
            record: formData,
            entityStatusMap,
            entityStatusOptions,
            configHash: defaultForm?.configHash
          }"
        />
      </el-form-item>
    </template>
  </el-form>
</template>

<script setup lang="ts">
import { uiExtensionRuntimeApi } from '@/api/uiConfig'
import { isSubFormLayoutField } from '@/shared/form-layout'
import { scrollToFormValidationError } from '@/shared/form-validation-scroll'
import { ref, computed, watch, nextTick, provide, onBeforeUnmount } from 'vue'
import { ElMessage } from 'element-plus'
import FormPreviewLinkage from '@/components/FormPreviewLinkage.vue'
import { useFormCrossFieldValidation } from '@flow/workflow-core/vue/useFormCrossFieldValidation'
import { useFormCustomValidation } from '@flow/workflow-core/vue/useFormCustomValidation'
import { CROSS_FIELD_ERROR_CODE } from '@flow/workflow-core/form-cross-field-validation'
import FormFieldRendererLinkage from '@/components/FormFieldRendererLinkage.vue'
import SectionField from '../../../../../packages/workflow-extensions/src/extensions/platform/fields/section/pc/SectionField.vue'
import { formRuleContext, LinkageEngine } from '@flow/workflow-core/utils/linkageEngine'
import { getCustomFormComponent, hasCustomFormComponent } from '@/extensions/core/registries/customComponentRegistry.js'
import {
  createCustomFormActionSlotContract,
  formActionsForOwner
} from '@flow/workflow-core/form-actions'
import { entityDataApi } from '@/api/entity.js'
import { precheckFormField, precheckFormFieldUnique } from '@/api/entityForm'
import { getItemTreeByDictCode } from '@/api/system/dict'
import {
  buildRuntimeFieldRules,
  createFormDataSourceRuntime,
  isRuntimeFieldReadonly,
  isRuntimeFieldVisible
} from '@flow/workflow-core/form-runtime'
import { safeParseConfig } from '@flow/workflow-core/config-runtime'
import { isWorkflowReady } from '@/shared/entity-design'
import {
  createFormUniquePrecheckController,
  resolveFormFieldUniqueness,
  resolveFormUniqueRuntimeIdentity
} from '@flow/workflow-core/form-field-uniqueness'
import {
  createFormUniquePrecheckRuntime,
  FORM_UNIQUE_PRECHECK_CONTEXT_KEY
} from '@flow/workflow-core/form-runtime/uniquePrecheckContext'
import {
  buildEntityStatusMap,
  withEntityStatusFieldOptions,
  withEntityStatusRuntimeForm
} from '@flow/workflow-core/entity-status-runtime'

const props = defineProps<{
  entityCode: string
  entityDefinition: any
  entityFields: any[]
  defaultForm: any
  isEdit: boolean
  showStartProcess?: boolean
  nodeRootParentId?: string | number
  excludedNodeIds?: Array<string | number>
  dataSourceRuntime?: any
  initializationManaged?: boolean
  readSession?: any
  skipDataSourcePrevalidation?: boolean
  formActions?: any[]
  actionLoadingKey?: string
  entityStatusOptions?: any[]
  runtimeContext?: Record<string, any>
}>()

const emit = defineEmits<{
  'form-action': [action: any]
}>()

const formData = defineModel<any>('formData', { required: true })

const formRef = ref()
const customFormRoot = ref<HTMLElement>()
const previewRef = ref()
const customFormRef = ref()
const fieldRendererRefs = new Map()
function setFieldRendererRef(field: any, instance: any) {
  if (instance) fieldRendererRefs.set(field.fieldCode, instance)
  else fieldRendererRefs.delete(field.fieldCode)
}
const dictOptionMap = ref<Record<string, any[]>>({})
const dataSourceOptionMap = ref<Record<string, any[]>>({})
const runtimeMode = computed(() => props.isEdit ? 'edit' : 'create')
const currentFormActions = computed(() =>
  formActionsForOwner(props.formActions || [], props.defaultForm)
)
const customFormActionSlots = computed(() =>
  createCustomFormActionSlotContract(
    currentFormActions.value,
    action => emit('form-action', action)
  )
)

function triggerCustomFormAction(actionOrKey: any) {
  return customFormActionSlots.value.trigger(actionOrKey)
}
const entityStatusOptions = computed(() => props.entityStatusOptions || [])
const entityStatusMap = computed(() =>
  buildEntityStatusMap(entityStatusOptions.value)
)
const formViewConfig = computed(() => safeParseConfig(props.defaultForm?.viewConfig))
const canStartProcess = computed(() => isWorkflowReady(props.entityDefinition))
const workflowReadinessMessage = computed(() => {
  const messages: Record<string, string> = {
    UNBOUND: '流程实体尚未绑定流程，当前只能保存业务数据。',
    DRAFT: '绑定流程尚未发布，当前只能保存业务数据。',
    DISABLED: '绑定流程已禁用，当前不能发起流程。',
    MISSING: '绑定流程不存在，请重新配置流程绑定。'
  }
  return messages[props.entityDefinition?.workflowBindingStatus]
    || '绑定流程尚未就绪，当前只能保存业务数据。'
})

// 字段联动状态
const linkageState = ref({
  visibility: {} as Record<string, boolean>,
  disabled: {} as Record<string, boolean>,
  required: {} as Record<string, boolean>,
  attachmentItemRequired: {} as Record<string, Record<string, boolean>>,
  options: {} as Record<string, any[]>,
  values: {} as Record<string, any>
})

function isLinkageStateEqual(a: any, b: any) {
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

// 更新联动状态
function updateLinkageState() {
  const fields = runtimeFormFields.value || []
  const newState = LinkageEngine.processAllLinkages(fields, formData.value.data || {},
    formRuleContext(props.defaultForm, runtimeMode.value, false, props.runtimeContext))

  if (!isLinkageStateEqual(linkageState.value, newState)) {
    linkageState.value = newState
  }

  const values = linkageState.value.values
  if (values) {
    const entries = Object.entries(values).filter(([key, val]) => val !== null && val !== undefined && formData.value.data[key] !== val)
    if (entries.length > 0) {
      nextTick(() => {
        entries.forEach(([key, val]) => {
          formData.value.data[key] = val
        })
      })
    }
  }
}

// 判断是否为节字段
function isSectionField(field: any) {
  return (field?.fieldType || '').toUpperCase() === 'SECTION' ||
    (field?.componentType || '').toLowerCase() === 'section'
}

// 判断字段是否可见
function isFieldVisible(field: any) {
  return isRuntimeFieldVisible(field, runtimeMode.value)
    && linkageState.value.visibility[field.fieldCode] !== false
}

// 判断字段是否禁用
function isFieldDisabled(field: any) {
  if (linkageState.value.disabled[field.fieldCode] === true) return true
  return isRuntimeFieldReadonly(field, false, runtimeMode.value)
}

function isBlankValue(value: any) {
  return value === null || value === undefined || (typeof value === 'string' && value.trim() === '')
}

async function checkFieldUnique(field: any, value: any) {
  if (isBlankValue(value) || !field.isUnique) return true
  try {
    const params: Record<string, any> = {
      [field.fieldCode]: value,
      [field.fieldCode + '_op']: 'EQ'
    }
    const res = await entityDataApi.getList(props.entityCode, params)
    const list = res.data || res || []
    const currentId = formData.value?.id
    const duplicates = currentId ? list.filter((item: any) => item.id !== currentId) : list
    return duplicates.length === 0
  } catch (e) {
    // 唯一性预校验接口异常时不阻断提交，由后端兜底校验
    return true
  }
}

// 获取字段验证规则（含联动必填、程序级唯一）
function getFieldRules(field: any) {
  const isRequired = linkageState.value.required[field.fieldCode] !== undefined
    ? linkageState.value.required[field.fieldCode]
    : field.isRequired
  const rules: any[] = buildRuntimeFieldRules(
    field,
    isRequired,
    field.fieldName,
    linkageState.value.attachmentItemRequired?.[field.fieldCode] || {}
  )
  if (field.isUnique) {
    rules.push({
      validator: (rule: any, value: any, callback: any) => {
        checkFieldUnique(field, value).then(valid => {
          if (valid) {
            callback()
          } else {
            callback(new Error(`${field.fieldName} 的值已存在`))
          }
        }).catch(() => callback())
      },
      trigger: 'blur'
    })
  }
  // 标准表单也必须收集自定义字段校验，不能把缺失组件当成通过基础校验的文本值。
  if (!field.isDisplayOnly && isFieldVisible(field) && !isFieldDisabled(field)) {
    rules.push({
      trigger: 'submit',
      validator: (_rule: any, _value: any, callback: any) => {
        Promise.resolve(fieldRendererRefs.get(field.fieldCode)?.validate?.()).then(valid => {
          callback(valid === false ? new Error(`${field.fieldName || field.fieldCode}组件不可用或存在未通过校验的数据`) : undefined)
        }).catch(error => callback(error))
      }
    })
  }
  return rules
}

// 获取字段选项（含联动过滤）
function getFieldOptions(field: any) {
  if (linkageState.value.options[field.fieldCode]) {
    return linkageState.value.options[field.fieldCode]
  }
  if (dataSourceOptionMap.value[field.fieldCode]) {
    return dataSourceOptionMap.value[field.fieldCode]
  }
  if (field.dictType && dictOptionMap.value[field.dictType]) {
    return dictOptionMap.value[field.dictType]
  }
  if (Array.isArray(field.options) && ['status', 'processStatus', 'process_status'].includes(field.fieldCode)) return field.options
  return []
}

async function executeFieldDataSource(field: any, usage: string) {
  const [result] = await dataSourceRuntime.executeOwnerUsage(field, usage, {
    ...(props.runtimeContext || {}),
    params:
      props.runtimeContext?.params
      || props.runtimeContext?.parameters
      || {},
    input: {
      fieldCode: field.fieldCode,
      value: formData.value?.data?.[field.fieldCode]
    }
  })
  return result ?? null
}

const internalDataSourceRuntime = createFormDataSourceRuntime({
  executeDataSource: uiExtensionRuntimeApi.execute,
  entityCode: props.entityCode,
  getRecord: () => formData.value?.data || {},
  getRecordId: () => formData.value?.id,
  getListKey: () => formData.value?.listKey,
  getMode: () => runtimeMode.value,
  getForm: () => props.defaultForm,
  getEntityDefinition: () => props.entityDefinition
})
const dataSourceRuntime = props.dataSourceRuntime || internalDataSourceRuntime

// 首次加载选项的监听器会立即执行，须先初始化标准表单和扩展表单的判定。
const missingCustomForm = computed(() => Boolean(props.defaultForm?.customComponent
  && !hasCustomFormComponent(props.defaultForm.customComponent, props.defaultForm.customComponentVersion || undefined)))
const showCustomForm = computed(() => Boolean(props.defaultForm?.customComponent) && !missingCustomForm.value)

let fieldLoadSequence = 0
let mounted = true
onBeforeUnmount(() => { mounted = false; fieldLoadSequence += 1 })
const readOnce = (key: string, load: () => Promise<any>) => props.readSession ? props.readSession.read(key, load) : load()

async function loadRuntimeDataSources(fields: any[]) {
  const sequence = ++fieldLoadSequence
  const session = props.readSession
  const isCurrent = () => mounted && sequence === fieldLoadSequence && (!session || session.isCurrent())
  if (!props.initializationManaged) {
    await dataSourceRuntime.initialize({
      form: props.defaultForm,
      fields,
      nodes: props.defaultForm?.nodes || [],
      initializationKey:
        props.runtimeContext?.initializationKey,
      runtimeContext: {
        ...(props.runtimeContext || {}),
        params:
          props.runtimeContext?.params
          || props.runtimeContext?.parameters
        || {}
      }
    })
    if (!isCurrent()) return
    Object.entries(props.runtimeContext?.initialData || {}).forEach(
      ([key, value]) => {
        formData.value.data[key] = cloneRuntimeValue(value)
      }
    )
  }
  if (!isCurrent()) return
  const optionEntries = await Promise.all(
    (fields || []).map(async field => {
      // 标准表单的实体接口选项由字段控件加载，避免宿主与字段同时查询同一候选。
      if (!showCustomForm.value && props.entityFields.some(item =>
        item.optionsInterfaceId && (item.fieldCode === field.fieldCode || item.id === field.fieldId)
      )) return [field.fieldCode, []]
      // 级联由组件按父路径读取，通用预加载缺少协议参数且会造成重复接口请求。
      if (String(field.componentType || field.fieldType || '').toLowerCase() === 'cascader') return [field.fieldCode, []]
      try {
        const options = await readOnce(`options:${field.id || field.fieldCode}:${JSON.stringify(formData.value.data)}`, () => executeFieldDataSource(field, 'FIELD_OPTIONS'))
        return [field.fieldCode, Array.isArray(options) ? options : []]
      } catch {
        return [field.fieldCode, []]
      }
    })
  )
  if (!isCurrent()) return
  dataSourceOptionMap.value = Object.fromEntries(
    optionEntries.filter(([, options]) => options.length > 0)
  )

}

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
  () => props.entityFields.map((field: any) => field.dictType).filter(Boolean),
  async (dictCodes: string[]) => {
    const session = props.readSession
    const uniqueCodes = [...new Set(dictCodes)]
    const entries = await Promise.all(uniqueCodes.map(async dictCode => {
      try {
        const items = await readOnce(`dict:${dictCode}`, () => getItemTreeByDictCode(dictCode))
        return [dictCode, flattenDictItems(items || [])]
      } catch {
        return [dictCode, []]
      }
    }))
    if (!mounted || (session && !session.isCurrent())) return
    dictOptionMap.value = Object.fromEntries(entries)
  },
  { immediate: true }
)

watch(
  () => [
    props.defaultForm?.fields,
    props.runtimeContext?.initializationKey
  ],
  ([fields]: any[]) => {
    loadRuntimeDataSources(fields || [])
  },
  { immediate: true }
)

// 监听表单数据变化，触发联动（只在无表单配置时处理，有表单配置时由 FormPreviewLinkage 自己管理）
watch(() => formData.value.data, () => {
  if (showCustomForm.value || !props.defaultForm?.fields?.length) {
    updateLinkageState()
  }
}, { deep: true })

// 配置声明了扩展但当前构建未安装时必须阻断，不能回退标准表单绕过业务校验。
const missingCustomFormMessage = computed(() => `表单扩展 ${props.defaultForm?.customComponent} 未安装或当前版本不可用，请联系管理员启用对应业务模块。`)

const hasConfiguredForm = computed(() =>
  Boolean(props.defaultForm) && (
    (props.defaultForm?.fields?.length || 0) > 0
    || (props.defaultForm?.nodes?.length || 0) > 0
  )
)

// 表单字段（排除系统字段）
const runtimeEntityFields = computed(() =>
  props.entityFields
    .filter((field: any) => field.runtimeReadable !== false)
    .map((field: any) =>
      withEntityStatusFieldOptions(field, entityStatusOptions.value)
    )
)

const formFields = computed(() => runtimeEntityFields.value)

const runtimeFormFields = computed(() =>
  (props.defaultForm?.fields || formFields.value)
    .filter((field: any) => isRuntimeFieldVisible(field, runtimeMode.value))
    .map((field: any) => {
      const entityField = props.entityFields.find((item: any) =>
        item.fieldCode === field.fieldCode || item.id === field.fieldId)
      const dictType = field.dictType || entityField?.dictType
      const dynamicOptions = dataSourceOptionMap.value[field.fieldCode]
      const options = dynamicOptions ?? (dictType ? dictOptionMap.value[dictType] : null)
      const runtimeField = {
        ...(entityField || {}),
        ...field,
        isRequired: entityField?.isRequired === true
          || entityField?.isRequired === 1
          || field?.isRequired === true
          || field?.isRequired === 1
          ? 1
          : 0,
        fileItems: field.fileItems?.length
          ? field.fileItems
          : (entityField?.fileItems || []),
        entityFileItems: entityField?.fileItems || [],
        dictType,
        options: options ?? undefined,
        runtimeOptions: options ?? undefined,
        runtimeOptionsSource: dynamicOptions != null ? 'DATA_SOURCE' : 'DICTIONARY'
      }
      return withEntityStatusFieldOptions(
        runtimeField,
        entityStatusOptions.value
      )
    })
)

const customUniqueErrors = ref<Record<string, string>>({})
const firstCustomUniqueError = computed(() =>
  String(Object.values(customUniqueErrors.value)[0] || '')
)
const customUniquePrecheckController = createFormUniquePrecheckController({
  request: precheckFormFieldUnique,
  getIdentity: () => resolveFormUniqueRuntimeIdentity(
    props.defaultForm,
    {
      ...(props.runtimeContext || {}),
      record: formData.value
    }
  ),
  onErrorsChange: (errors: Record<string, string>) => {
    customUniqueErrors.value = errors
  }
})
const customUniquePrecheckContext = {
  resolveRule: resolveFormFieldUniqueness,
  check: (field: any, reason: string) => customUniquePrecheckController.check(
    field,
    formData.value.data || {},
    { reason }
  ),
  errorFor: (fieldCode: string) =>
    customUniqueErrors.value[String(fieldCode || '')] || ''
}
// 自定义整表单内部若复用标准字段渲染器，也应获得与内置表单相同的 BLUR 链路。
provide(FORM_UNIQUE_PRECHECK_CONTEXT_KEY, customUniquePrecheckContext)
const formUniquenessRuntime = createFormUniquePrecheckRuntime({
  controller: customUniquePrecheckController,
  getFields: () => runtimeFormFields.value,
  getRecord: () => formData.value.data || {},
  getErrors: () => customUniqueErrors.value
})

watch(
  () => formData.value.data,
  data => {
    if (!showCustomForm.value) return
    customUniquePrecheckController.handleRecordChange(
      runtimeFormFields.value,
      data || {}
    )
  },
  { deep: true, immediate: true }
)

watch(
  () => [
    props.defaultForm?.id,
    props.defaultForm?.configHash,
    props.defaultForm?.configHash,
    props.runtimeContext?.record?.id || props.runtimeContext?.recordId,
    props.runtimeContext?.initializationKey
  ],
  () => customUniquePrecheckController.reset(formData.value.data || {})
)

watch(runtimeFormFields, () => {
  updateLinkageState()
}, { immediate: true })

const runtimeForm = computed(() =>
  withEntityStatusRuntimeForm(
    {
      ...(props.defaultForm || {}),
      fields: runtimeFormFields.value
    },
    runtimeEntityFields.value,
    entityStatusOptions.value
  )
)

// 实际渲染的字段
const renderFields = computed(() => {
  return formFields.value
    .filter((field: any) => isRuntimeFieldVisible(field, runtimeMode.value))
})

// 暴露校验方法
const customValidation = useFormCustomValidation({
  requestPrecheck: precheckFormField,
  onComparisonBlur: field => customCrossValidation.blur(field),
  getForm: () => showCustomForm.value || !hasConfiguredForm.value ? { ...props.defaultForm, fields: formFields.value } : {},
  getRecord: () => formData.value.data || {},
  getEntityFields: () => runtimeEntityFields.value,
  getEntityCode: () => props.entityCode,
  getMode: () => runtimeMode.value,
  getContext: () => ({ ...props.runtimeContext, record: formData.value })
})
const { submissionError: customSubmissionError } = customValidation
const customCrossValidation = useFormCrossFieldValidation({
  getForm: () => showCustomForm.value ? { ...props.defaultForm, fields: formFields.value } : {},
  getRecord: () => formData.value.data || {},
  getEntityFields: () => runtimeEntityFields.value,
  getMode: () => runtimeMode.value,
  getContext: () => ({ ...props.runtimeContext, record: formData.value })
})
const { firstError: firstCustomCrossFieldError } = customCrossValidation

/** 自定义组件更新也标记参与字段，平台校验不依赖组件自行实现 validate。 */
function handleCustomCrossFieldUpdate(value: Record<string, unknown>) {
  customCrossValidation.touchChanged(formData.value.data, value)
  customValidation.touchChanged(formData.value.data, value)
  formData.value.data = value
}

async function applyServerValidationError(error: any) {
  if (!showCustomForm.value) return await previewRef.value?.applyServerValidationError?.(error)
  if (error?.errorCode !== CROSS_FIELD_ERROR_CODE) return false
  const result = customCrossValidation.applyServerErrors(error.currentData?.fieldErrors || [])
  return result.errors.length > 0
}

async function validate() {
  if (missingCustomForm.value) return false
  if (showCustomForm.value) {
    if (!(await customCrossValidation.validate()).valid) return false
    // 自定义组件可能把上次唯一错误纳入自身 validate；先执行提交级新鲜预检，
    // 避免旧冲突已解除后仍被组件提前拦截。
    const uniqueResult = await customUniquePrecheckController.checkAll(
      runtimeFormFields.value,
      () => formData.value.data || {}
    )
    if (!uniqueResult.valid) {
      ElMessage.error(
        Object.values(customUniqueErrors.value)[0]
          || '表单中存在重复字段值，请修改后重试'
      )
      return false
    }
    if (customFormRef.value?.validate) {
      const valid = await customFormRef.value.validate()
      if (valid === false) return false
    }
  } else if (hasConfiguredForm.value && !showCustomForm.value) {
    const valid = await previewRef.value?.validate()
    if (!valid) return false
  } else if (formRef.value) {
    try {
      await formRef.value.validate()
    } catch {
      return false
    }
  }
  if (!props.skipDataSourcePrevalidation) {
    await dataSourceRuntime.prevalidateBeforeSubmit({
      form: props.defaultForm,
      fields: props.defaultForm?.fields || [],
      nodes: props.defaultForm?.nodes || [],
      runtimeContext: {
        ...(props.runtimeContext || {}),
        params:
          props.runtimeContext?.params
          || props.runtimeContext?.parameters
          || {}
      }
    })
  }
  if ((showCustomForm.value || !hasConfiguredForm.value) && !(await customValidation.validate()).valid) return false
  return true
}

/** 宿主切到当前页签后，定位运行时表单或旧版、自定义表单的就地错误。 */
function scrollToValidationError() {
  if (previewRef.value) return previewRef.value.scrollToValidationError()
  return scrollToFormValidationError(customFormRoot.value || formRef.value?.$el)
}

// 触发一次联动更新
function refreshLinkage() {
  updateLinkageState()
}

defineExpose({
  validate,
  applyServerValidationError,
  scrollToValidationError,
  refreshLinkage
})

function cloneRuntimeValue(value: any) {
  if (value === undefined) return undefined
  if (typeof structuredClone === 'function') {
    try {
      return structuredClone(value)
    } catch {
      // Fall through for values unsupported by structuredClone.
    }
  }
  if (value && typeof value === 'object') {
    return JSON.parse(JSON.stringify(value))
  }
  return value
}
</script>

<style scoped lang="scss">
.form-section-row {
  width: 100%;
}

</style>
