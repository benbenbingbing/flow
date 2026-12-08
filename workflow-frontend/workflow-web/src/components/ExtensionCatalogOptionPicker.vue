<template>
  <div class="handler-picker">
    <button type="button" class="picker-trigger" aria-haspopup="dialog" :aria-expanded="visible" @click="openPicker">
      <span v-if="modelValue" class="trigger-content">
        <span>{{ currentOption?.displayName || currentCode }}</span>
        <small v-if="currentOption?.displayName && currentOption.displayName !== currentCode">
          {{ currentCode }}
        </small>
      </span>
      <span v-else class="trigger-placeholder">{{ placeholder }}</span>
      <el-icon><Search /></el-icon>
    </button>

    <el-dialog
      v-model="visible"
      :title="title"
      width="min(1040px, 94vw)"
      top="8vh"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
    >
      <form class="search-toolbar" @submit.prevent="searchOptions">
        <el-input
          v-model="keyword"
          :aria-label="`搜索${entryLabel || capabilityLabel}`"
          placeholder="搜索名称或编码"
          clearable
          @clear="searchOptions"
        >
          <template #prefix><el-icon><Search /></el-icon></template>
        </el-input>
        <el-button native-type="submit" type="primary">查询</el-button>
      </form>

      <el-table
        v-loading="loading"
        :data="rows"
        :row-key="valueField"
        border
        stripe
        height="min(430px, 54vh)"
        :empty-text="emptyText"
        @row-click="selectRow"
      >
        <el-table-column label="选择" width="64" align="center">
          <template #default="{ row }">
            <input
              type="radio"
              class="picker-radio"
              :name="radioGroupName"
              :checked="draft?.[valueField] === row[valueField]"
              :aria-label="`选择 ${row.displayName || row.key}`"
              @click.stop
              @change="selectRow(row)"
            />
          </template>
        </el-table-column>
        <el-table-column prop="displayName" label="名称" min-width="160" show-overflow-tooltip />
        <el-table-column prop="key" label="编码" min-width="210" show-overflow-tooltip />
        <el-table-column label="状态" width="90" align="center">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)" effect="plain">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="description" label="说明" min-width="240" show-overflow-tooltip>
          <template #default="{ row }">{{ row.description || '—' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="80" align="center" fixed="right">
          <template #default="{ row }">
            <el-button link type="primary" @click.stop="openDetail(row)">详情</el-button>
          </template>
        </el-table-column>
      </el-table>

      <el-pagination
        :current-page="pageNum"
        :page-size="pageSize"
        :page-sizes="[10, 20, 50]"
        :total="total"
        :disabled="loading"
        layout="total, sizes, prev, pager, next, jumper"
        class="picker-pagination"
        @update:current-page="changePage"
        @update:page-size="changePageSize"
      />
      <p v-if="draft" class="picker-note" aria-live="polite">
        已选 {{ draft.displayName || draft.key }}
      </p>

      <template #footer>
        <el-button v-if="modelValue" @click="commitSelection(null)">清除选择</el-button>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :disabled="!draft || loading || loadFailed" @click="commitSelection(draft)">
          确认选择
        </el-button>
      </template>

      <el-drawer v-model="detailVisible" title="扩展详情" size="min(720px, 94vw)" append-to-body destroy-on-close>
        <ExtensionCatalogDetail v-if="detail" :item="detail" :capability-label="capabilityLabel" />
      </el-drawer>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, ref, useId } from 'vue'
import { Search } from '@element-plus/icons-vue'
import ExtensionCatalogDetail from '@/components/ExtensionCatalogDetail.vue'
import { statusLabel, statusType } from '@/shared/extension-catalog-display'

