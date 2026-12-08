package net.slk.barks.api;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.slk.barks.core.server.Scenes;
import org.jspecify.annotations.Nullable;

/**
 * One thing a player may say back: an id the mod tells replies apart by, the text the player sees, and what picking it does.
 * Make one with {@link #of(String, Component)} and get a changed copy from {@link #by(UUID)}, {@link #byAnyone()},
 * {@link #then(List)}, {@link #goTo(String)}, {@link #end()} or {@link #showIf(Predicate)}. A reply is immutable.
 *
 * <p>Who may pick it: {@link #by(UUID)} names one player, and {@link #byAnyone()} lets anyone who sees it. A reply with
 * neither is open to anyone in a {@link BarkScene}'s waiting step, and is the conversation's player's in a conversation.
 *
 * <p>What picking it does: the {@link #then(List) turns} play, and in a conversation the reply leads to a moment, or ends the
 * conversation. A scene's reply may only have turns: {@link BarkScene.Builder#build()} refuses {@code goTo}, {@code end} and
 * {@code showIf} there.
 */
public final class BarkReply {
    private final String id;
    private final Component text;
    private final @Nullable UUID player;
    private final boolean byAnyone;
    private final List<BarkTurn> turns;
    private final @Nullable String moment;
    private final boolean ends;
    private final @Nullable Predicate<ServerPlayer> check;

    private BarkReply(String id, Component text, @Nullable UUID player, boolean byAnyone, List<BarkTurn> turns,
            @Nullable String moment, boolean ends, @Nullable Predicate<ServerPlayer> check) {
        this.id = id;
        this.text = text;
        this.player = player;
        this.byAnyone = byAnyone;
        this.turns = turns;
        this.moment = moment;
        this.ends = ends;
        this.check = check;
    }

