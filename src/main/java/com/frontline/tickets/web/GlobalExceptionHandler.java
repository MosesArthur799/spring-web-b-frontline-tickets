package com.frontline.tickets.web;

import com.frontline.tickets.exception.EventStartedException;
import com.frontline.tickets.exception.IdempotencyKeyReusedException;
import com.frontline.tickets.exception.NotFoundException;
import com.frontline.tickets.exception.SoldOutException;
import com.frontline.tickets.exception.UnauthorizedException;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.MessageSourceResolvable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.FieldError;
import org.springframework.validation.method.ParameterErrors;
import org.springframework.validation.method.ParameterValidationResult;
import org.springframework.web.HttpMediaTypeNotAcceptableException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import tools.jackson.core.JacksonException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One place that turns every exception into the API's error shape:
 * { timestamp, status, error, message, fields }. Services throw; this class picks the status.
 *
 * Logging: every refused request (4xx) is logged at INFO with its status, reason, failing field
 * names, method, path and Idempotency-Key, so a disputed request can be traced. Request bodies
 * are never logged, so no buyer details end up in the logs. Unexpected errors (500) are logged
 * at ERROR with their cause.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);
    private static final String INVALID_REQUEST = "Invalid request";

    public record ApiError(Instant timestamp, int status, String error, String message, Map<String, String> fields) {}

    // ---- 400: bad input ----

    /** Body errors on the existing endpoints (event and ticket type). */
    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> invalid(MethodArgumentNotValidException ex) {
        Map<String, String> fields = new LinkedHashMap<>();
        ex.getBindingResult().getFieldErrors().forEach(f -> fields.put(f.getField(), f.getDefaultMessage()));
        return build(HttpStatus.BAD_REQUEST, INVALID_REQUEST, fields);
    }

    /**
     * Errors on the claim endpoints, where the header (or query parameter) and the body are checked
     * together. Each failing body field and each failing header/parameter is listed in one 400.
     */
    @ExceptionHandler(HandlerMethodValidationException.class)
    public ResponseEntity<ApiError> invalidParameters(HandlerMethodValidationException ex) {
        Map<String, String> fields = new LinkedHashMap<>();
        for (ParameterValidationResult result : ex.getParameterValidationResults()) {
            if (result instanceof ParameterErrors) {
                // The body: one entry per failing field, for example "buyerEmail".
                ParameterErrors bodyErrors = (ParameterErrors) result;
                for (FieldError error : bodyErrors.getFieldErrors()) {
                    fields.put(error.getField(), error.getDefaultMessage());
                }
            } else {
                // A header or query parameter. For a header, use the header's own name from its
                // @RequestHeader annotation (for example "Idempotency-Key"), not the Java parameter name.
                String name = result.getMethodParameter().getParameterName();
                RequestHeader header = result.getMethodParameter().getParameterAnnotation(RequestHeader.class);
                if (header != null && !header.value().isEmpty()) {
                    name = header.value();
                }
                for (MessageSourceResolvable error : result.getResolvableErrors()) {
                    fields.putIfAbsent(name, error.getDefaultMessage());
                }
            }
        }
        return build(HttpStatus.BAD_REQUEST, INVALID_REQUEST, fields);
    }

    @ExceptionHandler(MissingServletRequestParameterException.class)
    public ResponseEntity<ApiError> missingParameter(MissingServletRequestParameterException ex) {
        return build(HttpStatus.BAD_REQUEST, INVALID_REQUEST, Map.of(ex.getParameterName(), "is required"));
    }

    /** A path or query value of the wrong type, for example /api/claims/abc. */
    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> typeMismatch(MethodArgumentTypeMismatchException ex) {
        return build(HttpStatus.BAD_REQUEST, INVALID_REQUEST, Map.of(ex.getName(), "must be a whole number"));
    }

    /**
     * The body could not be read. If JSON was valid but one value had the wrong type or format
     * (for example "startsAt":"nope"), Jackson tells us which field, and that field is named.
     */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiError> unreadable(HttpMessageNotReadableException ex) {
        String field = badField(ex.getCause());
        if (field == null) {
            return build(HttpStatus.BAD_REQUEST, "Request body is missing or is not valid JSON", Map.of());
        }
        return build(HttpStatus.BAD_REQUEST, INVALID_REQUEST, Map.of(field, "has the wrong type or format"));
    }

    /** The name of the field Jackson could not read, or null if it does not say. */
    private static String badField(Throwable cause) {
        if (!(cause instanceof JacksonException)) {
            return null;
        }
        List<JacksonException.Reference> path = ((JacksonException) cause).getPath();
        if (path.isEmpty()) {
            return null;
        }
        return path.get(path.size() - 1).getPropertyName();
    }

    // ---- who is asking ----

    @ExceptionHandler(UnauthorizedException.class)
    public ResponseEntity<ApiError> unauthorized(UnauthorizedException ex) {
        return build(HttpStatus.UNAUTHORIZED, ex.getMessage(), Map.of());
    }

    // ---- business rules ----

    @ExceptionHandler(NotFoundException.class)
    public ResponseEntity<ApiError> notFound(NotFoundException ex) {
        return build(HttpStatus.NOT_FOUND, ex.getMessage(), Map.of());
    }

    @ExceptionHandler(SoldOutException.class)
    public ResponseEntity<ApiError> soldOut(SoldOutException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), Map.of());
    }

    @ExceptionHandler(EventStartedException.class)
    public ResponseEntity<ApiError> eventStarted(EventStartedException ex) {
        return build(HttpStatus.CONFLICT, ex.getMessage(), Map.of());
    }

    @ExceptionHandler(IdempotencyKeyReusedException.class)
    public ResponseEntity<ApiError> keyReused(IdempotencyKeyReusedException ex) {
        return build(HttpStatus.UNPROCESSABLE_CONTENT, ex.getMessage(), Map.of());
    }

    // ---- other HTTP mistakes: same shape as every other error ----

    @ExceptionHandler(HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ApiError> wrongMethod(HttpRequestMethodNotSupportedException ex) {
        return build(HttpStatus.METHOD_NOT_ALLOWED, "Method " + ex.getMethod() + " is not allowed here", Map.of());
    }

    @ExceptionHandler(HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ApiError> wrongContentType(HttpMediaTypeNotSupportedException ex) {
        return build(HttpStatus.UNSUPPORTED_MEDIA_TYPE, "Content type must be application/json", Map.of());
    }

    /** The client's Accept header does not allow JSON. Refused before the controller runs, so nothing is saved. */
    @ExceptionHandler(HttpMediaTypeNotAcceptableException.class)
    public ResponseEntity<ApiError> notAcceptable(HttpMediaTypeNotAcceptableException ex) {
        return build(HttpStatus.NOT_ACCEPTABLE, "Responses are only available as application/json", Map.of());
    }

    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ApiError> unknownPath(NoResourceFoundException ex) {
        return build(HttpStatus.NOT_FOUND, "No endpoint at this path", Map.of());
    }

    // ---- safety net ----

    /**
     * Anything not handled above is a bug. It is logged with its cause for us, and the client gets
     * a plain 500 without internal details.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception ex) {
        log.error("Unexpected error", ex);
        return build(HttpStatus.INTERNAL_SERVER_ERROR, "Something went wrong. Please try again later.", Map.of());
    }

    private ResponseEntity<ApiError> build(HttpStatus status, String message, Map<String, String> fields) {
        if (status.is4xxClientError()) {
            log.info("Refused request: {} {} {}{}", status.value(), message, fields.keySet(), describeRequest());
        }
        // The content type is set here, so the error is sent as JSON even when the client's Accept
        // header asked for something else (for example the 406 above).
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(new ApiError(Instant.now(), status.value(), status.getReasonPhrase(), message, fields));
    }

    /**
     * " (POST /api/events/1/ticket-types/2/claims, key 3f1c...)" for the log line. The query string
     * is left out (it can hold a buyer email). Empty when there is no current request (unit tests).
     */
    private static String describeRequest() {
        ServletRequestAttributes attributes = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attributes == null) {
            return "";
        }
        HttpServletRequest request = attributes.getRequest();
        String text = " (" + request.getMethod() + " " + request.getRequestURI();
        String key = request.getHeader("Idempotency-Key");
        if (key != null) {
            text = text + ", key " + safeForLog(key);
        }
        return text + ")";
    }

    /** Keeps only letters, digits and dashes, at most 64 of them, so a client cannot forge log lines. */
    private static String safeForLog(String value) {
        String cleaned = value.replaceAll("[^A-Za-z0-9-]", "");
        if (cleaned.length() > 64) {
            return cleaned.substring(0, 64);
        }
        return cleaned;
    }
}
