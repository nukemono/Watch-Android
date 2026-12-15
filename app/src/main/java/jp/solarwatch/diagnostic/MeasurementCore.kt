package jp.solarwatch.diagnostic

import kotlin.math.*
import java.util.ArrayDeque

/** Android world frame: east, magnetic north, up (game vector has arbitrary yaw). */
data class Optical(val azimuth: Double?, val elevation: Double)
fun opticalFromMatrix(r: FloatArray): Optical? {
    if (r.size != 9 || r.any { !it.isFinite() }) return null
    // Back camera's nominal optical axis is device -Z. No display rotation applied.
    val e = -r[2].toDouble(); val n = -r[5].toDouble(); val u = -r[8].toDouble()
    val norm = sqrt(e*e+n*n+u*u)
    if (norm < 1e-9) return null
    val h = hypot(e,n)
    return Optical(if(h/norm < 1e-6) null else (Math.toDegrees(atan2(e,n))+360)%360,
        Math.toDegrees(asin((u/norm).coerceIn(-1.0,1.0))))
}
fun circularSd(values: List<Double>): Double? {
    if(values.size < 2 || values.any { !it.isFinite() }) return null
    val x = values.map { cos(Math.toRadians(it)) }.average()
    val y = values.map { sin(Math.toRadians(it)) }.average()
    return Math.toDegrees(sqrt(-2*ln(hypot(x,y).coerceIn(1e-12,1.0))))
}
fun csvCell(v: Any?): String {
    val s=v?.toString() ?: ""
    return if(s.any { it==',' || it=='\n' || it=='\r' || it=='"' }) "\""+s.replace("\"","\"\"")+"\"" else s
}

/** Experimental readiness only, never a claim of absolute heading accuracy. */
class Stability {
    private val yaw = ArrayDeque<Pair<Long,Double>>()
    private val rot = ArrayDeque<Pair<Long,Double>>()
    private var since: Long? = null
    private var lastYaw = Long.MIN_VALUE
    private var lastRot = Long.MIN_VALUE
    fun addYaw(t:Long, a:Double?) { if(t<=lastYaw) return; lastYaw=t; if(a==null || !a.isFinite()){yaw.clear();since=null}else yaw.addLast(t to a) }
    fun addRotation(t:Long, speed:Double) { if(t<=lastRot) return; lastRot=t; if(!speed.isFinite()){rot.clear();since=null}else rot.addLast(t to speed) }
    data class Status(val ready:Boolean,val reason:String,val sd:Double?,val maxRotation:Double?)
    fun evaluate(now:Long):Status {
        while(yaw.isNotEmpty() && now-yaw.first().first>800_000_000L) yaw.removeFirst()
        while(rot.isNotEmpty() && now-rot.first().first>800_000_000L) rot.removeFirst()
        val sd=circularSd(yaw.map{it.second}); val max=rot.maxOfOrNull{it.second}
        val reason=when {
            yaw.size<2 || now-yaw.last().first>200_000_000L -> "姿勢データ待ち"
            rot.size<2 || now-rot.last().first>200_000_000L -> "ジャイロデータ待ち"
            yaw.last().first-yaw.first().first<350_000_000L || rot.last().first-rot.first().first<350_000_000L -> "観測範囲不足"
            sd==null || sd>8 -> "方位の変動"
            max==null || max>35 -> "端末の回転"
            else -> null
        }
        if(reason!=null){since=null;return Status(false,reason,sd,max)}
        if(since==null) since=now
        val ready=now-since!!>=500_000_000L
        return Status(ready,if(ready) "安定（診断用）" else "安定保持中",sd,max)
    }
}
