package net.slk.barks.core.markup;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import net.slk.barks.core.markup.ValueTags.Shown;
import net.slk.barks.core.markup.ValueTags.Use;
import net.slk.barks.core.markup.ValueTags.ValueTag;
import net.slk.barks.core.network.BarksProtocol;
import org.jspecify.annotations.Nullable;

/** Parses inline effect tags out of styled text. Pure Java, usable on server and client. */
public final class BarkMarkup {
    /** Emphasis: the span grows as the line is typed. */
    public static final String EM = "barks:em";
    /** Wave: letters bob up and down in turn. */
    public static final String WAVE = "barks:wave";
    /** Hop: letters jump in turn. */
    public static final String HOP = "barks:hop";
    /** Shake: letters jolt about at random. */
    public static final String SHAKE = "barks:shake";
    /** Shiver: letters tremble in small quick steps. The {@code <tremble>} tag is the same effect. */
    public static final String SHIVER = "barks:shiver";
    /** Droop: letters sag downward. */
    public static final String DROOP = "barks:droop";
    /** Wobble: letters sway from side to side. */
    public static final String WOBBLE = "barks:wobble";
    /** Pulse: letters swell and shrink together. */
    public static final String PULSE = "barks:pulse";

    /**
     * Every tag name this version's parser knows. A server lists these in its hello so a client can tell new tags from typos.
     * Later versions may add names. The namespaces a mod can't use are {@link #RESERVED_NAMESPACES}, which stay as they are.
     */
    public static final Set<String> TAG_NAMES = tagNames();

    /**
     * The namespaces no mod may register a tag, a tag effect or a value under: {@code barks} and the names of Barks's 1.0
     * tags. The set is fixed, while {@link #TAG_NAMES} may grow: a tag a later Barks adds never reserves its name, so a
     * namespace a mod can use on 1.0 stays usable on every 1.x. Where a later tag's name is a mod's namespace, the mod's
     * whole name is read first: its tag, its tag effect, and its value in {@code <task:NS:PATH>}.
     */
    public static final Set<String> RESERVED_NAMESPACES = Set.of("barks", "em", "b", "i", "u", "st", "obf", "key", "wave", "hop",
            "shake", "shiver", "tremble", "droop", "wobble", "pulse", "pause", "speed", "item", "achievement", "quest", "character",
            "danger", "place", "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
            "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white", "rainbow", "gradient", "next", "cut",
            "enchanted", "player", "count", "kills", "stat", "score", "level", "value", "task");

    /**
     * The most glyphs a line has. Once a line has this many, the parser adds no more and stops reading, so no line, however
     * long and however often it repeats a value, makes a reader's game build more. A bubble 140 pixels wide shows far fewer
     * ({@code BubbleLayout.MAX_ROWS} rows), and a picture, a mark or a countdown counts as one glyph.
     */
    public static final int MAX_GLYPHS = 4096;
    /**
     * The most spans a line has open at once. A tag that would open one more shows as text, as an unknown tag does, but isn't
     * reported as unknown, as it is known.
     */
    public static final int MAX_OPEN_SPANS = 64;
    /**
     * The most a line reads of its text and markup values, its value tags' together, each run and each character counting one.
     * A markup value whose tags show no glyphs never fills a line, so a line that repeats one would be read again for each
     * tag; at a value that would pass this, the parse stops reading, as it does at {@link #MAX_GLYPHS}. A stock server cuts a
     * value to 256 characters, so a line reaches it only with about a thousand tags of a long value.
     */
    private static final int MAX_VALUE_READ = MAX_GLYPHS * 64;

    /** An item id's namespace and path, as Minecraft allows them. The value tags' ids use them too. */
    static final Pattern NAMESPACE = Pattern.compile("[a-z0-9_.-]+");
    static final Pattern PATH = Pattern.compile("[a-z0-9_./-]+");
    /** A key mapping's name, such as {@code key.inventory}. */
    private static final Pattern MAPPING = Pattern.compile("[A-Za-z0-9_.-]+");
    /** An exact colour's tag name: {@code #} and six hex digits, in either case. */
    private static final Pattern EXACT = Pattern.compile("#[0-9A-Fa-f]{6}");
    /** The paint of an item's words. */
    private static final Paint ITEM = new Paint.Kind(TagKind.ITEM);
    /** The paint of an advancement's title. */
    private static final Paint ACHIEVEMENT = new Paint.Kind(TagKind.ACHIEVEMENT);
    /** A rainbow span's colour; each of its glyphs gets its own index. */
    private static final Paint RAINBOW = new Paint.Rainbow(0);
    /**
     * The tags a markup value can't hold besides the value tags and a title: those about the line's parts and its timing. A
     * value is one reader's, and each of them is the whole line's.
     */
    private static final Set<String> NOT_IN_A_VALUE = Set.of("next", "cut", "pause", "speed");

    private BarkMarkup() {}

    /**
     * Returns whether a namespace is reserved for Barks, so that no mod may register a tag, a tag effect or a value under it.
     *
     * @param namespace the namespace, such as {@code mymod}
     * @return whether {@link #RESERVED_NAMESPACES} holds it
     */
    public static boolean isReservedNamespace(String namespace) {
        return RESERVED_NAMESPACES.contains(namespace);
    }

    private static Set<String> tagNames() {
        Set<String> names = new HashSet<>(List.of(
                "em", "b", "i", "u", "st", "obf", "key", "wave", "hop", "shake", "shiver", "tremble", "droop", "wobble", "pulse", "pause", "speed", "rainbow",
                "gradient", "next", "cut", "enchanted"));
        names.addAll(ValueTags.NAMES);
        for (TagKind kind : TagKind.values()) {
            names.add(kind.tagName());
        }
        for (NamedColor color : NamedColor.values()) {
            names.add(color.tagName());
        }
        return Set.copyOf(names);
    }

