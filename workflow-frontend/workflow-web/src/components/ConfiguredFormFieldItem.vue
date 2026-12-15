<template>
  <el-form-item :label="label" class="configured-form-field-item" :class="{ 'is-multiline': isMultilineFormField(field) }">
    <template v-if="label" #label="{ label: labelText }">
      <span class="configured-form-field-item__label">
        <FormFieldLabel :text="labelText" />
        <ConfigHelpLabel
          v-if="help"
          class="configured-form-field-item__help"
          :label="labelText"
          :content="help"
          :show-label="false"
        />
      </span>
    </template>
    <slot />
  </el-form-item>
</template>

<script setup>
import { computed } from 'vue'
import FormFieldLabel from '@flow/workflow-core/vue/FormFieldLabel.vue'
import ConfigHelpLabel from '@/components/ConfigHelpLabel.vue'
import { isMultilineFormField } from '@/shared/form-layout'

const props = defineProps({
  label: { type: String, default: '' },
  field: { type: Object, default: null },
  help: { type: String, default: '' }
})

// 优先用节点上的说明；未显式传入时回落到运行时字段投影。
const help = computed(() => props.help || props.field?.helpText || '')
</script>

<style scoped>
/* 普通横向输入按整行居中，多行编辑器的标签跟随编辑器顶部。 */
.configured-form-field-item:not(.el-form-item--label-top) { align-items: center; }
.configured-form-field-item.is-multiline:not(.el-form-item--label-top) { align-items: flex-start; }
.configured-form-field-item :deep(.el-form-item__label) {
  height: auto;
  align-items: baseline;
  line-height: 1.4;
}
.configured-form-field-item :deep(.el-form-item__label::before),
.configured-form-field-item :deep(.el-form-item__label::after) { flex: none; }
.configured-form-field-item.el-form-item--label-top :deep(.el-form-item__label) {
  display: flex;
  width: 100%;
  max-width: 100%;
}
/* 标签与问号同排；问号不占用标签文字的排版测量宽度。 */
.configured-form-field-item__label {
  display: inline-flex;
  flex: 0 1 auto;
  align-items: center;
  gap: 2px;
  min-width: 0;
  max-width: 100%;
}
.configured-form-field-item__help { flex: 0 0 auto; }
</style>
