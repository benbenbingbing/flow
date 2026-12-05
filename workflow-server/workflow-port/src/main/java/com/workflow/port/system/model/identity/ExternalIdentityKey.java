package com.workflow.port.system.model.identity;

import lombok.Builder;

/** 稳定来源键；sourceCode 必须经过部署授权，externalId 不得复用。 */
@Builder
public record ExternalIdentityKey(String sourceCode, String externalId) {
    /** 使用精确的 UTF-8 字节生成来源键，避免不同数据库排序规则合并外部账号。 */
    public String sourceKey(IdentityObjectType type) {
        try {
            var sha256 = java.security.MessageDigest.getInstance("SHA-256");
            byte[] bytes = (type + "\0" + sourceCode + "\0" + externalId)
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return java.util.HexFormat.of().formatHex(sha256.digest(bytes));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

}
