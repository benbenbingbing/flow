<template>
  <div class="entity-selector" :data-size="formSize || undefined">
    <!-- 单选模式 -->
    <template v-if="!multiple">
      <div
        class="selector-input"
        role="button"
        :tabindex="disabled ? -1 : 0"
        :aria-disabled="disabled"
        @click="openSelector"
        @keydown.enter="openSelector"
        @keydown.space.prevent="openSelector"
      >
        <div v-if="selectedData" class="selected-item">
          <el-tag size="small" :type="getEntityTypeTag(selectedData.entityType)">
            {{ getEntityTypeLabel(selectedData.entityType) }}
          </el-tag>
          <span class="item-name">{{ getItemLabel(selectedData) }}</span>
          <el-button
            class="clear-icon"
            link
            aria-label="清除当前选择"
            title="清除当前选择"
            :disabled="disabled"
            @click.stop="clearSelection"
          >
            <el-icon><Close /></el-icon>
          </el-button>
        </div>
        <div v-else class="placeholder">{{ placeholder }}</div>
        <el-icon class="arrow-icon"><ArrowDown /></el-icon>
      </div>
    </template>
    
    <!-- 多选模式 -->
    <template v-else>
      <div
        class="selector-input multiple"
        role="button"
        :tabindex="disabled ? -1 : 0"
        :aria-disabled="disabled"
        @click="openSelector"
        @keydown.enter="openSelector"
        @keydown.space.prevent="openSelector"
      >
        <div v-if="selectedList.length > 0 && !ordered" class="selected-list">
          <el-tag
            v-for="item in selectedList"
            :key="item.id"
            :closable="!disabled"
            size="small"
            :type="getEntityTypeTag(item.entityType)"
            @close="removeSelection(item)"
          >
            {{ getItemLabel(item) }}
          </el-tag>
        </div>
        <div v-else class="placeholder">{{ ordered && selectedList.length ? '调整人员选择' : placeholder }}</div>
        <el-icon class="arrow-icon"><ArrowDown /></el-icon>
      </div>
      <ol v-if="ordered && selectedList.length" class="ordered-selection" aria-label="办理顺序">
        <li v-for="(item, index) in selectedList" :key="item.id">
          <span>{{ getItemLabel(item) }}</span>
          <el-button
            link
            :disabled="disabled || index === 0"
            :aria-label="`上移 ${getItemLabel(item)}`"
            @click="moveSelection(index, -1)"
          >上移</el-button>
          <el-button
            link
            :disabled="disabled || index === selectedList.length - 1"
            :aria-label="`下移 ${getItemLabel(item)}`"
            @click="moveSelection(index, 1)"
          >下移</el-button>
        </li>
      </ol>
    </template>

    <!-- 选择弹窗 -->
    <el-dialog
      v-model="dialogVisible"
      :title="dialogTitle"
      :width="useUnifiedList ? '85%' : multiple ? 'min(1040px, 94vw)' : '800px'"
      top="5vh"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
      class="entity-selector-dialog"
    >
      <AsyncEntityDataList
        v-if="useUnifiedList && (!pickerParameters || (dialogVisible && !pickerParameters.error))"
        :key="pickerParameterKey"
        :entity-code="effectiveEntityCode"
        :list-key="listKey"
        scene="FORM_PICKER"
        :context="listContext"
        :mapped-filter-parameters="mappedFilterParameters"
        :selection-mode="multiple ? 'MULTIPLE' : 'SINGLE'"
        :initial-selected-rows="selectedList"
        @confirm="handleRuntimeConfirm"
        @cancel="dialogVisible = false"
      />

      <div v-else-if="!useUnifiedList" class="selector-layout" :class="{ 'is-multiple': multiple }">
        <div class="selector-body">
          <!-- 实体类型标签（系统实体时显示） -->
          <div v-if="isSystemEntity" class="entity-type-bar">
            <el-tag :type="getEntityTypeTag(entityType)" size="large">
              {{ getEntityTypeLabel(entityType) }}
            </el-tag>
            <span class="type-desc">{{ getEntityTypeDesc(entityType) }}</span>
          </div>

          <!-- 搜索栏 -->
          <div class="search-bar">
            <el-input
              v-model="searchKeyword"
              placeholder="搜索名称或编码"
              clearable
              @keyup.enter="handleSearch"
            >
              <template #append>
                <el-button
                  aria-label="搜索可选记录"
                  title="搜索可选记录"
                  @click="handleSearch"
                >
                  <el-icon><Search /></el-icon>
                </el-button>
              </template>
            </el-input>
          </div>

          <!-- 数据表格 -->
          <el-table
            ref="tableRef"
            :data="tableData"
            v-loading="loading"
            row-key="id"
            max-height="360"
            style="width: 100%"
            @selection-change="handleSelectionChange"
            @row-click="handleRowClick"
          >
            <el-table-column v-if="multiple" type="selection" width="55" />
            <el-table-column prop="name" label="名称" min-width="150" />
            <el-table-column prop="code" label="编码" width="120" />
            <template v-if="entityType === 'USER' && !dataSource">
              <el-table-column prop="orgName" label="所属组织" min-width="140" show-overflow-tooltip>
                <template #default="{ row }">{{ row.orgName || '—' }}</template>
              </el-table-column>
              <el-table-column prop="deptName" label="所属部门" min-width="140" show-overflow-tooltip>
                <template #default="{ row }">{{ row.deptName || '—' }}</template>
              </el-table-column>
            </template>
            <el-table-column prop="status" label="状态" width="80">
              <template #default="{ row }">
                <el-tag v-if="isDeletedRow(row)" size="small" type="info">已删除</el-tag>
                <el-tag v-else-if="row.status !== null && row.status !== undefined && row.status !== ''" size="small" :type="getStatusType(row.status)">
                  {{ getStatusLabel(row.status) }}
                </el-tag>
              </template>
            </el-table-column>
            <el-table-column v-if="!multiple" label="操作" width="80">
              <template #default="{ row }">
                <el-button link type="primary" :disabled="disabled || loading" @click.stop="selectRow(row)">
                  选择
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <!-- 分页 -->
          <div class="pagination">
            <el-pagination
              v-model:current-page="pageNum"
              v-model:page-size="pageSize"
              :total="total"
              :page-sizes="[10, 20, 50]"
              layout="total, sizes, prev, pager, next"
              @size-change="handleSizeChange"
              @current-change="handleCurrentChange"
            />
          </div>
        </div>

        <aside v-if="multiple" class="selected-records">
          <div class="selected-records-header">
            <div>
              <strong>已选数据</strong>
              <span>{{ selectedRows.length }} 条</span>
            </div>
            <el-button
              v-if="selectedRows.length"
              link
              type="primary"
              :disabled="disabled"
              @click="clearDraftSelection"
            >
              清空
            </el-button>
          </div>
          <el-scrollbar class="selected-records-scrollbar" height="360px">
            <el-empty
              v-if="selectedRows.length === 0"
              description="尚未选择数据"
              :image-size="72"
            />
            <div v-else class="selected-record-list">
              <div
                v-for="item in selectedRows"
                :key="item.id"
                class="selected-record-item"
              >
                <div>
                  <strong>{{ getItemLabel(item) }}</strong>
                  <span>{{ getItemSecondary(item) }}</span>
                </div>
                <el-button
                  circle
                  text
                  title="移除"
                  :disabled="disabled"
                  @click="removeDraftSelection(item)"
                >
                  <el-icon><Close /></el-icon>
                </el-button>
              </div>
            </div>
          </el-scrollbar>
        </aside>
      </div>

      <template v-if="!useUnifiedList" #footer>
        <div class="dialog-footer">
          <el-button @click="dialogVisible = false">取消</el-button>
          <el-button v-if="multiple" type="primary" :disabled="disabled || loading" @click="confirmSelection">
            确认选择 ({{ selectedRows.length }})
          </el-button>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, watch, nextTick, computed, defineAsyncComponent } from 'vue'
