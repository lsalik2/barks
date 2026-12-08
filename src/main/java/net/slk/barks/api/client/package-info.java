/**
 * Barks's client API: the code that draws mods' effects, and a helper for client tests. Everything here is called on the
 * client only, and is part of the stable API as {@link net.slk.barks.api} is. Effects are registered from a client
 * initializer.
 *
 * <p>An effect has two halves. Its common half, a {@link net.slk.barks.api.BarkEffect}, is registered with
 * {@link net.slk.barks.api.BarkEffects} in a common initializer, so both sides know its id, its kind, its settings and its
 * timing. The code that draws it is registered here, with {@link net.slk.barks.api.client.BarkClientEffects}, once the
 * common half is registered.
 *
 * <p>A client draws a mod's effect only when the server it joined names the effect with the same kind and this client has
 * code for it. Anywhere else it draws the fallback: Barks's own move for a part of an emotion, and the words plain for a
 * tag. A player who reduces motion gets the fallback too, unless the effect says it handles reduced motion itself.
 *
 * <p>Threads: Barks calls an effect's code on the client thread while it draws a frame. The code should be quick and
 * allocate little, since a letter effect runs for each letter of each bubble on screen every frame, a bubble effect for each
 * bubble, and an edge effect each time a bubble's outline is painted, every tick for an animated edge; its cost is the
 * mod's. An effect that throws is logged once and switched off, and its fallback draws, until the player rejoins a server
 * or reloads resources.
 *
 * <p>{@link net.slk.barks.api.client.BarkClientReplies} is a helper for a mod's client game tests: it lists the reply
 * bubbles this client shows, and picks one by its id as a player does by aiming at it and hitting it, which the server
 * decides as it decides a hit. It is called on the client thread, where the client keeps its replies, and throws
 * {@link java.lang.IllegalStateException} anywhere else.
 */
package net.slk.barks.api.client;
