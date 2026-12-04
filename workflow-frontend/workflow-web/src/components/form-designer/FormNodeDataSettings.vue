<template>
  <div class="node-data-settings">
    <SettingsSection v-if="isSubFormField(selectedField)" v-show="activeNodeSettingsTab === 'basic'" title="显示属性" :default-expanded="true" primary>
      <FormContentDisplaySettings
        :model-value="selectedField.fieldLabel"
        @update:model-value="isSubFormField(selectedField) && (selectedField.fieldLabel = $event)"
        v-model:show-title="selectedSubFormShowTitle"
        :disabled="!isSubFormField(selectedField)"
      />
    </SettingsSection>
    <SettingsSection v-if="isSubFormField(selectedField)" v-show="activeNodeSettingsTab === 'child-pages'" title="关联配置" :default-expanded="true" primary>
      <div class="relation-summary relation-summary--inline">
        <div>
          <span>子实体</span>
          <strong :title="getEntityNameById(selectedField.childEntityId || selectedField.refEntityId) || '-'">
            {{ getEntityNameById(selectedField.childEntityId || selectedField.refEntityId) || '-' }}
          </strong>
        </div>
        <div>
          <span>关系</span>
          <strong>
            {{ selectedField.relationType === 'ONE_TO_ONE' ? '一对一' : '一对多' }}
          </strong>
        </div>
        <div>
          <span>外键</span>
          <strong :title="selectedField.childRefFieldCode || selectedField.refFieldCode || '-'">
            {{ selectedField.childRefFieldCode || selectedField.refFieldCode || '-' }}
          </strong>
        </div>
      </div>

      <el-form-item label="子表表单">
        <el-select
          :model-value="selectedField.refFormId" @update:model-value="isSubFormField(selectedField) && (selectedField.refFormId = $event)"
          placeholder="默认表单"
          clearable
          style="width: 100%"
          @change="handleChildFormChange"
        >
          <el-option
            v-for="fm in formListByEntity"
            :key="fm.id"
            :label="fm.formName"
            :value="fm.id"
          />
        </el-select>
      </el-form-item>
      <div class="form-tip">运行时使用所选子表单当前已发布配置，子表单发布后所有引用入口同步生效。</div>
      <div class="form-tip">组成关系的子记录随主表保存，关系定义在实体设计中维护。</div>
    </SettingsSection>
    <!-- 子页面只呈现当前对象支持的配置，内部布局与外层栅格分开保存。 -->
    <SettingsSection
      v-if="isSubFormField(selectedField)"
      disabled-reason="仅子表单和明细表节点支持此配置"
      v-show="activeNodeSettingsTab === 'child-pages'"
      title="子表单配置"
      description="配置子表单内部编辑布局"
    >
      <template #summary>
        <el-tag size="small" type="info">子表关系</el-tag>
      </template>

      <el-form-item label="布局">
        <template #label>
          <ConfigHelpLabel
            label="布局"
            help-key="formNode.subFormLayout"
          />
        </template>
        <el-radio-group :model-value="selectedField.layout" @update:model-value="isSubFormField(selectedField) && (selectedField.layout = $event)">
          <el-radio-button value="form">分行</el-radio-button>
          <el-radio-button value="table">表格</el-radio-button>
        </el-radio-group>
      </el-form-item>
    </SettingsSection>

    <SettingsSection v-if="isSubFormField(selectedField)" v-show="activeNodeSettingsTab === 'child-pages'"
      title="内置按钮外观" description="仅调整外观，新增和删除功能保持不变">
      <BuiltInButtonAppearanceEditor v-model="selectedSubFormActionBar" :actions="subFormBuiltInActions" />
      <div class="form-tip">新增按钮可调整操作栏位置，删除按钮始终保留在对应子行；权限、只读和行数限制继续生效。</div>
    </SettingsSection>

    <SettingsSection
      v-if="isSubFormField(selectedField)"
      disabled-reason="仅子表单和明细表节点支持参数传递"
      v-show="activeNodeSettingsTab === 'child-pages'"
      title="参数传递"
      description="配置父表单传入的运行参数和子字段初始值"
    >
      <template #summary>
        <el-tag size="small" :type="selectedParameterMappingCount ? 'success' : 'info'">
          {{ selectedParameterMappingCount ? `${selectedParameterMappingCount} 项映射` : '未配置' }}
        </el-tag>
      </template>

      <SubFormParameterMappingEditor
        v-model="selectedParameterContract"
        :parameter-options="selectedChildInputParameters"
        :child-field-options="selectedChildFieldOptions"
        :parent-fields="entityFields"
        :child-ref-field-code="selectedField.childRefFieldCode || selectedField.refFieldCode || ''"
      />
    </SettingsSection>

    <SettingsSection
      v-if="canConfigureSelectedNodeDataSource"
      v-show="activeNodeSettingsTab === (isFieldNode ? 'interaction' : 'child-pages')"
      :title="isFieldNode ? '已有加载与提交处理' : '子表数据源'"
      :description="isFieldNode
        ? '新增规则在「表单设置 → 表单事件 → 字段默认事件」中配置'
        : '子表没有行时可通过接口补充初始行，也可配置加载后和提交前处理'"
    >
      <template #summary>
        <el-tag
          size="small"
          :type="selectedNodeDataSourceBindingCount ? 'success' : 'info'"
        >
          {{ selectedNodeDataSourceBindingCount
            ? `${selectedNodeDataSourceBindingCount} 项`
            : '未配置' }}
        </el-tag>
      </template>

      <div class="data-source-usage-list">
        <button
          v-for="usage in availableNodeDataSourceUsages"
          :key="usage.value"
          type="button"
          class="data-source-usage-row"
          :class="{ active: selectedField.dataSourceUsage === usage.value }"
          @click="selectNodeDataSourceUsage(usage.value)"
        >
          <span>{{ usage.label }}</span>
          <el-tag
            size="small"
            :type="isNodeDataSourceUsageConfigured(usage.value) ? 'success' : 'info'"
            effect="plain"
          >
            {{ isNodeDataSourceUsageConfigured(usage.value) ? '已配置' : '未配置' }}
          </el-tag>
        </button>
      </div>

      <SettingsCapability :disabled="!canEditSelectedDataSourceUsage" reason="请先选择当前节点支持的数据源用途">
        <div class="data-source-editor-heading">
          <strong>{{ selectedNodeDataSourceUsageLabel }}</strong>
          <el-button
            v-if="canEditSelectedDataSourceUsage && (isFieldNode || selectedField.interfaceExtensionId)"
            link
            type="danger"
            @click="clearSelectedNodeDataSourceBinding"
          >
            清除当前绑定
          </el-button>
        </div>
        <FormNodeDataSourceBindingEditor
          v-model:extension-id="selectedField.interfaceExtensionId"
          v-model:input-mapping-text="selectedField.dataSourceInputMappingText"
          v-model:output-mapping-text="selectedField.dataSourceOutputMappingText"
          :interfaces="selectedNodeInterfaces"
          :help="selectedDataSourceInterfaceHelp"
        />
      </SettingsCapability>
    </SettingsSection>

    <SettingsSection
      v-if="isSubListField(selectedField)"
      disabled-reason="仅子列表字段支持此配置"
      v-show="activeNodeSettingsTab === 'child-pages'"
      title="子列表配置"
      description="选择已发布列表，配置查询参数和列表展示方式"
    >
      <template #summary>
        <el-tag size="small" :type="selectedField.refListKey ? 'success' : 'info'">
          {{ selectedField.refListKey ? '已配置' : '未配置' }}
        </el-tag>
      </template>

      <div class="relation-summary">
        <div>
          <span>目标实体</span>
          <strong>
            {{ getEntityNameById(selectedField.refEntityId) || '-' }}
          </strong>
        </div>
        <div>
          <span>运行方式</span>
          <strong>已发布列表</strong>
        </div>
      </div>

      <el-form-item label="目标列表">
        <ListEntryScopeSettings owner-type="FORM_FIELD" :owner-id="form.id" :entry-key="String(selectedField.id || '')"
          :entity-code="selectedField.refEntityCode" :list-key="selectedField.refListKey">
          <el-select
            :model-value="selectedField.refListKey" @update:model-value="isSubListField(selectedField) && (selectedField.refListKey = $event)"
            placeholder="选择已发布列表"
            filterable
            style="width: 100%"
            :disabled="!selectedField.refEntityId"
            @change="handleSubListChange"
          >
            <el-option
              v-for="list in subListOptions"
              :key="list.listKey"
              :label="`${list.listName || list.listKey} (${list.listKey})`"
              :value="list.listKey"
            />
          </el-select>
        </ListEntryScopeSettings>
        <div class="form-tip">
          选择已发布列表，复用其字段、排序和访问权限。子列表默认继承该列表的数据范围，也可以单独配置。
        </div>
      </el-form-item>
      <el-form-item label="参数传递" class="sub-list-parameter-item">
        <SubListParameterMappingEditor
          v-model="selectedSubListParameterContract"
          :target-fields="subListTargetFields"
          :parent-fields="entityFields"
          :parent-entity-id="entityInfo.id || ''"
          v-loading="subListTargetFieldsLoading"
        />
      </el-form-item>
      <el-form-item label="显示查询">
        <el-switch :model-value="selectedField.subListShowSearch" @update:model-value="isSubListField(selectedField) && (selectedField.subListShowSearch = $event)" />
      </el-form-item>
      <el-form-item label="显示分页">
        <el-switch :model-value="selectedField.subListShowPagination" @update:model-value="isSubListField(selectedField) && (selectedField.subListShowPagination = $event)" />
      </el-form-item>
      <el-form-item label="显示工具栏">
        <el-switch :model-value="selectedField.subListShowToolbar" @update:model-value="isSubListField(selectedField) && (selectedField.subListShowToolbar = $event)" />
        <div class="form-tip">
          复用目标列表已发布的工具栏按钮及其权限配置；新增时会自动带入上方参数。
        </div>
      </el-form-item>
      <el-form-item label="显示操作列">
        <el-switch :model-value="selectedField.subListShowRowActions" @update:model-value="isSubListField(selectedField) && (selectedField.subListShowRowActions = $event)" />
        <div class="form-tip">
          复用目标列表已发布的查看、编辑、审批、删除和自定义操作，仍受动作权限控制。
        </div>
      </el-form-item>
      <el-form-item label="每页条数">
        <el-input-number
          :model-value="selectedField.subListPageSize" @update:model-value="isSubListField(selectedField) && (selectedField.subListPageSize = $event)"
          :min="1"
          :max="200"
          controls-position="right"
        />
      </el-form-item>
      <el-form-item label="最大高度">
        <el-input-number
          :model-value="selectedField.subListMaxHeight" @update:model-value="isSubListField(selectedField) && (selectedField.subListMaxHeight = $event)"
          :min="120"
          :max="2000"
          :step="20"
          controls-position="right"
        />
        <span class="number-unit">px</span>
      </el-form-item>
    </SettingsSection>
  </div>
