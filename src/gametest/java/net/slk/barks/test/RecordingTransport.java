package net.slk.barks.test;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.CloseRepliesPayload;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.PauseBarkPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.ShowRepliesPayload;
import net.slk.barks.core.server.BarkTransport;

/**
 * A transport for an engine a test makes itself, with mock players the test places (R15): it records what the engine sends
 * each player, and the test says which players have Barks (this build's protocol, {@code CURRENT}) and which track the
 * speaker. Another test's mock players may be in the level too, so everything is checked per player.
 */
final class RecordingTransport implements BarkTransport {
    private final Map<UUID, Integer> protocols = new HashMap<>();
    private final Set<UUID> tracking = new HashSet<>();
    private final List<ServerPlayer> players = new ArrayList<>();
    /**
     * What each player was sent, in order, in short: "show <text>", "end <text> <outcome>", "pause <text> <ticks>",
     * "replies <text>|<text>...", "close <picked>" or "chat <line>".
     */
    private final Map<UUID, List<String>> sent = new HashMap<>();
    private final List<ShowBarkPayload> shows = new ArrayList<>();
    /** The bubbles each player was sent, in order: lines with values send each reader their own. */
    private final Map<UUID, List<ShowBarkPayload>> showsTo = new HashMap<>();
    /** The ends each player was sent, in order. */
    private final Map<UUID, List<EndBarkPayload>> endsTo = new HashMap<>();
    /** The pauses each player was sent, in order. */
    private final Map<UUID, List<PauseBarkPayload>> pausesTo = new HashMap<>();
    /** The sets of replies each player was sent, in order. */
    private final Map<UUID, List<ShowRepliesPayload>> repliesTo = new HashMap<>();
    /** The closes of sets of replies each player was sent, in order. */
    private final Map<UUID, List<CloseRepliesPayload>> closesTo = new HashMap<>();
    /** The chat messages each player was sent, in order, whole. */
    private final Map<UUID, List<Component>> chatsTo = new HashMap<>();
    /** Each line's text by line id, kept across {@link #forget}, so an end can name its line. */
    private final Map<Integer, String> lineTexts = new HashMap<>();
    /** Every send to any player, in order, with the server tick it went out on. */
    private final List<Sent> log = new ArrayList<>();
    private MinecraftServer server;
    private int trackerLookups;

    /** One send: to whom, what (as in {@link #sent}) and on which server tick. */
    private record Sent(ServerPlayer player, String what, long tick) {}

    /** Places a mock player at a spot of the test. */
    ServerPlayer player(GameTestHelper helper, double x, double y, double z, boolean hasBarks, boolean tracks) {
        return player(helper, x, y, z, hasBarks ? BarksProtocol.CURRENT : BarksProtocol.NONE, tracks);
    }

    /** Places a mock player at a spot of the test, on this protocol (a reader on an older Barks, say). */
    ServerPlayer player(GameTestHelper helper, double x, double y, double z, int protocol, boolean tracks) {
        return place(helper, helper.makeMockServerPlayerInLevel(), x, y, z, protocol, tracks);
    }

