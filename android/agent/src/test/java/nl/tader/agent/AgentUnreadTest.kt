package nl.tader.agent
import nl.tader.chat.*

import org.robolectric.RuntimeEnvironment
import android.content.Context
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@org.robolectric.annotation.Config(sdk=[28])
@RunWith(RobolectricTestRunner::class)
class AgentUnreadTest {
 @Test fun checkpointSurvivesRestartAndIsScoped(){
  val context=RuntimeEnvironment.getApplication()
  context.getSharedPreferences("agent-unread",0).edit().clear().commit()
  val a=AgentUnread(context);a.observe("source-a","session",setOf("old"));assertFalse(a.hasUnread("source-a","session"))
  a.observe("source-a","session",setOf("old","new"));assertTrue(AgentUnread(context).hasUnread("source-a","session"));assertFalse(a.hasUnread("source-b","session"))
  a.markRead("source-a","session",setOf("old","new"));a.observe("source-a","session",setOf("old","new"));assertFalse(a.hasUnread("source-a","session"))
  a.observe("source-a","session",setOf("new","later"));assertTrue(a.hasUnread("source-a","session"))
 }
 @Test fun onlyVisibleAssistantMessagesProduceMessageIdentities(){
  val rows=listOf(org.json.JSONObject().put("id",1).put("role","user").put("content","hello"),org.json.JSONObject().put("id",2).put("role","assistant").put("content","answer"),org.json.JSONObject().put("id",3).put("role","assistant").put("display_kind","reasoning").put("content","private"),org.json.JSONObject().put("id",4).put("role","tool").put("content","output"))
  assertEquals(setOf("message:2"),agentUnreadIdentities(rows,emptyList(),1000))
 }

 @Test fun initialAttentionRequestIsNotSilentlyRead(){
  val context=RuntimeEnvironment.getApplication();context.getSharedPreferences("agent-unread",0).edit().clear().commit()
  val unread=AgentUnread(context);unread.observe("scope","session",setOf("message:old","control:approval"))
  assertTrue(unread.hasUnread("scope","session"));unread.markRead("scope","session",setOf("message:old","control:approval"));assertFalse(unread.hasUnread("scope","session"))
 }

 @Test fun markingDisplayedActivityReadDoesNotClearNewerArrivals(){
  val context=RuntimeEnvironment.getApplication();context.getSharedPreferences("agent-unread",0).edit().clear().commit()
  val unread=AgentUnread(context);unread.observe("scope","session",setOf("message:old"));unread.observe("scope","session",setOf("message:old","message:first"))
  val displayed=setOf("message:old","message:first");unread.observe("scope","session",displayed+"message:later")
  unread.markRead("scope","session",displayed);assertTrue(unread.hasUnread("scope","session"))
  assertEquals(setOf("message:later"),unread.pending("scope","session"))
  unread.markRead("scope","session",setOf("message:later"));assertFalse(unread.hasUnread("scope","session"))
 }

