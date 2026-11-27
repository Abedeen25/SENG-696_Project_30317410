package ca.ucalgary.seng696.snowplow.execution;

import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Physical behaviour of one Plow (A2 &sect;6, Figure 13, UC-P2/P3), free of JADE so it can be
 * tested directly (T6, T8). The agent's {@code PlowExecutionFSM} drives it.
 *
 * <p>Budget: each movement phase grants one slice of {@code tickSeconds} tagged with its tick.
 * Slices are spent in order, so ticks delivered together are still spent one at a time and each
 * receipt carries the tick in which its traversal finished. An idle Plow with no award banks no
 * time.</p>
 *
 * <p>States: IDLE at the depot (bidding is an Idle activity); REFILLING at the depot only, for
 * {@code refillSeconds}, before a package that needs more salt than is left; DRIVING a package
 * with an entry guard before every edge; RETURNING on a validated recovery path to the depot
 * after a revocation or refused entry; FAILED on breakdown (movement freezes and a partly driven
 * edge earns no credit); LEFT after leaving the fleet.</p>
 */
public final class PlowMachine {

    /** An accepted award being executed. */
    public record Award(String assignmentId, int planRevision, RoutePackage pkg) {
    }

    /** Callbacks into the Plow agent. */
    public interface Listener {
        /** Null to allow entering the step's edge, else the refusal reason. */
        String entryGuard(Award award, RouteStep step);

        /** The Plow entered an edge (package or return path): sensing happens here. */
        void entered(long edgeId, int tick);

        /** A SERVICE traversal finished; salt has already been decremented. */
        void serviced(Award award, RouteStep step, int tick);

        /** Package finished and the Plow is back at the depot. */
        void finished(Award award, RouteExecution run, int tick);

        /** Entry refused mid-route; the Plow stopped at a node and will return to the depot. */
        void stopped(Award award, RouteExecution run, String reason, int tick);

        /** Breakdown or leaving the fleet; {@code award}/{@code run} are null if nothing was held. */
        void failed(Award award, RouteExecution run, int tick, String code);

        /** Back at the depot after a recovery path. */
        void returned(int tick);

        /** Edge ids of a validated, unblocked path from {@code node} to the depot; null if none. */
        List<Long> returnPath(long node);

        /** Whether the edge is currently blocked (checked before each edge of a return path). */
        boolean blocked(long edgeId);
    }

    private final long plowId;
    private final StreetNetwork network;
    private final double capacityKg;
    private final int refillSeconds;
    private final double travelMps;
    private final double serviceMps;
    private final long depotNode;
    private final Listener listener;

    private final Deque<double[]> slices = new ArrayDeque<>(); // {tick, seconds left}
    private PlowStatus status = PlowStatus.IDLE;
    private double saltKg;
    private Award award;
    private RouteExecution run;
    private RouteExecution returnRun;
    private long node;
    private double refillLeftS;
    private double serviceM;
    private double deadheadM;
    private int returns;
    private int lastTick;
    private double speedFactor = 1.0;

    public PlowMachine(long plowId, StreetNetwork network, double capacityKg, int refillSeconds, double travelMps,
                       double serviceMps, Listener listener) {
        this.plowId = plowId;
        this.network = network;
        this.capacityKg = capacityKg;
        this.refillSeconds = refillSeconds;
        this.travelMps = travelMps;
        this.serviceMps = serviceMps;
        this.depotNode = network.depot().nodeId();
        this.node = depotNode;
        this.listener = listener;
        this.saltKg = capacityKg;
    }

    // ---- inputs ------------------------------------------------------------------------------

    /** One movement phase worth of budget; returns true if the machine has work for it. */
    public boolean tick(int tick, int seconds) {
        lastTick = tick;
        if (!hasWork()) {
            return false;
        }
        slices.addLast(new double[]{tick, seconds});
        return true;
    }

    private boolean hasWork() {
        return switch (status) {
            case FAILED, LEFT -> false;
            case IDLE -> award != null || node != depotNode;
            default -> true;
        };
    }

    /** Starts an accepted award; returns null, or why it cannot start (sent as FAILURE). */
    public String start(Award a) {
        if (status == PlowStatus.FAILED || status == PlowStatus.LEFT) {
            return status == PlowStatus.FAILED ? "plow has failed" : "plow has left the fleet";
        }
        if (award != null || status != PlowStatus.IDLE) {
            return award != null ? "already executing " + award.pkg().packageId() : "not idle (" + status + ")";
        }
        if (node != depotNode) {
            return "not at the depot";
        }
        if (a.pkg().saltRequiredKg() > capacityKg + 1e-9) {
            return "package needs more salt than one load";
        }
        award = a;
        return null;
    }

