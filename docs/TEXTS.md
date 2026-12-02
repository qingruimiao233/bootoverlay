# BootOverlay WebUI 文案总表

所有界面文字都在 `module/webroot/assets/strings.js`，改那一份文件即可；
本表由脚本从该文件生成，只用于核对措辞。

## 通用信息（app）

| 键 | 文本 |
| --- | --- |
| `app.name` | BootOverlay |
| `app.screenUnknown` | 分辨率未知 |
| `app.versionUnknown` | 版本未知 |

## 底部标签（tabs）

| 键 | 文本 |
| --- | --- |
| `tabs.home` | 状态 |
| `tabs.content` | 内容 |
| `tabs.preview` | 预览 |
| `tabs.timing` | 时序 |
| `tabs.advanced` | 高级 |

## 通用按钮/提示（common）

| 键 | 文本 |
| --- | --- |
| `common.cancel` | 取消 |
| `common.refresh` | 刷新 |
| `common.empty` | （空） |
| `common.saveOk` | 已保存 |
| `common.saveFailed` | 保存失败 |
| `common.readFailed` | 读取失败 |
| `common.demo` | 演示模式 |
| `common.demoToast` | 未检测到模块命令桥，当前为演示数据 |
| `common.seconds` | 秒 |
| `common.confirm` | 确定 |
| `common.delete` | 删除 |
| `common.deleting` | 删除中… |
| `common.uploading` | 上传中 |
| `common.uploadDone` | 上传完成 |
| `common.uploadFailed` | 上传失败 |
| `common.invalidName` | 名称只能包含字母、数字、下划线和点 |

## 状态页（home）

| 键 | 文本 |
| --- | --- |
| `home.heroTitle` | 开机动画叠加 |
| `home.heroSub` | 在原开机动画之上渲染 PNG 序列 |
| `home.labelScreen` | 屏幕 |
| `home.labelImage` | 图片 |
| `home.chipRunning` | 就绪 |
| `home.chipIdle` | 待机 |
| `home.chipLastOk` | 上次成功 |
| `home.chipFailed` | 上次未播放 |
| `home.chipSkipped` | 已跳过 |
| `home.metaOff` | 关闭 |
| `home.metaUnset` | 未设置 |
| `home.lastRun` | 上次运行：{frames} 帧 · {duration} · {time} |
| `home.lastPreview` | 上次预览：{frames} 帧 · {duration} · {time} |
| `home.lastRunFailed` | 上次运行：{reason} |
| `home.lastRunNone` | 还没有运行记录 |
| `home.quickTitle` | 快捷操作 |
| `home.previewLabel` | 立即预览 |
| `home.previewHint` | 在当前系统上播放一次叠加层，不需要重启 |
| `home.previewButton` | 播放 |
| `home.reloadLabel` | 重新读取 |
| `home.reloadHint` | 从模块重新载入配置与状态 |
| `home.reloadButton` | 刷新 |
| `home.rebootLabel` | 重启生效 |
| `home.rebootHint` | 配置已即时保存，重启后按当前配置播放 |
| `home.rebootButton` | 重启手机 |
| `home.rebootConfirmTitle` | 确认重启 |
| `home.rebootConfirmBody` | 手机将立即重启，开机时应用当前配置。是否继续？ |
| `home.rebooting` | 正在重启… |
| `home.patchTitle` | 原开机动画补丁 |
| `home.patchAsk` | 是否要开启动画补丁？ |
| `home.patchWarning` | ⚠️ 该项目还没有完整测试，此功能仅建议有救砖基础的人使用。 |
| `home.patchEnableLoop` | 开启（循环 loop） |
| `home.patchEnableRepeat` | 开启（重复 repeat） |
| `home.patchDisable` | 撤销 |
| `home.patchReset` | 重置记录 |

## 内容页（content）

