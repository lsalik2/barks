package net.slk.barks.core.server;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.StatFormatter;
import net.minecraft.stats.StatType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.scores.Objective;
import net.minecraft.world.scores.ReadOnlyScoreInfo;
import net.slk.barks.api.BarkSpeaker;
import net.slk.barks.api.BarkValue;
import net.slk.barks.api.BarkValues;
import net.slk.barks.core.Callbacks;
import net.slk.barks.core.markup.BarkMarkup;
import net.slk.barks.core.markup.ValueRef;
import net.slk.barks.core.network.ValueField;
import net.slk.barks.core.values.ReaderValues;
import net.slk.barks.core.values.Resolved;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Works out one reader's values for a line, on the server: the reader's facts, and the values mods registered. */
public final class ValueLookup {
    /** The most values looked up for one line; later ones show {@code ?}. */
    public static final int MAX_VALUES = 64;
    /** The most characters a text value keeps. */
    private static final int MAX_TEXT = 256;
    private static final Logger LOGGER = LoggerFactory.getLogger("barks");
    private static final Set<String> WARNED_UNKNOWN = ConcurrentHashMap.newKeySet();
    private static final Set<String> WARNED_SOURCES = ConcurrentHashMap.newKeySet();
    /** The names of the markup values already logged as holding tags they can't, so each is logged once while the game runs. */
    private static final Set<String> WARNED_MARKUP = ConcurrentHashMap.newKeySet();

    private ValueLookup() {}

    /**
     * Looks up the values a line names for one reader. Refs are looked up in the set's order: the first 64 only, and a ref
     * whose key is over 256 characters never. Those left out are missing from the result, and show {@code ?}.
     *
     * @param refs    what the line names, in the line's order
     * @param speaker who or what says the line, which a mod's value source is told
     * @param reader  the player the line is for
     * @return the reader's values, in the refs' order
     */
    public static ReaderValues lookUp(Set<ValueRef> refs, BarkSpeaker speaker, ServerPlayer reader) {
        Map<ValueRef, Resolved> values = new LinkedHashMap<>();
        int taken = 0;
        for (ValueRef ref : refs) {
            if (taken >= MAX_VALUES) {
                break;
            }
            taken++;
            if (ref.key().length() > ValueField.MAX_KEY_LENGTH) {
                warnUnknown(ref, "its name is over " + ValueField.MAX_KEY_LENGTH + " characters, so it shows ?");
                continue;
            }
            Resolved resolved = resolve(ref, speaker, reader);
            if (resolved instanceof Resolved.Unknown) {
                warnUnknown(ref, ref instanceof ValueRef.Title
                        ? "there is no such advancement, or it has no title, so the advancement's id shows as text"
                        : "there is no such thing, so the tag shows as text");
            }
            values.put(ref, resolved);
        }
        return new ReaderValues(values);
    }

    private static void warnUnknown(ValueRef ref, String why) {
        if (WARNED_UNKNOWN.add(ref.key())) {
            String key = ref.key();
            LOGGER.warn("A bark line names a value Barks can't look up ({}): {}",
                    key.length() > 80 ? key.substring(0, 80) + "..." : key, why);
        }
    }

    private static Resolved resolve(ValueRef ref, BarkSpeaker speaker, ServerPlayer reader) {
        return switch (ref) {
            case ValueRef.Player p -> cut(text(Component.literal(reader.getGameProfile().name())));
            case ValueRef.Count c -> count(c.item(), reader);
            case ValueRef.Stat s -> stat(s, reader);
            case ValueRef.Score s -> score(s.objective(), reader);
            case ValueRef.Level l -> number(reader.experienceLevel);
            case ValueRef.Advancement a -> advancement(a.id(), reader);
            case ValueRef.Title t -> title(t.advancement(), reader);
            case ValueRef.Mod m -> mod(m.name(), speaker, reader);
        };
    }

    /** Cuts a text value to its first 256 characters, and a markup value to its first 256, its tags counted. */
    private static Resolved cut(Resolved resolved) {
        if (resolved instanceof Resolved.Of(BarkValue.Text(Component text)) && text.getString().length() > MAX_TEXT) {
            return text(Component.literal(text.getString().substring(0, MAX_TEXT)));
        }
        if (resolved instanceof Resolved.Of(BarkValue.Markup(Component markup)) && markup.getString().length() > MAX_TEXT) {
            return new Resolved.Of(BarkValue.markup(Component.literal(markup.getString().substring(0, MAX_TEXT))));
        }
        return resolved;
    }

    private static Resolved text(Component text) {
        return new Resolved.Of(BarkValue.text(text));
    }

    private static Resolved number(long value) {
        return new Resolved.Of(BarkValue.number(value));
    }

    private static MinecraftServer server(ServerPlayer reader) {
        return reader.level().getServer();
    }

    private static Resolved count(String id, ServerPlayer reader) {
        Identifier parsed = Identifier.tryParse(id);
        Optional<Item> item = parsed == null ? Optional.empty() : BuiltInRegistries.ITEM.getOptional(parsed);
        if (item.isEmpty() || item.get() == Items.AIR) {
            return new Resolved.Unknown();
        }
        long total = 0;
        for (ItemStack stack : reader.getInventory().getNonEquipmentItems()) {
            if (stack.is(item.get())) {
                total += stack.getCount();
            }
        }
        for (EquipmentSlot slot : new EquipmentSlot[] {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND}) {
            ItemStack stack = reader.getItemBySlot(slot);
            if (stack.is(item.get())) {
                total += stack.getCount();
            }
        }
        return number(total);
    }

