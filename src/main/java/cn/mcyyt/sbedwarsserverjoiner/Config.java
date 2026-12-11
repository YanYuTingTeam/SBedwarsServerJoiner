package cn.mcyyt.sbedwarsserverjoiner;

import org.bukkit.Bukkit;
import org.bukkit.ChatColor;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;

import java.util.Arrays;
import java.util.List;

/**
 * 配置管理.
 */
public final class Config {

    public static String adminPermission = "sbedwarsserverjoiner.admin";

    public static String lobbyWorld = "Lobby";
    public static boolean useCustomLocation = false;
    public static double lobbyX = 0.5D;
    public static double lobbyY = 101.0D;
    public static double lobbyZ = 0.5D;
    public static float lobbyYaw = 0.0F;
    public static float lobbyPitch = 0.0F;
    public static boolean spectatorMode = true;
    public static long delayTicks = 3L;
    public static boolean blockAutoJoin = true;

    public static String joinMessageMode = "none";
    public static String quitMessageMode = "none";

    public static String menuHeader = "&6请选择你要加入的游戏:";
    public static String quickJoinText = "&c[快速加入]";
    public static List<String> quickJoinHover = Arrays.asList("&c点击快速加入", "&7自动加入人数最多的等待中房间");
    public static boolean hideEmptyRows = true;

    public static String labelRunning = "&a运行中: ";
    public static String labelWaiting = "&6等待中: ";
    public static String labelIdle = "&b空闲中: ";
    public static String labelStopped = "&c已停止: ";

    public static String colorRunning = "&a";
    public static String colorWaiting = "&6";
    public static String colorIdle = "&b";
    public static String colorStopped = "&c";

    public static List<String> hoverNormal = Arrays.asList(
            "&c点击加入 &f{game}", "&7玩家: &f{players}/{maxplayers}", "&7状态: &f{status}");
    public static List<String> hoverRunning = Arrays.asList(
            "&c点击观战 &f{game}", "&7玩家: &f{players}/{maxplayers}", "&7状态: &f{status}");
    public static List<String> hoverStopped = Arrays.asList(
            "&c无法加入 &f{game}", "&7玩家: &f{players}/{maxplayers}", "&7状态: &f{status}");

    public static String prefix = "&b&lSBJ &f>> ";

    private Config() {
    }

    public static void load() {
        Main plugin = Main.getInstance();
        plugin.saveDefaultConfig();
        plugin.reloadConfig();
        FileConfiguration cfg = plugin.getConfig();

        adminPermission = cfg.getString("admin-permission", "sbedwarsserverjoiner.admin");

        lobbyWorld = cfg.getString("lobby.world", "Lobby");
        useCustomLocation = cfg.getBoolean("lobby.use-custom-location", false);
        lobbyX = cfg.getDouble("lobby.x", 0.5D);
        lobbyY = cfg.getDouble("lobby.y", 101.0D);
        lobbyZ = cfg.getDouble("lobby.z", 0.5D);
        lobbyYaw = (float) cfg.getDouble("lobby.yaw", 0.0D);
        lobbyPitch = (float) cfg.getDouble("lobby.pitch", 0.0D);
        spectatorMode = cfg.getBoolean("lobby.spectator-mode", true);
        delayTicks = Math.max(1L, cfg.getLong("lobby.delay-ticks", 3L));
        blockAutoJoin = cfg.getBoolean("lobby.block-auto-join", true);

        joinMessageMode = cfg.getString("join-quit-message.join", "none").trim().toLowerCase();
        quitMessageMode = cfg.getString("join-quit-message.quit", "none").trim().toLowerCase();

        menuHeader = cfg.getString("menu.header", "&6请选择你要加入的游戏:");
        quickJoinText = cfg.getString("menu.quick-join", "&c[快速加入]");
        quickJoinHover = cfg.isList("menu.quick-join-hover")
                ? cfg.getStringList("menu.quick-join-hover")
                : Arrays.asList("&c点击快速加入", "&7自动加入人数最多的等待中房间");
        hideEmptyRows = cfg.getBoolean("menu.hide-empty-rows", true);

        labelRunning = cfg.getString("menu.labels.running", "&a运行中: ");
        labelWaiting = cfg.getString("menu.labels.waiting", "&6等待中: ");
        labelIdle = cfg.getString("menu.labels.idle", "&b空闲中: ");
        labelStopped = cfg.getString("menu.labels.stopped", "&c已停止: ");

        colorRunning = cfg.getString("menu.colors.running", "&a");
        colorWaiting = cfg.getString("menu.colors.waiting", "&6");
        colorIdle = cfg.getString("menu.colors.idle", "&b");
        colorStopped = cfg.getString("menu.colors.stopped", "&c");

        if (cfg.isList("menu.hover.normal")) {
            hoverNormal = cfg.getStringList("menu.hover.normal");
        }
        if (cfg.isList("menu.hover.running")) {
            hoverRunning = cfg.getStringList("menu.hover.running");
        }
        if (cfg.isList("menu.hover.stopped")) {
            hoverStopped = cfg.getStringList("menu.hover.stopped");
        }

        prefix = cfg.getString("messages.prefix", "&b&lSBJ &f>> ");
    }

    public static String color(String text) {
        return text == null ? "" : ChatColor.translateAlternateColorCodes('&', text);
    }

    public static String message(String key, String fallback) {
        Main plugin = Main.getInstance();
        String raw = plugin == null ? fallback : plugin.getConfig().getString("messages." + key, fallback);
        return color(prefix + (raw == null ? fallback : raw));
    }

    public static Location resolveLobbyLocation() {
        World world = Bukkit.getWorld(lobbyWorld);
        if (world == null) {
            return null;
        }
        if (useCustomLocation) {
            return new Location(world, lobbyX, lobbyY, lobbyZ, lobbyYaw, lobbyPitch);
        }
        return world.getSpawnLocation();
    }
}