| 键 | 文本 |
| --- | --- |
| `content.imageTitle` | 图片序列 |
| `content.imageEnable` | 启用图片序列 |
| `content.imageEnableHint` | PNG / JPG / WebP，支持透明通道 |
| `content.imageDir` | 帧目录 |
| `content.imagePick` | 选择 |
| `content.imageFps` | 帧率 |
| `content.imageFpsHint` | 超过屏幕刷新率没有意义，建议 10～30 |
| `content.imageLoop` | 循环播放 |
| `content.imageLoopHint` | 关闭后停在最后一帧 |
| `content.imageFit` | 缩放方式 |
| `content.fitContain` | 完整 |
| `content.fitCover` | 铺满 |
| `content.fitStretch` | 拉伸 |
| `content.fitOriginal` | 原始 |
| `content.imageScale` | 额外缩放 |
| `content.imageScaleHint` | 相对 fit 结果再缩放，100 表示不缩放 |
| `content.imageOffsetX` | 水平偏移 |
| `content.imageOffsetXHint` | 像素，负值向左 |
| `content.imageOffsetY` | 垂直偏移 |
| `content.imageOffsetYHint` | 像素，负值向上 |
| `content.imageAlpha` | 不透明度 |
| `content.imageAlphaHint` | 0 完全透明，100 不透明 |
| `content.imageBrightness` | 亮度 |
| `content.imageBrightnessHint` | 100 为原图，越低越暗（仅图片序列） |
| `content.mediaTitle` | 媒体管理 |
| `content.mediaDirs` | 帧目录 |
| `content.mediaNewDir` | 新建序列目录 |
| `content.mediaNewDirPlaceholder` | 例如 my_anim |
| `content.mediaCreate` | 新建 |
| `content.mediaUpload` | 上传图片 |
| `content.mediaUploadHint` | 可多选 PNG / JPG / WebP，写入当前帧目录并按文件名排序 |
| `content.mediaUploadTarget` | 写入目录 |
| `content.mediaDeleteConfirmTitle` | 删除目录 |
| `content.mediaDeleteConfirmBody` | 将删除 {name} 及其中的 {count} 个文件，是否继续？ |
| `content.mediaFrames` | {count} 帧 |
| `content.mediaNone` | 还没有自定义目录 |
| `content.playlistTitle` | 动画播放列表 |
| `content.playlistEnable` | 启用播放列表 |
| `content.playlistEnableHint` | 按下面的顺序从上到下依次播放；缩放/偏移等仍按“图片序列”里的设置 |
| `content.playlistEmpty` | 列表为空，点“添加动画”选择一段动画 |
| `content.playlistHint` | 支持标准 bootanimation.zip（desc.txt + part 分区）和 PNG 序列目录 |
| `content.playlistAdd` | 添加动画 |
| `content.playlistUpload` | 上传动画 zip |
| `content.playlistSourceTitle` | 选择动画 |
| `content.playlistSourceZip` | 压缩包 |
| `content.playlistSourceDir` | 图片序列 |
| `content.playlistItemBoot` | 开机同时 |
| `content.playlistItemAfter` | 开机后等待 {ms} 毫秒 |
| `content.playlistItemFull` | 播完 |
| `content.playlistItemDuration` | 播 {ms} 毫秒 |
| `content.playlistMoveUp` | 上移 |
| `content.playlistMoveDown` | 下移 |
| `content.playlistEdit` | 编辑 |
| `content.playlistDelete` | 删除 |
| `content.playlistDeleteConfirm` | 把这一段动画从播放列表里移除？ |
| `content.playlistEditorTitle` | 编辑动画 |
| `content.playlistStart` | 开始时机 |
| `content.playlistStartBoot` | 开机同时 |
| `content.playlistStartAfter` | 开机后 |
| `content.playlistDelay` | 等待时长（毫秒） |
| `content.playlistDuration` | 显示时长（毫秒） |
| `content.playlistDurationHint` | 0 表示播完整个动画再切到下一项 |
| `content.playlistSave` | 保存 |
| `content.playlistSaved` | 播放列表已保存 |
| `content.playlistSaveFailed` | 播放列表保存失败 |
| `content.playlistPreview` | 预览 |