    /** Returns the text style flag a style tag's name stands for, or 0. */
    private static int styleFlag(String name) {
        return switch (name) {
            case "b" -> TextStyler.BOLD;
            case "i" -> TextStyler.ITALIC;
            case "u" -> TextStyler.UNDERLINED;
            case "st" -> TextStyler.STRIKETHROUGH;
            case "obf" -> TextStyler.OBFUSCATED;
            case "enchanted" -> TextStyler.ENCHANTED;
            default -> 0;
        };
    }

    private static String effectFor(String name) {
        return switch (name) {
            case "em" -> EM;
            case "wave" -> WAVE;
            case "hop" -> HOP;
            case "shake" -> SHAKE;
            case "shiver", "tremble" -> SHIVER;
            case "droop" -> DROOP;
            case "wobble" -> WOBBLE;
            case "pulse" -> PULSE;
            default -> null;
        };
    }

    /**
     * Parses the runs as one line, for its text and timing only: {@code <b>} is taken out but leaves the style as it was,
     * and every item is unknown. Tags may span run boundaries. An unknown tag stays in the text and is reported.
     *
     * @param runs the styled text
     * @param <S>  the style type
     * @return the parsed line
     */
    public static <S> ParsedLine<S> parse(List<StyledRun<S>> runs) {
        return parse(runs, MarkupContext.plain());
    }

    /**
     * Parses the runs as one line. Tags may span run boundaries. Bold is a look, not an effect: a character inside
     * {@code <b>} gets the style {@code bold} makes of its run's style, and no effect id. An unknown tag stays in the
     * text and is reported.
     *
     * @param runs the styled text
     * @param bold makes a style bold
     * @param <S>  the style type
     * @return the parsed line
     */
    public static <S> ParsedLine<S> parse(List<StyledRun<S>> runs, UnaryOperator<S> bold) {
        return parse(runs, bold, Set.of());
    }

    /**
     * Parses the runs as one line, like {@link #parse(List, UnaryOperator)}, but quietly drops the tags a newer server
     * knows, as {@link #parse(List, MarkupContext)} describes.
     *
     * @param runs    the styled text
     * @param bold    makes a style bold
     * @param dropped the tag names the server listed, whose tags are dropped when this client does not know them
     * @param <S>     the style type
     * @return the parsed line
     */
    public static <S> ParsedLine<S> parse(List<StyledRun<S>> runs, UnaryOperator<S> bold, Set<String> dropped) {
        TextStyler<S> styler = (style, styles) -> (styles & TextStyler.BOLD) != 0 ? bold.apply(style) : style;
        return parse(runs, MarkupContext.<S>plain().withStyler(styler).withDropped(dropped));
    }

