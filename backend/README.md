# backend —— Spring Boot 业务后端

后端包含认证、项目、提交、双模式评审、任务取消与重试、问题反馈、报告和统计。Windows 使用根目录的 AgentReview.bat 一体启停。批处理入口优先使用系统自带的 Windows PowerShell 5.1。backend/start.bat、backend/start-ai.bat 和 backend/stop.bat 是指向同一入口的后端快捷方式。首次部署参见[部署说明](../docs/综合拓展/07-部署与验收.md)。

一体入口可启动匹配的 Windows MySQL 服务，可能需要确认管理员提示。使用后端快捷方式时，先启动 MySQL 并初始化应用库。

## 职责

用户与权限、项目管理、代码提交校验与存储、评审任务管理、问题管理、报告生成与导出、统计、系统管理。

## 负责的模块

| 模块 | 需求编号 |
|---|---|
| M-AUTH 用户与权限 | FR-01—FR-07 |
| M-PROJ 项目管理 | FR-08—FR-14 |
| M-SUB 代码提交与预处理（校验与存储部分） | FR-15—FR-23 |
| M-CFG 评审配置 | FR-24—FR-29 |
| M-TASK 任务管理（对外接口部分） | FR-42—FR-50 |
| M-ISSUE 问题管理 | FR-51—FR-58 |
| M-RPT 报告与历史 | FR-59—FR-66 |
| M-STAT 统计与系统管理 | FR-67—FR-75 |

## 技术栈

Java 17（编译目标）+ Spring Boot 3.4 + Spring Security + MyBatis-Plus + MySQL 8.0

## 分层约定

```text
controller  → 只做参数校验与响应封装
service     → 业务逻辑
mapper      → 数据访问（MyBatis-Plus）
entity      → 数据库实体
dto         → 请求入参
vo          → 响应出参
detector    → 检测器（PMD / Checkstyle / 组合）
fusion      → 融合链路（解析、归一化、证据核验、去重、冲突、报告）
task        → 任务执行器与 AI 模式执行器
client      → Python AI 服务客户端
```

实体不直接对外暴露；跨层调用必须经过 Service。

## 约定

- 接口路径前缀 `/api`，统一响应 `{ code, message, data }`
- 除注册、登录外，所有接口需 `Authorization: Bearer <token>`
- 数据隔离：项目类资源以 `code_project.user_id` 为根；任务、问题、报告、统计以 `review_task.created_by` 为根，跨表聚合用子查询或 JOIN 带上该条件
- 金额、比例等精确数值用 `BigDecimal`，不用 `double`
- 写操作加 `@Transactional`
- 异常不吞、不外抛 SQL 与堆栈；日志带 traceId，不记录敏感值
- 数据库密码、JWT 签名密钥和服务间共享密钥通过环境变量配置。个人模型 Key 按账号和提供方加密写入 `review_credential`，同提供方的环境变量作为可选默认值。
- 统计聚合统一走 `DashboardMapper` 的参数化 `@Select`，不在 Java 侧全量加载后统计

## 多语言提交与报告

JGit 6.10.1 用于匹配 ZIP 内各级 .gitignore。Commons Compress 读取 ZIP 中央目录并限制文件、路径和解压体积。服务启动时由 Liquibase 管理数据结构。文件缺少分类元数据时根据 isJava 解释。上传结果包含 reviewableFileCount，清单展示语言、类别、置信度和排除原因。RULE 仅覆盖 Java。未关联任务的提交可撤销；已关联任务的提交保留为评审依据。支持语言、范围和内部 AI 请求见 [API 契约](../docs/综合拓展/02-API契约与错误码.md)。
