package net.slk.barks.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.world.entity.Entity;
import net.slk.barks.core.server.Scenes;
import org.jspecify.annotations.Nullable;

/**
 * One named moment of a {@link BarkConversation}: the turns the NPCs say there, then one ending. Build one with
 * {@link #builder(String)}. A moment is immutable.
 *
 * <p>Its turns are scene turns, with all their options: pauses, cut-ins, asides and the rest, as in a {@link BarkScene}. Its
 * first turn comes as the moment begins, so it can't react to a line, as the first turn after a waiting step can't.
 *
 * <p>Its ending is one of:
 * <ul>
 * <li>{@link Builder#replies(BarkReplies) replies}, which show once its turns are done, as a scene's waiting step with replies
 * does. Each reply leads to a moment, with {@link BarkReply#goTo(String)}, or ends the conversation, with
 * {@link BarkReply#end()}, after its own {@link BarkReply#then(List) turns}. A reply with a {@link BarkReply#showIf check} is
 * offered only if the check passes for the conversation's player, asked as the moment begins, and picked only if it still
 * passes, asked again at the pick. A moment may have replies and no turns, when the player speaks first;</li>
 * <li>{@link Builder#next(String) a next moment}, which follows its turns at once;</li>
 * <li>{@link Builder#end() the end} of the conversation, which is also what a moment with no ending does.</li>
 * </ul>
 * A moment with replies may have a {@link Builder#timeLimit(int, String) time limit}: when it runs out unpicked, the replies
 * leave and the conversation goes to the moment it names. If every reply has a check and none passes, the moment's turns play
 * as usual, with no replies and no waiting, and the conversation goes straight to that moment. It goes there at once too when
 * the last reply showing is withdrawn, as its check no longer passes as it is picked.
 *
 * <p>A moment may gain options in later 1.x versions.
 */
public final class BarkMoment {
    private final String name;
    private final List<BarkTurn> turns;
    private final @Nullable BarkReplies replies;
    private final @Nullable String next;
    /** The time limit, or -1 for none. */
    private final int timeLimitTicks;
    private final @Nullable String timeLimitMoment;

    private BarkMoment(Builder b, @Nullable BarkReplies replies) {
        this.name = b.name;
        this.turns = List.copyOf(b.turns);
        this.replies = replies;
        this.next = b.next;
        this.timeLimitTicks = b.timeLimitTicks;
        this.timeLimitMoment = b.timeLimitMoment;
    }

    /**
     * Starts building a moment.
     *
     * @param name the moment's name, which replies, next moments and time limits lead to; unique in its conversation
     * @return a builder with no turns and no ending, which ends the conversation
     * @throws NullPointerException     if {@code name} is null
     * @throws IllegalArgumentException if {@code name} is blank
     */
    public static Builder builder(String name) {
        return new Builder(checkName(name));
    }

    private static String checkName(String moment) {
        Objects.requireNonNull(moment, "moment");
        if (moment.isBlank()) {
            throw new IllegalArgumentException("a moment needs a name, got \"" + moment + "\"");
        }
        return moment;
    }

    /**
     * Gives the moment's name.
     *
     * @return the name, never blank
     */
    public String name() {
        return name;
    }

    /**
     * Gives the turns said in the moment, in order.
     *
     * @return an unmodifiable list, empty for a moment of replies alone
     */
    public List<BarkTurn> turns() {
        return turns;
    }

    /**
     * Gives the replies the moment ends with.
     *
     * @return the replies, or empty for a moment that ends otherwise; on a built moment their {@link BarkReplies#under()} is
     *         always present, filled in from the moment's last turn that isn't an aside if none was named
     */
    public Optional<BarkReplies> replies() {
        return Optional.ofNullable(replies);
    }

    /**
     * Gives the moment that follows this one's turns.
     *
     * @return the next moment's name, or empty if the moment ends otherwise
     */
    public Optional<String> next() {
        return Optional.ofNullable(next);
    }

    /**
     * Tells whether the moment ends the conversation once its turns are done.
     *
     * @return true after {@link Builder#end()}, or for a moment with neither replies nor a next moment
     */
    public boolean ends() {
        return replies == null && next == null;
    }

    /**
     * Gives how long the replies wait for a pick.
     *
     * @return the time limit in ticks, from when the replies show, or empty to wait as long as the player stays: a minute at
     *         most in a conversation a {@link BarkTrigger trigger} started
     */
    public OptionalInt timeLimitTicks() {
        return timeLimitTicks < 0 ? OptionalInt.empty() : OptionalInt.of(timeLimitTicks);
    }

    /**
     * Gives the moment the conversation goes to when the time limit runs out, or when no reply passes its check.
     *
     * @return the moment's name, or empty for a moment with no time limit
     */
    public Optional<String> timeLimitMoment() {
        return Optional.ofNullable(timeLimitMoment);
    }

    /**
     * Compares this moment with another by value; replies' checks compare by identity.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a moment with the same name, turns, ending and time limit
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkMoment other && name.equals(other.name) && turns.equals(other.turns)
                && Objects.equals(replies, other.replies) && Objects.equals(next, other.next) && timeLimitTicks == other.timeLimitTicks
                && Objects.equals(timeLimitMoment, other.timeLimitMoment);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the name, the turns, the ending and the time limit
     */
    @Override
    public int hashCode() {
        return Objects.hash(name, turns, replies, next, timeLimitTicks, timeLimitMoment);
    }

