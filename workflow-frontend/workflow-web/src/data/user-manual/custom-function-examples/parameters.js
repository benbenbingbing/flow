import { formEventDetails } from './form-event-details.js'

const formRuntime = [
  ['modelValue', '宿主传入整个表单草稿。修改后发出 update:modelValue。', '{"name":"示例项目"}'],
  ['mode / readonly', '宿主提供页面模式及只读状态。', '"edit" / false']
]

const formComponent = [
  ...formRuntime,
  ['config.title', '在表单设计页的组件参数中填写标题。', '"基本信息"']
]

const fieldScript = [
  ['value', '宿主传入当前字段值。', '"  示例文本  "'],
  ['field.fieldCode', '当前字段的业务编码。', '"name"'],
  ['event.name / event.data', '组件声明的事件名与普通数据。数据结构按组件事件定义。', '"onBlur" / {}'],
  ['selection', '选择类组件可提供选中记录，普通文本字段通常没有。', '{"id":"r-102"}'],
  ['setValue / getFieldValue / setFieldValue', '更新当前值、读取其他字段、向其他字段回填的宿主函数。', 'setValue(value.trim())']
]

// 各场景使用相同的可信上下文接口，示例用途必须与当前绑定一致。
function uiContext(usage) {
  return [
    ['context.usage() / context.entityCode()', '宿主解析的实际绑定用途和当前实体。', `"${usage}" / "project"`],
    ['context.userId() / scope', '认证用户和服务端数据范围。查询业务记录时使用范围约束。', '"u-123" / DataScopePlan']
  ]
}

const listColumn = [
  ['configuration["prefix"]', '在扩展接口的「实现配置」里保存。用于输出列值的前缀。', '"编号 "'],
  ['input["records"]', '宿主传入已查询的当前页记录，可读取每条的 ID。', '[{"id":"r-101"},{"id":"r-102"}]'],
  ['input["field"]', '当前列的配置，可用于读取列编码。', '{"fieldCode":"displayCode"}'],
  ['context.usage() / context.listKey()', '宿主给出的用途和列表标识。', '"LIST_COLUMN" / "default"']
]

const listActionContext = [
  ['entityCode / entityDefinition', '宿主提供当前实体编码及实体定义。', '"project" / {…}'],
  ['config', '当前按钮的已发布配置。可读取按钮编码和名称。', '{"key":"review","label":"复核"}'],
  ['refresh()', '宿主提供的列表刷新函数，可等待刷新完成。', 'await refresh?.()']
]

const slaActionContext = [
  ['context.getTaskId() / getElementId() / getProcessInstanceId()', '宿主提供待办 ID、BPMN 节点 ID 和流程实例 ID。', '"task-101" / "Task_Review" / "proc-101"'],
  ['context.getEntityCode() / getEntityDataId()', '流程绑定的实体编码和记录 ID，业务动作可据此定位记录。', '"work_order" / "order-101"'],
  ['context.getTaskSla().metricType() / triggerType()', '当前规则的 SLA 指标及相对截止时间的触发方式。', '"COMPLETION" / "AFTER_DUE"'],
  ['context.getTaskSla().dueAt() / triggerAt()', '指标截止时刻和本轮的计划触发时刻，类型都是 Instant。', '2026-01-15T10:00:00Z / 2026-01-15T10:30:00Z'],
  ['context.getTaskSla().executionNo() / maxExecutions()', '本次是计划中的第几轮，以及规则设置的总轮数。失败重试保留原轮次。', '1 / 2'],
  ['context.getIdempotencyKey()', '同一轮失败重试使用同一幂等键，可用于业务副作用去重。', '"task-sla:sla-101:v1:COMPLETION:node-1:1"'],
  ['context.getTaskAssignee() / getVariablesSnapshot()', '执行时的当前办理人和任务可见流程变量。', '"user-101" / {"region":"east"}']
]

