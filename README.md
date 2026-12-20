# 签到中心

云端签到项目的 Android 可视化控制台。实际签到在 GitHub Actions 云端运行，App 用来查看状态、积分、记录、统计，以及手动触发一次签到。

![截图](docs/screenshot.jpg)

## 功能

- **今日概览**：已签到 x/9、清言积分、最近运行时间
- **平台状态**：WorkBuddy、TraeWork、Qoder CN/Global、MiniMax、智谱清言、SeekAI、BENST、星流公益
- **运行记录**：每次运行每个站点的成功/已签/跳过/失败
- **近 30 天热力图**：每天完成了多少个平台
- **通用站点接入**：设置里输入中转站网址，网页登录后自动抓取 token、识别 New-API 签到，并加密同步到云端；填写账号密码可开启滚动 token
- **一键签到**：通过 GitHub Actions API 触发一次全量签到
- **深浅色**：当前为深色主题

## 安装

1. 下载 `checkin-center-v1.6.7.apk`
2. Android 8.0+，允许“安装未知来源应用”
3. 打开即可查看状态，**不需要 PAT**
4. 如需在 App 里点“立即签到”或同步自定义站点：设置 → 粘贴 GitHub PAT → 保存
   - PAT 需要 `Actions: write` 与 `Secrets: write` 权限；经典 PAT 勾选 `repo` 即可
   - PAT 只保存在本机 SharedPreferences，不会上传
5. 添加中转站：设置 → 添加中转站（通用） → 输入网址 → 在打开的页面登录。识别成功后点“同步”，云端会在下一次运行自动签到

## 数据来源

App 读取公开仓库的 history 文件：

- `history/events.jsonl`：每个平台的结构化签到结果
- `history/run.log`：每次运行的站点状态
- `history/musec.log`：星流公益签到结果

平台 token、Cookie 全部保存在 GitHub Secrets，App 不接触。

手机本机签到完成后，会把本次结果追加写回 `history/events.jsonl` 与 `history/run.log`（需要 PAT，写入冲突会自动重试），所以 GitHub 上也能看到手机签到记录。

## 自动签到时间

云端每天自动运行，不需要保持 App 打开：

- `02:02 / 02:12` 抢神秘小站名额
- `06:20 / 09:10 / 13:30` 全量签到
- `10:15` Qoder 专项

## 构建

环境：JDK 17、Android SDK 34。

```bash
export JAVA_HOME=/path/to/jdk17
export ANDROID_HOME=/path/to/android-sdk
gradle assembleDebug
```

产物：`app/build/outputs/apk/debug/app-debug.apk`

## 说明

- 数据来自 `raw.githubusercontent.com`，可能有几分钟 CDN 缓存
- App 是控制台，不是本地签到器；关掉 App 不影响云端签到
- 仅用于个人自动化，请遵守各平台用户协议

## 更新日志

### v1.1
- 修复首次加载时同步网络请求卡住 JS 线程、按钮无响应的问题
- 改为异步 HTTP 桥接
- 增加 `raw.gitmirror.com`、`ghproxy.net` 镜像回退，提升国内网络可用性

### v1.2
- 增加 jsDelivr CDN 数据源（`cdn.jsdelivr.net`、`fastly.jsdelivr.net`、`gcore.jsdelivr.net`）
- 保留 GitMirror / GHProxy / GitHub 多源竞速，哪个通就用哪个
- 本地缓存：完全连不上时显示上次成功的数据，并提示缓存时间
- 云端每次运行后自动 purge jsDelivr 缓存，保证 CDN 数据及时更新

### v1.3
- 移除 AIAIAI、可萌两个已不可用站点
- WorkBuddy 卡片不再显示 CodeBuddy 当前额度，避免与 WorkBuddy App 积分混淆
- 平台总数改为动态计算

### v1.3.1
- 修复 GitHub Actions 打包环境，恢复自动发布 APK

### v1.4
- 新增“添加中转站（通用）”：输入网址→网页登录→自动抓取 token→识别 New-API 签到
- 自定义站点加密同步到 `CHECKIN_CUSTOM_SITES` Secret，云端动态注册并每日签到
- 支持删除/重新同步自定义站点，概览页显示云端运行状态

