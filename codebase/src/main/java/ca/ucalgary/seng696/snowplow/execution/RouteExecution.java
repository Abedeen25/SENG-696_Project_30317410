package ca.ucalgary.seng696.snowplow.execution;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayList;
import java.util.List;

/**
 * Physical progress of one Plow through one package (A2 &sect;3.4, UC-P2), free of JADE.
 *
 * <p>Time is spent in whole seconds of tick budget. A step lasts {@code length / speed}
 * (service speed on SERVICE steps, travel speed on DEADHEAD); the part of a step not finished in
 * one tick carries over to the next, so a 90 s step uses one full tick and 30 s of the next.
 * Before entering every edge the {@link Hooks#entryGuard} is asked; a refusal stops the Plow at
 * the node it is on. A SERVICE step counts only when the traversal is complete.</p>
 */
public final class RouteExecution {

    /** Callbacks into the Plow. */
    public interface Hooks {
        /** Null to allow entry, otherwise the reason entry is refused (revision or block). */
        String entryGuard(RouteStep step);

        /** A SERVICE traversal finished within tick {@code tick}. */
        void serviced(RouteStep step, int tick);

        /** The Plow has just entered the step's edge (used for sensing). */
        default void entered(RouteStep step, int tick) {
        }
    }

    public enum Outcome { RUNNING, FINISHED, STOPPED }

    private final RoutePackage pkg;
    private final StreetNetwork network;
    private double travelMps;
    private double serviceMps;
    private int index;
    private boolean onEdge;
    private double elapsedS;
    private double distanceDoneM;
    private double serviceDoneM;
    private int servicedCount;
    private final int serviceTotal;
    private Outcome outcome = Outcome.RUNNING;
    private String stopReason;

    public RouteExecution(RoutePackage pkg, StreetNetwork network, double travelMps, double serviceMps) {
        if (travelMps <= 0 || serviceMps <= 0) {
            throw new IllegalArgumentException("speeds must be positive");
        }
        this.pkg = pkg;
        this.network = network;
        this.travelMps = travelMps;
        this.serviceMps = serviceMps;
        this.serviceTotal = (int) pkg.steps().stream().filter(s -> s.mode() == StepMode.SERVICE).count();
        if (pkg.steps().isEmpty()) {
            outcome = Outcome.FINISHED;
        }
    }

    /**
     * Spends up to {@code seconds} of this tick's budget. Returns the seconds left unused
     * (positive only when the package finished or the Plow stopped).
     */
    public double advance(double seconds, int tick, Hooks hooks) {
        double budget = seconds;
        while (budget > 1e-9 && outcome == Outcome.RUNNING) {
            RouteStep step = pkg.steps().get(index);
            DirectedEdge e = network.edge(step.edgeId());
            if (!onEdge) {
                String refused = hooks.entryGuard(step);
                if (refused != null) {
                    outcome = Outcome.STOPPED;
                    stopReason = refused;
                    break;
                }
                onEdge = true;
                elapsedS = 0;
                hooks.entered(step, tick);
            }
            double duration = duration(step, e);
            double need = duration - elapsedS;
            if (budget + 1e-9 >= need) {
                budget -= need;
                double part = e.lengthM() * (1 - elapsedS / duration);
                distanceDoneM += part;
                if (step.mode() == StepMode.SERVICE) {
                    serviceDoneM += part;
                }
                onEdge = false;
                elapsedS = 0;
                index++;
                if (step.mode() == StepMode.SERVICE) {
                    servicedCount++;
                    hooks.serviced(step, tick);
                }
                if (index >= pkg.steps().size()) {
                    outcome = Outcome.FINISHED;
                }
            } else {
                double part = e.lengthM() * (budget / duration);
                distanceDoneM += part;
                if (step.mode() == StepMode.SERVICE) {
                    serviceDoneM += part;
                }
                elapsedS += budget;
                budget = 0;
            }
        }
        return Math.max(0, budget);
    }

    private double duration(RouteStep step, DirectedEdge e) {
        return e.lengthM() / (step.mode() == StepMode.SERVICE ? serviceMps : travelMps);
    }

    /**
     * Changes the speeds (operator directive SET_SPEED). On an edge, the fraction already driven
     * is kept, so the remaining part of the edge is driven at the new speed.
     */
    public void setSpeeds(double travel, double service) {
        if (travel <= 0 || service <= 0) {
            throw new IllegalArgumentException("speeds must be positive");
        }
        if (onEdge && outcome == Outcome.RUNNING) {
            RouteStep step = pkg.steps().get(index);
            DirectedEdge e = network.edge(step.edgeId());
            double fraction = elapsedS / duration(step, e);
            travelMps = travel;
            serviceMps = service;
            elapsedS = fraction * duration(step, e);
        } else {
            travelMps = travel;
            serviceMps = service;
        }
    }

    public RoutePackage pkg() {
        return pkg;
    }

    public Outcome outcome() {
        return outcome;
    }

    public String stopReason() {
        return stopReason;
    }

    /** Node the Plow stands on, or null while it is on an edge. */
    public Long nodeId() {
        if (onEdge) {
            return null;
        }
        if (index == 0) {
            return pkg.steps().isEmpty() ? null : network.edge(pkg.steps().get(0).edgeId()).fromNodeId();
        }
        return network.edge(pkg.steps().get(index - 1).edgeId()).toNodeId();
    }

    /** Edge the Plow is on, or null at a node. */
    public Long edgeId() {
        return onEdge ? pkg.steps().get(index).edgeId() : null;
    }

    /** Metres travelled along the current edge. */
    public double offsetM() {
        if (!onEdge) {
            return 0;
        }
        RouteStep step = pkg.steps().get(index);
        DirectedEdge e = network.edge(step.edgeId());
        return e.lengthM() * elapsedS / duration(step, e);
    }

    /** Index of the step being driven (or next to be entered), 0-based. */
    public int stepIndex() {
        return index;
    }

    public int stepCount() {
        return pkg.steps().size();
    }

    public int servicedCount() {
        return servicedCount;
    }

    public int serviceTotal() {
        return serviceTotal;
    }

    public double distanceDoneM() {
        return distanceDoneM;
    }

    /** Metres driven on SERVICE steps (plowing); the rest of {@link #distanceDoneM} is deadhead. */
    public double serviceDoneM() {
        return serviceDoneM;
    }

    /** Index of the last fully completed step, or -1. */
    public int lastCompletedStep() {
        return index - 1;
    }

    /** Demand of the SERVICE step currently being driven, or null. */
    public String currentDemandId() {
        return onEdge ? pkg.steps().get(index).demandId() : null;
    }

    /** Demand ids of SERVICE steps not yet completed; a partly driven edge is not credited. */
    public List<String> unfinishedDemandIds() {
        List<String> out = new ArrayList<>();
        for (int i = index; i < pkg.steps().size(); i++) {
            RouteStep s = pkg.steps().get(i);
            if (s.mode() == StepMode.SERVICE) {
                out.add(s.demandId());
            }
        }
        return out;
    }
}
