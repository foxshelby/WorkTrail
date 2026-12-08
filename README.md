# WorkTrail · 项目留痕台

> 目标只有一个：当有人说“我没说过”“这不是我定的”“你怎么现在才说”时，你能在十分钟内翻出一条带日期、带原话、带证据链的记录。

这个仓库目前包含三部分：

- `review/`：对现成网页 Demo（`项目留痕台 · 个人版`）的产品与技术评估，以及截图。
- `services/api/`：Java 17 / Spring Boot 3.5 后端；MySQL 存项目、任务、约定和文件元数据，OSS 存文件字节，并保留事件哈希链校验。
- `apps/web/`：`项目留痕台 · 个人版` 前端复刻（Vite 8 + 原生 JS），文件归档接后端代理上传，任务/约定写 MySQL。

## 为什么不是“再做一个待办清单”

普通待办工具记录的是**状态**，而甩锅发生在**责任归属**上。所以这里记录的是事件：

1. **只追加**：每条记录带时间、设备、前后哈希；写错只能追加更正，不能改历史。
2. **上传走对象存储**：事件优先拿 5 分钟预签名 URL 直传；没有 CORS 时文件由 API 代理上传，字节只在内存/临时文件中经过，不落数据库。
3. **WORM 兜底**：证据桶开启对象锁（OSS BucketWorm / S3 Object Lock），到期前任何人删不掉。
4. **哈希链**：每个设备一条链，`hash = SHA-256(prevHash + 规范化 JSON + 时间 + seq)`；改一个字节，整条链对不上。
5. **MySQL 是业务记录的事实来源**：项目、任务、约定、文件元数据落库；OSS 只存文件字节和历史快照，备份 = MySQL 备份 + 桶复制。

## 当前状态

| 模块 | 状态 | 说明 |
| --- | --- | --- |
| Demo 评估 | 完成 | `review/demo-assessment.md`，结论：产品设计好，证据可信度和持久性不足 |
| 后端 API | MVP 完成 | 配对、项目/任务/约定 MySQL 持久化、代理上传、列举、元数据、哈希链校验 |
| 测试 | 55 个（54 通过，1 个集成测试默认跳过） | 规范化 JSON、哈希链、键策略、JWT、配对限流、预签名、代理上传、项目/任务/约定持久化 |
| MinIO 集成测试 | 已提供，需 Docker | `WORKTRAIL_S3_IT=true ./mvnw test -Dtest=S3IntegrationTest` |
| Docker Compose | 完成 | nginx 前端 + API + MySQL 8.0 + 本地 s3rver；见 `docs/ops/docker-compose.md` |
| 阿里云 OSS WORM | 运维手册完成 | `docs/ops/aliyun-oss-worm.md` |
| 前端记录页 | 完成（任务/约定已同步） | `apps/web/`：工作台、项目详情、任务/约定/变更/决策/文件/时间线，快速留痕与补书面 |
| 前端证据上传 | 完成 | 文件归档里的「上传文件」：后端代理上传、SHA-256、对象 key/ETag 自动登记 |
| 前端文件下载 | 完成 | 文件归档里的「下载」：后端签发 GET 预签名 URL，按原始文件名下载 |
| 前端任务/约定同步 | 完成 | 连接工作区后，项目文档自动从 MySQL 拉取/推送；冲突时以服务端版本为准并提示 |

## 仓库结构

```text
WorkTrail/
├── review/                     # Demo 评估与截图
├── docs/
│   ├── architecture.md         # 数据流、键规范、威胁模型
│   └── ops/aliyun-oss-worm.md  # OSS 5 年 WORM 实操手册
├── apps/web/                    # Vite 8 + 原生 JS
│   ├── src/legacy/app.js        # 留痕台界面、数据与上传集成
│   ├── src/legacy/demo.css      # 桌面/移动端样式
│   ├── Dockerfile               # nginx 运行时
│   ├── nginx.conf               # /api 反代到 api:8080
│   └── vite.config.ts           # /api 代理到 8080
├── deploy/s3rver/               # 本地 S3 兼容存储镜像
├── compose.yaml                 # web + api + s3 编排
└── services/api/               # Java 17 + Spring Boot 3.5
    ├── src/main/java/com/worktrail/api/
    ├── src/test/java/com/worktrail/api/
    └── Dockerfile
```

## 快速开始（Docker Compose）

先构建 jar 和前端 `dist/`，再启动三个容器：

