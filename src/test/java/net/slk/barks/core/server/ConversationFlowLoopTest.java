package net.slk.barks.core.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;
import org.jspecify.annotations.Nullable;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * The check for a run of moments that lead to each other forever: it walks each moment once, so a long chain of silent moments
 * is quick, and it finds what the simple walk found.
 */
class ConversationFlowLoopTest {
    /**
     * The moments in the long chains: enough that the old walk, which walks again from every moment, takes far longer than
     * the timeouts, while the walk that walks each moment once takes a small part of them.
     */
    private static final int CHAIN = 200_000;

    /** The moments m0, m1, … in order. */
    private static List<String> names(int count) {
        List<String> names = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            names.add("m" + i);
        }
        return names;
    }

    /** Each of the moments leading on to the one after it, and the last leading nowhere. */
    private static Map<String, String> chain(List<String> moments) {
        Map<String, String> next = new HashMap<>();
        for (int i = 0; i + 1 < moments.size(); i++) {
            next.put(moments.get(i), moments.get(i + 1));
        }
        return next;
    }

    /** The walk as it was before it walked each moment once, copied unchanged: it walks again from every moment. */
    private static List<String> reference(Collection<String> moments, Function<String, @Nullable String> leadsOnAtOnce) {
        for (String from : moments) {
            List<String> run = new ArrayList<>();
            String at = from;
            while (at != null && !run.contains(at)) {
                run.add(at);
                at = leadsOnAtOnce.apply(at);
            }
            if (at != null) {
                return List.copyOf(run.subList(run.indexOf(at), run.size()));
            }
        }
        return List.of();
    }

    // The timeouts run the test on a thread of its own, so that a walk too slow to finish fails the test instead of hanging the build
    @Test
    @Timeout(value = 1, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aLongChainOfSilentMomentsIsCheckedQuickly() {
        List<String> moments = names(CHAIN);
        Map<String, String> next = chain(moments);
        assertEquals(List.of(), ConversationFlow.loop(moments, next::get));
    }

    @Test
    @Timeout(value = 1, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void aLongChainThatClosesIsFound() {
        List<String> moments = names(CHAIN);
        Map<String, String> next = chain(moments);
        next.put("m" + (CHAIN - 1), "m" + CHAIN / 2);
        assertEquals(moments.subList(CHAIN / 2, CHAIN), ConversationFlow.loop(moments, next::get));
    }

    @Test
    void loopMatchesTheSimpleWalkOnRandomGraphs() {
        Random random = new Random(20261128L);
        int withLoop = 0;
        int without = 0;
        for (int graph = 0; graph < 2_000; graph++) {
            List<String> moments = names(1 + random.nextInt(12));
            Map<String, String> next = new HashMap<>();
            for (String moment : moments) {
                // A moment leads nowhere one time in three, else to any moment, itself included
                if (random.nextInt(3) != 0) {
                    next.put(moment, moments.get(random.nextInt(moments.size())));
                }
            }
            List<String> expected = reference(moments, next::get);
            assertEquals(expected, ConversationFlow.loop(moments, next::get), "graph " + graph + ", leading on " + next);
            if (expected.isEmpty()) {
                without++;
            } else {
                withLoop++;
            }
        }
        assertTrue(withLoop >= 200 && without >= 200, "the graphs cover both: " + withLoop + " with a loop, " + without + " without");
    }

    @Test
    void aMomentThatLeadsOutsideTheMomentsIsWalkedOnAsBefore() {
        // a leads to x, which isn't one of the moments, and x leads back to a
        Map<String, String> back = Map.of("a", "x", "x", "a");
        assertEquals(List.of("a", "x"), ConversationFlow.loop(List.of("a"), back::get));
        assertEquals(reference(List.of("a"), back::get), ConversationFlow.loop(List.of("a"), back::get));
        // b and c lead to y, which isn't one of the moments and leads nowhere; d leads to itself
        Map<String, String> nowhere = Map.of("b", "y", "c", "y", "d", "d");
        assertEquals(List.of("d"), ConversationFlow.loop(List.of("b", "c", "d"), nowhere::get));
        assertEquals(reference(List.of("b", "c", "d"), nowhere::get), ConversationFlow.loop(List.of("b", "c", "d"), nowhere::get));
        // e leads to z, which isn't one of the moments, and z to f, which leads to itself: the run starts at f
        Map<String, String> into = Map.of("e", "z", "z", "f", "f", "f");
        assertEquals(List.of("f"), ConversationFlow.loop(List.of("e", "f"), into::get));
        assertEquals(reference(List.of("e", "f"), into::get), ConversationFlow.loop(List.of("e", "f"), into::get));
    }
}
