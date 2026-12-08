package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkShape;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Line options: all ten decode onto a bark, a skin is an id, a tint is hex or an int, and a text is a string or a component. */
class LineOptionsTest {
    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static LineOptions parse(String json) {
        return LineOptions.CODEC.codec().parse(JsonOps.INSTANCE, JsonParser.parseString(json)).getOrThrow();
    }

    @Test
    void everyOptionDecodes() {
        LineOptions options = parse("""
                {"emotion": "test:grumpy", "voice": "test:croak", "shape": "shout", "tint": "#102030",
                 "typing_speed": 25.5, "duration": 80, "thinking": 12, "chat": true, "speaker_name": "Old Man",
                 "skin": "mypack:wood_sign"}""");
        Bark.Builder builder = Bark.of(Component.literal("Hello"));
        options.applyTo(builder);
        Bark bark = builder.build();
        assertEquals(Identifier.fromNamespaceAndPath("test", "grumpy"), bark.emotion());
        assertEquals(Identifier.fromNamespaceAndPath("test", "croak"), bark.voice().orElseThrow());
        assertEquals(BarkShape.SHOUT, bark.shape());
        assertEquals(0x102030, bark.tint().orElseThrow());
        assertEquals(25.5, bark.typingSpeed().orElseThrow());
        assertEquals(80, bark.durationTicks().orElseThrow());
        assertEquals(12, bark.thinkingTicks());
        assertTrue(bark.alsoInChat());
        assertEquals("Old Man", bark.speakerName().orElseThrow().getString());
        assertEquals(Identifier.fromNamespaceAndPath("mypack", "wood_sign"), bark.skin().orElseThrow());
    }

    @Test
    void optionsLeftOutChangeNothing() {
        Bark bark = Bark.of(Component.literal("Hello")).build();
        Bark.Builder builder = Bark.of(Component.literal("Hello"));
        parse("{}").applyTo(builder);
        assertEquals(bark, builder.build());
    }

    @Test
    void optionsRoundTrip() {
        LineOptions options = parse("{\"shape\": \"whisper\", \"tint\": 255, \"chat\": false, \"speaker_name\": {\"translate\": \"a.b\"}, "
                + "\"skin\": \"mypack:wood_sign\"}");
        JsonElement json = LineOptions.CODEC.codec().encodeStart(JsonOps.INSTANCE, options).getOrThrow();
        assertEquals(options, LineOptions.CODEC.codec().parse(JsonOps.INSTANCE, json).getOrThrow(), json.toString());
    }

    @Test
    void tintTakesHexOrInt() {
        assertEquals(0xFF8000, parse("{\"tint\": \"#FF8000\"}").tint().orElseThrow());
        assertEquals(0xFF8000, parse("{\"tint\": 16744448}").tint().orElseThrow());
    }

    @Test
    void textIsAStringOrAComponent() {
        Component literal = LineOptions.TextCodec.CODEC
                .parse(JsonOps.INSTANCE, JsonParser.parseString("\"Hi <b>there</b>\""))
                .getOrThrow();
        assertInstanceOf(PlainTextContents.class, literal.getContents());
        assertEquals("Hi <b>there</b>", literal.getString());
        Component translatable = LineOptions.TextCodec.CODEC
                .parse(JsonOps.INSTANCE, JsonParser.parseString("{\"translate\": \"a.b\"}"))
                .getOrThrow();
        assertEquals("a.b", assertInstanceOf(TranslatableContents.class, translatable.getContents()).getKey());
    }

    @Test
    void skinDecodesAndApplies() {
        Bark.Builder builder = Bark.of(Component.literal("Hello"));
        parse("{\"skin\": \"mypack:wood_sign\"}").applyTo(builder);
        assertEquals(Optional.of(Identifier.fromNamespaceAndPath("mypack", "wood_sign")), builder.build().skin());
    }

    @Test
    void aSkinThatIsNoIdIsAProblem() {
        DataResult<LineOptions> result = LineOptions.CODEC.codec()
                .parse(JsonOps.INSTANCE, JsonParser.parseString("{\"skin\": \"Wood Sign\"}"));
        assertTrue(result.isError(), "a skin of \"Wood Sign\" decoded: " + result);
    }
}