    /**
     * Parses the runs as one line, with what the context knows. Tags may span run boundaries. A closing tag closes the
     * innermost open span it matches, and a span left open runs to the end of the line. Text styles are a look, not an
     * effect: a character inside {@code <b>} gets the style the context's styler makes of its run's style, and no effect id.
     *
     * <p>Colour tags give their glyphs a {@link Paint}, and the innermost open colour wins: the six kinds, such as
     * {@code <danger>} (an item tag is the item kind); Minecraft's 16 named colours, such as {@code <gold>}; exact colours,
     * {@code <#rrggbb>}, closed by {@code </#rrggbb>} naming the same colour; {@code <rainbow>}, whose glyphs count their
     * place in it from 0; and {@code <gradient:a:b>}, with two ends that are each a colour name or {@code #rrggbb}, whose
     * glyphs go from 0 at its first to 1 at its last. Every glyph of a rainbow or a gradient counts, those an inner colour
     * paints included. A picture takes no colour.
     *
     * <p>A mod's tag, such as {@code <mymod:technique>}, is looked up by its whole name before any other, and gives its
     * span the colour and text styles the context lists for it.
     *
     * <p>A mod's tag effect, such as {@code <mymod:creep>}, is looked up next, by its id, the tag up to its second colon. Its
     * arguments, as in {@code <mymod:creep:2:0.5>}, are each a finite number, and set the settings the context lists for it
     * in order; those past them are ignored, and one that is no number shows the tag as text and reports it. Each glyph of
     * its span has the effect in {@link Glyph#tagEffects()}, outermost first. Its closing tag names the id, and any arguments
     * on it are ignored. Like a mod's tag, it doesn't close itself.
     *
     * <p>{@code <enchanted>} is a text style too. {@code <cut>} takes nothing out of the text and marks where a cut in
     * lands, as {@link ParsedLine#cutAt()}; only the first counts. {@link LineParts#split} cuts a line at each {@code <next>}
     * before the parts are parsed, so one that reaches the parser is stray, in a reader's translation of a line the server
     * didn't cut there: it is a space, so the words either side don't run together.
     *
     * <p>{@code <i>}, {@code <u>}, {@code <st>} and {@code <obf>} are text styles like {@code <b>}, and add up over every open
     * span. {@code <key:mapping>} shows the name of the player's key for that mapping, one letter on a server, and has no
     * closing tag; a mapping the context doesn't know is shown as text and reported.
     *
     * <p>An item tag names an item as {@code namespace:path}, which may be followed by {@code :small} or {@code :large}.
     * {@code <item:id>words</item>} shows the item's picture after its words, where the span closes, or at the end of the
     * line if it never does. {@code <item:id/>} shows the item's name, then its picture; it and the advancement title
     * below are the only tags that close themselves. A picture is large if the line says so, or if the context lists the
     * item and the line doesn't say small. An item the context doesn't know is reported and has no picture: its words
     * show, or the word-less form shows its id. A plain {@code <item>} has no picture.
     *
     * <p>Value tags show the reader's own values, as the context gives them, and none has a closing tag: {@code <player>},
     * the reader's name; {@code <count:id>}, how many of an item they carry; {@code <kills:mob>}, how many of a mob they have
     * killed; {@code <stat:type:stat>}, any of their statistics, its type and itself each an id; {@code <score:objective>},
     * their score; {@code <level>}, their experience level; and {@code <value:name>}, a mod's value. Each counted one may
     * end in a goal, a whole number from 1, as in {@code <count:minecraft:diamond:3>}, and then shows a count such as
     * {@code 2/3}, never past the goal. {@code <achievement:id/>} shows an advancement's title in the achievement kind, or,
     * for an advancement that doesn't exist or has no title, its id, reported in {@link ParsedLine#unknownTags()}. A text
     * value's text is never read as tags: each of its runs keeps its own style laid over the style of the text around the
     * tag ({@link TextStyler#over}), and takes the moves, text styles and colour around it. A markup value's runs are laid
     * over it the same way, and then read as tags where the value tag stands, inside the spans open around it: a closing tag
     * in it closes only a span it opened, and is otherwise reported as a stray one; every span it opens ends where it ends;
     * and a tag it can't hold ({@link #refusedInValue(String)}) shows as text, and isn't reported.
     *
     * <p>{@code <task:…>} shows a task's mark: ✔ in green once done, the count in yellow until then, or ○ in grey for a task
     * with no count. It names a counted one with its goal, such as {@code <task:level:30>}, an advancement, as
     * {@code <task:achievement:id>}, or a mod's value, as {@code <task:name>}. A mark and a countdown are each one glyph,
     * {@link Glyph#OBJECT} with a {@link Label}: a mark takes its own colour, and a countdown the colour around it.
     *
     * <p>Each value a tag shows is reported in {@link ParsedLine#valueRefs()}. A value the context doesn't have shows
     * {@code ?}, or a pending mark for a task, and is reported in {@link ParsedLine#missingValues()}. A value of the wrong
     * kind for its tag shows the tag as text and is reported, as a broken argument is.
     *
     * <p>An unknown tag, a broken argument, a stray closing tag or any other tag that closes itself stays in the text and
     * is reported, unless the context drops it: a tag that is not one of {@link #TAG_NAMES} and whose whole name, or any
     * part of it before a colon, is one of the context's dropped names is taken out of the text without being reported, so
     * its content shows as plain text. Barks's own names are never dropped. A later release that gives a known tag a new
     * argument form must raise the protocol of lines that use it, because this parser shows an unknown form as text.
     *
     * <p>A line is bounded, so no line a server sends can make a reader's game build without end: it has at most
     * {@link #MAX_GLYPHS} glyphs, and the parse stops reading once it has them, or at a value that would take what it has
     * read of its text and markup values past 262,144, each run and each character counting one; and at most
     * {@link #MAX_OPEN_SPANS} spans are open at once, a tag that would open one more, and its closing tag, showing as text
     * without being reported.
     *
     * @param runs    the styled text
     * @param context what the parser is told: the styler, the dropped names, the mod tags, the tag effects, the large items,
     *                the item and key names, and the reader's values
     * @param <S>     the style type
     * @return the parsed line
     */
    public static <S> ParsedLine<S> parse(List<StyledRun<S>> runs, MarkupContext<S> context) {
        Parser<S> line = new Parser<>(context);
        return line.end(line.read(runs));
    }

    /**
     * Parses a markup value alone, as {@link #parse(List, MarkupContext)} reads one where its value tag stands: a tag a value
     * can't hold shows as text, and every span it opens ends at its end. It is for the server, which sends a reader on an
     * older Barks the value's words.
     *
     * @param runs    the value's text, as styled runs
     * @param context what the parser is told; its values are never asked, as a value holds no value tags
     * @param <S>     the style type
     * @return the parsed value
     */
    public static <S> ParsedLine<S> parseValue(List<StyledRun<S>> runs, MarkupContext<S> context) {
        Parser<S> value = new Parser<>(context);
        value.valueFloor = 0;
        return value.end(value.read(runs));
    }

    /**
     * Returns the names of the tags in a markup value that it can't hold, which show as text in it: the value tags, among them
     * {@code <task:…>} and the title, and {@code <next>}, {@code <cut>}, {@code <pause>} and {@code <speed>}. It knows no
     * mod's tags, so it would list a mod's tag whose namespace is one of these names, which a parse that knows the tag shows;
     * none can be today, as each of them is in {@link #RESERVED_NAMESPACES}.
     *
     * @param markup the value's text, in the server's translation
     * @return the names, each once, in the order the value has them
     */
    public static Set<String> refusedInValue(String markup) {
        Parser<Object> value = new Parser<>(MarkupContext.plain());
        value.valueFloor = 0;
        value.read(List.of(new StyledRun<>(markup, null)));
        return Collections.unmodifiableSet(value.refused);
    }

    /**
     * Whether a markup value can't hold a tag: a value tag, a title, or one about the line's parts or timing. It is asked only
     * after a mod's tags and tag effects are looked up by their whole names, so a name added here outside
     * {@link #RESERVED_NAMESPACES} never refuses a mod's {@code <ns:thing>} in a value.
     */
    private static boolean isRefusedInValue(String name, boolean closing, boolean selfClosing) {
        if (closing) {
            return false;
        }
        return selfClosing ? name.equals(TagKind.ACHIEVEMENT.tagName())
                : ValueTags.NAMES.contains(name) || NOT_IN_A_VALUE.contains(name);
    }

