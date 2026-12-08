package net.slk.barks.client.skin;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.config.ClientConfig;
import org.jspecify.annotations.Nullable;

/**
 * Decides which look each bubble wears, and gives the options screen the player's pick. A look is named by its id: a
 * skin's, like {@code mypack:wood_sign}, or a built-in style's, {@code barks:} and the style's name in lower case, like
 * {@code barks:parchment}. A bubble wears the first of these looks the player has:
 * <ol>
 * <li>the look a pack's rule gives the speaker, while Show NPC Skins is on;</li>
 * <li>the look the line asks for, while Show NPC Skins is on;</li>
 * <li>the player's skin;</li>
 * <li>the player's style.</li>
 * </ol>
 * Every player has the eight styles, and a skin the player's packs don't give is passed over for the next step down. A
 * style, named at any step, wears a pack's redraw of it when there is one.
 *
 * <p>A skin's look is the one {@link SkinStyle} its snapshot made for it, so the same skin always gives the same object, and
 * a reload, which makes new skins, gives new ones: a renderer tells a look changed by identity alone.
 */
public final class SkinChoice {
    /** The player's skin as last read from a config, so a bubble's look parses it only when it changes. */
    private static volatile Pick lastPick = new Pick("", null);

    private SkinChoice() {
    }

    /**
     * A config's skin and the id it names.
     *
     * @param text the config's {@link ClientConfig#skin}
     * @param id   the skin's id, or null when the text is empty or no id
     */
    private record Pick(String text, @Nullable Identifier id) {
    }

    /**
     * Gives the look a bubble wears. It runs for each bubble on every frame, so it makes nothing: each step is a lookup in a
     * map, and the player's skin is parsed only when it changes.
     *
     * @param skins     the skins the player has
     * @param config    the player's config: their skin and style, and whether Show NPC Skins is on
     * @param ruled     the look a pack's rule gives the speaker, or none when no rule holds it or it is no entity
     * @param requested the look the line asks for, or none
     * @return the first of the four looks the player has; the last, the player's style, they always have, as a pack
     *         redraws it or else as Barks draws it
     */
    public static BubbleStyle styleFor(Skins skins, ClientConfig config, Optional<Identifier> ruled,
                                       Optional<Identifier> requested) {
        if (config.npcSkins) {
            if (ruled.isPresent()) {
                BubbleStyle look = find(skins, ruled.get());
                if (look != null) {
                    return look;
                }
            }
            if (requested.isPresent()) {
                BubbleStyle look = find(skins, requested.get());
                if (look != null) {
                    return look;
                }
            }
        }
        Identifier skin = skinOf(config);
        if (skin != null) {
            BubbleStyle look = find(skins, skin);
            if (look != null) {
                return look;
            }
        }
        return playerStyle(skins, config);
    }

    /**
     * Gives the player's style, the last of the looks {@link #styleFor} tries, which the player always has. The renderer
     * draws a bubble in it too when the bubble's skin would paint an image too big for it.
     *
     * @param skins  the skins the player has
     * @param config the player's config
     * @return a pack's redraw of the config's style when there is one, or else the style as Barks draws it
     */
    public static BubbleStyle playerStyle(Skins skins, ClientConfig config) {
        SkinStyle redraw = skins.skinStyle(Skins.styleId(config.style));
        return redraw != null ? redraw : Styles.of(config.style);
    }

    /**
     * Gives the look an id names.
     *
     * @param skins the skins the player has
     * @param id    a look's id
     * @return for a built-in style's id ({@code barks:<style>}), a pack's redraw of it when there is one, or else the style;
     *         for any other id, the loaded skin of that id, or none when the player lacks it
     */
    public static Optional<BubbleStyle> look(Skins skins, Identifier id) {
        return Optional.ofNullable(find(skins, id));
    }

    /** {@link #look}, as null for a look the player lacks. */
    private static @Nullable BubbleStyle find(Skins skins, Identifier id) {
        SkinStyle skin = skins.skinStyle(id);
        if (skin != null) {
            return skin;
        }
        BubbleStyleKind style = Skins.styleNamed(id);
        return style != null ? Styles.of(style) : null;
    }

    /**
     * Gives the looks the player can pick, in the Style option's order.
     *
     * @param skins the skins the player has
     * @return the eight styles' ids, then the ids of the skins that join the player's list ({@link Skins#pickable})
     */
    public static List<Identifier> picks(Skins skins) {
        List<Identifier> picks = new ArrayList<>();
        for (BubbleStyleKind style : BubbleStyleKind.values()) {
            picks.add(Skins.styleId(style));
        }
        for (Skin skin : skins.pickable()) {
            picks.add(skin.id());
        }
        return List.copyOf(picks);
    }

    /**
     * Gives the look a config picks, as the Style option shows it: always one of {@link #picks}, so the option's cycle
     * holds it. A skin the player has that isn't on the list, as its file sets {@code player_choice} to false, shows as the
     * config's style, though bubbles still wear the skin ({@link #styleFor}).
     *
     * @param skins  the skins the player has
     * @param config the player's config
     * @return the config's skin while it is on the player's list, or else its style's id
     */
    public static Identifier picked(Skins skins, ClientConfig config) {
        Identifier skin = skinOf(config);
        return skin != null && picks(skins).contains(skin) ? skin : Skins.styleId(config.style);
    }

    /**
     * Makes a look the player's pick. A style becomes the config's style, with no skin over it. A skin goes over the
     * config's style, which stays beneath it for when the skin's pack is gone.
     *
     * @param config the config to change
     * @param look   the look's id, one of {@link #picks}
     */
    public static void pick(ClientConfig config, Identifier look) {
        Optional<BubbleStyleKind> style = Skins.style(look);
        if (style.isPresent()) {
            config.style = style.get();
            config.skin = "";
        } else {
            config.skin = look.toString();
        }
    }

    /**
     * Names a look in the Style option.
     *
     * @param skins the skins the player has
     * @param look  the look's id
     * @return a style's name, redrawn or not; a skin's {@code name} key, showing the skin's id when no pack translates it;
     *         or, for a skin without a {@code name}, its id
     */
    public static Component label(Skins skins, Identifier look) {
        Optional<BubbleStyleKind> style = Skins.style(look);
        if (style.isPresent()) {
            return Component.translatable("barks.options.style." + style.get().name().toLowerCase(Locale.ROOT));
        }
        Optional<String> name = skins.skin(look).flatMap(skin -> skin.spec().name());
        return name.isPresent() ? Component.translatableWithFallback(name.get(), look.toString())
                : Component.literal(look.toString());
    }

    /**
     * The skin a config names, or null when it names none (empty, or null in a config not yet
     * {@linkplain ClientConfig#sanitized sanitized}) or isn't an id; parsed only when it changes.
     */
    private static @Nullable Identifier skinOf(ClientConfig config) {
        String text = config.skin == null ? "" : config.skin;
        Pick last = lastPick;
        if (!last.text().equals(text)) {
            last = new Pick(text, text.isEmpty() ? null : Identifier.tryParse(text));
            lastPick = last;
        }
        return last.id();
    }
}
