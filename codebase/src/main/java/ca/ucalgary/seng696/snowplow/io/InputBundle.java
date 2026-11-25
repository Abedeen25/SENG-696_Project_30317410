package ca.ucalgary.seng696.snowplow.io;

import ca.ucalgary.seng696.snowplow.domain.FleetConfig;
import ca.ucalgary.seng696.snowplow.domain.StormScenario;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

/**
 * The three validated, frozen inputs of a run plus their SHA-256 hashes
 * (A2 &sect;10.6: "the runtime records the file hashes and run seed").
 */
public record InputBundle(StreetNetwork network, FleetConfig fleet, StormScenario scenario,
                          String networkHash, String fleetHash, String scenarioHash) {
}
