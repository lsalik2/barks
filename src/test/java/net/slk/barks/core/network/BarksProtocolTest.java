package net.slk.barks.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.minecraft.network.chat.Component;
import net.slk.barks.api.Bark;
import org.junit.jupiter.api.Test;

/** The protocol numbers, and the lowest protocol a line needs. */
class BarksProtocolTest {
    private static int lowest(String text) {
        return BarksProtocol.lowestFor(Bark.of(Component.literal(text)).build());
    }

    @Test
    void theProtocolNumbers() {
        assertEquals(0, BarksProtocol.NONE);
        assertEquals(1, BarksProtocol.FIRST);
        assertEquals(2, BarksProtocol.SECOND);
        assertEquals(3, BarksProtocol.THIRD);
        assertEquals(4, BarksProtocol.FOURTH);
        assertEquals(5, BarksProtocol.FIFTH);
    }

    @Test
    void currentIsNine() {
        assertEquals(6, BarksProtocol.SIXTH);
        assertEquals(7, BarksProtocol.SEVENTH);
        assertEquals(8, BarksProtocol.EIGHTH);
        assertEquals(9, BarksProtocol.NINTH);
        assertEquals(BarksProtocol.NINTH, BarksProtocol.CURRENT);
        assertEquals(9, BarksProtocol.CURRENT);
    }

    @Test
    void aKeyAWordlessItemOrAnExactColourNeedProtocol2() {
        assertEquals(2, lowest("Press <key:key.inventory> to open"));
        assertEquals(2, lowest("Bring <item:minecraft:diamond/>"));
        assertEquals(2, lowest("A <#ff8800>rare</#ff8800> find"));
    }

    @Test
    void everyOtherLineNeedsOnlyTheFirst() {
        assertEquals(1, lowest("<b>Hi</b> <wave>there</wave> <gold>gold</gold> <i>i</i> <rainbow>r</rainbow>"));
        assertEquals(1, lowest("<gradient:#ff0000:#0000ff>fade</gradient> <item:minecraft:diamond>gems</item> <mymod:quest>q</mymod:quest>"));
        assertEquals(1, lowest("\\<key:key.inventory> <key:> <#ff88>x"), "escaped or broken forms show as text on every version");
    }

    @Test
    void aSpeakerThatIsNotAnEntityNeedsProtocol4() {
        Bark plain = Bark.of(Component.literal("Hi")).build();
        Bark key = Bark.of(Component.literal("Press <key:key.inventory>")).build();
        assertEquals(4, BarksProtocol.lowestFor(plain, false));
        assertEquals(4, BarksProtocol.lowestFor(key, false));
        assertEquals(BarksProtocol.lowestFor(plain), BarksProtocol.lowestFor(plain, true));
        assertEquals(BarksProtocol.lowestFor(key), BarksProtocol.lowestFor(key, true));
    }
}
