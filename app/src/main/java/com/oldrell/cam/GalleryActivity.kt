package com.oldrell.cam

import android.Manifest
import android.content.ContentUris
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.util.LruCache
import android.util.Size
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.max
import kotlin.math.min

/** In-app gallery (roadmap E1) with print back (A10), table mockup (A17) and contact sheets (A7). */
class GalleryActivity : ComponentActivity() {
    private data class Item(val uri: Uri, val video: Boolean, val date: Long)

    private val io = Executors.newFixedThreadPool(2)
    private val thumbs = LruCache<Uri, Bitmap>(120)
    private var items = listOf<Item>()
    private val selected = LinkedHashSet<Uri>()
    private var selecting = false
    private lateinit var grid: GridView
    private lateinit var title: TextView
    private lateinit var selectBtn: TextView
    private lateinit var selectBar: LinearLayout
    private lateinit var allBtn: TextView
    private var galleryTitle = "GALLERY"
    private lateinit var viewer: FrameLayout
    private lateinit var image: ImageView
    private lateinit var video: VideoView
    private var current: Item? = null
    private var currentBmp: Bitmap? = null
    private var showingBack = false
    private val skin by lazy { SKINS[Settings(this).skin % SKINS.size] }

    private val trash = registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (selecting) toggleSelect()
        closeViewer(); load()
    }
    private val askRead = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { load() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val root = FrameLayout(this).apply { background = skin.background() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setPadding(dp(12), dp(8), dp(12), dp(8)) }
        title = label("GALLERY", 16f).apply { layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f) }
        selectBtn = label("SELECT", 12f).apply { setOnClickListener { toggleSelect() } }
        top.addView(title); top.addView(selectBtn)
        // Shown only while selecting: bulk actions on the chosen photos and videos.
        selectBar = LinearLayout(this).apply { gravity = Gravity.CENTER; visibility = View.GONE; setPadding(dp(8), 0, dp(8), dp(4)) }
        allBtn = label("ALL", 12f).apply { setOnClickListener { selectAll() } }
        selectBar.addView(allBtn)
        for ((t, act) in listOf<Pair<String, () -> Unit>>("SHARE" to { shareSelected() }, "DELETE" to { deleteSelected() }, "CONTACT SHEET" to { makeContactSheet() }))
            selectBar.addView(label(t, 12f).apply { setOnClickListener { act() } })
        grid = GridView(this).apply {
            numColumns = 3; horizontalSpacing = dp(3); verticalSpacing = dp(3); stretchMode = GridView.STRETCH_COLUMN_WIDTH
            adapter = Adapter()
            setOnItemClickListener { _, _, pos, _ -> onTap(items[pos]) }
            setOnItemLongClickListener { _, _, pos, _ -> if (!selecting) toggleSelect(); onTap(items[pos]); true }
        }
        col.addView(top); col.addView(selectBar); col.addView(grid, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        root.addView(col)

        viewer = FrameLayout(this).apply { setBackgroundColor(0xF0000000.toInt()); visibility = View.GONE; isClickable = true }
        image = ImageView(this).apply { scaleType = ImageView.ScaleType.FIT_CENTER }
        video = VideoView(this).apply { visibility = View.GONE }
        viewer.addView(image, FrameLayout.LayoutParams(-1, -1).apply { bottomMargin = dp(64) })
        viewer.addView(video, FrameLayout.LayoutParams(-1, -2, Gravity.CENTER))
        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER; setBackgroundColor(0xCC000000.toInt()) }
        for ((t, act) in listOf<Pair<String, () -> Unit>>("SHARE" to { share() }, "FLIP" to { flip() }, "TABLE" to { table() }, "DELETE" to { delete() }, "CLOSE" to { closeViewer() })) {
            actions.addView(label(t, 12f).apply { setTextColor(0xFFF2E8D5.toInt()); setPadding(dp(14), dp(18), dp(14), dp(18)); setOnClickListener { act() }; tag = t })
        }
        viewer.addView(actions, FrameLayout.LayoutParams(-1, dp(64), Gravity.BOTTOM))
        root.addView(viewer, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        root.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars()); v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    viewer.visibility == View.VISIBLE -> closeViewer()
                    selecting -> toggleSelect()
                    else -> finish()
                }
            }
        })
        val perms = arrayOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO)
        // Own photos are always visible; reading permission also shows ones from before a reinstall.
        if (perms.any { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) askRead.launch(perms) else load()
    }

    override fun onDestroy() { io.shutdownNow(); super.onDestroy() }

    private fun load() = io.execute {
        val out = ArrayList<Item>()
        fun query(base: Uri, path: String, isVideo: Boolean) {
            contentResolver.query(base, arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.DATE_ADDED),
                "${MediaStore.MediaColumns.RELATIVE_PATH}=?", arrayOf(path), null)?.use { c ->
                while (c.moveToNext()) out += Item(ContentUris.withAppendedId(base, c.getLong(0)), isVideo, c.getLong(1))
            }
        }
        query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Pictures/OldRell/", false)
        query(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Movies/OldRell/", true)
        val pending = Darkroom(this).pendingCount()
        runOnUiThread {
            items = out.sortedByDescending { it.date }
            galleryTitle = "GALLERY · ${items.size}" + if (pending > 0) "  ·  $pending DEVELOPING" else ""
            selected.retainAll(items.map { it.uri }.toSet())
            updateSelection()
        }
    }

    private fun onTap(it: Item) {
        if (!selecting) return openViewer(it)
        if (!selected.remove(it.uri)) selected += it.uri
        updateSelection()
    }

    private fun toggleSelect() {
        selecting = !selecting
        selected.clear()
        selectBtn.text = if (selecting) "CANCEL" else "SELECT"
        selectBar.visibility = if (selecting) View.VISIBLE else View.GONE
        updateSelection()
    }

    /** Selects everything, or clears the selection when everything is already selected. */
    private fun selectAll() {
        if (selected.size == items.size) selected.clear() else selected.addAll(items.map { it.uri })
        updateSelection()
    }

    private fun updateSelection() {
        title.text = if (selecting) "${selected.size} SELECTED" else galleryTitle
        allBtn.text = if (items.isNotEmpty() && selected.size == items.size) "NONE" else "ALL"
        (grid.adapter as BaseAdapter).notifyDataSetChanged()
    }

    private fun shareSelected() {
        if (selected.isEmpty()) return toast("Select something first")
        val uris = ArrayList(selected)
        val videos = items.filter { it.uri in selected }.map { it.video }.toSet()
        val send = Intent(Intent.ACTION_SEND_MULTIPLE).apply {
            type = when (videos) { setOf(true) -> "video/*"; setOf(false) -> "image/*"; else -> "*/*" }
            putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
            // ClipData carries the read grant for every item to the receiving app.
            clipData = android.content.ClipData.newRawUri(null, uris[0]).also { c -> uris.drop(1).forEach { c.addItem(android.content.ClipData.Item(it)) } }
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Share ${uris.size}"))
    }

    private fun deleteSelected() {
        if (selected.isEmpty()) return toast("Select something first")
        // System trash (recoverable for 30 days); Android asks the user to confirm.
        val req = MediaStore.createTrashRequest(contentResolver, selected.toList(), true)
        trash.launch(IntentSenderRequest.Builder(req.intentSender).build())
    }

    private fun openViewer(it: Item) {
        current = it; showingBack = false
        viewer.visibility = View.VISIBLE
        for (t in listOf("FLIP", "TABLE")) viewer.findViewWithTag<View>(t)?.visibility = if (it.video) View.GONE else View.VISIBLE
        if (it.video) {
            image.visibility = View.GONE; video.visibility = View.VISIBLE
            video.setMediaController(MediaController(this).also { m -> m.setAnchorView(video) })
            video.setVideoURI(it.uri); video.start()
        } else {
            video.visibility = View.GONE; image.visibility = View.VISIBLE
            image.setImageBitmap(null)
            io.execute { val b = decode(it.uri, 2048); runOnUiThread { if (current == it) { currentBmp = b; image.setImageBitmap(b) } } }
        }
    }

    private fun closeViewer() {
        video.stopPlayback()
        viewer.visibility = View.GONE
        current = null; currentBmp = null
    }

    private fun share() {
        val it = current ?: return
        startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
            type = if (it.video) "video/mp4" else "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, it.uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }, "Share"))
    }

    private fun flip() {
        val it = current ?: return
        val b = currentBmp ?: return
        if (it.video) return
        showingBack = !showingBack
        image.setImageBitmap(if (showingBack) Prints.printBack(b.width, b.height, Date(it.date * 1000), it.uri.hashCode().toLong()) else b)
    }

    private fun table() {
        val it = current ?: return
        if (it.video) return
        toast("Placing it on the table…")
        io.execute {
            val src = decode(it.uri, 1800) ?: return@execute
            val out = Prints.tableMockup(src, it.uri.hashCode().toLong())
            val saved = Darkroom(this).publish(out, Darkroom(this).newName("_TABLE"), "Pictures/OldRell")
            runOnUiThread { image.setImageBitmap(out); toast(if (saved != null) "Saved table shot" else "Couldn't save"); load() }
        }
    }

    private fun delete() {
        val it = current ?: return
        // System trash (recoverable for 30 days); Android asks the user to confirm.
        val req = MediaStore.createTrashRequest(contentResolver, listOf(it.uri), true)
        trash.launch(IntentSenderRequest.Builder(req.intentSender).build())
    }

    private fun makeContactSheet() {
        val uris = items.filter { it.uri in selected && !it.video }.map { it.uri }
        if (uris.size !in 2..12) return toast("A contact sheet takes 2 to 12 photos (videos are skipped)")
        toast("Printing contact sheet…")
        io.execute {
            val shots = uris.mapNotNull { decode(it, 700) }
            val sheet = Prints.contactSheet(shots, "OLDRELL 400")
            shots.forEach { it.recycle() }
            val saved = Darkroom(this).publish(sheet, Darkroom(this).newName("_SHEET"), "Pictures/OldRell")
            sheet.recycle()
            runOnUiThread { toast(if (saved != null) "Contact sheet saved" else "Couldn't save"); toggleSelect(); load() }
        }
    }

    private fun decode(uri: Uri, maxSide: Int): Bitmap? = runCatching {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
            d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val k = min(1f, maxSide.toFloat() / max(info.size.width, info.size.height))
            d.setTargetSize(max(1, (info.size.width * k).toInt()), max(1, (info.size.height * k).toInt()))
        }
    }.getOrNull()

    private inner class Adapter : BaseAdapter() {
        override fun getCount() = items.size
        override fun getItem(p: Int) = items[p]
        override fun getItemId(p: Int) = p.toLong()
        override fun getView(p: Int, convert: View?, parent: ViewGroup): View {
            val cell = (convert as? FrameLayout) ?: FrameLayout(this@GalleryActivity).apply {
                layoutParams = ViewGroup.LayoutParams(-1, grid.width / 3)
                addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, -1))
                addView(label("", 11f).apply { setTextColor(0xFFFFFFFF.toInt()); setShadowLayer(4f, 0f, 0f, 0xFF000000.toInt()) }, FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.END))
            }
            cell.layoutParams.height = grid.width / 3
            val it = items[p]
            val iv = cell.getChildAt(0) as ImageView
            val badge = cell.getChildAt(1) as TextView
            badge.text = when { it.uri in selected -> "✓ ${selected.indexOf(it.uri) + 1} "; it.video -> "▶ "; else -> "" }
            cell.alpha = if (selecting && it.uri !in selected) 0.6f else 1f
            iv.tag = it.uri
            val cached = thumbs.get(it.uri)
            iv.setImageBitmap(cached)
            if (cached == null) io.execute {
                val b = runCatching { contentResolver.loadThumbnail(it.uri, Size(320, 320), null) }.getOrNull() ?: return@execute
                thumbs.put(it.uri, b)
                runOnUiThread { if (iv.tag == it.uri) iv.setImageBitmap(b) }
            }
            return cell
        }
    }

    private fun LinkedHashSet<Uri>.indexOf(u: Uri) = toList().indexOf(u)

    private fun label(t: String, sp: Float) = TextView(this).apply {
        text = t; typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); setTextSize(TypedValue.COMPLEX_UNIT_SP, sp)
        setTextColor(skin.text); setPadding(dp(8), dp(8), dp(8), dp(8))
    }

    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
