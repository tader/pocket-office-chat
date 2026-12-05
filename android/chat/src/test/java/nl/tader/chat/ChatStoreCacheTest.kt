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

 @Test fun unreadSnapshotPreservesForcedStateAndOtherWritersInvalidateAfterCommit(){
  store.receive("a",JSONArray().put(JSONObject().put("id","r1").put("text","Hello").put("created",1)))
  assertEquals(1,store.unread("a"));val before=store.unreadRevision()
  ChatStore(RuntimeEnvironment.getApplication()).use{other->other.markRead("a",true)}
  assertTrue(store.unreadRevision()>before);assertTrue(store.isForcedUnread("a"));assertEquals(-1,store.unreadCounts()["a"])
  store.markRead("a");assertEquals(0,store.unread("a"));assertFalse(store.isForcedUnread("a"))
 }
 @Test fun failedReceiveDoesNotAdvanceUnreadRevisionAndWakesSuspendedReaders(){
  val before=store.unreadRevision();var notifications=0;val observer:()->Unit={notifications++};store.observeUnread(observer)
  try{try{store.receive("a",JSONArray().put(JSONObject().put("text","Missing id")));fail("Accepted malformed receive")}catch(_:org.json.JSONException){}
   assertEquals(before,store.unreadRevision());assertEquals(1,notifications)
   store.receive("a",JSONArray());assertEquals(2,notifications)
  }finally{store.removeUnreadObserver(observer)}
 }

 @Test fun agentReadPredicateDoesNotAdvanceWatermarkForOutgoingOnlyHistory(){
  store.receive("a",JSONArray().put(JSONObject().put("id","own").put("text","Sent").put("created",20).put("isOwn",true)))
  assertFalse(store.markReadIfUnread("a"))
  store.receive("a",JSONArray().put(JSONObject().put("id","incoming").put("text","Earlier incoming").put("created",10)))
  assertEquals(1,store.unread("a"));assertTrue(store.markReadIfUnread("a"));assertEquals(0,store.unread("a"))
 }
 @Test fun bindingGateDoesNotAdoptPopulatedDataForAnotherServer(){
  val context=RuntimeEnvironment.getApplication() as android.content.Context
  try{UnreadDatabaseBinding.read(context,"",store);fail("Unconfigured legacy data adopted")}catch(_:IllegalArgumentException){}
  try{UnreadDatabaseBinding.read(context,"server-one",store);fail("Unverified populated legacy data adopted")}catch(_:IllegalArgumentException){}
  val key=java.security.MessageDigest.getInstance("SHA-256").digest("server-one".toByteArray()).joinToString(""){"%02x".format(it.toInt()and 255)}
  context.getSharedPreferences("chat-unread-binding",0).edit().putString("owner",key).commit()
  assertNotNull(UnreadDatabaseBinding.read(context,"server-one",store))
  try{UnreadDatabaseBinding.read(context,"server-two",store);fail("Old account data relabeled")}catch(_:IllegalArgumentException){}
 }
 @Test fun observerSeesOnlyCommittedReadableState(){
  val other=ChatStore(RuntimeEnvironment.getApplication());var observed:Int?=null
  val observer:()->Unit={assertTrue(store.unreadSnapshotRevision()>=0);observed=other.unread("a")}
  store.observeUnread(observer)
  try{store.receive("a",JSONArray().put(JSONObject().put("id","new").put("text","New").put("created",10)));assertEquals(1,observed)}finally{store.removeUnreadObserver(observer);other.close()}
 }

 @Test fun orphanUnreadRowsCannotBeAdoptedAsAnEmptyDatabase(){
  val context=RuntimeEnvironment.getApplication() as android.content.Context
  context.getSharedPreferences("chat-unread-binding",0).edit().clear().commit()
  ChatStore(context,"orphan-unread.sqlite").use{orphan->
   orphan.receive("orphan",JSONArray().put(JSONObject().put("id","orphan-message").put("text","Private").put("created",1)))
   assertTrue(orphan.conversations().isEmpty());assertTrue(orphan.hasStoredChatData())
   try{UnreadDatabaseBinding.read(context,"new-server",orphan);fail("Orphan data adopted")}catch(_:IllegalArgumentException){}
  }
 }

}
