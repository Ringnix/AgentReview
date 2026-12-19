package com.agentreview.integration;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.LocalDateTime;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.jdbc.core.simple.JdbcClient;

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
}
