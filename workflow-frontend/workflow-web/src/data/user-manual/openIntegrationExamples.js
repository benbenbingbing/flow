export const javaClient = String.raw`import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

@Component
class FlowEmbedClient {
    private static final String API = "/api/open/v1/embed-account-";
    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5)).build();
    private final SecureRandom random = new SecureRandom();
    private final ObjectMapper json;
    private final URI flow = URI.create(System.getenv("FLOW_BASE_URL"));
    private final String embedOrigin = System.getenv("FLOW_EMBED_ORIGIN");
    private final String parentOrigin = System.getenv("FLOW_PARENT_ORIGIN");
    private final String applicationId = System.getenv("FLOW_APPLICATION_ID");
    private final String basic = "Basic " + Base64.getEncoder().encodeToString(
            (System.getenv("FLOW_CLIENT_ID") + ":" + System.getenv("FLOW_CLIENT_SECRET"))
                    .getBytes(StandardCharsets.UTF_8));
    private final SecretKeySpec key;

    FlowEmbedClient(ObjectMapper json) {
        this.json = json;
        byte[] bytes = Base64.getDecoder().decode(System.getenv("FLOW_EMBED_IDENTITY_KEY"));
        if (bytes.length != 32) throw new IllegalArgumentException("FLOW_EMBED_IDENTITY_KEY");
        key = new SecretKeySpec(bytes, "AES");
    }

    JsonNode resources(String entityCode) throws IOException, InterruptedException {
        // 按编码查询时只编码参数值，Flow 仍根据机器凭据确定应用授权范围。
        String endpoint = entityCode == null ? "resources"
                : "resources?entityCode=" + URLEncoder.encode(entityCode, StandardCharsets.UTF_8);
        return send(endpoint, null, 200);
    }

    JsonNode entryModes(String userId, String entityCode, String recordId)
            throws GeneralSecurityException, IOException, InterruptedException {
        return send("record-entry-options", identityRequest(userId, entityCode,
                String.join("\n", "OPTIONS", entityCode, recordId)).put("recordId", recordId), 200);
    }

    public record Launch(String embedUrl, String launchId, String launchCode, String channelId) {
        @Override public String toString() {
            return "Launch[launchId=" + launchId + "]";
        }
    }

    Launch launch(String userId, String entityCode, String mode, String recordId, String listKey, JsonNode parameters)
            throws GeneralSecurityException, IOException, InterruptedException {
        // 固定字段顺序，空字段以空字符串占位。此示例由 Flow 自动选择待办，最后一项 taskId 留空。
        String binding = String.join("\n", "OPEN", entityCode, mode,
                recordId == null ? "" : recordId, listKey == null ? "" : listKey, "");
        ObjectNode body = identityRequest(userId, entityCode, binding).put("mode", mode);
        if (listKey != null) body.put("listKey", listKey);
        if (recordId != null) body.put("recordId", recordId);
        // Flow 按列表发布声明验证这些输入。记录 ID 和用户身份仍由独立字段决定。
        if (parameters != null) body.set("parameters", parameters);
        JsonNode data = send("launches", body, 201);
        String id = data.path("launchId").asText();
        String url = data.path("embedUrl").asText();
        String code = data.path("launchCode").asText();
        String channel = data.path("channelId").asText();
        // 校验入口的地址和路径，前端拿到它后可直接交给 SDK 挂载。
        if (embedOrigin == null || !embedOrigin.startsWith("https://")
                || !id.matches("lch_[A-Za-z0-9_-]{16,60}")
                || !url.equals(embedOrigin + "/embed/v1/launches/" + id)
                || code.isBlank() || channel.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Flow 返回了无效的嵌入入口");
        }
        return new Launch(url, id, code, channel);
    }

    // 每次签发或查询都生成新 IV 和 jti，密文绑定当前应用、资源和宿主来源。
    private ObjectNode identityRequest(String externalUserId, String entityCode, String binding)
            throws GeneralSecurityException {
        ObjectNode claims = json.createObjectNode().put("externalUserId", externalUserId)
                .put("requestBinding", binding).put("parentOrigin", parentOrigin)
                .put("jti", UUID.randomUUID().toString())
                .put("expiresAt", Instant.now().plusSeconds(45).getEpochSecond());
        byte[] iv = new byte[12];
        random.nextBytes(iv);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(128, iv));
        cipher.updateAAD(("flow-embed-identity/2\n" + applicationId).getBytes(StandardCharsets.UTF_8));
        byte[] ciphertextAndTag = cipher.doFinal(claims.toString().getBytes(StandardCharsets.UTF_8));
        String envelope = Base64.getUrlEncoder().withoutPadding().encodeToString(
                ByteBuffer.allocate(iv.length + ciphertextAndTag.length).put(iv).put(ciphertextAndTag).array());
        return json.createObjectNode().put("entityCode", entityCode).put("parentOrigin", parentOrigin)
                .put("identityEnvelope", envelope);
    }

    private JsonNode send(String endpoint, ObjectNode body, int expectedStatus)
            throws IOException, InterruptedException {
        var request = HttpRequest.newBuilder(flow.resolve(API + endpoint))
                .timeout(Duration.ofSeconds(10)).header("Authorization", basic);
        if (body == null) request.GET();
        else request.header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString()));
        var response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() == 400 || response.statusCode() == 403) {
            throw new ResponseStatusException(HttpStatus.valueOf(response.statusCode()), "Flow 拒绝此次操作");
        }
        if (response.statusCode() != expectedStatus) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Flow 接入请求失败");
        }
        JsonNode envelope = json.readTree(response.body());
        if (envelope.path("code").asInt() != expectedStatus || !envelope.path("data").isObject()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "Flow 响应格式错误");
        }
        // 接入方同源接口只返回 data 内的业务字段，浏览器可直接读取 entities 或 modes。
        return envelope.path("data");
    }
}`

