package io.opentv.live.appearance

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.ui.showOnTv
import kotlinx.coroutines.*

class GalleryActivity : AppCompatActivity() {
    private val album by lazy { App.get().album }
    private val frameOnly by lazy { intent.getBooleanExtra("frame",false) }
    private val channel by lazy { intent.getStringExtra("channel") }
    private val title by lazy { intent.getStringExtra("name").orEmpty().take(22) }
    private val firstRun get() = App.get().channels.let { it.sources.isEmpty() && !it.inDemo }
    private val selected get() = channel?.let { album.artwork(it) ?: Scene.AUTO } ?:
        if (firstRun) album.welcome else album.wall
    private val scope = MainScope()
    private lateinit var ui: GalleryUi
    private lateinit var canvas: SceneView
    private lateinit var strip: GalleryStrip
    private lateinit var frame: PhotoFrame
    private lateinit var editor: FrameLayout
    private lateinit var hero: TextView
    private lateinit var type: TextView
    private lateinit var description: TextView
    private lateinit var status: TextView
    private lateinit var manage: TextView
    private lateinit var upload: TextView
    private lateinit var back: TextView
    private lateinit var veil: View
    private lateinit var transfer: PictureTransfer
    private var scene = Scene(Scene.AUTO, "跟随频道")
    private var scenes = emptyList<Scene>()
    private var importing = false
    private var managing = false
    private lateinit var headingLabel: TextView
    private lateinit var commonButtons: View
    private lateinit var managementButtons: View
    private lateinit var usePhoto: TextView
    private var skipRelease = KeyEvent.KEYCODE_UNKNOWN
    private val contentPicker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == RESULT_OK) it.data?.data?.let { uri -> acceptFile(uri) }
    }
    private val filePicker = registerForActivityResult(ActivityResultContracts.OpenDocument()) {
        if (it != null) acceptFile(it)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ui = GalleryUi(this)
        transfer = PictureTransfer(ui, ::received)
        val root = FrameLayout(this)
        canvas = SceneView(this).apply {
            videoFallback = { description.text = "设备当前无法播放短片，改为显示静态封面。" }
        }
        root.addView(canvas,ui.spec(-1,-1))
        editor = FrameLayout(this).apply { clipChildren = false }
        root.addView(editor,ui.spec(-1,-1))
        frame = PhotoFrame(ui, { canvas.present(it, delayed = false) }, { item ->
            if (frameOnly) {
                finish()
                return@PhotoFrame
            }
            editor.visibility = View.VISIBLE
            val restored = scenes.firstOrNull { it.key == item.key } ?: scenes.first()
            preview(restored)
            strip.focus(restored.key)
        })
        root.addView(frame,ui.spec(-1,-1))
        setContentView(root)
        managing = savedInstanceState?.getBoolean("managing") ?: false
        buildEditor()
        scene = scenes.firstOrNull { it.key == (savedInstanceState?.getString("preview") ?: selected) } ?: scenes.first()
        if (frameOnly) {
            editor.visibility = View.GONE
            frame.open(scene)
        } else {
            preview(scene)
            strip.post { strip.focus(scene.key) }
        }
    }

    private fun buildEditor() = with(ui) {
        veil = View(this@GalleryActivity)
        editor.addView(veil,spec(-1,-1))
        updateVeil()
        val stack = rail().apply {
            clipToPadding = false
            setPadding(0,dp(if(compact) 15 else 23),0,dp(if(compact) 10 else 17))
        }
        editor.addView(stack,spec(-1,-1))
        val top = rail(true).apply { setPadding(dp(inset),0,dp(inset),0) }
        back = button("",R.drawable.ic_art_back,true) { if (managing) setManager(false) else finish() }.apply {
            contentDescription = "返回"
        }
        top.addView(back,line(dp(height),dp(height)))
        headingLabel = txt("", if(compact) 17 else 21, true)
        top.addView(headingLabel,
            line(0,-2,1f).apply { leftMargin=dp(14) })
        manage = button("管理相册",R.drawable.ic_art_album) { setManager(!managing) }
        top.addView(manage,line(-2,dp(height)))
        stack.addView(top,line(-1,dp(height)))
        val heading = rail().apply {
            gravity = Gravity.BOTTOM
            setPadding(dp(inset),0,dp(inset),dp(if(compact) 14 else 28))
        }
        type = txt("", if (compact) 11 else 13,true,muted)
        hero = txt("", if(compact) 27 else 41,true).apply {
            typeface = Typeface.create("sans-serif", Typeface.BOLD)
            letterSpacing = -.025f
        }
        description = txt("",if(compact) 12 else 15,color = muted,lines = 2)
        heading.addView(type,line(-1,-2))
        heading.addView(hero,line(-1,-2).apply { topMargin=dp(5) })
        heading.addView(description,line(-1,-2).apply { topMargin=dp(if(compact) 5 else 9) })
        stack.addView(heading,line(-1,0,1f))

        strip = GalleryStrip(ui, scope, ::preview, ::choose)
        stack.addView(strip,line(-1,-2))
        val actions = rail(true).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(inset),0,dp(inset),0)
        }
        upload = button("手机上传",R.drawable.ic_art_mobile) {
            if (canReceive()) transfer.open()
        }
        val local = button("本地文件",R.drawable.ic_art_folder) {
            if (canReceive()) try {
                filePicker.launch(arrayOf("image/*","video/mp4"))
            } catch (_: Exception) {
                try {
                    contentPicker.launch(Intent(Intent.ACTION_GET_CONTENT).apply {
                        type = "*/*"
                        addCategory(Intent.CATEGORY_OPENABLE)
                        putExtra(Intent.EXTRA_MIME_TYPES,arrayOf("image/*","video/mp4"))
                    })
                }
                catch (_: Exception) {
                    AlertDialog.Builder(this@GalleryActivity,R.style.Theme_FreeTV_Dialog)
                        .setTitle("此电视没有文件选择器")
                        .setMessage("可用手机扫码上传。若要从 U 盘导入，请在电视上使用支持系统文件选择的文件管理器。")
                        .setPositiveButton("手机上传") { _,_ -> transfer.open() }
                        .setNegativeButton("返回",null)
                        .showOnTv()
                }
            }
        }
        val view = button("全屏欣赏",R.drawable.ic_art_expand) { fullScreen() }
        val settings = button("显示设置",R.drawable.ic_option_tune) { openOptions() }
        val target = if (channel == null) button("分别设置", if (compact) 0 else R.drawable.ic_art_wallpaper) {
            chooseTarget()
        } else null
        listOfNotNull(upload,local,view,settings,target).forEachIndexed { i, v ->
            actions.addView(v,line(-2,dp(height)).apply { if (i != 0) leftMargin=dp(if (compact) 8 else 12) })
        }
        commonButtons = actions
        stack.addView(actions,line(-1,-2).apply { topMargin=dp(if(compact) 4 else 9) })
        usePhoto = button(if (channel == null) "设为壁纸" else "设为封面",R.drawable.ic_art_tick) {
            choose(scene)
        }
        val tools = rail(true).apply {
            setPadding(dp(inset),0,dp(inset),0)
            val options = listOf(
                usePhoto,
                button("全屏欣赏",R.drawable.ic_art_expand) { fullScreen() },
                button("重命名",R.drawable.ic_art_edit) { rename(scene) },
                button("从相册删除",R.drawable.ic_art_trash) { remove(scene) }
            )
            options.forEachIndexed { i,v ->
                addView(v,line(-2,dp(ui.height)).apply { if (i != 0) leftMargin=dp(if (compact) 8 else 12) })
            }
        }
        managementButtons = tools
        stack.addView(tools,line(-1,-2).apply { topMargin=dp(if(compact) 4 else 9) })
        status = txt("",if(compact) 10 else 12,color=muted)
        status.setPadding(dp(inset),0,dp(inset),0)
        stack.addView(status,line(-1,dp(if(compact) 19 else 28)).apply { topMargin=dp(if(compact) 2 else 7) })
        reload()
    }

    private fun updateVeil() {
        val extra = listOf(0x18000000,0x36000000,0x62000000)[album.shade]
        veil.background = android.graphics.drawable.LayerDrawable(arrayOf(
            GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,intArrayOf(0x7205070a,0x0005070a)),
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                intArrayOf(0x93030609.toInt(),extra,0x7a030609,0xe3050609.toInt(),0xff07080b.toInt()))))
    }

    private fun reload() {
        if (album.count == 0) managing = false
        scenes = album.scenes(channel != null).filter { !managing || it.personal }
        headingLabel.text = when {
            managing -> "我的相册"
            channel == null -> "外观与壁纸"
            else -> "设置频道封面"
        }
        commonButtons.visibility = if (managing) View.GONE else View.VISIBLE
        managementButtons.visibility = if (managing) View.VISIBLE else View.GONE
        manage.text = if (managing) "返回壁纸库" else getString(R.string.manage_album, album.count, ArtPolicy.MAX_COUNT)
        strip.rebuild(scenes,selected,manage.id,if (managing) usePhoto.id else upload.id)
    }

    private fun preview(item: Scene) {
        val changed = scene.key != item.key
        scene = item
        val index = scenes.indexOfFirst { it.key == item.key }
        val note = when {
            item.key == Scene.AUTO -> if (channel == null) "自动" else "频道默认"
            item.key == Scene.SOLID -> "纯色"
            item.picture != null -> item.picture.type.title + "    ·    " + item.picture.width + " × " + item.picture.height
            item.animated -> "内置动图"
            else -> "内置风景"
        }
        val active = when {
            channel != null -> if (selected == item.key) "正在使用" else null
            album.wall == item.key && album.welcome == item.key -> "正在使用"
            album.wall == item.key -> "频道页在用"
            album.welcome == item.key -> "欢迎页在用"
            else -> null
        }
        type.text = listOfNotNull(note, active,
            (index + 1).toString().padStart(2,'0') + " / " + scenes.size.toString().padStart(2,'0')).joinToString("    ·    ")
        hero.text = item.name
        description.text = when {
            managing -> "已使用 ${album.count} / ${ArtPolicy.MAX_COUNT} 项　·　${(album.bytes + 1048575)/1048576} / 72 MB　·　仅保存在此电视上"
            channel != null && item.key == Scene.AUTO -> "恢复「$title」原有的预览图或台标。"
            channel != null -> "应用后将替换「$title」的封面。动图和短片使用静态封面。"
            item.key == Scene.AUTO -> "未导入时显示海岸，选台时背景跟随频道预览。"
            item.key == Scene.SOLID -> "隐藏背景图片，只保留频道和节目信息。"
            item.picture?.type == PictureType.MP4 && ArtDecoder.canPlay(item) ->
                "静音循环。视频壁纸启用时会暂停频道预览抓帧，进入播放页后释放资源。"
            item.animated && album.reduceMotion -> "已开启「减少动态」，此处显示静态画面。"
            item.animated && !ArtDecoder.canPlay(item) -> "为节省设备内存，此处显示静态封面。较小的 GIF 可正常播放。"
            item.animated -> "首页循环播放。进入播放器或离开首页时自动暂停。"
            item.personal -> "保存在此电视上，可作为首页壁纸或单个频道的封面。"
            else -> "固定用于欢迎页和频道页，切换频道时保持不变。"
        }
        status.text = when {
            importing -> "正在检查文件…"
            managing -> "左右选择    ·    按确认键应用    ·    向下管理当前项目"
            channel == null -> "左右预览    ·    按确认键同时应用到欢迎页和频道页    ·    向下选择更多操作"
            else -> "左右预览    ·    按确认键替换频道封面    ·    向下选择更多操作"
        }
        val channelKey = channel
        if (item.key == Scene.AUTO && channelKey != null) {
            val sample = io.opentv.live.ui.ChannelAdapter.samplePosters[channelKey]
            if (sample != null) {
                val bitmap = (androidx.appcompat.content.res.AppCompatResources.getDrawable(this, sample)
                    as? android.graphics.drawable.BitmapDrawable)?.bitmap
                canvas.previewImage(bitmap)
            } else {
                canvas.previewImage(null)
                io.opentv.live.ui.PreviewStore.load(channelKey) { bitmap ->
                    if (!isFinishing && !isDestroyed && !frame.visible && scene.key == Scene.AUTO)
                        canvas.previewImage(bitmap)
                }
            }
            return
        }
        val actual = if (item.key == Scene.AUTO) Scene.stock.first() else item
        canvas.present(actual, allowAnimation = channel == null, delayed = changed) { ok ->
            if (!ok) status.text = "无法显示这张图，请重新选择。"
            else if (channel == null && item.animated && item.picture?.type != PictureType.MP4 && ArtDecoder.canPlay(item) && canvas.drawable !is android.graphics.drawable.Animatable)
                description.text = "此设备未能播放动图，已显示静态画面。"
        }
    }

    private fun choose(item: Scene) {
        if (importing) return
        album.applyTo(channel, item.key)
        strip.mark(selected)
        preview(item)
        status.text = if (channel != null) "已为「$title」设置封面。按返回键查看频道。" else
            "已应用「${item.name}」。按返回键查看首页。"
    }

    private fun chooseTarget() {
        val item = scene
        val choices = arrayOf("欢迎页和频道页", "只改欢迎页", "只改频道页")
        AlertDialog.Builder(this,R.style.Theme_FreeTV_Dialog)
            .setTitle("将「${item.name}」用在…")
            .setItems(choices) { _, index ->
                album.setBackground(item.key, Album.Target.values()[index])
                strip.mark(selected)
                preview(item)
                strip.focus(item.key)
                status.text = getString(R.string.wall_applied, choices[index])
            }.setNegativeButton("取消", null)
            .showOnTv()
    }

    private fun openOptions() {
        GalleryOptions(ui) {
            updateVeil()
            strip.mark(selected)
            preview(scene)
        }.open()
    }

    private fun fullScreen() {
        if (scene.key == Scene.SOLID || (channel != null && scene.key == Scene.AUTO)) {
            message("请选择照片、动图或短片后再进入全屏欣赏。")
            return
        }
        editor.visibility = View.GONE
        frame.open(scene)
    }

    private fun canReceive(): Boolean {
        if (importing) return false
        if (album.count < ArtPolicy.MAX_COUNT && album.bytes < ArtPolicy.MAX_TOTAL) return true
        message("相册已满，请先在「管理相册」删除一个项目。")
        return false
    }

    private fun acceptFile(uri: Uri) {
        if (importing) return
        if (uri.scheme != "content") { message("文件选择器未授权读取，请尝试手机上传。"); return }
        importing = true
        status.text = "正在检查文件…"
        scope.launch {
            try {
                val photo = withContext(Dispatchers.IO) {
                    val stream = contentResolver.openInputStream(uri) ?: throw java.io.IOException()
                    stream.use { album.prepare(it) }.use { staged ->
                        ensureActive()
                        album.commit(staged)
                    }
                }
                importing = false
                received(photo)
            } catch (e: CancellationException) { throw e }
              catch (e: IllegalArgumentException) {
                val reason = e.message?.takeIf { text -> text.length < 120 && text.any { it in '一'..'龥' } }
                status.text = reason ?: "文件无效，请选择 JPG、PNG、WebP、GIF 或 MP4。"
              } catch (_: OutOfMemoryError) { status.text = "内存不足，请换一个较小的文件。" }
              catch (_: Exception) { status.text = "无法读取该文件，请重新选择或使用「手机上传」。" }
            finally { importing = false }
        }
    }

    private fun received(item: Picture, count: Int = 1) {
        reload()
        val next = album.resolve(item.key)
        preview(next)
        strip.post {
            strip.focus(next.key)
            status.text = if (count == 1) "已存入相册。按确认键应用，或左右选择其他内容。"
                else getString(R.string.batch_saved,count)
        }
    }

    private fun setManager(enabled: Boolean) {
        if (enabled && album.count == 0) {
            message("相册为空。请用「手机上传」或「本地文件」添加图片或短片。")
            return
        }
        managing = enabled
        selectAfterReload(scene.key)
    }

    private fun selectAfterReload(key: String) {
        reload()
        val next = scenes.firstOrNull { it.key == key } ?: scenes.firstOrNull { it.key == selected } ?: scenes.first()
        preview(next)
        strip.post { strip.focus(next.key) }
    }

    private fun rename(item: Scene) {
        val photo = item.picture ?: return
        val input = android.widget.EditText(this).apply {
            isSingleLine = true
            filters = arrayOf(android.text.InputFilter.LengthFilter(36))
            setText(item.name)
            setSelectAllOnFocus(true)
            imeOptions = android.view.inputmethod.EditorInfo.IME_ACTION_DONE
            selectAll()
            hint = "留空使用默认名称"
            setTextColor(context.getColor(R.color.text_primary))
            background = ui.shape(context.getColor(R.color.soft),12)
            val inset = ui.dp(12)
            setPadding(inset,inset,inset,inset)
            textSize = 16f
        }
        val inset = ui.dp(20)
        val wrapper = FrameLayout(this).apply {
            setPadding(inset,ui.dp(12),inset,0)
            addView(input,ui.spec(-1,-2))
        }
        val dialog = AlertDialog.Builder(this,R.style.Theme_FreeTV_Dialog).setTitle("重命名（最多 18 个字）")
            .setView(wrapper).setNegativeButton("取消",null)
            .setPositiveButton("保存") { _,_ ->
                album.rename(photo,input.text.toString())
                selectAfterReload(item.key)
            }.showOnTv()
        input.setOnEditorActionListener { _, action, event ->
            val done = action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE ||
                (event?.keyCode == KeyEvent.KEYCODE_ENTER && event.action == KeyEvent.ACTION_DOWN)
            if (done) dialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick()
            done
        }
        input.requestFocus()
    }

    private fun remove(item: Scene) {
        val picture = item.picture ?: return
        AlertDialog.Builder(this,R.style.Theme_FreeTV_Dialog).setTitle("从电视删除「${item.name}」？")
            .setMessage("使用它的背景和频道封面将恢复默认。手机和外部存储中的原文件会保留。")
            .setNegativeButton("取消",null)
            .setPositiveButton("删除") { _,_ ->
                canvas.clear()
                album.remove(picture)
                selectAfterReload(selected)
                status.text = "已从电视删除，外部原文件保留。"
            }.showOnTv().also { it.getButton(AlertDialog.BUTTON_NEGATIVE).requestFocus() }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (skipRelease != KeyEvent.KEYCODE_UNKNOWN && event.action == KeyEvent.ACTION_UP && event.keyCode == skipRelease) {
            skipRelease = KeyEvent.KEYCODE_UNKNOWN
            return true
        }
        if (frame.visible && frame.handle(event)) {
            if (event.action == KeyEvent.ACTION_DOWN) skipRelease = event.keyCode
            return true
        }
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 && !frame.visible) {
            if (event.keyCode == KeyEvent.KEYCODE_MENU) { openOptions(); return true }
            if (event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY || event.keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) {
                skipRelease = event.keyCode
                fullScreen()
                return true
            }
            if (event.keyCode == KeyEvent.KEYCODE_DPAD_UP && !strip.hasFocus() &&
                !back.hasFocus() && !manage.hasFocus() ||
                event.keyCode == KeyEvent.KEYCODE_DPAD_DOWN && (back.hasFocus() || manage.hasFocus())) {
                strip.focus(scene.key)
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        if (frame.visible) frame.close() else if (managing) setManager(false) else super.onBackPressed()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("preview",scene.key)
        outState.putBoolean("managing",managing)
        super.onSaveInstanceState(outState)
    }

    override fun onResume() {
        super.onResume()
        canvas.setActive(true)
        frame.setActive(true)
    }

    override fun onPause() {
        transfer.close()
        canvas.setActive(false)
        frame.setActive(false)
        super.onPause()
    }

    override fun onDestroy() {
        transfer.close()
        canvas.clear()
        scope.cancel()
        super.onDestroy()
    }
    private fun message(text: String) = Toast.makeText(this,text,Toast.LENGTH_LONG).show()

    companion object {
        fun show(context: Context, channelId: String? = null, name: String? = null, frameOnly: Boolean = false) {
            context.startActivity(Intent(context,GalleryActivity::class.java).apply {
                if (frameOnly) putExtra("frame", true)
                if (channelId != null) putExtra("channel",channelId)
                if (name != null) putExtra("name",name)
            })
        }
    }
}
