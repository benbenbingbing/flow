export const CONFIG_FIELD_HELP = Object.freeze({
  'entity.teamVisibilityLevel':
    '相关人查看改为列表绑定 TEAM 规则。此开关不再参与运行时计算。',
  'entity.permissionFilterTeam':
    '相关人只包含已在该记录 team 表留下参与事件的人。尚未生成任务的下一审批人不算相关人。',
  'entity.permissionFilterHasTodo':
    '匹配 process_task 中当前用户未完成的待办。会签按人一条；办理人可见数据应绑这条，不要再用实体当前办理人字段。',
  'entity.permissionRuleEffect':
    'ALLOW 把规则计算出的范围加入可见结果；DENY 从最终结果中排除该范围。多条规则会与实体和列表的数据范围一起计算。',
  'entity.permissionMatchLogic':
    'OR 表示命中任一适用对象条件即可应用规则；AND 表示用户必须同时满足全部条件。',
  'entity.permissionScopeType':
    '决定规则按全部用户、指定用户、角色、用户组、部门、组织或自定义 SQL 匹配。部门和组织还可选择是否包含下级。',
  'entity.permissionMatchSql':
    '只写判断当前用户是否命中的条件，不要写完整语句。不能引用主表别名 biz。可用 #{userId}、#{username}、#{deptId}、#{orgId}。',
  'entity.permissionFilterSql':
    '选择「自定义 SQL」后只写 WHERE 条件。主表别名统一为 biz，例如 biz.create_by = #{userId}。运行时会替换成实体物理表。',
  'entity.optionsInterface': [
    '1. 后端实现 UiDataSourceProvider，加 @Component 注册并部署。execute(...) 在 FIELD_OPTIONS 调用时返回选项数组，例如 [{"value":"WH-01","label":"一号仓库"}]。',
    '2. 在「定制开发 → 扩展管理」新增扩展接口。实现类型选「已注册 Provider」，选择 getCode() 对应的 Provider，实现入口填代码约定的编码（如 WAREHOUSE_OPTIONS）。业务上下文选「表单（FORM）」，数据影响选「只读查询（READ）」，作用范围包含当前实体，输出 Schema 填 {"type":"array"}，状态设为启用。',
    '3. 回到实体属性选择接口，保存并发布实体。使用该字段的表单发布后自动继承。业务数据保存时校验编码格式，不调用接口核验编码。'
  ].join('\n'),
  'entityList.fixedFilters':
    '选择字段、比较方式和条件值；多条条件必须同时满足。固定条件保存并发布后与数据权限共同生效，用户筛选不能放宽它。留空仅表示不附加固定条件，不授予数据权限。',
  'entityList.dataScopeMode':
    '本列表只使用自己绑定的数据规则。未绑定允许规则时，有列表权限的人看到全部数据。',
  'entityList.selectionMode':
    '不可选择时隐藏勾选框；可选择时允许勾选多条。选择模式由你独立设置，工具栏按钮不会自动开启勾选。若按钮需要选择数据，请自行将列表设为可选择；各按钮仍单独约束执行所需条数。表单选择器及打开列表的单选、多选由调用方配置。',
  'entityList.selectionReturnMappings':
    '点击“添加映射”，选择来源字段并填写返回名称。每条选中记录都会在 selectionData 中附加这些字段；不添加时保留原记录，不生成附加映射。表单自动回填需在引用字段的“配置快捷回填”中单独设置。',
  'entityList.defaultSort':
    '不配置时，平台默认查询按创建时间（create_time）降序，最新创建的记录在前。系统表没有创建时间字段时按 ID 升序；两者都没有时不指定排序。若使用自定义查询，则以该查询返回的顺序为准。',
  'entityList.queryType':
    '决定如何匹配查询结果。选择“为空”或“非空”后，在列表查询区勾选即可按空值筛选。单选字段使用下拉多选时，默认按“包含于”匹配任一所选值。',
  'entityList.columnWidth':
    '单位为像素（px），例如 160 表示 160px。大于 0 时使用固定列宽；设为 0 时自动分配宽度，并以“最小宽度”为下限。',
  'entityList.columnSortable':
    '默认关闭。开启并保存、发布后，可点击列表表头切换升序、降序和取消排序。排序按字段原始值对全部匹配数据生效，切换时回到第一页；取消后恢复列表默认排序。字段组合、扩展接口和虚拟列在分页后生成，不支持排序。',
  'entityList.columnMinWidth':
    '单位为像素（px），默认 100px。仅在“列宽”为 0（自动）时生效，自动分配的列宽不会小于此值；设置固定列宽后，此项不生效。',
  'entityList.dataSourceType':
    '含义：决定当前列从哪里取得显示值，三种方式互斥。使用方法：实体字段直接读取当前记录的字段；字段组合使用当前行字段拼接文字；扩展接口调用已配置的列表只读接口计算值。切换方式会清空上一种方式的参数和接口。适用场景：已有字段选实体字段，编号与名称拼接选字段组合，关联查询或业务计算选扩展接口。虚拟列请选择字段组合或扩展接口；系统实体仅支持实体字段。字段组合和扩展接口在分页后计算，仅用于展示，不支持查询条件或排序，也不修改实体原值。',
  'entityList.interfaceExtension':
    '含义：当取值方式为“扩展接口”时，由此接口为当前页记录计算列值。使用方法：必须选择一个已启用的列表只读接口；暂无选项时，先在“扩展管理”创建适用于列表（LIST）、类型为只读（READ）的接口，供列表扩展列（LIST_COLUMN）调用。接口按记录 ID 返回每行的列值，再由“列展示”中的单元格显示配置渲染。适用场景：关联数据查询、汇总金额或其他业务计算。结果只用于显示，不写回实体字段，不支持按该列查询或排序。',
  'entityList.fieldTemplate':
    '含义：把当前行的多个字段组合成一段展示文字。使用方法：以 ${字段编码} 引用字段，例如 ${code}-${name}；code 为 A001、name 为合同审批时显示 A001-合同审批，其他文字原样保留，字段为空时使用单元格“空值文本”。适用场景：编号与名称、姓名与部门等组合展示。组合只读取当前行，不执行脚本、不查询其他记录，也不写回原始字段；在分页后生成，因此不支持作为查询条件或排序字段。',
  'entityForm.interfaceExtension':
    '自定义数据源需实现 UiDataSourceProvider 接口，加 @Component 注册为 Spring Bean；getCode() 提供唯一编码，getDisplayName() 提供名称，execute(...) 执行业务逻辑。部署后在“定制开发 → 扩展管理 → 接口”选择“已注册 Provider”创建并启用接口，业务上下文设为 FORM，作用范围选“全部实体”或包含当前表单所属实体，再在此绑定。',
  'entityForm.fieldPrecheckProvider': [
    '在业务模块中实现 FormFieldPrecheckProvider 接口，并用 @Component 注册为 Spring Bean。接口位于 com.workflow.contracts.entity.form.spi 包。',
    '用 getCode() 和 getDisplayName() 声明编码和名称，版本默认为 1。在 validate(Input input) 中读取 input.value() 并执行只读校验。通过时返回 new Result(true, "")，失败时返回 new Result(false, "提示原因")。',
    '部署实现后，在下拉框中选择对应的接口和版本。'
  ].join('\n'),
  'entityForm.fieldPrecheckRelatedFields':
    '选填。所选字段的当前值（含未保存的修改）会随当前字段一起送检，后端通过 input.formData() 按字段编码读取。勾选「值变化」后，修改关联字段也会触发当前字段的预检。',
  'entityList.renderComponent':
    '含义：决定已取得的列值如何展示，不负责取值，也不修改原始字段。使用方法：保留自动匹配使用平台默认显示；也可指定文本、状态标签、日期或已注册的渲染组件，再填写其显示参数。只列出当前实体可用的扩展，未设置适用范围的扩展对全部实体可见。适用场景：状态显示为彩色标签、日期格式化或定制单元格样式。开启脱敏后统一以脱敏文本展示；无论使用哪种取值方式，显示设置都在取得列值后生效。',
  'uiConfig.releaseMode':
    '表单统一发布覆盖当前配置，所有引用入口立即使用当前内容，无需重新发布流程。列表保留自己的发布机制。',
  'form.inputParameterSchema':
    '声明当前页面接收的参数。来源表单、列表按钮或父表单可传入业务值，数据源和接口通过 params.参数编码 读取；在参数用途中配置字段初始化或列表查询，保存并发布后生效。',
  'formNode.subFormLayout':
    '“分行”用表单方式编辑单条或少量明细；“表格”适合多条结构相同的明细。',
  'formNode.subFormParameterContract':
    '运行参数用于子表单数据源、联动和事件，不直接保存；初始化子字段只在目标字段为空时写入。父子关系外键始终由系统维护，不能在这里手工映射。',
  'formDataSource.usage':
    '新增时初始化整表可配置打开表单事件，并限定打开方式为新增。AFTER_LOAD 在表单数据加载后加工数据；BEFORE_SUBMIT 在提交前校验或转换，由后端执行最终逻辑。',
  'entitySelection.overwrite':
    '始终覆盖会替换目标现值；仅空值覆盖会保护用户已填写内容；覆盖前确认会在存在旧值时询问用户。',
  'entitySelection.clearOnEmpty':
    '控制来源字段为空或清除实体选择时，目标字段是同步清空还是保留原值。',
  'actionRule.visibleWhen':
    '按钮的第一层判断。显示条件不满足时直接隐藏按钮，不再评估启用条件；适合当前场景没有必要暴露的操作。',
  'actionRule.enabledWhen':
    '仅在按钮通过显示条件后判断。启用条件不满足时按钮仍然可见，但不可点击，并展示配置的禁用提示。',
  'actionRule.disabledMessage':
    '启用条件不满足时展示给用户的原因。请写清限制主体、当前状态或下一步，例如“仅本人未流转草稿可以删除”。',
  'process.multiInstanceCompletionCondition':
    '开启后等全部人办完再判断通过率。关闭后，达到通过率时立即通过，剩余人员全部通过仍达不到阈值时立即驳回。',
  'process.serviceImplementationType':
    'Java 类需实现 Flowable JavaDelegate 并填写全限定类名；Spring Bean 同样实现 JavaDelegate、加 @Component，并填写 ${beanName}。外部 HTTP 使用 REST 配置。',
  'process.sequenceConditionType':
    '无条件会直接通过；表达式在计算为真时通过；默认流只在同一网关其他条件都未命中时使用，一个排他网关只能有一条默认流。',
  'process.sequenceConditionProvider':
    '在业务模块实现 SequenceFlowConditionProvider，并加 @Component 注册为 Spring Bean，类须位于应用的组件扫描范围内。getCode() 返回唯一稳定编码（如 expenseRoute），getDisplayName() 返回下拉显示名称（如“费用审批分支判断”），evaluate(SequenceFlowConditionRequest request) 返回 boolean。部署并重启后端服务后，按名称或编码搜索即可选到，无需另在扩展管理中创建或启用。实现中可用 request.processInstanceId() 查询本实例的审批记录，用 request.variables() 读取流程变量；只做查询和判断，true 表示条件命中，异常会阻止本次提交。',
  'process.allowManualCc':
    '开启后任务办理人可临时选择额外知会人；关闭后只能执行节点预配置的知会规则。',
  'process.slaCalendarSource':
    '决定 SLA 工作时间从节点、流程、业务归属部门、发起人部门还是系统默认日历解析。自然时间口径不受日历影响。',
  'process.actionTriggerTiming':
    '决定动作在哪个流程生命周期事件执行；可用时机会随当前作用域变化。新增自定义时机需实现 FlowActionTriggerProvider 并注册为 Spring Bean。',
  'process.actionExecutionMode':
    '事务内同组动作按排序同步调用；提交后动作允许并行，需先后执行请设置前置动作，并使用幂等与重试。“办理执行后”仍可能在事务内，不等同于事务已提交。',
  'process.actionFailurePolicy':
    '事务内可选择回滚或记录后继续；提交后可选择自动重试或记录后忽略。也可选择已注册的自定义策略，在动作抛出异常后决定处理方式。可用策略会随执行方式变化。',
  'process.actionFailureStrategy':
    '实现 FlowActionFailureStrategyProvider 接口（无需继承基类），加 @Component 注册为 Spring Bean。descriptor() 声明唯一编码和版本、支持的执行方式、可能的处理结果及参数定义；decide(context, configuration) 在动作抛异常后返回 FailureDecision，只计算处理决定，不直接写业务数据。可参考 ProjectCustomFailureStrategy。部署后在此选择策略、填写参数，保存并发布流程。灰色项表示执行方式不匹配，或策略可能重试但当前动作处理器的 retryable() 未返回 true；具体原因显示在选项下方。',
  'process.flowActionHandler':
    '后端自定义需实现 FlowActionProvider、加 @Component；Bean 名称即处理器编码。需要类型化参数时可实现 TypedFlowActionProvider。',
  'process.personResolver':
    '后端自定义需实现 PersonResolverProvider、加 @Component，并在 descriptor() 中声明唯一编码、适用场景和参数 Schema。',
  'uiEvent.inheritanceMode':
    '表单或列表的上级是实体「默认事件」中配置的同名事件；字段或按钮的上级还包括所在表单或列表的同名公共事件。继承并追加会保留上级步骤；替换上级会移除这些上级步骤，仅使用当前层步骤；禁用自定义会清空截至当前层的自定义步骤。是否替代平台默认动作仍由步骤执行位置决定。',
  'uiEvent.formButtonInheritanceMode':
    '表单按钮的上级包括实体「默认事件」和当前表单公共配置中的同名事件。“继承并追加”保留这些上级步骤，“仅使用当前层”清除这些上级步骤，仅使用当前按钮的步骤。自定义按钮没有平台默认动作；如需停用按钮，请关闭按钮的“启用”开关，不要用继承方式代替。',
  'uiEvent.stepStrategy':
    '前置在平台默认处理前执行；替代平台处理会取代默认逻辑且同一事件最多一个；后置在默认处理成功后执行。',
  'uiEvent.formButtonStepStrategy':
    'FORM_BUTTON_CLICK 没有平台默认动作。步骤按“前置处理 → 主处理 → 后置处理”执行；最终有效链必须恰好包含一个无执行条件的主处理（底层值为 REPLACE），主处理结果供后置步骤使用。条件请配置在按钮显示/启用规则或前置、后置步骤中。',
  'uiEvent.inputMapping':
    '把当前事件数据组装成接口入参。左侧填写来源路径。配置表单事件时，可直接选择当前事件支持的字段、参数或上下文，也可输入自定义路径后按回车。右侧填写接口参数路径，例如 input.form.customerId → customerId。不配置时会直接使用事件原始输入。用户、任务、流程等身份信息由服务端上下文提供。',
  'uiEvent.outputMapping':
    '把接口结果或当前事件数据写入目标字段：左侧填写来源路径，右侧选择或填写回填路径，并可设置值转换和覆盖策略。未选择扩展接口时，本步骤至少需要配置一条字段回填。',
  'uiEvent.lifecycleInputMapping':
    '将表单字段和运行信息映射到接口参数。表单字段从 data.字段编码 读取，打开方式从 input.mode 读取，加载后处理还可读取 params.参数编码。留空时传入完整的当前数据和运行信息。',
  'uiEvent.lifecycleOutputMapping':
    '将接口返回值回填到表单字段。左侧填写返回值中的路径，右侧选择字段编码。留空时将返回对象按字段名合并到表单数据，后续步骤可以读取已回填的值。',
  'uiEvent.failurePolicy':
    '停止执行会返回错误；记录后继续会跳过失败步骤；按空结果继续会把失败步骤当作空结果再执行后续映射。',
  'uiEvent.extensionInterface':
    '直接选择本步骤调用的扩展接口。事件配置只保存接口 ID；具体后端实现、输入输出契约和执行策略都由该接口记录统一定义。',
  'extensionInterface.backendImplementation':
    '已注册 Provider 需实现平台接口并以唯一编码注册。每条扩展接口只绑定一个可调用能力，不在设计器中继续选择操作。',
  'extensionInterface.providerOperationCode':
    'Provider 内部能力编码只用于后端把这条接口记录路由到已有实现入口，属于高级实现配置，不会成为设计器的第二层选项。',
  'extensionInterface.implementationConfig':
    '该扩展接口自己的静态实现参数，不是页面每次调用时传入的 input。复杂组合逻辑应在后端 Provider 内封装。',
  'extensionInterface.inputSchema':
    '声明扩展接口接收的输入结构，用于设计映射提示和运行前校验。支持标准 JSON Schema；填写空对象表示不限制。',
  'extensionInterface.outputSchema':
    '声明扩展接口返回的稳定结构，用于字段映射提示和运行结果校验。发布后调整结构可能影响已绑定页面。',
  'extensionInterface.debugInterface':
    '含义：当前正在调试的单条扩展接口，只读显示。使用方法：如需切换，关闭弹窗后从目标接口所在行点击“调试”。适用场景：接口保存后、正式绑定前，确认它能在真实页面上下文中运行。',
  'extensionInterface.debugBusinessContext':
    '含义：接口声明的 FORM、LIST 或 ENTITY 运行上下文，系统据此校验实体、权限和数据范围。使用方法：该项随所选接口自动确定；如不符合预期，请编辑接口的业务上下文。适用场景：模拟接口未来在表单、列表或实体变更中的真实执行环境。',
  'extensionInterface.debugConfigObject':
    '含义：用于本次调试的具体表单、列表或实体。使用方法：选择最终计划绑定此接口的真实配置对象，系统会校验访问权限及接口作用范围。适用场景：同一接口可用于多个页面时，分别选择各对象验证权限、字段和数据范围。',
  'extensionInterface.debugUsage':
    '含义：调用用途表示接口未来在哪个位置或时机执行，并进入执行上下文和缓存键。使用方法：选择与未来绑定相同的编码，例如 FIELD_OPTIONS、DETAIL_LOAD 或 DATA_UPDATE。适用场景：验证不同调用位置下的权限、缓存和返回结构；调试不会创建正式绑定。',
  'extensionInterface.debugInput':
    '含义：传给接口的业务 JSON 对象，不包含系统身份等可信上下文。使用方法：填写合法 JSON，字段及类型须符合接口输入 Schema；无参数时填写 {}。适用场景：传递查询条件、记录 ID、分页参数或待处理字段，并验证必填项和类型约束。',
  'extensionInterface.debugResult':
    '含义：显示本次执行返回的格式化 JSON 或错误信息。使用方法：对照调用用途、输出 Schema 及后续结果映射核对结构。适用场景：验证选项列表、分页结果、字段回填以及异常或空结果；内容不会自动保存为页面配置。',
  'entityVersion.enabled':
    '启用后，保存的生成时机才会自动匹配数据变化，也允许具备权限的用户手工固化。停用会停止生成新版本，但不会删除已有历史版本。',
  'entityVersion.triggerType':
    '根实体变化监听当前实体写入；关联数据变化监听所选关系中的数据写入；手工固化只在用户或流程显式请求时生成版本。',
  'entityVersion.triggerCode':
    '生成时机的稳定业务标识，会随数据版本一起保存并用于追溯。创建后不可修改；名称可以调整，但不要把同一编码复用于另一种含义。',
  'entityVersion.triggerRelation':
    '仅“关联数据变化”使用。所选关系必须已加入固化范围；其子记录变化命中条件后，会为对应根记录生成完整版本。',
  'entityVersion.sourceTypes':
    '限定根实体变化由表单、审批、流程动作、接口、导入、批量或系统任务等哪些入口触发。留空表示不按入口限制。',
  'entityVersion.operationTypes':
    '限定生成时机匹配新增、修改、删除、状态变化、变更生效或幂等写入中的哪些操作；留空表示匹配全部操作。',
  'entityVersion.businessIntents':
    '只匹配运行上下文中相同编码的业务意图，例如审批通过或变更生效；留空表示不按业务意图限制。',
  'entityVersion.triggerCondition':
    '在入口、操作和业务意图均匹配后继续判断。字段默认读取变更后的记录，可用 all、any、not 组合条件；{} 表示不限制。',
  'entityVersion.triggerPriority':
    '同一次变化命中多个生成时机时，只采用优先级最高的一项生成版本；数值越大优先级越高。',
  'entityVersion.titleTemplate':
    '生成版本标题的模板。可用 ${versionNo}、${triggerName}（兼容 ${scenarioName}）和 ${businessIntentName}；未填写时使用版本号和生成时机名称。',
  'entityVersion.scopeFields':
    '“全部已发布字段”会在保存配置时冻结当时的字段集合；“指定字段”只固化选中的稳定字段编码。之后实体字段变化不会改写历史版本。',
  'entityVersion.scopeRelation':
    '选择要随根记录一起固化的已发布实体关系。保存配置时会冻结关系路径和展示定义，后续关系定义变化需重新检查并保存配置。',
  'entityVersion.scopeFilter':
    '只固化满足固定条件的关联记录；“全部满足”要求每个条件都成立，“任一满足”只需一个条件成立。未添加条件表示不过滤。',
  'entityVersion.scopeMaxRows':
    '该关系单次最多固化的行数，实际还会受全局“单关系最多”限制；任一上限被超过时，本次版本整体生成失败。',
  'entityVersion.scopeLimits':
    '单关系最多是所有关系的全局上限，整版最多限制关联总行数，整版大小限制快照体积；实际还会取每个关系自身上限，超限时不会保存截断版本。',
  'entityVersion.diffChangedOnly':
    '只决定打开版本比较时是否默认隐藏未变化字段和关联行，不影响版本中实际固化的数据，也可在比较页面临时切换。',
  'entityVersion.diffTrackOrder':
    '开启后比较会把同一关联记录的位置变化识别为“移动”；关闭后只比较记录新增、删除和字段变化。',
  'entityVersion.diffIgnoredFields':
    '所选字段仍会固化在版本快照中，但版本比较不会把它们的值变化计入差异，适合更新时间等高频噪声字段。',
  'embed.application.internalId':
    '填写“开放集成”应用详情中的内部 Application ID。OAuth 换取 Token 使用 Client ID（client_id），二者不能互换。',
  'embed.version.cas':
    '用于防止多人或多标签页静默覆盖配置的乐观锁版本，不是 Draft / Published Revision；发生 409 时请刷新后重新修改。',
  'embed.view.key':
    '第三方创建 Launch 时提交的稳定业务标识，不是数据库 ID。对外使用后不要改名或复用为其他页面。',
  'embed.view.surface':
    'LIST 是列表容器，可开放 LIST、VIEW、CREATE；FORM 是直接表单入口，只可开放 VIEW、CREATE。',
  'embed.view.entityCode':
    '从已发布实体中选择。页面显示实体名称，系统会在配置内部保存稳定引用；后续列表和表单只会从该实体下加载。',
  'embed.view.listKey':
    '选择当前实体下已有 ACTIVE 版本的列表。页面显示列表名称，系统在内部保存稳定引用；仅 LIST 类型使用。',
  'embed.view.defaultFormId':
    '选择当前实体下已有 ACTIVE 版本的表单。LIST 中用于 VIEW / CREATE 打开记录，FORM 中就是直接嵌入的目标表单；无需填写 ID 或版本号。',
  'embed.view.entryModes':
    '决定 Launch API 允许进入哪些页面；勾选入口不会自动授予能力，还须开放对应 Capability。',
  'embed.view.capabilities':
    'View 与 Grant 能力用于约束嵌入入口和宿主 Bridge；iframe 内原生页的按钮显隐仍完全按映射 Flow 用户的普通权限、对象权限与 DataScope 计算。',
  'embed.view.fieldPolicyMode':
    'FORM 固定直接引用 Flow 已发布表单：iframe 使用同一发布态字段、布局、联动和内建控件，新 Launch 自动跟随新 Release；第三方的 viewKey 和启动接口不变，不能用 Embed 字段参数另做一份表单。',
  'embed.view.visibleFields':
    '仅 EXPLICIT 模式使用。iframe 可展示的字段必须存在于底层已发布资源，并仍受 Flow 用户权限约束。',
  'embed.view.queryableFields':
    'LIST 中可用于筛选的字段，必须由底层已发布列表声明为可查询。',
  'embed.view.writableFields':
    '仅 EXPLICIT 模式使用。CREATE 可提交的字段必须由底层已发布表单声明为可写；Context 强制值不能被浏览器覆盖。',
  'embed.view.returnableFields':
    '可经 selection.changed / form.saved 回传宿主的字段，必须是 Visible 子集，敏感字段禁止回传。',
  'embed.view.advancedJson':
    '用于 contextSchema、contextBindings、ui 等未在基础表单展开的配置。保存时，上方基础字段会覆盖 JSON 中的同名路径。',
  'embed.provider.type':
    'SIGNED_JWT（推荐）由第三方后端签名人员断言；TRUSTED_EXTERNAL_ID 仅限受信任的服务端直传，不是浏览器传用户名的快捷模式。',
  'embed.provider.subjectNamespace':
    '参与 external subject 摘要域隔离的固定命名空间，不是 JWT Claim。建议按来源系统和环境唯一命名，创建后不可修改。',
  'embed.provider.issuer':
    '必须与人员 JWT 的 iss Claim 完全一致；它不是 Flow 地址，也不是 JWKS URL。',
  'embed.provider.audiences':
    '允许的人员 JWT aud 值，每行一个，必须包含 flow-embed-launch；这里不填 OAuth Client ID。',
  'embed.provider.algorithms':
    '人员 JWT 签名算法白名单，必须与 JWK 密钥类型及 EC 曲线匹配；只开放第三方实际使用的算法。',
  'embed.provider.jwksMode':
    'STATIC_JWK_SET 由 Flow 保存公钥快照并由管理员轮换；REMOTE_JWKS 从受控 HTTPS URL 获取公钥。两种模式都不允许私钥。',
  'embed.provider.publicJwks':
    '只粘贴公开验签材料，每把 JWK 必须有唯一 kid。禁止提交 d、p、q、k 等私钥参数。',
  'embed.provider.jwksUrl':
    '填写身份提供方受控的 HTTPS JWKS 地址，返回内容只能包含公开验签材料。',
  'embed.provider.clockSkew':
    '签发方与 Flow 的时钟误差容忍，不会延长 Session；值越大，断言可被接受的时间窗口越大。',
  'embed.provider.maxAssertionLifetime':
    '限制人员 JWT 的 exp - iat，与 Clock Skew、Launch Code TTL、Session 时长都不同；生产应使用短期断言。',
  'embed.binding.identityProvider':
    '决定 External Subject 由哪套信任策略验证。Launch 只会在 Application、Provider 和 Subject 三者精确匹配时命中 Binding。',
  'embed.binding.externalSubject':
    'SIGNED_JWT 时必须与 JWT sub 精确一致。应使用稳定且不可复用的外部用户 ID，不要使用邮箱或显示名；原文不会持久化。',
  'embed.binding.flowUserId':
    'Flow 用户内部 ID，不是用户名或手机号；用户必须存在且启用，映射后仍按该用户角色、字段权限和 DataScope 鉴权。',
  'embed.binding.subjectHint':
    '仅用于管理员识别 Binding 的脱敏前后缀，不是 Subject 原文或摘要，也不能用它做精确查找。',
  'embed.grant.identityProvider':
    '限定该 Application 访问 View 时使用的人员断言来源，必须与对应 Binding 的 Provider 一致。',
  'embed.grant.trustedSubjectAssertion':
    '仅 TRUSTED_EXTERNAL_ID Provider 可启用，SIGNED_JWT 必须关闭。启用会扩大服务端信任边界，浏览器仍不得直接声明用户。',
  'embed.grant.allowedOrigins':
    '填写第三方宿主页面的 window.origin（协议、域名、可选端口），不是 Flow Embed 地址；仅允许精确 HTTPS Origin，不含路径或通配符。',
  'embed.grant.capabilityCeiling':
    '该 Application 在此 View 上的能力上限，只能收窄 View 能力，不能放大；最终仍与 Flow 用户权限和数据范围取交集。',
  'embed.grant.maxActiveSessionsPerUser':
    '同一 Grant + Flow 用户允许同时处于 ACTIVE 的 Session 数量；达到上限后，新 Launch 在兑换 Session 时会被拒绝。',
  'embed.grant.maxSessionSeconds':
    '单个 Embed Session 的绝对最长时长，不是空闲超时；实际时长还会受平台上限和授权到期时间约束。',
  'embed.grant.maxConcurrency':
    '该 Application + Grant 允许同时执行的 Runtime 请求数，不是用户数或 Session 数。',
  'embed.grant.launchRate':
    '该 Application + Grant 每分钟可签发的 Launch 数量上限；超限返回 429，宿主后端应按 Retry-After 重试。',
  'embed.grant.runtimeRate':
    '该 Application + Grant 每分钟可执行的 iframe Runtime API 请求上限；每个 Session 还受平台硬上限约束。',
  'embed.grant.expiresAt':
    '授权的绝对到期时间。到期后不再签发 Launch，已建立 Session 的后续 Runtime 请求也会被拒绝。',
  'embed.operations.queryScope':
    'Application ID 或 View ID 至少填写一项，两项同时填写时按交集查询。未选时间默认近 24 小时，最长可查 31 天。',
  'embed.operations.launchStatus':
    'ISSUED 表示尚未兑换，CONSUMED 表示已兑换为 Session，EXPIRED 表示启动码超时，REVOKED 表示已撤销。已兑换后应撤销 Session。',
  'embed.operations.sessionStatus':
    'ACTIVE 仍可使用；LOGGED_OUT 由 iframe 正常退出；EXPIRED 已超时；REVOKED 由管理员撤销。终态 Session 不能恢复。',
  'embed.operations.absoluteExpiry':
    '该 Session 无论是否持续活动都会失效的绝对时间，与最后活动时间和空闲超时不同。',
  'embed.operations.bulkScope':
    '按 View 撤销只影响该嵌入视图；按 Application 撤销影响该接入应用的所有 View。撤销不可恢复，超过 200 条需继续下一批。',
  'workCalendar.scopeType':
    '部门绑定优先于组织绑定；同一范围命中多个日历时，使用优先级更高且处于生效日期内的绑定。'
})