</template>

<script setup>
import { computed, inject } from 'vue'
import ListEntryScopeSettings from '@/components/ListEntryScopeSettings.vue'
import ConfigHelpLabel from '@/components/ConfigHelpLabel.vue'
import FormNodeDataSourceBindingEditor from './FormNodeDataSourceBindingEditor.vue'
import SettingsSection from '@/components/SettingsSection.vue'
import SettingsCapability from '@/components/SettingsCapability.vue'
import SubFormParameterMappingEditor from './SubFormParameterMappingEditor.vue'
import SubListParameterMappingEditor from './SubListParameterMappingEditor.vue'
import FormContentDisplaySettings from './FormContentDisplaySettings.vue'
import BuiltInButtonAppearanceEditor from '@/components/BuiltInButtonAppearanceEditor.vue'
import { normalizeBuiltInActionBar } from '@flow/workflow-core/builtin-button-appearance'
import { FORM_DESIGNER_CONTEXT_KEY } from './context'
import { safeParseConfig, stringifyConfig } from '@flow/workflow-core/config-runtime'
import { normalizeSubListParameterContract } from '@/shared/sub-list'
import { getFormDataSourceInterfaceHelp } from '@/shared/config-field-help'
import {
  getInputParameterDefinitions,
  getPublishedFormFields,
  getPublishedFormParameterSchema,
  normalizeSubFormParameterContract
} from '@flow/workflow-core/subform-parameter-contract'

