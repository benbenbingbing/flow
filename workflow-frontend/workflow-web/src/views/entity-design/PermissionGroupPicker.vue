<template>
  <div class="permission-group-picker">
    <el-select v-model="groupIds" multiple filterable clearable placeholder="请选择用户组"
      @change="ids => groupTags = selectedGroupTags(ids, groupTags)">
      <el-option v-for="group in groupOptions" :key="group.id" :label="group.label" :value="group.id" />
    </el-select>
    <el-button link type="primary" :disabled="!groupIds.length" @click="openTags">
      选择标签<span v-if="Object.keys(groupTags || {}).length">（已配置）</span>
    </el-button>
  </div>
  <el-dialog v-model="visible" title="选择用户组成员标签" width="min(640px, 94vw)"
    append-to-body destroy-on-close :close-on-click-modal="false" class="permission-group-tags-dialog">
    <p class="permission-group-tags-help">每组不选标签时包含全部成员，选择多个标签时匹配任意一个。</p>
    <GroupTagFilterEditor v-model="draft" :group-ids="groupIds" :group-options="groupOptions" />
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="primary" @click="confirmTags">确定</el-button>
    </template>
  </el-dialog>
</template>

<script setup>
import { ref } from 'vue'
import GroupTagFilterEditor from '@/components/GroupTagFilterEditor.vue'
import { selectedGroupTags } from './useEntityPermissions.js'

defineProps({ groupOptions: { type: Array, required: true } })
const groupIds = defineModel('groupIds', { type: Array, required: true })
const groupTags = defineModel('groupTags', { type: Object })
const visible = ref(false)
const draft = ref({})

/** 弹窗内的标签变更在确定后才写回所属条件，取消时保留原有筛选。 */
function openTags() {
  draft.value = selectedGroupTags(groupIds.value, groupTags.value)
  visible.value = true
}

function confirmTags() {
  groupTags.value = selectedGroupTags(groupIds.value, draft.value)
  visible.value = false
}
</script>

<style scoped>
.permission-group-picker {
  display: flex;
  align-items: center;
  gap: 12px;
  width: 100%;
}

.permission-group-picker > .el-select {
  flex: 1;
  min-width: 0;
}

.permission-group-tags-help {
  margin: 0 0 12px;
}

:global(.permission-group-tags-dialog > .el-dialog__body) {
  max-height: 66vh;
  overflow-y: auto;
}
</style>
