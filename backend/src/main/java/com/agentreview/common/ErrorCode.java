package com.agentreview.common;

/**
 * 业务错误码。
 *
 * <p>约定：前端只按 code 判断成功与否；HTTP 状态码与 code 保持语义一致；
 * 错误码一经发布不复用给新含义。
 */
public enum ErrorCode {

    SUCCESS(0, 200, "ok"),

    // 400 参数与请求
    PARAM_INVALID(40001, 400, "参数校验失败"),
    PAGE_PARAM_INVALID(40002, 400, "分页参数非法"),
    UPLOAD_TYPE_UNSUPPORTED(40003, 400, "上传文件类型不支持"),
    UPLOAD_TOO_LARGE(40004, 400, "上传文件超限"),
    ZIP_UNSAFE(40005, 400, "压缩包内容不安全"),

    // 401 认证
    UNAUTHORIZED(40101, 401, "未认证或令牌无效"),
    TOKEN_EXPIRED(40102, 401, "令牌已过期"),
    BAD_CREDENTIALS(40103, 401, "用户名或密码错误"),

    // 403 授权
    FORBIDDEN(40301, 403, "无权限访问该资源"),
    ADMIN_REQUIRED(40302, 403, "需要管理员权限"),

    // 404 资源不存在
    PROJECT_NOT_FOUND(40401, 404, "项目不存在"),
    SUBMISSION_NOT_FOUND(40402, 404, "代码提交不存在"),
    TASK_NOT_FOUND(40403, 404, "评审任务不存在"),
    ISSUE_NOT_FOUND(40404, 404, "问题不存在"),
    REPORT_NOT_FOUND(40405, 404, "报告不存在"),
    FILE_NOT_FOUND(40406, 404, "文件不存在"),

    // 409 冲突
    USERNAME_EXISTS(40901, 409, "用户名已存在"),
    HAS_RELATED_DATA(40902, 409, "存在关联数据，无法删除"),

    // 422 业务状态
    ILLEGAL_STATE(42201, 422, "当前状态不允许该操作"),
    MODE_UNAVAILABLE(42202, 422, "评审模式不可用"),
    NO_AGENT_SELECTED(42203, 422, "未选择任何 Agent"),
    NO_REVIEWABLE_FILE(42205, 422, "提交范围内没有可评审的源文件"),
    NO_JAVA_FILE(42204, 422, "提交中无可评审的 Java 文件"),

    // 429 限流
    TOO_MANY_REQUESTS(42901, 429, "请求过于频繁"),

    // 500 服务端
    INTERNAL_ERROR(50001, 500, "服务内部错误"),
    DB_ERROR(50002, 500, "数据库操作失败"),

    // 503 依赖不可用
    AI_SERVICE_UNAVAILABLE(50301, 503, "AI 服务不可用"),
    MODEL_CALL_FAILED(50302, 503, "模型服务调用失败");

    private final int code;
    private final int httpStatus;
    private final String message;

    ErrorCode(int code, int httpStatus, String message) {
        this.code = code;
        this.httpStatus = httpStatus;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public int getHttpStatus() {
        return httpStatus;
    }

    public String getMessage() {
        return message;
    }
}
