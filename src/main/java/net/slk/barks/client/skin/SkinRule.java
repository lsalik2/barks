package net.slk.barks.client.skin;

import com.google.gson.JsonElement;
import com.mojang.datafixers.util.Either;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EntityType;
import net.slk.barks.core.data.TemplateCodecs;

/**
 * A pack's rule file, {@code assets/<namespace>/barks/skin_rules/<path>.json}: a skin or a built-in style for the bubbles of
 * some entity types. In JSON it is {@code skin}, the look's id, and {@code entities}, a list of entity type ids and entity
 * type tags with a {@code #} in front, like {@code ["minecraft:villager", "#minecraft:raiders"]}. Both are required, and
 * they are the only keys, a public format that locks at 1.0, as {@code docs/schemas/skin_rule.schema.json} writes it.
 *
 * <p>A rule whose list is empty matches nothing, so a higher pack switches a rule off by giving a file of the same id an
 * empty list.
 *
 * @param look     the skin's id, or a built-in style's: {@code barks:} and the style's name in lower case, like
 *                 {@code barks:parchment}
 * @param entities the entity types (left) and entity type tags (right) whose bubbles get the look; none switches the rule
 *                 off
 */
public record SkinRule(Identifier look, List<Either<Identifier, TagKey<EntityType<?>>>> entities) {
    /** An entity type's id, or an entity type tag's with a {@code #} in front. */
    private static final Codec<Either<Identifier, TagKey<EntityType<?>>>> ENTITY = Codec.STRING.comapFlatMap(SkinRule::entity,
            entity -> entity.map(Identifier::toString, tag -> "#" + tag.location()));

    /** The codec of a rule file, whose errors name their field. */
    static final Codec<SkinRule> CODEC = TemplateCodecs.readable(TemplateCodecs.object(TemplateCodecs.strict(
                    RecordCodecBuilder.<SkinRule>mapCodec(i -> i.group(
                                    TemplateCodecs.required("skin", SkinSpec.Codecs.ID).forGetter(SkinRule::look),
                                    TemplateCodecs.required("entities", TemplateCodecs.list(ENTITY)).forGetter(SkinRule::entities))
                            .apply(i, SkinRule::new)),
                    Set.of("skin", "entities")),
            "a skin rule"));

    /** Refuses a missing look, and keeps its own copy of the list. */
    public SkinRule {
        Objects.requireNonNull(look, "look");
        entities = List.copyOf(entities);
    }

    /**
     * Reads a rule file. Like the data files, it is strict: a key it doesn't know, a missing key or a value of the wrong kind
     * is an error.
     *
     * @param json the file's JSON
     * @return the rule, or an error naming each field that is wrong, like {@code entities[1]: ...}
     */
    public static DataResult<SkinRule> parse(JsonElement json) {
        return CODEC.parse(JsonOps.INSTANCE, json);
    }

    /**
     * Reads one of {@code entities}: an entity type's id, or an entity type tag's with a {@code #} in front. Neither is
     * looked up, so a type or a tag no mod has yet is still read, and matches nothing.
     *
     * @param text the list's string
     * @return the type's id (left) or the tag (right), or an error for text that is no id or has an empty path
     */
    private static DataResult<Either<Identifier, TagKey<EntityType<?>>>> entity(String text) {
        boolean tag = text.startsWith("#");
        Identifier id = Identifier.tryParse(tag ? text.substring(1) : text);
        if (id == null || id.getPath().isEmpty()) {
            return DataResult.error(() -> "an entity type's id, or a tag's with a # in front, not \"" + text + "\"");
        }
        if (tag) {
            return DataResult.success(Either.right(TagKey.create(Registries.ENTITY_TYPE, id)));
        }
        return DataResult.success(Either.left(id));
    }
}
