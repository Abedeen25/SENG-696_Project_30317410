package ca.ucalgary.seng696.snowplow.io;

import java.util.List;

/** Test access to the replay's RFC-4180 parser. */
public final class LogReplayBridge {

    private LogReplayBridge() {
    }

    public static List<List<String>> parse(String text) {
        return LogReplay.parseCsv(text);
    }
}
