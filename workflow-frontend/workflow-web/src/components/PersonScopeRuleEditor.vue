<template>
  <div class="person-scope-rule-editor">
    <ConfigHelpLabel
      label="人员范围"
      content="候选人员只会从下列范围的并集中加载；如需全员，必须显式添加“全部启用用户”规则。"
      class="person-scope-rule-editor__help"
    />

    <div
      v-for="(rule, index) in localRules"
      :key="index"
      class="person-scope-rule-editor__rule"
    >
      <div class="person-scope-rule-editor__rule-head">
        <span>范围 {{ index + 1 }}</span>
        <el-button
          link
          type="danger"
          aria-label="删除人员范围"
          :disabled="disabled"
          @click="removeRule(index)"
        >
          <el-icon><Delete /></el-icon>
        </el-button>
      </div>

      <el-form-item label="范围类型" for="" required>
        <template #label>
          <ConfigHelpLabel
            label="范围类型"
            :content="rule.type === 'ALL_USERS'
              ? '该规则允许从全部启用且未删除的用户中选择。'
              : '按人员、组织部门、相对组织、角色或用户组限定候选人员，多个范围按并集合并。'"
          />
        </template>
        <el-select
          :model-value="rule.type"
          aria-label="范围类型"
          :disabled="disabled"
          style="width: 100%"
          @update:model-value="changeRuleType(index, $event)"
        >
          <el-option label="指定用户" value="USER" />
          <el-option label="组织部门" value="ORGANIZATION" />
          <el-option label="相对组织人员" value="RELATIVE_ORGANIZATION" />
          <el-option label="角色" value="ROLE" />
          <el-option label="用户组" value="GROUP" />
          <el-option label="全部启用用户" value="ALL_USERS" />
        </el-select>
      </el-form-item>

      <el-form-item v-if="rule.type === 'USER'" label="用户" required>
        <UserSelector
          v-model="rule.values"
          multiple
          value-key="code"
          placeholder="请选择用户"
          title="选择人员范围"
          :disabled="disabled"
        />
      </el-form-item>

      <template v-else-if="rule.type === 'RELATIVE_ORGANIZATION'">
        <el-form-item label="参照人员" required>
          <el-select v-model="rule.subject" aria-label="参照人员" :disabled="disabled">
            <el-option label="流程发起人" value="PROCESS_INITIATOR" />
            <el-option label="本次审批操作人" value="APPROVAL_OPERATOR" />
            <el-option label="指定用户" value="FIXED_USER" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="rule.subject === 'FIXED_USER'" label="指定用户" required>
          <UserSelector
            :model-value="rule.values[0] || ''"
            value-key="code"
            placeholder="请选择参照用户"
            title="选择参照用户"
            :disabled="disabled"
            @update:model-value="rule.values = $event ? [$event] : []"
          />
        </el-form-item>
        <el-form-item label="查找起点" required>
          <el-select v-model="rule.anchor" aria-label="查找起点" :disabled="disabled">
            <el-option label="所属部门" value="DEPARTMENT" />
            <el-option label="所属组织" value="ORGANIZATION" />
          </el-select>
        </el-form-item>
        <el-form-item label="查找方式" required>
          <el-select v-model="rule.lookup" aria-label="查找方式" :disabled="disabled">
            <el-option label="当前单位" value="SELF" />
            <el-option label="直接上级" value="PARENT" />
            <el-option label="最近的指定业务层级" value="BUSINESS_LEVEL" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="rule.lookup === 'BUSINESS_LEVEL'" label="业务层级" required>
          <el-select
            v-model="rule.businessLevelCode"
            aria-label="业务层级"
            placeholder="请选择业务层级"
            :disabled="disabled"
          >
            <el-option
              v-for="level in organizationBusinessLevels"
              :key="level.code"
              :label="level.name"
              :value="level.code"
            />
          </el-select>
        </el-form-item>
      </template>

      <el-form-item
        v-else-if="rule.type !== 'ALL_USERS'"
        :label="ruleValueLabel(rule.type)"
        required
      >
        <OrganizationSelector v-if="rule.type === 'ORGANIZATION'" v-model="rule.values" multiple value-key="code" :disabled="disabled" />
        <EntitySelector
          v-else
          :key="rule.type"
          v-model="rule.values"
          :entity-type="rule.type"
          value-key="code"
          multiple
          enabled-only
          :disabled="disabled"
          :placeholder="`请选择${ruleValueLabel(rule.type)}`"
        />
      </el-form-item>

      <el-form-item
        v-if="rule.type === 'ORGANIZATION' || rule.type === 'RELATIVE_ORGANIZATION'"
        label="包含下级"
      >
        <el-switch
          v-model="rule.includeChildren"
          aria-label="包含下级"
          :disabled="disabled"
        />
      </el-form-item>
    </div>

    <el-button
      class="person-scope-rule-editor__add"
      :disabled="disabled"
      @click="addRule"
    >
      <el-icon><Plus /></el-icon>
      添加人员范围
    </el-button>
  </div>
