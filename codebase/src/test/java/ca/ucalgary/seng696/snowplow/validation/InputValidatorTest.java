package ca.ucalgary.seng696.snowplow.validation;

import ca.ucalgary.seng696.snowplow.domain.Depot;
import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.FleetConfig;
import ca.ucalgary.seng696.snowplow.domain.Node;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.io.InputBundle;
import ca.ucalgary.seng696.snowplow.io.InputLoader;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** A2 T1: invalid inputs are rejected before agent dispatch; the valid sample loads. */
class InputValidatorTest {

    private static StreetNetwork net(List<DirectedEdge> edges) {
        return new StreetNetwork("tiny", new Depot(1, 1),
                List.of(new Node(1, -114.0, 51.0), new Node(2, -114.01, 51.0)), edges);
    }

    private static DirectedEdge edge(long id, long from, long to, Long twin, double len) {
        return new DirectedEdge(id, from, to, twin, len, 1, 1, 20.0, List.of());
    }

    @Test
    void sampleInputsLoad() throws Exception {
        InputBundle in = InputLoader.load(Path.of("data/sample/district-grid.json"),
                Path.of("data/sample/fleet-3.json"), Path.of("data/sample/storm-6h.json"));
        assertEquals(3, in.fleet().size());
        assertEquals(72, in.network().edges().size());
        assertEquals(64, in.networkHash().length());
    }

    @Test
    void validTinyGraphPasses() {
        assertTrue(InputValidator.checkNetwork(net(List.of(edge(1, 1, 2, 2L, 100), edge(2, 2, 1, 1L, 100)))).isEmpty());
    }

    @Test
    void unknownEndpointRejected() {
        List<String> p = InputValidator.checkNetwork(net(List.of(edge(1, 1, 99, null, 100))));
        assertTrue(p.stream().anyMatch(s -> s.contains("unknown to-node 99")), p::toString);
    }

    @Test
    void negativeLengthRejected() {
        List<String> p = InputValidator.checkNetwork(net(List.of(edge(1, 1, 2, null, -5))));
        assertTrue(p.stream().anyMatch(s -> s.contains("length")), p::toString);
    }

    @Test
    void nonReciprocalTwinRejected() {
        List<String> p = InputValidator.checkNetwork(net(List.of(edge(1, 1, 2, 2L, 100), edge(2, 2, 1, null, 100))));
        assertTrue(p.stream().anyMatch(s -> s.contains("not reciprocal")), p::toString);
    }

    @Test
    void requiredEdgeWithoutReturnToDepotRejected() {
        // depot 1 -> 2 is required, but nothing leads back from node 2.
        StreetNetwork n = new StreetNetwork("tiny", new Depot(1, 1),
                List.of(new Node(1, -114.0, 51.0), new Node(2, -114.01, 51.0)), List.of(edge(1, 1, 2, null, 100)));
        List<String> p = InputValidator.checkNetwork(n);
        assertTrue(p.stream().anyMatch(s -> s.contains("no route back to the depot")), p::toString);
    }

    @Test
    void zeroSpeedRejected() {
        FleetConfig fleet = new FleetConfig(List.of(1L, 2L, 3L), 400, 0, 6.9, 600);
        List<String> p = InputValidator.checkFleet(fleet, net(List.of(edge(1, 1, 2, null, 100))));
        assertTrue(p.stream().anyMatch(s -> s.contains("travelSpeedMps")), p::toString);
    }

    @Test
    void passHeavierThanOneLoadRejected() {
        FleetConfig fleet = new FleetConfig(List.of(1L), 10, 11, 6.9, 600);
        List<String> p = InputValidator.checkFleet(fleet, net(List.of(edge(1, 1, 2, null, 100))));
        assertTrue(p.stream().anyMatch(s -> s.contains("more than capacity")), p::toString);
    }
}
