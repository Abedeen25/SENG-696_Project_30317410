package ca.ucalgary.seng696.snowplow.domain;

import java.util.List;

/**
 * Background of the city map, drawn under the street network: water, parks and other areas,
 * rivers, the railway, context roads outside the service district, and place labels. Purely
 * cartographic: agents never read it. Coordinates are [longitude, latitude].
 */
public record Basemap(List<Area> areas, List<Line> lines, List<Label> labels) {

    public static final Basemap EMPTY = new Basemap(List.of(), List.of(), List.of());

    /** A filled area: kind is water, park, grounds (e.g. Stampede Park) or district. */
    public record Area(String kind, String name, List<double[]> ring) {
    }

    /**
     * A line: kind is river, rail, or a road class (highway, arterial, collector, local) for roads
     * outside the network. {@code ref} is a highway number for a shield (e.g. "2A"), widthM the
     * drawn width of a river.
     */
    public record Line(String kind, String name, String ref, double widthM, List<double[]> points) {
    }

    /** A place name: kind is neighbourhood, landmark or water. */
    public record Label(String kind, String text, double lon, double lat) {
    }

    public boolean isEmpty() {
        return areas.isEmpty() && lines.isEmpty() && labels.isEmpty();
    }
}
