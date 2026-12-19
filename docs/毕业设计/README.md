# 基于多智能体的软件变更影响分析系统设计与实现

Design and Implementation of a Multi-Agent-Based Software Change Impact Analysis System

## 实现范围

沿用双设平台的多语言文件索引、智能体调度和证据核验。毕设以 Git 提交对为输入，定位本次变更，追溯依赖传播路径，给出候选测试及风险理由。双设基线为 a0db520。

| 模块 | 设计与验收目标 |
|---|---|
| 仓库与版本 | 读取仓库、分支和提交，记录明确的基准与目标版本。可区分新增、删除、修改和重命名。 |
| 变更定位 | 将差异行映射到声明、文件和模块，删除内容可从基准版本复查。 |
| 依赖和测试影响 | 沿反向依赖定位候选模块和测试，记录传播路径以及未解析的关系。 |
| 多智能体 | 复用专业评审，补充影响解释与测试建议，统一核验结论所引用的位置与证据。 |
| 风险和报告 | 展示路径、候选测试、风险理由和覆盖范围。历史按提交对查询，可比较不同版本的分析结果。 |

当前实现提供命令行原型和「变更影响」页面。网页可以导入已配置目录中的本机 Git 仓库，选择两个提交，查看新增、删除、修改或重命名，并打开文件查看原行号、新行号及对应源码。基准和目标版本分别执行反向导入分析，显示传播路径及导入行号。删除文件的依赖可在基准侧核对。

### 本机运行与接口

1. 在启动模型分析服务前设置 `CHANGE_REPOSITORY_ROOT` 为绝对目录，例如 `D:/review-repositories`。
2. 把已经获取的可信 Git 仓库放为该目录的直接子目录，例如 `D:/review-repositories/AgentReview`。目录需含普通 `.git` 子目录。应仅存放允许本机登录账号读取的仓库。
3. 启动前端、Java 和 Python。登录后进入「变更影响」，填入 `AgentReview`，导入并选择基准提交和目标提交。功能不需要模型 API 密钥。

Java 提供已认证的 `POST /api/change-impact/import`、`/compare`、`/lines`，并通过共享密钥转发到 Python 的同名内部端点。导入请求传 `repository` 目录名，比较增加 `base`、`target` 两个完整提交 ID，行级查看再增加 `index`（变更文件在比较结果中的零基索引）。Git 读取提交对象，未提交文件不进入比较。

导入列出各本地分支和当前 HEAD 可达的最近 100 条提交。单次比较最多 500 个变更文件，单文件展示最多前 600 行差异。索引入口识别 Java、Python、JavaScript、TypeScript，每侧最多索引 200 个文件，每文件最多 128 KiB，反向依赖深度为 2。超出索引范围的变更会出现在页面的覆盖提示中。当前行级位置对应 Git 差异，后续还需把位置映射到语法声明，并完成测试推荐、风险评级和报告。

### 联调与测试

本轮使用独立 MySQL、Java 后端、Python 服务和 Edge。Java 通过 208 项测试。Python 通过 73 项，跳过 3 项真实模型用例。Edge 通过 6 项，跳过 1 项真实模型用例，变更影响专项复跑通过。新增用例创建两个真实 Git 提交，经页面导入及选择版本，核对删除与新增行、两侧依赖证据、登录校验和目录边界。Maven 打包和 Vite 生产构建通过。

运行浏览器专项时，Python 服务和 Playwright 应使用同一个可写测试目录作为 `CHANGE_REPOSITORY_ROOT`。在 frontend 目录运行 `npm run test:e2e -- change-impact.spec.js`。测试仅在该目录内创建临时 Git 仓库，并使用测试账号。

从 ai-service 目录运行：`python -m experiments.change_snapshot .. HEAD~1 HEAD --impact --max-depth 2`。

## 研究与验证

研究问题是，在固定的模型输入预算上限下，以变更为起点选择依赖上下文，能否提高受影响文件和相关测试的检出，代价是多少。

对照组分别使用仅差异、差异及同目录代码、差异及依赖候选。记录双设 ZIP 抽样策略，作为工程参考。固定模型、提示词、样本与预算上限，记录各组的实际输入量。先测纯静态候选，再验证智能体解释和建议的证据，分别统计两层的贡献。

用可复现的小型仓库和可核对的历史提交对建立标注集，覆盖局部修改、跨文件影响和无可观察影响的案例。记录变更、影响路径、测试依据及标注分歧，按仓库划分调试与评估数据。分别报告影响文件和候选测试的精确率、召回率、F1、前 K 项召回率、运行耗时与 Token 用量。动态依赖、未解析文件和抽样覆盖单独记录。

## 学校材料与阶段安排

- 《毕业设计（论文）相关表格20240403》末尾为开题报告。理工科不少于 2,500 字，学生撰写前六项，指导教师和专业审核意见由对应人员填写。
- 暂按软件研制类规划。手册印刷第 15 页要求 10,000 字以上、参考文献不少于 10 篇且至少两篇外文。正式类别以审批结果为准。该页另有专业外文文献翻译要求，学院可调整。
- 按手册印刷第 14—30 页及样张组织 A4 版式、封面、中英文摘要、目录、正文、图表和参考文献。
- 按手册印刷第 41 页备齐拟题审批表、诚信承诺书、任务书、开题报告、指导记录、中期检查表、毕业成果及外文原文与译文、评阅表、答辩评议表和答辩记录。
- 按开题、原型与中期检查、平台联调、正式实验、论文排版与相似性检查、答辩归档推进。正文按绪论、相关工作、需求与架构、分析方法、实现、测试与实验、总结组织。实验结果、指导意见和签名各自以实际记录为准。

## 首批参考资料

1. BOHNER S A, ARNOLD R S. Impact analysis—towards a framework for comparison[C]. Conference on Software Maintenance, 1993. [原文](https://www.cs.purdue.edu/homes/xyzhang/spring07/Papers/00366933.pdf)
2. ROTHERMEL G, HARROLD M J. Analyzing regression test selection techniques[J]. IEEE Transactions on Software Engineering, 1996, 22(8): 529–551. [原文](https://userweb.cs.txstate.edu/~rp31/papersSQ/RothermelHarroldtse96.pdf)
3. LI Z, LU S, GUO D, et al. Automating code review activities by large-scale pre-training[C]. ESEC/FSE, 2022. [论文](https://arxiv.org/abs/2203.09095)
