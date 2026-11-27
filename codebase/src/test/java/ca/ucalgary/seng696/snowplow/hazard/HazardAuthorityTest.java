package ca.ucalgary.seng696.snowplow.hazard;

import ca.ucalgary.seng696.snowplow.domain.HazardCategory;
import ca.ucalgary.seng696.snowplow.domain.HazardStatus;
import ca.ucalgary.seng696.snowplow.domain.Severity;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.environment.World;
import ca.ucalgary.seng696.snowplow.planning.PlanningFixtures;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The reviewer's policy (UC-O3): thresholds, legal transitions, idempotent replays (T7). */
class HazardAuthorityTest {

    private static HazardAuthority.Assessment a(String id, int rev, double c, Severity s) {
        return new HazardAuthority.Assessment(id, rev, 15, HazardCategory.ICE, s, c, "PRIORITY_ONE", List.of());
    }

    @Test
    void verifyAtThresholdOrCriticalElseDismiss() {
        HazardAuthority auth = new HazardAuthority(0.5);
        assertEquals(HazardStatus.VERIFIED, auth.review(a("h1", 1, 0.5, Severity.LOW), 1).outcome());
        assertEquals(HazardStatus.VERIFIED, auth.review(a("h2", 1, 0.2, Severity.CRITICAL), 1).outcome());
        assertEquals(HazardStatus.DISMISSED, auth.review(a("h3", 1, 0.49, Severity.HIGH), 1).outcome());
    }

    @Test
    void acceptedRevisionDeliveredTwiceAddsOneIcePassOnly() throws Exception {
        HazardAuthority auth = new HazardAuthority(0.5);
        World w = new World(PlanningFixtures.sample());
        w.openEvent("event-01", 0);
        HazardAuthority.Decision first = auth.review(a("h1", 1, 0.72, Severity.HIGH), 5);
        HazardAuthority.Decision replay = auth.review(a("h1", 1, 0.72, Severity.HIGH), 6);
        assertTrue(first.changed());
        assertFalse(replay.changed(), "replayed decision, no new effect");
        assertEquals(first.decisionId(), replay.decisionId());
        // the caller applies the effect only on change; the ledger is idempotent by causeHazardId anyway
        ServiceDemand ice = w.ledger().createIceDemand(15, "h1", 1, 5);
        assertNull(w.ledger().createIceDemand(15, "h1", 1, 6));
        assertEquals(1, w.ledger().all().stream().filter(d -> "h1".equals(d.causeHazardId())).count());
        assertEquals(1, ice.effectivePriority());
    }

    @Test
    void onlyLegalTransitions() {
        HazardAuthority auth = new HazardAuthority(0.5);
        auth.review(a("h1", 1, 0.1, Severity.LOW), 1);                      // NEW → DISMISSED
        assertEquals(HazardStatus.DISMISSED, auth.review(a("h1", 2, 0.99, Severity.HIGH), 2).outcome(),
                "a dismissed hazard is not rewritten (reconsideration uses a new linked id)");
        assertEquals(HazardStatus.DISMISSED, auth.resolve("h1", "clear", 3).outcome(), "DISMISSED → RESOLVED is illegal");
        auth.review(a("h2", 1, 0.9, Severity.HIGH), 1);                     // NEW → VERIFIED
        assertEquals(HazardStatus.VERIFIED, auth.review(a("h2", 2, 0.95, Severity.HIGH), 2).outcome());
        HazardAuthority.Decision r = auth.resolve("h2", "treated", 4);       // VERIFIED → RESOLVED
        assertEquals(HazardStatus.RESOLVED, r.outcome());
        assertTrue(r.changed());
        assertFalse(auth.resolve("h2", "again", 5).changed(), "resolving twice has no effect");
    }

    @Test
    void icePromotesUnfinishedWorkOnItsEdge() throws Exception {
        World w = new World(PlanningFixtures.sample());
        w.openEvent("event-01", 0);
        long classTwoEdge = w.network().edges().values().stream().filter(e -> e.basePriority() == 2)
                .findFirst().orElseThrow().edgeId();
        List<String> promoted = w.ledger().promote(classTwoEdge, 5, "h9");
        assertFalse(promoted.isEmpty());
        assertTrue(promoted.stream().allMatch(id -> w.ledger().demand(id).effectivePriority() == 1));
        assertEquals(promoted.size(), w.ledger().promotions().size(), "promotion history recorded");
    }
}