const props = defineProps({
  modelValue: { type: String, default: '' },
  currentOption: { type: Object, default: null },
  title: { type: String, required: true },
  capabilityLabel: { type: String, required: true },
  entryLabel: { type: String, default: '' },
  placeholder: { type: String, required: true },
  noOptionsText: { type: String, required: true },
  valueField: { type: String, default: 'id' },
  fetchPage: { type: Function, required: true }
})
const emit = defineEmits(['update:modelValue', 'selected'])
const radioGroupName = useId()
const visible = ref(false)
const detailVisible = ref(false)
const detail = ref(null)
const rows = ref([])
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const draft = ref(null)
const keyword = ref('')
const searchedKeyword = ref('')
const loadFailed = ref(false)
const loading = ref(false)
let requestId = 0

const currentCode = computed(() => props.currentOption?.key || props.modelValue)
const emptyText = computed(() => {
  if (loading.value) return '加载中…'
  const label = props.entryLabel || props.capabilityLabel
  if (loadFailed.value) return `${label}加载失败，请重新查询`
  if (searchedKeyword.value) return `未找到匹配的${label}`
  return props.noOptionsText
})

function openPicker() {
  draft.value = null
  keyword.value = ''
  total.value = 0
  detailVisible.value = false
  visible.value = true
  searchOptions()
}

function searchOptions() {
  searchedKeyword.value = keyword.value.trim()
  loadOptions(1)
}

function changePage(page) {
  if (page !== pageNum.value) loadOptions(page)
}

function changePageSize(size) {
  pageSize.value = size
  loadOptions(1)
}

/** 按已提交的搜索条件翻页，搜索框里的未提交文字不会改变本次查询。 */
async function loadOptions(page) {
  const request = ++requestId
  pageNum.value = page
  loading.value = true
  loadFailed.value = false
  rows.value = []
  try {
    const result = await props.fetchPage({
      keyword: searchedKeyword.value || undefined,
      pageNum: page,
      pageSize: pageSize.value
    })
    // 仅当前弹窗的最后一次请求可更新列表和页码。
    if (!visible.value || request !== requestId) return
    if (!Array.isArray(result?.records) || !Number.isInteger(result.total) || result.total < 0
        || !Number.isInteger(result.pageNum) || result.pageNum < 1) {
      loadFailed.value = true
      return
    }
    rows.value = result.records
    total.value = result.total
    pageNum.value = result.pageNum
    // 用独立草稿保存已选项，翻页或再次搜索时可以继续确认选中的处理器。
    draft.value ||= result.records.find(row => row[props.valueField] === props.modelValue) || null
  } catch {
    if (visible.value && request === requestId) loadFailed.value = true
  } finally {
    if (request === requestId) loading.value = false
  }
}

function selectRow(row) {
  draft.value = row
}

function openDetail(row) {
  detail.value = row
  detailVisible.value = true
}

/** 确认后才更新绑定。当前条目仍在加载或失效时，可重新选择同编码条目恢复详情。 */
function commitSelection(option) {
  const value = option?.[props.valueField] || ''
  const changed = value !== props.modelValue
  if (changed) emit('update:modelValue', value)
  if (changed || (option && !props.currentOption)) {
    emit('selected', option)
  }
  visible.value = false
}
</script>

<style scoped>
.handler-picker {
  width: 100%;
}

.picker-trigger {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  min-height: 32px;
  gap: 8px;
  padding: 5px 10px;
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

.trigger-content {
  display: flex;
  flex-direction: column;
  min-width: 0;
  line-height: 1.4;
}

.trigger-content > * {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.trigger-placeholder,
.trigger-content small {
  color: var(--el-text-color-secondary);
}

.search-toolbar {
  display: flex;
  gap: 8px;
  margin-bottom: 12px;
}

.search-toolbar .el-input {
  max-width: 360px;
}

.picker-radio {
  margin: 0;
  vertical-align: middle;
  accent-color: var(--el-color-primary);
  cursor: pointer;
}

.picker-pagination {
  margin-top: 12px;
  overflow-x: auto;
}

.picker-note {
  margin: 12px 0 0;
  color: var(--el-text-color-secondary);
}
</style>
