<template>
  <div class="application-panel">
    <div class="detail-header">
      <div class="detail-title">
        <div class="title-row">
          <h3>{{ application.applicationName }}</h3>
          <el-tag :type="statusType(application.status)">
            {{ statusLabel(application.status) }}
          </el-tag>
        </div>
        <div class="application-identifier">
          <span>Application ID：{{ application.id }}</span>
          <el-button text size="small" @click="copyApplicationId">复制</el-button>
        </div>
        <div class="client-id">Client ID：{{ application.clientId }}</div>
      </div>
    </div>

    <el-descriptions :column="descriptionColumns" border class="application-summary">
      <el-descriptions-item label="责任组织">
        {{ application.ownerOrganizationId || '-' }}
      </el-descriptions-item>


      <el-descriptions-item label="凭据">
        {{ application.activeCredentialHint || '无活跃凭据' }}
      </el-descriptions-item>
      <el-descriptions-item label="最后使用">
        {{ formatTime(application.activeCredentialLastUsedAt) }}
      </el-descriptions-item>
      <el-descriptions-item label="版本">
        v{{ application.version }}
      </el-descriptions-item>
    </el-descriptions>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'

const props = defineProps({
  application: { type: Object, required: true }
})
const descriptionColumns = ref(3)

function updateDescriptionColumns() {
  descriptionColumns.value = window.innerWidth < 720 ? 1 : 3
}

onMounted(() => {
  updateDescriptionColumns()
  window.addEventListener('resize', updateDescriptionColumns)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', updateDescriptionColumns)
})

async function copyApplicationId() {
  try {
    await navigator.clipboard.writeText(props.application.id)
    ElMessage.success('Application ID 已复制')
  } catch {
    ElMessage.error('复制失败，请手动选择 Application ID')
  }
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
.detail-header,
.title-row {
  display: flex;
  align-items: center;
}

.detail-header {
  justify-content: space-between;
  gap: 16px;
}

.title-row {
  gap: 10px;
}

.title-row h3 {
  margin: 0;
  font-size: 18px;
  letter-spacing: 0;
}

.client-id,
.application-identifier {
  margin-top: 5px;
  color: #737985;
  font-family: ui-monospace, SFMono-Regular, Menlo, monospace;
  font-size: 12px;
}

.application-identifier {
  display: flex;
  align-items: center;
  gap: 4px;
}

.application-identifier :deep(.el-button) {
  height: auto;
  padding: 0 4px;
  font-family: inherit;
}

.application-summary {
  margin-top: 16px;
}

@media (max-width: 720px) {
  .detail-header {
    align-items: flex-start;
  }
}
</style>
