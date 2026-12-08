package net.slk.barks.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.function.Function;
import java.util.function.Predicate;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.slk.barks.core.data.RoleSpec;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.data.TriggerTemplate;
import net.slk.barks.core.trigger.TriggerRule;
import org.jspecify.annotations.Nullable;

/**
 * A trigger made in Java: what makes an NPC, a place or the world start a conversation, a scene or a line, as a trigger file
 * does, with its checks, its place and what it plays written in Java. Start a builder with the event it fires on, say which
 * NPC it is about and when it may fire, end with what it plays, and register it under an id with
 * {@link BarkTriggers#register}:
 *
 * <pre>{@code
 * BarkTriggers.register(Identifier.fromNamespaceAndPath("mymod", "smith_greet"),
 *         BarkTrigger.onRightClick().who(EntityTypes.VILLAGER, "smith").check(MyQuests::started)
 *                 .talks(context -> MyTalks.greeting(context.npc().orElseThrow(), context.player().orElseThrow())));
 * }</pre>
 *
 * <p>It fires as a trigger file with the same keys does:
 * <ul>
 * <li>A right-click, coming near, a place, an advancement and an event always have a player; a hurt and a death have one
 * when a player dealt the blow; idle chatter, night falling, day breaking and the rain starting or stopping never have one.
 * With no player, its checks don't hold.</li>
 * <li>An event tries its triggers by {@link Builder#priority priority}, high first; then by how closely their {@code who}
 * names the NPC (a type and a tag, then one of them, then none); then by their number of checks, more first, each
 * {@link Builder#check check} counting as one; then by id. The first that may fire and starts what it plays wins.</li>
 * <li>It may not fire when a check doesn't hold, when its {@link Builder#once once} is used, when its
 * {@link Builder#waitTicks wait} hasn't passed, or, for a right-click, when the player is sneaking and it
 * {@link Builder#sneakSkips skips sneaking}. An NPC in a shared scene or conversation skips every trigger whose start would
 * be shared, and an NPC the trigger's player has a {@link BarkScene#perPlayer() private copy} with skips every trigger fired
 * for them; another player's private copy leaves it free. An {@link #onDeath()} trigger is skipped for neither: its line is
 * said from a point where the NPC died, which no scene or copy holds. A trigger whose conversation or scene is per player
 * may still fire through a shared one, for a player who has nothing with the NPC: one that builds it with a function runs
 * the function, and a shared result is then refused, as busy. An NPC that is speaking, but for its private copies, skips idle
 * chatter and the world's events: a line of its that waits for the players in its private copies, as only they would see
 * it, counts, so chatter never piles up behind it.</li>
 * <li>A start that is refused passes the event on to the next trigger, and is logged once for each reason. A start is refused
 * when:
 * <ul>
 * <li>a role can't be filled;</li>
 * <li>the player is already in a conversation, but for a {@code right_click} trigger's start, which ends theirs as
 * {@link BarkOutcome#PLAYER_LEFT PLAYER_LEFT} once nothing else refuses it (see below);</li>
 * <li>for a data file's conversation, it is still starting for the player: it ended as it started, and the trigger fired
 * inside that end, on an event its {@code on_end} or a {@link BarkEvents.ConversationEnded} listener fired;</li>
 * <li>for a shared conversation, the player is in a private copy with one of its speakers, which would hide it from them;</li>
 * <li>a speaker is busy for it: for a shared start, in a shared scene or conversation; for a private copy, in another scene or
 * conversation of the player's.</li>
 * </ul>
 * A {@code right_click} trigger's start that only the player's own conversation, or a private copy of theirs, refuses
 * switches the player to it instead: once nothing else refuses it, those that keep it from them end as
 * {@link BarkOutcome#PLAYER_LEFT PLAYER_LEFT}, as walking away ends a conversation, and it starts in their place.
 * {@code once} and {@code wait} are used only as what it plays starts: the firing of a trigger with either is remembered in
 * the NPC's memory of the player, or the player's shared memory for a {@link Builder#shared shared} trigger or one with no
 * NPC, as {@code /bark memory} shows. A trigger with neither leaves nothing in memory.</li>
 * <li>A conversation or scene it starts holds its NPC until it ends: every player's plain right-click on that NPC is taken,
 * or, for a private copy, its player's alone. A sneaking one goes on to its usual action, such as trading, while it plays on,
 * unless the trigger is a right-click's that doesn't {@link Builder#sneakSkips skip sneaking}: then that is taken too. Only
 * what a trigger starts holds clicks: a conversation or scene started with
 * {@link Barks#talk(BarkConversation, ServerPlayer) Barks.talk}, {@link Barks#play(BarkScene) Barks.play} or a command, shared
 * or a private copy, leaves them alone. While a shared one a trigger started holds the NPC, a plain click tries only the NPC's
 * triggers that would start the player's private copy. It waits a minute (1200 ticks) at most for a reply at a moment or
 * waiting step that offers replies and has no time limit or timeout of its own, and then ends
 * {@link BarkOutcome#CANCELLED CANCELLED}, so a player who never answers doesn't hold the NPC for good. Its line replaces what
 * the NPC is saying, unless that is its own line still showing, which is left to finish, and ends no private copy; idle
 * chatter and the world's events wait for a quiet NPC instead.</li>
 * </ul>
 *
 * <p>A trigger file with the same id replaces it, and so does one with {@code "enabled": false}, which switches it off: the
 * reload logs that as an override of a Java registration.
 *
 * <p>The builder refuses, with {@link IllegalStateException}, what a trigger file can't say: checks, {@code once} and a
 * conversation on an event that never has a player; anything but {@link Builder#says says} on a death; sneaking and a
 * hand-off on anything but a right-click; a play with no {@code who} on an event about an NPC, unless it plays a file's role,
 * whose match stands for {@code who}; and a line with no {@code who} on a place or an advancement, as nothing else could say
 * it.
 *
 * <p>A function given to {@link Builder#talks(Function) talks}, {@link Builder#plays(Function) plays} or
 * {@link Builder#says says} builds what plays for each firing, from what it is told of it ({@link Context}). It may give null,
 * and then nothing plays, as if the checks had failed: the event passes on to the next trigger. A check, a place or a
 * function that throws counts as not holding, or as giving null; the error is logged once for the trigger, until the data
 * reloads.
 *
 * <p>Threads: making a trigger touches no world, so it may happen on any thread, in a common initializer as well as later.
 * Its checks, its place and its functions are called on the server thread as it fires. A trigger is immutable, and may be
 * registered under several ids.
 */
