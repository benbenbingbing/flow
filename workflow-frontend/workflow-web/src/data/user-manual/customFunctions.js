import { getEventDefaultProcessing } from '../../components/ui-config/uiEventDefaultProcessing.js'
import { eventGroupsForScope } from '../../components/ui-config/uiEventScope.js'
import { formEventDetails } from './custom-function-examples/form-event-details.js'

export const customFunctionExampleVariants = {
  flowHandler: [
    ['flowHandler', 'FlowActionProvider'],
    ['typedFlowHandler', 'TypedFlowActionProvider<T>']
  ],
  slaAction: [
    ['slaAction', 'FlowActionProvider'],
    ['typedSlaAction', 'TypedFlowActionProvider<T>']
  ],
  listRenderer: [
    ['listRenderer', '前端列表组件'],
    ['listSchemaProvider', 'EntityListSchemaProvider']
  ],
  personResolver: [
    ['personResolver', 'PersonResolverProvider'],
    ['personResolverValidation', '发布配置校验']
  ]
}

const columns = [
  { key: 'path', label: '配置路径' },
  { key: 'example', label: '代码示例' },
  { key: 'usage', label: '可配置内容' }
]

function tableTopic(id, title, entries) {
  return {
    id,
    title,
    blocks: [{
      type: 'table',
      columns,
      rows: entries.map(([path, usage, example, binding]) => ({ path, usage, example, binding }))
    }]
  }
}

const formEventTopic = {
  ...tableTopic('custom-form-events', '表单事件绑定', eventGroupsForScope('FORM').flatMap(group =>
    group.events.map(code => {
      const { name, description } = getEventDefaultProcessing(code)
      const { example, step, alternative } = formEventDetails[code]
      return [
        `${group.label} → ${name} (${code})`,
        alternative ? `设计器可配置，当前内置动作尚未接入此事件。${alternative}` : description,
        example || code,
        example ? step : undefined
      ]
    })
  )),
  lead: '从「设计 → 设置 → 表单事件 → 新增绑定」进入，在「触发事件」选择对应项。表单列表中可点击「表单事件」直接进入。'
}

