package jp.solarwatch.diagnostic

import java.time.*
import kotlin.math.*

/** Port of Watch v0.1.1 solar position and single-observation search.
 * Uses local date/time zone, not actual time-of-day, as estimation input.
 * Does not replace WMM correction or measurement quality gates. */
object SolarCore {
    data class Sun(val azimuth:Double,val elevation:Double)
    data class Fit(val time:Instant,val sun:Sun,val residual:Double)
    private val rad=PI/180
    private val deg=180/PI
    private fun norm(x:Double)=((x%360)+360)%360
    private fun cd(a:Double,b:Double)=norm(a-b+180)-180
    fun position(t:Instant,latDeg:Double,lonDeg:Double):Sun {
        require(latDeg.isFinite()&&latDeg in -90.0..90.0&&lonDeg.isFinite()&&lonDeg in -180.0..180.0)
        val T=(t.toEpochMilli()/86400000.0+2440587.5-2451545.0)/36525
        val L0=norm(280.46646+T*(36000.76983+0.0003032*T))
        val M=norm(357.52911+T*(35999.05029-0.0001537*T))
        val e=0.016708634-T*(0.000042037+0.0000001267*T)
        val Mr=M*rad
        val C=sin(Mr)*(1.914602-T*(0.004817+0.000014*T))+sin(2*Mr)*(0.019993-0.000101*T)+sin(3*Mr)*0.000289
        val omega=125.04-1934.136*T
        val lambda=L0+C-0.00569-0.00478*sin(omega*rad)
        val eps0=23+(26+(21.448-T*(46.815+T*(0.00059-T*0.001813)))/60)/60
        val eps=eps0+0.00256*cos(omega*rad)
        val dec=asin(sin(eps*rad)*sin(lambda*rad))
        val y=tan(eps*rad/2).pow(2)
        val eq=4*deg*(y*sin(2*L0*rad)-2*e*sin(Mr)+4*e*y*sin(Mr)*cos(2*L0*rad)-0.5*y*y*sin(4*L0*rad)-1.25*e*e*sin(2*Mr))
        val utc=t.atOffset(ZoneOffset.UTC)
        val utcMin=utc.hour*60+utc.minute+utc.second/60.0+(utc.nano/1_000_000)/60000.0
        val tst=((utcMin+eq+4*lonDeg)%1440+1440)%1440
        val har=(tst/4-180)*rad;val lat=latDeg*rad
        val cosZ=sin(lat)*sin(dec)+cos(lat)*cos(dec)*cos(har)
        return Sun(norm(atan2(sin(har),cos(har)*sin(lat)-tan(dec)*cos(lat))*deg+180),90-acos(cosZ.coerceIn(-1.0,1.0))*deg)
    }
    fun distance(a:Sun,b:Sun):Double {
        val e1=a.elevation*rad;val e2=b.elevation*rad
        return acos((sin(e1)*sin(e2)+cos(e1)*cos(e2)*cos((a.azimuth-b.azimuth)*rad)).coerceIn(-1.0,1.0))*deg
    }
    fun estimate(observed:Sun,date:LocalDate,zone:ZoneId,lat:Double,lon:Double):Fit? {
        if(!observed.azimuth.isFinite()||!observed.elevation.isFinite()||observed.elevation !in -90.0..90.0)return null
        if(!lat.isFinite()||lat !in -90.0..90.0||!lon.isFinite()||lon !in -180.0..180.0)return null
        fun candidate(t:Instant,coarse:Boolean):Fit? {
            val sun=position(t,lat,lon)
            if((coarse&&sun.elevation < -8)||abs(cd(observed.azimuth,sun.azimuth))>30||abs(observed.elevation-sun.elevation)>20)return null
            return Fit(t,sun,distance(observed,sun))
        }
        var best:Fit?=null
        for(m in 0 until 1440){
            val c=candidate(date.atStartOfDay().plusMinutes(m.toLong()).atZone(zone).toInstant(),true)
            if(c!=null&&(best==null||c.residual<best.residual))best=c
        }
        val coarse=best?:return null
        var fine=coarse
        for(s in -90..90){
            val c=candidate(coarse.time.plusSeconds(s.toLong()),false)
            if(c!=null&&c.residual<fine.residual)fine=c
        }
        return fine.takeIf{it.residual<=20}
    }
}
