package com.tiagoventura.mmpapp

import android.annotation.SuppressLint
import android.app.Activity
import android.app.AlertDialog
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.content.res.ColorStateList
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.webkit.RenderProcessGoneDetail
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** A lista dos computadores e, ao escolher um, a interface web dele em ecrã inteiro. */
class MainActivity : Activity() {
    private lateinit var finder: Finder
    private lateinit var root: FrameLayout
    private lateinit var home: View
    private lateinit var rows: LinearLayout
    private lateinit var status: TextView
    private lateinit var spin: ProgressBar
    private val ui = Handler(Looper.getMainLooper())

    private var pc: Pc? = null
    private var web: WebView? = null
    private var page: LinearLayout? = null
    private var bar: View? = null
    private var lost: View? = null
    private var failed: String? = null
    private var pick: ValueCallback<Array<Uri>>? = null

    private val fg = Color.rgb(0xe8, 0xea, 0xee); private val muted = Color.rgb(0x9a, 0xa1, 0xac)
    private val panel = Color.rgb(0x1b, 0x1e, 0x24); private val line = Color.rgb(0x2c, 0x31, 0x3b)
    private val teal = Color.rgb(0x00, 0xa8, 0x96); private val bg = Color.rgb(0x12, 0x14, 0x18)

    private fun dp(v: Int) = (v * resources.displayMetrics.density + .5f).toInt()

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        finder = Finder(this) { drawList() }
        root = FrameLayout(this).apply { setBackgroundColor(bg) }
        home = buildHome(); root.addView(home, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        setContentView(root)
        if (Build.VERSION.SDK_INT >= 30) {
            window.setDecorFitsSystemWindows(false)
            root.setOnApplyWindowInsetsListener { v, i ->
                val s = i.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(s.left, s.top, s.right, s.bottom); WindowInsets.CONSUMED
            }
        }
        if (Build.VERSION.SDK_INT >= 33) onBackInvokedDispatcher.registerOnBackInvokedCallback(0) { back() }
        drawList()
    }

    override fun onStart() { super.onStart(); if (pc == null) finder.start(); web?.apply { onResume(); resumeTimers() } }
    override fun onStop() { super.onStop(); finder.stop(); if (pick == null) web?.apply { onPause(); pauseTimers() } }
    override fun onDestroy() { closeWeb(); finder.close(); super.onDestroy() }

    @Deprecated("Usado até ao Android 12") @SuppressLint("GestureBackNavigation")
    override fun onBackPressed() = back()

    private fun back() {
        val w = web ?: run { moveTaskToBack(true); return }
        if (lost != null) { showHome(); return }
        // Primeiro fecha o que estiver aberto na página (password, menus, painéis); depois recua (das «Advanced Settings» ou do DMX
        // para a página inicial); e da página inicial volta à lista.
        w.evaluateJavascript("(()=>{const q=s=>document.querySelector(s);if(q('#sheet.on')&&q('#sh_x')){q('#sh_x').click();return 1}" +
            "if(q('#mask.on')&&q('#b_cancel')){q('#b_cancel').click();return 1}let n=0;for(const s of ['#cmenu','#lmenu']){const e=q(s);if(e&&e.style.display==='block'){e.style.display='none';n=1}}return n})()") { r ->
            if (web === w && r != "1") { if (w.canGoBack() && (Uri.parse(w.url ?: "").path ?: "/") != "/") w.goBack() else showHome() }
        }
    }

    // ---- lista

    private fun text(s: CharSequence, size: Float, color: Int = fg, bold: Boolean = false) = TextView(this).apply {
        text = s; setTextSize(TypedValue.COMPLEX_UNIT_SP, size); setTextColor(color); if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }
    private fun box(color: Int, stroke: Int, r: Int) = RippleDrawable(ColorStateList.valueOf(0x33ffffff), GradientDrawable().apply { setColor(color); cornerRadius = dp(r).toFloat(); setStroke(dp(1), stroke) }, null)
    private fun button(s: String, main: Boolean, f: () -> Unit) = Button(this).apply {
        text = s; isAllCaps = false; setTextColor(fg); stateListAnimator = null; background = box(if (main) Color.rgb(0, 0x7d, 0x70) else panel, if (main) Color.rgb(0, 0x7d, 0x70) else line, 8)
        setPadding(dp(16), 0, dp(16), 0); setOnClickListener { f() }
    }

