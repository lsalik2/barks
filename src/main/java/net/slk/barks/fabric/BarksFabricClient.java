package net.slk.barks.fabric;

import java.nio.file.Path;
import java.util.function.Predicate;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLevelEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElement;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelExtractionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.event.client.player.ClientPreAttackCallback;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.resources.Identifier;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManagerReloadListener;
import net.slk.barks.api.Barks;
import net.slk.barks.client.ClientBubbles;
import net.slk.barks.client.ClientHandshake;
import net.slk.barks.client.ClientReplies;
import net.slk.barks.client.ClientRules;
import net.slk.barks.client.effect.EffectGuard;
import net.slk.barks.client.render.BubbleRenderer;
import net.slk.barks.client.render.ScreenBubbles;
import net.slk.barks.client.render.SkinTextures;
import net.slk.barks.client.skin.SkinReloader;
import net.slk.barks.client.skin.Skins;
import net.slk.barks.core.ClientReplyServices;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ClientConfig;
import net.slk.barks.core.config.ConfigFiles;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ClientHelloPayload;
import net.slk.barks.core.network.CloseRepliesPayload;
import net.slk.barks.core.network.DefinitionsPayload;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.JoinNotices;
import net.slk.barks.core.network.PauseBarkPayload;
import net.slk.barks.core.network.PickReplyPayload;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.network.ServerRulesPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.ShowRepliesPayload;

