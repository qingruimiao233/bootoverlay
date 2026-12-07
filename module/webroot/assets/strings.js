/* ==========================================================================
   BootOverlay WebUI - 所有界面文案集中在这里
   修改本文件即可调整界面用词，不需要动 index.html / app.js。
   data-t="键名" 的文本节点由 app.js 自动填充；app.help 里是"属性说明"。
   ========================================================================== */
window.BOOTOVERLAY_STRINGS = {
  app: {
    name: 'BootOverlay',
    screenUnknown: '分辨率未知',
    versionUnknown: '版本未知'
  },

  tabs: {
    home: '状态',
    content: '内容',
    preview: '预览',
    timing: '时序',
    advanced: '高级'
  },

  common: {
    cancel: '取消',
    refresh: '刷新',
    empty: '（空）',
    saveOk: '已保存',
    saveFailed: '保存失败',
    readFailed: '读取失败',
    demo: '演示模式',
    demoToast: '未检测到模块命令桥，当前为演示数据',
    seconds: '秒',
    confirm: '确定',
    delete: '删除',
    deleting: '删除中…',
    uploading: '上传中',
    uploadDone: '上传完成',
    uploadFailed: '上传失败',
    invalidName: '名称只能包含字母、数字、下划线和点',
  },

  home: {
    heroTitle: '开机动画叠加',
    heroSub: '在原开机动画之上叠加自定义动画（PNG/WebP 序列或 bootanimation.zip）',
    labelScreen: '屏幕',
    labelImage: '图片',
    chipRunning: '就绪',
    chipIdle: '待机',
    chipLastOk: '上次成功',
    chipFailed: '上次未播放',
    chipSkipped: '已跳过',
    metaOff: '关闭',
    metaUnset: '未设置',
    lastRun: '上次运行：{frames} 帧 · {duration} · {fps} fps · {time}',
    lastPreview: '上次预览：{frames} 帧 · {duration} · {fps} fps · {time}',
    lastRunFailed: '上次运行：{reason}',
    lastRunNone: '还没有运行记录',
    quickTitle: '快捷操作',
    previewLabel: '立即预览',
    previewHint: '在当前系统上播放一次叠加层，不需要重启',
    previewButton: '播放',
    reloadLabel: '重新读取',
    reloadHint: '从模块重新载入配置与状态',
    reloadButton: '刷新',
    rebootLabel: '重启生效',
    rebootHint: '配置已即时保存，重启后按当前配置播放',
    rebootButton: '重启手机',
    rebootConfirmTitle: '确认重启',
    rebootConfirmBody: '手机将立即重启，开机时应用当前配置。是否继续？',
    rebooting: '正在重启…',
    patchTitle: '原开机动画补丁',
    patchAsk: '是否要开启动画补丁？',
    patchWarning: '⚠️ 该项目还没有完整测试，此功能仅建议有救砖基础的人使用。',
    patchEnableLoop: '开启（循环 loop）',
    patchEnableRepeat: '开启（重复 repeat）',
    patchDisable: '撤销',
    patchReset: '重置记录',
  },

  content: {
    imageTitle: '动画序列',
    imageEnable: '启用动画序列',
    imageEnableHint: 'PNG / JPG / WebP 帧序列，或标准 bootanimation.zip（支持透明通道）',
    imageDir: '动画来源',
    imagePick: '选择',
    imageFps: '帧率',
    imageFpsHint: '超过屏幕刷新率没有意义，建议 10～30',
    imageLoop: '循环播放',
    imageLoopHint: '关闭后停在最后一帧',
    imageFit: '缩放方式',
    fitContain: '完整',
    fitCover: '铺满',
    fitStretch: '拉伸',
    fitOriginal: '原始',
    imageScale: '额外缩放',
    imageScaleHint: '相对 fit 结果再缩放，100 表示不缩放',
    imageOffsetX: '水平偏移',
    imageOffsetXHint: '像素，负值向左',
    imageOffsetY: '垂直偏移',
    imageOffsetYHint: '像素，负值向上',
    imageAlpha: '不透明度',
    imageAlphaHint: '0 完全透明，100 不透明',
    imageBrightness: '亮度',
    imageBrightnessHint: '100 为原图，越低越暗（仅图片序列）',
    mediaTitle: '媒体管理',
    mediaDirs: '帧目录',
    mediaNewDir: '新建序列目录',
    mediaNewDirPlaceholder: '例如 my_anim',
    mediaCreate: '新建',
    mediaUpload: '上传图片',
    mediaUploadHint: '可多选 PNG / JPG / WebP，写入当前帧目录并按文件名排序',
    mediaImport: '从设备导入 zip',
    mediaImportHint: '大文件建议先用文件管理器放到手机里，再填路径直接导入，比网页上传快得多',
    mediaImportPlaceholder: '/sdcard/Download/bootanimation.zip',
    mediaImportButton: '导入',
    mediaImportEmpty: '请先填写 zip 在手机上的路径',
    mediaImportOk: '已导入 {name}',
    mediaImportFail: '导入失败',
    mediaUploadTarget: '写入目录',
    mediaDeleteConfirmTitle: '删除目录',
    mediaDeleteConfirmBody: '将删除 {name} 及其中的 {count} 个文件，是否继续？',
    mediaFrames: '{count} 帧',
    mediaNone: '还没有自定义目录',
    mediaZips: 'bootanimation.zip',
    mediaDeleteZipConfirm: '将删除 {name}（{bytes}），是否继续？',
    playlistTitle: '播放序列',
    playlistEnable: '启用播放序列',
    playlistEnableNote: '启用后将覆盖动画来源选择',
    playlistZipNote: '标准 bootanimation.zip 需要自行在动画文件里修改帧率与比例',
    playlistEmpty: '列表为空，点“添加动画”选择一段动画',
    playlistHint: '支持标准 bootanimation.zip（desc.txt + part 分区）和 PNG 序列目录',
    playlistAdd: '添加动画',
    playlistUpload: '上传动画 zip',
    playlistSourceTitle: '选择动画',
    playlistSourceZip: '压缩包',
    playlistSourceDir: '图片序列',
    playlistItemBoot: '开机同时',
    playlistItemAfter: '开机后等待 {ms} 毫秒',
    playlistItemPrev: '上一动画完成后',
    playlistItemPrevWait: '上一动画完成后等待 {ms} 毫秒',
    playlistItemFull: '播完',
    playlistItemDuration: '播 {ms} 毫秒',
    playlistMoveUp: '上移',
    playlistMoveDown: '下移',
    playlistEdit: '编辑',
    playlistDelete: '删除',
    playlistDeleteConfirm: '把这一段动画从播放列表里移除？',
    playlistEditorTitle: '编辑动画',
    playlistStart: '开始时机',
    playlistStartBoot: '开机同时',
    playlistStartAfter: '开机后等待',
    playlistStartPrev: '在上一动画播放完成后',
    playlistDelay: '等待时长（毫秒）',
    playlistDelayHint: '0 = 上一项播完立即衔接',
    playlistDuration: '最长显示时长（毫秒）',
    playlistDurationHint: '0 = 播完就切下一项；大于 0 = 最多显示这么久（动画提前播完会停在最后一帧等满）',
    playlistSave: '保存',
    playlistSaved: '播放列表已保存',
    playlistSaveFailed: '播放列表保存失败',
    playlistLoopLabel: '在上一动画播放完循环到系统启动',
    playlistLoopCount: '循环次数',
    playlistLoopCountHint: '1 = 播一次就切下一项；N = 连播 N 次（仅在未开启“循环到系统启动”时生效）',
    playlistLoopCountSummary: '循环 {count} 次',
    playlistLoopHint: '上一项播完后一直循环这一段，系统启动后完成当前循环再切到下一段（类似安卓原生动画的 p 0）',
    playlistLoopSummary: '循环到开机完成',
    playlistPreview: '预览',
  },

  preview: {
    sourceTitle: '预览内容',
    sourceLabel: '当前预览',
    sourcePick: '选择',
    sourceHint: '可以预览图片序列、播放列表里的任意一段，或按列表顺序全部播放（跳过“开机后等待”的延迟）',
    sourceImage: '图片序列（{dir}）',
    sourceItem: '{source}',
    sourceAll: '全部序列（{count} 段）',
    sourceEmpty: '播放列表为空，请先在“内容”页添加动画',
    seqInfo: '{label} · {count} 帧 · {fps} fps',
    title: '画面预览',
    hint: '拖动画面调整位置；用滑块调整缩放、不透明度与亮度。这里的预览是近似效果，最终以开机实际画面为准。',
    play: '播放序列',
    stop: '停止播放',
    reset: '重置位置与缩放',
    frameInfo: '共 {count} 帧，当前第 {index} 帧',
    noFrames: '这个目录里没有可用的图片帧',
    noDir: '还没有可预览的目录',
    loading: '正在载入帧…',
    frameError: '这一帧读不出来：{error}',
    background: '模拟背景',
    backgroundBoot: '开机动画',
    backgroundBlack: '纯黑',
    backgroundLight: '浅色'
  },

  timing: {
    startTitle: '启动时机',
    waitBoot: '等待开机动画',
    waitBootHint: '原动画启动后进行叠加',
    waitTimeout: '等待动画超时',
    waitTimeoutHint: '超时后仍然尝试叠加，单位毫秒',
    sfTimeout: '等待 SurfaceFlinger',
    sfTimeoutHint: '毫秒，超时会放弃本次叠加',
    afterTitle: '进入系统之后',
    afterBehavior: '行为',
    afterStop: '立即收起',
    afterFinish: '播完',
    afterTime: '按时长',
    afterFrames: '按帧数',
    afterMs: '继续显示时长',
    afterMsHint: '毫秒；finish 模式下作为上限',
    afterFramesCount: '继续播放帧数',
    afterFramesHint: '从原动画消失那一刻开始计数',
    holdMs: '收起前停留',
    holdMsHint: '毫秒，用来盖住黑屏间隙',
    maxDuration: '最长显示时间',
    maxDurationHint: '毫秒，0 表示不限制（内部仍有 5 分钟上限）',
    layerTitle: '图层',
    hardwareCanvas: '硬件加速画布',
    hardwareCanvasHint: '个别机型开机早期 GPU 未就绪，请自行测试',
  },

  advanced: {
    performanceTitle: '渲染性能',
    decodeThreads: '解码线程',
    decodeThreadsHint: '0=自动（8 核 4 个）。大分辨率高帧率动画可试 3~5，越大越吃内存',
    rgb565: 'RGB_565 解码',
    rgb565Hint: '更快更省内存，但会丢透明通道；只有整段动画完全不透明时才开',
    playlistFile: '播放列表文件',
    playlistFileHint: '相对模块目录，默认 config/playlist.conf',
    convertTitle: '格式转换（PNG → WebP）',
    convertSource: '源目录',
    convertHint: '把选中的动画帧转成 WebP：体积更小、解码更快；输出写到同级的“目录名_webp”，不改动原文件，转换完成后会自动把动画来源切到新目录',
    convertQuality: '质量',
    convertQualityHint: '1~100，默认 80；越高越清晰、体积越大',
    convertButton: '开始转换',
    convertIdle: '还没有转换任务',
    convertRunning: '转换中… {done}/{total}',
    convertDone: '转换完成：{done}/{total} 帧 → {target}',
    convertFailed: '转换失败：{error}',
    convertNoDir: '没有可转换的目录',
    convertStarted: '已开始转换，可以切到别的页面，完成后回来查看',
    convertSwitched: '转换完成，动画来源已切换到 {dir}',
    moduleTitle: '模块',
    enabled: '总开关',
    enabledHint: '关闭后开机不再叠加',
    debug: '详细日志',
    debugHint: '排查问题时打开，日志写在模块目录的 log/bootoverlay.log',
    fallbackW: '分辨率（宽）',
    fallbackWHint: '一般由安装脚本写入真实值',
    fallbackH: '分辨率（高）',
    helpTitle: '属性说明',
    helpHint: '点击每一项查看详细说明',
    exportTitle: '导出日志',
    exportHint: '把运行日志复制到模块目录的 log 文件夹',
    exportButton: '导出日志',
    exportOk: '已导出：{path}',
    exportLast: '上次导出：{path}',
    exportFailed: '导出失败',
    exportSource: '日志文件：{path}',
    aboutTitle: '关于',
    aboutVersion: '版本',
    aboutDir: '模块目录',
    aboutFoot: '配置直接写入 config/overlay.conf，修改即时保存（开机时生效）。WebUI 通过模块管理器提供的命令桥读写文件。'
  },

  /* 属性说明：标题 + 正文（支持换行，用 \n） */
  help: {
    'image.decode_threads': {
      title: '解码线程（image.decode_threads）',
      body: '渲染线程只负责画，解码由这些线程提前完成。0 表示自动：8 核及以上 4 个，4~7 核 2 个，更少 1 个。\n\n每个线程会占用一份整帧位图（1220x2712 约 13MB），线程越多内存占用越高。大分辨率高帧率动画（如 780 帧 60fps）建议 4；内存紧张的老机器建议 1~2。'
    },
    'image.rgb565': {
      title: 'RGB_565 解码（image.rgb565）',
      body: '用 16 位色深解码帧：解码更快、内存和显存占用减半。\n\n代价是没有透明通道——动画里全透明或半透明的区域会变成不透明（通常是黑色）。只有确认整段动画完全不透明（比如全屏实色动画）时才打开。'
    },
    'playlist.enabled': {
      title: '播放列表（playlist.enabled）',
      body: '开启后将覆盖“动画来源”的选择：按 config/playlist.conf 从上到下依次播放，每一项可以是标准 bootanimation.zip（desc.txt + part0/part1…）或 PNG 序列目录。\n\n每个项目单独设置：开始时机（开机同时 / 原动画结束后等待 N 毫秒）和显示时长（0 = 播完整个动画）。\n\n播放列表里的动画同样套用“图片序列”页的缩放、偏移、不透明度和亮度设置。'
    },
    'after_boot': {
      title: '进入系统之后（after_boot）',
      body: '原开机动画结束后叠加层怎么处理：\n\n· stop：立刻收起（旧版行为）\n· finish：播完，直到图片序列播放完毕（建议配合 image.loop=0）\n· time：按时长 after_boot_ms 毫秒后收起\n· frames：按帧数 after_boot_frames 帧后收起\n\n注意：finish 遇到循环播放（loop=1）永远播不完，这时会退化成用 after_boot_ms 当上限。'
    },
    'after_boot_ms': {
      title: '继续显示时长（after_boot_ms）',
      body: '单位毫秒。\n\n· after_boot=time 是继续显示的时长；\n· after_boot=finish 是上限（0 表示不设上限，只受 max_duration_ms 与内部 5 分钟安全上限约束）。'
    },
    'after_boot_frames': {
      title: '继续播放帧数（after_boot_frames）',
      body: '单位帧。只有在 after_boot=frames 时生效，从"原开机动画消失"那一刻开始计数。\n\n按帧数控制比按时长更稳定：慢机器上不会拖长，快机器上不会提前结束。'
    },
    'hold_ms': {
      title: '收起前停留（hold_ms）',
      body: '收起叠加层之前额外停留的毫秒数，用来盖住原动画退场到桌面出现之间的黑屏间隙。\n\n停留在"最后一帧"上，不会继续播放动画。'
    },
    'max_duration_ms': {
      title: '最长显示时间（max_duration_ms）',
      body: '叠加层从出现到强制收起的上限（毫秒），0 表示不限制。\n\n无论其它条件如何，内部还有 5 分钟硬上限，避免任何情况下把桌面盖住。'
    },
    'wait_for_bootanim': {
      title: '等待开机动画（wait_for_bootanim）',
      body: '开启时，运行时会等 init.svc.bootanim 进入 running 才开始创建图层，这样能保证 SurfaceFlinger 已经就绪，也不会在开机动画出现前先闪一下。\n\n关闭后会更早开始，适合没有开机动画的设备，但个别机型可能因为图形服务未就绪而失败。'
    },
    'hardware_canvas': {
      title: '硬件加速画布（hardware_canvas）',
      body: '用 GPU（lockHardwareCanvas）代替 CPU 画布绘制图片序列。\n\n速度快、省电，但个别机型在开机早期 GPU 驱动还没就绪时会绘制失败，表现为画面不出现。关掉就用纯 CPU 绘制。'
    },

    'image.alpha': {
      title: '不透明度（image.alpha）',
      body: '0～100。图片序列是逐像素透明度（PNG 自带的 alpha）再乘以这个整体值。'
    },
    'image.brightness': {
      title: '亮度（image.brightness）',
      body: '0～200，100 表示原图。\n\n运行时用颜色矩阵对图片序列做整体明暗调整，适合把画面压暗一点和原生开机动画融合。'
    },
    'image.fit': {
      title: '缩放方式（fit）',
      body: '· contain：完整显示，等比缩放，可能留边\n· cover：铺满屏幕，等比缩放，超出部分裁掉\n· stretch：拉伸铺满，可能变形\n· original：原始像素大小，不缩放\n\n在 fit 的基础上还可以用额外缩放和偏移微调。'
    },
    'image.fps': {
      title: '帧率（image.fps）',
      body: '图片序列每秒播放多少帧，1～240。\n\n超过屏幕刷新率没有意义，而且开机阶段解码压力大，建议 10～30。帧数多、分辨率大时适当降低。'
    },
    'bootanim_patch': {
      title: '原开机动画补丁（bootanim_patch）',
      body: '把系统的 bootanimation.zip 复制进模块目录、修改desc.txt，使用模块挂载覆盖原目录；不直接修改 /system、/product。\n\n关闭或卸载模块系统会原样。开启后会多占用一份原动画的存储空间。\n\n⚠️ 该项目还没有完整测试，此功能仅建议有救砖基础的人使用。'
    },
    'bootanim_patch_mode': {
      title: '补丁方式（loop / repeat）',
      body: '· loop：desc.txt 改成 p 0 0，原动画一直循环，直到系统通知它可以退出。可以消除"动画播完 → 桌面出现"之间的黑屏。\n· repeat：desc.txt 改成 p N 0，原动画重复 N 次后退出，时长确定，但系统已就绪时仍会继续播放。'
    },
    'bootanim_repeat': {
      title: '重复次数（bootanim_repeat）',
      body: '1～100。只在 repeat 模式下生效，时长约为原动画的 N 倍。\n\n例如原动画 10 秒、N=3，则第二屏约 30 秒。'
    },
    'bootanim_watchdog_ms': {
      title: '看门狗（bootanim_watchdog_ms）',
      body: '开启补丁后，如果系统已经启动完成（sys.boot_completed=1）但开机动画还在跑超过这个毫秒数，运行时会先 setprop service.bootanim.exit 1，5 秒后仍未退出就杀掉 bootanimation 进程。\n\n用来拦截"某些 ROM 不发退出信号导致卡在开机动画"的情况，0 表示关闭看门狗。'
    },
    'bootanim_zip': {
      title: '原动画路径（bootanim_zip）',
      body: '留空时自动探测：优先使用上次开机实测到的路径（从 bootanimation 进程的 /proc/<pid>/maps 读取），再按 /product/media → /system/media → /oem/media → /system_ext/media → /vendor/media 查找。\n\n只支持这几个目录下的 media/bootanimation.zip；主题类动画不会强行改写。'
    },
    'wait_bootanim_timeout': {
      title: '等待动画超时（bootanim_wait_timeout_ms）',
      body: '等待 init.svc.bootanim 变成 running 的最长时间（毫秒）。超时后仍然会继续尝试叠加，适合开机流程比较特殊的设备。'
    }
  }
};
