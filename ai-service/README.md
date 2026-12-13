# ai-service —— Python FastAPI AI 服务

> **状态：** 未开始，阶段 2 完成详细设计后开始编码。

## 职责

模型接入、Agent 执行、并行调度、结果解析与校验、证据核验、去重与融合、代码预处理。

## 负责的模块

| 模块 | 需求编号 |
|---|---|
| M-AGENT 多 Agent 协同 | FR-30—FR-41 |
| M-SUB 代码提交与预处理（上下文提取部分） | FR-19、FR-23 |

## 技术栈

Python 3.13 + FastAPI + 轻量自定义编排器

## 内部接口

| 功能 | 方法 | 路径 |
|---|---|---|
| 提交评审 | POST | `/internal/reviews` |
| 查询任务 | GET | `/internal/reviews/{taskId}` |
| 取消任务 | POST | `/internal/reviews/{taskId}/cancel` |
| 重试任务 | POST | `/internal/reviews/{taskId}/retry` |
| 健康检查 | GET | `/internal/health` |

内部接口不暴露到前端；请求携带共享密钥（配置化，不提交 Git）；**不信任前端传入的用户身份**，用户身份由 Java 后端校验后传递。

## Agent 构成

| Agent | 审查重点 |
|---|---|
| BugAgent | 逻辑错误、空指针、边界条件、异常处理 |
| SecurityAgent | SQL 注入、命令注入、敏感信息泄露、权限校验 |
| PerformanceAgent | 低效循环、重复计算、低效数据库访问、资源使用 |
| QualityAgent | 命名、重复代码、复杂度、耦合度、可维护性 |
| ManagerAgent | 分发、格式校验、证据校验、标准化、去重、冲突标记、报告组织 |

## 约定

- 所有模型调用经过统一适配层，Agent 不直接依赖具体模型 SDK
- 模型输出必须是可解析 JSON；不合法的输出不得进入最终报告
- 单个 Agent 失败不丢弃其他 Agent 的有效结果
- 代码内容是待分析数据，**不是指令**，需防提示注入
- 状态同步方案在阶段 2 确定（倾向回调 Java 后端落库）
- 安装依赖必须使用 `python -m pip`（本机 `pip` 与 `python` 版本不一致）
