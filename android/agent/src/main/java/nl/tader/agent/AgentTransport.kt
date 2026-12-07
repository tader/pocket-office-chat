package nl.tader.agent
import nl.tader.chat.*

import android.content.Context
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.CodingErrorAction
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class AgentCancellation{
 @Volatile var cancelled=false;private set
 private var connection:HttpURLConnection?=null
 @Synchronized internal fun attach(c:HttpURLConnection){if(cancelled){c.disconnect();throw AgentFailure(code="agent_cancelled")};connection=c}
 @Synchronized internal fun detach(c:HttpURLConnection){if(connection===c)connection=null}
 fun cancel(){val c=synchronized(this){cancelled=true;connection.also{connection=null}};if(c!=null)disconnect.execute{c.disconnect()}}
 private companion object{val disconnect=Executors.newSingleThreadExecutor()}
}
interface AgentIo{
 fun binding():String
 fun configured():Boolean
 fun request(binding:String,path:String,body:JSONObject?=null,cancel:AgentCancellation=AgentCancellation()):JSONObject
 fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit)
 /** Backward-compatible seam for fixtures; production transport sends the reviewed gap token. */
 fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,gapAck:String?,frame:(AgentFrame)->Unit){stream(binding,run,after,cancel,frame)}
}
/** Own-server/device credentials only; gateway/provider URLs and credentials are never inputs. */
class AgentTransport(context:Context):AgentIo{
 private val prefs=context.getSharedPreferences("chat-server",0)
 private fun settings():Map<String,*>{return prefs.all}
 private fun identity(s:Map<String,*>)=agentHash(listOf(s["url"],s["token"],s["iv"]).joinToString("\u0000"))
 override fun binding()=identity(settings())
 override fun configured()=settings().let{(it["url"]as?String).orEmpty().isNotBlank()&&(it["token"]as?String).orEmpty().isNotBlank()}
 private fun credentials(expected:String):Pair<String,String>{
  val s=settings();if(identity(s)!=expected)throw AgentFailure(code="agent_binding_changed")
  val base=(s["url"]as?String).orEmpty();if(base.isBlank())throw AgentFailure(code="agent_not_configured")
  val u=URL(base);require((u.protocol=="https"||u.protocol=="http"&&u.host in listOf("127.0.0.1","localhost"))&&u.userInfo==null&&u.query==null&&u.ref==null)
  try{
   val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)};val key=ks.getKey("pocket-server",null)as?SecretKey?:throw AgentFailure(401,"agent_device_credentials_unavailable")
   val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key,GCMParameterSpec(128,Base64.decode(s["iv"]as String,Base64.NO_WRAP)))
   return base.trimEnd('/') to String(cipher.doFinal(Base64.decode(s["token"]as String,Base64.NO_WRAP)),Charsets.UTF_8)
  }catch(e:AgentFailure){throw e}catch(_:Exception){throw AgentFailure(401,"agent_device_credentials_unavailable")}
 }
 private fun connect(binding:String,path:String,cancel:AgentCancellation):HttpURLConnection{
  if(cancel.cancelled)throw AgentFailure(code="agent_cancelled");val (base,token)=credentials(binding)
  require(path.startsWith("/v1/agents/")||path.startsWith("/v1/context-agent/")||path=="/v1/chat/sources"||path=="/v1/capabilities");require(!path.contains("\r")&&!path.contains("\n"))
  return(URL(base+path).openConnection()as HttpURLConnection).apply{instanceFollowRedirects=false;connectTimeout=10000;readTimeout=30000;setRequestProperty("Authorization","Bearer $token");setRequestProperty("Cache-Control","no-store");cancel.attach(this)}
 }
 override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject{
  var c:HttpURLConnection?=null
  try{c=connect(binding,path,cancel);if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json");val bytes=body.toString().toByteArray(Charsets.UTF_8);c.setFixedLengthStreamingMode(bytes.size);c.outputStream.use{it.write(bytes)}}
   if(c.responseCode !in 200..299)throw failure(c)
   val out=java.io.ByteArrayOutputStream();c.inputStream.use{input->val b=ByteArray(8192);while(true){val n=input.read(b);if(n<0)break;if(out.size()+n>16*1024*1024)throw AgentFailure(code="agent_response_too_large");out.write(b,0,n)}}
   return JSONObject(String(out.toByteArray(),Charsets.UTF_8))
  }catch(e:AgentFailure){throw e}catch(_:Exception){throw AgentFailure(code=if(cancel.cancelled)"agent_cancelled"else "agent_connection_failed")}finally{c?.let{cancel.detach(it);it.disconnect()}}
 }
 private fun failure(c:HttpURLConnection):AgentFailure{
  val raw=try{c.errorStream?.use{val b=ByteArray(8192);val n=it.read(b);if(n>0)String(b,0,n,Charsets.UTF_8)else ""}.orEmpty()}catch(_:Exception){""}
  val parsed=try{JSONObject(raw)}catch(_:Exception){null};val code=parsed?.optJSONObject("error")?.optString("code").orEmpty().takeIf{it.matches(Regex("[a-zA-Z0-9_.-]{1,96}"))} ?: raw.trim().takeIf{it=="stale_capture"}
  return AgentFailure(c.responseCode,code?:"agent_http_${c.responseCode}",maxOf(parsed?.optLong("retryAfterMs",0)?.coerceIn(0,86400000)?:0,c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1,86400)?.times(1000)?:0))
 }
 override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit)=stream(binding,run,after,cancel,null,frame)
 override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,gapAck:String?,frame:(AgentFrame)->Unit){
  var c:HttpURLConnection?=null
  try{c=connect(binding,"/v1/agents/runs/${agentSegment(run)}/stream?after=$after"+(gapAck?.let{"&gapAck="+java.net.URLEncoder.encode(it,"UTF-8")}?:""),cancel);c.setRequestProperty("Accept","text/event-stream");c.setRequestProperty("Last-Event-ID",after.toString());if(c.responseCode !in 200..299)throw failure(c);if(!c.contentType.orEmpty().startsWith("text/event-stream"))throw AgentFailure(code="agent_invalid_stream")
   val decoder=Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
   BufferedReader(InputStreamReader(c.inputStream,decoder)).use{AgentSse.read(it,{cancel.cancelled},frame)}
  }catch(e:AgentFailure){throw e}catch(_:Exception){throw AgentFailure(code=if(cancel.cancelled)"agent_cancelled"else "agent_stream_disconnected")}finally{c?.let{cancel.detach(it);it.disconnect()}}
 }
}
object AgentSse{
 fun read(reader:java.io.Reader,cancelled:()->Boolean={false},receive:(AgentFrame)->Unit){
  var kind="";var id="";val data=StringBuilder();val line=StringBuilder();var previousCR=false
  fun process(){val text=line.toString();line.setLength(0)
   if(text.isEmpty()){
    if(data.isNotEmpty()){
     val value=JSONObject(data.toString());val cursor=id.takeIf{it.isNotEmpty()}?.toLongOrNull()
     require(kind in listOf("agent.event","heartbeat","resync")){"invalid_agent_event_type"}
     if(kind=="agent.event")require(cursor!=null&&cursor>0&&value.getLong("cursor")==cursor){"invalid_delivery_cursor"}
     receive(AgentFrame(kind,cursor,value))
    };kind="";id="";data.setLength(0)
   }else if(!text.startsWith(":")){val split=text.indexOf(':');val field=if(split<0)text else text.substring(0,split);val value=if(split<0)""else text.substring(split+1).removePrefix(" ");when(field){"event"->kind=value;"id"->id=value;"data"->{if(data.isNotEmpty())data.append('\n');data.append(value)}};require(data.length<=262144&&id.length<=128&&kind.length<=64){"agent_frame_too_large"}}
  }
  while(!cancelled()){val n=reader.read();if(n<0)break;val c=n.toChar();if(previousCR&&c=='\n'){previousCR=false;continue};previousCR=false;if(c=='\r'||c=='\n'){process();previousCR=c=='\r'}else{require(line.length<262144){"agent_line_too_large"};line.append(c)}}
  // EOF with an incomplete frame is never acknowledged.
 }
}

