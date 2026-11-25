package ca.ucalgary.seng696.snowplow.domain;

import java.util.List;

/** Depot-to-depot work package of a single priority class and at most one salt load. */
public record RoutePackage(String packageId, String planId, int priority, double saltRequiredKg,
                           double distanceM, List<RouteStep> steps) {
}
