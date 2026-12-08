package net.slk.barks.test;

import io.netty.buffer.Unpooled;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.ComponentSerialization;
import net.minecraft.network.chat.Style;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.BundleContents;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkShape;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkValue;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.look.ComponentLines;
import net.slk.barks.core.look.FilledValues;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.MarkupContext;
import net.slk.barks.core.markup.ParsedLine;
import net.slk.barks.core.markup.StyledRun;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.Extras;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.ValueField;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.ChatFallback;
import net.slk.barks.core.server.ValueLookup;
import net.slk.barks.core.timing.BarkTiming;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;

/**
 * Game tests of what the server looks up for a reader: {@link ValueLookup}, called directly with mock players, the values'
 * extra field, and the engine sending each reader their own values, on an engine of each test's own.
 */
public class BarksValuesTests {
    private static ServerPlayer reader(GameTestHelper helper, RecordingTransport transport) {
        return transport.player(helper, 1, 1, 1, true, true);
    }

    private static Resolved lookUp(GameTestHelper helper, ValueRef ref, ServerPlayer reader) {
        return lookUp(helper, Set.of(ref), reader).values().get(ref);
    }

    private static ReaderValues lookUp(GameTestHelper helper, Set<ValueRef> refs, ServerPlayer reader) {
        Entity speaker = helper.spawnWithNoFreeWill(EntityTypes.VILLAGER, 2, 1, 2);
        return ValueLookup.lookUp(refs, BarkSpeaker.of(speaker), reader);
    }

    private static Resolved number(long n) {
        return new Resolved.Of(BarkValue.number(n));
    }

    private static void expect(GameTestHelper helper, Resolved got, Resolved want, String what) {
        helper.assertTrue(want.equals(got), what + ": expected " + want + ", got " + got);
    }

    private static void expectText(GameTestHelper helper, Resolved got, String what, java.util.function.Predicate<Component> check) {
        helper.assertTrue(got instanceof Resolved.Of(BarkValue.Text(Component text)) && check.test(text), what + ": got " + got);
    }

