# 前端扩展注册配置手册

路径说明：前端工作区根目录为仓库中的 `workflow-frontend/`，npm 依赖统一在该目录安装；产品清单与自定义清单分别随所属模块保存。

产品扩展位于 `packages/workflow-extensions/src/extensions/`，业务扩展位于 `custom/biz-*/src/extensions/`。每个扩展目录保存实现、专属测试及 PC/移动端共用的注册清单。一个 `*.extension.json` 声明一个类型、名称和版本；构建器递归发现所有子目录，不需要 index.json、import 表或业务注册函数。本手册统一覆盖产品与业务两种来源。

## 一、如何注册并使用

1. 完成 Vue 或 JS 实现，遵守 [契约](../../../../workflow-web/src/extensions/contracts/README.md)；可从 [模板](../../templates/README.md) 复制。
2. 按归属、类型和注册名建立扩展目录，写入 `名称.v1.extension.json`。顶层实现使用 `./pc/...`，移动实现使用 `./mobile/...`，跨端共用的 JavaScript 使用 `./shared/...`。
3. 从 `workflow-frontend/workflow-web/` 运行 `npm run extensions:check`。修改平台字段映射时先运行 `npm run extensions:generate`。
4. 从前端工作区根目录运行 `npm run dev:web` 或 `npm run dev:mobile`，同时监听公共包和清单；生产部署运行前端工作区根目录的 `npm run build`，重新部署构建产物。
5. 在实体表单、列表或按钮设计器选择/填写注册名，再填写实际参数、保存和发布。注册只让实现可用，不会自动为某个实体绑定，也不会生成业务数据。

## 二、文件夹怎么选

| 目录 | 用途与安装归属 |
| --- | --- |
| platform/fields、platform/list-cells | 内置字段、列表单元格 |
| common/validators、common/field-event-handlers | 系统提供的跨业务校验器及事件处理器 |
| examples/demo、examples/contracts | 联调示例及契约示例 |
| custom/biz-<module>/src/extensions | 某一业务的自定义扩展 |

类型目录使用 `forms`、`fields`、`lists`、`list-cells`、`list-buttons`、`list-actions`、`validators`、`field-event-handlers`、`action-conditions`、`permission-providers`。按照实际使用创建目录。

`origin`、`module`、`sourceFile` 由构建器生成，不在 JSON 中填写。目录不是运行权限边界。

## 三、顶层配置项

“可选”表示可以省略；显式填写时仍必须符合类型和限制。

| 属性 | 必填 | 含义、默认行为和填写要求 |
| --- | --- | --- |
| `$schema` | 否，推荐 | 相对本清单文件指向 `packages/workflow-extensions/schemas/extension.schema.json`，用于编辑器补全。 |
| `$comment` | 否，推荐 | 面向开发者的注释字符串，说明用途、绑定位置和特殊约束；不会执行业务逻辑 |
| `schemaVersion` | 是 | 清单协议版本，当前只能为数字 1；新增普通组件不需要提升 |
| `type` | 是 | 下表十类之一，决定安装适配器和宿主契约 |
| `name` | 是 | 业务配置引用的稳定注册名。字母开头，后续允许字母、数字、下划线、点、冒号、连字符，总长不超过 100；移动文件不要改 name |
| `label` | 是 | 非空显示名称，供支持元数据的设计器和扩展目录展示 |
| `description` | 否 | 面向使用者的用途说明；省略时按空说明处理，不替代组件逻辑 |
| `version` | 是 | 正整数实现版本，通常从 1 开始；与 schemaVersion、snapshotVersion 分开 |
| `enabled` | 否 | 省略表示启用；false 时不生成该项的静态导入、不安装。所选模块中的禁用清单仍检查格式和路径；未交付模块始终检查格式和引用约束，但不读取其组件源码 |
| `implementation` | 是 | 实现文件、导出名和加载形态，见下一节 |
| `metadata` | 否 | 参数定义、适用范围和能力描述，见第五节；省略相当于无额外元数据 |
| `targets` | 仅 LIST_ACTION 必填 | 非空数组，取 TOOLBAR、ROW，可同时填写；其他类型禁止填写 |
| `defaultConfig` | 否，仅 ACTION_CONDITION | 新建条件的默认参数对象，每次深复制；默认空对象；与 hooks.createDefault 互斥 |
| `aliases` | 否，仅平台 FIELD | 历史组件别名数组；按小写匹配，不能与其他活动字段名称/别名冲突 |
| `defaultForFieldTypes` | 否，仅平台 FIELD | 新增哪些实体字段类型时默认选本控件，例如 INTEGER、DECIMAL；同一类型只能有一个默认控件 |
| `hooks` | 否 | 可执行函数的源码引用；当前仅 createDefault，见第七节 |

