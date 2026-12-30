package com.haodaer.cinema.mpv

import android.os.Handler
import android.os.Looper
import android.view.Surface
import android.view.SurfaceHolder
import com.haodaer.cinema.a.DiagLog
import com.haodaer.cinema.a.PurePrefetch

/** A track's display strings, mirroring the IjkMediaFormat surface
 * the player page reads (codec / frame rate / bit rate / channels /
 * sample rate). A missing key renders as 「—（内核不暴露）」 upstream. */
class MpvTrackFormat(private val map: Map<String, String>) {
    fun getString(key: String): String? = map[key]?.takeIf { it.isNotBlank() }
}

/** One embedded chapter mark (v0.15.29): [timeMs] from the
 * container's chapter list, [title] as authored (may be blank). */
class MpvChapter(
    val timeMs: Long,
    val title: String
)

/** One row of the track panel, mirroring the ITrackInfo fields the
 * player page uses. [mpvId] is mpv's own track id (aid/sid/vid). */
class MpvTrackInfo(
    val trackType: Int,
    val language: String?,
    val infoInline: String?,
    val format: MpvTrackFormat,
    val mpvId: Int,
    val selected: Boolean
)

/**
 * v0.15 third kernel: libmpv (self-built 0.41, route C) behind the
 * same MediaPlayer-shaped surface the IJK page consumes, so the
 * player page ports across with only engine-seam edits.
 *
 * Lifecycle mirrors IJK's async contract: setDataSource (×3 shapes)
 * → setDisplay whenever the surface exists → prepareAsync brings
 * the native chain up on a worker thread (create → options →
 * stream provider → attach surface → initialize → observe →
 * loadfile) and the prepared listener fires on mpv's file-loaded
 * event. Position/duration/pause are served from the observed
 * property cache, never by polling the native side.
 *
 * Feed shapes: SMB and local SAF items ride the jibo:// stream_cb
 * protocol over a [PositionalSource] (the shared SmbBufferedReader
 * / PFD channel readers); http(s)/WebDAV items are opened by mpv
 * natively with the source's Authorization header applied through
 * http-header-fields; anything else is handed to loadfile as-is.
 *
 * Deliberate kernel truths (labelled on the page): no Android
 * audio session exists (the AudioFx chain cannot attach), and
 * subtitles are rendered by libass inside the video surface
 * instead of the page's timed-text overlay.
 */
class MpvEngine {

    companion object {
        const val INFO_BUFFERING_START = 701
        const val INFO_BUFFERING_END = 702
        const val DECODER_AVCODEC = 1
        const val DECODER_MEDIACODEC = 2

        const val TRACK_UNKNOWN = 0
        const val TRACK_VIDEO = 1
        const val TRACK_AUDIO = 2
        const val TRACK_TIMEDTEXT = 3
        const val TRACK_SUBTITLE = 4

        const val FMT_CODEC = "codec_name_ui"
        const val FMT_FRAME_RATE = "frame_rate_ui"
        const val FMT_BIT_RATE = "bit_rate_ui"
        const val FMT_PROFILE = "codec_profile_ui"
        const val FMT_PIX_FMT = "codec_pix_fmt_ui"
        const val FMT_CHANNEL = "channel_ui"
        const val FMT_SAMPLE_RATE = "sample_rate_ui"

        /** v0.15.87: cross-engine surface handoff gate. release()
         * tears the native handle down on a background thread while
         * the next open's init attaches to the SAME Surface —
         * unsynchronized, the two native teardowns/inits race on one
         * ANativeWindow (Edge S field crashes 2026-11-05: two
         * REASON_CRASH exits during rapid item switching, both right
         * after a teardown→reopen). The gate serializes
         * {release-thread detach+destroy} against {init-thread
         * attach+init}; both sides run on worker threads, so waiting
         * here never blocks the UI. */
        val handoffGate = java.util.concurrent.locks.ReentrantLock()

        /** v0.15.88: generation sequence for the breadcrumb. */
        val genSeq = java.util.concurrent.atomic.AtomicInteger(0)

        @Volatile
        private var libsLoaded = false

        fun loadLibrariesOnce() {
            if (libsLoaded) return
            synchronized(MpvEngine::class.java) {
                if (libsLoaded) return
                System.loadLibrary("mpv")
                System.loadLibrary("jibompv")
                libsLoaded = true
            }
        }
    }

    private var onPrepared: ((MpvEngine) -> Unit)? = null
    private var onCompletion: ((MpvEngine) -> Unit)? = null
    private var onError: ((MpvEngine, Int, Int) -> Boolean)? = null
    private var onInfo: ((MpvEngine, Int, Int) -> Boolean)? = null
    private var onVideoSize: ((MpvEngine, Int, Int, Int, Int) -> Unit)? = null

    fun setOnPreparedListener(l: (MpvEngine) -> Unit) { onPrepared = l }
    fun setOnCompletionListener(l: (MpvEngine) -> Unit) { onCompletion = l }
    fun setOnErrorListener(l: (MpvEngine, Int, Int) -> Boolean) { onError = l }
    fun setOnInfoListener(l: (MpvEngine, Int, Int) -> Boolean) { onInfo = l }
    fun setOnVideoSizeChangedListener(l: (MpvEngine, Int, Int, Int, Int) -> Unit) { onVideoSize = l }

    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var bridge: MpvBridge? = null

    /** v0.15.88: engine generation breadcrumb. Every engine
     * instance takes the next number; lifecycle log lines carry
     * it so a crash captured by the black box can be attributed
     * to the generation that was opening / still tearing down
     * at the time (the .87 field crash left this ambiguous). */
    val gen: Int = genSeq.incrementAndGet()

    @Volatile private var released = false
    @Volatile private var inited = false
    @Volatile private var prepared = false
    private var bringUpStarted = false
    private var initStarted = false

    // Observed-property cache (written on the native event thread).
    @Volatile private var posSec = -1.0
    @Volatile private var durSec = -1.0
    @Volatile private var pausedFlag = true
    @Volatile private var eofFlag = false
    @Volatile private var vwCache = 0
    @Volatile private var vhCache = 0
    // 显示尺寸 dw/dh（含 SAR 口径，照小果 videoDisplaySize 优先 dw/dh）；
    // 编码尺寸 w/h 仅兜底且要按 video-rotate 互换。
    @Volatile private var dwCache = 0
    @Volatile private var dhCache = 0
    @Volatile private var rotateCache = 0

