# 更新日志

## v1.2.0

- **渲染性能：多线程解码 + 高优先级**。原来解码和绘制在同一个线程，1220×2712@60 的 780 帧动画
  只有 21 fps（36.9 秒）；现在用 4 个解码线程把下一帧提前解好，并把解码/渲染线程的优先级提到
  display 级别（开机时系统本身在抢 CPU）。开机实测 **54 fps（14.2 秒）**，预览空闲时 59 fps。
- **启动提前**：SurfaceFlinger 就绪后立刻拉起进程（原来是等开机动画出现后才拉起）。
  JVM 的 ~1.5 秒启动时间和开机动画并行，实测叠加层首次上屏从“动画开始后约 1.8 秒”
  提前到“约 0.1 秒”，能和第一屏动画衔接上。
- 新增配置 `image.decode_threads`（0=自动：8 核及以上 4 个，4~7 核 2 个）和
  `image.rgb565`（不透明动画可用，内存减半、解码更快；有透明通道时不要开）。
- 物理分辨率查询移到开机动画就绪之后，启动脚本会对 `dumpsys SurfaceFlinger --display-id`
  重试，避免提前启动时拿不到显示 id 而退回兜底分辨率。

---

## v1.1.1

- 预览页新增「预览内容」：可以选择预览图片序列、播放列表里的任意一段，或按列表顺序全部播放
  （全部播放会跳过“开机后等待”的延迟，显示时长仍然生效）。
- `preview-frames` 现在支持标准 `bootanimation.zip`：后端按 `desc.txt` 把包解到 `webroot/pv`，
  前端按 part 顺序、重复次数和暂停展开成帧列表，并用 token 避开浏览器缓存。
- 播放列表卡片去掉了那个点击无反应的“添加动画”文字标签，只保留两个按钮；
  「添加动画」打开前会先刷新一次动画来源，刚上传的 zip 一定出现在列表里。

---

## v1.1.0

- **支持标准开机动画压缩包**：新增 `BootAnimZipFrameSource`，读取 `bootanimation.zip` 里的
  `desc.txt`（分辨率/帧率/`p`、`c` 分区/重复次数/暂停）以及 `part0`、`part1`… 目录，按顺序播放；
  `p 0` 的无限循环会展开成有限帧列表，part 缺失会跳过并写日志。
- **动画播放列表**：`config/playlist.conf` 每行一个动画，从上到下依次播放。每一项可设置
  “开机同时”或“原动画结束后等待 N 毫秒”开始，以及显示时长（0 = 播完整个动画）。
  播放列表模式下 `after_boot` 定时器自动停用，由列表自己控制时间。
- **WebUI 内容页新增“动画播放列表”**：开关、按顺序排列的列表（上移/下移/编辑/删除）、
  添加动画（从已有 zip / 图片序列目录选择）、上传 bootanimation.zip，编辑弹层里可以调
  开始时机与显示时长。播放列表内的动画沿用“图片序列”的缩放/偏移/透明度/亮度设置。
- 后端新增 `playlist-get`、`playlist-save`、`sources` 命令，`json` 快照附带 `playlist` 与 `zips`；
  上传接口允许 `.zip`。

---

## v1.0.0（公开发布）

首个公开发布版本，内部开发版本 v1.9.5 的内容全部包含在内。

- 开机叠加 PNG/JPG/WebP 序列（透明通道、缩放方式、额外缩放、偏移、不透明度、亮度）。
- 时序控制：等待开机动画、`after_boot`（立即收起 / 播完 / 按时长 / 按帧数）、停留、最长显示时间。
- WebUI：状态 / 内容 / 预览 / 时序 / 高级五个页面，上传图片、画面预览（拖动调位置）、立即预览、导出日志、三档主题。
- 帧序严格按 0,1,2… 播放，不再跳帧；WebUI 快照带缓存，首屏数据 ~150ms。
- 可选的原开机动画补丁（长按图标打开，实验性，未完整测试，仅建议有救砖基础的人使用）。
- 日志统一在模块目录 `log/`，运行日志 512 KB 轮转，导出日志保留最新 10 个。
- 视频叠加已移除（app_process 缺少 Android Context，MediaPlayer 无法工作）。

---

## 内部开发历史
## v1.9.5

