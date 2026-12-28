package app.poseforge
import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.View
import kotlin.math.*

class Overlay(c: Context) : View(c) {
    var frame: Bitmap? = null
    var points: FloatArray? = null // x,y,visibility per landmark, 0..1
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 5f }
    private val links = intArrayOf(11,12, 11,13, 13,15, 12,14, 14,16, 11,23, 12,24, 23,24, 23,25, 25,27, 24,26, 26,28, 27,31, 28,32)
    override fun onDraw(c: Canvas) {
        val b = frame ?: return
        c.drawColor(Color.BLACK)
        val s = min(width.toFloat()/b.width, height.toFloat()/b.height)
        val r = RectF(0f, 0f, b.width*s, b.height*s).apply { offset((this@Overlay.width-width())/2, (this@Overlay.height-height())/2) }
        c.drawBitmap(b, null, r, paint)
        val p = points ?: return
        fun x(i: Int) = r.left + p[i*3]*r.width()
        fun y(i: Int) = r.top + p[i*3+1]*r.height()
        fun color(i: Int) = if (p[i*3+2] > .5f) Color.GREEN else Color.RED
        for (k in links.indices step 2) { paint.color = color(links[k+1]); c.drawLine(x(links[k]), y(links[k]), x(links[k+1]), y(links[k+1]), paint) }
    }
}

class Skeleton(c: Context) : View(c) {
    var joints: Array<V>? = null
    private var angle = 0.5f
    private var lastX = 0f
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (e.action == MotionEvent.ACTION_MOVE) { angle += (e.x - lastX) * .01f; invalidate() }
        lastX = e.x; return true
    }
    override fun onDraw(c: Canvas) {
        c.drawColor(Color.rgb(24, 26, 36))
        val scale = height / 2.3f
        fun at(v: V) = PointF(width/2f + (v.x*cos(angle) + v.z*sin(angle))*scale, height*.92f - v.y*scale + (-v.x*sin(angle) + v.z*cos(angle))*scale*.15f)
        fun line(a: V, b: V, color: Int, w: Float) { val p = at(a); val q = at(b); paint.color = color; paint.strokeWidth = w; c.drawLine(p.x, p.y, q.x, q.y, paint) }
        for (i in -4..4) { line(V(i*.25f,0f,-1f), V(i*.25f,0f,1f), Color.DKGRAY, 2f); line(V(-1f,0f,i*.25f), V(1f,0f,i*.25f), Color.DKGRAY, 2f) }
        val j = joints ?: return
        for (i in 1 until 22) line(j[Rig.parent[i]], j[i], if (Rig.names[i].startsWith("Left")) Color.rgb(255,140,40) else Color.rgb(60,200,255), scale*.04f)
        val h = at(j[5]); paint.color = Color.WHITE; c.drawCircle(h.x, h.y, scale*.09f, paint)
    }
}
