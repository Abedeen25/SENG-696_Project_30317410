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

    @Test
    void queuedDirectivesCanBeCancelledAndAppliedOnesUndone() {
        OperatorConsole c = new OperatorConsole(() -> 9);
        Directive close = c.submit(Directive.of(DirectiveKind.CLOSE_STREET).edge(7));
        Directive slow = c.submit(Directive.of(DirectiveKind.SET_SPEED).plow(2).amount(0.5));
        Directive slower = c.submit(Directive.of(DirectiveKind.SET_SPEED).plow(2).amount(0.3));
        Directive burst = c.submit(Directive.of(DirectiveKind.SNOW_BURST).amount(2).ticks(5));
        Directive later = c.submit(Directive.of(DirectiveKind.REPLAN_NOW).at(50));

        assertTrue(c.cancel(later.id()));
        assertTrue(!c.cancel(later.id()), "only once");
        for (Directive d : c.takeDue(10, x -> true)) {
            c.complete(d, OperatorConsole.Status.APPLIED, "ok", 10);
        }
        assertTrue(!c.cancel(close.id()), "delivered directives cannot be cancelled");
        assertEquals(OperatorConsole.Status.CANCELLED, c.entries().get(4).status());
        assertTrue(c.takeDue(60, x -> true).isEmpty(), "a cancelled directive is never delivered");

        java.util.Map<String, Double> defaults = java.util.Map.of("speed", 1.0);
        java.util.List<OperatorConsole.Entry> h = c.entries();
        Undo.Plan reopen = Undo.of(h.get(0), h, defaults);
        assertEquals(DirectiveKind.REOPEN_STREET, reopen.inverse().kind());
        assertEquals(7, reopen.inverse().edgeId());
        assertEquals(1.0, Undo.of(h.get(1), h, defaults).inverse().amount(), 1e-9, "first speed change: back to default");
        assertEquals(0.5, Undo.of(h.get(2), h, defaults).inverse().amount(), 1e-9, "second: back to the previous value");
        assertEquals(2, Undo.of(h.get(2), h, defaults).inverse().plowId());
        assertTrue(!Undo.of(h.get(3), h, defaults).possible(), "fallen snow cannot be undone");
        assertTrue(Undo.of(h.get(3), h, defaults).reason().contains("snowfall rate"));
        assertTrue(!Undo.of(h.get(4), h, defaults).possible(), "a cancelled directive has nothing to undo");
    }
}
