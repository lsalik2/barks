package net.slk.barks.core.server;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.BlockPos;
import net.minecraft.core.RegistryAccess;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.CloseRepliesPayload;
import net.slk.barks.core.network.ShowRepliesPayload;
import net.slk.barks.core.network.ShowRepliesPayload.ReplyEntry;
import net.slk.barks.core.server.BarkEngine.Line;
import net.slk.barks.core.server.BarkEngine.Speaker;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One set of replies showing under a speaker, from its waiting step being reached until it closes. Its scene's run opens it
 * as the step is reached and closes it as the step is left: by the pick it accepts, a continue, the step's timeout, or the
 * scene's end.
 *
 * <p>Who sees it: every player in the scene's audience within its range of the speaker it hangs under, as a line of that
 * speaker reaches them, and a conversation's player while within talking distance, whatever the range and the audience. A
 * reader on protocol 6 whose client has the speaker loaded, as a bubble needs, is sent the replies to show under its bubbles,
 * with the asking line's id. Any other reader is to get them in chat (see {@link #showInChat}). Each tick while it is open, a
 * player newly in range gets the same, the asking line first, so a late reader sees what was asked. The readers are kept by
 * UUID: one who leaves the game drops out, and a message to a player no longer in the game is skipped. One shown a block's or
 * a point's set under its bubbles who changes level drops out too, as their client forgets the set then, so they are shown it
 * again as a late reader once they are back in range.
 *
 * <p>A private copy's set, of a per-player scene or conversation, reaches its player alone, and all its replies are theirs.
 * For a player in a private copy with the speaker a set hangs under, that copy wins: another run's set under the speaker
 * isn't shown to them, and one shown to them before their copy began closes for them, unpicked, and lets them go. Once their
 * copy ends, they come into range of it again, and are shown it as a late reader, the asking line first.
 *
 * <p>Who may pick each reply is worked out once, as it opens: the player the reply names, or anyone, for a reply open to
 * anyone or a scene's that names no one; a conversation's that names no one is its player's; and every reply of a private
 * copy is its player's. Each reader is told which replies are theirs. A pick only asks: the set takes the first that counts,
 * and closes to every later one (see {@link #pick}). In a conversation, the picked reply's check is asked again first: a pick
 * it no longer passes is refused, and the reply withdrawn, a new set that continues this one showing the other replies in its
 * place (see {@link #without} and {@link #showToReadersOf}).
 *
 * <p>Replies aren't lines: they fire no BeforeSay or Started event, take no turn, and have no voice, typing or sound. Their
 * values are looked up for each reader as a line's are, as they are shown.
 *
 * <p>A set shows at most {@link ShowRepliesPayload#MAX_REPLIES} replies, as a reader keeps no more: of a longer set, those
 * of a conversation counted once their checks have left some out, the first 64 show, under the bubbles and in chat alike,
 * and the rest are left out, which is logged once for each conversation or scene until the data reloads, and for those
 * built in Java without an id, once for each set of replies they offer (see {@link #firstShown}).
 *
 * <p>Everything here runs on the server thread. A value source runs mod code as the set is shown, which may end the scene and
 * so close the set; the set then sends nothing more.
 */
final class ReplySet {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    /**
     * The most conversations and scenes logged as offering too many replies under the current definitions: past it, more
     * aren't logged until the data reloads, so the record can't grow without end. Those built in Java without an id are
     * known by their kind and what they offer, not by their names, which name their players ({@link SceneRun#logKind}), so
     * a run for each player doesn't fill it.
     */
    private static final int MAX_LOGGED = 256;
    /**
     * The conversations and scenes logged as offering too many replies, by their once-log keys ({@link #firstShown}), under
     * {@link #loggedUnder}.
     */
    private static final Set<String> LOGGED = new HashSet<>();
    /** The definitions {@link #LOGGED} was kept under: when they change, as the data reloads, it starts again. */
    private static @Nullable BarksData loggedUnder;
    /**
     * How far past a player's own reach the speaker of a reply they hit may be, in blocks: the speaker moves on the server
     * while the hit is on its way.
     */
    static final double REACH_SLACK = 3.0;

    /** The set's id, which its messages, a pick and a chat click name. */
    final int id;
    private final BarkEngine engine;
    private final BarkTransport transport;
    private final SceneRun run;
    private final List<BarkReply> replies;
    /**
     * Each reply's text as it can be sent, in order, which every reader is sent: the reply's own, or its plain words if it
     * can't be sent (see {@link Sendable#orPlain}). A pick still names the mod's own reply.
     */
    private final List<Component> texts;
    /** Who may pick each reply, in order: one player's UUID, or empty for anyone shown the set. */
    private final List<Optional<UUID>> pickers;
    /** What each reply's value tags name, in order, from the server's translation; empty for a reply without any. */
    private final List<Set<ValueRef>> valueRefs;
    /** Every reply's value tags at once, in order, so a mod's value source is asked once per reader. */
    private final Set<ValueRef> allValueRefs;
    /** The record of the speaker the replies hang under, which the scene holds while the set is open. */
    private final Speaker under;
    /** The line that asks, or null for none: the speaker's latest line whose turn hadn't ended as the step was reached. */
    private final @Nullable Line asking;
    /** How far from the speaker the set reaches, in blocks. */
    private final double range;
    private final Optional<Set<UUID>> audience;
    /** The set this one continues, in its place, as a reply of that one was withdrawn; empty for none. */
    private final OptionalInt continues;
    /** The players shown the set, in any form, by UUID. */
    private final Set<UUID> readers = new HashSet<>();
    /** Those shown it under a bubble, on protocol 6, who may pick by a hit and are sent its close. */
    private final Set<UUID> bubbleReaders = new LinkedHashSet<>();
    /** Those shown it in chat, who may pick by a click there. */
    private final Set<UUID> chatReaders = new HashSet<>();
    /** True until a pick is accepted or the set closes: until then it takes picks. */
    private boolean open = true;
    /** Set as it closes: from then on it sends nothing. */
    private boolean closed;
    /** The reply picked, once a pick is accepted; -1 until then, and for a set that closes unpicked. */
    private int picked = -1;

    /**
     * Makes a set, which shows nothing until {@link #show()}.
     *
     * @param id       the set's id
     * @param run      the scene's run, which an accepted pick goes to
     * @param replies  the replies, in order
     * @param under    the record of the speaker they hang under
     * @param asking   the line that asks, or null for none
     * @param range    how far from the speaker the set reaches
     * @param audience the players who may be shown it, or empty for anyone
     * @param continues the set this one continues, in its place, or empty for none
     */
    ReplySet(int id, BarkEngine engine, BarkTransport transport, SceneRun run, List<BarkReply> replies, Speaker under,
            @Nullable Line asking, double range, Optional<Set<UUID>> audience, OptionalInt continues) {
        this.id = id;
        this.engine = engine;
        this.transport = transport;
        this.run = run;
        this.replies = List.copyOf(firstShown(replies, run.logKind(), run.logName()));
        RegistryAccess registries = under.server.registryAccess();
        this.texts = this.replies.stream().map(reply -> Sendable.orPlain(reply.text(), registries, "a reply's text")).toList();
        UUID player = run.player();
        UUID owner = run.privatePlayer();
        this.pickers = this.replies.stream().map(reply -> owner != null ? Optional.of(owner) : whoMayPick(reply, player)).toList();
        this.valueRefs = texts.stream().map(ReplySet::valueRefsOf).toList();
        Set<ValueRef> all = new LinkedHashSet<>();
        valueRefs.forEach(all::addAll);
        this.allValueRefs = all;
        this.under = under;
        this.asking = asking;
        this.range = range;
        this.audience = audience;
        this.continues = continues;
    }

    /**
     * The replies a set shows: all of them, or of more than {@link ShowRepliesPayload#MAX_REPLIES}, the first that many, as a
     * reader keeps no more. Leaving some out is logged once until the data reloads: once for each conversation or scene
     * with an id, by its name, and for those built in Java without one, once for each kind and set of replies offered, by
     * a hash of their ids, whatever player they are for, the warning saying it covers them all. That key is made only for
     * a set cut so.
     *
     * @param replies the replies offered, in order: a conversation's once their checks have left some out
     * @param kind    what kind of run with no id it is ({@link SceneRun#logKind}); null for one with an id
     * @param whose   what the log names it by ({@link SceneRun#logName}), its player among it when it has no id
     * @return the replies to show, in order
     */
    static List<BarkReply> firstShown(List<BarkReply> replies, @Nullable String kind, String whose) {
        int max = ShowRepliesPayload.MAX_REPLIES;
        if (replies.size() <= max) {
            return replies;
        }
        if (firstTimeCut(onceKey(replies, kind, whose))) {
            if (kind == null) {
                LOGGER.warn("{} offers {} replies at once, and Barks shows at most {}: the last {} are left out (logged once "
                        + "until the data reloads)", whose, replies.size(), max, replies.size() - max);
            } else {
                LOGGER.warn("{} that offer the same {} replies at once show at most {}: the last {} are left out (logged once "
                        + "for all of them, whatever player they are for, until the data reloads; first: {})", kind,
                        replies.size(), max, replies.size() - max, whose);
            }
        }
        return replies.subList(0, max);
    }

    /**
     * What a set cut short is known by in the once-log: a run with an id by its name, and one without by its kind, how many
     * replies it offers and a 64-bit hash of their ids, so a key stays short however long the ids are. Two sets of other ids
     * with one hash share a key, which costs only a warning.
     *
     * @param replies the replies offered, in order
     * @param kind    what kind of run with no id it is; null for one with an id
     * @param whose   what the log names it by
     * @return the once-log key
     */
    static String onceKey(List<BarkReply> replies, @Nullable String kind, String whose) {
        if (kind == null) {
            return whose;
        }
        // FNV-1a over the ids' characters, each id closed by a value no character has, so ids can't run together.
        long hash = 0xcbf29ce484222325L;
        for (BarkReply reply : replies) {
            String id = reply.id();
            for (int i = 0; i < id.length(); i++) {
                hash = (hash ^ id.charAt(i)) * 0x100000001b3L;
            }
            hash = (hash ^ 0x10000) * 0x100000001b3L;
        }
        return kind + " offering " + replies.size() + " replies, " + Long.toHexString(hash);
    }

    /**
     * Whether a conversation or scene, by its once-log key, is to be logged as offering too many replies: not yet, under the
     * current definitions.
     */
    private static synchronized boolean firstTimeCut(String key) {
        BarksData now = Definitions.current();
        if (now != loggedUnder) {
            LOGGED.clear();
            loggedUnder = now;
        }
        return LOGGED.size() < MAX_LOGGED && LOGGED.add(key);
    }

    /**
     * Who may pick a reply: the player it names; anyone, for one open to anyone; else, in a conversation, its player, and in a
     * scene, anyone.
     *
     * @param player the conversation's player, or null in a scene
     */
    private static Optional<UUID> whoMayPick(BarkReply reply, @Nullable UUID player) {
        if (reply.player().isPresent() || reply.isByAnyone()) {
            return reply.player();
        }
        return Optional.ofNullable(player);
    }

    /** What a reply's value tags name, from its text in the server's translation, as a line's are found. */
    private static Set<ValueRef> valueRefsOf(Component text) {
        String plain = ComponentLines.runs(text).stream().map(StyledRun::text).collect(Collectors.joining());
        return BarkMarkup.parse(List.of(new StyledRun<>(plain, null)), ServerMarkup.context()).valueRefs();
    }

    /** The reply at an index, which a pick names. */
    BarkReply reply(int index) {
        return replies.get(index);
    }

    /** How many replies the set has. */
    int size() {
        return replies.size();
    }

    /** The speaker the replies hang under, which a pick names. */
    BarkSpeaker speaker() {
        return under.speaker;
    }

    /** Shows the set to every player who should see it, as it opens. */
    void show() {
        reach(false);
    }

    /**
     * Plays the set on its scene's tick while it is open: a reader who left the game drops out, as does one now in a private
     * copy with the speaker that isn't this set's run, and one shown a block's or a point's set under its bubbles who is now in
     * another level, as their client forgot it there; and a player who has come into range, and is in the audience, is shown
     * it, the asking line first.
     */
    void tick() {
        if (closed) {
            return;
        }
        PlayerList players = under.server.getPlayerList();
        readers.removeIf(reader -> players.getPlayer(reader) == null);
        bubbleReaders.removeIf(reader -> players.getPlayer(reader) == null);
        chatReaders.removeIf(reader -> players.getPlayer(reader) == null);
        if (under.level != null && under.speaker.entity().isEmpty() && !bubbleReaders.isEmpty()) {
            // A client forgets the sets of blocks and points as it changes level, as it does their bubbles: such a reader is
            // shown the set afresh, as a late reader, once back in range.
            bubbleReaders.removeIf(reader -> {
                ServerPlayer player = players.getPlayer(reader);
                boolean elsewhere = player != null && player.level() != under.level;
                if (elsewhere) {
                    readers.remove(reader);
                }
                return elsewhere;
            });
        }
        reach(true);
    }

    /**
     * Shows the set to each player who should see it and hasn't been shown it: those of the speaker's level within range of
     * it and in the audience, and a conversation's player within talking distance, under a bubble for a reader on protocol 6
     * whose client has the speaker loaded, else in chat. A private copy's set is for its player alone. A player in a private
     * copy with the speaker that isn't this set's run is held back from it: one shown it already is let go first (see
     * {@link #letGo}).
     *
     * @param late whether the set has been showing: a reader shown it now is first shown the asking line
     */
    private void reach(boolean late) {
        UUID always = run.alwaysReaches();
        UUID owner = run.privatePlayer();
        Set<UUID> heldBack = engine.scenes().privatePlayersOf(under.speaker, run);
        if (!heldBack.isEmpty()) {
            letGo(heldBack);
        }
        // Those not yet shown it and in range, before the transport is asked who has the speaker loaded: most ticks, nobody.
        List<ServerPlayer> newcomers = SpeakerPlaces.players(under.speaker, under.level, under.server).stream()
                .filter(player -> (owner == null || owner.equals(player.getUUID())) && !readers.contains(player.getUUID())
                        && !heldBack.contains(player.getUUID()) && (player.getUUID().equals(always) || withinRange(player))).toList();
        if (newcomers.isEmpty()) {
            return;
        }
        Predicate<ServerPlayer> trackers = SpeakerPlaces.trackers(under.speaker, transport);
        List<Deliveries.Listener> listeners = new ArrayList<>(newcomers.size());
        Map<UUID, ServerPlayer> byId = new HashMap<>();
        for (ServerPlayer player : newcomers) {
            listeners.add(new Deliveries.Listener(player.getUUID(), player.position(), transport.protocol(player), trackers.test(player)));
            byId.put(player.getUUID(), player);
        }
        Optional<Vec3> at = SpeakerPlaces.position(under.speaker);
        for (Deliveries.Delivery delivery : Deliveries.plan(at, range, audience, BarksProtocol.SIXTH, listeners, always)) {
            if (closed) {
                return; // a value source ended the scene, which closed the set
            }
            ServerPlayer player = byId.get(delivery.player());
            readers.add(delivery.player());
            if (delivery.kind() == Deliveries.Kind.BUBBLE) {
                showUnderTheBubble(player, late);
            } else {
                showInChat(player, late);
            }
        }
    }

    /**
     * Lets go of the readers shown the set who are now held back from it, in a private copy with its speaker that isn't its
     * run: each on protocol 6 shown it under a bubble is told it closed, unpicked, as their copy takes over the speaker's
     * bubbles, and none of them is a reader any more, so they can't pick it, and are shown it afresh, as a late reader, once
     * their copy ends.
     *
     * @param heldBack the players held back from it
     */
    private void letGo(Set<UUID> heldBack) {
        if (readers.stream().noneMatch(heldBack::contains)) {
            return;
        }
        CloseRepliesPayload close = new CloseRepliesPayload(id, -1, under.place);
        PlayerList players = under.server.getPlayerList();
        for (UUID reader : List.copyOf(readers)) {
            if (!heldBack.contains(reader)) {
                continue;
            }
            ServerPlayer player = players.getPlayer(reader);
            if (bubbleReaders.contains(reader) && player != null && transport.protocol(player) >= BarksProtocol.SIXTH) {
                transport.send(player, close);
            }
            readers.remove(reader);
            bubbleReaders.remove(reader);
            chatReaders.remove(reader);
        }
    }

    /**
     * Shows the set to a reader on protocol 6, under the speaker's bubbles: each reply with the reader's values, as their
     * protocol can read them (see {@link FilledText#forProtocol}), and whether it is theirs to pick. A late reader is first
     * shown the asking line, whole at once.
     */
    private void showUnderTheBubble(ServerPlayer reader, boolean late) {
        ReaderValues values = allValueRefs.isEmpty() ? ReaderValues.EMPTY
                : FilledText.forProtocol(ValueLookup.lookUp(allValueRefs, under.speaker, reader), transport.protocol(reader));
        List<ReplyEntry> entries = new ArrayList<>(replies.size());
        for (int index = 0; index < replies.size(); index++) {
            BarkReply reply = replies.get(index);
            ReaderValues own = valuesOf(values, valueRefs.get(index));
            entries.add(new ReplyEntry(reply.id(), texts.get(index), own, mayPick(index, reader.getUUID())));
        }
        if (closed) {
            return; // a value source ended the scene, which closed the set
        }
        if (late && asking != null) {
            engine.showLate(asking, reader);
            if (closed) {
                return;
            }
        }
        transport.send(reader, new ShowRepliesPayload(id, under.entityId, asking == null ? -1 : asking.lineId, List.copyOf(entries),
                under.place, continues));
        bubbleReaders.add(reader.getUUID());
    }

    /**
     * Shows the set to a reader who can't show it under a bubble: on an older Barks, without Barks, or whose client doesn't
     * have the speaker loaded. They are sent the chat replies, after the asking line as a chat line if they are late, with their
     * own values written into each reply that has value tags, as a chat line has them (see {@link ChatFallback#line}); a reply
     * with no tags goes as the mod gave it, so a translatable one stays in the reader's language. They are sent nothing as the
     * set closes.
     */
    private void showInChat(ServerPlayer reader, boolean late) {
        ReaderValues values = allValueRefs.isEmpty() ? ReaderValues.EMPTY : ValueLookup.lookUp(allValueRefs, under.speaker, reader);
        if (closed) {
            return; // a value source ended the scene, which closed the set
        }
        List<ChatFallback.Reply> inChat = new ArrayList<>(replies.size());
        for (int index = 0; index < replies.size(); index++) {
            inChat.add(new ChatFallback.Reply(texts.get(index), valuesOf(values, valueRefs.get(index)),
                    mayPick(index, reader.getUUID())));
        }
        if (late && asking != null) {
            engine.showLateInChat(asking, reader);
            if (closed) {
                return;
            }
        }
        transport.sendChat(reader, ChatFallback.replies(inChat, id));
        chatReaders.add(reader.getUUID());
    }

    /** One reply's values, of a reader's values for every reply: those its own tags name, in its order. */
    private static ReaderValues valuesOf(ReaderValues all, Set<ValueRef> refs) {
        if (refs.isEmpty()) {
            return ReaderValues.EMPTY;
        }
        Map<ValueRef, Resolved> values = new LinkedHashMap<>();
        for (ValueRef ref : refs) {
            Resolved value = all.values().get(ref);
            if (value != null) {
                values.put(ref, value); // one left out of the lookup shows ?, as in a line
            }
        }
        return new ReaderValues(values);
    }

    /** Whether this player may pick the reply at an index. */
    private boolean mayPick(int index, UUID player) {
        return pickers.get(index).map(player::equals).orElse(true);
    }

    /**
     * Asks to pick a reply. A client's message or a chat click only asks, and may name any index: the pick counts only if the
     * set is open, the index names one of its replies, the player is alive and not a spectator, may pick that reply, isn't in a
     * private copy with the speaker it hangs under other than its own run, for whom that copy wins, even before the set lets
     * them go on its tick (see {@link #letGo}), and:
     * <ul>
     *   <li>from a hit, was shown the set under a bubble, and is within reach of the speaker, with {@link #REACH_SLACK}, in
     *       the speaker's level: of an entity, its box; of a block, the block; of a point, the block it is in;</li>
     *   <li>from chat, was shown the set in chat, and is within the set's range of the speaker, in its level, or is a
     *       conversation's player within talking distance.</li>
     * </ul>
     * So a reader shown the set under a bubble can't skip reach with a chat click, and a dead player can't pick from the
     * death screen's chat.
     * Then, in a conversation, the reply's check is asked again (see {@link SceneRun#stillOffers}): a pick it no longer passes
     * runs nothing, and the reply is withdrawn (see {@link SceneRun#withdraw}). The set stays open until then.
     * The first pick that counts closes the set to every later one, one made from its own callbacks included, and its scene
     * carries on with it (see {@link SceneRun#picked}). If the scene left the step just before, by a continue from another
     * thread, or is ending, the pick counts for nothing, and the scene closes the set unpicked.
     *
     * @param player   who picks
     * @param index    the reply's index in the set, as the message gave it
     * @param fromChat whether the player clicked the reply in chat rather than hit it in the world
     * @return ACCEPTED if it counts; CLOSED if the set no longer takes picks, or its scene had left the step; WITHDRAWN if the
     *         reply's check no longer holds; REFUSED otherwise
     */
    PickResult pick(ServerPlayer player, int index, boolean fromChat) {
        if (!open) {
            return PickResult.CLOSED;
        }
        if (index < 0 || index >= replies.size() || player.isSpectator() || !player.isAlive()
                || !(fromChat ? chatReaders : bubbleReaders).contains(player.getUUID()) || !mayPick(index, player.getUUID())
                || isHeldBack(player.getUUID())) {
            return PickResult.REFUSED;
        }
        if (fromChat ? !withinRange(player) && !player.getUUID().equals(run.alwaysReaches()) : !withinReach(player)) {
            return PickResult.REFUSED;
        }
        if (!run.stillOffers(replies.get(index))) {
            return run.withdraw(this, index) ? PickResult.WITHDRAWN : PickResult.CLOSED;
        }
        open = false;
        picked = index;
        if (!run.picked(this, index, player)) {
            picked = -1; // the scene left the step first, or is ending: it closes the set unpicked
            return PickResult.CLOSED;
        }
        return PickResult.ACCEPTED;
    }

    /**
     * Whether a player is held back from the set: in a private copy with the speaker it hangs under, other than its own run.
     * The set lets them go on its next tick (see {@link #letGo}); until then a pick of theirs is refused, as a pick of a reply
     * not theirs is.
     */
    private boolean isHeldBack(UUID player) {
        SceneRun copy = engine.scenes().privateRunOf(under.speaker, player);
        return copy != null && copy != run;
    }

    /** Whether the player could hit the speaker, with the slack for lag: within reach of it, in its level. */
    private boolean withinReach(ServerPlayer player) {
        if (player.level() != under.level) {
            return false;
        }
        Optional<Entity> entity = under.speaker.entity();
        if (entity.isPresent()) {
            return player.isWithinEntityInteractionRange(entity.get(), REACH_SLACK);
        }
        Optional<BlockPos> block = under.speaker.block();
        if (block.isPresent()) {
            return player.isWithinBlockInteractionRange(block.get(), REACH_SLACK);
        }
        Optional<Vec3> point = under.speaker.point();
        return point.isPresent() && player.isWithinBlockInteractionRange(BlockPos.containing(point.get()), REACH_SLACK);
    }

    /** Whether the player is within the set's range of the speaker, in its level. */
    private boolean withinRange(ServerPlayer player) {
        Optional<Vec3> at = SpeakerPlaces.position(under.speaker);
        return player.level() == under.level && at.isPresent() && player.position().distanceToSqr(at.get()) <= range * range;
    }

    /**
     * Closes the set: picks find it closed, and each reader on protocol 6 still in the game who was shown it is told which
     * reply was picked, -1 if none was. Chat readers are sent nothing. Does nothing if it has closed already.
     */
    void close() {
        if (closed) {
            return;
        }
        forget();
        CloseRepliesPayload close = new CloseRepliesPayload(id, picked, under.place);
        PlayerList players = under.server.getPlayerList();
        for (UUID reader : bubbleReaders) {
            ServerPlayer player = players.getPlayer(reader);
            if (player != null && transport.protocol(player) >= BarksProtocol.SIXTH) {
                transport.send(player, close);
            }
        }
    }

    /**
     * Makes the set that continues this one without a reply withdrawn at its pick, which shows nothing until
     * {@link #showToReadersOf}: under a new id, with this set's run, speaker, asking line, range and audience, and its other
     * replies, in order. Each payload it sends names this set as the one it continues.
     *
     * @param index the reply withdrawn
     * @param id    the new set's id
     */
    ReplySet without(int index, int id) {
        List<BarkReply> others = new ArrayList<>(replies);
        others.remove(index);
        return new ReplySet(id, engine, transport, run, others, under, asking, range, audience, OptionalInt.of(this.id));
    }

    /**
     * Shows this set, which continues another (see {@link #without}), to that set's readers still in the game, at once and
     * whatever their range now, each in the form they were shown it: under the bubbles, naming the set it continues, so the
     * client puts it in that set's place with no close and no new arrival; or in chat, a fresh message whose clicks name this
     * set. The asking line isn't shown again. A player who comes into range later is shown it as any set, the asking line
     * first. A private copy's old set had its player alone among its readers, so this one goes to them alone too. A reader now
     * held back from it, in a private copy with its speaker begun on this tick, is told the old set closed, unpicked, instead,
     * and is shown this one as a late reader once their copy ends.
     *
     * @param old the set this one continues, which has closed sending nothing
     */
    void showToReadersOf(ReplySet old) {
        PlayerList players = under.server.getPlayerList();
        Set<UUID> heldBack = engine.scenes().privatePlayersOf(under.speaker, run);
        for (UUID reader : old.bubbleReaders) {
            if (closed) {
                return; // a value source ended the scene, which closed the set
            }
            ServerPlayer player = players.getPlayer(reader);
            if (player != null && heldBack.contains(reader)) {
                if (transport.protocol(player) >= BarksProtocol.SIXTH) {
                    transport.send(player, new CloseRepliesPayload(old.id, -1, under.place));
                }
            } else if (player != null) {
                readers.add(reader);
                showUnderTheBubble(player, false);
            }
        }
        for (UUID reader : old.chatReaders) {
            if (closed) {
                return;
            }
            ServerPlayer player = players.getPlayer(reader);
            if (player != null && !heldBack.contains(reader)) {
                readers.add(reader);
                showInChat(player, false);
            }
        }
    }

    /**
     * Closes the set sending nothing: as its scene is cancelled silently once the server has stopped, or as a set that continues
     * it takes its place.
     */
    void forget() {
        open = false;
        closed = true;
        engine.forget(this);
    }
}
