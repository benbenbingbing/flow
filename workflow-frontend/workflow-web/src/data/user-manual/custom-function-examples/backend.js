import { getEventDefaultProcessing } from '../../../components/ui-config/uiEventDefaultProcessing.js'
import { formEventDetails } from './form-event-details.js'

const springRegistration = '把 Java 类放在业务 Spring 模块可扫描的包内，补上该业务包的 package 声明，重新构建并部署服务端。'

function javaExample(title, summary, file, code, steps, note, extraSnippets = []) {
  return {
    title,
    summary,
    snippets: [{ label: file, code }, ...extraSnippets],
    steps: [springRegistration, ...steps],
    note
  }
}

function jsonSnippet(label, configuration) {
  return { label, code: JSON.stringify(configuration, null, 2) }
}

// UI 接口共享 Spring SPI，但每种绑定场景要求的返回形状由示例分别展示。
function uiProvider({
  name, title, summary, context, usage, dataEffect = '只读查询（READ）',
  additionalSteps = [], body, imports = [], note, extraSnippets
}) {
  const code = `import com.workflow.contracts.entity.list.model.DataScopePlan;
import com.workflow.contracts.entity.ui.context.UiInvocationContext;
import com.workflow.contracts.entity.ui.spi.UiDataSourceProvider;
import org.springframework.stereotype.Component;

import java.util.Map;
${imports.map(item => `import ${item};\n`).join('')}
@Component
public class ${name} implements UiDataSourceProvider {
    private static final System.Logger LOG = System.getLogger(${name}.class.getName());

    @Override
    public String getCode() {
        return "${name}";
    }

    @Override
    public String getDisplayName() {
        return "${title}";
    }

    @Override
    public Object execute(UiInvocationContext context, DataScopePlan scope,
                          Map<String, Object> configuration, Map<String, Object> input) {
        LOG.log(System.Logger.Level.INFO, "usage={0}, entity={1}", context.usage(), context.entityCode());
${body}
    }
}`
  return javaExample(title, summary, `${name}.java`, code, [
    `在「定制开发 → 扩展管理 → 新增扩展接口」填写名称和唯一的接口编码，选择已注册 Provider ${name}，业务上下文选 ${context}，数据影响选${dataEffect}。`,
    `为 ${usage} 接入接口时，将对应的单个编码填入「实现入口」。设置作用范围及所需的输入、输出 Schema，保存为启用状态。`,
    ...additionalSteps
  ], note, extraSnippets)
}

const flowHandler = javaExample('流程动作处理器', '流程动作可实现 FlowActionProvider 或 TypedFlowActionProvider<T>。此示例实现 FlowActionProvider，从 Map 读取附加参数，并把执行结果写回动作上下文。', 'GuideFlowAction.java',
  `import com.workflow.contracts.process.action.context.FlowActionContext;
import com.workflow.contracts.process.action.spi.FlowActionProvider;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component("guideFlowAction")
public class GuideFlowAction implements FlowActionProvider {
    @Override
    public Map<String, Object> extraParamSchema() {
        return Map.of("type", "object",
                "properties", Map.of("marker", Map.of("type", "string", "title", "调试标记")));
    }

    @Override
    public void execute(FlowActionContext context) {
        Map<String, Object> params = context.getExtraParams() == null ? Map.of() : context.getExtraParams();
        String marker = String.valueOf(params.getOrDefault("marker", "默认"));
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "marker={0}, scope={1}, element={2}, timing={3}, instance={4}",
                marker, context.getScopeType(), context.getElementId(),
                context.getTriggerTiming(), context.getProcessInstanceId());
        context.setExecutionResult(Map.of("handled", true, "marker", marker));
    }
}`, [
  '在「扩展管理 → 流程动作」找到 guideFlowAction，点击「纳管」，配置可见范围并打开「允许配置」。',
  '在「处理器」中选择 guideFlowAction，在附加参数的「调试标记」填入「验收」，再选择执行时机及执行方式。'
], '发布流程后，可在动作执行记录查看结果，也可在日志中核对调试标记与运行时上下文。',
  [jsonSnippet('动作附加参数 · JSON', { marker: '验收' })])

const typedFlowHandler = javaExample('类型化流程动作处理器', 'TypedFlowActionProvider<T> 继承 FlowActionProvider，可在同一个「处理器」入口选择。平台按 getParamType() 将页面填写的附加参数转换成 Parameters，并传给 execute(context, params)。', 'GuideTypedFlowAction.java',
  `import com.workflow.contracts.process.action.context.FlowActionContext;
import com.workflow.contracts.process.action.spi.TypedFlowActionProvider;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component("guideTypedFlowAction")
public class GuideTypedFlowAction implements TypedFlowActionProvider<GuideTypedFlowAction.Parameters> {
    // JSON 键和 Java 字段同名，平台据此把附加参数转换成参数对象。
    public record Parameters(String marker, Boolean audit) {}

    @Override
    public Class<Parameters> getParamType() {
        return Parameters.class;
    }

    @Override
    public Map<String, Object> extraParamSchema() {
        return Map.of("type", "object", "properties", Map.of(
                "marker", Map.of("type", "string", "title", "调试标记"),
                "audit", Map.of("type", "boolean", "title", "标记需核对", "default", false)));
    }

    @Override
    public void execute(FlowActionContext context, Parameters params) {
        // 兼容未填写新增附加参数的动作配置。
        String marker = params != null && params.marker() != null ? params.marker() : "默认";
        boolean audit = params != null && Boolean.TRUE.equals(params.audit());
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "marker={0}, audit={1}, scope={2}, element={3}, timing={4}, instance={5}",
                marker, audit, context.getScopeType(), context.getElementId(),
                context.getTriggerTiming(), context.getProcessInstanceId());
        context.setExecutionResult(Map.of("handled", true, "marker", marker, "audit", audit));
    }
}`, [
  '在「扩展管理 → 流程动作」找到 guideTypedFlowAction，点击「纳管」，配置可见范围并打开「允许配置」。',
  '在「处理器」选择 guideTypedFlowAction，在附加参数填写「调试标记」为「验收」，并勾选「标记需核对」。再选择执行时机及执行方式。'
], '发布并触发动作后，可在日志和动作执行记录中核对 marker 与 audit。',
  [jsonSnippet('动作附加参数 · JSON', { marker: '验收', audit: true })])