    /**
     * Describes this moment for logs: its name, its turns, its ending and its time limit, if it has one.
     *
     * @return a string such as {@code BarkMoment[greet, turns=[...], replies=BarkReplies[...], timeLimit=60 to silence]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkMoment[").append(name).append(", turns=").append(turns);
        if (replies != null) {
            sb.append(", replies=").append(replies);
        } else if (next != null) {
            sb.append(", next=").append(next);
        } else {
            sb.append(", ends");
        }
        if (timeLimitMoment != null) {
            sb.append(", timeLimit=").append(timeLimitTicks).append(" to ").append(timeLimitMoment);
        }
        return sb.append(']').toString();
    }

    /** Builds a {@link BarkMoment}. A builder is mutable and not thread-safe. */
    public static final class Builder {
        private final String name;
        private final List<BarkTurn> turns = new ArrayList<>();
        private boolean hasEnding;
        private @Nullable BarkReplies replies;
        private @Nullable String next;
        private int timeLimitTicks = -1;
        private @Nullable String timeLimitMoment;

        private Builder(String name) {
            this.name = name;
        }

        /**
         * Adds a turn.
         *
         * @param turn the turn
         * @return this builder
         * @throws NullPointerException if {@code turn} is null
         */
        public Builder then(BarkTurn turn) {
            turns.add(Objects.requireNonNull(turn, "turn"));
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
         * Ends the moment with replies, which hang under the speaker of its last turn that isn't an aside, unless
         * {@link BarkReplies#under(BarkSpeaker)} names one. Each reply should {@link BarkReply#goTo(String) lead to a moment}
         * or {@link BarkReply#end() end} the conversation, which {@link BarkConversation.Builder#build()} checks.
         *
         * @param replies the replies to offer
         * @return this builder
         * @throws NullPointerException  if {@code replies} is null
         * @throws IllegalStateException if the moment already has an ending
         */
        public Builder replies(BarkReplies replies) {
            Objects.requireNonNull(replies, "replies");
            setEnding();
            this.replies = replies;
            return this;
        }

        /**
         * Ends the moment by going on to another, once its turns are done.
         *
         * @param moment the next moment's name
         * @return this builder
         * @throws NullPointerException     if {@code moment} is null
         * @throws IllegalArgumentException if {@code moment} is blank
         * @throws IllegalStateException    if the moment already has an ending
         */
        public Builder next(String moment) {
            checkName(moment);
            setEnding();
            this.next = moment;
            return this;
        }

        /**
         * Ends the moment by ending the conversation, once its turns are done, as a moment with no ending does.
         *
         * @return this builder
         * @throws IllegalStateException if the moment already has an ending
         */
        public Builder end() {
            setEnding();
            return this;
        }

        private void setEnding() {
            if (hasEnding) {
                throw new IllegalStateException("the moment \"" + name + "\" already has an ending: a moment has one of replies, a next "
                        + "moment or the end");
            }
            hasEnding = true;
        }

        /**
         * Gives the moment's replies a time limit. When it runs out unpicked, the replies leave and the conversation goes to
         * the moment named; so it does at once, after the moment's turns, if every reply has a check and none passes.
         *
         * @param ticks  how long the replies wait, from when they show
         * @param moment the moment to go to then
         * @return this builder
         * @throws NullPointerException     if {@code moment} is null
         * @throws IllegalArgumentException if {@code ticks} is below 1, or {@code moment} is blank
         */
        public Builder timeLimit(int ticks, String moment) {
            BarkChecks.atLeastOne("ticks", ticks);
            this.timeLimitMoment = checkName(moment);
            this.timeLimitTicks = ticks;
            return this;
        }

        /**
         * Builds the moment, checking that it can play. Replies with no speaker named are hung under the moment's last turn
         * that isn't an aside. A one-of there decides their speaker only if all its turns have one speaker and none is an
         * aside; otherwise the replies must name theirs with {@link BarkReplies#under}.
         *
         * @return an immutable moment
         * @throws IllegalArgumentException if it has a time limit but no replies; if it has replies but no turns, and the
         *                                  replies name no speaker to hang under; if they name none and the last turn that
         *                                  isn't an aside is a one-of whose turns have different speakers, or an aside among
         *                                  them; if they hang under a spot on a screen; or if its first turn is a cut in, a
         *                                  shout over, an aside or a line at the same time, with no line to react to as the
         *                                  moment begins, or a turn reacts to its own speaker's line
         */
        public BarkMoment build() {
            if (timeLimitMoment != null && replies == null) {
                throw new IllegalArgumentException("the moment \"" + name + "\" has a time limit but no replies to wait for");
            }
            Scenes.checkAdded(turns);
            BarkReplies hung = replies;
            if (hung != null && hung.under().isEmpty()) {
                Scenes.Hang<BarkSpeaker> hang = Scenes.Hang.none();
                for (BarkTurn turn : turns) {
                    hang = hang.after(Scenes.reacting(turn));
                }
                if (hang.undecided()) {
                    throw new IllegalArgumentException("the replies of the moment \"" + name + "\" come after a one-of whose turns "
                            + "have different speakers, or an aside among them, so the speaker they hang under depends on the turn "
                            + "picked: name it with BarkReplies.under");
                }
                BarkSpeaker last = hang.speaker();
                if (last == null) {
                    throw new IllegalArgumentException("the replies of the moment \"" + name + "\" have no turn before them to hang "
                            + "under: name a speaker with BarkReplies.under");
                }
                if (last.screen().isPresent()) {
                    throw new IllegalArgumentException("the replies of the moment \"" + name + "\" can't hang under a spot on a screen: "
                            + last);
                }
                hung = hung.filledUnder(last);
            }
            return new BarkMoment(this, hung);
        }
    }
}
