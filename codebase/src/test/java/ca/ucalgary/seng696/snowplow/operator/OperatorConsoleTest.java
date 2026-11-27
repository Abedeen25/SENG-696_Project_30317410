package ca.ucalgary.seng696.snowplow.operator;

import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The operator queue: next-tick delivery, ordering, outcomes, scripts and closing. */
class OperatorConsoleTest {

    @Test
    void interactiveDirectivesAreDueAtTheNextTickInSubmissionOrder() {
        AtomicInteger tick = new AtomicInteger(-1);
        OperatorConsole c = new OperatorConsole(tick::get);
        Directive a = c.submit(Directive.of(DirectiveKind.CLOSE_STREET).edge(7));
        assertEquals(0, a.tick(), "before the first tick: delivered at tick 0");
        tick.set(41);
        Directive b = c.submit(Directive.of(DirectiveKind.BREAKDOWN).plow(2));
        Directive add = c.submit(Directive.of(DirectiveKind.ADD_PLOW));
        assertEquals(42, b.tick());
        assertEquals("dir-002", b.directiveId());
        assertEquals("plow-2", b.target());
        assertEquals("platform", add.target());

        assertTrue(c.hasDue(0, d -> true));
        assertEquals(List.of(a), c.takeDue(0, d -> true));
        assertTrue(c.takeDue(41, d -> true).isEmpty());
        // platform actions are taken separately from the Operator agent's directives
        assertEquals(List.of(add), c.takeDue(42, d -> d.kind().target() == DirectiveKind.Target.PLATFORM));
        assertEquals(List.of(b), c.takeDue(42, d -> true));
        assertTrue(c.takeDue(42, d -> true).isEmpty(), "taken once");

        c.complete(b, OperatorConsole.Status.APPLIED, "broke down", 42);
        c.complete(a, OperatorConsole.Status.REFUSED, "no edge 7", 0);
        assertEquals(1, c.count(OperatorConsole.Status.APPLIED));
        assertEquals(1, c.count(OperatorConsole.Status.REFUSED));
    }

    @Test
    void aLateDirectiveIsDeliveredAtTheTickThatTakesIt() {
        OperatorConsole c = new OperatorConsole(() -> 9);
        c.submit(Directive.of(DirectiveKind.REPLAN_NOW)); // due at 10
        List<Directive> due = c.takeDue(12, d -> true);
        assertEquals(12, due.get(0).tick(), "recorded with the tick it was actually delivered");
    }

    @Test
    void scriptsRoundTripAndClosingRejectsNewInput(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        OperatorConsole c = new OperatorConsole(() -> -1);
        int n = c.load(Path.of("data/test/operator-directives.json"));
        assertTrue(n >= 20);
        for (int t = 0; t < 200; t++) {
            for (Directive d : c.takeDue(t, x -> true)) {
                c.complete(d, OperatorConsole.Status.APPLIED, "ok", t);
            }
        }
        Path saved = dir.resolve("operator-script.json");
        c.save(saved);
        OperatorConsole again = new OperatorConsole(() -> -1);
        assertEquals(n, again.load(saved));
        List<Directive> first = c.entries().stream().map(OperatorConsole.Entry::directive).toList();
        List<Directive> second = again.entries().stream().map(OperatorConsole.Entry::directive).toList();
        assertEquals(first, second, "same directives at the same ticks");
        assertTrue(Files.readString(saved).contains("\"note\""));

        again.close();
        assertNull(again.submit(Directive.of(DirectiveKind.REPLAN_NOW)));
        assertEquals(n, again.count(OperatorConsole.Status.FAILED), "queued directives are not delivered after the run");
    }
}
