# dynamic-bot

<p align="center">
  <img src="docs/assets/logo-icon.svg" alt="dynamic-bot" width="160">
</p>

<p align="center">
  <a href="https://github.com/Colter23/dynamic-bot/actions/workflows/ci.yml"><img src="https://github.com/Colter23/dynamic-bot/actions/workflows/ci.yml/badge.svg" alt="CI"></a>
  <a href="https://github.com/Colter23/dynamic-bot/releases"><img src="https://img.shields.io/github/v/release/Colter23/dynamic-bot?include_prereleases&label=release" alt="Release"></a>
  <a href="LICENSE"><img src="https://img.shields.io/github/license/Colter23/dynamic-bot" alt="License"></a>
  <img src="https://img.shields.io/badge/Kotlin-2.4.0-7F52FF?logo=kotlin&logoColor=white" alt="Kotlin 2.4.0">
  <img src="https://img.shields.io/badge/JVM-17+-orange" alt="JVM 17+">
  <img src="https://img.shields.io/badge/Docker-GHCR-2496ED?logo=docker&logoColor=white" alt="Docker GHCR">
</p>

dynamic-bot 是面向动态订阅、直播提醒、链接解析和动态绘图推送的可扩展 Bot 主程序。它提供 Web 后台、插件运行时、统一消息链路和高质量推送图片渲染。

主程序保持平台无关，Bilibili、微博、QQ 等接入由官方插件提供。

QQ群：**734922374**

Vtuber粉丝群等如果需要动态推送，管理员可加群联系我使用我搭建的bot实例。

## 特性

- 动态绘图：把动态、直播、链接解析结果渲染成适合聊天窗口阅读的图片卡片。
- 订阅转发：支持动态推送、直播提醒、链接解析、测试预览和多平台消息出口。
- Web 后台：集中管理发布者、消息目标、订阅、插件、配置、日志、任务和消息记录。
- 统一消息链路：入站识别命令和链接，出站记录投递、回执、重试、撤回和审计状态。
- 多 Bot 路由：支持同一平台多个 Bot 账号按目标和策略选择发送账号。
- 插件化扩展：内容来源、消息出口、命令和后台页面都可以由插件提供。

## 项目预览

### 绘图效果

<p align="center">
  <img src="docs/assets/previews/rendering/DrawDemo01.webp" alt="动态绘图预览 1" width="48%" loading="lazy">
  <img src="docs/assets/previews/rendering/DrawDemo02.webp" alt="动态绘图预览 2" width="48%" loading="lazy">
  <img src="docs/assets/previews/rendering/DrawDemo03.webp" alt="动态绘图预览 3" width="48%" loading="lazy">
  <img src="docs/assets/previews/rendering/DrawDemo04.webp" alt="动态绘图预览 4" width="48%" loading="lazy">
</p>

### Web 后台

<p align="center">
  <img src="docs/assets/previews/admin/WebPreview01.webp" alt="Web 后台预览 1" width="48%" loading="lazy">
  <img src="docs/assets/previews/admin/WebPreview02.webp" alt="Web 后台预览 2" width="48%" loading="lazy">
  <img src="docs/assets/previews/admin/WebPreview03.webp" alt="Web 后台预览 3" width="48%" loading="lazy">
  <img src="docs/assets/previews/admin/WebPreview04.webp" alt="Web 后台预览 4" width="48%" loading="lazy">
  <img src="docs/assets/previews/admin/WebPreview05.webp" alt="Web 后台预览 5" width="48%" loading="lazy">
  <img src="docs/assets/previews/admin/WebPreview06.webp" alt="Web 后台预览 6" width="48%" loading="lazy">
</p>

## 快速开始

### 本地运行

