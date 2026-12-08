package net.slk.barks.client.skin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;

import com.google.gson.JsonParser;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import org.junit.jupiter.api.Test;

/**
 * Which look each bubble gets: a pack's rule, then the line's request, then the player's skin, then the player's style (or
 * a pack's redraw of it), each passed over when the player lacks it; and the player's pick on the options screen.
 */
class SkinChoiceTest {
    /** A skin for a 14x9 picture. */
    private static final String PLAIN = """
            {"texture": "test:sheet",
             "box": {"x": 0, "y": 0, "width": 9, "height": 9, "corner": 3},
             "tail": {"x": 9, "y": 0, "width": 5, "height": 3},
             "text": {"color": "#202020"}%s}""";
    private static final Identifier RULED = id("test:ruled");
    private static final Identifier REQUESTED = id("test:requested");
    private static final Identifier MINE = id("test:mine");
    /** A skin no pack gives. */
    private static final Identifier GONE = id("test:gone");
    private static final Skins SKINS = skins("test:ruled", "test:requested", "test:mine");

    @Test
    void aRuleBeatsARequest() {
        assertEquals(RULED, skinOf(styleFor(SKINS, picking(MINE), RULED, REQUESTED)));
        assertEquals(RULED, skinOf(styleFor(SKINS, picking(MINE), RULED, null)));
    }

    @Test
    void aRequestBeatsThePlayersPick() {
        assertEquals(REQUESTED, skinOf(styleFor(SKINS, picking(MINE), null, REQUESTED)));
        assertEquals(MINE, skinOf(styleFor(SKINS, picking(MINE), null, null)));
        ClientConfig parchment = new ClientConfig();
        parchment.style = BubbleStyleKind.PARCHMENT;
        assertEquals(REQUESTED, skinOf(styleFor(SKINS, parchment, null, REQUESTED)), "it beats the player's style too");
    }

    @Test
    void npcSkinsOffIgnoresRulesAndRequests() {
        ClientConfig config = picking(MINE);
        config.npcSkins = false;
        assertEquals(MINE, skinOf(styleFor(SKINS, config, RULED, REQUESTED)));
        config.skin = "";
        config.style = BubbleStyleKind.PIXEL;
        assertSame(Styles.of(BubbleStyleKind.PIXEL), styleFor(SKINS, config, RULED, REQUESTED));
        // a rule or a request for a built-in style is off too
        assertSame(Styles.of(BubbleStyleKind.PIXEL), styleFor(SKINS, config, id("barks:parchment"), id("barks:marble")));
    }

    @Test
    void eachMissingSkinFallsThrough() {
        ClientConfig config = picking(MINE);
        config.style = BubbleStyleKind.PANEL;
        assertEquals(REQUESTED, skinOf(styleFor(SKINS, config, GONE, REQUESTED)), "a rule for a skin the player lacks");
        assertEquals(MINE, skinOf(styleFor(SKINS, config, GONE, GONE)), "and a request for one");
        config.skin = GONE.toString();
        assertSame(Styles.of(BubbleStyleKind.PANEL), styleFor(SKINS, config, GONE, GONE), "and the player's, its pack gone");
        config.skin = "Not an id!";
        assertSame(Styles.of(BubbleStyleKind.PANEL), styleFor(SKINS, config, null, null), "a skin the config misspells");
        config.skin = null;
        assertSame(Styles.of(BubbleStyleKind.PANEL), styleFor(SKINS, config, null, null), "a config not yet sanitized");
        assertEquals(id("barks:panel"), SkinChoice.picked(SKINS, config));
        assertSame(Styles.of(BubbleStyleKind.PANEL), styleFor(Skins.build(List.of(), List.of(), SkinChoiceTest::fail),
                picking(MINE, BubbleStyleKind.PANEL), RULED, REQUESTED), "with no skins at all");
    }

