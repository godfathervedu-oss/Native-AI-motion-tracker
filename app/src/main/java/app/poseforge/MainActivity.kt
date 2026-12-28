package app.poseforge
import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.hardware.camera2.*
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.*
import android.view.*
import android.widget.*
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import java.util.concurrent.Executors
import kotlin.math.*

class Sample(val t: Float, val world: FloatArray, val x: Float, val y: Float, val scale: Float)

class MainActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val samples = mutableListOf<Sample>()
    private lateinit var overlay: Overlay
    private lateinit var skeleton: Skeleton
    private lateinit var texture: TextureView
    private lateinit var status: TextView
    private lateinit var start: EditText
    private lateinit var end: EditText
    private lateinit var travel: CheckBox
    private lateinit var turning: CheckBox
    private lateinit var floor: CheckBox
    private lateinit var videoButton: Button
    private lateinit var liveButton: Button
    @Volatile private var running = false
    private var live = false
    private var camera: CameraDevice? = null

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        val page = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setPadding(16,16,16,16) }
        fun <T : View> add(v: T, to: LinearLayout = page) = v.also { to.addView(it) }
        fun button(label: String, to: LinearLayout = page, action: () -> Unit) = add(Button(this), to).apply { text = label; setOnClickListener { action() } }
        fun check(label: String) = add(CheckBox(this)).apply { text = label; isChecked = true }
        val half = (resources.displayMetrics.widthPixels - 32) / 2
        val row = add(LinearLayout(this))
        val left = FrameLayout(this); row.addView(left, half, half*4/3)
        texture = TextureView(this); overlay = Overlay(this); left.addView(texture); left.addView(overlay)
        skeleton = Skeleton(this); row.addView(skeleton, half, half*4/3)
        status = add(TextView(this)).apply { text = "Pick a video or start live tracking. Drag the 3D view to turn it." }
        start = add(EditText(this)).apply { hint = "Video start second (blank = 0)"; inputType = 8194 }
        end = add(EditText(this)).apply { hint = "Video end second (blank = full)"; inputType = 8194 }
        videoButton = button("Track a video") {
            if (!running) startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE), 1) }
        liveButton = button("Start live tracking") { if (live) stop() else if (!running) startLive() }
        button("Stop") { stop() }
        travel = check("Keep movement across screen")
        turning = check("Keep body turning")
        floor = check("Feet on floor (sitting lowers hips)")
        button("Export GLB") {
            if (running || samples.size < 2) status.text = "Track something first, then export"
            else startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/octet-stream")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "poseforge.glb"), 2) }
        setContentView(ScrollView(this).apply { addView(page) })
    }

    private fun model(file: String) = PoseLandmarker.createFromOptions(this, PoseLandmarker.PoseLandmarkerOptions.builder()
        .setBaseOptions(BaseOptions.builder().setModelAssetPath(file).build()).setRunningMode(RunningMode.VIDEO).build())

    private fun root(s: Sample, first: Sample, local: Array<Q>): V {
        val x = if (travel.isChecked) (s.x - first.x) * s.scale else 0f
        val y = if (floor.isChecked) -Rig.positions(local, V(0f,0f,0f)).minOf { it.y }
            else 1f + if (travel.isChecked) (first.y - s.y) * s.scale else 0f
        return V(x, y, 0f)
    }

    private fun detect(m: PoseLandmarker, b: Bitmap, ms: Long) {
        val r = m.detectForVideo(BitmapImageBuilder(b).build(), ms)
        val w = r.worldLandmarks().firstOrNull()
        val img = r.landmarks().firstOrNull()
        var s: Sample? = null
        var points: FloatArray? = null
        if (w != null && img != null) {
            val world = FloatArray(132)
            w.forEachIndexed { i, p -> world[i*4] = p.x(); world[i*4+1] = p.y(); world[i*4+2] = p.z(); world[i*4+3] = p.visibility().orElse(0f) }
            points = FloatArray(99)
            img.forEachIndexed { i, p -> points[i*3] = p.x(); points[i*3+1] = p.y(); points[i*3+2] = p.visibility().orElse(0f) }
            fun mid(a: Int, c: Int, k: Int) = (world[a*4+k] + world[c*4+k]) / 2
            val real = hypot(mid(11,12,0)-mid(23,24,0), mid(11,12,1)-mid(23,24,1))
            val px = hypot((img[11].x()+img[12].x()-img[23].x()-img[24].x())/2*b.width, (img[11].y()+img[12].y()-img[23].y()-img[24].y())/2*b.height)
            val scale = real / max(px, 1f)
            s = Sample(ms/1000f, world, (img[23].x()+img[24].x())/2*b.width, (img[23].y()+img[24].y())/2*b.height, scale)
        }
        main.post {
            overlay.frame = b; overlay.points = points; overlay.invalidate()
            if (s != null) {
                samples.add(s)
                val q = Rig.solve(s.world, !turning.isChecked)
                skeleton.joints = Rig.positions(q, root(s, samples[0], q)); skeleton.invalidate()
                val seen = (11..32).count { s.world[it*4+3] > .5f }
                status.text = "t=%.1fs  frames=%d  joints seen %d/22".format(s.t, samples.size, seen)
            } else status.text = "No person in this frame"
        }
    }

    private fun begin() {
        running = true; samples.clear(); videoButton.isEnabled = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun finished() {
        running = false; videoButton.isEnabled = true; liveButton.text = "Start live tracking"
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        status.text = "Stopped: ${samples.size} frames ready to export"
    }

    private fun stop() {
        running = false
        if (live) { live = false; camera?.close(); camera = null; finished() }
    }

    override fun onPause() { super.onPause(); if (live) stop() }

    private fun trackVideo(uri: Uri) {
        val from = start.text.toString().toDoubleOrNull() ?: 0.0
        val to = end.text.toString().toDoubleOrNull()
        begin()
        worker.execute {
            var error: String? = null
            try {
                val mm = MediaMetadataRetriever(); mm.setDataSource(this, uri)
                val length = mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000.0
                model("heavy.task").use { m ->
                    var i = 0
                    while (running && from + i/30.0 < min(to ?: length, length)) {
                        mm.getScaledFrameAtTime(((from + i/30.0)*1e6).toLong(), MediaMetadataRetriever.OPTION_CLOSEST, 720, 720)
                            ?.let { detect(m, it.copy(Bitmap.Config.ARGB_8888, false), i*1000L/30) }
                        i++
                    }
                }
                mm.release()
            } catch (e: Exception) { error = "Failed: $e" }
            main.post { finished(); error?.let { status.text = it } }
        }
    }

    private fun startLive() {
        if (checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.CAMERA), 3); return }
        val surfaceTexture: SurfaceTexture = texture.surfaceTexture ?: return
        val manager = getSystemService(CameraManager::class.java)
        val id = manager.cameraIdList.first { manager.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK }
        begin(); live = true; liveButton.text = "Stop live tracking"
        surfaceTexture.setDefaultBufferSize(640, 480)
        manager.openCamera(id, object : CameraDevice.StateCallback() {
            override fun onOpened(d: CameraDevice) {
                if (!live) { d.close(); return }
                camera = d
                val surface = Surface(surfaceTexture)
                @Suppress("DEPRECATION")
                d.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                    override fun onConfigured(s: CameraCaptureSession) {
                        if (!live) return
                        s.setRepeatingRequest(d.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply { addTarget(surface) }.build(), null, main)
                        worker.execute {
                            try {
                                model("full.task").use { m ->
                                    val zero = SystemClock.uptimeMillis()
                                    while (running) {
                                        val b = texture.getBitmap(480, 640)
                                        if (b == null) Thread.sleep(30) else detect(m, b, SystemClock.uptimeMillis() - zero)
                                        Thread.sleep(5)
                                    }
                                }
                            } catch (e: Exception) { main.post { stop(); status.text = "Failed: $e" } }
                        }
                    }
                    override fun onConfigureFailed(s: CameraCaptureSession) { stop(); status.text = "Camera failed" }
                }, main)
            }
            override fun onDisconnected(d: CameraDevice) { stop() }
            override fun onError(d: CameraDevice, error: Int) { stop(); status.text = "Camera error $error" }
        }, main)
    }

    override fun onRequestPermissionsResult(code: Int, p: Array<out String>, r: IntArray) {
        if (r.firstOrNull() == PackageManager.PERMISSION_GRANTED) startLive()
    }

    private fun export(out: Uri) {
        // Zero-lag smoothing, weighted by how visible each joint was.
        val smooth = samples.indices.map { i ->
            FloatArray(132) { k ->
                var sum = 0f; var total = 0f
                for (d in -2..2) { val s = samples.getOrNull(i+d) ?: continue
                    val w = (3 - abs(d)) * (s.world[k/4*4+3] + .05f); sum += s.world[k]*w; total += w }
                sum / total
            }
        }
        val frames = smooth.map { Rig.solve(it, !turning.isChecked) }
        val roots = frames.indices.map { root(samples[it], samples[0], frames[it]) }
        try {
            contentResolver.openOutputStream(out, "wt")!!.use { it.write(Rig.glb(samples.map { s -> s.t - samples[0].t }, frames, roots)) }
            status.text = "Saved ${frames.size} frames as GLB"
        } catch (e: Exception) { status.text = "Export failed: $e" }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (res != RESULT_OK) return
        if (req == 1) trackVideo(uri) else export(uri)
    }
}
