# 第三方 Embed Java 后端示例

复制本包到宿主 Spring Boot 应用，将 `application-partner-embed-demo.yml` 放入宿主 `src/main/resources/`，通过 `partner-embed-demo` Profile 启用。示例包含一个登录账号，使用现有 Spring Security 登录和 CSRF 机制。

## 在 Flow 配置

在「开放集成」选择接入系统，记录系统 ID、Client ID 和 Client Secret。点「嵌入资源」，选择已发布的实体。可见数据及操作沿用当前用户的 Flow 权限。填写精确 HTTPS 宿主 Origin、已同步用户的来源编码和 32 字节 Base64 身份密钥。

## 宿主配置

- `FLOW_BASE_URL` 指向 Flow 机器接口，开发环境允许回环 HTTP。
- `FLOW_APPLICATION_ID`、`FLOW_CLIENT_ID`、`FLOW_CLIENT_SECRET` 和 `FLOW_EMBED_IDENTITY_KEY` 对应 Flow 中的接入系统。
- `FLOW_PARENT_ORIGIN`、`FLOW_EMBED_ORIGIN` 分别是宿主和 Embed 的浏览器地址。
- `FLOW_EMBED_ENTITY_CODE` 填授权的实体编码，例如 `work_order`。
- `DEMO_USERNAME`、`DEMO_PASSWORD`、`DEMO_EXTERNAL_USER_ID` 用于模拟登录和账号映射。查看、编辑或审批记录时将获准记录 ID 写入 `DEMO_ALLOWED_RECORD_IDS`。

登录宿主后，从 `GET /partner-api/csrf` 取得 CSRF Token，再调用 `POST /partner-api/flow-embed-launch`。请求体示例为 `{"entry":{"mode":"CREATE"}}`。打开列表时发送 `{"entry":{"mode":"LIST"}}`。如需指定列表，向 `entry` 添加 `"listKey":"supplier_open"`。查看、编辑或审批记录时向 `entry` 提交 `mode`（`VIEW`、`EDIT` 或 `APPROVE`）和 `recordId`。浏览器把响应中的 `embedUrl`、`launchId`、`launchCode` 和 `channelId` 传给 SDK。

`FlowEmbedService` 从认证后的 `Principal` 确定示例用户，使用 AES-256-GCM 加密对应的外部用户 ID，并通过 HTTP Basic 调用 `/api/open/v1/embed-account-launches`。实际接入时用宿主现有会话和权限服务替换示例账号与记录白名单。
