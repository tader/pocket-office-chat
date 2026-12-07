package nl.tader.agent
import nl.tader.chat.*

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Local checkpoints are scoped to the server-bound source and session. */
internal class AgentUnread(context:Context) {
 private val prefs=context.getSharedPreferences("agent-unread",Context.MODE_PRIVATE)
 private fun key(scope:String,session:String)=agentHash("$scope\u0000$session")
 private fun read(key:String):Set<String> = try { val a=JSONArray(prefs.getString(key,"[]"));(0 until a.length()).map{a.getString(it)}.toSet() } catch (_:Exception) { emptySet() }
 @Synchronized fun observe(scope:String,session:String,identities:Set<String>) {
  val k=key(scope,session);val current=identities.filter{it.isNotBlank()}.toSet()
  if(!prefs.contains("$k.seen")){val attention=current.filter{it.startsWith("control:")};prefs.edit().putString("$k.seen",JSONArray(current.sorted()).toString()).putString("$k.pending",JSONArray(attention.sorted()).toString()).apply();return}
  val seen=read("$k.seen");val pending=read("$k.pending").filter{!it.startsWith("control:")||it in current}.toSet()+(current-seen)
  val stillSeen=seen.filter{!it.startsWith("control:")||it in current}.toSet()+current
  prefs.edit().putString("$k.seen",JSONArray(stillSeen.sorted()).toString()).putString("$k.pending",JSONArray(pending.sorted()).toString()).apply()
 }
 /** -2 means an unread question/approval, -1 an unread reply, 0 no unread activity. */
 @Synchronized fun badge(scope:String,session:String):Int {val pending=read(key(scope,session)+".pending");return if(pending.any{it.startsWith("control:")})-2 else if(pending.isNotEmpty())-1 else 0}
 @Synchronized fun hasUnread(scope:String,session:String)=badge(scope,session)!=0
 @Synchronized fun pending(scope:String,session:String):Set<String> = read(key(scope,session)+".pending")
 @Synchronized fun markRead(scope:String,session:String,displayed:Set<String>){
  val k=key(scope,session)+".pending";val previous=read(k);val next=JSONArray((previous-displayed).sorted()).toString()
  if(!prefs.edit().putString(k,next).commit()){
   // SharedPreferences updates memory even when its disk write fails; restore that view too.
   prefs.edit().putString(k,JSONArray(previous.sorted()).toString()).apply()
   error("agent_read_state_save_failed")
  }
 }
}

/** Stable IDs for user-visible responses and actionable controls, not tool or reasoning traffic. */
internal fun agentUnreadIdentities(history:List<JSONObject>,runs:List<JSONObject>,now:Long):Set<String> {
 val messages=history.mapNotNull{m ->
  val id=m.opt("id")?.toString().orEmpty()
  if(id.isBlank()||id=="null"||m.optString("role")!="assistant"||m.optString("display_kind") in setOf("reasoning","thinking","analysis","internal_reasoning")||AgentProjection.visibleContent(m).isBlank()) null else "message:$id"
 }
 val controls=runs.flatMap{run->AgentControl.current(run,now,run.optLong("clientFetchedAt",now)).map{"control:"+agentHash(it.identity)}}
 return (messages+controls).toSet()
}
