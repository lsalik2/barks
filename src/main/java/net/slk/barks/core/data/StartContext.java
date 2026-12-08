package net.slk.barks.core.data;

import java.util.Objects;
import java.util.OptionalInt;
import net.minecraft.world.entity.Entity;
import org.jspecify.annotations.Nullable;

/**
 * What started a file's scene or conversation, beyond its player and the roles named: the NPC a trigger fired on, whose
 * memory "this NPC" means in the file's checks and marks, and who to tell when a picked reply or a begun moment has
 * {@code hand_off}. A start by command or by Java has neither, {@link #NONE}: "this NPC" is then the scene's or
 * conversation's one NPC, if it has one, as for a trigger with no NPC (see {@link FileStarts}), a hand-off does nothing, and
 * {@link FileStarts} logs why it was refused. A start with any other context is a trigger's, which logs its refusals itself,
 * and waits for a reply for a minute at most (see {@link #replyLimitTicks}).
 *
 * <p>A right-click's trigger whose start was refused tries again with {@link #switching()}: the start then counts its
 * player's own conversations, and their private copies, as ended, decides every other reason it may be refused, and only
 * if none refuses it ends those of them that keep it from the player, as PLAYER_LEFT, and starts (see
 * {@link net.slk.barks.core.server.Scenes#switchTo}).
 *
 * @param npc the NPC the trigger fired on, or null for none
 * @param onHandOff run on the server thread each time a picked reply or a begun moment has {@code hand_off}
 * @param switches whether the start may end its player's own conversations and private copies that keep it from them: a
 *                 right-click's second try
 */
public record StartContext(@Nullable Entity npc, Runnable onHandOff, boolean switches) {
    /** No NPC, and a hand-off that does nothing: a start by command or by Java. */
    public static final StartContext NONE = new StartContext(null, () -> {});

    /**
     * How long a scene or conversation a trigger started waits for a reply, in ticks, at a moment or waiting step that offers
     * replies and has no time limit of its own: a minute. So a player who stands by and never answers doesn't hold its NPC
     * from everyone.
     */
    public static final int REPLY_LIMIT_TICKS = 1200;

    public StartContext {
        Objects.requireNonNull(onHandOff, "onHandOff");
    }

    /**
     * A context that ends nothing of its player's: a trigger's first try, or a start by command or Java.
     *
     * @param npc the NPC the trigger fired on, or null for none
     * @param onHandOff run on the server thread each time a picked reply or a begun moment has {@code hand_off}
     */
    public StartContext(@Nullable Entity npc, Runnable onHandOff) {
        this(npc, onHandOff, false);
    }

    /**
     * This context, for a start that may end its player's own conversations and private copies that keep it from them: a
     * right-click's trigger's second try, once its first was refused.
     *
     * @return the context
     */
    public StartContext switching() {
        return new StartContext(npc, onHandOff, true);
    }

    /**
     * How long what this started waits for a reply at a moment or waiting step that offers replies and has no time limit of
     * its own, from when it was reached, before it ends CANCELLED: {@link #REPLY_LIMIT_TICKS} for a trigger's start, and no
     * limit for one by command or Java. A time limit or timeout of its own, shorter or longer, is kept as it is.
     *
     * @return the limit in ticks, or empty for none
     */
    public OptionalInt replyLimitTicks() {
        return NONE.equals(this) ? OptionalInt.empty() : OptionalInt.of(REPLY_LIMIT_TICKS);
    }
}
