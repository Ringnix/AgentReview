package com.agentreview.client;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonIgnore;
import java.util.List;

/**
 * AI 服务请求与响应模型。
 *
 * <p>Python 侧使用 snake_case，故显式标注 {@link JsonProperty} 保证字段名对齐。
 * 请求与响应都需对齐，否则 FastAPI 参数校验会直接返回 400。
 */
public final class AiDtos {

    private AiDtos() {
    }

    /** 待分析文件。 */
    public record AiFileInput(@JsonProperty("file_id") Long fileId,
                              @JsonProperty("file_path") String filePath,
                              @JsonProperty("content") String content,
                              @JsonProperty("line_count") int lineCount,
                              @JsonProperty("language") String language,
                              @JsonProperty("file_kind") String fileKind,
                              @JsonProperty("target") boolean target) {
    }

    /** 提交评审请求。 */
    public record AiSubmitRequest(@JsonProperty("task_id") Long taskId,
                                  @JsonProperty("files") List<AiFileInput> files,
                                  @JsonProperty("agents") List<String> agents,
                                  @JsonProperty("review_model") String reviewModel,
                                  @JsonIgnore String apiKey,
                                  @JsonProperty("project_name") String projectName,
                                  @JsonProperty("previous_findings") List<ProjectFinding> previousFindings) {
        public AiSubmitRequest(Long taskId, List<AiFileInput> files, List<String> agents, String reviewModel,
                               String apiKey) {
            this(taskId, files, agents, reviewModel, apiKey, null, List.of());
        }
        @Override
        public String toString() { return "AiSubmitRequest[taskId=" + taskId + "]"; }
    }

    public record ProjectFinding(@JsonProperty("file_path") String filePath,
                                 @JsonProperty("start_line") Integer startLine,
                                 @JsonProperty("title") String title) {}

    /** 提交响应。 */
    public record AiSubmitResponse(@JsonProperty("accepted") boolean accepted,
                                   @JsonProperty("task_id") Long taskId) {
    }

    /** 单个 Agent 的执行结果。 */
    public record AiAgentResult(@JsonProperty("agent_name") String agentName,
                                @JsonProperty("detector_type") String detectorType,
                                @JsonProperty("status") String status,
                                @JsonProperty("attempt_count") Integer attemptCount,
                                @JsonProperty("duration_ms") Long durationMs,
                                @JsonProperty("prompt_tokens") Integer promptTokens,
                                @JsonProperty("completion_tokens") Integer completionTokens,
                                @JsonProperty("error_code") String errorCode,
                                @JsonProperty("error_message") String errorMessage,
                                @JsonProperty("raw_result") String rawResult) {
    }

    /** 任务状态。Java 轮询此结构。 */
    public record AiTaskStatus(@JsonProperty("task_id") Long taskId,
                               @JsonProperty("stage") String stage,
                               @JsonProperty("duration_ms") Long durationMs,
                               @JsonProperty("error_code") String errorCode,
                               @JsonProperty("error_message") String errorMessage,
                               @JsonProperty("agents") List<AiAgentResult> agents) {
    }

    /** 健康检查响应。不含 API Key。 */
    public record AiHealth(@JsonProperty("status") String status,
                           @JsonProperty("ai_mode_available") boolean aiModeAvailable,
                           @JsonProperty("glm_base_url") String glmBaseUrl,
                           @JsonProperty("glm_model") String glmModel) {
    }
}
