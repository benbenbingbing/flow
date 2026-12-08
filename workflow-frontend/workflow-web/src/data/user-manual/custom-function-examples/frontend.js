// 示例清单跟随实现文件放在业务扩展目录，name 与设计器保存的注册名一致。
function registered({ type, name, title, summary, file, code, kind, metadata, manifestFields, extraSnippets = [], additionalSteps = [], note }) {
  const manifest = {
    schemaVersion: 1,
    type,
    name,
    label: title,
    version: 1,
    implementation: { path: `./pc/${file}`, export: 'default', kind },
    ...(metadata && { metadata }),
    ...manifestFields
  }
  return {
    title,
    summary,
    snippets: [
      { label: `pc/${file}`, code },
      ...extraSnippets,
      { label: `${name.replaceAll(':', '-')}.v1.extension.json`, code: JSON.stringify(manifest, null, 2) }
    ],
    steps: [
      '在 workflow-frontend/custom/biz-<业务模块>/src/extensions/ 下创建该扩展的目录，清单与 pc 子目录一起保存。',
      '在交付配置中启用业务模块，重新构建并部署管理端。配置中引用清单的 name。',
      ...additionalSteps
    ],
    note
  }
}

function listAction(name, title, summary, targets, body, note) {
  return registered({
    type: 'LIST_ACTION',
    name,
    title,
    summary,
    file: `${name}.js`,
    kind: 'FUNCTION',
    manifestFields: { targets },
    code: `import { ElMessage } from 'element-plus'

${body}`,
    note
  })
}

function configurationSnippet(label, configuration) {
  return { label, code: JSON.stringify(configuration, null, 2) }
}

const formTitleConfig = configurationSnippet('组件参数 · JSON', { title: '基本信息' })

const detailComponent = registered({
  type: 'FORM',
  name: 'GuideSummaryForm',
  title: '自定义表单组件',
  summary: '组件从 modelValue 读取表单数据，发出 update:modelValue 更新草稿，并通过 validate 参与宿主校验。',
  file: 'SummaryForm.vue',
  kind: 'COMPONENT',
  extraSnippets: [formTitleConfig],
  metadata: {
    usageContexts: ['PAGE'],
    supportedModes: ['create', 'edit', 'approve', 'view'],
    capabilities: { exposesValidate: true },
    configSchema: [{ key: 'title', label: '标题', type: 'text', description: '显示在表单字段上方' }]
  },
  code: `<template>
  <h3>{{ config.title || '基本信息' }}</h3>
  <el-form-item label="数据名称">
    <el-input :model-value="modelValue.name || ''" :disabled="readonly || mode === 'view'"
      @update:model-value="updateName" />
  </el-form-item>
</template>

<script setup>
import { customFormProps, customFormEmits } from '@flow/workflow-extensions/contracts/form'

const props = defineProps(customFormProps)
const emit = defineEmits(customFormEmits)

function updateName(name) {
  console.info('表单输入', { mode: props.mode, readonly: props.readonly, nameLength: name.length })
  emit('update:modelValue', { ...props.modelValue, name })
}

// 宿主提交或应用弹窗草稿时检查当前字段。
function validate() {
  return Boolean(props.modelValue.name?.trim())
}

defineExpose({ validate })
</script>`
})

