package ru.afktimer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.text.MutableText;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.math.Vec3d;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class AfkTimerMod implements ModInitializer {
    public static final String MOD_ID = "afktimer";
    private static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path CONFIG_PATH = FabricLoader.getInstance().getConfigDir().resolve("afk-timer.json");

    private static final Map<UUID, PlayerAfkState> STATES = new HashMap<>();

    private static AfkTimerConfig config;
    private static long serverTicks;

    @Override
    public void onInitialize() {
        config = loadConfig();

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayerEntity player = handler.getPlayer();
            STATES.put(player.getUuid(), new PlayerAfkState(Snapshot.of(player), serverTicks));
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            STATES.remove(handler.getPlayer().getUuid());
        });

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            serverTicks++;
            tickPlayers(server);
        });

        registerCommands();
        LOGGER.info("AFK Timer initialized. AFK threshold: {} seconds", config.afkAfterSeconds);
    }

    private static void tickPlayers(MinecraftServer server) {
        long afkAfterTicks = config.afkAfterSeconds * 20L;
        long actionbarIntervalTicks = config.actionbarEverySeconds * 20L;

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PlayerAfkState state = STATES.computeIfAbsent(
                    player.getUuid(),
                    uuid -> new PlayerAfkState(Snapshot.of(player), serverTicks)
            );

            Snapshot current = Snapshot.of(player);
            if (current.isDifferentFrom(state.lastSnapshot, config.movementEpsilon, config.rotationEpsilonDegrees)) {
                markActive(server, player, state, current);
                continue;
            }

            long inactiveTicks = serverTicks - state.lastActiveTick;
            if (!state.afk && inactiveTicks >= afkAfterTicks) {
                state.afk = true;
                state.afkStartedTick = state.lastActiveTick + afkAfterTicks;

                if (config.broadcastWhenAfk) {
                    broadcast(server, Text.literal("[AFK] ").formatted(Formatting.GRAY)
                            .append(Text.literal(player.getName().getString()).formatted(Formatting.YELLOW))
                            .append(Text.literal(" отошёл от игры.").formatted(Formatting.GRAY)));
                }
            }

            if (serverTicks % actionbarIntervalTicks == 0) {
                sendActionbar(player, state, inactiveTicks, afkAfterTicks);
            }
        }
    }

    private static void markActive(MinecraftServer server, ServerPlayerEntity player, PlayerAfkState state, Snapshot current) {
        boolean wasAfk = state.afk;
        long afkTicks = wasAfk ? serverTicks - state.afkStartedTick : 0L;

        state.lastSnapshot = current;
        state.lastActiveTick = serverTicks;
        state.afk = false;
        state.afkStartedTick = -1L;

        if (wasAfk && config.broadcastWhenBack) {
            broadcast(server, Text.literal("[AFK] ").formatted(Formatting.GRAY)
                    .append(Text.literal(player.getName().getString()).formatted(Formatting.GREEN))
                    .append(Text.literal(" вернулся. AFK: ").formatted(Formatting.GRAY))
                    .append(Text.literal(formatTicks(afkTicks)).formatted(Formatting.AQUA)));
        }
    }

    private static void sendActionbar(ServerPlayerEntity player, PlayerAfkState state, long inactiveTicks, long afkAfterTicks) {
        if (state.afk && config.showActionbarWhenAfk) {
            long afkTicks = serverTicks - state.afkStartedTick;
            player.sendMessage(Text.literal("AFK: ").formatted(Formatting.YELLOW)
                    .append(Text.literal(formatTicks(afkTicks)).formatted(Formatting.AQUA)), true);
            return;
        }

        if (!state.afk && config.showActionbarWhileActive) {
            long ticksLeft = Math.max(0L, afkAfterTicks - inactiveTicks);
            player.sendMessage(Text.literal("AFK через: ").formatted(Formatting.GRAY)
                    .append(Text.literal(formatTicks(ticksLeft)).formatted(Formatting.AQUA)), true);
        }
    }

    private static void registerCommands() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> dispatcher.register(
                CommandManager.literal("afktimer")
                        .then(CommandManager.literal("status")
                                .executes(context -> status(context.getSource())))
                        .then(CommandManager.literal("list")
                                .executes(context -> list(context.getSource())))
                        .then(CommandManager.literal("reload")
                                .requires(source -> source.hasPermissionLevel(2))
                                .executes(context -> reload(context.getSource())))
                        .then(CommandManager.literal("set")
                                .requires(source -> source.hasPermissionLevel(2))
                                .then(CommandManager.argument("seconds", IntegerArgumentType.integer(5))
                                        .executes(context -> setThreshold(
                                                context.getSource(),
                                                IntegerArgumentType.getInteger(context, "seconds")
                                        ))))
        ));
    }

    private static int status(ServerCommandSource source) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayerEntity player = source.getPlayer();
        PlayerAfkState state = STATES.get(player.getUuid());

        if (state == null) {
            source.sendFeedback(() -> Text.literal("AFK Timer: нет данных по игроку."), false);
            return 0;
        }

        long inactiveTicks = serverTicks - state.lastActiveTick;
        MutableText message = Text.literal("AFK Timer: ").formatted(Formatting.GRAY)
                .append(Text.literal(state.afk ? "AFK" : "активен").formatted(state.afk ? Formatting.YELLOW : Formatting.GREEN))
                .append(Text.literal(", бездействие: ").formatted(Formatting.GRAY))
                .append(Text.literal(formatTicks(inactiveTicks)).formatted(Formatting.AQUA))
                .append(Text.literal(", порог: ").formatted(Formatting.GRAY))
                .append(Text.literal(formatSeconds(config.afkAfterSeconds)).formatted(Formatting.AQUA));

        source.sendFeedback(() -> message, false);
        return 1;
    }

    private static int list(ServerCommandSource source) {
        MinecraftServer server = source.getServer();
        int afkCount = 0;
        MutableText message = Text.literal("AFK игроки: ").formatted(Formatting.GRAY);

        for (ServerPlayerEntity player : server.getPlayerManager().getPlayerList()) {
            PlayerAfkState state = STATES.get(player.getUuid());
            if (state != null && state.afk) {
                if (afkCount > 0) {
                    message.append(Text.literal(", ").formatted(Formatting.GRAY));
                }
                long afkTicks = serverTicks - state.afkStartedTick;
                message.append(Text.literal(player.getName().getString()).formatted(Formatting.YELLOW))
                        .append(Text.literal(" (").formatted(Formatting.GRAY))
                        .append(Text.literal(formatTicks(afkTicks)).formatted(Formatting.AQUA))
                        .append(Text.literal(")").formatted(Formatting.GRAY));
                afkCount++;
            }
        }

        if (afkCount == 0) {
            message.append(Text.literal("никого нет").formatted(Formatting.GREEN));
        }

        source.sendFeedback(() -> message, false);
        return afkCount;
    }

    private static int reload(ServerCommandSource source) {
        config = loadConfig();
        source.sendFeedback(() -> Text.literal("AFK Timer: конфиг перезагружен. Порог: ")
                .formatted(Formatting.GREEN)
                .append(Text.literal(formatSeconds(config.afkAfterSeconds)).formatted(Formatting.AQUA)), true);
        return 1;
    }

    private static int setThreshold(ServerCommandSource source, int seconds) {
        config.afkAfterSeconds = seconds;
        config.sanitize();
        saveConfig(config);

        source.sendFeedback(() -> Text.literal("AFK Timer: новый порог AFK — ")
                .formatted(Formatting.GREEN)
                .append(Text.literal(formatSeconds(config.afkAfterSeconds)).formatted(Formatting.AQUA)), true);
        return 1;
    }

    private static AfkTimerConfig loadConfig() {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());

            if (Files.notExists(CONFIG_PATH)) {
                AfkTimerConfig defaultConfig = new AfkTimerConfig();
                saveConfig(defaultConfig);
                return defaultConfig;
            }

            try (Reader reader = Files.newBufferedReader(CONFIG_PATH)) {
                AfkTimerConfig loaded = GSON.fromJson(reader, AfkTimerConfig.class);
                if (loaded == null) {
                    loaded = new AfkTimerConfig();
                }
                loaded.sanitize();
                return loaded;
            }
        } catch (Exception exception) {
            LOGGER.warn("Could not load AFK Timer config, using defaults", exception);
            AfkTimerConfig fallback = new AfkTimerConfig();
            fallback.sanitize();
            return fallback;
        }
    }

    private static void saveConfig(AfkTimerConfig configToSave) {
        try {
            Files.createDirectories(CONFIG_PATH.getParent());
            try (Writer writer = Files.newBufferedWriter(CONFIG_PATH)) {
                GSON.toJson(configToSave, writer);
            }
        } catch (IOException exception) {
            LOGGER.warn("Could not save AFK Timer config", exception);
        }
    }

    private static void broadcast(MinecraftServer server, Text message) {
        server.getPlayerManager().broadcast(message, false);
    }

    private static String formatTicks(long ticks) {
        return formatSeconds(Math.max(0L, ticks / 20L));
    }

    private static String formatSeconds(long totalSeconds) {
        long hours = totalSeconds / 3600L;
        long minutes = (totalSeconds % 3600L) / 60L;
        long seconds = totalSeconds % 60L;

        if (hours > 0) {
            return String.format("%d:%02d:%02d", hours, minutes, seconds);
        }
        return String.format("%d:%02d", minutes, seconds);
    }

    private static final class PlayerAfkState {
        private Snapshot lastSnapshot;
        private long lastActiveTick;
        private boolean afk;
        private long afkStartedTick = -1L;

        private PlayerAfkState(Snapshot lastSnapshot, long lastActiveTick) {
            this.lastSnapshot = lastSnapshot;
            this.lastActiveTick = lastActiveTick;
        }
    }

    private record Snapshot(double x, double y, double z, float yaw, float pitch) {
        private static Snapshot of(ServerPlayerEntity player) {
            Vec3d pos = player.getPos();
            return new Snapshot(pos.x, pos.y, pos.z, player.getYaw(), player.getPitch());
        }

        private boolean isDifferentFrom(Snapshot other, double movementEpsilon, float rotationEpsilonDegrees) {
            double dx = x - other.x;
            double dy = y - other.y;
            double dz = z - other.z;
            double distanceSquared = dx * dx + dy * dy + dz * dz;
            double movementLimit = movementEpsilon * movementEpsilon;

            return distanceSquared > movementLimit
                    || angleDifference(yaw, other.yaw) > rotationEpsilonDegrees
                    || Math.abs(pitch - other.pitch) > rotationEpsilonDegrees;
        }

        private static float angleDifference(float first, float second) {
            float diff = Math.abs(first - second) % 360.0F;
            return diff > 180.0F ? 360.0F - diff : diff;
        }
    }
}
