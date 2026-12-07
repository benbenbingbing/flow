# Flow

Flow 是一个面向企业内部业务的流程配置平台。它将实体建模、动态表单与列表、BPMN
流程、任务处理、权限控制和配置迁移放在同一套运行时中，适合承载审批类和流程驱动的
业务应用。

仓库包含前后端代码、数据库迁移、容器镜像、Helm Chart、CI 检查和生产运维基线。
环境相关的容量、网络、备份、密钥和可观测性配置仍需在部署时落实，不能只依赖默认值。

## 能力范围

- 实体定义、字段关系、状态、编码规则及动态业务表发布
- 表单、列表、联动规则、数据源和 UI 配置发布
- BPMN 流程设计、版本发布、节点配置和表单绑定
- 待办、审批、驳回、撤回、重提、加签、知会和流程进度
- 用户、角色、组织、用户组、菜单、权限码和数据范围
- 流程动作、异步执行、重试、死信、Outbox 和状态补偿
- 文件上传、访问控制和幂等重试，支持本地存储、S3 和 MinIO 对象存储
- 带签名的 `.wfpack` 配置导入、差异分析、发布与回滚
- 系统操作审计、健康检查、Prometheus 指标和部署告警规则

`biz-project` 提供了一组软件项目研发管理配置和少量跨实体扩展，用于验证平台在
真实业务流程中的组合能力。它不是平台内核的一部分。

## 技术基线

| 范围 | 当前实现 |
| --- | --- |
| 后端 | Spring Boot 3.5、Flowable 7.2、MyBatis-Plus、Flyway |
| 前端 | Vue 3、Vite 8、Element Plus、Pinia、bpmn-js |
| 数据库 | MySQL 8.4，字符集 `utf8mb4` |
| 文件存储 | 本地文件系统、S3 或 MinIO 对象存储 |
| 构建环境 | JDK 21、Maven 3.9、Node.js 22、npm |
| Java 兼容级别 | Maven 当前编译目标为 Java 17；CI 和容器统一使用 JDK/JRE 21 |
| 部署 | Docker Compose 单机部署；Helm/Kubernetes 多副本部署 |

后端是模块化单体，业务模块最终聚合为一个 `workflow-server` 进程。生产部署不会把
数据库迁移、初始化和运行时写入混在同一生命周期中。

```text
Browser
  |
  v
flow-web (Nginx, stateless)
  |
  v
flow-server (2+ replicas, runtime database identity)
  |                         \
  v                          v
MySQL                     S3-compatible storage
  ^
  |
migration job / schema worker (schema database identity)
```

数据库迁移由一次性 Job 执行；系统目录和初始管理员由独立 Bootstrap Job 初始化；
运行时 Pod 使用只具备 DML 权限的数据库账号；动态实体发布产生的 DDL 由
`schema-worker` 串行化处理。

## 仓库结构

```text
workflow-server/       后端 Maven reactor
  biz-modules/         后端业务模块及交付依赖
workflow-frontend/     前端 npm workspaces 根目录及唯一锁文件
  workflow-web/        PC/Embed Vue 产品应用
  workflow-mobile/     移动端 Vue 产品应用
  packages/            产品公共包、扩展 SDK 与 biz-* 业务包
  extensions/          扩展声明 manifests 与格式规范 schemas
  config/              前端交付业务模块选择
  scripts/             前端构建、开发监听与架构检查
  examples/            前端集成示例
start.sh               本地前后端统一启动入口
deploy/                Compose、Helm、k3s 验证配置和运维手册
docs/                  领域设计、数据库、测试和历史资料
.github/workflows/     CI 与生产发布流程
```

主要后端模块：

