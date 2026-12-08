package net.slk.barks.client;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.effect.CustomMoves;
import net.slk.barks.client.motion.LineMotion;
import net.slk.barks.client.motion.ReplyMotion;
import net.slk.barks.client.render.ItemPictures;
import net.slk.barks.client.render.ReplyAim;
import net.slk.barks.core.ClientReplyService;
import net.slk.barks.core.markup.Glyph;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.network.CloseRepliesPayload;
import net.slk.barks.core.network.PickReplyPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.ShowRepliesPayload;
import org.jspecify.annotations.Nullable;

/**
 * The replies this client shows under bubbles, by set, on the bubbles' clock ({@link ClientBubbles#now()}). The server says
 * when a set shows and when it closes, with which reply picked; the client draws the replies (see
 * {@link net.slk.barks.client.render.ReplyLayout}) and turns the attack key on one into a pick ({@link #attack}), as it does a
 * client test's pick by id ({@link #pick(String, boolean)}). It backs the client API's test helper through {@link #SERVICE}.
 * A set's line that asks is kept showing while the set is open. Touched only on the client thread.
 *
 * <p>Replies are only for speakers in the world: a set under a screen spot, which the server never sends, is dropped. A
 * speaker shows one set at a time; a newer one replaces any still leaving. The sets are kept by id and by speaker, so the
 * renderer's ask for each speaker's set in every frame ({@link #under}) looks at no other set. At most
 * {@link ClientBubbles#MAX_SPEAKERS} sets are kept, so a server can't make the client keep, and draw in every frame, any
 * number of them: past that, the set shown longest ago is dropped, and its line that asks let go. A speaker
 * {@link ClientBubbles} drops, past the speakers it keeps, takes its set with it ({@link #forget}).
 */
public final class ClientReplies {
    /** How long hits on a set are ignored after a pick is sent, in ticks, unless the server closes it sooner. */
    public static final int PICK_PENDING_TICKS = 20;
    /**
     * The replies shown, as the client API's test helper lists and picks them: the loader glue sets it in
     * {@link net.slk.barks.core.ClientReplyServices} when the client starts.
     */
    public static final ClientReplyService SERVICE = new Service();

    /** The sets shown, by id, in the order they were shown, the one shown longest ago first. */
    private static final LinkedHashMap<Integer, ReplySet> SETS = new LinkedHashMap<>();
    /** The same sets by speaker, as a speaker shows one at a time: kept in step with {@link #SETS} wherever that changes. */
    private static final Map<ClientSpeaker, ReplySet> BY_SPEAKER = new HashMap<>();
    /** The picks sent since the game started, for tests. */
    private static int picksSent;
    /** Sends a pick to the server, or says it can't; none can be sent until the loader glue installs one. */
    private static Predicate<PickReplyPayload> pickSender = pick -> false;
    /** Whether the attack key's hold went to a reply: until it is let go, it reaches nothing else. */
    private static boolean holding;

    private ClientReplies() {}

    /** Where a set stands. */
    public enum State {
        /** Showing, and its replies may be picked. */
        OPEN,
        /**
         * A pick was sent, which the server hasn't answered: hits on the set are ignored for a while, and the reply clicked
         * ({@link ReplySet#pending}) stays whole.
         */
        PENDING,
        /** Closed with a reply picked, which shows shaded as it holds and fades; the others leave. */
        PICKED,
        /** Closed with none picked: every reply leaves. */
        CLOSED
    }

    /**
     * One reply, ready to draw: its id, its bubble, made as a line's is, and whether it is this player's to pick.
     *
     * @param id     the reply's id, as its conversation or scene names it; empty when the server sent none, as 0.16.0 doesn't
     * @param bubble the reply's bubble: a neutral speech bubble of its text, parsed with the reader's values, shown whole
     * @param mine   whether the server said this player may pick it
     */
    public record Reply(String id, ClientBubble bubble, boolean mine) {}

    /** One set of replies under a speaker, from its show until its last reply has left. */
    public static final class ReplySet {
        private final int id;
        private final ClientSpeaker speaker;
        private final int askingLineId;
        private final List<Reply> replies;
        private final long shownAt;
        private State state = State.OPEN;
        /** When the pick was sent, while pending; when the set closed, once closed. */
        private long stateAt;
        private int picked = -1;
        /** The index of the reply whose pick was sent, while pending; -1 otherwise. */
        private int pending = -1;

