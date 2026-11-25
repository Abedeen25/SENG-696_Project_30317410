package ca.ucalgary.seng696.snowplow.validation;

import java.util.List;

/** Thrown when input files are rejected before any agent starts (A2 T1). */
public class InputValidationException extends Exception {

    private final List<String> problems;

    public InputValidationException(String file, List<String> problems) {
        super(file + ": " + problems.size() + " problem(s)\n  - " + String.join("\n  - ", problems));
        this.problems = List.copyOf(problems);
    }

    public List<String> problems() {
        return problems;
    }
}
