package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkPictures;
import net.slk.barks.api.BarkTag;
import net.slk.barks.api.BarkTags;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.markup.TextStyler;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.EffectTiming;
import org.junit.jupiter.api.Test;

class ServerMarkupTest {
    @Test
    void theHelloListsModTagsAndLargeItems() {
        Identifier quest = Identifier.fromNamespaceAndPath("servertest", "quest");
        BarkTags.register(BarkTag.builder(quest, ChatFormatting.GOLD).bold().build());
        Identifier scroll = Identifier.fromNamespaceAndPath("servertest", "scroll");
        BarkPictures.useLargePicture(scroll);

        ServerHelloPayload hello = ServerMarkup.hello("0.7.0", true);
        assertEquals(BarksProtocol.CURRENT, hello.protocol());
        assertTrue(hello.tags().containsAll(BarkMarkup.TAG_NAMES));
        assertTrue(hello.tags().contains("servertest:quest"));
        assertEquals(new TagLook(new Paint.Named(NamedColor.GOLD), TextStyler.BOLD), hello.modTags().get("servertest:quest"));
        assertTrue(hello.largeItems().contains("servertest:scroll"));
    }

    /**
     * A tag effect's name joins the tags, so an older client drops it as it drops any tag the server lists, but not the mod
     * tags' looks. Every effect, of every kind, travels with its timing.
     */
    @Test
    void theHelloListsTagEffectsWithTheTagsAndEveryEffectWithItsTiming() {
        BarkEffect tag = BarkEffects.register(BarkEffect.tag(Identifier.fromNamespaceAndPath("test", "hello_tag")));
        BarkEffects.register(BarkEffect.arrival(Identifier.fromNamespaceAndPath("test", "hello_open"))
                .ticks(12).opensBeforeTyping(true));

        ServerHelloPayload hello = ServerMarkup.hello("0.16.0", true);
        assertTrue(hello.tags().contains("test:hello_tag"));
        assertFalse(hello.tags().contains("test:hello_open"), "only a tag effect is a tag");
        assertFalse(hello.modTags().containsKey("test:hello_tag"), "a tag effect has no look to send");
        assertEquals(EffectTiming.of(tag), hello.effects().get("test:hello_tag"));
        assertEquals(new EffectTiming(BarkEffect.Kind.ARRIVAL, 12, true, 1f), hello.effects().get("test:hello_open"));
        assertEquals(BarkEffects.all().size(), hello.effects().size(), "every registered effect");
    }

    /** The server parses with every tag effect and the names of its settings in order, and with no effect of another kind. */
    @Test
    void theServerContextKnowsTagEffects() {
        BarkEffects.register(BarkEffect.tag(Identifier.fromNamespaceAndPath("test", "context_static"))
                .setting("speed", 1f).setting("size", 2f).setting("angle", 0f));
        BarkEffects.register(BarkEffect.tag(Identifier.fromNamespaceAndPath("test", "context_glow")));
        BarkEffects.register(BarkEffect.arrival(Identifier.fromNamespaceAndPath("test", "context_open")).setting("speed", 1f));

        Map<String, List<String>> effectTags = ServerMarkup.context().effectTags();
        assertEquals(List.of("speed", "size", "angle"), effectTags.get("test:context_static"));
        assertEquals(List.of(), effectTags.get("test:context_glow"));
        assertFalse(effectTags.containsKey("test:context_open"), "only a tag effect is a tag");
    }

    /** A player without Barks sees a tag effect's words, with the tags taken out. */
    @Test
    void aTagEffectShowsItsWordsPlainInChat() {
        BarkEffects.register(BarkEffect.tag(Identifier.fromNamespaceAndPath("test", "chat_glow")).setting("speed", 1f));
        assertEquals("ab", ChatFallback.line(Component.empty(), Component.literal("<test:chat_glow:2>ab</test:chat_glow>")).getString());
    }
}