    @Test
    void aRequestForABuiltInStyleGivesThatStyle() {
        ClientConfig config = picking(MINE);
        assertSame(Styles.of(BubbleStyleKind.PARCHMENT), styleFor(SKINS, config, null, id("barks:parchment")));
        assertSame(Styles.of(BubbleStyleKind.MARBLE), styleFor(SKINS, config, id("barks:marble"), REQUESTED), "a rule's too");
        config.skin = "barks:gilded";
        assertSame(Styles.of(BubbleStyleKind.GILDED), styleFor(SKINS, config, null, null), "and the player's");
        // an id in Barks's namespace that names no style is a skin the player lacks
        assertSame(Styles.of(BubbleStyleKind.DEFAULT), styleFor(SKINS, new ClientConfig(), id("barks:fancy"), null));
    }

    @Test
    void aRedrawnStyleShowsThePacksArt() {
        Identifier redraw = id("barks:parchment");
        Skins redrawn = skins("barks:parchment", "test:mine");
        ClientConfig parchment = new ClientConfig();
        parchment.style = BubbleStyleKind.PARCHMENT;
        assertEquals(redraw, skinOf(styleFor(redrawn, parchment, null, null)), "the player's own style");
        assertEquals(redraw, skinOf(styleFor(redrawn, picking(MINE), redraw, null)), "a rule naming it");
        assertEquals(redraw, skinOf(styleFor(redrawn, picking(MINE), null, redraw)), "a request naming it");
        assertEquals(redraw, skinOf(styleFor(redrawn, picking(redraw), null, null)), "the player's skin naming it");
        assertSame(Styles.of(BubbleStyleKind.DEFAULT), styleFor(redrawn, new ClientConfig(), null, null),
                "a style no pack redraws is Barks's own");
    }

    @Test
    void theSameSkinGivesTheSameStyleObject() {
        BubbleStyle ruled = styleFor(SKINS, new ClientConfig(), MINE, null);
        assertSame(ruled, styleFor(SKINS, picking(MINE), null, null), "the same skin by another step");
        assertSame(ruled, styleFor(SKINS, picking(MINE), null, MINE));
        assertSame(ruled, SkinChoice.look(SKINS, MINE).orElseThrow());
        Skins before = Skins.current();
        try {
            Skins.set(SKINS);
            assertSame(ruled, SkinChoice.look(Skins.current(), MINE).orElseThrow(), "the current snapshot has the same skins");
        } finally {
            Skins.set(before);
        }
        BubbleStyle reloaded = SkinChoice.look(skins("test:ruled", "test:requested", "test:mine"), MINE).orElseThrow();
        assertEquals(MINE, skinOf(reloaded));
        assertNotSame(ruled, reloaded, "a reload's new skin is a new style, so nothing keeps the old one");
    }

    @Test
    void lookGivesAStyleItsRedrawAndASkin() {
        assertEquals(Optional.of(Styles.of(BubbleStyleKind.SILVER)), SkinChoice.look(SKINS, id("barks:silver")));
        assertEquals(MINE, skinOf(SkinChoice.look(SKINS, MINE).orElseThrow()));
        assertEquals(Optional.empty(), SkinChoice.look(SKINS, GONE));
        assertEquals(Optional.empty(), SkinChoice.look(SKINS, id("barks:fancy")));
        assertEquals(id("barks:silver"), skinOf(SkinChoice.look(skins("barks:silver"), id("barks:silver")).orElseThrow()));
    }

    @Test
    void thePlayersListIsTheEightStylesThenThePickableSkins() {
        Skins skins = Skins.build(List.of(loaded("test:zeta", ""), loaded("test:hidden", ", \"player_choice\": false"),
                loaded("barks:parchment", ""), loaded("test:alpha", "")), List.of(), SkinChoiceTest::fail);
        List<Identifier> expected = new ArrayList<>(Arrays.stream(BubbleStyleKind.values()).map(Skins::styleId).toList());
        expected.addAll(List.of(id("test:alpha"), id("test:zeta")));
        assertEquals(expected, SkinChoice.picks(skins));
    }

    @Test
    void theStyleOptionShowsALoadedSkinElseTheStyle() {
        assertEquals(MINE, SkinChoice.picked(SKINS, picking(MINE, BubbleStyleKind.MARBLE)));
        assertEquals(id("barks:marble"), SkinChoice.picked(SKINS, picking(GONE, BubbleStyleKind.MARBLE)), "its pack gone");
        ClientConfig noSkin = new ClientConfig();
        noSkin.style = BubbleStyleKind.TOOLTIP;
        assertEquals(id("barks:tooltip"), SkinChoice.picked(SKINS, noSkin));
        assertEquals(id("barks:tooltip"), SkinChoice.picked(SKINS, picking("Not an id!", BubbleStyleKind.TOOLTIP)));
    }

