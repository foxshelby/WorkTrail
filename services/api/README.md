# WorkTrail API

Java 17 + Spring Boot 3.5 API：负责设备配对、项目/任务/约定/文件元数据持久化（MySQL）、S3/OSS 预签名与代理上传、对象列举、事件哈希链校验。MySQL 是业务记录的事实来源，OSS 存文件字节和历史快照。

## 运行

### Docker Compose（推荐）

从仓库根目录启动完整栈（nginx 前端 + API + MySQL 8.0 + 本地 s3rver）：

```bash
# 先在宿主机构建 jar 和前端 dist
cd services/api && ./mvnw -Dmaven.repo.local="$PWD/.m2/repository" -DskipTests package
cd ../../apps/web && npm ci && npm run build
cd ../..

cp -n .env.example .env       # 修改 JWT secret、配对码和 MySQL 密码
docker compose up -d --build
```

API 只绑定 `127.0.0.1:8081`，前端在 `18090`；完整说明见仓库根目录 [`docs/ops/docker-compose.md`](../../docs/ops/docker-compose.md)。

如果只想在本机跑 API，用 Maven 启动并指向已有的 S3 兼容服务即可（例如宿主机上的 s3rver：`S3_ENDPOINT=http://localhost:4568`）。

### 本机 Maven

```bash
export MAVEN_USER_HOME="$PWD/.m2"
./mvnw -Dmaven.repo.local="$PWD/.m2/repository" spring-boot:run
```

需要先有一个可用的 S3 兼容存储（compose 里的 `s3`，或宿主机已有的 s3rver/MinIO/OSS）和一个 MySQL 8.x 数据库（compose 里的 `db` 或宿主机 MySQL）。首次启动 Flyway 自动建表；空库会自动导入 OSS 里已有的项目快照。

## 配置

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `DB_URL` | `jdbc:mysql://db:3306/worktrail?...` | MySQL JDBC URL；compose 使用 `db` 服务 |
| `DB_USER` / `DB_PASSWORD` | `worktrail` / `worktrail` | MySQL 账号；生产必须改 |
| `WORKTRAIL_IMPORT_OSS_SNAPSHOTS` | `true` | 空库时从 OSS 导入历史项目快照 |
| `S3_ENDPOINT` | `http://localhost:9000` | API 访问对象存储的地址，可以是内网地址 |
| `S3_PUBLIC_ENDPOINT` | `http://localhost:9000` | 浏览器访问的地址，预签名 URL 用它签 |
| `S3_REGION` | `us-east-1` | MinIO 任意；OSS 用 `cn-hangzhou` 等 |
| `S3_BUCKET` | `worktrail-evidence` | 证据桶；compose 中设为 `worktrail` |
| `S3_ACCESS_KEY` | `minioadmin` | 服务端 AK，绝不能下发浏览器 |
| `S3_SECRET_KEY` | `minioadmin` | 服务端 SK |
| `S3_PATH_STYLE` | `true` | MinIO 用 path-style；OSS S3 端点必须 `false` |
| `S3_CHUNKED_ENCODING` | `false` | OSS 不支持 aws-chunked；保持 false |
| `WORKTRAIL_JWT_SECRET` | 开发默认值 | Base64，解码后至少 32 字节；生产必须换 |
| `WORKTRAIL_PAIRING_CODE` | `dev-pairing-code` | 一次性配对码；生产必须换 |
| `WORKTRAIL_CORS_ORIGINS` | `http://localhost:5173,http://localhost:4173,http://127.0.0.1:5173,http://127.0.0.1:4173` | 允许的前端源 |
| `WORKTRAIL_S3_AUTO_CREATE_BUCKET` | `false` | 本地 compose 设为 `true`，启动时自动建桶；生产保持 false |

也可以用 `application.yml` 里的 `worktrail.*` 配置，环境变量优先级更高。

## API

所有 `/api/v1/vaults/**` 接口都需要：

```http
Authorization: Bearer <token>
```

### 1. 配对

```bash
curl -s http://localhost:8080/api/v1/pair \
  -H 'Content-Type: application/json' \
  -d '{"vaultId":"vault-demo","deviceName":"mac","pairingCode":"dev-pairing-code"}'
```

```json
{
  "vaultId": "vault-demo",
  "deviceId": "dev_5f0c...",
  "token": "eyJ...",
  "expiresAt": "2026-12-13T15:00:00Z"
}
```

- 配对码错误返回 `401 INVALID_PAIRING_CODE`。
- 同一 IP 每分钟最多 10 次，超过返回 `429 PAIRING_RATE_LIMITED`，带 `Retry-After`。
- 生产环境把配对码做成一次性、短有效期，并放到管理端发放。

