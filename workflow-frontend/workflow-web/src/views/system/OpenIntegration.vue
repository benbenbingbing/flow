<template>
  <div class="integration-page">
    <div class="page-toolbar">
      <div>
        <h2>接入系统列表</h2>
      </div>
      <div class="toolbar-actions">
        <el-button :loading="loading" @click="loadApplications">
          <el-icon><Refresh /></el-icon>
          刷新
        </el-button>
        <el-button v-if="canManage" type="primary" @click="openCreate">
          <el-icon><Plus /></el-icon>
          新建系统
        </el-button>
      </div>
    </div>

    <PageState
      v-if="loadError"
      type="error"
      title="接入应用加载失败"
      :description="loadError"
      retryable
      @retry="loadApplications"
    />

    <template v-else>
      <el-input v-model="keyword" clearable class="system-search"
                placeholder="搜索系统名称、Application ID 或 Client ID">
        <template #prefix><el-icon><Search /></el-icon></template>
      </el-input>
      <el-table v-loading="loading" :data="filteredApplications" row-key="id" border empty-text="暂无接入系统">
        <el-table-column prop="applicationName" label="系统名称" min-width="180" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status)">{{ statusLabel(row.status) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="clientId" label="Client ID" min-width="180" show-overflow-tooltip />
        <el-table-column label="最近使用" min-width="165">
          <template #default="{ row }">{{ formatTime(row.activeCredentialLastUsedAt) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="176">
          <template #default="{ row }">
            <div class="integration-row-actions">
              <el-button link type="primary" @click="openDetails(row)">查看</el-button>
              <el-button v-if="canManageEmbed && row.status !== 'REVOKED'" link type="primary" @click="openResources(row)">嵌入资源</el-button>
              <IntegrationApplicationActions :application="row"
                @refresh="loadApplications" @secret-issued="showSecret" />
            </div>
          </template>
        </el-table-column>
      </el-table>
    </template>

    <el-drawer v-model="detailsVisible" title="接入系统详情" size="min(640px, 96vw)" destroy-on-close>
      <IntegrationApplicationPanel v-if="selectedApplication" :application="selectedApplication" />
    </el-drawer>

    <el-drawer v-model="resourcesVisible" :title="`${selectedApplication?.applicationName || ''} · 嵌入资源`"
               size="min(680px, 96vw)" destroy-on-close>
      <IntegrationEmbedResources v-if="selectedApplication" :key="selectedApplication.id"
                                 :application-id="selectedApplication.id" />
    </el-drawer>

    <el-dialog
      v-model="createVisible"
      title="新建接入应用"
      width="min(680px, 94vw)"
      append-to-body
      destroy-on-close
      :close-on-click-modal="false"
    >
      <el-form
        ref="createFormRef"
        :model="createForm"
        :rules="createRules"
        label-position="top"
      >
        <div class="form-grid">
          <el-form-item label="应用名称" prop="applicationName">
            <el-input v-model="createForm.applicationName" maxlength="128" />
          </el-form-item>
          <el-form-item label="责任组织">
            <el-input v-model="createForm.ownerOrganizationId" maxlength="64" />
          </el-form-item>
        </div>
        <el-form-item label="说明">
          <el-input
            v-model="createForm.description"
            type="textarea"
            :rows="2"
            maxlength="500"
            show-word-limit
          />
        </el-form-item>
        <div class="form-grid">


        </div>
        <el-form-item label="来源 CIDR">
          <el-input
            v-model="createForm.allowedSourceCidrs"
            type="textarea"
            :rows="2"
            placeholder="每行一个 CIDR；留空表示不限制"
          />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="createVisible = false">取消</el-button>
        <el-button type="primary" :loading="saving" @click="createApplication">
          创建并签发凭据
        </el-button>
      </template>
    </el-dialog>

    <OneTimeSecretDialog
      v-model="secretVisible"
      :title="secretTitle"
      :fields="secretFields"
      @closed="clearSecret"
    />
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { Plus, Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import PageState from '@/components/PageState.vue'
import { useUserStore } from '@/stores/user'
import { integrationApplicationApi } from '@/api/system/openIntegration'
import IntegrationApplicationPanel from './open-integration/IntegrationApplicationPanel.vue'
import IntegrationApplicationActions from './open-integration/IntegrationApplicationActions.vue'
import IntegrationEmbedResources from './open-integration/IntegrationEmbedResources.vue'
import OneTimeSecretDialog from './open-integration/OneTimeSecretDialog.vue'

const userStore = useUserStore()
const applications = ref([])
const selectedId = ref('')
const keyword = ref('')
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const createVisible = ref(false)
const detailsVisible = ref(false)
const resourcesVisible = ref(false)
const createFormRef = ref()
const secretVisible = ref(false)
const secretTitle = ref('')
const secretFields = ref([])
const createForm = reactive(defaultCreateForm())
const createRules = {
  applicationName: [{ required: true, message: '请输入应用名称', trigger: 'blur' }]
}

const canManage = computed(() => hasPermission('system:integration:manage'))
const canManageEmbed = computed(() => hasPermission('system:embed:manage'))
const selectedApplication = computed(() =>
  applications.value.find(item => item.id === selectedId.value)
)
const filteredApplications = computed(() => {
  const term = keyword.value.trim().toLowerCase()
  if (!term) return applications.value
  return applications.value.filter(item =>
    `${item.applicationName} ${item.id} ${item.clientId}`.toLowerCase().includes(term)
  )
})

onMounted(loadApplications)

function hasPermission(permission) {
  return userStore.isSuperAdmin
    || userStore.permissions.includes('*')
    || userStore.permissions.includes(permission)
}

function defaultCreateForm() {
  return {
    applicationName: '',
    description: '',
    ownerOrganizationId: '',
    allowedSourceCidrs: ''
  }
}

async function loadApplications() {
  loading.value = true
  loadError.value = ''
  try {
    const applicationRows = await integrationApplicationApi.list()
    applications.value = applicationRows || []
  } catch (error) {
    loadError.value = error.message || '请求失败'
  } finally {
    loading.value = false
  }
}

function openCreate() {
  Object.assign(createForm, defaultCreateForm())
  createVisible.value = true
}

function openDetails(application) {
  selectedId.value = application.id
  detailsVisible.value = true
}

function openResources(application) {
  selectedId.value = application.id
  resourcesVisible.value = true
}

async function createApplication() {
  if (!await createFormRef.value?.validate().catch(() => false)) return
  saving.value = true
  try {
    const issued = await integrationApplicationApi.create({
      ...createForm,
      ownerOrganizationId: createForm.ownerOrganizationId || null,
      allowedSourceCidrs: createForm.allowedSourceCidrs
        .split(/\r?\n/)
        .map(value => value.trim())
        .filter(Boolean),
      expiresAt: null
    })
    createVisible.value = false
    await loadApplications()
    showSecret({
      title: '应用凭据',
      fields: [
        { label: 'Application ID', value: issued.application.id },
        { label: 'Client ID', value: issued.application.clientId },
        { label: 'Client Secret', value: issued.clientSecret }
      ]
    })
    ElMessage.success('接入应用已创建')
  } finally {
    saving.value = false
  }
}

function showSecret(payload) {
  secretTitle.value = payload.title
  secretFields.value = payload.fields.map(field => ({ ...field }))
  secretVisible.value = true
}

function clearSecret() {
  secretFields.value = []
  secretTitle.value = ''
}

function statusType(status) {
  return status === 'ACTIVE' ? 'success' : status === 'DISABLED' ? 'warning' : 'danger'
}

function statusLabel(status) {
  return { ACTIVE: '启用', DISABLED: '停用', REVOKED: '已吊销' }[status] || status
}

function formatTime(value) {
  return value ? new Date(value).toLocaleString('zh-CN', { hour12: false }) : '从未'
}
</script>

<style scoped>
.integration-page {
  min-width: 0;
}

.page-toolbar,
.toolbar-actions {
  display: flex;
  align-items: center;
}

.page-toolbar {
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.page-toolbar h2 {
  margin: 0 0 4px;
  font-size: 20px;
  letter-spacing: 0;
}

.toolbar-actions { gap: 8px; }

.integration-row-actions {
  display: flex;
  align-items: center;
  gap: 14px;
}

.integration-row-actions :deep(.el-button + .el-button) { margin-left: 0; }

.system-search {
  max-width: 360px;
  margin-bottom: 12px;
}

.form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 16px;
}

@media (max-width: 600px) {
  .page-toolbar {
    align-items: flex-start;
    flex-direction: column;
  }

  .toolbar-actions,
  .toolbar-actions :deep(.el-button) {
    width: 100%;
  }

  .form-grid {
    grid-template-columns: 1fr;
    gap: 0;
  }
}
</style>
