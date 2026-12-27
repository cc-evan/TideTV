// Modified by TideTV contributors on 2026-12-27. GPL-3.0. See NOTICE.
package io.opentv.live.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Rect
import android.view.KeyEvent
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import io.opentv.live.App
import io.opentv.live.R
import io.opentv.live.data.Channel
import io.opentv.live.data.DemoCatalog
import kotlinx.coroutines.*

/**
 * 频道卡片适配器，支持网格与列表两种排版。
 */
class ChannelAdapter(
    private val context: Context,
    private val onClick: (Channel) -> Unit,
    private val onLongClick: (Channel) -> Unit
) : RecyclerView.Adapter<ChannelAdapter.Holder>() {

    private var items: List<Channel> = emptyList()
    private val compact = Ui.compact(context)
    var cinematic = false
        set(value) {
            if (field == value) return
            field = value
            if (grid) notifyItemRangeChanged(0, itemCount, PROGRAM)
        }
    var onHighlight: ((Channel) -> Unit)? = null
    var onPicture: ((Channel, android.graphics.Bitmap) -> Unit)? = null
    private var grid: Boolean = true
    private var favorites: Set<String> = emptySet()
    private val epg = App.get().epg
    private val album = App.get().album
    private val posters = MainScope()

    private fun loadCover(v: View, key: String, ready: (android.graphics.Bitmap) -> Unit) {
        val request = Any()
        v.tag = request
        album.cached(key)?.let { ready(it); return }
        posters.launch {
            val image = withContext(Dispatchers.IO) { runCatching { album.poster(key) }.getOrNull() }
            if (image != null && v.tag === request) ready(image)
        }
    }

    override fun onViewRecycled(holder: Holder) {
        holder.root.tag = null
        super.onViewRecycled(holder)
    }

    override fun onDetachedFromRecyclerView(recyclerView: RecyclerView) {
        posters.coroutineContext.cancelChildren()
        super.onDetachedFromRecyclerView(recyclerView)
    }
    private val inflater = LayoutInflater.from(context)
    /** 网格模式下 thumb 固定高度（dp 换算后的像素值），由外部在 applyLayout 时计算 */
    private var gridThumbHeight = 0
    var cardWidth = ViewGroup.LayoutParams.MATCH_PARENT
        set(value) {
            if (field == value) return
            field = value
            if (grid) notifyItemRangeChanged(0,itemCount,HEIGHT)
        }

    class Holder(val root: View) : RecyclerView.ViewHolder(root) {
        var handledHold = false
    }

    /** 网格尺寸变化时更新 thumb 高度，避免每个卡片绑定后 post 改高度导致重排 */
    fun setGridThumbHeight(px: Int) {
        if (gridThumbHeight == px) return
        gridThumbHeight = px
        if (grid) notifyItemRangeChanged(0, itemCount, HEIGHT)
    }

    @SuppressLint("NotifyDataSetChanged")
    fun submit(list: List<Channel>, grid: Boolean, favorites: Set<String>) {
        val oldItems = items
        val oldFavorites = this.favorites
        this.items = list
        this.favorites = favorites
        // 网格/列表切换会改变条目类型，只能整体重建
        if (this.grid != grid) {
            this.grid = grid
            notifyDataSetChanged()
            return
        }
        if (oldItems == list && oldFavorites == favorites) return
        // 切换大分类时 DiffUtil 的最坏开销为平方级；整表替换由上层按 ID 恢复焦点。
        if (oldItems !== list && oldItems.size + list.size > 1500) {
            notifyDataSetChanged()
            return
        }
        // 差量刷新：切换分类、收藏或设置时只更新变化的卡片，避免整墙重绘和焦点丢失
        val diff = DiffUtil.calculateDiff(object : DiffUtil.Callback() {
            override fun getOldListSize(): Int = oldItems.size

            override fun getNewListSize(): Int = list.size

            override fun areItemsTheSame(oldPos: Int, newPos: Int): Boolean =
                oldItems[oldPos].id == list[newPos].id

            override fun areContentsTheSame(oldPos: Int, newPos: Int): Boolean {
                val new = list[newPos]
                return oldItems[oldPos] == new &&
                    oldFavorites.contains(new.id) == favorites.contains(new.id)
            }
        }, false)
        diff.dispatchUpdatesTo(this)
    }

    fun itemAt(position: Int): Channel? = items.getOrNull(position)

    /** 预览图抓好后刷新对应卡片 */
    fun notifyChannel(id: String) {
        val index = items.indexOfFirst { it.id == id }
        if (index >= 0) notifyItemChanged(index)
    }

    override fun getItemCount(): Int = items.size

    override fun getItemViewType(position: Int): Int = if (grid) TYPE_GRID else TYPE_ROW

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val layout = if (viewType == TYPE_GRID) R.layout.item_channel_grid else R.layout.item_channel_row
        val holder = Holder(inflater.inflate(layout, parent, false))
        // 一些遥控器在系统长按计时结束前就发送 FLAG_LONG_PRESS，再立即抬键。
        // 保留 View 自身的长按计时以兼容普通遥控器、触控和无障碍服务。
        holder.root.setOnKeyListener { view, key, event ->
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) holder.handledHold = false
            if (event.action == KeyEvent.ACTION_DOWN && event.isLongPress && view.isPressed &&
                (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER ||
                    key == KeyEvent.KEYCODE_NUMPAD_ENTER)) {
                view.cancelLongPress()
                view.isPressed = false
                // 系统的长按计时和遥控器长按标记都到达时，同一按键只弹出一次。
                holder.handledHold || view.performLongClick()
            } else false
        }
        if (viewType == TYPE_GRID) {
            val thumb = holder.root.findViewById<View>(R.id.thumb)
            val radius = Ui.dp(context, Ui.CORNER_DP)
            holder.root.outlineProvider = object : android.view.ViewOutlineProvider() {
                override fun getOutline(view: View, outline: android.graphics.Outline) {
                    outline.setRoundRect(0, 0, view.width, thumb.bottom, radius)
                }
            }
            thumb.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> holder.root.invalidateOutline() }
            thumb.findViewById<ImageView>(R.id.thumbLogo).addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
                if ((v as ImageView).scaleType == ImageView.ScaleType.MATRIX) {
                    itemAt(holder.bindingAdapterPosition)?.let { positionPoster(v, it.id) }
                }
            }
            // 复用刚刚取得的封面，避免重复查找和追加布局请求。
            if (gridThumbHeight > 0) thumb.layoutParams.height = gridThumbHeight
        } else {
            Ui.clipRound(holder.root.findViewById(R.id.rowPreview), context, 8f)
        }
        return holder
    }

    override fun onBindViewHolder(holder: Holder, position: Int, payloads: MutableList<Any>) {
        if (payloads.isEmpty() || payloads.any { it != PROGRAM && it != HEIGHT }) {
            onBindViewHolder(holder, position)
            return
        }
        if (grid && HEIGHT in payloads) fitThumbnail(holder.root)
        if (PROGRAM in payloads) bindProgram(holder.root, items[position])
    }

    private fun fitThumbnail(root: View) {
        if (root.layoutParams.width != cardWidth) root.layoutParams = root.layoutParams.apply { width = cardWidth }
        val thumb = root.findViewById<View>(R.id.thumb)
        if (gridThumbHeight > 0 && thumb.layoutParams.height != gridThumbHeight)
            thumb.layoutParams = thumb.layoutParams.apply { height = gridThumbHeight }
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val c = items[position]
        if (grid) {
            fitThumbnail(holder.root)
            bindGrid(holder.root, c)
        } else {
            bindRow(holder.root, c)
        }

        bindProgram(holder.root, c)
        holder.root.setOnClickListener { onClick(c) }
        holder.root.setOnLongClickListener {
            holder.handledHold = true
            onLongClick(c)
            true
        }
        Ui.focusScale(holder.root, if (grid) 1.052f else 1.016f) { onHighlight?.invoke(c) }
        if (holder.root.hasFocus()) onHighlight?.invoke(c)
    }

    private fun positionPoster(view: ImageView, channelId: String) {
        val image = view.drawable ?: return
        if (view.width <= 0 || view.height <= 0 || image.intrinsicWidth <= 0 || image.intrinsicHeight <= 0) return
        val scale = maxOf(view.width.toFloat() / image.intrinsicWidth, view.height.toFloat() / image.intrinsicHeight)
        view.imageMatrix = android.graphics.Matrix().apply {
            setScale(scale, scale)
            postTranslate((view.width - image.intrinsicWidth * scale) * .5f,
                ChannelGeometry.posterTop(channelId, view.height, image.intrinsicHeight * scale))
        }
    }

    private fun bindGrid(v: View, c: Channel) {
        val faved = favorites.contains(c.id)
        val shortName = Ui.shortName(c.name)
        v.findViewById<TextView>(R.id.name).text = Ui.displayName(c.name)
        v.findViewById<TextView>(R.id.logo).apply {
            text = c.number.toString().padStart(3, '0')
            visibility = if (album.numbers) View.VISIBLE else View.GONE
        }
        v.findViewById<View>(R.id.thumb).apply {
            background = Ui.thumbBackground(context, c.name)
            Ui.clipRound(this, context)
        }
        v.findViewById<TextView>(R.id.fav).visibility = if (faved) View.VISIBLE else View.GONE

        // 小窗口优先显示抓到的实时画面预览，其次是播放源台标，最后回落到首字色块
        val letter = v.findViewById<TextView>(R.id.thumbLetter)
        val thumbLogo = v.findViewById<ImageView>(R.id.thumbLogo)
        letter.text = shortName
        val request = Any()
        v.tag = request
        thumbLogo.tag = null
        thumbLogo.setImageDrawable(null)
        thumbLogo.visibility = View.GONE
        letter.visibility = View.VISIBLE
        val poster = if (DemoCatalog.isSample(c)) samplePosters[c.id] else null
        val custom = album.artwork(c.id)
        if (custom != null) {
            thumbLogo.setPadding(0,0,0,0)
            thumbLogo.scaleType = ImageView.ScaleType.CENTER_CROP
            loadCover(v, custom) { image ->
                thumbLogo.setImageBitmap(image)
                thumbLogo.visibility = View.VISIBLE
                letter.visibility = View.INVISIBLE
                onPicture?.invoke(c, image)
            }
        } else if (poster != null) {
            thumbLogo.setPadding(0, 0, 0, 0)
            thumbLogo.scaleType = ImageView.ScaleType.MATRIX
            thumbLogo.setImageResource(poster)
            positionPoster(thumbLogo, c.id)
            thumbLogo.visibility = View.VISIBLE
            letter.visibility = View.INVISIBLE
        } else PreviewStore.load(c.id) { preview ->
            if (v.tag !== request) return@load
            if (preview != null) {
                thumbLogo.setPadding(0, 0, 0, 0)
                thumbLogo.scaleType = ImageView.ScaleType.CENTER_CROP
                thumbLogo.setImageBitmap(preview)
                onPicture?.invoke(c, preview)
                thumbLogo.visibility = View.VISIBLE
                letter.visibility = View.GONE
            } else if (c.logo.isNotBlank()) {
                val pad = Ui.dpi(context, 10f)
                thumbLogo.setPadding(pad, pad, pad, pad)
                thumbLogo.scaleType = ImageView.ScaleType.FIT_CENTER
                LogoLoader.load(context, c.logo, thumbLogo) { ok ->
                    thumbLogo.visibility = if (ok) View.VISIBLE else View.GONE
                    letter.visibility = if (ok) View.INVISIBLE else View.VISIBLE
                }
            }
        }

        val badge = v.findViewById<TextView>(R.id.badge)
        val res = if (c.routeCount > 1) "${c.routeCount} 线路" else Ui.resolutionTag(c.name)
        badge.visibility = if (res.isBlank()) View.GONE else View.VISIBLE
        badge.text = res
    }

    private fun bindRow(v: View, c: Channel) {
        val faved = favorites.contains(c.id)
        v.tag = null
        v.findViewById<TextView>(R.id.name).text = Ui.displayName(c.name)
        v.findViewById<TextView>(R.id.number).text = String.format(java.util.Locale.CHINA, "%03d", c.number)

        val tag = v.findViewById<TextView>(R.id.resTag)
        val res = if (c.routeCount > 1) "${c.routeCount} 线路" else Ui.resolutionTag(c.name)
        tag.visibility = if (res.isBlank()) View.GONE else View.VISIBLE
        tag.text = res

        // 大字模式只读本地封面或内存中的现有帧，避免为列表引入新的解码和网络请求。
        val poster = if (DemoCatalog.isSample(c)) samplePosters[c.id] else null
        val frame = if (poster == null) PreviewStore.peek(c.id) else null
        val preview = v.findViewById<ImageView>(R.id.rowPreview)
        val letter = v.findViewById<TextView>(R.id.logo)
        val hasPicture = poster != null || frame != null
        preview.visibility = if (hasPicture) View.VISIBLE else View.GONE
        letter.visibility = if (hasPicture) View.GONE else View.VISIBLE
        if (poster != null) preview.setImageResource(poster) else preview.setImageBitmap(frame)
        val custom = album.artwork(c.id)
        if (custom != null) {
            preview.setImageDrawable(null)
            preview.visibility = View.GONE
            letter.visibility = View.VISIBLE
            letter.text = Ui.shortName(c.name)
            letter.background = Ui.logoBackground(context, c.name)
            loadCover(v, custom) { image ->
                preview.setImageBitmap(image)
                preview.visibility = View.VISIBLE
                letter.visibility = View.GONE
            }
        } else if (!hasPicture) {
            letter.text = Ui.shortName(c.name)
            letter.background = Ui.logoBackground(context, c.name)
        }
        v.findViewById<TextView>(R.id.fav).visibility = if (faved) View.VISIBLE else View.GONE

    }

    private fun bindProgram(v: View, c: Channel) {
        val epgText = v.findViewById<TextView>(if (grid) R.id.thumbTitle else R.id.epgText)
        val (now, next) = epg.nowNext(c)
        if (grid) {
            // 体验短片的节目在大图旁展示，卡片保留无遮挡的封面。
            epgText.visibility = if (!album.programs || cinematic && (DemoCatalog.isSample(c) || now == null && next == null))
                View.GONE else View.VISIBLE
        } else {
            val upcoming = v.findViewById<TextView>(R.id.epgNext)
            if (!compact && now != null && next != null) {
                upcoming.text = context.getString(R.string.next_program, Ui.hhmm(next.start), next.title)
                upcoming.visibility = View.VISIBLE
            } else upcoming.visibility = View.GONE
        }
        epgText.text = when {
            now != null -> "${Ui.hhmm(now.start)}  ${now.title}"
            next != null -> "接下来 ${Ui.hhmm(next.start)}  ${next.title}"
            epg.hasData -> "暂无节目信息"
            else -> c.groupName
        }
    }

    companion object {
        internal val samplePosters = mapOf(
            "sample_beacon" to R.drawable.sample_beacon, "sample_balloon" to R.drawable.sample_balloon,
            "sample_rail" to R.drawable.sample_rail, "sample_aurora" to R.drawable.sample_aurora,
            "sample_wind" to R.drawable.sample_wind, "sample_orbit" to R.drawable.sample_orbit
        )
        const val PROGRAM = "program"
        private const val HEIGHT = "height"
        private const val TYPE_GRID = 0
        private const val TYPE_ROW = 1
    }
}

/** 网格间距 */
class GridSpacing(private val spanCount: Int, private val space: Int) : RecyclerView.ItemDecoration() {
    override fun getItemOffsets(
        outRect: Rect,
        view: View,
        parent: RecyclerView,
        state: RecyclerView.State
    ) {
        val position = parent.getChildAdapterPosition(view)
        if (position == RecyclerView.NO_POSITION) return
        if (spanCount == 0) {
            outRect.set(0,space/2,if (position == state.itemCount - 1) 0 else space,space/2)
            return
        }
        val column = position % spanCount
        outRect.left = if (column == 0) 0 else space / 2
        outRect.right = if (column == spanCount - 1) 0 else space / 2
        outRect.top = space / 2
        outRect.bottom = space / 2
    }
}
