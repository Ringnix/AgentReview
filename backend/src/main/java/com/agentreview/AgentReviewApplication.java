package com.agentreview;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 基于多智能体协作的代码智能评审系统 —— 业务后端入口。
 */
@SpringBootApplication
@EnableAsync
@EnableScheduling
public class AgentReviewApplication {

    public static void main(String[] args) {
        SpringApplication.run(AgentReviewApplication.class, args);
    }
}
