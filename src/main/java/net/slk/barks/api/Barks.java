package net.slk.barks.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.core.BarkServices;

/**
 * The entry point for showing speech bubbles. Call it on the server side, after mod initialization.
 *
 * <p>A line comes from a {@link BarkSpeaker}: an entity, a block, a point in the world or a spot on one player's screen. Each
 * method takes one, and has a shortcut taking an entity, which is the same as passing {@link BarkSpeaker#of(Entity)}.
 *
 * <p>Every method throws {@link IllegalStateException} if Barks has not finished loading.
 *
 * <p>Speakers take turns in a {@link BarkScene}, which {@link #play(BarkScene) play} starts. A branching
 * {@link BarkConversation} with a player, which Barks walks, is started by {@link #talk(BarkConversation, ServerPlayer) talk}.
 * Either may be marked per player, so that each start is a private copy for one player, and one speaker can be in private
 * copies with several players at once; {@link #play(BarkScene, ServerPlayer)} plays a per-player scene for its player.
 * A scene or conversation a data file defines is started by its id, with {@link #talk(Identifier, ServerPlayer, Map) talk}
 * and {@link #play(Identifier, ServerLevel, Vec3, Map) play}: its roles are filled as it starts, and the
 * {@link BarkStart} says why, if it didn't. As it plays, its commands run as the player, and a reply of its may be offered
 * only when a Minecraft predicate holds, or a check a mod registers in {@link BarkConditions} passes.
 *
 * <p>Threads: {@link #say(BarkSpeaker, Bark) say}, {@link #sayAll(BarkSpeaker, List) sayAll}, {@link #stop(BarkSpeaker) stop},
 * {@link #play(BarkScene) play}, with or without a player, and {@link #talk(BarkConversation, ServerPlayer) talk}, and the
 * methods of the {@link BarkHandle}s, {@link BarkSceneHandle}s and {@link BarkConversationHandle}s they return, may be called
 * from any thread; Barks moves the work onto the server thread. Callbacks added with {@link BarkHandle#onFinish} run on the
 * server thread: one added to a line that has already ended runs inline when called there, up to a nesting depth of 16, and is
 * deferred to the next server task after that. Callbacks of lines that end while the server shuts down are dropped.
 * {@link #isSpeaking(BarkSpeaker) isSpeaking}, {@link #sceneOf(BarkSpeaker) sceneOf} and
 * {@link #conversationOf(BarkSpeaker) conversationOf} with a speaker, with or without a player,
 * {@link #scenesOf(BarkSpeaker) scenesOf} and {@link #dataProblems() dataProblems} may be called from any thread too, but off
 * the server thread their answers may be momentarily stale. A start by id is an exception: filling roles reads the world, so
 * the {@code talk} and {@code play} that take an {@link Identifier} are called on the server thread only. So is
 * {@link #conversationOf(ServerPlayer) conversationOf} with a player, as the conversations waiting for their speakers are kept
 * there.
 */
public final class Barks {
    /** Barks' mod id and its identifier namespace. */
    public static final String MOD_ID = "barks";

    private Barks() {}

    /**
     * Makes a speaker say a plain line.
     *
     * @param speaker who or what speaks
     * @param text    the line
     * @return a handle for the line
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static BarkHandle say(BarkSpeaker speaker, Component text) {
        return BarkServices.get().say(speaker, text);
    }

    /**
     * Makes a speaker say a bark.
     *
     * @param speaker who or what speaks
     * @param bark    the bark
     * @return a handle for the line
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static BarkHandle say(BarkSpeaker speaker, Bark bark) {
        return BarkServices.get().say(speaker, bark);
    }

    /**
     * Builds a bark, and makes a speaker say it.
     *
     * @param speaker who or what speaks
     * @param bark    the builder to build
     * @return a handle for the line
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static BarkHandle say(BarkSpeaker speaker, Bark.Builder bark) {
        return BarkServices.get().say(speaker, bark.build());
    }

    /**
     * Makes a speaker say several barks in order.
     *
     * @param speaker who or what speaks
     * @param barks   the lines, in order
     * @return one handle per line, in the same order
     * @throws NullPointerException  if {@code barks} is null or holds null, or if {@code speaker} is null and {@code barks}
     *                               isn't empty; the barks before a null one are said all the same
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static List<BarkHandle> sayAll(BarkSpeaker speaker, List<Bark> barks) {
        return BarkServices.get().sayAll(speaker, barks);
    }

    /**
     * Stops what a speaker is saying and clears its queue: its bubbles end. Every scene and conversation it is in ends too, as
     * cancelled, the shared one and each player's private copy, and starts no more lines, but their bubbles already showing,
     * this speaker's included, play out, lingering and leaving as usual.
     *
     * @param speaker the speaker
     * @throws NullPointerException  if {@code speaker} is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static void stop(BarkSpeaker speaker) {
        BarkServices.get().stop(speaker);
    }

    /**
     * Tells whether a speaker has a line showing or queued, or is in a scene or conversation that is playing, shared or a
     * player's private copy: it asks whether the speaker is talking to anyone.
     *
     * @param speaker the speaker
     * @return true if it is speaking
     * @throws NullPointerException  if {@code speaker} is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static boolean isSpeaking(BarkSpeaker speaker) {
        return BarkServices.get().isSpeaking(speaker);
    }

    /**
     * Plays a scene: its speakers take turns, as {@link BarkScene} describes. It starts at once, unless one of its speakers is
     * in another shared scene or conversation, and then as soon as none is. The scene's server is that of its first speaker in
     * the world; a scene of screen spots alone plays on the server Barks serves. A scene played on the client is cancelled at
     * once, with one warning. A {@link BarkScene#perPlayer() per-player scene} needs its player, and is played with
     * {@link #play(BarkScene, ServerPlayer)}.
     *
     * @param scene the scene
     * @return a handle for the scene
     * @throws NullPointerException     if {@code scene} is null
     * @throws IllegalArgumentException if the scene is per player
     * @throws IllegalStateException    if Barks is not loaded yet
     */
    public static BarkSceneHandle play(BarkScene scene) {
        return BarkServices.get().play(scene);
    }

