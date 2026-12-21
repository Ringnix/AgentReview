# AgentReview 多智能体代码评审系统

AgentReview 支持源码文件、代码片段和 ZIP 项目。选择文件或 ZIP 后自动上传，用户可在评审前移除选中的上传条目，并查看文件分类与排除原因，按文件或目录选择评审范围，在结果中核对位置、证据与建议，并导出 Markdown 报告。

毕设分支增加[变更影响](docs/毕业设计/README.md)页面。配置 `CHANGE_REPOSITORY_ROOT` 后可以导入本机已有的 Git 仓库，比较提交差异并查看反向依赖路径。

| 模式 | 适用范围 | 执行方式 |
|---|---|---|
| RULE | Java | PMD 和 Checkstyle 在本机静态检查 |
| AI | 18 个语言标识，含 JSX、TSX 和 Vue | LangChain 调用用户选择的 GLM、DeepSeek 或 OpenAI 模型，LangGraph 并行调度四个专业 Agent |
| ZIP 项目级 AI | 混合语言项目 | Tree-sitter 建立静态索引，项目 Agent 在专业评审后抽样检查跨文件关系 |

Vue 通过同源 API 访问 Spring Boot，列表删除和回弹动画使用 Motion。Java 管理账号、项目、任务、证据核验、结果融合和报告。FastAPI 提供模型调用与 Agent 调度。MySQL 保存业务数据，由 Liquibase 管理结构。

## 运行

本地环境使用 JDK 21、Maven 3.9、MySQL 8、Node.js 22.12+ 和 Python 3.13。Windows 批处理优先使用系统自带的 Windows PowerShell 5.1，也兼容 PowerShell 7。数据库、凭据、代理地址和启动顺序见[部署与验收](docs/综合拓展/07-部署与验收.md)。

- 双击根目录的 AgentReview.bat 启停。源码版访问 http://127.0.0.1:5173，运行包访问 http://127.0.0.1:4173。命令行可用 AgentReview.bat start 或 AgentReview.bat stop 指定操作。
- 一体入口会连接已有的 MySQL，必要时尝试启动匹配的 Windows MySQL 服务。Windows 可能弹出管理员确认。应用退出后，Windows MySQL 服务继续运行。独立安装可用 `MYSQL_DEFAULTS_FILE` 指定已有的 `my.ini`。
- 分组件启动使用 backend/start.bat 与 frontend/start.bat，预览地址为 http://127.0.0.1:4173。backend/start-ai.bat 同时启动 Python AI 服务。
- Java 端口为 8080，OpenAPI 入口为 /api-docs，Swagger UI 为 /swagger-ui.html。回环地址的 Python 端口为 8000。

## 文档

| 领域 | 资料 |
|---|---|
| 操作与运行 | [部署与验收](docs/综合拓展/07-部署与验收.md) · [演示提纲](docs/综合拓展/08-演示流程与答辩提纲.md) |
| 设计与接口 | [需求与概要设计](docs/专项设计/01-需求分析与概要设计.md) · [详细设计](docs/综合拓展/01-技术可行性与详细设计.md) · [API 契约](docs/综合拓展/02-API契约与错误码.md) · [Agent 和输出 Schema](docs/综合拓展/03-Agent设计与输出Schema.md) |
| 验证与实验 | [测试报告](docs/综合拓展/04-测试用例与测试报告.md) · [对照实验](docs/综合拓展/05-多Agent效果实验.md) |
| 课程报告 | [专项设计](docs/专项设计/03-专项设计报告.docx) · [综合拓展](docs/综合拓展/06-综合拓展报告.docx) · [交付索引与验收范围](docs/综合拓展/README.md) |
| 模块说明 | [Java 后端](backend/README.md) · [Python AI 服务](ai-service/README.md) · [Vue 前端](frontend/README.md) |

仓库维护约定见 [AGENTS.md](AGENTS.md)。
