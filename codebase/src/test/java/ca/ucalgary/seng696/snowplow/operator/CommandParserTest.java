package ca.ucalgary.seng696.snowplow.operator;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Typed commands to each agent become the same directives as the panel's buttons. */
class CommandParserTest {

    private static Directive ok(String agent, String text, Long selected) {
        CommandParser.Result r = CommandParser.parse(agent, text, selected);
        assertNull(r.error(), text + ": " + r.error());
        return r.directive();
    }

    @Test
    void plowCommands() {
        Directive speed = ok("plow-2", "speed 150%", null);
        assertEquals(DirectiveKind.SET_SPEED, speed.kind());
        assertEquals(1.5, speed.amount(), 1e-9);
        assertEquals("plow-2", speed.target());
        assertEquals(0.75, ok("plow-2", "Speed 0.75", null).amount(), 1e-9);
        assertEquals("on", ok("plow-3", "standby on", null).value());
        assertEquals("off", ok("plow-3", "resume", null).value());
        assertEquals(DirectiveKind.REPAIR, ok("plow-1", "repair", null).kind());
        assertEquals(DirectiveKind.BREAKDOWN, ok("plow-1", "breakdown", null).kind());
        assertEquals(DirectiveKind.LEAVE_FLEET, ok("plow-1", "leave", null).kind());
    }

    @Test
    void streetCommandsUseTheSelectedStreetWhenNoEdgeIsGiven() {
        assertEquals(19, ok("orchestrator", "close 19", null).edgeId());
        assertEquals(42, ok("orchestrator", "close", 42L).edgeId());
        assertEquals(DirectiveKind.PRIORITIZE_STREET, ok("orchestrator", "priority e7", null).kind());
        Directive incident = ok("weather", "incident 40 stall", null);
        assertEquals(DirectiveKind.REPORT_INCIDENT, incident.kind());
        assertEquals("STALLED_VEHICLE", incident.category());
        assertEquals("HIGH", incident.severity());
        Directive hide = ok("weather", "hide ice low", 50L);
        assertEquals(DirectiveKind.HIDDEN_HAZARD, hide.kind());
        assertEquals(50, hide.edgeId());
        assertEquals("LOW", hide.severity());
        assertNotNull(CommandParser.parse("orchestrator", "close", null).error(), "no edge and none selected");
    }

    @Test
    void weatherCoordinationPlannerMonitorAndOperator() {
        Directive burst = ok("weather", "burst 3 over 12 ticks", null);
        assertEquals(3.0, burst.amount(), 1e-9);
        assertEquals(12, burst.ticks());
        assertEquals(10, ok("weather", "snow 2", null).ticks(), "default duration");
        assertEquals(0.0, ok("weather", "stop", null).amount(), 1e-9);
        assertEquals(1.5, ok("weather", "rate 150%", null).amount(), 1e-9);
        assertEquals("fixed", ok("orchestrator", "policy fixed", null).value());
        assertEquals(DirectiveKind.REPLAN_NOW, ok("orchestrator", "replan", null).kind());
        assertEquals(3, ok("orchestrator", "interval 3", null).ticks());
        assertEquals(0.6, ok("orchestrator", "threshold 0.6", null).amount(), 1e-9);
        assertEquals("off", ok("planner", "localsearch off", null).value());
        Directive trust = ok("hazard-monitor", "trust plow 0.7", null);
        assertEquals("plow", trust.value());
        assertEquals(0.7, trust.amount(), 1e-9);
        assertEquals(DirectiveKind.ADD_PLOW, ok("operator", "add plow", null).kind());
    }

    @Test
    void wrongInputExplainsWhatTheAgentUnderstands() {
        String e = CommandParser.parse("plow-1", "fly", null).error();
        assertTrue(e.contains("not a command for plow-1") && e.contains("speed"), e);
        assertTrue(CommandParser.parse("orchestrator", "policy greedy", null).error().contains("adaptive or fixed"));
        assertTrue(CommandParser.parse("weather", "incident 4 meteor", null).error().contains("unknown category"));
        assertTrue(CommandParser.parse("plow-1", "speed fast", null).error().contains("not a number"));
        assertNotNull(CommandParser.parse("planner", "", null).error());
    }

    @Test
    void streetNamesAndScheduledTicks() throws Exception {
        ca.ucalgary.seng696.snowplow.domain.StreetNetwork net = ca.ucalgary.seng696.snowplow.io.InputLoader.load(
                java.nio.file.Path.of("data/calgary/beltline-district.json"), java.nio.file.Path.of("data/sample/fleet-6.json"),
                java.nio.file.Path.of("data/calgary/storm-6h.json")).network();
        StreetNames names = new StreetNames(net);

        Directive close = CommandParser.parse("orchestrator", "close 17 Ave at 8 St", null, names).directive();
        assertNotNull(close);
        var e = net.edge(close.edgeId());
        assertEquals("17 Avenue SW", net.street(e.edgeId()).name());
        assertTrue(names.resolve(java.util.List.of("17", "ave", "at", "8", "st")).description().contains("8 Street SW →"),
                "the block that starts at 8 St");

        Directive between = CommandParser.parse("weather", "incident 8 street between 13 avenue and 12 avenue stall high",
                null, names).directive();
        assertNotNull(between);
        var b = net.edge(between.edgeId());
        assertEquals("8 Street SW", net.street(b.edgeId()).name());
        assertEquals("STALLED_VEHICLE", between.category());
        assertEquals("HIGH", between.severity());

        assertNotNull(CommandParser.parse("orchestrator", "close macleod at 12 ave", null, names).directive(),
                "a unique first word is enough");
        assertTrue(CommandParser.parse("orchestrator", "close 99 ave at 8 st", null, names).error().contains("no street"));
        assertTrue(CommandParser.parse("orchestrator", "close 17 ave at 30 st", null, names).error().contains("does not meet")
                || CommandParser.parse("orchestrator", "close 17 ave at 30 st", null, names).error().contains("cross street"));

        Directive later = CommandParser.parse("plow-2", "@150 speed 50%", null, names).directive();
        assertEquals(150, later.tick());
        assertEquals(0.5, later.amount(), 1e-9);
        assertEquals(200, CommandParser.parse("weather", "at tick 200 stop", null, names).directive().tick());
        assertEquals(-1, CommandParser.parse("weather", "stop", null, names).directive().tick(), "default: the next tick");
    }
}
