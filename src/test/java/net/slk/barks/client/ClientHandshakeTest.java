package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.markup.TextStyler;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.EffectTiming;
import net.slk.barks.core.timing.EffectTimings;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class ClientHandshakeTest {
    @AfterEach
    void forget() {
        ClientHandshake.reset();
    }

    @Test
    void noHelloMeansNoServerTags() {
        assertEquals(Optional.empty(), ClientHandshake.hello());
        assertEquals(Set.of(), ClientHandshake.serverTags());
    }

    @Test
    void theHelloIsKeptUntilReset() {
        ServerHelloPayload hello = new ServerHelloPayload(2, "0.7.0", Set.of("gold"), true);
        ClientHandshake.received(hello);
        assertEquals(Optional.of(hello), ClientHandshake.hello());
        assertEquals(Set.of("gold"), ClientHandshake.serverTags());
        ClientHandshake.reset();
        assertEquals(Optional.empty(), ClientHandshake.hello());
    }

    @Test
    void theHellosModTagsAndSizesAreKept() {
        assertEquals(Map.of(), ClientHandshake.modTags());
        assertEquals(Set.of(), ClientHandshake.largeItems());
        TagLook look = new TagLook(new Paint.Named(NamedColor.GOLD), TextStyler.BOLD);
        ClientHandshake.received(new ServerHelloPayload(2, "0.7.0", Set.of("a:b"), true, Map.of("a:b", look), Set.of("a:scroll"),
                Map.of()));
        assertEquals(Map.of("a:b", look), ClientHandshake.modTags());
        assertEquals(Set.of("a:scroll"), ClientHandshake.largeItems());
    }

    @Test
    void effectTimingsComeFromTheHello() {
        assertSame(EffectTimings.NONE, ClientHandshake.effectTimings(), "no hello, no effects");
        EffectTiming zap = new EffectTiming(BarkEffect.Kind.ARRIVAL, 12, true, 1f);
        ClientHandshake.received(new ServerHelloPayload(9, "0.16.0", Set.of(), true, Map.of(), Set.of(), Map.of("a:zap", zap)));
        EffectTimings timings = ClientHandshake.effectTimings();
        assertEquals(Optional.of(zap), timings.of(Identifier.fromNamespaceAndPath("a", "zap")));
        assertEquals(Optional.empty(), timings.of(Identifier.fromNamespaceAndPath("a", "other")));
        ClientHandshake.reset();
        assertSame(EffectTimings.NONE, ClientHandshake.effectTimings());
    }
}
