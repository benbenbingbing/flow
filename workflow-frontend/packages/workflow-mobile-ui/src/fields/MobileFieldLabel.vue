<template>
  <span class="mobile-field-label">
    <FormFieldLabel :text="text" />
    <MobileFieldHelpIcon :content="help" :title="text" />
  </span>
</template>
<script setup>
import FormFieldLabel from '@flow/workflow-core/vue/FormFieldLabel.vue'
import MobileFieldHelpIcon from './MobileFieldHelpIcon.vue'

// 移动端字段标签只此一处实现：所有字段的「标签 + 帮助说明」都经它渲染，新增能力不必逐个字段补。
defineProps({
  text: { type: String, default: '' },
  help: { type: String, default: '' }
})
</script>

<style scoped>
.mobile-field-label {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  min-width: 0;
  max-width: 100%;
}
</style>