const context = inject(FORM_DESIGNER_CONTEXT_KEY)

if (!context) {
  throw new Error('FormNodeDataSettings requires form designer context')
}

const {
  form, formFields,
  selectedField,
  entityInfo,
  entityFields,
  activeNodeSettingsTab,
  isFieldNode,
  canConfigureSelectedNodeDataSource,
  selectedNodeDataSourceBindingCount,
  availableNodeDataSourceUsages,
  isNodeDataSourceUsageConfigured,
  selectNodeDataSourceUsage,
  selectedNodeDataSourceUsageLabel,
  selectedNodeInterfaces,
  clearSelectedNodeDataSourceBinding,
  isSubFormField,
  isSubListField,
  getEntityNameById,
  formListByEntity,
  handleChildFormChange,
  childFormReleases,
  childFormReleaseLoading,
  subListOptions,
  subListTargetFields,
  subListTargetFieldsLoading,
  handleSubListChange
} = context

const canEditSelectedDataSourceUsage = computed(() =>
  availableNodeDataSourceUsages.value.some(usage => usage.value === selectedField.value?.dataSourceUsage)
)

const selectedDataSourceInterfaceHelp = computed(() =>
  getFormDataSourceInterfaceHelp(selectedField.value?.dataSourceUsage)
)

const selectedChildRelease = computed(() => childFormReleases.value[0] || null)

