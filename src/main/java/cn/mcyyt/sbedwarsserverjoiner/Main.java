package cn.mcyyt.sbedwarsserverjoiner;

import org.bukkit.Bukkit;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * SBedwarsServerJoiner:
 * 管理员通过 /server 进入 ScreamingBedwars 子服时, 传送到配置的 Lobby 世界并切换旁观者模式,
 * 在左下角聊天栏按状态分行展示所有房间(可悬停查看人数与状态、点击加入或观战).
 *
 * @author NanChi765
 */
public class Main extends JavaPlugin {

    private static Main instance;

    public static Main getInstance() {
        return instance;
    }

    @Override
    public void onEnable() {
        instance = this;
        if (Bukkit.getPluginManager().getPlugin("BedWars") == null) {
            getLogger().severe("未找到 ScreamingBedwars (插件名 BedWars), 禁用插件");
            Bukkit.getPluginManager().disablePlugin(this);
            return;
        }

        Config.load();
        JoinListener joinListener = new JoinListener();
        Bukkit.getPluginManager().registerEvents(joinListener, this);
        Bukkit.getMessenger().registerIncomingPluginChannel(this, "BungeeCord", joinListener);

        if (getCommand("sbwjoin") != null) {
            JoinCommand executor = new JoinCommand();
            getCommand("sbwjoin").setExecutor(executor);
            getCommand("sbwjoin").setTabCompleter(executor);
        }

        getLogger().info("SBedwarsServerJoiner v" + getDescription().getVersion() + " 已加载 | 作者: NanChi765");
    }

    @Override
    public void onDisable() {
        Bukkit.getMessenger().unregisterIncomingPluginChannel(this, "BungeeCord");
        JoinListener.clear();
        getLogger().info("SBedwarsServerJoiner 已卸载");
    }
}
