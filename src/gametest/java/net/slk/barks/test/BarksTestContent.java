package net.slk.barks.test;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.fabric.api.resource.v1.pack.PackActivationType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Items;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.criteria.ObjectiveCriteria;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkArrival;
import net.slk.barks.api.BarkBubbleMotion;
import net.slk.barks.api.BarkConditions;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkCustomMove;
import net.slk.barks.api.BarkEdge;
import net.slk.barks.api.BarkEffect;
import net.slk.barks.api.BarkEffects;
import net.slk.barks.api.BarkEmotion;
import net.slk.barks.api.BarkEmotions;
import net.slk.barks.api.BarkMemory;
import net.slk.barks.api.BarkMoment;
import net.slk.barks.api.BarkPictures;
import net.slk.barks.api.BarkReplies;
import net.slk.barks.api.BarkReply;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkTag;
import net.slk.barks.api.BarkTags;
import net.slk.barks.api.BarkTextMotion;
import net.slk.barks.api.BarkTrigger;
import net.slk.barks.api.BarkTriggers;
import net.slk.barks.api.BarkValue;
import net.slk.barks.api.BarkValues;
import org.jspecify.annotations.Nullable;

/**
 * What the game tests' mod adds to Barks, on both sides: a tag, a large picture, some values, conditions and triggers, for
 * the data tests' actions a scoreboard objective, a command that throws, one that keeps the source it ran with and one that
 * sees a mark, and for the skins check a built-in resource pack that redraws Default, off until the check turns it on.
 *
 * <p>It also registers the common half of seven effects, whose client half {@link BarksTestClient} registers: three tags, a
 * text motion, a bubble motion, an arrival and an edge. Four emotions use the moves, each with a twin of the same moves
 * with its fallbacks in their place, as a client without the effects shows it.
 */
public class BarksTestContent implements ModInitializer {
    /** The objective the test pack's dojo counts each greet in, for each player: {@code scoreboard players add @s ... 1}. */
    static final String GREETS = "barks_test_greets";
    /**
     * The objective the test pack's restarts adds to each time its on_end runs
     * (BarksDataTests.aConversationRestartedByItsOwnEndDoesNotNest).
     */
    static final String RESTARTS = "barks_test_restarts";
    /** The tag the test pack's {@code barks_test:has_ready_tag} predicate and the {@code barks_test:ready} condition look for. */
    static final String READY = "barks_test_ready";
    /** The sources {@code /barks_test_probe} ran with, in order. */
    static final List<CommandSourceStack> PROBED = new CopyOnWriteArrayList<>();

    /**
     * What {@code /barks_test_saw_mark <mark>} saw each time it ran, in order: whether the player it ran as had the mark in
     * their shared memory then.
     *
     * @param player the player's UUID
     * @param mark the mark
     * @param had whether the player's shared memory had it
     */
    record SawMark(UUID player, Identifier mark, boolean had) {}

    /** What {@code /barks_test_saw_mark} saw, in order. */
    static final List<SawMark> SAW_MARK = new CopyOnWriteArrayList<>();

    /**
     * The built-in resource pack that redraws Default, {@code resourcepacks/default_redraw} in the test mod: off by default,
     * so only the skins check, which turns it on for one screenshot, sees the redraw. Its id is also its pack's id.
     */
    static final Identifier DEFAULT_REDRAW = Identifier.fromNamespaceAndPath("barks_test", "default_redraw");

    /** How many times {@code barks_test:asked} was worked out. */
    static final AtomicInteger ASKED = new AtomicInteger();
    /** The markup value {@code barks_test:grade} gives every reader: a rainbow S+, whose tags are longer than its words. */
    static final String GRADE = "<rainbow>S+</rainbow>";
    /** The markup value {@code barks_test:refusing_grade} gives: a pause, which a markup value can't hold, after a gold A. */
    static final String REFUSING_GRADE = "<gold>A</gold><pause:20>";
    /** What {@code barks_test:hook} runs each time it is worked out, for a test of a source that says a line itself; nothing if null. */
    static final AtomicReference<BiConsumer<BarkSpeaker, ServerPlayer>> HOOK = new AtomicReference<>();