const selectedChildInputParameters = computed(() =>
  getInputParameterDefinitions(
    getPublishedFormParameterSchema(
      selectedChildRelease.value?.snapshotDocument
    )
  )
)

const selectedChildFieldOptions = computed(() =>
  getPublishedFormFields(selectedChildRelease.value?.snapshotDocument)
    .filter(field =>
      !['SUB_FORM', 'SUB_LIST'].includes(
        String(field.fieldType || '').toUpperCase()
      )
    )
)

// 名称沿用节点 label；显示开关保存在 subFormConfig，切换时保留表单引用和参数映射。
const selectedSubFormShowTitle = computed({
  get() {
    return safeParseConfig(selectedField.value?.componentProps).subFormConfig?.showTitle !== false
  },
  set(value) {
    if (!selectedField.value || !isSubFormField(selectedField.value)) return
    const componentProps = safeParseConfig(selectedField.value.componentProps)
    selectedField.value.componentProps = stringifyConfig({
      ...componentProps,
      subFormConfig: { ...(componentProps.subFormConfig || {}), showTitle: value }
    })
  }
})

const subFormBuiltInActions = [
  { key: 'add', label: '添加一行', icon: 'Plus', buttonType: 'primary', size: 'small', sort: 0 },
  { key: 'remove', label: '删除', icon: 'Delete', buttonType: 'danger', buttonAppearance: 'TEXT', size: 'small', sort: 1, scope: 'row' }
]
// 仅写入展示属性并合并现有配置，表单引用、参数和关系约束始终由原有链路维护。
const selectedSubFormActionBar = computed({
  get() {
    return normalizeBuiltInActionBar(safeParseConfig(selectedField.value?.componentProps).subFormConfig?.actionBar, ['add', 'remove'])
  },
  set(value) {
    if (!selectedField.value || !isSubFormField(selectedField.value)) return
    const componentProps = safeParseConfig(selectedField.value.componentProps)
    selectedField.value.componentProps = stringifyConfig({
      ...componentProps,
      subFormConfig: { ...(componentProps.subFormConfig || {}), actionBar: normalizeBuiltInActionBar(value, ['add', 'remove']) }
    })
  }
})

