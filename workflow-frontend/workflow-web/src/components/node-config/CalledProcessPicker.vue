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
        <el-alert
          v-if="error"
          :title="error"
          type="error"
          :closable="false"
          class="picker-error"
        />
        <el-table
          v-loading="loading"
          :data="rows"
          :empty-text="emptyText"
          row-key="key"
          border
          max-height="min(380px, 46vh)"
          class="picker-table"
          @row-click="selectRow"
        >
          <el-table-column label="选择" width="64" align="center">
            <template #default="{ row }">
              <input
                type="radio"
                class="picker-radio"
                :name="radioGroupName"
                :checked="selectedKey === row.key"
                :aria-label="`选择 ${row.name} (${row.key})`"
                @change="selectRow(row)"
              />
            </template>
          </el-table-column>
          <el-table-column prop="name" label="流程名称" min-width="180" show-overflow-tooltip />
          <el-table-column prop="key" label="流程编码" min-width="160" show-overflow-tooltip />
        </el-table>
        <div v-if="selectedKey" class="picker-selection">
          已选流程：{{ selectedLabel }}
        </div>
        <div class="picker-pagination">
          <el-pagination
            v-model:current-page="pageNum"
            v-model:page-size="pageSize"
            :page-sizes="[10, 20, 50]"
            :total="total"
            :disabled="loading"
            layout="total, sizes, prev, pager, next"
            small
            @current-change="handlePageChange"
            @size-change="handleSizeChange"
          />
        </div>
      </template>

      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :disabled="!confirmedKey" @click="confirmSelection">确认选择</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, useId, watch } from 'vue'
import { Search } from '@element-plus/icons-vue'
import { processApi } from '@/api/process'

const props = defineProps({
  modelValue: { type: String, default: '' },
  // 当前正在配置的流程 ID，服务端查询时排除自身，避免把自己选成子流程。
  excludeProcessId: { type: String, default: '' },
  allowManualKey: Boolean
})
const emit = defineEmits(['update:modelValue'])
const radioGroupName = useId()
const visible = ref(false)
const mode = ref('published')
const keyword = ref('')
const selectedKey = ref('')
const selectedOption = ref(null)
const resolvedOption = ref(null)
const manualKey = ref('')
const rows = ref([])
const total = ref(0)
const pageNum = ref(1)
const pageSize = ref(10)
const loading = ref(false)
const error = ref('')
let searchTimer = null
let requestGeneration = 0
let suppressKeywordSearch = false
let suppressModeWatch = false

/** 将后端流程 DTO 归一为选择器行结构，兼容原始数组与新分页记录。 */
function toOption(process) {
  const key = String(process?.processKey || process?.key || '')
  return {
    id: process?.id || '',
    key,
    name: String(process?.processName || process?.name || key)
  }
}

const currentProcess = computed(() => (
  resolvedOption.value?.key === props.modelValue
    ? resolvedOption.value
    : selectedOption.value?.key === props.modelValue
      ? selectedOption.value
      : null
))
const processLabel = computed(() => {
  const option = selectedOption.value?.key === props.modelValue
    ? selectedOption.value
    : currentProcess.value
  return option ? `${option.name} (${option.key})` : props.modelValue
})
const searchTerm = computed(() => keyword.value.trim())
const selectedLabel = computed(() => {
  const option = selectedOption.value?.key === selectedKey.value
    ? selectedOption.value
    : rows.value.find(item => item.key === selectedKey.value)
      || (currentProcess.value?.key === selectedKey.value ? currentProcess.value : null)
  return option ? `${option.name} (${option.key})` : selectedKey.value
})
const emptyText = computed(() => {
  if (error.value) return '流程加载失败'
  return searchTerm.value ? '未找到匹配的流程' : '暂无可选的已发布流程'
})
const confirmedKey = computed(() => {
  if (props.allowManualKey && mode.value === 'manual') return manualKey.value.trim()
  if (loading.value || !selectedKey.value) return ''
  const selected = selectedOption.value?.key === selectedKey.value
  // 打开弹窗时已有合法调用标识可沿用；翻页或搜索后选中项不在当前页时也要保留确认能力。
  const current = selectedKey.value === props.modelValue && Boolean(currentProcess.value)
  const listed = rows.value.some(item => item.key === selectedKey.value)
  return selected || current || listed ? selectedKey.value : ''
})

