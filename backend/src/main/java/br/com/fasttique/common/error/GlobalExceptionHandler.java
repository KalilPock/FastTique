package br.com.fasttique.common.error;

import br.com.fasttique.ops.ErrorAlertNotifier;
import jakarta.validation.ConstraintViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Translates exceptions into RFC 7807 responses with a stable {@code code}
 * (contracts/api-contracts.md §1 catálogo de erros).
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private final ObjectProvider<ErrorAlertNotifier> alertNotifier;

    public GlobalExceptionHandler(ObjectProvider<ErrorAlertNotifier> alertNotifier) {
        this.alertNotifier = alertNotifier;
    }

    @ExceptionHandler(DomainException.class)
    public ResponseEntity<ApiProblem> handleDomain(DomainException exception) {
        ApiProblem problem = ApiProblem.of(exception.code(), exception.getMessage(), traceId())
                .withAll(exception.details());
        return respond(exception.code(), problem);
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiProblem> handleValidation(MethodArgumentNotValidException exception) {
        List<Map<String, String>> errors = exception.getBindingResult().getFieldErrors().stream()
                .map(this::toFieldError)
                .collect(Collectors.toList());
        ApiProblem problem = ApiProblem.of(DomainErrorCode.VALIDATION_ERROR, "Dados inválidos", traceId())
                .with("errors", errors);
        return respond(DomainErrorCode.VALIDATION_ERROR, problem);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ApiProblem> handleConstraint(ConstraintViolationException exception) {
        List<Map<String, String>> errors = exception.getConstraintViolations().stream()
                .map(violation -> Map.of(
                        "field", violation.getPropertyPath().toString(),
                        "message", violation.getMessage()))
                .collect(Collectors.toList());
        ApiProblem problem = ApiProblem.of(DomainErrorCode.VALIDATION_ERROR, "Dados inválidos", traceId())
                .with("errors", errors);
        return respond(DomainErrorCode.VALIDATION_ERROR, problem);
    }

    @ExceptionHandler({HttpMessageNotReadableException.class,
            MissingRequestHeaderException.class,
            MissingServletRequestParameterException.class})
    public ResponseEntity<ApiProblem> handleBadRequest(Exception exception) {
        ApiProblem problem = ApiProblem.of(DomainErrorCode.VALIDATION_ERROR, exception.getMessage(), traceId());
        return respond(DomainErrorCode.VALIDATION_ERROR, problem);
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ApiProblem> handleAccessDenied(AccessDeniedException exception) {
        ApiProblem problem = ApiProblem.of(DomainErrorCode.FORBIDDEN, exception.getMessage(), traceId());
        return respond(DomainErrorCode.FORBIDDEN, problem);
    }

    @ExceptionHandler(AuthenticationException.class)
    public ResponseEntity<ApiProblem> handleAuthentication(AuthenticationException exception) {
        ApiProblem problem = ApiProblem.of(DomainErrorCode.UNAUTHENTICATED, "Credenciais inválidas", traceId());
        return respond(DomainErrorCode.UNAUTHENTICATED, problem);
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiProblem> handleDataIntegrity(DataIntegrityViolationException exception) {
        log.warn("Integrity violation: {}", exception.getMostSpecificCause().getMessage());
        ApiProblem problem = ApiProblem.of(DomainErrorCode.INVALID_STATE,
                "Operação viola uma restrição de integridade", traceId());
        return respond(DomainErrorCode.INVALID_STATE, problem);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiProblem> handleUnexpected(Exception exception) {
        String trace = traceId();
        log.error("Unhandled error [{}]", trace, exception);
        alertNotifier.ifAvailable(notifier -> notifier.notifyError(exception.getClass().getName(), exception.getMessage()));
        ApiProblem problem = ApiProblem.of(DomainErrorCode.INTERNAL_ERROR, "Erro inesperado", trace);
        return respond(DomainErrorCode.INTERNAL_ERROR, problem);
    }

    private Map<String, String> toFieldError(FieldError error) {
        return Map.of(
                "field", error.getField(),
                "message", error.getDefaultMessage() == null ? "valor inválido" : error.getDefaultMessage());
    }

    private ResponseEntity<ApiProblem> respond(DomainErrorCode code, ApiProblem problem) {
        return ResponseEntity.status(code.status())
                .contentType(MediaType.APPLICATION_PROBLEM_JSON)
                .header(HttpHeaders.CACHE_CONTROL, "no-store")
                .body(problem);
    }

    private String traceId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }
}