export const javaController = `import com.fasterxml.jackson.databind.JsonNode;
import java.io.IOException;
import java.security.GeneralSecurityException;
import java.security.Principal;
import java.util.Map;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/partner-api")
class PartnerEmbedController {
    private final FlowEmbedClient flow;
    private final PartnerAccess access;

    PartnerEmbedController(FlowEmbedClient flow, PartnerAccess access) {
        this.flow = flow;
        this.access = access;
    }

    // 由接入方实现成 Spring Bean，连接现有账号和业务权限服务。
    interface PartnerAccess {
        String externalUserId(Principal user);
        void authorize(Principal user, String entityCode, String mode, String recordId);
    }

    record EntryOptions(String entityCode, String recordId) {}
    record Intent(String entityCode, Mode mode, String recordId, String listKey, JsonNode parameters) {}
    enum Mode { LIST, CREATE, VIEW, EDIT, APPROVE }

    @GetMapping("/csrf")
    ResponseEntity<Map<String, String>> csrf(Principal user, CsrfToken token) {
        requireLogin(user);
        // Spring Security 提供实际的请求头名，前端向同源接口发 POST 时原样使用。
        return noStore(Map.of("headerName", token.getHeaderName(), "token", token.getToken()));
    }

    @GetMapping("/embed-resources")
    ResponseEntity<JsonNode> resources(Principal user,
            @RequestParam(name = "entityCode", required = false) String entityCode)
            throws IOException, InterruptedException {
        requireLogin(user);
        return noStore(flow.resources(entityCode));
    }

    @PostMapping("/embed-record-entry-options")
    ResponseEntity<JsonNode> entryOptions(Principal user, @RequestBody EntryOptions request)
            throws GeneralSecurityException, IOException, InterruptedException {
        requireLogin(user);
        if (missing(request.entityCode()) || missing(request.recordId())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择实体和记录");
        }
        // 先验证用户能访问这条记录，再由 Flow 返回该用户当前能用的打开方式。
        access.authorize(user, request.entityCode(), "OPTIONS", request.recordId());
        return noStore(flow.entryModes(access.externalUserId(user), request.entityCode(), request.recordId()));
    }

    @PostMapping("/embed-launch")
    ResponseEntity<FlowEmbedClient.Launch> launch(Principal user, @RequestBody Intent intent)
            throws GeneralSecurityException, IOException, InterruptedException {
        requireLogin(user);
        if (missing(intent.entityCode()) || intent.mode() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "请选择实体和打开方式");
        }
        boolean recordRequired = intent.mode() != Mode.LIST && intent.mode() != Mode.CREATE;
        if ((recordRequired ? missing(intent.recordId()) : intent.recordId() != null)
                || (intent.mode() != Mode.LIST && (intent.listKey() != null || intent.parameters() != null))
                || (intent.parameters() != null && (!intent.parameters().isObject() || intent.parameters().size() > 32))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "列表参数或记录与打开方式不匹配");
        }
        String mode = intent.mode().name();
        access.authorize(user, intent.entityCode(), mode, intent.recordId());
        // 使用已登录用户的外部 ID 签发，入口仅返回给发起请求的页面。
        var launch = flow.launch(access.externalUserId(user), intent.entityCode(), mode,
                intent.recordId(), intent.listKey(), intent.parameters());
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(launch);
    }

    private static void requireLogin(Principal user) {
        if (user == null) throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
    }

    private static boolean missing(String value) {
        return value == null || value.isBlank();
    }

    private static <T> ResponseEntity<T> noStore(T body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }
}`