    /**
     * A tag's span, open from its tag until the closing tag that matches it, or the end of the line.
     *
     * @param match     what a closing tag must name to close it: the tag's name, or for a move its effect id, so that
     *                  either of a move's names closes it, or for an exact colour its name in lower case, or for a tag
     *                  effect its id
     * @param effect    the move it gives its glyphs, or {@code null}
     * @param styles    the text styles it gives its glyphs, as {@link TextStyler} flags
     * @param picture   the picture it adds where it closes, or {@code null}
     * @param color     the colour it gives its glyphs, or {@code null}: for a rainbow {@link #RAINBOW}, and for a gradient
     *                  its ends, each glyph's place filled in when it closes
     * @param first     the index of the first glyph added while it is open
     * @param tagEffect the mod's tag effect it gives its glyphs, or {@code null}
     */
    private record Span(String match, @Nullable String effect, int styles, @Nullable Picture picture, @Nullable Paint color,
            int first, @Nullable TagEffect tagEffect) {
        /** A span that gives no tag effect. */
        Span(String match, @Nullable String effect, int styles, @Nullable Picture picture, @Nullable Paint color, int first) {
            this(match, effect, styles, picture, color, first, null);
        }
    }

    /** A line being parsed: its glyphs so far, and the spans open where the parse has reached. */
    private static final class Parser<S> {
        private final MarkupContext<S> context;
        private final List<Glyph<S>> glyphs = new ArrayList<>();
        /** The span whose colour each glyph took, or null; a gradient fills in its glyphs' places from it when it closes. */
        private final List<@Nullable Span> painters = new ArrayList<>();
        private final Set<String> unknownTags = new LinkedHashSet<>();
        private final Set<String> unknownItems = new LinkedHashSet<>();
        private final Set<ValueRef> valueRefs = new LinkedHashSet<>();
        private final Set<ValueRef> missingValues = new LinkedHashSet<>();
        /** The open spans, outermost first. */
        private final List<Span> open = new ArrayList<>();
        /**
         * What the open spans give a glyph: their moves, their tag effects outermost first, their text styles as flags, and
         * the innermost colour's span.
         */
        private Set<String> effects = Set.of();
        private List<TagEffect> tagEffects = List.of();
        private int styles;
        private @Nullable Span painter;
        private int pending;
        /** The glyph index of the first {@code <cut>}, or -1. */
        private int cutAt = -1;
        /**
         * While a markup value is read, the number of spans open around its tag, which it can't close; -1 outside one. A value
         * can't hold a value tag, so values never nest.
         */
        private int valueFloor = -1;
        /** The names of the tags a markup value held that it can't, which showed as text. */
        private final Set<String> refused = new LinkedHashSet<>();
        private float weight = 1f;
        private boolean hasMarkup;
        private boolean undegradable;
        /**
         * Whether the tag being read is past the open spans' cap, so it shows as text, unreported: one that would have opened a
         * span past {@link #MAX_OPEN_SPANS}, or the closing tag of one that couldn't.
         */
        private boolean spanRefused;
        /**
         * How many spans that couldn't open, past {@link #MAX_OPEN_SPANS}, still wait for their closing tag, by what that tag
         * must name. A markup value's own are counted apart, and end with it, as the spans it opens do.
         */
        private Map<String, Integer> refusedOpen = new HashMap<>();
        /** What the line has read of its values so far, each run and each character counting one: up to {@link #MAX_VALUE_READ}. */
        private long valueRead;
        /** Whether a value would have passed {@link #MAX_VALUE_READ}, so the parse reads no further. */
        private boolean stopped;

        Parser(MarkupContext<S> context) {
            this.context = context;
        }

        /** Whether the line has {@link #MAX_GLYPHS} glyphs, so the parse adds no more and reads no further. */
        private boolean full() {
            return glyphs.size() >= MAX_GLYPHS;
        }

        /** Whether the parse reads no further: the line is full, or its values reached {@link #MAX_VALUE_READ}. */
        private boolean done() {
            return stopped || full();
        }

        /**
         * Reads runs' letters and tags where the parse has reached, until it is done. Tags may span run boundaries. Returns the
         * style of the last character of the runs, or {@code null} if there was none.
         */
        @Nullable S read(List<StyledRun<S>> runs) {
            List<Integer> cps = new ArrayList<>();
            List<S> styles = new ArrayList<>();
            for (StyledRun<S> run : runs) {
                run.text().codePoints().forEach(cp -> {
                    cps.add(cp);
                    styles.add(run.style());
                });
            }
            int i = 0;
            int n = cps.size();
            while (i < n && !done()) {
                int cp = cps.get(i);
                if (cp == '\\' && i + 1 < n && cps.get(i + 1) == '<') {
                    escaped(styles.get(i + 1));
                    i += 2;
                    continue;
                }
                if (cp == '<') {
                    int end = -1;
                    for (int j = i + 1; j < n; j++) {
                        int c = cps.get(j);
                        if (c == '<') {
                            break;
                        }
                        if (c == '>') {
                            end = j;
                            break;
                        }
                    }
                    if (end > 0) {
                        StringBuilder sb = new StringBuilder();
                        for (int j = i + 1; j < end; j++) {
                            sb.appendCodePoint(cps.get(j));
                        }
                        if (!tag(sb.toString(), styles.get(i))) {
                            for (int j = i; j <= end && !full(); j++) {
                                letter(cps.get(j), styles.get(j));
                            }
                        }
                        i = end + 1;
                        continue;
                    }
                }
                letter(cp, styles.get(i));
                i++;
            }
            return n == 0 ? null : styles.get(n - 1);
        }

        /** Adds a letter where the parse has reached. */
        void letter(int cp, S style) {
            add(cp, style, null, null);
        }

