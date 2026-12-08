package net.slk.barks.test;

import com.google.gson.JsonParser;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.serialization.JsonOps;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.LongConsumer;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.locale.Language;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.clock.WorldClock;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.inventory.MerchantMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkEvents;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkInterruption;
import net.slk.barks.api.BarkMemory;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.api.BarkTrigger;
import net.slk.barks.api.BarkTriggers;
import net.slk.barks.api.StartedLine;
import net.slk.barks.api.Barks;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.BarksDataLoader;
import net.slk.barks.core.data.BarksDataLoader.JavaRegistrations;
import net.slk.barks.core.data.DataFile;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.FileStarts;
import net.slk.barks.core.data.RoleSpec;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.data.TriggerTemplate;
import net.slk.barks.core.memory.Memory;
import net.slk.barks.core.memory.MemoryScope;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.PickResult;
import net.slk.barks.core.timing.WorkTimer;
import net.slk.barks.core.trigger.RightClicks;
import net.slk.barks.core.trigger.RightClicks.Answer;
import net.slk.barks.core.trigger.TriggerIndex;
import net.slk.barks.core.trigger.TriggerRule;
import net.slk.barks.core.trigger.Triggers;
import net.slk.barks.core.trigger.WorldEvents;
import net.slk.barks.test.BarksDataTests.FileLog;
import net.slk.barks.test.BarksMemoryTests.Client;
import net.slk.barks.test.BarksMemoryTests.Room;
import org.apache.logging.log4j.LogManager;
import org.jspecify.annotations.Nullable;
import org.slf4j.LoggerFactory;

/**
 * Game tests of 0.13.0's triggers: what fires as a player right-clicks an NPC, in which order, how {@code once} and
 * {@code wait} are counted, which firings are remembered, the checks {@code finished}, {@code picked} and an inline
 * predicate, and what a trigger that can't start, one that steps aside, which says why in the log, a busy NPC, a line
 * trigger and a player do with the click; and what becomes of the click's usual action: the several interactions of one
 * click, sneaking past, a trigger's conversation holding its NPC against plain clicks while a sneaking click goes on to
 * trading, unless a right-click's trigger says {@code sneak_skips} false, handing off to trading, and the clicks of a
 * player without Barks and of a fake player; and the minute a trigger's conversation or scene waits for a reply, from a
 * file or built in Java, which a time limit of its own, a waiting step with no replies and a command's start don't have.
 * Then coming near an NPC and walking into a place: once on the way in, again only after leaving, per player, one greeting
 * from several NPCs with a shared wait, a mod's condition that throws, by box, biome and dimension, who speaks, a
 * conversation that reads its one NPC, and arriving by joining, respawning or changing dimension, which isn't walking in.
 * Then hurt and death lines, by a player's blow and by anything else; idle chatter, only with someone to hear; night
 * falling and rain, remarked on once for each player; an advancement earned near an NPC; and the cost of it all. Last, a
 * quest's event fired by {@code /bark fire} and {@code BarkTriggers.fire}, through the nearest smith or one named, or
 * through nobody; what {@code /bark triggers} says of a smith's triggers; and that the new commands need an operator. Then
 * triggers registered in Java (see {@link BarksTestContent}): a conversation built for the player and NPC, a function that
 * builds nothing, a file's conversation, checks and once, a check, a function and a place that throw, {@code /bark info}
 * naming one, scenes, starts refused for a busy speaker or player, and a pack's file switching one off. And files for one
 * player ({@code "audience": "player"}), whose starts are private copies: a copy for each player who clicks, the clicks of
 * a copy's player and of others, a copy started through shared banter, a greeting and chatter that end no copy, a greeting
 * that leaves a line waiting for a copy's player, a player's own shared talk that keeps them from a copy, a hurt with and
 * without a player, the triggers that never have a player, and the cost of eight copies with one villager.
 *
 * <p>The clicks are decided as Barks' Fabric glue decides them, with {@link RightClicks#decide}, on Barks' own engine, each
 * {@link #click} as a click of its own. Its triggers are the test pack's (its {@code smith_talk} plays
 * {@code barks_test:smith} with a villager tagged {@code smith}, and its {@code ruins} is a place) and the ones these tests
 * write below, each on a tag or a place of its own (see {@link #useTestTriggers}). Coming near and places are noticed by
 * Barks' own engine as it ticks, a check every {@link #CHECK} ticks for each player, so those tests move their players a
 * check apart. The players and villagers are {@link BarksMemoryTests}' {@link Room}'s; a villager that should trade is given
 * an armorer's trades (see {@link #merchant}).
 */
public class BarksTriggersTests {
    /**
     * The room around a test whose trigger fills a role by searching, in blocks: tests run side by side, so this keeps every
     * other test's tagged villagers beyond the search distance (16), as BarksDataTests does.
     */
    private static final int ROOM = 16;

    private static Identifier test(String path) {
        return Identifier.fromNamespaceAndPath("barks_test", path);
    }

    /** The triggers these tests add to the test pack's, as their files would say them, by id. */
    private static final Map<Identifier, String> FILES = files();

    private static Map<Identifier, String> files() {
        Map<Identifier, String> files = new LinkedHashMap<>();
        // Priority: the low one sorts first by its checks and its id, so only its priority puts the high one before it.
        files.put(test("prio_a_low"), """
                {"who": {"tag": "trig_prio"}, "checks": [{"met": false}, {"not": {"holding": "minecraft:barrier"}}],
                 "lines": [{"text": "Low."}]}""");
        files.put(test("prio_b_high"), """
                {"who": {"tag": "trig_prio"}, "priority": 1, "checks": [{"mark": "barks_test:prio_mark", "shared": true}],
                 "lines": [{"text": "High."}]}""");
        // Specificity, then the number of checks, then the id: in the first two pairs, the one first by id loses.
        files.put(test("spec_a_tag"), """
                {"who": {"tag": "trig_spec"}, "lines": [{"text": "Tag alone."}]}""");
        files.put(test("spec_b_both"), """
                {"who": {"tag": "trig_spec", "type": "minecraft:villager"}, "lines": [{"text": "Tag and type."}]}""");
        files.put(test("checks_a_one"), """
                {"who": {"tag": "trig_checks"}, "checks": [{"met": false}], "lines": [{"text": "One check."}]}""");
        files.put(test("checks_b_two"), """
                {"who": {"tag": "trig_checks"}, "checks": [{"met": false}, {"not": {"holding": "minecraft:barrier"}}],
                 "lines": [{"text": "Two checks."}]}""");
        files.put(test("order_x"), """
                {"who": {"tag": "trig_order"}, "lines": [{"text": "X."}]}""");
        files.put(test("order_y"), """
                {"who": {"tag": "trig_order"}, "lines": [{"text": "Y."}]}""");
        // Once, per NPC and shared.
        files.put(test("once_each"), """
                {"who": {"tag": "trig_once"}, "once": true, "lines": [{"text": "Only once."}]}""");
        files.put(test("once_shared"), """
                {"who": {"tag": "trig_once_shared"}, "once": true, "shared": true, "lines": [{"text": "Once for all of us."}]}""");
        files.put(test("wait_a_while"), """
                {"who": {"tag": "trig_wait"}, "wait": "10s", "lines": [{"text": "Not again so soon.", "duration": 20}]}""");
        // The dojo's student is a villager tagged dojo_student, which no test puts within 16 blocks of this one's player.
        files.put(test("lonely_sensei"), """
                {"who": {"tag": "trig_lonely"}, "conversation": "barks_test:dojo", "role": "sensei", "once": true}""");
        // A trigger that steps aside, saying why in the log: its check doesn't hold until its player has the mark, and once it
        // has fired, its wait hasn't passed.
        files.put(test("says_why"), """
                {"who": {"tag": "trig_says_why"}, "wait": "10s", "checks": [{"mark": "barks_test:says_why_mark", "shared": true}],
                 "lines": [{"text": "There you are."}]}""");
        files.put(test("forge_line"), """
                {"who": {"tag": "trig_line"}, "lines": [{"text": "Mind the forge.", "duration": 100}]}""");
        // A trigger that may fire, none of whose lines' checks hold: it steps aside, saying so in the log.
        files.put(test("no_line"), """
                {"who": {"tag": "trig_no_line"}, "lines": [{"text": "You bear the mark.",
                 "checks": [{"mark": "barks_test:no_line_mark", "shared": true}]}]}""");
        files.put(test("player_tag"), """
                {"who": {"tag": "trig_player"}, "lines": [{"text": "I'm no NPC."}]}""");
        // The click's usual action: sneaking past, and handing off.
        files.put(test("no_sneaking_past"), """
                {"who": {"tag": "trig_sneak"}, "sneak_skips": false, "lines": [{"text": "Not so fast."}]}""");
        // A conversation that holds its NPC against sneaking clicks too; and one that a player coming near starts, whose
        // trigger has sneak_skips fixed at true, as every kind of trigger but right_click has.
        files.put(test("held_no_sneaking"), """
                {"who": {"tag": "trig_held"}, "sneak_skips": false, "conversation": "barks_test:smith", "role": "smith"}""");
        files.put(test("held_by_approach"), """
                {"on": "near", "who": {"tag": "trig_near"}, "conversation": "barks_test:smith", "role": "smith"}""");
        files.put(test("welcome_line"), """
                {"who": {"tag": "trig_handoff_line"}, "hand_off": true, "lines": [{"text": "Welcome!"}]}""");
        files.put(test("talk_then_trade"), """
                {"who": {"tag": "trig_handoff_talk"}, "conversation": "barks_test:smith", "role": "smith", "hand_off": true}""");
        // The minute a trigger's start waits for a reply: a conversation whose moment has replies and no time limit, which
        // would hand off, and a scene whose second waiting step has replies and no timeout.
        files.put(test("unanswered_talk"), """
                {"who": {"tag": "trig_unanswered"}, "conversation": "barks_test:unanswered", "role": "asker", "hand_off": true}""");
        files.put(test("two_questions"), """
                {"who": {"tag": "trig_two_questions"}, "scene": "barks_test:two_questions", "role": "asker"}""");
        // Coming near.
        files.put(test("greeter"), """
                {"on": "near", "who": {"tag": "greeter"}, "distance": 5, "lines": [{"text": "Well met."}]}""");
        files.put(test("near_again"), """
                {"on": "near", "who": {"tag": "trig_near_again"}, "distance": 5, "lines": [{"text": "Hello again."}]}""");
        files.put(test("near_talk"), """
                {"on": "near", "who": {"tag": "trig_near_talk"}, "conversation": "barks_test:smith", "role": "smith"}""");
        files.put(test("near_watched"), """
                {"on": "near", "who": {"tag": "trig_near_watched"}, "lines": [{"text": "I see you."}]}""");
        // Places. Tests run side by side wherever the test server puts them, so each place is a band of height of its own,
        // high above every test's floor, at any x and z: the test pack's ruins is y 100 to 110.
        files.put(test("ruins_once"), """
                {"on": "place", "place": {"position": {"y": {"min": 120, "max": 130}}}, "speaker": {"screen": [0.5, 0.2]},
                 "once": true, "lines": [{"text": "Only the first time."}]}""");
        files.put(test("ruins_thoughts"), """
                {"on": "place", "place": {"position": {"y": {"min": 140, "max": 150}}}, "speaker": "player",
                 "lines": [{"text": "I've been here before."}]}""");
        files.put(test("ruins_guide"), """
                {"on": "place", "place": {"position": {"y": {"min": 160, "max": 170}}}, "who": {"tag": "trig_place_guide"},
                 "wait": "10s", "lines": [{"text": "Watch your step."}]}""");
        files.put(test("in_desert"), """
                {"on": "place", "place": {"position": {"y": {"min": 180, "max": 190}}, "biomes": "minecraft:desert",
                 "dimension": "minecraft:overworld"}, "speaker": "player", "lines": [{"text": "Sand as far as I can see."}]}""");
        files.put(test("in_plains"), """
                {"on": "place", "place": {"position": {"y": {"min": 200, "max": 210}}, "biomes": "minecraft:plains"},
                 "speaker": "player", "lines": [{"text": "Grass as far as I can see."}]}""");
        files.put(test("in_the_nether"), """
                {"on": "place", "place": {"position": {"y": {"min": 220, "max": 230}}, "dimension": "minecraft:the_nether"},
                 "speaker": "player", "lines": [{"text": "It's hot down here."}]}""");
        files.put(test("smithy"), """
                {"on": "place", "place": {"position": {"y": {"min": 240, "max": 250}}}, "conversation": "barks_test:smith"}""");
        // Hurt and death, beside the test pack's guard_hurt.
        files.put(test("hurt_checked"), """
                {"on": "hurt", "who": {"tag": "trig_hurt_checked"}, "checks": [{"met": false}], "lines": [{"text": "Was that you?"}]}""");
        files.put(test("hurt_wait"), """
                {"on": "hurt", "who": {"tag": "trig_hurt_wait"}, "wait": "10s", "lines": [{"text": "Not again!", "duration": 20}]}""");
        files.put(test("hurt_once"), """
                {"on": "hurt", "who": {"tag": "trig_hurt_once"}, "once": true, "lines": [{"text": "Just the once.", "duration": 20}]}""");
        files.put(test("last_words"), """
                {"on": "death", "who": {"tag": "trig_death"}, "lines": [{"text": "Avenge me..."}]}""");
        // The world's events, and an advancement.
        files.put(test("nightfall_remark"), """
                {"on": "nightfall", "who": {"tag": "trig_nightfall"}, "lines": [{"text": "Getting dark."}]}""");
        files.put(test("rain_remark"), """
                {"on": "rain_starts", "who": {"tag": "trig_rain"}, "lines": [{"text": "Here comes the rain."}]}""");
        files.put(test("dry_remark"), """
                {"on": "rain_stops", "who": {"tag": "trig_rain"}, "lines": [{"text": "It's stopped."}]}""");
        files.put(test("stone_age"), """
                {"on": "advancement", "advancement": "minecraft:story/mine_stone", "who": {"tag": "trig_advancement"},
                 "conversation": "barks_test:smith", "role": "smith", "wait": "10s"}""");
        // A once, which /bark triggers explains; its priority puts it before the smith's own talk.
        files.put(test("explain_once"), """
                {"who": {"tag": "trig_explain"}, "priority": 1, "once": true, "lines": [{"text": "Just this once."}]}""");
        // Events: two on one event, the first by priority with a check that fails; and lines with no who, said by the NPC
        // named or by a speaker.
        files.put(test("step_aside_high"), """
                {"on": "event", "event": "barks_test:step_aside", "who": {"tag": "trig_event_step"}, "priority": 1,
                 "checks": [{"mark": "barks_test:never", "shared": true}], "lines": [{"text": "High."}]}""");
        files.put(test("step_aside_low"), """
                {"on": "event", "event": "barks_test:step_aside", "who": {"tag": "trig_event_step"}, "lines": [{"text": "Low."}]}""");
        files.put(test("said_by_the_npc"), """
                {"on": "event", "event": "barks_test:said_by_the_npc", "lines": [{"text": "I heard."}]}""");
        files.put(test("said_by_the_player"), """
                {"on": "event", "event": "barks_test:said_by_the_player", "speaker": "player", "lines": [{"text": "Note to self."}]}""");
        // A mod's condition that fails to link, checked as a player comes near, before a trigger that works.
        files.put(test("near_linkage"), """
                {"on": "near", "who": {"tag": "trig_near_linkage"}, "priority": 1, "checks": [{"condition": "barks_test:missing_mod"}],
                 "lines": [{"text": "Never said."}]}""");
        files.put(test("near_steady"), """
                {"on": "near", "who": {"tag": "trig_near_linkage"}, "lines": [{"text": "Still here."}]}""");
        // One greeting from a market of greeters, not a chorus: shared, with a wait.
        files.put(test("market_greeting"), """
                {"on": "near", "who": {"tag": "trig_near_market"}, "shared": true, "wait": "30s",
                 "lines": [{"text": "Welcome to the market."}]}""");
        // The memory checks a trigger can make, each before the smith's own talk: a conversation finished, a reply picked, and
        // an inline predicate.
        files.put(test("smith_finished"), """
                {"who": {"tag": "trig_finished"}, "priority": 1, "checks": [{"finished": "barks_test:smith"}],
                 "lines": [{"text": "You saw it through last time."}]}""");
        files.put(test("smith_picked"), """
                {"who": {"tag": "trig_picked"}, "priority": 1,
                 "checks": [{"picked": {"conversation": "barks_test:smith", "moment": "offer", "reply": "help"}}],
                 "lines": [{"text": "Thanks again for the help."}]}""");
        files.put(test("tagged_ready"), """
                {"who": {"tag": "trig_predicate"}, "checks": [{"predicate": {"type": "minecraft:entity_properties", "entity": "this",
                 "predicate": {"minecraft:entity_tags": {"all_of": ["trig_predicate_ready"]}}}}], "lines": [{"text": "Ready when you are."}]}""");
        // Per-player starts: the test pack's private_offer is "audience": "player", so each player who clicks gets a private
        // copy; one merchant's trigger keeps sneaking clicks too.
        files.put(test("private_merchant"), """
                {"who": {"tag": "trig_private_merchant"}, "conversation": "barks_test:private_offer", "role": "merchant"}""");
        files.put(test("private_held"), """
                {"who": {"tag": "trig_private_held"}, "sneak_skips": false, "conversation": "barks_test:private_offer", "role": "merchant"}""");
        // A merchant whose first click starts a shared talk, and whose next player gets a private word.
        files.put(test("own_shared_talk"), """
                {"who": {"tag": "trig_own_shared"}, "priority": 1, "conversation": "barks_test:smith", "role": "smith"}""");
        files.put(test("own_shared_private"), """
                {"who": {"tag": "trig_own_shared"}, "conversation": "barks_test:private_offer", "role": "merchant"}""");
        // A crier whose banter anyone coming near starts, shared, and who has a private word for a player holding an emerald;
        // its shared talk is tried after that, with fewer checks.
        files.put(test("crier_banter"), """
                {"on": "near", "who": {"tag": "trig_crier"}, "scene": "barks_test:long_banter", "role": "crier"}""");
        files.put(test("crier_private"), """
                {"who": {"tag": "trig_crier"}, "checks": [{"holding": "minecraft:emerald"}], "conversation": "barks_test:private_offer",
                 "role": "merchant"}""");
        files.put(test("crier_talk"), """
                {"who": {"tag": "trig_crier"}, "conversation": "barks_test:smith", "role": "smith"}""");
        // A merchant who greets everyone coming near, and has a private word for each player who clicks.
        files.put(test("copy_greeting"), """
                {"on": "near", "who": {"tag": "trig_copy_greeter"}, "lines": [{"text": "Well met, friend."}]}""");
        files.put(test("copy_greeter_click"), """
                {"who": {"tag": "trig_copy_greeter"}, "conversation": "barks_test:private_offer", "role": "merchant"}""");
        // A villager who, hurt, has a private word with whoever hit it: the test pack's private_word is "audience": "player".
        files.put(test("hurt_private"), """
                {"on": "hurt", "who": {"tag": "trig_hurt_private"}, "scene": "barks_test:private_word", "role": "speaker"}""");
        // Two idle triggers on one villager, for chatter that would pile up while it waits for a private player; and one that
        // fires once a minute, for chatter that waits until someone else comes near.
        files.put(test("pile_one"), """
                {"on": "idle", "who": {"tag": "trig_pile"}, "every": "1s", "lines": [{"text": "Pile one."}]}""");
        files.put(test("pile_two"), """
                {"on": "idle", "who": {"tag": "trig_pile"}, "every": "1s", "lines": [{"text": "Pile two."}]}""");
        // A host whose right_click scene gives it no line, so only the trigger's hold holds it; one host that has a line for
        // a click too, and one whose Java trigger builds a private copy or a shared talk (see BarksTestContent).
        files.put(test("silent_host_scene"), """
                {"who": {"tag": "trig_silent_host"}, "priority": 1, "scene": "barks_test:silent_host", "role": "host"}""");
        files.put(test("silent_host_line"), """
                {"who": {"tag": "trig_silent_host"}, "lines": [{"text": "Not now, friend."}]}""");
        files.put(test("either_host_scene"), """
                {"who": {"tag": "trig_either_host"}, "priority": 1, "scene": "barks_test:silent_host", "role": "host"}""");
        files.put(test("pile_once"), """
                {"on": "idle", "who": {"tag": "trig_pile_once"}, "every": "1s", "wait": "60s", "lines": [{"text": "Pile once."}]}""");
        // A click on another NPC switches conversations: a sensei whose click starts the dojo, which needs a student near; a
        // villager whose talk's check never holds; and a sensei of its own, used once, for a dojo with no student near, which
        // is refused.
        files.put(test("switch_dojo"), """
                {"who": {"tag": "trig_switch_dojo"}, "conversation": "barks_test:dojo", "role": "sensei"}""");
        files.put(test("switch_checked"), """
                {"who": {"tag": "trig_switch_checked"}, "checks": [{"mark": "barks_test:never", "shared": true}],
                 "conversation": "barks_test:smith", "role": "smith"}""");
        files.put(test("switch_lonely"), """
                {"who": {"tag": "trig_switch_lonely"}, "conversation": "barks_test:dojo", "role": "sensei", "once": true}""");
        return files;
    }

    /** A trigger the loader refuses, which the runtime is given anyway: it never matches a player either. */
    private static final Identifier PLAYER_TYPE = test("player_type");

    /**
     * The definitions and the triggers registered in Java the test index was built over, and the index: built again only as
     * the data reloads or a trigger is registered.
     */
    private static @Nullable BarksData indexedOver;
    private static @Nullable Map<Identifier, TriggerRule> indexedJava;
    private static @Nullable TriggerIndex index;

    /**
     * Has Barks' engine fire the test pack's triggers, these tests' own and those the test mod registers in Java (see
     * {@link BarksTestContent}), until the data next reloads. Tests run side by side, so each one sets the same index, and
     * only the first since a reload builds it. The files are read against the server's registries, as the loader reads them,
     * so a place may name biomes.
     *
     * @param helper the test asking, whose server's registries the files are read against
     * @return the index
     */
    private static TriggerIndex useTestTriggers(GameTestHelper helper) {
        BarksData now = Definitions.current();
        Map<Identifier, TriggerRule> java = TriggerIndex.registered();
        if (now != indexedOver || java != indexedJava || index == null) {
            Map<Identifier, TriggerTemplate> triggers = new HashMap<>(now.triggers());
            FILES.forEach((id, json) -> triggers.put(id, template(helper, json)));
            triggers.put(PLAYER_TYPE, withWho(template(helper, """
                    {"who": {"tag": "trig_player_type"}, "lines": [{"text": "Players aren't NPCs."}]}"""),
                    new RoleSpec.Match(Optional.empty(), Optional.of(Identifier.withDefaultNamespace("player")))));
            index = TriggerIndex.of(new BarksData(now.emotions(), now.voices(), now.lines(), now.lineProvenance(), now.scenes(),
                    now.conversations(), triggers, now.provenance(), now.overrides(), now.notes(), now.problems()), java);
            engine().triggers().index(index);
            indexedOver = now;
            indexedJava = java;
        }
        return index;
    }

    private static TriggerTemplate template(GameTestHelper helper, String json) {
        return TriggerTemplate.CODEC.parse(helper.getLevel().registryAccess().createSerializationContext(JsonOps.INSTANCE),
                JsonParser.parseString(json)).getOrThrow();
    }

    /** A trigger with another who, which its codec would refuse. */
    private static TriggerTemplate withWho(TriggerTemplate t, RoleSpec.Match who) {
        return new TriggerTemplate(t.on(), Optional.of(who), t.conversation(), t.scene(), t.lines(), t.role(), t.speaker(), t.checks(),
                t.priority(), t.once(), t.waitTicks(), t.shared(), t.sneakSkips(), t.handOff(), t.distance(), t.every(), t.place(),
                t.advancement(), t.event(), t.enabled());
    }

    /** Barks' own engine, whose triggers the clicks fire. */
    private static BarkEngine engine() {
        return (BarkEngine) BarkServices.get();
    }

    /**
     * A right-click of its own with the main hand, as the Fabric glue decides it. The clicks a test makes on one tick are
     * separate clicks, so the answers given on this tick are forgotten first.
     */
    static Answer click(ServerPlayer player, Entity npc) {
        RightClicks.clear();
        return RightClicks.decide(player, npc, InteractionHand.MAIN_HAND, false);
    }

    /** Gives a villager an armorer's trades, so a right-click's usual action opens trading with it. */
    private static Villager merchant(GameTestHelper helper, Villager villager) {
        villager.setVillagerData(villager.getVillagerData().withProfession(helper.getLevel().registryAccess(), VillagerProfession.ARMORER));
        return villager;
    }

    /**
     * How many times the player has interacted with a villager as vanilla does, with the main hand: the count outlasts the
     * trading menu, which the player's next tick closes once they are out of its reach.
     */
    private static int villagerTalks(ServerPlayer player) {
        return player.getStats().getValue(Stats.CUSTOM, Stats.TALKED_TO_VILLAGER);
    }

    /** Whether the player is trading with this villager: their open menu is its merchant menu. */
    private static boolean trading(ServerPlayer player, Villager villager) {
        return player.containerMenu instanceof MerchantMenu && villager.getTradingPlayer() == player;
    }

    /** Whether the player was sent this villager's line in chat, as a reader without Barks is: "name: text". */
    private static boolean saidInChat(Client player, Villager villager, String text) {
        return timesInChat(player, villager, text) > 0;
    }

    private static BarkSceneHandle conversationOf(ServerPlayer player) {
        return engine().scenes().conversationOf(player.getUUID()).orElseThrow(
                () -> new AssertionError(player.getName().getString() + " is in no conversation"));
    }

    private static Villager tagged(Room room, int x, int z, String tag) {
        Villager villager = room.villager(x, z);
        villager.addTag(tag);
        return villager;
    }

    /** When a trigger last fired, in this memory, or empty if it never has. */
    private static Optional<Long> fired(MemoryScope memory, Identifier trigger) {
        return Optional.ofNullable(memory.read().fired().get(trigger));
    }

    /**
     * Whether a trigger's firing is remembered for a player, in this NPC's memory of them or in their shared memory. Only the
     * firing of a trigger with {@code once} or a {@code wait} is, as nothing else reads it.
     */
    private static boolean remembered(Identifier trigger, Entity npc, ServerPlayer player) {
        return fired(MemoryScope.of(BarkSpeaker.of(npc), player), trigger).isPresent() || fired(MemoryScope.shared(player), trigger).isPresent();
    }

    /**
     * Keeps the text of each line said to an entity from now on, as it is said, until the registration is removed. Unlike
     * {@link Room#said}, which keeps the lines that start, it keeps a line said to an entity that is dying or gone, which never
     * starts: so it shows whether a trigger fired on such an entity at all.
     */
    private static BarkEvents.Registration sayingTo(Entity entity, List<String> said) {
        return BarkEvents.registerBeforeSay((speaker, bark) -> {
            if (speaker.entity().filter(e -> e == entity).isPresent()) {
                said.add(bark.text().getString());
            }
            return bark;
        });
    }

    private static long gameTime(GameTestHelper helper) {
        return helper.getLevel().getServer().overworld().getGameTime();
    }

