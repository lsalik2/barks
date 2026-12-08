package net.slk.barks.core;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

/**
 * Only a VM error goes on from a mod's code: on the server every one, a stack overflow included; from a client effect, every
 * one but a stack overflow. Any other error, like an exception, is the caller's to log.
 */
class CallbacksTest {
    @Test
    void aVirtualMachineErrorIsRethrown() {
        OutOfMemoryError outOfMemory = new OutOfMemoryError();
        OutOfMemoryError thrown = assertThrows(OutOfMemoryError.class, () -> Callbacks.rethrowIfFatal(outOfMemory));
        assertSame(outOfMemory, thrown, "the error itself goes on, not a wrapper");
    }

    @Test
    void aStackOverflowIsRethrownOnTheServer() {
        assertThrows(StackOverflowError.class, () -> Callbacks.rethrowIfFatal(new StackOverflowError()),
                "a server callback can re-enter the engine, so Barks's own frames may be where it overflowed");
        assertThrows(InternalError.class, () -> Callbacks.rethrowIfFatal(new InternalError()));
    }

    @Test
    void anEffectsStackOverflowIsNotRethrownButOtherVmErrorsAre() {
        assertDoesNotThrow(() -> Callbacks.rethrowIfFatalExceptOverflow(new StackOverflowError()),
                "an effect never re-enters Barks, so the stack has unwound cleanly by the catch");
        OutOfMemoryError outOfMemory = new OutOfMemoryError();
        assertSame(outOfMemory, assertThrows(OutOfMemoryError.class,
                () -> Callbacks.rethrowIfFatalExceptOverflow(outOfMemory)));
        assertThrows(InternalError.class, () -> Callbacks.rethrowIfFatalExceptOverflow(new InternalError()));
    }

    @Test
    void otherThrowablesAreNot() {
        assertDoesNotThrow(() -> Callbacks.rethrowIfFatal(new AssertionError()));
        assertDoesNotThrow(() -> Callbacks.rethrowIfFatal(new Error("TODO")), "as Kotlin's TODO() throws, an Error");
        assertDoesNotThrow(() -> Callbacks.rethrowIfFatal(new IllegalStateException()));
        assertDoesNotThrow(() -> Callbacks.rethrowIfFatalExceptOverflow(new AssertionError()));
        assertDoesNotThrow(() -> Callbacks.rethrowIfFatalExceptOverflow(new Error("TODO")));
        assertDoesNotThrow(() -> Callbacks.rethrowIfFatalExceptOverflow(new IllegalStateException()));
    }
}
