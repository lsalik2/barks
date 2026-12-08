package net.slk.barks.core.data;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The codec of a time, a wait or an interval in a trigger file: a string {@code <number><unit>} where the unit is {@code t}
 * (ticks), {@code s} (seconds, 20 ticks), {@code m} (minutes, 1200 ticks) or {@code d} (Minecraft days, 24000 ticks), like
 * {@code "30s"} or {@code "1.5d"}. That is {@code /schedule}'s format plus minutes. It decodes to ticks.
 */
final class TimeCodec {
    private static final Pattern TIME = Pattern.compile("(\\d+(?:\\.\\d+)?)([tsmd])");

    /** What a time is, for the errors. */
    private static final String FORMAT = "a time is a number and a unit, like 30s or 1.5d: t is ticks, s seconds, m minutes and d days";

    /** The codec, in ticks. */
    static final Codec<Long> CODEC = Codec.STRING.comapFlatMap(TimeCodec::parse, TimeCodec::write);

    private TimeCodec() {}

    private static DataResult<Long> parse(String text) {
        Matcher time = TIME.matcher(text);
        if (!time.matches()) {
            return DataResult.error(() -> FORMAT + ", not \"" + text + "\"");
        }
        double ticks = Double.parseDouble(time.group(1)) * switch (time.group(2).charAt(0)) {
            case 's' -> 20;
            case 'm' -> 1200;
            case 'd' -> 24000;
            default -> 1;
        };
        if (Double.isInfinite(ticks) || ticks > Long.MAX_VALUE / 2) {
            return DataResult.error(() -> "that time is too long: " + text);
        }
        return DataResult.success(Math.round(ticks));
    }

    /** Writes ticks in the largest unit that holds them whole. */
    private static String write(long ticks) {
        if (ticks != 0 && ticks % 24000 == 0) {
            return ticks / 24000 + "d";
        }
        if (ticks != 0 && ticks % 1200 == 0) {
            return ticks / 1200 + "m";
        }
        if (ticks != 0 && ticks % 20 == 0) {
            return ticks / 20 + "s";
        }
        return ticks + "t";
    }
}
