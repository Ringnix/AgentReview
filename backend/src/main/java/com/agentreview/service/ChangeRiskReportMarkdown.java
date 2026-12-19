package com.agentreview.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Markdown export of persisted findings and their original evidence. */
final class ChangeRiskReportMarkdown {
    private static final Pattern BACKTICKS = Pattern.compile("`+");
    private static final Map<String, String> RISKS = Map.of(
            "CRITICAL", "严重", "HIGH", "高", "MEDIUM", "中", "LOW", "低", "UNDETERMINED", "待判定");

    private ChangeRiskReportMarkdown() {}

    static String report(ChangeRiskReportService.Detail detail) {
        var markdown = new StringBuilder("# 变更风险报告\n\n");
        summary(markdown, detail.summary());
        JsonNode report = detail.report();
        coverage(markdown, report.path("sampled_files").asInt(), report.path("changed_files").asInt(),
                report.path("sampling_limited").asBoolean());
        overallReason(markdown, report.path("reason").asText());
        markdown.append('\n');
        markdown.append("## 风险发现（").append(report.path("findings").size()).append("）\n\n");
        for (JsonNode finding : report.path("findings")) {
            finding(markdown, "###", finding);
        }
        return markdown.toString();
    }

    static String comparison(ChangeRiskReportComparison result) {
        var markdown = new StringBuilder("# 变更风险报告对比\n\n");
        markdown.append("新增与消失按两份报告的已检出问题统计。取样范围或分析状态的变化也可能影响结果。\n\n");
        snapshot(markdown, "基准报告", result.baseline());
        snapshot(markdown, "对比报告", result.comparison());
        markdown.append("风险等级未变 ").append(result.unchanged()).append(" 项。\n\n");
        group(markdown, "新增问题", "对比报告", result.added());
        group(markdown, "消失问题", "基准报告", result.disappeared());
        markdown.append("## 风险等级变化（").append(result.riskChanges().size()).append("）\n\n");
        for (var change : result.riskChanges()) {
            markdown.append("### ").append(text(change.after().path("title").asText())).append(" · ")
                    .append(risk(change.before().path("risk").asText())).append(" → ")
                    .append(risk(change.after().path("risk").asText())).append("\n\n");
            markdown.append("#### 基准报告\n\n");
            finding(markdown, "#####", change.before());
            markdown.append("#### 对比报告\n\n");
            finding(markdown, "#####", change.after());
        }
        if (!result.uncertain().isEmpty()) {
            markdown.append("## 待确认匹配（").append(result.uncertain().size()).append(" 组）\n\n");
            for (var group : result.uncertain()) {
                markdown.append("### ").append(text(group.before().get(0).path("title").asText())).append("\n\n");
                findings(markdown, "基准报告", group.before());
                findings(markdown, "对比报告", group.after());
            }
        }
        return markdown.toString();
    }

    private static void group(StringBuilder markdown, String title, String side, List<JsonNode> findings) {
        markdown.append("## ").append(title).append("（").append(findings.size()).append("）\n\n");
        if (!findings.isEmpty()) {
            markdown.append("来源为").append(side).append("。\n\n");
            findings.forEach(item -> finding(markdown, "###", item));
        }
    }

    private static void findings(StringBuilder markdown, String side, List<JsonNode> findings) {
        markdown.append("#### ").append(side).append("\n\n");
        findings.forEach(item -> finding(markdown, "#####", item));
    }

    private static void snapshot(StringBuilder markdown, String side, ChangeRiskReportComparison.Snapshot snapshot) {
        markdown.append("## ").append(side).append("\n\n");
        summary(markdown, snapshot.summary());
        coverage(markdown, snapshot.sampledFiles(), snapshot.changedFiles(), snapshot.samplingLimited());
        overallReason(markdown, snapshot.reason());
        markdown.append("- **未完成的分析维度** ").append(snapshot.failedAgents()).append("\n\n");
    }

    private static void summary(StringBuilder markdown, ChangeRiskReportService.Summary summary) {
        markdown.append("- **仓库** ").append(inlineCode(summary.repository())).append('\n')
                .append("- **报告编号** ").append(inlineCode(summary.id())).append('\n')
                .append("- **基准提交** ").append(inlineCode(summary.base())).append('\n')
                .append("- **目标提交** ").append(inlineCode(summary.target())).append('\n')
                .append("- **创建时间** ").append(summary.createdAt()).append('\n')
                .append("- **整体风险等级** ").append(risk(summary.risk())).append('\n');
    }

    private static void coverage(StringBuilder markdown, int sampled, int changed, boolean limited) {
        markdown.append("- **取样范围** ").append(sampled).append(" / ").append(changed).append(" 个变更文件");
        if (limited) {
            markdown.append("，部分变更未进入取样");
        }
        markdown.append('\n');
    }

    private static void overallReason(StringBuilder markdown, String reason) {
        if (!reason.isBlank()) {
            markdown.append("- **整体判断依据** ").append(prose(reason)).append('\n');
        }
    }

    private static void finding(StringBuilder markdown, String heading, JsonNode finding) {
        markdown.append(heading).append(' ').append(text(finding.path("title").asText())).append("\n\n")
                .append("- **风险等级** ").append(risk(finding.path("risk").asText())).append('\n')
                .append("- **判断依据** ").append(prose(finding.path("reason").asText())).append("\n\n");
        for (JsonNode evidence : finding.path("evidence")) {
            markdown.append("**源码证据** ")
                    .append("base".equals(evidence.path("revision").asText()) ? "基准版本 " : "目标版本 ")
                    .append(inlineCode(evidence.path("commit").asText())).append(' ')
                    .append(inlineCode(evidence.path("path").asText() + ":" + evidence.path("line").asInt()));
            String symbol = evidence.path("symbol").path("name").asText();
            if (!symbol.isBlank()) {
                markdown.append(" · ").append(inlineCode(symbol));
            }
            String source = evidence.path("text").asText();
            String fence = delimiter(source, 3);
            markdown.append("\n\n").append(fence).append('\n').append(source)
                    .append(source.endsWith("\n") ? "" : "\n").append(fence).append("\n\n");
        }
    }

    private static String risk(String value) {
        return value == null ? "待判定" : RISKS.getOrDefault(value, "待判定");
    }

    private static String prose(String value) {
        return value.lines().map(ChangeRiskReportMarkdown::text).collect(Collectors.joining("  \n  "));
    }

    private static String text(String value) {
        var escaped = new StringBuilder();
        for (char character : value.toCharArray()) {
            if ("\\`*_{}[]()<>#+.!|~&-=".indexOf(character) >= 0) {
                escaped.append('\\');
            }
            escaped.append(character == '\n' || character == '\r' ? ' ' : character);
        }
        return escaped.toString();
    }

    private static String inlineCode(String value) {
        String literal = value.replace('\r', ' ').replace('\n', ' ');
        String delimiter = delimiter(literal, 1);
        return literal.contains("`") || literal.startsWith(" ") || literal.endsWith(" ")
                ? delimiter + " " + literal + " " + delimiter : delimiter + literal + delimiter;
    }

    private static String delimiter(String value, int minimum) {
        int longest = BACKTICKS.matcher(value).results().mapToInt(match -> match.group().length()).max().orElse(0);
        return "`".repeat(Math.max(minimum, longest + 1));
    }
}
