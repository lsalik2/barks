package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import org.junit.jupiter.api.Test;

/**
 * What a scene's parts refuse and answer without a running level: a turn's own line, a scene with no line, a blank step name,
 * and what reactions and interruption settings answer; and of a conversation's, a moment's one ending, its time limit, and a
 * conversation's talking distance. What needs a speaker, a reaction's place and its speaker, a repeated step name and a
 * scene's settings, is game-tested in BarksScenesTests, and a conversation's refusals in BarksConversationsTests.
 */
class BarkSceneTest {
    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    @Test
    void aTurnRefusesItsOwnAudienceRangeOrInterrupt() {
        Bark ranged = Bark.of(Component.literal("x")).range(8).build();
        Bark forOne = Bark.of(Component.literal("x")).audience(Set.of(UUID.randomUUID())).build();
        Bark interrupting = Bark.of(Component.literal("x")).interrupt().build();
        for (Bark bark : List.of(ranged, forOne, interrupting)) {
            assertThrows(IllegalArgumentException.class, () -> BarkTurn.checkLine(bark), "a turn's line: " + bark);
            assertThrows(IllegalArgumentException.class, () -> BarkInterruption.cutOff().thenSay(bark), "a reaction's line: " + bark);
        }
        assertDoesNotThrow(() -> BarkTurn.checkLine(line("x")));
        assertDoesNotThrow(() -> BarkInterruption.cutOff().thenSay(line("x")));
    }

    @Test
    void aSceneNeedsALine() {
        assertThrows(IllegalArgumentException.class, () -> BarkScene.builder().waitHere("x").build());
        assertThrows(IllegalArgumentException.class, () -> BarkScene.builder().build());
    }

    /** The blank half: a repeated name needs a line turn as well, so it is game-tested. */
    @Test
    void stepNamesAreUnique() {
        assertThrows(IllegalArgumentException.class, () -> BarkScene.builder().waitHere(" "));
        assertThrows(IllegalArgumentException.class, () -> BarkScene.builder().waitHere(""));
        assertThrows(NullPointerException.class, () -> BarkScene.builder().waitHere(null));
        assertThrows(IllegalArgumentException.class, () -> BarkScene.builder().waitHere("reply", 0), "a timeout is at least a tick");
        assertDoesNotThrow(() -> BarkScene.builder().waitHere("reply", 1));
    }

