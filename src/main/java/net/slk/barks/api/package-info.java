/**
 * Barks' public API: speech bubbles from entities, blocks, points in the world and spots on a player's screen. This package
 * and {@link net.slk.barks.api.client} are the stable API.
 *
 * <p>Everything here is called on the server side. Other mods build a {@link net.slk.barks.api.Bark},
 * hand it to {@link net.slk.barks.api.Barks}, and get a {@link net.slk.barks.api.BarkHandle} back. They may also listen to
 * {@link net.slk.barks.api.BarkEvents}. Types outside these two packages are internal and may change without notice.
 *
 * <p>Threads: {@link net.slk.barks.api.Barks}' class Javadoc says which of its methods, and of the handles they return, may
 * be called from any thread, and {@link net.slk.barks.api.BarkLiveSource}'s says the same for a live source.
 * {@code BarkEvents.Registration.unregister} may be called from any thread too. Callbacks run on the server thread, inline
 * (for a line that has already ended) up to a nesting depth of 16 and deferred to the next server task after that, and are
 * dropped at shutdown. {@code BarkEvents} listeners run on the server thread too.
 */
package net.slk.barks.api;
