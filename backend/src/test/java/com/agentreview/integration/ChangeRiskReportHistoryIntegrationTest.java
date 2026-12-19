package com.agentreview.integration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

class ChangeRiskReportHistoryIntegrationTest extends IntegrationTestSupport {
    private static final String HISTORY = "/api/change-impact/reports";

    @Autowired
    private JdbcClient jdbc;

    @Test
    void returnsSeparateRunsOfTheSameComparisonInNewestFirstOrder() throws Exception {
        String username = uniqueUsername();
        String token = registerAndLogin(username, "Review-test-25!");
        Long owner = jdbc.sql("SELECT id FROM sys_user WHERE username = :name")
                .param("name", username).query(Long.class).single();
        String first = null;
        String last = null;
        for (int run = 0; run < 21; run++) {
            String id = UUID.randomUUID().toString().replace("-", "");
            if (run == 0) {
                first = id;
            }
            last = id;
            jdbc.sql("""
                    INSERT INTO change_risk_report (id, owner_id, repository, base_commit, target_commit, status,
                                                    risk, created_at, finished_at, report_json)
                    VALUES (:id, :owner, 'history-fixture', :base, :target, 'DONE', 'HIGH', :time, :time,
                            JSON_OBJECT('risk', 'HIGH'))
                    """).param("id", id).param("owner", owner).param("base", "a".repeat(40))
                    .param("target", "b".repeat(40)).param("time", LocalDateTime.of(2026, 12, 19, 3, run)).update();
        }

        mockMvc.perform(get(HISTORY).param("repository", "history-fixture").param("base", "AAAA")
                        .param("target", "bbbb").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(20))
                .andExpect(jsonPath("$.data.items[0].id").value(last))
                .andExpect(jsonPath("$.data.items[0].report").doesNotExist())
                .andExpect(jsonPath("$.data.hasMore").value(true));

        mockMvc.perform(get(HISTORY).param("page", "2").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[0].id").value(first))
                .andExpect(jsonPath("$.data.hasMore").value(false));

        mockMvc.perform(get(HISTORY).param("base", "%").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get(HISTORY + "/invalid").header(HttpHeaders.AUTHORIZATION, bearer(token)))
                .andExpect(status().isNotFound());
    }

    @Test
    void comparisonRequiresTwoCompletedReportsFromTheSameRepositoryAndAccount() throws Exception {
        String username = uniqueUsername();
        String token = registerAndLogin(username, "Review-test-25!");
        Long owner = jdbc.sql("SELECT id FROM sys_user WHERE username = :name")
                .param("name", username).query(Long.class).single();
        String baseline = report(owner, "repository-a", "DONE");
        String otherRepository = report(owner, "repository-b", "DONE");
        String unfinished = report(owner, "repository-a", "FAILED");
        String comparison = report(owner, "repository-a", "DONE");
        String outsider = registerAndLogin(uniqueUsername(), "Review-test-25!");

        mockMvc.perform(compare(token, baseline, baseline)).andExpect(status().isBadRequest());
        mockMvc.perform(compare(token, baseline, otherRepository)).andExpect(status().isBadRequest());
        mockMvc.perform(compare(token, baseline, unfinished)).andExpect(status().isUnprocessableEntity());
        mockMvc.perform(compare(outsider, baseline, comparison)).andExpect(status().isNotFound());
        mockMvc.perform(compare(token, baseline, comparison))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.baseline.summary.id").value(baseline))
                .andExpect(jsonPath("$.data.comparison.summary.id").value(comparison))
                .andExpect(jsonPath("$.data.added").isEmpty())
                .andExpect(jsonPath("$.data.disappeared").isEmpty())
                .andExpect(jsonPath("$.data.riskChanges").isEmpty());
    }

    @Test
    void downloadsMarkdownWithTheSameAccessRulesAsReportHistory() throws Exception {
        String username = uniqueUsername();
        String token = registerAndLogin(username, "Review-test-25!");
        long owner = jdbc.sql("SELECT id FROM sys_user WHERE username = :name")
                .param("name", username).query(Long.class).single();
        String baseline = report(owner, "示例仓库", "DONE");
        String next = report(owner, "示例仓库", "DONE");
        String otherRepository = report(owner, "other-repo", "DONE");
        String failed = report(owner, "示例仓库", "FAILED");
        String outside = registerAndLogin(uniqueUsername(), "Review-test-25!");
        var single = mockMvc.perform(download(token, baseline))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/markdown;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"change-risk-report-" + baseline + ".md\""))
                .andReturn().getResponse().getContentAsString();
        assertThat(single).contains("示例仓库", "a".repeat(40), "b".repeat(40), "整体风险等级");

        var difference = mockMvc.perform(compareRequest("/compare/export", token, baseline, next))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_TYPE, "text/markdown;charset=UTF-8"))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"change-risk-comparison-" + baseline + "-" + next + ".md\""))
                .andReturn().getResponse().getContentAsString();
        assertThat(difference).contains("示例仓库", baseline, next, "新增问题（0）", "消失问题（0）", "风险等级变化（0）");

        mockMvc.perform(download(outside, baseline)).andExpect(status().isNotFound());
        mockMvc.perform(download(token, failed)).andExpect(status().isUnprocessableEntity());
        mockMvc.perform(compareRequest("/compare/export", outside, baseline, next)).andExpect(status().isNotFound());
        mockMvc.perform(compareRequest("/compare/export", token, baseline, otherRepository)).andExpect(status().isBadRequest());
        mockMvc.perform(compareRequest("/compare/export", token, baseline, failed)).andExpect(status().isUnprocessableEntity());
    }

    private MockHttpServletRequestBuilder download(String token, String id) {
        return get(HISTORY + "/" + id + "/export").header(HttpHeaders.AUTHORIZATION, bearer(token));
    }

    private MockHttpServletRequestBuilder compare(String token, String baseline, String comparison) {
        return compareRequest("/compare", token, baseline, comparison);
    }

    private MockHttpServletRequestBuilder compareRequest(String action, String token, String baseline, String comparison) {
        return post(HISTORY + action).header(HttpHeaders.AUTHORIZATION, bearer(token))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"baselineId":"%s","comparisonId":"%s"}
                        """.formatted(baseline, comparison));
    }

    private String report(long owner, String repository, String state) {
        String id = UUID.randomUUID().toString().replace("-", "");
        jdbc.sql("""
                INSERT INTO change_risk_report (id, owner_id, repository, base_commit, target_commit, status,
                                                created_at, finished_at, report_json)
                VALUES (:id, :owner, :repository, :base, :target, :state, UTC_TIMESTAMP(6), UTC_TIMESTAMP(6),
                        JSON_OBJECT('findings', JSON_ARRAY()))
                """).param("id", id).param("owner", owner).param("repository", repository)
                .param("base", "a".repeat(40)).param("target", "b".repeat(40)).param("state", state).update();
        return id;
    }
}
