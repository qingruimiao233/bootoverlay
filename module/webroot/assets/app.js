/* ==========================================================================
   BootOverlay WebUI
   Talks to files/webui inside the module through the WebUI bridge exposed by
   the module manager (KernelSU / KernelSU Next / APatch: window.ksu; MMRL:
   window.mmrl). Without a bridge the page switches to demo data so the layout
   can still be reviewed in a normal browser.

   Startup is deliberately single-request: "webui json" only reads small files.
   Media lists, preview frames and the (slow) full patch status are loaded on
   demand or in the background afterwards.

   All user visible strings live in assets/strings.js.
   ========================================================================== */
(function () {
  'use strict';

  var DEFAULT_MODULE_DIR = '/data/adb/modules/bootoverlay';
  var PREVIEW_MAX_FPS = 12;
  var IMAGE_EXTENSIONS = /\.(png|jpe?g|webp)$/i;

  var S = window.BOOTOVERLAY_STRINGS || {};

  var state = {
    moduleDir: DEFAULT_MODULE_DIR,
    version: '',
    screen: '',
    running: '0',
    lastRun: null,
    patchText: [],
    dirs: [],
    zips: [],
    mediaZips: [],
    convertDir: '',
    convertTarget: '',
    convertState: 'idle',
    convertStartedHere: false,
    playlist: [],
    previewSource: { kind: 'image', index: 0 },
    logPath: '',
    config: {},
    mediaInfo: null,
    demo: false
  };

  var preview = {
    dir: '',
    frames: [],
    index: 0,
    playing: false,
    timer: null,
    urls: {},
    images: {},
    imageOrder: [],
    frameWidth: 0,
    frameHeight: 0,
    loaded: false,
    loading: false,
    token: 0,
    sequences: [],
    plan: [],
    seq: 0,
    seqStarted: 0,
    background: 'boot'
  };

  var toastTimer = null;
  var textTimer = null;
  var drag = null;

  // ---------------------------------------------------------------- strings

  function lookup(key) {
    var parts = String(key || '').split('.');
    var node = S;
    for (var i = 0; i < parts.length; i++) {
      if (!node || typeof node !== 'object') {
        return null;
      }
      node = node[parts[i]];
    }
    return typeof node === 'string' ? node : null;
  }

  function t(key, params) {
    var text = lookup(key);
    if (text === null) {
      return key;
    }
    if (params) {
      Object.keys(params).forEach(function (name) {
        text = text.split('{' + name + '}').join(String(params[name]));
      });
    }
    return text;
  }

  function applyStrings() {
    document.querySelectorAll('[data-t]').forEach(function (element) {
      var text = lookup(element.getAttribute('data-t'));
      if (text !== null) {
        element.textContent = text;
      }
    });
    document.querySelectorAll('[data-t-placeholder]').forEach(function (element) {
      var text = lookup(element.getAttribute('data-t-placeholder'));
      if (text !== null) {
        element.placeholder = text;
      }
    });
    document.title = t('app.name');
  }

  // ---------------------------------------------------------------- bridge

  function normalizeResult(value) {
    if (value === null || value === undefined) {
      return { code: 0, stdout: '', stderr: '' };
    }
    if (typeof value === 'string') {
      return { code: 0, stdout: value, stderr: '' };
    }
    if (typeof value === 'object') {
      var code = typeof value.code === 'number' ? value.code
        : typeof value.errno === 'number' ? value.errno : 0;
      return {
        code: code,
        stdout: value.stdout === undefined ? '' : String(value.stdout),
        stderr: value.stderr === undefined ? '' : String(value.stderr)
      };
    }
    return { code: 0, stdout: String(value), stderr: '' };
  }

  var execQueue = Promise.resolve();

  /**
   * Serializes bridge calls: some managers return mixed-up output when two execs overlap.
   */
  function exec(command) {
    var run = execQueue.then(function () {
      return execOnce(command);
    });
    execQueue = run.then(function () {
      return null;
    }, function () {
      return null;
    });
    return run;
  }

  async function execOnce(command) {
    var ksu = window.ksu;
    if (ksu && typeof ksu.exec === 'function') {
      var result = ksu.exec(command);
      if (result && typeof result.then === 'function') {
        result = await result;
      }
      return normalizeResult(result);
    }
    var mmrl = window.mmrl;
    if (mmrl && typeof mmrl.exec === 'function') {
      var mmrlResult = mmrl.exec(command);
      if (mmrlResult && typeof mmrlResult.then === 'function') {
        mmrlResult = await mmrlResult;
      }
      return normalizeResult(mmrlResult);
    }
    throw { demo: true };
  }

  function shellQuote(value) {
    return "'" + String(value).replace(/'/g, "'\\''") + "'";
  }

  function runWebui(action, args) {
    var command = 'sh ' + shellQuote(state.moduleDir + '/files/webui') + ' ' + action;
    if (args && args.length) {
      command += ' ' + args.map(shellQuote).join(' ');
    }
    return exec(command);
  }

  function resultText(result) {
    return ((result && result.stdout ? result.stdout : '')
      + (result && result.stderr ? result.stderr : '')).trim();
  }

  // ------------------------------------------------------------------> data

  async function refresh() {
    var started = Date.now();
    var result;
    try {
      result = await runWebui('json', []);
      var text = (result.stdout || '').trim();
      if (!text) {
        throw new Error(resultText(result) || 'empty response from files/webui');
      }
      var data = JSON.parse(text);
      state.moduleDir = data.moduleDir || DEFAULT_MODULE_DIR;
      state.version = data.version || '';
      state.screen = data.screen || '';
      state.running = data.running || '0';
      state.lastRun = data.lastRun && Object.keys(data.lastRun).length ? data.lastRun : null;
      state.patchText = (data.patch && data.patch.text) || [];
      state.dirs = data.dirs || [];
      state.zips = data.zips || [];
      state.playlist = (data.playlist || []).map(parsePlaylistLine).filter(Boolean);
      normalizePlaylist();
      state.logPath = data.logPath || '';
      state.config = data.config || {};
      state.demo = false;
    } catch (error) {
      if (error && error.demo) {
        useDemoData();
        toast(t('common.demoToast'), true);
      } else {
        toast(t('common.readFailed') + '：' + (error && error.message ? error.message : error), true);
        return;
      }
    }
    renderAll();
    // The full patch status starts a JVM; only fetch it when the cache is missing.
    if (!state.demo && state.patchText.length < 6) {
      refreshPatchDetail();
    }
    if (window.console && console.debug) {
      console.debug('bootoverlay: first paint after ' + (Date.now() - started) + 'ms');
    }
  }

  function useDemoData() {
    state.demo = true;
    state.version = 'v0.0.0';
    state.screen = '1220x2712';
    state.running = '0';
    state.lastRun = {
      result: 'ok', mode: 'boot', duration_ms: 19980, frames: 245,
      ended: String(Date.now() - 3600000), after_boot: 'time', reason: 'after_boot=time satisfied'
    };
    state.patchText = [
      'bootanim_patch=0',
      'mode=loop repeat=2',
      'overlay=none',
      '（演示数据）'
    ];
    state.dirs = ['media/sample', 'media/my_anim'];
    state.zips = ['media/bootanimation.zip'];
    state.playlist = [
      { source: 'media/sample', start: 'boot', delay: 0, duration: 0 },
      { source: 'media/bootanimation.zip', start: 'after', delay: 3000, duration: 8000 }
    ];
    state.logPath = state.moduleDir + '/log/bootoverlay.log';
    state.config = {
      enabled: '1', debug: '0', fallback_width: '1220', fallback_height: '2712',
      hardware_canvas: '1',
      'image.enabled': '1', 'image.dir': 'media/sample', 'image.fps': '30',
      'image.loop': '1', 'image.fit': 'contain', 'image.scale': '100',
      'image.offset_x': '0', 'image.offset_y': '0', 'image.alpha': '100',
      'image.brightness': '100',
      wait_for_bootanim: '1', bootanim_wait_timeout_ms: '20000',
      surfaceflinger_timeout_ms: '30000',
      after_boot: 'time', after_boot_ms: '10000', after_boot_frames: '60',
      hold_ms: '0', max_duration_ms: '0', background_color: '#FF101418',
      bootanim_patch: '0', bootanim_patch_mode: 'loop', bootanim_repeat: '2',
      bootanim_zip: '', bootanim_watchdog_ms: '30000',
      'playlist.enabled': '1'
    };
    state.mediaInfo = [
      { name: 'sample', frames: 60, bytes: 748260 }
    ];
  }

  function cfg(key, fallback) {
    var value = state.config[key];
    return value === undefined || value === '' ? (fallback === undefined ? '' : fallback) : value;
  }

  // ---------------------------------------------------------------- render

  function renderAll() {
    document.getElementById('versionText').textContent = state.version || t('app.versionUnknown');
    document.getElementById('screenText').textContent = state.screen || t('app.screenUnknown');
    renderStatus();
    document.getElementById('metaScreen').textContent = state.screen || '—';
    document.getElementById('metaImage').textContent =
      cfg('image.enabled') === '1' ? (cfg('image.dir') || t('home.metaUnset')) : t('home.metaOff');
    document.getElementById('aboutVersion').textContent =
      (state.version || '—') + (state.demo ? ' · ' + t('common.demo') : '');
    document.getElementById('aboutDir').textContent = state.moduleDir;
    document.getElementById('imageDirHint').textContent = cfg('image.dir', '—');
    document.getElementById('exportSource').textContent =
      state.logPath ? t('advanced.exportSource', { path: state.logPath }) : '';
    renderControls();
    renderPatch();
    renderPlaylist();
    renderPreviewSourceHint();
    renderConvertCard();
    applyVisibility();
    layoutStage();
  }

  function renderStatus() {
    var chip = document.getElementById('runChip');
    var note = document.getElementById('lastRunText');
    var run = state.lastRun;
    if (state.demo) {
      chip.textContent = t('common.demo');
      chip.className = 'chip warn';
    } else if (state.running === '1') {
      chip.textContent = t('home.chipRunning');
      chip.className = 'chip on';
    } else if (run && run.result === 'ok') {
      chip.textContent = t('home.chipLastOk');
      chip.className = 'chip ok';
    } else if (run && run.result === 'failed') {
      chip.textContent = t('home.chipFailed');
      chip.className = 'chip warn';
    } else if (run && run.result === 'skipped') {
      chip.textContent = t('home.chipSkipped');
      chip.className = 'chip';
    } else {
      chip.textContent = t('home.chipIdle');
      chip.className = 'chip';
    }
    note.textContent = describeLastRun(run);
  }

  function two(value) {
    return (value < 10 ? '0' : '') + value;
  }

  function formatTime(epochMs) {
    var value = Number(epochMs);
    if (!value) {
      return '';
    }
    var date = new Date(value);
    return (date.getMonth() + 1) + '-' + date.getDate() + ' '
      + two(date.getHours()) + ':' + two(date.getMinutes());
  }

  function describeLastRun(run) {
    if (!run || !run.result) {
      return t('home.lastRunNone');
    }
    if (run.result === 'ok') {
      var ms = Number(run.duration_ms) || 0;
      var frames = Number(run.frames) || 0;
      // Average frame rate of the last run: frames / (duration in seconds).
      var fps = ms > 0 ? (frames * 1000 / ms) : 0;
      var key = run.mode === 'preview' ? 'home.lastPreview' : 'home.lastRun';
      return t(key, {
        frames: frames,
        duration: (ms / 1000).toFixed(1) + ' ' + t('common.seconds'),
        fps: fps.toFixed(1),
        time: formatTime(run.ended)
      });
    }
    return t('home.lastRunFailed', { reason: run.reason || run.result });
  }

  function syncControls(key, value) {
    document.querySelectorAll('[data-key]').forEach(function (element) {
      if (element.getAttribute('data-key') !== key) {
        return;
      }
      if (element.classList.contains('segmented')) {
        element.querySelectorAll('button').forEach(function (button) {
          button.classList.toggle('active', button.getAttribute('data-value') === String(value));
        });
        return;
      }
      if (element.type === 'checkbox') {
        element.checked = String(value) === '1';
      } else if (element.type !== 'file') {
        element.value = String(value);
      }
    });
    document.querySelectorAll('[data-value-for="' + key + '"]').forEach(function (element) {
      element.textContent = String(value);
    });
  }

  function renderControls() {
    document.querySelectorAll('[data-key]').forEach(function (element) {
      if (element.type === 'file') {
        return;
      }
      syncControls(element.getAttribute('data-key'), cfg(element.getAttribute('data-key')));
    });
  }

  function renderPatch() {
    var element = document.getElementById('patchStatus');
    if (element) {
      element.textContent = (state.patchText || []).join('\n') || t('common.empty');
    }
  }


  function applyVisibility() {
    document.querySelectorAll('[data-show-if]').forEach(function (element) {
      var rules = element.getAttribute('data-show-if').split(';');
      var visible = rules.every(function (rule) {
        var index = rule.indexOf('=');
        if (index < 0) {
          return true;
        }
        var key = rule.slice(0, index).trim();
        var values = rule.slice(index + 1).split(',').map(function (item) {
          return item.trim();
        });
        return values.indexOf(String(cfg(key))) >= 0;
      });
      element.classList.toggle('is-hidden', !visible);
    });
  }

  // --------------------------------------------------------------- dialogs

  function toast(message, isError) {
    var element = document.getElementById('toast');
    element.textContent = message;
    element.className = 'toast show' + (isError ? ' error' : '');
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () {
      element.className = 'toast' + (isError ? ' error' : '');
    }, isError ? 3200 : 1900);
  }

  function setBusy(value) {
    ['previewButton', 'patchApply', 'patchDisable', 'patchReset', 'patchRefresh', 'rebootButton',
      'mediaRefresh', 'createDir', 'uploadButton', 'exportLog']
      .forEach(function (id) {
        var element = document.getElementById(id);
        if (element) {
          element.disabled = value;
        }
      });
  }

  function showSheet(title) {
    document.getElementById('sheetTitle').textContent = title;
    document.getElementById('sheetBody').textContent = '';
    var confirm = document.getElementById('sheetConfirm');
    confirm.classList.add('is-hidden');
    confirm.classList.remove('danger');
    confirm.textContent = t('common.confirm');
    confirm.onclick = null;
    document.getElementById('sheet').classList.add('show');
    document.getElementById('sheetBackdrop').classList.add('show');
  }

  /** Puts a primary action in the sheet footer next to 取消 (same height, same row). */
  function showSheetAction(label, onAction) {
    var confirm = document.getElementById('sheetConfirm');
    confirm.classList.remove('is-hidden');
    confirm.classList.remove('danger');
    confirm.textContent = label;
    confirm.onclick = function () {
      closeSheet();
      onAction();
    };
  }

  function closeSheet() {
    document.getElementById('sheet').classList.remove('show');
    document.getElementById('sheetBackdrop').classList.remove('show');
    document.getElementById('sheetConfirm').onclick = null;
  }

  function openInfoSheet(title, body) {
    showSheet(title);
    var text = document.createElement('div');
    text.className = 'help-body';
    text.textContent = body;
    document.getElementById('sheetBody').appendChild(text);
  }

  function openConfirm(title, body, onConfirm) {
    showSheet(title);
    var text = document.createElement('div');
    text.className = 'help-body';
    text.textContent = body;
    document.getElementById('sheetBody').appendChild(text);
    var confirm = document.getElementById('sheetConfirm');
    confirm.classList.remove('is-hidden');
    confirm.classList.add('danger');
    confirm.onclick = function () {
      closeSheet();
      onConfirm();
    };
  }

  function openOptions(title, options, selected, onPick) {
    showSheet(title);
    var body = document.getElementById('sheetBody');
    if (!options.length) {
      var empty = document.createElement('div');
      empty.className = 'option';
      empty.textContent = t('common.empty');
      body.appendChild(empty);
      return;
    }
    options.forEach(function (option) {
      var item = document.createElement('button');
      item.className = 'option' + (option === selected ? ' selected' : '');
      var label = document.createElement('span');
      label.textContent = option;
      item.appendChild(label);
      if (option === selected) {
        var mark = document.createElement('small');
        mark.textContent = '•';
        item.appendChild(mark);
      }
      item.addEventListener('click', function () {
        closeSheet();
        onPick(option);
      });
      body.appendChild(item);
    });
  }

  // ---------------------------------------------------------------- saving

  async function saveKey(key, value, options) {
    if (state.demo) {
      state.config[key] = value;
      syncControls(key, value);
      applyVisibility();
      return true;
    }
    try {
      var result = await runWebui('set', [key, value]);
      var output = resultText(result);
      if (result.code !== 0 || output !== 'ok') {
        throw new Error(output || t('common.saveFailed'));
      }
      state.config[key] = value;
      syncControls(key, value);
      applyVisibility();
      if (!options || !options.silent) {
        toast(t('common.saveOk'));
      }
      return true;
    } catch (error) {
      toast(t('common.saveFailed') + '：' + (error && error.message ? error.message : error), true);
      syncControls(key, cfg(key));
      return false;
    }
  }

  async function handleControlChange(element) {
    var key = element.getAttribute('data-key');
    if (!key) {
      return;
    }
    var value;
    if (element.type === 'checkbox') {
      value = element.checked ? '1' : '0';
    } else {
      value = String(element.value).trim();
      if (element.type === 'number' || element.type === 'range') {
        var numeric = Number(value);
        if (!Number.isFinite(numeric)) {
          toast(t('common.saveFailed'), true);
          syncControls(key, cfg(key));
          return;
        }
        var min = element.getAttribute('min');
        var max = element.getAttribute('max');
        if (min !== null && numeric < Number(min)) {
          numeric = Number(min);
        }
        if (max !== null && numeric > Number(max)) {
          numeric = Number(max);
        }
        numeric = Math.round(numeric);
        value = String(numeric);
        element.value = value;
      }
    }
    var previous = cfg(key);
    if (value === previous) {
      return;
    }
    var ok = await saveKey(key, value);
    if (ok) {
      onConfigChanged(key);
    }
  }

  function onConfigChanged(key) {
    if (key === 'bootanim_patch') {
      patchAction(cfg(key) === '1' ? 'generate' : 'disable', true);
      return;
    }
    if (key === 'image.dir') {
      preview.loaded = false;
      loadPreview(true);
      return;
    }
    if (key.indexOf('image.') === 0 || key === 'background_color') {
      layoutStage();
    }
  }

  // --------------------------------------------------------------- preview

  function screenSize() {
    var match = /^(\d+)x(\d+)$/.exec(state.screen || '');
    if (match) {
      return { width: Number(match[1]), height: Number(match[2]) };
    }
    return { width: 1080, height: 2400 };
  }

  function stageElement() {
    return document.getElementById('stage');
  }

  function naturalCompare(a, b) {
    return String(a).localeCompare(String(b), undefined, { numeric: true, sensitivity: 'base' });
  }

  function withTimeout(promise, ms) {
    return new Promise(function (resolve, reject) {
      var timer = setTimeout(function () {
        reject(new Error('timeout'));
      }, ms);
      promise.then(function (value) {
        clearTimeout(timer);
        resolve(value);
      }, function (error) {
        clearTimeout(timer);
        reject(error);
      });
    });
  }


  /**
   * Frames are served as a normal same-origin image: the backend copies the frame into
   * webroot and returns "preview.<ext>?v=N". This keeps large base64 payloads off the
   * command bridge, which some WebViews truncate or reject.
   */
  /**
   * Frames are served as normal same-origin images: the backend copies each frame to
   * webroot/pv/<name> and returns its URL. One file per frame lets the browser cache
   * them, and a frame that is still loading is never overwritten by the next one
   * (that produced the broken-image icon and the frozen picture while playing).
   */
  function frameUrlFor(key, name) {
    if (preview.urls[key]) {
      return Promise.resolve(preview.urls[key]);
    }
    return withTimeout(runWebui('preview-frame', [key]), 6000)
      .then(function (result) {
        var url = (result.stdout || '').trim().split('\n').pop();
        if (result.code !== 0 || !url) {
          throw new Error(resultText(result) || 'preview-frame failed');
        }
        preview.urls[key] = url;
        return url;
      })
      .catch(function () {
        return frameDataUrl(key, name);
      });
  }

  /** Last resort: base64 through the bridge. */
  function frameDataUrl(key, name) {
    return withTimeout(runWebui('frame', [key]), 6000).then(function (result) {
      var base64 = (result.stdout || '').replace(/\s+/g, '');
      if (!base64) {
        throw new Error(resultText(result) || 'frame not available');
      }
      var mime = /\.png$/i.test(name) ? 'image/png'
        : /\.webp$/i.test(name) ? 'image/webp' : 'image/jpeg';
      var url = 'data:' + mime + ';base64,' + base64;
      preview.urls[key] = url;
      return url;
    });
  }

  /** Decodes an image first, so a failed frame never blanks the stage. */
  function decodeImage(url) {
    return withTimeout(new Promise(function (resolve, reject) {
      var image = new Image();
      image.onload = function () {
        resolve(image);
      };
      image.onerror = function () {
        reject(new Error('decode error'));
      };
      image.src = url;
    }), 8000);
  }

  /** Keeps a handful of decoded frames so playback is smooth without eating memory. */
  function rememberImage(key, image) {
    preview.images[key] = image;
    preview.imageOrder.push(key);
    while (preview.imageOrder.length > 6) {
      delete preview.images[preview.imageOrder.shift()];
    }
    return image;
  }

  function preloadFrame(key, name) {
    if (preview.images[key]) {
      return Promise.resolve(preview.images[key]);
    }
    return frameUrlFor(key, name).then(function (url) {
      return decodeImage(url).then(function (image) {
        return rememberImage(key, image);
      });
    });
  }

  function previewElement() {
    return document.getElementById('stageFrame');
  }

  function previewSourceKey() {
    var source = state.previewSource || { kind: 'image' };
    if (source.kind === 'item') {
      var item = (state.playlist || [])[source.index];
      return 'item:' + source.index + ':' + (item ? item.source : '');
    }
    if (source.kind === 'all') {
      return 'all:' + (state.playlist || []).map(function (item) {
        return item.source;
      }).join(',');
    }
    return 'image:' + cfg('image.dir');
  }

  function shortSource(source) {
    return String(source || '').replace(/^media\//, '');
  }

  function imagePreviewItem() {
    var dir = cfg('image.dir');
    return {
      source: dir,
      durationMs: 0,
      label: t('preview.sourceImage', { dir: dir || '—' })
    };
  }

  /** The list of animations the preview should show, in order. */
  function previewItems() {
    var source = state.previewSource || { kind: 'image' };
    var playlist = state.playlist || [];
    if (playlist.length && source.kind === 'all') {
      return playlist.map(function (item) {
        return {
          source: item.source,
          durationMs: item.duration,
          label: shortSource(item.source)
        };
      });
    }
    if (playlist.length && source.kind === 'item') {
      var item = playlist[source.index];
      if (item) {
        return [{
          source: item.source,
          durationMs: item.duration,
          label: shortSource(item.source)
        }];
      }
    }
    return [imagePreviewItem()];
  }

  /** Asks the backend to unpack one animation into webroot/pv and returns its frames. */
  async function loadSequence(item) {
    var result = await withTimeout(runWebui('preview-frames', [item.source]), 20000);
    var text = (result.stdout || '').trim();
    if (!text) {
      throw new Error(resultText(result) || 'empty output');
    }
    var data = JSON.parse(text);
    var token = String(data.token || Date.now());
    var frames = [];
    if (data.kind === 'dir') {
      (data.frames || []).forEach(function (name) {
        frames.push({ name: name });
      });
      frames.sort(function (a, b) {
        return naturalCompare(a.name, b.name);
      });
    } else {
      (data.parts || []).forEach(function (part) {
        var names = (part.files || []).slice().sort(naturalCompare);
        if (!names.length) {
          return;
        }
        var repeat = part.count > 0 ? part.count : 200;
        for (var r = 0; r < repeat && frames.length < 4000; r++) {
          for (var i = 0; i < names.length && frames.length < 4000; i++) {
            frames.push({ name: part.folder + '/' + names[i] });
          }
          if (part.pause > 0) {
            var hold = Math.min(part.pause * (Number(data.fps) || 15), 600);
            for (var h = 0; h < hold && frames.length < 4000; h++) {
              frames.push({ name: part.folder + '/' + names[names.length - 1] });
            }
          }
        }
      });
    }
    if (!frames.length) {
      throw new Error(t('preview.noFrames'));
    }
    frames.forEach(function (frame) {
      preview.urls[item.source + '/' + frame.name] = 'pv/' + frame.name + '?v=' + token;
    });
    return {
      label: item.label,
      source: item.source,
      frames: frames,
      fps: Number(data.fps) || Number(cfg('image.fps', '15')) || 15,
      durationMs: item.durationMs || 0
    };
  }

  function sequenceCount() {
    return (preview.plan || []).length;
  }

  /**
   * Sequences are unpacked lazily: the backend copies one animation into webroot/pv at a
   * time, so loading every item up front would delete the frames of the previous item.
   */
  async function ensureSequence(index) {
    var count = sequenceCount();
    index = ((index % count) + count) % count;
    if (!preview.sequences[index]) {
      preview.sequences[index] = await loadSequence(preview.plan[index]);
    }
    return preview.sequences[index];
  }

  async function showSequence(index) {
    if (!sequenceCount()) {
      return;
    }
    index = ((index % sequenceCount()) + sequenceCount()) % sequenceCount();
    var sequence = await ensureSequence(index);
    preview.seq = index;
    preview.dir = sequence.source;
    preview.frames = sequence.frames;
    preview.index = 0;
    preview.seqStarted = Date.now();
    await showFrame(0);
  }

  function ensurePreview(force) {
    var key = previewSourceKey();
    if (!force && preview.loaded && preview.key === key) {
      layoutStage();
      return Promise.resolve();
    }
    return loadPreview(true);
  }

  async function loadPreview(force) {
    var key = previewSourceKey();
    if (!force && preview.loaded && preview.key === key) {
      layoutStage();
      return;
    }
    stopPlayback();
    preview.key = key;
    preview.sequences = [];
    preview.seq = 0;
    preview.dir = '';
    preview.frames = [];
    preview.index = 0;
    preview.frameWidth = 0;
    preview.frameHeight = 0;
    preview.urls = {};
    preview.images = {};
    preview.imageOrder = [];
    preview.loaded = true;
    preview.loading = true;
    var stage = stageElement();
    stage.classList.remove('has-frame');
    document.getElementById('previewInfo').textContent = t('preview.loading');

    var items = previewItems();
    if (!items.length || !items[0].source) {
      preview.loading = false;
      showPreviewMessage(t('preview.sourceEmpty'));
      return;
    }
    preview.plan = items;
    preview.sequences = [];
    preview.sequences.length = items.length;
    try {
      await showSequence(0);
      preview.loading = false;
    } catch (error) {
      preview.loading = false;
      showPreviewMessage(t('preview.frameError', {
        error: error && error.message ? error.message : String(error)
      }));
      return;
    }
    document.getElementById('stageEmpty').textContent = t('preview.noFrames');
  }

  function showPreviewMessage(message) {
    document.getElementById('previewInfo').textContent = message;
    document.getElementById('stageEmpty').textContent = message;
    var stage = stageElement();
    stage.classList.remove('has-frame');
  }

  async function showFrame(index) {
    if (!preview.frames.length || false) {
      return;
    }
    preview.index = ((index % preview.frames.length) + preview.frames.length) % preview.frames.length;
    var frame = preview.frames[preview.index];
    var key = preview.dir + '/' + frame.name;
    var token = ++preview.token;
    var stage = stageElement();
    try {
      var image = await preloadFrame(key, frame.name);
      if (token !== preview.token) {
        return;
      }
      var visible = document.getElementById('stageFrame');
      if (visible.getAttribute('src') !== image.src) {
        visible.src = image.src;
      }
      preview.frameWidth = image.naturalWidth || 0;
      preview.frameHeight = image.naturalHeight || 0;
      stage.classList.add('has-frame');
      layoutStage();
      var sequence = preview.sequences[preview.seq];
      document.getElementById('previewInfo').textContent =
        (sequence ? t('preview.seqInfo', {
          label: sequence.label,
          count: preview.frames.length,
          fps: sequence.fps
        }) + ' · ' : '')
        + t('preview.frameInfo', { count: preview.frames.length, index: preview.index + 1 });
    } catch (error) {
      if (token !== preview.token) {
        return;
      }
      if (!stage.classList.contains('has-frame')) {
        showPreviewMessage(t('preview.frameError', {
          error: error && error.message ? error.message : String(error)
        }));
      }
    }
  }

  /** Mirror of Geometry.fit() in the runtime, in screen pixels. */
  function fitRect(contentWidth, contentHeight, screen, mode, scalePercent, offsetX, offsetY) {
    var width = Math.max(1, screen.width);
    var height = Math.max(1, screen.height);
    var contentW = Math.max(0, contentWidth);
    var contentH = Math.max(0, contentHeight);
    if (!contentW || !contentH || mode === 'stretch') {
      return { left: offsetX, top: offsetY, width: width, height: height };
    }
    var factor;
    if (mode === 'original') {
      factor = 1;
    } else {
      var scaleX = width / contentW;
      var scaleY = height / contentH;
      factor = mode === 'cover' ? Math.max(scaleX, scaleY) : Math.min(scaleX, scaleY);
    }
    factor *= Math.max(1, scalePercent) / 100;
    var targetW = Math.max(1, Math.round(contentW * factor));
    var targetH = Math.max(1, Math.round(contentH * factor));
    return {
      left: Math.round((width - targetW) / 2) + offsetX,
      top: Math.round((height - targetH) / 2) + offsetY,
      width: targetW,
      height: targetH
    };
  }

  /**
   * Positions the active element with percentages of the stage, so it also works while
   * the preview tab is still hidden (clientWidth is 0 there) and after a rotation.
   */
  function layoutStage() {
    var stage = stageElement();
    var screen = screenSize();
    stage.style.aspectRatio = screen.width + ' / ' + screen.height;
    var element = previewElement();
    if (!element || !preview.frameWidth || !preview.frameHeight) {
      return;
    }
    var prefix = 'image.';
    var rect = fitRect(preview.frameWidth, preview.frameHeight, screen,
      cfg(prefix + 'fit', 'contain'),
      Number(cfg(prefix + 'scale', '100')) || 100,
      Number(cfg(prefix + 'offset_x', '0')) || 0,
      Number(cfg(prefix + 'offset_y', '0')) || 0);
    element.style.left = (rect.left / screen.width * 100) + '%';
    element.style.top = (rect.top / screen.height * 100) + '%';
    element.style.width = (rect.width / screen.width * 100) + '%';
    element.style.height = (rect.height / screen.height * 100) + '%';
    element.style.opacity = String(
      Math.max(0, Math.min(100, Number(cfg(prefix + 'alpha', '100')) || 0)) / 100);
    element.style.filter = 'brightness('
      + (Math.max(0, Math.min(200, Number(cfg('image.brightness', '100')) || 0)) / 100) + ')';
  }

  /**
   * Frame after frame, waiting for each one to be decoded. The next frame is prefetched
   * while the current one is on screen, so playback really animates instead of racing
   * several loads against each other.
   */
  function startPlayback() {
    if (!preview.frames.length || preview.playing) {
      return;
    }
    preview.playing = true;
    document.getElementById('previewPlay').textContent = t('preview.stop');
    var step = async function () {
      if (!preview.playing) {
        return;
      }
      var started = Date.now();
      var sequence = preview.sequences[preview.seq];
      var nextIndex = preview.index + 1;
      if (nextIndex >= preview.frames.length) {
        var elapsed = Date.now() - (preview.seqStarted || started);
        if (sequence && sequence.durationMs > 0 && elapsed < sequence.durationMs) {
          // The item has a display duration: keep looping it until the time is up.
          await showFrame(0);
        } else if (preview.seq + 1 < sequenceCount()) {
          await showSequence(preview.seq + 1);
        } else {
          // "全部序列" loops: after the last item continue with the first one.
          await showSequence(0);
          return;
        }
      } else {
        await showFrame(nextIndex);
      }
      if (!preview.playing) {
        return;
      }
      var current = preview.sequences[preview.seq] || { fps: 15 };
      var fps = Math.min(24, Math.max(1, Number(current.fps) || 15));
      var delay = Math.max(33, Math.round(1000 / fps));
      var upcoming = preview.frames[(preview.index + 1) % preview.frames.length];
      if (upcoming) {
        preloadFrame(preview.dir + '/' + upcoming.name, upcoming.name).catch(function () {
          /* prefetch is best effort */
        });
      }
      preview.timer = setTimeout(step, Math.max(30, delay - (Date.now() - started)));
    };
    step();
  }

  function stopPlayback() {
    preview.playing = false;
    if (preview.timer) {
      clearTimeout(preview.timer);
      preview.timer = null;
    }
    var button = document.getElementById('previewPlay');
    if (button) {
      button.textContent = t('preview.play');
    }
  }

  function bindStage() {
    var stage = stageElement();
    stage.addEventListener('pointerdown', function (event) {
      if (!preview.frames.length) {
        return;
      }
      drag = {
        x: event.clientX,
        y: event.clientY,
        offsetX: Number(cfg('image.offset_x', '0')) || 0,
        offsetY: Number(cfg('image.offset_y', '0')) || 0,
        scale: (stage.getBoundingClientRect().width || 1) / screenSize().width
      };
      stage.classList.add('is-dragging');
      try {
        stage.setPointerCapture(event.pointerId);
      } catch (ignored) {
        /* not critical */
      }
    });
    stage.addEventListener('pointermove', function (event) {
      if (!drag) {
        return;
      }
      var scale = drag.scale || 1;
      var nextX = Math.round(drag.offsetX + (event.clientX - drag.x) / scale);
      var nextY = Math.round(drag.offsetY + (event.clientY - drag.y) / scale);
      nextX = Math.max(-4096, Math.min(4096, nextX));
      nextY = Math.max(-4096, Math.min(4096, nextY));
      state.config['image.offset_x'] = String(nextX);
      state.config['image.offset_y'] = String(nextY);
      syncControls('image.offset_x', nextX);
      syncControls('image.offset_y', nextY);
      layoutStage();
    });
    var finish = function () {
      if (!drag) {
        return;
      }
      drag = null;
      stage.classList.remove('is-dragging');
      saveKey('image.offset_x', cfg('image.offset_x'), { silent: true });
      saveKey('image.offset_y', cfg('image.offset_y'), { silent: true });
      toast(t('common.saveOk'));
    };
    stage.addEventListener('pointerup', finish);
    stage.addEventListener('pointercancel', finish);
    window.addEventListener('resize', layoutStage);
  }

  // ----------------------------------------------------------- media files

  function formatBytes(bytes) {
    var value = Number(bytes) || 0;
    if (value >= 1024 * 1024) {
      return (value / (1024 * 1024)).toFixed(1) + ' MB';
    }
    if (value >= 1024) {
      return Math.round(value / 1024) + ' KB';
    }
    return value + ' B';
  }

  async function refreshMedia() {
    if (state.demo) {
      renderMediaList(state.mediaInfo || []);
      return;
    }
    try {
      var result = await runWebui('media-info', []);
      var text = (result.stdout || '').trim();
      var data = text ? JSON.parse(text) : { dirs: [], zips: [] };
      state.mediaInfo = data.dirs || [];
      state.mediaZips = data.zips || [];
      renderMediaList(state.mediaInfo);
    } catch (error) {
      renderMediaList([]);
    }
  }

  function ensureMedia() {
    if (state.mediaInfo === null) {
      return refreshMedia();
    }
    renderMediaList(state.mediaInfo);
    return Promise.resolve();
  }

  function renderMediaList(dirs) {
    var list = document.getElementById('mediaList');
    list.innerHTML = '';
    var summary = document.getElementById('mediaSummary');
    var zips = state.mediaZips || [];
    if (!dirs.length && !zips.length) {
      summary.textContent = t('content.mediaNone');
      return;
    }
    var parts = dirs.map(function (dir) {
      return dir.name + '（' + t('content.mediaFrames', { count: dir.frames }) + '）';
    });
    zips.forEach(function (zip) {
      parts.push(zip.name + '（' + formatBytes(zip.bytes) + '）');
    });
    summary.textContent = parts.join('，');
    dirs.forEach(function (dir) {
      var item = document.createElement('div');
      item.className = 'media-item';

      var main = document.createElement('div');
      main.className = 'media-item-main';
      var name = document.createElement('div');
      name.className = 'media-name';
      name.textContent = dir.name;
      var meta = document.createElement('div');
      meta.className = 'media-meta';
      meta.textContent = t('content.mediaFrames', { count: dir.frames }) + ' · '
        + formatBytes(dir.bytes);
      main.appendChild(name);
      main.appendChild(meta);

      var actions = document.createElement('div');
      actions.className = 'media-actions';
      var use = document.createElement('button');
      use.className = 'button ghost';
      use.textContent = t('content.imagePick');
      use.addEventListener('click', async function () {
        var ok = await saveKey('image.dir', 'media/' + dir.name);
        if (ok) {
          document.getElementById('imageDirHint').textContent = 'media/' + dir.name;
          renderAll();
          loadPreview(true);
        }
      });
      var remove = document.createElement('button');
      remove.className = 'button ghost danger-text';
      remove.textContent = t('common.delete');
      remove.addEventListener('click', function () {
        openConfirm(t('content.mediaDeleteConfirmTitle'),
          t('content.mediaDeleteConfirmBody', { name: dir.name, count: dir.frames }),
          function () {
            deleteDir(dir.name);
          });
      });
      actions.appendChild(use);
      actions.appendChild(remove);

      item.appendChild(main);
      item.appendChild(actions);
      list.appendChild(item);
    });

    zips.forEach(function (zip) {
      var item = document.createElement('div');
      item.className = 'media-item';

      var main = document.createElement('div');
      main.className = 'media-item-main';
      var name = document.createElement('div');
      name.className = 'media-name';
      name.textContent = zip.name;
      var meta = document.createElement('div');
      meta.className = 'media-meta';
      meta.textContent = t('content.mediaZips') + ' · ' + formatBytes(zip.bytes);
      main.appendChild(name);
      main.appendChild(meta);

      var actions = document.createElement('div');
      actions.className = 'media-actions';
      var use = document.createElement('button');
      use.className = 'button ghost';
      use.textContent = t('content.imagePick');
      use.addEventListener('click', async function () {
        var ok = await saveKey('image.dir', 'media/' + zip.name);
        if (ok) {
          document.getElementById('imageDirHint').textContent = 'media/' + zip.name;
          renderAll();
          loadPreview(true);
        }
      });
      var remove = document.createElement('button');
      remove.className = 'button ghost danger-text';
      remove.textContent = t('common.delete');
      remove.addEventListener('click', function () {
        openConfirm(t('content.mediaDeleteConfirmTitle'),
          t('content.mediaDeleteZipConfirm', {
            name: zip.name,
            bytes: formatBytes(zip.bytes)
          }),
          function () {
            deleteDir(zip.name);
          });
      });
      actions.appendChild(use);
      actions.appendChild(remove);
      item.appendChild(main);
      item.appendChild(actions);
      list.appendChild(item);
    });
  }

  async function deleteDir(name) {
    try {
      var result = await runWebui('media-delete', ['media/' + name]);
      var output = resultText(result);
      if (result.code !== 0 || output !== 'ok') {
        throw new Error(output || t('common.saveFailed'));
      }
      toast(t('common.deleting'));
      if (cfg('image.dir') === 'media/' + name) {
        var fallback = (state.dirs || [])[0] || (state.zips || [])[0] || '';
        await saveKey('image.dir', fallback);
      }
      await refreshMedia();
      await refresh();
    } catch (error) {
      toast(t('common.saveFailed') + '：' + (error && error.message ? error.message : error), true);
    }
  }

  async function createDir() {
    var input = document.getElementById('newDirName');
    var name = (input.value || '').trim();
    if (!/^[A-Za-z0-9._-]+$/.test(name)) {
      toast(t('common.invalidName'), true);
      return;
    }
    try {
      var result = await runWebui('media-mkdir', [name]);
      var output = resultText(result);
      if (result.code !== 0 && output !== 'exists') {
        throw new Error(output || t('common.saveFailed'));
      }
      input.value = '';
      await refreshMedia();
      await saveKey('image.dir', 'media/' + name);
      await refresh();
      toast(t('common.saveOk'));
    } catch (error) {
      toast(t('common.saveFailed') + '：' + (error && error.message ? error.message : error), true);
    }
  }

  function readBlobAsArrayBuffer(blob) {
    return new Promise(function (resolve, reject) {
      var reader = new FileReader();
      reader.onload = function () {
        resolve(reader.result);
      };
      reader.onerror = function () {
        reject(reader.error || new Error('read failed'));
      };
      reader.readAsArrayBuffer(blob);
    });
  }

  /** Base64 of one small slice; keeps the JS heap flat for big bootanimation zips. */
  function bytesToBase64(bytes) {
    var binary = '';
    var step = 0x8000;
    for (var i = 0; i < bytes.length; i += step) {
      binary += String.fromCharCode.apply(null, bytes.subarray(i, i + step));
    }
    return btoa(binary);
  }

  /**
   * Must be a multiple of 3 so every chunk is self-contained (no '=' padding in the middle of
   * the concatenated base64 stream). 87 KiB = 89088 bytes = 3 x 29696, encoded to 118784 chars,
   * still below the ~128 KiB limit for one command argument.
   */
  var UPLOAD_SLICE = 87 * 1024;

  /**
   * Streams one file through the command bridge in small slices. The old code built the whole
   * base64 string first, which froze the WebUI on multi-megabyte bootanimation zips.
   */
  async function uploadFileStreaming(file, dir, label, progressFrom, progressSpan) {
    var size = Number(file.size) || 0;
    if (size <= 0) {
      throw new Error('empty file');
    }
    if (size > 300 * 1024 * 1024) {
      throw new Error('file too large');
    }
    var begin = await runWebui('upload-begin', [dir, file.name]);
    if (resultText(begin).indexOf('ok') !== 0) {
      throw new Error(resultText(begin) || 'upload-begin failed');
    }
    var sent = 0;
    while (sent < size) {
      var end = Math.min(size, sent + UPLOAD_SLICE);
      var buffer = await readBlobAsArrayBuffer(file.slice(sent, end));
      var chunk = bytesToBase64(new Uint8Array(buffer));
      var result = await withTimeout(runWebui('upload-chunk', [chunk]), 30000);
      var output = resultText(result);
      if (result.code !== 0 || output.indexOf('ok') !== 0) {
        throw new Error(output || 'upload-chunk failed');
      }
      sent = end;
      setUploadProgress(label, progressFrom + progressSpan * (sent / size));
      await new Promise(function (resolve) {
        setTimeout(resolve, 0);
      });
    }
    var finished = await withTimeout(runWebui('upload-end', []), 60000);
    if (resultText(finished).indexOf('ok') !== 0) {
      throw new Error(resultText(finished) || 'upload-end failed');
    }
    return resultText(finished);
  }

  function setUploadProgress(text, percent) {
    var bar = document.getElementById('uploadProgress');
    if (text === null) {
      bar.classList.add('is-hidden');
      return;
    }
    bar.classList.remove('is-hidden');
    bar.querySelector('.bar').style.width = Math.max(0, Math.min(100, percent)) + '%';
    bar.querySelector('span').textContent = text;
  }

  async function importZipFromPath() {
    var input = document.getElementById('importPath');
    if (!input) {
      return;
    }
    var path = (input.value || '').trim();
    if (!path) {
      toast(t('content.mediaImportEmpty'), true);
      return;
    }
    setBusy(true);
    try {
      var result = await runWebui('import-zip', [path]);
      var output = resultText(result);
      if (result.code !== 0 || output.indexOf('ok') !== 0) {
        throw new Error(output || 'import failed');
      }
      var name = output.replace(/^ok\s+[0-9]+\s*/, '').trim();
      toast(t('content.mediaImportOk', { name: name }));
      input.value = '';
      await refreshMedia();
    } catch (error) {
      toast(t('content.mediaImportFail') + '：'
        + (error && error.message ? error.message : error), true);
    }
    setBusy(false);
  }

  async function uploadFiles(files) {
    var dir = cfg('image.dir', '');
    if (!/^media\/[A-Za-z0-9._-]+$/.test(dir)) {
      toast(t('content.mediaUploadTarget') + '：' + t('content.mediaNone'), true);
      return;
    }
    var images = Array.prototype.slice.call(files).filter(function (file) {
      return IMAGE_EXTENSIONS.test(file.name || '');
    });
    if (!images.length) {
      toast(t('common.uploadFailed'), true);
      return;
    }
    setBusy(true);
    var uploaded = 0;
    for (var i = 0; i < images.length; i++) {
      var file = images[i];
      try {
        await uploadFileStreaming(
          file,
          dir.replace(/^media\//, ''),
          t('common.uploading') + ' ' + (i + 1) + '/' + images.length + ' · ' + file.name,
          (i / images.length) * 100,
          100 / images.length);
        uploaded++;
      } catch (error) {
        try {
          await runWebui('upload-cancel', []);
        } catch (ignored) {
          /* best effort */
        }
        toast(t('common.uploadFailed') + '：' + (error && error.message ? error.message : error), true);
      }
    }
    setUploadProgress(uploaded ? t('common.uploadDone') + ' ' + uploaded : null, 100);
    if (uploaded) {
      setTimeout(function () {
        setUploadProgress(null);
      }, 1600);
      state.mediaInfo = null;
      await ensureMedia();
      await loadPreview(true);
    }
    setBusy(false);
  }


  // ---------------------------------------------------------------- playlist

  function parsePlaylistLine(line) {
    var parts = String(line).split('|');
    if (parts.length < 4) {
      return null;
    }
    return {
      source: parts[0].trim(),
      start: parts[1].trim() === 'after' ? 'after'
        : (parts[1].trim() === 'prev' ? 'prev' : 'boot'),
      delay: Math.max(0, Number(parts[2]) || 0),
      duration: Math.max(0, Number(parts[3]) || 0),
      loopUntilBoot: parts.length >= 5 && parts[4].trim() === '1',
      loopCount: parts.length >= 6
        ? Math.max(1, Math.min(1000, Number(parts[5]) || 1)) : 1
    };
  }

  function playlistLine(item) {
    var loopCount = Math.max(1, Math.min(1000, Math.round(item.loopCount || 1)));
    return item.source + '|' + (item.start === 'after' ? 'after' : 'boot') + '|'
      + Math.round(item.delay || 0) + '|' + Math.round(item.duration || 0)
      + '|' + (item.loopUntilBoot ? '1' : '0')
      + '|' + (item.loopUntilBoot ? 0 : loopCount);
  }

  function playlistTimingText(item) {
    var start;
    if (item.start === 'prev') {
      start = item.delay > 0
        ? t('content.playlistItemPrevWait', { ms: item.delay })
        : t('content.playlistItemPrev');
    } else if (item.start === 'after') {
      start = t('content.playlistItemAfter', { ms: item.delay || 0 });
    } else {
      start = t('content.playlistItemBoot');
    }
    var duration = item.loopUntilBoot
      ? t('content.playlistLoopSummary')
      : (item.duration > 0
        ? t('content.playlistItemDuration', { ms: item.duration })
        : t('content.playlistItemFull'));
    if (!item.loopUntilBoot && (item.loopCount || 1) > 1) {
      duration += ' · ' + t('content.playlistLoopCountSummary', { count: item.loopCount });
    }
    return start + ' · ' + duration;
  }

  function playlistButton(text, title, enabled, onClick) {
    var button = document.createElement('button');
    button.className = 'button ghost playlist-action';
    button.textContent = text;
    button.title = title;
    button.setAttribute('aria-label', title);
    button.disabled = !enabled;
    if (enabled) {
      button.addEventListener('click', onClick);
    }
    return button;
  }

  function renderPlaylist() {
    var list = document.getElementById('playlistList');
    if (!list) {
      return;
    }
    list.innerHTML = '';
    var empty = document.getElementById('playlistEmpty');
    if (empty) {
      empty.classList.toggle('is-hidden', state.playlist.length > 0);
    }
    state.playlist.forEach(function (item, index) {
      var row = document.createElement('div');
      row.className = 'playlist-item';

      var order = document.createElement('div');
      order.className = 'playlist-order';
      order.textContent = String(index + 1);

      var main = document.createElement('div');
      main.className = 'playlist-main';
      var name = document.createElement('div');
      name.className = 'playlist-name';
      name.textContent = String(item.source).replace(/^media\//, '');
      var meta = document.createElement('div');
      meta.className = 'playlist-meta';
      meta.textContent = playlistTimingText(item);
      main.appendChild(name);
      main.appendChild(meta);

      var actions = document.createElement('div');
      actions.className = 'playlist-actions';
      actions.appendChild(playlistButton('↑', t('content.playlistMoveUp'), index > 0, function () {
        movePlaylistItem(index, -1);
      }));
      actions.appendChild(playlistButton('↓', t('content.playlistMoveDown'),
        index < state.playlist.length - 1, function () {
          movePlaylistItem(index, 1);
        }));
      actions.appendChild(playlistButton('✎', t('content.playlistEdit'), true, function () {
        openPlaylistEditor(index);
      }));
      actions.appendChild(playlistButton('✕', t('content.playlistDelete'), true, function () {
        removePlaylistItem(index);
      }));

      row.appendChild(order);
      row.appendChild(main);
      row.appendChild(actions);
      list.appendChild(row);
    });
  }

  function normalizePlaylist() {
    (state.playlist || []).forEach(function (item, index) {
      if (index === 0) {
        if (item.start !== 'after') {
          item.start = 'boot';
        }
      } else if (item.start !== 'prev') {
        // Items after the first one start when the previous one finished; an old "boot" or
        // "after" value would otherwise start several animations at the same moment.
        item.start = 'prev';
      }
    });
  }

  async function savePlaylist(options) {
    normalizePlaylist();
    if (state.demo) {
      return true;
    }
    var text = state.playlist.map(playlistLine).join('\n') + '\n';
    var encoded = btoa(unescape(encodeURIComponent(text)));
    try {
      var result = await runWebui('playlist-save', [encoded]);
      var output = resultText(result);
      if (result.code !== 0 || output.indexOf('ok') !== 0) {
        throw new Error(output || t('content.playlistSaveFailed'));
      }
      preview.loaded = false;
      if (!options || !options.silent) {
        toast(t('content.playlistSaved'));
      }
      return true;
    } catch (error) {
      toast(t('content.playlistSaveFailed') + '：'
        + (error && error.message ? error.message : error), true);
      return false;
    }
  }

  function movePlaylistItem(index, delta) {
    var target = index + delta;
    if (target < 0 || target >= state.playlist.length) {
      return;
    }
    var moved = state.playlist.splice(index, 1)[0];
    state.playlist.splice(target, 0, moved);
    renderPlaylist();
    savePlaylist({ silent: true });
  }

  function removePlaylistItem(index) {
    var item = state.playlist[index];
    if (!item) {
      return;
    }
    openConfirm(t('content.playlistDelete'), t('content.playlistDeleteConfirm'), function () {
      state.playlist.splice(index, 1);
      renderPlaylist();
      savePlaylist();
    });
  }

  function addPlaylistSource(source) {
    state.playlist.push({ source: source, start: 'boot', delay: 0, duration: 0 });
    renderPlaylist();
    savePlaylist({ silent: true }).then(function (ok) {
      if (ok) {
        toast(t('content.playlistSaved'));
      }
    });
  }

  async function openPlaylistSourcePicker() {
    if (!state.demo) {
      // The snapshot can be a few seconds old (it is cached); refresh the source list so a
      // zip that was just uploaded always shows up here.
      try {
        var result = await runWebui('sources', []);
        var data = JSON.parse((result.stdout || '').trim() || '{}');
        state.zips = data.zips || state.zips || [];
        state.dirs = data.dirs || state.dirs || [];
      } catch (ignored) {
        /* fall back to the snapshot */
      }
    }
    showSheet(t('content.playlistSourceTitle'));
    var body = document.getElementById('sheetBody');
    var entries = [];
    (state.zips || []).forEach(function (path) {
      entries.push({ source: path, label: String(path).replace(/^media\//, ''),
        kind: t('content.playlistSourceZip') });
    });
    (state.dirs || []).forEach(function (path) {
      if (path === 'media') {
        return;
      }
      entries.push({ source: path, label: String(path).replace(/^media\//, ''),
        kind: t('content.playlistSourceDir') });
    });
    if (!entries.length) {
      var empty = document.createElement('div');
      empty.className = 'option';
      empty.textContent = t('content.playlistEmpty');
      body.appendChild(empty);
      return;
    }
    entries.forEach(function (entry) {
      var item = document.createElement('button');
      item.className = 'option';
      var label = document.createElement('span');
      label.textContent = entry.label;
      var kind = document.createElement('small');
      kind.textContent = entry.kind;
      item.appendChild(label);
      item.appendChild(kind);
      item.addEventListener('click', function () {
        closeSheet();
        addPlaylistSource(entry.source);
      });
      body.appendChild(item);
    });
  }

  function playlistSheetRow(labelText, hintText) {
    var row = document.createElement('div');
    row.className = 'row';
    var text = document.createElement('div');
    text.className = 'row-text';
    var label = document.createElement('div');
    label.className = 'label';
    label.textContent = labelText;
    text.appendChild(label);
    if (hintText) {
      var hint = document.createElement('div');
      hint.className = 'hint';
      hint.textContent = hintText;
      text.appendChild(hint);
    }
    row.appendChild(text);
    return row;
  }

  function openPlaylistEditor(index) {
    var item = state.playlist[index];
    if (!item) {
      return;
    }
    showSheet(t('content.playlistEditorTitle'));
    var body = document.getElementById('sheetBody');

    var source = document.createElement('div');
    source.className = 'playlist-source';
    source.textContent = item.source;
    body.appendChild(source);

    var startLabel = document.createElement('div');
    startLabel.className = 'playlist-section-label';
    startLabel.textContent = t('content.playlistStart');
    body.appendChild(startLabel);

    var first = index === 0;
    var bootButton = document.createElement('button');
    bootButton.className = 'option';
    bootButton.textContent = t('content.playlistStartBoot');
    var afterButton = document.createElement('button');
    afterButton.className = 'option';
    afterButton.textContent = t('content.playlistStartAfter');
    var prevButton = document.createElement('button');
    prevButton.className = 'option';
    prevButton.textContent = t('content.playlistStartPrev');
    if (first) {
      body.appendChild(bootButton);
      body.appendChild(afterButton);
    } else {
      body.appendChild(prevButton);
    }

    var delayRow = playlistSheetRow(t('content.playlistDelay'),
      first ? null : t('content.playlistDelayHint'));
    var delayInput = document.createElement('input');
    delayInput.className = 'number';
    delayInput.type = 'number';
    delayInput.min = '0';
    delayInput.max = '600000';
    delayInput.step = '100';
    delayInput.value = String(item.delay || 0);
    delayRow.appendChild(delayInput);
    body.appendChild(delayRow);

    var durationRow = playlistSheetRow(t('content.playlistDuration'),
      t('content.playlistDurationHint'));
    var durationInput = document.createElement('input');
    durationInput.className = 'number';
    durationInput.type = 'number';
    durationInput.min = '0';
    durationInput.max = '600000';
    durationInput.step = '100';
    durationInput.value = String(item.duration || 0);
    durationRow.appendChild(durationInput);
    body.appendChild(durationRow);

    var mode = first ? (item.start === 'after' ? 'after' : 'boot') : 'prev';
    function paintMode() {
      if (first) {
        bootButton.classList.toggle('selected', mode === 'boot');
        afterButton.classList.toggle('selected', mode === 'after');
        delayRow.classList.toggle('is-hidden', mode !== 'after');
      } else {
        prevButton.classList.add('selected');
        delayRow.classList.remove('is-hidden');
      }
      durationRow.classList.toggle('is-hidden', loopInput.checked);
      loopCountRow.classList.toggle('is-hidden', loopInput.checked);
    }
    bootButton.addEventListener('click', function () {
      mode = 'boot';
      paintMode();
    });
    afterButton.addEventListener('click', function () {
      mode = 'after';
      paintMode();
    });
    prevButton.addEventListener('click', function () {
      mode = 'prev';
      paintMode();
    });

    var loopCountRow = playlistSheetRow(t('content.playlistLoopCount'),
      t('content.playlistLoopCountHint'));
    var loopCountInput = document.createElement('input');
    loopCountInput.className = 'number';
    loopCountInput.type = 'number';
    loopCountInput.min = '1';
    loopCountInput.max = '1000';
    loopCountInput.step = '1';
    loopCountInput.value = String(item.loopCount || 1);
    loopCountRow.appendChild(loopCountInput);
    body.appendChild(loopCountRow);

    var loopRow = playlistSheetRow(t('content.playlistLoopLabel'),
      t('content.playlistLoopHint'));
    var loopSwitch = document.createElement('label');
    loopSwitch.className = 'switch';
    var loopInput = document.createElement('input');
    loopInput.type = 'checkbox';
    loopInput.checked = !!item.loopUntilBoot;
    var loopKnob = document.createElement('span');
    loopSwitch.appendChild(loopInput);
    loopSwitch.appendChild(loopKnob);
    loopRow.appendChild(loopSwitch);
    body.appendChild(loopRow);
    loopInput.addEventListener('change', paintMode);
    paintMode();

    showSheetAction(t('content.playlistSave'), function () {
      item.start = mode;
      item.delay = Math.max(0, Math.min(600000, Number(delayInput.value) || 0));
      item.duration = loopInput.checked ? 0
        : Math.max(0, Math.min(600000, Number(durationInput.value) || 0));
      item.loopUntilBoot = loopInput.checked;
      item.loopCount = loopInput.checked ? 1
        : Math.max(1, Math.min(1000, Number(loopCountInput.value) || 1));
      renderPlaylist();
      savePlaylist();
    });
  }

  async function uploadPlaylistZip(file) {
    if (!file) {
      return;
    }
    if (!/\.zip$/i.test(file.name || '')) {
      toast(t('common.uploadFailed'), true);
      return;
    }
    setBusy(true);
    try {
      await uploadFileStreaming(
        file, '.', t('common.uploading') + ' · ' + file.name, 0, 100);
      setUploadProgress(t('common.uploadDone'), 100);
      setTimeout(function () {
        setUploadProgress(null);
      }, 1400);
      var source = 'media/' + file.name;
      if (state.zips.indexOf(source) < 0) {
        state.zips.push(source);
      }
      addPlaylistSource(source);
    } catch (error) {
      try {
        await runWebui('upload-cancel', []);
      } catch (ignored) {
        /* best effort */
      }
      toast(t('common.uploadFailed') + '：'
        + (error && error.message ? error.message : error), true);
    }
    setBusy(false);
  }

  // ---------------------------------------------------------------- actions

  async function refreshPatchDetail() {
    try {
      var result = await runWebui('patch-status', []);
      var text = (result.stdout || '').trim();
      if (text) {
        state.patchText = text.split('\n');
        renderPatch();
      }
    } catch (error) {
      /* keep the light status */
    }
  }

  async function previewOverlay() {
    var seconds = Math.max(1, Math.min(600, Number(cfg('preview_ms', '8')) || 8));
    var ms = String(Math.round(seconds * 1000));
    setBusy(true);
    try {
      await runWebui('preview', [ms]);
      toast(t('home.previewButton') + ' · ' + seconds + ' ' + t('common.seconds'));
    } catch (error) {
      toast(t('common.saveFailed') + '：' + (error && error.message ? error.message : error), true);
    } finally {
      setBusy(false);
    }
  }

  async function patchAction(action, silent) {
    setBusy(true);
    try {
      var args = action === 'generate' ? ['generate']
        : action === 'disable' ? ['disable'] : ['reset'];
      var result = await runWebui('patch', args);
      var output = resultText(result);
      if (!silent) {
        toast(output ? output.split('\n').slice(-1)[0] : t('common.saveOk'));
      } else {
        toast(t('common.saveOk'));
      }
      await refresh();
      refreshPatchDetail();
    } catch (error) {
      toast(t('common.saveFailed') + '：' + (error && error.message ? error.message : error), true);
    } finally {
      setBusy(false);
    }
  }

  async function exportLog() {
    setBusy(true);
    try {
      var result = await runWebui('export-log', []);
      var text = resultText(result);
      var path = text.split('\n').filter(function (line) {
        return line.indexOf('/') === 0;
      }).pop();
      if (result.code !== 0 || !path) {
        throw new Error(text || t('advanced.exportFailed'));
      }
      document.getElementById('exportLast').textContent =
        t('advanced.exportLast', { path: path });
      toast(t('advanced.exportOk', { path: path }));
    } catch (error) {
      toast(t('advanced.exportFailed') + '：' + (error && error.message ? error.message : error), true);
    } finally {
      setBusy(false);
    }
  }


  function confirmReboot() {
    openConfirm(t('home.rebootConfirmTitle'), t('home.rebootConfirmBody'), async function () {
      toast(t('home.rebooting'));
      try {
        await runWebui('reboot', ['confirm']);
      } catch (error) {
        toast(t('common.saveFailed') + '：' + (error && error.message ? error.message : error), true);
      }
    });
  }

  // ---------------------------------------------------------------- theme

  function applyTheme(theme) {
    document.documentElement.setAttribute('data-theme', theme);
    try {
      localStorage.setItem('bootoverlay-theme', theme);
    } catch (ignored) {
      /* private mode */
    }
    var meta = document.querySelector('meta[name="theme-color"]');
    if (meta) {
      meta.setAttribute('content', theme === 'light' ? '#f7f7f7' : '#000000');
    }
  }

  function initTheme() {
    var stored = null;
    try {
      stored = localStorage.getItem('bootoverlay-theme');
    } catch (ignored) {
      stored = null;
    }
    if (!stored) {
      stored = window.matchMedia && window.matchMedia('(prefers-color-scheme: dark)').matches
        ? 'dark' : 'light';
    }
    applyTheme(stored);
  }

  // ------------------------------------------------------------------ color

  // ---------------------------------------------------------------- webp conversion

  function renderConvertCard() {
    var hint = document.getElementById('convertSourceHint');
    if (!hint) {
      return;
    }
    var dirs = state.dirs || [];
    if (!state.convertDir || dirs.indexOf(state.convertDir) < 0) {
      state.convertDir = dirs[0] || '';
    }
    hint.textContent = state.convertDir || t('advanced.convertNoDir');
  }

  function parseStatus(text) {
    var raw = String(text || '').trim();
    var fields = {};
    // The backend emits one pipe separated line so a bridge that only keeps the first line
    // still returns every field; newline format is still accepted for older backends.
    var parts = raw.indexOf('|') >= 0 ? raw.split('|') : raw.split('\n');
    parts.forEach(function (line) {
      var index = line.indexOf('=');
      if (index > 0) {
        fields[line.slice(0, index).trim()] = line.slice(index + 1).trim();
      }
    });
    return fields;
  }

  function renderConvertProgress(visible, percent, text) {
    var bar = document.getElementById('convertProgress');
    if (!bar) {
      return;
    }
    bar.classList.toggle('is-hidden', !visible);
    if (!visible) {
      return;
    }
    bar.querySelector('.bar').style.width = Math.max(0, Math.min(100, percent)) + '%';
    bar.querySelector('span').textContent = text || '';
  }

  function renderConvertStatus(fields) {
    var element = document.getElementById('convertStatus');
    if (!element) {
      return;
    }
    var stateName = fields.state || 'idle';
    // A poll can come back before the backend writes the status file; do not let that
    // "idle" answer overwrite the "starting" state that was just rendered.
    if (stateName === 'idle' && (state.convertState === 'starting'
        || state.convertState === 'running')) {
      return;
    }
    state.convertState = stateName;
    var done = Number(fields.done) || 0;
    var total = Number(fields.total) || 0;
    state.convertTarget = '';
    if (stateName === 'running' || stateName === 'starting') {
      var percent = total > 0 ? (done / total) * 100 : 0;
      renderConvertProgress(true, percent, t('advanced.convertRunning', {
        done: done,
        total: total
      }) + ' · ' + Math.round(percent) + '%');
      element.textContent = t('advanced.convertRunning', { done: done, total: total })
        + (fields.target ? ' → ' + String(fields.target).replace(state.moduleDir + '/', '') : '');
    } else if (stateName === 'done') {
      var target = fields.target || '';
      state.convertTarget = target;
      renderConvertProgress(true, 100, t('advanced.convertDone', {
        done: done,
        total: total,
        target: ''
      }));
      element.textContent = t('advanced.convertDone', {
        done: done,
        total: total,
        target: target.replace(state.moduleDir + '/', '')
      });
      // Switch the animation source to the converted directory automatically: converting and
      // then having to pick the new folder by hand confused everybody.
      var relative = target.indexOf(state.moduleDir + '/') === 0
        ? target.slice(state.moduleDir.length + 1) : target;
      if (relative && state.convertStartedHere && cfg('image.dir') !== relative) {
        state.convertStartedHere = false;
        saveKey('image.dir', relative).then(function (ok) {
          if (ok) {
            toast(t('advanced.convertSwitched', { dir: relative }));
            renderAll();
            loadPreview(true);
          }
        });
      }
    } else if (stateName === 'failed') {
      renderConvertProgress(false, 0, '');
      element.textContent = t('advanced.convertFailed', {
        error: fields.error || 'unknown error'
      });
    } else {
      renderConvertProgress(false, 0, '');
      element.textContent = t('advanced.convertIdle');
    }
  }

  var convertTimer = null;

  async function pollConvertStatus() {
    if (state.demo) {
      return false;
    }
    try {
      var result = await runWebui('convert-status', []);
      var text = resultText(result);
      if (text.indexOf('state=') < 0) {
        // Empty or garbled answer: keep what the card shows instead of resetting to idle.
        return false;
      }
      var fields = parseStatus(text);
      renderConvertStatus(fields);
      return fields.state === 'running' || fields.state === 'starting';
    } catch (error) {
      renderConvertStatus({ state: 'failed', error: error && error.message });
      return false;
    }
  }

  function startConvertPolling() {
    if (convertTimer) {
      clearTimeout(convertTimer);
    }
    var tick = async function () {
      var more = await pollConvertStatus();
      convertTimer = more ? setTimeout(tick, 800) : null;
    };
    tick();
  }

  async function startConvert() {
    if (!state.convertDir) {
      toast(t('advanced.convertNoDir'), true);
      return;
    }
    var quality = Math.max(1, Math.min(100,
      Number(document.getElementById('convertQuality').value) || 80));
    // Render the bar and start polling *before* the bridge call: the card used to show
    // "还没有转换任务" until the command returned, which made the click look dead.
    state.convertStartedHere = true;
    renderConvertStatus({ state: 'starting', done: 0, total: 0, target: '' });
    setBusy(true);
    try {
      var result = await runWebui('convert-webp', [state.convertDir, String(quality)]);
      var output = resultText(result);
      if (result.code !== 0 || output.indexOf('started') !== 0) {
        throw new Error(output || t('advanced.convertFailed', { error: 'convert-webp' }));
      }
      toast(t('advanced.convertStarted'));
    } catch (error) {
      renderConvertStatus({
        state: 'failed',
        error: error && error.message ? error.message : String(error)
      });
      toast(t('advanced.convertFailed') + '：'
        + (error && error.message ? error.message : error), true);
    }
    setBusy(false);
    startConvertPolling();
  }

  // ------------------------------------------------------------------- init

  function showTab(name) {
    document.querySelectorAll('.tab').forEach(function (item) {
      item.classList.toggle('is-active', item.getAttribute('data-tab') === name);
    });
    document.querySelectorAll('.page').forEach(function (page) {
      page.classList.toggle('is-active', page.getAttribute('data-page') === name);
    });
    if (name === 'preview') {
      ensurePreview(false).then(layoutStage);
    } else {
      stopPlayback();
    }
    if (name === 'content') {
      ensureMedia();
    }
    if (name === 'advanced') {
      startConvertPolling();
    }
    window.scrollTo({ top: 0, behavior: 'auto' });
  }

  function bindTabs() {
    document.querySelectorAll('.tab').forEach(function (tab) {
      tab.addEventListener('click', function () {
        showTab(tab.getAttribute('data-tab'));
      });
    });
  }

  function bindControls() {
    document.querySelectorAll('[data-key]').forEach(function (element) {
      if (element.classList.contains('segmented')) {
        element.querySelectorAll('button').forEach(function (button) {
          button.addEventListener('click', async function () {
            var key = element.getAttribute('data-key');
            var value = button.getAttribute('data-value');
            var previous = cfg(key);
            if (value === previous) {
              return;
            }
            syncControls(key, value);
            var ok = await saveKey(key, value);
            if (!ok) {
              syncControls(key, previous);
              return;
            }
            onConfigChanged(key);
          });
        });
        return;
      }
      if (element.type === 'file') {
        return;
      }
      if (element.type === 'range') {
        element.addEventListener('input', function () {
          document.querySelectorAll('[data-value-for="' + element.getAttribute('data-key') + '"]')
            .forEach(function (label) {
              label.textContent = element.value;
            });
          if (element.getAttribute('data-key').indexOf('image.') === 0) {
            layoutStage();
          }
        });
        element.addEventListener('change', function () {
          handleControlChange(element);
        });
        return;
      }
      if (element.type === 'number') {
        element.addEventListener('change', function () {
          handleControlChange(element);
        });
        return;
      }
      if (element.classList.contains('text')) {
        element.addEventListener('input', function () {
          clearTimeout(textTimer);
          textTimer = setTimeout(function () {
            handleControlChange(element);
          }, 700);
        });
        return;
      }
      element.addEventListener('change', function () {
        handleControlChange(element);
      });
    });

    document.querySelectorAll('[data-picker]').forEach(function (button) {
      button.addEventListener('click', function () {
        var key = button.getAttribute('data-key');
        var options = state.dirs || [];
        if (button.getAttribute('data-picker') === 'sources') {
          options = options.concat(state.zips || []);
        }
        openOptions(t('content.imageDir'),
          options, cfg(key), async function (picked) {
            var ok = await saveKey(key, picked);
            if (ok) {
              if (key === 'image.dir') {
                document.getElementById('imageDirHint').textContent = picked;
                loadPreview(true);
              }
              renderAll();
            }
          });
      });
    });

    document.querySelectorAll('[data-help]').forEach(function (button) {
      button.addEventListener('click', function () {
        var key = button.getAttribute('data-help');
        var help = (S.help || {})[key];
        if (help) {
          openInfoSheet(help.title || key, help.body || '');
        }
      });
    });
  }

  /** Long press on the logo reveals the otherwise hidden boot animation patch. */
  function bindLogoLongPress() {
    var logo = document.getElementById('logo');
    if (!logo) {
      return;
    }
    var timer = null;
    var start = function () {
      clearTimeout(timer);
      timer = setTimeout(function () {
        timer = null;
        openPatchSheet();
      }, 600);
    };
    var cancel = function () {
      if (timer) {
        clearTimeout(timer);
        timer = null;
      }
    };
    logo.addEventListener('pointerdown', start);
    logo.addEventListener('pointerup', cancel);
    logo.addEventListener('pointerleave', cancel);
    logo.addEventListener('pointercancel', cancel);
    logo.addEventListener('contextmenu', function (event) {
      event.preventDefault();
    });
  }

  function openPatchSheet() {
    showSheet(t('home.patchTitle'));
    var body = document.getElementById('sheetBody');

    var warning = document.createElement('div');
    warning.className = 'patch-warning';
    warning.textContent = t('home.patchWarning');
    body.appendChild(warning);

    var intro = document.createElement('div');
    intro.className = 'help-body';
    intro.textContent = t('home.patchAsk');
    body.appendChild(intro);

    var status = document.createElement('pre');
    status.className = 'log small';
    status.textContent = (state.patchText || []).join('\n');
    body.appendChild(status);

    var list = document.createElement('div');
    list.className = 'sheet-options';
    var entries = [
      {
        label: t('home.patchEnableLoop'),
        run: function () {
          enablePatch('loop');
        }
      },
      {
        label: t('home.patchEnableRepeat'),
        run: function () {
          enablePatch('repeat');
        }
      },
      {
        label: t('home.patchDisable'),
        run: function () {
          closeSheet();
          patchAction('disable');
        }
      },
      {
        label: t('home.patchReset'),
        run: function () {
          closeSheet();
          patchAction('reset');
        }
      }
    ];
    entries.forEach(function (entry) {
      var item = document.createElement('button');
      item.className = 'option';
      item.textContent = entry.label;
      item.addEventListener('click', entry.run);
      list.appendChild(item);
    });
    body.appendChild(list);
  }

  async function enablePatch(mode) {
    closeSheet();
    await saveKey('bootanim_patch_mode', mode, { silent: true });
    var ok = await saveKey('bootanim_patch', '1', { silent: true });
    if (ok) {
      await patchAction('generate', true);
    }
  }

  function renderHelpList() {
    var container = document.getElementById('helpList');
    container.innerHTML = '';
    var help = S.help || {};
    Object.keys(help).forEach(function (key) {
      if (key.indexOf('bootanim_') === 0) {
        return;
      }
      var item = document.createElement('button');
      item.className = 'help-item';
      item.textContent = help[key].title || key;
      item.addEventListener('click', function () {
        openInfoSheet(help[key].title || key, help[key].body || '');
      });
      container.appendChild(item);
    });
  }

  function renderPreviewSourceHint() {
    var element = document.getElementById('previewSourceHint');
    if (!element) {
      return;
    }
    var source = state.previewSource || { kind: 'image' };
    var playlist = state.playlist || [];
    if (source.kind === 'all') {
      element.textContent = playlist.length
        ? t('preview.sourceAll', { count: playlist.length })
        : t('preview.sourceEmpty');
      return;
    }
    if (source.kind === 'item' && playlist[source.index]) {
      element.textContent = shortSource(playlist[source.index].source);
      return;
    }
    element.textContent = t('preview.sourceImage', { dir: cfg('image.dir') || '—' });
  }

  function openPreviewSourcePicker() {
    showSheet(t('preview.sourceTitle'));
    var body = document.getElementById('sheetBody');
    var playlist = state.playlist || [];
    var current = state.previewSource || { kind: 'image' };
    var options = [{ kind: 'image', label: t('preview.sourceImage', { dir: cfg('image.dir') || '—' }) }];
    playlist.forEach(function (item, index) {
      options.push({ kind: 'item', index: index, label: shortSource(item.source) });
    });
    if (playlist.length > 1) {
      options.push({ kind: 'all', label: t('preview.sourceAll', { count: playlist.length }) });
    }
    options.forEach(function (option) {
      var selected = option.kind === current.kind
        && (option.kind !== 'item' || option.index === current.index);
      var button = document.createElement('button');
      button.className = 'option' + (selected ? ' selected' : '');
      var label = document.createElement('span');
      label.textContent = option.label;
      button.appendChild(label);
      if (selected) {
        var mark = document.createElement('small');
        mark.textContent = '•';
        button.appendChild(mark);
      }
      button.addEventListener('click', function () {
        closeSheet();
        state.previewSource = { kind: option.kind, index: option.index || 0 };
        renderPreviewSourceHint();
        loadPreview(true);
      });
      body.appendChild(button);
    });
  }

  function bindActions() {
    document.getElementById('previewButton').addEventListener('click', previewOverlay);
    document.getElementById('reloadButton').addEventListener('click', function () {
      state.mediaInfo = null;
      refresh();
      refreshMedia();
      toast(t('common.refresh'));
    });
    document.getElementById('rebootButton').addEventListener('click', confirmReboot);
    bindLogoLongPress();
    document.getElementById('exportLog').addEventListener('click', exportLog);
    document.getElementById('playlistAdd').addEventListener('click', openPlaylistSourcePicker);
    document.getElementById('previewSourcePick').addEventListener('click', openPreviewSourcePicker);
    document.getElementById('convertSourcePick').addEventListener('click', function () {
      openOptions(t('advanced.convertSource'), state.dirs || [], state.convertDir, function (picked) {
        state.convertDir = picked;
        renderConvertCard();
      });
    });
    document.getElementById('convertStart').addEventListener('click', startConvert);
    document.getElementById('playlistUpload').addEventListener('click', function () {
      document.getElementById('playlistInput').click();
    });
    document.getElementById('playlistInput').addEventListener('change', function (event) {
      var file = event.target.files && event.target.files[0];
      uploadPlaylistZip(file).then(function () {
        event.target.value = '';
      });
    });
    document.getElementById('mediaRefresh').addEventListener('click', function () {
      refreshMedia();
      toast(t('common.refresh'));
    });
    document.getElementById('createDir').addEventListener('click', createDir);
    document.getElementById('importZip').addEventListener('click', importZipFromPath);
    document.getElementById('uploadButton').addEventListener('click', function () {
      document.getElementById('uploadInput').click();
    });
    document.getElementById('uploadInput').addEventListener('change', function (event) {
      var files = event.target.files;
      uploadFiles(files).then(function () {
        event.target.value = '';
      });
    });
    document.getElementById('previewPlay').addEventListener('click', function () {
      if (preview.playing) {
        stopPlayback();
      } else {
        startPlayback();
      }
    });
    document.getElementById('previewReset').addEventListener('click', async function () {
      var prefix = 'image.';
      ['offset_x', 'offset_y'].forEach(function (name) {
        state.config[prefix + name] = '0';
        syncControls(prefix + name, '0');
      });
      state.config[prefix + 'scale'] = '100';
      syncControls(prefix + 'scale', '100');
      layoutStage();
      await saveKey(prefix + 'offset_x', '0', { silent: true });
      await saveKey(prefix + 'offset_y', '0', { silent: true });
      await saveKey(prefix + 'scale', '100', { silent: true });
      toast(t('common.saveOk'));
    });
    document.getElementById('stageBackground').querySelectorAll('button')
      .forEach(function (button) {
        button.addEventListener('click', function () {
          document.getElementById('stageBackground').querySelectorAll('button')
            .forEach(function (item) {
              item.classList.toggle('active', item === button);
            });
          preview.background = button.getAttribute('data-value');
          document.getElementById('stage').className =
            'stage bg-' + preview.background + (preview.frames.length ? ' has-frame' : '');
        });
      });
    document.getElementById('sheetCancel').addEventListener('click', closeSheet);
    document.getElementById('sheetBackdrop').addEventListener('click', closeSheet);
    document.getElementById('themeButton').addEventListener('click', function () {
      var current = document.documentElement.getAttribute('data-theme') || 'light';
      applyTheme(current === 'light' ? 'dark' : current === 'dark' ? 'amoled' : 'light');
    });
  }

  function init() {
    applyStrings();
    initTheme();
    bindTabs();
    bindControls();
    bindActions();
    bindStage();
    renderHelpList();
    document.getElementById('stageBackground').querySelectorAll('button')
      .forEach(function (button) {
        button.classList.toggle('active', button.getAttribute('data-value') === preview.background);
      });
    document.getElementById('stage').className = 'stage bg-' + preview.background;
    refresh();
    startConvertPolling();
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', init);
  } else {
    init();
  }
})();
