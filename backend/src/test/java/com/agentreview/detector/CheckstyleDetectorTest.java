package com.agentreview.detector;

import static org.assertj.core.api.Assertions.assertThat;

import com.puppycrawl.tools.checkstyle.api.SeverityLevel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CheckstyleDetectorTest {

    private CodeContext ctx(String path, String content) {
        return new CodeContext(1L, path, content, content.split("\n", -1).length, "hash");
    }

    @Test
    @DisplayName("超长行被 LineLength 检出")
    void shouldDetectLongLine(@TempDir Path tempDir) throws Exception {
        String longLine = "        String s = \"" + "x".repeat(200) + "\";";
        String code = "public class LongLine {\n" + longLine + "\n}\n";

        CheckstyleDetector detector = new CheckstyleDetector("QualityAgent", "QUALITY",
                "checkstyle/quality_checks.xml", 500, tempDir);

        List<RawIssue> issues = detector.detect(List.of(ctx("LongLine.java", code)));

        assertThat(issues).isNotEmpty();
        assertThat(issues).allSatisfy(issue -> {
            assertThat(issue.agentName()).isEqualTo("QualityAgent");
            assertThat(issue.detectorType()).isEqualTo("CHECKSTYLE");
            assertThat(issue.category()).isEqualTo("QUALITY");
            assertThat(issue.ruleId()).isNotBlank();
            assertThat(issue.startLine()).isPositive();
        });
    }

    @Test
    @DisplayName("空上下文返回空列表")
    void shouldReturnEmptyForNullContexts(@TempDir Path tempDir) {
        CheckstyleDetector detector = new CheckstyleDetector("QualityAgent", "QUALITY",
                "checkstyle/quality_checks.xml", 500, tempDir);

        assertThat(detector.detect(null)).isEmpty();
        assertThat(detector.detect(List.of())).isEmpty();
    }

    @Test
    @DisplayName("分析结束后临时目录被清理")
    void shouldCleanupTempDir(@TempDir Path tempDir) throws Exception {
        String code = "public class Clean {\n    public int add(int a, int b) { return a + b; }\n}\n";
        CheckstyleDetector detector = new CheckstyleDetector("QualityAgent", "QUALITY",
                "checkstyle/quality_checks.xml", 500, tempDir);

        detector.detect(List.of(ctx("Clean.java", code)));

        try (var entries = Files.list(tempDir)) {
            assertThat(entries.filter(p -> p.getFileName().toString().startsWith("checkstyle-")))
                    .isEmpty();
        }
    }

    @Test
    @DisplayName("检查类名转成可读名称")
    void shouldShortenCheckName() {
        assertThat(CheckstyleDetector.shortCheckName(
                "com.puppycrawl.tools.checkstyle.checks.coding.PackageDeclarationCheck"))
                .isEqualTo("PackageDeclaration");
        assertThat(CheckstyleDetector.shortCheckName(
                "com.puppycrawl.tools.checkstyle.checks.indentation.IndentationCheck"))
                .isEqualTo("Indentation");
        assertThat(CheckstyleDetector.shortCheckName("CustomRule")).isEqualTo("CustomRule");
        assertThat(CheckstyleDetector.shortCheckName("Check")).isEqualTo("Check");
        assertThat(CheckstyleDetector.shortCheckName(null)).isEqualTo("Checkstyle");
    }

    @Test
    @DisplayName("严重程度映射正确")
    void shouldMapSeverity() {
        assertThat(CheckstyleDetector.mapSeverity(SeverityLevel.ERROR)).isEqualTo("HIGH");
        assertThat(CheckstyleDetector.mapSeverity(SeverityLevel.WARNING)).isEqualTo("MEDIUM");
        assertThat(CheckstyleDetector.mapSeverity(SeverityLevel.INFO)).isEqualTo("INFO");
        assertThat(CheckstyleDetector.mapSeverity(SeverityLevel.IGNORE)).isEqualTo("INFO");
        assertThat(CheckstyleDetector.mapSeverity(null)).isEqualTo("INFO");
    }

    @Test
    @DisplayName("问题数达到上限时截断")
    void shouldRespectMaxIssues(@TempDir Path tempDir) {
        StringBuilder sb = new StringBuilder("public class Many {\n");
        for (int i = 0; i < 20; i++) {
            sb.append("    String s").append(i).append(" = \"")
                    .append("x".repeat(200)).append("\";\n");
        }
        sb.append("}\n");

        CheckstyleDetector detector = new CheckstyleDetector("QualityAgent", "QUALITY",
                "checkstyle/quality_checks.xml", 2, tempDir);

        List<RawIssue> issues = detector.detect(List.of(ctx("Many.java", sb.toString())));

        assertThat(issues).hasSizeLessThanOrEqualTo(2);
    }
}