public final class BarkTrigger {
    /**
     * The most a trigger's {@link Builder#distance distance} may be, in blocks: 128. A trigger file's {@code distance}, and the
     * {@code search_distance} of a scene or conversation file, are held to it too.
     */
    public static final double MAX_DISTANCE = 128;

    /** Makes the trigger's rule for the id it is registered under. */
    private final Function<Identifier, TriggerRule> rule;

    private BarkTrigger(Function<Identifier, TriggerRule> rule) {
        this.rule = rule;
    }

    /** The trigger as Barks fires it, under the id {@link BarkTriggers#register} gives it. */
    TriggerRule rule(Identifier id) {
        return rule.apply(Objects.requireNonNull(id, "id"));
    }

    /**
     * Starts a trigger that fires as a player right-clicks an NPC that matches its {@code who}. It always has a player.
     *
     * @return a builder
     */
    public static Builder onRightClick() {
        return new Builder(TriggerOn.RIGHT_CLICK);
    }

    /**
     * Starts a trigger that fires as an NPC that matches its {@code who} comes within this distance of a player, for that
     * player and NPC. It may fire for them again once the player has been farther than the distance and two blocks more. It
     * always has a player.
     *
     * @param blocks the distance, in blocks, at most {@link #MAX_DISTANCE}
     * @return a builder
     * @throws IllegalArgumentException if {@code blocks} isn't positive and finite, or is more than 128
     */
    public static Builder onNear(double blocks) {
        return new Builder(TriggerOn.NEAR).distance(blocks);
    }

