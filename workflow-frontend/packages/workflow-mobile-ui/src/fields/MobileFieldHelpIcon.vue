<template>
  <button
    v-if="content"
    type="button"
    class="mobile-field-help"
    :aria-label="`查看${title || '字段'}说明`"
    @click.stop.prevent="open"
  >?</button>
</template>

<script setup>
import { showDialog } from 'vant'

const props = defineProps({
  content: { type: String, default: '' },
  title: { type: String, default: '' }
})

// 移动端没有悬停，点问号用弹窗展示说明。
function open() {
  if (!props.content) return
  showDialog({ title: props.title || '字段说明', message: props.content, confirmButtonText: '知道了' })
}
</script>

<style scoped>
.mobile-field-help {
  flex: 0 0 auto;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 16px;
  height: 16px;
  padding: 0;
  margin-left: 2px;
  border: 0;
  border-radius: 50%;
  background: #969799;
  color: #fff;
  font-size: 11px;
  line-height: 1;
  vertical-align: middle;
}
</style>
