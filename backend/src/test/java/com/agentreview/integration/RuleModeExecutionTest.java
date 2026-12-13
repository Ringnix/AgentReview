package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.agentreview.entity.IssueAgentRelation;
import com.agentreview.entity.ReviewIssue;
import com.agentreview.entity.ReviewReport;
import com.agentreview.mapper.IssueAgentRelationMapper;
import com.agentreview.mapper.ReviewIssueMapper;
import com.agentreview.mapper.ReviewReportMapper;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 规则模式端到端执行测试。同步调用执行器以获得确定性。
 *
 * <p>问题与报告数据直接查库验证；对外查询接口属于阶段 5 范围。
 */
class RuleModeExecutionTest extends IntegrationTestSupport {

    private static final String PASSWORD = "Passw0rd!123";

    /** 含明显问题的样例代码：空 catch 块。 */
    private static final String BAD_CODE = """
            public class OrderService {
                public int calc(int a, int b) {
                    try {
                        return a / b;
                    } catch (Exception e) {
                    }
                    return 0;
                }
            }
            """;

    private static final String CLEAN_CODE = """
            public class Clean {
                public int add(int a, int b) {
                    return a + b;
                }
            }
            """;

    @Autowired
    private ReviewIssueMapper issueMapper;

    @Autowired
    private ReviewReportMapper reportMapper;

    @Autowired
    private IssueAgentRelationMapper relationMapper;