function slaTargetParameters(usage, parameter) {
  return [
    parameter,
    ['request.usage() / idempotencyKey()', '由当前 SLA 动作确定用途。事件重试时幂等键保持一致。', `${usage} / "task-sla:sla-101:v1:COMPLETION:node-1:1"`],
    ['request.taskId() / nodeId() / processInstanceId()', '触发规则的任务、节点和流程实例。', '"task-101" / "Task_Review" / "proc-101"'],
    ['request.entityCode() / entityDataId()', '关联的实体和业务记录，可按业务信息选择目标人员。', '"work_order" / "order-101"'],
    ['request.operatorId() / variables()', '执行时的办理人 ID 和任务可见流程变量。', '"u-101" / {"region":"east"}']
  ]
}

const formEventParameters = Object.fromEntries(Object.entries(formEventDetails)
  .filter(([, details]) => !details.example)
  .map(([code, { inputs, alternative }]) => [code, alternative
    ? [
        ['context.usage()', '在扩展接口中声明的触发事件编码。', code],
        ['input', '当前内置动作没有自动触发此事件，因此没有自动传入的参数。', '—']
      ]
    : [
        ...inputs.map(([source, key, use, value]) => [`input["${key}"]`, `来源路径 ${source}。${use}`, value]),
        ['context.usage() / context.configId()', '由宿主解析的触发事件编码和表单配置 ID。', `"${code}" / "form-101"`]
      ]
  ]))

