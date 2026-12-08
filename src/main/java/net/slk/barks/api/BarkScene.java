package net.slk.barks.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.slk.barks.core.server.Scenes;
import org.jspecify.annotations.Nullable;

/**
 * Speakers taking turns, with Barks keeping the order across all of them. Players may watch a scene and, at a waiting step,
 * answer it. A scene may have one speaker or many. A branching talk with one player, walked moment by moment, is a
 * {@link BarkConversation} instead.
 *
 * <p>Build a scene with {@link #builder()}, as a list of steps, and play it with {@link Barks#play(BarkScene)}, which gives
 * its {@link BarkSceneHandle}. A scene is immutable, and may be played any number of times.
 *
 * <p>Each step is a {@link BarkTurn}, a speaker of any kind and a line, or a waiting step, where the scene waits for the mod.
 * <ul>
 * <li>A turn's line starts a short beat, half a second, after the line before it finishes typing, plus any
 * {@link BarkTurn#pauseBefore(int) pause} before it. The line before stays up for its usual time, so both sides of the exchange
 * show for a moment. The scene's first turn starts when the scene does, plus its pause. A {@link BarkReaction} changes when a
 * line starts and how the bubbles meet.</li>
 * <li>A line that {@code <next>} splits is one turn: its parts follow each other a beat apart, and nobody else speaks between
 * them.</li>
 * <li>A waiting step is reached when the next turn would have started. The scene tells the mod, through
 * {@link BarkSceneHandle#onWaiting}, and waits until the mod {@link BarkSceneHandle#continueFrom(String, List) continues} it,
 * which may add the turns that follow, or until its timeout, if it has one. A scene a {@link BarkTrigger trigger} started
 * gives up at a step with replies and no timeout after a minute without a pick.</li>
 * </ul>
 *
 * <p>Who sees it: the scene's audience and range work as a line's do, and each line goes to the players in range of its own
 * speaker as its turn comes, so a player who walks up mid-scene sees it from the next line on. A screen spot's lines go only
 * to its player. A player without Barks gets each line in chat on its turn.
 *
 * <p>Per player: a scene {@link Builder#perPlayer() marked per player} is played for one player with
 * {@link Barks#play(BarkScene, ServerPlayer)}, as a private copy of the scene. Only that player sees it, its lines and its
 * replies, and only they may pick a reply. Each play is another copy, so one speaker can be in private copies with several
 * players at once. For the copy's player, the copy wins: its speakers' lines from anywhere else, a shared scene or a line said
 * to them, are held back from that player while the copy plays, and a line said to them that reaches anyone else is never
 * shown to that player (see busy speakers, below). Once the copy ends, they see the shared scene from where it is, with
 * nothing replayed. Everyone else sees the speakers as if the copy weren't there. A copy whose player leaves the server ends
 * as {@link BarkOutcome#PLAYER_LEFT}; walking away, dying or changing dimension doesn't end it, as none of them ends a shared
 * scene. It ends so too when its player switches: right-clicks another NPC whose {@code right_click} trigger starts a
 * conversation, or a scene for them alone, with one of the copy's speakers (see {@link BarkTrigger}). A scene that isn't
 * marked is shared.
 *
 * <p>Busy speakers: a speaker in the middle of a line when the scene starts finishes it first, and the scene's first turn of
 * theirs waits for it. Lines said to a speaker during the scene, and lines it had queued, wait until the scene is over, in
 * their order; a line with {@link Bark.Builder#interrupt() interrupt()} ends the scene instead, and plays at once. A speaker is
 * in one shared scene at a time: a shared scene with a speaker another shared scene has waits until that one is over. A private
 * copy holds its speakers for its player alone. It never waits for a shared scene or another player's copy, nor does a shared
 * scene wait for it, but a player's second copy with one of its speakers waits until their first is over. And a player's
 * own runs never hide each other: a copy waits while a shared conversation of its player's holds one of its speakers, and
 * such a conversation waits while their copy does. While a copy plays, lines said to its speakers play at once for everyone
 * else; a line that only private players of that speaker would see waits until one of them is free, and lines said after it go
 * ahead. A copy's turn waits only until its player has seen to its end, every part of it, a line of its speaker's they were
 * shown, said to the speaker or a shared scene's. A line with {@code interrupt()} interrupts only the shared scene. While any
 * scene plays, shared or private, its speakers are {@link Barks#isSpeaking(BarkSpeaker) speaking}, the gaps between their lines
 * included.
 *
 * <p>The scene also says what an {@link BarkInterruption interruption} does, and whether one of its entity speakers getting
 * hurt counts as one.
 */
