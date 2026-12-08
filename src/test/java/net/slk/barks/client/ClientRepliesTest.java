package net.slk.barks.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.client.BarkClientEffects;
import net.slk.barks.client.motion.BubbleTransform;
import net.slk.barks.client.motion.GlyphPose;
import net.slk.barks.client.motion.LineMotion;
import net.slk.barks.client.motion.ReplyMotion;
import net.slk.barks.core.ClientReplyService.PickResult;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.CloseRepliesPayload;
import net.slk.barks.core.network.PickReplyPayload;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.timing.EffectTiming;
import net.slk.barks.core.values.ReaderValues;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * A set of replies keeps the reply whose pick was sent while the server hasn't answered, and forgets it after. A reply may be
 * picked only while it is the player's and its set is open, and a pick by id goes to the newest set with one, only if the
 * sender sends it and the player isn't a spectator. A set that continues another keeps its arrival. A reply's text keeps still:
 * no letter effect is called on it.
 */
class ClientRepliesTest {
    private static final long SENT = 110;

    @AfterEach
    void forgetTheSetsAndTheSender() {
        ClientReplies.clear();
        ClientReplies.sendPicksWith(pick -> false);
    }

    private static ClientReplies.ReplySet set() {
        return new ClientReplies.ReplySet(1, new ClientSpeaker.OfEntity(7), -1, List.of(), 100);
    }

    /** A set of replies with these ids, under its own entity: the player's when {@code mine}, with no bubbles to draw. */
    private static ClientReplies.ReplySet set(int id, boolean mine, String... ids) {
        List<ClientReplies.Reply> replies = new ArrayList<>();
        for (String reply : ids) {
            replies.add(new ClientReplies.Reply(reply, null, mine));
        }
        return new ClientReplies.ReplySet(id, new ClientSpeaker.OfEntity(id), -1, replies, 100);
    }

    @Test
    void aReplyIsPickableWhileItIsThePlayersAndItsSetIsOpen() {
        ClientReplies.ReplySet mine = set(1, true, "yes", "no");
        assertTrue(mine.pickable(0) && mine.pickable(1), "the player's, in an open set");
        assertFalse(set(2, false, "yes").pickable(0), "not someone else's");
        mine.sendPick(0, SENT);
        assertFalse(mine.pickable(0) || mine.pickable(1), "not while the set waits for the server's answer");
        mine.close(0, SENT + 2);
        assertFalse(mine.pickable(0) || mine.pickable(1), "not once the set has closed");
    }

    @Test
    void aPickByIdGoesToTheNewestSetWhereItIsPickableAndWaitsForTheAnswer() {
        List<PickReplyPayload> sent = new ArrayList<>();
        ClientReplies.sendPicksWith(sent::add);
        ClientReplies.ReplySet older = set(5, true, "yes", "no");
        ClientReplies.ReplySet newer = set(9, true, "maybe", "yes");
        ClientReplies.showForTests(newer);
        ClientReplies.showForTests(older);
        int before = ClientReplies.picksSent();
        assertEquals(PickResult.PICKED, ClientReplies.pick("yes", false));
        assertEquals(List.of(new PickReplyPayload(9, 1)), sent, "the newer set's yes, by its index, shown first or not");
        assertEquals(ClientReplies.State.PENDING, newer.state());
        assertEquals(1, newer.pending());
        assertEquals(before + 1, ClientReplies.picksSent());
        assertEquals(PickResult.PICKED, ClientReplies.pick("yes", false), "the older set's, as the newer waits");
        assertEquals(new PickReplyPayload(5, 0), sent.getLast());
        assertEquals(PickResult.NOT_PICKABLE, ClientReplies.pick("yes", false), "both wait for the server's answer");
        assertEquals(2, sent.size(), "and nothing more is sent");
    }

    @Test
    void aPickByIdOfNoReplyOfThePlayersSendsNothing() {
        List<PickReplyPayload> sent = new ArrayList<>();
        ClientReplies.sendPicksWith(sent::add);
        ClientReplies.showForTests(set(3, false, "me"));
        ClientReplies.ReplySet closed = set(4, true, "done");
        closed.close(0, SENT);
        ClientReplies.showForTests(closed);
        assertEquals(PickResult.NOT_PICKABLE, ClientReplies.pick("me", false), "someone else's");
        assertEquals(PickResult.NOT_PICKABLE, ClientReplies.pick("done", false), "a closed set's");
        assertEquals(PickResult.NOT_SHOWN, ClientReplies.pick("other", false), "no reply has the id");
        assertEquals(List.of(), sent);
    }

