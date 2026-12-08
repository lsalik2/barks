package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkShape;
import org.junit.jupiter.api.Test;

/**
 * Unregistering removes only the registration it came from, even if the same listener is registered twice; a scene line keeps
 * the audience, range and interrupt() its scene gave it; and a listener is told its line's scene while it runs. Each test
 * unregisters what it registered, as the registry is global to the JVM: no other unit test registers BeforeSay listeners.
 */
class BeforeSayListenersTest {
    /** A scene's handle, for a line that is a scene's. */
    private static final BarkSceneHandle A_SCENE = SceneHandle.completed("a scene", BarkOutcome.FINISHED);

    @Test
    void unregisterRemovesOnlyThatRegistration() {
        List<String> heard = new ArrayList<>();
        BarkEvents.BeforeSay one = (speaker, bark) -> {
            heard.add("1");
            return bark;
        };
        BarkEvents.BeforeSay two = (speaker, bark) -> {
            heard.add("2");
            return bark;
        };
        BarkEvents.Registration firstOne = BeforeSayListeners.register(one);
        BarkEvents.Registration theTwo = BeforeSayListeners.register(two);
        BarkEvents.Registration secondOne = BeforeSayListeners.register(one);
        Bark bark = Bark.of(Component.literal("x")).build();
        try {
            BeforeSayListeners.fire(null, bark, null);
            assertEquals(List.of("1", "2", "1"), heard);

            firstOne.unregister();
            heard.clear();
            BeforeSayListeners.fire(null, bark, null);
            assertEquals(List.of("2", "1"), heard, "the other registration of the same listener stays, in its place");

            firstOne.unregister();
            heard.clear();
            BeforeSayListeners.fire(null, bark, null);
            assertEquals(List.of("2", "1"), heard, "a second unregister does nothing");
        } finally {
            theTwo.unregister();
            secondOne.unregister();
        }
    }

    /** A listener that rebuilds the bark with every option set, as a listener may, from scratch. */
    private static Bark everything(String text) {
        return Bark.of(Component.literal(text)).shape(BarkShape.SHOUT).emotion(Identifier.fromNamespaceAndPath("barks", "angry"))
                .voice(Identifier.fromNamespaceAndPath("barks", "blip")).typingSpeed(20).duration(30).thinking(5).alsoInChat()
                .speakerName(Component.literal("Guard")).tint(0x123456).skin(Identifier.fromNamespaceAndPath("mypack", "wood_sign")).range(4)
                .audience(Set.of(UUID.randomUUID())).interrupt().build();
    }

    @Test
    void aSceneLineKeepsItsAudienceRangeAndInterrupt() {
        BarkEvents.Registration rebuilding = BeforeSayListeners.register((speaker, bark) -> everything("Hello"));
        try {
            // A scene line comes to the listeners with the scene's range, say, and no audience, and leaves with them.
            Bark ranged = BeforeSayListeners.fire(null, Bark.of(Component.literal("Hi")).range(24).build(), A_SCENE);
            assertEquals(Bark.of(Component.literal("Hello")).shape(BarkShape.SHOUT).emotion(Identifier.fromNamespaceAndPath("barks", "angry"))
                    .voice(Identifier.fromNamespaceAndPath("barks", "blip")).typingSpeed(20).duration(30).thinking(5).alsoInChat()
                    .speakerName(Component.literal("Guard")).tint(0x123456).skin(Identifier.fromNamespaceAndPath("mypack", "wood_sign"))
                    .range(24).build(), ranged,
                    "the listener's other changes stay, and its range, audience and interrupt are undone");
            UUID player = UUID.randomUUID();
            Bark forOne = BeforeSayListeners.fire(null, Bark.of(Component.literal("Hi")).audience(Set.of(player)).build(), A_SCENE);
            assertEquals(Set.of(player), forOne.audience().orElseThrow(), "a scene's audience comes back");
            assertEquals(false, forOne.range().isPresent(), "and no range, as the scene had none");
            assertEquals("Hello", forOne.text().getString());

            Bark ordinary = BeforeSayListeners.fire(null, Bark.of(Component.literal("Hi")).range(24).build(), null);
            assertEquals(4.0, ordinary.range().orElseThrow(), "an ordinary line keeps every change");
            assertEquals(true, ordinary.interrupt() && ordinary.audience().isPresent());
        } finally {
            rebuilding.unregister();
        }
    }

    @Test
    void aListenerIsToldItsLinesScene() {
        Bark said = Bark.of(Component.literal("said")).build();
        List<String> heard = new ArrayList<>();
        BarkEvents.Registration listening = BeforeSayListeners.register((speaker, bark) -> {
            String text = bark.text().getString();
            heard.add(text + " in " + BarkEvents.BeforeSay.scene().map(scene -> scene == A_SCENE ? "the scene" : "another").orElse("none"));
            if (text.equals("Hi")) {
                // A line said from inside the listener is in no scene, and the outer line's scene comes back after it.
                BeforeSayListeners.fire(null, said, null);
                heard.add("Hi still in " + BarkEvents.BeforeSay.scene().map(scene -> scene == A_SCENE ? "the scene" : "another").orElse("none"));
            }
            return bark;
        });
        try {
            BeforeSayListeners.fire(null, Bark.of(Component.literal("Hi")).build(), A_SCENE);
            BeforeSayListeners.fire(null, said, null);
            assertEquals(List.of("said in none", "Hi still in the scene", "said in none"), heard.subList(1, heard.size()));
            assertEquals("Hi in the scene", heard.getFirst());
            assertEquals(Optional.empty(), BarkEvents.BeforeSay.scene(), "outside a listener's call, there is none");
        } finally {
            listening.unregister();
        }
    }
}
