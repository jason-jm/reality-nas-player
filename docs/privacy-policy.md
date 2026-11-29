# Reality NAS Player 隐私政策 / Privacy Policy

最后更新 / Last updated: 2026-11-29

Reality NAS Player 的开发者是 **The Reality Team**。本政策适用于 PICO 头显版，说明应用在头显上保存哪些数据，以及使用联网功能时哪些服务会收到数据。

## 账号、统计与本地媒体

- **账号** —— 播放本地视频无需注册。连接需要登录的媒体服务器时，使用的是该服务器的账号。
- **没有数据分析 / 埋点 / 广告 SDK** —— Reality NAS Player 不含任何第三方统计或广告组件。
- **本地媒体** —— 你的视频保存在头显或你选择的媒体服务器上。应用在头显上建立片库索引并保存观看记录。启用 NAS 同步后，进度和收藏也会写入你选择的共享文件夹。

## Reality NAS Player 什么时候联网，发送什么

### 1. 刮削（获取海报和简介）

在线匹配默认开启。扫描媒体库时，应用会用**从文件名中解析出的片名、年份等关键词**（例如 `Interstellar 2014`）或公开作品编号，向下列服务查询海报、简介、演员或评分。

| 服务 | 域名 | 用途 |
|------|------|------|
| every.film、NeoDB | every.film / img.every.film / neodb.social | 免密钥电影和剧集匹配、海报和简介 |
| TVmaze | api.tvmaze.com / static.tvmaze.com | 免密钥电视剧、纪录剧集、分集资料和海报 |
| Stremio Cinemeta | v3-cinemeta.strem.io | 核对剧集的名称、年份、类型和公开 IMDb 编号 |
| Internet Archive | archive.org | 按音乐演出名称核对音乐影像条目 |
| WordPress.com 上的 NHK 纪录片精选发行记录 | public-api.wordpress.com | 下载公开标题索引，按文章编号读取日文原名和播出日。文件名在设备上核对 |
| Wikidata | www.wikidata.org | 免密钥电影条目和上映年份 |
| Open Film Database | ofdb.cc | 核对电影片名、编号和年份 |
| The Movie Database (TMDB) | api.themoviedb.org / image.tmdb.org | 电影、剧集元数据与海报 |
| AniList | graphql.anilist.co | 动画元数据 |
| Bangumi 番组计划 | api.bgm.tv / lain.bgm.tv | 动画识别、中文简介、海报和分集 |
| Jikan (MyAnimeList) | api.jikan.moe | 动画元数据补充 |
| OMDb（用你填写的 API Key 查询） | [www.omdbapi.com](https://www.omdbapi.com) | IMDb / 烂番茄 / Metacritic 评分 |
| IMDb Datasets | datasets.imdbws.com | 评分数据集下载 |

收到请求的服务可以看到连接所用的 IP 地址。如果你填写了 TMDB 或 OMDb 的个人 API 密钥，应用会在查询对应服务时发送该服务的密钥。IMDb 评分数据集以整表下载，应用在头显上按编号查找评分。元数据查询不发送完整文件路径、NAS 地址、NAS 登录凭据或设备标识。各服务按自己的隐私政策处理收到的请求。

在「设置 → 刮削与元数据」中打开**离线刮削**后，Reality NAS Player 使用本地规则识别文件名，停止向外部元数据及图片服务发起请求。你选择的 NAS 播放和同步仍可使用。

### 2. 连接媒体服务器、播放与下载

- 搜索局域网设备时，头显会向本地网络发送发现请求。添加来源时，应用会连接你指定的服务器，并在需要登录时使用你为该服务器填写的用户名、密码或令牌验证身份。
- 播放或选择「下载到本机」时，头显直接从所选来源读取视频。支持的来源包括 SMB、WebDAV、NFS、FTP、SFTP、DLNA，以及 Jellyfin、Emby 和 Plex。传输是否加密取决于所选协议及服务器设置。

### 3. 接收投屏（默认关闭）

打开「设置 → 播放 → 接收投屏」后，同一局域网内的播放设备可通过 DLNA 发现头显。投屏设备把视频地址发给头显，头显直接向该地址请求视频。关闭此设置会停止投屏接收服务。

### 4. 同步（默认关闭）

打开「设置 → 同步」后，应用会在你选择的 NAS 共享中创建隐藏文件夹 `.aura`。其中记录共享内的文件路径、观看进度、已看状态、收藏和你手动修正的影片匹配。其他使用同一共享的设备可读取这些记录。为区分设备，同步文件还包含设备名称、应用随机生成的同步标识、平台、应用版本和更新时间。

关闭同步后，这台头显会停止读写同步文件。选择「删除同步文件夹」会删除 NAS 上所有设备的同步记录。仍开启同步的设备会在下次同步时重新写入各自的记录。

## 保存在本地的数据

Reality NAS Player 将下列数据保存在头显的应用存储中，卸载时系统会删除这些本地副本。开启 NAS 同步后，观看进度、收藏和手动匹配也会写入你选择的共享文件夹。

- 媒体库索引（识别出的影片信息）与海报缓存
- 媒体来源的地址及登录凭据，用于连接和验证你选择的服务器
- 应用设置（含你自行填入的 API Key）
- 收藏与观看历史
- 「下载到本机」的视频副本——可在「已下载」页或「设置 → 媒体库 → 删除全部下载」中删除

Reality NAS Player 的头显版本关闭了 Android 对应用数据的自动云备份，并从系统的设备迁移中排除应用数据。换头显后需要重新添加媒体来源。你可以在「设置 → 同步」中选择自己的 NAS 来同步观看进度、收藏和手动匹配。

「设置 → 媒体库 → 清空媒体库」会删除片库条目及封面缓存。你手动保存的影片截图位于系统相册 Pictures/Reality NAS Player，卸载后仍可在相册中查看和删除。旧版截图保存在原相册 Pictures/Aura。

## 权限说明

- **网络**：刮削元数据、串流你自己服务器上的视频
- **前台服务**：让大型媒体库的刮削在后台持续完成
- **本地媒体读取（视频）**：仅在你点「扫描本地」时请求，用来读取头显 Movies、Download 里的影片；拒绝也不影响其它功能
- **局域网组播**：仅在打开「接收投屏」时使用，让手机发现头显

## 变更与联系

如果你对本政策有疑问，或希望就个人数据提出请求，请发邮件给 **The Reality Team**（[therealityteam2026@gmail.com](mailto:therealityteam2026@gmail.com)）。我们会使用你的邮箱地址和你在来信中提供的信息回复你。政策变更会公布在本页，并更新页首日期。

---

## English

**The Reality Team** is the developer of Reality NAS Player. This policy covers the PICO headset app. You can play local videos without an account. The app has no advertising or analytics SDKs. It stores your library index, viewing history, server credentials and playback settings on your headset.

- **Film identification.** Online matching is on by default. During a scan, the app can send titles and years derived from filenames, or public work IDs, to every.film, NeoDB, TVmaze, Internet Archive, Wikidata, Open Film Database, TMDB, AniList, Bangumi or Jikan. Stremio Cinemeta can verify series details. For labelled NHK documentaries, the app downloads a public title index and looks up public post IDs on WordPress.com, then matches filenames on the headset. It downloads the full IMDb ratings dataset and looks up ratings locally.
- **What metadata services receive.** Each service can see the IP address used for the connection. If you enter a personal TMDB or OMDb API key, the app sends it to that service when making a request. Metadata queries do not include full file paths, NAS addresses, NAS login credentials or device identifiers. Each provider handles requests under its own privacy policy. Turn on **Offline scraping** under Settings → Scraping to stop external metadata and artwork requests. You can still play videos from your NAS.
- **Media servers and downloads.** When you search for devices, the headset sends discovery requests on your local network. It connects directly to the media server you select, uses that server’s credentials if required, and reads videos from it for playback or download. Connection security depends on the protocol and server settings.
- **Casting.** The cast receiver is off by default. When you enable it, a device on your local network can discover the headset and send it a video URL. The headset then requests the video directly from that address.
- **NAS sync.** Sync is off by default. When you enable it, the app writes file paths within the share, playback progress, watched status, favourites and manual matches to a hidden `.aura` folder on the NAS share you select. Other devices using that share can read the records. The records include the device name, a randomly generated sync ID, the platform, the app version and the update time. Turning sync off stops this headset from reading or writing sync files. Deleting the sync folder removes all devices’ records from the share. Devices with sync enabled will write their own records again the next time they sync.
- **Changing headsets.** Reality NAS Player excludes its app data from Android cloud backup and device-to-device transfer. On a new headset, add your media sources again. In Settings → Sync, you can choose your own NAS to carry over watch progress, favourites and manual matches.
- **Permissions and deletion.** A local video scan requests media access. The foreground service supports long-running library indexing, and multicast supports cast discovery. Removing the app clears its local app data. You can remove downloaded media in the app and delete NAS sync data separately. Screenshots you save to the Pictures/Reality NAS Player album remain in the system gallery after uninstallation. You can delete them in the gallery. Screenshots saved by earlier versions remain in Pictures/Aura.

For privacy questions or requests about your data, email **The Reality Team** at [therealityteam2026@gmail.com](mailto:therealityteam2026@gmail.com). We use your email address and the information you share to respond. We publish policy changes on this page and update the date at the top.