    /**
     * Plays a scene for a player. A {@link BarkScene#perPlayer() per-player scene} plays as that player's private copy, which
     * only they see, as {@link BarkScene} describes: it starts at once, unless one of its speakers is in another private copy
     * of theirs, or in a shared conversation of theirs, which the copy would hide from them, and then as soon as none is. It
     * never waits for a shared scene, another player's shared conversation or another player's copy. A shared scene plays as
     * {@link #play(BarkScene)} plays it, and the player changes nothing.
     *
     * @param scene  the scene
     * @param player the player a per-player scene is played for
     * @return a handle for the scene
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static BarkSceneHandle play(BarkScene scene, ServerPlayer player) {
        return BarkServices.get().play(scene, player);
    }

    /**
     * Starts a conversation with a player: Barks walks its moments, as {@link BarkConversation} describes, from its start. It
     * starts at once, unless one of its speakers is in another shared scene or conversation, or the player is in a private
     * copy with one, which would hide the conversation from them, and then as soon as none is. A
     * {@link BarkConversation#perPlayer() per-player conversation} starts the player's private copy, which waits only for
     * another private copy of theirs, or a shared conversation of theirs, with one of its speakers. It plays on its player's
     * server. A conversation started on the client, or before Barks serves a server, is cancelled at once, with the one
     * warning {@link #play(BarkScene) play} gives.
     *
     * @param conversation the conversation
     * @param player       the player it is with, whose replies they are and who must stay within talking distance
     * @return a handle for the conversation
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static BarkConversationHandle talk(BarkConversation conversation, ServerPlayer player) {
        return BarkServices.get().talk(conversation, player);
    }

    /**
     * Starts a data file's conversation with a player, by its id, every role filled as it starts:
     * {@link #talk(Identifier, ServerPlayer, Map)} with no roles named.
     *
     * @param conversation the conversation's id, as {@code mypack:dojo} for {@code data/mypack/barks/conversations/dojo.json}
     * @param player       the player it is with
     * @return its handle, or why it didn't start
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if called off the server thread, or Barks is not loaded yet
     */
    public static BarkStart<BarkConversationHandle> talk(Identifier conversation, ServerPlayer player) {
        return BarkServices.get().talk(conversation, player);
    }

