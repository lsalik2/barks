package net.slk.barks.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.slk.barks.core.server.ConversationFlow;
import org.jspecify.annotations.Nullable;

/**
 * A branching conversation with one player, described once as named {@link BarkMoment moments}, which Barks walks. Build one
 * with {@link #builder(String)}, naming the moment it starts at, and start it with a player through
 * {@link Barks#talk(BarkConversation, ServerPlayer)}, which gives its {@link BarkConversationHandle}. A conversation is
 * immutable, and may be started any number of times, with any players.
 *
 * <p>Barks plays a moment's turns as a {@link BarkScene}'s, shows its replies, waits for the player's pick, and follows the
 * reply to the next moment, which may be an earlier one: going back to a moment plays its turns again. A reply belongs to the
 * conversation's player, unless it names another player or is open to anyone.
 *
 * <p>Who sees it: everyone in range of each line's speaker, or the audience, as for a scene, so others nearby see the
 * conversation and its replies too. The conversation's player always gets its lines and replies while within talking
 * distance, even beyond a line's own range, such as a whisper's.
 *
 * <p>Per player: a conversation {@link Builder#perPlayer() marked per player} is a private copy for the player it is started
 * with, as a {@link BarkScene#perPlayer() per-player scene} is: only that player sees it, its replies are all theirs, and its
 * speakers can be in other players' private copies at the same time. For its player it wins over its speakers' other lines:
 * a line said to one of them that reaches anyone else is never shown to that player, and only a line whose readers are all
 * players in private copies with that speaker waits, until one of those copies ends. So a line meant for its player is said
 * {@link Bark.Builder#to(Collection) to} them alone, and waits for their copy to end. Everyone else sees its speakers as if
 * it weren't there. A conversation that isn't marked is shared, and holds its speakers for everyone.
 *
 * <p>Walking away: the conversation lasts as long as its player stays within {@link #talkingDistance() talking distance} of
 * the nearest of its speakers in the world, whoever is talking. A player who walks or is teleported farther away, leaves the
 * game, dies or changes dimension ends it, as {@link BarkOutcome#PLAYER_LEFT}, and so does a player who right-clicks another
 * NPC whose {@code right_click} trigger starts a conversation or scene for them that this one keeps from starting, switching
 * them to it (see {@link BarkTrigger}); the bubbles already showing play out. A moment's
 * {@link BarkMoment.Builder#timeLimit(int, String) time limit} can move it on when the player doesn't answer, and the mod can
 * always stop it. One a {@link BarkTrigger trigger} started gives up after a minute without a pick at a moment with no time
 * limit, and ends {@link BarkOutcome#CANCELLED}.
 *
 * <p>Like a scene, it says what an {@link BarkInterruption interruption} does, and whether one of its entity speakers getting
 * hurt counts as one. One that comes while replies are showing leaves them showing, unless it ends the conversation.
 *
 * <p>Memory: as it starts, each of its entity speakers that isn't a player has met its player, as {@link BarkMemory#hasMet}
 * tells. One with an {@link Builder#id(Identifier) id} is remembered by it too: each reply picked in it goes to the picker's
 * {@link BarkMemory#shared shared memory} and to each such speaker's memory of them, and so does its reaching an end, for its
 * player.
 */
public final class BarkConversation {
    /** How close the player must stay to the nearest speaker, in blocks, unless the conversation says otherwise: 10. */
    public static final double DEFAULT_TALKING_DISTANCE = 10.0;

    private final String start;
    private final @Nullable Identifier id;
    private final List<BarkMoment> moments;
    private final double talkingDistance;
    private final @Nullable Set<UUID> audience;
    private final double range;
    private final BarkInterruption interruption;
    private final boolean interruptsWhenHurt;
    private final boolean perPlayer;

    private BarkConversation(Builder b) {
        this.start = b.start;
        this.id = b.id;
        this.moments = List.copyOf(b.moments);
        this.talkingDistance = b.talkingDistance;
        this.audience = b.audience == null ? null : Set.copyOf(b.audience);
        this.range = b.range;
        this.interruption = b.interruption;
        this.interruptsWhenHurt = b.interruptWhenHurt;
        this.perPlayer = b.perPlayer;
    }

    /**
     * Starts building a conversation.
     *
     * @param start the name of the moment it starts at, one of the moments it is given
     * @return a builder with no moments, the default talking distance, for everyone in range, pausing the current line when
     *         interrupted, and not interrupted by getting hurt
     * @throws NullPointerException     if {@code start} is null
     * @throws IllegalArgumentException if {@code start} is blank
     */
    public static Builder builder(String start) {
        Objects.requireNonNull(start, "start");
        if (start.isBlank()) {
            throw new IllegalArgumentException("a conversation starts at a moment, which needs a name, got \"" + start + "\"");
        }
        return new Builder(start);
    }

    /**
     * Gives the moment the conversation starts at.
     *
     * @return the moment's name
     */
    public String start() {
        return start;
    }

