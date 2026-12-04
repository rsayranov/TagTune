package com.example.tagtune2

import android.app.Activity
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Filter
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MultiAutoCompleteTextView
import android.widget.ScrollView
import android.widget.TextView
import com.mpatric.mp3agic.ID3v24Tag
import com.mpatric.mp3agic.Mp3File
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.ArtworkFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max
import kotlin.math.min

object TagEditorDialog {

    const val REQ_COVER = 303

    data class Draft(
        var title: String, var artist: String, var album: String,
        var year: String, var genre: String, var tags: MutableList<String>,
        var coverPath: String?
    )

    @Volatile var _pendingCoverView: ImageView? = null
    @Volatile var _pendingDraft: Draft? = null

    private class TagSuggestAdapter(ctx: Context, private val all: List<String>) :
        ArrayAdapter<String>(ctx, 0, ArrayList()) {
        private fun d(n: Int) = (context.resources.displayMetrics.density * n).toInt()
        override fun getView(position: Int, convertView: View?, parent: ViewGroup): View {
            val tv = (convertView as? TextView) ?: TextView(context)
            tv.text = getItem(position)
            tv.textSize = 14f
            tv.setTextColor(Color.WHITE)
            tv.setSingleLine(true)
            tv.setPadding(d(14), d(9), d(14), d(9))
            tv.background = null
            return tv
        }
        override fun getFilter(): Filter = object : Filter() {
            override fun performFiltering(constraint: CharSequence?): FilterResults {
                val q = constraint?.toString()?.trim()?.removePrefix("#")?.lowercase() ?: ""
                val matched = if (q.isEmpty()) all else all.filter { it.contains(q, true) }
                val top = matched.take(5)
                val r = FilterResults()
                r.values = top
                r.count = top.size
                return r
            }
            override fun publishResults(constraint: CharSequence?, results: FilterResults?) {
                clear()
                @Suppress("UNCHECKED_CAST")
                val list = (results?.values as? List<String>) ?: emptyList()
                addAll(list)
                notifyDataSetChanged()
            }
        }
    }