### v1.4.1
- 抓取 token 时同步读取用户 ID，提升部分 New-API 站点识别成功率
- 修复加密同步在部分 WebView 环境下的类型兼容问题

### v1.4.2
- 移除已不可用的有道（LobsterAI）站点，云端与 App 同步下线

### v1.4.3
- 修正 WorkBuddy 积分说明：4,800 为签到累计积分，与 App“我的积分”是两套余额

### v1.5.0
- 自定义站点支持账号密码滚动 token：云端每次运行自动登录换新 token，签到后自动登出
- 密码只随站点列表加密写入 GitHub Secrets；不填仍使用 WebView 抓取的 token
- App 站点列表显示“滚动 token 已开启 / Token 模式”

### v1.5.1
- 改为固定签名：以后新版本可直接覆盖安装，不再需要卸载
- 历史版本使用不同临时签名，本次仍需卸载旧版一次；之后配置只需粘一次 PAT

### v1.5.2
- 签到完成后延迟 12 秒/35 秒再拉取数据，并给 CDN 加时间戳，避免读到旧记录
- 部分站点失败时不再显示刺眼的“运行结束：failure”，改为提示云端数据同步中
- 云端单个站点失败不再让整条运行失败

### v1.5.3
- 数据改为按最新 commit SHA 直连拉取，签到完成后秒级同步，不再等 jsDelivr 缓存清理
- 昨日记录明确标为“昨日已签”，消息前加“昨日记录”，不再和今日签到混淆
- 已有云端运行在进行时直接接管查看，不再排队重复触发
- 云端缓存 pip/npm/Playwright，缩短每次运行的准备时间

### v1.5.4
- 运行状态只查询签到 workflow，避免被其他 workflow 的运行干扰

### v1.5.5
- “立即签到”改为即点即走：1 秒内返回，后台运行，完成后自动刷新
- 不再让你盯着“运行中”等待；平时每天 3 次定时签到，打开 App 直接看结果
- 云端并行 + 缓存优化后，实测整条运行约 1 分 06 秒

### v1.6.7
- 修复仅填邮箱密码（无 token）的自定义站点在重启 App 后被过滤掉的问题

### v1.6.6
- 新增 Sub2API 站点识别（如 yeflow.ink）：自动抓取 auth_token / refresh_token，识别 `/api/v1/ext/checkin` 签到
- 云端与手机端均支持 Sub2API 签到；填注册邮箱+密码即开启滚动登录，token 过期自动刷新或重新登录

### v1.6.5
- 启动即显示本地缓存，不再等云端数据回来才渲染；网络请求增加超时上限，慢网也不至于白屏几十秒
- 手机签到前自动拉取云端最新凭证（按 `updated_at` 判断新旧），修复云端轮换后手机仍用旧 token 导致的 401/400/526 失败
- 手机签到结果自动写回 `history/run.log` 和 `history/events.jsonl`，GitHub 上能直接看到手机签到记录
- “记录”页合并展示手机签到，云端已记录的同一次运行自动去重
- Python 运行时改为首次手机签到时才启动，冷启动更快；自动手机签到等云端数据加载完再执行，避免重复签到

### v1.6.4
- 支持新版 New-API 的 Cookie 会话识别（token 不再存 localStorage 的站点也能自动识别）
- 自定义站点云端签到支持 Cookie + New-Api-User，哈基米API站等新版站点可直接接入

### v1.6.3
- 平台状态显示总数（共 9 个），并标注星流公益=原暮色公益
- 手机签到结果逐个平台显示成功/已签/失败/跳过，不再只显示一个数字

### v1.6.2
- 手机端禁用跨进程文件锁，兼容部分 Android 设备

### v1.6.1
- 移除误提交的 Python 缓存文件，减小 APK 并避免旧字节码干扰

### v1.6.0
- 手机本机签到：内置 Python 运行时，复用云端同一套平台适配器，8 个平台并行直签
- 云端把平台凭证加密同步到手机；手机签到轮换出的新 token 自动写回 GitHub Secrets
- 手机没网/没打开 App 时，云端每天 06:20 / 09:10 / 13:30 自动兜底
- 首次使用：设置 → 手机签到（本机） → 粘贴设备同步密钥 → 保存并同步凭证
- APK 约 21MB（含 Python 运行时），仅支持 arm64 手机