| 模块 | 职责 |
| --- | --- |
| `workflow-core` | 统一结果、异常、安全注解和无业务语义的基础能力 |
| `workflow-port` | 平台能力端口及共享边界模型 |
| `workflow-spi` | 自定义扩展 Provider 及扩展专用模型，单向依赖 workflow-port |
| `workflow-admin` | 认证、用户、角色、组织、菜单、权限和系统审计 |
| `workflow-storage` | 文件元数据、访问控制和存储策略 |
| `workflow-db-migrator` | Flyway、Flowable 建表迁移和 DDL 队列 Worker |
| `workflow-entity` | 实体、表单、列表、数据权限、发布和运行态数据 |
| `workflow-process` | 流程定义、部署、实例、任务、抄送和状态同步 |
| `biz-modules` | 聚合后端业务模块，为 `workflow-app` 选择交付的业务 Jar |
| `biz-modules/biz-project` | 软件项目研发管理配置和领域扩展 |
| `workflow-integration` | Outbox、受控 HTTP 调用和通知集成 |
| `workflow-migration` | 配置包、差异分析、环境映射和发布 |
| `workflow-devtools` | 仅用于测试和开发的辅助实现 |
| `workflow-app` | Spring Boot 入口和最终运行制品 |

后端业务代码放在 `workflow-server/biz-modules/` 的对应子模块内。新增业务时，在该目录的
`pom.xml` 中用 `<modules>` 登记源码模块，用 `<dependencies>` 选择随 `workflow-app`
打包的业务。业务子模块继承 `workflow-server-parent`，扩展实现通过现有 SPI 注册。

模块间共享能力应通过 `workflow-port` 暴露，自定义扩展实现 `workflow-spi` 中的 Provider，不能直接访问其他模块的内部 Mapper。
新数据库变更统一放在
`workflow-server/workflow-db-migrator/src/main/resources/db/migration/`。已经发布的迁移
文件不得修改或重排版本。

## 本地开发

### 前置条件

- JDK 21
- Maven 3.9+
- Node.js 22.12+ 和 npm 10+
- Docker（使用脚本自动启动本地 MySQL 时需要）
- MySQL 8.4（也可使用已有实例）

后端需要两个不同的数据库身份：

- 运行账号：只授予业务库的 `SELECT`、`INSERT`、`UPDATE`、`DELETE`
- 结构账号：供 Flyway、Flowable 初始化和实体发布使用，具备所需 DDL 权限

授权逻辑可参考
[`deploy/mysql-init/10-database-users.sh`](deploy/mysql-init/10-database-users.sh)。
复制环境变量模板后，必须替换其中的示例密码和密钥：

```bash
cp .env.example .env
```

推荐使用根目录脚本启动。默认情况下，当 `DB_HOST` 为 `localhost` 时，脚本会通过
Compose 启动 MySQL、重放数据库授权、构建前后端、执行独立迁移器，并依次启动
schema worker、后端、共享包 watch、PC Vite 和移动端 Vite：

```bash
./start.sh
./start.sh restart
./start.sh status
```

后端和 schema worker 从 `workflow-server/.runtime/` 中每次启动的独立 JAR 副本运行，
后续 Maven 构建不会覆盖正在运行的包。已有构建且不涉及数据库迁移时，可以只重启后端：

```bash
./start.sh restart-backend
```

该命令使用最近一次后端构建，不重新构建、不执行迁移，也不重启前端或 schema worker。
涉及数据库结构变化时仍使用完整的 `./start.sh restart`。所有应用停止后可以清理 `.runtime/`。

停止应用进程：

```bash
./start.sh stop
# pause 是 stop 的别名，保留数据库数据
./start.sh pause
```

使用已有 MySQL 时，在 `.env` 中设置连接和账号，并配置：

```text
START_LOCAL_MYSQL=false
```

也可以将所有组件运行在容器中：

```bash
docker compose --env-file .env up -d --build --wait
docker compose --env-file .env ps
```

两种启动方式会占用相同的默认端口，不要同时运行。默认访问地址：

- PC：`http://localhost:3000`
- 移动端 H5：`http://localhost:3001/m/`（Compose 同域部署为 `http://localhost:3000/m/`）
- 后端 API：`http://localhost:8080/api`
- 存活检查：`http://localhost:8080/livez`
- 就绪检查：`http://localhost:8080/healthz`
- 管理与指标端口：`http://localhost:9090`

手工运行 Vite 时，`/api` 默认代理到 `http://localhost:8080`。`start.sh` 会根据
`SERVER_PORT` 自动设置代理目标；需要代理到其他地址时可显式设置
`VITE_API_PROXY_TARGET`。

