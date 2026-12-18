import { readFileSync } from 'node:fs'
import path from 'node:path'
import { parse as parseSfc } from '@vue/compiler-sfc'
import { baseParse, NodeTypes } from '@vue/compiler-dom'

const ROOT = process.cwd()

const source = (file, domain, area, patterns) => ({
  file,
  domain,
  area,
  patterns: patterns.map(pattern => new RegExp(pattern))
})

export const CONFIGURATION_SOURCES = Object.freeze([
  source('src/views/EntityList.vue', '实体配置', '实体基础与状态', [
    "^publishMigrationForm\\.confirmHighRiskSchemaChange$",
    '^formData\\.(entityName|entityCode|description|lifecycleMode)$',
    '^selectedProcessId$',
    '^row\\.(statusCategory|statusCode|statusName|description)$',
    '^publishMigrationForm\\.(versionDescription|markForExport|migrationTag)$'
  ]),
  source('src/views/EntityDesign.vue', '实体配置', '实体字段与数据权限', [
    '^codeRule\\.',
    '^cond\\.',
    '^entityData\\.',
    '^item\\.',
    '^permissionForm\\.',
    '^quickDictForm\\.',
    '^row\\.enabled$',
    '^selectedField\\.'
  ]),
  source('src/views/EntityDesign.vue', '实体配置', '数据权限模拟（验证输入，不发布）', [
    '^simulationUserId$'
  ]),
  source('src/views/EntityListConfigDesign.vue', '实体配置', '列表设计', [
    "^(row\\.width|scopeDefault\\.unboundPolicy|boundPolicyIds|viewConfig)$",
    '^configInfo\\.',
    '^editingColumnConfig\\.',
    '^editingDataSourceConfig$',
    '^editingField\\.',
    '^editingQueryConfig\\.',
    '^editingRenderConfig$',
    '^listQueryEditor\\.',
    '^fixedFilterRows$',
    '^row\\.(enabled|fieldCode|fieldName|isQuery|showInList)$',
    '^selectedListTemplateId$',
    '^(toolbarButtons|rowActionButtons)$',
    '^viewConfig\\.'
  ]),
  source('src/components/ListButtonConfigPanel.vue', '实体配置', '列表按钮', [
    "^row\\.compositionKey$",
    '^advancedButton\\.',
    '^openListForm\\.',
    '^row\\.(customHandler|customMode|enabled|key|label|perm|sort|type)$'
  ]),
  source('src/components/ActionRuleEditorPanel.vue', '实体配置', '按钮适用条件', [
    '^rule\\.disabledMessage$'
  ]),
  source('src/components/ActionRuleGroupEditor.vue', '实体配置', '按钮适用条件', [
    '^node\\.logic$',
    '^child\\.(type|relation|operator|value|field)$'
  ]),
  source('src/views/EntityFormList.vue', '实体配置', '表单定义', [
    "^(formRendererMode|copyFormData\\.(formName|formKey))$",
    '^form\\.'
  ]),
  source('src/views/EntityFormDesignByEntity.vue', '实体配置', '表单设计', [
    '^selectedComponentConfig$',
    '^selectedField\\.',
    '^viewConfig\\.customComponentProps$'
  ]),
  source('src/components/form-designer/FormDesignerSettingsDrawer.vue', '实体配置', '表单设置', [
    "^viewConfig$",
    '^form\\.',
    '^viewConfig\\.',
    '^formLabelPosition$'
  ]),
  source('src/components/form-designer/FormInputParameterEditor.vue', '实体配置', '子表单输入参数', [
    '^row\\.(name|code|type|required|defaultValue|description)$'
  ]),
  source('src/components/form-designer/FormNodeDataSettings.vue', '实体配置', '表单节点数据绑定', [
    "^selectedSubFormShowTitle$",
    '^selectedSubFormActionBar$',
    '^selectedField\\.',
    '^selectedParameterContract$',
    '^selectedSubListParameterContract$'
  ]),
  source('src/components/FormButtonConfigPanel.vue', '实体配置', '表单按钮', [
    '^advancedButton\\.',
    '^row\\.(enabled|key|label|modes|perm|placement|slotKey|sort)$'
  ]),
  source('src/components/form-designer/FormNodeValueLinkage.vue', '实体配置', '表单字段联动', [
    '^valueLinkageMode$',
    '^model\\.',
    '^row\\.'
  ]),
  source('src/components/EventConfigPanel.vue', '实体配置', '字段前端脚本事件', [
    '^drafts\\[item\\.name\\]\\.(mode|handlerKey|code)$'
  ]),
  source('src/components/ui-config/EntitySelectionMappingEditor.vue', '实体配置', '实体选择后回填', [
    '^row\\.(sourcePath|targetPath|overwrite|clearOnEmpty)$'
  ]),
  source('src/views/system/EntityVersionManagement.vue', '实体配置', '实体数据版本', [
    '^draft\\.(enabled|snapshotScope\\.|diffPolicy\\.)',
    '^triggerEditor\\.',
    '^scopeEditor\\.',
    '^condition\\.(fieldCode|operator|value)$',
    '^maxSizeMb$'
  ]),
  source('src/components/UiConfigPublishDialog.vue', '实体配置', '表单与列表发布', [
    '^form\\.(releaseMode|description)$'
  ]),
  source('src/views/ProcessList.vue', '流程配置', '流程定义与发布', [
    '^formData\\.',
    '^publishForm\\.'
  ]),
  source('src/components/NodeConfigPanel.vue', '流程配置', '流程节点', [
    '^advancedForm\\.',
    '^approvalForm\\.',
    '^assigneeForm\\.',
    '^basicForm\\.',
    '^callForm\\.',
    '^ccForm\\.',
    '^conditionForm\\.',
    '^conditionInterfaceForm\\.',
    '^formConfig\\.',
    '^manualForm\\.',
    '^option\\.',
    '^receiveForm\\.',
    '^restForm\\.',
    '^rule\\.',
    '^ruleForm\\.',
    '^sendForm\\.',
    '^serviceForm\\.',
    '^slaForm\\.',
    '^statusForm\\.',
    // 来源选择会转换并持久化 BPMN 节点类型，属于设计配置而非纯界面状态。
    '^subProcessSource$'
  ]),
  source('src/components/node-config/NodeSlaEditor.vue', '流程配置', '流程节点', ['^slaForm\\.']),
  source('src/components/FlowConditionGroupEditor.vue', '流程配置', '流程条件', [
    '^group\\.logic$',
    '^child\\.(property|operator|value)$'
  ]),
  source('src/components/FlowActionConfigPanel.vue', '流程配置', '流程动作', [
    '^editingAction\\.',
    '^param\\.',
    '^retryForm\\.maxRetries$',
    '^strategyConfig$',
    '^selectedTemplate$'
  ]),
  source('src/components/FlowActionHandlerConfigDialog.vue', '流程配置', '流程动作扩展定义', [
    '^row\\.(displayName|description|visibilityScope|entityCodes|enabled)$'
  ]),
  source('src/components/ui-config/EventBindingEditor.vue', '流程配置', '事件绑定', [
    '^editor\\.',
    '^step\\.(?!(clientPrevalidate|sideEffectFree)$)'
  ]),
  source('src/components/ui-config/EventBindingEditor.vue', '实体配置', '表单生命周期事件', [
    '^step\\.(clientPrevalidate|sideEffectFree)$'
  ]),
  source('src/views/process/TaskSlaPolicyManagement.vue', '流程配置', '任务 SLA', [
    '^form\\.',
    '^row\\.'
  ]),
  source('src/views/system/WorkCalendarManagement.vue', '流程配置', '工作日历', [
    '^form\\.',
    '^effectiveRange$',
    '^row\\.'
  ])
])

// 聚合组件的 v-model 已由子组件控件或结构化条目逐字段记录；预览输入不进入发布配置。
export const IGNORED_UI_BINDINGS = Object.freeze({
  'src/views/EntityList.vue': [
    '^queryParams\\.', '^dialogVisible$', '^bindDialogVisible$', '^statusDialogVisible$',
    '^historyDialogVisible$', '^versionDiffDialogVisible$', '^publishDiffDialogVisible$'
  ],
  'src/views/EntityDesign.vue': [
    '^activeDesignTab$', '^showSystemFields$', '^codeRuleVisible$', '^permissionVisible$', '^permissionEditVisible$',
    '^permissionSqlPreviewVisible$', '^permissionSqlPreview\\.sql$', '^quickDictVisible$', '^boundDictVisible$'
  ],
  'src/views/EntityListConfigDesign.vue': [
    '^activeConfigTab$', '^previewDialogVisible$', '^previewViewport$', '^previewQueryForm$',
    '^previewPageNum$', '^fieldConfigDialogVisible$', '^publishDialogVisible$',
    // 表头样式与默认排序设置弹窗的开关属于本地交互状态，不参与发布配置。
    '^headerStyleDialogVisible$', '^columnHeaderStyleDialogVisible$', '^defaultSortDialogVisible$'
  ],
  'src/components/ListButtonConfigPanel.vue': [
    '^advancedDialogVisible$', '^openListDialogVisible$', '^buttonEventDialogVisible$'
  ],
  'src/components/ActionRuleEditorPanel.vue': [
    "^expandedBranches$",
    '^(visiblePreset|enabledPreset)$'
  ],
  'src/views/EntityFormList.vue': [
    "^copyDialogVisible$",
    '^dialogVisible$', '^previewVisible$'
  ],
  'src/views/EntityFormDesignByEntity.vue': [
    "^regexTestValue$",
    '^fieldSearch$', '^propertyDrawerVisible$', '^activeNodeSettingsTab$',
    '^activeNodeInteractionTab$', '^showFormSettings$', '^showPreview$', '^previewMode$',
    '^showLinkageConfig$', '^showEventConfig$', '^showFormExtensionConfig$', '^publishDialogVisible$'
  ],
  'src/components/form-designer/FormDesignerSettingsDrawer.vue': [
    '^drawerVisible$', '^currentTab$', '^activeBehaviorTab$'
  ],
  'src/components/FormButtonConfigPanel.vue': [
    "^advancedRule$",
    '^activeMode$', '^advancedVisible$'
  ],
  'src/components/EventConfigPanel.vue': [
    '^dialogVisible$', '^activeTab$', '^showAddEvent$'
  ],
  'src/views/system/EntityVersionManagement.vue': [
    "^(enabledFilter|pageInfo\\.pageNum)$",
    '^keyword$', '^drawerVisible$', '^activeTab$',
    '^triggerDialogVisible$', '^scopeDialogVisible$', '^previewVisible$',
    '^previewRecordId$'
  ],
  // 此开关只筛选发布预览，既不写入草稿，也不改变实际发布内容。
  'src/components/UiConfigPublishDialog.vue': ['^showReviewOnly$'],
  'src/views/ProcessList.vue': [
    '^queryParams\\.', '^dialogVisible$', '^versionDialogVisible$', '^versionActionsVisible$',
    '^versionDetailVisible$', '^publishDialogVisible$'
  ],
  'src/components/NodeConfigPanel.vue': [
    "^(relativePositionSampleUserId|assigneeForm|slaForm)$",
    '^(groupTagDialogVisible|relativePositionDialogVisible)$',
    '^selectedStatusName$'
  ],
  'src/components/FlowActionConfigPanel.vue': [
    '^actionDialogVisible$'
  ],
  'src/components/FlowActionHandlerConfigDialog.vue': [
    '^visible$'
  ],
  'src/components/ui-config/EventBindingEditor.vue': [
    '^dialogVisible$'
  ],
  'src/views/process/TaskSlaPolicyManagement.vue': [
    '^dialogVisible$'
  ],
  'src/views/system/WorkCalendarManagement.vue': [
    '^dialogVisible$'
  ]
})

export const AUTHORITATIVE_ENUMS = Object.freeze([
  {
    domain: '实体配置',
    area: '实体字段类型',
    source: 'src/shared/entity-design/index.js',
    values: [
      ['STRING', '单行文本', '短文本、编号、名称'],
      ['TEXT', '多行文本', '备注、说明等长文本'],
      ['RICH_TEXT', '富文本', '需要格式、图片或链接的正文'],
      ['INTEGER', '整数', '人数、数量、序号'],
      ['DECIMAL', '小数', '金额、比例、计量值'],
      ['DATE', '日期', '只关心年月日的日期'],
      ['DATETIME', '日期时间', '需要精确到时间的业务时刻'],
      ['BOOLEAN', '布尔', '是/否、开启/关闭'],
      ['SELECT', '单选下拉', '从固定或字典选项中选一项'],
      ['MULTI_SELECT', '多选下拉', '从选项中选择多项'],
      ['RADIO', '单选按钮', '选项较少且需要平铺展示'],
      ['CHECKBOX', '复选框', '选项较少且允许多选'],
      ['FILE', '文件', '上传通用附件'],
      ['IMAGE', '图片', '上传并预览图片'],
      ['USER', '用户', '选择平台用户'],
      ['DEPT', '部门', '选择组织部门'],
      ['REFERENCE', '单选实体', '引用另一实体的一条记录，保存其 ID'],
      ['MULTI_REFERENCE', '多选实体', '引用另一实体的多条记录'],
      ['SUB_FORM', '子表单', '嵌入一条结构化子记录'],
      ['SUB_LIST', '子列表', '嵌入其他实体的已发布列表']
    ]
  },
  {
    domain: '实体配置',
    area: '表单节点类型',
    source: '../packages/workflow-core/src/shared/form-node-property-schema.js',
    values: [
      ['SECTION', '分组', '组织一组相关字段'],
      ['GRID', '栅格', '按列宽布局子节点'],
      ['TAB_SET', '页签组', '承载多个页签'],
      ['TAB', '页签', '切换显示一组内容'],
      ['COLLAPSE', '折叠面板', '按需展开低频内容'],
      ['TEXT', '说明文本', '显示只读提示或说明'],
      ['FIELD', '实体字段', '编辑或展示一个实体字段'],
      ['SUB_FORM', '子表单', '嵌入单条子表单'],
      ['REPEATER', '重复器', '编辑多条子表单数据'],
      ['ACTION_SLOT', '动作插槽', '承载当前表单的自定义动作按钮']
    ]
  },
  {
    domain: '流程配置',
    area: 'BPMN 节点类型',
    source: 'src/shared/process-config/index.js',
    values: [
      ['bpmn:UserTask', '用户任务', '需要人员办理、审批或填写表单'],
      ['bpmn:ServiceTask', '服务任务', '由 Java、表达式或受控 REST 服务自动执行'],
      ['bpmn:SendTask', '发送任务', '发送站内信、邮件等通知'],
      ['bpmn:ReceiveTask', '接收任务', '等待外部消息或超时'],
      ['bpmn:ManualTask', '人工任务', '记录线下人工工作，不由引擎自动校验完成条件'],
      ['bpmn:BusinessRuleTask', '业务规则任务', '调用决策表或规则服务'],
      ['bpmn:ScriptTask', '脚本任务', '当前产品禁用，避免执行任意脚本'],
      ['bpmn:CallActivity', '调用活动', '复用另一流程或子流程'],
      ['bpmn:SubProcess', '子流程', '在当前定义中组织局部流程'],
      ['bpmn:ExclusiveGateway', '排他网关', '多个条件分支中只走一条'],
      ['bpmn:ParallelGateway', '并行网关', '同时拆分或汇聚并行路径'],
      ['bpmn:InclusiveGateway', '包容网关', '允许命中多条条件分支'],
      ['bpmn:SequenceFlow', '顺序流', '连接节点并可承载条件'],
      ['bpmn:StartEvent', '开始事件', '流程实例入口'],
      ['bpmn:EndEvent', '结束事件', '流程实例出口']
    ]
  },
  {
    domain: '实体配置',
    area: '实体生命周期模式',
    source: 'src/views/EntityList.vue',
    values: [
      ['STANDALONE', '独立业务实体', '不绑定流程，适合基础资料、主数据或仅通过表单和列表维护的数据。'],
      ['WORKFLOW', '流程实体', '允许绑定一个流程定义，记录可发起流程并跟随流程状态变化。']
    ]
  },
  {
    domain: '实体配置',
    area: '实体状态分类',
    source: 'src/views/EntityList.vue',
    values: [
      ['NEW', '初始', '草稿或尚未进入处理阶段的数据。'],
      ['PROCESSING', '处理中', '流程运行中或业务正在处理的数据。'],
      ['COMPLETED', '已完成', '流程或业务处理已正常结束的数据。'],
      ['TERMINATED', '已终止', '流程被终止或业务被取消且不再继续的数据。'],
      ['WITHDRAWN', '已撤回', '由发起人撤回的流程数据。']
    ]
  },

  {
    domain: '实体配置',
    area: '数据权限规则效果',
    source: 'src/views/EntityDesign.vue',
    values: [
      ['ALLOW', '允许', '命中对象可访问规则计算出的数据范围。'],
      ['DENY', '拒绝', '命中对象从最终结果中排除规则计算出的数据范围。']
    ]
  },
  {
    domain: '实体配置',
    area: '数据权限条件逻辑',
    source: 'src/views/EntityDesign.vue',
    values: [
      ['OR', '满足任一', '用户命中任意一个适用对象条件即应用该规则。'],
      ['AND', '满足全部', '用户必须同时命中所有适用对象条件才应用该规则。']
    ]
  },
  {
    domain: '实体配置',
    area: '列表数据范围模式',
    source: 'src/views/EntityListConfigDesign.vue',
    values: [
      ['INHERIT', '仅使用本列表绑定的规则', '保留兼容字段编码；普通列表仅使用明确绑定的规则，未绑定允许规则时执行安全默认策略。']
    ]
  },
  {
    domain: '实体配置',
    area: '列表选择模式',
    source: 'src/views/EntityListConfigDesign.vue',
    values: [
      ['NONE', '不可选择', '普通列表不显示勾选框；工具栏按钮不会自动开启勾选，需要选择数据时由配置者手动调整选择模式。'],
      ['MULTIPLE', '可选择', '普通列表允许勾选多条记录，各按钮分别约束执行所需条数。']
    ]
  },
  {
    domain: '实体配置',
    area: '表单运行模式',
    source: '../packages/workflow-core/src/shared/form-actions.js',
    values: [
      ['create', '新增', '创建新记录，字段采用新增模式权限，默认有取消、重置和保存。'],
      ['edit', '编辑', '修改已有记录，字段采用编辑模式权限，默认有取消、重置和保存修改。'],
      ['view', '查看', '只读查看已有记录，默认只显示关闭。'],
      ['approve', '审批', '办理流程任务，字段采用审批模式权限并显示提交审批。']
    ]
  },
  {
    domain: '实体配置',
    area: '表单内置按钮',
    source: '../packages/workflow-core/src/shared/form-actions.js',
    values: [
      ['close', '关闭 / 取消', '新增和编辑时取消操作，查看和审批时关闭窗口。'],
      ['reset', '重置', '把新增或编辑表单恢复到本次打开或初始化后的值。'],
      ['save', '保存', '校验并保存记录，但不发起流程。'],
      ['saveAndStart', '保存并发起流程', '校验并保存后发起已发布且可启动的流程。'],
      ['submitApproval', '提交审批', '使用流程节点配置的审批结果和意见完成当前任务。']
    ]
  },
  {
    domain: '实体配置',
    area: '统一事件继承方式（非按钮目标）',
    source: 'src/components/ui-config/EventBindingEditor.vue',
    values: [
      ['INHERIT', '继承并追加', '保留上级自定义步骤，并按步骤位置合并当前事件链。'],
      ['REPLACE', '替换上级', '当前层自定义链替换上级自定义链；平台处理是否被替代由步骤策略决定。'],
      ['DISABLE', '禁用自定义', '清空截至当前层的自定义步骤；有平台默认动作的事件回到平台处理，下级精确目标仍可重新配置步骤。']
    ]
  },
  {
    domain: '实体配置',
    area: '表单按钮 BUTTON 目标继承方式',
    source: 'src/components/ui-config/EventBindingEditor.vue',
    values: [
      ['INHERIT', '继承并追加', '保留上级 FORM_BUTTON_CLICK 自定义步骤，并追加当前按钮步骤。'],
      ['REPLACE', '仅使用当前层', '清除上级自定义步骤，只使用当前 BUTTON 目标的步骤；不表示替代平台动作。需停用按钮时应关闭按钮的启用开关。']
    ]
  },
  {
    domain: '实体配置',
    area: '统一事件步骤位置（有平台默认动作）',
    source: 'src/components/ui-config/EventBindingEditor.vue',
    values: [
      ['BEFORE', '前置', '在平台默认处理前执行接口或字段映射。'],
      ['REPLACE', '替代平台处理', '用一个替代步骤取代平台默认处理；同一事件链最多保留一个。'],
      ['AFTER', '后置', '平台默认处理成功后再执行接口或字段映射。']
    ]
  },
  {
    domain: '实体配置',
    area: '表单自定义按钮处理阶段',
    source: 'src/components/ui-config/EventBindingEditor.vue',
    values: [
      ['BEFORE', '前置处理', '在表单按钮主处理前执行，用于校验、补充参数或转换输入。'],
      ['REPLACE', '主处理', 'FORM_BUTTON_CLICK 没有平台默认动作；REPLACE 在此表示无条件主处理，最终有效链必须恰好包含一个。'],
      ['AFTER', '后置处理', '在表单按钮主处理成功后执行，可读取主处理结果。']
    ]
  },
  {
    domain: '实体配置',
    area: '统一事件失败策略',
    source: 'src/components/ui-config/EventBindingEditor.vue',
    values: [
      ['STOP', '停止执行', '当前步骤失败后终止事件链并返回错误。'],
      ['CONTINUE', '记录后继续', '记录失败信息并继续后续步骤。'],
      ['EMPTY', '按空结果继续', '把失败步骤视为空结果，继续执行输出映射和后续步骤。']
    ]
  },
  {
    domain: '流程配置',
    area: '用户任务办理人来源',
    source: 'src/components/NodeConfigPanel.vue',
    values: [
      ['user', '固定人员', '分页选择办理人员。顺序办理按列表顺序创建任务。'],
      ['group', '用户组', '从用户组的启用成员中确定办理人，可按成员标签筛选。'],
      ['role', '角色', '使用持有所选角色的启用用户。'],
      ['entity_user_reference', '实体用户关系字段', '沿流程绑定实体的用户关系路径查找办理人。'],
      ['relative_position', '相对组织职务', '按组织查找规则取得所选职务的所有任职人。'],
      ['node_reference', '使用其他节点审批人', '按同一流程中被引用 UserTask 的审批人规则解析，不复制名单。'],
      ['interface', '接口动态', '调用已注册人员解析器计算办理人。顺序办理按接口返回顺序创建任务。']
    ]
  },
  {
    domain: '流程配置',
    area: '用户任务办理方式',
    source: 'src/components/NodeConfigPanel.vue',
    values: [
      ['CLAIM', '抢占', '默认方式。一人直接办理，多人共享一条任务。'],
      ['SEQUENTIAL', '顺序', '按固定人员列表或人员接口返回的顺序依次办理，全部通过后继续，任一人驳回即结束本节点。'],
      ['COUNTERSIGN', '会签', '每位办理人同时收到各自的任务，按通过率和等待规则判定结果。']
    ]
  },
  {
    domain: '流程配置',
    area: '服务任务实现方式',
    source: 'src/components/NodeConfigPanel.vue',
    values: [
      ['class', 'Java 类', 'Flowable 直接实例化并执行配置的 JavaDelegate 类。'],
      ['expression', '表达式', '执行受引擎支持的流程表达式。'],
      ['delegateExpression', 'Spring Bean', '通过受管理的 Spring Bean 表达式执行服务。'],
      ['rest', 'REST 接口', '由平台配置代理按 URL、方法、超时、重试和映射调用 HTTP 接口。']
    ]
  },
  {
    domain: '流程配置',
    area: '顺序流条件类型',
    source: 'src/components/NodeConfigPanel.vue',
    values: [
      ['', '无条件', '令牌到达时直接通过该连线；排他分支一般不应配置多条无条件线。'],
      ['expression', '表达式', '条件组生成表达式，计算为真时通过该连线。'],
      ['default', '默认流', '其他条件均未命中时使用；一个排他网关只能有一条默认流。']
    ]
  },
  {
    domain: '流程配置',
    area: '用户任务自动跳过方式',
    source: 'src/components/NodeConfigPanel.vue',
    values: [
      ['OFF', '不跳过', '用户任务正常创建待办并等待办理。'],
      ['ALWAYS', '始终跳过', '令牌到达用户任务后直接继续流转，不生成待办停留。'],
      ['CONDITIONAL', '满足条件时跳过', '表达式为 true 时跳过，为 false 时正常创建待办。'],
      ['INTERFACE', '由业务接口判断', '调用已注册的 AutoSkipDecisionProvider 判定：返回 true 时跳过且不创建待办，返回 false 时正常创建待办；接口异常会阻止本次流转并回滚。']
    ]
  },
  {
    domain: '流程配置',
    area: '知会触发时机',
    source: 'src/components/NodeConfigPanel.vue',
    values: [
      ['TASK_CREATE', '任务创建时', '用户任务创建后生成自动知会。'],
      ['TASK_COMPLETE', '任务完成时', '用户任务完成后生成自动知会。'],
      ['EXPLICIT', '执行到知会节点', '服务任务或发送任务执行时显式生成知会。']
    ]
  },
  {
    domain: '流程配置',
    area: '知会收件人规则',
    source: 'src/components/NodeConfigPanel.vue',
    values: [
      ['USER', '固定用户', '向明确选择的用户发送知会。'],
      ['ROLE', '角色成员', '向所选角色的当前成员发送知会。'],
      ['GROUP', '用户组成员', '向所选用户组的当前成员发送知会。'],
      ['DEPARTMENT', '组织 / 部门成员', '向所选组织或部门成员发送，可选择包含下级。'],
      ['STARTER', '流程发起人', '向当前流程实例发起人发送知会。'],
      ['CURRENT_ASSIGNEE', '当前办理人', '向触发时的当前任务办理人发送知会。'],
      ['HISTORY_APPROVERS', '历史办理人', '向当前流程已完成任务的历史办理人发送知会。'],
      ['ENTITY_FIELD', '实体字段用户', '从绑定实体的用户字段读取收件人。'],
      ['RESOLVER', '受控解析器', '调用已注册人员解析器按上下文计算收件人。']
    ]
  },
  {
    domain: '流程配置',
    area: '流程动作执行方式',
    source: 'src/components/FlowActionConfigPanel.vue',
    values: [
      ['IN_TRANSACTION', '事务内执行', '动作与当前流程操作处于同一事务，失败可按策略回滚。'],
      ['AFTER_COMMIT', '提交后执行', '主事务提交后异步执行，适合通知和外部接口。']
    ]
  },
  {
    domain: '流程配置',
    area: '流程动作失败策略',
    source: 'src/components/FlowActionConfigPanel.vue',
    values: [
      ['ROLLBACK', '失败回滚流程', '事务内动作失败时回滚当前流程操作。'],
      ['CONTINUE', '记录失败后继续', '事务内记录错误但不阻止流程继续。'],
      ['RETRY', '失败自动重试', '提交后动作按重试配置调度，超过次数进入失败记录。'],
      ['IGNORE', '记录失败后忽略', '提交后动作记录失败但不再自动重试。']
    ]
  },
  {
    domain: '实体配置',
    area: '数据版本变更入口',
    source: 'src/views/system/EntityVersionManagement.vue',
    values: [
      ['FORM', '表单', '表单新增或编辑产生的数据变更。'],
      ['LIST', '列表', '列表内置或自定义动作产生的数据变更。'],
      ['APPROVAL_TASK', '审批', '办理任务时产生的数据变更。'],
      ['PROCESS_RUNTIME', '流程运行态', '流程监听器或状态同步产生的数据变更。'],
      ['FLOW_ACTION', '流程动作', '流程动作处理器产生的数据变更。'],
      ['CUSTOM_INTERFACE', '自定义接口', '受管理业务接口产生的数据变更。'],
      ['BATCH', '批量', '批量处理产生的数据变更。'],
      ['IMPORT', '导入', '数据导入产生的变更。'],
      ['SCHEDULED_JOB', '定时任务', '定时作业产生的数据变更。'],
      ['MESSAGE_CONSUMER', '消息消费', '消息消费者产生的数据变更。'],
      ['SYSTEM_TASK', '系统任务', '系统内部任务产生的数据变更。']
    ]
  },
  {
    domain: '实体配置',
    area: '数据版本操作类型',
    source: 'src/views/system/EntityVersionManagement.vue',
    values: [
      ['CREATE', '新增', '新建记录时匹配场景。'],
      ['UPDATE', '修改', '更新已有记录时匹配场景。'],
      ['DELETE', '删除', '删除记录时匹配场景。'],
      ['STATUS_CHANGE', '状态变化', '实体状态发生变化时匹配场景。'],
      ['APPLY_CHANGE', '变更生效', '审批后的数据变更正式应用时匹配场景。'],
      ['UPSERT', '新增或修改', '无法预先区分新增和更新的幂等写入时匹配场景。']
    ]
  },
  {
    domain: '流程配置',
    area: 'SLA 时间口径',
    source: 'src/views/process/TaskSlaPolicyManagement.vue',
    values: [
      ['WORKING_TIME', '工作时间', '仅在解析到的工作日历时段内累计分钟。'],
      ['NATURAL_TIME', '自然时间', '连续累计自然分钟，不受工作日历和节假日影响。']
    ]
  },
  {
    domain: '流程配置',
    area: 'SLA 指标',
    source: 'src/views/process/TaskSlaPolicyManagement.vue',
    values: [
      ['RESPONSE', '首次响应', '以任务首次有效响应为达成点。'],
      ['COMPLETION', '办结', '以任务完成为达成点。']
    ]
  },
  {
    domain: '流程配置',
    area: 'SLA 升级触发点',
    source: 'src/views/process/TaskSlaPolicyManagement.vue',
    values: [
      ['BEFORE_DUE', '到期前', '在截止时间前按偏移分钟提前执行动作。'],
      ['AT_DUE', '到期时', '到达截止时间时执行动作。'],
      ['AFTER_DUE', '到期后', '超过截止时间后按偏移分钟执行动作。']
    ]
  },
  {
    domain: '流程配置',
    area: 'SLA 升级动作',
    source: 'src/views/process/TaskSlaPolicyManagement.vue',
    values: [
      ['NOTIFY', '提醒当前人', '向当前任务办理人发送提醒。'],
      ['NOTIFY_MANAGER', '提醒上级', '解析办理人上级并发送提醒。'],
      ['ADD_CC', '增加知会', '按接收人配置新增知会记录。'],
      ['TRANSFER', '自动转办', '按目标配置把任务转交给新办理人。'],
      ['ADD_SIGN', '自动加签', '按目标配置增加办理人。']
    ]
  },
  {
    domain: '流程配置',
    area: '工作日历作用域',
    source: 'src/views/system/WorkCalendarManagement.vue',
    values: [
      ['DEPARTMENT', '部门', '日历绑定到指定部门；解析时优先于组织绑定。'],
      ['ORGANIZATION', '组织', '日历绑定到指定组织，作为组织范围的工作时间。']
    ]
  }
])