const personResolver = javaExample('流程人员接口', '实现 PersonResolverProvider 可提供运行时人员解析，按需增加发布配置校验。此示例通过描述声明适用的人员用途，并返回流程发起人。', 'GuidePersonResolver.java',
  `import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveResult;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.contracts.process.assignment.model.PersonResolverDescriptor;
import com.workflow.contracts.process.assignment.spi.PersonResolverProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GuidePersonResolver implements PersonResolverProvider {
    @Override
    public PersonResolverDescriptor descriptor() {
        return new PersonResolverDescriptor(
                "guidePersonResolver", "示例人员解析器", "返回流程发起人",
                1, 1, Set.of(PersonResolveUsage.ASSIGNEE, PersonResolveUsage.CANDIDATE,
                        PersonResolveUsage.MULTI_INSTANCE, PersonResolveUsage.CC), Map.of("type", "object",
                        "properties", Map.of("fallbackToInitiator", Map.of(
                                "type", "boolean", "title", "返回流程发起人", "default", true))), false);
    }

    @Override
    public PersonResolveResult resolve(PersonResolveRequest request) {
        boolean fallback = Boolean.TRUE.equals(request.extraParams().getOrDefault("fallbackToInitiator", true));
        String initiator = request.initiatorId();
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "usage={0}, node={1}, fallbackToInitiator={2}", request.usage(), request.nodeId(), fallback);
        return PersonResolveResult.users(!fallback || initiator == null || initiator.isBlank()
                ? List.of() : List.of(initiator));
    }
}`, ['在扩展管理定位 guidePersonResolver，纳管并启用后，在人员接口下拉框选择这个解析器，并开启「返回流程发起人」。'],
  '业务实现按需读取可信流程上下文或已校验的附加参数，返回用户 ID 或用户名。',
  [jsonSnippet('人员接口附加参数 · JSON', { fallbackToInitiator: true })])

function slaActionExample(typed) {
  const name = typed ? 'GuideTypedSlaAction' : 'GuideSlaAction'
  const bean = typed ? 'guideTypedSlaAction' : 'guideSlaAction'
  const provider = typed ? 'TypedFlowActionProvider' : 'FlowActionProvider'
  const contract = typed ? `${provider}<${name}.Parameters>` : provider
  const paramsType = typed ? `
    public record Parameters(String targetStatus) {}

    @Override
    public Class<Parameters> getParamType() {
        return Parameters.class;
    }
` : ''
  return javaExample('SLA 自定义动作', '复用流程动作处理器并声明 TASK_SLA。示例读取页面配置的目标状态，然后打印当前待办、节点和 SLA 计时信息。', `${name}.java`,
    `import com.workflow.contracts.process.action.context.FlowActionContext;
import com.workflow.contracts.process.action.spi.${provider};
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component("${bean}")
public class ${name} implements ${contract} {
${paramsType}
    @Override
    public Set<String> supportedTriggerTimings() {
        return Set.of(TASK_SLA_TIMING);
    }

    @Override
    public Map<String, Object> extraParamSchema() {
        return Map.of("type", "object",
                "required", List.of("targetStatus"),
                "properties", Map.of("targetStatus", Map.of(
                        "type", "string", "title", "目标状态")));
    }

    @Override
    public void execute(FlowActionContext context${typed ? ', Parameters params' : ''}) {
        var sla = context.getTaskSla();
        var targetStatus = ${typed ? 'params.targetStatus()' : 'context.getExtraParams().get("targetStatus")'};
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "task={0}, node={1}, instance={2}, entity={3}, record={4}, status={5}",
                context.getTaskId(), context.getElementId(), context.getProcessInstanceId(),
                context.getEntityCode(), context.getEntityDataId(), targetStatus);
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "metric={0}, timing={1}, due={2}, triggerAt={3}, execution={4}/{5}, key={6}",
                sla.metricType(), sla.triggerType(), sla.dueAt(), sla.triggerAt(),
                sla.executionNo(), sla.maxExecutions(), context.getIdempotencyKey());
    }
}`, [
    `在「定制开发 → 扩展管理 → 流程动作」纳管 ${bean}，启用并配置当前流程所用实体的可见范围。`,
    '打开用户任务的「高级 → 任务 SLA → 提醒与升级」，添加规则，选择「办结」「超时后」并填写 30 分钟。',
    `执行动作选「自定义动作」，处理器选 ${bean}，在「目标状态」填写 ESCALATED。应用节点配置后发布流程，等待对应规则运行并检查服务端日志。`
  ], '示例只打印参数。实际业务动作在 execute 中执行。需要自动重试时实现 retryable() 并返回 true，业务端要按 context.getIdempotencyKey() 去重。',
  [jsonSnippet('动作参数 · JSON', { targetStatus: 'ESCALATED' })])
}

