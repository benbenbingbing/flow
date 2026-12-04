<template>
  <div class="list-entry-scope-row">
    <div class="list-entry-scope-selector"><slot /></div>
    <el-button
      v-if="coordinates"
      type="primary"
      link
      :loading="loading"
      :disabled="saving"
      :aria-label="`配置入口数据权限，${buttonLabel}`"
      title="配置入口数据权限"
      @click="open"
    >
      {{ buttonLabel }}
    </el-button>
    <el-dialog v-model="visible" title="入口数据权限" append-to-body width="520px">
      <div v-loading="loading">
        <el-alert v-if="error" :title="error" type="error" :closable="false" />
        <template v-else>
          <el-radio-group v-model="override">
            <el-radio :value="false">使用列表默认</el-radio>
            <el-radio :value="true">单独设置</el-radio>
          </el-radio-group>
          <el-select v-if="override" v-model="selected" multiple filterable placeholder="选择数据权限规则" style="width: 100%">
            <el-option v-for="item in options" :key="item.policyKey" :value="item.policyKey" :label="item.policyName" />
          </el-select>
        </template>
      </div>
      <template #footer>
        <el-button @click="visible = false">取消</el-button>
        <el-button type="primary" :loading="saving" :disabled="loading || !!error || (override && !selected.length)" @click="save">保存并生效</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import request from '@/utils/request'

const props = defineProps({ ownerType: String, ownerId: [String, Number], entryKey: String, entityCode: String, listKey: String })
const visible = ref(false), loading = ref(false), saving = ref(false), error = ref('')
const override = ref(false), selected = ref([]), options = ref([])
// 按钮反映服务器上的绑定，弹窗里的更改在保存成功前只作为草稿。
const savedOverride = ref()
const coordinates = computed(() => props.ownerType && props.ownerId && props.entryKey && props.entityCode && props.listKey
  ? { ownerType: props.ownerType, ownerId: String(props.ownerId), entryKey: props.entryKey, entityCode: props.entityCode, listKey: props.listKey }
  : null)
const buttonLabel = computed(() => {
  if (savedOverride.value === undefined) return error.value ? '权限状态未知' : '读取权限'
  return savedOverride.value ? '数据范围(已设置)' : '数据范围(默认)'
})

watch(coordinates, (params) => {
  visible.value = false
  loading.value = false
  error.value = ''
  savedOverride.value = undefined
  if (params) void load(params)
}, { immediate: true })

/** 列表切换后丢弃旧请求结果。每次打开弹窗重新读取规则目录与入口绑定。 */
async function load(params) {
  loading.value = true
  error.value = ''
  try {
    const configuration = await request.get('/entity-list-entry-scopes', { params, silentError: true })
    if (coordinates.value !== params) return
    options.value = configuration?.policies || []
    selected.value = configuration?.selection?.policyKeys || []
    savedOverride.value = selected.value.length > 0
    override.value = savedOverride.value
  } catch (cause) {
    if (coordinates.value === params) {
      savedOverride.value = undefined
      error.value = cause?.message || '无法读取入口数据权限'
    }
  } finally {
    if (coordinates.value === params) loading.value = false
  }
}

function open() {
  if (!coordinates.value || loading.value || saving.value) return
  visible.value = true
  void load(coordinates.value)
}

/** 保存当前入口的规则。等待期间切换列表时，保留新列表的按钮和弹窗状态。 */
async function save() {
  const params = coordinates.value
  if (!params || loading.value || saving.value || error.value) return
  const { entityCode, listKey, ...entry } = params
  const policyKeys = override.value ? [...selected.value] : []
  saving.value = true
  try {
    await request.post('/entity-list-entry-scopes/save', { entry, selection: { entityCode, listKey, policyKeys } })
    if (coordinates.value === params) {
      savedOverride.value = policyKeys.length > 0
      visible.value = false
      ElMessage.success('入口数据权限已保存')
    }
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.list-entry-scope-row {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  min-width: 0;
}

.list-entry-scope-selector {
  flex: 1;
  min-width: 0;
}

.list-entry-scope-selector :deep(.el-select) {
  width: 100%;
}

.list-entry-scope-row > .el-button {
  flex-shrink: 0;
}
</style>
