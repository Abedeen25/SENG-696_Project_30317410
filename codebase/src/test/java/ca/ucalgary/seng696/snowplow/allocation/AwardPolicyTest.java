package ca.ucalgary.seng696.snowplow.allocation;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.environment.RouteBoard.PackageStatus;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Winner selection and the priority award gate (A2 UC-O2, FR6; acceptance test T5). */
class AwardPolicyTest {

    private static AwardPolicy.Offer offer(long plow, double cost) {
        return new AwardPolicy.Offer(plow, "pkg-01", 1, cost, true, false);
    }

    @Test
    void equalBidsGoToTheLowerPlowIdRegardlessOfArrivalOrder() {
        AwardPolicy.Selection s = AwardPolicy.choose("pkg-01", 1, List.of(offer(3, 800), offer(1, 800), offer(2, 800)),
                Set.of());
        assertEquals(1, s.winner().plowId());
        assertTrue(s.tieBroken());
    }

    @Test
    void lowestCostWins() {
        AwardPolicy.Selection s = AwardPolicy.choose("pkg-01", 1, List.of(offer(1, 2800), offer(2, 800)), Set.of());
        assertEquals(2, s.winner().plowId());
        assertFalse(s.tieBroken());
    }

    @Test
    void busyStaleForeignAndInfeasibleBidsAreDiscarded() {
        List<AwardPolicy.Offer> offers = List.of(
                offer(1, 0),                                                       // busy
                new AwardPolicy.Offer(2, "pkg-01", 0, 0, true, false),            // stale revision
                new AwardPolicy.Offer(3, "pkg-02", 1, 0, true, false),            // other package
                new AwardPolicy.Offer(4, "pkg-01", 1, 0, false, false),           // infeasible
                new AwardPolicy.Offer(5, "pkg-01", 1, Double.NaN, true, false),   // invalid cost
                offer(6, 1200));
        AwardPolicy.Selection s = AwardPolicy.choose("pkg-01", 1, offers, Set.of(1L));
        assertEquals(6, s.winner().plowId());
        assertEquals(5, s.discarded().size());
    }

    @Test
    void noValidBidMeansNoWinner() {
        AwardPolicy.Selection s = AwardPolicy.choose("pkg-01", 1, List.of(offer(1, 0)), Set.of(1L));
        assertNull(s.winner());
    }

    private static RoutePackage pkg(String id, int priority) {
        return new RoutePackage(id, "plan-01", priority, 100, 1000, List.of());
    }

    @Test
    void packagesAreAnnouncedInPriorityThenIdOrder() {
        List<RoutePackage> all = List.of(pkg("pkg-03", 2), pkg("pkg-02", 1), pkg("pkg-01", 1));
        Map<String, PackageStatus> st = new HashMap<>();
        all.forEach(p -> st.put(p.packageId(), PackageStatus.OPEN));
        assertEquals("pkg-01", AwardPolicy.next(all, st::get, Set.of()).pkg().packageId());
        st.put("pkg-01", PackageStatus.AWARDED);
        assertEquals("pkg-02", AwardPolicy.next(all, st::get, Set.of()).pkg().packageId());
        st.put("pkg-02", PackageStatus.COMPLETED);
        assertEquals("pkg-03", AwardPolicy.next(all, st::get, Set.of()).pkg().packageId());
        st.put("pkg-03", PackageStatus.AWARDED);
        assertSame(AwardPolicy.Candidate.NONE, AwardPolicy.next(all, st::get, Set.of()));
    }

    @Test
    void anUnbidClassOnePackageKeepsTheGateClosedForLowerClasses() {
        List<RoutePackage> all = List.of(pkg("pkg-01", 1), pkg("pkg-02", 2));
        Map<String, PackageStatus> st = new HashMap<>(Map.of("pkg-01", PackageStatus.OPEN, "pkg-02", PackageStatus.OPEN));
        AwardPolicy.Candidate c = AwardPolicy.next(all, st::get, Set.of("pkg-01"));
        assertNull(c.pkg());
        assertEquals("pkg-01", c.blockedBy().packageId());
        // Once the class-1 package is awarded, class 2 may be announced.
        st.put("pkg-01", PackageStatus.AWARDED);
        assertEquals("pkg-02", AwardPolicy.next(all, st::get, Set.of("pkg-01")).pkg().packageId());
    }

    @Test
    void anotherPackageOfTheSameClassMayStillBeAnnounced() {
        List<RoutePackage> all = List.of(pkg("pkg-01", 2), pkg("pkg-02", 2), pkg("pkg-03", 3));
        Map<String, PackageStatus> st = new HashMap<>();
        all.forEach(p -> st.put(p.packageId(), PackageStatus.OPEN));
        assertEquals("pkg-02", AwardPolicy.next(all, st::get, Set.of("pkg-01")).pkg().packageId());
        AwardPolicy.Candidate c = AwardPolicy.next(all, st::get, Set.of("pkg-01", "pkg-02"));
        assertNull(c.pkg());
        assertEquals("pkg-01", c.blockedBy().packageId());
    }
}