export const KNOWN_LIMITATIONS = Object.freeze([
  {
    id: 'process.script-task.disabled',
    domain: '流程配置',
    area: 'BPMN 节点类型',
    setting: '脚本任务',
    location: '流程配置-流程-设计-节点工具栏',
    status: '当前不可配置',
    reason: '设计器明确禁用脚本任务，避免在流程定义中执行任意脚本。',
    recommendation: '使用受管理的服务任务、接口服务或流程动作扩展。'
  },
  {
    id: 'entity.system-entity.readonly',
    domain: '实体配置',
    area: '系统实体',
    setting: '写操作与动作插槽',
    location: '实体配置-系统实体-表单与列表',
    status: '按约定不可配置',
    reason: '系统实体只开放受信任的只读列表与查看能力。',
    recommendation: '业务写入请通过对应系统管理页面或受管理接口完成。'
  },
  {
    id: 'entity.permission.create-by',
    domain: '实体配置',
    area: '数据权限',
    setting: '创建人字段',
    location: '实体配置-实体-设计-数据权限',
    status: '历史问题已关闭',
    reason: '动态业务表及实体字段编码统一使用 create_by、update_by、create_time、update_time，不再保留旧审计别名。',
    recommendation: '使用数据库中的正式字段编码；旧配置需修改并重新发布。'
  },
  {
    id: 'process.auto-skip.runtime-arrival',
    domain: '流程配置',
    area: '节点自动跳过',
    setting: '原生跳过与存量兼容',
    location: '流程配置-流程-设计-用户任务属性-高级-自动跳过',
    status: '当前约定',
    reason: '新发布配置使用 Flowable 原生 skipExpression；运行时监听器只为存量实例兼容旧 skipNode 开关。',
    recommendation: '新配置使用三态自动跳过，并验证命中后不创建待办或写入当前节点审批结果。'
  },
  {
    id: 'process.start-event.node-form',
    domain: '流程配置',
    area: '节点办理表单',
    setting: '开始事件节点表单',
    location: '流程配置-流程-设计-开始事件属性',
    status: '当前不可配置',
    reason: '节点表单发布快照当前只覆盖用户任务，开始事件不提供办理表单配置入口。',
    recommendation: '通过实体新增入口的已发布默认表单采集发起数据，或由流程启动接口调用方提供业务数据。'
  },
  {
    id: 'entity.legacy-field-script-events',
    domain: '实体配置',
    area: '表单字段事件',
    setting: 'componentProps.events 脚本',
    location: '实体配置-表单-编辑-字段属性-事件',
    status: '前端执行，嵌入页面不支持',
    reason: '编辑器按组件声明的事件保存代码片段或固定版本处理函数；脚本在浏览器运行，不能代替服务端权限和数据校验。',
    recommendation: '可复用行为优先注册处理函数；简单回填使用提供的 setValue、setFieldValue 等能力，异步等待不得超过 5 秒。'
  }
])

const DEFAULT_LOCATION_BY_AREA = Object.freeze({
  '实体基础与状态': '实体配置-实体',
  '实体字段与数据权限': '实体配置-实体-设计',
  '数据权限模拟（验证输入，不发布）': '实体配置-实体-设计-数据权限-操作列模拟',
  '列表设计': '实体配置-列表-编辑',
  '列表按钮': '实体配置-列表-编辑-按钮配置',
  '列表按钮结构': '实体配置-列表-编辑-按钮配置',
  '按钮适用条件': '实体配置-列表或表单-按钮配置-适用条件',
  '表单定义': '实体配置-表单-编辑',
  '表单设计': '实体配置-表单-编辑-设计器',
  '表单设置': '实体配置-表单-编辑-表单设置',
  '表单节点结构化属性': '实体配置-表单-编辑-节点属性',
  '表单节点数据绑定': '实体配置-表单-编辑-节点属性-数据设置',
  '表单生命周期事件': '实体配置-表单-编辑-表单设置-表单事件-提交前处理',
  '表单按钮': '实体配置-表单-编辑-表单设置-按钮与操作',
  '表单操作栏结构': '实体配置-表单-编辑-表单设置-按钮与操作',
  '表单字段联动': '实体配置-表单-编辑-字段属性-联动与事件-值与计算',
  '表单字段校验': '实体配置-表单-编辑-字段属性-校验规则',
  '表单字段运行模式权限': '实体配置-表单-编辑-字段属性-模式权限',
  '字段前端脚本事件': '实体配置-表单-编辑-字段属性-事件',
  '实体选择后回填': '实体配置-表单-编辑-单选实体属性-选择后回填',
  '实体数据版本': '实体配置-数据版本',
  '表单与列表发布': '实体配置-表单或列表-编辑-发布',
  '流程定义与发布': '流程配置-流程',
  '流程节点': '流程配置-流程-设计-节点属性',
  '流程条件': '流程配置-流程-设计-连线条件',
  '审批选项': '流程配置-流程-设计-用户任务-审批设置',
  '流程动作': '流程配置-流程-设计-节点属性-流程动作',
  '流程动作扩展定义': '定制开发-扩展管理-流程动作处理器',
  '事件绑定': '流程配置-流程-设计-事件绑定',
  '任务 SLA': '系统管理-SLA管理-SLA策略',
  '工作日历': '系统管理-工作日历'
})

const locationRule = (file, pattern, location) => Object.freeze({
  file,
  pattern: new RegExp(pattern),
  location
})

const LOCATION_RULES = Object.freeze([
  locationRule('src/views/EntityList.vue', '^formData\\.', '实体配置-实体-新建/编辑'),
  locationRule('src/views/EntityList.vue', '^selectedProcessId$', '实体配置-实体-绑定流程'),
  locationRule('src/views/EntityList.vue', '^row\\.', '实体配置-实体-状态配置'),
  locationRule('src/views/EntityList.vue', '^publishMigrationForm\\.', '实体配置-实体-发布-发布与迁移'),

  locationRule('src/views/EntityDesign.vue', '^selectedField\\.(fieldName|helpText|fieldCode|fieldType|isRequired|isUnique|defaultValue|fieldLength|fieldPrecision)$', '实体配置-实体-设计-字段属性-基础信息'),
  locationRule('src/views/EntityDesign.vue', '^(selectedField\\.(dictType)|quickDictForm\\.)', '实体配置-实体-设计-字段属性-数据字典与选项'),
  locationRule('src/views/EntityDesign.vue', '^selectedField\\.(validateRules)$', '实体配置-实体-设计-字段属性-校验规则'),
  locationRule('src/views/EntityDesign.vue', '^selectedField\\.(relationType|childEntityId|childRefFieldCode|cascadeDelete)$', '实体配置-实体-设计-字段属性-子表单'),
  locationRule('src/views/EntityDesign.vue', '^item\\.', '实体配置-实体-设计-字段属性-文件上传'),
  locationRule('src/views/EntityDesign.vue', '^selectedField\\.(refEntityId|refFieldCode)$', '实体配置-实体-设计-字段属性-实体引用'),
  locationRule('src/views/EntityDesign.vue', '^codeRule\\.', '实体配置-实体-设计-编码规则'),
  locationRule('src/views/EntityDesign.vue', '^entityData\\.teamVisibility', '实体配置-实体-设计-团队可见性'),
  locationRule('src/views/EntityDesign.vue', '^(permissionForm\\.|cond\\.|row\\.enabled$)', '实体配置-实体-设计-数据权限-规则编辑'),

  locationRule('src/views/EntityDesign.vue', '^simulationUserId$', '实体配置-实体-设计-数据权限-操作列模拟'),
  locationRule('src/views/EntityListConfigDesign.vue', '^row\\.', '实体配置-列表-编辑-字段配置'),
  locationRule('src/views/EntityListConfigDesign.vue', '^viewConfig\\.search\\.', '实体配置-列表-编辑-列表设置-显示配置-查询区'),
  locationRule('src/views/EntityListConfigDesign.vue', '^viewConfig\\.(table|pagination)\\.', '实体配置-列表-编辑-列表设置-显示配置-表格'),
  locationRule('src/views/EntityListConfigDesign.vue', '^configInfo\\.(dataScopeMode|accessPermissionCode)', '实体配置-列表-编辑-列表设置-访问范围'),
  locationRule('src/views/EntityListConfigDesign.vue', '^configInfo\\.selection', '实体配置-列表-编辑-列表设置-选择行为'),
  locationRule('src/views/EntityListConfigDesign.vue', '^fixedFilterRows', '实体配置-列表-编辑-列表设置-访问范围'),
  locationRule('src/views/EntityListConfigDesign.vue', '^(configInfo\\.customComponent|viewConfig\\.customComponentProps)', '实体配置-列表-编辑-列表设置-扩展渲染'),
  locationRule('src/views/EntityListConfigDesign.vue', '^toolbarButtons$', '实体配置-列表-编辑-工具栏按钮'),
  locationRule('src/views/EntityListConfigDesign.vue', '^rowActionButtons$', '实体配置-列表-编辑-操作列按钮'),
  locationRule('src/views/EntityListConfigDesign.vue', '^(editingQueryConfig\\.|editingField\\.(queryType))', '实体配置-列表-编辑-字段高级配置-查询项'),
  locationRule('src/views/EntityListConfigDesign.vue', '^editingField\\.(width|align)$', '实体配置-列表-编辑-字段高级配置-列展示'),
  locationRule('src/views/EntityListConfigDesign.vue', '^editingColumnConfig\\.', '实体配置-列表-编辑-字段高级配置-列展示'),
  locationRule('src/views/EntityListConfigDesign.vue', '^(editingRenderConfig|editingField\\.renderComponent)', '实体配置-列表-编辑-字段高级配置-列展示'),
  locationRule('src/views/EntityListConfigDesign.vue', '^(editingDataSourceConfig|editingField\\.(dataSourceType|interfaceExtensionId))', '实体配置-列表-编辑-字段高级配置-取值方式'),
  locationRule('src/views/EntityListConfigDesign.vue', '^selectedListTemplateId$', '实体配置-列表-编辑-字段高级配置-模板初始化'),

  locationRule('src/components/ListButtonConfigPanel.vue', '^row\\.', '实体配置-列表-编辑-工具栏或操作列按钮'),
  locationRule('src/components/ListButtonConfigPanel.vue', '^advancedButton\\.(mappedFieldCode|hideWhenMapped)$', '实体配置-列表-编辑-操作列按钮-更多'),
  locationRule('src/components/ListButtonConfigPanel.vue', '^advancedButton\\.', '实体配置-列表-编辑-按钮配置-高级设置'),
  locationRule('src/components/ListButtonConfigPanel.vue', '^openListForm\\.', '实体配置-列表-编辑-按钮配置-打开实体列表'),

  locationRule('src/views/EntityFormList.vue', '^form\\.defaultColumnCount$', '实体配置-表单-新建或编辑'),
  locationRule('src/views/EntityFormList.vue', '^form\\.', '实体配置-表单-编辑'),

  locationRule('src/views/EntityFormDesignByEntity.vue', '^selectedField\\.(fieldLabel|helpText|helpTextMode|inheritedHelpText|componentType|placeholder|gridSpan|isRequired|isReadonly|isHidden)$', '实体配置-表单-编辑-字段属性-常用'),
  locationRule('src/views/EntityFormDesignByEntity.vue', '^(selectedComponentConfig|viewConfig\\.customComponentProps)$', '实体配置-表单-编辑-基础与布局-组件参数'),

  locationRule('src/components/form-designer/FormDesignerSettingsDrawer.vue', '^viewConfig\\.actionBar$', '实体配置-表单-编辑-表单设置-按钮与操作'),
  locationRule('src/components/form-designer/FormDesignerSettingsDrawer.vue', '^viewConfig\\.inputParameterSchema$', '实体配置-表单-编辑-表单设置-输入参数'),
  locationRule('src/components/form-designer/FormDesignerSettingsDrawer.vue', '^form\\.customComponent$', '实体配置-表单-编辑-表单设置-渲染与扩展'),
  locationRule('src/components/form-designer/FormDesignerSettingsDrawer.vue', '^(form\\.|viewConfig\\.labelWidth$|formLabelPosition$)', '实体配置-表单-编辑-表单设置-基本与布局'),
  locationRule('src/components/form-designer/FormInputParameterEditor.vue', '^row\\.', '实体配置-表单-编辑-表单设置-输入参数'),
  locationRule('src/components/form-designer/FormNodeDataSettings.vue', '^selectedParameterContract$', '实体配置-表单-编辑-字段属性-数据与关系-参数传递'),
  locationRule('src/components/form-designer/FormNodeDataSettings.vue', '^selectedSubFormActionBar$', '实体配置-表单-编辑-字段属性-子页面-内置按钮外观'),

  locationRule('src/views/system/EntityVersionManagement.vue', '^draft\\.enabled$', '实体配置-数据版本-策略设置'),
  locationRule('src/views/system/EntityVersionManagement.vue', '^triggerEditor\\.', '实体配置-数据版本-生成时机'),
  locationRule('src/views/system/EntityVersionManagement.vue', '^(draft\\.snapshotScope\\.|scopeEditor\\.|condition\\.|maxSizeMb$)', '实体配置-数据版本-固化范围'),
  locationRule('src/views/system/EntityVersionManagement.vue', '^draft\\.diffPolicy\\.', '实体配置-数据版本-比对规则'),
  locationRule('src/views/ProcessList.vue', '^formData\\.', '流程配置-流程-新建/编辑'),
  locationRule('src/views/ProcessList.vue', '^publishForm\\.', '流程配置-流程-发布'),

  locationRule('src/components/NodeConfigPanel.vue', '^statusForm\\.', '流程配置-流程-设计-连线属性-常用-实体状态'),
  locationRule('src/components/NodeConfigPanel.vue', '^formConfig\\.', '流程配置-流程-设计-节点属性-常用-基本配置'),
  locationRule('src/components/NodeConfigPanel.vue', '^(approvalForm\\.|option\\.)', '流程配置-流程-设计-用户任务属性-常用-审批设置'),
  locationRule('src/components/NodeConfigPanel.vue', '^(ccForm\\.|rule\\.)', '流程配置-流程-设计-节点属性-高级-知会配置'),
  locationRule('src/components/NodeConfigPanel.vue', '^assigneeForm\\.emptyAssigneeStrategy$', '流程配置-流程-设计-用户任务属性-高级-空办理人策略'),
  locationRule('src/components/NodeConfigPanel.vue', '^assigneeForm\\.nextApproverSelection$', '流程配置-流程-设计-用户任务属性-常用-审批人预览与改选'),
  locationRule('src/components/NodeConfigPanel.vue', '^assigneeForm\\.', '流程配置-流程-设计-用户任务属性-常用-办理人配置'),
  locationRule('src/components/NodeConfigPanel.vue', '^(serviceForm\\.|restForm\\.)', '流程配置-流程-设计-服务任务属性-常用-服务调用'),
  locationRule('src/components/NodeConfigPanel.vue', '^sendForm\\.', '流程配置-流程-设计-发送任务属性-常用-发送消息'),
  locationRule('src/components/NodeConfigPanel.vue', '^receiveForm\\.', '流程配置-流程-设计-接收任务属性-常用-接收消息'),
  locationRule('src/components/NodeConfigPanel.vue', '^manualForm\\.', '流程配置-流程-设计-人工任务属性-常用-线下任务'),
  locationRule('src/components/NodeConfigPanel.vue', '^ruleForm\\.', '流程配置-流程-设计-业务规则任务属性-常用-业务规则'),
  locationRule('src/components/NodeConfigPanel.vue', '^callForm\\.', '流程配置-流程-设计-调用活动属性-常用-调用流程'),
  locationRule('src/components/NodeConfigPanel.vue', '^subProcessSource$', '流程配置-流程-设计-子流程属性-常用-子流程来源'),
  locationRule('src/components/NodeConfigPanel.vue', '^conditionForm\\.', '流程配置-流程-设计-连线属性-常用-流转条件'),
  locationRule('src/components/NodeConfigPanel.vue', '^conditionInterfaceForm\\.', '流程配置-流程-设计-连线属性-常用-流转条件'),
  locationRule('src/components/NodeConfigPanel.vue', '^skipDecisionForm\\.', '流程配置-流程-设计-用户任务属性-高级-自动跳过'),
  locationRule('src/components/node-config/NodeSlaEditor.vue', '^slaForm\\.', '流程配置-流程-设计-用户任务属性-高级-任务 SLA'),
  locationRule('src/components/NodeConfigPanel.vue', '^advancedForm\\.(skipExpression|skipMode)$', '流程配置-流程-设计-用户任务属性-高级-自动跳过'),
  locationRule('src/components/NodeConfigPanel.vue', '^basicForm\\.', '流程配置-流程-设计-节点属性-常用-基本配置'),

  locationRule('src/components/FlowActionConfigPanel.vue', '.*', '流程配置-流程-设计-节点属性-流程动作-新增/编辑动作'),
  locationRule('src/components/ui-config/EventBindingEditor.vue', '^step\\.(clientPrevalidate|sideEffectFree)$', '实体配置-表单-编辑-表单设置-表单事件-提交前处理'),
  locationRule('src/components/ui-config/EventBindingEditor.vue', '.*', '流程配置-流程-设计-事件绑定-新增/编辑'),
  locationRule('src/views/process/TaskSlaPolicyManagement.vue', '^form\\.', '系统管理-SLA管理-SLA策略-新建/编辑策略'),
  locationRule('src/views/process/TaskSlaPolicyManagement.vue', '^row\\.', '系统管理-SLA管理-SLA策略-升级动作'),
  locationRule('src/views/system/WorkCalendarManagement.vue', '^form\\.|^effectiveRange$', '系统管理-工作日历-新建/编辑日历'),
  locationRule('src/views/system/WorkCalendarManagement.vue', '^row\\.(dayOfWeek|start|end)$', '系统管理-工作日历-每周工作时段'),
  locationRule('src/views/system/WorkCalendarManagement.vue', '^row\\.(date|type|name|periodText)$', '系统管理-工作日历-日期例外'),
  locationRule('src/views/system/WorkCalendarManagement.vue', '^row\\.(scopeType|scopeKey|priority|effectiveFrom|effectiveTo)$', '系统管理-工作日历-绑定范围')
])