export default {
  flowHandler: [
    ['context.getExtraParams().get("marker")', '在流程动作的附加参数里填写。Schema 由处理器声明。', '"验收"'],
    ['context.getScopeType() / getElementId()', '宿主提供动作范围及绑定元素。全局动作的元素 ID 为空。', '"NODE" / "Task_Review"'],
    ['context.getTriggerTiming() / getProcessInstanceId()', '当前触发时机和流程实例标识。', '"TASK_SUBMITTING" / "proc-101"'],
    ['context.getVariables() / getSubmittedFormData()', '流程变量与本次提交表单快照。提交表单只在适用时机有值。', '{"businessApproved":true} / {"name":"示例项目"}']
  ],
  typedFlowHandler: [
    ['params.marker()', '在动作附加参数的「调试标记」输入。平台按 marker 键转换为 String。', '"验收"'],
    ['params.audit()', '在动作附加参数中勾选「标记需核对」。平台按 audit 键转换为 Boolean。', 'true'],
    ['context.getScopeType() / getElementId()', '宿主提供动作范围及绑定元素。全局动作的元素 ID 为空。', '"NODE" / "Task_Review"'],
    ['context.getTriggerTiming() / getProcessInstanceId()', '宿主提供本次触发时机及流程实例标识。', '"TASK_SUBMITTING" / "proc-101"']
  ],
  flowTiming: [
    ['triggerTiming / scopeType / elementId', '业务调用时填写注册时机的编码、范围和元素 ID。流程级传 null。', '"GUIDE_BUSINESS_EVENT" / "PROCESS" / null'],
    ['processDefinitionId / processInstanceId / executionId', '业务服务从当前 Flowable 执行取得的流程定义、实例及执行标识。', '"review:1:99" / "proc-101" / "exec-101"'],
    ['variables', '业务服务传入分发时需要的流程变量快照。', '{"businessApproved":true}']
  ],
  flowFailure: [
    ['context.attemptNo() / maxRetries()', '宿主提供当前执行次数及额外重试次数。首次执行为 1。', '1 / 2'],
    ['context.triggerTiming() / executionMode()', '出错动作的时机和执行方式。', '"PROCESS_COMPLETED" / "AFTER_COMMIT"'],
    ['context.retryable() / exceptionTypes()', '处理器是否支持重试，以及异常类型列表。', 'false / ["java.lang.IllegalStateException"]'],
    ['configuration', '动作中填写的失败策略参数。当前策略的参数 Schema 为空。', '{}']
  ],
  personResolver: [
    ['request.extraParams().get("fallbackToInitiator")', '在人员接口的附加参数中勾选是否返回发起人。', 'true'],
    ['request.initiatorId() / nodeId()', '流程发起人和当前节点，由宿主提供。', '"u-123" / "Task_Review"'],
    ['request.usage()', '办理人、候选人或改选、多实例和知会用途，由绑定位置确定。', 'ASSIGNEE / CANDIDATE / MULTI_INSTANCE / CC'],
    ['request.variables() / entityData()', '流程变量和绑定实体的数据快照，按场景取值。', '{"businessApproved":true} / {"id":"r-101"}']
  ],
  personResolverValidation: [
    ['request.extraParams().get("ruleCode")', '在人员接口附加参数的「规则编码」填写。发布校验与运行时解析各自从请求读取。', '"REVIEW_01"'],
    ['request.usage() / assignmentMode()', '发布时由平台传入人员用途和节点的办理模式。', 'ASSIGNEE / "DIRECT"'],
    ['request.multiInstance() / processConfigId()', '发布时由平台传入多实例标记和流程配置 ID。', 'false / "config-101"'],
    ['request.nodeId() / initiatorId()', '运行时解析取得 BPMN 节点 ID 和流程发起人 ID。', '"Task_Review" / "u-123"']
  ],
  slaAction: [
    ['context.getExtraParams().get("targetStatus")', '页面「动作参数」填写的目标状态，发布时校验并保存。', '"ESCALATED"'],
    ...slaActionContext
  ],
  typedSlaAction: [
    ['params.targetStatus()', '平台把页面「动作参数」转换为 Parameters，并作为第二个参数传入。', '"ESCALATED"'],
    ...slaActionContext
  ],
  slaRecipient: [
    ['request.extraParams().get("includeInitiator")', '节点选中此人员接口后，通过「提醒流程发起人」开关传入。', 'true'],
    ['request.usage() / idempotencyKey()', 'SLA 人员用途和本次动作事件的幂等键。同一事件重试沿用该键。', 'SLA_RECIPIENT / "task-sla:sla-101:v1:COMPLETION:node-1:1"'],
    ['request.taskId() / nodeId() / processInstanceId()', '当前待办、节点和流程实例，由 SLA 事件提供。', '"task-101" / "Task_Review" / "proc-101"'],
    ['request.operatorId() / initiatorId()', 'operatorId 在此用途下表示事件执行时的当前办理人，initiatorId 来自流程发起变量。', '"user-102" / "user-101"'],
    ['request.entityCode() / entityDataId()', '关联实体及记录标识，可用于读取本次业务数据。', '"work_order" / "order-101"'],
    ['request.variables() / entityData()', '动作触发时的任务可见变量。entityData 读取同名变量，缺失时为空对象。', '{"region":"east"} / {}']
  ],
  slaTransfer: slaTargetParameters('SLA_TRANSFER',
    ['request.extraParams().get("username")', '来自规则中的「转办用户名」。', '"alice"']),
  slaAddSign: slaTargetParameters('SLA_ADD_SIGN',
    ['request.extraParams().get("usernames")', '来自规则中的「加签用户名列表」。', '["alice","bob"]']),
  flowCondition: [
    ['request.extraParams().get("variableName")', '在连线条件接口的附加参数中指定要判断的变量名。', '"businessApproved"'],
    ['request.variables()', '本次条件计算时的流程变量。示例要求变量值为布尔 true。', '{"businessApproved":true}'],
    ['request.sequenceFlowId() / processInstanceId()', '宿主提供当前连线和流程实例。', '"Flow_Approved" / "proc-101"']
  ],
  autoSkipDecision: [
    ['request.extraParams().get("statusVariable")', '在节点「自动跳过」的接口参数中填写，指定用于判断的流程变量名。', '"onDuty"'],
    ['request.variables()', '节点到达时的流程变量快照，不包含平台内部保留变量。示例要求目标变量为布尔 true 才保留待办。', '{"onDuty":false}'],
    ['request.entityCode() / entityDataId()', '流程绑定的实体编码和记录 ID，未绑定实体时为空。', '"employee" / "r-101"'],
    ['request.nodeId() / processInstanceId()', '即将进入的用户任务节点和流程实例，由引擎提供。', '"Task_Approval" / "proc-101"']
  ],
  listContext: [
    ['context.sourceEntityCode() / sourceRecordId()', '打开列表时，宿主从当前行提供来源实体和来源记录 ID。', '"project" / "r-101"'],
    ['context.entityCode() / listKey()', '按钮配置打开的目标实体和列表。', '"project_detail" / "default"'],
    ['context.relationKey() / parameters()', '上级按钮绑定的关系键和列表参数。示例使用来源 ID 生成 parentId 筛选。', '"guideProjectDetails" / {}']
  ],
  listRowFunction: [
    ['row', '用户点击的当前行。示例读取业务名称和记录 ID。', '{"id":"r-101","name":"示例项目"}'],
    ...listActionContext
  ],
  listToolbarFunction: [
    ['selectedRows', '宿主传入当前列表的勾选记录，可为空。', '[{"id":"r-101"},{"id":"r-102"}]'],
    ...listActionContext
  ],
  listSelection: [
    ['rows / selectedRows', '回调在确认后接收到目标列表选中的相同记录。', '[{"id":"r-102","name":"示例明细"}]'],
    ['row', '操作列入口的来源记录。工具栏入口没有来源行。', '{"id":"r-101"} / undefined'],
    ...listActionContext
  ],
  listButtonComponent: [
    ['props.mode / props.row', '宿主提供按钮位置和当前行。工具栏可能没有行。', '"row" / {"id":"r-101"}'],
    ['props.disabled / props.reason', '宿主计算的禁用状态及原因。', 'false / ""'],
    ['props.context.refresh()', '组件点击后调用宿主刷新当前列表。', 'await props.context.refresh?.()']
  ],
  rowEvent: [
    ['input["recordId"] / input["row"]', '服务端按被点击的记录 ID 重建当前行并校验权限。', '"r-101" / {"id":"r-101"}'],
    ['input["button"] / input["targetKey"]', '服务端取已发布的按钮快照及按钮键。', '{"key":"review"} / "review"'],
    ...uiContext('ROW_BUTTON_CLICK')
  ],
  toolbarEvent: [
    ['input["selectedIds"] / input["selectedRows"]', '宿主提交勾选 ID，由服务端加载实际可访问的记录。', '["r-101"] / [{"id":"r-101"}]'],
    ['input["button"] / input["filters"]', '发布态按钮配置和本次列表筛选值。', '{"key":"review"} / {"status":"DRAFT"}'],
    ...uiContext('TOOLBAR_BUTTON_CLICK')
  ],
  formButtonEvent: [
    ['input["form"]', '未设置输入映射时，宿主传入当前表单草稿。设置映射后可用 input.form.name 提取名称。', '{"name":"示例项目"}'],
    ['FormInvocationContext.mode() / recordId()', '从服务端上下文读取已核验的表单模式和记录 ID。新增模式下 ID 可为空。', '"edit" / "r-101"'],
    ['input["params"]', '未设置输入映射时保留页面入口的业务参数。', '{"projectId":"r-101"}'],
    ...uiContext('FORM_BUTTON_CLICK')
  ],
  buttonCondition: [
    ['modelValue.value / node.getValue()', '条件编辑器写入的选项。服务端通过规则节点读取同一值。', '"ROW_REQUIRED" / "ALLOW_NO_ROW"'],
    ['row / user', '服务端提供当前业务记录和用户。工具栏条件可能没有 row。', '{"id":"r-101"} / IdentityUser'],
    ['statusCategory', '服务端提供的数据状态分类，缺省时为空。', '"NEW"']
  ],
  permissionOptions: [
    ['entityCode', '前端候选函数和后端权限 Provider 都收到当前实体编码。', '"project"'],
    ['permissionCode', '服务端校验按钮绑定时传入实际权限码，与 codeFor 的结果比对。', '"entity:project:custom:guide-review"']
  ],
  listRenderer: [
    ['config.title', '在列表「扩展渲染」的组件参数中填写。', '"项目列表"'],
    ['dataList / listFields', '宿主提供的当前页记录和允许展示的列。', '[{"id":"r-101","name":"示例项目"}] / [{"fieldCode":"name"}]'],
    ['pageNum / pageSize / total', '当前页、每页条数及总条数。切页向宿主发出 pageChange。', '1 / 20 / 37'],
    ['runtime.reload()', '刷新时交给宿主执行查询。', 'await runtime.reload()'],
    ['runtime.viewConfig.guideHint', '可选。同名后端 Provider 把提示加到视图配置中，组件读取后展示。', '"列表结构已增强"']
  ],
  listSchemaProvider: [
    ['getCode()', '后端返回与前端列表组件清单 name 一致的编码。页面选择该组件后，平台据此匹配 Provider。', '"GuideList"'],
    ['context.entityCode() / listKey() / scene()', '列表运行时由平台传入的实体编码、列表标识和使用场景。', '"project" / "default" / "PAGE"'],
    ['schema.get("viewConfig")', '平台生成的基础视图配置。示例先保留这些字段，再加入 guideHint。', '{"showSearch":true}'],
    ['runtime.viewConfig.guideHint', '前端列表组件从宿主提供的 runtime 中读取后端增强后的值。', '"列表结构已增强"']
  ],
  cellRenderer: [
    ['config.prefix', '在列或列模板的渲染组件参数里传入。', '"预算 "'],
    ['value', '宿主已格式化的显示值。', '"9,800.00"'],
    ['row / field.fieldCode', '当前行和当前列编码，原值可按编码从行读取。', '{"amount":9800} / "amount"']
  ],
  listColumn,
  listLoad: [
    ['input["pageNum"] / input["pageSize"]', '分页由列表请求传入。示例将相同分页信息写回响应。', '1 / 20'],
    ['input["filters"] / input["params"]', '当前列表过滤条件和入口参数。', '{"status":"DRAFT"} / {"projectId":"r-101"}'],
    ['input["sortField"] / input["sortDirection"]', '用户启用表头排序时，宿主提供排序字段和方向。', '"name" / "ASC"'],
    ...uiContext('LIST_LOAD')
  ],
  listDataEvents: [
    ['context.usage()', '实际事件编码，区分详情与写操作。', '"DETAIL_LOAD" / "DATA_UPDATE"'],
    ['input["recordId"] / input["ids"]', '可在步骤输入映射中显式绑定单条或批量操作的记录 ID。', '"r-101" / ["r-101","r-102"]'],
    ['input["data"]', '新增、修改时可映射本次操作的业务字段。', '{"name":"示例项目"}']
  ],
  listExport: [
    ['context.usage()', '仅用于说明 LIST_EXPORT 事件接口的上下文结构。内置导出当前不触发此接口。', '"LIST_EXPORT"'],
    ['input', '当前内置导出没有传入此扩展接口的参数。', '—']
  ],
  formRenderer: formComponent,
  formButtonComponent: [
    ...formRuntime,
    ['config', '按钮弹窗传入空配置对象，示例组件会显示自己的默认标题。', '{}']
  ],
  formButtonFunction: [
    ['formData / mode', '宿主传入当前表单草稿和新增、编辑等模式。', '{"name":"  示例项目  "} / "edit"'],
    ['recordId / config.key', '宿主给出的当前记录 ID 和按钮键。新增模式可能没有记录 ID。', '"r-101" / "normalizeName"'],
    ['updateFormData(nextData)', '把修改后的完整草稿回填到当前表单。', 'updateFormData({ ...formData, name: "示例项目" })']
  ],
  formField: [
    ['modelValue', '宿主提供当前字段值。公共 helper 将其暴露为 fieldValue。', '"示例文本"'],
    ['field.fieldCode / field.componentProps.maxLength', '当前字段编码，以及组件参数中的最大长度。用 parsedComponentProps 读取解析后的值。', '"name" / 30'],
    ['disabled / readonly / formData', '宿主提供禁用状态、只读状态及当前表单的数据。', 'false / false / {"name":"示例文本"}']
  ],
  validator: [
    ['value', '宿主把当前字段值作为第一个参数传入。', '"示例项目"'],
    ['context.formData', '本次校验的表单字段快照，含未保存的值。按字段编码取值，例如 formData.project_type。子表中对应当前行。', '{"name":"示例项目","project_type":"EXTERNAL"}'],
    ['context.parent?.data', '子表的上一级表单字段，按字段编码取值。主表场景可能没有此值。', '{"project_type":"EXTERNAL"}'],
    ['context.params.min / context.params.externalMin', '在字段校验规则中填写「最少字符数」与「外部项目最少字符数」。', '3 / 6'],
    ['context.field', '校验所在的字段，可用于读取字段编码。', '{"fieldCode":"name"}']
  ],
  formPrecheck: [
    ['input.value() / input.fieldCode()', '输入阶段的当前值和字段编码。', '"项" / "name"'],
    ['input.formData()', '在预检规则中选「关联字段」后，宿主传入这些字段的未保存值。', '{"category":"DEMO"}'],
    ['input.entityCode() / input.recordId()', '经宿主解析的实体、记录定位信息。新建时记录 ID 可以为空。', '"project" / "r-101"'],
    ['input.configuration()', '校验器配置中填入 Provider Schema 声明的参数。示例使用固定长度。', '{}']
  ],
  fieldEventHandler: fieldScript,
  fieldEventSnippet: fieldScript,
  fieldDefault: [
    ['configuration["defaultText"]', '在扩展接口的「实现配置」填写，Provider 用它生成初值。', '"待确认"'],
    ['input', '需要根据页面参数或表单字段计算时，在默认值数据源的输入映射显式传值。', '{"projectId":"r-101"}'],
    ...uiContext('FIELD_DEFAULT')
  ],
  cascader: [
    ['input["cascader"].loadMode', '组件根据级联加载方式自动发送协议坐标。', '"ALL"'],
    ['input["cascader"].level / path', '当前请求层级及路径。逐级加载时可据此查询子节点。', '0 / []，或 1 / ["east"]'],
    ['input["cascader"].parentValue', '逐级加载时当前父节点的值。根级请求为 null。', '"east"'],
    ...uiContext('FIELD_OPTIONS')
  ],
  dataPicker: [
    ['context.usage()', '由选择器决定本次调用是查询、回显还是字段描述。', '"FIELD_PICKER_QUERY"'],
    ['input["picker"].keyword / pageNum / pageSize', '查询时由选择器自动传入关键词和分页参数。', '"示例" / 1 / 20'],
    ['input["picker"].values', '按标识解析时传入要回显的值。', '["sample"]'],
    ['input 中的其他业务字段', '来自当前绑定的输入映射，可按需把页面参数传给接口。', '{"projectId":"r-101"}']
  ],
  fieldEvent: [
    ['input["fieldValue"]', '在事件步骤的「输入映射」中，把 input.value 映射到 fieldValue。', '"高优先级"'],
    ['context.usage()', '宿主传入实际字段事件。', '"FIELD_CHANGE" / "ENTITY_SELECTED" / "FIELD_BUTTON_CLICK"'],
    ['context.entityCode()', '已验证的当前实体。', '"project"']
  ],
  subform: [
    ['input["initialName"]', '在子表数据源的输入映射中，把 parent.data.name 映射到 initialName。未传时使用默认值。', '"一期项目"'],
    ['context.usage()', '宿主提供当前用途。子表行加载使用 SUBFORM_ROWS。', '"SUBFORM_ROWS"'],
    ['context.entityCode() / scope', '当前已验证的实体上下文及数据范围。', '"project" / DataScopePlan']
  ],
  ...formEventParameters,
  entityEvents: [
    ['context.usage() / context.entityCode()', '继承默认事件的页面提供实际事件与实体。', '"DETAIL_LOAD" / "project"'],
    ['input["recordId"]', '可在默认事件的步骤中显式映射当前详情记录 ID。', '"r-101"'],
    ['context.configType() / context.configId()', '宿主解析的实际执行所有者和配置 ID。', '"LIST" / "list-101"']
  ],
  codeGenerator: [
    ['configuration["prefix"]', '在实体编码配置填写生成器的编号前缀。', '"REC"'],
    ['context.recordId()', '宿主在保存前已分配的记录 ID。用于生成完整编码。', '"r-101"'],
    ['context.entityCode() / data()', '当前实体编码及待保存的字段快照。', '"project" / {"name":"示例项目"}'],
    ['preview context', '预览只提供实体编码和生成时间。', '"project" / LocalDateTime']
  ],
  catalogProvider: listColumn,
  catalogUi: formComponent,
  catalogType: [
    ['type / name / version', '从构建清单读取，用于筛选扩展和查询编码。', '"LIST_ACTION" / "guideCatalogAction" / 1'],
    ['row / config.key', '从操作列绑定该函数后，由按钮宿主传入。', '{"id":"r-101","name":"示例项目"} / "review"']
  ]
}
