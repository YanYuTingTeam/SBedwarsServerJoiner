package cn.mcyyt.sbedwarsserverjoiner;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.screamingsandals.bedwars.api.BedwarsAPI;
import org.screamingsandals.bedwars.api.game.Game;
import org.screamingsandals.bedwars.api.game.GameStatus;

import java.lang.reflect.Array;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * 构建并发送左下角可点击/可悬停的房间列表(按状态分行):
 * - 运行中(绿色)
 * - 等待中/倒计时已启动(橙色)
 * - 空闲状态/倒计时未启用(青蓝色)
 * - 已停止/禁用/重建中(红色)
 *
 * 使用标准 Minecraft Raw JSON 文本组件 + 反射调用 Spigot ComponentSerializer 发送，
 * 兼容 1.12.2 Spigot/Paper 且不额外依赖 bungeecord-chat 编译库。
 */
public final class ChatMenu {

    public enum RoomState {
        RUNNING,
        WAITING,
        IDLE,
        STOPPED
    }

    private static boolean reflectionInitialized = false;
    private static Method parseMethod;
    private static Method sendComponentsMethod;

    private ChatMenu() {
    }

    public static RoomState classify(Game game) {
        if (game == null) {
            return RoomState.STOPPED;
        }
        GameStatus status = game.getStatus();
        if (status == GameStatus.RUNNING) {
            return RoomState.RUNNING;
        }
        if (status == GameStatus.WAITING) {
            // 达到最少人数(倒计时已启动)算等待中(橙色), 否则算空闲/倒计时未启用(青蓝色)
            int players = game.countConnectedPlayers();
            int minPlayers = Math.max(1, game.getMinPlayers());
            if (players >= minPlayers) {
                return RoomState.WAITING;
            }
            return RoomState.IDLE;
        }
        return RoomState.STOPPED;
    }

    public static void send(Player player) {
        if (player == null || !player.isOnline()) {
            return;
        }
        List<Game> running = new ArrayList<>();
        List<Game> waiting = new ArrayList<>();
        List<Game> idle = new ArrayList<>();
        List<Game> stopped = new ArrayList<>();

        try {
            List<Game> all = new ArrayList<>(BedwarsAPI.getInstance().getGames());
            all.sort(Comparator.comparing(Game::getName, String.CASE_INSENSITIVE_ORDER));
            for (Game game : all) {
                switch (classify(game)) {
                    case RUNNING:
                        running.add(game);
                        break;
                    case WAITING:
                        waiting.add(game);
                        break;
                    case IDLE:
                        idle.add(game);
                        break;
                    default:
                        stopped.add(game);
                        break;
                }
            }
        } catch (Throwable ignored) {
        }

        // 标题行 + [快速加入]
        List<String> headerParts = new ArrayList<>();
        headerParts.add(buildPlainJson(Config.color(Config.menuHeader + " ")));
        headerParts.add(buildInteractiveJson(
                Config.color(Config.quickJoinText),
                joinHoverLines(Config.quickJoinHover),
                "/sbwjoin quick"
        ));
        sendRawJson(player, wrapExtra(headerParts));

        // 按状态分行显示
        sendCategoryRow(player, Config.labelRunning, Config.colorRunning, running, RoomState.RUNNING);
        sendCategoryRow(player, Config.labelWaiting, Config.colorWaiting, waiting, RoomState.WAITING);
        sendCategoryRow(player, Config.labelIdle, Config.colorIdle, idle, RoomState.IDLE);
        sendCategoryRow(player, Config.labelStopped, Config.colorStopped, stopped, RoomState.STOPPED);
    }

    private static void sendCategoryRow(Player player, String label, String colorCode,
                                        List<Game> games, RoomState state) {
        if (games.isEmpty() && Config.hideEmptyRows) {
            return;
        }
        List<String> parts = new ArrayList<>();
        parts.add(buildPlainJson(Config.color(label)));
        if (games.isEmpty()) {
            parts.add(buildPlainJson(Config.color("&7无")));
            sendRawJson(player, wrapExtra(parts));
            return;
        }
        for (int i = 0; i < games.size(); i++) {
            Game game = games.get(i);
            if (i > 0) {
                parts.add(buildPlainJson(" "));
            }
            parts.add(buildGameButtonJson(game, colorCode, state));
        }
        sendRawJson(player, wrapExtra(parts));
    }

