package cn.mcyyt.sbedwarsserverjoiner;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerLoginEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.PluginMessageListener;
import org.bukkit.scheduler.BukkitTask;
import org.screamingsandals.bedwars.api.BedwarsAPI;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.lang.reflect.Field;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 管理员通过 /server 进入本子服时:
 * 1) 在 PlayerJoinEvent(MONITOR) 直接取消 ScreamingBedWars 刚排队的 1 tick 自动分房任务(PlayerListener$3),
 *    避免触发 BedwarsPlayerJoinEvent 取消后的 changeGame(null) -> BungeeUtils.movePlayerToBungeeServer() 踢人问题
 * 2) 传送到配置的大厅世界(默认 Lobby), 切换旁观者模式
 * 3) 在左下角发送按状态分行的可点击房间列表
 */
public class JoinListener implements Listener, PluginMessageListener {

    private static final String SUBCHANNEL_MATCH = "SBWJoinerMatch";
    private static final String MATCH_HANDLER_META = "matchhandler.bedwars.game";

    /** 刚进服管理员防误踢保护窗口(毫秒), 防止极端情况下 BungeeUtils 延迟踢出. */
    private static final Map<UUID, Long> PROTECT_KICK_UNTIL = new ConcurrentHashMap<>();
    /** 通过 AerJoiner / MatchHandler 匹配过来的玩家白名单(到期时间戳), 不按 /server 拦截进 Lobby. */
    private static final Map<UUID, Long> MATCH_ARRIVAL_UNTIL = new ConcurrentHashMap<>();
    /** 等待传送进 Lobby 的延迟任务, 若空服时 Bungee Forward 稍晚 1~2 tick 到达则立即取消并自动进房. */
    private static final Map<UUID, BukkitTask> PENDING_LOBBY_TASKS = new ConcurrentHashMap<>();
    /** 刚被本插件送进 Lobby 的时间戳(毫秒), 兜底处理极少数 Forward 晚于 delayTicks 到达的情况. */
    private static final Map<UUID, Long> SENT_TO_LOBBY_AT = new ConcurrentHashMap<>();

    public static boolean isAdmin(Player player) {
        if (player == null) {
            return false;
        }
        return player.isOp() || player.hasPermission(Config.adminPermission);
    }

    public static void allowManualJoin(UUID playerId) {
        if (playerId != null) {
            PROTECT_KICK_UNTIL.remove(playerId);
        }
    }

    public static void protectFromBungeeKick(UUID playerId) {
        if (playerId != null) {
            PROTECT_KICK_UNTIL.put(playerId, System.currentTimeMillis() + 3000L);
        }
    }

    public static void clear() {
        PROTECT_KICK_UNTIL.clear();
        MATCH_ARRIVAL_UNTIL.clear();
        for (BukkitTask task : PENDING_LOBBY_TASKS.values()) {
            if (task != null) {
                task.cancel();
            }
        }
        PENDING_LOBBY_TASKS.clear();
        SENT_TO_LOBBY_AT.clear();
    }

    private static boolean consumeMatchArrival(UUID playerId) {
        if (playerId == null) {
            return false;
        }
        Long until = MATCH_ARRIVAL_UNTIL.remove(playerId);
        return until != null && System.currentTimeMillis() <= until;
    }

