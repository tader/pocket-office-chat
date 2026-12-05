package nl.tader.chat

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ConversationActivityTest {
 @Test fun sourceTimestampAndLoadedHistoryAreRetainedAcrossRefresh(){
  val context=RuntimeEnvironment.getApplication();val name="activity-fixture.sqlite";context.deleteDatabase(name)
  ChatStore(context,name).use{store->
   fun row()=JSONObject().put("id","one").put("title","Example").put("sourceLabel","WhatsApp").put("kind","human")
   store.put(row().put("updatedAt","2026-11-07T20:35:05.000Z"))
   assertEquals(1794083705000L,store.lastActivity()["one"])
   assertFalse("unloaded history remains unknown",store.knownHistory().contains("one"))
   store.put(row());assertEquals(1794083705000L,store.lastActivity()["one"])
   store.receive("one",JSONArray());assertTrue("empty but loaded history is known",store.knownHistory().contains("one"))
   store.remove("one");assertFalse(store.knownHistory().contains("one"))
  };context.deleteDatabase(name)
 }
}