    private static String buildGameButtonJson(Game game, String colorCode, RoomState state) {
        String name = game.getName();
        String text = Config.color(colorCode + "[" + name + "]");

        List<String> template;
        if (state == RoomState.RUNNING) {
            template = Config.hoverRunning;
        } else if (state == RoomState.STOPPED) {
            template = Config.hoverStopped;
        } else {
            template = Config.hoverNormal;
        }

        String players = String.valueOf(game.countConnectedPlayers());
        String maxPlayers = String.valueOf(game.getMaxPlayers());
        String statusText = game.getStatus() == null ? "UNKNOWN" : game.getStatus().name();

        List<String> resolvedHover = new ArrayList<>(template.size());
        for (String line : template) {
            resolvedHover.add(line
                    .replace("{game}", name)
                    .replace("{players}", players)
                    .replace("{maxplayers}", maxPlayers)
                    .replace("{status}", statusText));
        }

        String hoverText = joinHoverLines(resolvedHover);
        String clickCmd = (state != RoomState.STOPPED) ? ("/sbwjoin join " + name) : null;
        return buildInteractiveJson(text, hoverText, clickCmd);
    }

    private static String joinHoverLines(List<String> lines) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) {
                sb.append('\n');
            }
            sb.append(Config.color(lines.get(i)));
        }
        return sb.toString();
    }

    private static String wrapExtra(List<String> parts) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"text\":\"\",\"extra\":[");
        for (int i = 0; i < parts.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(parts.get(i));
        }
        sb.append("]}");
        return sb.toString();
    }

    private static String buildPlainJson(String text) {
        return "{\"text\":" + quoteJson(text) + "}";
    }

    private static String buildInteractiveJson(String text, String hoverText, String clickCommand) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"text\":").append(quoteJson(text));
        if (hoverText != null && !hoverText.isEmpty()) {
            sb.append(",\"hoverEvent\":{\"action\":\"show_text\",\"value\":{\"text\":")
                    .append(quoteJson(hoverText))
                    .append("}}");
        }
        if (clickCommand != null && !clickCommand.isEmpty()) {
            sb.append(",\"clickEvent\":{\"action\":\"run_command\",\"value\":")
                    .append(quoteJson(clickCommand))
                    .append("}");
        }
        sb.append('}');
        return sb.toString();
    }

    private static String quoteJson(String input) {
        if (input == null) {
            return "\"\"";
        }
        StringBuilder sb = new StringBuilder(input.length() + 2);
        sb.append('"');
        for (int i = 0; i < input.length(); i++) {
            char c = input.charAt(i);
            switch (c) {
                case '"':
                    sb.append("\\\"");
                    break;
                case '\\':
                    sb.append("\\\\");
                    break;
                case '\n':
                    sb.append("\\n");
                    break;
                case '\r':
                    sb.append("\\r");
                    break;
                case '\t':
                    sb.append("\\t");
                    break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                    break;
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private static void sendRawJson(Player player, String json) {
        initReflection();
        if (parseMethod != null && sendComponentsMethod != null) {
            try {
                Object components = parseMethod.invoke(null, json);
                sendComponentsMethod.invoke(player.spigot(), components);
                return;
            } catch (Throwable ignored) {
            }
        }
        // 回退使用 minecraft:tellraw
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), "minecraft:tellraw " + player.getName() + " " + json);
    }

    private static void initReflection() {
        if (reflectionInitialized) {
            return;
        }
        reflectionInitialized = true;
        try {
            Class<?> serializerClass = Class.forName("net.md_5.bungee.chat.ComponentSerializer");
            Class<?> baseComponentClass = Class.forName("net.md_5.bungee.api.chat.BaseComponent");
            Class<?> baseComponentArrayClass = Array.newInstance(baseComponentClass, 0).getClass();
            parseMethod = serializerClass.getMethod("parse", String.class);
            sendComponentsMethod = Player.Spigot.class.getMethod("sendMessage", baseComponentArrayClass);
        } catch (Throwable ignored) {
            parseMethod = null;
            sendComponentsMethod = null;
        }
    }
}
