package net.slk.barks.core;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;
import net.slk.barks.api.Bark;
import net.slk.barks.api.BarkConversation;
import net.slk.barks.api.BarkConversationHandle;
import net.slk.barks.api.BarkHandle;
import net.slk.barks.api.BarkScene;
import net.slk.barks.api.BarkSceneHandle;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkStart;
import net.slk.barks.core.server.PickResult;

/** The engine behind {@link net.slk.barks.api.Barks}. Mods do not implement or call this. */
public interface BarkService {
    /**
     * Says a plain line.
     *
     * @param speaker who or what speaks
     * @param text    the line
     * @return a handle for the line
     */
    BarkHandle say(BarkSpeaker speaker, Component text);

    /**
     * Says a bark.
     *
     * @param speaker who or what speaks
     * @param bark    the bark
     * @return a handle for the line
     */
    BarkHandle say(BarkSpeaker speaker, Bark bark);

    /**
     * Says several barks in order.
     *
     * @param speaker who or what speaks
     * @param barks   the lines, in order
     * @return one handle per line, in the same order
     */
    List<BarkHandle> sayAll(BarkSpeaker speaker, List<Bark> barks);

    /**
     * Stops everything the speaker is saying and removes its queued lines, and ends every scene it is in, shared or private.
     *
     * @param speaker the speaker
     */
    void stop(BarkSpeaker speaker);

    /**
     * Tells whether the speaker has a line showing or queued, or is in a scene that is playing, shared or private.
     *
     * @param speaker the speaker
     * @return true if it is speaking
     */
    boolean isSpeaking(BarkSpeaker speaker);

    /**
     * Plays a shared scene.
     *
     * @param scene the scene
     * @return a handle for the scene
     * @throws IllegalArgumentException if the scene is per player
     */
    BarkSceneHandle play(BarkScene scene);

    /**
     * Plays a scene for a player: a per-player scene as the player's private copy, a shared one as {@link #play(BarkScene)}
     * does.
     *
     * @param scene  the scene
     * @param player the player a per-player scene is played for
     * @return a handle for the scene
     */
    BarkSceneHandle play(BarkScene scene, ServerPlayer player);

    /**
     * Starts a conversation with a player.
     *
     * @param conversation the conversation
     * @param player       the player it is with
     * @return a handle for the conversation
     */
    BarkConversationHandle talk(BarkConversation conversation, ServerPlayer player);

    /**
     * Starts a data file's conversation with a player, by its id, every role filled as it starts. Called on the server thread
     * only.
     *
     * @param conversation the conversation's id
     * @param player       the player it is with
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    BarkStart<BarkConversationHandle> talk(Identifier conversation, ServerPlayer player);

    /**
     * Starts a data file's conversation with a player, by its id, these roles taken by these speakers and every other filled
     * as it starts. Called on the server thread only.
     *
     * @param conversation the conversation's id
     * @param player       the player it is with
     * @param roles        the speakers for some of its roles, by role name
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    BarkStart<BarkConversationHandle> talk(Identifier conversation, ServerPlayer player, Map<String, BarkSpeaker> roles);

    /**
     * Plays a data file's scene near a player, by its id, these roles taken by these speakers and every other filled from
     * the player. Called on the server thread only.
     *
     * @param scene the scene's id
     * @param near  the player it plays near
     * @param roles the speakers for some of its roles, by role name
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    BarkStart<BarkSceneHandle> play(Identifier scene, ServerPlayer near, Map<String, BarkSpeaker> roles);

    /**
     * Plays a data file's scene at a place, by its id, these roles taken by these speakers and every other filled from the
     * place. Called on the server thread only.
     *
     * @param scene the scene's id
     * @param level the level of the place
     * @param at    the place
     * @param roles the speakers for some of its roles, by role name
     * @return its handle, or why it didn't start
     * @throws IllegalStateException if called off the server thread
     */
    BarkStart<BarkSceneHandle> play(Identifier scene, ServerLevel level, Vec3 at, Map<String, BarkSpeaker> roles);

    /**
     * Gives the playing shared scene the speaker is in.
     *
     * @param speaker the speaker
     * @return the scene's handle, or empty if it is in none
     */
    Optional<BarkSceneHandle> sceneOf(BarkSpeaker speaker);

    /**
     * Gives the playing scene the speaker is in for a player: the player's private copy with it, else the shared one.
     *
     * @param speaker the speaker
     * @param player  the player
     * @return the scene's handle, or empty if it is in none for that player
     */
    Optional<BarkSceneHandle> sceneOf(BarkSpeaker speaker, ServerPlayer player);

    /**
     * Gives every playing scene the speaker is in: the shared one first, then the private copies, in the order they took the
     * speaker.
     *
     * @param speaker the speaker
     * @return an immutable list of the scenes' handles
     */
    List<BarkSceneHandle> scenesOf(BarkSpeaker speaker);

    /**
     * Gives the conversation a player is in, playing or waiting for its speakers. Called on the server thread only.
     *
     * @param player the player
     * @return the handle {@code talk} returned for it, or empty if they are in none
     * @throws IllegalStateException if called off the server thread
     */
    Optional<BarkConversationHandle> conversationOf(ServerPlayer player);

    /**
     * Gives the playing shared conversation a speaker is a speaker in.
     *
     * @param speaker the speaker
     * @return the handle {@code talk} returned for it, or empty if it is in none, or in a plain scene
     */
    Optional<BarkConversationHandle> conversationOf(BarkSpeaker speaker);

    /**
     * Gives the playing conversation a speaker is in for a player: the one whose scene {@link #sceneOf(BarkSpeaker,
     * ServerPlayer)} gives.
     *
     * @param speaker the speaker
     * @param player  the player
     * @return the handle {@code talk} returned for it, or empty if that scene is none, or a plain scene
     */
    Optional<BarkConversationHandle> conversationOf(BarkSpeaker speaker, ServerPlayer player);

    /**
     * Gives the problems the most recent data load reported.
     *
     * @return an immutable snapshot, which the next load replaces; empty when the load had nothing to report
     */
    List<String> dataProblems();

    /**
     * Asks to pick a reply for a player, on the server thread. The server decides: a client's message or a chat click only
     * asks, and may name any set and index.
     *
     * @param player   who picks
     * @param set      the id of the set of replies
     * @param index    the reply's index in the set
     * @param fromChat whether the player clicked the reply in chat rather than hit it in the world
     * @return whether the pick counted, the set was no longer open, the pick was refused, or its reply was withdrawn, as its
     *         check no longer held
     * @throws IllegalStateException if called off the server thread
     */
    PickResult pickReply(ServerPlayer player, int set, int index, boolean fromChat);
}
