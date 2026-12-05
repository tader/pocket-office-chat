package nl.tader.chat

import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ChatStoreCacheTest{
 private lateinit var store:ChatStore
 @Before fun setup(){store=ChatStore(RuntimeEnvironment.getApplication());store.put("a","Alpha","Teams/Werk","human")}
 @After fun cleanup(){store.close()}
 @Test fun directorySnapshotIsReusedAndOtherWritersInvalidateIt(){
  val first=store.conversations();repeat(20){assertSame(first,store.conversations());assertEquals("Alpha",store.conversation("a")?.title)}
  ChatStore(RuntimeEnvironment.getApplication()).use{it.put("a","Nieuwe naam","Teams/Werk","human")}
  assertNotSame(first,store.conversations());assertEquals("Nieuwe naam",store.conversation("a")?.title)
 }
 @Test fun malformedBatchRollsBackAndDoesNotReplaceExistingCache(){
  val before=store.conversations();val rows=JSONArray().put(JSONObject().put("id","b").put("title","Beta").put("sourceLabel","Signal").put("kind","human")).put(JSONObject().put("id","broken"))
  try{store.putAll(rows);fail("Malformed batch accepted")}catch(_:org.json.JSONException){}
  assertNull(store.conversation("b"));assertSame(before,store.conversations())
 }
 @Test fun unchangedHistoryKeepsItsSnapshotAndChangedContentInvalidatesIt(){
  val row=JSONObject().put("id","remote").put("text","Hallo").put("created",1)
  store.receive("a",JSONArray().put(row));val before=store.messages("a");assertSame(before,store.messages("a"))
  store.receive("a",JSONArray().put(row));assertSame(before,store.messages("a"))
  store.receive("a",JSONArray().put(JSONObject(row.toString()).put("text","Bijgewerkt")))
  assertNotSame(before,store.messages("a"));assertEquals("Bijgewerkt",store.messages("a").single().getString("text"))
 }
 @Test fun reactionsSurviveRefreshAndInvalidateTheCachedMessage(){
  val row=JSONObject().put("id","reaction-message").put("text","Hallo").put("created",1)
  store.receive("a",JSONArray().put(row));val before=store.messages("a")
  val reactions=JSONArray().put(JSONObject().put("emoji","👍").put("count",2).put("me",true))
  store.receive("a",JSONArray().put(JSONObject(row.toString()).put("reactions",reactions)))
  val changed=store.messages("a");assertNotSame(before,changed);assertEquals(2,JSONArray(changed.single().getString("reactions")).getJSONObject(0).getInt("count"))
  store.receive("a",JSONArray().put(row));assertEquals(reactions.toString(),store.messages("a").single().getString("reactions"))
  store.receive("a",JSONArray().put(JSONObject(row.toString()).put("reactions",JSONArray())));assertEquals("[]",store.messages("a").single().getString("reactions"))
 }
 @Test fun localAndRemoteEchoStayDeduplicatedWithCachedHistory(){
  val op=store.queue("a","Test");store.messages("a")
  val reactions=JSONArray().put(JSONObject().put("emoji","👍").put("count",1).put("me",true))
  store.receive("a",JSONArray().put(JSONObject().put("id","echo").put("text","Test").put("created",2).put("isOwn",true).put("reactions",reactions)))
  store.state(op,"accepted","echo");val messages=store.messages("a");assertEquals(1,messages.size);assertEquals(op,messages.single().getString("id"));assertEquals(reactions.toString(),messages.single().getString("reactions"))
 }
 @Test fun failedReservationRemainsReadableButNeverEntersTheOutbox(){
  store.saveFailed("a","Recoverable message","root","reply","failed-op",42);store.close();store=ChatStore(RuntimeEnvironment.getApplication())
  val failed=store.messages("a","root").single();assertEquals("Recoverable message",failed.getString("text"));assertEquals("local_save_failed",failed.getString("uiStatus"));assertTrue(store.pending().none{it.optString("opId")=="failed-op"})
  val queued=store.queue("a","Already queued",op="existing-op");store.saveFailed("a","Do not replace", "", "", queued,43);assertEquals("Already queued",store.pending().single{it.optString("opId")==queued}.getString("text"))
 }
 @Test fun metadataRefreshPreservesPinsAndInvalidatesCachedPermissions(){
  store.pin(store.conversation("a")!!)
  store.putAll(JSONArray().put(JSONObject().put("id","a").put("title","Alpha").put("sourceLabel","Teams/Werk").put("kind","human").put("enabled",false).put("canSend",false)))
  val result=store.conversation("a")!!;assertTrue(result.pinned);assertFalse(result.enabled);assertFalse(result.canSend)
 }

 @Test fun nameOnlyRefreshUpdatesCachedSenderWithoutDuplicatingMessage(){
  val row=JSONObject().put("id","name-refresh").put("text","Hello").put("created",1).put("author","123@lid").put("isOwn",false)
  store.receive("a",JSONArray().put(row));val before=store.messages("a")
  store.receive("a",JSONArray().put(JSONObject(row.toString()).put("author","Saved contact")))
  val after=store.messages("a");assertEquals(1,after.size);assertNotSame(before,after)
  assertEquals("Van: Saved contact",after.single().getString("state"));assertEquals("Hello",after.single().getString("text"))
 }

}
