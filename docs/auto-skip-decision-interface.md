# 用户任务自动跳过接口

用户任务“高级 → 自动跳过 → 跳过方式”支持“由业务接口判断”。设计者选择已注册的
Java 判定接口并填写 JSON 对象参数后应用到画布、保存并发布。节点到达时由平台调用接口：
返回 `true` 表示跳过当前节点且不创建待办，返回 `false` 表示正常创建待办。接口异常会
阻止本次流转并回滚，不等同于 `false`。

## 注册与使用

业务模块实现 `AutoSkipDecisionProvider` 并注册为 Spring Bean。稳定编码 `getCode()`
用于流程绑定，`getDisplayName()` 用于下拉显示；编码不区分大小写且必须唯一。注册后
自动出现在扩展目录的 `AUTO_SKIP_DECISION` 能力和节点设计器的“判定接口”选择器中，
不需要新增数据库字段或目录数据。接口类须在应用组件扫描范围内，业务模块部署并重启
后端服务后，可按编码或名称搜索。“判定接口”和“接口参数”旁的问号分别提供接口实现与
参数说明。

```java
@Component
public class AttendanceOnDutySkip implements AutoSkipDecisionProvider {
    @Override public String getCode() { return "attendanceOnDuty"; }
    @Override public String getDisplayName() { return "在岗状态自动跳过"; }

    @Override
    public boolean shouldSkip(AutoSkipDecisionRequest request) {
        // 示例：按绑定实体查询业务数据；无实体时可根据 extraParams 判断。
        // variables 是节点到达时的变量快照，extraParams 是节点上配置的业务参数。
        return !onDuty(request.entityCode(), request.entityDataId());
    }
}
```

接口请求提供流程定义、实例、执行路径、节点 ID 与名称、实体编码和记录 ID，以及不可修改的
变量与参数快照。平台内部保留变量（`_wf*`、`_FLOWABLE_*`、`skipNodeEnabled` 等）不会传给
业务接口。参数合法性可在 `validate(extraParams)` 中校验，发布和实际调用都会检查。

实现只允许查询和判断，不应写业务数据、发送消息或推进流程；引擎重试时可能重复调用。
判断时尚未创建待办，因此没有当前任务或办理人上下文。接口异常由平台向上传播并回滚本次
流转；若业务希望“无法判断时保留待办”，应在实现内部捕获可预期异常并返回 `false`。

## 保存、发布和事务

配置保存在用户任务的 `autoSkipDecision` BPMN 扩展属性：

```json
{"providerCode":"attendanceOnDuty","extraParams":{"departmentCodes":["sales"]}}
```

发布时设计器同时写入受控跳过表达式
`${autoSkipDecisionEvaluator.evaluate(execution, '<节点ID>')}`，并清除条件组元数据。
发布器检查接口可用性、参数合法性、节点类型和节点 ID，再规范化该固定入口；拒绝接口配置
与“始终跳过”并存、配置重复以及会签/多实例用户任务使用接口判定。不支持在普通表达式中
任意调用 Java Bean 或方法；手写相同固定入口但节点没有接口配置时，发布校验与部署安全闸
都会拒绝。运行时始终读取已部署版本的节点配置，后续草稿修改不会影响运行中的实例。

界面的“接口参数”只填写参数对象本身，不需要再包一层 `extraParams`。没有额外参数时填写
`{}`。参数不执行 `${变量名}` 替换，动态变量由接口通过
`request.variables().get("变量名")` 读取。判断与流转处于同一事务：接口异常时本次办理
（含任务完成、变量写入和引擎推进）一起回滚。

## 验证

- 前端测试：`node --test src/shared/__tests__/node-auto-skip.spec.js`，覆盖四态回显、
  固定表达式、配置解析与模式切换清理。
- 后端真实引擎测试：`AutoSkipDecisionFlowableTest`，覆盖接口 true/false、原生跳过、
  上下文与内部变量过滤、异常回滚、接口缺失/重复、参数校验、多实例与非用户任务拒绝、
  无配置固定表达式拒绝。
- 发布安全测试：`BpmnExecutableContentValidatorTest` 验证部署安全闸仅在节点 ID 匹配且
  存在唯一接口配置时放行固定入口；`ExtensionCatalogServiceTest` 验证接口目录选项与重复编码拒绝。

本功能不涉及 SQL 或 Java 数据库迁移。
