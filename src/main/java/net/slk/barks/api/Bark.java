package net.slk.barks.api;

import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import org.jspecify.annotations.Nullable;

/**
 * One line to be spoken. A bark is immutable: build it with {@link #of(Component)}, and derive a changed
 * copy with {@link #toBuilder()}.
 */
public final class Bark {
    private static final Identifier NEUTRAL = Identifier.fromNamespaceAndPath(Barks.MOD_ID, "neutral");

    private final Component text;
    private final BarkShape shape;
    private final Identifier emotion;
    private final @Nullable Identifier voice;
    private final double typingSpeed;
    private final int durationTicks;
    private final int thinkingTicks;
    private final boolean interrupt;
    private final boolean alsoInChat;
    private final @Nullable Component speakerName;
    private final int tint;
    private final @Nullable Identifier skin;
    private final double range;
    private final @Nullable Set<UUID> audience;
    /** Which line options the builder set, as the {@code Builder.SET_} bits. */
    private final int set;

    private Bark(Builder b) {
        this.text = b.text;
        this.shape = b.shape;
        this.emotion = b.emotion;
        this.voice = b.voice;
        this.typingSpeed = b.typingSpeed;
        this.durationTicks = b.durationTicks;
        this.thinkingTicks = b.thinkingTicks;
        this.interrupt = b.interrupt;
        this.alsoInChat = b.alsoInChat;
        this.speakerName = b.speakerName;
        this.tint = b.tint;
        this.skin = b.skin;
        this.range = b.range;
        this.audience = b.audience == null ? null : Set.copyOf(b.audience);
        this.set = b.set;
    }

    /**
     * Starts building a bark.
     *
     * @param text the line to show; it may contain Barks markup
     * @return a builder with all other options at their defaults
     * @throws NullPointerException if {@code text} is null
     */
    public static Builder of(Component text) {
        return new Builder(Objects.requireNonNull(text, "text"));
    }

    /**
     * Starts a builder that holds this bark's values.
     *
     * @return a new builder to change and build
     */
    public Builder toBuilder() {
        Builder b = new Builder(text);
        b.shape = shape;
        b.emotion = emotion;
        b.voice = voice;
        b.typingSpeed = typingSpeed;
        b.durationTicks = durationTicks;
        b.thinkingTicks = thinkingTicks;
        b.interrupt = interrupt;
        b.alsoInChat = alsoInChat;
        b.speakerName = speakerName;
        b.tint = tint;
        b.skin = skin;
        b.range = range;
        b.audience = audience == null ? null : new HashSet<>(audience);
        b.set = set;
        return b;
    }

    /**
     * Fills in the line options this bark didn't set from another bark's. The options are the emotion, voice, shape, tint,
     * typing speed, duration, thinking pause, also-in-chat, speaker name and skin; one the builder set is kept, even if it was
     * set to its default value, and one it didn't set is taken from {@code defaults} if {@code defaults} set it. The text,
     * audience, range and interrupt are never taken. {@link #toBuilder()} keeps which options were set, so a copy of a bark can
     * be filled in the same way.
     *
     * @param defaults the bark whose options fill in the gaps; only its set options count
     * @return a bark like this one with the gaps filled in; this bark if there is nothing to fill in
     * @throws NullPointerException if {@code defaults} is null
     */
    public Bark withDefaults(Bark defaults) {
        Objects.requireNonNull(defaults, "defaults");
        int taken = defaults.set & ~set;
        if (taken == 0) {
            return this;
        }
        Builder b = toBuilder();
        if ((taken & Builder.SET_EMOTION) != 0) {
            b.emotion = defaults.emotion;
        }
        if ((taken & Builder.SET_VOICE) != 0) {
            b.voice = defaults.voice;
        }
        if ((taken & Builder.SET_SHAPE) != 0) {
            b.shape = defaults.shape;
        }
        if ((taken & Builder.SET_TINT) != 0) {
            b.tint = defaults.tint;
        }
        if ((taken & Builder.SET_TYPING_SPEED) != 0) {
            b.typingSpeed = defaults.typingSpeed;
        }
        if ((taken & Builder.SET_DURATION) != 0) {
            b.durationTicks = defaults.durationTicks;
        }
        if ((taken & Builder.SET_THINKING) != 0) {
            b.thinkingTicks = defaults.thinkingTicks;
        }
        if ((taken & Builder.SET_CHAT) != 0) {
            b.alsoInChat = defaults.alsoInChat;
        }
        if ((taken & Builder.SET_SPEAKER_NAME) != 0) {
            b.speakerName = defaults.speakerName;
        }
        if ((taken & Builder.SET_SKIN) != 0) {
            b.skin = defaults.skin;
        }
        b.set |= taken;
        return b.build();
    }

