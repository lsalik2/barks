package net.slk.barks.test;

import java.util.concurrent.atomic.AtomicInteger;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.Event;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.client.BarkBubble;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.api.client.BarkEdgeEffect;
import net.slk.barks.api.client.BarkExtras;
import net.slk.barks.api.client.BarkLetter;
import net.slk.barks.api.client.BarkLetterEffect;
import net.slk.barks.api.client.BarkOutline;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The client half of the test mod's effects, whose common half {@link BarksTestContent} registers: the code that draws each,
 * as a mod registers it in its client initializer. Each effect counts its calls, so a check can tell Barks called it.
 *
 * <p>It also checks, after Barks has submitted each frame's bubbles, that the level's pose stack is back where it started,
 * and logs an error if it isn't, which fails whichever check is running. The game makes the same check of that stack, but
 * just before Fabric API's submits event, where Barks submits, so it never sees a push Barks left unpopped.
 */
public class BarksTestClient implements ClientModInitializer {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks-test");
    /** The phase of the level's submits event that comes after the default one, where Barks submits its bubbles. */
    private static final Identifier AFTER_BARKS = Identifier.fromNamespaceAndPath("barks_test", "after_barks");

    /** How many times {@code barks_test:jitter} was called. */
    public static final AtomicInteger JITTER_CALLS = new AtomicInteger();
    /** How many times {@code barks_test:glow} was called, to pose a letter or to draw its extras. */
    public static final AtomicInteger GLOW_CALLS = new AtomicInteger();
    /** How many times {@code barks_test:glow} drew its extras around a letter. */
    public static final AtomicInteger EXTRAS_CALLS = new AtomicInteger();
    /** How many times {@code barks_test:sway} was called. */
    public static final AtomicInteger SWAY_CALLS = new AtomicInteger();
    /** How many times {@code barks_test:flicker} was called. */
    public static final AtomicInteger FLICKER_CALLS = new AtomicInteger();
    /** How many times {@code barks_test:static} was called. */
    public static final AtomicInteger STATIC_CALLS = new AtomicInteger();
    /** How many times {@code barks_test:crackle} shaped an outline. */
    public static final AtomicInteger CRACKLE_CALLS = new AtomicInteger();
    /** How many times {@code barks_test:runaway} was called to draw a letter's extras. */
    public static final AtomicInteger RUNAWAY_CALLS = new AtomicInteger();

    /** The symbols the jitter swaps a letter for. */
    private static final String SWAPS = "#%&@$";
    /** The glow's colour for its letters, as 0xRRGGBB. */
    private static final int GLOW_RGB = 0xFFE066;
    /** The glow's colour for the copies around each letter, as 0xAARRGGBB. */
    static final int HALO = 0x60FFD000;
    /** The flicker's opacity on the ticks it dims. */
    static final float DIM = 0.55f;
    /** How long the runaway's line shows, in ticks, before its letters run away: by then its box is open. */
    static final float RUNAWAY_AFTER = 20;

