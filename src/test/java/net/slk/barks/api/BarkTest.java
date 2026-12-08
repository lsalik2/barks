package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

/** The builder methods a BeforeSay listener needs to rebuild a line: a new text, and the audience by player UUID. */
class BarkTest {
    private static final UUID A = UUID.randomUUID();
    private static final UUID B = UUID.randomUUID();
    private static final Identifier WOOD_SIGN = Identifier.fromNamespaceAndPath("mypack", "wood_sign");

    @Test
    void textReplacesTheLineAndKeepsEverythingElse() {
        Bark original = Bark.of(Component.literal("filter-me")).shape(BarkShape.SHOUT).duration(10).audience(Set.of(A)).build();
        Bark changed = original.toBuilder().text(Component.literal("*****")).build();
        assertEquals("*****", changed.text().getString());
        assertEquals(BarkShape.SHOUT, changed.shape());
        assertEquals(OptionalInt.of(10), changed.durationTicks());
        assertEquals(Optional.of(Set.of(A)), changed.audience());
        assertEquals("filter-me", original.text().getString(), "the original bark is unchanged");
    }

    @Test
    void textMustNotBeNull() {
        assertThrows(NullPointerException.class, () -> Bark.of(Component.literal("x")).text(null));
    }

    @Test
    void audienceTakesPlayerIdsAndKeepsItsOwnCopy() {
        Set<UUID> ids = new HashSet<>(Set.of(A, B));
        Bark bark = Bark.of(Component.literal("x")).audience(ids).build();
        ids.clear();
        assertEquals(Optional.of(Set.of(A, B)), bark.audience());
    }

    @Test
    void aBarkBuiltAnewKeepsAnotherBarksAudience() {
        Bark original = Bark.of(Component.literal("x")).audience(Set.of(A)).build();
        Bark rebuilt = Bark.of(Component.literal("y")).audience(original.audience().orElseThrow()).build();
        assertEquals(original.audience(), rebuilt.audience());
    }

    @Test
    void audienceRejectsNullAndNullIds() {
        Bark.Builder builder = Bark.of(Component.literal("x"));
        assertThrows(NullPointerException.class, () -> builder.audience(null));
        assertThrows(NullPointerException.class, () -> builder.audience(new HashSet<>(Arrays.asList(A, null))));
    }

    private static Bark.Builder everyOption(Set<UUID> audience) {
        return Bark.of(Component.literal("Hi"))
                .shape(BarkShape.SHOUT)
                .emotion(Identifier.fromNamespaceAndPath("barks", "angry"))
                .voice(Identifier.fromNamespaceAndPath("barks", "blip"))
                .typingSpeed(20)
                .duration(40)
                .thinking(10)
                .interrupt()
                .alsoInChat()
                .speakerName(Component.literal("Bob"))
                .tint(0xFF8800)
                .skin(WOOD_SIGN)
                .range(24)
                .audience(audience);
    }

    @Test
    void toStringShowsOnlyTheTextByDefault() {
        assertEquals("Bark{text=\"Hello\"}", Bark.of(Component.literal("Hello")).build().toString());
    }

    @Test
    void toStringShowsEveryChangedOption() {
        Bark bark = everyOption(Set.of(UUID.randomUUID(), UUID.randomUUID())).build();
        assertEquals("Bark{text=\"Hi\", shape=SHOUT, emotion=barks:angry, voice=barks:blip, typingSpeed=20.0, duration=40, "
                + "thinking=10, interrupt, alsoInChat, speakerName=\"Bob\", tint=#FF8800, skin=mypack:wood_sign, "
                + "range=24.0, audience=2 players}",
                bark.toString());
    }

    @Test
    void toStringCountsOnePlayer() {
        Bark bark = Bark.of(Component.literal("x")).audience(Set.of(UUID.randomUUID())).build();
        assertEquals("Bark{text=\"x\", audience=1 player}", bark.toString());
    }

    @Test
    void equalBarksAreEqual() {
        Bark first = everyOption(Set.of(A, B)).build();
        Bark second = everyOption(Set.of(A, B)).build();
        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        assertEquals(first, first.toBuilder().build());

        Bark plain = Bark.of(Component.literal("same")).build();
        Bark plainToo = Bark.of(Component.literal("same")).build();
        assertEquals(plain, plainToo);
        assertEquals(plain.hashCode(), plainToo.hashCode());
    }

    @Test
    void aChangedOptionMakesBarksUnequal() {
        Bark bark = Bark.of(Component.literal("x")).audience(Set.of(A)).tint(0x112233).build();
        assertNotEquals(bark, bark.toBuilder().text(Component.literal("y")).build());
        assertNotEquals(bark, bark.toBuilder().audience(Set.of(B)).build());
        assertNotEquals(bark, bark.toBuilder().tint(0x112234).build());
    }

    @Test
    void aSkinIsEmptyUntilSet() {
        assertEquals(Optional.empty(), Bark.of(Component.literal("x")).build().skin());
        assertEquals(Optional.of(WOOD_SIGN), Bark.of(Component.literal("x")).skin(WOOD_SIGN).build().skin());
        assertThrows(NullPointerException.class, () -> Bark.of(Component.literal("x")).skin(null));
    }

    @Test
    void withDefaultsFillsAnUnsetSkin() {
        Bark defaults = Bark.of(Component.empty()).skin(WOOD_SIGN).build();
        assertEquals(Optional.of(WOOD_SIGN), Bark.of(Component.literal("x")).build().withDefaults(defaults).skin(),
                "a default's skin fills an unset one");
        Identifier marble = Identifier.fromNamespaceAndPath("barks", "marble");
        assertEquals(Optional.of(marble), Bark.of(Component.literal("x")).skin(marble).build().withDefaults(defaults).skin(),
                "and a set one stays");
    }

    @Test
    void skinCountsInEquals() {
        Bark plain = Bark.of(Component.literal("x")).build();
        Bark skinned = plain.toBuilder().skin(WOOD_SIGN).build();
        assertNotEquals(plain, skinned);
        assertNotEquals(skinned, skinned.toBuilder().skin(Identifier.fromNamespaceAndPath("mypack", "stone_sign")).build());
        Bark again = Bark.of(Component.literal("x")).skin(WOOD_SIGN).build();
        assertEquals(skinned, again);
        assertEquals(skinned.hashCode(), again.hashCode());
    }
}