    /**
     * Gives the line.
     *
     * @return the text, which may contain Barks markup
     */
    public Component text() {
        return text;
    }

    /**
     * Gives the bubble shape.
     *
     * @return the shape; {@link BarkShape#SPEECH} by default
     */
    public BarkShape shape() {
        return shape;
    }

    /**
     * Gives the emotion id.
     *
     * @return the id of the emotion; {@code barks:neutral} by default
     */
    public Identifier emotion() {
        return emotion;
    }

    /**
     * Gives the voice id.
     *
     * @return the voice id, or empty for no voice: the line is silent
     */
    public Optional<Identifier> voice() {
        return Optional.ofNullable(voice);
    }

    /**
     * Gives the typing speed. The emotion's typing speed multiplier applies on top of it.
     *
     * @return characters per second before the emotion's multiplier, or empty for the default, 40
     */
    public OptionalDouble typingSpeed() {
        return Double.isNaN(typingSpeed) ? OptionalDouble.empty() : OptionalDouble.of(typingSpeed);
    }

    /**
     * Gives the fixed hold: how long the line stays after its typing finishes, before the speaker's next line. It is not the
     * bubble's whole display time, which adds the thinking pause, the typing and the linger.
     *
     * @return the hold in ticks, or empty to size it from the text
     */
    public OptionalInt durationTicks() {
        return durationTicks < 0 ? OptionalInt.empty() : OptionalInt.of(durationTicks);
    }

    /**
     * Gives the time spent on the thinking dots before the text starts.
     *
     * @return the time in ticks; 0 by default
     */
    public int thinkingTicks() {
        return thinkingTicks;
    }

    /**
     * Tells whether this line replaces what the speaker is saying.
     *
     * @return true if, when it is queued, it interrupts the current line and the lines queued before it, except lines
     *     waiting for players in private copies
     */
    public boolean interrupt() {
        return interrupt;
    }

    /**
     * Tells whether the line is also sent to chat.
     *
     * @return true if the line is also sent as a chat message
     */
    public boolean alsoInChat() {
        return alsoInChat;
    }

    /**
     * Gives the name shown for the speaker: on the name tab over the speaker's newest bubble, and in chat.
     *
     * @return the name, or empty for the speaker's name: an entity's name, or a block's; a point and a screen spot have none
     */
    public Optional<Component> speakerName() {
        return Optional.ofNullable(speakerName);
    }

    /**
     * Gives the bubble tint.
     *
     * @return the RGB colour, or empty for the default
     */
    public OptionalInt tint() {
        return tint < 0 ? OptionalInt.empty() : OptionalInt.of(tint);
    }

    /**
     * Gives the skin the line asks for: a resource pack's skin, or a built-in style as {@code barks:<style>}. Each player's
     * client decides what the bubble looks like, so a request is not a promise (see {@link Builder#skin(Identifier)}).
     *
     * @return the skin's id, or empty to leave the look to the player
     */
    public Optional<Identifier> skin() {
        return Optional.ofNullable(skin);
    }

    /**
     * Gives the visible range.
     *
     * @return the range in blocks, or empty to use the shape's range
     */
    public OptionalDouble range() {
        return Double.isNaN(range) ? OptionalDouble.empty() : OptionalDouble.of(range);
    }

