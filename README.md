# BootOverlay

在手机原生开机动画之上，叠加一段自定义的 PNG 序列。以 Magisk / KernelSU / APatch 模块的形式运行，开机时由 `app_process` 启动一个 Java 运行时，直接在上面创建一层 Surface 来绘制画面

## ⚠️ 使用前必读

> 本项目中的**原开机动画补丁**选项**还没有经过完整测试**，可能存在未知问题。
>
> - 此选项设计初衷是为了更好的控制开机动画的时长
>   若出现问题可能卡在开机动画或黑屏，需要能进需要自行关闭模块进行救砖


## 特性

- **图片序列叠加**：支持 PNG / JPG / WebP（带透明通道），按文件名自然顺序播放
- **完整的位置控制**：缩放方式（完整 / 铺满 / 拉伸 / 原始）、额外缩放、水平/垂直偏移、不透明度、亮度
- **时序控制**：等待开机动画真正开始；原动画结束后可选「立即收起 / 播完 / 按时长 / 按帧数」，另有收起前停留、最长显示时间、5 分钟上限
- **WebUI**：KernelSU / APatch 里直接打开模块界面，五个页面（状态 / 内容 / 预览 / 时序 / 高级），支持上传图片、画面预览（可拖动调位置）、立即预览、导出日志、浅色/深色/AMOLED 主题
- **原开机动画补丁（可选）**：长按 WebUI 左上角图标打开，把系统 bootanimation.zip 复制进模块目录并只改写 `desc.txt`，通过模块的覆盖挂载生效，**不修改 `/system`、`/product`**
- **自动日志清理**：运行日志超过 512 KB 自动轮转为 `.old`；导出的日志只保留最新 10 个
- **兼容系统开机动画包**：直接播放标准 `bootanimation.zip`（解析 `desc.txt` 的分辨率/帧率/`p`、`c` 分区/重复次数，按 `part0`、`part1`… 顺序播放）
- **动画播放列表**：多段动画按顺序排好，逐段设置「开机同时 / 开机后等待 N 毫秒」开始、播多久后衔接下一段；WebUI 内容页可直接排序、编辑和上传

## 环境

- Android 8.0 及以上
- 现已测试设备
```
Android 16 / HyperOS 3，1220x2712，设备代号peridot / 红米turbo3
Android 17 / HyperOS 4，1220x2712，设备代号peridot / 红米turbo3
Android 16 / lineage 23，720x1280，设备代号G8441 / 索尼 Xperia XZ1 Compact
Android 15 / OriginOS 5，2640x1216，设备代号V2419A / vivo X200 Pro mini
```
- 已安装 Magisk / KernelSU / APatch 之一

## 安装