const slaRecipient = javaExample('SLA 接收人接口', '实现 PersonResolverProvider，在描述中声明 SLA_RECIPIENT。示例根据页面参数决定是否把流程发起人加入接收人。', 'GuideSlaRecipient.java',
  `import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveResult;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.contracts.process.assignment.model.PersonResolverDescriptor;
import com.workflow.contracts.process.assignment.spi.PersonResolverProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GuideSlaRecipient implements PersonResolverProvider {
    @Override
    public PersonResolverDescriptor descriptor() {
        return new PersonResolverDescriptor(
                "guideSlaRecipient", "提醒流程发起人", "按参数加入发起人",
                1, 1, Set.of(PersonResolveUsage.SLA_RECIPIENT), Map.of("type", "object",
                        "properties", Map.of("includeInitiator", Map.of(
                                "type", "boolean", "title", "提醒流程发起人", "default", true))), false);
    }

    @Override
    public PersonResolveResult resolve(PersonResolveRequest request) {
        boolean include = Boolean.TRUE.equals(request.extraParams().getOrDefault("includeInitiator", true));
        String initiator = request.initiatorId();
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "task={0}, node={1}, assignee={2}, initiator={3}, includeInitiator={4}",
                request.taskId(), request.nodeId(), request.operatorId(), initiator, include);
        return PersonResolveResult.users(include && initiator != null && !initiator.isBlank()
                ? List.of(initiator) : List.of());
    }
}`, [
  '在「定制开发 → 扩展管理 → 人员接口」纳管并启用 guideSlaRecipient。',
  '打开用户任务的「高级 → 任务 SLA」，选择计时策略，在「提醒与升级」添加「发送提醒」或「增加知会」。',
  '点击「自定义人员接口」，在弹窗选择「提醒流程发起人」，开启同名参数。可同时勾选当前办理人。应用到画布并发布，等待规则触发后核对通知。'
], 'SLA 接收人接口计算人员名单，平台负责发送通知。若需发布时检查参数，可以同时实现 PersonResolverConfigurationValidationProvider。',
  [jsonSnippet('SLA 接收人接口参数 · JSON', { includeInitiator: true })])

function slaTargetExample(transfer) {
  const name = transfer ? 'GuideSlaTransfer' : 'GuideSlaAddSign'
  const code = transfer ? 'guideSlaTransfer' : 'guideSlaAddSign'
  const usage = transfer ? 'SLA_TRANSFER' : 'SLA_ADD_SIGN'
  const action = transfer ? '自动转办' : '自动加签'
  const schema = transfer
    ? 'Map.of("type", "string", "title", "转办用户名")'
    : 'Map.of("type", "array", "title", "加签用户名列表", "items", Map.of("type", "string"))'
  const key = transfer ? 'username' : 'usernames'
  const selection = transfer
    ? 'String username = (String) request.extraParams().get("username");\n        List<String> users = username == null || username.isBlank() ? List.of() : List.of(username);'
    : 'Object input = request.extraParams().get("usernames");\n        List<String> users = input instanceof List<?> values\n                ? values.stream().filter(String.class::isInstance).map(String.class::cast)\n                        .filter(name -> !name.isBlank()).distinct().toList()\n                : List.of();'
  return javaExample(`SLA ${action}人员接口`, `使用 PersonResolverProvider 声明 ${usage}。示例从页面读取参数、打印任务上下文，再返回目标用户。`, `${name}.java`,
    `import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveResult;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.contracts.process.assignment.model.PersonResolverDescriptor;
import com.workflow.contracts.process.assignment.spi.PersonResolverProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class ${name} implements PersonResolverProvider {
    @Override
    public PersonResolverDescriptor descriptor() {
        return new PersonResolverDescriptor("${code}", "SLA ${action}人员", "根据规则参数返回人员",
                1, 1, Set.of(PersonResolveUsage.${usage}), Map.of("type", "object",
                        "required", List.of("${key}"),
                        "properties", Map.of("${key}", ${schema})), false);
    }

    @Override
    public PersonResolveResult resolve(PersonResolveRequest request) {
        ${selection}
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "usage={0}, task={1}, node={2}, record={3}, targets={4}, key={5}",
                request.usage(), request.taskId(), request.nodeId(), request.entityDataId(),
                users, request.idempotencyKey());
        return PersonResolveResult.users(users);
    }
}`, [
    `在「定制开发 → 扩展管理 → 人员接口」纳管并启用 ${code}。`,
    `在节点的「任务 SLA → 提醒与升级」添加 ${action} 规则，人员来源选择「自定义人员接口」，在弹窗搜索并选择 ${code}。`,
    `填写示例参数，换成本环境有效的用户名${transfer ? '' : '，并选择加签方式'}。应用到画布并发布。`
  ], transfer ? '平台须解析出唯一可用用户，再执行转办。' : '平台展开并去重后使用全部可用用户执行加签。',
  [jsonSnippet('接口参数 · JSON', transfer ? { username: 'alice' } : { usernames: ['alice', 'bob'] })])
}

const personResolverValidation = javaExample('人员接口发布配置校验', '需要在发布时校验人员接口参数，可在实现 PersonResolverProvider 的类上同时实现 PersonResolverConfigurationValidationProvider。用同一个编码关联 descriptor() 与 resolverCode()。', 'GuideValidatedPersonResolver.java',
  `import com.workflow.contracts.process.assignment.model.PersonResolveRequest;
import com.workflow.contracts.process.assignment.model.PersonResolveResult;
import com.workflow.contracts.process.assignment.model.PersonResolveUsage;
import com.workflow.contracts.process.assignment.model.PersonResolverConfigurationValidationRequest;
import com.workflow.contracts.process.assignment.model.PersonResolverDescriptor;
import com.workflow.contracts.process.assignment.spi.PersonResolverConfigurationValidationProvider;
import com.workflow.contracts.process.assignment.spi.PersonResolverProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GuideValidatedPersonResolver
        implements PersonResolverProvider, PersonResolverConfigurationValidationProvider {
    private static final String CODE = "guideValidatedPersonResolver";
    private static final System.Logger LOG = System.getLogger(GuideValidatedPersonResolver.class.getName());

    @Override
    public PersonResolverDescriptor descriptor() {
        return new PersonResolverDescriptor(CODE, "带发布校验的人员接口", "返回流程发起人并校验规则编码",
                1, 1, Set.of(PersonResolveUsage.ASSIGNEE, PersonResolveUsage.CANDIDATE,
                        PersonResolveUsage.MULTI_INSTANCE, PersonResolveUsage.CC), Map.of("type", "object",
                        "properties", Map.of("ruleCode", Map.of("type", "string", "title", "规则编码")),
                        "required", List.of("ruleCode")), false);
    }

    @Override
    public String resolverCode() {
        return CODE;
    }

    /** 参数必须能匹配业务规则编码，否则阻止流程发布并提示设计者。 */
    @Override
    public void validate(PersonResolverConfigurationValidationRequest request) {
        Object value = request.extraParams().get("ruleCode");
        LOG.log(System.Logger.Level.INFO, "usage={0}, mode={1}, multiInstance={2}, processConfigId={3}, ruleCode={4}",
                request.usage(), request.assignmentMode(), request.multiInstance(), request.processConfigId(), value);
        if (!(value instanceof String ruleCode) || !ruleCode.matches("[A-Z][A-Z0-9_]{1,19}")) {
            throw new IllegalArgumentException("规则编码需以大写字母开头，共 2 至 20 位，允许大写字母、数字和下划线");
        }
    }

    @Override
    public PersonResolveResult resolve(PersonResolveRequest request) {
        LOG.log(System.Logger.Level.INFO, "node={0}, usage={1}, ruleCode={2}",
                request.nodeId(), request.usage(), request.extraParams().get("ruleCode"));
        String initiator = request.initiatorId();
        return PersonResolveResult.users(initiator == null || initiator.isBlank()
                ? List.of() : List.of(initiator));
    }
}`, [
  '在扩展管理纳管并启用 guideValidatedPersonResolver，在人员接口下拉框选择它并填写「规则编码」。',
  '在办理人配置中填写 REVIEW_01 并发布流程。可改成 review-01 验证发布时的校验错误。运行流程时验证解析结果和日志。'
], '发布校验接入办理人、多实例和改选候选人的发布链路。知会解析调用 resolve，可在该方法中处理知会场景所需的参数规则。',
  [jsonSnippet('人员接口附加参数 · JSON', { ruleCode: 'REVIEW_01' })])