    /**
     * Gives the players who may see the line.
     *
     * @return an unmodifiable set of player UUIDs, or empty if everyone in range sees it
     */
    public Optional<Set<UUID>> audience() {
        return Optional.ofNullable(audience);
    }

    /**
     * Compares this bark with another by value. The text compares as a {@link Component} (contents, style and siblings), so
     * two barks with the same {@link #toString()} can still be unequal.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a bark with the same text and every option the same
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof Bark other)) {
            return false;
        }
        return text.equals(other.text)
                && shape == other.shape
                && emotion.equals(other.emotion)
                && Objects.equals(voice, other.voice)
                && Double.compare(typingSpeed, other.typingSpeed) == 0
                && durationTicks == other.durationTicks
                && thinkingTicks == other.thinkingTicks
                && interrupt == other.interrupt
                && alsoInChat == other.alsoInChat
                && Objects.equals(speakerName, other.speakerName)
                && tint == other.tint
                && Objects.equals(skin, other.skin)
                && Double.compare(range, other.range) == 0
                && Objects.equals(audience, other.audience);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the text and every option
     */
    @Override
    public int hashCode() {
        return Objects.hash(text, shape, emotion, voice, typingSpeed, durationTicks, thinkingTicks, interrupt, alsoInChat,
                speakerName, tint, skin, range, audience);
    }

    /**
     * Describes this bark for logs: the text, then only the options that differ from the defaults. The audience shows as a
     * player count.
     *
     * @return a string such as {@code Bark{text="Hi", shape=SHOUT, interrupt}}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Bark{text=\"").append(text.getString()).append('"');
        if (shape != BarkShape.SPEECH) {
            sb.append(", shape=").append(shape);
        }
        if (!emotion.equals(NEUTRAL)) {
            sb.append(", emotion=").append(emotion);
        }
        if (voice != null) {
            sb.append(", voice=").append(voice);
        }
        if (!Double.isNaN(typingSpeed)) {
            sb.append(", typingSpeed=").append(typingSpeed);
        }
        if (durationTicks >= 0) {
            sb.append(", duration=").append(durationTicks);
        }
        if (thinkingTicks != 0) {
            sb.append(", thinking=").append(thinkingTicks);
        }
        if (interrupt) {
            sb.append(", interrupt");
        }
        if (alsoInChat) {
            sb.append(", alsoInChat");
        }
        if (speakerName != null) {
            sb.append(", speakerName=\"").append(speakerName.getString()).append('"');
        }
        if (tint >= 0) {
            sb.append(", tint=").append(String.format("#%06X", tint));
        }
        if (skin != null) {
            sb.append(", skin=").append(skin);
        }
        if (!Double.isNaN(range)) {
            sb.append(", range=").append(range);
        }
        if (audience != null) {
            sb.append(", audience=").append(audience.size()).append(audience.size() == 1 ? " player" : " players");
        }
        return sb.append('}').toString();
    }

    /** Builds a {@link Bark}. A builder is mutable and not thread-safe. */
    public static final class Builder {
        private Component text;
        private BarkShape shape = BarkShape.SPEECH;
        private Identifier emotion = NEUTRAL;
        private @Nullable Identifier voice;
        private double typingSpeed = Double.NaN;
        private int durationTicks = -1;
        private int thinkingTicks;
        private boolean interrupt;
        private boolean alsoInChat;
        private @Nullable Component speakerName;
        private int tint = -1;
        private @Nullable Identifier skin;
        private double range = Double.NaN;
        private @Nullable Set<UUID> audience;
        private int set;

        private static final int SET_EMOTION = 1;
        private static final int SET_VOICE = 1 << 1;
        private static final int SET_SHAPE = 1 << 2;
        private static final int SET_TINT = 1 << 3;
        private static final int SET_TYPING_SPEED = 1 << 4;
        private static final int SET_DURATION = 1 << 5;
        private static final int SET_THINKING = 1 << 6;
        private static final int SET_CHAT = 1 << 7;
        private static final int SET_SPEAKER_NAME = 1 << 8;
        private static final int SET_SKIN = 1 << 9;

