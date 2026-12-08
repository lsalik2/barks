package net.slk.barks.core.look;

import java.util.Optional;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.slk.barks.core.markup.MarkupContext;

/** Finds the items that item tags name, in the item registry. */
public final class ItemLookup {
    private ItemLookup() {}

    /**
     * Returns the item with an id.
     *
     * @param id the item's id, such as {@code minecraft:diamond}
     * @return the item; empty for an id that doesn't parse, an item that doesn't exist, or air, which has no picture
     */
    public static Optional<Item> item(String id) {
        Identifier key = Identifier.tryParse(id);
        if (key == null) {
            return Optional.empty();
        }
        return BuiltInRegistries.ITEM.getOptional(key).filter(item -> item != Items.AIR);
    }

    /**
     * Returns an item's name, in this side's language: the client's on the client, the server's on the server.
     *
     * @param id the item's id, such as {@code minecraft:diamond}
     * @return its name and translation key; empty when {@link #item} is
     */
    public static Optional<MarkupContext.ItemName> name(String id) {
        return item(id).map(item -> new MarkupContext.ItemName(Component.translatable(item.getDescriptionId()).getString(),
                item.getDescriptionId()));
    }
}