- **WebUI 启动更快**：`webui json` 生成的结果缓存到 `run/json.cache`，只要配置、媒体目录、
  上次运行或补丁状态没变就直接 `cat` 缓存；改动时自动失效。实测首屏数据从 ~700ms 降到
  ~150ms（冷启动仍会重建一次）。
- 快照生成去掉了多余的转义进程，路径直接输出。

---
## v1.9.4

- **修复立即预览跳帧**：画布循环原来按"墙钟时间"取帧号，某次绘制稍慢就会直接跳过几帧，
  看起来就是画面在跳。现在严格按 0,1,2… 顺序推进，设备跟不上时宁可整体慢一点，也不跳帧。
- `canvas: stopped` 日志增加 `elapsed` 和 `effectiveFps`，方便判断实际能画到多少帧。

---
## v1.9.3

- 「原开机动画补丁」在 README 里单独成节，并明确标注：项目未完整测试，该功能仅建议有救砖基础的人使用。
- WebUI 长按图标弹出的补丁面板顶部增加同样的风险提示（深浅色/AMOLED 都有对应配色）。

---
## v1.9.2

- 日志自动清理：运行日志超过 512 KB 自动轮转为 `bootoverlay.log.old`（只留一份）；
  「导出日志」生成的 `log/BootOverlay-*.log` 只保留最新 10 个，旧的自动删除。
- 新增仓库 README（安装、WebUI、配置表、日志说明、构建方式、已知限制）。

---
## v1.9.1

- 运行日志统一写到模块目录：`log/bootoverlay.log`（原来是 `/data/local/tmp/bootoverlay.log`），
  启动脚本、预览脚本、WebUI 后端和"详细日志"的说明全部同步更新。
- 导出日志改为从模块目录读取；即使日志文件暂时不存在也会自动创建一个空文件再导出，
  不会出现"删掉日志后无法导出"的情况。
- 日志目录随着首次运行自动创建（`Log.init` 会建父目录）。

---
## v1.9.0（无视频分支）

> 视频叠加在 `app_process` 里无法工作：MediaPlayer / MediaMetadataRetriever 需要 Android
> Context，实测只能拿到 NPE。这个版本把视频相关的代码、配置、界面整体删除，只保留 PNG 序列。
> 需要视频代码时可以从 `out/v1.8.0/source` 取回。

### 删除

- 运行时：`VideoPlayerOverlay`、`VideoFrameSource`、`VideoInfo` 三个类，以及 `OverlayController`
  的多层视频渲染；现在只有图片序列一条管线（16 → 13 个源文件）。
- 配置：`video.*` 全部键。
- 界面：内容页视频卡片、预览页视频控件、视频上传/选择。
- 后端：`preview-video`、视频扩展名上传。

### 修复

- **立即预览帧数偏少**：`CanvasOverlay` 原来在每次稍微迟到时把时间轴重置成"现在 + 一帧"，
  误差累积；现在固定按 `startedAt + (index+1)*frameNanos` 排程，2 秒 60fps 实测接近 120 帧。
- **预览计时起点**：预览模式改为以"第一帧真正上屏"的时刻开始计 2 秒，同时 `run/last-run`
  记录实际帧数。
- **画面预览首屏慢**：新增 `preview-frames`，一条命令把整段序列复制到 `webroot/pv/` 并返回
  URL 数组，不再一帧一次命令（60 帧从 ~8 秒降到一次调用）。

---
## v1.8.0

### 新增

- **视频可以上传并选择**：内容页"视频文件"新增“上传视频”，支持 MP4 / WebM / MKV / MOV / M4V，
  上传后写入 `media/` 并自动选中。
- **画面预览支持视频**：当启用视频并选中文件时，预览页改为播放该视频（静音、按循环设置），
  下方的细节控件也切换为视频的缩放 / 不透明度 / 缩放方式。
- **立即预览时长可输入**：状态页的秒数改为数字输入框，保存到 `preview_ms`，和其他设置一样持久化。

### 调整

- **移除所有滑块**，帧率 / 缩放 / 不透明度 / 亮度 / 视频帧率 / 底色不透明度全部改为数字输入框。
- 关闭“启用图片序列”后，图片序列的子项（帧目录、帧率、循环、缩放方式、偏移、不透明度、亮度）全部收起；
  视频卡片同样只在启用视频时显示子项。
- 视频卡的“逐帧帧率”只在 playback=frames 时显示。

