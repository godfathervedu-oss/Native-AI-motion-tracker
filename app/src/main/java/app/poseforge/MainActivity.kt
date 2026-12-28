package app.poseforge
import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.*
import android.hardware.camera2.*
import android.media.*
import android.net.Uri
import android.os.*
import android.util.Base64
import android.view.*
import android.webkit.*
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors
import kotlin.math.*

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var web: WebView
    @Volatile private var running = false
    @Volatile private var device = 0 // how the phone is held, degrees
    private var camera: CameraDevice? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var front = false
    private var trim = Triple(0.0, 0.0, 0)
    private var pending: ByteArray? = null
    private lateinit var tilt: OrientationEventListener

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val crash = java.io.File(filesDir, "crash.txt")
        Thread.setDefaultUncaughtExceptionHandler { _, e -> crash.writeText(e.stackTraceToString()); android.os.Process.killProcess(android.os.Process.myPid()) }
        if (crash.exists()) {
            val report = android.widget.TextView(this).apply { text = crash.readText(); setTextIsSelectable(true); setPadding(32, 96, 32, 32) }
            crash.delete()
            setContentView(android.widget.ScrollView(this).apply { addView(report) })
            return
        }
        web = WebView(this)
        web.settings.javaScriptEnabled = true
        web.addJavascriptInterface(Bridge(), "Android")
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? {
                val file = r.url.lastPathSegment ?: return null
                if (r.url.host != "app.local") return null
                val type = if (file.endsWith("js")) "text/javascript" else if (file.endsWith("html")) "text/html" else "model/gltf-binary"
                return try { WebResourceResponse(type, "utf-8", assets.open(file)) }
                // a missing file (the WebView asks for favicon.ico) must not throw here
                catch (e: java.io.IOException) { WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), "".byteInputStream()) }
            }
        }
        web.fitsSystemWindows = true
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean { android.util.Log.i("PoseForge", "JS ${m.message()} @${m.lineNumber()}"); return true }
        }
        setContentView(web)
        web.loadUrl("https://app.local/index.html")
        tilt = object : OrientationEventListener(this) {
            override fun onOrientationChanged(o: Int) { if (o != ORIENTATION_UNKNOWN) device = ((o + 45) / 90 * 90) % 360 }
        }
    }

    override fun onResume() { super.onResume(); if (::tilt.isInitialized) tilt.enable() }
    override fun onPause() { super.onPause(); if (::tilt.isInitialized) tilt.disable(); if (camera != null) stop() }

    private fun js(code: String) = runOnUiThread { web.evaluateJavascript(code, null) }
    private fun done(error: String? = null) = runOnUiThread {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        js("onDone(" + (if (error == null) "null" else org.json.JSONObject.quote(error)) + ")")
    }

    inner class Bridge {
        @JavascriptInterface fun video(from: Double, to: Double, rotate: Int) = runOnUiThread {
            trim = Triple(from, to, rotate)
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE), 1)
        }
        @JavascriptInterface fun live(useFront: Boolean) = runOnUiThread { front = useFront; startLive() }
        @JavascriptInterface fun stop() = runOnUiThread { this@MainActivity.stop() }
        @JavascriptInterface fun save(name: String, data: String) = runOnUiThread {
            pending = Base64.decode(data, Base64.DEFAULT)
            startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, name), 2)
        }
    }

    private fun model(file: String) = PoseLandmarker.createFromOptions(this, PoseLandmarker.PoseLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath(file).build()).setRunningMode(RunningMode.VIDEO).build())

    private fun turn(b: Bitmap, degrees: Int) =
        if (degrees == 0) b else Bitmap.createBitmap(b, 0, 0, b.width, b.height, Matrix().apply { postRotate(degrees.toFloat()) }, true)

    private fun detect(m: PoseLandmarker, b: Bitmap, ms: Long) {
        val r = m.detectForVideo(BitmapImageBuilder(b).build(), ms)
        val w = r.worldLandmarks().firstOrNull()
        val img = r.landmarks().firstOrNull()
        var sample = "null"
        if (w != null && img != null) {
            val world = w.joinToString(",") { "${it.x()},${it.y()},${it.z()},${it.visibility().orElse(0f)}" }
            val view = img.joinToString(",") { "${it.x()},${it.y()}" }
            fun mid(a: Int, c: Int, get: (Int) -> Float) = (get(a) + get(c)) / 2
            val real = hypot(mid(11,12) { w[it].x() } - mid(23,24) { w[it].x() }, mid(11,12) { w[it].y() } - mid(23,24) { w[it].y() })
            val px = hypot((mid(11,12) { img[it].x() } - mid(23,24) { img[it].x() }) * b.width,
                (mid(11,12) { img[it].y() } - mid(23,24) { img[it].y() }) * b.height)
            sample = "{w:[$world],v:[$view],x:${mid(23,24) { img[it].x() } * b.width},y:${mid(23,24) { img[it].y() } * b.height},k:${real / max(px, 1f)}}"
        }
        val jpg = ByteArrayOutputStream().also { b.compress(Bitmap.CompressFormat.JPEG, 70, it) }
        js("onFrame('${Base64.encodeToString(jpg.toByteArray(), Base64.NO_WRAP)}',$sample,${ms / 1000.0})")
    }

    private fun trackVideo(uri: Uri) {
        val (from, to, rotate) = trim
        running = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        worker.execute {
            var error: String? = null
            try {
                val mm = MediaMetadataRetriever(); mm.setDataSource(this, uri)
                val length = mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000.0
                model("heavy.task").use { m ->
                    var i = 0
                    while (running && from + i / 30.0 < min(if (to > 0) to else length, length)) {
                        mm.getScaledFrameAtTime(((from + i / 30.0) * 1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST, 720, 720)
                            ?.let { detect(m, turn(it.copy(Bitmap.Config.ARGB_8888, false), rotate), i * 1000L / 30) }
                        i++
                    }
                }
                mm.release()
            } catch (e: Exception) { error = "Failed: $e" }
            done(error)
        }
    }

    private fun toBitmap(image: Image): Bitmap {
        val w = image.width; val h = image.height
        val (y, u, v) = image.planes.map { p -> ByteArray(p.buffer.remaining()).also { p.buffer.get(it) } }
        val ys = image.planes[0].rowStride; val cs = image.planes[1].rowStride; val cp = image.planes[1].pixelStride
        val out = IntArray(w * h)
        for (row in 0 until h) for (col in 0 until w) {
            val l = y[row * ys + col].toInt() and 255
            val c = row / 2 * cs + col / 2 * cp
            val cb = (u[c].toInt() and 255) - 128; val cr = (v[c].toInt() and 255) - 128
            out[row * w + col] = Color.rgb((l + 1.402f * cr).toInt().coerceIn(0, 255),
                (l - .344f * cb - .714f * cr).toInt().coerceIn(0, 255), (l + 1.772f * cb).toInt().coerceIn(0, 255))
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun startLive() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 3); return }
        if (running) return
        val manager = getSystemService(CameraManager::class.java)
        val facing = if (front) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val id = manager.cameraIdList.first { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == facing }
        val sensor = manager.getCameraCharacteristics(id).get(CameraCharacteristics.SENSOR_ORIENTATION)!!
        running = true
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val t = HandlerThread("camera").apply { start() }; thread = t
        val handler = Handler(t.looper)
        val images = ImageReader.newInstance(640, 480, ImageFormat.YUV_420_888, 3); reader = images
        worker.execute {
            try {
                model("full.task").use { m ->
                    val zero = SystemClock.uptimeMillis()
                    var last = -1L
                    while (running) {
                        val image = images.acquireLatestImage()
                        if (image == null) { Thread.sleep(5); continue }
                        val raw = image.use { toBitmap(it) }
                        val rotate = if (front) (sensor - device + 360) % 360 else (sensor + device) % 360
                        val ms = max(SystemClock.uptimeMillis() - zero, last + 1); last = ms
                        detect(m, turn(raw, rotate), ms)
                    }
                }
                done()
            } catch (e: Exception) { done("Failed: $e") }
            images.close()
        }
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) {
                if (!running) { d.close(); return }
                camera = d
                @Suppress("DEPRECATION")
                d.createCaptureSession(listOf(images.surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (running) s.setRepeatingRequest(d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(images.surface) }.build(), null, handler)
                    }
                    override fun onConfigureFailed(s: CameraCaptureSession) { this@MainActivity.stop(); js("say('Camera failed')") }
                }, handler)
            }
            override fun onDisconnected(d: CameraDevice) { d.close() }
            override fun onError(d: CameraDevice, error: Int) { d.close(); runOnUiThread { this@MainActivity.stop() } }
        }, handler)
    }

    private fun stop() {
        running = false
        camera?.close(); camera = null
        thread?.quitSafely(); thread = null
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) startLive() else done("Camera permission denied")
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri = data?.data
        if (res != RESULT_OK || uri == null) return
        if (req == 1) trackVideo(uri) else {
            try { contentResolver.openOutputStream(uri, "wt")!!.use { it.write(pending!!) }; js("say('GLB saved')") }
            catch (e: Exception) { js("say('Save failed')") }
        }
    }
}