import { ArrowDown, Close, Search } from '@element-plus/icons-vue'
import { ElMessage, useFormSize } from 'element-plus'
import {
  resolveRuntimeEntitySelectionReference
} from '@flow/workflow-core/entity-selection-mapping'
import {
  normalizeRecordSelection,
  refreshRecordPageSelection,
  reconcileRecordPageSelection,
  recordSelectionIds,
  recordSelectionValues,
  removeRecordSelection
} from '@flow/workflow-core/entity-record-selection'
import request from '@/utils/request'
import { entityListRuntimeApi } from '@/api/entityListRuntime'
import { resolveListFilterParameters } from '@flow/workflow-core/page-parameters'

const props = defineProps({
  // 实体类型：CUSTOM(用户实体)/USER/DEPT/ROLE/GROUP；POSITION 由流程设计数据源提供。
  entityType: {
    type: String,
    required: true
  },
  // 实体编码（仅 CUSTOM 类型时必填）
  entityCode: {
    type: String,
    default: null
  },
  // 目标实体ID（当 entityCode 为空时，用于后端查询 entityCode）
  refEntityId: {
    type: String,
    default: null
  },
  listKey: {
    type: String,
    default: ''
  },
  runtimeEntityCode: {
    type: String,
    default: ''
  },
  context: {
    type: Object,
    default: () => ({})
  },
  pickerParameters: {
    type: Object,
    default: null
  },
  // 是否多选
  multiple: {
    type: Boolean,
    default: false
  },
  ordered: {
    type: Boolean,
    default: false
  },
  // 当前值（单选为id，多选为id数组）
  modelValue: {
    type: [String, Array],
    default: null
  },
  valueKey: {
    type: String,
    default: 'id',
    validator: value => ['id', 'code'].includes(value)
  },
  title: {
    type: String,
    default: ''
  },
  // 占位文本
  placeholder: {
    type: String,
    default: '请选择'
  },
  // 是否禁用
  disabled: {
    type: Boolean,
    default: false
  },
  // 流程配置只允许新增启用记录，同时保留历史编码供回显和显式移除。
  enabledOnly: {
    type: Boolean,
    default: false
  },
  // 专用范围可覆盖通用实体接口；list 返回 { records, total }，batch 返回标准实体记录数组。
  dataSource: {
    type: Object,
    default: null
  }
})

