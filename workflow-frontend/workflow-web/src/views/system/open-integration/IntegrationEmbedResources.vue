<template>
  <div v-loading="loading">
    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" />
    <el-form v-else label-position="top" @submit.prevent="save">
      <div v-for="(row, index) in rows" :key="row.key" class="resource-row">
        <el-form-item label="实体">
          <EntityDefinitionPicker
            :model-value="row.entityCode"
            :option-source="entityOptions"
            :query="publishedEntityQuery"
            :exclude-values="rows.filter(other => other !== row && other.entityCode).map(other => other.entityCode)"
            :clearable="false"
            title="选择已发布实体"
            placeholder="选择已发布实体"
            @change="entityCode => changeEntity(row, entityCode)"
          />
        </el-form-item>
        <el-form-item label="表单和列表">
          <el-select
            v-model="row.targets" multiple filterable clearable collapse-tags
            :disabled="!row.entityCode || row.loading || Boolean(row.error)" :loading="row.loading"
            :placeholder="row.entityCode ? '留空授权整个实体' : '先选择实体'"
          >
            <el-option v-for="target in row.options" :key="target.target"
                       :label="`${target.name}（${target.target.startsWith('list:') ? '列表' : '表单'}）`"
                       :value="target.target" />
          </el-select>
          <div v-if="row.error" class="resource-help">
            {{ row.error }}
            <el-button link type="primary" @click="loadTargets(row)">重试</el-button>
          </div>
          <div v-else-if="row.entityCode && !row.targets.length" class="resource-help">
            已选整个实体，包含后续发布的表单和列表
          </div>
        </el-form-item>
        <el-button link type="danger" class="remove-resource" @click="rows.splice(index, 1)">移除</el-button>
      </div>
      <el-button @click="addRow">添加实体</el-button>

      <el-collapse v-model="openSettings" class="connection-settings">
        <el-collapse-item title="接入设置" name="settings">
          <el-form-item label="宿主来源">
            <el-input v-model.trim="settings.parentOrigin" placeholder="https://portal.example.com" />
          </el-form-item>
          <el-form-item label="用户来源">
            <el-input v-model.trim="settings.sourceCode" placeholder="用户同步使用的来源编码" />
          </el-form-item>
          <el-form-item label="身份加密密钥">
            <el-input v-model.trim="settings.identityKey" type="password" show-password autocomplete="new-password"
                      :placeholder="settings.keyConfigured ? '已配置，留空继续使用' : 'Base64 编码的 32 字节密钥'" />
          </el-form-item>
        </el-collapse-item>
      </el-collapse>

      <el-button type="primary" native-type="submit" :loading="saving" :disabled="loading || rows.some(row => row.loading || row.error)">保存</el-button>
    </el-form>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { integrationEmbedApi } from '@/api/system/openIntegration'
import EntityDefinitionPicker from '@/components/EntityDefinitionPicker.vue'

const props = defineProps({ applicationId: { type: String, required: true } })
const rows = ref([])
const publishedEntityQuery = { status: 'PUBLISHED' }
const entityOptions = {
  getOptions({ keyword, lifecycleMode, pageNum, pageSize }) {
    return integrationEmbedApi.entities(props.applicationId, { keyword, lifecycleMode, pageNum, pageSize })
  },
  async resolveOptions({ entityCodes: [entityCode] }) {
    const page = await integrationEmbedApi.entities(props.applicationId, { entityCode, pageSize: 1 })
    return page.records
  }
}
const openSettings = ref(['settings'])
const settings = reactive({ version: 0, sourceCode: '', parentOrigin: '', identityKey: '', keyConfigured: false })
const loading = ref(true)
const saving = ref(false)
const loadError = ref('')
let rowKey = 0

function addRow(rule = {}) {
  const row = reactive({
    key: ++rowKey, entityCode: rule.entityCode || '', targets: [...(rule.targets || [])],
    options: [], sequence: 0, loading: false, error: ''
  })
  rows.value.push(row)
  if (row.entityCode) loadTargets(row)
}

function changeEntity(row, entityCode) {
  // 确认原来的实体时保留已勾选资源，只有实际切换才清空上一实体的选择。
  if (row.entityCode === entityCode) return
  row.entityCode = entityCode
  row.targets = []
  loadTargets(row)
}

async function loadTargets(row) {
  const sequence = ++row.sequence
  const entityCode = row.entityCode
  row.options = []
  row.error = ''
  row.loading = Boolean(entityCode)
  if (!entityCode) return
  try {
    const options = await integrationEmbedApi.targets(props.applicationId, entityCode)
    if (sequence === row.sequence) row.options = options
  } catch (error) {
    if (sequence === row.sequence) row.error = error.message || '资源加载失败'
  } finally {
    if (sequence === row.sequence) row.loading = false
  }
}

onMounted(async () => {
  try {
    const config = await integrationEmbedApi.get(props.applicationId)
    Object.assign(settings, config.settings)
    config.rules.forEach(addRow)
  } catch (error) {
    loadError.value = error.message || '嵌入配置加载失败'
  } finally {
    loading.value = false
  }
})

async function save() {
  if (saving.value || rows.value.some(row => row.loading || row.error)) return
  const entities = rows.value.map(row => row.entityCode)
  if (entities.some(entity => !entity) || new Set(entities).size !== entities.length) {
    ElMessage.warning('请为每行选择实体，同一实体只配置一次')
    return
  }
  if (entities.length && (!settings.parentOrigin || !settings.sourceCode || (!settings.keyConfigured && !settings.identityKey))) {
    openSettings.value = ['settings']
    ElMessage.warning('请在接入设置中填写宿主来源、用户来源和身份加密密钥')
    return
  }
  saving.value = true
  try {
    const config = await integrationEmbedApi.save(props.applicationId, {
      expectedVersion: settings.version,
      sourceCode: settings.sourceCode || null,
      parentOrigin: settings.parentOrigin || null,
      identityKey: settings.identityKey || null,
      rules: rows.value.map(row => ({ entityCode: row.entityCode, targets: [...row.targets] }))
    })
    Object.assign(settings, config.settings, { identityKey: '' })
    ElMessage.success('嵌入资源已保存')
  } catch (error) {
    ElMessage.error(error.message || '保存失败')
  } finally {
    saving.value = false
  }
}
</script>

<style scoped>
.resource-row { display: grid; grid-template-columns: 1fr 1.3fr auto; gap: 12px; align-items: start; }
.resource-row :deep(.el-select) { width: 100%; }
.remove-resource { margin-top: 30px; }
.resource-help { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.5; margin-top: 6px; }
.connection-settings { margin: 18px 0; }
@media (max-width: 575px) {
  .resource-row { grid-template-columns: 1fr; gap: 0; margin-bottom: 12px; }
  .remove-resource { justify-self: start; margin: 0; }
}
</style>
