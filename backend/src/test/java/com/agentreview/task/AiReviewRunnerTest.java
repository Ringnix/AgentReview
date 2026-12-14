package com.agentreview.task;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.agentreview.client.AiDtos;
import com.agentreview.client.AiServiceClient;
import com.agentreview.common.BizException;
import com.agentreview.common.ErrorCode;
import com.agentreview.config.AiServiceProperties;
import com.agentreview.detector.CodeContext;
import com.agentreview.detector.RawIssue;
import com.agentreview.entity.AgentExecution;
import com.agentreview.entity.ReviewTask;
import com.agentreview.fusion.IssueParser;
import com.agentreview.service.SysConfigService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class AiReviewRunnerTest {

    private AiServiceClient aiServiceClient;
    private AiReviewRunner runner;
    private RecordingWriter writer;

    private static final String CODE = """
            public class OrderService {
                public int f(String s) {
                    return s.length();
                }
            }
            """;

    @BeforeEach
    void setUp() {
        aiServiceClient = mock(AiServiceClient.class);
        runner = new AiReviewRunner(aiServiceClient,
                new AiServiceProperties("http://127.0.0.1:8000", "secret", 3000L, 200L),
                new IssueParser(new ObjectMapper()), mock(SysConfigService.class));
        writer = new RecordingWriter();
    }

    private ReviewTask task() {
        ReviewTask task = new ReviewTask();
        task.setId(1L);
        task.setReviewMode("AI");
        return task;
    }

    private List<CodeContext> contexts() {
        return List.of(new CodeContext(1L, "OrderService.java", CODE,
                CODE.split("\n", -1).length, "hash"));
    }

    private List<AgentExecution> executions(String... names) {
        List<AgentExecution> list = new ArrayList<>();
        long id = 1L;
        for (String name : names) {
            AgentExecution e = new AgentExecution();
            e.setId(id++);
            e.setTaskId(1L);
            e.setAgentName(name);
            e.setStatus("PENDING");
            e.setAttemptCount(0);
            list.add(e);
        }
        return list;
    }

    private AiDtos.AiTaskStatus status(String stage, AiDtos.AiAgentResult... agents) {
        return new AiDtos.AiTaskStatus(1L, stage, 1000L, null, null, List.of(agents));
    }

    private AiDtos.AiAgentResult success(String name, String raw) {
        return new AiDtos.AiAgentResult(name, "LLM", "SUCCESS", 1, 500L, 10, 20, null, null, raw);
    }

    private AiDtos.AiAgentResult failed(String name, String code) {
        return new AiDtos.AiAgentResult(name, "LLM", "FAILED", 1, 100L, null, null, code, "失败", null);
    }

    @Test
    @DisplayName("提交请求包含任务、文件与 Agent 列表")
    void shouldSubmitWithCorrectPayload() {
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("DONE",
                success("BugAgent", "{\"issues\":[]}")));

        runner.run(task(), contexts(), executions("BugAgent"), writer);

        verify(aiServiceClient, times(1)).submit(any(AiDtos.AiSubmitRequest.class));
    }

    @Test
    @DisplayName("解析 Agent 原始输出为 RawIssue")
    void shouldParseRawResult() {
        String raw = """
                {"issues":[{"file_path":"OrderService.java","start_line":3,"category":"bug",
                "severity":"warning","title":"空指针风险","description":"s 可能为 null",
                "evidence":"return s.length();","suggestion":"先判空","confidence":0.8}]}
                """;
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("DONE",
                success("BugAgent", raw)));

        AiReviewRunner.AiRunResult result =
                runner.run(task(), contexts(), executions("BugAgent"), writer);

        assertThat(result.issues()).hasSize(1);
        RawIssue issue = result.issues().get(0);
        assertThat(issue.agentName()).isEqualTo("BugAgent");
        assertThat(issue.filePath()).isEqualTo("OrderService.java");
        assertThat(issue.severity()).isEqualTo("MEDIUM");
        assertThat(issue.category()).isEqualTo("BUG");
        assertThat(issue.confidence()).isEqualTo(0.8);
        assertThat(result.allFailed()).isFalse();
    }

    @Test
    @DisplayName("实测 E-01/E-02：带围栏的裸数组输出也能解析")
    void shouldParseFencedBareArray() {
        String raw = """
                ```json
                [{"file_path":"OrderService.java","start_line":3,"category":"BUG",
                "severity":"HIGH","title":"空指针","description":"描述"}]
                ```
                """;
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("DONE",
                success("BugAgent", raw)));

        AiReviewRunner.AiRunResult result =
                runner.run(task(), contexts(), executions("BugAgent"), writer);

        assertThat(result.issues()).hasSize(1);
        assertThat(result.issues().get(0).title()).isEqualTo("空指针");
    }

    @Test
    @DisplayName("多个 Agent 的结果分别归因")
    void shouldAttributeIssuesToAgents() {
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("DONE",
                success("BugAgent", "{\"issues\":[{\"file_path\":\"A.java\",\"start_line\":1,"
                        + "\"category\":\"BUG\",\"severity\":\"HIGH\",\"title\":\"t1\","
                        + "\"description\":\"d\"}]}"),
                success("SecurityAgent", "{\"issues\":[{\"file_path\":\"A.java\",\"start_line\":2,"
                        + "\"category\":\"SECURITY\",\"severity\":\"CRITICAL\",\"title\":\"t2\","
                        + "\"description\":\"d\"}]}")));

        AiReviewRunner.AiRunResult result = runner.run(task(), contexts(),
                executions("BugAgent", "SecurityAgent"), writer);

        assertThat(result.issues()).hasSize(2);
        assertThat(result.issues()).extracting(RawIssue::agentName)
                .containsExactlyInAnyOrder("BugAgent", "SecurityAgent");
    }

    @Test
    @DisplayName("部分 Agent 失败时任务仍继续，结果标记非全部失败")
    void shouldKeepPartialSuccess() {
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("DONE",
                success("BugAgent", "{\"issues\":[]}"),
                failed("SecurityAgent", "LLM_RATE_LIMIT")));

        AiReviewRunner.AiRunResult result = runner.run(task(), contexts(),
                executions("BugAgent", "SecurityAgent"), writer);

        assertThat(result.allFailed()).isFalse();
        assertThat(writer.finished).extracting(RecordingWriter.Record::status)
                .containsExactlyInAnyOrder("SUCCESS", "FAILED");
    }

    @Test
    @DisplayName("全部 Agent 失败时标记 allFailed")
    void shouldMarkAllFailed() {
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("FAILED",
                failed("BugAgent", "LLM_AUTH_ERROR")));

        AiReviewRunner.AiRunResult result =
                runner.run(task(), contexts(), executions("BugAgent"), writer);

        assertThat(result.allFailed()).isTrue();
    }

    @Test
    @DisplayName("输出解析失败时 Agent 标记失败")
    void shouldHandleUnparseableOutput() {
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("DONE",
                success("BugAgent", "not json at all")));

        AiReviewRunner.AiRunResult result =
                runner.run(task(), contexts(), executions("BugAgent"), writer);

        assertThat(result.issues()).isEmpty();
        assertThat(result.allFailed()).isTrue();
        assertThat(writer.finished).containsExactly(new RecordingWriter.Record("BugAgent", "FAILED", "PARSE_ERROR"));
    }

    @Test
    @DisplayName("AI 服务未返回某 Agent 结果时标记失败")
    void shouldMarkMissingAgentResult() {
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("DONE"));

        runner.run(task(), contexts(), executions("BugAgent"), writer);

        assertThat(writer.finished).hasSize(1);
        assertThat(writer.finished.get(0).status()).isEqualTo("FAILED");
        assertThat(writer.finished.get(0).errorCode()).isEqualTo("NO_RESULT");
    }

    @Test
    @DisplayName("轮询直到 DONE 才返回")
    void shouldPollUntilDone() {
        when(aiServiceClient.getStatus(anyLong()))
                .thenReturn(status("RUNNING"))
                .thenReturn(status("DONE", success("BugAgent", "{\"issues\":[]}")));

        runner.run(task(), contexts(), executions("BugAgent"), writer);

        verify(aiServiceClient, times(2)).getStatus(1L);
    }

    @Test
    @DisplayName("AI 服务不可达时抛出 50301")
    void shouldThrowWhenServiceUnavailable() {
        when(aiServiceClient.submit(any())).thenThrow(
                new BizException(ErrorCode.AI_SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> runner.run(task(), contexts(), executions("BugAgent"), writer))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).getErrorCode())
                .isEqualTo(ErrorCode.AI_SERVICE_UNAVAILABLE);
    }

    @Test
    @DisplayName("提交前先把 Agent 标记为运行中")
    void shouldMarkAgentsRunning() {
        when(aiServiceClient.getStatus(anyLong())).thenReturn(status("DONE",
                success("BugAgent", "{\"issues\":[]}")));

        runner.run(task(), contexts(), executions("BugAgent"), writer);

        assertThat(writer.running).hasSize(1);
        assertThat(writer.running.get(0).getAgentName()).isEqualTo("BugAgent");
    }

    /** 记录状态回写，供断言使用。 */
    private static final class RecordingWriter implements AiReviewRunner.AgentStatusWriter {

        private final List<AgentExecution> running = new ArrayList<>();
        private final List<Record> finished = new ArrayList<>();

        record Record(String agentName, String status, String errorCode) {
        }

        @Override
        public void markRunning(AgentExecution execution) {
            running.add(execution);
        }

        @Override
        public void markFinished(AgentExecution execution, String status, Long durationMs,
                                 Integer promptTokens, Integer completionTokens,
                                 String errorCode, String errorMessage, String rawResult) {
            finished.add(new Record(execution.getAgentName(), status, errorCode));
        }
    }
}
