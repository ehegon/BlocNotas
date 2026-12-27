package com.misapps.blocnotas

import android.app.*
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import android.text.*
import android.view.*
import android.widget.*
import java.io.File
import java.text.DateFormat
import java.util.*

class MainActivity : Activity() {
    private lateinit var ed: EditText
    private lateinit var header: TextView
    private lateinit var status: TextView
    private var uri: Uri? = null
    private var dirty = false
    private var ansi = false
    private var ready = false
    private var draft = ""
    private var after: (() -> Unit)? = null
    private val prefs by lazy { getSharedPreferences("p", MODE_PRIVATE) }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun round(c: Int) = GradientDrawable().apply { setColor(getColor(c)); cornerRadius = dp(26).toFloat() }
    private fun text(size: Float) = TextView(this).apply { textSize = size; setTextColor(getColor(R.color.fg)); setPadding(dp(24), dp(4), dp(24), dp(4)) }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        header = text(30f).apply { setPadding(dp(24), dp(32), dp(24), dp(16)); maxLines = 1; ellipsize = TextUtils.TruncateAt.MIDDLE }
        ed = object : EditText(this) {
            override fun onSelectionChanged(a: Int, b: Int) {
                super.onSelectionChanged(a, b)
                if (ready) refresh()
            }
        }.apply {
            background = round(R.color.card); gravity = Gravity.TOP; setTextColor(getColor(R.color.fg))
            setPadding(dp(20), dp(18), dp(20), dp(18))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        status = text(12f)
        val bar = LinearLayout(this).apply { background = round(R.color.card) }
        listOf("Archivo", "Editar", "Ver", "+ Ventana").forEach { name ->
            bar.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                text = name; isAllCaps = false; setTextColor(getColor(R.color.accent))
                setOnClickListener { menu(it, name) }
            }, LinearLayout.LayoutParams(0, dp(56), 1f))
        }
        fun lp(h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(-1, h, weight).apply { setMargins(dp(10), 0, dp(10), dp(4)) }
        root.addView(header, lp(-2)); ed.isVerticalScrollBarEnabled = false
        ed.setPadding(dp(20), dp(18), dp(24), dp(18))
        val thumb = ScrollThumb(this, ed)
        ed.setOnScrollChangeListener { _, _, _, _, _ -> thumb.poke() }
        val frame = FrameLayout(this)
        frame.addView(ed, FrameLayout.LayoutParams(-1, -1))
        frame.addView(thumb, FrameLayout.LayoutParams(dp(22), -1, Gravity.END))
        root.addView(frame, lp(0, 1f)); root.addView(status, lp(-2)); root.addView(bar, lp(-2))
        root.setOnApplyWindowInsetsListener { v, i ->
            val x = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.ime())
            v.setPadding(x.left, x.top, x.right, x.bottom); i
        }
        setContentView(root)

        draft = s?.getString("draft") ?: UUID.randomUUID().toString()
        if (s != null) {
            uri = s.getString("uri")?.let(Uri::parse)
            val f = File(filesDir, draft)
            if (f.exists()) ed.setText(f.readText())
            dirty = s.getBoolean("dirty"); ansi = s.getBoolean("ansi")
        }
        ed.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun onTextChanged(c: CharSequence?, a: Int, b: Int, d: Int) {}
            override fun afterTextChanged(e: Editable?) { dirty = true; refresh() }
        })
        style(); ready = true; refresh()
        if (s == null) intent.data?.let { load(it) }
    }

    override fun onSaveInstanceState(o: Bundle) {
        super.onSaveInstanceState(o)
        File(filesDir, draft).writeText(ed.text.toString())
        o.putString("draft", draft); o.putString("uri", uri?.toString()); o.putBoolean("dirty", dirty); o.putBoolean("ansi", ansi)
    }

    override fun onDestroy() { if (isFinishing) File(filesDir, draft).delete(); super.onDestroy() }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() = confirm { finishAndRemoveTask() }

    private fun name() = uri?.let { u ->
        runCatching { contentResolver.query(u, null, null, null, null)?.use {
            if (it.moveToFirst()) it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) else null
        } }.getOrNull()
    } ?: "Sin título"

    private var shownName = ""
    private var shownUri: Uri? = null
    private fun refresh() {
        if (shownName.isEmpty() || shownUri != uri) { shownName = name(); shownUri = uri }
        header.text = (if (dirty) "• " else "") + shownName
        val before = ed.text.substring(0, ed.selectionStart.coerceAtLeast(0))
        status.text = "Lín. ${before.count { it == '\n' } + 1}, col. ${before.length - before.lastIndexOf('\n')}  ·  ${ed.length()} caracteres  ·  ${if (ansi) "ANSI" else "UTF-8"}"
    }

    private fun style() {
        ed.typeface = face(prefs.getString("fontId", "")!!)
        ed.textSize = prefs.getInt("size", 16).toFloat()
        ed.setHorizontallyScrolling(!prefs.getBoolean("wrap", true))
        status.visibility = if (prefs.getBoolean("status", true)) View.VISIBLE else View.GONE
    }

    private fun menu(v: View, which: String) {
        if (which == "+ Ventana") return newWindow()
        val items: List<Pair<String, () -> Unit>> = when (which) {
            "Archivo" -> listOf(
                "Nuevo" to { confirm { ed.setText(""); uri = null; dirty = false; ansi = false; refresh() } },
                "Nueva ventana" to { newWindow() },
                "Abrir…" to { confirm { open() } },
                "Guardar" to { save() },
                "Guardar como…" to { saveAs() },
                "Compartir" to { startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, ed.text.toString()), null)) },
                "Cerrar ventana" to { confirm { finishAndRemoveTask() } })
            "Editar" -> listOf(
                "Deshacer" to { edit(android.R.id.undo) }, "Rehacer" to { edit(android.R.id.redo) },
                "Cortar" to { edit(android.R.id.cut) }, "Copiar" to { edit(android.R.id.copy) }, "Pegar" to { edit(android.R.id.paste) },
                "Eliminar" to { replaceSelection("") },
                "Buscar…" to { ask("Buscar") { find(it) } },
                "Reemplazar todo…" to { ask("Texto a buscar") { q -> if (q.isNotEmpty()) ask("Reemplazar por") { r -> ed.text.replace(0, ed.length(), ed.text.toString().replace(q, r, true)) } } },
                "Ir a línea…" to { ask("Número de línea") { n -> goTo(n.toIntOrNull() ?: 1) } },
                "Seleccionar todo" to { ed.selectAll() },
                "Hora y fecha" to { replaceSelection(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date())) })
            else -> listOf(
                "Tipo de letra…" to { pickFont() },
                "Importar fuente (.ttf, .otf)…" to { startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 3) },
                "Tamaño de letra…" to {
                    val sizes = arrayOf("10", "12", "14", "16", "18", "20", "24", "28", "32", "40", "48")
                    choose("Tamaño", sizes, sizes.indexOf(prefs.getInt("size", 16).toString())) { set("size", sizes[it].toInt()) }
                },
                "Ajuste de línea: ${onOff("wrap")}" to { toggle("wrap") },
                "Barra de estado: ${onOff("status")}" to { toggle("status") })
        }
        PopupMenu(this, v).apply {
            items.forEachIndexed { i, p -> menu.add(0, i, i, p.first) }
            setOnMenuItemClickListener { items[it.itemId].second(); true }
            show()
        }
    }

    private fun onOff(k: String) = if (prefs.getBoolean(k, true)) "sí" else "no"
    private fun toggle(k: String) { prefs.edit().putBoolean(k, !prefs.getBoolean(k, true)).apply(); style() }
    private fun set(k: String, v: Int) { prefs.edit().putInt(k, v).apply(); style() }
    private fun edit(id: Int) { ed.requestFocus(); ed.onTextContextMenuItem(id) }
    private fun replaceSelection(s: String) {
        val a = ed.selectionStart; val b = ed.selectionEnd
        ed.text.replace(minOf(a, b), maxOf(a, b), s)
    }
    private fun find(q: String) {
        var i = ed.text.indexOf(q, ed.selectionEnd, true)
        if (i < 0) i = ed.text.indexOf(q, 0, true)
        if (i < 0 || q.isEmpty()) toast("No encontrado") else { ed.requestFocus(); ed.setSelection(i, i + q.length) }
    }
    private fun goTo(n: Int) {
        var p = 0
        repeat(n - 1) { val i = ed.text.indexOf('\n', p); if (i >= 0) p = i + 1 }
        ed.requestFocus(); ed.setSelection(p); refresh()
    }

    // Se cargan los archivos directamente para que la fuente del teléfono no sustituya la elegida
    private fun face(id: String): Typeface {
        if (id.isEmpty()) return Typeface.DEFAULT
        val parts = id.split("|")
        return runCatching {
            val b = Typeface.Builder(File(parts[0]))
            if (parts.size > 1) b.setFontVariationSettings(parts[1])
            b.build()
        }.getOrNull() ?: Typeface.DEFAULT
    }

    private fun fontList(): List<Pair<String, String>> {
        val list = mutableListOf("Predeterminada del sistema" to "")
        fun add(label: String, file: String, axes: String = "") {
            if (File(file).exists()) list.add(label to if (axes.isEmpty()) file else "$file|$axes")
        }
        val sys = "/system/fonts/"
        add("Sans (Roboto)", sys + "Roboto-Regular.ttf")
        add("Serif", sys + "NotoSerif-Regular.ttf")
        add("Monoespaciada", sys + "DroidSansMono.ttf")
        add("Ligera", sys + "Roboto-Regular.ttf", "'wght' 300")
        add("Condensada", sys + "Roboto-Regular.ttf", "'wdth' 75")
        add("Cursiva", sys + "DancingScript-Regular.ttf")
        File(filesDir, "fonts").listFiles()?.forEach { add("Importada: " + it.nameWithoutExtension, it.path) }
        android.graphics.fonts.SystemFonts.getAvailableFonts().mapNotNull { it.file }.distinct()
            .filter { f -> val n = f.name
                (!n.startsWith("Noto") || n.startsWith("NotoSerif-")) && listOf("Emoji", "Symbol", "Clock", "Italic").none { it in n } }
            .sortedBy { it.name }
            .forEach { add(it.nameWithoutExtension.removeSuffix("-Regular"), it.path) }
        return list
    }

    private fun pickFont() {
        val list = fontList()
        val adapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_single_choice, list.map { it.first }) {
            override fun getView(i: Int, v: View?, p: ViewGroup): View =
                (super.getView(i, v, p) as TextView).apply { typeface = face(list[i].second) }
        }
        val current = list.indexOfFirst { it.second == prefs.getString("fontId", "") }
        AlertDialog.Builder(this).setTitle("Tipo de letra").setSingleChoiceItems(adapter, current) { d, i ->
            prefs.edit().putString("fontId", list[i].second).apply(); style(); d.dismiss()
        }.show()
    }

    private fun importFont(u: Uri) {
        runCatching {
            val n = contentResolver.query(u, null, null, null, null)!!.use {
                it.moveToFirst(); it.getString(it.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME)) }
            require(n.endsWith(".ttf", true) || n.endsWith(".otf", true))
            val f = File(File(filesDir, "fonts").apply { mkdirs() }, File(n).name)
            contentResolver.openInputStream(u)!!.use { i -> f.outputStream().use { i.copyTo(it) } }
            Typeface.Builder(f).build()!!
            prefs.edit().putString("fontId", f.path).apply(); style()
        }.onFailure { toast("No es una fuente .ttf u .otf válida") }
    }

    private fun choose(t: String, items: Array<String>, sel: Int, ok: (Int) -> Unit) {
        AlertDialog.Builder(this).setTitle(t).setSingleChoiceItems(items, sel) { d, i -> ok(i); d.dismiss() }.show()
    }
    private fun ask(t: String, ok: (String) -> Unit) {
        val input = EditText(this).apply { isSingleLine = true }
        AlertDialog.Builder(this).setTitle(t).setView(input)
            .setPositiveButton("Aceptar") { _, _ -> ok(input.text.toString()) }
            .setNegativeButton("Cancelar", null).show()
    }
    private fun confirm(next: () -> Unit) {
        if (!dirty) return next()
        AlertDialog.Builder(this).setMessage("¿Quieres guardar los cambios?")
            .setPositiveButton("Guardar") { _, _ -> after = next; save() }
            .setNegativeButton("No guardar") { _, _ -> next() }
            .setNeutralButton("Cancelar", null).show()
    }

    private fun newWindow() = startActivity(Intent(this, MainActivity::class.java).addFlags(
        Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NEW_DOCUMENT or
        Intent.FLAG_ACTIVITY_MULTIPLE_TASK or Intent.FLAG_ACTIVITY_LAUNCH_ADJACENT))

    private fun open() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), 1)
    private fun saveAs() = startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
        .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE, if (uri == null) "Sin título.txt" else name()), 2)
    private fun save() { uri?.let { write(it) } ?: saveAs() }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val u = data?.data
        if (res != RESULT_OK || u == null) { after = null; return }
        runCatching { contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION) }
        if (req == 3) return importFont(u)
        if (req == 1) load(u) else write(u)
    }

    private fun load(u: Uri) {
        runCatching {
            val bytes = contentResolver.openInputStream(u)!!.use { it.readNBytesCompat(2_000_001) }
            require(bytes.size <= 2_000_000 && 0.toByte() !in bytes)
            // Muchos subtítulos .srt vienen en ANSI (Windows-1252) y no en UTF-8
            val old = runCatching { Charsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(bytes)) }.isFailure
            ed.setText(String(bytes, if (old) charset("windows-1252") else Charsets.UTF_8))
            ansi = old
            uri = u; dirty = false; refresh()
        }.onFailure { toast("No se pudo abrir (solo texto de hasta 2 MB)") }
    }

    private fun java.io.InputStream.readNBytesCompat(max: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (out.size() < max) { val n = read(buf); if (n < 0) break; out.write(buf, 0, n) }
        return out.toByteArray()
    }

    private fun write(u: Uri) {
        runCatching {
            val t = ed.text.toString()
            if (ansi && !charset("windows-1252").newEncoder().canEncode(t)) ansi = false
            val out = t.toByteArray(if (ansi) charset("windows-1252") else Charsets.UTF_8)
            contentResolver.openOutputStream(u, "wt")!!.use { it.write(out) }
            uri = u; dirty = false; shownName = ""; refresh(); toast("Guardado")
            after?.invoke()
        }.onFailure { toast("No se pudo guardar; usa Guardar como") }
        after = null
    }
}
