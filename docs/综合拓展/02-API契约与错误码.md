# API 契约与错误码

> **项目名称：** 基于多智能体协作的代码智能评审系统设计与实现
> **编制日期：** 2026-12-13
> **前置文档：** [`01-技术可行性与详细设计.md`](01-技术可行性与详细设计.md)、[`../专项设计/01-需求分析与概要设计.md`](../专项设计/01-需求分析与概要设计.md)
> **说明：** 本文定义接口的请求体、响应体与错误语义。阶段 3—5 编码必须与本文一致；实现变更须同步修改本文。

---

## 1. 通用约定

### 1.1 协议与格式

| 项 | 约定 |
|---|---|
| 协议 | HTTP REST |
| 编码 | UTF-8 |
| 请求体 | `application/json`（文件上传用 `multipart/form-data`） |
| 响应体 | `application/json; charset=utf-8` |
| 时间格式 | ISO 8601，如 `2026-12-13T16:45:00+08:00` |
| 路径前缀 | 对外 `/api`，服务间 `/internal` |

### 1.2 认证

| 项 | 约定 |
|---|---|
| 方式 | `Authorization: Bearer <token>` |
| 令牌类型 | JWT，无状态 |
| 有效期 | 24 小时 |
| 免认证接口 | `POST /api/auth/register`、`POST /api/auth/login` |
| 服务间接口 | `X-Shared-Secret: <secret>`，值来自环境变量 `AI_SERVICE_SHARED_SECRET` |

### 1.3 统一响应

**成功：**

```json
{
  "code": 0,
  "message": "ok",
  "data": { }
}
```

**失败：**

```json
{
  "code": 40301,
  "message": "无权限访问该项目",
  "data": null,
  "traceId": "a1b2c3d4e5f6"
}
```

**约定：**
- `code` 为 0 表示成功，非 0 表示失败；**前端只按 `code` 判断成功与否，不按 HTTP 状态码**；
- `message` 面向用户，中文，不含敏感信息、不含 SQL 与堆栈；
- `traceId` 仅失败时返回，用于日志定位；
- HTTP 状态码与 `code` 保持语义一致（见 §2）。

### 1.4 分页

**请求参数：**

| 参数 | 类型 | 必填 | 默认 | 约束 |
|---|---|---|---|---|
| `current` | int | 否 | 1 | ≥ 1 |
| `pageSize` | int | 否 | 20 | 1—100（DP-08） |

**响应结构：**

```json
{
  "code": 0,
  "message": "ok",
  "data": {
    "total": 57,
    "current": 1,
    "pageSize": 20,
    "records": [ ]
  }
}
```

**约定：** 分页查询必须先 `count` 再取数据；必须有稳定排序（默认按 `created_at DESC, id DESC`）。

### 1.5 参数校验

使用 Bean Validation。校验失败返回 `code=40001`，`message` 说明首个错误字段：

```json
{
  "code": 40001,
  "message": "参数校验失败：name 不能为空",
  "data": null,
  "traceId": "a1b2c3d4e5f6"
}
```

---

## 2. 错误码

### 2.1 业务错误码

