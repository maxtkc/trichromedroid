package dev.max.trichrome

import android.app.Activity
import android.content.ContentValues
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import android.view.ViewGroup
import android.widget.Button
import android.widget.CheckBox
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

private val NAMES = arrayOf("Red", "Green", "Blue")

class MainActivity : Activity() {

    private val uris = arrayOfNulls<Uri>(3)
    private val pickButtons = arrayOfNulls<Button>(3)
    private lateinit var alignBox: CheckBox
    private lateinit var status: TextView
    private lateinit var preview: ImageView
    private var result: Bitmap? = null
    private var savedUri: Uri? = null

    override fun onCreate(saved: Bundle?) {
        super.onCreate(saved)
        val pad = (16 * resources.displayMetrics.density).toInt()
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }

        for (i in 0..2) {
            pickButtons[i] = Button(this).apply {
                text = "Pick image for ${NAMES[i]}"
                setOnClickListener { pick(i) }
            }
            col.addView(pickButtons[i])
        }

        alignBox = CheckBox(this).apply {
            text = "Auto-align channels"
            isChecked = true
        }
        col.addView(alignBox)

        col.addView(Button(this).apply {
            text = "Combine"
            setOnClickListener { combine() }
        })

        status = TextView(this)
        col.addView(status)

        preview = ImageView(this).apply {
            adjustViewBounds = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        col.addView(preview)

        col.addView(Button(this).apply {
            text = "Save to gallery"
            setOnClickListener { save(false) }
        })
        col.addView(Button(this).apply {
            text = "Share"
            setOnClickListener { save(true) }
        })

        setContentView(ScrollView(this).apply { addView(col) })
    }

    private fun pick(slot: Int) {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("image/*")
        startActivityForResult(i, slot)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        if (res != RESULT_OK || data?.data == null) return
        uris[req] = data.data
        pickButtons[req]?.text = "${NAMES[req]}: ${data.data?.lastPathSegment}"
    }

    // Loads a bitmap at full resolution, applying its EXIF rotation.
    private fun load(uri: Uri): Bitmap {
        val bmp = contentResolver.openInputStream(uri).use { BitmapFactory.decodeStream(it) }
            ?: throw RuntimeException("cannot decode $uri")
        val orientation = contentResolver.openInputStream(uri).use {
            ExifInterface(it!!).getAttributeInt(
                ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL
            )
        }
        val deg = when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> 90f
            ExifInterface.ORIENTATION_ROTATE_180 -> 180f
            ExifInterface.ORIENTATION_ROTATE_270 -> 270f
            else -> return bmp
        }
        val m = Matrix().apply { postRotate(deg) }
        val out = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        if (out !== bmp) bmp.recycle()
        return out
    }

    // Pulls one colour channel out of a bitmap, one row at a time.
    private fun extract(bmp: Bitmap, shift: Int): Plane {
        val w = bmp.width
        val h = bmp.height
        val d = ByteArray(w * h)
        val row = IntArray(w)
        for (y in 0 until h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            val base = y * w
            for (x in 0 until w) d[base + x] = (row[x] shr shift).toByte()
        }
        return Plane(w, h, d)
    }

    private fun combine() {
        if (uris.any { it == null }) {
            toast("Pick all three images first")
            return
        }
        status.text = "Working..."
        Thread {
            try {
                val planes = Array(3) { i ->
                    val bmp = load(uris[i]!!)
                    val p = extract(bmp, 16 - 8 * i)
                    bmp.recycle()
                    p
                }
                val offs = Array(3) { intArrayOf(0, 0) }
                if (alignBox.isChecked) {
                    offs[0] = Trichrome.align(planes[1], planes[0])
                    offs[2] = Trichrome.align(planes[1], planes[2])
                }
                val bmp = compose(planes, offs)
                runOnUiThread {
                    result?.recycle()
                    result = bmp
                    savedUri = null
                    preview.setImageBitmap(bmp)
                    status.text = "${bmp.width}x${bmp.height}, " +
                        "R offset ${offs[0][0]},${offs[0][1]}  B offset ${offs[2][0]},${offs[2][1]}"
                }
            } catch (e: Throwable) {
                runOnUiThread { status.text = "Failed: $e" }
            }
        }.start()
    }

    private fun compose(planes: Array<Plane>, offs: Array<IntArray>): Bitmap {
        val w = Trichrome.outWidth(planes)
        val h = Trichrome.outHeight(planes)
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val row = IntArray(w)
        for (y in 0 until h) {
            Trichrome.composeRow(planes, offs, y, row)
            bmp.setPixels(row, 0, w, 0, y, w, 1)
        }
        return bmp
    }

    private fun save(share: Boolean) {
        val bmp = result
        if (bmp == null) {
            toast("Nothing to save yet")
            return
        }
        var uri = savedUri
        if (uri == null) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "trichrome_${System.currentTimeMillis()}.png")
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Trichrome")
            }
            uri = contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri == null) {
                toast("Could not create the file")
                return
            }
            contentResolver.openOutputStream(uri).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it!!) }
            savedUri = uri
            toast("Saved to Pictures/Trichrome")
        }
        if (share) {
            val i = Intent(Intent.ACTION_SEND)
                .setType("image/png")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(i, "Share"))
        }
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
}
