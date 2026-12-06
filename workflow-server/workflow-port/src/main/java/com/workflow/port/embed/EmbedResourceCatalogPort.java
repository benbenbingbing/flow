package com.workflow.port.embed;

import java.util.List;

/** 查询接入系统获准嵌入的已发布资源。 */
public interface EmbedResourceCatalogPort {
    /**
     * @param applicationId 已认证的接入系统 ID
     * @param applicationVersion 认证时的应用版本，用于排除已失效的凭据
     * @param entityCode 可选的完整实体编码，传 null 时查询该系统的全部授权实体
     * @return 按实体归组的应用授权目录，无匹配时返回空目录
     */
    List<Entity> listResources(String applicationId, long applicationVersion, String entityCode);

    record Entity(String entityCode, String entityName, List<ListOption> lists) {}

    /** listKey 可传给 LIST 签发请求，listName 用于宿主展示。 */
    record ListOption(String listKey, String listName) {}

}
