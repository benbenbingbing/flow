<template>
  <div class="list-button-config-panel">
    <div class="toolbar-actions">
      <el-dropdown split-button type="primary" size="small" @click="addCustom">
        添加自定义按钮
        <template #dropdown>
          <el-dropdown-menu>
            <el-dropdown-item
              v-for="opt in builtinOptions"
              :key="opt.key"
              :disabled="isBuiltinAdded(opt.key)"
              @click="addBuiltin(opt.key)"
            >
              {{ opt.label }}
            </el-dropdown-item>
          </el-dropdown-menu>
        </template>
      </el-dropdown>
    </div>

    <el-table
      ref="buttonTableRef"
      :data="buttons"
      size="small"
      border
      class="button-config-table"
    >
      <el-table-column label="排序" width="48" align="center">
        <template #default>
          <el-icon
            class="button-drag-handle"
            title="拖拽调整按钮顺序"
            aria-label="拖拽调整按钮顺序"
          >
            <Rank />
          </el-icon>
        </template>
      </el-table-column>
      <el-table-column label="启用" width="58" align="center">
        <template #default="{ row }">
          <el-checkbox v-model="row.enabled" />
        </template>
      </el-table-column>
      <el-table-column label="按钮名称" min-width="126">
        <template #default="{ row }">
          <el-input v-model="row.label" size="small" placeholder="按钮名称" />
        </template>
      </el-table-column>
      <el-table-column label="执行方式" min-width="280">
        <template #default="{ row }">
          <div class="execution-config">
            <div class="execution-config__main">
              <el-select v-model="row.type" size="small" class="execution-config__type">
                <el-option label="内置" value="built-in" />
                <el-option label="自定义" value="custom" />
              </el-select>
              <el-select
                v-if="row.type === 'built-in'"
                v-model="row.key"
                size="small"
                class="execution-config__choice"
              >
                <el-option v-for="opt in builtinOptions" :key="opt.key" :label="opt.label" :value="opt.key" />
              </el-select>
              <el-select
                v-else
                v-model="row.customMode"
                size="small"
                class="execution-config__choice"
                @change="handleCustomModeChange(row)"
              >
                <el-option label="函数" value="handler" />
                <el-option label="组件" value="component" />
                <el-option label="打开列表" value="open-list" />
                <el-option label="打开表单" value="open-form" />
                <el-option label="打开关联内容" value="open-related-content" />
                <el-option label="业务接口" value="event" />
              </el-select>
            </div>
            <div v-if="row.type === 'custom' && row.customMode === 'open-related-content'" class="execution-config__detail">
              <el-select v-model="row.compositionKey" size="small" filterable clearable placeholder="选择已配置的关联内容" style="width: 100%">
                <el-option v-for="item in relatedContentOptions" :key="item.compositionKey"
                  :label="item.config.name || item.config.target?.contentName || item.compositionKey"
                  :value="item.compositionKey" />
              </el-select>
              <div class="field-help">{{ type === 'row' ? '按当前行打开' : '选中一条记录后打开' }}，显示方式沿用关联内容配置。</div>
              <el-button v-if="!relatedContentOptions.length" link type="primary" size="small" @click="$emit('configure-related-content')">先到“关联内容”配置弹窗、抽屉或页面</el-button>
            </div>
            <el-button
              v-else-if="row.type === 'custom' && row.customMode === 'open-list'"
              size="small"
              type="primary"
              text
              class="execution-config__detail execution-config__open-list"
              @click="configureOpenList(row)"
            >
              {{ openListSummary(row) }}
            </el-button>
            <el-button
              v-else-if="row.type === 'custom' && row.customMode === 'event'"
              size="small"
              type="primary"
              text
              class="execution-config__detail"
              :disabled="!ownerId || !row.key"
              @click="configureButtonEvent(row)"
            >
              配置事件链
            </el-button>
            <el-select
              v-else-if="row.type === 'custom' && row.customMode !== 'open-form'"
              v-model="row.customHandler"
              size="small"
              class="execution-config__detail"
              filterable
              clearable
              :placeholder="row.customMode === 'component' ? '选择列表按钮组件' : '选择列表动作函数'"
              :aria-label="row.customMode === 'component' ? '列表按钮组件' : '列表动作函数'"
              :no-data-text="row.customMode === 'component' ? '暂无已注册的列表按钮组件' : '当前位置暂无已注册的列表动作函数'"
            >
              <!-- 保留已有引用，允许扩展尚未部署时编辑按钮的其他配置。 -->
              <el-option
                v-if="row.customHandler && !hasCustomExecutor(row)"
                :label="`${row.customHandler}（当前环境不可用）`"
                :value="row.customHandler"
                disabled
              />
              <el-option
                v-for="option in customExecutorOptions(row.customMode)"
                :key="option.name"
                :value="option.name"
                :label="option.label === option.name ? option.name : `${option.label}（${option.name}）`"
              />
            </el-select>
            <el-button
              v-else-if="row.type === 'custom'"
              size="small"
              type="primary"
              text
              class="execution-config__detail execution-config__open-list"
              @click="openAdvancedSettings(row)"
            >
              {{ targetFormSummary(row) }}
            </el-button>
          </div>
        </template>
      </el-table-column>
      <el-table-column label="权限码" min-width="190">
        <template #default="{ row }">
          <el-select
            v-model="row.perm"
            size="small"
            filterable
            allow-create
            clearable
            placeholder="选择或输入权限码"
            style="width: 100%"
          >
            <el-option-group label="标准权限">
              <el-option
                v-for="option in standardPermOptions"
                :key="option.code"
                :label="`${option.label} · ${option.code}`"
                :value="option.code"
              >
                <div class="permission-option">
                  <span>{{ option.label }}</span>
                  <small>{{ option.code }}</small>
                </div>
              </el-option>
            </el-option-group>
            <el-option-group v-if="customPermOptions.length" label="自定义权限">
              <el-option
                v-for="option in customPermOptions"
                :key="option.code"
                :label="`${option.label || '自定义'} · ${option.code}`"
                :value="option.code"
              />
            </el-option-group>
          </el-select>
        </template>
      </el-table-column>
      <el-table-column label="适用条件" min-width="170">
        <template #default="{ row }">
          <el-button size="small" text type="primary" @click="configureRule(row)">
            {{ ruleSummary(row) }}
          </el-button>
        </template>
      </el-table-column>
      <el-table-column label="操作" width="174" align="center" fixed="right">
        <template #default="{ row }">
          <el-button link type="primary" size="small" @click="openAdvancedSettings(row)">更多</el-button>
          <el-button
            link
            type="success"
            size="small"
            :loading="row._saving"
            @click="$emit('save', row)"
          >保存</el-button>
          <el-button link type="danger" size="small" @click="$emit('remove', row)">删除</el-button>
        </template>
      </el-table-column>
    </el-table>

    <ActionRuleEditorDialog
      ref="ruleEditorRef"
      :entity-fields="entityFields"
      :statuses="statuses"
      @save="saveRule"
    />

    <el-dialog v-model="advancedDialogVisible" title="按钮更多设置" width="560px">
      <el-form v-if="advancedButton" label-width="100px" class="advanced-settings-form">
        <el-form-item v-if="type === 'toolbar' && advancedButton.type === 'custom'" label="选择要求">
          <el-radio-group
            v-model="advancedButton.selectionRequirement"
            :disabled="requiresSingleSourceRecord(advancedButton) || ['batchDelete', 'exportSelected'].includes(advancedButton.key)"
          >
            <el-radio-button v-for="option in TOOLBAR_SELECTION_OPTIONS" :key="option.value" :value="option.value">{{ option.label }}</el-radio-button>
          </el-radio-group>
          <div class="field-help">{{ requiresSingleSourceRecord(advancedButton)
            ? '当前打开动作需要唯一的来源记录，固定为恰好一条。'
            : '无需选择时不限制勾选数量；其他要求不满足时禁用按钮。' }}</div>
        </el-form-item>
        <el-form-item label="图标">
          <el-input v-model="advancedButton.icon" placeholder="Element Plus 图标名" />
        </el-form-item>
        <el-form-item v-if="advancedButton.type === 'custom'" label="显示 loading">
          <el-switch
            :model-value="advancedButton.showLoading !== false"
            @update:model-value="value => advancedButton.showLoading = value"
          />
          <div class="field-help">默认开启，执行期间显示加载状态；关闭后仍会阻止重复点击。</div>
        </el-form-item>
        <el-form-item label="按钮样式">
          <el-select v-model="advancedButton.buttonType" style="width: 100%">
            <el-option label="默认" value="default" />
            <el-option label="主要" value="primary" />
            <el-option label="成功" value="success" />
            <el-option label="警告" value="warning" />
            <el-option label="危险" value="danger" />
            <el-option label="信息" value="info" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="type === 'row'" label="展示方式">
          <span class="field-help">操作列统一使用 link 文字链接样式，按钮样式用于设置文字颜色。</span>
        </el-form-item>
        <el-form-item v-if="type === 'row'" label="功能映射">
          <el-select
            v-model="advancedButton.mappedFieldCode"
            clearable
            filterable
            :disabled="!supportsCellAction(advancedButton)"
            placeholder="选择字段，点击该单元格执行本按钮"
            style="width: 100%"
          >
            <el-option
              v-for="field in mappingFieldOptions"
              :key="field.fieldCode"
              :value="field.fieldCode"
              :label="mappingFieldLabel(field)"
              :disabled="Boolean(mappingFieldOwner(field.fieldCode))"
            />
          </el-select>
          <div class="field-help">
            {{ supportsCellAction(advancedButton)
              ? '可选择全部字段；单元格点击沿用本按钮的权限、适用条件和执行方式。'
              : '组件按钮自行管理交互，暂不支持功能映射。' }}
          </div>
        </el-form-item>
        <el-form-item
          v-if="type === 'row' && supportsCellAction(advancedButton) && advancedButton.mappedFieldCode"
          label="映射后隐藏按钮"
          label-width="130px"
        >
          <el-switch v-model="advancedButton.hideWhenMapped" inline-prompt active-text="是" inactive-text="否" />
          <div class="field-help">仅隐藏操作列入口。映射字段未显示在列表中时，保留原按钮。</div>
        </el-form-item>
        <el-form-item v-if="canConfigureTargetForm(advancedButton)">
          <template #label>
            <span class="form-item-help-label">
              打开表单
              <el-tooltip
                content="未选择时继续按流程节点表单、默认表单等平台原逻辑解析；列表发布时会固定所选表单的当前激活发布版本，后续表单发布不会改变该列表版本。"
                placement="top"
                :show-after="300"
              >
                <el-icon class="help-icon"><QuestionFilled /></el-icon>
              </el-tooltip>
            </span>
          </template>
          <div class="target-form-settings">
            <el-select
              v-model="advancedButton.targetFormId"
              clearable
              filterable
              :loading="formOptionsLoading"
              placeholder="未配置，按平台原逻辑解析"
              style="width: 100%"
              @change="handleTargetFormChange(advancedButton)"
            >
              <el-option
                v-for="form in availableFormOptions"
                :key="form.id"
                :label="`${form.formName || form.formKey} (${form.formKey})`"
                :value="String(form.id)"
              >
                <div class="form-option">
                  <span>{{ form.formName || form.formKey }}</span>
                  <small>{{ form.formKey }} · 已发布</small>
                </div>
              </el-option>
            </el-select>
            <div class="field-help target-form-help">
              仅可选择当前实体下已启用且已有激活发布版本的表单。
            </div>
          </div>
        </el-form-item>
        <el-form-item
          v-if="advancedButton.type === 'custom' && advancedButton.customMode === 'open-form'"
          label="表单模式"
        >
          <el-radio-group
            v-if="type === 'row'"
            v-model="advancedButton.targetFormMode"
          >
            <el-radio-button value="VIEW">查看</el-radio-button>
            <el-radio-button value="EDIT">编辑</el-radio-button>
          </el-radio-group>
          <el-tag v-else type="info">新增</el-tag>
        </el-form-item>
        <PageParameterMappingEditor v-if="canConfigureTargetForm(advancedButton) && advancedButton.targetFormId" v-model="advancedButton.parameterMappings" :schema="buttonParameterSchema" :source-fields="entityFields" />
        <el-alert
          title="这里直接编辑当前按钮草稿，关闭弹窗不会丢失修改；仍需点击表格中的“保存”提交。"
          type="info"
          :closable="false"
          show-icon
        />
      </el-form>
      <template #footer>
        <el-button type="primary" @click="advancedDialogVisible = false">完成</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="openListDialogVisible" title="打开实体列表" width="620px">
      <el-form label-width="110px">
        <el-form-item label="目标实体" required>
          <EntityDefinitionPicker
            v-model="openListForm.targetEntityCode"
            placeholder="选择实体"
            value-key="entityCode"
            title="选择目标实体"
            :query="{ storageMode: 'DYNAMIC' }"
            @change="loadTargetLists"
          />
        </el-form-item>
        <el-form-item label="目标列表" required>
          <ListEntryScopeSettings owner-type="LIST_BUTTON" :owner-id="ownerId"
            :entry-key="openListTargetButton?.key" :entity-code="openListForm.targetEntityCode" :list-key="openListForm.targetListKey">
            <el-select v-model="openListForm.targetListKey" @change="loadListParameterSchema" placeholder="选择 listKey" style="width: 100%">
              <el-option
                v-for="list in targetListOptions"
                :key="list.listKey"
                :label="`${list.listName || list.listKey} (${list.listKey})`"
                :value="list.listKey"
              />
            </el-select>
          </ListEntryScopeSettings>
        </el-form-item>
        <PageParameterMappingEditor v-model="openListForm.parameterMappings" :schema="listParameterSchema" :source-fields="entityFields" />
        <el-form-item label="打开方式">
          <el-radio-group v-model="openListForm.presentation">
            <el-radio-button value="DIALOG">弹窗</el-radio-button>
            <el-radio-button value="DRAWER">抽屉</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="选择方式">
          <el-radio-group v-model="openListForm.selectionMode">
            <el-radio-button value="NONE">仅查看</el-radio-button>
            <el-radio-button value="SINGLE">单选</el-radio-button>
            <el-radio-button value="MULTIPLE">多选</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="标题">
          <el-input v-model="openListForm.openListTitle" placeholder="留空使用“选择数据”" />
        </el-form-item>
        <SettingsSection
          title="高级映射"
          description="仅在需要可信上下文关系或自定义选择结果处理时配置"
        >
          <template #summary>
            {{ openListForm.relationKey || openListForm.selectionHandler ? '已配置' : '未配置' }}
          </template>
          <el-form-item label="上下文关系">
            <el-input v-model="openListForm.relationKey" placeholder="可选：服务端注册的 relationKey" />
          </el-form-item>
          <el-form-item label="选择回调">
            <el-input v-model="openListForm.selectionHandler" placeholder="可选：已注册的前端选择结果处理器" />
          </el-form-item>
        </SettingsSection>
        <el-alert
          type="info"
          :closable="false"
          title="行按钮会自动传递来源实体、来源数据 ID 和 relationKey；后端重新加载来源数据生成可信上下文。"
        />
      </el-form>
      <template #footer>
        <el-button @click="openListDialogVisible = false">取消</el-button>
        <el-button type="primary" @click="saveOpenListConfig">保存打开列表设置</el-button>
      </template>
    </el-dialog>

    <el-dialog
      v-model="buttonEventDialogVisible"
      :title="`${buttonEventTarget?.label || '按钮'}事件绑定`"
      width="1040px"
      append-to-body
      destroy-on-close
    >
      <EventBindingEditor
        owner-type="LIST"
        :owner-id="String(ownerId || '')"
        target-type="BUTTON"
        :target-key="buttonEventTarget?.key || ''"
        :target-name="buttonEventTarget?.label || ''"
        :allowed-events="type === 'row'
          ? ['ROW_BUTTON_CLICK']
          : ['TOOLBAR_BUTTON_CLICK']"
        :field-options="eventFieldOptions"
        title="按钮执行链"
        @changed="emit('events-changed')"
      />
    </el-dialog>
  </div>
