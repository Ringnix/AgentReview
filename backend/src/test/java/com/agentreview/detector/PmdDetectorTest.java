package com.agentreview.detector;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class PmdDetectorTest {

    private static final int MAX = 500;

    private CodeContext ctx(String path, String content) {
        return new CodeContext(1L, path, content, content.split("\n", -1).length, "hash");
    }

    @Test
    @DisplayName("空 catch 块被 errorprone 规则集检出")
    void shouldDetectEmptyCatchBlock() {
        String code = """
                public class Sample {
                    public void run() {
                        try {
                            int x = 1 / 0;
                        } catch (Exception e) {
                        }
                    }
                }
                """;
        PmdDetector detector = new PmdDetector("BugAgent", "BUG",
                List.of("category/java/errorprone.xml"), MAX);

        List<RawIssue> issues = detector.detect(List.of(ctx("Sample.java", code)));

        assertThat(issues).isNotEmpty();
        assertThat(issues).allSatisfy(issue -> {
            assertThat(issue.agentName()).isEqualTo("BugAgent");
            assertThat(issue.detectorType()).isEqualTo("PMD");
            assertThat(issue.category()).isEqualTo("BUG");
            assertThat(issue.filePath()).isEqualTo("Sample.java");
            assertThat(issue.ruleId()).isNotBlank();
            assertThat(issue.startLine()).isPositive();
            assertThat(issue.severity()).isIn("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");
            assertThat(issue.confidence()).isEqualTo(1.00);
        });
    }

    @Test
    @DisplayName("正常代码不产生 errorprone 问题")
    void shouldNotReportCleanCode() {
        String code = """
                public class Clean {
                    public int add(int a, int b) {
                        return a + b;
                    }
                }
                """;
        PmdDetector detector = new PmdDetector("BugAgent", "BUG",
                List.of("category/java/errorprone.xml"), MAX);

        List<RawIssue> issues = detector.detect(List.of(ctx("Clean.java", code)));

        assertThat(issues).isEmpty();
    }

    @Test
    @DisplayName("证据片段取自源码对应行")
    void shouldProvideEvidenceFromSource() {
        String code = """
                public class Sample {
                    public void run() {
                        try {
                            int x = 1 / 0;
                        } catch (Exception e) {
                        }
                    }
                }
                """;
        PmdDetector detector = new PmdDetector("BugAgent", "BUG",
                List.of("category/java/errorprone.xml"), MAX);

        List<RawIssue> issues = detector.detect(List.of(ctx("Sample.java", code)));

        assertThat(issues).isNotEmpty();
        assertThat(issues.get(0).evidence()).isNotBlank();
    }

    @Test
    @DisplayName("空上下文返回空列表")
    void shouldReturnEmptyForNullContexts() {
        PmdDetector detector = new PmdDetector("BugAgent", "BUG",
                List.of("category/java/errorprone.xml"), MAX);

        assertThat(detector.detect(null)).isEmpty();
        assertThat(detector.detect(List.of())).isEmpty();
    }

    @Test
    @DisplayName("问题数达到上限时截断")
    void shouldRespectMaxIssues() {
        StringBuilder sb = new StringBuilder("public class Many {\n");
        for (int i = 0; i < 30; i++) {
            sb.append("    public void m").append(i).append("() {\n");
            sb.append("        try { int x = 1 / 0; } catch (Exception e) { }\n");
            sb.append("    }\n");
        }
        sb.append("}\n");

        PmdDetector detector = new PmdDetector("BugAgent", "BUG",
                List.of("category/java/errorprone.xml"), 3);

        List<RawIssue> issues = detector.detect(List.of(ctx("Many.java", sb.toString())));

        assertThat(issues).hasSizeLessThanOrEqualTo(3);
    }

    @Test
    @DisplayName("PMD priority 映射到五级严重程度")
    void shouldMapPriorityToSeverity() {
        assertThat(PmdDetector.mapPriority(net.sourceforge.pmd.lang.rule.RulePriority.HIGH))
                .isEqualTo("CRITICAL");
        assertThat(PmdDetector.mapPriority(net.sourceforge.pmd.lang.rule.RulePriority.MEDIUM_HIGH))
                .isEqualTo("HIGH");
        assertThat(PmdDetector.mapPriority(net.sourceforge.pmd.lang.rule.RulePriority.MEDIUM))
                .isEqualTo("MEDIUM");
        assertThat(PmdDetector.mapPriority(net.sourceforge.pmd.lang.rule.RulePriority.MEDIUM_LOW))
                .isEqualTo("LOW");
        assertThat(PmdDetector.mapPriority(net.sourceforge.pmd.lang.rule.RulePriority.LOW))
                .isEqualTo("INFO");
        assertThat(PmdDetector.mapPriority(null)).isEqualTo("INFO");
    }

    @Test
    @DisplayName("多个文件同时分析")
    void shouldAnalyzeMultipleFiles() {
        String bad = """
                public class A {
                    public void run() {
                        try { int x = 1 / 0; } catch (Exception e) { }
                    }
                }
                """;
        String clean = """
                public class B {
                    public int add(int a, int b) { return a + b; }
                }
                """;
        PmdDetector detector = new PmdDetector("BugAgent", "BUG",
                List.of("category/java/errorprone.xml"), MAX);

        List<RawIssue> issues = detector.detect(List.of(
                ctx("A.java", bad), ctx("B.java", clean)));

        assertThat(issues).isNotEmpty();
        assertThat(issues).allMatch(i -> "A.java".equals(i.filePath()));
    }

    @Test
    @DisplayName("security 规则集可正常加载执行")
    void shouldRunSecurityRuleset() {
        String code = """
                public class Sec {
                    public void run(String input) {
                        try { int x = 1 / 0; } catch (Exception e) { }
                    }
                }
                """;
        PmdDetector detector = new PmdDetector("SecurityAgent", "SECURITY",
                List.of("category/java/security.xml"), MAX);

        List<RawIssue> issues = detector.detect(List.of(ctx("Sec.java", code)));

        assertThat(issues).isNotNull();
        assertThat(issues).allMatch(i -> "SECURITY".equals(i.category()));
    }
}
