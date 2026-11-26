package ca.ucalgary.seng696.snowplow.behaviours;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.PlowStatus;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.execution.RouteExecution;
import jade.core.Agent;
import jade.core.behaviours.Behaviour;
import jade.core.behaviours.FSMBehaviour;
import jade.core.behaviours.SimpleBehaviour;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

/**
 * Plow execution state machine (A2 Figure 13): Idle, Refilling, Driving, Failed, advanced by
 * clock ticks with at most one tick (60 s) of movement/refill budget per tick and residual edge
 * time carried across ticks (A2 &sect;3.4).
 *
 * <p>Each tick grants one budget slice tagged with its tick number; states consume slices, so a
 * burst of ticks delivered together is still spent one tick at a time and every receipt carries
 * the tick in which the traversal finished. An Idle Plow without an award does not bank budget.
 * State behaviours block when they have nothing to do; {@link #wake()} restarts the current one.</p>
 *
 * <p>Transitions: Idle → Driving on an award with enough salt, Idle → Refilling when the award
 * needs more salt than is left (refill only at the depot, where idle Plows stand), Refilling →
 * Driving when full, Driving → Idle back at the depot or when entry is refused, any → Failed on
 * breakdown.</p>
 */
public class PlowExecutionFSM extends FSMBehaviour {

    public static final String IDLE = "Idle";
    public static final String DRIVING = "Driving";
    public static final String REFILLING = "Refilling";
    public static final String FAILED = "Failed";

    private static final int TO_IDLE = 0;
    private static final int TO_DRIVING = 1;
    private static final int TO_REFILLING = 2;
    private static final int TO_FAILED = 3;
    private static final int STAY = -1;

    /** An accepted award being executed. */
    public record Award(String assignmentId, int planRevision, RoutePackage pkg) {
    }

    /** Callbacks into the Plow agent. */
    public interface Listener {
        /** Null to allow entering the step's edge, else the refusal reason. */
        String entryGuard(Award award, RouteStep step);

        /** A SERVICE traversal finished; salt has already been decremented. */
        void serviced(Award award, RouteStep step, int tick);

        /** Package finished and the Plow is back at the depot. */
        void finished(Award award, RouteExecution run, int tick);

        /** Entry refused mid-route; the Plow stopped at a node. */
        void stopped(Award award, RouteExecution run, String reason, int tick);

        /** Breakdown; {@code award}/{@code run} are null if nothing was held. */
        void failed(Award award, RouteExecution run, int tick);

        /** Position, salt or status changed. */
        void changed();
    }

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
    private double refillLeftS;
    private boolean broken;
    private int breakdownTick;
    private int lastTick;

    public PlowExecutionFSM(Agent plow, StreetNetwork network, double capacityKg, int refillSeconds,
                            double travelMps, double serviceMps, Listener listener) {
        super(plow);
        this.network = network;
        this.capacityKg = capacityKg;
        this.refillSeconds = refillSeconds;
        this.travelMps = travelMps;
        this.serviceMps = serviceMps;
        this.depotNode = network.depot().nodeId();
        this.listener = listener;
        this.saltKg = capacityKg;

        registerFirstState(new Idle(), IDLE);
        registerState(new Refilling(), REFILLING);
        registerState(new Driving(), DRIVING);
        registerLastState(new Failed(), FAILED);
        String[] all = {IDLE, REFILLING, DRIVING, FAILED};
        for (String from : new String[]{IDLE, REFILLING, DRIVING}) {
            registerTransition(from, IDLE, TO_IDLE, new String[]{IDLE});
            registerTransition(from, DRIVING, TO_DRIVING, new String[]{DRIVING});
            registerTransition(from, REFILLING, TO_REFILLING, new String[]{REFILLING});
            registerTransition(from, FAILED, TO_FAILED, all);
        }
    }

    // ---- inputs (all called on the Plow's own thread) ------------------------------------

    /** One clock tick worth of budget. */
    public void tick(int tick, int seconds) {
        lastTick = tick;
        if (status == PlowStatus.FAILED || (status == PlowStatus.IDLE && award == null)) {
            return;
        }
        slices.addLast(new double[]{tick, seconds});
        wake();
    }

    /** Starts an accepted award; returns null, or why it cannot start. */
    public String start(Award a) {
        if (status == PlowStatus.FAILED || broken) {
            return "plow has failed";
        }
        if (award != null) {
            return "already executing " + award.pkg().packageId();
        }
        if (a.pkg().saltRequiredKg() > capacityKg + 1e-9) {
            return "package needs more salt than one load";
        }
        award = a;
        wake();
        return null;
    }

    /** Scripted breakdown: movement freezes immediately; partial edges get no credit. */
    public void breakdown(int tick) {
        if (!broken) {
            broken = true;
            breakdownTick = tick;
            wake();
        }
    }

    private void wake() {
        Behaviour current = getCurrent();
        if (current != null) {
            current.restart();
        } else {
            restart();
        }
    }

    // ---- read access for the owning Plow ---------------------------------------------------

