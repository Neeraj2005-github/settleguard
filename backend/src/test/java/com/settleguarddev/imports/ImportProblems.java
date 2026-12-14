package com.settleguarddev.imports;

import com.settleguard.imports.ImportValidationException;
import com.settleguard.reconciliation.ReconciliationFailure;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.multipart.MultipartException;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

@RestControllerAdvice
class ImportProblems {
    private static final Logger LOG = LoggerFactory.getLogger(ImportProblems.class);

    @ExceptionHandler(ImportValidationException.class)
    ResponseEntity<Map<String, Object>> validation(ImportValidationException failure, HttpServletRequest request) {
        int status = failure.code() == ImportValidationException.Code.FILE_TOO_LARGE ? 413 : 422;
        var problem = body(request, status, failure.code().name(), failure.getMessage());
        problem.put("errors", failure.errors());
        return response(status, problem);
    }

    @ExceptionHandler(RequestFailure.class)
    ResponseEntity<Map<String, Object>> request(RequestFailure failure, HttpServletRequest request) {
        return response(failure.status, body(request, failure.status, failure.code, failure.getMessage()));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    ResponseEntity<Map<String, Object>> tooLarge(HttpServletRequest request) {
        return response(413, body(request, 413, "FILE_TOO_LARGE", "Multipart upload exceeds the allowed size."));
    }

    @ExceptionHandler(MultipartException.class)
    ResponseEntity<Map<String, Object>> multipart(HttpServletRequest request) {
        return response(400, body(request, 400, "INVALID_MULTIPART", "Request must contain a valid multipart body."));
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    ResponseEntity<Map<String, Object>> mediaType(HttpServletRequest request) {
        String detail = isReconciliation(request) ? "Use an application/json request." : "Use a multipart/form-data request.";
        return response(415, body(request, 415, "UNSUPPORTED_MEDIA_TYPE", detail));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    ResponseEntity<Map<String, Object>> malformedJson(HttpServletRequest request) {
        return response(400, body(request, 400, "INVALID_REQUEST", "Supply a valid JSON request."));
    }

    @ExceptionHandler(ReconciliationFailure.class)
    ResponseEntity<Map<String, Object>> reconciliation(ReconciliationFailure failure, HttpServletRequest request) {
        int status = failure.code() == ReconciliationFailure.Code.WRONG_BATCH_TYPE ? 400 : 404;
        return response(status, body(request, status, failure.code().name(), failure.getMessage()));
    }

    @ExceptionHandler(Exception.class)
    ResponseEntity<Map<String, Object>> unexpected(Exception failure, HttpServletRequest request) {
        boolean reconciliation = isReconciliation(request);
        var problem = body(request, 500, reconciliation ? "RECONCILIATION_FAILED" : "IMPORT_FAILED",
                reconciliation ? "The reconciliation request could not be completed." : "The import request could not be completed.");
        LOG.warn("Gate 1 request failed traceId={} exceptionType={}",
                problem.get("traceId"), failure.getClass().getSimpleName());
        return response(500, problem);
    }

    private static ResponseEntity<Map<String, Object>> response(int status, Map<String, Object> problem) {
        return ResponseEntity.status(status).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(problem);
    }

    static Map<String, Object> body(HttpServletRequest request, int status, String code, String detail) {
        var fields = new LinkedHashMap<String, Object>();
        fields.put("type", "urn:settleguard:problem:" + code.toLowerCase(Locale.ROOT).replace('_', '-'));
        fields.put("title", HttpStatus.valueOf(status).getReasonPhrase());
        fields.put("status", status);
        fields.put("detail", detail);
        // Do not reflect arbitrary path segments submitted in an invalid request.
        String path = request.getRequestURI();
        if (path.matches("/api/v1/imports/(internal|provider|[0-9a-fA-F-]{36})")
                || path.matches("/api/v1/reconciliations(?:/[0-9a-fA-F-]{36}(?:/results)?)?")) {
            fields.put("instance", path);
        } else {
            fields.put("instance", isReconciliation(request) ? "/api/v1/reconciliations" : "/api/v1/imports");
        }
        fields.put("code", code);
        fields.put("traceId", UUID.randomUUID().toString());
        return fields;
    }

    private static boolean isReconciliation(HttpServletRequest request) {
        return request.getRequestURI().startsWith("/api/v1/reconciliations");
    }

    static final class RequestFailure extends RuntimeException {
        final int status;
        final String code;

        RequestFailure(int status, String code, String detail) {
            super(detail);
            this.status = status;
            this.code = code;
        }
    }
}