    /** v0.15.6: bring-up phase, named for the page's open deadline —
     * when an open stalls, the timeout dialog and the log state the
     * stage it died in instead of a bare "timed out" (2026-11-02
     * field case: a black-screen open with no stage evidence). */
    @Volatile
    var phase: String = "未开始"
        private set
    @Volatile private var completionFired = false

    /** v0.1.20 同引擎换集：旧文件迟到事件守卫（见 PurePrefetch）。 */
    private val loadGuard = PurePrefetch.LoadEventGuard()
    @Volatile private var loadStartedAtMs = 0L

    @Volatile private var surface: Surface? = null

    // Recorded data target (exactly one shape per open).
    private var positionalFactory: (() -> PositionalSource?)? = null
    private var plainUrl: String? = null
    private var urlHeaders: Map<String, String>? = null

    // ---------------------------------------------------------------
    // Data sources (IJK-shaped)
    // ---------------------------------------------------------------

    fun setDataSource(source: PositionalSource) {
        positionalFactory = { source }
        plainUrl = null
        urlHeaders = null
    }

    fun setDataSource(url: String) {
        plainUrl = url
        urlHeaders = null
        positionalFactory = null
    }

    fun setDataSource(url: String, headers: Map<String, String>) {
        plainUrl = url
        urlHeaders = headers
        positionalFactory = null
    }

    /** v0.15.61: whether the VO was stood down ahead of a surface
     * detach (see setDisplay). */
    private var voSuspended = false

    fun setDisplay(holder: SurfaceHolder?) {
        if (holder == null) {
            surface = null
            // v0.15.61: mpv-android's canonical ordering — stand
            // the VO down BEFORE the surface goes away, so mpv
            // releases the GPU context while the old surface is
            // still valid. Detaching the wid first and letting the
            // VO discover the dead surface later is what wedged it
            // ("Failed initializing any suitable GPU context" on
            // return, no self-retry — field-caught 2026-11-03).
            if (inited && !voSuspended) {
                try {
                    bridge?.setPropertyString("vo", "null")
                    bridge?.setPropertyString("force-window", "no")
                    voSuspended = true
                    DiagLog.log("播放", "MPV 表面撤除：VO 先行关闭（vo=null），再 detach")
                } catch (_: Throwable) {
                }
            }
            try {
                bridge?.detachSurface()
            } catch (_: Throwable) {
            }
            return
        }
        surface = holder.surface
        val b = bridge
        if (b != null && inited) {
            try {
                val r = b.attachSurface(holder.surface)
                if (r != 0) DiagLog.log("播放", "MPV attachSurface 返回 $r")
                b.setPropertyString("force-window", "yes")
                if (voSuspended) {
                    b.setPropertyString("vo", "gpu")
                    voSuspended = false
                    DiagLog.log("播放", "MPV 表面重挂：VO 已恢复（vo=gpu）")
                }
            } catch (_: Throwable) {
            }
        } else {
            kickInit()
        }
    }

    /** 表面像素尺寸变化（半屏小表面→全屏大表面/比例容器收放/旋转）：
     * vo=gpu 的 EGL 窗口按 attach 时的表面尺寸建，不重挂就按旧小
     * 表面渲染、合成器拉大到全屏=1080P 糊成像素块（v0.1.10 真机）。
     * 照 setDisplay 的既有顺序：vo 先关、detach、attach 新表面、
     * vo 恢复，EGL 按新尺寸重建。未初始化时表面尺寸由 init 时
     * attach 的现行表面决定，无需处理。 */
    fun onSurfaceResized(holder: SurfaceHolder, w: Int, h: Int) {
        val b = bridge ?: return
        if (!inited || released) return
        try {
            b.setPropertyString("vo", "null")
            b.setPropertyString("force-window", "no")
            b.detachSurface()
            surface = holder.surface
            val r = b.attachSurface(holder.surface)
            if (r != 0) DiagLog.log("播放", "MPV 表面重挂 attachSurface 返回 $r")
            b.setPropertyString("force-window", "yes")
            b.setPropertyString("vo", "gpu")
            voSuspended = false
            DiagLog.log("播放", "MPV 表面尺寸变化重挂 vo ${w}x$h")
        } catch (e: Throwable) {
            DiagLog.log("播放", "MPV 表面重挂失败 ${e.message}")
        }
    }

    // ---------------------------------------------------------------
    // Bring-up (worker threads, mirroring the proven spike order)
    // ---------------------------------------------------------------