| code | HTTP | 含义 | 典型场景 |
|---|---|---|---|
| 0 | 200 | 成功 | — |
| **40001** | 400 | 参数校验失败 | 必填项缺失、格式错误、取值越界 |
| 40002 | 400 | 分页参数非法 | `current < 1` 或 `pageSize > 100` |
| 40003 | 400 | 上传文件类型不支持 | 非 `.java` / 非 `.zip` |
| 40004 | 400 | 上传文件超限 | 单文件、单次数量、总体积超阈值 |
| 40005 | 400 | 压缩包内容不安全 | 路径穿越、压缩炸弹、符号链接 |
| **40101** | 401 | 未认证或令牌无效 | 未带令牌、令牌签名错误 |
| 40102 | 401 | 令牌已过期 | 需重新登录 |
| 40103 | 401 | 用户名或密码错误 | **不区分账号是否存在，防枚举** |
| **40301** | 403 | 无权限访问该资源 | 访问他人项目/任务/问题/报告 |
| 40302 | 403 | 需要管理员权限 | 普通用户访问管理端接口 |
| **40401** | 404 | 项目不存在 | — |
| 40402 | 404 | 代码提交不存在 | — |
| 40403 | 404 | 评审任务不存在 | — |
| 40404 | 404 | 问题不存在 | — |
| 40405 | 404 | 报告不存在 | 任务未完成或报告未生成 |
| 40901 | 409 | 用户名已存在 | 注册时 |
| 40902 | 409 | 存在关联数据，无法删除 | 删除有任务的提交 |
| **42201** | 422 | 当前状态不允许该操作 | 取消已完成任务、重试运行中任务 |
| 42202 | 422 | 评审模式不可用 | 所选提供方缺少个人密钥和服务端默认密钥 |
| 42203 | 422 | 未选择任何 Agent | 显式传空列表 |
| 42204 | 422 | 提交中无可评审的 Java 文件 | 提交内容无 `.java` |
| 42901 | 429 | 请求过于频繁 | 登录失败次数过多、接口限流 |
| **50001** | 500 | 服务内部错误 | 未预期异常 |
| 50002 | 500 | 数据库操作失败 | — |
| **50301** | 503 | AI 服务不可用 | Python 服务未启动或不可达 |
| 50302 | 503 | 模型服务调用失败 | GLM 返回 5xx 或网络异常 |

### 2.2 任务错误码（存 `review_task.error_code`）

| code | 含义 |
|---|---|
| `PREPROCESS_FAILED` | 预处理失败（文件读取异常） |
| `NO_JAVA_FILE` | 提交中无可评审的 Java 文件 |
| `ALL_AGENTS_FAILED` | 全部 Agent 执行失败 |
| `FUSE_FAILED` | 结果融合异常 |
| `TASK_TIMEOUT` | 任务总超时（Java 定时扫描判定） |
| `CANCELLED` | 用户取消 |

### 2.3 Agent 错误码（存 `agent_execution.error_code`）

| code | 含义 | 可重试 |
|---|---|---|
| `AGENT_TIMEOUT` | 单 Agent 超时 | 否 |
| `PARSE_EMPTY` | 模型返回空内容（实测 E-04） | 是（1 次） |
| `PARSE_INVALID` | JSON 解析失败 | 是（1 次） |
| `SCHEMA_INVALID` | Schema 校验后无有效条目 | 是（1 次） |
| `LLM_AUTH_ERROR` | 模型鉴权失败（401/403） | 否 |
| `LLM_RATE_LIMIT` | 模型限流（429） | 是（1 次） |
| `LLM_SERVER_ERROR` | 模型服务端错误（5xx） | 是（1 次） |
| `LLM_NETWORK_ERROR` | 网络超时或连接失败 | 是（1 次） |
| `RULE_ENGINE_ERROR` | 规则引擎异常 | 否 |

### 2.4 错误语义约定

| 约定 | 说明 |
|---|---|
| 不外抛内部细节 | `message` 不含 SQL、堆栈、类名、文件路径 |
| 权限错误不泄露存在性 | 访问他人资源统一返回 `40301`，不返回 `40401` |
| 认证错误不区分原因 | 登录失败统一 `40103` |
| 状态错误明确说明 | `42201` 的 `message` 说明当前状态与允许的操作 |

---

## 3. 对外接口契约

### 3.1 认证

#### POST /api/auth/register

**请求：**

```json
{
  "username": "zhangsan",
  "password": "Passw0rd!",
  "email": "zhangsan@example.com",
  "displayName": "张三"
}
```

| 字段 | 类型 | 必填 | 约束 |
|---|---|---|---|
| `username` | string | 是 | 4—20 字符，字母数字下划线 |
| `password` | string | 是 | 8—32 字符 |
| `email` | string | 否 | 邮箱格式 |
| `displayName` | string | 否 | ≤ 50 字符 |

**响应 `data`：** `{ "userId": 1, "username": "zhangsan" }`

**错误：** `40001` 参数非法；`40901` 用户名已存在

#### POST /api/auth/login

**请求：** `{ "username": "zhangsan", "password": "Passw0rd!" }`

**响应 `data`：**

```json
{
  "token": "eyJhbGciOi...",
  "expiresIn": 86400,
  "user": { "userId": 1, "username": "zhangsan", "role": "USER" }
}
```

**错误：** `40103` 用户名或密码错误；`42901` 失败次数过多

