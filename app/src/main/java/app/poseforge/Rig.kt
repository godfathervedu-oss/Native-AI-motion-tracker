package app.poseforge
import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.*

data class V(val x: Float, val y: Float, val z: Float) {
    operator fun plus(o: V) = V(x+o.x, y+o.y, z+o.z)
    operator fun minus(o: V) = V(x-o.x, y-o.y, z-o.z)
    operator fun times(s: Float) = V(x*s, y*s, z*s)
    fun dot(o: V) = x*o.x + y*o.y + z*o.z
    fun cross(o: V) = V(y*o.z-z*o.y, z*o.x-x*o.z, x*o.y-y*o.x)
    fun len() = sqrt(dot(this))
    fun unit() = if (len() < 1e-6f) V(0f,1f,0f) else this * (1/len())
}
data class Q(val x: Float, val y: Float, val z: Float, val w: Float) {
    operator fun times(o: Q) = Q(w*o.x+x*o.w+y*o.z-z*o.y, w*o.y-x*o.z+y*o.w+z*o.x, w*o.z+x*o.y-y*o.x+z*o.w, w*o.w-x*o.x-y*o.y-z*o.z)
    fun inv() = Q(-x,-y,-z,w)
    fun unit(): Q { val l = sqrt(x*x+y*y+z*z+w*w); return Q(x/l,y/l,z/l,w/l) }
    fun rot(v: V): V { val r = this * Q(v.x,v.y,v.z,0f) * inv(); return V(r.x,r.y,r.z) }
}
fun arc(a: V, b: V): Q {
    val f = a.unit(); val t = b.unit(); val d = f.dot(t)
    if (d < -0.999f) { val p = f.cross(if (abs(f.x) < 0.9f) V(1f,0f,0f) else V(0f,1f,0f)).unit(); return Q(p.x,p.y,p.z,0f) }
    val c = f.cross(t); return Q(c.x,c.y,c.z,1+d).unit()
}
/** Rotation taking +X to right and +Y to up. */
fun basis(right: V, up: V): Q {
    val x = right.unit(); val y = (up - x * up.dot(x)).unit()
    val first = arc(V(1f,0f,0f), x)
    val now = first.rot(V(0f,1f,0f))
    val angle = atan2(now.cross(y).dot(x), now.dot(y))
    return Q(x.x*sin(angle/2), x.y*sin(angle/2), x.z*sin(angle/2), cos(angle/2)) * first
}

object Rig {
    val names = listOf("Hips","Spine","Spine1","Spine2","Neck","Head",
        "LeftShoulder","LeftArm","LeftForeArm","LeftHand","RightShoulder","RightArm","RightForeArm","RightHand",
        "LeftUpLeg","LeftLeg","LeftFoot","LeftToeBase","RightUpLeg","RightLeg","RightFoot","RightToeBase")
    val parent = intArrayOf(-1,0,1,2,3,4, 3,6,7,8, 3,10,11,12, 0,14,15,16, 0,18,19,20)
    private fun arm(s: Float) = listOf(V(.04f*s,.1f,0f), V(.13f*s,0f,0f), V(.28f*s,0f,0f), V(.26f*s,0f,0f))
    private fun leg(s: Float) = listOf(V(.09f*s,0f,0f), V(0f,-.43f,0f), V(0f,-.42f,0f), V(0f,-.05f,.13f))
    val off = listOf(V(0f,1f,0f), V(0f,.12f,0f), V(0f,.13f,0f), V(0f,.13f,0f), V(0f,.14f,0f), V(0f,.1f,0f)) + arm(1f) + arm(-1f) + leg(1f) + leg(-1f)

