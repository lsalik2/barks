package net.slk.barks.core.network;

import java.net.URI;
import java.util.Optional;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;

/**
 * The notes a player gets on join about Barks: one for a player who doesn't have it, and one for a player whose Barks is
 * older than the server's. Each is empty when the server has join notices off. Both are teal, to stand apart from the
 * server's other chat lines, and end with a link to Barks's Modrinth page.
 */
public final class JoinNotices {
    /** Barks's page on Modrinth, which both notes link to. Check it still matches the project's slug when publishing. */
    public static final URI MODRINTH = URI.create("https://modrinth.com/mod/barks");

    private JoinNotices() {
    }

    /**
     * The note for a player without Barks. Its English is only the fallback: this player has no Barks language file, so the
     * client shows the fallback as is.
     */
    public static Optional<Component> withoutBarks(int playerProtocol, boolean joinNotices) {
        if (!joinNotices || playerProtocol != BarksProtocol.NONE) {
            return Optional.empty();
        }
        return Optional.of(Component.translatableWithFallback("barks.join.without_barks",
                "This server shows speech bubbles with the Barks mod. Without it, you'll see what characters say in chat."
                        + " Get it at %s.", modrinthLink()).withStyle(ChatFormatting.DARK_AQUA));
    }

    /** The message for a client whose protocol is older than the server's, naming both versions, the server's first. */
    public static Optional<Component> olderVersion(ServerHelloPayload hello, int clientProtocol, String clientVersion) {
        if (!hello.joinNotices() || hello.protocol() <= clientProtocol) {
            return Optional.empty();
        }
        return Optional.of(Component.translatable("barks.join.older_version", hello.modVersion(), clientVersion,
                modrinthLink()).withStyle(ChatFormatting.DARK_AQUA));
    }

    /** The page's address without its scheme, underlined, opening the page when clicked. Minecraft asks first. */
    private static Component modrinthLink() {
        return Component.literal(MODRINTH.getHost() + MODRINTH.getPath()).withStyle(style -> style.withUnderlined(true)
                .withClickEvent(new ClickEvent.OpenUrl(MODRINTH))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(MODRINTH.toString()))));
    }
}
