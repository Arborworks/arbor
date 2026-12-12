package dev.danielstephenson.arbor.agent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * The parsed form of {@code config/arbor-permissions.properties}. Lines (blank lines and {@code #} comments skipped):
 * <pre>
 *   player.&lt;name or uuid&gt; = node, -node, prefix.*      per player; a leading - denies
 *   group.&lt;group&gt; = node, ...                          what the group grants or denies
 *   group.&lt;group&gt;.members = name-or-uuid, ...          who is in the group
 * </pre>
 * The group {@code default} holds everybody. A node may end in {@code .*} (or be just {@code *}). Resolution: a
 * player's own entries beat group entries; within a set of entries the most specific node wins (exact, then the
 * longest wildcard); across groups a deny beats a grant. Malformed lines are reported to {@code warn} and skipped,
 * so a bad file never stops the server. Pure: no game types, no I/O.
 */
final class PermissionTable {
    private static final Pattern NODE = Pattern.compile("[a-z0-9_.-]+(\\.\\*)?|\\*");
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_.-]{1,40}");

    static final PermissionTable EMPTY = new PermissionTable(Map.of(), Map.of(), Map.of());

    private final Map<String, Map<String, Boolean>> players;   // lower-case name or uuid -> node -> allowed
    private final Map<String, Map<String, Boolean>> groups;    // lower-case group -> node -> allowed
    private final Map<String, Set<String>> members;            // lower-case group -> lower-case names / uuids

    private PermissionTable(Map<String, Map<String, Boolean>> players, Map<String, Map<String, Boolean>> groups,
                            Map<String, Set<String>> members) {
        this.players = players;
        this.groups = groups;
        this.members = members;
    }

    static PermissionTable parse(List<String> lines, Consumer<String> warn) {
        Map<String, Map<String, Boolean>> players = new HashMap<>();
        Map<String, Map<String, Boolean>> groups = new HashMap<>();
        Map<String, Set<String>> members = new HashMap<>();
        int number = 0;
        for (String raw : lines) {
            number++;
            String line = raw == null ? "" : raw.strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("!")) {
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                warn.accept("line " + number + ": expected key = value, skipped");
                continue;
            }
            String key = line.substring(0, eq).strip().toLowerCase(Locale.ROOT);
            String value = line.substring(eq + 1).strip();
            try {
                if (key.startsWith("player.")) {
                    String who = key.substring("player.".length());
                    requireName(who);
                    nodes(players.computeIfAbsent(who, k -> new HashMap<>()), value, number, warn);
                } else if (key.startsWith("group.") && key.endsWith(".members")) {
                    String group = key.substring("group.".length(), key.length() - ".members".length());
                    requireName(group);
                    Set<String> set = members.computeIfAbsent(group, k -> new HashSet<>());
                    for (String m : split(value)) {
                        if (NAME.matcher(m).matches()) {
                            set.add(m.toLowerCase(Locale.ROOT));
                        } else {
                            warn.accept("line " + number + ": bad member '" + m + "', skipped");
                        }
                    }
                } else if (key.startsWith("group.")) {
                    String group = key.substring("group.".length());
                    requireName(group);
                    nodes(groups.computeIfAbsent(group, k -> new HashMap<>()), value, number, warn);
                } else {
                    warn.accept("line " + number + ": unknown key '" + key + "' (player.<who>, group.<name>, group.<name>.members), skipped");
                }
            } catch (IllegalArgumentException e) {
                warn.accept("line " + number + ": " + e.getMessage() + ", skipped");
            }
        }
        return new PermissionTable(players, groups, members);
    }

    private static void requireName(String s) {
        if (!NAME.matcher(s).matches()) {
            throw new IllegalArgumentException("bad name '" + s + "'");
        }
    }

    private static List<String> split(String value) {
        List<String> out = new ArrayList<>();
        for (String part : value.split("[,\\s]+")) {
            if (!part.isEmpty()) {
                out.add(part);
            }
        }
        return out;
    }

    private static void nodes(Map<String, Boolean> into, String value, int number, Consumer<String> warn) {
        for (String token : split(value)) {
            boolean allow = !token.startsWith("-");
            String node = (allow ? token : token.substring(1)).toLowerCase(Locale.ROOT);
            if (!NODE.matcher(node).matches()) {
                warn.accept("line " + number + ": bad node '" + token + "', skipped");
                continue;
            }
            into.put(node, allow);
        }
    }

    /** True or false when the file decides this node for the player, null when it says nothing. */
    Boolean lookup(UUID uuid, String name, String node) {
        String n = node.toLowerCase(Locale.ROOT);
        String lowerName = name == null ? null : name.toLowerCase(Locale.ROOT);
        String id = uuid == null ? null : uuid.toString().toLowerCase(Locale.ROOT);
        Boolean own = null;
        for (String who : new String[] {lowerName, id}) {
            Map<String, Boolean> entries = who == null ? null : players.get(who);
            Boolean r = entries == null ? null : resolve(entries, n);
            if (r != null) {
                own = own == null ? r : own && r;   // name and uuid disagree: deny wins
            }
        }
        if (own != null) {
            return own;
        }
        Boolean result = null;
        Set<String> names = new HashSet<>(groups.keySet());
        names.addAll(members.keySet());
        for (String group : names) {
            boolean in = group.equals("default") || (members.get(group) != null
                    && (members.get(group).contains(lowerName) || members.get(group).contains(id)));
            Map<String, Boolean> entries = in ? groups.get(group) : null;
            Boolean r = entries == null ? null : resolve(entries, n);
            if (r != null) {
                result = result == null ? r : result && r;
            }
        }
        return result;
    }

    /** Exact node, then {@code a.b.*}, {@code a.*}, {@code *}: the most specific entry wins. */
    private static Boolean resolve(Map<String, Boolean> entries, String node) {
        Boolean exact = entries.get(node);
        if (exact != null) {
            return exact;
        }
        String prefix = node;
        for (int dot = prefix.lastIndexOf('.'); dot > 0; dot = prefix.lastIndexOf('.')) {
            prefix = prefix.substring(0, dot);
            Boolean r = entries.get(prefix + ".*");
            if (r != null) {
                return r;
            }
        }
        return entries.get("*");
    }
}
