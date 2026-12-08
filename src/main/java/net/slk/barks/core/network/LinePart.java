package net.slk.barks.core.network;

import net.minecraft.network.FriendlyByteBuf;

/**
 * Which part of a line cut by {@code <next>} a bubble shows, as it travels to a client on protocol 5 or later: such a client
 * is sent the line's whole text, untranslated, and shows its own translation's part (see
 * {@link net.slk.barks.core.markup.LineParts#pick}). An older client is sent each part as a line of its own instead.
 *
 * <p>Wire format: two varints, the index then the count.
 *
 * @param index the part, from 0
 * @param count how many parts the server's translation of the line has
 */
public record LinePart(int index, int count) {
    /**
     * @throws IllegalArgumentException if the index is below 0 or not below the count
     */
    public LinePart {
        if (index < 0 || index >= count) {
            throw new IllegalArgumentException("A line part's index must be from 0 to below its count, got " + index + " of " + count);
        }
    }

    /** Writes the part: its index, then its count. */
    public void write(FriendlyByteBuf buf) {
        buf.writeVarInt(index);
        buf.writeVarInt(count);
    }

    /**
     * Reads a part as {@link #write} wrote it.
     *
     * @throws IllegalArgumentException if what it reads is no part
     */
    static LinePart read(FriendlyByteBuf buf) {
        return new LinePart(buf.readVarInt(), buf.readVarInt());
    }
}
