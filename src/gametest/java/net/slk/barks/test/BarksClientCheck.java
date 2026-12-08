package net.slk.barks.test;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestServerContext;
import net.fabricmc.fabric.api.client.gametest.v1.context.TestSingleplayerContext;
import net.fabricmc.fabric.api.client.message.v1.ClientReceiveMessageEvents;
import net.minecraft.world.entity.EntityTypes;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.client.ClientBubble;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientHandshake;
import net.slk.barks.client.SpeakerBubbles;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.NamedColor;
import net.slk.barks.core.markup.Paint;
import net.slk.barks.core.markup.TagLook;
import net.slk.barks.core.markup.TextStyler;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.ServerHelloPayload;

/**
 * The client's bubble state in singleplayer: a line said on the server reaches the client, the per-speaker limit fades the
 * oldest bubble, and an interrupt fades the line it cut off (whose end arrives after the next line's show). A speaker the
 * client doesn't have loaded (a marker, never sent to clients) speaks in chat instead (R14), and with reduced motion a line's
 * text appears whole, so its voice blips once.
 *
 * <p>It also checks the handshake through its effects: the server recorded this client's protocol 1, since a protocol-0
 * player would get the villager's lines in chat rather than as bubbles, and would get the join note about Barks, which never
 * arrives.
 */
@SuppressWarnings("UnstableApiUsage")
public class BarksClientCheck implements FabricClientGameTest {
    private static final String SAY = "bark say @e[type=villager,limit=1] ";
    /** The text of every system message the server sent this client, in order. */
    private static final List<String> SERVER_CHAT = new CopyOnWriteArrayList<>();

    /** What the check reads of one bubble, copied on the client thread. */
    private record Seen(int lineId, String text, boolean fading) {}

