<template>
  <ExtensionCatalogOptionPicker
    :key="processConfigId"
    :model-value="modelValue"
    :current-option="currentOption"
    :title="taskSla ? '选择 SLA 动作处理器' : '选择流程动作处理器'"
    :no-options-text="taskSla ? '当前流程暂无已启用的 SLA 动作处理器' : '当前流程暂无可用处理器'"
    capability-label="流程动作"
    entry-label="处理器"
    placeholder="请选择处理器"
    :fetch-page="loadOptions"
    @update:model-value="emit('update:modelValue', $event)"
    @selected="emit('selected', $event)"
  />
</template>

<script setup>
import ExtensionCatalogOptionPicker from '@/components/ExtensionCatalogOptionPicker.vue'
import { extensionCatalogApi } from '@/api/system/extension'

const props = defineProps({
  modelValue: { type: String, default: '' },
  processConfigId: { type: String, required: true },
  currentOption: { type: Object, default: null },
  taskSla: Boolean
})
const emit = defineEmits(['update:modelValue', 'selected'])

function loadOptions(query) {
  return extensionCatalogApi.flowActionOptions({
    ...query,
    processConfigId: props.processConfigId,
    taskSla: props.taskSla || undefined
  })
}
</script>
