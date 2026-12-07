package nl.tader.network

import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.CodingErrorAction
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/** Separate control/stream IO. Activity is explicit; an open stream never renews a lease. */
class LiveConnection internal constructor(
 private val preferences:SharedPreferences,
 private val credentials:()->Pair<String,String>?,
 private val listener:Listener
):AutoCloseable{
 interface Listener{
  fun onState(value:JSONObject)
  fun onInvalidated(resource:String)
  fun onChange(resource:String,connection:String?){onInvalidated(resource)}
  fun onStatus(state:String,nextAllowed:Long)
  fun onConfigurationChanged(){}
 }
 private class Failure(val code:Int,val delay:Long=0):IOException()
 private class Session(val credentials:Pair<String,String>,@Volatile var cursor:Long){var beat=0L;var stateAt=0L}
 private val main=Handler(Looper.getMainLooper())
 private val control=Executors.newSingleThreadScheduledExecutor()
 private val stream=Executors.newSingleThreadExecutor()
 private val cancellation=Executors.newSingleThreadExecutor()
 private val generation=AtomicLong()
 private val disposed=AtomicBoolean()
 private val reading=AtomicBoolean()
 private val streamEpoch=AtomicLong()
 private val clientId=UUID.randomUUID().toString()
 private val streamLock=Any()
 private var connection:HttpURLConnection?=null
 private var session:Session?=null // Control worker owns session changes.
 private var timer:ScheduledFuture<*>?=null
 private var paused=false
 private var retryAt=0L
 private var failures=0
 private var resync=true
 private var stateDirty=true
 private val sourcePending=mutableSetOf<String?>()
 @Volatile private var desired=false
 @Volatile var supported=false;private set
 @Volatile var status="inactive";private set
 private val prefListener=SharedPreferences.OnSharedPreferenceChangeListener{_,key->if(key in listOf("url","token","iv"))configurationChanged()}
 init{preferences.registerOnSharedPreferenceChangeListener(prefListener)}
 private fun execute(action:()->Unit){if(!control.isShutdown)try{control.execute(action)}catch(_:java.util.concurrent.RejectedExecutionException){}}
 private fun current(g:Long)=!disposed.get()&&desired&&generation.get()==g
 private fun deliver(g:Long,block:()->Unit){main.post{if(current(g))block()}}
 private fun publish(g:Long,value:String){status=value;deliver(g){listener.onStatus(value,if(retryAt>SystemClock.elapsedRealtime())System.currentTimeMillis()+retryAt-SystemClock.elapsedRealtime()else 0)}}
 fun setActive(active:Boolean){
  if(disposed.get()||desired==active)return
  desired=active;val g=generation.incrementAndGet()
  execute{timer?.cancel(false);detach(true);resync=true;stateDirty=true;if(current(g))drive(g)else if(!disposed.get()&&!desired){status="inactive";main.post{if(!disposed.get()&&!desired)listener.onStatus("inactive",0)}}}
 }
 private fun configurationChanged(){
  if(disposed.get())return
  val g=generation.incrementAndGet()
  main.post{if(!disposed.get())listener.onConfigurationChanged()}
  execute{timer?.cancel(false);detach(true);paused=false;retryAt=0;failures=0;supported=false;resync=true;stateDirty=true;if(current(g))schedule(g,50)}
 }
 /** Reconnect hints preserve rate-limit deadlines and authentication pauses. */
 fun networkChanged(){val g=generation.get();execute{if(current(g)&&!paused){stateDirty=true;resync=true;if(!reading.get())schedule(g,0)}}}
 fun refresh(){val g=generation.get();execute{
  if(!current(g)||paused)return@execute
  if(SystemClock.elapsedRealtime()<retryAt){schedule(g,retryAt-SystemClock.elapsedRealtime());return@execute}
  try{
   if(session==null)drive(g)
   val s=session?:run{if(current(g)&&!paused)deliver(g){listener.onInvalidated("all")};return@execute}
   if(!current(g))return@execute
   // The server coalesces refresh and enforces source authentication/backoff.
   request(s.credentials,"/v1/live/refresh",JSONObject())
   stateDirty=true;deliver(g){listener.onInvalidated("manual")};schedule(g,0)
  }catch(e:Failure){if(e.code!=404&&e.code!=501)failed(g,e)else deliver(g){listener.onInvalidated("all")}}catch(_:Exception){failed(g,Failure(0))}
 }}
 private fun schedule(g:Long,delay:Long){if(!current(g)||paused)return;timer?.cancel(false);val wait=maxOf(delay,retryAt-SystemClock.elapsedRealtime(),0);timer=control.schedule({drive(g)},wait,TimeUnit.MILLISECONDS)}
 private fun request(pair:Pair<String,String>,path:String,body:JSONObject?=null):JSONObject{
  val c=URL(pair.first+path).openConnection()as HttpURLConnection
  try{
   c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=10000;c.setRequestProperty("Authorization","Bearer ${pair.second}")
   if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}}
   if(c.responseCode !in 200..299)throw Failure(c.responseCode,c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1,86400)?.times(1000)?:0)
   val input=c.inputStream;val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192)
   input.use{while(true){val count=it.read(buffer);if(count<0)break;if(out.size()+count>1048576)throw IOException("Response exceeds limit");out.write(buffer,0,count)}}
   return JSONObject(String(out.toByteArray(),Charsets.UTF_8))
  }finally{c.disconnect()}
 }
 private fun activity(s:Session,active:Boolean){request(s.credentials,"/v1/live/activity",JSONObject().put("clientId",clientId).put("active",active));s.beat=SystemClock.elapsedRealtime()}
 private fun drive(g:Long){
  if(!current(g)||paused)return
  if(SystemClock.elapsedRealtime()<retryAt){schedule(g,retryAt-SystemClock.elapsedRealtime());return}
  try{
   var s=session
   if(s==null){
    publish(g,"connecting")
    val pair=try{credentials()}catch(_:Exception){failed(g,Failure(401));return};if(pair==null){supported=false;publish(g,"not_configured");return}
    val value=try{request(pair,"/v1/live/state")}catch(e:Failure){if(e.code==404||e.code==501){supported=false;publish(g,"unsupported");return};throw e}
    if(value.optInt("protocol")!=1||!value.has("cursor")||value.getLong("cursor")<0){supported=false;publish(g,"unsupported");return}
    if(!current(g))return
    s=Session(pair,value.getLong("cursor"));session=s;s.stateAt=SystemClock.elapsedRealtime();supported=true;stateDirty=false
    deliver(g){listener.onState(value)}
   }
   if(!current(g))return
   val at=SystemClock.elapsedRealtime()
   if(s.beat==0L||at-s.beat>=30000)activity(s,true)
   if(!current(g))return
   if(s.cursor<0||stateDirty||at-s.stateAt>=30000){
    val value=request(s.credentials,"/v1/live/state");if(value.optInt("protocol")!=1||value.optLong("cursor",-1)<0)throw IOException("Invalid state")
    if(!current(g))return
    if(s.cursor<0)s.cursor=value.getLong("cursor")
    s.stateAt=SystemClock.elapsedRealtime();stateDirty=false;deliver(g){listener.onState(value)}
   }
   if(sourcePending.isNotEmpty()){val pending=sourcePending.toList();sourcePending.clear();deliver(g){pending.forEach{listener.onChange("source",it)}}}
   if(resync){resync=false;deliver(g){listener.onInvalidated("all")}}
   startStream(g,s)
   schedule(g,if(reading.get())minOf(30000-(SystemClock.elapsedRealtime()-s.beat),30000-(SystemClock.elapsedRealtime()-s.stateAt)).coerceAtLeast(500)else 1000)
  }catch(e:Failure){failed(g,e)}catch(_:java.security.GeneralSecurityException){failed(g,Failure(401))}catch(_:Exception){failed(g,Failure(0))}
 }
 private fun stopStream(){streamEpoch.incrementAndGet();val c=synchronized(streamLock){connection.also{connection=null}};if(c!=null&&!cancellation.isShutdown)cancellation.execute{c.disconnect()}}
 private fun detach(notify:Boolean){val old=session;session=null;sourcePending.clear();stopStream();if(notify&&old!=null&&!paused)try{activity(old,false)}catch(_:Exception){}}
 private fun failed(g:Long,error:Failure){
  if(!current(g))return
  stopStream();resync=true;stateDirty=true
  if(error.code==401||error.code==403){paused=true;session=null;publish(g,"auth_required");return}
  if(error.code==409)session?.cursor=-1
  failures=(failures+1).coerceAtMost(7);val delay=maxOf(error.delay,(1000L shl(failures-1)).coerceAtMost(60000))
  retryAt=maxOf(retryAt,SystemClock.elapsedRealtime()+delay);publish(g,"backoff");schedule(g,delay)
 }
 private fun startStream(g:Long,s:Session){
  if(!current(g)||!reading.compareAndSet(false,true))return
  val epoch=streamEpoch.get()
  stream.execute{
   var c:HttpURLConnection?=null;var error:Failure?=null
   try{
    if(!current(g))return@execute
    c=URL(s.credentials.first+"/v1/live/events?cursor="+s.cursor).openConnection()as HttpURLConnection
    synchronized(streamLock){if(!current(g)||streamEpoch.get()!=epoch)return@execute;connection=c}
    c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=30000;c.setRequestProperty("Authorization","Bearer ${s.credentials.second}");c.setRequestProperty("Accept","text/event-stream");c.setRequestProperty("Last-Event-ID",s.cursor.toString())
    if(c.responseCode !in 200..299)throw Failure(c.responseCode,c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1,86400)?.times(1000)?:0)
    if(!c.contentType.orEmpty().startsWith("text/event-stream"))throw IOException("Invalid event stream")
    execute{if(current(g)&&session===s){publish(g,"live")}}
    val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
    BufferedReader(InputStreamReader(c.inputStream,decoder)).use{reader->
     var event="";var id="";val data=StringBuilder()
     while(current(g)){
      val line=readLine(reader)?:break
      if(line.isEmpty()){
       if(data.isNotEmpty()){
        val value=JSONObject(data.toString())
        execute{if(current(g)&&session===s)failures=0}
        when(event){
         "change"->{val cursor=id.toLongOrNull()?:throw IOException("Invalid event cursor");val resource=value.optString("resource");if(cursor<0||value.optLong("cursor",-1)!=cursor||resource !in listOf("office","agenda","chat","email","source")||value.optString("type") !in listOf("invalidated","resync.required"))throw IOException("Invalid change")
          if(cursor>s.cursor){s.cursor=cursor;if(resource=="source"){execute{if(current(g)){sourcePending.add(value.optString("connection").takeIf{it.isNotEmpty()});stateDirty=true;schedule(g,100)}}}else deliver(g){listener.onChange(if(value.optString("type")=="resync.required")"all" else resource,value.optString("connection").takeIf{it.isNotEmpty()})}}
         }
         "heartbeat"->{val cursor=value.optLong("cursor",-1);if(cursor<0)throw IOException("Invalid heartbeat");if(cursor>s.cursor){s.cursor=cursor;deliver(g){listener.onInvalidated("all")}}}
         "resync"->throw Failure(409)
         else->throw IOException("Unknown event type")
        }
       }
       event="";id="";data.setLength(0);continue
      }
      if(line.startsWith(":"))continue
      val colon=line.indexOf(':');val key=if(colon<0)line else line.substring(0,colon);val value=if(colon<0)""else line.substring(colon+1).removePrefix(" ")
      when(key){"event"->event=value;"id"->id=value;"data"->{if(data.isNotEmpty())data.append('\n');data.append(value)}}
      if(data.length>262144||id.length>128||event.length>64)throw IOException("Event exceeds limit")
     }
    }
    if(current(g))throw IOException("Event stream ended")
   }catch(e:Failure){error=e}catch(_:Exception){error=Failure(0)}finally{
    synchronized(streamLock){if(connection===c)connection=null};c?.disconnect();reading.set(false)
    execute{if(current(g)&&session===s&&streamEpoch.get()==epoch){val failure=error;if(failure!=null)failed(g,failure)else schedule(g,100)}else if(desired&&!disposed.get()&&!paused&&session!=null){schedule(generation.get(),0)}}
   }
  }
 }
 private fun readLine(reader:BufferedReader):String?{val out=StringBuilder();while(true){val value=reader.read();if(value<0)return if(out.isEmpty())null else out.toString().trimEnd('\r');if(value==10)return out.toString().trimEnd('\r');if(out.length>=262144)throw IOException("Line exceeds limit");out.append(value.toChar())}}
 override fun close(){
  if(!disposed.compareAndSet(false,true))return
  desired=false;generation.incrementAndGet();preferences.unregisterOnSharedPreferenceChangeListener(prefListener)
  execute{timer?.cancel(false);detach(true);control.shutdown();stream.shutdownNow();cancellation.shutdown()}
 }
}