```bash
cd services/api
export MAVEN_USER_HOME="$PWD/.m2"
./mvnw -Dmaven.repo.local="$PWD/.m2/repository" -DskipTests package

cd ../../apps/web
npm ci && npm run build

cd ../..
cp -n .env.example .env       # 改掉 WORKTRAIL_JWT_SECRET 和 WORKTRAIL_PAIRING_CODE
docker compose up -d --build
```

启动后：

- 前端：`http://<宿主机IP>:18090`（本机 `http://localhost:18090`）
- API 健康检查：`http://127.0.0.1:8081/actuator/health`（只绑本机）
- 本地 S3：只在容器网络 `s3:4568`，不对宿主机暴露
- MySQL：只在容器网络 `db:3306`，不对宿主机暴露；数据在 `mysql-data` 卷

页面点「连接后端」，工作区 `vault-main`，配对码用 `.env` 里的值。首次启动时 API 会把 OSS 里已有的项目快照导入 MySQL；之后项目、任务、约定直接写 MySQL。完整端口、日志、重建和生产切换见 [`docs/ops/docker-compose.md`](docs/ops/docker-compose.md)。

配对并上传一条事件：

```bash
# 1. 配对，拿 token
curl -s http://localhost:8081/api/v1/pair \
  -H 'Content-Type: application/json' \
  -d '{"vaultId":"vault-main","deviceName":"mac","pairingCode":"dev-pairing-code"}'

# 2. 申请预签名 PUT（key 必须是合法的事件键）
curl -s http://localhost:8081/api/v1/vaults/vault-main/presign \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"operation":"PUT","key":"vaults/vault-main/devices/dev_xxx/events/01J0000000000000000000000.json","contentType":"application/json","sizeBytes":128}'

# 3. 浏览器/curl 直接 PUT 到返回的 url
# 4. 列出来确认
curl -s "http://localhost:8081/api/v1/vaults/vault-main/objects?prefix=devices/" \
  -H "Authorization: Bearer $TOKEN"
```

> 预签名 URL 里的 `S3_PUBLIC_ENDPOINT` 是给浏览器用的地址；在 Docker 里必须设成 `http://localhost:9000`，不能是 `http://minio:9000`。

## 快速开始（前端）

后端启动后，另开一个终端：

```bash
cd apps/web
npm install
npm run dev
```

打开 `http://localhost:5173`，会先看到空白工作台；先「＋ 新建项目」，再在项目里建任务、记约定。点进项目 → 「文件归档」→ 「上传文件」，用 `vault-main` / `dev-pairing-code` 配对后选择文件；上传成功会自动生成一条文件归档记录和一条时间线留痕。

- 开发环境 `/api` 由 Vite 代理到 `http://localhost:8080`；后端不在 8080 时，在 `apps/web/.env.local` 里设置 `VITE_API_PROXY=http://localhost:18080`。
- 生产环境要么把前端和 API 放在同一域名下反代 `/api`，要么设置 `VITE_API_BASE=https://api.example.com`，并把前端 origin 加进 `WORKTRAIL_CORS_ORIGINS`。
- 开发环境默认允许 `localhost` 与 `127.0.0.1` 的 5173/4173；生产请用 `WORKTRAIL_CORS_ORIGINS` 收敛到真实域名。
- 页面首次以空工作区启动，项目/任务/约定先写浏览器 localStorage（`worktrail.ledger.v2`）作为离线缓存；点「连接后端」后，项目文档同步到 MySQL。新浏览器输入 `vault-main` 和配对码后，会通过 `GET /projects` 拉取服务端已有项目。上传记录写入同一份项目文档。

## API 一览

| 方法 | 路径 | 作用 |
| --- | --- | --- |
| POST | `/api/v1/pair` | 用一次性配对码换 7 天设备 token |
| POST | `/api/v1/vaults/{vaultId}/presign` | 申请 PUT/GET 预签名 URL（5 分钟） |
| GET/PUT | `/api/v1/vaults/{vaultId}/projects/{projectId}` | 读取/保存项目（任务、约定、文件元数据；MySQL） |
| GET | `/api/v1/vaults/{vaultId}/projects` | 列出每个项目的最新版本 |
| POST | `/api/v1/vaults/{vaultId}/objects/upload` | 后端代理上传（multipart；校验 blob SHA-256） |
| GET | `/api/v1/vaults/{vaultId}/objects` | 列举对象（`prefix`、`cursor`、`limit`） |
| GET | `/api/v1/vaults/{vaultId}/objects/metadata` | 查对象大小、ETag、版本 |
| POST | `/api/v1/vaults/{vaultId}/events/verify` | 校验客户端提交的事件哈希链 |
| GET | `/api/v1/me` | 当前 token 的设备信息 |
| GET | `/actuator/health` | 健康检查 |

