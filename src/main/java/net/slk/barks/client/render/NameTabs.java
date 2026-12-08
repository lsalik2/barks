package net.slk.barks.client.render;

import it.unimi.dsi.fastutil.ints.IntOpenHashSet;
import it.unimi.dsi.fastutil.ints.IntSet;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Team;
import org.jspecify.annotations.Nullable;

/**
 * Which of a speaker's bubbles carries its name on a tab, and whether one does. The tab goes on the speaker's newest
 * bubble drawn, once that bubble's box is fully open; until then it stays on the bubble that carried it, so the name never
 * goes missing between lines ({@link #tabSource}). It shows that bubble's speaker name, the one chat uses, when the player
 * has name tabs on and the name is the speaker's own: one a mod or file gave the line, a player's, or an entity's custom
 * name. An unnamed mob, a point or a screen spot gets none, nor does a name that is blank, nor a name vanilla hides from
 * the player, for the speaker's team or as it is invisible to them ({@link #hidesName}). A reply never has one: it is no
 * line of its speaker's, and its name is empty.
 *
 * <p>While one of an entity's bubbles carries its name, vanilla's name tag over it is hidden, as the tab already shows the
 * name, and its stack stands where the tag would have been. Each frame, {@link BubbleRenderer} marks every entity one of
 * whose bubbles it gave the tab, then begins the next frame. The game reads the entities' name tags before the bubbles, so
 * both it (through {@code EntityRendererMixin}) and the bubbles' anchors read the marks of the last finished frame: a
 * speaker that stops being marked gets its name tag back a frame later. All of this runs on the render thread.
 */
public final class NameTabs {
    /** A name colour whose red, green and blue add up to more than this is light, and gets the text shadow. */
    private static final int LIGHT = 300;
    /** The ids of the entities one of whose bubbles carried the tab in the last finished frame: their tags are hidden. */
    private static IntSet hidden = new IntOpenHashSet();
    /** The ids marked so far in the frame under way; swapped with {@link #hidden} when the next frame begins. */
    private static IntSet marking = new IntOpenHashSet();

    private NameTabs() {}

    /**
     * Ends the frame under way and begins the next: the entities marked in it are those whose name tags are hidden until
     * the next frame ends, and the new frame starts with none marked. The renderer calls it once each frame, also when it
     * draws no bubble, so a speaker it no longer draws gets its name tag back.
     */
    static void beginFrame() {
        IntSet finished = marking;
        marking = hidden;
        marking.clear();
        hidden = finished;
    }

    /**
     * Marks an entity one of whose bubbles carries its name on a tab this frame, so its name tag is hidden once the frame
     * ends.
     *
     * @param entityId the speaking entity's id
     */
    static void tabbed(int entityId) {
        marking.add(entityId);
    }

    /**
     * Returns whether an entity's name tag is hidden, as one of its bubbles carried its name on a tab in the last finished
     * frame. Vanilla's name tag is then left out of the entity's render state, and its stack stands above its head.
     *
     * @param entityId the entity's id
     * @return true if the last finished frame marked it
     */
    public static boolean hidesNameTag(int entityId) {
        return hidden.contains(entityId);
    }

    /** Forgets every mark, the frame under way's too, so no name tag is hidden: as on a new level or a new server. */
    static void reset() {
        hidden.clear();
        marking.clear();
    }

    /**
     * Returns whether a bubble shows its speaker's name on a tab.
     *
     * @param nameTabsOn          the player's Name Tabs option
     * @param name                the line's speaker name
     * @param ownName             whether the server said the name is the speaker's own; an older server never says so
     * @param playerOrCustomNamed whether the speaker is a player or an entity with a custom name, whose name is its own
     *                            whatever the server says; false for a speaker that is no entity
     * @param nameHidden          whether vanilla hides the speaking entity's name from the player ({@link #hidesName}), so
     *                            a tab would show a name the server hides
     * @return true when the option is on, the name is the speaker's own, isn't blank, empty or only spaces, and isn't hidden
     */
    static boolean shows(boolean nameTabsOn, Component name, boolean ownName, boolean playerOrCustomNamed,
                         boolean nameHidden) {
        return nameTabsOn && !nameHidden && (ownName || playerOrCustomNamed) && !name.getString().isBlank();
    }