        ReplySet(int id, ClientSpeaker speaker, int askingLineId, List<Reply> replies, long shownAt) {
            this.id = id;
            this.speaker = speaker;
            this.askingLineId = askingLineId;
            this.replies = List.copyOf(replies);
            this.shownAt = shownAt;
        }

        /** The server's id of the set, which a pick names. */
        public int id() {
            return id;
        }

        /** The speaker the replies hang under. */
        public ClientSpeaker speaker() {
            return speaker;
        }

        /** The line that asks, as its show payload gave it; -1 for none. */
        public int askingLineId() {
            return askingLineId;
        }

        /** The replies, in order. */
        public List<Reply> replies() {
            return replies;
        }

        /** The client tick the set showed at: for a set that continues another, the tick that set showed at. */
        public long shownAt() {
            return shownAt;
        }

        /** Where the set stands. */
        public State state() {
            return state;
        }

        /**
         * Tells whether this player may pick a reply now: the server said it is theirs, and the set is open, not waiting for
         * the server's answer to a pick or closed. A spectator picks none, which the caller checks.
         *
         * @param index the reply's index in the set
         * @return true if it may be picked
         */
        public boolean pickable(int index) {
            return state == State.OPEN && replies.get(index).mine();
        }

        /** Whether the set has closed, picked or not, so its replies are leaving. */
        public boolean closed() {
            return state == State.PICKED || state == State.CLOSED;
        }

        /** The client tick the set closed at; only meaningful once {@link #closed()}. */
        public long closedAt() {
            return stateAt;
        }

        /** The index of the reply picked, once the set has closed with one; -1 otherwise. */
        public int picked() {
            return picked;
        }

        /**
         * Returns the reply whose pick was sent, which the server hasn't answered yet.
         *
         * @return its index while the set is {@link State#PENDING}; -1 otherwise
         */
        public int pending() {
            return pending;
        }

        /**
         * Sends a pick of a reply: the set is pending on it, and hits on it are ignored, until the server closes it or
         * {@link ClientReplies#PICK_PENDING_TICKS} go by unanswered.
         *
         * @param index the reply picked
         * @param now   the client tick the pick is sent at
         */
        void sendPick(int index, long now) {
            state = State.PENDING;
            pending = index;
            stateAt = now;
        }

        /**
         * Opens the set again if a pick sent {@link ClientReplies#PICK_PENDING_TICKS} ago is still unanswered, and forgets
         * the reply it was on. Any other set is left as it is.
         *
         * @param now the current client tick
         */
        void reopenIfUnanswered(long now) {
            if (state == State.PENDING && now - stateAt >= PICK_PENDING_TICKS) {
                state = State.OPEN;
                pending = -1;
            }
        }

        /**
         * Closes the set, as the server said, with a reply picked or none, and forgets any pick still pending.
         *
         * @param index the reply picked, one the set has; -1 for none
         * @param now   the client tick it closes at
         */
        void close(int index, long now) {
            state = index >= 0 ? State.PICKED : State.CLOSED;
            picked = index;
            pending = -1;
            stateAt = now;
        }

        /**
         * Returns the ticks since the set closed.
         *
         * @param now         the current client tick
         * @param partialTick how far into that tick
         * @return the ticks, with the partial tick; NaN while it is open
         */
        public float sinceClosed(long now, float partialTick) {
            return closed() ? now - stateAt + partialTick : Float.NaN;
        }

        /** Whether its last reply has left by a client tick. */
        boolean gone(long now) {
            return closed() && now - stateAt >= ReplyMotion.gone(picked >= 0);
        }
    }