 @Test fun scanRejectsOfflineAndWrongSessionAndRefreshesActiveRun(){
  val source=AgentSource("s","Agent","p","c","b",true,true,org.json.JSONObject().put("transport","hermes-rest-v1"))
  val conversation=Conversation("session","Agent","Agent","agent",false,"",sourceId="s")
  var offline=false;var wrong=false;var runFailure=false;val paths=mutableListOf<String>()
  val io=object:AgentIo {
   override fun binding()="binding"
   override fun configured()=true
   override fun request(binding:String,path:String,body:org.json.JSONObject?,cancel:AgentCancellation):org.json.JSONObject {
    paths+=path
    return when {
     path.contains("history?")->org.json.JSONObject().put("sessionId","session").put("offline",offline).put("page",org.json.JSONObject().put("data",org.json.JSONArray().put(org.json.JSONObject().put("id",1).put("role","assistant").put("content","answer"))))
     path.contains("/runs/")->if(runFailure) throw IllegalStateException("fixture offline") else org.json.JSONObject().put("id","r").put("sessionId","session").put("status","running")
     else->org.json.JSONObject().put("id",if(wrong)"other" else "session").put("sourceId","s").put("runs",org.json.JSONArray().put(org.json.JSONObject().put("id","r").put("status","running")))
    }
   }
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}
  }
  assertEquals(setOf("message:1"),HermesProvider().unread(io,"binding",source,conversation.id,AgentCancellation()));assertTrue(paths.any{it.endsWith("?refresh=true")})
  offline=true;try{HermesProvider().unread(io,"binding",source,conversation.id,AgentCancellation());fail("offline snapshot accepted")}catch(_:IllegalArgumentException){}
  offline=false;wrong=true;try{HermesProvider().unread(io,"binding",source,conversation.id,AgentCancellation());fail("wrong session accepted")}catch(_:IllegalArgumentException){}
  wrong=false;runFailure=true;try{HermesProvider().unread(io,"binding",source,conversation.id,AgentCancellation());fail("partial control snapshot accepted")}catch(_:IllegalStateException){}
 }

 @Test fun scanFollowsRunPagesBeforeDeterminingAttention(){
  val source=AgentSource("s","Agent","p","c","b",true,true,org.json.JSONObject().put("transport","hermes-rest-v1"));val c=Conversation("session","Agent","Agent","agent",false,"",sourceId="s")
  val paths=mutableListOf<String>();var failPage=false
  val io=object:AgentIo{
   override fun binding()="binding";override fun configured()=true
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}
   override fun request(binding:String,path:String,body:org.json.JSONObject?,cancel:AgentCancellation):org.json.JSONObject{
    paths+=path
    return when{
     path.contains("history?")->org.json.JSONObject().put("sessionId","session").put("page",org.json.JSONObject().put("data",org.json.JSONArray()))
     path.contains("/runs?")->if(failPage)throw IllegalStateException("page failed") else org.json.JSONObject().put("sessionId","session").put("runs",org.json.JSONArray().put(org.json.JSONObject().put("id","older").put("status","running")))
     path.contains("/runs/")->org.json.JSONObject().put("id","older").put("sessionId","session").put("status","running")
     else->org.json.JSONObject().put("id","session").put("sourceId","s").put("runs",org.json.JSONArray()).put("nextRunOffset",50)
    }
   }
  }
  HermesProvider().unread(io,"binding",source,c.id,AgentCancellation());assertTrue(paths.any{it.contains("/runs?offset=50")});assertTrue(paths.any{it.contains("/runs/older?refresh=true")})
  failPage=true;try{HermesProvider().unread(io,"binding",source,c.id,AgentCancellation());fail("incomplete run list accepted")}catch(_:IllegalStateException){}
 }

 @Test fun missingSourceIsDiscoveredWithoutOpeningChatAndCancellationDoesNotSave(){
  val context=RuntimeEnvironment.getApplication();context.deleteDatabase("unread-source-test.sqlite")
  val raw=org.json.JSONObject().put("id","s").put("kind","agent").put("transport","hermes-rest-v1").put("profile","p").put("connectionId","c").put("backendId","b").put("enabled",true).put("canSend",true)
  val conversation=Conversation("session","Agent","Agent","agent",false,"",sourceId="s");var cancelResponse=false
  val io=object:AgentIo{
   override fun binding()="binding";override fun configured()=true
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}
   override fun request(binding:String,path:String,body:org.json.JSONObject?,cancel:AgentCancellation):org.json.JSONObject{assertEquals("/v1/chat/sources",path);if(cancelResponse)cancel.cancel();return org.json.JSONObject().put("sources",org.json.JSONArray().put(raw))}
  }
  try{AgentStore(context,"unread-source-test.sqlite").use{store->
   cancelResponse=true;assertTrue(unreadSources(io,"binding",listOf(conversation),store,AgentCancellation()){true}.isEmpty())
   cancelResponse=false;assertEquals(setOf("hermes\u0000s"),unreadSources(io,"binding",listOf(conversation),store,AgentCancellation()){true}.keys)
   assertTrue(store.bindSession("binding","session",store.sources("binding").single().scope("binding")))
  }}finally{context.deleteDatabase("unread-source-test.sqlite")}
 }

 @Test fun questionTakesPriorityOverUnreadReply(){
  val context=RuntimeEnvironment.getApplication();context.getSharedPreferences("agent-unread",0).edit().clear().commit()
  val unread=AgentUnread(context);unread.observe("scope","session",setOf("message:old"));unread.observe("scope","session",setOf("message:old","message:new"));assertEquals(-1,unread.badge("scope","session"))
  unread.observe("scope","session",setOf("message:old","message:new","control:question"));assertEquals(-2,unread.badge("scope","session"))
  unread.markRead("scope","session",setOf("control:question"));assertEquals(-1,unread.badge("scope","session"))
  assertTrue(unreadLabel("Example",-2).startsWith("!"));assertTrue(unreadDescription("Example",-2).contains("attention"))
 }

 @Test fun resolvedControlClearsAttentionButKeepsUnreadReply(){
  val context=RuntimeEnvironment.getApplication();context.getSharedPreferences("agent-unread",0).edit().clear().commit()
  val unread=AgentUnread(context);unread.observe("scope","session",setOf("message:old"))
  unread.observe("scope","session",setOf("message:old","message:new","control:question"));assertEquals(-2,unread.badge("scope","session"))
  unread.observe("scope","session",setOf("message:old","message:new"));assertEquals(-1,unread.badge("scope","session"))
  unread.observe("scope","session",setOf("message:old","message:new","control:question"));assertEquals(-2,unread.badge("scope","session"))
 }

 @Test fun readBadgeChangesImmediatelyAndIsPersistedOffTheUiThread(){
  val context=RuntimeEnvironment.getApplication();context.deleteDatabase("chat-agents.sqlite");context.getSharedPreferences("agent-unread",0).edit().clear().commit()
  val binding=AgentTransport(context).binding();val raw=org.json.JSONObject().put("id","s").put("kind","agent").put("transport","hermes-rest-v1").put("profile","p").put("connectionId","c").put("backendId","b").put("enabled",true).put("canSend",true)
  val source=AgentSource.parse(raw)!!;AgentStore(context).use{it.putSource(binding,source)}
  val unread=AgentUnread(context);val scope=source.scope(binding);unread.observe(scope,"session",setOf("old"));unread.observe(scope,"session",setOf("old","new"))
  val monitor=AgentUnreadMonitor;fun set(name:String,value:Any?){monitor.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(monitor,value)}
  set("context",context);set("currentBinding",binding);set("active",true);val qualified="\u0000s\u0000session";set("badges",mapOf(qualified to -1));set("identities",mapOf(qualified to setOf("old","new")))
  var shown=99;val listener:(Map<String,Int>,Map<String,Set<String>>)->Unit={badges,_->shown=badges[qualified]?:0}
  try{
   monitor.observe(listener);assertEquals(-1,shown);monitor.markRead(Conversation("session","Agent","Agent","agent",false,"",sourceId="s"),setOf("old","new"))
   val immediate=monitor.javaClass.getDeclaredField("badges").apply{isAccessible=true}.get(monitor) as Map<*,*>;assertEquals(0,immediate[qualified])
   val worker=monitor.javaClass.getDeclaredField("worker").apply{isAccessible=true}.get(monitor) as java.util.concurrent.ExecutorService;worker.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS)
   org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(0,shown);assertFalse(unread.hasUnread(scope,"session"))
  }finally{monitor.remove(listener);monitor.stop();context.deleteDatabase("chat-agents.sqlite")}
 }

 @Test fun missingSourceRestoresBadgeAndDoesNotRetryContinuously(){
  val context=RuntimeEnvironment.getApplication();context.deleteDatabase("chat-agents.sqlite")
  val binding=AgentTransport(context).binding();val monitor=AgentUnreadMonitor
  fun set(name:String,value:Any?){monitor.javaClass.getDeclaredField(name).apply{isAccessible=true}.set(monitor,value)}
  set("context",context);set("currentBinding",binding);set("active",true);set("badges",mapOf("\u0000no-such-source\u0000missing" to -1));set("identities",emptyMap<String,Set<String>>())
  var errors=0;val failure:()->Unit={errors++};monitor.observeReadErrors(failure)
  val conversation=Conversation("missing","Agent","Agent","agent",false,"",sourceId="no-such-source")
  val worker=monitor.javaClass.getDeclaredField("worker").apply{isAccessible=true}.get(monitor) as java.util.concurrent.ExecutorService
  try{
   monitor.markRead(conversation,setOf("message:1"));worker.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
   val badges=monitor.javaClass.getDeclaredField("badges").apply{isAccessible=true}.get(monitor) as Map<*,*>;assertEquals(-1,badges["\u0000no-such-source\u0000missing"]);assertEquals(1,errors)
   monitor.markRead(conversation,setOf("message:1"));worker.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();assertEquals(1,errors)
  }finally{monitor.removeReadErrors(failure);monitor.stop();context.deleteDatabase("chat-agents.sqlite")}
 }

 @Test fun cancelledForegroundScanStopsBeforeNextNetworkRead(){
  val source=AgentSource("s","Agent","p","c","b",true,true,org.json.JSONObject().put("transport","hermes-rest-v1"));val conversation=Conversation("session","Agent","Agent","agent",false,"",sourceId="s")
  val cancel=AgentCancellation();val paths=mutableListOf<String>()
  val io=object:AgentIo{
   override fun binding()="binding";override fun configured()=true
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}
   override fun request(binding:String,path:String,body:org.json.JSONObject?,cancel:AgentCancellation):org.json.JSONObject{paths+=path;cancel.cancel();return org.json.JSONObject().put("sessionId","session").put("page",org.json.JSONObject().put("data",org.json.JSONArray()))}
  }
  try{HermesProvider().unread(io,"binding",source,conversation.id,cancel);fail("cancelled scan continued")}catch(e:AgentFailure){assertEquals("agent_cancelled",e.code)}
  assertEquals(1,paths.size);assertTrue(paths.single().contains("history?"))
 }

}
