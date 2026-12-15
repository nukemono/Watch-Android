package jp.solarwatch.diagnostic

import android.app.Activity
import android.content.Intent
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.*
import android.widget.*
import java.io.File
import java.time.Instant
import java.util.UUID
import kotlin.math.*

class MainActivity : Activity(), SensorEventListener {
    private val types = listOf(Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_ACCELEROMETER_UNCALIBRATED,
        Sensor.TYPE_GYROSCOPE, Sensor.TYPE_GYROSCOPE_UNCALIBRATED, Sensor.TYPE_GRAVITY,
        Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_MAGNETIC_FIELD, Sensor.TYPE_MAGNETIC_FIELD_UNCALIBRATED,
        Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
    private lateinit var manager: SensorManager
    private lateinit var worker: HandlerThread
    private lateinit var status: TextView
    private lateinit var history: LinearLayout
    private lateinit var start: Button
    private lateinit var record: Button
    private lateinit var cancel: Button
    private lateinit var save: Button
    private lateinit var discard: Button
    private lateinit var device: EditText
    private lateinit var condition: EditText
    private val ui = Handler(Looper.getMainLooper())
    private val lock = Any()
    private data class Reading(val type:Int,val name:String,val t:Long,val received:Long,val accuracy:Int,val v:FloatArray,val optical:Optical?)
    private data class Capture(val id:String,val created:String,val device:String,val condition:String,val start:Long,val acquisitionStart:Long,val firstStable:Long?,val rows:MutableList<Reading> = mutableListOf())
    private var active = false
    private var acquisitionStart = 0L
    private var firstStable: Long? = null
    private var stability = Stability()
    private val latest = mutableMapOf<Int,Reading>()
    private val first = mutableMapOf<Int,Long>()
    private val count = mutableMapOf<Int,Int>()
    private val registered = mutableSetOf<Int>()
    private var capture: Capture? = null
    private var pending: Capture? = null
    private var exportBytes: ByteArray? = null
    private var notice = "未取得。センサーのみ使用。"
    private val maxRows = 60_000
    private fun now() = SystemClock.elapsedRealtimeNanos()
    private fun dp(v:Int) = (v*resources.displayMetrics.density).toInt()
    private fun fmt(v:Double?) = v?.let { String.format(java.util.Locale.US,"%.2f",it) } ?: "—"
    private fun button(label:String, action:()->Unit):Button = Button(this).apply { text=label; setOnClickListener { action() } }
    private val tick = object:Runnable { override fun run(){ refresh();ui.postDelayed(this,200) } }
    override fun onCreate(state:Bundle?) {
        super.onCreate(state)
        manager=getSystemService(SENSOR_SERVICE) as SensorManager
        worker=HandlerThread("solarwatch-sensors").apply { start() }
        val root=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL;setPadding(dp(16),dp(24),dp(16),dp(24)) }
        setContentView(ScrollView(this).apply { addView(root) })
        root.addView(TextView(this).apply { text="太陽ウォッチ Android\nセンサー検証版 0.1.0-dev";textSize=23f })
        root.addView(TextView(this).apply { text="診断専用・時刻推定なし。磁北方位と相対方位は別表示。カメラ/GPS不要。" })
        device=EditText(this).apply { hint="端末名";setText(Build.MODEL);isSingleLine=true }
        condition=EditText(this).apply { hint="条件ID";setText("S01");isSingleLine=true }
        root.addView(device);root.addView(condition)
        status=TextView(this).apply { textSize=15f;setTextIsSelectable(true) };root.addView(status)
        val buttons=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL };root.addView(buttons)
        start=button("センサー取得開始 / 再初期化") { begin() };buttons.addView(start)
        buttons.addView(button("取得停止") { stop("取得停止") })
        record=button("10秒 センサー診断を記録") { startCapture() };buttons.addView(record)
        cancel=button("記録をキャンセル") { synchronized(lock){capture=null;notice="記録をキャンセルしました（保存なし）"};refresh() };buttons.addView(cancel)
        save=button("結果を保存") { savePending() };buttons.addView(save)
        discard=button("保存せず終了") { synchronized(lock){pending=null;notice="未保存結果を破棄"};refresh() };buttons.addView(discard)
        root.addView(TextView(this).apply { text="保存済みCSV（取得権限不要）";textSize=19f })
        history=LinearLayout(this).apply { orientation=LinearLayout.VERTICAL };root.addView(history)
        loadHistory();refresh()
    }
    private fun begin(){
        if(synchronized(lock){capture!=null||pending!=null})return
        manager.unregisterListener(this)
        synchronized(lock){active=true;acquisitionStart=now();firstStable=null;stability=Stability();latest.clear();first.clear();count.clear();registered.clear();notice="センサー取得中"}
        for(t in types){val sensor=manager.getDefaultSensor(t)?:continue
            if(manager.registerListener(this,sensor,20_000,0,Handler(worker.looper)))synchronized(lock){registered.add(t)} }
        refresh()
    }
    private fun stop(reason:String){
        synchronized(lock){active=false;if(capture!=null){capture=null;notice=reason+"：記録中断（保存なし）"}else notice=reason}
        manager.unregisterListener(this);refresh()
    }
    override fun onSensorChanged(event:SensorEvent){
        val received=now();val t=event.timestamp;val type=event.sensor.type
        val v=event.values.copyOf();val pose=if(type in listOf(Sensor.TYPE_ROTATION_VECTOR,Sensor.TYPE_GAME_ROTATION_VECTOR,Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) && v.size>=3 && v.all{it.isFinite()}) {
            val r=FloatArray(9);SensorManager.getRotationMatrixFromVector(r,v);opticalFromMatrix(r)
        } else null
        val row=Reading(type,event.sensor.name,t,received,event.accuracy,v,pose)
        synchronized(lock){
            if(!active||t<acquisitionStart||type !in types)return
            if(t<=(latest[type]?.t?:Long.MIN_VALUE))return
            latest[type]=row;first.putIfAbsent(type,t);count[type]=(count[type]?:0)+1
            if(type==Sensor.TYPE_ROTATION_VECTOR)stability.addYaw(t,pose?.azimuth)
            if(type==Sensor.TYPE_GYROSCOPE && v.size>=3)stability.addRotation(t,Math.toDegrees(v.take(3).maxOf{abs(it).toDouble()}))
            val c=capture
            if(c!=null && t>=c.start && t<c.start+10_000_000_000L){
                if(c.rows.size>=maxRows){capture=null;notice="記録上限超過：保存せず中断"}else c.rows.add(row)
            }
        }
    }
    override fun onAccuracyChanged(sensor:Sensor?,accuracy:Int) { /* event.accuracy is recorded per event */ }
    private fun startCapture(){synchronized(lock){
        if(!active||capture!=null||pending!=null||latest.isEmpty())return
        capture=Capture(UUID.randomUUID().toString(),Instant.now().toString(),device.text.toString(),condition.text.toString(),now(),acquisitionStart,firstStable)
        notice="診断記録中（品質不良も記録）"
    };refresh()}
    private fun refresh(){
        if(!::status.isInitialized)return
        val n=now()
        synchronized(lock){
            val st=if(active)stability.evaluate(n) else Stability.Status(false,"停止",null,null)
            if(st.ready && firstStable==null)firstStable=n
            val c=capture
            if(c!=null && n>=c.start+10_000_000_000L){capture=null;if(c.rows.isNotEmpty()){pending=c;notice="10秒記録完了：保存または破棄してください"}else notice="有効なイベントなし（保存なし）"}
            status.text=buildString {
                appendLine(notice);appendLine("安定判定："+st.reason+"（絶対方位の精度保証ではない）")
                appendLine("取得開始→初回安定："+(firstStable?.let{fmt((it-acquisitionStart)/1e9)}?:"—")+" 秒")
                appendLine("方位SD "+fmt(st.sd)+"° / 回転 "+fmt(st.maxRotation)+"°/s")
                val m=latest[Sensor.TYPE_MAGNETIC_FIELD]?.v
                appendLine("磁場強度："+(if(m!=null&&m.size>=3)fmt(sqrt(m.take(3).sumOf{it.toDouble()*it}))else "—")+" µT")
                for(t in types){val s=manager.getDefaultSensor(t);val r=latest[t];append(s?.stringType?.removePrefix("android.sensor.")?:"type "+t)
                    append(if(s==null) "：非搭載" else if(t !in registered) "：未登録" else if(r==null) "：待機" else "："+count[t]+"件 / 初回 "+fmt((first[t]!!-acquisitionStart)/1e9)+"秒 / 精度コード "+r.accuracy)
                    if(r?.optical!=null)append("\n  "+(if(t==Sensor.TYPE_GAME_ROTATION_VECTOR)"相対" else "磁北")+"方位 "+fmt(r.optical.azimuth)+"° / 高度 "+fmt(r.optical.elevation)+"°")
                    appendLine()
                }
                capture?.let{appendLine("記録："+fmt((n-it.start)/1e9)+" / 10秒・"+it.rows.size+"件")}
                pending?.let{appendLine("未保存："+it.rows.size+"イベント")}
            }
            start.isEnabled=capture==null&&pending==null;record.isEnabled=active&&latest.isNotEmpty()&&capture==null&&pending==null
            cancel.isEnabled=capture!=null;save.isEnabled=pending!=null;discard.isEnabled=pending!=null
        }
    }
    private fun csv(c:Capture):String=buildString {
        appendLine("session_id,created_at,device_label,measurement_condition_id,app_version,measurement_mode,sensor_type,sensor_name,event_timestamp_ns,received_elapsed_realtime_ns,sample_elapsed_ms,acquisition_elapsed_ms,first_stable_elapsed_ms,accuracy_code,values_count,v0,v1,v2,v3,v4,v5,magnetic_or_relative_azimuth_deg,canonical_elevation_deg")
        for(r in c.rows.sortedBy{it.t}){
            val cells=listOf(c.id,c.created,c.device,c.condition,"0.1.0-dev","sensor_event_diagnostic",r.type,r.name,r.t,r.received,(r.t-c.start)/1e6,(r.t-c.acquisitionStart)/1e6,c.firstStable?.let{(it-c.acquisitionStart)/1e6},r.accuracy,r.v.size)+List(6){r.v.getOrNull(it)}+listOf(r.optical?.azimuth,r.optical?.elevation)
            appendLine(cells.joinToString(","){csvCell(it)})
        }
    }
    private fun savePending(){
        val c=synchronized(lock){pending}?:return
        val file=File(filesDir,c.id+".csv");val temp=File(filesDir,c.id+".tmp")
        try{check(!file.exists());temp.writeText(csv(c));check(temp.renameTo(file));synchronized(lock){pending=null;notice="保存完了 "+c.rows.size+"件"};loadHistory()}
        catch(e:Exception){temp.delete();synchronized(lock){notice="保存失敗："+e.message+"（結果は未保存のまま）"}}
        refresh()
    }
    private fun loadHistory(){
        history.removeAllViews()
        val files=filesDir.listFiles{f->f.isFile&&f.extension=="csv"}?.sortedByDescending{it.lastModified()}.orEmpty()
        if(files.isEmpty())history.addView(TextView(this).apply{text="保存データなし"})
        for(f in files){history.addView(button("CSV出力 "+f.name.take(13)+"…"){try{exportBytes=f.readBytes();startActivityForResult(Intent(Intent.ACTION_CREATE_DOCUMENT).apply{addCategory(Intent.CATEGORY_OPENABLE);type="text/csv";putExtra(Intent.EXTRA_TITLE,f.name)},101)}catch(e:Exception){exportBytes=null;Toast.makeText(this,"出力準備失敗："+e.message,Toast.LENGTH_LONG).show()}})}
    }
    @Deprecated("Activity result compatibility")
    override fun onActivityResult(requestCode:Int,resultCode:Int,data:Intent?){super.onActivityResult(requestCode,resultCode,data);if(requestCode!=101)return
        val bytes=exportBytes;exportBytes=null
        if(resultCode==RESULT_OK&&bytes!=null&&data?.data!=null){try{val out=contentResolver.openOutputStream(data.data!!,"w")?:error("出力先なし");out.use{it.write(bytes)};Toast.makeText(this,"CSV出力完了",Toast.LENGTH_SHORT).show()}catch(e:Exception){Toast.makeText(this,"出力失敗："+e.message,Toast.LENGTH_LONG).show()}}
    }
    override fun onResume(){super.onResume();ui.post(tick)}
    override fun onPause(){ui.removeCallbacks(tick);stop("バックグラウンド移行：取得停止");super.onPause()}
    override fun onDestroy(){manager.unregisterListener(this);worker.quitSafely();super.onDestroy()}
}
