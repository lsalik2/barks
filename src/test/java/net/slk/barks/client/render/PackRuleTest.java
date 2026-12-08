package net.slk.barks.client.render;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.BiFunction;
import net.minecraft.resources.Identifier;
import net.slk.barks.client.skin.Skins;
import org.junit.jupiter.api.Test;

/**
 * A bubble's pack rule, as the renderer keeps it: looked up once for each snapshot of the skins, and again once the skins
 * reload, as F3+T does, even to the same skins.
 */
class PackRuleTest {
    @Test
    void theRuleIsLookedUpAgainOnlyWhenTheSkinsReload() {
        List<Long> lookUps = new ArrayList<>();
        // a fake rule that gives a new look each time it is asked, so a look kept from before shows
        BiFunction<Skins, String, Optional<Identifier>> lookUp = (skins, speaker) -> {
            lookUps.add(skins.generation());
            return Optional.of(Identifier.parse("test:" + speaker + "_" + lookUps.size()));
        };
        BubbleRenderer.PackRule rule = new BubbleRenderer.PackRule();
        Skins loaded = Skins.build(List.of(), List.of(), problem -> fail(problem));
        Skins before = Skins.current();
        try {
            Skins.set(loaded);
            Skins first = Skins.current();
            assertEquals(Optional.of(Identifier.parse("test:brann_1")), rule.of(first, "brann", lookUp));
            assertEquals(Optional.of(Identifier.parse("test:brann_1")), rule.of(first, "brann", lookUp), "kept for the frame after");
            assertEquals(List.of(first.generation()), lookUps, "looked up once");
            Skins.set(loaded); // a reload, of the same skins
            Skins second = Skins.current();
            assertEquals(Optional.of(Identifier.parse("test:brann_2")), rule.of(second, "brann", lookUp),
                    "looked up again in the new snapshot");
            assertEquals(Optional.of(Identifier.parse("test:brann_2")), rule.of(second, "brann", lookUp));
            assertEquals(List.of(first.generation(), second.generation()), lookUps);
        } finally {
            Skins.set(before);
        }
    }

    @Test
    void aSpeakerThatIsNoEntityHasNoRule() {
        BubbleRenderer.PackRule rule = new BubbleRenderer.PackRule();
        Skins skins = Skins.build(List.of(), List.of(), problem -> fail(problem));
        BiFunction<Skins, String, Optional<Identifier>> never = (s, speaker) -> fail("no rule is looked up for no entity");
        assertEquals(Optional.empty(), rule.of(skins, null, never));
    }
}