    /**
     * Returns whether vanilla hides an entity's name from the player: for the entity's team's name tag visibility, or as the
     * entity is invisible to them, as {@link #nameShown} decides. Only a living entity's name is hidden so, as only its name
     * tag follows these rules in vanilla, and not an armor stand's ({@link #followsTeamAndInvisibility}). Vanilla's other reasons for leaving a name tag out (a mob's name shows only under
     * the crosshair, a sneaking player's not from far off, none with the HUD hidden) don't count: the tab shows the name
     * whenever the speaker talks.
     *
     * @param entity the speaking entity, or null for a speaker that is none
     * @param viewer the player, or null when there is none
     * @return true when its name is hidden from the player
     */
    static boolean hidesName(@Nullable Entity entity, @Nullable Player viewer) {
        if (entity == null || !followsTeamAndInvisibility(entity.getClass()) || viewer == null) {
            return false;
        }
        LivingEntity living = (LivingEntity) entity;
        boolean visible = !living.isInvisibleTo(viewer);
        PlayerTeam team = living == viewer ? null : living.getTeam();
        PlayerTeam viewerTeam = viewer.getTeam();
        return !nameShown(team == null ? null : team.getNameTagVisibility(), viewerTeam != null,
                team != null && viewerTeam != null && team.isAlliedTo(viewerTeam), team != null && team.canSeeFriendlyInvisibles(),
                visible);
    }

    /**
     * Returns whether vanilla hides an entity of this kind's name by its team and its invisibility: a living entity's name
     * does, but an armor stand's doesn't, as {@code ArmorStandRenderer} shows it by its custom name's visibility alone, so
     * an invisible stand with a visible name (a hologram, or a narrator) still shows it, and keeps its tab.
     *
     * @param type the entity's class
     * @return true when its name tag follows its team and its invisibility
     */
    static boolean followsTeamAndInvisibility(Class<? extends Entity> type) {
        return LivingEntity.class.isAssignableFrom(type) && !ArmorStand.class.isAssignableFrom(type);
    }

    /**
     * Returns whether vanilla shows a living entity's name to the player, by its team's name tag visibility and whether the
     * entity is invisible to them, as {@code LivingEntityRenderer.shouldShowName} decides it: a name that is always shown
     * still hides on an invisible entity; one never shown hides from everyone; one hidden from other teams shows to a
     * teammate, invisible or not where the team sees its invisible members, and to a player on no team if visible; one
     * hidden from its own team shows, if visible, to anyone else.
     *
     * @param visibility             the entity's team's name tag visibility, or null for an entity on no team, or the
     *                               player themselves
     * @param viewerOnATeam          whether the player is on a team
     * @param allied                 whether the player is on the entity's team
     * @param seesFriendlyInvisibles whether the entity's team sees its invisible members
     * @param visible                whether the entity is visible to the player
     * @return true when vanilla shows the name
     */
    static boolean nameShown(Team.@Nullable Visibility visibility, boolean viewerOnATeam, boolean allied,
                             boolean seesFriendlyInvisibles, boolean visible) {
        if (visibility == null) {
            return visible;
        }
        return switch (visibility) {
            case ALWAYS -> visible;
            case NEVER -> false;
            case HIDE_FOR_OTHER_TEAMS -> viewerOnATeam ? allied && (seesFriendlyInvisibles || visible) : visible;
            case HIDE_FOR_OWN_TEAM -> viewerOnATeam ? !allied && visible : visible;
        };
    }

    /**
     * Returns whether an entity's name is its own whatever the server says: a player's, or a custom name.
     *
     * @param entity the speaking entity, or null for a speaker that is none, or one the client doesn't have
     * @return true for a player or a custom-named entity
     */
    static boolean playerOrCustomNamed(@Nullable Entity entity) {
        return entity instanceof Player || entity != null && entity.hasCustomName();
    }

    /**
     * Returns which of a speaker's bubbles may carry its tab, which is also the one whose line's name the tab shows: its
     * newest bubble drawn, once that bubble's box is fully open ({@link net.slk.barks.client.style.BubbleBox#open()}).
     * Until then, as a new line's box opens on arriving, the bubble that carried the tab keeps it, so the name never goes
     * missing between lines. With none that did, as for a speaker's first line, the newest takes it as its box opens, and
     * its tab is painted once the box is open.
     *
     * @param drawn      how many of the speaker's bubbles are drawn this frame; never counting a reply
     * @param newestOpen whether the newest one's box is fully open this frame
     * @param carried    the index, newest first, of the bubble drawn this frame that carried the tab when last drawn, or
     *                   -1 for none
     * @return the index, newest first, of the bubble that may carry the tab, or -1 when none is drawn
     */
    static int tabSource(int drawn, boolean newestOpen, int carried) {
        if (drawn == 0) {
            return -1;
        }
        return newestOpen || carried < 0 || carried >= drawn ? 0 : carried;
    }

    /**
     * Returns whether a tab's name is drawn with the game's text shadow, as the mockups draw a light one.
     *
     * @param nameColor the name's colour, as 0xAARRGGBB; its alpha doesn't count
     * @return true when its red, green and blue add up to more than 300
     */
    static boolean shadowed(int nameColor) {
        return (nameColor >> 16 & 0xFF) + (nameColor >> 8 & 0xFF) + (nameColor & 0xFF) > LIGHT;
    }
}
