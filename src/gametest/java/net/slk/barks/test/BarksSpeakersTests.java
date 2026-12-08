package net.slk.barks.test;

import io.netty.buffer.Unpooled;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.Barks;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.SpeakerPlace;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.values.ReaderValues;

/**
 * Game tests of the speaker type and of the place its payloads carry, which need a level and its registries; and of the
 * server speaking for each kind of speaker, on an engine of each test's own with mock players (R15), as in BarksValuesTests.
 */
public class BarksSpeakersTests {
    private static RegistryFriendlyByteBuf buffer(GameTestHelper helper) {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
    }

    private static ShowBarkPayload show(int entityId, Optional<SpeakerPlace> place) {
        return new ShowBarkPayload(entityId, 3, Component.literal("Halt!"), BarkShape.SHOUT,
                Identifier.fromNamespaceAndPath("barks", "angry"), Optional.empty(), 10, 20, 60, 64.0f, OptionalInt.empty(), true,
                Component.literal("Guard"), ReaderValues.EMPTY, place, Optional.empty(), Optional.empty());
    }

    private static byte[] bytes(RegistryFriendlyByteBuf buf) {
        byte[] out = new byte[buf.readableBytes()];
        buf.getBytes(buf.readerIndex(), out);
        return out;
    }

    private static boolean isPrefix(byte[] prefix, byte[] whole) {
        if (prefix.length >= whole.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (prefix[i] != whole[i]) {
                return false;
            }
        }
        return true;
    }

    @GameTest
    public void eachKindAnswersOnlyItsOwnAccessors(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 2, 1, 2);
        BarkSpeaker entity = BarkSpeaker.of(villager);
        helper.assertTrue(entity.entity().orElse(null) == villager, "of(villager).entity() is the villager");
        helper.assertTrue(entity.block().isEmpty() && entity.point().isEmpty() && entity.screen().isEmpty(),
                "an entity speaker has no block, point or screen");
        helper.assertTrue(entity.level().orElse(null) == level, "an entity speaker's level is its entity's");

        BlockPos pos = new BlockPos(5, 64, 6);
        BarkSpeaker block = BarkSpeaker.atBlock(level, pos);
        helper.assertTrue(block.block().orElseThrow().equals(pos), "atBlock keeps the pos");
        helper.assertTrue(block.entity().isEmpty() && block.point().isEmpty() && block.screen().isEmpty(), "a block speaker has only a block");
        helper.assertTrue(block.level().orElse(null) == level, "a block speaker's level is its own");

