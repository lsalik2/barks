package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import java.util.List;
import java.util.Optional;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.slk.barks.core.data.CheckSpec.Condition;
import net.slk.barks.core.data.CheckSpec.Finished;
import net.slk.barks.core.data.CheckSpec.Holding;
import net.slk.barks.core.data.CheckSpec.Mark;
import net.slk.barks.core.data.CheckSpec.Met;
import net.slk.barks.core.data.CheckSpec.Not;
import net.slk.barks.core.data.CheckSpec.Picked;
import net.slk.barks.core.data.CheckSpec.Predicate;
import net.slk.barks.core.data.ReplySpec.PredicateRef;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** Checks and marks as files write them: each kind decodes, a check names one kind, and a mark is a string or an object. */
class ChecksCodecTest {
    private static final Identifier AB = Identifier.fromNamespaceAndPath("a", "b");

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static <A> DataResult<A> parse(Codec<A> codec, String json) {
        JsonElement element = JsonParser.parseString(json);
        return TemplateCodecs.readable(codec).parse(JsonOps.INSTANCE, element);
    }

    private static CheckSpec check(String json) {
        return parse(CheckSpec.CODEC, json).getOrThrow();
    }

    private static String error(Codec<?> codec, String json) {
        return parse(codec, json).error().orElseThrow().message();
    }

    @Test
    void everyKindDecodes() {
        assertEquals(new Predicate(new PredicateRef.ById(AB)), check("{\"predicate\": \"a:b\"}"));
        assertEquals(new Condition(AB), check("{\"condition\": \"a:b\"}"));
        assertEquals(new Holding(Identifier.withDefaultNamespace("diamond"), false), check("{\"holding\": \"diamond\"}"));
        assertEquals(new Holding(Identifier.withDefaultNamespace("swords"), true), check("{\"holding\": \"#minecraft:swords\"}"));
        assertEquals(new Met(true, Optional.empty()), check("{\"met\": true}"));
        assertEquals(new Met(false, Optional.empty()), check("{\"met\": false}"));
        assertEquals(new Met(true, Optional.of("smith")), check("{\"met\": true, \"role\": \"smith\"}"));
        assertEquals(new Finished(AB, false, Optional.empty()), check("{\"finished\": \"a:b\"}"));
        assertEquals(new Finished(AB, true, Optional.of("smith")), check("{\"finished\": \"a:b\", \"shared\": true, \"role\": \"smith\"}"));
        assertEquals(new Picked(AB, false, "greet", "ready", false, Optional.empty()),
                check("{\"picked\": {\"conversation\": \"a:b\", \"moment\": \"greet\", \"reply\": \"ready\"}}"));
        assertEquals(new Picked(AB, true, "answer", "ok", true, Optional.empty()),
                check("{\"picked\": {\"scene\": \"a:b\", \"step\": \"answer\", \"reply\": \"ok\"}, \"shared\": true}"));
        assertEquals(new Mark(AB, false, Optional.empty()), check("{\"mark\": \"a:b\"}"));
        assertEquals(new Not(new Mark(AB, true, Optional.empty())), check("{\"not\": {\"mark\": \"a:b\", \"shared\": true}}"));
    }

    @Test
    void flattenWalksNot() {
        CheckSpec nested = check("{\"not\": {\"not\": {\"met\": true}}}");
        assertEquals(List.of(nested, ((Not) nested).check(), new Met(true, Optional.empty())), nested.flatten().toList());
    }

    /** Sixty-four {@code not}s may nest, one inside another; the sixty-fifth is an error at the outermost, read no deeper. */
    @Test
    void aCheckNestsAtMost64Nots() {
        CheckSpec most = parse(CheckSpec.CODEC, BarksDataLoaderTest.nots(64).toString()).getOrThrow();
        assertEquals(65, most.flatten().count(), "64 nots and the check inside them");
        assertEquals("may nest at most 64 nots, one inside another", error(CheckSpec.CODEC, BarksDataLoaderTest.nots(65).toString()));
    }

    @Test
    void aCheckNamesOneKind() {
        String both = error(CheckSpec.CODEC, "{\"met\": true, \"mark\": \"a:b\"}");
        assertTrue(both.contains("mark") && both.contains("met"), both);
        String none = error(CheckSpec.CODEC, "{}");
        assertTrue(none.contains("exactly one of") && none.contains("holding") && none.contains("picked"), none);
        assertTrue(error(CheckSpec.CODEC, "\"met\"").contains("a check is an object"));
    }

    @Test
    void metRefusesShared() {
        String message = error(CheckSpec.CODEC, "{\"met\": true, \"shared\": true}");
        assertTrue(message.startsWith("shared: unknown key"), message);
    }

    @Test
    void aBrokenInnerCheckNamesItsPath() {
        assertTrue(error(CheckSpec.LIST, "[{\"met\": true}, {\"not\": {\"mark\": 5}}]").startsWith("[1].not.mark"));
        String picked = error(CheckSpec.CODEC, "{\"picked\": {\"conversation\": \"a:b\", \"scene\": \"a:b\", \"reply\": \"ready\"}}");
        assertTrue(picked.startsWith("picked:"), picked);
    }

    @Test
    void aMarkIsAStringOrAnObject() {
        assertEquals(new MarkRef(AB, false, Optional.empty()), parse(MarkRef.CODEC, "\"a:b\"").getOrThrow());
        assertEquals(new MarkRef(AB, true, Optional.empty()), parse(MarkRef.CODEC, "{\"mark\": \"a:b\", \"shared\": true}").getOrThrow());
        assertEquals(new MarkRef(AB, false, Optional.of("smith")), parse(MarkRef.CODEC, "{\"mark\": \"a:b\", \"role\": \"smith\"}").getOrThrow());
        assertTrue(error(MarkRef.CODEC, "{\"shared\": true}").contains("mark: missing"));
        assertInstanceOf(List.class, parse(MarkRef.LIST, "[\"a:b\", {\"mark\": \"a:c\", \"shared\": true}]").getOrThrow());
    }

    @Test
    void checksEncodeBack() {
        for (String json : List.of("{\"holding\":\"#minecraft:swords\"}", "{\"met\":false,\"role\":\"smith\"}",
                "{\"picked\":{\"scene\":\"a:b\",\"step\":\"s\",\"reply\":\"ready\"},\"shared\":true}", "{\"not\":{\"mark\":\"a:b\"}}")) {
            JsonElement written = CheckSpec.CODEC.encodeStart(JsonOps.INSTANCE, check(json)).getOrThrow();
            assertEquals(JsonParser.parseString(json), written);
        }
    }
}
