package net.slk.barks.client;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import net.minecraft.client.KeyMapping;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.client.effect.CustomMoves;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.look.ItemLookup;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.EffectTimings;

/** What the client tells the parser about a line that the line itself doesn't say. */
public final class ClientMarkup {
    private ClientMarkup() {}

    /**
     * Returns the context the client parses its lines with: Minecraft's text styles, the tags the server listed (dropped
     * quietly when this client doesn't know them, which leaves out the mod tags the hello defines and the tag effects this
     * client can draw), its mod tags' looks, the tag effects it can draw with the names of their settings, large pictures,
     * the items of the item registry, named in the client's language, and the keys of the player's own controls. It has no
     * values, so a value tag shows {@code ?}: each line brings the player's own, which {@link ClientBubbles#show} parses it
     * with.
     *
     * @return the context
     */
    public static MarkupContext<Style> context() {
        Map<String, TagLook> modTags = ClientHandshake.modTags();
        Map<String, List<String>> effectTags = drawableEffectTags();
        Set<String> dropped = new HashSet<>(ClientHandshake.serverTags());
        // This client knows these, so a malformed use shows as text and is reported, as on the server.
        dropped.removeAll(modTags.keySet());
        dropped.removeAll(effectTags.keySet());
        return MarkupContext.<Style>plain()
                .withStyler(ComponentLines.STYLER)
                .withDropped(dropped)
                .withModTags(modTags)
                .withEffectTags(effectTags)
                .withLargeItems(ClientHandshake.largeItems())
                .withItems(ItemLookup::name)
                .withKeys(ClientMarkup::keyName);
    }

    /**
     * The tag effects this client can draw ({@link CustomMoves#drawableTag}), each with the names of the settings it declares
     * here, in order. A tag effect the server names that this client can't draw stays among the dropped tags, so its words
     * show plain.
     */
    private static Map<String, List<String>> drawableEffectTags() {
        EffectTimings timings = ClientHandshake.effectTimings();
        Map<String, List<String>> tags = new HashMap<>();
        for (String name : ClientHandshake.hello().map(ServerHelloPayload::effects).orElse(Map.of()).keySet()) {
            Identifier id = Identifier.tryParse(name);
            Optional<BarkEffect> effect = id == null ? Optional.empty() : CustomMoves.drawableTag(id, timings);
            effect.ifPresent(drawable -> tags.put(name, List.copyOf(drawable.settings().keySet())));
        }
        return tags;
    }

    private static Optional<String> keyName(String mapping) {
        KeyMapping key = KeyMapping.get(mapping);
        return key == null ? Optional.empty() : Optional.of(key.getTranslatedKeyMessage().getString());
    }
}
