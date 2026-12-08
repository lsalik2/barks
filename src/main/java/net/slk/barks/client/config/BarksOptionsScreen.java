package net.slk.barks.client.config;

import com.mojang.serialization.Codec;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.OptionInstance;
import net.minecraft.client.Options;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.options.OptionsSubScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.slk.barks.client.ClientRules;
import net.slk.barks.client.skin.SkinChoice;
import net.slk.barks.client.skin.Skins;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.config.ConfigFiles;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.TagKind;
import org.jspecify.annotations.Nullable;

/**
 * The client options (barks-client.json) on a screen of vanilla widgets. Changes edit a copy of the config, which
 * becomes the live config and is written to the file when the screen closes.
 */
public class BarksOptionsScreen extends OptionsSubScreen {
    /** The range slider's lowest step stands for "the server's range" (0); the next is the shortest real range. */
    private static final int RANGE_SERVER_STEP = 7;
    private static final int RANGE_MAX = 128;
    /** The Bubble Size slider's step, in percent. */
    private static final int SIZE_STEP = 5;
    /** The Far Opacity slider's step, in percent. */
    private static final int OPACITY_STEP = 5;

    /** What the widgets edit. It replaces the live config when the screen closes. */
    private final ClientConfig working = copyOfLive();
    /** The skins the player has as the screen opens, whose list the Style option offers. */
    private final Skins skins = Skins.current();

