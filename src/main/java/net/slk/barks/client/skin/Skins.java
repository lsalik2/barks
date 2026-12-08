package net.slk.barks.client.skin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.FileToIdConverter;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.slk.barks.api.Barks;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.data.DataProblems;
import org.jspecify.annotations.Nullable;

/**
 * The skins and skin rules the client's resource packs give, as one snapshot that never changes. {@link SkinReloader}
 * reads the packs and {@link #build}s a snapshot on every resource reload (F3+T), and {@link #set} swaps it in whole, so a
 * reader of {@link #current} sees the old skins or the new, never a mix, and needs no lock.
 *
 * <p>A skin that has a problem is logged and left out, so the bubbles it would have drawn draw the style beneath. A skin
 * in Barks's own namespace is named after one of the eight built-in styles, like {@code barks:parchment}, and redraws it:
 * it shows wherever that style does, and is picked as that style, never as a skin of its own.
 *
 * <p>Rules are tried from the highest pack down, and within a pack in id order, by namespace and then by path. The first
 * rule whose list holds an entity's type, or one of its tags, gives that entity its look. A rule with an empty list matches
 * nothing, so a higher pack switches a rule off by giving a file of the same id an empty list.
 */
public final class Skins {
    /** Each built-in style's id ({@link #styleId}), by the style's ordinal, made once so naming a style makes nothing. */
    private static final Identifier[] STYLE_IDS = Arrays.stream(BubbleStyleKind.values())
            .map(kind -> Identifier.fromNamespaceAndPath(Barks.MOD_ID, kind.name().toLowerCase(Locale.ROOT)))
            .toArray(Identifier[]::new);
    /** The built-in styles by their ids ({@link #styleId}), in the list's order: the only ids a skin in Barks's namespace has. */
    private static final SequencedMap<Identifier, BubbleStyleKind> STYLES = styles();
    /** Skin files: {@code barks/skins/<path>.json} in a pack's {@code assets/<namespace>/}. */
    static final FileToIdConverter SKIN_FILES = FileToIdConverter.json("barks/skins");
    /** Rule files: {@code barks/skin_rules/<path>.json} in a pack's {@code assets/<namespace>/}. */
    static final FileToIdConverter RULE_FILES = FileToIdConverter.json("barks/skin_rules");
    /** Pictures: {@code textures/<path>.png} in a pack's {@code assets/<namespace>/}, for a skin's {@code texture}. */
    static final FileToIdConverter TEXTURE_FILES = new FileToIdConverter("textures", ".png");
    /** The order of skins in the player's list and of rules within a pack: by namespace, then by path. */
    private static final Comparator<Identifier> ID_ORDER = Comparator.comparing(Identifier::getNamespace)
            .thenComparing(Identifier::getPath);

    private static volatile Skins current = new Skins(Map.of(), Map.of(), List.of(), List.of(), 0);

    private final Map<Identifier, Skin> skins;
    /** Each skin's look, made once with the snapshot, so a skin always gives the same object and a reload new ones. */
    private final Map<Identifier, SkinStyle> styles;
    private final List<Skin> pickable;
    private final List<Rule> rules;
    private final long generation;

    private Skins(Map<Identifier, Skin> skins, Map<Identifier, SkinStyle> styles, List<Skin> pickable, List<Rule> rules,
                  long generation) {
        this.skins = skins;
        this.styles = styles;
        this.pickable = pickable;
        this.rules = rules;
        this.generation = generation;
    }

    /**
     * A skin file as a pack gives it, with its picture.
     *
     * @param id          the skin's id, {@code <namespace>:<path>} of {@code assets/<namespace>/barks/skins/<path>.json}
     * @param pack        the id of the pack the file came from
     * @param spec        the file
     * @param sheetWidth  the picture's width, in pixels, or 0 when the picture is missing
     * @param sheetHeight the picture's height, in pixels, with every frame, or 0 when the picture is missing
     * @param argb        the picture's pixels row by row from its top left, as 0xAARRGGBB with straight alpha; none when the
     *                    picture is missing
     */
    public record Loaded(Identifier id, String pack, SkinSpec spec, int sheetWidth, int sheetHeight, int[] argb) {
        /** Refuses a missing part, or pixels that don't make the picture's size. */
        public Loaded {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(pack, "pack");
            Objects.requireNonNull(spec, "spec");
            Objects.requireNonNull(argb, "argb");
            if (sheetWidth < 0 || sheetHeight < 0 || argb.length != sheetWidth * sheetHeight) {
                throw new IllegalArgumentException(id + ": a picture of " + argb.length + " pixels isn't " + sheetWidth + "x"
                        + sheetHeight);
            }
        }
    }