public final class BarkScene {
    private final List<Step> steps;
    private final @Nullable Set<UUID> audience;
    private final double range;
    private final BarkInterruption interruption;
    private final boolean interruptsWhenHurt;
    private final boolean perPlayer;

    private BarkScene(Builder b, List<Step> steps) {
        this.steps = List.copyOf(steps);
        this.audience = b.audience == null ? null : Set.copyOf(b.audience);
        this.range = b.range;
        this.interruption = b.interruption;
        this.interruptsWhenHurt = b.interruptWhenHurt;
        this.perPlayer = b.perPlayer;
    }

    /**
     * Starts building a scene.
     *
     * @return a builder with no steps, for everyone in range, pausing the current line when interrupted, and not interrupted
     *         by getting hurt
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Gives the scene's steps, in order.
     *
     * @return an unmodifiable list of the turns and waiting steps
     */
    public List<Step> steps() {
        return steps;
    }

    /**
     * Gives the players who may see the scene.
     *
     * @return an unmodifiable set of player UUIDs, or empty if everyone in range sees it
     */
    public Optional<Set<UUID>> audience() {
        return Optional.ofNullable(audience);
    }

    /**
     * Gives the range its lines can be seen from, from each line's own speaker.
     *
     * @return the range in blocks, or empty to use each line's shape's range
     */
    public OptionalDouble range() {
        return Double.isNaN(range) ? OptionalDouble.empty() : OptionalDouble.of(range);
    }

    /**
     * Gives what an interruption does to the scene, when {@link BarkSceneHandle#interrupt()} or getting hurt triggers one.
     *
     * @return the setting; {@link BarkInterruption#pause()} by default, with no reaction, carrying on
     */
    public BarkInterruption interruption() {
        return interruption;
    }

    /**
     * Tells whether an entity speaker of the scene getting hurt interrupts it: any damage from any source, while the speaker
     * talks or listens. The hurt speaker says the interruption's reaction, unless it names a speaker.
     *
     * @return true if getting hurt interrupts the scene; false by default
     */
    public boolean interruptsWhenHurt() {
        return interruptsWhenHurt;
    }

    /**
     * Tells whether the scene is played per player, as a private copy for each player it is played for (see
     * {@link Builder#perPlayer()}).
     *
     * @return true for a scene played per player; false by default, for a shared one
     */
    public boolean perPlayer() {
        return perPlayer;
    }

    /**
     * Compares this scene with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a scene with the same steps and settings
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkScene other && steps.equals(other.steps) && Objects.equals(audience, other.audience)
                && Double.compare(range, other.range) == 0 && interruption.equals(other.interruption)
                && interruptsWhenHurt == other.interruptsWhenHurt && perPlayer == other.perPlayer;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the steps and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(steps, audience, range, interruption, interruptsWhenHurt, perPlayer);
    }

    /**
     * Describes this scene for logs: its steps, then only the settings that differ from the defaults. The audience shows as a
     * player count.
     *
     * @return a string such as {@code BarkScene[steps=[...], range=24.0]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkScene[steps=").append(steps);
        if (audience != null) {
            sb.append(", audience=").append(audience.size()).append(audience.size() == 1 ? " player" : " players");
        }
        if (!Double.isNaN(range)) {
            sb.append(", range=").append(range);
        }
        if (!interruption.equals(BarkInterruption.pause())) {
            sb.append(", ").append(interruption);
        }
        if (interruptsWhenHurt) {
            sb.append(", interruptWhenHurt");
        }
        if (perPlayer) {
            sb.append(", perPlayer");
        }
        return sb.append(']').toString();
    }

    /**
     * One step of a scene: a turn, or a waiting step. A step is immutable.
     *
     * <p>Later 1.x versions may add kinds of step. Each query names the kind it is true for, and a kind added later answers
     * empty to every query here, so code that asks them in turn needs a fallback.
     */
    public static final class Step {
        private final @Nullable BarkTurn turn;
        private final @Nullable String waitingStep;
        /** The waiting step's timeout, or -1 for none. */
        private final int timeoutTicks;
        private final @Nullable BarkReplies replies;

        private Step(@Nullable BarkTurn turn, @Nullable String waitingStep, int timeoutTicks, @Nullable BarkReplies replies) {
            this.turn = turn;
            this.waitingStep = waitingStep;
            this.timeoutTicks = timeoutTicks;
            this.replies = replies;
        }

        /** Gives a copy of this waiting step whose replies are these, with the speaker they hang under filled in. */
        private Step withReplies(BarkReplies resolved) {
            return new Step(turn, waitingStep, timeoutTicks, resolved);
        }