    /**
     * Starts a trigger that fires as a player walks into a place: a check that finds the test holding, where the player's last
     * check found it not holding. Each player is checked every 10 ticks, and the first check after they join, respawn or
     * change dimension only records. Its NPC, if it has {@code who}, is the nearest free match within its distance of the
     * player; with no {@code who}, it plays with no NPC. It always has a player.
     *
     * @param inside tells whether a player is in the place, as each check asks; one that throws counts as false
     * @return a builder
     * @throws NullPointerException if {@code inside} is null
     */
    public static Builder onEntering(Predicate<ServerPlayer> inside) {
        Objects.requireNonNull(inside, "inside");
        return new Builder(TriggerOn.PLACE, OptionalLong.empty(), Optional.of(inside), Optional.empty(), Optional.empty());
    }

    /**
     * Starts a trigger that fires as an NPC that matches its {@code who} is hurt. It has a player when a player dealt the
     * blow.
     *
     * @return a builder
     */
    public static Builder onHurt() {
        return new Builder(TriggerOn.HURT);
    }

    /**
     * Starts a trigger that fires as an NPC that matches its {@code who} dies. It says only a line, from a point where the NPC
     * died, at its eyes. It has a player when a player dealt the blow.
     *
     * @return a builder
     */
    public static Builder onDeath() {
        return new Builder(TriggerOn.DEATH);
    }

