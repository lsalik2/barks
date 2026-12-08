package net.slk.barks.mixin.client;

import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.state.EntityRenderState;
import net.minecraft.world.entity.Entity;
import net.slk.barks.client.render.NameTabs;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Hides vanilla's name tag over an entity while one of its bubbles carries its name on a tab ({@link NameTabs}), so the
 * name shows once, on the tab, and the bubbles stand where the tag would have been.
 */
@Mixin(EntityRenderer.class)
public abstract class EntityRendererMixin {
    /**
     * Leaves the name tag out of the entity's render state when the last finished frame marked the entity as tabbed. The
     * hook is the final overload that every entity's name tags go through, the only place the game sets the name tag: the
     * living entities' renderer overrides the three-argument one and calls this one directly. The score line under a
     * player's name is left as the game sets it.
     */
    @Inject(method = "extractNameTags(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/client/renderer/entity/state/EntityRenderState;FDD)V",
            at = @At("TAIL"))
    private void barks$hideTabbedNameTag(Entity entity, EntityRenderState state, float partialTick, double nameTagDistance,
                                         double scoreDistance, CallbackInfo ci) {
        if (NameTabs.hidesNameTag(entity.getId())) {
            state.nameTag = null;
        }
    }
}