    public PlowStatus status() {
        return status;
    }

    public double saltKg() {
        return saltKg;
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

    /** Node the Plow stands on, or null on an edge. */
    public Long nodeId() {
        if (run != null) {
            return run.nodeId();
        }
        return stoppedAt != null ? stoppedAt : depotNode;
    }

    public Long edgeId() {
        return run == null ? null : run.edgeId();
    }

    public double offsetM() {
        return run == null ? 0 : run.offsetM();
    }

    private Long stoppedAt;

    // ---- states ------------------------------------------------------------------------------

    /** A state that returns an exit code, or STAY and waits for the next wake-up. */
    private abstract class State extends SimpleBehaviour {
        private int exit = STAY;

        @Override
        public void onStart() {
            exit = STAY;
            enter();
        }

        void enter() {
        }

        abstract int step();

        @Override
        public final void action() {
            if (broken && status != PlowStatus.FAILED) {
                exit = TO_FAILED;
                return;
            }
            exit = step();
            if (exit == STAY) {
                block();
            }
        }

        @Override
        public final boolean done() {
            return exit != STAY;
        }

        @Override
        public final int onEnd() {
            return exit;
        }
    }

    private final class Idle extends State {
        @Override
        void enter() {
            status = PlowStatus.IDLE;
            slices.clear(); // an idle Plow does not bank movement time
            listener.changed();
        }

        @Override
        int step() {
            if (award == null) {
                return STAY;
            }
            if (stoppedAt != null && stoppedAt != depotNode) {
                return STAY; // TODO(A2 §4.2): validated recovery path back to the depot
            }
            return saltKg + 1e-9 < award.pkg().saltRequiredKg() ? TO_REFILLING : TO_DRIVING;
        }
    }

    private final class Refilling extends State {
        @Override
        void enter() {
            status = PlowStatus.REFILLING;
            refillLeftS = refillSeconds;
            listener.changed();
        }

        @Override
        int step() {
            while (refillLeftS > 1e-9 && !slices.isEmpty()) {
                double[] s = slices.peekFirst();
                double used = Math.min(s[1], refillLeftS);
                s[1] -= used;
                refillLeftS -= used;
                if (s[1] <= 1e-9) {
                    slices.removeFirst();
                }
            }
            if (refillLeftS > 1e-9) {
                listener.changed();
                return STAY;
            }
            saltKg = capacityKg;
            return award != null ? TO_DRIVING : TO_IDLE;
        }
    }

    private final class Driving extends State {
        @Override
        void enter() {
            status = PlowStatus.DRIVING;
            stoppedAt = null;
            if (run == null) {
                run = new RouteExecution(award.pkg(), network, travelMps, serviceMps);
            }
            listener.changed();
        }

        @Override
        int step() {
            Award a = award;
            RouteExecution.Hooks hooks = new RouteExecution.Hooks() {
                @Override
                public String entryGuard(RouteStep step) {
                    return listener.entryGuard(a, step);
                }

                @Override
                public void serviced(RouteStep step, int tick) {
                    DirectedEdge e = network.edge(step.edgeId());
                    saltKg = Math.max(0.0, saltKg - e.saltKgPerPass());
                    listener.serviced(a, step, tick);
                }
            };
            boolean moved = false;
            while (run.outcome() == RouteExecution.Outcome.RUNNING && !slices.isEmpty()) {
                double[] s = slices.peekFirst();
                s[1] = run.advance(s[1], (int) s[0], hooks);
                moved = true;
                if (s[1] <= 1e-9 || run.outcome() == RouteExecution.Outcome.RUNNING) {
                    slices.removeFirst();
                }
            }
            if (moved) {
                listener.changed();
            }
            int tick = slices.isEmpty() ? lastTick : (int) slices.peekFirst()[0];
            switch (run.outcome()) {
                case FINISHED -> {
                    RouteExecution done = run;
                    award = null;
                    run = null;
                    listener.finished(a, done, tick);
                    return TO_IDLE;
                }
                case STOPPED -> {
                    RouteExecution stopped = run;
                    stoppedAt = stopped.nodeId();
                    award = null;
                    run = null;
                    listener.stopped(a, stopped, stopped.stopReason(), tick);
                    return TO_IDLE;
                }
                default -> {
                    return STAY;
                }
            }
        }
    }

    private final class Failed extends State {
        @Override
        void enter() {
            status = PlowStatus.FAILED;
            slices.clear();
            if (run != null && run.edgeId() == null) {
                stoppedAt = run.nodeId();
            }
            listener.changed();
            listener.failed(award, run, breakdownTick);
        }

        @Override
        int step() {
            return TO_FAILED; // terminal: the FSM ends here
        }
    }

    /** Unfinished demand ids of the held package (empty when idle). */
    public List<String> unfinished() {
        return run == null ? (award == null ? List.of() : new RouteExecution(award.pkg(), network, travelMps,
                serviceMps).unfinishedDemandIds()) : run.unfinishedDemandIds();
    }
}