</template>

<script setup>
import { ref, watch } from 'vue'
import { Delete, Plus } from '@element-plus/icons-vue'
import ConfigHelpLabel from '@/components/ConfigHelpLabel.vue'
import EntitySelector from '@/components/EntitySelector.vue'
import UserSelector from '@/components/UserSelector.vue'
import OrganizationSelector from '@/components/OrganizationSelector.vue'
import {
  normalizeNextApproverScope,
  validateNextApproverSelectionConfig
} from '@flow/workflow-core/next-approver'

const props = defineProps({
  modelValue: {
    type: Array,
    default: () => []
  },
  organizationBusinessLevels: {
    type: Array,
    default: () => []
  },
  disabled: {
    type: Boolean,
    default: false
  }
})

const emit = defineEmits(['update:modelValue'])
const localRules = ref(normalizeRules(props.modelValue))

function stable(value) {
  return JSON.stringify(value)
}

function normalizeRules(value) {
  return (Array.isArray(value) ? value : [])
    .map(normalizeNextApproverScope)
}

watch(
  () => props.modelValue,
  value => {
    const normalized = normalizeRules(value)
    if (stable(normalized) !== stable(localRules.value)) {
      localRules.value = normalized
    }
  },
  { deep: true }
)

watch(
  localRules,
  value => {
    const normalized = normalizeRules(value)
    if (stable(normalized) !== stable(normalizeRules(props.modelValue))) {
      emit('update:modelValue', normalized)
    }
  },
  { deep: true }
)

function addRule() {
  localRules.value = [
    ...localRules.value,
    { type: 'USER', values: [], includeChildren: false }
  ]
}

function removeRule(index) {
  localRules.value = localRules.value.filter((_, itemIndex) =>
    itemIndex !== index)
}

function changeRuleType(index, type) {
  // 新建相对范围默认从发起人的直属部门取人，不自动包含下级。
  localRules.value[index] = normalizeNextApproverScope({
    type,
    subject: 'PROCESS_INITIATOR',
    anchor: 'DEPARTMENT',
    lookup: 'SELF'
  })
}

function ruleValueLabel(type) {
  return ({
    ORGANIZATION: '组织部门',
    ROLE: '角色',
    GROUP: '用户组'
  })[type] || '范围数据'
}

function validate() {
  return validateNextApproverSelectionConfig({
    visible: true,
    editable: true,
    source: { type: 'SCOPE', rules: localRules.value }
  })
}

defineExpose({ validate })
</script>

<style scoped>
.person-scope-rule-editor__help {
  margin-bottom: 12px;
}

.person-scope-rule-editor__rule {
  margin-bottom: 12px;
  padding: 12px 12px 2px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 6px;
  background: var(--el-fill-color-extra-light);
}

.person-scope-rule-editor__rule-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
  color: var(--el-text-color-regular);
  font-weight: 600;
}

.person-scope-rule-editor__add {
  width: 100%;
}
</style>