    fun prepareAsync() {
        if (bringUpStarted) return
        bringUpStarted = true
        Thread({
            try {
                // v0.15.6: per-stage timing — a stalled bring-up now
                // leaves a log trail naming the slow stage.
                val t0 = System.nanoTime()
                fun ms(t: Long) = (System.nanoTime() - t) / 1_000_000
                phase = "加载原生库"
                loadLibrariesOnce()
                DiagLog.log("播放", "MPV 原生库已加载（${ms(t0)}ms）")
                phase = "创建句柄"
                val t1 = System.nanoTime()
                val b = MpvBridge()
                b.onEvent = { ev -> onBridgeEvent(ev) }
                // v0.15.91: create BEFORE publishing — the field
                // used to be visible (handle still 0) while
                // create() was in flight, one of the two windows
                // that fed handle 0 into native getters (the
                // switch-crash tombstone case). MpvBridge's own
                // dead-gate now also covers this, but there is no
                // reason to publish an unborn bridge at all.
                b.create()
                bridge = b
                DiagLog.log("播放", "MPV 句柄已创建（第 $gen 代，${ms(t1)}ms）")
                // v0.15.99: if release() already ran while create()
                // was in flight, it found bridge == null and tore
                // nothing down — hand the just-published bridge to
                // release() now, or this handle leaks for the whole
                // process lifetime (audit kernels M1). The rest of
                // bring-up is harmless on a dying bridge: native
                // calls are dead-gated and kickInit refuses a
                // released engine.
                if (released) release()
                phase = "设置参数"
                // The spike-proven option recipe (route C ignition),
                // plus product semantics: start paused (the page's
                // onPrepared performs the entry seek, then starts),
                // keep-open so completion leaves the last frame up
                // and single-item loop can seek back to 0, and no
                // mpv OSD (the page draws its own chrome).
                val opts = listOf(
                    "terminal" to "no",
                    "msg-level" to "all=info",
                    "vo" to "gpu",
                    // v0.15.61: mpv-android parity — no implicit
                    // window until a real surface is attached.
                    "force-window" to "no",
                    "gpu-context" to "android",
                    "ao" to "audiotrack,opensles",
                    "hwdec" to "auto",
                    "keep-open" to "yes",
                    "pause" to "yes",
                    "osd-level" to "0",
                    "input-default-bindings" to "no",
                    "input-vo-keyboard" to "no",
                    "demuxer-max-bytes" to "64MiB",
                    "cache" to "yes",
                    "sub-ass" to "yes"
                )
                for ((k, v) in opts) b.setOption(k, v)
                // v0.15.57: mpv's own log, via its log-file option —
                // the bridge never called mpv_request_log_messages,
                // so LOG_MESSAGE events never arrive and the .56
                // forwarding branch sits on a dead channel (that
                // silence was misread as "compiled fine" in the
                // 臻彩 case). log-file needs no bridge change; the
                // activity drains it into DiagLog via drainMpvLog().
                mpvLogFilePath?.let { path ->
                    try { b.setOption("log-file", path) } catch (_: Exception) { }
                }
                // 极播I 反馈#3 实证：MPV 内置 CA 验不过文件主机证书
                // (curl SSL peer certificate not OK)，配 Mozilla CA 包
                // tls-ca-file 正常验，不关 tls-verify。
                tlsCaFilePath?.let { path ->
                    try { b.setOption("tls-ca-file", path) } catch (_: Exception) { }
                }
                val factory = positionalFactory
                b.setStreamProvider(SourceStreamProvider { factory?.invoke() })
                DiagLog.log("播放", "MPV 引擎已创建（第 $gen 代），等待表面/初始化")
                kickInit()
            } catch (t: Throwable) {
                DiagLog.log("播放", "MPV 引擎创建失败：${t.message}")
                postError(-1, 0)
            }
        }, "mpv-engine-init").start()
    }

    @Synchronized
    private fun kickInit() {
        if (inited || initStarted || released) return
        val b = bridge ?: return
        val s = surface ?: return
        initStarted = true
        phase = "初始化"
        Thread({
            try {
                // v0.15.87: wait out the previous engine's native
                // teardown before touching the shared surface (see
                // handoffGate). A long wait is itself evidence, so
                // it is logged when it exceeds 50ms.
                val waitStart = System.nanoTime()
                handoffGate.lock()
                val waitedMs = (System.nanoTime() - waitStart) / 1_000_000
                if (waitedMs > 50) {
                    DiagLog.log("播放", "MPV 引擎交接（第 $gen 代）：等待上一引擎销毁 ${waitedMs}ms 后初始化")
                }
                val r: Int
                try {
                    b.attachSurface(s)
                    r = b.init()
                } finally {
                    handoffGate.unlock()
                }
                if (r < 0) {
                    DiagLog.log("播放", "MPV 初始化失败 r=$r")
                    postError(r, 0)
                    return@Thread
                }
                inited = true
                b.observe("time-pos", MpvBridge.FORMAT_DOUBLE)
                b.observe("duration", MpvBridge.FORMAT_DOUBLE)
                b.observe("pause", MpvBridge.FORMAT_FLAG)
                b.observe("eof-reached", MpvBridge.FORMAT_FLAG)
                b.observe("width", MpvBridge.FORMAT_INT64)
                b.observe("height", MpvBridge.FORMAT_INT64)
                b.observe("dwidth", MpvBridge.FORMAT_INT64)
                b.observe("dheight", MpvBridge.FORMAT_INT64)
                b.observe("video-rotate", MpvBridge.FORMAT_INT64)
                b.observe("paused-for-cache", MpvBridge.FORMAT_FLAG)
                doLoad(b)
            } catch (t: Throwable) {
                DiagLog.log("播放", "MPV 初始化异常：${t.message}")
                postError(-2, 0)
            }
        }, "mpv-engine-attach").start()
    }

    private fun doLoad(b: MpvBridge) {
        completionFired = false
        eofFlag = false
        prepared = false
        // 换集清旧文件观测缓存，迟到 prop 不许冒充新集尺寸/进度
        posSec = -1.0; durSec = -1.0
        vwCache = 0; vhCache = 0; dwCache = 0; dhCache = 0
        loadStartedAtMs = android.os.SystemClock.elapsedRealtime()
        loadGuard.beginLoad(loadStartedAtMs)
        val url = plainUrl
        val r = when {
            positionalFactory != null -> {
                DiagLog.log("播放", "MPV 打开（第 $gen 代，stream_cb 喂流）")
                b.loadFile("jibo://item")
            }
            url != null -> {
                val hdrs = urlHeaders
                if (!hdrs.isNullOrEmpty()) {
                    // http-header-fields 是逗号分隔列表，UA 里带逗号会把
                    // 头字段撑坏（极播I 真机 MPV -13/4 打开失败）。UA/Referer
                    // 走 mpv 专用 user-agent/referrer 选项，其余头值转义逗号。
                    hdrs.entries.firstOrNull { it.key.equals("User-Agent", true) }
                        ?.let { b.setPropertyString("user-agent", it.value) }
                    hdrs.entries.firstOrNull { it.key.equals("Referer", true) }
                        ?.let { b.setPropertyString("referrer", it.value) }
                    val rest = hdrs.entries.filter {
                        !it.key.equals("User-Agent", true) && !it.key.equals("Referer", true)
                    }
                    val joined = rest.joinToString(",") {
                        "${it.key}: ${it.value.replace("\\", "\\\\").replace(",", "\\,")}"
                    }
                    b.setPropertyString("http-header-fields", joined)
                } else {
                    b.setPropertyString("http-header-fields", "")
                }
                DiagLog.log("播放", "MPV 打开（第 $gen 代，直连 URL）")
                b.loadFile(url)
            }
            else -> {
                postError(-3, 0)
                return
            }
        }
        phase = "等待出画"
        if (r < 0) DiagLog.log("播放", "MPV loadfile 返回 r=$r")
    }

    // ---------------------------------------------------------------
    // Events from the native event thread
    // ---------------------------------------------------------------