### type 与加载形态

| type | implementation.kind | 用途、配置位置 |
| --- | --- | --- |
| FORM | COMPONENT | 实体整表单组件；普通页面 PAGE，关联内容另声明 RELATED_CONTENT |
| FIELD | COMPONENT | 统一表单组件；设计器保存 props.componentType，config 为实例参数，同时接收当前值 modelValue 和当前表单 formData |
| FIELD_EVENT_HANDLER | FUNCTION | 字段事件的前端处理函数；在字段事件配置中绑定注册名，由宿主传入值、表单上下文和回填能力 |
| LIST | COMPONENT | 整列表呈现；数据、分页和动作由列表宿主传入 |
| LIST_CELL | COMPONENT | 列 renderComponent；renderConfig 作为组件 config |
| LIST_BUTTON | COMPONENT | 在自定义/组件按钮的下拉列表中选择，customHandler 保存 name |
| LIST_ACTION | FUNCTION | 在自定义/函数按钮的下拉列表中选择，customHandler 保存 name。配置列表选择回调时，selectionHandler 填 name |
| VALIDATOR | OBJECT / CLASS / FACTORY | 字段数据校验中的自定义规则；必须绑定规则才执行 |
| ACTION_CONDITION | COMPONENT | 按钮操作条件参数编辑器，需后端支持相同条件 type |
| PERMISSION_PROVIDER | FUNCTION | 向权限编辑器提供候选项，实际授权仍在后端 |

## 四、implementation 的引用与加载形态

| 属性 | 必填 | 如何填写 |
| --- | --- | --- |
| `path` | 与 package 二选一 | 新扩展采用相对清单的 `./pc/`、`./mobile/` 或 `./shared/` 路径。支持 .vue/.js/.mjs，跨端目录使用 JavaScript。 |
| `package` | 与 path 二选一 | 兼容尚未迁移的业务包，使用同名 workspace 业务包的公开端入口。 |
| `export` | 是 | `default` 或 JS 具名导出标识符，例如 AmountValidator；不是函数调用表达式 |
| `kind` | 是 | 按下表选择，并与 type 匹配；不能把处理函数写成工厂 |

| kind | 模块应导出什么 | 注册阶段的行为 |
| --- | --- | --- |
| COMPONENT | Vue 组件对象或函数 | 安装组件引用 |
| FUNCTION | 动作、权限提供器或钩子函数 | 保存函数引用，注册时不执行；由对应宿主在需要时调用 |
| OBJECT | 有 validate 方法的对象 | 直接安装为校验器 |
| CLASS | 无参构造的校验器类 | 执行 new Implementation()，实例必须有 validate 方法 |
| FACTORY | 同步工厂函数 | 调用 factory({services})，返回有 validate 方法的对象；不能返回 Promise |

同目录实现由 Vite 按目标平台静态导入。业务日常新增扩展只需修改自身的扩展目录，无需为每个扩展填写包导出。旧布局的业务包仍可沿用原公开子入口。

工厂只组装实例，不请求业务接口或启动任务；每次字段参数由 validate 的 context.params 提供。需要异步校验时让 validate 返回 Promise，而不是让工厂异步。

## 五、metadata 配置项

