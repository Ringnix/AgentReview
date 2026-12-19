package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.agentreview.detector.RawIssue;
import com.agentreview.entity.AgentExecution;
import org.springframework.jdbc.core.JdbcTemplate;
import com.agentreview.mapper.AgentExecutionMapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

class TaskIntegrationTest extends IntegrationTestSupport {

    private static final String PASSWORD = "Passw0rd!123";

    @Autowired
    private AgentExecutionMapper agentExecutionMapper;

    @Test
    void shouldRejectSubmissionFromAnotherProjectOfTheSameAccount() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = newProject(token, "评审项目");
        Long otherProjectId = newProject(token, "提交来源项目");
        Long submissionId = newSnippetSubmission(token, otherProjectId, "OrderService.java", SAMPLE_BAD_CODE);

        mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "projectId", projectId, "submissionId", submissionId, "reviewMode", "RULE"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001))
                .andExpect(jsonPath("$.message").value("代码提交不属于所选项目"));
    }

    @Test
    void shouldCancelAndRetryTheSameTask() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        String otherToken = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "取消与重试");
        Long taskId = createTask(token, projectId, createSubmission(token, projectId), "RULE");
        String path = "/api/review-tasks/" + taskId;

        mockMvc.perform(post(path + "/cancel").header(HttpHeaders.AUTHORIZATION, bearer(otherToken)))
                .andExpect(status().isForbidden());
        mockMvc.perform(post(path + "/retry").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnprocessableEntity());
        mockMvc.perform(post(path + "/cancel").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
        taskExecutor.execute(taskId);
        mockMvc.perform(get(path + "/progress").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"))
                .andExpect(jsonPath("$.data.progressPercent").value(100));

        mockMvc.perform(post(path + "/retry").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
        taskExecutor.execute(taskId);
        mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewMode").value("RULE"))
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));
        mockMvc.perform(post(path + "/cancel").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isUnprocessableEntity());
    }

    @Test
    void shouldRetryOnlyTheRequestedFailedAgentAndReplaceReport() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "只重试失败维度");
        Long taskId = createTask(token, projectId, createSubmission(token, projectId), "RULE");
        String path = "/api/review-tasks/" + taskId;
        taskExecutor.execute(taskId);

        // 将该测试创建的任务置成一个成功后保留部分覆盖的状态。
        agentExecutionMapper.update(null, new LambdaUpdateWrapper<AgentExecution>()
                .eq(AgentExecution::getTaskId, taskId)
                .eq(AgentExecution::getAgentName, "PerformanceAgent")
                .set(AgentExecution::getStatus, "FAILED")
                .set(AgentExecution::getErrorCode, "AGENT_ERROR"));

        mockMvc.perform(post(path + "/retry").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"agentNames":["BugAgent"]}
                                """))
                .andExpect(status().isUnprocessableEntity());
        mockMvc.perform(post(path + "/retry").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("""
                                {"agentNames":["PerformanceAgent"]}
                                """))
                .andExpect(status().isOk());
        taskExecutor.execute(taskId);
        mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.agents[0].attemptCount").value(1))
                .andExpect(jsonPath("$.data.agents[2].attemptCount").value(2))
                .andExpect(jsonPath("$.data.agents[2].errorCode").doesNotExist());
        mockMvc.perform(get("/api/reports/" + taskId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk());
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void shouldRetryAggregationWithOneRelationPerAgentAndIssue() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "汇总失败后复用结果");
        Long taskId = createTask(token, projectId, createSubmission(token, projectId), "RULE");
        taskExecutor.execute(taskId);
        var duplicates = List.of(
                new RawIssue("BugAgent", "PMD", "OrderService.java", 2, 2, "BUG", "HIGH",
                        "相同问题", "第一条描述", null, null, 0.95, null, "{\"source\":1}"),
                new RawIssue("BugAgent", "PMD", "OrderService.java", 2, 2, "BUG", "HIGH",
                        "相同问题", "第二条描述", null, null, 0.90, null, "{\"source\":2}"));
        agentExecutionMapper.update(null, new LambdaUpdateWrapper<AgentExecution>()
                .eq(AgentExecution::getTaskId, taskId)
                .eq(AgentExecution::getAgentName, "BugAgent")
                .set(AgentExecution::getRawResult, objectMapper.writeValueAsString(duplicates)));
        jdbc.update("UPDATE review_task SET status = 'FAILED', error_code = 'INTERNAL_ERROR' WHERE id = ?", taskId);
        String path = "/api/review-tasks/" + taskId;
        mockMvc.perform(post(path + "/retry").header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"aggregateOnly\":true}"))
                .andExpect(status().isOk());
        taskExecutor.execute(taskId);
        mockMvc.perform(get(path).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andExpect(jsonPath("$.data.agents[0].attemptCount").value(1));
        Integer count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM issue_agent_relation r JOIN review_issue i ON i.id = r.issue_id
                WHERE i.task_id = ? AND i.title = '相同问题'
                """, Integer.class, taskId);
        assertThat(count).isEqualTo(1);
    }

    private Long createProject(String token, String name) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("name", name));
        MvcResult result = mockMvc.perform(post("/api/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        return dataOf(result).path("id").asLong();
    }

    private Long createSubmission(String token, Long projectId) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId,
                "fileName", "OrderService.java",
                "code", "public class OrderService {\n  public int f(String s) { return s.length(); }\n}"));
        MvcResult result = mockMvc.perform(post("/api/submissions/snippet")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        return dataOf(result).path("submissionId").asLong();
    }

    private Long createTask(String token, Long projectId, Long submissionId, String mode) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId,
                "submissionId", submissionId,
                "reviewMode", mode));
        MvcResult result = mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        return dataOf(result).path("taskId").asLong();
    }

    @Test
    @DisplayName("创建规则模式任务并查询详情、进度与 Agent 状态")
    void shouldCreateRuleModeTask() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "任务项目");
        Long submissionId = createSubmission(token, projectId);

        MvcResult createResult = mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "projectId", projectId,
                                "submissionId", submissionId,
                                "reviewMode", "RULE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewMode").value("RULE"))
                .andExpect(jsonPath("$.data.status").value("PENDING"))
                .andExpect(jsonPath("$.data.enabledAgents.length()").value(4))
                .andReturn();

        Long taskId = dataOf(createResult).path("taskId").asLong();

        mockMvc.perform(get("/api/review-tasks/" + taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewMode").value("RULE"))
                .andExpect(jsonPath("$.data.agents.length()").value(4))
                .andExpect(jsonPath("$.data.agents[0].detectorType").value("PMD"));

        mockMvc.perform(get("/api/review-tasks/" + taskId + "/progress")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.progressPercent").value(0))
                .andExpect(jsonPath("$.data.stage").value("WAITING"));

        mockMvc.perform(get("/api/review-tasks/" + taskId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4));
    }

    @Test
    @DisplayName("QualityAgent 在规则模式下使用 CHECKSTYLE 检测器")
    void shouldUseCheckstyleForQualityAgent() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "任务项目");
        Long submissionId = createSubmission(token, projectId);
        Long taskId = createTask(token, projectId, submissionId, "RULE");

        MvcResult result = mockMvc.perform(get("/api/review-tasks/" + taskId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode agents = dataOf(result);
        String qualityDetector = null;
        for (JsonNode agent : agents) {
            if ("QualityAgent".equals(agent.path("agentName").asText())) {
                qualityDetector = agent.path("detectorType").asText();
            }
        }
        assertThat(qualityDetector).isEqualTo("CHECKSTYLE");
    }

    @Test
    @DisplayName("未指定模式时取系统默认模式")
    void shouldUseDefaultMode() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "任务项目");
        Long submissionId = createSubmission(token, projectId);

        MvcResult result = mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "projectId", projectId, "submissionId", submissionId))))
                .andExpect(status().isOk())
                .andReturn();

        String mode = dataOf(result).path("reviewMode").asText();
        assertThat(mode).isIn("AI", "RULE");
    }

    @Test
    @DisplayName("非法模式值返回 40001")
    void shouldRejectInvalidMode() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "任务项目");
        Long submissionId = createSubmission(token, projectId);

        mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "projectId", projectId,
                                "submissionId", submissionId,
                                "reviewMode", "HYBRID"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("显式传空 Agent 列表返回 42203")
    void shouldRejectEmptyAgentList() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "任务项目");
        Long submissionId = createSubmission(token, projectId);

        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId,
                "submissionId", submissionId,
                "reviewMode", "RULE",
                "enabledAgents", List.of()));

        mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.code").value(42203));
    }

    @Test
    @DisplayName("未知 Agent 名称返回 40001")
    void shouldRejectUnknownAgent() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "任务项目");
        Long submissionId = createSubmission(token, projectId);

        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId,
                "submissionId", submissionId,
                "reviewMode", "RULE",
                "enabledAgents", List.of("NotAnAgent")));

        mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(40001));
    }

    @Test
    @DisplayName("只启用部分 Agent 时按固定顺序返回")
    void shouldSupportPartialAgents() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "任务项目");
        Long submissionId = createSubmission(token, projectId);

        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId,
                "submissionId", submissionId,
                "reviewMode", "RULE",
                "enabledAgents", List.of("SecurityAgent", "BugAgent")));

        MvcResult result = mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode agents = dataOf(result).path("enabledAgents");
        assertThat(agents).hasSize(2);
        assertThat(agents.get(0).asText()).isEqualTo("BugAgent");
        assertThat(agents.get(1).asText()).isEqualTo("SecurityAgent");
    }

    @Test
    @DisplayName("任务列表只返回自己的任务")
    void shouldListOnlyOwnTasks() throws Exception {
        String tokenA = registerAndLogin(uniqueUsername(), PASSWORD);
        String tokenB = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(tokenA, "A 项目");
        Long submissionId = createSubmission(tokenA, projectId);
        Long taskId = createTask(tokenA, projectId, submissionId, "RULE");

        mockMvc.perform(get("/api/review-tasks")
                        .param("current", "1").param("pageSize", "10")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenA)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));

        mockMvc.perform(get("/api/review-tasks")
                        .param("current", "1").param("pageSize", "10")
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenB)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mockMvc.perform(get("/api/review-tasks/" + taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(tokenB)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("执行日志可查询")
    void shouldQueryLogs() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "任务项目");
        Long submissionId = createSubmission(token, projectId);
        Long taskId = createTask(token, projectId, submissionId, "RULE");

        mockMvc.perform(get("/api/review-tasks/" + taskId + "/logs")
                        .param("current", "1").param("pageSize", "20")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1))
                .andExpect(jsonPath("$.data.records[0].stage").value("DISPATCH"));
    }

    @Test
    @DisplayName("任务不存在时返回 40301，不泄露存在性")
    void shouldNotLeakTaskExistence() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);

        mockMvc.perform(get("/api/review-tasks/99999999")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(40301));
    }

    @Test
    @DisplayName("存在任务的项目不能删除")
    void shouldRejectDeleteProjectWithTasks() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "有任务的项目");
        Long submissionId = createSubmission(token, projectId);
        createTask(token, projectId, submissionId, "RULE");

        mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .delete("/api/projects/" + projectId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(40902));
    }

    @Test
    @DisplayName("项目评审历史接口返回该项目下的任务")
    void shouldListProjectTaskHistory() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "历史项目");
        Long submissionId = createSubmission(token, projectId);
        createTask(token, projectId, submissionId, "RULE");

        mockMvc.perform(get("/api/projects/" + projectId + "/review-tasks")
                        .param("current", "1").param("pageSize", "10")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
    }
}