        Vec3 v = new Vec3(10.5, 64, 10.25);
        BarkSpeaker point = BarkSpeaker.at(level, v);
        helper.assertTrue(point.point().orElseThrow().equals(v), "at keeps the point");
        helper.assertTrue(point.entity().isEmpty() && point.block().isEmpty() && point.screen().isEmpty(), "a point speaker has only a point");
        helper.assertTrue(point.level().orElse(null) == level, "a point speaker's level is its own");

        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BarkSpeaker screen = BarkSpeaker.onScreen(player, .25f, .75f);
        helper.assertTrue(screen.screen().orElseThrow().equals(new BarkSpeaker.Screen(player.getUUID(), .25f, .75f)),
                "onScreen keeps the player's UUID and the spot");
        helper.assertTrue(screen.level().isEmpty(), "a screen speaker has no level");
        helper.assertTrue(screen.entity().isEmpty() && screen.block().isEmpty() && screen.point().isEmpty(), "a screen speaker has only a screen");
        helper.succeed();
    }

    @GameTest
    public void pointsAreEqualOnlyAtTheExactSamePosition(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BarkSpeaker a = BarkSpeaker.at(level, new Vec3(10, 64, 10));
        BarkSpeaker b = BarkSpeaker.at(level, new Vec3(10, 64, 10));
        helper.assertTrue(a.equals(b) && a.hashCode() == b.hashCode(), "the same point is equal, with equal hash codes");
        helper.assertTrue(!a.equals(BarkSpeaker.at(level, new Vec3(10.000000001, 64, 10))), "a point off by float noise is another speaker");
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        if (nether != null) {
            helper.assertTrue(!a.equals(BarkSpeaker.at(nether, new Vec3(10, 64, 10))), "the same point in another dimension is another speaker");
            helper.assertTrue(!BarkSpeaker.atBlock(level, new BlockPos(1, 2, 3)).equals(BarkSpeaker.atBlock(nether, new BlockPos(1, 2, 3))),
                    "the same block in another dimension is another speaker");
        }
        helper.succeed();
    }

    @GameTest
    public void entitySpeakersAreEqualByEntity(GameTestHelper helper) {
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 2, 1, 2);
        Entity other = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 3, 1, 3);
        helper.assertTrue(BarkSpeaker.of(villager).equals(BarkSpeaker.of(villager)), "the same entity is the same speaker");
        helper.assertTrue(BarkSpeaker.of(villager).hashCode() == BarkSpeaker.of(villager).hashCode(), "with equal hash codes");
        helper.assertTrue(!BarkSpeaker.of(villager).equals(BarkSpeaker.of(other)), "another entity is another speaker");
        helper.succeed();
    }

    @GameTest
    public void blocksAndScreensAreEqualByTheirCoordinates(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        BlockPos pos = new BlockPos(1, 2, 3);
        helper.assertTrue(BarkSpeaker.atBlock(level, pos).equals(BarkSpeaker.atBlock(level, new BlockPos(1, 2, 3)))
                && BarkSpeaker.atBlock(level, pos).hashCode() == BarkSpeaker.atBlock(level, new BlockPos(1, 2, 3)).hashCode(),
                "the same block is equal");
        helper.assertTrue(!BarkSpeaker.atBlock(level, pos).equals(BarkSpeaker.atBlock(level, new BlockPos(1, 2, 4))), "another block is not");
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        ServerPlayer other = helper.makeMockServerPlayerInLevel();
        BarkSpeaker spot = BarkSpeaker.onScreen(player, .5f, .5f);
        helper.assertTrue(spot.equals(BarkSpeaker.onScreen(player, .5f, .5f)) && spot.hashCode() == BarkSpeaker.onScreen(player, .5f, .5f).hashCode(),
                "the same spot for the same player is equal");
        helper.assertTrue(!spot.equals(BarkSpeaker.onScreen(player, .5f, .6f)), "another spot is not");
        helper.assertTrue(!spot.equals(BarkSpeaker.onScreen(other, .5f, .5f)), "another player's is not");
        helper.assertTrue(!spot.equals(BarkSpeaker.atBlock(level, pos)), "kinds differ");
        helper.succeed();
    }

    @GameTest
    public void showAndEndPayloadsCarryAPlace(GameTestHelper helper) {
        SpeakerPlace[] places = {
                new SpeakerPlace.Point(new Vec3(10.5, 64, -3.25)),
                new SpeakerPlace.Block(new BlockPos(-4, 70, 9)),
                new SpeakerPlace.Screen(.25f, .75f)};
        RegistryFriendlyByteBuf buf = buffer(helper);
        for (SpeakerPlace place : places) {
            ShowBarkPayload sent = show(-1, Optional.of(place));
            buf.clear();
            ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
            helper.assertTrue(ShowBarkPayload.STREAM_CODEC.decode(buf).equals(sent), "a show payload with " + place + " round-trips");
            helper.assertTrue(!buf.isReadable(), "and is read to its end");

            EndBarkPayload end = new EndBarkPayload(-1, 3, BarkOutcome.CANCELLED, Optional.of(place), 0);
            buf.clear();
            EndBarkPayload.STREAM_CODEC.encode(buf, end);
            helper.assertTrue(EndBarkPayload.STREAM_CODEC.decode(new RegistryFriendlyByteBuf(buf, helper.getLevel().registryAccess())).equals(end),
                    "an end payload with " + place + " round-trips");
        }

        ShowBarkPayload bare = show(12, Optional.empty());
        buf.clear();
        ShowBarkPayload.STREAM_CODEC.encode(buf, bare);
        byte[] bareBytes = bytes(buf);
        helper.assertTrue(ShowBarkPayload.STREAM_CODEC.decode(buf).equals(bare), "a show payload with no place round-trips");
        buf.clear();
        ShowBarkPayload.STREAM_CODEC.encode(buf, show(12, Optional.of(places[0])));
        helper.assertTrue(isPrefix(bareBytes, bytes(buf)), "a show payload's bytes without a place are a prefix of those with one");

        EndBarkPayload bareEnd = new EndBarkPayload(12, 3, BarkOutcome.CANCELLED, Optional.empty(), 0);
        buf.clear();
        EndBarkPayload.STREAM_CODEC.encode(buf, bareEnd);
        byte[] bareEndBytes = bytes(buf);
        helper.assertTrue(EndBarkPayload.STREAM_CODEC.decode(new RegistryFriendlyByteBuf(buf, helper.getLevel().registryAccess())).equals(bareEnd),
                "an end payload with no place round-trips");
        buf.clear();
        EndBarkPayload.STREAM_CODEC.encode(buf, new EndBarkPayload(12, 3, BarkOutcome.CANCELLED, Optional.of(places[1]), 0));
        helper.assertTrue(isPrefix(bareEndBytes, bytes(buf)), "an end payload's bytes without a place are a prefix of those with one");
        helper.succeed();
    }

    @GameTest
    public void anEntitySpeakersLevelFollowsTheEntity(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        ServerLevel nether = level.getServer().getLevel(Level.NETHER);
        helper.assertTrue(nether != null, "the test server has a nether to move the player to");
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        BarkSpeaker speaker = BarkSpeaker.of(player);
        helper.assertTrue(speaker.level().orElse(null) == player.level(), "the level starts as the player's");
        ServerLevel before = (ServerLevel) player.level();
        try {
            player.setServerLevel(nether);
            helper.assertTrue(speaker.level().orElse(null) == nether, "after the player changes level in place, level() follows");
        } finally {
            player.setServerLevel(before);
        }
        helper.assertTrue(speaker.level().orElse(null) == before, "and follows back");
        helper.succeed();
    }

    @GameTest
    public void screenSpotsAreCheckedEndToEnd(GameTestHelper helper) {
        ServerPlayer player = helper.makeMockServerPlayerInLevel();
        boolean threw = false;
        try {
            BarkSpeaker.onScreen(player, 1.01f, .5f);
        } catch (IllegalArgumentException e) {
            threw = true;
        }
        helper.assertTrue(threw, "onScreen refuses 1.01");
        helper.succeed();
    }

    @GameTest
    public void anEntitySpeakersDescriptionNamesTheEntity(GameTestHelper helper) {
        Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 2, 1, 2);
        String text = BarkSpeaker.of(villager).toString();
        helper.assertTrue(text.contains(villager.getName().getString()) && text.contains(villager.getUUID().toString()),
                "the description has the name and UUID, got " + text);
        helper.succeed();
    }

    // The server speaking for each kind, on engines of the tests' own.

    /**
     * An engine of the test's own, opened for the test server: a screen spot's player is looked up among the players of the
     * server the engine serves.
     */
    private static BarkEngine engine(GameTestHelper helper, RecordingTransport transport) {
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        engine.open(helper.getLevel().getServer());
        return engine;
    }

    /** Ends a test's own engine and takes its mock players out of the level. */
    private static void end(GameTestHelper helper, BarkEngine engine, RecordingTransport transport) {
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

    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    private static ShowBarkPayload onlyShow(GameTestHelper helper, RecordingTransport transport, ServerPlayer player, String who) {
        List<ShowBarkPayload> shows = transport.shows(player);
        helper.assertTrue(shows.size() == 1, who + " was sent one bubble, got " + transport.got(player));
        return shows.getFirst();
    }

    private static void assertOutcome(GameTestHelper helper, BarkHandle handle, BarkOutcome expected, String what) {
        helper.assertTrue(handle.outcome().equals(Optional.of(expected)), what + ": expected " + expected + ", got " + handle.outcome());
    }

    /** Puts a stone block at a spot of the test, and gives its absolute position. */
    private static BlockPos stone(GameTestHelper helper, BlockPos at) {
        helper.setBlock(at, Blocks.STONE);
        return helper.absolutePos(at);
    }

    @GameTest
    public void aPointLineReachesPlayersInRange(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        try {
            // A point needs no entity loaded, so the reader needs to track nothing.
            ServerPlayer near = transport.player(helper, 1, 2, 6, true, false);
            ServerPlayer far = transport.player(helper, 1, 2, 31, true, true);
            Vec3 point = helper.absoluteVec(new Vec3(1, 2, 1));
            engine.say(BarkSpeaker.at(helper.getLevel(), point), line("Over here"));
            ShowBarkPayload show = onlyShow(helper, transport, near, "the reader 5 blocks away");
            helper.assertTrue(show.entityId() == -1, "a point's line has no entity, got " + show.entityId());
            helper.assertTrue(show.place().equals(Optional.of(new SpeakerPlace.Point(point))), "it carries the point, got " + show.place());
            helper.assertTrue(show.speakerName().getString().isEmpty(), "a point has no name, got " + show.speakerName().getString());
            transport.expect(helper, far, List.of(), "a reader 30 blocks away, beyond the speech range, gets nothing");
        } finally {
            end(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest
    public void aBlockLineSitsOnItsBlockAndUsesItsName(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        try {
            BlockPos pos = stone(helper, new BlockPos(1, 1, 1));
            ServerPlayer reader = transport.player(helper, 1, 2, 6, true, false);
            ServerPlayer vanilla = transport.player(helper, 2, 2, 6, false, false);
            BarkSpeaker statue = BarkSpeaker.atBlock(helper.getLevel(), pos);
            engine.say(statue, line("I am awake."));
            ShowBarkPayload show = onlyShow(helper, transport, reader, "the reader");
            helper.assertTrue(show.entityId() == -1 && show.place().equals(Optional.of(new SpeakerPlace.Block(pos))),
                    "the bubble sits on its block, got " + show.entityId() + " and " + show.place());
            String name = Blocks.STONE.getName().getString();
            helper.assertTrue(show.speakerName().getString().equals(name), "the bubble is named for the block, got " + show.speakerName().getString());
            transport.expect(helper, vanilla, List.of("chat " + name + ": I am awake."), "a player without Barks reads the block's name");
            transport.forget();

            engine.say(statue, Bark.of(Component.literal("Who goes there?")).speakerName(Component.literal("Statue")).interrupt().build());
            transport.expect(helper, vanilla, List.of("chat Statue: Who goes there?"), "a set speakerName is used instead");
        } finally {
            end(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest
    public void aNamelessPointLineIsJustItsWordsInChat(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        try {
            ServerPlayer vanilla = transport.player(helper, 1, 2, 4, false, false);
            engine.say(BarkSpeaker.at(helper.getLevel(), helper.absoluteVec(new Vec3(1, 2, 1))), line("Psst"));
            transport.expect(helper, vanilla, List.of("chat Psst"), "the chat line is the words alone, with no name and no ': '");
        } finally {
            end(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest
    public void aScreenLineReachesOnlyItsPlayer(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        try {
            ServerPlayer player = transport.player(helper, 1, 2, 1, true, true);
            ServerPlayer beside = transport.player(helper, 2, 2, 1, true, true);
            ServerPlayer besideWithoutBarks = transport.player(helper, 1, 2, 2, false, false);
            engine.say(BarkSpeaker.onScreen(player, .25f, .75f), line("Only you"));
            ShowBarkPayload show = onlyShow(helper, transport, player, "the screen's player");
            helper.assertTrue(show.entityId() == -1 && show.place().equals(Optional.of(new SpeakerPlace.Screen(.25f, .75f))),
                    "the bubble carries the spot, got " + show.entityId() + " and " + show.place());
            transport.expect(helper, beside, List.of(), "a player beside them gets nothing, even in range");
            transport.expect(helper, besideWithoutBarks, List.of(), "nor any chat line");
        } finally {
            end(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest
    public void anOlderReaderGetsAChatLineForEveryNewKind(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        try {
            ServerLevel level = helper.getLevel();
            BlockPos pos = stone(helper, new BlockPos(3, 1, 1));
            Entity villager = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer older = transport.player(helper, 1, 2, 4, BarksProtocol.THIRD, true);
            engine.say(BarkSpeaker.at(level, helper.absoluteVec(new Vec3(1, 2, 1))), line("From a point"));
            engine.say(BarkSpeaker.atBlock(level, pos), line("From a block"));
            engine.say(BarkSpeaker.onScreen(older, .5f, .5f), line("From your screen"));
            engine.say(villager, Bark.of(Component.literal("From a villager")).speakerName(Component.literal("Guard")).build());
            transport.expectInAnyOrder(helper, older, List.of("chat From a point", "chat " + Blocks.STONE.getName().getString() + ": From a block",
                    "chat From your screen", "show From a villager"), "a protocol 3 reader gets chat for the new kinds, and a bubble from an entity");
            ShowBarkPayload show = onlyShow(helper, transport, older, "the protocol 3 reader");
            helper.assertTrue(show.entityId() == villager.getId() && show.place().isEmpty(),
                    "an entity's line names the entity and carries no place, as in 0.8.0, got " + show.entityId() + " and " + show.place());
        } finally {
            end(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 40)
    public void breakingTheBlockEndsItsLine(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> end(helper, engine, transport);
        boolean scheduled = false;
        try {
            BlockPos at = new BlockPos(1, 1, 1);
            BlockPos pos = stone(helper, at);
            ServerPlayer reader = transport.player(helper, 1, 2, 4, true, false);
            helper.onEachTick(() -> engine.tick(server));
            BarkSpeaker statue = BarkSpeaker.atBlock(helper.getLevel(), pos);
            BarkHandle handle = engine.say(statue, line("Mind the pickaxe"));
            helper.assertTrue(engine.isSpeaking(statue), "the block speaks");
            helper.setBlock(at, Blocks.AIR);
            helper.assertTrue(!engine.isSpeaking(statue), "a broken block is not speaking, even before the engine's next tick");
            checkLater(helper, 3, () -> {
                assertOutcome(helper, handle, BarkOutcome.SPEAKER_GONE, "the line of the broken block");
                List<EndBarkPayload> ends = transport.ends(reader);
                helper.assertTrue(ends.size() == 1, "the reader was sent one end, got " + transport.got(reader));
                EndBarkPayload sent = ends.getFirst();
                helper.assertTrue(sent.outcome() == BarkOutcome.SPEAKER_GONE && sent.entityId() == -1
                        && sent.place().equals(Optional.of(new SpeakerPlace.Block(pos))), "the end names the block, got " + sent);
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest(maxTicks = 40)
    public void replacingTheBlockEndsItsLineButADoorOpeningDoesNot(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> end(helper, engine, transport);
        boolean scheduled = false;
        try {
            BlockPos stoneAt = new BlockPos(1, 1, 1);
            BlockPos stonePos = stone(helper, stoneAt);
            // A door of both halves, standing on stone, so nothing around it breaks it.
            BlockPos doorAt = new BlockPos(4, 2, 1);
            helper.setBlock(doorAt.below(), Blocks.STONE);
            BlockState door = Blocks.OAK_DOOR.defaultBlockState();
            helper.setBlock(doorAt, door.setValue(DoorBlock.HALF, DoubleBlockHalf.LOWER));
            helper.setBlock(doorAt.above(), door.setValue(DoorBlock.HALF, DoubleBlockHalf.UPPER));
            transport.player(helper, 2, 2, 4, true, false);
            helper.onEachTick(() -> engine.tick(server));
            BarkSpeaker doorSpeaker = BarkSpeaker.atBlock(helper.getLevel(), helper.absolutePos(doorAt));
            BarkHandle stoneLine = engine.say(BarkSpeaker.atBlock(helper.getLevel(), stonePos), line("Stone line"));
            BarkHandle doorLine = engine.say(doorSpeaker, line("Door line"));
            helper.setBlock(stoneAt, Blocks.DIRT);
            helper.setBlock(doorAt, helper.getBlockState(doorAt).setValue(DoorBlock.OPEN, true));
            checkLater(helper, 3, () -> {
                assertOutcome(helper, stoneLine, BarkOutcome.SPEAKER_GONE, "the line of the stone that became dirt");
                helper.assertTrue(helper.getBlockState(doorAt).getValue(DoorBlock.OPEN), "the door is open");
                helper.assertTrue(!doorLine.isDone() && engine.isSpeaking(doorSpeaker), "the door's line plays on, got " + doorLine.outcome());
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest(maxTicks = 60)
    public void aBlockLineWhoseBlockIsGoneByItsTurnNeverShows(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> end(helper, engine, transport);
        boolean scheduled = false;
        try {
            BlockPos at = new BlockPos(1, 1, 1);
            BlockPos pos = stone(helper, at);
            ServerPlayer reader = transport.player(helper, 1, 2, 4, true, false);
            helper.onEachTick(() -> engine.tick(server));
            BarkSpeaker statue = BarkSpeaker.atBlock(helper.getLevel(), pos);
            BarkHandle first = engine.say(statue, Bark.of(Component.literal("First")).duration(20).build());
            BarkHandle second = engine.say(statue, line("Second"));
            helper.runAfterDelay(5, () -> helper.setBlock(at, Blocks.AIR));
            checkLater(helper, 10, () -> {
                assertOutcome(helper, first, BarkOutcome.SPEAKER_GONE, "the line that played as the block broke");
                assertOutcome(helper, second, BarkOutcome.SPEAKER_GONE, "the line queued behind it");
                helper.assertTrue(!transport.got(reader).contains("show Second"), "the queued line was never sent, got " + transport.got(reader));
                helper.assertTrue(!engine.isSpeaking(statue), "the broken block is done");

                helper.setBlock(at, Blocks.STONE);
                BarkHandle third = engine.say(statue, line("Third"));
                helper.assertTrue(!third.isDone() && transport.got(reader).contains("show Third"),
                        "a line said once a new block is placed shows, got " + transport.got(reader));
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /**
     * A block line is tied to the block that was there when it was said, not to the queue: one whose block was replaced while
     * it waited ends SPEAKER_GONE at its turn without showing, and a line said to the new block, queued behind it, still plays.
     */
    @GameTest(maxTicks = 80)
    public void aLineQueuedForTheNewBlockStillPlays(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> end(helper, engine, transport);
        boolean scheduled = false;
        try {
            BlockPos at = new BlockPos(1, 1, 1);
            BlockPos pos = stone(helper, at);
            ServerPlayer reader = transport.player(helper, 1, 2, 4, true, false);
            helper.onEachTick(() -> engine.tick(server));
            BarkSpeaker statue = BarkSpeaker.atBlock(helper.getLevel(), pos);
            List<BarkHandle> later = new ArrayList<>();
            BarkHandle first = engine.say(statue, Bark.of(Component.literal("First")).duration(3).build());
            BarkHandle second = engine.say(statue, line("Said to the stone"));
            // As the first line finishes, in the gap before the second's turn, the stone becomes dirt, which is then spoken for.
            first.onFinish(outcome -> {
                helper.setBlock(at, Blocks.DIRT);
                later.add(engine.say(statue, line("Said to the dirt")));
            });
            checkLater(helper, 30, () -> {
                assertOutcome(helper, first, BarkOutcome.FINISHED, "the first line");
                assertOutcome(helper, second, BarkOutcome.SPEAKER_GONE, "the line whose stone was replaced by its turn");
                helper.assertTrue(later.size() == 1 && !later.getFirst().isDone(), "the dirt's line plays, got " + later);
                transport.expect(helper, reader, List.of("show First", "show Said to the dirt"),
                        "the replaced block's line was never sent, and the next one was");
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest(maxTicks = 20)
    public void aPointInAnUnloadedChunkIsGoneAtOnce(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> end(helper, engine, transport);
        boolean scheduled = false;
        try {
            transport.player(helper, 1, 2, 1, true, true);
            helper.onEachTick(() -> engine.tick(server));
            Vec3 far = new Vec3(100000, 64, 100000);
            helper.assertTrue(!helper.getLevel().isLoaded(BlockPos.containing(far)), "the far point's chunk is not loaded");
            BarkSpeaker point = BarkSpeaker.at(helper.getLevel(), far);
            BarkHandle handle = engine.say(point, line("Anyone?"));
            helper.assertTrue(!engine.isSpeaking(point), "a point in an unloaded chunk is never seen speaking");
            checkLater(helper, 2, () -> {
                assertOutcome(helper, handle, BarkOutcome.SPEAKER_GONE, "the far point's line");
                helper.assertTrue(transport.shows().isEmpty() && transport.sentTo("chat Anyone?").isEmpty(), "nothing was sent");
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** A point is gone only when its chunk unloads: one high in the sky, above where blocks can be, still speaks. */
    @GameTest
    public void aPointAboveTheBuildLimitStillSpeaks(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        try {
            ServerPlayer reader = transport.player(helper, 1, 2, 1, true, false);
            Vec3 below = helper.absoluteVec(new Vec3(1, 2, 1));
            Vec3 sky = new Vec3(below.x, helper.getLevel().getMaxY() + 20, below.z);
            BarkSpeaker point = BarkSpeaker.at(helper.getLevel(), sky);
            BarkHandle handle = engine.say(point, Bark.of(Component.literal("Up here")).range(1000).build());
            helper.assertTrue(!handle.isDone() && engine.isSpeaking(point), "the sky point speaks, got " + handle.outcome());
            onlyShow(helper, transport, reader, "the reader below");
        } finally {
            end(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 20)
    public void aScreenLineEndsWhenItsPlayerLeaves(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> end(helper, engine, transport);
        boolean scheduled = false;
        try {
            ServerPlayer player = transport.player(helper, 1, 2, 1, true, true);
            helper.onEachTick(() -> engine.tick(server));
            BarkSpeaker spot = BarkSpeaker.onScreen(player, .5f, .5f);
            BarkHandle handle = engine.say(spot, line("Stay a while"));
            onlyShow(helper, transport, player, "the screen's player");
            transport.removePlayer(helper, player);
            helper.assertTrue(!engine.isSpeaking(spot), "a screen spot whose player left is not speaking");
            checkLater(helper, 2, () -> assertOutcome(helper, handle, BarkOutcome.SPEAKER_GONE, "the line of the player who left"), end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** A screen spot belongs to its player, not to a level: their changing dimension doesn't end its line. */
    @GameTest(maxTicks = 20)
    public void aScreenLineOutlivesADimensionChange(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        ServerLevel nether = server.getLevel(Level.NETHER);
        helper.assertTrue(nether != null, "the test server has a nether to move the player to");
        ServerPlayer player = transport.player(helper, 1, 2, 1, true, true);
        ServerLevel before = (ServerLevel) player.level();
        Runnable end = () -> {
            player.setServerLevel(before);
            end(helper, engine, transport);
        };
        boolean scheduled = false;
        try {
            helper.onEachTick(() -> engine.tick(server));
            BarkSpeaker spot = BarkSpeaker.onScreen(player, .5f, .5f);
            BarkHandle handle = engine.say(spot, line("Wherever you go"));
            player.setServerLevel(nether);
            checkLater(helper, 3, () -> helper.assertTrue(!handle.isDone() && engine.isSpeaking(spot),
                    "the line plays on in the nether, got " + handle.outcome()), end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    /** A screen spot belongs to its player, not to their body: dying and respawning doesn't end its line. */
    @GameTest(maxTicks = 20)
    public void aScreenLineOutlivesItsPlayersDeathAndRespawn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        ServerPlayer player = transport.player(helper, 1, 2, 1, true, true);
        ServerPlayer[] reborn = new ServerPlayer[1];
        Runnable end = () -> {
            if (reborn[0] != null) {
                server.getPlayerList().remove(reborn[0]);
            }
            end(helper, engine, transport);
        };
        boolean scheduled = false;
        try {
            helper.onEachTick(() -> engine.tick(server));
            BarkSpeaker spot = BarkSpeaker.onScreen(player, .5f, .5f);
            BarkHandle handle = engine.say(spot, line("Still here"));
            reborn[0] = server.getPlayerList().respawn(player, false, Entity.RemovalReason.KILLED);
            helper.assertTrue(reborn[0] != player && reborn[0].getUUID().equals(player.getUUID()), "the player is a new body");
            checkLater(helper, 3, () -> helper.assertTrue(!handle.isDone() && engine.isSpeaking(spot),
                    "the line plays on after the respawn, got " + handle.outcome()), end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest(maxTicks = 20)
    public void aScreenLineForAPlayerWhoIsOfflineIsGoneAtOnce(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> end(helper, engine, transport);
        boolean scheduled = false;
        try {
            ServerPlayer player = transport.player(helper, 1, 2, 1, true, true);
            transport.removePlayer(helper, player);
            helper.onEachTick(() -> engine.tick(server));
            BarkSpeaker spot = BarkSpeaker.onScreen(player, .5f, .5f);
            BarkHandle handle = engine.say(spot, line("Hello?"));
            helper.assertTrue(!engine.isSpeaking(spot), "a screen spot of a player who is offline is never seen speaking");
            // An engine that serves no server yet has no player to find: the line is gone before say returns.
            BarkEngine unopened = new BarkEngine(transport, ServerConfig::new);
            assertOutcome(helper, unopened.say(spot, line("Hello?")), BarkOutcome.SPEAKER_GONE, "a screen line said to an engine serving no server");
            checkLater(helper, 2, () -> {
                assertOutcome(helper, handle, BarkOutcome.SPEAKER_GONE, "the offline player's line");
                transport.expect(helper, player, List.of(), "nothing was sent");
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest(maxTicks = 60)
    public void twoLinesFromTheSamePointQueueButDifferentPointsShowTogether(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> end(helper, engine, transport);
        boolean scheduled = false;
        try {
            ServerPlayer reader = transport.player(helper, 2, 2, 4, true, false);
            helper.onEachTick(() -> engine.tick(server));
            Vec3 here = helper.absoluteVec(new Vec3(1, 2, 1));
            engine.say(BarkSpeaker.at(helper.getLevel(), here), Bark.of(Component.literal("One")).duration(5).build());
            // A new Vec3 at the same exact position: the same speaker.
            engine.say(BarkSpeaker.at(helper.getLevel(), new Vec3(here.x, here.y, here.z)), Bark.of(Component.literal("Two")).duration(5).build());
            engine.say(BarkSpeaker.at(helper.getLevel(), helper.absoluteVec(new Vec3(3, 2, 1))), Bark.of(Component.literal("Elsewhere")).duration(5).build());
            long one = transport.sentAt("show One");
            helper.assertTrue(one >= 0 && transport.sentAt("show Elsewhere") == one, "lines at two points start on the same tick");
            helper.assertTrue(transport.sentAt("show Two") == -1, "the second line at the same point waits");
            checkLater(helper, 30, () -> {
                ShowBarkPayload first = transport.shows(reader).getFirst();
                int turn = first.typingTicks() + first.holdTicks();
                long two = transport.sentAt("show Two");
                helper.assertTrue(two - one == turn + BarkTiming.GAP_TICKS,
                        "the second line starts after the first's turn and the gap, " + (turn + BarkTiming.GAP_TICKS) + " ticks, got " + (two - one));
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest
    public void twoSpotsOnOneScreenShowTogether(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        try {
            ServerPlayer player = transport.player(helper, 1, 2, 1, true, true);
            engine.say(BarkSpeaker.onScreen(player, .25f, .25f), line("Left"));
            engine.say(BarkSpeaker.onScreen(player, .75f, .75f), line("Right"));
            engine.say(BarkSpeaker.onScreen(player, .25f, .25f), line("Left again"));
            List<ShowBarkPayload> shows = transport.shows(player);
            helper.assertTrue(shows.size() == 2, "both spots show at once, and the same spot's second line waits, got " + transport.got(player));
            helper.assertTrue(shows.get(0).place().equals(Optional.of(new SpeakerPlace.Screen(.25f, .25f)))
                    && shows.get(1).place().equals(Optional.of(new SpeakerPlace.Screen(.75f, .75f))),
                    "each bubble carries its own spot, got " + shows.get(0).place() + " and " + shows.get(1).place());
            helper.assertTrue(transport.sentAt("show Left") == transport.sentAt("show Right"), "on the same tick");
        } finally {
            end(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest
    public void theEntityShortcutsBehaveAsBefore(GameTestHelper helper) {
        Villager villager = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
        BarkSpeaker speaker = BarkSpeaker.of(villager);
        BarkHandle first = Barks.say(villager, Component.literal("A"));
        helper.assertTrue(Barks.isSpeaking(speaker), "the entity's line is on its speaker's queue");
        Barks.stop(speaker);
        assertOutcome(helper, first, BarkOutcome.CANCELLED, "the entity's line, stopped through its speaker");
        helper.assertTrue(!Barks.isSpeaking(villager), "the villager is not speaking");

        BarkHandle second = Barks.say(speaker, Bark.of(Component.literal("B")));
        List<BarkHandle> rest = Barks.sayAll(villager, List.of(line("C")));
        helper.assertTrue(Barks.isSpeaking(villager), "the speaker's line is the entity's");
        Barks.stop(villager);
        assertOutcome(helper, second, BarkOutcome.CANCELLED, "the speaker's line, stopped through the entity");
        assertOutcome(helper, rest.getFirst(), BarkOutcome.CANCELLED, "the entity's queued line");
        helper.assertTrue(!Barks.isSpeaking(speaker), "the speaker is not speaking");
        helper.succeed();
    }

    @GameTest
    public void eventsAndValuesAreToldTheSpeaker(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = engine(helper, transport);
        String marker = "<value:barks_test:speaker_kind>";
        List<BarkSpeaker> before = new ArrayList<>();
        List<BarkSpeaker> started = new ArrayList<>();
        BarkEvents.Registration beforeSay = BarkEvents.registerBeforeSay((speaker, bark) -> {
            if (bark.text().getString().equals(marker)) {
                before.add(speaker);
            }
            return bark;
        });
        BarkEvents.Registration startedLine = BarkEvents.registerStarted(line -> {
            if (line.bark().text().getString().equals(marker)) {
                started.add(line.speaker());
            }
        });
        try {
            ServerLevel level = helper.getLevel();
            BlockPos pos = stone(helper, new BlockPos(3, 1, 1));
            ServerPlayer vanilla = transport.player(helper, 1, 2, 3, false, false);
            Vec3 v = helper.absoluteVec(new Vec3(1, 2, 1));
            engine.say(BarkSpeaker.at(level, v), line(marker));
            helper.assertTrue(before.equals(List.of(BarkSpeaker.at(level, v))), "BeforeSay sees the point, got " + before);
            helper.assertTrue(started.equals(List.of(BarkSpeaker.at(level, v))), "the started line's speaker is the point, got " + started);
            engine.say(BarkSpeaker.atBlock(level, pos), line(marker));
            transport.expect(helper, vanilla, List.of("chat point", "chat " + Blocks.STONE.getName().getString() + ": block"),
                    "the value source is told each line's speaker");
        } finally {
            beforeSay.unregister();
            startedLine.unregister();
            end(helper, engine, transport);
        }
        helper.succeed();
    }

    @GameTest
    public void theCommandSaysAndStopsAtABlockAndAPoint(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        Vec3 origin = helper.absoluteVec(new Vec3(1.5, 2, 1.5));
        net.minecraft.commands.CommandSourceStack source = server.createCommandSourceStack().withLevel(level).withPosition(origin);
        com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        BlockPos pos = BlockPos.containing(origin.add(0, 1, 0));
        BarkSpeaker block = BarkSpeaker.atBlock(level, pos);
        BarkSpeaker point = BarkSpeaker.at(level, origin);
        List<BarkShape> shapes = new ArrayList<>();
        BarkEvents.Registration beforeSay = BarkEvents.registerBeforeSay((speaker, bark) -> {
            if (bark.text().getString().equals("Hello")) {
                shapes.add(bark.shape());
            }
            return bark;
        });
        try {
            level.setBlock(pos, Blocks.STONE.defaultBlockState(), 3);
            dispatcher.execute("bark sayblock ~ ~1 ~ \"Hello\" {shape:\"shout\",duration:1000}", source);
            helper.assertTrue(shapes.equals(List.of(BarkShape.SHOUT)), "sayblock made a SHOUT line, got " + shapes);
            helper.assertTrue(Barks.isSpeaking(block), "the block is speaking");
            helper.assertTrue(!Barks.isSpeaking(point), "the point is not");
            dispatcher.execute("bark stopblock ~ ~1 ~", source);
            helper.assertTrue(!Barks.isSpeaking(block), "stopblock stopped it");

            dispatcher.execute("bark saypoint ~ ~ ~ \"Hello\" {shape:\"whisper\",duration:1000}", source);
            helper.assertTrue(shapes.equals(List.of(BarkShape.SHOUT, BarkShape.WHISPER)), "saypoint made a WHISPER line, got " + shapes);
            helper.assertTrue(Barks.isSpeaking(point), "the point is speaking");
            dispatcher.execute("bark stoppoint ~ ~ ~", source);
            helper.assertTrue(!Barks.isSpeaking(point), "stoppoint stopped it");

            for (String bad : List.of("bark sayblock ~ ~1 ~ \"Hello\" {nope:1}", "bark saypoint ~ ~ ~ \"Hello\" {nope:1}")) {
                boolean failed = false;
                try {
                    dispatcher.execute(bad, source);
                } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                    failed = true;
                }
                helper.assertTrue(failed, "an unknown option fails: " + bad);
            }
            helper.assertTrue(!Barks.isSpeaking(block) && !Barks.isSpeaking(point), "a failed command speaks nowhere");
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw helper.assertionException("the command failed: " + e.getMessage());
        } finally {
            beforeSay.unregister();
            Barks.stop(block);
            Barks.stop(point);
        }
        helper.succeed();
    }

    @GameTest
    public void theCommandCentresAPointAndRefusesAnUnloadedBlock(GameTestHelper helper) {
        ServerLevel level = helper.getLevel();
        MinecraftServer server = level.getServer();
        net.minecraft.commands.CommandSourceStack source = server.createCommandSourceStack().withLevel(level)
                .withPosition(helper.absoluteVec(new Vec3(1.5, 2, 1.5)));
        com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack> dispatcher = server.getCommands().getDispatcher();
        BlockPos base = helper.absolutePos(new BlockPos(1, 2, 1));
        BarkSpeaker centred = BarkSpeaker.at(level, new Vec3(base.getX() + 0.5, base.getY(), base.getZ() + 0.5));
        BarkSpeaker corner = BarkSpeaker.at(level, new Vec3(base.getX(), base.getY(), base.getZ()));
        BarkSpeaker unloaded = BarkSpeaker.atBlock(level, new BlockPos(100000, 64, 100000));
        List<BarkSpeaker> said = new ArrayList<>();
        BarkEvents.Registration beforeSay = BarkEvents.registerBeforeSay((speaker, bark) -> {
            said.add(speaker);
            return bark;
        });
        try {
            String at = base.getX() + " " + base.getY() + " " + base.getZ();
            dispatcher.execute("bark saypoint " + at + " \"Hello\" {duration:1000}", source);
            helper.assertTrue(Barks.isSpeaking(centred) && !Barks.isSpeaking(corner), "whole numbers land at the block's middle, as /summon does");
            dispatcher.execute("bark stoppoint " + at, source);
            helper.assertTrue(!Barks.isSpeaking(centred), "stoppoint takes the same centred point");

            boolean failed = false;
            try {
                dispatcher.execute("bark sayblock 100000 64 100000 \"Hello\"", source);
            } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
                failed = true;
            }
            helper.assertTrue(failed, "sayblock at an unloaded position fails");
            helper.assertTrue(!said.contains(unloaded) && !Barks.isSpeaking(unloaded), "and says nothing, got " + said);
        } catch (com.mojang.brigadier.exceptions.CommandSyntaxException e) {
            throw helper.assertionException("the command failed: " + e.getMessage());
        } finally {
            beforeSay.unregister();
            Barks.stop(centred);
        }
        helper.succeed();
    }
}
