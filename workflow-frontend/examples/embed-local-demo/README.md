# Flow Embed 本地示例

示例使用两个回环 HTTPS 地址。宿主在 `https://localhost:3443`，Embed 在 `https://localhost:8443`。本地宿主后端登录后读取当前用户对应的外部 ID，加密后向 Flow 签发 Launch。浏览器只将返回的 Launch 交给 SDK。

## Flow 中准备接入系统

1. 发布要嵌入的实体和表单或列表。
2. 在「开放集成」新建或查看接入系统，取得系统 ID、Client ID 和有效 Client Secret。
3. 点「嵌入资源」，选择要授权的实体并保存。新发布的列表和表单可按用户的 Flow 权限打开。
4. 配置用户来源编码、宿主 Origin `https://localhost:3443` 和 32 字节 Base64 身份密钥（可用 `openssl rand -base64 32` 生成）。示例的外部用户 ID 必须已经通过该来源同步到 Flow，且该用户具备目标权限。
5. 在 Flow 启用 Open API 和 Embed，将公开 Embed Origin 设为 `https://localhost:8443`。本地示例会将 iframe 动态请求转发到 Flow 后端。

## 运行

先在 `workflow-frontend/workflow-web` 运行 `npm run build:embed`。测试资源使用 Demo 扩展组件时，用 `VITE_ENABLE_DEMO_EXTENSIONS=true npm run build:embed` 构建。

随后在本目录执行，填入已配置的接入系统凭据和用户信息。

```sh
export FLOW_DEMO_FLOW_BASE_URL=http://127.0.0.1:8080
export FLOW_DEMO_APPLICATION_ID='接入系统 ID'
export FLOW_DEMO_CLIENT_ID='客户端 ID'
export FLOW_DEMO_CLIENT_SECRET='客户端密钥'
export FLOW_DEMO_IDENTITY_KEY='与 Flow 设置一致的身份加密密钥'
export FLOW_DEMO_EXTERNAL_USER_ID='已同步的稳定外部用户 ID'
export FLOW_DEMO_USERNAME=demo
export FLOW_DEMO_PASSWORD='本机演示登录密码'
npm run setup
npm start
```

在浏览器信任本地开发证书后打开宿主地址，用示例账号登录。宿主后端调用 `GET /api/open/v1/embed-account-resources` 读取已授权实体和已发布列表。先选择实体，再选择打开方式。打开列表时可以保留「默认列表」，也可以从下拉框选择指定列表。列表声明了业务参数时，在「列表参数（JSON）」填写对象，例如 `{"id":"示例值"}`。Flow 会在签发时检查必填值和类型。Flow 保存新授权后，点「刷新资源」即可重新读取目录。

新建表单时留空记录 ID。处理已有记录时输入 Flow 记录 ID 并查询可用方式，示例根据 Flow 返回的权限显示查看、编辑或审批入口。当前用户有多条可办理待办时，打开审批后在 iframe 内选择待办。点击关闭时，SDK 等待 iframe 退出当前会话。

真实接入沿用宿主现有登录系统和业务授权，从服务端会话读取用户标识。协议见 [Embed API](../../../docs/api/embed-v1.yaml)。
