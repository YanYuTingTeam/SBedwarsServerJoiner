package cn.mcyyt.sbedwarsserverjoiner;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.screamingsandals.bedwars.api.BedwarsAPI;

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
public class JoinListener implements Listener {

    /** 刚进服管理员防误踢保护窗口(毫秒), 防止极端情况下 BungeeUtils 延迟踢出. */
    private static final Map<UUID, Long> PROTECT_KICK_UNTIL = new ConcurrentHashMap<>();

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

    public static void clear() {
        PROTECT_KICK_UNTIL.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onPlayerJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!isAdmin(player)) {
            return;
        }
        if (Config.blockAutoJoin) {
            cancelBedwarsAutoJoinTask(player);
            PROTECT_KICK_UNTIL.put(player.getUniqueId(), System.currentTimeMillis() + 3000L);
        }
        Bukkit.getScheduler().runTaskLater(Main.getInstance(), () -> {
            if (!player.isOnline()) {
                return;
            }
            sendToLobbyAndShowMenu(player);
        }, Config.delayTicks);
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

    @EventHandler
    public void onPlayerQuit(PlayerQuitEvent event) {
        PROTECT_KICK_UNTIL.remove(event.getPlayer().getUniqueId());
    }

    /**
     * 查找并取消 ScreamingBedWars 的 PlayerListener.onPlayerJoin 为该玩家排队的 1 tick 自动加入任务.
     * 这样可以彻底阻止它调用 game.joinToGame(player) 以及后续的 BungeeUtils 跨服传送/踢出.
     */
    private static void cancelBedwarsAutoJoinTask(Player player) {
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
            if (!className.startsWith("org.screamingsandals.bedwars.listener.PlayerListener$")) {
                continue;
            }
            if (referencesPlayer(runnable, targetId)) {
                task.cancel();
            }
        }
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
