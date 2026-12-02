package ca.ucalgary.seng696.snowplow.operator;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.IntSupplier;
import java.util.function.Predicate;

/**
 * Queue between the human operator (GUI or script) and the Operator agent. A directive submitted
 * during tick t is delivered at the start of tick t+1; the Operator agent takes it in the
 * OPERATOR phase and sends it as a FIPA-REQUEST to the agent that owns the decision. The outcome
 * (INFORM or REFUSE from that agent) comes back here for the GUI.
 *
 * <p>Every delivered directive is kept with its tick, so a run can be saved as an operator
 * script ({@code operator-script.json}) and replayed exactly with {@code --operator FILE}.</p>
 */
public final class OperatorConsole {

    public enum Status { QUEUED, SENT, APPLIED, REFUSED, FAILED, CANCELLED }

    /** A directive and what became of it. */
    public record Entry(Directive directive, Status status, Integer resultTick, String result) {
    }

    private final List<Entry> entries = new ArrayList<>();
    private final List<Runnable> listeners = new CopyOnWriteArrayList<>();
    private final IntSupplier currentTick;
    private int nextId = 1;
    private boolean closed;

    /** @param currentTick the clock's current tick (-1 before the first tick) */
    public OperatorConsole(IntSupplier currentTick) {
        this.currentTick = currentTick;
    }

    /**
     * Queues a directive for the start of the next tick (or for its own tick when it has one,
     * as in a script). Returns the numbered directive, or null once the run is over.
     */
    public Directive submit(Directive draft) {
        Directive d;
        synchronized (this) {
            if (closed) {
                return null;
            }
            int tick = draft.tick() >= 0 ? draft.tick() : Math.max(0, currentTick.getAsInt() + 1);
            d = draft.at(tick).numbered(nextId++);
            entries.add(new Entry(d, Status.QUEUED, null, "waiting for tick " + tick));
        }
        fire();
        return d;
    }

    /** Whether some queued directive is due at {@code tick} (the clock then runs the OPERATOR phase). */
    public synchronized boolean hasDue(int tick, Predicate<Directive> which) {
        return entries.stream().anyMatch(e -> e.status() == Status.QUEUED && e.directive().tick() <= tick
                && which.test(e.directive()));
    }

    /** Takes the queued directives due at {@code tick} (in submission order) and marks them SENT. */
    public List<Directive> takeDue(int tick, Predicate<Directive> which) {
        List<Directive> due = new ArrayList<>();
        synchronized (this) {
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (e.status() == Status.QUEUED && e.directive().tick() <= tick && which.test(e.directive())) {
                    Directive d = e.directive().tick() == tick ? e.directive() : e.directive().at(tick);
                    entries.set(i, new Entry(d, Status.SENT, tick, "sent to " + d.target()));
                    due.add(d);
                }
            }
        }
        if (!due.isEmpty()) {
            fire();
        }
        return due;
    }

    /** Records the addressee's answer. {@code updated} may carry details filled in on delivery (a new plow id). */
    public void complete(Directive updated, Status status, String result, int tick) {
        synchronized (this) {
            for (int i = 0; i < entries.size(); i++) {
                if (entries.get(i).directive().id() == updated.id()) {
                    entries.set(i, new Entry(updated, status, tick, result));
                }
            }
        }
        fire();
    }

    /** Withdraws a directive that has not been delivered yet. Returns false if it already was. */
    public boolean cancel(int id) {
        boolean done = false;
        synchronized (this) {
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (e.directive().id() == id && e.status() == Status.QUEUED) {
                    entries.set(i, new Entry(e.directive(), Status.CANCELLED, null, "cancelled before delivery"));
                    done = true;
                }
            }
        }
        if (done) {
            fire();
        }
        return done;
    }

    /** The run is over: directives still queued are never delivered. */
    public void close() {
        synchronized (this) {
            closed = true;
            for (int i = 0; i < entries.size(); i++) {
                Entry e = entries.get(i);
                if (e.status() == Status.QUEUED) {
                    entries.set(i, new Entry(e.directive(), Status.FAILED, null, "not delivered: the run ended"));
                }
            }
        }
        fire();
    }

    public synchronized boolean isClosed() {
        return closed;
    }

    public synchronized List<Entry> entries() {
        return List.copyOf(entries);
    }

    public synchronized long count(Status s) {
        return entries.stream().filter(e -> e.status() == s).count();
    }

    public void addListener(Runnable l) {
        listeners.add(l);
    }

    private void fire() {
        listeners.forEach(Runnable::run);
    }

    // ---- operator scripts ---------------------------------------------------------------------

    /** Queues every directive of a script file (each at its own tick). Returns how many. */
    public int load(Path file) throws IOException {
        JsonObject root = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
        int n = 0;
        for (JsonElement el : root.getAsJsonArray("directives")) {
            JsonObject o = el.getAsJsonObject();
            Directive d = Directive.of(DirectiveKind.valueOf(o.get("kind").getAsString()))
                    .at(o.get("tick").getAsInt())
                    .edge(o.has("edgeId") ? o.get("edgeId").getAsLong() : 0)
                    .plow(o.has("plowId") ? o.get("plowId").getAsLong() : 0)
                    .amount(o.has("amount") ? o.get("amount").getAsDouble() : 0)
                    .ticks(o.has("ticks") ? o.get("ticks").getAsInt() : 0)
                    .value(o.has("value") ? o.get("value").getAsString() : "")
                    .hazard(o.has("category") ? o.get("category").getAsString() : "",
                            o.has("severity") ? o.get("severity").getAsString() : "");
            if (d.tick() < 0) {
                throw new IOException("directive " + (n + 1) + " in " + file + " has a negative tick");
            }
            submit(d);
            n++;
        }
        return n;
    }

    /** Writes the delivered directives as a script that replays this run's operator input. */
    public void save(Path file) throws IOException {
        JsonArray list = new JsonArray();
        for (Entry e : entries()) {
            if (e.status() == Status.QUEUED || e.resultTick() == null) {
                continue;
            }
            Directive d = e.directive();
            JsonObject o = new JsonObject();
            o.addProperty("tick", d.tick());
            o.addProperty("kind", d.kind().name());
            if (d.edgeId() != 0) {
                o.addProperty("edgeId", d.edgeId());
            }
            if (d.plowId() != 0 && d.kind() != DirectiveKind.ADD_PLOW) {
                o.addProperty("plowId", d.plowId());
            }
            if (d.amount() != 0) {
                o.addProperty("amount", d.amount());
            }
            if (d.ticks() != 0) {
                o.addProperty("ticks", d.ticks());
            }
            if (!d.value().isEmpty()) {
                o.addProperty("value", d.value());
            }
            if (!d.category().isEmpty()) {
                o.addProperty("category", d.category());
                o.addProperty("severity", d.severity());
            }
            o.addProperty("note", d.describe() + " → " + e.status().name().toLowerCase() + ": " + e.result());
            list.add(o);
        }
        JsonObject root = new JsonObject();
        root.addProperty("formatVersion", 1);
        root.add("directives", list);
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        Files.createDirectories(file.toAbsolutePath().getParent());
        Files.writeString(file, gson.toJson(root) + "\n", StandardCharsets.UTF_8);
    }
}
