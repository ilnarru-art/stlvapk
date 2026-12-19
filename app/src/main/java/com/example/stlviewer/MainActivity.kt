package com.example.stlviewer

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import java.io.IOException
import java.util.Locale

class MainActivity : Activity() {

    private lateinit var glView: StlGLView
    private lateinit var statusView: TextView
    private lateinit var infoView: TextView
    private lateinit var wireButton: Button

    private val palette = arrayOf(
        floatArrayOf(0.35f, 0.62f, 0.95f),
        floatArrayOf(0.95f, 0.55f, 0.25f),
        floatArrayOf(0.40f, 0.80f, 0.50f),
        floatArrayOf(0.85f, 0.85f, 0.88f),
        floatArrayOf(0.90f, 0.35f, 0.45f)
    )
    private var colorIndex = 0
    private var wire = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = FrameLayout(this)
        root.fitsSystemWindows = true
        root.setBackgroundColor(Color.parseColor("#161C2E"))

        glView = StlGLView(this)
        root.addView(glView, match())

        // Центральный текст: подсказка / статус / ошибка
        statusView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(24), dp(24), dp(24))
        }
        root.addView(
            statusView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )

        // Верхняя панель кнопок
        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(4), dp(8), dp(4))
        }
        bar.addView(makeButton("Открыть") { openPicker() })
        wireButton = makeButton("Каркас") { toggleWire() }
        bar.addView(wireButton)
        bar.addView(makeButton("Цвет") { nextColor() })
        bar.addView(makeButton("Куб") { showMesh(demoCube(), "Тестовый куб", null) })
        root.addView(
            bar,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP)
        )

        // Нижняя строка с информацией о модели
        infoView = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 13f
            setBackgroundColor(Color.parseColor("#99000000"))
            setPadding(dp(16), dp(10), dp(16), dp(10))
            visibility = View.GONE
        }
        root.addView(
            infoView,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM)
        )

        setContentView(root)
        statusView.text = "Откройте STL-файл\nкнопкой «Открыть»\n\nСборка ${buildLabel()}"

        handleIntent(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        glView.onResume()
    }

    override fun onPause() {
        glView.onPause()
        super.onPause()
    }

    private fun handleIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { loadUri(it) }
        }
    }

    // ---------- Выбор и загрузка файла ----------

    private fun openPicker() {
        val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }
        @Suppress("DEPRECATION")
        startActivityForResult(i, REQ_OPEN)
    }

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_OPEN && resultCode == RESULT_OK) {
            data?.data?.let { loadUri(it) }
        }
    }

    private fun loadUri(uri: Uri) {
        val name = displayName(uri)
        setStatus("Загрузка: $name…")
        Thread {
            try {
                val bytes = contentResolver.openInputStream(uri)?.use { it.readBytes() }
                    ?: throw IOException("Не удалось открыть файл")
                val mesh = StlParser.parse(bytes)
                runOnUiThread { showMesh(mesh, name, bytes.size) }
            } catch (t: Throwable) {
                runOnUiThread {
                    val msg = if (t is OutOfMemoryError) "Недостаточно памяти для этого файла" else (t.message ?: t.toString())
                    setStatus("Ошибка: $name\n$msg")
                }
            }
        }.start()
    }

    private fun displayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) c.getString(idx)?.let { return it }
                }
            }
        } catch (_: Exception) {
        }
        return uri.lastPathSegment ?: "файл"
    }

    private fun showMesh(mesh: Mesh, name: String, bytes: Int?) {
        glView.queueEvent { glView.renderer.setMesh(mesh) }
        glView.requestRender()
        statusView.visibility = View.GONE

        val dx = mesh.max[0] - mesh.min[0]
        val dy = mesh.max[1] - mesh.min[1]
        val dz = mesh.max[2] - mesh.min[2]
        val size = String.format(Locale.US, "%.1f × %.1f × %.1f", dx, dy, dz)
        val sizeInfo = if (bytes != null) " · ${bytes / 1024} КБ" else ""
        infoView.text = "$name\n${mesh.triangleCount} треуг. · $size$sizeInfo"
        infoView.visibility = View.VISIBLE
    }

    private fun setStatus(text: String) {
        statusView.text = text
        statusView.visibility = View.VISIBLE
    }

    // ---------- Кнопки ----------

    private fun toggleWire() {
        wire = !wire
        glView.renderer.wireframe = wire
        wireButton.alpha = if (wire) 1f else 0.7f
        glView.requestRender()
    }

    private fun nextColor() {
        colorIndex = (colorIndex + 1) % palette.size
        glView.renderer.color = palette[colorIndex]
        glView.requestRender()
    }

    private fun makeButton(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            isAllCaps = false
            textSize = 13f
            minWidth = 0
            minimumWidth = 0
            setPadding(dp(12), 0, dp(12), 0)
            setOnClickListener { onClick() }
        }

    private fun match() =
        FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildLabel(): String {
        return try {
            @Suppress("DEPRECATION")
            val info = packageManager.getPackageInfo(packageName, 0)
            @Suppress("DEPRECATION")
            "${info.versionName} (${info.versionCode})"
        } catch (_: Exception) {
            "?"
        }
    }

    /** Куб из 12 треугольников — чтобы проверить отображение без файла. */
    private fun demoCube(): Mesh {
        val p = arrayOf(
            floatArrayOf(0f, 0f, 0f), floatArrayOf(1f, 0f, 0f), floatArrayOf(1f, 1f, 0f), floatArrayOf(0f, 1f, 0f),
            floatArrayOf(0f, 0f, 1f), floatArrayOf(1f, 0f, 1f), floatArrayOf(1f, 1f, 1f), floatArrayOf(0f, 1f, 1f)
        )
        val faces = arrayOf(
            intArrayOf(0, 2, 1), intArrayOf(0, 3, 2), intArrayOf(4, 5, 6), intArrayOf(4, 6, 7),
            intArrayOf(0, 1, 5), intArrayOf(0, 5, 4), intArrayOf(2, 3, 7), intArrayOf(2, 7, 6),
            intArrayOf(1, 2, 6), intArrayOf(1, 6, 5), intArrayOf(3, 0, 4), intArrayOf(3, 4, 7)
        )
        val pos = FloatArray(faces.size * 9)
        val nor = FloatArray(faces.size * 9)
        for ((i, f) in faces.withIndex()) {
            val a = p[f[0]]; val b = p[f[1]]; val c = p[f[2]]
            for (k in 0..2) {
                pos[i * 9 + k] = a[k]
                pos[i * 9 + 3 + k] = b[k]
                pos[i * 9 + 6 + k] = c[k]
            }
            val ux = b[0] - a[0]; val uy = b[1] - a[1]; val uz = b[2] - a[2]
            val vx = c[0] - a[0]; val vy = c[1] - a[1]; val vz = c[2] - a[2]
            val nx = uy * vz - uz * vy
            val ny = uz * vx - ux * vz
            val nz = ux * vy - uy * vx
            val len = Math.sqrt((nx * nx + ny * ny + nz * nz).toDouble()).toFloat()
            for (v in 0..2) {
                nor[i * 9 + v * 3] = nx / len
                nor[i * 9 + v * 3 + 1] = ny / len
                nor[i * 9 + v * 3 + 2] = nz / len
            }
        }
        return Mesh(pos, nor)
    }

    companion object {
        private const val REQ_OPEN = 1001
    }
}