    /**
     * Shows a set of replies the server offers, under its speaker's bubbles, and keeps the line that asks showing, if the
     * speaker shows it. Each reply's text is translated and parsed here with the values the server worked out for this
     * player, as a line's is, and wrapped as a line's is. A set with neither an entity nor a place, under a screen spot, with
     * no replies, or already shown, is dropped. It takes the place of any set its speaker shows (see
     * {@link #show(int, ClientSpeaker, int, List, OptionalInt)}).
     *
     * @param payload the server's show payload
     */
    public static void show(ShowRepliesPayload payload) {
        if (payload.entityId() == -1 && payload.place().isEmpty() || payload.replies().isEmpty()
                || SETS.containsKey(payload.setId())) {
            return;
        }
        ClientSpeaker speaker = ClientSpeaker.of(payload.entityId(), payload.place());
        if (speaker instanceof ClientSpeaker.OnScreen) {
            return;
        }
        SpeakerBubbles.Entry<ClientBubble> asking = ClientBubbles.entry(speaker, payload.askingLineId());
        // A reply fades with distance as the line that asks does; with none showing, it doesn't fade. It wears the skin that
        // line asks for, if any, so it hangs in the line's look.
        float range = asking == null ? Float.MAX_VALUE : asking.bubble().payload().range();
        Optional<Identifier> skin = asking == null ? Optional.empty() : asking.bubble().payload().skin();
        List<Reply> replies = new ArrayList<>(payload.replies().size());
        for (int index = 0; index < payload.replies().size(); index++) {
            ShowRepliesPayload.ReplyEntry entry = payload.replies().get(index);
            replies.add(new Reply(entry.id(), bubble(payload, index, entry, range, skin), entry.mine()));
        }
        show(payload.setId(), speaker, payload.askingLineId(), replies, payload.continues());
    }

    /**
     * Shows a set whose replies are made, in place of any set its speaker shows, and keeps the line that asks showing, if the
     * speaker shows it. The set it replaces goes at once, with no close, and its line that asks is released unless it is this
     * set's too. A set that continues the one it replaces, as the server sends when a reply is withdrawn at its pick, keeps that
     * set's arrival, so its replies don't pop in again; any other arrives now.
     *
     * @param id           the server's id of the set
     * @param speaker      the speaker the replies hang under
     * @param askingLineId the line that asks, as its show payload gave it; -1 for none
     * @param replies      the replies, in order
     * @param continues    the set this one continues, as its show payload names it; empty for none
     */
    static void show(int id, ClientSpeaker speaker, int askingLineId, List<Reply> replies, OptionalInt continues) {
        long now = ClientBubbles.now();
        long shownAt = now;
        ReplySet old = BY_SPEAKER.get(speaker);
        if (old != null) {
            remove(old);
            if (continues.isPresent() && old.id == continues.getAsInt()) {
                shownAt = old.shownAt;
            }
            if (old.askingLineId != askingLineId) {
                release(old, now);
            }
        }
        SpeakerBubbles.Entry<ClientBubble> asking = ClientBubbles.entry(speaker, askingLineId);
        if (asking != null) {
            asking.timeline().keep(now);
        }
        put(new ReplySet(id, speaker, askingLineId, replies, shownAt));
    }

    /**
     * Keeps a set as the newest, by id and by speaker alike, in place of any set its speaker shows and any with its id, which
     * go with no close. Past the {@link ClientBubbles#MAX_SPEAKERS} sets kept, the set shown longest ago is dropped too, by id
     * and by speaker, and its line that asks is let go, as a close lets it go, so the bubble doesn't stay up for good.
     */
    private static void put(ReplySet set) {
        ReplySet sameId = SETS.get(set.id);
        if (sameId != null) {
            remove(sameId);
        }
        ReplySet sameSpeaker = BY_SPEAKER.get(set.speaker);
        if (sameSpeaker != null) {
            remove(sameSpeaker);
        }
        SETS.put(set.id, set);
        BY_SPEAKER.put(set.speaker, set);
        while (SETS.size() > ClientBubbles.MAX_SPEAKERS) {
            ReplySet oldest = SETS.sequencedValues().getFirst();
            remove(oldest);
            release(oldest, ClientBubbles.now());
        }
    }

    /** Forgets a set, by id and by speaker alike. */
    private static void remove(ReplySet set) {
        SETS.remove(set.id, set);
        BY_SPEAKER.remove(set.speaker, set);
    }

