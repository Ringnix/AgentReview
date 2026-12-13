-- 建立默认数据库。业务表、索引与初始配置由应用启动时执行 Liquibase 变更集。
CREATE DATABASE IF NOT EXISTS agent_review
  CHARACTER SET utf8mb4
  COLLATE utf8mb4_0900_ai_ci;
