package net.slk.barks.api;

import java.util.Objects;

/**
 * Describes how the outline of the bubble looks. A value is immutable: pick a move with one of the static factories,
 * which give the move with its defaults, then change a setting with the matching method, which gives a changed copy. A
 * move without a setting refuses it with an {@link IllegalStateException}. Each setting's Javadoc gives the range that
 * looks right in the motion playground; the API itself only refuses values that cannot work.
 *
 * <ul>
 * <li>{@link Move#PLAIN}: Each shape's own edge. A shout stays jagged.</li>
 * <li>{@link Move#SPIKY}: Sharp spikes all round. Flicker makes them crackle.</li>
 * <li>{@link Move#PUFFY}: Round bumps, like a cloud.</li>
 * <li>{@link Move#WOBBLY}: The outline ripples.</li>
 * <li>{@link Move#DROOPY}: The bottom sags, the corners slump, and a drip forms.</li>
 * </ul>
 */
public final class BarkEdge {
    /**
     * The kinds of move.
     * Later 1.x versions may add values, so code that switches over this enum needs a default branch.
     */
    public enum Move {
        /** Each shape's own edge. A shout stays jagged. */
        PLAIN("plain"),
        /** Sharp spikes all round. Flicker makes them crackle. */
        SPIKY("spiky"),
        /** Round bumps, like a cloud. */
        PUFFY("puffy"),
        /** The outline ripples. */
        WOBBLY("wobbly"),
        /** The bottom sags, the corners slump, and a drip forms. */
        DROOPY("droopy");

        private final String label;

        Move(String label) {
            this.label = label;
        }
    }

    private final Move move;
    private final int size;
    private final int gap;
    private final boolean flicker;
    private final int amount;
    private final float speed;
    private final int sag;
    private final boolean drip;

    private BarkEdge(Move move, int size, int gap, boolean flicker, int amount, float speed, int sag, boolean drip) {
        this.move = move;
        this.size = size;
        this.gap = gap;
        this.flicker = flicker;
        this.amount = amount;
        this.speed = speed;
        this.sag = sag;
        this.drip = drip;
    }

    /**
     * Gives the plain move. Each shape's own edge. A shout stays jagged. It has no settings.
     *
     * @return the move with its defaults
     */
    public static BarkEdge plain() {
        return new BarkEdge(Move.PLAIN, 0, 0, false, 0, 0f, 0, false);
    }

    /**
     * Gives the spiky move. Sharp spikes all round. Flicker makes them crackle. Its defaults: size 2, gap 6, flicker
     * true.
     *
     * @return the move with its defaults
     */
    public static BarkEdge spiky() {
        return new BarkEdge(Move.SPIKY, 2, 6, true, 0, 0f, 0, false);
    }

    /**
     * Gives the puffy move. Round bumps, like a cloud. Its defaults: size 3.
     *
     * @return the move with its defaults
     */
    public static BarkEdge puffy() {
        return new BarkEdge(Move.PUFFY, 3, 0, false, 0, 0f, 0, false);
    }

    /**
     * Gives the wobbly move. The outline ripples. Its defaults: amount 1, speed 1.
     *
     * @return the move with its defaults
     */
    public static BarkEdge wobbly() {
        return new BarkEdge(Move.WOBBLY, 0, 0, false, 1, 1f, 0, false);
    }

    /**
     * Gives the droopy move. The bottom sags, the corners slump, and a drip forms. Its defaults: sag 3, drip true.
     *
     * @return the move with its defaults
     */
    public static BarkEdge droopy() {
        return new BarkEdge(Move.DROOPY, 0, 0, false, 0, 0f, 3, true);
    }

    /**
     * Gives the move.
     *
     * @return which move this is
     */
    public Move move() {
        return move;
    }

    /**
     * Gives the size in pixels of each spike or bump.
     *
     * @return the size in pixels of each spike or bump, or 0 if this move has no such setting
     */
    public int size() {
        return size;
    }

    /**
     * Gives a copy with a different size in pixels of each spike or bump. The range that looks right: spiky 1 to 3;
     * puffy 2 to 4.
     *
     * @param size the new size in pixels of each spike or bump
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code size} is below 1
     */
    public BarkEdge size(int size) {
        BarkChecks.requireSetting(move.label, "size", move == Move.SPIKY || move == Move.PUFFY);
        BarkChecks.atLeastOne("size", size);
        return new BarkEdge(move, size, gap, flicker, amount, speed, sag, drip);
    }

    /**
     * Gives the distance in pixels between spikes.
     *
     * @return the distance in pixels between spikes, or 0 if this move has no such setting
     */
    public int gap() {
        return gap;
    }