export function getConfigFieldHelp(helpKey) {
  return CONFIG_FIELD_HELP[String(helpKey || '').trim()] || ''
}

// 与表单数据源运行时和可用接口筛选保持一致，避免把加载读取误配为提交写入。
const FORM_DATA_SOURCE_USAGE_HELP = Object.freeze({
  FORM_INIT: '初始化数据（FORM_INIT）：选择 READ 接口，仅在新增记录时返回整表初始数据。',
  FIELD_OPTIONS: '字段选项（FIELD_OPTIONS）：选择 READ 接口，为下拉、单选、多选等提供候选项；输出 Schema 的根类型须为 array。',
  FIELD_DEFAULT: '字段默认值（FIELD_DEFAULT）：选择 READ 接口，新增记录初始化时仅在当前字段为空时填入返回值。',
  SUBFORM_ROWS: '子表行数据（SUBFORM_ROWS）：选择 READ 接口，为子表单或明细表加载行数据；输出 Schema 的根类型须为 array。',
  AFTER_LOAD: '加载后处理（AFTER_LOAD）：选择 READ 接口，在表单数据加载后加工或补充数据，返回字段对象供表单回填。',
  BEFORE_SUBMIT: '提交前处理（BEFORE_SUBMIT）：选择 WRITE 接口，在保存前校验或转换待提交数据，最终逻辑由后端在保存事务中执行。'
})