    /** What {@code barks_test:java_talk}'s function was last told, as it built the conversation it plays; null before it is. */
    static final AtomicReference<BarkTrigger.Context> JAVA_TALK = new AtomicReference<>();
    /** The name of the player {@code barks_test:java_enter_throws}' place throws for: for anyone else, it holds for no one. */
    static final String ENTER_THROWS = "test-java-enter-throws";
    /** The tag a player has while inside the place of {@code barks_test:java_place_guard}, which a test gives it. */
    static final String GUARD_PLACE = "barks_test_guard_place";

    /** A tag effect that jitters its letters by up to {@code amount} pixels and now and then swaps one for a symbol. */
    static final Identifier JITTER = test("jitter");
    /** A tag effect that colours its letters gold, with a faint halo of copies around each. */
    static final Identifier GLOW = test("glow");
    /** A text motion effect that sways each letter up and down by {@code height} pixels. */
    static final Identifier SWAY = test("sway");
    /** A bubble motion effect that dims the bubble on every third tick, the ticks scaled by its {@code speed}. */
    static final Identifier FLICKER = test("flicker");
    /** An arrival effect of 16 ticks, which the text waits for: the box flickers open in steps, shaking sideways. */
    static final Identifier STATIC = test("static");
    /** An edge effect that crackles: a zigzag along the box's top and sides, which moves each tick. */
    static final Identifier CRACKLE = test("crackle");
    /** An emotion with the flicker at speed 2 as its bubble motion, falling back to a bob. */
    static final Identifier FLICKERING = test("flickering");
    /** An emotion with the static arrival, falling back to a pop. */
    static final Identifier STATIC_ARRIVAL = test("static_arrival");
    /** An emotion with the crackle as its edge, falling back to spiky. */
    static final Identifier CRACKLING = test("crackling");
    /** Dizzy, with the sway as its text motion, falling back to dizzy's own wobble. */
    static final Identifier SWAYING = test("swaying");
    /**
     * A tag effect whose extras run away: once its line has shown for a second, each letter draws a copy of itself and then
     * calls itself to draw the next, without end, so it runs out of stack inside Barks's drawing of a copy.
     */
    static final Identifier RUNAWAY = test("runaway");
    /** The test pack's emotion file that sets all three bubble parts as the test mod's moves, with fallbacks and settings. */
    static final Identifier EFFECTS = test("effects");

    private static Identifier test(String path) {
        return Identifier.fromNamespaceAndPath("barks_test", path);
    }

    private static Bark line(String text) {
        return Bark.of(Component.literal(text)).build();
    }

    /** The id of an emotion's twin: its moves with their fallbacks in place, as a client without the effects shows it. */
    static Identifier plain(Identifier emotion) {
        return Identifier.fromNamespaceAndPath(emotion.getNamespace(), emotion.getPath() + "_plain");
    }

    /** Registers an emotion, and its twin with its fallbacks in place of its custom moves. */
    private static void registerWithTwin(BarkEmotion emotion) {
        BarkEmotions.register(emotion);
        BarkEmotions.register(emotion.withFallbacks().toBuilder(plain(emotion.id())).build());
    }

