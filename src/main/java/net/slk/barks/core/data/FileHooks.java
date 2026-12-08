package net.slk.barks.core.data;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.slk.barks.api.BarkOutcome;
import net.slk.barks.api.BarkPick;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.core.data.SceneTemplate.Step;
import net.slk.barks.core.memory.ConversationMemory;
import net.slk.barks.core.server.ConversationFlow;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a data file's scene or conversation does as it plays, beyond what one built in Java does: it sets and clears the file's
 * {@link Marks marks}, runs its actions ({@link Actions}) and works out its lines' checks ({@link Checks}), each about the
 * player, "this NPC" and the speakers by role, and it tells the {@link StartContext start} of each hand-off. The engine tells it
 * of each pick, before the mod's own pick callbacks: it applies the reply's marks, then runs its {@code run}, both as whoever
 * picked it, before the reply's lines. It tells it of each moment of a conversation as it begins, before its steps are worked
 * out: it applies the moment's marks, then runs its {@code run}, as the conversation's player, before the moment's lines' checks
 * and its replies' checks; and the engine then asks it whether each line is said, which it is if its checks hold, and for a
 * one-of, which of its lines may be picked, those whose checks hold. And it tells it of the end, before the mod's own finish
 * callbacks: it applies the marks of the conversation's {@code on_end} for that outcome, then runs its action, as the player,
 * unless they have left the game, which is logged instead. A reply or moment with {@code hand_off} tells the start as it is
 * picked or begins. A scene's pick is remembered after its action runs, under the scene's id and the waiting step's name, as the
 * engine remembers a conversation's (see {@link ConversationMemory}). {@link FileStarts} makes one for each start, from the
 * template it starts, and the engine calls it on the server thread.
 */
public final class FileHooks implements ConversationFlow.Hooks {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");

    /** The file, as its problems name it, which a failed command or check is logged with. */
    private final String file;
    /** The conversation's player, or null for a scene, which has no moments and no ending of its own. */
    private final @Nullable UUID player;
    private final @Nullable String playerName;
    private final @Nullable MinecraftServer server;
    /** The replies, by the waiting step or moment they are offered at, then by id. */
    private final Map<String, Map<String, Placed<ReplySpec>>> replies;
    /** The conversation's moments, by name; none for a scene. */
    private final Map<String, MomentSpec> moments;
    private final Map<BarkOutcome, EndSpec> endings;
    /** The scene's id, which its picks are remembered by, or null for a conversation, whose picks the engine remembers. */
    private final @Nullable Identifier scene;
    /**
     * The speakers by role, in the order filled, which a check or a mark with a role reads; a scene's picks go to their
     * memories.
     */
    private final Map<String, BarkSpeaker> roles;
    /** "This NPC" (see {@link FileStarts}), whose memory a check or a mark with no role and not shared reads, or null. */
    private final @Nullable Entity npc;
    /** What started it, which hears its hand-offs. */
    private final StartContext start;

    /** Something of the file, and its field in it. */
    private record Placed<T>(String field, T spec) {}

    private FileHooks(String file, @Nullable ServerPlayer player, Map<String, Map<String, Placed<ReplySpec>>> replies,
            Map<String, MomentSpec> moments, Map<BarkOutcome, EndSpec> endings, @Nullable Identifier scene, Map<String, BarkSpeaker> roles,
            @Nullable Entity npc, StartContext start) {
        this.file = file;
        this.player = player == null ? null : player.getUUID();
        this.playerName = player == null ? null : player.getName().getString();
        this.server = player == null ? null : player.level().getServer();
        this.replies = replies;
        this.moments = moments;
        this.endings = endings;
        this.scene = scene;
        this.roles = Collections.unmodifiableMap(new LinkedHashMap<>(roles));
        this.npc = npc;
        this.start = start;
    }

    /**
     * The hooks of a conversation file's run.
     *
     * @param file the file, as its problems name it
     * @param template the conversation as it starts
     * @param player the conversation's player
     * @param roles its roles' speakers
     * @param npc "this NPC", or null for the shared memory
     * @param start what started it
     */
    static FileHooks conversation(String file, ConversationTemplate template, ServerPlayer player, Map<String, BarkSpeaker> roles,
            @Nullable Entity npc, StartContext start) {
        Map<String, Map<String, Placed<ReplySpec>>> replies = new HashMap<>();
        template.moments().forEach((name, moment) -> replies(replies, name, "moments." + name, moment.replies()));
        return new FileHooks(file, player, replies, template.moments(), template.onEnd(), null, roles, npc, start);
    }

