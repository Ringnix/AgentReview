package com.agentreview.fusion;

import com.agentreview.detector.CodeContext;
import com.agentreview.detector.DetectorFactory;
import com.agentreview.entity.AgentExecution;
import com.agentreview.entity.SubmittedFile;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.LinkedHashMap;
import java.util.TreeMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

/**
 * 报告生成。统计、结论与 Markdown 全文。
 *
 * <p>Markdown 渲染使用 commonmark-java，不自行拼接语法细节。
 */
@Component
public class ReportBuilder {

    private static final List<String> SEVERITY_ORDER =
            List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");

    private final ObjectMapper objectMapper;

    public ReportBuilder(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /** 报告内容。 */
    public record ReportContent(String conclusion, String summary, String statisticsJson,
                                String coverageNote, String contentMd) {
    }

    public ReportContent build(List<FusedIssue> issues, String reviewMode,
                               int totalFiles, String coverageNote, String projectName, List<CodeContext> contexts,
                               List<SubmittedFile> files, List<AgentExecution> executions) {
        Map<String, Integer> bySeverity = new LinkedHashMap<>();
        SEVERITY_ORDER.forEach(s -> bySeverity.put(s, 0));
        Map<String, Integer> byCategory = new LinkedHashMap<>();
        Map<String, Integer> byAgent = new LinkedHashMap<>();

        for (FusedIssue issue : issues) {
            bySeverity.merge(issue.severity(), 1, Integer::sum);
            byCategory.merge(issue.category(), 1, Integer::sum);
            for (FusedIssue.SourceRef source : issue.sources()) {
                byAgent.merge(source.agentName(), 1, Integer::sum);
            }
        }

        String conclusion = conclusion(bySeverity);
        String summary = summary(issues.size(), totalFiles, bySeverity, reviewMode);
        Map<String, CodeContext> indexed = FusionService.indexContexts(contexts);
        Map<String, Integer> byLanguage = new TreeMap<>();
        if (totalFiles > 0) {
            contexts.stream().filter(CodeContext::target)
                    .forEach(context -> byLanguage.merge(context.language(), 1, Integer::sum));
        }
        String statistics = json(Map.of("total", issues.size(), "bySeverity", bySeverity,
                "byCategory", byCategory, "byAgent", byAgent, "byLanguage", byLanguage,
                "submittedFiles", files.size(), "reviewedFiles", totalFiles));
        String markdown = markdown(issues, bySeverity, byCategory, reviewMode,
                totalFiles, conclusion, coverageNote, indexed, projectName,
                byLanguage, files, executions);

        return new ReportContent(conclusion, summary, statistics, coverageNote, markdown);
    }

    static String conclusion(Map<String, Integer> bySeverity) {
        if (bySeverity.getOrDefault("CRITICAL", 0) > 0) {
            return "FAIL";
        }
        if (bySeverity.getOrDefault("HIGH", 0) > 0) {
            return "WARN";
        }
        return "PASS";
    }

    private String summary(int total, int totalFiles, Map<String, Integer> bySeverity, String mode) {
        return String.format("本次评审（%s 模式）覆盖 %d 个源文件，发现 %d 个问题，其中严重 %d 个、高危 %d 个。",
                "RULE".equalsIgnoreCase(mode) ? "规则" : "AI",
                totalFiles, total,
                bySeverity.getOrDefault("CRITICAL", 0),
                bySeverity.getOrDefault("HIGH", 0));
    }

    private String json(Map<String, ?> statistics) {
        try {
            return objectMapper.writeValueAsString(statistics);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("报告统计无法序列化", e);
        }
    }

    private String markdown(List<FusedIssue> issues, Map<String, Integer> bySeverity,
                            Map<String, Integer> byCategory, String reviewMode,
                            int totalFiles, String conclusion, String coverageNote, Map<String, CodeContext> indexed,
                            String projectName, Map<String, Integer> byLanguage, List<SubmittedFile> files,
                            List<AgentExecution> executions) {
        StringBuilder md = new StringBuilder();
        md.append("# 代码评审报告\n\n");
        md.append("- 评审模式：").append("RULE".equalsIgnoreCase(reviewMode) ? "规则模式（PMD + Checkstyle）" : "AI 模式（多 Agent + 大模型）").append('\n');
        md.append("- 覆盖文件数：").append(totalFiles).append('\n');
        md.append("- 问题总数：").append(issues.size()).append('\n');
        md.append("- 评审结论：**").append(conclusion).append("**\n\n");

        if (coverageNote != null && !coverageNote.isBlank()) {
            md.append("> **覆盖范围说明：** ").append(coverageNote).append("\n\n");
        }

        md.append("## 项目与覆盖范围\n\n");
        md.append("- 项目：").append(projectName.replaceAll("[\\r\\n]", " ")).append('\n');
        md.append("- 提交文件数：").append(files.size()).append('\n');
        md.append("- 按语言覆盖：").append(byLanguage).append('\n');
        md.append("- Agent 执行状态：\n");
        executions.forEach(agent -> md.append("  - ").append(agent.getAgentName())
                .append(" · ").append(agent.getStatus()).append('\n'));
        addProjectMetadata(md, executions);
        md.append("\n### 非直接评审文件\n\n");
        for (SubmittedFile file : files) {
            CodeContext context = indexed.get(file.getFilePath());
            if (totalFiles > 0 && context != null && context.target()) continue;
            String reason = file.getIgnoreReason();
            if (reason == null) {
                reason = context != null ? context.target() ? "文件级 Agent 未完成" : "项目上下文"
                        : !file.canReview() ? "非源文件"
                        : "RULE".equals(reviewMode) && !file.isRuleTarget() ? "未配置专业规则"
                        : "未选中或无法读取";
            }
            md.append("- ").append(file.getFilePath()).append(" · ").append(reason).append('\n');
        }
        md.append('\n');

        md.append("## 严重程度分布\n\n");
        md.append("| 严重程度 | 数量 |\n|---|---|\n");
        for (String severity : SEVERITY_ORDER) {
            md.append("| ").append(severity).append(" | ")
                    .append(bySeverity.getOrDefault(severity, 0)).append(" |\n");
        }
        md.append('\n');

        md.append("## 问题类型分布\n\n");
        md.append("| 类型 | 数量 |\n|---|---|\n");
        for (Map.Entry<String, Integer> e : byCategory.entrySet()) {
            md.append("| ").append(e.getKey()).append(" | ").append(e.getValue()).append(" |\n");
        }
        md.append('\n');

        md.append("## 问题清单\n\n");
        if (issues.isEmpty()) {
            md.append("本次评审未发现问题。\n");
        } else {
            List<FusedIssue> sorted = issues.stream()
                    .sorted((a, b) -> Integer.compare(
                            IssueNormalizer.severityRank(b.severity()),
                            IssueNormalizer.severityRank(a.severity())))
                    .toList();
            int index = 1;
            for (FusedIssue issue : sorted) {
                md.append("### ").append(index++).append(". ")
                        .append('[').append(issue.severity()).append("] ")
                        .append(issue.title()).append("\n\n");
                md.append("- 文件：`").append(issue.filePath()).append('`');
                if (issue.startLine() != null) {
                    md.append("，第 ").append(issue.startLine());
                    if (issue.endLine() != null && !issue.endLine().equals(issue.startLine())) {
                        md.append("—").append(issue.endLine());
                    }
                    md.append(" 行");
                }
                md.append('\n');
                md.append("- 类别：").append(issue.category()).append('\n');
                if (issue.sources().stream().anyMatch(source -> DetectorFactory.PROJECT_AGENT.equals(source.agentName()))) {
                    md.append("- 范围：项目级 / 跨文件\n");
                }
                md.append("- 来源：").append(String.join("、",
                        issue.sources().stream().map(FusedIssue.SourceRef::agentName).toList())).append('\n');
                if (issue.ruleId() != null) {
                    md.append("- 规则：`").append(issue.ruleId()).append("`\n");
                }
                if (issue.confidence() != null) {
                    md.append("- 置信度：").append(issue.confidence()).append('\n');
                }
                if (!EvidenceVerifier.VERIFIED.equals(issue.verifyFlag())) {
                    md.append("- **待人工确认**：").append(verifyNote(issue.verifyFlag())).append('\n');
                }
                if (issue.conflictFlag()) {
                    md.append("- **存在 Agent 分歧**，请人工判断\n");
                }
                md.append('\n');
                if (issue.description() != null) {
                    md.append(issue.description()).append("\n\n");
                }
                if (issue.evidence() != null && !issue.evidence().isBlank()) {
                    CodeContext context = indexed.get(issue.filePath());
                    String language = context == null || "unknown".equals(context.language()) ? "" : context.language();
                    int fenceLength = 3;
                    var runs = java.util.regex.Pattern.compile("~+").matcher(issue.evidence());
                    while (runs.find()) fenceLength = Math.max(fenceLength, runs.group().length() + 1);
                    String fence = "~".repeat(fenceLength);
                    md.append(fence).append(language).append('\n').append(issue.evidence())
                            .append('\n').append(fence).append("\n\n");
                }
                if (issue.suggestion() != null && !issue.suggestion().isBlank()) {
                    md.append("**修改建议：** ").append(issue.suggestion()).append("\n\n");
                }
            }
        }
        return md.toString();
    }

    private void addProjectMetadata(StringBuilder md, List<AgentExecution> executions) {
        for (AgentExecution agent : executions) {
            if (!DetectorFactory.PROJECT_AGENT.equals(agent.getAgentName()) || !"SUCCESS".equals(agent.getStatus())
                    || agent.getRawResult() == null) continue;
            try {
                var project = objectMapper.readTree(agent.getRawResult()).path("project");
                if (project.isMissingNode()) continue;
                md.append("- 识别的框架：").append(project.path("frameworks")).append('\n');
                md.append("- 已解析的导入关系数：").append(project.path("resolved_edges").asInt()).append('\n');
                md.append("- 语法索引状态：").append(project.path("parse_status")).append('\n');
                md.append("- 项目阶段抽样文件：").append(project.path("sampled_files")).append('\n');
                md.append("- 项目级分析使用预算内的原文窗口。\n");
            } catch (JsonProcessingException e) {
                throw new IllegalStateException("项目分析元数据无法读取", e);
            }
        }
    }

    private String verifyNote(String flag) {
        return switch (flag) {
            case EvidenceVerifier.UNVERIFIED -> "文件路径不在本次提交中";
            case EvidenceVerifier.OUT_OF_RANGE -> "行号超出文件范围";
            case EvidenceVerifier.NO_EVIDENCE -> "证据片段未能在原文中匹配";
            default -> flag;
        };
    }
}
