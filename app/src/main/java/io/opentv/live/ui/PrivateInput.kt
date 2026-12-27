// TideTV · 2026-12-27. Keep addresses out of status labels and clipboard previews.
package io.opentv.live.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import android.os.PersistableBundle
import android.text.InputType
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.EditText

/** Never echo an unknown scheme, host, user information, path or query on the TV. */
internal fun transportLabel(address: String): String = when {
    address.startsWith("http://127.0.0.1:", ignoreCase = true) &&
        address.substringAfter("://").substringBefore("/").substringAfter(":").toIntOrNull()?.let { it in 1..65535 } == true -> "HTTP · 本机"
    address.startsWith("https://", ignoreCase = true) -> "HTTPS"
    address.startsWith("http://", ignoreCase = true) -> "HTTP"
    address.startsWith("rtsp://", ignoreCase = true) -> "RTSP"
    else -> "媒体"
}

internal fun EditText.privateInput() {
    inputType = inputType or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
        imeOptions = imeOptions or EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
    }
}

/** Only called after the user explicitly selects Copy. Older Android versions lack clipboard extras. */
internal fun Context.copyPrivateLink(address: String) {
    val clip = ClipData.newPlainText("潮汐 TV", address)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
        val key = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ClipDescription.EXTRA_IS_SENSITIVE
        } else {
            "android.content.extra.IS_SENSITIVE"
        }
        clip.description.extras = PersistableBundle().apply { putBoolean(key, true) }
    }
    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clipboard.setPrimaryClip(clip)
}
