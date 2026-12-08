# SBedwarsServerJoiner

Server Joiner Addon for ScreamingBedwars - Visit mc.mcyyt.cn for more info

- 作者：**NanChi765**
- 版本：**1.0.0**
- 适配：**ScreamingBedwars 0.2.42.x**（Java 8，Spigot/Paper 1.12.2）

## 功能

- 管理员通过 `/server` 进入子服时（拥有 `sbedwarsserverjoiner.admin` 权限或 OP）：
  - 拦截进服瞬间的自动分房，自动传送至配置的大厅世界（默认 `Lobby`）并切换为旁观者模式。
  - 左下角弹出带 `[快速加入]` 与所有房间的可点击聊天列表，并按房间状态自动分行配色：
    - **运行中（绿色 `&a`）**：点击以观战者身份进入该局
    - **等待中 / 倒计时已启动（橙色 `&6`）**：点击正常加入等待大厅
    - **空闲中 / 倒计时未启用（青蓝色 `&b`）**：点击正常加入等待大厅
    - **已停止 / 重建中（红色 `&c`）**：展示状态，不可加入
  - 鼠标悬停在每个房间上显示房间名、在线人数（`当前/最大`）及当前状态。

## 指令

| 指令 | 说明 | 权限 |
| --- | --- | --- |
| `/sbwjoin`（别名 `/sjoin` `/bwlist`） | 重新弹出房间选择列表 | `sbedwarsserverjoiner.admin` |
| `/sbwjoin quick` | 快速加入人数最多的等待中房间 | `sbedwarsserverjoiner.admin` |
| `/sbwjoin join <地图>` | 加入或观战指定房间 | `sbedwarsserverjoiner.admin` |
| `/sbwjoin lobby` | 返回配置的大厅世界并重新打开列表 | `sbedwarsserverjoiner.admin` |
| `/sbwjoin reload` | 重载配置 | `sbedwarsserverjoiner.admin` |

## 构建

依赖已置于 `lib/`，支持离线构建：

```bash
gradle clean build --offline --no-daemon
# 产物: build/libs/SBedwarsServerJoiner-1.0.0.jar
```