        /** Adds a text's letters where the parse has reached, each sharing an atom if one is given, until the line is full. */
        private void letters(String text, S style, @Nullable Atom atom) {
            for (int k = 0; k < text.length() && !full(); ) {
                int cp = text.codePointAt(k);
                add(cp, style, atom, null);
                k += Character.charCount(cp);
            }
        }

        /** Adds the {@code <} of an escaped {@code \<}, which shows as a letter. */
        void escaped(S style) {
            letter('<', style);
            hasMarkup = true;
        }

        /**
         * Reads a tag, given its body between the brackets. Returns whether it was consumed, as a tag this parser knows or
         * as one the context drops; if not, the caller keeps it as text, and it is reported, unless it is a known tag that
         * would have opened a span past {@link #MAX_OPEN_SPANS}, or the closing tag of one.
         */
        boolean tag(String body, S style) {
            spanRefused = false;
            boolean closing = body.startsWith("/");
            String inner = closing ? body.substring(1) : body;
            boolean selfClosing = !closing && inner.endsWith("/");
            if (selfClosing) {
                inner = inner.substring(0, inner.length() - 1);
            }
            int colon = inner.indexOf(':');
            String name = colon < 0 ? inner : inner.substring(0, colon);
            String arg = colon < 0 ? null : inner.substring(colon + 1);

            // A mod's tag and tag effect come first, by their whole names, even in a value: a name a value refuses that a
            // later Barks adds outside the reserved ones may be a mod's namespace.
            if (modTag(inner, closing, selfClosing, style)) {
                hasMarkup = true;
                return true;
            }
            if (spanRefused) {
                return false; // a known tag past the open spans' cap, or its close: text, but no unknown tag, and never dropped
            }
            if (effectTag(inner, closing, selfClosing, style)) {
                hasMarkup = true;
                return true;
            }
            if (spanRefused) {
                return false;
            }
            if (valueFloor >= 0 && isRefusedInValue(name, closing, selfClosing)) {
                refused.add(name); // the server warns of it, once for the value's name: it is no unknown tag
                return false;
            }
            if (known(inner, name, arg, closing, selfClosing, style)) {
                hasMarkup = true;
                return true;
            }
            if (spanRefused) {
                return false;
            }
            if (isDropped(inner, name, context.dropped())) {
                hasMarkup = true;
                return true;
            }
            if (!name.isEmpty()) {
                unknownTags.add(name);
            }
            return false;
        }

        /**
         * Acts on a mod tag, found by its whole name before anything else: it opens a span with its colour and styles, and
         * a closing tag closes it.
         */
        private boolean modTag(String inner, boolean closing, boolean selfClosing, S style) {
            TagLook look = selfClosing ? null : context.modTags().get(inner);
            if (look == null) {
                return false;
            }
            if (closing) {
                return close(inner, style);
            }
            return open(new Span(inner, null, look.styles(), null, look.paint(), glyphs.size()));
        }

        /**
         * Acts on a mod's tag effect, found by its id, the tag up to its second colon: an opening tag's arguments, each a
         * finite number, set the effect's settings in the order the context lists them, those past them ignored, and its
         * span gives its glyphs the effect; a closing tag closes the innermost span of that id, whatever its arguments. One
         * that closes itself, or has an argument that is no number, is not a tag.
         */
        private boolean effectTag(String inner, boolean closing, boolean selfClosing, S style) {
            int colon = inner.indexOf(':');
            if (selfClosing || colon < 0) {
                return false;
            }
            int second = inner.indexOf(':', colon + 1);
            String id = second < 0 ? inner : inner.substring(0, second);
            List<String> names = context.effectTags().get(id);
            if (names == null) {
                return false;
            }
            if (closing) {
                return close(id, style);
            }
            String[] args = second < 0 ? new String[0] : inner.substring(second + 1).split(":", -1);
            Map<String, Float> settings = new LinkedHashMap<>();
            for (int i = 0; i < args.length; i++) {
                Float value = parseSetting(args[i]);
                if (value == null) {
                    return false;
                }
                if (i < names.size()) {
                    settings.put(names.get(i), value);
                }
            }
            return open(new Span(id, null, 0, null, null, glyphs.size(), new TagEffect(id, settings)));
        }

        /** Acts on a tag this parser knows, and returns whether it was one. */
        private boolean known(String inner, String name, @Nullable String arg, boolean closing, boolean selfClosing, S style) {
            if (selfClosing) {
                return switch (name) {
                    case "item" -> arg != null && wordlessItem(arg, style);
                    case "achievement" -> valueTag(inner, true, style);
                    default -> false;
                };
            }
            String effect = effectFor(name);
            if (effect != null && arg == null) {
                if (closing) {
                    return close(effect, style);
                }
                return open(new Span(effect, effect, 0, null, null, glyphs.size()));
            }
            int flag = arg == null ? styleFlag(name) : 0;
            if (flag != 0) {
                if (closing) {
                    return close(name, style);
                }
                return open(new Span(name, null, flag, null, null, glyphs.size()));
            }
            if (name.equals("key") && !closing && arg != null) {
                return key(arg, style);
            }
            if (!closing && ValueTags.NAMES.contains(name)) {
                return valueTag(inner, false, style);
            }
            if (name.equals("item")) {
                if (closing) {
                    return arg == null && close("item", style);
                }
                return openItem(arg);
            }
            if (closing) {
                if (arg == null && (name.equals("gradient") || color(name, null) != null)) {
                    return close(colorMatch(name), style);
                }
            } else {
                Paint color = color(name, arg);
                if (color != null) {
                    if (!open(new Span(colorMatch(name), null, 0, null, color, glyphs.size()))) {
                        return false;
                    }
                    if (color instanceof Paint.Exact) {
                        undegradable = true; // 0.6 can't drop it: no list of names covers every exact colour
                    }
                    return true;
                }
            }
            if (!closing && arg == null && name.equals("next")) {
                // The line is cut at <next> before it is parsed; a stray one, in a translation the server's line isn't cut like,
                // is a space, so the words either side of it don't run together.
                letter(' ', style);
                return true;
            }
            if (!closing && arg == null && name.equals("cut")) {
                if (cutAt < 0) {
                    cutAt = glyphs.size();
                }
                return true;
            }
            if (!closing && name.equals("pause") && arg != null) {
                Integer ticks = parsePause(arg);
                if (ticks != null) {
                    pending = (int) Math.min((long) pending + ticks, Integer.MAX_VALUE);
                    return true;
                }
            } else if (!closing && name.equals("speed") && arg != null) {
                Float speed = parseSpeed(arg);
                if (speed != null) {
                    weight = 1f / speed;
                    return true;
                }
            }
            return false;
        }

