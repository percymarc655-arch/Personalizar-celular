package com.iconosatuestilo

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.io.File
import java.text.Normalizer

class MainActivity : AppCompatActivity() {

    private val all = mutableListOf<AppEntry>()
    private val shown = mutableListOf<AppEntry>()
    private val style = Style()
    private lateinit var adapter: AppAdapter
    private lateinit var status: TextView
    private lateinit var btnSkip: Button
    private lateinit var imgDir: File

    private var pickPkg: String? = null
    private val queue = ArrayDeque<AppEntry>()

    private val pinDoneAction = "com.iconosatuestilo.PIN_DONE"
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            pinNext()
        }
    }

    private val pickOne = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val pkg = pickPkg ?: return@registerForActivityResult
        val entry = all.find { it.pkg == pkg } ?: return@registerForActivityResult
        if (uri != null && saveImage(entry, uri)) refreshList()
    }

    private val pickMany = registerForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        importMany(uris)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        imgDir = File(filesDir, "imgs").apply { mkdirs() }
        pickPkg = savedInstanceState?.getString("pickPkg")

        status = findViewById(R.id.status)
        btnSkip = findViewById(R.id.btnSkip)

        adapter = AppAdapter(shown, style,
            onPick = { e -> pickPkg = e.pkg; pickOne.launch("image/*") },
            onClear = { e ->
                File(imgDir, "${e.pkg}.png").delete()
                e.custom = null
                refreshList()
            })
        findViewById<RecyclerView>(R.id.list).apply {
            layoutManager = LinearLayoutManager(this@MainActivity)
            adapter = this@MainActivity.adapter
        }

        findViewById<Button>(R.id.btnImport).setOnClickListener { pickMany.launch(arrayOf("image/*")) }
        findViewById<Button>(R.id.btnCreate).setOnClickListener { startPinning() }
        btnSkip.setOnClickListener { pinNext() }

        findViewById<EditText>(R.id.search).addTextChangedListener(object : TextWatcher {
            override fun afterTextChanged(s: Editable?) = applyFilter(s?.toString().orEmpty())
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
        })

        findViewById<RadioGroup>(R.id.shapeGroup).setOnCheckedChangeListener { _, id ->
            style.shape = when (id) {
                R.id.rbCircle -> Shape.CIRCLE
                R.id.rbRounded -> Shape.ROUNDED
                R.id.rbSquare -> Shape.SQUARE
                else -> Shape.SQUIRCLE
            }
            refreshList()
        }
        findViewById<RadioGroup>(R.id.bgGroup).setOnCheckedChangeListener { _, id ->
            style.bg = when (id) {
                R.id.rbWhite -> Color.WHITE
                R.id.rbBlack -> Color.BLACK
                else -> Color.TRANSPARENT
            }
            refreshList()
        }
        findViewById<RadioGroup>(R.id.fitGroup).setOnCheckedChangeListener { _, id ->
            style.cover = id != R.id.rbContain
            refreshList()
        }
        findViewById<SeekBar>(R.id.seekPad).setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, value: Int, fromUser: Boolean) {
                style.padPercent = value
                refreshList()
            }
            override fun onStartTrackingTouch(sb: SeekBar?) {}
            override fun onStopTrackingTouch(sb: SeekBar?) {}
        })

        ContextCompat.registerReceiver(
            this, receiver, IntentFilter(pinDoneAction), ContextCompat.RECEIVER_NOT_EXPORTED
        )

        loadApps()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("pickPkg", pickPkg)
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(receiver)
    }

    // ---------- Lista de apps ----------

    private fun loadApps() {
        status.text = "Cargando apps…"
        Thread {
            val pm = packageManager
            val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
            val list = pm.queryIntentActivities(launcher, 0)
                .map { it.activityInfo.packageName to it }
                .distinctBy { it.first }
                .filter { it.first != packageName }
                .map { (pkg, ri) ->
                    AppEntry(pkg, ri.loadLabel(pm).toString(), ri.loadIcon(pm)).also {
                        val f = File(imgDir, "$pkg.png")
                        if (f.exists()) it.custom = BitmapFactory.decodeFile(f.path)
                    }
                }
                .sortedBy { it.label.lowercase() }
            runOnUiThread {
                all.clear(); all.addAll(list)
                applyFilter(findViewById<EditText>(R.id.search).text.toString())
                status.text = "${all.size} apps encontradas."
            }
        }.start()
    }

    private fun applyFilter(q: String) {
        shown.clear()
        shown.addAll(if (q.isBlank()) all else all.filter { it.label.contains(q, ignoreCase = true) })
        refreshList()
    }

    private fun refreshList() = adapter.notifyDataSetChanged()

    // ---------- Imágenes ----------

    private fun decode(uri: Uri, max: Int = 768): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= max && bounds.outHeight / (sample * 2) >= max) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        return contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }

    private fun saveImage(e: AppEntry, uri: Uri): Boolean {
        val bmp = decode(uri)
        if (bmp == null) {
            Toast.makeText(this, "No pude leer esa imagen", Toast.LENGTH_SHORT).show()
            return false
        }
        File(imgDir, "${e.pkg}.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        e.custom = bmp
        return true
    }

    private fun displayName(uri: Uri): String {
        contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) return it.getString(0) ?: ""
        }
        return uri.lastPathSegment ?: ""
    }

    private fun norm(s: String): String =
        Normalizer.normalize(s, Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .lowercase()
            .replace(Regex("[^a-z0-9]"), "")

    private fun findMatch(key: String): AppEntry? {
        if (key.isEmpty()) return null
        all.firstOrNull { norm(it.label) == key }?.let { return it }
        if (key.length < 3) return null
        all.firstOrNull { norm(it.pkg).split('.').any { part -> part == key } || norm(it.pkg).contains(key) }?.let { return it }
        all.firstOrNull { norm(it.label).contains(key) }?.let { return it }
        return all.firstOrNull { val l = norm(it.label); l.length >= 3 && key.contains(l) }
    }

    private fun importMany(uris: List<Uri>) {
        if (uris.isEmpty()) return
        var ok = 0
        val missed = mutableListOf<String>()
        for (uri in uris) {
            val name = displayName(uri)
            val key = norm(name.substringBeforeLast('.'))
            val entry = findMatch(key)
            if (entry != null && saveImage(entry, uri)) ok++ else missed.add(name)
        }
        refreshList()
        status.text = buildString {
            append("$ok imágenes asignadas.")
            if (missed.isNotEmpty()) append(" Sin coincidencia: ${missed.joinToString(", ")}. Tócalas en la lista para asignarlas a mano.")
        }
    }

    // ---------- Accesos directos ----------

    private fun startPinning() {
        if (!ShortcutManagerCompat.isRequestPinShortcutSupported(this)) {
            Toast.makeText(this, "Tu launcher no permite crear accesos directos", Toast.LENGTH_LONG).show()
            return
        }
        queue.clear()
        queue.addAll(all.filter { it.custom != null })
        if (queue.isEmpty()) {
            Toast.makeText(this, "Primero asigna al menos una imagen", Toast.LENGTH_SHORT).show()
            return
        }
        pinNext()
    }

    private fun pinNext() {
        val e = queue.removeFirstOrNull()
        if (e == null) {
            btnSkip.visibility = View.GONE
            status.text = "Listo. Revisa tu pantalla de inicio."
            return
        }
        val launch = packageManager.getLaunchIntentForPackage(e.pkg)
        val bmp = e.custom
        if (launch == null || bmp == null) { pinNext(); return }

        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        val icon = IconCompat.createWithBitmap(IconRenderer.render(bmp, 256, style))
        val info = ShortcutInfoCompat.Builder(this, "icon_${e.pkg}_${System.currentTimeMillis()}")
            .setShortLabel(e.label)
            .setIcon(icon)
            .setIntent(launch)
            .build()

        val callback = PendingIntent.getBroadcast(
            this, 0,
            Intent(pinDoneAction).setPackage(packageName),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        status.text = "Confirma «${e.label}» en el aviso del sistema. Faltan ${queue.size} más."
        btnSkip.visibility = if (queue.isEmpty()) View.GONE else View.VISIBLE
        ShortcutManagerCompat.requestPinShortcut(this, info, callback.intentSender)
    }
}
