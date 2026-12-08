package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.TagEffect;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.markup.TextStyler;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.EffectTiming;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ClientMarkupTest {
    private static final String TAG = "barks_test:technique";

    @AfterEach
    void forget() {
        ClientHandshake.reset();
    }

    private static ParsedLine<Style> parse(String text) {
        return BarkMarkup.parse(List.of(new StyledRun<>(text, Style.EMPTY)), ClientMarkup.context());
    }

    private static void hello(Set<String> tags, Map<String, TagLook> modTags) {
        ClientHandshake.received(new ServerHelloPayload(2, "0.7.0", tags, true, modTags, Set.of(), Map.of()));
    }

    @Test
    void aSelfClosingModTagTheHelloDefinesShowsAsTextAndIsReported() {
        hello(Set.of("b", TAG), Map.of(TAG, new TagLook(new Paint.Named(NamedColor.DARK_AQUA), TextStyler.BOLD)));
        ParsedLine<Style> line = parse("a <" + TAG + "/> b");
        assertEquals("a <" + TAG + "/> b", line.plainText());
        assertEquals(Set.of("barks_test"), line.unknownTags()); // reported by the name before the colon, like any unknown tag
    }

    @Test
    void aStrayClosingModTagTheHelloDefinesShowsAsTextAndIsReported() {
        hello(Set.of(TAG), Map.of(TAG, new TagLook(new Paint.Named(NamedColor.DARK_AQUA), TextStyler.BOLD)));
        ParsedLine<Style> line = parse("a </" + TAG + "> b");
        assertEquals("a </" + TAG + "> b", line.plainText());
        assertEquals(Set.of("barks_test"), line.unknownTags()); // reported by the name before the colon, like any unknown tag
    }

    @Test
    void aWellFormedModTagStillDrawsItsLook() {
        hello(Set.of(TAG), Map.of(TAG, new TagLook(new Paint.Named(NamedColor.DARK_AQUA), TextStyler.BOLD)));
        ParsedLine<Style> line = parse("<" + TAG + ">x</" + TAG + ">");
        assertEquals("x", line.plainText());
        assertEquals(new Paint.Named(NamedColor.DARK_AQUA), line.glyphs().get(0).look().paint());
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void aTagTheClientDoesNotKnowIsStillDroppedQuietly() {
        hello(Set.of("newtag"), Map.of());
        ParsedLine<Style> line = parse("a <newtag>b</newtag>");
        assertEquals("a b", line.plainText());
        assertEquals(Set.of(), line.unknownTags());
    }

    /** Registers a tag effect's common half, with a speed, under an id of its own. */
    private static BarkEffect tagEffect(String path) {
        return BarkEffects.register(BarkEffect.tag(Identifier.fromNamespaceAndPath("markup_test", path)).setting("speed", 1f));
    }

    /** Keeps the hello of a server that registered those effects: their ids join its tags, and it lists their timing. */
    private static void effectsHello(BarkEffect... effects) {
        Set<String> tags = new HashSet<>(BarkMarkup.TAG_NAMES);
        Map<String, EffectTiming> named = new java.util.HashMap<>();
        for (BarkEffect effect : effects) {
            tags.add(effect.id().toString());
            named.put(effect.id().toString(), EffectTiming.of(effect));
        }
        ClientHandshake.received(new ServerHelloPayload(BarksProtocol.CURRENT, "0.16.0", tags, true, Map.of(), Set.of(), named));
    }

    @Test
    void aTagEffectWithClientCodeIsKept() {
        BarkEffect glow = tagEffect("kept");
        BarkClientEffects.registerLetterEffect(glow.id(), letter -> { });
        effectsHello(glow);
        ParsedLine<Style> line = parse("a <markup_test:kept:3>b</markup_test:kept>");
        assertEquals("a b", line.plainText());
        assertEquals(List.of(new TagEffect("markup_test:kept", Map.of("speed", 3f))), line.glyphs().get(2).tagEffects());
        assertEquals(Set.of(), line.unknownTags());
        // A malformed argument shows the tag as text, as the server shows and times it, rather than being dropped.
        ParsedLine<Style> malformed = parse("a <markup_test:kept:fast>b");
        assertEquals("a <markup_test:kept:fast>b", malformed.plainText());
        assertEquals(Set.of("markup_test"), malformed.unknownTags());
    }

    @Test
    void aTagEffectWithoutClientCodeIsDropped() {
        BarkEffect glow = tagEffect("no_code");
        effectsHello(glow);
        ParsedLine<Style> line = parse("a <markup_test:no_code:3>b</markup_test:no_code>");
        assertEquals("a b", line.plainText());
        assertEquals(List.of(), line.glyphs().get(2).tagEffects());
        assertEquals(Set.of(), line.unknownTags());
    }

    @Test
    void aTagEffectTheServerDidNotNameShowsAsText() {
        BarkEffect glow = tagEffect("unnamed");
        BarkClientEffects.registerLetterEffect(glow.id(), letter -> { });
        effectsHello();
        ParsedLine<Style> line = parse("a <markup_test:unnamed>b</markup_test:unnamed>");
        assertEquals("a <markup_test:unnamed>b</markup_test:unnamed>", line.plainText());
        assertEquals(List.of(), line.glyphs().get(2).tagEffects());
        assertEquals(Set.of("markup_test"), line.unknownTags());
    }

    @Test
    void aTagEffectTheServerNamesAsAnotherKindIsDropped() {
        BarkEffect glow = tagEffect("other_kind");
        BarkClientEffects.registerLetterEffect(glow.id(), letter -> { });
        Set<String> tags = new HashSet<>(BarkMarkup.TAG_NAMES);
        tags.add(glow.id().toString());
        ClientHandshake.received(new ServerHelloPayload(BarksProtocol.CURRENT, "0.16.0", tags, true, Map.of(), Set.of(),
                Map.of(glow.id().toString(), new EffectTiming(BarkEffect.Kind.TEXT_MOTION, 0, false, 1f))));
        ParsedLine<Style> line = parse("a <markup_test:other_kind>b</markup_test:other_kind>");
        assertEquals("a b", line.plainText());
        assertEquals(List.of(), line.glyphs().get(2).tagEffects());
    }
}
