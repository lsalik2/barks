package net.slk.barks.core.network;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import org.junit.jupiter.api.Test;

/** When a player is told about Barks on join: a client without it, and a client older than the server. */
class JoinNoticesTest {
    private static TranslatableContents contents(Optional<Component> m) {
        return (TranslatableContents) m.orElseThrow().getContents();
    }

    private static ServerHelloPayload hello(int protocol, String version, boolean on) {
        return new ServerHelloPayload(protocol, version, Set.of(), on);
    }

    private static String text(Object arg) {
        return arg instanceof Component c ? c.getString() : String.valueOf(arg);
    }

    @Test
    void aPlayerWithoutBarksGetsTheNote() {
        TranslatableContents note = contents(JoinNotices.withoutBarks(BarksProtocol.NONE, true));
        assertEquals("barks.join.without_barks", note.getKey());
        assertEquals("This server shows speech bubbles with the Barks mod. Without it, you'll see what characters say in chat."
                + " Get it at %s.", note.getFallback());
        assertEquals(List.of("modrinth.com/mod/barks"), Arrays.stream(note.getArgs()).map(JoinNoticesTest::text).toList());
    }

    @Test
    void bothNotesAreTealAndLinkToModrinth() {
        List<Component> notes = List.of(JoinNotices.withoutBarks(BarksProtocol.NONE, true).orElseThrow(),
                JoinNotices.olderVersion(hello(2, "0.7.0", true), 1, "0.6.0").orElseThrow());
        for (Component note : notes) {
            assertEquals(Style.EMPTY.withColor(ChatFormatting.DARK_AQUA).getColor(), note.getStyle().getColor());
            Object[] args = ((TranslatableContents) note.getContents()).getArgs();
            Style link = ((Component) args[args.length - 1]).getStyle();
            assertEquals(new ClickEvent.OpenUrl(URI.create("https://modrinth.com/mod/barks")), link.getClickEvent());
            assertTrue(link.isUnderlined());
            assertTrue(link.getHoverEvent() instanceof HoverEvent.ShowText);
        }
    }

    @Test
    void aPlayerWithBarksGetsNoNote() {
        assertEquals(Optional.empty(), JoinNotices.withoutBarks(BarksProtocol.FIRST, true));
    }

    @Test
    void anOlderClientGetsTheMessageWithBothVersions() {
        TranslatableContents message = contents(JoinNotices.olderVersion(hello(2, "0.7.0", true), 1, "0.6.0"));
        assertEquals("barks.join.older_version", message.getKey());
        assertEquals(List.of("0.7.0", "0.6.0", "modrinth.com/mod/barks"),
                Arrays.stream(message.getArgs()).map(JoinNoticesTest::text).toList());
    }

    /** 0.15.0 speaks protocol 8, so a 0.14 player, still on protocol 7, is told their Barks is older. */
    @Test
    void a014PlayerOnA015ServerGetsTheMessage() {
        TranslatableContents message = contents(JoinNotices.olderVersion(hello(BarksProtocol.EIGHTH, "0.15.0", true),
                BarksProtocol.SEVENTH, "0.14.0"));
        assertEquals(List.of("0.15.0", "0.14.0", "modrinth.com/mod/barks"),
                Arrays.stream(message.getArgs()).map(JoinNoticesTest::text).toList());
    }

    @Test
    void theSameProtocolOrANewerClientGetsNoMessage() {
        assertEquals(Optional.empty(), JoinNotices.olderVersion(hello(1, "0.6.1", true), 1, "0.6.0"));
        assertEquals(Optional.empty(), JoinNotices.olderVersion(hello(1, "0.6.0", true), 2, "0.7.0"));
    }

    @Test
    void joinNoticesOffSilencesBoth() {
        assertEquals(Optional.empty(), JoinNotices.withoutBarks(BarksProtocol.NONE, false));
        assertEquals(Optional.empty(), JoinNotices.olderVersion(hello(2, "0.7.0", false), 1, "0.6.0"));
    }
}
