@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.haodaer.cinema.a

import android.app.Activity
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.DocumentsContract
import android.view.PixelCopy
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.Star
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import coil.compose.AsyncImage
import com.haodaer.cinema.mpv.MpvEngine
import tv.danmaku.ijk.media.player.IjkMediaPlayer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

private data class ThemeChoice(val name: String, val primary: Color, val asset: String)
private val THEMES = listOf(
    ThemeChoice("原色", Color(0xFF22A05A), "xiaoji-yuanse.webp"),
    ThemeChoice("天蓝", Color(0xFF2E7FD9), "xiaoji-tianlan.webp"),
    ThemeChoice("金黄", Color(0xFFD9A62E), "xiaoji-jinhuang.webp"),
    ThemeChoice("正红", Color(0xFF2563EB), "xiaoji-zhenghong.webp"),
    ThemeChoice("粉红", Color(0xFFE56FA1), "xiaoji-fenhong.webp"),
    ThemeChoice("银白", Color(0xFF9AA7B4), "xiaoji-yinbai.webp"),
    ThemeChoice("纯黑", Color(0xFF3A4149), "xiaoji-chunhei.webp")
)


/** 首页类目：Bangumi 今日/本季/热门/高分/里模式 + 每日放送 + TVBox 线路分类（动态拉）。 */
private data class CategoryItem(val key: String, val name: String, val group: String)
private val STATIC_CATEGORIES = listOf(
    CategoryItem("today", "今日放送", "常用"),
    CategoryItem("season", "本季新番", "常用"),
    CategoryItem("hot", "热门", "常用"),
    CategoryItem("rank", "高分榜", "常用"),
    CategoryItem("li", "里模式", "常用"),
    CategoryItem("week:1", "周一放送", "每日放送"),
    CategoryItem("week:2", "周二放送", "每日放送"),
    CategoryItem("week:3", "周三放送", "每日放送"),
    CategoryItem("week:4", "周四放送", "每日放送"),
    CategoryItem("week:5", "周五放送", "每日放送"),
    CategoryItem("week:6", "周六放送", "每日放送"),
    CategoryItem("week:7", "周日放送", "每日放送"),
)

private class Palette(val primary: Color, val dark: Boolean) {
    val bg = if (dark) Color(0xFF101418) else Color(0xFFF4F6F8)
    // 卡片半透明，壁纸透得出来又不抢文字
    val surface = if (dark) Color(0xF51A2027) else Color(0xF5FFFFFF) // v0.1.23 卡片不透明度0.96，壁纸不抢字
    val card = if (dark) Color(0xF5232B34) else Color(0xF5EDF1F4)
    val glassBorder = if (dark) Color.White.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.65f)
    val primarySoft = primary.copy(alpha = if (dark) 0.28f else 0.16f)
    // 主色当小字用对比不够（约3.2:1）：浅色压暗、深色提亮再上字
    val primaryText = if (dark) Color(
        red = primary.red + (1f - primary.red) * 0.35f,
        green = primary.green + (1f - primary.green) * 0.35f,
        blue = primary.blue + (1f - primary.blue) * 0.35f
    ) else Color(primary.red * 0.55f, primary.green * 0.62f, primary.blue * 0.55f)
    val text = if (dark) Color.White else Color(0xFF141A20)
    val sub = if (dark) Color(0xFFC7D0DA) else Color(0xFF3E4C59)
}

sealed interface Screen {
    object Home : Screen
    object Follow : Screen
    object History : Screen
    object Downloads : Screen
    object Mine : Screen
    data class Detail(val drama: Drama) : Screen
    data class Play(val drama: Drama, val episodes: List<Episode>, val start: Int, val resumeMs: Long = 0) : Screen
    data class LocalPlay(val entry: DownloadEntry) : Screen
}

class MainActivity : ComponentActivity() {
    companion object {
        /** 播放页注册：退回桌面时按设置自动画中画。 */
        var pipHandler: (() -> Unit)? = null
    }
    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        pipHandler?.invoke()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // 横屏全屏挖孔适配：内容可延伸进刘海/挖孔区（shortEdges），
        // 竖屏 decorFits=true 时系统栏照常占位，不受影响
        if (Build.VERSION.SDK_INT >= 28) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        DiagLog.init(this)
        DiagLog.log("启动", "极播A v${UpdateCheck.currentVersion(this)}")
        setContent { App() }
    }
}

@Composable
private fun App() {
    val ctx = LocalContext.current
    val store = remember { Store(ctx) }
    val hostNoteState = remember { mutableStateOf("") }
    val api = remember {
        AnimeApi(ctx.applicationContext).apply {
            customHost = store.sourceHost
            liMode = store.liMode
            dandanAppId = store.dandanAppId
            dandanAppSecret = store.dandanAppSecret
            onHostSwitched = { hostNoteState.value = it }
        }
    }
    val downloadManager = remember { DownloadManager(ctx.applicationContext, api, store) }
    var themeMode by remember { mutableStateOf(store.themeMode) }
    var themeColor by remember { mutableStateOf(store.themeColor.coerceIn(0, THEMES.lastIndex)) }
    var tabletMode by remember { mutableStateOf(store.tabletMode) }
    // 平板模式：开主界面跟随旋转（横屏宽屏布局），关竖屏锁定，立即生效
    LaunchedEffect(tabletMode) {
        (ctx as? Activity)?.requestedOrientation = if (tabletMode)
            ActivityInfo.SCREEN_ORIENTATION_SENSOR
        else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
    }
    // 横屏全屏适配（老大定版）：横屏沉浸隐藏状态栏+导航栏、edge-to-edge
    // 铺满含挖孔区，边缘滑动临时唤出；竖屏恢复状态栏、布局不变。
    // 播放页/本地播放页由其原有全屏逻辑管，本效应不抢（进出播放页时
    // isPlayScreen 变化会重跑，离开后按横竖屏重新落位不残留）。
    val landscape = LocalConfiguration.current.orientation ==
        Configuration.ORIENTATION_LANDSCAPE
    val screenState = remember { mutableStateOf<Screen>(Screen.Home) }
    var screen by screenState
    val isPlayScreen = screen is Screen.Play || screen is Screen.LocalPlay
    LaunchedEffect(landscape, isPlayScreen) {
        val act = ctx as? Activity ?: return@LaunchedEffect
        if (isPlayScreen) return@LaunchedEffect
        val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
        if (landscape) {
            WindowCompat.setDecorFitsSystemWindows(act.window, false)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            WindowCompat.setDecorFitsSystemWindows(act.window, true)
            controller.show(WindowInsetsCompat.Type.systemBars())
        }
    }
    val dark = when (themeMode) {
        1 -> false
        2 -> true
        else -> isSystemInDarkTheme()
    }
    val palette = Palette(THEMES[themeColor].primary, dark)
    MaterialTheme(
        colorScheme = if (dark) {
            darkColorScheme(primary = palette.primary, background = palette.bg, surface = palette.surface)
        } else {
            lightColorScheme(primary = palette.primary, background = palette.bg, surface = palette.surface)
        }
    ) {
        Box(Modifier.fillMaxSize().background(palette.bg)) {
            // 小极主题壁纸底层 + 渐变罩层（白天浅罩/黑夜深罩，照极播I口径）
            AsyncImage(
                "file:///android_asset/theme_wallpapers/${THEMES[themeColor].asset}",
                null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop
            )
            Box(
                Modifier.fillMaxSize().background(
                    // v0.1.23 壁纸遮罩：横屏0.55 / 竖屏0.60（详情太透修）
                    Brush.verticalGradient(
                        if (dark) listOf(
                            Color(0xFF101418).copy(alpha = if (landscape) 0.55f else 0.60f),
                            Color(0xFF101418).copy(alpha = if (landscape) 0.50f else 0.55f),
                            Color(0xFF101418).copy(alpha = if (landscape) 0.55f else 0.60f))
                        else listOf(
                            Color(0xFFF4F6F8).copy(alpha = if (landscape) 0.55f else 0.60f),
                            Color(0xFFF4F6F8).copy(alpha = if (landscape) 0.50f else 0.55f),
                            Color(0xFFF4F6F8).copy(alpha = if (landscape) 0.55f else 0.60f))
                    )
                )
            )
            var agreed by remember { mutableStateOf(store.agreed) }
            if (!agreed) {
                AlertDialog(
                    onDismissRequest = {}, title = { Text("使用条款") },
                    text = { Text(TERMS) },
                    confirmButton = {
                        Button(onClick = { store.agreed = true; agreed = true }) { Text("同意") }
                    },
                    dismissButton = {
                        TextButton(onClick = { (ctx as? android.app.Activity)?.finish() }) { Text("不同意") }
                    }
                )
            }
            // 启动静默查更新：有新版且未忽略才弹窗，失败只记日志不打扰
            var updateTag by remember { mutableStateOf<String?>(null) }
            var updatePhase by remember { mutableStateOf("idle") } // idle/downloading/ready/failed
            var updatePct by remember { mutableStateOf(0) }
            var updateSpeed by remember { mutableStateOf(0.0) }
            var updateNote by remember { mutableStateOf("") }
            val appScope = rememberCoroutineScope()
            fun startUpdateDownload(tag: String) {
                updatePhase = "downloading"; updatePct = 0; updateNote = ""
                appScope.launch {
                    val file = withContext(Dispatchers.IO) {
                        UpdateCheck.downloadApk(ctx, tag) { pct, spd ->
                            appScope.launch(Dispatchers.Main) { updatePct = pct; updateSpeed = spd }
                        }
                    }
                    if (file == null) {
                        updatePhase = "failed"
                        updateNote = UpdateCheck.lastFailureNote
                            .ifEmpty { "下载失败，检查网络后重试" }
                    } else {
                        when (UpdateCheck.installApk(ctx, file, tag)) {
                            UpdateCheck.InstallResult.OPENED -> {
                                updatePhase = "ready"; updateNote = "已打开系统安装，点确认安装"
                            }
                            UpdateCheck.InstallResult.NO_PERMISSION -> {
                                updatePhase = "ready"
                                updateNote = "下载好了，但没给安装权限。去设置允许后点「安装」"
                            }
                            UpdateCheck.InstallResult.INVALID_PACKAGE -> {
                                updatePhase = "failed"; updateNote = "下载包校验不过，已拦下不装"
                            }
                            UpdateCheck.InstallResult.FAILED -> {
                                updatePhase = "failed"; updateNote = "打开安装器失败，稍后再试"
                            }
                        }
                    }
                }
            }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    runCatching { GpuBoost.preloadTop(ctx) }
                    if (store.syncToken.isNotEmpty())
                        DiagLog.log("同步", "启动同步：" + Sync.syncNow(store))
                    runCatching { Kazumi.rules(ctx) }
                }
            }
            LaunchedEffect(Unit) {
                withContext(Dispatchers.IO) {
                    UpdateCheck.check(ctx,
                        onLatest = { tag ->
                            appScope.launch(Dispatchers.Main) {
                                if (UpdateCheck.isNewer(tag, UpdateCheck.currentVersion(ctx)) &&
                                    UpdateCheck.ignoredTag(ctx) != tag
                                ) updateTag = tag
                            }
                        },
                        onFail = { msg, _ -> DiagLog.log("更新", "启动检查：$msg") })
                }
            }
            // 下载完成语音提醒：按剧看队列，整批下完只报一次不刷屏
            LaunchedEffect(Unit) {
                val activeByDrama = mutableMapOf<String, Int>()
                val doneByDrama = mutableMapOf<String, Int>()
                val titleByDrama = mutableMapOf<String, String>()
                while (true) {
                    delay(2000)
                    val snapshot = downloadManager.tasks.toList()
                    val dramas = snapshot.map { it.drama.id }.toSet()
                    for (id in dramas) {
                        val mine = snapshot.filter { it.drama.id == id }
                        titleByDrama[id] = mine.first().drama.title
                        val active = mine.count {
                            it.state == DownloadState.QUEUED || it.state == DownloadState.RUNNING
                        }
                        val done = mine.count { it.state == DownloadState.DONE }
                        val failed = mine.count { it.state == DownloadState.FAILED }
                        val prevActive = activeByDrama[id] ?: 0
                        val prevDone = doneByDrama[id] ?: 0
                        if (prevActive > 0 && active == 0 && done > prevDone) {
                            val text = if (failed > 0)
                                "《${titleByDrama[id]}》下载结束，成功${done}集，失败${failed}集。"
                            else "《${titleByDrama[id]}》下载完成，共${done}集。"
                            DiagLog.log("语音提醒", text)
                            if (store.ttsReminder) TtsSpeaker.speak(ctx, text)
                        }
                        activeByDrama[id] = active
                        doneByDrama[id] = done
                    }
                }
            }
            // 追更更新语音提醒：启动与进收藏页时检查，同一更新只报一次；
            // 接口拿不到就记日志明说，不假报。首次见到只记基线不报。
            var followChecking by remember { mutableStateOf(false) }
            fun checkFollowUpdates() {
                if (followChecking || !store.ttsReminder) return
                followChecking = true
                appScope.launch {
                    try {
                        val follows = store.follows().take(50)
                        if (follows.isEmpty()) return@launch
                        val pendingBaseline = mutableListOf<Pair<String, Int>>()
                        // 追更检查 4 路并行（原串行 50 部逐个等接口太慢），
                        // 结果按收藏顺序汇总，播报顺序不乱
                        val notes = withContext(Dispatchers.IO) {
                            coroutineScope {
                                follows.chunked(4).flatMap { batch ->
                                    batch.map { drama ->
                                        async {
                                            try {
                                                val (detail, episodes) = api.detail(drama.id)
                                                val current = maxOf(
                                                    episodes.maxOfOrNull { it.index } ?: 0,
                                                    detail?.episodes ?: 0
                                                )
                                                when {
                                                    current <= 0 -> {
                                                        DiagLog.log("语音提醒",
                                                            "追更检查《${drama.title}》接口没给集数，不假报")
                                                        null
                                                    }
                                                    else -> {
                                                        val seen = store.followSeenEpisodes(drama.id)
                                                        when {
                                                            seen < 0 -> {
                                                                store.setFollowSeenEpisodes(drama.id, current)
                                                                DiagLog.log("语音提醒",
                                                                    "追更基线《${drama.title}》$current 集，首次只记不报")
                                                                null
                                                            }
                                                            current > seen -> {
                                                                synchronized(pendingBaseline) {
                                                                    pendingBaseline.add(drama.id to current)
                                                                }
                                                                "《${drama.title}》更新了 ${current - seen} 集，现在共 $current 集。"
                                                            }
                                                            else -> null
                                                        }
                                                    }
                                                }
                                            } catch (e: Exception) {
                                                DiagLog.log("语音提醒",
                                                    "追更检查《${drama.title}》失败，不假报：${SourceHosts.mask(e.message)}")
                                                null
                                            }
                                        }
                                    }.map { it.await() }
                                }.filterNotNull()
                            }
                        }
                        notes.forEach { DiagLog.log("语音提醒", it) }
                        if (notes.isNotEmpty()) {
                            // 基线只在真播完（onDone）后推进；引擎缺失/出错
                            // 不推进，下次检查重试，不假报已报
                            val toAdvance = pendingBaseline.toList()
                            TtsSpeaker.speakBatch(
                                ctx, notes,
                                onDone = {
                                    toAdvance.forEach { (id, cur) ->
                                        store.setFollowSeenEpisodes(id, cur)
                                    }
                                    DiagLog.log("语音提醒", "追更播报播完，基线已推进")
                                },
                                onUnavailable = {
                                    DiagLog.log("语音提醒",
                                        "追更播报没播成，基线不推进，下次重试")
                                }
                            )
                        }
                    } finally {
                        followChecking = false
                    }
                }
            }
            LaunchedEffect(Unit) { checkFollowUpdates() }
            updateTag?.let { tag ->
                AlertDialog(
                    onDismissRequest = { if (updatePhase != "downloading") updateTag = null },
                    title = { Text("有新版本 $tag") },
                    text = {
                        Text(
                            when (updatePhase) {
                                "downloading" -> "正在下载… $updatePct%" +
                                    if (updateSpeed > 0) " · ${"%.1f".format(updateSpeed)}MB/s" else ""
                                "ready", "failed" -> updateNote
                                else -> "当前 v${UpdateCheck.currentVersion(ctx)}，下载后校验包名/版本/签名再弹系统安装，不静默强装。"
                            }
                        )
                    },
                    confirmButton = {
                        when (updatePhase) {
                            "downloading" -> TextButton(onClick = {}, enabled = false) { Text("下载中…") }
                            "ready" -> Button(onClick = {
                                if (!UpdateCheck.canInstall(ctx)) {
                                    UpdateCheck.openInstallPermissionSettings(ctx)
                                } else {
                                    UpdateCheck.installApk(ctx, UpdateCheck.downloadedApk(ctx, tag), tag)
                                }
                            }) { Text("安装") }
                            else -> Button(onClick = { startUpdateDownload(tag) }) {
                                Text(if (updatePhase == "failed") "重试下载" else "下载更新")
                            }
                        }
                    },
                    dismissButton = {
                        Row {
                            TextButton(onClick = {
                                // 稍后=取消本次下载（.part 保留续传），
                                // 不留后台下载与界面状态脱节
                                if (updatePhase == "downloading") UpdateCheck.cancelDownload()
                                updateTag = null; updatePhase = "idle"
                            }) { Text("稍后") }
                            TextButton(onClick = {
                                // 忽略此版本也真取消在途下载，不留后台下完又弹安装
                                if (updatePhase == "downloading") UpdateCheck.cancelDownload()
                                if (UpdateCheck.setIgnoredTag(ctx, tag)) {
                                    updateTag = null; updatePhase = "idle"
                                } else updateNote = "忽略没存上，稍后再试"
                            }) { Text("忽略此版本") }
                        }
                    }
                )
            }
            BackHandler(screen !is Screen.Home) {
                screen = when (val s = screen) {
                    is Screen.Play -> Screen.Detail(s.drama)
                    is Screen.LocalPlay -> Screen.Downloads
                    else -> Screen.Home
                }
            }
            // 进收藏页刷新时再查一遍追更更新（同一更新只报一次）
            LaunchedEffect(screen) { if (screen is Screen.Follow) checkFollowUpdates() }
            val showBottomBar = screen is Screen.Home || screen is Screen.Follow || screen is Screen.History || screen is Screen.Downloads || screen is Screen.Mine
            // 横屏/平板侧栏：老大定横屏导航轨带标签——600-999dp 轨76dp
            // 标签11、选中块56x40；>=1000dp 轨84dp带标签；竖屏底栏不动
            val widthDp = LocalConfiguration.current.screenWidthDp
            val wideRail = tabletMode && showBottomBar && widthDp >= 600
            Row(Modifier.fillMaxSize()) {
                if (wideRail) {
                    // 照手机极播 JiboNavRail 现成形态：不用系统 NavigationRailItem
                    // （其指示药丸在窄轨里比例失调、选中态成大圆吞图标，
                    // 手机版 v0.15.26 已弃）。轨宽 60/84、项宽 48/72、
                    // 图标块 40/46x30 圆角10、图标20、纵垫8、项距6、顶垫12。
                    // v0.1.23 老大定横屏轨带标签：COMPACT(600-999)轨76
                    // 标签11选中56x40未选去底（妹妹数值），FULL(>=1000)轨84
                    val full = widthDp >= 1000
                    Column(
                        Modifier.width(if (full) 76.dp else 68.dp).fillMaxHeight()
                            .background(palette.surface.copy(alpha = 0.92f))
                            .padding(top = 8.dp, bottom = 8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(
                            Triple(Icons.Filled.Home, "首页", screen is Screen.Home),
                            Triple(Icons.Filled.Star, "收藏", screen is Screen.Follow),
                            Triple(Icons.Filled.History, "历史", screen is Screen.History),
                            Triple(Icons.Filled.Download, "下载", screen is Screen.Downloads),
                            Triple(Icons.Filled.Person, "我的", screen is Screen.Mine)
                        ).forEachIndexed { i, (icon, label, selected) ->
                            Column(
                                Modifier.width(if (full) 64.dp else 56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .semantics {
                                        this.selected = selected
                                        contentDescription = label
                                        stateDescription = if (selected) "已选中" else "未选中"
                                    }
                                    .clickable {
                                        screen = when (i) {
                                            0 -> Screen.Home; 1 -> Screen.Follow
                                            2 -> Screen.History; 3 -> Screen.Downloads
                                            else -> Screen.Mine
                                        }
                                    }
                                    .padding(vertical = 8.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Box(
                                    Modifier.size(
                                        width = if (full) 46.dp else 48.dp,
                                        height = if (full) 30.dp else 36.dp
                                    ).clip(RoundedCornerShape(10.dp))
                                        .background(
                                            if (selected) palette.primary
                                            else if (full) palette.primarySoft
                                            else Color.Transparent
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        icon, label,
                                        tint = if (selected) Color.White else palette.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                run {
                                    Spacer(Modifier.height(3.dp))
                                    Text(
                                        label,
                                        color = if (selected) palette.text else palette.sub,
                                        fontSize = if (full) 12.sp else 11.sp,
                                        fontWeight = if (selected) FontWeight.SemiBold
                                            else FontWeight.Normal
                                    )
                                }
                            }
                        }
                    }
                }
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.weight(1f)) {
                    when (val s = screen) {
                        is Screen.Home -> HomeScreen(api, store, palette, hostNoteState.value, onOpen = { screen = Screen.Detail(it) })
                        is Screen.Follow -> FollowScreen(store, palette, onOpen = { screen = Screen.Detail(it) }, onGoHome = { screen = Screen.Home })
                        is Screen.History -> WideCap { HistoryScreen(store, palette, onOpen = { screen = Screen.Detail(it) }, onGoHome = { screen = Screen.Home }) }
                        is Screen.Downloads -> WideCap { DownloadsScreen(store, downloadManager, palette,
                            onLocalPlay = { screen = Screen.LocalPlay(it) },
                            onGoHome = { screen = Screen.Home }) }
                        is Screen.Mine -> WideCap { MineScreen(
                            api, store, palette, themeMode, themeColor,
                            onThemeMode = { themeMode = it; store.themeMode = it },
                            onThemeColor = { themeColor = it; store.themeColor = it },
                            tabletMode = tabletMode,
                            onTabletMode = { tabletMode = it; store.tabletMode = it },
                            onLocalPlay = { screen = Screen.LocalPlay(it) },
                            onOpenDrama = { screen = Screen.Detail(it) }
                        ) }
                        is Screen.Detail -> key(s.drama.id) {
                          WideCap {
                            DetailScreen(
                                api, store, downloadManager, palette, s.drama,
                                onBack = { screen = Screen.Home },
                                onPlay = { eps, i, resume -> screen = Screen.Play(s.drama, eps, i, resume) },
                                onOpenDrama = { screen = Screen.Detail(it) }
                            )
                          }
                        }
                        is Screen.Play -> PlayScreen(api, store, downloadManager, palette, s.drama, s.episodes, s.start, s.resumeMs) {
                            screen = Screen.Detail(s.drama)
                        }
                        is Screen.LocalPlay -> LocalPlayScreen(s.entry, store) { screen = Screen.Downloads }
                    }
                }
                if (showBottomBar && !wideRail) {
                    NavigationBar(containerColor = palette.surface, tonalElevation = 8.dp) {
                        NavigationBarItem(
                            selected = screen is Screen.Home, onClick = { screen = Screen.Home }, colors = NavigationBarItemDefaults.colors(selectedIconColor = palette.primaryText, selectedTextColor = palette.primaryText, indicatorColor = palette.primary.copy(alpha = 0.18f), unselectedIconColor = palette.sub, unselectedTextColor = palette.sub),
                            icon = { Icon(Icons.Filled.Home, "首页", Modifier.size(24.dp)) }, label = { Text("首页", fontSize = 12.sp, fontWeight = if (screen is Screen.Home) FontWeight.SemiBold else FontWeight.Normal) }
                        )
                        NavigationBarItem(
                            selected = screen is Screen.Follow, onClick = { screen = Screen.Follow }, colors = NavigationBarItemDefaults.colors(selectedIconColor = palette.primaryText, selectedTextColor = palette.primaryText, indicatorColor = palette.primary.copy(alpha = 0.18f), unselectedIconColor = palette.sub, unselectedTextColor = palette.sub),
                            icon = { Icon(Icons.Filled.Star, "收藏", Modifier.size(24.dp)) }, label = { Text("收藏", fontSize = 12.sp, fontWeight = if (screen is Screen.Follow) FontWeight.SemiBold else FontWeight.Normal) }
                        )
                        NavigationBarItem(
                            selected = screen is Screen.History, onClick = { screen = Screen.History }, colors = NavigationBarItemDefaults.colors(selectedIconColor = palette.primaryText, selectedTextColor = palette.primaryText, indicatorColor = palette.primary.copy(alpha = 0.18f), unselectedIconColor = palette.sub, unselectedTextColor = palette.sub),
                            icon = { Icon(Icons.Filled.History, "历史", Modifier.size(24.dp)) }, label = { Text("历史", fontSize = 12.sp, fontWeight = if (screen is Screen.History) FontWeight.SemiBold else FontWeight.Normal) }
                        )
                        NavigationBarItem(
                            selected = screen is Screen.Downloads, onClick = { screen = Screen.Downloads }, colors = NavigationBarItemDefaults.colors(selectedIconColor = palette.primaryText, selectedTextColor = palette.primaryText, indicatorColor = palette.primary.copy(alpha = 0.18f), unselectedIconColor = palette.sub, unselectedTextColor = palette.sub),
                            icon = { Icon(Icons.Filled.Download, "下载", Modifier.size(24.dp)) }, label = { Text("下载", fontSize = 12.sp, fontWeight = if (screen is Screen.Downloads) FontWeight.SemiBold else FontWeight.Normal) }
                        )
                        NavigationBarItem(
                            selected = screen is Screen.Mine, onClick = { screen = Screen.Mine }, colors = NavigationBarItemDefaults.colors(selectedIconColor = palette.primaryText, selectedTextColor = palette.primaryText, indicatorColor = palette.primary.copy(alpha = 0.18f), unselectedIconColor = palette.sub, unselectedTextColor = palette.sub),
                            icon = { Icon(Icons.Filled.Person, "我的", Modifier.size(24.dp)) }, label = { Text("我的", fontSize = 12.sp, fontWeight = if (screen is Screen.Mine) FontWeight.SemiBold else FontWeight.Normal) }
                        )
                    }
                }
            }
            }
        }
    }
}

/** 海报墙列数照手机极播：竖屏固定3列；横屏/平板自适应加密，
 * v0.1.21 改大卡：横屏 4 列/大屏最小190dp，竖屏 3 列不动。 */
@Composable
private fun posterGridCells(): GridCells {
    val widthDp = LocalConfiguration.current.screenWidthDp
    return when {
        widthDp < 600 -> GridCells.Fixed(3)
        // v0.1.21 横屏卡片放大（老大真机「还是小」）：照小果形态——
        // 小果手机横屏仍 3 列大卡、平板按 180dp 目标宽分列；
        // 手机横屏(600-999)固定 4 列大卡（原 Adaptive108 出 5 列小卡），
        // 大屏(>=1000)最小 190dp（原 118），卡宽约 185-210dp
        // v0.1.23 根因修正：照套手机版 posterGridCells——加列不放大卡。
        // v0.1.21 固定4列/190大卡是退化源（横屏卡高翻倍、首行被顶出屏）
        // v0.1.24 老大「再密点」：108->92 / 118->102，横屏多一列
        widthDp < 1000 -> GridCells.Adaptive(92.dp)
        else -> GridCells.Adaptive(102.dp)
    }
}

/** 海报墙间距：横屏随卡放大（照小果平板 gap18/run22 量级），竖屏原样 */
@Composable
private fun posterGridGap(): Pair<androidx.compose.ui.unit.Dp, androidx.compose.ui.unit.Dp> =
    if (LocalConfiguration.current.screenWidthDp >= 600) 8.dp to 10.dp
    else 8.dp to 14.dp

/** 内容最大宽度照手机极播 contentCap：COMPACT(600-999) 680dp、
 * FULL(>=1000) 840dp，文字/设置/详情页居中封顶，横屏不拉满；
 * 海报墙不封顶（加列不拉宽）。竖屏直通。 */
@Composable
private fun WideCap(content: @Composable () -> Unit) {
    val widthDp = LocalConfiguration.current.screenWidthDp
    if (widthDp < 600) {
        content()
    } else {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            Box(
                Modifier.widthIn(max = if (widthDp >= 1000) 840.dp else 680.dp)
                    .fillMaxSize()
            ) { content() }
        }
    }
}