export default {
  listRowFunction: listAction('guideRowAction', '操作列按钮函数', '操作列函数通过 row 读取当前记录。宿主负责权限、适用条件和异步执行状态。', ['ROW'],
    `export default async function showRow({ row, entityCode, config, refresh }) {
  if (!row?.id) return
  console.info('操作列', { entityCode, buttonKey: config?.key, recordId: row.id })
  ElMessage.info('当前记录：' + (row.name || row.id))
  await refresh?.()
}`),
  listToolbarFunction: listAction('guideToolbarAction', '工具栏按钮函数', '工具栏函数使用 selectedRows 接收勾选的记录，可按按钮的选择要求处理空选和多选。', ['TOOLBAR'],
    `export default function showSelection({ selectedRows = [], entityCode, config }) {
  console.info('工具栏', { entityCode, buttonKey: config?.key, selectedIds: selectedRows.map(row => row.id) })
  if (!selectedRows.length) {
    ElMessage.warning('请先勾选记录')
    return
  }
  ElMessage.info('已选择 ' + selectedRows.length + ' 条记录')
}`),
  listSelection: listAction('guideSelectionCallback', '打开列表后的选择回调', '宿主在确认选择后传入目标列表选中的 rows。行按钮额外传入来源记录 row。', ['ROW', 'TOOLBAR'],
    `export default function acceptSelection({ rows = [], row, config }) {
  const targetIds = rows.map(item => item.id)
  console.info('列表选择回调', { buttonKey: config?.key, sourceId: row?.id, targetIds })
  const source = row?.name || row?.id || '工具栏'
  ElMessage.success(source + ' 已选择 ' + targetIds.length + ' 条记录')
}`, '如需业务回写，在函数中调用经过权限校验的业务接口，成功后执行 refresh。'),
  listButtonComponent: registered({
    type: 'LIST_BUTTON',
    name: 'GuideRefreshButton',
    title: '列表按钮组件',
    summary: '组件直接渲染列表中的按钮，点击行为在组件内部实现。mode 区分操作列与工具栏，disabled 由宿主计算。',
    file: 'RefreshButton.vue',
    kind: 'COMPONENT',
    code: `<template>
  <el-button :link="mode === 'row'" :disabled="disabled || pending"
    :loading="pending" :title="reason" @click="reload">刷新</el-button>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { listButtonProps } from '@flow/workflow-extensions/contracts/list-action'

const props = defineProps(listButtonProps)
const pending = ref(false)

async function reload() {
  if (props.disabled || pending.value) return
  console.info('列表按钮组件', { mode: props.mode, recordId: props.row?.id })
  pending.value = true
  try {
    await props.context.refresh?.()
  } catch (error) {
    ElMessage.error(error.message || '刷新失败')
  } finally {
    pending.value = false
  }
}
</script>`
  }),
  listRenderer: registered({
    type: 'LIST',
    name: 'GuideList',
    title: '自定义列表组件',
    summary: '注册前端组件即可渲染整张列表。组件从宿主读取数据和分页状态，也可通过 runtime.viewConfig 读取同名后端 Provider 增强的结构。',
    file: 'GuideList.vue',
    kind: 'COMPONENT',
    extraSnippets: [configurationSnippet('组件参数 · JSON', { title: '项目列表' })],
    metadata: {
      usageContexts: ['PAGE'],
      configSchema: [{ key: 'title', label: '标题', type: 'text', description: '显示在列表上方' }]
    },
    code: `<template>
  <h3>{{ config.title || entityName }}</h3>
  <p v-if="runtime.viewConfig?.guideHint">{{ runtime.viewConfig.guideHint }}</p>
  <el-button :loading="loading || tableLoading" @click="runtime.reload()">刷新</el-button>
  <ul>
    <li v-for="row in dataList" :key="row.id">{{ row.name || row.id }}</li>
  </ul>
  <el-pagination :current-page="pageNum" :page-size="pageSize" :total="total"
    layout="prev, pager, next" @current-change="changePage" />
</template>

<script setup>
import { customListProps, customListEmits } from '@flow/workflow-extensions/contracts/list'

const props = defineProps(customListProps)
const emit = defineEmits(customListEmits)

function changePage(page) {
  console.info('列表翻页', { page, pageSize: props.pageSize, total: props.total })
  emit('pageChange', page)
}
</script>`,
    note: '接入编辑、删除等行操作时，使用宿主 runtime 的操作入口和 canAction 检查。'
  }),
  cellRenderer: registered({
    type: 'LIST_CELL',
    name: 'GuideCell',
    title: '单元格渲染组件',
    summary: '组件接收当前列的 value、行数据和 renderConfig 对应的 config。示例用文本插值展示并保留 0 和 false。',
    file: 'GuideCell.vue',
    kind: 'COMPONENT',
    extraSnippets: [configurationSnippet('组件参数 · JSON', { prefix: '预算 ' })],
    metadata: { configSchema: [{ key: 'prefix', label: '前缀', type: 'text', description: '展示在列值前的文字' }] },
    code: `<template>
  <span>{{ value == null || value === '' ? '—' : (config.prefix || '') + value }}</span>
</template>

<script setup>
import { listCellProps } from '@flow/workflow-extensions/contracts/list-cell'

defineProps(listCellProps)
</script>`
  }),
  formRenderer: detailComponent,
  formButtonComponent: {
    ...detailComponent,
    title: '表单按钮弹窗组件',
    snippets: detailComponent.snippets.filter(snippet => snippet !== formTitleConfig),
    summary: '表单按钮打开已注册的 FORM 组件。修改写入弹窗草稿，点击应用时由宿主调用 validate 并将草稿回填当前表单。'
  },
  formButtonFunction: listAction('guideFormAction', '表单按钮函数', '表单运行时复用 LIST_ACTION 注册表，同时传入 formData 和 updateFormData。', ['ROW'],
    `export default function trimFormName({ formData, mode, recordId, config, updateFormData }) {
  const name = formData?.name
  if (typeof name !== 'string') return
  console.info('表单按钮', { mode, recordId, buttonKey: config?.key, nameLength: name.length })
  updateFormData({ ...formData, name: name.trim() })
  ElMessage.success('数据名称已整理')
}`, '变更写入当前表单草稿，保存仍由表单的保存动作完成。'),
  formField: registered({
    type: 'FIELD',
    name: 'guideTextField',
    title: '自定义字段组件',
    summary: '字段组件通过 modelValue 接收当前值。公共 useFormField 负责字段禁用状态、值更新和 change 等事件。',
    file: 'GuideTextField.vue',
    kind: 'COMPONENT',
    extraSnippets: [configurationSnippet('组件参数 · JSON', { maxLength: 30 })],
    metadata: {
      supportedFieldTypes: ['STRING', 'TEXT'],
      configSchema: [{ key: 'maxLength', label: '最大长度', type: 'number', defaultValue: 30, min: 1, description: '输入框允许的最大字符数' }]
    },
    code: `<template>
  <el-input :model-value="fieldValue" :disabled="isDisabled" :placeholder="placeholder"
    :maxlength="parsedComponentProps.maxLength"
    @update:model-value="changeValue" @blur="handleBlur" @focus="handleFocus" />
</template>

<script setup>
import { formFieldProps, formFieldEmits } from '@flow/workflow-core/extensions/contracts/form-field'
import { useFormField } from '@/extensions/contracts/runtime.js'

const props = defineProps(formFieldProps)
const emit = defineEmits(formFieldEmits)
const { fieldValue, isDisabled, placeholder, parsedComponentProps, handleChange, handleBlur, handleFocus } = useFormField(props, emit)

function changeValue(value) {
  console.info('字段输入', { fieldCode: props.field.fieldCode, maxLength: parsedComponentProps.value.maxLength, valueLength: value.length })
  handleChange(value)
}
</script>`,
    note: '这里的 @ 指管理端源码别名。可用字段类型由清单的 supportedFieldTypes 约束。'
  }),
  validator: registered({
    type: 'VALIDATOR',
    name: 'guideMinLength',
    title: '自定义字段校验器',
    summary: '通过 context.formData 按字段编码读取本次校验时的表单值，包含未保存的修改。示例按项目类型校验项目名称的最少字符数。返回 true 表示通过，返回字符串时由字段展示错误。',
    file: 'minLength.js',
    kind: 'OBJECT',
    extraSnippets: [configurationSnippet('校验参数 · JSON', { min: 3, externalMin: 6 })],
    metadata: {
      supportedFieldTypes: ['STRING', 'TEXT'],
      configSchema: [
        { key: 'min', label: '最少字符数', type: 'number', defaultValue: 3, min: 1, description: '普通项目名称去掉首尾空格后的最小长度' },
        { key: 'externalMin', label: '外部项目最少字符数', type: 'number', defaultValue: 6, min: 1, description: '项目类型为 EXTERNAL 时采用的最小长度' }
      ]
    },
    code: `import { defineCustomValidator } from '@flow/workflow-core/extensions/contracts/validation'

export default defineCustomValidator((value, { params, field, formData }) => {
  if (value == null || value === '') return true
  const projectType = formData?.project_type
  const min = projectType === 'EXTERNAL' ? (params?.externalMin ?? 6) : (params?.min ?? 3)
  const length = String(value).trim().length
  console.info('字段校验', { fieldCode: field?.fieldCode, projectType, min, length })
  return length >= min || '至少输入 ' + min + ' 个字符'
})`,
    additionalSteps: [
      '在同一表单配置项目名称和项目类型字段。示例使用字段编码 project_type 和外部项目选项值 EXTERNAL，请按实际配置调整代码。'
    ],
    note: 'formData 是本次校验的快照，供校验器读取。子表校验器通过 formData 读取当前行，通过 context.parent?.data 读取上一级表单字段。'
  }),
  fieldEventHandler: registered({
    type: 'FIELD_EVENT_HANDLER',
    name: 'guideTrimText',
    title: '字段脚本处理函数',
    summary: '函数接收字段事件上下文。结果通过 setValue 或 setFieldValue 写入，函数返回值不会自动回填。',
    file: 'trimText.js',
    kind: 'FUNCTION',
    metadata: { supportedFieldTypes: ['STRING', 'TEXT'], capabilities: { eventNames: ['onBlur'] } },
    code: `export default function trimText({ value, field, event, setValue }) {
  console.info('字段脚本函数', { fieldCode: field?.fieldCode, eventName: event.name, valueLength: value?.length })
  if (typeof value === 'string' && value !== value.trim()) {
    setValue(value.trim())
  }
}`
  }),
  fieldEventSnippet: {
    title: '字段事件代码片段',
    summary: '代码直接写在某个组件事件里。value 是当前字段值，setValue 更新当前字段。',
    snippets: [{
      label: '失去焦点事件 · JavaScript',
      code: `console.info('字段脚本片段', { fieldCode: field?.fieldCode, eventName: event.name, valueLength: value?.length })
if (typeof value === 'string' && value !== value.trim()) {
  setValue(value.trim())
}`
    }],
    steps: ['选择文本字段声明的失去焦点事件，切换到「代码片段」，粘贴代码并保存表单草稿。'],
    note: '在管理端表单中验证效果。嵌入页面不支持字段前端脚本。'
  },
  buttonCondition: registered({
    type: 'ACTION_CONDITION',
    name: 'GUIDE:ACTION_CONDITION',
    title: '操作条件与参数编辑器',
    summary: '前端组件维护规则数据，后端通过相同的条件编码进行实际判断。示例条件在登录用户存在，且符合是否需要当前记录的配置时命中。',
    file: 'GuideCondition.vue',
    kind: 'COMPONENT',
    manifestFields: { defaultConfig: { value: 'ROW_REQUIRED' } },
    code: `<template>
  <el-select :model-value="modelValue.value" @update:model-value="update">
    <el-option label="需要当前行" value="ROW_REQUIRED" />
    <el-option label="允许没有当前行" value="ALLOW_NO_ROW" />
  </el-select>
</template>

<script setup>
import { actionRuleConditionProps, actionRuleConditionEmits } from '@flow/workflow-extensions/contracts/action-rule'

const props = defineProps(actionRuleConditionProps)
const emit = defineEmits(actionRuleConditionEmits)

function update(value) {
  console.info('按钮条件参数', { type: props.modelValue.type, value })
  emit('update:modelValue', { ...props.modelValue, value })
}
</script>`,
    extraSnippets: [{
      label: 'GuideActionCondition.java',
      code: `import com.workflow.contracts.entity.permission.model.EntityActionRule;
import com.workflow.contracts.entity.permission.spi.EntityActionRuleConditionProvider;
import com.workflow.port.entity.model.EntityRecordData;
import com.workflow.port.system.model.identity.IdentityUser;
import org.springframework.stereotype.Component;

@Component
public class GuideActionCondition implements EntityActionRuleConditionProvider {
    @Override
    public String getType() {
        return "GUIDE:ACTION_CONDITION";
    }

    @Override
    public boolean evaluate(EntityActionRule.RuleNode node, EntityRecordData row,
                            IdentityUser user, String statusCategory) {
        return user != null && (row != null || "ALLOW_NO_ROW".equals(node.getValue()));
    }
}`
    }],
    additionalSteps: ['在业务 Spring 模块的可扫描包内放置 Java 条件类，补上 package 声明并部署服务端。'],
    note: '工具栏可能没有 row，请为相应按钮选择「允许没有当前行」。'
  }),
  permissionOptions: registered({
    type: 'PERMISSION_PROVIDER',
    name: 'guidePermissionOptions',
    title: '自定义按钮权限候选',
    summary: '权限候选函数接收实体编码和按钮类型上下文，返回可选权限的 code、label 等信息。',
    file: 'permissionOptions.js',
    kind: 'FUNCTION',
    code: `export default function permissionOptions({ entityCode }) {
  if (!entityCode) return []
  const code = 'entity:' + entityCode.toLowerCase() + ':custom:guide-review'
  console.info('权限候选', { entityCode, code })
  return [{
    code,
    label: '业务复核',
    description: '控制实体的复核按钮',
    category: 'GUIDE'
  }]
}`,
    extraSnippets: [{
      label: 'GuidePermissionProvider.java',
      code: `import com.workflow.contracts.entity.permission.model.EntityPermissionOption;
import com.workflow.contracts.entity.permission.spi.EntityPermissionOptionProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Locale;

@Component
public class GuidePermissionProvider implements EntityPermissionOptionProvider {
    @Override
    public List<EntityPermissionOption> getOptions(String entityCode) {
        if (entityCode == null || entityCode.isBlank()) {
            return List.of();
        }
        return List.of(new EntityPermissionOption("guide-review", codeFor(entityCode),
                "业务复核", "控制实体的复核按钮", "GUIDE"));
    }

    @Override
    public boolean supportsPermission(String entityCode, String permissionCode) {
        return entityCode != null && !entityCode.isBlank() && codeFor(entityCode).equals(permissionCode);
    }

    private String codeFor(String entityCode) {
        return "entity:" + entityCode.toLowerCase(Locale.ROOT) + ":custom:guide-review";
    }
}`
    }],
    additionalSteps: ['在业务 Spring 模块的可扫描包内放置 Java 权限 Provider，补上 package 声明并部署服务端。'],
    note: '前端候选负责展示，实际访问按服务端授权判断。'
  }),
  catalogUi: {
    ...detailComponent,
    title: '纳管已注册的 UI 扩展',
    summary: 'UI 扩展目录引用前端构建里的注册名。下面以 FORM 清单和组件为例，LIST 与 FIELD 使用各自的类型和宿主契约。'
  },
  catalogType: {
    ...listAction('guideCatalogAction', '在扩展目录查找注册项', '构建提交清单后，可在扩展管理按类型查询该扩展。以仅构建注册的列表动作函数为例。', ['ROW'],
      `export default function showGuideAction({ row, config }) {
  console.info('目录注册的函数', { buttonKey: config?.key, recordId: row?.id })
  if (row) ElMessage.info(row.name || row.id)
}`),
    note: '扩展管理选择「列表动作函数」类型，按编码查询 guideCatalogAction。需要使用时，到列表按钮选择相同注册名。'
  }
}
