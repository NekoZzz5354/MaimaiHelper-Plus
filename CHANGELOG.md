# 更新日志

MaimaiHelper 社区修改版，原始程序版权归原作者，本修改版遵循 **GPL-3.0**。

2.3.3 起更新日志**按平台拆开**，一个平台一份，不再混写在一个文件里：

| 平台 | 文件 | 当前版本 | 产物 |
| --- | --- | --- | --- |
| 安卓 | [CHANGELOG-Android.md](CHANGELOG-Android.md) | 3.0.2（versionCode 48） | `maimaihelper-plus-<版本>-md3.apk` |
| 鸿蒙 | [CHANGELOG-HarmonyOS.md](CHANGELOG-HarmonyOS.md) | 1.2.1H-Fix2（versionCode 1020102） | `maimaihelper-harmony-<版本>.hap` |
| 服务端 | [CHANGELOG-Server.md](CHANGELOG-Server.md) | 1.0.2 | `MaimaiHelperServer.exe` |

> 三端版本号互不跟随：安卓按 `主.次.修` 递增，鸿蒙带 `H` 后缀独立排号，服务端自成一条线。

每个版本的安装包、源码、预览图与许可全文归档在对应通道的 `archive/<版本号>/` 下，
当前版本固定放在同级的 `latest/`，历史版本永不删除。

---

## 仓库结构（2026-11-22 重整）

WebDAV 仓库从「`releases/` 一条清单 + 两个平级仓库」改为「一个 MaimaiHelper + 三个平台通道」：

| 变化 | 之前 | 现在 |
| --- | --- | --- |
| 安卓归档 | `releases/<版本>/` | `android/archive/<版本>/`，当前版本另存一份到 `android/latest/` |
| 鸿蒙产物 | 混在 `releases/2.3.1/` 里 | 独立目录 `harmony/`（`latest/` + `archive/`，含旧编号 2.3.0R 存档） |
| beta 通道 | 平级仓库 `MaimaiHelper-Beta/` | 并入 `android/archive/2.1.4-BETA1~3/`，索引补上三条历史 |
| 服务端 | 平级仓库 `MaimaiHelper-Server/` | 并入 `server/`（`latest/` + `archive/1.0.0~1.0.2`） |
| 索引 | 根目录一份 `versions.json` | 根目录总索引（含 `channels` 指针）+ 三个平台各自 `versions.json` |

排序问题一并解决：每个平台目录按名称排序就是 `archive/` → `latest/` 两级，不再需要在三十多个版本目录里找最新包；
版本目录名保持不变，`versions.json` 里的 `dir` / `apk` / `hap` 已全部改写到新路径。