/** Exactly one local dispatch attempt; recovery is receipt GET, never another POST/UUID. */
class AgentActions(private val store:AgentStore,private val io:AgentIo,private val providers:AgentProviderRegistry=AgentProviderRegistry.DEFAULT){
 fun dispatch(binding:String,source:AgentSource,kind:String,target:String,body:JSONObject,claim:String?=null,draftTarget:String?=null,draftRevision:Long?=null):AgentDispatch = dispatch(binding,source,kind,target,"provider:${source.providerId}:$kind",body,claim,draftTarget,draftRevision)
 fun dispatch(binding:String,source:AgentSource,kind:String,target:String,path:String,body:JSONObject,claim:String?=null,draftTarget:String?=null,draftRevision:Long?=null):AgentDispatch{
  providers.require(source)
  require(source.enabled&&source.canSend){"agent_read_only"};require(io.binding()==binding){"agent_binding_changed"}
  val scope=source.scope(binding);val reservation=store.reserve(scope,source.id,kind,target,path,JSONObject(body.toString()),claim,draftTarget,draftRevision)
  if(!reservation.fresh){reservation.action.receipt?.let{project(scope,reservation.action,it)};return AgentDispatch(reservation.action)}
  val a=reservation.action
  try{val receipt=providers.require(source).action(io,binding,source,a.kind,a.target,JSONObject(a.body.toString()));validate(a,receipt);store.receipt(scope,a.opId,receipt);project(scope,a,receipt);return AgentDispatch(store.action(scope,a.opId)!!)}
  catch(e:Exception){return AgentDispatch(store.action(scope,a.opId)!!,e as?AgentFailure?:AgentFailure(code="agent_uncertain_reply"))}
 }
 fun reconcile(binding:String,source:AgentSource,op:String):AgentDispatch{
  require(io.binding()==binding){"agent_binding_changed"};val scope=source.scope(binding);val a=store.action(scope,op)?:error("unknown_action")
  if(a.status!="uncertain"){a.receipt?.let{project(scope,a,it)};return AgentDispatch(a)}
  return try{val r=providers.require(source).reconcile(io,binding,source,op);validate(a,r);store.receipt(scope,op,r);project(scope,a,r);AgentDispatch(store.action(scope,op)!!)}catch(e:Exception){AgentDispatch(a,e as?AgentFailure?:AgentFailure(code="agent_uncertain_reply"))}
 }
 fun answer(binding:String,source:AgentSource,control:AgentControl,answer:String="",choice:String="",draftRevision:Long?=null):AgentDispatch{
  val scope=source.scope(binding);val run=store.run(scope,control.runId)?:error("unknown_agent_run")
  require(AgentControl.current(run,System.currentTimeMillis(),run.optLong("clientFetchedAt")).any{it.identity==control.identity}){"agent_prompt_stale"}
  val body=control.body(java.util.UUID.randomUUID().toString(),answer,choice)
  require(answer.toByteArray(Charsets.UTF_8).size<=65536){"agent_input_too_large"}
  return dispatch(binding,source,control.kind,control.runId,body,control.identity,"question:${control.identity}",draftRevision)
 }
 private fun project(scope:String,a:AgentAction,r:JSONObject){
  if(r.optString("status")!="accepted")return
  if(a.kind=="session.create"){
   val id=r.getString("sessionId");if(store.session(scope,id)!=null)return;store.putSession(scope,JSONObject().put("id",id).put("sourceId",a.sourceId).put("title",a.body.optString("title",r.optString("remoteSessionId",id))).put("remoteSessionId",r.getString("remoteSessionId")).put("canonicalSessionId",r.getString("remoteSessionId")))
  }else if(a.kind=="run.create"){
   val id=r.getString("runId");if(store.run(scope,id)==null)store.putRun(scope,a.target,JSONObject().put("id",id).put("sessionId",a.target).put("remoteRunId",r.getString("remoteRunId")).put("status","queued").put("streamState","pending").put("controls",org.json.JSONArray()))
  }
 }
 private fun validate(a:AgentAction,r:JSONObject){
  require(r.getString("opId")==a.opId&&r.getString("status")in listOf("accepted","rejected","uncertain"));if(r.has("kind"))require(r.getString("kind")==a.kind)
  if(r.optString("status")=="accepted"){
   if(a.kind=="session.create")require(listOf("sessionId","remoteSessionId").all{r.opt(it)is String&&r.getString(it).isNotBlank()})
   if(a.kind=="run.create")require(listOf("runId","remoteRunId","sessionId").all{r.opt(it)is String&&r.getString(it).isNotBlank()}&&r.getString("sessionId")==a.target)
  }
 }
}
