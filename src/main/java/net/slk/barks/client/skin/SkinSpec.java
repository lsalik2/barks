package net.slk.barks.client.skin;

import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Pair;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SequencedMap;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.minecraft.resources.Identifier;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkShape;
import net.slk.barks.core.data.TemplateCodecs;

/**
 * A skin file, {@code assets/<namespace>/barks/skins/<path>.json} in a resource pack: where each part of a bubble is on the
 * skin's picture, and how its text looks. The skin's id is {@code <namespace>:<path>}. Each part is a piece of the picture,
 * and one pixel of the picture is one font pixel of the bubble.
 *
 * <p>The keys are a public format that locks at 1.0, as {@code docs/schemas/skin.schema.json} writes them. {@code texture},
 * {@code box}, {@code tail} and {@code text} are required; {@code outline}, {@code tab}, {@code padding}, {@code shapes},
 * {@code edges}, {@code reply}, {@code animation}, {@code player_choice} and {@code name} are not. A key a skin file can't
 * have is an error naming it, as in the data files. {@link #parse} reads what a file can say alone, and {@link #problems}
 * checks it against its picture.
 *
 * <p>Sizes are bounded, as a server can send a resource pack: a padding or an outline is at most {@link #MAX_INSET} on a
 * side, and so is a tab's inset, and a piece at most {@link #MAX_PIECE} across and down.
 *
 * @param texture      the picture's id: {@code mypack:barks/sign} is {@code assets/mypack/textures/barks/sign.png}
 * @param box          the box's art
 * @param outline      how far in from each side of the box's art the outline sits; what is outside it is overhang, drawn
 *                     as it is
 * @param tail         the tail's art
 * @param tab          the name tab's art, or none for a tab Barks draws in the box's colours
 * @param text         how the text looks
 * @param padding      the space between the text and the box's outline on each side; a file without it has on each side
 *                     the biggest corner inside the outline ({@link Box#innerCorner}) of every box the skin draws: its
 *                     box, each shape's and each edge's, and the reply's; so the text sits on no box's corners
 * @param shapes       the art of a thought, a shout or a whisper, in place of the box's and the tail's for that shape
 * @param edges        the art of an emotion's edge, in place of the box's and the tail's for that edge
 * @param reply        the art of reply bubbles, or none for the box's
 * @param animation    the frames the picture is in, or none for a still picture
 * @param playerChoice whether the skin joins the player's style list
 * @param name         a translation key for the skin's name in the style list, or none
 */
