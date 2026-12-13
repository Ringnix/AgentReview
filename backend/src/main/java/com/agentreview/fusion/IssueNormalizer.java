package com.agentreview.fusion;

import java.util.Map;

/**
 * 枚举归一化。
 *
 * <p>应对实测发现 E-03：模型返回的 severity 不遵循约定枚举（如返回 warning / info）。
 */
public final class IssueNormalizer {

    private static final Map<String, String> SEVERITY_MAP = Map.ofEntries(
            Map.entry("critical", "CRITICAL"),
            Map.entry("blocker", "CRITICAL"),
            Map.entry("fatal", "CRITICAL"),
            Map.entry("high", "HIGH"),
            Map.entry("major", "HIGH"),
            Map.entry("error", "HIGH"),
            Map.entry("medium", "MEDIUM"),
            Map.entry("moderate", "MEDIUM"),
            Map.entry("warning", "MEDIUM"),
            Map.entry("warn", "MEDIUM"),
            Map.entry("low", "LOW"),
            Map.entry("minor", "LOW"),
            Map.entry("info", "INFO"),
            Map.entry("information", "INFO"),
            Map.entry("hint", "INFO"),
            Map.entry("note", "INFO"));

    private static final Map<String, String> CATEGORY_MAP = Map.ofEntries(
            Map.entry("bug", "BUG"),
            Map.entry("defect", "BUG"),
            Map.entry("logic", "BUG"),
            Map.entry("correctness", "BUG"),
            Map.entry("security", "SECURITY"),
            Map.entry("vulnerability", "SECURITY"),
            Map.entry("sec", "SECURITY"),
            Map.entry("performance", "PERFORMANCE"),
            Map.entry("perf", "PERFORMANCE"),
            Map.entry("efficiency", "PERFORMANCE"),
            Map.entry("quality", "QUALITY"),
            Map.entry("maintainability", "QUALITY"),
            Map.entry("style", "QUALITY"),
            Map.entry("code-smell", "QUALITY"));

    public static final String DEFAULT_SEVERITY = "INFO";

    private IssueNormalizer() {
    }

    /** 归一化严重程度；无法识别时降级为 INFO。 */
    public static String severity(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_SEVERITY;
        }
        String mapped = SEVERITY_MAP.get(value.trim().toLowerCase());
        return mapped == null ? DEFAULT_SEVERITY : mapped;
    }

    /**
     * 归一化问题类别；无法识别时使用 Agent 自身类别兜底。
     *
     * <p>理由：Agent 角色已决定审查维度，模型返回的 category 可靠性低。
     */
    public static String category(String value, String agentCategory) {
        if (value != null && !value.isBlank()) {
            String mapped = CATEGORY_MAP.get(value.trim().toLowerCase());
            if (mapped != null) {
                return mapped;
            }
        }
        return agentCategory == null ? "QUALITY" : agentCategory;
    }

    /** 严重程度排序权重，值越大越严重。 */
    public static int severityRank(String severity) {
        return switch (severity == null ? DEFAULT_SEVERITY : severity) {
            case "CRITICAL" -> 5;
            case "HIGH" -> 4;
            case "MEDIUM" -> 3;
            case "LOW" -> 2;
            default -> 1;
        };
    }
}
