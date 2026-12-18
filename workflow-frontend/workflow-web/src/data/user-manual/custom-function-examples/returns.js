import { getEventDefaultProcessing } from '../../../components/ui-config/uiEventDefaultProcessing.js'
import { formEventDetails } from './form-event-details.js'

/** 将返回示例生成可直接复制的 JSON。undefined 表示该场景没有 JSON 示例，null 是显式返回值。 */
function result({ title, summary, fields = [], example, exampleLabel = '返回 JSON 示例', empty, emptyLabel = '空结果示例', emptyNote }) {
  const snippets = []
  if (example !== undefined) snippets.push({ label: exampleLabel, code: JSON.stringify(example, null, 2) })
  if (empty !== undefined) snippets.push({ label: emptyLabel, code: JSON.stringify(empty, null, 2) })
  return { title, summary, fields, snippets, emptyNote }
}

function eventTitle(code) {
  return `${getEventDefaultProcessing(code).name} (${code})`
}

const flowActionFields = [
  ['handled', 'boolean', '示例记录处理器是否执行了业务逻辑。'],
  ['marker', 'string', '示例记录动作配置中的调试标记。']
]
const listColumn = result({
  title: '列表列取值 (LIST_COLUMN)',
  summary: '返回当前页的记录 ID 到列值的映射。根类型使用 object，值按本列的展示需要返回。',
  fields: [['记录 ID', '动态键', '使用宿主传入的 records[].id 作为键。'], ['键对应的值', 'string（本示例）', '该记录在当前列展示的值。']],
  example: { 'r-101': '编号 r-101' },
  empty: {},
  emptyNote: '没有可计算的列值时返回空对象。'
})

const personResult = {
  fields: [
    ['principals[].type', 'string', '人员主体类型，示例使用 USER。'],
    ['principals[].key', 'string', '对应主体的稳定标识。'],
    ['warnings', 'string[]', '可选的非阻断警告。']
  ],
  example: { principals: [{ type: 'USER', key: 'user-101' }], warnings: [] },
  empty: { principals: [], warnings: [] }
}
const personResults = [
  ['ASSIGNEE', '解析办理人', '主体用于当前节点的办理人分配。'],
  ['CANDIDATE', '解析候选人', '主体用于候选人或改选范围。'],
  ['MULTI_INSTANCE', '解析多实例参与人', '主体用于确定多实例节点的参与范围。'],
  ['CC', '解析知会收件人', '主体用于确定知会发送对象。']
].map(([usage, name, summary]) => result({ ...personResult, title: `${name} (${usage})`, summary }))

const buttonResult = {
  summary: '示例返回可选的提示和业务结果。后续步骤可读取业务结果。',
  fields: [
    ['message', 'string', '事件执行完成时展示的提示。'],
    ['data.event', 'string', '示例记录当前按钮触发的事件编码。']
  ],
  empty: {},
  emptyNote: '无需提示或业务结果时，可以返回空对象。'
}

const buttonEvents = Object.fromEntries([
  ['rowEvent', 'ROW_BUTTON_CLICK'],
  ['toolbarEvent', 'TOOLBAR_BUTTON_CLICK'],
  ['formButtonEvent', 'FORM_BUTTON_CLICK']
].map(([key, event]) => [key, [result({
  ...buttonResult,
  title: eventTitle(event),
  example: { message: '按钮已执行', data: { event } }
})]]))

const listDataEvents = ['DETAIL_LOAD', 'DATA_CREATE', 'DATA_UPDATE', 'DATA_DELETE', 'DATA_BATCH_DELETE'].map(event => result({
  title: eventTitle(event),
  summary: '此示例作为后置步骤，返回可选的提示和业务数据。',
  fields: [
    ['message', 'string', '通知用户当前操作已完成。'],
    ['data.event', 'string', '当前实际执行的事件编码。'],
    ['data.recordId', 'string', '事件输入中的单条记录 ID。未传入时示例返回空字符串。']
  ],
  example: { message: '数据操作已完成', data: { event, recordId: ['DATA_CREATE', 'DATA_BATCH_DELETE'].includes(event) ? '' : 'r-101' } },
  empty: {},
  emptyNote: '只执行后置逻辑时可以返回空对象，平台默认操作的结果仍由默认步骤产生。'
}))

