package com.workflow.port.embed;

import com.workflow.port.embed.model.launch.EmbedApplicationActor;
import com.workflow.port.embed.model.launch.EmbedLaunchIssued;
import java.util.List;

/** 使用应用级授权为已登录的外部人员签发一次性 Embed Launch。 */
public interface EmbedDirectLaunchPort {

    /**
     * 只接受经过机器凭据认证的应用。目标和记录仍按绑定的 Flow 用户校验。
     *
     * @param application 认证后的应用、客户端及请求追踪信息
     * @param applicationVersion 凭据校验时读取的应用版本，用于拒绝签发期间的凭据轮换
     * @param request 宿主来源、外部人员加密凭证、页面目标与本次打开的可选记录
     * @return 供现有 Embed SDK 使用的 Launch 及其握手通道
     */
    Issued issueDirect(EmbedApplicationActor application, long applicationVersion, Request request);

    /** 返回当前映射用户可用的记录打开方式。查询凭证只使用一次，正式签发须重新生成。 */
    List<String> recordEntryOptions(EmbedApplicationActor application, long applicationVersion, RecordRequest request);

    record RecordRequest(String target, String parentOrigin, String identityEnvelope, String recordId) {
        @Override
        public String toString() {
            return "RecordRequest[target=" + target + "]";
        }
    }

    record Request(String target, String parentOrigin, String identityEnvelope, String recordId,
            String mode, String taskId, java.util.Map<String, Object> parameters) {
        @Override
        public String toString() {
            return "Request[target=" + target + ", mode=" + mode + "]";
        }

        public Request(String target, String parentOrigin, String identityEnvelope, String recordId) {
            this(target, parentOrigin, identityEnvelope, recordId, null, null, null);
        }
    }

    record Issued(EmbedLaunchIssued launch, String channelId) {}
}