    @Test
    void aSpectatorPicksNothing() {
        List<PickReplyPayload> sent = new ArrayList<>();
        ClientReplies.sendPicksWith(sent::add);
        ClientReplies.ReplySet set = set(8, true, "yes");
        ClientReplies.showForTests(set);
        assertEquals(PickResult.NOT_PICKABLE, ClientReplies.pick("yes", true), "the player's reply, in an open set");
        assertEquals(PickResult.NOT_SHOWN, ClientReplies.pick("no", true), "no reply has the id");
        assertEquals(List.of(), sent, "nothing is sent, as the attack key sends nothing for a spectator");
        assertEquals(ClientReplies.State.OPEN, set.state());
    }

    @Test
    void aPickTheSenderCantSendLeavesTheSetOpen() {
        ClientReplies.sendPicksWith(pick -> false);
        ClientReplies.ReplySet set = set(6, true, "yes");
        ClientReplies.showForTests(set);
        int before = ClientReplies.picksSent();
        assertEquals(PickResult.NOT_PICKABLE, ClientReplies.pick("yes", false), "the server doesn't take Barks's picks");
        assertEquals(ClientReplies.State.OPEN, set.state());
        assertEquals(-1, set.pending());
        assertEquals(before, ClientReplies.picksSent(), "no pick is counted");
    }

    /** Replies with these ids, the player's, with no bubbles to draw. */
    private static List<ClientReplies.Reply> replies(String... ids) {
        List<ClientReplies.Reply> replies = new ArrayList<>();
        for (String reply : ids) {
            replies.add(new ClientReplies.Reply(reply, null, true));
        }
        return replies;
    }

    /**
     * A set that continues the one its speaker shows, as the server sends one when a reply is withdrawn at its pick, takes
     * that set's place and keeps its arrival, so its replies don't pop in again. A set that continues none arrives anew.
     */
    @Test
    void aContinuingSetKeepsItsArrival() {
        ClientSpeaker speaker = new ClientSpeaker.OfEntity(7);
        try {
            ClientBubbles.freezeAt(100);
            ClientReplies.show(5, speaker, -1, replies("pay", "leave"), OptionalInt.empty());
            ClientBubbles.freezeAt(140);
            ClientReplies.show(6, speaker, -1, replies("leave"), OptionalInt.of(5));
            assertEquals(List.of(6), List.copyOf(ClientReplies.all().keySet()), "set 6 takes set 5's place");
            assertEquals(100, ClientReplies.under(speaker).shownAt(), "and keeps set 5's arrival");
            ClientBubbles.freezeAt(150);
            ClientReplies.show(9, speaker, -1, replies("leave"), OptionalInt.empty());
            assertEquals(List.of(9), List.copyOf(ClientReplies.all().keySet()), "set 9 takes set 6's place");
            assertEquals(150, ClientReplies.under(speaker).shownAt(), "and arrives anew, as it continues none");
        } finally {
            ClientBubbles.unfreeze();
        }
    }

    /** The id of the set under an entity, or -1 for none. */
    private static int idUnder(int entity) {
        ClientReplies.ReplySet set = ClientReplies.under(new ClientSpeaker.OfEntity(entity));
        return set == null ? -1 : set.id();
    }

    /**
     * A server can't make the client keep any number of sets: of 10,000 shown under as many speakers, the last
     * {@link ClientBubbles#MAX_SPEAKERS} are kept. And a speaker's set is found by the speaker, not by a look at every set,
     * as the renderer asks once for each speaker in every frame: 1,000 frames of asks for each of the 10,000 speakers, most
     * of whom show none, take a few hundredths of a second, where a scan of the 256 sets for each took about 6 s.
     */
    @Test
    @Timeout(value = 1, threadMode = Timeout.ThreadMode.SEPARATE_THREAD)
    void underFindsTheSetWithoutScanning() {
        int count = 10_000;
        for (int i = 0; i < count; i++) {
            ClientReplies.show(i, new ClientSpeaker.OfEntity(i), -1, replies("ok"), OptionalInt.empty());
        }
        int oldestKept = count - ClientBubbles.MAX_SPEAKERS;
        assertEquals(ClientBubbles.MAX_SPEAKERS, ClientReplies.all().size(), "at most 256 kept");
        assertEquals(count - 1, idUnder(count - 1), "the newest is found");
        assertEquals(oldestKept, idUnder(oldestKept), "and the oldest kept");
        assertEquals(-1, idUnder(oldestKept - 1), "the one shown before them is dropped");
        assertEquals(-1, idUnder(0), "and the first");
        for (int frame = 0; frame < 1_000; frame++) {
            for (int owner = 0; owner < count; owner++) {
                ClientReplies.ReplySet set = ClientReplies.under(new ClientSpeaker.OfEntity(owner));
                if (set == null ? owner >= oldestKept : set.id() != owner) {
                    fail("frame " + frame + ": the set under " + owner + " is " + (set == null ? "none" : set.id()));
                }
            }
        }
    }

