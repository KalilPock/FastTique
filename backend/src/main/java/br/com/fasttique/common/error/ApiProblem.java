package br.com.fasttique.common.error;

import com.fasterxml.jackson.annotation.JsonAnyGetter;
import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RFC 7807 problem payload extended with {@code code} and {@code traceId}
 * (contracts/api-contracts.md §1). Extra diagnostics are flattened at the root
 * of the JSON object.
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public class ApiProblem {

    private String type;
    private String title;
    private int status;
    private String code;
    private String detail;
    private String traceId;
    private final Map<String, Object> properties = new LinkedHashMap<>();

    public ApiProblem() {
    }

    public static ApiProblem of(DomainErrorCode errorCode, String detail, String traceId) {
        ApiProblem problem = new ApiProblem();
        problem.type = errorCode.type();
        problem.title = errorCode.title();
        problem.status = errorCode.status().value();
        problem.code = errorCode.name();
        problem.detail = detail;
        problem.traceId = traceId;
        return problem;
    }

    public ApiProblem with(String key, Object value) {
        properties.put(key, value);
        return this;
    }

    public ApiProblem withAll(Map<String, Object> values) {
        if (values != null) {
            properties.putAll(values);
        }
        return this;
    }

    public String getType() {
        return type;
    }

    public String getTitle() {
        return title;
    }

    public int getStatus() {
        return status;
    }

    public String getCode() {
        return code;
    }

    public String getDetail() {
        return detail;
    }

    public String getTraceId() {
        return traceId;
    }

    @JsonAnyGetter
    public Map<String, Object> getProperties() {
        return properties;
    }
}
