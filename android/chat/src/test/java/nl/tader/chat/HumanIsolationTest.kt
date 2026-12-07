package nl.tader.chat

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class HumanIsolationTest {
 @Test fun humanRuntimeCannotLoadAgentImplementations(){for(name in listOf("AgentWorkspace","AgentTransport","AgentUnreadMonitor","AgentStore")){try{Class.forName("nl.tader.agent.$name");fail("Agent implementation bundled with human Chat")}catch(_:ClassNotFoundException){}}}
 @Test fun agentRowsCannotEnterHumanServerInventory(){ChatStore(RuntimeEnvironment.getApplication(),"human-isolation.sqlite").use{store->val row=JSONObject().put("id","agent").put("title","Synthetic agent").put("kind","agent").put("sourceLabel","Fixture");try{store.put(row);fail("Agent conversation accepted")}catch(_:IllegalArgumentException){};assertTrue(store.conversations().isEmpty());assertTrue(store.pending().isEmpty())}}
 @Test fun brokerMappingRejectsOfficeAgentAndArbitraryRoutes(){for(path in listOf("/v1/sync","/v1/agents/sessions","https://other.invalid/v1/chat/sources","/v1/chat/conversations/c/interrupt")){try{humanRequest(path,null);fail("Non-human route accepted")}catch(_:IllegalStateException){}catch(_:IllegalArgumentException){}}}
}