    @Override
    public void onPluginMessageReceived(String channel, Player sender, byte[] message) {
        if (!"BungeeCord".equals(channel) || message == null || message.length == 0) {
            return;
        }
        try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(message))) {
            String subChannel = in.readUTF();
            if (!SUBCHANNEL_MATCH.equals(subChannel)) {
                return;
            }
            int len = in.readShort();
            if (len <= 0 || len > 1024) {
                return;
            }
            byte[] payload = new byte[len];
            in.readFully(payload);
            try (DataInputStream pin = new DataInputStream(new ByteArrayInputStream(payload))) {
                UUID uuid = UUID.fromString(pin.readUTF());
                MATCH_ARRIVAL_UNTIL.put(uuid, System.currentTimeMillis() + 15000L);

                // 空服兜底: 如果玩家刚进服时 Forward 排队晚到 1~2 tick, 立即取消 Lobby 传送并让其正常快速加入房间
                Player online = Bukkit.getPlayer(uuid);
                if (online != null && online.isOnline()) {
                    BukkitTask pending = PENDING_LOBBY_TASKS.remove(uuid);
                    Long sentAt = SENT_TO_LOBBY_AT.remove(uuid);
                    boolean recentlyIntercepted = pending != null
                            || (sentAt != null && System.currentTimeMillis() - sentAt <= 3000L);
                    if (pending != null) {
                        pending.cancel();
                    }
                    if (recentlyIntercepted) {
                        MATCH_ARRIVAL_UNTIL.remove(uuid);
                        try {
                            if (!BedwarsAPI.getInstance().isPlayerPlayingAnyGame(online)) {
                                JoinCommand.quickJoinForMatch(online);
                            }
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerLogin(PlayerLoginEvent event) {
        if (event.getResult() != PlayerLoginEvent.Result.ALLOWED) {
            return;
        }
        Player player = event.getPlayer();
        if (player != null && player.hasMetadata(MATCH_HANDLER_META)) {
            MATCH_ARRIVAL_UNTIL.put(player.getUniqueId(), System.currentTimeMillis() + 15000L);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerJoinMessage(PlayerJoinEvent event) {
        String mode = Config.joinMessageMode;
        if ("none".equals(mode) || "off".equals(mode) || "false".equals(mode)) {
            event.setJoinMessage(null);
        } else if ("same-world".equals(mode)) {
            String msg = event.getJoinMessage();
            event.setJoinMessage(null);
            if (msg != null && !msg.isEmpty()) {
                broadcastSameWorld(event.getPlayer(), msg, true);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!isAdmin(player)) {
            return;
        }
        // 通过 AerJoiner / MatchHandler 匹配进入的管理员不拦截，正常走 SBW 自动分房快速加入
        if (player.hasMetadata(MATCH_HANDLER_META) || consumeMatchArrival(player.getUniqueId())) {
            return;
        }
        if (Config.blockAutoJoin) {
            cancelBedwarsAutoJoinTask(player);
            PROTECT_KICK_UNTIL.put(player.getUniqueId(), System.currentTimeMillis() + 3000L);
        }
        UUID uuid = player.getUniqueId();
        BukkitTask old = PENDING_LOBBY_TASKS.remove(uuid);
        if (old != null) {
            old.cancel();
        }
        BukkitTask task = Bukkit.getScheduler().runTaskLater(Main.getInstance(), () -> {
            PENDING_LOBBY_TASKS.remove(uuid);
            if (!player.isOnline()) {
                return;
            }
            if (consumeMatchArrival(uuid)) {
                JoinCommand.quickJoinForMatch(player);
                return;
            }
            SENT_TO_LOBBY_AT.put(uuid, System.currentTimeMillis());
            sendToLobbyAndShowMenu(player);
        }, Config.delayTicks);
        PENDING_LOBBY_TASKS.put(uuid, task);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlayerKick(PlayerKickEvent event) {
        Player player = event.getPlayer();
        Long until = PROTECT_KICK_UNTIL.get(player.getUniqueId());
        if (until == null) {
            return;
        }
        if (System.currentTimeMillis() > until) {
            PROTECT_KICK_UNTIL.remove(player.getUniqueId());
            return;
        }
        String reason = event.getReason();
        if (reason != null && reason.contains("Bedwars can't properly transfer player through bungee network")) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPlayerQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        PROTECT_KICK_UNTIL.remove(uuid);
        SENT_TO_LOBBY_AT.remove(uuid);
        BukkitTask pending = PENDING_LOBBY_TASKS.remove(uuid);
        if (pending != null) {
            pending.cancel();
        }
        String mode = Config.quitMessageMode;
        if ("none".equals(mode) || "off".equals(mode) || "false".equals(mode)) {
            event.setQuitMessage(null);
        } else if ("same-world".equals(mode)) {
            String msg = event.getQuitMessage();
            event.setQuitMessage(null);
            if (msg != null && !msg.isEmpty()) {
                broadcastSameWorld(player, msg, false);
            }
        }
    }

    private static void broadcastSameWorld(Player source, String message, boolean includeSource) {
        if (source == null || source.getWorld() == null) {
            return;
        }
        World world = source.getWorld();
        for (Player target : world.getPlayers()) {
            if (!includeSource && target.getUniqueId().equals(source.getUniqueId())) {
                continue;
            }
            target.sendMessage(message);
        }
    }

    /**
     * 查找并取消 ScreamingBedWars 为该玩家排队的指定类前缀的延迟任务
     * (如 PlayerListener$3 自动分房、BungeeUtils$1 跨服传送/踢出、GamePlayer$1 自动重连).
     */
    public static void cancelBedwarsTasksForPlayer(Player player, String... classPrefixes) {
        if (player == null || classPrefixes == null || classPrefixes.length == 0) {
            return;
        }
        UUID targetId = player.getUniqueId();
        for (BukkitTask task : Bukkit.getScheduler().getPendingTasks()) {
            Plugin owner = task.getOwner();
            if (owner == null || !"BedWars".equalsIgnoreCase(owner.getName())) {
                continue;
            }
            Runnable runnable = extractRunnable(task);
            if (runnable == null) {
                continue;
            }
            String className = runnable.getClass().getName();
            boolean matched = false;
            for (String prefix : classPrefixes) {
                if (className.startsWith(prefix)) {
                    matched = true;
                    break;
                }
            }
            if (!matched) {
                continue;
            }
            if (referencesPlayer(runnable, targetId)) {
                task.cancel();
            }
        }
    }

    private static void cancelBedwarsAutoJoinTask(Player player) {
        cancelBedwarsTasksForPlayer(player, "org.screamingsandals.bedwars.listener.PlayerListener$");
    }

    private static Runnable extractRunnable(BukkitTask task) {
        Class<?> clazz = task.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                // 跳过 CraftTask.next 等链表指针字段(CraftTask 本身也实现了 Runnable)
                if (BukkitTask.class.isAssignableFrom(field.getType())) {
                    continue;
                }
                if (Runnable.class.isAssignableFrom(field.getType())) {
                    try {
                        field.setAccessible(true);
                        Object val = field.get(task);
                        if (val instanceof Runnable && !(val instanceof BukkitTask)) {
                            return (Runnable) val;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            clazz = clazz.getSuperclass();
        }
        return null;
    }

    private static boolean referencesPlayer(Object runnable, UUID targetId) {
        Class<?> clazz = runnable.getClass();
        while (clazz != null && clazz != Object.class) {
            for (Field field : clazz.getDeclaredFields()) {
                if (Player.class.isAssignableFrom(field.getType())) {
                    try {
                        field.setAccessible(true);
                        Object val = field.get(runnable);
                        if (val instanceof Player && targetId.equals(((Player) val).getUniqueId())) {
                            return true;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            clazz = clazz.getSuperclass();
        }
        return false;
    }

    public static void sendToLobbyAndShowMenu(Player player) {
        Location lobby = Config.resolveLobbyLocation();
        if (lobby != null && lobby.getWorld() != null) {
            player.teleport(lobby);
        } else {
            player.sendMessage(Config.message("lobby-not-found", "&c找不到配置的大厅世界: &f{world}")
                    .replace("{world}", Config.lobbyWorld));
        }
        if (Config.spectatorMode) {
            player.setGameMode(GameMode.SPECTATOR);
            // 跨世界传送进 Lobby 时 Multiverse-Core 或 force-gamemode 可能在随后 1-2 tick 把模式重置回生存，补设一次旁观模式
            Bukkit.getScheduler().runTaskLater(Main.getInstance(), () -> {
                if (!player.isOnline()) {
                    return;
                }
                if (!PROTECT_KICK_UNTIL.containsKey(player.getUniqueId())) {
                    return;
                }
                try {
                    if (BedwarsAPI.getInstance().isPlayerPlayingAnyGame(player)) {
                        return;
                    }
                } catch (Throwable ignored) {
                }
                if (player.getGameMode() == GameMode.SURVIVAL) {
                    player.setGameMode(GameMode.SPECTATOR);
                }
            }, 3L);
        }
        ChatMenu.send(player);
    }
}
