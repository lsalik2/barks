package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonParser;
import com.mojang.serialization.JsonOps;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;
import net.minecraft.SharedConstants;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.ConversationTemplate;
import net.slk.barks.core.data.RoleSpec;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.trigger.TriggerIndex;
import net.slk.barks.core.trigger.TriggerRule;
import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** The Java trigger builder: what it refuses, as a trigger file would be refused, and its registry. */
class BarkTriggerTest {
    /**
     * Collects the warnings the barks logger logs while it is attached, and keeps them from the console: the warnings the
     * tests here expect are checked, not printed.
     */
    private static final class Log extends AbstractAppender {
        final List<String> warnings = new CopyOnWriteArrayList<>();
        private final Logger barks = (Logger) LogManager.getLogger("barks");
        private final boolean additive = barks.isAdditive();

        Log() {
            super("BarkTriggerTest log " + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
            start();
            barks.addAppender(this);
            barks.setAdditive(false);
        }

        void detach() {
            barks.setAdditive(additive);
            barks.removeAppender(this);
            stop();
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel().isMoreSpecificThan(Level.WARN)) {
                warnings.add(event.getMessage().getFormattedMessage());
            }
        }
    }

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
    }

    private static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("triggertest", path);
    }

    @Test
    void theBuilderRefusesADistanceOver128() {
        assertEquals(128, BarkTrigger.MAX_DISTANCE);
        assertEquals("a distance must be at most 128 blocks, not 129.0",
                assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onNear(129)).getMessage());
        assertEquals("a distance must be at most 128 blocks, not 128.5",
                assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().distance(128.5)).getMessage());
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onIdle(200).distance(1e6));
        BarkTrigger.onNear(BarkTrigger.MAX_DISTANCE);
        BarkTrigger.onEvent(id("e")).distance(128);
    }

    @Test
    void badArgumentsThrow() {
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onNear(-1));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onNear(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onIdle(0));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onIdle(-20));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().waitTicks(-1));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().waitTicks(Long.MAX_VALUE));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onRightClick().who((String) null));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().who(" "));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onRightClick().who((EntityType<?>) null));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().who(EntityTypes.PLAYER),
                "a trigger never matches a player");
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().who(EntityTypes.PLAYER, "smith"));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().distance(0));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().distance(Double.POSITIVE_INFINITY));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onEntering(null));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onAdvancement(null));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onEvent(null));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onRightClick().check(null));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onRightClick().who("t").says(null));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onRightClick().who("t").talks(null, "smith"));
        assertThrows(NullPointerException.class, () -> BarkTrigger.onRightClick().talks(id("c"), null));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().talks(id("c"), " "));
        assertThrows(IllegalArgumentException.class, () -> BarkTrigger.onRightClick().plays(id("s"), ""));
    }

    @Test
    void registerTwiceThrows() {
        BarkTrigger first = BarkTrigger.onRightClick().who("triggertest_twice").says(context -> null);
        BarkTriggers.register(id("twice"), first);
        TriggerRule registered = TriggerIndex.registered().get(id("twice"));
        assertThrows(IllegalArgumentException.class,
                () -> BarkTriggers.register(id("twice"), BarkTrigger.onNear(3).who("triggertest_twice").says(context -> null)));
        assertSame(registered, TriggerIndex.registered().get(id("twice")), "the first registration stays");
        assertEquals(TriggerOn.RIGHT_CLICK, registered.on());
        assertThrows(NullPointerException.class, () -> BarkTriggers.register(null, first));
        assertThrows(NullPointerException.class, () -> BarkTriggers.register(id("null_trigger"), null));
        assertFalse(TriggerIndex.registered().containsKey(id("null_trigger")), "a refused registration registers nothing");
    }

    /** The events that never have a player, each as a builder of its own. */
    private static List<Supplier<BarkTrigger.Builder>> playerless() {
        return List.of(() -> BarkTrigger.onIdle(20).who("t"), () -> BarkTrigger.onNightfall().who("t"), () -> BarkTrigger.onDaybreak().who("t"),
                () -> BarkTrigger.onRainStarts().who("t"), () -> BarkTrigger.onRainStops().who("t"));
    }

    @Test
    void theBuilderRefusesWhatAFileRefuses() {
        for (Supplier<BarkTrigger.Builder> builder : playerless()) {
            assertThrows(IllegalStateException.class, () -> builder.get().check(player -> true), "no checks without a player");
            assertThrows(IllegalStateException.class, () -> builder.get().once(), "no once without a player");
            assertThrows(IllegalStateException.class, () -> builder.get().talks(context -> null), "no conversation without a player");
            assertThrows(IllegalStateException.class, () -> builder.get().talks(id("c"), "smith"));
            assertDoesNotThrow(() -> builder.get().waitTicks(100).shared().plays(context -> null), "a scene and a wait are allowed");
            assertDoesNotThrow(() -> builder.get().says(context -> null));
        }
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onDeath().who("t").talks(context -> null), "a death says lines only");
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onDeath().who("t").plays(context -> null));
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onDeath().talks(id("c"), "smith"));
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onDeath().plays(id("s"), "guard"));
        assertDoesNotThrow(() -> BarkTrigger.onDeath().who("t").check(player -> true).once().says(context -> null),
                "a death a player dealt has a player");
        for (BarkTrigger.Builder notAClick : List.of(BarkTrigger.onNear(5), BarkTrigger.onHurt(), BarkTrigger.onEvent(id("e")))) {
            assertThrows(IllegalStateException.class, () -> notAClick.sneakSkips(false), "only a right-click has sneaking");
            assertThrows(IllegalStateException.class, notAClick::handOff, "only a right-click hands off");
        }
        assertDoesNotThrow(() -> BarkTrigger.onRightClick().sneakSkips(false).handOff().who("t").says(context -> null));
        // An NPC's event needs who, unless a file's role gives it one; a place's lines need who, as there is no speaker.
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onRightClick().says(context -> null));
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onNear(5).talks(context -> null));
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onHurt().plays(context -> null));
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onEntering(player -> true).says(context -> null));
        assertDoesNotThrow(() -> BarkTrigger.onRightClick().talks(id("c"), "smith"), "the role's match stands for who");
        assertDoesNotThrow(() -> BarkTrigger.onEntering(player -> true).talks(context -> null), "a place has a player, and no NPC");
        assertDoesNotThrow(() -> BarkTrigger.onEvent(id("e")).says(context -> null), "an event's lines are said by the NPC named");
        assertDoesNotThrow(() -> BarkTrigger.onAdvancement(id("a")).plays(context -> null));
        assertThrows(IllegalStateException.class, () -> BarkTrigger.onAdvancement(id("a")).says(context -> null),
                "an advancement's line needs who, as nothing else could say it");
        assertDoesNotThrow(() -> BarkTrigger.onAdvancement(id("a")).who("t").says(context -> null));
    }

    /** What the builder refuses names the event with the article English gives it: "an idle trigger", "a near trigger". */
    @Test
    void itsMessagesNameTheEventWithItsArticle() {
        assertEquals("an idle trigger is about an NPC: give who first, or play a file's role, whose match stands for it",
                assertThrows(IllegalStateException.class, () -> BarkTrigger.onIdle(20).says(context -> null)).getMessage());
        assertEquals("a near trigger is about an NPC: give who first, or play a file's role, whose match stands for it",
                assertThrows(IllegalStateException.class, () -> BarkTrigger.onNear(5).says(context -> null)).getMessage());
        assertEquals("an idle trigger never has a player, so it can't have once: that is counted per player",
                assertThrows(IllegalStateException.class, () -> BarkTrigger.onIdle(20).who("t").once()).getMessage());
        assertEquals("a nightfall trigger never has a player, so it can't have checks",
                assertThrows(IllegalStateException.class, () -> BarkTrigger.onNightfall().who("t").check(player -> true)).getMessage());
        assertEquals("an advancement trigger's line needs who: nothing else could say it",
                assertThrows(IllegalStateException.class, () -> BarkTrigger.onAdvancement(id("a")).says(context -> null)).getMessage());
        assertEquals("a place trigger's line needs who: nothing else could say it",
                assertThrows(IllegalStateException.class, () -> BarkTrigger.onEntering(player -> true).says(context -> null)).getMessage());
    }

    /** A Java trigger that plays a file's role and names no who takes the role's match, as a trigger file does. */
    @Test
    void aRoleGivesTheNpcItsMatch() {
        ConversationTemplate greeting = ConversationTemplate.CODEC.parse(JsonOps.INSTANCE, JsonParser.parseString("""
                {"start": "hi", "roles": {"smith": {"type": "minecraft:villager", "tag": "roletest_smith"}, "help": {"block": [0, 64, 0]}},
                 "moments": {"hi": {"lines": [{"role": "smith", "text": "Hi."}], "end": true}}}""")).getOrThrow();
        BarksData data = new BarksData(Map.of(), Map.of(), Map.of(), Map.of(), Map.of(), Map.of(id("greeting"), greeting), Map.of(),
                Map.of(), List.of(), List.of(), List.of());
        Identifier byRole = id("by_role");
        Identifier notAMatch = id("not_a_match");
        Identifier named = id("named");
        Log log = new Log();
        TriggerIndex index;
        try {
            index = TriggerIndex.of(data, Map.of(
                    byRole, BarkTrigger.onRightClick().talks(id("greeting"), "smith").rule(byRole),
                    notAMatch, BarkTrigger.onRightClick().talks(id("greeting"), "help").rule(notAMatch),
                    named, BarkTrigger.onRightClick().who("roletest_other").talks(id("greeting"), "smith").rule(named)));
        } finally {
            log.detach();
        }
        assertEquals(1, log.warnings.size(), "the trigger that can never fire is told, once: " + log.warnings);
        assertTrue(log.warnings.getFirst().contains(notAMatch + ", registered in Java, has no who and plays the role help, which isn't "
                + "an entity"), log.warnings.getFirst());
        Map<Identifier, Optional<RoleSpec.Match>> who = new HashMap<>();
        index.ofKind(TriggerOn.RIGHT_CLICK).forEach(rule -> who.put(rule.id(), rule.who()));
        assertEquals(Optional.of(new RoleSpec.Match(Optional.of("roletest_smith"), Optional.of(Identifier.withDefaultNamespace("villager")))),
                who.get(byRole), "the smith's match stands for who");
        assertEquals(Optional.empty(), who.get(notAMatch), "a block's role has no match, so the trigger is about no NPC");
        assertEquals(Optional.of(new RoleSpec.Match(Optional.of("roletest_other"), Optional.empty())), who.get(named),
                "a who the trigger names is kept");
    }
}
