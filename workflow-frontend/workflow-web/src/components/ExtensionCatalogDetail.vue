<template>
  <div class="detail-content">
    <el-descriptions :column="2" :label-width="84" border>
      <el-descriptions-item label="类型">
        {{ capabilityLabel }}
      </el-descriptions-item>
      <el-descriptions-item label="实现归属">
        {{ originLabel(item.implementationOrigin) }}
      </el-descriptions-item>
      <el-descriptions-item label="状态">
        {{ statusLabel(item.status) }}
      </el-descriptions-item>
      <el-descriptions-item label="名称">
        {{ item.displayName || '-' }}
      </el-descriptions-item>
      <el-descriptions-item label="编码">
        {{ item.key || '-' }}
      </el-descriptions-item>
      <el-descriptions-item label="实现来源" :span="2">
        {{ item.implementationClass || item.sourceName || '-' }}
      </el-descriptions-item>
      <el-descriptions-item label="说明" :span="2">
        {{ item.description || '-' }}
      </el-descriptions-item>
    </el-descriptions>

    <section class="detail-section">
      <h3>固定契约</h3>
      <pre class="json-viewer">{{ JSON.stringify(contract, null, 2) }}</pre>
    </section>
    <section class="detail-section">
      <h3>配置 Schema</h3>
      <pre class="json-viewer">{{ JSON.stringify(item.configSchema || item.extraParamSchema || {}, null, 2) }}</pre>
    </section>
    <section v-if="item.capabilities?.scriptEvents" class="detail-section">
      <h3>组件前端事件</h3>
      <el-table :data="item.capabilities.scriptEvents" size="small">
        <el-table-column prop="label" label="名称" width="110" />
        <el-table-column prop="name" label="事件编码" width="160" />
        <el-table-column prop="description" label="触发说明" />
      </el-table>
    </section>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { originLabel, statusLabel } from '@/shared/extension-catalog-display'

const props = defineProps({
  item: { type: Object, required: true },
  capabilityLabel: { type: String, required: true }
})

// 接口与其他扩展的契约结构不同，详情保留各自发布和绑定时使用的字段。
const contract = computed(() => {
  const row = props.item
  if (row.capabilityType === 'INTERFACE') {
    return {
      interfaceKind: row.interfaceKind,
      interfaceContextType: row.interfaceContextType,
      scopeType: row.scopeType,
      scopeEntityIds: row.scopeEntityIds || [],
      implementationType: row.implementationType,
      providerCode: row.providerCode || null,
      providerOperationCode: row.providerOperationCode || null,
      executionPolicy: row.executionPolicy || {},
      inputSchema: row.inputSchema || {},
      outputSchema: row.outputSchema || {}
    }
  }
  return {
    contractVersion: row.contractVersion || 1,
    supportedUsages: row.supportedUsages || [],
    supportedTriggerTimings: row.supportedTriggerTimings || [],
    supportedExecutionModes: row.supportedExecutionModes || [],
    supportedModes: row.supportedModes || [],
    supportedNodeTypes: row.supportedNodeTypes || [],
    supportedBindings: row.supportedBindings || [],
    visibilityScope: row.visibilityScope || 'GLOBAL',
    entityCodes: row.entityCodes || [],
    dynamicExtraParams: row.dynamicExtraParams === true
  }
})
</script>

<style scoped>
.detail-content {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.detail-content :deep(.el-descriptions__label) {
  white-space: nowrap;
}

.detail-content :deep(.el-descriptions__content) {
  overflow-wrap: anywhere;
}

.detail-section h3 {
  margin: 0 0 10px;
  font-size: 15px;
}

.json-viewer {
  max-height: 320px;
  margin: 0;
  padding: 12px;
  overflow: auto;
  border: 1px solid var(--el-border-color);
  background: var(--el-fill-color-light);
  color: var(--el-text-color-regular);
  font-family: ui-monospace, SFMono-Regular, Menlo, Consolas, monospace;
  font-size: 12px;
  line-height: 1.6;
  white-space: pre-wrap;
  word-break: break-word;
}
</style>