    /**
     * Places a mock spectator at a spot of the test, on this protocol. It joins as {@link
     * GameTestHelper#makeMockServerPlayerInLevel} has a mock player join, whose players are always in creative.
     */
    ServerPlayer spectator(GameTestHelper helper, double x, double y, double z, int protocol, boolean tracks) {
        MinecraftServer on = helper.getLevel().getServer();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.randomUUID(), "test-mock-spectator"), false);
        ServerPlayer player = new ServerPlayer(on, helper.getLevel(), cookie.gameProfile(), cookie.clientInformation()) {
            @Override
            public GameType gameMode() {
                return GameType.SPECTATOR;
            }
        };
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        on.getPlayerList().placeNewPlayer(connection, player, cookie);
        return place(helper, player, x, y, z, protocol, tracks);
    }

    private ServerPlayer place(GameTestHelper helper, ServerPlayer player, double x, double y, double z, int protocol, boolean tracks) {
        server = helper.getLevel().getServer();
        player.snapTo(helper.absoluteVec(new Vec3(x, y, z)));
        players.add(player);
        protocols.put(player.getUUID(), protocol);
        if (tracks) {
            tracking.add(player.getUUID());
        }
        helper.assertTrue(player.level() == helper.getLevel(), "the mock player is in the test's level");
        return player;
    }

    /** Takes one of the test's mock players out of the game, as if they left. */
    void removePlayer(GameTestHelper helper, ServerPlayer player) {
        helper.getLevel().getServer().getPlayerList().remove(player);
        players.remove(player);
    }

    /**
     * Has a player who left join again, as a new player with the same profile, so the same UUID, where they stood, on this
     * build's protocol and tracking every speaker. The test takes the new player out as it ends, as it does its other ones.
     */
    ServerPlayer rejoin(GameTestHelper helper, ServerPlayer left) {
        MinecraftServer on = helper.getLevel().getServer();
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(left.getGameProfile(), false);
        ServerPlayer player = new ServerPlayer(on, helper.getLevel(), cookie.gameProfile(), cookie.clientInformation());
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        on.getPlayerList().placeNewPlayer(connection, player, cookie);
        player.snapTo(left.position());
        server = on;
        players.add(player);
        protocols.put(player.getUUID(), BarksProtocol.CURRENT);
        tracking.add(player.getUUID());
        helper.assertTrue(player.level() == helper.getLevel(), "the player joins again in the test's level");
        return player;
    }

    /** Takes the test's mock players out of the level again. */
    void removePlayers(GameTestHelper helper) {
        for (ServerPlayer player : players) {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        players.clear();
    }

    @Override
    public int protocol(ServerPlayer player) {
        return protocols.getOrDefault(player.getUUID(), BarksProtocol.NONE);
    }

    @Override
    public Predicate<ServerPlayer> trackers(Entity speaker) {
        trackerLookups++;
        return player -> tracking.contains(player.getUUID());
    }

    /** How many times the engine asked who tracks a speaker. */
    int trackerLookups() {
        return trackerLookups;
    }

    @Override
    public void send(ServerPlayer player, CustomPacketPayload payload) {
        String what;
        if (payload instanceof ShowBarkPayload show) {
            lineTexts.put(show.lineId(), show.text().getString());
            shows.add(show);
            showsTo.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(show);
            what = "show " + show.text().getString();
        } else if (payload instanceof EndBarkPayload end) {
            endsTo.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(end);
            what = "end " + lineTexts.get(end.lineId()) + " " + end.outcome();
        } else if (payload instanceof PauseBarkPayload pause) {
            pausesTo.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(pause);
            what = "pause " + lineTexts.get(pause.lineId()) + " " + pause.ticks();
        } else if (payload instanceof ShowRepliesPayload replies) {
            repliesTo.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(replies);
            what = "replies " + replies.replies().stream().map(entry -> entry.text().getString()).collect(Collectors.joining("|"));
        } else if (payload instanceof CloseRepliesPayload close) {
            closesTo.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(close);
            what = "close " + close.picked();
        } else {
            what = "payload " + payload.type().id();
        }
        record(player, what);
    }

    @Override
    public void sendChat(ServerPlayer player, Component line) {
        chatsTo.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(line);
        record(player, "chat " + line.getString());
    }

    private void record(ServerPlayer player, String what) {
        sent.computeIfAbsent(player.getUUID(), id -> new ArrayList<>()).add(what);
        log.add(new Sent(player, what, server == null ? -1 : server.getTickCount()));
    }

    List<String> got(ServerPlayer player) {
        return sent.getOrDefault(player.getUUID(), List.of());
    }

    /** The players sent exactly this ("show <text>" or "chat <line>"), in send order, the other tests' mock players included. */
    List<ServerPlayer> sentTo(String what) {
        return log.stream().filter(s -> s.what().equals(what)).map(Sent::player).toList();
    }

    /** The server tick this ("show <text>", say) was first sent on, or -1 if it never was. */
    long sentAt(String what) {
        return log.stream().filter(s -> s.what().equals(what)).mapToLong(Sent::tick).findFirst().orElse(-1);
    }

    /** The server ticks this ("show <text>", say) was sent to a player on, in send order: one per send. */
    List<Long> sentTicks(ServerPlayer player, String what) {
        return log.stream().filter(s -> s.player() == player && s.what().equals(what)).map(Sent::tick).toList();
    }

    List<ShowBarkPayload> shows() {
        return shows;
    }

    /** The bubbles a player was sent since the last {@link #forget}, in order. */
    List<ShowBarkPayload> shows(ServerPlayer player) {
        return showsTo.getOrDefault(player.getUUID(), List.of());
    }

    /** The ends a player was sent since the last {@link #forget}, in order. */
    List<EndBarkPayload> ends(ServerPlayer player) {
        return endsTo.getOrDefault(player.getUUID(), List.of());
    }

    /** The pauses a player was sent since the last {@link #forget}, in order. */
    List<PauseBarkPayload> pauses(ServerPlayer player) {
        return pausesTo.getOrDefault(player.getUUID(), List.of());
    }

    /** The sets of replies a player was sent since the last {@link #forget}, in order. */
    List<ShowRepliesPayload> replies(ServerPlayer player) {
        return repliesTo.getOrDefault(player.getUUID(), List.of());
    }

    /** The chat messages a player was sent since the last {@link #forget}, in order. */
    List<Component> chats(ServerPlayer player) {
        return chatsTo.getOrDefault(player.getUUID(), List.of());
    }

    /** The closes of sets of replies a player was sent since the last {@link #forget}, in order. */
    List<CloseRepliesPayload> closes(ServerPlayer player) {
        return closesTo.getOrDefault(player.getUUID(), List.of());
    }

    /** Asserts what a player was sent since the last {@link #forget}, in order. */
    void expect(GameTestHelper helper, ServerPlayer player, List<String> expected, String what) {
        helper.assertTrue(got(player).equals(expected), what + ": expected " + expected + ", got " + got(player));
    }

    /** Asserts what a player was sent since the last {@link #forget}, in any order. */
    void expectInAnyOrder(GameTestHelper helper, ServerPlayer player, List<String> expected, String what) {
        List<String> got = new ArrayList<>(got(player));
        List<String> want = new ArrayList<>(expected);
        got.sort(null);
        want.sort(null);
        helper.assertTrue(got.equals(want), what + ": expected " + expected + " in any order, got " + got(player));
    }

    /** Forgets what was sent so far. */
    void forget() {
        sent.clear();
        shows.clear();
        showsTo.clear();
        endsTo.clear();
        pausesTo.clear();
        repliesTo.clear();
        closesTo.clear();
        chatsTo.clear();
        log.clear();
    }
}