    /**
     * The hooks of a scene file's run: its replies' marks and actions, as a scene has no moments and no ending of its own,
     * and the memory of its picks.
     *
     * @param file the file, as its problems name it
     * @param id the scene's id, which its picks are remembered by
     * @param template the scene as it starts
     * @param roles its roles' speakers
     * @param npc "this NPC", or null for the shared memory
     * @param start what started it
     */
    static FileHooks scene(String file, Identifier id, SceneTemplate template, Map<String, BarkSpeaker> roles, @Nullable Entity npc,
            StartContext start) {
        Map<String, Map<String, Placed<ReplySpec>>> replies = new HashMap<>();
        List<Step> steps = template.steps();
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i) instanceof Step.Wait wait) {
                replies(replies, wait.name(), "steps[" + i + "]", wait.replies());
            }
        }
        return new FileHooks(file, null, replies, Map.of(), Map.of(), id, roles, npc, start);
    }

    /**
     * Gives the scene's id, which the engine gives its picks as their source: a conversation's picks have the conversation's
     * own id.
     *
     * @return the scene's id, or empty for a conversation's hooks
     */
    public Optional<Identifier> sceneId() {
        return Optional.ofNullable(scene);
    }

    /**
     * Gives the speakers of the run's roles by name, in the order they were filled, with the role {@code player} last when
     * there is a player (see {@link RoleFilling.Filled}).
     *
     * @return the roles' speakers, an immutable map
     */
    public Map<String, BarkSpeaker> roles() {
        return roles;
    }

    private static void replies(Map<String, Map<String, Placed<ReplySpec>>> replies, String step, String field, List<ReplySpec> specs) {
        Map<String, Placed<ReplySpec>> byId = replies.computeIfAbsent(step, name -> new HashMap<>());
        for (int i = 0; i < specs.size(); i++) {
            byId.put(specs.get(i).id(), new Placed<>(field + ".replies[" + i + "]", specs.get(i)));
        }
    }

    /**
     * Hears a pick the scene or conversation accepted, before the reply's own lines play: the reply's marks are set and
     * cleared, then its action runs, both as the player who picked it, as the pick is remembered as theirs; then a hand-off is
     * told. A scene's pick is then remembered.
     *
     * @param pick the pick
     */
    public void onPick(BarkPick pick) {
        Placed<ReplySpec> reply = replies.getOrDefault(pick.step(), Map.of()).get(pick.reply().id());
        if (reply != null) {
            ReplySpec spec = reply.spec();
            Marks.apply(spec.setMarks(), spec.clearMarks(), context(pick.player(), reply.field()));
            spec.run().ifPresent(run -> Actions.run(file, reply.field() + ".run", run, pick.player()));
            if (spec.handOff()) {
                start.onHandOff().run();
            }
        }
        if (scene != null) {
            ConversationMemory.recordPick(scene, pick, roles.values());
        }
    }

    /**
     * Hears a moment of the conversation begin, before its lines' checks and its replies' checks run: its marks are set and
     * cleared, then its action runs, as the conversation's player; then a hand-off is told.
     *
     * @param moment the moment's name
     */
    @Override
    public void momentBegins(String moment) {
        MomentSpec spec = moments.get(moment);
        if (spec == null) {
            return;
        }
        String field = "moments." + moment;
        if (!spec.setMarks().isEmpty() || !spec.clearMarks().isEmpty() || spec.run().isPresent()) {
            ServerPlayer with = inTheGame(field);
            if (with != null) {
                Marks.apply(spec.setMarks(), spec.clearMarks(), context(with, field));
                spec.run().ifPresent(run -> Actions.run(file, field + ".run", run, with));
            }
        }
        if (spec.handOff()) {
            start.onHandOff().run();
        }
    }

    /**
     * Tells whether a line of a moment is said as it begins: it is if it has no checks, or they hold for the conversation's
     * player, who must be in the game.
     *
     * @param moment the moment's name
     * @param index the line's index among the moment's lines
     * @return true to say it
     */
    @Override
    public boolean saysLine(String moment, int index) {
        MomentSpec spec = moments.get(moment);
        if (spec == null || index >= spec.lines().size()) {
            return true;
        }
        return holds(spec.lines().get(index), "moments." + moment + ".lines[" + index + "]");
    }

    /**
     * Tells whether a line of a one-of of a moment may be picked as the moment begins: it may if it has no checks, or they
     * hold for the conversation's player, who must be in the game.
     *
     * @param moment the moment's name
     * @param index the one-of's index among the moment's lines
     * @param alternative the line's index among the one-of's
     * @return true if it may be picked
     */
    @Override
    public boolean saysAlternative(String moment, int index, int alternative) {
        MomentSpec spec = moments.get(moment);
        if (spec == null || index >= spec.lines().size() || alternative >= spec.lines().get(index).alternatives().size()) {
            return true;
        }
        TurnSpec line = spec.lines().get(index).alternatives().get(alternative);
        return holds(line, "moments." + moment + ".lines[" + index + "].one_of[" + alternative + "]");
    }

    /** Whether a line has no checks, or they hold for the conversation's player, who must be in the game. */
    private boolean holds(TurnSpec line, String field) {
        if (line.checks().isEmpty()) {
            return true;
        }
        ServerPlayer with = server == null || player == null ? null : server.getPlayerList().getPlayer(player);
        return with != null && Checks.all(line.checks(), context(with, field + ".checks"));
    }

    /**
     * Hears the scene or conversation end: the marks of the conversation's ending for how it ended are set and cleared, then
     * its action runs, as its player.
     *
     * @param outcome how it ended
     */
    public void onEnd(BarkOutcome outcome) {
        EndSpec end = endings.get(outcome);
        if (end == null) {
            return;
        }
        String field = "on_end." + outcome.name().toLowerCase(Locale.ROOT);
        ServerPlayer with = inTheGame(field);
        if (with == null) {
            return;
        }
        Marks.apply(end.setMarks(), end.clearMarks(), context(with, field));
        end.run().ifPresent(run -> Actions.run(file, field, run, with));
    }

    /** What a check or a mark at a field is about: the player, "this NPC" and the speakers by role. */
    private CheckContext context(ServerPlayer with, String field) {
        return new CheckContext(with, npc, roles, file + ": " + field);
    }

    /** The conversation's player, or null, logged as skipping what the field does, for a player no longer in the game. */
    private @Nullable ServerPlayer inTheGame(String field) {
        ServerPlayer with = server == null || player == null ? null : server.getPlayerList().getPlayer(player);
        if (with == null) {
            LOGGER.info("{}: {}: skipped, as {} left the game", file, field, playerName);
        }
        return with;
    }
}
