import assert from 'node:assert/strict'
import { existsSync, readFileSync, readdirSync } from 'node:fs'
import path from 'node:path'
import {
  FORM_NODE_ALLOWED_CHILD_TYPES,
  canContainFormNode,
  canPlaceFormNodeAtRoot,
  isFormNodeContainer
} from '@flow/workflow-core/form-node-hierarchy'

const root = process.cwd()
const backendRoot = path.resolve(root, '../../workflow-server')
const collectFiles = (directory, extension) => readdirSync(directory, { withFileTypes: true }).flatMap((entry) => {
  const fullPath = path.join(directory, entry.name)
  return entry.isDirectory()
    ? collectFiles(fullPath, extension)
    : entry.name.endsWith(extension) ? [fullPath] : []
})
const routerSource = readFileSync(path.join(root, 'src/router/index.js'), 'utf8')
const viewFiles = [...routerSource.matchAll(/import\('@\/views\/([^']+\.vue)'\)/g)].map((match) => match[1])

assert.ok(viewFiles.length >= 20, '应发现主要页面路由')
viewFiles.forEach((viewFile) => {
  const fullPath = path.join(root, 'src/views', viewFile)
  assert.equal(existsSync(fullPath), true, `路由组件不存在: ${viewFile}`)
  const source = readFileSync(fullPath, 'utf8')
  assert.match(source, /<template>[\s\S]*<\/template>/, `页面缺少 template: ${viewFile}`)
  assert.match(source, /<script\b[^>]*>/i, `页面缺少 script 开始标签: ${viewFile}`)
  assert.match(source, /<\/script\s*>/i, `页面缺少 script 结束标签: ${viewFile}`)
})

collectFiles(path.join(root, 'src'), '.vue').forEach((vueFile) => {
  const source = readFileSync(vueFile, 'utf8')
  assert.doesNotMatch(
    source,
    /<el-radio(?:-button)?\b[^>]*\s:?label=/,
    `Element Plus 单选控件应使用 value 传值，避免 3.x 废弃兼容问题: ${path.relative(root, vueFile)}`
  )
})

collectFiles(path.join(root, 'src/api'), '.js').forEach((apiFile) => {
  const source = readFileSync(apiFile, 'utf8')
  assert.doesNotMatch(
    source,
    /request\.(?:put|delete|patch)\s*\(/,
    `前端业务接口仅允许 GET 或 POST: ${path.relative(root, apiFile)}`
  )
})

const routedTopLevelViews = new Set([
  ...viewFiles.filter(file => !file.includes('/')),
  'Layout.vue'
])
const unroutedTopLevelViews = readdirSync(path.join(root, 'src/views'))
  .filter(file => file.endsWith('.vue'))
  .filter(file => !routedTopLevelViews.has(file))
assert.deepEqual(
  unroutedTopLevelViews,
  [],
  `src/views 顶层页面必须有正式路由或被移入组件目录，发现无入口页面: ${unroutedTopLevelViews.join(', ')}`
)

;[
  'src/views/Workbench.vue',
  'src/views/EntityFormManage.vue',
  'src/components/ProcessDetail.vue',
  'src/api/workbench.js'
].forEach((retiredFile) => {
  assert.equal(existsSync(path.join(root, retiredFile)), false, `已下线实现不得恢复: ${retiredFile}`)
})

;['/home', '/process', '/entity', '/system/menu', '/system/user', '/system/role', '/config/process-user-groups', '/system/org', '/system/position', '/system/dict', '/system/audit-logs', '/system/config-migration', '/system/open-integration', '/config/list-column-templates', '/system/sla/policies', '/system/sla/monitor'].forEach((routePath) => {
  const routePattern = new RegExp(`path:\\s*'${routePath.replaceAll('/', '\\/')}'[\\s\\S]{0,500}meta:\\s*\\{\\s*title:\\s*'[^']+'`)
  assert.match(routerSource, routePattern, `核心页面缺少标题: ${routePath}`)
})

const documentationRoutes = {
  '/manual/entity': ['EntityManual.vue', '实体配置手册'],
  '/manual/open-integration': ['OpenIntegrationManual.vue', '开放集成手册'],
  '/dev/manual/list-field-extension': ['DevGuide.vue', '列表字段扩展'],
  '/dev/manual/list-field-extension-v2': ['ListFieldExtensionGuide.vue', '列表字段扩展2'],
  '/dev/manual/custom-list': ['CustomListGuide.vue', '自定义列表组件'],
  '/dev/manual/custom-form': ['CustomFormGuide.vue', '自定义表单组件'],
  '/dev/manual/flow-actions': ['FlowActionGuide.vue', '流程动作']
}
for (const [routePath, markers] of Object.entries(documentationRoutes)) {
  const routeBlockPattern = new RegExp(`path:\\s*'${routePath.replaceAll('/', '\\/')}'[\\s\\S]{0,350}`)
  const routeBlock = routerSource.match(routeBlockPattern)?.[0] || ''
  markers.forEach((marker) => {
    assert.ok(routeBlock.includes(marker), `手册或扩展指南入口缺少配置: ${routePath} -> ${marker}`)
  })
}

const listFieldGuideMigration = readFileSync(
  path.join(
    backendRoot,
    'workflow-db-migrator/src/main/resources/db/migration/V047__list_field_extension_guide_menu.sql'
  ),
  'utf8'
)
;[
  'list_field_guide_v2_001',
  '列表字段扩展2',
  '/system/list-field-guide',
  'system/ListFieldExtensionGuide',
  'dev_guide_dir',
  'system:dev:list'
].forEach((marker) => {
  assert.ok(
    listFieldGuideMigration.includes(marker),
    `列表字段扩展2菜单迁移缺少配置: ${marker}`
  )
})

assert.match(
  routerSource,
  /path:\s*'\/system\/interface-services'[\s\S]{0,100}redirect:\s*'\/dev\/extensions\?type=INTERFACE'/,
  '旧接口服务地址必须无权限依赖地重定向到扩展接口目录'
)
assert.match(
  routerSource,
  /path:\s*'\/manual\/interface-service'[\s\S]{0,100}redirect:\s*'\/dev\/extensions\?type=INTERFACE'/,
  '旧接口服务手册地址必须重定向到扩展接口目录'
)

assert.match(routerSource, /path:\s*'\/manual\/embed-integration',\s*redirect:\s*'\/manual\/open-integration'/)

const openIntegrationManualMigration = readFileSync(
  path.join(
    backendRoot,
    'workflow-db-migrator/src/main/resources/db/migration/V155__merge_open_integration_manual.sql'
  ),
  'utf8'
)
;[
  "SET menu_name = '开放集成'",
  'user_manual_open_integration_001',
  "DELETE FROM sys_menu WHERE id = 'user_manual_embed_integration_001'"
].forEach((marker) => {
  assert.ok(
    openIntegrationManualMigration.includes(marker),
    `开放集成用户手册菜单迁移缺少配置: ${marker}`
  )
})

const listColumnTemplateMigration = readFileSync(
  path.join(
    backendRoot,
    'workflow-db-migrator/src/main/resources/db/migration/V030__list_column_template_management_menu.sql'
  ),
  'utf8'
)
const listColumnTemplateParentMigration = readFileSync(
  path.join(
    backendRoot,
    'workflow-db-migrator/src/main/resources/db/migration/V032__move_list_column_template_under_system_management.sql'
  ),
  'utf8'
)
const listColumnTemplateSemanticsMigration = readFileSync(
  path.join(
    backendRoot,
    'workflow-db-migrator/src/main/resources/db/migration/V033__clarify_list_column_template_initialization.sql'
  ),
  'utf8'
)
const navigationMenuMigration = readFileSync(
  path.join(
    backendRoot,
    'workflow-db-migrator/src/main/resources/db/migration/V075__reorganize_navigation_menus.sql'
  ),
  'utf8'
)
const navigationMenuRouteMigration = readFileSync(
  path.join(
    backendRoot,
    'workflow-db-migrator/src/main/resources/db/migration/V076__align_navigation_menu_routes.sql'
  ),
  'utf8'
)
;[
  'list_column_template_menu_001',
  '/system/list-column-templates',
  'system/ListColumnTemplateManagement',
  'system:list-column-template:view',
  'system:list-column-template:manage'
].forEach((marker) => {
  assert.ok(
    listColumnTemplateMigration.includes(marker),
    `列表列模板菜单迁移缺少配置: ${marker}`
  )
})
;[
  "parent_id = '400'",
  "id = 'list_column_template_menu_001'"
].forEach((marker) => {
  assert.ok(
    listColumnTemplateParentMigration.includes(marker),
    `列表列模板历史迁移缺少系统管理归属: ${marker}`
  )
})
;[
  '一次性初始化',
  "id = 'list_column_template_menu_001'"
].forEach((marker) => {
  assert.ok(
    listColumnTemplateSemanticsMigration.includes(marker),
    `列表列模板菜单说明必须采用初始化语义: ${marker}`
  )
})
;[
  "'300','0','配置管理'",
  "'403','300','流程用户组'",
  "`id` = 'list_column_template_menu_001'",
  "`menu_name` = '开发手册'",
  "`parent_id` = 'flow_setting_menu_001'",
  "`id` = 'extension_management_menu_001'",
  "`id` = 'work_calendar_menu_001'",
  "'sla_management_dir_001','400','SLA管理'",
  "'task_sla_policy_menu_001', 'task_sla_monitor_menu_001'"
].forEach((marker) => {
  assert.ok(
    navigationMenuMigration.includes(marker),
    `V075 菜单重组迁移缺少配置: ${marker}`
  )
})
;[
  "`path` = '/config'",
  "`path` = '/config/process-user-groups'",
  "`path` = '/config/list-column-templates'",
  "`path` = '/dev/manual'",
  "'/dev/manual/flow-actions'",
  "`path` = '/dev/extensions'",
  "`path` = '/system/sla'",
  "'/system/sla/policies'",
  "'/system/sla/monitor'",
  "'migration-v076'"
].forEach((marker) => {
  assert.ok(
    navigationMenuRouteMigration.includes(marker),
    `V076 菜单路由迁移缺少配置: ${marker}`
  )
})
;[
  "{ path: '/system/group', redirect: '/config/process-user-groups' }",
  "{ path: '/system/list-column-templates', redirect: '/config/list-column-templates' }",
  "{ path: '/system/extensions', redirect: '/dev/extensions' }",
  "{ path: '/system/flow-action-guide', redirect: '/dev/manual/flow-actions' }",
  "{ path: '/process/sla-policies', redirect: '/system/sla/policies' }",
  "{ path: '/process/sla-monitor', redirect: '/system/sla/monitor' }"
].forEach((marker) => {
  assert.ok(routerSource.includes(marker), `旧菜单地址必须重定向到模块化路由: ${marker}`)
})

assert.ok(
  routerSource.includes("meta: { title: '流程用户组' }"),
  '流程用户组路由标题必须与菜单名称一致'
)
const groupManagementSource = readFileSync(
  path.join(root, 'src/views/system/Group.vue'),
  'utf8'
)
assert.ok(
  groupManagementSource.includes('<h2>流程用户组</h2>'),
  '流程用户组页面标题必须与菜单名称一致'
)

const listColumnTemplatePage = readFileSync(
  path.join(root, 'src/views/system/ListColumnTemplateManagement.vue'),
  'utf8'
)
const listColumnTemplateEditor = readFileSync(
  path.join(root, 'src/components/ui-config/ListColumnTemplateEditorDialog.vue'),
  'utf8'
)
const objectMappingEditor = readFileSync(
  path.join(root, 'src/components/ui-config/ObjectMappingEditor.vue'),
  'utf8'
)
;[
  'uiComponentTemplateApi.snapshot(template.id)',
  '把常用列配置保存为初始化模板',
  '新建模板',
  '配置摘要'
].forEach((marker) => {
  assert.ok(
    listColumnTemplatePage.includes(marker),
    `列表列模板管理页缺少当前快照或可视化管理能力: ${marker}`
  )
})
assert.equal(
  listColumnTemplatePage.includes('uiComponentTemplateApi.versions(template.id)'),
  false,
  '列表列模板管理页不得读取版本历史'
)
assert.equal(
  `${listColumnTemplatePage}\n${listColumnTemplateEditor}`.includes('applicableFieldKind'),
  false,
  '实体字段和虚拟列使用同一套列表列模板，不得保留适用列分类'
)
;[
  '模板只用于初始化',
  'ConfigSchemaEditor',
  'ObjectMappingEditor',
  '必须使用英文双引号和英文逗号',
  '不得写注释',
  '示例：',
  '效果预览'
].forEach((marker) => {
  assert.ok(
    listColumnTemplateEditor.includes(marker),
    `列表列模板编辑器缺少表单化配置或 JSON 说明: ${marker}`
  )
})
;[
  '原始值',
  '显示值',
  '添加映射',
  '原始值不能重复'
].forEach((marker) => {
  assert.ok(
    objectMappingEditor.includes(marker),
    `对象映射必须通过可视化表格维护: ${marker}`
  )
})

const dynamicRoutePaths = [...routerSource.matchAll(/path:\s*'([^']*:[^']+)'/g)]
  .map((match) => match[1])
  .filter((routePath) => !routePath.includes('pathMatch'))
assert.deepEqual(
  dynamicRoutePaths.sort(),
  [
    '/entity-form/design/:id',
    '/entity-form/list-by-entity/:entityId',
    '/entity-list-config/:entityId',
    '/entity-list-config/design/:id',
    '/entity/data/:code',
    '/entity/design/:id',
    '/entity-list/:entityCode/:listKey',
    '/process/design/:id?',
    '/process/progress/:instanceId'
  ].sort()
)

assert.doesNotMatch(routerSource, /FormDesign\.vue|\/process\/form\/:nodeId/, '不得保留会假装保存成功的旧流程表单设计入口')
assert.match(
  routerSource,
  /path:\s*'\/:pathMatch\(\.\*\)\*'[\s\S]{0,250}NotFound\.vue/,
  '未知地址应展示明确的 404 页面'
)

const dynamicRuntimeFiles = [
  'src/components/EntityListLauncher.vue',
  'src/views/entity/EntityDataList.vue',
  'src/views/entity/components/EntityDataSearchForm.vue',
  'src/views/entity/components/EntityDataTable.vue',
  'src/views/entity/components/EntityDataFormDialog.vue',
  'src/components/FormFieldRenderer.vue',
  'src/components/ListCellRenderer.vue',
  'src/components/ConfigSchemaEditor.vue',
  '../packages/workflow-core/src/shared/config-runtime/index.js',
  '../packages/workflow-core/src/shared/form-runtime/index.js',
  'src/shared/list-runtime/index.js'
]

dynamicRuntimeFiles.forEach((file) => {
  assert.equal(existsSync(path.join(root, file)), true, `动态配置运行时文件不存在: ${file}`)
})

const switchFieldSource = readFileSync(
  path.join(root, '../packages/workflow-extensions/src/extensions/platform/fields/switch/pc/SwitchField.vue'),
  'utf8'
)
assert.ok(
  switchFieldSource.includes('type: [String, Number, Boolean]')
    && switchFieldSource.includes(':model-value="switchValue"')
    && switchFieldSource.includes('@update:model-value="handleChange"'),
  '布尔字段必须避免 Vue 将空字符串自动转换为 true，并保持单一更新通道'
)

const settingsSectionSource = readFileSync(path.join(root, 'src/components/SettingsSection.vue'), 'utf8')
;['defaultExpanded', 'collapsible', 'primary', 'settings-section__summary', 'aria-expanded'].forEach((marker) => {
  assert.ok(settingsSectionSource.includes(marker), `共享设置分组缺少折叠或首屏语义: ${marker}`)
})

const entityDataList = readFileSync(path.join(root, 'src/views/entity/EntityDataList.vue'), 'utf8')
const legacyEntityDataRedirect = readFileSync(
  path.join(root, 'src/views/entity/LegacyEntityDataRedirect.vue'),
  'utf8'
)
const entityDataFormDialog = readFileSync(
  path.join(root, 'src/views/entity/components/EntityDataFormDialog.vue'),
  'utf8'
)
const entityApprovalDialog = readFileSync(
  path.join(root, 'src/views/entity/components/approval/EntityApprovalDialog.vue'),
  'utf8'
)
const runtimeFormTabs = readFileSync(
  path.join(root, '../packages/workflow-core/src/shared/form-runtime/runtimeFormTabs.js'),
  'utf8'
)
const entityDataTableSource = readFileSync(
  path.join(root, 'src/views/entity/components/EntityDataTable.vue'),
  'utf8'
)
const entityListLauncherSource = readFileSync(
  path.join(root, 'src/components/EntityListLauncher.vue'),
  'utf8'
)
assert.match(entityDataList, /customListComponent[\s\S]*hasCustomListComponent/, '动态实体列表应支持自定义列表组件')
assert.match(entityDataList, /queryFields[\s\S]*listFields[\s\S]*toolbarButtons[\s\S]*rowActionButtons/s, '动态实体列表应派生查询、表格和按钮配置')
assert.match(entityDataList, /selectionScene[\s\S]*toolbarButtons[\s\S]*return \[\]/s, '选择型列表应隐藏业务工具栏动作')
assert.ok(
  entityDataList.includes(':showVersionAction="showVersionAction"')
    && entityDataList.includes('canShowEntityVersionAction({')
    && entityDataList.includes('runtimeEnabled: versionCapabilities.value.runtimeEnabled')
    && entityDataList.includes('historyReadable: versionCapabilities.value.historyReadable')
    && entityDataList.includes("userStore.permissions.includes('entity:version:record:view')")
    && entityDataList.includes('hasVersionViewPermission(entityCode.value)')
    && entityDataList.includes('if (!showVersionAction.value) return'),
  '只有启用运行版本策略且具备版本与实体查看权限的普通列表才显示版本入口；Embed 与主站规则一致'
)
assert.ok(
  entityDataList.includes('props.embedded && !props.showToolbar')
    && entityDataList.includes('props.embedded && !props.showRowActions')
    && entityDataList.includes('props.createInitialData')
    && entityDataList.includes('props.fixedFilters')
    && entityDataList.includes(':show-pagination="!embedded || showPagination"'),
  '嵌入式子列表应复用已发布按钮，并支持父参数查询和新增初始值'
)
const entityListConfigDesign = readFileSync(
  path.join(root, 'src/views/EntityListConfigDesign.vue'),
  'utf8'
)
assert.ok(
  entityListConfigDesign.includes("String(field.fieldType || '').toUpperCase() !== 'SUB_LIST'"),
  '子列表是表单嵌入节点，不得作为父实体普通列表字段配置'
)
assert.ok(
  entityListConfigDesign.includes('availableQueryTypeOptions')
    && entityListConfigDesign.includes('listQueryOperatorOptions(isSystemEntity.value,')
    && readFileSync(path.join(root, 'src/views/list-designer/listColumnModel.js'), 'utf8').includes("'IS_NULL'"),
  '平台系统表列表设计器应限制为可信只读查询方式'
)
assert.match(
  entityDataList,
  /const handleCreate = async[\s\S]*openCreate\(\{[\s\S]*loadForm: \(\) => loadOpeningForm\(button, 'TOOLBAR'\)[\s\S]*initialData:[\s\S]*parameters:[\s\S]*context:/,
  '新增立即打开原生面板，配置在面板生命周期内解析，关联初值与参数仍传给初始化'
)
assert.match(
  entityDataList,
  /const handleEdit = async[\s\S]*openEdit\(row, \{[\s\S]*loadForm: \(\) => loadOpeningForm\(button, 'ROW'\)[\s\S]*context:/,
  '编辑立即打开原生面板，详情和打开事件必须等待同一入口表单及签名上下文'
)
assert.match(
  entityDataList,
  /async function loadOpeningForm[\s\S]*props\.defaultForm[\s\S]*allowDefaultFormResolve[\s\S]*getFormForNewData/,
  '普通新打开仍解析当前发布表单，固定版本会话不再查询 ACTIVE'
)
assert.ok(
  entityDataList.includes("getFormForNewData(entityCode.value, { silentError: true })")
    && entityDataList.includes("showRequestError(e, e?.message || '加载最新发布表单失败，请稍后重试')"),
  '最新发布表单加载失败时不得继续打开旧缓存表单'
)
assert.ok(
  entityDataFormDialog.includes("dialogTitle.value = '新增数据'")
    && !entityDataFormDialog.includes('新增数据 - ${runtimeForm.value.formName}'),
  '新增实体数据弹窗标题固定为“新增数据”，不追加表单名称和标识'
)
assert.ok(
  entityDataFormDialog.includes(':showStartProcess="canStartProcess"')
    && entityDataFormDialog.includes('const canStartProcess = computed(() => !hasProcessInfo.value)')
    && entityDataFormDialog.includes('formData.startProcess = false'),
  '未发起流程的数据在编辑时仍应提供“发起审批”，并重置上一次的勾选状态'
)
assert.ok(
  entityDataFormDialog.includes('canStartProcess.value && runtimeNodeTabs.value.length === 0')
    && entityDataFormDialog.includes(':showStartProcess="canStartProcess && !showBasicTab && idx === 0"'),
  '纯递归 Tab 表单新增时不应生成空白“基本信息”，发起流程开关应由首个自定义 Tab 承载'
)
assert.doesNotMatch(
  entityDataFormDialog,
  /:showStartProcess="!isEdit"/,
  '编辑态不得无条件隐藏“发起审批”'
)
;[
  'resolveRuntimeFormTabLayout',
  'runtimeNodeTabs',
  'liftedRootNodeIds',
  'label="流程图"',
  'label="审批历史"'
].forEach((marker) => {
  assert.ok(
    entityDataFormDialog.includes(marker),
    `实体查看编辑弹窗缺少同级表单与流程页签能力: ${marker}`
  )
})
;[
  'approvalNodeTabs',
  'approvalLiftedRootNodeIds',
  'label="流程图"',
  'label="审批历史"',
  'isApprovalFormTab'
].forEach((marker) => {
  assert.ok(
    entityApprovalDialog.includes(marker),
    `审批弹窗缺少统一表单、流程页签或审批操作能力: ${marker}`
  )
})
;['parentId', 'TAB_SET', 'TAB', 'liftedRootNodeIds'].forEach((marker) => {
  assert.ok(
    runtimeFormTabs.includes(marker),
    `运行时根级 Tab 提升逻辑缺少关键语义: ${marker}`
  )
})
assert.match(
  entityDataTableSource,
  /<el-button[\s\S]{0,180}:type="btn\.buttonType \|\| 'primary'"[\s\S]{0,80}\blink(?:\s|>)/,
  '列表操作列按钮应保持无底色的链接样式'
)
assert.match(
  legacyEntityDataRedirect,
  /getByCode[\s\S]*getByEntityId[\s\S]*EntityListRuntime/,
  '旧版实体数据地址应定位默认列表并跳转到统一运行时'
)
assert.doesNotMatch(routerSource, /EntityDataManage\.vue/, '路由不得继续加载旧版实体数据运行时')
const listButtonConfig = readFileSync(path.join(root, 'src/components/ListButtonConfigPanel.vue'), 'utf8')
;['open-list', 'targetEntityCode', 'targetListKey', 'relationKey'].forEach((marker) => {
  assert.ok(listButtonConfig.includes(marker), `列表按钮缺少打开列表配置: ${marker}`)
})

;[
  'targetListConfigHash',
  'targetDefaultFormResolved',
  'targetDefaultFormConfigHash'
].forEach((marker) => {
  assert.ok(
    entityDataTableSource.includes(marker),
    `列表 open-list 必须透传稳定入口和配置摘要：${marker}`
  )
})
assert.ok(!entityListLauncherSource.includes(':release-id='))
assert.ok(!entityListLauncherSource.includes(':release-version='))
assert.ok(entityListLauncherSource.includes(
  ':config-hash="configHash"'
))
const entitySelector = readFileSync(path.join(root, 'src/components/EntitySelector.vue'), 'utf8')
;['FORM_PICKER', 'runtimeEntityCode', 'listKey'].forEach((marker) => {
  assert.ok(entitySelector.includes(marker), `实体选择器缺少统一列表能力: ${marker}`)
})
;['viewConfig', 'customListRuntime', 'defaultValue'].forEach((marker) => {
  assert.ok(entityDataList.includes(marker), `动态实体列表缺少配置能力: ${marker}`)
})

const listDesigner = readFileSync(path.join(root, 'src/views/EntityListConfigDesign.vue'), 'utf8')
  + readFileSync(path.join(root, 'src/views/list-designer/listColumnModel.js'), 'utf8')
assert.match(listDesigner,
  /<UiConfigPublishDialog[\s\S]*?config-type="LIST"[\s\S]*?\/>/,
  '列表发布必须显式传入 LIST，不能套用表单当前配置的发布入口')
const listDesignerShared = readFileSync(path.join(root, 'src/shared/list-config-design.js'), 'utf8')
const uiConfigDraftShared = readFileSync(
  path.join(root, 'src/shared/ui-config-draft.js'),
  'utf8'
)
const uiConfigApiSource = readFileSync(
  new URL(import.meta.resolve('@flow/workflow-api/uiConfig')),
  'utf8'
)
const listDesignerImplementation = `${listDesigner}\n${listDesignerShared}`
const entityDataSearchForm = readFileSync(
  path.join(root, 'src/views/entity/components/EntityDataSearchForm.vue'),
  'utf8'
)
;['addVirtualField', 'getExtensionOptions', 'ConfigSchemaEditor', 'renderConfig', 'queryConfig', 'columnConfig', 'filterOptionsByEntity', 'selectableCellComponentOptions', 'supportedEntityCodes'].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表设计器缺少动态配置能力: ${marker}`)
})
;['dataScopeMode', 'selectionMode', 'fixedFilterConfig'].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表设计器缺少统一运行时配置: ${marker}`)
})
;['saveListAction', 'removeListAction', 'saveAll'].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表设计器缺少单项增量保存能力: ${marker}`)
})
assert.equal(listDesigner.includes('@click="handleSave"'), false, '列表设计器不应继续暴露整包保存入口')
assert.ok(
  listDesigner.includes('@click="saveAll"') && listDesigner.includes('保存全部'),
  '列表设计器应提供页面级保存全部，同时保留增量保存接口'
)
;[listDesigner].forEach((designer) => {
  assert.match(
    designer,
    /:type="draftStatus\.type"[\s\S]*?\{\{\s*draftStatus\.label\s*\}\}[\s\S]*?<\/el-tag>[\s\S]*?v-if="canDiscardDraft"[\s\S]*?\blink(?:\s|>)[\s\S]*?>\s*撤销\s*<\/el-button>/,
    '撤销入口必须紧邻未发布状态，并使用 link 按钮'
  )
  ;[
    'diffLoadSucceeded',
    'diffInfo.value.canDiscardDraft === true',
    'resolveUiConfigDraftStatus',
    'discardDraftLoading',
    'handleDiscardDraft',
    '自当前发布版本以来所有已保存但未发布的修改',
    '当前页面尚未保存的编辑',
    '不可恢复'
  ].forEach((marker) => {
    assert.ok(designer.includes(marker), `设计器撤销草稿缺少保护: ${marker}`)
  })
})
assert.ok(
  listDesigner.includes("uiConfigDraftApi.discard('LIST'")
    && listDesigner.includes('await loadData({ strict: true })')
    && listDesigner.includes('已即时生效的数据范围绑定不会被撤销'),
  '列表撤销必须完整重载，并明确排除即时生效的数据范围绑定'
)
;[
  'expectedRevision',
  'expectedDraftHash',
  'expectedActiveReleaseId',
  'serverCanDiscardDraft === true',
  'diffLoadSucceeded === true',
  'diff?.changed === true',
  "String(diff?.draftHash || '').trim()",
  "String(diff?.activeHash || '').trim()",
  'UI_CONFIG_DISCARD_BASELINE_DRIFT'
].forEach((marker) => {
  assert.ok(
    uiConfigDraftShared.includes(marker),
    `撤销草稿前置条件缺少: ${marker}`
  )
})
;[
  'diffLoadSucceeded !== true',
  'discardableChanged === true',
  'dependencyChanged === true',
  'diff?.changed === false',
  '发布状态未知',
  '草稿有未发布修改',
  '存在外部依赖差异',
  '已与发布版本一致'
].forEach((marker) => {
  assert.ok(uiConfigDraftShared.includes(marker), `发布状态区分缺少: ${marker}`)
})
;[
  'uiConfigDraftApi',
  '/entity-forms/${id}/discard-draft',
  '/entity-list-config/${id}/discard-draft'
].forEach((marker) => {
  assert.ok(uiConfigApiSource.includes(marker), `集中撤销 API 缺少: ${marker}`)
})
assert.equal(listDesigner.includes('preview-panel'), false, '列表设计器不应保留右侧预览面板')
;[
  '@click="openPreview"',
  'v-model="previewDialogVisible"',
  'title="列表预览"',
  'entityListRuntimeApi.query(',
  '<EntityDataSearchForm',
  'v-model:form="previewQueryForm"',
  ':fields="previewQueryFields"',
  ':view-config="viewConfig"'
].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表设计器缺少独立弹窗预览能力: ${marker}`)
})
;[
  'label="收起时显示条件数"',
  'label="启用查询区折叠"',
  'label="查询区标签宽度"'
].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表查询体验配置缺少清晰名称: ${marker}`)
})
assert.equal(
  listDesigner.includes('label="默认显示条件"')
    || listDesigner.includes('label="允许展开收起"')
    || listDesigner.includes('label="标签宽度"'),
  false,
  '列表查询体验配置不应继续使用含义不清的旧名称'
)
;[
  '<el-tooltip',
  'const unsavedItems = computed',
  'const dirtyMetadataItems = computed',
  '列表设置：查询区标签宽度',
  '字段配置：${field.fieldName',
  "position === 'TOOLBAR' ? '工具栏按钮' : '操作列按钮'"
].forEach((marker) => {
  assert.ok(listDesignerImplementation.includes(marker), `列表设计器未保存状态缺少悬停明细: ${marker}`)
})
assert.ok(
  entityDataList.includes('<EntityDataSearchForm')
    && listDesigner.includes('<EntityDataSearchForm'),
  '列表预览与实际列表应复用同一个查询折叠组件'
)
;[
  'searchConfig.value.defaultVisibleCount',
  'searchConfig.value.collapsible === false',
  'props.fields.slice(0, visibleCount.value)',
  'searchExpanded.value',
  'class="query-field-control"',
  'width: 200px',
  'min-width: 200px'
].forEach((marker) => {
  assert.ok(
    entityDataSearchForm.includes(marker),
    `列表查询折叠组件缺少运行时分支: ${marker}`
  )
})
assert.equal(
  listDesigner.includes('拖拽排序，勾选控制显示和查询'),
  false,
  '列表设计器不应保留与字段配置页签重复的外层卡片标题'
)
assert.ok(
  listDesigner.indexOf('<el-tab-pane label="字段配置" name="fields">')
    < listDesigner.indexOf('<el-tab-pane label="列表设置" name="view">')
    && listDesigner.includes("const activeConfigTab = ref('fields')"),
  '列表设计器应优先展示字段配置页签，并将列表设置放在其后'
)
assert.match(
  listDesigner,
  /\.config-panel\s*\{[\s\S]*?width:\s*100%;/,
  '列表设计器字段配置区域应占满可用宽度'
)
;[
  /\.entity-list-config-design\s*\{[\s\S]*?max-width:\s*100%;[\s\S]*?min-width:\s*0;/,
  /\.design-container\s*\{[\s\S]*?max-width:\s*100%;[\s\S]*?min-width:\s*0;/,
  /\.config-tabs[\s\S]*?\.el-tabs__content[\s\S]*?max-width:\s*100%;[\s\S]*?min-width:\s*0;/,
  /@media\s*\(max-width:\s*1280px\)[\s\S]*?\.page-header/
].forEach((pattern) => {
  assert.match(listDesigner, pattern, '列表设计器应限制在浏览器可用宽度内')
})
;[
  'ref="configPanelRef"',
  'ref="fieldTableRef"',
  'new ResizeObserver',
  'fieldTableRef.value?.doLayout?.()',
  'watch(activeConfigTab',
  'configResizeObserver?.disconnect()'
].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表设计器首次渲染缺少表格宽度重算能力: ${marker}`)
})
const layoutSource = readFileSync(path.join(root, 'src/views/Layout.vue'), 'utf8')
assert.match(
  layoutSource,
  /\.main-content\s*\{[\s\S]*?min-width:\s*0;/,
  '主内容 flex 容器应允许页面按浏览器可用宽度收缩'
)
assert.match(
  layoutSource,
  /\.content-container\s*\{[\s\S]*?width:\s*0;[\s\S]*?min-width:\s*0;[\s\S]*?overflow:\s*hidden;/,
  '主内容外层 flex 容器应只占剩余宽度，避免宽表格撑出浏览器视口'
)
assert.match(
  layoutSource,
  /\.layout-container\s*\{[\s\S]*?max-width:\s*100vw;[\s\S]*?overflow:\s*hidden;/,
  '应用布局应限制在浏览器视口内'
)
assert.match(
  listDesigner,
  /\.view-config-form\s*\{[\s\S]*?width:\s*100%;/,
  '列表设置表单应占满配置区域'
)
assert.doesNotMatch(
  listDesigner,
  /\.view-config-form\s*\{[\s\S]*?max-width:\s*760px;/,
  '列表设置不应继续限制为左侧窄栏'
)
;[
  'grid-template-columns: repeat(2, minmax(0, 1fr))',
  'view-config-item--full'
].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表设置缺少宽屏平铺能力: ${marker}`)
})
;["'save'", "'remove'", "@click=\"$emit('save', row)\"", "@click=\"$emit('remove', row)\""].forEach((marker) => {
  assert.ok(listButtonConfig.includes(marker), `列表按钮缺少单项操作能力: ${marker}`)
})
;[
  "import Sortable from 'sortablejs'",
  'button-drag-handle',
  "emit('reorder'",
  "@reorder=\"reorderListAction($event, 'TOOLBAR')\"",
  "@reorder=\"reorderListAction($event, 'ROW')\"",
  'entityListConfigApi.reorderAction'
].forEach((marker) => {
  assert.ok(
    `${listButtonConfig}\n${listDesigner}`.includes(marker),
    `列表按钮缺少拖拽排序能力: ${marker}`
  )
})
assert.equal(
  listButtonConfig.includes('<el-input-number'),
  false,
  '列表按钮排序不应继续使用数字输入框'
)
assert.ok(
  entityDataList.includes('buttonOrder(button')
    && entityDataList.includes('buttonOrder(a) - buttonOrder(b)'),
  '列表运行时应优先按拖拽顺序键展示按钮'
)
const listButtonTableSource = listButtonConfig.match(/<el-table\b[\s\S]*?<\/el-table>/)?.[0] || ''
assert.ok(
  listButtonTableSource.includes('openAdvancedSettings(row)') && /更多(?:设置)?/.test(listButtonTableSource),
  '列表按钮首屏应提供当前按钮的“更多设置”入口'
)
assert.ok(listButtonConfig.includes('title="按钮更多设置"'), '列表按钮低频属性应集中到“按钮更多设置”弹窗')
const lowFrequencyButtonFieldPatterns = [
  /label="(?:按钮)?图标"/,
  /label="(?:按钮)?样式"/,
  /label="展示方式"/
]
lowFrequencyButtonFieldPatterns.forEach((pattern) => {
  assert.equal(pattern.test(listButtonTableSource), false, `列表按钮低频字段不应继续占用主表格: ${pattern}`)
})
const listButtonDetailsSource = listButtonConfig.slice(listButtonConfig.indexOf('</el-table>') + '</el-table>'.length)
lowFrequencyButtonFieldPatterns.forEach((pattern) => {
  assert.match(listButtonDetailsSource, pattern, `列表按钮“更多设置”应保留低频字段: ${pattern}`)
})

const entitySettingsDesigner = readFileSync(path.join(root, 'src/views/EntityDesign.vue'), 'utf8')
const entityValidationRulesComposable = readFileSync(
  path.join(root, 'src/composables/useEntityValidationRules.js'),
  'utf8'
)
const entityFieldDraftSaveComposable = readFileSync(
  path.join(root, 'src/composables/useEntityFieldDraftSave.js'),
  'utf8'
)
const entitySettingsImplementation = [
  entitySettingsDesigner,
  entityValidationRulesComposable,
  entityFieldDraftSaveComposable
].join('\n')
;['title="常用属性"', 'title="数据与约束"', 'title="类型专属配置"'].forEach((marker) => {
  assert.ok(entitySettingsDesigner.includes(marker), `实体字段设置缺少频率分组: ${marker}`)
})
;[
  '保存当前属性',
  'handleSaveSelectedField',
  'isSelectedFieldDirty',
  'entityApi.createField',
  'entityApi.updateField',
  '其他未保存修改仍保留'
].forEach((marker) => {
  assert.ok(
    entitySettingsImplementation.includes(marker),
    `实体属性配置缺少单字段保存能力: ${marker}`
  )
})
;[
  ':class="{ \'readonly-panel\': isSystemEntity }"',
  'v-if="selectedField && !isSystemEntity"',
  '系统属性 · 编码与类型锁定',
  'if (!field || isSystemEntity.value) return false',
  'if (!field || isSystemEntity.value) return'
].forEach((marker) => {
  assert.ok(
    entitySettingsImplementation.includes(marker),
    `系统属性应只锁定编码和类型，其他配置允许单字段保存: ${marker}`
  )
})
assert.equal(
  entityFieldDraftSaveComposable.includes(
    'isSystemEntity.value || field.isSystem'
  ),
  false,
  '系统属性不能被单字段保存逻辑整体禁用'
)
const entityCodeRuleDialog = readFileSync(
  path.join(root, 'src/views/entity/components/EntityCodeRuleDialog.vue'),
  'utf8'
)
;[
  'loadCodeRule(props.entity.entityCode)',
  'const buildCodeRuleSavePayload = () => ({',
  'await codeRuleApi.save(payload, { silentError: true })',
  'await loadCodeRule(payload.entityCode)'
].forEach((marker) => {
  assert.ok(
    entityCodeRuleDialog.includes(marker),
    `实体编码规则缺少防止新实体保存主键冲突的处理: ${marker}`
  )
})
assert.equal(
  entityCodeRuleDialog.includes('codeRuleApi.save(codeRule.value)'),
  false,
  '实体编码规则保存不得把客户端规则主键和序列状态原样回传'
)
;[
  [entitySettingsDesigner, 'designMode', ['label="数据库列名"', '<EntityValidationRuleEditor']],
  [listDesigner, 'configMode', ['title="扩展渲染"', 'title="取值方式"']]
].forEach(([source, modeVariable, visibleMarkers]) => {
  assert.equal(source.includes(modeVariable), false, `设计器不得再按模式隐藏配置: ${modeVariable}`)
  visibleMarkers.forEach((marker) => {
    assert.ok(source.includes(marker), `设计器缺少直接展示的配置项: ${marker}`)
  })
})
;[
  'EntityValidationRuleEditor',
  'v-model="selectedField.validateRules"',
  ':field-type="selectedField.fieldType"',
  'handleFieldTypeChange',
  'validateEntityValidationRules'
].forEach((marker) => {
  assert.ok(entitySettingsImplementation.includes(marker), `实体验证规则可视化配置缺少实现: ${marker}`)
})
assert.equal(
  entitySettingsDesigner.includes('entity-validation-rule-tooltip'),
  false,
  '实体验证规则不应继续依赖 JSON 帮助浮层'
)
const entityValidationRuleEditor = readFileSync(
  path.join(root, 'src/components/EntityValidationRuleEditor.vue'),
  'utf8'
)
;[
  'label="最小长度"',
  'label="最大长度"',
  'label="最小值"',
  'label="最大值"',
  'label="格式"',
  '中国大陆手机号',
  'HTTP(S) 网址',
  '历史验证规则格式异常',
  "emit('update:modelValue', result.normalized)"
].forEach((marker) => {
  assert.ok(
    entityValidationRuleEditor.includes(marker),
    `实体验证规则编辑器缺少结构化配置: ${marker}`
  )
})
assert.equal(
  entityValidationRuleEditor.includes('type="textarea"'),
  false,
  '实体验证规则不应继续要求手写 JSON'
)
const entityValidationRules = readFileSync(
  path.join(root, 'src/shared/entity-validation-rules.js'),
  'utf8'
)
;[
  '文本、长文本',
  '整数、小数',
  '其他字段类型',
  'minLength',
  'maxLength',
  'min',
  'max',
  'format',
  'EMAIL',
  'PHONE',
  'URL'
].forEach((marker) => {
  assert.ok(entityValidationRules.includes(marker), `实体验证规则说明缺少内容: ${marker}`)
})
const entityFieldGroupPositions = [
  entitySettingsDesigner.indexOf('title="常用属性"'),
  entitySettingsDesigner.indexOf('title="数据与约束"'),
  entitySettingsDesigner.indexOf('title="类型专属配置"')
]
assert.deepEqual(
  entityFieldGroupPositions,
  [...entityFieldGroupPositions].sort((left, right) => left - right),
  '实体字段设置应先显示常用属性，再显示约束和类型专属配置'
)

const formDesigner = readFileSync(path.join(root, 'src/views/EntityFormDesignByEntity.vue'), 'utf8')
assert.match(
  formDesigner,
  /async function loadSubListOptions\([\s\S]*?propagateError = false[\s\S]*?if \(propagateError\) throw error[\s\S]*?async function ensureSubListBinding\(field\)[\s\S]*?loadSubListOptions\(targetEntityId, field, \{[\s\S]*?propagateError: true/,
  '子列表保存校验必须透传加载失败，不能把接口异常误报为列表不存在'
)
assert.match(
  formDesigner,
  /async function loadSubListTargetFields\([\s\S]*?propagateError = false[\s\S]*?加载失败不能被折叠成“目标字段不存在”[\s\S]*?if \(propagateError\) throw error[\s\S]*?const targets = await loadSubListTargetFields\([\s\S]*?propagateError: true/,
  '子列表保存校验必须透传 schema 加载失败，不能误报参数目标字段不存在'
)
const openExtensionManagementSource = formDesigner.match(
  /function openExtensionManagement\(\) \{[\s\S]*?\n\}/
)?.[0] || ''
assert.ok(
  openExtensionManagementSource.includes('router.resolve({')
    && openExtensionManagementSource.includes("query: { type: 'UI_FORM' }")
    && openExtensionManagementSource.includes(
      "window.open(extensionManagementRoute.href, '_blank', 'noopener,noreferrer')"
    ),
  '表单扩展管理必须在新标签页打开，避免覆盖仍有未保存修改的设计器'
)
assert.equal(
  openExtensionManagementSource.includes('router.push('),
  false,
  '表单扩展管理不得在当前设计器标签页内跳转'
)
assert.match(
  formDesigner,
  /<EventBindingDialog[\s\S]*?@changed="loadDiff"[\s\S]*?\/>/,
  '表单事件绑定保存或删除后必须刷新未发布差异与撤销入口'
)
assert.match(
  formDesigner,
  /:type="hasUnsavedLocalChanges\(\) \? 'warning' : draftStatus\.type"[\s\S]*?\{\{\s*hasUnsavedLocalChanges\(\) \? '未保存' : draftStatusLabel\s*\}\}[\s\S]*?<\/el-tag>[\s\S]*?v-if="canDiscardDraft"[\s\S]*?\blink(?:\s|>)[\s\S]*?>\s*撤销\s*<\/el-button>/,
  '表单撤销入口必须紧邻未发布状态，并使用 link 按钮'
)
;[
  'diffLoadSucceeded',
  'diffInfo.value.canDiscardDraft === true',
  'resolveUiConfigDraftStatus',
  'discardDraftLoading',
  'handleDiscardDraft',
  '自上次发布以来所有已保存但未发布的修改',
  '当前页面尚未保存的编辑',
  '不可恢复'
].forEach((marker) => {
  assert.ok(formDesigner.includes(marker), `表单设计器撤销草稿缺少保护: ${marker}`)
})
assert.ok(
  formDesigner.includes('reloadFormDesignerData({ resetInteraction: true })')
    && formDesigner.includes("uiConfigDraftApi.discard('FORM'"),
  '表单撤销成功或冲突后必须完整重载设计器'
)
const runtimeCodeViewer = readFileSync(
  path.join(root, 'src/components/RuntimeCodeViewerDialog.vue'),
  'utf8'
)
const runtimeCodeGenerator = readFileSync(
  path.join(root, 'src/shared/runtime-code-generator.js'),
  'utf8'
)
;[
  [formDesigner, 'buildFormDraftRuntimeSnapshot'],
  [formDesigner, '<el-icon><Document /></el-icon>代码'],
  [listDesigner, 'buildListDraftRuntimeSnapshot'],
  [listDesigner, '<el-icon><Document /></el-icon>代码'],
  [runtimeCodeViewer, '等价 Vue SFC'],
  [runtimeCodeViewer, '@codemirror/lang-vue'],
  [runtimeCodeViewer, 'vue()'],
  [runtimeCodeViewer, '完整运行态 JSON'],
  [runtimeCodeViewer, '逻辑索引'],
  [runtimeCodeGenerator, 'selectRuntimeRelease'],
  [runtimeCodeGenerator, 'eventBindings']
].forEach(([source, marker]) => {
  assert.ok(
    source.includes(marker),
    `表单/列表最终代码审查能力缺少内容: ${marker}`
  )
})
const eventBindingEditor = readFileSync(
  path.join(root, 'src/components/ui-config/EventBindingEditor.vue'),
  'utf8'
)
const formSettingsDrawer = readFileSync(
  path.join(root, 'src/components/form-designer/FormDesignerSettingsDrawer.vue'),
  'utf8'
)
const formNodeDataSettings = readFileSync(
  path.join(root, 'src/components/form-designer/FormNodeDataSettings.vue'),
  'utf8'
)
const formCustomRendererWorkspace = readFileSync(
  path.join(root, 'src/components/form-designer/FormCustomRendererWorkspace.vue'),
  'utf8'
)
const formButtonConfigPanel = readFileSync(
  path.join(root, 'src/components/FormButtonConfigPanel.vue'),
  'utf8'
)
const formDesignerSurface = [
  formDesigner,
  formSettingsDrawer,
  formNodeDataSettings,
  formCustomRendererWorkspace
].join('\n')
assert.equal(formDesigner.includes('designMode'), false, '表单设计器不得再按基础、高级或开发者模式隐藏配置')
assert.equal(
  formNodeDataSettings.includes('formNode.subFormDisplayMode'),
  false,
  '子表单页签位置应由 TAB_SET/TAB 容器控制，不应保留重复的显示模式配置'
)
assert.equal(
  formNodeDataSettings.includes('v-model="selectedField.displayMode"'),
  false,
  '子表单属性面板不应继续编辑历史 displayMode'
)
assert.ok(
  formNodeDataSettings.includes('formNode.subFormLayout'),
  '子表单仍需保留分行或表格布局配置'
)
;[
  '表单设置',
  '基本与布局',
  '按钮与操作',
  '表单事件',
  '自定义组件',
  '已有加载与提交处理',
  '子表数据源',
  '校验规则',
  '运行模式权限'
].forEach((marker) => {
  assert.ok(formDesignerSurface.includes(marker), `表单设计器缺少直接展示的配置项: ${marker}`)
})
assert.ok(
  formCustomRendererWorkspace.includes(
    "$emit('open-form-settings', 'events')"
  ),
  '自定义表单工作区的数据处理入口必须定位到统一的表单事件页'
)
;[
  '先确定按钮在哪些模式和位置出现',
  'label="稳定编码"',
  'label="权限码"',
  'label="执行前校验"',
  'label="二次确认"',
  'ConfigHelpLabel'
].forEach((marker) => {
  assert.ok(
    formButtonConfigPanel.includes(marker),
    `自定义按钮配置缺少引导或字段说明: ${marker}`
  )
})
assert.ok(
  !formSettingsDrawer.includes('<el-tab-pane name="data-source">')
    && formSettingsDrawer.includes(':lifecycle-form="form"')
    && formSettingsDrawer.includes('@lifecycle-saved="onFormLifecycleSaved"'),
  '加载后和提交前处理必须从表单事件编辑器保存'
)
;[
  'EventDefaultProcessingHelp',
  'getEventDefaultProcessing as platformDefaultHelp',
  'platformDefaultHelp(editor.eventCode)',
  'selectedEventDefault.description',
  'availableEventGroups',
  'eventGroupsForScope(props.ownerType, props.targetType)',
  '列表事件请到列表配置',
  'outOfScopeBindings',
  'hiddenOutOfScopeBindings',
  '待清理的历史错配绑定'
].forEach((marker) => {
  assert.ok(
    eventBindingEditor.includes(marker),
    `事件执行链的平台默认处理缺少简要说明: ${marker}`
  )
})
assert.match(formDesigner, /async function saveSelectedNode\(\)[\s\S]*?validateNodeDataSourceMappings\(field\)[\s\S]*?fieldToNodePayload\(field/, '保存当前节点前必须执行严格 JSON 校验')
assert.match(formDesigner, /if \(persistNodes\) \{[\s\S]*?validateNodeDataSourceMappings\(field\)[\s\S]*?replaceFormNodes\(/, '保存草稿节点前必须执行严格 JSON 校验')
;['getFormFieldComponentOptions', 'selectedComponentConfig', 'validationRules', 'extensionConfig', 'modeOptions'].forEach((marker) => {
  assert.ok(formDesigner.includes(marker), `表单设计器缺少动态项目能力: ${marker}`)
})
;[
  ':disabled="modeOption.editable === false"',
  "{ value: 'view', label: '查看', editable: false }",
  '审批可编辑：字段在审批办理时的默认编辑权限，流程节点开启“强制只读”后本配置不生效。',
  '查看模式固定只读，仅控制字段是否显示。'
].forEach((marker) => {
  assert.ok(formDesigner.includes(marker), `表单模式权限缺少只读主从规则: ${marker}`)
})
assert.ok(
  formDesigner.includes('approve: { editable: false }'),
  '新增字段必须显式保存审批模式默认不可编辑，避免后端按缺省可编辑处理'
)
assert.ok(
  formDesigner.includes('getDefaultFormFieldComponentType as getDefaultComponentType'),
  '新增实体字段必须使用共享的兼容默认组件策略'
)
const formFieldRegistrySource = readFileSync(path.join(root, 'src/extensions/core/registries/formFieldRegistry.js'), 'utf8')
assert.ok(
  readFileSync(path.join(root, '../packages/workflow-core/src/extensions/core/fieldPolicy.js'), 'utf8').includes('fieldDefinitions.map'),
  '字段兼容策略必须来自 JSON 清单生成的数据'
)
assert.equal(
  formFieldRegistrySource.includes("key: 'maxlength'"),
  false,
  '最大长度只能在数据校验中配置，不能在组件参数中重复出现'
)
assert.equal(
  formFieldRegistrySource.includes("key: 'showWordLimit'"),
  false,
  '显示字数应由基础属性直接配置，不能继续留在组件参数中'
)
;[
  ':disabled="!canConfigureSelectedWordLimit"',
  'label="显示字数"',
  "updateSelectedNodeConfig('showWordLimit', $event)"
].forEach((marker) => {
  assert.ok(formDesigner.includes(marker), `基础属性缺少字数显示配置: ${marker}`)
})
;[
  'selectedValidationMaxLength',
  'resolveVarcharFieldLength',
  ':model-value="selectedValidationMaxLength"'
].forEach((marker) => {
  assert.ok(
    formDesigner.includes(marker),
    `VARCHAR 字段长度默认值缺少表单属性面板实现: ${marker}`
  )
})
const validationMaxLengthIndex = formDesigner.indexOf(
  "updateValidationConfig('maxLength', $event)"
)
const wordLimitIndex = formDesigner.indexOf('label="显示字数"')
const wordLimitSectionStart = formDesigner.indexOf('title="基础属性"')
const wordLimitSectionEnd = formDesigner.indexOf('</SettingsSection>', wordLimitSectionStart)
const validationSectionStart = formDesigner.indexOf('title="校验规则"')
const regexIndex = formDesigner.indexOf('label="正则"')
const componentTypeIndex = formDesigner.indexOf('label="组件类型"')
const componentConfigButtonIndex = formDesigner.indexOf('@click="openComponentConfig"')
const componentParametersIndex = formDesigner.indexOf('class="component-configuration"')
assert.ok(
  wordLimitSectionStart >= 0
    && wordLimitIndex > wordLimitSectionStart
    && wordLimitIndex < wordLimitSectionEnd
    && validationSectionStart > wordLimitSectionEnd
    && validationMaxLengthIndex > validationSectionStart
    && regexIndex > validationMaxLengthIndex
    && componentTypeIndex > wordLimitSectionStart
    && componentConfigButtonIndex > componentTypeIndex
    && componentConfigButtonIndex < wordLimitSectionEnd
    && componentParametersIndex > wordLimitSectionEnd,
  '基础属性保留组件类型、配置入口及显示字数，组件参数移入弹窗，长度与正则保留在数据校验中'
)
;[
  'getRuntimeRegexPatternError',
  "updateValidationConfig('pattern', $event)",
  '正则表达式本体',
  'placeholder="例如：^[A-Z][A-Z0-9_]*$"',
  'toggleRegexTest',
  'regexTestResult',
  'placeholder="输入测试文本"',
  '@update:model-value="regexTestTouched = true"',
  'CircleCheck',
  'CircleClose'
].forEach((marker) => {
  assert.ok(
    formDesigner.includes(marker),
    `表单正则校验配置缺少内容: ${marker}`
  )
})
const regexTestInputStart = formDesigner.indexOf('v-model="regexTestValue"')
const regexTestInputEnd = formDesigner.indexOf('/>', regexTestInputStart)
assert.ok(regexTestInputStart >= 0 && regexTestInputEnd > regexTestInputStart)
assert.equal(
  formDesigner
    .slice(regexTestInputStart, regexTestInputEnd)
    .includes('updateValidationConfig'),
  false,
  '正则测试文本只能保存在前端本地状态，不能写入校验规则'
)
const textFieldSource = readFileSync(
  path.join(root, '../packages/workflow-extensions/src/extensions/platform/fields/input/pc/TextField.vue'),
  'utf8'
)
assert.ok(
  textFieldSource.includes('resolveTextFieldMaxLength(props.field, parsedComponentProps.value)'),
  '文本运行时必须优先使用数据校验中的最大长度'
)
// 子表单按稳定身份引用当前配置，发布后不要求重发父表单或流程。
;[
  'handleChildFormChange',
  'ensureChildFormReleaseBinding',
  'getFormRuntimeRelease',
  'hasUnsavedLocalChanges',
  'if (hasUnsavedLocalChanges() && !await handleSave()) return'
].forEach((marker) => {
  assert.ok(formDesigner.includes(marker), `表单设计器缺少当前配置读取或草稿保护: ${marker}`)
})
;['getFormReleases', 'handleChildFormReleaseChange', '历史实例继续使用原版本'].forEach((marker) => {
  assert.equal(formDesigner.includes(marker), false, `表单设计器仍包含版本固定逻辑: ${marker}`)
})
;[
  'v-if="!isCustomRendererMode" class="design-body"',
  '<FormCustomRendererWorkspace',
  'if (persistNodes)',
  'shouldPersistFormNodes'
].forEach((marker) => {
  assert.ok(
    formDesigner.includes(marker),
    `自定义表单模式缺少独立工作区或节点保留策略: ${marker}`
  )
})
;[
  'title="基础属性"',
  'title="布局与层级"',
  '已有加载与提交处理',
  '子表数据源',
  'title="校验规则"',
  ":title=\"isFieldNode ? '运行模式权限' : '运行模式显示'\"",
  'title="条件模式权限"',
  'title="子表单配置"',
  'title="参数传递"',
  'title="子列表配置"',
  '<FormNodeReferenceSettings',
  'title="值与计算"',
  'title="事件与回填"'
].forEach((marker) => {
  assert.ok(
    formDesignerSurface.includes(marker),
    `表单属性抽屉缺少配置区块: ${marker}`
  )
})
const basicPropertiesIndex = formDesigner.indexOf('title="基础属性"')
const parentSelectorIndex = formDesigner.indexOf(
  ':label="isTabNode ? \'所属 Tab 集合\' : \'父容器\'"'
)
const layoutHierarchyIndex = formDesigner.indexOf('title="布局与层级"')
assert.ok(
  basicPropertiesIndex >= 0
    && parentSelectorIndex > basicPropertiesIndex
    && parentSelectorIndex > layoutHierarchyIndex,
  '父容器应位于布局与层级卡片内'
)
;[
  '表单设置',
  'showFormSettings',
  'activeFormSettingsTab',
  'activeNodeSettingsTab',
  'availableNodeSettingsTabs',
  '保存全部',
  '保存当前节点',
  'canConfigureSelectedNodeDataSource',
  'canConfigureSelectedNodeValidation',
  'canConfigureSelectedNodeModeAccess',
  'canConfigureSelectedNodeRelations',
  'selectedNodeDataSourceBindingCount',
  'FormNodeStateConditions'
].forEach((marker) => {
  assert.ok(formDesignerSurface.includes(marker), `表单设计器缺少重组后的统一配置入口: ${marker}`)
})
const formDesignerHeader = formDesigner.slice(
  formDesigner.indexOf('<div class="design-header">'),
  formDesigner.indexOf('<el-alert')
)
const nodePropertyDrawer = formDesigner.slice(
  formDesigner.indexOf('<el-drawer'),
  formDesigner.indexOf('</el-drawer>') + '</el-drawer>'.length
)
assert.ok(
  formDesignerHeader.includes('保存全部')
    && !formDesignerHeader.includes('保存当前节点')
    && !formDesignerHeader.includes('更多保存方式'),
  '表单设计器外层工具栏只能保留保存全部入口'
)
assert.ok(
  nodePropertyDrawer.includes('class="node-property-actions"')
    && nodePropertyDrawer.includes('saveSelectedRelatedContent() : saveSelectedNode()')
    && nodePropertyDrawer.includes('保存当前属性'),
  '保存当前节点必须位于节点属性抽屉内部'
)
assert.equal(
  formDesigner.includes('handleSaveCommand'),
  false,
  '节点保存移入属性抽屉后不应保留外层保存方式下拉逻辑'
)

const formNodeDesignItem = readFileSync(path.join(root, 'src/components/FormNodeDesignItem.vue'), 'utf8')
const formNodeDraggableList = readFileSync(path.join(root, 'src/components/FormNodeDraggableList.vue'), 'utf8')
const formNodeDrag = readFileSync(path.join(root, 'src/shared/form-node-drag.js'), 'utf8')
const formNodeHierarchy = readFileSync(path.join(root, '../packages/workflow-core/src/shared/form-node-hierarchy.js'), 'utf8')
const formPreviewLinkage = readFileSync(path.join(root, 'src/components/FormPreviewLinkage.vue'), 'utf8')
const formNodeRenderer = readFileSync(path.join(root, 'src/components/FormNodeRenderer.vue'), 'utf8')
const formNodeRuntimeItem = readFileSync(path.join(root, 'src/components/FormNodeRuntimeItem.vue'), 'utf8')
const formNodePropertySchema = readFileSync(
  path.join(root, '../packages/workflow-core/src/shared/form-node-property-schema.js'),
  'utf8'
)
const entityDataFormFields = readFileSync(
  path.join(root, 'src/views/entity/components/EntityDataFormFields.vue'),
  'utf8'
)
const formTreeRuntime = `${formNodeRenderer}\n${formNodeRuntimeItem}\n${formNodePropertySchema}`

assert.ok(
  entityDataFormFields.includes(':form="runtimeForm"')
    && entityDataFormFields.includes('fields: runtimeFormFields.value'),
  '节点表单运行态必须使用注入字典和动态选项后的字段集合'
)
assert.match(
  formNodeRuntimeItem,
  /const required = computed\(\(\) => Boolean\(/,
  '节点表单必填状态必须规范化为 Boolean'
)

assert.match(
  formDesigner,
  /<el-drawer[\s\S]{0,4000}(?:property|attribute|node)[\s\S]{0,4000}>/i,
  '表单设计器应使用默认关闭的右侧节点属性抽屉，而非固定属性栏'
)
assert.match(
  formDesigner,
  /(?:selectField|selectNode)[\s\S]{0,1200}(?:drawer|property)[\w.]*\s*=\s*true/i,
  '点击表单节点后应打开属性抽屉'
)
assert.match(
  formDesigner,
  /previewForm[\s\S]{0,2600}nodes\s*:/,
  '草稿预览应传入当前节点树，而非只传递扁平字段'
)
assert.equal(
  /node-order|rev\.\{\{\s*node\.revision|<el-tag[^>]*>\s*\{\{\s*node\.nodeType/.test(formNodeDesignItem),
  false,
  '设计画布不应展示节点序号、nodeType 或 revision 等技术元信息'
)
assert.match(
  formNodeDesignItem,
  /(?:SECTION|GRID|TAB_SET|COLLAPSE)[\s\S]{0,1000}(?:children|child)/,
  '设计画布应按容器节点递归渲染，而非把所有节点作为同类卡片'
)
assert.match(
  formNodeDesignItem,
  /tab-position="nodeConfig\.tabPosition \|\| 'top'"/,
  '设计画布的 Tab 集合应读取 tabPosition，与预览和运行时保持一致'
)
assert.match(
  formDesigner,
  /command="SECTION">\s*区块\s*<\/el-dropdown-item>/,
  '区块容器应位于“添加节点”菜单'
)
assert.match(
  formDesigner,
  /@command="handleAddNodeCommand"[\s\S]{0,500}>\s*节点\s*<\/el-button>[\s\S]{0,500}command="SECTION_TITLE">\s*节\s*<\/el-dropdown-item>/,
  '节应作为“节点”菜单中的节点类型'
)
assert.equal(
  formDesigner.includes('@click="addSection"'),
  false,
  '节不应继续占用独立的工具栏按钮'
)
assert.match(
  formDesigner,
  /(?:async )?function handleAddNodeCommand\(command\)[\s\S]{0,500}command === 'SECTION_TITLE'[\s\S]{0,200}addSection\(\)/,
  '添加节点菜单中的“节”应复用标准节标题创建逻辑'
)
assert.match(
  formDesigner,
  /function addSection\(\)[\s\S]{0,500}textStyle:\s*'SECTION_TITLE'/,
  '添加节应创建带 SECTION_TITLE 样式的文本标题节点'
)
;[formNodeDesignItem, formNodeRuntimeItem].forEach((source) => {
  assert.ok(
    source.includes('SECTION_TITLE') && source.includes('SectionField'),
    '节标题应在设计画布和发布运行时统一使用竖线标题组件'
  )
})
assert.match(
  formPreviewLinkage,
  /hasNodeTree[\s\S]{0,1400}FormNodeRenderer|FormNodeRenderer[\s\S]{0,1400}hasNodeTree/,
  '表单预览应优先使用节点树运行时渲染器'
)
;['SECTION', 'GRID', 'TAB_SET', 'COLLAPSE'].forEach((containerType) => {
  assert.ok(formNodeRuntimeItem.includes(containerType), `运行时缺少容器节点渲染: ${containerType}`)
})
assert.match(
  formTreeRuntime,
  /gridSpan[\s\S]{0,320}span|span[\s\S]{0,320}gridSpan/,
  '节点运行时应兼容 gridSpan 与历史 span 的栅格宽度读取'
)
assert.match(
  formDesigner,
  /(?:nodePropertySchema|propertySchema|editableFields|nodeTypeSchema)|(?:(?:isContainerNode|selectedNodeType)[\s\S]{0,2400}(?:canEditNodeLabel|canConfigureNodeExtension|selectedNodeLockMessage))/,
  '表单设计器应按节点类型 Schema 控制可编辑属性'
)
;[
  'getFormFieldValidationCapabilities',
  'selectedValidationCapabilities.length',
  'selectedValidationCapabilities.range',
  'selectedValidationCapabilities.format',
  'selectedValidationCapabilities.pattern'
].forEach((marker) => {
  assert.ok(formDesigner.includes(marker), `字段校验属性缺少类型兼容控制: ${marker}`)
})
assert.match(
  formDesigner,
  /(?:bindingType|bindingRef)[\s\S]{0,1200}(?:readonly|disabled|locked)|(?:readonly|disabled|locked)[\s\S]{0,1200}(?:bindingType|bindingRef)/i,
  '表单设计器应把已绑定数据语义展示为不可编辑'
)
;[
  'availableTabSetNodes',
  'availableParentNodes',
  'handleParentChange',
  'resolveDefaultParentId',
  'collectFormNodeDescendantIds',
  'getSubtreeHeight',
  'FORM_NODE_MAX_DEPTH',
  '父容器',
  '所属 Tab 集合',
  '请选择所属 Tab 集合后再保存 Tab 页',
  '请先创建 Tab 集合，再添加 Tab 页'
].forEach((marker) => {
  assert.ok(
    `${formDesigner}\n${formNodeDrag}`.includes(marker),
    `表单节点缺少受限父容器移动能力: ${marker}`
  )
})
;[
  "import Sortable from 'sortablejs'",
  'new Sortable',
  'data-sortable-ready',
  'form-node-sortable-item',
  'form-node-drag-handle',
  'data-form-node-parent-id',
  'forceFallback: true',
  'fallbackTolerance: 3',
  'resolveDragDirection',
  'onAdd: handleAdd',
  'onUpdate: handleUpdate',
  'handleEnd'
].forEach((marker) => {
  assert.ok(
    `${formNodeDesignItem}\n${formNodeDraggableList}`.includes(marker),
    `表单设计器缺少递归拖拽能力: ${marker}`
  )
})
;[
  'buildFormNodeDropPlan',
  'validateFormNodeDrop',
  'reorderFormNode',
  'expectedRevision',
  'loadFormFields'
].forEach((marker) => {
  assert.ok(formDesigner.includes(marker), `拖拽排序缺少草稿持久化能力: ${marker}`)
})
;[
  'FORM_NODE_ALLOWED_CHILD_TYPES',
  'TAB_SET',
  "Object.freeze(['TAB'])",
  'canContainFormNode',
  'canPlaceFormNodeAtRoot'
].forEach((marker) => {
  assert.ok(formNodeHierarchy.includes(marker), `前端层级规则缺少约束: ${marker}`)
})
const standardFormNodeChildren = [
  'SECTION',
  'GRID',
  'TAB_SET',
  'COLLAPSE',
  'TEXT',
  'FIELD',
  'SUB_FORM',
  'REPEATER',
  'ACTION_SLOT'
]
;['SECTION', 'GRID', 'TAB', 'COLLAPSE', 'SUB_FORM', 'REPEATER'].forEach((parentType) => {
  assert.deepEqual(
    FORM_NODE_ALLOWED_CHILD_TYPES[parentType],
    standardFormNodeChildren,
    `${parentType} 的前端子节点矩阵应与后端普通容器一致`
  )
  standardFormNodeChildren.forEach((childType) => {
    assert.equal(
      canContainFormNode(parentType, childType),
      true,
      `${parentType} 应允许直接包含 ${childType}`
    )
  })
  assert.equal(
    canContainFormNode(parentType, 'TAB'),
    false,
    `${parentType} 不应直接包含 TAB`
  )
})
assert.deepEqual(
  FORM_NODE_ALLOWED_CHILD_TYPES.TAB_SET,
  ['TAB'],
  'TAB_SET 的直接子节点只能是 TAB'
)
assert.equal(canContainFormNode('TAB_SET', 'TAB'), true, 'TAB_SET 应允许直接包含 TAB')
standardFormNodeChildren.forEach((childType) => {
  assert.equal(
    canContainFormNode('TAB_SET', childType),
    false,
    `TAB_SET 不应直接包含 ${childType}`
  )
})
;['TEXT', 'FIELD', 'ACTION_SLOT'].forEach((nodeType) => {
  assert.equal(isFormNodeContainer(nodeType), false, `${nodeType} 不应作为父容器`)
})
;[
  'SECTION',
  'GRID',
  'TAB_SET',
  'COLLAPSE',
  'TEXT',
  'FIELD',
  'SUB_FORM',
  'REPEATER',
  'ACTION_SLOT'
].forEach((nodeType) => {
  assert.equal(canPlaceFormNodeAtRoot(nodeType), true, `${nodeType} 应允许放在根节点`)
})
assert.equal(canPlaceFormNodeAtRoot('TAB'), false, 'TAB 不应允许放在根节点')
;[
  'Tab 集合',
  'Tab 页',
  'design-container-caption',
  'tab-node-toolbar',
  'nested-field-children',
  'design-orphan-tab',
  'design-action-slot',
  'findContainingTabId'
].forEach((marker) => {
  assert.ok(formNodeDesignItem.includes(marker), `设计画布缺少清晰递归层级表达: ${marker}`)
})
assert.ok(
  formDesigner.includes('applyLocalSiblingOrder'),
  '未保存节点同级移动应同步更新稀疏排序键'
)
;['tabPosition', 'defaultExpanded', 'accordion'].forEach((marker) => {
  assert.ok(formNodeRuntimeItem.includes(marker), `容器运行时缺少属性支持: ${marker}`)
})

const subFormField = readFileSync(
  path.join(root, '../packages/workflow-extensions/src/extensions/platform/fields/sub_form/pc/SubFormField.vue'),
  'utf8'
)
const subFormRenderer = readFileSync(
  path.join(root, 'src/components/SubFormRenderer.vue'),
  'utf8'
)
const checkboxField = readFileSync(
  path.join(root, '../packages/workflow-extensions/src/extensions/platform/fields/checkbox/pc/CheckboxField.vue'),
  'utf8'
)
assert.ok(
  subFormRenderer.includes("config.showHeaderTitle !== false"),
  '子表单渲染器应支持由外层表单项统一展示标题'
)
assert.ok(
  subFormField.includes('showHeaderTitle: false'),
  '节点树中的子表单不应重复展示内外两层标题'
)
assert.ok(
  subFormField.indexOf('const parentContext = computed') <
    subFormField.indexOf('props.dataSourceRuntime?.loadSubformRows'),
  '子表数据源 immediate watcher 必须在父级上下文初始化后注册'
)
assert.ok(
  subFormField.includes('@update:model-value="handleSubFormUpdate"')
    && !subFormField.includes('v-model="fieldValue"'),
  '子表单只允许通过单一 update:modelValue 通道回写父表单'
)
;[
  'areSubFormValuesEqual(outputValue(), comparable)',
  'areSubFormValuesEqual(value, props.modelValue)'
].forEach((marker) => {
  assert.ok(subFormRenderer.includes(marker), `子表单同步缺少递归更新保护: ${marker}`)
})
assert.ok(
  checkboxField.includes(':value="opt.value"')
    && !checkboxField.includes(':label="opt.value"'),
  'Element Plus 复选框选项值应使用 value，避免 label 兼容警告'
)
;[
  'childFormId',
  'childFormRuntimeContext',
  'snapshotDocument',
  'getFormRuntimeRelease',
  'resolveSnapshotFields',
  'initializeChildRows',
  'childFormDefinition',
  'initializationKey'
].forEach((marker) => {
  assert.ok(subFormField.includes(marker), `子表单运行时缺少发布快照隔离: ${marker}`)
})
;['getFormFields', 'getFormById'].forEach((draftApi) => {
  assert.equal(
    subFormField.includes(draftApi),
    false,
    `子表单运行时不得读取草稿接口: ${draftApi}`
  )
})

const entityDesigner = readFileSync(path.join(root, 'src/views/EntityDesign.vue'), 'utf8')
  + readFileSync(path.join(root, 'src/views/entity-design/useEntityPermissions.js'), 'utf8')
assert.match(
  entityDesigner,
  /const showSystemFields = ref\(true\)/,
  '实体设计器应默认展示系统字段'
)
;[
  'v-if="!permissionSqlPreview.enabled"',
  'v-if="!permissionSqlPreview.audienceMatched"',
  '当前规则 SQL',
  'handlePreviewPermissionSql(row)'
].forEach((marker) => {
  assert.ok(entityDesigner.includes(marker), `单条权限规则模拟缺少独立条件或适用状态: ${marker}`)
})
;[
  'ActionRuleGroupEditor',
  'filterRoot',
  'permissionRuleFieldOptions',
  'getEnabledGroups',
  'value="HAS_TODO"',
  'value="TEAM"',
  'value="GROUP"',
  'value="ORG"',
  'value="RULE"',
  'value="SQL"',
  'biz.create_by = #{userId}'
].forEach((marker) => {
  assert.ok(entityDesigner.includes(marker), `实体数据权限配置缺少结构化能力: ${marker}`)
})
assert.equal(entityDesigner.includes('value="EXPRESSION"'), false, '数据权限配置不得继续暴露自由表达式')
assert.equal(entityDesigner.includes('value="CUSTOM_SQL"'), false, '数据权限配置不得继续暴露未校验的 CUSTOM_SQL')

const entityDataTable = readFileSync(path.join(root, 'src/views/entity/components/EntityDataTable.vue'), 'utf8')
assert.match(
  entityDataTable,
  /handleSelectionChange[\s\S]*selectedRows\.value\s*=\s*selection/,
  '表格选中数据必须同步到批量操作能力判断'
)

const flowActionPanel = readFileSync(path.join(root, 'src/components/FlowActionConfigPanel.vue'), 'utf8')
const openFlowExtensionManagementSource = flowActionPanel.match(
  /function openExtensionManagement\(\) \{[\s\S]*?\n\}/
)?.[0] || ''
assert.ok(
  openFlowExtensionManagementSource.includes('router.resolve({')
    && openFlowExtensionManagementSource.includes("query: { type: 'FLOW_ACTION' }")
    && openFlowExtensionManagementSource.includes(
      "window.open(extensionManagementRoute.href, '_blank', 'noopener,noreferrer')"
    ),
  '流程动作扩展管理必须在新标签页打开，避免覆盖仍有未保存修改的流程设计器'
)
assert.equal(
  openFlowExtensionManagementSource.includes('router.push('),
  false,
  '流程动作扩展管理不得在当前流程设计器标签页内跳转'
)
;['triggerTiming', 'executionMode', 'failurePolicy', 'maxRetries'].forEach((field) => {
  assert.ok(flowActionPanel.includes(field), `流程动作配置缺少字段: ${field}`)
})
;[
  'title="常用设置"',
  'title="可靠性与失败策略"',
  `:title="isFieldAssignment ? '说明与字段赋值' : '说明与参数'"`,
  "import SettingsSection from '@/components/SettingsSection.vue'"
].forEach((marker) => {
  assert.ok(flowActionPanel.includes(marker), `流程动作配置缺少常用优先或低频折叠分组: ${marker}`)
})
const flowActionGroupPositions = [
  flowActionPanel.indexOf('title="常用设置"'),
  flowActionPanel.indexOf('title="可靠性与失败策略"'),
  flowActionPanel.indexOf(`:title="isFieldAssignment ? '说明与字段赋值' : '说明与参数'"`)
]
assert.deepEqual(
  flowActionGroupPositions,
  [...flowActionGroupPositions].sort((left, right) => left - right),
  '流程动作应先显示常用设置，再显示可靠性和说明参数'
)
;['TASK_SUBMITTING', 'TASK_CREATED', 'TRANSITION_TAKEN', 'PROCESS_COMPLETED', 'PROCESS_WITHDRAWN'].forEach((timing) => {
  assert.ok(flowActionPanel.includes(timing), `流程动作配置缺少常用时机模板: ${timing}`)
})

const processActionApi = readFileSync(path.join(root, 'src/api/processAction.js'), 'utf8')
;['/process-actions', '/process-action-handlers', '/process-action-executions'].forEach((endpoint) => {
  assert.ok(processActionApi.includes(endpoint), `流程动作客户端缺少规范接口: ${endpoint}`)
})
assert.ok(
  processActionApi.includes('findDraftActionsByBinding')
    && processActionApi.includes('params: { scopeType, elementId }'),
  '流程动作客户端应按 scopeType + elementId 查询草稿绑定'
)
;['findDraftActionsBySequenceFlow', 'findPublishedActionsBySequenceFlow', '/flow/${'].forEach((marker) => {
  assert.equal(processActionApi.includes(marker), false, `流程动作客户端不应保留顺序流兼容查询: ${marker}`)
})
;['/flow-actions', '/flow-action-handlers', '/flow-action-executions'].forEach((endpoint) => {
  assert.equal(processActionApi.includes(endpoint), false, `流程动作客户端不应继续使用旧接口: ${endpoint}`)
})
assert.equal(existsSync(path.join(root, 'src/api/flowAction.js')), false, '旧 flowAction API 文件应移除')

;['methodName', 'sequenceFlowId'].forEach((marker) => {
  assert.equal(flowActionPanel.includes(marker), false, `流程动作保存载荷不应再透传兼容字段: ${marker}`)
})
assert.doesNotMatch(
  flowActionPanel,
  /processActionApi\.saveAction\(\{\s*\.\.\.editingAction\.value/,
  '流程动作保存载荷应使用字段白名单，不能透传服务端返回对象'
)

const flowActionGuide = readFileSync(path.join(root, 'src/views/system/FlowActionGuide.vue'), 'utf8')
;[
  'actionName',
  'triggerTiming',
  'executionMode',
  'failurePolicy',
  'retryConfig.maxRetries',
  'interfaceName',
  'paramsJson',
  'enabled',
  'sortOrder'
].forEach((field) => {
  assert.ok(flowActionGuide.includes(field), `流程动作指南缺少字段说明: ${field}`)
})
;['methodName', 'sequenceFlowId'].forEach((field) => {
  assert.equal(flowActionGuide.includes(field), false, `流程动作指南不应继续展示已移除字段: ${field}`)
})
;[
  'PROCESS_STARTING',
  'PROCESS_START_EXECUTED',
  'PROCESS_COMPLETED',
  'PROCESS_WITHDRAWN',
  'PROCESS_TERMINATED',
  'NODE_ENTERED',
  'NODE_COMPLETED',
  'TASK_CREATED',
  'TASK_ASSIGNED',
  'TASK_SUBMITTING',
  'TRANSITION_TAKEN'
].forEach((timing) => {
  assert.ok(flowActionGuide.includes(timing), `流程动作指南缺少时机说明: ${timing}`)
})
assert.equal(flowActionGuide.includes('TASK_COMPLETING'), false, '指南不能保留已删除的独立引擎任务完成时机')
assert.equal(flowActionGuide.includes('PROCESS_STARTED'), false, '指南不能保留独立的引擎流程启动时机')
;['流程正常结束后', '首节点已经执行', '流程关联和待办同步完成后处理'].forEach((marker) => {
  assert.ok(flowActionGuide.includes(marker), `流程动作指南缺少发起与结束边界说明: ${marker}`)
})
;['TASK_ADVANCING', '审批流转前', '节点离开前', '本次审批结果尚未汇总写入', '会签时不代表全员已完成'].forEach((marker) => {
  assert.ok(flowActionGuide.includes(marker), `流程动作指南缺少边界说明: ${marker}`)
})
;['tocItems', 'scrollToSection', 'setupSectionObserver', 'id="scope"', 'id="scenes"'].forEach((marker) => {
  assert.ok(flowActionGuide.includes(marker), `流程动作指南缺少目录能力: ${marker}`)
})

const processDesign = readFileSync(path.join(root, 'src/views/ProcessDesign.vue'), 'utf8')
assert.match(processDesign, /全局(?:流程)?动作[\s\S]*scope-type="PROCESS"/, '流程设计器应提供全局流程动作入口')
;[
  '@click="globalActionVisible = true"',
  '>全局动作',
  '@click="handleSaveXML"',
  '>查看 XML'
].forEach((marker) => {
  assert.ok(processDesign.includes(marker), `流程设计器顶部缺少直接可见的工具操作: ${marker}`)
})
assert.equal(processDesign.includes('handleAdvancedCommand'), false, '流程设计器不应再通过“高级”下拉隐藏全局动作和 XML')
assert.match(processDesign, /<aside v-if="selectedElement" class="node-config-panel"/, '流程设计器应按画布选择显示节点配置')
assert.doesNotMatch(processDesign, /node-config-panel__header|node-config-trigger|关闭节点配置/, '节点配置通过画布选择打开和关闭')
assert.equal(processDesign.includes('class="config-panel"'), false, '流程设计器不应继续保留固定节点配置栏')
const nodeConfigPanelSource = readFileSync(path.join(root, 'src/components/NodeConfigPanel.vue'), 'utf8')
;[
  'min-height: 0',
  'overflow-y: auto',
  'scrollbar-gutter: stable',
  '.config-tab-content'
].forEach((marker) => {
  assert.ok(nodeConfigPanelSource.includes(marker), `流程节点配置缺少纵向滚动能力: ${marker}`)
})

const processListSource = readFileSync(path.join(root, 'src/views/ProcessList.vue'), 'utf8')
;[
  'title="发布后迁移"',
  ':default-expanded="false"',
  "import SettingsSection from '@/components/SettingsSection.vue'",
  'prop="processName" label="流程名称" min-width="170" show-overflow-tooltip',
  'prop="processKey" label="流程标识" min-width="170" show-overflow-tooltip'
].forEach((marker) => {
  assert.ok(processListSource.includes(marker), `流程发布弹窗缺少低频迁移折叠分组: ${marker}`)
})

const configMigrationSource = readFileSync(path.join(root, 'src/views/system/ConfigMigration.vue'), 'utf8')
const appShell = readFileSync(path.join(root, 'src/App.vue'), 'utf8')
assert.match(
  appShell,
  /\.el-step\.is-simple \.el-step__title[\s\S]{0,140}max-width:\s*none[\s\S]{0,140}white-space:\s*nowrap/,
  '配置迁移的五阶段步骤标题应保持单行，避免桌面端被组件默认宽度压缩'
)

assert.match(
  appShell,
  /@media \(max-width: 760px\)[\s\S]*\.el-table-fixed-column--right[\s\S]*position: static !important/,
  '仅移动端应取消表格固定列，桌面端需要保留最右侧操作入口'
)
assert.doesNotMatch(
  appShell,
  /@media \(max-width: 1366px\)[\s\S]*\.el-table-fixed-column--right[\s\S]*position: static !important/,
  '常见桌面宽度不应把固定操作列推到横向滚动区域之外'
)

const userManagement = readFileSync(path.join(root, 'src/views/system/User.vue'), 'utf8')
const roleManagement = readFileSync(path.join(root, 'src/views/system/Role.vue'), 'utf8')
assert.match(
  userManagement,
  /\.user-management\s*\{[\s\S]*?width:\s*100%;[\s\S]*?max-width:\s*100%;[\s\S]*?min-width:\s*0;/,
  '用户管理页应限制在主内容可用宽度内'
)
for (const [name, source] of [['用户管理', userManagement], ['角色管理', roleManagement]]) {
  assert.ok(source.includes(':formatter="formatDateColumn"'), `${name}应格式化创建时间`)
  assert.ok(source.includes('type="password"'), `${name}的新增用户流程应安全输入初始密码`)
  assert.equal(source.includes('temporaryPassword'), false, `${name}不得从 API 响应回显密码`)
}
assert.ok(roleManagement.includes('<RoleTableActions'), '角色列表应通过统一操作组件保留各业务入口')
assert.ok(roleManagement.includes('label="操作" width="220"'), '角色列表操作列应容纳直接展示的四个业务入口')

const nodeConfigPanel = readFileSync(path.join(root, 'src/components/NodeConfigPanel.vue'), 'utf8')
assert.equal(nodeConfigPanel.includes('<span class="node-id">'), false, '流程节点 ID 不应重复占用属性抽屉首屏')
;['FlowConditionGroupEditor', 'conditionGroupConfig', 'conditionRoot', 'buildFlowConditionExpression'].forEach((marker) => {
  assert.ok(nodeConfigPanel.includes(marker), `流程条件配置缺少条件组能力: ${marker}`)
})
const basicNodeSection = nodeConfigPanel.match(/<section v-show="activeTab === 'basic'"[^>]*>([\s\S]*?)<\/section>/)?.[1] || ''
for (const marker of [
  'title="基本配置"',
  'v-model="basicForm.name"',
  'v-model.trim="basicForm.code"',
  'v-model="formConfig.entityFormId"',
  'v-model="formConfig.isReadonly"',
  'v-model="basicForm.id" disabled',
  'v-model="basicForm.documentation"'
]) {
  assert.ok(basicNodeSection.includes(marker), `节点基本配置缺少 ${marker}`)
}
assert.doesNotMatch(nodeConfigPanel, /title="(?:办理表单|标识与备注)"/)
assert.equal(nodeConfigPanel.includes('node-config-summary'), false, '流程节点配置不应展示占用首屏空间的摘要卡片')
const nodeFormControls = basicNodeSection.match(/<div class="node-form-controls">([\s\S]*?<\/el-tooltip>)\s*<\/div>/)?.[1] || ''
assert.match(nodeFormControls, /<el-select\s+v-model="formConfig\.entityFormId"/, '节点表单选择框应与强制只读开关同排')
assert.match(
  nodeFormControls,
  /<el-switch\s+v-model="formConfig\.isReadonly"[^>]*inline-prompt[^>]*active-text="强制只读"\s+inactive-text="强制只读"/,
  '强制只读开关应在打开和关闭时都显示内嵌文字'
)
assert.ok(
  nodeFormControls.includes('开启后，本节点所有办理表单均不可编辑，并覆盖表单字段的“审批可编辑”配置。'),
  '流程节点应明确使用强制只读覆盖字段审批编辑权限'
)
assert.equal(nodeConfigPanel.includes('label="只读模式"'), false, '流程节点不应继续使用含义模糊的“只读模式”')
assert.match(nodeConfigPanel, /class="config-tab-nav"[\s\S]*?role="tablist"[\s\S]*?class="config-node-type"[\s\S]*?getNodeTypeText\(element\.type\)/,
  '流程节点类型应在标签页同一行展示')
const nodeTabPatterns = [
  ['常用', />\s*常用\s*<\/button>/],
  ['高级', />\s*高级\s*<\/button>/],
  ['流程动作', />\s*流程动作\s*<\/button>/]
]
const nodeTabPositions = nodeTabPatterns.map(([label, pattern]) => {
  const position = pattern.exec(nodeConfigPanel)?.index ?? -1
  assert.ok(position >= 0, `流程节点配置缺少适用页签: ${label}`)
  return position
})
assert.deepEqual(
  nodeTabPositions,
  [...nodeTabPositions].sort((left, right) => left - right),
  '流程节点页签应按常用、高级、流程动作排序'
)
assert.doesNotMatch(nodeConfigPanel, />\s*协同\s*<\/button>/, '节点配置不再显示协同页签')
assert.match(nodeConfigPanel, /<button\s+v-if="isCcConfigurable"[^>]*>\s*高级\s*<\/button>/, '支持知会的节点应显示高级页签')
assert.match(
  nodeConfigPanel,
  /<section v-if="isCcConfigurable && activeTab === 'advanced'"[^>]*>\s*<SettingsSection\s+title="知会配置"/,
  '知会配置分组应放在高级页签'
)
;[
  'title="基本配置"',
  'title="办理人配置"',
  'title="审批设置"',
  'title="实体状态"',
  'title="流转条件"'
].forEach((marker) => {
  assert.ok(nodeConfigPanel.includes(marker), `常用页签缺少合并配置区: ${marker}`)
})
assert.equal(nodeConfigPanel.includes('<el-tab-pane'), false, '节点能力不应继续拆成多个独立 Element Plus 页签')
assert.equal(
  (nodeConfigPanel.match(/>应用到画布<\/el-button>/g) || []).length,
  1,
  '节点 BPMN 配置应共用一个“应用到画布”按钮'
)
assert.ok(nodeConfigPanel.includes('applyNodeConfiguration'), '节点配置缺少统一应用入口')
assert.ok(nodeConfigPanel.includes('title="会签规则"'), '会签规则缺少分组')
;['title="办理方式"', 'title="完成规则"', 'title="技术参数"'].forEach((marker) => {
  assert.equal(nodeConfigPanel.includes(marker), false, `多人办理配置不应继续嵌套任务分组: ${marker}`)
})
;[
  'help-key="process.multiInstanceCompletionCondition"'
].forEach((marker) => {
  assert.ok(nodeConfigPanel.includes(marker), `多人办理设置说明应收进问号帮助: ${marker}`)
})
for (const duplicateAssignmentMarker of [
  'title="参与人员"',
  'v-model="assigneeForm.collectionSource"',
  'v-model="assigneeForm.multiInstanceUserIds"',
  'v-model="assigneeForm.collectionResolverCode"'
]) {
  assert.equal(
    nodeConfigPanel.includes(duplicateAssignmentMarker),
    false,
    `多人办理不应继续维护独立人员配置: ${duplicateAssignmentMarker}`
  )
}
assert.equal(
  (nodeConfigPanel.match(/v-model="assigneeForm\.candidateUserIds"/g) || []).length,
  1,
  '三种办理方式共用固定人员选择器'
)
assert.match(
  nodeConfigPanel,
  /label="实体用户关系字段" value="entity_user_reference"/,
  '审批人指定方式必须提供稳定的实体用户关系语义类型'
)
assert.match(
  nodeConfigPanel,
  /assigneeForm\.assigneeType === 'entity_user_reference'[^>]*>\s*<el-form-item label="关系路径" required>[\s\S]*?<EntityUserRelationPathSelector\s+v-model="assigneeForm\.entityUserReference"/,
  '实体用户关系字段应通过关系路径选择器配置'
)
assert.match(
  nodeConfigPanel,
  /const entityUserReferenceFieldOptions = computed\(\(\) =>\s*entityFields\.value\.filter\(isEntityUserReferenceField\)/,
  '审批人字段候选项必须从流程绑定实体的全部字段筛选'
)
assert.match(
  nodeConfigPanel,
  /request\.get\(\s*`\/entity-form\/entity\/\$\{requestedEntityId\}\/fields`/,
  '实体用户关系选择必须使用完整实体字段接口'
)
assert.match(
  nodeConfigPanel,
  /const requestedEntityId = String\(boundEntity\.value\?\.id[\s\S]*?const requestedProcessId = String\(props\.processId[\s\S]*?boundEntity\.value\?\.id[\s\S]*?!== requestedEntityId[\s\S]*?props\.processId[\s\S]*?!== requestedProcessId/,
  '实体字段异步响应必须校验请求时的实体与流程身份，丢弃过期响应'
)
assert.match(
  nodeConfigPanel,
  /watch\(\(\) => props\.processId[\s\S]*?resetEntityFormsState\(\)[\s\S]*?entityFields\.value = \[\][\s\S]*?loadEntityForms\(\)/,
  '流程切换必须先清理旧实体绑定，再加载新实体字段'
)
assert.match(
  nodeConfigPanel,
  /watch\(\(\) => boundEntity\.value[\s\S]*?newVal\?\.id[\s\S]*?await loadEntityFields\(\)/,
  '绑定实体异步就绪后必须重新加载全部字段，避免节点初次打开为空'
)
assert.doesNotMatch(
  nodeConfigPanel,
  /selectedFormFields\.value\.filter\(isEntityUserReferenceField\)/,
  '审批人字段不得被限制在当前节点表单的字段快照中'
)
assert.match(
  nodeConfigPanel,
  /const isEntityUserReferenceAssignee[\s\S]*?ENTITY_USER_REFERENCE_RESOLVER_CODE[\s\S]*?const authoringType = isEntityUserReferenceAssignee[\s\S]*?ENTITY_USER_REFERENCE_ASSIGNEE_TYPE/,
  '已保存的内置字段解析器必须恢复为设计器的正式语义类型'
)
assert.match(
  nodeConfigPanel,
  /function projectedAssigneeFormForPersistence\(\)[\s\S]*?ENTITY_USER_REFERENCE_ASSIGNEE_TYPE[\s\S]*?buildEntityUserReferenceResolverConfig/,
  '实体用户关系语义类型必须投影为受控 v2 人员解析器'
)

const ordinaryAssignmentStart = nodeConfigPanel.indexOf(
  'const updates = { loopCharacteristics: undefined }'
)
assert.ok(ordinaryAssignmentStart >= 0, '应找到普通任务审批人属性投影分支')
const ordinaryAssignmentEnd = nodeConfigPanel.indexOf(
  'updateAssigneeConfig()',
  ordinaryAssignmentStart
)
assert.ok(ordinaryAssignmentEnd > ordinaryAssignmentStart, '普通任务审批人投影必须保存 v2 配置')
const ordinaryAssignmentSource = nodeConfigPanel.slice(
  ordinaryAssignmentStart,
  ordinaryAssignmentEnd + 'updateAssigneeConfig()'.length
)
for (const marker of [
  'ENTITY_USER_REFERENCE_ASSIGNEE_TYPE',
  'updates.assignee = null',
  'updates.candidateUsers = null',
  'updates.candidateGroups = null',
  'updateAssigneeInterface()'
]) {
  assert.ok(
    ordinaryAssignmentSource.includes(marker),
    `普通任务实体用户关系保存缺少契约: ${marker}`
  )
}

const multiInstanceAssignmentStart = nodeConfigPanel.lastIndexOf(
  'if (isMultiInstance.value)',
  ordinaryAssignmentStart
)
assert.ok(
  multiInstanceAssignmentStart >= 0,
  '应找到多人办理审批人保存分支'
)
const multiInstanceAssignmentSource = nodeConfigPanel.slice(
  multiInstanceAssignmentStart,
  ordinaryAssignmentStart
)
for (const marker of [
  'ENTITY_USER_REFERENCE_ASSIGNEE_TYPE',
  'updateAssigneeInterface()',
  'updateAssigneeConfig()',
  'updateMultiInstance()'
]) {
  assert.ok(
    multiInstanceAssignmentSource.includes(marker),
    `多人办理实体用户关系保存缺少契约: ${marker}`
  )
}
;['ENTITY_NOT_BOUND_MESSAGE', 'isEntityNotBoundError', 'entityFormsLoadingPromise', 'silentError: true'].forEach((marker) => {
  assert.ok(nodeConfigPanel.includes(marker), `流程未绑定实体时缺少预期状态去重或静默处理: ${marker}`)
})
;[
  '<CalledProcessPicker',
  ':exclude-process-id="processId"',
  ':allow-manual-key='
].forEach((marker) => {
  assert.ok(nodeConfigPanel.includes(marker), `调用活动缺少真实已发布子流程选择能力: ${marker}`)
})
const calledProcessPicker = readFileSync(
  path.join(root, 'src/components/node-config/CalledProcessPicker.vue'),
  'utf8'
)
;[
  "import { processApi } from '@/api/process'",
  'processApi.getPublishedList({',
  'pageNum: pageNum.value',
  'pageSize: pageSize.value',
  'el-pagination'
].forEach((marker) => {
  assert.ok(calledProcessPicker.includes(marker), `调用活动子流程选择器缺少服务端分页能力: ${marker}`)
})
assert.equal(
  nodeConfigPanel.includes("{ key: 'seal_process', name: '盖章流程' }"),
  false,
  '调用活动不应继续展示写死的演示子流程'
)
assert.ok(
  nodeConfigPanel.includes('if (initializationIsUserTask)')
    && nodeConfigPanel.includes('resolveNodeFormSelection')
    && nodeConfigPanel.includes("updateExtensionProperty('entityFormBindingMode', plan.mode)"),
  '用户任务节点表单应使用统一实体表单绑定并记录默认/指定模式'
)
assert.equal(
  nodeConfigPanel.includes("isStartEvent.value) sections.push('form')"),
  false,
  '开始事件不应继续展示或保存办理表单配置'
)
assert.ok(nodeConfigPanel.includes('label="节点表单"'), '用户任务应使用统一节点表单选择器')
assert.equal(
  nodeConfigPanel.includes('formConfig.formSource'),
  false,
  '节点表单不应继续暴露实体/自定义/无表单来源分支'
)
assert.equal(
  nodeConfigPanel.includes('multiple\n                collapse-tags'),
  false,
  '流程节点办理表单应为单选'
)
assert.equal(
  nodeConfigPanel.includes("delegateExpression: '${ccNotificationDelegate}'"),
  false,
  '节点知会不能覆盖服务任务或发送任务的主实现'
)

;[
  'title="显示配置"',
  'title="访问范围"',
  'title="选择行为"',
  'title="扩展渲染"',
  'title="查询项"',
  'title="列展示"',
  'title="取值方式"',
  'title="模板初始化"'
].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表设置缺少常用优先或高级折叠分组: ${marker}`)
})
;[
  '后续模板修改不会影响本列',
  'applyListColumnTemplateSnapshot',
  'templateId: null',
  'templateVersion: null'
].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表列模板必须保持一次性初始化语义: ${marker}`)
})
;['检查模板升级', 'handleListTemplateChange', 'upgradeListTemplate'].forEach((marker) => {
  assert.equal(listDesigner.includes(marker), false, `列表列模板不得保留版本绑定能力: ${marker}`)
})
assert.ok(
  listDesigner.includes('uiComponentTemplateApi.snapshot(templateId)'),
  '列表列模板初始化必须直接读取当前快照'
)
assert.equal(
  listDesigner.includes('uiComponentTemplateApi.versions(templateId)'),
  false,
  '列表列模板初始化不得读取版本历史'
)
const listFieldTableSource = listDesigner.match(
  /<el-table[\s\S]*?class="field-config-table"[\s\S]*?<\/el-table>/
)?.[0] || ''
;['label="查询方式"', 'label="数据源"', 'label="渲染组件"', 'label="宽度"', 'label="对齐"'].forEach((marker) => {
  assert.equal(listFieldTableSource.includes(marker), false, `列表字段低频设置不应继续挤占主表格: ${marker}`)
})
;['field-purpose-controls', 'fieldConfigSummary(row)', 'openFieldConfig(row)'].forEach((marker) => {
  assert.ok(listFieldTableSource.includes(marker), `列表字段主表缺少用途、摘要或单项设置入口: ${marker}`)
})
assert.ok(
  listFieldTableSource.includes('label="当前配置" min-width="320"'),
  '列表字段主表应让当前配置列弹性占满剩余空间'
)
assert.ok(
  listFieldTableSource.includes('label="用途" width="144"')
    && listDesigner.includes('.field-purpose-controls {')
    && listDesigner.includes('white-space: nowrap;'),
  '列表字段用途列应有足够宽度并保持列表、查询选项单行展示'
)
assert.ok(
  listDesigner.includes('.field-config-table {') && listDesigner.includes('width: 100%;'),
  '列表字段主表应铺满配置面板'
)
;['label="查询方式"', 'label="取值方式"', 'label="渲染组件"', 'label="列宽"', 'label="对齐"'].forEach((marker) => {
  assert.ok(listDesigner.includes(marker), `列表字段设置弹窗缺少迁移后的配置项: ${marker}`)
})
assert.ok(listDesigner.includes('v-for="option in listColumnSourceOptions"'), '列取值方式必须使用三种固定选项')
assert.ok(
  listDesigner.includes('v-if="editingField.dataSourceType === \'INTERFACE\'" label="扩展接口" required'),
  '具体扩展接口仅在接口取值模式显示，并且必须选择'
)
assert.ok(listDesigner.includes('getListColumnSourceSchema('), '来源参数应按取值方式显示，只有字段组合需要列级参数')
assert.ok(listDesigner.includes('validateListColumnSource(field, listColumnInterfaces.value)'), '列保存必须校验当前取值方式及接口候选')
assert.ok(listButtonConfig.includes('title="高级映射"'), '打开列表按钮应折叠可信上下文关系与选择回调')

const configSchemaEditor = readFileSync(path.join(root, 'src/components/ConfigSchemaEditor.vue'), 'utf8')
;[
  'schemaGroups',
  'visibleWhen',
  'priorityValue',
  'orderValue',
  'title: group.label',
  "import SettingsSection from '@/components/SettingsSection.vue'"
].forEach((marker) => {
  assert.ok(configSchemaEditor.includes(marker), `扩展配置 Schema 缺少分组、排序或条件显示能力: ${marker}`)
})
const inlineValueLinkage = readFileSync(path.join(root, 'src/components/form-designer/FormNodeValueLinkage.vue'), 'utf8')
;[
  'title="值与计算"',
  'title="事件与回填"',
  'FormNodeValueLinkage',
  'FormNodeAttachmentConditions'
].forEach((marker) => {
  assert.ok(formDesigner.includes(marker), `字段联动缺少独立卡片或内联配置: ${marker}`)
})
assert.ok(
  ['v-model="valueLinkageMode"', '>不启用<', '>字段映射<', '>公式计算<', '启用选项联动'].every(marker => inlineValueLinkage.includes(marker)),
  '值联动方式应使用一个三选一控件，选项联动独立启用'
)
assert.equal(formDesigner.includes('showLinkageConfig'), false, '字段联动不再通过弹窗编辑')
const linkageConditionRuleEditor = readFileSync(
  path.join(root, 'src/components/LinkageConditionRuleEditor.vue'),
  'utf8'
)
;[
  'FlowConditionGroupEditor',
  ':include-approval-property="false"',
  "{ label: '为空', value: 'empty' }",
  "{ label: '不为空', value: 'notEmpty' }"
].forEach((marker) => {
  assert.ok(
    linkageConditionRuleEditor.includes(marker),
    `字段联动条件组缺少复用编辑器或字段操作符: ${marker}`
  )
})

;['title="基本规则"', 'title="适用对象"', 'title="可见数据范围"', 'isSelectedFieldStructureLocked'].forEach((marker) => {
  assert.ok(entitySettingsDesigner.includes(marker), `实体字段或权限规则缺少常用优先与锁定摘要: ${marker}`)
})

assert.match(
  formDesigner,
  /const isEditableFieldNode = computed\(\(\) =>[\s\S]*\['FIELD', 'SUB_FORM', 'REPEATER'\]\.includes\(selectedNodeType\.value\)/,
  '字段、子表和明细节点共用扩展能力边界'
)
assert.ok(!formDesigner.includes('handleTemplateChange') && !formDesigner.includes('upgradeSelectedTemplate'),
  '表单节点不再显示模板绑定或升级入口')

const processProgress = readFileSync(path.join(root, 'src/views/ProcessProgress.vue'), 'utf8')
assert.match(processProgress, /userStore\.isSuperAdmin[\s\S]*FlowActionExecutionLog/, '流程进度页应仅为超级管理员展示动作执行记录')
const flowActionExecutionLog = readFileSync(path.join(root, 'src/components/FlowActionExecutionLog.vue'), 'utf8')
;['解析后参数', '执行结果', '触发上下文', '执行过程', 'retryExecution'].forEach((marker) => {
  assert.ok(flowActionExecutionLog.includes(marker), `流程动作执行日志缺少详情或重试能力: ${marker}`)
})

const configMigration = readFileSync(path.join(root, 'src/views/system/ConfigMigration.vue'), 'utf8')
;[
  '选择与校验',
  '发布包',
  '导入与发布',
  '影响对比',
  '1. 选择配置',
  '5. 发布结果',
  'exportPackage',
  'uploadPackage',
  'analyzeImport',
  'publishImport',
  'rollbackImport',
  'saveMappings'
].forEach((marker) => {
  assert.ok(configMigration.includes(marker), `配置迁移页面缺少闭环能力: ${marker}`)
})

const systemAudit = readFileSync(path.join(root, 'src/views/system/SystemAudit.vue'), 'utf8')
;[
  '系统日志',
  'getSystemAuditLogs',
  'getSystemAuditLogDetail',
  'exportSystemAuditLogs',
  'system:audit:detail',
  'system:audit:export',
  '变更前',
  '变更后',
  'Trace ID'
].forEach((marker) => {
  assert.ok(systemAudit.includes(marker), `系统日志页面缺少查询、详情或导出能力: ${marker}`)
})
assert.ok(!systemAudit.includes('<h2>系统日志</h2>'), '系统日志页面不得重复渲染路由标题')
;['class="search-card"', 'class="table-toolbar"', 'searchExpanded', 'ArrowDown', 'ArrowUp'].forEach((marker) => {
  assert.ok(systemAudit.includes(marker), `系统日志页面缺少标准查询折叠或列表工具栏结构: ${marker}`)
})

const processList = readFileSync(path.join(root, 'src/views/ProcessList.vue'), 'utf8')
const entityList = readFileSync(path.join(root, 'src/views/EntityList.vue'), 'utf8')
  + readFileSync(path.join(root, 'src/views/entity-list/useEntityPublication.js'), 'utf8')
;['markForExport', 'migrationTag', 'generateMigrationTag'].forEach((marker) => {
  assert.ok(processList.includes(marker), `流程发布缺少迁移标记能力: ${marker}`)
  assert.ok(entityList.includes(marker), `实体发布缺少迁移标记能力: ${marker}`)
})

const formFieldRegistry = readFileSync(path.join(root, 'src/extensions/core/registries/formFieldRegistry.js'), 'utf8')
const generatedFieldDefinitions = readFileSync(path.join(root, 'src/extensions/generated/field-definitions.js'), 'utf8')
assert.ok(formFieldRegistry.includes('fieldDefinitions'), '字段注册表必须使用统一生成的内置字段清单')
;['textarea', 'number', 'select', 'radio', 'checkbox', 'date', 'switch', 'file', 'reference', 'sub_form'].forEach((type) => {
  assert.ok(generatedFieldDefinitions.includes(`"name": "${type}"`), `表单运行时缺少字段类型线索: ${type}`)
})
assert.ok(formFieldRegistry.includes("'text'"), '文本字段的通用别名必须保留')

const guideExpectations = {
  'src/views/system/DevGuide.vue': ['UiDataSourceProvider', 'LIST_COLUMN', 'INTERFACE', 'FIELD_TEMPLATE', 'LIST_CELL', 'DemoRiskProgressCell', 'test:demo:real', 'SettingsSection'],
  'src/views/system/ListFieldExtensionGuide.vue': [
    'LIST_CELL',
    'UiDataSourceProvider',
    'PROJECT_CUSTOM_UI_LIST',
    'LIST_COLUMN',
    'FIELD_TEMPLATE',
    'DemoRiskProgressCell',
    'extData',
    'renderConfig',
    'supportedEntityCodes',
    'GET /api/entity-list-config/extension-options'
  ],
  'src/views/system/CustomListGuide.vue': ['packages/workflow-extensions/src/extensions', 'runtime', 'canAction', 'DemoProjectCardList', 'toolbarCapabilities'],
  'src/views/system/CustomFormGuide.vue': ['扩展清单', 'packages/workflow-extensions/src/extensions', 'create', 'approve', 'defineExpose', 'DemoProjectForm']
}
for (const [file, markers] of Object.entries(guideExpectations)) {
  const source = readFileSync(path.join(root, file), 'utf8')
  markers.forEach((marker) => {
    assert.ok(source.includes(marker), `${file} 缺少扩展说明: ${marker}`)
  })
}

const configurationArchitectureExpectations = {
  'src/components/ui-config/InterfaceExtensionEditorDialog.vue': [
    '一条扩展记录就是一个可调用接口',
    'REGISTERED_PROVIDER',
    'providerOperationCode',
    'inputSchema',
    'outputSchema',
    "extensionType: 'INTERFACE'"
  ],
  'src/data/user-manual/openIntegration.js': [
    '在 Flow 配置',
    'Application ID',
    'Client ID',
    'Client Secret',
    '来源 CIDR',
    '发布资源并选择实体',
    '接入授权只到实体',
    '接入方后端 · Java',
    'AES-256-GCM',
    '/api/open/v1/embed-account-resources',
    '/api/open/v1/embed-account-record-entry-options',
    '/api/open/v1/embed-account-launches',
    'React 示例',
    'Vue 示例',
    '原生 JavaScript 示例'
  ],
  'src/data/user-manual/openIntegrationExamples.js': [
    'FlowEmbed.mount',
    'targetOrigin',
    'closing?.destroy()',
    'CacheControl.noStore()',
    'requireLogin(user)',
    'access.authorize(user',
    'cipher.updateAAD'
  ],
  'src/data/user-manual/entity.js': [
    '稳定节点 ID',
    '节点拖拽',
    '右上角手柄',
    'expectedRevision',
    '409',
    'SECTION',
    'TAB_SET / TAB',
    'ACTION_SLOT',
    '最大嵌套深度 8 层',
    '/draft',
    '/diff',
    '/publish',
    '/runtime',
    '发布立即全局生效',
    'FORM_OPEN',
    'AFTER_LOAD',
    'BEFORE_SUBMIT',
    'DataScopePlan',
    'legacyProps',
    '配置迁移幂等与兼容',
    '未发布表单不能回退',
    '常用配置优先',
    '基础与布局、数据校验、联动与事件、子页面',
    '访问范围、选择行为、扩展渲染',
    '值与计算、事件与回填',
    '更多设置'
  ],
  'src/data/user-manual/process.js': [
    '节点配置页签与首屏原则',
    '点击节点打开属性抽屉',
    '点击画布空白处关闭面板',
    '常用、高级、流程动作',
    '基本配置',
    '按节点适用',
    '发布后迁移默认折叠'
  ],
  'src/views/system/DevGuide.vue': [
    '表单节点拖拽必须走平台递归拖拽容器',
    'expectedRevision',
    '409 Conflict',
    'serverRevision',
    'SECTION / GRID',
    'TAB_SET / TAB',
    '最大嵌套深度为 `8`',
    'UiDataSourceProvider',
    'DataScopePlan',
    'FORM_OPEN',
    'AFTER_LOAD',
    'BEFORE_SUBMIT',
    '/draft',
    '/diff',
    '/publish',
    '/releases',
    '/activate',
    'legacyProps',
    '迁移必须幂等',
    '临时回退旧配置',
    "group: 'common' | 'advanced'",
    'visibleWhen',
    '`order`',
    '`priority`',
    'SettingsSection',
    'defaultExpanded=false'
  ],
  'src/views/system/CustomListGuide.vue': [
    '稳定 `id`',
    'expectedRevision',
    'HTTP `409`',
    'LIST_QUERY',
    'LIST_COLUMN',
    'DataScopePlan',
    '/draft',
    '/diff',
    '/publish',
    '/releases',
    '/activate',
    '局部视觉或数据变化',
    '重复执行结果幂等',
    '临时回退旧配置'
  ],
  'src/views/system/CustomFormGuide.vue': [
    '稳定 `nodeId`',
    '设计器统一通过节点右上角手柄拖拽',
    'expectedRevision',
    'HTTP `409`',
    'SECTION、GRID、TAB_SET、TAB、COLLAPSE、TEXT、FIELD、SUB_FORM、REPEATER、ACTION_SLOT',
    '最大深度 8 层',
    '"type": "FIELD"',
    'FIELD 表单组件',
    'FORM_OPEN',
    'AFTER_LOAD',
    'BEFORE_SUBMIT',
    'DataScopePlan',
    '/draft',
    '/diff',
    '/publish',
    '/runtime',
    '事务提交后全局生效',
    'legacyProps',
    '幂等转换',
    '临时回退旧配置'
  ]
}
for (const [file, markers] of Object.entries(configurationArchitectureExpectations)) {
  const source = readFileSync(path.join(root, file), 'utf8')
  markers.forEach((marker) => {
    assert.ok(source.includes(marker), `${file} 缺少通用配置架构说明: ${marker}`)
  })
}

const retiredIntegrationManualMarkers = {
  'src/data/user-manual/openIntegration.js': [
    'process.definition.read',
    'process.instance.start',
    '/api/open/v1/process-',
    '允许流程',
    '输入契约',
    'Webhook',
    '集成 Secret',
    'INTEGRATION_CONNECTOR',
    'Connector',
    'scope=',
    'embed.launch'
  ],
  'src/data/user-manual/openIntegrationExamples.js': ['scope=', 'embed.launch'],
  'src/data/user-manual/entity.js': ['INTEGRATION_CONNECTOR', 'Connector']
}
for (const [file, markers] of Object.entries(retiredIntegrationManualMarkers)) {
  const source = readFileSync(path.join(root, file), 'utf8')
  markers.forEach((marker) => {
    assert.equal(
      source.includes(marker),
      false,
      `${file} 不应继续说明已退役的开放集成能力: ${marker}`
    )
  })
}

for (const file of [
  'src/views/system/DevGuide.vue',
  'src/views/system/CustomListGuide.vue',
  'src/views/system/CustomFormGuide.vue'
]) {
  const source = readFileSync(path.join(root, file), 'utf8')
  assert.equal(
    source.includes('INTEGRATION_CONNECTOR') || source.includes('IntegrationConnector'),
    false,
    `${file} 不应继续说明已退役的 Connector 数据源`
  )
}

const demoExpectations = {
  '../packages/workflow-extensions/src/extensions/examples/demo/forms/DemoProjectForm/DemoProjectForm.v1.extension.json': ['DemoProjectForm', 'COMPONENT'],
  '../packages/workflow-extensions/src/extensions/examples/demo/lists/DemoProjectCardList/DemoProjectCardList.v1.extension.json': ['DemoProjectCardList', 'COMPONENT'],
  '../packages/workflow-extensions/src/extensions/examples/demo/list-cells/DemoRiskProgressCell/DemoRiskProgressCell.v1.extension.json': ['DemoRiskProgressCell', 'COMPONENT'],
  '../packages/workflow-extensions/src/extensions/examples/demo/list-cells/DemoRiskProgressCell/pc/DemoRiskProgressCell.vue': ['warningAt', 'dangerAt', 'context'],
  '../packages/workflow-extensions/src/extensions/examples/demo/lists/DemoProjectCardList/pc/DemoProjectCardList.vue': ['runtime.canAction', 'toolbarCapabilities', 'sizeChange', 'pageChange'],
  '../packages/workflow-extensions/src/extensions/examples/demo/forms/DemoProjectForm/pc/DemoProjectForm.vue': ['isFieldReadonlyForMode', 'linkageState', 'defineExpose({ validate })'],
  'scripts/real-dynamic-extension-demo.mjs': ['createCustomList', 'progressWithCustomForm', 'completeDemoProcess']
}
for (const [file, markers] of Object.entries(demoExpectations)) {
  const source = readFileSync(path.join(root, file), 'utf8')
  markers.forEach((marker) => {
    assert.ok(source.includes(marker), `${file} 缺少 Demo 验证能力: ${marker}`)
  })
}

const extensionEntry = readFileSync(path.join(root, 'src/extensions/index.js'), 'utf8')
;[
  'registerApplicationExtensions',
  'getBundledExtensionManifest',
  'validateBundledExtensionManifest'
].forEach((marker) => {
  assert.ok(extensionEntry.includes(marker), `统一扩展入口缺少公共能力: ${marker}`)
})
const extensionManifest = readFileSync(path.join(root, 'src/extensions/manifest.js'), 'utf8')
;[
  'permissions',
  'deprecatedAt'
].forEach((marker) => {
  assert.ok((extensionManifest + readFileSync(path.join(root, 'src/extensions/core/catalog.js'), 'utf8')).includes(marker), `扩展治理清单缺少字段: ${marker}`)
})
assert.doesNotMatch(extensionManifest + readFileSync(path.join(root, 'src/extensions/core/catalog.js'), 'utf8'), /migrationSupported|migrateConfig/, '旧节点组件迁移钩子已删除，目录不能再声明第二套配置协议')
const extensionRegister = readFileSync(path.join(root, 'src/extensions/register.js'), 'utf8')
assert.ok(
  extensionRegister.includes('registerApplicationExtensions')
    && extensionRegister.includes('virtual:flow-extension-manifest')
    && readFileSync(path.join(root, 'src/extensions/core/installer.js'), 'utf8').includes('enableDemo'),
  '扩展启动入口必须集中控制演示扩展注册'
)
const mainSource = readFileSync(path.join(root, 'src/main.js'), 'utf8')
assert.ok(
  mainSource.includes('registerApplicationExtensions')
    && mainSource.includes('./extensions/register')
    && mainSource.includes('VITE_ENABLE_DEMO_EXTENSIONS'),
  '应用启动必须通过轻量注册入口启动，并由环境开关控制演示扩展'
)

const pagedEntityDataList = readFileSync(path.join(root, 'src/views/entity/EntityDataList.vue'), 'utf8')
;[
  'entityListRuntimeApi.query',
  'runtimeListKey',
  'runtimeScene',
  'total.value = Number(res?.total'
].forEach((marker) => {
  assert.ok(pagedEntityDataList.includes(marker), `实体数据列表缺少服务端分页能力: ${marker}`)
})
assert.doesNotMatch(
  pagedEntityDataList,
  /scene:\s*'PAGE',/,
  '实体数据列表不得用属性默认值覆盖路由传入的运行场景'
)
assert.ok(
  pagedEntityDataList.includes("(props.scene || route.query.scene as string || 'PAGE').toUpperCase()"),
  '实体数据列表应按显式属性、路由参数、PAGE 默认值的顺序解析运行场景'
)

const uiConfigPublishDialog = readFileSync(
  path.join(root, 'src/components/UiConfigPublishDialog.vue'),
  'utf8'
)
assert.ok(
  uiConfigPublishDialog.includes('expectedActiveReleaseId: preview.value.activeReleaseId')
    && uiConfigPublishDialog.includes('expectedDraftHash: preview.value.draftHash')
    && uiConfigPublishDialog.includes('全局')
    && !uiConfigPublishDialog.includes('HOTFIX')
    && !uiConfigPublishDialog.includes('rolloutScope')
    && !uiConfigPublishDialog.includes('impactToken:'),
  '表单发布应覆盖当前配置全局生效，并保留并发前置条件'
)
;[
  '提交热修复申请',
  '发布已批准热修复',
  '取消申请',
  'entity:ui-config:hotfix:review',
  'hotfixRequestId',
  'uiHotfixGovernanceApi',
  'form.reason',
  'form.ticketRef',
  'windowStart',
  'windowEnd'
].forEach((marker) => {
  assert.ok(
    !uiConfigPublishDialog.includes(marker),
    `热修复发布界面不得保留申请或独立复核阻断逻辑: ${marker}`
  )
})
assert.equal(
  existsSync(path.join(root, 'src/api/uiHotfixGovernance.js')),
  false,
  '热修复观察 API 已随数据库结构一并退役'
)
const uiConfigReleaseHistoryDialog = readFileSync(
  path.join(root, 'src/components/ui-config/UiConfigReleaseHistoryDialog.vue'),
  'utf8'
)
assert.ok(
  uiConfigReleaseHistoryDialog.includes('entityListConfigApi.getReleaseSummaries')
    && uiConfigReleaseHistoryDialog.includes('entityListConfigApi.activateRelease')
    && uiConfigReleaseHistoryDialog.includes('恢复为草稿')
    && !uiConfigReleaseHistoryDialog.includes('uiHotfixGovernanceApi')
    && !uiConfigReleaseHistoryDialog.includes('观察详情')
    && !uiConfigReleaseHistoryDialog.includes('撤回热修复'),
  '列表保留分页、历史激活及草稿恢复，删除热修复观察与撤回入口'
)
;['治理状态', '独立复核人', '关联工单'].forEach((marker) => {
  assert.ok(
    !uiConfigReleaseHistoryDialog.includes(marker),
    `发布历史不得展示热修复审核申请字段: ${marker}`
  )
})
assert.ok(
  !uiConfigPublishDialog.includes('所有通过发布校验的列表变更都可热修复'),
  '列表发布界面不得继续提供语义重复的热修复模式'
)
assert.doesNotMatch(
  uiConfigPublishDialog,
  /仅允许兼容修改/,
  '流程表单热修复界面不得继续声称只允许兼容修改'
)
;[
  'override-form',
  'canOverride',
  'entity:ui-config:hotfix:override',
  '已阻断'
].forEach((marker) => {
  assert.ok(
    !uiConfigPublishDialog.includes(marker),
    `热修复发布界面不得保留风险覆盖阻塞逻辑: ${marker}`
  )
})

const entityFormListSource = readFileSync(
  path.join(root, 'src/views/EntityFormList.vue'),
  'utf8'
)
assert.ok(
  entityFormListSource.includes('label="渲染方式"')
    && entityFormListSource.includes('capability-type="UI_FORM"')
    && !formDesigner.includes('handleFormRendererModeChange')
    && !formCustomRendererWorkspace.includes('ExtensionCapabilityPicker'),
  '渲染方式和组件选择必须统一在外层表单编辑面板维护'
)
assert.ok(
  formCustomRendererWorkspace.includes('默认布局保留 {{ inactiveNodeCount }} 个节点'),
  '自定义表单工作区应继续显示保留的默认布局节点'
)
;[
  [
    entityList,
    ['handleDesign(row)', "'设计'", 'handleRepublish(row)', '重新发布', 'handleListConfig(row)', '列表', 'handleForm(row)', '表单']
  ],
  [
    processListSource,
    ['handleDesign(row)', '设计', 'handleEdit(row)', '编辑', 'handlePublish(row)', '发布', 'handleDisable(row)', '禁用']
  ],
  [
    entityFormListSource,
    ['handleDesign(row)', '设计', 'handlePreview(row)', '预览', 'handleEdit(row)', '编辑', 'handleSetDefault(row)', '默认', 'handleCopy(row)', '复制', 'handleDataConfig(row)', '表单事件', 'handleDelete(row)', '删除']
  ]
].forEach(([source, markers]) => {
  // 次要操作可以折叠，但设计、发布等主要入口仍必须直接可用。
  const directActions = source.replace(/<el-dropdown(?:\s|>)[\s\S]*?<\/el-dropdown>/g, '')
  markers.forEach((marker) => {
    assert.ok(directActions.includes(marker), `操作列缺少直接操作或精简文案: ${marker}`)
  })
})

;[
  "settings: 'data-events'",
  "section: 'events'"
].forEach((marker) => {
  assert.ok(
    entityFormListSource.includes(marker),
    `表单列表数据配置入口缺少深链或摘要: ${marker}`
  )
})
assert.equal(
  entityFormListSource.includes('initConfig'),
  false,
  '表单列表不得保留旧 initConfig 编辑链路'
)
;[
  'openLinkedFormSettings',
  "route.query.settings",
  "route.query.section",
  "route.query.targetType",
  "route.query.targetKey",
  'eventBindingDialogRef.value?.openField',
  'eventBindingDialogRef.value?.openButton',
  'v-model:active-tab="activeFormSettingsTab"'
].forEach((marker) => {
  assert.ok(
    formDesigner.includes(marker),
    `表单设计器缺少数据配置深链处理: ${marker}`
  )
})
assert.ok(
  formSettingsDrawer.includes("'update:activeTab'")
    && formDesigner.includes("settingsTab === 'data-source' ? 'events' : settingsTab"),
  '表单设置抽屉必须将旧数据处理深链定位到表单事件页签'
)
assert.ok(
  formSettingsDrawer.includes('@changed="handleEventBindingsChanged"')
    && formDesigner.includes('onEventBindingsChanged: loadDiff'),
  '表单事件主编辑入口保存后必须立即刷新草稿与发布差异'
)
assert.ok(
  listDesigner.includes('openLinkedListEventBindings')
    && listDesigner.includes("route.query.events")
    && listDesigner.includes("route.query.targetType")
    && listDesigner.includes('eventBindingDialogRef.value?.openButton')
    && listDesigner.includes('openListEventBindings()'),
  '列表设计器必须消费历史事件配置深链'
)

const processManualSource = readFileSync(
  path.join(root, 'src/data/user-manual/process.js'),
  'utf8'
)
assert.ok(
  processManualSource.includes('当前发布配置')
    && processManualSource.includes('全局生效')
    && !processManualSource.includes('entity:ui-config:hotfix:rollback'),
  '流程手册应说明表单按稳定身份读取当前配置并全局生效'
)
assert.doesNotMatch(
  processManualSource,
  /申请人不能自审|独立复核|hotfixRequestId/,
  '流程手册不得保留表单热修复申请或独立复核说明'
)
assert.doesNotMatch(
  processManualSource,
  /BLOCKED 立即停止并改用 STANDARD/,
  '流程手册不得保留表单 BLOCKED 硬阻断说明'
)

const extensionManagementSource = readFileSync(
  path.join(root, 'src/views/system/ExtensionManagement.vue'),
  'utf8'
) + readFileSync(path.join(root, 'src/components/ui-config/ExtensionCatalogEditorDialog.vue'), 'utf8')
;[
  "path: '/dev/extensions'",
  "requiredPermissions: ['system:extension:list']"
].forEach((marker) => {
  assert.ok(
    routerSource.includes(marker),
    `扩展管理必须保留稳定路由并受权限控制: ${marker}`
  )
})
assert.ok(
  navigationMenuMigration.includes("`parent_id` = 'dev_guide_dir'")
    && navigationMenuMigration.includes("`id` = 'extension_management_menu_001'"),
  '扩展管理菜单必须归入定制开发'
)
;[
  'normalizeRouteType(route.query.type)',
  'searchExpanded',
  'table-toolbar',
  'extensionCatalogApi.manage',
  'personResolverApi.saveConfig',
  'localExtensionRows',
  'isPlatformBuiltInUiExtension',
  'InterfaceExtensionEditorDialog',
  'InterfaceExtensionTestDialog',
  'decorateInterface'
].forEach((marker) => {
  assert.ok(
    extensionManagementSource.includes(marker),
    `统一扩展管理页面缺少能力: ${marker}`
  )
})

const extensionPickerSource = readFileSync(
  path.join(root, 'src/components/ExtensionCapabilityPicker.vue'),
  'utf8'
)
;[
  'remote',
  'limit: keyword?.trim() ? 20 : 6',
  'sortRecentFirst',
  'extension_recent_',
  "props.capabilityType.startsWith('UI_')"
].forEach((marker) => {
  assert.ok(
    extensionPickerSource.includes(marker),
    `扩展配置选择器缺少按需加载能力: ${marker}`
  )
})

const realAcceptanceScripts = [
  'scripts/real-acceptance-preflight.mjs',
  'scripts/e2e-real-workflow.mjs',
  'scripts/real-ui-config-release.mjs',
  'scripts/real-workflow-config-closure.mjs',
  'scripts/real-workflow-node-forms.mjs',
  'scripts/real-workflow-closure.mjs',
  'scripts/real-flow-action-timing.mjs',
  'scripts/real-dynamic-extension-demo.mjs',
  'scripts/visual-acceptance-real.mjs'
]
realAcceptanceScripts.forEach((scriptFile) => {
  const source = readFileSync(path.join(root, scriptFile), 'utf8')
  assert.ok(
    source.includes('process.env.TEST_USERNAME')
      && source.includes('process.env.TEST_PASSWORD'),
    `真实验收脚本必须支持通过环境变量注入凭据: ${scriptFile}`
  )
  assert.doesNotMatch(
    source,
    /username:\s*['"]admin['"]\s*,\s*password:\s*['"]admin['"]/,
    `真实验收脚本不得在登录请求中写死 admin/admin: ${scriptFile}`
  )
  assert.doesNotMatch(
    source,
    /flowable:(?:assignee|candidateUsers)=["']admin["']/,
    `真实验收流程的办理人必须跟随注入的测试账号: ${scriptFile}`
  )
  assert.doesNotMatch(
    source,
    /\b(?:const|let|var)\s+process\b/,
    `真实验收脚本不得用 process 命名业务对象，以免遮蔽 Node.js process: ${scriptFile}`
  )
  assert.ok(
    !source.includes('/entity-flow-status/list/'),
    `真实验收脚本不得调用已移除的状态映射旧接口: ${scriptFile}`
  )
  assert.doesNotMatch(
    source,
    /api\(['"]PUT['"],\s*`\/process-entity-status-mappings\/process\/\$\{[^}]+\}`\s*,/,
    `真实验收脚本必须调用 POST /process-entity-status-mappings/process/{id}/update: ${scriptFile}`
  )
  assert.doesNotMatch(
    source,
    /api\(['"]PUT['"],\s*`\/entity\/\$\{[^}]+\}\/workflow-binding`\s*,/,
    `真实验收脚本必须调用 POST /entity/{id}/workflow-binding/update: ${scriptFile}`
  )
  ;['/flow-actions', '/flow-action-handlers', '/flow-action-executions'].forEach((endpoint) => {
    assert.equal(
      source.includes(endpoint),
      false,
      `真实验收脚本不得调用已移除的流程动作旧接口 ${endpoint}: ${scriptFile}`
    )
  })
})

const visualAcceptanceSource = readFileSync(
  path.join(root, 'scripts/visual-acceptance-real.mjs'),
  'utf8'
)
assert.ok(
  visualAcceptanceSource.includes("VISUAL_ENTITY_ID")
    && visualAcceptanceSource.includes("VISUAL_PROCESS_ID"),
  '真实视觉验收必须通过显式环境变量接收当轮受控夹具标识'
)
assert.doesNotMatch(
  visualAcceptanceSource,
  /project_nitiation|\/entity\/list\//,
  '真实视觉验收不得依赖已经删除的历史实体路由'
)
;[
  '`/entity/design/${fixture.entityId}`',
  '`/entity-list-config/${fixture.entityId}`',
  '`/entity-list/${fixture.entityCode}/${listKey}`',
  '`/entity-list-config/design/${fixture.listConfigId}`',
  '`/entity-form/list-by-entity/${fixture.entityId}`',
  '`/entity-form/design/${fixture.formId}?entityId=${fixture.entityId}`',
  '`/process/design/${fixture.processId}`'
].forEach((marker) => {
  assert.ok(
    visualAcceptanceSource.includes(marker),
    `真实视觉验收必须覆盖动态夹具页面: ${marker}`
  )
})

const dynamicExtensionRouteSource = readFileSync(
  path.join(root, 'scripts/real-dynamic-extension-demo.mjs'),
  'utf8'
)
assert.ok(
  dynamicExtensionRouteSource.includes('listRoute: `/entity-list/${entityCode}/${listKey}`'),
  '动态扩展验收证据必须记录带 listKey 的现行实体列表运行地址'
)
assert.doesNotMatch(
  dynamicExtensionRouteSource,
  /listRoute:\s*`\/entity\/list\//,
  '动态扩展验收不得再生成已经废弃的实体列表地址'
)