#### POST /api/auth/logout

无请求体。**响应 `data`：** `null`。令牌由服务端加入失效列表（Redis 或内存表，第一版可用内存 + 短有效期）。

### 3.2 用户

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/users/me` | 当前用户信息 |
| PUT | `/api/users/me` | 修改资料，请求体 `{ "email": "", "displayName": "" }` |
| PUT | `/api/users/me/password` | 修改密码，请求体 `{ "oldPassword": "", "newPassword": "" }` |

**错误：** `40101` 未认证；`40103` 原密码错误（改密码时）

### 3.3 项目

#### POST /api/projects

**请求：**

```json
{
  "name": "订单服务",
  "description": "订单模块代码评审",
  "repoUrl": "https://github.com/xxx/order-service",
  "branch": "main"
}
```

| 字段 | 必填 | 约束 |
|---|---|---|
| `name` | 是 | 1—100 字符 |
| `description` | 否 | ≤ 500 字符 |
| `repoUrl` | 否 | ≤ 255 字符，**第一版仅记录不拉取** |
| `branch` | 否 | ≤ 100 字符 |

**响应 `data`：** 项目对象（含 `id`、`createdAt`）

#### GET /api/projects

**查询参数：** `current`、`pageSize`、`keyword`（按名称模糊）

**响应 `data.records[]`：**

```json
{
  "id": 1,
  "name": "订单服务",
  "description": "订单模块代码评审",
  "repoUrl": "https://github.com/xxx/order-service",
  "branch": "main",
  "taskCount": 12,
  "lastTaskAt": "2026-12-13T10:00:00+08:00",
  "createdAt": "2026-12-01T09:00:00+08:00"
}
```

> `taskCount` 与 `lastTaskAt` 为聚合字段，用于列表展示。

#### 其他项目接口

| 方法 | 路径 | 说明 | 错误 |
|---|---|---|---|
| GET | `/api/projects/{projectId}` | 项目详情 | `40301` `40401` |
| PUT | `/api/projects/{projectId}` | 编辑，字段同创建 | `40301` `40401` |
| DELETE | `/api/projects/{projectId}` | 删除 | `40301` `40401` `40902` |
| GET | `/api/projects/{projectId}/review-tasks` | 项目评审历史（分页） | `40301` `40401` |
| GET | `/api/projects/{projectId}/reports` | 项目历史报告（分页） | `40301` `40401` |

**删除约定：** 项目下存在任务时返回 `40902`，不做级联删除（避免误删评审数据）。

### 3.4 代码提交

#### POST /api/submissions/zip

`multipart/form-data`

| 字段 | 类型 | 必填 | 说明 |
|---|---|---|---|
| `projectId` | long | 是 | 归属项目 |
| `file` | file | 是 | `.zip`，≤ 10 MB |

**响应 `data`：**

```json
{
  "submissionId": 5,
  "submitType": "ZIP",
  "status": "READY",
  "fileCount": 23,
  "javaFileCount": 18,
  "totalSize": 412876,
  "fileTree": [
    { "path": "src/main/java/com/demo/OrderService.java", "lineCount": 245, "isJava": true }
  ]
}
```

**错误：** `40003` 类型不支持；`40004` 超限；`40005` 压缩包不安全；`40301` 项目无权限；`42204` 无 Java 文件

#### POST /api/submissions/files

`multipart/form-data`：`projectId` + 多个 `files`（`.java`）

#### POST /api/submissions/snippet

```json
{
  "projectId": 1,
  "fileName": "OrderService.java",
  "code": "public class OrderService { ... }"
}
```

#### GET /api/submissions/{submissionId}

返回提交详情与文件树（同创建响应结构）。

#### GET /api/submissions/{submissionId}/files/{fileId}

**响应 `data`：**

```json
{
  "fileId": 12,
  "filePath": "src/main/java/com/demo/OrderService.java",
  "lineCount": 245,
  "content": "package com.demo;\n\npublic class OrderService { ... }"
}
```

**约定：** 返回完整文件内容，前端按行号高亮；单文件超 256 KB 时不返回内容，只返回元数据（DP-06）。

### 3.5 评审任务

#### POST /api/review-tasks

**请求：**

```json
{
  "projectId": 1,
  "submissionId": 5,
  "reviewMode": "AI",
  "scopeType": "ALL",
  "scopeFileIds": [],
  "enabledAgents": ["BugAgent", "SecurityAgent", "PerformanceAgent", "QualityAgent"],
  "severityFilter": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO"]
}
```

| 字段 | 必填 | 默认 | 说明 |
|---|---|---|---|
| `projectId` | 是 | — | |
| `submissionId` | 是 | — | |
| `reviewMode` | 否 | 系统默认（`sys_config.default_review_mode`） | `RULE` / `AI`（U-02） |
| `scopeType` | 否 | `ALL` | `ALL` / `FILES` / `SNIPPET` |
| `scopeFileIds` | 条件 | `[]` | `scopeType=FILES` 时必填且非空 |
| `enabledAgents` | 否 | 四个专业 Agent | 传空数组返回 `42203` |
| `severityFilter` | 否 | 全部 | 用于报告重点展示，不影响检测 |

**响应 `data`：**

```json
{
  "taskId": 21,
  "status": "PENDING",
  "reviewMode": "AI",
  "enabledAgents": ["BugAgent", "SecurityAgent", "PerformanceAgent", "QualityAgent"],
  "createdAt": "2026-12-13T16:45:00+08:00"
}
```

**错误：** `40301` 项目无权限；`40402` 提交不存在；`42202` AI 模式不可用；`42203` 未选 Agent；`50301` AI 服务不可用

**约定：** 接口在 1 秒内返回（NFR-02），评审异步执行。

#### GET /api/review-tasks

**查询参数：** `current`、`pageSize`、`projectId`、`status`、`reviewMode`

**响应 `data.records[]`：**

```json
{
  "taskId": 21,
  "projectId": 1,
  "projectName": "订单服务",
  "reviewMode": "AI",
  "status": "COMPLETED",
  "issueCount": 14,
  "durationMs": 18420,
  "createdAt": "2026-12-13T16:45:00+08:00",
  "finishedAt": "2026-12-13T16:45:19+08:00"
}
```

#### GET /api/review-tasks/{taskId}

**响应 `data`：**

```json
{
  "taskId": 21,
  "projectId": 1,
  "submissionId": 5,
  "reviewMode": "AI",
  "status": "COMPLETED",
  "scopeType": "ALL",
  "enabledAgents": ["BugAgent", "SecurityAgent", "PerformanceAgent", "QualityAgent"],
  "totalFiles": 18,
  "issueCount": 14,
  "errorCode": null,
  "errorMessage": null,
  "startedAt": "2026-12-13T16:45:01+08:00",
  "finishedAt": "2026-12-13T16:45:19+08:00",
  "durationMs": 18420,
  "agents": [
    {
      "agentName": "BugAgent",
      "detectorType": "LLM",
      "status": "SUCCESS",
      "durationMs": 15230,
      "attemptCount": 1,
      "errorCode": null
    }
  ],
  "coverageNote": null
}
```

#### GET /api/review-tasks/{taskId}/progress

**响应 `data`：**

```json
{
  "taskId": 21,
  "status": "REVIEWING",
  "stage": "AGENT",
  "progressPercent": 50,
  "agents": [
    { "agentName": "BugAgent", "status": "SUCCESS", "durationMs": 15230 },
    { "agentName": "SecurityAgent", "status": "RUNNING", "durationMs": null },
    { "agentName": "PerformanceAgent", "status": "PENDING", "durationMs": null },
    { "agentName": "QualityAgent", "status": "PENDING", "durationMs": null }
  ]
}
```

**`progressPercent` 计算：** 已结束 Agent 数 / 总 Agent 数 × 100（四舍五入）。

**约定：** 前端轮询间隔 ≥ 1 秒（NFR-04）。

#### 其他任务接口

| 方法 | 路径 | 说明 | 错误 |
|---|---|---|---|
| GET | `/api/review-tasks/{taskId}/agents` | Agent 执行状态列表 | `40301` `40403` |
| POST | `/api/review-tasks/{taskId}/cancel` | 取消 | `40301` `40403` `42201` |
| POST | `/api/review-tasks/{taskId}/retry` | 重试 | `40301` `40403` `42201` |
| GET | `/api/review-tasks/{taskId}/logs` | 执行日志（分页） | `40301` `40403` |

**POST /api/review-tasks/{taskId}/retry 请求：**

```json
{ "agentNames": ["SecurityAgent"] }
```

`agentNames` 为空且 `aggregateOnly` 缺省或为 `false` 时重试整个任务。发送 `{ "aggregateOnly": true }` 可在任务为 `FAILED` 且全部维度为 `SUCCESS` 时仅重试汇总，复用保存的结果。重试沿用原 `reviewMode`，AI 模式下沿用任务快照中的提供方与模型 ID。
传入名称时仅接受原任务中处于 `FAILED` 的 Agent。重试沿用原任务 ID 和代码提交，已有成功结果会参与重新融合。旧的规则任务若没有保存检测器原始结果，会重新计算该结果。取消与重试成功均返回统一成功响应，前端可继续轮询原任务详情。

**可取消状态：** `PENDING`、`PREPROCESSING`、`REVIEWING`。其他状态返回 `42201`。

**可重试状态：** `FAILED`、`CANCELLED`；或任务 `COMPLETED` 且存在 `FAILED` 的 Agent。

**GET /api/review-tasks/{taskId}/logs 响应 `data.records[]`：**

```json
{
  "stage": "AGENT",
  "level": "WARN",
  "agentName": "SecurityAgent",
  "message": "模型返回空内容，第 1 次重试",
  "createdAt": "2026-12-13T16:45:12+08:00"
}
```

**约定：** 日志 `message` 不含敏感值（§3.5 凭据规范）。

### 3.6 问题

#### GET /api/review-tasks/{taskId}/issues

**查询参数：** `current`、`pageSize`、`severity`、`category`、`status`、`filePath`

**响应 `data.records[]`：**

```json
{
  "issueId": 88,
  "filePath": "src/main/java/com/demo/OrderService.java",
  "startLine": 42,
  "endLine": 45,
  "category": "SECURITY",
  "severity": "CRITICAL",
  "title": "SQL 字符串拼接导致注入风险",
  "confidence": 0.85,
  "status": "OPEN",
  "verifyFlag": "VERIFIED",
  "conflictFlag": 0,
  "ruleId": null,
  "sourceAgents": ["SecurityAgent", "BugAgent"]
}
```

**`ruleId`：** 规则模式下为 PMD 规则名（如 `NullAssignment`）或 Checkstyle 检查类全限定名（如 `com.puppycrawl.tools.checkstyle.checks.coding.PackageDeclarationCheck`），AI 模式为 `null`。

**筛选与排序约定：**

| 项 | 约定 |
|---|---|
| 大小写 | 筛选值不区分大小写，服务端转大写后校验 |
| 非法取值 | `severity`、`category`、`status` 取值非法时返回 `40001` |
| `filePath` | 包含匹配，传 `OrderService` 可命中 `src/main/java/OrderService.java` |
| 排序 | 按严重程度从高到低（CRITICAL → INFO），同级按 `issueId` 升序，保证分页稳定 |

#### GET /api/issues/{issueId}

**响应 `data`：**

```json
{
  "issueId": 88,
  "taskId": 21,
  "filePath": "src/main/java/com/demo/OrderService.java",
  "startLine": 42,
  "endLine": 45,
  "category": "SECURITY",
  "severity": "CRITICAL",
  "title": "SQL 字符串拼接导致注入风险",
  "description": "第 42 行将用户输入直接拼接到 SQL 语句中，攻击者可通过构造输入执行任意 SQL。",
  "evidence": "String sql = \"SELECT * FROM t_order WHERE id = \" + orderId;",
  "suggestion": "使用 PreparedStatement 参数化查询：String sql = \"SELECT * FROM t_order WHERE id = ?\";",
  "confidence": 0.85,
  "status": "OPEN",
  "verifyFlag": "VERIFIED",
  "conflictFlag": 0,
  "ruleId": null,
  "sources": [
    { "agentName": "SecurityAgent", "rawIssueJson": "{...}" },
    { "agentName": "BugAgent", "rawIssueJson": "{...}" }
  ],
  "createdAt": "2026-12-13T16:45:19+08:00"
}
```

**约定：** `verifyFlag != VERIFIED` 或 `confidence < 0.6` 时，前端须显示"待人工确认"标识（NFR-17）。

#### PATCH /api/issues/{issueId}/status

**请求：** `{ "status": "FALSE_POSITIVE" }`

**取值：** `OPEN` / `CONFIRMED` / `FALSE_POSITIVE` / `FIXED`

**响应 `data`：** `{ "issueId": 88, "status": "FALSE_POSITIVE", "statusUpdatedAt": "..." }`

**错误：** `40301` 问题不属于当前用户；`40404` 问题不存在；`40001` 状态取值非法

### 3.7 报告

#### GET /api/reports

历史报告查询（FR-62、FR-65）。

**查询参数：** `current`、`pageSize`、`projectId`、`taskId`、`from`、`to`

- `from` / `to` 为 `yyyy-MM-dd`，按报告生成日期过滤，含端点当天；
- 只返回当前用户创建的报告。

**响应 `data.records[]`：**

```json
{
  "reportId": 12,
  "taskId": 21,
  "projectId": 5,
  "projectName": "订单服务",
  "reviewMode": "AI",
  "conclusion": "WARN",
  "summary": "本次评审（AI 模式）覆盖 18 个 Java 文件……",
  "issueCount": 14,
  "generatedAt": "2026-12-13T16:45:19+08:00"
}
```

**错误：** `40001`（`from` 晚于 `to`）

#### GET /api/reports/{taskId}

**响应 `data`：**

```json
{
  "taskId": 21,
  "reviewMode": "AI",
  "conclusion": "WARN",
  "summary": "本次评审覆盖 18 个 Java 文件，发现 14 个问题，其中高危 3 个。",
  "coverageNote": null,
  "statistics": {
    "total": 14,
    "bySeverity": { "CRITICAL": 1, "HIGH": 2, "MEDIUM": 6, "LOW": 4, "INFO": 1 },
    "byCategory": { "BUG": 4, "SECURITY": 3, "PERFORMANCE": 2, "QUALITY": 5 },
    "byAgent": { "BugAgent": 4, "SecurityAgent": 3, "PerformanceAgent": 2, "QualityAgent": 5 }
  },
  "generatedAt": "2026-12-13T16:45:19+08:00"
}
```

**`coverageNote` 示例（部分 Agent 失败时）：**

```
本次评审未覆盖以下维度：PerformanceAgent（执行失败，原因：AGENT_TIMEOUT）。
已覆盖维度的结果完整有效。
```

**错误：** `40301` `40405`（任务未完成或报告未生成）

#### GET /api/reports/{taskId}/export

**查询参数：** `format` = `md`（默认）| `pdf`

**响应：** 文件流

| 格式 | Content-Type | 文件名 |
|---|---|---|
| `md` | `text/markdown; charset=utf-8` | `review-report-{taskId}.md` |
| `pdf` | `application/pdf` | `review-report-{taskId}.pdf` |

**错误：** `40301` `40405` `40001`（format 非法）

> **PDF 导出现状（阶段 5）：** `format=pdf` 返回 `50001` 并提示"PDF 导出尚未实现，请使用 format=md"。原因：PDF 需中文字体，字体可用性依赖部署环境，留待后续阶段处理。Markdown 导出已实现并通过测试。

### 3.8 统计

| 方法 | 路径 | 响应 `data` 要点 |
|---|---|---|
| GET | `/api/dashboard/summary` | `projectCount`、`taskCount`、`issueCount`、`recentTasks[]` |
| GET | `/api/dashboard/tasks` | `total`、`successCount`、`failedCount`、`byMode{RULE,AI}` |
| GET | `/api/dashboard/issues` | `bySeverity`、`byCategory`、`byStatus` |
| GET | `/api/dashboard/agents` | 各 Agent 的 `executionCount`、`successRate`、`avgDurationMs`、`issueCount` |
| GET | `/api/dashboard/trends` | 按日聚合的 `taskCount`、`issueCount`；参数 `days`（默认 30，≤ 365） |

**约定：** 所有统计只统计当前用户的数据；`byMode` 用于对比两种模式的使用情况。

| 项 | 约定 |
|---|---|
| 维度键 | `byMode` 固定含 `RULE`、`AI`；`bySeverity`、`byCategory`、`byStatus` 固定含全部取值，无数据时为 `0` |
| `trends` | `days` 默认 30，取值 1—365，越界返回 `40001`；返回按日升序的连续日期，无数据的日期补 `0` |
| `agents` | `successRate` 保留两位小数；`avgDurationMs` 仅统计有耗时的执行记录，无数据时为 `null`；`issueCount` 按来源分别计数，多来源问题会被多个 Agent 各计一次 |
| `recentTasks` | 最多 5 条，按创建时间倒序 |

### 3.9 评审设置

| 方法 | 路径 | 权限 | 说明 |
|---|---|---|---|
| GET | `/api/admin/model-config` | 登录 | 查询服务端默认 GLM 配置与密钥状态 |
| GET | `/api/admin/review-mode` | 登录 | 查询默认模式、当前账号所选模型及其可用性 |
| GET | `/api/admin/review-model` | 登录 | 读取当前账号的模型与各提供方密钥状态 |
| PUT | `/api/admin/review-model` | 登录 | 保存当前账号的提供方、模型及可选个人密钥 |

**GET /api/admin/model-config 响应 `data`：**

```json
{
  "provider": "GLM",
  "baseUrl": "https://open.bigmodel.cn/api/paas/v4",
  "model": "glm-4-flash",
  "apiKeyConfigured": true
}
```

`apiKeyConfigured` 仅表示服务端默认 GLM 密钥是否可用。

`PUT /api/admin/review-model` 接受 `provider`（`GLM`、`DEEPSEEK` 或 `OPENAI`）与 `model`。提供 `apiKey` 会新增或替换该提供方的个人密钥。省略或留空会保留原值，`removeApiKey: true` 会移除该提供方的个人密钥。设置密钥和移除密钥不能同时请求。GET 与 PUT 响应均包含 `selected` 和 `providers`。`selected` 包含 `provider`、`model`；`providers[]` 包含 `provider`、`credential`（默认环境变量名称）、`configured` 和 `personalKey`。响应不返回密钥正文。

**GET /api/admin/review-mode 响应 `data`：**

```json
{
  "defaultReviewMode": "AI",
  "aiModeAvailable": true,
  "aiModeUnavailableReason": "",
  "provider": "GLM",
  "model": "glm-4-flash",
  "ruleModeAvailable": true
}
```

**错误：** `40101` 登录失效或未登录，`40001` 配置值不合法

---

## 4. 服务间接口契约

### 4.1 Java → Python

**任务请求认证：** `X-Shared-Secret: <AI_SERVICE_SHARED_SECRET>`。Java 提交评审时可额外发送 `X-Review-Api-Key`，供本次执行使用。健康检查可在回环地址直接访问。

#### POST /internal/reviews

**请求：**

```json
{
  "taskId": 21,
  "reviewMode": "AI",
  "storagePath": "submissions/5",
  "files": [
    { "fileId": 12, "filePath": "src/main/java/com/demo/OrderService.java", "lineCount": 245 }
  ],
  "agents": ["BugAgent", "SecurityAgent", "PerformanceAgent", "QualityAgent"],
  "severityFilter": ["CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO"]
}
```

**响应：**

```json
{ "accepted": true, "taskId": 21 }
```

**错误：** `401` 共享密钥错误；`400` 请求格式错误；`503` 服务繁忙

#### GET /internal/reviews/{taskId}

**Java 侧每 1 秒轮询此接口**，取进度与结果。

**执行中响应（`stage` ≠ `DONE` / `FAILED`）：**

```json
{
  "taskId": 21,
  "stage": "REVIEWING",
  "agents": [
    { "agentName": "BugAgent", "detectorType": "LLM", "status": "SUCCESS",
      "attemptCount": 1, "durationMs": 15230,
      "promptTokens": 5230, "completionTokens": 812,
      "errorCode": null, "errorMessage": null },
    { "agentName": "SecurityAgent", "detectorType": "LLM", "status": "RUNNING",
      "attemptCount": 1, "durationMs": null,
      "promptTokens": null, "completionTokens": null,
      "errorCode": null, "errorMessage": null }
  ]
}
```

**完成响应（`stage` = `DONE`）：**

```json
{
  "taskId": 21,
  "stage": "DONE",
  "durationMs": 18420,
  "agents": [
    {
      "agentName": "BugAgent",
      "detectorType": "LLM",
      "status": "SUCCESS",
      "attemptCount": 1,
      "durationMs": 15230,
      "promptTokens": 5230,
      "completionTokens": 812,
      "errorCode": null,
      "errorMessage": null,
      "rawResult": "[{\"line\":42,...}]"
    }
  ]
}
```

**失败响应（`stage` = `FAILED`）：**

```json
{
  "taskId": 21,
  "stage": "FAILED",
  "errorCode": "ALL_AGENTS_FAILED",
  "errorMessage": "全部 4 个 Agent 执行失败",
  "durationMs": 121000,
  "agents": [ ]
}
```

**约定：**
- `rawResult` 为 Agent 的**原始模型输出**，Java 侧据此做解析、校验、归一化、证据核验、去重、冲突标记（融合在 Java 侧）；
- **Python 不做融合、不写库、不回调**；
- `rawResult` **不得包含 API Key**；
- Java 轮询超过 `TASK_TIMEOUT_SECONDS` 未见 `DONE`/`FAILED` 时，将任务置为 `FAILED`（`error_code=TASK_TIMEOUT`）。

#### POST /internal/reviews/{taskId}/cancel

**响应：** `{ "accepted": true }`

运行中的任务取消后，Python 停止处理后续分块，并丢弃已取消的执行结果。Java 取走最终结果后也调用此接口释放服务端暂存。

重试由 Java 发起。Java 使用新的内部执行 ID 调用 `POST /internal/reviews`，原对外任务 ID 保持一致。

#### GET /internal/health

**响应：**

```json
{
  "status": "UP",
  "aiModeAvailable": true,
  "glmBaseUrl": "https://open.bigmodel.cn/api/paas/v4",
  "glmModel": "glm-4-flash"
}
```

> **不返回 `apiKey`。**

### 4.2 回调接口（已废弃）

> **【架构调整】** 融合逻辑移到 Java 侧后，**Python 不再回调 Java**。
>
> 原设计的三个回调接口（`/internal/callbacks/task-status`、`/agent-status`、`/result`）**全部废弃**，原因：
>
> | 取消的复杂度 | 说明 |
> |---|---|
> | 回调幂等（`seq` 去重） | 不需要——轮询是拉模式 |
> | 回调重试（指数退避 3 次） | 不需要 |
> | 回调失败补偿 | 不需要 |
> | 跨服务写库 | 不需要——只有 Java 写数据库 |
>
> **现行方案：** Java 轮询 `GET /internal/reviews/{taskId}`（§4.1），取回各 Agent 的 `rawResult` 后，**在 Java 侧完成解析、校验、归一化、证据核验、去重、冲突标记与报告生成**，再落库。
>
> 详见 [`01-技术可行性与详细设计.md`](01-技术可行性与详细设计.md) §8、§9.5。

---

## 5. 接口与需求对应

| 接口组 | 需求编号 |
|---|---|
| `/api/auth/*` | FR-01—FR-03 |
| `/api/users/me*` | FR-05、FR-06 |
| `/api/projects*` | FR-08—FR-14 |
| `/api/submissions/*` | FR-15—FR-21 |
| `/api/review-tasks`（POST） | FR-24—FR-28、FR-42、U-02 |
| `/api/review-tasks/*` | FR-43—FR-50 |
| `/api/review-tasks/{id}/issues`、`/api/issues/*` | FR-51—FR-58 |
| `/api/reports/*` | FR-59—FR-66 |
| `/api/dashboard/*` | FR-67—FR-71 |
| `/api/admin/*` | FR-07、FR-29、FR-72、FR-73、U-02 |
| `/internal/reviews*` | NFR-21、AD-04、DP-01 状态同步（Java 轮询） |

---

## 6. 契约变更规则

| 规则 | 说明 |
|---|---|
| 文档先行 | 接口变更先改本文，再改代码 |
| 向后兼容 | 已发布接口不删字段、不改字段语义；新增字段须可选 |
| 错误码不复用 | 废弃的错误码不再分配给新含义 |
| 同步更新 | 实现与本文不一致时，必须在阶段验收前修正其中一方 |
| 敏感信息 | 任何接口响应与服务间通信内容都不得包含密钥、密码、连接串口令 |
