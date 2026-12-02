package ca.ucalgary.seng696.snowplow.operator;

import ca.ucalgary.seng696.snowplow.domain.DirectedEdge;
import ca.ucalgary.seng696.snowplow.domain.StreetNetwork;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

/**
 * Finds a street segment from words, for typed commands: "17 Ave at 8 St" (the block of
 * 17 Avenue that starts at 8 Street) or "8 St between 13 Ave and 12 Ave". Matching ignores case,
 * the quadrant (SW, SE, …) and the usual abbreviations (Ave/Avenue, St/Street, Tr/Trail), and a
 * name may be shortened to its first word when that is unique ("macleod").
 */
public final class StreetNames {

    /** A resolved segment and how many words of the command it used. */
    public record Match(long edgeId, int consumed, String description) {
    }

    private final StreetNetwork network;
    private final Map<String, String> byKey = new LinkedHashMap<>();       // normalised key → name
    private final Map<Long, Set<String>> namesAtNode = new HashMap<>();

    public StreetNames(StreetNetwork network) {
        this.network = network;
        for (DirectedEdge e : network.edges().values()) {
            String name = network.street(e.edgeId()).name();
            if (name == null) {
                continue;
            }
            byKey.putIfAbsent(key(name), name);
            namesAtNode.computeIfAbsent(e.fromNodeId(), k -> new TreeSet<>()).add(name);
            namesAtNode.computeIfAbsent(e.toNodeId(), k -> new TreeSet<>()).add(name);
        }
    }

    /** "17 Avenue SW" → "17 ave"; "Macleod Trail SE" → "macleod tr". */
    static String key(String text) {
        List<String> out = new ArrayList<>();
        for (String w : text.toLowerCase(Locale.ROOT).replace(",", " ").split("\\s+")) {
            switch (w) {
                case "", "sw", "se", "nw", "ne", "s", "n", "e", "w" -> {
                }
                case "avenue", "av", "ave" -> out.add("ave");
                case "street", "st", "str" -> out.add("st");
                case "trail", "tr", "trl" -> out.add("tr");
                case "drive", "dr" -> out.add("dr");
                case "road", "rd" -> out.add("rd");
                default -> out.add(w.matches("\\d+(st|nd|rd|th)") ? w.replaceAll("\\D", "") : w); // "17th" → "17"
            }
        }
        return String.join(" ", out);
    }

    /** The street whose key is {@code words}, or whose key starts with it when that is unique. */
    private String street(List<String> words) {
        String k = key(String.join(" ", words));
        if (k.isEmpty()) {
            return null;
        }
        if (byKey.containsKey(k)) {
            return byKey.get(k);
        }
        List<String> prefix = byKey.keySet().stream().filter(x -> x.startsWith(k + " ")).toList();
        return prefix.size() == 1 ? byKey.get(prefix.get(0)) : null;
    }

    /**
     * Reads "STREET at CROSS" or "STREET between CROSS and CROSS" from the start of
     * {@code words}. Returns null when the words do not have that shape (the caller then uses an
     * edge id or the selected street); throws with an explanation when they do but match nothing.
     */
    public Match resolve(List<String> words) {
        int at = words.indexOf("at");
        int between = words.indexOf("between");
        int sep = at >= 0 && (between < 0 || at < between) ? at : between;
        if (sep <= 0) {
            return null;
        }
        String main = street(words.subList(0, sep));
        if (main == null) {
            throw new IllegalArgumentException("no street called '" + String.join(" ", words.subList(0, sep)) + "'");
        }
        if (sep == at) {
            int[] used = new int[1];
            String cross = longestStreet(words, sep + 1, used);
            if (cross == null) {
                throw new IllegalArgumentException("no cross street after 'at'");
            }
            DirectedEdge e = pick(main, cross, null);
            return new Match(e.edgeId(), sep + 1 + used[0], describe(e));
        }
        int and = words.indexOf("and");
        if (and < sep + 2) {
            throw new IllegalArgumentException("write: STREET between CROSS and CROSS");
        }
        String c1 = street(words.subList(sep + 1, and));
        int[] used = new int[1];
        String c2 = longestStreet(words, and + 1, used);
        if (c1 == null || c2 == null) {
            throw new IllegalArgumentException("unknown cross street in '" + String.join(" ", words) + "'");
        }
        DirectedEdge e = pick(main, c1, c2);
        return new Match(e.edgeId(), and + 1 + used[0], describe(e));
    }

    /** Longest run of words from {@code from} that names a street (1 to 3 words). */
    private String longestStreet(List<String> words, int from, int[] used) {
        for (int n = Math.min(3, words.size() - from); n >= 1; n--) {
            String s = street(words.subList(from, from + n));
            if (s != null) {
                used[0] = n;
                return s;
            }
        }
        return null;
    }

    /** A segment of {@code main} that starts at {@code from} (and ends at {@code to} when given). */
    private DirectedEdge pick(String main, String from, String to) {
        List<DirectedEdge> candidates = new ArrayList<>();
        for (DirectedEdge e : network.edges().values()) {
            if (!main.equals(network.street(e.edgeId()).name())) {
                continue;
            }
            boolean startAt = namesAtNode.getOrDefault(e.fromNodeId(), Set.of()).contains(from);
            boolean endAt = namesAtNode.getOrDefault(e.toNodeId(), Set.of()).contains(from);
            if (to == null ? (startAt || endAt) : (startAt && namesAtNode.getOrDefault(e.toNodeId(), Set.of()).contains(to))
                    || (endAt && namesAtNode.getOrDefault(e.fromNodeId(), Set.of()).contains(to))) {
                candidates.add(e);
            }
        }
        if (candidates.isEmpty()) {
            throw new IllegalArgumentException(main + " does not meet " + from + (to == null ? "" : " and " + to));
        }
        // prefer the block that starts at the (first) cross street, then the lowest edge id
        candidates.sort(Comparator.comparing((DirectedEdge e) -> !namesAtNode.getOrDefault(e.fromNodeId(), Set.of())
                .contains(from)).thenComparingLong(DirectedEdge::edgeId));
        return candidates.get(0);
    }

    private String describe(DirectedEdge e) {
        String name = network.street(e.edgeId()).name();
        String a = other(e.fromNodeId(), name);
        String b = other(e.toNodeId(), name);
        return name + (a != null && b != null ? " (" + a + " → " + b + ")" : "") + ", edge " + e.edgeId();
    }

    private String other(long node, String not) {
        for (String n : namesAtNode.getOrDefault(node, Set.of())) {
            if (!n.equals(not)) {
                return n;
            }
        }
        return null;
    }
}
