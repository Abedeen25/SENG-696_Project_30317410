package ca.ucalgary.seng696.snowplow.validation;

import java.util.List;

/** Result of the independent plan validator (A2 &sect;5.2). Allocation requires PASS. */
public record ValidationReport(Status status, List<String> violations) {

    public enum Status { PASS, FAIL }

    public static ValidationReport pass() {
        return new ValidationReport(Status.PASS, List.of());
    }

    public static ValidationReport fail(List<String> violations) {
        return new ValidationReport(Status.FAIL, List.copyOf(violations));
    }
}