`WEB_PORT`、`MOBILE_PORT` 分别控制两端端口。真机调试在 `.env` 中设置
`FLOW_DEV_HOST=开发机局域网IP`，重启后用手机访问该 IP 的移动端端口；脚本会将
PC 和移动端的实际 Origin 加入开发环境 CORS 白名单。两端请求均使用相对 `/api`。

前端采用 `workflow-frontend/` 下的 npm workspaces 和唯一锁文件。仓库根目录不执行 npm 安装；
`start.sh` 自动进入前端工作区安装依赖并
构建产品公共包、扩展 SDK、业务包、PC（含 Embed）和移动端。
共享包源码修改由 watch 重建。移动端的组件位置、扩展注册与限制见
[`workflow-mobile/README.md`](workflow-frontend/workflow-mobile/README.md)。业务实现与声明统一位于 `workflow-frontend/custom/biz-*` 的 `src/extensions/`，按类型和注册名聚合。
产品扩展契约、宿主接口、产品清单及 Schema 由 `packages/workflow-extensions` 统一维护。前端命令入口见
[前端工作区](workflow-frontend/README.md)，模块选择、SDK 宿主能力和依赖边界见
[前端业务模块开发](docs/frontend-business-modules.md)。

`start.sh` 只管理本地应用进程，不参与 CI，也不是生产部署入口。它会核对 PID 对应
的进程命令，发现端口属于其他程序时会中止启动并报错，不会直接终止无关进程。

### 初始管理员

系统不存在可用于生产的默认密码。新库中的 `admin` 账号初始处于禁用状态，必须通过
`WORKFLOW_BOOTSTRAP_ADMIN_PASSWORD` 激活。密码长度为 14 到 72 个字符，且至少包含
大写字母、小写字母和数字；不能包含 `admin`、`password` 或模板占位词。

Helm 部署从外部 Secret 的 `bootstrap-admin-password` 键读取该值。Bootstrap 只负责
首次激活，不会覆盖已经修改过的管理员密码。

### 可选 Nacos 服务注册

默认 `NACOS_DISCOVERY_ENABLED=false`，独立部署无需运行 Nacos。有服务注册需求时，
在 `.env` 中设置后重新构建、启动后端：

```dotenv
NACOS_DISCOVERY_ENABLED=true
NACOS_SERVER_ADDR=nacos.example.internal:8848
NACOS_NAMESPACE=your-namespace-id
NACOS_GROUP=DEFAULT_GROUP
NACOS_CLUSTER_NAME=DEFAULT
NACOS_USERNAME=your-nacos-user
NACOS_PASSWORD=your-nacos-password
```

