import {
  browserSdk, javaClient, javaController, partnerCsrfHttp, partnerEntryOptionsHttp,
  partnerLaunchHttp, partnerResourcesHttp, react, vanilla, vue
} from './openIntegrationExamples.js'

export default {
  title: '开放集成手册',
  subtitle: '在 Flow 授权接入系统，由接入方后端签发一次性入口，再在自己的页面嵌入表单或列表。',
  updatedAt: '2026-12-05',
  sections: [
    {
      id: 'integration-application',
      index: '01',
      title: '在 Flow 配置',
      topics: [
        {
          id: 'integration-credentials',
          title: '新建系统并保存凭据',
          blocks: [
            {
              type: 'paragraph',
              text: 'Flow 部署时需启用开放集成和嵌入功能（WORKFLOW_OPEN_API_ENABLED、WORKFLOW_EMBED_ENABLED），并将 WORKFLOW_EMBED_PUBLIC_BASE_URL 配为浏览器可访问的 HTTPS Origin。'
            },
            {
              type: 'steps',
              items: [
                { title: '创建接入系统', text: '进入开放集成 → 新建系统，填写名称并创建。若填写来源 CIDR，请使用接入方后端访问 Flow 时的出口网段。' },
                { title: '在接入方后端保存凭据', text: '保存 Application ID、Client ID 和 Client Secret。Application ID 也可在系统的「查看」中复制。Client Secret 仅在创建或轮换时展示。' },
                { title: '管理凭据', text: '在系统行的更多操作中启用、停用、轮换或吊销。轮换后旧凭据立即失效，请同步更新接入方后端。吊销后可通过轮换重新取得凭据。' }
              ]
            }
          ]
        },
        {
          id: 'integration-embed',
          title: '授权资源并配置用户来源',
          blocks: [
            {
              type: 'steps',
              items: [
                { title: '发布资源并选择实体', text: '确认实体及目标表单或列表已经发布。在系统行点击「嵌入资源」→「添加实体」，先选实体，再选表单和列表。' },
                { title: '确定资源范围', text: '勾选具体资源可限定范围。只选实体且将资源留空时，授权其当前及今后发布的所有表单和列表。' },
                { title: '填写接入设置', text: '宿主来源填写接入方前端的精确 HTTPS Origin（协议、域名、端口，无路径或尾斜杠）。用户来源填写已有用户同步使用的来源编码。身份加密密钥使用 32 个随机字节的标准 Base64 值，Flow 和接入方后端使用同一份。填写后保存。' },
                { title: '确认账号同步与权限', text: '确认登录用户的外部 ID 已在该来源下同步并对应一个已启用的 Flow 用户。Flow 自动按来源编码和外部 ID 找到账号，并按该用户的功能权限和数据范围打开资源。首次对接用户同步时，在 Flow 的 workflow.identity.sources 登记来源，再由同步任务写入账号。' }
              ]
            }
          ]
        }
      ]
    },
    {
      id: 'embed-host',
      index: '02',
      title: '接入方后端 · Java',
      topics: [
        {
          id: 'embed-host-backend',
          title: '查询资源、查询打开方式、签发入口',
          blocks: [
            {
              type: 'paragraph',
              text: '用户先登录接入方系统。浏览器带登录 Cookie 调用接入方自己的 /partner-api/ 接口，由接入方后端验证会话。下表是接入方 Java 后端调用 Flow 的接口，每次都带 Client ID 和 Client Secret 做 HTTP Basic 认证，凭据保存在接入方后端。'
            },
            {
              type: 'table',
              columns: [
                { key: 'path', label: 'Flow 机器接口' },
                { key: 'contract', label: '请求与结果' }
              ],
              rows: [
                { path: 'GET /api/open/v1/embed-account-resources', contract: 'Flow 根据 Basic 凭据确定接入系统，返回应用获准嵌入的已发布资源。可选参数 entityCode，传入完整编码时只返回对应实体。data.entities 中的实体包含 entityCode、entityName 和 resources，每项资源包含 target、name 和 surfaceType。查询记录打开方式和签发入口时，再由后端提交加密用户身份，Flow 会校验用户权限。' },
                { path: 'POST /api/open/v1/embed-account-form-entry-options', contract: '发送表单 target、recordId、parentOrigin 和新生成的 identityEnvelope。根据 data.modes 展示 VIEW、EDIT、APPROVE。Flow 会检查记录权限和待办。' },
                { path: 'POST /api/open/v1/embed-account-launches', contract: '发送 target、mode、parentOrigin 和新生成的 identityEnvelope；按模式传 recordId。HTTP 201 的 data 中含 embedUrl、launchId、launchCode、channelId。将这四个字段返回给当前浏览器。' }
              ]
            },
            {
              type: 'code',
              title: '接入方 Java → Flow · 带 Basic 凭据查询指定实体',
              language: 'http',
              code: 'GET /api/open/v1/embed-account-resources?entityCode=ZDWREQ HTTP/1.1\nHost: api.flow.example.com\nAuthorization: Basic <Base64(Client ID:Client Secret)>'
            },
            {
              type: 'paragraph',
              text: '目录查询可以作为第一笔 Flow 请求。Java 将 Client ID 和 Client Secret 用英文冒号拼接并做 Base64 编码，通过 HTTPS 发送上面的 Authorization 请求头。Flow 在本次请求内校验应用凭据，凭据缺失或无效时返回 HTTP 401（INVALID_CLIENT）。'
            },
            {
              type: 'paragraph',
              text: '实体不存在、未发布或未授权时，返回 HTTP 200，data.entities 为空数组。entityCode 为空、全是空白字符或超过 100 个字符时，返回 HTTP 400。'
            },
            {
              type: 'table',
              columns: [{ key: 'mode', label: 'mode' }, { key: 'target', label: 'target' }, { key: 'record', label: '记录参数' }],
              rows: [
                { mode: 'LIST（列表）', target: 'list:<entityCode>:<listKey>', record: '省略 recordId' },
                { mode: 'CREATE（新建）', target: 'form:<formId>', record: '省略 recordId' },
                { mode: 'VIEW / EDIT（查看 / 编辑）', target: 'form:<formId>', record: '必填 recordId' },
                { mode: 'APPROVE（审批）', target: 'form:<formId>', record: '必填 recordId。可由接入方后端提供 taskId 指定待办。省略时，若有多个可办理待办，Flow 会显示选择。' }
              ]
            }
          ]
        },
        {
          id: 'embed-java-client',
          title: 'Java 调用 Flow',
          blocks: [
            {
              type: 'paragraph',
              text: '示例使用 Java 17+、Spring Boot Web 和 Security。将两个 Java 类放在同一个可被 Spring 扫描的包中。在接入方 Java 服务的部署环境中设置以下变量，再配置 FLOW_APPLICATION_ID、FLOW_CLIENT_ID、FLOW_CLIENT_SECRET 和 FLOW_EMBED_IDENTITY_KEY。'
            },
            {
              type: 'table',
              columns: [{ key: 'name', label: '接入方 Java 环境变量' }, { key: 'value', label: '取值及用途' }],
              rows: [
                { name: 'FLOW_BASE_URL', value: 'Flow 机器接口的 HTTPS 地址，例如 https://api.flow.example.com。Java 用它调用资源查询和签发接口。' },
                { name: 'FLOW_EMBED_ORIGIN', value: '向 Flow 部署人员取得 WORKFLOW_EMBED_PUBLIC_BASE_URL 的值，例如 https://embed.flow.example.com，只填 Origin。Java 用它核对 Flow 返回的 embedUrl；同一 Flow 环境共享此地址。' },
                { name: 'FLOW_PARENT_ORIGIN', value: '接入方网页的 HTTPS Origin，例如 https://portal.example.com。它与 Flow「开放集成 → 嵌入资源 → 接入设置」中的「宿主来源」填写同一个地址。' }
              ]
            },
            {
              type: 'paragraph',
              text: '加密使用 AES-256-GCM。密文格式是 12 字节随机 IV、密文、16 字节认证标签拼接，再做无填充 Base64URL。AAD 绑定协议版本和 Application ID。记录打开方式查询和签发分别生成新密文，示例为每次请求生成新 jti 并设置 45 秒有效期。'
            },
            { type: 'code', title: 'FlowEmbedClient.java', language: 'java', code: javaClient }
          ]
        },
        {
          id: 'embed-java-controller',
          title: 'Java 提供接入方同源接口',
          blocks: [
            {
              type: 'paragraph',
              text: '把这些接口接到现有登录会话，保留 Spring Security 的 CSRF 校验。实现 PartnerAccess Bean，从已认证账号查询同步到 Flow 的稳定外部 ID，并按当前用户、资源和记录检查接入方业务授权，无权时返回 403。目录示例对已登录用户返回应用授权目录，接入方也可在目录接口按业务权限过滤。'
            },
            { type: 'code', title: 'PartnerEmbedController.java', language: 'java', code: javaController }
          ]
        }
      ]
    },
    {
      id: 'embed-frontend',
      index: '03',
      title: '接入方前端 · 挂载 Flow 页面',
      topics: [
        {
          id: 'embed-partner-api',
          title: '页面加载后如何调用自己的后端',
          blocks: [
            {
              type: 'paragraph',
              text: '用户先登录并打开接入方自己的业务页面，例如 https://portal.example.com/requests。页面里的代码向同源的 /partner-api/ 发请求，沿用该站点的登录 Cookie。前端与 Java 服务分开部署时，由接入方站点把 /partner-api/ 转发给自己的 Java 服务。'
            },
            {
              type: 'steps',
              items: [
                { title: '加载资源目录', text: '登录后需要展示资源选项时，页面调用 GET /partner-api/embed-resources，浏览器自动带上接入方站点的登录 Cookie。后端验证会话后，用应用的 Basic 凭据向 Flow 查询。已知实体编码可加 entityCode，已知 target 可跳过目录查询。' },
                { title: '发请求前取 CSRF 值', text: '本示例在每个 POST 前调用 GET /partner-api/csrf，再按响应里的 headerName 和 token 设置请求头。打开已有表单记录时，先 POST /partner-api/embed-form-entry-options，用响应里的 modes 决定可选操作。' },
                { title: '签发并挂载', text: '前端把 target、mode 以及该模式需要的 recordId 交给 POST /partner-api/embed-launch。接入方 Java 服务从登录会话取得用户身份并调用 Flow 签发。前端取得四个入口字段后，用 SDK 打开 Flow iframe。' }
              ]
            },
            {
              type: 'paragraph',
              text: '以下示例是浏览器与接入方 Java 服务之间的请求和响应。Java 将 Flow 响应 data 中的 entities、modes 或四个入口字段放在 JSON 顶层，页面可直接读取。CSRF 响应由接入方的 Spring Security 登录会话提供。'
            },
            { type: 'code', title: '查询资源目录', language: 'http', code: partnerResourcesHttp },
            { type: 'code', title: '获取 CSRF 请求头', language: 'http', code: partnerCsrfHttp },
            { type: 'code', title: '查询已有表单记录的打开方式', language: 'http', code: partnerEntryOptionsHttp },
            { type: 'code', title: '签发列表入口', language: 'http', code: partnerLaunchHttp },
            {
              type: 'paragraph',
              text: '签发已有表单记录的入口时，同一个签发接口接收 target、从 modes 选出的 mode 和 Flow 记录 ID。例如提交 { "target": "form:request-form-01", "mode": "EDIT", "recordId": "record-123" }，成功时也返回 HTTP 201 和四个入口字段。'
            }
          ]
        },
        {
          id: 'embed-host-browser',
          title: '共用 SDK 调用',
          blocks: [
            {
              type: 'paragraph',
              text: '使用交付的 @flow/embed-sdk 包。以下三种示例通过 openFirstList 读取目录并打开第一个列表。业务页面可用 loadResources() 或 loadResources("ZDWREQ") 展示实体和资源选项，再把所选资源的 target 原样传给 openFlow。'
            },
            {
              type: 'paragraph',
              text: '前端从接入方后端已校验的 embedUrl 取 Origin 作为 SDK 的 targetOrigin，沿用 Java 服务中的地址配置。页面用 SDK 挂载一次性 Launch，过期或再次打开时重新请求签发。Launch 仅留在当前内存，退出时调用返回的关闭函数，SDK 会尝试注销会话并移除 iframe。'
            },
            { type: 'code', title: 'flow-embed.js（以下三种写法共用）', language: 'javascript', code: browserSdk }
          ]
        },
        {
          id: 'embed-react',
          title: 'React 示例',
          lead: '页面中使用 <FlowList entityCode="ZDWREQ" /> 即可查询指定实体并打开其中第一个列表。',
          blocks: [{ type: 'code', title: 'FlowList.jsx', language: 'jsx', code: react }]
        },
        {
          id: 'embed-vue',
          title: 'Vue 示例',
          lead: '页面中使用 <FlowList entity-code="ZDWREQ" /> 即可查询指定实体并打开其中第一个列表。',
          blocks: [{ type: 'code', title: 'FlowList.vue', language: 'vue', code: vue }]
        },
        {
          id: 'embed-vanilla',
          title: '原生 JavaScript 示例',
          lead: '把 SDK 的 src 目录内容整体放到接入方站点的 /vendor/flow-embed-sdk/。示例加载目录中的第一个列表。',
          blocks: [{ type: 'code', title: 'index.html', language: 'html', code: vanilla }]
        }
      ]
    },
    {
      id: 'embed-troubleshooting',
      index: '04',
      title: '联调检查',
      topics: [
        {
          id: 'embed-troubleshooting-checks',
          title: '从 Flow 接口状态定位问题',
          blocks: [
            {
              type: 'bullets',
              items: [
                '目录为空时，确认应用已保存资源授权，且实体和资源已发布。先从目录拿到 target，再发起打开请求。',
                'Flow 返回 400 时，检查 target、mode、recordId 和身份密文格式。查询记录打开方式和正式签发时分别生成新密文。',
                'Flow 返回 401 时，检查应用是否启用、凭据是否有效、后端出口是否匹配来源 CIDR。',
                'Flow 返回 403 或缺少打开方式时，检查宿主 Origin、同步来源和外部 ID、嵌入资源授权、用户的数据权限与待办状态。',
                '已签发但 iframe 未加载时，确认 targetOrigin 与 embedUrl 的 Origin 一致，宿主的 frame-src 允许该 Origin，并为本次挂载请求新的 Launch。联调时使用 Flow 响应的 traceId 定位服务端请求。'
              ]
            }
          ]
        }
      ]
    }
  ]
}
