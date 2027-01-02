package io.homeassistant.companion.android.common.assist

import android.content.Context
import android.media.AudioManager
import androidx.media.AudioAttributesCompat
import androidx.media.AudioFocusRequestCompat
import androidx.media.AudioManagerCompat
import io.homeassistant.companion.android.common.util.BluetoothVoiceRoute
import timber.log.Timber

interface AssistAudioFocus {

    /**
     * Request audio focus for the pipeline.
     */
    fun requestFocus()

    /**
     * Abandon audio focus previously requested via [requestFocus].
     */
    fun abandonFocus()
}

/**
 * Manages transient-exclusive audio focus for the Assist pipeline.
 *
 * Requests focus with [AudioAttributesCompat.USAGE_ASSISTANT] so that media players
 * duck or pause while the assistant is active. Call [requestFocus] when the pipeline
 * starts recording and [abandonFocus] when the pipeline completes.
 *
 * @param manager System audio manager. When `null`, audio-focus requests are skipped.
 * @param ctx Application context used for Bluetooth hands-free routing. Routing lifecycle
 *   callbacks still run when the audio manager is unavailable.
 */
class AssistAudioFocusImpl(private val manager: AudioManager?, private val ctx: Context? = null) :
    AssistAudioFocus {

    private var focusRequest: AudioFocusRequestCompat? = null
    private val focusListener = AudioManager.OnAudioFocusChangeListener { /* Not used */ }

    /**
     * Requests transient-exclusive audio focus for the Assist pipeline.
     *
     * The first call lazily creates the [AudioFocusRequestCompat]; subsequent calls
     * reuse the same request. Does nothing when [manager] is `null`.
     */
    override fun requestFocus() {
        ctx?.let { BluetoothVoiceRoute.acquire(it) }
        if (manager == null) return
        if (focusRequest == null) {
            focusRequest = AudioFocusRequestCompat.Builder(AudioManagerCompat.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE).run {
                setAudioAttributes(
                    AudioAttributesCompat.Builder().run {
                        setUsage(AudioAttributesCompat.USAGE_ASSISTANT)
                        setContentType(AudioAttributesCompat.CONTENT_TYPE_SPEECH)
                        build()
                    },
                )
                setOnAudioFocusChangeListener(focusListener)
                build()
            }
        }

        focusRequest?.let {
            try {
                AudioManagerCompat.requestAudioFocus(manager, it)
            } catch (e: Exception) {
                Timber.w(e, "Failed to request audio focus")
            }
        }
    }

    /**
     * Abandons audio focus previously requested via [requestFocus].
     *
     * Does nothing when [manager] is `null` or [requestFocus] was never called.
     */
    override fun abandonFocus() {
        if (manager != null && focusRequest != null) {
            AudioManagerCompat.abandonAudioFocusRequest(manager, focusRequest!!)
        }
    }


}
