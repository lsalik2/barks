package net.slk.barks.test;

import com.mojang.authlib.GameProfile;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.loader.api.FabricLoader;
import io.netty.buffer.Unpooled;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.KeybindContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.entity.npc.villager.Villager;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkVoices;
import net.slk.barks.api.Barks;
import net.slk.barks.api.StartedLine;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.Extras;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.BarkTransport;
import net.slk.barks.core.server.ChatFallback;
import net.slk.barks.core.server.PlayerProtocols;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.fabric.FabricBarkTransport;
import net.minecraft.gametest.framework.GameTestHelper;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;

/** Server game tests, run by ./gradlew runGameTest on a headless game test server (and so by ./gradlew build). */
public class BarksServerTests {
    private static final Identifier NEUTRAL = Identifier.fromNamespaceAndPath("barks", "neutral");

    /** The last bark the capture listener saw with the text "opts-check". */
    private static final AtomicReference<Bark> OPTS_SEEN = new AtomicReference<>();

    /** Each test's watcher of the Started events of its own speaker, by the speaker's UUID: see {@link #watchStarted}. */
    private static final Map<UUID, Consumer<StartedLine>> STARTED_WATCHERS = new ConcurrentHashMap<>();

    /** The "order-" lines the first and the second listener of a pair saw, in order: see {@link #startedOrderHoldsOnlyUntilAnEarlierListenerEndsTheLine}. */
    private static final List<String> ORDER_FIRST = new CopyOnWriteArrayList<>();
    private static final List<String> ORDER_SECOND = new CopyOnWriteArrayList<>();

    // Registered once for the whole run, as listeners are global: each acts only on its own marker text, so no other test sees it.
    static {
        BarkEvents.registerBeforeSay((speaker, bark) -> bark.text().getString().equals("cancel-me") ? null : bark);
        BarkEvents.registerBeforeSay((speaker, bark) -> bark.text().getString().equals("short-me") ? bark.toBuilder().duration(1).build() : bark);
        // A word filter, for moderation: it rewrites the line's text.
        BarkEvents.registerBeforeSay((speaker, bark) -> bark.text().getString().equals("filter-me")
                ? bark.toBuilder().text(Component.literal("*****")).build() : bark);
        BarkEvents.registerBeforeSay((speaker, bark) -> {
            if (bark.text().getString().equals("throw-me")) {
                throw new IllegalStateException("a deliberately failing listener (beforeSayListenerThatThrowsIsSkipped)");
            }
            return bark;
        });
        BarkEvents.registerBeforeSay((speaker, bark) -> {
            if (bark.text().getString().equals("link-me")) {
                throw new NoClassDefFoundError("a deliberately missing class (linkageErrorsAreCaught)");
            }
            return bark;
        });
        BarkEvents.registerBeforeSay((speaker, bark) -> {
            if (bark.text().getString().equals("sneaky-me")) {
                sneaky(new IOException("a deliberately undeclared checked exception (undeclaredCheckedExceptionFromAListenerIsCaught)"));
            }
            return bark;
        });
        BarkEvents.registerBeforeSay((speaker, bark) -> {
            if (bark.text().getString().equals("opts-check")) {
                OPTS_SEEN.set(bark);
            }
            return bark;
        });
        // Started listeners, as global: the first throws for its own marker texts, and the second hands each line to the
        // watcher of its speaker, if a test watches that speaker. So the second is the "next listener" after a throwing one.
        BarkEvents.registerStarted(new ThrowingStartedListener());
        BarkEvents.registerStarted(line -> {
            Consumer<StartedLine> watcher = line.speaker().entity().map(entity -> STARTED_WATCHERS.get(entity.getUUID())).orElse(null);
            if (watcher != null) {
                watcher.accept(line);
            }
        });
        // A pair, the first registered before the second, for the order across listeners: both note each "order-" line they
        // get, the second with its outcome so far, and the first cancels "order-cancel-me" as it starts.
        BarkEvents.registerStarted(line -> {
            String text = line.bark().text().getString();
            if (text.startsWith("order-")) {
                ORDER_FIRST.add(text);
                if (text.equals("order-cancel-me")) {
                    line.handle().cancel();
                }
            }
        });
        BarkEvents.registerStarted(line -> {
            String text = line.bark().text().getString();
            if (text.startsWith("order-")) {
                ORDER_SECOND.add(text + " " + line.handle().outcome().map(Enum::name).orElse("playing"));
            }
        });
    }

    /** A Started listener that fails on purpose for "started-throw-me" and "started-link-me". A named class, so its name can be found in the log. */
    private static final class ThrowingStartedListener implements BarkEvents.Started {
        @Override
        public void started(StartedLine line) {
            String text = line.bark().text().getString();
            if (text.equals("started-throw-me")) {
                throw new IllegalStateException("a deliberately failing Started listener (startedListenerThatThrowsIsLoggedAndSkipped)");
            }
            if (text.equals("started-link-me")) {
                throw new NoClassDefFoundError("a deliberately missing class (startedListenerThatThrowsIsLoggedAndSkipped)");
            }
        }
    }

    /** Collects what Barks logs at ERROR, while it is attached: each message, with the class of what was thrown. */
    private static final class BarksErrors extends AbstractAppender {
        private final List<String> seen = new CopyOnWriteArrayList<>();

        private BarksErrors() {
            super("BarksServerTests", null, null, true, Property.EMPTY_ARRAY);
        }

        @Override
        public void append(LogEvent event) {
            if (event.getLevel() == org.apache.logging.log4j.Level.ERROR && "barks".equals(event.getLoggerName())) {
                Throwable thrown = event.getThrown();
                seen.add(event.getMessage().getFormattedMessage() + " (" + (thrown == null ? "nothing thrown" : thrown.getClass().getName()) + ")");
            }
        }
    }

    /** Throws a checked exception without declaring it, as a Kotlin lambda or Lombok's {@code @SneakyThrows} can. */
    @SuppressWarnings("unchecked")
    private static <E extends Throwable> void sneaky(Throwable thrown) throws E {
        throw (E) thrown;
    }

    /**
     * A transport for engines a test makes itself that sends nothing. Game tests have no real players; another test's mock
     * players may be in the level, and to this transport they have no Barks (protocol {@code NONE}) and track nothing.
     */
    private static final BarkTransport NO_PLAYERS = new BarkTransport() {
        @Override
        public int protocol(ServerPlayer player) {
            return BarksProtocol.NONE;
        }

        @Override
        public Predicate<ServerPlayer> trackers(Entity speaker) {
            return player -> false;
        }

        @Override
        public void send(ServerPlayer player, CustomPacketPayload payload) {
        }

        @Override
        public void sendChat(ServerPlayer player, Component line) {
        }
    };

    /** A line whose chat name is "Guard", so chat lines don't depend on the villager's name. */
    private static Bark.Builder guard(String text) {
        return Bark.of(Component.literal(text)).speakerName(Component.literal("Guard"));
    }

    @GameTest
    public void modIsLoaded(GameTestHelper helper) {
        helper.assertTrue(FabricLoader.getInstance().isModLoaded("barks"), "Barks is loaded");
        helper.succeed();
    }

    @GameTest
    public void showPayloadRoundTrips(GameTestHelper helper) {
        ShowBarkPayload sent = new ShowBarkPayload(12, 3, Component.literal("Halt!"), BarkShape.SHOUT,
                Identifier.fromNamespaceAndPath("barks", "angry"), Optional.of(Identifier.fromNamespaceAndPath("barks", "gruff")),
                10, 20, 60, 64.0f, OptionalInt.of(0xFF8800), true, Component.literal("Guard"), ReaderValues.EMPTY, Optional.empty(),
                Optional.empty(), Optional.empty());
        RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
        ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
        helper.assertTrue(ShowBarkPayload.STREAM_CODEC.decode(buf).equals(sent), "decoded payload equals the sent one");
        ShowBarkPayload bare = new ShowBarkPayload(1, 0, Component.translatable("item.minecraft.apple"), BarkShape.WHISPER,
                Identifier.fromNamespaceAndPath("barks", "neutral"), Optional.empty(), 0, 5, 40, 8.0f, OptionalInt.empty(), false,
                Component.literal("Cat"), ReaderValues.EMPTY, Optional.empty(), Optional.empty(), Optional.empty());
        ShowBarkPayload.STREAM_CODEC.encode(buf, bare);
        helper.assertTrue(ShowBarkPayload.STREAM_CODEC.decode(buf).equals(bare), "decoded payload without optionals equals the sent one");
        ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
        Extras.write(buf, 99, b -> b.writeVarInt(1));
        helper.assertTrue(ShowBarkPayload.STREAM_CODEC.decode(buf).equals(sent), "a payload with an unknown extra field decodes to the sent one");
        helper.assertTrue(!buf.isReadable(), "the extra field was consumed");
        helper.assertTrue(ShowBarkPayload.TYPE.id().equals(Identifier.fromNamespaceAndPath("barks", "show")),
                "the channel is barks:show, got " + ShowBarkPayload.TYPE.id());
        helper.succeed();
    }

    // Whether a speaker's name is its own, which the client shows on the bubble's name tab: each line is said on an engine of
    // the test's own, and the one bubble its reader is sent says.

    /** An engine of the test's own, open on the test's server, as a line from a screen spot needs. */
    private static BarkEngine openEngine(GameTestHelper helper, RecordingTransport transport) {
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        engine.open(helper.getLevel().getServer());
        return engine;
    }

    /**
     * Checks the one bubble a reader was sent since the last {@link RecordingTransport#forget}: the name it carries, and
     * whether that name is the speaker's own. Then forgets it, for the test's next line.
     */
    private static void assertName(GameTestHelper helper, RecordingTransport transport, ServerPlayer reader, String name, boolean own,
            String who) {
        List<ShowBarkPayload> shows = transport.shows(reader);
        helper.assertTrue(shows.size() == 1, who + ": the reader was sent one bubble, got " + transport.got(reader));
        ShowBarkPayload show = shows.getFirst();
        String got = show.speakerName().getString();
        helper.assertTrue(got.equals(name), who + " is named \"" + name + "\", got \"" + got + "\"");
        helper.assertTrue(show.ownName() == own, who + (own ? " has a name of its own" : " has no name of its own"));
        transport.forget();
    }

