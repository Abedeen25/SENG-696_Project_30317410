package ca.ucalgary.seng696.snowplow.validation;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.ServiceDemand;
import ca.ucalgary.seng696.snowplow.domain.StepMode;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;
import ca.ucalgary.seng696.snowplow.environment.WorldSnapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Independent re-check of a candidate plan (A2 &sect;5.2, &sect;12.1). It shares no code with the
 * builder and never repairs its output; it only recomputes and reports.
 *
 * <p>Checks: every plannable demand is serviced exactly once or explicitly deferred because its
 * edge is blocked; no unknown, reserved or duplicate demand; each package is non-empty, has a
 * contiguous step sequence, starts and ends at the depot, is continuous along edge directions,
 * avoids blocked edges, services only demand of its own class on the matching edge, and needs
 * at most one salt load; declared salt and distance match the recomputed values.</p>
 */
public final class IndependentPlanValidator {

    private static final double TOLERANCE = 1e-6;

    private final StreetNetwork network;

    public IndependentPlanValidator(StreetNetwork network) {
        this.network = network;
    }

    public ValidationReport validate(WorldSnapshot snapshot, List<RoutePackage> packages, List<String> deferredDemandIds) {
        List<String> v = new ArrayList<>();
        Map<String, ServiceDemand> plannable = new HashMap<>();
        for (ServiceDemand d : snapshot.outstandingDemands()) {
            if (!snapshot.reservedDemandIds().contains(d.demandId())) {
                plannable.put(d.demandId(), d);
            }
        }
        Set<Long> blocked = snapshot.blockedEdgeIds();
        long depot = network.depot().nodeId();

        // Deferred demand must be plannable and sit on a blocked edge.
        Set<String> deferred = new HashSet<>();
        for (String id : deferredDemandIds) {
            ServiceDemand d = plannable.get(id);
            if (d == null) {
                v.add("deferred demand " + id + " is not plannable in " + snapshot.snapshotId());
            } else if (!blocked.contains(d.edgeId())) {
                v.add("deferred demand " + id + " is on unblocked edge " + d.edgeId());
            } else if (!deferred.add(id)) {
                v.add("demand " + id + " deferred twice");
            }
        }

        Set<String> serviced = new HashSet<>();
        Set<String> packageIds = new HashSet<>();
        for (RoutePackage p : packages) {
            String pid = p.packageId();
            if (!packageIds.add(pid)) {
                v.add("duplicate package id " + pid);
            }
            List<RouteStep> steps = p.steps();
            if (steps.isEmpty()) {
                v.add(pid + ": no steps");
                continue;
            }
            long position = depot;
            double salt = 0.0;
            double distance = 0.0;
            int serviceSteps = 0;
            for (int i = 0; i < steps.size(); i++) {
                RouteStep s = steps.get(i);
                String at = pid + " step " + i;
                if (!pid.equals(s.packageId())) {
                    v.add(at + ": belongs to package " + s.packageId());
                }
                if (s.sequence() != i) {
                    v.add(at + ": sequence " + s.sequence() + " is not contiguous from 0");
                }
                DirectedEdge e = network.edge(s.edgeId());
                if (e == null) {
                    v.add(at + ": unknown edge " + s.edgeId());
                    continue;
                }
                if (e.fromNodeId() != position) {
                    v.add(at + ": edge " + e.edgeId() + " starts at node " + e.fromNodeId()
                            + " but the route is at node " + position + " (discontinuous or wrong direction)");
                }
                if (blocked.contains(e.edgeId())) {
                    v.add(at + ": uses blocked edge " + e.edgeId());
                }
                position = e.toNodeId();
                distance += e.lengthM();

                boolean hasDemand = s.demandId() != null;
                if (hasDemand != (s.mode() == StepMode.SERVICE)) {
                    v.add(at + ": mode " + s.mode() + (hasDemand ? " with" : " without") + " a demand");
                }
                if (s.mode() == StepMode.SERVICE && hasDemand) {
                    serviceSteps++;
                    ServiceDemand d = plannable.get(s.demandId());
                    if (d == null) {
                        v.add(at + ": demand " + s.demandId() + " is unknown, reserved or already complete");
                    } else {
                        if (d.edgeId() != e.edgeId()) {
                            v.add(at + ": demand " + d.demandId() + " belongs to edge " + d.edgeId()
                                    + ", not " + e.edgeId());
                        }
                        if (d.effectivePriority() != p.priority()) {
                            v.add(at + ": class-" + d.effectivePriority() + " demand in a class-" + p.priority()
                                    + " package");
                        }
                        if (deferred.contains(d.demandId())) {
                            v.add(at + ": demand " + d.demandId() + " is both deferred and serviced");
                        }
                    }
                    if (!serviced.add(s.demandId())) {
                        v.add(at + ": demand " + s.demandId() + " serviced more than once");
                    }
                    salt += e.saltKgPerPass();
                }
            }
            if (serviceSteps == 0) {
                v.add(pid + ": no service step");
            }
            if (position != depot) {
                v.add(pid + ": ends at node " + position + ", not at the depot " + depot);
            }
            if (salt > snapshot.capacityKg() + TOLERANCE) {
                v.add(pid + ": needs " + salt + " kg, more than one load (" + snapshot.capacityKg() + " kg)");
            }
            if (Math.abs(salt - p.saltRequiredKg()) > TOLERANCE) {
                v.add(pid + ": declares " + p.saltRequiredKg() + " kg salt, recomputed " + salt);
            }
            if (Math.abs(distance - p.distanceM()) > TOLERANCE) {
                v.add(pid + ": declares " + p.distanceM() + " m, recomputed " + distance);
            }
        }

        Set<String> missing = new LinkedHashSet<>(plannable.keySet());
        missing.removeAll(serviced);
        missing.removeAll(deferred);
        if (!missing.isEmpty()) {
            v.add(missing.size() + " plannable demand(s) neither serviced nor deferred: "
                    + missing.stream().sorted().limit(10).toList() + (missing.size() > 10 ? " ..." : ""));
        }
        return v.isEmpty() ? ValidationReport.pass() : ValidationReport.fail(v);
    }
}
