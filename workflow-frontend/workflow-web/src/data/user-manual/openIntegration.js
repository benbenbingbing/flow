import {
  browserSdk, flowEntryOptionsHttp, flowLaunchHttp, flowResourcesHttp, javaClient, javaController,
  partnerCsrfHttp, partnerEntryOptionsHttp, partnerLaunchHttp, partnerResourcesHttp, react, vanilla, vue
} from './openIntegrationExamples.js'

export default {
  title: '开放集成手册',
  subtitle: '在 Flow 授权接入系统，由接入方后端签发一次性入口，再在自己的页面嵌入表单或列表。',
  updatedAt: '2026-12-06',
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
          title: '授权资源和接入设置',
          blocks: [
            {
              type: 'steps',
              items: [
                { title: '发布资源并选择实体', text: '在系统行点击「嵌入资源」，在「实体」选择框中勾选已发布的实体，支持跨页多选。确认选择后点击「保存」。' },
                { title: '确定资源范围', text: '接入授权只到实体。Flow 根据当前用户的原生权限决定可见数据和可用操作，再按记录状态和流程节点选择表单。' },
                { title: '填写接入设置', text: '按下表填写三项设置，然后保存嵌入资源。' }
              ]
            },
            {
              type: 'table',
              columns: [{ key: 'name', label: '设置项' }, { key: 'purpose', label: '用途与填法' }],
              rows: [
                { name: '宿主来源', purpose: '限定哪个接入方网页可以嵌入 Flow。填写该网页的 HTTPS Origin，例如 https://portal.example.com，本地联调可填 https://localhost:3443。只填协议、域名和非默认端口。接入方后端的 FLOW_PARENT_ORIGIN 使用同一个地址，并将它作为 parentOrigin 传给 Flow。' },
                { name: '用户来源', purpose: '填写用户同步时使用的来源编码。例如联调账号同步在 embed-local-demo 下，就填 embed-local-demo。Flow 用这个编码和接入方后端传入的外部用户 ID 查找对应的 Flow 账户，再按该账户的权限打开资源。' },
                { name: '身份加密密钥', purpose: '接入方后端用它加密当前用户身份，Flow 用同一密钥解密。生成 32 个随机字节并转成标准 Base64，在此处和接入方后端的 FLOW_EMBED_IDENTITY_KEY 填同一个值。已配置时留空沿用，更新时同步修改接入方后端。' }
              ]
            },
            {
              type: 'paragraph',
              text: '首次对接用户同步时，在 Flow 的 workflow.identity.sources 登记来源，再由同步任务写入账号。联调前确认登录用户的外部 ID 已在该来源下同步，并对应一个已启用的 Flow 账户。'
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
                { key: 'purpose', label: '用途' }
              ],
              rows: [
                { path: 'GET /api/open/v1/embed-account-resources', purpose: '获取应用获准嵌入的已发布实体。' },
                { path: 'POST /api/open/v1/embed-account-record-entry-options', purpose: '获取当前用户对指定实体记录可用的操作。' },
                { path: 'POST /api/open/v1/embed-account-launches', purpose: '为当前用户签发一次性嵌入入口。' }
              ]
            },
            {
              type: 'paragraph',
              text: '目录查询可以作为第一笔 Flow 请求。Java 将 Client ID 和 Client Secret 用英文冒号拼接并做 Base64 编码，通过 HTTPS 发送 Authorization 请求头。Flow 在本次请求内校验应用凭据，缺失或无效时返回 HTTP 401（INVALID_CLIENT）。'
            },
            {
              type: 'table',
              columns: [{ key: 'field', label: '通用返回字段' }, { key: 'meaning', label: '说明' }],
              rows: [
                { field: 'code', meaning: '与 HTTP 状态对应的数字。查询成功为 200，签发成功为 201。' },
                { field: 'message', meaning: '便于阅读的处理结果，例如 ok 或 created。' },
                { field: 'errorCode', meaning: '用于程序判断的错误码。成功时为 null。' },
                { field: 'data', meaning: '本次调用的业务结果。下面三个接口分别说明其内容。' },
                { field: 'traceId', meaning: 'Flow 请求追踪标识。联调或排查时可用它定位服务端日志。' }
              ]
            }
          ]
        },
        {
          id: 'embed-flow-catalog',
          title: 'Flow 接口 · 查询资源目录',
          blocks: [
            {
              type: 'paragraph',
              text: 'entityCode 可选。传入完整编码时查询指定实体，省略时查询全部授权实体。实体不存在、未发布或未授权时，返回 HTTP 200 和空的 data.entities。参数为空、全是空白字符或超过 100 个字符时返回 HTTP 400。'
            },
            { type: 'code', title: '按实体编码查询 · HTTP 200', language: 'http', code: flowResourcesHttp },
            {
              type: 'table',
              columns: [{ key: 'field', label: '返回字段' }, { key: 'meaning', label: '说明' }],
              rows: [
                { field: 'data.entities', meaning: '应用获准嵌入的实体清单。页面可以用它展示实体选项。' },
                { field: 'entityCode、entityName', meaning: '实体编码和显示名称。按实体查询时传 entityCode。' },
                { field: 'lists', meaning: '实体的已发布列表。每一项包含列表编码 listKey 和显示名称 listName。没有发布列表时返回空数组。' }
              ]
            }
          ]
        },
        {
          id: 'embed-flow-entry-options',
          title: 'Flow 接口 · 查询表单打开方式',
          blocks: [
            {
              type: 'paragraph',
              text: '查询已有记录时，传实体编码 entityCode、Flow 记录 ID、配置好的 parentOrigin 和本次请求的加密用户身份。示例中的 identityEnvelope 是占位值，由接入方后端根据当前登录用户生成。'
            },
            { type: 'code', title: '查询指定实体记录 · HTTP 200', language: 'http', code: flowEntryOptionsHttp },
            {
              type: 'table',
              columns: [{ key: 'field', label: '返回字段' }, { key: 'meaning', label: '说明' }],
              rows: [
                { field: 'data.modes', meaning: '当前用户对该记录可用的操作。VIEW 可查看，EDIT 可编辑，APPROVE 表示有可办理的待办。接入方按返回值展示操作，将用户选中的值作为签发请求的 mode。' }
              ]
            },
            {
              type: 'paragraph',
              text: '记录不存在或当前用户无可用操作时，data.modes 为空数组。仅有办理权限时也可以返回 APPROVE。应用未获实体授权或加密身份校验失败时返回 HTTP 403。正式签发时 Flow 会再次校验权限和待办状态。'
            }
          ]
        },
        {
          id: 'embed-flow-launch',
          title: 'Flow 接口 · 签发嵌入入口',
          blocks: [
            {
              type: 'paragraph',
              text: '以下示例为刚查询的记录签发编辑入口。后端沿用同一 entityCode、recordId 和 parentOrigin，为本次签发生成一份新的 identityEnvelope，并传入选中的 mode。'
            },
            { type: 'code', title: '签发编辑入口 · HTTP 201', language: 'http', code: flowLaunchHttp },
            {
              type: 'paragraph',
              text: '打开配置了页面输入的列表时，使用 parameters 传入列表发布声明中的参数编码。Flow 会补齐声明中的默认值。参数名未声明、必填值缺失或类型无效时，签发返回 HTTP 400（EMBED_LIST_PARAMETERS_INVALID）。列表筛选仍受当前用户的数据权限约束。'
            },
            {
              type: 'code',
              title: '签发带输入参数的列表 · 请求体',
              language: 'json',
              code: JSON.stringify({
                entityCode: 'work_order',
                mode: 'LIST',
                listKey: 'supplier_open',
                parameters: { id: 'WO-1001' },
                parentOrigin: 'https://portal.example.com',
                identityEnvelope: '<本次请求生成的密文>'
              }, null, 2)
            },
            {
              type: 'table',
              columns: [{ key: 'field', label: 'data 返回字段' }, { key: 'meaning', label: '说明' }],
              rows: [
                { field: 'embedUrl', meaning: 'Flow 返回的 iframe 入口地址。浏览器交给 SDK 加载。' },
                { field: 'launchId', meaning: '这次签发的入口 ID，用于关联本次启动。' },
                { field: 'launchCode', meaning: '一次性启动凭证。SDK 用它兑换嵌入会话。' },
                { field: 'channelId', meaning: '本次入口的通信通道 ID。SDK 用它匹配宿主页面与 iframe 的消息。' },
                { field: 'expiresAt', meaning: '入口的过期时间，采用 ISO 8601 UTC 格式。过期后请重新签发。' },
                { field: 'protocolVersion', meaning: '嵌入通信协议版本，例如 flow-embed/1。' }
              ]
            },
            {
              type: 'paragraph',
              text: '手册中的接入方 Java 示例将 embedUrl、launchId、launchCode 和 channelId 返回给发起请求的浏览器，再由页面交给 SDK。'
            },
            {
              type: 'table',
              columns: [{ key: 'mode', label: 'mode' }, { key: 'entry', label: '页面规则' }, { key: 'record', label: '记录参数' }],
              rows: [
                { mode: 'LIST（列表）', entry: '可选 listKey，省略时打开默认列表', record: '省略 recordId' },
                { mode: 'CREATE（新建）', entry: 'Flow 解析新建表单', record: '省略 recordId' },
                { mode: 'VIEW / EDIT（查看 / 编辑）', entry: 'Flow 按记录状态和原生规则解析表单', record: '必填 recordId' },
                { mode: 'APPROVE（审批）', entry: 'Flow 解析当前待办的节点表单', record: '必填 recordId。可选 taskId 用于指定当前用户可办理的待办。' }
              ]
            },
            {
              type: 'paragraph',
              text: '审批签发只需实体编码、Flow 记录 ID 和 mode=APPROVE，Flow 根据当前用户的待办打开对应节点表单。省略 taskId 时，只有一条可办理待办则直接打开，有多条则由用户在嵌入页选择。'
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
                { title: '加载资源目录', text: '登录后需要展示实体和列表选项时，页面调用 GET /partner-api/embed-resources，浏览器自动带上接入方站点的登录 Cookie。后端验证会话后，用应用的 Basic 凭据向 Flow 查询。可传 entityCode 只查询该实体。已知所需入口坐标时可直接请求签发。' },
                { title: '发请求前取 CSRF 值', text: '本示例在每个 POST 前调用 GET /partner-api/csrf，再按响应里的 headerName 和 token 设置请求头。需要动态展示可用操作时，先 POST /partner-api/embed-record-entry-options，用响应里的 modes 决定可选操作。' },
                { title: '签发并挂载', text: '前端把 entityCode、mode 以及该模式需要的 recordId 交给 POST /partner-api/embed-launch。接入方 Java 服务从登录会话取得用户身份并调用 Flow 签发。前端取得四个入口字段后，用 SDK 打开 Flow iframe。' }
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
              text: '签发已有表单记录的入口时，同一个签发接口接收 entityCode、从 modes 选出的 mode 和 Flow 记录 ID。例如提交 { "entityCode": "ZDWREQ", "mode": "EDIT", "recordId": "record-123" }，成功时也返回 HTTP 201 和四个入口字段。'
            }
          ]
        },
        {
          id: 'embed-host-browser',
          title: '共用 SDK 调用',
          blocks: [
            {
              type: 'paragraph',
              text: '使用交付的 @flow/embed-sdk 包。以下三种示例通过 openFirstList 打开目录中第一个有列表的实体的默认列表。业务页面可用 loadResources() 或 loadResources("ZDWREQ") 展示实体及其 lists，再把所选实体的 entityCode 传给 openFlow。要打开指定列表时，附带所选列表的 listKey。'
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
          lead: '页面中使用 <FlowList entityCode="ZDWREQ" /> 即可查询指定实体并打开默认列表。',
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
                '目录为空时，确认应用已保存资源授权，且实体已发布。先从目录拿到 entityCode，再发起打开请求。',
                'Flow 返回 400 时，检查 entityCode、mode、recordId、listKey 和身份密文格式。查询记录打开方式和正式签发时分别生成新密文。',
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
