# 架构说明

## 一句话

浏览器优先把事件直接写进对象存储；bucket 没有 CORS 时，文件改由 API 代理上传。项目、任务、约定和文件元数据由 API 写入 MySQL；对象存储保存文件字节、历史快照和事件链。API 负责“谁能写、往哪写、写的东西有没有被改过”，MySQL 负责“现在的项目长什么样”。

## 组件

```text
┌─────────────┐   1. pair (pairing code)     ┌──────────────────┐
│  Web / App  │ ───────────────────────────▶ │  WorkTrail API   │
│  (future)   │ ◀─────────────────────────── │  Java 17 / Boot  │
└─────┬───────┘   2. 7-day device JWT        └────────┬─────────┘
      │                                                │
      │ 3. POST /presign 或 /objects/upload            │ 4. presign / proxy with
      │ ─────────────────────────────────────────────▶ │    server-side AK/SK
      │ ◀───────────────────────────────────────────── │
      │                                                │
      │ 5. PUT directly, or API streams the file       │
      ▼                                                ▼
┌──────────────────────────────────────────────────────────────┐
│  S3-compatible object storage (MinIO dev / OSS prod)         │
│  WORM / Object Lock on the evidence bucket                   │
└──────────────────────────────────────────────────────────────┘

┌──────────────────┐
│  MySQL 8         │  projects / tasks / agreements / project_files
│  (业务记录)      │  document_json 保留完整项目文档
└──────────────────┘
```

- **默认只签名，不转发字节**。支持 CORS 的客户端走预签名 PUT；没有 CORS 时文件走 `POST /objects/upload`，由 API 转发。
- **条件写按存储能力降级**：S3/MinIO 用 `If-None-Match` 原子防覆盖；阿里云 OSS 的 S3 兼容接口不支持该头，代理上传自动降级为 HEAD+PUT（竞态窗口极小但非零）。
- **事件仍在对象存储**。事件日志和哈希链继续走 OSS/S3，客户端可以离线拉全量并自行校验；MySQL 不存事件链。
- **项目文档在 MySQL**：`PUT /api/v1/vaults/{vaultId}/projects/{projectId}` 把当前项目（含 tasks/agreements/files/logs）写入 `projects.document_json`，并投影出 `tasks`、`agreements`、`project_files`；`baseVersion` 用 UUID 做乐观并发；`GET /projects` 列出每个项目的最新版本。
- **MySQL 是业务记录的事实来源**。OSS 负责文件字节和历史快照；备份 = MySQL 备份 + 桶复制。

## 一次写入的完整流程

1. 新设备用一次性配对码调用 `POST /api/v1/pair`，拿到 7 天 JWT。
2. 客户端生成事件，计算 `eventId`（ULID）、`seq`、`prevHash`、`hash`。
3. 项目/任务/约定：调 `PUT /api/v1/vaults/{vaultId}/projects/{projectId}`，由 API 写 MySQL；文件：调 `POST /api/v1/vaults/{vaultId}/objects/upload`（multipart）。
4. 文件由 API 校验 SHA-256 后转发，key 为 `vaults/{vaultId}/blobs/{sha256}`；事件仍可走预签名直接 PUT `vaults/{vaultId}/devices/{deviceId}/events/{ULID}.json`。
5. 成功后本地追加到自己的链；下次启动拉 `prefix=devices/{deviceId}/events/` 校验。
6. 每天写一个锚点：`vaults/{vaultId}/anchors/{yyyy-MM-dd}/{deviceId}.json`，记录当天最后一条的 `seq` 和 `hash`。

## 事件格式

```json
{
  "eventId": "01J0000000000000000000000",
  "vaultId": "vault-demo",
  "deviceId": "dev_5f0c...",
  "seq": 42,
  "type": "AGREEMENT_RECORDED",
  "occurredAt": "2026-12-06T15:00:00.000Z",
  "recordedAt": "2026-12-06T15:00:03.120Z",
  "actor": "张启明",
  "payload": {
    "topic": "上线日期不变",
    "quote": "年底必须上线，标签做不完就先砍",
    "who": "王总",
    "written": false
  },
  "prevHash": "…64 hex…",
  "hash": "…64 hex…"
}
```

- `occurredAt` 是事情发生时间，`recordedAt` 是落库时间；两者都保留，防止“事后补记”被误认为“当时记录”。
- `payload` 只允许对象；数组放在对象字段里。
- 不允许浮点数；金额、比例用整数或字符串，避免跨语言序列化差异。

## 哈希链

对每个设备独立一条链：

```text
hash_1 = SHA256("0" * 64 + canonical(event_1_without_hash))
hash_n = SHA256(hash_{n-1} + canonical(event_n_without_hash))
```

规范化规则（与 RFC 8785 接近，但更严格）：