    fun show(
        ctx: Context,
        track: MainActivity.Track,
        suggestions: List<String>,
        onSave: (Draft) -> Unit
    ) {
        val draft = Draft(
            track.title, track.artist, track.album,
            track.year, track.genre, track.tags.toMutableList(),
            track.coverPath
        )

        val box = LinearLayout(ctx)
        box.orientation = LinearLayout.VERTICAL
        box.setPadding(dp(ctx, 16), dp(ctx, 8), dp(ctx, 16), 0)

        val tagsLabel = TextView(ctx)
        tagsLabel.text = "Хештеги"
        tagsLabel.setTextColor(Color.parseColor("#BBBBCC"))
        tagsLabel.setPadding(0, dp(ctx, 8), 0, dp(ctx, 4))
        box.addView(tagsLabel)

        val tagsFlow = FlowLayout(ctx)
        tagsFlow.centerRows = true
        box.addView(tagsFlow)

        val glassBg = GradientDrawable().apply {
            setColor(Color.argb(235, 22, 18, 28))
            cornerRadius = dp(ctx, 12).toFloat()
            setStroke(dp(ctx, 1), Color.argb(70, 255, 255, 255))
        }

        val tagInput = MultiAutoCompleteTextView(ctx)
        tagInput.hint = "#новый_тег"
        tagInput.setSingleLine(true)
        tagInput.setTextColor(Color.WHITE)
        tagInput.setHintTextColor(Color.GRAY)
        tagInput.threshold = 1
        tagInput.setAdapter(TagSuggestAdapter(ctx, suggestions))
        tagInput.dropDownWidth = ViewGroup.LayoutParams.WRAP_CONTENT
        tagInput.dropDownHeight = ViewGroup.LayoutParams.WRAP_CONTENT
        tagInput.dropDownVerticalOffset = dp(ctx, 6)
        tagInput.dropDownHorizontalOffset = 0
        tagInput.setDropDownBackgroundDrawable(glassBg)
        tagInput.setTokenizer(object : MultiAutoCompleteTextView.Tokenizer {
            override fun findTokenStart(text: CharSequence, cursor: Int): Int {
                var i = cursor
                while (i > 0 && !text[i - 1].isWhitespace() && text[i - 1] != ',') i--
                return i
            }
            override fun findTokenEnd(text: CharSequence, cursor: Int): Int {
                var i = cursor
                while (i < text.length && !text[i].isWhitespace() && text[i] != ',') i++
                return i
            }
            override fun terminateToken(text: CharSequence): CharSequence = "$text "
        })
        tagInput.background = GradientDrawable().apply {
            setColor(Color.parseColor("#1E1E2A"))
            cornerRadius = dp(ctx, 10).toFloat()
        }
        tagInput.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
        box.addView(tagInput)

        val spoilerHead = LinearLayout(ctx)
        spoilerHead.orientation = LinearLayout.HORIZONTAL
        spoilerHead.gravity = Gravity.CENTER_VERTICAL
        spoilerHead.setPadding(0, dp(ctx, 14), 0, dp(ctx, 6))
        val spoilerTitle = TextView(ctx)
        spoilerTitle.text = "ещё"
        spoilerTitle.textSize = 15f
        spoilerTitle.setTextColor(Color.parseColor("#BBBBCC"))
        spoilerHead.addView(spoilerTitle, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        val spoilerChev = IconView(ctx)
        spoilerChev.icon = "chevronDown"
        spoilerChev.setColor(Color.parseColor("#8D81A3"))
        spoilerHead.addView(spoilerChev, LinearLayout.LayoutParams(dp(ctx, 24), dp(ctx, 24)))
        box.addView(spoilerHead)

        val spoilerBody = LinearLayout(ctx)
        spoilerBody.orientation = LinearLayout.VERTICAL
        spoilerBody.visibility = View.GONE
        box.addView(spoilerBody)

        val coverSize = dp(ctx, 288)
        val coverFrame = FrameLayout(ctx)
        val coverView = ImageView(ctx)
        coverView.scaleType = ImageView.ScaleType.CENTER_CROP
        coverView.setBackgroundColor(Color.parseColor("#2A2A3A"))
        coverView.clipToOutline = true
        coverView.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, o: android.graphics.Outline) {
                o.setRoundRect(0, 0, v.width, v.height, dp(ctx, 12).toFloat())
            }
        }
        loadCover(ctx, draft.coverPath, coverView)
        coverFrame.addView(coverView, FrameLayout.LayoutParams(coverSize, coverSize))

