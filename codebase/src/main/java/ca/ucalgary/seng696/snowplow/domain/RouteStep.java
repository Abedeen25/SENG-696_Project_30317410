package ca.ucalgary.seng696.snowplow.domain;

/** Ordered step of a package; PK (packageId, sequence). SERVICE iff demandId != null. */
public record RouteStep(String packageId, int sequence, long edgeId, String demandId, StepMode mode) {
}