    private fun onBridgeEvent(ev: String) {
        try {
            when {
                ev.startsWith("log|") -> {
                    // v0.15.56: mpv's own messages used to be dropped
                    // here, which left shader compile errors invisible
                    // and cost two blind fix rounds (.54/.55). Forward
                    // warnings/errors wholesale, plus shader-related
                    // lines at any level, into the diagnostic log.
                    val parts = ev.split("|", limit = 4)
                    if (parts.size < 4) return
                    val level = parts[2]
                    val text = parts[3].trim()
                    if (text.isEmpty()) return
                    val keep = level == "warn" || level == "error" || level == "fatal" ||
                        text.contains("shader", ignoreCase = true) ||
                        text.contains("glsl", ignoreCase = true)
                    if (keep) {
                        DiagLog.log("MPV", "[$level] ${parts[1]}: ${text.take(4000)}")
                    }
                }
                ev.startsWith("prop|") -> {
                    val parts = ev.split("|")
                    if (parts.size < 3) return
                    val name = parts[1]
                    val value = parts[2]
                    when (name) {
                        "time-pos" -> posSec = value.toDoubleOrNull() ?: -1.0
                        "duration" -> durSec = value.toDoubleOrNull() ?: -1.0
                        "pause" -> pausedFlag = value == "1"
                        "eof-reached" -> {
                            val eof = value == "1"
                            eofFlag = eof
                            if (eof) fireCompletion() else completionFired = false
                        }
                        "width" -> {
                            vwCache = value.toIntOrNull() ?: 0
                            postVideoSize()
                        }
                        "height" -> {
                            vhCache = value.toIntOrNull() ?: 0
                            postVideoSize()
                        }
                        "dwidth" -> {
                            dwCache = value.toIntOrNull() ?: 0
                            postVideoSize()
                        }
                        "dheight" -> {
                            dhCache = value.toIntOrNull() ?: 0
                            postVideoSize()
                        }
                        "video-rotate" -> {
                            rotateCache = value.toIntOrNull() ?: 0
                            postVideoSize()
                        }
                        "paused-for-cache" -> {
                            val what = if (value == "1") INFO_BUFFERING_START else INFO_BUFFERING_END
                            mainHandler.post {
                                if (!released) onInfo?.invoke(this, what, 0)
                            }
                        }
                    }
                }
                ev == "event|file-loaded" -> {
                    loadGuard.onFileLoaded()
                    prepared = true
                    DiagLog.log("播放", "MPV 出画（第 $gen 代 load#${loadGuard.loadSeq}，loadfile 后 ${android.os.SystemClock.elapsedRealtime() - loadStartedAtMs}ms）")
                    // 出画时直读一次显示尺寸补比例，防 observe 缓存卡 0
                    // 导致容器不收缩、竖屏源硬拉满（真机证据）。
                    runCatching { videoSizeLive() }
                    postVideoSize()
                    phase = "已就绪"
                    mainHandler.post {
                        if (!released) onPrepared?.invoke(this)
                    }
                }
                ev == "event|start-file" -> {
                    loadGuard.onStartFile()
                    completionFired = false
                    eofFlag = false
                    prepared = false
                }
                ev.startsWith("event|end-file|") -> {
                    // 同引擎换集：旧文件迟到 end-file 不许触发换档/连播
                    if (loadGuard.ignoreEndFile(android.os.SystemClock.elapsedRealtime())) {
                        DiagLog.log("播放", "MPV 忽略旧文件迟到 end-file（load#${loadGuard.loadSeq}）")
                        return
                    }
                    val reason = Regex("reason=(-?\\d+)").find(ev)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    val error = Regex("error=(-?\\d+)").find(ev)?.groupValues?.get(1)?.toIntOrNull() ?: 0
                    if (error != 0) {
                        DiagLog.log("播放", "MPV end-file 错误 reason=$reason error=$error")
                        postError(error, reason)
                    } else if (reason == 0) {
                        fireCompletion()
                    }
                }
            }
        } catch (_: Throwable) {
            // Event parsing must never kill the native event thread.
        }
    }

    private fun postVideoSize() {
        // 换集等待 start-file 的短窗口内，尺寸 prop 可能是旧文件的
        if (loadGuard.isAwaitingStart(android.os.SystemClock.elapsedRealtime())) return
        // 显示尺寸优先；只有编码尺寸时旋转 90/270 宽高互换（照小果口径）。
        var w = dwCache
        var h = dhCache
        if (w <= 0 || h <= 0) {
            w = vwCache; h = vhCache
            val r = ((rotateCache % 360) + 360) % 360
            if (r == 90 || r == 270) { val t = w; w = h; h = t }
        }
        if (w <= 0 || h <= 0) return
        val fw = w; val fh = h
        mainHandler.post {
            if (!released) onVideoSize?.invoke(this, fw, fh, 1, 1)
        }
    }

    private fun fireCompletion() {
        if (released || completionFired || !prepared) return
        completionFired = true
        mainHandler.post {
            if (!released) onCompletion?.invoke(this)
        }
    }

    private fun postError(what: Int, extra: Int) {
        mainHandler.post {
            if (!released) onError?.invoke(this, what, extra)
        }
    }

    // ---------------------------------------------------------------
    // Transport + properties (IJK-shaped)
    // ---------------------------------------------------------------

    fun start() {
        try {
            bridge?.setPropertyString("pause", "no")
        } catch (_: Throwable) {
        }
    }

    fun pause() {
        try {
            bridge?.setPropertyString("pause", "yes")
        } catch (_: Throwable) {
        }
    }

    fun stop() {
        try {
            if (inited) bridge?.command("stop")
        } catch (_: Throwable) {
        }
    }

    fun release() {
        released = true
        val b = bridge
        bridge = null
        Thread({
            // v0.15.87: the teardown holds the handoff gate so the
            // next engine's init cannot attach to the shared
            // surface until this destroy has fully completed.
            handoffGate.lock()
            try {
                try {
                    b?.detachSurface()
                } catch (_: Throwable) {
                }
                try {
                    b?.destroy()
                } catch (_: Throwable) {
                }
                // v0.15.88: destroy-complete breadcrumb (gen-tagged) —
                // pairs with the create/open lines so the log alone
                // can prove whether a generation was fully gone
                // before the next one opened.
                DiagLog.log("播放", "MPV 引擎销毁完成（第 $gen 代）")
            } finally {
                handoffGate.unlock()
            }
        }, "mpv-engine-release").start()
    }