## 预览页（preview）

| 键 | 文本 |
| --- | --- |
| `preview.sourceTitle` | 预览内容 |
| `preview.sourceLabel` | 当前预览 |
| `preview.sourcePick` | 选择 |
| `preview.sourceHint` | 可以预览图片序列、播放列表里的任意一段，或按列表顺序全部播放（跳过“开机后等待”的延迟） |
| `preview.sourceImage` | 图片序列（{dir}） |
| `preview.sourceItem` | {source} |
| `preview.sourceAll` | 全部序列（{count} 段） |
| `preview.sourceEmpty` | 播放列表为空，请先在“内容”页添加动画 |
| `preview.seqInfo` | {label} · {count} 帧 · {fps} fps |
| `preview.title` | 画面预览 |
| `preview.hint` | 拖动画面调整位置；用滑块调整缩放、不透明度与亮度。这里的预览是近似效果，最终以开机实际画面为准。 |
| `preview.play` | 播放序列 |
| `preview.stop` | 停止播放 |
| `preview.reset` | 重置位置与缩放 |
| `preview.frameInfo` | 共 {count} 帧，当前第 {index} 帧 |
| `preview.noFrames` | 这个目录里没有可用的图片帧 |
| `preview.noDir` | 还没有可预览的目录 |
| `preview.loading` | 正在载入帧… |
| `preview.frameError` | 这一帧读不出来：{error} |
| `preview.background` | 模拟背景 |
| `preview.backgroundBoot` | 开机动画 |
| `preview.backgroundBlack` | 纯黑 |
| `preview.backgroundLight` | 浅色 |

## 时序页（timing）

| 键 | 文本 |
| --- | --- |
| `timing.startTitle` | 启动时机 |
| `timing.waitBoot` | 等待开机动画 |
| `timing.waitBootHint` | 原动画启动后进行叠加 |
| `timing.waitTimeout` | 等待动画超时 |
| `timing.waitTimeoutHint` | 超时后仍然尝试叠加，单位毫秒 |
| `timing.sfTimeout` | 等待 SurfaceFlinger |
| `timing.sfTimeoutHint` | 毫秒，超时会放弃本次叠加 |
| `timing.afterTitle` | 进入系统之后 |
| `timing.afterBehavior` | 行为 |
| `timing.afterStop` | 立即收起 |
| `timing.afterFinish` | 播完 |
| `timing.afterTime` | 按时长 |
| `timing.afterFrames` | 按帧数 |
| `timing.afterMs` | 继续显示时长 |
| `timing.afterMsHint` | 毫秒；finish 模式下作为上限 |
| `timing.afterFramesCount` | 继续播放帧数 |
| `timing.afterFramesHint` | 从原动画消失那一刻开始计数 |
| `timing.holdMs` | 收起前停留 |
| `timing.holdMsHint` | 毫秒，用来盖住黑屏间隙 |
| `timing.maxDuration` | 最长显示时间 |
| `timing.maxDurationHint` | 毫秒，0 表示不限制（内部仍有 5 分钟上限） |
| `timing.layerTitle` | 图层 |
| `timing.hardwareCanvas` | 硬件加速画布 |
| `timing.hardwareCanvasHint` | 个别机型开机早期 GPU 未就绪，请自行测试 |
| `timing.background` | 底色 |
| `timing.backgroundHint` | 整屏不透明可以盖住桌面过渡 |
| `timing.backgroundTransparent` | 透明 |
| `timing.backgroundAlpha` | 底色不透明度 |
| `timing.backgroundAlphaHint` | 0 全透明，255 不透明 |

## 高级页（advanced）

