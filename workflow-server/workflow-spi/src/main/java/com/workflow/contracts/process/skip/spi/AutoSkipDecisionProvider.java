package com.workflow.contracts.process.skip.spi;

import com.workflow.contracts.extension.ExtensionImplementationOrigin;
import com.workflow.contracts.process.skip.model.AutoSkipDecisionRequest;

import java.util.Map;

/**
 * 用户任务自动跳过判定扩展。实现为 Spring Bean 后进入自动跳过接口目录。
 *
 * <p>接口只做查询和判断，不得写业务数据或推进流程；引擎重试时可能再次调用。
 * 判断时尚未创建待办，因此没有当前任务和办理人上下文。异常不得被平台吞掉或当作
 * 不跳过，而会阻止本次流转并回滚；若业务希望“无法判断时保留待办”，应在实现内部
 * 捕获可预期异常并返回 false。</p>
 */
public interface AutoSkipDecisionProvider {

    /** 返回稳定且唯一的业务编码；节点配置绑定此编码，不绑定 Bean 名称。 */
    String getCode();

    /** 返回设计器中供用户选择的接口名称。 */
    String getDisplayName();

    default String getDescription() { return ""; }

    default ExtensionImplementationOrigin implementationOrigin() {
        return ExtensionImplementationOrigin.CUSTOM;
    }

    /** 校验节点参数；发布和执行均调用，参数非法时抛 IllegalArgumentException。 */
    default void validate(Map<String, Object> extraParams) {}

    /**
     * 判断当前用户任务是否应自动跳过。
     *
     * @param request 当前实例、节点和变量快照的不可变上下文
     * @return true 表示跳过当前节点且不创建待办；false 表示正常创建待办
     * @throws RuntimeException 查询或计算失败时向外抛出，使本次流转回滚
     */
    boolean shouldSkip(AutoSkipDecisionRequest request);
}
