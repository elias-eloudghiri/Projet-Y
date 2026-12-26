package com.example.back.story;

import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * A story PDF that cannot be interpreted: every error found, and the warnings, so that the
 * administrator can fix everything at once (docs/convention-pdf.md, section 9).
 */
public class StoryImportException extends StoryValidationException {

    public static final String CODE = "INVALID_PDF";

    private final List<ImportIssue> errors;
    private final List<ImportIssue> warnings;

    public StoryImportException(List<ImportIssue> errors, List<ImportIssue> warnings) {
        super(HttpStatus.BAD_REQUEST, CODE, message(errors));
        this.errors = List.copyOf(errors);
        this.warnings = List.copyOf(warnings);
    }

    private static String message(List<ImportIssue> errors) {
        if (errors.size() == 1) {
            return "Le PDF ne peut pas être importé : " + errors.getFirst().message();
        }
        return "Le PDF ne peut pas être importé : " + errors.size() + " erreurs.";
    }

    public List<ImportIssue> errors() {
        return errors;
    }

    public List<ImportIssue> warnings() {
        return warnings;
    }
}