/** Barks' client entrypoint. */
public final class BarksFabricClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        Path file = FabricLoader.getInstance().getConfigDir().resolve("barks-client.json");
        BarksConfig.setClientFile(file);
        BarksConfig.setClient(
                ConfigFiles.load(file, ClientConfig.class, ClientConfig::new).sanitized());

        // The handshake: the client keeps the server's hello and answers it with its own protocol and version. Registering
        // this receiver is what tells a server, during configuration, that this client has Barks. Every connection passes
        // through configuration, so INIT clears the last server's hello, and a server without Barks leaves none behind.
        // Fabric runs configuration receivers on the netty thread, not the client thread, so this one only keeps the hello,
        // in a volatile field, and answers.
        ClientConfigurationConnectionEvents.INIT.register((handler, client) -> ClientHandshake.reset());
        ClientConfigurationNetworking.registerGlobalReceiver(ServerHelloPayload.TYPE, (payload, context) -> {
            ClientHandshake.received(payload);
            context.responseSender().sendPacket(new ClientHelloPayload(BarksProtocol.CURRENT, BarksFabric.modVersion()));
        });
        // Fabric runs the play receivers on the client thread.
        ClientPlayNetworking.registerGlobalReceiver(ShowBarkPayload.TYPE, (payload, context) -> ClientBubbles.show(payload));
        ClientPlayNetworking.registerGlobalReceiver(EndBarkPayload.TYPE, (payload, context) -> ClientBubbles.end(payload));
        ClientPlayNetworking.registerGlobalReceiver(PauseBarkPayload.TYPE, (payload, context) -> ClientBubbles.pause(payload));
        ClientPlayNetworking.registerGlobalReceiver(ShowRepliesPayload.TYPE, (payload, context) -> ClientReplies.show(payload));
        ClientPlayNetworking.registerGlobalReceiver(CloseRepliesPayload.TYPE, (payload, context) -> ClientReplies.close(payload));
        ClientPlayNetworking.registerGlobalReceiver(ServerRulesPayload.TYPE,
                (payload, context) -> ClientRules.set(payload.allowSeeThrough()));
        // The server's emotions and voices replace the last ones; the client thread runs this, and the lookups read it at once.
        ClientPlayNetworking.registerGlobalReceiver(DefinitionsPayload.TYPE, (payload, context) -> Definitions.received(payload));
        // Skins and skin rules: read from the resource packs when the game starts and on every resource reload (F3+T).
        ResourceLoader.get(PackType.CLIENT_RESOURCES)
                .registerReloadListener(Identifier.fromNamespaceAndPath(Barks.MOD_ID, "skins"), new SkinReloader());
        // A resource reload switches back on the mods' effects that threw, as rejoining does.
        ResourceLoader.get(PackType.CLIENT_RESOURCES)
                .registerReloadListener(Identifier.fromNamespaceAndPath(Barks.MOD_ID, "effects"),
                        (ResourceManagerReloadListener) manager -> EffectGuard.reset());
        // It gives up the bubbles' looks kept too, painted in the skins and fonts before it.
        ResourceLoader.get(PackType.CLIENT_RESOURCES)
                .registerReloadListener(Identifier.fromNamespaceAndPath(Barks.MOD_ID, "looks"),
                        (ResourceManagerReloadListener) manager -> BubbleRenderer.clearLooks());
        ClientTickEvents.END_CLIENT_TICK.register(ClientBubbles::tick);
        ClientTickEvents.END_CLIENT_TICK.register(ClientReplies::tick); // after the bubbles' clock has moved on
        // Skinned bubbles' textures are freed here, between frames: those of slots no bubble has drawn from for 100 ticks,
        // and all of them when the skins have reloaded since the last tick.
        ClientTickEvents.END_CLIENT_TICK.register(client -> SkinTextures.shared().tick(Skins.current().generation()));
        // A new level, as on a change of dimension: the bubbles and replies of points and blocks stood in the old one, and its
        // entities' ids may be the new one's, so no name tag stays hidden. It fires on the client thread, also when the client
        // joins, where JOIN then clears every bubble anyway.
        ClientLevelEvents.AFTER_CLIENT_LEVEL_CHANGE.register((client, level) -> {
            ClientBubbles.levelChanged();
            ClientReplies.levelChanged();
            BubbleRenderer.levelChanged();
            SkinTextures.shared().releaseAll();
        });
        // Picks go to the server through one sender, the attack key's and a client test's picks by id (BarkClientReplies)
        // alike. A server that doesn't take Barks's picks is sent none.
        Predicate<PickReplyPayload> sendPick = pick -> {
            if (!ClientPlayNetworking.canSend(PickReplyPayload.TYPE)) {
                return false;
            }
            ClientPlayNetworking.send(pick);
            return true;
        };
        ClientReplies.sendPicksWith(sendPick);
        // The client API's test helper reads and picks the replies through this, as common code can't reach client code.
        ClientReplyServices.set(ClientReplies.SERVICE);
        // The attack key on a reply goes to the reply and nothing else: a pick of the player's own is sent to the server, which
        // decides it, and the attack is cancelled, as it is on anyone else's reply.
        ClientPreAttackCallback.EVENT.register((client, player, clickCount) -> {
            ClientReplies.Attack attack = ClientReplies.attack(client, player, clickCount);
            if (attack.pick() != null) {
                sendPick.test(attack.pick());
            }
            return attack.kind() != ClientReplies.Attack.Kind.PASS;
        });
        // While the attack would go to a reply, vanilla's outline of the block under the crosshair isn't drawn, as a click
        // wouldn't reach that block.
        LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outline) -> !ClientReplies.takesTheAttack(Minecraft.getInstance()));
        // Bubbles are read once the frame's camera is placed, then submitted with the level's other features.
        LevelExtractionEvents.END_EXTRACTION.register(context -> BubbleRenderer.extract(context.level(), context.camera(),
                context.deltaTracker().getGameTimeDeltaPartialTick(false)));
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> BubbleRenderer.submit(context.submitNodeCollector(), context.poseStack()));
        // Screen spots' bubbles are drawn with the HUD, just under the chat: they hide with it on F1, and menus draw over them.
        // The HUD is updated with the frame's time before it is drawn, so the element keeps the frame's partial tick for it.
        HudElementRegistry.attachElementBefore(VanillaHudElements.CHAT,
                Identifier.fromNamespaceAndPath(Barks.MOD_ID, "screen_bubbles"), new HudElement() {
                    private float partialTick;

                    @Override
                    public void update(DeltaTracker deltaTracker) {
                        partialTick = deltaTracker.getGameTimeDeltaPartialTick(false);
                    }

                    @Override
                    public void extractRenderState(GuiGraphicsExtractor graphics) {
                        ScreenBubbles.extract(graphics, partialTick);
                    }
                });
        // DISCONNECT may fire on the netty thread (on a kick, a stop or a timeout), so the reset is moved to the client
        // thread. JOIN fires on the client thread at the end of the login packet, before any of the server's payloads, and
        // resets again in case a disconnect's reset never ran. Neither touches the hello: it arrives during configuration,
        // before JOIN, so JOIN reads it (to say if the server's Barks is newer) and the next connection's INIT clears it.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> client.execute(BarksFabricClient::reset));
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            reset();
            ClientHandshake.hello()
                    .flatMap(hello -> JoinNotices.olderVersion(hello, BarksProtocol.CURRENT, BarksFabric.modVersion()))
                    .ifPresent(message -> client.gui.hud.getChat().addClientSystemMessage(message));
        });
    }

    /**
     * Forgets the last server's bubbles, replies, rules and definitions, and the warnings of its lines, frees the skinned
     * bubbles' textures, and switches back on the mods' effects that threw. Runs on the client thread.
     */
    private static void reset() {
        EffectGuard.reset();
        Definitions.clearReceived();
        ClientBubbles.clear();
        ClientBubbles.resetWarnings();
        ClientReplies.clear();
        ClientRules.reset();
        BubbleRenderer.reset();
        SkinTextures.shared().releaseAll();
    }
}