        /**
         * Shows a key's name in the reader's game, every glyph of it sharing one atom, and takes the look around it. A
         * mapping the context doesn't know is not a tag.
         */
        private boolean key(String mapping, S style) {
            if (!MAPPING.matcher(mapping).matches()) {
                return false;
            }
            Optional<String> name = context.keys().name(mapping);
            if (name.isEmpty()) {
                return false;
            }
            undegradable = true;
            letters(name.get(), style, new Atom.Key(mapping));
            return true;
        }

        /**
         * Shows a value tag's value, as the context gives it for the reader, and records what it names, and whether its value
         * was missing. A broken tag, or a value of the wrong kind for it, is not a tag.
         */
        private boolean valueTag(String inner, boolean selfClosing, S style) {
            Optional<ValueTag> read = ValueTags.read(inner, selfClosing);
            if (read.isEmpty()) {
                return false;
            }
            ValueTag tag = read.get();
            Filled<S> filled = context.values().value(tag.ref());
            if (!value(tag, ValueTags.shown(tag, filled), style)) {
                return false;
            }
            if (filled instanceof Filled.Broken) {
                // A title whose advancement doesn't exist or has no title shows its id, and is reported as a broken tag is.
                unknownTags.add(TagKind.ACHIEVEMENT.tagName());
                return true;
            }
            valueRefs.add(tag.ref());
            if (filled instanceof Filled.Missing) {
                missingValues.add(tag.ref());
            }
            return true;
        }

        /**
         * Adds what a value tag shows: letters, a text value's runs, a markup value read as tags, a label glyph or {@code ?},
         * each taking the look around it, and a title painted the achievement kind, until the line is full. Returns false,
         * adding nothing, when it shows as text, as a title does past the open spans' cap. A text or markup value is charged to
         * {@link #MAX_VALUE_READ} by its runs and characters before it is read; at one that would pass it, nothing is added and
         * the parse reads no further.
         */
        private boolean value(ValueTag tag, Shown<S> shown, S style) {
            if (shown instanceof Shown.AsText) {
                return false;
            }
            long size = switch (shown) {
                case Shown.Runs<S> runs -> size(runs.runs());
                case Shown.Markup<S> markup -> size(markup.runs());
                default -> 0;
            };
            if (size > MAX_VALUE_READ - valueRead) {
                stopped = true; // read no more of the line: a value that shows nothing would otherwise be read again for every tag
                return true;
            }
            valueRead += size;
            if (tag.use() == Use.TITLE
                    && !openSpan(new Span(TagKind.ACHIEVEMENT.tagName(), null, 0, null, ACHIEVEMENT, glyphs.size()))) {
                return false;
            }
            switch (shown) {
                case Shown.Letters<S> letters -> letters(letters.text(), style, null);
                // Each run's own style goes over the style the tag sits in, as an older reader's filled-in text has it.
                case Shown.Runs<S> runs -> {
                    for (StyledRun<S> run : runs.runs()) {
                        if (full()) {
                            break;
                        }
                        letters(run.text(), context.styler().over(run.style(), style), null);
                    }
                }
                case Shown.Markup<S> markup -> markupValue(markup.runs(), style);
                case Shown.Mark<S> mark -> addLabel(new Label.Fixed(mark.text()), new Paint.Named(mark.color()), style);
                case Shown.Ticking<S> ticking -> addLabel(new Label.Countdown(ticking.ticksLeft()), null, style);
                case Shown.Unknown<S> _ -> letter('?', style);
                case Shown.AsText<S> _ -> throw new IllegalStateException("A value shown as text adds no glyphs");
            }
            if (tag.use() == Use.TITLE) {
                closeSpan(TagKind.ACHIEVEMENT.tagName(), style);
            }
            return true;
        }

        /** What reading a value's runs costs: one for each run and each character. */
        private static long size(List<? extends StyledRun<?>> runs) {
            long size = runs.size();
            for (StyledRun<?> run : runs) {
                size += run.text().length();
            }
            return size;
        }

        /**
         * Reads a markup value's runs as tags where its value tag stands, inside the spans open around it, each run's own style
         * laid over the style the tag sits in. A closing tag in it closes only a span it opened, a tag it can't hold shows as
         * text, and every span it opened closes where it ends, so it can't change the line around it.
         */
        private void markupValue(List<StyledRun<S>> runs, S around) {
            List<StyledRun<S>> styled = new ArrayList<>(runs.size());
            for (StyledRun<S> run : runs) {
                styled.add(new StyledRun<>(run.text(), context.styler().over(run.style(), around)));
            }
            Map<String, Integer> lineRefused = refusedOpen;
            refusedOpen = new HashMap<>();
            valueFloor = open.size();
            S last = read(styled);
            while (open.size() > valueFloor) {
                closeAt(open.size() - 1, last == null ? around : last);
            }
            valueFloor = -1;
            refusedOpen = lineRefused;
        }