export const flowResourcesHttp = `GET /api/open/v1/embed-account-resources?entityCode=ZDWREQ HTTP/1.1
Host: api.flow.example.com
Authorization: Basic <Base64(Client ID:Client Secret)>

HTTP/1.1 200 OK
Content-Type: application/json
Cache-Control: no-store

{
  "code": 200,
  "message": "ok",
  "errorCode": null,
  "data": {
    "entities": [
      {
        "entityCode": "ZDWREQ",
        "entityName": "需求管理",
        "lists": [
          { "listKey": "req-list", "listName": "需求列表" }
        ]
      }
    ]
  },
  "traceId": "example-catalog-trace"
}`

export const flowEntryOptionsHttp = `POST /api/open/v1/embed-account-record-entry-options HTTP/1.1
Host: api.flow.example.com
Authorization: Basic <Base64(Client ID:Client Secret)>
Content-Type: application/json

{
  "entityCode": "ZDWREQ",
  "recordId": "record-123",
  "parentOrigin": "https://portal.example.com",
  "identityEnvelope": "BASE64URL_IDENTITY_ENVELOPE_FOR_QUERY"
}

HTTP/1.1 200 OK
Content-Type: application/json
Cache-Control: no-store

{
  "code": 200,
  "message": "ok",
  "errorCode": null,
  "data": { "modes": ["VIEW", "EDIT"] },
  "traceId": "example-options-trace"
}`

export const flowLaunchHttp = `POST /api/open/v1/embed-account-launches HTTP/1.1
Host: api.flow.example.com
Authorization: Basic <Base64(Client ID:Client Secret)>
Content-Type: application/json

{
  "entityCode": "ZDWREQ",
  "recordId": "record-123",
  "mode": "EDIT",
  "parentOrigin": "https://portal.example.com",
  "identityEnvelope": "BASE64URL_IDENTITY_ENVELOPE_FOR_LAUNCH"
}

HTTP/1.1 201 Created
Content-Type: application/json
Cache-Control: no-store

{
  "code": 201,
  "message": "created",
  "errorCode": null,
  "data": {
    "embedUrl": "https://embed.flow.example.com/embed/v1/launches/lch_example_0123456789",
    "launchId": "lch_example_0123456789",
    "launchCode": "example-launch-code",
    "channelId": "17e8aeee-3dc9-4148-bc2d-ded8c10934e2",
    "expiresAt": "2026-12-06T02:00:30Z",
    "protocolVersion": "flow-embed/1"
  },
  "traceId": "example-launch-trace"
}`

export const partnerResourcesHttp = `GET /partner-api/embed-resources?entityCode=ZDWREQ
Cookie: JSESSIONID=example-session-id

HTTP/1.1 200 OK
Content-Type: application/json

{
  "entities": [
    {
      "entityCode": "ZDWREQ",
      "entityName": "需求管理",
      "lists": [
        { "listKey": "req-list", "listName": "需求列表" }
      ]
    }
  ]
}`

export const partnerCsrfHttp = `GET /partner-api/csrf

HTTP/1.1 200 OK
Content-Type: application/json

{ "headerName": "X-CSRF-TOKEN", "token": "example-csrf-token" }`

export const partnerEntryOptionsHttp = `POST /partner-api/embed-record-entry-options
Content-Type: application/json
X-CSRF-TOKEN: example-csrf-token

{ "entityCode": "ZDWREQ", "recordId": "record-123" }

HTTP/1.1 200 OK
Content-Type: application/json

{ "modes": ["VIEW", "EDIT"] }`

export const partnerLaunchHttp = `POST /partner-api/embed-launch
Content-Type: application/json
X-CSRF-TOKEN: example-csrf-token

{ "entityCode": "ZDWREQ", "mode": "LIST", "listKey": "requests" }

HTTP/1.1 201 Created
Content-Type: application/json
Cache-Control: no-store

{
  "embedUrl": "https://embed.flow.example.com/embed/v1/launches/lch_example_0123456789",
  "launchId": "lch_example_0123456789",
  "launchCode": "example-launch-code",
  "channelId": "example-channel-id"
}`

