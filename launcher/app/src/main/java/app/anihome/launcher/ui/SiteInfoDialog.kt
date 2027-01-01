package app.anihome.launcher.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import app.anihome.launcher.R
import app.anihome.launcher.data.HomeTile
import app.anihome.launcher.data.IconCache
import app.anihome.launcher.data.SiteIcons
import com.google.android.material.dialog.MaterialAlertDialogBuilder

/** A pinned site's own page: what it is and where it goes, with its name and link editable in place. */
internal object SiteInfoDialog {
    fun show(activity: AppCompatActivity, tile: HomeTile, addedAt: Long, onOpen: () -> Unit, onSave: (name: String, url: String?) -> Unit) {
        fun dp(value: Int) = ArtworkUi.dp(activity, value)
        val medium = android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL)
        fun text(value: String, size: Float, color: Int) = TextView(activity).apply { text = value; textSize = size; setTextColor(color) }
        val root = LinearLayout(activity).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(24), dp(24), dp(24), dp(4)) }

        val host = tile.url?.let { Uri.parse(it).host }?.removePrefix("www.")
        val header = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        header.addView(ImageView(activity).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
            background = GradientDrawable().apply { setColor(MaterialUi.SURFACE_HIGH); cornerRadius = dp(14).toFloat() }
            val icon = tile.iconPath?.let { IconCache.cachedFileIcon(it) ?: IconCache.fileIcon(it) }
            if (icon != null) setImageBitmap(icon)
            else { setImageResource(R.drawable.ic_info); setPadding(dp(12), dp(12), dp(12), dp(12)); imageTintList = android.content.res.ColorStateList.valueOf(MaterialUi.ON_SURFACE_VARIANT) }
        }, LinearLayout.LayoutParams(dp(52), dp(52)).apply { marginEnd = dp(16) })
        header.addView(LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            addView(text(tile.label, 20f, MaterialUi.ON_SURFACE).apply { typeface = medium; maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
            addView(text(host ?: "Pinned site", 14f, MaterialUi.ON_SURFACE_VARIANT).apply { maxLines = 1; ellipsize = android.text.TextUtils.TruncateAt.END })
        }, LinearLayout.LayoutParams(0, -2, 1f))
        root.addView(header)

        fun field(label: String, value: String, type: Int): EditText {
            root.addView(text(label, 12.5f, MaterialUi.ON_SURFACE_VARIANT).apply { setPadding(dp(4), dp(18), 0, dp(6)) })
            return EditText(activity).apply {
                setText(value); inputType = type; isSingleLine = true; textSize = 16f; setTextColor(MaterialUi.ON_SURFACE); setHintTextColor(MaterialUi.ON_SURFACE_VARIANT)
                background = GradientDrawable().apply { setColor(MaterialUi.SURFACE_HIGH); cornerRadius = dp(14).toFloat() }
                setPadding(dp(16), 0, dp(16), 0); contentDescription = label
            }
        }
        val name = field("Name", tile.label, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_WORDS).apply {
            filters = arrayOf(InputFilter.LengthFilter(200)); imeOptions = EditorInfo.IME_ACTION_NEXT or EditorInfo.IME_FLAG_NO_EXTRACT_UI
        }
        root.addView(name, LinearLayout.LayoutParams(-1, dp(50)))
        val link = field("Link", tile.url.orEmpty(), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI).apply {
            filters = arrayOf(InputFilter.LengthFilter(2048)); imeOptions = EditorInfo.IME_ACTION_DONE or EditorInfo.IME_FLAG_NO_EXTRACT_UI; hint = "https://"
        }
        val linkRow = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        linkRow.addView(link, LinearLayout.LayoutParams(0, dp(50), 1f))
        linkRow.addView(ArtworkUi.plainIcon(activity, R.drawable.ic_copy, "Copy link") {
            activity.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("Link", link.text.toString()))
            Toast.makeText(activity, "Link copied", Toast.LENGTH_SHORT).show()
        })
        linkRow.addView(ArtworkUi.plainIcon(activity, R.drawable.ic_share, "Share link") {
            runCatching { activity.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, link.text.toString()), null)) }
        })
        root.addView(linkRow)

        fun detail(label: String, value: String) = root.addView(LinearLayout(activity).apply {
            setPadding(dp(4), dp(10), dp(4), 0)
            addView(text(label, 14f, MaterialUi.ON_SURFACE_VARIANT), LinearLayout.LayoutParams(0, -2, 1f))
            addView(text(value, 14f, MaterialUi.ON_SURFACE))
        })
        root.addView(android.view.View(activity), LinearLayout.LayoutParams(-1, dp(8)))
        val browser = tile.packageName?.let { pkg -> runCatching { activity.packageManager.run { getApplicationLabel(getApplicationInfo(pkg, 0)).toString() } }.getOrNull() } ?: "AniBrave"
        detail("Opens in", "$browser, full screen")
        tile.url?.let { detail("Connection", if (it.startsWith("https://", true)) "Secure (HTTPS)" else "Not secure (HTTP)") }
        if (addedAt > 0) detail("Added", android.text.format.DateFormat.getMediumDateFormat(activity).format(addedAt))

        val dialog = MaterialAlertDialogBuilder(activity).setView(ScrollView(activity).apply { addView(root) })
            .setNeutralButton("Open site", null).setNegativeButton(R.string.action_cancel, null).setPositiveButton("Save", null).create()
        dialog.setOnShowListener {
            val save = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            fun changed() = name.text.toString().trim() != tile.label || link.text.toString().trim() != tile.url.orEmpty()
            fun refresh() { save.isEnabled = changed() }
            name.doAfterTextChanged { refresh() }; link.doAfterTextChanged { refresh() }; refresh()
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { dialog.dismiss(); onOpen() }
            save.setOnClickListener {
                val newName = name.text.toString().trim(); val typed = link.text.toString().trim()
                val url = if (typed == tile.url.orEmpty()) null else SiteIcons.normalizeUrl(typed)
                when {
                    newName.isBlank() -> name.error = "Enter a name"
                    typed != tile.url.orEmpty() && url == null -> link.error = "Enter a website address"
                    else -> { dialog.dismiss(); onSave(newName, url) }
                }
            }
        }
        dialog.show()
    }
}
