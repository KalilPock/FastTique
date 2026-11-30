package br.com.fasttique.common.error;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Domain-level failure carrying a stable {@link DomainErrorCode} and optional
 * structured details that are merged into the RFC 7807 response.
 */
public class DomainException extends RuntimeException {

    private final DomainErrorCode code;
    private final Map<String, Object> details;

    public DomainException(DomainErrorCode code) {
        this(code, code.title(), Map.of());
    }

    public DomainException(DomainErrorCode code, String detail) {
        this(code, detail, Map.of());
    }

    public DomainException(DomainErrorCode code, String detail, Map<String, Object> details) {
        super(detail);
        this.code = code;
        this.details = details == null ? Map.of() : new LinkedHashMap<>(details);
    }

    public DomainErrorCode code() {
        return code;
    }

    public Map<String, Object> details() {
        return details;
    }

    public static DomainException eventNotFound() {
        return new DomainException(DomainErrorCode.EVENT_NOT_FOUND);
    }

    public static DomainException orderNotFound() {
        return new DomainException(DomainErrorCode.ORDER_NOT_FOUND);
    }

    public static DomainException ticketNotFound() {
        return new DomainException(DomainErrorCode.TICKET_NOT_FOUND);
    }

    public static DomainException invalidState(String detail) {
        return new DomainException(DomainErrorCode.INVALID_STATE, detail);
    }
}
