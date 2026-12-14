# AgentReview 前端

Vue 3、Vite、Axios 和 Vue Router。界面样式采用 Uiverse 表单与控件、React Bits 动画的 Vue 适配。应用以 HTML 表单、表格和对话框实现原生交互，Lucide 提供图标资源。前端通过同源 `/api` 访问 Java 后端，AI 模式由 Java 转发给 Python 服务。

系统设置可为当前账号保存智谱 GLM、DeepSeek 或 OpenAI 的模型 ID 和 API Key。个人密钥按账号与提供方加密保存，优先于可选的同提供方服务端默认密钥。新任务保留创建时的提供方和模型 ID，同一任务重试时使用该提供方的当前凭据。

## 启动

先按[项目说明](../README.md)启动 Java 后端和 MySQL。使用 AI 模式时，再启动 Python 服务，并在系统设置中填写个人 API Key，或使用已配置的服务端默认密钥。

```powershell
npm ci
npm run dev
```

访问 Vite 输出的本地地址，注册测试账号即可进入工作台。开发和本地预览默认代理到 `http://127.0.0.1:8080`。后端使用其他端口时，可在启动前设置 `AGENTREVIEW_API_TARGET`。

```powershell
$env:AGENTREVIEW_API_TARGET = 'http://127.0.0.1:8080'
npm run build
npm run preview
```

生产构建输出到 `dist/`。部署时将 `/api/*` 转发到 Java，使其他前端路由回退到 `index.html`，以支持直接打开和刷新详情页。

## 职责

页面展示、表单交互、任务进度轮询、报告展示与导出入口。

## 页面组

| 页面 | 主要功能 | 对应需求 |
|---|---|---|
| 首页概览 | 项目数、任务数、问题数、近期活动 | FR-67 |
| 项目管理 | 项目列表、创建、详情、编辑、单项和批量删除、评审历史 | FR-08—FR-14 |
| 发起评审 | 代码上传（ZIP / 文件 / 片段）、评审配置、发起任务 | FR-15—FR-29、FR-42 |
| 任务中心 | 任务列表、进度、Agent 执行状态、失败原因、取消、整任务或单维度重试、仅重试汇总、日志 | FR-43—FR-50 |
| 评审结果 | 问题列表、详情、文件行号定位、筛选、状态反馈 | FR-51—FR-58 |
| 报告与历史 | 报告概览与详情、Markdown 导出、关键词和日期范围筛选 | FR-59—FR-65 |
| 系统设置 | 个人资料、修改密码、评审模式可用性、个人 AI 模型配置 | FR-05、FR-06、FR-29、FR-72 |

项目、任务、问题和报告列表支持整行进入详情。批量删除支持全选本页和全部匹配项目，有评审记录的项目会保留并提示原因。列表触及滚动边界后由页面接续滚动。站内导航、弹窗和展开组件支持过渡与系统减少动态效果设置。

## 浏览器验收

以独立的测试数据库运行后端，再安装 Chromium 并运行 Playwright。测试会创建账号和项目记录。

```powershell
npx playwright install chromium
npm run test:e2e
```

如果本机已经安装 Edge，可设置 `PLAYWRIGHT_CHANNEL=msedge`。配置真实 GLM 且启动 Python 后，设置 `AGENTREVIEW_TEST_AI=1` 来额外执行真实 AI 的取消与重试测试。

当前后端支持 Markdown 导出和个人 AI 模型配置。任务日志可在任务中心查看。PDF 导出、报告对比与系统级日志仍待扩展。

## 约定

- 与后端只通过 HTTP REST 通信，接口前缀 `/api`
- 统一响应 `{ code, message, data }`，按 `code` 判断成功与否
- 任务状态用轮询获取（间隔不小于 1 秒），不使用 WebSocket
- 报告需展示评审覆盖范围说明（部分 Agent 失败时显著提示）
- 低置信度与证据不可验证的问题需有"待人工确认"标识
- 登录令牌保存在当前浏览器标签页的会话存储，退出或登录失效时清除。个人 API Key 经认证请求提交，接口只返回配置状态。
