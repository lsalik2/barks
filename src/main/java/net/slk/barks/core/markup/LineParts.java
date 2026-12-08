package net.slk.barks.core.markup;

import java.util.ArrayList;
import java.util.List;

/**
 * Cuts a line into the parts its {@code <next>} tags mark, and gives a reader their part. Pure Java, usable on server and
 * client. {@code <next>} is not a tag the parser reads: the line is cut before it is parsed, so each part is parsed alone
 * and a tag left open at a {@code <next>} does not carry over.
 */
public final class LineParts {
    private static final String NEXT = "<next>";

    private LineParts() {}

    /**
     * Cuts the runs at each {@code <next>} that is not escaped as {@code \<next>}, as the parser's escape rule has it, and
     * drops parts with nothing but white space. A part's runs keep their styles; a {@code <next>} between two runs of one
     * style cuts them. A line without a {@code <next>} is one part, as it is.
     *
     * @param runs the styled text
     * @param <S>  the style type
     * @return the parts, in order; never empty for a line without a {@code <next>}
     */
    public static <S> List<List<StyledRun<S>>> split(List<StyledRun<S>> runs) {
        List<Integer> cps = new ArrayList<>();
        List<Integer> owners = new ArrayList<>();
        for (int r = 0; r < runs.size(); r++) {
            int owner = r;
            runs.get(r).text().codePoints().forEach(cp -> {
                cps.add(cp);
                owners.add(owner);
            });
        }
        int n = cps.size();
        List<int[]> ranges = new ArrayList<>();
        int start = 0;
        int i = 0;
        while (i < n) {
            if (cps.get(i) == '\\' && i + 1 < n && cps.get(i + 1) == '<') {
                i += 2;
            } else if (cps.get(i) == '<' && nextAt(cps, i)) {
                ranges.add(new int[] {start, i});
                i += NEXT.length();
                start = i;
            } else {
                i++;
            }
        }
        if (ranges.isEmpty()) {
            return List.of(runs);
        }
        ranges.add(new int[] {start, n});

        List<List<StyledRun<S>>> parts = new ArrayList<>();
        for (int[] range : ranges) {
            List<StyledRun<S>> part = new ArrayList<>();
            StringBuilder text = new StringBuilder();
            for (int k = range[0]; k < range[1]; k++) {
                text.appendCodePoint(cps.get(k));
                boolean last = k + 1 == range[1] || !owners.get(k + 1).equals(owners.get(k));
                if (last) {
                    part.add(new StyledRun<>(text.toString(), runs.get(owners.get(k)).style()));
                    text.setLength(0);
                }
            }
            if (part.stream().anyMatch(run -> !run.text().isBlank())) {
                parts.add(List.copyOf(part));
            }
        }
        return List.copyOf(parts);
    }

    private static boolean nextAt(List<Integer> cps, int at) {
        if (at + NEXT.length() > cps.size()) {
            return false;
        }
        for (int k = 0; k < NEXT.length(); k++) {
            if (cps.get(at + k) != NEXT.charAt(k)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Gives a reader their part of a line, whatever number of parts their own text has. The server's line has {@code count}
     * parts. Part {@code index} is the reader's own if it is not the last; the last takes every part from {@code index} on,
     * joined with a space between each two, as chat joins them, so a translation with more parts loses none and runs no words
     * together; and a part the reader's text doesn't have is nothing. The space takes the style of the run before it.
     *
     * @param parts the reader's parts, as {@link #split} gives them
     * @param index the part to show, from 0
     * @param count how many parts the server's line has
     * @param <S>   the style type
     * @return the runs to show; empty for no part
     */
    public static <S> List<StyledRun<S>> pick(List<List<StyledRun<S>>> parts, int index, int count) {
        if (index < 0 || index >= parts.size()) {
            return List.of();
        }
        if (index < count - 1) {
            return parts.get(index);
        }
        List<StyledRun<S>> joined = new ArrayList<>();
        for (int k = index; k < parts.size(); k++) {
            if (!joined.isEmpty()) {
                joined.add(new StyledRun<>(" ", joined.getLast().style()));
            }
            joined.addAll(parts.get(k));
        }
        return List.copyOf(joined);
    }
}
