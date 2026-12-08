package net.slk.barks.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.junit.jupiter.api.Test;

/**
 * What a reply and a set of replies refuse and answer without a running level. What needs a speaker, a reply's turns and where
 * a scene hangs its replies, is game-tested in BarksRepliesTests.
 */
class BarkReplyTest {
    private static final Component TEXT = Component.literal("Yes");

    @Test
    void aReplyNeedsAnId() {
        assertThrows(IllegalArgumentException.class, () -> BarkReply.of("", TEXT));
        assertThrows(IllegalArgumentException.class, () -> BarkReply.of(" ", TEXT));
        assertThrows(NullPointerException.class, () -> BarkReply.of(null, TEXT));
        assertThrows(NullPointerException.class, () -> BarkReply.of("a", null));
    }

    @Test
    void aReplyIsForOnePlayerOrAnyone() {
        UUID u = UUID.randomUUID();
        BarkReply one = BarkReply.of("a", TEXT).by(u);
        assertEquals(Optional.of(u), one.player());
        assertFalse(one.isByAnyone());
        BarkReply anyone = one.byAnyone();
        assertEquals(Optional.empty(), anyone.player());
        assertTrue(anyone.isByAnyone());
        BarkReply fresh = BarkReply.of("a", TEXT);
        assertEquals(Optional.empty(), fresh.player());
        assertFalse(fresh.isByAnyone());
    }

    @Test
    void goToAndEndsReplaceEachOther() {
        BarkReply ends = BarkReply.of("a", TEXT).goTo("x").end();
        assertEquals(Optional.empty(), ends.moment());
        assertTrue(ends.ends());
        BarkReply goes = BarkReply.of("a", TEXT).end().goTo("x");
        assertEquals(Optional.of("x"), goes.moment());
        assertFalse(goes.ends());
    }

    @Test
    void repliesNeedDistinctIds() {
        assertThrows(IllegalArgumentException.class, BarkReplies::of);
        assertThrows(IllegalArgumentException.class, () -> BarkReplies.of(List.of()));
        assertThrows(IllegalArgumentException.class, () -> BarkReplies.of(BarkReply.of("a", TEXT), BarkReply.of("a", Component.literal("No"))));
        assertEquals(2, BarkReplies.of(BarkReply.of("a", TEXT), BarkReply.of("b", TEXT)).replies().size());
        assertEquals(Optional.empty(), BarkReplies.of(BarkReply.of("a", TEXT)).under());
    }

    @Test
    void repliesCompareByValue() {
        Predicate<ServerPlayer> check = p -> true;
        BarkReply one = BarkReply.of("a", TEXT).byAnyone().goTo("x").showIf(check);
        BarkReply two = BarkReply.of("a", Component.literal("Yes")).byAnyone().goTo("x").showIf(check);
        assertEquals(one, two);
        assertEquals(one.hashCode(), two.hashCode());
        assertNotEquals(one, one.end());
        assertNotEquals(one, BarkReply.of("b", TEXT).byAnyone().goTo("x").showIf(check));
        assertEquals(BarkReplies.of(one), BarkReplies.of(two));
        assertEquals(BarkReplies.of(one).hashCode(), BarkReplies.of(two).hashCode());
    }
}
