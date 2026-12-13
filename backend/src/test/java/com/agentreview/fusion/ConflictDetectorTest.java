package com.agentreview.fusion;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class ConflictDetectorTest {

    private final ConflictDetector detector = new ConflictDetector();
    private final IssueDeduplicator deduplicator = new IssueDeduplicator();

    private FusedIssue issue(String file, int line, String category, String severity, String title) {
        return new FusedIssue(file, line, line, category, severity, title, "描述", "证据",
                null, 0.8, EvidenceVerifier.VERIFIED, false, null,
                List.of(new FusedIssue.SourceRef("BugAgent", "{}")));
    }

    @Test
    @DisplayName("同位置同类别但严重程度相差两级时标记冲突")
    void shouldMarkConflict() {
        List<FusedIssue> result = detector.mark(List.of(
                issue("A.java", 10, "BUG", "CRITICAL", "SQL 拼接风险"),
                issue("A.java", 10, "BUG", "LOW", "SQL 拼接风险排查")), deduplicator);

        assertThat(result).hasSize(2);
        assertThat(result).allMatch(FusedIssue::conflictFlag);
    }

    @Test
    @DisplayName("严重程度相差不足两级时不标记冲突")
    void shouldNotMarkConflictForSmallGap() {
        List<FusedIssue> result = detector.mark(List.of(
                issue("A.java", 10, "BUG", "HIGH", "SQL 拼接风险"),
                issue("A.java", 10, "BUG", "MEDIUM", "SQL 拼接风险排查")), deduplicator);

        assertThat(result).noneMatch(FusedIssue::conflictFlag);
    }

    @Test
    @DisplayName("不同文件不标记冲突")
    void shouldNotMarkConflictAcrossFiles() {
        List<FusedIssue> result = detector.mark(List.of(
                issue("A.java", 10, "BUG", "CRITICAL", "风险"),
                issue("B.java", 10, "BUG", "LOW", "风险排查")), deduplicator);

        assertThat(result).noneMatch(FusedIssue::conflictFlag);
    }

    @Test
    @DisplayName("不同类别不标记冲突")
    void shouldNotMarkConflictAcrossCategories() {
        List<FusedIssue> result = detector.mark(List.of(
                issue("A.java", 10, "BUG", "CRITICAL", "风险"),
                issue("A.java", 10, "SECURITY", "LOW", "风险排查")), deduplicator);

        assertThat(result).noneMatch(FusedIssue::conflictFlag);
    }

    @Test
    @DisplayName("行号相距过远不标记冲突")
    void shouldNotMarkConflictForDistantLines() {
        List<FusedIssue> result = detector.mark(List.of(
                issue("A.java", 10, "BUG", "CRITICAL", "风险"),
                issue("A.java", 50, "BUG", "LOW", "风险排查")), deduplicator);

        assertThat(result).noneMatch(FusedIssue::conflictFlag);
    }

    @Test
    @DisplayName("空输入返回空列表")
    void shouldHandleEmptyInput() {
        assertThat(detector.mark(List.of(), deduplicator)).isEmpty();
    }

    @Test
    @DisplayName("单个问题不标记冲突")
    void shouldNotMarkConflictForSingleIssue() {
        List<FusedIssue> result = detector.mark(
                List.of(issue("A.java", 10, "BUG", "CRITICAL", "风险")), deduplicator);

        assertThat(result).hasSize(1);
        assertThat(result.get(0).conflictFlag()).isFalse();
    }
}
