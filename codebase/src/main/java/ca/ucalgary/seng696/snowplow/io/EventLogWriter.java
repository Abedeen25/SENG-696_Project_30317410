package ca.ucalgary.seng696.snowplow.io;

import ca.ucalgary.seng696.snowplow.monitoring.ActivityEvent;
import ca.ucalgary.seng696.snowplow.monitoring.ActivitySink;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Append-only CSV projection of the activity stream (A2 &sect;10.4 LogRecord, FR13).
 * Fields are RFC-4180 escaped.
 */
public final class EventLogWriter implements ActivitySink {

    private static final String HEADER =
            "runId,logSequence,tick,wallTime,recordType,agent,counterpart,performative,protocol,conversationId,platform,summary,detail";

    private final BufferedWriter out;

    public EventLogWriter(Path file) throws IOException {
        Files.createDirectories(file.getParent());
        out = Files.newBufferedWriter(file, StandardCharsets.UTF_8);
        out.write(HEADER);
        out.newLine();
    }

    @Override
    public synchronized void accept(ActivityEvent e) {
        try {
            out.write(String.join(",",
                    esc(e.runId()), Long.toString(e.logSequence()), Integer.toString(e.tick()),
                    esc(e.wallTime().toString()), e.type().name(), esc(e.agent()), esc(e.counterpart()),
                    esc(e.performative()), esc(e.protocol()), esc(e.conversationId()),
                    Boolean.toString(e.platform()), esc(e.summary()), esc(e.detail())));
            out.newLine();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }

    static String esc(String s) {
        if (s == null) {
            return "";
        }
        if (s.contains(",") || s.contains("\"") || s.contains("\n") || s.contains("\r")) {
            return '"' + s.replace("\"", "\"\"") + '"';
        }
        return s;
    }

    @Override
    public synchronized void close() {
        try {
            out.close();
        } catch (IOException ex) {
            throw new UncheckedIOException(ex);
        }
    }
}
