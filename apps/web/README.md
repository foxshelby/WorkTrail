# WorkTrail Web · 项目留痕台

`项目留痕台 · 个人版` 的前端复刻，基于 Vite 8 + 原生 JavaScript；在「文件归档」里接入了 `services/api` 的后端代理上传。

页面保持原 Demo 的结构：工作台、项目详情、任务、关键约定、变更记录、决策档案、文件归档、时间线，以及快速留痕 / 补书面等弹窗。

数据分两层：

- **项目文档（任务、约定、时间线等）**：连接工作区后，从后端拉取最新快照；本地修改后 500ms 防抖推送，`baseVersion` 冲突时以服务端为准并提示。未连接后端时退回浏览器 `localStorage`。
- **文件字节**：始终经后端代理上传，不经过浏览器直传；成功后自动生成文件归档记录和时间线留痕。

本机缓存 key 为 `localStorage` 的 `worktrail.ledger.v2`；配对 token 为 `worktrail.pairing.v1`。首次打开是空工作区。

## 运行

需要 Node.js `^20.19.0` 或 `>=22.12.0`（Vite 8 要求）。

```bash
cd apps/web
npm install
npm run dev
```

打开 `http://localhost:5173`。

默认开发配置：

- 前端：`http://localhost:5173`
- 后端：`http://localhost:8080`
- `/api` 由 Vite 代理到后端，浏览器同源，不需要桶 CORS

上传演示：

1. 进入任意项目 →「文件归档」→「上传文件」；
2. 工作区 `vault-main`，配对码 `dev-pairing-code`（后端默认值，生产必须改）；
3. 选择文件，上传成功后文件会出现在「在库」列表里。

### 后端不在 8080

在 `apps/web/.env.local` 中设置：

```bash
VITE_API_PROXY=http://localhost:18080
```

然后重启 `npm run dev`。

### 生产部署

两种方式：

1. 同源反向代理：把前端静态文件和 `/api` 放在同一个域名下，`VITE_API_BASE` 留空；
2. 前后端分离：构建时设置 `VITE_API_BASE=https://api.example.com`，并把前端 origin 加进后端的 `WORKTRAIL_CORS_ORIGINS`。

```bash
npm run build
# dist/ 为静态产物
```

## 页面流程

### 留痕台

- 工作台：在管项目、今日聚焦、口头约定待补书面、全部项目筛选；
- 项目详情：概览、任务、关键约定、变更记录、决策档案、文件归档、时间线；
- 快速留痕：沟通/风险/任务/约定/文件，写入对应项目的时间线；
- 补书面：把「仅口头」的约定标记为已补书面；
- 导出：总览 Markdown、项目报告 Markdown、归档 CSV、整库 JSON；
- 连接后端后，任务和约定写入项目文档快照；未连接时只存在本机浏览器。
- 连接入口：左侧栏底部「连接后端」；本地开发时也会自动用 `vault-main` / `dev-pairing-code` 连接。

### 文件上传

1. 在「文件归档」点「上传文件」；
2. 输入工作区 ID 和配对码，第一次配对会换 7 天设备 token（存 `localStorage` 的 `worktrail.pairing.v1`）；
3. 浏览器 Web Crypto 计算 SHA-256，key 固定为 `vaults/{vaultId}/blobs/{sha256}`；
4. `XMLHttpRequest` multipart 上传到后端，显示进度；
5. 成功后把文件名、版本、类型、大小、对象 key、SHA-256、ETag 写进当前项目的文件归档，并追加一条时间线记录。

## 环境变量

| 变量 | 作用 | 默认 |
| --- | --- | --- |
| `VITE_API_PROXY` | 开发代理目标，只影响 `npm run dev` | `http://localhost:8080` |
| `VITE_API_BASE` | 生产 API 前缀；为空表示同源 | 空 |

## API 契约

```text
POST /api/v1/pair
  { vaultId, deviceName, pairingCode }
  -> { vaultId, deviceId, token, expiresAt }

POST /api/v1/vaults/{vaultId}/objects/upload
  Authorization: Bearer <token>
  multipart: key, file, contentType
  -> { key, size, sha256, etag, versionId, contentType, originalFilename }

GET /api/v1/vaults/{vaultId}/projects
  Authorization: Bearer <token>
  -> [{ projectId, version, savedAt, project }, ...]

GET /api/v1/vaults/{vaultId}/projects/{projectId}
  Authorization: Bearer <token>
  -> { projectId, version, savedAt, project }

PUT /api/v1/vaults/{vaultId}/projects/{projectId}
  Authorization: Bearer <token>
  { baseVersion, project }
  -> { projectId, version, savedAt }
```

`project` 是完整项目文档（含 `tasks`、`agreements`、`logs` 等）。`baseVersion` 首次传 `null`，之后必须回传 GET 得到的 `version`；冲突返回 `409 VERSION_CONFLICT`。

- 工作区 ID 规则：`^[a-z0-9][a-z0-9-]{2,63}$`
- blob key 必须等于 `vaults/{vaultId}/blobs/{小写 sha256}`
- 代理上传后端上限 64 MiB；超过需要另行实现 multipart 分片
- 重复文件是幂等的：同一个 blob key 只会有一个对象

## 开发检查

```bash
npm run build
```

## 当前限制

- 任务/约定/时间线目前以“完整项目文档快照”同步，不是密码学事件链；变更、决策等最终仍需迁到只追加事件日志；
- 多设备同时编辑采用“服务端版本优先 + 客户端重新拉取”，没有字段级合并；
- 不做文件下载 / 预签名 GET；
- 配对设置默认值是演示用的 `vault-main` / `dev-pairing-code`，生产必须换成管理员发放的配对码；
- token 存 `localStorage`，生产需要 HTTPS 和更严格的 CSP；
- 移动端做了基础适配，复杂表格在窄屏会隐藏来源/日期/状态列。