    /**
     * Makes a reply, open to whoever its scene or conversation says, with no turns, leading nowhere.
     *
     * @param id   the reply's id, which {@link BarkPick#reply()} gives back; unique among the replies offered together
     * @param text the text the player sees
     * @return the reply
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if {@code id} is blank
     */
    public static BarkReply of(String id, Component text) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(text, "text");
        if (id.isBlank()) {
            throw new IllegalArgumentException("a reply needs an id, got \"" + id + "\"");
        }
        return new BarkReply(id, text, null, false, List.of(), null, false, null);
    }

    /**
     * Gives a copy that only this player may pick, replacing {@link #byAnyone()}.
     *
     * @param player the player; only their UUID is kept
     * @return a copy for that player
     * @throws NullPointerException if {@code player} is null
     */
    public BarkReply by(ServerPlayer player) {
        return by(Objects.requireNonNull(player, "player").getUUID());
    }

    /**
     * Gives a copy that only this player may pick, replacing {@link #byAnyone()}.
     *
     * @param player the player's UUID
     * @return a copy for that player
     * @throws NullPointerException if {@code player} is null
     */
    public BarkReply by(UUID player) {
        return new BarkReply(id, text, Objects.requireNonNull(player, "player"), false, turns, moment, ends, check);
    }

    /**
     * Gives a copy that anyone who sees it may pick, replacing {@link #by(UUID)}.
     *
     * @return a copy open to anyone who sees it
     */
    public BarkReply byAnyone() {
        return new BarkReply(id, text, null, true, turns, moment, ends, check);
    }

    /**
     * Gives a copy whose turns play when it is picked. They are checked as {@link BarkSceneHandle#continueFrom(String, List)}
     * checks its turns: they come right after the pick, so the first can't react to a line, and none can react to its own
     * speaker's line.
     *
     * @param turns the turns, in order; the list is copied
     * @return a copy with the turns
     * @throws NullPointerException     if {@code turns} or any turn in it is null
     * @throws IllegalArgumentException if the turns break the rules {@code continueFrom} checks
     */
    public BarkReply then(List<BarkTurn> turns) {
        List<BarkTurn> copy = List.copyOf(turns);
        Scenes.checkAdded(copy);
        return new BarkReply(id, text, player, byAnyone, copy, moment, ends, check);
    }

    /**
     * Gives a copy that leads to this moment of a conversation, replacing {@link #end()}. Only conversations use it: a
     * {@link BarkScene} refuses a reply that leads anywhere.
     *
     * @param moment the name of the moment
     * @return a copy leading to the moment
     * @throws NullPointerException     if {@code moment} is null
     * @throws IllegalArgumentException if {@code moment} is blank
     */
    public BarkReply goTo(String moment) {
        Objects.requireNonNull(moment, "moment");
        if (moment.isBlank()) {
            throw new IllegalArgumentException("a moment needs a name, got \"" + moment + "\"");
        }
        return new BarkReply(id, text, player, byAnyone, turns, moment, false, check);
    }

    /**
     * Gives a copy that ends the conversation, replacing {@link #goTo(String)}. Only conversations use it: a
     * {@link BarkScene} refuses a reply that leads anywhere.
     *
     * @return a copy that ends the conversation
     */
    public BarkReply end() {
        return new BarkReply(id, text, player, byAnyone, turns, null, true, check);
    }

    /**
     * Gives a copy that is only offered to a player the check accepts. Only conversations use it: a {@link BarkScene} refuses
     * a reply with a check. Checks compare by identity.
     *
     * <p>The check is asked again as the reply is picked, for the conversation's player, whoever picks it. If it no longer
     * accepts them, or throws, the pick is refused and nothing runs: the reply is withdrawn, and the others stay pickable.
     *
     * @param check asked for the conversation's player each time the reply could be offered, and again as it is picked
     * @return a copy with the check
     * @throws NullPointerException if {@code check} is null
     */
    public BarkReply showIf(Predicate<ServerPlayer> check) {
        return new BarkReply(id, text, player, byAnyone, turns, moment, ends, Objects.requireNonNull(check, "check"));
    }

    /**
     * Gives the reply's id.
     *
     * @return the id, never blank
     */
    public String id() {
        return id;
    }

    /**
     * Gives the text the player sees.
     *
     * @return the text
     */
    public Component text() {
        return text;
    }

    /**
     * Gives the one player who may pick the reply.
     *
     * @return the player's UUID, or empty if {@link #by(UUID)} wasn't used
     */
    public Optional<UUID> player() {
        return Optional.ofNullable(player);
    }

    /**
     * Tells whether anyone who sees the reply may pick it.
     *
     * @return true after {@link #byAnyone()}; false for a reply made by {@link #of} or {@link #by(UUID)}
     */
    public boolean isByAnyone() {
        return byAnyone;
    }

    /**
     * Gives the turns that play when the reply is picked.
     *
     * @return an unmodifiable list, empty by default
     */
    public List<BarkTurn> turns() {
        return turns;
    }

    /**
     * Gives the moment of a conversation the reply leads to.
     *
     * @return the moment's name, or empty if {@link #goTo(String)} wasn't used
     */
    public Optional<String> moment() {
        return Optional.ofNullable(moment);
    }

    /**
     * Tells whether picking the reply ends the conversation.
     *
     * @return true after {@link #end()}
     */
    public boolean ends() {
        return ends;
    }

    /**
     * Gives the check that decides whether the reply is offered.
     *
     * @return the check, or empty if the reply is always offered
     */
    public Optional<Predicate<ServerPlayer>> check() {
        return Optional.ofNullable(check);
    }

    /**
     * Compares this reply with another by value; the check compares by identity.
     *
     * @param o the object to compare with
     * @return true if {@code o} is a reply with the same id, text and settings
     */
    @Override
    public boolean equals(Object o) {
        return o instanceof BarkReply other && id.equals(other.id) && text.equals(other.text) && Objects.equals(player, other.player)
                && byAnyone == other.byAnyone && turns.equals(other.turns) && Objects.equals(moment, other.moment)
                && ends == other.ends && Objects.equals(check, other.check);
    }

    /**
     * Gives a hash code that agrees with {@link #equals(Object)}.
     *
     * @return the hash of the id, the text and every setting
     */
    @Override
    public int hashCode() {
        return Objects.hash(id, text, player, byAnyone, turns, moment, ends, check);
    }

    /**
     * Describes this reply for logs: its id and text, then only the settings that differ from the defaults.
     *
     * @return a string such as {@code BarkReply[id=yes, text=Yes, goTo=shop]}
     */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("BarkReply[id=").append(id).append(", text=").append(text.getString());
        if (player != null) {
            sb.append(", by=").append(player);
        }
        if (byAnyone) {
            sb.append(", byAnyone");
        }
        if (!turns.isEmpty()) {
            sb.append(", turns=").append(turns);
        }
        if (moment != null) {
            sb.append(", goTo=").append(moment);
        }
        if (ends) {
            sb.append(", ends");
        }
        if (check != null) {
            sb.append(", showIf");
        }
        return sb.append(']').toString();
    }
}