    /**
     * Makes a reply's bubble, as a line's is made: a neutral speech bubble with no thinking, typing or hold, which shows its
     * text whole, at the asking line's range and asking for its skin, with no line id. It is never voiced or copied to the
     * chat. A text that wraps to more than {@link BubbleLayout#MAX_ROWS} rows is cut there, as a line's is.
     */
    private static ClientBubble bubble(ShowRepliesPayload payload, int index, ShowRepliesPayload.ReplyEntry entry, float range,
                                       Optional<Identifier> skin) {
        Font font = Minecraft.getInstance().font;
        BubbleLayout.Fitted<Style> fitted = BubbleLayout.fit(ClientBubbles.parse(entry.text(), entry.values()),
                glyph -> ItemPictures.advance(font, glyph), BubbleLayout.MAX_WIDTH);
        ParsedLine<Style> line = fitted.line();
        List<List<Glyph<Style>>> rows = fitted.rows();
        ShowBarkPayload shown = new ShowBarkPayload(payload.entityId(), -1, entry.text(), BarkShape.SPEECH,
                BarkEmotions.NEUTRAL.id(), Optional.empty(), 0, 0, 0, range, OptionalInt.empty(), false, Component.empty(),
                entry.values(), payload.place(), Optional.empty(), Optional.empty(), false, skin);
        TypingSchedule schedule = TypingSchedule.of(line.glyphs(), 0);
        return new ClientBubble(shown, line, List.of(), rows, schedule, motion(line, schedule), payload.setId() * 31 + index,
                BarkEmotions.NEUTRAL, Optional.empty(), new AtomicInteger(line.glyphs().size()));
    }

    /**
     * The motion of a reply's text: neutral, with no mod's move, as a reply's box keeps still. A tag effect in it was taken
     * out of its text as it was parsed, so its words show plain.
     *
     * @param line     the reply's text, parsed
     * @param schedule its typing schedule, which shows it whole
     * @return the motion
     */
    static LineMotion motion(ParsedLine<Style> line, TypingSchedule schedule) {
        // Replies keep still: no letter effect is called on them.
        return LineMotion.of(line.glyphs(), schedule, BarkEmotions.NEUTRAL, 0, 0, CustomMoves.NONE);
    }

    /**
     * Closes a set, as the server said: with the reply picked, which shades, or with none, and the line that asks is released,
     * leaving quickly as the next line arrives. A close for a set the client doesn't show, or has closed, is ignored, and so
     * is a picked index it doesn't have, which closes the set unpicked.
     *
     * @param payload the server's close payload
     */
    public static void close(CloseRepliesPayload payload) {
        ReplySet set = SETS.get(payload.setId());
        if (set == null || set.closed()) {
            return;
        }
        long now = ClientBubbles.now();
        boolean picked = payload.picked() >= 0 && payload.picked() < set.replies.size();
        set.close(picked ? payload.picked() : -1, now);
        release(set, now);
    }

    /** Releases a set's line that asks, if its speaker still shows it. */
    private static void release(ReplySet set, long now) {
        SpeakerBubbles.Entry<ClientBubble> asking = ClientBubbles.entry(set.speaker, set.askingLineId);
        if (asking != null) {
            asking.timeline().release(now);
        }
    }

    /**
     * Plays the sets on the client clock, after {@link ClientBubbles#tick}: a pick the server hasn't answered in
     * {@link #PICK_PENDING_TICKS} opens its set again, and a set whose last reply has left is dropped. The attack key let go
     * ends a hold that went to a reply. Called at the end of each client tick.
     *
     * @param minecraft the client
     */
    public static void tick(Minecraft minecraft) {
        if (!minecraft.options.keyAttack.isDown()) {
            holding = false;
        }
        if (minecraft.isPaused()) {
            return;
        }
        playSets(ClientBubbles.now());
    }

    /**
     * Plays the sets at a tick of the client clock, as {@link #tick} does at each tick the game isn't paused: a pick
     * unanswered for {@link #PICK_PENDING_TICKS} opens its set again, and a set whose last reply has left is dropped, from
     * the sets and from its speaker.
     *
     * @param now the client clock's tick
     */
    static void playSets(long now) {
        for (Iterator<ReplySet> it = SETS.values().iterator(); it.hasNext(); ) {
            ReplySet set = it.next();
            set.reopenIfUnanswered(now);
            if (set.gone(now)) {
                it.remove();
                BY_SPEAKER.remove(set.speaker, set);
            }
        }
    }

    /** For tests only: shows a set as it is made, with no payload to read, in place of any its speaker shows. */
    static void showForTests(ReplySet set) {
        put(set);
    }

    /**
     * Forgets the set a speaker shows, if any, with no close: as {@link ClientBubbles} drops the speaker, past the speakers it
     * keeps, and its bubbles with it.
     *
     * @param speaker the speaker
     */
    static void forget(ClientSpeaker speaker) {
        ReplySet set = BY_SPEAKER.get(speaker);
        if (set != null) {
            remove(set);
        }
    }

    /** Forgets every set, when the client leaves a server. */
    public static void clear() {
        SETS.clear();
        BY_SPEAKER.clear();
        holding = false;
    }

