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

## 环境

- Android 8.0 及以上
- （真机实测 Android 16 / HyperOS，1220×2712，设备代号peridot）
- 已安装 Magisk / KernelSU / APatch 之一
- 开机动画位于 `system/product/media`、`system/media`、`oem/media` 等标准位置（补丁只支持这些目录）

## 安装

1. 下载 `release/BootOverlay-v1.0.0.zip`
2. 在模块管理器里刷入，重启手机
3. 默认会播放模块自带的 60 帧示例动画（`media/sample`）
4. 可以用 WebUI 换成自己的动画序列

## 使用

### WebUI

| 页面 | 内容                                                  |
|---|---|
| 状态 | 运行状态、上次运行帧数/时长、立即预览（秒数可输入）、重新读取、重启手机                |
| 内容 | 图片序列开关、帧目录、帧率、循环、缩放方式、偏移、不透明度、亮度、媒体管理（新建目录、上传图片、删除） |
| 预览 | 按真实屏幕比例显示效果，可拖动改位置、数字调缩放/透明度/亮度，三种模拟背景              |
| 时序 | 等待开机动画/超时、`after_boot` 四种模式、继续时长/帧数、停留、最长显示、硬件画布、底色 |
| 高级 | 模块总开关、详细日志、分辨率、导出日志、属性说明、关于                         |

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

## 构建

需要 JDK 17、Android SDK `android.jar`（API 34）、`d8`、Android NDK：

```powershell
$env:JAVA_HOME="..."; $env:ANDROID_JAR="..."; $env:D8_JAR="..."; $env:ANDROID_NDK_HOME="..."
pwsh tools/build.ps1
```

产物在 `dist/BootOverlay-v1.0.0.zip`；`tools/tests/` 里有主机单测和安装/启动脚本工具

## 已知限制

- **视频素材不支持**：`MediaPlayer` / `MediaMetadataRetriever` 需要 Android `Context`，`app_process` 环境拿不到（会抛弃 NPE），因此视频相关代码已移除。视频预览只在电脑浏览器里有意义

- 个别机型开机早期 GPU 未就绪时需要将 `hardware_canvas` 设置为 `0` 
也就是webui中的`硬件加速画布`

## 许可

见 [LICENSE](LICENSE)；第三方参考与致谢见 [CREDITS.md](CREDITS.md)。
