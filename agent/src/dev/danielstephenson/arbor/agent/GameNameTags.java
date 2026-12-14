package dev.danielstephenson.arbor.agent;

import dev.danielstephenson.arbor.api.NameTags;
import dev.danielstephenson.arbor.api.Player;
import dev.danielstephenson.arbor.api.Text;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Name tags (prefix, suffix, colour) as scoreboard-team packets, never as teams on the server's scoreboard.
 * 26.3 names (javap -p): {@code PlayerTeam(Scoreboard, String)} (public; building one registers nothing),
 * {@code setPlayerPrefix/setPlayerSuffix(Component)}, {@code setColor(Optional<TeamColor>)},
 * {@code TeamColor.byName}, {@code ClientboundSetPlayerTeamPacket.createAddOrModifyPacket(PlayerTeam, boolean add)},
 * {@code createRemovePacket(PlayerTeam)}, {@code createPlayerPacket(PlayerTeam, String, Action)} with
 * {@code Action.ADD/REMOVE}. Because the server's scoreboard never learns of these teams, they are not saved
 * with the world, a restart starts without them, and removing Arbor cannot leave a team behind. Each tag is a
 * team named {@code arbor_} + 10 hex digits of the player's uuid, with that one player as member. A joining
 * player is sent every tag (their client's scoreboard starts empty); a leaving player's team is removed from
 * the others' clients.
 */
final class GameNameTags implements NameTags {
    private static final String PROTOCOL = "net.minecraft.network.protocol.game.ClientboundSetPlayerTeamPacket";
    private static final String SCORES = "net.minecraft.world.scores.";

    private final Supplier<Object> server;
    private final Map<UUID, Tag> tags = new ConcurrentHashMap<>();

    GameNameTags(Supplier<Object> server) {
        this.server = server;
    }

    private record Tag(Text prefix, Text suffix, String color) {
        String plain() {
            return text(prefix) + "|" + text(suffix);
        }
        private static String text(Text t) {
            return t == null ? "" : t.text();
        }
    }

    static String teamName(UUID id) {
        return "arbor_" + String.format(Locale.ROOT, "%016x", id.getLeastSignificantBits()).substring(6);
    }

    @Override public NameTags set(Player player, Text prefix, Text suffix, String color) {
        String c = color == null || color.isEmpty() ? null : color.toLowerCase(Locale.ROOT);
        Object sp = player.handle();
        if (c != null && teamColor(sp, c) == null) {
            throw new IllegalArgumentException("unknown colour " + color + " (use a chat colour name such as red or dark_aqua)");
        }
        Tag tag = new Tag(prefix, suffix, c);
        Tag old = tags.put(player.uuid(), tag);
        if (!online(player.uuid())) {
            return this; // kept for their return; viewers never got a team for them, so send nothing
        }
        boolean existed = old != null;
        for (Object viewer : players()) {
            send(viewer, sp, tag, existed);
        }
        return this;
    }

    @Override public void clear(Player player) {
        Tag old = tags.remove(player.uuid());
        if (old != null && online(player.uuid())) {
            Object sp = player.handle();
            for (Object viewer : players()) {
                remove(viewer, sp);
            }
        }
    }

    @Override public Optional<String> describe(Player player) {
        Tag t = tags.get(player.uuid());
        return t == null ? Optional.empty() : Optional.of(t.plain());
    }

    /** A player joined: they get everyone's tag, everyone gets theirs (they may have been tagged before leaving). */
    void playerJoined(Object joiner) {
        if (tags.isEmpty()) {
            return;
        }
        for (Object p : players()) {
            Tag t = tags.get(GameAccess.uuid(p));
            if (t != null) {
                send(joiner, p, t, false);
            }
        }
        Tag mine = tags.get(GameAccess.uuid(joiner));
        if (mine != null) {
            for (Object viewer : players()) {
                if (viewer != joiner) {
                    send(viewer, joiner, mine, false);
                }
            }
        }
    }

    /** A player left: the others' clients drop their team (the tag itself is kept for their return). */
    void playerLeft(Object leaver) {
        if (tags.containsKey(GameAccess.uuid(leaver))) {
            for (Object viewer : players()) {
                if (viewer != leaver) {
                    remove(viewer, leaver);
                }
            }
        }
    }

    private boolean online(UUID id) {
        for (Object p : players()) {
            if (GameAccess.uuid(p).equals(id)) {
                return true;
            }
        }
        return false;
    }

    int size() {
        return tags.size();
    }

    private Iterable<Object> players() {
        Object s = server.get();
        if (s == null) {
            throw new IllegalStateException("the server has not started yet");
        }
        return GameAccess.players(s);
    }

    /** Sends the tag's team to one viewer: add + member the first time, a change after. */
    private void send(Object viewer, Object subject, Tag tag, boolean modify) {
        GameAccess.unchecked("name tag packets", () -> {
            Object team = team(subject, tag);
            Class<?> packet = Reflect.gameClass(viewer, PROTOCOL);
            GameEffects.send(viewer, Reflect.call(packet, "createAddOrModifyPacket", team, !modify));
            if (!modify) {
                GameEffects.send(viewer, Reflect.call(packet, "createPlayerPacket", team, GameAccess.unchecked("name",
                        () -> String.valueOf(Reflect.call(subject, "getScoreboardName"))), action(viewer, "ADD")));
            }
            return null;
        });
    }

    private void remove(Object viewer, Object subject) {
        GameAccess.unchecked("name tag remove", () -> {
            Object team = team(subject, new Tag(null, null, null));
            GameEffects.send(viewer, Reflect.call(Reflect.gameClass(viewer, PROTOCOL), "createRemovePacket", team));
            return null;
        });
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private static Object action(Object g, String name) throws ClassNotFoundException {
        return Enum.valueOf((Class<? extends Enum>) Reflect.gameClass(g, PROTOCOL + "$Action"), name);
    }

    /** A detached team (never added to a scoreboard) with the tag's look. */
    private static Object team(Object subject, Tag tag) throws ReflectiveOperationException {
        Object scoreboard = Reflect.call(Reflect.call(subject, "level"), "getScoreboard");
        Object team = Reflect.create(Reflect.gameClass(subject, SCORES + "PlayerTeam"), scoreboard, teamName(GameAccess.uuid(subject)));
        Reflect.call(team, "setPlayerPrefix", tag.prefix() == null ? GameAccess.text(subject, "") : GameText.component(subject, tag.prefix()));
        Reflect.call(team, "setPlayerSuffix", tag.suffix() == null ? GameAccess.text(subject, "") : GameText.component(subject, tag.suffix()));
        Reflect.call(team, "setColor", Optional.ofNullable(tag.color() == null ? null : teamColor(subject, tag.color())));
        return team;
    }

    /** The game's TeamColor constant for a lower-case name, or null. */
    private static Object teamColor(Object g, String name) {
        return GameAccess.unchecked("TeamColor.byName", () ->
                Reflect.call(Reflect.gameClass(g, SCORES + "TeamColor"), "byName", name));
    }
}
