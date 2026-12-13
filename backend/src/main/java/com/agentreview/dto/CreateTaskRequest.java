package com.agentreview.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;

/**
 * 创建评审任务请求。
 *
 * <p>约定：
 * <ul>
 *   <li>{@code reviewMode} 为空时取系统默认模式；创建后不可更改。</li>
 *   <li>{@code enabledAgents} 为 null 表示未传，取默认四个专业 Agent；
 *       传空列表表示显式不选，返回 42203。</li>
 * </ul>
 */
public record CreateTaskRequest(
        @NotNull(message = "不能为空") Long projectId,
        @NotNull(message = "不能为空") Long submissionId,

        /** RULE / AI；为空时取系统默认模式。 */
        @Pattern(regexp = "^$|^(RULE|AI)$", message = "只能是 RULE 或 AI")
        String reviewMode,

        /** ALL / FILES / SNIPPET */
        @Pattern(regexp = "^$|^(ALL|FILES|SNIPPET)$", message = "只能是 ALL、FILES 或 SNIPPET")
        String scopeType,

        /** scopeType=FILES 时必填且非空。 */
        List<Long> scopeFileIds,

        /** null 取默认；空列表视为未选择。 */
        List<String> enabledAgents,

        List<String> severityFilter) {
}
