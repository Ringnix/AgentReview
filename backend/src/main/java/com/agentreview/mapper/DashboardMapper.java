package com.agentreview.mapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 统计聚合查询。
 *
 * <p>所有查询都以 {@code created_by = #{userId}} 作为数据隔离条件，参数化绑定，不拼接用户输入。
 * 聚合在数据库侧完成，避免把全量数据加载到内存。
 */
@Mapper
public interface DashboardMapper {

    @Select("SELECT COUNT(*) FROM code_project WHERE user_id = #{userId}")
    Long countProjects(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM review_task WHERE created_by = #{userId}")
    Long countTasks(@Param("userId") Long userId);

    @Select("SELECT COUNT(*) FROM review_issue i JOIN review_task t ON i.task_id = t.id "
            + "WHERE t.created_by = #{userId}")
    Long countIssues(@Param("userId") Long userId);

    @Select("SELECT status AS status, COUNT(*) AS cnt FROM review_task "
            + "WHERE created_by = #{userId} GROUP BY status")
    List<Map<String, Object>> countTasksByStatus(@Param("userId") Long userId);

    @Select("SELECT review_mode AS reviewMode, COUNT(*) AS cnt FROM review_task "
            + "WHERE created_by = #{userId} GROUP BY review_mode")
    List<Map<String, Object>> countTasksByMode(@Param("userId") Long userId);

    @Select("SELECT i.severity AS severity, COUNT(*) AS cnt FROM review_issue i "
            + "JOIN review_task t ON i.task_id = t.id WHERE t.created_by = #{userId} "
            + "GROUP BY i.severity")
    List<Map<String, Object>> countIssuesBySeverity(@Param("userId") Long userId);

    @Select("SELECT i.category AS category, COUNT(*) AS cnt FROM review_issue i "
            + "JOIN review_task t ON i.task_id = t.id WHERE t.created_by = #{userId} "
            + "GROUP BY i.category")
    List<Map<String, Object>> countIssuesByCategory(@Param("userId") Long userId);

    @Select("SELECT i.status AS status, COUNT(*) AS cnt FROM review_issue i "
            + "JOIN review_task t ON i.task_id = t.id WHERE t.created_by = #{userId} "
            + "GROUP BY i.status")
    List<Map<String, Object>> countIssuesByStatus(@Param("userId") Long userId);

    @Select("SELECT a.agent_name AS agentName, COUNT(*) AS executionCount, "
            + "SUM(CASE WHEN a.status = 'SUCCESS' THEN 1 ELSE 0 END) AS successCount, "
            + "AVG(a.duration_ms) AS avgDurationMs "
            + "FROM agent_execution a JOIN review_task t ON a.task_id = t.id "
            + "WHERE t.created_by = #{userId} GROUP BY a.agent_name ORDER BY a.agent_name")
    List<Map<String, Object>> agentExecutionStats(@Param("userId") Long userId);

    @Select("SELECT a.agent_name AS agentName, COUNT(*) AS cnt "
            + "FROM issue_agent_relation r "
            + "JOIN agent_execution a ON r.agent_execution_id = a.id "
            + "JOIN review_task t ON a.task_id = t.id "
            + "WHERE t.created_by = #{userId} GROUP BY a.agent_name")
    List<Map<String, Object>> countIssuesByAgent(@Param("userId") Long userId);

    @Select("SELECT DATE(created_at) AS day, COUNT(*) AS cnt FROM review_task "
            + "WHERE created_by = #{userId} AND created_at >= #{since} GROUP BY DATE(created_at)")
    List<Map<String, Object>> taskTrend(@Param("userId") Long userId,
                                        @Param("since") LocalDateTime since);

    @Select("SELECT DATE(i.created_at) AS day, COUNT(*) AS cnt FROM review_issue i "
            + "JOIN review_task t ON i.task_id = t.id "
            + "WHERE t.created_by = #{userId} AND i.created_at >= #{since} "
            + "GROUP BY DATE(i.created_at)")
    List<Map<String, Object>> issueTrend(@Param("userId") Long userId,
                                         @Param("since") LocalDateTime since);
}
