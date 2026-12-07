# WorkTrail · 项目留痕台

> 目标只有一个：当有人说“我没说过”“这不是我定的”“你怎么现在才说”时，你能在十分钟内翻出一条带日期、带原话、带证据链的记录。

这个仓库目前包含两部分：

- `review/`：对现成网页 Demo（`项目留痕台 · 个人版`）的产品与技术评估，以及截图。
- `services/api/`：按“对象存储 + 只追加事件日志 + 哈希链”重做的后端 MVP（Java 17 / Spring Boot 3.5）。

前端还没有开始写。先把“记录不可抵赖”这条链路做扎实，再谈界面。

## 为什么不是“再做一个待办清单”

普通待办工具记录的是**状态**，而甩锅发生在**责任归属**上。所以这里记录的是事件：

1. **只追加**：每条记录带时间、设备、前后哈希；写错只能追加更正，不能改历史。
2. **直传对象存储**：浏览器拿 5 分钟预签名 URL 直接 PUT 到 S3/OSS，文件不经过 API 服务器。
3. **WORM 兜底**：证据桶开启对象锁（OSS BucketWorm / S3 Object Lock），到期前任何人删不掉。
4. **哈希链**：每个设备一条链，`hash = SHA-256(prevHash + 规范化 JSON + 时间 + seq)`；改一个字节，整条链对不上。
5. **没有数据库**：对象存储就是事实来源，服务端无状态；备份 = 同步桶。

## 当前状态

| 模块 | 状态 | 说明 |
| --- | --- | --- |
| Demo 评估 | 完成 | `review/demo-assessment.md`，结论：产品设计好，证据可信度和持久性不足 |
| 后端 API | MVP 完成 | 配对、预签名、列举、元数据、哈希链校验 |
| 单元测试 | 39 个通过 | 规范化 JSON、哈希链、键策略、JWT、配对限流、预签名策略 |
| MinIO 集成测试 | 已提供，需 Docker | `WORKTRAIL_S3_IT=true ./mvnw test -Dtest=S3IntegrationTest` |
| Docker Compose | 完成 | MinIO + 初始化桶 + API |
| 阿里云 OSS WORM | 运维手册完成 | `docs/ops/aliyun-oss-worm.md` |
| 前端 | 未开始 | 下一步：事件列表、快速留痕、补书面流程 |

## 仓库结构

```text
WorkTrail/
├── review/                     # Demo 评估与截图
├── docs/
│   ├── architecture.md         # 数据流、键规范、威胁模型
│   └── ops/aliyun-oss-worm.md  # OSS 5 年 WORM 实操手册
└── services/api/               # Java 17 + Spring Boot 3.5
    ├── src/main/java/com/worktrail/api/
    ├── src/test/java/com/worktrail/api/
    ├── Dockerfile
    └── docker-compose.yml
```

## 快速开始（本地，Docker）

```bash
cd services/api
cp .env.example .env          # 改掉 WORKTRAIL_JWT_SECRET 和 WORKTRAIL_PAIRING_CODE
docker compose up --build
```

启动后：

- API：`http://localhost:8080`
- MinIO 控制台：`http://localhost:9001`（`minioadmin` / `minioadmin`）
- 健康检查：`http://localhost:8080/actuator/health`

配对并上传一条事件：

```bash
# 1. 配对，拿 token
curl -s http://localhost:8080/api/v1/pair \
  -H 'Content-Type: application/json' \
  -d '{"vaultId":"vault-demo","deviceName":"mac","pairingCode":"dev-pairing-code"}'

# 2. 申请预签名 PUT（key 必须是合法的事件键）
curl -s http://localhost:8080/api/v1/vaults/vault-demo/presign \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"operation":"PUT","key":"vaults/vault-demo/devices/dev_xxx/events/01J0000000000000000000000.json","contentType":"application/json","sizeBytes":128}'

# 3. 浏览器/curl 直接 PUT 到返回的 url
# 4. 列出来确认
curl -s "http://localhost:8080/api/v1/vaults/vault-demo/objects?prefix=devices/" \
  -H "Authorization: Bearer $TOKEN"
```

> 预签名 URL 里的 `S3_PUBLIC_ENDPOINT` 是给浏览器用的地址；在 Docker 里必须设成 `http://localhost:9000`，不能是 `http://minio:9000`。

## API 一览

| 方法 | 路径 | 作用 |
| --- | --- | --- |
| POST | `/api/v1/pair` | 用一次性配对码换 7 天设备 token |
| POST | `/api/v1/vaults/{vaultId}/presign` | 申请 PUT/GET 预签名 URL（5 分钟） |
| GET | `/api/v1/vaults/{vaultId}/objects` | 列举对象（`prefix`、`cursor`、`limit`） |
| GET | `/api/v1/vaults/{vaultId}/objects/metadata` | 查对象大小、ETag、版本 |
| POST | `/api/v1/vaults/{vaultId}/events/verify` | 校验客户端提交的事件哈希链 |
| GET | `/api/v1/me` | 当前 token 的设备信息 |
| GET | `/actuator/health` | 健康检查 |

完整字段、错误码和 curl 示例见 [`services/api/README.md`](services/api/README.md)。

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

- 浏览器永远拿不到长期 AK/SK，只拿 5 分钟预签名 URL。
- 配对码只用于首次绑定，换 token 不会重新开放配对。
- token 是 HS256 JWT，带 `vault_id` 和设备 ID；轮换 secret 即可全员失效。
- 服务端无数据库；被攻破也改不了已写入 WORM 桶的历史对象。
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

- `./mvnw test`：39 个单元/上下文测试通过，`S3IntegrationTest` 因未开启 `WORKTRAIL_S3_IT` 跳过。
- `scripts/smoke.py`：对本地 S3 兼容服务跑通配对 → 预签名 PUT → 直传 → 列举 → 元数据 → 校验 → 预签名 GET。
- `docker compose config`：通过；容器实际启动因当前网络无法拉取 Docker Hub 镜像而尚未验证。

## 生产：阿里云 OSS

OSS 可以用 S3 兼容接口做 CRUD 和预签名，但 **WORM 必须用 OSS 原生 BucketWorm 配置**，不是 S3 Object Lock。5 年 = 1826 天。完整步骤、坑和冒烟测试见 [`docs/ops/aliyun-oss-worm.md`](docs/ops/aliyun-oss-worm.md)。

## 路线图

1. **M1（当前）**：后端 MVP、测试、MinIO/OSS 跑通。
2. **M2**：前端“快速留痕 + 今日聚焦 + 口头约定补书面”。
3. **M3**：离线队列、设备链锚点、跨设备合并。
4. **M4**：导出可验证报告（Markdown/PDF + 哈希清单）。
5. **M5**：桌面端（Tauri）与本地加密缓存。

## 文档

- [架构说明](docs/architecture.md)
- [后端 README](services/api/README.md)
- [OSS WORM 运维手册](docs/ops/aliyun-oss-worm.md)
- [Demo 评估](review/demo-assessment.md)