        val overlay = LinearLayout(ctx)
        overlay.orientation = LinearLayout.HORIZONTAL
        overlay.gravity = Gravity.CENTER
        overlay.visibility = View.GONE
        val btnReplace = miniBtn(ctx, "Заменить") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            i.addCategory(Intent.CATEGORY_OPENABLE)
            i.type = "image/*"
            (ctx as android.app.Activity).startActivityForResult(i, REQ_COVER)
            _pendingCoverView = coverView
            _pendingDraft = draft
            overlay.visibility = View.GONE
        }
        val btnRemove = miniBtn(ctx, "Удалить") {
            draft.coverPath = null
            coverView.setImageResource(0)
            overlay.visibility = View.GONE
        }
        val ovLp1 = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)
        ovLp1.setMargins(0, 0, dp(ctx, 8), 0)
        overlay.addView(btnReplace, ovLp1)
        overlay.addView(btnRemove, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT))
        coverFrame.addView(overlay, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        coverView.setOnClickListener {
            overlay.visibility = if (overlay.visibility == View.VISIBLE) View.GONE else View.VISIBLE
        }
        val coverWrap = LinearLayout(ctx)
        coverWrap.orientation = LinearLayout.HORIZONTAL
        coverWrap.gravity = Gravity.CENTER_HORIZONTAL
        coverWrap.setPadding(0, dp(ctx, 6), 0, dp(ctx, 10))
        coverWrap.addView(coverFrame, LinearLayout.LayoutParams(coverSize, coverSize))
        spoilerBody.addView(coverWrap)

        val fTitle = field(ctx, "Название", draft.title); spoilerBody.addView(fTitle)
        val fArtist = field(ctx, "Исполнитель", draft.artist); spoilerBody.addView(fArtist)
        val fAlbum = field(ctx, "Альбом", draft.album); spoilerBody.addView(fAlbum)
        val fYear = field(ctx, "Год", draft.year); spoilerBody.addView(fYear)
        val fGenre = field(ctx, "Жанр", draft.genre); spoilerBody.addView(fGenre)

        spoilerHead.setOnClickListener {
            val open = spoilerBody.visibility != View.VISIBLE
            spoilerBody.visibility = if (open) View.VISIBLE else View.GONE
            spoilerChev.rotation = if (open) 180f else 0f
        }

        val scroll = ScrollView(ctx)
        scroll.addView(box, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val dialog = AlertDialog.Builder(ctx, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("${track.artist} - ${track.title}")
            .setView(scroll)
            .setPositiveButton("Сохранить", null)
            .setNegativeButton("Отмена", null)
            .create()
        dialog.window?.setBackgroundDrawable(GradientDrawable().apply {
            setColor(Color.parseColor("#16121C"))
            cornerRadius = dp(ctx, 16).toFloat()
        })
        dialog.window?.setLayout(
            ctx.resources.displayMetrics.widthPixels - dp(ctx, 32),
            WindowManager.LayoutParams.WRAP_CONTENT
        )

        /* матовое стекло ТОЛЬКО в границах поля подсказок: снимаем снимок окна,
           кропаем область под дропдауном, размываем и кладём фоном дропдауна */
        fun applyBlurBg() {
            val decor = dialog.window?.decorView ?: return
            val aw = tagInput.width
            if (aw <= 0 || decor.width <= 0) return
            val loc = IntArray(2); tagInput.getLocationOnScreen(loc)
            val x = loc[0]
            val y = loc[1] + tagInput.height + dp(ctx, 6)
            val w = aw
            val h = dp(ctx, 200)
            val full = Bitmap.createBitmap(decor.width, decor.height, Bitmap.Config.ARGB_8888)
            decor.draw(Canvas(full))
            val cx = x.coerceIn(0, max(0, full.width - 1))
            val cy = y.coerceIn(0, max(0, full.height - 1))
            val cw = min(w, full.width - cx)
            val ch = min(h, full.height - cy)
            if (cw <= 0 || ch <= 0) { full.recycle(); return }
            val crop = Bitmap.createBitmap(full, cx, cy, cw, ch)
            full.recycle()
            val small = Bitmap.createScaledBitmap(crop, max(1, cw / 10), max(1, ch / 10), true)
            crop.recycle()
            val blurred = Bitmap.createScaledBitmap(small, cw, ch, true)
            small.recycle()
            tagInput.setDropDownBackgroundDrawable(BitmapDrawable(ctx.resources, blurred))
        }
        val blurRunnable = Runnable { if (tagInput.isPopupShowing) applyBlurBg() }
        tagInput.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { }
            override fun afterTextChanged(s: android.text.Editable?) {
                tagInput.removeCallbacks(blurRunnable)
                tagInput.postDelayed(blurRunnable, 90)
            }
        })
        tagInput.setOnDismissListener { tagInput.setDropDownBackgroundDrawable(glassBg) }

        fun refreshTags() {
            tagsFlow.removeAllViews()
            if (draft.tags.isEmpty()) {
                val none = TextView(ctx); none.text = "тегов нет"; none.setTextColor(Color.GRAY)
                tagsFlow.addView(none)
                return
            }
            for (g in draft.tags) {
                val chip = TextView(ctx)
                chip.text = "#$g ✕"
                chip.setPadding(dp(ctx, 10), dp(ctx, 8), dp(ctx, 10), dp(ctx, 8))
                chip.background = GradientDrawable().apply {
                    setColor(Color.parseColor("#3A2A5A"))
                    cornerRadius = dp(ctx, 99).toFloat()
                }
                chip.setTextColor(Color.WHITE)
                val lp = ViewGroup.MarginLayoutParams(
                    ViewGroup.MarginLayoutParams.WRAP_CONTENT,
                    ViewGroup.MarginLayoutParams.WRAP_CONTENT
                )
                lp.setMargins(0, 0, dp(ctx, 6), dp(ctx, 6))
                chip.layoutParams = lp
                chip.setOnClickListener {
                    draft.tags = draft.tags.filter { it != g }.toMutableList()
                    refreshTags()
                }
                tagsFlow.addView(chip)
            }
        }

        dialog.setOnShowListener {
            dialog.findViewById<TextView>(android.R.id.title)?.setTextColor(Color.WHITE)

            val saveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            saveBtn.isAllCaps = false
            saveBtn.setTextColor(Color.WHITE)
            saveBtn.background = GradientDrawable().apply {
                setColor(Color.parseColor("#FF4D6D"))
                cornerRadius = dp(ctx, 99).toFloat()
            }
            saveBtn.setPadding(dp(ctx, 24), dp(ctx, 10), dp(ctx, 24), dp(ctx, 10))

            saveBtn.setOnClickListener {
                draft.title = fTitle.text.toString().trim().ifEmpty { track.title }
                draft.artist = fArtist.text.toString().trim().ifEmpty { track.artist }
                draft.album = fAlbum.text.toString().trim().ifEmpty { track.album }
                draft.year = fYear.text.toString().trim()
                draft.genre = fGenre.text.toString().trim()
                val extra = tagInput.text.toString()
                    .split(Regex("[\\s,]+"))
                    .map { it.trim().removePrefix("#").lowercase() }
                    .filter { it.isNotEmpty() }
                draft.tags = (draft.tags + extra).distinct().toMutableList()
                onSave(draft)
                dialog.dismiss()
            }

            tagInput.setOnEditorActionListener { _, _, _ ->
                val add = tagInput.text.toString()
                    .split(Regex("[\\s,]+"))
                    .map { it.trim().removePrefix("#").lowercase() }
                    .filter { it.isNotEmpty() }
                    .distinct()
                if (add.isNotEmpty()) {
                    draft.tags = (draft.tags + add).distinct().toMutableList()
                    tagInput.setText("")
                    refreshTags()
                }
                true
            }

            refreshTags()
        }

        dialog.setOnDismissListener { tagInput.removeCallbacks(blurRunnable) }
        dialog.show()
        tagInput.post { tagInput.dropDownWidth = tagInput.width }
    }

    fun applyCoverFromUri(ctx: Context, uri: Uri) {
        val view = _pendingCoverView ?: return
        val draft = _pendingDraft ?: return
        Thread {
            val tmp = File(ctx.cacheDir, "cover_tmp_" + System.currentTimeMillis() + ".jpg")
            ctx.contentResolver.openInputStream(uri)?.use { ins ->
                FileOutputStream(tmp).use { out -> ins.copyTo(out) }
            }
            draft.coverPath = tmp.absolutePath
            (ctx as android.app.Activity).runOnUiThread {
                loadCover(ctx, tmp.absolutePath, view)
            }
        }.start()
    }

    private fun loadCover(ctx: Context, path: String?, iv: ImageView) {
        if (path == null) { iv.setImageResource(0); return }
        val f = File(path)
        if (!f.exists()) { iv.setImageResource(0); return }
        val opts = BitmapFactory.Options()
        opts.inJustDecodeBounds = true
        BitmapFactory.decodeFile(path, opts)
        var s = 1
        while (opts.outWidth / (s * 2) >= 512) s *= 2
        opts.inJustDecodeBounds = false
        opts.inSampleSize = s
        iv.setImageBitmap(BitmapFactory.decodeFile(path, opts))
    }

    private fun field(ctx: Context, hint: String, value: String): EditText {
        val e = EditText(ctx)
        e.hint = hint
        e.setText(value)
        e.setSingleLine(true)
        e.setTextColor(Color.WHITE)
        e.setHintTextColor(Color.GRAY)
        e.background = GradientDrawable().apply {
            setColor(Color.parseColor("#1E1E2A"))
            cornerRadius = dp(ctx, 10).toFloat()
        }
        e.setPadding(dp(ctx, 12), dp(ctx, 10), dp(ctx, 12), dp(ctx, 10))
        val lp = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        )
        lp.setMargins(0, dp(ctx, 4), 0, dp(ctx, 4))
        e.layoutParams = lp
        return e
    }

    private fun miniBtn(ctx: Context, text: String, click: () -> Unit): Button {
        val b = Button(ctx)
        b.text = text
        b.isAllCaps = false
        b.textSize = 12f
        b.setTextColor(Color.WHITE)
        b.background = GradientDrawable().apply {
            setColor(Color.parseColor("#CC2A2A3A"))
            cornerRadius = dp(ctx, 99).toFloat()
        }
        b.setPadding(dp(ctx, 14), dp(ctx, 6), dp(ctx, 14), dp(ctx, 6))
        b.setOnClickListener { click() }
        return b
    }

    private fun dp(ctx: Context, n: Int) = (ctx.resources.displayMetrics.density * n).toInt()

    fun write(ctx: Context, track: MainActivity.Track, draft: Draft, onDone: (Boolean, String) -> Unit) {
        Thread {
            var ok = false; var msg = "ок"
            try {
                val uri = Uri.parse(track.uri)
                val ext = (uri.lastPathSegment?.substringAfterLast('.', "") ?: "mp3").lowercase()
                val inF = File(ctx.cacheDir, "edit_in." + ext)
                val outF = File(ctx.cacheDir, "edit_out." + ext)
                ctx.contentResolver.openInputStream(uri)!!.use { ins ->
                    FileOutputStream(inF).use { out -> ins.copyTo(out) }
                }

                if (track.format == "MP3") {
                    val mp3 = Mp3File(inF.absolutePath)
                    if (!mp3.hasId3v2Tag()) mp3.id3v2Tag = ID3v24Tag()
                    val tag = mp3.id3v2Tag
                    tag.title = draft.title
                    tag.artist = draft.artist
                    tag.album = draft.album
                    if (draft.year.isNotEmpty()) tag.year = draft.year
                    if (draft.genre.isNotEmpty()) tag.genreDescription = draft.genre
                    val tagsLine = draft.tags.joinToString("\n") { "#$it" }
                    val old = tag.comment ?: ""
                    val nonTag = old.split("\n").map { it.trimEnd() }
                        .filter { it.trim().isNotEmpty() && !it.trim().startsWith("#") }
                    tag.comment = (nonTag + tagsLine).joinToString("\n")
                    draft.coverPath?.let { p ->
                        val bmp = BitmapFactory.decodeFile(p)
                        if (bmp != null) {
                            val baos = ByteArrayOutputStream()
                            bmp.compress(Bitmap.CompressFormat.JPEG, 90, baos)
                            tag.setAlbumImage(baos.toByteArray(), "image/jpeg")
                        }
                    } ?: run {
                        try {
                            tag.setAlbumImage(ByteArray(0), "image/jpeg")
                        } catch (_: Exception) { }
                    }
                    mp3.save(outF.absolutePath)
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { os ->
                        outF.inputStream().use { it.copyTo(os) }
                    }
                } else {
                    val af = AudioFileIO.read(inF)
                    val tag = af.tagOrCreateAndSetDefault
                    tag.setField(FieldKey.TITLE, draft.title)
                    tag.setField(FieldKey.ARTIST, draft.artist)
                    tag.setField(FieldKey.ALBUM, draft.album)
                    if (draft.year.isNotEmpty()) tag.setField(FieldKey.YEAR, draft.year)
                    if (draft.genre.isNotEmpty()) tag.setField(FieldKey.GENRE, draft.genre)
                    val tagsLine = draft.tags.joinToString("\n") { "#$it" }
                    val old = tag.getFirst(FieldKey.COMMENT) ?: ""
                    val nonTag = old.split("\n").map { it.trimEnd() }
                        .filter { it.trim().isNotEmpty() && !it.trim().startsWith("#") }
                    tag.setField(FieldKey.COMMENT, (nonTag + tagsLine).joinToString("\n"))
                    draft.coverPath?.let { p ->
                        val art = ArtworkFactory.createArtworkFromFile(File(p))
                        tag.deleteArtworkField()
                        tag.setField(art)
                    } ?: run {
                        try { tag.deleteArtworkField() } catch (_: Exception) { }
                    }
                    af.commit()
                    ctx.contentResolver.openOutputStream(uri, "wt")!!.use { os ->
                        inF.inputStream().use { it.copyTo(os) }
                    }
                }
                inF.delete(); outF.delete(); ok = true
            } catch (e: Exception) {
                msg = "Не записалось: ${e.javaClass.simpleName}: ${e.message}"
            }
            android.os.Handler(android.os.Looper.getMainLooper()).post { onDone(ok, msg) }
        }.start()
    }
}