### 2. 预签名

```bash
curl -s http://localhost:8080/api/v1/vaults/vault-demo/presign \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{
    "operation":"PUT",
    "key":"vaults/vault-demo/devices/dev_xxx/events/01J0000000000000000000000.json",
    "contentType":"application/json",
    "sizeBytes":128
  }'
```

```json
{
  "url": "http://localhost:9000/worktrail-evidence/vaults/...&X-Amz-Signature=...",
  "method": "PUT",
  "key": "vaults/...",
  "headers": { "Content-Type": "application/json" },
  "expiresAt": "2026-12-06T15:05:00Z"
}
```

下载用 GET 预签名，并可以带原始文件名；服务端会写入 `response-content-disposition=attachment`：

```bash
curl -s http://localhost:8080/api/v1/vaults/vault-demo/presign \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{
    "operation":"GET",
    "key":"vaults/vault-demo/blobs/<sha256>",
    "filename":"义乌风险图部署文档归集.zip"
  }'
```

把返回的 `url` 交给浏览器或 `curl -OJ` 即可；`filename*` 使用 UTF-8 编码，中文文件名不会乱码。

- PUT 必须带 `sizeBytes`，上限 64 MiB；超过返回 `413 OBJECT_TOO_LARGE`。
- 事件/锚点只允许 `application/json`。
- blob 只允许常见文档、图片和 `application/octet-stream`。
- 客户端 PUT 时只回传 `headers` 里的头；`Host`、`Content-Length` 不要手动设置。

### 3. 后端代理上传（文件推荐）

如果 OSS 没有配置 CORS，或者不希望把 bucket 的写权限交给浏览器，文件由 API 代传：

```bash
curl -s -X POST http://localhost:8080/api/v1/vaults/vault-demo/objects/upload \
  -H "Authorization: Bearer $TOKEN" \
  -F "key=vaults/vault-demo/blobs/<sha256>" \
  -F "contentType=application/pdf" \
  -F "file=@evidence.pdf"
```

```json
{
  "key": "vaults/vault-demo/blobs/<sha256>",
  "size": 12345,
  "sha256": "<sha256>",
  "etag": "\"etag\"",
  "versionId": null,
  "contentType": "application/pdf",
  "originalFilename": "evidence.pdf"
}
```

- blob key 的最后一段必须等于文件内容的 SHA-256；服务端会重算并校验，不一致返回 `400 BLOB_HASH_MISMATCH`。
- 事件/锚点也可以走这个接口：`contentType=application/json`，服务端会确认内容是 JSON 对象；重复 key 返回 `409 OBJECT_ALREADY_EXISTS`。
- blob 重复上传是幂等的：同一 SHA-256 已存在时返回已有对象的元数据，不报错。
- blob 的 `Content-Type` 走白名单：PDF、Office、zip/rar/7z/tar/gzip、PNG/JPEG/WebP/GIF、`text/*` 常用文本、Markdown、CSV、XML、YAML、JSON、RTF 和 `application/octet-stream`。前端遇到未知 MIME 会按扩展名映射，仍未知则回退 `application/octet-stream`；直接调 API 时请显式传受支持的 `contentType`。
- 单文件上限 64 MiB，multipart 请求上限 65 MiB。
- 这条路径由 API 转发字节，不经过浏览器直连 OSS，因此不依赖 OSS 的 CORS 规则；下载仍可用预签名 GET。
- **条件写兼容**：S3/MinIO 上默认用 `If-None-Match: *` 原子防覆盖；阿里云 OSS 的 S3 兼容接口对 PutObject 的条件头返回 `400 NotImplemented`，请设置 `S3_CONDITIONAL_WRITE=false` 直接走 HEAD+PUT（未设置时也会自动降级）。降级模式下 blob 幂等，事件/锚点重复返回 409；HEAD 与 PUT 之间有极小竞态窗口。需要严格原子性时，请在支持条件写的存储上运行，或改用 OSS 原生 `x-oss-forbid-overwrite`（当前未启用）。

### 4. 列举与元数据

```bash
curl -s "http://localhost:8080/api/v1/vaults/vault-demo/objects?prefix=devices/&limit=100" \
  -H "Authorization: Bearer $TOKEN"

curl -s "http://localhost:8080/api/v1/vaults/vault-demo/objects/metadata?key=vaults/vault-demo/devices/dev_xxx/events/01J....json" \
  -H "Authorization: Bearer $TOKEN"
```