    /** p: 33 MediaPipe world landmarks as x,y,z,visibility. */
    fun solve(p: FloatArray, lockTurn: Boolean): Array<Q> {
        fun raw(i: Int) = V(p[i*4], -p[i*4+1], -p[i*4+2])
        val h = raw(23) - raw(24)
        val a = if (lockTurn) atan2(h.z, h.x) else 0f
        fun j(i: Int): V { val v = raw(i); return V(v.x*cos(a)+v.z*sin(a), v.y, -v.x*sin(a)+v.z*cos(a)) }
        fun mid(a: Int, b: Int) = (j(a) + j(b)) * .5f
        val up = mid(11,12) - mid(23,24)
        val g = Array(22) { Q(0f,0f,0f,1f) }
        g[0] = basis(j(23)-j(24), up)
        val chest = basis(j(11)-j(12), up)
        g[1] = g[0]; g[3] = chest; g[4] = chest
        val s = if (g[0].x*chest.x+g[0].y*chest.y+g[0].z*chest.z+g[0].w*chest.w < 0) -1f else 1f
        g[2] = Q(g[0].x+s*chest.x, g[0].y+s*chest.y, g[0].z+s*chest.z, g[0].w+s*chest.w).unit()
        g[5] = basis(j(7)-j(8), chest.rot(V(0f,1f,0f)))
        g[6] = chest; g[10] = chest
        fun swing(bone: Int, child: Int, dir: V) { val base = g[parent[bone]]; g[bone] = arc(base.rot(off[child]), dir) * base }
        for ((b, s0) in listOf(7 to 0, 11 to 1)) {
            swing(b, b+1, j(13+s0)-j(11+s0)); swing(b+1, b+2, j(15+s0)-j(13+s0))
            val base = g[b+1]; g[b+2] = arc(base.rot(V(if (s0 == 0) 1f else -1f,0f,0f)), j(19+s0)-j(15+s0)) * base
        }
        for ((b, s0) in listOf(14 to 0, 18 to 1)) {
            swing(b, b+1, j(25+s0)-j(23+s0)); swing(b+1, b+2, j(27+s0)-j(25+s0)); swing(b+2, b+3, j(31+s0)-j(27+s0))
            g[b+3] = g[b+2]
        }
        return Array(22) { if (it == 0) g[0] else (g[parent[it]].inv() * g[it]).unit() }
    }

    fun positions(local: Array<Q>, root: V): Array<V> {
        val g = local.copyOf(); val pos = Array(22) { root }
        for (i in 1 until 22) { val p = parent[i]; pos[i] = pos[p] + g[p].rot(off[i]); g[i] = g[p] * local[i] }
        return pos
    }