        /** Opens an item span: a plain one, or a picture span when the tag names an item this parser knows. */
        private boolean openItem(@Nullable String arg) {
            Picture picture = null;
            String unknown = null;
            if (arg != null) {
                picture = picture(arg);
                if (picture == null) {
                    return false;
                }
                if (context.items().name(picture.item()).isEmpty()) {
                    unknown = picture.item();
                    picture = null;
                }
            }
            if (!open(new Span("item", null, 0, picture, ITEM, glyphs.size()))) {
                return false;
            }
            if (unknown != null) {
                unknownItems.add(unknown);
            }
            return true;
        }

        /**
         * Shows a word-less item, as an item span of its own: its name, every glyph of it sharing one atom, then its
         * picture; or its id, if unknown.
         */
        private boolean wordlessItem(String arg, S style) {
            Picture picture = picture(arg);
            if (picture == null) {
                return false;
            }
            Optional<MarkupContext.ItemName> name = context.items().name(picture.item());
            if (!openSpan(new Span("item", null, 0, name.isPresent() ? picture : null, ITEM, glyphs.size()))) {
                return false;
            }
            undegradable = true;
            if (name.isEmpty()) {
                unknownItems.add(picture.item());
                letters(picture.item(), style, null);
            } else {
                letters(name.get().text(), style, new Atom.ItemName(name.get().translationKey(), name.get().text()));
            }
            return closeSpan("item", style);
        }

        /**
         * Reads an item tag's argument, {@code namespace:path} and an optional {@code :small} or {@code :large}, into the
         * picture it asks for, or {@code null} if it is broken. Without a size, the context says whether it is large.
         */
        private @Nullable Picture picture(String arg) {
            String[] parts = arg.split(":", -1);
            if (parts.length < 2 || parts.length > 3 || !NAMESPACE.matcher(parts[0]).matches()
                    || !PATH.matcher(parts[1]).matches()) {
                return null;
            }
            String item = parts[0] + ":" + parts[1];
            if (parts.length == 2) {
                return new Picture(item, context.largeItems().contains(item));
            }
            return switch (parts[2]) {
                case "small" -> new Picture(item, false);
                case "large" -> new Picture(item, true);
                default -> null;
            };
        }

        /**
         * Opens a span a closing tag closes, as {@link #openSpan} does. One that can't open waits for its closing tag, which
         * then shows as text, unreported, as its open did, and closes no span around it.
         */
        private boolean open(Span span) {
            if (!openSpan(span)) {
                refusedOpen.merge(span.match(), 1, Integer::sum);
                return false;
            }
            return true;
        }

        /**
         * Opens a span, unless {@link #MAX_OPEN_SPANS} are open already: then nothing opens, and the tag it was for shows as
         * text, unreported. So each tag's walk through the open spans is short, however many tags a line holds.
         */
        private boolean openSpan(Span span) {
            if (open.size() >= MAX_OPEN_SPANS) {
                spanRefused = true;
                return false;
            }
            open.add(span);
            spansChanged();
            return true;
        }

        /**
         * Acts on a closing tag: if a span that couldn't open waits for it, it shows as text, unreported, and closes nothing;
         * else it closes the matching span, as {@link #closeSpan} does.
         */
        private boolean close(String match, S style) {
            Integer waiting = refusedOpen.get(match);
            if (waiting != null) {
                if (waiting == 1) {
                    refusedOpen.remove(match);
                } else {
                    refusedOpen.put(match, waiting - 1);
                }
                spanRefused = true;
                return false;
            }
            return closeSpan(match, style);
        }

        /**
         * Closes the innermost open span that matches, of those a markup value opened while one is read: a gradient fills in
         * its glyphs' places, and a picture span adds its picture there.
         */
        private boolean closeSpan(String match, S style) {
            for (int s = open.size() - 1; s >= Math.max(valueFloor, 0); s--) {
                if (open.get(s).match().equals(match)) {
                    closeAt(s, style);
                    return true;
                }
            }
            return false;
        }

        /** Closes the open span at an index: a gradient fills in its glyphs' places, and a picture span adds its picture. */
        private void closeAt(int index, S style) {
            Span span = open.remove(index);
            spansChanged();
            spread(span);
            if (span.picture() != null) {
                addPicture(span.picture(), style);
            }
        }

        private void spansChanged() {
            List<String> moves = new ArrayList<>();
            List<TagEffect> tags = new ArrayList<>();
            int flags = 0;
            painter = null;
            for (Span span : open) {
                if (span.effect() != null) {
                    moves.add(span.effect());
                }
                if (span.tagEffect() != null) {
                    tags.add(span.tagEffect());
                }
                flags |= span.styles();
                if (span.color() != null) {
                    painter = span;
                }
            }
            effects = Set.copyOf(moves);
            tagEffects = List.copyOf(tags);
            styles = flags;
        }

        /**
         * Gives each glyph a gradient painted its place in the span: 0 at the span's first glyph, 1 at its last, or 0 for a
         * span of one. Every glyph of the span counts, but only those it painted take its colour.
         */
        private void spread(Span span) {
            if (!(span.color() instanceof Paint.Gradient gradient)) {
                return;
            }
            int count = glyphs.size() - span.first();
            for (int i = span.first(); i < glyphs.size(); i++) {
                if (painters.get(i) == span) { // this very span, not an equal one opened at the same place
                    float t = count == 1 ? 0f : (float) (i - span.first()) / (count - 1);
                    Glyph<S> glyph = glyphs.get(i);
                    Look look = glyph.look();
                    glyphs.set(i, new Glyph<>(glyph.codePoint(), glyph.style(), glyph.effects(), glyph.pauseTicksBefore(),
                            glyph.typingWeight(), new Look(new Paint.Gradient(gradient.from(), gradient.to(), t), look.atom(),
                                    look.picture(), look.label()), glyph.tagEffects()));
                }
            }
        }

