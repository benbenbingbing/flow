package com.workflow.biz.project.embed.demo;

import com.fasterxml.jackson.annotation.JsonAnySetter;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.constraints.NotNull;

/** 入口参数保留字段是否出现，以拒绝 LIST/CREATE 中的 recordId:null。 */
public record HostLaunchRequest(@NotNull JsonNode entry) {
    /** 不依赖宿主全局 ObjectMapper 的宽松策略，未知授权坐标必须在接口边界拒绝。 */
    @JsonAnySetter
    public void rejectUnknownField(String name, Object ignored) {
        throw new IllegalArgumentException("Unsupported host launch field");
    }
}