    @Override
    public void runTest(ClientGameTestContext context) {
        ClientReceiveMessageEvents.GAME.register((message, overlay) -> SERVER_CHAT.add(message.getString()));
        ClientConfig original = context.computeOnClient(mc -> BarksConfig.client());
        try (TestSingleplayerContext singleplayer = context.worldBuilder().create()) {
            TestServerContext server = singleplayer.getServer();
            server.runCommand("execute at @p run summon villager ~ ~ ~3 {NoAI:1b}");
            int id = server.computeOnServer(s -> s.overworld().getEntities(EntityTypes.VILLAGER, v -> true).getFirst().getId());

            Set<String> expectedTags = new HashSet<>(BarkMarkup.TAG_NAMES);
            expectedTags.add("barks_test:technique");
            // the test mod's tag effects join the tags, so a client before 0.16 drops them
            expectedTags.add("barks_test:jitter");
            expectedTags.add("barks_test:glow");
            expectedTags.add("barks_test:runaway");
            ServerHelloPayload hello = context.computeOnClient(mc -> ClientHandshake.hello().orElse(null));
            check(hello != null && hello.protocol() == BarksProtocol.CURRENT && hello.tags().equals(expectedTags),
                    "the client kept the server's hello after joining: " + hello);
            check(hello.modTags().equals(Map.of("barks_test:technique", new TagLook(new Paint.Named(NamedColor.DARK_AQUA), TextStyler.BOLD)))
                            && ClientHandshake.modTags().equals(hello.modTags()),
                    "the hello carries the test mod's tag: " + hello.modTags());
            check(hello.largeItems().contains("minecraft:totem_of_undying") && ClientHandshake.largeItems().equals(hello.largeItems()),
                    "the hello lists the large picture: " + hello.largeItems());
            check(hello.effects().keySet().equals(Set.of("barks_test:jitter", "barks_test:glow", "barks_test:sway", "barks_test:flicker",
                            "barks_test:static", "barks_test:crackle", "barks_test:runaway")),
                    "the hello names the test mod's seven effects: " + hello.effects());

            // A line reaches the client's bubbles at once, and types (copied to the chat, and voiced) in its 3 ticks.
            server.runCommand(SAY + "\"Hello\" {chat:true,voice:\"barks:villager\"}");
            context.waitFor(mc -> ClientBubbles.forEntity(id).size() == 1, 5);
            List<Seen> seen = seen(context, id);
            check(seen.size() == 1 && seen.getFirst().text().equals("Hello") && !seen.getFirst().fading(),
                    "one bubble, \"Hello\", shows within 5 ticks: " + seen);
            context.waitTicks(10);
            int revealed = context.computeOnClient(mc -> ClientBubbles.forEntity(id).getFirst().bubble().revealedSoFar().get());
            check(revealed == 5, "\"Hello\" has typed all 5 glyphs: " + revealed);

            // Four more lines: they start 48, 56, 64 and 72 ticks after "Hello", which would live 123 ticks without the limit.
            for (String word : List.of("One", "Two", "Three", "Four")) {
                server.runCommand(SAY + "\"" + word + "\" {duration:1}");
            }
            context.waitTicks(80);
            seen = seen(context, id);
            check(seen.stream().filter(b -> !b.fading()).count() <= 3, "at most 3 bubbles are not fading: " + seen);
            check(seen.stream().noneMatch(b -> b.text().equals("Hello") && !b.fading()),
                    "the oldest, \"Hello\", was pushed out by the limit: " + seen);
            check(seen.getLast().text().equals("Four"), "the newest is the last line said: " + seen);

            // Ends for a line the client never saw, or for an entity with no bubbles, change nothing.
            List<Seen> before = seen;
            context.runOnClient(mc -> {
                ClientBubbles.end(new EndBarkPayload(id, Integer.MAX_VALUE, BarkOutcome.CANCELLED, Optional.empty(), 0));
                ClientBubbles.end(new EndBarkPayload(Integer.MIN_VALUE, 0, BarkOutcome.INTERRUPTED, Optional.empty(), 0));
            });
            seen = seen(context, id);
            check(seen.equals(before), "unknown ends are ignored: " + before + " then " + seen);

            // An interrupt: the line it cuts off fades, fast, though its end arrives after the interrupting line's show.
            server.runCommand(SAY + "\"Hold on\"");
            context.waitFor(mc -> has(id, "Hold on"), 5);
            server.runCommand(SAY + "\"Now!\" {interrupt:true}");
            context.waitFor(mc -> has(id, "Now!"), 5);
            context.waitTick();
            seen = seen(context, id);
            check(seen.stream().anyMatch(b -> b.text().equals("Hold on") && b.fading()), "the interrupted line is fading: " + seen);
            check(seen.stream().anyMatch(b -> b.text().equals("Now!") && !b.fading()), "the interrupting line is not: " + seen);
            context.waitTicks(5);
            seen = seen(context, id);
            check(seen.stream().noneMatch(b -> b.text().equals("Hold on")), "an interrupted bubble fades out within 4 ticks: " + seen);
            List<String> villagerChat = SERVER_CHAT.stream()
                    .filter(m -> List.of("Hello", "One", "Two", "Three", "Four", "Hold on", "Now!").stream().anyMatch(m::endsWith))
                    .toList();
            check(villagerChat.isEmpty(), "the villager's lines came as bubbles only, never from the server's chat: " + villagerChat);
            check(SERVER_CHAT.stream().noneMatch(m -> m.contains("Barks mod")),
                    "a client with Barks gets no join note: " + SERVER_CHAT);

            // R14: clients are never sent a marker, so the line comes in chat, from the server, and no bubble shows.
            server.runCommand("execute at @p run summon marker ~ ~ ~2");
            server.runCommand("bark say @e[type=marker,limit=1] \"Marker line\" {speaker_name:\"Post\"}");
            context.waitFor(mc -> SERVER_CHAT.contains("Post: Marker line"), 5);
            boolean markerBubble = context.computeOnClient(mc -> ClientBubbles.all().values().stream()
                    .flatMap(speaker -> speaker.entries().stream())
                    .anyMatch(e -> e.bubble().payload().text().getString().equals("Marker line")));
            check(!markerBubble, "no bubble shows for the marker's line");

            // Reduced motion: the whole text appears at once, so the voice blips once, on its first glyph, and never after.
            context.runOnClient(mc -> {
                ClientConfig reduced = new ClientConfig();
                reduced.reducedMotion = true;
                BarksConfig.setClient(reduced);
            });
            String still = "Reduced motion shows it all at once";
            server.runCommand(SAY + "\"" + still + "\" {voice:\"barks:blip\",interrupt:true}");
            context.waitFor(mc -> has(id, still), 5);
            context.waitTicks(2);
            int[] typed = context.computeOnClient(mc -> {
                ClientBubble bubble = ClientBubbles.forEntity(id).getLast().bubble();
                return new int[] {bubble.revealedSoFar().get(), bubble.line().glyphs().size()};
            });
            check(typed[0] == typed[1], "with reduced motion every glyph is revealed at once (one blip): " + typed[0] + " of " + typed[1]);
        } finally {
            context.runOnClient(mc -> BarksConfig.setClient(original));
        }
    }

    private static List<Seen> seen(ClientGameTestContext context, int id) {
        return context.computeOnClient(mc -> ClientBubbles.forEntity(id).stream()
                .map(e -> new Seen(e.lineId(), e.bubble().payload().text().getString(), e.timeline().endedEarly()))
                .toList());
    }

    /** Whether the entity shows a bubble with the text. Called on the client thread. */
    private static boolean has(int id, String text) {
        for (SpeakerBubbles.Entry<ClientBubble> e : ClientBubbles.forEntity(id)) {
            if (e.bubble().payload().text().getString().equals(text)) {
                return true;
            }
        }
        return false;
    }

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
