package com.agentreview.detector;

import java.util.List;

/**
 * 检测器接口。模式只决定用哪个实现，下游融合链路共用。
 */
public interface Detector {

    DetectorType type();

    /** 本检测器服务的 Agent 名称。 */
    String agentName();

    /**
     * 执行检测。
     *
     * @param contexts 待分析的代码上下文
     * @return 原始问题列表；无问题时返回空列表
     */
    List<RawIssue> detect(List<CodeContext> contexts);

    /** 检测器名称，用于日志与 agent_execution 记录。 */
    default String detectorName() {
        return type().name();
    }
}