    /**
     * Forgets the sets of points and blocks, when the client changes level, as their bubbles are ({@link
     * ClientBubbles#levelChanged()}). An entity's sets stay. Called on the client thread, by the client's level-change event.
     */
    public static void levelChanged() {
        SETS.values().removeIf(set -> set.speaker instanceof ClientSpeaker.AtPoint || set.speaker instanceof ClientSpeaker.AtBlock);
        BY_SPEAKER.keySet().removeIf(speaker -> speaker instanceof ClientSpeaker.AtPoint || speaker instanceof ClientSpeaker.AtBlock);
    }

    /**
     * Returns the set a speaker shows, found by the speaker, as the renderer asks for each speaker in every frame.
     *
     * @param speaker the speaker
     * @return its set, open or leaving; null if it shows none
     */
    public static @Nullable ReplySet under(ClientSpeaker speaker) {
        return BY_SPEAKER.get(speaker);
    }

    /** Returns every set shown, by id, oldest first: a read-only view. */
    public static Map<Integer, ReplySet> all() {
        return Collections.unmodifiableMap(SETS);
    }

    /**
     * Returns every set shown, in ascending order of id, which is the order the server made them in.
     *
     * @return a new list of the sets, open or leaving
     */
    public static List<ReplySet> oldestFirst() {
        List<ReplySet> sets = new ArrayList<>(SETS.values());
        sets.sort(Comparator.comparingInt(ReplySet::id));
        return sets;
    }

    /**
     * Sets how picks go to the server. The loader glue installs a sender when the client starts, the one it sends the attack
     * key's picks with, which sends a pick when the server takes Barks's picks. The picks by id
     * ({@link #pick(String, boolean)}) go through it.
     *
     * @param sender sends a pick and returns true, or returns false when it can't be sent
     */
    public static void sendPicksWith(Predicate<PickReplyPayload> sender) {
        pickSender = Objects.requireNonNull(sender, "sender");
    }

    /**
     * Picks a shown reply by its id, for the client API's test helper, as the attack key on it would, with no aim and no
     * swing of the hand. Of the sets with a reply of that id that {@linkplain ReplySet#pickable may be picked}, the newest is
     * picked: its pick goes to the server through the {@linkplain #sendPicksWith sender}, and only once it is sent does the
     * set wait for the server's answer and the pick count in {@link #picksSent()}. A spectator picks nothing, as the attack
     * key sends nothing for one. Called on the client thread.
     *
     * @param id        the reply's id; an empty one, as a server older than 0.17.0 gives every reply, is refused before this
     * @param spectator whether the player is a spectator
     * @return {@code PICKED} if the pick was sent; {@code NOT_PICKABLE} if replies with the id are shown but none may be
     *         picked, or the sender couldn't send it, which leaves its set open; {@code NOT_SHOWN} if none is shown
     */
    public static ClientReplyService.PickResult pick(String id, boolean spectator) {
        boolean shown = false;
        for (ReplySet set : oldestFirst().reversed()) {
            for (int index = 0; index < set.replies.size(); index++) {
                if (!set.replies.get(index).id().equals(id)) {
                    continue;
                }
                shown = true;
                if (spectator || !set.pickable(index)) {
                    continue;
                }
                if (!pickSender.test(new PickReplyPayload(set.id, index))) {
                    return ClientReplyService.PickResult.NOT_PICKABLE;
                }
                set.sendPick(index, ClientBubbles.now());
                picksSent++;
                return ClientReplyService.PickResult.PICKED;
            }
        }
        return shown ? ClientReplyService.PickResult.NOT_PICKABLE : ClientReplyService.PickResult.NOT_SHOWN;
    }

    /** The replies shown, as the client API's test helper reads and picks them, with the player as the client has them. */
    private static final class Service implements ClientReplyService {
        @Override
        public boolean onClientThread() {
            return Minecraft.getInstance().isSameThread();
        }