    /**
     * A rule file as a pack gives it.
     *
     * @param id        the rule's id, {@code <namespace>:<path>} of {@code assets/<namespace>/barks/skin_rules/<path>.json}
     * @param pack      the id of the pack the file came from
     * @param packOrder the pack's place in the resource packs, higher for a pack above
     * @param rule      the file
     */
    public record LoadedRule(Identifier id, String pack, int packOrder, SkinRule rule) {
        /** Refuses a missing part. */
        public LoadedRule {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(pack, "pack");
            Objects.requireNonNull(rule, "rule");
        }
    }

    /**
     * A rule ready to test an entity against, with nothing to make on each test: its types and its tags apart, and its
     * look already as the answer.
     *
     * @param look  the rule's look
     * @param types the entity types it holds
     * @param tags  the entity type tags it holds
     */
    private record Rule(Optional<Identifier> look, Set<Identifier> types, List<TagKey<EntityType<?>>> tags) {
        /** Readies a rule file's rule. */
        static Rule of(SkinRule rule) {
            Set<Identifier> types = new HashSet<>();
            List<TagKey<EntityType<?>>> tags = new ArrayList<>();
            rule.entities().forEach(entity -> entity.ifLeft(types::add).ifRight(tags::add));
            return new Rule(Optional.of(rule.look()), Set.copyOf(types), List.copyOf(tags));
        }
    }

    /**
     * Makes a snapshot of the packs' skins and rules. It is pure: it reads no packs and changes no state. Each problem is
     * told to {@code problems}, and its skin is left out:
     * <ul>
     * <li>a skin in Barks's namespace that isn't named after a built-in style;</li>
     * <li>a skin whose picture is missing;</li>
     * <li>a skin that doesn't fit its picture ({@link SkinSpec#problems}).</li>
     * </ul>
     * A rule is kept whatever it names: a look the player lacks is passed over when a bubble's look is chosen.
     *
     * @param skins    the skin files, the highest pack's copy of each id
     * @param rules    the rule files, the highest pack's copy of each id
     * @param problems told each problem, as {@code <file> (pack "<pack>"): <field>: <message>}, like
     *                 {@code assets/mypack/barks/skins/sign.json (pack "file/mypack"): texture: no picture at
     *                 assets/mypack/textures/barks/sign.png}
     * @return the snapshot, which {@link #set} makes current
     */
    public static Skins build(List<Loaded> skins, List<LoadedRule> rules, Consumer<String> problems) {
        Map<Identifier, Skin> loaded = new HashMap<>();
        for (Loaded file : skins) {
            String where = skinFile(file.id(), file.pack()) + ": ";
            List<String> wrong = new ArrayList<>();
            if (file.id().getNamespace().equals(Barks.MOD_ID) && style(file.id()).isEmpty()) {
                wrong.add("a skin in the " + Barks.MOD_ID + " namespace redraws a built-in style, so it is named after one ("
                        + STYLES.sequencedKeySet().stream().map(Identifier::getPath).collect(Collectors.joining(", "))
                        + "), not " + file.id().getPath());
            }
            if (file.argb().length == 0) {
                wrong.add("texture: no picture at " + assetPath(TEXTURE_FILES.idToFile(file.spec().texture())));
            } else {
                wrong.addAll(file.spec().problems(file.sheetWidth(), file.sheetHeight()));
            }
            if (wrong.isEmpty()) {
                loaded.put(file.id(), new Skin(file.id(), file.spec(), file.sheetWidth(), file.sheetHeight(), file.argb()));
            } else {
                wrong.forEach(problem -> problems.accept(where + problem));
            }
        }
        Map<Identifier, SkinStyle> styles = new HashMap<>();
        loaded.forEach((id, skin) -> styles.put(id, new SkinStyle(skin)));
        List<Skin> pickable = loaded.values().stream()
                .filter(skin -> skin.spec().playerChoice() && !skin.id().getNamespace().equals(Barks.MOD_ID))
                .sorted(Comparator.comparing(Skin::id, ID_ORDER))
                .toList();
        List<Rule> ordered = rules.stream()
                .sorted(Comparator.comparingInt(LoadedRule::packOrder).reversed().thenComparing(LoadedRule::id, ID_ORDER))
                .map(file -> Rule.of(file.rule()))
                .toList();
        return new Skins(Map.copyOf(loaded), Map.copyOf(styles), pickable, ordered, 0);
    }

    /**
     * Gives a loaded skin.
     *
     * @param id the skin's id
     * @return the skin, or none when no pack gives a skin of that id that loaded
     */
    public Optional<Skin> skin(Identifier id) {
        return Optional.ofNullable(skins.get(id));
    }

    /**
     * Gives a loaded skin's look. It runs for each bubble on every frame ({@link SkinChoice}), so it makes nothing.
     *
     * @param id the skin's id
     * @return the one look this snapshot made for the skin, or null when no pack gives a skin of that id that loaded
     */
    @Nullable SkinStyle skinStyle(Identifier id) {
        return styles.get(id);
    }