    fun seekTo(ms: Long) {
        val b = bridge ?: return
        if (!inited) return
        completionFired = false
        try {
            b.command("seek", String.format(java.util.Locale.US, "%.3f", ms / 1000.0), "absolute")
        } catch (_: Throwable) {
        }
    }

    fun setSpeed(v: Float) {
        try {
            bridge?.setPropertyDouble("speed", v.toDouble())
        } catch (_: Throwable) {
        }
    }

    /** 画面比例照小果：显示尺寸由页面按真实比例算好、表面容器收成视频比例，
     * MPV 内层只管填满该容器（keepaspect no + panscan 0），容器比例=视频比例
     * 故不拉伸；适应/拉伸/裁剪三档全在容器尺寸上分，不再靠 mpv 内部黑边。
     * mode 参数保留兼容调用方。 */
    fun setVideoScaleMode(mode: Int, aspectKnown: Boolean = true) {
        try {
            val b = bridge ?: return
            b.setPropertyDouble("panscan", 0.0)
            // 比例未知时先 keepaspect=yes 让 mpv 自己保比例，拿到
            // 显示尺寸、容器收好后再切 no 填满，防未知期硬拉变形。
            b.setPropertyString("keepaspect", if (aspectKnown) "no" else "yes")
        } catch (_: Throwable) {
        }
    }

    /** Anime4K super-resolution (v0.15.2): [paths] are the extracted
     * .glsl files in chain order (Restore, then Upscale); an empty
     * list clears the chain. Runtime property — applies immediately
     * and survives loadfile on this handle. The exact mechanism the
     * spike verified against this libmpv build. */
    fun setSuperRes(paths: List<String>) {
        try {
            bridge?.setPropertyString("glsl-shaders", paths.joinToString(":"))
        } catch (_: Throwable) {
        }
    }

    /** 至臻色彩 stage 1 (v0.15.54): libplacebo's built-in deband
     * at the mildest useful setting — gradients are cleaned
     * BEFORE the color/sharpen stages, which would otherwise
     * amplify banding. Off restores mpv's default (no deband).
     * Runtime properties; the page re-applies on every open. */
    /** v0.15.57: where mpv writes its own log (set by the
     * activity before start; see the log-file option above). */
    @Volatile
    var mpvLogFilePath: String? = null
    var tlsCaFilePath: String? = null

    private var mpvLogOffset = 0L

    /** uptimeMillis of the last drained error line that mentions a
     * shader — the precision rewrite's compile assertion reads this
     * (a rewritten shader that fails to compile lands here). */
    @Volatile
    var shaderErrorAtMs: Long = 0L
        private set

    /** uptimeMillis of the last drained "Failed initializing any
     * suitable GPU context" error — the background-return black
     * screen's signature (field-caught 2026-11-03 13:38). The
     * activity's self-heal watch reads this. */
    @Volatile
    var voContextErrorAtMs: Long = 0L
        private set

    /** Drain new mpv log lines into DiagLog: errors/warnings
     * wholesale, plus anything shader-related at any level.
     * Called from the activity's 1 s tick and around chain
     * changes, so a shader compile error lands in the exported
     * diagnostic log with its stage context. Bounded per call. */
    fun drainMpvLog() {
        val path = mpvLogFilePath ?: return
        try {
            val f = java.io.File(path)
            if (!f.exists()) return
            val len = f.length()
            if (len < mpvLogOffset) mpvLogOffset = 0L
            if (len == mpvLogOffset) return
            val want = minOf(len - mpvLogOffset, 65536L).toInt()
            val buf = ByteArray(want)
            // v0.15.99: use{} — an exception between open and the
            // old manual close() leaked one fd per 1s tick.
            val n = java.io.RandomAccessFile(f, "r").use { raf ->
                raf.seek(mpvLogOffset)
                raf.read(buf)
            }
            if (n <= 0) return
            mpvLogOffset += n
            var kept = 0
            var keptErr = 0
            for (line in String(buf, 0, n, Charsets.UTF_8).split('\n')) {
                val t = line.trim()
                if (t.isEmpty()) continue
                val seg = t.split("][")
                val lvl = if (seg.size >= 2) seg[1].trim() else ""
                val isErr = lvl == "e" || lvl == "f"
                val keep = isErr || lvl == "w" ||
                    t.contains("shader", ignoreCase = true) ||
                    t.contains("glsl", ignoreCase = true)
                // Error bursts (a failing shader's full source
                // dump + the compiler's verdict) get a far bigger
                // budget than routine lines — the .57 field run's
                // 30-line shared cap truncated the dump before the
                // actual error text.
                if (keep && if (isErr) keptErr < 200 else kept < 30) {
                    if (isErr) keptErr++ else kept++
                    if (isErr && (t.contains("shader", ignoreCase = true) ||
                            t.contains("glsl", ignoreCase = true))
                    ) {
                        shaderErrorAtMs =
                            android.os.SystemClock.uptimeMillis()
                    }
                    if (isErr && t.contains(
                            "Failed initializing any suitable GPU context"
                        )
                    ) {
                        voContextErrorAtMs =
                            android.os.SystemClock.uptimeMillis()
                    }
                    DiagLog.log("MPV", t.take(1200))
                }
            }
        } catch (_: Exception) {
        }
    }

    fun setDeband(on: Boolean) {
        try {
            val b = bridge ?: return
            if (on) {
                b.setPropertyString("deband", "yes")
                b.setPropertyString("deband-iterations", "1")
                b.setPropertyString("deband-grain", "4")
            } else {
                b.setPropertyString("deband", "no")
            }
        } catch (_: Throwable) {
        }
    }

    /** HDR / Dolby Vision verdict for the current stream, from
     * the same video-params the info dialog names: transfer
     * pq/hlg is decisive; otherwise sig-peak above the SDR
     * reference (1.0) means HDR. null while mpv has not
     * published params yet (stream still opening) — callers
     * must treat that as "unknown", not as SDR. */
    fun hdrContentState(): Boolean? {
        return try {
            val b = bridge ?: return null
            val gamma = b.getPropertyString("video-params/gamma")
            if (gamma == "pq" || gamma == "hlg") return true
            val peak = b.getPropertyDouble("video-params/sig-peak")
            if (!peak.isNaN() && peak > 0.0) return peak > 1.01
            if (!gamma.isNullOrBlank()) return false
            null
        } catch (_: Throwable) {
            null
        }
    }