const emit = defineEmits(['update:modelValue', 'change'])
const AsyncEntityDataList = defineAsyncComponent(() => import('@/views/entity/EntityDataList.vue'))

// 触发框由自定义 DOM 渲染，主动读取与 Element Plus 原生输入框相同的尺寸上下文。
const formSize = useFormSize()

// 计算属性
const isSystemEntity = computed(() => props.entityType !== 'CUSTOM')
const customReference = computed(() =>
  resolveRuntimeEntitySelectionReference(props)
)
const effectiveEntityCode = computed(() =>
  customReference.value.entityCode
)
const effectiveRefEntityId = computed(() =>
  customReference.value.refEntityId
)
const useUnifiedList = computed(() =>
  !props.dataSource
  && props.entityType === 'CUSTOM'
  && !!effectiveEntityCode.value
  && !!props.listKey
)
const mappedFilterParameters = computed(() => Object.keys(props.pickerParameters?.parameters || {}))
const pickerParameterKey = computed(() => props.pickerParameters
  ? JSON.stringify([effectiveEntityCode.value, props.listKey, props.pickerParameters])
  : '')
const listContext = computed(() => props.pickerParameters
  ? { ...props.context, params: { ...(props.context.params || props.context.parameters), ...props.pickerParameters.parameters } }
  : props.context)
const dialogTitle = computed(() => {
  if (props.title) return props.title
  const typeMap = {
    'CUSTOM': '选择数据',
    'USER': '选择用户',
    'DEPT': '选择部门',
    'ROLE': '选择角色',
    'GROUP': '选择用户组',
    'POSITION': '选择职务'
  }
  return typeMap[props.entityType] || '选择数据'
})

