package net.slk.barks.client.render;

import static net.minecraft.network.chat.Component.literal;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.scores.Team;
import net.slk.barks.api.BarkShape;
import net.slk.barks.client.render.BubbleRenderer.Anchor;
import net.slk.barks.client.render.BubbleRenderState.Painted;
import net.slk.barks.client.style.BubbleBox;
import net.slk.barks.client.style.BubbleMetrics;
import net.slk.barks.client.style.BubbleStyle;
import net.slk.barks.client.style.Styles;
import net.slk.barks.core.config.BubbleStyleKind;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.values.ReaderValues;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class NameTabsTest {
    /** The styles whose tab writes the name in a light colour, which the mockups draw with the text shadow. */
    private static final Set<BubbleStyleKind> LIGHT_NAMES = EnumSet.of(BubbleStyleKind.DEFAULT, BubbleStyleKind.PIXEL,
            BubbleStyleKind.PANEL, BubbleStyleKind.MARBLE, BubbleStyleKind.GILDED);
    /** A name 30 font pixels wide on a box whose text is 40 wide. */
    private static final int NAME = 30;
    private static final int TEXT = 40;

    @AfterEach
    void forget() {
        NameTabs.reset();
    }

    @Test
    void aGivenNameShows() {
        assertTrue(NameTabs.shows(true, literal("Sensei"), true, false, false));
    }

    @Test
    void anUnnamedMobsNameDoesNot() {
        assertFalse(NameTabs.shows(true, literal("Villager"), false, false, false), "a villager without a custom name");
    }

    @Test
    void anOlderServersPlayerStillShows() {
        // an older server sends no own-name field, so the client reads false for every line
        assertTrue(NameTabs.shows(true, literal("Steve"), false, true, false), "a player");
        assertTrue(NameTabs.shows(true, literal("Brann"), false, true, false), "a custom-named mob");
    }

    @Test
    void anEmptyNameNeverShows() {
        assertFalse(NameTabs.shows(true, Component.empty(), true, false, false));
        assertFalse(NameTabs.shows(true, Component.empty(), false, true, false), "not even for a player or a custom-named mob");
        assertFalse(NameTabs.shows(true, literal(""), true, true, false), "nor a given name with no text");
    }

    @Test
    void aBlankNameNeverShows() {
        assertFalse(NameTabs.shows(true, literal("   "), true, false, false), "a given name of spaces");
        assertFalse(NameTabs.shows(true, literal(" \t"), false, true, false), "nor a player's or a custom name of only spaces");
    }

    @Test
    void aNameVanillaHidesNeverShows() {
        assertFalse(NameTabs.shows(true, literal("Steve"), true, true, true), "a player whose name vanilla hides");
        assertFalse(NameTabs.shows(true, literal("Sensei"), true, false, true), "even one the line gives");
    }

    @Test
    void anArmorStandsNameKeepsItsTabAsVanillaKeepsItsTag() {
        // ArmorStandRenderer shows a stand's name by isCustomNameVisible alone, so an invisible stand (a hologram or a
        // narrator) still shows it, whatever its team
        assertFalse(NameTabs.followsTeamAndInvisibility(ArmorStand.class));
        assertTrue(NameTabs.followsTeamAndInvisibility(Villager.class));
        assertTrue(NameTabs.followsTeamAndInvisibility(Player.class));
        assertFalse(NameTabs.followsTeamAndInvisibility(ItemEntity.class), "an entity that isn't living");
    }

    @Test
    void aTeamThatHidesNamesHidesTheTab() {
        // As vanilla's LivingEntityRenderer.shouldShowName decides it, from the speaker's team and the player's
        assertFalse(NameTabs.nameShown(Team.Visibility.NEVER, false, false, false, true), "never");
        assertFalse(NameTabs.nameShown(Team.Visibility.NEVER, true, true, true, true), "never, even to a teammate");
        assertFalse(NameTabs.nameShown(Team.Visibility.HIDE_FOR_OTHER_TEAMS, true, false, false, true),
                "hidden from other teams, to a player on another");
        assertTrue(NameTabs.nameShown(Team.Visibility.HIDE_FOR_OTHER_TEAMS, true, true, false, true), "but shown to a teammate");
        assertTrue(NameTabs.nameShown(Team.Visibility.HIDE_FOR_OTHER_TEAMS, false, false, false, true),
                "and to a player on no team");
        assertFalse(NameTabs.nameShown(Team.Visibility.HIDE_FOR_OWN_TEAM, true, true, false, true),
                "hidden from its own team, to a teammate");
        assertTrue(NameTabs.nameShown(Team.Visibility.HIDE_FOR_OWN_TEAM, true, false, false, true), "but shown to another team");
        assertTrue(NameTabs.nameShown(Team.Visibility.HIDE_FOR_OWN_TEAM, false, false, false, true), "and to no team");
        assertTrue(NameTabs.nameShown(Team.Visibility.ALWAYS, true, false, false, true), "always");
        assertTrue(NameTabs.nameShown(null, false, false, false, true), "a speaker on no team");
    }

    @Test
    void anInvisibleSpeakersNameIsHidden() {
        assertFalse(NameTabs.nameShown(null, false, false, false, false), "on no team");
        assertFalse(NameTabs.nameShown(Team.Visibility.ALWAYS, true, true, false, false), "on a team that always shows names");
        assertFalse(NameTabs.nameShown(Team.Visibility.HIDE_FOR_OWN_TEAM, true, false, false, false), "to another team");
        assertTrue(NameTabs.nameShown(Team.Visibility.HIDE_FOR_OTHER_TEAMS, true, true, true, false),
                "but shown to a teammate whose team sees its invisible members");
    }

    @Test
    void theOptionTurnsThemOff() {
        assertFalse(NameTabs.shows(false, literal("Sensei"), true, false, false));
        assertFalse(NameTabs.shows(false, literal("Steve"), false, true, false), "a player's too");
    }

    @Test
    void theTabGoesOnTheNewestOnceItsBoxIsOpen() {
        assertEquals(0, NameTabs.tabSource(3, true, 1), "the newest, its box open, takes it from the one above");
        assertEquals(0, NameTabs.tabSource(3, true, 0), "and keeps it");
        assertEquals(0, NameTabs.tabSource(1, true, -1), "a speaker's only bubble");
        assertEquals(-1, NameTabs.tabSource(0, true, -1), "none when no bubble is drawn");
    }

    @Test
    void untilThenTheBubbleThatCarriedItKeepsIt() {
        // A new line whose box opens as it arrives (unroll, unfold, puff): the name stays where it was meanwhile, so it never
        // goes missing between lines
        assertEquals(1, NameTabs.tabSource(2, false, 1));
        assertEquals(2, NameTabs.tabSource(3, false, 2), "the top one too, when it had it");
    }

    @Test
    void aSpeakersFirstLineTakesItAsItsBoxOpens() {
        assertEquals(0, NameTabs.tabSource(1, false, -1), "no bubble had it: the newest, its tab painted once its box is open");
        assertEquals(0, NameTabs.tabSource(2, false, -1), "nor when the one above never had it");
        assertEquals(0, NameTabs.tabSource(2, false, 2), "nor when the one that had it is no longer drawn");
    }

    @Test
    void aTabbedSpeakersNameTagIsHidden() {
        NameTabs.beginFrame();
        NameTabs.tabbed(7);
        NameTabs.beginFrame();
        assertTrue(NameTabs.hidesNameTag(7), "for the frame after the one that marked it");
    }

    @Test
    void aSpeakerNoLongerDrawnGetsItsNameTagBack() {
        NameTabs.beginFrame();
        NameTabs.tabbed(7);
        NameTabs.beginFrame();
        NameTabs.beginFrame();
        assertFalse(NameTabs.hidesNameTag(7), "a frame passed without marking it");
    }

    @Test
    void anUntabbedSpeakerKeepsItsNameTag() {
        assertFalse(NameTabs.hidesNameTag(7), "before any frame");
        NameTabs.beginFrame();
        NameTabs.tabbed(8);
        NameTabs.beginFrame();
        assertFalse(NameTabs.hidesNameTag(7), "another speaker's mark");
        assertTrue(NameTabs.hidesNameTag(8));
    }

    @Test
    void aHiddenNameTagLowersTheStackButNotWhereItsRangeIsMeasuredFrom() {
        // Measured from where the stack stands, a hidden tag would lower it out of range at the range's edge, which would
        // bring the tag back, then the bubble, and the tag would blink every frame.
        Vec3 attachment = new Vec3(3.5, 70.25, -5.5);
        Anchor shown = Anchor.ofEntity(attachment, true, false);
        Anchor hidden = Anchor.ofEntity(attachment, true, true);
        assertEquals(shown.measured(), hidden.measured(), "the same point, hidden or not");
        assertEquals(attachment.add(0, 0.5, 0), hidden.measured(), "over the name tag");
        assertEquals(attachment.add(0, 0.5, 0), shown.stands(), "a shown tag: it stands over it");
        assertEquals(attachment.add(0, 0.1, 0), hidden.stands(), "a hidden tag: it stands over the head");
        for (boolean tabbed : new boolean[] {false, true}) {
            Anchor noTag = Anchor.ofEntity(attachment, false, tabbed);
            assertEquals(attachment.add(0, 0.1, 0), noTag.stands(), "no tag showing: over the head, tabbed or not");
            assertEquals(noTag.stands(), noTag.measured());
        }
    }

    @Test
    void aMarkCountsOnlyOnceItsFrameIsDone() {
        // The entities' name tags are read before the bubbles mark their speakers, so a frame's marks are read by the next
        // frame, by its name tags and its anchors alike.
        NameTabs.beginFrame();
        NameTabs.tabbed(7);
        assertFalse(NameTabs.hidesNameTag(7));
    }

    @Test
    void aResetGivesEveryNameTagBack() {
        NameTabs.beginFrame();
        NameTabs.tabbed(7);
        NameTabs.beginFrame();
        NameTabs.reset();
        assertFalse(NameTabs.hidesNameTag(7), "as on a new level, whose entities may have the old one's ids");
        NameTabs.tabbed(8);
        NameTabs.reset();
        NameTabs.beginFrame();
        assertFalse(NameTabs.hidesNameTag(8), "a mark of the frame under way is forgotten too");
    }

    @Test
    void aReplyNeverShows() {
        // A reply's bubble, as ClientReplies makes it: the asking speaker's entity, an empty name, not its own.
        ShowBarkPayload reply = new ShowBarkPayload(7, -1, literal("I'm ready."), BarkShape.SPEECH,
                Identifier.fromNamespaceAndPath("barks", "neutral"), Optional.empty(), 0, 0, 0, 24f, OptionalInt.empty(), false,
                Component.empty(), ReaderValues.EMPTY, Optional.empty(), Optional.empty(), Optional.empty());
        assertFalse(NameTabs.shows(true, reply.speakerName(), reply.ownName(), true, false), "not even under a player");
    }

    @Test
    void aLightNameHasTheTextShadow() {
        assertTrue(NameTabs.shadowed(0xFFFFFFFF), "white");
        assertTrue(NameTabs.shadowed(0xFF646465), "red, green and blue adding up to 301");
        assertFalse(NameTabs.shadowed(0xFF646464), "300 is dark");
        assertFalse(NameTabs.shadowed(0x00646464), "the alpha doesn't count");
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            assertEquals(LIGHT_NAMES.contains(kind), NameTabs.shadowed(Styles.of(kind).tab().nameColor()), kind.name());
        }
    }

    @Test
    void aTabbedLookCarriesTheNameWhereTheTabPutIt() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            BubbleStyle style = Styles.of(kind);
            Painted look = BubbleRenderer.paint(style, box(1f, 1f, false).withTab(NAME), style.centredText(), false, 0,
                    "Sensei");
            assertNotNull(look.tabText(), kind.name());
            BubbleMetrics metrics = style.paint(box(1f, 1f, false).withTab(NAME), (x0, y0, x1, y1, argb) -> { });
            assertTrue(look.top() < 0, kind.name());
            assertEquals(metrics.top(), look.top(), kind.name());
            assertEquals(metrics.tabX(), look.tabX(), kind.name());
            assertEquals(metrics.tabY(), look.tabY(), kind.name());
            assertEquals(style.tab().nameColor(), look.tabColor(), kind.name());
            assertEquals(LIGHT_NAMES.contains(kind), look.tabShadow(), kind.name());
        }
    }

    @Test
    void aBoxWithoutATabHasNoNameAndNoRoomAboveIt() {
        Painted look = BubbleRenderer.paint(Styles.of(BubbleStyleKind.DEFAULT), box(1f, 1f, false), true, false, 0, null);
        assertNull(look.tabText());
        assertEquals(0, look.top());
    }

    @Test
    void theTabsRoomIsKeptWhileItsBoxOpens() {
        // The tab paints only once its box is fully open, but the room it takes is kept from the start, so a stack doesn't
        // jump when it shows.
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            boolean centred = Styles.of(kind).centredText();
            int top = BubbleRenderer.paint(Styles.of(kind), box(1f, 1f, false).withTab(NAME), centred, false, 0, "Sensei")
                    .top();
            for (BubbleBox opening : List.of(box(0.5f, 1f, false), box(1f, 0.5f, false), box(1f, 1f, true))) {
                Painted look = BubbleRenderer.paint(Styles.of(kind), opening.withTab(NAME), centred, false, 0, "Sensei");
                assertNull(look.tabText(), kind + " " + opening);
                assertEquals(top, look.top(), kind + " " + opening);
            }
        }
    }

    @Test
    void onlyTheBubbleCarryingTheTabMakesRoomForIt() {
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            boolean centred = Styles.of(kind).centredText();
            Painted carrying = BubbleRenderer.paint(Styles.of(kind), box(1f, 1f, false).withTab(NAME), centred, false, 0,
                    "Sensei");
            Painted left = BubbleRenderer.paint(Styles.of(kind), box(1f, 1f, false).withTab(NAME).withTabGone(true), centred,
                    false, 0, null);
            Painted plain = BubbleRenderer.paint(Styles.of(kind), box(1f, 1f, false), centred, false, 0, null);
            assertTrue(carrying.top() < 0, kind.name());
            assertEquals(carrying.bottom() - carrying.top(), BubbleRenderer.stackHeight(carrying, 1f), kind + ": its tab's room");
            assertEquals(Math.round((carrying.bottom() - carrying.top()) * 0.9f), BubbleRenderer.stackHeight(carrying, 0.9f),
                    kind + ": at its scale");
            for (Painted untabbed : List.of(left, plain)) {
                assertNull(untabbed.tabText(), kind.name());
                assertEquals(0, untabbed.top(), kind + ": no room above a bubble without a tab, so the plain gap");
                assertEquals(untabbed.bottom(), BubbleRenderer.stackHeight(untabbed, 1f), kind.name());
            }
        }
    }

    @Test
    void theRoomMovesWithTheTabSoTheBubblesAboveMoveOnlyAsANewLineMovesThem() {
        // A carries the tab with C above it. A new line, B, arrives with its box open and takes the tab in its first frame:
        // A gives up its room as B takes it, so C rises by B and a gap, as it would with no tabs at all.
        int[] gap = {BubbleRenderer.STACK_GAP};
        int[] gaps = {BubbleRenderer.STACK_GAP, BubbleRenderer.STACK_GAP};
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            boolean centred = Styles.of(kind).centredText();
            int tabbed = BubbleRenderer.stackHeight(BubbleRenderer.paint(Styles.of(kind), box(1f, 1f, false).withTab(NAME),
                    centred, false, 0, "Sensei"), 1f);
            int left = BubbleRenderer.stackHeight(BubbleRenderer.paint(Styles.of(kind), box(1f, 1f, false).withTab(NAME)
                    .withTabGone(true), centred, false, 0, null), 1f);
            int plain = BubbleRenderer.stackHeight(BubbleRenderer.paint(Styles.of(kind), box(1f, 1f, false), centred, false, 0,
                    null), 1f);
            int[] before = Placement.stackOffsets(new int[] {tabbed, plain}, gap);
            int[] after = Placement.stackOffsets(new int[] {tabbed, left, plain}, gaps);
            int[] untabbedBefore = Placement.stackOffsets(new int[] {plain, plain}, gap);
            int[] untabbedAfter = Placement.stackOffsets(new int[] {plain, plain, plain}, gaps);
            assertEquals(untabbedAfter[2] - untabbedBefore[1], after[2] - before[1], kind + ": C rises by B and a gap");
            assertEquals(tabbed - plain + untabbedAfter[1] - untabbedBefore[0], after[1] - before[0],
                    kind + ": A rises by B, the room B's tab takes and a gap");
        }
    }

    @Test
    void anOpeningBoxWidenedForItsTabKeepsItsTextInItsMiddle() {
        // A short line under a long name: the box is widened for its tab, and while it opens its text stays as far from its
        // middle as in the open box.
        int name = 100;
        for (BubbleStyleKind kind : BubbleStyleKind.values()) {
            boolean centred = Styles.of(kind).centredText();
            Painted open = BubbleRenderer.paint(Styles.of(kind), box(4, 1f, 1f).withTab(name), centred, false, 0, "Sensei");
            Painted half = BubbleRenderer.paint(Styles.of(kind), box(4, 0.5f, 1f).withTab(name), centred, false, 0, "Sensei");
            assertTrue(half.width() < open.width(), kind.name());
            assertEquals(open.textX() + Math.floorDiv(half.width() - open.width(), 2), half.textX(), kind.name());
        }
    }

    /** A line's payload from a speaker of that name, given by the mod. */
    private static ShowBarkPayload line(String name) {
        return new ShowBarkPayload(7, 1, literal("Breathe."), BarkShape.SPEECH, Identifier.fromNamespaceAndPath("barks", "neutral"),
                Optional.empty(), 0, 0, 0, 24f, OptionalInt.empty(), false, literal(name), ReaderValues.EMPTY, Optional.empty(),
                Optional.empty(), Optional.empty(), true);
    }

    /** A box of {@link #TEXT} by a line, opened that far, or with only its tail showing. */
    private static BubbleBox box(float widthOpen, float heightOpen, boolean bodyHidden) {
        BubbleBox rest = BubbleBox.of(TEXT, 9, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f);
        return new BubbleBox(rest.textWidth(), rest.textHeight(), rest.shape(), rest.tail(), rest.tint(), rest.darkness(),
                rest.edge(), 0, widthOpen, heightOpen, bodyHidden ? 0.5f : 1f, bodyHidden, 0);
    }

    /** A box {@code textWidth} by a line, opened that far. */
    private static BubbleBox box(int textWidth, float widthOpen, float heightOpen) {
        BubbleBox rest = BubbleBox.of(textWidth, 9, BarkShape.SPEECH, true, OptionalInt.empty(), 0.35f);
        return new BubbleBox(rest.textWidth(), rest.textHeight(), rest.shape(), rest.tail(), rest.tint(), rest.darkness(),
                rest.edge(), 0, widthOpen, heightOpen, 1f, false, 0);
    }
}
