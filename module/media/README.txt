BootOverlay 播放内容说明
========================

叠加层的内容是一段 PNG/JPG/WebP 序列，支持透明通道，能真正叠在原开机动画上。
所有配置都在 ../config/overlay.conf 里，改完重启手机生效。


一、图片序列（推荐，支持透明通道，是真正的"叠加"）
--------------------------------------------------
1. 在 media/ 下新建一个目录，例如 media/my_anim/
2. 按顺序放入图片：frame_001.png、frame_002.png ……（支持 png / jpg / webp）
   - 文件名按"自然顺序"排序，frame2 会排在 frame10 前面
   - 所有帧尺寸保持一致时解码最快
3. 修改 config/overlay.conf：

       image.enabled=1
       image.dir=media/my_anim
       image.fps=15

提示：
- 帧尺寸建议不要超过屏幕分辨率；开机阶段 CPU 和内存都比较紧张。
- 需要整段动画居中偏下时，用 image.offset_y=200 之类的偏移。
- image.fit=contain 完整显示（留边）；cover 铺满并裁切；stretch 拉伸铺满；original 原始大小。


三、示例
--------
media/sample/ 里是 60 帧示例动画（512x512 开机动画），默认启用，用来确认模块是否工作正常。
换成自己的内容后可以整个删除。


四、不重启也能预览
------------------
改完配置/换完素材后，可以在已开机的状态下直接看效果（叠加层会盖在桌面上，播放完自动消失）：

    su -c 'sh /data/adb/modules/bootoverlay/files/preview 8000'

最后的数字是播放时长（毫秒，默认 8000）。预览同样会写日志，方便排查。


五、让开机画面"卡住"更久
------------------------
原开机动画结束后叠加层默认还会继续播放（after_boot=finish）。
想把整块屏幕做成自定义开机画面、盖住进入桌面的过程：

    background_color=#FF000000     # 不透明黑底，彻底盖住桌面
    image.fit=cover                # 背景图铺满
    after_boot=time
    after_boot_ms=5000             # 开机动画结束后再多显示 5 秒

注意：这段时间系统其实已经起来了（只是被盖住），
触摸会落到下面的桌面上，所以建议只用于几秒的开机过渡。


六、修改"原开机动画"本身的时长（可选，默认关闭）
-----------------------------------------------
上面几节改的是叠加层。如果你想让系统自己的开机动画变长/循环，用自带的补丁工具
（会把原动画复制一份到模块里、只改 desc.txt，卸载或关掉就恢复原样）：

    # 看状态
    su -c 'sh /data/adb/modules/bootoverlay/files/bootanim-patch status'

    # 让原动画一直循环，直到系统通知退出（消灭动画播完到桌面之间的黑屏）
    su -c 'sh /data/adb/modules/bootoverlay/files/bootanim-patch enable loop'

    # 或者：让原动画重复 3 次（时长约为原来 3 倍）
    su -c 'sh /data/adb/modules/bootoverlay/files/bootanim-patch enable repeat 3'

    # 撤销
    su -c 'sh /data/adb/modules/bootoverlay/files/bootanim-patch disable'

改完需要重启生效。注意：
- 会多占一份原动画的空间（这台机器约 32MB），disable 会删除；
- 只支持 /system、/product、/system_ext、/vendor、/oem 下的 media/bootanimation.zip，
  主题类动画不能改（日志会说明）；
- 开启后如果系统已经启动完成但动画还在跑，看门狗会在 bootanim_watchdog_ms 之后强制让它退出。


七、用 WebUI 管理内容和预览
---------------------------
模块带了一个网页界面（KernelSU / KernelSU Next：模块 → BootOverlay → 打开）：

- 内容页可以直接新建帧目录、批量上传 PNG/JPG/WebP、删除目录；
- 预览页按真实屏幕比例显示效果，可以拖动调整位置、调缩放/不透明度/亮度；
- 状态页可以立即预览、应用并重启手机。

所有文案在 webroot/assets/strings.js，需要改措辞时只改这一个文件。


八、注意
--------
- media/ 和 config/ 都在模块目录里，覆盖安装时会自动保留，但换机器/卸载前请自行备份。
- 日志：模块目录/log/bootoverlay.log（每次开机会轮换为 .old）
