package com.agentreview.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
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

    private MockHttpServletRequestBuilder compare(String token, String baseline, String comparison) {
        return post(HISTORY + "/compare").header(HttpHeaders.AUTHORIZATION, bearer(token))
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
