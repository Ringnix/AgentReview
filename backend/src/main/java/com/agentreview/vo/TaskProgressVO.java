package com.agentreview.vo;

import java.util.List;

/**
 * 任务进度视图。
 */
public record TaskProgressVO(Long taskId, String status, String stage, Integer progressPercent,
                             List<AgentStatusVO> agents) {
}
