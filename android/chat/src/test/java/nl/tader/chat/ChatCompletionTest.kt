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
class ChatCompletionTest{
 private lateinit var store:ChatStore
 @Before fun setup(){store=ChatStore(RuntimeEnvironment.getApplication());store.put("a","Alpha","Source","human")}
 @After fun cleanup(){store.close()}
 private fun row(n:Int,thread:String="")=JSONObject().put("id","m$n").put("text","Message $n").put("created",n+1).put("threadId",thread)
 private fun response(ops:JSONArray,revision:Long=1)=JSONObject().put("receipts",JSONArray().apply{for(n in 0 until ops.length())put(JSONObject().put("opId",ops.getJSONObject(n).getString("opId")).put("status","accepted").put("revision",revision))}).put("changes",JSONArray().apply{for(n in 0 until ops.length())put(JSONObject(ops.getJSONObject(n).toString()).put("revision",revision))})
 @Test fun olderPagesRemainAccessibleAndThreadOutboxSurvivesReopen(){
  store.receive("a",JSONArray().apply{for(n in 0 until 180)put(row(n,if(n%2==0)"root"else "other"))})
  assertEquals(100,store.messages("a").size);assertEquals(180,store.messages("a",limit=200).size)
  assertEquals(90,store.messages("a","root",200).size)
  store.saveDraft(store.scope("a","root"),"thread draft",6);store.saveDraft("a","main draft",4)
  val op=store.queue("a","reply","root","m2");store.close();store=ChatStore(RuntimeEnvironment.getApplication())
  val pending=store.pending().single();assertEquals(op,pending.getString("opId"));assertEquals("root",pending.getString("threadId"));assertEquals("m2",pending.getString("replyToId"))
  assertEquals("main draft",store.draft("a").first);assertEquals("",store.draft(store.scope("a","root")).first)
 }
 @Test fun lostReplyRetriesIdenticalOperationAndNewIntentWaitsForItsReceipt(){
  store.pin(store.conversation("a")!!);val first=store.metadataOperations();assertEquals(first.toString(),store.metadataOperations().toString())
  store.pin(store.conversation("a")!!);assertEquals(first.toString(),store.metadataOperations().toString())
  store.applyMetadata(response(first));val next=store.metadataOperations().getJSONObject(0)
  assertFalse(next.getJSONObject("payload").getBoolean("value"));assertEquals(1,next.getLong("baseRevision"));assertNotEquals(first.getJSONObject(0).getString("opId"),next.getString("opId"))
 }
 @Test fun collectionsPinsAndReadStateCanBeAppliedToAnotherDatabase(){
  store.addCollection("Werk & privé");store.assign("a","Werk & privé",true);store.pin(store.conversation("a")!!);store.receive("a",JSONArray().put(row(1)));assertEquals(1,store.unread("a"));store.markRead("a");assertEquals(0,store.unread("a"))
  val ops=store.metadataOperations();store.applyMetadata(response(ops));assertEquals(0,store.metadataOperations().length())
  // Clear only the projections, retaining the remote records as a second device would receive them.
  val db=store.writableDatabase;db.execSQL("DELETE FROM collections");db.execSQL("DELETE FROM membership");db.execSQL("UPDATE conversations SET pinned=0");db.execSQL("DELETE FROM chat_meta")
  store.applyMetadata(response(ops));assertEquals(listOf("Werk & privé"),store.collections());assertTrue(store.belongs("a","Werk & privé"));assertTrue(store.conversation("a")!!.pinned);assertEquals(0,store.unread("a"))
  store.receive("a",JSONArray().put(row(5)));assertEquals(1,store.unread("a"));store.markRead("a",true);assertEquals(-1,store.unread("a"))
 }
 @Test fun conflictingPreferenceRebasesWithoutChangingThePendingIntent(){
  store.pin(store.conversation("a")!!);val op=store.metadataOperations().getJSONObject(0)
  store.applyMetadata(JSONObject().put("receipts",JSONArray().put(JSONObject().put("opId",op.getString("opId")).put("status","conflict").put("revision",3))))
  val retry=store.metadataOperations().getJSONObject(0);assertEquals(3,retry.getLong("baseRevision"));assertTrue(retry.getJSONObject("payload").getBoolean("value"));assertNotEquals(op.getString("opId"),retry.getString("opId"))
 }
 @Test fun versionFivePreferencesMigrateWithoutRecursiveDatabaseOpen(){
  store.pin(store.conversation("a")!!);store.addCollection("Work");store.assign("a","Work",true)
  store.writableDatabase.execSQL("DELETE FROM chat_meta");store.writableDatabase.version=5;store.close();store=ChatStore(RuntimeEnvironment.getApplication())
  assertEquals(3,store.metadataOperations().length());assertTrue(store.conversation("a")!!.pinned);assertTrue(store.belongs("a","Work"))
 }

 @Test fun foregroundPreferenceWriteDoesNotDeadlockABackgroundDirectoryTransaction(){
  val db=store.writableDatabase;val held=java.util.concurrent.CountDownLatch(1);val proceed=java.util.concurrent.CountDownLatch(1);val failures=java.util.concurrent.ConcurrentLinkedQueue<Throwable>()
  val writer=Thread{try{db.beginTransaction();try{held.countDown();proceed.await();store.put("b","Beta","Source","human");db.setTransactionSuccessful()}finally{db.endTransaction()}}catch(t:Throwable){failures.add(t)}}.apply{isDaemon=true;start()}
  assertTrue(held.await(2,java.util.concurrent.TimeUnit.SECONDS));val conversation=store.conversation("a")!!
  val pin=Thread{try{store.pin(conversation)}catch(t:Throwable){failures.add(t)}}.apply{isDaemon=true;start()}
  Thread.sleep(50);proceed.countDown();writer.join(3000);pin.join(3000);assertFalse("Directory writer deadlocked",writer.isAlive);assertFalse("Preference writer deadlocked",pin.isAlive);assertTrue(failures.toString(),failures.isEmpty());assertTrue(store.conversation("a")!!.pinned);assertNotNull(store.conversation("b"))
 }

}