const subformRowFields = [['[].name', 'string（本示例）', '子实体字段。按子表绑定的实际字段编码和类型返回。']]
const afterLoad = {
  summary: '按字段编码返回需要合并到当前表单数据的字段，或用输出映射指定目标。',
  empty: {},
  emptyNote: '无需补充字段时返回空对象。'
}
const beforeSubmit = {
  summary: '返回需要合并到本次提交的字段。业务校验失败时抛出带业务提示的异常。',
  empty: {},
  emptyNote: '校验通过且无需改动提交数据时返回空对象。'
}
const lifecycleResults = {
  AFTER_LOAD: {
    ...afterLoad,
    fields: [['projectCode', 'string（本示例）', '加载后补充的项目编码。']],
    example: { projectCode: 'PRJ-001' }
  },
  BEFORE_SUBMIT: {
    ...beforeSubmit,
    fields: [['projectCode', 'string（本示例）', '格式化后随表单提交的项目编码。']],
    example: { projectCode: 'PRJ-002' }
  }
}

// 与代码示例共用事件目录，保留尚无内置触发入口的事件说明。这里的 JSON 是 Provider 直接返回值。
const formEvents = Object.fromEntries(Object.entries(formEventDetails)
  .filter(([, details]) => !details.example)
  .map(([event, details]) => {
    const contract = lifecycleResults[event] ?? {
      summary: details.alternative
        ? `此处展示可保存的配置。${details.alternative}`
        : '本例只记录事件参数，返回空对象。按需回填时，可用业务字段组成对象并配置结果映射。',
      empty: {},
      emptyNote: details.keepDefault ? '示例在平台默认处理完成后执行。' : undefined
    }
    return [event, [result({ title: eventTitle(event), ...contract })]]
  }))

const formComponent = result({
  summary: '组件通过 update:modelValue 发送表单草稿。示例暴露 validate()，返回 true 表示通过，false 表示校验失败。',
  fields: [['name', 'string', 'update:modelValue 发送的草稿中的名称字段。']],
  example: { name: '示例项目' },
  empty: false,
  emptyLabel: '名称为空时的 validate() 结果'
})

const slaActionResult = result({
  title: '节点 SLA 自定义动作',
  summary: 'execute() 的返回类型为 void。正常结束，SLA 事件记为成功。执行失败时抛出异常，平台记录失败原因并按处理器的 retryable() 决定是否重试。',
  fields: [
    ['status', 'string', '平台在成功的事件结果中写入 SUCCESS。'],
    ['handler', 'string', '平台记录本次调用的处理器 Bean 名。']
  ],
  exampleLabel: '平台记录的成功结果 · JSON',
  example: { status: 'SUCCESS', handler: 'guideSlaAction' },
  emptyNote: '处理器直接结束方法即可，例如只有一行日志的实现。成功结果由平台生成。'
})

