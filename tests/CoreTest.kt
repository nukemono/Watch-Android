package jp.solarwatch.diagnostic
import kotlin.math.abs
import java.time.*
fun main(){
    fun close(a:Double,b:Double){check(abs(a-b)<1e-6){a.toString()+" != "+b}}
    val down=opticalFromMatrix(floatArrayOf(1f,0f,0f,0f,1f,0f,0f,0f,1f))!!
    check(down.azimuth==null);close(down.elevation,-90.0)
    val north=opticalFromMatrix(floatArrayOf(1f,0f,0f,0f,0f,-1f,0f,1f,0f))!!
    close(north.azimuth!!,0.0);close(north.elevation,0.0)
    val east=opticalFromMatrix(floatArrayOf(0f,0f,-1f,0f,1f,0f,1f,0f,0f))!!
    close(east.azimuth!!,90.0)
    check(circularSd(listOf(359.0,1.0))!!<1.01)
    check(csvCell("a,\"b\"")=="\"a,\"\"b\"\"\"")
    val s=Stability();check(!s.evaluate(0).ready)
    for(i in 0..20){val t=i*50_000_000L;s.addYaw(t,359.0);s.addRotation(t,0.0);s.evaluate(t)}
    check(s.evaluate(1_000_000_000L).ready)
    check(!s.evaluate(1_300_000_000L).ready)
    val d=Stability();repeat(100){d.addYaw(0,0.0);d.addRotation(0,0.0)};check(!d.evaluate(0).ready)
    val m=Stability();for(i in 0..20){val t=i*50_000_000L;m.addYaw(t,0.0);m.addRotation(t,40.0);check(!m.evaluate(t).ready)}
    val zone=ZoneId.of("Asia/Tokyo")
    val time=Instant.parse("2026-12-15T02:30:00Z")
    val sun=SolarCore.position(time,34.69,135.50)
    val fit=SolarCore.estimate(sun,time.atZone(zone).toLocalDate(),zone,34.69,135.50)!!
    check(abs(Duration.between(time,fit.time).seconds)<=1)
    check(SolarCore.estimate(SolarCore.Sun(Double.NaN,0.0),LocalDate.of(2026,12,15),zone,34.69,135.50)==null)
    println("Core checks passed: optical axes, wrap, CSV, readiness, stale/duplicate/motion, solar synthetic round-trip")
}