// 弹窗状态
const dialogVisible = ref(false)
const loading = ref(false)

// 搜索和分页
const searchKeyword = ref('')
const pageNum = ref(1)
const pageSize = ref(10)
const total = ref(0)
const tableData = ref([])

// 选择状态
const selectedData = ref(null)
const selectedList = ref([])
const selectedRows = ref([])
const tableRef = ref(null)
const restoringPageSelection = ref(false)
// 列表和回显请求分别计数，切换搜索、当前值或数据源后旧响应不能覆盖新的身份范围。
let listRequestId = 0
let selectedRequestId = 0
let openRequestId = 0
let openedPickerParameterKey = ''
let selectionRestoreId = 0

// 监听值变化
watch(() => [props.modelValue, props.dataSource, props.valueKey, props.entityType,
  effectiveEntityCode.value, effectiveRefEntityId.value, pickerParameterKey.value, props.context?.runtimeContext], ([val]) => {
  const hasValue = Array.isArray(val)
    ? val.length > 0
    : val !== null && val !== undefined && val !== ''
  if (hasValue) {
    loadSelectedData()
  } else {
    selectedRequestId += 1
    selectedData.value = null
    selectedList.value = []
    selectedRows.value = []
  }
}, { immediate: true })

watch(() => props.dataSource, () => {
  listRequestId += 1
  tableData.value = []
  total.value = 0
  loading.value = false
  selectedRows.value = []
  if (dialogVisible.value && !useUnifiedList.value) loadData()
})

watch(() => props.disabled, (disabled) => {
  if (disabled) {
    openRequestId += 1
    dialogVisible.value = false
  }
})

// 来源值变化时作废弹窗中的选择草稿和未完成的打开操作，避免确认上一批候选。
watch(pickerParameterKey, () => {
  openRequestId += 1
  dialogVisible.value = false
})

watch(dialogVisible, (visible) => {
  if (!visible) {
    listRequestId += 1
    loading.value = false
  }
})

/** 用候选列表校验回显记录，列表固定条件与字段映射都继续生效。 */
async function resolvePublishedSelections(values) {
  const entityCode = effectiveEntityCode.value
  const listKey = props.listKey
  const scene = 'FORM_PICKER'
  const runtimeContext = listContext.value.runtimeContext
  const schema = await entityListRuntimeApi.getSchema(entityCode, listKey, scene, { runtimeContext })
  const parameters = resolveListFilterParameters(schema.viewConfig,
    listContext.value.params || listContext.value.parameters, mappedFilterParameters.value)
  const pages = await Promise.all(values.map(value => entityListRuntimeApi.query(entityCode, listKey, {
    scene, runtimeContext, configHash: schema.configHash, context: { parameters },
    selectionRecordId: String(selectionValue(value) ?? value)
  })))
  return pages.flatMap(page => Array.isArray(page) ? page : page.records || page.list || page.rows || [])
}