`prefix` 是相对 vault 根的路径，不是完整 S3 key；服务端会拼上 `vaults/{vaultId}/`。

### 5. 项目文档（任务 / 约定）

前端把当前项目文档（`tasks`、`agreements`、`files`、`logs` 等字段）作为 JSON 对象保存。服务端把它写入 MySQL `projects.document_json`，并把 tasks/agreements/files 投影到 `tasks`、`agreements`、`project_files` 表；同时校验 JSON 对象且不超过 2 MiB。

列出工作区内所有项目（新设备用来发现项目）：

```bash
curl -s http://localhost:8080/api/v1/vaults/vault-demo/projects \
  -H "Authorization: Bearer $TOKEN"
```

读取项目：

```bash
curl -s http://localhost:8080/api/v1/vaults/vault-demo/projects/p1 \
  -H "Authorization: Bearer $TOKEN"
```

```json
{
  "projectId": "p1",
  "version": "f0b9c0e6-6c5d-4c6a-9b6e-2d8a0f4b5c21",
  "savedAt": "2026-12-07T05:05:40Z",
  "project": { "id": "p1", "tasks": [], "agreements": [] }
}
```

保存（首次 `baseVersion` 传 `null`；之后必须回传上次的 `version`）：

```bash
curl -s -X PUT http://localhost:8080/api/v1/vaults/vault-demo/projects/p1 \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"baseVersion":"f0b9c0e6-6c5d-4c6a-9b6e-2d8a0f4b5c21","project":{"id":"p1","tasks":[],"agreements":[]}}'
```

```json
{
  "projectId": "p1",
  "version": "7d1a2b3c-4d5e-6f70-8192-a3b4c5d6e7f8",
  "savedAt": "2026-12-07T05:05:41Z"
}
```

- 每次保存生成新的 UUID `version`，`projects` 行原地更新；tasks/agreements/files 按项目整体替换，保存在事务里。历史版本仍可从 OSS 旧快照读取（迁移前写入的）。
- `baseVersion` 为空且服务端已有项目时返回 `409 VERSION_REQUIRED`；版本不匹配返回 `409 VERSION_CONFLICT`，客户端应重新拉取。
- MySQL 项目 API 解决的是“任务/约定跨会话、跨设备可恢复”；变更/决策/时间线目前仍在项目 JSON 内，后续再迁到关系表/事件日志。

### 6. 校验哈希链

```bash
curl -s http://localhost:8080/api/v1/vaults/vault-demo/events/verify \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"events":[{"eventId":"01J...","vaultId":"vault-demo","deviceId":"dev_xxx","seq":1,"type":"NOTE_ADDED","occurredAt":"2026-12-06T15:00:00Z","recordedAt":"2026-12-06T15:00:00Z","actor":"张启明","payload":{"note":"hello"},"prevHash":"000...","hash":"..."}]}'
```

返回：

```json
{
  "valid": true,
  "eventCount": 1,
  "chains": [
    { "deviceId": "dev_xxx", "count": 1, "firstSeq": 1, "lastSeq": 1, "partial": false, "valid": true, "errors": [] }
  ]
}
```

校验规则：

- 每个设备一条链，`seq` 从 1 连续递增。
- `prevHash` 必须等于上一条的 `hash`，第一条是 64 个 `0`。
- `hash = SHA-256(规范化 JSON + 字段顺序固定)`；规范化规则：对象 key 排序、无空白、拒绝浮点数、整数必须在 ±9007199254740991 内。
- 时间统一为 UTC 毫秒：`yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`。
- 客户端只提交一批事件，服务端不保存链；完整校验需要客户端把整条链拉下来。

## 对象键

```text
vaults/{vaultId}/devices/{deviceId}/events/{ULID}.json
vaults/{vaultId}/anchors/{yyyy-MM-dd}/{deviceId}.json
vaults/{vaultId}/blobs/{sha256}
```

- 设备 token 只能写自己的 `devices/{deviceId}/` 和对应日期的 `anchors/`；写别人的返回 `403 DEVICE_KEY_MISMATCH`。
- 所有 key 只追加；同一逻辑对象更新写新 ULID，旧版本保留。
- blob key 必须等于内容 SHA-256；上传后可用 `metadata` 的 ETag 复核。

## 错误码

