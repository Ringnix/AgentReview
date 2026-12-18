package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.agentreview.fusion.IssueNormalizer;
import com.agentreview.entity.ReviewIssue;
import com.agentreview.mapper.ReviewIssueMapper;
import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 问题管理集成测试（FR-51—FR-58）。
 *
 * <p>说明：状态更新用例会 UPDATE 本测试自己创建的问题记录。
 * 每个用例使用独立用户与任务，不影响其他数据。
 */
class IssueIntegrationTest extends IntegrationTestSupport {

    @Autowired
    private ReviewIssueMapper issueMapper;

    private static final String PASSWORD = "Passw0rd!123";

    private MvcResult listIssues(String token, Long taskId, Map<String, String> params) throws Exception {
        var request = get("/api/review-tasks/" + taskId + "/issues")
                .header(HttpHeaders.AUTHORIZATION, bearer(token))
                .param("current", "1").param("pageSize", "100");
        params.forEach(request::param);
        return mockMvc.perform(request).andExpect(status().isOk()).andReturn();
    }

    private Long firstIssueId(String token, Long taskId) throws Exception {
        JsonNode records = dataOf(listIssues(token, taskId, Map.of())).path("records");
        assertThat(records).isNotEmpty();
        return records.get(0).path("issueId").asLong();
    }

