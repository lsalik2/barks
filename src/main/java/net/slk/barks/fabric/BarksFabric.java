package net.slk.barks.fabric;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.FakePlayer;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.fabricmc.fabric.api.networking.v1.context.PacketContextProvider;
import net.fabricmc.fabric.api.resource.v1.ResourceLoader;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.network.Connection;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.packs.PackType;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.slk.barks.core.BarkServices;
import net.slk.barks.core.command.BarkCommand;
import net.slk.barks.core.config.BarksConfig;
import net.slk.barks.core.config.ConfigFiles;
import net.slk.barks.core.config.ServerConfig;
import net.slk.barks.core.data.BarksData;
import net.slk.barks.core.data.DataProblems;
import net.slk.barks.core.data.Definitions;
import net.slk.barks.core.data.Definitions.PackInput;
import net.slk.barks.core.data.LiveSources;
import net.slk.barks.core.memory.MemoryScope;
import net.slk.barks.core.network.BarksProtocol;
import net.slk.barks.core.network.ClientHelloPayload;
import net.slk.barks.core.network.DefinitionsPayload;
import net.slk.barks.core.network.CloseRepliesPayload;
import net.slk.barks.core.network.EndBarkPayload;
import net.slk.barks.core.network.JoinNotices;
import net.slk.barks.core.network.PauseBarkPayload;
import net.slk.barks.core.network.PickReplyPayload;
import net.slk.barks.core.network.ServerHelloPayload;
import net.slk.barks.core.network.ServerRulesPayload;
import net.slk.barks.core.network.ShowBarkPayload;
import net.slk.barks.core.network.ShowRepliesPayload;
import net.slk.barks.core.server.BarkEngine;
import net.slk.barks.core.server.PlayerProtocols;
import net.slk.barks.core.server.ServerMarkup;
import net.slk.barks.core.trigger.RightClicks;
import org.jspecify.annotations.Nullable;

/** Barks' main entrypoint, on both sides. */
public final class BarksFabric implements ModInitializer {
    private static final PlayerProtocols PROTOCOLS = new PlayerProtocols();

    /**
     * The protocol each connection's client answered with, which the join and reload sends read. Game tests answer for their
     * mock players here.
     *
     * @return the live record
     */
    public static PlayerProtocols protocols() {
        return PROTOCOLS;
    }

