package net.slk.barks.core.server;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkPictures;
import net.slk.barks.api.BarkTag;
import net.slk.barks.api.BarkTags;
import net.slk.barks.core.look.ItemLookup;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.markup.TextStyler;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.EffectTiming;

/** What the server knows about markup that its clients need to: its mods' tags, large pictures and effects. */
public final class ServerMarkup {
    private ServerMarkup() {}

    /**
     * Returns the looks of the mods' registered tags.
     *
     * @return each tag's name and look
     */
    public static Map<String, TagLook> modTags() {
        Map<String, TagLook> looks = new HashMap<>();
        for (BarkTag tag : BarkTags.all()) {
            Paint paint = tag.namedColor().isPresent()
                    ? new Paint.Named(NamedColor.valueOf(tag.namedColor().get().name()))
                    : new Paint.Exact(tag.rgb().getAsInt());
            int styles = (tag.bold() ? TextStyler.BOLD : 0) | (tag.italic() ? TextStyler.ITALIC : 0)
                    | (tag.underlined() ? TextStyler.UNDERLINED : 0) | (tag.strikethrough() ? TextStyler.STRIKETHROUGH : 0)
                    | (tag.obfuscated() ? TextStyler.OBFUSCATED : 0);
            looks.put(tag.id().toString(), new TagLook(paint, styles));
        }
        return looks;
    }

    /**
     * Returns the items whose pictures are large by default.
     *
     * @return their ids
     */
    public static Set<String> largeItems() {
        Set<String> items = new HashSet<>();
        BarkPictures.largePictures().forEach(item -> items.add(item.toString()));
        return items;
    }

    /**
     * Returns what the server parses a line with, to time it as a client will show it: the mods' tags, the tag effects
     * with the names of their settings, the large pictures and the items' names in the server's language. A key is one
     * letter, as the server knows no keys.
     *
     * @param <S> the style type
     * @return the context
     */
    public static <S> MarkupContext<S> context() {
        return MarkupContext.<S>plain().withModTags(modTags()).withEffectTags(effectTags()).withLargeItems(largeItems())
                .withItems(ItemLookup::name);
    }

    /** Returns every registered tag effect's id, with the names of the settings it declares, in order. */
    private static Map<String, List<String>> effectTags() {
        Map<String, List<String>> tags = new HashMap<>();
        for (BarkEffect effect : BarkEffects.all()) {
            if (effect.kind() == BarkEffect.Kind.TAG) {
                tags.put(effect.id().toString(), List.copyOf(effect.settings().keySet()));
            }
        }
        return tags;
    }

    /**
     * Builds the hello a server sends a client: its tags (Barks's own, its mods' and its tag effects'), the mods' tags'
     * looks, the large pictures, and every registered effect with its timing. A client older than 0.16 drops a tag effect
     * as it drops any tag the server lists that it doesn't know.
     *
     * @param modVersion  this Barks's version
     * @param joinNotices whether the server tells players about Barks when they join
     * @return the hello
     */
    public static ServerHelloPayload hello(String modVersion, boolean joinNotices) {
        Map<String, TagLook> modTags = modTags();
        Set<String> tags = new HashSet<>(BarkMarkup.TAG_NAMES);
        tags.addAll(modTags.keySet());
        Map<String, EffectTiming> effects = new HashMap<>();
        for (BarkEffect effect : BarkEffects.all()) {
            effects.put(effect.id().toString(), EffectTiming.of(effect));
            if (effect.kind() == BarkEffect.Kind.TAG) {
                tags.add(effect.id().toString());
            }
        }
        return new ServerHelloPayload(BarksProtocol.CURRENT, modVersion, tags, joinNotices, modTags, largeItems(), effects);
    }
}