    @GameTest
    public void playerIsThePlainName(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            String name = reader.getGameProfile().name();
            expectText(helper, lookUp(helper, new ValueRef.Player(), reader), "the name", t -> t.getString().equals(name));
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void itemsCarriedCountTheInventoryAndArmour(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            reader.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 2));
            reader.getInventory().setItem(20, new ItemStack(Items.DIAMOND, 3));
            reader.setItemSlot(EquipmentSlot.OFFHAND, new ItemStack(Items.DIAMOND, 1));
            reader.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND, 1));
            reader.getEnderChestInventory().setItem(0, new ItemStack(Items.DIAMOND, 5));
            ItemStack bundle = new ItemStack(Items.BUNDLE);
            bundle.set(DataComponents.BUNDLE_CONTENTS, new BundleContents(List.of(new ItemStackTemplate(Items.DIAMOND, 4))));
            reader.getInventory().setItem(1, bundle);
            expect(helper, lookUp(helper, new ValueRef.Count("minecraft:diamond"), reader), number(7), "diamonds carried");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void anUnknownItemIsUnknown(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            expect(helper, lookUp(helper, new ValueRef.Count("minecraft:nope"), reader), new Resolved.Unknown(), "no such item");
            expect(helper, lookUp(helper, new ValueRef.Count("minecraft:air"), reader), new Resolved.Unknown(), "air");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void killsAreMinecraftsStatistic(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            reader.awardStat(Stats.ENTITY_KILLED.get(EntityTypes.ZOMBIE), 3);
            expect(helper, lookUp(helper, new ValueRef.Stat("minecraft:killed", "minecraft:zombie"), reader), number(3), "zombie kills");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void distanceIsInBlocksAndTimeInSeconds(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            reader.getStats().setValue(reader, Stats.CUSTOM.get(Stats.WALK_ONE_CM), 12345);
            reader.getStats().setValue(reader, Stats.CUSTOM.get(Stats.PLAY_TIME), 1234);
            expect(helper, lookUp(helper, new ValueRef.Stat("minecraft:custom", "minecraft:walk_one_cm"), reader), number(123), "walked");
            expect(helper, lookUp(helper, new ValueRef.Stat("minecraft:custom", "minecraft:play_time"), reader), new Resolved.Seconds(61), "played");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void damageIsInWholePointsNotTenths(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            // Minecraft stores damage in tenths of a point, as its statistics screen's "12.5" shows.
            reader.getStats().setValue(reader, Stats.CUSTOM.get(Stats.DAMAGE_DEALT), 125);
            expect(helper, lookUp(helper, new ValueRef.Stat("minecraft:custom", "minecraft:damage_dealt"), reader), number(12), "damage dealt");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void anUnknownStatisticIsUnknown(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            expect(helper, lookUp(helper, new ValueRef.Stat("minecraft:nope", "minecraft:zombie"), reader), new Resolved.Unknown(), "no such type");
            expect(helper, lookUp(helper, new ValueRef.Stat("minecraft:killed", "minecraft:nope"), reader), new Resolved.Unknown(), "no such stat");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void scoresReadTheObjective(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        MinecraftServer server = helper.getLevel().getServer();
        Objective objective = server.getScoreboard().addObjective("quest.stage", ObjectiveCriteria.DUMMY, Component.literal("Stage"),
                ObjectiveCriteria.RenderType.INTEGER, false, null);
        try {
            ServerPlayer first = reader(helper, transport);
            // Mock players all share one profile name, and the scoreboard goes by name, so "a reader with no score" is the
            // same reader before it is given one.
            expect(helper, lookUp(helper, new ValueRef.Score("quest.stage"), first), number(0), "no score yet");
            server.getScoreboard().getOrCreatePlayerScore(first, objective).set(4);
            expect(helper, lookUp(helper, new ValueRef.Score("quest.stage"), first), number(4), "a score");
            expect(helper, lookUp(helper, new ValueRef.Score("quest.none"), first), new Resolved.Unknown(), "no such objective");
        } finally {
            server.getScoreboard().removeObjective(objective);
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void levelIsTheExperienceLevel(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            reader.experienceLevel = 12;
            expect(helper, lookUp(helper, new ValueRef.Level(), reader), number(12), "level");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void advancementsAreDoneOrNot(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            ValueRef root = new ValueRef.Advancement("minecraft:story/root");
            expect(helper, lookUp(helper, root, reader), new Resolved.Of(BarkValue.done(false)), "before");
            AdvancementHolder holder = helper.getLevel().getServer().getAdvancements().get(Identifier.parse("minecraft:story/root"));
            helper.assertTrue(holder != null, "the story root advancement exists");
            for (String criterion : holder.value().criteria().keySet()) {
                reader.getAdvancements().award(holder, criterion);
            }
            expect(helper, lookUp(helper, root, reader), new Resolved.Of(BarkValue.done(true)), "after");
            expect(helper, lookUp(helper, new ValueRef.Advancement("minecraft:nope/none"), reader), new Resolved.Unknown(), "no such advancement");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aTitleIsTheAdvancementsOwn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            expectText(helper, lookUp(helper, new ValueRef.Title("minecraft:story/enter_the_nether"), reader), "the title",
                    t -> t.getContents() instanceof TranslatableContents tc && tc.getKey().equals("advancements.story.enter_the_nether.title"));
            expect(helper, lookUp(helper, new ValueRef.Title("minecraft:recipes/misc/charcoal"), reader), new Resolved.Unknown(), "a recipe has no title");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aModValueIsAskedForEachReader(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer one = reader(helper, transport);
            ServerPlayer two = reader(helper, transport);
            one.experienceLevel = 1;
            two.experienceLevel = 2;
            ValueRef ref = new ValueRef.Mod("barks_test:reader_level");
            expect(helper, lookUp(helper, ref, one), number(1), "first reader");
            expect(helper, lookUp(helper, ref, two), number(2), "second reader");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aSourceIsAskedOncePerReaderPerLine(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            int before = BarksTestContent.ASKED.get();
            lookUp(helper, Set.of(new ValueRef.Mod("barks_test:asked")), reader);
            helper.assertTrue(BarksTestContent.ASKED.get() == before + 1, "asked once, got " + (BarksTestContent.ASKED.get() - before));
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aFailingSourceIsMissing(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            expect(helper, lookUp(helper, new ValueRef.Mod("barks_test:throws"), reader), new Resolved.Missing(), "a throwing source");
            expect(helper, lookUp(helper, new ValueRef.Mod("barks_test:throws"), reader), new Resolved.Missing(), "the next call still returns");
            expect(helper, lookUp(helper, new ValueRef.Mod("barks_test:nothing"), reader), new Resolved.Missing(), "a source giving null");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void anUnregisteredValueIsUnknown(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            expect(helper, lookUp(helper, new ValueRef.Mod("barks_test:none"), reader), new Resolved.Unknown(), "no such value");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aSourcesTextThatCannotBeEncodedIsMissing(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            expect(helper, lookUp(helper, new ValueRef.Mod("barks_test:unencodable"), reader), new Resolved.Missing(),
                    "a text with a Duration argument, which can't be sent");
            expect(helper, lookUp(helper, new ValueRef.Mod("barks_test:unencodable"), reader), new Resolved.Missing(),
                    "the next call still returns");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aLongTextValueIsCut(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            expectText(helper, lookUp(helper, new ValueRef.Mod("barks_test:long"), reader), "a long text", t -> t.getString().length() == 256);
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /**
     * A markup value is checked and cut as a text value is: one that can't be sent to a player is missing, and one longer than
     * 256 characters, its tags counted, is cut to its first 256 and is still markup. A cut that lands inside a tag leaves its
     * first part, which shows as letters, and the span the tag would have closed still ends with the value.
     */
    @GameTest
    public void aMarkupValueIsCheckedAndCutAsATextValueIs(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            expect(helper, lookUp(helper, new ValueRef.Mod("barks_test:unencodable_markup"), reader), new Resolved.Missing(),
                    "a markup with a Duration argument, which can't be sent");
            Resolved cut = lookUp(helper, new ValueRef.Mod("barks_test:long_markup"), reader);
            helper.assertTrue(cut instanceof Resolved.Of(BarkValue.Markup(Component markup))
                            && markup.getString().equals(("<b>" + "a".repeat(300)).substring(0, 256)),
                    "a long markup is cut to its first 256 characters, still markup, got " + cut);
            ValueRef tagCut = new ValueRef.Mod("barks_test:tag_cut_markup");
            Resolved inTag = lookUp(helper, tagCut, reader);
            String kept = "<wave>" + "a".repeat(246) + "</wa";
            helper.assertTrue(inTag.equals(new Resolved.Of(BarkValue.markup(Component.literal(kept)))),
                    "the cut lands inside </wave>, got " + inTag);
            ParsedLine<Style> line = ComponentLines.parse(Component.literal("<value:barks_test:tag_cut_markup>!"),
                    MarkupContext.<Style>plain().withValues(FilledValues.of(new ReaderValues(Map.of(tagCut, inTag)), ComponentLines::runs)));
            helper.assertTrue(line.plainText().equals("a".repeat(246) + "</wa!"), "the tag's first part shows as letters, got "
                    + line.plainText());
            helper.assertTrue(line.unknownTags().isEmpty(), "and is no tag, got " + line.unknownTags());
            helper.assertTrue(line.glyphs().get(line.glyphs().size() - 2).effects().equals(Set.of(BarkMarkup.WAVE)),
                    "the wave goes on to the value's end");
            helper.assertTrue(line.glyphs().getLast().effects().isEmpty(), "and stops there: the line's ! doesn't wave");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /** A markup value holding a tag it can't is still sent, the tag showing as text, and Barks warns once for its name. */
    @GameTest
    public void aMarkupValuesRefusedTagsAreLoggedOnce(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarksDataTests.FileLog log = BarksDataTests.FileLog.attach(helper, 100, "barks_test:refusing_grade");
        try {
            ServerPlayer reader = reader(helper, transport);
            ValueRef refusing = new ValueRef.Mod("barks_test:refusing_grade");
            Resolved first = lookUp(helper, refusing, reader);
            Resolved second = lookUp(helper, refusing, reader);
            Resolved sent = new Resolved.Of(BarkValue.markup(Component.literal(BarksTestContent.REFUSING_GRADE)));
            helper.assertTrue(first.equals(sent) && second.equals(sent), "the value is sent as it is, got " + first + " and " + second);
            helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains("<pause>"),
                    "one warning, naming the tag, got " + log.lines);
        } finally {
            log.detach();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void onlyTheFirst64RefsAndShortKeysAreLookedUp(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        try {
            ServerPlayer reader = reader(helper, transport);
            Set<ValueRef> refs = new LinkedHashSet<>();
            for (int i = 0; i < 70; i++) {
                refs.add(new ValueRef.Score("s" + i));
            }
            ValueRef tooLong = new ValueRef.Score("x".repeat(300));
            refs.add(tooLong);
            ReaderValues values = lookUp(helper, refs, reader);
            helper.assertTrue(values.values().size() == ValueLookup.MAX_VALUES, "64 looked up, got " + values.values().size());
            helper.assertTrue(values.values().containsKey(new ValueRef.Score("s63")) && !values.values().containsKey(new ValueRef.Score("s64")),
                    "the first 64 in the line's order");
            Set<ValueRef> alone = Set.of(tooLong);
            helper.assertTrue(lookUp(helper, alone, reader).values().isEmpty(), "a key over 256 characters is left out");
        } finally {
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    private static RegistryFriendlyByteBuf buffer(GameTestHelper helper) {
        return new RegistryFriendlyByteBuf(Unpooled.buffer(), helper.getLevel().registryAccess());
    }

    private static ShowBarkPayload payload(ReaderValues values) {
        return new ShowBarkPayload(12, 3, Component.literal("Halt!"), BarkShape.SHOUT,
                Identifier.fromNamespaceAndPath("barks", "angry"), Optional.empty(), 10, 20, 60, 64.0f, OptionalInt.empty(), true,
                Component.literal("Guard"), values, Optional.empty(), Optional.empty(), Optional.empty());
    }

    private static ReaderValues sample() {
        Map<ValueRef, Resolved> map = new LinkedHashMap<>();
        map.put(new ValueRef.Mod("a:text"), new Resolved.Of(BarkValue.text(Component.translatable("x.y"))));
        map.put(new ValueRef.Mod("a:number"), new Resolved.Of(BarkValue.number(-7)));
        map.put(new ValueRef.Score("time"), new Resolved.Seconds(272));
        map.put(new ValueRef.Mod("a:countdown"), new Resolved.Of(BarkValue.countdown(Duration.ofMillis(50L * 5440))));
        map.put(new ValueRef.Mod("a:progress"), new Resolved.Of(BarkValue.progress(2, 5)));
        map.put(new ValueRef.Mod("a:done"), new Resolved.Of(BarkValue.done(true)));
        map.put(new ValueRef.Mod("a:missing"), new Resolved.Missing());
        map.put(new ValueRef.Mod("a:unknown"), new Resolved.Unknown());
        map.put(new ValueRef.Mod("a:markup"), new Resolved.Of(BarkValue.markup(Component.translatable("x.z"))));
        return new ReaderValues(map);
    }

    @GameTest
    public void everyKindRoundTrips(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        ReaderValues sent = sample();
        helper.assertTrue(sent.values().size() == 9, "the sample holds one of each kind");
        ValueField.write(buf, sent);
        ReaderValues got = ValueField.read(buf);
        helper.assertTrue(got.equals(sent), "decoded values equal the sent ones, got " + got);
        helper.assertTrue(new ArrayList<>(got.values().keySet()).equals(new ArrayList<>(sent.values().keySet())), "order is kept");
        helper.assertTrue(!buf.isReadable(), "the field was consumed");
        helper.succeed();
    }

    /**
     * Writing a value never throws: it runs on the network thread as the packet goes out, where a throw would disconnect the
     * player. A text that can't be encoded, such as a translation with a Duration argument, is written as missing instead.
     */
    @GameTest
    public void aTextValueThatCannotBeEncodedIsWrittenAsMissing(GameTestHelper helper) {
        ValueRef bad = new ValueRef.Mod("a:bad");
        ValueRef good = new ValueRef.Mod("a:good");
        Map<ValueRef, Resolved> map = new LinkedHashMap<>();
        map.put(bad, new Resolved.Of(BarkValue.text(Component.translatable("x.y", Duration.ofSeconds(1)))));
        map.put(good, number(5));
        ReaderValues sent = new ReaderValues(map);
        RegistryFriendlyByteBuf buf = buffer(helper);
        ValueField.write(buf, sent);
        ReaderValues got = ValueField.read(buf);
        expect(helper, got.values().get(bad), new Resolved.Missing(), "the text that can't be encoded");
        expect(helper, got.values().get(good), number(5), "the number after it");
        helper.assertTrue(!buf.isReadable(), "the field was consumed");
        RegistryFriendlyByteBuf payload = buffer(helper);
        ShowBarkPayload.STREAM_CODEC.encode(payload, payload(sent));
        helper.assertTrue(ShowBarkPayload.STREAM_CODEC.decode(payload).values().values().get(good).equals(number(5)),
                "a payload holding it encodes, and its other values arrive");
        helper.succeed();
    }

    @GameTest
    public void aValueKindThisVersionDoesNotKnowReadsAsMissing(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        buf.writeVarInt(2);
        buf.writeUtf("value:a:future", 256);
        buf.writeVarInt(99);
        buf.writeVarInt(3);
        buf.writeBytes(new byte[] {1, 2, 3});
        buf.writeUtf("value:a:number", 256);
        buf.writeVarInt(1);
        RegistryFriendlyByteBuf body = buffer(helper);
        body.writeVarLong(5);
        buf.writeVarInt(body.readableBytes());
        buf.writeBytes(body);
        ReaderValues got = ValueField.read(buf);
        helper.assertTrue(got.equals(new ReaderValues(Map.of(new ValueRef.Mod("a:number"), new Resolved.Of(BarkValue.number(5))))),
                "only the known number is read, got " + got);
        helper.assertTrue(!got.values().containsKey(new ValueRef.Mod("a:future")), "the skipped ref is not in the map");
        helper.succeed();
    }

    @GameTest
    public void aKeyThisVersionCannotReadIsSkipped(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        buf.writeVarInt(1);
        buf.writeUtf("future:thing", 256);
        buf.writeVarInt(1);
        buf.writeVarInt(1);
        buf.writeVarLong(5);
        helper.assertTrue(ValueField.read(buf).values().isEmpty(), "a key that can't be read is skipped");
        helper.succeed();
    }

    @GameTest
    public void valuesTravelInExtraField1(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        ShowBarkPayload sent = payload(sample());
        ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
        helper.assertTrue(ShowBarkPayload.STREAM_CODEC.decode(buf).equals(sent), "a payload with values round-trips");
        helper.assertTrue(!buf.isReadable(), "everything was consumed");
        ShowBarkPayload.STREAM_CODEC.encode(buf, sent);
        helper.assertTrue(ShowBarkPayload.STREAM_CODEC.decode(buf).values().equals(sent.values()), "the values come back from field 1");
        helper.succeed();
    }

    /** Pins the field number on the wire: a later Barks reads the values from field 1, so it can never move. */
    @GameTest
    public void theValuesAreExtraFieldNumber1(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        ShowBarkPayload.STREAM_CODEC.encode(buf, payload(sample()));
        // Past the fixed fields, read as ShowBarkPayload reads them.
        buf.readVarInt();
        buf.readVarInt();
        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
        buf.readVarInt();
        Identifier.STREAM_CODEC.decode(buf);
        if (buf.readBoolean()) {
            Identifier.STREAM_CODEC.decode(buf);
        }
        buf.readVarInt();
        buf.readVarInt();
        buf.readVarInt();
        buf.readFloat();
        if (buf.readBoolean()) {
            buf.readInt();
        }
        buf.readBoolean();
        ComponentSerialization.TRUSTED_STREAM_CODEC.decode(buf);
        List<Integer> fields = new ArrayList<>();
        ReaderValues[] got = {ReaderValues.EMPTY};
        Extras.read(buf, (field, body) -> {
            fields.add(field);
            if (field == 1) {
                got[0] = ValueField.read(new RegistryFriendlyByteBuf(body, buf.registries(), buf.ids()));
            }
        });
        helper.assertTrue(fields.equals(List.of(1)), "the payload has one extra field, number 1, got " + fields);
        helper.assertTrue(got[0].equals(sample()), "field 1 holds the values, got " + got[0]);
        helper.succeed();
    }

    @GameTest
    public void aPayloadWithoutValuesEndsAfterItsFixedFields(GameTestHelper helper) {
        RegistryFriendlyByteBuf bare = buffer(helper);
        ShowBarkPayload.STREAM_CODEC.encode(bare, payload(ReaderValues.EMPTY));
        RegistryFriendlyByteBuf full = buffer(helper);
        ShowBarkPayload.STREAM_CODEC.encode(full, payload(sample()));
        byte[] a = new byte[bare.readableBytes()];
        bare.getBytes(bare.readerIndex(), a);
        byte[] b = new byte[full.readableBytes()];
        full.getBytes(full.readerIndex(), b);
        helper.assertTrue(b.length > a.length, "the payload with values is longer");
        helper.assertTrue(Arrays.equals(a, Arrays.copyOf(b, a.length)), "its bytes start with the bare payload's bytes");
        helper.succeed();
    }

    @GameTest
    public void anOlderReaderSkipsTheValues(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        ValueField.write(buf, sample());
        RegistryFriendlyByteBuf field = buffer(helper);
        Extras.write(field, 1, body -> body.writeBytes(buf));
        int[] seen = {0};
        Extras.read(field, (number, body) -> seen[0] = number);
        helper.assertTrue(seen[0] == 1, "the field was offered once as field 1");
        helper.assertTrue(!field.isReadable(), "a no-op reader consumes the buffer to its end");
        helper.succeed();
    }

    private static void writeNumberEntry(GameTestHelper helper, RegistryFriendlyByteBuf buf, String key, long n) {
        buf.writeUtf(key, 32767);
        buf.writeVarInt(1);
        RegistryFriendlyByteBuf body = buffer(helper);
        body.writeVarLong(n);
        buf.writeVarInt(body.readableBytes());
        buf.writeBytes(body);
    }

    @GameTest
    public void aKeyOverTheLimitIsSkipped(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        buf.writeVarInt(2);
        writeNumberEntry(helper, buf, "value:a:" + "x".repeat(300), 1);
        writeNumberEntry(helper, buf, "value:a:ok", 5);
        ReaderValues got = ValueField.read(buf);
        helper.assertTrue(got.equals(new ReaderValues(Map.of(new ValueRef.Mod("a:ok"), new Resolved.Of(BarkValue.number(5))))),
                "only the valid value reads, got " + got);
        helper.succeed();
    }

    @GameTest
    public void aValueCutShortKeepsTheValuesBeforeIt(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        buf.writeVarInt(3);
        writeNumberEntry(helper, buf, "value:a:ok", 5);
        buf.writeUtf("value:a:cut", 256);
        buf.writeVarInt(1);
        ReaderValues got = ValueField.read(buf);
        helper.assertTrue(got.equals(new ReaderValues(Map.of(new ValueRef.Mod("a:ok"), new Resolved.Of(BarkValue.number(5))))),
                "the first value reads, got " + got);
        helper.succeed();
    }

    @GameTest
    public void aBrokenValuesFieldStillDecodesThePayload(GameTestHelper helper) {
        RegistryFriendlyByteBuf buf = buffer(helper);
        ShowBarkPayload.STREAM_CODEC.encode(buf, payload(ReaderValues.EMPTY));
        Extras.write(buf, 1, body -> {
            body.writeVarInt(5000);
            body.writeBytes(new byte[] {(byte) 0xFF, (byte) 0xFF, (byte) 0xFF, 9, 9, 9});
        });
        ShowBarkPayload got = ShowBarkPayload.STREAM_CODEC.decode(buf);
        helper.assertTrue(got.equals(payload(ReaderValues.EMPTY)) || got.values().isEmpty(), "fixed fields intact, values empty or partial");
        helper.assertTrue(got.entityId() == 12 && got.lineId() == 3 && got.text().getString().equals("Halt!"), "fixed fields intact");
        helper.assertTrue(!buf.isReadable(), "the buffer was consumed");
        helper.succeed();
    }

    // The engine sends each reader their own values, on an engine of the test's own with a RecordingTransport (R15). Another
    // test's mock players may be in range: to this transport they have no Barks, so they get chat lines, and everything is
    // checked per player. The tests that count a source's calls give the line an audience, so those players aren't asked.

    private static Bark.Builder guard(Component text) {
        return Bark.of(text).speakerName(Component.literal("Guard"));
    }

    private static Bark.Builder guard(String text) {
        return guard(Component.literal(text));
    }

    private static ReaderValues levelIs(long level) {
        return new ReaderValues(Map.of(new ValueRef.Level(), number(level)));
    }

    /** The one bubble a player was sent. */
    private static ShowBarkPayload onlyShow(GameTestHelper helper, RecordingTransport transport, ServerPlayer player, String who) {
        List<ShowBarkPayload> shows = transport.shows(player);
        helper.assertTrue(shows.size() == 1, who + " was sent one bubble, got " + shows.size());
        return shows.getFirst();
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

    @GameTest
    public void eachReaderGetsTheirOwnValues(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer three = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer nine = transport.player(helper, 3, 2, 3, true, true);
            three.experienceLevel = 3;
            nine.experienceLevel = 9;
            // Translatable, so each client can translate it: the payload carries the line as said, tags and all.
            Component text = Component.translatableWithFallback("barks_test.your_level", "You are level <level>");
            engine.say(speaker, guard(text).build());
            for (ServerPlayer reader : List.of(three, nine)) {
                ShowBarkPayload show = onlyShow(helper, transport, reader, "level " + reader.experienceLevel + "'s reader");
                helper.assertTrue(show.text().equals(text) && show.text().getString().equals("You are level <level>"),
                        "the payload has the untranslated text, got " + show.text());
            }
            ReaderValues threes = onlyShow(helper, transport, three, "level 3's reader").values();
            ReaderValues nines = onlyShow(helper, transport, nine, "level 9's reader").values();
            helper.assertTrue(threes.equals(levelIs(3)), "level 3's reader is sent their level only, got " + threes);
            helper.assertTrue(nines.equals(levelIs(9)), "level 9's reader is sent their level only, got " + nines);
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 80)
    public void aLineWithoutValuesSendsNoValues(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> {
            engine.clear();
            transport.removePlayers(helper);
        };
        boolean scheduled = false;
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer current = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer older = transport.player(helper, 3, 2, 3, BarksProtocol.SECOND, true);
            ServerPlayer vanilla = transport.player(helper, 4, 2, 3, false, false);
            helper.onEachTick(() -> engine.tick(server));
            // "Hello", as in 0.7.0: typing 3 ticks (5 letters at 40 a second) and the shortest hold, 40, a turn of 43. Translatable,
            // so an older reader's copy is the line as said too, not a filled-in rebuild.
            Component hello = Component.translatableWithFallback("barks_test.plain_hello", "Hello");
            engine.say(speaker, guard(hello).build());
            engine.say(speaker, guard("Next").build());
            for (ServerPlayer reader : List.of(current, older)) {
                String who = "the protocol " + transport.protocol(reader) + " reader";
                ShowBarkPayload show = onlyShow(helper, transport, reader, who);
                helper.assertTrue(show.text().equals(hello), who + " gets the line as said, got " + show.text());
                helper.assertTrue(show.values().equals(ReaderValues.EMPTY), who + " gets no values, got " + show.values());
                helper.assertTrue(show.typingTicks() == 3 && show.holdTicks() == 40,
                        who + " gets 0.7.0's timing, 3 and 40, got " + show.typingTicks() + " and " + show.holdTicks());
            }
            transport.expect(helper, vanilla, List.of("chat Guard: Hello"), "a player without Barks gets the same chat line");
            long started = transport.sentAt("show Hello");
            checkLater(helper, 60, () -> {
                long next = transport.sentAt("show Next");
                helper.assertTrue(next - started == 43 + BarkTiming.GAP_TICKS,
                        "the next line starts after the turn of 43 and the gap, " + (43 + BarkTiming.GAP_TICKS) + " ticks, got "
                                + (next - started));
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest
    public void anOlderReaderGetsTheValuesWrittenIn(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer older = transport.player(helper, 2, 2, 3, BarksProtocol.SECOND, true);
            older.experienceLevel = 3;
            engine.say(speaker, guard("You are level <level>").build());
            ShowBarkPayload show = onlyShow(helper, transport, older, "the protocol 2 reader");
            helper.assertTrue(show.text().getString().equals("You are level 3"),
                    "the value is written into the text, got " + show.text().getString());
            helper.assertTrue(show.values().isEmpty(), "and no values are sent, got " + show.values());
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /**
     * One line reaches a reader on each protocol at once: only the protocol 3 bubble carries values, only the protocol 2
     * bubble has them written in, the chat line has its own player's, and both bubbles share the timing of the longest.
     */
    @GameTest
    public void oneLineReachesEachProtocolInItsOwnForm(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer current = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer older = transport.player(helper, 3, 2, 3, BarksProtocol.SECOND, true);
            ServerPlayer vanilla = transport.player(helper, 4, 2, 3, false, false);
            current.experienceLevel = 3;
            older.experienceLevel = 123456;
            vanilla.experienceLevel = 9;
            engine.say(speaker, guard("You are level <level>").build());

            ShowBarkPayload three = onlyShow(helper, transport, current, "the protocol 3 reader");
            helper.assertTrue(three.text().getString().equals("You are level <level>"), "protocol 3 gets the line as said, got "
                    + three.text().getString());
            helper.assertTrue(three.values().equals(levelIs(3)), "protocol 3 gets its own values, got " + three.values());
            ShowBarkPayload two = onlyShow(helper, transport, older, "the protocol 2 reader");
            helper.assertTrue(two.text().getString().equals("You are level 123456"), "protocol 2 gets its value written in, got "
                    + two.text().getString());
            helper.assertTrue(two.values().isEmpty(), "protocol 2 gets no values, got " + two.values());
            transport.expect(helper, vanilla, List.of("chat Guard: You are level 9"), "the player without Barks gets their own value");

            // The protocol 2 reader's text is the longest, so both bubbles type and hold for it.
            String longest = "You are level 123456";
            int typing = BarkTiming.typingTicks(BarkMarkup.parse(List.of(new StyledRun<>(longest, null)), MarkupContext.plain()),
                    BarkTiming.DEFAULT_TYPING_CPS);
            int hold = BarkTiming.holdTicks(longest.length());
            for (ShowBarkPayload show : List.of(three, two)) {
                helper.assertTrue(show.typingTicks() == typing && show.holdTicks() == hold, "a bubble types " + typing
                        + " and holds " + hold + ", got " + show.typingTicks() + " and " + show.holdTicks());
            }
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /**
     * One line with a markup value reaches each protocol in its own form: protocol 8 is sent the markup value, to read as tags;
     * protocol 7 a text value of its words, written as kind 0; protocol 2 its words written into the line; and a player without
     * Barks the chat line its tags make. Every bubble is timed by the words, as the tags are no letters.
     */
    @GameTest
    public void aMarkupValueReachesEachProtocolInItsOwnForm(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer current = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer seven = transport.player(helper, 3, 2, 3, BarksProtocol.SEVENTH, true);
            ServerPlayer two = transport.player(helper, 4, 2, 3, BarksProtocol.SECOND, true);
            ServerPlayer vanilla = transport.player(helper, 5, 2, 3, false, false);
            engine.say(speaker, guard("Grade: <b><value:barks_test:grade></b>").build());
            ValueRef grade = new ValueRef.Mod("barks_test:grade");

            ShowBarkPayload eight = onlyShow(helper, transport, current, "the protocol 8 reader");
            Resolved markup = new Resolved.Of(BarkValue.markup(Component.literal(BarksTestContent.GRADE)));
            helper.assertTrue(eight.values().values().get(grade).equals(markup), "protocol 8 gets the markup value, got " + eight.values());
            ShowBarkPayload sevens = onlyShow(helper, transport, seven, "the protocol 7 reader");
            Resolved words = sevens.values().values().get(grade);
            helper.assertTrue(words instanceof Resolved.Of(BarkValue.Text(Component text)) && text.getString().equals("S+"),
                    "protocol 7 gets a text value of the words, got " + words);
            RegistryFriendlyByteBuf buf = buffer(helper);
            ValueField.write(buf, sevens.values());
            buf.readVarInt();
            buf.readUtf();
            helper.assertTrue(buf.readVarInt() == 0, "the protocol 7 reader's value is written as kind 0, text");
            ShowBarkPayload twos = onlyShow(helper, transport, two, "the protocol 2 reader");
            helper.assertTrue(twos.text().getString().equals("Grade: <b>S+</b>"), "protocol 2 gets the words written in, got "
                    + twos.text().getString());
            helper.assertTrue(twos.values().isEmpty(), "protocol 2 gets no values, got " + twos.values());
            List<Component> chats = transport.chats(vanilla);
            Component tags = ChatFallback.line(Component.literal("Guard"), Component.literal("Grade: <b>" + BarksTestContent.GRADE + "</b>"));
            helper.assertTrue(chats.size() == 1 && chats.getFirst().equals(tags), "the chat line is the one the tags make, "
                    + tags + ", got " + chats);

            String shown = "Grade: S+";
            int typing = BarkTiming.typingTicks(BarkMarkup.parse(List.of(new StyledRun<>(shown, null)), MarkupContext.plain()),
                    BarkTiming.DEFAULT_TYPING_CPS);
            int hold = BarkTiming.holdTicks(shown.length());
            for (ShowBarkPayload show : List.of(eight, sevens, twos)) {
                helper.assertTrue(show.typingTicks() == typing && show.holdTicks() == hold, "a bubble types " + typing + " and holds "
                        + hold + ", as \"" + shown + "\" does, got " + show.typingTicks() + " and " + show.holdTicks());
            }
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /**
     * In chat, for a player without Barks, a markup value is written into the line as its tags look there: the line is the very
     * one the same tags in the line would make. A reply in chat is written the same way.
     */
    @GameTest
    public void chatShowsAMarkupValueAsItsTags(GameTestHelper helper) {
        String markup = "<gold>A</gold> and <wave>B";
        ReaderValues values = new ReaderValues(Map.of(new ValueRef.Mod("a:grade"),
                new Resolved.Of(BarkValue.markup(Component.literal(markup)))));
        Component line = ChatFallback.line(Component.literal("Guard"), Component.literal("Grade: <b><value:a:grade></b>!"), values);
        Component tags = ChatFallback.line(Component.literal("Guard"), Component.literal("Grade: <b>" + markup + "</wave></b>!"));
        helper.assertTrue(line.equals(tags), "the chat line is the one the same tags make, " + tags + ", got " + line);
        helper.assertTrue(line.getString().equals("Guard: Grade: A and B!"), "it reads Guard: Grade: A and B!, got " + line.getString());
        Component body = (Component) ((TranslatableContents) line.getContents()).getArgs()[1];
        Style a = body.getSiblings().stream().filter(part -> part.getString().equals("A")).findFirst().orElseThrow().getStyle();
        helper.assertTrue(a.getColor() != null && a.getColor().getValue() == 0xFFAA00 && a.isBold(), "A is gold and bold, got " + a);
        Component replies = ChatFallback.replies(List.of(new ChatFallback.Reply(Component.literal("<value:a:grade>"), values, true)), 1);
        Component reply = replies.getSiblings().getFirst().getSiblings().getFirst();
        Component replyTags = ChatFallback.line(Component.empty(), Component.literal(markup));
        helper.assertTrue(reply.equals(replyTags), "a chat reply is the one the tags make, " + replyTags + ", got " + reply);
        helper.succeed();
    }

    @GameTest
    public void aPlayerWithoutBarksGetsTheirOwnValuesInChat(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer three = transport.player(helper, 2, 2, 3, false, false);
            ServerPlayer nine = transport.player(helper, 3, 2, 3, false, false);
            three.experienceLevel = 3;
            nine.experienceLevel = 9;
            engine.say(speaker, guard("You are level <level>").build());
            transport.expect(helper, three, List.of("chat Guard: You are level 3"), "level 3's chat line");
            transport.expect(helper, nine, List.of("chat Guard: You are level 9"), "level 9's chat line");
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest(maxTicks = 60)
    public void valuesAreWorkedOutWhenTheLineStarts(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> {
            engine.clear();
            transport.removePlayers(helper);
        };
        boolean scheduled = false;
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            reader.experienceLevel = 3;
            helper.onEachTick(() -> engine.tick(server));
            // "Wait for it" types in 6 ticks and holds 5, and the next line starts 5 ticks after: by 16 ticks.
            engine.say(speaker, guard("Wait for it").duration(5).build());
            engine.say(speaker, guard("<level>").build());
            helper.assertTrue(transport.shows(reader).size() == 1, "only the first line has started, got " + transport.shows(reader).size());
            reader.experienceLevel = 7;
            checkLater(helper, 30, () -> {
                List<ShowBarkPayload> shows = transport.shows(reader);
                helper.assertTrue(shows.size() == 2, "both lines have started, got " + shows.size());
                ShowBarkPayload second = shows.get(1);
                helper.assertTrue(second.text().getString().equals("<level>"), "the second line is the level, got " + second.text().getString());
                helper.assertTrue(second.values().equals(levelIs(7)), "the level as the line started, 7, got " + second.values());
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest(maxTicks = 220)
    public void aLongValueStretchesTheLine(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        MinecraftServer server = helper.getLevel().getServer();
        Runnable end = () -> {
            engine.clear();
            transport.removePlayers(helper);
        };
        boolean scheduled = false;
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            Entity unhurried = helper.spawn(EntityTypes.VILLAGER, 3, 2, 1);
            ServerPlayer reader = transport.player(helper, 2, 2, 3, true, true);
            helper.onEachTick(() -> engine.tick(server));
            // The value is 256 letters, cut from 300: 128 ticks of typing at 40 a second. Queued, it timed as one letter, "?".
            int longTyping = BarkTiming.typingTicks(BarkMarkup.parse(List.of(new StyledRun<>("a".repeat(256), null)), MarkupContext.plain()),
                    BarkTiming.DEFAULT_TYPING_CPS);
            engine.say(speaker, guard("<value:barks_test:long>").duration(10).build());
            engine.say(speaker, guard("Next").build());
            ShowBarkPayload show = onlyShow(helper, transport, reader, "the reader");
            helper.assertTrue(show.typingTicks() >= longTyping,
                    "the line types for the reader's 256 letters, " + longTyping + " ticks or more, got " + show.typingTicks());
            helper.assertTrue(show.holdTicks() == 10, "a set duration is the hold, got " + show.holdTicks());
            long started = transport.sentAt("show <value:barks_test:long>");
            // Without a set duration, the hold is that of the longest filled-in line too.
            engine.say(unhurried, guard("<value:barks_test:long>").build());
            List<ShowBarkPayload> shows = transport.shows(reader);
            helper.assertTrue(shows.size() == 2, "the second speaker's line started, got " + shows.size() + " bubbles");
            helper.assertTrue(shows.get(1).holdTicks() == BarkTiming.holdTicks(256),
                    "the hold of 256 letters, " + BarkTiming.holdTicks(256) + ", got " + shows.get(1).holdTicks());
            int turn = show.typingTicks() + 10;
            checkLater(helper, turn + BarkTiming.GAP_TICKS + 20, () -> {
                long next = transport.sentAt("show Next");
                helper.assertTrue(next - started == turn + BarkTiming.GAP_TICKS,
                        "the next line starts after the longer turn and the gap, " + (turn + BarkTiming.GAP_TICKS) + " ticks, got "
                                + (next - started));
            }, end);
            scheduled = true;
        } finally {
            if (!scheduled) {
                end.run();
            }
        }
    }

    @GameTest
    public void aSourceRunsOncePerReaderEvenIfUsedTwice(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer bubble = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer chat = transport.player(helper, 3, 2, 3, false, false);
            int before = BarksTestContent.ASKED.get();
            engine.say(speaker, guard("<value:barks_test:asked> <task:barks_test:asked>")
                    .audience(Set.of(bubble.getUUID(), chat.getUUID())).build());
            int asked = BarksTestContent.ASKED.get() - before;
            helper.assertTrue(asked == 2, "the source is asked once for each of the two readers, got " + asked);
            helper.assertTrue(transport.shows(bubble).size() == 1 && transport.got(chat).size() == 1, "both readers were sent the line");
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    @GameTest
    public void aReaderOutsideTheAudienceIsNeverAsked(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer heard = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer outside = transport.player(helper, 3, 2, 3, true, true);
            int before = BarksTestContent.ASKED.get();
            engine.say(speaker, guard("<value:barks_test:asked>").audience(Set.of(heard.getUUID())).build());
            int asked = BarksTestContent.ASKED.get() - before;
            helper.assertTrue(asked == 1, "the source is asked for the audience's one reader only, got " + asked);
            helper.assertTrue(transport.shows(heard).size() == 1, "the audience's reader was sent the line");
            transport.expect(helper, outside, List.of(), "the reader outside the audience was sent nothing");
        } finally {
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }

    /**
     * A source runs as its line starts, so one that interrupts its own line ends that line before it is shown: the line is
     * sent to no one, the other reader's source isn't asked, and the interrupting line is shown in its place.
     */
    @GameTest
    public void aSourceThatInterruptsItsOwnLineKeepsItFromBeingShown(GameTestHelper helper) {
        RecordingTransport transport = new RecordingTransport();
        BarkEngine engine = new BarkEngine(transport, ServerConfig::new);
        try {
            Entity speaker = helper.spawn(EntityTypes.VILLAGER, 1, 2, 1);
            ServerPlayer one = transport.player(helper, 2, 2, 3, true, true);
            ServerPlayer two = transport.player(helper, 3, 2, 3, true, true);
            Set<UUID> audience = Set.of(one.getUUID(), two.getUUID());
            int[] asked = {0};
            BarksTestContent.HOOK.set((s, r) -> {
                if (s.entity().orElse(null) == speaker) {
                    asked[0]++;
                    engine.say(speaker, guard("Cut in").audience(audience).interrupt().build());
                }
            });
            BarkHandle handle = engine.say(speaker, guard("<value:barks_test:hook>").audience(audience).build());
            helper.assertTrue(handle.outcome().equals(Optional.of(BarkOutcome.INTERRUPTED)), "the line was interrupted, got " + handle.outcome());
            helper.assertTrue(asked[0] == 1, "the source was asked once, for the first reader only, got " + asked[0]);
            transport.expect(helper, one, List.of("show Cut in"), "the first reader was shown only the interrupting line");
            transport.expect(helper, two, List.of("show Cut in"), "the second reader was shown only the interrupting line");
            helper.assertTrue(engine.isSpeaking(speaker), "the interrupting line plays");
        } finally {
            BarksTestContent.HOOK.set(null);
            engine.clear();
            transport.removePlayers(helper);
        }
        helper.succeed();
    }
}