| 键 | 文本 |
| --- | --- |
| `advanced.moduleTitle` | 模块 |
| `advanced.enabled` | 总开关 |
| `advanced.enabledHint` | 关闭后开机不再叠加 |
| `advanced.debug` | 详细日志 |
| `advanced.debugHint` | 排查问题时打开，日志写在模块目录的 log/bootoverlay.log |
| `advanced.fallbackW` | 分辨率（宽） |
| `advanced.fallbackWHint` | 一般由安装脚本写入真实值 |
| `advanced.fallbackH` | 分辨率（高） |
| `advanced.helpTitle` | 属性说明 |
| `advanced.helpHint` | 点击每一项查看详细说明 |
| `advanced.exportTitle` | 导出日志 |
| `advanced.exportHint` | 把运行日志复制到模块目录的 log 文件夹 |
| `advanced.exportButton` | 导出日志 |
| `advanced.exportOk` | 已导出：{path} |
| `advanced.exportLast` | 上次导出：{path} |
| `advanced.exportFailed` | 导出失败 |
| `advanced.exportSource` | 日志文件：{path} |
| `advanced.aboutTitle` | 关于 |
| `advanced.aboutVersion` | 版本 |
| `advanced.aboutDir` | 模块目录 |
| `advanced.aboutFoot` | 配置直接写入 config/overlay.conf，修改即时保存（开机时生效）。WebUI 通过模块管理器提供的命令桥读写文件。 |

## 属性说明（help）

### `help.playlist.enabled`

**标题**：播放列表（playlist.enabled）

**正文**：

```
开启后按 config/playlist.conf 从上到下依次播放，每一项可以是标准 bootanimation.zip（desc.txt + part0/part1…）或 PNG 序列目录。

每个项目单独设置：开始时机（开机同时 / 原动画结束后等待 N 毫秒）和显示时长（0 = 播完整个动画）。

播放列表里的动画同样套用“图片序列”页的缩放、偏移、不透明度和亮度设置。
```

### `help.after_boot`

**标题**：进入系统之后（after_boot）

**正文**：

```
原开机动画结束后叠加层怎么处理：

· stop：立刻收起（旧版行为）
· finish：播完，直到图片序列播放完毕（建议配合 image.loop=0）
· time：按时长 after_boot_ms 毫秒后收起
· frames：按帧数 after_boot_frames 帧后收起

注意：finish 遇到循环播放（loop=1）永远播不完，这时会退化成用 after_boot_ms 当上限。
```

### `help.after_boot_ms`

**标题**：继续显示时长（after_boot_ms）

**正文**：

```
单位毫秒。

· after_boot=time 是继续显示的时长；
· after_boot=finish 是上限（0 表示不设上限，只受 max_duration_ms 与内部 5 分钟安全上限约束）。
```

### `help.after_boot_frames`

**标题**：继续播放帧数（after_boot_frames）

**正文**：

```
单位帧。只有在 after_boot=frames 时生效，从"原开机动画消失"那一刻开始计数。

按帧数控制比按时长更稳定：慢机器上不会拖长，快机器上不会提前结束。
```

### `help.hold_ms`

**标题**：收起前停留（hold_ms）

**正文**：

```
收起叠加层之前额外停留的毫秒数，用来盖住原动画退场到桌面出现之间的黑屏间隙。

停留在"最后一帧"上，不会继续播放动画。
```

### `help.max_duration_ms`

**标题**：最长显示时间（max_duration_ms）

**正文**：

```
叠加层从出现到强制收起的上限（毫秒），0 表示不限制。

无论其它条件如何，内部还有 5 分钟硬上限，避免任何情况下把桌面盖住。
```

### `help.wait_for_bootanim`

**标题**：等待开机动画（wait_for_bootanim）

**正文**：

```
开启时，运行时会等 init.svc.bootanim 进入 running 才开始创建图层，这样能保证 SurfaceFlinger 已经就绪，也不会在开机动画出现前先闪一下。

关闭后会更早开始，适合没有开机动画的设备，但个别机型可能因为图形服务未就绪而失败。
```

### `help.hardware_canvas`

**标题**：硬件加速画布（hardware_canvas）

**正文**：