    /**
     * Starts a data file's conversation with a player, by its id. It plays as one built in Java does, from the version of the
     * file loaded now: a reload while it plays changes the next start, not this one, but for the predicates its replies name
     * by id and the {@link BarkConditions} they name, which are looked up each time a moment's checks run.
     *
     * <p>Its roles are filled as it starts, in the order the file writes them. A role named here is played by the speaker
     * given. Any other is a block, a point or a spot on the player's screen, as the file says; the player, for the role
     * {@code player}; or the nearest entity within the file's search distance of the player that has the role's tag and type,
     * is alive, isn't the player, isn't busy, and plays no other role. A conversation for one player (its audience is
     * {@code player}) plays as the player's private copy (see {@link BarkConversation.Builder#perPlayer()}), and a speaker is
     * busy for it only while the player already has a scene or conversation with it: a private copy of theirs, or a shared
     * conversation of theirs. For a shared conversation, a speaker is busy while a shared scene or conversation holds it;
     * players' private copies with it don't count.
     *
     * <p>Nothing starts, and the start says why, if there's no conversation with this id; if the player is in a conversation
     * already, playing or waiting for its speakers; if this conversation is still starting for the player, as when it ends as
     * it starts and its {@code on_end}, or a {@link BarkEvents.ConversationEnded} listener, starts it again; if it is shared
     * and the player is in a private copy, of a scene or a conversation, with one of its speakers, which would hide it from
     * them; if the file has no role named here; if a role has no match, or each match is busy; if a speaker named here, a
     * block, a point, a screen spot or the player is busy; or if two roles have one speaker. So a command block that starts it
     * again and again never piles conversations up behind a busy speaker: unlike one built in Java, a file's conversation
     * never waits for its speakers. Each reason is logged once, until that file next starts or the data reloads; the start
     * says it every time.
     *
     * @param conversation the conversation's id
     * @param player       the player it is with, whose replies they are and who must stay within talking distance
     * @param roles        the speaker for each role named, by role name; the map is copied
     * @return its handle, or why it didn't start
     * @throws NullPointerException  if an argument, or a speaker in {@code roles}, is null
     * @throws IllegalStateException if called off the server thread, or Barks is not loaded yet
     */
    public static BarkStart<BarkConversationHandle> talk(Identifier conversation, ServerPlayer player, Map<String, BarkSpeaker> roles) {
        return BarkServices.get().talk(conversation, player, roles);
    }

    /**
     * Plays a data file's scene near a player, by its id: as {@link #play(Identifier, ServerLevel, Vec3, Map)} at the player,
     * whose screen its screen spots are on and who plays its role {@code player}. A scene for one player (its audience is
     * {@code player}) plays as this player's private copy (see {@link BarkScene.Builder#perPlayer()}).
     *
     * @param scene the scene's id, as {@code mypack:banter} for {@code data/mypack/barks/scenes/banter.json}
     * @param near  the player it plays near
     * @param roles the speaker for each role named, by role name; the map is copied
     * @return its handle, or why it didn't start
     * @throws NullPointerException  if an argument, or a speaker in {@code roles}, is null
     * @throws IllegalStateException if called off the server thread, or Barks is not loaded yet
     */
    public static BarkStart<BarkSceneHandle> play(Identifier scene, ServerPlayer near, Map<String, BarkSpeaker> roles) {
        return BarkServices.get().play(scene, near, roles);
    }

    /**
     * Plays a data file's scene at a place, by its id. It plays as one built in Java does, from the version of the file loaded
     * now. Its roles are filled as {@link #talk(Identifier, ServerPlayer, Map)} fills a conversation's, from the place, and its
     * blocks and points are in this level.
     *
     * <p>Nothing starts, and the start says why, if there's no scene with this id; for any reason a conversation's roles
     * refuse one; or, as there is no player, if the scene is for one player (its audience is {@code player}), or has a spot on
     * the screen or a line for the role {@code player}: {@link #play(Identifier, ServerPlayer, Map)} plays those near a
     * player. A file's scene never waits for its speakers.
     *
     * <p>Each reason a file's scene or conversation didn't start is logged once, until that file next starts or the data
     * reloads; the start says it every time.
     *
     * @param scene the scene's id
     * @param level the level of the place
     * @param at    the place
     * @param roles the speaker for each role named, by role name; the map is copied
     * @return its handle, or why it didn't start
     * @throws NullPointerException  if an argument, or a speaker in {@code roles}, is null
     * @throws IllegalStateException if called off the server thread, or Barks is not loaded yet
     */
    public static BarkStart<BarkSceneHandle> play(Identifier scene, ServerLevel level, Vec3 at, Map<String, BarkSpeaker> roles) {
        return BarkServices.get().play(scene, level, at, roles);
    }

