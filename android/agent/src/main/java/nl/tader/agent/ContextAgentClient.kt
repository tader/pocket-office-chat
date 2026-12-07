package nl.tader.agent

import org.json.JSONObject

/** Own-server context extension for the Hermes adapter. Core's popup consumes typed operations.
 * Other providers do not acquire this capability unless they implement its explicit contract.
 */
interface AgentContextExtension {
 fun sessions(binding:String,offset:Int):JSONObject
 fun create(binding:String,body:JSONObject):JSONObject
 fun session(binding:String,id:String):JSONObject
 fun send(binding:String,id:String,body:JSONObject):JSONObject
 fun proposals(binding:String,id:String):JSONObject
 fun cancelProposal(binding:String,id:String):JSONObject
 fun confirmProposal(binding:String,id:String,body:JSONObject):JSONObject
 fun proposalResult(binding:String,id:String,body:JSONObject):JSONObject
 fun reconcile(binding:String,operation:String):JSONObject
}

fun AgentProviderRegistry.contextExtension(
 io:AgentIo,capabilities:JSONObject,source:AgentSource
):AgentContextExtension? {
 val provider=find(source)?:return null
 if(AgentCapability.CONTEXT !in provider.capabilities(capabilities,source))return null
 return provider.context(io,source)
}

internal class HermesContextExtension(private val io:AgentIo):AgentContextExtension {
 override fun sessions(binding:String,offset:Int):JSONObject {require(offset>=0);return io.request(binding,"/v1/context-agent/sessions?offset=$offset")}
 override fun create(binding:String,body:JSONObject)=io.request(binding,"/v1/context-agent/sessions",body)
 override fun session(binding:String,id:String)=io.request(binding,"/v1/context-agent/sessions/${agentSegment(id)}")
 override fun send(binding:String,id:String,body:JSONObject)=io.request(binding,"/v1/context-agent/sessions/${agentSegment(id)}/runs",body)
 override fun proposals(binding:String,id:String)=io.request(binding,"/v1/context-agent/sessions/${agentSegment(id)}/proposals?limit=50")
 override fun cancelProposal(binding:String,id:String)=io.request(binding,"/v1/context-agent/proposals/${agentSegment(id)}/cancel",JSONObject())
 override fun confirmProposal(binding:String,id:String,body:JSONObject)=io.request(binding,"/v1/context-agent/proposals/${agentSegment(id)}/confirm",body)
 override fun proposalResult(binding:String,id:String,body:JSONObject)=io.request(binding,"/v1/context-agent/proposals/${agentSegment(id)}/result",body)
 override fun reconcile(binding:String,operation:String)=io.request(binding,"/v1/agents/actions/${agentSegment(operation)}?reconcile=true")
}