const listSchemaProvider = javaExample('自定义列表结构增强', '实现 EntityListSchemaProvider，在运行时给列表结构补充字段。getCode() 与前端列表组件清单的 name 使用同一个值，示例都用 GuideList。', 'GuideListSchemaProvider.java',
  `import com.workflow.contracts.entity.list.model.EntityListRuntimeContext;
import com.workflow.contracts.entity.list.spi.EntityListSchemaProvider;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class GuideListSchemaProvider implements EntityListSchemaProvider {
    @Override
    public String getCode() {
        return "GuideList";
    }

    @Override
    public String getDisplayName() {
        return "示例列表结构增强";
    }

    /** 复制平台生成的结构，并把提示写入前端可读取的 viewConfig。 */
    @Override
    public Map<String, Object> enhance(EntityListRuntimeContext context, Map<String, Object> schema) {
        Map<String, Object> result = new LinkedHashMap<>(schema);
        Map<String, Object> viewConfig = new LinkedHashMap<>();
        if (result.get("viewConfig") instanceof Map<?, ?> existing) {
            existing.forEach((key, value) -> viewConfig.put(String.valueOf(key), value));
        }
        String hint = "列表结构已增强";
        viewConfig.put("guideHint", hint);
        result.put("viewConfig", viewConfig);
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "entityCode={0}, listKey={1}, scene={2}, guideHint={3}",
                context.entityCode(), context.listKey(), context.scene(), hint);
        return result;
    }
}`, [
  '按照「前端列表组件」示例注册并部署 GuideList，保持清单的 name 和后端 getCode() 一致。',
  '在列表的「扩展渲染」选择 GuideList。打开已发布的列表，组件通过 runtime.viewConfig.guideHint 展示后端生成的提示。'
], '同一次列表配置会调用同名的结构增强 Provider。该入口选择的是前端组件，后端按所选组件编码匹配。')

// 输入映射按目标键保存。参数表和代码使用相同的来源路径，便于在编辑器中填写和核对。
function formEventExample(code, details) {
  const { name, description, note } = getEventDefaultProcessing(code)
  const { inputs = [], effect, alternative, setting, step, keepDefault } = details
  const className = 'Guide' + code.toLowerCase().split('_')
    .map(word => word[0].toUpperCase() + word.slice(1)).join('') + 'Provider'
  const fields = inputs.map(([, key], index) => `, ${key}={${index + 1}}`).join('')
  const argumentsToLog = ['context.configId()', ...inputs.map(([, key]) => `input.get("${key}")`)]
  const mapping = Object.fromEntries(inputs.map(([source, key]) => [key, source]))
  return uiProvider({
    name: className,
    title: `${name} (${code})`,
    summary: alternative
      ? '此事件目前提供绑定配置。参数会在实际触发时由调用方提供。'
      : `${description} 示例读取映射后的参数并打印日志。`,
    context: 'FORM',
    usage: code,
    dataEffect: effect === 'WRITE' ? '修改数据（WRITE）' : '只读查询（READ）',
    additionalSteps: [
      `在「设计 → 设置 → 表单事件 → 新增绑定」选择「${name} (${code})」，点击「增加步骤」并选择刚创建的扩展接口。`,
      ...(inputs.length ? ['在「输入参数映射」填写示例中的来源路径与目标路径。'] : []),
      ...(keepDefault ? ['在执行步骤中选择「后置」。'] : []),
      ...(setting ? [setting] : []),
      '保存绑定并发布表单。',
      ...(step ? [step] : [])
    ],
    body: `        LOG.log(System.Logger.Level.INFO, "formId={0}${fields}",
                ${argumentsToLog.join(',\n                ')});
        return Map.of();`,
    extraSnippets: inputs.length ? [jsonSnippet('输入参数映射 · JSON', mapping)] : [],
    note: alternative ? `${note} ${alternative}`
      : keepDefault ? '后置步骤只记录参数，业务结果仍由平台返回。'
        : note
  })
}

const formEventExamples = Object.fromEntries(Object.entries(formEventDetails)
  .filter(([, details]) => !details.example)
  .map(([code, details]) => [code, formEventExample(code, details)]))

function buttonEvent(name, title, context, usage, readInput, imports) {
  return uiProvider({
    name,
    title,
    summary: '使用只读接口处理按钮事件，并通过 message 返回提示。可信当前用户来自 context。',
    context,
    usage,
    imports,
    body: `${readInput}
        return Map.of("message", "按钮已执行",
                "data", Map.of("event", context.usage()));`,
    note: '这段示例只返回 UI 反馈。表单按钮的业务写入通过平台支持的实体写入入口或受控命令处理。'
  })
}

