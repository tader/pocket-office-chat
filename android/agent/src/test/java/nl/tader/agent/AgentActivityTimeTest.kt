package nl.tader.agent
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class AgentActivityTimeTest {
 @Test fun recentUsesAuthoritativeTimeRatherThanAlphabeticOrFetchOrder(){
  val alpha=JSONObject().put("title","Alpha").put("activityAtMillis",1000)
  val zebra=JSONObject().put("title","Zebra")
  val messages=listOf(JSONObject().put("timestamp",7.25))
  assertEquals(7250,agentActivityMillis(zebra,messages))
  assertTrue(agentActivityMillis(zebra,messages)>agentActivityMillis(alpha,emptyList()))
  assertEquals(0,agentActivityMillis(JSONObject().put("fetched",9999999),listOf(JSONObject().put("timestamp","unknown"))))
 }
}
