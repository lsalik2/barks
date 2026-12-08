package net.slk.barks.core.data;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEmotion;

/**
 * The server's checks of an emotion's custom moves against the effects mods registered. A custom move falls back when no
 * mod registered its effect, when the effect is registered as another kind, or when it sets a setting the effect doesn't
 * declare, its kind's built-in aside: the emotion loads with Barks's own move in that part, and the file has a problem.
 * The emotion codec never asks the registry, so a client keeps a custom move the server sends even if it lacks the effect.
 */
final class EmotionChecks {
    /** The parts of an emotion, in the order of {@link BarkEffect.Kind}. */
    private static final Set<BarkEffect.Kind> PARTS = EnumSet.complementOf(EnumSet.of(BarkEffect.Kind.TAG));
    private static final String FALLS_BACK = ", so the emotion uses its fallback";

    private EmotionChecks() {}

    /**
     * Finds the custom moves of an emotion that fall back.
     *
     * @param emotion the emotion, as its file decoded
     * @param effects the effect registered under an id, if any
     * @return a remark for each custom move that falls back, as {@code <file key>: <message>}, such as
     *     {@code text_motion: no mod registered the effect synergy:static, so the emotion uses its fallback}
     */
    static List<String> remarks(BarkEmotion emotion, Function<Identifier, Optional<BarkEffect>> effects) {
        List<String> remarks = new ArrayList<>();
        for (BarkEffect.Kind part : PARTS) {
            emotion.custom(part).flatMap(move -> fallsBack(move, effects))
                    .ifPresent(why -> remarks.add(MoveCodecs.key(part) + ": " + why));
        }
        return remarks;
    }

    /**
     * Removes the custom moves of an emotion that {@link #remarks} finds, leaving Barks's own move in those parts.
     *
     * @param emotion the emotion, as its file decoded
     * @param effects the effect registered under an id, if any
     * @return the emotion with only the custom moves that don't fall back, or {@code emotion} itself if none does
     */
    static BarkEmotion known(BarkEmotion emotion, Function<Identifier, Optional<BarkEffect>> effects) {
        BarkEmotion.Builder known = null;
        for (BarkEffect.Kind part : PARTS) {
            if (emotion.custom(part).flatMap(move -> fallsBack(move, effects)).isPresent()) {
                known = known == null ? emotion.toBuilder(emotion.id()) : known;
                known.removeCustom(part);
            }
        }
        return known == null ? emotion : known.build();
    }

    /** Why a custom move falls back, or empty if the effects can draw it as written. */
    private static Optional<String> fallsBack(BarkCustomMove move, Function<Identifier, Optional<BarkEffect>> effects) {
        Optional<BarkEffect> found = effects.apply(move.id());
        if (found.isEmpty()) {
            return Optional.of("no mod registered the effect " + move.id() + FALLS_BACK);
        }
        BarkEffect effect = found.get();
        if (effect.kind() != move.kind()) {
            return Optional.of("the effect " + move.id() + " is registered for " + name(effect.kind()) + ", not "
                    + name(move.kind()) + FALLS_BACK);
        }
        List<String> undeclared = move.settings().keySet().stream()
                .filter(setting -> !effect.settings().containsKey(setting) && !builtIn(move.kind(), setting))
                .toList();
        if (!undeclared.isEmpty()) {
            String declared = effect.settings().isEmpty() ? "it declares none" : "its settings are "
                    + String.join(", ", effect.settings().keySet());
            return Optional.of("the effect " + move.id() + " declares no setting " + String.join(", ", undeclared) + " ("
                    + declared + ")" + FALLS_BACK);
        }
        return Optional.empty();
    }

    /** Whether a setting is one Barks reads itself on a custom move of this kind. */
    private static boolean builtIn(BarkEffect.Kind kind, String setting) {
        return setting.equals(BarkEffect.TICKS) && (kind == BarkEffect.Kind.ARRIVAL || kind == BarkEffect.Kind.LEAVING)
                || setting.equals(BarkEffect.TYPING_SPEED) && kind == BarkEffect.Kind.EMPHASIS;
    }

    /** Names a kind as a file names its part, and a tag as such. */
    private static String name(BarkEffect.Kind kind) {
        return kind == BarkEffect.Kind.TAG ? "a tag" : MoveCodecs.key(kind);
    }
}