    /**
     * Gives the conversation's id, which Barks remembers its picks and its finish by, and which its picks carry as their
     * {@link BarkPick#source() source}.
     *
     * @return the id, or empty if it was given none
     */
    public Optional<Identifier> id() {
        return Optional.ofNullable(id);
    }

    /**
     * Gives the conversation's moments, in the order they were added.
     *
     * @return an unmodifiable, non-empty list
     */
    public List<BarkMoment> moments() {
        return moments;
    }

    /**
     * Gives how close the player must stay to the nearest of the conversation's speakers in the world.
     *
     * @return the talking distance in blocks; {@link #DEFAULT_TALKING_DISTANCE} by default
     */
    public double talkingDistance() {
        return talkingDistance;
    }

    /**
     * Gives the players who may see the conversation, besides its own player, who always does.
     *
     * @return an unmodifiable set of player UUIDs, or empty if everyone in range sees it
     */
    public Optional<Set<UUID>> audience() {
        return Optional.ofNullable(audience);
    }

    /**
     * Gives the range its lines and replies can be seen from, from each line's own speaker.
     *
     * @return the range in blocks, or empty to use each line's shape's range
     */
    public OptionalDouble range() {
        return Double.isNaN(range) ? OptionalDouble.empty() : OptionalDouble.of(range);
    }

    /**
     * Gives what an interruption does to the conversation, when {@link BarkConversationHandle#interrupt()} or getting hurt
     * triggers one.
     *
     * @return the setting; {@link BarkInterruption#pause()} by default, with no reaction, carrying on
     */
    public BarkInterruption interruption() {
        return interruption;
    }

    /**
     * Tells whether an entity speaker of the conversation getting hurt interrupts it, as {@link BarkScene#interruptsWhenHurt()}
     * describes for a scene.
     *
     * @return true if getting hurt interrupts the conversation; false by default
     */
    public boolean interruptsWhenHurt() {
        return interruptsWhenHurt;
    }

    /**
     * Tells whether the conversation is a private copy for each player it is started with (see {@link Builder#perPlayer()}).
     *
     * @return true for a conversation played per player; false by default, for a shared one
     */
    public boolean perPlayer() {
        return perPlayer;
    }

    /**
     * Compares this conversation with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a conversation with the same start, id, moments and settings
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkConversation other && start.equals(other.start) && Objects.equals(id, other.id)
                && moments.equals(other.moments) && Double.compare(talkingDistance, other.talkingDistance) == 0
                && Objects.equals(audience, other.audience)
                && Double.compare(range, other.range) == 0 && interruption.equals(other.interruption)
                && interruptsWhenHurt == other.interruptsWhenHurt && perPlayer == other.perPlayer;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the start, the id, the moments and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(start, id, moments, talkingDistance, audience, range, interruption, interruptsWhenHurt, perPlayer);
    }

    /**
     * Describes this conversation for logs: its start and its moments' names, then its id if it has one, and only the settings
     * that differ from the defaults. The audience shows as a player count.
     *
     * @return a string such as {@code BarkConversation[start=greet, moments=[greet, explain, goodbye]]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkConversation[start=").append(start).append(", moments=")
                .append(moments.stream().map(BarkMoment::name).collect(Collectors.joining(", ", "[", "]")));
        if (id != null) {
            sb.append(", id=").append(id);
        }
        if (talkingDistance != DEFAULT_TALKING_DISTANCE) {
            sb.append(", talkingDistance=").append(talkingDistance);
        }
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

    /** Builds a {@link BarkConversation}. A builder is mutable and not thread-safe. */
    public static final class Builder {
        private final String start;
        private @Nullable Identifier id;
        private final List<BarkMoment> moments = new ArrayList<>();
        private double talkingDistance = DEFAULT_TALKING_DISTANCE;
        private @Nullable Set<UUID> audience;
        private double range = Double.NaN;
        private BarkInterruption interruption = BarkInterruption.pause();
        private boolean interruptWhenHurt;
        private boolean perPlayer;

        private Builder(String start) {
            this.start = start;
        }

        /**
         * Gives the conversation an id, so that Barks remembers the replies picked in it and its reaching an end, which
         * {@link BarkMemory#picked} and {@link BarkMemory#finished} read. A conversation without one is remembered only as a
         * meeting. Each pick in it carries the id as its {@link BarkPick#source() source}, as {@link BarkEvents.Picked} hears
         * it. A data file's conversation has its file's id.
         *
         * @param id the id, like {@code mymod:smith_greeting}
         * @return this builder
         * @throws NullPointerException if {@code id} is null
         */
        public Builder id(Identifier id) {
            this.id = Objects.requireNonNull(id, "id");
            return this;
        }

        /**
         * Adds a moment.
         *
         * @param moment the moment, whose name is unique in the conversation
         * @return this builder
         * @throws NullPointerException if {@code moment} is null
         */
        public Builder moment(BarkMoment moment) {
            moments.add(Objects.requireNonNull(moment, "moment"));
            return this;
        }