    /**
     * Past the {@link ClientBubbles#MAX_SPEAKERS} sets kept, the one shown longest ago is dropped, by id and by speaker, and
     * its line that asks is let go, so the bubble leaves as it does when its set closes, rather than staying up for good.
     */
    @Test
    void theSetShownLongestAgoIsDroppedAndItsLineThatAsksLetGo() {
        ClientSpeaker first = new ClientSpeaker.OfEntity(1);
        try {
            ClientBubbles.keep(first, new SpeakerBubbles.Entry<>(4, null, new BubbleTimeline(ClientBubbles.now(), 0, 0, 20, 60, 10)));
            ClientReplies.show(1, first, 4, replies("a"), OptionalInt.empty());
            BubbleTimeline asking = ClientBubbles.entry(first, 4).timeline();
            assertFalse(asking.endedEarly(), "the line that asks stays up while its set shows");
            for (int i = 0; i < ClientBubbles.MAX_SPEAKERS; i++) {
                ClientReplies.show(100 + i, new ClientSpeaker.OfEntity(100 + i), -1, replies("b"), OptionalInt.empty());
            }
            assertEquals(ClientBubbles.MAX_SPEAKERS, ClientReplies.all().size());
            assertNull(ClientReplies.under(first), "the set shown longest ago is dropped");
            assertFalse(ClientReplies.all().containsKey(1));
            assertTrue(asking.endedEarly(), "and its line that asks is let go");
            assertEquals(100, idUnder(100), "the next oldest is kept");
        } finally {
            ClientBubbles.clear();
        }
    }

    /**
     * The sets by speaker follow the sets on every path: a set shown, one that takes another's place, a close, a speaker
     * dropped, a change of level and a reset.
     */
    @Test
    void theSetsBySpeakerFollowTheSets() {
        ClientSpeaker entity = new ClientSpeaker.OfEntity(3);
        ClientSpeaker point = new ClientSpeaker.AtPoint(new Vec3(1.5, 64, -3.25));
        ClientSpeaker block = new ClientSpeaker.AtBlock(new BlockPos(4, 70, 9));
        ClientReplies.show(1, entity, -1, replies("a"), OptionalInt.empty());
        ClientReplies.show(2, point, -1, replies("b"), OptionalInt.empty());
        ClientReplies.show(3, block, -1, replies("c"), OptionalInt.empty());
        ClientReplies.show(4, entity, -1, replies("d"), OptionalInt.empty());
        assertEquals(4, ClientReplies.under(entity).id(), "set 4 takes set 1's place");
        assertEquals(List.of(2, 3, 4), List.copyOf(ClientReplies.all().keySet()));
        long closed = 200;
        ClientBubbles.freezeAt(closed);
        try {
            ClientReplies.close(new CloseRepliesPayload(4, 0, Optional.empty()));
        } finally {
            ClientBubbles.unfreeze();
        }
        assertSame(ClientReplies.all().get(4), ClientReplies.under(entity), "a closed set is still its speaker's as it leaves");
        ClientReplies.playSets(closed + ReplyMotion.gone(true) - 1);
        assertSame(ClientReplies.all().get(4), ClientReplies.under(entity), "and is until its last reply has left");
        ClientReplies.forget(point);
        assertNull(ClientReplies.under(point), "a speaker dropped takes its set");
        assertEquals(List.of(3, 4), List.copyOf(ClientReplies.all().keySet()));
        ClientReplies.levelChanged();
        assertNull(ClientReplies.under(block), "a block's set is forgotten with the level");
        assertEquals(4, ClientReplies.under(entity).id(), "an entity's stays");
        assertEquals(List.of(4), List.copyOf(ClientReplies.all().keySet()));
        ClientReplies.show(5, block, -1, replies("e"), OptionalInt.empty());
        ClientReplies.playSets(closed + ReplyMotion.gone(true));
        assertNull(ClientReplies.under(entity), "a set gone at the client tick leaves its speaker");
        assertEquals(5, ClientReplies.under(block).id(), "an open one stays");
        assertEquals(List.of(5), List.copyOf(ClientReplies.all().keySet()));
        ClientReplies.show(6, entity, -1, replies("f"), OptionalInt.empty());
        assertEquals(6, ClientReplies.under(entity).id(), "and the speaker shows its next set");
        ClientReplies.clear();
        assertNull(ClientReplies.under(entity));
        assertNull(ClientReplies.under(block));
        assertEquals(Map.of(), ClientReplies.all());
    }