    /**
     * Gives a copy with a different distance in pixels between spikes. The range that looks right: spiky 3 to 12.
     *
     * @param gap the new distance in pixels between spikes
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code gap} is below 1
     */
    public BarkEdge gap(int gap) {
        BarkChecks.requireSetting(move.label, "gap", move == Move.SPIKY);
        BarkChecks.atLeastOne("gap", gap);
        return new BarkEdge(move, size, gap, flicker, amount, speed, sag, drip);
    }

    /**
     * Tells whether the spikes crackle.
     *
     * @return whether the spikes crackle, or false if this move has no such setting
     */
    public boolean flicker() {
        return flicker;
    }

    /**
     * Gives a copy that changes whether the spikes crackle.
     *
     * @param flicker whether the spikes crackle
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     */
    public BarkEdge flicker(boolean flicker) {
        BarkChecks.requireSetting(move.label, "flicker", move == Move.SPIKY);
        return new BarkEdge(move, size, gap, flicker, amount, speed, sag, drip);
    }

    /**
     * Gives the size in pixels of the ripple.
     *
     * @return the size in pixels of the ripple, or 0 if this move has no such setting
     */
    public int amount() {
        return amount;
    }

    /**
     * Gives a copy with a different size in pixels of the ripple. The range that looks right: wobbly 1 to 2.
     *
     * @param amount the new size in pixels of the ripple
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code amount} is negative
     */
    public BarkEdge amount(int amount) {
        BarkChecks.requireSetting(move.label, "amount", move == Move.WOBBLY);
        BarkChecks.zeroOrMore("amount", amount);
        return new BarkEdge(move, size, gap, flicker, amount, speed, sag, drip);
    }

    /**
     * Gives the speed of the ripple in cycles a second.
     *
     * @return the speed of the ripple in cycles a second, or 0 if this move has no such setting
     */
    public float speed() {
        return speed;
    }

    /**
     * Gives a copy with a different speed of the ripple in cycles a second. The range that looks right: wobbly 0.2 to
     * 3.
     *
     * @param speed the new speed of the ripple in cycles a second
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code speed} is not above 0 or is not finite
     */
    public BarkEdge speed(float speed) {
        BarkChecks.requireSetting(move.label, "speed", move == Move.WOBBLY);
        BarkChecks.above0("speed", speed);
        return new BarkEdge(move, size, gap, flicker, amount, speed, sag, drip);
    }

    /**
     * Gives the distance in pixels the bottom sags.
     *
     * @return the distance in pixels the bottom sags, or 0 if this move has no such setting
     */
    public int sag() {
        return sag;
    }

    /**
     * Gives a copy with a different distance in pixels the bottom sags. The range that looks right: droopy 1 to 5.
     *
     * @param sag the new distance in pixels the bottom sags
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     * @throws IllegalArgumentException if {@code sag} is negative
     */
    public BarkEdge sag(int sag) {
        BarkChecks.requireSetting(move.label, "sag", move == Move.DROOPY);
        BarkChecks.zeroOrMore("sag", sag);
        return new BarkEdge(move, size, gap, flicker, amount, speed, sag, drip);
    }

    /**
     * Tells whether a drip forms.
     *
     * @return whether a drip forms, or false if this move has no such setting
     */
    public boolean drip() {
        return drip;
    }

    /**
     * Gives a copy that changes whether a drip forms.
     *
     * @param drip whether a drip forms
     * @return a copy with the new value
     * @throws IllegalStateException if this move has no such setting
     */
    public BarkEdge drip(boolean drip) {
        BarkChecks.requireSetting(move.label, "drip", move == Move.DROOPY);
        return new BarkEdge(move, size, gap, flicker, amount, speed, sag, drip);
    }

    /**
     * Compares this value with another by value.
     *
     * @param o the object to compare with
     * @return true if {@code o} has the same move and settings, the floats compared as {@link Float#compare} does
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkEdge v
                && move == v.move
                && size == v.size
                && gap == v.gap
                && flicker == v.flicker
                && amount == v.amount
                && Float.compare(speed, v.speed) == 0
                && sag == v.sag
                && drip == v.drip;
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the move and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(move, size, gap, flicker, amount, speed, sag, drip);
    }

    /**
     * Describes this value for logs: the move and the settings it has, by name.
     *
     * @return a string such as {@code BarkEdge[spiky, size=2, gap=6, flicker=true]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkEdge[").append(move.label);
        if (move == Move.SPIKY || move == Move.PUFFY) {
            sb.append(", size=").append(size);
        }
        if (move == Move.SPIKY) {
            sb.append(", gap=").append(gap);
        }
        if (move == Move.SPIKY) {
            sb.append(", flicker=").append(flicker);
        }
        if (move == Move.WOBBLY) {
            sb.append(", amount=").append(amount);
        }
        if (move == Move.WOBBLY) {
            sb.append(", speed=").append(speed);
        }
        if (move == Move.DROOPY) {
            sb.append(", sag=").append(sag);
        }
        if (move == Move.DROOPY) {
            sb.append(", drip=").append(drip);
        }
        return sb.append(']').toString();
    }
}
