package net.slk.barks.core.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonPrimitive;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** The time format of a trigger's {@code wait} and {@code every}. */
class TimeCodecTest {
    private static DataResult<Long> parse(String text) {
        return TimeCodec.CODEC.parse(JsonOps.INSTANCE, new JsonPrimitive(text));
    }

    @Test
    void unitsInTicks() {
        assertEquals(20L, parse("20t").getOrThrow());
        assertEquals(600L, parse("30s").getOrThrow());
        assertEquals(2400L, parse("2m").getOrThrow());
        assertEquals(36000L, parse("1.5d").getOrThrow());
    }

    @ParameterizedTest
    @ValueSource(strings = {"30", "30h", "-1s", "", "s", "1.s", "1e3s"})
    void aNumberAloneOrAnUnknownUnitIsAnError(String text) {
        String error = parse(text).error().orElseThrow().message();
        assertTrue(error.contains("a time is a number and a unit, like 30s or 1.5d"), error);
        assertTrue(error.contains("\"" + text + "\""), error);
    }

    @Test
    void ticksAreWrittenInTheLargestWholeUnit() {
        assertEquals("1d", TimeCodec.CODEC.encodeStart(JsonOps.INSTANCE, 24000L).getOrThrow().getAsString());
        assertEquals("3m", TimeCodec.CODEC.encodeStart(JsonOps.INSTANCE, 3600L).getOrThrow().getAsString());
        assertEquals("30s", TimeCodec.CODEC.encodeStart(JsonOps.INSTANCE, 600L).getOrThrow().getAsString());
        assertEquals("25t", TimeCodec.CODEC.encodeStart(JsonOps.INSTANCE, 25L).getOrThrow().getAsString());
        assertEquals("0t", TimeCodec.CODEC.encodeStart(JsonOps.INSTANCE, 0L).getOrThrow().getAsString());
    }

    @Test
    void notAStringIsAnError() {
        assertTrue(TimeCodec.CODEC.parse(JsonOps.INSTANCE, new JsonPrimitive(30)).isError());
    }
}
