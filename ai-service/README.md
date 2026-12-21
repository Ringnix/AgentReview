# ai-service —— Python FastAPI AI 服务

## 职责

使用 LangChain 调用模型和渲染提示词，使用 LangGraph 并行执行专业 Agent，产出原始结果（`raw_result`）。

ZIP 的项目阶段通过 Tree-sitter 建立静态索引并抽样分析。Java 负责最终业务校验、主证据核验、融合、去重、报告生成和落库。

## 目录结构

```text
ai-service/
├── app/
│   ├── config.py          pydantic-settings 加载环境变量
│   ├── models.py          Pydantic 请求/响应模型
│   ├── agents.py          4 个专业 Agent 的角色与 ChatPromptTemplate
│   ├── llm.py             ChatOpenAI 模型适配层与离线 Mock
│   ├── output.py          JSON 解码和逐条字段预校验
│   ├── errors.py          可对外报告的模型错误
│   ├── orchestrator.py    LangGraph 工作流与 TaskStore
│   ├── project_context.py Tree-sitter 项目索引和语言指导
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

`StateGraph` 使用动态 `Send` 分发本次选择的 Agent，最多四路并行。Agent 逐个发布运行状态和结果，最终按固定顺序返回。模型请求由 Tenacity 统一重试，底层 SDK 的重试关闭。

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

毕设分支的变更分析可通过 `CHANGE_REPOSITORY_ROOT` 启用。目录的直接子目录可作为本机 Git 仓库导入。配置与验证见[变更影响分析](../docs/毕业设计/README.md)。

在 Windows 上可用项目根目录的 AgentReview.bat 一起启动前端、Java 和 AI 服务。批处理入口优先使用系统自带的 Windows PowerShell 5.1。先在 ai-service 中创建虚拟环境并安装依赖。

```bash
python -m venv .venv
./.venv/Scripts/python.exe -m pip install -r requirements.txt
./.venv/Scripts/python.exe -m uvicorn app.main:app --host 127.0.0.1 --port 8000
```

> **注意：** 通过虚拟环境的 Python 安装依赖和启动服务。

## 测试

```bash
./.venv/Scripts/python.exe -m pytest -q
```

默认测试使用 Mock 模型或本地 HTTP 模拟。真实调用需设置 `AGENTREVIEW_TEST_PROVIDERS=1`、对应的提供方 API Key 和 `AGENTREVIEW_SMOKE_<提供方>_MODEL`，再运行 `python -m pytest -q tests/test_provider_smoke.py`。未配置的提供方会跳过。

## 约定

- 模型调用经过统一适配层（`llm.py`），替换模型不影响业务代码
- Python 预校验 JSON 结构和字段，Java 负责最终校验。混合输出保留有效条目，在日志和原始结果的 `rejected_issue_count` 中记录丢弃条数。全为无效条目时报告 `INVALID_SCHEMA`。
- 个人 Key 仅在模型适配器运行时使用。模型调用和工作流的 LangSmith tracing 均关闭。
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

## 多语言与 ZIP 项目上下文

启动前通过 requirements.txt 安装所需依赖。tree-sitter-language-pack 0.13.0 随安装包提供所需语法，评审时离线解析语法树，提取导入、声明和入口，按唯一的候选模块连接文件。跨文件关系为静态推断，动态加载、别名和生成代码可能缺失。四个专业 Agent 处理源文件与测试文件。ZIP AI 任务在专业 Agent 汇合后运行 ProjectAnalysisAgent，使用有界原文窗口和既有发现，检查跨文件契约。项目发现需要至少两个不同文件的可验证位置。