默认服务名为 `workflow-server`，在 Web 端口就绪后注册，停机时注销。
`NACOS_NAMESPACE` 使用命名空间 **ID**；空值使用 public。当前依赖按
[官方版本对应关系](https://sca.aliyun.com/docs/2025.x/overview/version-explain/)
选用 Spring Cloud / Alibaba 2025.0 版本线；public 命名空间需使用 Nacos Server 3.x，
参见[官方接入说明](https://sca.aliyun.com/docs/2025.x/user-guide/nacos/quick-start/)。
仅 `workflow-server` 加入服务列表，迁移器、bootstrap 和 schema worker 不注册。
接入现有外部 Nacos，不会自动启动注册中心或加载远程业务配置。

`start.sh` 会导出 `.env` 中的参数；直接运行 JAR 时需将变量导出到进程环境。
Compose 的 `server` 已透传相同参数，启用后需重新创建容器。容器中的
`NACOS_SERVER_ADDR` 应使用容器可达的服务地址，不能用指向容器自身的 `127.0.0.1`。
客户端需能访问 Nacos 主端口及 gRPC 端口（默认分别为 8848、9848；gRPC 端口为
主端口加 1000），参见[Nacos 端口说明](https://nacos.io/en/docs/latest/manual/admin/deployment/deployment-overview/)。

可选参数：

| 环境变量 | 默认值与用途 |
| --- | --- |
| `NACOS_SERVICE_NAME` | 应用名称，默认 `workflow-server`，供消费者按服务名发现实例 |
| `NACOS_REGISTER_ENABLED` | `true`；设为 `false` 时只发现其他服务，不注册自身 |
| `NACOS_DISCOVERY_IP` | 自动选择网卡地址；多网卡或跨容器网络时填写消费者可达的 IP |
| `NACOS_DISCOVERY_PORT` | `-1`，使用实际 Web 端口；经过端口映射时可覆盖为消费者访问端口 |

消费者须使用相同 namespace/group，并能访问登记的 IP 和端口；注册中心不会代理业务流量。
启用后注册失败将阻止服务启动，可在日志中检查 `nacos registry`，并在 Nacos 对应
namespace/group 下确认实例地址。关闭 `NACOS_DISCOVERY_ENABLED` 可恢复独立运行。
Helm 参数和网络策略见[生产部署说明](deploy/README.md#optional-nacos-service-registration)。

### MinIO 文件存储

应用支持独立的 `minio` 存储策略。使用 `start.sh` 启动时，在 `.env` 中配置以下变量；
直接启动 Java 进程时，将它们注入进程环境：

```dotenv
FILE_STORAGE_TYPE=minio
FILE_STORAGE_MINIO_ENDPOINT=http://localhost:9000
FILE_STORAGE_MINIO_REGION=us-east-1
FILE_STORAGE_MINIO_BUCKET=flow-files
FILE_STORAGE_MINIO_KEY_PREFIX=flow/prod
FILE_STORAGE_MINIO_READABLE_BUCKETS=shared-files,archive-files
FILE_STORAGE_MINIO_ACCESS_KEY=replace-with-a-minio-access-key
FILE_STORAGE_MINIO_SECRET_KEY=replace-with-a-minio-secret-key
FILE_STORAGE_MINIO_ACCESS_URL=
```

- `ENDPOINT` 是 MinIO 对象 API 的 HTTP(S) 根地址，通常使用 9000 端口；不要填写
  9001 控制台地址，也不要追加桶名。容器内应使用应用可达的 MinIO 服务地址。
- 先创建 `BUCKET` 指定的桶，并为应用账号授予该桶所需的对象读取、写入和删除权限。
  应用不会自动创建桶或改变桶的访问策略。区域须与 MinIO 服务端配置一致。
- 策略复用现有 AWS S3 SDK，固定采用路径式寻址（`endpoint/bucket/key`），
  无需配置桶子域名。MinIO 使用 S3 兼容协议，参见
  [MinIO 架构说明](https://min.io/resources/docs/CPG-MinIO-reference-architecture.pdf)和
  [AWS SDK 路径式寻址说明](https://docs.aws.amazon.com/sdk-for-java/latest/developer-guide/examples-s3.html)。
- `ACCESS_URL` 可留空，此时后端保存稳定的 `s3://bucket/key` 存储定位符；上传接口仅返回
  `fileId`、`originalName` 和 `size`。浏览器通过 `/api/file/preview?fileId=...` 或
  `/api/file/download?fileId=...` 访问文件，继续执行文件归属鉴权。需要自定义访问前缀时，填写包含桶路径或
  对应代理路径的完整前缀；设置前缀不会自动开放桶权限。
- 旧的 `s3` 策略仍可连接 MinIO。切换为 `minio` 时保留相同的 endpoint、bucket 和
  access-url，即可继续使用原有文件标识；同时保留 key-prefix 和 readable-buckets，
  以维持相同的读写范围。更换默认桶后，可将旧桶加入 readable-buckets 继续下载；
  更换 access-url 则需要另行处理使用原访问地址的历史文件标识。

### 对象存储目录与跨桶下载

S3 和 MinIO 均支持独立配置上传目录与下载范围：

| 用途 | S3 环境变量 | MinIO 环境变量 |
| --- | --- | --- |
| 上传及删除的桶内目录 | `FILE_STORAGE_S3_KEY_PREFIX` | `FILE_STORAGE_MINIO_KEY_PREFIX` |
| 额外允许下载的桶，逗号分隔 | `FILE_STORAGE_S3_READABLE_BUCKETS` | `FILE_STORAGE_MINIO_READABLE_BUCKETS` |

以默认桶 `flow-files`、`KEY_PREFIX=flow/prod`、`READABLE_BUCKETS=shared-files,archive-files`
为例，后端上传产生 `s3://flow-files/flow/prod/年/月/日/UUID.ext` 存储定位符；目录首尾的 `/` 会统一处理。
`KEY_PREFIX` 留空时维持原有桶根行为，不需要预先创建目录。

- **下载**：默认桶任意目录均可读，例如 `s3://flow-files/legacy/report.pdf`；也可使用
  `s3://archive-files/other-project/report.pdf` 下载已配置可读桶的对象。
  输入使用完整 key，不会自动补上上传目录。额外桶名必须精确列出，不接受通配符或 URL。
- **上传、删除**：仅允许默认桶的 `flow/prod/` 内对象，额外可读桶不开放上传、删除。
  启用或更换目录不会移动历史文件，历史目录内的文件仍可下载，删除则受当前目录限制。
- **连接与权限**：跨桶下载复用当前 endpoint、region 和凭证；对象存储端还须授予目标对象
  的读取权限。不能通过文件地址切换到其他 endpoint，也不解析任意 HTTP 地址。
- **自定义访问地址**：`ACCESS_URL` 仍表示默认桶根的访问地址，上传目录已经包含在完整 key 中，
  不应在 `ACCESS_URL` 中再次追加。其他桶统一使用 `s3://bucket/key`，避免桶映射歧义。
- **文件归属**：`/api/file/preview?fileId=...` 继续校验文件登记与所有者/管理员权限。
  可读桶配置不会自动登记其他系统的文件；业务端调用 `FileStorageProvider.open(...)`
  读取外部对象时也须自行完成业务授权。

Helm 对应设置为 `storage.keyPrefix` 和 `storage.readableBuckets`；Compose 可直接使用上述
S3 环境变量。两个配置默认均为空，兼容原有部署。

所有 profile（包括 `production`）都按 `FILE_STORAGE_TYPE`（即 `file.storage.type`）
选择存储方式，支持 `local`、`s3`、`minio` 及已注册的业务扩展策略，应用默认使用 `local`。
部署者自行配置所选存储的目录或连接参数，生产启动不再限制存储类型。
现有生产部署模板默认使用 `s3`；启用 MinIO 时，向应用容器注入上述环境变量。

## 构建与验证

后端完整验证：

```bash
cd workflow-server
mvn verify
```

前端完整验证：

```bash
cd workflow-frontend
npm ci
npm run build
npm run test:packages
npm run test:mobile
npm run test:e2e --workspace workflow-mobile
npm run test:web
```

以上命令从仓库根目录进入前端工作区；后续部署命令回到仓库根目录执行。
真实环境验收使用单独的环境变量，不会从本地文件读取业务对象标识。在 `workflow-frontend/` 执行
`npm run test:acceptance:real --workspace workflow-web` 前，除 `TEST_USERNAME`、`TEST_PASSWORD` 和
`WORKFLOW_WEB_BASE` 外，还必须提供已发布且可访问的
`VISUAL_ENTITY_ID`、`VISUAL_ENTITY_CODE`、`VISUAL_PROCESS_ID`、`VISUAL_FORM_ID` 和
`VISUAL_LIST_CONFIG_ID`。可选的 `VISUAL_LIST_KEY`、`VISUAL_ENTITY_NAME`、
`VISUAL_PROCESS_NAME`、`VISUAL_PROJECT_NAME` 只影响验收页面的预期文案。
验收账户和这些资源标识应由受控的 CI Secret 或测试环境注入，不能写入源码、日志或
验收产物。

部署清单验证：

```bash
./deploy/scripts/validate-manifests.sh
```

该脚本会检查生产和本地 Helm 渲染结果、Kubernetes Schema 以及生产 Compose 配置，
需要本机安装 Helm 和 Docker。GitHub Actions 还会执行依赖审计、镜像构建、Trivy
高危漏洞门禁并生成 CycloneDX SBOM。

## 生产部署

多 Pod 环境使用 [`deploy/helm/flow`](deploy/helm/flow)。生产值文件至少需要完成以下
配置：

- 使用镜像 digest，而不是可变标签
- 通过外部 Secret 提供数据库、JWT、配置包签名、管理员和对象存储凭据
- 分离运行数据库账号和结构数据库账号
- 使用持久化的 S3 兼容对象存储；多 Pod 不支持本地文件系统
- 配置真实的 Ingress 域名、TLS、CORS 来源和可信代理
- 按实际依赖网络填写 NetworkPolicy CIDR
- 根据数据库连接上限校准副本数和连接池
- 接入 ServiceMonitor、PrometheusRule、日志、告警和备份恢复流程

部署前先阅读：

- [生产部署说明](deploy/README.md)
- [发布与回滚](deploy/runbooks/deployment.md)
- [备份与恢复](deploy/runbooks/backup-restore.md)
- [容量与故障恢复](deploy/runbooks/capacity-resilience.md)
- [事件响应](deploy/runbooks/incident-response.md)

典型发布命令：

```bash
helm upgrade --install flow deploy/helm/flow \
  --namespace flow --create-namespace \
  --values values.production.yaml \
  --atomic --wait --timeout 15m

helm test flow --namespace flow
```

数据库迁移是前向操作。Helm 回滚只能回滚工作负载，不能撤销已经执行的数据库变更；
发布前必须确认备份可恢复，并保证新迁移对上一版本应用的回滚窗口兼容。

单机环境可使用 [`deploy/compose.prod.yml`](deploy/compose.prod.yml)，但它不提供
Kubernetes 的多副本、PodDisruptionBudget、HPA 和 NetworkPolicy 能力，不能作为多
Pod 生产拓扑的等价替代。

## CI/CD

每次 push 和 Pull Request 都会执行：

1. 后端 `mvn verify`
2. 前端依赖审计、完整测试和生产构建
3. Helm、Kubernetes 和 Compose 清单校验
4. server/web 镜像构建与高危漏洞扫描
5. CycloneDX SBOM 生成

生产部署可以在 Actions 中手动触发。仓库变量 `PRODUCTION_DEPLOY_ENABLED` 设置为
`true` 后，`main` 分支 CI 成功时也会自动部署。工作流构建并推送不可变镜像，再通过
SSH 在目标集群执行 Helm 发布、Rollout 检查和 Helm smoke test。

部署前必须配置 `DEPLOY_HOST`、`DEPLOY_USER`、`DEPLOY_SSH_KEY` 和
`DEPLOY_KNOWN_HOSTS` 密钥；`DEPLOY_PORT` 可选，默认使用 `22`。
`DEPLOY_KNOWN_HOSTS` 必须保存预先核验的目标主机公钥记录，工作流不会在运行时信任
临时扫描到的主机密钥。部署路径、命名空间和 Helm release 可分别通过
`DEPLOY_PATH`、`K8S_NAMESPACE` 和 `HELM_RELEASE` 变量调整。审批规则由 GitHub
Environment `阿里云flow` 管理。

## 安全约束

- 不提供 `admin/admin` 或其他公开默认凭据
- JWT、数据库密码、配置包签名密钥和对象存储密钥不得提交到仓库
- 生产 CORS 不允许通配来源
- 只有明确标注访问策略的 API 才能通过架构测试
- 外部 HTTP 调用受协议、主机、私网地址、超时和响应大小限制
- 运行时不开放任意脚本执行接口
- 富文本、BPMN 可执行内容、动态 SQL 标识符和文件访问均在服务端校验
- 多副本任务通过数据库租约、幂等键或唯一约束协调，不能依赖进程内锁

安全漏洞的报告范围、私密联络方式和披露要求见
[安全策略](.github/SECURITY.md)。不要在公开 Issue 中提交漏洞细节或验证代码。

## 相关文档

- [前端工作区](workflow-frontend/README.md)
- [文档目录与历史路径对应](docs/README.md)
- [Embed 集成 OpenAPI 契约](docs/api/embed-v1.yaml)
- [Embed 外部接口兼容与发布策略](docs/api/compatibility-policy.md)
- [Embed 集成客户端故障处理](deploy/runbooks/open-api-client-incident.md)
- [集成应用凭据轮换](deploy/runbooks/integration-secret-rotation.md)
- [管理与审计模块](workflow-server/workflow-admin/README.md)
- [实体模块](workflow-server/workflow-entity/README.md)
- [流程模块](workflow-server/workflow-process/README.md)
- [软件项目研发管理配置](workflow-server/biz-modules/biz-project/README.md)

`docs/` 中同时存在当前设计资料和历史验收记录；`docs/archive/` 明确为历史实现。
涉及启动、迁移和生产运维时，以代码、Helm Chart、`deploy/runbooks/` 和 CI 配置为准。