    /** Frame interpolation (v0.15.7): on = video-sync
     * display-resample + interpolation + tscale=oversample — mpv
     * blends across source frames at the display rate (temporal
     * smoothing, not motion estimation). Off restores mpv's
     * default cadence (video-sync=audio). Runtime properties;
     * the page re-applies the saved state on every open.
     * v0.15.36: [blend]=false keeps the resample pacing but skips
     * the mixing pass (integer fps×Hz ratios, where blending is a
     * mathematical no-op); [vdrop] selects display-resample-vdrop
     * for weak GPUs. blend-subtitles follows the on state so
     * subtitle changes are blended with the video instead of
     * popping against it (CN mpv-config consensus). */
    fun setInterpolation(
        on: Boolean,
        tscale: String = "oversample",
        blend: Boolean = true,
        vdrop: Boolean = false
    ) {
        try {
            val b = bridge ?: return
            if (on) {
                b.setPropertyString(
                    "video-sync",
                    if (vdrop) "display-resample-vdrop" else "display-resample"
                )
                if (blend) {
                    b.setPropertyString("tscale", tscale)
                    b.setPropertyString("interpolation", "yes")
                } else {
                    b.setPropertyString("interpolation", "no")
                }
                b.setPropertyString("blend-subtitles", "yes")
            } else {
                b.setPropertyString("interpolation", "no")
                b.setPropertyString("video-sync", "audio")
                b.setPropertyString("blend-subtitles", "no")
            }
        } catch (_: Throwable) {
        }
    }

    /** v0.15.8: live readback of the interpolation state for the
     * info dialog — what the core ACTUALLY runs (video-sync mode,
     * interpolation flag, display-fps = the rate the resampler
     * presents at), never just the requested toggle state. */
    fun interpReadback(): Triple<String, Boolean, Double> {
        val b = bridge ?: return Triple("", false, 0.0)
        return try {
            val sync = b.getPropertyString("video-sync") ?: ""
            val interp = b.getPropertyString("interpolation") ?: ""
            val dfps = b.getPropertyDouble("display-fps")
            Triple(sync, interp == "yes", if (dfps.isNaN()) 0.0 else dfps)
        } catch (_: Throwable) {
            Triple("", false, 0.0)
        }
    }

    /** v0.15.9: cumulative video-output dropped frames
     * (vo-frame-drop-count). The page's sampler watches the DELTA
     * over ~5s windows and steps the super-res ladder down when
     * the GPU falls behind — the load signal temperature alone
     * misses. -1 when unreadable. */
    fun frameDropCount(): Long {
        return try {
            val b = bridge ?: return -1L
            val v = b.getPropertyDouble("vo-frame-drop-count")
            if (v.isNaN()) -1L else v.toLong()
        } catch (_: Throwable) {
            -1L
        }
    }

    /** v0.15.38: cumulative decoder dropped frames
     * (decoder-frame-drop-count) — frames the decoder failed
     * to produce in time, counted separately from the vo-side
     * drops above. The smart arbiter reads the split to tell
     * decode-bound stutter (GPU clock cannot help) from
     * render-bound stutter (it can). -1 when unreadable. */
    fun decoderDropCount(): Long {
        return try {
            val b = bridge ?: return -1L
            val v = b.getPropertyDouble("decoder-frame-drop-count")
            if (v.isNaN()) -1L else v.toLong()
        } catch (_: Throwable) {
            -1L
        }
    }

    /** v0.15.38: cumulative mistimed frames
     * (mistimed-frame-count) — frames that were decoded and
     * rendered but missed their presentation slot. -1 when
     * unreadable. */
    fun mistimedCount(): Long {
        return try {
            val b = bridge ?: return -1L
            val v = b.getPropertyDouble("mistimed-frame-count")
            if (v.isNaN()) -1L else v.toLong()
        } catch (_: Throwable) {
            -1L
        }
    }

    /** Container frame rate (fps) as demuxed — the value the page's
     * refresh-rate matching asks the display to follow. 0 when the
     * container does not declare one. */
    fun containerFps(): Double = try {
        bridge?.getPropertyDouble("container-fps") ?: 0.0
    } catch (_: Throwable) {
        0.0
    }

    /** Load an external subtitle file (v0.15.2): mpv's sub-add —
     * SRT/ASS/VTT all welcome, rendered by libass in-surface like
     * embedded subs. [select] picks it immediately; adds after the
     * first pass false ("auto": never steal an existing selection). */
    fun addSubtitle(path: String, select: Boolean) {
        try {
            bridge?.command("sub-add", path, if (select) "select" else "auto")
        } catch (_: Throwable) {
        }
    }

    /** Load an external audio file (v0.15.29): mpv's audio-add, the
     * sibling of sub-add. [path] must be a real filesystem path —
     * the page copies picked documents into the cache dir first. */
    fun addAudioTrack(path: String, select: Boolean) {
        try {
            bridge?.command("audio-add", path, if (select) "select" else "auto")
        } catch (_: Throwable) {
        }
    }

    /** Embedded chapters (v0.15.29), read through mpv's per-index
     * property paths (chapter-list/<i>/time|title). Empty when the
     * container carries no chapter marks. */
    fun chapters(): List<MpvChapter> {
        val b = bridge ?: return emptyList()
        val n = try {
            b.getPropertyDouble("chapter-count").toInt()
        } catch (_: Throwable) {
            0
        }
        if (n <= 0) return emptyList()
        // Bug-hunt C9: cap like trackInfo — a malformed container
        // reporting a huge chapter-count must not spin reading
        // native properties forever.
        return (0 until minOf(n, 512)).mapNotNull { i ->
            val t = try {
                b.getPropertyDouble("chapter-list/$i/time")
            } catch (_: Throwable) {
                Double.NaN
            }
            if (t.isNaN() || t < 0) null
            else MpvChapter(
                (t * 1000).toLong(),
                try {
                    b.getPropertyString("chapter-list/$i/title") ?: ""
                } catch (_: Throwable) {
                    ""
                }
            )
        }
    }

    /** Index of the chapter the playhead is currently inside,
     * or -1 when before the first chapter / no chapters. */
    fun currentChapterIndex(): Int = try {
        bridge?.getPropertyDouble("chapter")?.toInt() ?: -1
    } catch (_: Throwable) {
        -1
    }