/** 按当前绑定用途组合接口开发指引；级联选项额外说明其请求和返回协议。 */
export function getFormDataSourceInterfaceHelp(usage, { cascader = false } = {}) {
  const usageKey = String(usage || '').trim().toUpperCase()
  const usageHelp = FORM_DATA_SOURCE_USAGE_HELP[usageKey]
    || ({ FIELD_PICKER_SCHEMA: '只读字段描述接口，返回 schemaVersion、valueField、labelField、fields 和 columns。获取字段后保存并发布表单。',
      FIELD_PICKER_QUERY: '只读分页接口，从 input.picker 读取 pageNum、pageSize、keyword，返回 {records,total}。',
      FIELD_PICKER_RESOLVE: '只读按键解析接口，从 input.picker.values 读取业务键数组，返回记录数组；用于回显和确认前补查，不能依赖当前页。' })[usageKey]
    || '按所选用途提供字段选项、默认值、计算值、子表行数据，或参与表单初始化、加载后及提交前处理。'
  const cascaderHelp = cascader && usageKey === 'FIELD_OPTIONS'
    ? '级联选择通过 input.cascader 传入加载方式、父节点编码、完整父路径和层级。接口返回节点数组；字段名可以在输出映射中配置，逐级加载须提供布尔类型的末级标记。'
    : ''
  return [usageHelp, getConfigFieldHelp('entityForm.interfaceExtension'), cascaderHelp].filter(Boolean).join(' ')
}
