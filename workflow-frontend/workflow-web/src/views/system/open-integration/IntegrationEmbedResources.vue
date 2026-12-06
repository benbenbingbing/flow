<template>
  <div v-loading="loading">
    <el-alert v-if="loadError" :title="loadError" type="error" :closable="false" />
    <el-form v-else label-position="top" @submit.prevent="save">
      <el-form-item label="实体">
        <EntityDefinitionPicker
          v-model="entityCodes"
          multiple
          :option-source="entityOptions"
          :query="publishedEntityQuery"
          :disabled="loading || saving"
          :clearable="false"
          title="选择已发布实体"
          placeholder="选择已发布实体"
        />
      </el-form-item>

      <el-collapse v-model="openSettings" class="connection-settings">
        <el-collapse-item title="接入设置" name="settings">
          <el-form-item label="宿主来源">
            <el-input v-model.trim="settings.parentOrigin" placeholder="https://portal.example.com"
                      :aria-describedby="`${helpId}-origin`" />
            <div :id="`${helpId}-origin`" class="field-help">
              Flow 只允许这个网页来源嵌入。填写接入方网页的 HTTPS Origin（协议、域名、非默认端口），与后端传入的 parentOrigin 一致。
            </div>
          </el-form-item>
          <el-form-item label="用户来源">
            <el-input v-model.trim="settings.sourceCode" placeholder="用户同步使用的来源编码"
                      :aria-describedby="`${helpId}-source`" />
            <div :id="`${helpId}-source`" class="field-help">
              填写用户同步时使用的来源编码。Flow 用它和接入方后端传入的外部用户 ID 找到对应的 Flow 账户。
            </div>
          </el-form-item>
          <el-form-item label="身份加密密钥">
            <el-input v-model.trim="settings.identityKey" type="password" show-password autocomplete="new-password"
                      :aria-describedby="`${helpId}-key`"
                      :placeholder="settings.keyConfigured ? '已配置，留空继续使用' : 'Base64 编码的 32 字节密钥'" />
            <div :id="`${helpId}-key`" class="field-help">
              接入方后端用它加密用户身份，Flow 用同一密钥解密。填写 32 个随机字节的 Base64 值，已配置时留空可沿用。
            </div>
          </el-form-item>
        </el-collapse-item>
      </el-collapse>

      <el-button type="primary" native-type="submit" :loading="saving" :disabled="loading">保存</el-button>
    </el-form>
  </div>
</template>

<script setup>
import { onMounted, reactive, ref, useId } from 'vue'
import { ElMessage } from 'element-plus'
import { integrationEmbedApi } from '@/api/system/openIntegration'
import EntityDefinitionPicker from '@/components/EntityDefinitionPicker.vue'

const props = defineProps({ applicationId: { type: String, required: true } })
const helpId = useId()
const entityCodes = ref([])
const publishedEntityQuery = { status: 'PUBLISHED' }
const optionsByCode = new Map()
const entityOptions = {
  async getOptions({ keyword, lifecycleMode, pageNum, pageSize }) {
    const page = await integrationEmbedApi.entities(props.applicationId, { keyword, lifecycleMode, pageNum, pageSize })
    page.records.forEach(option => optionsByCode.set(option.entityCode, option))
    return page
  },
  // 已浏览的实体直接用于回显，其余按编码查询，沿用嵌入管理权限。单个实体查询失败时仍保留其他实体的名称。
  async resolveOptions({ entityCodes }) {
    const unresolvedCodes = entityCodes.filter(code => !optionsByCode.has(code))
    await Promise.allSettled(unresolvedCodes.map(async entityCode => {
      const page = await integrationEmbedApi.entities(props.applicationId, { entityCode, pageSize: 1 })
      const option = page.records[0]
      if (option) optionsByCode.set(entityCode, option)
    }))
    return entityCodes.map(code => optionsByCode.get(code)).filter(Boolean)
  }
}
const openSettings = ref(['settings'])
const settings = reactive({ version: 0, sourceCode: '', parentOrigin: '', identityKey: '', keyConfigured: false })
const loading = ref(true)
const saving = ref(false)
const loadError = ref('')

onMounted(async () => {
  try {
    const config = await integrationEmbedApi.get(props.applicationId)
    Object.assign(settings, config.settings)
    entityCodes.value = config.entityCodes
  } catch (error) {
    loadError.value = error.message || '嵌入配置加载失败'
  } finally {
    loading.value = false
  }
})

/** 将确认后的实体清单和接入设置一起提交，包含空清单以支持撤销所有实体授权。 */
async function save() {
  if (loading.value || saving.value) return
  const entities = entityCodes.value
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
      entityCodes: entities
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
.field-help { color: var(--el-text-color-secondary); font-size: 12px; line-height: 1.5; margin-top: 6px; }
.connection-settings { margin: 18px 0; }
</style>