    /** Replace the whole audio filter chain (v0.15.29). [spec] is
     * the mpv `af` list syntax (comma-separated); "" clears it. */
    fun setAudioFilterChain(spec: String) {
        try {
            bridge?.setPropertyString("af", spec)
        } catch (_: Throwable) {
        }
    }

    /** Channel layout request (v0.15.29): mpv's audio-channels
     * property ("auto" / "stereo" / "mono"). Reversed stereo rides
     * the af chain instead (a pan filter), not this property. */
    fun setAudioChannels(layout: String) {
        try {
            bridge?.setPropertyString("audio-channels", layout)
        } catch (_: Throwable) {
        }
    }

    val isPlaying: Boolean
        get() = inited && prepared && !pausedFlag && !eofFlag && !released

    val currentPosition: Long
        get() = if (posSec > 0) (posSec * 1000).toLong() else 0L

    val duration: Long
        get() = if (durSec > 0) (durSec * 1000).toLong() else -1L

    val videoWidth: Int get() = vwCache
    val videoHeight: Int get() = vhCache

    /** v0.15.6: live video size read straight from mpv's
     * video-params. The observed width/height caches have been
     * seen stuck at 0 on device (the info dialog showed 0×0
     * mid-playback), so renderers ask mpv directly and treat the
     * caches as fallback. (0, 0) = no size available. */
    fun videoSizeLive(): Pair<Int, Int> {
        val b = bridge
        if (b != null && inited) {
            try {
                // 显示尺寸优先 dw/dh（含 SAR/旋转口径，照小果 videoDisplaySize），
                // 读不到再落编码尺寸 w/h
                var w = b.getPropertyDouble("video-params/dw").toInt()
                var h = b.getPropertyDouble("video-params/dh").toInt()
                if (w <= 0 || h <= 0) {
                    w = b.getPropertyDouble("video-params/w").toInt()
                    h = b.getPropertyDouble("video-params/h").toInt()
                }
                if (w > 0 && h > 0) {
                    vwCache = w
                    vhCache = h
                    dwCache = w
                    dhCache = h
                    return w to h
                }
            } catch (_: Throwable) {
            }
        }
        return vwCache to vhCache
    }

    /** v0.1.5 极播I 真机反馈：性能面板固定显 1920×1080、
     * 实际源没 1080。video-params 是解码/滤镜后的尺寸口径，
     * 面板要的是源本身——读选中视频轨的 demux-w/demux-h
     * （容器里编码的源尺寸）与 demux-bitrate。读不到回
     * (0,0,0)，调用方再落 video-params 兜底，绝不写死。 */
    fun sourceVideoSizeBitrate(): Triple<Int, Int, Long> {
        val b = bridge
        if (b == null || !inited) return Triple(0, 0, 0L)
        return try {
            val count = minOf(b.getPropertyDouble("track-list/count").toInt(), 256)
            var fallback = Triple(0, 0, 0L)
            for (i in 0 until count) {
                val base = "track-list/$i"
                if (b.getPropertyString("$base/type") != "video") continue
                val w = b.getPropertyDouble("$base/demux-w").toInt()
                val h = b.getPropertyDouble("$base/demux-h").toInt()
                val br = b.getPropertyDouble("$base/demux-bitrate")
                val bps = if (!br.isNaN() && br > 0) br.toLong() else 0L
                if (w <= 0 || h <= 0) continue
                if (b.getPropertyString("$base/selected") == "yes") {
                    return Triple(w, h, bps)
                }
                if (fallback.first == 0) fallback = Triple(w, h, bps)
            }
            fallback
        } catch (_: Throwable) {
            Triple(0, 0, 0L)
        }
    }

    /** mpv renders into its own AudioTrack; there is no Android
     * audio session to attach the FX chain to. Always 0, and the
     * page treats 0 as "FX unavailable on this kernel". */
    val audioSessionId: Int get() = 0

    val videoDecoder: Int
        get() = try {
            val hw = bridge?.getPropertyString("hwdec-current")
            if (hw.isNullOrBlank() || hw == "no") DECODER_AVCODEC else DECODER_MEDIACODEC
        } catch (_: Throwable) {
            DECODER_AVCODEC
        }

    val videoOutputFramesPerSecond: Float
        get() = try {
            val v = bridge?.getPropertyDouble("estimated-vf-fps") ?: Double.NaN
            if (v.isNaN() || v <= 0) 0f else v.toFloat()
        } catch (_: Throwable) {
            0f
        }

    /** Extra info for the page's info dialog: current hwdec string. */
    fun hwdecText(): String = try {
        bridge?.getPropertyString("hwdec-current") ?: "—"
    } catch (_: Throwable) {
        "—"
    }

    /** v0.15.83: re-issue loadfile on the live handle —
     * the startup-stall watchdog's one remedy. Surface,
     * options and the pause property all live on the
     * handle, not the load, so they survive; the prepared
     * listener fires again on file-loaded. Runs on a
     * worker thread: loadfile can block on a sick source. */
    fun reload() {
        val b = bridge ?: return
        if (!inited || released) return
        Thread({
            try {
                doLoad(b)
            } catch (t: Throwable) {
                DiagLog.log("播放", "MPV 重开流异常：${t.message}")
            }
        }, "mpv-engine-reload").start()
    }

    /**
     * v0.1.20 切集复用：同句柄 loadfile replace 换集，不销毁
     * 引擎——表面/选项/pause/臻彩着色器链都存活，省掉整引擎
     * 重建的交接等待与着色器重编译（小果切集不卡靠的正是
     * 播放器复用）。hwdec=auto 在 loadfile 时按新流编码重协商。
     * 引擎还没初始化好/已释放返回 false，调用方回落整引擎重建。
     */
    fun load(url: String): Boolean {
        val b = bridge ?: return false
        if (!inited || released) return false
        plainUrl = url
        urlHeaders = null
        positionalFactory = null
        Thread({
            try {
                DiagLog.log("播放", "MPV 复用引擎换集 loadfile（第 $gen 代）")
                doLoad(b)
            } catch (t: Throwable) {
                DiagLog.log("播放", "MPV 复用换集异常：${t.message}")
                postError(-4, 0)
            }
        }, "mpv-engine-load").start()
        return true
    }

