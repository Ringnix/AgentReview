package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.LocalDate;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 报告集成测试（FR-59—FR-65）。
 */
class ReportIntegrationTest extends IntegrationTestSupport {

    private static final String PASSWORD = "Passw0rd!123";

    @Test
    @DisplayName("报告概览包含结论、摘要与统计")
    void shouldGetReport() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "报告项目", SAMPLE_BAD_CODE);

        MvcResult result = mockMvc.perform(get("/api/reports/" + taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.taskId").value(taskId))
                .andExpect(jsonPath("$.data.reviewMode").value("RULE"))
                .andReturn();

        JsonNode data = dataOf(result);
        assertThat(data.path("conclusion").asText()).isIn("PASS", "WARN", "FAIL");
        assertThat(data.path("summary").asText()).isNotBlank();
        assertThat(data.path("generatedAt").asText()).isNotBlank();

        JsonNode statistics = data.path("statistics");
        assertThat(statistics.path("total").asInt()).isPositive();
        assertThat(statistics.path("bySeverity").isObject()).isTrue();
        assertThat(statistics.path("byCategory").isObject()).isTrue();
        assertThat(statistics.path("byAgent").isObject()).isTrue();
    }

    @Test
    @DisplayName("任务未执行时报告返回 40405")
    void shouldReturn404WhenReportMissing() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = newProject(token, "无报告项目");
        Long submissionId = newSnippetSubmission(token, projectId,
                "OrderService.java", SAMPLE_BAD_CODE);
        Long taskId = newRuleTask(token, projectId, submissionId);

        MvcResult result = mockMvc.perform(get("/api/reports/" + taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(40405);
    }

    @Test
    @DisplayName("他人任务的报告返回 40301")
    void shouldForbidOtherUsersReport() throws Exception {
        String owner = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(owner, "报告归属项目", SAMPLE_BAD_CODE);

        String other = registerAndLogin(uniqueUsername(), PASSWORD);
        MvcResult result = mockMvc.perform(get("/api/reports/" + taskId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isForbidden())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(40301);
    }

    @Test
    @DisplayName("导出 Markdown 报告")
    void shouldExportMarkdown() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "导出项目", SAMPLE_BAD_CODE);

        MvcResult result = mockMvc.perform(get("/api/reports/" + taskId + "/export")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();

        String contentType = result.getResponse().getContentType();
        assertThat(contentType).contains("text/markdown");
        assertThat(result.getResponse().getHeader(HttpHeaders.CONTENT_DISPOSITION))
                .contains("review-report-" + taskId + ".md");

        String body = result.getResponse().getContentAsString();
        assertThat(body).contains("# 代码评审报告");
        assertThat(body).contains("严重程度分布");
        assertThat(body).contains("问题清单");
    }

    @Test
    @DisplayName("PDF 导出未实现时返回 50001 并说明")
    void shouldRejectPdfExport() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "PDF 项目", SAMPLE_BAD_CODE);

        MvcResult result = mockMvc.perform(get("/api/reports/" + taskId + "/export")
                        .param("format", "pdf")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isInternalServerError())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(50001);
        assertThat(result.getResponse().getContentAsString()).contains("PDF");
    }

    @Test
    @DisplayName("非法导出格式返回 40001")
    void shouldRejectIllegalFormat() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "格式项目", SAMPLE_BAD_CODE);

        MvcResult result = mockMvc.perform(get("/api/reports/" + taskId + "/export")
                        .param("format", "docx")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isBadRequest())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(40001);
    }

    @Test
    @DisplayName("报告列表支持按项目、任务、日期与关键词查询")
    void shouldListReports() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long projectId = newProject(token, "历史报告项目");
        Long submissionId = newSnippetSubmission(token, projectId,
                "OrderService.java", SAMPLE_BAD_CODE);
        Long taskId = newRuleTask(token, projectId, submissionId);
        taskExecutor.execute(taskId);

        MvcResult all = mockMvc.perform(get("/api/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "1").param("pageSize", "20"))
                .andExpect(status().isOk())
                .andReturn();
        JsonNode allData = dataOf(all);
        assertThat(allData.path("total").asLong()).isEqualTo(1);
        JsonNode record = allData.path("records").get(0);
        assertThat(record.path("taskId").asLong()).isEqualTo(taskId);
        assertThat(record.path("projectId").asLong()).isEqualTo(projectId);
        assertThat(record.path("projectName").asText()).isEqualTo("历史报告项目");
        assertThat(record.path("reviewMode").asText()).isEqualTo("RULE");
        assertThat(record.path("conclusion").asText()).isIn("PASS", "WARN", "FAIL");

        JsonNode byProject = dataOf(mockMvc.perform(get("/api/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "1").param("pageSize", "20")
                        .param("projectId", String.valueOf(projectId)))
                .andExpect(status().isOk()).andReturn());
        assertThat(byProject.path("total").asLong()).isEqualTo(1);

        JsonNode byTask = dataOf(mockMvc.perform(get("/api/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "1").param("pageSize", "20")
                        .param("taskId", String.valueOf(taskId)))
                .andExpect(status().isOk()).andReturn());
        assertThat(byTask.path("total").asLong()).isEqualTo(1);

        JsonNode byDate = dataOf(mockMvc.perform(get("/api/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "1").param("pageSize", "20")
                        .param("from", LocalDate.now().toString())
                        .param("to", LocalDate.now().toString()))
                .andExpect(status().isOk()).andReturn());
        assertThat(byDate.path("total").asLong()).isEqualTo(1);

        JsonNode outOfRange = dataOf(mockMvc.perform(get("/api/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "1").param("pageSize", "20")
                        .param("from", LocalDate.now().plusDays(1).toString()))
                .andExpect(status().isOk()).andReturn());
        assertThat(outOfRange.path("total").asLong()).isZero();

        for (String keyword : java.util.List.of("历史报告", "  orderservice.java  ")) {
            JsonNode byKeyword = dataOf(mockMvc.perform(get("/api/reports")
                            .header(HttpHeaders.AUTHORIZATION, bearer(token))
                            .param("keyword", keyword)
                            .param("to", LocalDate.now().toString()))
                    .andExpect(status().isOk()).andReturn());
            assertThat(byKeyword.path("total").asLong()).isEqualTo(1);
            assertThat(byKeyword.path("records").get(0).path("taskId").asLong()).isEqualTo(taskId);
        }

        JsonNode unmatchedKeyword = dataOf(mockMvc.perform(get("/api/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("keyword", "%"))
                .andExpect(status().isOk()).andReturn());
        assertThat(unmatchedKeyword.path("total").asLong()).isZero();
    }

    @Test
    @DisplayName("起始日期晚于结束日期返回 40001")
    void shouldRejectInvalidDateRange() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);

        MvcResult result = mockMvc.perform(get("/api/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "1").param("pageSize", "20")
                        .param("from", LocalDate.now().toString())
                        .param("to", LocalDate.now().minusDays(1).toString()))
                .andExpect(status().isBadRequest())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(40001);
    }

    @Test
    @DisplayName("报告列表只返回当前用户的报告")
    void shouldNotReturnOtherUsersReports() throws Exception {
        String owner = registerAndLogin(uniqueUsername(), PASSWORD);
        runRuleTask(owner, "隔离项目", SAMPLE_BAD_CODE);

        String other = registerAndLogin(uniqueUsername(), PASSWORD);
        JsonNode data = dataOf(mockMvc.perform(get("/api/reports")
                        .header(HttpHeaders.AUTHORIZATION, bearer(other))
                        .param("keyword", "隔离项目")
                        .param("current", "1").param("pageSize", "20"))
                .andExpect(status().isOk()).andReturn());

        assertThat(data.path("total").asLong()).isZero();
        assertThat(data.path("records")).isEmpty();
    }
}