    /**
     * Starts a trigger of idle chatter: every NPC that matches its {@code who} within its distance of any player has a line due
     * every so often, at a random point between half and one and a half intervals after the last, the first within one
     * interval of the NPC being found. It never has a player.
     *
     * @param everyTicks the interval, in ticks
     * @return a builder
     * @throws IllegalArgumentException if {@code everyTicks} isn't above zero
     */
    public static Builder onIdle(int everyTicks) {
        if (everyTicks <= 0) {
            throw new IllegalArgumentException("an idle trigger's interval must be above zero, or it would fire on every check, not "
                    + everyTicks);
        }
        return new Builder(TriggerOn.IDLE, OptionalLong.of(everyTicks), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * Starts a trigger that fires as it gets dark outside in a level, through the nearest free NPC that matches its
     * {@code who} within its distance of each player there. It never has a player.
     *
     * @return a builder
     */
    public static Builder onNightfall() {
        return new Builder(TriggerOn.NIGHTFALL);
    }

    /**
     * Starts a trigger that fires as it gets light outside in a level, as {@link #onNightfall()} does as it gets dark. It never
     * has a player.
     *
     * @return a builder
     */
    public static Builder onDaybreak() {
        return new Builder(TriggerOn.DAYBREAK);
    }

    /**
     * Starts a trigger that fires as it starts raining in a level, as {@link #onNightfall()} does as it gets dark. It never
     * has a player.
     *
     * @return a builder
     */
    public static Builder onRainStarts() {
        return new Builder(TriggerOn.RAIN_STARTS);
    }

    /**
     * Starts a trigger that fires as it stops raining in a level, as {@link #onNightfall()} does as it gets dark. It never has
     * a player.
     *
     * @return a builder
     */
    public static Builder onRainStops() {
        return new Builder(TriggerOn.RAIN_STOPS);
    }

    /**
     * Starts a trigger that fires as a player earns an advancement: a check, every 10 ticks, that finds it done where the
     * last found it not done. Its NPC, if it has {@code who}, is the nearest free match within its distance of the player; a
     * line needs one, as nothing else could say it. It always has a player.
     *
     * @param advancement the advancement's id
     * @return a builder
     * @throws NullPointerException if {@code advancement} is null
     */
    public static Builder onAdvancement(Identifier advancement) {
        Objects.requireNonNull(advancement, "advancement");
        return new Builder(TriggerOn.ADVANCEMENT, OptionalLong.empty(), Optional.empty(), Optional.of(advancement), Optional.empty());
    }

    /**
     * Starts a trigger that fires as a mod fires an event for a player, with {@link BarkTriggers#fire}, or a map does with
     * {@code /bark fire}. With {@code who}, it plays through the NPC named, or with none named the nearest free match within
     * its distance of the player; a line with no {@code who} is said by the NPC named. It always has a player.
     *
     * @param event the event's id, like {@code mymod:quest_done}
     * @return a builder
     * @throws NullPointerException if {@code event} is null
     */
    public static Builder onEvent(Identifier event) {
        Objects.requireNonNull(event, "event");
        return new Builder(TriggerOn.EVENT, OptionalLong.empty(), Optional.empty(), Optional.empty(), Optional.of(event));
    }

    /**
     * What a trigger's function is told of the firing it builds for. It is told on the server thread, as the trigger fires.
     *
     * <p>Not intended to be implemented outside Barks.
     */
    public interface Context {
        /**
         * Gives the trigger's id, as it was registered.
         *
         * @return the id
         */
        Identifier trigger();

        /**
         * Gives the level the trigger fires in: its NPC's, or its player's when it has no NPC.
         *
         * @return the level
         */
        ServerLevel level();

        /**
         * Gives the player the trigger fires for: always there for a right-click, coming near, a place, an advancement and an
         * event; for a hurt or a death, there when a player dealt the blow; never there for idle chatter and the world's
         * events.
         *
         * @return the player, or empty if the firing has none
         */
        Optional<ServerPlayer> player();

        /**
         * Gives the NPC the trigger is about: the one clicked, come near, hurt or dead, the one chattering or remarking on the
         * world, or the nearest match for a place, an advancement or an event, or an event's NPC named.
         *
         * @return the NPC, or empty if the trigger has no {@code who} and the firing has none
         */
        Optional<Entity> npc();
    }

    /**
     * Builds a trigger: who it is about and when it may fire, then what it plays, which ends it. Each method but the last
     * changes the builder and gives it back. One that the trigger's event can't have throws {@link IllegalStateException},
     * as a trigger file with that key is refused.
     */
    public static final class Builder {
        private final TriggerOn on;
        private final OptionalLong everyTicks;
        private final Optional<Predicate<ServerPlayer>> place;
        private final Optional<Identifier> advancement;
        private final Optional<Identifier> event;
        private Optional<String> tag = Optional.empty();
        private Optional<Identifier> type = Optional.empty();
        private double distance;
        private final List<Predicate<ServerPlayer>> checks = new ArrayList<>();
        private int priority;
        private boolean once;
        private OptionalLong waitTicks = OptionalLong.empty();
        private boolean shared;
        private boolean sneakSkips = true;
        private boolean handOff;

        private Builder(TriggerOn on) {
            this(on, OptionalLong.empty(), Optional.empty(), Optional.empty(), Optional.empty());
        }

        private Builder(TriggerOn on, OptionalLong everyTicks, Optional<Predicate<ServerPlayer>> place, Optional<Identifier> advancement,
                Optional<Identifier> event) {
            this.on = on;
            this.everyTicks = everyTicks;
            this.place = place;
            this.advancement = advancement;
            this.event = event;
            this.distance = on.defaultDistance();
        }

        /**
         * Makes the trigger about NPCs of a type, of any tag. It replaces any {@code who} given before.
         *
         * @param type the NPC's type, like {@code EntityTypes.VILLAGER}
         * @return this builder
         * @throws NullPointerException if {@code type} is null
         * @throws IllegalArgumentException if {@code type} is the player's: a trigger never matches a player, which is who it is
         *     for
         */
        public Builder who(EntityType<?> type) {
            this.type = Optional.of(npcType(type));
            this.tag = Optional.empty();
            return this;
        }

        /**
         * Makes the trigger about NPCs with a tag, as {@code /tag} gives one, of any type but a player. It replaces any
         * {@code who} given before.
         *
         * @param tag the tag
         * @return this builder
         * @throws NullPointerException if {@code tag} is null
         * @throws IllegalArgumentException if {@code tag} is blank
         */
        public Builder who(String tag) {
            this.tag = Optional.of(name(tag, "tag"));
            this.type = Optional.empty();
            return this;
        }

        /**
         * Makes the trigger about NPCs of a type with a tag. It replaces any {@code who} given before.
         *
         * @param type the NPC's type, like {@code EntityTypes.VILLAGER}
         * @param tag the tag
         * @return this builder
         * @throws NullPointerException if an argument is null
         * @throws IllegalArgumentException if {@code type} is the player's, or {@code tag} is blank
         */
        public Builder who(EntityType<?> type, String tag) {
            Identifier key = npcType(type);
            this.tag = Optional.of(name(tag, "tag"));
            this.type = Optional.of(key);
            return this;
        }

        /**
         * Sets how far from the player the NPC may be, in blocks: for coming near, the distance it comes within; for a place,
         * an advancement, an event and the world's events, how far its NPC is looked for; for idle chatter, how near a player
         * must be. It is 5 for coming near and 16 otherwise unless set, and at most {@link BarkTrigger#MAX_DISTANCE}, 128.
         *
         * @param blocks the distance
         * @return this builder
         * @throws IllegalArgumentException if {@code blocks} isn't positive and finite, or is more than 128
         */
        public Builder distance(double blocks) {
            if (!(blocks > 0) || Double.isInfinite(blocks)) {
                throw new IllegalArgumentException("a distance must be positive, not " + blocks);
            }
            if (blocks > MAX_DISTANCE) {
                throw new IllegalArgumentException("a distance must be at most 128 blocks, not " + blocks);
            }
            this.distance = blocks;
            return this;
        }

        /**
         * Adds a check of the player, which must hold for the trigger to fire; with several, all must. Each counts as one of
         * its checks in the order triggers are tried.
         *
         * @param check asked of the player each time the trigger could fire, on the server thread: true lets it fire. One that
         *     throws counts as false.
         * @return this builder
         * @throws NullPointerException if {@code check} is null
         * @throws IllegalStateException if the trigger's event never has a player
         */
        public Builder check(Predicate<ServerPlayer> check) {
            Objects.requireNonNull(check, "check");
            needsAPlayer("checks");
            checks.add(check);
            return this;
        }

        /**
         * Sets the trigger's priority: among the triggers an event tries, the higher is tried first. It is 0 unless set.
         *
         * @param priority the priority
         * @return this builder
         */
        public Builder priority(int priority) {
            this.priority = priority;
            return this;
        }

        /**
         * Makes the trigger fire only once for each player: for each NPC, or once in all with {@link #shared()}. It is used
         * up only as what it plays starts.
         *
         * @return this builder
         * @throws IllegalStateException if the trigger's event never has a player, as once is counted per player
         */
        public Builder once() {
            needsAPlayer("once: that is counted per player");
            this.once = true;
            return this;
        }

        /**
         * Sets how long after it fires the trigger waits before it may fire again for the same player and NPC, in game time;
         * with no player, for the same NPC, until the server stops.
         *
         * @param ticks the wait, in ticks
         * @return this builder
         * @throws IllegalArgumentException if {@code ticks} is negative, or too long to count
         */
        public Builder waitTicks(long ticks) {
            if (ticks < 0 || ticks > Long.MAX_VALUE / 2) {
                throw new IllegalArgumentException("a wait is from 0 ticks to " + Long.MAX_VALUE / 2 + ", not " + ticks);
            }
            this.waitTicks = OptionalLong.of(ticks);
            return this;
        }

        /**
         * Counts {@link #once()} and {@link #waitTicks} in the player's shared memory, for all NPCs at once, not in each NPC's
         * memory of the player.
         *
         * @return this builder
         */
        public Builder shared() {
            this.shared = true;
            return this;
        }

        /**
         * Sets whether a sneaking player's right-click passes the trigger by, as it does unless set to false. It also sets
         * whether such a click passes the NPC that the trigger's conversation or scene holds, on to its usual action.
         *
         * @param skips true to pass it by, false to fire it all the same
         * @return this builder
         * @throws IllegalStateException if the trigger isn't a right-click's
         */
        public Builder sneakSkips(boolean skips) {
            onlyARightClick("sneaking");
            this.sneakSkips = skips;
            return this;
        }

        /**
         * Lets the right-click go on to its usual action, such as trading: a line is said, and the click goes on at once; a
         * conversation or scene goes on to it as it ends {@link BarkOutcome#FINISHED}, if the player is still within reach.
         *
         * @return this builder
         * @throws IllegalStateException if the trigger isn't a right-click's
         */
        public Builder handOff() {
            onlyARightClick("a hand-off");
            this.handOff = true;
            return this;
        }

        /**
         * Makes the trigger play a data file's conversation, with the trigger's player, its NPC playing a role. With no
         * {@code who}, the role's match stands for it, as in a trigger file. The conversation is the one loaded as it starts,
         * and one for one player ({@code "audience": "player"}) plays as the player's private copy.
         *
         * @param conversation the conversation's id
         * @param role the role the NPC plays
         * @return the trigger
         * @throws NullPointerException if an argument is null
         * @throws IllegalArgumentException if {@code role} is blank
         * @throws IllegalStateException if the trigger's event never has a player, or is a death
         */
        public BarkTrigger talks(Identifier conversation, String role) {
            Objects.requireNonNull(conversation, "conversation");
            String name = name(role, "role");
            needsAPlayer("a conversation: it plays a scene or a line");
            notADeath();
            return build(new TriggerRule.Play.FileConversation(conversation, Optional.of(name)));
        }

        /**
         * Makes the trigger play a data file's scene, its NPC playing a role, its other roles filled around the player, or
         * around the NPC with no player. With no {@code who}, the role's match stands for it, as in a trigger file. A scene
         * for one player ({@code "audience": "player"}) plays as the player's private copy, and is refused with no player: on
         * an event that never has one, it never starts, which is logged as the triggers are indexed.
         *
         * @param scene the scene's id
         * @param role the role the NPC plays
         * @return the trigger
         * @throws NullPointerException if an argument is null
         * @throws IllegalArgumentException if {@code role} is blank
         * @throws IllegalStateException if the trigger's event is a death
         */
        public BarkTrigger plays(Identifier scene, String role) {
            Objects.requireNonNull(scene, "scene");
            String name = name(role, "role");
            notADeath();
            return build(new TriggerRule.Play.FileScene(scene, Optional.of(name)));
        }

        /**
         * Makes the trigger play a conversation it builds for each firing, with the firing's player, a
         * {@link BarkConversation.Builder#perPlayer() per-player} one as the player's private copy. It is started as a file's
         * is: refused, passing the event on, if the player is in a conversation already, or, for a shared one, in a private copy
         * with one of its speakers, which would hide it from them; or if one of its speakers is busy: for a shared one, in a
         * shared scene or conversation; for a private copy, in another scene or conversation of the player's. A shared one is
         * refused too for a right-click on an NPC that a shared conversation or scene a trigger started holds, where only
         * a private copy may start. But a right-click's start that only the player's own conversation, or a private copy of
         * theirs, refuses ends those as {@link BarkOutcome#PLAYER_LEFT PLAYER_LEFT} once nothing else refuses it, and
         * starts in their place, as a file's does (see {@link BarkTrigger}).
         *
         * @param talks builds the conversation from what it is told of the firing, or gives null to play nothing
         * @return the trigger
         * @throws NullPointerException if {@code talks} is null
         * @throws IllegalStateException if the trigger's event never has a player, or is a death, or is about an NPC and the
         *     trigger has no {@code who}
         */
        public BarkTrigger talks(Function<Context, @Nullable BarkConversation> talks) {
            Objects.requireNonNull(talks, "talks");
            needsAPlayer("a conversation: it plays a scene or a line");
            notADeath();
            needsWho();
            return build(new TriggerRule.Play.JavaConversation(talks));
        }

        /**
         * Makes the trigger play a scene it builds for each firing, a {@link BarkScene.Builder#perPlayer() per-player} one as
         * the firing's player's private copy. It is started as a file's is: refused, passing the event on, if one of its
         * speakers is busy, as for {@link #talks(Function)}, if it is per player and the firing has no player, or if it is
         * shared and the firing is a right-click through a trigger's shared hold, as for {@code talks}. A right-click's start
         * whose speaker only the player's own conversation, or a private copy of theirs, keeps busy ends those as
         * {@link BarkOutcome#PLAYER_LEFT PLAYER_LEFT} once nothing else refuses it, and starts, as for {@code talks}.
         *
         * @param plays builds the scene from what it is told of the firing, or gives null to play nothing
         * @return the trigger
         * @throws NullPointerException if {@code plays} is null
         * @throws IllegalStateException if the trigger's event is a death, or is about an NPC and the trigger has no
         *     {@code who}
         */
        public BarkTrigger plays(Function<Context, @Nullable BarkScene> plays) {
            Objects.requireNonNull(plays, "plays");
            notADeath();
            needsWho();
            return build(new TriggerRule.Play.JavaScene(plays));
        }

        /**
         * Makes the trigger say a line it builds for each firing, as a trigger file's lines are said: by the NPC, from where
         * its eyes were for a death, or by an event's NPC named. It replaces what the NPC is saying, whatever the line's own
         * {@link Bark.Builder#interrupt(boolean) interrupt}, except for idle chatter and the world's events, which wait for a
         * quiet NPC; and while the trigger's own line still shows, it is left to finish and nothing new is built.
         *
         * @param says builds the line from what it is told of the firing, or gives null to say nothing
         * @return the trigger
         * @throws NullPointerException if {@code says} is null
         * @throws IllegalStateException if the trigger has no {@code who} and its event is about an NPC, or is a place or an
         *     advancement, as nothing else could say the line
         */
        public BarkTrigger says(Function<Context, @Nullable Bark> says) {
            Objects.requireNonNull(says, "says");
            needsWho();
            if ((on == TriggerOn.PLACE || on == TriggerOn.ADVANCEMENT) && tag.isEmpty() && type.isEmpty()) {
                throw new IllegalStateException(on.withArticle() + " trigger's line needs who: nothing else could say it");
            }
            return build(new TriggerRule.Play.JavaLine(says));
        }

        /**
         * The trigger as it is now, playing this: the builder may change after, and the trigger won't, nor keep the builder.
         */
        private BarkTrigger build(TriggerRule.Play play) {
            TriggerOn on = this.on;
            Optional<RoleSpec.Match> who = tag.isEmpty() && type.isEmpty() ? Optional.empty() : Optional.of(new RoleSpec.Match(tag, type));
            List<Predicate<ServerPlayer>> checks = List.copyOf(this.checks);
            int priority = this.priority;
            boolean once = this.once;
            OptionalLong waitTicks = this.waitTicks;
            boolean shared = this.shared;
            boolean sneakSkips = this.sneakSkips;
            boolean handOff = this.handOff;
            double distance = this.distance;
            OptionalLong everyTicks = this.everyTicks;
            Optional<Predicate<ServerPlayer>> place = this.place;
            Optional<Identifier> advancement = this.advancement;
            Optional<Identifier> event = this.event;
            return new BarkTrigger(id -> new TriggerRule(id, on, who, List.of(), checks, priority, once, waitTicks, shared, sneakSkips,
                    handOff, distance, everyTicks, place, advancement, event, play, id.toString()));
        }

        private void needsAPlayer(String what) {
            if (!on.mayHavePlayer()) {
                throw new IllegalStateException(on.withArticle() + " trigger never has a player, so it can't have " + what);
            }
        }

        private void notADeath() {
            if (on == TriggerOn.DEATH) {
                throw new IllegalStateException("a death trigger plays only a line, said where the NPC died: give it says");
            }
        }

        private void onlyARightClick(String what) {
            if (on != TriggerOn.RIGHT_CLICK) {
                throw new IllegalStateException("only a right_click trigger has " + what + ", not " + on.jsonName());
            }
        }

        /** A play with no file's role to take a match from needs who, on an event about an NPC. */
        private void needsWho() {
            if (TriggerTemplate.isAboutAnNpc(on) && tag.isEmpty() && type.isEmpty()) {
                throw new IllegalStateException(on.withArticle() + " trigger is about an NPC: give who first, or play a file's role, "
                        + "whose match stands for it");
            }
        }

        private static Identifier npcType(EntityType<?> type) {
            Identifier key = EntityType.getKey(Objects.requireNonNull(type, "type"));
            if (key.equals(Identifier.withDefaultNamespace("player"))) {
                throw new IllegalArgumentException("a trigger never matches a player, which is who it is for");
            }
            return key;
        }

        private static String name(String name, String what) {
            Objects.requireNonNull(name, what);
            if (name.isBlank()) {
                throw new IllegalArgumentException("a " + what + " can't be blank");
            }
            return name;
        }
    }
}