// 加载已选择的数据（用于回显）
async function loadSelectedData() {
  const requestId = ++selectedRequestId
  if (!props.entityType) return

  // 多选模式：如果 modelValue 已经是对象数组（含 name），直接回显，不去后台
  if (!useUnifiedList.value && props.multiple && Array.isArray(props.modelValue) && props.modelValue.length > 0) {
    const first = props.modelValue[0]
    if (first && typeof first === 'object' && (first.name || first.code)) {
      selectedList.value = props.modelValue.map(item => ({
        ...item,
        id: item.id || item,
        name: item.name || item.code || item.id,
        code: item.code,
        entityType: item.entityType || props.entityType
      }))
      return
    }
  }

  // 单选模式：如果 modelValue 已经是对象（含 name），直接回显
  if (!useUnifiedList.value && !props.multiple && props.modelValue && typeof props.modelValue === 'object') {
    selectedData.value = {
      ...props.modelValue,
      id: props.modelValue.id,
      name: props.modelValue.name || props.modelValue.code || props.modelValue.id,
      code: props.modelValue.code,
      entityType: props.modelValue.entityType || props.entityType
    }
    return
  }

  // 纯 ID 模式：去后台查询详情
  if (
    !props.dataSource
    && props.entityType === 'CUSTOM'
    && !effectiveEntityCode.value
    && !effectiveRefEntityId.value
  ) {
    return
  }

  try {
    const values = (props.multiple && Array.isArray(props.modelValue)
      ? props.modelValue : [props.modelValue])
      .filter(value => value !== null && value !== undefined && value !== '')

    if (!values.length) return

    const params = new URLSearchParams({
      ids: '',
      valueKey: props.valueKey
    })
    if (props.entityType === 'CUSTOM') {
      if (effectiveEntityCode.value) {
        params.append('entityCode', effectiveEntityCode.value)
      } else if (effectiveRefEntityId.value) {
        params.append('refEntityId', effectiveRefEntityId.value)
      }
    }

    // 传入专用数据源后不得再回退通用目录，否则离职、禁用等来源身份会被错误过滤。
    let records
    if (useUnifiedList.value) {
      records = await resolvePublishedSelections(values)
    } else if (props.dataSource) {
      records = await props.dataSource.batch(values, props.valueKey)
    } else {
      records = []
      // 大量任职人必须分批回显，避免受代理或应用服务器的 URL 长度限制。
      const batchSize = props.entityType === 'USER' || props.enabledOnly ? 50 : values.length
      for (let index = 0; index < values.length; index += batchSize) {
        params.set('ids', values.slice(index, index + batchSize).join(','))
        const batch = await request.get(`/entity-selector/${props.entityType}/batch?${params}`)
        if (requestId !== selectedRequestId) return
        records.push(...(batch || []))
      }
    }
    if (requestId !== selectedRequestId) return

    if (props.enabledOnly || props.ordered || useUnifiedList.value) {
      // 回显可能缺少已删除或已经不可见的记录。保留原值占位，避免增选时悄悄覆盖旧配置。
      const recordsByValue = new Map((records || []).map(row => [selectionValue(row), row]))
      records = values.map(value => selectionValue(value) ?? value).map(value => recordsByValue.get(String(value)) || {
        id: props.valueKey === 'id' ? String(value) : `unavailable:${value}`,
        code: String(value),
        name: `${value}（已不可用）`,
        entityType: props.entityType
      })
    }

    if (props.multiple) {
      selectedList.value = records || []
    } else {
      selectedData.value = records?.[0] || null
    }
  } catch (e) {
    if (requestId !== selectedRequestId) return
    selectedData.value = null
    selectedList.value = []
    console.error('加载已选数据失败:', e)
    return false
  }
}

// 打开选择器
async function openSelector() {
  if (props.disabled) return
  if (props.pickerParameters?.error || (props.pickerParameters && !useUnifiedList.value)) {
    ElMessage.warning(props.pickerParameters?.error || '列表参数映射需要有效的已发布选择列表')
    return
  }
  const requestId = ++openRequestId
  const scope = pickerParameterKey.value
  // 已选集合加载失败时停止编辑，避免用空集合确认后覆盖现有人员。
  if (await loadSelectedData() === false) return
  if (props.disabled || requestId !== openRequestId || scope !== pickerParameterKey.value) return
  selectedRows.value = normalizeRecordSelection(selectedList.value)
  openedPickerParameterKey = scope
  dialogVisible.value = true
  if (useUnifiedList.value) {
    return
  }
  pageNum.value = 1
  searchKeyword.value = ''
  await loadData()
}

function handleRuntimeConfirm(rows) {
  if (props.disabled || openedPickerParameterKey !== pickerParameterKey.value
      || (props.pickerParameters && !dialogVisible.value)) return
  const selected = Array.isArray(rows) ? rows : []
  if (props.multiple) {
    selectedList.value = selected
    emit('update:modelValue', recordSelectionValues(selected, props.valueKey))
    emit('change', selected)
  } else {
    const row = selected[0] || null
    selectedData.value = row
    emit('update:modelValue', selectionValue(row))
    emit('change', row)
  }
  dialogVisible.value = false
}