export default {
  sections: [
    {
      id: 'custom-process',
      title: '流程设计',
      summary: '从「流程管理 → 设计」进入，再按下表选择配置项。',
      topics: [
        tableTopic('custom-process-actions', '流程动作', [
          ['全局动作 → 添加动作 → 处理器', '选择普通或类型化的后端流程动作处理器，供整个流程使用。', 'flowHandler', '在全局动作绑定本示例的处理器，发布后触发对应的全局时机。'],
          ['选中节点 → 流程动作 → 添加动作 → 处理器', '选择普通或类型化的后端处理器，在指定节点的动作时机执行。', 'flowHandler', '在目标节点的动作绑定本示例的处理器，发布后让流程进入或离开该节点验证。'],
          ['选中连线 → 流程动作 → 添加动作 → 处理器', '选择普通或类型化的后端处理器，在流程经过指定连线时执行。', 'flowHandler', '在目标连线的动作绑定本示例的处理器，发布后让流程走过这条连线验证。'],
          ['选中用户任务 → 高级 → 任务 SLA → 提醒与升级 → 添加规则 → 执行动作 → 自定义动作', '选择支持 TASK_SLA 的流程动作处理器，按参数定义填写业务配置。规则在本节点对应的 SLA 指标到期前、到期时或超时后执行。', 'slaAction'],
          ['全局动作／节点流程动作／连线流程动作 → 添加动作 → 执行时机', '可选择自定义时机，由业务代码在相应事件发生时触发。', 'flowTiming'],
          ['全局动作／节点流程动作／连线流程动作 → 添加动作 → 可靠性与失败策略 → 失败策略 → 自定义策略', '选择后端失败策略，决定动作执行失败后的处理方式。', 'flowFailure']
        ]),
        tableTopic('custom-process-identity', '人员与流转条件', [
          ['选中用户任务 → 常用 → 办理人配置 → 办理人来源 → 接口动态 → 人员接口', '由人员接口返回办理人或候选人，可为接口增加发布配置校验。', 'personResolver', '办理人来源选择「接口动态」，绑定本示例的人员接口。发布流程后用实际办理方式核对人员结果。'],
          ['选中用户任务 → 常用 → 审批人预览与改选 → 允许改选 → 改选候选人来源 → 人员接口', '开启审批人预览和允许改选后，可以通过接口提供改选候选人。', 'personResolver', '开启预览和改选，绑定本示例的人员接口，在审批界面确认候选范围。'],
          ['选中支持知会的节点 → 高级 → 知会配置 → 收件人与展示 → 受控解析器 → 人员接口', '通过人员接口动态解析知会收件人。', 'personResolver', '知会收件人设置为「受控解析器」，绑定本示例的人员接口，在知会触发后核对收件人。'],
          ['选中用户任务 → 高级 → 任务 SLA → 提醒与升级 → 添加规则 → 发送提醒或增加知会 → 自定义人员接口', '使用声明了 SLA_RECIPIENT 用途的 PersonResolverProvider 计算接收人。结果与勾选的内置人员、指定人员合并并去重。', 'slaRecipient'],
          ['选中用户任务 → 高级 → 任务 SLA → 提醒与升级 → 添加规则 → 自动转办 → 人员来源 → 自定义人员接口', '选用声明了 SLA_TRANSFER 的人员接口。展开角色、用户组或组织后，须恰好得到一名可用用户。', 'slaTransfer'],
          ['选中用户任务 → 高级 → 任务 SLA → 提醒与升级 → 添加规则 → 自动加签 → 人员来源 → 自定义人员接口', '选用声明了 SLA_ADD_SIGN 的人员接口，动态计算一名或多名加签人员。加签方式在规则中选择。', 'slaAddSign'],
          ['选中连线 → 常用 → 流转条件 → 条件类型 → 业务接口 → 条件接口', '由后端接口判断是否满足流转条件。并行分支无需配置条件。', 'flowCondition'],
          ['选中用户任务 → 高级 → 自动跳过 → 跳过方式 → 由业务接口判断 → 判定接口', '由后端接口按流程变量、绑定实体或节点参数判断是否跳过当前任务。返回 true 时不创建待办直接继续流转。', 'autoSkipDecision', '在「自动跳过」选择「由业务接口判断」，判定接口绑定 guideAutoSkipDecision，接口参数填 {"statusVariable":"onDuty"}。保存并发布后，在流程到达该节点前写入同名布尔流程变量，核对是否生成待办。']
        ])
      ]
    },
    {
      id: 'custom-list',
      title: '列表设计',
      summary: '按钮、列表列和列表事件位于「实体配置 → 列表 → 设计」。列表列模板的完整路径单独列出。',
      topics: [
        tableTopic('custom-list-row-actions', '操作列按钮', [
          ['操作列按钮 → 添加自定义按钮 → 执行方式 → 自定义 → 函数', '点击当前行按钮时调用已注册的前端函数。', 'listRowFunction', '在操作列按钮选择「函数」及 guideRowAction，保存并发布列表后点击该行按钮。'],
          ['操作列按钮 → 添加自定义按钮 → 执行方式 → 自定义 → 组件', '由已注册组件渲染当前行按钮，组件内处理点击。', 'listButtonComponent', '在操作列按钮选择「组件」及 GuideRefreshButton，发布后验证操作列的刷新按钮。'],
          ['操作列按钮 → 添加自定义按钮 → 执行方式 → 自定义 → 业务接口 → 配置事件链 → 扩展接口', '点击当前行按钮时调用事件链中的后端扩展接口。', 'rowEvent', '打开操作列按钮的事件链，添加扩展接口步骤并绑定行按钮接口。保存事件链并发布列表。'],
          ['操作列按钮 → 执行方式 → 自定义 → 打开列表 → 配置列表 → 高级映射 → 选择回调', '为单选或多选绑定前端回调，处理目标列表返回的记录。', 'listSelection', '在操作列按钮选择单选或多选，把 guideSelectionCallback 填入「选择回调」，发布后在目标列表选择并确认。'],
          ['操作列按钮 → 执行方式 → 自定义 → 打开列表 → 配置列表 → 高级映射 → 上下文关系', '为行按钮配置后端关系键，用于解析源记录到目标列表的上下文。', 'listContext'],
          ['操作列按钮 → 适用条件 → 显示条件或启用条件 → 添加条件', '使用已注册的条件控制当前行按钮是否显示或可用。', 'buttonCondition', '在操作列按钮的显示条件或启用条件中添加「操作条件与参数编辑器」，参数选「需要当前行」。'],
          ['操作列按钮 → 权限码 → 自定义权限', '选择自定义权限码，控制哪些用户可以使用该行按钮。', 'permissionOptions', '把「业务复核」权限赋予对应角色，在操作列按钮的权限码里选择该权限，发布后用实际角色验证。']
        ]),
        tableTopic('custom-list-toolbar-actions', '工具栏按钮', [
          ['工具栏按钮 → 添加自定义按钮 → 执行方式 → 自定义 → 函数', '点击工具栏按钮时调用已注册的前端函数。', 'listToolbarFunction', '在工具栏按钮选择「函数」及 guideToolbarAction，配置选择要求，发布后验证无选中及有选中记录的行为。'],
          ['工具栏按钮 → 添加自定义按钮 → 执行方式 → 自定义 → 组件', '由已注册组件渲染工具栏按钮，组件内处理点击。', 'listButtonComponent', '在工具栏按钮选择「组件」及 GuideRefreshButton，发布后验证工具栏的刷新按钮。'],
          ['工具栏按钮 → 添加自定义按钮 → 执行方式 → 自定义 → 业务接口 → 配置事件链 → 扩展接口', '点击工具栏按钮时调用事件链中的后端扩展接口。', 'toolbarEvent', '打开工具栏按钮的事件链，添加扩展接口步骤并绑定工具栏按钮接口。保存事件链并发布列表。'],
          ['工具栏按钮 → 执行方式 → 自定义 → 打开列表 → 配置列表 → 高级映射 → 选择回调', '为单选或多选绑定前端回调，处理弹窗选择结果。', 'listSelection', '在工具栏按钮选择单选或多选，把 guideSelectionCallback 填入「选择回调」，发布后在目标列表选择并确认。'],
          ['工具栏按钮 → 适用条件 → 显示条件或启用条件 → 添加条件', '使用已注册的条件控制工具栏按钮是否显示或可用。', 'buttonCondition', '在工具栏按钮的显示条件或启用条件中添加「操作条件与参数编辑器」，按场景选择是否允许没有当前行。'],
          ['工具栏按钮 → 权限码 → 自定义权限', '选择自定义权限码，控制哪些用户可以使用该工具栏按钮。', 'permissionOptions', '把「业务复核」权限赋予对应角色，在工具栏按钮的权限码里选择该权限，发布后用实际角色验证。']
        ]),
        tableTopic('custom-list-rendering', '列表与单元格渲染', [
          ['列表设置 → 扩展渲染 → 自定义列表组件', '使用已注册的前端组件渲染列表，可配合同名的后端 Provider 增强列表结构。', 'listRenderer', '在列表设置的扩展渲染中选择 GuideList，发布列表并检查数据和翻页。'],
          ['字段配置 → 某列的设置 → 列展示 → 渲染组件', '为单元格选择已注册的前端渲染组件。', 'cellRenderer', '在「渲染组件」选择 GuideCell，按需设置前缀，发布列表查看单元格效果。'],
          ['字段配置 → 某列的设置 → 取值方式 → 扩展接口', '用后端扩展接口计算普通列或虚拟列的值。可先添加虚拟列再配置。', 'listColumn', '将列取值方式切换为「扩展接口」，绑定 GuideColumnProvider 对应的接口，保存并发布列表。'],
          ['配置管理 → 列表列模板 → 新建模板或编辑 → 数据与查询 → 数据来源 → 取值方式 → 扩展接口', '把使用后端接口取值的列保存为可复用模板。', 'listColumn', '在列模板的数据来源中绑定 GuideColumnProvider 对应的接口，保存模板，应用到目标列表并发布。'],
          ['配置管理 → 列表列模板 → 新建模板或编辑 → 显示与预览 → 单元格显示 → 渲染组件', '把自定义渲染组件纳入列模板，供其他列表选用。', 'cellRenderer', '在模板的单元格显示中选择 GuideCell，保存模板，应用到目标列表并发布。']
        ]),
        tableTopic('custom-list-events', '列表事件', [
          ['顶部事件绑定 → 加载列表 → 替代平台处理 → 扩展接口', '通过后端扩展接口提供自定义列表查询结果。', 'listLoad', '在「加载列表」事件新增步骤，执行位置选「替代平台处理」，绑定 GuideListLoadProvider 对应的接口并发布。'],
          ['顶部事件绑定 → 加载详情／新增数据／修改数据／删除数据／批量删除 → 扩展接口', '在对应的标准操作事件链中配置后端扩展接口。', 'listDataEvents', '为目标事件在默认处理后追加接口步骤，保存事件链并发布列表。'],
          ['顶部事件绑定 → 导出列表 → 扩展接口', '设计器提供事件链配置。内置导出仍走标准导出链路。', 'listExport', '可在「导出列表」事件中保存扩展接口步骤。内置导出仍按标准链路执行。']
        ])
      ]
    },
    {
      id: 'custom-form',
      title: '表单设计',
      summary: '先打开「实体配置 → 表单」选定表单。整表渲染在新建或编辑表单时配置。表单事件也可从表单列表直接打开。',
      topics: [
        tableTopic('custom-form-rendering', '表单与字段组件', [
          ['新建或编辑表单 → 渲染方式 → 自定义表单 → 自定义组件', '使用已注册的前端组件渲染整张表单，可在设计器中设置组件参数。', 'formRenderer', '在表单管理将渲染方式改为「自定义表单」，选择 GuideSummaryForm，保存并发布表单。'],
          ['设计 → 选中字段 → 基础与布局 → 基础属性 → 组件类型 → 项目自定义', '为单个字段选择已注册的项目自定义组件。', 'formField', '在文本字段的「组件类型 → 项目自定义」下选择 guideTextField，保存并发布表单。']
        ]),
        tableTopic('custom-form-buttons', '自定义按钮', [
          ['设计 → 设置 → 按钮与操作 → 自定义按钮 → 更多 → 执行方式 → 函数', '通过注册名绑定前端函数，点击时使用当前表单上下文执行。', 'formButtonFunction', '把 guideFormAction 填入按钮的「函数名称」。保存按钮并发布表单后，点击按钮验证名称回填。'],
          ['设计 → 设置 → 按钮与操作 → 自定义按钮 → 更多 → 执行方式 → 组件', '绑定前端弹窗组件，组件可将确认结果回填表单。', 'formButtonComponent', '把表单按钮执行方式设为组件，选择 GuideSummaryForm。发布表单后点击按钮，在弹窗修改名称并应用。'],
          ['设计 → 设置 → 按钮与操作 → 自定义按钮 → 更多 → 执行方式 → 业务接口 / 事件链', '保存按钮后，点击按钮所在行的「事件链」，再选择后端扩展接口。', 'formButtonEvent', '保存按钮后打开该行的「事件链」，在主要处理步骤绑定表单按钮接口，保存并发布表单。']
        ]),
        tableTopic('custom-form-validation', '字段校验与前端脚本', [
          ['设计 → 选中字段 → 数据校验 → 自定义校验 → 校验器', '选择已注册的前端校验器，可按当前表单的其他字段值校验。', 'validator', '把 guideMinLength v1 绑定到项目名称，普通项目配置为至少 3 个字符，外部项目配置为至少 6 个字符。发布后输入「示例项目」，将项目类型切换为外部项目并提交，验证名称字段的错误提示。'],
          ['设计 → 选中字段 → 数据校验 → 自定义校验 → 校验器 → 字段远程预检 → 预检接口', '为单个字段绑定填写时使用的后端预检接口。', 'formPrecheck'],
          ['设计 → 选中字段 → 联动与事件 → 前端脚本事件 → 配置前端脚本 → 处理函数', '在字段组件事件发生时调用注册的前端处理函数。适用于管理端表单。', 'fieldEventHandler', '在支持失去焦点事件的文本字段中选择「处理函数」及 guideTrimText v1，再保存并发布表单。'],
          ['设计 → 选中字段 → 联动与事件 → 前端脚本事件 → 配置前端脚本 → 代码片段', '为管理端表单的字段组件事件编写前端代码片段。', 'fieldEventSnippet', '发布后输入带首尾空格的文本，离开字段时检查当前值。']
        ]),
        tableTopic('custom-form-data', '默认值、选项数据与事件', [
          ['设计 → 选中字段 → 基础与布局 → 默认值 → 数据源 → 配置', '将数据源绑定到字段初始值，可选择后端扩展接口或表达式等来源。', 'fieldDefault', '打开字段的默认值数据源配置，选择 GuideFieldDefaultProvider 对应的接口，发布后用新增模式验证。'],
          ['设计 → 选中级联选择字段 → 基础与布局 → 组件配置 → 级联数据接口', '将级联数据来源设为接口后，绑定用于加载层级选项的后端接口。', 'cascader', '级联数据来源选「接口」，加载方式选一次加载，再选择 GuideCascaderProvider 对应的接口。'],
          ['设计 → 选中数据选择器字段 → 基础与布局 → 组件配置 → 来源类型 → 自定义接口', '绑定分页查询、按标识查询和字段描述接口，为选择器提供数据。', 'dataPicker', '分别绑定分页查询、按标识查询及可选的字段描述接口，保存后发布表单。'],
          ['设计 → 选中字段 → 联动与事件 → 事件与回填 → 扩展接口', '在字段值变化、选择实体后或字段按钮点击时调用后端接口，可使用返回值回填。', 'fieldEvent', '在事件与回填中选目标事件，添加扩展接口步骤，将结果中的 description 映射到目标字段。'],
          ['设计 → 选中子表单或明细表 → 子页面 → 子表数据源', '配置子表行数据，以及加载后、提交前使用的扩展接口。', 'subform', '在「子表数据源」中把子表行加载绑定到 GuideSubformRowsProvider 对应的接口，发布后用新增表单验证。']
        ]),
        formEventTopic
      ]
    },
    {
      id: 'custom-entity',
      title: '实体级配置',
      summary: '从「实体配置」进入目标实体所在行。',
      topics: [
        tableTopic('custom-entity-behaviors', '编码与默认事件', [
          ['实体行 → 编码 → 生成方式 → 自定义生成 → 编码生成器', '为新增的实体记录绑定后端编码生成器。', 'codeGenerator'],
          ['实体行 → 设计 → 默认事件 → 扩展接口', '在实体级配置默认事件链，供该实体的表单或列表按继承规则使用。', 'entityEvents', '在默认事件为「加载详情」绑定 GuideEntityEventProvider 对应的接口，并在继承该默认事件的列表或表单重新发布后验证。']
        ])
      ]
    },
    {
      id: 'custom-extension-catalog',
      title: '扩展目录',
      summary: '在扩展管理中维护可配置的扩展，再到对应设计器绑定。',
      topics: [
        tableTopic('custom-extension-registration', '扩展注册入口', [
          ['定制开发 → 扩展管理 → 新增扩展接口 → 实现类型 → 已注册 Provider', '把已注册的后端 Provider 发布为可选择的扩展接口，供人员解析、条件、数据源和事件等功能按能力绑定。', 'catalogProvider', '保存扩展接口后，在列表列的「取值方式 → 扩展接口」选择新建接口。'],
          ['定制开发 → 扩展管理 → 新增 UI 扩展', '登记用于自定义表单、列表或字段的前端扩展。', 'catalogUi', '在「新增 UI 扩展」选择「自定义表单」，填写注册名 GuideSummaryForm 和实现版本 1，配置可见范围并启用。'],
          ['定制开发 → 扩展管理 → 扩展类型', '按类型检索随项目代码注册的列表按钮函数、渲染组件和字段校验器等扩展。', 'catalogType']
        ])
      ]
    }
  ]
}
