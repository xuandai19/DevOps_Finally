package com.hospital.common.error;

import com.hospital.common.correlation.CorrelationIds;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.ConstraintViolationException;
import java.time.Instant;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.ErrorResponse;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.ServletWebRequest;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

/** Chuẩn hóa mọi lỗi về ApiError; lỗi 5xx không lộ chi tiết nội bộ cho client. */
@RestControllerAdvice
public class GlobalExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger LOG = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    @ExceptionHandler(BusinessException.class)
    public ResponseEntity<ApiError> handleBusiness(BusinessException ex, HttpServletRequest request) {
        if (ex.getStatus().is5xxServerError()) {
            LOG.error("business_error code={} message={}", ex.getCode(), ex.getMessage());
        } else {
            LOG.warn("business_error code={} message={}", ex.getCode(), ex.getMessage());
        }
        return ResponseEntity.status(ex.getStatus())
                .body(build(ex.getStatus().value(), ex.getCode(), ex.getMessage(),
                        request.getRequestURI(), List.of()));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiError> handleConstraint(ConstraintViolationException ex,
                                                     HttpServletRequest request) {
        List<String> details = ex.getConstraintViolations().stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .toList();
        return ResponseEntity.badRequest().body(build(400, "VALIDATION_FAILED",
                "Dữ liệu không hợp lệ", request.getRequestURI(), details));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> handleOptimisticLock(OptimisticLockingFailureException ex,
                                                         HttpServletRequest request) {
        LOG.warn("optimistic_lock_conflict message={}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(build(409, "CONCURRENT_MODIFICATION",
                "Dữ liệu vừa được thay đổi bởi yêu cầu khác, vui lòng thử lại", request.getRequestURI(),
                List.of()));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> handleIntegrity(DataIntegrityViolationException ex,
                                                    HttpServletRequest request) {
        LOG.warn("data_integrity_violation cause={}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT).body(build(409, "DATA_INTEGRITY_VIOLATION",
                "Dữ liệu vi phạm ràng buộc toàn vẹn", request.getRequestURI(), List.of()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> handleUnexpected(Exception ex, HttpServletRequest request) {
        LOG.error("unexpected_error type={}", ex.getClass().getSimpleName(), ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(build(500, "INTERNAL_ERROR",
                "Lỗi hệ thống, vui lòng thử lại sau", request.getRequestURI(), List.of()));
    }

    @Override
    protected ResponseEntity<Object> handleMethodArgumentNotValid(MethodArgumentNotValidException ex,
                                                                  HttpHeaders headers,
                                                                  HttpStatusCode status,
                                                                  WebRequest request) {
        List<String> details = ex.getBindingResult().getFieldErrors().stream()
                .map(f -> f.getField() + ": " + f.getDefaultMessage())
                .toList();
        ApiError body = build(400, "VALIDATION_FAILED", "Dữ liệu không hợp lệ", pathOf(request), details);
        return ResponseEntity.badRequest().headers(headers).body(body);
    }

    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        String message = "Yêu cầu không hợp lệ";
        if (ex instanceof ErrorResponse errorResponse && errorResponse.getBody().getDetail() != null) {
            message = errorResponse.getBody().getDetail();
        }
        String code = statusCode.is4xxClientError() ? "REQUEST_REJECTED" : "INTERNAL_ERROR";
        ApiError error = build(statusCode.value(), code, message, pathOf(request), List.of());
        return ResponseEntity.status(statusCode).headers(headers).body(error);
    }

    private static String pathOf(WebRequest request) {
        if (request instanceof ServletWebRequest servletRequest) {
            return servletRequest.getRequest().getRequestURI();
        }
        return "";
    }

    private static ApiError build(int status, String code, String message, String path, List<String> details) {
        return new ApiError(Instant.now(), status, code, message, path, CorrelationIds.current(), details);
    }
}