    /**
     * A name the line gives is the speaker's own, whatever the speaker: an unnamed villager, a block, and a line with values,
     * which each reader is sent with their own.
     */
    @GameTest
    public void aGivenNameIsOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        try {
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            engine.say(villager, Bark.of(Component.literal("Breathe.")).speakerName(Component.literal("Sensei")).build());
            assertName(helper, transport, reader, "Sensei", true, "a villager given a name");
            engine.say(villager, Bark.of(Component.literal("Again, <player>.")).speakerName(Component.literal("Sensei")).interrupt().build());
            assertName(helper, transport, reader, "Sensei", true, "a line with values given a name");
            helper.setBlock(new BlockPos(3, 1, 1), Blocks.STONE);
            engine.say(BarkSpeaker.atBlock(helper.getLevel(), helper.absolutePos(new BlockPos(3, 1, 1))),
                    Bark.of(Component.literal("Who goes there?")).speakerName(Component.literal("Statue")).build());
            assertName(helper, transport, reader, "Statue", true, "a block given a name");
        } finally {
            endScene(helper, engine, transport);
        }
        helper.succeed();
    }

    /** A villager with a custom name, as a name tag gives one, speaks under it, and it is its own. */
    @GameTest
    public void aCustomNamedVillagersNameIsOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        villager.setCustomName(Component.literal("Bob"));
        try {
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            engine.say(villager, Bark.of(Component.literal("Hello")).build());
            assertName(helper, transport, reader, "Bob", true, "a villager named Bob");
        } finally {
            endScene(helper, engine, transport);
        }
        helper.succeed();
    }

    /** A villager with no custom name speaks under its kind's name, which isn't its own: vanilla shows it no name tag. */
    @GameTest
    public void anUnnamedVillagersNameIsNotOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        try {
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            engine.say(villager, Bark.of(Component.literal("Hello")).build());
            assertName(helper, transport, reader, villager.getDisplayName().getString(), false, "an unnamed villager");
        } finally {
            endScene(helper, engine, transport);
        }
        helper.succeed();
    }

    /** A player speaks under their own name. */
    @GameTest
    public void aPlayersNameIsOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        try {
            ServerPlayer speaker = transport.player(helper, 1, 2, 1, true, true);
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            engine.say(speaker, Bark.of(Component.literal("Over here!")).build());
            assertName(helper, transport, reader, speaker.getDisplayName().getString(), true, "a player");
        } finally {
            endScene(helper, engine, transport);
        }
        helper.succeed();
    }

    /** A point has no name, and a block speaks under its kind's name ("Stone"), which isn't its own: neither has one. */
    @GameTest
    public void aPointsAndABlocksNamesAreNotOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        try {
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            engine.say(BarkSpeaker.at(helper.getLevel(), helper.absoluteVec(new Vec3(1, 2, 1))), Bark.of(Component.literal("Psst")).build());
            assertName(helper, transport, reader, "", false, "a point");
            helper.setBlock(new BlockPos(3, 1, 1), Blocks.STONE);
            engine.say(BarkSpeaker.atBlock(helper.getLevel(), helper.absolutePos(new BlockPos(3, 1, 1))),
                    Bark.of(Component.literal("I am awake.")).build());
            assertName(helper, transport, reader, Blocks.STONE.getName().getString(), false, "a block");
        } finally {
            endScene(helper, engine, transport);
        }
        helper.succeed();
    }

    /** A screen spot has no name, so none of its own. */
    @GameTest
    public void aScreenSpotsNameIsNotOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        try {
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            engine.say(BarkSpeaker.onScreen(reader, .5f, .5f), Bark.of(Component.literal("Only you")).build());
            assertName(helper, transport, reader, "", false, "a screen spot");
        } finally {
            endScene(helper, engine, transport);
        }
        helper.succeed();
    }

    /** An empty name the line gives is no name of the speaker's own, even for one that has one: so a mod turns the tab off. */
    @GameTest
    public void anEmptyGivenNameIsNotOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        villager.setCustomName(Component.literal("Bob"));
        try {
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            engine.say(villager, Bark.of(Component.literal("Psst")).speakerName(Component.empty()).build());
            assertName(helper, transport, reader, "", false, "a villager named Bob given an empty name");
        } finally {
            endScene(helper, engine, transport);
        }
        helper.succeed();
    }

    /** A given name of only spaces is no name either: it would show an empty tab. */
    @GameTest
    public void aBlankGivenNameIsNotOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        villager.setCustomName(Component.literal("Bob"));
        try {
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            engine.say(villager, Bark.of(Component.literal("Psst")).speakerName(Component.literal("  \t")).build());
            assertName(helper, transport, reader, "  \t", false, "a villager named Bob given a blank name");
        } finally {
            endScene(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest
    public void chatFallbackKeepsPlainLinesTranslatable(GameTestHelper helper) {
        Component line = ChatFallback.line(Component.literal("Guard"), Component.translatable("item.minecraft.apple"));
        helper.assertTrue(line.getContents() instanceof TranslatableContents, "the line is translatable");
        TranslatableContents contents = (TranslatableContents) line.getContents();
        helper.assertTrue(contents.getKey().equals("barks.chat.line"), "the line has the chat key");
        Object body = contents.getArgs()[1];
        helper.assertTrue(body instanceof Component c && c.getContents() instanceof TranslatableContents t
                && t.getKey().equals("item.minecraft.apple"), "the body stays the translatable text");
        helper.succeed();
    }

    @GameTest
    public void chatFallbackLeavesNoTags(GameTestHelper helper) {
        String text = ChatFallback.line(Component.literal("Guard"), Component.literal("<shake><b>Halt!</b></shake>")).getString();
        helper.assertTrue(text.equals("Guard: Halt!"), "tags are stripped, got: " + text);
        helper.succeed();
    }

    @GameTest
    public void chatFallbackKeepsColoursAndStyles(GameTestHelper helper) {
        Component line = ChatFallback.line(Component.literal("Guard"), Component.literal("<gold><b>Halt!</b></gold>"));
        helper.assertTrue(line.getString().equals("Guard: Halt!"), "the line reads Guard: Halt!, got: " + line.getString());
        Component body = (Component) ((TranslatableContents) line.getContents()).getArgs()[1];
        Style style = body.getSiblings().getFirst().getStyle();
        helper.assertTrue(style.getColor() != null && style.getColor().getValue() == 0xFFAA00, "the body is gold, got " + style.getColor());
        helper.assertTrue(style.isBold(), "the body is bold");
        helper.succeed();
    }

    @GameTest
    public void chatFallbackGivesAKeybindAndAnItemName(GameTestHelper helper) {
        Component line = ChatFallback.line(Component.literal("Guard"),
                Component.literal("Press <key:key.inventory> for <item:minecraft:diamond/>"));
        Component body = (Component) ((TranslatableContents) line.getContents()).getArgs()[1];
        helper.assertTrue(body.getSiblings().stream().anyMatch(part -> part.getContents() instanceof KeybindContents k
                && k.getName().equals("key.inventory")), "the body holds the keybind");
        helper.assertTrue(body.getSiblings().stream().anyMatch(part -> part.getContents() instanceof TranslatableContents t
                && t.getKey().equals("item.minecraft.diamond")), "the body holds the item's translatable name");
        helper.succeed();
    }

    @GameTest
    public void barkBuilderDefaults(GameTestHelper helper) {
        Bark bark = Bark.of(Component.literal("x")).build();
        helper.assertTrue(bark.shape() == BarkShape.SPEECH, "the shape is SPEECH, got " + bark.shape());
        helper.assertTrue(bark.emotion().equals(NEUTRAL), "the emotion is barks:neutral, got " + bark.emotion());
        helper.assertTrue(bark.voice().isEmpty(), "there is no voice");
        helper.assertTrue(bark.durationTicks().isEmpty(), "there is no duration");
        helper.assertTrue(bark.thinkingTicks() == 0, "thinking is 0, got " + bark.thinkingTicks());
        helper.assertTrue(!bark.interrupt(), "it does not interrupt");
        helper.assertTrue(!bark.alsoInChat(), "it is not sent to chat");
        boolean threw = false;
        try {
            Bark.of(Component.literal("x")).typingSpeed(0);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        helper.assertTrue(threw, "typingSpeed(0) throws IllegalArgumentException");
        helper.succeed();
    }

    @GameTest
    public void builtInVoicesAreRegistered(GameTestHelper helper) {
        var blip = BarkVoices.get(Identifier.fromNamespaceAndPath("barks", "blip"));
        helper.assertTrue(blip.isPresent(), "barks:blip is registered");
        helper.assertTrue(blip.get().everyCharacters() == 2, "barks:blip blips every 2 characters, got " + blip.get().everyCharacters());
        helper.succeed();
    }

    @GameTest(maxTicks = 60)
    public void lineFinishesAfterItsTurn(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // "Hello": typing 3 ticks (5 characters at 40 a second) and the shortest hold, 40: a turn of 43.
        BarkHandle handle = Barks.say(villager, Component.literal("Hello"));
        helper.runAfterDelay(40, () -> helper.assertTrue(!handle.isDone(), "the line is still playing at 40 ticks, got " + handle.outcome()));
        helper.runAfterDelay(46, () -> {
            helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the line finished by 46 ticks, got " + handle.outcome());
            helper.succeed();
        });
    }

    @GameTest
    public void emphasisIsTimedOnTheServer(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer viewer = transport.player(helper, 2, 2, 2, true, true);
            // The neutral emotion swells its emphasis and types it at 0.4: "Hello" at 40 a second takes 7 ticks, not 3.
            engine.say(villager, guard("<em>Hello</em>").emotion(BarkEmotions.NEUTRAL).build());
            transport.expect(helper, viewer, List.of("show <em>Hello</em>"), "the client gets the markup");
            int typing = transport.shows().getFirst().typingTicks();
            helper.assertTrue(typing == 7, "emphasised letters type slower: 7 ticks, got " + typing);
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aWordlessItemAndAKeyAreTimedOnTheServer(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer viewer = transport.player(helper, 2, 2, 2, true, true);
            // "Diamond", the picture, a space and one letter for the key: 10 glyphs, at 40 a second 5 ticks.
            engine.say(villager, guard("<item:minecraft:diamond/> <key:key.jump>").emotion(BarkEmotions.NEUTRAL).build());
            transport.expect(helper, viewer, List.of("show <item:minecraft:diamond/> <key:key.jump>"), "the client gets the markup");
            int typing = transport.shows().getFirst().typingTicks();
            helper.assertTrue(typing == 5, "10 glyphs type in 5 ticks, got " + typing);
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aModTagIsTimedAsTagsNotText(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer viewer = transport.player(helper, 2, 2, 2, true, true);
            engine.say(villager, guard("<barks_test:technique>Wind</barks_test:technique>").emotion(BarkEmotions.NEUTRAL).build());
            transport.expect(helper, viewer, List.of("show <barks_test:technique>Wind</barks_test:technique>"), "the client gets the markup");
            int typing = transport.shows().getFirst().typingTicks();
            helper.assertTrue(typing == 2, "4 letters type in 2 ticks, got " + typing);
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 80)
    public void openingIsPartOfTheTurn(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // Sleepy unfolds for 14 ticks and types at half speed: typing 5, hold 40, a turn of 14 + 5 + 40 = 59.
        BarkHandle handle = Barks.say(villager, Bark.of(Component.literal("Hello")).emotion(BarkEmotions.SLEEPY));
        helper.runAfterDelay(56, () -> helper.assertTrue(!handle.isDone(), "the line is still playing at 56 ticks, got " + handle.outcome()));
        helper.runAfterDelay(62, () -> {
            helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the line finished by 62 ticks, got " + handle.outcome());
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 40)
    public void durationOverridesHold(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // Typing 3 and a hold of 10: a turn of 13.
        BarkHandle handle = Barks.say(villager, Bark.of(Component.literal("Hello")).duration(10));
        helper.runAfterDelay(11, () -> helper.assertTrue(!handle.isDone(), "the line is still playing at 11 ticks, got " + handle.outcome()));
        helper.runAfterDelay(16, () -> {
            helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the line finished by 16 ticks, got " + handle.outcome());
            helper.succeed();
        });
    }

    @GameTest(maxTicks = 80)
    public void interruptReplacesTheCurrentLine(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle first = Barks.say(villager, Component.literal("A"));
        helper.runAfterDelay(1, () -> {
            // "B": typing 1 and the shortest hold, 40: a turn of 41 from tick 1, had it waited behind A it would end near tick 87.
            BarkHandle second = Barks.say(villager, Bark.of(Component.literal("B")).interrupt());
            helper.assertTrue(first.outcome().equals(Optional.of(BarkOutcome.INTERRUPTED)), "A is interrupted at once, got " + first.outcome());
            helper.assertTrue(!second.isDone() && Barks.isSpeaking(villager), "B plays");
            helper.runAfterDelay(39, () -> helper.assertTrue(!second.isDone(), "B is still playing at 40 ticks, got " + second.outcome()));
            helper.runAfterDelay(44, () -> {
                helper.assertTrue(second.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "B finished by 45 ticks, got " + second.outcome());
                helper.succeed();
            });
        });
    }

    @GameTest(maxTicks = 80)
    public void sequencePlaysInOrder(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        List<String> finished = new ArrayList<>();
        List<BarkHandle> handles = Barks.sayAll(villager, List.of(
                Bark.of(Component.literal("One")).duration(5).build(),
                Bark.of(Component.literal("Two")).duration(5).build(),
                Bark.of(Component.literal("Three")).duration(5).build()));
        helper.assertTrue(handles.size() == 3, "one handle per line, got " + handles.size());
        String[] names = {"One", "Two", "Three"};
        for (int i = 0; i < 3; i++) {
            String name = names[i];
            handles.get(i).onFinish(outcome -> finished.add(name + " " + outcome));
        }
        helper.succeedWhen(() -> {
            helper.assertTrue(finished.size() == 3, "all three lines ended, got " + finished);
            helper.assertTrue(finished.equals(List.of("One FINISHED", "Two FINISHED", "Three FINISHED")), "the lines finished in order, got " + finished);
        });
    }

    @GameTest
    public void discardedSpeakerIsGone(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle handle = Barks.say(villager, Component.literal("Hello"));
        villager.discard();
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.SPEAKER_GONE)), "the line ended as SPEAKER_GONE, got " + handle.outcome());
            helper.assertTrue(!Barks.isSpeaking(villager), "the villager is not speaking");
            helper.succeed();
        });
    }

    @GameTest
    public void killedSpeakerIsGone(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle handle = Barks.say(villager, Component.literal("Hello"));
        villager.kill(helper.getLevel());
        helper.runAfterDelay(2, () -> {
            helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.SPEAKER_GONE)), "the line ended as SPEAKER_GONE, got " + handle.outcome());
            helper.assertTrue(!Barks.isSpeaking(villager), "the villager is not speaking");
            helper.succeed();
        });
    }

    @GameTest
    public void stopCancelsEverything(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle first = Barks.say(villager, Component.literal("A"));
        BarkHandle second = Barks.say(villager, Component.literal("B"));
        helper.assertTrue(Barks.isSpeaking(villager), "the villager is speaking");
        Barks.stop(villager);
        helper.assertTrue(first.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "the playing line is cancelled, got " + first.outcome());
        helper.assertTrue(second.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "the queued line is cancelled, got " + second.outcome());
        helper.assertTrue(!Barks.isSpeaking(villager), "the villager is not speaking");
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void cancellingAQueuedLineKeepsTheRest(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle first = Barks.say(villager, Bark.of(Component.literal("A")).duration(5));
        BarkHandle second = Barks.say(villager, Bark.of(Component.literal("B")).duration(5));
        BarkHandle third = Barks.say(villager, Bark.of(Component.literal("C")).duration(5));
        second.cancel();
        helper.assertTrue(second.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "the cancelled line ends at once, got " + second.outcome());
        helper.assertTrue(!first.isDone() && !third.isDone(), "the other lines carry on");
        helper.succeedWhen(() -> {
            helper.assertTrue(first.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the first line finished, got " + first.outcome());
            helper.assertTrue(third.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the third line finished, got " + third.outcome());
        });
    }

    @GameTest
    public void beforeSayCanCancel(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle handle = Barks.say(villager, Component.literal("cancel-me"));
        helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "the listener cancels the line at once, got " + handle.outcome());
        helper.assertTrue(!Barks.isSpeaking(villager), "the villager is not speaking");
        helper.succeed();
    }

    @GameTest
    public void beforeSayCanChangeTheLine(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // The listener gives "short-me" a duration of 1: typing 4 and a hold of 1, a turn of 5 instead of 44.
        BarkHandle handle = Barks.say(villager, Component.literal("short-me"));
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the changed line finished by 8 ticks, got " + handle.outcome());
            helper.succeed();
        });
    }

    @GameTest
    public void beforeSayCanRewriteTheText(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer viewer = transport.player(helper, 2, 2, 2, true, true);
            ServerPlayer vanilla = transport.player(helper, 2, 2, 3, false, false);
            // The word filter listener turns "filter-me" into "*****".
            engine.say(villager, guard("filter-me").build());
            transport.expect(helper, viewer, List.of("show *****"), "the bubble shows the listener's text");
            transport.expect(helper, vanilla, List.of("chat Guard: *****"), "the chat line has the listener's text");
            // The server times the new text: "*****" types in 3 ticks (5 characters at 40 a second), "filter-me" in 5.
            int typing = transport.shows().getFirst().typingTicks();
            helper.assertTrue(typing == 3, "the line is timed by its new text: 3 ticks of typing, got " + typing);
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /**
     * A line and the name it gives, each a translation with an argument vanilla can't send (a Duration), show as their plain
     * words, to a bubble and in chat, and the line plays to its end. Sent as they are, the bubble would fail to encode on the
     * netty thread and disconnect its reader; a mock player has no connection, so the test encodes what it was sent itself.
     */
    @GameTest(maxTicks = 60)
    public void aLineWithAnUnsendableArgumentShowsAsPlainText(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> endScene(helper, engine, transport);
        boolean scheduled = false;
        try {
            Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer viewer = transport.player(helper, 2, 2, 2, true, true);
            ServerPlayer vanilla = transport.player(helper, 2, 2, 3, false, false);
            helper.onEachTick(() -> engine.tick(server));
            Component text = Component.translatableWithFallback("barks_test.unsendable_line", "Back in %s", Duration.ofMinutes(5));
            Component name = Component.translatableWithFallback("barks_test.unsendable_name", "Keeper %s", Duration.ofSeconds(3));
            BarkHandle handle = engine.say(villager, Bark.of(text).speakerName(name).duration(1).build());
            List<ShowBarkPayload> shows = transport.shows(viewer);
            helper.assertTrue(shows.size() == 1, "the viewer was sent one bubble, got " + transport.got(viewer));
            ShowBarkPayload show = shows.getFirst();
            helper.assertTrue(show.text().equals(Component.literal("Back in PT5M")), "the bubble's text is the line's plain words, got "
                    + show.text());
            helper.assertTrue(show.speakerName().equals(Component.literal("Keeper PT3S")), "its name is the given name's plain words, got "
                    + show.speakerName());
            RegistryFriendlyByteBuf buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), server.registryAccess());
            try {
                ShowBarkPayload.STREAM_CODEC.encode(buf, show);
                List<Component> chats = transport.chats(vanilla);
                helper.assertTrue(chats.size() == 1 && chats.getFirst().getString().equals("Keeper PT3S: Back in PT5M"),
                        "the chat player gets the same words, got " + chats);
                ComponentSerialization.TRUSTED_STREAM_CODEC.encode(buf, chats.getFirst());
            } finally {
                buf.release();
            }
            checkLater(helper, 20, () -> assertOutcome(helper, handle, BarkOutcome.FINISHED, "the line"), end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest
    public void nullListenerIsRejected(GameTestHelper helper) {
        boolean threw = false;
        try {
            BarkEvents.registerBeforeSay(null);
        } catch (NullPointerException e) {
            threw = true;
        }
        helper.assertTrue(threw, "registerBeforeSay(null) throws NullPointerException");
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle handle = Barks.say(villager, Component.literal("Hello"));
        helper.assertTrue(!handle.isDone() && Barks.isSpeaking(villager), "a later line still plays, got " + handle.outcome());
        Barks.stop(villager);
        helper.succeed();
    }

    @GameTest
    public void onFinishAfterDoneRunsAtOnce(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle handle = Barks.say(villager, Component.literal("Hello"));
        handle.cancel();
        helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "the line is cancelled, got " + handle.outcome());
        AtomicReference<BarkOutcome> seen = new AtomicReference<>();
        BarkHandle returned = handle.onFinish(seen::set);
        helper.assertTrue(seen.get() == BarkOutcome.CANCELLED, "the callback ran at once with CANCELLED, got " + seen.get());
        helper.assertTrue(returned == handle, "onFinish returns the handle");
        helper.succeed();
    }

    @GameTest
    public void emptyLineFinishesAtOnce(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle empty = Barks.say(villager, Component.empty());
        BarkHandle blank = Barks.say(villager, Component.literal("   "));
        // Ruling R8: a line whose text is blank once its markup is parsed out is empty too.
        BarkHandle tagsOnly = Barks.say(villager, Component.literal("<shake></shake>"));
        BarkHandle blankInTags = Barks.say(villager, Component.literal("<wave> </wave>"));
        helper.assertTrue(empty.isDone() && empty.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "an empty line finishes at once, got " + empty.outcome());
        helper.assertTrue(blank.isDone() && blank.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "a blank line finishes at once, got " + blank.outcome());
        helper.assertTrue(tagsOnly.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "a line of tags only finishes at once, got " + tagsOnly.outcome());
        helper.assertTrue(blankInTags.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "a blank line inside tags finishes at once, got " + blankInTags.outcome());
        helper.assertTrue(!Barks.isSpeaking(villager), "the villager is not speaking");
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void throwingCallbackDoesNotStopQueue(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Villager other = helper.spawn(EntityTypes.VILLAGER, 4, 2, 4);
        List<String> ran = new ArrayList<>();
        BarkHandle first = Barks.say(villager, Bark.of(Component.literal("A")).duration(5));
        first.onFinish(outcome -> {
            throw new RuntimeException("a deliberately failing callback (throwingCallbackDoesNotStopQueue)");
        });
        first.onFinish(outcome -> ran.add("A " + outcome));
        BarkHandle second = Barks.say(villager, Bark.of(Component.literal("B")).duration(5));
        // Ends on the same tick as A, so it is settled in the same engine pass as the failing callback.
        BarkHandle elsewhere = Barks.say(other, Bark.of(Component.literal("C")).duration(5));
        helper.succeedWhen(() -> {
            helper.assertTrue(second.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the queued line still finished, got " + second.outcome());
            helper.assertTrue(ran.equals(List.of("A FINISHED")), "the line's other callback still ran, got " + ran);
            helper.assertTrue(elsewhere.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "another speaker's line still finished, got " + elsewhere.outcome());
        });
    }

    @GameTest(maxTicks = 40)
    public void linkageErrorsAreCaught(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // A listener and a callback that call into a missing soft dependency throw NoClassDefFoundError, a LinkageError.
        BarkHandle first = Barks.say(villager, Bark.of(Component.literal("link-me")).duration(5));
        helper.assertTrue(!first.isDone() && Barks.isSpeaking(villager), "the line plays though a listener threw, got " + first.outcome());
        List<String> ran = new ArrayList<>();
        first.onFinish(outcome -> {
            throw new NoClassDefFoundError("a deliberately missing class (linkageErrorsAreCaught)");
        });
        first.onFinish(outcome -> ran.add("A " + outcome));
        BarkHandle second = Barks.say(villager, Bark.of(Component.literal("B")).duration(5));
        helper.succeedWhen(() -> {
            helper.assertTrue(second.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the queued line still finished, got " + second.outcome());
            helper.assertTrue(ran.equals(List.of("A FINISHED")), "the line's other callback still ran, got " + ran);
        });
    }

    @GameTest(maxTicks = 40)
    public void undeclaredCheckedExceptionFromAListenerIsCaught(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // The listener throws an IOException for "sneaky-me" without declaring it: it is skipped, and the line plays on.
        BarkHandle handle = Barks.say(villager, Bark.of(Component.literal("sneaky-me")).duration(5));
        helper.assertTrue(!handle.isDone() && Barks.isSpeaking(villager), "the line plays though a listener threw, got " + handle.outcome());
        helper.succeedWhen(() -> helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.FINISHED)),
                "the line finished, got " + handle.outcome()));
    }

    @GameTest(maxTicks = 40)
    public void undeclaredCheckedExceptionFromACallbackIsCaught(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        List<String> ran = new ArrayList<>();
        BarkHandle first = Barks.say(villager, Bark.of(Component.literal("A")).duration(5));
        first.onFinish(outcome -> sneaky(new IOException("a deliberately undeclared checked exception (undeclaredCheckedExceptionFromACallbackIsCaught)")));
        first.onFinish(outcome -> ran.add("A " + outcome));
        BarkHandle second = Barks.say(villager, Bark.of(Component.literal("B")).duration(5));
        // The server keeps ticking: the queued line still finishes, and the line's other callback still runs.
        helper.succeedWhen(() -> {
            helper.assertTrue(second.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the queued line still finished, got " + second.outcome());
            helper.assertTrue(ran.equals(List.of("A FINISHED")), "the line's other callback still ran, got " + ran);
        });
    }

    @GameTest(maxTicks = 400)
    public void fiftySpeakersAtOnce(GameTestHelper helper) {
        List<BarkHandle> handles = new ArrayList<>();
        // One villager per block (8 by 7 places), so none is crammed: cramming damage could kill one before its line ends.
        for (int i = 0; i < 50; i++) {
            Villager villager = helper.spawn(EntityTypes.VILLAGER, i % 8, 2, i / 8);
            handles.add(Barks.say(villager, Bark.of(Component.literal("Line " + i)).duration(20)));
        }
        helper.succeedWhen(() -> {
            long finished = handles.stream().filter(h -> h.outcome().equals(Optional.of(BarkOutcome.FINISHED))).count();
            helper.assertTrue(finished == 50, "all 50 lines finished, got " + finished);
        });
    }

    @GameTest
    public void sayingToADeadSpeakerIsGone(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        villager.kill(helper.getLevel());
        // An outcome-blind loop, as a careless mod might write: each line says the next whatever happened to it.
        List<BarkHandle> handles = new ArrayList<>();
        Runnable[] sayNext = new Runnable[1];
        sayNext[0] = () -> {
            if (handles.size() < 4) {
                handles.add(Barks.say(villager, Component.literal("Hello")));
                handles.getLast().onFinish(outcome -> sayNext[0].run());
            }
        };
        sayNext[0].run();
        helper.assertTrue(!Barks.isSpeaking(villager), "a dead villager is never seen speaking");
        helper.onEachTick(() -> helper.assertTrue(!Barks.isSpeaking(villager), "a dead villager is never seen speaking"));
        helper.runAfterDelay(2, () -> helper.assertTrue(handles.getFirst().outcome().equals(Optional.of(BarkOutcome.SPEAKER_GONE)),
                "the line ended as SPEAKER_GONE, got " + handles.getFirst().outcome()));
        helper.runAfterDelay(8, () -> {
            helper.assertTrue(handles.size() == 4, "each line was said once, got " + handles.size());
            for (BarkHandle handle : handles) {
                helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.SPEAKER_GONE)), "every line ended as SPEAKER_GONE, got " + handle.outcome());
            }
            helper.succeed();
        });
    }

    @GameTest
    public void beforeSayListenerThatThrowsIsSkipped(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // The listener throws for "throw-me"; the line goes on as if it were not there. Typing 4 and a hold of 5: a turn of 9.
        BarkHandle handle = Barks.say(villager, Bark.of(Component.literal("throw-me")).duration(5));
        helper.assertTrue(!handle.isDone() && Barks.isSpeaking(villager), "the line plays");
        helper.succeedWhen(() -> helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the line finished, got " + handle.outcome()));
    }

    @GameTest
    public void lateCallbackFromAnotherThreadRunsOnTheServerThread(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkHandle handle = Barks.say(villager, Component.empty());
        helper.assertTrue(handle.isDone(), "the empty line is done");
        AtomicReference<Thread> ranOn = new AtomicReference<>();
        Thread caller = new Thread(() -> handle.onFinish(outcome -> ranOn.set(Thread.currentThread())), "barks-test-caller");
        caller.start();
        try {
            caller.join(5000);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            helper.fail("interrupted while waiting for the calling thread");
        }
        Thread serverThread = helper.getLevel().getServer().getRunningThread();
        helper.succeedWhen(() -> helper.assertTrue(ranOn.get() == serverThread, "the callback ran on the server thread, got " + ranOn.get()));
    }

    @GameTest
    public void clearDropsCallbacksAndEndsSayAgainLoops(GameTestHelper helper) {
        // An engine of the test's own: the global one must never be cleared while tests run.
        BarkEngine engine = new BarkEngine(NO_PLAYERS, BarksConfig::server);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // A mod that says again from every callback, whatever the outcome. Bounded at 1000, so a regression fails, not hangs.
        List<BarkHandle> handles = new ArrayList<>();
        int[] callbacks = {0};
        Runnable[] sayAgain = new Runnable[1];
        sayAgain[0] = () -> {
            if (handles.size() < 1000) {
                handles.add(engine.say(villager, Component.literal("Again")));
                handles.getLast().onFinish(outcome -> {
                    callbacks[0]++;
                    sayAgain[0].run();
                });
            }
        };
        sayAgain[0].run();
        helper.assertTrue(engine.isSpeaking(villager) && handles.size() == 1, "one line plays before the clear, got " + handles.size());
        engine.clear();
        helper.assertTrue(handles.getFirst().outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "the line is cancelled, got " + handles.getFirst().outcome());
        helper.assertTrue(callbacks[0] == 0, "callbacks of lines ended by the clear are dropped, got " + callbacks[0] + " run");
        helper.assertTrue(handles.size() == 1, "nothing was said again, got " + handles.size() + " lines");
        helper.assertTrue(!engine.isSpeaking(villager), "the villager is not speaking");
        BarkHandle late = engine.say(villager, Component.literal("Late"));
        helper.assertTrue(late.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "a line said after the clear is cancelled at once, got " + late.outcome());
        helper.assertTrue(!engine.isSpeaking(villager), "the villager is still not speaking");
        helper.succeed();
    }

    @GameTest(maxTicks = 100)
    public void sayAgainLoopIsDeferredPastDepth16(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Thread serverThread = helper.getLevel().getServer().getRunningThread();
        // An empty line is done at once, so each onFinish below would run inline: a loop that says again from every callback.
        List<Thread> ranOn = new ArrayList<>();
        Runnable[] sayAgain = new Runnable[1];
        sayAgain[0] = () -> {
            if (ranOn.size() < 200) {
                Barks.say(villager, Component.empty()).onFinish(outcome -> {
                    ranOn.add(Thread.currentThread());
                    sayAgain[0].run();
                });
            }
        };
        sayAgain[0].run();
        helper.assertTrue(ranOn.size() == 16, "16 callbacks ran inline, the rest were deferred, got " + ranOn.size() + " inline");
        helper.succeedWhen(() -> {
            helper.assertTrue(ranOn.size() == 200, "all 200 callbacks ran, got " + ranOn.size());
            helper.assertTrue(ranOn.stream().allMatch(thread -> thread == serverThread), "every callback ran on the server thread");
        });
    }

    @GameTest
    public void openedEngineTakesLinesAgain(GameTestHelper helper) {
        // In singleplayer one engine outlives each world's integrated server: the next server opens it again.
        BarkEngine engine = new BarkEngine(NO_PLAYERS, BarksConfig::server);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        engine.clear();
        helper.assertTrue(engine.say(villager, Component.literal("Closed")).outcome().equals(Optional.of(BarkOutcome.CANCELLED)),
                "a cleared engine cancels lines");
        engine.open(helper.getLevel().getServer());
        AtomicReference<BarkOutcome> seen = new AtomicReference<>();
        BarkHandle handle = engine.say(villager, Component.literal("Open"));
        helper.assertTrue(!handle.isDone() && engine.isSpeaking(villager), "an opened engine plays lines again");
        handle.cancel();
        handle.onFinish(seen::set);
        helper.assertTrue(seen.get() == BarkOutcome.CANCELLED, "an opened engine runs callbacks again, got " + seen.get());
        engine.clear();
        helper.succeed();
    }

    /**
     * The real transport reads each player's protocol by their connection, the key the handshake keeps answers under: a mock
     * player, whose client never answered, has no Barks, an answer kept for their connection is theirs until it is forgotten,
     * and a player the server holds without a network handler reads as having no Barks instead of failing. A mock player is
     * the one way here to get a player with a real connection, so its deprecation for removal is accepted.
     */
    @GameTest
    @SuppressWarnings("removal")
    public void fabricTransportReadsProtocolsByConnection(GameTestHelper helper) {
        PlayerProtocols protocols = new PlayerProtocols();
        FabricBarkTransport transport = new FabricBarkTransport(protocols);
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        try {
            helper.assertTrue(transport.protocol(player) == BarksProtocol.NONE, "a player whose client never answered has no Barks");
            Connection connection = player.connection.getPacketContext().get(PacketContext.CONNECTION);
            protocols.answered(connection, BarksProtocol.CURRENT);
            helper.assertTrue(transport.protocol(player) == BarksProtocol.CURRENT,
                    "the answer kept for the player's connection is theirs, got " + transport.protocol(player));
            protocols.forget(connection);
            helper.assertTrue(transport.protocol(player) == BarksProtocol.NONE, "a forgotten connection has no Barks");
        } finally {
            helper.getLevel().getServer().getPlayerList().remove(player);
        }
        ServerPlayer unconnected = new ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new GameProfile(UUID.randomUUID(), "unconnected"), ClientInformation.createDefault());
        helper.assertTrue(transport.protocol(unconnected) == BarksProtocol.NONE, "a player without a connection has no Barks");
        helper.succeed();
    }

    /**
     * The engine's sending code (R15), on an engine of the test's own: each player in range gets exactly one form of a line, a
     * bubble only if their client has Barks and tracks the speaker (R14) and a chat line otherwise; an end payload goes only to
     * the players shown the bubble, and never for a finished line; players out of range or in another dimension get nothing.
     */
    @GameTest(maxTicks = 40)
    public void engineSendsEachPlayerOneForm(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        MinecraftServer server = helper.getLevel().getServer();
        boolean settled = false;
        try {
            Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            Villager cutOff = helper.spawn(EntityTypes.VILLAGER, 3, 2, 1);
            // Within the 24-block speech range of both villagers, except far, 31 blocks off.
            ServerPlayer bubble = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer vanilla = transport.player(helper, 2, 2, 4, false, false);
            ServerPlayer untracked = transport.player(helper, 2, 2, 5, true, false);
            ServerPlayer far = transport.player(helper, 2, 2, 32, true, true);
            List<ServerPlayer> everyone = List.of(bubble, vanilla, untracked, far);
            helper.onEachTick(() -> engine.tick(server));

            // (a), (b), (c), and (f) for range. "Short line": typing 5 ticks and a hold of 1, so it finishes on tick 6.
            BarkHandle finishing = engine.say(speaker, guard("Short line").duration(1).build());
            transport.expect(helper, bubble, List.of("show Short line"), "(a) a Barks player who tracks the speaker gets one bubble and no chat");
            transport.expect(helper, vanilla, List.of("chat Guard: Short line"), "(b) a player without Barks gets one chat line and no payload");
            transport.expect(helper, untracked, List.of("chat Guard: Short line"),
                    "(c) a Barks player who doesn't track the speaker gets one chat line and no payload");
            transport.expect(helper, far, List.of(), "(f) a player out of range gets nothing");
            transport.forget();

            // (e) An interrupted line's end goes to its bubble's viewers only.
            BarkHandle longLine = engine.say(cutOff, guard("Long line").build());
            engine.say(cutOff, guard("Cut in").interrupt().build());
            helper.assertTrue(longLine.outcome().equals(Optional.of(BarkOutcome.INTERRUPTED)), "the long line is interrupted, got " + longLine.outcome());
            transport.expectInAnyOrder(helper, bubble, List.of("show Long line", "show Cut in", "end Long line INTERRUPTED"),
                    "(e) the bubble viewer gets both bubbles and the interrupted line's end");
            transport.expect(helper, vanilla, List.of("chat Guard: Long line", "chat Guard: Cut in"), "(e) a chat player gets no end payload");
            transport.expect(helper, untracked, List.of("chat Guard: Long line", "chat Guard: Cut in"), "(e) an untracked player gets no end payload");
            transport.expect(helper, far, List.of(), "(e) a player out of range gets nothing");
            transport.forget();

            // (f) A speaker in another dimension, at the same spot, reaches no one in this one.
            ServerLevel nether = server.getLevel(Level.NETHER);
            helper.assertTrue(nether != null, "the game test server has a nether");
            Villager elsewhere = EntityTypes.VILLAGER.create(nether, EntitySpawnReason.COMMAND);
            elsewhere.snapTo(speaker.position());
            BarkHandle away = engine.say(elsewhere, guard("Elsewhere").build());
            helper.assertTrue(!away.isDone(), "the nether line plays, got " + away.outcome());
            for (ServerPlayer player : everyone) {
                transport.expect(helper, player, List.of(), "(f) a speaker in another dimension reaches no one here");
            }

            // (d) The short line finishes, and no end payload goes out for it.
            helper.runAfterDelay(10, () -> {
                try {
                    helper.assertTrue(finishing.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the short line finished, got " + finishing.outcome());
                    for (ServerPlayer player : everyone) {
                        transport.expect(helper, player, List.of(), "(d) a finished line sends no end payload");
                    }
                } finally {
                    engine.clear();
                    transport.removePlayers(helper);
                }
                helper.succeed();
            });
            settled = true;
        } finally {
            if (!settled) {
                engine.clear();
                transport.removePlayers(helper);
            }
        }
    }

    /**
     * A held clock (see {@link BarkEngine#holdClock}), on an engine of the test's own, which the test ticks at the end of each
     * of the server's ticks, as the server's engine is ticked: a line said during a held tick the clock rests on, as a hurt
     * villager's line is said, starts at the held tick, though the server's count has already gone up; it stands still for
     * more server ticks than its turn; and each step moves it on by exactly one tick, so it finishes on the step its turn
     * ends on, not one before or after.
     */
    @GameTest(maxTicks = 40)
    public void aHeldClockHoldsLinesStillAndEachStepMovesThemOneTick(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = openEngine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        // "Short line": typing 5 ticks and a hold of 1, a turn of 6.
        int turn = 6;
        int resting = 10;
        AtomicInteger ticks = new AtomicInteger(-1);
        AtomicLong held = new AtomicLong();
        AtomicReference<BarkHandle> line = new AtomicReference<>();
        // The ticks after an end do nothing: a later failure would replace the first as the test's.
        AtomicBoolean over = new AtomicBoolean();
        helper.onEachTick(() -> {
            if (over.get()) {
                return;
            }
            int tick = ticks.incrementAndGet();
            try {
                if (tick == 0) {
                    engine.tick(server);
                    engine.holdClock();
                    held.set(engine.now(server));
                    return;
                }
                if (tick == 1) {
                    long now = engine.now(server);
                    helper.assertTrue(now == held.get(), "during a tick the held clock rests on, it reads the held tick, "
                            + held.get() + ", got " + now);
                    line.set(engine.say(villager, guard("Short line").duration(1).build()));
                }
                int step = tick - resting;
                if (step > 0) {
                    engine.stepClock();
                }
                engine.tick(server);
                long now = engine.now(server);
                long expected = held.get() + Math.max(step, 0);
                helper.assertTrue(now == expected, "after tick " + tick + " the clock reads " + expected + ", got " + now);
                boolean done = line.get().isDone();
                helper.assertTrue(done == step >= turn, "after tick " + tick + ", step " + step + ", the line has "
                        + (done ? "" : "not ") + "finished: it finishes on step " + turn + ", got " + line.get().outcome());
                if (step == turn) {
                    over.set(true);
                    endScene(helper, engine, transport);
                    helper.succeed();
                }
            } catch (RuntimeException | AssertionError e) {
                over.set(true);
                endScene(helper, engine, transport);
                throw e;
            }
        });
    }

    // The Started event, on engines of the tests' own (R15). Listeners are global, so each test watches only its own speakers.

    /** Hands the speaker's Started events to the watcher, until {@link #endScene} runs. */
    private static void watchStarted(Entity speaker, Consumer<StartedLine> watcher) {
        STARTED_WATCHERS.put(speaker.getUUID(), watcher);
    }

    /** Ends a test's own engine: stops watching its speakers, clears the engine and takes the mock players out of the level. */
    private static void endScene(GameTestHelper helper, BarkEngine engine, RecordingTransport transport, Entity... speakers) {
        for (Entity speaker : speakers) {
            STARTED_WATCHERS.remove(speaker.getUUID());
        }
        engine.clear();
        transport.removePlayers(helper);
    }

    /** Runs a test's last checks after a delay, then succeeds. The scene ends whether the checks pass or not. */
    private static void checkLater(GameTestHelper helper, int delay, Runnable checks, Runnable end) {
        helper.runAfterDelay(delay, () -> {
            try {
                checks.run();
            } finally {
                end.run();
            }
            helper.succeed();
        });
    }

    /** The players' UUIDs, shortened, for failure messages. */
    private static List<String> ids(List<ServerPlayer> players) {
        return players.stream().map(p -> p.getUUID().toString().substring(0, 8)).toList();
    }

    private static void assertImmutable(GameTestHelper helper, List<ServerPlayer> players, String what) {
        boolean threw = false;
        try {
            players.clear();
        } catch (UnsupportedOperationException e) {
            threw = true;
        }
        helper.assertTrue(threw, what + " can't be changed");
    }

    private static void assertOutcome(GameTestHelper helper, BarkHandle handle, BarkOutcome expected, String what) {
        helper.assertTrue(handle.outcome().equals(Optional.of(expected)), what + ": expected " + expected + ", got " + handle.outcome());
    }

    /**
     * A started line names exactly the players the engine sent each form: a Barks player who tracks the speaker in
     * bubbleViewers, a vanilla player in chatViewers, and a player out of range in neither. Other tests' mock players may be
     * in range too, so the lists are compared with what the transport sent, player for player. A line for nobody still starts,
     * with both lists empty.
     */
    @GameTest
    public void startedNamesThePlayersSentEachForm(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        List<StartedLine> started = new ArrayList<>();
        watchStarted(speaker, started::add);
        try {
            ServerPlayer bubble = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer vanilla = transport.player(helper, 2, 2, 4, false, false);
            ServerPlayer far = transport.player(helper, 2, 2, 32, true, true);
            engine.say(speaker, guard("Who hears this").build());
            helper.assertTrue(started.size() == 1, "the line that started fired once, got " + started.size());
            StartedLine line = started.getFirst();
            helper.assertTrue(line.speaker().entity().orElse(null) == speaker, "the event names the speaker, got " + line.speaker());
            List<ServerPlayer> shown = transport.sentTo("show Who hears this");
            List<ServerPlayer> chatted = transport.sentTo("chat Guard: Who hears this");
            helper.assertTrue(line.bubbleViewers().equals(shown),
                    "bubbleViewers are the players sent the bubble: expected " + ids(shown) + ", got " + ids(line.bubbleViewers()));
            helper.assertTrue(line.chatViewers().equals(chatted),
                    "chatViewers are the players sent the chat line: expected " + ids(chatted) + ", got " + ids(line.chatViewers()));
            helper.assertTrue(shown.contains(bubble) && !chatted.contains(bubble), "the tracking Barks player was sent the bubble only");
            helper.assertTrue(chatted.contains(vanilla) && !shown.contains(vanilla), "the vanilla player was sent the chat line only");
            helper.assertTrue(!shown.contains(far) && !chatted.contains(far), "the player out of range was sent neither");
            assertImmutable(helper, line.bubbleViewers(), "bubbleViewers");
            assertImmutable(helper, line.chatViewers(), "chatViewers");

            // An empty audience: nobody is sent the line, but it starts (at once, as it interrupts) and fires all the same.
            engine.say(speaker, guard("For nobody").audience(Set.of()).interrupt().build());
            helper.assertTrue(started.size() == 2, "the line for nobody fired too, got " + (started.size() - 1) + " events");
            StartedLine nobody = started.getLast();
            helper.assertTrue(nobody.bubbleViewers().isEmpty() && nobody.chatViewers().isEmpty(),
                    "a line sent to nobody has no viewers, got " + ids(nobody.bubbleViewers()) + " and " + ids(nobody.chatViewers()));
            assertImmutable(helper, nobody.bubbleViewers(), "an empty bubbleViewers");
        } finally {
            endScene(helper, engine, transport, speaker);
        }
        helper.succeed();
    }

    /** The engine asks who tracks the speaker once as a line starts, not once per player in the level. */
    @GameTest
    public void trackersAreLookedUpOncePerLine(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        try {
            ServerPlayer first = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer second = transport.player(helper, 3, 2, 3, true, true);
            ServerPlayer third = transport.player(helper, 4, 2, 3, true, true);
            engine.say(speaker, guard("Once is enough").build());
            helper.assertTrue(transport.trackerLookups() == 1, "one lookup for the line, got " + transport.trackerLookups());
            List<ServerPlayer> shown = transport.sentTo("show Once is enough");
            helper.assertTrue(shown.contains(first) && shown.contains(second) && shown.contains(third),
                    "all three tracking players were sent the bubble, got " + ids(shown));
        } finally {
            endScene(helper, engine, transport, speaker);
        }
        helper.succeed();
    }

    /**
     * A listener that was unregistered hears nothing more. The Started listener removes itself from inside its own event, and
     * the line that follows no longer reaches it.
     */
    @GameTest
    public void unregisteredListenersHearNothingMore(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        List<String> started = new ArrayList<>();
        AtomicReference<BarkEvents.Registration> startedRegistration = new AtomicReference<>();
        BarkEvents.Registration cancelling = BarkEvents.registerBeforeSay(
                (speaker, bark) -> bark.text().getString().equals("unhook-me") ? null : bark);
        try {
            startedRegistration.set(BarkEvents.registerStarted(line -> {
                if (line.bark().text().getString().equals("unhook-me")) {
                    started.add("started");
                    startedRegistration.get().unregister();
                }
            }));
            BarkHandle cancelled = engine.say(villager, guard("unhook-me").build());
            helper.assertTrue(cancelled.outcome().equals(Optional.of(BarkOutcome.CANCELLED)),
                    "the BeforeSay listener cancels the line, got " + cancelled.outcome());
            helper.assertTrue(started.isEmpty(), "a cancelled line fires no Started event, got " + started);

            cancelling.unregister();
            cancelling.unregister();
            BarkHandle handle = engine.say(villager, guard("unhook-me").build());
            helper.assertTrue(!handle.isDone(), "the line starts once the cancelling listener is gone, got " + handle.outcome());
            helper.assertTrue(started.equals(List.of("started")), "the Started listener heard it, got " + started);

            engine.stop(villager);
            BarkHandle again = engine.say(villager, guard("unhook-me").build());
            helper.assertTrue(!again.isDone(), "the next line starts, got " + again.outcome());
            helper.assertTrue(started.equals(List.of("started")),
                    "the Started listener removed itself in its own event, got " + started);
        } finally {
            cancelling.unregister();
            BarkEvents.Registration registration = startedRegistration.get();
            if (registration != null) {
                registration.unregister();
            }
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /**
     * Each line of a sayAll fires once, as it starts and not before: the first at once, the others on the ticks their bubbles
     * go out, each just after its own bubble and before the next one, with the handle sayAll returned for that line.
     */
    @GameTest(maxTicks = 60)
    public void startedFiresAsEachLineOfASequenceStarts(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        MinecraftServer server = helper.getLevel().getServer();
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> endScene(helper, engine, transport, speaker);
        boolean scheduled = false;
        try {
            ServerPlayer viewer = transport.player(helper, 2, 2, 3, true, true);
            // Each event, with its tick and what the viewer had been sent by then.
            List<String> fired = new ArrayList<>();
            List<BarkHandle> firedHandles = new ArrayList<>();
            watchStarted(speaker, line -> {
                fired.add(line.bark().text().getString() + " at " + server.getTickCount() + " after " + transport.got(viewer));
                firedHandles.add(line.handle());
            });
            helper.onEachTick(() -> engine.tick(server));
            // Each line types in 2 or 3 ticks and holds 5, and the next starts 5 ticks after: all three are done within 35 ticks.
            List<BarkHandle> handles = engine.sayAll(speaker, List.of(
                    guard("One").duration(5).build(), guard("Two").duration(5).build(), guard("Three").duration(5).build()));
            long saidAt = server.getTickCount();
            helper.assertTrue(fired.equals(List.of("One at " + saidAt + " after [show One]")),
                    "only the first line has started when the sequence is said, got " + fired);
            checkLater(helper, 40, () -> {
                long two = transport.sentAt("show Two");
                long three = transport.sentAt("show Three");
                helper.assertTrue(saidAt < two && two < three, "the lines started on three ticks, got " + saidAt + ", " + two + " and " + three);
                List<String> expected = List.of(
                        "One at " + saidAt + " after [show One]",
                        "Two at " + two + " after [show One, show Two]",
                        "Three at " + three + " after [show One, show Two, show Three]");
                helper.assertTrue(fired.equals(expected), "each line fired once, as it started: expected " + expected + ", got " + fired);
                for (int i = 0; i < 3; i++) {
                    helper.assertTrue(firedHandles.get(i) == handles.get(i), "line " + (i + 1) + "'s event has the handle sayAll returned for it");
                    assertOutcome(helper, handles.get(i), BarkOutcome.FINISHED, "line " + (i + 1));
                }
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /**
     * Lines that never start fire nothing: one cancelled while queued, an empty and a blank one, one a BeforeSay listener
     * cancels, one interrupted while queued, one said to a dead speaker, and one said once the engine is cleared. The line the
     * interrupt cut off while it played had started, so it fired once.
     */
    @GameTest(maxTicks = 60)
    public void startedSkipsLinesThatNeverStart(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        MinecraftServer server = helper.getLevel().getServer();
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Villager dead = helper.spawn(EntityTypes.VILLAGER, 3, 2, 1);
        Runnable end = () -> endScene(helper, engine, transport, speaker, dead);
        boolean scheduled = false;
        try {
            transport.player(helper, 2, 2, 3, true, true);
            List<String> fired = new ArrayList<>();
            watchStarted(speaker, line -> fired.add(line.bark().text().getString()));
            watchStarted(dead, line -> fired.add("the dead villager's " + line.bark().text().getString()));
            helper.onEachTick(() -> engine.tick(server));

            BarkHandle playing = engine.say(speaker, guard("Playing").build());
            BarkHandle cancelled = engine.say(speaker, guard("Cancelled while queued").build());
            cancelled.cancel();
            BarkHandle empty = engine.say(speaker, Component.empty());
            BarkHandle blank = engine.say(speaker, Component.literal("   "));
            BarkHandle vetoed = engine.say(speaker, guard("cancel-me").build()); // the BeforeSay listener above cancels it
            BarkHandle dropped = engine.say(speaker, guard("Interrupted while queued").build());
            BarkHandle cutIn = engine.say(speaker, guard("Cut in").duration(5).interrupt().build());
            dead.kill(helper.getLevel());
            BarkHandle tooLate = engine.say(dead, guard("Too late").build());

            assertOutcome(helper, cancelled, BarkOutcome.CANCELLED, "the line cancelled while queued");
            assertOutcome(helper, empty, BarkOutcome.FINISHED, "the empty line");
            assertOutcome(helper, blank, BarkOutcome.FINISHED, "the blank line");
            assertOutcome(helper, vetoed, BarkOutcome.CANCELLED, "the line BeforeSay cancelled");
            assertOutcome(helper, dropped, BarkOutcome.INTERRUPTED, "the line interrupted while queued");
            assertOutcome(helper, playing, BarkOutcome.INTERRUPTED, "the line interrupted while it played");
            helper.assertTrue(!cutIn.isDone(), "the interrupting line plays, got " + cutIn.outcome());
            helper.assertTrue(fired.equals(List.of("Playing", "Cut in")), "only the two lines that started fired, got " + fired);
            checkLater(helper, 30, () -> {
                assertOutcome(helper, cutIn, BarkOutcome.FINISHED, "the interrupting line");
                assertOutcome(helper, tooLate, BarkOutcome.SPEAKER_GONE, "the dead villager's line");
                engine.clear();
                assertOutcome(helper, engine.say(speaker, guard("After the clear").build()), BarkOutcome.CANCELLED, "a line said once the engine is cleared");
                helper.assertTrue(fired.equals(List.of("Playing", "Cut in")), "no other line ever fired, got " + fired);
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** A started line's handle is the very one say returned, and its bark is the one the BeforeSay listeners left: rewritten here. */
    @GameTest
    public void startedGivesTheSaidHandleAndTheChangedBark(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        List<StartedLine> started = new ArrayList<>();
        watchStarted(speaker, started::add);
        try {
            transport.player(helper, 2, 2, 3, true, true);
            // The word filter listener above turns "filter-me" into "*****".
            BarkHandle handle = engine.say(speaker, guard("filter-me").build());
            helper.assertTrue(started.size() == 1, "the line fired once, got " + started.size());
            StartedLine line = started.getFirst();
            helper.assertTrue(line.handle() == handle, "the event's handle is the one say returned");
            helper.assertTrue(line.bark().text().getString().equals("*****"), "the event's bark has the listener's text, got " + line.bark().text().getString());
            helper.assertTrue(line.bark().speakerName().map(Component::getString).equals(Optional.of("Guard")),
                    "the event's bark keeps the line's other options, got " + line.bark().speakerName());
        } finally {
            endScene(helper, engine, transport, speaker);
        }
        helper.succeed();
    }

    /**
     * A Started listener that throws an exception or a LinkageError is logged at ERROR, with the speaker and the listener's
     * class, and the next listener still gets the line, which plays on. registerStarted(null) throws NullPointerException.
     */
    @GameTest
    public void startedListenerThatThrowsIsLoggedAndSkipped(GameTestHelper helper) {
        boolean threw = false;
        try {
            BarkEvents.registerStarted(null);
        } catch (NullPointerException e) {
            threw = true;
        }
        helper.assertTrue(threw, "registerStarted(null) throws NullPointerException");

        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        List<String> fired = new ArrayList<>();
        watchStarted(speaker, line -> fired.add(line.bark().text().getString()));
        BarksErrors errors = new BarksErrors();
        Logger root = (Logger) LogManager.getRootLogger();
        errors.start();
        root.addAppender(errors);
        try {
            transport.player(helper, 2, 2, 3, true, true);
            // ThrowingStartedListener, registered before the watching listener, throws for both lines.
            engine.say(speaker, guard("started-throw-me").build());
            BarkHandle linked = engine.say(speaker, guard("started-link-me").interrupt().build());
            helper.assertTrue(!linked.isDone() && engine.isSpeaking(speaker), "the line plays on though a listener threw, got " + linked.outcome());
        } finally {
            root.removeAppender(errors);
            errors.stop();
            endScene(helper, engine, transport, speaker);
        }
        helper.assertTrue(fired.equals(List.of("started-throw-me", "started-link-me")), "the next listener still got both lines, got " + fired);
        helper.assertTrue(errors.seen.size() == 2, "each failure was logged once at ERROR, got " + errors.seen);
        String listener = ThrowingStartedListener.class.getName();
        String speakerId = speaker.getUUID().toString();
        List<String> thrown = List.of(IllegalStateException.class.getName(), NoClassDefFoundError.class.getName());
        for (int i = 0; i < 2; i++) {
            String logged = errors.seen.get(i);
            helper.assertTrue(logged.contains(listener) && logged.contains(speakerId) && logged.endsWith("(" + thrown.get(i) + ")"),
                    "the error names the listener's class and the speaker, with the " + thrown.get(i) + ", got " + logged);
        }
        helper.succeed();
    }

    /**
     * A Started listener may say a line to the same speaker: it queues behind the line that started, without harm, and starts
     * (and fires) once that line is done.
     */
    @GameTest(maxTicks = 60)
    public void startedListenerMaySayToTheSameSpeaker(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        MinecraftServer server = helper.getLevel().getServer();
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> endScene(helper, engine, transport, speaker);
        boolean scheduled = false;
        try {
            ServerPlayer viewer = transport.player(helper, 2, 2, 3, true, true);
            List<String> fired = new ArrayList<>();
            List<BarkHandle> followUps = new ArrayList<>();
            watchStarted(speaker, line -> {
                fired.add(line.bark().text().getString());
                if (line.bark().text().getString().equals("First")) {
                    followUps.add(engine.say(speaker, guard("Follow-up").duration(5).build()));
                }
            });
            helper.onEachTick(() -> engine.tick(server));
            BarkHandle first = engine.say(speaker, guard("First").duration(5).build());
            long saidAt = server.getTickCount();
            helper.assertTrue(followUps.size() == 1 && !followUps.getFirst().isDone(), "the listener's line is queued, got " + followUps);
            helper.assertTrue(!first.isDone() && engine.isSpeaking(speaker), "the first line plays on, got " + first.outcome());
            helper.assertTrue(fired.equals(List.of("First")), "the listener's line has not started yet, got " + fired);
            transport.expect(helper, viewer, List.of("show First"), "only the first line is shown so far");
            checkLater(helper, 40, () -> {
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first line");
                assertOutcome(helper, followUps.getFirst(), BarkOutcome.FINISHED, "the listener's line");
                helper.assertTrue(fired.equals(List.of("First", "Follow-up")), "the listener's line fired when it started, got " + fired);
                transport.expect(helper, viewer, List.of("show First", "show Follow-up"), "both lines were shown in order, and neither was ended early");
                long followedAt = transport.sentAt("show Follow-up");
                helper.assertTrue(followedAt > saidAt, "the listener's line started later than the first, got tick " + followedAt + " against " + saidAt);
                helper.assertTrue(!engine.isSpeaking(speaker), "the speaker is done");
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /**
     * A Started listener may cancel the line that just started: it ends as CANCELLED at once, its viewer gets the end, and the
     * speaker's next queued line starts at once and fires, before the cancel returns.
     */
    @GameTest(maxTicks = 80)
    public void startedListenerMayCancelTheLineThatStarted(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        MinecraftServer server = helper.getLevel().getServer();
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Runnable end = () -> endScene(helper, engine, transport, speaker);
        boolean scheduled = false;
        try {
            ServerPlayer viewer = transport.player(helper, 2, 2, 3, true, true);
            List<String> fired = new ArrayList<>();
            watchStarted(speaker, line -> {
                String text = line.bark().text().getString();
                fired.add(text);
                if (text.equals("Cancel on start")) {
                    line.handle().cancel();
                    fired.add("then cancelled: " + line.handle().outcome().map(Enum::name).orElse("not done"));
                }
            });
            helper.onEachTick(() -> engine.tick(server));
            // "Opening" plays first, so the other two start from the engine's tick, as the later lines of a sequence do.
            BarkHandle opening = engine.say(speaker, guard("Opening").duration(5).build());
            List<BarkHandle> rest = engine.sayAll(speaker, List.of(guard("Cancel on start").build(), guard("Next").duration(5).build()));
            checkLater(helper, 50, () -> {
                assertOutcome(helper, opening, BarkOutcome.FINISHED, "the opening line");
                assertOutcome(helper, rest.get(0), BarkOutcome.CANCELLED, "the line the listener cancelled");
                assertOutcome(helper, rest.get(1), BarkOutcome.FINISHED, "the line after it");
                List<String> expected = List.of("Opening", "Cancel on start", "Next", "then cancelled: CANCELLED");
                helper.assertTrue(fired.equals(expected), "each started line fired once, the next one inside the cancel: expected " + expected + ", got " + fired);
                transport.expect(helper, viewer, List.of("show Opening", "show Cancel on start", "show Next", "end Cancel on start CANCELLED"),
                        "the viewer was shown the cancelled line, then the next, and told the cancelled one ended");
                helper.assertTrue(transport.sentAt("show Next") == transport.sentAt("show Cancel on start"), "the next line started on the same tick");
                helper.assertTrue(!engine.isSpeaking(speaker), "the speaker is done");
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /**
     * The documented order: a line's Started event comes before the callbacks of the line it replaced. An interrupting line
     * fires before the interrupted line's onFinish runs, so every line's event is the first thing heard of it.
     */
    @GameTest
    public void startedFiresBeforeTheCallbacksOfTheLineItReplaced(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        List<String> heard = new ArrayList<>();
        watchStarted(speaker, line -> heard.add("started " + line.bark().text().getString()));
        try {
            transport.player(helper, 2, 2, 3, true, true);
            BarkHandle replaced = engine.say(speaker, guard("Replaced").build());
            replaced.onFinish(outcome -> heard.add("finished Replaced " + outcome));
            engine.say(speaker, guard("Replacement").interrupt().build());
            List<String> expected = List.of("started Replaced", "started Replacement", "finished Replaced INTERRUPTED");
            helper.assertTrue(heard.equals(expected), "expected " + expected + ", got " + heard);
        } finally {
            endScene(helper, engine, transport, speaker);
        }
        helper.succeed();
    }

    /**
     * The order holds for each listener only until an earlier-registered one ends the line or starts another. Here the first
     * of a pair cancels the line as it starts, so the next queued line starts inside that cancel: the first listener still
     * gets the events in start order, but the second gets the next line's event first, then the cancelled line's, by then done.
     */
    @GameTest
    public void startedOrderHoldsOnlyUntilAnEarlierListenerEndsTheLine(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        Villager speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        ORDER_FIRST.clear();
        ORDER_SECOND.clear();
        try {
            transport.player(helper, 2, 2, 3, true, true);
            BarkHandle opening = engine.say(speaker, guard("Opening").build());
            BarkHandle cancelled = engine.say(speaker, guard("order-cancel-me").build());
            BarkHandle next = engine.say(speaker, guard("order-next").build());
            // Cancelling the playing line starts "order-cancel-me" at once; the first listener cancels it, so "order-next" starts too.
            opening.cancel();
            assertOutcome(helper, cancelled, BarkOutcome.CANCELLED, "the line the first listener cancelled");
            helper.assertTrue(!next.isDone() && engine.isSpeaking(speaker), "the next line plays, got " + next.outcome());
            helper.assertTrue(ORDER_FIRST.equals(List.of("order-cancel-me", "order-next")),
                    "the listener that cancels gets the events in start order, got " + ORDER_FIRST);
            helper.assertTrue(ORDER_SECOND.equals(List.of("order-next playing", "order-cancel-me CANCELLED")),
                    "a later listener gets the next line's event first, then the cancelled line's, already done; got " + ORDER_SECOND);
        } finally {
            endScene(helper, engine, transport, speaker);
        }
        helper.succeed();
    }

    private static void runCommand(GameTestHelper h, String command) {
        var server = h.getLevel().getServer();
        var source = server.createCommandSourceStack().withLevel(h.getLevel()).withPosition(h.absoluteVec(new Vec3(1, 2, 1)));
        server.getCommands().performPrefixedCommand(source, command);
    }

    @GameTest
    public void sayCommandMakesTargetsSpeak(GameTestHelper h) {
        Villager villager = h.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        runCommand(h, "bark say @e[type=villager,distance=..3] \"Hi\"");
        h.assertTrue(Barks.isSpeaking(villager), "the villager speaks");
        Barks.stop(villager);
        h.succeed();
    }

    @GameTest
    public void sayCommandAppliesOptions(GameTestHelper h) {
        Villager villager = h.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        OPTS_SEEN.set(null);
        runCommand(h, "bark say @e[type=villager,distance=..3] \"opts-check\" "
                + "{shape:\"shout\",emotion:\"barks:angry\",interrupt:true,duration:40,tint:\"#FF0000\",skin:\"mypack:wood_sign\"}");
        Bark seen = OPTS_SEEN.get();
        h.assertTrue(seen != null, "the capture listener saw the bark");
        h.assertTrue(seen.shape() == BarkShape.SHOUT, "shape is shout, got " + seen.shape());
        h.assertTrue(seen.emotion().equals(Identifier.fromNamespaceAndPath("barks", "angry")), "emotion is barks:angry, got " + seen.emotion());
        h.assertTrue(seen.interrupt(), "interrupt is set");
        h.assertTrue(seen.durationTicks().equals(OptionalInt.of(40)), "duration is 40, got " + seen.durationTicks());
        h.assertTrue(seen.tint().equals(OptionalInt.of(0xFF0000)), "tint is 0xFF0000, got " + seen.tint());
        h.assertTrue(seen.skin().equals(Optional.of(Identifier.fromNamespaceAndPath("mypack", "wood_sign"))),
                "skin is mypack:wood_sign, got " + seen.skin());
        Barks.stop(villager);
        h.succeed();
    }

    private static void assertRejected(GameTestHelper h, String command, String key) {
        var server = h.getLevel().getServer();
        var source = server.createCommandSourceStack().withLevel(h.getLevel()).withPosition(h.absoluteVec(new Vec3(1, 2, 1)));
        try {
            server.getCommands().getDispatcher().execute(command, source);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            String got = e.getRawMessage() instanceof Component c && c.getContents() instanceof TranslatableContents t ? t.getKey() : String.valueOf(e.getRawMessage());
            h.assertTrue(got.equals(key), "'" + command + "' fails with " + key + ", got " + got);
            return;
        }
        h.assertTrue(false, "'" + command + "' should have been rejected");
    }

    @GameTest
    public void badOptionsFailAndSayNothing(GameTestHelper h) {
        Villager villager = h.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        String say = "bark say @e[type=villager,distance=..3] \"Hi\" ";
        assertRejected(h, say + "{shape:\"loud\"}", "commands.barks.option.invalid");
        assertRejected(h, say + "{sparkles:1}", "commands.barks.option.unknown");
        assertRejected(h, say + "{duration:-5}", "commands.barks.option.invalid");
        assertRejected(h, say + "{emotion:\"barks:nope\"}", "commands.barks.option.invalid");
        assertRejected(h, say + "{skin:\"Not A Skin\"}", "commands.barks.option.invalid");
        assertRejected(h, say + "{skin:1}", "commands.barks.option.invalid");
        h.assertTrue(!Barks.isSpeaking(villager), "no bad option makes the villager speak");
        h.succeed();
    }

    @GameTest
    public void sayCommandSpeaksForEveryTarget(GameTestHelper h) {
        Villager a = h.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Villager b = h.spawn(EntityTypes.VILLAGER, 2, 2, 1);
        runCommand(h, "bark say @e[type=villager,distance=..4] \"Hi\"");
        h.assertTrue(Barks.isSpeaking(a) && Barks.isSpeaking(b), "both villagers speak");
        Barks.stop(a);
        Barks.stop(b);
        h.succeed();
    }

    @GameTest
    public void badOptionsStopEveryTargetFromSpeaking(GameTestHelper h) {
        Villager a = h.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Villager b = h.spawn(EntityTypes.VILLAGER, 2, 2, 1);
        assertRejected(h, "bark say @e[type=villager,distance=..4] \"Hi\" {duration:-5}", "commands.barks.option.invalid");
        h.assertTrue(!Barks.isSpeaking(a) && !Barks.isSpeaking(b), "neither villager speaks");
        h.succeed();
    }

    @GameTest
    public void stopCommandStopsTargets(GameTestHelper h) {
        Villager villager = h.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        Barks.say(villager, Component.literal("Hello"));
        h.assertTrue(Barks.isSpeaking(villager), "the villager speaks first");
        runCommand(h, "bark stop @e[type=villager,distance=..3]");
        h.assertTrue(!Barks.isSpeaking(villager), "the villager stopped");
        h.succeed();
    }
}