    /** True while mpv waits on its demuxer cache — the
     * "opened but nothing arrives" stall shape. */
    fun isPausedForCache(): Boolean {
        return try {
            bridge?.getPropertyString("paused-for-cache") == "yes"
        } catch (_: Throwable) {
            false
        }
    }

    /** Demuxer cache fill rate in bytes/sec; -1 unknown. */
    fun cacheSpeed(): Long {
        return try {
            val v = bridge?.getPropertyDouble("cache-speed") ?: -1.0
            if (v >= 0) v.toLong() else -1L
        } catch (_: Throwable) {
            -1L
        }
    }

    /** v0.15.82: container-reported total file size in
     * bytes (mpv "file-size"); -1 when the source cannot
     * report one (some streams). Feeds the bitrate defence
     * verdict (size × 8 ÷ duration). */
    fun fileSizeBytes(): Long {
        return try {
            val v = bridge?.getPropertyDouble("file-size") ?: -1.0
            if (v > 0) v.toLong() else -1L
        } catch (_: Throwable) {
            -1L
        }
    }

    fun videoCodecText(): String = try {
        bridge?.getPropertyString("video-codec") ?: ""
    } catch (_: Throwable) {
        ""
    }

    /** Color description for the info dialog, from mpv's own
     * video-params (primaries / gamma / light). "—" when the
     * stream carries nothing readable. */
    fun colorText(): String {
        return try {
            val b = bridge ?: return "—"
            val prim = b.getPropertyString("video-params/primaries")
            val gamma = b.getPropertyString("video-params/gamma")
            val light = b.getPropertyString("video-params/light")
            val parts = listOfNotNull(
                prim?.takeIf { it.isNotBlank() },
                gamma?.takeIf { it.isNotBlank() },
                light?.takeIf { it.isNotBlank() }
            )
            if (parts.isEmpty()) "—" else parts.joinToString(" · ")
        } catch (_: Throwable) {
            "—"
        }
    }

    // ---------------------------------------------------------------
    // Tracks (built on demand from track-list properties)
    // ---------------------------------------------------------------

    val trackInfo: Array<MpvTrackInfo>
        get() {
            val b = bridge ?: return emptyArray()
            if (!inited) return emptyArray()
            return try {
                val rawCount = b.getPropertyDouble("track-list/count").toInt()
                if (rawCount <= 0) return emptyArray()
                // Bug-hunt F20: truncate at a sane ceiling instead
                // of returning nothing — a many-track file used to
                // lose its whole track panel past 64 tracks.
                val count = minOf(rawCount, 256)
                val containerFps = b.getPropertyDouble("container-fps")
                val pixFmt = b.getPropertyString("video-params/pixelformat")
                val out = ArrayList<MpvTrackInfo>(count)
                for (i in 0 until count) {
                    val base = "track-list/$i"
                    val type = when (b.getPropertyString("$base/type")) {
                        "video" -> TRACK_VIDEO
                        "audio" -> TRACK_AUDIO
                        "sub" -> TRACK_SUBTITLE
                        else -> TRACK_UNKNOWN
                    }
                    val id = b.getPropertyDouble("$base/id").toInt()
                    val title = b.getPropertyString("$base/title")
                    val lang = b.getPropertyString("$base/lang")
                    val codec = b.getPropertyString("$base/codec")
                    val selected = b.getPropertyString("$base/selected") == "yes"
                    val map = HashMap<String, String>()
                    codec?.let { map[FMT_CODEC] = it }
                    when (type) {
                        TRACK_VIDEO -> {
                            if (!containerFps.isNaN() && containerFps > 0) {
                                map[FMT_FRAME_RATE] =
                                    if (containerFps == containerFps.toLong().toDouble())
                                        "${containerFps.toLong()} fps"
                                    else String.format(java.util.Locale.US, "%.2f fps", containerFps)
                            }
                            pixFmt?.let { map[FMT_PIX_FMT] = it }
                        }
                        TRACK_AUDIO -> {
                            val ch = b.getPropertyDouble("$base/demux-channel-count")
                            if (!ch.isNaN() && ch > 0) map[FMT_CHANNEL] = ch.toInt().toString()
                            val sr = b.getPropertyDouble("$base/demux-samplerate")
                            if (!sr.isNaN() && sr > 0) map[FMT_SAMPLE_RATE] = "${sr.toLong()} Hz"
                        }
                    }
                    val br = b.getPropertyDouble("$base/demux-bitrate")
                    if (!br.isNaN() && br > 0) map[FMT_BIT_RATE] = fmtBitrate(br.toLong())
                    out += MpvTrackInfo(
                        trackType = type,
                        language = lang,
                        infoInline = title?.takeIf { it.isNotBlank() } ?: codec,
                        format = MpvTrackFormat(map),
                        mpvId = id,
                        selected = selected
                    )
                }
                out.toTypedArray()
            } catch (_: Throwable) {
                emptyArray()
            }
        }

    /** Index into [trackInfo] of the selected track of [type], -1. */
    fun getSelectedTrack(type: Int): Int {
        val infos = trackInfo
        return infos.indexOfFirst { it.trackType == type && it.selected }
    }

    fun selectTrack(arrayIndex: Int) {
        val t = trackInfo.getOrNull(arrayIndex) ?: return
        val prop = when (t.trackType) {
            TRACK_AUDIO -> "aid"
            TRACK_SUBTITLE, TRACK_TIMEDTEXT -> "sid"
            TRACK_VIDEO -> "vid"
            else -> return
        }
        try {
            bridge?.setPropertyString(prop, t.mpvId.toString())
        } catch (_: Throwable) {
        }
    }

    fun deselectTrack(arrayIndex: Int) {
        val t = trackInfo.getOrNull(arrayIndex) ?: return
        val prop = when (t.trackType) {
            TRACK_AUDIO -> "aid"
            TRACK_SUBTITLE, TRACK_TIMEDTEXT -> "sid"
            TRACK_VIDEO -> "vid"
            else -> return
        }
        try {
            bridge?.setPropertyString(prop, "no")
        } catch (_: Throwable) {
        }
    }

    private fun fmtBitrate(bps: Long): String = when {
        bps >= 1_000_000 -> String.format(java.util.Locale.US, "%.1f Mbps", bps / 1_000_000.0)
        bps >= 1_000 -> "${bps / 1_000} kbps"
        else -> "$bps bps"
    }
}
