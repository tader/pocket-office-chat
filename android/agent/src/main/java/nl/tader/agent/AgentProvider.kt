package nl.tader.agent

import org.json.JSONObject

/** Opaque provider/source/session identity. Display labels never participate in ownership. */
data class AgentSessionIdentity(val provider:String,val source:String,val session:String)
enum class AgentCapability { SESSIONS,HISTORY,SEND,CANCEL,STREAM,EVENTS,PROFILES,APPROVALS,QUESTIONS,UNREAD,RECEIPTS,CONTEXT }
sealed class AgentQuery {
 data class Sessions(val offset:Int=0,val limit:Int=50):AgentQuery()
 data object Profiles:AgentQuery()
 data class Session(val id:String):AgentQuery()
 data class History(val session:String,val offset:Int=0,val limit:Int=100):AgentQuery()
 data class Runs(val session:String,val offset:Int=0,val limit:Int=50):AgentQuery()
 data class Run(val id:String,val refresh:Boolean=false):AgentQuery()
 data class Events(val run:String,val after:Long,val limit:Int=100):AgentQuery()
}
/** Normalized record envelopes use id/sourceId/sessionId, history page/data and runs/events.
 * Implementations own wire parsing, capability negotiation and all provider route construction.
 * Unknown/unsupported optional features fail closed, never fall back to another provider.
 */
interface AgentProvider {
 val id:String
 val transport:String
 fun capabilities(server:JSONObject,source:AgentSource):Set<AgentCapability>
 fun read(io:AgentIo,binding:String,source:AgentSource,query:AgentQuery,cancel:AgentCancellation=AgentCancellation()):JSONObject
 fun action(io:AgentIo,binding:String,source:AgentSource,kind:String,target:String,body:JSONObject):JSONObject
 fun reconcile(io:AgentIo,binding:String,source:AgentSource,operation:String):JSONObject
 fun stream(io:AgentIo,binding:String,source:AgentSource,run:String,after:Long,cancel:AgentCancellation,gapAck:String?,receive:(AgentFrame)->Unit)
}
class AgentProviderRegistry(providers:List<AgentProvider>) {
 private val entries=providers.associateBy{it.transport}
 init{require(entries.size==providers.size&&providers.map{it.id}.distinct().size==providers.size)}
 fun find(source:AgentSource)=entries[source.raw.optString("transport")]
 fun require(source:AgentSource)=find(source)?:throw AgentFailure(code="agent_provider_unsupported")
 companion object{val DEFAULT=AgentProviderRegistry(listOf(HermesProvider()))}
}

/** Current own-server Hermes protocol adapter. No external gateway URL/token is accepted. */
class HermesProvider:AgentProvider {
 override val id="hermes"
 override val transport="hermes-rest-v1"
 override fun capabilities(server:JSONObject,source:AgentSource):Set<AgentCapability> = if(server.optInt("hermesProtocol")==1&&source.providerId==id)AgentCapability.entries.filter{it!=AgentCapability.CONTEXT||server.optInt("contextAgentProtocol")==1}.toSet() else emptySet()
 override fun read(io:AgentIo,binding:String,source:AgentSource,query:AgentQuery,cancel:AgentCancellation):JSONObject {
  require(source.providerId==id)
  fun segment(s:String)=agentSegment(s)
  val route=when(query){
   is AgentQuery.Sessions->{require(query.offset>=0&&query.limit in 1..100);"/v1/agents/sources/${segment(source.id)}/sessions?offset=${query.offset}&limit=${query.limit}"}
   AgentQuery.Profiles->"/v1/agents/sources/${segment(source.id)}/profiles"
   is AgentQuery.Session->"/v1/agents/sessions/${segment(query.id)}"
   is AgentQuery.History->{require(query.offset>=0&&query.limit in 1..100);"/v1/agents/sessions/${segment(query.session)}/history?offset=${query.offset}&limit=${query.limit}"}
   is AgentQuery.Runs->{require(query.offset>=0&&query.limit in 1..100);"/v1/agents/sessions/${segment(query.session)}/runs?offset=${query.offset}&limit=${query.limit}"}
   is AgentQuery.Run->"/v1/agents/runs/${segment(query.id)}"+if(query.refresh)"?refresh=true"else ""
   is AgentQuery.Events->{require(query.after>=0&&query.limit in 1..100);"/v1/agents/runs/${segment(query.run)}/events?after=${query.after}&limit=${query.limit}"}
  }
  return io.request(binding,route,cancel=cancel)
 }
 override fun action(io:AgentIo,binding:String,source:AgentSource,kind:String,target:String,body:JSONObject):JSONObject {
  require(source.providerId==id)
  val route=when(kind){"session.create"->"/v1/agents/sources/${agentSegment(source.id)}/sessions";"run.create"->"/v1/agents/sessions/${agentSegment(target)}/runs";"stop","approval","clarify"->"/v1/agents/runs/${agentSegment(target)}/actions";else->throw AgentFailure(code="agent_capability_unsupported")}
  return io.request(binding,route,body)
 }
 override fun reconcile(io:AgentIo,binding:String,source:AgentSource,operation:String)=io.request(binding,"/v1/agents/actions/${agentSegment(operation)}?reconcile=true")
 override fun stream(io:AgentIo,binding:String,source:AgentSource,run:String,after:Long,cancel:AgentCancellation,gapAck:String?,receive:(AgentFrame)->Unit)=io.stream(binding,run,after,cancel,gapAck,receive)
}
