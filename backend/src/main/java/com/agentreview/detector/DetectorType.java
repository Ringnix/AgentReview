package com.agentreview.detector;

/**
 * 检测器类型。与 agent_execution.detector_type 对应。
 */
public enum DetectorType {

    /** PMD 静态分析（规则模式）。 */
    PMD,

    /** Checkstyle 风格检查（规则模式）。 */
    CHECKSTYLE,

    /** 大模型推理（AI 模式）。 */
    LLM
}