    private fun buildHome(): View {
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(20), dp(20), dp(12)) }
        val head = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        head.addView(ImageView(this).apply { setImageResource(R.drawable.logo) })
        head.addView(text(getString(R.string.app_name), 22f, bold = true), LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f).apply { marginStart = dp(14) })
        col.addView(head)
        col.addView(text(getString(R.string.computers), 15f, fg, true), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(26) })
        val st = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; minimumHeight = dp(24) }
        status = text("", 13f, muted); st.addView(status, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        spin = ProgressBar(this, null, android.R.attr.progressBarStyleSmall).apply { indeterminateTintList = ColorStateList.valueOf(teal) }; st.addView(spin, LinearLayout.LayoutParams(dp(18), dp(18)))
        col.addView(st, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(2) })
        rows = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(ScrollView(this).apply { isFillViewport = true; addView(rows) }, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f).apply { topMargin = dp(12) })
        val foot = LinearLayout(this)
        foot.addView(button(getString(R.string.again), false) { finder.again() }, LinearLayout.LayoutParams(0, dp(48), 1f))
        foot.addView(button(getString(R.string.address), false) { askAddress("") }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginStart = dp(10) })
        col.addView(foot, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(12) })
        return col
    }

    private var drawn = ""
    private fun drawList() {
        val nets = finder.lans.joinToString(", ") { Proto.cidr(it.ip, it.prefix) }
        status.text = if (nets.isEmpty()) getString(R.string.no_lan) else getString(if (finder.sweeping) R.string.searching else R.string.watching, nets)
        spin.visibility = if (finder.sweeping) View.VISIBLE else View.INVISIBLE
        val l = finder.pcs
        val sig = l.joinToString("|") { "${it.id} ${it.title} ${sub(it)}" } + (l.isEmpty() && !finder.sweeping)
        if (sig == drawn) return                 // nada mudou: não mexe na lista debaixo do dedo
        drawn = sig; rows.removeAllViews()
        for (p in l) rows.addView(row(p), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { bottomMargin = dp(10) })
        if (l.isEmpty() && !finder.sweeping && nets.isNotEmpty()) {
            rows.addView(text(getString(R.string.none_title), 17f, bold = true), LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(16) })
            rows.addView(text(getString(R.string.none_help), 15f, muted).apply { setLineSpacing(0f, 1.15f) }, LinearLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT).apply { topMargin = dp(10) })
        }
    }

    private fun sub(p: Pc) = listOfNotNull(
        if (p.host.isNotEmpty() && p.name.isNotEmpty()) "${p.host}.local" else null, p.release.ifEmpty { null },
        if (p.outputs >= 0) resources.getQuantityString(R.plurals.outputs, p.outputs, p.outputs) else null,
        if (p.needsKey) getString(R.string.needs_key) else null).joinToString("  ·  ")

    private fun row(p: Pc): View {
        val r = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; background = box(panel, line, 10); setPadding(dp(16), dp(14), dp(16), dp(14)); isFocusable = true; setOnClickListener { open(p) } }
        val t = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        t.addView(text(p.title, 18f, bold = true)); t.addView(text(p.id, 14f, muted), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(2) })
        if (sub(p).isNotEmpty()) t.addView(text(sub(p), 13f, muted), LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(2) })
        r.addView(t, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f)); r.addView(text("›", 26f, teal))
        return r
    }

    private fun field(hint: String, value: String, type: Int) = EditText(this).apply { this.hint = hint; setText(value); inputType = type; setSingleLine(); setSelection(value.length) }
    private fun ask(title: String, msg: String?, e: EditText, ok: (String) -> Unit) {
        val f = FrameLayout(this).apply { setPadding(dp(20), dp(8), dp(20), 0); addView(e) }
        AlertDialog.Builder(this).setTitle(title).setMessage(msg).setView(f).setNegativeButton(R.string.cancel, null).setPositiveButton(R.string.open) { _, _ -> ok(e.text.toString().trim()) }.create()
            .apply { window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE) }.show()
        e.requestFocus()
    }
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun askAddress(v: String) = ask(getString(R.string.address), null, field(getString(R.string.address_hint), v, InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)) { s ->
        val a = Proto.address(s)
        if (a == null) toast(getString(R.string.address_bad, s))
        else finder.manual(a.first, a.second, a.third) { p -> if (isDestroyed || pc != null) return@manual; if (p == null) toast(getString(R.string.address_bad, "${a.first}:${a.second}")) else open(p) }
    }

    private fun open(p: Pc) {
        if (!p.needsKey) { showWeb(p); return }
        ask(getString(R.string.key_title), getString(R.string.key_text, p.title), field("", "", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)) { k ->
            finder.setKey(p.id, k)
            finder.background { finder.refresh(p); ui.post { if (!isDestroyed && pc == null) { if (p.needsKey) { finder.setKey(p.id, ""); toast(getString(R.string.key_bad)) } else showWeb(p); drawList() } } }
        }
    }

    // ---- interface web

    private fun url(p: Pc) = "http://${p.id}/" + finder.key(p).let { if (it.isEmpty()) "" else "?key=" + Uri.encode(it) }

    @SuppressLint("SetJavaScriptEnabled")
    private fun showWeb(p: Pc) {
        if (pc != null) return
        pc = p; finder.stop()
        // O tráfego da app passa pela rede onde está o computador, mesmo que o Android prefira os dados móveis.
        getSystemService(ConnectivityManager::class.java).bindProcessToNetwork(p.lan?.net)
        val w = WebView(this); web = w
        w.setBackgroundColor(bg)
        w.settings.apply {
            javaScriptEnabled = true; domStorageEnabled = true; mediaPlaybackRequiresUserGesture = false
            useWideViewPort = true; loadWithOverviewMode = true; builtInZoomControls = true; displayZoomControls = false
            allowFileAccess = false; textZoom = 100
        }
        w.webViewClient = object : WebViewClient() {
            private var bad = false
            override fun shouldOverrideUrlLoading(v: WebView, r: WebResourceRequest): Boolean {
                val u = r.url
                if (u.host == p.ip || !r.isForMainFrame) return false
                if (u.host in p.ips || u.host == "${p.host}.local") { v.loadUrl(url(p)); return true }   // o mesmo computador por outro nome
                if (u.scheme == "http" || u.scheme == "https") start(Intent(Intent.ACTION_VIEW, u))
                return true
            }
            override fun onPageStarted(v: WebView, u: String, i: android.graphics.Bitmap?) { bad = false }
            override fun onReceivedError(v: WebView, r: WebResourceRequest, e: WebResourceError) { if (r.isForMainFrame) { bad = true; failed = r.url.toString(); showLost(p) } }
            override fun onPageFinished(v: WebView, u: String) { if (!bad) hideLost() }
            override fun onRenderProcessGone(v: WebView, d: RenderProcessGoneDetail): Boolean { if (web === v) showHome(); return true }
        }
        w.webChromeClient = object : WebChromeClient() {
            override fun onShowFileChooser(v: WebView, cb: ValueCallback<Array<Uri>>, f: FileChooserParams): Boolean {
                pick?.onReceiveValue(null); pick = cb
                val i = Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*")
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, f.mode == FileChooserParams.MODE_OPEN_MULTIPLE)
                val m = f.acceptTypes.flatMap { it.split(',') }.map { it.trim() }.filter { it.isNotEmpty() }
                    .map { if (it.contains('/')) it else MimeTypeMap.getSingleton().getMimeTypeFromExtension(it.trimStart('.').lowercase()) }
                // Se houver um tipo que o Android não conhece, mostra todos os ficheiros: o player recusa os que não servem.
                if (m.isNotEmpty() && null !in m) i.putExtra(Intent.EXTRA_MIME_TYPES, m.filterNotNull().distinct().toTypedArray())
                if (!start(i, 1)) { pick = null; return false }
                return true
            }
        }
        val b = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL; setBackgroundColor(panel) }
        fun ic(s: String, d: Int, size: Float, f: () -> Unit) = text(s, size).apply { gravity = Gravity.CENTER; contentDescription = getString(d); background = RippleDrawable(ColorStateList.valueOf(0x33ffffff), null, null); setOnClickListener { f() } }
        b.addView(ic("‹", R.string.back, 28f) { showHome() }, LinearLayout.LayoutParams(dp(52), MATCH_PARENT))
        b.addView(text(p.title, 15f, bold = true).apply { setSingleLine() }, LinearLayout.LayoutParams(0, WRAP_CONTENT, 1f))
        b.addView(ic("⟳", R.string.reload, 20f) { w.reload() }, LinearLayout.LayoutParams(dp(52), MATCH_PARENT))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        col.addView(b, LinearLayout.LayoutParams(MATCH_PARENT, dp(44)))
        col.addView(w, LinearLayout.LayoutParams(MATCH_PARENT, 0, 1f))
        page = col; bar = b; turn(resources.configuration)
        home.visibility = View.GONE; root.addView(col, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT))
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        w.loadUrl(url(p))
    }

    /** Deitado, a altura faz falta à página: fica só o gesto de recuar. */
    private fun turn(c: Configuration) { bar?.visibility = if (c.orientation == Configuration.ORIENTATION_LANDSCAPE && c.screenHeightDp < 600) View.GONE else View.VISIBLE }
    override fun onConfigurationChanged(c: Configuration) { super.onConfigurationChanged(c); turn(c) }

    private fun showLost(p: Pc) {
        if (lost != null) return
        val l = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER; setBackgroundColor(bg); setPadding(dp(28), 0, dp(28), 0); isClickable = true }
        l.addView(text(getString(R.string.offline, p.title), 18f, bold = true).apply { gravity = Gravity.CENTER })
        l.addView(text(getString(R.string.offline_text), 15f, muted).apply { gravity = Gravity.CENTER }, LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT).apply { topMargin = dp(8) })
        l.addView(button(getString(R.string.back), true) { showHome() }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(48)).apply { topMargin = dp(24) })
        lost = l; root.addView(l, FrameLayout.LayoutParams(MATCH_PARENT, MATCH_PARENT)); ui.postDelayed(retry, 2000)
    }
    private val retry = object : Runnable {
        override fun run() {
            val p = pc ?: return; val self = this
            finder.background {
                val ok = finder.answers(p)
                ui.post { if (pc === p && lost != null) { if (ok) web?.loadUrl(failed ?: url(p)); ui.removeCallbacks(self); ui.postDelayed(self, 2500) } }
            }
        }
    }
    private fun hideLost() { ui.removeCallbacks(retry); lost?.let { root.removeView(it) }; lost = null }

    private fun closeWeb() {
        hideLost(); pick?.onReceiveValue(null); pick = null
        page?.let { root.removeView(it) }
        web?.let { (it.parent as? ViewGroup)?.removeView(it); it.resumeTimers(); it.destroy() }
        failed = null; web = null; page = null; bar = null; pc = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun showHome() {
        closeWeb(); getSystemService(ConnectivityManager::class.java).bindProcessToNetwork(null)
        home.visibility = View.VISIBLE; finder.start(); drawList()
    }

    private fun start(i: Intent, code: Int = 0): Boolean = try { if (code > 0) startActivityForResult(i, code) else startActivity(i); true } catch (e: ActivityNotFoundException) { toast(getString(R.string.no_app)); false }

    @Deprecated("Suficiente para um só pedido")
    override fun onActivityResult(code: Int, res: Int, d: Intent?) {
        if (code != 1) return
        val cd = d?.clipData
        val l = when { res != RESULT_OK || d == null -> null; cd != null -> Array(cd.itemCount) { cd.getItemAt(it).uri }; else -> d.data?.let { arrayOf(it) } }
        pick?.onReceiveValue(l); pick = null
    }
}
