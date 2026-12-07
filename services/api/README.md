# WorkTrail API

Java 17 + Spring Boot 3.5 的无状态 API：负责设备配对、S3/OSS 预签名、对象列举和事件哈希链校验。业务数据不经过服务器，直接写对象存储。

## 运行

### Docker Compose（推荐）

```bash
cp .env.example .env
docker compose up --build
```

Compose 会启动 MinIO、创建 `worktrail-evidence` 桶，再启动 API。

### 本机 Maven

```bash
export MAVEN_USER_HOME="$PWD/.m2"
./mvnw -Dmaven.repo.local="$PWD/.m2/repository" spring-boot:run
```

需要先有一个可用的 S3 兼容存储；本机最快的方式是只启动 compose 里的 MinIO：

```bash
docker compose up -d minio minio-init
```

## 配置

| 环境变量 | 默认值 | 说明 |
| --- | --- | --- |
| `S3_ENDPOINT` | `http://localhost:9000` | API 访问对象存储的地址，可以是内网地址 |
| `S3_PUBLIC_ENDPOINT` | `http://localhost:9000` | 浏览器访问的地址，预签名 URL 用它签 |
| `S3_REGION` | `us-east-1` | MinIO 任意；OSS 用 `cn-hangzhou` 等 |
| `S3_BUCKET` | `worktrail-evidence` | 证据桶 |
| `S3_ACCESS_KEY` | `minioadmin` | 服务端 AK，绝不能下发浏览器 |
| `S3_SECRET_KEY` | `minioadmin` | 服务端 SK |
| `S3_PATH_STYLE` | `true` | MinIO 用 path-style；OSS S3 端点必须 `false` |
| `S3_CHUNKED_ENCODING` | `false` | OSS 不支持 aws-chunked；保持 false |
| `WORKTRAIL_JWT_SECRET` | 开发默认值 | Base64，解码后至少 32 字节；生产必须换 |
| `WORKTRAIL_PAIRING_CODE` | `dev-pairing-code` | 一次性配对码；生产必须换 |
| `WORKTRAIL_CORS_ORIGINS` | `http://localhost:5173,http://localhost:4173` | 允许的前端源 |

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

- PUT 必须带 `sizeBytes`，上限 64 MiB；超过返回 `413 OBJECT_TOO_LARGE`。
- 事件/锚点只允许 `application/json`。
- blob 只允许常见文档、图片和 `application/octet-stream`。
- 客户端 PUT 时只回传 `headers` 里的头；`Host`、`Content-Length` 不要手动设置。

### 3. 列举与元数据

```bash
curl -s "http://localhost:8080/api/v1/vaults/vault-demo/objects?prefix=devices/&limit=100" \
  -H "Authorization: Bearer $TOKEN"

curl -s "http://localhost:8080/api/v1/vaults/vault-demo/objects/metadata?key=vaults/vault-demo/devices/dev_xxx/events/01J....json" \
  -H "Authorization: Bearer $TOKEN"
```

`prefix` 是相对 vault 根的路径，不是完整 S3 key；服务端会拼上 `vaults/{vaultId}/`。

### 4. 校验哈希链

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
| 400 | `INVALID_KEY` / `INVALID_VAULT_ID` / `SIZE_REQUIRED` / `CONTENT_TYPE_REQUIRED` / `INVALID_DEVICE_NAME` | 参数不合法 |
| 401 | `UNAUTHORIZED` / `INVALID_PAIRING_CODE` | 缺 token、token 过期、配对码错 |
| 403 | `VAULT_MISMATCH` / `KEY_OUTSIDE_VAULT` / `DEVICE_KEY_MISMATCH` | token 与路径或 key 不匹配 |
| 404 | `OBJECT_NOT_FOUND` | 对象不存在 |
| 413 | `OBJECT_TOO_LARGE` | 单 PUT 超过 64 MiB |
| 415 | `UNSUPPORTED_CONTENT_TYPE` | 事件非 JSON、blob 类型不允许 |
| 429 | `PAIRING_RATE_LIMITED` | 配对尝试过频 |
| 502 | `STORAGE_ERROR` | 对象存储不可用 |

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

## 已知边界

- 配对限流是单实例内存实现；多副本部署要换 Redis 或网关限流。
- 服务端不保存事件链，`/events/verify` 只校验客户端提交的那一批；要证明“没被删”，需要客户端定期把整条链和锚点一起提交，或由服务端做审计任务。
- 单 PUT 上限 64 MiB；更大的附件要由客户端走 S3 multipart，API 目前只返回单 PUT URL。
- 没有用户体系；vaultId 是隔离边界，token 泄露等于该设备被冒用，轮换 JWT secret 可全员失效。
- 阿里云 OSS 的 WORM 是 BucketWorm/ObjectWorm，不是 S3 Object Lock；见 [`docs/ops/aliyun-oss-worm.md`](../../docs/ops/aliyun-oss-worm.md)。

## 端到端冒烟脚本

仓库自带一个只用标准库的脚本，对**任何已启动的 API + S3 兼容存储**跑完整链路：配对 → 预签名 PUT → 直传 → 列举 → 元数据 → 哈希链校验 → 预签名 GET。

```bash
python3 scripts/smoke.py --api http://localhost:8080 --vault vault-smoke
```

脚本会生成一条合法的 `NOTE_ADDED` 事件，验证：

- 上传的 key 能出现在 `GET /objects` 里；
- `metadata.size` 与实际字节数一致；
- 合法链返回 `valid=true`；
- 篡改 payload 后返回 `valid=false`；
- 预签名 GET 下载的字节与上传完全一致。

成功时最后输出 `OK: ...`，失败时返回非 0 并打印失败步骤。