const packageSource = readFileSync(path.join(root, 'package.json'), 'utf8')
const nginxSource = readFileSync(path.join(root, '..', 'nginx.conf'), 'utf8')
assert.match(
  nginxSource,
  /location\s+\/oauth2\/\s*\{[\s\S]*?proxy_pass\s+http:\/\/\$\{SERVER_UPSTREAM\}\/oauth2\/;/,
  '生产 Web 入口必须代理 OAuth2 令牌端点'
)
;[
  '"test:acceptance:preflight"',
  '"test:acceptance:real"',
  'test:real-ui-config',
  'test:workflow:real',
  'test:workflow:config-real',
  'test:workflow:node-forms-real',
  'test:workflow:actions-real',
  'test:visual:real'
].forEach((marker) => {
  assert.ok(
    packageSource.includes(marker),
    `真实验收一键入口缺少步骤: ${marker}`
  )
})

const workflowConfigClosureSource = readFileSync(
  path.join(root, 'scripts/real-workflow-config-closure.mjs'),
  'utf8'
)
const workflowNodeFormsSource = readFileSync(
  path.join(root, 'scripts/real-workflow-node-forms.mjs'),
  'utf8'
)
const workflowActionTimingSource = readFileSync(
  path.join(root, 'scripts/real-flow-action-timing.mjs'),
  'utf8'
)
const dynamicExtensionDemoSource = readFileSync(
  path.join(root, 'scripts/real-dynamic-extension-demo.mjs'),
  'utf8'
)
;[
  "extensionType: 'FORM'",
  "extensionType: 'LIST'",
  'customComponentVersion: formExtension.version',
  'customComponentSnapshotVersion: formExtension.snapshotVersion',
  '`/entity-forms/${form.id}/publish`',
  '`/entity-list-config/${listConfig.id}/publish`',
  'viewConfig: {\n      search:'
].forEach((marker) => {
  assert.ok(
    dynamicExtensionDemoSource.includes(marker),
    `动态扩展真实验收必须登记版本并发布表单和列表: ${marker}`
  )
})
;[
  'prepareActionHandlers()',
  'restoreActionHandlers()',
  'handlerConfigBackups',
  'actionDefinitionId: definition.definitionId',
  "assert.deepEqual(restoreErrors, []"
].forEach((marker) => {
  assert.ok(
    workflowActionTimingSource.includes(marker),
    `流程动作真实验收必须按目录可见性准备并恢复测试处理器: ${marker}`
  )
})
;[
  'await publishForm(defaultForm',
  'await publishForm(formA',
  'await publishForm(formC',
  "assert.equal(published.status, 'ACTIVE'"
].forEach((marker) => {
  assert.ok(
    workflowNodeFormsSource.includes(marker),
    `节点表单真实验收必须先发布全部被引用表单: ${marker}`
  )
})
assert.ok(
  workflowNodeFormsSource.indexOf('await publishForm(formC')
    < workflowNodeFormsSource.indexOf('`/process/${workflowProcess.id}/publish`'),
  '节点表单真实验收必须在流程发布前完成全部表单发布'
)
;[
  'password: initialPassword',
  "'/auth/change-password'",
  'activateApprover('
].forEach((marker) => {
  assert.ok(
    workflowConfigClosureSource.includes(marker),
    `跨用户流程验收必须完成随机临时密码激活闭环: ${marker}`
  )
})
assert.doesNotMatch(
  workflowConfigClosureSource,
  /login\([^,]+,\s*['"]123456['"]\)/,
  '跨用户流程验收不得假设重置密码固定为 123456'
)
assert.doesNotMatch(
  workflowConfigClosureSource,
  /api\(['"]PUT['"],\s*`\/system\/user\/\$\{[^}]+\}\/reset-password`\)/,
  '重置用户密码接口仅支持 POST，真实验收脚本不得使用 PUT'
)
assert.doesNotMatch(
  workflowConfigClosureSource,
  /api\(['"]PUT['"],\s*`\/system\/role\/\$\{[^}]+\}\/menus`\s*,/,
  '保存角色菜单接口仅支持 POST，真实验收脚本不得使用 PUT'
)

console.log('page configuration audit passed')
