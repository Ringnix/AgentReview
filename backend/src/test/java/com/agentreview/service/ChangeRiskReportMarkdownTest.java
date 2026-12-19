package com.agentreview.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.junit.jupiter.api.Test;

class ChangeRiskReportMarkdownTest {
    @Test
    void rendersEvidenceVerbatimInFencedCodeAndTreatsPersistedProseAsText() {
        String source = "    `print` foo(\n````\n<script>const value = 1;</script>\n)";
        var json = new ObjectMapper();
        var report = json.createObjectNode().put("reason", "总体风险判断").put("sampled_files", 1).put("changed_files", 1);
        var finding = report.putArray("findings").addObject()
                .put("title", "[标题](https://example.test/title)").put("risk", "HIGH")
                .put("reason", "参数为空\n<img src=x>\n[链接](https://example.test/proof)");
        finding.putArray("evidence").addObject().put("revision", "target")
                .put("path", "odd`name.py").put("commit", "b".repeat(40)).put("line", 7).put("text", source);
        var summary = new ChangeRiskReportService.Summary("id", "例子仓库", "a".repeat(40), "b".repeat(40),
                "DONE", "HIGH", Instant.EPOCH, Instant.EPOCH);

        String markdown = ChangeRiskReportMarkdown.report(new ChangeRiskReportService.Detail(summary, report, null));
        assertThat(markdown).contains("`````\n" + source + "\n`````");
        String html = HtmlRenderer.builder().build().render(Parser.builder().build().parse(markdown));
        assertThat(html).contains("<code>odd`name.py:7</code>", "参数为空", "&lt;img src=x&gt;",
                        "<pre><code>    `print` foo(", "&lt;script&gt;const value")
                .doesNotContain("<script>", "<img", "<a href");
    }
}