    private Long createProject(String token, String name) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of("name", name));
        MvcResult result = mockMvc.perform(post("/api/projects")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        return dataOf(result).path("id").asLong();
    }

    private Long createSubmission(String token, Long projectId, String code) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId, "fileName", "OrderService.java", "code", code));
        MvcResult result = mockMvc.perform(post("/api/submissions/snippet")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        return dataOf(result).path("submissionId").asLong();
    }

    private Long createTask(String token, Long projectId, Long submissionId) throws Exception {
        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId, "submissionId", submissionId, "reviewMode", "RULE"));
        MvcResult result = mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        return dataOf(result).path("taskId").asLong();
    }

    private List<ReviewIssue> issuesOf(Long taskId) {
        return issueMapper.selectList(new LambdaQueryWrapper<ReviewIssue>()
                .eq(ReviewIssue::getTaskId, taskId));
    }

    @Test
    @DisplayName("规则模式任务执行完成并产出问题与报告")
    void shouldExecuteRuleModeTask() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "规则模式项目");
        Long submissionId = createSubmission(token, projectId, BAD_CODE);
        Long taskId = createTask(token, projectId, submissionId);

        taskExecutor.execute(taskId);

        MvcResult detail = mockMvc.perform(get("/api/review-tasks/" + taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"))
                .andReturn();

        JsonNode data = dataOf(detail);
        assertThat(data.path("issueCount").asInt()).isPositive();
        assertThat(data.path("durationMs").asLong()).isNotNegative();
        assertThat(data.path("errorCode").isNull()).isTrue();

        assertThat(issuesOf(taskId)).isNotEmpty();
        assertThat(reportMapper.selectOne(new LambdaQueryWrapper<ReviewReport>()
                .eq(ReviewReport::getTaskId, taskId))).isNotNull();
    }

    @Test
    @DisplayName("执行后 Agent 状态与耗时落库")
    void shouldRecordAgentStatus() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "规则模式项目");
        Long submissionId = createSubmission(token, projectId, BAD_CODE);
        Long taskId = createTask(token, projectId, submissionId);

        taskExecutor.execute(taskId);

        MvcResult result = mockMvc.perform(get("/api/review-tasks/" + taskId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode agents = dataOf(result);
        assertThat(agents).hasSize(4);
        for (JsonNode agent : agents) {
            assertThat(agent.path("status").asText()).isIn("SUCCESS", "FAILED");
            assertThat(agent.path("attemptCount").asInt()).isEqualTo(1);
            assertThat(agent.path("durationMs").asLong()).isNotNegative();
        }
    }

    @Test
    @DisplayName("进度计算在完成后为 100")
    void shouldShowFullProgressAfterCompletion() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "规则模式项目");
        Long submissionId = createSubmission(token, projectId, BAD_CODE);
        Long taskId = createTask(token, projectId, submissionId);

        taskExecutor.execute(taskId);

        mockMvc.perform(get("/api/review-tasks/" + taskId + "/progress")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.progressPercent").value(100))
                .andExpect(jsonPath("$.data.stage").value("DONE"));
    }

    @Test
    @DisplayName("问题字段完整且证据通过核验")
    void shouldPersistCompleteIssues() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "规则模式项目");
        Long submissionId = createSubmission(token, projectId, BAD_CODE);
        Long taskId = createTask(token, projectId, submissionId);

        taskExecutor.execute(taskId);

        List<ReviewIssue> issues = issuesOf(taskId);
        assertThat(issues).isNotEmpty();

        for (ReviewIssue issue : issues) {
            assertThat(issue.getFilePath()).isEqualTo("OrderService.java");
            assertThat(issue.getSeverity()).isIn("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");
            assertThat(issue.getCategory()).isIn("BUG", "SECURITY", "PERFORMANCE", "QUALITY");
            assertThat(issue.getStatus()).isEqualTo("OPEN");
            assertThat(issue.getVerifyFlag()).isEqualTo("VERIFIED");
            assertThat(issue.getRuleId()).isNotBlank();
            assertThat(issue.getStartLine()).isPositive();
            assertThat(issue.getEvidence()).isNotBlank();
            assertThat(issue.getConfidence()).isNotNull();
        }
    }

    @Test
    @DisplayName("每个问题都有来源 Agent 关联记录")
    void shouldPersistSourceRelations() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "规则模式项目");
        Long submissionId = createSubmission(token, projectId, BAD_CODE);
        Long taskId = createTask(token, projectId, submissionId);

        taskExecutor.execute(taskId);

        List<ReviewIssue> issues = issuesOf(taskId);
        assertThat(issues).isNotEmpty();

        for (ReviewIssue issue : issues) {
            List<IssueAgentRelation> relations = relationMapper.selectList(
                    new LambdaQueryWrapper<IssueAgentRelation>()
                            .eq(IssueAgentRelation::getIssueId, issue.getId()));
            assertThat(relations).isNotEmpty();
            assertThat(relations.get(0).getAgentExecutionId()).isNotNull();
        }
    }

    @Test
    @DisplayName("报告含统计、结论与 Markdown 全文")
    void shouldGenerateReport() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "规则模式项目");
        Long submissionId = createSubmission(token, projectId, BAD_CODE);
        Long taskId = createTask(token, projectId, submissionId);

        taskExecutor.execute(taskId);

        ReviewReport report = reportMapper.selectOne(new LambdaQueryWrapper<ReviewReport>()
                .eq(ReviewReport::getTaskId, taskId));

        assertThat(report).isNotNull();
        assertThat(report.getConclusion()).isIn("PASS", "WARN", "FAIL");
        assertThat(report.getSummary()).contains("规则");
        assertThat(report.getStatisticsJson()).contains("bySeverity").contains("byCategory");
        assertThat(report.getContentMd()).contains("# 代码评审报告");
        assertThat(report.getContentMd()).contains("严重程度分布");
        assertThat(report.getContentMd()).contains("问题清单");
    }

    @Test
    @DisplayName("干净代码不产生功能、安全或性能类问题")
    void shouldNotReportFunctionalIssuesForCleanCode() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "干净项目");
        Long submissionId = createSubmission(token, projectId, CLEAN_CODE);
        Long taskId = createTask(token, projectId, submissionId);

        taskExecutor.execute(taskId);

        List<ReviewIssue> issues = issuesOf(taskId);

        // google 规则集会对缺 Javadoc 等风格问题报警，因此只断言无功能/安全/性能类问题
        assertThat(issues)
                .noneMatch(i -> List.of("BUG", "SECURITY", "PERFORMANCE").contains(i.getCategory()));

        ReviewReport report = reportMapper.selectOne(new LambdaQueryWrapper<ReviewReport>()
                .eq(ReviewReport::getTaskId, taskId));
        assertThat(report).isNotNull();
        assertThat(report.getConclusion()).isIn("PASS", "WARN");
        assertThat(report.getStatisticsJson()).contains("\"total\":" + issues.size());
    }

    @Test
    @DisplayName("执行日志记录了完整阶段")
    void shouldRecordExecutionLogs() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "规则模式项目");
        Long submissionId = createSubmission(token, projectId, BAD_CODE);
        Long taskId = createTask(token, projectId, submissionId);

        taskExecutor.execute(taskId);

        MvcResult result = mockMvc.perform(get("/api/review-tasks/" + taskId + "/logs")
                        .param("current", "1").param("pageSize", "50")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();

        String logs = dataOf(result).path("records").toString();
        assertThat(logs).contains("DISPATCH");
        assertThat(logs).contains("PREPROCESS");
        assertThat(logs).contains("AGENT");
        assertThat(logs).contains("REPORT");
    }

    @Test
    @DisplayName("ZIP 提交同样可执行评审")
    void shouldExecuteForZipSubmission() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "ZIP 项目");

        byte[] zip = buildZip(Map.of("src/OrderService.java", BAD_CODE));
        org.springframework.mock.web.MockMultipartFile file =
                new org.springframework.mock.web.MockMultipartFile(
                        "file", "project.zip", "application/zip", zip);

        MvcResult subResult = mockMvc.perform(
                        org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                                .multipart("/api/submissions/zip")
                                .file(file)
                                .param("projectId", String.valueOf(projectId))
                                .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();
        Long submissionId = dataOf(subResult).path("submissionId").asLong();

        Long taskId = createTask(token, projectId, submissionId);
        taskExecutor.execute(taskId);

        mockMvc.perform(get("/api/review-tasks/" + taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        List<ReviewIssue> issues = issuesOf(taskId);
        assertThat(issues).isNotEmpty();
        assertThat(issues.get(0).getFilePath()).isEqualTo("src/OrderService.java");
    }

    @Test
    @DisplayName("只启用部分 Agent 时只执行这些 Agent")
    void shouldExecuteOnlySelectedAgents() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = createProject(token, "部分 Agent 项目");
        Long submissionId = createSubmission(token, projectId, BAD_CODE);

        String body = objectMapper.writeValueAsString(Map.of(
                "projectId", projectId, "submissionId", submissionId, "reviewMode", "RULE",
                "enabledAgents", List.of("BugAgent")));
        MvcResult result = mockMvc.perform(post("/api/review-tasks")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk())
                .andReturn();
        Long taskId = dataOf(result).path("taskId").asLong();

        taskExecutor.execute(taskId);

        MvcResult agentsResult = mockMvc.perform(get("/api/review-tasks/" + taskId + "/agents")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode agents = dataOf(agentsResult);
        assertThat(agents).hasSize(1);
        assertThat(agents.get(0).path("agentName").asText()).isEqualTo("BugAgent");

        assertThat(issuesOf(taskId)).allMatch(i -> "BUG".equals(i.getCategory()));
    }

    private byte[] buildZip(Map<String, String> entries) throws Exception {
        java.io.ByteArrayOutputStream bos = new java.io.ByteArrayOutputStream();
        try (org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream zos =
                     new org.apache.commons.compress.archivers.zip.ZipArchiveOutputStream(bos)) {
            for (Map.Entry<String, String> e : entries.entrySet()) {
                zos.putArchiveEntry(new org.apache.commons.compress.archivers.zip.ZipArchiveEntry(e.getKey()));
                zos.write(e.getValue().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                zos.closeArchiveEntry();
            }
        }
        return bos.toByteArray();
    }
}