    @Override
    public void onInitializeClient() {
        LevelRenderEvents.COLLECT_SUBMITS.addPhaseOrdering(Event.DEFAULT_PHASE, AFTER_BARKS);
        LevelRenderEvents.COLLECT_SUBMITS.register(AFTER_BARKS, context -> {
            if (!context.poseStack().isEmpty()) {
                // The game's own words, as its check would throw them.
                LOGGER.error("Barks left the level's pose stack pushed", new IllegalStateException("Pose stack not empty"));
            }
        });
        BarkClientEffects.registerLetterEffect(BarksTestContent.JITTER, BarksTestClient::jitter);
        BarkClientEffects.registerLetterEffect(BarksTestContent.GLOW, new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {
                GLOW_CALLS.incrementAndGet();
                letter.color(GLOW_RGB);
            }

            @Override
            public void extras(BarkLetter letter, BarkExtras extras) {
                GLOW_CALLS.incrementAndGet();
                EXTRAS_CALLS.incrementAndGet();
                int glyph = letter.codePoint();
                extras.glyph(glyph, -1, 0, HALO);
                extras.glyph(glyph, 1, 0, HALO);
                extras.glyph(glyph, 0, -1, HALO);
                extras.glyph(glyph, 0, 1, HALO);
            }
        });
        BarkClientEffects.registerLetterEffect(BarksTestContent.SWAY, BarksTestClient::sway);
        BarkClientEffects.registerLetterEffect(BarksTestContent.RUNAWAY, new BarkLetterEffect() {
            @Override
            public void pose(BarkLetter letter) {}

            @Override
            public void extras(BarkLetter letter, BarkExtras extras) {
                RUNAWAY_CALLS.incrementAndGet();
                if (letter.ticks() >= RUNAWAY_AFTER) {
                    runaway(letter.codePoint(), extras);
                }
            }
        });
        BarkClientEffects.registerBubbleEffect(BarksTestContent.FLICKER, BarksTestClient::flicker);
        BarkClientEffects.registerBubbleEffect(BarksTestContent.STATIC, BarksTestClient::staticArrival);
        BarkClientEffects.registerEdgeEffect(BarksTestContent.CRACKLE, new BarkEdgeEffect() {
            @Override
            public void shape(BarkOutline outline) {
                crackle(outline);
            }

            @Override
            public int reach() {
                return 3;
            }

            @Override
            public boolean animated() {
                return true;
            }
        });
    }

    /**
     * The jitter: shifts each letter by up to {@code amount} pixels each way, a whole pixel or none, to a spot picked from
     * the bubble's seed and the letter's index that changes every 2 ticks; and on one tick in every 6, a different tick for
     * each letter, draws one of {@code #%&@$} in its place.
     */
    private static void jitter(BarkLetter letter) {
        JITTER_CALLS.incrementAndGet();
        float amount = letter.settings().get("amount");
        int tick = (int) Math.floor(letter.ticks());
        int spot = mix(letter.seed(), letter.index(), Math.floorDiv(tick, 2));
        letter.offsetX(letter.offsetX() + (Math.floorMod(spot, 3) - 1) * amount);
        letter.offsetY(letter.offsetY() + (Math.floorMod(spot >>> 8, 3) - 1) * amount);
        if (Math.floorMod(tick + letter.index(), 6) == 0) {
            int pick = mix(letter.seed(), letter.index(), Math.floorDiv(tick, 6));
            letter.glyph(SWAPS.charAt(Math.floorMod(pick, SWAPS.length())));
        }
    }

    /** The sway, the cheap effect: moves each letter up and down along a wave of {@code height} pixels, and nothing else. */
    private static void sway(BarkLetter letter) {
        SWAY_CALLS.incrementAndGet();
        float height = letter.settings().get("height");
        letter.offsetY(letter.offsetY() + (float) Math.sin((letter.ticks() + letter.index() * 4) / 6) * height);
    }

    /**
     * The runaway: draws a copy of the letter behind it, then calls itself to draw the next, without end, as a mod's effect
     * may by mistake. Each call goes deeper into drawing a copy than into itself, so the stack runs out inside the drawing.
     */
    private static void runaway(int glyph, BarkExtras extras) {
        extras.glyph(glyph, 0, 0, HALO);
        runaway(glyph, extras);
    }

    /** The flicker: dims the bubble to {@link #DIM} of its opacity on the ticks it {@link #dims dims}. */
    private static void flicker(BarkBubble bubble) {
        FLICKER_CALLS.incrementAndGet();
        if (dims(bubble.ticks(), bubble.settings().get("speed"))) {
            bubble.alpha(bubble.alpha() * DIM);
        }
    }

    /**
     * Whether the flicker dims at a time: on every third whole tick, the ticks scaled by its speed.
     *
     * @param ticks the ticks since the bubble showed
     * @param speed the flicker's speed setting
     * @return true while it dims
     */
    static boolean dims(float ticks, float speed) {
        return Math.floorMod((int) Math.floor(ticks * speed), 3) == 0;
    }

    /**
     * The static arrival: only the tail shows for the first quarter, then the box opens upward in steps of a quarter,
     * shaking 2 pixels left or right, picked each tick from the bubble's seed, less as it opens, until it stands still.
     */
    private static void staticArrival(BarkBubble bubble) {
        STATIC_CALLS.incrementAndGet();
        float progress = bubble.progress();
        bubble.bodyHidden(progress < 0.25f);
        int side = (mix(bubble.seed(), (int) Math.floor(bubble.ticks()), 0) & 1) == 0 ? -1 : 1;
        bubble.offsetX(bubble.offsetX() + side * 2 * (1 - progress));
        bubble.openHeight((float) Math.floor(progress * 4) / 4);
    }

    /**
     * The crackle: fills a sawtooth zigzag one to three pixels out from the box's top and sides, its teeth leaning one way,
     * which moves along by a pixel each tick.
     */
    private static void crackle(BarkOutline outline) {
        CRACKLE_CALLS.incrementAndGet();
        int width = outline.width();
        int height = outline.height();
        int tick = outline.ticks();
        for (int x = 0; x < width; x++) {
            for (int out = 1, reach = sawtooth(x - tick); out <= reach; out++) {
                outline.fill(x, -out);
            }
        }
        for (int y = 0; y < height; y++) {
            for (int out = 1, reach = sawtooth(y + tick); out <= reach; out++) {
                outline.fill(-out, y);
                outline.fill(width - 1 + out, y);
            }
        }
    }

    /** How far the crackle reaches out at a step along an edge: 1, 2, 3, then again. */
    private static int sawtooth(int step) {
        return Math.floorMod(step, 3) + 1;
    }

    /** Mixes three numbers into one that looks random, the same each time for the same three. */
    private static int mix(int a, int b, int c) {
        int h = a * 0x9E3779B1 ^ b * 0x85EBCA77 ^ c * 0xC2B2AE3D;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        h *= 0x297A2D39;
        h ^= h >>> 15;
        return h;
    }
}