---
## v1.7.1

- 时序页的“底色不透明度”滑块同样改为默认收起、点击文字展开，和内容页保持一致。

---

## v1.7.0

### 新增

- **长按左上角图标**打开"原开机动画补丁"面板（默认完全隐藏）：显示当前补丁状态，并提供
  开启（循环 loop）/ 开启（重复 repeat）/ 撤销 / 重置记录。
- **滑块防误触**：所有带滑块的项默认收起，点击文字行才展开滑块，点击数值仍然弹出数字键盘手动输入；
  这样上下滚动时不会误碰滑块。
- 图标圆角改为 5px。

### 调整

- 状态页移除"原开机动画补丁"卡片；高级页移除"原动画路径""看门狗""补丁高级"，属性说明里也不再
  列出 `bootanim_*` 条目（补丁入口只保留长按图标）。
- 导出日志改为写入模块目录 `log/`（上一版已改，这一版去掉了遗留的 `webroot/preview.png`）。

### 修复

- 预览播放时出现"文件图标"或画面不刷新：每帧单独缓存为 `webroot/pv/<文件名>`，播放改为
  解码成功再换帧、并预取下一帧；已解码帧最多缓存 6 张。
- 静态资源版本号由构建脚本写入（`?v=<版本>`），发版后 WebView 不会继续用旧脚本。

---
## v1.6.1

### 修复

- **预览播放时画面不变、偶尔出现"文件图标"**：
  - 每一帧现在复制成 `webroot/pv/<原文件名>`（一帧一个文件），不再共用一个
    `preview.png`。之前播放时后一帧会覆盖正在加载的前一帧，WebView 读到半个文件就显示成
    破图（文件图标），或者画面停在某一帧不动。
  - 播放改为"解码完这一帧再显示下一帧"的顺序循环，并在显示当前帧时预取下一帧，
    不会再有几个加载互相抢同一个文件。
  - 图片先由独立的 `Image` 对象解码成功后才替换到画面上，任何一帧失败都保留上一帧，
    不会再闪出破图。
  - 已解码帧最多缓存 6 张，避免 60 帧全部解码占用内存。

### 说明

- `webroot/pv/` 是运行时生成的预览缓存（已加入 `.gitignore`），删除或重新预览会自动重建；
  它只在模块目录内，不占用媒体目录。

---
## v1.6.0

### 调整

- **状态页去掉"最近日志"卡片**，`webui json` 也不再返回日志数组（首屏更快）。
- **左上角图标改成正方形**（`border-radius: 0`），投影从蓝色改为中灰色。
- **导出日志**：不再调用系统文件管理，直接把日志复制到模块目录的 `log/` 文件夹并显示完整路径；
  按钮文字改为"导出日志"。
- **画面预览改为从 webroot 加载**：后端 `preview-frame` 把当前帧复制成
  `webroot/preview.<ext>`，页面用普通同源图片加载（带 `?v=` 防缓存）；原来的 base64
  方式保留为兜底，并加了 6 秒超时，避免命令桥卡住时界面一直"载入中"。
- 预览加载失败时会显示具体原因（`preview.frameError`），不再只显示"没有可用的图片帧"。

---
## v1.5.0

### 新增

- **模块图标与素材**：WebUI 顶栏改用 `素材/图标.png`；`media/sample` 换成 60 帧开机动画
  （512x512），用来实测帧率与刷新表现。
- **导出日志**：高级页的"完整日志"改为"导出到下载目录"，把日志复制到
  `/sdcard/Download/BootOverlay-<时间>.log` 并打开系统文件管理。
- **帧率等滑块可以点数字编辑**：点右侧数值弹出数字输入框（帧率、缩放、不透明度、亮度、视频帧率/不透明度）。
- **上次运行状态**：运行时退出时写 `run/last-run`，状态页显示"上次成功 · 245 帧 · 20.0 秒"，
  不再只看进程在不在而显示"待机"。
- **`image.brightness`**：0～200 的亮度，颜色矩阵实现（仅图片序列）。

### 修复

- **WebUI 首次打开很慢**：`webui json` 原本逐行 fork（60 行日志 = 60 次 sed，这台机器一次 fork 约 15ms），
  实测 15～19 秒；改成 awk 批量生成 + 缓存屏幕尺寸 + 补丁状态缓存后约 1 秒，补丁状态改为后台刷新。