// 加载数据
async function loadData() {
  const requestId = ++listRequestId
  loading.value = true
  // 请求期间保留总数，避免分页组件把正在加载的页码修正回第 1 页。
  // 旧可选行立即清空，防止误选上一次查询的记录。
  tableData.value = []
  // CUSTOM 类型必须配置 entityCode 或 refEntityId
  if (
    !props.dataSource
    && props.entityType === 'CUSTOM'
    && !effectiveEntityCode.value
    && !effectiveRefEntityId.value
  ) {
    ElMessage.warning('该实体引用字段未配置目标实体，请先配置')
    loading.value = false
    return
  }

  try {
    const params = new URLSearchParams({
      pageNum: pageNum.value,
      pageSize: pageSize.value
    })
    if (searchKeyword.value) {
      params.append('keyword', searchKeyword.value)
    }
    if (props.enabledOnly) {
      params.append('enabledOnly', 'true')
    }
    if (props.entityType === 'CUSTOM') {
      if (effectiveEntityCode.value) {
        params.append('entityCode', effectiveEntityCode.value)
      } else if (effectiveRefEntityId.value) {
        params.append('refEntityId', effectiveRefEntityId.value)
      }
    }
    
    // 默认选择器统一走实体查询；业务筛选范围由已发布的选择列表配置。
    const result = props.dataSource
      ? await props.dataSource.list({ pageNum: pageNum.value, pageSize: pageSize.value, keyword: searchKeyword.value })
      : await request.get(`/entity-selector/${props.entityType}?${params}`)
    if (requestId !== listRequestId) return
    tableData.value = result?.records || result?.list || []
    total.value = result?.total || 0
    await restoreCurrentPageSelection(requestId)
  } catch (e) {
    if (requestId !== listRequestId) return
    tableData.value = []
    total.value = 0
    ElMessage.error('加载数据失败')
  } finally {
    if (requestId === listRequestId) loading.value = false
  }
}

// 搜索
function handleSearch() {
  pageNum.value = 1
  loadData()
}

// 分页
function handleSizeChange(val) {
  pageSize.value = val
  loadData()
}

function handleCurrentChange(val) {
  pageNum.value = val
  loadData()
}

// 选择变化（多选）
function handleSelectionChange(rows) {
  if (props.disabled || loading.value || restoringPageSelection.value) return
  selectedRows.value = reconcileRecordPageSelection(
    selectedRows.value,
    tableData.value,
    rows
  )
}

// 点击行（单选）
function handleRowClick(row) {
  if (props.disabled || loading.value) return
  if (props.multiple) {
    tableRef.value?.toggleRowSelection(row)
    return
  }
  selectRow(row)
}

// 选择单行
function selectRow(row) {
  if (props.disabled || loading.value) return
  selectedRequestId += 1
  selectedData.value = row
  emit('update:modelValue', selectionValue(row))
  emit('change', row)
  dialogVisible.value = false
}

// 确认选择（多选）
function confirmSelection() {
  if (props.disabled || loading.value) return
  selectedRequestId += 1
  selectedRows.value = normalizeRecordSelection(selectedRows.value)
  const values = recordSelectionValues(selectedRows.value, props.valueKey)
  selectedList.value = selectedRows.value.map(item => ({ ...item }))
  emit('update:modelValue', values)
  emit('change', selectedRows.value)
  dialogVisible.value = false
}

// 清除选择（单选）
function clearSelection() {
  if (props.disabled) return
  selectedRequestId += 1
  selectedData.value = null
  emit('update:modelValue', null)
  emit('change', null)
}

