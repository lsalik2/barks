package net.slk.barks.core.trigger;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Player;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.RoleSpec;
import net.slk.barks.core.data.SceneTemplate.Audience;
import net.slk.barks.core.data.TriggerOn;
import net.slk.barks.core.data.TriggerTemplate;
import net.slk.barks.core.trigger.TriggerRule.Play;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Every trigger that may fire, file and Java, by event, each event's in the order they are tried:
 * <ul>
 * <li>{@code priority}, high first;</li>
 * <li>then {@link TriggerRule#specificity() specificity}, high first;</li>
 * <li>then the number of top-level checks, more first;</li>
 * <li>then the id, ascending.</li>
 * </ul>
 * It is immutable: the triggers are indexed again when the data reloads, or a mod registers a trigger in Java.
 *
 * <p>It also keeps the triggers mods register in Java ({@link #register}), from any thread: each registration replaces the
 * whole map, so a reader sees one state of it, and a new map tells the runtime to index again.
 */
public final class TriggerIndex {
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final Comparator<TriggerRule> ORDER = Comparator.comparingInt(TriggerRule::priority).reversed()
            .thenComparing(Comparator.comparingInt(TriggerRule::specificity).reversed())
            .thenComparing(Comparator.<TriggerRule>comparingInt(rule -> rule.checks().size() + rule.javaChecks().size()).reversed())
            .thenComparing(rule -> rule.id().toString());

    /** The triggers registered in Java, by id: replaced whole by each registration, never changed. */
    private static volatile Map<Identifier, TriggerRule> registered = Map.of();

    private final Map<TriggerOn, List<TriggerRule>> byEvent;

    private TriggerIndex(Map<TriggerOn, List<TriggerRule>> byEvent) {
        this.byEvent = byEvent;
    }

    /**
     * Registers a trigger made in Java, under its id, as {@code BarkTriggers.register} does. It may be called from any thread.
     *
     * @param rule the trigger
     * @throws IllegalArgumentException if a trigger is already registered under its id
     */
    public static synchronized void register(TriggerRule rule) {
        Map<Identifier, TriggerRule> before = registered;
        if (before.containsKey(rule.id())) {
            throw new IllegalArgumentException("Bark trigger already registered: " + rule.id());
        }
        Map<Identifier, TriggerRule> after = new HashMap<>(before);
        after.put(rule.id(), rule);
        registered = Map.copyOf(after);
    }

    /**
     * Gives the triggers registered in Java. It may be asked from any thread: the map never changes, and a registration
     * gives a new one.
     *
     * @return the triggers, by id
     */
    public static Map<Identifier, TriggerRule> registered() {
        return registered;
    }

    /**
     * Indexes the triggers of the files and of Java. A file wins over a Java trigger of the same id, and a file switched off
     * leaves its id out, a Java trigger of that id too. A Java trigger that plays a file's role and names no {@code who} takes
     * the role's match, as a file's trigger does as it loads; one about an NPC whose role has none, or whose file isn't
     * there, is about no NPC, so it never fires, and that is logged as it is indexed. So is a Java trigger on an event that
     * never has a player that plays a file's scene for one player, which a file's trigger can't: it would never start.
     *
     * @param data the definitions, whose triggers include those switched off
     * @param java the triggers registered in Java, by id
     * @return the index
     */
    public static TriggerIndex of(BarksData data, Map<Identifier, TriggerRule> java) {
        Map<Identifier, TriggerRule> rules = new HashMap<>();
        java.forEach((id, rule) -> {
            rules.put(id, withRoleMatch(rule, data));
            if (!data.triggers().containsKey(id)) {
                warnIfNeverStarts(rule, data);
            }
        });
        data.triggers().forEach((id, template) -> {
            if (template.enabled()) {
                rules.put(id, TriggerRule.of(id, template, data));
            } else {
                rules.remove(id);
            }
        });
        Map<TriggerOn, List<TriggerRule>> byEvent = new EnumMap<>(TriggerOn.class);
        for (TriggerRule rule : rules.values()) {
            byEvent.computeIfAbsent(rule.on(), on -> new ArrayList<>()).add(rule);
        }
        byEvent.replaceAll((on, list) -> list.stream().sorted(ORDER).toList());
        return new TriggerIndex(byEvent);
    }

    /** A Java trigger with no {@code who} that plays a file's role takes the role's match, if the file has the role as one. */
    private static TriggerRule withRoleMatch(TriggerRule rule, BarksData data) {
        Optional<String> role = rule.role();
        if (rule.who().isPresent() || role.isEmpty()) {
            return rule;
        }
        Optional<List<RoleSpec.Named>> roles = switch (rule.play()) {
            case Play.FileConversation conversation -> data.conversation(conversation.conversation()).map(file -> file.roles());
            case Play.FileScene scene -> data.scene(scene.scene()).map(file -> file.roles());
            default -> Optional.empty();
        };
        Optional<RoleSpec> spec = roles.flatMap(named -> named.stream().filter(one -> one.name().equals(role.get())).findFirst())
                .map(RoleSpec.Named::spec);
        if (spec.isPresent() && spec.get() instanceof RoleSpec.Match match) {
            return rule.withWho(Optional.of(match));
        }
        if (TriggerTemplate.isAboutAnNpc(rule.on())) {
            String why = roles.isEmpty() ? "is in no file that loaded" : spec.isEmpty() ? "isn't one of its file's roles" : "isn't an entity";
            LOGGER.warn("Barks trigger {}, registered in Java, has no who and plays the role {}, which {}, so no NPC matches it and it "
                    + "never fires: give it who (logged each time the triggers are indexed)", rule.id(), role.get(), why);
        }
        return rule;
    }

    /**
     * Logs a Java trigger on an event that never has a player, such as {@code idle}, that plays a file's scene for one player
     * ({@code "audience": "player"}): with no player, its start is always refused. A trigger file can't say so, as the loader
     * refuses it; the Java trigger names the file only by id, so it is checked here.
     */
    private static void warnIfNeverStarts(TriggerRule rule, BarksData data) {
        if (!rule.on().mayHavePlayer() && rule.play() instanceof Play.FileScene scene
                && data.scene(scene.scene()).filter(file -> file.audience() == Audience.PLAYER).isPresent()) {
            LOGGER.warn("Barks trigger {}, registered in Java, fires on {}, which never has a player, and plays the scene {}, which is for "
                    + "one player (\"audience\": \"player\"), so it never starts (logged each time the triggers are indexed)", rule.id(),
                    rule.on().jsonName(), scene.scene());
        }
    }

    /**
     * Gives the triggers of an event that are about this NPC: those whose {@code who} it matches. A player is never an NPC.
     *
     * @param on the event
     * @param npc the NPC
     * @return the triggers, in the order they are tried
     */
    public List<TriggerRule> forNpc(TriggerOn on, Entity npc) {
        if (npc instanceof Player) {
            return List.of();
        }
        List<TriggerRule> rules = ofKind(on);
        List<TriggerRule> matching = new ArrayList<>(rules.size());
        for (TriggerRule rule : rules) {
            if (rule.who().isPresent() && matches(rule.who().get(), npc)) {
                matching.add(rule);
            }
        }
        return matching;
    }

    /**
     * Gives every trigger of an event.
     *
     * @param on the event
     * @return the triggers, in the order they are tried
     */
    public List<TriggerRule> ofKind(TriggerOn on) {
        return byEvent.getOrDefault(on, List.of());
    }

    /**
     * Whether an entity has the match's tag and is of its type, as a role's match is filled. The ticker asks it of every
     * entity around every player, so it allocates nothing, and asks the tag, the cheaper, first.
     */
    static boolean matches(RoleSpec.Match match, Entity entity) {
        Optional<String> tag = match.tag();
        if (tag.isPresent() && !entity.entityTags().contains(tag.get())) {
            return false;
        }
        Optional<Identifier> type = match.type();
        return type.isEmpty() || EntityType.getKey(entity.getType()).equals(type.get());
    }
}