const listColumn = uiProvider({
  name: 'GuideColumnProvider',
  title: '列表列取值接口',
  summary: '平台把当前页记录批量传入 records。Provider 返回记录 ID 到列值的映射。',
  context: 'LIST',
  usage: 'LIST_COLUMN',
  imports: ['com.workflow.entity.data.api.response.EntityDataDTO', 'java.util.LinkedHashMap', 'java.util.List'],
  additionalSteps: ['在「实现配置」填写 {"prefix":"编号 "}。'],
  body: `        String prefix = String.valueOf(configuration.getOrDefault("prefix", "编号 "));
        Map<String, Object> values = new LinkedHashMap<>();
        if (input.get("records") instanceof List<?> records) {
            for (Object item : records) {
                Object id = item instanceof EntityDataDTO dto ? dto.getId()
                        : item instanceof Map<?, ?> row ? row.get("id") : null;
                if (id != null) {
                    values.put(id.toString(), prefix + id);
                }
            }
        }
        LOG.log(System.Logger.Level.INFO, "list={0}, column={1}, prefix={2}, rowCount={3}",
                context.listKey(), context.common().targetKey(), prefix, values.size());
        return values;`,
  extraSnippets: [jsonSnippet('实现配置 · JSON', { prefix: '编号 ' })]
})

const pickerSchemas = [
  ['分页查询 · 输出 Schema', { type: 'object', properties: { records: { type: 'array' }, total: { type: 'integer' } } }],
  ['按标识查询 · 输出 Schema', { type: 'array' }],
  ['字段描述 · 输出 Schema', { type: 'object', properties: {
    schemaVersion: { type: 'string' },
    valueField: { type: 'string' },
    labelField: { type: 'string' },
    fields: { type: 'array' },
    columns: { type: 'array' }
  } }]
].map(([label, schema]) => jsonSnippet(label, schema))

