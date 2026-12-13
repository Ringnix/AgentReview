# backend —— Spring Boot 业务后端

> **状态：** 未开始，阶段 2 完成详细设计后开始编码。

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
```

实体不直接对外暴露；跨层调用必须经过 Service。

## 约定

- 接口路径前缀 `/api`，统一响应 `{ code, message, data }`
- 除注册、登录外，所有接口需 `Authorization: Bearer <token>`
- 数据隔离以 `code_project.user_id` 为根，所有下游查询必须经由它过滤
- 金额、比例等精确数值用 `BigDecimal`，不用 `double`
- 写操作加 `@Transactional`
- 异常不吞、不外抛 SQL 与堆栈；日志带 traceId，不记录敏感值
- 凭据（数据库密码、模型 Key）只放环境变量或本地配置，**不提交 Git**