- **AMOLED 主题看不清**：`html[data-theme='amoled']` 缺少文字/导航栏变量，回落到浅色配色；
  现在完整继承深色变量。
- **预览页不出图**：取帧路径重复拼了 `media/`，并且隐藏标签页里 `clientWidth=0` 导致尺寸为 0；
  改为百分比定位 + 打开标签页时按需加载。
- **立即预览时长不准**：`after_boot=time` 从"检测到原动画结束"的第一个 tick 开始计时（+200ms），
  实测 4000ms 请求跑了 4222ms；现在按 `bootEndedAt + after_boot_ms` 精确定时，实测 4012ms。
- 帧列表/媒体信息/配置解析全部改为单次 awk/stat，`frames` 从 8 秒降到 0.1 秒。

### 整理

- 工程目录从 `build/BootOverlay` 移到 `project/`，`build/` 只放工具链与临时文件，
  根目录加 `.gitignore`；版本快照仍在 `out/v<版本>/`（source + zip），可随时回滚。
- 运行时版本常量改为 1.5.0。

---
## v1.4.0

### 新增

- **WebUI 改版**：五个页面（状态 / 内容 / 预览 / 时序 / 高级），所有界面文案集中在
  `webroot/assets/strings.js`，改字不用动逻辑。
- **画面预览**：按真实屏幕比例模拟画布，加载当前帧目录的帧（可播放序列），拖动画面调整偏移，
  滑块调整缩放 / 不透明度 / 亮度，三种模拟背景（开机动画 / 纯黑 / 浅色）。
- **媒体管理**：新建帧目录、批量上传 PNG / JPG / WebP（分块 base64 写入，带进度）、删除目录、
  查看每个目录的帧数与体积。
- **一键应用并重启**：二次确认后调用 `svc power reboot`。
- **属性说明**：19 个关键属性都有 ⓘ 说明，高级页还有完整列表。
- 运行时新增 `image.brightness`（0～200%，颜色矩阵实现，只作用于图片序列）。
- `files/webui` 新增 `frames` / `frame` / `media-info` / `media-mkdir` / `media-delete` /
  `upload-begin|chunk|end|cancel` / `reboot`，全部做路径白名单与参数校验。

### 修复 / 清理

- 修复 WebUI 读取补丁状态时把 `patch.status` 当成数组解析的错误。
- 修复媒体路径归一化（不再出现 `media/media/...` 双前缀）。
- 清理运行时冗余：`SurfaceLayer.setBufferSize`、`SurfaceControlFactory` 的 show/hide 反射、
  `Props.is/getInt`、`Log.getLogFile`、`Config.getFile/getString`、`VideoInfo.ROTATION_NONE`、
  `FrameSource` 的 content 尺寸接口等。
- 关闭补丁时不再每次开机都打印"nothing to do"（没有状态文件就直接跳过）。

### 说明

- 上传通过模块管理器的命令桥（`ksu.exec`）传输，单块 96KB base64，写入 `media/<目录>/`。
- 预览是近似渲染，最终效果以真机开机画面为准；视频无法在网页里预览。

---
## v1.3.0

### 新增

- **WebUI**（`webroot/`，KernelSU / KernelSU Next / APatch 的模块界面）：参考 OhMyKeymint 的
  Miuix 视觉风格，用零依赖的 HTML + CSS + JS 重写，不引入任何 npm 包或构建步骤。
  - 四个页面：**状态**（运行状态、快捷预览、开机动画补丁、最近日志）、**内容**（图片序列 / 视频）、
    **时序**（启动时机、进入系统之后、图层底色）、**高级**（补丁路径与看门狗、模块开关、完整日志、关于）。
  - 所有控件直接读写 `config/overlay.conf`：开关、分段、滑块即改即存，数字/路径/颜色在
    `files/webui` 里做白名单校验，非法值会被拒绝并提示。
  - 补丁开关一键生成或撤销；`重新读取` 同步真实状态；`立即预览` 直接在手机上播放叠加层。
  - 深色 / 浅色 / AMOLED 三档主题，跟随系统并记住选择；没有命令桥的环境自动进入演示数据模式，
    方便在电脑浏览器里预览界面。
- **`files/webui`**：WebUI 的后端命令（`json` / `set` / `preview` / `patch` / `log`），
  全部参数校验后落到配置文件，不需要 WebUI 直接拼 shell。