// 移除选择（多选）
function removeSelection(item) {
  if (props.disabled) return
  selectedRequestId += 1
  selectedList.value = removeRecordSelection(selectedList.value, item)
  const values = recordSelectionValues(selectedList.value, props.valueKey)
  emit('update:modelValue', values)
  emit('change', selectedList.value)
}

/** 调整绑定值中的人员顺序，选择弹窗下次打开时也从该顺序恢复。 */
function moveSelection(index, offset) {
  const target = index + offset
  if (props.disabled || target < 0 || target >= selectedList.value.length) return
  selectedRequestId += 1
  const rows = [...selectedList.value]
  const [moved] = rows.splice(index, 1)
  rows.splice(target, 0, moved)
  selectedList.value = rows
  emit('update:modelValue', recordSelectionValues(rows, props.valueKey))
  emit('change', rows)
}

function selectionValue(item) {
  if (!item) return null
  const value = item[props.valueKey]
  return value == null || value === '' ? null : String(value)
}

async function restoreCurrentPageSelection(requestId = listRequestId) {
  if (!props.multiple || !tableRef.value) return
  const restoreId = ++selectionRestoreId
  restoringPageSelection.value = true
  try {
    await nextTick()
    if (requestId !== listRequestId || restoreId !== selectionRestoreId) return
    selectedRows.value = refreshRecordPageSelection(selectedRows.value, tableData.value)
    tableRef.value?.clearSelection()
    const selectedIds = new Set(recordSelectionIds(selectedRows.value))
    tableData.value.forEach(row => {
      if (selectedIds.has(String(row.id))) tableRef.value?.toggleRowSelection(row, true)
    })
    await nextTick()
  } finally {
    if (restoreId === selectionRestoreId) restoringPageSelection.value = false
  }
}

async function removeDraftSelection(item) {
  if (props.disabled) return
  selectedRows.value = removeRecordSelection(selectedRows.value, item)
  await restoreCurrentPageSelection()
}

async function clearDraftSelection() {
  if (props.disabled) return
  selectedRows.value = []
  await restoreCurrentPageSelection()
}

// 获取实体类型标签
function getEntityTypeLabel(type) {
  const map = {
    'CUSTOM': '实体',
    'USER': '用户',
    'DEPT': '部门',
    'ROLE': '角色',
    'GROUP': '用户组',
    'POSITION': '职务'
  }
  return map[type] || type
}

function getEntityTypeTag(type) {
  const map = {
    'CUSTOM': undefined,
    'USER': 'primary',
    'DEPT': 'success',
    'ROLE': 'warning',
    'GROUP': 'info',
    'POSITION': 'info'
  }
  return map[type]
}

function getEntityTypeDesc(type) {
  const map = {
    'CUSTOM': '用户自定义业务实体',
    'USER': '系统用户',
    'DEPT': '组织架构部门',
    'ROLE': '系统角色',
    'GROUP': '用户组',
    'POSITION': '组织职务'
  }
  return map[type] || ''
}

function getItemLabel(item) {
  return item?.name
    || item?.code
    || item?.id
    || '未命名记录'
}

function getItemSecondary(item) {
  return item?.code || item?.id || ''
}

/** 删除是独立维度；不篡改原 status，以便业务回调仍能校验真实账号状态。 */
function isDeletedRow(row) {
  return row?.deleted === true || row?.deleted === 1 || row?.deleted === '1'
}

function getStatusLabel(status) {
  const map = {
    '0': '启用',
    '1': '禁用',
    DRAFT: '草稿',
    PENDING: '审批中',
    APPROVED: '已通过',
    REJECTED: '已驳回',
    COMPLETED: '已完成'
  }
  return map[String(status)] || '未知状态'
}

// 获取状态样式
function getStatusType(status) {
  const map = {
    '0': 'success',
    '1': 'info',
    'DRAFT': 'info',
    'PENDING': 'warning',
    'APPROVED': 'success',
    'REJECTED': 'danger',
    'COMPLETED': 'success'
  }
  return map[status] || ''
}
</script>

<style scoped src="./entity-selector.css"></style>