        /** Adds a picture where the parse has reached. It takes the moves, pause and speed there, and no colour. */
        private void addPicture(Picture picture, S style) {
            add(Glyph.OBJECT, style, null, picture);
        }

        /**
         * Adds a label glyph where the parse has reached. It takes the moves, text styles, pause and speed there, and its
         * own colour if it has one, else the innermost colour.
         */
        private void addLabel(Label label, @Nullable Paint own, S style) {
            add(Glyph.OBJECT, style, null, null, label, own);
        }

        /**
         * Adds a glyph where the parse has reached, with what the open spans give it: their moves and text styles, and the
         * innermost colour, unless it is a picture.
         */
        private void add(int cp, S style, @Nullable Atom atom, @Nullable Picture picture) {
            add(cp, style, atom, picture, null, null);
        }

        /**
         * Adds a glyph, as the method above does, which may be a label, and which takes its own colour, if it has one, in
         * place of the innermost one. A full line adds nothing more.
         */
        private void add(int cp, S style, @Nullable Atom atom, @Nullable Picture picture, @Nullable Label label,
                @Nullable Paint own) {
            if (full()) {
                return;
            }
            S styled = styles == 0 ? style : context.styler().apply(style, styles);
            Span from = picture == null && own == null ? painter : null;
            Paint paint = own == null ? Paint.PLAIN : own;
            if (from != null) {
                paint = from.color() instanceof Paint.Rainbow ? new Paint.Rainbow(glyphs.size() - from.first()) : from.color();
            }
            glyphs.add(new Glyph<>(cp, styled, effects, pending, weight, new Look(paint, atom, picture, label), tagEffects));
            painters.add(from);
            pending = 0;
        }

        /**
         * Ends the line. Each span left open ends here, the innermost first: a gradient fills in its glyphs' places, and a
         * picture span adds its picture.
         */
        ParsedLine<S> end(S lastStyle) {
            for (int s = open.size() - 1; s >= 0; s--) {
                Span span = open.get(s);
                spread(span);
                if (span.picture() != null) {
                    addPicture(span.picture(), lastStyle);
                }
            }
            return new ParsedLine<>(List.copyOf(glyphs), Set.copyOf(unknownTags), hasMarkup, Set.copyOf(unknownItems),
                    undegradable, Collections.unmodifiableSet(valueRefs), Set.copyOf(missingValues), // the refs keep their order
                    cutAt < 0 ? OptionalInt.empty() : OptionalInt.of(cutAt));
        }
    }

    /**
     * Returns the colour a colour tag gives, or null if the name is no colour's or the argument is broken. A rainbow is
     * {@link #RAINBOW}, and a gradient is its two ends at place 0.
     */
    private static @Nullable Paint color(String name, @Nullable String arg) {
        if (name.equals("gradient")) {
            return arg == null ? null : gradient(arg);
        }
        if (arg != null) {
            return null;
        }
        if (name.equals("rainbow")) {
            return RAINBOW;
        }
        Paint end = end(name);
        if (end != null) {
            return end;
        }
        return TagKind.byName(name).filter(kind -> kind != TagKind.ITEM).map(Paint.Kind::new).orElse(null);
    }

    /** Reads a gradient's argument, {@code a:b}, into its ends at place 0, or returns null if it is broken. */
    private static Paint.@Nullable Gradient gradient(String arg) {
        String[] ends = arg.split(":", -1);
        if (ends.length != 2) {
            return null;
        }
        Paint from = end(ends[0]);
        Paint to = end(ends[1]);
        return from == null || to == null ? null : new Paint.Gradient(from, to, 0f);
    }

    /** Reads a colour name or {@code #rrggbb}, or returns null. */
    private static @Nullable Paint end(String color) {
        if (EXACT.matcher(color).matches()) {
            return new Paint.Exact(Integer.parseInt(color.substring(1), 16));
        }
        return NamedColor.byName(color).map(Paint.Named::new).orElse(null);
    }

    /** What closes a colour span: its tag's name, with an exact colour's digits in lower case, so either case closes it. */
    private static String colorMatch(String name) {
        return name.startsWith("#") ? name.toLowerCase(Locale.ROOT) : name;
    }

    /**
     * Whether a tag that isn't Barks's own is one the context drops: its whole name, or a part of it before a colon, is a
     * dropped name. A part longer than {@link BarksProtocol#MAX_NAME_LENGTH} is never looked up, as no hello can list a name
     * that long, so a tag full of colons costs no more than a short one.
     */
    private static boolean isDropped(String inner, String name, Set<String> dropped) {
        if (name.isEmpty() || TAG_NAMES.contains(name)) {
            return false;
        }
        if (dropped.contains(inner)) {
            return true;
        }
        for (int colon = inner.indexOf(':'); colon >= 0 && colon <= BarksProtocol.MAX_NAME_LENGTH;
                colon = inner.indexOf(':', colon + 1)) {
            if (dropped.contains(inner.substring(0, colon))) {
                return true;
            }
        }
        return false;
    }

    private static Integer parsePause(String arg) {
        if (arg.isEmpty() || !arg.chars().allMatch(c -> c >= '0' && c <= '9')) {
            return null;
        }
        try {
            return Integer.parseInt(arg);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Float parseSpeed(String arg) {
        try {
            float v = Float.parseFloat(arg);
            return v >= 0.01f && v <= 100f ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Reads a tag effect's argument, a finite number, or returns null. */
    private static Float parseSetting(String arg) {
        try {
            float v = Float.parseFloat(arg);
            return Float.isFinite(v) ? v : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