| HTTP | code | 场景 |
| --- | --- | --- |
| 400 | `INVALID_KEY` / `INVALID_VAULT_ID` / `SIZE_REQUIRED` / `CONTENT_TYPE_REQUIRED` / `INVALID_DEVICE_NAME` / `BLOB_HASH_MISMATCH` / `MALFORMED_JSON` / `EMPTY_FILE` / `MULTIPART_ERROR` | 参数不合法 |
| 401 | `UNAUTHORIZED` / `INVALID_PAIRING_CODE` | 缺 token、token 过期、配对码错 |
| 403 | `VAULT_MISMATCH` / `KEY_OUTSIDE_VAULT` / `DEVICE_KEY_MISMATCH` | token 与路径或 key 不匹配 |
| 404 | `OBJECT_NOT_FOUND` / `PROJECT_NOT_FOUND` | 对象或项目不存在 |
| 409 | `OBJECT_ALREADY_EXISTS` / `VERSION_REQUIRED` / `VERSION_CONFLICT` | 对象已存在；项目乐观锁冲突 |
| 413 | `OBJECT_TOO_LARGE` | 单 PUT 或代理上传超过 64 MiB |
| 415 | `UNSUPPORTED_CONTENT_TYPE` | 事件非 JSON、blob 类型不允许 |
| 429 | `PAIRING_RATE_LIMITED` | 配对尝试过频 |
| 502 | `STORAGE_UNAVAILABLE` / `UPLOAD_READ_FAILED` | 对象存储不可用或上传流读取失败 |

## 测试

```bash
export MAVEN_USER_HOME="$PWD/.m2"
./mvnw -Dmaven.repo.local="$PWD/.m2/repository" test

# MinIO 全链路（需要 Docker）
WORKTRAIL_S3_IT=true ./mvnw -Dmaven.repo.local="$PWD/.m2/repository" test -Dtest=S3IntegrationTest
```

覆盖：

- 规范化 JSON：排序、转义、中文、浮点拒绝、安全整数。
- 哈希链：正常链、篡改 payload、断链、seq 跳号、多设备、浮点 payload。
- 键策略：事件/锚点/blob、越权设备、路径穿越、非法 ULID/SHA/日期。
- JWT：签发解析、篡改、过期、短密钥、非 Base64。
- 配对：正确/错误码、空设备名、限流。
- 预签名：事件 JSON、blob 类型、大小上限、跨 vault、越权 GET。
- 后端代理上传：blob 哈希校验、事件 JSON 对象、类型白名单、大小上限、幂等 blob、OSS 条件写降级。
- MySQL 项目存储：保存/读取/列表、baseVersion 冲突、tasks/agreements 子表、Flyway 迁移（H2 测试）。

## 已知边界

- 配对限流是单实例内存实现；多副本部署要换 Redis 或网关限流。
- 项目/任务/约定已落 MySQL；变更、决策、时间线仍在 `document_json` 中，尚未拆表。
- MySQL 默认账号密码写在 compose 默认值里，生产必须通过 `.env` 覆盖。
- 服务端不保存事件链，`/events/verify` 只校验客户端提交的那一批；要证明“没被删”，需要客户端定期把整条链和锚点一起提交，或由服务端做审计任务。
- 单 PUT 上限 64 MiB；更大的附件走 S3 multipart 尚未实现。代理上传同样限制 64 MiB，并会把字节经过 API。
- 没有用户体系；vaultId 是隔离边界，token 泄露等于该设备被冒用，轮换 JWT secret 可全员失效。
- 阿里云 OSS 的 WORM 是 BucketWorm/ObjectWorm，不是 S3 Object Lock；见 [`docs/ops/aliyun-oss-worm.md`](../../docs/ops/aliyun-oss-worm.md)。
- 阿里云 OSS 的 S3 兼容接口不支持 PutObject 的 `If-None-Match`/`If-Match`；代理上传会自动降级为 HEAD+PUT，严格原子防覆盖只在支持条件写的存储上成立。

## 端到端冒烟脚本

仓库自带一个只用标准库的脚本，对**任何已启动的 API + S3 兼容存储**跑完整链路：配对 → 预签名 PUT → 直传 → 后端代理上传 → 列举 → 元数据 → 哈希链校验 → 预签名 GET。

```bash
python3 scripts/smoke.py --api http://localhost:8080 --vault vault-smoke
```

脚本会生成一条合法的 `NOTE_ADDED` 事件，验证：

- 上传的 key 能出现在 `GET /objects` 里；
- `metadata.size` 与实际字节数一致；
- 合法链返回 `valid=true`；
- 篡改 payload 后返回 `valid=false`；
- 预签名 GET 下载的字节与上传完全一致；
- 后端代理上传的 blob 能按 SHA-256 key 列举、取元数据并下载一致。

成功时最后输出 `OK: ...`，失败时返回非 0 并打印失败步骤。