        /**
         * Gives the turn, for a step that is one.
         *
         * @return the turn, or empty for any other kind
         */
        public Optional<BarkTurn> turn() {
            return Optional.ofNullable(turn);
        }

        /**
         * Gives the waiting step's name, for a step that is one.
         *
         * @return the name, or empty for any other kind
         */
        public Optional<String> waitingStep() {
            return Optional.ofNullable(waitingStep);
        }

        /**
         * Gives how long the waiting step waits before the scene carries on by itself.
         *
         * @return the timeout in ticks, or empty for a waiting step that waits until the mod continues the scene, or for any
         *         other kind
         */
        public OptionalInt timeoutTicks() {
            return timeoutTicks < 0 ? OptionalInt.empty() : OptionalInt.of(timeoutTicks);
        }

        /**
         * Gives the replies the waiting step offers.
         *
         * @return the replies, or empty for a waiting step that offers none, or for any other kind; on a built scene their
         *         {@link BarkReplies#under()} is always present
         */
        public Optional<BarkReplies> replies() {
            return Optional.ofNullable(replies);
        }

        /**
         * Compares this step with another by value.
         *
         * @param o the object to compare with
         * @return true if {@code o} is the same turn, or a waiting step with the same name, timeout and replies
         */
        @Override
        public boolean equals(Object o) {
            return o instanceof Step other && Objects.equals(turn, other.turn) && Objects.equals(waitingStep, other.waitingStep)
                    && timeoutTicks == other.timeoutTicks && Objects.equals(replies, other.replies);
        }

        /**
         * Gives a hash code that agrees with {@link #equals(Object)}.
         *
         * @return the hash of the turn, or of the name, the timeout and the replies
         */
        @Override
        public int hashCode() {
            return Objects.hash(turn, waitingStep, timeoutTicks, replies);
        }

        /**
         * Describes this step for logs: the turn, or the waiting step's name, its timeout if it has one, and its replies if it
         * offers any.
         *
         * @return a string such as {@code wait "reply" for 40}
         */
        @Override
        public String toString() {
            if (turn != null) {
                return turn.toString();
            }
            return "wait \"" + waitingStep + "\"" + (timeoutTicks < 0 ? "" : " for " + timeoutTicks)
                    + (replies == null ? "" : " with " + replies);
        }
    }

    /** Builds a {@link BarkScene}. A builder is mutable and not thread-safe. */
    public static final class Builder {
        private final List<Step> steps = new ArrayList<>();
        private @Nullable Set<UUID> audience;
        private double range = Double.NaN;
        private BarkInterruption interruption = BarkInterruption.pause();
        private boolean interruptWhenHurt;
        private boolean perPlayer;

        private Builder() {}

        /**
         * Adds a turn.
         *
         * @param turn the turn
         * @return this builder
         * @throws NullPointerException if {@code turn} is null
         */
        public Builder then(BarkTurn turn) {
            steps.add(new Step(Objects.requireNonNull(turn, "turn"), null, -1, null));
            return this;
        }

        /**
         * Adds a turn with no pause and no reaction: {@link #then(BarkTurn)} with {@link BarkTurn#of(BarkSpeaker, Bark)}.
         *
         * @param speaker who or what says the line
         * @param bark    the line
         * @return this builder
         * @throws NullPointerException     if an argument is null
         * @throws IllegalArgumentException if the bark has its own audience, range or {@code interrupt()}
         */
        public Builder then(BarkSpeaker speaker, Bark bark) {
            return then(BarkTurn.of(speaker, bark));
        }

        /**
         * Adds an entity's turn with no pause and no reaction: {@link #then(BarkSpeaker, Bark)} with
         * {@link BarkSpeaker#of(Entity)}.
         *
         * @param speaker the entity that says the line
         * @param bark    the line
         * @return this builder
         * @throws NullPointerException     if an argument is null
         * @throws IllegalArgumentException if the bark has its own audience, range or {@code interrupt()}
         */
        public Builder then(Entity speaker, Bark bark) {
            return then(BarkTurn.of(speaker, bark));
        }

        /**
         * Adds a waiting step, where the scene waits until the mod continues it.
         *
         * @param step the step's name, which {@link BarkSceneHandle#onWaiting} gives and
         *             {@link BarkSceneHandle#continueFrom(String)} names; unique in the scene
         * @return this builder
         * @throws NullPointerException     if {@code step} is null
         * @throws IllegalArgumentException if {@code step} is blank
         */
        public Builder waitHere(String step) {
            steps.add(new Step(null, checkName(step), -1, null));
            return this;
        }

