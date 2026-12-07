# 阿里云 OSS：5 年 WORM 实操手册

> 结论先说：**OSS 可以用 S3 兼容接口做 CRUD 和预签名，但 WORM 必须用 OSS 原生 BucketWorm/ObjectWorm 配置，不是 S3 Object Lock。** 5 年按 1826 天算。

## 0. 先选对桶

| 桶 | 用途 | WORM |
| --- | --- | --- |
| `worktrail-evidence-prod` | 事件、锚点、证据文件 | BucketWorm 1826 天 |
| `worktrail-evidence-dev` | 开发联调 | 不开，避免测试数据锁死 |

- WORM 桶一旦锁定，桶和策略都不能删，保留期内对象也不能删/改；**先建专用桶，不要拿现成业务桶试**。
- BucketWorm 与 ObjectWorm 互斥，同一个桶只能选一种。
- BucketWorm 不要求版本控制必须开启：版本控制“开启”或“未开启”都可以，但“暂停”状态不支持。仍建议开启版本控制，便于审计和恢复非受保护对象。

## 1. 创建桶并开启 BucketWorm

控制台路径（最稳妥）：

1. OSS 控制台 → Bucket 列表 → 创建 Bucket（地域选离 API 近的，例如华东1 杭州）。
2. 进入 Bucket → 数据安全 → **桶级别保留策略**。
3. 创建策略，保留周期填 `1826` 天（5 年；OSS 允许 1–25,550 天）。
4. 策略创建后处于 **InProgress**，有效期 24 小时；24 小时内点 **锁定**。
5. 锁定后不可删除、不可缩短，只能延长；保留期内删除/修改对象会返回 `409 FileImmutable`。

> 24 小时内不锁定，策略会自动失效；锁定前可以删除。上线时把“锁定”当成一次不可逆操作，先在小号桶演练。

SDK 方式（Java，仅示意，具体类名以你使用的 SDK 版本为准）：

```java
// 1) 创建策略：retentionPeriodInDays = 1826
InitiateBucketWormRequest initiate = new InitiateBucketWormRequest(bucketName);
initiate.setRetentionPeriodInDays(1826);
String wormId = ossClient.initiateBucketWorm(initiate).getWormId();

// 2) 24 小时内锁定：CompleteBucketWormRequest
CompleteBucketWormRequest complete = new CompleteBucketWormRequest(bucketName, wormId);
ossClient.completeBucketWorm(complete);
```

官方参考：

