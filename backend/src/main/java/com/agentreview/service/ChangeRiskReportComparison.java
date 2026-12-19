package com.agentreview.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.StreamSupport;

public record ChangeRiskReportComparison(
        Snapshot baseline, Snapshot comparison, List<JsonNode> added, List<JsonNode> disappeared,
        List<RiskChange> riskChanges, int unchanged, List<Uncertain> uncertain) {

    private static final Comparator<Anchor> ANCHOR_ORDER = Comparator.comparing(Anchor::path)
            .thenComparing(Anchor::kind).thenComparing(Anchor::location);

    static ChangeRiskReportComparison between(ChangeRiskReportService.Detail baseline,
                                              ChangeRiskReportService.Detail comparison) {
        Map<Identity, List<JsonNode>> before = groups(baseline.report());
        Map<Identity, List<JsonNode>> after = groups(comparison.report());
        var identities = new LinkedHashSet<>(before.keySet());
        identities.addAll(after.keySet());
        var added = new ArrayList<JsonNode>();
        var disappeared = new ArrayList<JsonNode>();
        var changes = new ArrayList<RiskChange>();
        var uncertain = new ArrayList<Uncertain>();
        int unchanged = 0;
        for (Identity identity : identities) {
            List<JsonNode> left = new ArrayList<>(before.getOrDefault(identity, List.of()));
            List<JsonNode> right = new ArrayList<>(after.getOrDefault(identity, List.of()));
            for (JsonNode finding : List.copyOf(left)) {
                List<Anchor> fingerprint = anchors(finding, true);
                List<JsonNode> matches = right.stream().filter(other -> anchors(other, true).equals(fingerprint)).toList();
                if (!fingerprint.isEmpty() && matches.size() == 1
                        && left.stream().filter(other -> anchors(other, true).equals(fingerprint)).count() == 1) {
                    JsonNode match = matches.get(0);
                    unchanged += compareRisk(finding, match, changes);
                    left.remove(finding);
                    right.remove(match);
                }
            }
            if (left.isEmpty()) {
                added.addAll(right);
            } else if (right.isEmpty()) {
                disappeared.addAll(left);
            } else if (left.size() == 1 && right.size() == 1 && !identity.anchors().isEmpty()) {
                unchanged += compareRisk(left.get(0), right.get(0), changes);
            } else {
                uncertain.add(new Uncertain(left, right));
            }
        }
        return new ChangeRiskReportComparison(snapshot(baseline), snapshot(comparison), added, disappeared,
                changes, unchanged, uncertain);
    }

    private static int compareRisk(JsonNode before, JsonNode after, List<RiskChange> changes) {
        if (before.path("risk").equals(after.path("risk"))) {
            return 1;
        }
        changes.add(new RiskChange(before, after));
        return 0;
    }

    private static Map<Identity, List<JsonNode>> groups(JsonNode report) {
        var groups = new LinkedHashMap<Identity, List<JsonNode>>();
        for (JsonNode finding : report.path("findings")) {
            String title = Normalizer.normalize(finding.path("title").asText(), Normalizer.Form.NFKC)
                    .strip().replaceAll("(?U)\\s+", " ").toLowerCase(Locale.ROOT);
            groups.computeIfAbsent(new Identity(title, anchors(finding, false)), ignored -> new ArrayList<>())
                    .add(finding);
        }
        return groups;
    }

    private static List<Anchor> anchors(JsonNode finding, boolean exactSource) {
        return StreamSupport.stream(finding.path("evidence").spliterator(), false)
                .map(evidence -> {
                    String path = evidence.path("path").asText();
                    JsonNode symbol = evidence.path("symbol");
                    String name = symbol.path("name").asText();
                    if (exactSource || name.isEmpty()) {
                        return new Anchor(path, "source", evidence.path("text").asText().strip());
                    }
                    return new Anchor(path, symbol.path("kind").asText(), name);
                })
                .filter(anchor -> !anchor.path().isBlank() && !anchor.location().isBlank())
                .distinct().sorted(ANCHOR_ORDER).toList();
    }

    private static Snapshot snapshot(ChangeRiskReportService.Detail detail) {
        JsonNode report = detail.report();
        long failedAgents = StreamSupport.stream(report.path("agents").spliterator(), false)
                .filter(agent -> !"SUCCESS".equals(agent.path("status").asText())).count();
        return new Snapshot(detail.summary(), report.path("reason").asText(), report.path("sampled_files").asInt(),
                report.path("changed_files").asInt(), report.path("sampling_limited").asBoolean(), failedAgents);
    }

    private record Identity(String title, List<Anchor> anchors) {}

    private record Anchor(String path, String kind, String location) {}

    public record Snapshot(ChangeRiskReportService.Summary summary, String reason, int sampledFiles, int changedFiles,
                           boolean samplingLimited, long failedAgents) {}

    public record RiskChange(JsonNode before, JsonNode after) {}

    public record Uncertain(List<JsonNode> before, List<JsonNode> after) {}
}