/** 将关键字输入节流后再查询，避免每次按键都触发请求。 */
function scheduleFetch(delay = 250) {
  if (searchTimer) clearTimeout(searchTimer)
  searchTimer = setTimeout(() => {
    searchTimer = null
    fetchPage()
  }, delay)
}

/** 服务端分页查询已发布流程；关键字过滤、排序、总数统计都在数据库完成。 */
async function fetchPage() {
  const generation = ++requestGeneration
  loading.value = true
  error.value = ''
  try {
    const res = await processApi.getPublishedList({
      keyword: searchTerm.value || undefined,
      excludeProcessId: props.excludeProcessId || undefined,
      pageNum: pageNum.value,
      pageSize: pageSize.value,
      // 失败只展示弹窗内错误条，不再叠加全局 toast。
      silentError: true
    })
    if (generation !== requestGeneration) return
    const records = Array.isArray(res) ? res : (res?.records || [])
    const nextRows = records.map(toOption).filter(item => item.key)
    rows.value = nextRows
    total.value = Number(Array.isArray(res) ? nextRows.length : res?.total ?? nextRows.length) || 0
    const listed = nextRows.find(item => item.key === selectedKey.value)
    if (listed) selectedOption.value = listed
  } catch (err) {
    if (generation !== requestGeneration) return
    rows.value = []
    total.value = 0
    error.value = err?.message || '加载已发布流程失败'
  } finally {
    if (generation === requestGeneration) loading.value = false
  }
}

/** 解析已选流程名称用于关闭弹窗后的标签展示；旧配置表达式查不到时回退显示原值。 */
async function resolveCurrentLabel() {
  const target = props.modelValue
  if (!target) {
    resolvedOption.value = null
    return
  }
  const known = rows.value.find(item => item.key === target)
    || (selectedOption.value?.key === target ? selectedOption.value : null)
  if (known) {
    resolvedOption.value = known
    return
  }
  try {
    const data = await processApi.getByKey(target)
    if (props.modelValue !== target) return
    const option = toOption(data || {})
    resolvedOption.value = option.key ? option : null
  } catch {
    if (props.modelValue === target) resolvedOption.value = null
  }
}

function selectRow(row) {
  selectedKey.value = row.key
  selectedOption.value = row
}

function handlePageChange(page) {
  pageNum.value = page
  fetchPage()
}

function handleSizeChange(size) {
  pageSize.value = size
  pageNum.value = 1
  fetchPage()
}

/** 从节点配置重新初始化弹窗草稿。旧配置中的 Key 或表达式可在手动模式中继续编辑。 */
function openPicker() {
  const hasManualKey = props.allowManualKey && props.modelValue && !currentProcess.value
  const nextMode = hasManualKey ? 'manual' : 'published'
  // 打开弹窗本身会主动拉取首页，标记本次模式切换避免 watch 再触发一次重复请求。
  if (mode.value !== nextMode && nextMode === 'published') suppressModeWatch = true
  mode.value = nextMode
  if (keyword.value !== '') {
    suppressKeywordSearch = true
    keyword.value = ''
  }
  selectedKey.value = props.modelValue
  selectedOption.value = currentProcess.value
  manualKey.value = hasManualKey ? props.modelValue : ''
  pageNum.value = 1
  pageSize.value = pageSize.value || 10
  error.value = ''
  visible.value = true
  if (mode.value === 'published') fetchPage()
}

function confirmSelection() {
  if (!confirmedKey.value) return
  emit('update:modelValue', confirmedKey.value)
  visible.value = false
}

watch(() => props.modelValue, resolveCurrentLabel, { immediate: true })
watch(keyword, () => {
  if (suppressKeywordSearch) {
    suppressKeywordSearch = false
    return
  }
  if (!visible.value || mode.value !== 'published') return
  pageNum.value = 1
  scheduleFetch()
})
watch(mode, value => {
  if (suppressModeWatch) {
    suppressModeWatch = false
    return
  }
  if (!visible.value || value !== 'published') return
  pageNum.value = 1
  scheduleFetch(0)
})
onBeforeUnmount(() => {
  if (searchTimer) clearTimeout(searchTimer)
})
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
.picker-search,
.picker-error,
.picker-selection {
  margin-bottom: 12px;
}

.picker-pagination {
  display: flex;
  justify-content: flex-end;
  margin-top: 12px;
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
