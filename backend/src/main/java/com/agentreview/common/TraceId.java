package com.agentreview.common;

import java.util.UUID;
import org.slf4j.MDC;

/**
 * 链路标识工具。用于日志与失败响应，便于定位问题。
 */
public final class TraceId {

    public static final String KEY = "traceId";

    private TraceId() {
    }

    public static String current() {
        String existing = MDC.get(KEY);
        return existing != null ? existing : generate();
    }

    public static String generate() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 16);
    }
}