export function configurationLocation({ domain, area, file, binding }) {
  const normalizedFile = String(file || '').split(':')[0]
  const matched = LOCATION_RULES.find(rule =>
    rule.file === normalizedFile && rule.pattern.test(binding)
  )
  return matched?.location
    || DEFAULT_LOCATION_BY_AREA[area]
    || `${domain}-${area}`
}

const ENUM_LOCATION_BY_AREA = Object.freeze({
  '实体字段类型': '实体配置-实体-设计-字段属性-基础信息-字段类型',
  '表单节点类型': '实体配置-表单-编辑-设计器-组件面板',
  'BPMN 节点类型': '流程配置-流程-设计-节点工具栏',
  '实体生命周期模式': '实体配置-实体-新建/编辑-实体类型',
  '实体状态分类': '实体配置-实体-状态配置',
  '团队可见性覆盖级别': '实体配置-实体-设计-团队可见性',
  '数据权限规则效果': '实体配置-实体-设计-数据权限-规则编辑',
  '数据权限条件逻辑': '实体配置-实体-设计-数据权限-规则编辑',
  '列表数据范围模式': '实体配置-列表-编辑-列表设置-访问范围',
  '列表选择模式': '实体配置-列表-编辑-列表设置-选择行为',
  '表单运行模式': '实体配置-表单-编辑-表单设置-按钮与操作',
  '表单内置按钮': '实体配置-表单-编辑-表单设置-按钮与操作',
  '表单与列表发布方式': '实体配置-表单或列表-编辑-发布',
  '统一事件继承方式（非按钮目标）': '实体配置或流程配置-对应设计器-事件绑定',
  '表单按钮 BUTTON 目标继承方式': '实体配置-表单-编辑-按钮与操作-事件绑定',
  '统一事件步骤位置（有平台默认动作）': '实体配置或流程配置-对应设计器-事件绑定-步骤配置',
  '表单自定义按钮处理阶段': '实体配置-表单-编辑-按钮与操作-事件绑定-步骤配置',
  '统一事件失败策略': '实体配置或流程配置-对应设计器-事件绑定-步骤配置',
  '用户任务办理人来源': '流程配置-流程-设计-用户任务属性-常用-办理人配置',
  '用户任务办理方式': '流程配置-流程-设计-用户任务属性-常用-办理人配置',
  '服务任务实现方式': '流程配置-流程-设计-服务任务属性-常用-服务调用',
  '顺序流条件类型': '流程配置-流程-设计-连线属性-常用-流转条件',
  '知会触发时机': '流程配置-流程-设计-节点属性-高级-知会配置',
  '知会收件人规则': '流程配置-流程-设计-节点属性-高级-知会配置',
  '用户任务自动跳过方式': '流程配置-流程-设计-用户任务属性-高级-自动跳过',
  '流程动作执行方式': '流程配置-流程-设计-节点属性-流程动作-新增/编辑动作',
  '流程动作失败策略': '流程配置-流程-设计-节点属性-流程动作-新增/编辑动作',
  '数据版本变更入口': '实体配置-数据版本-场景配置',
  '数据版本操作类型': '实体配置-数据版本-场景配置',
  'SLA 时间口径': '系统管理-SLA管理-SLA策略-新建/编辑策略',
  'SLA 指标': '系统管理-SLA管理-SLA策略-升级动作',
  'SLA 升级触发点': '系统管理-SLA管理-SLA策略-升级动作',
  'SLA 升级动作': '系统管理-SLA管理-SLA策略-升级动作',
  '工作日历作用域': '系统管理-工作日历-绑定范围'
})

export function configurationEnumLocation(group) {
  return ENUM_LOCATION_BY_AREA[group.area] || `${group.domain}-${group.area}`
}

const structured = ({
  id,
  domain,
  area,
  label,
  location,
  binding,
  meaning,
  configureWhen,
  skipWhen,
  example,
  expectedEffect,
  source,
  sourceToken,
  verification
}) => Object.freeze({
  id,
  domain,
  area,
  label,
  location: location
    || DEFAULT_LOCATION_BY_AREA[area]
    || configurationLocation({
      domain,
      area,
      file: source,
      binding
    }),
  binding,
  component: 'STRUCTURED',
  meaning,
  configureWhen,
  skipWhen,
  example,
  expectedEffect,
  source,
  sourceToken: sourceToken || binding.split('.').at(-1),
  verification
})

const formNodeProperty = (
  key,
  label,
  meaning,
  example,
  expectedEffect,
  nodeTypes = '适用节点'
) => structured({
  id: `structured-form-node-${key}`,
  domain: '实体配置',
  area: '表单节点结构化属性',
  label,
  binding: `formNode.${key}`,
  meaning,
  configureWhen: `${nodeTypes}需要调整“${label}”时配置。`,
  skipWhen: `沿用节点默认值，或当前节点类型不支持“${label}”时无需配置。`,
  example,
  expectedEffect,
  source: '../packages/workflow-core/src/shared/form-node-property-schema.js:51',
  sourceToken: key,
  verification: 'src/shared/__tests__/form-node-property-schema.spec.js'
})

export const STRUCTURED_CONFIGURATIONS = Object.freeze([
  ...[
    ['visibilityConditionConfig', '条件显示', '基础与布局', '条件成立时显示当前字段。'],
    ['disabledConditionConfig', '条件禁用', '基础与布局', '条件成立时禁用当前字段。'],
    ['requiredConditionConfig', '条件必填', '基础与布局', '条件成立且字段为空时阻止提交。']
  ].map(([key, label, tab, effect]) => structured({
    id: `structured-field-linkage-${key}`,
    domain: '实体配置',
    area: '表单字段联动',
    label,
    location: `实体配置-表单-编辑-字段属性-${tab}-条件状态`,
    binding: `linkageRules.${key}`,
    meaning: `配置控制字段“${label}”状态的条件组。`,
    configureWhen: '字段状态需要根据其他字段值动态变化时配置。',
    skipWhen: '字段状态固定或沿用默认状态时无需配置。',
    example: 'amount > 1000',
    expectedEffect: effect,
    source: 'src/shared/form-field-state-conditions.js:13',
    sourceToken: key,
    verification: 'src/shared/__tests__/form-field-state-conditions.spec.js'
  })),
  formNodeProperty('label', '节点标签', '设置分组、页签、字段或折叠面板的显示名称。', '基本信息', '画布、预览和运行时显示该标签。'),
  formNodeProperty('parentId', '父容器', '设置节点所属的容器或表单根节点。', 'section-basic', '节点移动到目标容器，并受节点层级规则校验。'),
  formNodeProperty('showPadding', '保留内边距', '控制父容器是否在内容与容器边缘之间保留默认留白。', false, '关闭后子节点贴合当前容器，减少多层嵌套产生的重复留白。', 'SECTION、GRID、TAB_SET、TAB、COLLAPSE、SUB_FORM、REPEATER'),
  formNodeProperty('showBorder', '显示边框线', '控制父容器是否绘制业务边框和内容分隔线。', false, '关闭后隐藏当前容器的业务线框，但设计器选中和拖拽提示仍然可见。', 'SECTION、GRID、TAB_SET、TAB、COLLAPSE、SUB_FORM、REPEATER'),
  formNodeProperty('gutter', '栅格列间距', '设置 GRID 子列之间的像素间距。', 16, '栅格内相邻子节点保持 16px 间距。', 'GRID'),
  formNodeProperty('defaultSpan', '栅格默认跨度', '设置拖入 GRID 的子节点默认占用 24 栅格中的列数。', 12, '新拖入节点默认占半行宽度。', 'GRID'),
  formNodeProperty('tabPosition', '页签位置', '设置 TAB_SET 的页签导航位置。', 'top', '页签导航显示在内容顶部。', 'TAB_SET'),
  formNodeProperty('defaultExpanded', '默认展开', '设置折叠面板首次渲染时是否展开。', true, '运行时首次打开表单时该面板展开。', 'COLLAPSE'),
  formNodeProperty('accordion', '手风琴模式', '设置同组折叠面板是否只允许展开一个。', true, '展开当前面板时收起同组其他面板。', 'COLLAPSE'),
  formNodeProperty('text', '说明内容', '设置 TEXT 节点展示的只读说明。', '请核对申请信息后提交', '运行时显示该说明，不提交为实体字段。', 'TEXT'),
  formNodeProperty('textStyle', '说明文本样式', '设置 TEXT 节点受控的字号、颜色或对齐参数。', '{"fontWeight":"bold"}', '说明内容按受支持样式展示。', 'TEXT'),
  formNodeProperty('componentProps', '组件参数', '保存字段组件或容器组件的结构化参数。', '{"clearable":true}', '运行时组件读取受支持参数，未知参数被忽略。', 'FIELD、SUB_FORM、REPEATER 或扩展节点'),
  formNodeProperty('dataSource', '节点扩展接口', '绑定字段选项、默认值、计算、加载后或提交前使用的扩展接口。', '{"usage":"FIELD_OPTIONS","extensionId":"10001"}', '运行时在对应阶段调用已发布扩展接口并应用映射。', 'FIELD、SUB_FORM、REPEATER'),
  formNodeProperty('events', '统一事件绑定', '保存字段或表单标准事件的受管理接口执行链。', '{"ENTITY_SELECTED":{"steps":[]}}', '事件发生时按发布快照执行条件、映射和失败策略。', 'FIELD'),

  ...[
    ['create.visible', '新增时显示', true, '新增表单显示该字段。'],
    ['create.editable', '新增时可编辑', true, '新增表单允许录入该字段。'],
    ['edit.visible', '编辑时显示', true, '编辑表单显示该字段。'],
    ['edit.editable', '编辑时可编辑', true, '编辑表单允许修改该字段。'],
    ['view.visible', '查看时显示', true, '查看表单显示该字段，但始终只读。'],
    ['approve.visible', '审批时显示', true, '审批办理表单显示该字段。'],
    ['approve.editable', '审批时可编辑', false, '审批时字段保持只读；节点强制只读仍具有更高优先级。']
  ].map(([pathValue, label, example, expectedEffect]) => structured({
    id: `structured-mode-access-${pathValue}`,
    domain: '实体配置',
    area: '表单字段运行模式权限',
    label,
    binding: `modeAccess.${pathValue}`,
    meaning: `控制字段在${label.replace('时', '模式')}的显示或编辑权限。`,
    configureWhen: '同一字段在新增、编辑、查看或审批中需要不同权限时配置。',
    skipWhen: '各模式沿用字段默认显示、只读状态时无需配置。',
    example,
    expectedEffect,
    source: 'src/views/EntityFormDesignByEntity.vue:494',
    sourceToken: 'modeAccess',
    verification: 'src/shared/__tests__/form-node-property-schema.spec.js；src/shared/__tests__/runtime-form-tabs.spec.js'
  })),

  ...[
    ['minLength', '最小长度', 2, '非空文本少于 2 个字符时校验失败。'],
    ['maxLength', '最大长度', 200, '非空文本超过 200 个字符时校验失败。'],
    ['min', '最小值', 0, '数值小于 0 时校验失败。'],
    ['max', '最大值', 1000000, '数值大于 1000000 时校验失败。'],
    ['format', '格式', 'EMAIL', '非空文本必须符合邮箱格式。']
  ].map(([key, label, example, expectedEffect]) => structured({
    id: `structured-form-validation-${key}`,
    domain: '实体配置',
    area: '表单字段校验',
    label,
    binding: `validation.${key}`,
    meaning: `设置字段的${label}结构化校验。`,
    configureWhen: `字段业务规则需要限制${label}时配置。`,
    skipWhen: `字段类型不支持该规则或不需要限制${label}时无需配置。`,
    example,
    expectedEffect,
    source: 'src/views/EntityFormDesignByEntity.vue:425',
    sourceToken: key,
    verification: 'src/shared/__tests__/entity-validation-rules.spec.js；src/shared/__tests__/form-node-property-schema.spec.js'
  })),

  structured({
    id: 'structured-approval-option-show-comment',
    domain: '流程配置',
    area: '审批选项',
    label: '显示备注',
    binding: 'approvalOption.showComment',
    meaning: '控制办理人选择该审批结果时是否展示审批备注输入框。',
    configureWhen: '该审批结果需要记录原因或意见时开启。',
    skipWhen: '结果不需要附加备注时关闭。',
    example: true,
    expectedEffect: '选择该结果时显示备注输入框。',
    source: 'src/components/NodeConfigPanel.vue:1155',
    sourceToken: 'showComment',
    verification: 'workflow-app 审批提交与节点配置测试'
  }),
  structured({
    id: 'structured-approval-option-remark-required',
    domain: '流程配置',
    area: '审批选项',
    label: '备注必填',
    binding: 'approvalOption.remarkRequired',
    meaning: '要求办理人选择该审批结果时必须填写审批备注。',
    configureWhen: '驳回、退回、终止等结果必须说明原因时开启。',
    skipWhen: '审批备注可选或该结果不展示备注时无需开启。',
    example: true,
    expectedEffect: '备注为空时提交审批会被前后端校验阻止。',
    source: 'src/components/NodeConfigPanel.vue:1168',
    sourceToken: 'remarkRequired',
    verification: 'workflow-app 审批提交与节点配置测试'
  }),

  ...[
    ['version', '操作栏版本', 1, '按版本 1 的兼容规则解析操作栏。'],
    ['builtInOverrides.*.enabled', '内置按钮启用覆盖', false, '对应内置按钮在允许模式中隐藏。'],
    ['builtInOverrides.*.labelByMode', '内置按钮分模式名称', '{"edit":"提交修改"}', '编辑模式显示“提交修改”，标准动作不改变。'],
    ['builtInOverrides.*.sort', '内置按钮顺序', 35, '按钮在底部操作栏按顺序值排列。'],
    ['builtInOverrides.*.buttonType', '内置按钮样式', 'primary', '只改变按钮视觉层级，不改变权限和动作语义。'],
    ['builtInOverrides.*.enabledModes', '内置按钮适用模式', '["edit"]', '按钮只在内置允许范围与配置模式交集内显示。'],
    ['builtInOverrides.*.availabilityRule', '内置按钮显示与启用条件', '{"version":2,"visibleWhen":{"type":"RELATION","relation":"CURRENT_USER_IS_CREATOR"},"enabledWhen":null}', '服务端先校验显示条件，再校验启用条件。'],
    ['customButtons[].buttonAppearance', '自定义按钮外观', 'ROUND', '四种外观互斥；运行时仅启用对应的 Element Plus plain、round 或 circle 属性。'],
    ['customButtons[].availabilityRule', '自定义按钮显示与启用条件', '{"version":2,"visibleWhen":null,"enabledWhen":{"type":"STATUS_CODE","operator":"EQ","value":"DRAFT"},"disabledMessage":"仅草稿可操作"}', '显示条件不满足时隐藏，启用条件不满足时禁用并给出原因。'],
    ['customButtons[].eventBinding', '自定义按钮事件绑定', '{"eventCode":"FORM_BUTTON_CLICK"}', '点击时按前置处理、唯一且无条件的主处理（底层 REPLACE）、后置处理执行受管理的无副作用 READ 链；自定义按钮没有平台默认动作。']
  ].map(([binding, label, example, expectedEffect], index) => structured({
    id: `structured-action-bar-${index}`,
    domain: '实体配置',
    area: '表单操作栏结构',
    label,
    location: binding === 'customButtons[].availabilityRule'
      ? '实体配置-表单-编辑-表单设置-按钮与操作-自定义按钮-更多设置-显示与启用条件'
      : binding === 'customButtons[].buttonAppearance'
        ? '实体配置-表单-编辑-表单设置-按钮与操作-自定义按钮-更多设置-基础设置'
        : undefined,
    binding: `actionBar.${binding}`,
    meaning: `配置${label}。`,
    configureWhen: `平台默认按钮不能满足当前表单的${label}需求时配置。`,
    skipWhen: '平台默认约定已经满足业务时删除覆盖，自动恢复默认。',
    example,
    expectedEffect,
    source: binding.includes('eventBinding')
      ? 'src/components/ui-config/EventBindingEditor.vue:370'
      : '../packages/workflow-core/src/shared/form-actions.js:1',
    sourceToken: binding.includes('eventBinding') ? 'FORM_BUTTON_CLICK' : binding.split('.').at(-1).replace('[]', ''),
    verification: 'src/shared/__tests__/form-actions.spec.js'
  })),

  ...[
    ['orderKey', '列表按钮稳定顺序键', 3000000, '并发插入或拖拽后仍保持稳定排序。'],
    ['templateVersion', '列表按钮模板版本', 2, '运行时使用锁定的模板版本。'],
    ['localOverridesDocument', '列表按钮模板本地覆盖', '{"buttonLabel":"导出明细"}', '只覆盖允许的模板字段，未覆盖项继续继承模板快照。'],
    ['actionParams', '列表按钮动作参数', '{"targetListKey":"project_picker"}', '内置或打开列表动作按结构化参数执行。'],
    ['availabilityRule', '列表按钮显示与启用条件', '{"version":2,"visibleWhen":{"type":"STATUS_CODE","operator":"EQ","value":"DRAFT"},"enabledWhen":null}', '服务端按显示优先、启用其次的顺序重新校验按钮。']
  ].map(([key, label, example, expectedEffect]) => structured({
    id: `structured-list-action-${key}`,
    domain: '实体配置',
    area: '列表按钮结构',
    label,
    binding: `listAction.${key}`,
    meaning: `配置${label}。`,
    configureWhen: `列表按钮需要${label}能力时配置。`,
    skipWhen: '普通内置按钮且无对应扩展需求时无需配置。',
    example,
    expectedEffect,
    source: 'src/shared/list-config-design.js:48',
    sourceToken: key,
    verification: 'src/shared/__tests__/list-config-design.spec.js'
  })),

  // 列表默认排序为有序数组，设计器按行编辑；缺省或为空时沿用平台创建时间倒序。
  structured({
    id: 'structured-list-default-sorts',
    domain: '实体配置',
    area: '列表设置',
    label: '默认排序',
    location: '实体配置-列表-编辑-列表设置-显示配置-默认排序-设置弹窗',
    binding: 'viewConfig.table.defaultSorts',
    meaning: '按优先级配置列表首屏的多列默认排序，每项包含实体字段和 ASC/DESC 方向，最多 3 项且字段不重复。',
    configureWhen: '列表需要按业务字段而非创建时间默认展示，或需要多个字段决定同值顺序时配置。',
    skipWhen: '沿用平台默认的创建时间倒序和主键倒序时无需配置。',
    example: '[{"field":"priority","direction":"DESC"},{"field":"created_at","direction":"ASC"}]',
    expectedEffect: '首屏、翻页和查询在 SQL 分页前按配置顺序排序；用户点击表头临时按单列排序，取消后恢复该默认顺序；导出批次沿用第一项排序键。',
    source: 'src/views/EntityListConfigDesign.vue:1030',
    sourceToken: 'defaultSorts',
    verification: 'src/shared/__tests__/list-default-sort.spec.js；workflow-entity EntityDataListSortTest / EntityDataSqlProviderPageSortTest'
  })
])

