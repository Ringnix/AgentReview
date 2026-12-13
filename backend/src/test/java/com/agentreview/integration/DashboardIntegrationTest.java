package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 统计看板集成测试（FR-67—FR-71）。
 */
class DashboardIntegrationTest extends IntegrationTestSupport {

    private static final String PASSWORD = "Passw0rd!123";

    private JsonNode dashboard(String token, String path) throws Exception {
        MvcResult result = mockMvc.perform(get("/api/dashboard/" + path)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();
        return dataOf(result);
    }

    @Test
    @DisplayName("首页概览统计项目、任务与问题数")
    void shouldSummarize() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "概览项目", SAMPLE_BAD_CODE);

        JsonNode data = dashboard(token, "summary");
        assertThat(data.path("projectCount").asLong()).isEqualTo(1);
        assertThat(data.path("taskCount").asLong()).isEqualTo(1);
        assertThat(data.path("issueCount").asLong()).isPositive();

        JsonNode recent = data.path("recentTasks");
        assertThat(recent).hasSize(1);
        assertThat(recent.get(0).path("taskId").asLong()).isEqualTo(taskId);
        assertThat(recent.get(0).path("projectName").asText()).isEqualTo("概览项目");
        assertThat(recent.get(0).path("status").asText()).isEqualTo("COMPLETED");
    }

    @Test
    @DisplayName("任务统计区分成功、失败与模式")
    void shouldReturnTaskStats() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        runRuleTask(token, "任务统计项目", SAMPLE_BAD_CODE);

        JsonNode data = dashboard(token, "tasks");
        assertThat(data.path("total").asLong()).isEqualTo(1);
        assertThat(data.path("successCount").asLong()).isEqualTo(1);
        assertThat(data.path("failedCount").asLong()).isZero();
        assertThat(data.path("byMode").path("RULE").asLong()).isEqualTo(1);
        assertThat(data.path("byMode").path("AI").asLong()).isZero();
    }

    @Test
    @DisplayName("问题统计维度键齐全且总数一致")
    void shouldReturnIssueStats() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        runRuleTask(token, "问题统计项目", SAMPLE_BAD_CODE);

        JsonNode data = dashboard(token, "issues");
        JsonNode bySeverity = data.path("bySeverity");
        JsonNode byCategory = data.path("byCategory");
        JsonNode byStatus = data.path("byStatus");

        for (String severity : List.of("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO")) {
            assertThat(bySeverity.has(severity)).isTrue();
        }
        for (String category : List.of("BUG", "SECURITY", "PERFORMANCE", "QUALITY")) {
            assertThat(byCategory.has(category)).isTrue();
        }
        for (String status : List.of("OPEN", "CONFIRMED", "FALSE_POSITIVE", "FIXED")) {
            assertThat(byStatus.has(status)).isTrue();
        }

        long severitySum = sumValues(bySeverity);
        long categorySum = sumValues(byCategory);
        assertThat(severitySum).isPositive();
        assertThat(categorySum).isEqualTo(severitySum);
        assertThat(byStatus.path("OPEN").asLong()).isEqualTo(severitySum);
    }

    @Test
    @DisplayName("Agent 统计包含执行次数、成功率与问题数")
    void shouldReturnAgentStats() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        runRuleTask(token, "Agent 统计项目", SAMPLE_BAD_CODE);

        JsonNode agents = dashboard(token, "agents");
        assertThat(agents).hasSize(4);

        long issueTotal = 0;
        for (JsonNode agent : agents) {
            assertThat(agent.path("agentName").asText())
                    .isIn("BugAgent", "SecurityAgent", "PerformanceAgent", "QualityAgent");
            assertThat(agent.path("executionCount").asLong()).isEqualTo(1);
            assertThat(agent.path("successRate").asDouble()).isBetween(0.0, 1.0);
            assertThat(agent.path("avgDurationMs").asLong()).isNotNegative();
            issueTotal += agent.path("issueCount").asLong();
        }
        assertThat(issueTotal).isPositive();
    }

    @Test
    @DisplayName("趋势统计默认 30 天且包含今日数据")
    void shouldReturnTrends() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        runRuleTask(token, "趋势项目", SAMPLE_BAD_CODE);

        JsonNode defaults = dashboard(token, "trends");
        assertThat(defaults).hasSize(30);

        JsonNode last = defaults.get(defaults.size() - 1);
        assertThat(last.path("date").asText()).isNotBlank();
        assertThat(last.path("taskCount").asLong()).isEqualTo(1);
        assertThat(last.path("issueCount").asLong()).isPositive();

        MvcResult week = mockMvc.perform(get("/api/dashboard/trends")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("days", "7"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(dataOf(week)).hasSize(7);
    }

    @Test
    @DisplayName("趋势天数越界返回 40001")
    void shouldRejectIllegalTrendDays() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);

        MvcResult tooMany = mockMvc.perform(get("/api/dashboard/trends")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("days", "366"))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertThat(codeOf(tooMany)).isEqualTo(40001);

        MvcResult zero = mockMvc.perform(get("/api/dashboard/trends")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("days", "0"))
                .andExpect(status().isBadRequest())
                .andReturn();
        assertThat(codeOf(zero)).isEqualTo(40001);
    }

    @Test
    @DisplayName("统计只覆盖当前用户的数据")
    void shouldIsolateDataByUser() throws Exception {
        String owner = registerAndLogin(uniqueUsername(), PASSWORD);
        runRuleTask(owner, "隔离统计项目", SAMPLE_BAD_CODE);

        String other = registerAndLogin(uniqueUsername(), PASSWORD);

        JsonNode summary = dashboard(other, "summary");
        assertThat(summary.path("projectCount").asLong()).isZero();
        assertThat(summary.path("taskCount").asLong()).isZero();
        assertThat(summary.path("issueCount").asLong()).isZero();
        assertThat(summary.path("recentTasks")).isEmpty();

        JsonNode tasks = dashboard(other, "tasks");
        assertThat(tasks.path("total").asLong()).isZero();
        assertThat(tasks.path("byMode").path("RULE").asLong()).isZero();

        assertThat(sumValues(dashboard(other, "issues").path("bySeverity"))).isZero();
        assertThat(dashboard(other, "agents")).isEmpty();
    }

    @Test
    @DisplayName("未登录访问统计接口返回 40101")
    void shouldRequireAuthentication() throws Exception {
        MvcResult result = mockMvc.perform(get("/api/dashboard/summary"))
                .andExpect(status().isUnauthorized())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(40101);
    }

    private long sumValues(JsonNode node) {
        List<Long> values = new ArrayList<>();
        node.fields().forEachRemaining(entry -> values.add(entry.getValue().asLong()));
        return values.stream().mapToLong(Long::longValue).sum();
    }
}
