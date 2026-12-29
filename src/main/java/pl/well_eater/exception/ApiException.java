package pl.well_eater.exception;

import java.util.List;

/** Expected failure, returned to the client as a problem with the given code. */
public class ApiException extends RuntimeException {

    final ErrorCode code;
    final List<ApiProblem.FieldProblem> fieldErrors;

    public ApiException(ErrorCode code) {
        this(code, List.of());
    }

    private ApiException(ErrorCode code, List<ApiProblem.FieldProblem> fieldErrors) {
        super(code.name());
        this.code = code;
        this.fieldErrors = fieldErrors;
    }

    /** Also used for somebody else's resources, so that their existence is not revealed. */
    public static ApiException notFound() {
        return new ApiException(ErrorCode.RESOURCE_NOT_FOUND);
    }

    public static ApiException conflict() {
        return new ApiException(ErrorCode.RESOURCE_CONFLICT);
    }

    public static ApiException invalidField(String field, String code, String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, List.of(new ApiProblem.FieldProblem(field, code, message)));
    }
}