    @Override
    public void onInitialize() {
        BarksConfig.setServer(
                ConfigFiles.load(
                                FabricLoader.getInstance().getConfigDir().resolve("barks-server.json"),
                                ServerConfig.class,
                                ServerConfig::new)
                        .sanitized());

        PayloadTypeRegistry<RegistryFriendlyByteBuf> clientbound = PayloadTypeRegistry.clientboundPlay();
        clientbound.register(ShowBarkPayload.TYPE, ShowBarkPayload.STREAM_CODEC);
        clientbound.register(EndBarkPayload.TYPE, EndBarkPayload.STREAM_CODEC);
        clientbound.register(PauseBarkPayload.TYPE, PauseBarkPayload.STREAM_CODEC);
        clientbound.register(ShowRepliesPayload.TYPE, ShowRepliesPayload.STREAM_CODEC);
        clientbound.register(CloseRepliesPayload.TYPE, CloseRepliesPayload.STREAM_CODEC);
        clientbound.register(ServerRulesPayload.TYPE, ServerRulesPayload.STREAM_CODEC);
        clientbound.register(DefinitionsPayload.TYPE, DefinitionsPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundPlay().register(PickReplyPayload.TYPE, PickReplyPayload.STREAM_CODEC);
        // Both hellos are named barks:hello: each phase and direction has its own registry.
        PayloadTypeRegistry.clientboundConfiguration().register(ServerHelloPayload.TYPE, ServerHelloPayload.STREAM_CODEC);
        PayloadTypeRegistry.serverboundConfiguration().register(ClientHelloPayload.TYPE, ClientHelloPayload.STREAM_CODEC);

        PlayerProtocols protocols = PROTOCOLS;
        FabricBarkTransport transport = new FabricBarkTransport(protocols);
        BarkEngine engine = new BarkEngine(transport, BarksConfig::server);
        BarkServices.set(engine);
        // Memory: the player's shared memory and each NPC's, in data attachments saved with them.
        MemoryScope.store(new FabricMemoryStore());
        ServerTickEvents.END_SERVER_TICK.register(engine::tick);
        // In singleplayer one engine serves each world's integrated server in turn.
        ServerLifecycleEvents.SERVER_STARTING.register(engine::open);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            engine.clear();
            RightClicks.clear();
        });
        // Data files: loaded on server start and /reload with the live sources' entries, and gone with the server, the
        // entries too, so one world's don't show in the next.
        ResourceLoader.get(PackType.SERVER_DATA)
                .registerReloadListener(Identifier.fromNamespaceAndPath("barks", "data"), new BarksDataReloader());
        ServerLifecycleEvents.END_DATA_PACK_RELOAD.register((server, resources, success) -> {
            if (success) {
                DataProblems.tellOperators(server, Definitions.current().problems());
                // Everyone on protocol 7 gets the new definitions, replacing what they had: as they are from protocol 9, and
                // with Barks's own moves in place of the mods' before it.
                Definitions.sendReloaded(server.getPlayerList().getPlayers(), transport::protocol, transport::send);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            Definitions.set(BarksData.EMPTY);
            Definitions.setPackInput(PackInput.EMPTY);
            LiveSources.clear();
        });
        // Any damage that hurts an entity, from any source: a scene that asks for it is interrupted when a speaker of it is
        // hurt, and an NPC no scene holds fires its hurt triggers. One that dies fires its death triggers.
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (damageTaken > 0) {
                engine.hurt(entity, dealtBy(source));
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> engine.died(entity, dealtBy(source)));
        // A pick only asks: the engine decides, and a refused hit is ignored quietly. Fabric runs this on the server thread.
        ServerPlayNetworking.registerGlobalReceiver(PickReplyPayload.TYPE,
                (payload, context) -> engine.pickReply(context.player(), payload.setId(), payload.index(), false));
        CommandRegistrationCallback.EVENT.register((dispatcher, context, environment) -> BarkCommand.register(dispatcher, context));
        // A right-click on an entity: a trigger that starts something takes the click from its usual action. The server
        // decides, so on the client the click always goes on. A mod's fake player, as automation uses, never fires a trigger.
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> player instanceof ServerPlayer clicker
                && !(player instanceof FakePlayer)
                && RightClicks.decide(clicker, entity, hand, hit != null) == RightClicks.Answer.BLOCK
                ? InteractionResult.SUCCESS : InteractionResult.PASS);
        // Coming near and places: joining, respawning or changing dimension next to an NPC or inside a place isn't coming
        // near or walking in, so the next check of such a player only records where they are. One who leaves is forgotten,
        // as they disconnect or a game test removes them.
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> engine.triggers().arrived(handler.player));
        ServerPlayerEvents.AFTER_RESPAWN.register((before, after, alive) -> engine.triggers().arrived(after));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, from, to) -> engine.triggers().arrived(player));
        ServerPlayerEvents.LEAVE.register(player -> engine.triggers().left(player));
        // An NPC gone for good, killed or discarded as a mob that despawns is, takes the once and the waits its triggers kept
        // with no player; one saved with its chunk keeps them.
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> engine.triggers().removed(entity));

        // The handshake. CONFIGURE fires once the client's channel list has arrived, so canSend sees a client that registered
        // the hello: only a Barks of 0.6.0 or later does. Anyone else keeps protocol NONE and gets chat lines. Answers are
        // kept by connection, which lasts from configuration through play, so another connection of the same account (a
        // dropped one still timing out, or the account joining twice) can't overwrite or forget this one's.
        // Fabric runs configuration receivers on the netty thread that delivered the packet, and CONFIGURE can run there too
        // (when the client's channel list is what starts configuration), so only thread-safe work belongs in them. The store
        // is concurrent, the config sits in a volatile field, and completing a task from a receiver is how Fabric's own
        // configuration tasks finish.
        ServerConfigurationConnectionEvents.CONFIGURE.register((handler, server) -> {
            protocols.forget(connection(handler));
            if (ServerConfigurationNetworking.canSend(handler, ServerHelloPayload.TYPE)) {
                handler.addTask(new HelloTask(ServerMarkup.hello(modVersion(), BarksConfig.server().joinNotices)));
            }
        });
        // The client's answer lets configuration go on. The task is completed first: it throws for a hello the server never
        // asked for, or a second one, and then nothing is recorded. The answer is still kept before the player can join,
        // since the client's reply to whatever the server sends next is read on this same thread once this receiver returns.
        ServerConfigurationNetworking.registerGlobalReceiver(ClientHelloPayload.TYPE, (payload, context) -> {
            context.packetListener().completeTask(HelloTask.TYPE);
            protocols.answered(connection(context.packetListener()), payload.protocol());
        });
        // A connection closes either in configuration or in play, so between them these forget each answer when it closes.
        ServerConfigurationConnectionEvents.DISCONNECT.register((handler, server) -> protocols.forget(connection(handler)));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> protocols.forget(connection(handler)));

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            int protocol = protocols.protocol(connection(handler));
            // By protocol, not canSend: a 0.5 client registers barks:rules too, and an extra field a later release adds to the
            // payload would disconnect it.
            if (protocol >= BarksProtocol.FIRST) {
                sender.sendPacket(new ServerRulesPayload(BarksConfig.server().allowSeeThrough));
            }
            if (protocol >= BarksProtocol.SEVENTH) {
                sender.sendPacket(Definitions.toSend(protocol));
            }
            JoinNotices.withoutBarks(protocol, BarksConfig.server().joinNotices).ifPresent(handler.player::sendSystemMessage);
        });
    }

    /**
     * The network connection a packet listener runs on, from Fabric's packet context.
     *
     * @return the connection, or {@code null} if the context names none
     */
    static @Nullable Connection connection(PacketContextProvider listener) {
        return listener.getPacketContext().get(PacketContext.CONNECTION);
    }

    /**
     * The player who dealt a blow, which its hurt and death triggers have, or null for one no player dealt. A mod's fake
     * player, as automation uses, is no player, as its right-click fires no trigger either.
     */
    static @Nullable ServerPlayer dealtBy(DamageSource source) {
        return source.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer) ? player : null;
    }

    /** Barks' version, as its mod metadata gives it. */
    static String modVersion() {
        return FabricLoader.getInstance().getModContainer("barks").orElseThrow().getMetadata().getVersion().getFriendlyString();
    }
}