    /** Scripted breakdown: movement freezes immediately; a partly driven edge gets no credit. */
    public void breakdown(int tick) {
        stop(PlowStatus.FAILED, tick, "BREAKDOWN");
    }

    /**
     * Operator repair of a failed truck: it is towed to the depot (the tow is not on its odometer),
     * refilled and becomes IDLE, ready to bid again. Returns false unless the Plow had failed.
     */
    public boolean repair(int tick) {
        if (status != PlowStatus.FAILED) {
            return false;
        }
        if (run != null) {
            bank(run);
            run = null;
        }
        if (returnRun != null) {
            bank(returnRun);
            returnRun = null;
        }
        slices.clear();
        node = depotNode;
        saltKg = capacityKg;
        status = PlowStatus.IDLE;
        lastTick = tick;
        return true;
    }

    /** Driving and plowing speed as a fraction of the fleet speeds; applies at once, also mid-edge. */
    public void setSpeedFactor(double f) {
        if (f <= 0) {
            throw new IllegalArgumentException("speed factor must be positive");
        }
        speedFactor = f;
        for (RouteExecution r : new RouteExecution[]{run, returnRun}) {
            if (r != null) {
                r.setSpeeds(travelMps * f, serviceMps * f);
            }
        }
    }

    public double speedFactor() {
        return speedFactor;
    }

    /** Leaves the fleet at a tick boundary (FR14); a held package fails with its unfinished work. */
    public void leave(int tick) {
        stop(PlowStatus.LEFT, tick, "LEFT_FLEET");
    }

    private void stop(PlowStatus to, int tick, String code) {
        if (status == PlowStatus.FAILED || status == PlowStatus.LEFT) {
            return;
        }
        Award held = award;
        RouteExecution r = run;
        status = to;
        slices.clear();
        award = null;
        if (r != null) {
            Long at = r.nodeId();
            if (at != null) {
                node = at;
            }
        }
        listener.failed(held, r, tick, code);
    }

    // ---- stepping ---------------------------------------------------------------------------------

    /** Spends the pending budget; returns true if anything changed. */
    public boolean step() {
        boolean changed = false;
        for (int guard = 0; guard < 1000; guard++) {
            PlowStatus before = status;
            boolean moved = switch (status) {
                case IDLE -> idle();
                case REFILLING -> refill();
                case DRIVING -> drive();
                case RETURNING -> goBack();
                default -> {
                    slices.clear();
                    yield false;
                }
            };
            changed |= moved || before != status;
            if (before == status && !moved) {
                break;
            }
        }
        return changed;
    }

    /** True when budget is waiting to be spent (the agent keeps the clock waiting until then). */
    public boolean pending() {
        return !slices.isEmpty() && status != PlowStatus.FAILED && status != PlowStatus.LEFT;
    }

    private boolean idle() {
        if (award != null) {
            if (saltKg + 1e-9 < award.pkg().saltRequiredKg()) {
                status = PlowStatus.REFILLING;
                refillLeftS = refillSeconds;
            } else {
                status = PlowStatus.DRIVING;
                run = new RouteExecution(award.pkg(), network, travelMps * speedFactor, serviceMps * speedFactor);
            }
            return true;
        }
        if (node != depotNode) {
            return beginReturn();
        }
        slices.clear(); // an idle Plow at the depot does not bank movement time
        return false;
    }

    private boolean refill() {
        boolean spent = false;
        while (refillLeftS > 1e-9 && !slices.isEmpty()) {
            double[] s = slices.peekFirst();
            double used = Math.min(s[1], refillLeftS);
            s[1] -= used;
            refillLeftS -= used;
            spent = true;
            if (s[1] <= 1e-9) {
                slices.removeFirst();
            }
        }
        if (refillLeftS > 1e-9) {
            return spent;
        }
        saltKg = capacityKg;
        if (award != null) {
            status = PlowStatus.DRIVING;
            run = new RouteExecution(award.pkg(), network, travelMps * speedFactor, serviceMps * speedFactor);
        } else {
            status = PlowStatus.IDLE;
        }
        return true;
    }