const selectedParameterContract = computed({
  get() {
    const componentProps = safeParseConfig(
      selectedField.value?.componentProps
    )
    return normalizeSubFormParameterContract(
      componentProps.subFormConfig?.parameterContract
    )
  },
  set(value) {
    // 非子表节点仅展示禁用配置，不接收编辑器初始化时的规范化回写。
    if (!selectedField.value || !isSubFormField(selectedField.value)) return
    const componentProps = safeParseConfig(
      selectedField.value.componentProps
    )
    selectedField.value.componentProps = stringifyConfig({
      ...componentProps,
      subFormConfig: {
        ...(componentProps.subFormConfig || {}),
        parameterContract: normalizeSubFormParameterContract(value)
      }
    })
  }
})

const selectedParameterMappingCount = computed(() =>
  Object.keys(selectedParameterContract.value.parameterMapping).length
    + Object.keys(selectedParameterContract.value.fieldInitializationMapping).length
)

const selectedSubListParameterContract = computed({
  get() {
    const componentProps = safeParseConfig(
      selectedField.value?.componentProps
    )
    return normalizeSubListParameterContract(
      componentProps.subListConfig?.parameterContract
    )
  },
  set(value) {
    // 禁用的参数编辑器仍会挂载，忽略其规范化回写，避免污染其他节点的配置。
    if (!selectedField.value || !isSubListField(selectedField.value)) return
    const componentProps = safeParseConfig(
      selectedField.value.componentProps
    )
    selectedField.value.componentProps = stringifyConfig({
      ...componentProps,
      subListConfig: {
        ...(componentProps.subListConfig || {}),
        parameterContract: normalizeSubListParameterContract(value)
      }
    })
  }
})
</script>

<style scoped>
.form-tip {
  width: 100%;
  margin-top: 4px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
  line-height: 1.5;
}

.number-unit {
  margin-left: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.sub-list-parameter-item :deep(.el-form-item__content) {
  min-width: 0;
}

.data-source-usage-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 14px;
}

.data-source-usage-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  min-height: 36px;
  padding: 6px 10px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 4px;
  background: #fff;
  color: var(--el-text-color-regular);
  cursor: pointer;
  font: inherit;
  text-align: left;
}

.data-source-usage-row:not(:disabled):hover,
.data-source-usage-row.active {
  border-color: var(--el-color-primary);
  color: var(--el-color-primary);
}

.data-source-usage-row:disabled {
  color: var(--el-text-color-disabled);
  background: var(--el-fill-color-light);
  cursor: not-allowed;
}

.data-source-usage-row.active {
  background: var(--el-color-primary-light-9);
}

.data-source-editor-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  min-height: 32px;
  margin-bottom: 8px;
}

.relation-summary {
  display: grid;
  grid-template-columns: 1fr;
  gap: 6px;
  padding: 8px 0 12px;
  margin-bottom: 12px;
  border-bottom: 1px solid #ebeef5;
}

.relation-summary div {
  display: flex;
  justify-content: space-between;
  gap: 12px;
  font-size: 12px;
  line-height: 20px;
}

.relation-summary span {
  color: #909399;
}

.relation-summary strong {
  max-width: 150px;
  overflow: hidden;
  color: #303133;
  font-weight: 500;
  text-align: right;
  text-overflow: ellipsis;
  white-space: nowrap;
}

/* 子表关系摘要固定同排，窄空间下只省略值，保留三项标签以便识别。 */
.relation-summary--inline {
  grid-template-columns: minmax(0, 1fr) auto minmax(0, 1fr);
  gap: 24px;
}

.relation-summary--inline > div {
  min-width: 0;
  justify-content: flex-start;
  gap: 8px;
}

.relation-summary--inline span {
  flex-shrink: 0;
}

.relation-summary--inline strong {
  min-width: 0;
  max-width: none;
  text-align: left;
}
</style>
