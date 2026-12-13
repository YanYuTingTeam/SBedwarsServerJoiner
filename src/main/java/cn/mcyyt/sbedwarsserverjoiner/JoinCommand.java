package cn.mcyyt.sbedwarsserverjoiner;

import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.screamingsandals.bedwars.api.BedwarsAPI;
import org.screamingsandals.bedwars.api.InGameConfigBooleanConstants;
import org.screamingsandals.bedwars.api.RunningTeam;
import org.screamingsandals.bedwars.api.game.Game;
import org.screamingsandals.bedwars.api.game.GameStatus;

import java.lang.reflect.Method;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * /sbwjoin [quick|join <地图>|lobby|reload]
 */
public class JoinCommand implements CommandExecutor, TabCompleter {

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equalsIgnoreCase("reload")) {
            if (!sender.isOp() && !sender.hasPermission(Config.adminPermission)) {
                sender.sendMessage(Config.message("no-permission", "&c你没有权限使用这个命令"));
                return true;
            }
            Config.load();
            sender.sendMessage(Config.message("reloaded", "&a配置已重新加载"));
            return true;
        }

        if (!(sender instanceof Player)) {
            sender.sendMessage(Config.color(Config.prefix + "&c该命令只能由玩家执行"));
            return true;
        }
        Player player = (Player) sender;
        if (!JoinListener.isAdmin(player)) {
            player.sendMessage(Config.message("no-permission", "&c你没有权限使用这个命令"));
            return true;
        }

        if (args.length == 0 || args[0].equalsIgnoreCase("list")) {
            ChatMenu.send(player);
            return true;
        }

        String sub = args[0].toLowerCase(Locale.ROOT);
        if (sub.equals("lobby")) {
            leaveCurrentGameQuietly(player);
            JoinListener.sendToLobbyAndShowMenu(player);
            player.sendMessage(Config.message("teleported-lobby", "&a已返回大厅世界 &f{world}")
                    .replace("{world}", Config.lobbyWorld));
            return true;
        }

        if (sub.equals("quick")) {
            Game best = findBestQuickJoinGame();
            if (best == null) {
                player.sendMessage(Config.message("no-quick-game", "&c当前没有可快速加入的等待中房间"));
                return true;
            }
            joinOrSpectate(player, best);
            return true;
        }

        if (sub.equals("join") && args.length >= 2) {
            StringBuilder nameBuilder = new StringBuilder();
            for (int i = 1; i < args.length; i++) {
                if (i > 1) {
                    nameBuilder.append(' ');
                }
                nameBuilder.append(args[i]);
            }
            String gameName = nameBuilder.toString();
            Game target = findGame(gameName);
            if (target == null) {
                player.sendMessage(Config.message("game-not-found", "&c找不到房间: &f{game}")
                        .replace("{game}", gameName));
                return true;
            }
            joinOrSpectate(player, target);
            return true;
        }

        ChatMenu.send(player);
        return true;
    }

    private void joinOrSpectate(Player player, Game game) {
        JoinListener.allowManualJoin(player.getUniqueId());
        GameStatus status = game.getStatus();

        if (status == GameStatus.WAITING) {
            Game current = getCurrentGame(player);
            if (current != null && current.getName().equalsIgnoreCase(game.getName())) {
                player.sendMessage(Config.message("already-in-game", "&e你已经在房间 &f{game} &e中了")
                        .replace("{game}", game.getName()));
                return;
            }
            // 不先调用 leaveFromGame(player), 直接调用 game.joinToGame(player) 让 SBW 内部 atomic 切房,
            // 避免 leaveFromGame -> changeGame(null) -> BungeeUtils.movePlayerToBungeeServer 踢人!
            player.setGameMode(GameMode.SURVIVAL);
            player.sendMessage(Config.message("joining", "&a正在加入房间 &f{game}...")
                    .replace("{game}", game.getName()));
            game.joinToGame(player);
            return;
        }

        if (status == GameStatus.RUNNING) {
            Game current = getCurrentGame(player);
            if (current != null && current.getName().equalsIgnoreCase(game.getName())) {
                player.sendMessage(Config.message("already-in-game", "&e你已经在房间 &f{game} &e中了")
                        .replace("{game}", game.getName()));
                return;
            }
            // 通过 SBW 原生观战接口加入(即使全局 allow-spectator-join 为 false，也临时在内存中放行管理员本次加入并立即还原),
            // 这样管理员会正式进入 game.getPlayers()，Tab 列表、玩家可见性、计分板与观战功能全部正常!
            boolean joinedViaApi = false;
            InGameConfigBooleanConstants previousSpectatorJoin = null;
            boolean temporarilyOverridden = false;
            try {
                if (!game.getOriginalOrInheritedSpectatorJoin()) {
                    previousSpectatorJoin = game.getSpectatorJoin();
                    if (setSpectatorJoin(game, InGameConfigBooleanConstants.TRUE)) {
                        temporarilyOverridden = true;
                    }
                }
                if (game.getOriginalOrInheritedSpectatorJoin()) {
                    game.joinToGame(player);
                    joinedViaApi = true;
                }
            } catch (Throwable ignored) {
            } finally {
                if (temporarilyOverridden && previousSpectatorJoin != null) {
                    setSpectatorJoin(game, previousSpectatorJoin);
                }
            }
            if (!joinedViaApi) {
                leaveCurrentGameQuietly(player);
                Location spec = resolveSpectateLocation(game);
                player.setGameMode(GameMode.SPECTATOR);
                if (spec != null && spec.getWorld() != null) {
                    player.teleport(spec);
                }
            }
            player.sendMessage(Config.message("spectating", "&a已以观战者身份进入房间 &f{game}")
                    .replace("{game}", game.getName()));
            return;
        }

        player.sendMessage(Config.message("game-stopped", "&c房间 &f{game} &c当前已停止或正在重置中, 无法加入")
                .replace("{game}", game.getName()));
    }

    private static boolean setSpectatorJoin(Game game, InGameConfigBooleanConstants value) {
        if (game == null || value == null) {
            return false;
        }
        try {
            Method m = game.getClass().getMethod("setSpectatorJoin", InGameConfigBooleanConstants.class);
            m.invoke(game, value);
            return true;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private Location resolveSpectateLocation(Game game) {
        Location spec = game.getSpectatorSpawn();
        if (spec != null && spec.getWorld() != null) {
            return spec;
        }
        try {
            for (RunningTeam team : game.getRunningTeams()) {
                if (team != null && team.getTeamSpawn() != null) {
                    return team.getTeamSpawn();
                }
            }
        } catch (Throwable ignored) {
        }
        if (game.getGameWorld() != null) {
            return game.getGameWorld().getSpawnLocation();
        }
        return null;
    }

    private Game getCurrentGame(Player player) {
        try {
            return BedwarsAPI.getInstance().getGameOfPlayer(player);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void leaveCurrentGameQuietly(Player player) {
        try {
            Game current = BedwarsAPI.getInstance().getGameOfPlayer(player);
            if (current != null) {
                JoinListener.protectFromBungeeKick(player.getUniqueId());
                current.leaveFromGame(player);
                // 立即取消 leaveFromGame 在 Bungee 模式下排队的跨服传送/踢出任务(BungeeUtils$1)与重连任务(GamePlayer$1)
                JoinListener.cancelBedwarsTasksForPlayer(
                        player,
                        "org.screamingsandals.bedwars.utils.BungeeUtils$",
                        "org.screamingsandals.bedwars.game.GamePlayer$"
                );
            }
        } catch (Throwable ignored) {
        }
    }

    public static boolean quickJoinForMatch(Player player) {
        if (player == null || !player.isOnline()) {
            return false;
        }
        Game best = findBestQuickJoinGameStatic();
        if (best == null) {
            return false;
        }
        JoinListener.allowManualJoin(player.getUniqueId());
        player.setGameMode(GameMode.SURVIVAL);
        best.joinToGame(player);
        return true;
    }

    private Game findBestQuickJoinGame() {
        return findBestQuickJoinGameStatic();
    }

    private static Game findBestQuickJoinGameStatic() {
        List<Game> tied = new ArrayList<>();
        int bestPlayers = -1;
        try {
            for (Game game : BedwarsAPI.getInstance().getGames()) {
                if (game == null || game.getStatus() != GameStatus.WAITING) {
                    continue;
                }
                int players = game.countConnectedPlayers();
                if (players >= game.getMaxPlayers()) {
                    continue;
                }
                if (players > bestPlayers) {
                    bestPlayers = players;
                    tied.clear();
                    tied.add(game);
                } else if (players == bestPlayers) {
                    tied.add(game);
                }
            }
        } catch (Throwable ignored) {
        }
        if (tied.isEmpty()) {
            return null;
        }
        if (tied.size() == 1) {
            return tied.get(0);
        }
        return tied.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(tied.size()));
    }

    private Game findGame(String name) {
        try {
            Game exact = BedwarsAPI.getInstance().getGameByName(name);
            if (exact != null) {
                return exact;
            }
            for (Game game : BedwarsAPI.getInstance().getGames()) {
                if (game != null && game.getName().equalsIgnoreCase(name)) {
                    return game;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    @Override
    public List<String> onTabComplete(CommandSender sender, Command command, String alias, String[] args) {
        if (!sender.isOp() && !sender.hasPermission(Config.adminPermission)) {
            return Collections.emptyList();
        }
        if (args.length == 1) {
            List<String> subs = Arrays.asList("quick", "join", "lobby", "list", "reload");
            List<String> res = new ArrayList<>();
            String prefix = args[0].toLowerCase(Locale.ROOT);
            for (String s : subs) {
                if (s.startsWith(prefix)) {
                    res.add(s);
                }
            }
            return res;
        }
        if (args.length == 2 && args[0].equalsIgnoreCase("join")) {
            List<String> res = new ArrayList<>();
            String prefix = args[1].toLowerCase(Locale.ROOT);
            try {
                for (Game game : BedwarsAPI.getInstance().getGames()) {
                    if (game != null && game.getName().toLowerCase(Locale.ROOT).startsWith(prefix)) {
                        res.add(game.getName());
                    }
                }
            } catch (Throwable ignored) {
            }
            return res;
        }
        return Collections.emptyList();
    }
}
