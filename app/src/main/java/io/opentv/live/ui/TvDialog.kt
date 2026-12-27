// 2026-12-27 TideTV。旧版 Android TV 上避免在按键分发期间切换到尚未就绪的窗口。
package io.opentv.live.ui

import android.app.AlertDialog
import android.os.Build
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
import android.view.WindowManager.LayoutParams.FLAG_SECURE

internal fun AlertDialog.Builder.showOnTv(sensitive: Boolean = false): AlertDialog =
    create().showOnTv(sensitive)

internal fun AlertDialog.showOnTv(sensitive: Boolean = false): AlertDialog {
    val target = window
    if (sensitive) target?.addFlags(FLAG_SECURE)
    if (target == null || Build.VERSION.SDK_INT > Build.VERSION_CODES.P) {
        show()
        return this
    }
    // Android 9 的 TV 窗口有时已经可见，但 ViewRoot 仍然丢弃按键。
    // 先显示弹窗，在首轮布局后再接收焦点，不改变系统长按时长或软键盘配置。
    target.addFlags(FLAG_NOT_FOCUSABLE)
    show()
    target.decorView.postDelayed({
        if (isShowing) target.clearFlags(FLAG_NOT_FOCUSABLE)
    }, 100L)
    return this
}
