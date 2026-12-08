package net.slk.barks.core.config;

/** Client-side settings, stored in {@code barks-client.json}. */
public final class ClientConfig {
    /** The size bubbles over speakers are drawn at by default ({@link #bubbleSize}): three quarters of a name tag's. */
    public static final double DEFAULT_BUBBLE_SIZE = 0.75;
    /** The smallest {@link #bubbleSize}. */
    public static final double MIN_BUBBLE_SIZE = 0.5;
    /** The largest {@link #bubbleSize}. */
    public static final double MAX_BUBBLE_SIZE = 1.5;
    /** How far away a bubble starts to fade by default ({@link #fadeStart}), in blocks. */
    public static final double DEFAULT_FADE_START = 8;
    /** The nearest {@link #fadeStart}, in blocks. */
    public static final double MIN_FADE_START = 4;
    /** The farthest {@link #fadeStart}, in blocks. */
    public static final double MAX_FADE_START = 32;
    /** How faint a bubble gets by the edge of its range by default ({@link #farOpacity}). */
    public static final double DEFAULT_FAR_OPACITY = 0.35;
    /** The faintest {@link #farOpacity}. */
    public static final double MIN_FAR_OPACITY = 0.1;
    /** The least faint {@link #farOpacity}: no fade. */
    public static final double MAX_FAR_OPACITY = 1;

    public BubbleStyleKind style = BubbleStyleKind.DEFAULT;
    /**
     * The player's skin, by id, like {@code mypack:wood_sign}, which their bubbles wear over {@link #style}; empty for none.
     * A skin the player's resource packs no longer give leaves the style.
     */
    public String skin = "";
    public double darkness = 0.35;
    /**
     * How big bubbles over speakers, and their replies, are drawn: a factor on the world size of a font pixel, which at 1 is
     * a name tag's, from {@link #MIN_BUBBLE_SIZE} to {@link #MAX_BUBBLE_SIZE}. Text wraps in font pixels, so a line keeps
     * its rows at any size. A screen spot's bubbles follow the GUI scale instead, as the rest of the HUD does.
     */
    public double bubbleSize = DEFAULT_BUBBLE_SIZE;
    /** Whether a speaker with a name of its own shows it on a tab over its newest bubble. */
    public boolean nameTabs = true;
    /**
     * Show NPC Skins: whether a bubble may wear the look a resource pack's rule gives its speaker, or the look its line asks
     * for. Off, every bubble wears the player's own skin or style.
     */
    public boolean npcSkins = true;
    public boolean seeThroughWalls = false;
    /**
     * Distance Fade: whether bubbles over speakers fade as they get farther away, from {@link #fadeStart} to
     * {@link #farOpacity} at the edge of their range, where they then fade out, so a busy place stays readable. The speaker
     * the player is talking with stays clear. Neither replies nor a screen spot's bubbles take it.
     */
    public boolean distanceFade = true;
    /** Fade Start: how far away a bubble starts to fade ({@link #distanceFade}), in blocks, from 4 to 32. */
    public double fadeStart = DEFAULT_FADE_START;
    /**
     * Far Opacity: how faint a bubble gets by the edge of its range ({@link #distanceFade}), where it then fades out, from
     * 0.1 to 1.
     */
    public double farOpacity = DEFAULT_FAR_OPACITY;
    /**
     * Fade Up Close: whether bubbles over speakers and their replies fade out as the camera comes close, so they never fill
     * the screen. Off, replies stay whole and aimable however close, so a conversation can always go on, as for a player
     * stuck in their speaker's block; a speaker's bubbles still fade.
     */
    public boolean fadeUpClose = true;
    public boolean copyToChat = false;
    public int bubblesPerSpeaker = 3;
    /** Maximum distance to show bubbles at; 0 means the server's range. */
    public double maxRange = 0;
    public boolean reducedMotion = false;
    /** The colour of each kind a line's tags mark, such as items; a missing or misspelled one is its kind's default. */
    public KindColors kindColors = KindColors.DEFAULTS;

    /**
     * Clamps every value into its valid range in place, and returns this config. A number that is not finite (Gson reads
     * {@code NaN} and {@code Infinity}) is reset to its default, as is a kind colour the file leaves out or misspells. A
     * skin of {@code null} is none.
     */
    public ClientConfig sanitized() {
        ClientConfig defaults = new ClientConfig();
        if (style == null) style = defaults.style;
        if (skin == null) skin = defaults.skin;
        darkness = Double.isFinite(darkness) ? Math.max(0, Math.min(1, darkness)) : defaults.darkness;
        bubbleSize = Double.isFinite(bubbleSize) ? Math.max(MIN_BUBBLE_SIZE, Math.min(MAX_BUBBLE_SIZE, bubbleSize))
                : defaults.bubbleSize;
        fadeStart = Double.isFinite(fadeStart) ? Math.max(MIN_FADE_START, Math.min(MAX_FADE_START, fadeStart))
                : defaults.fadeStart;
        farOpacity = Double.isFinite(farOpacity) ? Math.max(MIN_FAR_OPACITY, Math.min(MAX_FAR_OPACITY, farOpacity))
                : defaults.farOpacity;
        bubblesPerSpeaker = Math.max(1, Math.min(10, bubblesPerSpeaker));
        if (!Double.isFinite(maxRange) || maxRange < 0) maxRange = defaults.maxRange;
        kindColors = kindColors == null ? KindColors.DEFAULTS : kindColors.orDefaults();
        return this;
    }
}
