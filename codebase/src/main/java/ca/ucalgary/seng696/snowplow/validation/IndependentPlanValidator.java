package ca.ucalgary.seng696.snowplow.validation;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;

import java.util.List;

/**
 * Independent re-check of a candidate plan (A2 &sect;5.2): coverage (no missing/duplicate demand),
 * continuity from and back to the depot, edge direction, blocked-edge exclusion, single class per
 * package and salt capacity. It never repairs solver output.
 *
 * <p>TODO(A2 &sect;5.2, &sect;12.1): implement every check.</p>
 */
public final class IndependentPlanValidator {

    private final StreetNetwork network;

    public IndependentPlanValidator(StreetNetwork network) {
        this.network = network;
    }

    public ValidationReport validate(WorldSnapshot snapshot, List<RoutePackage> packages) {
        if (packages.isEmpty() && snapshot.outstandingDemands().isEmpty()) {
            return ValidationReport.pass();
        }
        return ValidationReport.fail(List.of("validator not implemented yet"));
    }
}