    /**
     * The player's look, by id ({@link SkinChoice}): the eight styles, then the skins of the resource packs that are on. It
     * shows the config's skin while it is on that list, or else the config's style.
     */
    public final OptionInstance<Identifier> style = new OptionInstance<>("barks.options.style", OptionInstance.noTooltip(),
            (caption, look) -> SkinChoice.label(skins, look),
            new OptionInstance.Enum<>(SkinChoice.picks(skins), Identifier.CODEC),
            SkinChoice.picked(skins, working), look -> SkinChoice.pick(working, look));
    public final OptionInstance<Double> darkness = new OptionInstance<>("barks.options.darkness", OptionInstance.noTooltip(),
            (caption, value) -> Component.translatable("options.percent_value", caption, (int) Math.round(value * 100)),
            OptionInstance.UnitDouble.INSTANCE, working.darkness, value -> working.darkness = value);
    /**
     * The size of bubbles over speakers ({@link ClientConfig#bubbleSize}), in percent: 50% to 150%, in steps of
     * {@value #SIZE_STEP}%. It opens on the config's size, to the nearest percent.
     */
    public final OptionInstance<Integer> bubbleSize = new OptionInstance<>("barks.options.bubble_size",
            OptionInstance.cachedConstantTooltip(Component.translatable("barks.options.bubble_size.tooltip")),
            (caption, percent) -> Component.translatable("options.percent_value", caption, percent),
            new OptionInstance.IntRange(percent(ClientConfig.MIN_BUBBLE_SIZE) / SIZE_STEP,
                    percent(ClientConfig.MAX_BUBBLE_SIZE) / SIZE_STEP).xmap(step -> step * SIZE_STEP,
                    percent -> percent / SIZE_STEP, true),
            percent(working.bubbleSize), percent -> working.bubbleSize = percent / 100.0);
    public final OptionInstance<Boolean> nameTabs = OptionInstance.createBoolean("barks.options.name_tabs",
            working.nameTabs, value -> working.nameTabs = value);
    public final OptionInstance<Boolean> npcSkins = OptionInstance.createBoolean("barks.options.npc_skins",
            working.npcSkins, value -> working.npcSkins = value);
    /**
     * See Through Walls ({@link ClientConfig#seeThroughWalls}). Where the server allows see-through, its tooltip says what off
     * and on do; where it forbids it, the button is greyed out ({@link #init}) and its tooltip says so.
     */
    public final OptionInstance<Boolean> seeThrough = OptionInstance.createBoolean("barks.options.see_through",
            value -> Tooltip.create(Component.translatable(ClientRules.allowSeeThrough()
                    ? "barks.options.see_through.tooltip" : "barks.options.see_through.forbidden")),
            working.seeThroughWalls, value -> working.seeThroughWalls = value);
    /**
     * Distance Fade ({@link ClientConfig#distanceFade}): whether bubbles fade as they get farther away. While it is off, Fade
     * Start and Far Opacity are greyed out ({@link #fadeSettingsActive}).
     */
    public final OptionInstance<Boolean> distanceFade = OptionInstance.createBoolean("barks.options.distance_fade",
            OptionInstance.cachedConstantTooltip(Component.translatable("barks.options.distance_fade.tooltip")),
            working.distanceFade, value -> {
                working.distanceFade = value;
                fadeSettingsActive(value);
            });
    /**
     * Fade Start ({@link ClientConfig#fadeStart}), in blocks: 4 to 32, in steps of 1. It opens on the config's start, to the
     * nearest block.
     */
    public final OptionInstance<Integer> fadeStart = new OptionInstance<>("barks.options.fade_start",
            OptionInstance.cachedConstantTooltip(Component.translatable("barks.options.fade_start.tooltip")),
            Options::genericValueLabel,
            new OptionInstance.IntRange((int) ClientConfig.MIN_FADE_START, (int) ClientConfig.MAX_FADE_START),
            (int) Math.round(working.fadeStart), value -> working.fadeStart = value);
    /**
     * Far Opacity ({@link ClientConfig#farOpacity}), in percent: 10% to 100%, in steps of {@value #OPACITY_STEP}%. It opens
     * on the config's opacity, to the nearest percent.
     */
    public final OptionInstance<Integer> farOpacity = new OptionInstance<>("barks.options.far_opacity",
            OptionInstance.cachedConstantTooltip(Component.translatable("barks.options.far_opacity.tooltip")),
            (caption, percent) -> Component.translatable("options.percent_value", caption, percent),
            new OptionInstance.IntRange(percent(ClientConfig.MIN_FAR_OPACITY) / OPACITY_STEP,
                    percent(ClientConfig.MAX_FAR_OPACITY) / OPACITY_STEP).xmap(step -> step * OPACITY_STEP,
                    percent -> percent / OPACITY_STEP, true),
            percent(working.farOpacity), percent -> working.farOpacity = percent / 100.0);
    /**
     * Fade Up Close ({@link ClientConfig#fadeUpClose}): whether bubbles and replies fade out as the camera comes close; off,
     * replies stay whole and clickable however close.
     */
    public final OptionInstance<Boolean> fadeUpClose = OptionInstance.createBoolean("barks.options.fade_up_close",
            OptionInstance.cachedConstantTooltip(Component.translatable("barks.options.fade_up_close.tooltip")),
            working.fadeUpClose, value -> working.fadeUpClose = value);
    public final OptionInstance<Boolean> copyToChat = OptionInstance.createBoolean("barks.options.copy_to_chat",
            working.copyToChat, value -> working.copyToChat = value);
    public final OptionInstance<Boolean> reducedMotion = OptionInstance.createBoolean("barks.options.reduced_motion",
            working.reducedMotion, value -> working.reducedMotion = value);
    public final OptionInstance<Integer> perSpeaker = new OptionInstance<>("barks.options.per_speaker", OptionInstance.noTooltip(),
            Options::genericValueLabel, new OptionInstance.IntRange(1, 10), working.bubblesPerSpeaker,
            value -> working.bubblesPerSpeaker = value);
    public final OptionInstance<Integer> maxRange = new OptionInstance<>("barks.options.max_range", OptionInstance.noTooltip(),
            (caption, value) -> value == RANGE_SERVER_STEP
                    ? Options.genericValueLabel(caption, Component.translatable("barks.options.max_range.server"))
                    : Options.genericValueLabel(caption, value),
            new OptionInstance.IntRange(RANGE_SERVER_STEP, RANGE_MAX), rangeStep(working.maxRange),
            value -> working.maxRange = value == RANGE_SERVER_STEP ? 0 : value);
    /** One cycle button per kind, to pick its colour from the 16 named ones, in {@link TagKind} order. */
    public final Map<TagKind, OptionInstance<NamedColor>> kindColors = kindColorOptions();

    public BarksOptionsScreen(@Nullable Screen parent) {
        super(parent, Minecraft.getInstance().options, Component.translatable("barks.options.title"));
    }

