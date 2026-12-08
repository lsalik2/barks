package net.slk.barks.core;

/**
 * What goes on from a mod's code that Barks runs, as a listener, a callback, a check, a value source, a Java trigger's
 * function or a client effect: only a fatal error, a {@link VirtualMachineError}, like running out of memory or stack, which
 * leaves the JVM or Barks in no state to go on. A client effect's stack overflow is the one exception, as
 * {@link #rethrowIfFatalExceptOverflow} says. Anything else a mod's code throws is logged where it is caught, and the game
 * goes on: an exception of any kind (a checked one included, thrown undeclared from Kotlin or with Lombok's
 * {@code @SneakyThrows}), a {@link LinkageError} (a call into a missing soft dependency), an {@link AssertionError}, or another
 * error, like the one Kotlin's {@code TODO()} throws.
 *
 * <p>Each place that runs a mod's code catches {@link Throwable}, calls one of these first, then logs and falls back as it
 * did.
 */
public final class Callbacks {
    private Callbacks() {}

    /**
     * Throws what a mod's server code threw if it is a VM error, a stack overflow included, and returns otherwise, for the
     * caller to log it. A server callback can re-enter the engine, as a Started listener that says a line fires the listeners
     * again, so an overflow may come from deep in Barks's own frames, with a line taken off its queue but not yet finished.
     * Caught there, it would leave that line's handle pending for good, blame whichever mod's code was nearest the limit,
     * and let recursion that fans out retry at the limit until the watchdog stops the server. So it goes on.
     *
     * @param t what the mod's code threw
     * @throws VirtualMachineError {@code t} itself, if it is one
     */
    public static void rethrowIfFatal(Throwable t) {
        if (t instanceof VirtualMachineError fatal) {
            throw fatal;
        }
    }

    /**
     * Throws what a client effect's code threw if it is a VM error other than a {@link StackOverflowError}, and returns
     * otherwise, for the caller to switch the effect off. An effect's code never re-enters Barks's engine: the views it calls
     * only give and take this frame's values and draw its extras, and the drawing pops any pose it pushes in a
     * {@code finally}. So an overflow is the effect's own, as code that recurses without end, and by the catch the stack has
     * unwound cleanly, through the effect's frames and the views' only. The one gap is an overflow inside a push itself: the
     * game's pose stacks raise their depth before they copy the pose into the new level, so an overflow between the two
     * leaves that level pushed, with no {@code finally} yet to pop it.
     *
     * @param t what the effect's code threw
     * @throws VirtualMachineError {@code t} itself, if it is one and not a stack overflow
     */
    public static void rethrowIfFatalExceptOverflow(Throwable t) {
        if (t instanceof VirtualMachineError fatal && !(t instanceof StackOverflowError)) {
            throw fatal;
        }
    }
}
