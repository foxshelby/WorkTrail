# Docker Compose 部署

这份编排把 WorkTrail 作为四个容器跑起来：

| 服务 | 作用 | 镜像 | 端口 |
| --- | --- | --- | --- |
| `web` | nginx 托管前端，并把 `/api` 反代到 API | 本地构建（Alpine + nginx） | `18090:80`，绑定所有网卡 |
| `api` | Java 17 / Spring Boot API | 本地构建（Alpine + JRE） | `127.0.0.1:8081:8080`，只给本机调试 |
| `db` | MySQL 8.0，存项目/任务/约定/文件元数据 | `mysql:8.0` | 仅容器网络 `3306`，不对宿主机暴露 |
| `s3` | 本地 S3 兼容存储（s3rver） | 本地构建（Alpine + Node） | 仅容器网络 `4568`，不对宿主机暴露 |

> `s3rver` 只是本地开发替身，不是生产对象存储。生产请换成阿里云 OSS，或至少换成带认证和持久化保障的 MinIO。MySQL 是业务记录的事实来源，生产建议用 RDS 或独立 MySQL 实例。

## 1. 准备构建产物

镜像只负责运行时，不在 Docker 里下载 Maven/npm 依赖，所以先在宿主机构建：

```bash
cd services/api
export MAVEN_USER_HOME="$PWD/.m2"   # 本机沙箱下 Maven wrapper 需要可写目录
./mvnw -Dmaven.repo.local="$PWD/.m2/repository" -DskipTests package

cd ../../apps/web
npm ci
npm run build
```

## 2. 配置

```bash
cd ../..
cp -n .env.example .env
```

编辑 `.env`，至少改这三个：

```dotenv
WORKTRAIL_JWT_SECRET=<openssl rand -base64 32>
WORKTRAIL_PAIRING_CODE=<自己设一个长随机值>
MYSQL_PASSWORD=<自己设一个长随机值>
MYSQL_ROOT_PASSWORD=<自己设一个长随机值>
```

本地演示如果继续用 `dev-pairing-code`，一定要在对外开放前改掉。

## 3. 启动

```bash
docker compose up -d --build
docker compose ps
```

首次启动 API 会自动创建 `S3_BUCKET`（`WORKTRAIL_S3_AUTO_CREATE_BUCKET=true`），日志里会看到：

```text
Created S3 bucket: worktrail
```

健康检查：

```bash
curl http://127.0.0.1:8081/actuator/health
```

## 4. 访问

浏览器打开：

```text
http://<宿主机IP>:18090
```

本机就是 `http://localhost:18090`。页面点左下角「连接后端」：

- 工作区 ID：`vault-main`
- 配对码：`.env` 里的 `WORKTRAIL_PAIRING_CODE`

连接后状态变成“后端已连接”，项目、任务、约定和文件元数据写入 `db` 容器的 MySQL；文件字节写入 `s3` 容器的数据卷。首次启动 API 会把 OSS 中已有的项目快照导入 MySQL（仅空库时）。

对外访问需要确认：

- 宿主机防火墙/云安全组放行 TCP `18090`；
- 不要把 `8081`（API）和 `4568`（S3）直接暴露到公网；
- 正式环境在 `web` 前面再加一层 HTTPS 反向代理，或把 `18090` 换成 80/443。

## 5. 常用操作

```bash
# 查看日志
docker compose logs -f api
docker compose logs -f web

# 改前端后重建 web
cd apps/web && npm run build && cd ../..
docker compose up -d --build web

# 改后端后重建 api
cd services/api
export MAVEN_USER_HOME="$PWD/.m2"
./mvnw -Dmaven.repo.local="$PWD/.m2/repository" -DskipTests package
cd ../..
docker compose up -d --build api

# 停止（保留数据卷）
docker compose down

# 停止并删除 MySQL 与本地 S3 数据（谨慎）
docker compose down -v
```

本地 S3 数据在 Docker 卷 `worktrail_s3-data` 里，MySQL 数据在 `worktrail_mysql-data` 里。

## 6. 生产前必须改的

1. 把 `s3` 服务换成阿里云 OSS 或 MinIO，设置真实的 `S3_ENDPOINT`、`S3_ACCESS_KEY`、`S3_SECRET_KEY`、`S3_BUCKET`。
2. 关掉 `WORKTRAIL_S3_AUTO_CREATE_BUCKET`，桶由 IaC 创建。
3. 换掉 `WORKTRAIL_JWT_SECRET` 和 `WORKTRAIL_PAIRING_CODE`，配对码一次一换。
4. OSS 桶设为私有；需要 5 年不可变就按 [`aliyun-oss-worm.md`](aliyun-oss-worm.md) 配 BucketWorm。
5. 用 HTTPS 终止代理（Caddy/Nginx/云 LB），不要把明文端口直接给公网。
6. 只暴露 `web`；API、MySQL 和对象存储保持在私有网络。
7. 定期备份 MySQL（全量 + binlog）和对象存储；容器卷不是备份。

### 6.1 切到阿里云 OSS

本地 compose 默认起 `s3` 服务（s3rver），上传会写进 Docker 卷 `worktrail_s3-data`，**不会出现在阿里云 OSS 控制台**。要改用 OSS：

```bash
# .env
S3_ENDPOINT=https://s3.oss-cn-hangzhou.aliyuncs.com
S3_PUBLIC_ENDPOINT=https://s3.oss-cn-hangzhou.aliyuncs.com
S3_REGION=cn-hangzhou
S3_BUCKET=work-trail
S3_ACCESS_KEY=<your-ak>
S3_SECRET_KEY=<your-sk>
S3_PATH_STYLE=false
S3_CHUNKED_ENCODING=false
S3_CONDITIONAL_WRITE=false
WORKTRAIL_S3_AUTO_CREATE_BUCKET=false
```

然后重建 API 容器：

```bash
docker compose up -d --no-deps --force-recreate api
```

说明：

- API 在容器里访问 OSS，用公网 endpoint 即可；如果 API 部署在阿里云 ECS，可换成 `https://s3.oss-cn-hangzhou-internal.aliyuncs.com` 走内网。
- `S3_PUBLIC_ENDPOINT` 是浏览器拿预签名 URL 时用的地址，必须是浏览器能访问的地址。
- OSS 的 S3 兼容接口不支持 `If-None-Match`，所以 `S3_CONDITIONAL_WRITE=false`；代理上传会自动走 HEAD+PUT。
- 桶要提前建好，且 AK 至少有该桶的 PutObject/GetObject/ListObjects 权限；`WORKTRAIL_S3_AUTO_CREATE_BUCKET=false` 避免误建桶。
- 本地 s3rver 里已有的文件不会自动迁移；需要保留就先把卷里的对象复制到 OSS，或者重新上传。
- 只做后端代理上传时不需要 OSS CORS；浏览器直传或前端直接打开预签名 GET 时才需要配 CORS。

## 7. 已知限制

- 前端是静态构建，`dist/` 在构建镜像时复制；改前端后必须重建 `web` 镜像。
- API 启动时创建桶只适合本地；生产桶权限应最小化。
- s3rver 不支持 Object Lock/WORM，也不能作为生产存储；它只用于本地联调。
- 目前没有远程项目列表接口：新浏览器本地为空时不会自动发现服务端已有项目，需要先导入备份。