    fun glb(times: List<Float>, frames: List<Array<Q>>, roots: List<V>): ByteArray {
        val bin = ByteArrayOutputStream(); val views = mutableListOf<String>(); val acc = mutableListOf<String>()
        fun add(n: Int, bytes: Int, type: Int, kind: String, extra: String = "", fill: ByteBuffer.() -> Unit) {
            val b = ByteBuffer.allocate(bytes).order(ByteOrder.LITTLE_ENDIAN); b.fill()
            views += "{\"buffer\":0,\"byteOffset\":${bin.size()},\"byteLength\":$bytes}"
            acc += "{\"bufferView\":${acc.size},\"componentType\":$type,\"count\":$n,\"type\":\"$kind\"$extra}"
            bin.write(b.array()); while (bin.size() % 4 != 0) bin.write(0)
        }
        fun ByteBuffer.v(v: V) { putFloat(v.x); putFloat(v.y); putFloat(v.z) }
        val rest = Array(22) { V(0f,0f,0f) }
        for (i in 0 until 22) rest[i] = if (i == 0) off[0] else rest[parent[i]] + off[i]
        val verts = mutableListOf<V>(); val owner = mutableListOf<Int>(); val tri = mutableListOf<Int>()
        for (c in 1 until 22) {
            val p = parent[c]; val d = (rest[c]-rest[p]).unit()
            val u = d.cross(if (abs(d.z) < .9f) V(0f,0f,1f) else V(1f,0f,0f)).unit() * .025f
            val w = d.cross(u); val n = verts.size
            for (x in listOf(rest[p]+u, rest[p]+w, rest[p]-u, rest[p]-w, rest[c])) { verts += x; owner += p }
            for (i in 0 until 4) tri += listOf(n+i, n+(i+1)%4, n+4)
            tri += listOf(n, n+2, n+1, n, n+3, n+2)
        }
        val lo = listOf(verts.minOf { it.x }, verts.minOf { it.y }, verts.minOf { it.z })
        val hi = listOf(verts.maxOf { it.x }, verts.maxOf { it.y }, verts.maxOf { it.z })
        add(verts.size, verts.size*12, 5126, "VEC3", ",\"min\":$lo,\"max\":$hi") { verts.forEach { v(it) } }
        add(verts.size, verts.size*4, 5121, "VEC4") { owner.forEach { put(it.toByte()); put(0); put(0); put(0) } }
        add(verts.size, verts.size*16, 5126, "VEC4") { owner.forEach { putFloat(1f); putFloat(0f); putFloat(0f); putFloat(0f) } }
        add(tri.size, tri.size*2, 5123, "SCALAR") { tri.forEach { putShort(it.toShort()) } }
        add(22, 22*64, 5126, "MAT4") { rest.forEach { p -> floatArrayOf(1f,0f,0f,0f, 0f,1f,0f,0f, 0f,0f,1f,0f, -p.x,-p.y,-p.z,1f).forEach { putFloat(it) } } }
        val n = frames.size
        add(n, n*4, 5126, "SCALAR", ",\"min\":[${times.first()}],\"max\":[${times.last()}]") { times.forEach { putFloat(it) } }
        add(n, n*12, 5126, "VEC3") { roots.forEach { v(it) } }
        for (j in 0 until 22) add(n, n*16, 5126, "VEC4") {
            var last = Q(0f,0f,0f,1f)
            for (f in frames) { var q = f[j]; if (q.x*last.x+q.y*last.y+q.z*last.z+q.w*last.w < 0) q = Q(-q.x,-q.y,-q.z,-q.w); last = q
                putFloat(q.x); putFloat(q.y); putFloat(q.z); putFloat(q.w) }
        }
        val nodes = (0 until 22).map { i ->
            val kids = (0 until 22).filter { parent[it] == i }
            "{\"name\":\"mixamorig:${names[i]}\",\"translation\":[${off[i].x},${off[i].y},${off[i].z}]" + (if (kids.isEmpty()) "" else ",\"children\":$kids") + "}" }
        val channels = listOf("{\"sampler\":0,\"target\":{\"node\":0,\"path\":\"translation\"}}") +
            (0 until 22).map { "{\"sampler\":${it+1},\"target\":{\"node\":$it,\"path\":\"rotation\"}}" }
        val samplers = (0..22).map { "{\"input\":5,\"output\":${6+it}}" }
        var json = "{\"asset\":{\"version\":\"2.0\"},\"scene\":0,\"scenes\":[{\"nodes\":[0,22]}],\"nodes\":[${nodes.joinToString(",")},{\"name\":\"Mannequin\",\"mesh\":0,\"skin\":0}]," +
            "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0,\"JOINTS_0\":1,\"WEIGHTS_0\":2},\"indices\":3}]}],\"skins\":[{\"inverseBindMatrices\":4,\"joints\":${(0 until 22).toList()}}]," +
            "\"animations\":[{\"name\":\"capture\",\"channels\":[${channels.joinToString(",")}],\"samplers\":[${samplers.joinToString(",")}]}]," +
            "\"accessors\":[${acc.joinToString(",")}],\"bufferViews\":[${views.joinToString(",")}],\"buffers\":[{\"byteLength\":${bin.size()}}]}"
        while (json.length % 4 != 0) json += " "
        val j = json.toByteArray(); val total = 12+8+j.size+8+bin.size()
        return ByteBuffer.allocate(total).order(ByteOrder.LITTLE_ENDIAN).apply {
            putInt(0x46546C67); putInt(2); putInt(total); putInt(j.size); putInt(0x4E4F534A); put(j)
            putInt(bin.size()); putInt(0x004E4942); put(bin.toByteArray()) }.array()
    }
}