| 属性 | 默认/限制 | 含义和使用方式 |
| --- | --- | --- |
| `snapshotVersion` | 正整数，默认 1 | 组件实例配置的结构版本；发布时检查配置结构与组件声明是否匹配，不是实现版本 |
| `supportedModes` | 数组，默认空 | create/edit/approve/view 中的支持模式声明；不会自动实现只读或权限控制 |
| `supportedEntityCodes` | 字符串数组，默认空 | 实体编码范围，空数组或 `["*"]` 表示不限；* 不能与其他值混用。供现有消费者筛选/校验，不是实体 ID 或授权结果 |
| `supportedFieldTypes` | 字符串数组，默认空 | 字段/校验器/单元格等消费者使用的兼容类型，例如 STRING、DECIMAL；请按实际实现填写，空范围的具体处理由宿主决定 |
| `nodeTypes` | 仅 FIELD | 可用节点类型，例如 `["FIELD"]` 或 `["SUB_FORM","REPEATER"]`；省略时默认 FIELD，空数组不限制此维度；运行解析时检查 |
| `supportedBindings` | 仅 FIELD | 可用绑定类型，例如 `["ENTITY_FIELD"]`；省略/空数组不限制此维度；运行解析时检查 |
| `usageContexts` | 仅 FORM/LIST，非空数组 | PAGE（默认）是普通页面；RELATED_CONTENT 是关联内容。候选、选版和运行装载使用相同过滤；两套契约不同 |
| `configSchema` | 参数定义数组，默认空 | 声明设计器可填写哪些参数，见下一节；不是当前实体的参数值 |
| `capabilities` | 对象，默认空 | 实现支持的能力描述，例如 supportedEvents、supportsReadonly；允许业务能力键，不会自动产生事件、校验方法或动作 |
| `permissions` | 不重复的非空字符串数组，默认空 | 权限能力说明；仅声明不会赋权，也不能代替宿主/后端检查 |
| `artifactDigest` | 仅 FORM/LIST，可选 | 64 位小写十六进制制品摘要；未写时沿用注册表的自动摘要算法。已发布摘要锁定仍按原规则校验 |

除 capabilities 这样的开放业务对象外，不要随意增加未定义属性。新增范围或能力描述也不会自动给一个新宿主实现消费逻辑。

### configSchema 与实例值的关系

| 扩展类型 | 实例实际读取位置 |
| --- | --- |
| FIELD | props.componentProps → config，同时提供 field.componentProps |
| PAGE FORM / LIST | viewConfig.customComponentProps → config |
| RELATED_CONTENT FORM / LIST | 关联配置 specialHandling.customComponent.props → config |
| LIST_CELL | renderConfig → config |
| VALIDATOR | 某字段 rules[].params → context.params |

LIST_BUTTON、LIST_ACTION、ACTION_CONDITION、PERMISSION_PROVIDER 按各自契约读取上下文或条件配置；为它们写 configSchema 不会自动增加一套参数编辑/注入机制。

## 六、configSchema 中每个参数怎么写

每个数组元素描述一个参数，key 必须唯一。

| 属性 | 必填/适用 | 含义 |
| --- | --- | --- |
| `key` | 必填，非空 | 实现读取的参数键，例如 passScore；建议使用简单 JS 标识符，校验器还会校验其命名格式 |
| `label` | 必填，非空 | 参数在编辑器中的名称 |
| `type` | 必填 | text / textarea / number / boolean / select / json |
| `defaultValue` | 可选 | 新配置补默认值时使用的值；类型应与参数一致；修改默认值不会重写已保存实例 |
| `description` | 可选 | 参数用途、单位、边界及影响范围；用于文档和支持说明显示的编辑器 |
| `required` | 可选 boolean | 编辑器中的必填声明；组件或校验器仍应检查实际值，不等于服务端业务必填 |
| `options` | select 使用 | `[{"label":"显示名","value":"实际值"}]`；每项 label/value 必填，仅允许这两个键 |
| `min` / `max` | number 使用 | 数字输入的上下界；不自动约束实体数据或后端接口 |
| `rows` | textarea / json 使用 | 编辑框行数，正整数；省略时由编辑器选择默认行数 |
| `jsonShape` | json 使用 | object 或 array，限定编辑内容的结构 |
| `example` | 可选 | 示例值或结构，帮助理解；不是隐式默认值 |
| `helpKey` | 可选，非空 | 已存在的帮助文档键，供编辑器查找说明；不会自动创建帮助文档 |

例如下面是参数定义片段：

```json
{
  "key": "passScore",
  "label": "通过分数",
  "type": "number",
  "min": 0,
  "max": 100,
  "defaultValue": 60,
  "description": "组件用当前评分与此阈值比较来显示等级；每个字段/列可独立设置。"
}
```

某个表单实际设置为 80 时，保存的是 `componentProps: {"passScore":80}`，而不是把整份参数定义复制进去。