    private Map<TagKind, OptionInstance<NamedColor>> kindColorOptions() {
        Map<TagKind, OptionInstance<NamedColor>> options = new EnumMap<>(TagKind.class);
        for (TagKind kind : TagKind.values()) {
            options.put(kind, new OptionInstance<>("barks.options.color." + kind.tagName(), OptionInstance.noTooltip(),
                    (caption, value) -> Component.translatable("barks.color." + value.tagName()).withColor(value.dark()),
                    new OptionInstance.Enum<>(List.of(NamedColor.values()),
                            Codec.STRING.xmap(name -> Enum.valueOf(NamedColor.class, name), Enum::name)),
                    working.kindColors.of(kind), value -> working.kindColors = working.kindColors.with(kind, value)));
        }
        return options;
    }

    /** A copy of the live config, taken when the screen opens. */
    private static ClientConfig copyOfLive() {
        ClientConfig live = BarksConfig.client();
        ClientConfig copy = new ClientConfig();
        copy.style = live.style;
        copy.skin = live.skin;
        copy.darkness = live.darkness;
        copy.bubbleSize = live.bubbleSize;
        copy.nameTabs = live.nameTabs;
        copy.npcSkins = live.npcSkins;
        copy.seeThroughWalls = live.seeThroughWalls;
        copy.distanceFade = live.distanceFade;
        copy.fadeStart = live.fadeStart;
        copy.farOpacity = live.farOpacity;
        copy.fadeUpClose = live.fadeUpClose;
        copy.copyToChat = live.copyToChat;
        copy.bubblesPerSpeaker = live.bubblesPerSpeaker;
        copy.maxRange = live.maxRange;
        copy.reducedMotion = live.reducedMotion;
        copy.kindColors = live.kindColors;
        return copy;
    }

    /** A size or an opacity as a whole percent. */
    private static int percent(double size) {
        return (int) Math.round(size * 100);
    }

    /** The slider step for a stored range: 0, anything below the shortest range, or NaN is the server's range. */
    private static int rangeStep(double range) {
        return !(range >= 8) ? RANGE_SERVER_STEP : (int) Math.min(RANGE_MAX, Math.round(range));
    }

    /** Every option on the screen, in its order. */
    public List<OptionInstance<?>> all() {
        List<OptionInstance<?>> all = new ArrayList<>(bubbleOptions());
        all.addAll(kindColors.values());
        return all;
    }

    /** The options above the kind colours, in their order. */
    private List<OptionInstance<?>> bubbleOptions() {
        return List.of(style, darkness, bubbleSize, nameTabs, npcSkins, seeThrough, distanceFade, fadeStart, farOpacity,
                fadeUpClose, copyToChat, reducedMotion, perSpeaker, maxRange);
    }

    /** The button or slider showing an option, once the screen is open. */
    public @Nullable AbstractWidget widget(OptionInstance<?> option) {
        return list == null ? null : list.findOption(option);
    }

    /** Two to a row, with the kind colours starting a row of their own, so they keep their grid. */
    @Override
    protected void addOptions() {
        list.addSmall(bubbleOptions().toArray(OptionInstance[]::new));
        list.addSmall(kindColors.values().toArray(OptionInstance[]::new));
    }

    @Override
    protected void init() {
        super.init();
        AbstractWidget toggle = widget(seeThrough);
        if (toggle != null) {
            toggle.active = ClientRules.allowSeeThrough();
        }
        fadeSettingsActive(working.distanceFade);
    }

    /** Makes Fade Start and Far Opacity active while Distance Fade is on, and greys them out while it is off. */
    private void fadeSettingsActive(boolean fades) {
        for (OptionInstance<?> option : List.of(fadeStart, farOpacity)) {
            AbstractWidget slider = widget(option);
            if (slider != null) {
                slider.active = fades;
            }
        }
    }

    @Override
    public void removed() {
        ClientConfig config = working.sanitized();
        BarksConfig.setClient(config);
        Path file = BarksConfig.clientFile();
        if (file != null) {
            ConfigFiles.save(file, config);
        }
    }
}