</template>

<script setup>
import { ref, computed, nextTick, onBeforeUnmount, onMounted, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { QuestionFilled, Rank } from '@element-plus/icons-vue'
import Sortable from 'sortablejs'
import { getEntityPermissionOptions } from '@/api/system/menu'
import { getEntityStatusList } from '@/api/entityStatus'
import { entityApi } from '@/api/entity'
import PageParameterMappingEditor from '@/components/page-parameters/PageParameterMappingEditor.vue'
import { getFormsByEntity, getFormRuntimeRelease } from '@/api/entityForm'
import { entityListConfigApi } from '@/api/entityListConfig'
import ActionRuleEditorDialog from '@/components/ActionRuleEditorDialog.vue'
import ListEntryScopeSettings from './ListEntryScopeSettings.vue'
import EntityDefinitionPicker from '@/components/EntityDefinitionPicker.vue'
import SettingsSection from '@/components/SettingsSection.vue'
import EventBindingEditor from '@/components/ui-config/EventBindingEditor.vue'
import { getExtensionCatalog } from '@/extensions/core/catalog.js'
import { resolveEntityPermissionOptions } from '@/extensions/core/registries/entityActionRuleRegistry.js'
import { ACTION_RULE_VERSION, summarizeActionRule } from '@/shared/action-rules'
import { safeParseConfig } from '@flow/workflow-core/config-runtime'
import { LIST_IMPORT_BUTTON_PRESET, resolveListButtonType } from '@/shared/list-config-design'
import { mappedFieldCode, supportsCellAction } from '@/shared/list-cell-action'
import { isButtonRelatedContent } from '@/shared/list-related-content'
import { TOOLBAR_SELECTION_OPTIONS, requiresSingleSourceRecord, toolbarSelectionRequirement } from '@/shared/list-selection'

const props = defineProps({
  mappingFields: { type: Array, default: () => [] },
  relatedContents: { type: Array, default: () => [] },
  type: {
    type: String,
    default: 'toolbar' // 'toolbar' | 'row'
  },
  entityCode: {
    type: String,
    default: ''
  },
  entityId: {
    type: [String, Number],
    default: ''
  },
  entityFields: {
    type: Array,
    default: () => []
  },
  ownerId: {
    type: [String, Number],
    default: ''
  },
  modelValue: {
    type: Array,
    default: () => []
  }
})

const emit = defineEmits([
  'update:modelValue',
  'save',
  'remove',
  'reorder',
  'events-changed',
  'configure-related-content'
])

const relatedContentOptions = computed(() => props.relatedContents.filter(item =>
  item.config?.enabled !== false && isButtonRelatedContent(item)))

// 与扩展管理共用已安装的目录。函数按运行时的行/工具栏注册位置筛选，组件可用于两处。
const listActionExtensions = getExtensionCatalog({ type: 'LIST_ACTION' })
const listButtonExtensions = getExtensionCatalog({ type: 'LIST_BUTTON' })
const listActionOptions = computed(() => {
  const target = props.type === 'row' ? 'ROW' : 'TOOLBAR'
  return listActionExtensions.filter(option => option.targets.includes(target))
})

function customExecutorOptions(mode) {
  return mode === 'component' ? listButtonExtensions : listActionOptions.value
}

function hasCustomExecutor(row) {
  return customExecutorOptions(row.customMode).some(option => option.name === row.customHandler)
}

const buttons = computed({
  get: () => props.modelValue || [],
  set: (val) => emit('update:modelValue', val)
})

const permissionOptions = ref([])
const statuses = ref([])
const buttonTableRef = ref(null)
const ruleEditorRef = ref()
const advancedDialogVisible = ref(false)
const advancedButton = ref(null)
// 使用完整字段集合（含系统字段、隐藏字段和虚拟列），不依赖 showInList/isQuery。
const mappingFieldOptions = computed(() => props.mappingFields.filter(field => field.fieldCode))

/** 返回占用字段的其他按钮，避免同一个单元格映射到多个动作。 */
function mappingFieldOwner(code) {
  return buttons.value.find(button => button !== advancedButton.value
    && mappedFieldCode(button) === code)
}

function mappingFieldLabel(field) {
  const owner = mappingFieldOwner(field.fieldCode)
  return `${field.fieldName || field.fieldCode} (${field.fieldCode})${owner ? ` · 已映射到${owner.label || owner.key}` : ''}`
}
const buttonParameterSchema = ref({})
const listParameterSchema = ref({})
const openListDialogVisible = ref(false)
const buttonEventDialogVisible = ref(false)
const buttonEventTarget = ref(null)
const openListTargetButton = ref(null)
const targetListOptions = ref([])
const openListForm = ref(createOpenListForm())
const formOptions = ref([])
const formOptionsLoading = ref(false)
let sortableInstance = null
const eventFieldOptions = computed(() =>
  props.entityFields
    .filter(field => !field.isSystem)
    .map(field => ({
      label: field.fieldName || field.fieldCode,
      value: field.fieldCode
    }))
)

const standardPermOptions = computed(() => permissionOptions.value.filter(option => option.category === 'STANDARD'))
const customPermOptions = computed(() => permissionOptions.value.filter(option => option.category !== 'STANDARD'))
const availableFormOptions = computed(() =>
  formOptions.value.filter(form =>
    Number(form?.status) === 1
    && Boolean(form?.activeReleaseId)
  )
)

const TOOLBAR_BUILTIN = {
  import: LIST_IMPORT_BUTTON_PRESET,
  create: { key: 'create', type: 'built-in', label: '新增数据', icon: 'Plus', buttonType: 'primary', sort: 1, enabled: true },
  exportSelected: { key: 'exportSelected', type: 'built-in', label: '导出选中', icon: 'Download', buttonType: 'default', sort: 2, enabled: true },
  exportAll: { key: 'exportAll', type: 'built-in', label: '导出全部', icon: 'Download', buttonType: 'default', sort: 3, enabled: true },
  batchDelete: { key: 'batchDelete', type: 'built-in', label: '批量删除', icon: 'Delete', buttonType: 'danger', sort: 4, enabled: true }
}

const ROW_BUILTIN = {
  view: { key: 'view', type: 'built-in', label: '查看', buttonType: 'primary', link: true, sort: 1, enabled: true },
  edit: { key: 'edit', type: 'built-in', label: '编辑', buttonType: 'primary', link: true, sort: 2, enabled: true },
  restartProcess: { key: 'restartProcess', type: 'built-in', label: '重新发起', buttonType: 'primary', link: true, sort: 5, enabled: false },
  approve: { key: 'approve', type: 'built-in', label: '审批', buttonType: 'warning', link: true, sort: 3, enabled: true },
  delete: { key: 'delete', type: 'built-in', label: '删除', buttonType: 'danger', link: true, sort: 4, enabled: true }
}

const builtinPresets = computed(() => props.type === 'toolbar' ? TOOLBAR_BUILTIN : ROW_BUILTIN)
const builtinOptions = computed(() => Object.values(builtinPresets.value))

function isBuiltinAdded(key) {
  return buttons.value.some(b => b.type === 'built-in' && b.key === key)
}

function addBuiltin(key) {
  if (isBuiltinAdded(key)) {
    ElMessage.warning('该内置按钮已添加')
    return
  }
  const preset = builtinPresets.value[key]
  if (!preset) return
  buttons.value.push(withDefaults({ ...preset }))
}

function addCustom() {
  buttons.value.push({
    key: 'custom_' + Date.now(),
    type: 'custom',
    customMode: 'handler',
    label: '自定义按钮',
    icon: '',
    buttonType: 'default',
    sort: buttons.value.length + 1,
    enabled: true,
    perm: '',
    customHandler: '',
    selectionRequirement: 'NONE',
    link: props.type === 'row'
  })
}

function handleCustomModeChange(row) {
  if (row.customMode !== 'open-related-content') delete row.compositionKey
  else row.customHandler = ''
  // 两类扩展共用存储字段。主动切换时清掉新方式无法使用的旧值。
  if (['handler', 'component'].includes(row.customMode) && !hasCustomExecutor(row)) {
    row.customHandler = ''
  }
  if (row.customMode === 'open-form') {
    row.customHandler = ''
    row.targetFormMode = props.type === 'toolbar' ? 'CREATE' : 'VIEW'
    return
  }
  delete row.targetFormMode
  delete row.targetFormId
  delete row.targetFormReleaseId
  delete row.targetFormReleaseVersion
  loadButtonParameterSchema(row)
}

function configureButtonEvent(button) {
  if (!button.key) {
    ElMessage.warning('请先填写按钮稳定编码')
    return
  }
  buttonEventTarget.value = button
  buttonEventDialogVisible.value = true
}

async function openAdvancedSettings(row) {
  if (props.type === 'toolbar' && row.type === 'custom') {
    row.selectionRequirement = toolbarSelectionRequirement(row)
  }
  row.buttonType = resolveListButtonType(row)
  row.hideWhenMapped = row.hideWhenMapped === true
  normalizeTargetFormMode(row)
  advancedButton.value = row
  if (canConfigureTargetForm(row)) {
    await loadFormOptions()
  }
  await loadButtonParameterSchema(row)
  advancedDialogVisible.value = true
}

function canConfigureTargetForm(row) {
  if (!row) return false
  if (row.type === 'custom') {
    return row.customMode === 'open-form'
  }
  if (props.type === 'toolbar') {
    return row.key === 'create'
  }
  return ['view', 'edit', 'approve', 'restartProcess'].includes(row.key)
}

function normalizeTargetFormMode(row) {
  if (row?.type !== 'custom' || row.customMode !== 'open-form') return
  if (props.type === 'toolbar') {
    row.targetFormMode = 'CREATE'
  } else if (!['VIEW', 'EDIT'].includes(row.targetFormMode)) {
    row.targetFormMode = 'VIEW'
  }
}

async function loadFormOptions() {
  if (!props.entityId || formOptionsLoading.value) return
  formOptionsLoading.value = true
  try {
    const response = await getFormsByEntity(String(props.entityId))
    formOptions.value = Array.isArray(response)
      ? response
      : response?.records || response?.list || response?.data || []
  } catch (error) {
    console.error('加载实体表单失败:', error)
    formOptions.value = []
    ElMessage.error(error?.message || '加载可选表单失败')
  } finally {
    formOptionsLoading.value = false
  }
}

function handleTargetFormChange(row) {
  delete row.targetFormReleaseId
  delete row.targetFormReleaseVersion
  loadButtonParameterSchema(row)
}

/** 参数下拉读取已发布声明，与发布后运行的目标版本保持同一契约。 */
async function loadButtonParameterSchema(row) {
  buttonParameterSchema.value = {}
  if (!row?.targetFormId) return
  try {
    const release = await getFormRuntimeRelease(row.targetFormId)
    if (advancedButton.value !== row) return
    buttonParameterSchema.value = safeParseConfig(safeParseConfig(release?.snapshotDocument).form?.viewConfig).inputParameterSchema || {}
  } catch (error) { ElMessage.error(error?.message || '加载目标输入参数失败') }
}
async function loadListParameterSchema() {
  listParameterSchema.value = {}
  const target = targetListOptions.value.find(item => item.listKey === openListForm.value.targetListKey)
  if (!target) return
  try {
    const releases = await entityListConfigApi.getReleases(target.id)
    if (openListForm.value.targetListKey !== target.listKey) return
    const release = releases.find(item => item.status === 'ACTIVE')
    listParameterSchema.value = safeParseConfig(safeParseConfig(release?.snapshotDocument).list?.viewConfig).inputParameterSchema || {}
  } catch (error) { ElMessage.error(error?.message || '加载目标输入参数失败') }
}

function targetFormSummary(row) {
  const form = availableFormOptions.value.find(item =>
    String(item.id) === String(row.targetFormId || '')
  )
  if (form) return `表单：${form.formName || form.formKey}`
  return row.targetFormId ? '已配置表单' : '配置表单'
}

function createOpenListForm(button = {}) {
  return {
    targetEntityCode: button.targetEntityCode || '',
    targetListKey: button.targetListKey || '',
    parameterMappings: button.parameterMappings || [],
    presentation: button.presentation || 'DIALOG',
    selectionMode: button.selectionMode || 'NONE',
    openListTitle: button.openListTitle || '',
    relationKey: button.relationKey || '',
    selectionHandler: button.selectionHandler || ''
  }
}

async function configureOpenList(row) {
  openListTargetButton.value = row
  openListForm.value = createOpenListForm(row)
  await loadTargetLists(openListForm.value.targetEntityCode, false)
  openListDialogVisible.value = true
}

async function loadTargetLists(entityCode, reset = true) {
  if (reset) {
    openListForm.value.targetListKey = ''
  }
  const options = entityCode
    ? await entityApi.resolveOptions({ entityCodes: [entityCode] }).catch(() => [])
    : []
  const entity = options?.[0]
  if (!entity?.id) {
    targetListOptions.value = []
    return
  }
  try {
    const response = await entityListConfigApi.getByEntityId(entity.id)
    targetListOptions.value = Array.isArray(response)
      ? response
      : response?.records || response?.list || response?.data || []
    if (!openListForm.value.targetListKey) {
      openListForm.value.targetListKey =
        targetListOptions.value.find(item => item.isDefault)?.listKey
        || targetListOptions.value[0]?.listKey
        || ''
    }
    await loadListParameterSchema()
  } catch (error) {
    console.error('加载目标列表失败:', error)
    targetListOptions.value = []
  }
}

function saveOpenListConfig() {
  if (!openListForm.value.targetEntityCode || !openListForm.value.targetListKey) {
    ElMessage.warning('请选择目标实体和目标列表')
    return
  }
  Object.assign(openListTargetButton.value, openListForm.value)
  openListDialogVisible.value = false
}

function openListSummary(row) {
  if (!row.targetEntityCode || !row.targetListKey) return '配置列表'
  return `${row.targetEntityCode}/${row.targetListKey}`
}

async function loadPermOptions() {
  if (!props.entityCode) return
  try {
    const [serverOptions, extensionOptions, statusList] = await Promise.all([
      getEntityPermissionOptions(props.entityCode),
      resolveEntityPermissionOptions({ entityCode: props.entityCode, type: props.type }),
      getEntityStatusList(props.entityCode)
    ])
    const merged = [...(serverOptions || []), ...(extensionOptions || [])]
    permissionOptions.value = merged.filter((option, index) =>
      option?.code && merged.findIndex(item => item?.code === option.code) === index
    )
    statuses.value = statusList || []
    normalizeButtons()
  } catch (e) {
    console.error('加载权限码失败:', e)
    permissionOptions.value = []
    statuses.value = []
  }
}

function initButtonSortable() {
  const tableBody = buttonTableRef.value?.$el
    ?.querySelector('.el-table__body-wrapper tbody')
  if (!tableBody) return

  sortableInstance?.destroy()
  sortableInstance = new Sortable(tableBody, {
    handle: '.button-drag-handle',
    animation: 150,
    onEnd: ({ oldIndex, newIndex }) => {
      if (
        oldIndex == null
        || newIndex == null
        || oldIndex === newIndex
      ) {
        return
      }
      emit('reorder', { oldIndex, newIndex })
    }
  })
}

onMounted(async () => {
  await loadPermOptions()
  await nextTick()
  initButtonSortable()
})

watch(() => props.entityCode, () => {
  loadPermOptions()
})

watch(() => props.modelValue, () => {
  normalizeButtons()
}, { deep: true })

watch(
  () => buttons.value.map(button => button.id || button.key).join('|'),
  () => nextTick(initButtonSortable)
)

onBeforeUnmount(() => {
  sortableInstance?.destroy()
})

function standardPermission(key) {
  const actionMap = {
    create: 'create',
    import: 'import',
    exportSelected: 'export',
    exportAll: 'export-all',
    batchDelete: 'batch-delete',
    view: 'view',
    edit: 'update',
    approve: 'approve',
    restartProcess: 'restart-process',
    delete: 'delete'
  }
  const action = actionMap[key]
  return action && props.entityCode ? `entity:${props.entityCode.toLowerCase()}:${action}` : ''
}

function withDefaults(button) {
  const normalized = { ...button }
  if (normalized.key === 'restartProcess') normalized.enabled = button.enabled === true
  normalized.buttonType = resolveListButtonType(normalized)
  if (normalized.type === 'built-in') {
    normalized.perm = standardPermission(normalized.key)
  }
  if (!normalized.availabilityRule) {
    normalized.availabilityRule = defaultRule(normalized.key)
  }
  return normalized
}

function normalizeButtons() {
  for (const button of buttons.value) {
    // 参数映射变化可能使打开动作需要唯一来源；同步更多设置的回显，避免保存值与显示不符。
    if (props.type === 'toolbar' && button.type === 'custom') {
      button.selectionRequirement = toolbarSelectionRequirement(button)
    }
    if (!button.buttonType) {
      button.buttonType = resolveListButtonType(button)
    }
    if (button.type === 'built-in') {
      const permission = standardPermission(button.key)
      if (permission && button.perm !== permission) {
        button.perm = permission
      }
      if (!button.availabilityRule) {
        const rule = defaultRule(button.key)
        if (rule) button.availabilityRule = rule
      }
    }
    normalizeTargetFormMode(button)
  }
}

/** 为未配置适用条件的内置按钮提供默认规则，编辑与删除采用相同的本人草稿/撤回限制。 */
function defaultRule(key) {
  if (key === 'edit' || key === 'delete' || key === 'batchDelete') {
    const ownershipAndState = {
      type: 'GROUP',
      logic: 'AND',
      children: [
        {
          type: 'GROUP',
          logic: 'OR',
          children: [
            { type: 'RELATION', relation: 'CURRENT_USER_IS_CREATOR' },
            { type: 'RELATION', relation: 'CURRENT_USER_IS_SUBMITTER' }
          ]
        },
        {
          type: 'GROUP',
          logic: 'OR',
          children: [
            {
              type: 'GROUP',
              logic: 'AND',
              children: [
                { type: 'PROCESS_STATE', lifecycleVersion: 1, operator: 'EQ', value: 'NOT_STARTED' },
                { type: 'STATUS_CATEGORY', operator: 'EQ', value: 'NEW' }
              ]
            },
            {
              type: 'GROUP', logic: 'AND', children: [
                { type: 'PROCESS_STATE', lifecycleVersion: 1, operator: 'EQ', value: 'COMPLETED' },
                { type: 'STATUS_CATEGORY', operator: 'EQ', value: 'WITHDRAWN' }
              ]
            }
          ]
        }
      ]
    }
    const disabled = key === 'batchDelete'
    return {
      version: ACTION_RULE_VERSION,
      visibleWhen: disabled ? null : ownershipAndState,
      enabledWhen: disabled ? ownershipAndState : null,
      disabledMessage: disabled ? '选中数据中存在不可删除的数据' : ''
    }
  }
  if (key === 'approve') {
    return {
      version: ACTION_RULE_VERSION,
      visibleWhen: {
        type: 'GROUP',
        logic: 'AND',
        children: [
          { type: 'RELATION', relation: 'CURRENT_USER_IS_ASSIGNEE' },
          { type: 'PROCESS_STATE', lifecycleVersion: 1, operator: 'EQ', value: 'RUNNING' }
        ]
      },
      enabledWhen: null,
      disabledMessage: ''
    }
  }
  return null
}

function configureRule(row) {
  ruleEditorRef.value?.open(row)
}

function saveRule({ button, rule }) {
  button.availabilityRule = rule
}

function ruleSummary(row) {
  return summarizeActionRule(row.availabilityRule)
}
</script>

<style scoped>
.list-button-config-panel {
  .toolbar-actions {
    margin-bottom: 12px;
  }
}

.button-drag-handle {
  cursor: grab;
  color: var(--el-text-color-secondary);
}

.button-drag-handle:hover {
  color: var(--el-color-primary);
}

.button-drag-handle:active {
  cursor: grabbing;
}

.button-config-table :deep(.sortable-ghost) {
  opacity: 0.45;
}

.execution-config {
  display: flex;
  min-width: 0;
  flex-direction: column;
  gap: 6px;
}

.execution-config__main {
  display: flex;
  min-width: 0;
  gap: 6px;
}

.execution-config__type {
  width: 82px;
  flex: 0 0 82px;
}

.execution-config__choice {
  min-width: 0;
  flex: 1;
}

.execution-config__detail {
  width: 100%;
}

.execution-config__open-list {
  justify-content: flex-start;
  overflow: hidden;
}

.advanced-settings-form {
  padding-right: 12px;
}

.advanced-settings-form :deep(.el-form-item__content) {
  min-width: 0;
}

.advanced-settings-form .field-help {
  width: 100%;
  margin: 6px 0 0;
  white-space: normal;
  overflow-wrap: anywhere;
  line-height: 1.5;
}

.field-help {
  margin-left: 10px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.form-item-help-label {
  display: inline-flex;
  align-items: center;
  gap: 4px;
}

.help-icon {
  color: var(--el-text-color-secondary);
  cursor: help;
}

.target-form-settings {
  width: 100%;
}

.target-form-help {
  margin: 6px 0 0;
  line-height: 1.5;
}

.form-option {
  display: flex;
  min-width: 0;
  flex-direction: column;
}

.form-option small {
  overflow: hidden;
  color: var(--el-text-color-secondary);
  text-overflow: ellipsis;
}

.permission-option {
  display: flex;
  flex-direction: column;
}
.permission-option small {
  color: var(--el-text-color-secondary);
}
</style>