## 七、类型专属项和函数钩子

### 动作 targets

LIST_ACTION 必须写 `"targets":["TOOLBAR"]`、`["ROW"]` 或两者。工具栏处理器不保证有 row，行处理器按当前记录执行；选择回调通过 rows/selectedRows 传入所选记录，参照 [list-action 契约](../../../../workflow-web/src/extensions/contracts/list-action.js)。

### 条件 defaultConfig / createDefault

简单条件写 defaultConfig，例如 `{"field":"status","operator":"EQ","value":"approved"}`，每次新建都深复制，宿主补 type。需要计算默认参数时，改用 hooks.createDefault 引用函数；二者不可同时填写。函数无参返回新的参数对象，实际条件判定需要对应后端实现。

### 表单组件数据协议

所有 FIELD 组件共用一次渲染。`modelValue` 是当前绑定字段值，`formData` 是当前表单或子表行；`config` 是组件参数，`node` 和 `field` 提供宿主元数据。读取其他字段使用 formData，更新当前字段发送 `update:modelValue` 与 `change`；更新多字段发送 `patch-form` 字段补丁，由宿主合并并执行联动、事件和校验。禁止直接修改传入对象。

子表的 formData 是当前行，不是根表。父表和根表从 context 的作用域信息访问。展示型组件不要求当前绑定值存在。组件仍需遵守 disabled/readonly。组件身份只保存 props.componentType，componentVersion/snapshotVersion 锁定自定义实现和配置版本；没有独立 NODE 注册或运行时旧配置升级钩子。

### 平台 FIELD 的 aliases / defaultForFieldTypes

aliases 描述同一实现的旧组件名；defaultForFieldTypes 描述新增实体字段时选哪个控件；supportedFieldTypes 描述兼容范围，三者不可混用。只有 platform 的 FIELD 可声明前两项，且不能冲突。变更后运行 extensions:generate 更新派生文件。

## 八、已有 JSON 怎么参考和使用

| 需求 | 直接参考的 JSON | 绑定或试用方式 |
| --- | --- | --- |
| 自定义字段及参数 | [项目评分字段](../../../../custom/biz-project/src/extensions/fields/project_acceptance_score/project_acceptance_score.v1.extension.json) | 数值字段选 project_acceptance_score，配置 passScore |
| 整表单 | [成员变更表单](../../../../custom/biz-project/src/extensions/forms/ProjectMemberChangeForm/ProjectMemberChangeForm.v1.extension.json) | 实体表单选择 ProjectMemberChangeForm，需要项目业务字段/接口 |
| 整列表 | [项目看板](../../../../custom/biz-project/src/extensions/lists/ProjectAcceptanceBoardList/ProjectAcceptanceBoardList.v1.extension.json) | 列表组件选择 ProjectAcceptanceBoardList，配置搜索提示等 |
| 单元格 | [风险进度 Demo](examples/demo/list-cells/DemoRiskProgressCell/DemoRiskProgressCell.v1.extension.json) | 启用 Demo 后在数值列选择 DemoRiskProgressCell |
| 按钮组件 | [验收按钮](../../../../custom/biz-project/src/extensions/list-buttons/ProjectAcceptanceInspectButton/ProjectAcceptanceInspectButton.v1.extension.json) | customMode=component，customHandler=ProjectAcceptanceInspectButton |
| 双位置函数动作 | [选择回调](../../../../custom/biz-project/src/extensions/list-actions/projectAcceptanceSelectionAction/projectAcceptanceSelectionAction.v1.extension.json) | 工具栏/行处理器或 selectionHandler 填该 name |
| 类校验器 | [amount](common/validators/amount/amount.v1.extension.json) | 字段绑定 amount@1，params.maxAmount 配当前额度 |
| 对象校验器 | [必填示例](examples/contracts/validators/contract_required/contract_required.v1.extension.json) | 启用此清单和 Demo，再绑定 contract_required@1 |
| 同步工厂 | [文本长度示例](examples/contracts/validators/contract_text_length/contract_text_length.v1.extension.json) | 启用后绑定规则，设置 maxLength |
| 条件编辑器 | [项目条件](../../../../custom/biz-project/src/extensions/action-conditions/PROJECT-CUSTOM_CONDITION/PROJECT-CUSTOM_CONDITION.v1.extension.json) | 操作条件选 PROJECT:CUSTOM_CONDITION，并保证后端支持 |
| 权限候选提供器 | [项目权限](../../../../custom/biz-project/src/extensions/permission-providers/projectPermissionOptions/projectPermissionOptions.v1.extension.json) | 权限编辑器按当前实体自动查询候选；不会授予权限 |
| 关联内容 | [关联表单模板](examples/contracts/forms/ContractExampleRelatedForm/ContractExampleRelatedForm.v1.extension.json) | 启用后在关联内容自定义呈现中选择 |
| 平台字段别名 | [number](platform/fields/number/number.v1.extension.json) | 平台维护者查看别名、兼容类型和默认映射 |

