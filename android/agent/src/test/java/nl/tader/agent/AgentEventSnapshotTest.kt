package nl.tader.agent
import nl.tader.chat.*

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class AgentEventSnapshotTest {
 @Test fun readsSuccessivePagesAndRejectsNonAdvancingCursor(){
  var broken=false;val paths=mutableListOf<String>()
  val io=object:AgentIo{
   override fun binding()="binding"
   override fun configured()=true
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}
   override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject{
    paths+=path;val first=path.contains("after=0&");val cursor=if(first)1 else 2
    val event=JSONObject().put("seq",cursor-1).put("run_id","native").put("event","tool.started")
    return JSONObject().put("events",JSONArray().put(JSONObject().put("cursor",cursor).put("seq",cursor-1).put("event",event))).put("cursor",if(broken)0 else cursor).put("hasMore",first)
   }
  }
  val run=JSONObject().put("id","run").put("remoteRunId","native")
  val source=AgentSource("source","Agent","profile","connection","backend",true,true,JSONObject().put("transport","hermes-rest-v1"))
  val provider=HermesProvider()
  fun snapshot()=readAgentEventSnapshot(run){after->provider.read(io,"binding",source,AgentQuery.Events(run.getString("id"),after))}
  val result=snapshot();assertEquals(2,result.events.size);assertEquals(2L,result.cursor);assertFalse(result.incomplete);assertTrue(paths.last().contains("after=1&"))
  broken=true;try{snapshot();fail("accepted a non-advancing cursor")}catch(_:IllegalArgumentException){}
 }
}