const KEY_GUIDANCE = Object.freeze({
  enabled: ['启用或停用该项配置。', true, '开启后该配置参与运行；关闭后保留内容但不执行。'],
  description: ['补充面向设计和运维人员的说明。', '采购申请流程', '说明会随定义保存，用于识别用途，不直接改变业务计算。'],
  status: ['控制定义当前是否可使用。', 'ENABLED', '只有满足状态约束的定义会进入相应设计或运行入口。'],
  entityName: ['设置业务实体的显示名称。', '采购申请', '实体目录、设计器和运行页面显示该名称。'],
  entityCode: ['设置实体稳定编码。', 'purchase_request', '编码用于表名、接口、权限和跨配置引用，创建后通常不可修改。'],
  lifecycleMode: ['选择实体独立使用还是跟随流程生命周期。', 'WORKFLOW', '流程型实体可绑定流程并展示流程运行信息；独立实体不要求流程实例。'],
  fieldName: ['设置字段面向用户的中文名称。', '申请金额', '表单、列表和配置选择器默认显示该名称。'],
  fieldCode: ['设置字段稳定编码。', 'apply_amount', '编码作为数据库列、表达式路径、映射和接口字段名。'],
  fieldType: ['选择字段的数据语义和基础控件能力。', 'DECIMAL', '决定存储类型、可选组件、校验能力和运行时值类型。'],
  fieldLength: ['限制文本或数据库列的最大长度。', 200, '发布建表或变更时应用长度约束，超长输入会被校验或数据库拒绝。'],
  fieldPrecision: ['设置小数字段的小数位数。', 2, '小数保存和展示按该精度处理。'],
  isRequired: ['要求字段必须有值。', true, '表单提交和服务端写入校验会阻止空值。'],
  isUnique: ['要求字段值在实体内唯一。', true, '重复值写入时会被唯一性约束拒绝。'],
  defaultValue: ['设置新建记录或字段初始化时的默认值。', 'DRAFT', '字段尚未填写时使用该值；已有值不会被默认值覆盖。'],
  placeholder: ['设置控件未填写时的提示文案。', '请输入申请金额', '只改变输入提示，不作为实际提交值。'],
  helpText: ['设置字段级的说明文案，供该字段所在的表单继承。', '金额为含税价，单位：元', '保存在实体字段上，表单未单独设置时继承；只影响标签问号提示，不参与提交和校验。'],
  helpTextMode: ['选择表单节点使用哪份说明：继承字段说明、自定义或本表单不显示。', 'INHERIT', '只影响当前表单的展示；继承与不显示都不保存节点文本。'],
  validateRules: ['配置字段长度、范围或格式校验。', '{"min":0,"max":1000000}', '运行时录入与提交按规则校验，不兼容字段类型的规则会被清理。'],
  dictType: ['绑定平台字典类型。', 'request_status', '选项从该字典加载，字典调整后运行时按发布策略展示。'],
  refEntityId: ['选择被引用的实体。', 'project', '实体选择控件从目标实体读取记录，并保存选中记录 ID。'],
  refFieldCode: ['指定引用记录用于显示的字段。', 'project_name', '选择器和只读展示使用该字段作为名称，真实引用值仍为记录 ID。'],
  relationType: ['设置父子或引用关系语义。', 'MANY_TO_ONE', '影响关系保存、反向查询和级联行为。'],
  cascadeDelete: ['控制删除主记录时是否级联删除明细。', false, '开启后主记录删除会连带处理子记录，需谨慎使用。'],
  accessPermissionCode: ['设置进入列表所需的权限码。', 'entity:purchase:list', '无此权限的用户不能访问该列表。'],
  dataScopeMode: ['保留列表数据范围的兼容编码，界面固定为本列表规则模式。', 'INHERIT', '数据可见性由本列表绑定和未绑定时的默认策略决定，不继承实体默认范围。'],
  fixedFilterRows: ['选择字段、比较方式和值来配置固定过滤条件，多条条件必须同时满足。', '未添加条件', '不附加条件不等于授予权限；保存并发布后生效，用户筛选和自定义查询不能放宽范围。'],
  fixedFilterConfig: ['访问范围中始终生效的固定过滤约束，与数据权限取交集。', '{"status":"RUNNING","status_op":"EQ"}', '{} 不附加条件；省略 _op 按 EQ；用户筛选和自定义查询不能放宽范围，发布后生效。'],
  selectionMode: ['设置列表是否作为单选或多选选择器。', 'SINGLE', '运行时进入选择场景，并按所选模式返回记录。'],
  selectionRequirement: ['设置自定义工具栏按钮执行前的选择要求。', 'SINGLE', 'NONE 不限制勾选数量，SINGLE 必须恰好一条，AT_LEAST_ONE 必须至少一条；在更多设置中配置。'],
  selectionValueField: ['指定选择器主返回值字段。', 'id', '确认选择后以该字段作为引用主值。'],
  selectionReturnMappingsText: ['通过“来源字段、返回名称”配置附加返回字段，无需编辑 JSON。', '[{"sourceField":"data.project_name","targetField":"projectName"}]', '确认选择后，每条记录的 selectionData.projectName 带回项目名称；表单回填需另行配置。'],
  queryInterfaceExtensionId: ['历史查询接口槽位，仅用于旧版本兼容。', 'extension-list-project', '新配置统一使用 LIST_LOAD 的替代平台处理步骤。'],
  customComponent: ['绑定已注册的自定义组件。', 'ProjectSummaryForm', '运行时改用注册组件渲染；未注册组件会被阻止或回退。'],
  customComponentProps: ['传递给已注册自定义组件的受控参数。', '{"compact":true}', '组件按参数调整展示，参数本身不允许注入脚本。'],
  pageSize: ['设置列表首次加载的每页记录数。', 20, '分页默认按该数量查询，用户仍可在允许范围内切换。'],
  formName: ['设置表单显示名称。', '采购申请编辑表单', '设计器、流程节点和运行时标题使用该名称。'],
  formKey: ['设置表单稳定标识。', 'purchase_request_edit', '发布、流程引用和接口按此标识识别表单。'],
  layoutType: ['设置表单整体布局方式。', 'GRID', '运行时按对应布局组织字段和容器。'],
  labelWidth: ['设置表单字段标签宽度。', 120, '统一调整标签与输入控件的对齐空间。'],
  componentType: ['选择字段运行时控件。', 'InputNumber', '字段按该组件渲染，并受字段类型兼容策略限制。'],
  gridSpan: ['设置节点在 24 栅格中的占用列宽。', 12, '值为 12 时一行显示两个同宽字段。'],
  sourcePath: ['指定被选实体中的来源字段路径。', 'project_manager_id', '选择记录后从该路径读取回填值。'],
  targetPath: ['指定当前表单接收回填值的字段路径。', 'manager_id', '回填结果写入该表单字段。'],
  overwrite: ['设置目标已有值时的覆盖策略。', 'IF_EMPTY', '仅空值、始终覆盖或确认后覆盖按所选策略执行。'],
  clearOnEmpty: ['设置来源为空或清除选择时是否清空目标字段。', true, '开启后来源无值时同步清空目标；关闭则保留原值。'],
  processName: ['设置流程显示名称。', '采购申请审批', '流程目录、待办和运行轨迹显示该名称。'],
  processKey: ['设置流程稳定标识。', 'purchase_request_approval', '流程部署、启动和版本识别使用该键。'],
  category: ['设置流程分类。', '采购管理', '流程列表可按分类查询和组织。'],
  versionDescription: ['描述本次发布变更。', '增加财务复核节点', '版本历史记录该说明，便于审计和回滚判断。'],
  markForExport: ['标记版本是否纳入迁移导出。', true, '开启后版本可进入配置迁移包候选范围。'],
  migrationTag: ['设置跨环境迁移批次标签。', 'REL-20260801-001', '导入导出和审计可按该标签关联同一发布批次。'],
  assigneeType: ['选择任务办理人的解析方式。', 'role', '节点进入时按选定的人员来源确定可办理人员。'],
  resolverCode: ['选择已注册的受管理解析器。', 'projectManagerResolver', '运行时调用该解析器计算人员、目标记录或通知对象。'],
  completionCondition: ['设置多实例任务完成条件。', '${nrOfCompletedInstances/nrOfInstances >= 0.5}', '满足表达式后结束剩余多实例任务。'],
  implementationType: ['选择服务任务的受控实现方式。', 'delegateExpression', '决定引擎调用 Java 类、表达式或 REST 配置。'],
  url: ['设置受控 REST 服务地址。', '/api/integration/check-budget', '服务任务执行时请求该地址；仍受服务端安全策略限制。'],
  method: ['设置 HTTP 请求方法。', 'POST', 'REST 服务任务使用该方法发送请求。'],
  timeout: ['设置等待或请求超时时间。', 30, '超过该时长后按超时或错误策略处理。'],
  retryCount: ['设置自动重试次数。', 3, '调用失败后最多按该次数重试。'],
  errorHandling: ['设置 REST 调用失败后的处理方式。', 'FAIL', '决定抛错终止、继续或转为受控空结果。'],
  calledElement: ['指定被调用流程的流程键。', 'finance_review', '运行到调用活动时启动对应流程定义。'],
  conditionExpression: ['设置节点状态变更或流转条件表达式。', '${amount > 10000}', '仅表达式为真时应用对应状态或路径。'],
  entityFormBindingMode: ['选择用户任务使用实体默认表单还是指定实体表单。', 'DEFAULT', 'DEFAULT 在应用时按 isDefault 解析当前默认表单，SPECIFIC 使用所选表单；两种方式都写入明确表单 ID，流程发布时再校验 ACTIVE release。'],
  entityFormId: ['选择用户任务办理表单；默认选项代表应用当前实体默认表单。', '__DEFAULT__', '应用后写入 entityFormBindingMode 和解析出的实体表单 ID；未设置默认表单时阻止应用，表单未发布时由流程发布校验拒绝。'],
  isReadonly: ['强制节点表单整体只读。', true, '开启后覆盖字段级审批可编辑设置。'],
  commentLabel: ['设置审批意见输入框名称。', '审批意见', '审批弹窗使用该名称提示办理人填写意见。'],
  showComment: ['控制某审批结果是否展示备注框。', true, '选择该结果时显示审批备注输入。'],
  remarkRequired: ['控制审批结果的备注是否必填。', true, '未填写备注时不能提交该审批结果。'],
  timings: ['设置知会发送时机。', '["TASK_COMPLETE"]', '运行时在命中的节点时机生成知会。'],
  channels: ['设置知会渠道。', '["IN_APP","EMAIL"]', '通知通过选中的渠道发送。'],
  includeOperator: ['设置是否把当前办理人加入知会对象。', true, '开启后即使规则未命中，当前办理人也会收到知会。'],
  allowManualCc: ['控制任务办理人能否临时添加知会对象。', false, '关闭后运行时不接受人工知会，只执行节点预配置规则。'],
  skipExpression: ['设置节点自动跳过表达式。', '${skipFinance == true}', '表达式为真时引擎不创建当前节点待办并直接继续流转。'],
  skipMode: ['选择用户任务是否跳过及其判断方式。', 'CONDITIONAL', '不跳过时正常创建待办；始终跳过或条件成立时直接继续流转。'],
  policyCode: ['绑定已发布的任务 SLA 策略。', 'STANDARD_APPROVAL', '任务按策略计算响应、完成时限和升级动作。'],
  calendarSource: ['选择 SLA 使用的工作日历来源。', 'PROCESS', '时限计算从系统、流程、节点或业务字段解析日历。'],
  triggerTiming: ['设置流程动作触发时机。', 'NODE_COMPLETED', '仅在该流程生命周期事件发生时执行动作。'],
  executionMode: ['设置流程动作同步或异步执行。', 'ASYNC', '异步模式不阻塞主流程事务，同步模式失败可直接影响当前操作。'],
  failurePolicy: ['设置扩展步骤失败后的处理策略。', 'STOP', '决定停止主操作、继续后续步骤或返回空结果。'],
  maxRetries: ['设置流程动作失败后的最大重试次数。', 3, '可重试失败在达到次数前继续调度。'],
  eventCode: ['选择表单或列表的标准事件。', 'ENTITY_SELECTED', '事件发生时按当前发布版本执行绑定步骤。'],
  inheritanceMode: ['设置事件绑定如何继承上级自定义步骤。', 'INHERIT', 'BUTTON 目标的 REPLACE 显示为“仅使用当前层”，只覆盖上级自定义链；停用按钮应使用按钮启用开关。'],
  strategy: ['设置事件步骤位于主处理或平台默认动作之前、中间或之后。', 'REPLACE', 'FORM_BUTTON_CLICK 将 BEFORE、REPLACE、AFTER 显示为“前置处理、主处理、后置处理”，且最终有效链必须恰好一个无执行条件的主处理；其他事件的 REPLACE 仍替代平台默认处理。'],
  extensionId: ['选择一条受管理的扩展接口。', '10001', '运行时按发布快照执行这条接口，权限和输入输出由接口定义约束。'],
  interfaceExtensionId: ['选择字段或节点使用的扩展接口。', '10001', '运行时只调用所选扩展接口的已发布定义和受控 Provider。'],
  calendarCode: ['设置工作日历稳定编码。', 'CN_STANDARD', 'SLA 和流程配置通过编码引用该日历。'],
  calendarName: ['设置工作日历显示名称。', '中国标准工作日', '日历选择器和管理页面显示该名称。'],
  timezoneId: ['设置日历使用的时区。', 'Asia/Shanghai', '工作时段和例外日期按该时区解释。'],
  dayOfWeek: ['设置每周工作日。', 1, '对应星期的工作时段参与业务分钟计算。'],
  start: ['设置工作时段开始时间。', '09:00', '该时刻之后开始累计工作时间。'],
  end: ['设置工作时段结束时间。', '18:00', '该时刻之后暂停累计工作时间。'],
  date: ['设置日历例外规则对应的具体日期。', '2026-10-01', '到该日期时，例外规则覆盖每周工作时段设置。'],
  periodText: ['设置补班日内实际计入工作的一个或多个时间段。', '09:00-12:00,13:00-18:00', '补班日只在列出的时段内累计 SLA 工作分钟。'],
  effectiveFrom: ['设置作用域绑定开始生效的日期。', '2026-08-01', '该日期之前不会用此绑定解析工作日历。'],
  effectiveTo: ['设置作用域绑定停止生效的日期。', '2026-12-31', '超过该日期后解析日历时忽略此绑定。'],
  effectiveRange: ['同时设置工作日历本身的生效开始和结束日期。', ['2026-08-01', '2026-12-31'], '只有落在日期区间内的任务才会使用该日历。'],
  defaultFlag: ['指定该日历是否作为未命中更具体绑定时的系统默认日历。', true, '没有部门、组织、流程或节点专属日历时回退到该日历。'],
  selectedTemplate: ['选择一个流程动作快捷模板，并用模板值初始化当前编辑动作。', 'send_notification', '选择后带出处理器、时机和参数初始值，之后仍可继续修改。'],
  visibilityScope: ['限制流程动作处理器定义对全部实体或指定实体可见。', 'ENTITY', '设为指定实体后，只有列出的实体配置动作时能选择该处理器。'],
  entityCodes: ['列出允许使用该扩展定义的实体稳定编码。', ['purchase_request'], '可见范围为指定实体时，仅这些实体的设计器显示该扩展。'],
  sourceNodeName: ['记录状态映射所对应的流程来源节点名称。', '部门审批', '设计器用它说明该状态变更从哪个节点离开，不作为运行时匹配主键。'],
  targetNodeName: ['记录状态映射所对应的流程目标节点名称。', '财务审批', '设计器用它说明状态变更进入哪个节点，不作为运行时匹配主键。'],
  entityFormIds: ['兼容读取历史节点表单 ID 列表。', ['10001'], '只采用第一项并在重新保存后收敛为单个 entityFormId，不再合并多个完整表单。'],
  candidateUserIds: ['分页选择办理人员。', ['zhangsan', 'lisi'], '顺序办理按列表顺序分配任务，可使用上移和下移。'],
  candidateGroupIds: ['分页选择用户组。', ['finance'], '展开组内符合标签条件的启用成员，再按节点办理方式分配任务。'],
  candidateRoleIds: ['分页选择角色。', ['finance_manager'], '使用拥有角色的启用用户作为办理人。'],
  referencedNodeId: ['选择同一 BPMN Process 中要复用审批人规则的其他用户任务节点。', 'UserTask_ManagerReview', '运行时只按该稳定节点 ID 定位被引用规则；禁止引用自身、已删除节点、跨 Process 或形成引用环，引用链最多 16 层。'],
  referencedNodeName: ['记录被引用用户任务的显示名称。', '经理审批', '仅用于设计器回显和审计；运行时不以名称定位节点。'],
  extraParamsText: ['为受管理人员或知会解析器提供额外 JSON 参数。', '{"level":2}', '运行时把参数连同流程、任务和实体上下文传给已注册解析器；多人办理要求解析器支持 MULTI_INSTANCE 用途。'],
  implementation: ['设置非 REST 服务任务的 Java 类名、表达式或 Spring Bean 表达式。', '${budgetCheckDelegate}', '服务任务按所选实现类型解析并执行该受管理实现。'],
  contentType: ['设置 REST 服务任务请求正文的媒体类型。', 'application/json', '当前运行时按 JSON 序列化请求体并发送 Content-Type 头。'],
  headers: ['配置 REST 服务任务要附加的请求头及流程变量模板。', '{"X-Business-Ref":"${businessRef}"}', '调用前解析模板并添加请求头，敏感头仍受服务端策略约束。'],
  body: ['配置 REST 服务任务的 JSON 请求正文及变量模板。', '{"recordId":"${recordId}"}', '运行时解析流程变量，生成 JSON 请求体发送给目标服务。'],
  queryParams: ['配置 REST 服务任务的 URL 查询参数及变量模板。', '{"page":"${page}","size":"10"}', '调用前把解析后的键值编码到请求 URL。'],
  resultMapping: ['配置 REST 响应路径到流程变量的映射。', '{"data.id":"userId","data.status":"status"}', '调用成功后从响应读取来源路径并写入指定流程变量。'],
  resultVariable: ['设置服务或规则任务完整执行结果保存到的流程变量名。', 'decisionResult', '任务成功后把结果放入该变量，供后续网关、表单或动作读取。'],
  to: ['设置发送任务接收人编码或流程变量表达式。', '${approverUsername}', '发送任务执行时解析接收人并投递所配置的消息。'],
  messageRef: ['设置接收任务等待的外部消息名称。', 'paymentCallback', '只有关联流程实例收到同名消息后，接收任务才继续流转。'],
  hasTimeout: ['为接收任务启用超时处理。', true, '等待超过配置时长后按超时动作继续或抛错。'],
  timeoutUnit: ['设置接收任务超时数值使用分钟、小时还是天。', 'HOUR', '超时截止时间按所选单位换算。'],
  timeoutAction: ['选择接收任务超时后抛出错误还是继续后续流程。', 'continue', '达到超时时间后不再等待消息，并按所选分支处理。'],
  completionCriteria: ['记录线下人工任务何时可视为完成的业务标准。', '纸质合同已签字并归档', '运行页面和流程文档展示该标准；引擎不会自动判断文本是否满足。'],
  responsible: ['记录线下人工任务的负责人说明。', '采购专员', '流程跟踪中显示负责人，但不会据此生成平台待办。'],
  decisionRef: ['指定业务规则任务调用的 DMN 决策表键。', 'approvalLevelDecision', '运行到该节点时加载对应已部署决策定义。'],
  inputVariables: ['把流程变量映射为决策表输入名称。', '{"amount":"${amount}","dept":"${department}"}', '调用决策表前按映射构造输入上下文。'],
  mapDecisionResult: ['决定是否把决策结果中的字段展开为流程变量。', true, '开启后结果字段可被后续网关直接引用；关闭时只保留完整结果变量。'],
  inputParameters: ['配置父流程变量到被调用流程变量的输入映射。', '{"subProcessVar":"${parentVar}"}', '启动子流程时按映射初始化其变量。'],
  outputParameters: ['配置被调用流程结果回写父流程变量的映射。', '{"parentResult":"${subProcessResult}"}', '子流程结束后把结果写回父流程上下文。'],
  property: ['选择流程条件要读取的流程变量或实体字段。', 'amount', '网关流转时从该属性取值并与条件值比较。'],
  allowManualPause: ['允许有权限的办理人暂停当前任务的 SLA 计时。', true, '人工暂停期间不累计受策略约束的时长，并记录暂停审计。'],
  pauseOnProcessSuspend: ['在流程实例挂起期间自动暂停任务 SLA 计时。', true, '流程恢复后从挂起前的累计时长继续计算。'],
  policyName: ['设置任务 SLA 策略的显示名称。', '标准审批时限', '节点选择器和 SLA 管理页面以该名称识别策略。'],
  responseTimeBasis: ['选择首次响应时限按工作时间还是自然时间累计。', 'WORKING_TIME', '工作时间跳过非工作时段；自然时间连续累计分钟。'],
  completionTimeBasis: ['选择任务办结时限按工作时间还是自然时间累计。', 'WORKING_TIME', '截止时间按所选口径结合办结分钟计算。'],
  stepName: ['设置升级或数据版本处理步骤的可读名称。', '到期前提醒', '管理页面、执行日志和模拟结果使用该名称区分步骤。'],
  metricType: ['选择 SLA 升级步骤监控首次响应还是任务办结。', 'RESPONSE', '步骤的到期基准改为所选指标的截止时间。'],
  triggerType: ['选择 SLA 动作在到期前、到期时或到期后触发。', 'BEFORE_DUE', '调度时间由指标截止时间、触发点和偏移分钟共同确定。'],
  actionType: ['选择 SLA 到点后执行提醒、知会、转办或加签动作。', 'NOTIFY', '调度器调用对应受管理动作，并按目标和收件人配置执行。'],
  maxExecutions: ['限制同一 SLA 升级步骤最多执行的次数。', 3, '重复提醒或升级达到次数后不再继续调度。'],
  targetConfigJson: ['配置 SLA 转办、加签等动作的目标解析参数。', '{"targetType":"MANAGER"}', '执行动作时按结构解析目标人员；与动作无关的参数被忽略。'],
  recipientConfigJson: ['配置 SLA 通知或知会的接收人和渠道。', '{"includeAssignee":true,"channels":["IN_APP"]}', '升级动作按配置解析接收人并通过指定渠道发送。'],
  conditionOperator: ['选择事件步骤条件比较值、包含、为空等运算方式。', 'equals', '只有当前上下文值与配置值按该运算符比较为真时才执行步骤。'],
  conditionBoolean: ['设置事件步骤布尔条件期望为真还是为假。', true, '当来源值与该布尔值一致时步骤才执行。'],
  disabledMessage: ['设置按钮启用条件不满足时的禁用原因。', '仅本人未流转草稿可以删除', '按钮保持可见但不可点击，并向用户展示该原因；隐藏条件不使用此提示。'],
  relation: ['选择当前用户与记录或流程之间必须满足的关系。', 'CURRENT_USER_IS_CREATOR', '只有当前用户满足创建人、提交人或办理人关系时条件成立。'],
  modes: ['选择自定义表单按钮出现的新增、编辑、查看或审批模式。', ['view', 'edit'], '按钮只在发布配置允许且当前运行模式命中的表单中显示。'],
  placement: ['选择自定义表单按钮放在底部操作栏还是指定动作插槽。', 'FOOTER', '底部按钮进入统一操作栏；插槽按钮渲染到引用的 ACTION_SLOT。'],
  perm: ['设置执行列表或表单自定义按钮所需的权限码。', 'entity:purchase:generate-report', '解析按钮和执行事件时服务端都校验当前用户是否拥有该权限。'],
  sort: ['设置同一操作栏内按钮的显示顺序值。', 50, '按钮按顺序值从小到大排列，稳定键用于处理同值顺序。'],
  icon: ['选择按钮前显示的已注册 Element Plus 图标。', 'Document', '运行时在按钮名称前显示该图标；留空时只显示文字。'],
  buttonType: ['设置按钮默认、主要、成功、警告或危险视觉层级。', 'primary', '只改变视觉强调，不改变按钮动作、权限或确认策略。'],
  buttonAppearance: ['选择按钮默认、朴素、圆角或圆形外观；四种外观互斥。', 'ROUND', '运行时仅映射对应的 Element Plus plain、round 或 circle 属性；不改变按钮类型、权限、事件或条件。'],
  validateBeforeExecute: ['决定自定义表单按钮执行事件前是否先校验当前表单。', true, '开启后必填或格式校验失败会阻止 FORM_BUTTON_CLICK 事件。'],
  mappingText: ['配置来源数据字段到当前记录或目标记录字段的映射。', '{"projectName":"name","projectCode":"code"}', '运行时只回写映射目标，未映射字段保持原值或由应用策略处理。'],
  usage: ['选择表单数据源在新增初始化、加载后处理还是提交前处理阶段执行。', 'BEFORE_SUBMIT', '运行时只在所选阶段调用数据源，并应用对应输入输出映射。'],
  inputMappingText: ['把表单、路由或上下文路径映射成数据源输入参数。', '{"filters.ownerId":"data.ownerId"}', '调用数据源前按路径读取当前值并构造输入对象。'],
  outputMappingText: ['把数据源返回路径映射回当前表单字段。', '{"ownerName":"data.user.name"}', '数据源成功后批量写入映射目标字段。'],
  dataSourceInputMappingText: ['把当前节点或表单数据映射成节点数据源输入。', '{"filters.ownerId":"data.ownerId"}', '节点数据源执行前按映射生成过滤或业务参数。'],
  dataSourceOutputMappingText: ['把节点数据源结果映射到字段值、选项或关联字段。', '{"assigneeName":"data.user.name"}', '数据源成功后按绑定用途写入对应节点数据。'],
  layout: ['选择多条子表单记录按分行表单还是表格布局编辑。', 'table', '表格适合字段少的明细；分行适合单条内容较复杂的明细。'],
  refEntityType: ['选择引用系统内置实体还是用户创建的业务实体。', 'CUSTOM', '引用选择器按类型限制可选实体，并使用相应元数据接口。'],
  visibilityEnabled: ['启用字段基于其他字段值的动态显示条件。', true, '运行时条件不成立时隐藏字段，但是否清值仍按字段保存策略处理。'],
  disabledEnabled: ['启用字段基于条件动态变为只读或禁用。', true, '条件成立时用户不能编辑该字段，现有值仍可展示和提交。'],
  requiredEnabled: ['启用字段基于条件动态变为必填。', true, '条件成立且字段为空时，表单校验阻止提交。'],
  valueLinkageEnabled: ['启用其他字段变化后自动计算或加载当前字段值。', true, '来源字段变化时按所选来源刷新当前字段。'],
  calculationEnabled: ['启用当前字段的公式计算。', true, '依赖字段变化时重新计算，并把结果写入当前字段。'],
  calculationEditable: ['决定用户能否手工覆盖公式计算结果。', false, '关闭后计算字段只读；开启后用户可在计算值基础上修改。'],
  optionsLinkageEnabled: ['启用下拉、单选或多选字段的动态选项过滤。', true, '来源字段变化时按匹配规则重新计算可选项。'],
  allowedOptions: ['选择某条联动规则命中时允许保留的选项值。', ['A', 'B'], '规则命中后其他选项不再可选；已有无效值按运行时策略清理。'],
  customHandler: ['设置列表自定义按钮调用的已注册处理器或组件名称。', 'exportPurchaseReport', '点击时只解析注册实现，未注册名称不会执行任意脚本。'],
  customMode: ['选择列表自定义按钮使用受管理处理器还是已注册组件。', 'handler', '处理器执行标准动作协议；组件模式打开注册的交互组件。'],
  link: ['决定行操作按钮是否使用紧凑文字链接样式。', true, '开启后减少行内占用空间，不改变按钮行为。'],
  presentation: ['选择打开目标列表时使用弹窗还是侧边抽屉。', 'DRAWER', '运行时在所选容器中加载目标列表，选择返回协议不变。'],
  selectionHandler: ['设置选择目标列表记录后调用的已注册前端结果处理器。', 'applyProjectSelection', '确认选择后处理器接收标准返回对象；未注册名称不会执行。'],
  showInList: ['决定实体字段是否作为当前列表的展示列。', true, '开启后该列进入列表表头和行数据；关闭后仍可单独作为查询条件。'],
  isQuery: ['决定实体字段是否出现在当前列表查询区。', true, '开启后用户可按该字段过滤；字段可不同时出现在结果列。'],
  collapsible: ['允许列表查询区折叠低频查询项。', true, '超出默认显示数量的条件可展开或收起，查询语义不变。'],
  stripe: ['启用列表表格斑马纹行样式。', true, '相邻数据行使用交替背景，便于横向阅读。'],
  border: ['显示列表表格单元格边框。', true, '表头和数据单元格显示分隔边框。'],
  showIndex: ['在列表首列显示当前分页内的行序号。', true, '序号随分页和页大小计算，不作为实体字段提交。'],
  queryType: ['选择查询字段使用文本、日期范围、字典、实体选择等查询控件。', 'dateRange', '查询区按该类型收集值并转换为兼容的过滤条件。'],
  align: ['设置列表列内容左对齐、居中或右对齐。', 'right', '该列单元格和表头按所选方向对齐。'],
  fixed: ['把列表列固定在横向滚动区域左侧或右侧。', 'left', '横向滚动时该列保持可见；留空时随表格滚动。'],
  showOverflowTooltip: ['在列表单元格内容溢出时显示完整内容提示。', true, '截断文本悬停后通过提示层查看完整值。'],
  dataSourceType: ['选择虚拟列表字段的数据来自实体字段、表达式还是统一数据源。', 'DATA_SOURCE', '运行时按类型解析虚拟列值，并应用数据源或渲染配置。'],
  renderComponent: ['选择列表单元格使用的已注册渲染组件。', 'StatusTag', '该列改用组件展示；留空时平台按字段类型自动匹配。'],
  statusCategory: ['把实体业务状态归入初始、处理中、完成、终止或撤回分类。', 'PROCESSING', '平台按分类统一判断可编辑性、流程状态展示和按钮条件。'],
  scenarioName: ['设置实体数据版本场景的显示名称。', '采购申请审批变更', '版本配置和模拟结果用该名称识别场景。'],
  sourceTypes: ['选择哪些数据写入入口会命中版本场景。', ['FORM', 'APPROVAL_TASK'], '只有来源入口在集合内的变更才进入该场景。'],
  operationTypes: ['选择新增、修改、删除或状态变化等哪些操作会命中场景。', ['UPDATE', 'STATUS_CHANGE'], '写入操作类型命中后才继续计算业务意图和场景条件。'],
  businessIntents: ['限制版本场景只处理指定业务意图编码。', ['APPROVAL_SUBMIT'], '写入上下文携带其中一个意图时场景才匹配；留空表示不限制。'],
  conditionText: ['设置数据版本场景进一步匹配的结构化条件或受控表达式。', '{"field":"status","operator":"EQ","value":"APPROVED"}', '来源、操作和业务意图命中后，还需条件为真才生成数据版本。'],
  versionTitleTemplate: ['设置数据版本记录标题的变量模板。', '采购申请 ${record.code} 审批变更', '生成版本时解析记录上下文，形成可读审计标题。'],
  fileTypes: ['限制文件或图片字段允许上传的扩展名集合。', ['.jpg', '.png', '.pdf'], '选择文件时前端过滤类型，服务端仍执行最终文件策略校验。'],
  prefix: ['设置自动编码在日期和流水号前的固定前缀。', 'CG', '生成编码时以该前缀开头，便于区分业务单据类型。'],
  dateFormat: ['选择自动编码中日期部分的格式。', 'yyyyMMdd', '生成编码时把当前日期格式化后拼接到前缀和序号之间。'],
  seqType: ['选择自动编码流水号按天、月、年还是永不重置。', 'MONTH', '进入新周期后序号从初始值重新开始。'],
  example: ['显示依据当前编码规则生成的示例结果。', 'CG2026080001', '刷新后用于核对规则效果；只读示例本身不会保存为业务编码。'],
  teamVisibilityEnabled: ['决定用户因提交、审批或操作记录成为参与人后是否获得记录查看权。', true, '开启后参与事件可授予查看权限；关闭时仍记参与审计但不扩权。'],
  teamVisibilityLevel: ['设置参与团队查看权对普通范围和拒绝规则的覆盖级别。', 'ADDITIVE', '附加、覆盖范围或绝对授权按级别参与最终权限计算。'],
  ruleEffect: ['选择数据权限规则为放行匹配范围还是从结果中排除匹配范围。', 'DENY', '允许规则增加可见集合；拒绝规则从最终集合中剔除数据。'],
  matchLogic: ['选择规则适用对象条件按任一命中还是全部命中。', 'AND', '当前用户只有满足组合逻辑时才应用该权限规则。'],
  targetIds: ['选择数据权限规则匹配的用户、角色、用户组、部门或组织 ID。', ['finance_manager'], '运行时按范围类型解析这些对象并判断当前用户是否命中。'],
  includeSubDept: ['决定部门或组织匹配是否递归包含下级范围。', true, '开启后下级部门或组织中的用户也满足该适用对象条件。'],
  filterType: ['选择权限规则最终允许或拒绝的实体数据范围。', 'DEPARTMENT', '权限引擎据此生成全部、个人、提交人、部门或自定义字段过滤。'],
  mode: ['选择状态限制集合表示允许列表还是排除列表。', 'IN', 'IN 只保留指定状态；NOT_IN 排除指定状态。'],
  itemsText: ['按“编码:名称”逐行录入要创建的系统字典项。', 'DRAFT:草稿\nAPPROVED:已通过', '保存后创建数据字典及选项，实体枚举字段可立即引用。'],
  sourceType: ['为数据版本模拟选择本次假设变更的来源入口。', 'APPROVAL_TASK', '模拟器只按该入口匹配当前触发器，不修改或保存配置。'],
  operationType: ['为数据版本模拟选择本次假设写入的操作类型。', 'UPDATE', '模拟器只匹配支持该操作的触发器，不实际修改实体记录。'],
  beforeText: ['提供数据版本模拟中的写入前记录 JSON。', '{"status":"DRAFT","amount":1000}', '模拟器用它判断字段是否变化及 BEFORE 条件，不实际写库。'],
  afterText: ['提供数据版本模拟中的写入后记录 JSON。', '{"status":"APPROVED","amount":1000}', '模拟器用它判断 AFTER 条件并验证最终命中的触发器。'],
  extraText: ['提供数据版本模拟所需的流程、用户或业务扩展上下文。', '{"processDefinitionKey":"purchase_approval"}', '模拟器把扩展参数并入匹配上下文，但不会写入当前配置。'],
  priority: ['设置多个同时匹配的日历绑定或版本场景之间的优先级。', 100, '数值较高的匹配项优先采用；同优先级再按平台稳定规则处理。'],
  estimatedHours: ['记录线下人工任务预计需要的工时。', 4, '流程文档和跟踪页面显示预计工时，当前引擎不会据此自动完成任务。'],
  maxPauseMinutes: ['限制单个任务累计允许暂停 SLA 的最长分钟数。', 480, '人工暂停累计达到上限后不能继续延长暂停时间。'],
  offsetMinutes: ['设置 SLA 动作相对指标截止时间提前或延后的分钟数。', 30, '到期前减去该分钟数，到期后加上该分钟数得到首次执行时间。'],
  repeatIntervalMinutes: ['设置可重复 SLA 升级动作之间的间隔分钟数。', 60, '动作未达到最大次数时按该间隔再次调度。'],
  responseTargetMinutes: ['设置任务从创建到首次有效响应的目标分钟数。', 120, 'SLA 服务按响应计时口径计算响应截止时间和是否超时。'],
  completionTargetMinutes: ['设置任务从创建到办结的目标分钟数。', 480, 'SLA 服务按办结计时口径计算完成截止时间和升级计划。'],
  index: ['选择实体初始化查询结果中的第几条记录作为默认数据。', 0, '查询返回多条时取从 0 开始的指定记录，其余记录不参与初始化。'],
  calculationPrecision: ['设置公式计算结果保留的小数位数。', 2, '每次计算后按该位数舍入，再写入当前字段。'],
  defaultVisibleCount: ['设置列表查询区收起状态默认展示的条件数量。', 4, '超出数量的查询项放入展开区域。'],
  size: ['选择列表表格的紧凑、默认或宽松行高。', 'small', '运行时表格按所选密度展示，不改变分页数量和数据内容。'],
  width: ['设置列表列的目标像素宽度。', 180, '该列按配置宽度布局，并受最小宽度和表格可用空间约束。'],
  minWidth: ['设置列表列在自适应布局中不得低于的像素宽度。', 120, '窗口收窄时该列不会缩到此值以下，表格可改为横向滚动。'],
  maxSize: ['限制单个上传文件允许的最大大小。', 20, '超过 20 MB 的文件在前端选择和服务端上传校验时被拒绝。'],
  maxCount: ['限制文件或图片字段最多保留的附件数量。', 5, '达到数量上限后不能继续添加附件。'],
  seqLength: ['设置自动编码流水号固定占用的位数。', 4, '序号 12 会补零为 0012；超过位数时按生成规则继续增长或报错。'],
  actionName: ['设置流程动作实例的可读名称。', '审批前预算校验', '动作列表、执行日志和失败记录显示该名称。'],
  displayName: ['设置扩展处理器面向设计者的中文名称。', '同步审批结果', '流程动作处理器选择器显示该名称，稳定实现编码不变。'],
  summary: ['设置知会记录面向接收人的说明文案。', '请关注本次权限变更结果', '接收人的知会列表展示该说明。'],
  subject: ['设置发送任务消息的标题及流程变量模板。', '采购申请 ${code} 待处理', '发送时解析变量并作为站内信或扩展通知渠道的标题。'],
  content: ['设置发送任务消息正文及流程变量模板。', '申请人：${submitterName}', '发送时解析变量并作为消息正文。'],
  documentation: ['记录 BPMN 节点的设计备注和运维说明。', '金额超过 10 万时进入本节点', '备注随流程定义保存，供设计和排查使用，不直接改变流转。'],
  openListTitle: ['设置打开目标列表弹窗或抽屉时的标题。', '选择项目', '运行时容器顶部显示该标题，列表本身的名称不变。'],
  statusName: ['设置实体业务状态面向用户的名称。', '待财务复核', '列表、表单、流程轨迹和状态选择器显示该名称。'],
  itemName: ['设置文件上传项或附件分类的显示名称。', '申请附件', '表单运行时以该名称区分不同上传项。'],
  ruleName: ['设置数据权限规则的可读名称。', '部门经理查看本部门数据', '权限管理、模拟结果和审计日志使用该名称识别规则。'],
  dictName: ['设置系统数据字典的显示名称。', '采购申请状态', '数据字典管理和字段选项来源选择器显示该名称。'],
  scopeKey: ['指定工作日历绑定的部门或组织 ID。', 'dept-finance', '解析任务日历时按范围类型和该 ID 匹配业务归属。'],
  entityStatusCode: ['选择流程经过节点或连线后写入绑定实体的状态编码。', 'FINANCE_REVIEW', '令牌经过配置位置时更新实体状态，并触发相应状态审计。'],
  processCalendarCode: ['选择流程级 SLA 工作日历编码。', 'CN_STANDARD', '节点选择流程日历来源时使用该日历计算工作分钟。'],
  businessFieldCode: ['选择用于解析业务归属部门或组织的实体字段编码。', 'applicant_dept_id', 'SLA 运行时从记录读取该字段，再匹配部门或组织日历。'],
  collectionResolverCode: ['选择运行时计算多实例办理人的受管理人员解析器。', 'projectApproverResolver', '创建多实例前调用该解析器生成去重后的人员集合。'],
  templateKey: ['选择发送任务使用的已注册消息模板键。', 'task_created_notice', '发送时加载模板并结合主题、正文或流程变量生成消息。'],
  businessKey: ['设置调用活动传给子流程的业务关联键表达式。', '${code}', '父子实例可通过解析后的业务键建立可追踪关联。'],
  refListKey: ['选择实体引用控件打开的目标实体列表配置键。', 'project_picker', '点击选择时加载该列表的查询、权限、返回值和映射配置。'],
  targetEntityCode: ['选择列表按钮要打开的目标实体编码。', 'project', '运行时按该实体查找目标列表定义。'],
  targetListKey: ['选择列表按钮要打开的目标列表稳定键。', 'project_picker', '运行时加载该列表的已发布版本。'],
  relationKey: ['选择服务端注册的上下文关系键，用于约束目标列表。', 'project_members', '打开列表时服务端按关系生成可信上下文过滤。'],
  statusCode: ['设置实体业务状态的稳定编码。', 'FINANCE_REVIEW', '流程状态映射、权限限制和接口按该编码引用状态。'],
  childRefFieldCode: ['选择子实体中指向主实体记录的外键字段编码。', 'request_id', '保存子表数据时把主记录 ID 写入该字段，并据此查询明细。'],
  listKey: ['选择数据权限规则适用的具体列表键。', 'my_pending', '留空时规则作用于实体默认范围；填写后只影响该列表。'],
  dictCode: ['设置系统数据字典的稳定编码。', 'purchase_status', '实体字段、接口和迁移包通过该编码引用字典项。'],
  businessIntentCode: ['设置数据写入携带的业务意图编码。', 'APPROVAL_SUBMIT', '版本场景可按该编码区分相同操作类型下的不同业务目的。'],
  actionDefinitionId: ['选择流程动作要调用的已注册处理器定义。', 'sync-approval-result', '运行时按发布快照校验处理器可见范围并执行其实现。'],
  conditionPath: ['设置统一事件步骤条件从上下文读取值的数据路径。', 'input.status', '执行步骤前从该路径取值并按条件运算符比较。'],
  responsePath: ['设置表单初始化 API 响应中作为来源对象的数据路径。', 'data.record', '接口成功后先定位该对象，再执行字段映射。'],
  refFormId: ['选择子表单节点引用的表单定义。', '20001', '运行时在父表单中加载该子表单结构。'],
  childFormReleaseId: ['旧版本坐标已退役，节点仅保存子表单稳定身份。', '30001', '子表单发布后全部引用入口读取当前配置。'],
  templateId: ['选择当前字段、列表列或按钮继承的组件模板。', 'template-10001', '发布时锁定模板版本，并合并允许的本地覆盖。'],
  sourceField: ['选择值联动读取的当前表单来源字段。', 'project_id', '来源字段变化时重新计算或加载目标字段值。'],
  optionsDependField: ['选择选项联动依赖的来源字段。', 'request_type', '该字段变化时重新匹配允许选项规则。'],
  selectedProcessId: ['选择流程型实体绑定的流程定义。', '2082642342048706562', '实体记录可按该流程的已发布版本发起和同步状态。'],
  fieldMode: ['选择版本节点固化全部已发布字段，还是只固化明确选择的字段。', 'ALL_PUBLISHED', '生成版本时按发布快照冻结对应字段集合，之后字段配置变化不会改写历史版本。'],
  fieldCodes: ['选择需要进入版本快照的稳定字段编码。', ['name', 'status'], '指定字段模式下只固化这些字段，并冻结生成版本时的中文名称和显示值。'],
  maxRowsPerRelation: ['限制单个直接关系默认允许固化的最大行数。', 500, '关系数据超过该行数时版本整体生成失败，不保存截断快照。'],
  maxRowsPerVersion: ['限制一个版本中所有关联数据允许固化的总行数。', 2000, '关联数据总行数超过上限时版本整体生成失败并返回明确原因。'],
  maxSizeMb: ['限制单个完整版本允许占用的估算存储大小。', 5, '预计快照超过该 MiB 上限时拒绝固化，避免生成不完整或超大版本。'],
  changedOnlyDefault: ['设置打开版本比较时是否默认隐藏未变化字段。', true, '开启后比较首先聚焦变化项，用户仍可切换为查看全部字段。'],
  trackOrder: ['设置关联集合的行顺序变化是否作为独立差异。', false, '开启后同一关联记录位置变化显示为“移动”，关闭时只比较行内容。'],
  ignoredFieldCodes: ['选择不参与业务数据差异统计的稳定字段编码。', ['update_time'], '比较时跳过这些字段，但历史快照仍可保留其冻结值。'],
  triggerName: ['设置版本生成时机的中文名称。', '审批通过固化', '版本时间线和发布历史使用该名称说明版本为何生成。'],
  maxRows: ['限制当前关联范围单次允许固化的最大行数。', 500, '该关系查询结果超过上限时版本整体生成失败，不会静默截断。'],
  logic: ['选择固定过滤条件要求全部满足还是任一满足。', 'ALL', '固化关联数据时按该组合逻辑筛选记录，只有筛选结果进入版本。'],
  operator: ['选择固定过滤字段和值之间的参数化比较操作。', 'EQ', '固化范围查询使用该受控操作符生成过滤条件，不执行任意 SQL。'],
  childEntityId: ['选择子表单字段对应的子实体定义。', '2082642338789732355', '子表单按该实体的字段结构保存和查询明细。'],
  simulationUserId: ['选择当前规则模拟使用的人员，默认使用当前登录用户。', '1', '切换人员后重新编译当前规则 SQL，并显示该用户是否符合匹配范围，不修改规则或列表授权。'],
  conditionValue: ['设置统一事件步骤条件要比较的目标值。', 'APPROVED', '来源路径值与该值比较为真时执行步骤。'],
  sourceValue: ['设置字段值联动映射规则的来源值。', 'URGENT', '来源字段等于该值时，把对应目标值写入当前字段。'],
  targetValue: ['设置字段值联动规则命中后写入的目标值。', 'HIGH', '命中来源值后当前字段更新为该值。'],
  dependValue: ['设置选项联动规则要匹配的依赖字段值。', 'DOMESTIC', '依赖字段等于该值时应用该规则允许的选项集合。']
})

