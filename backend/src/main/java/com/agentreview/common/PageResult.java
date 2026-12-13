package com.agentreview.common;

import java.util.List;

/**
 * 分页响应体。
 *
 * @param total    总记录数
 * @param current  当前页，从 1 开始
 * @param pageSize 每页条数
 * @param records  当前页数据
 */
public record PageResult<T>(long total, long current, long pageSize, List<T> records) {

    public static <T> PageResult<T> of(long total, long current, long pageSize, List<T> records) {
        return new PageResult<>(total, current, pageSize, records);
    }

    public static <T> PageResult<T> empty(long current, long pageSize) {
        return new PageResult<>(0L, current, pageSize, List.of());
    }
}