        private Builder(Component text) {
            this.text = text;
        }

        /**
         * Replaces the line. A {@link BarkEvents.BeforeSay} listener uses it with {@link Bark#toBuilder()} to change what a
         * bark says, as a word filter does, and keeps every other option.
         *
         * @param text the line to show; it may contain Barks markup
         * @return this builder
         * @throws NullPointerException if {@code text} is null
         */
        public Builder text(Component text) {
            this.text = Objects.requireNonNull(text, "text");
            return this;
        }

        /**
         * Sets the bubble shape.
         *
         * @param shape the shape
         * @return this builder
         * @throws NullPointerException if {@code shape} is null
         */
        public Builder shape(BarkShape shape) {
            this.shape = Objects.requireNonNull(shape, "shape");
            this.set |= SET_SHAPE;
            return this;
        }

        /**
         * Sets the emotion by id.
         *
         * @param emotion the id of a registered emotion
         * @return this builder
         * @throws NullPointerException if {@code emotion} is null
         */
        public Builder emotion(Identifier emotion) {
            this.emotion = Objects.requireNonNull(emotion, "emotion");
            this.set |= SET_EMOTION;
            return this;
        }

        /**
         * Sets the emotion from a value.
         *
         * @param emotion the emotion; only its id is kept
         * @return this builder
         * @throws NullPointerException if {@code emotion} is null
         */
        public Builder emotion(BarkEmotion emotion) {
            return emotion(emotion.id());
        }

        /**
         * Sets the voice by id.
         *
         * @param voice the id of a registered voice
         * @return this builder
         * @throws NullPointerException if {@code voice} is null
         */
        public Builder voice(Identifier voice) {
            this.voice = Objects.requireNonNull(voice, "voice");
            this.set |= SET_VOICE;
            return this;
        }

        /**
         * Sets the voice from a value.
         *
         * @param voice the voice; only its id is kept
         * @return this builder
         * @throws NullPointerException if {@code voice} is null
         */
        public Builder voice(BarkVoice voice) {
            return voice(voice.id());
        }

        /**
         * Sets the typing speed. The emotion's typing speed multiplier still applies on top of it, so a sad line set to 40 types
         * at 24.
         *
         * @param charactersPerSecond characters typed per second, before the emotion's multiplier
         * @return this builder
         * @throws IllegalArgumentException if the speed is not positive and finite
         */
        public Builder typingSpeed(double charactersPerSecond) {
            if (!(charactersPerSecond > 0) || Double.isInfinite(charactersPerSecond)) {
                throw new IllegalArgumentException("typingSpeed must be positive: " + charactersPerSecond);
            }
            this.typingSpeed = charactersPerSecond;
            this.set |= SET_TYPING_SPEED;
            return this;
        }

        /**
         * Sets a fixed hold instead of one sized from the text: how long the line stays after its typing finishes, before the
         * speaker's next line starts. The bubble shows longer than that, as the thinking pause, the typing and the linger
         * come on top.
         *
         * @param ticks the hold in ticks
         * @return this builder
         * @throws IllegalArgumentException if {@code ticks} is negative
         */
        public Builder duration(int ticks) {
            if (ticks < 0) {
                throw new IllegalArgumentException("duration must not be negative: " + ticks);
            }
            this.durationTicks = ticks;
            this.set |= SET_DURATION;
            return this;
        }

        /**
         * Shows thinking dots for a while before the text starts.
         *
         * @param ticks the time in ticks
         * @return this builder
         * @throws IllegalArgumentException if {@code ticks} is negative
         */
        public Builder thinking(int ticks) {
            if (ticks < 0) {
                throw new IllegalArgumentException("thinking must not be negative: " + ticks);
            }
            this.thinkingTicks = ticks;
            this.set |= SET_THINKING;
            return this;
        }