    /**
     * Gives the shared scene a speaker is in. A speaker in a conversation is in the scene the conversation plays as, whose
     * handle stops and reports on the conversation (see {@link BarkConversationHandle}). Players' private copies aren't
     * counted: {@link #sceneOf(BarkSpeaker, ServerPlayer)} gives the scene a speaker is in for one player, and
     * {@link #scenesOf(BarkSpeaker)} every one it is in. A {@link BarkEvents.BeforeSay} listener learns a line's own scene from
     * {@link BarkEvents.BeforeSay#scene()}.
     *
     * @param speaker the speaker
     * @return the handle of the playing shared scene the speaker is in, or empty if it is in none: a scene that waits for
     *         another one's speakers hasn't got its speakers yet
     * @throws NullPointerException  if {@code speaker} is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static Optional<BarkSceneHandle> sceneOf(BarkSpeaker speaker) {
        return BarkServices.get().sceneOf(speaker);
    }

    /**
     * Gives the scene a speaker is in for a player: the player's private copy with it, if they have one playing, else the
     * shared scene it is in, which is what the player sees of it. It may be called from any thread, as
     * {@link #sceneOf(BarkSpeaker)} may.
     *
     * @param speaker the speaker
     * @param player  the player
     * @return the handle of the playing scene, or empty if the speaker is in none for that player
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static Optional<BarkSceneHandle> sceneOf(BarkSpeaker speaker, ServerPlayer player) {
        return BarkServices.get().sceneOf(speaker, player);
    }

    /**
     * Gives every playing scene a speaker is in: the shared one first, if there is one, then each player's private copy with
     * it, in the order they took the speaker. It may be called from any thread, as {@link #sceneOf(BarkSpeaker)} may.
     *
     * @param speaker the speaker
     * @return an immutable list of the scenes' handles, empty if the speaker is in none
     * @throws NullPointerException  if {@code speaker} is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static List<BarkSceneHandle> scenesOf(BarkSpeaker speaker) {
        return BarkServices.get().scenesOf(speaker);
    }

    /**
     * Gives the conversation a player is in, playing or waiting for its speakers to leave another scene or conversation: the
     * meaning in which a start by id refuses a player who is already in one. Their private copy of a per-player conversation
     * counts, as any conversation of theirs does, but a private copy of a scene doesn't. A player in more than one
     * conversation, which only a {@code talk} with a conversation built in Java can start, is in the one that started playing
     * first, else the one that has waited longest. The handle is the very one {@code talk} returned.
     *
     * @param player the player
     * @return the conversation's handle, or empty if the player is in none
     * @throws NullPointerException  if {@code player} is null
     * @throws IllegalStateException if called off the server thread, as a start by id is, or Barks is not loaded yet
     */
    public static Optional<BarkConversationHandle> conversationOf(ServerPlayer player) {
        return BarkServices.get().conversationOf(player);
    }

