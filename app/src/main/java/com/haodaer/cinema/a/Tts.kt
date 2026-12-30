package com.haodaer.cinema.a

import android.content.Context
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import java.util.Locale

/**
 * 系统 TTS 语音提醒（看满5小时休息 / 下载完成 / 追更更新共用）。
 * 懒初始化、中文播报、排队不打断；TTS 不可用时回调明说，
 * 调用方只弹窗/记日志，不假装播报过。
 */
object TtsSpeaker {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false
    @Volatile private var failed = false
    private data class Pending(
        val text: String, val onUnavailable: (() -> Unit)?, val onDone: (() -> Unit)?
    )
    private val pending = mutableListOf<Pending>()
    private val doneCallbacks = mutableMapOf<String, () -> Unit>()
    private var utteranceSeq = 0

    /** 批次播报：多条合并成一句，去重保序上限 5 条。
     * onDone 只在真播完时回调（基线推进靠它）；引擎缺失/播报出错
     * 走 onUnavailable，调用方不推进基线、下次重试，不假报。 */
    fun speakBatch(
        ctx: Context, texts: List<String>,
        onDone: (() -> Unit)? = null, onUnavailable: (() -> Unit)? = null
    ) {
        val merged = PureUpdate.mergeTtsBatch(texts)
        if (merged.isEmpty()) { onDone?.invoke(); return }
        speak(ctx, merged, onUnavailable, onDone)
    }

    @Synchronized
    fun speak(
        ctx: Context, text: String,
        onUnavailable: (() -> Unit)? = null, onDone: (() -> Unit)? = null
    ) {
        if (failed) {
            DiagLog.log("语音提醒", "TTS不可用，未播报：$text")
            onUnavailable?.invoke()
            return
        }
        if (ready) {
            speakNow(text, onDone, onUnavailable)
            return
        }
        if (pending.any { it.text == text }) return // 同文待播去重
        pending.add(Pending(text, onUnavailable, onDone))
        if (tts != null) return // 初始化中，排队等回调
        val appCtx = ctx.applicationContext
        tts = TextToSpeech(appCtx) { status ->
            synchronized(this) {
                val engine = tts
                if (status == TextToSpeech.SUCCESS && engine != null) {
                    val lang = engine.setLanguage(Locale.CHINA)
                    if (lang == TextToSpeech.LANG_MISSING_DATA ||
                        lang == TextToSpeech.LANG_NOT_SUPPORTED
                    ) {
                        failed = true
                        DiagLog.log("语音提醒", "TTS中文语音包缺失，未播报")
                        pending.forEach { it.onUnavailable?.invoke() }
                        pending.clear()
                    } else {
                        ready = true
                        installListener(engine)
                        pending.forEach { speakNow(it.text, it.onDone, it.onUnavailable) }
                        pending.clear()
                    }
                } else {
                    failed = true
                    DiagLog.log("语音提醒", "TTS初始化失败 status=$status，未播报")
                    pending.forEach { it.onUnavailable?.invoke() }
                    pending.clear()
                }
            }
        }
    }

    private fun installListener(engine: TextToSpeech) {
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) {
                val cb = synchronized(this@TtsSpeaker) { doneCallbacks.remove(utteranceId) }
                cb?.invoke()
            }
            @Deprecated("deprecated") override fun onError(utteranceId: String?) {
                synchronized(this@TtsSpeaker) { doneCallbacks.remove(utteranceId) }
                DiagLog.log("语音提醒", "TTS播报出错，未确认播完")
            }
            override fun onError(utteranceId: String?, errorCode: Int) {
                synchronized(this@TtsSpeaker) { doneCallbacks.remove(utteranceId) }
                DiagLog.log("语音提醒", "TTS播报出错 code=$errorCode，未确认播完")
            }
        })
    }

    private fun speakNow(text: String, onDone: (() -> Unit)?, onUnavailable: (() -> Unit)?) {
        val id = "jibo-a-tts-${++utteranceSeq}"
        if (onDone != null) doneCallbacks[id] = onDone
        val result = tts?.speak(text, TextToSpeech.QUEUE_ADD, null, id)
        DiagLog.log("语音提醒", "播报：$text（result=$result）")
        if (result != TextToSpeech.SUCCESS) {
            doneCallbacks.remove(id)
            onUnavailable?.invoke()
        }
    }
}