        /**
         * Adds a waiting step that carries on by itself after a while, if the mod hasn't continued the scene by then. A mod
         * that wants a branch of its own when the player doesn't answer sets no timeout and keeps its own clock.
         *
         * @param step         the step's name, unique in the scene
         * @param timeoutTicks how long it waits, from when it is reached
         * @return this builder
         * @throws NullPointerException     if {@code step} is null
         * @throws IllegalArgumentException if {@code step} is blank, or {@code timeoutTicks} is below 1
         */
        public Builder waitHere(String step, int timeoutTicks) {
            BarkChecks.atLeastOne("timeoutTicks", timeoutTicks);
            steps.add(new Step(null, checkName(step), timeoutTicks, null));
            return this;
        }

        /**
         * Adds a waiting step that offers replies, which hang under the speaker of the turn before it unless
         * {@link BarkReplies#under(BarkSpeaker)} names one. The scene waits until a reply is picked, or the mod continues it;
         * one a {@link BarkTrigger trigger} started gives up after a minute without a pick, and ends
         * {@link BarkOutcome#CANCELLED}. Replies in a scene may only have {@link BarkReply#then(List) turns}.
         *
         * @param step    the step's name, unique in the scene
         * @param replies the replies to offer
         * @return this builder
         * @throws NullPointerException     if an argument is null
         * @throws IllegalArgumentException if {@code step} is blank
         */
        public Builder waitHere(String step, BarkReplies replies) {
            steps.add(new Step(null, checkName(step), -1, Objects.requireNonNull(replies, "replies")));
            return this;
        }

        /**
         * Adds a waiting step that offers replies and carries on by itself after a while, as
         * {@link #waitHere(String, int)} does.
         *
         * @param step         the step's name, unique in the scene
         * @param replies      the replies to offer
         * @param timeoutTicks how long it waits, from when it is reached
         * @return this builder
         * @throws NullPointerException     if {@code step} or {@code replies} is null
         * @throws IllegalArgumentException if {@code step} is blank, or {@code timeoutTicks} is below 1
         */
        public Builder waitHere(String step, BarkReplies replies, int timeoutTicks) {
            BarkChecks.atLeastOne("timeoutTicks", timeoutTicks);
            steps.add(new Step(null, checkName(step), timeoutTicks, Objects.requireNonNull(replies, "replies")));
            return this;
        }

        private static String checkName(String step) {
            Objects.requireNonNull(step, "step");
            if (step.isBlank()) {
                throw new IllegalArgumentException("a waiting step needs a name, got \"" + step + "\"");
            }
            return step;
        }

        /**
         * Limits the scene to these players, as {@link Bark.Builder#to(Collection)} does for a line. Only their UUIDs are
         * kept.
         *
         * @param players the players who may see the scene
         * @return this builder
         * @throws NullPointerException if {@code players} is null
         */
        public Builder to(Collection<ServerPlayer> players) {
            Set<UUID> ids = new HashSet<>();
            for (ServerPlayer p : players) {
                ids.add(p.getUUID());
            }
            this.audience = ids;
            return this;
        }

        /**
         * Limits the scene to the players with these UUIDs, like {@link #to(Collection)}.
         *
         * @param players the UUIDs of the players who may see the scene; the set is copied
         * @return this builder
         * @throws NullPointerException if {@code players} or any UUID in it is null
         */
        public Builder audience(Set<UUID> players) {
            this.audience = Set.copyOf(players);
            return this;
        }

        /**
         * Overrides how far away the scene's lines can be seen, from each line's own speaker, as
         * {@link Bark.Builder#range(double)} does for a line.
         *
         * @param blocks the range in blocks
         * @return this builder
         * @throws IllegalArgumentException if the range is not positive and finite
         */
        public Builder range(double blocks) {
            if (!(blocks > 0) || Double.isInfinite(blocks)) {
                throw new IllegalArgumentException("range must be positive: " + blocks);
            }
            this.range = blocks;
            return this;
        }

        /**
         * Sets what an interruption does to the scene.
         *
         * @param interruption the setting; {@link BarkInterruption#pause()} by default
         * @return this builder
         * @throws NullPointerException if {@code interruption} is null
         */
        public Builder interruption(BarkInterruption interruption) {
            this.interruption = Objects.requireNonNull(interruption, "interruption");
            return this;
        }

        /**
         * Makes an entity speaker of the scene getting hurt interrupt it, as {@link BarkScene#interruptsWhenHurt()}
         * describes.
         *
         * @return this builder
         */
        public Builder interruptWhenHurt() {
            return interruptWhenHurt(true);
        }

