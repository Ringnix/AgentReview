package com.agentreview.fusion;

import java.util.LinkedHashMap;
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

    /** 报告内容。 */
    public record ReportContent(String conclusion, String summary, String statisticsJson,
                                String coverageNote, String contentMd) {
    }

    public ReportContent build(List<FusedIssue> issues, String reviewMode,
                               int totalFiles, String coverageNote) {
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
        String statistics = statisticsJson(issues.size(), bySeverity, byCategory, byAgent);
        String markdown = markdown(issues, bySeverity, byCategory, reviewMode,
                totalFiles, conclusion, coverageNote);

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
        return String.format("本次评审（%s 模式）覆盖 %d 个 Java 文件，发现 %d 个问题，其中严重 %d 个、高危 %d 个。",
                "RULE".equalsIgnoreCase(mode) ? "规则" : "AI",
                totalFiles, total,
                bySeverity.getOrDefault("CRITICAL", 0),
                bySeverity.getOrDefault("HIGH", 0));
    }

    private String statisticsJson(int total, Map<String, Integer> bySeverity,
                                  Map<String, Integer> byCategory, Map<String, Integer> byAgent) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"total\":").append(total).append(',');
        sb.append("\"bySeverity\":").append(mapJson(bySeverity)).append(',');
        sb.append("\"byCategory\":").append(mapJson(byCategory)).append(',');
        sb.append("\"byAgent\":").append(mapJson(byAgent));
        sb.append('}');
        return sb.toString();
    }

    private String mapJson(Map<String, Integer> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, Integer> e : map.entrySet()) {
            if (!first) {
                sb.append(',');
            }
            first = false;
            sb.append('"').append(e.getKey()).append("\":").append(e.getValue());
        }
        return sb.append('}').toString();
    }

    private String markdown(List<FusedIssue> issues, Map<String, Integer> bySeverity,
                            Map<String, Integer> byCategory, String reviewMode,
                            int totalFiles, String conclusion, String coverageNote) {
        StringBuilder md = new StringBuilder();
        md.append("# 代码评审报告\n\n");
        md.append("- 评审模式：").append("RULE".equalsIgnoreCase(reviewMode) ? "规则模式（PMD + Checkstyle）" : "AI 模式（多 Agent + 大模型）").append('\n');
        md.append("- 覆盖文件数：").append(totalFiles).append('\n');
        md.append("- 问题总数：").append(issues.size()).append('\n');
        md.append("- 评审结论：**").append(conclusion).append("**\n\n");

        if (coverageNote != null && !coverageNote.isBlank()) {
            md.append("> **覆盖范围说明：** ").append(coverageNote).append("\n\n");
        }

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
                    md.append("```java\n").append(issue.evidence()).append("\n```\n\n");
                }
                if (issue.suggestion() != null && !issue.suggestion().isBlank()) {
                    md.append("**修改建议：** ").append(issue.suggestion()).append("\n\n");
                }
            }
        }
        return md.toString();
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
