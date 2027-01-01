package app.anihome.launcher.ui

import android.app.Notification
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.service.notification.StatusBarNotification
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import app.anihome.launcher.R
import app.anihome.launcher.notifications.HomeNotifications

/**
 * Now playing, from the media notification: artwork, title and artist, the app's own buttons
 * (previous, play or pause, next, like…) as icons, and mute. Compact: two short rows. Always
 * shown in full (no expand), never dimmed, and dismissable even when the app keeps the
 * notification after it was closed.
 */
internal class MediaStrip(private val activity: AppCompatActivity, private val onOpen: () -> Unit) : LinearLayout(activity) {
    private fun dp(v: Int) = ArtworkUi.dp(activity, v)
    private val art = ImageView(activity).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(10).toFloat())
        }
    }
    private val title = TextView(activity).apply { textSize = 14f; setTextColor(-1); maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        typeface = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL) }
    private val artist = TextView(activity).apply { textSize = 12f; setTextColor(0xFFC4C6D0.toInt()); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
    private val close = icon(R.drawable.ic_close, "Dismiss player")
    private val buttons = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
    private val audio = activity.getSystemService(AudioManager::class.java)
    var key: String? = null; private set

    init {
        orientation = VERTICAL; setPadding(dp(10), dp(8), dp(6), dp(2)); visibility = GONE
        background = GradientDrawable().apply { setColor(ControlCenter.SURFACE_HIGH); cornerRadius = dp(20).toFloat() }
        isClickable = true; isFocusable = true
        val top = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        top.addView(art, LayoutParams(dp(44), dp(44)))
        val text = LinearLayout(activity).apply { orientation = VERTICAL; setPadding(dp(10), 0, dp(4), 0) }
        text.addView(title); text.addView(artist)
        top.addView(text, LayoutParams(0, -2, 1f))
        top.addView(close, LayoutParams(dp(32), dp(32)))
        addView(top)
        addView(buttons, LayoutParams(-1, dp(36)))
    }

    private fun icon(res: Int, label: String) = ImageButton(activity).apply {
        setImageResource(res); imageTintList = ColorStateList.valueOf(-1); contentDescription = label; tooltipText = label
        scaleType = ImageView.ScaleType.FIT_CENTER; setPadding(dp(7), dp(7), dp(7), dp(7))
        background = android.graphics.drawable.RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(-1) })
    }

    /** True for a notification that belongs to a media session (a player). */
    companion object {
        fun isMedia(sbn: StatusBarNotification) = sbn.notification.extras.containsKey(Notification.EXTRA_MEDIA_SESSION)
        /** Players the user closed with ×, until their notification goes away (or a new one is posted). */
        private val closed = HashMap<String, Long>()
        fun isClosed(sbn: StatusBarNotification) = closed[sbn.key] == sbn.postTime
        /** Forgets closed players that are no longer around. */
        fun forgetGone(active: Collection<StatusBarNotification>) { val keys = active.map { it.key }.toSet(); closed.keys.retainAll(keys) }
    }

    /** Shows [sbn] (a media notification), or hides the strip when there is none. */
    fun show(sbn: StatusBarNotification?) {
        if (sbn == null || isClosed(sbn)) { visibility = GONE; key = null; return }
        key = sbn.key
        val n = sbn.notification; val extras = n.extras
        val token: MediaSession.Token? = runCatching {
            if (android.os.Build.VERSION.SDK_INT >= 33) extras.getParcelable(Notification.EXTRA_MEDIA_SESSION, MediaSession.Token::class.java)
            else @Suppress("DEPRECATION") extras.getParcelable(Notification.EXTRA_MEDIA_SESSION)
        }.getOrNull()
        // The session's own details (artwork especially): from the token, or the app's active session.
        val controller = token?.let { runCatching { MediaController(activity, it) }.getOrNull() }
            ?: runCatching {
                activity.getSystemService(android.media.session.MediaSessionManager::class.java)
                    .getActiveSessions(android.content.ComponentName(activity, HomeNotifications::class.java))
                    .firstOrNull { it.packageName == sbn.packageName }
            }.getOrNull()
        val meta = controller?.metadata
        title.text = meta?.getString(MediaMetadata.METADATA_KEY_TITLE) ?: extras.getCharSequence(Notification.EXTRA_TITLE) ?: "Now playing"
        val appName = runCatching { activity.packageManager.getApplicationLabel(activity.packageManager.getApplicationInfo(sbn.packageName, 0)).toString() }.getOrNull()
        artist.text = listOfNotNull((meta?.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString(), appName).distinct().joinToString(" · ")
        val bitmap = meta?.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: meta?.getBitmap(MediaMetadata.METADATA_KEY_ART)
        when {
            bitmap != null -> art.setImageBitmap(bitmap)
            else -> art.setImageDrawable(runCatching { n.getLargeIcon()?.loadDrawable(activity) }.getOrNull()
                ?: runCatching { activity.packageManager.getApplicationIcon(sbn.packageName) }.getOrNull())
        }
        // The app's own icons live in its resources.
        val appResources = runCatching { activity.packageManager.getResourcesForApplication(sbn.packageName) }.getOrNull()
        // The app's own buttons, as icons, then mute: spread evenly across one row.
        buttons.removeAllViews()
        // The app's own "close"/"stop" goes on the one × at the top, not as a second × in the row.
        val closing = Regex("(?i)\\b(close|stop|dismiss|cancel|exit)\\b")
        val all = n.actions.orEmpty().filter { it.actionIntent != null }
        val closeAction = all.firstOrNull { closing.containsMatchIn(it.title?.toString().orEmpty()) }
        all.filter { it !== closeAction }.take(5).forEach { action ->
            val b = icon(R.drawable.ic_cc_play, action.title?.toString() ?: "Media action")
            @Suppress("DEPRECATION")
            val drawable = runCatching { action.getIcon()?.loadDrawable(activity.createPackageContext(sbn.packageName, 0)) }.getOrNull()
                ?: runCatching { appResources?.getDrawable(action.icon, null) }.getOrNull()
            drawable?.let { b.setImageDrawable(it.mutate()) }
            b.imageTintList = ColorStateList.valueOf(-1)
            b.setOnClickListener { runCatching { action.actionIntent.send() } }
            buttons.addView(b, LayoutParams(0, -1, 1f))
        }
        // Like (thumbs up or heart), when the app's player supports rating what's playing.
        val canRate = controller?.playbackState?.actions?.let { it and android.media.session.PlaybackState.ACTION_SET_RATING != 0L } == true &&
            controller.ratingType.let { it == android.media.Rating.RATING_THUMB_UP_DOWN || it == android.media.Rating.RATING_HEART }
        if (canRate && controller != null) {
            val rating = meta?.getRating(MediaMetadata.METADATA_KEY_USER_RATING)
            val liked = rating?.let { if (it.ratingStyle == android.media.Rating.RATING_HEART) it.hasHeart() else it.isThumbUp } == true
            buttons.addView(icon(if (liked) R.drawable.ic_cc_liked else R.drawable.ic_cc_like, if (liked) "Liked" else "Like").apply {
                if (liked) imageTintList = ColorStateList.valueOf(ControlCenter.ACCENT)
                setOnClickListener {
                    val next = if (controller.ratingType == android.media.Rating.RATING_HEART) android.media.Rating.newHeartRating(!liked)
                        else if (liked) android.media.Rating.newUnratedRating(android.media.Rating.RATING_THUMB_UP_DOWN) else android.media.Rating.newThumbRating(true)
                    runCatching { controller.transportControls.setRating(next) }
                    postDelayed({ show(sbn) }, 400)
                }
            }, LayoutParams(0, -1, 1f))
        }
        val muted = audio?.isStreamMute(AudioManager.STREAM_MUSIC) == true
        buttons.addView(icon(if (muted) R.drawable.ic_cc_silent else R.drawable.ic_cc_volume, if (muted) "Unmute" else "Mute").apply {
            setOnClickListener {
                runCatching { audio?.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_TOGGLE_MUTE, 0) }
                postDelayed({ show(sbn) }, 150)
            }
        }, LayoutParams(0, -1, 1f))
        close.setOnClickListener {
            // Clearable: dismiss it. Kept by its app (even after closing it): hide it here, quietly.
            closeAction?.let { runCatching { it.actionIntent.send() } }
            if (sbn.isClearable) HomeNotifications.dismiss(sbn.key)
            closed[sbn.key] = sbn.postTime
            visibility = GONE
        }
        setOnClickListener { n.contentIntent?.let { runCatching { it.send(); onOpen() } } }
        visibility = VISIBLE
    }
}