        /**
         * Makes the line interrupt what the speaker is saying. It acts when the line is queued: the speaker's current line
         * and the lines queued before this one end as {@link BarkOutcome#INTERRUPTED}, and this one starts at once. Lines
         * queued after it still play, so in a {@link Barks#sayAll sayAll} set it on the first bark only: on a later one it
         * drops the earlier barks of the same list. A queued line that waits for players in private copies with the speaker,
         * as one said to them alone does, keeps waiting, and this one is held back from those players anyway.
         *
         * @return this builder
         */
        public Builder interrupt() {
            return interrupt(true);
        }

        /**
         * Sets whether the line interrupts what the speaker is saying, as {@link #interrupt()} describes.
         *
         * @param interrupt true to interrupt
         * @return this builder
         */
        public Builder interrupt(boolean interrupt) {
            this.interrupt = interrupt;
            return this;
        }

        /**
         * Also sends the line to chat.
         *
         * @return this builder
         */
        public Builder alsoInChat() {
            return alsoInChat(true);
        }

        /**
         * Sets whether the line is also sent to chat.
         *
         * @param alsoInChat true to send it to chat too
         * @return this builder
         */
        public Builder alsoInChat(boolean alsoInChat) {
            this.alsoInChat = alsoInChat;
            this.set |= SET_CHAT;
            return this;
        }

        /**
         * Sets the speaker name shown with the line, in place of the speaker's name: an entity's name or a block's. It names
         * a point or a screen spot, which have none.
         *
         * <p>The name is the one on the name tab and in chat. A name given here is the speaker's own, so the line's bubble
         * carries it on a tab whatever the speaker is, while it is the speaker's newest bubble; without one, only the lines of
         * a player and of an entity with a custom name get a tab. An empty name means no name: no tab, and a chat line of
         * just the words. A name of only spaces gets no tab either.
         *
         * @param speakerName the name
         * @return this builder
         * @throws NullPointerException if {@code speakerName} is null
         */
        public Builder speakerName(Component speakerName) {
            this.speakerName = Objects.requireNonNull(speakerName, "speakerName");
            this.set |= SET_SPEAKER_NAME;
            return this;
        }

        /**
         * Tints the bubble.
         *
         * @param rgb the colour as {@code 0xRRGGBB}; the alpha byte is ignored
         * @return this builder
         */
        public Builder tint(int rgb) {
            this.tint = rgb & 0xFFFFFF;
            this.set |= SET_TINT;
            return this;
        }

        /**
         * Asks for a skin for the line's bubble: a skin a resource pack has in {@code assets/<namespace>/barks/skins/}, or a
         * built-in style as {@code barks:<style>}, like {@code barks:marble}, which shows a pack's redraw of it if the player
         * has one. The id is sent to each player's client, which decides: a pack's rule for the speaker wins over it, and a
         * player who doesn't have the skin, or who turned Show NPC Skins off, sees their own pick.
         *
         * @param id the skin's id
         * @return this builder
         * @throws NullPointerException if {@code id} is null
         */
        public Builder skin(Identifier id) {
            this.skin = Objects.requireNonNull(id, "skin");
            this.set |= SET_SKIN;
            return this;
        }

        /**
         * Overrides how far away the line can be seen.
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
         * Limits the line to these players. Only their UUIDs are kept.
         *
         * @param players the players who may see the line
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
         * Limits the line to the players with these UUIDs, like {@link #to(Collection)}. A bark built anew from another one keeps
         * its audience with {@code other.audience().ifPresent(builder::audience)}; {@link Bark#toBuilder()} keeps it anyway.
         *
         * @param players the UUIDs of the players who may see the line; the set is copied
         * @return this builder
         * @throws NullPointerException if {@code players} or any UUID in it is null
         */
        public Builder audience(Set<UUID> players) {
            this.audience = Set.copyOf(players);
            return this;
        }

        /**
         * Builds the bark.
         *
         * @return an immutable bark
         */
        public Bark build() {
            return new Bark(this);
        }
    }
}