    @Test
    void aSentPickIsPendingOnTheReplyClicked() {
        ClientReplies.ReplySet set = set();
        assertEquals(-1, set.pending(), "no pick is pending in an open set");
        set.sendPick(1, SENT);
        assertEquals(ClientReplies.State.PENDING, set.state());
        assertEquals(1, set.pending());
        assertEquals(-1, set.picked(), "it isn't picked until the server says so");
    }

    @Test
    void aPickTheServerLeavesUnansweredOpensTheSetAgainAndForgetsTheReply() {
        ClientReplies.ReplySet set = set();
        set.sendPick(1, SENT);
        set.reopenIfUnanswered(SENT + ClientReplies.PICK_PENDING_TICKS - 1);
        assertEquals(ClientReplies.State.PENDING, set.state(), "still waiting a tick before the time is up");
        assertEquals(1, set.pending());
        set.reopenIfUnanswered(SENT + ClientReplies.PICK_PENDING_TICKS);
        assertEquals(ClientReplies.State.OPEN, set.state());
        assertEquals(-1, set.pending());
    }

    @Test
    void anOpenSetStaysOpenAsTheTicksGoBy() {
        ClientReplies.ReplySet set = set();
        set.reopenIfUnanswered(SENT + 10 * ClientReplies.PICK_PENDING_TICKS);
        assertEquals(ClientReplies.State.OPEN, set.state());
        assertEquals(-1, set.pending());
    }

    @Test
    void closingTheSetForgetsThePendingReply() {
        ClientReplies.ReplySet picked = set();
        picked.sendPick(1, SENT);
        picked.close(1, SENT + 2);
        assertEquals(ClientReplies.State.PICKED, picked.state());
        assertEquals(1, picked.picked());
        assertEquals(-1, picked.pending());
        assertEquals(SENT + 2, picked.closedAt());
        ClientReplies.ReplySet unpicked = set();
        unpicked.sendPick(0, SENT);
        unpicked.close(-1, SENT + 2);
        assertEquals(ClientReplies.State.CLOSED, unpicked.state());
        assertEquals(-1, unpicked.picked());
        assertEquals(-1, unpicked.pending());
    }

    /**
     * A reply's box keeps still, so a tag effect in its text is never called, even where this client can draw it: its words
     * show plain, the tag taken out, as on a client without the effect's code.
     */
    @Test
    void aTagEffectInAReplyShowsItsWordsPlainAndIsNeverCalled() {
        BarkEffect glow = BarkEffects.register(BarkEffect.tag(Identifier.fromNamespaceAndPath("client_replies_test", "glow")));
        int[] calls = {0};
        BarkClientEffects.registerLetterEffect(glow.id(), letter -> calls[0]++);
        Set<String> tags = new HashSet<>(BarkMarkup.TAG_NAMES);
        tags.add(glow.id().toString());
        try {
            ClientHandshake.received(new ServerHelloPayload(BarksProtocol.CURRENT, "0.16.0", tags, true, Map.of(), Set.of(),
                    Map.of(glow.id().toString(), EffectTiming.of(glow))));
            ParsedLine<Style> line = ClientBubbles.parse(
                    Component.literal("Sure, <client_replies_test:glow>gladly</client_replies_test:glow>."), ReaderValues.EMPTY);
            assertEquals("Sure, gladly.", line.plainText(), "the tag is taken out, and its words show");
            LineMotion motion = ClientReplies.motion(line, TypingSchedule.of(line.glyphs(), 0));
            assertFalse(motion.hasLetterEffects(), "no glyph is drawn alone for an effect that is never called");
            GlyphPose[] poses = new GlyphPose[line.glyphs().size()];
            for (int i = 0; i < poses.length; i++) {
                poses[i] = new GlyphPose();
            }
            motion.frame(20f, 0, false, false, 1, new BubbleTransform(), poses);
            assertEquals(0, calls[0], "the tag effect is never called");
        } finally {
            ClientHandshake.reset();
        }
    }
}
