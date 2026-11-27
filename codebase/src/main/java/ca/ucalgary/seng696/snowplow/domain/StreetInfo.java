package ca.ucalgary.seng696.snowplow.domain;

/**
 * Map annotation of a directed edge: the street's name and its road class for drawing
 * (highway, arterial, collector, local). It plays no part in planning, which uses the edge's
 * priority, passes and length only.
 */
public record StreetInfo(String name, String roadClass) {

    public static final java.util.List<String> ROAD_CLASSES = java.util.List.of("highway", "arterial", "collector", "local");

    /** Road class from the service priority when the network gives none. */
    public static String classOf(int priority) {
        return switch (priority) {
            case 1 -> "arterial";
            case 2 -> "collector";
            default -> "local";
        };
    }
}