- 安装包带上 `webroot/` 与 `files/webui`，权限由 `customize.sh` 统一设置。

### 说明

- WebUI 只读写模块目录里的文件；开机动画补丁依旧是"模块目录 + 管理器覆盖挂载"的方式，
  不会直接修改 `/system`、`/product` 等系统分区。
- `files/preview` 与 WebUI 的"立即预览"共用同一套逻辑，重启后才会走真正的开机时序。

---
## v1.2.0

### 新增

- **原开机动画时长补丁（可选，默认关闭）**：把系统自己的 `bootanimation.zip` 复制进模块目录、
  只改写 `desc.txt`，再通过 Magisk/KernelSU 的文件覆盖挂载到原路径；关掉开关或卸载模块即恢复原样。
  - `bootanim_patch=1` + `bootanim_patch_mode=loop`：`desc.txt` 改为 `p 0 0 part`，
    原动画会一直循环到系统通知退出，可消除"原动画播完 → 桌面出现"之间的黑屏间隙。
  - `bootanim_patch_mode=repeat` + `bootanim_repeat=N`：改为 `p N 0 part`，原动画重复 N 次。
  - 路径自动探测（也支持 `bootanim_zip=` 写死）：优先用上次开机实测到的路径，再按
    `/product/media → /system/media → /oem/media → /system_ext/media → /vendor/media` 查找。
  - 生成后会校验条目数量、每个条目的 CRC/大小以及 `desc.txt` 回读内容，失败就删除并报错。
  - **看门狗**：开启补丁后，如果系统已 `boot_completed` 但动画还在跑超过 `bootanim_watchdog_ms`，
    先 `setprop service.bootanim.exit 1`，5 秒后仍未退出则杀掉 bootanimation 进程，避免卡在开机动画。
- **`files/bootanim-patch`** 工具：`status` / `enable loop` / `enable repeat N` / `generate` /
  `disable` / `remove` / `reset`，改完重启生效。`disable` 只删补丁文件（保留原始 desc.txt 记录，
  方便同一开机内切换模式）；`reset` 连原始记录一起清掉，系统升级换过动画后可以用它重新读取。
- 原始 `desc.txt` 会单独保存一份基准（`run/bootanim-patch.orig-desc`）。因为补丁挂载后原文件被遮住，
  没有这份基准就没法再改模式（例如从 loop 切到 repeat）。
- 日志里的版本号改为读取 `module.prop`（v1.1.0 的 jar 里写死 1.0.0，容易和模块版本对不上）。

### 实测结论（Android 16 / HyperOS，1220×2712）

- 系统原动画 `desc.txt` = `p 1 0 part0`（301 帧 @30fps ≈ 10.03s），播完进程自己退出；
  从动画结束到桌面亮屏约有 2s 黑屏。
- `desc.txt` 语义实测：`p 0` = 循环到退出信号，`p 1` = 播一次后退出，`c` 不循环。
- 原动画进程实际读取的 zip 可以通过 `/proc/<pid>/maps` 看到（这台机器是
  `/product/media/bootanimation.zip`），补丁的自动探测就用这个来源。

### 限制

- 补丁会在 `/data` 多占一份原动画（这台机器约 32MB）；`disable` 会删除。
- 只支持 `/system`、`/product`、`/system_ext`、`/vendor`、`/oem` 下的 `media/bootanimation.zip`；
  主题类动画（如厂商主题目录）不会强行改写，日志会说明原因。
- 补丁作用范围是"系统动画本身"，与叠加层互不影响，可以同时使用。

---
## v1.1.0

### 修复

- **内容没有对准屏幕中心**：Android 14+ 移除了 `SurfaceControl.getPhysicalDisplayIds()` /
  `getDisplayConfigs()`，只剩 `getDynamicDisplayInfo(long physicalDisplayId)`，并且必须传入真实的
  物理 display id（传 0 拿不到数据）。v1.0.0 查询失败后回落到硬编码的 1080x2400，在 1220x2712 的机器上
  内容就按 1080x2400 居中，看起来偏左上。现在 launcher 从 `dumpsys SurfaceFlinger --display-id` 取出
  id 传给运行时，并按「配置里的 fallback → DRM modes → fb0」兜底；在 1220x2712 真机上实测，光环包围盒
  中心与屏幕中心偏差 < 2px。