- 对象 key 按 Unicode 码点排序，数组保持顺序。
- 不输出空格；字符串按 JSON 转义，非 ASCII 直接输出 UTF-8。
- 拒绝浮点数；整数必须在 `±9007199254740991` 内。
- 时间统一格式化为 UTC 毫秒 `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`。
- 深度上限 64，防止递归炸弹。

校验器按设备分组，检查：

- `vaultId` 与请求路径一致。
- `eventId` 不重复。
- `seq` 从 1 连续递增（允许批次从中间开始，`partial=true`）。
- `prevHash` 等于上一条的 `hash`。
- 重算 `hash` 与声明一致。

它**不能**证明“没有第 43 条被删掉”，除非客户端提交完整链和锚点。所以生产上需要：

- 客户端每次同步都拉全量链（或从最后一个锚点开始）。
- 服务端定时任务对桶做清单，和客户端提交的锚点比对；发现缺口告警。
- 锚点文件也进 WORM 桶。

## 键空间

```text
vaults/{vaultId}/devices/{deviceId}/events/{ULID}.json
vaults/{vaultId}/anchors/{yyyy-MM-dd}/{deviceId}.json
vaults/{vaultId}/blobs/{sha256}
vaults/{vaultId}/projects/{projectId}/snapshots/{yyyyMMddHHmmssSSS}-{rand}.json
```

- `vaultId`：`^[a-z0-9][a-z0-9-]{2,63}$`。
- `deviceId`：`dev_` + 32 位十六进制。
- `ULID`：26 位 Crockford Base32，前 10 位时间有序。
- `sha256`：64 位小写十六进制；blob key 必须等于内容哈希。

设备 token 只能写自己的 `devices/{deviceId}/` 和 `anchors/`；不能写别人的事件，也不能写 `blobs/` 以外的任意 key。

## 威胁模型

### 能防

- **事后改记录**：WORM + 哈希链，改一个字节链就断。
- **误删**：WORM 期内 `DeleteObject` 返回 `409 FileImmutable`。
- **服务端被攻破**：攻击者拿不到已写入对象的改写能力；最多拒绝服务或伪造新对象。
- **本地缓存丢失**：MySQL 有项目文档，OSS 有文件字节，换机配对后可恢复。
- **传输窃听**：全链路 HTTPS；预签名 URL 短有效期。

### 不能防

- **一开始就写假话**：WORM 只证明“字节没变”，不证明“内容真实”。
- **设备 token 泄露**：攻击者可以冒充该设备写新事件；轮换 JWT secret 可止损。
- **客户端作恶**：客户端可以不上传、漏传、伪造 `occurredAt`；需要锚点和服务端审计发现缺口。
- **被迫删除/法律强制**：合规保留期结束后仍可删除；执法调取不在技术防护范围。
- **对象存储厂商作恶**：需要跨云复制或第三方时间戳（OpenTimestamps）增强。

## 部署形态

### 开发

Docker Compose：nginx 前端 + API + MySQL 8.0 + 本地 s3rver。浏览器只访问 `18090`，`/api` 由 nginx 反代到 API；上传走后端代理，不依赖浏览器直连对象存储；MySQL 只在容器网络内。

### 生产（阿里云）

- API 跑在 ECS / FC / ACK，出网走内网 endpoint；MySQL 用 RDS 或自建主从。
- 证据桶开启 BucketWorm，保留 1826 天，锁定后不可逆。
- 浏览器直传用公网 endpoint 或自定义域名；新账号注意 mainland 自定义域名要求。
- API 可水平扩容；配对限流需要改成 Redis 或网关限流；MySQL 用 RDS 做主备。

### 备份

- MySQL 每日全量 + binlog 增量；OSS 桶开启版本/跨区域复制。
- 不建议把 WORM 桶当唯一副本：WORM 防删，但不防厂商故障；跨云冷备更稳。

## 关键决策

| 决策 | 原因 |
| --- | --- |
| 用 MySQL 存项目文档 | 任务/约定需要跨会话、跨设备稳定恢复；事件链仍在 OSS，MySQL 不替代证据 |
| 用预签名而不是 STS | “S3 兼容”不保证 STS；预签名在 MinIO/OSS/S3 都能用。没有 CORS 时文件改走 API 代理上传 |
| 用 Java/Spring Boot | 团队栈；Spring Security 和 AWS SDK 成熟 |
| 事件按设备分链 | 离线写入不需要全局锁；合并时按设备校验 |
| 规范化 JSON 自己实现 | 需要跨语言一致；直接依赖 Jackson 的排序/浮点行为不够可控 |
| 单对象限 64 MiB | 小记录足够；大附件走 S3 multipart 尚未实现；代理上传也限 64 MiB |
