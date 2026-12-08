package net.slk.barks.api;

/** Validation shared by the move classes. */
final class BarkChecks {
    private BarkChecks() {}

    static void requireSetting(String move, String setting, boolean has) {
        if (!has) {
            throw new IllegalStateException(move + " has no " + setting);
        }
    }

    static void atLeastOne(String name, int value) {
        if (value < 1) {
            throw new IllegalArgumentException(name + " must be at least 1, got " + value);
        }
    }

    static void zeroOrMore(String name, int value) {
        if (value < 0) {
            throw new IllegalArgumentException(name + " must be 0 or more, got " + value);
        }
    }

    static void above0(String name, float value) {
        if (!Float.isFinite(value) || value <= 0f) {
            throw new IllegalArgumentException(name + " must be a finite number above 0, got " + value);
        }
    }

    static void zeroOrMore(String name, float value) {
        if (!Float.isFinite(value) || value < 0f) {
            throw new IllegalArgumentException(name + " must be a finite number, 0 or more, got " + value);
        }
    }
}
