package nl.tader.agent

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class AgentProviderTest {
 private fun source(transport:String)=AgentSource.parse(JSONObject().put("id","same-source").put("kind","agent").put("transport",transport).put("profile","opaque-profile").put("connectionId","opaque-connection").put("backendId","opaque-backend").put("enabled",true).put("canSend",true))!!
 private class ReadOnlyFixture:AgentProvider {
  override val id="synthetic-v1";override val transport="synthetic-v1"
  override fun capabilities(server:JSONObject,source:AgentSource)=setOf(AgentCapability.SESSIONS,AgentCapability.HISTORY)
  override fun read(io:AgentIo,binding:String,source:AgentSource,query:AgentQuery,cancel:AgentCancellation)=when(query){is AgentQuery.Session->JSONObject().put("id",query.id).put("sourceId",source.id);else->JSONObject().put("page",JSONObject().put("data",org.json.JSONArray().put(JSONObject().put("id","message").put("role","assistant").put("content","Synthetic response"))))}
  override fun action(io:AgentIo,binding:String,source:AgentSource,kind:String,target:String,body:JSONObject):JSONObject=throw AgentFailure(code="agent_capability_unsupported")
  override fun reconcile(io:AgentIo,binding:String,source:AgentSource,operation:String):JSONObject=throw AgentFailure(code="agent_capability_unsupported")
  override fun stream(io:AgentIo,binding:String,source:AgentSource,run:String,after:Long,cancel:AgentCancellation,gapAck:String?,receive:(AgentFrame)->Unit)=throw AgentFailure(code="agent_capability_unsupported")
 }
 private val noNetwork=object:AgentIo {
  override fun binding()="fixture";override fun configured()=true
  override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject=error("Unexpected provider wire call")
  override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit)=error("Unexpected provider wire stream")
 }
 @Test fun equalRemoteIdsAreNamespacedByProviderAndStore(){
  val hermes=source("hermes-rest-v1");val second=source("synthetic-v1");assertNotEquals(hermes.scope("fixture"),second.scope("fixture"))
  AgentStore(RuntimeEnvironment.getApplication(),"providers.sqlite").use{store->for(s in listOf(hermes,second)){store.putSource("fixture",s);store.putSession(s.scope("fixture"),JSONObject().put("id","same-session"));assertTrue(store.bindSession("fixture","same-session",s.scope("fixture")))};assertEquals(2,store.conversations("fixture").map(::agentConversationKey).distinct().size)}
 }
 @Test fun readOnlySecondProviderNormalizesWithoutHermesFallback(){val s=source("synthetic-v1");val p=AgentProviderRegistry(listOf(HermesProvider(),ReadOnlyFixture())).require(s);assertFalse(AgentCapability.SEND in p.capabilities(JSONObject(),s));assertEquals("same-session",p.read(noNetwork,"fixture",s,AgentQuery.Session("same-session")).getString("id"));try{p.action(noNetwork,"fixture",s,"run.create","same-session",JSONObject());fail()}catch(e:AgentFailure){assertEquals("agent_capability_unsupported",e.code)}}
 @Test fun unknownProviderHasNoImplicitAdapter(){assertNull(AgentProviderRegistry.DEFAULT.find(source("unknown-v1")));try{AgentProviderRegistry.DEFAULT.require(source("unknown-v1"));fail()}catch(e:AgentFailure){assertEquals("agent_provider_unsupported",e.code)}}
}
