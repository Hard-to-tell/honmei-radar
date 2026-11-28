package honmei.app

import android.annotation.SuppressLint
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var web: WebView

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as HonmeiApplication
        val server = app.startServer()
        val base = "http://127.0.0.1:${server.listeningPort}"

        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#0C0C0C"))
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            setSupportMultipleWindows(false)
            mediaPlaybackRequiresUserGesture = true
            textZoom = 100
        }
        web.isVerticalScrollBarEnabled = false
        // 口令放在 Cookie 里，只有这个 WebView 能用本地接口
        CookieManager.getInstance().apply {
            setAcceptCookie(true)
            setCookie(base, "${honmei.Server.COOKIE}=${server.token}; Path=/")
            flush()
        }
        web.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView, req: WebResourceRequest): Boolean {
                val u = req.url
                if (u.host == "127.0.0.1") return false
                openExternal(u); return true
            }
        }
        web.addJavascriptInterface(Bridge(), "HonmeiApp")

        // 内容不压到状态栏 / 手势条下面：WebView 自己不认 padding，所以外面包一层
        val root = android.widget.FrameLayout(this)
        root.setBackgroundColor(Color.parseColor("#0C0C0C"))
        root.addView(web, android.widget.FrameLayout.LayoutParams(-1, -1))
        root.setOnApplyWindowInsetsListener { v, insets ->
            if (Build.VERSION.SDK_INT >= 30) {
                val b = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout() or WindowInsets.Type.ime())
                v.setPadding(b.left, b.top, b.right, b.bottom)
            } else {
                @Suppress("DEPRECATION")
                v.setPadding(insets.systemWindowInsetLeft, insets.systemWindowInsetTop, insets.systemWindowInsetRight, insets.systemWindowInsetBottom)
            }
            // 已经留好白了，不再往里传，免得 WebView 再留一遍
            if (Build.VERSION.SDK_INT >= 30) WindowInsets.CONSUMED else @Suppress("DEPRECATION") insets.consumeSystemWindowInsets()
        }
        setContentView(root)
        if (savedInstanceState != null) web.restoreState(savedInstanceState) else web.loadUrl("$base/")
    }

    private fun openExternal(u: Uri) {
        try { startActivity(Intent(Intent.ACTION_VIEW, u)) }
        catch (e: Exception) { Toast.makeText(this, "没有能打开这个链接的应用", Toast.LENGTH_SHORT).show() }
    }

    inner class Bridge {
        @JavascriptInterface fun copy(text: String) {
            runOnUiThread {
                (getSystemService(CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("honmei", text))
            }
        }

        @JavascriptInterface fun share(text: String) {
            runOnUiThread {
                val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
                startActivity(Intent.createChooser(i, "发给…"))
            }
        }

        /** 导入 / 开卷进行中保持亮屏，免得锁屏后被系统挂起。 */
        @JavascriptInterface fun busy(on: Boolean) {
            runOnUiThread {
                if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }

        @JavascriptInterface fun tick() { runOnUiThread { web.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK) } }

        @JavascriptInterface fun open(url: String) { runOnUiThread { openExternal(Uri.parse(url)) } }

        /** 拉起哔咔 App（应用名含 PicACG / 哔咔，装了几个就开版本最新的）。没装返回 false。 */
        @JavascriptInterface fun openPica(): Boolean {
            val pkg = findPica() ?: return false
            val i = packageManager.getLaunchIntentForPackage(pkg) ?: return false
            runOnUiThread { try { startActivity(i) } catch (e: Exception) { Toast.makeText(this@MainActivity, "哔咔打不开", Toast.LENGTH_SHORT).show() } }
            return true
        }
    }

    private fun findPica(): String? {
        val pm = packageManager
        val q = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val hits = pm.queryIntentActivities(q, 0).filter { ri ->
            val label = ri.loadLabel(pm).toString().lowercase()
            val pkg = ri.activityInfo.packageName.lowercase()
            ("picacg" in label || "哔咔" in label || "嗶咔" in label || "picacomic" in pkg) && pkg != packageName
        }.map { it.activityInfo.packageName }.distinct()
        @Suppress("DEPRECATION")
        return hits.maxByOrNull { p -> try { val pi = pm.getPackageInfo(p, 0); if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong() } catch (e: Exception) { 0L } }
    }

    override fun onSaveInstanceState(outState: Bundle) { super.onSaveInstanceState(outState); web.saveState(outState) }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        web.evaluateJavascript("(window.honmeiBack && window.honmeiBack()) ? 1 : 0") { r ->
            if (r != "1") {
                if (web.canGoBack()) web.goBack() else moveTaskToBack(true)
            }
        }
    }

    override fun onResume() { super.onResume(); web.onResume() }
    override fun onPause() { web.onPause(); super.onPause() }
}