    private static Resolved stat(ValueRef.Stat ref, ServerPlayer reader) {
        Identifier type = Identifier.tryParse(ref.type());
        Identifier stat = Identifier.tryParse(ref.stat());
        if (type == null || stat == null) {
            return new Resolved.Unknown();
        }
        Optional<StatType<?>> statType = BuiltInRegistries.STAT_TYPE.getOptional(type);
        return statType.isEmpty() ? new Resolved.Unknown() : stat(statType.get(), stat, reader);
    }

    private static <T> Resolved stat(StatType<T> type, Identifier id, ServerPlayer reader) {
        Optional<T> value = type.getRegistry().getOptional(id);
        if (value.isEmpty()) {
            return new Resolved.Unknown();
        }
        Stat<T> stat = type.get(value.get());
        int raw = reader.getStats().getValue(stat);
        // Stat keeps its formatter private, so the unit is read off what it prints.
        String printed = stat.format(123456);
        if (printed.equals(StatFormatter.DISTANCE.format(123456))) {
            return number(raw / 100); // centimetres, as whole blocks
        }
        if (printed.equals(StatFormatter.TIME.format(123456))) {
            return new Resolved.Seconds(raw / 20); // ticks, as whole seconds
        }
        if (printed.equals(StatFormatter.DIVIDE_BY_TEN.format(123456))) {
            return number(raw / 10); // damage, in tenths of a point, as whole points
        }
        return number(raw);
    }

    private static Resolved score(String name, ServerPlayer reader) {
        Objective objective = server(reader).getScoreboard().getObjective(name);
        if (objective == null) {
            return new Resolved.Unknown();
        }
        ReadOnlyScoreInfo info = server(reader).getScoreboard().getPlayerScoreInfo(reader, objective);
        return number(info == null ? 0 : info.value());
    }

    private static @Nullable AdvancementHolder holder(String id, ServerPlayer reader) {
        Identifier parsed = Identifier.tryParse(id);
        return parsed == null ? null : server(reader).getAdvancements().get(parsed);
    }

    private static Resolved advancement(String id, ServerPlayer reader) {
        AdvancementHolder holder = holder(id, reader);
        if (holder == null) {
            return new Resolved.Unknown();
        }
        return new Resolved.Of(BarkValue.done(reader.getAdvancements().getOrStartProgress(holder).isDone()));
    }

    private static Resolved title(String id, ServerPlayer reader) {
        AdvancementHolder holder = holder(id, reader);
        Optional<DisplayInfo> display = holder == null ? Optional.empty() : holder.value().display();
        return display.isEmpty() ? new Resolved.Unknown() : cut(text(display.get().title()));
    }

    private static Resolved mod(String name, BarkSpeaker speaker, ServerPlayer reader) {
        Identifier parsed = Identifier.tryParse(name);
        Optional<BarkValues.Source> source = parsed == null ? Optional.empty() : BarkValues.get(parsed);
        if (source.isEmpty()) {
            return new Resolved.Unknown();
        }
        try {
            BarkValue value = source.get().value(speaker, reader);
            if (value == null) {
                if (WARNED_SOURCES.add(name)) {
                    LOGGER.error("A bark value source ({}) gave nothing for {}: the line shows ? there", name, reader.getGameProfile().name());
                }
                return new Resolved.Missing();
            }
            Resolved resolved = cut(new Resolved.Of(value));
            if (resolved instanceof Resolved.Of(BarkValue.Markup(Component markup))) {
                warnRefused(name, markup);
            }
            Component text = switch (resolved) {
                case Resolved.Of(BarkValue.Text(Component t)) -> t;
                case Resolved.Of(BarkValue.Markup(Component markup)) -> markup;
                default -> null; // no other kind holds a text
            };
            RuntimeException failure = text == null ? null : encodeFailure(text, reader);
            if (failure != null) {
                if (WARNED_SOURCES.add(name)) {
                    LOGGER.error("A bark value source ({}) gave {} a text that can't be sent to a player, as a translation's"
                            + " arguments must be text, strings, numbers or booleans: the line shows ? there", name,
                            reader.getGameProfile().name(), failure);
                }
                return new Resolved.Missing();
            }
            return resolved;
        } catch (Throwable e) {
            Callbacks.rethrowIfFatal(e);
            if (WARNED_SOURCES.add(name)) {
                LOGGER.error("A bark value source ({}) failed for {}: the line shows ? there", name, reader.getGameProfile().name(), e);
            }
            return new Resolved.Missing();
        }
    }

    /**
     * Warns, once for a value's name, of the tags in a markup value that it can't hold, in the server's translation of it: they
     * show as text in it, to every reader.
     */
    private static void warnRefused(String name, Component markup) {
        if (WARNED_MARKUP.contains(name)) {
            return;
        }
        Set<String> refused = BarkMarkup.refusedInValue(markup.getString());
        if (!refused.isEmpty() && WARNED_MARKUP.add(name)) {
            LOGGER.warn("A bark markup value ({}) holds tags a value can't, which show as text: <{}>. A value can't hold value"
                    + " tags, <task>, <next>, <cut>, <pause> or <speed>", name, String.join(">, <", refused));
        }
    }

    /**
     * Why a mod's text can't be sent, encoded as it will be ({@link Sendable#failure}), such as a translation with an argument
     * that isn't text, a string, a number or a boolean. It is tried here, on the server thread, so the failure is the
     * source's, logged with its name, and the reader is sent the value as missing. The values field never throws as the line
     * goes out either ({@link ValueField#write}), but by then it can only name the value's key.
     *
     * @return what the encode threw, or null if the text can be sent
     */
    private static @Nullable RuntimeException encodeFailure(Component text, ServerPlayer reader) {
        return Sendable.failure(text, server(reader).registryAccess());
    }
}
