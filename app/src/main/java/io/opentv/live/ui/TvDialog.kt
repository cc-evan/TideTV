// 2026-12-27 TideTV。旧版 Android TV 上避免在按键分发期间切换到尚未就绪的窗口。
package io.opentv.live.ui

import android.app.AlertDialog
import android.os.Build
import android.view.WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE

internal fun AlertDialog.Builder.showOnTv(): AlertDialog = create().showOnTv()

internal fun AlertDialog.showOnTv(): AlertDialog {
    val target = window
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
