package nl.tader.agent

import org.json.JSONObject

/** Own-server context extension for the Hermes adapter. Core's popup consumes typed operations.
 * Other providers do not acquire this capability unless they implement its explicit contract.
 */
class ContextAgentClient(private val io:AgentIo) {
 fun sessions(binding:String,offset:Int):JSONObject {require(offset>=0);return io.request(binding,"/v1/context-agent/sessions?offset=$offset")}
 fun create(binding:String,body:JSONObject)=io.request(binding,"/v1/context-agent/sessions",body)
 fun session(binding:String,id:String)=io.request(binding,"/v1/context-agent/sessions/${agentSegment(id)}")
 fun send(binding:String,id:String,body:JSONObject)=io.request(binding,"/v1/context-agent/sessions/${agentSegment(id)}/runs",body)
 fun proposals(binding:String,id:String)=io.request(binding,"/v1/context-agent/sessions/${agentSegment(id)}/proposals?limit=50")
 fun cancelProposal(binding:String,id:String)=io.request(binding,"/v1/context-agent/proposals/${agentSegment(id)}/cancel",JSONObject())
 fun confirmProposal(binding:String,id:String,body:JSONObject)=io.request(binding,"/v1/context-agent/proposals/${agentSegment(id)}/confirm",body)
 fun proposalResult(binding:String,id:String,body:JSONObject)=io.request(binding,"/v1/context-agent/proposals/${agentSegment(id)}/result",body)
 fun reconcile(binding:String,operation:String)=io.request(binding,"/v1/agents/actions/${agentSegment(operation)}?reconcile=true")
 fun history(binding:String,source:AgentSource,session:String,offset:Int)=provider(source).read(io,binding,source,AgentQuery.History(session,offset))
 fun runs(binding:String,source:AgentSource,session:String,offset:Int)=provider(source).read(io,binding,source,AgentQuery.Runs(session,offset))
 fun agentSession(binding:String,source:AgentSource,session:String)=provider(source).read(io,binding,source,AgentQuery.Session(session))
 fun run(binding:String,source:AgentSource,run:String)=provider(source).read(io,binding,source,AgentQuery.Run(run))
 private fun provider(source:AgentSource)=AgentProviderRegistry.DEFAULT.require(source)
}
