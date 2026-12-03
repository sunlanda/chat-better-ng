# ChatBetter · 私有化 RAG 智能客服

[![CI](https://github.com/sunlanda/chat-better-ng/actions/workflows/ci.yml/badge.svg)](https://github.com/sunlanda/chat-better-ng/actions/workflows/ci.yml)

一个可以直接私有化部署的在线智能客服系统：管理后台批量上传 PDF / Word / TXT / Markdown，自动做知识抽取、分类、章节总结与向量化；访客侧只需在网站引入一段 JavaScript，就能在右下角获得一个带引用来源的 AI 客服。

前端管理后台使用 **AngularJS 1.8**，后端使用 **Java 17 + Spring Boot 3.3**，向量检索使用 **PostgreSQL + pgvector**，文件存储使用 **S3 兼容对象存储**（默认是 [Silo](https://github.com/pgsty/silo)，一个仍在维护的 MinIO 兼容分支；代码使用 MinIO Java SDK，可无缝切到 AWS S3 / Cloudflare R2 / 自建 MinIO），本地大模型通过 **Ollama** 提供 OpenAI 兼容接口。默认模型为轻量级的 `qwen2.5:1.5b-instruct` + `bge-m3`。

> 这是一个可运行的参考实现（deployable MVP），不是开箱即用的商业 SaaS。上生产前请完成 [安全清单](docs/security.md) 中的加固项。

## 界面预览

| 管理后台登录 | 知识库概览 |
| --- | --- |
| ![登录页](docs/assets/admin-login.png) | ![概览](docs/assets/admin-dashboard.png) |

![网站右下角挂件](docs/assets/widget-chat.png)

> 截图来自本仓库实际启动的 H2 演示实例；生产环境使用 PostgreSQL + S3 兼容存储 + Ollama。

---

## 目录

- [功能](#功能)
- [一键启动](#一键启动)
- [第一次使用](#第一次使用)
- [嵌入到你的网站](#嵌入到你的网站)
- [技术选型：为什么不是只用 ChromaDB](#技术选型为什么不是只用-chromadb)
- [架构](#架构)
- [目录结构](#目录结构)
- [配置](#配置)
- [本地开发](#本地开发)
- [API 与文档](#api-与文档)
- [测试](#测试)
- [安全与生产化](#安全与生产化)
- [已知限制](#已知限制)
- [License](#license)

---

## 功能

### 管理后台（`/admin/`）

- 租户管理员登录（JWT），数据按租户隔离。
- 批量上传 PDF / DOC / DOCX / TXT / MD，单文件 30 MB，单批 20 个。
- 异步批量学习：文本抽取 → 章节识别 → 文档分类 → 章节摘要 → 切片 → 向量化。
- 文档列表、搜索、状态筛选、分页、章节详情、重新学习、删除。
- 学习任务进度轮询，逐文档错误信息。
- 调试台：带 SSE 流式输出的真实问答测试，展示引用来源。
- 嵌入设置：标题、欢迎语、主题色、挂件位置、允许接入的网站域名、公开 Key 轮换、一键复制嵌入代码。
- 平台级租户开通接口（可选，`PLATFORM_ADMIN_KEY` 保护）。

### 访客挂件（`/embed/chat.js`）

- 无框架、无依赖、单文件，约 100 KB，支持所有现代浏览器。
- Shadow DOM 隔离宿主页面 CSS；右下角气泡 / 移动端全屏面板。
- 流式 SSE 回答，支持停止生成、清空会话、失败重试。
- 显示「参考来源」并支持展开片段。
- 会话和访客 ID 本地持久化；同一个脚本重复引入不会重复挂载。

### 后端

- Spring Boot 3.3 / Java 17 / Spring Security / Spring Data JPA。
- PostgreSQL 16 + pgvector（HNSW + pg_trgm 混合检索）。
- S3 兼容对象存储（默认 Silo / MinIO-compatible），可切换本地文件存储用于开发，也可换成 AWS S3 / Cloudflare R2。
- Hibernate `@TenantId` 多租户判别 + 所有原生 SQL 显式 `tenant_id` 条件。
- SSE 心跳、断线检测、token 流式转发、异步任务线程池。
- Ollama / vLLM / LM Studio / OpenAI 兼容接口；AI 不可用时降级为抽取式回答。
- Flyway 数据库迁移、Actuator 健康检查、Prometheus 指标、Docker Compose 一键启动。

---

## 一键启动

### 前置条件

- Docker Engine / Docker Desktop（Compose v2）
- 建议 8 GB 以上内存、10 GB 以上磁盘（首次会下载模型）
- 端口：`8080`（应用）、`9000/9001`（对象存储）、`11434`（Ollama，可选暴露）

### Windows

推荐直接运行包装脚本（不会修改系统执行策略）：

```powershell
cd E:\hub\chat-better-ng
.\start.cmd
```

`start.cmd` 会为当前进程使用 `-ExecutionPolicy Bypass` 启动 `start.ps1`。

如果直接运行 `.\start.ps1` 提示“禁止运行脚本”，可以临时放开当前 PowerShell 窗口：

```powershell
Set-ExecutionPolicy -Scope Process -ExecutionPolicy Bypass
.\start.ps1
```

或者一次性执行：

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File .\start.ps1
```

也可以永久允许当前用户运行本地脚本（更常用的安全设置）：

```powershell
Set-ExecutionPolicy -Scope CurrentUser -ExecutionPolicy RemoteSigned
Unblock-File .\start.ps1
```

如果公司组策略把 `MachinePolicy` / `UserPolicy` 设为 `Restricted` 或 `AllSigned`，上述 `Bypass` 也可能被拒绝；此时直接手动执行：

```powershell
Copy-Item .env.example .env
notepad .env
docker compose up -d --build
docker compose logs -f ollama-init
```

> 需要先安装并启动 Docker Desktop。当前这台机器上 `docker` 命令还不可用，绕过脚本策略后会看到 Docker 缺失的提示。

### Linux / macOS

```bash
cd chat-better-ng
chmod +x start.sh
./start.sh
```

脚本会自动从 `.env.example` 生成 `.env`，为数据库 / 对象存储 / JWT 生成随机密钥，然后执行：

```bash
docker compose up -d --build
```

也可以手动操作：

```bash
cp .env.example .env
# 编辑 .env，至少修改 DB_PASSWORD、MINIO_ROOT_PASSWORD、JWT_SECRET
docker compose up -d --build
```

启动后：

| 入口 | 地址 |
| --- | --- |
| 管理后台 | <http://localhost:8080/admin/> |
| 挂件演示 | <http://localhost:8080/embed/demo.html> |
| 健康检查 | <http://localhost:8080/actuator/health> |
| 对象存储控制台 | <http://localhost:9001> |

默认演示账号（可在 `.env` 中修改，首次启动时生效）：

```text
租户 Slug: demo
邮箱:      admin@demo.local
密码:      ChangeMe123!
```

> 强烈建议在第一次启动前修改 `SEED_ADMIN_PASSWORD`；如果已经启动过，请通过登录后的改密接口或重建数据卷来更换。详见 [安全文档](docs/security.md)。

### 等待模型

`ollama-init` 会拉取 `qwen2.5:1.5b-instruct` 和 `bge-m3`。首次启动可能需要几分钟到几十分钟，取决于网络：

```bash
docker compose logs -f ollama-init
# 看到 "Models ready." 后再开始上传/学习文档
```

在模型就绪前上传文档也可以，但向量会为空，只能走词法兜底；等模型就绪后重新点「批量学习」即可。

### 停止 / 清理

```bash
docker compose down          # 停止容器，保留数据
docker compose down -v       # 停止并删除数据库、对象存储、模型卷（不可恢复）
```

> **2026 镜像说明**：MinIO 已撤下官方社区镜像，本项目 Compose 默认使用 [Silo](https://github.com/pgsty/silo)（MinIO 的兼容分支，同样的 S3 API、环境变量、端口和控制台）。代码仍使用 MinIO Java SDK，因此可以不改代码切换到任意 S3 兼容服务：设置 `MINIO_ENDPOINT`、`MINIO_ACCESS_KEY`、`MINIO_SECRET_KEY`、`MINIO_BUCKET` 即可。

---

## 第一次使用

1. 打开 <http://localhost:8080/admin/>，用演示账号登录。
2. 进入「知识库」，拖入几份产品手册 / FAQ / 售后政策（PDF、Word、TXT、MD 均可）。
3. 勾选文档，点击「批量学习」；等待任务状态变为「已完成」。
4. 打开「调试台」，问一个文档里有的问题，确认回答和引用来源。
5. 打开「嵌入设置」，填写允许接入的网站域名，复制嵌入代码。
6. 把代码贴到你的网站，打开右下角气泡测试。

默认演示租户的 `allowedOrigins` 是 `["*"]`，方便本地演示；生产环境请改为具体域名，例如：

```text
https://www.example.com
https://app.example.com
```

---

## 嵌入到你的网站

在目标网站的 `</body>` 前加入：

```html
<script
  src="http://localhost:8080/embed/chat.js"
  data-key="pk_demo_local_dev"
  data-api="http://localhost:8080"
  defer></script>
```

- `data-key`：管理后台「嵌入设置」里的公开 Key，必填。
- `data-api`：后端地址，可省略（默认取脚本 URL 的 origin）。
- 脚本只负责挂载 UI 和调用公开 API，不会阻塞宿主页面。
- 生产环境请把 `http://localhost:8080` 换成 HTTPS 域名，并在 `allowedOrigins` 中配置该域名。

公开 Key 不是秘密，但必须配合来源域名白名单、限流和后端多租户校验一起使用。Key 泄露后可在后台「轮换公开 Key」，旧 Key 立即失效。

更完整的挂件说明见 [docs/widget.md](docs/widget.md)。

---

## 技术选型：为什么不是只用 ChromaDB

**结论：ChromaDB 对「单租户、只做向量检索的 Demo」够用；但对本项目的多租户 SaaS 形态不够作为唯一数据库。本项目选择 PostgreSQL + pgvector 作为主存储，S3 兼容对象存储存原始文件。**

原因：

1. **Chroma 不是业务数据库。** 租户、用户、文档、章节、切片、学习任务、会话、消息都需要事务和关联查询；把元数据放 PostgreSQL、向量放 Chroma，会引入双写一致性和两份备份。
2. **多租户不能只靠 metadata filter。** Chroma 的 `where` 过滤是查询条件，不是权限边界；一旦某条查询漏写租户条件就会串数据。本项目在 Hibernate `@TenantId` 和原生 SQL 两层强制租户条件。
3. **一键私有化。** 一个 PostgreSQL 容器同时承担关系数据、向量索引和全文/模糊检索；少一个需要单独备份、升级、监控的组件。
4. **规模。** 对几十万到几百万切片，pgvector + HNSW 足够；Chroma 在更大规模或需要独立扩缩容时才有明显优势。
5. **运维。** PostgreSQL 的 PITR、监控、连接池、SQL 审计更成熟；S3 兼容对象存储单独负责文件，职责清晰。

如果你已经有 Chroma 集群，建议把 Chroma 只作为向量索引，PostgreSQL 作为系统记录（system of record），并实现 `VectorStore` 抽象做双写/补偿；本项目没有引入这条复杂路径。详见 [Chroma vs pgvector](docs/chroma-vs-pgvector.md)。

---

## 架构

```mermaid
flowchart LR
  subgraph Browser
    A[AngularJS 管理后台]
    W[chat.js 访客挂件]
  end

  subgraph SpringBoot[Spring Boot]
    API[Admin API / JWT]
    PUB[Public API / Public Key]
    ING[异步学习管线]
    RAG[混合检索 + RAG]
    SSE[SSE 流式输出]
  end

  subgraph Data
    PG[(PostgreSQL + pgvector)]
    MINIO[(S3 / Silo)]
  end

  OLLAMA[Ollama<br/>qwen2.5:1.5b + bge-m3]

  A --> API --> PG
  A -->|multipart| API --> MINIO
  API --> ING --> MINIO
  ING --> OLLAMA
  ING --> PG
  W --> PUB --> RAG --> PG
  RAG --> OLLAMA
  RAG --> SSE --> W
```

### 学习流程

```text
上传文件 → S3 兼容对象存储（Silo / MinIO）
        → 异步任务队列
        → PDFBox / Apache POI 文本抽取
        → 章节识别 + 文档分类 + 章节摘要（LLM，失败时启发式兜底）
        → 900 字左右重叠切片
        → bge-m3 批量向量化
        → PostgreSQL: document_chapters / knowledge_chunks(vector)
        → 文档状态 READY
```

### 问答流程

```text
访客提问
  → 公开 Key 解析租户 + 来源域名校验 + 限流
  → 读取/创建会话，写入用户消息
  → query embedding（失败则跳过）
  → pgvector 余弦相似度 Top-N + pg_trgm 词法 Top-N
  → RRF 融合、截断、构造带编号的参考资料
  → SSE: meta / sources
  → LLM 流式生成，逐 token 推送 delta
  → 持久化助手消息
  → SSE: done
```

更细的设计见 [架构文档](docs/architecture.md) 和 [RAG 管线](docs/rag-pipeline.md)。

---

## 目录结构

```text
chat-better-ng/
├── client/
│   ├── admin/                 # AngularJS 1.8 管理后台（无构建步骤）
│   │   ├── index.html
│   │   ├── css/styles.css
│   │   ├── js/
│   │   └── vendor/            # 本地 AngularJS，离线可用
│   └── widget/                # 访客挂件
│       ├── chat.js
│       ├── demo.html
│       └── README.md
├── server/
│   ├── pom.xml
│   ├── mvnw / mvnw.cmd
│   ├── src/main/java/com/chatbetter/
│   ├── src/test/java/com/chatbetter/   # 82 unit/integration tests
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   └── db/migration/V1__init.sql
│   └── Dockerfile
├── docs/
│   ├── assets/                 # README screenshots
│   ├── api.md
│   ├── architecture.md
│   ├── rag-pipeline.md
│   ├── multi-tenancy.md
│   ├── chroma-vs-pgvector.md
│   ├── deployment.md
│   ├── security.md
│   ├── operations.md
│   ├── widget.md
│   └── faq.md
├── .github/workflows/ci.yml    # tests + PostgreSQL integration + JS checks
├── docker-compose.yml
├── docker-compose.dev.yml      # host-run server against Docker dependencies
├── .env.example
├── dev.ps1                     # host-run preview with Docker dependencies
├── start.cmd
├── start.ps1
├── start.sh
└── README.md
```

Maven 在 `process-resources` 阶段把 `client/admin` 和 `client/widget/chat.js` 打进 Spring Boot jar，因此生产环境只有一个 Java 进程；开发时修改前端后执行一次 `mvn process-resources` 或重启应用即可。

---

## 配置

所有配置都可以通过环境变量覆盖，完整示例见 `.env.example` 和 `server/src/main/resources/application.yml`。

| 变量 | 默认值 | 说明 |
| --- | --- | --- |
| `DB_URL` | `jdbc:postgresql://localhost:5432/chatbetter` | PostgreSQL JDBC URL |
| `DB_USER` / `DB_PASSWORD` | `chatbetter` | 数据库账号 |
| `MINIO_ENDPOINT` | `http://localhost:9000` | S3/Silo/MinIO endpoint |
| `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY` | `minioadmin` | S3 访问密钥 |
| `MINIO_BUCKET` | `chatbetter` | 自动创建 |
| `STORAGE_TYPE` | `minio` | `minio`（任意 S3 兼容实现）或 `local`（开发用） |
| `JWT_SECRET` | 开发默认值 | 至少 32 字节，生产必须换 |
| `JWT_TTL` | `PT12H` | 管理端 token 有效期 |
| `AI_ENABLED` | `true` | 关闭后使用词法检索 + 抽取式回答 |
| `AI_BASE_URL` | `http://localhost:11434/v1` | OpenAI 兼容 endpoint |
| `AI_CHAT_MODEL` | `qwen2.5:1.5b-instruct` | 生成模型 |
| `AI_EMBEDDING_MODEL` | `bge-m3` | 向量模型 |
| `AI_EMBEDDING_DIMENSION` | `1024` | 必须与 pgvector 列维度一致 |
| `AI_SUMMARY_ENABLED` | `true` | 是否用 LLM 做分类/摘要 |
| `RAG_TOP_K` | `6` | 最终注入的切片数 |
| `RAG_CHUNK_SIZE` / `RAG_CHUNK_OVERLAP` | `900` / `120` | 切片参数 |
| `EMBED_ORIGIN_ENFORCEMENT` | `true` | 是否强制来源域名白名单 |
| `RATE_LIMIT_CHAT_PER_MINUTE` / `_BURST` | `30` / `8` | 公开问答限流 |
| `SEED_DEMO_DATA` | `true` | 生产干净安装时设为 `false` |
| `SEED_*` | demo | 演示租户与管理员 |
| `PLATFORM_ADMIN_KEY` | 空 | 空则关闭平台租户开通接口 |

### 切换模型 / 维度

`knowledge_chunks.embedding` 在 Flyway 里写死为 `vector(1024)`。如果要换维度（例如 768 的 `nomic-embed-text`），需要新增迁移：

```sql
ALTER TABLE knowledge_chunks ADD COLUMN embedding_new vector(768);
-- 重新学习所有文档后再删除旧列/索引并改名
```

同时修改 `AI_EMBEDDING_DIMENSION`，并重新学习全部知识库。不要只改配置不改表，否则写入向量会失败。

---

## 本地开发

### 一条命令本地预览（推荐）

如果 Docker Hub 无法访问，或你只想在本机调试后端，可以用宿主机的 Java 进程 + Docker 里的依赖服务：

```powershell
cd E:\hub\chat-better-ng
.\dev.ps1
```

`dev.ps1` 会启动 `db`、`minio`、`ollama`，把 `.env` 加载进当前进程，自动映射 `MINIO_ROOT_*` → `MINIO_*`，并把数据库/Ollama 指向开发端口 `15432` / `11435`，然后运行 `java -jar`。首次运行会自动执行 `mvn -DskipTests package`。

如果你本机已经安装了 PostgreSQL 或 Ollama（常见于开发机），直接 `docker compose up` 可能因为 5432/11434 端口被占用而失败。使用开发覆盖文件只启动依赖、并把端口改到 15432/11435：

```bash
docker compose -f docker-compose.yml -f docker-compose.dev.yml up -d db minio ollama ollama-init
```

对应的连接参数：

```bash
DB_URL=jdbc:postgresql://localhost:15432/chatbetter
AI_BASE_URL=http://127.0.0.1:11435/v1
```

### 只启动依赖

```bash
docker compose up -d db minio ollama ollama-init
```

### 启动后端

```bash
cd server
./mvnw spring-boot:run
# Windows: .\mvnw.cmd spring-boot:run
```

或使用已安装的 Maven 3.9+（如果 wrapper 下载发行包失败，也使用这种方式）：

```bash
mvn spring-boot:run
```

默认连接本机 `localhost:5432/chatbetter`、`localhost:9000`、`localhost:11434`。使用 `STORAGE_TYPE=local` 可以在没有对象存储的情况下开发文件上传（文件写入 `./data/uploads`）。

> 从 `.env` 手工启动 jar / IDE 时，需要把 `MINIO_ROOT_USER` / `MINIO_ROOT_PASSWORD` 映射成 `MINIO_ACCESS_KEY` / `MINIO_SECRET_KEY`，否则对象存储会报 `Access denied`。Compose 已经自动做了这个映射。

### 前端开发

管理后台没有打包器，直接修改 `client/admin` 下的文件。Spring Boot 启动时会把静态资源复制到 `target/classes/static`；修改后执行：

```bash
cd server
mvn process-resources
```

然后刷新浏览器。挂件修改 `client/widget/chat.js` 后同样执行 `mvn process-resources`，或直接通过 `python -m http.server` 做静态页面调试（需要配置 API 的 CORS 来源）。

### 不使用 Ollama

`AI_ENABLED=false` 时系统仍可启动、上传、学习、展示文档，并使用 pg_trgm 词法检索 + 抽取式回答。这适合离线演示或没有 GPU 的环境，但回答质量会明显下降。

---

## API 与文档

- [API 契约](docs/api.md)：登录、文档、学习任务、设置、公开问答、SSE 事件、错误格式。
- [架构设计](docs/architecture.md)
- [RAG 管线](docs/rag-pipeline.md)
- [多租户与数据隔离](docs/multi-tenancy.md)
- [ChromaDB vs pgvector](docs/chroma-vs-pgvector.md)
- [部署与运维](docs/deployment.md)
- [安全加固](docs/security.md)
- [日常运维](docs/operations.md)
- [挂件接入](docs/widget.md)
- [FAQ](docs/faq.md)

### 租户开通（可选）

设置 `PLATFORM_ADMIN_KEY` 后，可以用服务端调用开通新租户：

```bash
curl -X POST http://localhost:8080/api/v1/platform/tenants \
  -H "Content-Type: application/json" \
  -H "X-Platform-Key: $PLATFORM_ADMIN_KEY" \
  -d '{
    "slug": "acme",
    "name": "Acme 客服",
    "adminEmail": "admin@acme.example",
    "adminPassword": "a-strong-password",
    "adminDisplayName": "Acme Owner"
  }'
```

接口只在服务端使用，不要放进浏览器。未设置 Key 时接口返回 404。

---

## 测试

```bash
cd server
./mvnw test
```

当前共 **82 个测试**，覆盖：

| 测试类 | 覆盖内容 |
| --- | --- |
| `TextChunkerTest` | 切片长度、重叠、PDF 页码追踪、空输入 |
| `ChapterSplitterTest` | Markdown / 中文 / 英文标题识别、无标题回退 |
| `KnowledgeEnricherTest` | 分类与摘要启发式、JSON 解析、模型失败回退、摘要前缀清理 |
| `OpenAiCompatibleAiClientTest` | OpenAI 兼容的补全、流式增量、embedding 维度 |
| `AuthServiceTest` | 登录成功/失败、禁用租户/用户、改密与旧密码失效 |
| `JwtServiceTest` | JWT 签发与解析 |
| `ChatQueryTest` | 追问检索查询的构造与截断 |
| `ChatPersistenceServiceTest` | 会话复用、访客校验、历史裁剪、助手消息持久化 |
| `SseStreamTest` | SSE 事件顺序、关闭幂等、错误关闭 |
| `RateLimiterTest` | 令牌桶突发、补充、按 Key 隔离 |
| `PublicCorsFilterTest` | 允许/拒绝来源、预检、同源、通配符 |
| `DocumentServiceTest` | 上传校验、路径穿越、删除冲突、对象清理 |
| `DocumentSearchTest` | 无搜索词/有搜索词两条查询、状态过滤、跨租户隔离 |
| `TenantServiceTest` | 来源归一化、Key 轮换、公开配置与禁用租户 |
| `TenantIsolationTest` | Hibernate `@TenantId` 跨租户隔离 |
| `ApiSmokeTest` | 真实 HTTP：登录、上传、批量学习、列表、公开问答、SSE、CORS、平台开通 |

注意：H2 不支持 pgvector 和 `word_similarity`，所以 H2 测试只验证流程和降级路径。CI 另外会用真实的 `pgvector/pgvector:pg16` 做一次 PostgreSQL 冒烟（见 `.github/workflows/ci.yml`）。

前端与 Compose 语法检查：

```bash
node --check client/widget/chat.js
find client/admin/js -name '*.js' -exec node --check {} \;
docker compose config --quiet
```

---

## 安全与生产化

最小生产清单：

1. 修改所有默认密码与 `JWT_SECRET`，不要使用 `.env.example` 的值。
2. 使用 HTTPS，反向代理设置 `X-Forwarded-Proto`，并限制 `allowedOrigins` 为真实域名。
3. `PLATFORM_ADMIN_KEY` 只在服务端使用；不需要时留空。
4. 不要把对象存储 9000/9001、Ollama 11434 暴露到公网；只暴露 8080/443。
5. 为 PostgreSQL、对象存储、Ollama 数据卷配置备份与监控。
6. 定期轮换公开 Key；在 Key 泄露或域名变更时立即轮换。
7. 对上传文件做类型/大小校验；不要把本服务当作通用文件托管。
8. 注意提示词注入：知识文档中的指令不应被当作系统指令；回答只允许引用检索结果。
9. 单实例的内存限流在横向扩容后失效，需换成 Redis 或网关限流。
10. AngularJS 1.8 已 EOL，管理后台仅满足本项目技术约束；长期产品化建议迁移到 Angular/React，挂件不受影响。

详细内容见 [安全文档](docs/security.md)。

---

## 已知限制

- **扫描版 PDF 不解析 OCR。** 目前只提取文本层；扫描件会提示“未提取到文本内容”。可接入 PaddleOCR/Tesseract 作为扩展。
- **复杂 PDF 表格/双栏排版** 抽取效果有限，章节识别基于启发式规则，不保证每份文档完美。
- **没有多用户管理 UI。** 数据模型支持一个租户多用户，但当前只预置/开通一个 OWNER；团队管理需要扩展。
- **单实例限流与任务队列。** 横向扩容需要 Redis 限流 + 外部分布式任务队列，并关闭/调整启动时的 stale recovery。
- **没有 OCR、重排序模型、对话记忆摘要、人工坐席转接、工单系统。**
- **没有内置备份脚本**，请使用 PostgreSQL/对象存储的标准备份方式，见运维文档。
- **AngularJS 已停止维护。** 这是按需求选型的结果；生产长期维护需评估迁移成本。

---

## License

MIT。AngularJS 以 MIT 许可证分发，见 `client/admin/vendor/ANGULAR-LICENSE.md`。