        /**
         * Sets whether an entity speaker of the scene getting hurt interrupts it.
         *
         * @param interrupt true to interrupt the scene when a speaker of it is hurt
         * @return this builder
         */
        public Builder interruptWhenHurt(boolean interrupt) {
            this.interruptWhenHurt = interrupt;
            return this;
        }

        /**
         * Marks the scene as played per player: each {@link Barks#play(BarkScene, ServerPlayer) play} with a player is a
         * private copy that only that player sees, as {@link BarkScene} describes. The scene holds no player of its own, so it
         * may still be played any number of times, for any players. Its audience is always its player, and every reply is
         * theirs: a per-player scene can't also have {@link #to(Collection)} or {@link #audience(Set)}, nor a reply with
         * {@link BarkReply#by(UUID) by} or {@link BarkReply#byAnyone() byAnyone}.
         *
         * @return this builder
         */
        public Builder perPlayer() {
            return perPlayer(true);
        }

        /**
         * Sets whether the scene is played per player, as {@link #perPlayer()} describes.
         *
         * @param perPlayer true to make each start a private copy for one player, false for a shared scene
         * @return this builder
         */
        public Builder perPlayer(boolean perPlayer) {
            this.perPlayer = perPlayer;
            return this;
        }

        /**
         * Builds the scene, checking that it can play.
         *
         * @return an immutable scene
         * @throws IllegalArgumentException if the scene has no turn at all; if a cut in, shout over, aside or line at the same
         *                                  time comes first, or right after a waiting step, with no line to react to; if one
         *                                  comes from the same speaker as the turn it reacts to, the closest turn before it
         *                                  that isn't an aside; if two waiting steps have the same name; if a waiting step's
         *                                  replies have no turn before them to hang under, as the scene's first step or right
         *                                  after another waiting step, and no {@link BarkReplies#under} either; if they name
         *                                  no speaker and the closest turn before them that isn't an aside is a one-of whose
         *                                  turns have different speakers, or an aside among them; if they hang under a spot on
         *                                  a screen; or if a reply leads anywhere or has a check, which only a conversation's
         *                                  do
         * @throws IllegalStateException    if the scene is {@link #perPlayer() per player} and has an audience too, from
         *                                  {@link #to(Collection)} or {@link #audience(Set)}, or a waiting step's reply with
         *                                  {@link BarkReply#by(UUID) by} or {@link BarkReply#byAnyone() byAnyone}: its player
         *                                  alone sees it, and picks every reply
         */
        public BarkScene build() {
            if (perPlayer) {
                checkPerPlayer();
            }
            List<Step> resolved = hangReplies(steps);
            Scenes.check(resolved);
            return new BarkScene(this, resolved);
        }

        /** Refuses what a per-player scene can't have: an audience, or a reply for anyone but its player. */
        private void checkPerPlayer() {
            if (audience != null) {
                throw new IllegalStateException("a per-player scene is seen by its player alone, so it can't have an audience too: "
                        + "leave out to(...) and audience(...)");
            }
            for (Step step : steps) {
                if (step.replies == null) {
                    continue;
                }
                for (BarkReply reply : step.replies.replies()) {
                    if (reply.player().isPresent() || reply.isByAnyone()) {
                        throw new IllegalStateException("every reply of a per-player scene is its player's, so the reply \"" + reply.id()
                                + "\" of the waiting step \"" + step.waitingStep + "\" can't have by(...) or byAnyone()");
                    }
                }
            }
        }

        /**
         * Copies the steps with each reply step's replies hung under the speaker of the closest turn before that isn't an
         * aside, when they name none.
         *
         * @throws IllegalArgumentException if that closest turn is a one-of whose turns have different speakers, or an aside
         *                                  among them, so it can't say which speaker they hang under
         */
        private static List<Step> hangReplies(List<Step> steps) {
            List<Step> out = new ArrayList<>(steps.size());
            Scenes.Hang<BarkSpeaker> hang = Scenes.Hang.none();
            for (Step step : steps) {
                if (step.turn != null) {
                    hang = hang.after(Scenes.reacting(step.turn));
                    out.add(step);
                } else {
                    BarkReplies replies = step.replies;
                    boolean unnamed = replies != null && replies.under().isEmpty();
                    if (unnamed && hang.undecided()) {
                        throw new IllegalArgumentException("the replies of waiting step \"" + step.waitingStep + "\" come after a one-of whose "
                                + "turns have different speakers, or an aside among them, so the speaker they hang under depends on the "
                                + "turn picked: name it with BarkReplies.under");
                    }
                    BarkSpeaker before = hang.speaker();
                    out.add(unnamed && before != null ? step.withReplies(replies.filledUnder(before)) : step);
                    hang = Scenes.Hang.none();
                }
            }
            return out;
        }
    }
}