- [Bucket 级别保留策略（BucketWorm）](https://help.aliyun.com/zh/oss/user-guide/oss-retention-policies)
- [InitiateBucketWorm](https://help.aliyun.com/zh/oss/developer-reference/initiatebucketworm)
- [CompleteBucketWorm](https://help.aliyun.com/zh/oss/developer-reference/completebucketworm)

## 2. 对象级策略（可选，适合已有数据的桶）

如果不想锁整个桶，或桶里已有非证据数据，用 **ObjectWorm**：

- 前提：Bucket 已开启版本控制，且未开启 BucketWorm。
- 可配置默认保留策略，也可对单个对象设置保留。
- 开启后 ObjectWorm 和版本控制都无法关闭；与 BucketWorm 互斥。

对“新建证据桶”这个场景，优先 BucketWorm：配置一次，所有对象统一保护，不容易漏。

参考：[ObjectWorm](https://help.aliyun.com/zh/oss/user-guide/object-level-retention-policy-object-worm)

## 3. 配置 CORS

浏览器直传需要桶级 CORS：

- 来源：前端域名（开发期 `http://localhost:5173`）。
- 方法：`PUT`、`GET`、`HEAD`。
- 允许头：`Content-Type`、`x-amz-*`、`x-oss-*`，按需加 `Authorization`（预签名 URL 不需要 Authorization，但浏览器可能带）。
- 暴露头：`ETag`、`x-oss-version-id`、`x-amz-version-id`、`x-oss-request-id`。
- 预检缓存：600 秒。

## 4. RAM 与最小权限

API 用一个专用 RAM 用户，AK/SK 只放服务端环境变量。策略至少包含：

```json
{
  "Version": "1",
  "Statement": [
    {
      "Effect": "Allow",
      "Action": [
        "oss:ListObjects",
        "oss:GetObject",
        "oss:HeadObject",
        "oss:GetObjectMeta",
        "oss:GetBucketInfo"
      ],
      "Resource": [
        "acs:oss:*:*:worktrail-evidence-prod",
        "acs:oss:*:*:worktrail-evidence-prod/*"
      ]
    }
  ]
}
```

说明：

- 预签名本身不调用 OSS，不需要 `oss:PutObject` 权限；但 API 的 `/objects`、`/metadata`、健康检查需要读权限。
- 如果以后加服务端审计/清单任务，再补 `oss:ListObjects`、`oss:GetObject`。
- **不要**给 API 配 `oss:DeleteObject` 或 `oss:PutBucketWorm`；WORM 配置由运维在控制台完成。
- 浏览器永远拿不到 AK/SK，只拿 5 分钟预签名 URL。

## 5. API 环境变量

```bash
S3_ENDPOINT=https://s3.oss-cn-hangzhou-internal.aliyuncs.com
S3_PUBLIC_ENDPOINT=https://s3.oss-cn-hangzhou.aliyuncs.com
S3_REGION=cn-hangzhou
S3_BUCKET=worktrail-evidence-prod
S3_PATH_STYLE=false
S3_CHUNKED_ENCODING=false
# OSS 的 S3 兼容接口不支持 PutObject 条件头；关闭后走 HEAD+PUT
S3_CONDITIONAL_WRITE=false
S3_ACCESS_KEY=<RAM AK>
S3_SECRET_KEY=<RAM SK>
```

- `S3_ENDPOINT` 用内网 endpoint，API 不走出网。
- `S3_PUBLIC_ENDPOINT` 是浏览器能访问的地址；如果用了自定义域名，填自定义域名。
- OSS S3 兼容端点只支持 virtual-hosted style，所以 `S3_PATH_STYLE=false`。
- OSS 不支持 `aws-chunked`，所以 `S3_CHUNKED_ENCODING=false`；否则会报 `InvalidArgument: aws-chunked encoding is not supported`。
- OSS 的 S3 兼容接口不支持 PutObject 的 `If-None-Match`/`If-Match`，所以 `S3_CONDITIONAL_WRITE=false`；代理上传会先 HEAD 再 PUT，blob 幂等，事件/锚点重复返回 409。严格原子防覆盖只在支持条件写的存储上成立。
- 官方 Java 示例里区域用 `Region.AWS_GLOBAL`。如果 `S3_REGION=cn-hangzhou` 预签名校验失败，先把 `S3_REGION` 改成 `aws-global` 做冒烟测试，再决定最终配置。

### 新账号的自定义域名限制

自 2025-03-20 起，中国内地地域的新 OSS 用户默认不能通过公网默认域名调用数据 API，需要绑定自定义域名并配置 HTTPS。预签名 URL 的 host 也会受影响，所以：

- 先用控制台确认你的账号/地域是否受限。
- 受限时给桶绑定自定义域名（CNAME + 证书），把 `S3_PUBLIC_ENDPOINT` 改成 `https://oss.example.com`。
- CORS 的 Origin 仍填前端域名，不要填 OSS 域名。

## 6. 冒烟测试（上线前必须做）

在测试桶（不要用生产 WORM 桶）验证：

1. `POST /presign` 拿 PUT URL，浏览器/curl PUT 一个小 JSON，返回 200。
2. `GET /objects?prefix=devices/` 能看到刚上传的 key。
3. `GET /objects/metadata` 的 ETag 和本地 SHA-256 对得上（注意 multipart ETag 不是内容 MD5）。
4. 对同一个 key 再 PUT 一次：WORM 生效时应返回 `409 FileImmutable`（或至少不会静默覆盖）。
5. `DELETE` 同一个 key：应返回 `409 FileImmutable`。
6. 控制台查看对象保留状态和到期时间。
7. 用错误 AK/SK 调 `/presign`：应返回 `502 STORAGE_ERROR`，不要泄露 OSS 内部错误。

如果第 4 步行为不符合预期，先停：说明 WORM 没真正生效，或者你测的是未开 WORM 的桶。

## 7. 运行规则

- **只追加 key**：事件用 ULID，blob 用内容 SHA-256；不要覆盖已有 key。
- **不要给 WORM 桶配“到期删除”生命周期规则**：保留期内对象不能删；只允许存储类型转换（标准 → IA → Archive）降低费用。
- **保留期按对象最后修改时间 + 天数计算**：所以覆盖语义很危险；即使覆盖被拒绝，也不要依赖它。
- **保留期内不能缩短**，只能延长；5 年不是“至少 5 年可改”，是“5 年内不可删”。
- **桶不能删**：保留期内有对象时，桶和策略都不能删；这是合规特性，不是 bug。
- **跨区域复制**：可以复制到另一个 WORM 桶做灾备，但目标桶也要单独配置 WORM。

## 7.5 暂不配置 CORS 时的上传路径

如果暂时不想改 OSS 的跨域规则：

- 文件（blob）走 `POST /api/v1/vaults/{vaultId}/objects/upload`，由 API 代理上传，不经过浏览器直连 OSS；
- 事件/锚点仍可以走预签名 PUT，但浏览器直传需要 CORS；如果也不配 CORS，就统一用上面的代理上传接口（`contentType=application/json`）；
- 代理上传同样受 64 MiB 单文件限制，且 API 会临时落盘一个文件用于校验 SHA-256，完成后删除。

这条路径不改变 WORM 策略，也不改变对象 key 规范。

## 8. 如果 S3 预签名在 OSS 上不通

按可能性从高到低处理：

1. 检查 `S3_PATH_STYLE=false`、`S3_CHUNKED_ENCODING=false`、endpoint 带 region。
2. 用 `aws s3 presign` 或 AWS SDK v2 对同一个桶做最小复现；确认是端点问题还是签名参数问题。
3. 换成 OSS 原生 Java SDK 生成预签名 URL（V4 签名），API 里加一个 `OssObjectPresigner` 实现，保留 `ObjectPresigner` 接口不变。
4. 再不行才用 STS：浏览器拿临时凭证直传。但“S3 兼容”不保证 STS，且浏览器会短时间持有凭证，安全面更大。

推荐顺序：**S3 预签名 → OSS 原生预签名 → STS**。前两者都不改变“浏览器不拿长期密钥”的原则。

## 9. 费用与容量

- 5 年 WORM 的主要成本是存储，不是请求。
- 事件 JSON 很小；真正占空间的是附件 blob。
- 用生命周期把老对象转到 IA/Archive，但注意 Archive 取回有延迟和费用；证据需要随时可读时别转太深。
- 预留 5 年容量，按“每天事件数 × 平均大小 + 附件”估算，再乘 2 做冗余。

## 10. 参考

- [使用 AWS SDK 访问 OSS](https://www.alibabacloud.com/help/en/oss/developer-reference/use-aws-sdks-to-access-oss)
- [OSS 与 Amazon S3 兼容性](https://www.alibabacloud.com/help/en/oss/developer-reference/compatibility-with-amazon-s3)
- [保留策略（WORM）](https://help.aliyun.com/zh/oss/user-guide/oss-retention-policies)
- [InitiateBucketWorm](https://help.aliyun.com/zh/oss/developer-reference/initiatebucketworm)
- [ObjectWorm](https://help.aliyun.com/zh/oss/user-guide/object-level-retention-policy-object-worm)