```
用 GPU（lockHardwareCanvas）代替 CPU 画布绘制图片序列。

速度快、省电，但个别机型在开机早期 GPU 驱动还没就绪时会绘制失败，表现为画面不出现。关掉就用纯 CPU 绘制。
```

### `help.background_color`

**标题**：底色（background_color）

**正文**：

```
叠加层的底色，格式 #AARRGGBB 或 #RRGGBB。

· #00000000 完全透明（只显示图片本身）
· #FF000000 不透明黑，可以整屏盖住桌面过渡

配合 after_boot 可以把"进入系统"的过程藏起来。
```

### `help.image.alpha`

**标题**：不透明度（image.alpha）

**正文**：

```
0～100。图片序列是逐像素透明度（PNG 自带的 alpha）再乘以这个整体值。
```

### `help.image.brightness`

**标题**：亮度（image.brightness）

**正文**：

```
0～200，100 表示原图。

运行时用颜色矩阵对图片序列做整体明暗调整，适合把画面压暗一点和原生开机动画融合。
```

### `help.image.fit`

**标题**：缩放方式（fit）

**正文**：

```
· contain：完整显示，等比缩放，可能留边
· cover：铺满屏幕，等比缩放，超出部分裁掉
· stretch：拉伸铺满，可能变形
· original：原始像素大小，不缩放

在 fit 的基础上还可以用额外缩放和偏移微调。
```

### `help.image.fps`

**标题**：帧率（image.fps）

**正文**：

```
图片序列每秒播放多少帧，1～240。

超过屏幕刷新率没有意义，而且开机阶段解码压力大，建议 10～30。帧数多、分辨率大时适当降低。
```

### `help.bootanim_patch`

**标题**：原开机动画补丁（bootanim_patch）

**正文**：

```
把系统的 bootanimation.zip 复制进模块目录、修改desc.txt，使用模块挂载覆盖原目录；不直接修改 /system、/product。

关闭或卸载模块系统会原样。开启后会多占用一份原动画的存储空间。

⚠️ 该项目还没有完整测试，此功能仅建议有救砖基础的人使用。
```

### `help.bootanim_patch_mode`

**标题**：补丁方式（loop / repeat）

**正文**：

```
· loop：desc.txt 改成 p 0 0，原动画一直循环，直到系统通知它可以退出。可以消除"动画播完 → 桌面出现"之间的黑屏。
· repeat：desc.txt 改成 p N 0，原动画重复 N 次后退出，时长确定，但系统已就绪时仍会继续播放。
```

### `help.bootanim_repeat`

**标题**：重复次数（bootanim_repeat）

**正文**：

```
1～100。只在 repeat 模式下生效，时长约为原动画的 N 倍。

例如原动画 10 秒、N=3，则第二屏约 30 秒。
```

### `help.bootanim_watchdog_ms`

**标题**：看门狗（bootanim_watchdog_ms）

**正文**：

```
开启补丁后，如果系统已经启动完成（sys.boot_completed=1）但开机动画还在跑超过这个毫秒数，运行时会先 setprop service.bootanim.exit 1，5 秒后仍未退出就杀掉 bootanimation 进程。

用来拦截"某些 ROM 不发退出信号导致卡在开机动画"的情况，0 表示关闭看门狗。
```

### `help.bootanim_zip`

**标题**：原动画路径（bootanim_zip）

**正文**：

```
留空时自动探测：优先使用上次开机实测到的路径（从 bootanimation 进程的 /proc/<pid>/maps 读取），再按 /product/media → /system/media → /oem/media → /system_ext/media → /vendor/media 查找。

只支持这几个目录下的 media/bootanimation.zip；主题类动画不会强行改写。
```

### `help.wait_bootanim_timeout`

**标题**：等待动画超时（bootanim_wait_timeout_ms）

**正文**：

```
等待 init.svc.bootanim 变成 running 的最长时间（毫秒）。超时后仍然会继续尝试叠加，适合开机流程比较特殊的设备。
```
