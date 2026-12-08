package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * A moment of a conversation file: its lines, then its ending. In JSON:
 * <ul>
 * <li>{@code lines}: the lines said there, each skipped as the moment begins if its {@code checks} don't hold, or
 * {@link TurnSpec one-ofs}, each of which picks among its lines whose checks hold, and is skipped if none do;</li>
 * <li>{@code replies}, and {@code replies_under}, the role they hang under if not the last line's;</li>
 * <li>{@code next}, a moment that follows at once, or {@code end: true}; a moment ends one way, by replies, by next or by
 * end, and with none it ends the conversation;</li>
 * <li>{@code time_limit}: {@code {"ticks": n, "go_to": moment}}, for its replies;</li>
 * <li>{@code run}: an {@link ActionSpec action}, run as the moment begins;</li>
 * <li>{@code set_marks} and {@code clear_marks}: {@link MarkRef marks} set and cleared as the moment begins, before its
 * {@code run} and its lines' checks;</li>
 * <li>{@code hand_off: true}, which tells what started the conversation as the moment begins (see {@link StartContext}).</li>
 * </ul>
 * The loader checks the ending, since the codec reads each key alone.
 *
 * @param lines the lines said there
 * @param replies the replies it ends with, or none
 * @param repliesUnder the role the replies hang under
 * @param next the moment that follows its lines
 * @param end whether it says it ends the conversation
 * @param timeLimit how long the replies wait, and where it goes then
 * @param run what runs as it begins
 * @param setMarks the marks set as it begins
 * @param clearMarks the marks cleared as it begins, before those set
 * @param handOff whether beginning it hands off
 */
public record MomentSpec(
        List<TurnSpec> lines, List<ReplySpec> replies, Optional<String> repliesUnder, Optional<String> next, boolean end,
        Optional<TimeLimit> timeLimit, Optional<ActionSpec> run, List<MarkRef> setMarks, List<MarkRef> clearMarks, boolean handOff) {
    private static final Set<String> KEYS = Set.of("lines", "replies", "replies_under", "next", "end", "time_limit", "run", "set_marks",
            "clear_marks", "hand_off");

    /** The codec. */
    public static final Codec<MomentSpec> CODEC = TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                            TemplateCodecs.optional("lines", TemplateCodecs.list(TurnSpec.CODEC), List.of()).forGetter(MomentSpec::lines),
                            TemplateCodecs.optional("replies", ReplySpec.LIST, List.of()).forGetter(MomentSpec::replies),
                            TemplateCodecs.optional("replies_under", TemplateCodecs.NAME).forGetter(MomentSpec::repliesUnder),
                            TemplateCodecs.optional("next", TemplateCodecs.NAME).forGetter(MomentSpec::next),
                            TemplateCodecs.optional("end", Codec.BOOL, false).forGetter(MomentSpec::end),
                            TemplateCodecs.optional("time_limit", TimeLimit.CODEC).forGetter(MomentSpec::timeLimit),
                            TemplateCodecs.optional("run", ActionSpec.CODEC).forGetter(MomentSpec::run),
                            TemplateCodecs.optional("set_marks", MarkRef.LIST, List.of()).forGetter(MomentSpec::setMarks),
                            TemplateCodecs.optional("clear_marks", MarkRef.LIST, List.of()).forGetter(MomentSpec::clearMarks),
                            TemplateCodecs.optional("hand_off", Codec.BOOL, false).forGetter(MomentSpec::handOff))
                    .apply(i, MomentSpec::new)),
            KEYS), "a moment");

    public MomentSpec {
        lines = List.copyOf(lines);
        replies = List.copyOf(replies);
        setMarks = List.copyOf(setMarks);
        clearMarks = List.copyOf(clearMarks);
    }

    /**
     * How long a moment's replies wait for a pick, and the moment it goes to when they run out, or when none passes its check.
     *
     * @param ticks the wait, at least 1
     * @param goTo the moment to go to then
     */
    public record TimeLimit(int ticks, String goTo) {
        /** The codec: {@code {"ticks": n, "go_to": moment}}. */
        public static final Codec<TimeLimit> CODEC = TemplateCodecs.object(TemplateCodecs.strict(RecordCodecBuilder.mapCodec(i -> i.group(
                                TemplateCodecs.required("ticks", TemplateCodecs.atLeast(1)).forGetter(TimeLimit::ticks),
                                TemplateCodecs.required("go_to", TemplateCodecs.NAME).forGetter(TimeLimit::goTo))
                        .apply(i, TimeLimit::new)),
                Set.of("ticks", "go_to")), "a time limit");
    }
}