1. 在下载[release](https://github.com/qingruimiao233/bootoverlay/releases)模块
2. 在模块管理器里刷入，重启手机
3. 默认会播放模块自带的 60 帧示例动画（`media/sample`）
4. 可以用 WebUI 换成自己的动画序列

## 使用

### WebUI

| 页面 | 内容                                                  |
|---|---|
| 状态 | 运行状态、上次运行帧数/时长、立即预览（秒数可输入）、重新读取、重启手机                |
| 内容 | 内容来源（图片序列 / 动画序列）、帧目录、帧率、循环、缩放方式、偏移、不透明度、亮度、动画播放列表、媒体管理 |
| 预览 | 按真实屏幕比例显示效果，可拖动改位置、数字调缩放/透明度/亮度，三种模拟背景              |
| 时序 | 等待开机动画/超时、`after_boot` 四种模式、继续时长/帧数、停留、最长显示、硬件画布、底色 |
| 高级 | 模块总开关、详细日志、分辨率、导出日志、属性说明、关于                         |

## WebUI截图

| 状态 | 内容 | 播放序列编辑菜单 |
| :---: | :---: | :---: |
| <img src="素材/截图/状态.jpg" width="100"> | <img src="素材/截图/内容.jpg" width="50"> | <img src="素材/截图/播放序列编辑菜单.jpg" width="100"> |

| 预览 | 时序 | 高级 |
| :---: | :---: | :---: |
| <img src="素材/截图/预览.jpg" width="50"> | <img src="素材/截图/时序.jpg" width="100"> | <img src="素材/截图/高级.jpg" width="50"> |

### 预览

「预览」页顶部的**预览内容**可以选择：

- **图片序列**：默认，按「内容」页的帧目录；
- **播放列表里的任意一段**：单独预览某段动画（包括 bootanimation.zip）；
- **全部序列**：按列表顺序依次播放，遇到“显示时长”会被截断，接着播下一段
  （预览会跳过“开机后等待 N 毫秒”的延迟）。

### 动画播放列表

WebUI「内容」页的**动画播放列表**卡片：

1. 打开「启用播放列表」；
2. 点「添加动画」选中一段动画（已有的 `media/*.zip` 或图片序列目录），或点「上传动画 zip」；
3. 列表按从上到下的顺序播放，每行 ↑ / ↓ 调整顺序、✎ 编辑、✕ 删除；
4. 点 ✎ 可以设置：
   - **开始时机**：`开机同时`（叠加层一出现就开始）或 `开机后`（原开机动画结束后等待 N 毫秒）；
   - **显示时长**：`0` = 播完整个动画；大于 0 = 播放这么多毫秒后切到下一项。

列表保存在 `config/playlist.conf`，一行一段：

```
# 来源|开始方式|等待毫秒|最长显示毫秒|循环到开机完成(可选)
media/anim1.zip|boot|0|0|1
media/anim2.zip|prev|500|0|0
media/sample|prev|0|8000|0
```

- 开始方式：`boot` = 开机同时（只建议第一项用）、`after` = 原动画结束后等待 N 毫秒
  （只建议第一项用）、`prev` = 上一项播完后等待 N 毫秒（第二项起用这个）；
- 最长显示毫秒：`0` = 播完就切；大于 0 时最多显示这么久，动画提前播完会停在最后一帧等满；
- 第 5 列写 `1` 表示这一段一直循环，等手机进入系统后完成当前循环再切到下一段
  （和安卓原生 bootanimation 里 `p 0` 的行为一致）。

- 来源可以是 `media/xxx.zip`（bootanimation.zip）或 `media/目录`（PNG 序列）；
- 播放列表模式下 `after_boot` 定时器自动停用，由列表自己控制时间；
- 每段动画沿用「图片序列」里的缩放方式、额外缩放、偏移、不透明度和亮度。

### 兼容 bootanimation.zip

把任意标准的 `bootanimation.zip` 放进 `media/`，在播放列表里选中即可，不需要解压：

- `desc.txt` 第一行 `宽 高 帧率` 决定播放速度；
- 后续每行 `p|c 重复次数 暂停秒数 part目录`；`p 0` 会一直循环，直到被下一段或显示时长截断；
- 每个 `partN/` 里的图片按文件名自然顺序播放（`2` 在 `10` 前面）；
- 帧率优先使用 `desc.txt` 里的值；图片序列目录使用「帧率」设置。

### 配置

所有配置都在 `config/overlay.conf`，改完重启生效。常用项：

| 键                                                   | 说明                                           |
| --------------------------------------------------- | -------------------------------------------- |
| `image.enabled`                                     | 是否播放图片序列                                     |
| `image.dir`                                         | 帧目录（相对模块目录或绝对路径）                             |
| `image.fps`                                         | 帧率 1~240                                     |
| `image.fit`                                         | `contain` / `cover` / `stretch` / `original` |
| `image.scale` / `image.offset_x` / `image.offset_y` | 缩放百分比与像素偏移                                   |
| `image.alpha` / `image.brightness`                  | 不透明度 0~100、亮度 0~200                          |
| `image.decode_threads`                              | 解码线程数，0=自动（8 核 4 个，4~7 核 2 个）            |
| `image.rgb565`                                      | 1=用 RGB_565 解码（更快更省内存，但会丢透明通道）           |
| `playlist.enabled`                                  | 1=按 `config/playlist.conf` 从上到下依次播放           |
| `playlist.file`                                     | 播放列表文件（默认 `config/playlist.conf`）             |
| `after_boot`                                        | `stop` / `finish` / `time` / `frames`        |
| `after_boot_ms` / `after_boot_frames`               | 继续显示时长 / 帧数                                  |
| `hold_ms` / `max_duration_ms`                       | 收起前停留、最长显示（0 不限）                             |
| `hardware_canvas`                                   | 1=GPU 画布（更高帧率），个别机型开机早期 GPU 未就绪时改 0          |
| `background_color`                                  | `#AARRGGBB` 底色                               |
| `preview_ms`                                        | WebUI「立即预览」的默认秒数                             |

### 日志

- 运行日志：`<模块目录>/log/bootoverlay.log`（首次运行自动创建）
- 超过 512 KB 时自动轮转为 `bootoverlay.log.old`（只保留一份）
- 高级页「导出日志」会复制成 `log/BootOverlay-<时间>.log`，只保留最新 **10** 个
- 打开「详细日志」会输出更详细的帧率、补丁、Surface 信息

## 原开机动画补丁（实验性）

> ⚠️ **该项目还没有得到完整测试**
> 补丁入口默认隐藏：**长按左上角图标**才会弹出「原开机动画补丁」面板
>  开机动画位于 `system/product/media`、`system/media`、`oem/media` 等标准位置（补丁只支持这些目录）

### 这个东西是我想自定义动画时长弄的目前还没弄好

系统自带的开机动画播放完就退出，到桌面出现之前往往有一段黑屏。这个补丁把系统的
`bootanimation.zip` 复制进模块目录，**改写其中的 `desc.txt`**，再通过模块管理器的
文件覆盖挂载生效：

- `loop`：把 `desc.txt` 改成 `p 0 0 part0`，让原动画一直循环，直到系统通知它退出，
  可以消除"动画播完 → 桌面出现"之间的黑屏；
- `repeat N`：改成 `p N 0 part0`，原动画重复 N 次后退出，时长确定。

### 现状

补丁的 `loop` 模式在本机（Android 16 / HyperOS）验证过能消除黑屏，`repeat` 模式只做过
逻辑验证；**不同厂商的 bootanimation 实现差异较大，本项目还没有覆盖足够多的机型**

## 目录结构

```
module/     模块本体（module.prop、启动脚本、files/、webroot/、config/、media/）
runtime/    Java 运行时源码（app_process 入口）
native/     守护进程 helper（daemonize，4 个 ABI）
tools/      构建与测试脚本
素材/       图标与示例动画的原始素材
docs/       文案总表（WebUI 所有文字）
```

### 转成 WebP（降低解码压力）

「高级 → 格式转换（PNG → WebP）」可以选中一个帧目录，把它批量转成 WebP：

- 输出写在同级目录 `<目录名>_webp`，**不改动原始 PNG**；
- 转换在后台进行，页面会显示进度，完成后可以一键切换动画来源；
- 内置 60 帧示例：PNG 964 KB → WebP 484 KB，解码时间也明显下降。

## 构建

不需要 Gradle、不需要 Android Studio 工程：脚本只调用 `javac`、`java`（跑 d8）、`clang`
和 Python，把源码打包成一个可刷入的 zip。

### 需要的工具

| 工具 | 版本 | 用途 |
|---|---|---|
| JDK | 17 | 编译 `runtime/src` 里的 Java 运行时 |
| Android SDK Platform | API 34 | 只需要其中的 `android.jar` 作为编译类路径 |
| d8 | Android SDK build-tools 34 | 把 `.class` 转成 `classes.dex` |
| Android NDK | r27（自带 clang） | 编译 `native/daemonize.c` 的四个 ABI |
| Python | 3.8+ | 打包 zip（`tools/package.py`） |

### Windows（PowerShell）

```powershell
cd D:\path\to\bootoverlay

$env:JAVA_HOME        = "C:\path\to\jdk-17"
$env:ANDROID_JAR      = "C:\path\to\platforms\android-34\android.jar"
$env:D8_JAR           = "C:\path\to\build-tools\34.0.0\lib\d8.jar"
$env:ANDROID_NDK_HOME = "C:\path\to\android-ndk-r27d"

pwsh tools/build.ps1
```

`tools/build.ps1` 支持的参数：

| 参数 | 作用 |
|---|---|
| `-DistDir <目录>` | 指定 zip 输出目录（默认 `dist`） |
| `-SkipTests` | 跳过主机单测，只打包 |
| `-KeepStage` | 保留 `build/stage` 暂存目录，方便检查打包内容 |

### Linux / macOS

```bash
export JAVA_HOME=/path/to/jdk-17
export ANDROID_JAR=/path/to/android-34/android.jar
export D8_JAR=/path/to/build-tools/34.0.0/lib/d8.jar
export ANDROID_NDK_HOME=/path/to/android-ndk-r27d

bash tools/build.sh
```

### 在 VS Code 里构建

1. 用 VS Code 打开仓库根目录（有 `README.md` 的那一层）。
2. 打开终端（`Ctrl+``），先按上面的方式设置 4 个环境变量（Windows 用的是 `$env:XXX`）。
3. 运行 `pwsh tools/build.ps1`，或者右键 `tools/build.ps1` → **Run with PowerShell**。

环境变量只在当前终端窗口有效，关掉终端后要重新设置；想省事可以把它写进 PowerShell
的 `$PROFILE`，或者在本机建一个只给自己用的构建脚本。

### 产物

| 路径 | 内容 |
|---|---|
| `dist/BootOverlay-v1.0.0.zip` | 可刷入的模块包（发布用） |
| `build/artifacts/overlay.jar` | 运行时的 dex jar |
| `build/native/daemonize.*` | 4 个 ABI 的守护进程 helper |
| `build/stage/` | 打包暂存目录（`-KeepStage` 才保留） |

构建顺序：`javac` → 主机单测 → `d8` → `clang`（4 ABI）→ 复制 `module/` 到暂存目录 →
`tools/package.py` 生成确定性 zip。`build/` 和 `dist/` 都已在 `.gitignore` 里，不会进仓库。

### 测试

```bash
bash tools/tests/launcher-harness.sh .        # 启动脚本
bash tools/tests/customize-harness.sh <解压后的模块目录>  # 安装脚本
```

## 已知限制## 已知限制

- **视频素材不支持**：`MediaPlayer` / `MediaMetadataRetriever` 需要 Android `Context`，`app_process` 环境拿不到（会抛弃 NPE），因此视频相关代码已移除。视频预览只在电脑浏览器里有意义

- 个别机型开机早期 GPU 未就绪时需要将 `hardware_canvas` 设置为 `0` 
也就是webui中的`硬件加速画布`

## 许可

见 [LICENSE](LICENSE)；第三方参考与致谢见 [CREDITS.md](CREDITS.md)。