- `image.fps` 上限从 60 放宽到 240。
- 日志里会明确写出屏幕尺寸来自哪个来源（display id / token / displayConfigs / launcher / 配置），
  便于排查。
- 模块目录改为按脚本自身路径解析，不再写死 `/data/adb/modules/bootoverlay`。

### 新增

- **`after_boot=stop|finish|time|frames`**：原开机动画结束（系统开始进桌面）之后叠加层的行为。
  - `stop`：立即收起（v1.0.0 的行为）
  - `finish`：继续播放，直到当前图片序列/视频播放完毕（新的默认值，建议配合 `image.loop=0`）
  - `time`：继续播放 `after_boot_ms` 毫秒
  - `frames`：继续播放 `after_boot_frames` 帧
- `after_boot_ms`（默认 3000）与 `after_boot_frames`（默认 60）。`finish` 遇到循环播放时用
  `after_boot_ms` 当上限，避免一直盖住桌面。
- **`background_color`**：叠加层底色（`#AARRGGBB` / `#RRGGBB`，默认全透明）。配合 `after_boot`
  可以把整块屏幕"卡住"成自定义开机画面，正好盖住开机动画结束后到桌面出现之间的黑屏间隙。
- **`files/preview`**：已开机状态下直接预览叠加效果，不用重启：
  `su -c 'sh /data/adb/modules/bootoverlay/files/preview 8000'`。
  运行时新增 `--preview` 参数，会跳过所有开机时序判断。
- 覆盖安装时保留已有的 `config/overlay.conf` 与 `media/`，不用重新配置。

### 兼容

- 旧配置里的 `stop_on_boot_complete` 仍可读取，等价于 `after_boot=stop`（日志会提示）。

---
## v1.0.0

首个版本，目标是"在原生开机动画之上叠加自定义动画"，不安装任何 APK。

### 新增

- 叠加渲染：通过 `app_process` 执行 dex 运行时（`files/runtime/overlay.jar`），直接向
  SurfaceFlinger 申请一个位于开机动画之上的图层，PNG 的透明通道会被保留。
- 图片序列：目录内的 png / jpg / webp 按"自然顺序"播放，支持循环、帧率、缩放、偏移、透明度。
- 视频：MP4 默认用系统播放器（硬件解码、画面流畅），失败时自动回退到逐帧解码；
  也可以直接配置 `video.mode=frames` 强制走兼容性更好的逐帧模式。
- 分层：视频层在下、图片层在上，两者可以同时启用。
- 时序：默认等待原生开机动画真正开始后再显示，开机动画结束时自动收起，可选停留时间
  （`hold_ms`）与总时长上限（`max_duration_ms`），另有 5 分钟内部安全上限。
- 启动脚本：`post-fs-data.sh` 通过多 ABI 原生守护程序（arm64-v8a / armeabi-v7a / x86_64 / x86）
  在后台启动，不会拖慢开机；`service.sh` 负责诊断和一次受保护的重试。
- 配置：`config/overlay.conf`，安装时用 `wm size` 自动写入兜底分辨率。
- 日志：`/data/local/tmp/bootoverlay.log`，每次开机轮换为 `.old`。
- 示例内容：20 帧示例动画，安装后立刻能看到叠加效果。

### 构建与测试

- `tools/build.ps1`（Windows）与 `tools/build.sh`（Linux / macOS / WSL / Termux）两套入口，
  参数与产物完全一致；两者都会先跑主机侧单元测试（配置解析、几何计算、自然排序、日志）。
- `tools/package.py` 生成确定性 ZIP：固定时间戳、固定排序，并写入正确的 Unix 权限位。
- `native/daemonize.c` 的 fork / setsid / 日志重定向 / exec 行为已在 Linux 主机上实测。

### 已知限制

- 本版本尚未在真实手机上做开机验证，首个版本请先在可恢复（fastboot / 恢复模式可用）的设备上测试。
- MP4 没有透明通道：需要"透出原生动画"时请用 PNG 序列，或把 `video.alpha` 调低。
- 带旋转元数据（90°/270°）的 MP4 在部分机型上可能出现方向不对，建议使用正向视频。
- 视频的音轨默认静音（`video.mute=1`）：开机早期音频服务可能尚未就绪。
