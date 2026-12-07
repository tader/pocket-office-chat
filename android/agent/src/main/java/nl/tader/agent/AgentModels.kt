package nl.tader.agent
import nl.tader.chat.*

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

internal fun agentHash(value:String)=MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it)}
internal fun agentCanonical(value:Any?):String=when(value){
 is JSONObject->value.keys().asSequence().toList().sorted().joinToString(",","{","}"){JSONObject.quote(it)+":"+agentCanonical(value.opt(it))}
 is JSONArray->(0 until value.length()).joinToString(",","[","]"){agentCanonical(value.opt(it))}
 null,JSONObject.NULL->"null"
 is String->JSONObject.quote(value)
 else->value.toString()
}
data class AgentSource(val id:String,val label:String,val profile:String,val connection:String,val backend:String,val enabled:Boolean,val canSend:Boolean,val raw:JSONObject){
 val providerId:String get()=if(raw.optString("transport")=="hermes-rest-v1")"hermes"else raw.optString("transport")
 fun scope(serverBinding:String)=agentHash(listOf(serverBinding,id,profile,connection,backend,raw.optString("transport")).joinToString("\u0000"))
 companion object{
  fun parse(v:JSONObject):AgentSource?{
   if(v.optString("kind")!="agent"||v.optString("transport").isBlank())return null
   val id=v.optString("id");val p=v.optString("profile");val c=v.optString("connectionId");val b=v.optString("backendId")
   if(id.isBlank()||id=="null"||v.optString("transport")=="hermes-rest-v1"&&listOf(p,c,b).any{it.isBlank()||it=="null"})return null
   return AgentSource(id,v.optString("label",id),p,c,b,v.optBoolean("enabled"),v.optBoolean("canSend"),JSONObject(v.toString()))
  }
 }
}
data class AgentControl(val runId:String,val kind:String,val requestId:String,val generation:Long?,val raw:JSONObject){
 val identity:String get()=listOf(runId,kind,requestId,generation?.toString()?:"legacy").joinToString("\u0000")
 fun body(opId:String,answer:String="",choice:String=""):JSONObject{
  require(kind in listOf("approval","clarify"));require(kind!="clarify"||answer.isNotBlank()&&generation!=null)
  require(kind!="approval"||choice in listOf("once","deny"))
  return JSONObject().put("opId",opId).put("kind",kind).put("requestId",requestId).apply{
   generation?.let{put("executionGeneration",it)}
   if(kind=="clarify")put("answer",answer)else put("choice",choice)
  }
 }
 companion object{
  fun current(run:JSONObject,now:Long,fetchedAt:Long):List<AgentControl>{
   if(now-fetchedAt !in 0..10000||run.optString("status") in listOf("completed","failed","cancelled","interrupted","unknown")||run.optString("streamState") in listOf("auth_required","paused","retired")||run.optBoolean("payloadRetired"))return emptyList()
   val f=run.optJSONObject("capabilities")?.optJSONObject("features")?:return emptyList()
   val controls=run.optJSONArray("controls")?:return emptyList();val id=run.optString("id");if(id.isBlank())return emptyList()
   return (0 until controls.length()).mapNotNull{n->
    val v=controls.optJSONObject(n)?:return@mapNotNull null;val kind=v.optString("kind");val request=v.optString("requestId")
    if(!v.optBoolean("available")||request.isBlank()||request=="null")return@mapNotNull null
    val generation=if(v.has("executionGeneration")){val number=v.opt("executionGeneration") as? Number?:return@mapNotNull null;val g=number.toLong();if(g<0||g>1000000||number.toDouble()!=g.toDouble())return@mapNotNull null;g}else null
    val expires=v.optDouble("expires_at",0.0);if(expires>0&&expires*1000<=now)return@mapNotNull null
    if(kind=="approval"&&f.optBoolean("run_approval_response")||kind=="clarify"&&generation!=null&&f.optBoolean("run_unknown_resolution"))AgentControl(id,kind,request,generation,JSONObject(v.toString()))else null
   }
  }
 }
}
data class AgentAction(val opId:String,val scope:String,val sourceId:String,val kind:String,val target:String,val path:String,val body:JSONObject,val status:String,val receipt:JSONObject?,val draftRevision:Long?=null)
data class AgentReservation(val action:AgentAction,val fresh:Boolean)
data class AgentDispatch(val action:AgentAction,val failure:AgentFailure?=null)
data class AgentFailure(val status:Int=0,val code:String="agent_connection_failed",val retryMillis:Long=0):java.io.IOException(code)
data class AgentFrame(val type:String,val id:Long?,val value:JSONObject)
internal fun agentSegment(value:String):String{require(value.isNotBlank()&&value.length<=255);return java.net.URLEncoder.encode(value,"UTF-8").replace("+","%20")}