        @Override
        public <T> List<T> shown(ShownReplyFactory<T> factory) {
            boolean spectator = spectator();
            List<T> shown = new ArrayList<>();
            for (ReplySet set : oldestFirst()) {
                for (int index = 0; index < set.replies.size(); index++) {
                    String id = set.replies.get(index).id();
                    String text = set.replies.get(index).bubble().line().plainText();
                    boolean pickable = !spectator && set.pickable(index);
                    shown.add(switch (set.speaker) {
                        case ClientSpeaker.OfEntity(int entity) ->
                                factory.make(id, text, pickable, OptionalInt.of(entity), Optional.empty(), Optional.empty());
                        case ClientSpeaker.AtBlock(BlockPos pos) ->
                                factory.make(id, text, pickable, OptionalInt.empty(), Optional.of(pos.immutable()), Optional.empty());
                        case ClientSpeaker.AtPoint(Vec3 point) ->
                                factory.make(id, text, pickable, OptionalInt.empty(), Optional.empty(), Optional.of(point));
                        // show() drops a set under a screen spot, which the server never sends.
                        case ClientSpeaker.OnScreen spot ->
                                throw new IllegalStateException("replies never hang under a screen spot: " + spot);
                    });
                }
            }
            return shown;
        }

        @Override
        public PickResult pick(String id) {
            return ClientReplies.pick(id, spectator());
        }

        /** Whether the player is a spectator, who picks no reply. */
        private static boolean spectator() {
            LocalPlayer player = Minecraft.getInstance().player;
            return player != null && player.isSpectator();
        }
    }

    /**
     * What the attack key does this tick, as a reply under the crosshair decides.
     *
     * @param kind what becomes of the attack
     * @param pick the pick to send, for {@link Kind#PICK}; null otherwise
     */
    public record Attack(Kind kind, @Nullable PickReplyPayload pick) {
        /** Goes on as usual. */
        static final Attack PASS = new Attack(Kind.PASS, null);
        /** Is cancelled. */
        static final Attack SWALLOW = new Attack(Kind.SWALLOW, null);

        /** What becomes of an attack. */
        public enum Kind {
            /** No reply takes it: it goes on as usual, to whatever vanilla has under the crosshair. */
            PASS,
            /** A reply takes it, and nothing else does: it is cancelled. */
            SWALLOW,
            /** It picks a reply of the player's: the pick is sent, and the attack is cancelled. */
            PICK
        }
    }

    /**
     * Decides what the attack key does this tick, by the reply under the crosshair in the last frame ({@link ReplyAim}), at
     * any distance, as {@link #takes} decides. A reply within reach that the player sees ({@link ReplyAim#seen}) takes
     * it over any block under the crosshair, in front of the reply or behind it, as one it is drawn inside. Over an entity,
     * only one the click would pick does ({@link #pickable}), so a mob in front of someone else's reply, or of one waiting
     * for the server, still gets the hit. Any other reply the player sees takes it unless vanilla's own target, other than
     * its speaker, is nearer the camera than the reply's plane along the crosshair ({@link #nearer}). A reply the player
     * doesn't see, hidden behind a block on a server that forbids see-through, never takes it, even behind its own speaker's
     * block.
     * <ul>
     *   <li>{@code PASS}, with no reply aimed at, or none that takes the attack: it goes on as usual;</li>
     *   <li>{@code PICK}, on a fresh click on a reply of the player's within reach, in an open set: the set waits for the
     *       server's answer, ignoring hits for {@link #PICK_PENDING_TICKS};</li>
     *   <li>{@code SWALLOW} on any other reply that takes it: someone else's, one out of reach, one of a set waiting for the
     *       server or closed, or with the key held down.</li>
     * </ul>
     * A fresh click a reply takes, picking or not, swings the player's main hand, and the key held down after it reaches
     * nothing else until it is let go, even once the crosshair is off the reply: holding attack on a reply never mines or hits.
     * So a reply out of reach, which a player's block reach may pass, never lets a hit through to a block behind it, and a
     * block a reply is drawn inside isn't mined while the key stays down after the pick.
     *
     * <p>A spectator's attack always goes on as usual, as it spectates what is under the crosshair: it is {@code PASS}, and
     * ends a hold that went to a reply before the player became a spectator.
     *
     * @param minecraft  the client
     * @param player     the player
     * @param clickCount how many times the key was pressed this tick; 0 while it is held down
     * @return what the attack does
     */
    public static Attack attack(Minecraft minecraft, LocalPlayer player, int clickCount) {
        if (player.isSpectator()) {
            holding = false;
            return Attack.PASS;
        }
        boolean fresh = clickCount > 0;
        if (!fresh && holding) {
            return Attack.SWALLOW;
        }
        ReplyAim.Aimed aimed = ReplyAim.last();
        ReplySet set = aimed == null ? null : SETS.get(aimed.setId());
        if (aimed == null || set == null || !takes(minecraft, aimed, set)) {
            holding = false;
            return Attack.PASS;
        }
        if (!fresh) {
            return Attack.SWALLOW;
        }
        holding = true;
        player.swing(InteractionHand.MAIN_HAND, player.getItemInHand(InteractionHand.MAIN_HAND).getAttackAnimation(), false);
        if (!pickable(aimed, set)) {
            return Attack.SWALLOW;
        }
        set.sendPick(aimed.index(), ClientBubbles.now());
        picksSent++;
        return new Attack(Attack.Kind.PICK, new PickReplyPayload(set.id, aimed.index()));
    }