    /** A deliberate error with no stack trace, so the warning that reports it has none to puzzle over in the test output. */
    static final class Deliberate extends IllegalStateException {
        Deliberate(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** A deliberate linkage error, as a check that touches a mod that isn't there throws, with no stack trace. */
    static final class DeliberateLinkage extends NoClassDefFoundError {
        DeliberateLinkage(String message) {
            super(message);
        }

        @Override
        public synchronized Throwable fillInStackTrace() {
            return this;
        }
    }

    /** The villager tagged {@code trig_java_partner} nearest to this one, within 10 blocks, or null. */
    private static @Nullable Villager partnerOf(Entity npc) {
        return nearestTagged(npc, "trig_java_partner");
    }

    /** The nearest villager to an NPC with this tag, within 10 blocks, or null. */
    private static @Nullable Villager nearestTagged(Entity npc, String tag) {
        return npc.level().getEntities(EntityTypes.VILLAGER, npc.getBoundingBox().inflate(10), villager -> villager.entityTags().contains(tag))
                .stream().min(Comparator.comparingDouble(npc::distanceToSqr)).orElse(null);
    }

    @Override
    public void onInitialize() {
        ResourceLoader.registerBuiltinPack(DEFAULT_REDRAW, FabricLoader.getInstance().getModContainer("barks-test").orElseThrow(),
                Component.literal("Barks test: Default redrawn"), PackActivationType.NORMAL);
        // Registered in Java and nowhere else: a client has it only because the server sends it (aServerOnlyJavaEmotionIsSent).
        BarkEmotions.register(BarkEmotion.builder(test("server_only")).textMotion(BarkTextMotion.wave()).build());
        BarkTags.register(BarkTag.builder(Identifier.fromNamespaceAndPath("barks_test", "technique"), ChatFormatting.DARK_AQUA)
                .bold()
                .build());
        // The effects, and the emotions that use them, each with its twin (BarksEffectsCheck, BarksMotionCheck's effects crowd).
        BarkEffects.register(BarkEffect.tag(JITTER).setting("amount", 1));
        BarkEffects.register(BarkEffect.tag(GLOW));
        BarkEffect sway = BarkEffects.register(BarkEffect.textMotion(SWAY).setting("height", 1));
        BarkEffect flicker = BarkEffects.register(BarkEffect.bubbleMotion(FLICKER).setting("speed", 1));
        BarkEffect staticArrival = BarkEffects.register(BarkEffect.arrival(STATIC).ticks(16).opensBeforeTyping(true));
        BarkEffect crackle = BarkEffects.register(BarkEffect.edge(CRACKLE));
        registerWithTwin(BarkEmotion.builder(FLICKERING).bubbleMotion(BarkBubbleMotion.bob())
                .custom(BarkCustomMove.of(flicker).setting("speed", 2)).build());
        registerWithTwin(BarkEmotion.builder(STATIC_ARRIVAL).arrive(BarkArrival.pop()).custom(BarkCustomMove.of(staticArrival)).build());
        registerWithTwin(BarkEmotion.builder(CRACKLING).edge(BarkEdge.spiky()).custom(BarkCustomMove.of(crackle)).build());
        registerWithTwin(BarkEmotions.DIZZY.toBuilder(SWAYING).custom(BarkCustomMove.of(sway)).build());
        // An effect that recurses without end, as a mod's effect may by mistake (BarksEffectsCheck.runawayEffect).
        BarkEffects.register(BarkEffect.tag(RUNAWAY));
        BarkValues.register(test("restock"), (speaker, reader) -> BarkValue.countdown(Duration.ofSeconds(272)));
        BarkValues.register(test("rift_boss"), (speaker, reader) -> BarkValue.done(false));
        BarkValues.register(test("stalkers"), (speaker, reader) -> BarkValue.progress(3, 3));
        BarkValues.register(test("greeting"),
                (speaker, reader) -> BarkValue.text(Component.translatableWithFallback("barks_test.greeting", "Hello")));
        BarkValues.register(test("reader_level"), (speaker, reader) -> BarkValue.number(reader.experienceLevel));
        BarkValues.register(test("asked"), (speaker, reader) -> BarkValue.number(ASKED.incrementAndGet()));
        BarkValues.register(test("throws"), (speaker, reader) -> {
            throw new IllegalStateException("a deliberately failing value (aFailingSourceIsMissing)");
        });
        BarkValues.register(test("nothing"), (speaker, reader) -> null);
        BarkValues.register(test("long"), (speaker, reader) -> BarkValue.text(Component.literal("a".repeat(300))));
        BarkValues.register(test("grade"), (speaker, reader) -> BarkValue.markup(Component.literal(GRADE)));
        BarkValues.register(test("refusing_grade"), (speaker, reader) -> BarkValue.markup(Component.literal(REFUSING_GRADE)));
        BarkValues.register(test("long_markup"), (speaker, reader) -> BarkValue.markup(Component.literal("<b>" + "a".repeat(300))));
        // Cut at 256 characters, which lands inside its </wave>.
        BarkValues.register(test("tag_cut_markup"),
                (speaker, reader) -> BarkValue.markup(Component.literal("<wave>" + "a".repeat(246) + "</wave><gold>x</gold>")));
        BarkValues.register(test("unencodable_markup"),
                (speaker, reader) -> BarkValue.markup(Component.translatable("barks_test.unencodable", Duration.ofSeconds(1))));
        // A translation argument can only be sent as text, a string, a number or a boolean: this text can't reach a client.
        BarkValues.register(test("unencodable"),
                (speaker, reader) -> BarkValue.text(Component.translatable("barks_test.unencodable", Duration.ofSeconds(1))));
        BarkValues.register(test("hook"), (speaker, reader) -> {
            BiConsumer<BarkSpeaker, ServerPlayer> hook = HOOK.get();
            if (hook != null) {
                hook.accept(speaker, reader);
            }
            return BarkValue.number(0);
        });
        // Tells which kind of speaker a line comes from, as a mod's value source is told its speaker.
        BarkValues.register(test("speaker_kind"), (speaker, reader) -> BarkValue.text(Component.literal(
                speaker.block().isPresent() ? "block" : speaker.point().isPresent() ? "point" : "other")));
        BarkPictures.useLargePicture(Identifier.fromNamespaceAndPath("minecraft", "totem_of_undying"));

        // Checks a data file's reply names as its condition (BarksDataTests.aJavaConditionHidesAReply), and a trigger's.
        BarkConditions.register(test("never"), player -> false);
        BarkConditions.register(test("ready"), player -> player.entityTags().contains(READY));
        // A condition that fails to link, as one touching an optional mod that isn't there does (BarksTriggersTests.
        // aThrowingConditionIsContained).
        BarkConditions.register(test("missing_mod"), player -> {
            throw new DeliberateLinkage("a deliberately missing class in a condition (aThrowingConditionIsContained)");
        });
        // Triggers registered in Java, here before any server exists, as a mod registers them (BarksTriggersTests' aJava...
        // tests), each about villagers of a tag of its own.
        BarkTriggers.register(test("java_talk"), BarkTrigger.onRightClick().who(EntityTypes.VILLAGER, "jsmith").talks(context -> {
            JAVA_TALK.set(context);
            Entity npc = context.npc().orElseThrow();
            ServerPlayer player = context.player().orElseThrow();
            return BarkConversation.builder("hello")
                    .moment(BarkMoment.builder("hello").then(npc, line("Hello, " + player.getName().getString() + ".")).end().build())
                    .build();
        }));
        BarkTriggers.register(test("java_null"), BarkTrigger.onRightClick().who("trig_java_null").talks(context -> null));
        BarkTriggers.register(test("java_file"), BarkTrigger.onRightClick().who(EntityTypes.VILLAGER, "trig_java_file")
                .talks(test("smith"), "smith"));
        BarkTriggers.register(test("java_never"), BarkTrigger.onRightClick().who("trig_java_never").check(player -> false)
                .says(context -> line("Never.")));
        BarkTriggers.register(test("java_once"), BarkTrigger.onRightClick().who("trig_java_once").once()
                .says(context -> line("Once from Java.")));
        // Four on one tag, tried in priority order: a check that fails to link, as one touching a missing mod would, a check
        // that throws, a line that throws, and one that works.
        BarkTriggers.register(test("java_check_linkage"), BarkTrigger.onRightClick().who("trig_java_throws").priority(3)
                .check(player -> {
                    throw new DeliberateLinkage("a deliberately missing class (aThrowingJavaCallbackIsContained)");
                })
                .says(context -> line("Never said.")));
        BarkTriggers.register(test("java_check_throws"), BarkTrigger.onRightClick().who("trig_java_throws").priority(2)
                .check(player -> {
                    throw new Deliberate("a deliberately failing check (aThrowingJavaCallbackIsContained)");
                })
                .says(context -> line("Never said.")));
        BarkTriggers.register(test("java_says_throws"), BarkTrigger.onRightClick().who("trig_java_throws").priority(1)
                .says(context -> {
                    throw new Deliberate("a deliberately failing line (aThrowingJavaCallbackIsContained)");
                }));
        BarkTriggers.register(test("java_steady"), BarkTrigger.onRightClick().who("trig_java_throws").says(context -> line("Still here.")));
        // A place whose test fails to link for one player, as the ticker checks every player's places (aThrowingPlaceIsContained).
        BarkTriggers.register(test("java_enter_throws"), BarkTrigger.onEntering(player -> {
            if (player.getName().getString().equals(ENTER_THROWS)) {
                throw new DeliberateLinkage("a deliberately missing class in a place (aThrowingPlaceIsContained)");
            }
            return false;
        }).priority(1).who("trig_java_enter").says(context -> line("Never said either.")));
        // Scenes: one built in Java, and a file's with the villager clicked as its guard (aJavaTriggerPlaysAScene).
        BarkTriggers.register(test("java_scene"), BarkTrigger.onRightClick().who("trig_java_scene")
                .plays(context -> BarkScene.builder().then(context.npc().orElseThrow(), line("A scene from Java.")).build()));
        BarkTriggers.register(test("java_banter"), BarkTrigger.onRightClick().who(EntityTypes.VILLAGER, "trig_java_banter")
                .plays(test("banter"), "guard"));
        // A scene with a partner, which steps aside to a line while the partner is in another scene
        // (aJavaSceneStepsAsideForABusySpeaker).
        BarkTriggers.register(test("java_scene_busy"), BarkTrigger.onRightClick().who("trig_java_scene_busy").priority(1).plays(context -> {
            Entity npc = context.npc().orElseThrow();
            Villager partner = partnerOf(npc);
            return partner == null ? null : BarkScene.builder().then(npc, line("Shall we?")).then(partner, line("Let's.")).build();
        }));
        BarkTriggers.register(test("java_scene_fallback"), BarkTrigger.onRightClick().who("trig_java_scene_busy")
                .says(context -> line("Another time.")));
        // A conversation used once, which a click starts even while its player is in another, ending that one, so the next
        // trigger's line isn't said (aJavaTalkSwitchesABusyPlayer).
        BarkTriggers.register(test("java_talk_busy"), BarkTrigger.onRightClick().who("trig_java_talk_busy").priority(1).once()
                .talks(context -> BarkConversation.builder("ask")
                        .moment(BarkMoment.builder("ask").then(context.npc().orElseThrow(), line("Got a minute?")).end().build())
                        .build()));
        BarkTriggers.register(test("java_talk_fallback"), BarkTrigger.onRightClick().who("trig_java_talk_busy")
                .says(context -> line("You look busy.")));
        // A conversation and a scene that wait for a reply with no time limit, which a trigger's minute ends, and a scene whose
        // waiting step offers no replies, which it doesn't (BarksTriggersTests.anUnansweredJavaTriggerEndsAfterAMinute).
        BarkTriggers.register(test("java_unanswered_talk"), BarkTrigger.onRightClick().who("trig_java_unanswered_talk")
                .talks(context -> BarkConversation.builder("ask")
                        .moment(BarkMoment.builder("ask").then(context.npc().orElseThrow(), line("Well?"))
                                .replies(BarkReplies.of(BarkReply.of("yes", Component.literal("Yes.")).end())).build())
                        .build()));
        BarkTriggers.register(test("java_unanswered_scene"), BarkTrigger.onRightClick().who("trig_java_unanswered_scene")
                .plays(context -> BarkScene.builder().then(context.npc().orElseThrow(), line("Well, then?"))
                        .waitHere("ask", BarkReplies.of(BarkReply.of("yes", Component.literal("Yes, then.")))).build()));
        BarkTriggers.register(test("java_held_scene"), BarkTrigger.onRightClick().who("trig_java_held_scene")
                .plays(context -> BarkScene.builder().then(context.npc().orElseThrow(), line("Hold on.")).waitHere("hold").build()));
        // A guard who halts whoever enters a place, in a shared talk: through the nearest guard no shared scene holds
        // (BarksTriggersTests.aJavaPlaceTriggerTalksThroughTheFreeGuard).
        BarkTriggers.register(test("java_place_guard"), BarkTrigger.onEntering(player -> player.entityTags().contains(GUARD_PLACE))
                .who("trig_java_place_guard").talks(context -> BarkConversation.builder("halt")
                        .moment(BarkMoment.builder("halt").then(context.npc().orElseThrow(), line("Halt! Who goes there?")).end().build())
                        .build()));
        // A host whose function builds a private copy for a player holding an emerald, else a shared talk
        // (BarksTriggersTests.aJavaFunctionThroughASharedHoldStartsOnlyAPrivateCopy).
        BarkTriggers.register(test("java_either"), BarkTrigger.onRightClick().who("trig_either_host").talks(context -> {
            boolean emerald = context.player().orElseThrow().getMainHandItem().is(Items.EMERALD);
            return BarkConversation.builder("word").perPlayer(emerald)
                    .moment(BarkMoment.builder("word").then(context.npc().orElseThrow(), line("Either way, a word.")).end().build())
                    .build();
        }));
        // A scene for one player on a hurt, which one with no player can't start (aJavaPerPlayerSceneNeedsAPlayer).
        BarkTriggers.register(test("java_hurt_private"), BarkTrigger.onHurt().who("trig_java_hurt_private")
                .plays(context -> BarkScene.builder().perPlayer().then(context.npc().orElseThrow(), line("You'll regret that.")).build()));
        // A shared talk of two, with the nearest villager tagged java_two_other (aJavaTalkWithAPlayersPrivateSpeakerEndsTheirCopy).
        BarkTriggers.register(test("java_two"), BarkTrigger.onRightClick().who("trig_java_two").talks(context -> {
            Entity npc = context.npc().orElseThrow();
            Villager other = nearestTagged(npc, "java_two_other");
            return other == null ? null : BarkConversation.builder("two")
                    .moment(BarkMoment.builder("two").then(npc, line("Meet my friend.")).then(other, line("Well met.")).end().build())
                    .build();
        }));
        // The dojo's greet and the restarts' on_end add to these objectives, which must be there before any test starts
        // them: a command on a missing objective fails, and is logged.
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            Scoreboard scoreboard = server.getScoreboard();
            for (String objective : List.of(GREETS, RESTARTS)) {
                if (scoreboard.getObjective(objective) == null) {
                    scoreboard.addObjective(objective, ObjectiveCriteria.DUMMY, Component.literal(objective),
                            ObjectiveCriteria.RenderType.INTEGER, false, null);
                }
            }
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, environment) -> {
            // A command whose code throws, as a broken mod's might (BarksDataTests.aFailedCommandIsLoggedAndTheConversationGoesOn).
            dispatcher.register(Commands.literal("barks_test_throw").executes(context -> {
                throw new IllegalStateException("a deliberately throwing command (aFailedCommandIsLoggedAndTheConversationGoesOn)");
            }));
            // Keeps the source it ran with (BarksDataTests.anActionRunsAsThePlayerWithAFunctionsPermission).
            dispatcher.register(Commands.literal("barks_test_probe").executes(context -> {
                PROBED.add(context.getSource());
                return 1;
            }));
            // Sees whether the player it runs as has a shared mark now, as a reply's run does (BarksMemoryTests.aPickSetsAMarkBeforeItsRun).
            dispatcher.register(Commands.literal("barks_test_saw_mark").then(Commands.argument("mark", IdentifierArgument.id()).executes(context -> {
                ServerPlayer player = context.getSource().getPlayerOrException();
                Identifier mark = IdentifierArgument.getId(context, "mark");
                SAW_MARK.add(new SawMark(player.getUUID(), mark, BarkMemory.shared(player).hasMark(mark)));
                return 1;
            })));
        });
    }
}