从 [Releases](https://github.com/Colter23/dynamic-bot/releases) 下载适合当前系统的一键启动包：

| 包                                     | 适用场景                                      |
| ------------------------------------- | ----------------------------------------- |
| `dynamic-bot-v*-windows-x64-jre.zip`  | Windows x64，内置 Java 21，解压后双击 `start.bat`。 |
| `dynamic-bot-v*-linux-x64-jre.tar.gz` | Linux x64，内置 Java 21，解压后执行 `./start.sh`。  |
| `dynamic-bot-v*-windows-x64.zip`      | Windows x64，不带 JRE，需要本机已有 Java 17+。       |
| `dynamic-bot-v*-linux-x64.tar.gz`     | Linux x64，不带 JRE，需要本机已有 Java 17+。         |

也可以直接下载 `dynamic-bot-*-all.jar` 手动运行：

```powershell
java -jar dynamic-bot-0.0.13-all.jar
```

默认后台地址：

```text
http://127.0.0.1:2233
```

不带 JRE 的包和手动运行 JAR 时需要 Java 17 或更高版本。Windows 一键包的 `start.bat` 默认让 Java 使用系统根证书，便于本地代理软件或企业网络证书生效；如需自定义证书库，可通过 `JAVA_OPTS` 显式配置 `javax.net.ssl.trustStore` 覆盖。首次启动时，如果 `config/main.yml` 中没有后台 token，程序会自动生成并写入配置文件，同时在日志中输出。

### 升级

使用一键启动包升级时：

1. 停止正在运行的 dynamic-bot，备份 `config/` 和 `data/`。
2. 从 Releases 下载新版本对应系统的启动包。
3. 解压到临时目录，只复制里面的 `dynamic-bot.jar` 覆盖旧运行目录根目录下的同名文件。
4. 如需更新启动脚本，再复制新的 `start.bat` 或 `start.sh`。
5. 保留旧运行目录中的 `config/`、`data/`、`plugins/` 和 `logs/`。
6. 重新启动 dynamic-bot，并在 Web 后台确认插件和订阅状态。

不要直接把新包完整解压覆盖旧运行目录，避免误覆盖配置、数据库、插件数据或日志。插件如有新版本，推荐在 Web 后台的插件页面单独更新。

**插件兼容性：** 主程序 `0.0.13` 支持插件 API 5、6、7。引用消息需要 OneBot `0.0.10` 或 QQ 官方机器人 `0.0.4` 及以上版本。使用 QQ Markdown 和按钮时，先升级主程序，再安装 QQ 官方机器人 `0.0.5`（API 7）。主程序 `0.0.12` 请继续使用 QQ 官方机器人 `0.0.4`；主程序 `0.0.11` 请保留 OneBot `0.0.9` 和 QQ 官方机器人 `0.0.3`。

从 `0.0.10` 及更早版本升级时，需要替换不兼容的 API 4 及更早插件。在新主程序后台安装对应版本，或停机后手动替换 JAR；每个插件只保留一个 JAR，无需删除配置和数据。

### Docker 运行

默认 Compose 文件会从 GHCR 拉取镜像：

```powershell
docker compose up -d
```

镜像地址：

```text
ghcr.io/colter23/dynamic-bot
```

Docker 首次生成主配置时，后台默认监听 `0.0.0.0`，方便从容器外访问；已有 `config/main.yml` 不会被自动覆盖。更多端口、权限、挂载目录和故障排查说明见 [DOCKER.md](DOCKER.md)。

## 安装插件

官方插件支持两种安装方式：

1. 推荐方式：在 Web 后台的插件页面中直接下载和安装。
2. 手动方式：从 Releases 下载 `dynamic-bot-v*-official-plugins.zip`，或从对应插件仓库下载 JAR，放到运行目录的 `plugins/` 下，然后在后台插件页点「扫描新插件」加载（无需重启）；也可以直接重启主程序。

官方插件合集包只包含主程序发布时推荐搭配的插件版本，具体版本以包内 `MANIFEST.json` 为准。后续单独升级插件时，仍推荐在 Web 后台的插件页面更新。

| 插件          | 用途                   | 仓库                                                                       |
| ----------- | -------------------- | ------------------------------------------------------------------------ |
| Bilibili 插件 | Bilibili 动态、直播和链接解析。 | [dynamic-bot-bilibili](https://github.com/Colter23/dynamic-bot-bilibili) |
| 微博插件        | 微博动态来源。              | [dynamic-bot-weibo](https://github.com/Colter23/dynamic-bot-weibo)       |
| OneBot 插件   | OneBot/QQ 消息发送与接收。   | [dynamic-bot-onebot](https://github.com/Colter23/dynamic-bot-onebot)     |
| QQ 官方机器人插件  | QQ 官方机器人消息发送与接收。     | [dynamic-bot-qqbot](https://github.com/Colter23/dynamic-bot-qqbot)       |

一个常见的最小部署通常包含：

1. 一个内容来源插件，例如 `dynamic-bot-bilibili` 或 `dynamic-bot-weibo`。
2. 一个消息出口插件，例如 `dynamic-bot-onebot` 或 `dynamic-bot-qqbot`。
3. 在后台配置平台登录、消息目标和订阅关系。

## 目录与配置

常用运行目录：

| 路径                | 说明                          |
| ----------------- | --------------------------- |
| `config/`         | 主程序和插件配置。                   |
| `plugins/`        | 插件 JAR。                     |
| `data/dynamic.db` | SQLite 数据库。                 |
| `data/keyword-media/` | 关键词回复与会话覆盖引用的图片。         |
| `data/plugins/`   | 插件私有数据。                     |
| `data/images/`    | 来源图片和推送渲染图缓存。               |
| `data/videos/`    | 链接解析视频缓存。                   |
| `data/fonts`      | 绘图字体文件。                     |
| `logs/`           | 本地滚动日志，默认保留 30 天，总大小上限 1GB。 |

大多数配置可以先使用默认值。首次部署通常只需要关注：

- Web 后台地址、端口和 token。
- 消息出口插件连接状态。
- 内容来源插件登录状态。
- 消息目标、订阅关系和多 Bot 路由。
- 推送模板、绘图主题和媒体发送方式。

这些配置可以在 Web 后台中调整，也可以直接编辑 `config/main.yml`。修改监听地址、端口等启动级配置后，需要重启主程序。

### 关键词回复

在后台的「关键词回复」中设置主词、别名、适用范围和回复内容。主词与别名都按整条文本匹配，可设置仅在真正 @Bot 时触发。

- **静态关键词**：只在后台编辑固定回复，支持文字和图片，永久有效。
- **动态关键词**：默认回复可留空，已设置的默认回复永久有效。回复要保存的消息并发送 `记忆本周直播表` 或 `记忆 本周直播表`，可更新当前群聊、频道或话题的记忆。前缀可在「记忆前缀」中设置多个；主词和别名都可用于更新。默认由项目管理员更新，也可按规则开放给所有成员。

会话记忆支持按保存时长或每周固定时间到期，修改到期设置不影响已保存的记忆。缩小规则范围后，范围外的记忆暂停生效，在到期前重新纳入范围即可恢复。到期后使用默认回复；没有默认回复时，仅向确实保存过且已到期的会话发送配置的过期提示。项目管理员可以通过后台或 `/db 忘记 本周直播表` 清除记忆。私聊只使用适用的默认回复，不保存会话记忆。迁移数据时请一起备份数据库和关键词图片目录。

「原文」和「原图」是独立的动态引用功能。回复 Bot 发出的动态推送或动态解析结果后发送触发词，可获取快照中的正文或原始图片。由发出动态的 Bot 处理引用，不受默认主 Bot 设置影响。触发词和来源平台模板可在「动态引用设置」中修改。

QQ 官方 Bot 的群聊关键词依赖平台推送相应消息事件。查询动态需要平台提供可关联的引用索引，保存群内记忆需要引用事件携带原消息内容。单次被动回复在群聊最多发送 5 条，私聊最多发送 4 条。超过上限时，后台会记录部分成功。

### 消息模板

在「消息模板」中按来源平台和用途编辑。模板优先级为平台自定义 → 同用途和类型的通用模板 → 插件默认 → 内置默认。展开「通用模板」可统一设置常用类型。最新动态查询默认跟随同平台的订阅推送，配置独立查询模板或插件明确声明查询模板时使用独立配置。

`\n` 表示换行，`\r` 表示下一条消息，`{>>}...{<<}` 表示合并转发。字段列表由后台编辑器提供，测试台可预览所选用途和发送渠道的结果。不支持合并转发的渠道会按原顺序展开，仍受平台条数和回复时限约束。

仅链接解析模板中的 `{video}` 会触发视频下载；`{size}` 单独使用不会下载。视频后的内容保持发送顺序，下载失败会移除不可用的视频并保留未发送的其他内容。`{atAll}` 只对已开启全体通知的订阅群生效，链接解析、手动查询和合并转发内部均不会触发全体通知。

升级时自动将旧模板备份到 `config/main.yml.before-plugin-templates.bak`。通用设置保存在 `templates.defaults`，平台覆盖保存在 `templates.platforms`。插件停用期间仍保留其配置。

日志默认同时输出到控制台和 `logs/dynamic-bot.log`。可通过环境变量 `LOG_LEVEL`、`LOG_DIR`、`LOG_FILE_MAX_SIZE`、`LOG_FILE_MAX_HISTORY`、`LOG_FILE_TOTAL_SIZE_CAP` 调整日志级别、文件目录和滚动策略。

## 第三方插件目录

| 插件        | 用途          | 仓库                                                                     |
| --------- | ----------- | ---------------------------------------------------------------------- |
| koishi 插件 | koishi适配器插件 | [dynamic-bot-koishi](https://github.com/incubator4/dynamic-bot-koishi) |

如果你也制作了dynamic-bot的插件，可通过issue或pr的方式添加到此列表。
dynamic-bot插件仓库建议添加 `dynamic-bot-plugin` Topics。

## 开发与贡献

主项目使用 Kotlin、Ktor、Exposed、SQLite 和 Skiko。仓库旁边如果存在 `../dynamic-bot-core`，Gradle 会通过 composite build 使用本地 core 项目，方便同时开发主程序和插件 API。

当前开发版支持插件 API 5 至 8。使用新模板接口的插件需声明 API 8。Core `0.0.10` 发布到 Maven Central 前，在主项目同级目录检出 [Core 合并提交](https://github.com/Colter23/dynamic-bot-core/commit/a1a214f4d6b4b1726444a010fa2c3e5738a11bcb) 后运行 Gradle。CI 和 Docker 构建已固定该提交。

常用命令：

```powershell
.\gradlew.bat compileKotlin
.\gradlew.bat test
.\gradlew.bat fatJar
```

默认 `fatJar` 会带上当前平台、Windows x64 和 Linux x64 的 Skiko 原生库。也可以指定需要打包的平台：

```powershell
.\gradlew.bat fatJar -PskikoRuntimeTargets=windows-x64
.\gradlew.bat fatJar -PskikoRuntimeTargets=linux-x64
.\gradlew.bat fatJar -PskikoRuntimeTargets=linux-x64,linux-arm64
```

发布用的一键启动包由 CI 自动生成；本地需要验证包结构时，可以在 Linux/macOS Shell 或已安装 `zip`、`tar`、`curl` 等工具的环境中运行：

```bash
INCLUDE_JRE_PACKAGES=false ./scripts/package-release.sh 0.0.13 build/libs/dynamic-bot-0.0.13-all.jar release
```

开发插件时，请优先依赖 `dynamic-bot-core` 中的公开 API，不要直接依赖主程序内部实现。提交代码前建议至少运行：

```powershell
.\gradlew.bat test
```

如果改动涉及 Web 后台脚本，也建议对修改过的 JS 文件运行 `node --check`。生产环境建议定期备份 `data/` 和 `config/`。

## 支持项目

如果 dynamic-bot 对你有帮助，可以通过下面的方式支持项目继续维护。

<p align="center">
  <img src="docs/assets/sponsor/weixin.jpg" alt="微信赞助码" width="180" loading="lazy">
  <img src="docs/assets/sponsor/aifadian.jpg" alt="爱发电赞助码" width="180" loading="lazy">
  <img src="docs/assets/sponsor/zhifubao.jpg" alt="支付宝赞助码" width="180" loading="lazy">
</p>

## 许可证

本项目基于 Apache License 2.0 开源，详见 [LICENSE](LICENSE)。