    @Test
    void anUnpickableSkinShowsAsTheStyleButIsStillWorn() {
        Skins skins = Skins.build(List.of(loaded("test:hidden", ", \"player_choice\": false")), List.of(), SkinChoiceTest::fail);
        ClientConfig config = picking(id("test:hidden"), BubbleStyleKind.MARBLE);
        assertEquals(id("barks:marble"), SkinChoice.picked(skins, config), "the option's cycle holds only what it lists");
        assertEquals(id("test:hidden"), skinOf(styleFor(skins, config, null, null)), "the bubbles wear the skin");
    }

    @Test
    void pickingASkinKeepsTheStyleAndPickingAStyleClearsTheSkin() {
        ClientConfig config = new ClientConfig();
        config.style = BubbleStyleKind.PIXEL;
        SkinChoice.pick(config, MINE);
        assertEquals(MINE.toString(), config.skin);
        assertEquals(BubbleStyleKind.PIXEL, config.style);
        SkinChoice.pick(config, id("barks:gilded"));
        assertEquals("", config.skin);
        assertEquals(BubbleStyleKind.GILDED, config.style);
    }

    @Test
    void aSkinIsLabelledByItsNameElseItsId() {
        Skins skins = Skins.build(List.of(loaded("test:named", ", \"name\": \"skin.test.named\""), loaded("test:plain", ""),
                loaded("barks:pixel", ", \"name\": \"skin.test.redraw\"")), List.of(), SkinChoiceTest::fail);
        TranslatableContents named = translatable(SkinChoice.label(skins, id("test:named")));
        assertEquals("skin.test.named", named.getKey());
        assertEquals("test:named", named.getFallback(), "a pack that doesn't translate the name shows the id");
        assertEquals("test:plain", assertInstanceOf(PlainTextContents.class,
                SkinChoice.label(skins, id("test:plain")).getContents()).text());
        // a style, redrawn or not, is labelled as the style
        assertEquals("barks.options.style.pixel", translatable(SkinChoice.label(skins, id("barks:pixel"))).getKey());
        assertEquals("barks.options.style.default", translatable(SkinChoice.label(skins, id("barks:default"))).getKey());
    }

    private static BubbleStyle styleFor(Skins skins, ClientConfig config, Identifier ruled, Identifier requested) {
        return SkinChoice.styleFor(skins, config, Optional.ofNullable(ruled), Optional.ofNullable(requested));
    }

    /** The id of the skin a style draws. */
    private static Identifier skinOf(BubbleStyle style) {
        return assertInstanceOf(SkinStyle.class, style).skin().id();
    }

    private static TranslatableContents translatable(Component label) {
        return assertInstanceOf(TranslatableContents.class, label.getContents());
    }

    /** A config whose player picks {@code skin}, over the Default style. */
    private static ClientConfig picking(Identifier skin) {
        return picking(skin, BubbleStyleKind.DEFAULT);
    }

    private static ClientConfig picking(Identifier skin, BubbleStyleKind style) {
        return picking(skin.toString(), style);
    }

    private static ClientConfig picking(String skin, BubbleStyleKind style) {
        ClientConfig config = new ClientConfig();
        config.skin = skin;
        config.style = style;
        return config;
    }

    /** A snapshot of plain skins of these ids. */
    private static Skins skins(String... ids) {
        return Skins.build(Arrays.stream(ids).map(id -> loaded(id, "")).toList(), List.of(), SkinChoiceTest::fail);
    }

    /** A plain skin of this id, with {@code extra} keys added to its file. */
    private static Skins.Loaded loaded(String id, String extra) {
        SkinSpec spec = SkinSpec.parse(JsonParser.parseString(PLAIN.formatted(extra))).getOrThrow();
        return new Skins.Loaded(id(id), "pack", spec, 14, 9, new int[14 * 9]);
    }

    private static Identifier id(String id) {
        return Identifier.parse(id);
    }

    private static void fail(String problem) {
        throw new AssertionError("unexpected problem: " + problem);
    }
}