完整字段、错误码和 curl 示例见 [`services/api/README.md`](services/api/README.md)。

> 文件（blob）推荐走后端代理上传：浏览器只把文件发给 API，不依赖 OSS 的 CORS；事件/锚点仍可预签名直传。代理上传单文件上限 64 MiB。

## 对象键规范

```text
vaults/{vaultId}/devices/{deviceId}/events/{ULID}.json
vaults/{vaultId}/anchors/{yyyy-MM-dd}/{deviceId}.json
vaults/{vaultId}/blobs/{sha256}
```

- 事件和锚点只允许 `application/json`；单个 PUT 上限 64 MiB，超过走 multipart。
- 设备只能写自己的 `devices/{deviceId}/` 和 `anchors/`，不能写别的设备。
- blob 的 key 必须等于文件内容的 SHA-256，文件名本身就是校验和。
- 一律只追加；同一逻辑对象更新时写新 ULID，不覆盖旧 key。

## 安全模型

- 浏览器永远拿不到长期 AK/SK；文件走后端代理，事件/锚点才用 5 分钟预签名 URL。
- 配对码只用于首次绑定，换 token 不会重新开放配对。
- token 是 HS256 JWT，带 `vault_id` 和设备 ID；轮换 secret 即可全员失效。
- 前端 token 存在 `localStorage`，7 天过期；生产必须上 HTTPS，并考虑 CSP/HttpOnly 代理方案。
- 服务端 MySQL 保存业务记录，被攻破可能改项目文档；但已写入 WORM 桶的事件/文件字节不可改。
- 生产环境必须换掉 `WORKTRAIL_JWT_SECRET`、`WORKTRAIL_PAIRING_CODE` 和对象存储 AK/SK，并给桶配 CORS。

## 测试

```bash
cd services/api
export MAVEN_USER_HOME="$PWD/.m2"   # 本机沙箱下 Maven wrapper 需要可写目录
./mvnw -Dmaven.repo.local="$PWD/.m2/repository" test
```

集成测试（需要 Docker）：

```bash
WORKTRAIL_S3_IT=true ./mvnw -Dmaven.repo.local="$PWD/.m2/repository" test -Dtest=S3IntegrationTest
```

API 启动后，可对任意 S3 兼容存储跑端到端冒烟：

```bash
cd services/api
python3 scripts/smoke.py --api http://localhost:8080 --vault vault-smoke
```

本机验证记录：

- `./mvnw test`：55 个测试，54 个通过；`S3IntegrationTest` 因未开启 `WORKTRAIL_S3_IT` 跳过。
- `scripts/smoke.py`：对本地 S3 兼容服务跑通配对 → 预签名 PUT → 直传 → 列举 → 元数据 → 校验 → 预签名 GET。
- `apps/web`：`npm run build` 通过；在 headless Chrome 里对本地 s3rver 跑通“进入项目 → 文件归档 → 上传文件 → 配对 → SHA-256 → 后端代理上传 → 自动登记文件与时间线”。
- `docker compose config`：通过；`web`/`api`/`db`/`s3` 四容器已在本机实际启动，`web` 通过 `http://localhost:18090` 返回 200，API 健康检查 UP，MySQL 迁移执行成功并导入 5 个项目，上传经 nginx 反代写入 s3rver 成功。

## 生产：阿里云 OSS

OSS 可以用 S3 兼容接口做 CRUD 和预签名，但 **WORM 必须用 OSS 原生 BucketWorm 配置**，不是 S3 Object Lock。5 年 = 1826 天。完整步骤、坑和冒烟测试见 [`docs/ops/aliyun-oss-worm.md`](docs/ops/aliyun-oss-worm.md)。

## 路线图

1. **M1**：后端 MVP、测试、MinIO/OSS 跑通。
2. **M2（当前）**：前端留痕台复刻、文件归档上传、任务/约定写 MySQL 完成；下一步把变更、决策、时间线也迁到关系表/事件日志。
3. **M3**：离线队列、设备链锚点、跨设备合并。
4. **M4**：导出可验证报告（Markdown/PDF + 哈希清单）。
5. **M5**：桌面端（Tauri）与本地加密缓存。

## 文档

- [架构说明](docs/architecture.md)
- [后端 README](services/api/README.md)
- [前端 README](apps/web/README.md)
- [OSS WORM 运维手册](docs/ops/aliyun-oss-worm.md)
- [Demo 评估](review/demo-assessment.md)
