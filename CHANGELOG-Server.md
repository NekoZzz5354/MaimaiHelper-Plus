# 服务端更新日志

MaimaiHelper 服务端（Windows 图形版）：把原版 `maimaihelper-server-1.0.0`（Ktor + Kotlin 的可执行 jar）
封装成带界面的单文件 exe，供手机端取码使用。

| 项目 | 值 |
| --- | --- |
| 产物 | `MaimaiHelperServer.exe`（1.0.1 起不内置 JRE，需本机 Java 17+） |
| 源码包 | `source-maimaihelper-server-ui.zip`（Go + lxn/walk 启动器、鼠标轨迹补丁） |
| 归档 | WebDAV `server/archive/<版本>/`，当前版本在 `server/latest/` |
| 索引 | `server/manifest.json`，逐文件记录大小与 SHA-256 |
| 版本线 | 自成一条，不与客户端同步 |

安卓见 [CHANGELOG-Android.md](CHANGELOG-Android.md)，鸿蒙见 [CHANGELOG-HarmonyOS.md](CHANGELOG-HarmonyOS.md)。

## 版本总览

| 版本 | 主题 |
| --- | --- |
| 1.0.2 | 停止服务后端口不再残留 |
| 1.0.1 | 取消内置 JRE、点击轨迹拟人化 |
| 1.0.0 | 把原版服务端封装成图形 exe |

---

## 1.0.2

**端口占用修复**

- 停止服务改为 `taskkill /PID <pid> /T /F` + 轮询等待，失败自动重试，并给出「停止失败 · 端口仍被占用」状态；
- 启动器创建 Job Object（`KILL_ON_JOB_CLOSE`），自身被强杀时系统连带结束 java，避免端口被孤儿进程占住；
- 启动时按 `server.pid` 自动清理上次残留进程；
- 端口被 `java.exe` 占用时弹窗显示 PID，可一键结束；
- 增加单实例互斥，避免双开各自拉起 java 抢端口。

## 1.0.1

**去掉内置 JRE、点击改为拟人轨迹**

- 发布版本不再附带 Java 运行库，只提供单个 exe，体积从数十 MB 降到 ~20 MB（需本机 Java 17+）；
- 点击改为贝塞尔曲线分步移动：随机步间隔、轻微手抖、约 1/3 概率过冲后回拉，按下前后各有随机停顿；
- 日志打印 `[mouse] (x,y) -> (x,y) 距离 步数 用时`，可直接确认轨迹生效；
- 每次取码因此多约 1–2 秒，换来的是更接近真人操作的点击序列。

## 1.0.0

**首次封装**

- 用 Go + lxn/walk 写图形启动器，把原版 Ktor 服务（`maimaihelper-server-1.0.0`）打包成可双击运行的 exe，内置 JRE；
- 界面可改端口（默认 16643）与令牌（可点「随机」），「启动服务」后状态变绿、可复制访问地址；
- 桌面上出现 4 个标记框（获取按钮 / 卡片 / 二维码区域 250×250 / 关闭），拖到舞萌客户端对应控件上即可自动点击取码；
- 手机端在「设置 → 二维码设置」填 `http://电脑IP:端口/maimaihelper` 与相同令牌。