    /**
     * Returns whether the attack key would go to a reply now, as {@link #attack} decides, without pressing it: held down
     * after a reply took it, or a click on the reply under the crosshair that would take it ({@link #takes}). A spectator's
     * never does. While it would, vanilla's outline of the block under the crosshair is hidden, so no block is marked that
     * a click wouldn't reach. Called on the client thread, in each frame.
     *
     * @param minecraft the client
     * @return true if a reply would take the attack
     */
    public static boolean takesTheAttack(Minecraft minecraft) {
        LocalPlayer player = minecraft.player;
        if (player == null || player.isSpectator()) {
            return false;
        }
        if (holding && minecraft.options.keyAttack.isDown()) {
            return true;
        }
        ReplyAim.Aimed aimed = ReplyAim.last();
        ReplySet set = aimed == null ? null : SETS.get(aimed.setId());
        return aimed != null && set != null && takes(minecraft, aimed, set);
    }

    /**
     * Whether the reply aimed at takes the attack: never unseen; within reach, over any block, and over an entity if the
     * click would pick it; otherwise unless vanilla's own target is nearer ({@link #nearer}). Whether it is seen, where its
     * plane is and what vanilla's pick hit are all read along the line of sight vanilla's pick cast at this tick, before
     * the attack key was read ({@link ReplyAim#depth}). Whether it is seen, which may cast a ray, is asked last, once the
     * rest hasn't already said no.
     */
    private static boolean takes(Minecraft minecraft, ReplyAim.Aimed aimed, ReplySet set) {
        HitResult hit = minecraft.hitResult;
        boolean onAnEntity = hit != null && hit.getType() == HitResult.Type.ENTITY;
        boolean wins = aimed.withinReach() && (!onAnEntity || pickable(aimed, set));
        if (!wins && nearer(minecraft, aimed, set.speaker)) {
            return false; // vanilla's own target is nearer, and gets the attack
        }
        return ReplyAim.seen(minecraft, aimed); // hidden by a block or lava in front, its speaker's own included, it takes nothing
    }

    /** Whether a click on the reply aimed at picks it: the player's own, within reach, while its set is open. */
    private static boolean pickable(ReplyAim.Aimed aimed, ReplySet set) {
        return set.state == State.OPEN && aimed.mine() && aimed.withinReach();
    }

    /**
     * Whether what vanilla has under the crosshair is nearer the camera than the reply aimed at, so the attack is for it: a
     * block or an entity, but not the reply's own speaker, which the attack never reaches through its replies. Both are
     * measured along the line of sight vanilla's pick cast at this tick: the reply as far as where it meets the reply's plane
     * ({@link ReplyAim#depth}), and vanilla's target as far as where it meets that ({@link ReplyAim#distance}).
     */
    private static boolean nearer(Minecraft minecraft, ReplyAim.Aimed aimed, ClientSpeaker speaker) {
        HitResult hit = minecraft.hitResult;
        if (hit == null || hit.getType() == HitResult.Type.MISS) {
            return false;
        }
        boolean own = switch (speaker) {
            case ClientSpeaker.OfEntity(int id) -> hit instanceof EntityHitResult entity && entity.getEntity().getId() == id;
            case ClientSpeaker.AtBlock(BlockPos pos) -> hit instanceof BlockHitResult block && block.getBlockPos().equals(pos);
            default -> false;
        };
        return !own && ReplyAim.distance(minecraft, hit.getLocation()) < ReplyAim.depth(minecraft, aimed);
    }

    /**
     * For tests only: how many picks this client has sent since the game started, by the attack key and by id.
     *
     * @return the number of picks
     */
    public static int picksSent() {
        return picksSent;
    }
}