export default {
  slaAction: [slaActionResult],
  typedSlaAction: [slaActionResult],
  flowHandler: [result({
    summary: 'execute() 为 void。需要将处理结果记入动作上下文时，调用 context.setExecutionResult(...)。',
    fields: flowActionFields,
    example: { handled: true, marker: '验收' },
    emptyNote: '无需记录业务结果时，直接结束 execute()。'
  })],
  typedFlowHandler: [result({
    summary: 'execute(context, params) 为 void。需要记录结果时，调用 context.setExecutionResult(...)。',
    fields: [...flowActionFields, ['audit', 'boolean', '示例记录是否勾选「标记需核对」。']],
    example: { handled: true, marker: '验收', audit: true },
    emptyNote: '无需记录业务结果时，直接结束 execute()。'
  })],
  flowTiming: [result({
    summary: 'getTriggerOptions() 返回时机选项集合，平台据此提供流程动作的配置候选。',
    fields: [
      ['[].value / label / description', 'string', '稳定编码、下拉框名称和用途说明。'],
      ['[].scopeType / userTaskOnly', 'string / boolean', '适用的流程、节点或连线范围，以及是否仅限用户任务。'],
      ['[].defaultExecutionMode / defaultFailurePolicy', 'string', '选择该时机后填入的默认执行方式和失败策略。'],
      ['[].availableContext / custom', 'string / boolean', '设计器展示的可用上下文说明与自定义标记。']
    ],
    example: [{ value: 'GUIDE_BUSINESS_EVENT', label: '业务事件', description: '由业务服务显式触发', scopeType: 'PROCESS', userTaskOnly: false, defaultExecutionMode: 'AFTER_COMMIT', defaultFailurePolicy: 'IGNORE', availableContext: '本次流程变量', custom: true }],
    empty: []
  })],
  flowFailure: [result({
    summary: 'decide() 返回 FailureDecision，策略决定用于处理本次失败。',
    fields: [
      ['disposition', 'enum', '示例使用 MANUAL，交给人工处理。'],
      ['retryDelaySeconds', 'integer / null', '仅 RETRY 决定使用，单位为秒。'],
      ['reasonCode', 'string', '稳定的原因编码。'],
      ['reason', 'string', '用于执行日志说明的原因。']
    ],
    example: { disposition: 'MANUAL', retryDelaySeconds: null, reasonCode: 'BUSINESS_CHECK', reason: '请核对业务状态' },
    emptyNote: '此方法需要给出明确决定，即使无需重试也返回完整的决定对象。'
  })],
  personResolver: personResults,
  slaRecipient: [result({
    ...personResult,
    title: '解析 SLA 接收人 (SLA_RECIPIENT)',
    summary: '返回 PersonResolveResult。平台展开人员主体，合并页面配置的接收人并去重。',
    fields: [
      ['principals[].type', 'string', '支持 USER、ROLE、GROUP、ORGANIZATION。示例用 USER 返回发起人。'],
      ['principals[].key', 'string', 'USER 使用用户标识或用户名。其他类型使用相应目录中的主体标识。'],
      ['warnings', 'string[]', '人员接口的非阻断提示，可填写空数组。']
    ],
    emptyNote: '关闭示例开关或取不到发起人时返回空名单。页面已选的其他接收人仍按规则接收通知。'
  })],
  slaTransfer: [result({
    ...personResult,
    title: '解析 SLA 转办人员 (SLA_TRANSFER)',
    summary: '返回 PersonResolveResult。展开主体并去重后，须恰好有一名可用用户，平台才执行转办。',
    example: { principals: [{ type: 'USER', key: 'alice' }], warnings: [] },
    emptyNote: '空结果或最终解析出多名用户时，平台记录本次动作失败，并保留当前办理人。'
  })],
  slaAddSign: [result({
    ...personResult,
    title: '解析 SLA 加签人员 (SLA_ADD_SIGN)',
    summary: '返回 PersonResolveResult。平台展开人员主体并去重，将全部可用用户交给规则指定的加签方式。',
    example: { principals: [{ type: 'USER', key: 'alice' }, { type: 'USER', key: 'bob' }], warnings: [] },
    emptyNote: '空结果时平台记录本次动作失败。'
  })],
  personResolverValidation: [result({
    title: '发布配置校验',
    summary: 'validate() 为 void。参数有效时正常结束，参数有误时抛出 IllegalArgumentException 并附上提示。'
  }), ...personResults],
  flowCondition: [result({
    summary: 'evaluate() 返回布尔值，true 表示允许流经这条连线，false 表示条件未命中。',
    example: true, empty: false, emptyLabel: '未命中示例'
  })],
  autoSkipDecision: [result({
    summary: 'shouldSkip() 返回布尔值，true 表示跳过当前节点且不创建待办，false 表示正常创建待办并等待办理。接口异常会阻止本次流转并回滚，不等同于返回 false。',
    example: true, empty: false, emptyLabel: '不跳过示例'
  })],
  listContext: [result({
    summary: 'resolve() 返回目标列表的过滤条件，键名使用目标实体字段编码。',
    fields: [['parentId', 'string（本示例）', '源记录 ID，用于筛选当前项目的明细。']],
    example: { parentId: 'project-101' },
    emptyNote: '示例缺少有效来源时抛出异常，避免在来源未知时省略关联约束。'
  })],
  listSchemaProvider: [result({
    summary: 'enhance() 返回完整的列表结构。先复制宿主传入的 schema，再补充需要增强的字段。JSON 展示本例新增的片段。',
    fields: [['viewConfig.guideHint', 'string', '前端自定义列表从 runtime.viewConfig 读取并展示的提示。']],
    example: { viewConfig: { guideHint: '列表结构已增强' } },
    exampleLabel: '新增字段片段 · JSON',
    emptyNote: '无需增强时，直接返回原 schema。'
  })],
  listColumn: [listColumn],
  listLoad: [result({
    title: '加载列表 (LIST_LOAD) · 替代平台处理',
    summary: '推荐返回 PageResult<T>。空页仍保留分页结构，页码从 1 开始。',
    fields: [
      ['records', 'object[]', '本页候选记录。'],
      ['records[].id', 'string', '候选记录的真实实体 ID，供宿主核验访问范围。'],
      ['total', 'integer', '当前查询条件下的记录总数。'],
      ['pageNum', 'integer', '当前页码。'],
      ['pageSize', 'integer', '每页条数。']
    ],
    example: { records: [{ id: 'r-101' }], total: 1, pageNum: 1, pageSize: 20 },
    empty: { records: [], total: 0, pageNum: 1, pageSize: 20 },
    emptyNote: '直接返回数组也能被平台接受，但平台只在内存切页；返回超过 1000 条会记录告警日志，数据量大时必须改返回分页对象由接口侧分页。'
  })],
  listDataEvents,
  listExport: [result({
    title: eventTitle('LIST_EXPORT'),
    summary: '本例展示可配置的事件步骤。内置导出仍使用标准导出接口。',
    fields: [['message', 'string', '事件处理的提示。'], ['data', 'object', '可选的业务返回数据。']],
    example: { message: '导出事件步骤', data: {} }, empty: {}
  })],
  ...buttonEvents,
  formPrecheck: [result({
    summary: 'validate() 返回 FormFieldPrecheckProvider.Result。当前示例在输入为空或少于三个字符时返回失败。',
    fields: [
      ['valid', 'boolean', '校验通过时为 true，校验失败时为 false。'],
      ['message', 'string', '校验失败时显示的字段提示。通过时可以填空字符串。']
    ],
    example: { valid: true, message: '' },
    empty: { valid: false, message: '数据名称至少输入三个字符' },
    emptyLabel: '输入为空时的返回示例'
  })],
  fieldDefault: [result({
    title: '字段默认值 (FIELD_DEFAULT)',
    summary: '推荐把计算出的字段初始值放在 value 中。',
    fields: [['value', '按字段类型', '用于初始化当前字段，示例为文本。']],
    example: { value: '待确认' },
    empty: { value: '' },
    emptyNote: '本例的文本初始值为空字符串时，字段保持未填。'
  })],
  cascader: [
    result({
      title: '一次加载 (FIELD_OPTIONS)',
      summary: '返回完整选项树。',
      fields: [['[].value / label', '按组件配置 / string', '选项值及显示名称。'], ['[].children', 'object[]', '下一级选项，叶子节点可以省略。']],
      example: [{ value: 'east', label: '华东', children: [{ value: 'shanghai', label: '上海' }] }], empty: []
    }),
    result({
      title: '逐级加载 (FIELD_OPTIONS)',
      summary: '按 input.cascader 中的层级和路径返回被展开节点的直接子项。',
      fields: [['[].value / label', '按组件配置 / string', '当前层选项的值与显示名称。'], ['[].leaf', 'boolean', '标记当前选项是否为叶子节点。']],
      example: [{ value: 'shanghai', label: '上海', leaf: true }], empty: []
    })
  ],
  dataPicker: [
    result({
      title: '分页查询 (FIELD_PICKER_QUERY)',
      summary: '返回分页对象。记录字段须符合选择器已配置的字段描述。',
      fields: [['records', 'object[]', '当前页记录。本例使用 id 和 name。'], ['total', 'integer', '符合搜索条件的记录总数。']],
      example: { records: [{ id: 'sample', name: '示例选项' }], total: 1 }, empty: { records: [], total: 0 }
    }),
    result({
      title: '按标识查询 (FIELD_PICKER_RESOLVE)',
      summary: '按 input.picker.values 中的主值批量解析已选记录，供回显和选择确认。',
      fields: [['[].id', 'string', '选择器主值字段，本例使用 id。'], ['[].name', 'string（本示例）', '选择器显示字段，本例使用 name。']],
      example: [{ id: 'sample', name: '示例选项' }], empty: [], emptyNote: '没有可返回的匹配记录时使用空数组。'
    }),
    result({
      title: '字段描述 (FIELD_PICKER_SCHEMA)',
      summary: '声明记录字段和面板列，供分页查询、回显及映射使用。',
      fields: [
        ['schemaVersion', 'string', '字段描述的版本标识。'],
        ['valueField / labelField', 'string', '引用 fields 中的主值与显示字段编码，主值字段类型为 STRING。'],
        ['fields', 'object[]', '可用字段定义，每项声明 code、type 和显示名称。'],
        ['columns', 'object[]', '面板展示列，field 必须引用已声明字段，且至少声明一列。']
      ],
      example: {
        schemaVersion: 'guide-v1', valueField: 'id', labelField: 'name',
        fields: [{ code: 'id', type: 'STRING', label: 'ID' }, { code: 'name', type: 'STRING', label: '名称' }],
        columns: [{ field: 'name', label: '名称' }]
      },
      emptyNote: '使用默认 id / name 字段时可省略此接口。已绑定字段描述接口时应返回有效描述。'
    })
  ],
  fieldEvent: ['FIELD_CHANGE', 'ENTITY_SELECTED', 'FIELD_BUTTON_CLICK'].map(event => result({
    title: eventTitle(event),
    summary: '先按回填目标声明业务字段，再在结果映射中将 response.description 写入目标字段。',
    fields: [['description', 'string（本示例）', '根据当次字段事件生成的回填文本。']],
    example: { description: '字段值：示例文本' },
    empty: { description: '字段已清空' },
    emptyLabel: '输入清空时的返回示例',
    emptyNote: '需要保留目标字段原值时，在结果映射中按空值策略决定是否写入。'
  })),
  subform: [
    result({
      title: '子表行加载 (SUBFORM_ROWS)',
      summary: 'GuideSubformRowsProvider 返回子表行对象数组。',
      fields: subformRowFields, example: [{ name: '初始明细' }], empty: []
    }),
    result({
      ...afterLoad,
      title: '加载后处理 (AFTER_LOAD)',
      summary: '为该用途绑定相应接口。每次处理当前行，返回按子实体字段编码组织的补充值。',
      fields: [['name', 'string（本示例）', '供当前行回填的名称。']], example: { name: '加载后的明细' }
    }),
    result({
      ...beforeSubmit,
      title: '提交前处理 (BEFORE_SUBMIT)',
      summary: '为该用途绑定相应接口。每次处理当前行，返回需要合并到本次提交的子实体字段。',
      fields: [['name', 'string（本示例）', '提交前整理后的明细名称。']], example: { name: '已整理的明细' }
    })
  ],
  ...formEvents,
  entityEvents: [result({
    title: '实体默认事件 · 加载详情 (DETAIL_LOAD)',
    summary: '示例作为继承后的附加步骤执行。可返回业务字段供后续步骤使用。',
    fields: [['data.entityCode', 'string', '当前实体编码。'], ['data.event', 'string', '当前继承生效的事件编码。']],
    example: { data: { entityCode: 'project', event: 'DETAIL_LOAD' } }, empty: {}
  })],
  codeGenerator: [
    result({
      title: '正式生成 (generate)',
      summary: '返回完整编码字符串，由平台写入新记录。',
      example: 'REC-r-101', emptyNote: '生成失败时抛出异常，避免写入空编码。'
    }),
    result({
      title: '编码预览 (preview)',
      summary: '通过 Optional<String> 提供仅供展示的样例。',
      example: 'REC-0123456789abcdef', emptyNote: '不提供预览时返回 Optional.empty()。'
    })
  ],
  catalogProvider: [listColumn],
  listRowFunction: [result({ summary: '函数在内部展示提示并调用 refresh()。无当前记录时提前结束，返回 undefined。' })],
  listToolbarFunction: [result({ summary: '函数在内部根据所选记录展示提示，执行完毕返回 undefined。' })],
  listSelection: [result({ summary: '选择结果由宿主作为 rows 传入。函数处理这些记录，执行完毕返回 undefined。' })],
  listButtonComponent: [result({ summary: '组件输出按钮界面。点击后调用 context.refresh()，由宿主刷新列表。' })],
  listRenderer: [result({
    summary: '组件输出列表界面，翻页时通过 pageChange 事件发送目标页码。',
    fields: [['pageChange 的载荷', 'integer', '用户要打开的页码。']], example: 2
  })],
  cellRenderer: [result({ summary: '组件输出单元格内容。value 为空时，示例渲染「—」。' })],
  formRenderer: [formComponent],
  formButtonComponent: [formComponent],
  formButtonFunction: [result({ summary: '函数通过 updateFormData(nextData) 回填表单草稿，执行完毕返回 undefined。' })],
  formField: [result({
    summary: '组件通过 useFormField 更新字段值，宿主接收 update:modelValue 事件。',
    fields: [['update:modelValue 的载荷', '按字段类型', '更新后的当前字段值，示例为文本。']], example: '示例文本', empty: ''
  })],
  validator: [result({
    summary: '返回 true 表示通过，返回非空字符串表示失败并展示该提示。空值是否允许由具体规则决定。',
    example: '至少输入 6 个字符', empty: true, emptyLabel: '输入为空时的返回示例'
  })],
  fieldEventHandler: [result({ summary: '函数通过 setValue 修改当前字段。在无需修改时直接结束，返回 undefined。' })],
  fieldEventSnippet: [result({ summary: '代码片段通过 setValue 修改当前字段。保留原值时跳过写入即可。' })],
  buttonCondition: [
    result({
      title: '前端参数编辑器 (update:modelValue)',
      summary: '组件提交更新后的条件配置，供设计器保存。',
      fields: [['type', 'string', '与后端 getType() 一致的条件编码。'], ['value', 'string', '条件参数，决定是否要求当前行。']],
      example: { type: 'GUIDE:ACTION_CONDITION', value: 'ROW_REQUIRED' }
    }),
    result({
      title: '后端条件 (evaluate)',
      summary: '返回 true 表示条件命中，false 表示条件未命中，用于判断按钮显示或启用。',
      example: true, empty: false, emptyLabel: '未命中示例'
    })
  ],
  permissionOptions: [
    result({
      title: '前端权限选项',
      summary: '返回权限候选数组，供设计器选择按钮权限。',
      fields: [['[].code', 'string', '被保存到按钮配置的权限码。'], ['[].label / description / category', 'string', '展示名称、说明和分类。']],
      example: [{ code: 'entity:project:custom:guide-review', label: '业务复核', description: '控制实体的复核按钮', category: 'GUIDE' }], empty: []
    }),
    result({
      title: '后端权限候选 (getOptions)',
      summary: '返回 EntityPermissionOption 列表。supportsPermission() 独立返回布尔值，用于核对权限码归属。',
      fields: [['[].action', 'string', '用于分类的按钮操作。'], ['[].code', 'string', '稳定权限码。'], ['[].label / description / category', 'string', '展示名称、说明和分类。']],
      example: [{ action: 'guide-review', code: 'entity:project:custom:guide-review', label: '业务复核', description: '控制实体的复核按钮', category: 'GUIDE' }], empty: []
    })
  ],
  catalogUi: [formComponent],
  catalogType: [result({ summary: '目录以扩展清单为注册依据。示例中的动作函数在点击时展示当前记录的名称或 ID，执行完毕返回 undefined。' })]
}
