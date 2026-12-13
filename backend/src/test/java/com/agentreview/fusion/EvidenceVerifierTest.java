package com.agentreview.fusion;

import static org.assertj.core.api.Assertions.assertThat;

import com.agentreview.detector.CodeContext;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class EvidenceVerifierTest {

    private final EvidenceVerifier verifier = new EvidenceVerifier();

    private static final String CODE = """
            public class Sample {
                public int f(String s) {
                    return s.length();
                }
            }
            """;

    private CodeContext ctx() {
        return new CodeContext(1L, "Sample.java", CODE, CODE.split("\n", -1).length, "hash");
    }

    private FusedIssue issue(String filePath, Integer start, String evidence) {
        return new FusedIssue(filePath, start, start, "BUG", "HIGH", "标题", "描述",
                evidence, null, 0.8, EvidenceVerifier.UNVERIFIED, false, null, List.of());
    }

    @Test
    @DisplayName("文件、行号、证据全部匹配时标记 VERIFIED")
    void shouldVerifyMatchingIssue() {
        FusedIssue result = verifier.verify(
                issue("Sample.java", 3, "return s.length();"), Map.of("Sample.java", ctx()));

        assertThat(result.verifyFlag()).isEqualTo(EvidenceVerifier.VERIFIED);
        assertThat(result.confidence()).isEqualTo(0.8);
    }

    @Test
    @DisplayName("证据忽略空白差异后仍可匹配")
    void shouldIgnoreWhitespaceInEvidence() {
        FusedIssue result = verifier.verify(
                issue("Sample.java", 3, "return   s.length() ;"), Map.of("Sample.java", ctx()));

        assertThat(result.verifyFlag()).isEqualTo(EvidenceVerifier.VERIFIED);
    }

    @Test
    @DisplayName("文件不在提交中时标记 UNVERIFIED 并降低置信度")
    void shouldMarkUnverifiedForUnknownFile() {
        FusedIssue result = verifier.verify(
                issue("Other.java", 1, "x"), Map.of("Sample.java", ctx()));

        assertThat(result.verifyFlag()).isEqualTo(EvidenceVerifier.UNVERIFIED);
        assertThat(result.confidence()).isEqualTo(0.64);
    }

    @Test
    @DisplayName("行号越界时标记 OUT_OF_RANGE 并清空行号")
    void shouldMarkOutOfRange() {
        FusedIssue result = verifier.verify(
                issue("Sample.java", 999, "x"), Map.of("Sample.java", ctx()));

        assertThat(result.verifyFlag()).isEqualTo(EvidenceVerifier.OUT_OF_RANGE);
        assertThat(result.startLine()).isNull();
        assertThat(result.endLine()).isNull();
    }

    @Test
    @DisplayName("证据缺失时标记 NO_EVIDENCE 并降低置信度")
    void shouldMarkNoEvidence() {
        FusedIssue result = verifier.verify(
                issue("Sample.java", 3, null), Map.of("Sample.java", ctx()));

        assertThat(result.verifyFlag()).isEqualTo(EvidenceVerifier.NO_EVIDENCE);
        assertThat(result.confidence()).isEqualTo(0.48);
    }

    @Test
    @DisplayName("证据无法在原文中匹配时标记 NO_EVIDENCE")
    void shouldMarkNoEvidenceForHallucinatedSnippet() {
        FusedIssue result = verifier.verify(
                issue("Sample.java", 3, "this code does not exist"), Map.of("Sample.java", ctx()));

        assertThat(result.verifyFlag()).isEqualTo(EvidenceVerifier.NO_EVIDENCE);
    }

    @Test
    @DisplayName("置信度折减后仍在 0—1 范围内")
    void shouldKeepConfidenceInRange() {
        FusedIssue high = new FusedIssue("Other.java", 1, 1, "BUG", "HIGH", "t", "d",
                "x", null, 1.0, EvidenceVerifier.UNVERIFIED, false, null, List.of());

        FusedIssue result = verifier.verify(high, Map.of("Sample.java", ctx()));

        assertThat(result.confidence()).isBetween(0.0, 1.0);
    }

    @Test
    @DisplayName("去空白匹配方法正确")
    void shouldMatchIgnoringWhitespace() {
        assertThat(EvidenceVerifier.containsIgnoringWhitespace("a b c", "abc")).isTrue();
        assertThat(EvidenceVerifier.containsIgnoringWhitespace("a b c", "abd")).isFalse();
        assertThat(EvidenceVerifier.containsIgnoringWhitespace(null, "a")).isFalse();
        assertThat(EvidenceVerifier.containsIgnoringWhitespace("a", null)).isFalse();
        assertThat(EvidenceVerifier.containsIgnoringWhitespace("abc", "  ")).isFalse();
    }
}