复制已有清单注册新扩展时，修改 name、label、implementation、范围与参数；不要留下原名，否则与现有启用项冲突。示例转正式业务时，把业务实现及清单一起放到 `custom/biz-<module>/src/extensions/<类型>/<注册名>/`，通用产品扩展放到 `common/`，在交付配置启用业务模块；设置 enabled=true 后不再依赖 Demo。

## 九、启用、版本和管理边界

- `config/frontend-modules.json` 的 `enabledModules` 数组选择交付业务，例如 `["biz-project"]`。`FLOW_FRONTEND_MODULES=none` 构建基础产品；`FLOW_FRONTEND_MODULES=biz-project,biz-purchase` 可覆盖本次构建选择。未知模块、重复模块和空环境变量均报错。
- 未选业务在生成静态 import 前移除，不进入 PC、Embed、移动端产物；新增业务不用改产品页面或注册代码。配置变动会刷新开发服务的注册状态。
- 所选模块及非业务清单：enabled 省略或为 true 即参与安装。
- examples 清单：还需要应用的 enableDemo=true。现有主应用和 Embed 在 `npm run dev` 时默认开启；生产演示构建使用 `VITE_ENABLE_DEMO_EXTENSIONS=true npm run build`。contracts 示例需另把对应清单 enabled 改为 true。
- enabled=false 影响构建安装；数据库目录启停、表单/列表发布和引用检查是另一条链路，JSON 不绕过它们。
- FORM/LIST/FIELD/VALIDATOR 支持同名不同版本并存；其他类型同名只允许一个活动版本。字段名按小写、条件名按大写判冲突，别名也检查冲突。
- 管理页可查看十类。服务端目前纳管 FORM/LIST/FIELD；平台必需字段和其他类型显示“仅构建注册”，没有凭空增加后端纳管接口。
- 删除或禁用仍被发布配置引用的实现会导致运行缺失。名称/版本不变也不代表自动制品摘要保持不变，摘要锁定按原有协议检查。

## 十、JSON 注释怎么写、报错怎么查

标准 JSON 不支持 // 或块注释。这里使用顶层 `$comment` 说明本文件，`description` 说明扩展用途，`metadata.configSchema[].description` 说明每个参数。不要增加 `_comment`，也不要在 implementation 或 metadata 中插入未被 Schema 接受的注释键。

当前文件已经补充这两类注释。复制时同步更新文字；不能写“支持只读”却不在实现中遵守 disabled/readonly。

| 报错/现象 | 检查位置 |
| --- | --- |
| 未知属性、类型不合法 | 对照本手册及 schemas/extension.schema.json，不要用字符串代替数字/布尔值 |
| 实现路径不存在 | 检查 path 是否从清单所在目录指向对应端的实现文件；旧 package 引用检查同名包的 exports |
| 模块没有导出 | export 是否与 default/具名导出一致；运行 build 验证 |
| 冲突 | 检查同 type/name/version、字段别名、默认字段映射；不要靠安装顺序覆盖 |
| 组件在设计器不可见 | 检查模块是否启用、enabled、Demo、实体/字段兼容范围、usageContexts 以及页面纳管要求 |
| 参数显示但不起作用 | 实现是否从正确位置读取；Schema 只定义编辑参数，不实现逻辑 |
| 字段策略过期 | 修改源 JSON 后运行 extensions:generate，再运行 extensions:check |

常规验证命令从 workflow-web 执行：`npm run extensions:check`、`npm run test:extensions`、`npm run build`；验收开发监听时使用 `npm run test:extensions:browser`。
