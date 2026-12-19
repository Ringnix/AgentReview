package com.agentreview.service;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ChangeRiskReportComparisonTest {
    private final ObjectMapper json = new ObjectMapper();

    @Test
    void matchesAcrossLineMovesAndKeepsSameNamedFindingsInOtherDeclarationsSeparate() {
        JsonNode previous = finding("Limit  Check", "HIGH", "Cart.update", 3, "return 41");
        JsonNode revised = finding(" limit check ", "MEDIUM", "Cart.update", 14, "return 42");
        JsonNode removed = finding("Limit Check", "LOW", "Cart.restore", 5, "return 19");
        JsonNode added = finding("Limit Check", "LOW", "Cart.create", 3, "return 21");
        JsonNode stable = finding("Default case", "LOW", null, 8, "return 11");
        var result = ChangeRiskReportComparison.between(detail(previous, removed, stable),
                detail(revised, added, finding("Default case", "LOW", null, 9, "return 11")));

        assertThat(result.riskChanges()).containsExactly(new ChangeRiskReportComparison.RiskChange(previous, revised));
        assertThat(result.disappeared()).containsExactly(removed);
        assertThat(result.added()).containsExactly(added);
        assertThat(result.unchanged()).isEqualTo(1);
        assertThat(result.uncertain()).isEmpty();
    }

    @Test
    void matchesUniqueSourceWithinSharedDeclarationAndLeavesAmbiguousFindingsForReview() {
        JsonNode oldUnique = finding("Return value", "HIGH", "Cart.update", 3, "return 10");
        JsonNode newUnique = finding("Return value", "MEDIUM", "Cart.update", 8, "return 10");
        JsonNode oldA = finding("Return value", "LOW", "Cart.update", 4, "return 12");
        JsonNode oldB = finding("Return value", "LOW", "Cart.update", 5, "return 13");
        JsonNode newA = finding("Return value", "HIGH", "Cart.update", 9, "return 14");
        var result = ChangeRiskReportComparison.between(detail(oldUnique, oldA, oldB), detail(newA, newUnique));

        assertThat(result.riskChanges()).containsExactly(new ChangeRiskReportComparison.RiskChange(oldUnique, newUnique));
        assertThat(result.uncertain()).containsExactly(new ChangeRiskReportComparison.Uncertain(List.of(oldA, oldB), List.of(newA)));
        assertThat(result.added()).isEmpty();
        assertThat(result.disappeared()).isEmpty();
    }

    private JsonNode finding(String title, String risk, String name, int line, String text) {
        var finding = json.createObjectNode().put("title", title).put("risk", risk);
        var evidence = finding.putArray("evidence").addObject()
                .put("path", "cart.py").put("line", line).put("text", text);
        if (name != null) {
            evidence.putObject("symbol").put("kind", "method").put("name", name);
        }
        return finding;
    }

    private ChangeRiskReportService.Detail detail(JsonNode... findings) {
        var summary = new ChangeRiskReportService.Summary("id", "cart", "a", "b", "DONE", "HIGH",
                Instant.EPOCH, Instant.EPOCH);
        ArrayNode items = json.createArrayNode().addAll(List.of(findings));
        return new ChangeRiskReportService.Detail(summary, json.createObjectNode().set("findings", items), null);
    }
}