    /**
     * Gives the shared conversation a speaker is a speaker in, once it plays: a conversation that waits for another scene's
     * speakers hasn't got its speakers yet. It tells a conversation from a plain scene, which {@link #sceneOf(BarkSpeaker)
     * sceneOf} can't: for a speaker in a plain scene this is empty, and {@code sceneOf} finds the scene. Players' private
     * copies aren't counted: {@link #conversationOf(BarkSpeaker, ServerPlayer)} gives the one a speaker is in for one player.
     * The handle is the very one {@code talk} returned. It may be called from any thread, as {@code sceneOf} may.
     *
     * @param speaker the speaker
     * @return the conversation's handle, or empty if the speaker is in no shared one
     * @throws NullPointerException  if {@code speaker} is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static Optional<BarkConversationHandle> conversationOf(BarkSpeaker speaker) {
        return BarkServices.get().conversationOf(speaker);
    }

    /**
     * Gives the conversation a speaker is in for a player: the one that plays the scene {@link #sceneOf(BarkSpeaker,
     * ServerPlayer)} finds, which is the player's private copy with the speaker, if they have one playing, else the shared
     * one. It is empty when that scene is a plain scene, as the player's private copy of a scene wins over a shared
     * conversation. The handle is the very one {@code talk} returned. It may be called from any thread, as {@code sceneOf} may.
     *
     * @param speaker the speaker
     * @param player  the player
     * @return the conversation's handle, or empty if the speaker is in none for that player
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static Optional<BarkConversationHandle> conversationOf(BarkSpeaker speaker, ServerPlayer player) {
        return BarkServices.get().conversationOf(speaker, player);
    }

    /**
     * Gives the problems the most recent data load reported: at the server's start, after {@code /reload}, or as a live
     * source's change was kept, which loads every data file again with it (see {@link BarkLiveSource}); a refused change
     * leaves them as they were. They are each file that couldn't be read or has a mistake, each reference to something
     * missing, and problems that leave their file loaded, such as a predicate or condition named by id that nothing holds.
     * Each is the text the log prints after {@code "Barks data file problem: "}, and starts with its file when it has one, as
     * {@code <path> (pack "<pack id>"): }, or for an entry a mod put in a live source as
     * {@code <kind> <id> (live source "<namespace>"): }. A mod's tests can check its files with it.
     *
     * @return an immutable snapshot, which the next load replaces; empty when the load had nothing to report
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static List<String> dataProblems() {
        return BarkServices.get().dataProblems();
    }

    /**
     * Makes an entity say a plain line: {@link #say(BarkSpeaker, Component)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity that speaks
     * @param text    the line
     * @return a handle for the line
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static BarkHandle say(Entity speaker, Component text) {
        return BarkServices.get().say(BarkSpeaker.of(speaker), text);
    }

    /**
     * Makes an entity say a bark: {@link #say(BarkSpeaker, Bark)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity that speaks
     * @param bark    the bark
     * @return a handle for the line
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static BarkHandle say(Entity speaker, Bark bark) {
        return BarkServices.get().say(BarkSpeaker.of(speaker), bark);
    }

    /**
     * Builds a bark, and makes an entity say it: {@link #say(BarkSpeaker, Bark.Builder)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity that speaks
     * @param bark    the builder to build
     * @return a handle for the line
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static BarkHandle say(Entity speaker, Bark.Builder bark) {
        return BarkServices.get().say(BarkSpeaker.of(speaker), bark.build());
    }

    /**
     * Makes an entity say several barks in order: {@link #sayAll(BarkSpeaker, List)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity that speaks
     * @param barks   the lines, in order
     * @return one handle per line, in the same order
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static List<BarkHandle> sayAll(Entity speaker, List<Bark> barks) {
        return BarkServices.get().sayAll(BarkSpeaker.of(speaker), barks);
    }

    /**
     * Stops what an entity is saying and clears its queue: {@link #stop(BarkSpeaker)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static void stop(Entity speaker) {
        BarkServices.get().stop(BarkSpeaker.of(speaker));
    }

    /**
     * Tells whether an entity has a line showing or queued, or is in a scene: {@link #isSpeaking(BarkSpeaker)} with
     * {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity
     * @return true if it is speaking
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static boolean isSpeaking(Entity speaker) {
        return BarkServices.get().isSpeaking(BarkSpeaker.of(speaker));
    }

    /**
     * Gives the shared scene an entity is in: {@link #sceneOf(BarkSpeaker)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity
     * @return the handle of the playing shared scene the entity is in, or empty if it is in none
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static Optional<BarkSceneHandle> sceneOf(Entity speaker) {
        return BarkServices.get().sceneOf(BarkSpeaker.of(speaker));
    }

    /**
     * Gives the scene an entity is in for a player: {@link #sceneOf(BarkSpeaker, ServerPlayer)} with
     * {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity
     * @param player  the player
     * @return the handle of the playing scene, or empty if the entity is in none for that player
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static Optional<BarkSceneHandle> sceneOf(Entity speaker, ServerPlayer player) {
        return BarkServices.get().sceneOf(BarkSpeaker.of(speaker), player);
    }

    /**
     * Gives every playing scene an entity is in: {@link #scenesOf(BarkSpeaker)} with {@link BarkSpeaker#of(Entity)}.
     *
     * @param speaker the entity
     * @return an immutable list of the scenes' handles, the shared one first, empty if the entity is in none
     * @throws NullPointerException  if {@code speaker} is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static List<BarkSceneHandle> scenesOf(Entity speaker) {
        return BarkServices.get().scenesOf(BarkSpeaker.of(speaker));
    }

    /**
     * Gives the conversation an entity is in. A player is looked up as {@link #conversationOf(ServerPlayer)} looks one up, so
     * the overload a variable's type picks never matters; any other entity as a speaker, as
     * {@link #conversationOf(BarkSpeaker)} with {@link BarkSpeaker#of(Entity)} looks one up.
     *
     * @param entity the entity
     * @return the conversation's handle, or empty if the entity is in none
     * @throws NullPointerException  if {@code entity} is null
     * @throws IllegalStateException for a player, if called off the server thread; or if Barks is not loaded yet
     */
    public static Optional<BarkConversationHandle> conversationOf(Entity entity) {
        if (entity instanceof ServerPlayer player) {
            return BarkServices.get().conversationOf(player);
        }
        return BarkServices.get().conversationOf(BarkSpeaker.of(entity));
    }

    /**
     * Gives the conversation an entity is in for a player: {@link #conversationOf(BarkSpeaker, ServerPlayer)} with
     * {@link BarkSpeaker#of(Entity)}. The entity is a speaker here, even when it is a player.
     *
     * @param speaker the entity
     * @param player  the player
     * @return the conversation's handle, or empty if the entity is in none for that player
     * @throws NullPointerException  if an argument is null
     * @throws IllegalStateException if Barks is not loaded yet
     */
    public static Optional<BarkConversationHandle> conversationOf(Entity speaker, ServerPlayer player) {
        return BarkServices.get().conversationOf(BarkSpeaker.of(speaker), player);
    }
}