    @Test
    @DisplayName("问题列表返回完整字段与来源 Agent")
    void shouldListIssuesWithSources() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "问题列表项目", SAMPLE_BAD_CODE);

        JsonNode data = dataOf(listIssues(token, taskId, Map.of()));
        assertThat(data.path("total").asLong()).isPositive();

        JsonNode records = data.path("records");
        assertThat(records).isNotEmpty();
        for (JsonNode issue : records) {
            assertThat(issue.path("issueId").asLong()).isPositive();
            assertThat(issue.path("filePath").asText()).isEqualTo("OrderService.java");
            assertThat(issue.path("startLine").asInt()).isPositive();
            assertThat(issue.path("severity").asText())
                    .isIn("CRITICAL", "HIGH", "MEDIUM", "LOW", "INFO");
            assertThat(issue.path("category").asText())
                    .isIn("BUG", "SECURITY", "PERFORMANCE", "QUALITY");
            assertThat(issue.path("status").asText()).isEqualTo("OPEN");
            assertThat(issue.path("verifyFlag").asText()).isNotBlank();
            assertThat(issue.path("conflictFlag").asInt()).isIn(0, 1);
            assertThat(issue.path("sourceAgents")).isNotEmpty();
        }
    }

    @Test
    @DisplayName("列表按严重程度从高到低排序")
    void shouldOrderBySeverityDesc() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "排序项目", SAMPLE_BAD_CODE);

        JsonNode records = dataOf(listIssues(token, taskId, Map.of())).path("records");
        List<Integer> ranks = new ArrayList<>();
        for (JsonNode issue : records) {
            ranks.add(IssueNormalizer.severityRank(issue.path("severity").asText()));
        }
        assertThat(ranks).isSortedAccordingTo((a, b) -> Integer.compare(b, a));
    }

    @Test
    @DisplayName("按类型与严重程度筛选，筛选值不区分大小写")
    void shouldFilterByCategoryAndSeverity() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "筛选项目", SAMPLE_BAD_CODE);

        JsonNode first = dataOf(listIssues(token, taskId, Map.of())).path("records").get(0);
        String category = first.path("category").asText();
        String severity = first.path("severity").asText();

        JsonNode filtered = dataOf(listIssues(token, taskId,
                Map.of("category", category.toLowerCase(), "severity", severity.toLowerCase())))
                .path("records");

        assertThat(filtered).isNotEmpty();
        for (JsonNode issue : filtered) {
            assertThat(issue.path("category").asText()).isEqualTo(category);
            assertThat(issue.path("severity").asText()).isEqualTo(severity);
        }
    }

    @Test
    @DisplayName("非法筛选值返回 40001")
    void shouldRejectIllegalFilterValue() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "非法筛选项目", SAMPLE_BAD_CODE);

        MvcResult result = mockMvc.perform(get("/api/review-tasks/" + taskId + "/issues")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "1").param("pageSize", "20")
                        .param("severity", "UNKNOWN"))
                .andExpect(status().isBadRequest())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(40001);
    }

    @Test
    @DisplayName("按文件路径包含匹配筛选")
    void shouldFilterByFilePath() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "路径筛选项目", SAMPLE_BAD_CODE);

        JsonNode matched = dataOf(listIssues(token, taskId, Map.of("filePath", "OrderService")));
        assertThat(matched.path("total").asLong()).isPositive();

        JsonNode unmatched = dataOf(listIssues(token, taskId, Map.of("filePath", "NoSuchFile.java")));
        assertThat(unmatched.path("total").asLong()).isZero();
        assertThat(unmatched.path("records")).isEmpty();
    }

    @Test
    void searchesIssueTitleOrPathAndRendersLegacyNullPointerProseInChinese() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "问题关键词", SAMPLE_BAD_CODE);
        Long issueId = firstIssueId(token, taskId);
        ReviewIssue update = new ReviewIssue();
        update.setId(issueId);
        update.setTitle("空指针_示例");
        update.setDescription("The method 'orderApi.getOrder(id)' may throw a NullPointerException if "
                + "'orderApi' is null or if the 'id' passed to it is invalid, leading to a system crash.");
        update.setSuggestion("Add null checks for 'orderApi' and handle the case where "
                + "'orderApi.getOrder(id)' returns null.");
        issueMapper.updateById(update);

        assertThat(dataOf(listIssues(token, taskId, Map.of("keyword", "空指针_"))).path("total").asLong())
                .isEqualTo(1);
        assertThat(dataOf(listIssues(token, taskId, Map.of("keyword", "OrderService.java"))).path("total").asLong())
                .isPositive();
        assertThat(dataOf(listIssues(token, taskId, Map.of("keyword", "%"))).path("total").asLong())
                .isZero();
        assertThat(dataOf(listIssues(token, taskId, Map.of("keyword", "空指针", "status", "FIXED")))
                .path("total").asLong()).isZero();

        mockMvc.perform(get("/api/issues/" + issueId).header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.description").value(
                        "若 orderApi 为 null，或传入的 id 无效，调用 orderApi.getOrder(id) 可能抛出空指针异常（NullPointerException），导致系统崩溃。"))
                .andExpect(jsonPath("$.data.suggestion").value(
                        "调用前检查 orderApi 是否为 null，并处理 orderApi.getOrder(id) 返回 null 的情况。"));
    }

    @Test
    @DisplayName("分页返回正确总数与页大小")
    void shouldPageIssues() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "分页项目", SAMPLE_BAD_CODE);

        long total = dataOf(listIssues(token, taskId, Map.of())).path("total").asLong();
        assertThat(total).isPositive();

        MvcResult page1 = mockMvc.perform(get("/api/review-tasks/" + taskId + "/issues")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "1").param("pageSize", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(total))
                .andExpect(jsonPath("$.data.records.length()").value(1))
                .andReturn();

        long firstId = dataOf(page1).path("records").get(0).path("issueId").asLong();

        MvcResult page2 = mockMvc.perform(get("/api/review-tasks/" + taskId + "/issues")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .param("current", "2").param("pageSize", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records.length()").value(1))
                .andReturn();

        long secondId = dataOf(page2).path("records").get(0).path("issueId").asLong();
        assertThat(secondId).isNotEqualTo(firstId);
    }

    @Test
    @DisplayName("问题详情包含描述、证据、建议与来源")
    void shouldGetIssueDetail() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "详情项目", SAMPLE_BAD_CODE);
        Long issueId = firstIssueId(token, taskId);

        MvcResult result = mockMvc.perform(get("/api/issues/" + issueId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andReturn();

        JsonNode data = dataOf(result);
        assertThat(data.path("issueId").asLong()).isEqualTo(issueId);
        assertThat(data.path("taskId").asLong()).isEqualTo(taskId);
        assertThat(data.path("filePath").asText()).isEqualTo("OrderService.java");
        assertThat(data.path("title").asText()).isNotBlank();
        assertThat(data.path("evidence").asText()).isNotBlank();
        assertThat(data.path("createdAt").asText()).isNotBlank();

        JsonNode sources = data.path("sources");
        assertThat(sources).isNotEmpty();
        for (JsonNode source : sources) {
            assertThat(source.path("agentName").asText()).isNotBlank();
            assertThat(source.path("rawIssueJson").asText()).isNotBlank();
        }
    }

    @Test
    @DisplayName("问题不存在返回 40404")
    void shouldReturn404ForMissingIssue() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);

        MvcResult result = mockMvc.perform(get("/api/issues/999999999")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(40404);
    }

    @Test
    @DisplayName("他人任务的问题一律返回 40301")
    void shouldForbidOtherUsersIssue() throws Exception {
        String owner = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(owner, "归属项目", SAMPLE_BAD_CODE);
        Long issueId = firstIssueId(owner, taskId);

        String other = registerAndLogin(uniqueUsername(), PASSWORD);

        MvcResult listResult = mockMvc.perform(get("/api/review-tasks/" + taskId + "/issues")
                        .header(HttpHeaders.AUTHORIZATION, bearer(other))
                        .param("current", "1").param("pageSize", "20"))
                .andExpect(status().isForbidden())
                .andReturn();
        assertThat(codeOf(listResult)).isEqualTo(40301);

        MvcResult detailResult = mockMvc.perform(get("/api/issues/" + issueId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(other)))
                .andExpect(status().isForbidden())
                .andReturn();
        assertThat(codeOf(detailResult)).isEqualTo(40301);

        MvcResult patchResult = mockMvc.perform(patch("/api/issues/" + issueId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearer(other))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "CONFIRMED"))))
                .andExpect(status().isForbidden())
                .andReturn();
        assertThat(codeOf(patchResult)).isEqualTo(40301);
    }

    @Test
    @DisplayName("更新问题状态后可按状态筛选")
    void shouldUpdateIssueStatus() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "状态项目", SAMPLE_BAD_CODE);
        Long issueId = firstIssueId(token, taskId);

        MvcResult result = mockMvc.perform(patch("/api/issues/" + issueId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "FALSE_POSITIVE"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.issueId").value(issueId))
                .andExpect(jsonPath("$.data.status").value("FALSE_POSITIVE"))
                .andExpect(jsonPath("$.data.statusUpdatedAt").isNotEmpty())
                .andReturn();
        assertThat(codeOf(result)).isZero();

        mockMvc.perform(get("/api/issues/" + issueId)
                        .header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FALSE_POSITIVE"));

        JsonNode filtered = dataOf(listIssues(token, taskId, Map.of("status", "FALSE_POSITIVE")))
                .path("records");
        assertThat(filtered).hasSize(1);
        assertThat(filtered.get(0).path("issueId").asLong()).isEqualTo(issueId);

        // 其余问题仍为 OPEN，但被更新的那条不应再出现在 OPEN 列表中
        JsonNode stillOpen = dataOf(listIssues(token, taskId, Map.of("status", "OPEN")))
                .path("records");
        assertThat(stillOpen).isNotEmpty();
        for (JsonNode issue : stillOpen) {
            assertThat(issue.path("issueId").asLong()).isNotEqualTo(issueId);
        }
    }

    @Test
    @DisplayName("非法状态取值返回 40001")
    void shouldRejectIllegalStatus() throws Exception {
        String token = registerAndLogin(uniqueUsername(), PASSWORD);
        Long taskId = runRuleTask(token, "非法状态项目", SAMPLE_BAD_CODE);
        Long issueId = firstIssueId(token, taskId);

        MvcResult result = mockMvc.perform(patch("/api/issues/" + issueId + "/status")
                        .header(HttpHeaders.AUTHORIZATION, bearer(token))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("status", "CLOSED"))))
                .andExpect(status().isBadRequest())
                .andReturn();

        assertThat(codeOf(result)).isEqualTo(40001);
    }
}
