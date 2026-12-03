package com.workflow.process.engine.infrastructure.flowable;

import com.workflow.process.definition.application.ProcessBpmnGatewayPolicy;
import org.flowable.common.engine.api.delegate.event.AbstractFlowableEventListener;
import org.flowable.common.engine.api.delegate.event.FlowableEngineEvent;
import org.flowable.common.engine.api.delegate.event.FlowableEvent;
import org.flowable.engine.RepositoryService;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/** 拦截已部署旧版本的新实例，覆盖直接发起、定时启动和调用活动。 */
@Component
public final class ProcessGatewayStartListener extends AbstractFlowableEventListener {
    private final RepositoryService repositoryService;

    public ProcessGatewayStartListener(RepositoryService repositoryService) {
        this.repositoryService = repositoryService;
    }

    /**
     * 在 PROCESS_STARTED 事务内按实际版本校验部署原文。Flowable 转换后的模型会丢失复杂网关类型。
     *
     * @param event 流程启动事件，携带实际发起的流程定义 ID
     * @throws IllegalArgumentException 定义含已下线的网关，此时引擎回滚本次启动
     * @throws IllegalStateException 该定义的部署资源无法读取
     */
    @Override
    public void onEvent(FlowableEvent event) {
        if (!(event instanceof FlowableEngineEvent started) || started.getProcessDefinitionId() == null) {
            return;
        }
        try (var xml = repositoryService.getProcessModel(started.getProcessDefinitionId())) {
            if (xml == null) {
                throw new IllegalStateException("无法读取已部署的流程定义 " + started.getProcessDefinitionId());
            }
            ProcessBpmnGatewayPolicy.validate(new String(xml.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException exception) {
            throw new IllegalStateException("无法读取已部署的流程定义 " + started.getProcessDefinitionId(), exception);
        }
    }

    @Override
    public boolean isFailOnException() {
        return true;
    }
}
