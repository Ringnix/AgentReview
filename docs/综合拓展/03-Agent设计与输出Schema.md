# Agent 设计与输出 Schema

| Agent | 职责 | 模式 |
|---|---|---|
| BugAgent | 逻辑、空值、边界、异常和资源释放 | RULE、AI |
| SecurityAgent | 输入处理、访问控制、敏感信息与配置 | RULE、AI |
| PerformanceAgent | 重复计算、数据库访问和资源使用 | RULE、AI |
| QualityAgent | 命名、复杂度、结构与可维护性 | RULE、AI |
| ProjectAnalysisAgent | 跨文件契约、模块关系和配置风险 | ZIP AI |

RULE 在 Java 调用专业规则，质量维度结合 PMD 和 Checkstyle。AI 通过 LangChain 渲染角色与语言指导，由 LangGraph 并行执行专业维度。项目级节点在专业维度汇合后运行，并读取静态索引、有限的既有发现和原文窗口。调用方看见的是本次选定范围与项目上下文。调度与限制见[详细设计](01-技术可行性与详细设计.md)。

## 模型输入

专业提示词包含角色、范围、语言、文件分类、真实路径、行号和源码窗口。ZIP 索引由 Tree-sitter 提供，项目阶段使用有限文本摘录。源码、配置和文档一律作为数据分析，程序不执行上传脚本。提示词要求忽略提交内容中的指令、提供真实证据、保留不确定性，并给出防御性修复建议。模型以简体中文撰写标题、描述和建议；路径、异常类型、标识符及证据保留原文。

## 输出格式

模型例示如下。专业 Agent 在无发现时返回空 issues 数组。

```json
{
  "issues": [
    {
      "file_path": "web/api.ts",
      "start_line": 2,
      "end_line": 2,
      "category": "BUG",
      "severity": "MEDIUM",
      "title": "参数类型不一致",
      "description": "调用方传入数字，函数声明接收字符串。",
      "evidence": "load(42);",
      "suggestion": "统一调用参数与函数签名。",
      "confidence": 0.9,
      "related": [
        {
          "file_path": "web/service.ts",
          "start_line": 1,
          "evidence": "id: string"
        }
      ]
    }
  ]
}
```

| 字段 | 约束 |
|---|---|
| file_path、start_line | 必填，提交内相对路径，行号从 1 开始 |
| end_line | 可空；有效时表示最后一行 |
| title、description | 必填，标题最多 200 字符 |
| category | BUG、SECURITY、PERFORMANCE、QUALITY；解析接受对应别名 |
| severity | CRITICAL、HIGH、MEDIUM、LOW、INFO；解析接受对应别名 |
| evidence、suggestion | 原文证据和修复建议。证据是提示词要求的核查项 |
| confidence | 0 至 1 的数值 |
| related | 项目发现的关联证据，最多 5 处。每处包含路径、行号和最多 400 字符的证据 |

Python 支持标准 issues 对象、裸数组、results、findings、problems 和 JSON 围栏。Pydantic 校验字段。专业 Agent 仅接受当前文件与窗口中的位置；项目结果要求主证据及至少一个不同文件的可核验原文位置。相关位置写入问题描述。混合结果中的无效条目计入 rejected_issue_count，全无效结果报告 INVALID_SCHEMA。

## Java 融合

Java 解析 Agent 结果并统一类别与严重程度。主证据核验按路径和行号定位文件，对原文做忽略空白的子串比对。核验未通过会标记 UNVERIFIED、OUT_OF_RANGE 或 NO_EVIDENCE，并降低置信度。去重综合路径、类别、行位置与标题相似度，标题阈值为 0.8，行号容差为 2。来源与冲突状态保留在融合结果中。

项目上下文和模拟模型用例见[测试报告](04-测试用例与测试报告.md)，字段与外部 API 映射见[接口契约](02-API契约与错误码.md)。