    @GameTest(maxTicks = 200)
    public void aRightClickStartsTheConversation(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            Villager plain = room.villager(5, 1);
            Client p = room.player("test-trig-click", 2, 2);
            helper.assertTrue(click(p, plain) == Answer.USUAL, "a villager no trigger matches is clicked as usual");
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isEmpty(), "and nothing starts");
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "the smith's trigger takes the click");
            BarkSceneHandle talk = engine().scenes().conversationOf(p.getUUID()).orElseThrow(
                    () -> new AssertionError("the click starts a conversation with P"));
            helper.assertTrue(engine().sceneOf(BarkSpeaker.of(smith)).equals(Optional.of(talk)), "the smith plays in it");
            helper.assertTrue(engine().triggers().runningOn(smith), "and it is the trigger's");
            helper.assertTrue(!remembered(test("smith_talk"), smith, p), "the trigger has neither once nor wait, so its firing isn't "
                    + "remembered, in the smith's memory of P or P's shared memory");
            room.succeedWhen(() -> helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")),
                    "the smith has not greeted P as barks_test:smith's smith yet, got " + room.said(smith)));
        });
    }

    /** The Fabric glue's callback is registered: a click through Fabric's event is decided the same way. */
    @GameTest(maxTicks = 200)
    public void throughTheFabricEvent(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            Villager plain = room.villager(5, 1);
            Client p = room.player("test-trig-fabric", 2, 2);
            UseEntityCallback callback = UseEntityCallback.EVENT.invoker();
            InteractionResult usual = callback.interact(p, helper.getLevel(), InteractionHand.MAIN_HAND, plain, new EntityHitResult(plain));
            helper.assertTrue(usual == InteractionResult.PASS, "a villager no trigger matches passes, got " + usual);
            InteractionResult taken = callback.interact(p, helper.getLevel(), InteractionHand.MAIN_HAND, smith, new EntityHitResult(smith));
            helper.assertTrue(taken != InteractionResult.PASS, "the smith's click doesn't pass, got " + taken);
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isPresent(), "and starts the conversation");
            room.succeedWhen(() -> helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")),
                    "the smith has not greeted P yet, got " + room.said(smith)));
        });
    }

    @GameTest(maxTicks = 200)
    public void theHighestPriorityThatMayFireWins(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_prio");
            Client p = room.player("test-trig-prio", 2, 2);
            helper.assertTrue(click(p, villager) == Answer.BLOCK, "a trigger takes the click");
            helper.assertTrue(room.said(villager).equals(List.of("Low.")), "the high one's check fails, so the low one plays, got "
                    + room.said(villager));
            BarkMemory.shared(p).mark(test("prio_mark"));
            helper.assertTrue(click(p, villager) == Answer.BLOCK, "a trigger takes the second click");
            helper.assertTrue(room.said(villager).equals(List.of("Low.", "High.")), "with its check holding, the high one plays, "
                    + "though the low one has more checks and the lower id, got " + room.said(villager));
            room.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void specificityThenChecksThenId(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            TriggerIndex index = useTestTriggers(helper);
            Villager spec = tagged(room, 1, 1, "trig_spec");
            Villager checks = tagged(room, 4, 1, "trig_checks");
            Villager order = tagged(room, 7, 1, "trig_order");
            Client p = room.player("test-trig-order", 4, 3);
            record Case(Villager villager, List<String> ids, String line, String why) {}
            for (Case c : List.of(
                    new Case(spec, List.of("spec_b_both", "spec_a_tag"), "Tag and type.", "tag and type beat a tag alone"),
                    new Case(checks, List.of("checks_b_two", "checks_a_one"), "Two checks.", "two checks beat one"),
                    new Case(order, List.of("order_x", "order_y"), "X.", "the lower id wins the rest"))) {
                List<Identifier> ids = index.forNpc(TriggerOn.RIGHT_CLICK, c.villager()).stream().map(TriggerRule::id).toList();
                helper.assertTrue(ids.equals(c.ids().stream().map(BarksTriggersTests::test).toList()), c.why() + ": the order is "
                        + c.ids() + ", got " + ids);
                helper.assertTrue(click(p, c.villager()) == Answer.BLOCK, "a trigger takes the click: " + c.why());
                helper.assertTrue(room.said(c.villager()).equals(List.of(c.line())), c.why() + ", got " + room.said(c.villager()));
            }
            room.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void onceIsUsedAsItFires(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager first = tagged(room, 1, 1, "trig_once");
            Villager second = tagged(room, 3, 1, "trig_once");
            Villager firstShared = tagged(room, 5, 1, "trig_once_shared");
            Villager secondShared = tagged(room, 7, 1, "trig_once_shared");
            Client p = room.player("test-trig-once", 4, 3);
            Client q = room.player("test-trig-once-q", 4, 4);
            Identifier each = test("once_each");
            Identifier shared = test("once_shared");

            helper.assertTrue(click(p, first) == Answer.BLOCK, "the once trigger plays the first time");
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(first), p), each).equals(Optional.of(gameTime(helper))),
                    "the villager's memory of P has it fired now, in game time");
            helper.assertTrue(fired(MemoryScope.shared(p), each).isEmpty(), "P's shared memory hasn't");
            helper.assertTrue(click(p, first) == Answer.USUAL, "the second click is as usual");
            helper.assertTrue(click(p, second) == Answer.BLOCK, "another villager with the trigger still plays: it's per NPC");
            Barks.stop(first); // P's line ends, so Q's click isn't P's line left to finish
            helper.assertTrue(!Barks.isSpeaking(first), "P's line has ended");
            helper.assertTrue(click(q, first) == Answer.BLOCK, "the first villager still plays for another player: it's per player");
            helper.assertTrue(room.said(first).equals(List.of("Only once.", "Only once.")), "and says its line again, got "
                    + room.said(first));
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(first), q), each).equals(Optional.of(gameTime(helper))),
                    "the villager's memory of Q has it fired");

            helper.assertTrue(click(p, firstShared) == Answer.BLOCK, "the shared once trigger plays the first time");
            helper.assertTrue(fired(MemoryScope.shared(p), shared).isPresent(), "P's shared memory has it fired");
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(firstShared), p), shared).isEmpty(), "the villager's memory of P hasn't");
            helper.assertTrue(click(p, firstShared) == Answer.USUAL, "the second click is as usual");
            helper.assertTrue(click(p, secondShared) == Answer.USUAL, "and so is a click on another villager with it: it's shared");
            helper.assertTrue(room.said(secondShared).isEmpty(), "which says nothing, got " + room.said(secondShared));
            room.succeed();
        });
    }

    @GameTest(maxTicks = 300)
    public void waitCountsGameTime(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_wait");
            Client p = room.player("test-trig-wait", 2, 2);
            helper.assertTrue(click(p, villager) == Answer.BLOCK, "the trigger plays the first time");
            long firedAt = gameTime(helper);
            helper.assertTrue(click(p, villager) == Answer.USUAL, "a click at once is as usual: it waits ten seconds");
            helper.runAfterDelay(100, () -> helper.assertTrue(click(p, villager) == Answer.USUAL, "a click after five seconds is too"));
            helper.runAfterDelay(200, () -> {
                long waited = gameTime(helper) - firedAt;
                helper.assertTrue(waited >= 200, "200 ticks of game time have passed, got " + waited);
                helper.assertTrue(click(p, villager) == Answer.BLOCK, "after ten seconds, it plays again");
            });
            room.succeedWhen(() -> helper.assertTrue(room.said(villager).equals(List.of("Not again so soon.", "Not again so soon.")),
                    "the line has not been said twice yet, got " + room.said(villager)));
        });
    }

    /**
     * A firing is remembered only for a trigger with {@code once} or a {@code wait}, which are all that read it: one with
     * neither leaves no fired entry in the NPC's memory or the player's shared memory, and one with a wait is remembered in
     * the NPC's memory of the player.
     */
    @GameTest(maxTicks = 200)
    public void aFiringIsRememberedOnlyWithOnceOrWait(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager plain = tagged(room, 1, 1, "trig_line");
            Villager waits = tagged(room, 4, 1, "trig_wait");
            Client p = room.player("test-trig-kept", 2, 2);
            helper.assertTrue(click(p, plain) == Answer.BLOCK && room.said(plain).equals(List.of("Mind the forge.")), "forge_line, with "
                    + "neither once nor wait, fires, got " + room.said(plain));
            Memory npcs = MemoryScope.of(BarkSpeaker.of(plain), p).read();
            Memory shared = MemoryScope.shared(p).read();
            helper.assertTrue(npcs.fired().isEmpty() && shared.fired().isEmpty(), "and leaves no fired entry, in the villager's memory "
                    + "of P or P's shared memory, got " + npcs.fired() + " and " + shared.fired());
            helper.assertTrue(click(p, waits) == Answer.BLOCK && room.said(waits).equals(List.of("Not again so soon.")), "wait_a_while "
                    + "fires, got " + room.said(waits));
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(waits), p), test("wait_a_while")).equals(Optional.of(gameTime(helper))),
                    "and, with a wait, is remembered now, in that villager's memory of P");
            room.succeed();
        });
    }

    /** The line of {@code smith_finished}, a smith's trigger before its talk that checks the talk was finished. */
    private static final String SAW_IT_THROUGH = "You saw it through last time.";

    /**
     * A trigger whose check is {@code finished} fires only once its player reached an end of the conversation with the NPC:
     * not before they talked, nor after a talk that was cancelled. Until then the smith's own talk takes the click.
     */
    @GameTest(maxTicks = 400)
    public void aFinishedCheckHoldsOnceTheTalkEnded(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            smith.addTag("trig_finished");
            Client p = room.player("test-check-finished", 2, 2);
            helper.assertTrue(click(p, smith) == Answer.BLOCK && engine().scenes().conversationOf(p.getUUID()).isPresent(),
                    "before they talked, the check doesn't hold, and the smith's talk takes the click");
            BarkSceneHandle cancelled = conversationOf(p);
            cancelled.cancel();
            helper.assertTrue(cancelled.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "the first talk is cancelled, got "
                    + cancelled.outcome());
            helper.assertTrue(click(p, smith) == Answer.BLOCK && engine().scenes().conversationOf(p.getUUID()).isPresent(),
                    "after a cancelled talk, the check still doesn't hold: the smith's talk starts again");
            BarkSceneHandle talk = conversationOf(p);
            int[] step = {0};
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    helper.assertTrue(p.pick("Just passing through.") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    step[0] = 1;
                }
                if (step[0] == 1) {
                    helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the talk has not ended yet, got "
                            + talk.outcome());
                    helper.assertTrue(!room.said(smith).contains(SAW_IT_THROUGH), "nothing said the check's line before, got "
                            + room.said(smith));
                    helper.assertTrue(click(p, smith) == Answer.BLOCK, "the click after the finished talk is taken");
                    step[0] = 2;
                }
                helper.assertTrue(room.said(smith).getLast().equals(SAW_IT_THROUGH) && engine().scenes().conversationOf(p.getUUID()).isEmpty(),
                        "by the trigger whose check holds now, not the talk, got " + room.said(smith));
            });
        });
    }

    /**
     * A trigger whose check is {@code picked} fires only once its player picked that reply with the NPC: a talk that ended
     * with another reply isn't enough.
     */
    @GameTest(maxTicks = 500)
    public void aPickedCheckHoldsOnceTheReplyWasPicked(GameTestHelper helper) {
        Room room = new Room(helper, 500);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            smith.addTag("trig_picked");
            Client p = room.player("test-check-picked", 2, 2);
            helper.assertTrue(click(p, smith) == Answer.BLOCK && engine().scenes().conversationOf(p.getUUID()).isPresent(),
                    "before any pick, the check doesn't hold, and the smith's talk takes the click");
            BarkSceneHandle first = conversationOf(p);
            List<Optional<BarkSceneHandle>> second = new ArrayList<>(); // the talk the next click starts, if it starts one
            String thanks = "Thanks again for the help.";
            int[] step = {0};
            room.succeedWhen(() -> {
                if (step[0] == 0) {
                    helper.assertTrue(p.pick("Just passing through.") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    step[0] = 1;
                }
                if (step[0] == 1) {
                    helper.assertTrue(first.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the first talk has not ended yet, got "
                            + first.outcome());
                    helper.assertTrue(click(p, smith) == Answer.BLOCK, "the next click is taken");
                    second.add(engine().scenes().conversationOf(p.getUUID()));
                    step[0] = 2;
                }
                if (step[0] == 2) {
                    helper.assertTrue(second.getFirst().isPresent() && !room.said(smith).contains(thanks), "another reply picked, the "
                            + "check doesn't hold: the smith's talk starts again, got " + room.said(smith));
                    helper.assertTrue(p.pick("Need a hand at the forge?") == PickResult.ACCEPTED, "P has not been shown the replies again yet");
                    step[0] = 3;
                }
                if (step[0] == 3) {
                    BarkSceneHandle talk = second.getFirst().orElseThrow();
                    helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the second talk has not ended yet, got "
                            + talk.outcome());
                    helper.assertTrue(click(p, smith) == Answer.BLOCK, "the click after the pick is taken");
                    step[0] = 4;
                }
                helper.assertTrue(room.said(smith).getLast().equals(thanks) && engine().scenes().conversationOf(p.getUUID()).isEmpty(),
                        "by the trigger whose check holds now, not the talk, got " + room.said(smith));
            });
        });
    }

    /** A trigger whose check is a predicate written inline fires only while it holds for the player: here, a tag they have. */
    @GameTest(maxTicks = 200)
    public void anInlinePredicateCheckHoldsWhileItHolds(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_predicate");
            Client p = room.player("test-check-predicate", 2, 2);
            String ready = "Ready when you are.";
            helper.assertTrue(click(p, villager) == Answer.USUAL && room.said(villager).isEmpty(), "without the tag, the predicate "
                    + "doesn't hold, and the click is as usual, got " + room.said(villager));
            p.addTag("trig_predicate_ready");
            helper.assertTrue(click(p, villager) == Answer.BLOCK && room.said(villager).equals(List.of(ready)), "with it, the trigger "
                    + "plays, got " + room.said(villager));
            Barks.stop(villager); // so the next click would say the line anew, not leave it to finish
            p.removeTag("trig_predicate_ready");
            helper.assertTrue(click(p, villager) == Answer.USUAL && room.said(villager).equals(List.of(ready)), "the tag gone, it "
                    + "doesn't hold again, got " + room.said(villager));
            room.succeed();
        });
    }

    /**
     * Review Focus 2: a villager's talk trigger can't start, as its conversation's other role has no match near. The click is
     * as usual, {@code once} isn't used up, and why is logged once, not per click, even when the conversation starts between
     * the clicks.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aTriggerThatCantStartLeavesTheClickUsual(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Identifier lonely = test("lonely_sensei");
            Villager sensei = tagged(room, 1, 1, "trig_lonely");
            Client p = room.player("test-trig-lonely", 2, 2);
            Client q = room.player("test-trig-lonely-q", 2, 3);
            // Every line the barks logger writes while the clicks are made: all on this tick, so no other test's code comes between.
            FileLog log = FileLog.attach(helper, 200, "");
            List<Answer> refused = new ArrayList<>();
            try {
                for (int i = 0; i < 3; i++) {
                    refused.add(click(p, sensei));
                }
                // Between refused clicks, the same conversation starts for Q with a student near; then the student goes.
                Villager student = tagged(room, 1, 4, "dojo_student");
                helper.assertTrue(click(q, sensei) == Answer.BLOCK, "with a student near, Q's click starts the dojo");
                BarkSceneHandle withQ = engine().scenes().conversationOf(q.getUUID()).orElseThrow(
                        () -> new AssertionError("the dojo plays with Q"));
                withQ.cancel();
                student.discard();
                refused.add(click(p, sensei));
            } finally {
                log.detach();
            }
            helper.assertTrue(refused.equals(List.of(Answer.USUAL, Answer.USUAL, Answer.USUAL, Answer.USUAL)),
                    "each of P's clicks is as usual, got " + refused);
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isEmpty(), "and starts nothing");
            helper.assertTrue(log.lines.size() == 1, "four refused clicks, with a start between them, log one line in all, got "
                    + log.lines);
            helper.assertTrue(log.lines.getFirst().contains(lonely.toString()) && log.lines.getFirst().contains("No student for barks_test:dojo"),
                    "which names the trigger and says why, got " + log.lines);
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(sensei), p), lonely).isEmpty(), "P's once isn't used up");
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(sensei), q), lonely).isPresent(), "Q's is");

            tagged(room, 1, 4, "dojo_student");
            helper.assertTrue(click(p, sensei) == Answer.BLOCK, "with a student near again, P's click starts the dojo");
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isPresent(), "which plays");
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(sensei), p), lonely).isPresent(), "and P's once is used now");
            room.succeed();
        });
    }

    /**
     * A right-click trigger that steps aside says why in the log, once for each reason until the data reloads, as a refusal
     * is: two clicks whose check doesn't hold log one line, and a click whose wait hasn't passed one more, which a click with
     * fewer ticks left doesn't log again. A click on an entity no right_click trigger is about logs only at debug level.
     */
    @GameTest(maxTicks = 200)
    public void aRightClickTriggerThatStepsAsideSaysWhyOnce(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Identifier saysWhy = test("says_why");
            Villager villager = tagged(room, 1, 1, "trig_says_why");
            Villager plain = room.villager(5, 1);
            Client p = room.player("test-says-why", 2, 2);
            String stepped = "Barks trigger " + saysWhy + " stepped aside for test-says-why's right-click on "
                    + villager.getName().getString() + ": ";
            String once = " (logged once for each reason, until the data reloads)";
            // All on this tick, so no other test's code comes between.
            FileLog log = FileLog.attach(helper, 200, saysWhy.toString());
            List<Answer> answers = new ArrayList<>();
            try {
                answers.add(click(p, villager));
                answers.add(click(p, villager));
                helper.assertTrue(log.lines.equals(List.of(stepped + "its checks don't hold" + once)), "two clicks whose check doesn't "
                        + "hold log one line, saying so, got " + log.lines);
                BarkMemory.shared(p).mark(test("says_why_mark"));
                answers.add(click(p, villager));
                answers.add(click(p, villager));
                // Fired 50 ticks earlier, its wait has 150 ticks left: another text, but the same reason.
                MemoryScope.of(BarkSpeaker.of(villager), p).update(memory -> memory.withFired(saysWhy, gameTime(helper) - 50));
                answers.add(click(p, villager));
            } finally {
                log.detach();
            }
            helper.assertTrue(answers.equals(List.of(Answer.USUAL, Answer.USUAL, Answer.BLOCK, Answer.USUAL, Answer.USUAL)),
                    "the clicks whose trigger steps aside are as usual, and the one it fires on is taken, got " + answers);
            helper.assertTrue(room.said(villager).equals(List.of("There you are.")), "it fired once, got " + room.said(villager));
            helper.assertTrue(log.lines.equals(List.of(stepped + "its checks don't hold" + once, stepped + "waiting 200 more ticks" + once)),
                    "its wait logs one more line, with the ticks left as it was first logged, got " + log.lines);
            helper.assertTrue(log.levels.equals(List.of(org.apache.logging.log4j.Level.INFO, org.apache.logging.log4j.Level.INFO)),
                    "both at info level, got " + log.levels);

            // The barks logger is set to info, then to debug, as a server's log config may set it: the game tests' logs debug.
            FileLog none = FileLog.attach(helper, 200, "No Barks right_click trigger");
            org.apache.logging.log4j.core.Logger barks = (org.apache.logging.log4j.core.Logger) LogManager.getLogger("barks");
            org.apache.logging.log4j.Level level = barks.getLevel();
            List<Answer> plainAnswers = new ArrayList<>();
            List<String> atInfo;
            try {
                barks.setLevel(org.apache.logging.log4j.Level.INFO);
                plainAnswers.add(click(p, plain));
                atInfo = List.copyOf(none.lines);
                barks.setLevel(org.apache.logging.log4j.Level.DEBUG);
                plainAnswers.add(click(p, plain));
            } finally {
                barks.setLevel(level);
                none.detach();
            }
            helper.assertTrue(plainAnswers.equals(List.of(Answer.USUAL, Answer.USUAL)), "a villager no trigger is about is clicked as "
                    + "usual, got " + plainAnswers);
            helper.assertTrue(atInfo.isEmpty(), "and logs nothing at info level, got " + atInfo);
            helper.assertTrue(none.lines.equals(List.of("No Barks right_click trigger is about " + plain.getName().getString()))
                    && none.levels.equals(List.of(org.apache.logging.log4j.Level.DEBUG)), "but says so at debug level, got "
                    + none.lines + " at " + none.levels);
            room.succeed();
        });
    }

    /**
     * A lines trigger that may fire, none of whose lines' checks hold, steps aside and says so in the log, at info level, once
     * until the data reloads: two clicks log one line, and both go on as usual, with nothing said.
     */
    @GameTest(maxTicks = 200)
    public void aLinesTriggerWithNoLineThatHoldsSaysSo(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Identifier noLine = test("no_line");
            Villager villager = tagged(room, 1, 1, "trig_no_line");
            Client p = room.player("test-no-line", 2, 2);
            String stepped = "Barks trigger " + noLine + " stepped aside for test-no-line's right-click on "
                    + villager.getName().getString() + ": none of its lines' checks hold (logged once for each reason, until the "
                    + "data reloads)";
            // All on this tick, so no other test's code comes between.
            FileLog log = FileLog.attach(helper, 200, noLine.toString());
            List<Answer> answers = new ArrayList<>();
            try {
                answers.add(click(p, villager));
                answers.add(click(p, villager));
            } finally {
                log.detach();
            }
            helper.assertTrue(answers.equals(List.of(Answer.USUAL, Answer.USUAL)), "both clicks are as usual, got " + answers);
            helper.assertTrue(room.said(villager).isEmpty(), "and nothing is said, got " + room.said(villager));
            helper.assertTrue(log.lines.equals(List.of(stepped)), "two clicks log one line, saying no line's checks hold, got "
                    + log.lines);
            helper.assertTrue(log.levels.equals(List.of(org.apache.logging.log4j.Level.INFO)), "at info level, got " + log.levels);
            room.succeed();
        });
    }

    /** An NPC in a scene skips its triggers: a conversation's isn't even tried, and a line's doesn't cut the scene short. */
    @GameTest(maxTicks = 200)
    public void aBusyNpcSkipsItsTriggers(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            Villager farmer = tagged(room, 3, 1, "trig_line");
            Client p = room.player("test-trig-busy", 2, 2);
            List<String> answer = BarksMemoryTests.run(helper, "bark play barks_test:banter near " + p.getName().getString() + " {guard: \""
                    + smith.getStringUUID() + "\", farmer: \"" + farmer.getStringUUID() + "\"}");
            helper.assertTrue(answer.equals(List.of("Started barks_test:banter for test-trig-busy")), "/bark play starts the banter with "
                    + "the smith as its guard and the line trigger's villager as its farmer, got " + answer);
            BarkSceneHandle banter = engine().sceneOf(BarkSpeaker.of(smith)).orElseThrow(() -> new AssertionError("the banter holds the smith"));
            // Every line the barks logger writes during the clicks, on this tick.
            FileLog log = FileLog.attach(helper, 200, "");
            Answer smithAnswer;
            Answer farmerAnswer;
            try {
                smithAnswer = click(p, smith);
                farmerAnswer = click(p, farmer);
            } finally {
                log.detach();
            }
            helper.assertTrue(smithAnswer == Answer.USUAL, "a click on the smith in a scene is as usual");
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isEmpty(), "and starts nothing");
            // Each trigger stepping aside as busy is logged once until the data reloads, so another test may have logged it.
            helper.assertTrue(log.lines.stream().allMatch(line -> line.contains(" stepped aside for test-trig-busy's right-click on ")
                    && line.contains(": it's in a scene or conversation (")), "its trigger is skipped, not refused: at most, why "
                    + "it stepped aside is logged, got " + log.lines);
            helper.assertTrue(!engine().triggers().runningOn(smith), "a command's scene is no trigger's");
            helper.assertTrue(farmerAnswer == Answer.USUAL, "a click on the farmer in it is as usual too");
            helper.assertTrue(!banter.isDone(), "and its line trigger doesn't cut the scene short, got " + banter.outcome());
            helper.assertTrue(!room.said(farmer).contains("Mind the forge."), "nor say its line, got " + room.said(farmer));
            banter.cancel();
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "once the scene ends, the click starts the smith's conversation");
            room.succeed();
        });
    }

    /** The dojo's greet, which its sensei says as it starts. */
    private static final String DOJO_GREET = "You've returned. Ready for your test?";

    /**
     * Keeps, as each conversation of these players ends, its player's name, its id and its outcome, and whether the player was
     * in a conversation then, until the registration is removed.
     */
    private static BarkEvents.Registration endsOf(List<String> ended, ServerPlayer... players) {
        return BarkEvents.registerConversationEnded(event -> {
            for (ServerPlayer player : players) {
                if (event.conversation().player().equals(player.getUUID())) {
                    ended.add(player.getName().getString() + "'s " + event.conversation().id().map(Identifier::toString).orElse("(no id)")
                            + " ended " + event.outcome() + (engine().scenes().conversationOf(player.getUUID()).isEmpty()
                            ? ", in no conversation then" : ", in a conversation then"));
                }
            }
        });
    }

    /** Starts the test pack's word for one player with this speaker, as the player's private copy. */
    private static BarkSceneHandle privateWord(GameTestHelper helper, ServerPlayer player, Entity speaker) {
        BarkStart<BarkSceneHandle> word = Barks.play(PRIVATE_WORD, player, Map.of("speaker", BarkSpeaker.of(speaker)));
        helper.assertTrue(word.handle().filter(BarkSceneHandle::perPlayer).isPresent(), player.getName().getString() + "'s private "
                + "word with " + speaker + " starts as their copy, got " + word);
        return word.handle().orElseThrow();
    }

    /**
     * A right-click on another NPC switches conversations. P, in the dojo with a sensei, right-clicks a smith, whose trigger
     * starts its talk. The dojo ends as PLAYER_LEFT, as walking away ends it: its end event fires once, before the smith's talk
     * starts, and its on_end's player_left tags P. Then the smith's talk plays for P, its trigger holding the smith, and the
     * click is taken. An event's trigger is no right-click's: it is still refused for P, now in the smith's talk.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aClickOnAnotherNpcSwitchesTheConversation(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager sensei = tagged(room, 1, 1, "trig_switch_dojo");
            tagged(room, 1, 4, "dojo_student");
            Villager smith = merchant(helper, room.smith(4, 1));
            Client p = room.player("test-switch", 2, 2);
            helper.assertTrue(click(p, sensei) == Answer.BLOCK, "P's click on the sensei starts the dojo");
            BarkSceneHandle dojo = conversationOf(p);
            List<String> ended = new ArrayList<>();
            BarkEvents.Registration watch = endsOf(ended, p);
            Answer answer;
            try {
                answer = click(p, smith);
            } finally {
                watch.unregister();
            }
            helper.assertTrue(answer == Answer.BLOCK, "P's click on the smith is taken");
            helper.assertTrue(dojo.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "the dojo ends as PLAYER_LEFT, got "
                    + dojo.outcome());
            helper.assertTrue(ended.equals(List.of("test-switch's barks_test:dojo ended PLAYER_LEFT, in no conversation then")),
                    "its end event fires once, before the smith's talk starts, got " + ended);
            helper.assertTrue(p.entityTags().contains("barks_test_left") && !p.entityTags().contains("barks_test_done"),
                    "its on_end runs player_left, which tags P, got " + p.entityTags());
            BarkSceneHandle talk = conversationOf(p);
            helper.assertTrue(talk != dojo && engine().sceneOf(BarkSpeaker.of(smith)).equals(Optional.of(talk)), "the smith's talk "
                    + "plays with P");
            helper.assertTrue(Barks.conversationOf(p).flatMap(BarkConversationHandle::id).equals(Optional.of(test("smith"))),
                    "it is barks_test:smith, got " + Barks.conversationOf(p));
            helper.assertTrue(engine().triggers().runningOn(smith) && !engine().triggers().runningOn(sensei), "its trigger holds the "
                    + "smith, and the sensei is free");
            Villager teller = tagged(room, 4, 4, "conversation_ended");
            boolean told = engine().triggers().fireEvent(test("conversation_ended"), p, teller);
            teller.discard();
            helper.assertTrue(!told, "an event's trigger that would start the farewell for P is refused");
            helper.assertTrue(conversationOf(p) == talk && !talk.isDone(), "and the smith's talk goes on, got " + talk.outcome());
            room.succeedWhen(() -> helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")), "the smith hasn't greeted "
                    + "P yet, got " + room.said(smith)));
        });
    }

    /**
     * P, in the smith's talk, right-clicks a trader whose talk's check doesn't hold, and then, sneaking, a second smith, whose
     * trigger has sneak_skips. Each trigger steps aside, so the smith's talk goes on, and each click goes on to its usual
     * action, trading.
     */
    @GameTest(maxTicks = 200)
    public void aClickWhoseTriggerMayNotFireLeavesTheConversation(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            Villager trader = merchant(helper, tagged(room, 4, 1, "trig_switch_checked"));
            Villager second = merchant(helper, room.smith(1, 4));
            Client p = room.player("test-switch-checked", 2, 2);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "P's click on the smith starts its talk");
            BarkSceneHandle talk = conversationOf(p);
            helper.assertTrue(click(p, trader) == Answer.USUAL, "P's click on the trader, whose trigger's check doesn't hold, goes on "
                    + "to its usual action");
            helper.assertTrue(conversationOf(p) == talk && !talk.isDone(), "the smith's talk goes on, got " + talk.outcome());
            interact(p, trader);
            helper.assertTrue(trading(p, trader), "the click opens trading with the trader, got " + p.containerMenu);
            p.closeContainer();
            p.setShiftKeyDown(true);
            helper.assertTrue(click(p, second) == Answer.USUAL, "P's sneaking click on the second smith goes on to its usual action");
            helper.assertTrue(conversationOf(p) == talk && !talk.isDone(), "the smith's talk goes on, got " + talk.outcome());
            interact(p, second);
            helper.assertTrue(trading(p, second), "the click opens trading with the second smith, got " + p.containerMenu);
            helper.assertTrue(conversationOf(p) == talk && !talk.isDone() && Barks.sceneOf(second).isEmpty(), "while the smith's talk "
                    + "goes on, and the second smith is in none, got " + talk.outcome());
            room.succeed();
        });
    }

    /**
     * P, in the smith's talk, right-clicks a sensei whose dojo can't start, as no student is near. That refuses it whatever P
     * is in, so the smith's talk goes on, and the click goes on to trading. The log gives that reason, as it does for a player
     * in no conversation, not that P is in one, and the trigger's once isn't used by either try.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aClickWhoseStartIsRefusedForAnotherReasonLeavesTheConversation(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Identifier lonely = test("switch_lonely");
            Villager smith = room.smith(1, 1);
            Villager sensei = merchant(helper, tagged(room, 4, 1, "trig_switch_lonely"));
            Client p = room.player("test-switch-lonely", 2, 2);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "P's click on the smith starts its talk");
            BarkSceneHandle talk = conversationOf(p);
            // All on this tick, so no other test's code comes between.
            FileLog log = FileLog.attach(helper, 200, lonely.toString());
            Answer answer;
            try {
                answer = click(p, sensei);
            } finally {
                log.detach();
            }
            helper.assertTrue(answer == Answer.USUAL, "P's click on the sensei goes on to its usual action");
            helper.assertTrue(conversationOf(p) == talk && !talk.isDone(), "the smith's talk goes on, got " + talk.outcome());
            helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().startsWith("Barks trigger " + lonely + " didn't start "
                    + "barks_test:dojo: No student for barks_test:dojo") && !log.lines.getFirst().contains("already in a conversation"),
                    "the refusal is logged once, saying no student is near, got " + log.lines);
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(sensei), p), lonely).isEmpty(), "and the trigger's once isn't used");
            interact(p, sensei);
            helper.assertTrue(trading(p, sensei), "the click opens trading with the sensei, got " + p.containerMenu);
            helper.assertTrue(conversationOf(p) == talk && !talk.isDone(), "while the smith's talk goes on, got " + talk.outcome());
            room.succeed();
        });
    }

    /**
     * P and Q each have a private copy of a merchant's word for one player. P right-clicks a smith: P's copy ends as
     * PLAYER_LEFT, its end event firing for P's copy alone, and the smith's talk starts for P. Q's copy plays on, and still
     * holds the merchant for Q.
     */
    @GameTest(maxTicks = 200)
    public void aClickOnAnotherNpcEndsOnlyThePlayersPrivateCopy(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager merchant = merchant(helper, tagged(room, 1, 1, "trig_private_merchant"));
            Villager smith = room.smith(4, 1);
            Client p = room.player("test-switch-copy-p", 2, 2);
            Client q = room.player("test-switch-copy-q", 2, 1);
            helper.assertTrue(click(p, merchant) == Answer.BLOCK && click(q, merchant) == Answer.BLOCK, "P's and Q's clicks on the "
                    + "merchant are taken");
            BarkConversationHandle withP = copyOf(merchant, p);
            BarkConversationHandle withQ = copyOf(merchant, q);
            List<String> ended = new ArrayList<>();
            BarkEvents.Registration watch = endsOf(ended, p, q);
            Answer answer;
            try {
                answer = click(p, smith);
            } finally {
                watch.unregister();
            }
            helper.assertTrue(answer == Answer.BLOCK, "P's click on the smith is taken");
            helper.assertTrue(withP.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "P's copy ends as PLAYER_LEFT, got "
                    + withP.outcome());
            helper.assertTrue(ended.equals(List.of("test-switch-copy-p's barks_test:private_offer ended PLAYER_LEFT, in no "
                    + "conversation then")), "its end event fires, for P's copy alone, got " + ended);
            helper.assertTrue(!withQ.isDone() && copyOf(merchant, q) == withQ, "Q's copy plays on, got " + withQ.outcome());
            helper.assertTrue(Barks.scenesOf(merchant).size() == 1 && engine().triggers().runningOn(merchant), "the merchant is in "
                    + "Q's copy alone, its trigger's, got " + Barks.scenesOf(merchant));
            BarkConversationHandle talk = Barks.conversationOf(p).orElseThrow(() -> new AssertionError("P is in no conversation"));
            helper.assertTrue(!talk.perPlayer() && talk.id().equals(Optional.of(test("smith")))
                    && Barks.conversationOf(smith).equals(Optional.of(talk)), "P is in the smith's talk, got " + talk);
            helper.assertTrue(click(q, merchant) == Answer.BLOCK && copyOf(merchant, q) == withQ && !withQ.isDone(), "Q's click on "
                    + "the merchant is still taken by Q's copy");
            room.succeedWhen(() -> helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")), "the smith hasn't greeted "
                    + "P yet, got " + room.said(smith)));
        });
    }

    /**
     * P has two private copies of a word for one player: one with the only student near, and one with another villager. P is
     * in no conversation, but the copy with the student keeps the dojo from P. P right-clicks a sensei whose trigger starts
     * the dojo: that copy ends as PLAYER_LEFT, and the dojo starts for P with the student. P's other copy, which holds nothing
     * the dojo needs, plays on.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aClickOnAnotherNpcEndsThePrivateCopyThatKeepsItsTalkFromThePlayer(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager sensei = tagged(room, 1, 1, "trig_switch_dojo");
            Villager student = tagged(room, 1, 4, "dojo_student");
            Villager other = room.villager(4, 4);
            Client p = room.player("test-switch-scene", 2, 2);
            BarkSceneHandle withStudent = privateWord(helper, p, student);
            BarkSceneHandle withOther = privateWord(helper, p, other);
            helper.assertTrue(click(p, sensei) == Answer.BLOCK, "P's click on the sensei is taken");
            helper.assertTrue(withStudent.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "P's copy with the student ends as "
                    + "PLAYER_LEFT, got " + withStudent.outcome());
            helper.assertTrue(!withOther.isDone() && Barks.sceneOf(other, p).equals(Optional.of(withOther)), "P's copy with the other "
                    + "villager plays on, got " + withOther.outcome());
            BarkConversationHandle dojo = Barks.conversationOf(p).orElseThrow(() -> new AssertionError("P is in no conversation"));
            helper.assertTrue(dojo.id().equals(Optional.of(test("dojo"))) && Barks.conversationOf(student).equals(Optional.of(dojo))
                    && Barks.conversationOf(sensei).equals(Optional.of(dojo)), "the dojo plays for P, with the sensei and the student, "
                    + "got " + dojo);
            room.succeedWhen(() -> helper.assertTrue(room.said(sensei).equals(List.of(DOJO_GREET)), "the sensei hasn't greeted P yet, "
                    + "got " + room.said(sensei)));
        });
    }

    /**
     * P is in the smith's talk, and has a private word with the nearest student, while a student farther off is free. P's
     * click on a sensei ends the smith's talk, which keeps the dojo from P, and starts the dojo with the free student, though
     * the nearer one is P's: P's word, which needn't end, plays on.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aSwitchTakesAFreeMatchBeforeOneThePlayersCopyHolds(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager sensei = tagged(room, 1, 1, "trig_switch_dojo");
            Villager smith = room.smith(4, 1);
            Villager near = tagged(room, 1, 3, "dojo_student");
            Villager far = tagged(room, 7, 7, "dojo_student");
            Client p = room.player("test-switch-free", 2, 2);
            BarkSceneHandle word = privateWord(helper, p, near);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "P's click on the smith starts its talk");
            BarkSceneHandle talk = conversationOf(p);
            helper.assertTrue(click(p, sensei) == Answer.BLOCK, "P's click on the sensei is taken");
            helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "the smith's talk ends as PLAYER_LEFT, got "
                    + talk.outcome());
            helper.assertTrue(!word.isDone() && Barks.sceneOf(near, p).equals(Optional.of(word)), "P's word with the nearer student "
                    + "plays on, got " + word.outcome());
            BarkConversationHandle dojo = Barks.conversationOf(p).orElseThrow(() -> new AssertionError("P is in no conversation"));
            helper.assertTrue(dojo.id().equals(Optional.of(test("dojo"))) && Barks.conversationOf(far).equals(Optional.of(dojo))
                    && Barks.conversationOf(near).isEmpty(), "the dojo plays for P with the free student, got " + dojo);
            room.succeed();
        });
    }

    /**
     * P is in the dojo with the only student near, and a scene built in Java with the student waits for it. P's click on
     * another sensei ends P's dojo and starts the new one at once with the student, ahead of the waiting scene, which waits on.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aSwitchStartsAheadOfAWaitingScene(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager first = tagged(room, 1, 1, "trig_switch_dojo");
            Villager second = tagged(room, 5, 1, "trig_switch_dojo");
            Villager student = tagged(room, 1, 4, "dojo_student");
            Client p = room.player("test-switch-ahead", 2, 2);
            helper.assertTrue(click(p, first) == Answer.BLOCK, "P's click on the first sensei starts the dojo");
            BarkSceneHandle dojo = conversationOf(p);
            String turn = "Is it my turn yet?";
            BarkSceneHandle waiting = Barks.play(BarkScene.builder().then(student, Bark.of(Component.literal(turn)).build()).build());
            helper.assertTrue(!waiting.isDone() && Barks.sceneOf(student).equals(Optional.of(dojo)), "a scene with the student waits "
                    + "for the dojo, got " + Barks.sceneOf(student));
            helper.assertTrue(click(p, second) == Answer.BLOCK, "P's click on the second sensei is taken");
            helper.assertTrue(dojo.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "P's dojo ends as PLAYER_LEFT, got "
                    + dojo.outcome());
            BarkSceneHandle again = conversationOf(p);
            helper.assertTrue(again != dojo && Barks.sceneOf(student).equals(Optional.of(again))
                    && Barks.sceneOf(second).equals(Optional.of(again)), "the second sensei's dojo plays at once, with the student, got "
                    + Barks.sceneOf(student));
            helper.assertTrue(!waiting.isDone() && !room.said(student).contains(turn), "and the waiting scene waits on, got "
                    + waiting.outcome() + " and " + room.said(student));
            room.succeed();
        });
    }

    /**
     * P, holding an emerald, is in the smith's talk, and clicks a host that a shared scene's hold keeps, so only its Java
     * trigger that builds P's private copy may start. P's talk keeps that copy from P: the click ends the talk as
     * PLAYER_LEFT and starts the copy beside the scene, which plays on.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aClickThroughASharedHoldSwitchesToAPrivateCopy(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager host = tagged(room, 1, 1, "trig_either_host");
            Villager herald = tagged(room, 3, 1, "silent_herald");
            Villager smith = room.smith(4, 4);
            Client r = room.player("test-switch-hold-r", 2, 2);
            Client p = room.player("test-switch-hold-p", 2, 3);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD));
            helper.assertTrue(click(r, host) == Answer.BLOCK, "R's click plays the host's scene");
            BarkSceneHandle scene = Barks.sceneOf(herald).orElseThrow(() -> new AssertionError("the herald is in no scene"));
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "P's click on the smith starts its talk");
            BarkSceneHandle talk = conversationOf(p);
            helper.assertTrue(engine().triggers().holdOn(host, p) == Triggers.Hold.SHARED, "the scene's hold keeps the host");
            helper.assertTrue(click(p, host) == Answer.BLOCK, "P's click on the host is taken");
            helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "P's talk with the smith ends as "
                    + "PLAYER_LEFT, got " + talk.outcome());
            BarkConversationHandle withP = copyOf(host, p);
            helper.assertTrue(!withP.isDone() && Barks.conversationOf(p).equals(Optional.of(withP)), "P is in their private copy "
                    + "with the host, got " + withP.outcome());
            helper.assertTrue(!scene.isDone(), "and the scene plays on, got " + scene.outcome());
            room.succeed();
        });
    }

    /**
     * P is in the smith's talk, and has a private word with another villager. As P's click on a sensei switches P from the
     * talk to the dojo, a ConversationEnded listener clicks a second smith for P, as a mod might from inside the end. That
     * click doesn't switch: its start, of a conversation other than the dojo, is refused while the switch is under way, so
     * the click goes on to its usual action, and only the dojo starts. P's word plays on.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aClickFromInsideASwitchDoesntSwitch(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager sensei = tagged(room, 1, 1, "trig_switch_dojo");
            tagged(room, 1, 4, "dojo_student");
            Villager smith = room.smith(4, 1);
            Villager second = room.smith(4, 4);
            Villager other = room.villager(7, 7);
            Client p = room.player("test-switch-inside", 2, 2);
            BarkSceneHandle word = privateWord(helper, p, other);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "P's click on the smith starts its talk");
            BarkSceneHandle talk = conversationOf(p);
            List<Answer> inside = new ArrayList<>();
            BarkEvents.Registration watch = BarkEvents.registerConversationEnded(event -> {
                if (event.conversation().player().equals(p.getUUID()) && inside.isEmpty()) {
                    inside.add(click(p, second));
                }
            });
            Answer answer;
            try {
                answer = click(p, sensei);
            } finally {
                watch.unregister();
            }
            helper.assertTrue(answer == Answer.BLOCK, "P's click on the sensei is taken");
            helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "the smith's talk ends as PLAYER_LEFT, got "
                    + talk.outcome());
            helper.assertTrue(inside.equals(List.of(Answer.USUAL)), "the click from inside its end goes on to its usual action, got "
                    + inside);
            BarkConversationHandle dojo = Barks.conversationOf(p).orElseThrow(() -> new AssertionError("P is in no conversation"));
            helper.assertTrue(dojo.id().equals(Optional.of(test("dojo"))) && Barks.sceneOf(second).isEmpty(), "only the dojo starts, "
                    + "got " + dojo + " and " + Barks.sceneOf(second));
            helper.assertTrue(!word.isDone(), "and P's word plays on, got " + word.outcome());
            room.succeed();
        });
    }

    /**
     * A mod's {@code Barks.talk} with a conversation built in Java doesn't refuse a player who is already talking, so P is in
     * three: two playing, each with a villager of its own, and a third waiting for the first's villager. P's click on the
     * smith switches from every one of them: each ends as PLAYER_LEFT before the smith's talk starts, and that talk is then
     * the one P is in.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aClickSwitchesFromEveryConversationOfThePlayer(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            Villager first = room.villager(4, 1);
            Villager second = room.villager(1, 4);
            Client p = room.player("test-switch-every", 2, 2);
            List<BarkConversationHandle> talks = List.of(Barks.talk(javaTalkWith(first), p), Barks.talk(javaTalkWith(second), p),
                    Barks.talk(javaTalkWith(first), p));
            helper.assertTrue(Barks.sceneOf(first).isPresent() && Barks.sceneOf(second).isPresent()
                    && talks.stream().noneMatch(BarkConversationHandle::isDone), "P is in all three, two of them playing");
            List<String> ended = new ArrayList<>();
            BarkEvents.Registration watch = endsOf(ended, p);
            Answer answer;
            try {
                answer = click(p, smith);
            } finally {
                watch.unregister();
            }
            helper.assertTrue(answer == Answer.BLOCK, "P's click on the smith is taken");
            List<Optional<BarkOutcome>> outcomes = talks.stream().map(BarkConversationHandle::outcome).toList();
            helper.assertTrue(outcomes.equals(List.of(Optional.of(BarkOutcome.PLAYER_LEFT), Optional.of(BarkOutcome.PLAYER_LEFT),
                    Optional.of(BarkOutcome.PLAYER_LEFT))), "every conversation of P's ends as PLAYER_LEFT, got " + outcomes);
            helper.assertTrue(ended.size() == 3 && ended.getLast().endsWith("in no conversation then"), "each end event fires once, "
                    + "the last before the smith's talk starts, got " + ended);
            BarkConversationHandle now = Barks.conversationOf(p).orElseThrow(() -> new AssertionError("P is in no conversation"));
            helper.assertTrue(now.id().equals(Optional.of(test("smith"))) && engine().sceneOf(BarkSpeaker.of(smith)).isPresent(),
                    "P is in the smith's talk now, got " + now.id());
            room.succeed();
        });
    }

    /**
     * As above, but a mod's ConversationEnded listener starts a talk for another player as P's first conversation ends. That
     * start runs the waiting scenes, and the first's villager is free by then, so P's third conversation, waiting for it,
     * would start and say its first line just before the switch ends it. The switch ends the waiting ones first, so it never
     * starts: the first's villager says "Hold on." once.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aSwitchEndsTheWaitingConversationsBeforeThePlayingOnes(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            Villager first = room.villager(4, 1);
            Villager second = room.villager(1, 4);
            Villager third = room.villager(4, 4);
            Client p = room.player("test-switch-waiting", 2, 2);
            Client q = room.player("test-switch-other", 3, 3);
            List<BarkConversationHandle> talks = List.of(Barks.talk(javaTalkWith(first), p), Barks.talk(javaTalkWith(second), p),
                    Barks.talk(javaTalkWith(first), p));
            helper.assertTrue(room.said(first).equals(List.of("Hold on.")), "the first's villager has said its line once, got "
                    + room.said(first));
            List<BarkConversationHandle> others = new ArrayList<>();
            BarkEvents.Registration watch = BarkEvents.registerConversationEnded(event -> {
                if (event.conversation().player().equals(p.getUUID()) && others.isEmpty()) {
                    others.add(Barks.talk(javaTalkWith(third), q));
                }
            });
            Answer answer;
            try {
                answer = click(p, smith);
            } finally {
                watch.unregister();
            }
            helper.assertTrue(answer == Answer.BLOCK, "P's click on the smith is taken");
            helper.assertTrue(others.size() == 1 && !others.getFirst().isDone(), "the listener's talk for Q started, got " + others);
            helper.assertTrue(talks.stream().allMatch(talk -> talk.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT))),
                    "every conversation of P's ends as PLAYER_LEFT, got " + talks.stream().map(BarkConversationHandle::outcome).toList());
            helper.assertTrue(room.said(first).equals(List.of("Hold on.")), "the waiting one never started, so the first's villager "
                    + "said its line once, got " + room.said(first));
            room.succeed();
        });
    }

    /** A conversation built in Java, as a mod's, in which a speaker holds the player for 20 seconds. */
    private static BarkConversation javaTalkWith(Entity speaker) {
        return BarkConversation.builder("wait").moment(BarkMoment.builder("wait")
                .then(speaker, Bark.of(Component.literal("Hold on.")).duration(400).build()).end().build()).build();
    }

    @GameTest(maxTicks = 200)
    public void aLineTriggerReplacesALineButNotItsOwn(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager own = tagged(room, 1, 1, "trig_line");
            Villager other = tagged(room, 4, 1, "trig_line");
            Client p = room.player("test-trig-line", 2, 2);
            helper.assertTrue(click(p, own) == Answer.BLOCK, "the first click takes the click");
            helper.assertTrue(room.said(own).equals(List.of("Mind the forge.")), "and says the line, got " + room.said(own));
            helper.assertTrue(click(p, own) == Answer.BLOCK, "a second click while it shows is taken too");
            helper.assertTrue(room.said(own).equals(List.of("Mind the forge.")), "but says nothing new, got " + room.said(own));
            helper.assertTrue(Barks.isSpeaking(own), "the first line goes on");

            BarkHandle unrelated = Barks.say(other, Bark.of(Component.literal("Lovely weather.")).duration(100));
            helper.assertTrue(click(p, other) == Answer.BLOCK, "a click during another line is taken");
            helper.assertTrue(unrelated.outcome().equals(Optional.of(BarkOutcome.INTERRUPTED)), "the trigger's line replaces it, got "
                    + unrelated.outcome());
            helper.assertTrue(room.said(other).equals(List.of("Lovely weather.", "Mind the forge.")), "and is said, got " + room.said(other));
            room.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void playersAreNeverNpcs(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            Identifier id = test("matches_players");
            BarksData data = BarksDataLoader.load(List.of(new DataFile(DataFile.TRIGGER, id, "barks_test",
                    "data/barks_test/barks/triggers/matches_players.json", JsonParser.parseString("""
                            {"who": {"type": "minecraft:player"}, "lines": [{"text": "Hello, me."}]}"""))), JavaRegistrations.NONE,
                    helper.getLevel().getServer().reloadableRegistries().lookup());
            helper.assertTrue(data.trigger(id).isEmpty(), "a trigger whose who is a player doesn't load");
            helper.assertTrue(data.problems().size() == 1 && data.problems().getFirst().contains("who.type"), "it is a problem, got "
                    + data.problems());

            TriggerIndex index = useTestTriggers(helper);
            Client p = room.player("test-trig-player", 2, 2);
            Client q = room.player("test-trig-player-q", 3, 2);
            q.addTag("trig_player");
            helper.assertTrue(index.forNpc(TriggerOn.RIGHT_CLICK, q).isEmpty(), "no trigger is for a player, by tag or by type");
            helper.assertTrue(click(p, q) == Answer.USUAL, "so right-clicking another player is as usual");
            helper.assertTrue(!Barks.isSpeaking(q), "and they say nothing");
            room.succeed();
        });
    }

    /** The interactions one click sends, on one tick: at a point with the main hand, then not, then with the off hand. */
    private static List<Answer> oneClick(ServerPlayer player, Entity npc) {
        RightClicks.clear();
        return List.of(RightClicks.decide(player, npc, InteractionHand.MAIN_HAND, true),
                RightClicks.decide(player, npc, InteractionHand.MAIN_HAND, false),
                RightClicks.decide(player, npc, InteractionHand.OFF_HAND, false));
    }

    /**
     * Review Focus 1: one right-click reaches the server as several interactions, and the decision runs for each. The first
     * decides: every one is blocked, and only the first starts anything. A once trigger shows it: after the first, it is
     * used, and the others would go on to the usual action if they were decided afresh.
     */
    @GameTest(maxTicks = 200)
    public void oneClickStartsOneConversation(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = merchant(helper, room.smith(1, 1));
            Villager once = merchant(helper, tagged(room, 4, 1, "trig_once"));
            Client p = room.player("test-trig-one-click", 2, 2);
            List<Answer> answers = oneClick(p, smith);
            helper.assertTrue(answers.equals(List.of(Answer.BLOCK, Answer.BLOCK, Answer.BLOCK)), "every interaction of the click is "
                    + "blocked, got " + answers);
            BarkSceneHandle talk = conversationOf(p);
            helper.assertTrue(engine().triggers().runningOn(smith), "the first started the smith's conversation");
            helper.assertTrue(!trading(p, smith), "and none of them opened trading");
            List<Answer> onceAnswers = oneClick(p, once);
            helper.assertTrue(onceAnswers.equals(List.of(Answer.BLOCK, Answer.BLOCK, Answer.BLOCK)), "a once trigger's click is "
                    + "blocked in every interaction too, got " + onceAnswers);
            helper.assertTrue(room.said(once).equals(List.of("Only once.")), "and says its line once, got " + room.said(once));
            room.succeedWhen(() -> {
                helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")), "one conversation greets P once, got "
                        + room.said(smith));
                helper.assertTrue(conversationOf(p) == talk, "and it is the one the first interaction started");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aTriggersConversationBlocksEveryonesClicks(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = merchant(helper, room.smith(1, 1));
            Client p = room.player("test-trig-blocks", 2, 2);
            Client q = room.player("test-trig-blocks-q", 2, 1);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "P's click starts the smith's conversation");
            BarkSceneHandle withP = conversationOf(p);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "P's next click is blocked");
            helper.assertTrue(click(q, smith) == Answer.BLOCK, "and so is Q's");
            helper.assertTrue(conversationOf(p) == withP && !withP.isDone(), "P's conversation goes on, got " + withP.outcome());
            helper.assertTrue(engine().scenes().conversationOf(q.getUUID()).isEmpty(), "Q's click starts nothing");
            helper.assertTrue(!trading(p, smith) && !trading(q, smith), "and neither click opens trading");
            withP.cancel();
            helper.assertTrue(!engine().triggers().runningOn(smith), "once it ends, the smith is free");
            helper.assertTrue(click(q, smith) == Answer.BLOCK, "then Q's click is taken");
            helper.assertTrue(engine().scenes().conversationOf(q.getUUID()).isPresent(), "and starts the smith's conversation with Q");
            room.succeed();
        });
    }

    @GameTest(maxTicks = 200)
    public void aCommandsConversationLeavesClicksUsual(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = merchant(helper, room.smith(1, 1));
            Client p = room.player("test-trig-cmd", 2, 2);
            Client q = room.player("test-trig-cmd-q", 2, 1);
            List<String> answer = BarksMemoryTests.run(helper, "bark talk barks_test:smith " + p.getName().getString() + " {smith: \""
                    + smith.getStringUUID() + "\"}");
            helper.assertTrue(answer.equals(List.of("Started barks_test:smith for test-trig-cmd")), "/bark talk starts the smith "
                    + "with P, got " + answer);
            helper.assertTrue(!engine().triggers().runningOn(smith), "a command's conversation is no trigger's");
            helper.assertTrue(click(q, smith) == Answer.USUAL, "so Q's click on the smith is as usual, as in 0.12");
            helper.assertTrue(engine().scenes().conversationOf(q.getUUID()).isEmpty(), "and starts nothing");
            room.succeed();
        });
    }

    /** Does a right-click's usual action on an entity: interacts with it with the main hand, at its middle, as the hand-off does. */
    private static void interact(ServerPlayer player, Entity npc) {
        player.interactOn(npc, InteractionHand.MAIN_HAND, npc.getBoundingBox().getCenter().subtract(npc.position()));
    }

    /**
     * A sneaking click on an NPC a trigger's conversation holds goes on to its usual action, trading, while the conversation
     * goes on behind it: for the conversation's own player, whose replies still wait, and for another player. A plain click
     * is still taken. Review Focus 5: after trading, the conversation's player picks in chat, and the pick is accepted and ends
     * the conversation.
     */
    @GameTest(maxTicks = 300)
    public void sneakingPastHeldNpcReachesTrading(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = merchant(helper, room.smith(1, 1));
            Client p = room.player("test-trig-sneak-held", 2, 2);
            Client q = room.player("test-trig-sneak-held-q", 2, 1);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "P's click starts the smith's conversation");
            BarkSceneHandle withP = conversationOf(p);
            whileWaiting(helper, room, p, "Show me your wares", waited -> {}, 1, () -> {
                p.setShiftKeyDown(true);
                helper.assertTrue(click(p, smith) == Answer.USUAL, "with the smith's replies up, P's sneaking click goes on to its "
                        + "usual action");
                interact(p, smith);
                helper.assertTrue(trading(p, smith), "which opens trading with the smith, got " + p.containerMenu);
                after(helper, room, 20, () -> {
                    helper.assertTrue(conversationOf(p) == withP && !withP.isDone(), "20 ticks on, P's conversation goes on behind "
                            + "the trading screen, got " + withP.outcome());
                    helper.assertTrue(engine().triggers().runningOn(smith), "and still holds the smith");
                    // Only a pick or the time limit leaves the replies' moment, and either says a line or ends the talk.
                    helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")), "its replies still wait: the smith has "
                            + "said nothing since the greeting, got " + room.said(smith));
                    helper.assertTrue(trading(p, smith), "and P still trades, got " + p.containerMenu);
                    p.closeContainer();
                    q.setShiftKeyDown(true);
                    helper.assertTrue(click(q, smith) == Answer.USUAL, "Q's sneaking click goes on to its usual action too");
                    interact(q, smith);
                    helper.assertTrue(trading(q, smith), "and opens trading with the smith, got " + q.containerMenu);
                    helper.assertTrue(conversationOf(p) == withP && !withP.isDone(), "while P's conversation still goes on, got "
                            + withP.outcome());
                    q.setShiftKeyDown(false);
                    helper.assertTrue(click(q, smith) == Answer.BLOCK, "Q's plain click is still taken");
                    helper.assertTrue(engine().scenes().conversationOf(q.getUUID()).isEmpty(), "and starts nothing");
                    helper.assertTrue(p.pick("Just passing through.") == PickResult.ACCEPTED, "after trading, P's pick in chat is "
                            + "accepted");
                    room.succeedWhen(() -> helper.assertTrue(withP.outcome().equals(Optional.of(BarkOutcome.FINISHED)),
                            "and ends P's conversation, got " + withP.outcome()));
                });
            });
        });
    }

    /** A right_click trigger whose file says "sneak_skips": false keeps its NPC held against every click, sneaking or not. */
    @GameTest(maxTicks = 200)
    public void sneakSkipsFalseKeepsItsNpcHeld(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager held = merchant(helper, tagged(room, 1, 1, "trig_held"));
            Client p = room.player("test-trig-held", 2, 2);
            Client q = room.player("test-trig-held-q", 2, 1);
            helper.assertTrue(click(p, held) == Answer.BLOCK, "P's click starts the villager's conversation");
            BarkSceneHandle withP = conversationOf(p);
            p.setShiftKeyDown(true);
            q.setShiftKeyDown(true);
            helper.assertTrue(click(p, held) == Answer.BLOCK, "with sneak_skips false, P's sneaking click is taken");
            helper.assertTrue(click(q, held) == Answer.BLOCK, "and so is Q's");
            helper.assertTrue(conversationOf(p) == withP && !withP.isDone(), "P's conversation goes on, got " + withP.outcome());
            helper.assertTrue(engine().scenes().conversationOf(q.getUUID()).isEmpty(), "and Q's click starts nothing");
            room.succeed();
        });
    }

    /**
     * A conversation that a trigger of another kind started, here a player coming near, holds its NPC as a right-click's does,
     * and its trigger has sneak_skips, as only a right_click trigger's file can turn off: a sneaking click goes by.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aHoldByAnotherKindOfTriggerLetsSneakingClicksBy(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager held = merchant(helper, tagged(room, 1, 1, "trig_near"));
            Client p = room.player("test-near-held", 2, 2);
            Client q = room.player("test-near-held-q", 2, 2);
            away(p, held, 10);
            away(q, held, -10);
            after(helper, room, CHECK, () -> away(p, held, 3));
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(engine().triggers().runningOn(held), "P coming near starts the near trigger's conversation, which "
                        + "holds the villager");
                BarkSceneHandle withP = conversationOf(p);
                away(q, held, -2);
                q.setShiftKeyDown(true);
                helper.assertTrue(click(q, held) == Answer.USUAL, "Q's sneaking click goes on to its usual action");
                q.setShiftKeyDown(false);
                helper.assertTrue(click(q, held) == Answer.BLOCK, "Q's plain click is taken");
                helper.assertTrue(conversationOf(p) == withP && !withP.isDone(), "P's conversation goes on, got " + withP.outcome());
                helper.assertTrue(engine().scenes().conversationOf(q.getUUID()).isEmpty(), "and Q's clicks start nothing");
                room.succeed();
            });
        });
    }

    /** A minute, in ticks: how long what a trigger started waits for a reply at a step with no time limit of its own. */
    private static final int MINUTE = 1200;

    /**
     * The test pack's conversation that waits for a reply at {@code ask}, which has no time limit, or at {@code patient},
     * whose time limit is 2400 ticks, for a player with the shared mark {@code barks_test:patient}.
     */
    private static final Identifier UNANSWERED = test("unanswered");

    private static long tick(GameTestHelper helper) {
        return helper.getLevel().getServer().getTickCount();
    }

    /**
     * Whether the player was offered a reply with this text in chat, as a reader without Barks is: "[text]", which they can
     * click. Replies shown to a player nearby, another test's, come to them too, but can't be clicked.
     */
    private static boolean offered(Client player, String reply) {
        return timesOffered(player, reply) > 0;
    }

    /**
     * Watches a player wait for a reply, from the first tick the test sees one offered to them in chat: {@code meanwhile} is
     * given how long they have waited on each tick, and once they have waited {@code ticks}, {@code then} runs instead, once.
     * The test fails if no reply is offered within 200 ticks. The engine runs after the tests on each tick, so the test sees
     * the replies a tick after the engine's pass that offered them, and what a later pass did a tick late too: what ends
     * 1200 ticks after its replies showed is seen still waiting after 1199 ticks, and ended after 1200.
     */
    private static void whileWaiting(GameTestHelper helper, Room room, Client player, String reply, LongConsumer meanwhile, long ticks,
            Runnable then) {
        long start = tick(helper);
        long[] shownAt = {-1};
        boolean[] done = {false};
        helper.onEachTick(() -> room.run(() -> {
            if (done[0]) {
                return;
            }
            long now = tick(helper);
            if (shownAt[0] < 0) {
                if (offered(player, reply)) {
                    shownAt[0] = now;
                } else {
                    helper.assertTrue(now - start < 200, player.getName().getString() + " has not been offered \"" + reply + "\" in 200 ticks, "
                            + "got " + player.chats());
                }
                return;
            }
            long waited = now - shownAt[0];
            if (waited < ticks) {
                meanwhile.accept(waited);
                return;
            }
            done[0] = true;
            then.run();
        }));
    }

    /**
     * A conversation a right-click started, waiting at a moment with replies and no {@code time_limit}, ends CANCELLED a
     * minute after its replies showed, as no one answered (see {@link #whileWaiting} for the tick the test sees it). It isn't
     * finished, so no finish is recorded and its trigger's {@code hand_off} opens no trading; and its villager is free, so the
     * next right-click fires the trigger again.
     */
    @GameTest(maxTicks = 1500)
    public void anUnansweredTriggersTalkEndsAfterAMinute(GameTestHelper helper) {
        Room room = new Room(helper, 1500);
        room.run(() -> {
            useTestTriggers(helper);
            Villager asker = merchant(helper, tagged(room, 1, 1, "trig_unanswered"));
            Client p = room.player("test-unanswered", 2, 2);
            helper.assertTrue(click(p, asker) == Answer.BLOCK, "the click starts the conversation");
            BarkSceneHandle talk = conversationOf(p);
            whileWaiting(helper, room, p, "This one.", waited -> helper.assertTrue(!talk.isDone(), "the conversation still waits after "
                    + waited + " ticks, got " + talk.outcome()), MINUTE, () -> {
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "after a minute with no answer, it has ended "
                        + "cancelled, got " + talk.outcome());
                helper.assertTrue(room.said(asker).equals(List.of("Well? Which will it be?")), "at ask, got " + room.said(asker));
                helper.assertTrue(!BarkMemory.shared(p).finished(UNANSWERED) && !BarkMemory.of(asker, p).finished(UNANSWERED),
                        "it isn't finished, in P's shared memory or the villager's");
                helper.assertTrue(!trading(p, asker) && asker.getTradingPlayer() == null && villagerTalks(p) == 0, "and its trigger's "
                        + "hand_off opens no trading, got " + p.containerMenu);
                helper.assertTrue(!engine().triggers().runningOn(asker), "the villager is free");
                helper.assertTrue(click(p, asker) == Answer.BLOCK, "so the next click is the trigger's");
                BarkSceneHandle again = conversationOf(p);
                helper.assertTrue(again != talk && engine().sceneOf(BarkSpeaker.of(asker)).equals(Optional.of(again)),
                        "and starts the conversation again");
                room.succeed();
            });
        });
    }

    /** A moment's own time limit, longer than the minute, is kept: a trigger's conversation still waits 1300 ticks on. */
    @GameTest(maxTicks = 1500)
    public void aMomentsLongerTimeLimitOutlastsTheMinute(GameTestHelper helper) {
        Room room = new Room(helper, 1500);
        room.run(() -> {
            useTestTriggers(helper);
            Villager asker = tagged(room, 1, 1, "trig_unanswered");
            Client p = room.player("test-unanswered-patient", 2, 2);
            BarkMemory.shared(p).mark(test("patient")); // so it starts at patient, whose time limit is 2400 ticks
            helper.assertTrue(click(p, asker) == Answer.BLOCK, "the click starts the conversation");
            BarkSceneHandle talk = conversationOf(p);
            whileWaiting(helper, room, p, "This one.", waited -> helper.assertTrue(!talk.isDone(), "the conversation still waits after "
                    + waited + " ticks, got " + talk.outcome()), 1300, () -> {
                helper.assertTrue(room.said(asker).equals(List.of("Take your time.")), "it waits at patient, got " + room.said(asker));
                helper.assertTrue(!talk.isDone() && engine().triggers().runningOn(asker), "1300 ticks on, it still waits, got "
                        + talk.outcome());
                talk.cancel();
                room.succeed();
            });
        });
    }

    /** The same conversation started by {@code /bark talk}, as a command starts it, isn't a trigger's: it has no minute. */
    @GameTest(maxTicks = 1500)
    public void aCommandsTalkHasNoMinute(GameTestHelper helper) {
        Room room = new Room(helper, 1500);
        room.run(() -> {
            useTestTriggers(helper);
            Villager asker = room.villager(1, 1);
            Client p = room.player("test-unans-cmd", 2, 2);
            List<String> answer = BarksMemoryTests.run(helper, "bark talk barks_test:unanswered " + p.getName().getString() + " {asker: \""
                    + asker.getStringUUID() + "\"}");
            helper.assertTrue(answer.equals(List.of("Started barks_test:unanswered for test-unans-cmd")), "/bark talk starts it, "
                    + "got " + answer);
            BarkSceneHandle talk = conversationOf(p);
            whileWaiting(helper, room, p, "This one.", waited -> helper.assertTrue(!talk.isDone(), "the conversation still waits after "
                    + waited + " ticks, got " + talk.outcome()), 1300, () -> {
                helper.assertTrue(room.said(asker).equals(List.of("Well? Which will it be?")), "it waits at ask, got " + room.said(asker));
                helper.assertTrue(!talk.isDone(), "1300 ticks on, it still waits, got " + talk.outcome());
                talk.cancel();
                room.succeed();
            });
        });
    }

    /**
     * A conversation and a scene that a Java trigger builds have the minute too, when they wait for a reply with no time
     * limit, the scene's counted from when its step was reached; but a waiting step that offers no replies, which the mod
     * continues, waits on.
     */
    @GameTest(maxTicks = 1500)
    public void anUnansweredJavaTriggerEndsAfterAMinute(GameTestHelper helper) {
        Room room = new Room(helper, 1500);
        room.run(() -> {
            useTestTriggers(helper);
            Villager talker = tagged(room, 1, 1, "trig_java_unanswered_talk");
            Villager actor = tagged(room, 4, 1, "trig_java_unanswered_scene");
            Villager holder = tagged(room, 7, 1, "trig_java_held_scene");
            Client p = room.player("test-java-unanswered", 3, 3);
            helper.assertTrue(click(p, talker) == Answer.BLOCK, "the first villager's click starts its Java conversation");
            BarkSceneHandle talk = conversationOf(p);
            helper.assertTrue(click(p, actor) == Answer.BLOCK && click(p, holder) == Answer.BLOCK, "and the others' their Java scenes");
            BarkSceneHandle asks = engine().sceneOf(BarkSpeaker.of(actor)).orElseThrow(() -> new AssertionError("a scene holds the actor"));
            BarkSceneHandle holds = engine().sceneOf(BarkSpeaker.of(holder)).orElseThrow(() -> new AssertionError("a scene holds the holder"));
            long[] reached = {-1};
            long[] ended = {-1};
            asks.onWaiting(step -> reached[0] = tick(helper));
            asks.onFinish(outcome -> ended[0] = tick(helper));
            whileWaiting(helper, room, p, "Yes.", waited -> {
                if (waited < MINUTE) {
                    helper.assertTrue(!talk.isDone(), "the conversation still waits after " + waited + " ticks, got " + talk.outcome());
                } else {
                    helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "after a minute with no answer, the "
                            + "Java conversation has ended cancelled, got " + talk.outcome());
                }
            }, 1300, () -> {
                helper.assertTrue(asks.outcome().equals(Optional.of(BarkOutcome.CANCELLED)) && reached[0] >= 0
                        && ended[0] - reached[0] == MINUTE, "and so has the scene asking for a reply, a minute after its step was reached, "
                        + "got " + asks.outcome() + " at " + (ended[0] - reached[0]) + " ticks");
                helper.assertTrue(!holds.isDone() && engine().triggers().runningOn(holder), "the scene waiting with no replies waits "
                        + "on, got " + holds.outcome());
                holds.cancel();
                room.succeed();
            });
        });
    }

    /**
     * A file's scene a trigger started: its first waiting step's own timeout, shorter than the minute, is kept, and the scene
     * goes on; at its second, with replies and no timeout, the minute counts from that step and ends the scene CANCELLED,
     * its last line unsaid.
     */
    @GameTest(maxTicks = 1600)
    public void anUnansweredTriggersSceneEndsAfterAMinute(GameTestHelper helper) {
        Room room = new Room(helper, 1600);
        room.run(() -> {
            useTestTriggers(helper);
            Villager asker = tagged(room, 1, 1, "trig_two_questions");
            Client p = room.player("test-two-questions", 2, 2);
            helper.assertTrue(click(p, asker) == Answer.BLOCK, "the click starts the scene");
            BarkSceneHandle scene = engine().sceneOf(BarkSpeaker.of(asker)).orElseThrow(() -> new AssertionError("a scene holds the asker"));
            Map<String, Long> reached = new ConcurrentHashMap<>();
            List<String> timedOut = new CopyOnWriteArrayList<>();
            long[] ended = {-1};
            scene.onWaiting(step -> reached.put(step, tick(helper)));
            scene.onTimeout(timedOut::add);
            scene.onFinish(outcome -> ended[0] = tick(helper));
            room.succeedWhen(() -> {
                helper.assertTrue(scene.isDone(), "the scene has not ended yet, at its steps " + reached);
                helper.assertTrue(scene.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "it ended cancelled, got " + scene.outcome());
                helper.assertTrue(timedOut.equals(List.of("first")) && reached.containsKey("first") && reached.containsKey("second")
                        && reached.get("second") > reached.get("first") + 100, "its first step's own timeout of 100 ticks ran out, and the "
                        + "scene went on to its second step, got " + timedOut + " at " + reached);
                helper.assertTrue(ended[0] - reached.get("second") == MINUTE, "it ended a minute after its second step was reached, got "
                        + (ended[0] - reached.get("second")) + " ticks");
                helper.assertTrue(room.said(asker).equals(List.of("First question.", "Second question.")), "its last line is never said, "
                        + "got " + room.said(asker));
                helper.assertTrue(!engine().triggers().runningOn(asker), "and the villager is free");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void sneakingSkips(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            Villager guard = tagged(room, 4, 1, "trig_sneak");
            Client p = room.player("test-trig-sneak", 2, 2);
            p.setShiftKeyDown(true);
            helper.assertTrue(click(p, smith) == Answer.USUAL, "a sneaking click on the smith is as usual");
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isEmpty(), "and starts nothing");
            helper.assertTrue(click(p, guard) == Answer.BLOCK, "a trigger with sneak_skips false takes a sneaking click");
            helper.assertTrue(room.said(guard).equals(List.of("Not so fast.")), "and plays, got " + room.said(guard));
            room.succeed();
        });
    }

    @GameTest(maxTicks = 300)
    public void handOffAtTheEnd(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = merchant(helper, room.smith(1, 1));
            Client p = room.player("test-trig-wares", 2, 2);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "the click starts the smith's conversation");
            BarkSceneHandle talk = conversationOf(p);
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Show me your wares") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the talk has not ended yet, got " + talk.outcome());
                helper.assertTrue(trading(p, smith), "the hand-off opens trading with the smith, got " + p.containerMenu);
                helper.assertTrue(villagerTalks(p) == 1, "with one interaction, got " + villagerTalks(p));
            });
        });
    }

    @GameTest(maxTicks = 300)
    public void noHandOffOutOfReach(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = merchant(helper, room.smith(1, 1));
            Client p = room.player("test-trig-wares-far", 2, 2);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "the click starts the smith's conversation");
            BarkSceneHandle talk = conversationOf(p);
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    // Ten blocks from the smith: out of reach, though still within talking distance.
                    p.snapTo(smith.position().add(10, 0, 0));
                    helper.assertTrue(p.pick("Show me your wares") == PickResult.ACCEPTED, "P has not been shown the smith's replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the talk has not ended yet, got " + talk.outcome());
                helper.assertTrue(villagerTalks(p) == 0, "out of reach, the click's usual action isn't done, got " + villagerTalks(p));
                helper.assertTrue(!trading(p, smith) && smith.getTradingPlayer() == null, "and nothing opens, got " + p.containerMenu);
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aHandOffLineGoesStraightOn(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager merchant = tagged(room, 1, 1, "trig_handoff_line");
            Client p = room.player("test-trig-welcome", 2, 2);
            helper.assertTrue(click(p, merchant) == Answer.USUAL, "a line trigger with hand_off leaves the click to its usual action");
            helper.assertTrue(room.said(merchant).equals(List.of("Welcome!")), "and says its line, got " + room.said(merchant));
            room.succeed();
        });
    }

    @GameTest(maxTicks = 300)
    public void aTriggersOwnHandOffAtTheEnd(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager finished = merchant(helper, tagged(room, 1, 1, "trig_handoff_talk"));
            Villager cancelled = merchant(helper, tagged(room, 6, 1, "trig_handoff_talk"));
            Client p = room.player("test-trig-trade-after", 2, 2);
            Client q = room.player("test-trig-trade-cancel", 7, 2);
            helper.assertTrue(click(p, finished) == Answer.BLOCK, "P's click starts the conversation");
            helper.assertTrue(click(q, cancelled) == Answer.BLOCK, "and so does Q's");
            BarkSceneHandle withP = conversationOf(p);
            BarkSceneHandle withQ = conversationOf(q);
            withQ.cancel();
            helper.assertTrue(withQ.outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "Q's is cancelled, got " + withQ.outcome());
            helper.assertTrue(!trading(q, cancelled), "and doesn't hand off, got " + q.containerMenu);
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    helper.assertTrue(p.pick("Just passing through.") == PickResult.ACCEPTED, "P has not been shown the replies yet");
                    picked[0] = true;
                }
                helper.assertTrue(withP.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "P's has not ended yet, got " + withP.outcome());
                helper.assertTrue(trading(p, finished), "a reply without hand_off ends it, and the trigger's own hands off, got "
                        + p.containerMenu);
                helper.assertTrue(!trading(q, cancelled) && cancelled.getTradingPlayer() == null && villagerTalks(q) == 0,
                        "Q never trades, got " + q.containerMenu);
            });
        });
    }

    /** 0.11's fallback: a player whose client has no Barks talks in chat, the replies sent as clickable text. */
    @GameTest(maxTicks = 300)
    public void aPlayerWithoutBarksCanTalk(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            Client p = room.player("test-trig-no-barks", 2, 2, BarksProtocol.NONE);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "the click of a player without Barks starts the smith's conversation");
            BarkSceneHandle talk = conversationOf(p);
            boolean[] picked = {false};
            room.succeedWhen(() -> {
                if (!picked[0]) {
                    // P's own replies are the ones that can be clicked: another player's, shown nearby, can't.
                    List<Component> replies = p.chats().stream().filter(chat -> chat.getSiblings().stream()
                            .anyMatch(part -> part.getStyle().getClickEvent() instanceof ClickEvent.RunCommand)).toList();
                    helper.assertTrue(replies.size() == 1, "P has not been sent the smith's replies in chat yet, got " + p.chats());
                    helper.assertTrue(saidInChat(p, smith, "Hello, stranger."), "the smith's greeting comes in chat, got " + p.chats());
                    Component message = replies.getFirst();
                    helper.assertTrue(message.getString().equals("[Show me your wares] [Need a hand at the forge?] [Just passing through.]"),
                            "the replies in order, got " + message.getString());
                    List<Component> parts = message.getSiblings().stream().filter(part -> part.getString().startsWith("[")).toList();
                    for (int i = 0; i < parts.size(); i++) {
                        helper.assertTrue(parts.get(i).getStyle().getClickEvent() instanceof ClickEvent.RunCommand run
                                && run.command().matches("/bark reply -?\\d+ " + i), "reply " + i + " runs /bark reply, got "
                                + parts.get(i).getStyle().getClickEvent());
                    }
                    helper.assertTrue(p.pick("Just passing through.") == PickResult.ACCEPTED, "a click in chat picks");
                    picked[0] = true;
                }
                helper.assertTrue(talk.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "the talk has not ended yet, got " + talk.outcome());
            });
        });
    }

    /** The hand-off calls interactOn, which no UseEntityCallback sees: it can't start the trigger again. */
    @GameTest(maxTicks = 200)
    public void interactOnDoesNotReenterTheTrigger(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = merchant(helper, room.smith(1, 1));
            Client p = room.player("test-trig-interact-on", 2, 2);
            RightClicks.clear();
            p.interactOn(smith, InteractionHand.MAIN_HAND, Vec3.ZERO);
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isEmpty(), "interactOn starts no conversation");
            helper.assertTrue(!engine().triggers().runningOn(smith) && room.said(smith).isEmpty(), "and the smith plays nothing");
            helper.assertTrue(trading(p, smith), "it does the usual action, got " + p.containerMenu);
            p.closeContainer();
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "yet smith_talk could fire: a click starts it");
            room.succeed();
        });
    }

    /** A mod's fake player, as automation uses, never fires a right-click trigger: the Fabric glue passes its click on. */
    @GameTest(maxTicks = 200)
    public void aFakePlayerFiresNoTrigger(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            FakePlayer fake = FakePlayer.get(helper.getLevel());
            fake.snapTo(helper.absoluteVec(new Vec3(2, 2, 2)));
            RightClicks.clear();
            InteractionResult result = UseEntityCallback.EVENT.invoker().interact(fake, helper.getLevel(), InteractionHand.MAIN_HAND, smith,
                    new EntityHitResult(smith));
            Optional<BarkSceneHandle> started = engine().scenes().conversationOf(fake.getUUID());
            started.ifPresent(BarkSceneHandle::cancel);
            helper.assertTrue(result == InteractionResult.PASS, "a fake player's click passes, got " + result);
            helper.assertTrue(started.isEmpty() && room.said(smith).isEmpty(), "and starts nothing");
            Client p = room.player("test-trig-not-fake", 2, 1);
            RightClicks.clear();
            InteractionResult real = UseEntityCallback.EVENT.invoker().interact(p, helper.getLevel(), InteractionHand.MAIN_HAND, smith,
                    new EntityHitResult(smith));
            helper.assertTrue(real != InteractionResult.PASS, "a player's click on the smith is taken, got " + real);
            room.succeed();
        });
    }

    /**
     * How often each player is checked for coming near and walking into places, in ticks, as the ticker checks them: a player
     * put somewhere on one tick has been checked there by this many ticks later.
     */
    private static final int CHECK = 10;

    /**
     * The lines each entity and point listened for heard (see {@link #hearing}): by the entity's UUID, which a player's
     * screen spots are heard under too, or by the point's speaker.
     */
    private static final Map<Object, List<Heard>> HEARD = new ConcurrentHashMap<>();

    /**
     * A line an entity or a point heard: said over the entity's head or at the point, or on the screen of a player.
     *
     * @param speaker who said it
     * @param text its text
     * @param handle its handle
     */
    private record Heard(BarkSpeaker speaker, String text, BarkHandle handle) {}

    // Registered once for the whole run, as listeners are global.
    static {
        BarkEvents.registerStarted(line -> {
            BarkSpeaker speaker = line.speaker();
            Object hearer = speaker.screen().<Object>map(BarkSpeaker.Screen::player).or(() -> speaker.entity().map(Entity::getUUID))
                    .orElse(speaker);
            List<Heard> heard = HEARD.get(hearer);
            if (heard != null) {
                heard.add(new Heard(speaker, line.bark().text().getString(), line.handle()));
            }
        });
    }

    /**
     * Keeps the lines that start over an entity's head from now on, and for a player those on their screen too, whoever the
     * player respawns as.
     */
    private static <E extends Entity> E hearing(E entity) {
        HEARD.put(entity.getUUID(), new CopyOnWriteArrayList<>());
        return entity;
    }

    /** Keeps the lines that start at a point from now on: the point's speaker. */
    private static BarkSpeaker hearing(BarkSpeaker point) {
        HEARD.put(point, new CopyOnWriteArrayList<>());
        return point;
    }

    /** The lines an entity listened for heard, in order. */
    private static List<Heard> heard(Entity entity) {
        return List.copyOf(HEARD.get(entity.getUUID()));
    }

    private static List<String> heardTexts(Entity entity) {
        return heard(entity).stream().map(Heard::text).toList();
    }

    /** The texts of the lines a point listened for heard, in order. */
    private static List<String> heardTexts(BarkSpeaker point) {
        return HEARD.get(point).stream().map(Heard::text).toList();
    }

    /** Ends the lines a player heard, so a trigger firing again says its line anew rather than leaving its own to finish. */
    private static void endHeard(ServerPlayer player) {
        heard(player).forEach(heard -> heard.handle().cancel());
    }

    /** Runs a step of a test after a delay: a step that fails ends the room. */
    private static void after(GameTestHelper helper, Room room, int ticks, Runnable step) {
        helper.runAfterDelay(ticks, () -> room.run(step));
    }

    /** Puts a player this many blocks east of an NPC, at its height: west for a negative number. */
    private static void away(ServerPlayer player, Entity npc, double blocks) {
        player.snapTo(npc.position().add(blocks, 0, 0));
    }

    /** Puts an entity at this height, over where it stands. */
    private static void up(Entity entity, double y) {
        entity.snapTo(entity.getX(), y, entity.getZ());
    }

    /** The text of the test pack's {@code ruins}. */
    private static final String RUINS = "The old ruins. Something stirs below.";

    @GameTest(maxTicks = 200, padding = ROOM)
    public void nearFiresOnArrival(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager greeter = tagged(room, 1, 1, "greeter");
            Client p = room.player("test-near-arrive", 2, 2);
            away(p, greeter, 10);
            // The first check after P joins only records where P is, so P comes near once it has.
            after(helper, room, CHECK, () -> away(p, greeter, 3));
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(room.said(greeter).equals(List.of("Well met.")), "within a check of P coming within 5 blocks, the "
                        + "greeter greets P once, got " + room.said(greeter));
                helper.assertTrue(!remembered(test("greeter"), greeter, p), "with neither once nor wait, the firing isn't remembered");
            });
            after(helper, room, 2 * CHECK + 60, () -> {
                helper.assertTrue(room.said(greeter).equals(List.of("Well met.")), "P staying 60 ticks isn't greeted again, got "
                        + room.said(greeter));
                room.succeed();
            });
        });
    }

    @GameTest(maxTicks = 200, padding = ROOM)
    public void nearRearmsBeyondTheMargin(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_near_again");
            Client p = room.player("test-near-rearm", 2, 2);
            away(p, villager, 10);
            after(helper, room, CHECK, () -> away(p, villager, 3));
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(room.said(villager).equals(List.of("Hello again.")), "P coming within 5 blocks fires it, got "
                        + room.said(villager));
                Barks.stop(villager); // so firing again says the line anew, rather than leaving this one to finish
                away(p, villager, 6);
            });
            after(helper, room, 3 * CHECK, () -> away(p, villager, 3));
            after(helper, room, 4 * CHECK, () -> {
                helper.assertTrue(room.said(villager).equals(List.of("Hello again.")), "6 blocks is within the 2 beyond its distance: "
                        + "back at 3, it doesn't fire again, got " + room.said(villager));
                away(p, villager, 8);
            });
            after(helper, room, 5 * CHECK, () -> away(p, villager, 3));
            after(helper, room, 6 * CHECK, () -> {
                helper.assertTrue(room.said(villager).equals(List.of("Hello again.", "Hello again.")), "8 blocks is beyond them: back "
                        + "at 3, it fires again, got " + room.said(villager));
                room.succeed();
            });
        });
    }

    /**
     * Two players come near an NPC whose trigger starts a conversation, a check apart at most. The first checked talks with
     * it, and the other's arrival finds it busy: that arrival counts, so it isn't greeted once the NPC is free while it stays.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void nearIsPerPlayer(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager host = tagged(room, 1, 1, "trig_near_talk");
            Client p = room.player("test-near-each-p", 2, 2);
            Client q = room.player("test-near-each-q", 2, 2);
            Map<Client, Integer> side = Map.of(p, 1, q, -1); // P comes from the east, Q from the west
            side.forEach((player, east) -> away(player, host, 10 * east));
            List<Client> talkingFirst = new ArrayList<>(); // the one talking, then the other
            after(helper, room, CHECK, () -> side.forEach((player, east) -> away(player, host, 3 * east)));
            after(helper, room, 2 * CHECK, () -> {
                Optional<BarkSceneHandle> withP = engine().scenes().conversationOf(p.getUUID());
                Optional<BarkSceneHandle> withQ = engine().scenes().conversationOf(q.getUUID());
                helper.assertTrue(withP.isPresent() != withQ.isPresent(), "one of them talks with the host and the other doesn't, got "
                        + withP + " and " + withQ);
                talkingFirst.addAll(withP.isPresent() ? List.of(p, q) : List.of(q, p));
                helper.assertTrue(engine().triggers().runningOn(host), "the trigger's conversation holds the host");
                withP.or(() -> withQ).orElseThrow().cancel();
                helper.assertTrue(!engine().triggers().runningOn(host), "and once it's cancelled, the host is free");
            });
            after(helper, room, 4 * CHECK, () -> {
                for (Client player : talkingFirst) {
                    helper.assertTrue(engine().scenes().conversationOf(player.getUUID()).isEmpty(), "staying near the free host, "
                            + player.getName().getString() + " isn't greeted again: their arrival counted, busy host or not");
                }
                Client other = talkingFirst.get(1);
                away(other, host, 10 * side.get(other));
            });
            after(helper, room, 5 * CHECK, () -> {
                Client other = talkingFirst.get(1);
                away(other, host, 3 * side.get(other));
            });
            after(helper, room, 6 * CHECK, () -> {
                Client other = talkingFirst.get(1);
                helper.assertTrue(engine().scenes().conversationOf(other.getUUID()).isPresent(), "coming near again, "
                        + other.getName().getString() + " gets their conversation");
                helper.assertTrue(engine().triggers().runningOn(host), "with the host");
                room.succeed();
            });
        });
    }

    /**
     * A spectator, who watches unseen, is checked but fires nothing, as their right-click fires nothing: coming near as one
     * counts, so turning player again there doesn't fire either.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aSpectatorFiresNothing(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager watched = tagged(room, 1, 1, "trig_near_watched");
            Client p = room.player("test-near-spectator", 2, 2);
            p.setGameMode(GameType.SPECTATOR);
            away(p, watched, 10);
            after(helper, room, CHECK, () -> away(p, watched, 3));
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(room.said(watched).isEmpty(), "a spectator coming near fires nothing, got " + room.said(watched));
                p.setGameMode(GameType.SURVIVAL);
            });
            after(helper, room, 3 * CHECK, () -> {
                helper.assertTrue(room.said(watched).isEmpty(), "nor does turning player again near it, got " + room.said(watched));
                away(p, watched, 10);
            });
            after(helper, room, 4 * CHECK, () -> away(p, watched, 3));
            after(helper, room, 5 * CHECK, () -> {
                helper.assertTrue(room.said(watched).equals(List.of("I see you.")), "coming near as a player does, got "
                        + room.said(watched));
                room.succeed();
            });
        });
    }

    /**
     * Each NPC a player comes near in one check is an event of its own, so three greeters would greet in chorus. With
     * {@code "shared": true} and a {@code wait}, the first to greet writes the firing to the player's shared memory and the
     * others see the wait: one greeting from the market, and none more while the player stays.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aSharedWaitIsOneGreetingFromMany(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            List<Villager> market = List.of(tagged(room, 1, 1, "trig_near_market"), tagged(room, 3, 1, "trig_near_market"),
                    tagged(room, 5, 1, "trig_near_market"));
            Villager middle = market.get(1);
            Client p = room.player("test-near-market", 2, 2);
            away(p, middle, 12);
            // Two blocks south of the middle one: within 5 blocks of all three at once.
            after(helper, room, CHECK, () -> p.snapTo(middle.position().add(0, 0, 2)));
            Runnable once = () -> {
                List<List<String>> said = market.stream().map(room::said).toList();
                helper.assertTrue(said.stream().mapToInt(List::size).sum() == 1 && said.contains(List.of("Welcome to the market.")),
                        "coming near three greeters in one check, one of them greets P, got " + said);
                helper.assertTrue(fired(MemoryScope.shared(p), test("market_greeting")).isPresent(), "remembered in P's shared memory");
            };
            after(helper, room, 2 * CHECK, once);
            after(helper, room, 2 * CHECK + 60, () -> {
                once.run();
                room.succeed();
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aPlaceFiresOnTheWayIn(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Identifier ruins = test("ruins");
            Identifier once = test("ruins_once");
            helper.assertTrue(Definitions.current().trigger(ruins).isPresent(), "the test pack has barks_test:ruins");
            Client p = hearing(room.player("test-place-in", 2, 2));
            Client q = hearing(room.player("test-place-once", 4, 2));
            double floor = p.getY();
            // The first check after joining only records where each is, so each goes in once it has.
            after(helper, room, CHECK, () -> {
                up(p, 105);
                up(q, 125);
            });
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(heardTexts(p).equals(List.of(RUINS)), "within a check of P's feet going into its box, ruins "
                        + "fires, got " + heardTexts(p));
                helper.assertTrue(fired(MemoryScope.shared(p), ruins).isEmpty(), "with neither once nor wait, P's shared memory doesn't "
                        + "remember it, though it has no NPC");
                helper.assertTrue(heardTexts(q).equals(List.of("Only the first time.")), "a once place fires the first time, got "
                        + heardTexts(q));
                helper.assertTrue(fired(MemoryScope.shared(q), once).isPresent(), "and Q's shared memory holds its fired");
                endHeard(p);
                endHeard(q);
            });
            after(helper, room, 4 * CHECK, () -> {
                helper.assertTrue(heardTexts(p).equals(List.of(RUINS)), "staying in, P isn't told again, got " + heardTexts(p));
                up(p, floor);
                up(q, floor);
            });
            after(helper, room, 5 * CHECK, () -> {
                up(p, 105);
                up(q, 125);
            });
            after(helper, room, 6 * CHECK, () -> {
                helper.assertTrue(heardTexts(p).equals(List.of(RUINS, RUINS)), "leaving and coming back, it fires again, got "
                        + heardTexts(p));
                helper.assertTrue(heardTexts(q).equals(List.of("Only the first time.")), "but the once place doesn't, got "
                        + heardTexts(q));
                room.succeed();
            });
        });
    }

    /**
     * A place by biome and dimension, in the test level: a flat desert in the overworld. Its {@code structures} aren't
     * tested: a structure is somewhere only once world generation has recorded its start in the chunks, which neither placing
     * a template nor {@code /place structure} does, so no structure can be put around a game test.
     */
    @GameTest(maxTicks = 200)
    public void aPlaceByStructureAndBiome(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Client desert = hearing(room.player("test-place-desert", 2, 2));
            Client plains = hearing(room.player("test-place-plains", 4, 2));
            Client nether = hearing(room.player("test-place-nether", 6, 2));
            helper.assertTrue(helper.getLevel().dimension() == Level.OVERWORLD, "the test level is the overworld");
            helper.assertTrue(helper.getLevel().getBiome(BlockPos.containing(desert.getX(), 185, desert.getZ())).is(Biomes.DESERT),
                    "and desert, where the first player goes");
            after(helper, room, CHECK, () -> {
                up(desert, 185);
                up(plains, 205);
                up(nether, 225);
            });
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(heardTexts(desert).equals(List.of("Sand as far as I can see.")), "a place in the desert in the "
                        + "overworld fires, got " + heardTexts(desert));
                helper.assertTrue(heardTexts(plains).isEmpty(), "a place in plains doesn't, in the desert, got " + heardTexts(plains));
                helper.assertTrue(heardTexts(nether).isEmpty(), "nor a place in the nether, in the overworld, got " + heardTexts(nether));
                room.succeed();
            });
        });
    }

    /**
     * Who says a place's line: ruins' screen spot, the player for a {@code "speaker": "player"} place, and for a place with
     * {@code who} the nearest free match within its distance, passing over a nearer one busy in a scene, whose memory of the
     * player keeps the firing of its {@code wait}.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void placeSpeakers(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Client narrated = hearing(room.player("test-place-screen", 2, 2));
            Client thinker = hearing(room.player("test-place-thoughts", 4, 2));
            Client guided = room.player("test-place-guided", 6, 2);
            // Three guides wait in ruins_guide's band, east of where the guided player goes in, 1, 3 and 6 blocks away.
            List<Villager> guides = new ArrayList<>();
            for (int blocks : List.of(1, 3, 6)) {
                Villager guide = tagged(room, 6, 2, "trig_place_guide");
                guide.setNoGravity(true);
                guide.snapTo(guided.getX() + blocks, 165, guided.getZ());
                guides.add(guide);
            }
            Villager busy = guides.get(0);
            Villager nearestFree = guides.get(1);
            Villager farther = guides.get(2);
            BarkSceneHandle scene = Barks.play(BarkScene.builder().then(busy, Bark.of(Component.literal("One moment.")).duration(400).build())
                    .build());
            after(helper, room, CHECK, () -> {
                up(narrated, 105);
                up(thinker, 145);
                up(guided, 165);
            });
            after(helper, room, 2 * CHECK, () -> {
                List<Heard> onScreen = heard(narrated);
                helper.assertTrue(onScreen.size() == 1 && onScreen.getFirst().text().equals(RUINS), "ruins' line plays, got "
                        + heardTexts(narrated));
                helper.assertTrue(onScreen.getFirst().speaker().screen().equals(Optional.of(new BarkSpeaker.Screen(narrated.getUUID(),
                        0.5f, 0.2f))), "on the player's screen, at its spot, got " + onScreen.getFirst().speaker());
                List<Heard> thoughts = heard(thinker);
                helper.assertTrue(thoughts.size() == 1 && thoughts.getFirst().text().equals("I've been here before.")
                        && thoughts.getFirst().speaker().entity().equals(Optional.of(thinker)), "a player speaker's line is over the "
                        + "player, got " + thoughts);
                helper.assertTrue(room.said(nearestFree).equals(List.of("Watch your step.")), "a place with who plays through the "
                        + "nearest free match, got " + room.said(nearestFree));
                helper.assertTrue(room.said(busy).equals(List.of("One moment.")) && !scene.isDone(), "not the nearer one in a scene, "
                        + "which goes on, got " + room.said(busy) + " and " + scene.outcome());
                helper.assertTrue(room.said(farther).isEmpty(), "nor a farther one, got " + room.said(farther));
                helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(nearestFree), guided), test("ruins_guide")).isPresent(),
                        "with a wait, the firing is in the guide's memory of the player");
                helper.assertTrue(fired(MemoryScope.shared(guided), test("ruins_guide")).isEmpty(), "not in their shared memory");
                room.succeed();
            });
        });
    }

    /**
     * A place with no NPC that starts a conversation with one NPC: "this NPC" in the conversation is that NPC, the smith filled
     * nearest the player, so a smith who has met the player says "Back again?".
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aPlacesConversationReadsItsOneNpc(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Client p = room.player("test-place-smithy", 2, 2);
            // The smith waits in smithy's band, two blocks east of where P goes in.
            Villager smith = room.smith(4, 2);
            smith.setNoGravity(true);
            smith.snapTo(p.getX() + 2, 245, p.getZ());
            MemoryScope.of(BarkSpeaker.of(smith), p).update(Memory::withMet);
            after(helper, room, CHECK, () -> up(p, 245));
            room.succeedWhen(() -> helper.assertTrue(room.said(smith).equals(List.of("Back again?")), "the smith, who has met P, has "
                    + "not said \"Back again?\" yet, got " + room.said(smith)));
        });
    }

    /**
     * Review Focus 3: a player who is put in a place, not walking in, isn't entering it. One changes dimension into it (as
     * the Fabric glue tells the triggers, with {@code arrived}), one respawns into it and one joins standing in it: nothing
     * fires for them until they leave and come back.
     */
    @GameTest(maxTicks = 200)
    public void arrivingByJoinOrTeleportDoesNotFire(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Client teleported = hearing(room.player("test-arrive-teleport", 2, 2));
            Client dying = hearing(room.player("test-arrive-respawn", 4, 2));
            List<ServerPlayer> arrived = new ArrayList<>();
            // Each was checked outside ruins' box; now each is put in it without walking in.
            after(helper, room, CHECK, () -> {
                up(teleported, 105);
                engine().triggers().arrived(teleported);
                // A player can't be hurt until their client says it has loaded the world, as a real one does after joining.
                dying.connection.handleAcceptPlayerLoad(new ServerboundPlayerLoadedPacket());
                dying.kill(helper.getLevel());
                ServerPlayer respawned = helper.getLevel().getServer().getPlayerList().respawn(dying, false, Entity.RemovalReason.KILLED);
                room.respawned(dying, respawned);
                up(respawned, 105);
                Client joined = hearing(room.player("test-arrive-join", 6, 2));
                up(joined, 105);
                arrived.addAll(List.of(teleported, respawned, joined));
            });
            after(helper, room, 3 * CHECK, () -> {
                for (ServerPlayer player : arrived) {
                    helper.assertTrue(heardTexts(player).isEmpty(), "two checks in the box, nothing has fired for "
                            + player.getName().getString() + ", got " + heardTexts(player));
                    up(player, 90);
                }
            });
            after(helper, room, 4 * CHECK, () -> arrived.forEach(player -> up(player, 105)));
            after(helper, room, 5 * CHECK, () -> {
                for (ServerPlayer player : arrived) {
                    helper.assertTrue(heardTexts(player).equals(List.of(RUINS)), "leaving and coming back, ruins fires for "
                            + player.getName().getString() + ", got " + heardTexts(player));
                }
                room.succeed();
            });
        });
    }

    /** The text of the test pack's {@code guard_hurt}. */
    private static final String GUARD_HURT = "Hey! Watch it!";

    /** Hurts an entity by a player's blow: the trigger has the player. */
    private static void hitBy(GameTestHelper helper, ServerPlayer player, LivingEntity entity) {
        entity.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(player), 1);
    }

    /** Hurts an entity as a cactus does: no player dealt the blow. */
    private static void pricked(GameTestHelper helper, LivingEntity entity) {
        entity.hurtServer(helper.getLevel(), helper.getLevel().damageSources().cactus(), 1);
    }

    @GameTest(maxTicks = 200)
    public void aHurtLineByAPlayerAndByAnythingElse(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            helper.assertTrue(Definitions.current().trigger(test("guard_hurt")).isPresent(), "the test pack has barks_test:guard_hurt");
            Villager hit = tagged(room, 1, 1, "guard");
            Villager pricked = tagged(room, 3, 1, "guard");
            Villager checkedHit = tagged(room, 5, 1, "trig_hurt_checked");
            Villager checkedPricked = tagged(room, 7, 1, "trig_hurt_checked");
            Villager waitHit = tagged(room, 9, 1, "trig_hurt_wait");
            Client p = room.player("test-hurt-by", 4, 3);
            hitBy(helper, p, hit);
            helper.assertTrue(room.said(hit).equals(List.of(GUARD_HURT)), "a guard P hits says guard_hurt's line, got " + room.said(hit));
            helper.assertTrue(!remembered(test("guard_hurt"), hit, p), "with neither once nor wait, its firing isn't remembered");
            hitBy(helper, p, waitHit);
            helper.assertTrue(room.said(waitHit).equals(List.of("Not again!")), "a villager P hits says hurt_wait's line, got "
                    + room.said(waitHit));
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(waitHit), p), test("hurt_wait")).equals(Optional.of(gameTime(helper))),
                    "and that trigger, with a wait, has P: the villager's memory of P has it fired now");
            pricked(helper, pricked);
            helper.assertTrue(room.said(pricked).equals(List.of(GUARD_HURT)), "a guard a cactus pricks says it too, got " + room.said(pricked));
            hitBy(helper, p, checkedHit);
            helper.assertTrue(room.said(checkedHit).equals(List.of("Was that you?")), "a hurt trigger whose check needs a player fires "
                    + "for P's blow, got " + room.said(checkedHit));
            pricked(helper, checkedPricked);
            helper.assertTrue(room.said(checkedPricked).isEmpty(), "but not for a cactus: with no player its checks don't hold, got "
                    + room.said(checkedPricked));
            room.succeed();
        });
    }

    /**
     * Review Focus 4: a mob with a hurt line hit on every tick, as one standing in fire is. Its damage cooldown is cleared
     * before each hit, so each hurts it in full and reaches Barks. The line starts once, and no hit cuts it short.
     */
    @GameTest(maxTicks = 200)
    public void aHurtLineIsNotRestartedByEveryHit(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager guard = hearing(tagged(room, 1, 1, "guard"));
            float health = guard.getHealth();
            int[] hits = {0};
            helper.onEachTick(() -> {
                if (hits[0] < 40) {
                    guard.damageCooldownTime = 0;
                    guard.hurtServer(helper.getLevel(), helper.getLevel().damageSources().cactus(), 0.25f);
                    hits[0]++;
                }
            });
            room.succeedWhen(() -> {
                helper.assertTrue(hits[0] == 40, "40 ticks of hits haven't been dealt yet, got " + hits[0]);
                helper.assertTrue(guard.getHealth() == health - 10, "every hit hurt the guard, got its health " + guard.getHealth()
                        + " from " + health);
                List<Heard> lines = heard(guard);
                helper.assertTrue(lines.size() == 1 && lines.getFirst().text().equals(GUARD_HURT), "the line started once, got "
                        + heardTexts(guard));
                helper.assertTrue(lines.getFirst().handle().outcome().isEmpty(), "and shows still: no hit ended it, got "
                        + lines.getFirst().handle().outcome());
            });
        });
    }

    /** A guard hurt in a scene that is interrupted when hurt: the scene's interruption plays, as in 0.10, and the hurt trigger is skipped. */
    @GameTest(maxTicks = 200)
    public void hurtDuringASceneIsTheScenes(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager guard = tagged(room, 1, 1, "guard");
            String watch = "All quiet on the wall.";
            BarkSceneHandle scene = Barks.play(BarkScene.builder().then(guard, Bark.of(Component.literal(watch)).duration(200).build())
                    .interruption(BarkInterruption.cutOff().thenSay(Bark.of(Component.literal("Ow!")).build())).interruptWhenHurt().build());
            boolean[] hurt = {false};
            room.succeedWhen(() -> {
                if (!hurt[0]) {
                    helper.assertTrue(room.said(guard).equals(List.of(watch)), "the scene's line has not started yet, got " + room.said(guard));
                    pricked(helper, guard);
                    hurt[0] = true;
                }
                helper.assertTrue(room.said(guard).equals(List.of(watch, "Ow!")), "the scene's interruption has the guard react, "
                        + "and guard_hurt says nothing: got " + room.said(guard));
                helper.assertTrue(!scene.isDone(), "the scene carries on, got " + scene.outcome());
            });
        });
    }

    /**
     * A guard hurt in a scene whose interruption ends it at once: the shared scene held the guard as it was hit, so its hurt
     * trigger is skipped, as in 0.17, though the scene is over by the time the triggers would be asked.
     */
    @GameTest(maxTicks = 200)
    public void hurtThatEndsASceneIsStillTheScenes(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager guard = tagged(room, 1, 1, "guard");
            String watch = "All quiet on the wall.";
            BarkSceneHandle scene = Barks.play(BarkScene.builder().then(guard, Bark.of(Component.literal(watch)).duration(200).build())
                    .interruption(BarkInterruption.cutOff().thenEnd()).interruptWhenHurt().build());
            List<String> saidToIt = new CopyOnWriteArrayList<>();
            BarkEvents.Registration listening = sayingTo(guard, saidToIt);
            long[] hurtAt = {-1};
            helper.onEachTick(() -> {
                if (hurtAt[0] < 0 && room.said(guard).equals(List.of(watch))) {
                    pricked(helper, guard);
                    hurtAt[0] = gameTime(helper);
                }
            });
            room.succeedWhen(() -> {
                helper.assertTrue(hurtAt[0] >= 0 && gameTime(helper) >= hurtAt[0] + 20, "the guard hasn't been hurt 20 ticks ago yet");
                listening.unregister();
                helper.assertTrue(scene.outcome().equals(Optional.of(BarkOutcome.INTERRUPTED)), "the interruption ended the scene, got "
                        + scene.outcome());
                helper.assertTrue(saidToIt.isEmpty() && room.said(guard).equals(List.of(watch)), "and guard_hurt says nothing: the scene "
                        + "held the guard as it was hit, got " + saidToIt + " said to it and " + room.said(guard) + " shown");
            });
        });
    }

    @GameTest(maxTicks = 200)
    public void aDeathLineFromWhereItDied(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager dying = tagged(room, 1, 1, "trig_death");
            dying.addTag("guard"); // a hurt line too, which the blow that kills it doesn't bring on
            Client p = room.player("test-death", 2, 2);
            BarkSpeaker eyes = hearing(BarkSpeaker.at(helper.getLevel(), dying.getEyePosition()));
            // A line said to a dead villager never starts, so its hurt line would never show: what is said to it is kept as
            // it is said.
            List<String> saidToIt = new CopyOnWriteArrayList<>();
            BarkEvents.Registration listening = sayingTo(dying, saidToIt);
            try {
                dying.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(p), 1000);
                helper.assertTrue(dying.isDeadOrDying(), "P's blow kills the villager");
                helper.assertTrue(heardTexts(eyes).equals(List.of("Avenge me...")), "its last words are said from a point at its eyes, "
                        + "got " + heardTexts(eyes));
                helper.assertTrue(room.said(dying).isEmpty(), "and the villager itself says nothing, not even its hurt line, got "
                        + room.said(dying));
                helper.assertTrue(saidToIt.isEmpty(), "the blow that kills it doesn't fire its hurt trigger at all: no line is said to "
                        + "the villager, got " + saidToIt);
                // Fabric's after-damage event skips an entity the blow killed. Told of the blow anyway, as a loader that reports
                // every blow would tell it, the engine still fires no hurt trigger for it.
                engine().hurt(dying, p);
                helper.assertTrue(saidToIt.isEmpty(), "nor does the engine, told of the killing blow as damage: still no line is said "
                        + "to it, got " + saidToIt);
            } finally {
                listening.unregister();
            }
            room.succeed();
        });
    }

    /**
     * A death line plays however the NPC was held as it died: in a shared scene, and in its killer's private copy. The line is
     * said from a point at its eyes, which neither holds, so holding it back would keep nothing safe.
     */
    @GameTest(maxTicks = 200)
    public void aDeathLinePlaysThroughASceneAndTheKillersCopy(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager inScene = tagged(room, 1, 1, "trig_death");
            Villager inCopy = tagged(room, 4, 1, "trig_death");
            Client p = room.player("test-death-held", 2, 2);
            BarkSceneHandle scene = Barks.play(BarkScene.builder()
                    .then(inScene, Bark.of(Component.literal("On guard.")).duration(200).build()).build());
            BarkSceneHandle copy = Barks.play(BarkScene.builder().perPlayer()
                    .then(inCopy, Bark.of(Component.literal("Just between us.")).duration(200).build()).build(), p);
            helper.assertTrue(engine().scenes().isClaimedShared(BarkSpeaker.of(inScene)) && !scene.isDone(),
                    "the shared scene holds the first villager, got " + scene.outcome());
            helper.assertTrue(engine().scenes().isClaimedFor(BarkSpeaker.of(inCopy), p.getUUID()) && !copy.isDone(),
                    "P's private copy holds the second, got " + copy.outcome());
            BarkSpeaker sceneEyes = hearing(BarkSpeaker.at(helper.getLevel(), inScene.getEyePosition()));
            BarkSpeaker copyEyes = hearing(BarkSpeaker.at(helper.getLevel(), inCopy.getEyePosition()));
            inScene.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(p), 1000);
            inCopy.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(p), 1000);
            helper.assertTrue(inScene.isDeadOrDying() && inCopy.isDeadOrDying(), "P's blows kill both");
            helper.assertTrue(heardTexts(sceneEyes).equals(List.of("Avenge me...")), "the one in the shared scene says its last words "
                    + "from its eyes, got " + heardTexts(sceneEyes));
            helper.assertTrue(heardTexts(copyEyes).equals(List.of("Avenge me...")), "and so does the one in its killer's copy, got "
                    + heardTexts(copyEyes));
            room.succeed();
        });
    }

    /** A hurt trigger's wait with no player is kept per NPC, as no player's memory can count it, until it passes. */
    @GameTest(maxTicks = 300)
    public void aWaitWithNoPlayerIsKeptPerNpc(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager first = tagged(room, 1, 1, "trig_hurt_wait");
            Villager second = tagged(room, 4, 1, "trig_hurt_wait");
            pricked(helper, first);
            helper.assertTrue(room.said(first).equals(List.of("Not again!")), "a cactus fires the trigger, got " + room.said(first));
            Barks.stop(first); // its line ends, so the next prick finds no line of its own left to finish
            first.damageCooldownTime = 0;
            pricked(helper, first);
            helper.assertTrue(room.said(first).equals(List.of("Not again!")), "pricked again within its 10 s wait, it says nothing, got "
                    + room.said(first));
            pricked(helper, second);
            helper.assertTrue(room.said(second).equals(List.of("Not again!")), "another villager with the trigger isn't waiting: the "
                    + "wait is per NPC, got " + room.said(second));
            Barks.stop(first);
            after(helper, room, 201, () -> {
                first.damageCooldownTime = 0;
                pricked(helper, first);
                helper.assertTrue(room.said(first).equals(List.of("Not again!", "Not again!")), "once its 10 s have passed, a prick "
                        + "fires it again, got " + room.said(first));
                room.succeed();
            });
        });
    }

    /**
     * A hurt trigger's once with no player goes with its NPC once the NPC is gone from the world for good, as a mob that
     * despawns is discarded: a villager that comes back with its UUID is pricked into the line afresh.
     */
    @GameTest(maxTicks = 100)
    public void aOnceWithNoPlayerGoesWithAnNpcDiscarded(GameTestHelper helper) {
        Room room = new Room(helper, 100);
        room.run(() -> {
            useTestTriggers(helper);
            Villager first = tagged(room, 1, 1, "trig_hurt_once");
            pricked(helper, first);
            helper.assertTrue(room.said(first).equals(List.of("Just the once.")), "a cactus fires the trigger, got " + room.said(first));
            Barks.stop(first); // its line ends, so the villager that comes back finds no line of the trigger's left to finish
            first.discard();
            // The room keeps the lines by UUID, so a villager of the same UUID adds to the same list.
            Villager again = EntityTypes.VILLAGER.create(helper.getLevel(), EntitySpawnReason.COMMAND);
            helper.assertTrue(again != null, "a villager can be made");
            again.setUUID(first.getUUID());
            again.snapTo(first.position());
            again.setNoAi(true);
            again.addTag("trig_hurt_once");
            try {
                helper.assertTrue(helper.getLevel().addFreshEntity(again), "the villager comes back with its UUID");
                pricked(helper, again);
                helper.assertTrue(room.said(first).equals(List.of("Just the once.", "Just the once.")), "its once went with the "
                        + "villager discarded, so the trigger fires again, got " + room.said(first));
            } finally {
                Barks.stop(again);
                again.discard();
            }
            room.succeed();
        });
    }

    /** The trigger of an event with this id, from an index. */
    private static TriggerRule rule(TriggerIndex index, TriggerOn on, String id) {
        return index.ofKind(on).stream().filter(rule -> rule.id().equals(test(id))).findFirst()
                .orElseThrow(() -> new AssertionError("no " + on.jsonName() + " trigger barks_test:" + id));
    }

    /** The key of the first reason a trigger wouldn't fire now with no player, or empty if it would. */
    private static String whyNot(TriggerRule rule, Entity npc) {
        return engine().triggers().whyNot(rule, null, npc).map(why -> why.getContents() instanceof TranslatableContents key ? key.getKey()
                : why.getString()).orElse("");
    }

    /** A hurt trigger's once with no player is kept per NPC, and lasts: through the clean-ups of passed waits too. */
    @GameTest(maxTicks = 200)
    public void aOnceWithNoPlayerIsKeptPerNpc(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager first = tagged(room, 1, 1, "trig_hurt_once");
            Villager second = tagged(room, 4, 1, "trig_hurt_once");
            pricked(helper, first);
            helper.assertTrue(room.said(first).equals(List.of("Just the once.")), "a cactus fires the trigger, got " + room.said(first));
            Barks.stop(first); // its line ends, so the next prick finds no line of its own left to finish
            first.damageCooldownTime = 0;
            first.hurtServer(helper.getLevel(), helper.getLevel().damageSources().generic(), 1);
            helper.assertTrue(room.said(first).equals(List.of("Just the once.")), "hurt again by no player, it says nothing: its once "
                    + "is used, got " + room.said(first));
            pricked(helper, second);
            helper.assertTrue(room.said(second).equals(List.of("Just the once.")), "another villager with the trigger still fires: "
                    + "once is per NPC, got " + room.said(second));
            // Past a clean-up of passed waits, which runs as the world's events are checked.
            after(helper, room, 2 * SKY_CHECK + 1, () -> {
                first.damageCooldownTime = 0;
                pricked(helper, first);
                helper.assertTrue(room.said(first).equals(List.of("Just the once.")), "and it lasts: pricked again later, it still says "
                        + "nothing, got " + room.said(first));
                room.succeed();
            });
        });
    }

    /** The waits and the once of triggers that fired with no player go with their NPC as it dies. */
    @GameTest(maxTicks = 200)
    public void playerlessWaitsDieWithTheirNpc(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            TriggerIndex index = useTestTriggers(helper);
            TriggerRule wait = rule(index, TriggerOn.HURT, "hurt_wait");
            TriggerRule once = rule(index, TriggerOn.HURT, "hurt_once");
            Villager waiting = tagged(room, 1, 1, "trig_hurt_wait");
            Villager used = tagged(room, 4, 1, "trig_hurt_once");
            pricked(helper, waiting);
            pricked(helper, used);
            helper.assertTrue(whyNot(wait, waiting).equals("barks.triggers.why.wait"), "pricked, the first villager's trigger waits, "
                    + "got " + whyNot(wait, waiting));
            helper.assertTrue(whyNot(once, used).equals("barks.triggers.why.once"), "and the second's once is used, got "
                    + whyNot(once, used));
            waiting.kill(helper.getLevel());
            used.kill(helper.getLevel());
            helper.assertTrue(waiting.isDeadOrDying() && used.isDeadOrDying(), "both die");
            helper.assertTrue(whyNot(wait, waiting).isEmpty() && whyNot(once, used).isEmpty(), "and their wait and once go with them, "
                    + "got " + whyNot(wait, waiting) + " and " + whyNot(once, used));
            room.succeed();
        });
    }

    /**
     * A mod's fake player, as automation uses, deals a blow as no player does, as its right-click fires no trigger: the hurt
     * triggers play with no player, so a wait is kept for the NPC, and nothing is remembered for the fake player.
     */
    @GameTest(maxTicks = 200)
    public void aFakePlayersBlowIsNoPlayers(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            TriggerIndex index = useTestTriggers(helper);
            Villager guard = tagged(room, 1, 1, "guard");
            Villager waiting = tagged(room, 2, 1, "trig_hurt_wait");
            Villager checked = tagged(room, 4, 1, "trig_hurt_checked");
            FakePlayer fake = FakePlayer.get(helper.getLevel());
            fake.snapTo(helper.absoluteVec(new Vec3(2, 2, 2)));
            guard.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(fake), 1);
            helper.assertTrue(room.said(guard).equals(List.of(GUARD_HURT)), "a fake player's blow plays guard_hurt, got " + room.said(guard));
            waiting.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(fake), 1);
            helper.assertTrue(room.said(waiting).equals(List.of("Not again!")), "and hurt_wait, got " + room.said(waiting));
            helper.assertTrue(whyNot(rule(index, TriggerOn.HURT, "hurt_wait"), waiting).equals("barks.triggers.why.wait")
                    && fired(MemoryScope.of(BarkSpeaker.of(waiting), fake), test("hurt_wait")).isEmpty(), "as no player's: its wait is "
                    + "kept for the villager, as with no player, and the villager's memory of the fake player has nothing fired");
            checked.hurtServer(helper.getLevel(), helper.getLevel().damageSources().playerAttack(fake), 1);
            helper.assertTrue(room.said(checked).isEmpty(), "and a hurt trigger whose check needs a player doesn't fire for it, got "
                    + room.said(checked));
            room.succeed();
        });
    }

    /**
     * The environment of the chatter tests: tests of one environment run together, apart from the others. Other tests' own
     * engines tick their triggers too, the test pack's {@code villager_chatter} among them, and would give these villagers
     * lines of their own.
     */
    private static final String CHATTER = "barks_test:chatter";

    /** The test pack's {@code villager_chatter} lines. */
    private static final List<String> CHATTER_LINES = List.of("Fine weather for the crops.", "Have you seen my hoe anywhere?",
            "The bell needs polishing again.");

    @GameTest(environment = CHATTER, maxTicks = 800, padding = ROOM)
    public void chatterOnlyWithSomeoneToHear(GameTestHelper helper) {
        Room room = new Room(helper, 800);
        room.run(() -> {
            useTestTriggers(helper);
            helper.assertTrue(Definitions.current().trigger(test("villager_chatter")).isPresent(), "the test pack has barks_test:villager_chatter");
            List<Villager> chatty = List.of(tagged(room, 1, 1, "chatty"), tagged(room, 3, 1, "chatty"), tagged(room, 5, 1, "chatty"));
            Client p = room.player("test-chatter-hear", 3, 3);
            double floor = p.getY();
            up(p, floor + 40); // 40 blocks over their heads: no player is within 16 blocks of them
            Map<Villager, Long> firstAt = new LinkedHashMap<>();
            helper.onEachTick(() -> chatty.stream().filter(villager -> !room.said(villager).isEmpty())
                    .forEach(villager -> firstAt.putIfAbsent(villager, helper.getTick())));
            after(helper, room, 400, () -> {
                helper.assertTrue(firstAt.isEmpty(), "with no player within 16 blocks, none says anything in 400 ticks, got "
                        + chatty.stream().map(room::said).toList());
                up(p, floor);
            });
            after(helper, room, 700, () -> {
                helper.assertTrue(firstAt.size() == 3, "within 300 ticks of P coming among them, each has said something, got "
                        + chatty.stream().map(room::said).toList());
                helper.assertTrue(chatty.stream().allMatch(villager -> CHATTER_LINES.contains(room.said(villager).getFirst())),
                        "a chatter line, got " + chatty.stream().map(room::said).toList());
                helper.assertTrue(Set.copyOf(firstAt.values()).size() > 1, "and their first lines didn't all start on the same tick, "
                        + "got ticks " + firstAt.values());
                room.succeed();
            });
        });
    }

    @GameTest(environment = CHATTER, maxTicks = 400, padding = ROOM)
    public void chatterSkipsASpeakingNpc(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "chatty");
            room.player("test-chatter-busy", 2, 2);
            Barks.say(villager, Bark.of(Component.literal("Let me finish.")).duration(400).build());
            after(helper, room, 300, () -> {
                helper.assertTrue(Barks.isSpeaking(villager), "its own line still shows");
                helper.assertTrue(room.said(villager).equals(List.of("Let me finish.")), "and in 300 ticks, with chatter due every 5 s, "
                        + "it isn't given a chatter line, got " + room.said(villager));
                room.succeed();
            });
        });
    }

    @GameTest(environment = CHATTER, maxTicks = 400, padding = ROOM)
    public void aConversationEndsAChatterLine(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = hearing(room.smith(1, 1));
            smith.addTag("chatty");
            Client p = room.player("test-chatter-smith", 2, 2);
            Heard[] chatter = {null};
            boolean[] showing = {false};
            Answer[] answer = {null};
            room.succeedWhen(() -> {
                if (chatter[0] == null) {
                    helper.assertTrue(!heard(smith).isEmpty(), "the smith hasn't chattered yet");
                    chatter[0] = heard(smith).getFirst();
                    showing[0] = chatter[0].handle().outcome().isEmpty();
                    answer[0] = click(p, smith);
                }
                helper.assertTrue(CHATTER_LINES.contains(chatter[0].text()) && showing[0], "P clicks as the smith's chatter line shows, "
                        + "got " + chatter[0].text());
                helper.assertTrue(answer[0] == Answer.BLOCK, "the click is taken, got " + answer[0]);
                helper.assertTrue(engine().triggers().runningOn(smith), "and starts barks_test:smith");
                helper.assertTrue(chatter[0].handle().outcome().equals(Optional.of(BarkOutcome.CANCELLED)), "which ends the chatter "
                        + "line, got " + chatter[0].handle().outcome());
                helper.assertTrue(room.said(smith).getLast().equals("Hello, stranger."), "the smith has not greeted P yet, got "
                        + room.said(smith));
            });
        });
    }

    /**
     * The environment of the tests that change the time and the weather, which it sets to noon and clear as it starts and
     * puts back after: they run together, apart from the others.
     */
    private static final String SKY = "barks_test:sky";

    /** How often the world's events are checked, in ticks, as the engine checks them. */
    private static final int SKY_CHECK = 20;

    /** Sets the overworld's clock to this time of day, in ticks: 6000 is noon and 18000 midnight. */
    private static void setTime(GameTestHelper helper, int ticks) {
        Holder<WorldClock> clock = helper.getLevel().dimensionType().defaultClock().orElseThrow();
        helper.getLevel().getServer().clockManager().setTotalTicks(clock, ticks);
    }

    /**
     * Two players by one villager, a third by another: night falling is remarked on by the nearest villager to each player,
     * once for one nearest to two. A check of the world's events made afresh, as after the server starts, only records.
     */
    @GameTest(environment = SKY, maxTicks = 300, padding = ROOM)
    public void nightfallOnePerPlayer(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager shared = tagged(room, 1, 1, "trig_nightfall");
            Villager own = tagged(room, 6, 6, "trig_nightfall");
            room.player("test-night-p", 1, 3);
            room.player("test-night-q", 3, 1);
            room.player("test-night-r", 6, 4);
            setTime(helper, 6000);
            // The world's events have seen the day by now: noon since the environment set it.
            after(helper, room, 2 * SKY_CHECK + 5, () -> {
                helper.assertTrue(helper.getLevel().isBrightOutside() && room.said(shared).isEmpty() && room.said(own).isEmpty(),
                        "at noon, nothing has been said");
                setTime(helper, 18000);
            });
            after(helper, room, 4 * SKY_CHECK + 10, () -> {
                helper.assertTrue(helper.getLevel().isDarkOutside(), "midnight is dark outside");
                helper.assertTrue(room.said(shared).equals(List.of("Getting dark.")), "the villager nearest two players remarks once, got "
                        + room.said(shared));
                helper.assertTrue(room.said(own).equals(List.of("Getting dark.")), "and the third player's villager remarks too: two "
                        + "lines in all, got " + room.said(own));
                // Quiet again, so a check that fired would be heard.
                Barks.stop(shared);
                Barks.stop(own);
                new WorldEvents(engine().triggers(), engine()).tick(helper.getLevel());
                helper.assertTrue(room.said(shared).size() == 1 && room.said(own).size() == 1, "a first check, as after the server "
                        + "starts, finds it dark and only records, got " + room.said(shared) + " and " + room.said(own));
                setTime(helper, 6000);
                room.succeed();
            });
        });
    }

    @GameTest(environment = SKY, maxTicks = 400, padding = ROOM)
    public void rainStartsAndStops(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_rain");
            room.player("test-rain", 2, 2);
            MinecraftServer server = helper.getLevel().getServer();
            after(helper, room, 2 * SKY_CHECK, () -> {
                helper.assertTrue(!helper.getLevel().isRaining() && room.said(villager).isEmpty(), "it is clear, and nothing has been said");
                server.setWeatherParameters(0, 6000, true, false);
            });
            boolean[] cleared = {false};
            room.succeedWhen(() -> {
                if (!cleared[0]) {
                    helper.assertTrue(room.said(villager).equals(List.of("Here comes the rain.")), "rain_starts has not fired yet, got "
                            + room.said(villager));
                    helper.assertTrue(helper.getLevel().isRaining(), "as it rains");
                    Barks.stop(villager);
                    server.setWeatherParameters(6000, 0, false, false);
                    cleared[0] = true;
                }
                helper.assertTrue(room.said(villager).equals(List.of("Here comes the rain.", "It's stopped.")), "rain_stops has not "
                        + "fired yet, got " + room.said(villager));
                helper.assertTrue(!helper.getLevel().isRaining(), "as it stops raining");
            });
        });
    }

    private static final Identifier MINE_STONE = Identifier.withDefaultNamespace("story/mine_stone");

    /** Grants a player every criterion of an advancement, as {@code /advancement grant} does. */
    private static void grant(ServerPlayer player, Identifier advancement) {
        AdvancementHolder holder = Objects.requireNonNull(player.level().getServer().getAdvancements().get(advancement),
                () -> advancement + " is an advancement");
        holder.value().criteria().keySet().forEach(criterion -> player.getAdvancements().award(holder, criterion));
    }

    /**
     * P earns Stone Age by a tagged villager, whose trigger starts barks_test:smith with P, though P arrives as if from
     * another dimension on the same tick, and whose memory of P keeps the firing of its {@code wait}. Q had it as they joined,
     * before their first check, so their villager says nothing.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void anAdvancementNearby(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager mentor = tagged(room, 1, 1, "trig_advancement");
            Villager other = tagged(room, 6, 6, "trig_advancement");
            Client p = room.player("test-adv-earns", 2, 2);
            Client q = room.player("test-adv-had", 6, 4);
            grant(q, MINE_STONE);
            after(helper, room, CHECK, () -> {
                grant(p, MINE_STONE);
                // As if P had changed dimension too, as "We Need to Go Deeper" is earned: their next check still notices it.
                engine().triggers().arrived(p);
            });
            after(helper, room, 2 * CHECK, () -> {
                Optional<BarkSceneHandle> talk = engine().scenes().conversationOf(p.getUUID());
                helper.assertTrue(talk.isPresent() && engine().sceneOf(BarkSpeaker.of(mentor)).equals(talk), "earning it starts the "
                        + "trigger's conversation with P and the nearest tagged villager, got " + talk);
                helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(mentor), p), test("stone_age")).isPresent(), "with a wait, the "
                        + "firing is in the villager's memory of P");
                helper.assertTrue(fired(MemoryScope.shared(p), test("stone_age")).isEmpty(), "not in P's shared memory");
                helper.assertTrue(engine().scenes().conversationOf(q.getUUID()).isEmpty() && room.said(other).isEmpty(),
                        "an advancement already done as Q joined doesn't fire, got " + room.said(other));
                room.succeed();
            });
        });
    }

    private static final Identifier SMELT_IRON = Identifier.withDefaultNamespace("story/smelt_iron");

    /**
     * P earns Acquire Hardware by a villager whose Java trigger praises it, and a mod registers another trigger just after,
     * which builds the index again before P's next check: that check still finds the advancement newly done, and the trigger
     * fires. It registers triggers in Java, which builds the index again as a reload does, so it runs with the tests that
     * reload.
     */
    @GameTest(environment = RELOAD, maxTicks = 200)
    public void anAdvancementEarnedAsTheIndexIsBuiltAgainStillFires(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            BarkTriggers.register(test("smelt_iron_praise"), BarkTrigger.onAdvancement(SMELT_IRON).who("trig_adv_index")
                    .says(context -> Bark.of(Component.literal("Fine iron.")).build()));
            Villager mentor = tagged(room, 1, 1, "trig_adv_index");
            Client p = room.player("test-adv-index", 2, 2);
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(room.said(mentor).isEmpty(), "nothing is said before P earns it, got " + room.said(mentor));
                grant(p, SMELT_IRON);
                BarkTriggers.register(test("index_again"), BarkTrigger.onRightClick().who("trig_index_again")
                        .says(context -> Bark.of(Component.literal("Again.")).build()));
            });
            room.succeedWhen(() -> helper.assertTrue(room.said(mentor).equals(List.of("Fine iron.")), "P's next check, after the "
                    + "index is built again, has not fired the trigger, got " + room.said(mentor)));
        });
    }

    /** The environment of the cost check, which runs alone: nothing else ticks beside it. */
    private static final String BUDGET = "barks_test:budget";

    private static final org.slf4j.Logger LOGGER = LoggerFactory.getLogger("barks-test");

    /**
     * The lines that start while the cost check measures, kept as they start and sorted out after: null while it doesn't.
     * Only the server thread touches it.
     */
    private static @Nullable List<StartedLine> budgetLines;

    // Registered once for the whole run, as listeners are global. It only keeps the line, so it costs the measured ticks little.
    static {
        BarkEvents.registerStarted(line -> {
            List<StartedLine> lines = budgetLines;
            if (lines != null) {
                lines.add(line);
            }
        });
    }

    /**
     * The cost budget's triggers, 4 of each: coming near and idle chatter about every villager tagged {@code budget}, and
     * places in strips across the field the test's players walk, from its west edge {@code x}.
     */
    private static TriggerIndex budgetTriggers(GameTestHelper helper, int x) {
        Map<Identifier, TriggerTemplate> triggers = new HashMap<>();
        String who = "\"who\": {\"type\": \"minecraft:villager\", \"tag\": \"budget\"}";
        List<String> near = List.of("\"wait\": \"30s\"", "\"checks\": [{\"met\": true}]", "\"checks\": [{\"mark\": \"barks_test:budget\"}]",
                "\"priority\": -1");
        List<String> every = List.of("20s", "30s", "45s", "1m");
        for (int i = 0; i < 4; i++) {
            triggers.put(test("budget_near_" + i), template(helper, "{\"on\": \"near\", " + who + ", " + near.get(i)
                    + ", \"lines\": [{\"text\": \"Near " + i + ".\"}]}"));
            triggers.put(test("budget_place_" + i), template(helper, "{\"on\": \"place\", \"place\": {\"position\": {\"x\": {\"min\": "
                    + (x + 4 + 10 * i) + ", \"max\": " + (x + 6 + 10 * i) + "}}}, \"speaker\": \"player\", \"lines\": [{\"text\": \"Place "
                    + i + ".\"}]}"));
            triggers.put(test("budget_idle_" + i), template(helper, "{\"on\": \"idle\", " + who + ", \"every\": \"" + every.get(i)
                    + "\", \"lines\": [{\"text\": \"Idle " + i + ".\"}]}"));
        }
        BarksData now = Definitions.current();
        return TriggerIndex.of(new BarksData(now.emotions(), now.voices(), now.lines(), now.lineProvenance(), now.scenes(),
                now.conversations(), triggers, now.provenance(), now.overrides(), now.notes(), now.problems()), Map.of());
    }

    /**
     * Sorts out the lines that started while the cost check measured, and checks its villagers: the counts, after
     * {@code ran:} if the load ran (a line of coming near and one of a place started, chatter started from at least 150 of
     * the villagers, and all are alive in the field), else after {@code didn't run:}.
     *
     * @param corner the field's north-west corner, at the height its villagers float at
     */
    private static String budgetLoad(List<StartedLine> started, List<Villager> field, Vec3 corner) {
        int near = 0;
        int places = 0;
        int idle = 0;
        Set<UUID> chatty = new HashSet<>();
        Set<UUID> villagers = new HashSet<>();
        field.forEach(villager -> villagers.add(villager.getUUID()));
        for (StartedLine line : started) {
            String text = line.bark().text().getString();
            if (text.startsWith("Near ")) {
                near++;
            } else if (text.startsWith("Place ")) {
                places++;
            } else if (text.startsWith("Idle ")) {
                idle++;
                line.speaker().entity().map(Entity::getUUID).filter(villagers::contains).ifPresent(chatty::add);
            }
        }
        long inField = field.stream().filter(villager -> villager.isAlive() && villager.getX() >= corner.x() && villager.getX() <= corner.x() + 40
                && villager.getZ() >= corner.z() && villager.getZ() <= corner.z() + 20 && Math.abs(villager.getY() - corner.y()) < 1).count();
        boolean ran = near >= 1 && places >= 1 && chatty.size() >= 150 && inField == field.size();
        return String.format(Locale.ROOT, "%s %d near lines, %d place lines, %d idle lines from %d of the %d villagers, %d of them "
                + "alive in the field", ran ? "ran:" : "didn't run:", near, places, idle, chatty.size(), field.size(), inField);
    }

    /**
     * How the cost checks time their triggers' work, on the server thread, against the budget of 0.3 ms a tick.
     *
     * <p>The work first runs {@value #WARM_UP} ticks untimed. In a new test server the first ticks of the triggers' work cost
     * far more than later ones: the JIT is still compiling the triggers' code, and the triggers' state is still being built
     * (who is near whom, each NPC's next chatter). Timed from the first tick, as the check used to be, {@link
     * #triggersStayCheap}'s first 600 ticks averaged 1.6 to 3 times what the next 600 did, its first 60 over 1 ms a tick.
     * That share grows on a busy machine, whose compiler threads get less of the processor. The warm-up leaves it out, so the
     * work is timed as a running server does it.
     *
     * <p>Then it times {@value #TICKS} ticks, a try, and checks the try's average: of the thread's CPU time, or by the wall
     * clock where the JVM gives no thread's CPU time. A try over the budget is followed by another, up to {@value #TRIES},
     * and the first try under the budget ends the timing: a busy machine slows some tries, and the JIT may finish late, but a
     * change that makes the work cost more slows every try. Each try times all its ticks, and each is logged with what ran.
     * The CPU time leaves out the time the thread is off the processor: while the machine's other work runs, so a busy
     * machine doesn't fail the check, but also while the triggers' work itself is blocked, on a lock or a page-in. A change
     * that makes it block shows only in the wall clock's average, logged beside it.
     */
    private static final class CostTiming {
        /** The untimed ticks before the first try. */
        static final int WARM_UP = 600;
        /** The timed ticks of each try. */
        static final int TICKS = 600;
        /** The most tries. */
        static final int TRIES = 3;
        /** The budget: the most a try may average, in milliseconds a tick. */
        static final double BUDGET = 0.3;
        /** The ticks of the warm-up and of every try, and 200 spare: a cost check's own {@code maxTicks} starts from it. */
        static final int TICKS_AT_MOST = WARM_UP + TRIES * TICKS + 200;

        private final String test;
        private final String what;
        private final WorkTimer timer = new WorkTimer(true); // started and stopped on the server thread, whose CPU time it times
        private final boolean cpu = timer.timesCpu();
        /** Each try's average, as the failure gives it. */
        private final List<String> averages = new ArrayList<>();
        private int warmed;
        /** The ticks timed of the try going on. */
        private int timed;
        /** The last try's average, the one checked: the CPU time's, or the wall clock's where the JVM gives no CPU time. */
        private double average = -1;
        private long cpuNanos;
        /** What the last try's ticks did, as {@code tryRan} gives it; null before the first try ends. */
        private @Nullable String ran;

        /**
         * Makes the timing of one cost check.
         *
         * @param test the cost check's name, for the log
         * @param what what is timed, for the log: "with ..."
         */
        CostTiming(String test, String what) {
            this.test = test;
            this.what = what;
        }

        /** Whether the warm-up is over and the timing goes on: the ticks from now on are timed, until it is done. */
        boolean timing() {
            return warmed == WARM_UP && !done();
        }

        /** Whether a try ended under the budget, or every try has been timed. */
        boolean done() {
            return ran != null && (average < BUDGET || averages.size() == TRIES);
        }

        /**
         * Does one tick's work: untimed in the warm-up, timed in a try. As a try starts, {@code tryStarts} runs first, untimed;
         * as it ends, {@code tryRan} sorts out what its ticks did, untimed: {@code ran:} and the counts if its load ran, else
         * {@code didn't run:} and the counts. Once the timing is done, it does nothing.
         */
        void tick(Runnable work, Runnable tryStarts, Supplier<String> tryRan) {
            if (done()) {
                return;
            }
            if (warmed < WARM_UP) {
                work.run();
                warmed++;
                return;
            }
            if (timed == 0) {
                timer.reset(true);
                tryStarts.run();
            }
            timer.start();
            work.run();
            timer.stop();
            if (++timed < TICKS) {
                return;
            }
            timed = 0;
            ran = tryRan.get();
            cpuNanos = timer.cpuNanos();
            double wall = timer.wallNanos() / (double) TICKS / 1e6;
            average = cpu ? cpuNanos / (double) TICKS / 1e6 : wall;
            averages.add(cpu ? String.format(Locale.ROOT, "%.4f ms (%.4f ms by the wall clock)", average, wall)
                    : String.format(Locale.ROOT, "%.4f ms", average));
            String cpuPhrase = cpu ? String.format(Locale.ROOT, "CPU %.4f ms a tick", average)
                    : "CPU time isn't available here: timing by the wall clock";
            // The phrase up to "on average" is the one older logs have, so runs before and after the tries compare.
            LOGGER.info(String.format(Locale.ROOT, "%s: the triggers' work took %.4f ms a tick on average, over %d ticks after %d "
                    + "untimed, try %d of at most %d, %s; %s; %s", test, wall, TICKS, WARM_UP, averages.size(), TRIES, what, cpuPhrase,
                    ran));
        }

        /** The cost check's checks, for {@code succeedWhen}: the timing is done, and its last try ran its load under the budget. */
        void check(GameTestHelper helper) {
            helper.assertTrue(done(), "the timing isn't done: " + warmed + " ticks of warm-up and " + averages.size() + " tries");
            helper.assertTrue(Objects.requireNonNull(ran).startsWith("ran:"), "the load ran: " + ran);
            helper.assertTrue(!cpu || cpuNanos > 0, "the CPU clock ran: " + cpuNanos + " ns");
            helper.assertTrue(average < BUDGET, String.format(Locale.ROOT, "the triggers' work averages under %.1f ms a tick %s, over "
                    + "%d ticks after %d untimed, in one of %d tries, got %s", BUDGET, cpu ? "of the server thread's CPU time"
                    : "by the wall clock, as the JVM gives no CPU time", TICKS, WARM_UP, TRIES, String.join(", ", averages)));
        }
    }

    /**
     * The cost budget: 200 tagged villagers, 12 triggers (4 near, 4 place and 4 idle) and 4 players walking among them. The
     * triggers' work, their ticker's and the world's events', averages under 0.3 ms of the server thread's CPU time a tick
     * over 600 ticks, after 600 untimed, in one of up to three tries (see {@link CostTiming}, which says why). Where the JVM
     * gives no thread's CPU time, the wall clock's average is checked, and the log says so. It is measured on triggers of its
     * own, which only this test ticks, as the engine ticks its own. The load is proved to have run in the try that ends the
     * timing: lines of coming near and of places start in its ticks, chatter starts from at least 150 of the villagers, and
     * all 200 are alive and in the field at its end.
     */
    @GameTest(environment = BUDGET, maxTicks = CostTiming.TICKS_AT_MOST)
    public void triggersStayCheap(GameTestHelper helper) {
        Room room = new Room(helper, CostTiming.TICKS_AT_MOST);
        room.run(() -> {
            // 200 villagers, 2 blocks apart in a field 40 blocks by 20, which goes beyond the test's floor: they float at the
            // players' height.
            List<Villager> field = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                field.add(tagged(room, 1 + 2 * (i % 20), 1 + 2 * (i / 20), "budget"));
                field.getLast().setNoGravity(true);
            }
            List<Client> players = new ArrayList<>();
            for (int i = 0; i < 4; i++) {
                players.add(room.player("test-budget-" + i, 1 + 10 * i, 3 + 5 * i));
            }
            Vec3 corner = helper.absoluteVec(new Vec3(0, 2, 0)); // the field's north-west corner, at the players' height
            double west = corner.x();
            List<StartedLine> started = new ArrayList<>(4096);
            // kept no longer, should the test time out
            helper.runAfterDelay(CostTiming.TICKS_AT_MOST - 10, () -> budgetLines = null);
            Triggers measured = new Triggers(engine());
            measured.index(budgetTriggers(helper, (int) Math.floor(west)));
            MinecraftServer server = helper.getLevel().getServer();
            CostTiming timing = new CostTiming("triggersStayCheap", "with 200 villagers, 12 triggers and 4 players");
            Runnable work = () -> measured.tick(server);
            Runnable tryStarts = () -> budgetLines = started; // only the lines of the timed ticks are kept
            Supplier<String> tryRan = () -> {
                budgetLines = null;
                String counted = budgetLoad(started, field, corner);
                started.clear();
                return counted;
            };
            double[] step = {0.25, -0.25, 0.25, -0.25};
            helper.onEachTick(() -> {
                if (timing.done()) {
                    return;
                }
                // Each walks east and west across the field, a quarter of a block a tick.
                for (int i = 0; i < 4; i++) {
                    Client player = players.get(i);
                    if (player.getX() + step[i] < west || player.getX() + step[i] > west + 40) {
                        step[i] = -step[i];
                    }
                    player.snapTo(player.getX() + step[i], player.getY(), player.getZ());
                }
                timing.tick(work, tryStarts, tryRan);
                if (timing.done()) {
                    measured.clear();
                }
            });
            room.succeedWhen(() -> timing.check(helper));
        });
    }

    /**
     * The environment of the cost check of private copies, which runs alone, as {@link #BUDGET} does: tests of one environment
     * run side by side, and each cost check's triggers would check the other's players too.
     */
    private static final String BUDGET_COPIES = "barks_test:budget_copies";

    /**
     * The triggers of the cost check of private copies, about the villager tagged {@code budget_copies}: coming near it starts
     * a private copy of the test pack's conversation for one player, or else greets the player, and it chatters every second.
     */
    private static TriggerIndex copiesTriggers(GameTestHelper helper) {
        Map<Identifier, TriggerTemplate> triggers = new HashMap<>();
        String who = "\"who\": {\"type\": \"minecraft:villager\", \"tag\": \"budget_copies\"}";
        triggers.put(test("copies_near"), template(helper, "{\"on\": \"near\", " + who + ", \"conversation\": \"" + PRIVATE_OFFER
                + "\", \"role\": \"merchant\"}"));
        triggers.put(test("copies_greeting"), template(helper, "{\"on\": \"near\", " + who + ", \"priority\": -1, "
                + "\"lines\": [{\"text\": \"Copies near.\"}]}"));
        triggers.put(test("copies_idle"), template(helper, "{\"on\": \"idle\", " + who + ", \"every\": \"1s\", "
                + "\"lines\": [{\"text\": \"Copies idle.\"}]}"));
        BarksData now = Definitions.current();
        return TriggerIndex.of(new BarksData(now.emotions(), now.voices(), now.lines(), now.lineProvenance(), now.scenes(),
                now.conversations(), triggers, now.provenance(), now.overrides(), now.notes(), now.problems()), Map.of());
    }

    /**
     * The cost of private copies (Review Focus 5): one villager whose near trigger plays a conversation for one player
     * ("audience": "player"), and eight players who walk up to it from eight sides, each starting a private copy of their
     * own, then out beyond the trigger's distance and its margin and back, over and over: each arrival tries that trigger, and
     * a greeting after it, for a player who has a copy with the villager. Meanwhile its idle trigger chatters to a ninth
     * player standing by, as the copies keep it neither busy nor speaking. The walkers first walk up until all eight have
     * their copy, untimed; from then on each tick has eight copies, and the triggers' work is timed as
     * {@link #triggersStayCheap} times it, on triggers of its own: it averages under 0.3 ms of the server thread's CPU time a
     * tick over 600 ticks, after 600 untimed, in one of up to three tries (see {@link CostTiming}). The load is proved to have
     * run in the try that ends the timing: at its end each walker has a private copy with the villager, still playing, each
     * walked up to it at least five times in its ticks, the villager chattered at least five lines in them, and it is alive
     * where it stood.
     */
    // (up to 400 ticks of walking up, untimed, before the cost timing's)
    @GameTest(environment = BUDGET_COPIES, maxTicks = CostTiming.TICKS_AT_MOST + 400)
    public void privateCopiesStayCheap(GameTestHelper helper) {
        Room room = new Room(helper, CostTiming.TICKS_AT_MOST + 400);
        room.run(() -> {
            Villager villager = tagged(room, 12, 12, "budget_copies");
            villager.setNoGravity(true); // it may stand beyond the test's floor
            Vec3 at = villager.position();
            List<Client> walkers = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                walkers.add(room.player("test-copies-" + i, 12, 12));
            }
            Client bystander = room.player("test-copies-by", 12, 12);
            bystander.snapTo(at.add(1.5, 0, 0)); // near from its first check on, so it never comes near
            double[] distance = {12}; // every walker's, from the villager, each on a side of its own
            double[] step = {-0.25};
            Runnable place = () -> {
                for (int i = 0; i < 8; i++) {
                    double angle = Math.PI / 4 * i;
                    walkers.get(i).snapTo(at.add(Math.cos(angle) * distance[0], 0, Math.sin(angle) * distance[0]));
                }
            };
            place.run();
            List<StartedLine> started = new ArrayList<>(1024);
            // kept no longer, should the test time out
            helper.runAfterDelay(CostTiming.TICKS_AT_MOST + 390, () -> budgetLines = null);
            Triggers measured = new Triggers(engine());
            measured.index(copiesTriggers(helper));
            MinecraftServer server = helper.getLevel().getServer();
            boolean[] allCopies = {false}; // whether all eight copies have started, and the warm-up and timed ticks with them
            int[] walkedUp = new int[8]; // by walker, the times they came within 5 blocks in the try's ticks
            boolean[] beyond = {true}; // whether the walkers have been beyond 7 blocks since they were last within 5
            CostTiming timing = new CostTiming("privateCopiesStayCheap", "with 1 villager in 8 private copies, 3 triggers and 9 players");
            Runnable work = () -> measured.tick(server);
            Runnable tryStarts = () -> budgetLines = started; // only the lines of the timed ticks are kept
            Supplier<String> tryRan = () -> {
                budgetLines = null;
                String counted = copiesLoad(started, villager, at, walkers, walkedUp);
                started.clear();
                Arrays.fill(walkedUp, 0);
                return counted;
            };
            helper.onEachTick(() -> {
                if (timing.done()) {
                    return;
                }
                // They walk in from 12 blocks to 2 and out again, a quarter of a block a tick.
                if (distance[0] + step[0] < 2 || distance[0] + step[0] > 12) {
                    step[0] = -step[0];
                }
                distance[0] += step[0];
                place.run();
                if (!allCopies[0]) {
                    // Untimed, and before the warm-up, until every walker has their copy: each timed tick has all eight.
                    measured.tick(server);
                    allCopies[0] = walkers.stream().allMatch(walker -> Barks.conversationOf(villager, walker)
                            .filter(BarkConversationHandle::perPlayer).isPresent());
                    return;
                }
                if (distance[0] > 7) {
                    beyond[0] = true;
                } else if (distance[0] < 5 && beyond[0]) {
                    beyond[0] = false;
                    if (timing.timing()) { // a walk up in the warm-up isn't counted
                        for (int i = 0; i < 8; i++) {
                            if (Barks.conversationOf(villager, walkers.get(i)).filter(BarkConversationHandle::perPlayer).isPresent()) {
                                walkedUp[i]++;
                            }
                        }
                    }
                }
                timing.tick(work, tryStarts, tryRan);
                if (timing.done()) {
                    measured.clear();
                }
            });
            room.succeedWhen(() -> timing.check(helper));
        });
    }

    /**
     * Sorts out what the cost check of private copies did, after {@code ran:} if its load ran (each walker has a private copy
     * with the villager, playing still, and walked up to it at least five times in the timed ticks; the villager chattered at
     * least five lines and is alive where it stood), else after {@code didn't run:}.
     *
     * @param walkedUp by walker, the times they came within 5 blocks of the villager in the timed ticks, with their copy
     */
    private static String copiesLoad(List<StartedLine> started, Villager villager, Vec3 at, List<Client> walkers, int[] walkedUp) {
        int copies = 0;
        for (Client walker : walkers) {
            if (Barks.conversationOf(villager, walker).filter(copy -> copy.perPlayer() && !copy.isDone()).isPresent()) {
                copies++;
            }
        }
        int fewest = Arrays.stream(walkedUp).min().orElse(0);
        long idle = started.stream().filter(line -> line.bark().text().getString().equals("Copies idle.")).count();
        boolean inPlace = villager.isAlive() && villager.position().distanceTo(at) < 1;
        boolean ran = copies == walkers.size() && fewest >= 5 && idle >= 5 && inPlace;
        return String.format(Locale.ROOT, "%s %d private copies playing, the fewest walks up with one %d, %d idle lines, the "
                + "villager %s", ran ? "ran:" : "didn't run:", copies, fewest, idle, inPlace ? "in place" : "gone or moved");
    }

    /** The event the test pack's {@code quest_done} fires on, which a quest mod would fire. */
    private static final Identifier QUEST_DONE = test("quest_done");

    /** The text of the test pack's {@code quest_done}, which the nearest smith says. */
    private static final String WELL_DONE = "Word travels fast. Well done!";

    private static List<String> texts(List<Component> messages) {
        return messages.stream().map(Component::getString).toList();
    }

    /** {@code /bark fire} with no NPC named, and {@code BarkTriggers.fire}: the nearest smith within 16 blocks says the line. */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void anEventFiresItsTrigger(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager nearest = room.smith(1, 1);
            Villager farther = room.smith(9, 1);
            Client p = room.player("test-event-fire", 2, 2);
            List<String> answer = BarksMemoryTests.run(helper, "bark fire barks_test:quest_done test-event-fire");
            helper.assertTrue(answer.equals(List.of("The event barks_test:quest_done played for test-event-fire")), "/bark fire says "
                    + "it played, got " + answer);
            helper.assertTrue(room.said(nearest).equals(List.of(WELL_DONE)), "the nearest smith says quest_done's line, got "
                    + room.said(nearest));
            helper.assertTrue(room.said(farther).isEmpty(), "the farther one says nothing, got " + room.said(farther));
            helper.assertTrue(!remembered(QUEST_DONE, nearest, p), "with neither once nor wait, the firing isn't remembered");
            Barks.stop(nearest); // so firing again says the line anew, rather than leaving this one to finish
            BarkTriggers.fire(QUEST_DONE, p);
            helper.assertTrue(room.said(nearest).equals(List.of(WELL_DONE, WELL_DONE)), "BarkTriggers.fire does the same, got "
                    + room.said(nearest));
            helper.assertTrue(room.said(farther).isEmpty(), "still not through the farther one, got " + room.said(farther));
            Barks.stop(nearest);
            BarkSceneHandle scene = Barks.play(BarkScene.builder().then(nearest, Bark.of(Component.literal("One moment.")).duration(400)
                    .build()).build());
            BarkTriggers.fire(QUEST_DONE, p);
            helper.assertTrue(room.said(farther).equals(List.of(WELL_DONE)), "with the nearest held by a scene, the farther free smith "
                    + "says the line, got " + room.said(farther));
            helper.assertTrue(room.said(nearest).equals(List.of(WELL_DONE, WELL_DONE, "One moment.")) && !scene.isDone(), "and the "
                    + "nearest's scene goes on, got " + room.said(nearest) + " and " + scene.outcome());
            room.succeed();
        });
    }

    /**
     * {@code /bark fire} and {@code BarkTriggers.fire} with an NPC named: it plays the trigger whatever its distance, if it
     * matches the trigger's {@code who} and is free, and no other NPC stands in for it.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void anEventCanNameItsNpc(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager nearer = room.smith(1, 1);
            Villager named = room.smith(4, 1);
            named.addTag("trig_event_named");
            named.setNoGravity(true);
            named.snapTo(named.getX(), named.getY() + 20, named.getZ()); // beyond the trigger's 16 blocks
            Villager plain = tagged(room, 3, 1, "trig_event_plain");
            Client p = room.player("test-event-named", 2, 2);
            helper.assertTrue(p.distanceTo(named) > 16, "the named smith is farther than 16 blocks, got " + p.distanceTo(named));
            List<String> answer = BarksMemoryTests.run(helper, "bark fire barks_test:quest_done test-event-named "
                    + "@e[tag=trig_event_named,limit=1]");
            helper.assertTrue(answer.equals(List.of("The event barks_test:quest_done played for test-event-named")), "/bark fire "
                    + "with a selector says it played, got " + answer);
            helper.assertTrue(room.said(named).equals(List.of(WELL_DONE)), "the named smith says the line, though it is far, got "
                    + room.said(named));
            helper.assertTrue(room.said(nearer).isEmpty(), "and not the nearer one, got " + room.said(nearer));

            List<String> notASmith = BarksMemoryTests.run(helper, "bark fire barks_test:quest_done test-event-named "
                    + "@e[tag=trig_event_plain,limit=1]");
            helper.assertTrue(notASmith.equals(List.of("The event barks_test:quest_done played nothing for test-event-named")),
                    "a named NPC that doesn't match who plays nothing, got " + notASmith);
            helper.assertTrue(room.said(plain).isEmpty() && room.said(nearer).isEmpty(), "and no smith stands in for it, got "
                    + room.said(plain) + " and " + room.said(nearer));

            Barks.stop(named);
            BarkTriggers.fire(QUEST_DONE, p, named);
            helper.assertTrue(room.said(named).equals(List.of(WELL_DONE, WELL_DONE)), "BarkTriggers.fire with the NPC does the same, "
                    + "got " + room.said(named));
            Barks.stop(named);
            BarkSceneHandle scene = Barks.play(BarkScene.builder().then(named, Bark.of(Component.literal("One moment.")).duration(400).build())
                    .build());
            BarkTriggers.fire(QUEST_DONE, p, named);
            helper.assertTrue(room.said(named).equals(List.of(WELL_DONE, WELL_DONE, "One moment.")) && !scene.isDone(),
                    "a named NPC in a scene plays nothing, and its scene goes on, got " + room.said(named) + " and " + scene.outcome());
            helper.assertTrue(room.said(nearer).isEmpty(), "nor does the nearer smith stand in, got " + room.said(nearer));
            Villager gone = room.smith(5, 1);
            gone.discard();
            // A line said to a villager that is gone never starts: what is said to it is kept as it is said.
            List<String> saidToGone = new CopyOnWriteArrayList<>();
            BarkEvents.Registration listening = sayingTo(gone, saidToGone);
            try {
                BarkTriggers.fire(QUEST_DONE, p, gone);
            } finally {
                listening.unregister();
            }
            helper.assertTrue(saidToGone.isEmpty(), "a named NPC that is gone plays nothing: no line is said to it, got " + saidToGone);
            helper.assertTrue(room.said(nearer).isEmpty(), "and the nearer smith doesn't stand in, got " + room.said(nearer));
            room.succeed();
        });
    }

    /** Two triggers on one event: the first in order, by priority, has checks that fail, so it steps aside for the next. */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void anEventStepsAsideToItsNextTrigger(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_event_step");
            Client p = room.player("test-event-step", 2, 2);
            helper.assertTrue(engine().triggers().fireEvent(test("step_aside"), p, null), "the event plays");
            helper.assertTrue(room.said(villager).equals(List.of("Low.")), "the trigger after the one whose check fails plays, and "
                    + "only it, got " + room.said(villager));
            room.succeed();
        });
    }

    /**
     * An event's lines with no {@code who} and no {@code speaker} are said by the NPC named, any entity but a player, and by
     * nobody when none is named; lines with a {@code speaker} are said by it, whoever is named.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void anEventWithoutWho(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = room.villager(1, 1);
            Client p = hearing(room.player("test-event-nowho", 2, 2));
            Client q = room.player("test-event-nowho2", 3, 3);
            Identifier byTheNpc = test("said_by_the_npc");
            helper.assertTrue(!engine().triggers().fireEvent(byTheNpc, p, null), "with no NPC named, lines with no speaker play nothing");
            helper.assertTrue(!engine().triggers().fireEvent(byTheNpc, p, q), "nor with a player named, who is no NPC");
            helper.assertTrue(room.said(villager).isEmpty() && heardTexts(p).isEmpty(), "nobody has said anything, got "
                    + room.said(villager) + " and " + heardTexts(p));
            List<String> answer = BarksMemoryTests.run(helper, "bark fire barks_test:said_by_the_npc test-event-nowho "
                    + villager.getStringUUID());
            helper.assertTrue(answer.equals(List.of("The event barks_test:said_by_the_npc played for test-event-nowho")), "with a "
                    + "villager named, it plays, got " + answer);
            helper.assertTrue(room.said(villager).equals(List.of("I heard.")), "the villager named says the line, got "
                    + room.said(villager));
            BarkTriggers.fire(test("said_by_the_player"), p, villager);
            List<Heard> mine = heard(p);
            helper.assertTrue(mine.size() == 1 && mine.getFirst().text().equals("Note to self.")
                    && mine.getFirst().speaker().entity().equals(Optional.of(p)), "lines with a speaker are said by it, the player, got "
                    + heardTexts(p));
            helper.assertTrue(room.said(villager).equals(List.of("I heard.")), "not by the villager named, got " + room.said(villager));
            room.succeed();
        });
    }

    /**
     * An event with no smith within 16 blocks plays nothing, and nothing waits for one: a smith that comes later, as the
     * player's checks go on, says nothing.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void anEventWithNobodyNearPlaysNothing(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager far = room.smith(1, 1);
            far.setNoGravity(true);
            far.snapTo(far.getX(), far.getY() + 20, far.getZ());
            Client p = room.player("test-event-none", 2, 2);
            List<String> answer = BarksMemoryTests.run(helper, "bark fire barks_test:quest_done test-event-none");
            helper.assertTrue(answer.equals(List.of("The event barks_test:quest_done played nothing for test-event-none")),
                    "/bark fire says nothing played, got " + answer);
            helper.assertTrue(room.said(far).isEmpty(), "the smith 20 blocks off says nothing, got " + room.said(far));
            BarkTriggers.fire(QUEST_DONE, p);
            Villager later = room.smith(3, 1);
            after(helper, room, 3 * CHECK, () -> {
                helper.assertTrue(room.said(later).isEmpty() && room.said(far).isEmpty(), "a smith arriving later says nothing: the "
                        + "event wasn't kept, got " + room.said(later) + " and " + room.said(far));
                room.succeed();
            });
        });
    }

    /** The trigger line {@code /bark triggers} gave for a trigger, or null if it gave none. */
    private static @Nullable Component lineFor(List<Component> answer, Identifier trigger) {
        return answer.stream().filter(line -> line.getString().startsWith(trigger + ",")).findFirst().orElse(null);
    }

    /** The key of the reason a line of {@code /bark triggers} gives: its last argument's, or empty if it has none. */
    private static String reasonKey(@Nullable Component line) {
        if (line != null && line.getContents() instanceof TranslatableContents translatable && translatable.getArgs().length > 0
                && translatable.getArgs()[translatable.getArgs().length - 1] instanceof Component why
                && why.getContents() instanceof TranslatableContents reason) {
            return reason.getKey();
        }
        return "";
    }

    /**
     * {@code /bark triggers} lists the triggers about the smith, with each one's event and priority, and whether it would
     * fire for the player now or the first reason it wouldn't, a translated one; the player is the command's own unless named.
     */
    @GameTest(maxTicks = 200)
    public void triggersExplainThemselves(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = room.smith(1, 1);
            smith.addTag("trig_explain");
            Client p = room.player("test-explain", 2, 2);
            String command = "bark triggers " + smith.getStringUUID() + " test-explain";
            List<Component> before = BarksMemoryTests.answers(helper, LevelBasedPermissionSet.GAMEMASTER, command);
            helper.assertTrue(!before.isEmpty() && before.getFirst().getString().equals("Triggers about " + smith.getName().getString()
                    + ", for test-explain:"), "it says whose triggers it lists, got " + texts(before));
            for (String line : List.of("barks_test:smith_talk, on right_click, priority 0: can fire now",
                    "barks_test:explain_once, on right_click, priority 1: can fire now",
                    "barks_test:quest_thanks, on right_click, priority 0: its checks don't hold",
                    "barks_test:quest_done, on event, priority 0: can fire now")) {
                helper.assertTrue(texts(before).contains(line), "it lists \"" + line + "\", got " + texts(before));
            }
            helper.assertTrue(reasonKey(lineFor(before, test("quest_thanks"))).equals("barks.triggers.why.checks"), "a reason is "
                    + "translated, got " + lineFor(before, test("quest_thanks")));

            helper.assertTrue(click(p, smith) == Answer.BLOCK && room.said(smith).equals(List.of("Just this once.")), "the once "
                    + "trigger plays on a click, got " + room.said(smith));
            List<Component> after = BarksMemoryTests.answers(helper, LevelBasedPermissionSet.GAMEMASTER, command);
            helper.assertTrue(texts(after).contains("barks_test:explain_once, on right_click, priority 1: used once already"),
                    "now it lists the once as used, got " + texts(after));
            helper.assertTrue(texts(after).contains("barks_test:smith_talk, on right_click, priority 0: can fire now"),
                    "and the smith's talk as able to fire still, got " + texts(after));
            helper.assertTrue(reasonKey(lineFor(after, test("explain_once"))).equals("barks.triggers.why.once"), "with the key "
                    + "barks.triggers.why.once, got " + lineFor(after, test("explain_once")));

            Barks.stop(smith);
            BarkSceneHandle scene = Barks.play(BarkScene.builder().then(smith, Bark.of(Component.literal("Busy.")).duration(400).build())
                    .build());
            // Run as P, an operator here, naming no player: P is the player.
            int seen = p.chats().size();
            helper.getLevel().getServer().getCommands().performPrefixedCommand(p.createCommandSourceStack()
                    .withPermission(LevelBasedPermissionSet.GAMEMASTER), "bark triggers " + smith.getStringUUID());
            List<Component> busy = p.chats().subList(seen, p.chats().size());
            scene.cancel();
            helper.assertTrue(!busy.isEmpty() && busy.getFirst().getString().endsWith(", for test-explain:"), "with no player named, "
                    + "the player is the command's own, got " + texts(busy));
            helper.assertTrue(texts(busy).contains("barks_test:smith_talk, on right_click, priority 0: it's in a scene or conversation")
                    && reasonKey(lineFor(busy, test("smith_talk"))).equals("barks.triggers.why.busy"), "a smith in a scene is busy, "
                    + "got " + texts(busy));
            for (String key : List.of("barks.triggers.why.checks", "barks.triggers.why.once", "barks.triggers.why.busy")) {
                helper.assertTrue(Language.getInstance().has(key), "Barks' en_us.json has " + key);
            }
            room.succeed();
        });
    }

    /** Fire, memory, mark and triggers need permission level 2, as {@code /bark say} does: a level 0 source can't run them. */
    @GameTest(maxTicks = 200)
    public void theCommandsNeedOp(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            Client p = room.player("test-commands-op", 2, 2);
            MinecraftServer server = helper.getLevel().getServer();
            CommandSourceStack levelZero = server.createCommandSourceStack().withPermission(LevelBasedPermissionSet.ALL);
            CommandSourceStack gamemaster = server.createCommandSourceStack().withPermission(LevelBasedPermissionSet.GAMEMASTER);
            CommandNode<CommandSourceStack> bark = server.getCommands().getDispatcher().getRoot().getChild("bark");
            for (String name : List.of("fire", "memory", "mark", "triggers")) {
                CommandNode<CommandSourceStack> node = bark.getChild(name);
                helper.assertTrue(node != null && node.canUse(gamemaster), "/bark " + name + " is there for level 2");
                helper.assertTrue(!node.canUse(levelZero), "and not for level 0");
            }
            Identifier mark = test("op_mark");
            BarksMemoryTests.answers(helper, LevelBasedPermissionSet.ALL, "bark mark set test-commands-op barks_test:op_mark");
            helper.assertTrue(!BarkMemory.shared(p).hasMark(mark), "run at level 0, /bark mark sets nothing");
            BarksMemoryTests.answers(helper, LevelBasedPermissionSet.GAMEMASTER, "bark mark set test-commands-op barks_test:op_mark");
            helper.assertTrue(BarkMemory.shared(p).hasMark(mark), "run at level 2, it sets the mark");
            room.succeed();
        });
    }

    // Triggers registered in Java, by the test mod as the game starts (see BarksTestContent), each on a tag of its own.

    /** The ids of the right-click triggers about an NPC that Barks' engine fires now. */
    private static List<Identifier> rightClickTriggers(Entity npc) {
        return engine().triggers().currentIndex().forNpc(TriggerOn.RIGHT_CLICK, npc).stream().map(TriggerRule::id).toList();
    }

    /**
     * {@code barks_test:java_talk}'s function builds a conversation for the player and the villager clicked, from what it is
     * told of the firing, and the conversation takes the click and holds the villager, as a file's does.
     */
    @GameTest(maxTicks = 200)
    public void aJavaTriggerBuildsForThePlayerAndNpc(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = tagged(room, 1, 1, "jsmith");
            Client p = room.player("test-java-talk", 2, 2);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "the Java trigger's conversation takes the click");
            BarkSceneHandle talk = conversationOf(p);
            helper.assertTrue(engine().sceneOf(BarkSpeaker.of(smith)).equals(Optional.of(talk)), "the villager clicked plays in it");
            helper.assertTrue(engine().triggers().runningOn(smith), "and it is the trigger's");
            helper.assertTrue(click(p, smith) == Answer.BLOCK && conversationOf(p) == talk, "so the next click is taken too, and "
                    + "starts nothing new");
            BarkTrigger.Context told = BarksTestContent.JAVA_TALK.get();
            helper.assertTrue(told != null && told.trigger().equals(test("java_talk")) && told.level() == helper.getLevel()
                    && told.player().equals(Optional.of(p)) && told.npc().equals(Optional.of(smith)), "the function is told the "
                    + "trigger, the level, P and the villager");
            helper.assertTrue(!remembered(test("java_talk"), smith, p), "with neither once nor wait, the firing isn't remembered, as a "
                    + "file trigger's isn't");
            room.succeedWhen(() -> helper.assertTrue(room.said(smith).equals(List.of("Hello, test-java-talk.")),
                    "the villager has not said the line built for P yet, got " + room.said(smith)));
        });
    }

    /** {@code barks_test:java_null}'s function builds nothing: nothing plays, and the click is as usual. */
    @GameTest(maxTicks = 200)
    public void aJavaTriggerReturningNullPlaysNothing(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_java_null");
            Client p = room.player("test-java-null", 2, 2);
            helper.assertTrue(rightClickTriggers(villager).equals(List.of(test("java_null"))), "the villager has the Java trigger, got "
                    + rightClickTriggers(villager));
            helper.assertTrue(click(p, villager) == Answer.USUAL, "a function that builds nothing leaves the click as usual");
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isEmpty(), "and starts nothing");
            helper.assertTrue(!engine().triggers().runningOn(villager), "nor holds the villager");
            room.succeed();
        });
    }

    /** {@code barks_test:java_file} plays the test pack's smith conversation, the villager clicked as its smith. */
    @GameTest(maxTicks = 200)
    public void aJavaTriggerCanPlayAFileConversation(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager smith = tagged(room, 1, 1, "trig_java_file");
            Client p = room.player("test-java-file", 2, 2);
            helper.assertTrue(click(p, smith) == Answer.BLOCK, "the Java trigger's file conversation takes the click");
            BarkSceneHandle talk = conversationOf(p);
            helper.assertTrue(engine().sceneOf(BarkSpeaker.of(smith)).equals(Optional.of(talk)), "the villager clicked plays the "
                    + "smith in it, though it isn't tagged smith");
            helper.assertTrue(engine().triggers().runningOn(smith), "and it is the trigger's");
            room.succeedWhen(() -> helper.assertTrue(room.said(smith).equals(List.of("Hello, stranger.")),
                    "the villager has not greeted P as barks_test:smith's smith yet, got " + room.said(smith)));
        });
    }

    /**
     * {@code check} and {@code once} work as a file's checks and once: a check that doesn't hold keeps the trigger from firing,
     * and a once is used per NPC and per player, as it fires.
     */
    @GameTest(maxTicks = 200)
    public void javaChecksAndOnce(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager never = tagged(room, 1, 1, "trig_java_never");
            Villager first = tagged(room, 3, 1, "trig_java_once");
            Villager second = tagged(room, 5, 1, "trig_java_once");
            Client p = room.player("test-java-once", 3, 3);
            Client q = room.player("test-java-once-q", 3, 4);
            Identifier once = test("java_once");
            helper.assertTrue(click(p, never) == Answer.USUAL, "a Java check that doesn't hold keeps its trigger from firing");
            helper.assertTrue(room.said(never).isEmpty(), "so nothing is said, got " + room.said(never));
            helper.assertTrue(click(p, first) == Answer.BLOCK, "a Java once fires the first time");
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(first), p), once).equals(Optional.of(gameTime(helper))),
                    "the villager's memory of P has it fired now");
            helper.assertTrue(click(p, first) == Answer.USUAL, "the second click is as usual");
            helper.assertTrue(click(p, second) == Answer.BLOCK, "another villager with it still plays: it's per NPC");
            Barks.stop(first); // P's line ends, so Q's click isn't P's line left to finish
            helper.assertTrue(click(q, first) == Answer.BLOCK, "and the first villager still plays for another player: it's per player");
            helper.assertTrue(room.said(first).equals(List.of("Once from Java.", "Once from Java.")), "saying its line again, got "
                    + room.said(first));
            room.succeed();
        });
    }

    /**
     * A Java check or function that throws counts as not holding, or as building nothing: its trigger steps aside to the next,
     * and the error is logged once for each trigger, not on each click. So does a check that fails to link, as one touching a
     * mod that isn't there does, which is an error, not an exception.
     */
    @GameTest(maxTicks = 200)
    public void aThrowingJavaCallbackIsContained(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_java_throws");
            Client p = room.player("test-java-throws", 2, 2);
            Identifier linkage = test("java_check_linkage");
            Identifier checkThrows = test("java_check_throws");
            Identifier saysThrows = test("java_says_throws");
            helper.assertTrue(rightClickTriggers(villager).equals(List.of(linkage, checkThrows, saysThrows, test("java_steady"))),
                    "the four are tried by priority, got " + rightClickTriggers(villager));
            // All on this tick, so no other test's code comes between.
            FileLog log = FileLog.attach(helper, 200, linkage.toString(), checkThrows.toString(), saysThrows.toString());
            List<Answer> answers = new ArrayList<>();
            try {
                for (int i = 0; i < 3; i++) {
                    answers.add(click(p, villager));
                    Barks.stop(villager); // so the next click says the line anew, not leaving it to finish
                }
            } finally {
                log.detach();
            }
            helper.assertTrue(answers.equals(List.of(Answer.BLOCK, Answer.BLOCK, Answer.BLOCK)), "each click is taken, got " + answers);
            helper.assertTrue(room.said(villager).equals(List.of("Still here.", "Still here.", "Still here.")), "by the trigger after the "
                    + "three that throw, each time, and never by those, got " + room.said(villager));
            // The two whose checks throw also step aside as their checks don't hold, which is logged at most once for each.
            List<String> warnings = log.lines.stream().filter(line -> line.contains(" failed with an error")).toList();
            helper.assertTrue(warnings.size() == 3, "three clicks log one warning for each trigger that throws, got " + log.lines);
            helper.assertTrue(warnings.stream().anyMatch(line -> line.contains(linkage + "'s check"))
                    && warnings.stream().anyMatch(line -> line.contains(checkThrows + "'s check"))
                    && warnings.stream().anyMatch(line -> line.contains(saysThrows + "'s function")), "each naming the trigger and what "
                    + "threw, got " + log.lines);
            List<String> others = log.lines.stream().filter(line -> !warnings.contains(line)).toList();
            helper.assertTrue(others.stream().allMatch(line -> line.contains(" stepped aside for test-java-throws's right-click on ")
                    && line.contains(": its checks don't hold (")), "the other lines say the checks didn't hold, got " + log.lines);
            helper.assertTrue(others.size() <= 2, "at most one for each of the two whose checks throw, got " + others);
            room.succeed();
        });
    }

    /**
     * The ticker checks each player's places in turn: a Java place that throws counts as the player not being in it, logged
     * once, and the player's other places are still checked, and fire. It throws an error that fails to link, which would end
     * the server's tick if it got out.
     */
    @GameTest(maxTicks = 200)
    public void aThrowingPlaceIsContained(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Client p = hearing(room.player(BarksTestContent.ENTER_THROWS, 2, 2));
            FileLog log = FileLog.attach(helper, 200, "barks_test:java_enter_throws");
            // The first check after joining only records where P is; P goes into ruins_thoughts' band once it has.
            after(helper, room, CHECK, () -> up(p, 145));
            after(helper, room, 4 * CHECK, () -> {
                log.detach();
                helper.assertTrue(heardTexts(p).equals(List.of("I've been here before.")), "the place checked after the one that throws "
                        + "fires, got " + heardTexts(p));
                helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains("place"), "the place that throws on each of "
                        + "P's checks is logged once, got " + log.lines);
                room.succeed();
            });
        });
    }

    /**
     * A trigger file's condition, a mod's check that fails to link as one touching an optional mod that isn't there does,
     * checked as a player comes near: it doesn't hold, the trigger after it plays, and it is logged once, not on each arrival.
     * The error would end the server's tick if it got out.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aThrowingConditionIsContained(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_near_linkage");
            Client p = room.player("test-near-linkage", 2, 2);
            away(p, villager, 10);
            FileLog log = FileLog.attach(helper, 200, "barks_test:near_linkage");
            long start = gameTime(helper);
            after(helper, room, CHECK, () -> away(p, villager, 3));
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(room.said(villager).equals(List.of("Still here.")), "coming near, the trigger after the one whose "
                        + "condition throws greets P, got " + room.said(villager));
                Barks.stop(villager); // so the next arrival says the line anew
                away(p, villager, 10);
            });
            after(helper, room, 3 * CHECK, () -> away(p, villager, 3));
            after(helper, room, 4 * CHECK, () -> {
                log.detach();
                helper.assertTrue(room.said(villager).equals(List.of("Still here.", "Still here.")), "and again as P comes back, never "
                        + "by the trigger whose condition throws, got " + room.said(villager));
                helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains("checks[0]")
                        && log.lines.getFirst().contains("condition barks_test:missing_mod"), "it is logged once, naming the check and "
                        + "the condition, got " + log.lines);
                helper.assertTrue(gameTime(helper) - start >= 4 * CHECK, "and the server ticked on throughout");
                room.succeed();
            });
        });
    }

    /** {@code /bark info trigger} knows a trigger registered in Java, as it knows a file's. */
    @GameTest
    public void infoKnowsAJavaTrigger(GameTestHelper helper) {
        String java = String.join("\n", BarksDataTests.run(helper, "bark info trigger barks_test:java_steady"));
        helper.assertTrue(java.equals("The trigger barks_test:java_steady was registered in Java"), "a trigger registered in Java says "
                + "so, got " + java);
        String file = String.join("\n", BarksDataTests.run(helper, "bark info trigger barks_test:smith_talk"));
        helper.assertTrue(file.contains("data/barks_test/barks/triggers/smith_talk.json"), "a file's names its file, got " + file);
        helper.succeed();
    }

    /**
     * {@code plays}: a scene a Java trigger builds, and a file's scene with the villager clicked as its guard and a farmer
     * found near the player, each holding the villager clicked and remembered as fired.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aJavaTriggerPlaysAScene(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager actor = tagged(room, 1, 1, "trig_java_scene");
            Villager guard = tagged(room, 5, 1, "trig_java_banter");
            Villager farmer = tagged(room, 7, 1, "banter_farmer");
            Client p = room.player("test-java-scene", 4, 3);
            helper.assertTrue(click(p, actor) == Answer.BLOCK, "the Java trigger's scene takes the click");
            helper.assertTrue(engine().sceneOf(BarkSpeaker.of(actor)).isPresent(), "the scene holds the villager clicked");
            helper.assertTrue(engine().triggers().runningOn(actor), "and it is the trigger's");
            helper.assertTrue(!remembered(test("java_scene"), actor, p), "with neither once nor wait, the firing isn't remembered");
            helper.assertTrue(click(p, guard) == Answer.BLOCK, "the file scene's trigger takes the click on its guard");
            BarkSceneHandle banter = engine().sceneOf(BarkSpeaker.of(guard)).orElseThrow(
                    () -> new AssertionError("the banter holds the guard"));
            helper.assertTrue(engine().sceneOf(BarkSpeaker.of(farmer)).equals(Optional.of(banter)), "with the farmer near P in it");
            helper.assertTrue(engine().triggers().runningOn(guard), "and it is the trigger's");
            helper.assertTrue(!remembered(test("java_banter"), guard, p), "nor this one's");
            room.succeedWhen(() -> {
                helper.assertTrue(room.said(actor).equals(List.of("A scene from Java.")), "the Java scene has not played yet, got "
                        + room.said(actor));
                helper.assertTrue(room.said(guard).contains("Quiet night."), "the banter has not begun yet, got " + room.said(guard));
            });
        });
    }

    /**
     * A Java scene with a speaker in another scene is refused, as a file's would be, not left waiting: the click steps aside
     * to the next trigger, nothing is remembered as fired, and the refusal is logged once, naming no speaker. Once the speaker
     * is free, it plays.
     */
    @GameTest(maxTicks = 200)
    public void aJavaSceneStepsAsideForABusySpeaker(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_java_scene_busy");
            Villager partner = tagged(room, 3, 1, "trig_java_partner");
            Client p = room.player("test-java-scene-busy", 2, 3);
            Identifier busy = test("java_scene_busy");
            BarkSceneHandle elsewhere = Barks.play(BarkScene.builder()
                    .then(partner, Bark.of(Component.literal("One moment.")).duration(400).build()).build());
            // All on this tick, so no other test's code comes between.
            FileLog log = FileLog.attach(helper, 200, busy.toString());
            List<Answer> answers = new ArrayList<>();
            try {
                for (int i = 0; i < 2; i++) {
                    answers.add(click(p, villager));
                    Barks.stop(villager); // so the next click says the line anew, not leaving it to finish
                }
            } finally {
                log.detach();
            }
            helper.assertTrue(answers.equals(List.of(Answer.BLOCK, Answer.BLOCK)), "each click is taken, got " + answers);
            helper.assertTrue(room.said(villager).equals(List.of("Another time.", "Another time.")), "by the next trigger, as the "
                    + "partner is in a scene, got " + room.said(villager));
            helper.assertTrue(engine().sceneOf(BarkSpeaker.of(partner)).equals(Optional.of(elsewhere)) && !elsewhere.isDone(),
                    "the partner's own scene goes on");
            helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains("One of its speakers is already in a scene or "
                    + "conversation") && !log.lines.getFirst().contains(partner.getStringUUID()), "the refusal is logged once, naming no "
                    + "speaker, got " + log.lines);
            elsewhere.cancel();
            helper.assertTrue(click(p, villager) == Answer.BLOCK, "with the partner free, the click is taken");
            Optional<BarkSceneHandle> scene = engine().sceneOf(BarkSpeaker.of(villager));
            helper.assertTrue(scene.isPresent() && engine().sceneOf(BarkSpeaker.of(partner)).equals(scene), "by the Java scene, the "
                    + "partner in it");
            helper.assertTrue(!remembered(busy, villager, p), "with neither once nor wait, its firing isn't remembered");
            room.succeed();
        });
    }

    /**
     * A Java conversation for a player already in one, which a mod started, switches them to it, as a file's does: their
     * click ends that conversation as PLAYER_LEFT and starts the Java one, its once used then, so the next trigger's line
     * isn't said.
     */
    @GameTest(maxTicks = 200)
    public void aJavaTalkSwitchesABusyPlayer(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_java_talk_busy");
            Villager other = room.villager(4, 1);
            Client p = room.player("test-java-talk-busy", 2, 3);
            Identifier talk = test("java_talk_busy");
            BarkConversationHandle already = Barks.talk(BarkConversation.builder("wait").moment(BarkMoment.builder("wait")
                    .then(other, Bark.of(Component.literal("Hold on.")).duration(400).build()).end().build()).build(), p);
            helper.assertTrue(engine().scenes().conversationOf(p.getUUID()).isPresent(), "P is in a conversation");
            helper.assertTrue(click(p, villager) == Answer.BLOCK, "the click is taken");
            helper.assertTrue(already.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "P's conversation ends as PLAYER_LEFT, "
                    + "got " + already.outcome());
            Optional<BarkSceneHandle> conversation = engine().scenes().conversationOf(p.getUUID());
            helper.assertTrue(conversation.isPresent() && engine().sceneOf(BarkSpeaker.of(villager)).equals(conversation),
                    "the Java conversation plays for P, with the villager in it");
            helper.assertTrue(fired(MemoryScope.of(BarkSpeaker.of(villager), p), talk).equals(Optional.of(gameTime(helper))),
                    "and its once is used now");
            room.succeedWhen(() -> helper.assertTrue(room.said(villager).equals(List.of("Got a minute?")), "the villager asks, and "
                    + "the next trigger's line isn't said, got " + room.said(villager)));
        });
    }

    /** The environment of tests that reload, as BarksDataTests names it: tests of one environment run together, apart. */
    private static final String RELOAD = "barks_test:reload";
    /** The world data pack only {@link #aFileReplacesAJavaTrigger} writes, which switches {@code barks_test:java_talk} off. */
    private static final String JAVA_OFF = "barks_test_java_off";

    /**
     * A pack's file of a Java trigger's id with {@code "enabled": false} switches it off: it stops firing, and the reload logs
     * the override as of a Java registration; with the file gone, it fires again. And a trigger registered while the server
     * runs fires from the next event on. It reloads, so it runs with the other tests that do.
     */
    @GameTest(environment = RELOAD, maxTicks = 1200)
    public void aFileReplacesAJavaTrigger(GameTestHelper helper) throws IOException {
        MinecraftServer server = helper.getLevel().getServer();
        Identifier javaTalk = test("java_talk");
        Room room = new Room(helper, 1200);
        Villager smith = tagged(room, 1, 1, "jsmith");
        Villager latecomer = tagged(room, 4, 1, "trig_java_late");
        Client p = room.player("test-java-off", 2, 2);
        room.run(() -> {
            helper.assertTrue(rightClickTriggers(smith).contains(javaTalk), "before the file, the Java trigger is the villager's, got "
                    + rightClickTriggers(smith));
            BarkTriggers.register(test("java_late"), BarkTrigger.onRightClick().who("trig_java_late")
                    .says(context -> Bark.of(Component.literal("Just in time.")).build()));
            helper.assertTrue(click(p, latecomer) == Answer.BLOCK, "a trigger registered while the server runs fires at once");
            helper.assertTrue(room.said(latecomer).equals(List.of("Just in time.")), "saying its line, got " + room.said(latecomer));
        });
        BarksData before = Definitions.current();
        FileLog log = FileLog.attach(helper, 1200, javaTalk.toString());
        BarksDataTests.writePack(server, JAVA_OFF, "a Java trigger switched off", "data/barks_test/barks/triggers/java_talk.json",
                "{\"enabled\": false}");
        BarksDataTests.cleanUpIfFailed(helper, JAVA_OFF, 1200, () -> BarksDataTests.run(helper, "reload"));
        // What the file did, found once its reload has finished: "" if all is well, else what went wrong, kept so that the
        // clean-up reload, which goes ahead either way, can't hide it.
        String[] found = {null};
        helper.succeedWhen(() -> {
            if (found[0] == null) {
                helper.assertTrue(Definitions.current() != before && Definitions.current().trigger(javaTalk).isPresent(),
                        "the reload has not finished");
                found[0] = switchedOff(p, smith, javaTalk, log);
                BarksDataTests.deletePack(server, JAVA_OFF);
                BarksDataTests.run(helper, "reload");
            }
            helper.assertTrue(found[0].isEmpty(), found[0]);
            helper.assertTrue(Definitions.current().trigger(javaTalk).isEmpty(), "the clean-up reload has not finished");
            helper.assertTrue(rightClickTriggers(smith).contains(javaTalk), "with the file gone, the Java trigger is back, got "
                    + rightClickTriggers(smith));
            log.detach();
            room.end();
        });
    }

    /** What a pack's file switching {@code barks_test:java_talk} off did wrong, once its reload has finished; "" for nothing. */
    private static String switchedOff(Client p, Villager smith, Identifier javaTalk, FileLog log) {
        if (rightClickTriggers(smith).contains(javaTalk)) {
            return "the file doesn't switch the Java trigger off, got " + rightClickTriggers(smith);
        }
        if (click(p, smith) != Answer.USUAL || engine().scenes().conversationOf(p.getUUID()).isPresent()) {
            return "a click on its villager isn't as usual";
        }
        if (log.lines.stream().noneMatch(line -> line.contains("overrides trigger " + javaTalk + " (from a Java registration)")
                && line.contains(JAVA_OFF))) {
            return "the reload doesn't log the override, naming the pack, as of a Java registration, got " + log.lines;
        }
        return "";
    }

    /** The test pack's conversation for one player ("audience": "player"), which a merchant role plays. */
    private static final Identifier PRIVATE_OFFER = test("private_offer");
    /** The test pack's scene for one player ("audience": "player"), which a speaker role plays. */
    private static final Identifier PRIVATE_WORD = test("private_word");
    /** The line of {@link #PRIVATE_OFFER}'s merchant, before its replies "Go on." and "Later.". */
    private static final String A_WORD = "A word, just between us.";

    /** The private copy a player has with an NPC, of a conversation for one player: the test fails if they have none. */
    private static BarkConversationHandle copyOf(Entity npc, ServerPlayer player) {
        BarkConversationHandle copy = Barks.conversationOf(npc, player).orElseThrow(() -> new AssertionError(player.getName().getString()
                + " has no conversation with " + npc));
        if (!copy.perPlayer()) {
            throw new AssertionError(player.getName().getString() + "'s conversation with " + npc + " is shared, not their private copy");
        }
        return copy;
    }

    /** Checks that a start was refused with this problem. */
    private static void assertRefused(GameTestHelper helper, BarkStart<?> start, String problem) {
        String got = start.problem().map(Component::getString).orElse("(none)");
        helper.assertTrue(!start.started() && got.equals(problem), "the start is refused with \"" + problem + "\", got " + start
                + ", \"" + got + "\"");
    }

    /**
     * A merchant whose right_click trigger plays a conversation for one player ("audience": "player"): each player who clicks
     * gets a private copy of their own at once, the other's playing on. Each player's chat has the merchant's line once, and
     * its replies once: their own copy's. One player's pick ends their copy alone.
     */
    @GameTest(maxTicks = 300)
    public void eachPlayerWhoClicksGetsTheirOwnCopy(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager merchant = merchant(helper, tagged(room, 1, 1, "trig_private_merchant"));
            Client p = room.player("test-copy-each-p", 2, 2);
            Client q = room.player("test-copy-each-q", 2, 1);
            helper.assertTrue(click(p, merchant) == Answer.BLOCK, "P's click is taken");
            helper.assertTrue(click(q, merchant) == Answer.BLOCK, "and so is Q's, on the same tick");
            BarkConversationHandle withP = copyOf(merchant, p);
            BarkConversationHandle withQ = copyOf(merchant, q);
            helper.assertTrue(withP != withQ && withP.player().equals(p.getUUID()) && withQ.player().equals(q.getUUID()),
                    "each click started a private copy for its player");
            helper.assertTrue(!withP.isDone() && !withQ.isDone(), "both play, got " + withP.outcome() + " and " + withQ.outcome());
            helper.assertTrue(Barks.scenesOf(merchant).size() == 2 && Barks.conversationOf(merchant).isEmpty(), "the merchant is in the two "
                    + "copies and in no shared conversation, got " + Barks.scenesOf(merchant));
            helper.assertTrue(engine().triggers().runningOn(merchant), "they are the trigger's");
            whileWaiting(helper, room, q, "Go on.", waited -> {}, 1, () -> {
                for (Client player : List.of(p, q)) {
                    String name = player.getName().getString();
                    helper.assertTrue(timesInChat(player, merchant, A_WORD) == 1, name + " was sent the merchant's line once, their own "
                            + "copy's, got " + player.chats());
                    helper.assertTrue(timesOffered(player, "Go on.") == 1, name + " was offered its replies once, got " + player.chats());
                }
                helper.assertTrue(p.pick("Go on.") == PickResult.ACCEPTED, "P's pick is accepted");
                room.succeedWhen(() -> {
                    helper.assertTrue(withP.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "and ends P's copy, got " + withP.outcome());
                    helper.assertTrue(!withQ.isDone(), "while Q's plays on, got " + withQ.outcome());
                });
            });
        });
    }

    /**
     * 0.17's rules of a click on an NPC a trigger's conversation holds, for each player apart. The player with a private copy
     * has their plain click taken, and their sneaking click goes on to trading, the copy playing on. Another player's click
     * follows the merchant's triggers as if it were free: a sneaking one passes them by, to trading, and a plain one starts
     * their own copy. A trigger whose file says "sneak_skips": false keeps its NPC held against the sneaking click of the
     * player whose copy it started, and fires for another player's.
     */
    @GameTest(maxTicks = 200)
    public void aPrivatePlayersPlainClickIsTakenAndTheirSneakPasses(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager merchant = merchant(helper, tagged(room, 1, 1, "trig_private_merchant"));
            Villager held = merchant(helper, tagged(room, 5, 1, "trig_private_held"));
            Client p = room.player("test-copy-clicks-p", 3, 2);
            Client q = room.player("test-copy-clicks-q", 3, 1);
            helper.assertTrue(click(p, merchant) == Answer.BLOCK, "P's click starts P's copy");
            BarkConversationHandle withP = copyOf(merchant, p);
            helper.assertTrue(click(p, merchant) == Answer.BLOCK, "P's next plain click is taken");
            helper.assertTrue(copyOf(merchant, p) == withP && Barks.scenesOf(merchant).size() == 1, "and starts nothing, got "
                    + Barks.scenesOf(merchant));
            p.setShiftKeyDown(true);
            helper.assertTrue(click(p, merchant) == Answer.USUAL, "P's sneaking click goes on to its usual action");
            interact(p, merchant);
            helper.assertTrue(trading(p, merchant), "which opens trading, got " + p.containerMenu);
            helper.assertTrue(!withP.isDone(), "while P's copy plays on, got " + withP.outcome());
            p.closeContainer();
            p.setShiftKeyDown(false);

            q.setShiftKeyDown(true);
            helper.assertTrue(click(q, merchant) == Answer.USUAL, "Q's sneaking click passes the merchant's trigger by, as at a free "
                    + "merchant");
            helper.assertTrue(Barks.conversationOf(merchant, q).isEmpty(), "and starts nothing for Q");
            q.setShiftKeyDown(false);
            helper.assertTrue(click(q, merchant) == Answer.BLOCK, "Q's plain click is taken");
            BarkConversationHandle withQ = copyOf(merchant, q);
            helper.assertTrue(withQ != withP && !withP.isDone(), "by Q's own copy, P's playing on");

            withP.cancel();
            withQ.cancel(); // a player is in one conversation at a time
            helper.assertTrue(click(p, held) == Answer.BLOCK, "P's click starts P's copy with the villager whose trigger keeps "
                    + "sneaking clicks");
            BarkConversationHandle heldP = copyOf(held, p);
            p.setShiftKeyDown(true);
            helper.assertTrue(click(p, held) == Answer.BLOCK, "with sneak_skips false, P's sneaking click is taken too");
            helper.assertTrue(copyOf(held, p) == heldP && Barks.scenesOf(held).size() == 1, "and starts nothing, got "
                    + Barks.scenesOf(held));
            q.setShiftKeyDown(true);
            helper.assertTrue(click(q, held) == Answer.BLOCK, "Q's sneaking click fires that trigger, as at a free villager");
            helper.assertTrue(copyOf(held, q) != heldP && !heldP.isDone(), "and starts Q's own copy, P's playing on");
            room.succeed();
        });
    }

    /**
     * A crier's near trigger plays a shared scene with it as R comes near. P, holding an emerald, clicks it: its right_click
     * trigger of a conversation for one player still fires for P through the shared scene, and P's private copy starts beside
     * it, the click taken. Q's click finds only its shared talk, which skips the crier the shared scene holds: Q's click is
     * taken all the same, as in 0.17, and starts nothing.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void sharedBanterDoesntBlockAPrivateConversation(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager crier = merchant(helper, tagged(room, 1, 1, "trig_crier"));
            Client p = room.player("test-copy-banter-p", 2, 2);
            Client q = room.player("test-copy-banter-q", 2, 1);
            Client r = room.player("test-copy-banter-r", 2, 2);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD));
            away(r, crier, 10);
            after(helper, room, CHECK, () -> away(r, crier, 3));
            after(helper, room, 2 * CHECK, () -> {
                BarkSceneHandle banter = Barks.sceneOf(crier).orElseThrow(() -> new AssertionError("R coming near starts the banter"));
                helper.assertTrue(!banter.perPlayer() && engine().triggers().runningOn(crier), "a shared scene, the near trigger's");
                helper.assertTrue(click(p, crier) == Answer.BLOCK, "P's click is taken");
                BarkConversationHandle withP = copyOf(crier, p);
                helper.assertTrue(!withP.isDone() && !banter.isDone(), "by P's private copy, the banter going on beside it, got "
                        + withP.outcome() + " and " + banter.outcome());
                helper.assertTrue(click(q, crier) == Answer.BLOCK, "Q's click is taken too");
                helper.assertTrue(engine().scenes().conversationOf(q.getUUID()).isEmpty() && Barks.scenesOf(crier).size() == 2,
                        "and starts nothing: the crier's shared talk skips it as busy, got " + Barks.scenesOf(crier));
                helper.assertTrue(!banter.isDone(), "the banter goes on, got " + banter.outcome());
                room.succeed();
            });
        });
    }

    /**
     * Q comes near a merchant while P's private copy with it plays, and the merchant's near trigger greets Q. A trigger's line
     * replaces what its NPC is saying, but it ends no private copy: P's plays on. P, whose copy wins over the merchant's other
     * lines, isn't sent the greeting, and still answers their copy.
     */
    @GameTest(maxTicks = 300, padding = ROOM)
    public void aGreetingForOnePlayerDoesntEndAnothersCopy(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager merchant = tagged(room, 1, 1, "trig_copy_greeter");
            Client p = room.player("test-copy-greet-p", 2, 2);
            Client q = room.player("test-copy-greet-q", 2, 2);
            away(q, merchant, -10);
            helper.assertTrue(click(p, merchant) == Answer.BLOCK, "P's click starts P's copy");
            BarkConversationHandle withP = copyOf(merchant, p);
            after(helper, room, CHECK, () -> away(q, merchant, -3));
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(saidInChat(q, merchant, "Well met, friend."), "Q coming near is greeted, got " + q.chats());
                helper.assertTrue(!withP.isDone(), "P's copy plays on, got " + withP.outcome());
                helper.assertTrue(!saidInChat(p, merchant, "Well met, friend."), "and P isn't sent the greeting, got " + p.chats());
                helper.assertTrue(!saidInChat(q, merchant, A_WORD), "nor Q P's copy's line, got " + q.chats());
            });
            after(helper, room, 2 * CHECK + 60, () -> {
                helper.assertTrue(offered(p, "Go on."), "P's copy offers its replies, got " + p.chats());
                helper.assertTrue(p.pick("Go on.") == PickResult.ACCEPTED, "and P's pick is accepted");
                room.succeedWhen(() -> {
                    helper.assertTrue(withP.outcome().equals(Optional.of(BarkOutcome.FINISHED)), "it ends P's copy, got " + withP.outcome());
                    helper.assertTrue(!saidInChat(p, merchant, "Well met, friend."), "P is never sent the greeting, got " + p.chats());
                });
            });
        });
    }

    /**
     * P's private copy with a merchant plays, and a line said to the merchant for P alone waits aside for it. Q comes near,
     * and the merchant's near trigger greets Q: its line replaces what the merchant is saying, but leaves the line waiting
     * for P be. That line isn't ended, and P is sent it once their copy ends.
     */
    @GameTest(maxTicks = 400, padding = ROOM)
    public void aGreetingLeavesALineWaitingForAPrivatePlayer(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            useTestTriggers(helper);
            Villager merchant = tagged(room, 1, 1, "trig_copy_greeter");
            Client p = room.player("test-copy-waits-p", 2, 2);
            Client q = room.player("test-copy-waits-q", 2, 2);
            away(q, merchant, -10);
            helper.assertTrue(click(p, merchant) == Answer.BLOCK, "P's click starts P's copy");
            BarkConversationHandle withP = copyOf(merchant, p);
            String forP = "This one is for you alone.";
            BarkHandle waiting = Barks.say(BarkSpeaker.of(merchant), Bark.of(Component.literal(forP)).to(List.of(p)).build());
            after(helper, room, CHECK, () -> away(q, merchant, -3));
            after(helper, room, 2 * CHECK, () -> {
                helper.assertTrue(saidInChat(q, merchant, "Well met, friend."), "Q coming near is greeted, got " + q.chats());
                helper.assertTrue(!waiting.isDone(), "the line for P alone still waits, got " + waiting.outcome());
                helper.assertTrue(!saidInChat(p, merchant, forP), "unsent while P's copy plays, got " + p.chats());
                helper.assertTrue(!withP.isDone(), "which plays on, got " + withP.outcome());
                withP.cancel();
                room.succeedWhen(() -> {
                    helper.assertTrue(saidInChat(p, merchant, forP), "once P's copy ends, P is sent the line that waited, got "
                            + p.chats() + ", the line " + waiting.outcome());
                    helper.assertTrue(!saidInChat(q, merchant, forP), "and Q never is, got " + q.chats());
                    helper.assertTrue(!saidInChat(p, merchant, "Well met, friend."), "nor P the greeting, got " + p.chats());
                });
            });
        });
    }

    /**
     * Idle chatter carries on while a villager's only scenes are private copies: P's copy keeps it neither busy nor speaking
     * for its chatter, whose line plays for Q. P, in their copy, isn't sent it.
     */
    @GameTest(environment = CHATTER, maxTicks = 400, padding = ROOM)
    public void chatterCarriesOnDuringPrivateCopies(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "chatty");
            villager.addTag("trig_private_merchant");
            Client p = room.player("test-chatter-copy-p", 2, 2);
            Client q = room.player("test-chatter-copy-q", 3, 2);
            helper.assertTrue(click(p, villager) == Answer.BLOCK, "P's click starts P's copy");
            BarkConversationHandle withP = copyOf(villager, p);
            room.succeedWhen(() -> {
                List<String> chatter = room.said(villager).stream().filter(CHATTER_LINES::contains).toList();
                helper.assertTrue(!chatter.isEmpty(), "the villager hasn't chattered yet, got " + room.said(villager));
                helper.assertTrue(!withP.isDone(), "it chatters while P's copy plays, got " + withP.outcome());
                helper.assertTrue(saidInChat(q, villager, chatter.getFirst()), "Q is sent the chatter, got " + q.chats());
                helper.assertTrue(!saidInChat(p, villager, chatter.getFirst()), "and P, in their copy, isn't, got " + p.chats());
            });
        });
    }

    /**
     * Two idle triggers on one villager, whose only player near is P, in a private copy with it. A chatter line, which would
     * reach P alone, waits aside for them, and while it waits the villager counts as speaking, so neither trigger gives it
     * another. The villager's trigger tag is taken off, so no fresh chatter comes, and P's copy ends: P is sent the one line
     * that waited, and no backlog after it.
     */
    @GameTest(environment = CHATTER, maxTicks = 400, padding = 32)
    public void chatterWaitingForAPrivatePlayerDoesntPileUp(GameTestHelper helper) {
        Room room = new Room(helper, 400);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_pile");
            Client p = room.player("test-pile-p", 2, 2);
            BarkConversationHandle withP = Barks.talk(PRIVATE_OFFER, p, Map.of("merchant", BarkSpeaker.of(villager))).handle()
                    .orElseThrow(() -> new AssertionError("P's private offer doesn't start"));
            List<String> piled = List.of("Pile one.", "Pile two.");
            after(helper, room, 120, () -> {
                helper.assertTrue(!withP.isDone() && withP.perPlayer(), "P's copy plays, got " + withP.outcome());
                helper.assertTrue(room.said(villager).stream().noneMatch(piled::contains), "and no chatter has started, with only P "
                        + "to hear it, got " + room.said(villager));
                villager.removeTag("trig_pile");
                withP.cancel();
            });
            after(helper, room, 320, () -> {
                List<String> chatter = room.said(villager).stream().filter(piled::contains).toList();
                helper.assertTrue(chatter.size() == 1, "as P's copy ends, the one chatter line that waited plays, and nothing after it, "
                        + "got " + room.said(villager));
                helper.assertTrue(saidInChat(p, villager, chatter.getFirst()), "for P, got " + p.chats());
                room.succeed();
            });
        });
    }

    /**
     * A villager's idle trigger, which fires once a minute, gives it a chatter line while its only player near is P, in a
     * private copy with it: the line waits aside for P. As Q, in no copy, comes near, the line plays for Q at once, and P
     * isn't sent it.
     */
    @GameTest(environment = CHATTER, maxTicks = 300, padding = 32)
    public void aWaitingChatterLinePlaysOnceAnotherPlayerComesNear(GameTestHelper helper) {
        Room room = new Room(helper, 300);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_pile_once");
            Client p = room.player("test-pile-once-p", 2, 2);
            Client q = room.player("test-pile-once-q", 2, 2);
            double floor = q.getY();
            up(q, floor + 40); // beyond the line's range
            BarkConversationHandle withP = Barks.talk(PRIVATE_OFFER, p, Map.of("merchant", BarkSpeaker.of(villager))).handle()
                    .orElseThrow(() -> new AssertionError("P's private offer doesn't start"));
            after(helper, room, 100, () -> {
                helper.assertTrue(!withP.isDone(), "P's copy plays, got " + withP.outcome());
                helper.assertTrue(!room.said(villager).contains("Pile once."), "and the chatter line hasn't started, with only P to "
                        + "hear it, got " + room.said(villager));
                up(q, floor);
            });
            after(helper, room, 105, () -> {
                helper.assertTrue(room.said(villager).contains("Pile once."), "within 5 ticks of Q coming near, the line plays, got "
                        + room.said(villager));
                helper.assertTrue(saidInChat(q, villager, "Pile once."), "for Q, got " + q.chats());
                helper.assertTrue(!saidInChat(p, villager, "Pile once."), "and not for P, in their copy, got " + p.chats());
                helper.assertTrue(!withP.isDone(), "whose copy plays on, got " + withP.outcome());
                room.succeed();
            });
        });
    }

    /**
     * P's click on a merchant starts its shared talk with P. P can't also have a private copy with it, which would hide their
     * own talk from them: P's next click is taken and starts nothing, and starting the conversation or the scene for one
     * player with P and the merchant is refused. Q, who has nothing with the merchant, gets a private copy through the
     * trigger P's click skipped.
     */
    @GameTest(maxTicks = 200)
    public void aPlayerInASharedConversationCantStartAPrivateOneWithTheSameNpc(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager merchant = merchant(helper, tagged(room, 1, 1, "trig_own_shared"));
            Client p = room.player("test-copy-own-p", 2, 2);
            Client q = room.player("test-copy-own-q", 2, 1);
            helper.assertTrue(click(p, merchant) == Answer.BLOCK, "P's click starts the merchant's shared talk");
            BarkConversationHandle shared = Barks.conversationOf(merchant).orElseThrow(() -> new AssertionError("a shared talk holds "
                    + "the merchant"));
            helper.assertTrue(!shared.perPlayer() && shared.player().equals(p.getUUID()), "with P");
            helper.assertTrue(click(p, merchant) == Answer.BLOCK, "P's next click is taken");
            helper.assertTrue(Barks.scenesOf(merchant).size() == 1 && Barks.conversationOf(merchant, p).equals(Optional.of(shared)),
                    "and starts no private copy for P, got " + Barks.scenesOf(merchant));
            assertRefused(helper, FileStarts.talk(engine(), PRIVATE_OFFER, p, Map.of("merchant", BarkSpeaker.of(merchant))),
                    "test-copy-own-p is already in a conversation.");
            assertRefused(helper, FileStarts.play(engine(), PRIVATE_WORD, helper.getLevel(), p.position(), p,
                    Map.of("speaker", BarkSpeaker.of(merchant))), "speaker's speaker is already talking.");
            helper.assertTrue(click(q, merchant) == Answer.BLOCK, "Q's click is taken");
            BarkConversationHandle withQ = copyOf(merchant, q);
            helper.assertTrue(!withQ.isDone() && !shared.isDone(), "by Q's own copy, beside P's talk");
            room.succeed();
        });
    }

    /**
     * P has a private copy of a scene for one player with a smith. A shared conversation of P's with the smith would be hidden
     * from P by that copy, so starting one by id is refused, as for a player already in a conversation. Q, who has no copy,
     * starts it. A shared scene near P, with a crier P has a copy with too, still plays: for P their copy wins until it ends.
     */
    @GameTest(maxTicks = 200)
    public void aPlayersPrivateCopyKeepsThemFromASharedConversationWithTheSameNpc(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            Villager smith = room.villager(1, 1);
            Villager crier = room.villager(3, 1);
            Client p = room.player("test-copy-keeps-p", 2, 2);
            Client q = room.player("test-copy-keeps-q", 2, 3);
            for (Villager npc : List.of(smith, crier)) {
                BarkStart<BarkSceneHandle> word = Barks.play(PRIVATE_WORD, p, Map.of("speaker", BarkSpeaker.of(npc)));
                helper.assertTrue(word.handle().filter(BarkSceneHandle::perPlayer).isPresent(), "P's private word with " + npc
                        + " starts as P's copy, got " + word);
            }
            Map<String, BarkSpeaker> withSmith = Map.of("smith", BarkSpeaker.of(smith));
            assertRefused(helper, Barks.talk(test("smith"), p, withSmith),
                    "test-copy-keeps-p is in a private scene or conversation with one of its speakers.");
            helper.assertTrue(Barks.conversationOf(p).isEmpty(), "P is in no conversation, got " + Barks.conversationOf(p));
            BarkStart<BarkConversationHandle> withQ = Barks.talk(test("smith"), q, withSmith);
            helper.assertTrue(withQ.handle().filter(talk -> !talk.perPlayer()).isPresent(), "Q's shared talk with the smith starts, got "
                    + withQ);
            BarkStart<BarkSceneHandle> banter = Barks.play(test("long_banter"), p, Map.of("crier", BarkSpeaker.of(crier)));
            helper.assertTrue(banter.handle().filter(scene -> !scene.perPlayer()).isPresent(), "and a shared scene near P with the "
                    + "crier plays, got " + banter);
            room.succeed();
        });
    }

    /**
     * P has a private copy of a scene for one player with a smith. A shared conversation built in Java with the smith, which
     * {@code Barks.talk} starts for P, would be hidden from P by that copy: it waits, holding the smith in no scene and
     * sending P nothing, until P's copy ends. Then it starts, and P is sent its line.
     */
    @GameTest(maxTicks = 200)
    public void aSharedConversationBuiltInJavaWaitsForItsPlayersPrivateCopy(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            Villager smith = room.villager(1, 1);
            Client p = room.player("test-copy-waits-p", 2, 2);
            BarkSceneHandle word = Barks.play(PRIVATE_WORD, p, Map.of("speaker", BarkSpeaker.of(smith))).handle()
                    .filter(BarkSceneHandle::perPlayer).orElseThrow(() -> new AssertionError("P's private word doesn't start as P's copy"));
            String hello = "Hello there, at last.";
            BarkConversationHandle talk = Barks.talk(BarkConversation.builder("hello").moment(BarkMoment.builder("hello")
                    .then(smith, Bark.of(Component.literal(hello)).build()).end().build()).build(), p);
            after(helper, room, 60, () -> {
                helper.assertTrue(!word.isDone(), "P's copy plays, got " + word.outcome());
                helper.assertTrue(!talk.isDone() && Barks.sceneOf(smith).isEmpty(), "and the shared talk waits, holding the smith in no "
                        + "scene, got " + talk.outcome() + " and " + Barks.sceneOf(smith));
                helper.assertTrue(!room.said(smith).contains(hello) && !saidInChat(p, smith, hello), "saying nothing, got "
                        + room.said(smith) + " and " + p.chats());
                word.cancel();
                room.succeedWhen(() -> helper.assertTrue(saidInChat(p, smith, hello), "once P's copy has ended, the talk starts and P is "
                        + "sent its line, got " + talk.outcome() + " and " + p.chats()));
            });
        });
    }

    /**
     * P is in a shared talk built in Java with a smith. A private copy of a scene for one player built in Java, which
     * {@code Barks.play} starts for P with the smith, would hide that talk from P: it waits, holding the smith in no scene of
     * its own and sending P nothing, until the talk ends. Then it starts, and P is sent its line.
     */
    @GameTest(maxTicks = 200)
    public void aPrivateCopyBuiltInJavaWaitsForItsPlayersSharedConversation(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            Villager smith = room.villager(1, 1);
            Client p = room.player("test-copy-waits-talk", 2, 2);
            BarkConversationHandle talk = Barks.talk(BarkConversation.builder("hold").moment(BarkMoment.builder("hold")
                    .then(smith, Bark.of(Component.literal("Hold on, I'm busy.")).duration(400).build()).end().build()).build(), p);
            String aside = "Just between us, later.";
            BarkSceneHandle copy = Barks.play(BarkScene.builder().perPlayer().then(smith, Bark.of(Component.literal(aside)).build()).build(), p);
            after(helper, room, 40, () -> {
                helper.assertTrue(!talk.isDone() && Barks.scenesOf(smith).size() == 1, "P's talk plays, alone with the smith, got "
                        + talk.outcome() + " and " + Barks.scenesOf(smith));
                helper.assertTrue(!copy.isDone() && !room.said(smith).contains(aside) && !saidInChat(p, smith, aside),
                        "and P's copy waits, saying nothing, got " + copy.outcome() + ", " + room.said(smith) + " and " + p.chats());
                talk.cancel();
                room.succeedWhen(() -> helper.assertTrue(saidInChat(p, smith, aside), "once P's talk has ended, the copy starts and P "
                        + "is sent its line, got " + copy.outcome() + " and " + p.chats()));
            });
        });
    }

    /**
     * Two smiths, and P has a private copy of a scene for one player with the nearer. Starting the test pack's smith talk, a
     * shared conversation, for P by id passes over the nearer smith, as the copy would hide the talk from P, and the farther
     * plays the role. Naming the nearer for the role is refused.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aSharedConversationsRolePassesOverAPlayersPrivateSpeaker(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            Villager near = room.smith(2, 1);
            Villager far = room.smith(7, 1);
            Client p = room.player("test-copy-passed-over", 2, 2);
            helper.assertTrue(Barks.play(PRIVATE_WORD, p, Map.of("speaker", BarkSpeaker.of(near))).handle()
                    .filter(BarkSceneHandle::perPlayer).isPresent(), "P's private word with the nearer smith starts as P's copy");
            assertRefused(helper, Barks.talk(test("smith"), p, Map.of("smith", BarkSpeaker.of(near))),
                    "test-copy-passed-over is in a private scene or conversation with one of its speakers.");
            BarkStart<BarkConversationHandle> talk = Barks.talk(test("smith"), p);
            helper.assertTrue(talk.started() && Barks.conversationOf(far).equals(talk.handle()), "the talk starts with the farther "
                    + "smith, got " + talk + " and " + Barks.conversationOf(far));
            room.succeed();
        });
    }

    /**
     * A Java place trigger halts whoever enters its place, in a shared talk its function builds, through the nearest guard.
     * The nearer of two guards is in a shared scene, where that talk would be refused, so the farther one, free, halts P,
     * as with no private copies anywhere. The trigger is reported busy on the nearer one.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aJavaPlaceTriggerTalksThroughTheFreeGuard(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager near = tagged(room, 2, 1, "trig_java_place_guard");
            Villager far = tagged(room, 6, 1, "trig_java_place_guard");
            Client p = room.player("test-place-guard", 2, 2);
            BarkSceneHandle watch = Barks.play(BarkScene.builder().then(near, Bark.of(Component.literal("On watch.")).duration(400).build())
                    .build());
            Identifier id = test("java_place_guard");
            TriggerRule rule = engine().triggers().currentIndex().forNpc(TriggerOn.PLACE, near).stream()
                    .filter(candidate -> candidate.id().equals(id)).findFirst().orElseThrow(() -> new AssertionError(id + " isn't indexed"));
            after(helper, room, 2 * CHECK, () -> p.addTag(BarksTestContent.GUARD_PLACE));
            room.succeedWhen(() -> {
                helper.assertTrue(Barks.conversationOf(far).filter(talk -> talk.player().equals(p.getUUID())).isPresent(),
                        "entering the place, P is halted by the farther guard, got " + Barks.conversationOf(far));
                helper.assertTrue(Barks.conversationOf(near).isEmpty() && !watch.isDone(), "and the nearer one keeps watch, got "
                        + Barks.conversationOf(near) + " and " + watch.outcome());
                Optional<String> why = engine().triggers().whyNot(rule, p, near).map(Component::getString);
                helper.assertTrue(why.equals(Optional.of("it's in a scene or conversation")), "the trigger is busy on the guard on "
                        + "watch, got " + why);
            });
        });
    }

    /**
     * A host's right_click trigger plays a shared scene in which the host says nothing, so only the trigger's hold holds the
     * host, not the engine's scenes. A plain click on it meanwhile is taken and fires none of its triggers, which would say a
     * line or play the scene again: only a private copy may start there. Once the scene is over, the click plays it again,
     * as in 0.17.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aClickThroughASharedHoldFiresNoSharedTrigger(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager host = tagged(room, 1, 1, "trig_silent_host");
            Villager herald = tagged(room, 3, 1, "silent_herald");
            Client p = room.player("test-silent-host", 2, 2);
            helper.assertTrue(click(p, host) == Answer.BLOCK, "P's click plays the host's scene");
            BarkSceneHandle scene = Barks.sceneOf(herald).orElseThrow(() -> new AssertionError("the herald is in no scene"));
            helper.assertTrue(Barks.sceneOf(host).isEmpty() && engine().triggers().holdOn(host, p) == Triggers.Hold.SHARED,
                    "the silent host is held by the trigger's hold alone, got " + Barks.sceneOf(host));
            helper.assertTrue(click(p, host) == Answer.BLOCK, "P's next click is taken");
            helper.assertTrue(room.said(host).isEmpty() && Barks.scenesOf(herald).equals(List.of(scene)), "and fires no shared "
                    + "trigger: no line, no second scene, got " + room.said(host) + " and " + Barks.scenesOf(herald));
            scene.cancel();
            after(helper, room, 1, () -> {
                helper.assertTrue(scene.isDone() && engine().triggers().holdOn(host, p) == Triggers.Hold.NONE, "the scene over, "
                        + "nothing holds the host, got " + scene.outcome());
                helper.assertTrue(click(p, host) == Answer.BLOCK, "and the click is taken");
                helper.assertTrue(Barks.sceneOf(herald).filter(again -> again != scene).isPresent(), "playing the scene again, as in "
                        + "0.17, got " + Barks.sceneOf(herald));
                room.succeed();
            });
        });
    }

    /**
     * A host's right_click trigger plays a shared scene in which the host says nothing, and its Java trigger's function
     * builds a private copy for a player holding an emerald, else a shared talk. Through the scene's hold, P's click, with
     * an emerald, starts P's private copy beside the scene; Q's, without, has its shared talk refused and logged, nothing
     * said or started. Both clicks are taken.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aJavaFunctionThroughASharedHoldStartsOnlyAPrivateCopy(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager host = tagged(room, 1, 1, "trig_either_host");
            Villager herald = tagged(room, 3, 1, "silent_herald");
            Client r = room.player("test-either-r", 2, 2);
            Client p = room.player("test-either-p", 2, 2);
            Client q = room.player("test-either-q", 2, 2);
            p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.EMERALD));
            helper.assertTrue(click(r, host) == Answer.BLOCK, "R's click plays the host's scene");
            BarkSceneHandle scene = Barks.sceneOf(herald).orElseThrow(() -> new AssertionError("the herald is in no scene"));
            helper.assertTrue(engine().triggers().holdOn(host, q) == Triggers.Hold.SHARED, "which holds the host");
            helper.assertTrue(click(p, host) == Answer.BLOCK, "P's click is taken");
            BarkConversationHandle withP = copyOf(host, p);
            helper.assertTrue(!withP.isDone(), "by P's private copy, got " + withP.outcome());
            FileLog log = FileLog.attach(helper, 10, test("java_either").toString());
            Answer qClick;
            try {
                qClick = click(q, host);
            } finally {
                log.detach();
            }
            helper.assertTrue(qClick == Answer.BLOCK, "Q's click is taken too");
            List<BarkSceneHandle> holding = Barks.scenesOf(host);
            helper.assertTrue(Barks.conversationOf(q).isEmpty() && holding.size() == 1 && holding.getFirst().perPlayer(),
                    "starting nothing: only P's copy holds the host, got " + holding);
            helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains("so only a per-player one can start beside it"),
                    "the shared talk is refused, and the refusal logged, got " + log.lines);
            helper.assertTrue(!scene.isDone(), "the scene plays on, got " + scene.outcome());
            room.succeed();
        });
    }

    /**
     * A Java hurt trigger plays a scene for one player that its function builds. Pricked by a cactus, with no player, its
     * start is refused, as it needs a player, and the refusal is logged once; hit by P, it plays as P's private copy.
     */
    @GameTest(maxTicks = 200)
    public void aJavaPerPlayerSceneNeedsAPlayer(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_java_hurt_private");
            Client p = room.player("test-java-hurt-private", 2, 2);
            FileLog log = FileLog.attach(helper, 200, test("java_hurt_private").toString());
            try {
                pricked(helper, villager);
                villager.damageCooldownTime = 0;
                pricked(helper, villager);
            } finally {
                log.detach();
            }
            helper.assertTrue(Barks.scenesOf(villager).isEmpty(), "pricked, it plays nothing, got " + Barks.scenesOf(villager));
            helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains("It is per player, so it needs a player."),
                    "the refusal is logged once, got " + log.lines);
            villager.damageCooldownTime = 0;
            hitBy(helper, p, villager);
            helper.assertTrue(Barks.sceneOf(villager, p).filter(BarkSceneHandle::perPlayer).isPresent() && Barks.sceneOf(villager).isEmpty(),
                    "hit by P, it plays the scene as P's private copy, got " + Barks.scenesOf(villager));
            room.succeed();
        });
    }

    /**
     * A Java trigger's function builds a shared talk of a villager and its friend. P has a private copy of a scene for one
     * player with the friend, which would hide the talk from P: P's click on the villager ends that copy as PLAYER_LEFT, and
     * the talk starts for P, with no refusal logged.
     */
    @GameTest(maxTicks = 200, padding = ROOM)
    public void aJavaTalkWithAPlayersPrivateSpeakerEndsTheirCopy(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_java_two");
            Villager friend = tagged(room, 3, 1, "java_two_other");
            Client p = room.player("test-java-two", 2, 2);
            BarkSceneHandle word = privateWord(helper, p, friend);
            FileLog log = FileLog.attach(helper, 10, test("java_two").toString());
            Answer answer;
            try {
                answer = click(p, villager);
            } finally {
                log.detach();
            }
            helper.assertTrue(answer == Answer.BLOCK, "P's click is taken");
            helper.assertTrue(word.outcome().equals(Optional.of(BarkOutcome.PLAYER_LEFT)), "P's copy with the friend ends as "
                    + "PLAYER_LEFT, got " + word.outcome());
            BarkConversationHandle talk = Barks.conversationOf(p).orElseThrow(() -> new AssertionError("P is in no conversation"));
            helper.assertTrue(!talk.perPlayer() && Barks.conversationOf(villager).equals(Optional.of(talk))
                    && Barks.conversationOf(friend).equals(Optional.of(talk)), "the talk plays for P, with the villager and the friend, "
                    + "got " + talk);
            helper.assertTrue(log.lines.isEmpty(), "and no refusal is logged, got " + log.lines);
            room.succeed();
        });
    }

    /**
     * A hurt trigger plays a scene for one player ("audience": "player"). Pricked by a cactus, with no player, its start is
     * refused, as at a place, and the refusal is logged once; hit by P, it plays as P's private copy.
     */
    @GameTest(maxTicks = 200)
    public void aHurtTriggersPerPlayerSceneNeedsAPlayer(GameTestHelper helper) {
        Room room = new Room(helper, 200);
        room.run(() -> {
            useTestTriggers(helper);
            Villager villager = tagged(room, 1, 1, "trig_hurt_private");
            Client p = room.player("test-copy-hurt", 2, 2);
            // All on this tick, so no other test's code comes between.
            FileLog log = FileLog.attach(helper, 200, test("hurt_private").toString());
            try {
                pricked(helper, villager);
                villager.damageCooldownTime = 0;
                pricked(helper, villager);
            } finally {
                log.detach();
            }
            helper.assertTrue(Barks.scenesOf(villager).isEmpty(), "pricked, it plays nothing, got " + Barks.scenesOf(villager));
            helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains("didn't start barks_test:private_word: "
                    + "barks_test:private_word is for one player, so it needs one"), "the refusal is logged once, got " + log.lines);
            villager.damageCooldownTime = 0;
            hitBy(helper, p, villager);
            BarkSceneHandle copy = Barks.sceneOf(villager, p).orElseThrow(() -> new AssertionError("hit by P, it plays the scene"));
            helper.assertTrue(copy.perPlayer() && Barks.sceneOf(villager).isEmpty(), "as P's private copy");
            room.succeed();
        });
    }

    /**
     * A trigger that never has a player can't play a scene for one player ("audience": "player"): a file's is a problem as
     * the data loads, and isn't loaded; a Java trigger's, which only the index can check, is logged as the triggers are
     * indexed, as it would never start. A hurt trigger, which may have a player, can play it.
     */
    @GameTest
    public void anIdleTriggerNamingAPerPlayerSceneIsAProblem(GameTestHelper helper) {
        Identifier scene = test("for_one");
        Identifier idle = test("idle_for_one");
        Identifier hurt = test("hurt_for_one");
        BarksData data = BarksDataLoader.load(List.of(
                new DataFile(DataFile.SCENE, scene, "barks_test", "data/barks_test/barks/scenes/for_one.json", JsonParser.parseString("""
                        {"roles": {"speaker": {"tag": "for_one"}}, "audience": "player", "steps": [{"role": "speaker", "text": "Psst."}]}""")),
                new DataFile(DataFile.TRIGGER, idle, "barks_test", "data/barks_test/barks/triggers/idle_for_one.json", JsonParser.parseString("""
                        {"on": "idle", "every": "5s", "scene": "barks_test:for_one", "role": "speaker"}""")),
                new DataFile(DataFile.TRIGGER, hurt, "barks_test", "data/barks_test/barks/triggers/hurt_for_one.json", JsonParser.parseString("""
                        {"on": "hurt", "scene": "barks_test:for_one", "role": "speaker"}"""))),
                JavaRegistrations.NONE, helper.getLevel().getServer().reloadableRegistries().lookup());
        helper.assertTrue(data.trigger(idle).isEmpty() && data.trigger(hurt).isPresent(), "the idle trigger doesn't load, and the hurt "
                + "one does, got " + data.triggers().keySet());
        String at = "data/barks_test/barks/triggers/idle_for_one.json (pack \"barks_test\"): scene: ";
        helper.assertTrue(data.problems().size() == 1 && data.problems().getFirst().startsWith(at)
                && data.problems().getFirst().contains("one player"), "it is a problem at its scene, got " + data.problems());

        Identifier java = test("java_idle_for_one");
        TriggerRule rule = new TriggerRule(java, TriggerOn.IDLE, Optional.of(new RoleSpec.Match(Optional.of("for_one"), Optional.empty())),
                List.of(), List.of(), 0, false, OptionalLong.empty(), false, true, false, 16, OptionalLong.of(100), Optional.empty(),
                Optional.empty(), Optional.empty(), new TriggerRule.Play.FileScene(scene, Optional.of("speaker")), java.toString());
        FileLog log = FileLog.attach(helper, 20, java.toString());
        try {
            TriggerIndex.of(data, Map.of(java, rule));
        } finally {
            log.detach();
        }
        helper.assertTrue(log.lines.size() == 1 && log.lines.getFirst().contains(scene.toString())
                && log.lines.getFirst().contains("one player"), "the Java trigger is logged as it is indexed, got " + log.lines);
        helper.succeed();
    }

    /** How many times the player was sent this villager's line in chat, as a reader without Barks is: "name: text". */
    private static long timesInChat(Client player, Villager villager, String text) {
        return player.chats().stream().filter(chat -> chat.getContents() instanceof TranslatableContents line
                && line.getKey().equals("barks.chat.line") && line.getArgs().length == 2
                && line.getArgs()[0] instanceof Component name && villager.getStringUUID().equals(name.getStyle().getInsertion())
                && line.getArgs()[1] instanceof Component said && said.getString().equals(text)).count();
    }

    /** How many messages in the player's chat offered them a reply with this text, which they could click (see {@link #offered}). */
    private static long timesOffered(Client player, String reply) {
        return player.chats().stream().filter(chat -> chat.getSiblings().stream().anyMatch(part -> part.getString().equals("[" + reply + "]")
                && part.getStyle().getClickEvent() instanceof ClickEvent.RunCommand)).count();
    }
}
