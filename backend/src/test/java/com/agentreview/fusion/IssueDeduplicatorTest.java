package com.agentreview.fusion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class IssueDeduplicatorTest {

    private final IssueDeduplicator deduplicator = new IssueDeduplicator();

    private FusedIssue issue(String file, int line, String category, String severity,
                             String title, String agent, double confidence) {
        return new FusedIssue(file, line, line, category, severity, title, "描述", "证据",
                null, confidence, EvidenceVerifier.VERIFIED, false, null,
                List.of(new FusedIssue.SourceRef(agent, "{}")));
    }

    @Test
    @DisplayName("同文件同行同类别且标题相似的问题被合并")
    void shouldMergeDuplicates() {
        List<FusedIssue> result = deduplicator.dedup(List.of(
                issue("A.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8),
                issue("A.java", 11, "BUG", "MEDIUM", "空指针风险", "SecurityAgent", 0.9)));

        assertThat(result).hasSize(1);
        FusedIssue merged = result.get(0);
        assertThat(merged.severity()).isEqualTo("HIGH");
        assertThat(merged.confidence()).isEqualTo(0.9);
        assertThat(merged.sources()).hasSize(2);
    }

    @Test
    @DisplayName("行号相差超过容差时不合并")
    void shouldNotMergeDistantLines() {
        List<FusedIssue> result = deduplicator.dedup(List.of(
                issue("A.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8),
                issue("A.java", 20, "BUG", "HIGH", "空指针风险", "SecurityAgent", 0.8)));

        assertThat(result).hasSize(2);
    }

    @Test
    @DisplayName("不同文件不合并")
    void shouldNotMergeDifferentFiles() {
        List<FusedIssue> result = deduplicator.dedup(List.of(
                issue("A.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8),
                issue("B.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8)));

        assertThat(result).hasSize(2);
    }

    @Test
    @DisplayName("不同类别不合并")
    void shouldNotMergeDifferentCategories() {
        List<FusedIssue> result = deduplicator.dedup(List.of(
                issue("A.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8),
                issue("A.java", 10, "SECURITY", "HIGH", "空指针风险", "SecurityAgent", 0.8)));

        assertThat(result).hasSize(2);
    }

    @Test
    @DisplayName("标题差异过大不合并")
    void shouldNotMergeDifferentTitles() {
        List<FusedIssue> result = deduplicator.dedup(List.of(
                issue("A.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8),
                issue("A.java", 10, "BUG", "HIGH", "资源未关闭", "BugAgent", 0.8)));

        assertThat(result).hasSize(2);
    }

    @Test
    @DisplayName("合并时保留所有来源，重复来源不重复添加")
    void shouldKeepAllSourcesWithoutDuplicates() {
        List<FusedIssue> result = deduplicator.dedup(List.of(
                issue("A.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8),
                issue("A.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8)));

        assertThat(result).hasSize(1);
        assertThat(result.get(0).sources()).hasSize(1);
    }

    @Test
    @DisplayName("标题相似度计算正确")
    void shouldComputeTitleSimilarity() {
        assertThat(IssueDeduplicator.titleSimilarity("空指针风险", "空指针风险")).isEqualTo(1.0);
        assertThat(IssueDeduplicator.titleSimilarity("abc", "xyz")).isZero();
        assertThat(IssueDeduplicator.titleSimilarity(null, "abc")).isZero();
        assertThat(IssueDeduplicator.titleSimilarity("abc", null)).isZero();
    }

    @Test
    @DisplayName("空输入返回空列表")
    void shouldHandleEmptyInput() {
        assertThat(deduplicator.dedup(List.of())).isEmpty();
    }

    @Test
    @DisplayName("重复判定规则正确")
    void shouldDetectDuplicate() {
        FusedIssue a = issue("A.java", 10, "BUG", "HIGH", "空指针风险", "BugAgent", 0.8);
        FusedIssue b = issue("A.java", 12, "BUG", "HIGH", "空指针风险", "SecurityAgent", 0.8);

        assertThat(IssueDeduplicator.isDuplicate(a, b)).isTrue();
    }
}