const CONTROL_OVERRIDES = Object.freeze({
  // 列表表头展示配置与多列默认排序：颜色只接受安全色值，字号 12~24。
  'viewConfig.table.headerStyle.backgroundColor': {
    label: '表头背景色',
    meaning: '设置当前列表全部列头的背景色。',
    example: '#F5F7FA',
    configureWhen: '需要区分表头与数据区域，或与品牌样式保持一致时设置。',
    skipWhen: '沿用表格默认表头背景时无需设置。',
    expectedEffect: '运行页和设计预览的表头背景变为所选颜色；单列可在字段高级配置中覆盖。'
  },
  'viewConfig.table.headerStyle.textColor': {
    label: '表头文字颜色',
    meaning: '设置当前列表全部列头的文字颜色。',
    example: '#303133',
    configureWhen: '调整表头背景后需要保证文字对比度时设置。',
    skipWhen: '沿用表格默认表头文字颜色时无需设置。',
    expectedEffect: '运行页和设计预览的表头文字变为所选颜色；单列可单独覆盖。'
  },
  'viewConfig.table.headerStyle.bold': {
    label: '表头加粗',
    meaning: '设置当前列表全部列头文字是否加粗。',
    example: true,
    configureWhen: '需要突出表头层级时选择加粗。',
    skipWhen: '沿用表格默认字重时留空。',
    expectedEffect: '运行页和设计预览的表头文字按加粗或不加粗显示；单列可单独覆盖。'
  },
  'viewConfig.table.headerStyle.fontSize': {
    label: '表头字号',
    meaning: '设置当前列表全部列头的文字字号，范围为 12~24 像素。',
    example: 14,
    configureWhen: '表格行高较宽松或需要更醒目的表头文字时设置。',
    skipWhen: '沿用表格默认字号时留空。',
    expectedEffect: '运行页和设计预览的表头文字使用所选像素字号；单列可单独覆盖。'
  },
  'editingColumnConfig.headerTooltip': {
    label: '列头说明',
    meaning: '设置当前列表列头问号提示的纯文本说明，最多 500 个字符；留空不保存，表头不显示提示图标，不继承实体字段帮助说明。',
    example: '含税金额，单位：元',
    configureWhen: '该列需要在列表表头显示口径说明时填写。',
    skipWhen: '无需列头提示时留空（实体字段帮助说明不会带入列表表头）。',
    expectedEffect: '保存并发布后，鼠标悬停列表表头的问号图标显示该说明；不触发表头排序。'
  },
  'editingColumnConfig.headerStyle.backgroundColor': {
    label: '列头背景色',
    meaning: '覆盖当前列的表头背景色，未设置时继承列表表头背景色。',
    example: '#ECF5FF',
    configureWhen: '需要突出关键列或区分列分组时设置。',
    skipWhen: '沿用列表全局表头背景色时开启“使用全局”或留空。',
    expectedEffect: '仅当前列的表头使用该背景色，其他列继续继承全局样式。'
  },
  'editingColumnConfig.headerStyle.textColor': {
    label: '列头文字颜色',
    meaning: '覆盖当前列的表头文字颜色，未设置时继承列表表头文字颜色。',
    example: '#1D4ED8',
    configureWhen: '需要强调关键列或调整列头文字对比度时设置。',
    skipWhen: '沿用列表全局表头文字颜色时开启“使用全局”或留空。',
    expectedEffect: '仅当前列的表头文字使用该颜色，其他列继续继承全局样式。'
  },
  'editingColumnConfig.headerStyle.bold': {
    label: '列头加粗',
    meaning: '覆盖当前列的表头字重，可选择加粗或不加粗，未选择时继承全局表头样式。',
    example: true,
    configureWhen: '需要让关键列表头比全局表头更突出或回归普通字重时设置。',
    skipWhen: '沿用列表全局表头字重时开启“使用全局”或留空。',
    expectedEffect: '仅当前列的表头应用所选字重，其他列继续继承全局样式。'
  },
  'editingColumnConfig.headerStyle.fontSize': {
    label: '列头字号',
    meaning: '覆盖当前列的表头字号，取值范围为 12~24 像素，未设置时继承全局表头字号。',
    example: 16,
    configureWhen: '关键列需要独立调整表头字号时设置。',
    skipWhen: '沿用列表全局表头字号时开启“使用全局”或留空。',
    expectedEffect: '仅当前列的表头使用所选像素字号，其他列继续继承全局样式。'
  },
  // 子流程来源会改变模型结构，应用后才替换画布节点。
  'src/components/NodeConfigPanel.vue:subProcessSource': {
    label: '子流程来源',
    meaning: '选择保留当前内嵌节点，或将其转换为调用另一个已发布流程的调用活动。',
    example: 'existing',
    configureWhen: '需要复用独立发布的流程，并让父流程等待该流程结束后继续时选择调用已有流程。',
    skipWhen: '需要继续执行当前子流程内部节点时保留 embedded，无需配置被调用流程。',
    expectedEffect: '选择 existing 并应用到画布后，原内部节点被调用活动替代，节点 ID、外围连线和配置保留；转换可撤销，保存草稿后持久化。'
  },
  // 关系选择器保存完整路径，模板无法推导结构化示例；示例须与 V2 办理人解析契约一致。
  'src/components/NodeConfigPanel.vue:assigneeForm.entityUserReference': {
    label: '关系路径',
    meaning: '从流程绑定的实体记录出发，沿所选实体关系逐级查找办理人；路径最后一级必须指向用户，最多支持 8 级。',
    example: {
      schemaVersion: 2,
      entityCode: 'expense',
      path: [
        { type: 'REFERENCE_FIELD', code: 'applicants', sourceEntityCode: 'expense', targetEntityCode: 'sys_user' }
      ]
    },
    configureWhen: '办理人需要取自当前报销记录的申请人等用户关系字段时，先绑定流程实体，再从弹窗的关系树中选择以用户为终点的路径。',
    skipWhen: '使用指定用户、角色、相对岗位或其他办理人方式时无需配置。',
    expectedEffect: '节点进入时读取记录的最新关系值；示例取报销记录的申请人。多值关系在普通任务中形成候选人集合，在多实例任务中为每位用户生成任务。'
  },
  "publishMigrationForm.confirmHighRiskSchemaChange": {
    "label": "确认高风险结构变更",
    "meaning": "确认已经阅读本次发布预览列出的高风险结构操作。",
    "example": true,
    "configureWhen": "发布预览提示高风险结构变更并且已核对影响时勾选。",
    "skipWhen": "没有高风险结构操作时无需勾选。",
    "expectedEffect": "高风险发布请求携带明确确认，未确认时前端阻止提交。"
  },
  "row.width": {
    "label": "列宽",
    "meaning": "设置当前列表列的像素宽度；零值使用自动宽度。",
    "example": 160,
    "configureWhen": "金额、编号等列需要固定显示宽度时设置。",
    "skipWhen": "让列表自动分配列宽时保留零值。",
    "expectedEffect": "运行时按发布配置设置列宽。"
  },
  "scopeDefault.unboundPolicy": {
    "label": "未绑定允许规则时",
    "meaning": "指定本列表没有启用 ALLOW 规则绑定时的数据范围。",
    "example": "DENY_ALL",
    "configureWhen": "列表首次配置或清空允许规则后必须明确安全默认范围。",
    "skipWhen": "存在启用的允许规则时该默认策略不参与范围计算。",
    "expectedEffect": "DENY_ALL 拒绝全部，PERSONAL 仅本人创建或提交，EXPLICIT_ALL 需额外确认。"
  },
  "boundPolicyIds": {
    "label": "绑定数据规则",
    "meaning": "选择直接作用于当前列表的数据规则。",
    "example": [
      "rule-own-records"
    ],
    "configureWhen": "列表需要按指定规则计算数据可见范围时绑定。",
    "skipWhen": "不绑定时执行本列表的安全默认策略。",
    "expectedEffect": "保存后绑定立即生效；列表不会自动继承未绑定的实体规则。"
  },
  "viewConfig": {
    "label": "页面输入参数",
    "meaning": "声明当前表单或列表接受的页面输入参数。",
    "example": {
      "inputParameterSchema": { "type": "object", "properties": { "projectId": { "type": "string", "title": "项目 ID" } } }
    },
    "configureWhen": "关联页面需要传入上下文并用于查询或回填时声明。",
    "skipWhen": "不接收调用方参数时保持为空。",
    "expectedEffect": "发布后调用方按目标参数契约配置映射，参数不授予额外的数据访问权限。"
  },
  "row.compositionKey": {
    "label": "关联内容标识",
    "meaning": "指定列表按钮打开的已配置关联内容。",
    "example": "project-detail",
    "configureWhen": "按钮使用打开关联内容模式时选择目标。",
    "skipWhen": "其他按钮模式不使用此标识。",
    "expectedEffect": "点击按钮按关联内容配置打开目标表单或列表。"
  },
  // 列数仅初始化后续新增属性的宽度，不能沿用通用数值约束说明或示例值 10。
  'src/views/EntityFormList.vue:form.defaultColumnCount': {
    label: '列数',
    meaning: '设置后续新增实体属性的默认栅格宽度，可选 1、2、3 列，并保存到表单 viewConfig.defaultColumnCount。',
    example: 2,
    configureWhen: '新建或编辑表单，希望后续添加的实体属性默认按两列或三列排列时配置。',
    skipWhen: '新增属性默认占满一行时保留 1 列；只调整已有字段宽度时到设计器单独修改。',
    expectedEffect: '设置为 2 列后，新添加的实体属性默认占 12/24 栅格；已有节点及手动调整的宽度不变，添加后仍可单独调整。'
  },
  // 最大重试与自定义失败策略共用一个次数控件，标签随所选策略动态切换，模板中无静态 label 可供扫描提取。
  'src/components/FlowActionConfigPanel.vue:retryForm.maxRetries': {
    label: '最大重试',
    meaning: '设置提交后动作失败后允许的最大重试次数；失败策略选择自定义时，表示首次执行之外交由策略决定调度的额外次数。',
    example: 3,
    configureWhen: '提交后执行且失败策略为重试或自定义，需要限制失败后的重试上限时配置。',
    skipWhen: '失败策略为失败回滚、记录后继续或记录后忽略时，该次数不参与调度。',
    expectedEffect: '重试策略按指数退避自动重试，默认最多等待 6 小时，超过次数进入死信记录；自定义策略由已注册策略决定是否重试及等待时间。'
  },
  // 自定义策略参数由所选策略的 Schema 驱动渲染，模板控件无静态 label，需显式说明其序列化去向。
  'src/components/FlowActionConfigPanel.vue:strategyConfig': {
    label: '自定义策略参数',
    meaning: '按所选自定义失败策略声明的参数结构填写配置，保存时序列化为动作配置的 failureStrategyConfig JSON。',
    example: { notifyAdmin: true },
    configureWhen: '失败策略选择自定义且所选策略声明了参数结构时，按结构填写。',
    skipWhen: '失败策略不是自定义时不显示且不保存该配置。',
    expectedEffect: '动作失败后由对应策略读取该参数决定重试、等待或转人工等处置，参数结构以策略声明的 Schema 为准。'
  },
  "formRendererMode": {
    "label": "渲染方式",
    "meaning": "选择平台默认节点表单或注册的自定义表单。",
    "example": "CUSTOM",
    "configureWhen": "需要切换表单整体展示实现时设置。",
    "skipWhen": "系统实体或无自定义展示需求时保留默认方式。",
    "expectedEffect": "发布后采用所选渲染实现，切换方式保留原有布局草稿。"
  },
  "copyFormData.formName": {
    "label": "复制后的表单名称",
    "meaning": "为新复制出的表单设置可识别名称。",
    "example": "项目审批表单副本",
    "configureWhen": "复制已有表单并另行配置时输入。",
    "skipWhen": "不执行复制时无需填写。",
    "expectedEffect": "生成独立表单草稿，来源表单名称不变。"
  },
  "copyFormData.formKey": {
    "label": "复制后的表单标识",
    "meaning": "为复制表单指定新的稳定标识。",
    "example": "approval_copy",
    "configureWhen": "需要同一实体下的独立表单入口时设置。",
    "skipWhen": "不执行复制时无需填写。",
    "expectedEffect": "新表单按新标识绑定流程或页面，原表单绑定保持不变。"
  },
  "selectedSubFormShowTitle": {
    "label": "显示子表单标题",
    "meaning": "控制子表单节点是否显示自己的标题。",
    "example": true,
    "configureWhen": "子表单需要独立标题以区分业务区域时开启。",
    "skipWhen": "父容器已给出足够说明时可关闭。",
    "expectedEffect": "只改变子表单标题显示，不改变子表数据和稳定表单身份。"
  },
  "assigneeForm.multiInstanceNeedAllApprovers": {
    "label": "等待全部办理",
    "meaning": "决定会签是否等待所有人员完成后才按通过率判定。",
    "example": true,
    "configureWhen": "必须收集全部人员意见，不能提前结束会签时开启。",
    "skipWhen": "允许达到阈值或确认无法达标时提前结束的会签可关闭。",
    "expectedEffect": "开启后等待全员完成，再以通过票比例决定结果；驳回票不会计入通过人数。"
  },
  "assigneeForm.emptyAssigneeStrategy": {
    "label": "空办理人策略",
    "meaning": "配置解析结果为空时的继承、兜底或异常处理策略。",
    "example": {
      "policy": "INHERIT"
    },
    "configureWhen": "节点需要覆盖流程的空办理人处理约定时配置。",
    "skipWhen": "采用流程统一策略时保留继承。",
    "expectedEffect": "运行时人员解析为空后执行所选策略，避免生成无人可办的静默任务。"
  },
  "step.strategy": {
    "label": "事件步骤执行位置",
    "meaning": "决定步骤在主处理之前、替代主处理或在主处理之后执行。",
    "example": "BEFORE",
    "configureWhen": "为事件链加入查询或回填步骤并指定相对执行顺序时选择。",
    "skipWhen": "仅使用上层继承链、不新增步骤时无需设置。",
    "expectedEffect": "REPLACE 作为当前链主处理；表单按钮主处理必须无条件且满足数量限制。"
  },
  "selectedField.isRequired": {
    "label": "字段必填",
    "meaning": "控制当前字段提交时是否允许为空。",
    "example": true,
    "configureWhen": "业务办理必须提供此字段值时开启。",
    "skipWhen": "允许留空的可选字段可以关闭；实体固定必填约束仍不可解除。",
    "expectedEffect": "提交校验会提示缺少必填值；表单设计不能覆盖实体固定必填规则。"
  },
  "selectedField.isReadonly": {
    "label": "字段只读",
    "meaning": "决定字段是否允许通过当前表单编辑。",
    "example": true,
    "configureWhen": "字段来自系统计算或只允许其他业务入口维护时开启。",
    "skipWhen": "当前表单需要采集或修改字段值时关闭。",
    "expectedEffect": "运行时展示现有值并禁止编辑；其他权限和节点字段状态仍继续约束操作。"
  },
  "editingColumnConfig.sortable": {
    "label": "是否排序",
    "meaning": "允许用户点击此列表头按实体字段原始值排序。",
    "example": true,
    "configureWhen": "需要用户按名称、金额或日期查看全部匹配记录时开启。",
    "skipWhen": "无需排序时关闭；字段组合、扩展接口及虚拟列不支持排序。",
    "expectedEffect": "保存发布后可切换升序、降序和取消排序；切换时回到第一页，取消后恢复默认顺序。"
  },
  "editingColumnConfig.quickCopy": {
    "label": "快捷复制",
    "meaning": "为列表单元格提供复制显示值的入口。",
    "example": true,
    "configureWhen": "编号或文本经常需要复制给其他业务操作时开启。",
    "skipWhen": "不需要复制入口的列保持关闭。",
    "expectedEffect": "单元格显示复制操作，成功后将当前显示内容写入剪贴板。"
  },
  "assigneeForm.relativePosition.anchor": {
    "label": "组织锚点",
    "meaning": "选择相对人员的所属部门或所属组织作为查找起点。发起人使用流程启动时冻结的组织链，实体用户字段和前序节点办理人使用节点激活时的组织链。",
    "example": "DEPARTMENT",
    "configureWhen": "按部门或组织确定审批责任边界时选择。",
    "skipWhen": "不使用相对组织职务办理人时无需配置。",
    "expectedEffect": "运行时从选定锚点出发，按查找方式解析任职人员。"
  },
  "assigneeForm.relativePosition.hierarchy.ancestorHops": {
    "label": "上溯层数",
    "meaning": "固定父级查找沿原始组织树向上经过的父子边数量。",
    "example": 1,
    "configureWhen": "审批人固定来自直接上级或更高指定父级时填写。",
    "skipWhen": "使用当前单位、就近查找或业务层级模式时不使用此值。",
    "expectedEffect": "数值 1 定位直接父单位，再按职务编码查找人员。"
  },
  "assigneeForm.relativePosition.hierarchy.startLevel": {
    "label": "起始层级",
    "meaning": "决定就近查找是否包含锚点本级。",
    "example": 0,
    "configureWhen": "使用就近向上查找并需要控制是否允许本级任职人办理时设置。",
    "skipWhen": "其他层级查找方式不使用此值。",
    "expectedEffect": "0 先检查本级，1 从直接父级开始查找。"
  },
  "assigneeForm.relativePosition.hierarchy.maxHops": {
    "label": "最大上溯",
    "meaning": "限制就近任职人查找沿组织树向上搜索的层数。",
    "example": 5,
    "configureWhen": "需要限定审批责任范围，防止无限上溯时设置。",
    "skipWhen": "非就近查找模式不使用此上限。",
    "expectedEffect": "命中第一个有有效任职人的单位后停止；超出上限不再继续向上查找。"
  },
  "assigneeForm.relativePosition.hierarchy.eligibleUnitTypes": {
    "label": "单位类型",
    "meaning": "限定就近查找可以接受部门、组织或两者作为任职单位。",
    "example": [
      "dept"
    ],
    "configureWhen": "组织树混合部门和组织，需限定审批责任单位类型时选择。",
    "skipWhen": "其他层级查找方式不使用此筛选。",
    "expectedEffect": "仅符合所选类型的单位可以成为最终任职人查找目标。"
  },
  "formConfig.isReadonly": {
    "label": "强制只读"
  },
  "assigneeForm.handlingMode": {
    "label": "办理方式",
    "meaning": "设置已选人员如何办理任务。",
    "example": "CLAIM",
    "configureWhen": "需要依次办理或多人同时办理时选择对应方式。",
    "skipWhen": "一人直接办理或多人任一人办理时保留默认抢占。",
    "expectedEffect": "抢占生成一个任务，顺序按固定人员列表或接口结果依次生成任务，会签为所有人同时生成任务。"
  },
  "assigneeForm.multiInstanceCompletionRate": {
    "label": "通过率阈值",
    "meaning": "设置会签所需的通过人数占总办理人数比例。",
    "example": 100,
    "configureWhen": "会签允许多数通过或要求全员通过时设置。",
    "skipWhen": "使用抢占或顺序时由平台确定办理规则。",
    "expectedEffect": "达到通过票比例才通过；等待全部办理开启时会等全员完成后判断。"
  },
  "advancedButton.parameterMappings": {
    "label": "表单输入参数映射",
    "meaning": "将当前记录、选中记录标识或页面参数传入按钮指定表单。",
    "example": [
      {
        "sourceType": "RECORD_ID",
        "targetCode": "recordId"
      }
    ],
    "configureWhen": "按钮打开的目标表单声明了业务输入参数时配置。",
    "skipWhen": "目标表单无需额外参数时保持空映射。",
    "expectedEffect": "打开表单时按映射构建参数；依赖行数据的工具栏按钮要求唯一选中行。"
  },
  "openListForm.parameterMappings": {
    "label": "列表输入参数映射",
    "meaning": "为按钮打开的目标列表绑定已声明的输入参数。",
    "example": [
      {
        "sourceType": "RECORD_ID",
        "targetCode": "parentId"
      }
    ],
    "configureWhen": "目标列表需要按当前记录或页面参数筛选时配置。",
    "skipWhen": "目标列表不需要来源参数时保持空映射。",
    "expectedEffect": "目标列表按传入参数解析已发布的查询规则，不复制来源列表的授权。"
  },
  "cond.sql": {
    "label": "用户 SQL",
    "meaning": "以受控 SQL 定义数据权限规则适用的用户范围。",
    "example": "select id from sys_user where id = #{userId}",
    "configureWhen": "结构化用户、角色或部门条件不足以表达规则适用人群时填写。",
    "skipWhen": "选择内置用户范围时无需 SQL。",
    "expectedEffect": "保存时校验 SQL 约束，规则模拟显示当前用户是否命中该适用范围。"
  },
  "permissionForm.filterSql": {
    "label": "范围 SQL",
    "meaning": "以受控 SQL 条件定义匹配用户可访问的数据范围。",
    "example": "biz.create_by = #{userId}",
    "configureWhen": "内置数据范围和结构化条件无法表达业务筛选时配置。",
    "skipWhen": "使用本人创建、待办或结构化条件范围时不使用 SQL。",
    "expectedEffect": "保存规则草稿后参与权限发布和规则模拟，不会通过列表配置草稿直接扩大授权。"
  },
  'src/views/EntityDesign.vue:item.required': {
    label: '附件项是否必填',
    meaning: '控制当前附件项是否必须上传文件。',
    configureWhen: '该附件属于业务办理、审批或归档的必要材料时开启。',
    skipWhen: '附件允许选传、后补或仅作为补充材料时关闭。',
    example: true,
    expectedEffect: '开启后，该附件项没有已上传文件时表单校验失败并阻止提交；关闭后允许该附件项为空。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.inputTargets.filters': {
    label: '查询条件参数名',
    meaning: '设置接口操作接收列表查询条件对象的参数名。',
    example: 'filters',
    expectedEffect: '运行时把列表筛选条件写入该参数后调用查询操作。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.inputTargets.pageNum': {
    label: '当前页参数名',
    meaning: '设置接口操作接收当前页码的参数名。',
    example: 'pageNum',
    expectedEffect: '翻页时运行时把当前页码写入该参数。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.inputTargets.pageSize': {
    label: '每页条数参数名',
    meaning: '设置接口操作接收每页记录数的参数名。',
    example: 'pageSize',
    expectedEffect: '运行时把列表分页大小写入该参数，并继续执行平台分页上限校验。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.inputTargets.scene': {
    label: '使用场景参数名',
    meaning: '设置接口操作接收列表运行场景标识的参数名。',
    example: 'scene',
    expectedEffect: '普通列表或实体选择等场景标识通过该参数传给查询操作。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.inputTargets.context': {
    label: '运行上下文参数名',
    meaning: '设置接口操作接收路由、流程和父记录上下文的参数名。',
    example: 'context',
    expectedEffect: '受信任运行上下文通过该参数传入，接口可据此收窄查询结果。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.outputPaths.records': {
    label: '数据列表结果路径',
    meaning: '设置从接口响应中读取当前页记录数组的路径。',
    example: 'data.records',
    expectedEffect: '运行时从该路径提取记录并交给列表列配置渲染。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.outputPaths.total': {
    label: '总记录数结果路径',
    meaning: '设置从接口响应中读取总记录数的路径。',
    example: 'data.total',
    expectedEffect: '分页器使用该路径的数值计算总页数和记录总量。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.outputPaths.pageNum': {
    label: '当前页结果路径',
    meaning: '设置从接口响应中读取实际当前页码的路径。',
    example: 'data.pageNum',
    expectedEffect: '接口修正页码时，列表分页器按该路径返回的页码同步状态。'
  },
  'src/views/EntityListConfigDesign.vue:listQueryEditor.outputPaths.pageSize': {
    label: '每页条数结果路径',
    meaning: '设置从接口响应中读取实际每页记录数的路径。',
    example: 'data.pageSize',
    expectedEffect: '列表分页器按该路径返回的分页大小同步展示和后续查询。'
  },
  'src/views/system/WorkCalendarManagement.vue:row.name': {
    label: '例外名称',
    meaning: '设置休息日或补班日例外的可读名称。',
    example: '国庆节',
    expectedEffect: '日历详情和运维核对时显示该名称，日期与类型仍决定实际计时效果。'
  },
  'src/views/system/WorkCalendarManagement.vue:row.type': {
    label: '例外类型',
    meaning: '指定该例外日期为全天不工作，还是按补班时段工作。',
    example: 'NON_WORKING',
    expectedEffect: '休息日不累计工作分钟；补班日只在配置的补班时段内累计。'
  },
  'src/views/system/WorkCalendarManagement.vue:row.scopeType': {
    label: '日历绑定范围',
    meaning: '选择把工作日历绑定到部门还是组织。',
    example: 'DEPARTMENT',
    expectedEffect: '解析 SLA 日历时优先匹配部门绑定，再回退到组织或系统默认日历。'
  },
  'src/components/FlowActionConfigPanel.vue:param.type': {
    label: '参数值类型',
    meaning: '声明流程动作参数是静态文本、数字、布尔值还是流程变量引用。',
    example: 'variable',
    expectedEffect: '保存时按类型转换参数；流程变量类型会在执行动作时从流程上下文取值。'
  },
  'src/components/FlowActionConfigPanel.vue:param.name': {
    label: '动作参数名',
    meaning: '设置传给流程动作处理器的参数键，必须与所选动作定义约定的入参名称一致。',
    example: 'recordId',
    expectedEffect: '执行动作时处理器可通过 recordId 读取该参数；名称不匹配时处理器无法取得对应值。'
  },
  'src/components/FlowActionConfigPanel.vue:param.value': {
    label: '动作参数值',
    meaning: '设置动作参数的原始值；静态类型直接使用该值，流程变量类型则把它作为变量名解析。',
    example: 'businessId',
    expectedEffect: '当参数类型为 variable 时，执行动作会读取流程变量 businessId，并以参数名传给处理器。'
  },
  'src/components/NodeConfigPanel.vue:advancedForm.skipMode': {
    label: '自动跳过方式',
    meaning: '选择用户任务正常办理、始终跳过、条件成立时跳过或由后端业务接口判断是否跳过。',
    configureWhen: '该用户任务在明确场景下不应生成人工待办时配置。',
    skipWhen: '任务必须始终由人员办理时保持“不跳过”。',
    example: 'CONDITIONAL',
    expectedEffect: '始终跳过直接继续流转；条件跳过仅在表达式为 true 时继续；接口判定按业务接口返回的布尔值决定是否跳过；未命中时正常创建待办。'
  },
  'src/components/NodeConfigPanel.vue:advancedForm.skipExpression': {
    label: '自动跳过条件表达式',
    meaning: '由结构化条件组生成用户任务的受控跳过表达式。',
    configureWhen: '自动跳过方式选择“满足条件时跳过”时必须配置。',
    skipWhen: '选择“不跳过”“始终跳过”或“由业务接口判断”时不显示且不保存。',
    example: '${skipFinance == true}',
    expectedEffect: '表达式为 true 时不创建当前节点待办且直接继续后续流转；为 false 时正常等待办理。'
  },
  'src/components/NodeConfigPanel.vue:skipDecisionForm.providerCode': {
    label: '自动跳过判定接口',
    meaning: '选择后端已注册的自动跳过判定接口（AutoSkipDecisionProvider），节点到达时由平台调用它决定是否跳过。',
    configureWhen: '自动跳过方式选择“由业务接口判断”时必须选择一个接口编码。',
    skipWhen: '未选择“由业务接口判断”时不显示且不保存，切换离开后原接口配置会被清空。',
    example: 'attendanceOnDuty',
    expectedEffect: '接口返回 true 时跳过当前节点且不创建待办，返回 false 时正常创建待办；接口异常会回滚本次流转。'
  },
  'src/components/NodeConfigPanel.vue:skipDecisionForm.extraParamsText': {
    label: '自动跳过接口参数',
    meaning: '填写所选自动跳过判定接口需要的业务参数，平台原样传给 request.extraParams()。',
    configureWhen: '所选判定接口需要额外业务参数时填写 JSON 对象；无额外参数保持 {}。',
    skipWhen: '接口不读取任何业务参数时保持 {}。',
    example: { departmentCodes: ['sales'] },
    expectedEffect: '发布时调用接口 validate(extraParams) 校验参数；运行时接口通过 request.extraParams() 读取这些值。'
  },
  'src/components/NodeConfigPanel.vue:assigneeForm.nextApproverSelection': {
    label: '审批人预览与改选',
    meaning: '决定前序审批是否展示本节点默认审批人。开启改选后，可复用本节点审批人，或配置受控人员范围、人员接口作为候选来源。',
    configureWhen: '需要让前序审批人预览或调整本节点实际办理人时配置。',
    skipWhen: '本节点无需在前序审批面板展示人员时保持关闭。',
    example: {
      version: 1,
      visible: true,
      editable: true,
      source: { type: 'NODE_ASSIGNMENT' }
    },
    expectedEffect: '只读展示沿用本节点办理人配置。开启改选后校验候选来源，NODE_ASSIGNMENT 直接引用本节点审批人规则。'
  },
  'src/components/ui-config/EventBindingEditor.vue:step.name': {
    label: '事件步骤名称',
    meaning: '设置事件链中单个接口步骤的可读名称，用于区分执行顺序和定位失败步骤。',
    example: '校验客户状态',
    expectedEffect: '配置界面和执行日志以该名称标识步骤，不改变接口调用本身。'
  },
  'src/components/NodeConfigPanel.vue:basicForm.name': {
    label: '节点名称',
    meaning: '设置 BPMN 节点面向设计者和办理人的显示名称。',
    example: '财务审批',
    expectedEffect: '流程图、待办标题、轨迹和节点配置引用中显示该名称。'
  },
  'src/components/NodeConfigPanel.vue:basicForm.code': {
    label: '节点编码',
    meaning: '表单条件使用的业务编码，同一流程内唯一。',
    configureWhen: '需要让共用表单根据当前节点判断显隐、编辑权限或必填时填写。',
    skipWhen: '表单无需按节点编码判断时可留空。',
    example: 'finance_review',
    expectedEffect: '表单通过 ${ctx.currentProcessNode.code} 读取当前待办所属发布版本的编码。'
  },
  'src/components/NodeConfigPanel.vue:basicForm.id': {
    label: 'BPMN 节点 ID',
    meaning: '显示当前 BPMN 元素的稳定技术标识，供连线、事件、运行轨迹和节点配置引用。',
    configureWhen: '系统创建或导入 BPMN 节点时由设计器生成并展示，通常只用于排查和引用核对。',
    skipWhen: '设计者无需手工配置；控件为只读，业务名称请配置“节点名称”。',
    example: 'UserTask_1',
    expectedEffect: '发布和运行时使用该 ID 关联节点配置与流程实例历史；该界面不会改写它。'
  },
  'src/components/NodeConfigPanel.vue:option.label': {
    label: '审批选项名称',
    meaning: '设置办理人看到的审批结果按钮文案。',
    example: '驳回',
    expectedEffect: '审批弹窗显示“驳回”按钮，提交时仍使用同一选项配置的稳定值。'
  },
  'src/components/NodeConfigPanel.vue:option.value': {
    label: '审批选项值',
    meaning: '设置审批结果写入任务处理结果和流程变量的稳定业务值。',
    example: 'REJECT',
    expectedEffect: '办理人点击对应按钮后提交 REJECT，后续条件流可据此分支；修改显示名称不会改变该值。'
  },
  'src/components/NodeConfigPanel.vue:rule.type': {
    label: '知会收件人类型',
    meaning: '选择知会对象来自固定用户、角色、用户组、部门、发起人、办理历史、实体字段或受控解析器。',
    example: 'ROLE',
    expectedEffect: '触发知会时按该类型解析实际接收人，并进行去重和权限范围处理。'
  },
  'src/components/NodeConfigPanel.vue:rule.values': {
    label: '知会对象',
    meaning: '选择当前收件人类型对应的用户、角色、用户组或部门编码。',
    example: ['finance_manager'],
    expectedEffect: '知会触发时把配置对象解析为当前成员并生成接收记录。'
  },
  'src/components/NodeConfigPanel.vue:rule.includeChildren': {
    label: '知会包含下级组织',
    meaning: '决定部门知会规则是否递归包含其下级部门和组织成员。',
    example: true,
    expectedEffect: '开启后下级组织成员也会成为知会接收人；关闭时只解析当前部门成员。'
  },
  'src/components/NodeConfigPanel.vue:conditionForm.type': {
    label: '顺序流条件类型',
    meaning: '选择连线无条件通过、按表达式或业务接口判断，或作为其他条件未命中时的默认流。',
    example: 'expression',
    expectedEffect: '流程令牌按条件结果选择路径；默认流只在其他条件均不成立时使用。'
  },
  'src/components/NodeConfigPanel.vue:conditionInterfaceForm.providerCode': {
    label: '顺序流业务条件接口',
    meaning: '选择已注册的业务条件实现，流程经过连线时使用其布尔返回值判断是否命中。',
    example: 'expenseRoute',
    configureWhen: '分支条件依赖业务模块查询或审批记录时选择接口。',
    skipWhen: '普通字段比较可用条件表达式完成时。',
    expectedEffect: '返回 true 时命中该连线，执行异常会阻止本次流转。'
  },
  'src/components/NodeConfigPanel.vue:conditionInterfaceForm.extraParamsText': {
    label: '业务条件接口参数',
    meaning: '向业务条件实现传递固定 JSON 对象参数，用于指定查询节点或业务规则。',
    example: { nodeIds: ['Task_Finance'] },
    configureWhen: '所选接口需要节点列表或其他固定业务参数时。',
    skipWhen: '接口不需要附加参数时保持空对象。',
    expectedEffect: '参数按原始 JSON 类型传入业务条件接口；无效 JSON 或非对象内容不能保存。'
  },
  'src/components/FlowConditionGroupEditor.vue:child.operator': {
    label: '流程条件运算符',
    meaning: '选择顺序流条件属性与目标值的等于、不等于、大小或集合比较方式。',
    example: '>=',
    expectedEffect: '网关判断时按字段类型和该运算符比较，结果为真才允许通过该连线。'
  },
  'src/components/ActionRuleGroupEditor.vue:node.logic': {
    label: '按钮条件组逻辑',
    meaning: '设置同一按钮条件组中的子条件必须全部满足还是满足任一项。',
    example: 'AND',
    expectedEffect: '运行时按 AND 或 OR 汇总子条件，决定按钮可用性。'
  },
  'src/components/ActionRuleGroupEditor.vue:child.type': {
    label: '按钮条件类型',
    meaning: '选择按当前用户关系、流程状态、状态编码、状态分类、记录字段或用户字段判断。',
    example: 'PROCESS_STATE',
    expectedEffect: '条件编辑器和服务端解析器按该类型读取对应上下文数据。'
  },
  'src/components/ActionRuleGroupEditor.vue:child.operator': {
    label: '按钮条件比较运算符',
    meaning: '设置按钮条件使用等于、不等于、包含、集合、为空或大小比较。',
    example: 'IN',
    expectedEffect: '服务端按字段类型执行比较，比较结果参与按钮条件组计算。'
  },
  'src/components/ActionRuleGroupEditor.vue:child.field': {
    label: '按钮条件比较字段',
    meaning: '选择按钮条件从当前记录或当前用户上下文读取的字段，具体来源由条件类型决定。',
    example: 'status',
    expectedEffect: '解析按钮时读取记录的 status，再使用所选运算符与比较值判断按钮是否可用。'
  },
  'src/components/ActionRuleGroupEditor.vue:child.value': {
    label: '按钮条件比较值',
    meaning: '设置按钮条件的目标值；允许的值形态由条件类型和运算符决定。',
    example: 'DRAFT',
    expectedEffect: '记录字段或流程状态与 DRAFT 比较，结果参与按钮隐藏或禁用判断。'
  },
  'src/components/ActionRuleEditorPanel.vue:rule.disabledMessage': {
    label: '按钮禁用提示',
    meaning: '设置启用条件不成立时向用户展示的禁用原因。',
    example: '仅本人未流转草稿可以删除',
    expectedEffect: '按钮在显示条件通过后保留但禁用，并在悬停或操作提示中展示该原因。'
  },
  'src/views/EntityFormDesignByEntity.vue:selectedField.isHidden': {
    label: '默认隐藏',
    meaning: '设置字段在没有模式显示覆盖和联动显示条件时默认隐藏。',
    example: true,
    expectedEffect: '运行时先应用默认隐藏，再叠加模式权限和显示条件决定最终可见性。'
  },
  'src/components/form-designer/FormDesignerSettingsDrawer.vue:form.isDefault': {
    label: '默认表单',
    meaning: '指定当前表单为实体在未明确指定其他表单时的首选表单。',
    example: true,
    expectedEffect: '新增、编辑或查看入口没有指定表单时优先解析该表单的当前已发布配置。'
  },
  'src/components/form-designer/FormNodeValueLinkage.vue:valueLinkageMode': {
    label: '值联动方式',
    meaning: '选择不启用、字段映射或公式计算。',
    configureWhen: '当前字段需要按另一个字段的值回填，或随依赖字段变化重新计算时。',
    skipWhen: '当前字段无需根据其他字段自动赋值时，保持默认的“不启用”。',
    example: 'field',
    expectedEffect: '字段映射按源值匹配规则，公式计算随依赖变化写入表达式结果，不启用时停用当前字段的值联动。'
  },
  'src/components/form-designer/FormNodeValueLinkage.vue:model.formula': {
    label: '计算公式',
    meaning: '使用其他字段值和算术运算计算当前字段值。',
    example: '${quantity} * ${price}',
    expectedEffect: '数量或单价变化时重新计算当前字段。'
  },
  'src/components/form-designer/FormNodeValueLinkage.vue:model.fallback.targetValue': {
    label: '其他值映射',
    meaning: '在普通映射规则全部未命中时设置当前字段的回填值，留空则清空当前字段。',
    example: 'C',
    expectedEffect: '若已配置 1 → A 和 2 → B，源字段输入 3 时当前字段回填 C。'
  },
  'src/components/form-designer/FormNodeValueLinkage.vue:model.fallback.includeEmpty': {
    label: '空值也按其他处理',
    meaning: '允许未填写或已清空的源字段在未命中普通规则时触发其他值映射。',
    example: true,
    expectedEffect: '没有空值的显式映射时，打开空表单或清空源字段也会应用其他值映射。'
  },
  'src/components/form-designer/FormNodeValueLinkage.vue:model.optionsEnabled': {
    label: '启用选项联动',
    meaning: '启用选择类组件基于其他字段值的选项过滤。',
    example: true,
    expectedEffect: '依赖字段变化时重新匹配允许选项集合。'
  },
  'src/components/form-designer/FormNodeValueLinkage.vue:model.dependsOn': {
    label: '依赖字段',
    meaning: '选择选项过滤依赖的来源字段。',
    example: 'request_type',
    expectedEffect: '该字段变化时重新匹配过滤规则。'
  },
  'src/components/ListButtonConfigPanel.vue:row.type': {
    label: '列表按钮类型',
    meaning: '选择按钮执行平台内置动作还是受管理自定义动作。',
    example: 'custom',
    expectedEffect: '内置按钮使用固定平台语义；自定义按钮只能调用已注册处理器或组件。'
  },
  'src/components/ListButtonConfigPanel.vue:row.label': {
    label: '列表按钮名称',
    meaning: '设置列表工具栏或行操作中向用户展示的按钮文案。',
    example: '生成报告',
    expectedEffect: '列表在通过权限和条件解析后显示“生成报告”，不改变按钮动作编码。'
  },
  'src/components/ListButtonConfigPanel.vue:row.key': {
    label: '列表按钮动作编码',
    meaning: '内置按钮选择平台动作稳定键；自定义按钮使用唯一稳定编码关联权限、事件或处理器。',
    example: 'generate_report',
    expectedEffect: '运行时以该编码识别按钮并查找对应事件绑定；发布后改码会形成新的按钮身份。'
  },
  'src/views/EntityDesign.vue:cond.scopeType': {
    label: '权限适用对象类型',
    meaning: '选择权限规则面向全部用户、指定用户、角色、用户组、部门或组织。',
    example: 'ROLE',
    expectedEffect: '权限引擎按该类型解析目标集合并判断当前用户是否适用此规则。'
  },
  'src/views/EntityDesign.vue:cond.operator': {
    label: '权限对象匹配方式',
    meaning: '设置用户拥有的角色或用户组需要命中任一配置项还是全部配置项。',
    example: 'ANY',
    expectedEffect: 'ANY 命中一个对象即成立；ALL 要求当前用户同时属于所有配置对象。'
  },
  'src/views/EntityDesign.vue:permissionForm.statusLimit.values': {
    label: '权限状态值',
    meaning: '选择数据权限状态限制要允许或排除的实体状态编码。',
    example: ['DRAFT', 'PROCESSING'],
    expectedEffect: '权限 SQL 按限制模式只保留或排除这些状态的记录。'
  },
  'src/components/form-designer/FormDesignerSettingsDrawer.vue:formLabelPosition': {
    label: '标签位置',
    meaning: '通过 viewConfig.labelPosition 设置整张表单标签的位置，独立于字段栅格宽度。',
    configureWhen: '需要让标签显示在输入框顶部，或在左侧按左、右方向对齐时配置。',
    skipWhen: '沿用当前标签位置时无需修改；历史表单缺省时保留原布局的位置。',
    example: 'top',
    expectedEffect: '顶部不占横向标签宽度；left、right 使用标签宽度设置。设计画布、预览和发布运行时保持一致。'
  },
  'src/views/EntityFormDesignByEntity.vue:selectedField.fieldLabel': {
    label: '字段标签',
    meaning: '覆盖实体字段在当前表单中的显示标签，不改变实体字段名称。',
    example: '项目负责人',
    expectedEffect: '只有当前表单显示新标签，同一实体的其他表单不受影响。'
  },
  'src/views/EntityFormDesignByEntity.vue:selectedComponentConfig': {
    label: '组件属性',
    meaning: '编辑当前节点支持的结构化组件参数。',
    example: '{"clearable":true}',
    expectedEffect: '发布后运行时组件按受支持参数渲染，未知参数由组件策略忽略。'
  },
  'src/views/EntityFormDesignByEntity.vue:viewConfig.customComponentProps': {
    label: '自定义表单组件参数'
  },
  'src/components/form-designer/FormDesignerSettingsDrawer.vue:viewConfig.actionBar': {
    label: '表单按钮配置',
    meaning: '配置内置按钮覆盖和表单级自定义按钮。',
    example: '{"version":1,"customButtons":[]}',
    expectedEffect: '发布后新增、编辑、查看和审批弹窗由统一操作栏解析按钮。'
  },
  'src/components/form-designer/FormDesignerSettingsDrawer.vue:viewConfig.inputParameterSchema': {
    label: '子表单输入参数契约',
    meaning: '声明当前表单作为子表单使用时允许父表单传入的运行参数及类型约束。',
    configureWhen: '当前表单会被其他表单作为子表单引用，并且数据源、联动或事件需要读取父表单业务参数时配置。',
    skipWhen: '子表单只依赖自身字段和系统自动维护的父子关系外键时无需配置。',
    example: {
      type: 'object',
      required: ['projectId'],
      properties: {
        projectId: {
          type: 'string',
          title: '项目ID'
        }
      }
    },
    expectedEffect: '发布快照冻结参数 Schema；父表单只能映射已声明参数，提交时服务端重新计算并校验参数类型和必填项。'
  },
  'src/components/form-designer/FormInputParameterEditor.vue:row.name': {
    label: '参数中文名称',
    meaning: '设置子表单输入参数在设计器和校验提示中的中文名称。',
    example: '项目ID',
    expectedEffect: '父表单配置参数映射及提交校验报错时显示该中文名称，参数身份仍由编码决定。'
  },
  'src/components/form-designer/FormInputParameterEditor.vue:row.code': {
    label: '参数编码',
    meaning: '设置子表单运行时通过 params 读取参数的稳定编码。',
    example: 'projectId',
    expectedEffect: '子表单数据源、联动和事件可通过 params.projectId 读取父表单传入的可信值。'
  },
  'src/components/form-designer/FormInputParameterEditor.vue:row.type': {
    label: '参数类型',
    meaning: '声明输入参数必须符合的 JSON Schema 类型。',
    example: 'string',
    expectedEffect: '发布与提交时校验父表单映射结果；类型不匹配时给出中文错误并阻止继续处理。'
  },
  'src/components/form-designer/FormInputParameterEditor.vue:row.required': {
    label: '参数必填',
    meaning: '声明子表单运行时是否必须取得该输入参数。',
    example: true,
    expectedEffect: '必填参数没有映射值且没有默认值时阻止父表单发布或业务提交。'
  },
  'src/components/form-designer/FormInputParameterEditor.vue:row.defaultValue': {
    label: '参数默认值',
    meaning: '设置父表单没有传入有效值时使用的参数默认值。',
    example: 'DEFAULT_PROJECT',
    expectedEffect: '运行时参数缺失时使用该默认值，默认值仍需满足已声明的参数类型。'
  },
  'src/components/form-designer/FormInputParameterEditor.vue:row.description': {
    label: '参数说明',
    meaning: '说明输入参数的业务用途和父表单应传入的内容。',
    example: '当前业务所属项目的主键ID',
    expectedEffect: '父表单配置参数映射时展示该说明，帮助配置人员选择正确来源。'
  },
  'selectedField.subListShowSearch': {
    meaning: '控制子列表顶部是否显示查询条件区域。',
    expectedEffect: '开启后用户可按已发布列表的查询字段筛选嵌入记录；关闭后直接展示当前查询结果。'
  },
  'selectedField.subListShowPagination': {
    meaning: '控制子列表底部是否显示分页控件。',
    expectedEffect: '开启后用户可切换页码并按配置的分页大小加载记录；关闭后不展示分页操作。'
  },
  'selectedField.subListShowToolbar': {
    meaning: '控制子列表是否显示已发布列表的顶部工具栏动作。',
    expectedEffect: '开启后按权限和适用条件展示列表工具栏按钮；关闭后不渲染这些顶部动作。'
  },
  'selectedField.subListShowRowActions': {
    meaning: '控制子列表是否显示每条记录对应的行操作。',
    expectedEffect: '开启后逐行解析并展示有权限的操作按钮；关闭后不渲染行操作列。'
  },
  'selectedField.subListPageSize': {
    meaning: '设置子列表每页默认加载的记录数量。',
    example: 10,
    expectedEffect: '启用分页时按该数量请求和展示记录，并据此计算总页数。'
  },
  'selectedField.subListMaxHeight': {
    meaning: '设置子列表内容区域允许使用的最大高度，单位为像素。',
    example: 420,
    expectedEffect: '记录内容超过该高度时列表区域内部滚动，避免撑开父表单布局。'
  },
  'src/components/form-designer/FormNodeDataSettings.vue:selectedSubFormActionBar': {
    label: '子表单内置按钮外观',
    meaning: '设置子表单新增和删除按钮的名称、图标、主题及操作栏位置，保存到 componentProps.subFormConfig.actionBar。',
    configureWhen: '需要把新增按钮改为业务名称或调整操作栏位置和间距时配置。',
    skipWhen: '沿用平台默认按钮外观时无需配置；此处不能增加动作或修改权限。',
    example: { position: 'BOTTOM', align: 'LEFT', gap: 8, buttons: { add: { label: '添加费用明细', icon: 'Plus', buttonType: 'primary' } } },
    expectedEffect: '示例在子表单底部显示“添加费用明细”；删除按钮仍跟随对应子行，原有权限、只读状态和行数限制继续生效。'
  },
  'src/components/form-designer/FormNodeDataSettings.vue:selectedParameterContract': {
    label: '子表单参数传递',
    meaning: '把父记录字段、父记录ID、可信运行上下文或固定值映射为子表单运行参数和子字段初始值。',
    configureWhen: '子表单声明了输入参数，或新增子行需要从父表单带入业务字段时配置。',
    skipWhen: '子表单不需要父级业务参数且子字段由用户自行填写时无需配置；关系外键始终由系统自动维护。',
    example: {
      version: 1,
      parameterMapping: {
        projectId: 'parent.data.project_id'
      },
      fieldInitializationMapping: {
        source_dept_id: 'parent.data.dept_id'
      }
    },
    expectedEffect: '运行参数通过 params 使用且不落库；子字段只在空值时初始化，已有非空内容不会被父字段变化覆盖。'
  },
  'src/components/form-designer/FormNodeDataSettings.vue:selectedSubListParameterContract': {
    label: '子列表参数传递',
    meaning: '把父记录字段、父记录ID、可信运行上下文或固定值映射为嵌入列表的查询参数。',
    configureWhen: '嵌入列表需要按当前父记录或表单上下文限定查询范围时配置。',
    skipWhen: '嵌入列表查询不依赖父表单数据，或已发布列表自身条件足以确定数据范围时无需配置。',
    example: {
      version: 1,
      parameterMapping: {
        projectId: 'parent.data.project_id'
      }
    },
    expectedEffect: '运行时先解析父表单映射，再把可信参数传给已发布列表查询；映射缺失或类型不符时阻止错误查询。'
  },
  'src/components/FormButtonConfigPanel.vue:row.label': {
    label: '表单按钮名称',
    meaning: '设置当前表单自定义按钮向用户展示的文案。',
    example: '生成报告',
    expectedEffect: '按钮在适用模式和位置中显示“生成报告”，运行时身份仍由稳定编码决定。'
  },
  'src/components/FormButtonConfigPanel.vue:row.key': {
    label: '表单按钮稳定编码',
    meaning: '设置表单内唯一且发布后保持不变的按钮技术标识，用于事件绑定和版本差异。',
    example: 'generate_report',
    expectedEffect: '运行时以 ownerFormId:generate_report 识别按钮并解析 FORM_BUTTON_CLICK 事件。'
  },
  'src/components/FormButtonConfigPanel.vue:row.slotKey': {
    label: '动作插槽',
    meaning: '选择当前表单中已存在的 ACTION_SLOT 节点稳定键，仅在按钮位置为动作插槽时使用。',
    example: 'record_actions',
    expectedEffect: '按钮渲染在 record_actions 插槽；插槽不存在时发布校验会拒绝该引用。'
  },
  'src/components/ListButtonConfigPanel.vue:advancedButton.targetFormMode': {
    meaning: '选择行按钮打开目标表单时使用查看模式还是编辑模式。',
    example: 'VIEW',
    expectedEffect: '选择 VIEW 时以只读详情打开当前记录；选择 EDIT 时进入可提交修改的编辑表单。'
  },
  'src/components/ListButtonConfigPanel.vue:advancedButton.mappedFieldCode': {
    label: '功能映射',
    meaning: '选择点击后执行本按钮动作的字段，使用字段编码保存；全部字段均可选择，不按是否展示过滤。',
    configureWhen: '希望用户点击名称、编号等单元格即可执行查看或其他行按钮动作时配置。',
    skipWhen: '只需要操作列按钮入口时留空；自定义组件按钮暂不支持。',
    example: 'name',
    expectedEffect: '名称内容显示为蓝色并执行同一行按钮动作；权限与适用条件跟随原按钮，每个字段只允许一个映射。'
  },
  'src/components/ListButtonConfigPanel.vue:advancedButton.hideWhenMapped': {
    label: '映射后隐藏按钮',
    meaning: '控制功能映射产生单元格入口后，是否隐藏操作列中的原按钮。',
    configureWhen: '已通过单元格提供操作入口，不希望操作列重复显示同一按钮时开启。',
    skipWhen: '希望同时保留按钮入口时使用默认关闭状态。',
    example: true,
    expectedEffect: '名称可点击且原按钮隐藏；映射字段未展示或映射被清空时恢复按钮。隐藏不会停用动作。'
  },
  'src/views/EntityListConfigDesign.vue:configInfo.selectionMode': {
    meaning: '控制普通列表是否提供勾选入口，只保留不可选择和可选择。',
    example: 'MULTIPLE',
    expectedEffect: '可选择允许勾选多条；选择模式独立设置，工具栏按钮不会自动开启勾选。配置者需确保按钮条数要求与列表设置匹配。选择器模式由调用方独立设置。'
  },
  'src/views/EntityListConfigDesign.vue:selectedListTemplateId': {
    meaning: '选择一个已发布的列表列模板，用它初始化当前列的高级配置。',
    configureWhen: '新建列表列或希望复用既有列的数据源、查询和渲染配置时选择。',
    skipWhen: '当前列需要独立配置，或不希望复制任何模板内容时无需选择。',
    example: 'LIST_COLUMN_TEMPLATE_001',
    expectedEffect: '选择后把模板快照复制到当前列；保存后当前列独立维护，模板后续修改不会反向覆盖。'
  },
  'src/components/FormButtonConfigPanel.vue:advancedButton.confirm.message': {
    label: '按钮确认提示',
    meaning: '设置自定义按钮开启二次确认后，执行事件链前显示的确认文案。',
    example: '确认生成报告？',
    expectedEffect: '用户确认后才继续校验和执行事件；取消确认不会触发按钮事件。'
  },
  'src/components/FormButtonConfigPanel.vue:advancedButton.buttonAppearance': {
    label: '按钮外观',
    meaning: '选择自定义按钮的默认、朴素、圆角或圆形外观；四种外观互斥。',
    example: 'ROUND',
    expectedEffect: '运行时只启用对应的 Element Plus 外观属性；不会改变按钮类型、权限、事件或显示与启用条件。'
  },
  'src/components/LinkageConfigPanel.vue:config.visibilityEnabled': {
    label: '启用显示条件'
  },
  'src/components/LinkageConfigPanel.vue:config.disabledEnabled': {
    label: '启用禁用条件'
  },
  'src/components/LinkageConfigPanel.vue:config.requiredEnabled': {
    label: '启用必填条件'
  },
  'src/components/LinkageConfigPanel.vue:config.visibilityLogic': {
    label: '显示条件逻辑',
    meaning: '设置多条显示条件按全部满足还是任一满足计算。',
    example: 'AND',
    expectedEffect: '字段可见性按 AND 或 OR 汇总条件结果。'
  },
  'src/views/EntityListConfigDesign.vue:toolbarButtons': {
    label: '工具栏按钮',
    meaning: '维护列表顶部的新增、批量或自定义动作集合。',
    example: '[{"key":"create","enabled":true}]',
    expectedEffect: '运行时列表顶部按权限、条件和顺序展示这些动作。'
  },
  'src/views/EntityListConfigDesign.vue:rowActionButtons': {
    label: '行操作按钮',
    meaning: '维护每条记录右侧的查看、编辑和自定义动作集合。',
    example: '[{"key":"view","enabled":true}]',
    expectedEffect: '运行时逐行解析权限和可用条件后展示操作。'
  },
  'src/views/EntityListConfigDesign.vue:editingDataSourceConfig': {
    label: '字段数据源参数',
    meaning: '编辑列表字段绑定数据源的结构化参数。',
    example: '{"usage":"LIST_COLUMN"}',
    expectedEffect: '字段选项或展示值按绑定数据源及输入输出映射解析。'
  },
  'src/views/EntityListConfigDesign.vue:editingRenderConfig': {
    label: '字段渲染参数',
    meaning: '编辑列表单元格渲染组件的结构化参数。',
    example: '{"format":"YYYY-MM-DD"}',
    expectedEffect: '发布后对应列按渲染组件和参数展示。'
  },
  'src/views/EntityDesign.vue:selectedField.validateRules': {
    label: '字段校验规则'
  },
  'src/views/EntityDesign.vue:cond.includeSubDept': {
    label: '包含下级组织'
  },
  'src/components/FlowConditionGroupEditor.vue:group.logic': {
    label: '条件组逻辑',
    meaning: '设置当前条件组内的子条件全部满足或任一满足。',
    example: 'AND',
    expectedEffect: '条件表达式按所选逻辑组合，直接影响顺序流是否命中。'
  },
  'src/components/FlowConditionGroupEditor.vue:child.value': {
    label: '流程条件目标值',
    meaning: '设置顺序流条件要比较的目标值，字段为选项时从实体选项中选择。',
    example: 'APPROVED',
    expectedEffect: '流程变量或实体字段与 APPROVED 比较为真时，该子条件命中并参与连线选择。'
  },
  'src/components/NodeConfigPanel.vue:restForm.body': {
    label: '请求体'
  },
  'src/components/ui-config/EventBindingEditor.vue:step.inputRows': {
    label: '输入映射',
    meaning: '把表单、记录、用户或流程上下文映射为接口操作输入。',
    example: '[{"targetPath":"recordId","sourcePath":"record.id"}]',
    expectedEffect: '事件执行前按映射构造受管理接口的请求参数。'
  },
  'src/components/ui-config/EventBindingEditor.vue:step.outputRows': {
    label: '输出映射',
    meaning: '把接口操作结果映射回字段或事件结果。',
    example: '[{"targetPath":"formData.status","sourcePath":"data.status"}]',
    expectedEffect: '接口成功后按映射批量更新表单或返回结果。'
  },
  'src/components/ui-config/EventBindingEditor.vue:step.conditionOperator': {
    label: '步骤条件运算符'
  },
  'src/components/ui-config/EventBindingEditor.vue:step.conditionBoolean': {
    label: '步骤条件布尔值'
  },
  'src/components/ActionRuleGroupEditor.vue:child.relation': {
    label: '当前用户关系'
  },
  'src/components/EventConfigPanel.vue:drafts[item.name].mode': {
    label: '字段事件处理方式',
    meaning: '为组件声明的当前事件选择直接执行代码片段，或调用已注册的固定版本处理函数。',
    configureWhen: '字段事件需要执行前端交互时选择适合的实现方式。',
    skipWhen: '无需处理该事件时清空配置；嵌入页面不执行字段前端脚本。',
    example: 'function',
    expectedEffect: '选择 function 后保存处理函数名称和版本；选择 body 则保存代码片段，均在对应字段事件触发时执行。'
  },
  'src/components/EventConfigPanel.vue:drafts[item.name].handlerKey': {
    label: '字段事件处理函数',
    meaning: '选择已注册且支持当前字段与事件的处理函数，并以名称和固定版本保存。',
    configureWhen: '处理方式为 function，并且相同前端行为需要跨字段复用时选择。',
    skipWhen: '使用代码片段或无需处理当前事件时无需选择。',
    example: 'trimText@1',
    expectedEffect: '事件触发时调用 trimText 的版本 1，去除文本首尾空格并回填；函数缺失或不适用时拒绝保存。'
  },
  'src/components/ui-config/EventBindingEditor.vue:step.clientPrevalidate': {
    label: '浏览器预校验',
    meaning: '允许 BEFORE_SUBMIT 数据源在浏览器中提前校验，服务端仍执行最终校验。',
    example: true,
    expectedEffect: '同时声明无副作用后，提交前先在浏览器调用数据源并尽早提示错误。'
  },
  'src/components/ui-config/EventBindingEditor.vue:step.sideEffectFree': {
    label: '无副作用',
    meaning: '声明该提交前数据源不会写库、发消息或产生外部副作用。',
    example: true,
    expectedEffect: '只有与浏览器预校验同时开启时客户端才允许调用；虚假声明可能造成重复执行风险。'
  },
  'src/components/EventConfigPanel.vue:drafts[item.name].code': {
    label: '字段事件代码片段',
    meaning: '为组件声明的当前事件编写前端代码，可读取 value、field、selection 和 event，并通过提供的回填方法修改字段值。',
    configureWhen: '处理方式为 body，且需要在字段事件发生后执行当前表单专用的前端交互时配置。',
    skipWhen: '结构化联动或已注册处理函数已能满足需求时无需编写。',
    example: "setValue(String(value ?? '').trim())",
    expectedEffect: '示例把当前文本去除首尾空格后回填；脚本返回值不会自动回填，异步等待最多 5 秒，服务端校验仍独立执行。'
  }
})

const EVIDENCE_BY_AREA = Object.freeze({
  '实体字段与数据权限': 'src/shared/__tests__/entity-validation-rules.spec.js；workflow-entity EntityFieldValidationRuleServiceTest；workflow-app PermissionSqlBuilderTest / DataPermissionEngineTest',
  '列表设计': 'src/shared/__tests__/list-fixed-filters.spec.js；src/shared/__tests__/list-config-design.spec.js；workflow-app EntityListIncrementalConfigurationTest / EntityListConfigurationValidatorTest',
  '列表按钮': 'src/shared/__tests__/list-config-design.spec.js；src/shared/__tests__/form-actions.spec.js',
  '表单设计': 'src/shared/__tests__/form-node-property-schema.spec.js；src/shared/__tests__/form-node-drag.spec.js；workflow-entity EntityFormNodePropertyPolicyTest / EntityFormNodeServicePropertyPolicyTest',
  '表单设置': 'src/shared/__tests__/form-actions.spec.js；workflow-app EntityFormConfigurationValidatorTest / EntityFormRuntimeServiceTest',
  '表单节点数据绑定': 'src/shared/__tests__/form-node-property-schema.spec.js；workflow-entity EntityFormNodeServicePropertyPolicyTest',
  '表单生命周期事件': 'src/components/ui-config/__tests__/eventStepModel.spec.js；workflow-app PublishedFormSubmissionServiceTest',
  '表单按钮': 'src/shared/__tests__/form-actions.spec.js；workflow-entity EntityFormActionConfigPolicyTest',
  '表单字段联动': 'src/shared/__tests__/form-field-linkage.spec.js、src/shared/__tests__/form-field-state-conditions.spec.js',
  '字段前端脚本事件': 'src/shared/__tests__/field-event-scripts.spec.js',
  '实体选择后回填': 'src/shared/__tests__/entity-selection-mapping.spec.js',
  '表单与列表发布': 'workflow-app UiConfigReleaseServiceTest',
  '实体数据版本': 'workflow-entity EntityVersionConfigurationServiceV2Test / EntityRecordSnapshotServiceV2Test / EntityRecordVersionComparisonServiceTest',
  '流程条件': 'src/utils/__tests__/flowConditionGroups.spec.js',
  '流程节点': 'src/shared/process-config/index.js；workflow-app ProcessBpmnPublishSanitizerTest / EntityFormResolveServiceTest / ProcessCcRuntimeServiceTest / ProcessCcEventListenerTest',
  '流程动作': 'workflow-app FlowActionEngineEventListenerTest / FlowActionExecutionProcessorTest',
  '事件绑定': 'src/components/ui-config/__tests__/interfaceExtensionModel.spec.js；workflow-entity UiEventBindingServiceRevisionTest',
  '任务 SLA': 'workflow-app TaskSlaPolicyServiceTest',
  '工作日历': 'workflow-app WorkCalendarCalculatorTest'
})

const USAGE_CONTEXT_BY_AREA = Object.freeze({
  '实体基础与状态': [
    '创建或维护实体，且生命周期、流程绑定或状态定义与现有约定不同时',
    '实体沿用现有生命周期、流程绑定和状态定义时'
  ],
  '实体字段与数据权限': [
    '实体字段结构、编号、校验规则或不同用户的数据访问范围需要区别于默认约定时',
    '字段使用类型默认值且所有有权用户的数据范围一致时'
  ],
  '数据权限模拟（验证输入，不发布）': [
    '需要检查某条规则对指定人员生成的数据条件和适用对象匹配结果时',
    '仅检查当前登录用户时无需选择，清空选择即可恢复当前登录用户'
  ],
  '列表设计': [
    '当前实体需要独立调整查询条件、展示列、数据范围、排序或列表交互时',
    '实体使用平台生成的默认列表即可时'
  ],
  '列表按钮': [
    '列表需要补充或覆盖工具栏、批量操作或行级业务动作时',
    '平台内置列表按钮已经覆盖全部操作时'
  ],
  '按钮适用条件': [
    '同一按钮只允许在特定用户关系、流程状态、实体状态或字段值下使用时',
    '按钮通过权限校验后在所有记录上都可使用时'
  ],
  '表单定义': [
    '实体需要新增一张用途独立或基础属性不同的表单时',
    '实体只使用已有默认表单且基础属性无需调整时'
  ],
  '表单设计': [
    '当前表单的布局、字段呈现或节点组件需要区别于实体和组件默认值时',
    '表单完全沿用实体字段和内置组件的默认呈现时'
  ],
  '表单设置': [
    '当前表单需要单独控制基础属性、运行行为、扩展参数或操作栏时',
    '当前表单沿用平台表单约定且没有表单级扩展时'
  ],
  '表单节点数据绑定': [
    '容器、子表单、重复器或动作插槽需要绑定特定实体、表单身份或数据路径时',
    '节点只展示静态内容，或使用当前表单的直接字段绑定时'
  ],
  '表单生命周期事件': [
    '提交前处理需要提前校验或在服务端计算预览时',
    '提交步骤仅在正式保存时执行时'
  ],
  '表单按钮': [
    '平台默认表单按钮不足以完成当前表单的业务操作或摆放要求时',
    '新增、编辑、查看和审批均可直接使用平台默认操作栏时'
  ],
  '表单字段联动': [
    '字段的可见、必填、禁用、取值或候选项需要随其他字段动态变化时',
    '字段状态和值不依赖表单中的其他字段时'
  ],
  '字段前端脚本事件': [
    '组件声明的事件触发后需要执行前端交互或字段回填时',
    '使用结构化联动即可满足需求，或目标页面为嵌入页面时'
  ],
  '实体选择后回填': [
    '单选实体选中记录后，需要把关联实体的其他属性写入当前表单字段时',
    '选择后只保存引用实体 ID 和显示名称，不需要带出其他属性时'
  ],
  '实体数据版本': [
    '实体记录需要保留变更快照、差异、回滚目标或按场景控制版本行为时',
    '实体不需要记录级版本审计和回滚能力时'
  ],
  '数据版本模拟（验证输入，不保存）': [
    '保存触发器与固化范围前，需要用假设记录验证触发匹配或用样例记录预览范围时',
    '不做交互模拟和范围预览，或自动化测试已覆盖当前触发器与范围规则时'
  ],
  '表单与列表发布': [
    '草稿配置需要形成正式快照，或兼容修复需要作用于允许的活动版本时',
    '仍在编辑草稿，尚不准备让运行时使用本次修改时'
  ],
  '流程定义与发布': [
    '创建流程、调整流程元数据，或把设计草稿发布为可启动版本时',
    '现有流程定义和发布版本无需变化时'
  ],
  '流程节点': [
    '当前 BPMN 节点的办理人、表单、审批、知会、服务调用、状态或 SLA 行为需要区别于节点默认值时',
    '节点使用类型默认行为即可，或当前节点类型不具备对应能力时'
  ],
  '流程条件': [
    '网关或顺序流需要依据流程变量、实体字段或上下文数据决定流向时',
    '该连线无条件通过，或由其他连线承担分支判断时'
  ],
  '流程动作': [
    '流程生命周期事件需要调用受控处理器更新业务数据、发消息或执行集成动作时',
    '流程仅使用引擎默认行为，不需要附加业务动作时'
  ],
  '流程动作扩展定义': [
    '需要注册或限制可供流程设计器选择的动作处理器时',
    '只使用平台现有动作处理器且无需调整可见范围时'
  ],
  '事件绑定': [
    '表单、列表或流程事件需要按顺序调用受管理接口，并处理条件、输入或输出映射时',
    '事件只执行平台默认处理，不需要外部接口步骤时'
  ],
  '任务 SLA': [
    '用户任务存在响应、完成、暂停、升级或重复提醒的时限要求时',
    '任务没有服务时限和超时提醒要求时'
  ],
  '工作日历': [
    'SLA、超时或期限计算需要遵循企业工作时段、节假日或组织差异时',
    '全部时限按自然时间计算，或系统默认日历已满足要求时'
  ]
})

function attrValue(node, name) {
  const prop = (node.props || []).find(item =>
    item.type === NodeTypes.ATTRIBUTE && item.name === name
  )
  return prop?.value?.content || ''
}

function hasAttribute(node, name) {
  return (node.props || []).some(item =>
    item.type === NodeTypes.ATTRIBUTE && item.name === name
  )
}

function directive(node, name) {
  return (node.props || []).find(item =>
    item.type === NodeTypes.DIRECTIVE && item.name === name
  )
}

function visibleText(node) {
  return (node.children || []).map(child => {
    if (child.type === NodeTypes.TEXT) return child.content.trim()
    if (child.type === NodeTypes.ELEMENT) return visibleText(child)
    return ''
  }).filter(Boolean).join(' ')
}

function descendantAttribute(node, name) {
  for (const child of node.children || []) {
    if (child.type !== NodeTypes.ELEMENT) continue
    const value = attrValue(child, name)
    if (value) return value
    const nested = descendantAttribute(child, name)
    if (nested) return nested
  }
  return ''
}

function contextLabel(node) {
  const labelSlot = (node.children || []).find(child =>
    child.type === NodeTypes.ELEMENT
      && child.tag === 'template'
      && directive(child, 'slot')?.arg?.content === 'label'
  ) || { children: [] }
  return attrValue(node, 'label')
    || visibleText(labelSlot)
    || descendantAttribute(labelSlot, 'label')
}

function modelControls(file) {
  const absolute = path.join(ROOT, file)
  const fileSource = readFileSync(absolute, 'utf8')
  const { descriptor } = parseSfc(fileSource, { filename: file })
  if (!descriptor.template) return []
  const scriptSource = [
    descriptor.script?.content || '',
    descriptor.scriptSetup?.content || ''
  ].join('\n')
  const requiredRuleProps = new Set(
    [...scriptSource.matchAll(
      /(?:^|\n)\s*([A-Za-z_$][\w$]*)\s*:\s*\[\s*\{\s*required\s*:\s*true/g
    )].map(match => match[1])
  )
  const ast = baseParse(descriptor.template.content)
  const controls = []

  function visit(node, context = {}) {
    if (node.type !== NodeTypes.ELEMENT) {
      for (const child of node.children || []) visit(child, context)
      return
    }
    const ownLabel = ['el-form-item', 'el-table-column'].includes(node.tag)
      ? contextLabel(node)
      : ''
    const ownProp = node.tag === 'el-form-item' ? attrValue(node, 'prop') : ''
    const nextContext = {
      ...context,
      ...(ownLabel ? { label: ownLabel } : {}),
      ...(ownProp ? { prop: ownProp } : {}),
      required: context.required
        || hasAttribute(node, 'required')
        || attrValue(node, 'required') === 'true'
        || requiredRuleProps.has(ownProp)
    }
    const model = directive(node, 'model')
    if (model?.exp?.content) {
      const options = []
      const collectOptions = item => {
        if (
          item.type === NodeTypes.ELEMENT
          && ['el-option', 'el-radio', 'el-radio-button'].includes(item.tag)
        ) {
          const value = attrValue(item, 'value')
          const label = attrValue(item, 'label') || visibleText(item)
          if (value || label) options.push({ value, label })
        }
        for (const child of item.children || []) collectOptions(child)
      }
      collectOptions(node)
      const sourceToken = model.exp.content.trim()
      // 相对职务弹窗编辑草稿，配置目录仍按确认后写入的节点字段建立索引。
      const binding = file === 'src/components/NodeConfigPanel.vue'
        ? sourceToken.replace(/^relativePositionDraft\./, 'assigneeForm.relativePosition.')
        : sourceToken
      controls.push({
        binding,
        sourceToken,
        component: node.tag,
        label: nextContext.label || attrValue(node, 'placeholder') || model.exp.content.trim(),
        placeholder: attrValue(node, 'placeholder'),
        type: attrValue(node, 'type'),
        required: Boolean(nextContext.required),
        options,
        line: (descriptor.template.loc.start.line || 1) + (node.loc.start.line || 1) - 1
      })
    }
    for (const child of node.children || []) visit(child, nextContext)
  }

  visit(ast)
  return controls
}

function terminalKey(binding) {
  return String(binding).split('.').at(-1).replace(/\W+/g, '')
}

function controlOverride(group, binding) {
  return CONTROL_OVERRIDES[`${group.file}:${binding}`]
    || CONTROL_OVERRIDES[binding]
    || {}
}

function inferredGuidance(control, binding, label) {
  const key = terminalKey(binding)
  const lower = key.toLowerCase()
  const optionExample = control.options.find(item => item.value && item.value !== 'false')?.value
  if (
    control.component === 'el-switch'
    || control.component === 'el-checkbox'
    || /^(is|has|allow|include|pause)/i.test(key)
    || /(enabled|readonly|required|hidden|collapsible|border|stripe|showindex|showinlist|isquery|defaultflag|link|async|editable)$/i.test(key)
  ) {
    return [
      `控制“${label}”是否启用。`,
      true,
      `开启后启用“${label}”对应能力；关闭后该能力不参与运行。`
    ]
  }
  if (/(mapping|parameters|params|config|headers|queryparams|body|text|json|rows)$/i.test(key)) {
    return [
      `配置“${label}”所需的结构化内容或映射规则。`,
      control.type === 'textarea' ? '{"key":"value"}' : '已配置结构',
      `保存并发布后，运行时解析“${label}”并用于数据转换、调用或展示。`
    ]
  }
  if (/(expression|formula|condition)$/i.test(key)) {
    return [
      `设置“${label}”的受控表达式或判断条件。`,
      '${amount > 10000}',
      `运行时计算表达式，并用结果决定“${label}”对应行为。`
    ]
  }
  if (/(code|key)$/i.test(key)) {
    return [
      `设置“${label}”的稳定编码，供发布版本和跨配置引用。`,
      lower.includes('status') ? 'PENDING' : 'stable_code',
      `保存后其他配置和运行时通过该编码识别“${label}”。`
    ]
  }
  if (/(ids|users|groups|roles|targetids|values|channels|timings|modes|sourcetypes|operationtypes|businessintents)$/i.test(key)) {
    return [
      `选择“${label}”对应的一组值。`,
      optionExample ? [optionExample] : ['VALUE'],
      `运行时按所选集合解析“${label}”，未选值不会参与匹配或执行。`
    ]
  }
  if (/(id|field|path)$/i.test(key)) {
    return [
      `选择或填写“${label}”引用的对象、字段或数据路径。`,
      optionExample || 'record_id',
      `运行时通过该引用定位“${label}”对应数据。`
    ]
  }
  if (/(type|mode|source|strategy|policy|timing|channel|operator|logic|direction|position|placement|phase|action|basis)$/i.test(key)) {
    return [
      `选择“${label}”采用的处理方式。`,
      optionExample || 'DEFAULT',
      `运行时按所选方式执行“${label}”，不同选项会改变处理路径。`
    ]
  }
  if (/(count|minutes|hours|size|length|width|precision|priority|order|index|span|offset|retries)$/i.test(key)) {
    return [
      `设置“${label}”的数值限制、顺序或容量。`,
      10,
      `运行时和校验逻辑使用该数值约束“${label}”。`
    ]
  }
  if (/(name|label|title|summary|documentation|subject|content|message|description)$/i.test(key)) {
    return [
      `设置“${label}”的显示文案或说明。`,
      control.placeholder
        ? control.placeholder.replace(/^(请输入|如[：:]?|例如[：:]?)/, '').trim()
        : '示例文案',
      `设计器、运行页面或通知内容会显示该“${label}”文案。`
    ]
  }
  if (/(value|defaultvalue)$/i.test(key)) {
    return [
      `设置“${label}”使用的业务值。`,
      optionExample || 'VALUE',
      `运行时把该值用于“${label}”的比较、初始化或参数传递。`
    ]
  }
  return [
    `设置“${label}”在当前配置中的业务参数。`,
    optionExample
      || (control.type === 'textarea' ? '示例文本' : '已配置值'),
    `保存并发布后，运行时在${label}相关场景读取并应用该参数。`
  ]
}

function humanizeBinding(binding) {
  return String(binding)
    .replaceAll(/([a-z0-9])([A-Z])/g, '$1 $2')
    .replaceAll('.', ' / ')
}

function inferredExample(control, binding) {
  const guidance = KEY_GUIDANCE[terminalKey(binding)]
  if (guidance) return guidance[1]
  if (control.placeholder) {
    const placeholder = control.placeholder.replace(/^(请输入|请选择|如[：:]?|例如[：:]?)/, '').trim()
    if (placeholder && !placeholder.includes('{{')) return placeholder
  }
  const option = control.options.find(item => item.value && item.value !== 'false')
  if (option) return option.value
  if (control.component === 'el-switch') return true
  if (control.component === 'el-checkbox') return true
  if (control.component.includes('input-number')) return 10
  if (control.component.includes('date')) return '2026-08-01'
  if (control.type === 'textarea') return '{"key":"value"}'
  if (control.component.includes('checkbox-group')) return ['VALUE']
  if (control.component.includes('select')) return '已选择项'
  return '已配置值'
}

function narrative(control, group) {
  const key = terminalKey(control.binding)
  const guidance = KEY_GUIDANCE[key]
  const override = controlOverride(group, control.binding)
  const label = override.label || control.label || humanizeBinding(control.binding)
  const inferred = inferredGuidance(control, control.binding, label)
  const meaning = override.meaning || guidance?.[0] || inferred[0]
  const expectedEffect = override.expectedEffect || guidance?.[2] || inferred[2]
  const validationOnly = group.area.includes('不发布') || group.area.includes('不保存')
  const [usageContext, skipContext] = USAGE_CONTEXT_BY_AREA[group.area] || [
    `当前功能需要单独调整“${label}”时`,
    `当前功能沿用平台默认“${label}”时`
  ]
  const actionDescription = meaning.replace(/[。；]+$/, '')
  const defaultConfigureWhen = control.required
    ? `创建或维护${group.area}时必须配置“${label}”。`
    : `${usageContext}，${actionDescription}。`
  const defaultSkipWhen = control.required
    ? `该字段属于必填配置；只有不使用对应功能时才不涉及，已启用配置不能留空。`
    : `${skipContext}，且“${label}”不需要单独覆盖时无需配置。`
  return {
    label,
    meaning,
    configureWhen: override.configureWhen || (validationOnly
      ? `当需要在正式保存或发布前验证“${label}”的匹配或转换结果时填写。`
      : defaultConfigureWhen),
    skipWhen: override.skipWhen || (validationOnly
      ? `该值只用于当前模拟，不会写入正式配置；不做验证时无需填写。`
      : defaultSkipWhen),
    example: override.example ?? guidance?.[1] ?? inferred[1] ?? inferredExample(control, control.binding),
    expectedEffect
  }
}

export function buildConfigurationReference() {
  const entries = []
  for (const group of CONFIGURATION_SOURCES) {
    const controls = modelControls(group.file)
      .filter(control => group.patterns.some(pattern => pattern.test(control.binding)))
    const unique = new Map()
    for (const control of controls) {
      const key = `${group.file}:${control.binding}`
      if (!unique.has(key)) unique.set(key, control)
    }
    for (const control of unique.values()) {
      const details = narrative(control, group)
      entries.push({
        id: `${group.file.replaceAll(/[/.]/g, '-')}:${control.binding}`,
        domain: group.domain,
        area: group.area,
        label: details.label,
        location: configurationLocation({
          domain: group.domain,
          area: group.area,
          file: group.file,
          binding: control.binding
        }),
        binding: control.binding,
        component: control.component,
        source: `${group.file}:${control.line}`,
        sourceToken: control.sourceToken,
        ...details,
        verification: EVIDENCE_BY_AREA[group.area]
          || `静态闭环：${group.file} 控件绑定、保存路径审计与前端构建`
      })
    }
  }
  return [...entries, ...STRUCTURED_CONFIGURATIONS].sort((a, b) =>
    a.domain.localeCompare(b.domain, 'zh-CN')
      || a.area.localeCompare(b.area, 'zh-CN')
      || a.source.localeCompare(b.source, 'zh-CN')
  )
}

export function configurationSourceCoverage() {
  const files = [...new Set(CONFIGURATION_SOURCES.map(group => group.file))]
  return files.map(file => {
    const groups = CONFIGURATION_SOURCES.filter(group => group.file === file)
    const all = modelControls(file)
    const included = all.filter(control =>
      groups.some(group => group.patterns.some(pattern => pattern.test(control.binding)))
    )
    const ignorePatterns = (IGNORED_UI_BINDINGS[file] || []).map(pattern => new RegExp(pattern))
    const ignored = all.filter(control =>
      ignorePatterns.some(pattern => pattern.test(control.binding))
    )
    const classified = new Set([...included, ...ignored].map(item => item.binding))
    return {
      file,
      all,
      included,
      ignored,
      unclassified: all.filter(item => !classified.has(item.binding)),
      uniqueIncluded: new Set(included.map(item => item.binding)).size
    }
  })
}
