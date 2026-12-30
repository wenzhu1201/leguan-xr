package com.itemshop.app.content

import android.content.Context
import android.media.MediaPlayer
import android.speech.tts.TextToSpeech
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.Locale

/** 商品语音介绍：有现成音频文件就直接播，没有就把文字合成语音读出来。可播放/暂停。 */
object VoiceIntro {
    private const val TAG = "ItemShop"
    private var tts: TextToSpeech? = null
    private var mp: MediaPlayer? = null

    /** 播放中（Compose 状态，按钮据此显示 播放/暂停） */
    var playing by androidx.compose.runtime.mutableStateOf(false)
        private set

    fun isPlaying(): Boolean = playing

    fun ensure(ctx: Context) {
        if (tts == null) {
            tts = TextToSpeech(ctx.applicationContext) { status ->
                if (status == TextToSpeech.SUCCESS) {
                    tts?.language = Locale.CHINESE
                    tts?.setOnUtteranceProgressListener(
                        object : android.speech.tts.UtteranceProgressListener() {
                            override fun onStart(utteranceId: String?) { playing = true }
                            override fun onDone(utteranceId: String?) { playing = false }
                            override fun onError(utteranceId: String?) { playing = false }
                        },
                    )
                    Log.i(TAG, "语音合成就绪")
                } else {
                    Log.w(TAG, "语音合成不可用: $status")
                }
            }
        }
    }

    fun stop() {
        runCatching { mp?.stop() }.getOrNull()
        runCatching { mp?.release() }.getOrNull()
        mp = null
        runCatching { tts?.stop() }.getOrNull()
        playing = false
    }

    /** 切换：正在放就停，没放就放（优先音频文件，其次文字合成） */
    fun toggle(ctx: Context, audioPath: String, text: String, loop: Boolean = false) {
        if (isPlaying()) {
            stop()
            Log.i(TAG, "语音介绍：停")
            return
        }
        play(ctx, audioPath, text, loop)
    }

    /** loop=true 时把商品自己的音乐当背景音乐循环放，转圈看货的时候一直有声音 */
    fun play(ctx: Context, audioPath: String, text: String, loop: Boolean = false) {
        ensure(ctx)
        stop()
        val a = audioPath.trim()
        if (a.isNotEmpty()) {
            val f = if (a.startsWith("http")) null else File(a)
            if (f == null || f.isFile) {
                runCatching {
                    mp = MediaPlayer().apply {
                        setDataSource(a)
                        isLooping = loop
                        setOnCompletionListener { mp = null; playing = false; Log.i(TAG, "语音介绍：播完") }
                        prepare()
                        start()
                        playing = true
                    }
                    Log.i(TAG, "语音介绍：播音频文件 $a 循环=$loop")
                    return
                }.onFailure { Log.w(TAG, "音频文件放不了: ${it.message}") }
            } else {
                Log.w(TAG, "音频文件不在本地: $a")
            }
        }
        if (text.isNotBlank()) {
            playing = true
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "intro")
            Log.i(TAG, "语音介绍：合成朗读 ${text.take(30)}")
        }
    }
}