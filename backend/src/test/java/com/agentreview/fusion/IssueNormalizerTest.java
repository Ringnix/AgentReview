package com.agentreview.fusion;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IssueNormalizerTest {

    @Test
    @DisplayName("常见 severity 取值可归一化")
    void shouldNormalizeSeverity() {
        assertThat(IssueNormalizer.severity("critical")).isEqualTo("CRITICAL");
        assertThat(IssueNormalizer.severity("BLOCKER")).isEqualTo("CRITICAL");
        assertThat(IssueNormalizer.severity("High")).isEqualTo("HIGH");
        assertThat(IssueNormalizer.severity("major")).isEqualTo("HIGH");
        assertThat(IssueNormalizer.severity("warning")).isEqualTo("MEDIUM");
        assertThat(IssueNormalizer.severity("moderate")).isEqualTo("MEDIUM");
        assertThat(IssueNormalizer.severity("minor")).isEqualTo("LOW");
        assertThat(IssueNormalizer.severity("info")).isEqualTo("INFO");
        assertThat(IssueNormalizer.severity("hint")).isEqualTo("INFO");
    }

    @Test
    @DisplayName("实测 E-03：模型返回的 warning / info 能正确归一化")
    void shouldHandleObservedModelValues() {
        assertThat(IssueNormalizer.severity("warning")).isEqualTo("MEDIUM");
        assertThat(IssueNormalizer.severity("info")).isEqualTo("INFO");
    }

    @Test
    @DisplayName("无法识别的 severity 降级为 INFO")
    void shouldFallbackForUnknownSeverity() {
        assertThat(IssueNormalizer.severity("weird")).isEqualTo("INFO");
        assertThat(IssueNormalizer.severity(null)).isEqualTo("INFO");
        assertThat(IssueNormalizer.severity("  ")).isEqualTo("INFO");
    }

    @Test
    @DisplayName("常见 category 取值可归一化")
    void shouldNormalizeCategory() {
        assertThat(IssueNormalizer.category("bug", "QUALITY")).isEqualTo("BUG");
        assertThat(IssueNormalizer.category("defect", "QUALITY")).isEqualTo("BUG");
        assertThat(IssueNormalizer.category("security", "BUG")).isEqualTo("SECURITY");
        assertThat(IssueNormalizer.category("vulnerability", "BUG")).isEqualTo("SECURITY");
        assertThat(IssueNormalizer.category("performance", "BUG")).isEqualTo("PERFORMANCE");
        assertThat(IssueNormalizer.category("code-smell", "BUG")).isEqualTo("QUALITY");
    }

    @Test
    @DisplayName("无法识别的 category 使用 Agent 自身类别兜底")
    void shouldFallbackToAgentCategory() {
        assertThat(IssueNormalizer.category("unknown", "SECURITY")).isEqualTo("SECURITY");
        assertThat(IssueNormalizer.category(null, "PERFORMANCE")).isEqualTo("PERFORMANCE");
        assertThat(IssueNormalizer.category("", "BUG")).isEqualTo("BUG");
        assertThat(IssueNormalizer.category("unknown", null)).isEqualTo("QUALITY");
    }

    @Test
    @DisplayName("严重程度排序权重正确")
    void shouldRankSeverity() {
        assertThat(IssueNormalizer.severityRank("CRITICAL"))
                .isGreaterThan(IssueNormalizer.severityRank("HIGH"));
        assertThat(IssueNormalizer.severityRank("HIGH"))
                .isGreaterThan(IssueNormalizer.severityRank("MEDIUM"));
        assertThat(IssueNormalizer.severityRank("MEDIUM"))
                .isGreaterThan(IssueNormalizer.severityRank("LOW"));
        assertThat(IssueNormalizer.severityRank("LOW"))
                .isGreaterThan(IssueNormalizer.severityRank("INFO"));
        assertThat(IssueNormalizer.severityRank(null)).isEqualTo(1);
    }
}