export const browserSdk = `// flow-embed.js
import FlowEmbed from '@flow/embed-sdk'

async function partnerApi(path, data, signal) {
  // 相对路径指向接入方 Java 接口，浏览器随请求发送接入方自己的登录 Cookie。
  const options = { credentials: 'same-origin', signal }
  if (data) {
    // 先按当前登录会话取得 CSRF 值，再向同源接口提交业务参数。
    const csrf = await partnerApi('/csrf', undefined, signal)
    Object.assign(options, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json', [csrf.headerName]: csrf.token },
      body: JSON.stringify(data)
    })
  }
  const response = await fetch('/partner-api' + path, options)
  if (!response.ok) throw new Error('接入请求失败（' + response.status + '）')
  return response.json()
}

export function loadResources(entityCode, signal) {
  const path = entityCode == null ? '/embed-resources'
    : '/embed-resources?entityCode=' + encodeURIComponent(entityCode)
  return partnerApi(path, undefined, signal)
}

// 查询已有表单记录允许的打开方式，由页面按返回的 modes 展示操作。
export const loadEntryModes = (entityCode, recordId) =>
  partnerApi('/embed-record-entry-options', { entityCode, recordId })

export function openFlow(container, intent, onError) {
  const pending = new AbortController()
  let widget

  async function close() {
    // 签发未完成时取消请求，已经挂载时通过 SDK 注销会话并移除 iframe。
    pending.abort()
    const closing = widget
    widget = undefined
    await closing?.destroy()
  }

  // Java 后端为当前登录用户签发入口，SDK 用响应中的四个字段加载 Flow iframe。
  partnerApi('/embed-launch', intent, pending.signal)
    .then(({ embedUrl, launchId, launchCode, channelId }) => {
      if (pending.signal.aborted) return
      // 同源 Java 接口已按 FLOW_EMBED_ORIGIN 校验 embedUrl。
      widget = FlowEmbed.mount({
        container, embedUrl, launchId, launchCode, channelId, targetOrigin: new URL(embedUrl).origin
      })
      widget.on('close.requested', () => { void close().catch(onError) })
    })
    .catch(error => { if (!pending.signal.aborted) onError(error) })

  return close
}

// 最短接入示例。业务页面也可以把 entities 渲染为选项。
export function openFirstList(container, entityCode, onError) {
  const pending = new AbortController()
  let close

  loadResources(entityCode, pending.signal)
    .then(({ entities }) => {
      if (pending.signal.aborted) return
      const entity = entities.find(item => item.lists.length > 0)
      if (!entity) throw new Error('当前查询范围内没有可嵌入的列表')
      // 省略 listKey 打开默认列表。指定列表或提供发布声明中的业务参数时，
      // 在下面的对象中加上 listKey 或 parameters，例如 parameters: { id: 'WO-1001' }。
      close = openFlow(container, { entityCode: entity.entityCode, mode: 'LIST' }, onError)
    })
    .catch(error => { if (!pending.signal.aborted) onError(error) })

  return async () => {
    // 页面退出时，目录查询和后续的签发、挂载都需要清理。
    pending.abort()
    await close?.()
  }
}`

export const react = `import { useEffect, useRef, useState } from 'react'
import { openFirstList } from './flow-embed.js'

export default function FlowList({ entityCode }) {
  const container = useRef(null)
  const [message, setMessage] = useState('')
  useEffect(() => {
    setMessage('')
    // 挂载后先查接入方后端的目录，再打开第一个列表。省略 entityCode 时查询全部实体。
    const close = openFirstList(container.current, entityCode,
      error => setMessage(error.message))
    // 组件卸载或实体编码变化时取消旧请求，避免旧入口挂载到当前页面。
    return () => { void close().catch(() => console.warn('Flow 注销未确认')) }
  }, [entityCode])

  return <>
    {message && <p role="alert">{message}</p>}
    <div ref={container} />
  </>
}`

export const vue = `<script setup>
import { ref, watch } from 'vue'
import { openFirstList } from './flow-embed.js'

const props = defineProps({ entityCode: String })
const container = ref(null)
const message = ref('')

// 等挂载容器就绪后查询目录，实体变化时重新选择对应列表。
watch([() => props.entityCode, container], ([entityCode, element], _, onCleanup) => {
  if (!element) return
  message.value = ''
  const close = openFirstList(element, entityCode,
    error => { message.value = error.message })
  // 监听失效时关闭旧入口，也会取消仍在等待的查询。
  onCleanup(() => { void close().catch(() => console.warn('Flow 注销未确认')) })
}, { flush: 'post' })
</script>

<template>
  <p v-if="message" role="alert">{{ message }}</p>
  <div ref="container" />
</template>`

export const vanilla = `<p id="embed-error" role="alert"></p>
<button id="close-flow" type="button">关闭</button>
<div id="flow-container"></div>

<script type="importmap">
{ "imports": { "@flow/embed-sdk": "/vendor/flow-embed-sdk/index.js" } }
</script>
<script type="module">
import { openFirstList } from './flow-embed.js'

const showError = error => {
  document.querySelector('#embed-error').textContent = error.message
}
const button = document.querySelector('#close-flow')
const container = document.querySelector('#flow-container')
// 用 undefined 查询全部实体，也可以传入已知的实体编码，例如 'ZDWREQ'。
const close = openFirstList(container, undefined, showError)
button.addEventListener('click', async () => {
  button.disabled = true
  try { await close() } catch { showError(new Error('Flow 注销未确认')) }
})
</script>`
