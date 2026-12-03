<template>
  <el-form
    ref="formRef"
    :model="modelValue"
    :label-width="labelWidth"
    :label-position="labelPosition"
    :size="componentSize"
    class="form-node-renderer"
  >
    <el-row :gutter="rootGutter" class="form-node-root-row">
      <el-col
        v-for="node in rootNodes"
        :key="node.id"
        :span="nodeSpan(node)"
      >
        <FormNodeRuntimeItem
          :node="node"
          :model-value="modelValue"
          :fields="fields"
          :linkage-state="linkageState"
          :readonly="readonly"
          :mode="mode"
          :context="runtimeContext"
          :data-source-runtime="dataSourceRuntime"
          :children-for="childrenFor"
          :layout-type="layoutType"
          :reveal-field-code="revealFieldCode"
          :cross-field-errors="crossFieldErrors"
          :action-slots="$slots"
          @update:model-value="$emit('update:modelValue', $event)"
        >
          <template
            v-for="(_, slotName) in $slots"
            #[slotName]="slotProps"
          >
            <slot :name="slotName" v-bind="slotProps || {}" />
          </template>
        </FormNodeRuntimeItem>
      </el-col>
    </el-row>
  </el-form>
</template>

<script setup>
import { computed, nextTick, provide, ref, toRef } from 'vue'
import { FORM_LABEL_OVERFLOW_KEY } from '@flow/workflow-core/config-runtime'
import { projectRuntimeFields } from '@flow/workflow-core/form-runtime/formModel'
import FormNodeRuntimeItem from '@/components/FormNodeRuntimeItem.vue'
import { normalizeRuntimeNodes, createFormNodeVisibility } from '@flow/workflow-core/form-runtime/nodeProjection'
import { resolveFormNodeLayoutSpan } from '@flow/workflow-core/form-node-property-schema'

const props = defineProps({
  nodes: { type: Array, default: () => [] },
  fields: { type: Array, default: () => [] },
  modelValue: { type: Object, default: () => ({}) },
  linkageState: { type: Object, default: () => ({}) },
  readonly: Boolean,
  mode: { type: String, default: 'view' },
  context: { type: Object, default: () => ({}) },
  dataSourceRuntime: { type: Object, default: null },
  rootParentId: { type: [String, Number], default: '' },
  excludedNodeIds: { type: Array, default: () => [] },
  crossFieldErrors: { type: Object, default: () => ({}) },
  labelWidth: { type: String, default: '100px' },
  labelPosition: { type: String, default: 'right' },
  labelOverflow: { type: String, default: 'wrap' },
  componentSize: { type: String, default: undefined },
  layoutType: { type: String, default: 'vertical' }
})

defineEmits(['update:modelValue'])
provide(FORM_LABEL_OVERFLOW_KEY, toRef(props, 'labelOverflow'))
const formRef = ref()
const revealFieldCode = ref('')

// 当前节点树是一个完整数据作用域，独立使用和子表嵌套时均不依赖根表取值函数。
const runtimeContext = computed(() => ({
  ...props.context,
  rootParentId: props.rootParentId,
  mode: props.mode,
  readonly: props.readonly,
  getFormData: () => props.modelValue,
  scriptFields: projectRuntimeFields({ fields: props.fields, nodes: props.nodes }, [], { rootParentId: props.rootParentId }).fields
}))

const normalizedNodes = computed(() => normalizeRuntimeNodes(props.nodes))

const childrenMap = computed(() => {
  const result = new Map()
  normalizedNodes.value.forEach(node => {
    const parentId = node.parentId || ''
    if (!result.has(parentId)) result.set(parentId, [])
    result.get(parentId).push(node)
  })
  return result
})

const excludedNodeIdSet = computed(() =>
  new Set((props.excludedNodeIds || []).map(id => String(id)))
)
const rootNodes = computed(() =>
  childrenFor(props.rootParentId || '')
    .filter(node => !excludedNodeIdSet.value.has(String(node.id)))
    .filter(createFormNodeVisibility(normalizedNodes.value, { data: props.modelValue, mode: props.mode, context: props.context, rootParentId: props.rootParentId }))
)

function childrenFor(parentId) {
  return childrenMap.value.get(parentId || '') || []
}

const rootGutter = computed(() => props.layoutType === 'vertical' ? 0 : 16)

function nodeSpan(node) {
  return resolveFormNodeLayoutSpan(node, props.layoutType, 24)
}

/** 先保存第一个失败字段并展开其布局，由提交宿主在页签可见后统一滚动。 */
async function validate() {
  revealFieldCode.value = ''
  try {
    await formRef.value?.validate()
    return true
  } catch (invalidFields) {
    await revealValidationField(Object.keys(invalidFields || {})[0])
    return false
  }
}

/**
 * 重新写入定位目标，即使连续两次是同一字段，也能再次触发
 * 用户手动关闭后的 Tab/Collapse 展开逻辑。
 */
async function revealValidationField(fieldCode) {
  const target = String(fieldCode || '').trim()
  if (!target) return false
  revealFieldCode.value = ''
  await nextTick()
  revealFieldCode.value = target
  await nextTick()
  return true
}

defineExpose({
  validate,
  clearValidate: fieldCodes => formRef.value?.clearValidate(fieldCodes),
  revealValidationField,
  getValidationField: () => formRef.value?.getField(revealFieldCode.value)?.$el
})
</script>

<style scoped>
.form-node-renderer {
  width: 100%;
}
</style>