    @Test
    void aSceneRefusesABadRange() {
        assertThrows(IllegalArgumentException.class, () -> BarkScene.builder().range(0));
        assertThrows(IllegalArgumentException.class, () -> BarkScene.builder().range(Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> BarkScene.builder().range(Double.POSITIVE_INFINITY));
    }

    @Test
    void reactionsAnswerOnlyTheirOwnQueries() {
        BarkReaction cut = BarkReaction.cutIn();
        assertTrue(cut.cutsIn());
        assertFalse(cut.shoutsOver() || cut.flinches() || cut.isAside() || cut.isAtSameTime());
        assertEquals(OptionalInt.empty(), cut.delayTicks());
        assertEquals(OptionalInt.of(15), BarkReaction.cutIn(15).delayTicks());

        BarkReaction shout = BarkReaction.shoutOver();
        assertTrue(shout.cutsIn() && shout.shoutsOver(), "a shout over is a cut in too");
        assertFalse(shout.flinches() || shout.isAside() || shout.isAtSameTime());
        assertEquals(OptionalInt.of(0), BarkReaction.shoutOver(0).delayTicks());

        BarkReaction flinch = BarkReaction.flinch();
        assertTrue(flinch.flinches());
        assertFalse(flinch.cutsIn() || flinch.shoutsOver() || flinch.isAside() || flinch.isAtSameTime());
        assertEquals(OptionalInt.empty(), flinch.delayTicks());

        BarkReaction aside = BarkReaction.aside();
        assertTrue(aside.isAside());
        assertFalse(aside.cutsIn() || aside.shoutsOver() || aside.flinches() || aside.isAtSameTime());
        assertEquals(OptionalInt.of(5), BarkReaction.aside(5).delayTicks());

        BarkReaction together = BarkReaction.atSameTime();
        assertTrue(together.isAtSameTime());
        assertFalse(together.cutsIn() || together.shoutsOver() || together.flinches() || together.isAside());

        assertThrows(IllegalArgumentException.class, () -> BarkReaction.cutIn(-1));
        assertThrows(IllegalArgumentException.class, () -> BarkReaction.shoutOver(-1));
        assertThrows(IllegalArgumentException.class, () -> BarkReaction.aside(-1));

        assertEquals(BarkReaction.cutIn(15), BarkReaction.cutIn(15));
        assertEquals(BarkReaction.cutIn(15).hashCode(), BarkReaction.cutIn(15).hashCode());
        assertNotEquals(BarkReaction.cutIn(15), BarkReaction.shoutOver(15));
        assertNotEquals(BarkReaction.cutIn(), BarkReaction.cutIn(0), "no delay is not a delay of 0");
        assertEquals("BarkReaction[aside, 5 ticks into typing]", BarkReaction.aside(5).toString());
    }

    @Test
    void anInterruptionCombinesItsThreeParts() {
        BarkInterruption pause = BarkInterruption.pause();
        assertEquals(OptionalInt.of(60), pause.pauseTicks(), "a pause is 3 seconds by default");
        assertFalse(pause.keepsGoing() || pause.cutsOff() || pause.ends());
        assertTrue(pause.reaction().isEmpty() && pause.reactionSpeaker().isEmpty());
        assertEquals(OptionalInt.of(1), BarkInterruption.pause(1).pauseTicks());
        assertThrows(IllegalArgumentException.class, () -> BarkInterruption.pause(0));

        BarkInterruption kept = BarkInterruption.keepGoing();
        assertTrue(kept.keepsGoing());
        assertFalse(kept.cutsOff() || kept.ends());
        assertEquals(OptionalInt.empty(), kept.pauseTicks());

        Bark bang = line("!");
        BarkInterruption ending = BarkInterruption.cutOff().thenSay(bang).thenEnd();
        assertTrue(ending.cutsOff() && ending.ends());
        assertFalse(ending.keepsGoing());
        assertEquals(Optional.of(bang), ending.reaction());
        assertEquals(Optional.empty(), ending.reactionSpeaker(), "thenSay(bark) leaves the speaker to Barks");
        assertFalse(ending.thenCarryOn().ends(), "thenCarryOn undoes thenEnd");
        assertTrue(ending.ends(), "and the setting it was called on is unchanged");

        assertEquals(BarkInterruption.cutOff().thenSay(bang).thenEnd(), ending);
        assertEquals(BarkInterruption.cutOff().thenSay(bang).thenEnd().hashCode(), ending.hashCode());
        assertNotEquals(BarkInterruption.pause(), BarkInterruption.pause(61));
        assertNotEquals(BarkInterruption.cutOff(), BarkInterruption.cutOff().thenSay(bang));
        assertThrows(NullPointerException.class, () -> BarkInterruption.cutOff().thenSay(null));
    }

    @Test
    void aMomentHasOneEnding() {
        BarkReplies replies = BarkReplies.of(BarkReply.of("ok", Component.literal("OK")));
        assertThrows(IllegalStateException.class, () -> BarkMoment.builder("m").replies(replies).next("x"));
        assertThrows(IllegalStateException.class, () -> BarkMoment.builder("m").next("x").replies(replies));
        assertThrows(IllegalStateException.class, () -> BarkMoment.builder("m").next("x").end());
        assertThrows(IllegalStateException.class, () -> BarkMoment.builder("m").end().next("x"));
        assertThrows(IllegalStateException.class, () -> BarkMoment.builder("m").end().end());
        assertThrows(IllegalArgumentException.class, () -> BarkMoment.builder(" "), "a moment needs a name");
        assertThrows(IllegalArgumentException.class, () -> BarkMoment.builder("m").next(""), "and so does the one it leads to");
        BarkMoment plain = BarkMoment.builder("m").build();
        assertTrue(plain.ends(), "a moment with no ending ends the conversation");
        assertEquals(plain, BarkMoment.builder("m").end().build(), "as one that says end() does");
        BarkMoment next = BarkMoment.builder("m").next("x").build();
        assertFalse(next.ends());
        assertEquals(Optional.of("x"), next.next());
        assertEquals(Optional.empty(), next.replies());
    }

    @Test
    void aTimeLimitNeedsReplies() {
        assertThrows(IllegalArgumentException.class, () -> BarkMoment.builder("m").timeLimit(40, "x").build());
        assertThrows(IllegalArgumentException.class, () -> BarkMoment.builder("m").next("y").timeLimit(40, "x").build());
        assertThrows(IllegalArgumentException.class, () -> BarkMoment.builder("m").timeLimit(0, "x"), "a time limit is at least a tick");
        assertThrows(IllegalArgumentException.class, () -> BarkMoment.builder("m").timeLimit(40, " "), "and names its moment");
        BarkMoment m = BarkMoment.builder("m").build();
        assertEquals(OptionalInt.empty(), m.timeLimitTicks());
        assertEquals(Optional.empty(), m.timeLimitMoment());
    }

    @Test
    void aConversationNeedsAMomentAndAGoodTalkingDistance() {
        assertThrows(IllegalArgumentException.class, () -> BarkConversation.builder("greet").build(), "no moments");
        assertThrows(IllegalArgumentException.class, () -> BarkConversation.builder(" "), "a blank start");
        for (double bad : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThrows(IllegalArgumentException.class, () -> BarkConversation.builder("greet").talkingDistance(bad), "distance " + bad);
        }
        BarkConversation one = BarkConversation.builder("greet").moment(BarkMoment.builder("greet").build()).build();
        assertEquals(BarkConversation.DEFAULT_TALKING_DISTANCE, one.talkingDistance());
        assertEquals(10.0, BarkConversation.DEFAULT_TALKING_DISTANCE);
        assertEquals("greet", one.start());
        assertEquals(List.of(BarkMoment.builder("greet").build()), one.moments());
        assertEquals(BarkInterruption.pause(), one.interruption());
        assertTrue(one.audience().isEmpty() && one.range().isEmpty() && !one.interruptsWhenHurt());
        assertEquals(one, BarkConversation.builder("greet").moment(BarkMoment.builder("greet").build()).build());
    }

    @Test
    void outcomesKeepTheirOrder() {
        assertEquals(List.of(BarkOutcome.FINISHED, BarkOutcome.INTERRUPTED, BarkOutcome.CANCELLED, BarkOutcome.SPEAKER_GONE,
                BarkOutcome.PLAYER_LEFT), List.of(BarkOutcome.values()));
    }
}
