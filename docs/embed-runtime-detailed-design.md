# Flow Embed 资源授权与运行时

## 配置接入系统

1. 管理员发布实体及要嵌入的列表、表单。
2. 在「开放集成」创建接入系统，获取 Application ID、Client ID 和 Client Secret。
3. 在该系统的操作列点「嵌入资源」，选择允许嵌入的实体并保存。
4. 在「接入设置」填入宿主页面的精确 HTTPS Origin、用户同步的来源编码和该应用专用的 32 字节 Base64 身份密钥。
5. 用户由身份同步进入 Flow。宿主后端读取当前登录用户的稳定外部 ID，Flow 用来源编码与该 ID 找到已同步的用户。映射在签发、兑换和会话认证时接受复核。

应用停用及凭据轮换、吊销沿用开放集成操作。撤回资源授权会使关联 Launch 和会话失效。调整宿主 Origin、用户来源或身份密钥会使该应用的已签发嵌入会话失效。

## 签发与挂载

1. 宿主后端从已认证会话读取外部用户 ID，确认当前用户可打开选定的业务资源。
2. 宿主用应用身份密钥加密 JSON。格式为 `Base64URL(IV || ciphertext || tag)`，AES-256-GCM 使用 12 字节随机 IV 和 16 字节标签。附加认证数据为 UTF-8 的 `flow-embed-identity/2`、一个换行、Application ID。
3. 明文包含 `externalUserId`、`requestBinding`、`parentOrigin`、`jti` 和 `expiresAt`。来源须与请求体精确匹配。签发时将 `OPEN`、实体编码、打开方式、记录 ID、列表编码和任务 ID 用换行连接，省略项以空字符串占位。查询记录打开方式时连接 `OPTIONS`、实体编码和记录 ID。每次使用唯一随机 `jti`，过期时间是未来 60 秒内的 Unix 秒。
4. 宿主以应用 Client ID 和 Client Secret 进行 HTTP Basic 认证，发起 `POST /api/open/v1/embed-account-launches`。请求提供 `entityCode` 和 `mode`。列表可追加 `listKey`，查看、编辑和审批须提供 `recordId`。
5. Flow 验证应用状态和来源网络，匹配实体授权，解密身份并防止重放。按 Flow 用户的实体、记录及流程任务权限解析目标的当前发布版本，再签发一次性 Launch。
6. 宿主验证 Embed Origin，将 `embedUrl`、`launchId`、`launchCode`、`channelId` 返回当前浏览器。SDK 使用固定 Embed Origin 与 iframe 握手。浏览器端只持有一次性 Launch，iframe 兑换后的短期 Session Token 保存在内存。

完整字段与状态码见 [Embed API](api/embed-v1.yaml)。宿主后端参考 [Node 示例](../workflow-frontend/examples/embed-local-demo/README.md) 和 [Java 示例](../workflow-server/biz-modules/biz-project/src/main/java/com/workflow/biz/project/embed/demo/README.md)。

## 原生列表和表单

嵌入列表和表单复用 Flow 已发布的原生页面。应用授权限定可嵌入的实体。映射用户决定可访问的数据和可执行的操作。入口内的原生字段、列表动作、关联内容和弹框继续使用发布配置与当前 Flow 用户的对象权限和数据范围。

- 列表使用 `LIST`。目录返回每个授权实体的已发布列表，传入 `listKey` 打开指定列表，省略时按实体的默认列表规则选择。
- 表单使用 `CREATE`、`VIEW`、`EDIT` 或 `APPROVE`。Flow 按操作和记录状态解析原生表单。查看、编辑和审批需要记录 ID。审批可提供任务 ID，或在存在多条可办理任务时在 iframe 内选择。
- 仅表单可以提交它在当前发布版本声明的 `parameters`。参数不授予记录或流程权限。
- 本次会话固定使用签发时解析的已发布版本。再次签发时读取最新生效版本。
- 页面关闭后，SDK 等待 iframe 注销再销毁通道。应用移除授权、身份停用或超时也会终止访问。

部署时启用 Open API 和 Embed，并为 Embed 配置专用 HTTPS Origin。独立 iframe Origin 通过 CSP `frame-ancestors` 限制为应用登记的宿主 Origin。Runtime 的接口、握手消息、错误码和能力范围以 OpenAPI 文档为准。
