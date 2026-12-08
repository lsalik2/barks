package net.slk.barks.core.data;

import java.util.List;

/** Sets and clears a file's marks, on the server thread. */
public final class Marks {
    private Marks() {}

    /**
     * Clears the marks to clear, then sets those to set, so a mark in both ends up set.
     *
     * @param set the marks to set
     * @param clear the marks to clear
     * @param context whose memory "this NPC" is
     */
    public static void apply(List<MarkRef> set, List<MarkRef> clear, CheckContext context) {
        for (MarkRef ref : clear) {
            context.scope(ref.shared(), ref.role()).update(memory -> memory.withoutMark(ref.mark()));
        }
        for (MarkRef ref : set) {
            context.scope(ref.shared(), ref.role()).update(memory -> memory.withMark(ref.mark()));
        }
    }
}
