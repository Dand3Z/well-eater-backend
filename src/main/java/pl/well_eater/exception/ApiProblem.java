package pl.well_eater.exception;

import java.util.List;

/** Body of every error response (application/problem+json), described in ADR 0001. */
public record ApiProblem(String type, String title, int status, String detail, String instance, String code,
                         String requestId, List<FieldProblem> fieldErrors) {

    public record FieldProblem(String field, String code, String message) {
    }

    static ApiProblem of(ErrorCode code, int status, String path, String requestId, List<FieldProblem> fieldErrors) {
        return new ApiProblem("about:blank", code.title, status, code.detail, path, code.name(), requestId, fieldErrors);
    }
}
