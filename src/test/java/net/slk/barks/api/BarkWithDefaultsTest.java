package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import org.junit.jupiter.api.Test;

/** {@link Bark#withDefaults}: the options a bark didn't set come from the defaults, and nothing else does. */
class BarkWithDefaultsTest {
    private static final Identifier HAPPY = Identifier.fromNamespaceAndPath("barks", "happy");
    private static final Identifier VOICE = Identifier.fromNamespaceAndPath("mymod", "deep");

    private static Bark.Builder defaults() {
        return Bark.of(Component.empty()).shape(BarkShape.WHISPER).emotion(HAPPY);
    }

    @Test
    void optionsTheBarkSetWin() {
        Bark filled = Bark.of(Component.literal("Hi")).shape(BarkShape.SHOUT).build().withDefaults(defaults().build());
        assertEquals(BarkShape.SHOUT, filled.shape());
        assertEquals(HAPPY, filled.emotion());
        assertEquals("Hi", filled.text().getString());
    }

    @Test
    void anOptionSetToItsDefaultValueStillWins() {
        Bark filled = Bark.of(Component.literal("Hi")).shape(BarkShape.SPEECH).build().withDefaults(defaults().build());
        assertEquals(BarkShape.SPEECH, filled.shape());
    }

    @Test
    void everyLineOptionIsTaken() {
        Bark all = Bark.of(Component.empty()).emotion(HAPPY).voice(VOICE).shape(BarkShape.THOUGHT).tint(0x112233)
                .typingSpeed(12).duration(7).thinking(5).alsoInChat().speakerName(Component.literal("Sensei")).build();
        Bark filled = Bark.of(Component.literal("Hi")).build().withDefaults(all);
        assertEquals(HAPPY, filled.emotion());
        assertEquals(Optional.of(VOICE), filled.voice());
        assertEquals(BarkShape.THOUGHT, filled.shape());
        assertEquals(OptionalInt.of(0x112233), filled.tint());
        assertEquals(OptionalDouble.of(12), filled.typingSpeed());
        assertEquals(OptionalInt.of(7), filled.durationTicks());
        assertEquals(5, filled.thinkingTicks());
        assertEquals(true, filled.alsoInChat());
        assertEquals("Sensei", filled.speakerName().orElseThrow().getString());
    }

    @Test
    void textAudienceRangeAndInterruptAreNeverTaken() {
        Bark other = defaults().text(Component.literal("Other")).audience(Set.of(UUID.randomUUID())).range(9).interrupt().build();
        Bark filled = Bark.of(Component.literal("Hi")).build().withDefaults(other);
        assertEquals("Hi", filled.text().getString());
        assertEquals(Optional.empty(), filled.audience());
        assertEquals(OptionalDouble.empty(), filled.range());
        assertEquals(false, filled.interrupt());
    }

    @Test
    void toBuilderKeepsWhatWasSet() {
        Bark b = Bark.of(Component.literal("Hi")).shape(BarkShape.SHOUT).build();
        Bark filled = b.toBuilder().build().withDefaults(defaults().build());
        assertEquals(BarkShape.SHOUT, filled.shape());
        assertEquals(HAPPY, filled.emotion());
    }

    @Test
    void nothingToTakeGivesTheSameBark() {
        Bark b = Bark.of(Component.literal("Hi")).build();
        assertSame(b, b.withDefaults(Bark.of(Component.empty()).build()));
    }
}
