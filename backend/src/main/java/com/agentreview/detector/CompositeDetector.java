package com.agentreview.detector;

import java.util.ArrayList;
import java.util.List;

/**
 * 组合检测器。同一 Agent 需要多个引擎时使用（如 QualityAgent 同时用 PMD 与 Checkstyle）。
 */
public class CompositeDetector implements Detector {

    private final String agentName;
    private final List<Detector> delegates;

    public CompositeDetector(String agentName, List<Detector> delegates) {
        this.agentName = agentName;
        this.delegates = List.copyOf(delegates);
    }

    @Override
    public DetectorType type() {
        return delegates.isEmpty() ? DetectorType.PMD : delegates.get(0).type();
    }

    @Override
    public String agentName() {
        return agentName;
    }

    @Override
    public String detectorName() {
        return delegates.stream()
                .map(Detector::detectorName)
                .reduce((a, b) -> a + "+" + b)
                .orElse("NONE");
    }

    @Override
    public List<RawIssue> detect(List<CodeContext> contexts) {
        List<RawIssue> all = new ArrayList<>();
        for (Detector delegate : delegates) {
            all.addAll(delegate.detect(contexts));
        }
        return all;
    }

    public List<Detector> delegates() {
        return delegates;
    }
}
