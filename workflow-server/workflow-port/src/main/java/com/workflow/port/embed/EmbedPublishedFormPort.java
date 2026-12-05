package com.workflow.port.embed;

import java.util.Map;

/** 根据已认证 Embed 根表单和已发布组件路径恢复目标，不签发页面凭证。 */
public interface EmbedPublishedFormPort {
    VerifiedTarget currentFormTarget(String entityCode, String formId);
    String configHash(String formId);
    /** rootFormId 必须来自服务端会话，componentPath 只提供定位且逐层验证。 */
    VerifiedTarget authorizeTarget(String rootFormId, String formId, Map<String,Object> runtimeContext);
    /** 只解析当前用户可办理、且与指定实体记录及实例匹配的任务节点表单。 */
    VerifiedTarget authorizeTaskTarget(String entityCode, String formId, String recordId, String processInstanceId, String taskId);
    record VerifiedTarget(String entityCode, String formId, String formReleaseId, int formReleaseVersion) {}
}