public record SkinSpec(Identifier texture, Box box, Sides outline, Tail tail, Optional<Tab> tab, Text text, Sides padding,
        Map<BarkShape, Part> shapes, Map<BarkEdge.Move, Part> edges, Optional<Reply> reply, Optional<Animation> animation,
        boolean playerChoice, Optional<String> name) {
    /** The most pixels a padding or an outline may be on a side, and a tab's inset. */
    public static final int MAX_INSET = 64;
    /** The most pixels a piece may be across or down. */
    public static final int MAX_PIECE = 256;

    /** The codec of a skin file, whose errors name their field. */
    static final Codec<SkinSpec> CODEC = Codecs.SKIN;

    /** The sides in the order {@link #sizes} gives them, for the problems' messages. */
    private static final List<String> SIDE_NAMES = List.of("left", "top", "right", "bottom");

    /** Refuses a missing part, and keeps its own copies of the maps. */
    public SkinSpec {
        Objects.requireNonNull(texture, "texture");
        Objects.requireNonNull(box, "box");
        Objects.requireNonNull(outline, "outline");
        Objects.requireNonNull(tail, "tail");
        Objects.requireNonNull(tab, "tab");
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(padding, "padding");
        shapes = Map.copyOf(shapes);
        edges = Map.copyOf(edges);
        Objects.requireNonNull(reply, "reply");
        Objects.requireNonNull(animation, "animation");
        Objects.requireNonNull(name, "name");
    }

    /**
     * Reads a skin file. Like the data files, it is strict: a key it doesn't know, a missing key or a value of the wrong kind
     * is an error.
     *
     * @param json the file's JSON
     * @return the skin, or an error naming each field that is wrong, like {@code box.corner: must be at least 0, not -1}
     */
    public static DataResult<SkinSpec> parse(JsonElement json) {
        return CODEC.parse(JsonOps.INSTANCE, json);
    }

    /**
     * Checks the skin against its picture, and its parts against each other:
     * <ul>
     * <li>with {@code animation}, the frames divide the picture's height;</li>
     * <li>every piece lies on the picture, or on its first frame when it has frames;</li>
     * <li>every box's corners leave a middle to repeat, at least one pixel across and down;</li>
     * <li>the outline lies in the corners of every box but the tab's, as what is outside it is drawn as it is, and the middle
     * repeats;</li>
     * <li>no tail or tab overlaps the box by more rows than it has.</li>
     * </ul>
     *
     * @param sheetWidth  the picture's width, in pixels
     * @param sheetHeight the picture's height, in pixels, with every frame
     * @return a problem for each thing that doesn't fit, starting with the field it is about, like
     *         {@code tail.piece: 7x4 at 15, 0 goes past the picture, which is 20x24}; empty when everything fits
     */
    public List<String> problems(int sheetWidth, int sheetHeight) {
        List<String> problems = new ArrayList<>();
        int frameHeight = sheetHeight;
        String sheet = "the picture, which is " + sheetWidth + "x" + sheetHeight;
        if (animation.isPresent()) {
            int frames = animation.get().frames();
            if (sheetHeight % frames != 0) {
                problems.add("animation.frames: " + frames + " frames don't divide the picture's " + sheetHeight + " rows");
            }
            frameHeight = sheetHeight / frames;
            sheet = "a frame, which is " + sheetWidth + "x" + frameHeight;
        }
        Fit fit = new Fit(sheetWidth, frameHeight, sheet, outline, problems);
        fit.box("box", box);
        fit.tail("tail", tail);
        tab.ifPresent(art -> fit.tab("tab", art));
        Codecs.SHAPE_KEYS.forEach((shape, key) -> Optional.ofNullable(shapes.get(shape)).ifPresent(art -> fit.part("shapes." + key, art)));
        Codecs.EDGE_KEYS.forEach((edge, key) -> Optional.ofNullable(edges.get(edge)).ifPresent(art -> fit.part("edges." + key, art)));
        reply.flatMap(Reply::box).ifPresent(art -> fit.box("reply.box", art));
        return List.copyOf(problems);
    }

    /** A size on each side, in the order of {@link #SIDE_NAMES}. */
    private static int[] sizes(Sides sides) {
        return new int[] {sides.left(), sides.top(), sides.right(), sides.bottom()};
    }

    /**
     * A rectangle on the picture, in pixels from its top left. In a skin with frames it is on the first frame, and each
     * frame has its own copy a frame's height further down.
     *
     * @param x      its left column, 0 or more
     * @param y      its top row, 0 or more
     * @param width  how many columns it has, at least 1; a file's at most {@link #MAX_PIECE}
     * @param height how many rows it has, at least 1; a file's at most {@link #MAX_PIECE}
     */
    public record Piece(int x, int y, int width, int height) {
        /** Refuses a piece left of or above the picture, or with no pixels. */
        public Piece {
            if (x < 0 || y < 0 || width < 1 || height < 1) {
                throw new IllegalArgumentException("a piece is on the picture and at least 1x1, not " + width + "x" + height + " at " + x
                        + ", " + y);
            }
        }
    }

    /**
     * A size in pixels on each side of a box, as {@code corner}, {@code outline} and {@code padding} have. A file writes one
     * number for every side, or {@code {left, top, right, bottom}}. No size is below 0.
     *
     * @param left   the size on the left
     * @param top    the size at the top
     * @param right  the size on the right
     * @param bottom the size at the bottom
     */
    public record Sides(int left, int top, int right, int bottom) {
        /** Refuses a size below 0. */
        public Sides {
            if (left < 0 || top < 0 || right < 0 || bottom < 0) {
                throw new IllegalArgumentException("sizes are 0 or more, not " + left + ", " + top + ", " + right + ", " + bottom);
            }
        }

        /** The same size on every side, as a single number in a file. */
        public static Sides all(int size) {
            return new Sides(size, size, size, size);
        }
    }

    /**
     * A box's art, cut in nine: the corners, as big as {@code corner} says on each side, are drawn as they are, and the edges
     * between them and the middle repeat to fit the bubble, never stretched.
     *
     * @param piece  where it is on the picture
     * @param corner how far the corners reach in from each side
     */
    public record Box(Piece piece, Sides corner) {
        /** Refuses a missing part. */
        public Box {
            Objects.requireNonNull(piece, "piece");
            Objects.requireNonNull(corner, "corner");
        }

        /**
         * Returns how far the corners reach in from the outline, rather than from the art's sides: each side's corner less
         * the outline's there, as the corners show inside a bubble whose edge is the outline. An outline deeper than its
         * corner, which {@link SkinSpec#problems} refuses, gives 0.
         *
         * @param outline how far in from each side of the art the outline sits
         * @return the corners inside the outline
         */
        public Sides innerCorner(Sides outline) {
            return new Sides(Math.max(0, corner.left() - outline.left()), Math.max(0, corner.top() - outline.top()),
                    Math.max(0, corner.right() - outline.right()), Math.max(0, corner.bottom() - outline.bottom()));
        }
    }

    /**
     * The tail's art, which hangs under the box.
     *
     * @param piece   where it is on the picture
     * @param overlap how many of its top rows lie over the box's bottom rows, 0 or more
     */
    public record Tail(Piece piece, int overlap) {
        /** Refuses a missing piece, or an overlap below 0. */
        public Tail {
            Objects.requireNonNull(piece, "piece");
            if (overlap < 0) {
                throw new IllegalArgumentException("a tail's overlap is 0 or more, not " + overlap);
            }
        }
    }

    /**
     * The name tab's art: a box of its own over the box's top left, holding the speaker's name.
     *
     * @param box       its art, whose corners pad the name
     * @param inset     how many pixels its left edge is in from the box's, 0 or more
     * @param overlap   how many of the box's top rows it covers, 0 or more
     * @param textColor the name's colour, as 0xAARRGGBB
     */
    public record Tab(Box box, int inset, int overlap, int textColor) {
        /** Refuses missing art, or an inset or an overlap below 0. */
        public Tab {
            Objects.requireNonNull(box, "box");
            if (inset < 0 || overlap < 0) {
                throw new IllegalArgumentException("a tab's inset and overlap are 0 or more, not " + inset + " and " + overlap);
            }
        }
    }

    /**
     * How a skin's text looks.
     *
     * @param color   the text's colour, as 0xAARRGGBB
     * @param shadow  whether the text has a shadow
     * @param light   whether the art is light, so named colours take the darker shades they have on light styles, like
     *                Parchment, and stay readable
     * @param centered whether each row is centred in the text block, rather than starting at its left: the key
     *                 {@code centered}, spelled as {@code color} is. Either way the block sits in the middle of a box
     *                 widened for a name tab, or made bigger than the text by the corners
     */
    public record Text(int color, boolean shadow, boolean light, boolean centered) {}

    /**
     * A shape's or an edge's own art. What it leaves out is the skin's own box or tail, or, for an edge, the shape's when
     * the shape has art for it. It draws at least one of them: one that drew neither would only turn off Barks's dots, jags
     * or edge, so a file can't say {@code {}}.
     *
     * @param box  the box's art for it, or none for the skin's box
     * @param tail the tail's art for it, or none for the skin's tail
     */
    public record Part(Optional<Box> box, Optional<Tail> tail) {
        /** Refuses a missing optional, or a part with neither a box nor a tail. */
        public Part {
            Objects.requireNonNull(box, "box");
            Objects.requireNonNull(tail, "tail");
            if (box.isEmpty() && tail.isEmpty()) {
                throw new IllegalArgumentException("a shape's or an edge's art draws a box, a tail or both; leave out one that "
                        + "draws neither");
            }
        }
    }

    /**
     * The art of reply bubbles, which have no tail.
     *
     * @param box  the box's art for replies, or none for the skin's box
     * @param band how many pixels inside the outline the aimed reply's gold band sits, 0 or more
     */
    public record Reply(Optional<Box> box, int band) {
        /** Refuses a missing optional, or a band below 0. */
        public Reply {
            Objects.requireNonNull(box, "box");
            if (band < 0) {
                throw new IllegalArgumentException("a reply's band is 0 or more, not " + band);
            }
        }
    }

    /**
     * The frames a picture is in, stacked down it as vanilla's animated textures are: each is the picture's height over
     * their number, and every part moves together.
     *
     * @param frames    how many frames there are, at least 1
     * @param frameTime how many ticks each frame shows for, at least 1
     */
    public record Animation(int frames, int frameTime) {
        /** Refuses fewer than one frame, or a frame that shows for less than a tick. */
        public Animation {
            if (frames < 1 || frameTime < 1) {
                throw new IllegalArgumentException("an animation has 1 frame or more, each 1 tick or more, not " + frames + " and " + frameTime);
            }
        }
    }

    /** Checks pieces against the picture, or one frame of it, writing what doesn't fit to a list. */
    private record Fit(int width, int height, String sheet, Sides outline, List<String> problems) {
        /** Checks a box's art: its piece, its corners, and the outline in its corners. */
        void box(String field, Box box) {
            piece(field + ".piece", box.piece());
            corners(field + ".corner", box);
            int[] depths = sizes(outline);
            int[] corners = sizes(box.corner());
            List<String> deeper = new ArrayList<>();
            for (int side = 0; side < depths.length; side++) {
                if (depths[side] > corners[side]) {
                    deeper.add(SIDE_NAMES.get(side) + " (" + depths[side] + " against " + corners[side] + ")");
                }
            }
            if (!deeper.isEmpty()) {
                problems.add("outline: deeper than " + field + ".corner on the " + String.join(", ", deeper)
                        + ", and what is outside the outline must lie in the corners");
            }
        }

        /** Checks a tail's art: its piece, and its overlap. */
        void tail(String field, Tail tail) {
            piece(field + ".piece", tail.piece());
            overlap(field + ".overlap", tail.overlap(), tail.piece().height());
        }

        /** Checks the tab's art: its piece, its corners and its overlap. The outline is the box's, so not the tab's. */
        void tab(String field, Tab tab) {
            piece(field + ".piece", tab.box().piece());
            corners(field + ".corner", tab.box());
            overlap(field + ".overlap", tab.overlap(), tab.box().piece().height());
        }

        /** Checks a shape's or an edge's art, as the box's and the tail's. */
        void part(String field, Part part) {
            part.box().ifPresent(art -> box(field + ".box", art));
            part.tail().ifPresent(art -> tail(field + ".tail", art));
        }

        private void piece(String field, Piece piece) {
            if ((long) piece.x() + piece.width() > width || (long) piece.y() + piece.height() > height) {
                problems.add(field + ": " + piece.width() + "x" + piece.height() + " at " + piece.x() + ", " + piece.y() + " goes past " + sheet);
            }
        }

        private void corners(String field, Box box) {
            Sides corner = box.corner();
            Piece piece = box.piece();
            if ((long) corner.left() + corner.right() >= piece.width()) {
                problems.add(field + ": the left and right corners, " + corner.left() + " and " + corner.right()
                        + ", leave no middle to repeat in a piece " + piece.width() + " wide");
            }
            if ((long) corner.top() + corner.bottom() >= piece.height()) {
                problems.add(field + ": the top and bottom corners, " + corner.top() + " and " + corner.bottom()
                        + ", leave no middle to repeat in a piece " + piece.height() + " high");
            }
        }

        private void overlap(String field, int overlap, int height) {
            if (overlap > height) {
                problems.add(field + ": " + overlap + " is more than the piece's height, " + height);
            }
        }
    }

    /**
     * The codecs of a skin file's parts, built from {@link TemplateCodecs} as the data files' are, so their errors name their
     * field. {@link SkinRule} shares {@link #ID}.
     */
    static final class Codecs {
        /** A place on the picture, a corner, an overlap or a band: 0 or more. */
        private static final Codec<Integer> PLACE = whole(0, Integer.MAX_VALUE);
        /** A padding's or an outline's size on a side, or a tab's inset: 0 to {@link #MAX_INSET}. */
        private static final Codec<Integer> INSET = whole(0, MAX_INSET);
        /** A piece's width or height: 1 to {@link #MAX_PIECE}. */
        private static final Codec<Integer> SIZE = whole(1, MAX_PIECE);
        /** A number of frames, or of ticks: 1 or more. */
        private static final Codec<Integer> COUNT = whole(1, Integer.MAX_VALUE);
        private static final Pattern HEX = Pattern.compile("#([0-9a-fA-F]{6}|[0-9a-fA-F]{8})");

        /** An id, as Minecraft reads one, whose path isn't empty. */
        static final Codec<Identifier> ID = Identifier.CODEC.validate(id -> id.getPath().isEmpty()
                ? DataResult.error(() -> "an id needs a path, like mypack:wood_sign")
                : DataResult.success(id));

        /** A colour, {@code "#RRGGBB"} (opaque) or {@code "#AARRGGBB"}, as 0xAARRGGBB with straight alpha. */
        private static final Codec<Integer> COLOR = color();

        /** A box's corners: places on each side. */
        private static final Codec<Sides> SIDES = sides(PLACE);
        /** A padding or an outline: insets on each side. */
        private static final Codec<Sides> INSETS = sides(INSET);

        private static final Set<String> PIECE_KEYS = Set.of("x", "y", "width", "height");

        private static final MapCodec<Piece> PIECE = RecordCodecBuilder.mapCodec(i -> i.group(
                        TemplateCodecs.required("x", PLACE).forGetter(Piece::x),
                        TemplateCodecs.required("y", PLACE).forGetter(Piece::y),
                        TemplateCodecs.required("width", SIZE).forGetter(Piece::width),
                        TemplateCodecs.required("height", SIZE).forGetter(Piece::height))
                .apply(i, Piece::new));

        private static final MapCodec<Box> BOX_FIELDS = RecordCodecBuilder.mapCodec(i -> i.group(
                        PIECE.forGetter(Box::piece),
                        TemplateCodecs.required("corner", SIDES).forGetter(Box::corner))
                .apply(i, Box::new));

        private static final Codec<Box> BOX = TemplateCodecs.object(TemplateCodecs.strict(BOX_FIELDS, pieceAnd("corner")), "a box");

        private static final Codec<Tail> TAIL = TemplateCodecs.object(TemplateCodecs.strict(
                        RecordCodecBuilder.mapCodec(i -> i.group(
                                        PIECE.forGetter(Tail::piece),
                                        TemplateCodecs.optional("overlap", PLACE, 1).forGetter(Tail::overlap))
                                .apply(i, Tail::new)),
                        pieceAnd("overlap")),
                "a tail");

        private static final Codec<Tab> TAB = TemplateCodecs.object(TemplateCodecs.strict(
                        RecordCodecBuilder.mapCodec(i -> i.group(
                                        BOX_FIELDS.forGetter(Tab::box),
                                        TemplateCodecs.optional("inset", INSET, 6).forGetter(Tab::inset),
                                        TemplateCodecs.optional("overlap", PLACE, 4).forGetter(Tab::overlap),
                                        TemplateCodecs.optional("text", COLOR, 0xFFFFFFFF).forGetter(Tab::textColor))
                                .apply(i, Tab::new)),
                        pieceAnd("corner", "inset", "overlap", "text")),
                "a tab");

        private static final Codec<Text> TEXT = TemplateCodecs.object(TemplateCodecs.strict(
                        RecordCodecBuilder.mapCodec(i -> i.group(
                                        TemplateCodecs.required("color", COLOR).forGetter(Text::color),
                                        TemplateCodecs.optional("shadow", Codec.BOOL, false).forGetter(Text::shadow),
                                        TemplateCodecs.optional("light", Codec.BOOL, false).forGetter(Text::light),
                                        TemplateCodecs.optional("centered", Codec.BOOL, true).forGetter(Text::centered))
                                .apply(i, Text::new)),
                        Set.of("color", "shadow", "light", "centered")),
                "the text");

        private static final Codec<Part> PART = TemplateCodecs.object(TemplateCodecs.strict(
                        RecordCodecBuilder.mapCodec(i -> i.group(
                                        TemplateCodecs.optional("box", BOX).forGetter(Part::box),
                                        TemplateCodecs.optional("tail", TAIL).forGetter(Part::tail))
                                .apply(i, Part::new)),
                        Set.of("box", "tail")),
                "a shape's or an edge's art");

        /** The keys of {@code shapes}: speech is no key, as a speech bubble is the box and the tail. */
        private static final SequencedMap<BarkShape, String> SHAPE_KEYS = shapeKeys();

        /** The keys of {@code edges}: plain is no key, as a plain edge is the box and the tail. */
        private static final SequencedMap<BarkEdge.Move, String> EDGE_KEYS = edgeKeys();

        private static final Codec<Map<BarkShape, Part>> SHAPES = parts(SHAPE_KEYS, "shapes");

        private static final Codec<Map<BarkEdge.Move, Part>> EDGES = parts(EDGE_KEYS, "edges");

        private static final Codec<Reply> REPLY = TemplateCodecs.object(TemplateCodecs.strict(
                        RecordCodecBuilder.mapCodec(i -> i.group(
                                        TemplateCodecs.optional("box", BOX).forGetter(Reply::box),
                                        TemplateCodecs.optional("band", PLACE, 1).forGetter(Reply::band))
                                .apply(i, Reply::new)),
                        Set.of("box", "band")),
                "a reply's art");

        private static final Codec<Animation> ANIMATION = TemplateCodecs.object(TemplateCodecs.strict(
                        RecordCodecBuilder.mapCodec(i -> i.group(
                                        TemplateCodecs.required("frames", COUNT).forGetter(Animation::frames),
                                        TemplateCodecs.optional("frame_time", COUNT, 1).forGetter(Animation::frameTime))
                                .apply(i, Animation::new)),
                        Set.of("frames", "frame_time")),
                "an animation");

        /** The keys of a skin file. */
        private static final Set<String> KEYS = Set.of("texture", "box", "outline", "tail", "tab", "text", "padding", "shapes", "edges",
                "reply", "animation", "player_choice", "name");

        private static final Codec<SkinSpec> SKIN = TemplateCodecs.readable(TemplateCodecs.object(TemplateCodecs.strict(
                        RecordCodecBuilder.<SkinSpec>mapCodec(i -> i.group(
                                        TemplateCodecs.required("texture", ID).forGetter(SkinSpec::texture),
                                        TemplateCodecs.required("box", BOX).forGetter(SkinSpec::box),
                                        TemplateCodecs.optional("outline", INSETS, Sides.all(0)).forGetter(SkinSpec::outline),
                                        TemplateCodecs.required("tail", TAIL).forGetter(SkinSpec::tail),
                                        TemplateCodecs.optional("tab", TAB).forGetter(SkinSpec::tab),
                                        TemplateCodecs.required("text", TEXT).forGetter(SkinSpec::text),
                                        TemplateCodecs.optional("padding", INSETS).forGetter(Codecs::writtenPadding),
                                        TemplateCodecs.optional("shapes", SHAPES, Map.of()).forGetter(SkinSpec::shapes),
                                        TemplateCodecs.optional("edges", EDGES, Map.of()).forGetter(SkinSpec::edges),
                                        TemplateCodecs.optional("reply", REPLY).forGetter(SkinSpec::reply),
                                        TemplateCodecs.optional("animation", ANIMATION).forGetter(SkinSpec::animation),
                                        TemplateCodecs.optional("player_choice", Codec.BOOL, true).forGetter(SkinSpec::playerChoice),
                                        TemplateCodecs.optional("name", TemplateCodecs.NAME).forGetter(SkinSpec::name))
                                .apply(i, (texture, box, outline, tail, tab, text, padding, shapes, edges, reply, animation, playerChoice,
                                        name) -> new SkinSpec(texture, box, outline, tail, tab, text,
                                        padding.orElseGet(() -> cornerPadding(box, outline, shapes, edges, reply)), shapes, edges, reply,
                                        animation, playerChoice, name))),
                        KEYS),
                "a skin"));

        private Codecs() {}

        /**
         * The padding as a file writes it: none when it is the padding a file without it has ({@link #cornerPadding}).
         */
        private static Optional<Sides> writtenPadding(SkinSpec skin) {
            Sides byDefault = cornerPadding(skin.box(), skin.outline(), skin.shapes(), skin.edges(), skin.reply());
            return skin.padding().equals(byDefault) ? Optional.empty() : Optional.of(skin.padding());
        }

        /**
         * The padding of a file without one: on each side, the biggest corner inside the outline ({@link Box#innerCorner}) of
         * every box the skin draws, its box, each shape's and each edge's, and the reply's, so the text sits on none of their
         * corners.
         */
        private static Sides cornerPadding(Box box, Sides outline, Map<BarkShape, Part> shapes, Map<BarkEdge.Move, Part> edges,
                                           Optional<Reply> reply) {
            List<Box> boxes = new ArrayList<>();
            boxes.add(box);
            Stream.concat(shapes.values().stream(), edges.values().stream()).forEach(part -> part.box().ifPresent(boxes::add));
            reply.flatMap(Reply::box).ifPresent(boxes::add);
            int left = 0;
            int top = 0;
            int right = 0;
            int bottom = 0;
            for (Box each : boxes) {
                Sides corner = each.innerCorner(outline);
                left = Math.max(left, corner.left());
                top = Math.max(top, corner.top());
                right = Math.max(right, corner.right());
                bottom = Math.max(bottom, corner.bottom());
            }
            return new Sides(left, top, right, bottom);
        }

        private static Set<String> pieceAnd(String... keys) {
            Set<String> all = new HashSet<>(PIECE_KEYS);
            all.addAll(List.of(keys));
            return Set.copyOf(all);
        }

        /**
         * A whole number from {@code min} to {@code max}. {@code Codec.INT} cuts 4.5 down to 4, but a picture's pieces are in
         * whole pixels, so here a fraction is an error, as the schema says. A number past what an int holds is refused as
         * the schema refuses it, by the field's maximum.
         */
        private static Codec<Integer> whole(int min, int max) {
            return new Codec<>() {
                @Override
                public <T> DataResult<Pair<Integer, T>> decode(DynamicOps<T> ops, T input) {
                    Optional<Number> number = ops.getNumberValue(input).result();
                    if (number.isEmpty()) {
                        return TemplateCodecs.error("", "must be a whole number, not " + input);
                    }
                    double value = number.get().doubleValue();
                    if (value != Math.rint(value)) {
                        return TemplateCodecs.error("", "must be a whole number, not " + number.get());
                    }
                    if (value > Integer.MAX_VALUE) {
                        return TemplateCodecs.error("", "must be a whole number at most " + max + ", not " + number.get());
                    }
                    if (value < min) {
                        return TemplateCodecs.error("", "must be at least " + min + ", not " + number.get());
                    }
                    if (value > max) {
                        return TemplateCodecs.error("", "must be at most " + max + ", not " + number.get());
                    }
                    return DataResult.success(Pair.of((int) value, ops.empty()));
                }

                @Override
                public <T> DataResult<T> encode(Integer input, DynamicOps<T> ops, T prefix) {
                    return ops.mergeToPrimitive(prefix, ops.createInt(input));
                }
            };
        }

        /**
         * The codec of a colour: it reads {@code "#RRGGBB"} as opaque and {@code "#AARRGGBB"} with its alpha first, in either
         * case, and refuses any other text or a number; it writes an opaque colour as {@code "#RRGGBB"} and any other as
         * {@code "#AARRGGBB"}, in capitals.
         */
        private static Codec<Integer> color() {
            return new Codec<>() {
                @Override
                public <T> DataResult<Pair<Integer, T>> decode(DynamicOps<T> ops, T input) {
                    Optional<String> text = ops.getStringValue(input).result();
                    if (text.isEmpty() || !HEX.matcher(text.get()).matches()) {
                        return TemplateCodecs.error("", "a colour is \"#RRGGBB\" or \"#AARRGGBB\", not " + input);
                    }
                    int argb = Integer.parseUnsignedInt(text.get().substring(1), 16);
                    return DataResult.success(Pair.of(text.get().length() == 7 ? 0xFF000000 | argb : argb, ops.empty()));
                }

                @Override
                public <T> DataResult<T> encode(Integer input, DynamicOps<T> ops, T prefix) {
                    String hex = input >>> 24 == 0xFF ? String.format("#%06X", input & 0xFFFFFF) : String.format("#%08X", input);
                    return ops.mergeToPrimitive(prefix, ops.createString(hex));
                }
            };
        }

        /**
         * Sides: one number for every side, or an object with all four.
         *
         * @param side the codec of each side's number
         */
        private static Codec<Sides> sides(Codec<Integer> side) {
            Codec<Sides> object = TemplateCodecs.object(TemplateCodecs.strict(
                            RecordCodecBuilder.mapCodec(i -> i.group(
                                            TemplateCodecs.required("left", side).forGetter(Sides::left),
                                            TemplateCodecs.required("top", side).forGetter(Sides::top),
                                            TemplateCodecs.required("right", side).forGetter(Sides::right),
                                            TemplateCodecs.required("bottom", side).forGetter(Sides::bottom))
                                    .apply(i, Sides::new)),
                            Set.of("left", "top", "right", "bottom")),
                    "sides");
            return new Codec<>() {
                @Override
                public <T> DataResult<Pair<Sides, T>> decode(DynamicOps<T> ops, T input) {
                    if (ops.getNumberValue(input).result().isPresent()) {
                        return side.decode(ops, input).map(pair -> pair.mapFirst(Sides::all));
                    }
                    if (ops.getMap(input).result().isPresent()) {
                        return object.decode(ops, input);
                    }
                    return TemplateCodecs.error("", "is a number, or {left, top, right, bottom}, not " + input);
                }

                @Override
                public <T> DataResult<T> encode(Sides input, DynamicOps<T> ops, T prefix) {
                    return input.equals(Sides.all(input.left())) ? side.encode(input.left(), ops, prefix) : object.encode(input, ops, prefix);
                }
            };
        }

        private static SequencedMap<BarkShape, String> shapeKeys() {
            SequencedMap<BarkShape, String> keys = new LinkedHashMap<>();
            keys.put(BarkShape.THOUGHT, "thought");
            keys.put(BarkShape.SHOUT, "shout");
            keys.put(BarkShape.WHISPER, "whisper");
            return Collections.unmodifiableSequencedMap(keys);
        }

        private static SequencedMap<BarkEdge.Move, String> edgeKeys() {
            SequencedMap<BarkEdge.Move, String> keys = new LinkedHashMap<>();
            keys.put(BarkEdge.Move.SPIKY, "spiky");
            keys.put(BarkEdge.Move.PUFFY, "puffy");
            keys.put(BarkEdge.Move.WOBBLY, "wobbly");
            keys.put(BarkEdge.Move.DROOPY, "droopy");
            return Collections.unmodifiableSequencedMap(keys);
        }

        /**
         * The codec of {@code shapes} or {@code edges}: an object with some of the keys given, each a {@link Part}.
         *
         * @param names each value's key
         * @param what  what the object is, for its error
         */
        private static <E> Codec<Map<E, Part>> parts(SequencedMap<E, String> names, String what) {
            MapCodec<Map<E, Part>> fields = new MapCodec<>() {
                @Override
                public <T> Stream<T> keys(DynamicOps<T> ops) {
                    return names.values().stream().map(ops::createString);
                }

                @Override
                public <T> DataResult<Map<E, Part>> decode(DynamicOps<T> ops, MapLike<T> input) {
                    Map<E, Part> parts = new HashMap<>();
                    for (Map.Entry<E, String> name : names.entrySet()) {
                        T value = input.get(name.getValue());
                        if (value == null) {
                            continue;
                        }
                        DataResult<Part> part = TemplateCodecs.at(name.getValue(), PART.parse(ops, value));
                        if (part.isError()) {
                            return TemplateCodecs.same(part);
                        }
                        parts.put(name.getKey(), part.getOrThrow());
                    }
                    return DataResult.success(Map.copyOf(parts));
                }

                @Override
                public <T> RecordBuilder<T> encode(Map<E, Part> input, DynamicOps<T> ops, RecordBuilder<T> prefix) {
                    RecordBuilder<T> record = prefix;
                    for (Map.Entry<E, String> name : names.entrySet()) {
                        Part part = input.get(name.getKey());
                        if (part != null) {
                            record = record.add(name.getValue(), PART.encodeStart(ops, part));
                        }
                    }
                    return record;
                }
            };
            return TemplateCodecs.object(TemplateCodecs.strict(fields, Set.copyOf(names.values())), what);
        }
    }
}
