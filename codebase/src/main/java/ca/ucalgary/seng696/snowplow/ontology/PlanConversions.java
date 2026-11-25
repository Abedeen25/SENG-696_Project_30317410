package ca.ucalgary.seng696.snowplow.ontology;

import ca.ucalgary.seng696.snowplow.domain.RoutePackage;
import ca.ucalgary.seng696.snowplow.domain.RouteStep;
import ca.ucalgary.seng696.snowplow.domain.StepMode;

import java.util.ArrayList;
import java.util.List;

/**
 * Maps between immutable domain records and ontology beans at the communication boundary
 * (A2 &sect;12.4: "conversion methods map between these representations").
 */
public final class PlanConversions {

    private PlanConversions() {
    }

    public static PackageInfo toInfo(RoutePackage p) {
        PackageInfo info = new PackageInfo();
        info.setPackageId(p.packageId());
        info.setPriority(p.priority());
        info.setSaltRequiredKg(p.saltRequiredKg());
        info.setDistanceM(p.distanceM());
        List<StepInfo> steps = new ArrayList<>(p.steps().size());
        for (RouteStep s : p.steps()) {
            StepInfo si = new StepInfo();
            si.setSequence(s.sequence());
            si.setEdgeId(s.edgeId());
            si.setDemandId(s.demandId());
            si.setMode(s.mode().name());
            steps.add(si);
        }
        info.setSteps(steps);
        return info;
    }

    public static RoutePackage toDomain(PackageInfo info, String planId) {
        List<RouteStep> steps = new ArrayList<>();
        if (info.getSteps() != null) {
            for (StepInfo s : info.getSteps()) {
                steps.add(new RouteStep(info.getPackageId(), s.getSequence(), s.getEdgeId(), s.getDemandId(),
                        StepMode.valueOf(s.getMode())));
            }
        }
        return new RoutePackage(info.getPackageId(), planId, info.getPriority(), info.getSaltRequiredKg(),
                info.getDistanceM(), List.copyOf(steps));
    }
}
