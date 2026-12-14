package com.settleguard.imports;

import java.util.List;

/** A rejected upload with safe details suitable for the future Problem Details response. */
public final class ImportValidationException extends RuntimeException {
    public enum Code {
        FILE_TOO_LARGE, INVALID_CSV
    }

    public record Error(String code, Integer row, String field, String reason) {
    }

    private final Code code;
    private final List<Error> errors;

    ImportValidationException(Code code, List<Error> errors) {
        super(code == Code.FILE_TOO_LARGE ? "CSV exceeds the file size limit." : "CSV validation failed.");
        this.code = code;
        this.errors = List.copyOf(errors);
    }

    public Code code() {
        return code;
    }

    public List<Error> errors() {
        return errors;
    }
}
