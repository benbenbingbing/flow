<template>
  <el-dropdown
    v-if="application.status !== 'REVOKED' && (canManage || canRotate)"
    trigger="click"
    placement="bottom-end"
    @command="handleCommand"
  >
    <el-button link type="primary" :icon="MoreFilled" aria-label="更多操作" title="更多操作" />
    <template #dropdown>
      <el-dropdown-menu>
        <el-dropdown-item v-if="canManage" command="status">
          {{ application.status === 'ACTIVE' ? '停用应用' : '启用应用' }}
        </el-dropdown-item>
        <el-dropdown-item v-if="canRotate" command="rotate">
          轮换凭据
        </el-dropdown-item>
        <el-dropdown-item
          v-if="canRotate && application.activeCredentialHint"
          command="revoke"
          divided
        >
          <span class="danger-action">吊销凭据</span>
        </el-dropdown-item>
      </el-dropdown-menu>
    </template>
  </el-dropdown>
</template>

<script setup>
import { computed } from 'vue'
import { MoreFilled } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { integrationApplicationApi } from '@/api/system/openIntegration'
import { useUserStore } from '@/stores/user'

const props = defineProps({ application: { type: Object, required: true } })
const emit = defineEmits(['refresh', 'secret-issued'])
const userStore = useUserStore()
const hasPermission = permission => userStore.isSuperAdmin
  || userStore.permissions.includes('*') || userStore.permissions.includes(permission)
const canManage = computed(() => hasPermission('system:integration:manage'))
const canRotate = computed(() => hasPermission('system:integration:secret-rotate'))

function handleCommand(command) {
  const operation = { status: toggleStatus, rotate: rotateCredential, revoke: revokeCredential }[command]
  operation?.().catch(error => {
    if (error !== 'cancel' && error !== 'close') ElMessage.error(error?.message || '操作失败')
  })
}

async function toggleStatus() {
  const target = props.application.status === 'ACTIVE' ? 'DISABLED' : 'ACTIVE'
  await ElMessageBox.confirm(
    target === 'ACTIVE'
      ? '启用后该应用可以重新获取令牌并发起接入请求。'
      : '停用后将立即阻止新令牌签发和新的接入请求。',
    target === 'ACTIVE' ? '启用应用' : '停用应用',
    { type: target === 'ACTIVE' ? 'info' : 'warning' }
  )
  await integrationApplicationApi.updateStatus(props.application.id, {
    status: target,
    expectedVersion: props.application.version
  })
  emit('refresh')
  ElMessage.success(target === 'ACTIVE' ? '应用已启用' : '应用已停用')
}

async function rotateCredential() {
  await ElMessageBox.confirm(
    '新凭据签发后，旧凭据会立即失效。',
    '轮换应用凭据',
    { type: 'warning' }
  )
  const issued = await integrationApplicationApi.rotateCredential(
    props.application.id,
    { expiresAt: null, expectedVersion: props.application.version }
  )
  emit('refresh')
  emit('secret-issued', {
    title: '新应用凭据',
    fields: [
      { label: 'Application ID', value: issued.application.id },
      { label: 'Client ID', value: issued.application.clientId },
      { label: 'Client Secret', value: issued.clientSecret }
    ]
  })
}

async function revokeCredential() {
  await ElMessageBox.confirm(
    '吊销后该应用无法继续获取令牌，且不会自动签发新凭据。',
    '吊销应用凭据',
    { type: 'warning', confirmButtonText: '确认吊销' }
  )
  await integrationApplicationApi.revokeCredential(props.application.id, {
    expectedVersion: props.application.version
  })
  emit('refresh')
  ElMessage.success('应用凭据已吊销')
}
</script>

<style scoped>
.danger-action { color: var(--el-color-danger); }
</style>
