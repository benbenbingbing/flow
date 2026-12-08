<template>
  <div class="called-process-picker">
    <button type="button" class="picker-trigger" aria-haspopup="dialog" :aria-expanded="visible" @click="openPicker">
      <span :class="{ 'picker-placeholder': !modelValue }">{{ processLabel || '选择要调用的子流程' }}</span>
      <el-icon><Search /></el-icon>
    </button>

    <el-dialog
      v-model="visible"
      title="选择要调用的子流程"
      width="min(720px, 94vw)"
      top="10vh"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
    >
      <el-radio-group v-if="allowManualKey" v-model="mode" class="picker-mode" aria-label="调用标识来源">
        <el-radio value="published">已发布流程</el-radio>
        <el-radio value="manual">手动填写调用标识</el-radio>
      </el-radio-group>

      <el-input
        v-if="allowManualKey && mode === 'manual'"
        v-model="manualKey"
        aria-label="调用标识"
        placeholder="输入流程 Key 或表达式"
        clearable
        @keyup.enter="confirmSelection"
      />
      <template v-else>
        <el-input
          v-model="keyword"
          class="picker-search"
          aria-label="搜索子流程"
          placeholder="搜索流程名称或编码"
          :prefix-icon="Search"
          clearable
        />
        <el-table
          v-loading="loading"
          :data="filteredProcesses"
          :empty-text="emptyText"
          row-key="key"
          border
          max-height="min(380px, 46vh)"
          class="picker-table"
          @row-click="row => selectedKey = row.key"
        >
          <el-table-column label="选择" width="64" align="center">
            <template #default="{ row }">
              <input
                type="radio"
                class="picker-radio"
                :name="radioGroupName"
                :checked="selectedKey === row.key"
                :aria-label="`选择 ${row.name} (${row.key})`"
                @change="selectedKey = row.key"
              />
            </template>
          </el-table-column>
          <el-table-column prop="name" label="流程名称" min-width="180" show-overflow-tooltip />
          <el-table-column prop="key" label="流程编码" min-width="160" show-overflow-tooltip />
        </el-table>
      </template>

      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :disabled="!confirmedKey" @click="confirmSelection">确认选择</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, ref, useId } from 'vue'
import { Search } from '@element-plus/icons-vue'

const props = defineProps({
  modelValue: { type: String, default: '' },
  processes: { type: Array, required: true },
  loading: Boolean,
  allowManualKey: Boolean
})
const emit = defineEmits(['update:modelValue'])
const radioGroupName = useId()
const visible = ref(false)
const mode = ref('published')
const keyword = ref('')
const selectedKey = ref('')
const manualKey = ref('')

const currentProcess = computed(() => props.processes.find(process => process.key === props.modelValue))
const processLabel = computed(() => currentProcess.value
  ? `${currentProcess.value.name} (${currentProcess.value.key})`
  : props.modelValue)
const searchTerm = computed(() => keyword.value.trim().toLowerCase())
const filteredProcesses = computed(() => props.processes.filter(process =>
  process.name.toLowerCase().includes(searchTerm.value) || process.key.toLowerCase().includes(searchTerm.value)
))
const emptyText = computed(() => searchTerm.value ? '未找到匹配的流程' : '暂无可选的已发布流程')
const confirmedKey = computed(() => {
  if (props.allowManualKey && mode.value === 'manual') return manualKey.value.trim()
  return !props.loading && props.processes.some(process => process.key === selectedKey.value) ? selectedKey.value : ''
})

/** 从节点配置重新初始化弹窗草稿。旧配置中的 Key 或表达式可在手动模式中继续编辑。 */
function openPicker() {
  const hasManualKey = props.allowManualKey && props.modelValue && !currentProcess.value
  mode.value = hasManualKey ? 'manual' : 'published'
  keyword.value = ''
  selectedKey.value = props.modelValue
  manualKey.value = hasManualKey ? props.modelValue : ''
  visible.value = true
}

/** 确认后只更新节点表单，仍由「应用到画布」写入 BPMN 节点。 */
function confirmSelection() {
  if (!confirmedKey.value) return
  emit('update:modelValue', confirmedKey.value)
  visible.value = false
}
</script>

<style scoped>
.called-process-picker {
  width: 100%;
}

.picker-trigger {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  min-height: 24px;
  gap: 8px;
  padding: 0 8px;
  border: 1px solid var(--el-border-color);
  border-radius: var(--el-border-radius-base);
  background: var(--el-fill-color-blank);
  color: var(--el-text-color-regular);
  font: inherit;
  text-align: left;
  cursor: pointer;
}

.picker-trigger:hover,
.picker-trigger:focus-visible {
  border-color: var(--el-color-primary);
}

.picker-trigger span {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.picker-trigger .el-icon {
  flex-shrink: 0;
}

.picker-placeholder {
  color: var(--el-text-color-placeholder);
}

.picker-mode,
.picker-search {
  margin-bottom: 12px;
}

.picker-table :deep(.el-table__row),
.picker-radio {
  cursor: pointer;
}

.picker-radio {
  margin: 0;
  vertical-align: middle;
  accent-color: var(--el-color-primary);
}
</style>
