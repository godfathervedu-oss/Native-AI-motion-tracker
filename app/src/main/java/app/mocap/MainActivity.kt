package app.mocap

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.*
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.poselandmarker.PoseLandmarker
import kotlin.concurrent.thread
import kotlin.math.*

class MainActivity : Activity() {
    private var video: Uri? = null
    private lateinit var status: TextView
    private lateinit var start: EditText
    private lateinit var end: EditText
    private lateinit var travel: CheckBox
    private lateinit var turning: CheckBox
    private lateinit var run: Button

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; fitsSystemWindows = true; setPadding(48, 48, 48, 48) }
        fun <T : android.view.View> add(v: T) = v.also { box.addView(it) }
        add(Button(this)).apply { text = "1. Pick video"; setOnClickListener {
            startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).setType("video/*").addCategory(Intent.CATEGORY_OPENABLE), 1) } }
        start = add(EditText(this)).apply { hint = "Start second (blank = 0)"; inputType = 8194 }
        end = add(EditText(this)).apply { hint = "End second (blank = full video)"; inputType = 8194 }
        travel = add(CheckBox(this)).apply { text = "Keep movement across screen"; isChecked = true }
        turning = add(CheckBox(this)).apply { text = "Keep body turning"; isChecked = true }
        run = add(Button(this)).apply { text = "2. Track and save JSON"; setOnClickListener {
            if (video == null) status.text = "Pick a video first"
            else startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json")
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, "motion.json"), 2) } }
        status = add(TextView(this))
        setContentView(box)
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        val uri = data?.data ?: return
        if (res != RESULT_OK) return
        if (req == 1) { video = uri; status.text = "Video selected" } else process(video ?: return, uri)
    }

    private fun process(src: Uri, out: Uri) {
        val from = start.text.toString().toDoubleOrNull() ?: 0.0
        val to = end.text.toString().toDoubleOrNull()
        val keepTravel = travel.isChecked
        val keepTurn = turning.isChecked
        run.isEnabled = false
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        thread {
            val msg = try { track(src, out, from, to, keepTravel, keepTurn) } catch (e: Exception) { "Failed: $e" }
            runOnUiThread { status.text = msg; run.isEnabled = true; window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }

    private fun track(src: Uri, out: Uri, from: Double, to: Double?, keepTravel: Boolean, keepTurn: Boolean): String {
        val mm = MediaMetadataRetriever()
        mm.setDataSource(this, src)
        val length = mm.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)!!.toLong() / 1000.0
        val stop = min(to ?: length, length)
        val fps = 30
        val total = ((stop - from) * fps).toInt()
        if (total <= 0) return "Check start and end times"
        val options = PoseLandmarker.PoseLandmarkerOptions.builder()
            .setBaseOptions(BaseOptions.builder().setModelAssetPath("pose.task").build())
            .setRunningMode(RunningMode.VIDEO).build()
        var found = 0
        PoseLandmarker.createFromOptions(this, options).use { model ->
            contentResolver.openOutputStream(out, "wt")!!.bufferedWriter().use { w ->
                w.write("{\"fps\":$fps,\"frames\":[")
                for (i in 0 until total) {
                    val raw = mm.getScaledFrameAtTime(((from + i.toDouble() / fps) * 1e6).toLong(),
                        MediaMetadataRetriever.OPTION_CLOSEST, 720, 720) ?: continue
                    val bmp = raw.copy(Bitmap.Config.ARGB_8888, false)
                    val r = model.detectForVideo(BitmapImageBuilder(bmp).build(), i * 1000L / fps)
                    val world = r.worldLandmarks().firstOrNull() ?: continue
                    val img = r.landmarks()[0]
                    val yaw = if (keepTurn) 0f else atan2(world[23].z() - world[24].z(), world[23].x() - world[24].x())
                    val c = cos(yaw); val s = sin(yaw)
                    val joints = world.joinToString(",") { p ->
                        "[${p.x() * c + p.z() * s},${p.y()},${-p.x() * s + p.z() * c},${p.visibility().orElse(0f)}]" }
                    val root = if (keepTravel) "\"root\":[${(img[23].x() + img[24].x()) / 2},${(img[23].y() + img[24].y()) / 2}]," else ""
                    if (found++ > 0) w.write(",")
                    w.write("{\"t\":${i.toDouble() / fps},$root\"joints\":[$joints]}")
                    if (i % 15 == 0) runOnUiThread { status.text = "Tracking ${i * 100 / total}%" }
                }
                w.write("]}")
            }
        }
        mm.release()
        return "Done: person found in $found of $total frames"
    }
}