    /**
     * Gives the skins that join the player's style list after the eight styles: those whose file doesn't set
     * {@code player_choice} to false. A redraw of a style ({@code barks:<style>}) is never one of them, as it is picked as
     * that style.
     *
     * @return the skins by id, by namespace and then by path
     */
    public List<Skin> pickable() {
        return pickable;
    }

    /**
     * Gives the look a pack's rule gives an entity's bubbles.
     *
     * @param entity the speaker
     * @return the look of the first rule that holds the entity's type or one of its tags, which may be a built-in style's id
     *         or a skin no pack gives; none when no rule holds the entity
     */
    public Optional<Identifier> ruleFor(Entity entity) {
        return ruleFor(BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()), entity::is);
    }

    /**
     * Gives the look a pack's rule gives an entity type, from the highest pack's rules down. It runs for each bubble on
     * every frame, so it makes nothing on the way: no list walk makes an iterator, and the answer is the rule's own.
     *
     * @param type  the entity type's id
     * @param inTag whether the entity is in an entity type tag
     * @return the look of the first rule that holds the type or a tag the entity is in, or none
     */
    Optional<Identifier> ruleFor(Identifier type, Predicate<TagKey<EntityType<?>>> inTag) {
        for (int r = 0; r < rules.size(); r++) {
            Rule rule = rules.get(r);
            if (rule.types().contains(type)) {
                return rule.look();
            }
            List<TagKey<EntityType<?>>> tags = rule.tags();
            for (int t = 0; t < tags.size(); t++) {
                if (inTag.test(tags.get(t))) {
                    return rule.look();
                }
            }
        }
        return Optional.empty();
    }

    /**
     * Gives the current skins and rules.
     *
     * @return the snapshot, which never changes; one with no skins and no rules until the resources first load
     */
    public static Skins current() {
        return current;
    }

    /**
     * Makes a snapshot the current skins and rules, one {@link #generation} on from the last. What {@link #current} then
     * gives is a copy of the snapshot with that generation, holding the same {@link Skin} and {@link SkinStyle} objects.
     *
     * @param skins the new snapshot
     */
    public static synchronized void set(Skins skins) {
        current = new Skins(skins.skins, skins.styles, skins.pickable, skins.rules, current.generation + 1);
    }

    /**
     * Gives how many times skins were {@link #set} up to this snapshot, so a renderer that drew the last skins can tell they
     * changed.
     *
     * @return 1 for the first snapshot set, 2 for the next, and so on; 0 for the empty one before the first, or for one
     *         {@link #build} made that was never set
     */
    public long generation() {
        return generation;
    }

    /**
     * Gives a built-in style's id, as rules, lines and redraws name it.
     *
     * @param kind the style
     * @return {@code barks:} and the style's name in lower case, like {@code barks:parchment}
     */
    static Identifier styleId(BubbleStyleKind kind) {
        return STYLE_IDS[kind.ordinal()];
    }

    /**
     * Gives the built-in style an id names.
     *
     * @param id a look's id
     * @return the style whose {@link #styleId} it is, or none for any other id
     */
    static Optional<BubbleStyleKind> style(Identifier id) {
        return Optional.ofNullable(styleNamed(id));
    }

    /**
     * {@link #style}, as null for an id that names no style. A bubble's look asks it on every frame, so it makes nothing.
     *
     * @param id a look's id
     * @return the style whose {@link #styleId} it is, or null for any other id
     */
    static @Nullable BubbleStyleKind styleNamed(Identifier id) {
        return STYLES.get(id);
    }

    /** Maps each built-in style's id to the style, in the list's order. */
    private static SequencedMap<Identifier, BubbleStyleKind> styles() {
        SequencedMap<Identifier, BubbleStyleKind> styles = new LinkedHashMap<>();
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            styles.put(styleId(kind), kind);
        }
        return Collections.unmodifiableSequencedMap(styles);
    }

    /** Names a skin file as a problem line does, with its pack (see {@link DataProblems#file}). */
    static String skinFile(Identifier id, String pack) {
        return DataProblems.file(assetPath(SKIN_FILES.idToFile(id)), pack);
    }

    /** Names a rule file as a problem line does, with its pack (see {@link DataProblems#file}). */
    static String ruleFile(Identifier id, String pack) {
        return DataProblems.file(assetPath(RULE_FILES.idToFile(id)), pack);
    }

    /**
     * Gives where a client resource is in its pack.
     *
     * @param location the resource's location, like {@code mypack:textures/barks/sign.png}
     * @return like {@code assets/mypack/textures/barks/sign.png}
     */
    static String assetPath(Identifier location) {
        return "assets/" + location.getNamespace() + "/" + location.getPath();
    }
}