/** 玻璃卡（照极播I配方）：主题色柔和阴影＋高光边＋半透明面，只叠一层。 */
private fun Modifier.glassCard(palette: Palette, radius: Int = 16): Modifier {
    val shape = RoundedCornerShape(radius.dp)
    return this
        .shadow(6.dp, shape, ambientColor = palette.primary.copy(alpha = 0.22f),
            spotColor = palette.primary.copy(alpha = 0.30f))
        .clip(shape)
        .background(palette.surface)
        .border(1.dp, palette.glassBorder, shape)
}

@Composable
private fun PageTitle(title: String, palette: Palette, sub: String = "") {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(4.dp).height(24.dp).clip(RoundedCornerShape(2.dp)).background(palette.primary))
        Spacer(Modifier.width(10.dp))
        Column {
            Text(title, color = palette.text, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            if (sub.isNotEmpty()) Text(sub, color = palette.sub, fontSize = 12.sp)
        }
    }
}

@Composable
private fun EmptyState(
    icon: String, title: String, sub: String, palette: Palette,
    actionLabel: String = "", onAction: (() -> Unit)? = null
) {
    Box(Modifier.fillMaxWidth().padding(top = 36.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.glassCard(palette, 20).padding(horizontal = 28.dp, vertical = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(56.dp).clip(RoundedCornerShape(18.dp)).background(palette.primarySoft),
                contentAlignment = Alignment.Center
            ) { Text(icon, color = palette.primary, fontSize = 22.sp) }
            Spacer(Modifier.height(12.dp))
            Text(title, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(sub, color = palette.sub, fontSize = 12.sp)
            if (actionLabel.isNotEmpty() && onAction != null) {
                Spacer(Modifier.height(12.dp))
                Button(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

@Composable
private fun DramaCard(drama: Drama, palette: Palette, onOpen: () -> Unit) {
    // 横屏大卡字号/内边距同比例放大，竖屏原样（照小果标题14/副12量级再进一档）
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    Column(
        Modifier.glassCard(palette, 14).clickable { onOpen() }
            .padding(if (wide) 2.dp else 6.dp)
    ) {
        Box {
            AsyncImage(
                drama.cover, drama.title,
                Modifier.fillMaxWidth().aspectRatio(0.72f)
                    .clip(RoundedCornerShape(12.dp)).background(palette.card),
                contentScale = ContentScale.Crop
            )
            if (drama.episodes > 0) {
                Text(
                    "共${drama.episodes}集", color = Color.White, fontSize = if (wide) 12.sp else 10.sp,
                    modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .clip(RoundedCornerShape(8.dp)).background(Color(0x99000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            if (drama.rank > 0) {
                Text(
                    "第${drama.rank}名", color = Color.White, fontSize = if (wide) 12.sp else 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (drama.rank <= 3) Color(0xE6E4572E) else Color(0x99000000))
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(if (wide) 6.dp else 8.dp))
        Text(drama.title, color = palette.text,
            // 横屏照手机版 BadgedPoster 标题12/副11，卡高不膨胀
            fontSize = if (wide) 12.sp else 15.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            lineHeight = if (wide) 15.sp else 19.sp)
        // 集数只在封面标一处；下方只显题材标签（源有才显），
        // remark 若是集数口径不再重复标
        val tagText = drama.tags.take(3).joinToString(" / ").ifEmpty {
            drama.remark.takeIf { it.isNotEmpty() && !it.contains("集") } ?: ""
        }
        if (tagText.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(tagText, color = palette.sub, fontSize = 11.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
        if (drama.metric.isNotEmpty()) {
            Spacer(Modifier.height(2.dp))
            Text(drama.metric, color = palette.primary, fontSize = 11.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun HomeScreen(api: AnimeApi, store: Store, palette: Palette, hostNote: String, onOpen: (Drama) -> Unit) {
    val scope = rememberCoroutineScope()
    var query by remember { mutableStateOf("") }
    // 页签：分类（真人/漫/AI）+ 官方榜单（rank:<榜单key>，全部组）
    var genre by remember { mutableStateOf("today") }
    var rankContext by remember { mutableStateOf<RankContext?>(null) }
    var boardNote by remember { mutableStateOf("") }
    var list by remember { mutableStateOf<List<Drama>>(emptyList()) }
    var error by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var loadingMore by remember { mutableStateOf(false) }
    var offset by remember { mutableStateOf(0) }
    var sessionId by remember { mutableStateOf("") }
    var hasMore by remember { mutableStateOf(false) }
    var searching by remember { mutableStateOf(false) }
    var showSearch by remember { mutableStateOf(false) }
    var searchHistory by remember { mutableStateOf(store.searchHistory()) }
    var showCategories by remember { mutableStateOf(false) }
    var tagCategories by remember { mutableStateOf<List<AnimeApi.TagCategory>>(emptyList()) }
    var tagError by remember { mutableStateOf("") }
    var tagLoading by remember { mutableStateOf(false) }
    var currentName by remember { mutableStateOf("今日放送") }
    val continueEntries = remember { store.history().take(10) }

    fun loadFirst() {
        loading = true; error = ""
        scope.launch {
            try {
                if (searching) {
                    list = withContext(Dispatchers.IO) { api.search(query.trim()) }
                    hasMore = false
                    if (list.isEmpty()) error = "没搜到「${query.trim()}」"
                } else if (genre.startsWith("rank:")) {
                    val parts = genre.split(":")
                    val page = withContext(Dispatchers.IO) {
                        api.ranking(parts[1], parts[2])
                    }
                    list = page.items; rankContext = page.context; hasMore = page.hasMore
                    boardNote = listOf(page.boardName, page.updatedText)
                        .filter { it.isNotEmpty() }.joinToString(" · ")
                    if (list.isEmpty()) error = "榜单没拉到内容（Bangumi 不可用）"
                } else if (genre.startsWith("cms:") || genre.startsWith("week:")) {
                    boardNote = ""
                    val page = withContext(Dispatchers.IO) {
                        api.tagPage(genre)
                    }
                    list = page.items; offset = page.nextOffset
                    sessionId = page.sessionId; hasMore = page.hasMore
                    if (list.isEmpty()) error = "类目没拉到内容（线路不可用或里模式未开）"
                } else {
                    boardNote = ""
                    val page = withContext(Dispatchers.IO) { api.home(0, "", genre) }
                    list = page.items; offset = page.nextOffset
                    sessionId = page.sessionId; hasMore = page.hasMore
                    if (list.isEmpty()) error = "没拉到内容（Bangumi 不可用）"
                }
            } catch (e: Exception) {
                error = SourceHosts.mask(e.message).ifEmpty { "加载失败" }
            }
            loading = false
        }
    }
    fun loadMore() {
        if (loadingMore || !hasMore || searching) return
        loadingMore = true
        scope.launch {
            try {
                if (genre.startsWith("rank:")) {
                    val ctx = rankContext
                    if (ctx == null) { hasMore = false; loadingMore = false; return@launch }
                    val parts = genre.split(":")
                    val page = withContext(Dispatchers.IO) {
                        api.ranking(parts[1], parts[2], ctx)
                    }
                    val known = list.map { it.id }.toSet()
                    list = list + page.items.filter { it.id !in known }
                    rankContext = page.context; hasMore = page.hasMore
                } else if (genre.startsWith("cms:") || genre.startsWith("week:")) {
                    val page = withContext(Dispatchers.IO) {
                        api.tagPage(genre, offset, sessionId)
                    }
                    val known = list.map { it.id }.toSet()
                    list = list + page.items.filter { it.id !in known }
                    offset = page.nextOffset; sessionId = page.sessionId; hasMore = page.hasMore
                } else {
                    val page = withContext(Dispatchers.IO) { api.home(offset, sessionId, genre) }
                    val known = list.map { it.id }.toSet()
                    list = list + page.items.filter { it.id !in known }
                    offset = page.nextOffset; sessionId = page.sessionId; hasMore = page.hasMore
                }
            } catch (e: Exception) {
                error = SourceHosts.mask(e.message).ifEmpty { "加载更多失败" }
            }
            loadingMore = false
        }
    }
    LaunchedEffect(genre) { if (!searching) loadFirst() }
    fun openCategories() {
        showCategories = true
        if (tagCategories.isEmpty() && !tagLoading) {
            tagLoading = true; tagError = ""
            scope.launch {
                try {
                    tagCategories = withContext(Dispatchers.IO) { api.tagCategories() }
                } catch (e: Exception) {
                    tagError = "类目拉取失败：${SourceHosts.mask(e.message)}"
                }
                tagLoading = false
            }
        }
    }

    val homeWide = LocalConfiguration.current.screenWidthDp >= 600
    Column(Modifier.fillMaxSize().padding(horizontal = if (homeWide) 12.dp else 16.dp)) {
        // v0.1.25 横屏上面改小：顶栏44，竖屏64原样
        Row(Modifier.height(if (homeWide) 44.dp else 64.dp), verticalAlignment = Alignment.CenterVertically) {
            // 头图与桌面图标一模一样：同一红底 + 同一 foreground 资源（adaptive-icon 配方），不另画
            Box(
                Modifier.size(if (homeWide) 32.dp else 40.dp).shadow(6.dp, RoundedCornerShape(12.dp), ambientColor = Color(0xFF2563EB).copy(alpha = 0.35f), spotColor = Color(0xFF2563EB).copy(alpha = 0.45f)).clip(RoundedCornerShape(14.dp)).background(Color(0xFF2563EB)),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painterResource(R.drawable.ic_launcher_foreground), "极播A",
                    Modifier.fillMaxSize().padding(if (homeWide) 5.dp else 7.dp)
                )
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text("极播A", color = palette.text, fontSize = if (homeWide) 17.sp else 20.sp, fontWeight = FontWeight.SemiBold)
                Text("Bangumi 资料 · TVBox 线路 · 弹弹play 弹幕", color = palette.sub, fontSize = if (homeWide) 11.sp else 12.sp)
            }
            // 搜索与类目两个圆按钮并排，同形态同底色，图标用矢量不用字符
            Box(
                Modifier.size(if (homeWide) 36.dp else 44.dp).clip(RoundedCornerShape(22.dp))
                    .background(if (showSearch) palette.primarySoft else palette.card)
                    .clickable { showSearch = !showSearch; if (!showSearch && searching) { searching = false; query = ""; loadFirst() } },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.Search, "搜索",
                    tint = if (showSearch) palette.primary else palette.text,
                    modifier = Modifier.size(if (homeWide) 18.dp else 20.dp))
            }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(if (homeWide) 36.dp else 44.dp).clip(RoundedCornerShape(22.dp))
                    .background(palette.card)
                    .clickable { openCategories() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.GridView, "类目",
                    tint = palette.text, modifier = Modifier.size(if (homeWide) 18.dp else 20.dp))
            }
        }
        if (hostNote.isNotEmpty()) {
            Spacer(Modifier.height(6.dp))
            Text(hostNote, color = palette.primary, fontSize = 12.sp)
        }
        if (showSearch) {
            Spacer(Modifier.height(10.dp))
            Row {
                OutlinedTextField(
                    query, { query = it }, Modifier.weight(1f),
                    placeholder = { Text("搜索番剧") }, singleLine = true,
                    shape = RoundedCornerShape(24.dp)
                )
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        searching = query.isNotBlank()
                        if (searching) { store.addSearchHistory(query); searchHistory = store.searchHistory() }
                        loadFirst()
                    },
                    shape = RoundedCornerShape(24.dp)
                ) { Text("搜索") }
            }
            // v0.1.23 搜索历史芯片：点按直搜，可清空
            if (searchHistory.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    Text("历史", color = palette.sub, fontSize = 12.sp)
                    searchHistory.forEach { h ->
                        JiboChip(palette, false, {
                            query = h; searching = true
                            store.addSearchHistory(h); searchHistory = store.searchHistory()
                            loadFirst()
                        }, h)
                    }
                    TextButton(onClick = { store.clearSearchHistory(); searchHistory = emptyList() }) {
                        Text("清空", fontSize = 12.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(if (homeWide) 6.dp else 10.dp))
        if (!searching) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Row(horizontalArrangement = Arrangement.spacedBy(if (homeWide) 6.dp else 8.dp),
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    listOf(
                        "today" to "今日放送", "season" to "本季新番", "hot" to "热门",
                        "rank" to "高分榜", "li" to "里模式"
                    ).forEach { (key, name) ->
                        JiboChip(palette, genre == key, { genre = key; currentName = name }, name, heightDp = if (homeWide) 30 else 36, fontSp = if (homeWide) 12 else 14)
                    }
                }
            }
            if (genre.startsWith("cms:") || genre.startsWith("week:")) {
                Spacer(Modifier.height(6.dp))
                Text("当前类目：$currentName", color = palette.primary, fontSize = 12.sp)
            }
            if (boardNote.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(boardNote, color = palette.sub, fontSize = 12.sp)
            }
            Spacer(Modifier.height(if (homeWide) 6.dp else 10.dp))
        }
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = palette.primary)
            }
            error.isNotEmpty() && list.isEmpty() -> Column(
                Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(error, color = palette.sub)
                Spacer(Modifier.height(10.dp))
                Button(onClick = { loadFirst() }) { Text("重试") }
            }
            else -> LazyVerticalGrid(
                posterGridCells(),
                horizontalArrangement = Arrangement.spacedBy(posterGridGap().first),
                verticalArrangement = Arrangement.spacedBy(posterGridGap().second),
                contentPadding = PaddingValues(bottom = 10.dp)
            ) {
                if (!searching && continueEntries.isNotEmpty()) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        // v0.1.23 继续观看定版：340x128 横滑卡、海报92，不再整行大卡占大半屏
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(if (homeWide) 8.dp else 10.dp)) {
                            items(continueEntries, key = { it.drama.id }) { e ->
                                Row(
                                    Modifier.width(if (homeWide) 260.dp else 340.dp).height(if (homeWide) 84.dp else 128.dp).glassCard(palette, 16)
                                        .clickable { onOpen(e.drama) },
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    AsyncImage(
                                        e.drama.cover, e.drama.title,
                                        Modifier.width(if (homeWide) 60.dp else 92.dp).fillMaxHeight()
                                            .clip(RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp))
                                            .background(palette.card),
                                        contentScale = ContentScale.Crop
                                    )
                                    Column(Modifier.weight(1f).padding(horizontal = if (homeWide) 8.dp else 10.dp, vertical = if (homeWide) 4.dp else 10.dp)) {
                                        Text("继续观看", color = palette.primary, fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold)
                                        Text(e.drama.title, color = palette.text, fontSize = if (homeWide) 13.sp else 15.sp,
                                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                                            overflow = TextOverflow.Ellipsis)
                                        Text(
                                            "看到第${e.episodeIndex}集" +
                                                if (e.drama.episodes > 0) " · 共${e.drama.episodes}集" else "",
                                            color = palette.sub, fontSize = if (homeWide) 11.sp else 12.sp,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        if (e.drama.episodes > 0) {
                                            Spacer(Modifier.height(6.dp))
                                            LinearProgressIndicator(
                                                progress = (e.episodeIndex.toFloat() / e.drama.episodes)
                                                    .coerceIn(0f, 1f),
                                                modifier = Modifier.fillMaxWidth(), color = palette.primary
                                            )
                                        }
                                        Spacer(Modifier.height(6.dp))
                                        Text("继续第${e.episodeIndex}集 ›", color = palette.primary,
                                            fontSize = if (homeWide) 11.sp else 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
                items(list, key = { it.id }) { drama -> DramaCard(drama, palette) { onOpen(drama) } }
                if (hasMore && !searching) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            if (loadingMore) {
                                CircularProgressIndicator(color = palette.primary)
                            } else {
                                TextButton(onClick = { loadMore() }) { Text("加载更多") }
                            }
                        }
                    }
                }
                if (error.isNotEmpty()) {
                    item(span = { androidx.compose.foundation.lazy.grid.GridItemSpan(maxLineSpan) }) {
                        Text(error, color = palette.sub, fontSize = 12.sp)
                    }
                }
            }
        }
    }
    if (showCategories) {
        val total = STATIC_CATEGORIES.size + tagCategories.size
        Dialog(onDismissRequest = { showCategories = false }) {
            Surface(
                shape = RoundedCornerShape(20.dp), color = palette.surface,
                modifier = Modifier.fillMaxWidth().fillMaxHeight(0.85f)
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("全部类目", color = palette.text, fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold)
                            Text(
                                if (tagLoading) "类目拉取中…已接 ${STATIC_CATEGORIES.size} 个"
                                else "$total 个",
                                color = palette.sub, fontSize = 12.sp
                            )
                        }
                        Text("✕", color = palette.sub, fontSize = 16.sp,
                            modifier = Modifier.clickable { showCategories = false }
                                .padding(8.dp))
                    }
                    if (tagError.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Text(tagError, color = palette.primary, fontSize = 12.sp)
                    }
                    Spacer(Modifier.height(10.dp))
                    val grouped = STATIC_CATEGORIES.groupBy { it.group } +
                        mapOf("放送与线路" to tagCategories.map {
                            CategoryItem(it.id, it.name, "放送与线路")
                        })
                    LazyColumn(Modifier.fillMaxSize()) {
                        grouped.forEach { (group, items) ->
                            if (items.isEmpty()) return@forEach
                            item {
                                Text(group, color = palette.text, fontSize = 15.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(vertical = 8.dp))
                            }
                            val rows = items.chunked(4)
                            items(rows) { rowItems ->
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.padding(bottom = 8.dp)
                                ) {
                                    rowItems.forEach { cat ->
                                        val selected = genre == cat.key
                                        Box(
                                            Modifier.weight(1f)
                                                .clip(RoundedCornerShape(14.dp))
                                                .background(
                                                    if (selected) palette.primary
                                                    else palette.card
                                                )
                                                .clickable {
                                                    genre = cat.key
                                                    currentName =
                                                        if (cat.group.endsWith("榜单") &&
                                                            cat.group != "全部榜单"
                                                        ) "${cat.group.removeSuffix("榜单")}·${cat.name}"
                                                        else cat.name
                                                    showCategories = false; searching = false; query = ""
                                                }
                                                .padding(vertical = 12.dp),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Text(
                                                cat.name,
                                                color = if (selected) Color.White
                                                else palette.text,
                                                fontSize = 14.sp, maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    repeat(4 - rowItems.size) {
                                        Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun FollowScreen(store: Store, palette: Palette, onOpen: (Drama) -> Unit, onGoHome: () -> Unit = {}) {
    var follows by remember { mutableStateOf(store.follows()) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        PageTitle("收藏", palette, "手动追更的剧")
        Spacer(Modifier.height(12.dp))
        if (follows.isEmpty()) {
            EmptyState("★", "还没有收藏", "去首页挑一部剧，详情页点「追更」收进来", palette, "去首页挑剧", onGoHome)
        } else {
            Text("我的收藏（追更）· ${follows.size}部", color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            LazyVerticalGrid(
                posterGridCells(),
                horizontalArrangement = Arrangement.spacedBy(posterGridGap().first),
                verticalArrangement = Arrangement.spacedBy(posterGridGap().second),
                contentPadding = PaddingValues(bottom = 10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(follows, key = { it.id }) { drama ->
                    Column {
                        DramaCard(drama, palette) { onOpen(drama) }
                        Text(
                            "取消追更", color = palette.sub, fontSize = 11.sp,
                            modifier = Modifier.clickable {
                                store.toggleFollow(drama); follows = store.follows()
                            }.padding(top = 2.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryScreen(store: Store, palette: Palette, onOpen: (Drama) -> Unit, onGoHome: () -> Unit = {}) {
    var history by remember { mutableStateOf(store.history()) }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PageTitle("历史", palette, "继续观看") }
            if (history.isNotEmpty()) TextButton(onClick = {
                store.clearHistory(); history = store.history()
            }) { Text("清空") }
        }
        Spacer(Modifier.height(12.dp))
        if (history.isEmpty()) EmptyState("◷", "还没有观看历史", "去首页挑一部剧开始看，进度会自动记在这里", palette, "去首页挑剧", onGoHome)
        LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            items(history, key = { "hist" + it.drama.id }) { entry ->
                Row(
                    Modifier.fillMaxWidth().glassCard(palette, 16)
                        .clickable { onOpen(entry.drama) }.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AsyncImage(
                        entry.drama.cover, entry.drama.title,
                        Modifier.width(if (LocalConfiguration.current.screenWidthDp >= 600) 72.dp else 52.dp).aspectRatio(0.72f)
                            .clip(RoundedCornerShape(8.dp)).background(palette.card),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(entry.drama.title, color = palette.text, fontSize = 15.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                        Text(
                            "看到第${entry.episodeIndex}集" +
                                if (entry.positionMs > 0) " · ${entry.positionMs / 60000}分${entry.positionMs / 1000 % 60}秒" else "",
                            color = palette.sub, fontSize = 12.sp
                        )
                    }
                    Text("续播 ›", color = palette.primary, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun DownloadsScreen(
    store: Store, manager: DownloadManager, palette: Palette,
    onLocalPlay: (DownloadEntry) -> Unit, onGoHome: () -> Unit = {}
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var downloads by remember { mutableStateOf(store.downloads()) }
    var mergeNote by remember { mutableStateOf("") }
    var merging by remember { mutableStateOf(false) }
    var tick by remember { mutableStateOf(0) }
    var mergeSelected by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 下载相关全在下载页（落点卡+下载设置组），「我的」不再留
    var downloadDirName by remember { mutableStateOf(store.downloadDirName) }
    var downloadDirUri by remember { mutableStateOf(store.downloadDirUri) }
    var dlQuality by remember { mutableStateOf(store.dlQuality) }
    var dlConcurrency by remember { mutableStateOf(store.dlConcurrency) }
    var dlByDrama by remember { mutableStateOf(store.dlByDramaDir) }
    var dlCacheDanmaku by remember { mutableStateOf(store.dlCacheDanmaku) }
    var dlAutoExport by remember { mutableStateOf(store.dlAutoExport) }
    var dlExportDelete by remember { mutableStateOf(store.dlExportDeleteCopy) }
    var dirNote by remember { mutableStateOf("") }
    val dirPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or
                        Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
            }
            store.downloadDirUri = uri.toString()
            val name = manager.queryName(
                DocumentsContract.buildDocumentUriUsingTree(
                    uri, DocumentsContract.getTreeDocumentId(uri)
                )
            )
            store.downloadDirName = name
            downloadDirUri = uri.toString(); downloadDirName = name
            dirNote = "下载目录已选" + if (name.isNotEmpty()) "「$name」" else ""
        }
    }
    LaunchedEffect(Unit) {
        while (true) {
            tick++; downloads = store.downloads()
            downloadDirName = store.downloadDirName
            downloadDirUri = store.downloadDirUri
            delay(1000)
        }
    }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            PageTitle("下载", palette, "队列 · 我的下载 · 合并")
            Spacer(Modifier.height(10.dp))
            // 顶部落点区玻璃卡：选 TF 卡目录就近在这里选，不用去「我的」
            Column(Modifier.fillMaxWidth().glassCard(palette, 16).padding(14.dp)) {
                Text(
                    "落点：" + if (downloadDirName.isNotEmpty())
                        downloadDirName + "（TF卡等自选目录）"
                    else "本机应用目录",
                    color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold
                )
                val totalMb = downloads.sumOf { it.sizeBytes } / 1048576.0
                val freeGb = runCatching {
                    val stat = android.os.StatFs(
                        (context.getExternalFilesDir(null) ?: context.filesDir).absolutePath
                    )
                    stat.availableBytes / 1073741824.0
                }.getOrDefault(-1.0)
                Text(
                    "已下载 ${downloads.size} 个文件 · 共 ${"%.1f".format(totalMb)}MB" +
                        if (freeGb >= 0) " · 本机剩余约 ${"%.1f".format(freeGb)}GB" else "",
                    color = palette.sub, fontSize = 12.sp
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { dirPicker.launch(null) }) { Text("选择下载目录") }
                    if (downloadDirUri.isNotEmpty()) {
                        OutlinedButton(onClick = {
                            store.downloadDirUri = ""; store.downloadDirName = ""
                            downloadDirUri = ""; downloadDirName = ""
                            dirNote = "已恢复默认本机目录"
                        }) { Text("恢复默认") }
                    }
                }
                if (dirNote.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text(dirNote, color = palette.primary, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard(
                "下载设置", palette, foldKey = "download", store = store,
                defaultFolded = true, itemCount = 6,
                summary = "画质${when (dlQuality) { 720 -> "720P"; 1080 -> "1080P"; else -> "自动" }}" +
                    " · 同时${dlConcurrency}个" +
                    if (dlCacheDanmaku) " · 缓存弹幕" else "",
                forceExpand = dlExportDelete && !dlAutoExport,
                badge = if (dlExportDelete && !dlAutoExport) "注意" else ""
            ) {
            Text("默认画质", color = palette.sub, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "自动·优先高清", 720 to "720P", 1080 to "1080P").forEach { (v, name) ->
                    JiboChip(palette, dlQuality == v, { dlQuality = v; store.dlQuality = v }, name)
                }
            }
            Text("同时下载数量", color = palette.sub, fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(1, 2, 3, 6).forEach { v ->
                    JiboChip(palette, dlConcurrency == v, { dlConcurrency = v; store.dlConcurrency = v }, "$v")
                }
            }
            SettingSwitch("同时缓存弹幕", "离线播放优先使用缓存弹幕", dlCacheDanmaku, palette) {
                dlCacheDanmaku = it; store.dlCacheDanmaku = it
            }
            SettingSwitch("按剧名分子目录保存", "新任务按剧名分子目录（下载目录内）", dlByDrama, palette) {
                dlByDrama = it; store.dlByDramaDir = it
            }
            SettingSwitch("下载后自动导出", "导出到 Movies/剧名/，卸载后保留", dlAutoExport, palette) {
                dlAutoExport = it; store.dlAutoExport = it
            }
            SettingSwitch("自动导出后删副本", "导出成功后删原下载件", dlExportDelete, palette) {
                dlExportDelete = it; store.dlExportDeleteCopy = it
            }
            }
            Spacer(Modifier.height(14.dp))
            Text("下载队列", color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (manager.tasks.isEmpty() && downloads.isEmpty()) {
                EmptyState(
                    "↓", "还没有下载",
                    "去首页挑一部剧，进详情页点「批量下载」加进来",
                    palette, "去首页挑剧", onGoHome
                )
            } else if (manager.tasks.isEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "队列空。详情页批量下载，或播放页点「下载」加进来。",
                    color = palette.sub, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().glassCard(palette, 12).padding(12.dp)
                )
            }
        }
        items(manager.tasks, key = { it.key }) { task ->
            Column(
                Modifier.fillMaxWidth().glassCard(palette, 16).padding(12.dp)
            ) {
                Text(
                    "${task.drama.title} 第${task.episode.index}集 · " + when (task.state) {
                        DownloadState.QUEUED -> "排队中"
                        DownloadState.RUNNING -> "下载中"
                        DownloadState.PAUSED -> "已暂停"
                        DownloadState.FAILED -> "失败"
                        DownloadState.DONE -> "已完成"
                    },
                    color = palette.text, fontSize = 14.sp
                )
                if (task.percent >= 0 && task.state != DownloadState.DONE) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = task.percent / 100f,
                        modifier = Modifier.fillMaxWidth(), color = palette.primary
                    )
                }
                Text(buildString {
                    append("${"%.1f".format(task.doneBytes / 1048576.0)}MB")
                    if (task.totalBytes > 0) append(" / ${"%.1f".format(task.totalBytes / 1048576.0)}MB")
                    if (task.percent >= 0) append(" · ${task.percent}%")
                    if (task.state == DownloadState.RUNNING && task.speedBps > 0) {
                        append(" · ${"%.1f".format(task.speedBps / 1048576.0)}MB/s")
                    }
                }, color = palette.sub, fontSize = 12.sp)
                if (task.note.isNotEmpty()) Text(task.note, color = palette.sub, fontSize = 12.sp)
                if (task.error.isNotEmpty()) Text(task.error, color = Color(0xFF2563EB), fontSize = 12.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when (task.state) {
                        DownloadState.RUNNING, DownloadState.QUEUED ->
                            TextButton(onClick = { manager.pause(task) }) { Text("暂停") }
                        DownloadState.PAUSED ->
                            TextButton(onClick = { manager.resume(task) }) { Text("继续") }
                        DownloadState.FAILED ->
                            TextButton(onClick = { manager.retry(task) }) { Text("重试") }
                        DownloadState.DONE -> {}
                    }
                    TextButton(onClick = { manager.delete(task); downloads = store.downloads() }) { Text("删除") }
                }
            }
        }
        item {
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("我的下载", color = palette.text, fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { downloads = store.downloads() }) { Text("刷新") }
            }
            if (downloads.isEmpty() && manager.tasks.isNotEmpty()) {
                Text(
                    "还没有下好的文件，下完会出现在这里。",
                    color = palette.sub, fontSize = 12.sp,
                    modifier = Modifier.fillMaxWidth().glassCard(palette, 12).padding(12.dp)
                )
            }
            if (mergeNote.isNotEmpty()) Text(mergeNote, color = palette.primary, fontSize = 12.sp)
        }
        val grouped = downloads.groupBy { it.dramaId }
        grouped.forEach { (_, entries) ->
            val episodesOnly = entries.filter { it.episodeIndex > 0 }
            if (episodesOnly.size >= 2) {
                item(key = "merge-${entries.first().dramaId}") {
                    val dramaId = entries.first().dramaId
                    val chosen = episodesOnly.filter { "$dramaId-${it.episodeIndex}" in mergeSelected }
                    val mergeList = if (chosen.size >= 2) chosen else episodesOnly
                    val plan = MergePlan.plan(mergeList.map { it.episodeIndex })
                    Column(Modifier.fillMaxWidth().glassCard(palette, 16).padding(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("${entries.first().title} · 已下载 ${episodesOnly.size} 集 · 合并 ${mergeList.size} 集",
                                color = palette.text, fontSize = 14.sp)
                            Text(plan.describe(), color = palette.sub, fontSize = 12.sp)
                        }
                        Button(
                            onClick = {
                                if (merging) return@Button
                                merging = true
                                mergeNote = "合并准备中…"
                                scope.launch {
                                    try {
                                        val result = withContext(Dispatchers.IO) {
                                            Merger.merge(
                                                context.applicationContext, store, manager,
                                                entries.first().title, mergeList
                                            ) { note ->
                                                scope.launch(Dispatchers.Main) { mergeNote = note }
                                            }
                                        }
                                        mergeNote = "合并完成，进「合并视频」文件夹，点合集可本地播放" +
                                            if (result.plan.missing.isNotEmpty()) {
                                                "（缺第 ${result.plan.missing.joinToString("、")} 集，已明说）"
                                            } else ""
                                        downloads = store.downloads()
                                    } catch (e: Exception) {
                                        mergeNote = "合并失败：${SourceHosts.mask(e.message)}"
                                    }
                                    merging = false
                                }
                            },
                            enabled = !merging
                        ) { Text(if (merging) "合并中" else if (chosen.size >= 2) "合并已选 ${chosen.size} 集" else "合并全集") }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = {
                            mergeSelected = mergeSelected + episodesOnly.map { "$dramaId-${it.episodeIndex}" }
                        }) { Text("全选") }
                        TextButton(onClick = {
                            val keys = episodesOnly.map { "$dramaId-${it.episodeIndex}" }.toSet()
                            mergeSelected = (mergeSelected - keys) + (keys - mergeSelected)
                        }) { Text("反选") }
                        TextButton(onClick = {
                            mergeSelected = mergeSelected - episodesOnly.map { "$dramaId-${it.episodeIndex}" }.toSet()
                        }) { Text("清空") }
                        Text(
                            "已选 ${chosen.size} / ${episodesOnly.size} 集（选满2集按已选合并）",
                            color = palette.sub, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 12.dp)
                        )
                    }
                    // 已下载集号勾选（50集一段横滑）
                    Row(
                        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        episodesOnly.sortedBy { it.episodeIndex }.forEach { e ->
                            val key = "$dramaId-${e.episodeIndex}"
                            JiboChip(palette, key in mergeSelected, {
                                mergeSelected = if (key in mergeSelected) mergeSelected - key
                                else mergeSelected + key
                            }, "${e.episodeIndex}")
                        }
                    }
                    }
                }
            }
        }
        items(downloads, key = { it.filePath }) { entry ->
            Row(
                Modifier.fillMaxWidth().glassCard(palette, 16).padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f).clickable { onLocalPlay(entry) }) {
                    Text(
                        "${entry.title} ${if (entry.episodeIndex > 0) "第${entry.episodeIndex}集" else "合集"}",
                        color = palette.text, fontSize = 14.sp
                    )
                    Text(
                        "${"%.1f".format(entry.sizeBytes / 1048576.0)}MB · 点按本地播放",
                        color = palette.sub, fontSize = 12.sp
                    )
                }
                TextButton(onClick = {
                    if (entry.filePath.startsWith("content://")) {
                        runCatching {
                            DocumentsContract.deleteDocument(
                                context.contentResolver, Uri.parse(entry.filePath)
                            )
                        }
                    } else runCatching { File(entry.filePath).delete() }
                    store.removeDownload(entry)
                    downloads = store.downloads()
                }) { Text("删除") }
            }
        }
    }
}

@Composable
private fun DetailScreen(
    api: AnimeApi, store: Store, manager: DownloadManager, palette: Palette, drama: Drama,
    onBack: () -> Unit, onPlay: (List<Episode>, Int, Long) -> Unit,
    onOpenDrama: (Drama) -> Unit = {}
) {
    var episodes by remember(drama.id) { mutableStateOf<List<Episode>>(emptyList()) }
    var detailDrama by remember(drama.id) { mutableStateOf(drama) }
    var error by remember(drama.id) { mutableStateOf("") }
    var loading by remember(drama.id) { mutableStateOf(true) }
    var following by remember(drama.id) { mutableStateOf(store.isFollowing(drama.id)) }
    var selectMode by remember(drama.id) { mutableStateOf(false) }
    var selected by remember(drama.id) { mutableStateOf<Set<Int>>(emptySet()) }
    var rangeFrom by remember(drama.id) { mutableStateOf("") }
    var rangeTo by remember(drama.id) { mutableStateOf("") }
    var batchNote by remember(drama.id) { mutableStateOf("") }
    var segment by remember(drama.id) { mutableStateOf(0) }
    var detailTab by remember(drama.id) { mutableStateOf(1) } // 0简介 1选集
    val downloaded = remember(episodes) {
        episodes.filter { manager.isDownloaded(drama.id, it.index) }.map { it.index }.toSet()
    }
    val history = remember(drama.id) { store.historyFor(drama.id) }
    var seasons by remember(drama.id) { mutableStateOf<List<Season>>(emptyList()) }
    var seasonsError by remember(drama.id) { mutableStateOf("") }
    LaunchedEffect(drama.id) {
        try {
            val (fresh, eps) = withContext(Dispatchers.IO) { api.detail(drama.id) }
            if (fresh != null) detailDrama = fresh
            episodes = eps
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) {
            error = SourceHosts.mask(e.message).ifEmpty { "加载失败" }
        }
        loading = false
    }
    LaunchedEffect(drama.id) {
        // 系列多季独立拉，不挡详情选集；失败明说，不静默
        try {
            seasons = withContext(Dispatchers.IO) { api.seasons(drama) }.distinctBy { it.drama.id }
        } catch (e: Exception) {
            seasonsError = SourceHosts.mask(e.message).ifEmpty { "加载失败" }
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Text("‹ 返回", color = palette.primary, modifier = Modifier.clickable { onBack() })
        Spacer(Modifier.height(12.dp))
        Row {
            AsyncImage(
                detailDrama.cover, detailDrama.title,
                Modifier.width(96.dp).aspectRatio(0.72f)
                    .clip(RoundedCornerShape(10.dp)).background(palette.card),
                contentScale = ContentScale.Crop
            )
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f)) {
                Text(detailDrama.title, color = palette.text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                // 元信息一行：源 · 集数 · 题材（源有才显，不编完结状态）
                val meta = listOf(
                    if (detailDrama.id.startsWith("cms:")) "TVBox 线路" else "Bangumi",
                    if (episodes.isNotEmpty()) "共${episodes.size}集"
                    else if (detailDrama.episodes > 0) "共${detailDrama.episodes}集" else "",
                    detailDrama.tags.take(3).joinToString(" / ")
                ).filter { it.isNotEmpty() }.joinToString(" · ")
                Text(meta, color = palette.sub, fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(8.dp))
                // v0.1.23 简介衬底0.96+13两行，壁纸不透字
                Text(detailDrama.intro, color = palette.sub, fontSize = 13.sp, maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.clip(RoundedCornerShape(10.dp))
                        .background(palette.surface).padding(horizontal = 10.dp, vertical = 8.dp))
            }
        }
        Spacer(Modifier.height(14.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(
                modifier = Modifier.height(44.dp),
                onClick = {
                    if (episodes.isNotEmpty()) {
                        val resumeIndex = history?.let { h ->
                            episodes.indexOfFirst { it.index == h.episodeIndex }
                        }?.takeIf { it >= 0 } ?: 0
                        onPlay(episodes, resumeIndex, if (history != null && episodes.getOrNull(resumeIndex)?.index == history.episodeIndex) history.positionMs else 0)
                    }
                },
                enabled = episodes.isNotEmpty()
            ) {
                Text(if (history != null) "续播第${history.episodeIndex}集" else "开始播放")
            }
            OutlinedButton(modifier = Modifier.height(44.dp), onClick = { following = store.toggleFollow(detailDrama) }) {
                Text(if (following) "已追更" else "追更")
            }
            OutlinedButton(
                modifier = Modifier.height(44.dp),
                onClick = { selectMode = !selectMode; if (!selectMode) selected = emptySet() },
                enabled = episodes.isNotEmpty()
            ) { Text(if (selectMode) "退出批量" else "批量下载") }
        }
        // 季度横滑常显（不藏简介页签，详情默认选集页也要看得见可点）
            if (seasons.size >= 2) {
                Spacer(Modifier.height(14.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("◆ 系列多季", color = palette.text, fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold)
                    Text(
                        "共 ${seasons.size} 季", color = palette.primary, fontSize = 12.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50))
                            .background(palette.primarySoft)
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                    Spacer(Modifier.weight(1f))
                    Text("左右滑动切换", color = palette.sub, fontSize = 12.sp)
                }
                Spacer(Modifier.height(10.dp))
                val seasonListState = rememberLazyListState()
                LaunchedEffect(seasons, drama.id) {
                    val cur = seasons.indexOfFirst { it.drama.id == drama.id }
                    if (cur > 0) seasonListState.scrollToItem(cur)
                }
                LazyRow(state = seasonListState, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(seasons, key = { it.drama.id }) { season ->
                        val isCurrent = season.drama.id == drama.id
                        val watched = remember(season.drama.id) {
                            store.historyFor(season.drama.id)
                        }
                        Column(
                            Modifier.width(112.dp).height(76.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isCurrent) palette.primarySoft else palette.card)
                                .then(
                                    if (isCurrent) Modifier.border(
                                        2.dp, palette.primary, RoundedCornerShape(12.dp)
                                    ) else Modifier
                                )
                                .semantics { this[androidx.compose.ui.semantics.SemanticsProperties.Selected] = isCurrent }
                                .clickable(enabled = !isCurrent) { onOpenDrama(season.drama) }
                                .padding(horizontal = 10.dp, vertical = 8.dp)
                        ) {
                            Text(
                                "第${season.number}季" + if (isCurrent) " ✓ 当前" else "",
                                color = if (isCurrent) palette.primary else palette.text,
                                fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                when {
                                    watched != null -> "看至第${watched.episodeIndex}集"
                                    season.drama.episodes > 0 -> "共 ${season.drama.episodes} 集"
                                    else -> season.drama.title
                                },
                                color = palette.sub, fontSize = 12.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                            if (season.onlineDate.isNotEmpty()) {
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    season.onlineDate.takeLast(5) + " 上线",
                                    color = palette.sub, fontSize = 12.sp
                                )
                            }
                        }
                    }
                }
            } else if (seasonsError.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                Text("系列多季加载失败：$seasonsError", color = palette.sub, fontSize = 12.sp)
            }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            JiboChip(palette, detailTab == 0, { detailTab = 0 }, "简介")
            JiboChip(palette, detailTab == 1, { detailTab = 1 }, "选集")
        }
        if (detailTab == 0) {
            Spacer(Modifier.height(10.dp))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                Text(
                    detailDrama.intro.ifEmpty { "源未给简介" },
                    color = palette.text, fontSize = 14.sp, lineHeight = 21.sp
                )
                if (detailDrama.tags.isNotEmpty()) {
                    Spacer(Modifier.height(12.dp))
                    Text("题材：" + detailDrama.tags.joinToString(" / "),
                        color = palette.sub, fontSize = 14.sp)
                }
            }
        }
        if (detailTab == 1 && selectMode) {
            Spacer(Modifier.height(10.dp))
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    selected = episodes.map { it.index }.filter { it !in downloaded }.toSet()
                }) { Text("全选") }
                TextButton(onClick = {
                    val all = episodes.map { it.index }.filter { it !in downloaded }.toSet()
                    selected = all - selected
                }) { Text("反选") }
                TextButton(onClick = {
                    selected = episodes.drop(segment * 50).take(50)
                        .map { it.index }.filter { it !in downloaded }.toSet()
                }) { Text("选本段") }
                TextButton(onClick = { selected = emptySet() }) { Text("清空") }
                OutlinedTextField(
                    rangeFrom, { rangeFrom = it.filter { c -> c.isDigit() } },
                    Modifier.width(64.dp), placeholder = { Text("起") }, singleLine = true
                )
                Text("-", color = palette.sub)
                OutlinedTextField(
                    rangeTo, { rangeTo = it.filter { c -> c.isDigit() } },
                    Modifier.width(64.dp), placeholder = { Text("止") }, singleLine = true
                )
                TextButton(onClick = {
                    val from = rangeFrom.toIntOrNull(); val to = rangeTo.toIntOrNull()
                    if (from != null && to != null) {
                        selected = episodes.map { it.index }
                            .filter { it in minOf(from, to)..maxOf(from, to) && it !in downloaded }
                            .toSet()
                    }
                }) { Text("选范围") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Button(
                    onClick = {
                        val chosen = episodes.filter { it.index in selected }
                        batchNote = manager.enqueue(detailDrama, chosen) +
                            "，去「下载」页看队列进度"
                        selected = emptySet()
                    },
                    enabled = selected.isNotEmpty()
                ) { Text("下载选中 ${selected.size} 集") }
                Spacer(Modifier.width(10.dp))
                Text(
                    "已选 ${selected.size} / 共 ${episodes.size} 集" +
                        if (downloaded.isNotEmpty()) " · 已下载 ${downloaded.size} 集" else "",
                    color = palette.sub, fontSize = 12.sp
                )
            }
            if (batchNote.isNotEmpty()) {
                Text(batchNote, color = palette.primary, fontSize = 12.sp)
            }
        }
        if (detailTab == 1) {
        Spacer(Modifier.height(16.dp))
        Text(
            "选集 · 共 ${episodes.size} 集", color = palette.text,
            fontSize = 16.sp, fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(10.dp))
        val segCount = (episodes.size + 49) / 50
        if (segCount > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (seg in 0 until segCount) {
                    val from = seg * 50 + 1
                    val to = minOf((seg + 1) * 50, episodes.size)
                    JiboChip(palette, seg == segment, { segment = seg }, "$from-$to", heightDp = 34)
                }
            }
            Spacer(Modifier.height(10.dp))
        }
        when {
            loading -> CircularProgressIndicator(color = palette.primary)
            error.isNotEmpty() -> Text(error, color = palette.sub)
            else -> LazyVerticalGrid(
                // 横屏/平板选集格自适应加密，不拉宽
                // v0.1.23 选集6列44高，一屏约36集
                if (LocalConfiguration.current.screenWidthDp >= 600) GridCells.Adaptive(64.dp)
                else GridCells.Fixed(6),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(episodes.drop(segment * 50).take(50).size) { j ->
                    val i = segment * 50 + j
                    val epIndex = episodes[i].index
                    val watched = history != null && epIndex == history.episodeIndex
                    val isDone = epIndex in downloaded
                    val isSelected = epIndex in selected
                    Box(
                        Modifier.height(44.dp).clip(RoundedCornerShape(8.dp))
                            .background(
                                when {
                                    isSelected -> palette.primary
                                    watched -> palette.primary.copy(alpha = 0.55f)
                                    else -> palette.card
                                }
                            )
                            .clickable {
                                if (selectMode) {
                                    if (!isDone) {
                                        selected = if (isSelected) selected - epIndex else selected + epIndex
                                    }
                                } else onPlay(episodes, i, 0)
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            when {
                                isDone -> "$epIndex ✓"
                                isSelected -> "$epIndex ●"
                                else -> "$epIndex"
                            },
                            color = if (isSelected || watched) Color.White else palette.text,
                            fontSize = 14.sp
                        )
                    }
                }
            }
        }
        }
    }
}

/**
 * 看满5小时休息提醒：累计实际播放时长（暂停不计、跨集跨会话落盘），
 * 满5小时暂停+语音播报+弹窗，计时清零重新累计，不反复 nag。
 * TTS 不可用时只弹窗并明说。开关关则不累计不提醒。
 */
@Composable
private fun RestReminder(store: Store, playing: Boolean, onPause: () -> Unit) {
    val context = LocalContext.current
    var showDialog by remember { mutableStateOf(false) }
    var ttsUnavailable by remember { mutableStateOf(false) }
    LaunchedEffect(playing) {
        if (!playing || !store.ttsReminder) return@LaunchedEffect
        var accum = store.restAccumMs
        var lastSave = SystemClock.elapsedRealtime()
        var lastTick = lastSave
        try {
            while (true) {
                delay(1000)
                val now = SystemClock.elapsedRealtime()
                accum += now - lastTick
                lastTick = now
                if (accum >= 5L * 60 * 60 * 1000) {
                    accum = 0
                    store.restAccumMs = 0
                    onPause()
                    ttsUnavailable = false
                    showDialog = true
                    DiagLog.log("语音提醒", "累计播放满5小时，提醒休息并清零")
                    TtsSpeaker.speak(
                        context,
                        "你已经看了五个小时了，休息一下，活动活动眼睛吧。"
                    ) { ttsUnavailable = true }
                    break
                }
                if (now - lastSave >= 30_000) {
                    store.restAccumMs = accum
                    lastSave = now
                }
            }
        } finally {
            if (accum > 0) store.restAccumMs = accum
        }
    }
    if (showDialog) {
        AlertDialog(
            onDismissRequest = { showDialog = false },
            title = { Text("休息一下") },
            text = {
                Text(
                    "累计看满 5 小时了，暂停一下，活动活动眼睛再继续。" +
                        if (ttsUnavailable) "\n（系统语音不可用，这次只弹窗提醒。）" else ""
                )
            },
            confirmButton = {
                Button(onClick = { showDialog = false }) { Text("知道了") }
            }
        )
    }
}

@Composable
private fun PlayScreen(
    api: AnimeApi, store: Store, manager: DownloadManager, palette: Palette, drama: Drama,
    episodes: List<Episode>, start: Int, resumeMs: Long, onBack: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val exo = remember { ExoPlayer.Builder(context).build() }
    var index by remember { mutableStateOf(start) }
    var error by remember(drama.id) { mutableStateOf("") }
    var quality by remember { mutableStateOf("") }
    var dragTotal by remember { mutableStateOf(0f) }
    var danmakuOn by remember { mutableStateOf(store.danmakuOn) }
    var danmakuDensity by remember { mutableStateOf(store.danmakuDensity) }
    var danmakuAlpha by remember { mutableStateOf(store.danmakuAlpha) }
    var danmakuFontScale by remember { mutableStateOf(store.danmakuFontScale) }
    var danmakuSpeedScale by remember { mutableStateOf(store.danmakuSpeedScale) }
    var danmakuArea by remember { mutableStateOf(store.danmakuArea) }
    var danmakuStroke by remember { mutableStateOf(store.danmakuStroke) }
    var danmakuBlock by remember { mutableStateOf(store.danmakuBlock) }
    var showMore by remember { mutableStateOf(false) }
    var showQuality by remember { mutableStateOf(false) }
    var showSpeed by remember { mutableStateOf(false) }
    var showRatio by remember { mutableStateOf(false) }
    var surfaceSize by remember { mutableStateOf(0 to 0) }
    var appliedSurfaceSize by remember { mutableStateOf(0 to 0) }
    var showEpisodes by remember { mutableStateOf(false) }
    var locked by remember { mutableStateOf(false) }
    var kernelChoice by remember { mutableStateOf(store.playerKernel) }
    var danmakuItems by remember { mutableStateOf<List<DanmakuItem>>(emptyList()) }
    var danmakuNextMs by remember { mutableStateOf(0L) }
    var danmakuError by remember { mutableStateOf("") }
    var positionMs by remember { mutableStateOf(0L) }
    var durationMs by remember { mutableStateOf(0L) }
    var downloadState by remember { mutableStateOf("") }
    var candidates by remember { mutableStateOf<List<PlayInfo>>(emptyList()) }
    // v0.1.20 下一集预取：播放信息 TTL 缓存（签名地址短 TTL，
    // 过期现取）+ 当前集出画标记（出画后才预取，不抢起播带宽）
    val playInfoCache = remember {
        PurePrefetch.TtlCache<String, List<PlayInfo>>(
            PurePrefetch.PLAY_INFO_TTL_MS, PurePrefetch.PLAY_INFO_CACHE_MAX
        )
    }
    var preparedIndex by remember { mutableStateOf(-1) }
    var playing by remember { mutableStateOf(true) }
    var wantPlay by remember { mutableStateOf(true) }
    // v0.1.3 防暗屏（照极播G v0.1.28）：播放意图在（wantPlay，
    // 含缓冲/切集等待）就 FLAG_KEEP_SCREEN_ON 保持亮屏，半屏
    // 全屏都生效；用户暂停或退出播放页立即释放，不常亮耗电。
    LaunchedEffect(wantPlay) {
        val act = context as? Activity ?: return@LaunchedEffect
        if (wantPlay) {
            act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            DiagLog.log("播放", "保持亮屏开（FLAG_KEEP_SCREEN_ON）")
        } else {
            act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            DiagLog.log("播放", "保持亮屏关（暂停释放）")
        }
    }
    DisposableEffect(Unit) {
        if (store.rootSchedOn) {
            DiagLog.log("播放", "ROOT GPU调度开（无root自动降级，日志明说）")
            GpuBoost.engage(context)
        }
        onDispose {
            (context as? Activity)?.window
                ?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            if (store.rootSchedOn) GpuBoost.release(context)
        }
    }
    var adjustNote by remember { mutableStateOf("") }
    var clockText by remember { mutableStateOf("") }
    var netSpeedText by remember { mutableStateOf("") }
    var videoWidthPx by remember { mutableStateOf(0) }
    var controlsVisible by remember { mutableStateOf(true) }
    var scrubbing by remember { mutableStateOf<Float?>(null) }
    var fullscreen by remember { mutableStateOf(false) }
    var following by remember { mutableStateOf(store.isFollowing(drama.id)) }
    var showBatch by remember { mutableStateOf(false) }
    var videoHeightPx by remember { mutableStateOf(0) }
    var segment by remember { mutableStateOf(start / 50) }
    // v0.1.23 倍速按剧记忆（无记录落全局）
    var speed by remember { mutableStateOf(store.dramaSpeed(drama.id) ?: store.playSpeed) }
    var longPress2x by remember { mutableStateOf(false) }
    var skipIntroMs by remember { mutableStateOf(store.skipIntroMs(drama.id)) }
    var skipOutroEndMs by remember { mutableStateOf(store.skipOutroFromEndMs(drama.id)) }
    var skipNote by remember { mutableStateOf("") }
    var skipUndoPos by remember { mutableStateOf(-1L) }
    var skipUndoEpisode by remember { mutableStateOf(-1) }
    var skipUndoAction by remember { mutableStateOf("") }
    var introSkippedFor by remember { mutableStateOf(-1) }
    var outroSkippedFor by remember { mutableStateOf(-1) }
    var candIdx by remember { mutableStateOf(0) }
    // 画面比例（套极播I）：0适应原比例 1拉伸铺满 2裁剪铺满，进页默认适应
    var resizeMode by remember { mutableStateOf(0) }
    var videoAspect by remember { mutableStateOf(0f) }
    var zhencaiOn by remember { mutableStateOf(store.zhencaiOn) }
    var superResOn by remember { mutableStateOf(store.superResOn) }
    var exoView by remember { mutableStateOf<PlayerView?>(null) }
    // 三内核：默认 Exo（HLS 直连）；设置在「我的」选，下次进播放页生效
    val kernel = remember { store.playerKernel }
    var mpv by remember { mutableStateOf<MpvEngine?>(null) }
    var ijk by remember { mutableStateOf<IjkMediaPlayer?>(null) }
    var surfaceHolder by remember { mutableStateOf<SurfaceHolder?>(null) }
    // v0.1.21 切集黑屏遮罩：换集前 PixelCopy 截上一集最后一帧盖住
    // 画面区，新集出画后揭开（194ms 换文件清帧不再黑闪）
    var freezeBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }
    fun captureFreeze() {
        if (preparedIndex < 0) return
        val view = if (kernel == "exo") exoView?.videoSurfaceView as? SurfaceView else surfaceViewRef
        val v = view ?: return
        if (v.width <= 0 || v.height <= 0) return
        runCatching {
            val bmp = Bitmap.createBitmap(
                (v.width / 2).coerceAtLeast(1), (v.height / 2).coerceAtLeast(1),
                Bitmap.Config.ARGB_8888
            )
            PixelCopy.request(v, bmp, { result ->
                if (result == PixelCopy.SUCCESS) freezeBitmap = bmp
            }, Handler(Looper.getMainLooper()))
        }.onFailure { DiagLog.log("播放", "切集遮罩截帧失败，降级无遮罩：${it.message}") }
    }
    fun clearFreezeSoon() {
        scope.launch { delay(150); freezeBitmap = null }
    }
    fun curPos(): Long = when (kernel) {
        "mpv" -> mpv?.currentPosition ?: positionMs
        "ijk" -> ijk?.currentPosition ?: positionMs
        else -> exo.currentPosition
    }.coerceAtLeast(0)
    fun curDur(): Long = when (kernel) {
        "mpv" -> mpv?.duration ?: -1L
        "ijk" -> ijk?.duration ?: -1L
        else -> exo.duration
    }
    fun doPlay() { wantPlay = true; when (kernel) { "mpv" -> mpv?.start(); "ijk" -> ijk?.start(); else -> exo.play() }; playing = true }
    fun doPause() { wantPlay = false; when (kernel) { "mpv" -> mpv?.pause(); "ijk" -> ijk?.pause(); else -> exo.pause() }; playing = false }
    fun doSeek(ms: Long) { when (kernel) {
        "mpv" -> mpv?.seekTo(ms.coerceAtLeast(0))
        "ijk" -> ijk?.seekTo(ms.coerceAtLeast(0))
        else -> exo.seekTo(ms.coerceAtLeast(0)) } }
    fun doSpeed(v: Float) { when (kernel) {
        "mpv" -> mpv?.setSpeed(v); "ijk" -> ijk?.setSpeed(v); else -> exo.setPlaybackSpeed(v) } }
    fun releaseAlt() {
        runCatching { mpv?.release() }; mpv = null
        runCatching { ijk?.release() }; ijk = null
    }

    // 臻彩（套极播I现成链）：deband + 色彩 + CAS，动漫档
    // （vibrance0.30/S0.05/CAS0.65，照极播本体动漫档），仅MPV，HDR跳过
    // v0.1.20：着色器文件只提取一次缓存路径；同引擎同状态（切集
    // 复用时链存活）不重挂，省每集重读 assets+着色器重编译。
    var zhencaiPathsCache by remember { mutableStateOf<List<String>?>(null) }
    var lastZhencaiKey by remember { mutableStateOf<String?>(null) }
    var lastZhencaiEngine by remember { mutableStateOf<MpvEngine?>(null) }
    // v0.1.3 臻彩同步极播G v0.1.30：会话定 HDR——本播放会话
    // 第一次预读到 HDR 元数据就定版缓存，同会话切集/开关臻彩
    // 不再重判、不来回翻链；prepared 后起播前轮询预读，揭盖
    // 时已是臻彩画面、无色彩跳变。
    var sessionHdr by remember { mutableStateOf<Boolean?>(null) }
    fun applyZhencai() {
        val engine = mpv ?: return
        val key = when {
            superResOn -> "super"
            !zhencaiOn -> "off"
            else -> when (sessionHdr ?: engine.hdrContentState()?.also {
                sessionHdr = it
                DiagLog.log("播放", "臻彩：HDR元数据预读定版 HDR=$it（本会话不再重判）")
            }) {
                true -> "hdr"
                null -> null
                false -> "on"
            }
        }
        if (key == null) {
            DiagLog.log("播放", "臻彩：等HDR元数据预读，稍后重试")
            return
        }
        if (key == lastZhencaiKey && engine === lastZhencaiEngine) {
            DiagLog.log("播放", "臻彩链存活不重挂（$key）")
            return
        }
        lastZhencaiKey = key; lastZhencaiEngine = engine
        when (key) {
            "super" -> {
                try {
                    val dir = java.io.File(context.filesDir, "anime4k")
                    if (!dir.exists()) dir.mkdirs()
                    val names = listOf("Anime4K_Clamp_Highlights.glsl", "Anime4K_Restore_CNN_M.glsl", "Anime4K_Upscale_CNN_x2_M.glsl")
                    val paths = names.map { name ->
                        val f = java.io.File(dir, name)
                        if (!f.exists()) context.assets.open("anime4k/$name").use { input -> f.outputStream().use { input.copyTo(it) } }
                        f.absolutePath
                    }
                    engine.setDeband(false)
                    engine.setSuperRes(paths)
                    DiagLog.log("播放", "超分Anime4K开：Clamp+RestoreM+UpscaleM（与臻彩互斥）")
                } catch (e: Exception) {
                    lastZhencaiKey = null
                    DiagLog.log("播放", "超分着色器提取失败：${e.message}")
                }
            }
            "off" -> {
                engine.setSuperRes(emptyList()); engine.setDeband(false)
                DiagLog.log("播放", "臻彩关")
            }
            "hdr" -> {
                engine.setSuperRes(emptyList()); engine.setDeband(false)
                DiagLog.log("播放", "臻彩：HDR内容自动跳过")
            }
            else -> {
                try {
                    val paths = zhencaiPathsCache ?: run {
                        val dir = java.io.File(context.filesDir, "enhance")
                        if (!dir.exists()) dir.mkdirs()
                        val names = listOf("Jibo_Enhance_Color.glsl", "Jibo_Enhance_CAS.glsl")
                        names.map { name ->
                            var text = context.assets.open("enhance/$name").bufferedReader().use { it.readText() }
                            text = if (name.contains("Color")) text
                                .replace("#define VIBRANCE 0.22", "#define VIBRANCE 0.30")
                            else text.replace("#define SHARPENING 0.5", "#define SHARPENING 0.65")
                            val f = java.io.File(dir, name); f.writeText(text); f.absolutePath
                        }.also { zhencaiPathsCache = it }
                    }
                    engine.setDeband(true)
                    engine.setSuperRes(paths)
                    DiagLog.log("播放", "臻彩动漫档开：deband+色彩(vibrance0.30/S0.05)+CAS0.65")
                } catch (e: Exception) {
                    lastZhencaiKey = null
                    DiagLog.log("播放", "臻彩着色器提取失败：${e.message}")
                }
            }
        }
    }
    var pendingResumeMs by remember { mutableStateOf(resumeMs) }
    var resumeConsumed by remember { mutableStateOf(false) }
    var backgrounded by remember { mutableStateOf(false) }
    var onKernelError: (String) -> Unit = {}
    fun playCandidate(idx: Int, resumeOverride: Long = -1L) {
        val info = candidates.getOrNull(idx) ?: return
        captureFreeze()
        candIdx = idx
        durationMs = info.durationMs
        quality = buildString {
            if (info.quality > 0) append("${info.quality}P")
            if (info.codec.isNotEmpty()) append(" ${info.codec.uppercase()}")
            if (candidates.size > 1) append(" · 档${idx + 1}/${candidates.size}")
            append(" · " + when (kernel) { "mpv" -> "MPV"; "ijk" -> "IJK"; else -> "Exo" })
        }
        DiagLog.log(
            "播放", "第${episodes[index].index}集 档${idx + 1}/${candidates.size} " +
                "quality=${info.quality} codec=${info.codec}"
        )
        val local = info.url
        DiagLog.log("播放", "内核=$kernel 第${episodes[index].index}集直连线路")
        val resume = when { resumeOverride >= 0 -> resumeOverride; pendingResumeMs > 0 -> pendingResumeMs.also { pendingResumeMs = 0; resumeConsumed = true }; else -> 0L }
        when (kernel) {
            "mpv" -> {
                // v0.1.20 切集复用同引擎 loadfile replace，不再每集
                // 销毁重建（交接等待+着色器重编译是顿挫主因）；
                // 引擎没初始化好才回落整引擎重建，日志明说。
                fun bindMpv(engine: MpvEngine) {
                    engine.setOnVideoSizeChangedListener { _, w, h, _, _ ->
                        if (w > 0 && h > 0) {
                            videoAspect = w.toFloat() / h
                            engine.setVideoScaleMode(resizeMode, aspectKnown = true)
                            DiagLog.log("播放", "MPV视频尺寸 ${w}x$h 比例$videoAspect")
                        }
                    }
                    engine.setOnPreparedListener {
                        preparedIndex = index; clearFreezeSoon()
                        if (resume > 0) engine.seekTo(resume)
                        // 出画直读显示尺寸校正比例占位；还没拿到就
                        // keepaspect 兜底不硬拉
                        engine.videoSizeLive().let { (vw, vh) ->
                            if (vw > 0 && vh > 0) videoAspect = vw.toFloat() / vh
                        }
                        engine.setVideoScaleMode(resizeMode, aspectKnown = videoAspect > 0f)
                        DiagLog.log("播放", "MPV hwdec实际=${engine.hwdecText()} 臻彩=${if (zhencaiOn) "开" else "关"}")
                        // 隐藏层预挂：起播前先挂链，HDR 元数据没
                        // 预读到就短轮询等它定版再挂，无色彩跳变；
                        // 超时明说本集不挂，不硬挂。
                        applyZhencai()
                        if (zhencaiOn && sessionHdr == null) scope.launch {
                            repeat(10) {
                                delay(300)
                                if (sessionHdr != null) return@launch
                                applyZhencai()
                                if (sessionHdr != null) return@launch
                            }
                            if (sessionHdr == null)
                                DiagLog.log("播放", "臻彩：HDR元数据预读超时，本集不挂链明说")
                        }
                        engine.setSpeed(speed); if (wantPlay && !backgrounded) { engine.start(); playing = true }
                    }
                    engine.setOnCompletionListener {
                        if (index < episodes.lastIndex) index++
                    }
                    engine.setOnErrorListener { _, what, extra ->
                        onKernelError("MPV错误 what=$what extra=$extra"); true
                    }
                }
                val existing = mpv
                if (existing != null) {
                    bindMpv(existing)
                    surfaceHolder?.let { existing.setDisplay(it) }
                    if (!existing.load(local)) {
                        DiagLog.log("播放", "MPV 复用换集失败（引擎未就绪），回落整引擎重建")
                        releaseAlt()
                        val engine = MpvEngine()
                        mpv = engine
                        bindMpv(engine)
                        surfaceHolder?.let { engine.setDisplay(it) }
                        engine.setDataSource(local)
                        engine.prepareAsync()
                    }
                } else {
                    val engine = MpvEngine()
                    mpv = engine
                    bindMpv(engine)
                    surfaceHolder?.let { engine.setDisplay(it) }
                    engine.setDataSource(local)
                    engine.prepareAsync()
                }
            }
            "ijk" -> {
                // v0.1.20 IJK 同理复用：reset 后重设选项/表面/数据源，
                // 不每集新建播放器；reset 抛错回落整机重建，日志明说。
                runCatching { IjkMediaPlayer.loadLibrariesOnce(null) }
                fun bindIjk(player: IjkMediaPlayer) {
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "mediacodec", 1L)
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_PLAYER, "soundtouch", 1L)
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "timeout", 15_000_000L)
                    player.setOption(IjkMediaPlayer.OPT_CATEGORY_FORMAT, "reconnect", 1L)
                    player.setOnVideoSizeChangedListener { _, w, h, sarNum, sarDen ->
                        if (w > 0 && h > 0) videoAspect =
                            w.toFloat() * (if (sarNum > 0 && sarDen > 0) sarNum.toFloat() / sarDen else 1f) / h
                    }
                    surfaceHolder?.surface?.let { player.setSurface(it) }
                    player.setOnPreparedListener {
                        preparedIndex = index; clearFreezeSoon()
                        if (resume > 0) player.seekTo(resume)
                        player.setSpeed(speed); if (wantPlay && !backgrounded) { player.start(); playing = true }
                    }
                    player.setOnCompletionListener {
                        if (index < episodes.lastIndex) index++
                    }
                    player.setOnErrorListener { _, what, extra ->
                        onKernelError("IJK错误 what=$what extra=$extra"); true
                    }
                }
                val existing = ijk
                val reused = existing != null && runCatching {
                    existing.reset()
                    bindIjk(existing)
                    existing.dataSource = local
                    existing.prepareAsync()
                    DiagLog.log("播放", "IJK 复用播放器换集")
                    true
                }.getOrElse {
                    DiagLog.log("播放", "IJK 复用换集失败（${it.message}），回落整机重建")
                    false
                }
                if (!reused) {
                    releaseAlt()
                    val player = IjkMediaPlayer()
                    ijk = player
                    bindIjk(player)
                    runCatching { player.dataSource = local; player.prepareAsync() }
                        .onFailure { onKernelError("IJK打开失败 ${it.message}") }
                }
            }
            else -> {
                exo.setMediaItem(MediaItem.fromUri(local))
                exo.prepare()
                if (resume > 0) exo.seekTo(resume)
                exo.setPlaybackSpeed(speed)
                exo.playWhenReady = wantPlay && !backgrounded
            }
        }
    }

    onKernelError = { rawMsg -> val msg = SourceHosts.mask(rawMsg)
        DiagLog.log("播放", "$msg 第${episodes[index].index}集 档${candIdx + 1}/${candidates.size} 内核=$kernel")
        if (candIdx + 1 < candidates.size) {
            error = "档${candIdx + 1}播放失败（$msg），自动换档${candIdx + 2}重试…"
            playCandidate(candIdx + 1, resumeOverride = curPos())
        } else {
            freezeBitmap = null
            error = "播放失败：$msg，${candidates.size}档都试过了（内核=$kernel）。" +
                "可去「我的」换 Exo 内核或一键反馈，日志会带上这条。"
        }
    }

    fun saveProgress() {
        if (episodes.isNotEmpty()) {
            store.saveHistory(drama, episodes[index].index, curPos())
        }
    }
    DisposableEffect(Unit) {
        onDispose { saveProgress(); releaseAlt(); exo.release() }
    }
    // 后台播放/wantPlay：切后台未开后台播放就暂停（preparing 期间也不
    // 自己出声，prepared 回调只认 wantPlay）；开后台播放或画中画则续播
    val lifecycleOwner = context as? ComponentActivity
    DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            when (event) {
                androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                    val inPip = lifecycleOwner?.isInPictureInPictureMode == true
                    if (!store.playBgPlay && !inPip) { backgrounded = true
                        when (kernel) { "mpv" -> mpv?.pause(); "ijk" -> ijk?.pause(); else -> exo.pause() }
                        playing = false
                    }
                }
                androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                    backgrounded = false
                    if (wantPlay && !playing) {
                        when (kernel) { "mpv" -> mpv?.start(); "ijk" -> ijk?.start(); else -> exo.play() }
                        playing = true
                    }
                }
                else -> {}
            }
        }
        lifecycleOwner?.lifecycle?.addObserver(observer)
        onDispose { lifecycleOwner?.lifecycle?.removeObserver(observer) }
    }
    SideEffect {
        MainActivity.pipHandler = {
            val act = context as? Activity
            if (store.playPipAuto && playing && act != null &&
                android.os.Build.VERSION.SDK_INT >= 26
            ) {
                runCatching {
                    act.enterPictureInPictureMode(
                        android.app.PictureInPictureParams.Builder()
                            .setAspectRatio(android.util.Rational(16, 9)).build()
                    )
                }
            }
        }
    }
    DisposableEffect(Unit) { onDispose { MainActivity.pipHandler = null } }
    LaunchedEffect(fullscreen, store.playFsShowTime, store.playFsShowSpeed) {
        if (!fullscreen || (!store.playFsShowTime && !store.playFsShowSpeed)) return@LaunchedEffect
        // 本应用真实下载速率：按 UID 收字节差分，不编造；UID 统计不支持才退全机
        fun rxBytes(): Long {
            val uidRx = android.net.TrafficStats.getUidRxBytes(android.os.Process.myUid())
            return if (uidRx >= 0) uidRx else android.net.TrafficStats.getTotalRxBytes()
        }
        var lastRx = rxBytes()
        var lastAt = SystemClock.elapsedRealtime()
        while (true) {
            val now = SystemClock.elapsedRealtime()
            if (store.playFsShowTime) {
                clockText = java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA)
                    .format(java.util.Date())
            }
            if (store.playFsShowSpeed) {
                val rx = rxBytes()
                val bps = if (now > lastAt && rx >= lastRx)
                    (rx - lastRx) * 1000 / (now - lastAt) else 0L
                netSpeedText = if (bps >= 1048576) "%.1f MB/s".format(bps / 1048576.0)
                    else "${bps / 1024} KB/s"
                lastRx = rx; lastAt = now
            }
            delay(1000)
        }
    }
    LaunchedEffect(adjustNote) {
        if (adjustNote.isNotEmpty()) { delay(900); adjustNote = "" }
    }
    DisposableEffect(exo) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) { playing = isPlaying }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) { preparedIndex = index; clearFreezeSoon() }
                if (state == Player.STATE_ENDED && index < episodes.lastIndex) index++
            }
            override fun onVideoSizeChanged(videoSize: androidx.media3.common.VideoSize) {
                if (videoSize.width > 0 && videoSize.height > 0) {
                    var a = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
                    if (videoSize.unappliedRotationDegrees == 90 ||
                        videoSize.unappliedRotationDegrees == 270) a = 1f / a
                    videoAspect = a
                    DiagLog.log("播放", "视频尺寸 ${videoSize.width}x${videoSize.height} 比例$a")
                }
            }
            override fun onPlayerError(e: androidx.media3.common.PlaybackException) {
                if (kernel == "exo") onKernelError("Exo报错 ${e.errorCodeName} ${e.message}")
            }
        }
        exo.addListener(listener)
        onDispose { exo.removeListener(listener) }
    }
    LaunchedEffect(index) {
        segment = index / 50
        // v0.1.20 同剧切集保留上一集比例占位（清零会让容器翻档、
        // 表面尺寸来回跳、vo 反复重挂），新集尺寸回调再校正；
        // 个别集比例不同靠 keepaspect 兜底，出画直读后收正。
        videoAspect = PurePrefetch.aspectOnEpisodeSwitch(videoAspect, sameDrama = true)
        error = ""; quality = ""; danmakuItems = emptyList(); danmakuNextMs = 0; danmakuError = ""; candidates = emptyList(); candIdx = 0; durationMs = 0; positionMs = 0
        downloadState = ""
        try {
            val cached = playInfoCache.get(episodes[index].id, System.currentTimeMillis())
            candidates = if (cached != null) {
                DiagLog.log("播放", "第${episodes[index].index}集 播放信息预取命中")
                cached
            } else withContext(Dispatchers.IO) { api.playInfos(episodes[index].id) }.also {
                playInfoCache.put(episodes[index].id, it, System.currentTimeMillis())
            }
            DiagLog.log("播放", "第${episodes[index].index}集 候选${candidates.size}档 " +
                candidates.joinToString { "${it.quality}/${it.codec}" })
            // v0.1.23 清晰度按剧记忆：记的档这集没有就降档并明说
            val wantQ = store.dramaQuality(drama.id)
            val chosenIdx = if (wantQ <= 0 || candidates.isEmpty()) 0 else {
                val exact = candidates.indexOfFirst { it.quality == wantQ }
                if (exact >= 0) exact else {
                    val below = candidates.withIndex().filter { it.value.quality in 1 until wantQ }
                        .maxByOrNull { it.value.quality }?.index
                    below ?: candidates.indices.minByOrNull { candidates[it].quality } ?: 0
                }
            }
            val chosenQ = candidates.getOrNull(chosenIdx)?.quality ?: 0
            if (wantQ > 0 && chosenQ in 1 until wantQ) {
                downloadState = "本剧记的${wantQ}P这集只有${chosenQ}P，已降档播放"
                DiagLog.log("播放", "清晰度按剧记忆降档 记${wantQ}P 实际${chosenQ}P")
            }
            playCandidate(chosenIdx)
            if (!(index == start && resumeConsumed && resumeMs > 0 && curPos() == 0L)) store.saveHistory(drama, episodes[index].index, if (index == start && !resumeConsumed) resumeMs else curPos())
        } catch (e: Exception) {
            error = SourceHosts.mask(e.message).ifEmpty { "播放失败" } + "。可去「我的」一键反馈，日志会带上这条。"
            DiagLog.log("播放", "取播放信息失败 第${episodes[index].index}集 ${e.message}")
        }
    }
    // v0.1.20 下一集预取（照小果预加载）：当前集出画后后台取
    // 下一集播放信息，切集时地址已热好。只预下一集、失败静默。
    LaunchedEffect(preparedIndex) {
        val cur = preparedIndex
        if (cur < 0 || cur != index || cur >= episodes.lastIndex) return@LaunchedEffect
        val next = episodes[cur + 1]
        if (playInfoCache.isFresh(next.id, System.currentTimeMillis())) {
            DiagLog.log("播放", "下一集（第${next.index}集）已预取，不重复取")
            return@LaunchedEffect
        }
        try {
            val infos = withContext(Dispatchers.IO) { api.playInfos(next.id) }
            playInfoCache.put(next.id, infos, System.currentTimeMillis())
            DiagLog.log("播放", "下一集（第${next.index}集）预取完成 候选${infos.size}档")
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            DiagLog.log("播放", "下一集预取失败（静默，切集现取）：${e.message}")
        }
    }
    // 位置轮询 + 弹幕窗口拉取 + 进度落盘
    LaunchedEffect(index, danmakuOn) {
        var tick = 0
        var lastVoDrop = -1L; var lastDecDrop = -1L; var lastMistimed = -1L
        while (true) {
            positionMs = curPos()
            // MPV 比例还没拿到就每轮补读显示尺寸，打破容器不收缩
            // 就不重读的死锁（竖屏硬拉真因）
            if (kernel == "mpv" && videoAspect <= 0f) {
                mpv?.videoSizeLive()?.let { (vw, vh) ->
                    if (vw > 0 && vh > 0) {
                        videoAspect = vw.toFloat() / vh
                        mpv?.setVideoScaleMode(resizeMode, aspectKnown = true)
                        DiagLog.log("播放", "MPV补读显示尺寸 ${vw}x$vh 比例$videoAspect")
                    }
                }
            }
            if (curDur() > 0) durationMs = curDur()
            // v0.1.23 跳过片头片尾按剧标记：每集只自动跳一次，带撤销
            if (preparedIndex == index && playing) {
                if (skipIntroMs > 0 && introSkippedFor != index &&
                    positionMs in 0 until skipIntroMs
                ) {
                    introSkippedFor = index
                    skipUndoPos = positionMs; skipUndoEpisode = index
                    skipUndoAction = "seek"
                    skipNote = "已跳过片头"
                    DiagLog.log("播放", "跳过片头至${skipIntroMs}ms 第${episodes[index].index}集")
                    doSeek(skipIntroMs); positionMs = skipIntroMs
                } else if (skipOutroEndMs > 0 && outroSkippedFor != index &&
                    durationMs > skipOutroEndMs &&
                    positionMs >= durationMs - skipOutroEndMs &&
                    positionMs < durationMs - 500
                ) {
                    outroSkippedFor = index
                    skipUndoPos = positionMs; skipUndoEpisode = index
                    skipUndoAction = "seek"
                    skipNote = if (index < episodes.lastIndex) "已跳过片尾，下一集" else "已跳过片尾"
                    DiagLog.log("播放", "跳过片尾 距结尾${skipOutroEndMs}ms 第${episodes[index].index}集")
                    if (index < episodes.lastIndex) { saveProgress(); index++ } else doPause()
                }
            }
            if (kernel != "exo") playing = when (kernel) {
                "mpv" -> mpv?.isPlaying ?: playing
                else -> runCatching { ijk?.isPlaying ?: playing }.getOrDefault(playing)
            }
            if (danmakuOn && durationMs > 0 && positionMs >= danmakuNextMs - 10_000) {
                val from = danmakuNextMs
                try {
                    val page = withContext(Dispatchers.IO) {
                        api.danmaku(drama.id, episodes[index].id, from, durationMs)
                    }
                    val known = danmakuItems.map { it.id }.toSet()
                    danmakuItems = (danmakuItems + page.items.filter { it.id !in known })
                        .sortedBy { it.timeMs }
                    danmakuNextMs = if (page.nextMs > from) page.nextMs else durationMs
                    danmakuError = ""
                } catch (e: kotlinx.coroutines.CancellationException) { throw e
                } catch (e: Exception) {
                    danmakuError = "弹幕拉取失败：${SourceHosts.mask(e.message)}"
                    danmakuNextMs = from + 30_000 // 失败跳过30秒窗口后继续拉，不整集放弃
                }
            }
            if (++tick % 20 == 0) saveProgress()
            // v0.1.21 掉帧判据：每10秒记 MPV 丢帧计数增量+hwdec实际
            // +臻彩开/关，日志能分辨解码掉帧/渲染掉帧/臻彩开销
            if (kernel == "mpv" && tick % 40 == 0) {
                val e = mpv
                if (e != null) {
                    val vo = e.frameDropCount(); val dec = e.decoderDropCount()
                    val mis = e.mistimedCount()
                    if (vo != lastVoDrop || dec != lastDecDrop || mis != lastMistimed) {
                        DiagLog.log("播放",
                            "丢帧 vo=$vo decoder=$dec mistimed=$mis " +
                            "hwdec=${e.hwdecText()} 臻彩=${if (zhencaiOn) "开" else "关"}")
                        lastVoDrop = vo; lastDecDrop = dec; lastMistimed = mis
                    }
                }
            }
            delay(250)
        }
    }

    LaunchedEffect(controlsVisible, playing, showMore, showEpisodes, locked, showQuality, showSpeed, showRatio) {
        if (controlsVisible && playing && store.playAutoHide && !showMore && !showEpisodes && !locked && !showQuality && !showSpeed && !showRatio) { delay(3500); controlsVisible = false }
    }
    fun fmt(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return "%02d:%02d".format(t / 60, t % 60)
    }
    fun downloadCurrent() {
        downloadState = manager.enqueue(drama, listOf(episodes[index])) + "，去「下载」页看队列进度"
    }

    // 半屏默认竖屏；点全屏进横屏全屏铺满，退出/返回先退横屏回竖屏半屏
    val activity = context as? Activity
    DisposableEffect(fullscreen) {
        activity?.let { act ->
            act.requestedOrientation = if (fullscreen)
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else if (store.tabletMode) ActivityInfo.SCREEN_ORIENTATION_SENSOR
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            val controller = WindowCompat.getInsetsController(act.window, act.window.decorView)
            if (fullscreen && store.playStatusFollow) {
                controller.systemBarsBehavior =
                    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            // 离开播放页恢复竖屏+系统栏，不把横屏带到其他页面
            activity?.let { act ->
                act.requestedOrientation = if (store.tabletMode) ActivityInfo.SCREEN_ORIENTATION_SENSOR
                    else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
                WindowCompat.getInsetsController(act.window, act.window.decorView)
                    .show(WindowInsetsCompat.Type.systemBars())
            }
        }
    }
    BackHandler(enabled = fullscreen) { fullscreen = false }
    RestReminder(store, playing) { doPause() }
    Column(Modifier.fillMaxSize().background(palette.bg)) {
        Box(
            (when {
                fullscreen -> Modifier.fillMaxSize()
                // 宽源半屏照小果固定 16:9 宽盒；竖源/未知保留高盒，
                // 容器按真实比例收缩居中黑边，不再硬拉满
                videoAspect >= 1f -> Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                else -> Modifier.fillMaxWidth().fillMaxHeight(0.52f)
            })
                .background(Color.Black)
                .clipToBounds() // 裁剪档溢出部分在此裁掉（照小果 ClipRect+OverflowBox）
                .onSizeChanged { videoHeightPx = it.height; videoWidthPx = it.width }
                .pointerInput(episodes.size, videoHeightPx, videoWidthPx) {
                    // 互斥照小果：滑动调节开=左亮度右音量；关且上下滑切集开=切集
                    var startX = 0f
                    detectVerticalDragGestures(
                        onDragStart = { offset -> dragTotal = 0f; startX = offset.x },
                        onDragEnd = {
                            if (!store.playSwipeAdjust && store.playSwipeEpisode) {
                                val th = (videoHeightPx / 4f).coerceAtLeast(120f)
                                if (dragTotal < -th && index < episodes.lastIndex) { saveProgress(); index++ }
                                else if (dragTotal > th && index > 0) { saveProgress(); index-- }
                            }
                        },
                        onVerticalDrag = { _, dy ->
                            dragTotal += dy
                            if (store.playSwipeAdjust && videoHeightPx > 0) {
                                val frac = -dy / videoHeightPx
                                val act = context as? Activity
                                if (startX < videoWidthPx / 2f) {
                                    act?.let {
                                        val lp = it.window.attributes
                                        val cur = if (lp.screenBrightness in 0f..1f)
                                            lp.screenBrightness else 0.5f
                                        val next = (cur + frac).coerceIn(0.01f, 1f)
                                        lp.screenBrightness = next
                                        it.window.attributes = lp
                                        adjustNote = "亮度 ${(next * 100).toInt()}%"
                                    }
                                } else {
                                    val am = context.getSystemService(android.content.Context.AUDIO_SERVICE)
                                        as android.media.AudioManager
                                    val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
                                    val cur = am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC)
                                    val next = (cur + (frac * max).toInt()).coerceIn(0, max)
                                    if (next != cur) am.setStreamVolume(
                                        android.media.AudioManager.STREAM_MUSIC, next, 0)
                                    adjustNote = "音量 ${if (max > 0) next * 100 / max else 0}%"
                                }
                            }
                        }
                    )
                }
                .pointerInput(Unit) {
                    // v0.1.23 长按临时2倍速，松手恢复按剧倍速；长按不触发点按显隐
                    var justLongPressed = false
                    detectTapGestures(
                        onTap = { if (!justLongPressed) controlsVisible = !controlsVisible
                            justLongPressed = false },
                        onDoubleTap = { if (playing) doPause() else doPlay() },
                        onPress = {
                            val up = withTimeoutOrNull(450) { tryAwaitRelease() }
                            if (up == null) {
                                justLongPressed = true
                                longPress2x = true; doSpeed(2f)
                                tryAwaitRelease()
                                longPress2x = false; doSpeed(speed)
                            }
                        }
                    )
                }
        ) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // 照小果 VideoFit.size + Center/OverflowBox：不靠内核内部保比例，
                // 自己按真实视频比例算显示尺寸，把表面容器收成视频比例再居中填满，
                // 容器比例=视频比例，内层填满也不变形。适应=min(黑边)、拉伸=铺满、
                // 裁剪=max(溢出居中+外层clipToBounds裁)。三内核同一套。
                // 比例未知时先铺满，尺寸回调到再收（小果 source==null 同样先给整框）。
                val fitH = when {
                    videoAspect <= 0f || resizeMode == 1 -> maxHeight
                    resizeMode == 2 -> maxOf(maxHeight, maxWidth / videoAspect)
                    else -> minOf(maxHeight, maxWidth / videoAspect)
                }
                val fitW = if (videoAspect <= 0f || resizeMode == 1) maxWidth
                    else fitH * videoAspect
                Box(Modifier.requiredSize(fitW, fitH)) {
            if (kernel == "exo") {
                AndroidView(
                    {
                        PlayerView(it).apply {
                            player = exo; useController = false
                            // 容器已按视频比例收好，内层只管填满（照小果 BoxFit.fill）
                            resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                            exoView = this
                        }
                    },
                    Modifier.fillMaxSize()
                )
            } else {
                AndroidView(
                    { ctx ->
                        SurfaceView(ctx).apply {
                            surfaceViewRef = this
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(h: SurfaceHolder) {
                                    surfaceHolder = h
                                    if (kernel == "mpv") mpv?.setDisplay(h)
                                    else ijk?.setSurface(h.surface)
                                }
                                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, ht: Int) {
                                    surfaceHolder = h
                                    // 表面像素尺寸记账：半屏小表面放大到全屏后，
                                    // MPV vo 必须按新尺寸重建，否则按旧小表面渲染再拉大=糊
                                    if (w > 0 && ht > 0) surfaceSize = w to ht
                                    // 表面尺寸变化后重申比例，防横竖切换后mpv按旧表面拉宽
                                    if (kernel == "mpv") {
                                        mpv?.setVideoScaleMode(resizeMode, aspectKnown = videoAspect > 0f)
                                        // 尺寸回调若漏，表面变化时直读显示尺寸补比例，防容器不收
                                        mpv?.videoSizeLive()?.let { (vw, vh) ->
                                            if (vw > 0 && vh > 0) {
                                                videoAspect = vw.toFloat() / vh
                                                mpv?.setVideoScaleMode(resizeMode, aspectKnown = true)
                                            }
                                        }
                                    }
                                    DiagLog.log("播放", "表面尺寸 ${w}x$ht 内核=$kernel 比例档=$resizeMode 视频比例=$videoAspect")
                                }
                                override fun surfaceDestroyed(h: SurfaceHolder) {
                                    if (kernel == "mpv") mpv?.setDisplay(null)
                                    surfaceHolder = null
                                }
                            })
                        }
                    },
                    Modifier.fillMaxSize()
                )
            }
                }
            }
            freezeBitmap?.let { bmp ->
                Image(
                    bmp.asImageBitmap(), null, Modifier.fillMaxSize(),
                    contentScale = ContentScale.FillBounds
                )
            }
            if (danmakuOn) {
                DanmakuOverlay(
                    remember(danmakuItems, danmakuBlock) {
                        val words = danmakuBlock.split(",", "，", " ").map { it.trim() }.filter { it.isNotEmpty() }
                        if (words.isEmpty()) danmakuItems else danmakuItems.filter { item -> words.none { item.text.contains(it) } }
                    },
                    positionMs, danmakuDensity, danmakuAlpha, danmakuFontScale, danmakuSpeedScale,
                    danmakuArea, danmakuStroke, playing, if (longPress2x) 2f else speed,
                    Modifier.fillMaxSize().padding(top = 56.dp))
            }
            // 极播I全屏形态：顶部返回+标题+右上芯片，左下圆钮，底部小按钮+进度+右下更多
            // 清晰度/倍速/比例统一点开选择列表（照极播I点选形态），不再点一下循环
            val setRatioMode = { mode: Int ->
                resizeMode = mode
                exoView?.resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                mpv?.setVideoScaleMode(resizeMode, aspectKnown = videoAspect > 0f)
                showRatio = false
            }
            val setSpeedMode = { v: Float ->
                speed = v; store.playSpeed = speed; store.setDramaSpeed(drama.id, v); doSpeed(speed); showSpeed = false
            }
            // 表面像素尺寸变化（半屏→全屏/比例容器收放/旋转）后防抖重挂：
            // MPV vo 按新表面尺寸重建 EGL，IJK 重设 surface，防旧小表面渲染拉大发糊
            LaunchedEffect(surfaceSize) {
                val cur = surfaceSize
                if (cur.first <= 0) return@LaunchedEffect
                if (appliedSurfaceSize.first == 0) { appliedSurfaceSize = cur; return@LaunchedEffect }
                if (cur == appliedSurfaceSize) return@LaunchedEffect
                // v0.1.21 防抖加强：150->400ms，尺寸短时来回（切集/
                // 比例校正）不重挂 vo，重挂本身就是一次掉帧+黑闪
                delay(400)
                if (surfaceSize != cur || surfaceSize == appliedSurfaceSize)
                    return@LaunchedEffect
                appliedSurfaceSize = cur
                val holder = surfaceHolder ?: return@LaunchedEffect
                when (kernel) {
                    "mpv" -> mpv?.onSurfaceResized(holder, cur.first, cur.second)
                    "ijk" -> runCatching { ijk?.setSurface(holder.surface) }
                }
                DiagLog.log("播放", "表面尺寸变化重挂 ${cur.first}x${cur.second} 内核=$kernel")
            }
            val toggleZhencai = {
                zhencaiOn = !zhencaiOn; store.zhencaiOn = zhencaiOn; if (zhencaiOn) { superResOn = false; store.superResOn = false }
                when {
                    kernel == "mpv" -> applyZhencai()
                    zhencaiOn -> {
                        // v0.1.3 臻彩同步极播G v0.1.30：臻彩仅 MPV
                        // 着色器链，点开就自动切 MPV 内核（持久化），
                        // 重进播放页即生效，不让用户自己找内核开关。
                        store.playerKernel = "mpv"; kernelChoice = "mpv"
                        downloadState = "臻彩已开，已自动切 MPV 内核，重进播放页生效"
                        DiagLog.log("播放", "臻彩开：非MPV内核自动切MPV，重进播放页生效")
                    }
                    else -> downloadState = "臻彩已关"
                }
            }
            // 右上角小字：当前时间（随控制层）+ 网速（开关开全屏常显），
            // 不居中、不做胶囊、不放播放进度时间
            if (fullscreen && ((store.playFsShowTime && controlsVisible) || store.playFsShowSpeed)) {
                Text(
                    listOf(
                        if (store.playFsShowTime && controlsVisible) clockText else "",
                        if (store.playFsShowSpeed) netSpeedText else ""
                    ).filter { it.isNotEmpty() }.joinToString(" · "),
                    color = Color(0xCCFFFFFF), fontSize = 11.sp,
                    modifier = Modifier.align(Alignment.TopEnd)
                        .padding(top = 8.dp, end = 14.dp)
                )
            }
            if (adjustNote.isNotEmpty()) {
                Text(adjustNote, color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.Center)
                        .clip(RoundedCornerShape(14.dp)).background(Color(0x99000000))
                        .padding(horizontal = 16.dp, vertical = 8.dp))
            }
            if (longPress2x) {
                Text("2.0x 长按加速中", color = Color.White, fontSize = 14.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 64.dp)
                        .clip(RoundedCornerShape(14.dp)).background(Color(0x99000000))
                        .padding(horizontal = 16.dp, vertical = 8.dp))
            }
            if (skipNote.isNotEmpty()) {
                Row(Modifier.align(Alignment.BottomCenter).padding(bottom = 118.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    PlayChip("$skipNote · 撤销") {
                        when (skipUndoAction) {
                            "clearIntro" -> { skipIntroMs = 0; store.setSkipIntroMs(drama.id, 0) }
                            "clearOutro" -> { skipOutroEndMs = 0; store.setSkipOutroFromEndMs(drama.id, 0) }
                            "seek" -> {
                                if (skipUndoEpisode >= 0 && skipUndoEpisode != index) {
                                    pendingResumeMs = skipUndoPos; resumeConsumed = false
                                    index = skipUndoEpisode
                                } else if (skipUndoPos >= 0) doSeek(skipUndoPos)
                            }
                        }
                        skipNote = ""; skipUndoAction = ""
                    }
                    PlayChip("知道了") { skipNote = ""; skipUndoAction = "" }
                }
            }
            if (locked) {
                Box(Modifier.align(Alignment.BottomStart).padding(14.dp)) {
                    PlayChip("🔒 已锁定") { locked = false }
                }
            } else if (controlsVisible) {
                Column(
                    Modifier.align(Alignment.TopStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                        .padding(start = 14.dp, end = 14.dp,
                            top = if (fullscreen) 28.dp else 12.dp, bottom = 12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        PlayChip("‹ 返回") { if (fullscreen) fullscreen = false else { saveProgress(); onBack() } }
                        Spacer(Modifier.width(12.dp))
                        Text(drama.title, color = Color.White, fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        PlayChip("选集", active = showEpisodes) { showEpisodes = !showEpisodes; showMore = false }
                        Spacer(Modifier.width(8.dp))
                        PlayChip("速度 ${speed}x", active = showSpeed) { showSpeed = !showSpeed; showQuality = false; showRatio = false }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text("第${episodes[index].index}集 / 共${episodes.size}集 · 上下滑切集" +
                        if (quality.isNotEmpty()) " · $quality" else "",
                        color = Color(0xFFC7D0DA), fontSize = 12.sp)
                    if (error.isNotEmpty()) Text(error, color = Color(0xFFFF8A80), fontSize = 14.sp)
                    if (downloadState.isNotEmpty() && fullscreen)
                        Text(downloadState, color = Color(0xFFFFCC80), fontSize = 12.sp)
                }
                if (!playing) {
                    Text("▶", color = Color(0xCCFFFFFF), fontSize = 22.sp,
                        modifier = Modifier.align(Alignment.Center)
                            .clip(RoundedCornerShape(24.dp)).background(Color(0x66000000))
                            .clickable { doPlay() }.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                // 左下圆按钮排：锁定/臻彩/弹幕（G已有能力真接线）
                Column(Modifier.align(Alignment.BottomStart).padding(start = 12.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlayChip("🔒 锁定") { locked = true }
                    PlayChip(if (zhencaiOn) "臻彩开" else "臻彩关", active = zhencaiOn) { toggleZhencai() }
                    PlayChip(if (superResOn) "超分开" else "超分关", active = superResOn) {
                        superResOn = !superResOn; store.superResOn = superResOn
                        if (superResOn) { zhencaiOn = false; store.zhencaiOn = false }
                        if (kernel == "mpv") applyZhencai()
                        else if (superResOn) { store.playerKernel = "mpv"; kernelChoice = "mpv"; skipNote = "超分已开，已自动切 MPV 内核，重进播放页生效" }
                    }
                    PlayChip(if (danmakuOn) "弹幕开" else "弹幕关", active = danmakuOn) {
                        danmakuOn = !danmakuOn; store.danmakuOn = danmakuOn
                    }
                }
                Column(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    if (showEpisodes) {
                        Text("选集（共${episodes.size}集）", color = Color.White, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Column(Modifier.heightIn(max = 150.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            episodes.chunked(8).forEach { rowEps ->
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    rowEps.forEach { ep ->
                                        PlayChip("${ep.index}", active = episodes.indexOf(ep) == index) {
                                            saveProgress(); index = episodes.indexOf(ep); showEpisodes = false
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (showMore) {
                        Text("更多", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Column(Modifier.heightIn(max = 220.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                PlayChip("内核·" + when (kernelChoice) {
                                    "mpv" -> "MPV"; "ijk" -> "IJK"; else -> "Exo" }) {
                                    kernelChoice = when (kernelChoice) {
                                        "exo" -> "mpv"; "mpv" -> "ijk"; else -> "exo" }
                                    store.playerKernel = kernelChoice
                                    downloadState = "内核已切${kernelChoice.uppercase()}，重进播放页生效"
                                }
                                PlayChip("比例·" + listOf("适应", "拉伸", "裁剪")[resizeMode],
                                    active = showRatio) { showRatio = !showRatio; showQuality = false; showSpeed = false }
                                PlayChip("速度 ${speed}x", active = showSpeed) {
                                    showSpeed = !showSpeed; showQuality = false; showRatio = false }
                                PlayChip(if (zhencaiOn) "臻彩开" else "臻彩关", active = zhencaiOn) { toggleZhencai() }
                    PlayChip(if (superResOn) "超分开" else "超分关", active = superResOn) {
                        superResOn = !superResOn; store.superResOn = superResOn
                        if (superResOn) { zhencaiOn = false; store.zhencaiOn = false }
                        if (kernel == "mpv") applyZhencai()
                        else if (superResOn) { store.playerKernel = "mpv"; kernelChoice = "mpv"; skipNote = "超分已开，已自动切 MPV 内核，重进播放页生效" }
                    }
                                PlayChip(if (following) "已追更" else "追更", active = following) {
                                    following = store.toggleFollow(drama) }
                                PlayChip("下载本集") { downloadCurrent() }
                            }
                            // v0.1.23 跳过片头片尾按剧标记（带撤销）
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                PlayChip(if (skipIntroMs > 0)
                                    "片头跳至${fmt(skipIntroMs)}" else "标记片头到此") {
                                    val pos = curPos()
                                    if (pos > 1000) {
                                        skipIntroMs = pos; store.setSkipIntroMs(drama.id, pos)
                                        introSkippedFor = index
                                        skipNote = "已标记片头，每集自动跳过"
                                        skipUndoAction = "clearIntro"
                                    } else downloadState = "先播过片头再标记"
                                }
                                PlayChip(if (skipOutroEndMs > 0)
                                    "片尾提前${fmt(skipOutroEndMs)}" else "标记片尾从此") {
                                    val dur = curDur(); val pos = curPos()
                                    if (dur > 0 && dur - pos in 1000..dur / 2) {
                                        skipOutroEndMs = dur - pos
                                        store.setSkipOutroFromEndMs(drama.id, skipOutroEndMs)
                                        outroSkippedFor = index
                                        skipNote = "已标记片尾，每集自动下一集"
                                        skipUndoAction = "clearOutro"
                                    } else downloadState = "到片尾处再标记"
                                }
                                if (skipIntroMs > 0 || skipOutroEndMs > 0) {
                                    PlayChip("清除跳过标记") {
                                        skipIntroMs = 0; skipOutroEndMs = 0
                                        store.setSkipIntroMs(drama.id, 0)
                                        store.setSkipOutroFromEndMs(drama.id, 0)
                                        downloadState = "本剧跳过标记已清除"
                                    }
                                }
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.horizontalScroll(rememberScrollState())) {
                                PlayChip("弹幕密度 " + listOf("稀疏", "适中", "密集")[danmakuDensity]) {
                                    danmakuDensity = (danmakuDensity + 1) % 3; store.danmakuDensity = danmakuDensity }
                                PlayChip("弹幕透明度 ${(danmakuAlpha * 100).toInt()}%") {
                                    danmakuAlpha = when (danmakuAlpha) {
                                        0.5f -> 0.7f; 0.7f -> 0.9f; 0.9f -> 1f; else -> 0.5f }
                                    store.danmakuAlpha = danmakuAlpha }
                                PlayChip("弹幕字号 ${danmakuFontScale}x") {
                                    danmakuFontScale = when (danmakuFontScale) {
                                        0.8f -> 1f; 1f -> 1.2f; 1.2f -> 1.4f; else -> 0.8f }
                                    store.danmakuFontScale = danmakuFontScale }
                                PlayChip("弹幕速度 ${danmakuSpeedScale}x") {
                                    danmakuSpeedScale = when (danmakuSpeedScale) {
                                        0.8f -> 1f; 1f -> 1.25f; 1.25f -> 1.5f; else -> 0.8f }
                                    store.danmakuSpeedScale = danmakuSpeedScale }
                                PlayChip("弹幕区域 " + listOf("顶部", "上半屏", "全屏")[danmakuArea]) {
                                    danmakuArea = (danmakuArea + 1) % 3; store.danmakuArea = danmakuArea }
                                PlayChip(if (danmakuStroke) "弹幕描边开" else "弹幕描边关",
                                    active = danmakuStroke) {
                                    danmakuStroke = !danmakuStroke; store.danmakuStroke = danmakuStroke }
                            }
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                OutlinedTextField(
                                    value = danmakuBlock,
                                    onValueChange = { danmakuBlock = it; store.danmakuBlock = it },
                                    label = { Text("弹幕屏蔽词（逗号分隔）", fontSize = 11.sp) },
                                    singleLine = true, modifier = Modifier.weight(1f),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White, unfocusedTextColor = Color.White,
                                        focusedLabelColor = Color(0xFFC7D0DA),
                                        unfocusedLabelColor = Color(0xFFC7D0DA))
                                )
                                if (danmakuBlock.isNotEmpty()) PlayChip("清空屏蔽词") {
                                    danmakuBlock = ""; store.danmakuBlock = "" }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (showQuality) {
                        Text("清晰度选择", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        if (candidates.size <= 1) {
                            Text("只有一档清晰度", color = Color(0xFFC7D0DA), fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState())) {
                            candidates.forEachIndexed { i, c ->
                                PlayChip((if (c.quality > 0) "${c.quality}P" else "自动") +
                                    (if (c.codec.isNotEmpty()) " ${c.codec.uppercase()}" else "") +
                                    (if (candidates.size > 1) " · 档${i + 1}" else ""),
                                    active = i == candIdx) {
                                    showQuality = false
                                    if (c.quality > 0) store.setDramaQuality(drama.id, c.quality)
                                    if (i != candIdx) playCandidate(i, resumeOverride = curPos())
                                }
                            }
                            if (candidates.isEmpty()) PlayChip("清晰度加载中") { }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (showSpeed) {
                        Text("倍速选择", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { v ->
                                PlayChip("${v}x", active = speed == v) { setSpeedMode(v) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    if (showRatio) {
                        Text("比例选择", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf("适应", "拉伸", "裁剪").forEachIndexed { i, label ->
                                PlayChip(label, active = resizeMode == i) { setRatioMode(i) }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TransportKey("⏮", enabled = index > 0) { saveProgress(); index-- }
                        TransportKey(if (playing) "⏸" else "▶", big = true) {
                            if (playing) doPause() else doPlay() }
                        TransportKey("⏭", enabled = index < episodes.lastIndex) { saveProgress(); index++ }
                        TransportKey("⏪5秒") { doSeek(curPos() - 5000) }
                        TransportKey("⏩15秒") { doSeek(curPos() + 15000) }
                        Spacer(Modifier.weight(1f))
                        PlayChip("清晰度·" + (candidates.getOrNull(candIdx)?.quality?.takeIf { it > 0 }
                            ?.let { "${it}P" } ?: "自动"), active = showQuality) {
                            showQuality = !showQuality; showSpeed = false; showRatio = false
                        }
                        Spacer(Modifier.width(8.dp))
                        PlayChip("倍速 ${speed}x", active = showSpeed) {
                            showSpeed = !showSpeed; showQuality = false; showRatio = false }
                        Spacer(Modifier.width(8.dp))
                        PlayChip("比例·" + listOf("适应", "拉伸", "裁剪")[resizeMode],
                            active = showRatio) {
                            showRatio = !showRatio; showQuality = false; showSpeed = false }
                        Spacer(Modifier.width(8.dp))
                        PlayChip("更多", active = showMore) { showMore = !showMore; showEpisodes = false }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(fmt(scrubbing?.let { (it * durationMs).toLong() } ?: positionMs),
                            color = Color(0xFFEEEEEE), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        Slider(
                            value = scrubbing ?: if (durationMs > 0) positionMs.toFloat() / durationMs else 0f,
                            onValueChange = { scrubbing = it },
                            onValueChangeFinished = {
                                scrubbing?.let { if (durationMs > 0) doSeek((it * durationMs).toLong()) }
                                scrubbing = null
                            },
                            modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = palette.primary, activeTrackColor = palette.primary)
                        )
                        Text(fmt(durationMs), color = Color(0xFFEEEEEE), fontSize = 12.sp, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.width(8.dp))
                        PlayChip(if (fullscreen) "退出横屏" else "横屏全屏") { fullscreen = !fullscreen }
                    }
                }
            }
        }
        if (!fullscreen) {
            // 信息区下半可滚动
            Column(
                Modifier.weight(1f).widthIn(max = 760.dp).fillMaxWidth().align(Alignment.CenterHorizontally).verticalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Text(drama.title, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(
                    "第${episodes[index].index}集 / 共${episodes.size}集" +
                        if (quality.isNotEmpty()) " · $quality" else "",
                    color = palette.sub, fontSize = 14.sp
                )
                if (danmakuOn && danmakuError.isNotEmpty()) {
                    Text(danmakuError, color = Color(0xFFFFCC80), fontSize = 12.sp)
                }
                if (downloadState.isNotEmpty()) {
                    Text(downloadState, color = palette.primary, fontSize = 12.sp)
                }
                Spacer(Modifier.height(12.dp))
                // 次操作一行等宽图标小字不换行，热区≥48dp
                Row(Modifier.fillMaxWidth()) {
                    val activeTasks = manager.tasks.count {
                        it.drama.id == drama.id && it.state != DownloadState.DONE
                    }
                    ActionItem("⬇", if (activeTasks > 0) "下载·$activeTasks" else "下载",
                        Modifier.weight(1f), palette) { showBatch = !showBatch }
                    ActionItem(if (following) "★" else "☆", if (following) "已追更" else "追更",
                        Modifier.weight(1f), palette, active = following) {
                        following = store.toggleFollow(drama)
                    }
                    ActionItem("💬", if (danmakuOn) "弹幕开" else "弹幕关",
                        Modifier.weight(1f), palette, active = danmakuOn) {
                        danmakuOn = !danmakuOn; store.danmakuOn = danmakuOn
                    }
                    ActionItem("◔", "${speed}x", Modifier.weight(1f), palette, active = showSpeed) {
                        controlsVisible = true
                        showSpeed = !showSpeed; showQuality = false; showRatio = false
                    }
                    ActionItem("✦", if (zhencaiOn) "臻彩开" else "臻彩关",
                        Modifier.weight(1f), palette, active = zhencaiOn) {
                        zhencaiOn = !zhencaiOn; store.zhencaiOn = zhencaiOn; if (zhencaiOn) { superResOn = false; store.superResOn = false }
                        when {
                            kernel == "mpv" -> applyZhencai()
                            zhencaiOn -> {
                                store.playerKernel = "mpv"; kernelChoice = "mpv"
                                downloadState = "臻彩已开，已自动切 MPV 内核，重进播放页生效"
                                DiagLog.log("播放", "臻彩开：非MPV内核自动切MPV，重进播放页生效")
                            }
                            else -> downloadState = "臻彩已关"
                        }
                    }
                    ActionItem("▭", listOf("比例适应", "比例拉伸", "比例裁剪")[resizeMode],
                        Modifier.weight(1f), palette, active = showRatio) {
                        controlsVisible = true
                        showRatio = !showRatio; showQuality = false; showSpeed = false
                    }
                }
                if (danmakuOn) {
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayChip("弹幕密度 " + listOf("稀疏", "适中", "密集")[danmakuDensity]) {
                            danmakuDensity = (danmakuDensity + 1) % 3
                            store.danmakuDensity = danmakuDensity
                        }
                        PlayChip("弹幕透明度 ${(danmakuAlpha * 100).toInt()}%") {
                            danmakuAlpha = when (danmakuAlpha) {
                                0.5f -> 0.7f; 0.7f -> 0.9f; 0.9f -> 1f; else -> 0.5f
                            }
                            store.danmakuAlpha = danmakuAlpha
                        }
                    }
                }
                if (showBatch) {
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "下载落点：" + if (store.downloadDirName.isNotEmpty())
                            store.downloadDirName + "（TF卡等自选目录）"
                        else "本机应用目录（未选TF卡目录，去「我的」选）",
                        color = palette.sub, fontSize = 12.sp
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayChip("下载本集") { downloadCurrent() }
                        PlayChip("下10集") {
                            downloadState = manager.enqueue(
                                drama, episodes.drop(index).take(10)
                            ) + "，去「下载」页看队列进度"
                        }
                        PlayChip("全部剩余") {
                            downloadState = manager.enqueue(
                                drama, episodes.drop(index)
                            ) + "，去「下载」页看队列进度"
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        PlayChip("全选下载") {
                            downloadState = manager.enqueue(drama, episodes) +
                                "，去「下载」页看队列进度"
                        }
                        PlayChip("选本段下载") {
                            downloadState = manager.enqueue(
                                drama, episodes.drop(segment * 50).take(50)
                            ) + "，去「下载」页看队列进度"
                        }
                        Text(
                            "共 ${episodes.size} 集 · 本段 ${episodes.drop(segment * 50).take(50).size} 集",
                            color = palette.sub, fontSize = 12.sp,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    manager.tasks.filter { it.drama.id == drama.id }.forEach { t ->
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "第${t.episode.index}集 " + when (t.state) {
                                DownloadState.DONE -> "已完成"
                                DownloadState.RUNNING ->
                                    if (t.percent >= 0) "下载中 ${t.percent}%" else "下载中"
                                DownloadState.QUEUED -> "排队中"
                                DownloadState.PAUSED -> "已暂停"
                                DownloadState.FAILED -> "失败 ${t.error}"
                            },
                            color = palette.sub, fontSize = 12.sp
                        )
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("选集", color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(8.dp))
                // 50集一段
                val segCount = (episodes.size + 49) / 50
                if (segCount > 1) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (seg in 0 until segCount) {
                            val from = seg * 50 + 1
                            val to = minOf((seg + 1) * 50, episodes.size)
                            PlayChip("$from-$to", active = seg == segment) { segment = seg }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
                val downloaded = manager.downloadedKeys()
                val segEpisodes = episodes.drop(segment * 50).take(50)
                segEpisodes.chunked(5).forEach { rowEps ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        rowEps.forEach { ep ->
                            val pos = episodes.indexOf(ep)
                            val isCurrent = pos == index
                            val isDone = "${drama.id}-${ep.index}" in downloaded
                            Box(
                                Modifier.weight(1f).clip(RoundedCornerShape(8.dp))
                                    .background(if (isCurrent) palette.primary else palette.card)
                                    .clickable { if (pos != index) { saveProgress(); index = pos } }
                                    .padding(vertical = 12.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    if (isDone) "${ep.index} ✓" else "${ep.index}",
                                    color = if (isCurrent) Color.White else palette.text,
                                    fontSize = 14.sp, maxLines = 1
                                )
                            }
                        }
                        repeat(5 - rowEps.size) { Spacer(Modifier.weight(1f)) }
                    }
                }
                if (drama.intro.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Text(drama.intro, color = palette.sub, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun ActionItem(
    icon: String, label: String, modifier: Modifier, palette: Palette,
    active: Boolean = false, onClick: () -> Unit
) {
    Column(
        modifier.heightIn(min = 48.dp).clickable { onClick() }.padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(icon, color = if (active) palette.primary else palette.text, fontSize = 16.sp, maxLines = 1)
        Text(label, color = if (active) palette.primary else palette.sub, fontSize = 11.sp, maxLines = 1)
    }
}

// 极播I chip：半透明深灰实心药丸，白字，无描边无阴影
@Composable
private fun PlayChip(text: String, active: Boolean = false, onClick: () -> Unit) {
    Text(
        text, color = Color.White, fontSize = 12.sp, maxLines = 1,
        modifier = Modifier.clip(RoundedCornerShape(16.dp))
            .background(if (active) Color(0xCC2E7D32) else Color(0x993A4149))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}

@Composable
private fun TransportKey(text: String, big: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Text(
        text, color = if (enabled) Color.White else Color(0xFF777777),
        fontSize = if (big) 15.sp else 13.sp, maxLines = 1,
        modifier = Modifier.padding(horizontal = 5.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0x993A4149))
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = if (big) 14.dp else 10.dp, vertical = 7.dp)
    )
}
@Composable
private fun DanmakuOverlay(
    items: List<DanmakuItem>, positionMs: Long,
    densityLevel: Int, alpha: Float, fontScale: Float, speedScale: Float,
    areaLevel: Int, stroke: Boolean, playing: Boolean, playSpeed: Float, modifier: Modifier
) {
    // 弹幕卡顿真因（v0.1.10）：位置绑 250ms 进度轮询=4fps 步进，
    // 且每条弹幕 5 个 Text（四向描边+本体）随轮询全量重组重画。
    // 改法：独立帧时钟驱动 + 锚点插值（轮询只校准锚点），单 Canvas
    // 绘制，字形测量结果缓存，只更新位置不重测字形。
    var anchorPos by remember { mutableStateOf(positionMs) }
    var anchorAt by remember { mutableStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(positionMs) {
        anchorPos = positionMs
        anchorAt = SystemClock.elapsedRealtime()
    }
    var frameTick by remember { mutableStateOf(0L) }
    LaunchedEffect(playing) {
        if (!playing) return@LaunchedEffect
        while (true) {
            withFrameMillis { frameTick = it }
        }
    }
    val textMeasurer = rememberTextMeasurer()
    // v0.1.23 弹幕定版：竖屏16横屏20 x 倍率0.8-1.4，Medium，行距1.3
    val landscapeDm = LocalConfiguration.current.orientation ==
        android.content.res.Configuration.ORIENTATION_LANDSCAPE
    val fontSp = (if (landscapeDm) 20f else 16f) * fontScale.coerceIn(0.8f, 1.4f)
    // 字形缓存：text+颜色 -> 测量结果，样式变化时整表失效
    val glyphCache = remember(fontSp, alpha, stroke) {
        mutableMapOf<String, androidx.compose.ui.text.TextLayoutResult>()
    }
    Canvas(modifier) {
        val now = SystemClock.elapsedRealtime()
        val pos = if (playing) anchorPos + ((now - anchorAt) * playSpeed).toLong() else positionMs
        val widthPx = size.width
        val heightPx = size.height
        if (widthPx <= 0f || heightPx <= 0f) return@Canvas
        val lanes = listOf(3, 6, 9)[densityLevel.coerceIn(0, 2)]
        val maxVisible = listOf(6, 12, 24)[densityLevel.coerceIn(0, 2)]
        // 速度按屏宽基准：横移速度=屏宽/6.5s x 倍率0.8-1.5
        val duration = (6500f / speedScale.coerceIn(0.8f, 1.5f)).toLong()
        val areaH = heightPx * listOf(0.3f, 0.5f, 0.92f)[areaLevel.coerceIn(0, 2)]
        val laneH = (areaH / lanes.coerceAtLeast(1)).coerceAtLeast(fontSp * 1.3f)
        // items 按时间有序，二分定位窗口，避免每帧全量 filter
        var lo = 0; var hi = items.size
        val fromMs = pos - duration
        while (lo < hi) {
            val mid = (lo + hi) / 2
            if (items[mid].timeMs < fromMs) lo = mid + 1 else hi = mid
        }
        val visible = ArrayList<DanmakuItem>()
        var i = lo
        while (i < items.size && items[i].timeMs <= pos) {
            visible.add(items[i]); i++
        }
        val draw = if (visible.size > maxVisible) visible.takeLast(maxVisible) else visible
        clipRect {
            for (item in draw) {
                val progress = (pos - item.timeMs).toFloat() / duration
                val lane = (item.id.hashCode() and 0x7fffffff) % lanes
                val base = if (item.colorArgb != 0L) Color(item.colorArgb) else Color.White
                val key = item.text + "|" + item.colorArgb
                if (glyphCache.size > 256) glyphCache.clear()
                val layout = glyphCache.getOrPut(key) {
                    textMeasurer.measure(
                        item.text,
                        TextStyle(color = base.copy(alpha = alpha), fontSize = fontSp.sp,
                                fontWeight = FontWeight.Medium, lineHeight = (fontSp * 1.3f).sp),
                        maxLines = 1
                    )
                }
                val x = widthPx - progress * (widthPx + layout.size.width)
                val y = lane * laneH
                if (x + layout.size.width < 0f || x > widthPx) continue
                if (stroke) {
                    val strokeLayout = glyphCache.getOrPut(key + "|s") {
                        textMeasurer.measure(
                            item.text,
                            TextStyle(color = Color.Black.copy(alpha = 0.85f * alpha),
                                fontSize = fontSp.sp, fontWeight = FontWeight.Medium,
                                lineHeight = (fontSp * 1.3f).sp),
                            maxLines = 1
                        )
                    }
                    val d = 1.5.dp.toPx() // 描边1.5半透明
                    drawText(strokeLayout, topLeft = Offset(x - d, y))
                    drawText(strokeLayout, topLeft = Offset(x + d, y))
                    drawText(strokeLayout, topLeft = Offset(x, y - d))
                    drawText(strokeLayout, topLeft = Offset(x, y + d))
                }
                drawText(layout, topLeft = Offset(x, y))
            }
        }
        // 引用 frameTick 保证每帧重绘（位置插值靠它推进）
        if (frameTick == Long.MIN_VALUE) drawRect(Color.Transparent)
    }
}

@Composable
private fun LocalPlayScreen(entry: DownloadEntry, store: Store, onBack: () -> Unit) {
    val context = LocalContext.current
    val exo = remember { ExoPlayer.Builder(context).build() }
    var localPos by remember { mutableStateOf(0L) }
    var localPlaying by remember { mutableStateOf(true) }
    // 离线优先用下载时缓存的弹幕
    val cachedDanmaku = remember(entry.dramaId, entry.episodeIndex) {
        runCatching {
            val f = File(context.filesDir,
                "danmaku-cache/${entry.dramaId}-${entry.episodeIndex}.json")
            if (!f.exists()) emptyList() else {
                val arr = org.json.JSONArray(f.readText())
                (0 until arr.length()).mapNotNull { i ->
                    arr.optJSONObject(i)?.let {
                        DanmakuItem(it.optString("id"), it.optString("text"),
                            it.optLong("time"), it.optLong("color"))
                    }
                }.filter { it.text.isNotEmpty() }
            }
        }.getOrDefault(emptyList())
    }
    LaunchedEffect(Unit) {
        while (true) {
            localPos = exo.currentPosition.coerceAtLeast(0)
            localPlaying = exo.isPlaying
            delay(500)
        }
    }
    DisposableEffect(Unit) { onDispose { exo.release() } }
    // v0.1.3 本地播放同样防暗屏：播着保持亮屏，暂停/退出释放
    LaunchedEffect(localPlaying) {
        val act = context as? Activity ?: return@LaunchedEffect
        if (localPlaying) act.window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else act.window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    DisposableEffect(Unit) {
        onDispose {
            (context as? Activity)?.window
                ?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }
    LaunchedEffect(entry.filePath) {
        val uri = if (entry.filePath.startsWith("content://")) Uri.parse(entry.filePath)
        else Uri.fromFile(File(entry.filePath))
        exo.setMediaItem(MediaItem.fromUri(uri))
        exo.prepare(); exo.playWhenReady = true
    }
    RestReminder(store, localPlaying) { exo.pause() }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            { PlayerView(it).apply {
                player = exo; useController = true
                resizeMode = androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
            } },
            Modifier.fillMaxSize()
        )
        if (cachedDanmaku.isNotEmpty()) {
            DanmakuOverlay(cachedDanmaku, localPos, 1, 0.9f, 1f, 1f, 0, true,
                localPlaying, 1f, Modifier.fillMaxSize().padding(top = 56.dp))
        }
        Text(
            "‹ ${entry.title} ${if (entry.episodeIndex > 0) "第${entry.episodeIndex}集" else "合集"}（本地）",
            color = Color.White,
            modifier = Modifier.align(Alignment.TopStart).padding(16.dp).clickable { onBack() }
        )
    }
}

private const val TERMS =
    "极播A是基于极播底盘的番剧播放器，Bangumi 提供资料、TVBox 接口提供线路、弹弹play 提供弹幕，" +
        "仅为播放工具，不存储、不分发任何视频内容。里模式默认关，开启后可见成人向条目，请确认成年后使用。" +
        "所有内容版权归原权利方所有，请合法合规使用。不同意请勿使用。"

/** 设置玻璃卡：毛玻璃实底（95%不透明）压住壁纸，字在卡上看得清。 */
private fun Modifier.settingsGlassCard(palette: Palette): Modifier {
    val shape = RoundedCornerShape(20.dp)
    return this
        .shadow(6.dp, shape, ambientColor = palette.primary.copy(alpha = 0.22f),
            spotColor = palette.primary.copy(alpha = 0.30f))
        .clip(shape)
        .background(if (palette.dark) Color(0xF21A2027) else Color(0xF2FFFFFF))
        .border(1.dp, palette.glassBorder, shape)
}

@Composable
private fun SettingsCard(
    title: String, palette: Palette,
    foldKey: String? = null, store: Store? = null,
    defaultFolded: Boolean = false, itemCount: Int = 0,
    summary: String = "", forceExpand: Boolean = false, badge: String = "",
    content: @Composable ColumnScope.() -> Unit
) {
    // 长低频组可折叠：状态按组落盘、杀进程恢复；异常强制展开加角标；
    // 收起显关键值摘要，收起不等于关闭功能。无 foldKey 的短组不折。
    var folded by remember(foldKey) {
        mutableStateOf(
            if (foldKey == null) false
            else store?.settingsFolded(foldKey) ?: defaultFolded
        )
    }
    val expanded = foldKey == null || !folded || forceExpand
    val arrowDeg by animateFloatAsState(if (expanded) 180f else 0f, label = "foldArrow")
    Column(Modifier.fillMaxWidth().settingsGlassCard(palette).padding(16.dp)) {
        Row(
            Modifier.fillMaxWidth()
                .then(
                    if (foldKey != null) Modifier
                        .semantics {
                            stateDescription =
                                (if (expanded) "已展开" else "已收起") +
                                    if (itemCount > 0) "，共${itemCount}项" else ""
                        }
                        .clickable {
                            folded = !folded
                            store?.setSettingsFolded(foldKey, folded)
                        }
                    else Modifier
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (badge.isNotEmpty()) {
                Spacer(Modifier.width(8.dp))
                Text(
                    badge, color = Color.White, fontSize = 11.sp,
                    modifier = Modifier.clip(RoundedCornerShape(50))
                        .background(Color(0xFF2563EB))
                        .padding(horizontal = 8.dp, vertical = 2.dp)
                )
            }
            Spacer(Modifier.weight(1f))
            if (foldKey != null) {
                Icon(
                    Icons.Filled.KeyboardArrowDown, contentDescription = null,
                    tint = palette.sub, modifier = Modifier.rotate(arrowDeg)
                )
            }
        }
        if (!expanded && summary.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(summary, color = palette.sub, fontSize = 12.sp)
        }
        AnimatedVisibility(expanded) {
            Column {
                Spacer(Modifier.height(8.dp))
                content()
            }
        }
    }
}

/** 全 App 一套选中样式：主色16%浅底+主色描边+对勾+加粗，
 * 不用 FilterChip 默认色（淡紫根因），选中不只靠颜色。 */
@Composable
private fun JiboChip(palette: Palette, selected: Boolean, onClick: () -> Unit, label: String, heightDp: Int = 36, fontSp: Int = 14) {
    FilterChip(
        selected = selected, onClick = onClick,
        modifier = Modifier.height(heightDp.dp),
        label = {
            Text(
                (if (selected) "✓ " else "") + label, fontSize = fontSp.sp,
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            containerColor = palette.card, labelColor = palette.sub,
            selectedContainerColor = palette.primary.copy(alpha = 0.16f),
            selectedLabelColor = palette.primaryText
        ),
        border = FilterChipDefaults.filterChipBorder(
            borderColor = palette.glassBorder,
            selectedBorderColor = palette.primary,
            selectedBorderWidth = 1.5.dp
        )
    )
}

@Composable
private fun SettingSwitch(title: String, sub: String, checked: Boolean, palette: Palette,
                          onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onChange(!checked) }
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.text, fontSize = 15.sp)
            if (sub.isNotEmpty()) Text(sub, color = palette.sub, fontSize = 12.sp)
        }
        // 标准 52x32 开关不缩放（scale 只缩视觉、热区不变），整行可点
        Switch(checked, onChange)
    }
}

@Composable
private fun MineScreen(
    api: AnimeApi, store: Store, palette: Palette,
    themeMode: Int, themeColor: Int,
    onThemeMode: (Int) -> Unit, onThemeColor: (Int) -> Unit,
    tabletMode: Boolean, onTabletMode: (Boolean) -> Unit,
    onLocalPlay: (DownloadEntry) -> Unit, onOpenDrama: (Drama) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var swipeAdjust by remember { mutableStateOf(store.playSwipeAdjust) }
    var swipeEpisode by remember { mutableStateOf(store.playSwipeEpisode) }
    var autoHide by remember { mutableStateOf(store.playAutoHide) }
    var statusFollow by remember { mutableStateOf(store.playStatusFollow) }
    var fsTime by remember { mutableStateOf(store.playFsShowTime) }
    var fsSpeed by remember { mutableStateOf(store.playFsShowSpeed) }
    var bgPlay by remember { mutableStateOf(store.playBgPlay) }
    var ttsReminder by remember { mutableStateOf(store.ttsReminder) }
    var pipAuto by remember { mutableStateOf(store.playPipAuto) }
    val history = remember { store.history() }
    LazyColumn(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            PageTitle("我的", palette)
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().settingsGlassCard(palette).padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("平板模式", color = palette.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        if (tabletMode) "开：主界面跟随旋转，横屏宽屏布局" else "关：竖屏锁定",
                        color = palette.sub, fontSize = 12.sp
                    )
                }
                Switch(tabletMode, { onTabletMode(it) })
            }
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().settingsGlassCard(palette).padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AsyncImage(
                    "file:///android_asset/theme_avatars/${THEMES[themeColor].asset}",
                    null, Modifier.size(52.dp).clip(RoundedCornerShape(26.dp)),
                    contentScale = ContentScale.Crop
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("极播A", color = palette.text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text("Bangumi + Kazumi规则 + 弹弹play", color = palette.sub, fontSize = 14.sp)
                    Text(
                        "戏言玩家 与 Muse 好大儿 共同制作 · v${UpdateCheck.currentVersion(context)}",
                        color = palette.sub, fontSize = 12.sp
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard("主题", palette) {
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "跟随系统", 1 to "白天", 2 to "黑夜").forEach { (mode, name) ->
                    JiboChip(palette, themeMode == mode, { onThemeMode(mode) }, name)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                THEMES.forEachIndexed { i, theme ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(
                            Modifier.size(44.dp).clip(RoundedCornerShape(22.dp))
                                .background(theme.primary)
                                .clickable { onThemeColor(i) },
                            contentAlignment = Alignment.Center
                        ) {
                            AsyncImage(
                                "file:///android_asset/theme_avatars/${theme.asset}",
                                theme.name, Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop
                            )
                            if (themeColor == i) {
                                Box(
                                    Modifier.fillMaxSize().background(Color(0x33000000)),
                                    contentAlignment = Alignment.Center
                                ) { Text("✓", color = Color.White, fontSize = 16.sp) }
                            }
                        }
                        Text(theme.name, color = palette.sub, fontSize = 11.sp)
                    }
                }
            }
            }
        }
        item {
            SettingsCard("轻账号同步", palette) {
            var syncUser by remember { mutableStateOf(store.syncUser) }
            var userInput by remember { mutableStateOf(store.syncUser) }
            var passInput by remember { mutableStateOf("") }
            var syncNote by remember { mutableStateOf("") }
            var syncBusy by remember { mutableStateOf(false) }
            Text(
                "端到端加密：记录在本机加密后才上传，服务器只存密文，我们也看不见你的观看记录。密码不上传、不存服务器；忘记密码没有找回，云端密文解不开（本机记录还在，换新账号重新同步）。与极播G同一轻账号，A/G记录分开存。",
                color = palette.sub, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            if (syncUser.isNotEmpty() && store.syncToken.isNotEmpty()) {
                Text("已登录：$syncUser", color = palette.text, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = syncClick@{
                        if (syncBusy) return@syncClick
                        syncBusy = true; syncNote = "同步中…"
                        scope.launch {
                            syncNote = withContext(Dispatchers.IO) { Sync.syncNow(store) }
                            syncBusy = false
                        }
                    }, enabled = !syncBusy) { Text("立即同步") }
                    OutlinedButton(onClick = syncClick@{
                        scope.launch { withContext(Dispatchers.IO) { Sync.logout(store) } }
                        syncUser = ""; syncNote = "已退出登录，本机历史追更保留"
                    }) { Text("退出登录") }
                }
            } else {
                OutlinedTextField(userInput, { userInput = it }, Modifier.fillMaxWidth(),
                    placeholder = { Text("账号（3-32位字母数字下划线）") }, singleLine = true)
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(passInput, { passInput = it }, Modifier.fillMaxWidth(),
                    placeholder = { Text("密码（至少6位）") }, singleLine = true,
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation())
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = syncClick@{
                        if (syncBusy) return@syncClick
                        syncBusy = true; syncNote = "登录中…"
                        scope.launch {
                            syncNote = withContext(Dispatchers.IO) {
                                Sync.loginOrRegister(store, userInput, passInput, register = false)
                            }
                            syncUser = store.syncUser; syncBusy = false
                        }
                    }, enabled = !syncBusy) { Text("登录") }
                    OutlinedButton(onClick = syncClick@{
                        if (syncBusy) return@syncClick
                        syncBusy = true; syncNote = "注册中…"
                        scope.launch {
                            syncNote = withContext(Dispatchers.IO) {
                                Sync.loginOrRegister(store, userInput, passInput, register = true)
                            }
                            syncUser = store.syncUser; syncBusy = false
                        }
                    }, enabled = !syncBusy) { Text("注册") }
                }
            }
            if (syncNote.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(syncNote, color = palette.primary, fontSize = 12.sp)
            }
            }
        }
        item {
            SettingsCard("接口与里模式", palette) {
            var liMode by remember { mutableStateOf(store.liMode) }
            var tvboxUrl by remember { mutableStateOf(store.sourceHost) }
            var dandanId by remember { mutableStateOf(store.dandanAppId) }
            var dandanSecret by remember { mutableStateOf(store.dandanAppSecret) }
            var sourceNote by remember { mutableStateOf("") }
            SettingSwitch("里模式", "默认关；开后才显示 Bangumi NSFW 条目与 TVBox 里番分类。不接 I 站",
                liMode, palette) {
                liMode = it; store.liMode = it; api.liMode = it
                sourceNote = if (it) "里模式已开，回首页点「里模式」看" else "里模式已关，成人向条目已隐藏"
            }
            Spacer(Modifier.height(8.dp))
            Text("TVBox 接口（配置 URL 或苹果CMS api 基址，空=内置 Kazumi 规则线路开箱即看）", color = palette.sub, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(tvboxUrl, { tvboxUrl = it }, Modifier.fillMaxWidth(),
                placeholder = { Text("https://…/tvbox.json 或 …/api.php/provide/vod") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    store.sourceHost = tvboxUrl.trim(); api.customHost = store.sourceHost
                    sourceNote = if (store.sourceHost.isEmpty()) "已恢复内置线路"
                        else "接口已保存，回首页重新加载线路"
                }) { Text("保存接口") }
                OutlinedButton(onClick = {
                    tvboxUrl = ""; store.sourceHost = ""; api.customHost = ""
                    sourceNote = "已清空，恢复内置线路"
                }) { Text("恢复自带") }
            }
            Spacer(Modifier.height(12.dp))
            Text("弹弹play 弹幕密钥（AppId / AppSecret，不填则无弹幕并明说）", color = palette.sub, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(dandanId, { dandanId = it }, Modifier.fillMaxWidth(),
                placeholder = { Text("AppId") }, singleLine = true)
            Spacer(Modifier.height(6.dp))
            OutlinedTextField(dandanSecret, { dandanSecret = it }, Modifier.fillMaxWidth(),
                placeholder = { Text("AppSecret") }, singleLine = true)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = {
                store.dandanAppId = dandanId; store.dandanAppSecret = dandanSecret
                api.dandanAppId = store.dandanAppId; api.dandanAppSecret = store.dandanAppSecret
                sourceNote = "弹弹play 密钥已保存"
            }) { Text("保存密钥") }
            if (sourceNote.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                Text(sourceNote, color = palette.primary, fontSize = 12.sp)
            }
            }
        }
        item {
            SettingsCard("播放内核", palette) {
            Text("默认 Exo（HLS 直连）；MPV/IJK 同一直链。下次进入播放页生效。", color = palette.sub, fontSize = 12.sp)
            Spacer(Modifier.height(8.dp))
            var kernel by remember { mutableStateOf(store.playerKernel) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("exo" to "Exo", "mpv" to "MPV", "ijk" to "IJK").forEach { (k, name) ->
                    JiboChip(palette, kernel == k, { kernel = k; store.playerKernel = k }, name)
                }
            }
            var zhencai by remember { mutableStateOf(store.zhencaiOn) }
            SettingSwitch("臻彩", "deband去色带+色彩+CAS锐化，动漫档；仅 MPV 内核，打开自动切 MPV，默认关",
                zhencai, palette) {
                zhencai = it; store.zhencaiOn = it
                if (it) { store.superResOn = false }
                if (it && kernel != "mpv") { kernel = "mpv"; store.playerKernel = "mpv" }
            }
            var superRes by remember { mutableStateOf(store.superResOn) }
            SettingSwitch("超分", "Anime4K 智能链（Clamp+Restore+Upscale），看番/里番低清源补细节；仅 MPV，与臻彩互斥，打开自动切 MPV，默认关",
                superRes, palette) {
                superRes = it; store.superResOn = it
                if (it) { zhencai = false; store.zhencaiOn = false }
                if (it && kernel != "mpv") { kernel = "mpv"; store.playerKernel = "mpv" }
            }
            var rootSched by remember { mutableStateOf(store.rootSchedOn) }
            SettingSwitch("ROOT GPU调度", "仅 root 设备：播放时接管 GPU 频率保超分/臻彩帧率，退出恢复；无 root 自动降级不缺功能，默认关",
                rootSched, palette) {
                rootSched = it; store.rootSchedOn = it
            }
            }
        }
        item {
            SettingsCard(
                "播放设置", palette, foldKey = "play", store = store,
                defaultFolded = true, itemCount = 9,
                summary = listOfNotNull(
                    if (swipeEpisode) "上下滑切集" else null,
                    if (swipeAdjust) "滑动调亮度音量" else null,
                    if (ttsReminder) "语音提醒开" else "语音提醒关",
                    if (bgPlay) "后台播放开" else null
                ).joinToString(" · "),
                forceExpand = swipeAdjust && swipeEpisode,
                badge = if (swipeAdjust && swipeEpisode) "注意" else ""
            ) {
            SettingSwitch("滑动调节亮度/音量", "左侧亮度、右侧音量；与上下滑切集互斥",
                swipeAdjust, palette) {
                swipeAdjust = it; store.playSwipeAdjust = it
                if (it) { swipeEpisode = false; store.playSwipeEpisode = false }
            }
            SettingSwitch("上下滑动切换剧集", "需先关闭滑动调节亮度/音量",
                swipeEpisode, palette) {
                swipeEpisode = it; store.playSwipeEpisode = it
                if (it) { swipeAdjust = false; store.playSwipeAdjust = false }
            }
            SettingSwitch("自动隐藏播控", "播放几秒后自动隐藏，点击恢复", autoHide, palette) {
                autoHide = it; store.playAutoHide = it
            }
            SettingSwitch("状态栏跟随播控隐藏", "横屏时收起状态栏与导航栏", statusFollow, palette) {
                statusFollow = it; store.playStatusFollow = it
            }
            SettingSwitch("全屏显示时间", "控制层显示时在全屏顶部显示当前时间", fsTime, palette) {
                fsTime = it; store.playFsShowTime = it
            }
            SettingSwitch("全屏显示网速", "全屏顶部显示本应用真实下载速率", fsSpeed, palette) {
                fsSpeed = it; store.playFsShowSpeed = it
            }
            SettingSwitch("后台播放", "退回桌面或锁屏后继续播放", bgPlay, palette) {
                bgPlay = it; store.playBgPlay = it
            }
            SettingSwitch("自动画中画", "退回桌面时自动进入小窗", pipAuto, palette) {
                pipAuto = it; store.playPipAuto = it
            }
            SettingSwitch("语音提醒", "看满5小时提醒休息、下载完成、追更更新时语音播报",
                ttsReminder, palette) {
                ttsReminder = it; store.ttsReminder = it
            }
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard("关于与更新", palette) {
            Text("更新记录", color = palette.text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            listOf(
                "v0.1.4 完整版：内置 Kazumi 现成规则线路开箱即看（看番/里番）；超分 Anime4K 与臻彩互斥；ROOT GPU调度；轻账号端到端加密同步（与G同账号分开存）；反馈/更新渠道接好",
                "v0.1.3 图标闪电像素照极播I原图（只换蓝底与Anime字）；播放防暗屏；臻彩动漫档默认关、点开自动切MPV；删红果解密残留",
                "v0.1.2 图标蓝底白闪电带Anime小字（闪电形态后判不对，v0.1.3 已换原形）",
                "v0.1.1 图标对标极播I：Anime小字不裁切，蓝底白闪电安全区内",
                "v0.1.0 动漫版开工：极播G底盘换源，Bangumi今日放送/本季/热门/高分/搜索/详情章节，TVBox接口多线路播放（type1 CMS），弹弹play弹幕匹配，里模式默认关不接I站"
            ).take(10).forEach { line ->
                Text(line, color = palette.sub, fontSize = 12.sp,
                    modifier = Modifier.padding(top = 4.dp))
            }
            Spacer(Modifier.height(8.dp))
            var checkNote by remember { mutableStateOf("") }
            var checking by remember { mutableStateOf(false) }
            var manualTag by remember { mutableStateOf<String?>(null) }
            var dlPct by remember { mutableStateOf(-1) }
            var dlSpeed by remember { mutableStateOf(0.0) }
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "当前版本 v${UpdateCheck.currentVersion(context)}",
                    color = palette.sub, fontSize = 14.sp,
                    modifier = Modifier.weight(1f)
                )
                Button(
                    modifier = Modifier.height(40.dp),
                    onClick = {
                        if (checking) return@Button
                        checking = true; checkNote = "正在检查更新…"; manualTag = null
                        scope.launch {
                            withContext(Dispatchers.IO) {
                                UpdateCheck.check(context,
                                    onLatest = { tag ->
                                        scope.launch(Dispatchers.Main) {
                                            checking = false
                                            if (UpdateCheck.isNewer(tag, UpdateCheck.currentVersion(context))) {
                                                manualTag = tag
                                                checkNote = "有新版本 $tag" +
                                                    if (UpdateCheck.ignoredTag(context) == tag) "（已忽略，可手动下载）" else ""
                                            } else checkNote = "已是最新 v${UpdateCheck.currentVersion(context)}"
                                        }
                                    },
                                    onFail = { msg, _ ->
                                        scope.launch(Dispatchers.Main) { checking = false; checkNote = msg }
                                    })
                            }
                        }
                    },
                    enabled = !checking
                ) { Text("检查更新") }
                manualTag?.let { tag ->
                    Button(
                        onClick = {
                            if (dlPct in 0..99) return@Button
                            dlPct = 0; checkNote = "正在下载 $tag…"
                            scope.launch {
                                val file = withContext(Dispatchers.IO) {
                                    UpdateCheck.downloadApk(context, tag) { pct, spd ->
                                        scope.launch(Dispatchers.Main) { dlPct = pct; dlSpeed = spd }
                                    }
                                }
                                if (file == null) {
                                    dlPct = -1
                                    checkNote = UpdateCheck.lastFailureNote
                                        .ifEmpty { "下载失败，检查网络后重试" }
                                } else {
                                    dlPct = 100
                                    checkNote = when (UpdateCheck.installApk(context, file, tag)) {
                                        UpdateCheck.InstallResult.OPENED -> "已打开系统安装，点确认安装"
                                        UpdateCheck.InstallResult.NO_PERMISSION -> {
                                            UpdateCheck.openInstallPermissionSettings(context)
                                            "下载好了，去设置允许安装后回来再点下载更新"
                                        }
                                        UpdateCheck.InstallResult.INVALID_PACKAGE -> "下载包校验不过，已拦下不装"
                                        UpdateCheck.InstallResult.FAILED -> "打开安装器失败，稍后再试"
                                    }
                                }
                            }
                        }
                    ) { Text("下载更新") }
                }
            }
            if (dlPct in 0..99) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(
                    progress = dlPct / 100f, modifier = Modifier.fillMaxWidth(), color = palette.primary
                )
                Text(
                    "下载中 $dlPct%" + if (dlSpeed > 0) " · ${"%.1f".format(dlSpeed)}MB/s" else "",
                    color = palette.sub, fontSize = 12.sp
                )
            }
            if (checkNote.isNotEmpty()) Text(checkNote, color = palette.primary, fontSize = 12.sp)
            Text(
                "项目地址：github.com/xiyanwanjiaa/jibo-a",
                color = palette.sub, fontSize = 12.sp,
                modifier = Modifier.clickable {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(UpdateCheck.REPO_URL))
                        )
                    }
                }.padding(vertical = 4.dp)
            )
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard("一键反馈", palette) {
            Text(
                "写清问题，预览日志（已打码）后点发送才联网。反馈落到 GitHub Issues。",
                color = palette.sub, fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            var feedbackNote by remember { mutableStateOf("") }
            var feedbackPreview by remember { mutableStateOf<Feedback.Payload?>(null) }
            var feedbackResult by remember { mutableStateOf("") }
            var feedbackSending by remember { mutableStateOf(false) }
            OutlinedTextField(
                feedbackNote, { feedbackNote = it }, Modifier.fillMaxWidth(),
                placeholder = { Text("比如：第3集播放黑屏") }, minLines = 2
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    feedbackPreview = Feedback.buildPayload(context, feedbackNote)
                    feedbackResult = ""
                }) { Text("预览日志") }
                Button(
                    onClick = {
                        val payload = feedbackPreview ?: Feedback.buildPayload(context, feedbackNote)
                        feedbackSending = true; feedbackResult = "发送中…"
                        scope.launch {
                            val msg = withContext(Dispatchers.IO) { Feedback.send(payload) }
                            feedbackSending = false; feedbackResult = msg
                        }
                    },
                    enabled = !feedbackSending
                ) { Text("发送反馈") }
            }
            feedbackPreview?.let { payload ->
                Spacer(Modifier.height(8.dp))
                Text("标题：${payload.title}", color = palette.text, fontSize = 12.sp)
                Text(
                    payload.body, color = palette.sub, fontSize = 11.sp,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
                        .background(palette.surface).padding(10.dp)
                )
            }
            if (feedbackResult.isNotEmpty()) {
                Text(feedbackResult, color = palette.primary, fontSize = 12.sp)
            }
            }
            Spacer(Modifier.height(12.dp))
            SettingsCard(
                "使用条款与免责声明", palette, foldKey = "terms", store = store,
                defaultFolded = true, summary = "点开查看全文"
            ) {
            Spacer(Modifier.height(8.dp))
            Text(TERMS, color = palette.sub, fontSize = 14.sp)
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}