        /**
         * Sets how close the player must stay to the nearest of the conversation's speakers in the world: farther away ends
         * the conversation, as {@link BarkOutcome#PLAYER_LEFT}.
         *
         * @param blocks the talking distance in blocks; {@link BarkConversation#DEFAULT_TALKING_DISTANCE} by default
         * @return this builder
         * @throws IllegalArgumentException if the distance is not positive and finite
         */
        public Builder talkingDistance(double blocks) {
            if (!(blocks > 0) || Double.isInfinite(blocks)) {
                throw new IllegalArgumentException("talkingDistance must be positive: " + blocks);
            }
            this.talkingDistance = blocks;
            return this;
        }

        /**
         * Limits who sees the conversation to these players, as {@link BarkScene.Builder#to(Collection)} does for a scene. The
         * conversation's own player always sees it. Only their UUIDs are kept.
         *
         * @param players the players who may see the conversation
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
         * Limits who sees the conversation to the players with these UUIDs, like {@link #to(Collection)}.
         *
         * @param players the UUIDs of the players who may see the conversation; the set is copied
         * @return this builder
         * @throws NullPointerException if {@code players} or any UUID in it is null
         */
        public Builder audience(Set<UUID> players) {
            this.audience = Set.copyOf(players);
            return this;
        }

        /**
         * Overrides how far away the conversation's lines and replies can be seen, from each line's own speaker, as
         * {@link BarkScene.Builder#range(double)} does for a scene. The conversation's own player sees them within talking
         * distance, whatever the range.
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
         * Sets what an interruption does to the conversation.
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
         * Makes an entity speaker of the conversation getting hurt interrupt it, as {@link BarkConversation#interruptsWhenHurt()}
         * describes.
         *
         * @return this builder
         */
        public Builder interruptWhenHurt() {
            return interruptWhenHurt(true);
        }

        /**
         * Sets whether an entity speaker of the conversation getting hurt interrupts it.
         *
         * @param interrupt true to interrupt the conversation when a speaker of it is hurt
         * @return this builder
         */
        public Builder interruptWhenHurt(boolean interrupt) {
            this.interruptWhenHurt = interrupt;
            return this;
        }

        /**
         * Marks the conversation as played per player: each {@link Barks#talk(BarkConversation, ServerPlayer) talk} starts a
         * private copy that only its player sees, as {@link BarkConversation} describes. Its audience is always its player, and
         * every reply is theirs: a per-player conversation can't also have {@link #to(Collection)} or {@link #audience(Set)},
         * nor a reply with {@link BarkReply#by(UUID) by} or {@link BarkReply#byAnyone() byAnyone}.
         *
         * @return this builder
         */
        public Builder perPlayer() {
            return perPlayer(true);
        }

        /**
         * Sets whether the conversation is played per player, as {@link #perPlayer()} describes.
         *
         * @param perPlayer true to make each start a private copy for one player, false for a shared conversation
         * @return this builder
         */
        public Builder perPlayer(boolean perPlayer) {
            this.perPlayer = perPlayer;
            return this;
        }

        /**
         * Builds the conversation, checking that it can play. A moment that nothing leads to is allowed, with one warning in
         * the log.
         *
         * @return an immutable conversation
         * @throws IllegalArgumentException if it has no moments; if two moments have one name; if its start, a next moment, a
         *                                  reply's {@code goTo} or a time limit's moment names no moment of it; if a reply
         *                                  neither leads to a moment nor ends the conversation; if a moment's replies all
         *                                  have checks but it has no time limit; or if a run of moments can loop forever
         *                                  without a turn or a reply showing: moments with no turns that lead on at once,
         *                                  by a next moment with no replies, or by the time limit of replies that all have
         *                                  checks, which may all fail
         * @throws IllegalStateException    if the conversation is {@link #perPlayer() per player} and has an audience too, from
         *                                  {@link #to(Collection)} or {@link #audience(Set)}, or a moment's reply with
         *                                  {@link BarkReply#by(UUID) by} or {@link BarkReply#byAnyone() byAnyone}: its player
         *                                  alone sees it, and picks every reply
         */
        public BarkConversation build() {
            if (perPlayer) {
                checkPerPlayer();
            }
            ConversationFlow.check(start, moments);
            return new BarkConversation(this);
        }

        /** Refuses what a per-player conversation can't have: an audience, or a reply for anyone but its player. */
        private void checkPerPlayer() {
            if (audience != null) {
                throw new IllegalStateException("a per-player conversation is seen by its player alone, so it can't have an audience "
                        + "too: leave out to(...) and audience(...)");
            }
            for (BarkMoment m : moments) {
                for (BarkReply reply : m.replies().map(BarkReplies::replies).orElse(List.of())) {
                    if (reply.player().isPresent() || reply.isByAnyone()) {
                        throw new IllegalStateException("every reply of a per-player conversation is its player's, so the reply \""
                                + reply.id() + "\" of the moment \"" + m.name() + "\" can't have by(...) or byAnyone()");
                    }
                }
            }
        }
    }
}
