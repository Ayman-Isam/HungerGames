package me.aymanisam.hungergames.commands;

import me.aymanisam.hungergames.HungerGames;
import me.aymanisam.hungergames.handlers.ArenaHandler;
import me.aymanisam.hungergames.handlers.LangHandler;
import org.bukkit.*;
import org.bukkit.block.Barrel;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.jetbrains.annotations.NotNull;
import org.joml.Vector2i;

import java.io.File;
import java.io.IOException;
import java.util.*;
import java.util.function.Consumer;
import java.util.stream.Collectors;

import static me.aymanisam.hungergames.HungerGames.hgWorldNames;

public class ArenaScanCommand implements CommandExecutor {
    private final HungerGames plugin;
    private final LangHandler langHandler;
    private final ArenaHandler arenaHandler;

    public ArenaScanCommand(HungerGames plugin, LangHandler langHandler) {
        this.plugin = plugin;
        this.langHandler = langHandler;
        this.arenaHandler = new ArenaHandler(plugin, langHandler);
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command, @NotNull String label, String[] args) {
        Player player = sender instanceof Player ? (Player) sender : null;

        if (player != null && !sender.hasPermission("hungergames.scanarena")) {
            sender.sendMessage(langHandler.getMessage((Player) sender, "no-permission"));
            return true;
        }

        FileConfiguration config;

        if (player == null) {
            if (args.length != 1) {
                sender.sendMessage(langHandler.getMessage(null, "no-world"));
                return true;
            }
            String worldName = args[0];
            if (!hgWorldNames.contains(worldName)) {
                sender.sendMessage(langHandler.getMessage(null, "teleport.invalid-world", args[0]));
                plugin.getLogger().info("Loaded maps:" + plugin.getServer().getWorlds().stream().map(World::getName).collect(Collectors.joining(", ")));
                return true;
            }
            config = arenaHandler.getArenaConfig(plugin.getServer().getWorld(worldName));
        } else {
            config = arenaHandler.getArenaConfig(player.getWorld());
        }

        if (!config.isSet("region.pos1.x") || !config.isSet("region.pos1.y") || !config.isSet("region.pos1.z") || !config.isSet("region.pos2.x") || !config.isSet("region.pos2.y") || !config.isSet("region.pos2.z")) {
            sender.sendMessage(langHandler.getMessage(player, "scanarena.region-undef"));
            return true;
        }

        World world;
        if (player == null) {
            world = plugin.getServer().getWorld(args[0]);
        } else {
            world = player.getWorld();
        }

        assert world != null;
        File worldFolder = new File(plugin.getDataFolder() + File.separator + world.getName());
        File chestLocationsFile = new File(worldFolder, "chest-locations.yml");

        sender.sendMessage(langHandler.getMessage(player, "scanarena.started-scan"));

        List<Vector2i> chunks = arenaHandler.getChunkCoordsToLoadOrUnload(world);
        new ContainerScanner(world, chunks)
            .onComplete((result) -> {
                FileConfiguration chestLocationsConfig = new YamlConfiguration();
                chestLocationsConfig.set("chest-locations", result.chestLocations().stream()
                    .map(Location::serialize).collect(Collectors.toList()));
                chestLocationsConfig.set("barrel-locations", result.barrelLocations().stream()
                    .map(Location::serialize).collect(Collectors.toList()));
                chestLocationsConfig.set("trapped-chests-locations", result.trappedChestLocations().stream()
                    .map(Location::serialize).collect(Collectors.toList()));

                try {
                    chestLocationsConfig.save(chestLocationsFile);
                    sender.sendMessage(langHandler.getMessage(player, "scanarena.saved-locations"));
                } catch (IOException e) {
                    sender.sendMessage(langHandler.getMessage(player, "scanarena.failed-locations"));
                }

                sender.sendMessage(langHandler.getMessage(player, "scanarena.found-chests", result.chestLocations().size()));
                sender.sendMessage(langHandler.getMessage(player, "scanarena.found-barrels", result.barrelLocations().size()));
                sender.sendMessage(langHandler.getMessage(player, "scanarena.found-trapped-chests", result.trappedChestLocations().size()));

                // Sets PVP to false to reduce pre-configuration of plugin
                world.setPVP(false);
            })
            .runTaskTimer(plugin, 0, 1);

        return true;
    }

    private static final class ContainerScanner extends BukkitRunnable {
        private final World world;
        private final Deque<Vector2i> chunks;
        private final Result result = new Result();
        private Consumer<Result> onComplete = (ignored) -> {};

        public ContainerScanner(World world, List<Vector2i> chunks) {
            this.world = world;
            this.chunks = new ArrayDeque<>(chunks);
        }

        @Override
        public void run() {
            for (int i = 0; i < 64; i++) {
                if (chunks.isEmpty()) {
                    cancel();
                    onComplete.accept(result);
                    return;
                }

                Vector2i chunkCoords = chunks.poll();
                Chunk chunk = world.getChunkAt(chunkCoords.x(), chunkCoords.y());
                if (!chunk.isLoaded()) {
                    chunk.load();
                }

                for (BlockState blockState : chunk.getTileEntities()) {
                    if (blockState instanceof Chest) {
                        Material type = blockState.getType();
                        if (type == Material.CHEST) {
                            result.addChestLocation(blockState.getLocation());
                        } else if (type == Material.TRAPPED_CHEST) {
                            result.addTrappedChestLocation(blockState.getLocation());
                        }
                    } else if (blockState instanceof Barrel) {
                        result.addBarrelLocation(blockState.getLocation());
                    }
                }
            }
        }

        public ContainerScanner onComplete(Consumer<Result> onComplete) {
            this.onComplete = onComplete;
            return this;
        }

        private static final class Result {
            private final List<Location> chestLocations = new ArrayList<>();
            private final List<Location> barrelLocations = new ArrayList<>();
            private final List<Location> trappedChestLocations = new ArrayList<>();

            public List<Location> chestLocations() {
                return chestLocations;
            }

            public void addChestLocation(Location location) {
                chestLocations.add(location);
            }

            public List<Location> barrelLocations() {
                return barrelLocations;
            }

            public void addBarrelLocation(Location location) {
                barrelLocations.add(location);
            }

            public List<Location> trappedChestLocations() {
                return trappedChestLocations;
            }

            public void addTrappedChestLocation(Location location) {
                trappedChestLocations.add(location);
            }
        }
    }
}
