package com.agentreview.common;

import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

/**
 * 全局异常处理。
 *
 * <p>约定：异常不吞、不外抛 SQL 与堆栈；message 面向用户，不含敏感信息。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BizException.class)
    public ResponseEntity<Result<Void>> handleBiz(BizException e) {
        ErrorCode code = e.getErrorCode();
        log.warn("业务异常 code={} message={}", code.getCode(), e.getMessage());
        return ResponseEntity.status(code.getHttpStatus())
                .body(Result.fail(code, e.getMessage(), TraceId.current()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<Result<Void>> handleValidation(MethodArgumentNotValidException e) {
        FieldError fieldError = e.getBindingResult().getFieldError();
        String message = fieldError == null
                ? ErrorCode.PARAM_INVALID.getMessage()
                : "参数校验失败：" + fieldError.getField() + " " + fieldError.getDefaultMessage();
        return badRequest(ErrorCode.PARAM_INVALID, message);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<Result<Void>> handleConstraint(ConstraintViolationException e) {
        return badRequest(ErrorCode.PARAM_INVALID, "参数校验失败：" + e.getMessage());
    }

    @ExceptionHandler({HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    public ResponseEntity<Result<Void>> handleBadRequest(Exception e) {
        return badRequest(ErrorCode.PARAM_INVALID, "请求参数格式错误");
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<Result<Void>> handleUploadTooLarge(MaxUploadSizeExceededException e) {
        return badRequest(ErrorCode.UPLOAD_TOO_LARGE, "上传文件超限");
    }

    @ExceptionHandler(DataAccessException.class)
    public ResponseEntity<Result<Void>> handleDb(DataAccessException e) {
        log.error("数据库操作失败", e);
        ErrorCode code = ErrorCode.DB_ERROR;
        return ResponseEntity.status(code.getHttpStatus())
                .body(Result.fail(code, TraceId.current()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Void>> handleUnexpected(Exception e) {
        log.error("未预期异常", e);
        ErrorCode code = ErrorCode.INTERNAL_ERROR;
        return ResponseEntity.status(code.getHttpStatus())
                .body(Result.fail(code, TraceId.current()));
    }

    private ResponseEntity<Result<Void>> badRequest(ErrorCode code, String message) {
        return ResponseEntity.status(code.getHttpStatus())
                .body(Result.fail(code, message, TraceId.current()));
    }
}
