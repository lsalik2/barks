package net.slk.barks.api;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.Identifier;

/**
 * A markup tag a mod defines, such as {@code <mymod:technique>}: a colour and text styles for the words inside it. Build
 * one with {@link #builder(Identifier, ChatFormatting)} or {@link #builder(Identifier, int)} and register it with
 * {@link BarkTags#register(BarkTag)}.
 */
public final class BarkTag {
    private final Identifier id;
    private final ChatFormatting namedColor;
    private final int rgb;
    private final boolean bold;
    private final boolean italic;
    private final boolean underlined;
    private final boolean strikethrough;
    private final boolean obfuscated;

    private BarkTag(Builder b) {
        this.id = b.id;
        this.namedColor = b.namedColor;
        this.rgb = b.rgb;
        this.bold = b.bold;
        this.italic = b.italic;
        this.underlined = b.underlined;
        this.strikethrough = b.strikethrough;
        this.obfuscated = b.obfuscated;
    }

    /**
     * Starts a tag with one of Minecraft's 16 colours.
     *
     * @param id    the tag's name, as {@code namespace:path}
     * @param color the colour of the tag's words
     * @return a builder
     * @throws IllegalArgumentException if {@code color} is a style such as bold, not a colour
     */
    public static Builder builder(Identifier id, ChatFormatting color) {
        Objects.requireNonNull(color, "color");
        if (color.ordinal() > ChatFormatting.WHITE.ordinal()) { // the 16 colours come first
            throw new IllegalArgumentException("Not a colour: " + color);
        }
        return new Builder(id, color, 0);
    }

    /**
     * Starts a tag with an exact colour.
     *
     * @param id  the tag's name, as {@code namespace:path}
     * @param rgb the colour of the tag's words; the alpha byte is ignored
     * @return a builder
     */
    public static Builder builder(Identifier id, int rgb) {
        return new Builder(id, null, rgb & 0xFFFFFF);
    }

    /**
     * Returns the tag's name.
     *
     * @return the id, written in a line as {@code <namespace:path>}
     */
    public Identifier id() {
        return id;
    }

    /**
     * Returns the tag's colour if it is one of Minecraft's 16.
     *
     * @return the colour, or empty if the tag has an exact colour
     */
    public Optional<ChatFormatting> namedColor() {
        return Optional.ofNullable(namedColor);
    }

    /**
     * Returns the tag's colour if it is an exact one.
     *
     * @return the colour as {@code 0xRRGGBB}, or empty if the tag has a named colour
     */
    public OptionalInt rgb() {
        return namedColor == null ? OptionalInt.of(rgb) : OptionalInt.empty();
    }

    /**
     * Returns whether the tag makes its words bold.
     *
     * @return {@code true} if bold
     */
    public boolean bold() {
        return bold;
    }

    /**
     * Returns whether the tag makes its words italic.
     *
     * @return {@code true} if italic
     */
    public boolean italic() {
        return italic;
    }

    /**
     * Returns whether the tag underlines its words.
     *
     * @return {@code true} if underlined
     */
    public boolean underlined() {
        return underlined;
    }

    /**
     * Returns whether the tag strikes its words through.
     *
     * @return {@code true} if struck through
     */
    public boolean strikethrough() {
        return strikethrough;
    }

    /**
     * Returns whether the tag scrambles its words.
     *
     * @return {@code true} if obfuscated
     */
    public boolean obfuscated() {
        return obfuscated;
    }

    /** Builds a {@link BarkTag}. */
    public static final class Builder {
        private final Identifier id;
        private final ChatFormatting namedColor;
        private final int rgb;
        private boolean bold;
        private boolean italic;
        private boolean underlined;
        private boolean strikethrough;
        private boolean obfuscated;

        private Builder(Identifier id, ChatFormatting namedColor, int rgb) {
            this.id = Objects.requireNonNull(id, "id");
            this.namedColor = namedColor;
            this.rgb = rgb;
        }

        /**
         * Makes the tag's words bold.
         *
         * @return this builder
         */
        public Builder bold() {
            bold = true;
            return this;
        }

        /**
         * Makes the tag's words italic.
         *
         * @return this builder
         */
        public Builder italic() {
            italic = true;
            return this;
        }

        /**
         * Underlines the tag's words.
         *
         * @return this builder
         */
        public Builder underlined() {
            underlined = true;
            return this;
        }

        /**
         * Strikes the tag's words through.
         *
         * @return this builder
         */
        public Builder strikethrough() {
            strikethrough = true;
            return this;
        }

        /**
         * Scrambles the tag's words.
         *
         * @return this builder
         */
        public Builder obfuscated() {
            obfuscated = true;
            return this;
        }

        /**
         * Builds the tag.
         *
         * @return the tag
         */
        public BarkTag build() {
            return new BarkTag(this);
        }
    }
}