export default {
  flowHandler,
  typedFlowHandler,
  listSchemaProvider,
  flowTiming: javaExample('自定义流程动作时机', '一个 Spring Provider 声明时机，业务事件发生时由注入的 FlowActionDispatcher 分发。以下示例注册流程级时机。', 'GuideFlowTiming.java',
    `import com.workflow.contracts.process.action.model.FlowActionTimingOption;
import com.workflow.contracts.process.action.spi.FlowActionTriggerProvider;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.List;

@Component
public class GuideFlowTiming implements FlowActionTriggerProvider {
    public static final String CODE = "GUIDE_BUSINESS_EVENT";

    @Override
    public Collection<FlowActionTimingOption> getTriggerOptions() {
        return List.of(new FlowActionTimingOption(CODE, "业务事件", "由业务服务显式触发",
                "PROCESS", false, "AFTER_COMMIT", "IGNORE", "本次流程变量", true));
    }
}`, ['在流程全局动作的执行时机选择「业务事件」，选择处理器并发布流程。', '在业务服务注入 FlowActionDispatcher，在目标业务事件发生时分发当前流程实例。'],
    '节点或连线时机要用对应的 NODE 或 SEQUENCE_FLOW 范围，并在分发时传入实际 BPMN 元素 ID。',
    [{ label: '业务服务中的分发调用', code: `// 三个 ID 取自当前 Flowable 执行。这里显式传入这次事件的业务变量。
Map<String, Object> variables = Map.of("businessApproved", true);
dispatcher.dispatchCustom(GuideFlowTiming.CODE, "PROCESS", null,
        processDefinitionId, processInstanceId, executionId, variables);` }]),
  flowFailure: javaExample('流程动作失败策略', '使用稳定的编码和版本声明可用模式、决定类型。失败时由平台执行策略返回的决定。', 'GuideFailureStrategy.java',
    `import com.workflow.contracts.process.action.context.FlowActionFailureContext;
import com.workflow.contracts.process.action.model.FailureDecision;
import com.workflow.contracts.process.action.model.FailureDisposition;
import com.workflow.contracts.process.action.model.FailureStrategyDescriptor;
import com.workflow.contracts.process.action.model.FlowActionExecutionMode;
import com.workflow.contracts.process.action.spi.FlowActionFailureStrategyProvider;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
public class GuideFailureStrategy implements FlowActionFailureStrategyProvider {
    @Override
    public FailureStrategyDescriptor descriptor() {
        return new FailureStrategyDescriptor("GUIDE_MANUAL", "1", "转人工处理", "失败后转人工",
                Set.of(FlowActionExecutionMode.AFTER_COMMIT), Set.of(FailureDisposition.MANUAL),
                Set.of(), List.of());
    }

    @Override
    public FailureDecision decide(FlowActionFailureContext context, Map<String, Object> configuration) {
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "timing={0}, attempt={1}, maxRetries={2}, retryable={3}",
                context.triggerTiming(), context.attemptNo(), context.maxRetries(), context.retryable());
        return FailureDecision.of(FailureDisposition.MANUAL, "BUSINESS_CHECK", "请核对业务状态");
    }
}`, ['动作执行方式选「事务提交后」，在失败策略选择「自定义策略」，绑定 GUIDE_MANUAL 并发布。'],
    '策略只做快速判断。保持同一编码与版本的行为一致。'),
  personResolver,
  slaAction: slaActionExample(false),
  typedSlaAction: slaActionExample(true),
  slaRecipient,
  slaTransfer: slaTargetExample(true),
  slaAddSign: slaTargetExample(false),
  personResolverValidation,
  flowCondition: javaExample('连线业务条件接口', '接口从连线配置读取变量名，再按同名流程变量的布尔值判断是否通过。', 'GuideSequenceCondition.java',
    `import com.workflow.contracts.process.condition.model.SequenceFlowConditionRequest;
import com.workflow.contracts.process.condition.spi.SequenceFlowConditionProvider;
import org.springframework.stereotype.Component;

@Component
public class GuideSequenceCondition implements SequenceFlowConditionProvider {
    @Override
    public String getCode() {
        return "guideSequenceCondition";
    }

    @Override
    public String getDisplayName() {
        return "业务审核通过";
    }

    @Override
    public boolean evaluate(SequenceFlowConditionRequest request) {
        String variable = String.valueOf(request.extraParams().getOrDefault("variableName", "businessApproved"));
        boolean passed = Boolean.TRUE.equals(request.variables().get(variable));
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "flow={0}, variable={1}, passed={2}", request.sequenceFlowId(), variable, passed);
        return passed;
    }
}`, ['在连线条件选择「业务接口」，绑定 guideSequenceCondition。附加参数填 {"variableName":"businessApproved"}，触发流转前由业务提交同名布尔流程变量。'],
    '条件只做查询和判断。实际查询出错时应抛异常，让本次办理按流程规则回滚。',
    [
      jsonSnippet('连线附加参数 · JSON', { variableName: 'businessApproved' }),
      jsonSnippet('业务传入的流程变量 · JSON', { businessApproved: true })
    ]),
  autoSkipDecision: javaExample('自动跳过判定接口', '实现 AutoSkipDecisionProvider 可按流程变量、绑定实体或节点参数判断是否跳过当前用户任务。返回 true 时不创建待办并直接继续流转；返回 false 时正常创建待办等待办理。', 'GuideAutoSkipDecision.java',
    `import com.workflow.contracts.process.skip.model.AutoSkipDecisionRequest;
import com.workflow.contracts.process.skip.spi.AutoSkipDecisionProvider;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class GuideAutoSkipDecision implements AutoSkipDecisionProvider {
    @Override
    public String getCode() {
        return "guideAutoSkipDecision";
    }

    @Override
    public String getDisplayName() {
        return "在岗状态自动跳过";
    }

    @Override
    public void validate(Map<String, Object> extraParams) {
        Object field = extraParams.get("statusVariable");
        if (field != null && !(field instanceof String)) {
            throw new IllegalArgumentException("statusVariable 必须是字符串");
        }
    }

    @Override
    public boolean shouldSkip(AutoSkipDecisionRequest request) {
        String variable = String.valueOf(request.extraParams().getOrDefault("statusVariable", "onDuty"));
        boolean onDuty = Boolean.TRUE.equals(request.variables().get(variable));
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "node={0}, entity={1}, record={2}, onDuty={3}",
                request.nodeId(), request.entityCode(), request.entityDataId(), onDuty);
        return !onDuty;
    }
}`, ['在用户任务点击「高级 → 自动跳过」，跳过方式选择「由业务接口判断」，判定接口绑定 guideAutoSkipDecision，接口参数填 {"statusVariable":"onDuty"}，保存并发布流程。'],
    '接口只做查询和判断，不写业务数据、不推进流程；判断时尚未创建待办，没有当前任务或办理人上下文。接口异常会阻止本次流转并回滚，若无法判断时应保留待办，请在实现内捕获可预期异常并返回 false。',
    [
      jsonSnippet('接口参数 · JSON', { statusVariable: 'onDuty' }),
      jsonSnippet('流程变量示例 · JSON', { onDuty: false })
    ]),
  listContext: javaExample('打开列表的上下文关系', 'Provider 把来源记录转换成目标列表的过滤条件。示例适用于项目打开项目明细，过滤字段 parentId 需与目标实体一致。', 'GuideListRelation.java',
    `import com.workflow.contracts.entity.list.model.EntityListRuntimeContext;
import com.workflow.contracts.entity.list.spi.EntityListContextResolverProvider;
import org.springframework.stereotype.Component;

import java.util.Map;

@Component
public class GuideListRelation implements EntityListContextResolverProvider {
    @Override
    public String getRelationKey() {
        return "guideProjectDetails";
    }

    @Override
    public String getDisplayName() {
        return "项目明细";
    }

    @Override
    public Map<String, Object> resolve(EntityListRuntimeContext context) {
        if (!"project".equals(context.sourceEntityCode())
                || !"project_detail".equals(context.entityCode())
                || context.sourceRecordId() == null || context.sourceRecordId().isBlank()) {
            throw new IllegalArgumentException("缺少有效的项目来源");
        }
        // 此关系直接用来源 ID 匹配子记录，无需从客户端参数提取过滤值。
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "relation={0}, sourceId={1}, targetList={2}",
                context.relationKey(), context.sourceRecordId(), context.listKey());
        return Map.of("parentId", context.sourceRecordId());
    }
}`, ['打开列表的目标选择项目明细列表，在「上下文关系」输入 guideProjectDetails。切换两条来源记录验证筛选结果。'],
    '需要读取来源业务字段时，通过服务端有权限校验的查询加载来源记录后再生成过滤条件。'),
  rowEvent: buttonEvent('GuideRowEventProvider', '操作列按钮业务接口', 'LIST', 'ROW_BUTTON_CLICK',
    `        LOG.log(System.Logger.Level.INFO, "button={0}, recordId={1}",
                input.get("targetKey"), input.get("recordId"));`),
  toolbarEvent: buttonEvent('GuideToolbarEventProvider', '工具栏按钮业务接口', 'LIST', 'TOOLBAR_BUTTON_CLICK',
    `        int count = input.get("selectedIds") instanceof java.util.List<?> ids ? ids.size() : 0;
        LOG.log(System.Logger.Level.INFO, "button={0}, selectedCount={1}", input.get("targetKey"), count);`),
  formButtonEvent: buttonEvent('GuideFormButtonProvider', '表单按钮业务接口', 'FORM', 'FORM_BUTTON_CLICK',
    `        FormInvocationContext form = (FormInvocationContext) context;
        Map<?, ?> draft = input.get("form") instanceof Map<?, ?> fields ? fields : Map.of();
        LOG.log(System.Logger.Level.INFO, "mode={0}, recordId={1}, fields={2}",
                form.mode(), form.recordId(), draft.keySet());`,
    ['com.workflow.contracts.entity.ui.context.FormInvocationContext']),
  listColumn,
  listLoad: uiProvider({
    name: 'GuideListLoadProvider',
    title: '替换列表默认查询',
    summary: 'LIST_LOAD 的替代步骤返回分页结果。示例使用空页演示契约，接入真实业务后让查询按可信数据范围返回候选记录。',
    context: 'LIST',
    usage: 'LIST_LOAD',
    imports: ['com.workflow.core.result.PageResult', 'java.util.List'],
    body: `        int pageNum = ((Number) input.getOrDefault("pageNum", 1)).intValue();
        int pageSize = ((Number) input.getOrDefault("pageSize", 20)).intValue();
        LOG.log(System.Logger.Level.INFO, "pageNum={0}, pageSize={1}, sortField={2}",
                pageNum, pageSize, input.get("sortField"));
        // 业务查询按 scope 和 filters 计算本页，记录必须包含实际实体 ID。
        return new PageResult<>(List.of(), 0, pageNum, pageSize);`,
    note: '替代结果中的记录 ID 会由平台重新检查可访问性。普通查询辅助处理应放在默认处理前后。'
  }),
  listDataEvents: uiProvider({
    name: 'GuideListDataEventProvider',
    title: '列表标准数据事件',
    summary: '在加载详情或数据操作完成后追加一个步骤。示例报告实际执行的事件名称，平台默认操作继续负责数据读写。',
    context: 'LIST',
    usage: 'DETAIL_LOAD',
    additionalSteps: ['用于新增、修改、删除时，用同一 Provider 另建修改数据（WRITE）接口，实现入口按实际事件填 DATA_CREATE、DATA_UPDATE、DATA_DELETE 或 DATA_BATCH_DELETE。'],
    body: `        return Map.of("message", "数据操作已完成",
                "data", Map.of("event", context.usage(),
                        "recordId", String.valueOf(input.getOrDefault("recordId", ""))));`,
    note: '按事件分别配置步骤。示例适用于默认处理后的附加操作，替代新增、修改或删除涉及不同的写入契约。'
  }),
  listExport: uiProvider({
    name: 'GuideExportEventProvider',
    title: '导出列表事件配置',
    summary: '示例展示 LIST_EXPORT 接口的写法和配置方式。当前内置导出使用标准导出接口，没有接入这条事件链。',
    context: 'LIST',
    usage: 'LIST_EXPORT',
    body: `        return Map.of("message", "导出事件步骤", "data", Map.of());`,
    note: '点击内置导出时不会调用此 Provider。'
  }),
  formPrecheck: javaExample('字段远程预检接口', '实现只读预检 SPI。input.value 是当前输入，input.formData 含已配置关联字段的未保存值。', 'GuideNamePrecheck.java',
    `import com.workflow.contracts.entity.form.spi.FormFieldPrecheckProvider;
import org.springframework.stereotype.Component;

@Component
public class GuideNamePrecheck implements FormFieldPrecheckProvider {
    @Override
    public String getCode() {
        return "guideNamePrecheck";
    }

    @Override
    public String getDisplayName() {
        return "数据名称预检";
    }

    @Override
    public Result validate(Input input) {
        boolean valid = input.value() instanceof String text && text.trim().length() >= 3;
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "field={0}, record={1}, relatedFields={2}, valid={3}",
                input.fieldCode(), input.recordId(), input.formData().keySet(), valid);
        return new Result(valid, valid ? "" : "数据名称至少输入三个字符");
    }
}`, ['在字段的自定义校验中选择「字段远程预检」，预检接口选择 guideNamePrecheck，配置失焦或值变化触发。'],
    '预检用于填写反馈。保存时必须执行的业务校验应在服务端保存入口实现。'),
  fieldDefault: uiProvider({
    name: 'GuideFieldDefaultProvider',
    title: '字段默认值接口',
    summary: '默认值 Provider 返回 value。示例生成一个文本字段初值，可将业务算法或查询封装在此处。',
    context: 'FORM',
    usage: 'FIELD_DEFAULT',
    additionalSteps: ['在「实现配置」填写 {"defaultText":"待确认"}。'],
    body: `        String defaultText = String.valueOf(configuration.getOrDefault("defaultText", "待填写"));
        LOG.log(System.Logger.Level.INFO, "defaultText={0}", defaultText);
        return Map.of("value", defaultText);`,
    extraSnippets: [jsonSnippet('实现配置 · JSON', { defaultText: '待确认' })],
    note: '返回值类型应匹配当前字段。用新增表单验证初值。'
  }),
  cascader: uiProvider({
    name: 'GuideCascaderProvider',
    title: '级联选项接口',
    summary: '一次加载模式返回完整选项树。示例以 value、label、children 描述父子选项。',
    context: 'FORM',
    usage: 'FIELD_OPTIONS',
    imports: ['java.util.List'],
    body: `        Map<?, ?> coordinate = input.get("cascader") instanceof Map<?, ?> request ? request : Map.of();
        LOG.log(System.Logger.Level.INFO, "loadMode={0}, level={1}",
                coordinate.get("loadMode"), coordinate.get("level"));
        return List.of(Map.of(
                "value", "east", "label", "华东",
                "children", List.of(Map.of("value", "shanghai", "label", "上海"))));`,
    note: '若改为逐级加载，读取 input.cascader 中的层级和路径，只返回当前层的候选。'
  }),
  dataPicker: uiProvider({
    name: 'GuidePickerProvider',
    title: '数据选择器接口',
    summary: '同一个 Provider 按用途返回分页记录、按标识回显的数据和字段描述。示例使用只读的固定选项。',
    context: 'FORM',
    usage: 'FIELD_PICKER_QUERY、FIELD_PICKER_RESOLVE 和 FIELD_PICKER_SCHEMA',
    imports: ['java.util.List', 'java.util.Locale'],
    body: `        Map<String, Object> option = Map.of("id", "sample", "name", "示例选项");
        Map<?, ?> picker = input.get("picker") instanceof Map<?, ?> values ? values : Map.of();
        LOG.log(System.Logger.Level.INFO, "pageNum={0}, pageSize={1}, lookupKeys={2}",
                picker.get("pageNum"), picker.get("pageSize"), picker.get("values"));
        return switch (context.usage()) {
            case "FIELD_PICKER_QUERY" -> {
                String keyword = picker.containsKey("keyword") ? String.valueOf(picker.get("keyword")) : "";
                boolean matched = "示例选项".toLowerCase(Locale.ROOT).contains(keyword.toLowerCase(Locale.ROOT));
                boolean firstPage = !(picker.get("pageNum") instanceof Number page) || page.intValue() == 1;
                yield Map.of("records", matched && firstPage ? List.of(option) : List.of(),
                        "total", matched ? 1 : 0);
            }
            case "FIELD_PICKER_RESOLVE" -> picker.get("values") instanceof List<?> ids && ids.contains("sample")
                    ? List.of(option) : List.of();
            case "FIELD_PICKER_SCHEMA" -> Map.of(
                    "schemaVersion", "guide-v1", "valueField", "id", "labelField", "name",
                    "fields", List.of(Map.of("code", "id", "label", "ID", "type", "STRING"),
                            Map.of("code", "name", "label", "名称", "type", "STRING")),
                    "columns", List.of(Map.of("field", "name", "label", "名称")));
            default -> throw new IllegalArgumentException("不支持的选择器用途");
        };`,
    extraSnippets: pickerSchemas,
    note: '为三种用途各建一个接口，分别填写对应的输出 Schema。使用默认 id/name 字段时可以省略字段描述接口。'
  }),
  fieldEvent: uiProvider({
    name: 'GuideFieldEventProvider',
    title: '字段事件回填接口',
    summary: '事件接口可以返回后续步骤需要的字段值。示例返回文本，由设计器的输出映射写到目标字段。',
    context: 'FORM',
    usage: 'FIELD_CHANGE、ENTITY_SELECTED 或 FIELD_BUTTON_CLICK',
    additionalSteps: ['在字段事件步骤的「输入参数映射」中，来源填 input.value，目标填 fieldValue。'],
    body: `        Object value = input.get("fieldValue");
        LOG.log(System.Logger.Level.INFO, "fieldValuePresent={0}", value != null);
        return Map.of("description", value == null ? "字段已清空" : "字段值：" + value);`,
    extraSnippets: [jsonSnippet('输入参数映射 · JSON', { fieldValue: 'input.value' })],
    note: '将接口绑定到实际触发事件。回填字段类型应与接口输出匹配。'
  }),
  subform: uiProvider({
    name: 'GuideSubformRowsProvider',
    title: '子表单行数据接口',
    summary: '子表行数据返回行对象数组。下面为新子表填充一条草稿行，字段名要对应子实体。',
    context: 'FORM',
    usage: 'SUBFORM_ROWS',
    imports: ['java.util.List'],
    additionalSteps: ['在子表数据源的输入映射中，来源填 parent.data.name，目标填 initialName。'],
    body: `        String initialName = String.valueOf(input.getOrDefault("initialName", "初始明细"));
        LOG.log(System.Logger.Level.INFO, "initialNameLength={0}", initialName.length());
        return List.of(Map.of("name", initialName));`,
    extraSnippets: [jsonSnippet('输入映射 · JSON', { initialName: 'parent.data.name' })],
    note: '子表加载后和提交前处理使用各自的场景与结果约定。仅加载行时使用 SUBFORM_ROWS。'
  }),
  ...formEventExamples,
  entityEvents: uiProvider({
    name: 'GuideEntityEventProvider',
    title: '实体默认事件接口',
    summary: '默认事件由绑定的表单或列表在其运行上下文中继承。Provider 可以读取实际事件和当前实体编码。',
    context: 'ENTITY',
    usage: 'DETAIL_LOAD',
    body: `        LOG.log(System.Logger.Level.INFO, "owner={0}, ownerId={1}, recordId={2}",
                context.configType(), context.configId(), input.get("recordId"));
        return Map.of("data", Map.of(
                "entityCode", context.entityCode(), "event", context.usage()));`,
    note: '检查表单或列表的继承方式。已经发布的页面需要重新发布才能使用更新后的默认事件快照。'
  }),
  codeGenerator: javaExample('实体编码生成器', '使用保存前已分配的 recordId 生成完整编码。预览独立生成样例，避免消耗流水。', 'GuideCodeGenerator.java',
    `import com.workflow.contracts.entity.code.EntityCodeGenerationContext;
import com.workflow.contracts.entity.code.EntityCodePreviewContext;
import com.workflow.contracts.entity.code.spi.EntityCodeGeneratorProvider;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.Optional;

@Component
public class GuideCodeGenerator implements EntityCodeGeneratorProvider {
    @Override
    public String getCode() {
        return "GUIDE_RECORD_ID";
    }

    @Override
    public String getDisplayName() {
        return "实体编号（记录 ID）";
    }

    @Override
    public Map<String, Object> configurationSchema() {
        return Map.of("type", "object", "properties", Map.of("prefix",
                Map.of("type", "string", "title", "编号前缀", "maxLength", 20, "default", "REC")));
    }

    @Override
    public String generate(EntityCodeGenerationContext context, Map<String, Object> configuration) {
        String prefix = String.valueOf(configuration.getOrDefault("prefix", "REC"));
        System.getLogger(getClass().getName()).log(System.Logger.Level.INFO,
                "prefix={0}, entity={1}, recordId={2}", prefix, context.entityCode(), context.recordId());
        return prefix + "-" + context.recordId();
    }

    @Override
    public Optional<String> preview(EntityCodePreviewContext context, Map<String, Object> configuration) {
        return Optional.of(configuration.getOrDefault("prefix", "REC") + "-0123456789abcdef");
    }
}`, ['在实体编码中选「自定义生成」，选择 GUIDE_RECORD_ID，把「编号前缀」设为 REC 并保存。'], '新增一条记录验证生成值，编码预览不参与正式生成。',
    [jsonSnippet('生成器配置 · JSON', { prefix: 'REC' })]),
  catalogProvider: {
    ...listColumn,
    title: '登记已注册 Provider',
    summary: 'Spring Bean 中的 getCode 是扩展管理引用的 Provider 编码。以下以只读列表列取值为例。'
  }
}