    private boolean drive() {
        Award a = award;
        RouteExecution.Hooks hooks = new RouteExecution.Hooks() {
            @Override
            public String entryGuard(RouteStep step) {
                return listener.entryGuard(a, step);
            }

            @Override
            public void entered(RouteStep step, int tick) {
                listener.entered(step.edgeId(), tick);
            }

            @Override
            public void serviced(RouteStep step, int tick) {
                saltKg = Math.max(0.0, saltKg - network.edge(step.edgeId()).saltKgPerPass());
                listener.serviced(a, step, tick);
            }
        };
        boolean moved = spend(run, hooks);
        int tick = slices.isEmpty() ? lastTick : (int) slices.peekFirst()[0];
        switch (run.outcome()) {
            case FINISHED -> {
                RouteExecution done = run;
                bank(done);
                award = null;
                run = null;
                node = depotNode;
                status = PlowStatus.IDLE;
                listener.finished(a, done, tick);
                return true;
            }
            case STOPPED -> {
                RouteExecution stopped = run;
                bank(stopped);
                node = stopped.nodeId();
                award = null;
                run = null;
                status = PlowStatus.IDLE;
                listener.stopped(a, stopped, stopped.stopReason(), tick);
                return true;
            }
            default -> {
                return moved;
            }
        }
    }

    private boolean beginReturn() {
        List<Long> path = listener.returnPath(node);
        if (path == null) {
            slices.clear(); // stranded: try again next tick (a block may clear)
            return false;
        }
        List<RouteStep> steps = new ArrayList<>();
        String id = "return-" + plowId + "-" + (++returns);
        for (long e : path) {
            steps.add(new RouteStep(id, steps.size(), e, null, StepMode.DEADHEAD));
        }
        double len = path.stream().mapToDouble(e -> network.edge(e).lengthM()).sum();
        returnRun = new RouteExecution(new RoutePackage(id, "recovery", 3, 0, len, steps), network, travelMps * speedFactor,
                serviceMps * speedFactor);
        status = PlowStatus.RETURNING;
        return true;
    }

    private boolean goBack() {
        RouteExecution.Hooks hooks = new RouteExecution.Hooks() {
            @Override
            public String entryGuard(RouteStep step) {
                return listener.blocked(step.edgeId()) ? "edge " + step.edgeId() + " is blocked" : null;
            }

            @Override
            public void entered(RouteStep step, int tick) {
                listener.entered(step.edgeId(), tick);
            }

            @Override
            public void serviced(RouteStep step, int tick) {
            }
        };
        boolean moved = spend(returnRun, hooks);
        int tick = slices.isEmpty() ? lastTick : (int) slices.peekFirst()[0];
        switch (returnRun.outcome()) {
            case FINISHED -> {
                bank(returnRun);
                returnRun = null;
                node = depotNode;
                status = PlowStatus.IDLE;
                listener.returned(tick);
                return true;
            }
            case STOPPED -> {
                bank(returnRun);
                node = returnRun.nodeId();
                returnRun = null;
                status = PlowStatus.IDLE; // next tick: a new path around the block
                slices.clear();
                return true;
            }
            default -> {
                return moved;
            }
        }
    }

    private boolean spend(RouteExecution r, RouteExecution.Hooks hooks) {
        boolean moved = false;
        while (r.outcome() == RouteExecution.Outcome.RUNNING && !slices.isEmpty()) {
            double[] s = slices.peekFirst();
            s[1] = r.advance(s[1], (int) s[0], hooks);
            moved = true;
            if (s[1] <= 1e-9 || r.outcome() == RouteExecution.Outcome.RUNNING) {
                slices.removeFirst();
            }
        }
        return moved;
    }

    private void bank(RouteExecution r) {
        serviceM += r.serviceDoneM();
        deadheadM += r.distanceDoneM() - r.serviceDoneM();
    }

    // ---- read access ------------------------------------------------------------------------------

    public PlowStatus status() {
        return status;
    }

    public double saltKg() {
        return saltKg;
    }

    public double capacityKg() {
        return capacityKg;
    }

    public Award award() {
        return award;
    }

    public RouteExecution run() {
        return run;
    }

    public double refillLeftS() {
        return refillLeftS;
    }

    private RouteExecution moving() {
        return run != null ? run : returnRun;
    }

    /** Node the Plow stands on, or null on an edge. */
    public Long nodeId() {
        RouteExecution r = moving();
        return r != null ? r.nodeId() : Long.valueOf(node);
    }

    public Long edgeId() {
        RouteExecution r = moving();
        return r == null ? null : r.edgeId();
    }

    public double offsetM() {
        RouteExecution r = moving();
        return r == null ? 0 : r.offsetM();
    }

    public boolean atDepot() {
        Long n = nodeId();
        return n != null && n == depotNode;
    }

    /** Odometer, metres plowing (completed runs plus the current one). */
    public double serviceM() {
        RouteExecution r = moving();
        return serviceM + (r == null ? 0 : r.serviceDoneM());
    }

    /** Odometer, metres without plowing. */
    public double deadheadM() {
        RouteExecution r = moving();
        return deadheadM + (r == null ? 0 : r.distanceDoneM() - r.serviceDoneM());
    }
}
