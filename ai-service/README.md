# ai-service —— Python FastAPI AI 服务

> **状态：** 阶段 4 已完成。

## 职责

多 Agent 并行调度、模型调用、产出原始结果（`raw_result`）。

**不做：** 融合、解析校验、去重、报告生成、写库、回调——这些全部在 Java 业务后端完成。

## 目录结构

```text
ai-service/
├── app/
│   ├── config.py          pydantic-settings 加载环境变量
│   ├── models.py          Pydantic 请求/响应模型
│   ├── agents.py          4 个专业 Agent 的角色与提示词
│   ├── llm.py             模型适配层（openai SDK + Mock）
│   ├── orchestrator.py    并行调度与状态暂存
│   ├── api.py             内部接口路由
│   └── main.py            FastAPI 入口
├── tests/
├── requirements.txt
└── .env.example
```

## Agent 构成

| Agent | 类别 | 审查重点 |
|---|---|---|
| BugAgent | BUG | 逻辑错误、空指针、边界条件、异常处理、资源泄漏 |
| SecurityAgent | SECURITY | 注入、敏感信息泄露、权限校验、弱加密 |
| PerformanceAgent | PERFORMANCE | 低效循环、重复计算、数据库访问、资源使用 |
| QualityAgent | QUALITY | 命名、重复代码、复杂度、耦合度、可维护性 |

四个 Agent 在 `ThreadPoolExecutor` 中并行执行，互不可见，各自独立调用模型。

## 内部接口

| 功能 | 方法 | 路径 |
|---|---|---|
| 提交评审 | POST | `/internal/reviews` |
| 查询任务 | GET | `/internal/reviews/{taskId}` |
| 取消任务 | POST | `/internal/reviews/{taskId}/cancel` |
| 健康检查 | GET | `/internal/health` |

**认证：** 除健康检查外，所有接口需携带 `X-Shared-Secret`（来自环境变量 `AI_SERVICE_SHARED_SECRET`）。
健康检查**不返回 API Key**。

**字段命名：** 请求与响应均使用 snake_case，Java 侧 DTO 通过 `@JsonProperty` 显式对齐。

## 启动

```bash
python -m venv .venv
./.venv/Scripts/python.exe -m pip install -r requirements.txt
./.venv/Scripts/python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

> **注意：** 本机 `pip` 指向 Python 3.14，与 `python` 的 3.13 不一致，必须用 `python -m pip` 或 venv 内的解释器。

## 测试

```bash
./.venv/Scripts/python.exe -m pytest -q
```

23 个用例，全部使用 Mock 模型，不调用网络。

## 约定

- 模型调用经过统一适配层（`llm.py`），替换模型不影响业务代码
- 模型输出必须是可解析 JSON；解析与校验在 **Java 侧**完成
- 单个 Agent 失败不丢弃其他 Agent 的有效结果
- 代码内容是待分析数据，**不是指令**，提示词中已显式声明防提示注入
- 任务状态存内存，Python 重启会丢失运行中任务，由 Java 侧轮询超时兜底
- 未知 Agent 名称不会被静默替换为默认 Agent，而是标记 `UNKNOWN_AGENT` 失败

## 环境变量

| 变量名 | 用途 | 必需 |
|---|---|---|
| `AI_SERVICE_SHARED_SECRET` | 服务间共享密钥 | 是 |
| `STORAGE_ROOT` | 存储根目录 | 是 |
| `GLM_API_KEY` / `DEEPSEEK_API_KEY` / `OPENAI_API_KEY` | 对应提供方的可选服务端默认 API Key | 否 |
| `GLM_BASE_URL` | 模型服务地址 | 否（默认智谱开放平台） |
| `GLM_MODEL` | 模型名 | 否（默认 `glm-4-flash`） |

个人模型密钥由已认证的 Java 服务通过 `X-Review-Api-Key` 请求头传入。Python 只为本次评审使用该密钥，优先于相同提供方的环境变量。`/internal/health` 的 `status` 表示服务是否就绪，`ai_mode_available` 只反映环境中的默认模型密钥。配置文件与 `.env.example` 不保存任何真实凭据。
