package nl.tader.agent
import nl.tader.chat.*

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import nl.tader.toolkit.LiveUpdates
import java.util.concurrent.Executors

/** Scans only while the suite is foregrounded; a failed read never clears a badge. */
object AgentUnreadMonitor {
 private val main=Handler(Looper.getMainLooper())
 private val worker=Executors.newSingleThreadExecutor()
 private var context:Context?=null
 @Volatile private var generation=0
 private var busy=false
 private var scanCancellation:AgentCancellation?=null
 @Volatile private var active=false
 private var currentBinding=""
 private var badges=emptyMap<String,Int>()
 private var identities=emptyMap<String,Set<String>>()
 private val pendingReads=mutableSetOf<String>()
 private val failedReads=mutableSetOf<String>()
 private val readErrors=mutableSetOf<()->Unit>()
 private val listeners=mutableSetOf<(Map<String,Int>,Map<String,Set<String>>)->Unit>()
 private val timer=object:Runnable{override fun run(){if(active){scan();main.postDelayed(this,15000)}}}
 fun start(context:Context){this.context=context.applicationContext;if(active)return;active=true;generation++;main.post(timer)}
 fun stop(){active=false;generation++;scanCancellation?.cancel();scanCancellation=null;pendingReads.clear();failedReads.clear();main.removeCallbacks(timer)}
 fun observe(listener:(Map<String,Int>,Map<String,Set<String>>)->Unit){listeners.add(listener);listener(badges,identities)}
 fun remove(listener:(Map<String,Int>,Map<String,Set<String>>)->Unit){listeners.remove(listener)}
 fun observeReadErrors(listener:()->Unit){readErrors.add(listener)}
 fun removeReadErrors(listener:()->Unit){readErrors.remove(listener)}
 fun scan(){
  val ctx=context?:return;if(!active||busy||LiveUpdates.authenticationBlocked)return
  val transport=AgentTransport(ctx);if(!transport.configured())return
  val binding=transport.binding();if(binding!=currentBinding){generation++;pendingReads.clear();failedReads.clear();currentBinding=binding;badges=emptyMap();identities=emptyMap();listeners.toList().forEach{it(badges,identities)}}
  val epoch=generation;val cancellation=AgentCancellation();scanCancellation=cancellation;busy=true
  worker.execute{
   val results=mutableMapOf<String,Int>();val observed=mutableMapOf<String,Set<String>>()
   try{AgentStore(ctx).use{agents->
    val conversations=agents.conversations(binding).filter{it.enabled}
    val sources=unreadSources(transport,binding,conversations,agents,cancellation){active&&epoch==generation&&transport.binding()==binding};val checkpoint=AgentUnread(ctx)
    for(c in conversations){
     if(!active||epoch!=generation||transport.binding()!=binding)break
     val source=sources[c.provider.ifEmpty{"hermes"}+"\u0000"+c.sourceId]?:continue;val scope=source.scope(binding);if(!agents.bindSession(binding,c.id,scope))continue;results[agentConversationKey(c)]=checkpoint.badge(scope,c.id)
     try{
      val ids=readAgentUnreadIdentities(transport,binding,c,source,cancellation)
      if(!active||epoch!=generation||transport.binding()!=binding)break
      checkpoint.observe(scope,c.id,ids);observed[agentConversationKey(c)]=checkpoint.pending(scope,c.id);results[agentConversationKey(c)]=if(ids.any{it.startsWith("control:")})-2 else checkpoint.badge(scope,c.id)
     }catch(_:Exception){}
    }
   }}finally{main.post{busy=false;if(scanCancellation===cancellation)scanCancellation=null;if(active&&epoch==generation&&binding==AgentTransport(ctx).binding()){failedReads.removeAll(observed.keys);badges=badges+results;identities=identities+observed;listeners.toList().forEach{it(badges,identities)}}}}
  }
 }
 fun markRead(c:Conversation,displayed:Set<String>){
  val ctx=context?:return;val binding=AgentTransport(ctx).binding();if(!active||binding!=currentBinding||agentConversationKey(c) in failedReads||!pendingReads.add(agentConversationKey(c)))return
  val epoch=generation;val snapshot=displayed.toSet();val previous=badges[agentConversationKey(c)]?:0
  badges=badges+(agentConversationKey(c) to 0)
  // Post so the caller can finish its current layout/render before observers update.
  main.post{if(active&&epoch==generation&&binding==currentBinding)listeners.toList().forEach{it(badges,identities)}}
  worker.execute{
   var remaining:Int?=null;var remainingIds:Set<String>?=null
   try {
    if(active&&epoch==generation&&AgentTransport(ctx).binding()==binding){
     AgentStore(ctx).use{agents->agents.sources(binding).firstOrNull{it.id==c.sourceId&&(c.provider.isEmpty()||it.providerId==c.provider)}?.let{source->val checkpoint=AgentUnread(ctx);val scope=source.scope(binding);if(agents.bindSession(binding,c.id,scope)){checkpoint.markRead(scope,c.id,snapshot);remaining=checkpoint.badge(scope,c.id);remainingIds=checkpoint.pending(scope,c.id)}}}
    }
   } catch (_:Exception) { /* Restore the last badge below. */ }
   main.post{
    if(epoch==generation)pendingReads.remove(agentConversationKey(c))
    if(active&&epoch==generation&&binding==currentBinding){
     if(remaining!=null){badges=badges+(agentConversationKey(c) to remaining!!);identities=identities+(agentConversationKey(c) to remainingIds.orEmpty())}
     else { failedReads.add(agentConversationKey(c)); if((badges[agentConversationKey(c)]?:0)==0)badges=badges+(agentConversationKey(c) to previous); readErrors.toList().forEach{it()} }
     listeners.toList().forEach{it(badges,identities)}
    }
   }
  }
 }

}

/** Discover missing sources without discarding cached sources on failed or cancelled reads. */
internal fun unreadSources(io:AgentIo,binding:String,conversations:List<Conversation>,store:AgentStore,cancel:AgentCancellation,valid:()->Boolean):Map<String,AgentSource>{
 var sources=store.sources(binding).associateBy{it.providerId+"\u0000"+it.id}
 if(conversations.any{(it.provider.ifEmpty{"hermes"}+"\u0000"+it.sourceId) !in sources})try{
  val inventory=io.request(binding,"/v1/chat/sources",cancel=cancel).getJSONArray("sources")
  if(!cancel.cancelled&&valid()){store.putSources(binding,inventory);sources=store.sources(binding).associateBy{it.providerId+"\u0000"+it.id}}
 }catch(_:Exception){} // Retry a missing source on a later scan.
 return sources
}

/** Read-only scan of one bound session. Cached offline history is never treated as a new observation. */
internal fun readAgentUnreadIdentities(io:AgentIo,binding:String,c:Conversation,source:AgentSource,cancel:AgentCancellation=AgentCancellation()):Set<String> {
 val provider=AgentProviderRegistry.DEFAULT.require(source)
 fun ensureActive(){if(cancel.cancelled)throw AgentFailure(code="agent_cancelled")}
 ensureActive()
 val page=provider.read(io,binding,source,AgentQuery.History(c.id),cancel)
 ensureActive()
 require(!page.optBoolean("offline")&&page.optString("sessionId",c.id)==c.id)
 val data=page.optJSONObject("page")?.optJSONArray("data")?:error("missing_history")
 val history=(0 until data.length()).mapNotNull{data.optJSONObject(it)}
 val session=provider.read(io,binding,source,AgentQuery.Session(c.id),cancel)
 ensureActive()
 require(session.optString("id")==c.id&&(!session.has("sourceId")||session.optString("sourceId")==source.id))
 val runs=mutableListOf<org.json.JSONObject>()
 val runIds=mutableSetOf<String>();val expectedCount=(session.opt("runCount") as? Number)?.toInt()
 fun addPage(page:JSONArray){for(i in 0 until page.length()){val row=page.optJSONObject(i)?:error("invalid_run_page");require(runIds.add(row.getString("id")));runs.add(row)}}
 addPage(session.optJSONArray("runs")?:error("missing_runs"))
 var next=(session.opt("nextRunOffset") as? Number)?.toInt()
 var previous=0;var pages=0
 while(next!=null){
  val offset=next;require(offset>previous&&++pages<=100);ensureActive()
  val page=provider.read(io,binding,source,AgentQuery.Runs(c.id,offset,100),cancel)
  ensureActive();require(page.optString("sessionId")==c.id);if(expectedCount!=null)require((page.opt("total") as? Number)?.toInt()==expectedCount);addPage(page.optJSONArray("runs")?:error("missing_runs"))
  previous=offset;next=(page.opt("nextOffset") as? Number)?.toInt()
 }
 if(expectedCount!=null)require(runs.size==expectedCount)
 val rows=runs.filter{it.optString("status") in listOf("queued","started","running")}.map{cached->
  ensureActive();val rid=cached.getString("id");val fresh=provider.read(io,binding,source,AgentQuery.Run(rid,true),cancel);ensureActive();require(fresh.optString("id")==rid&&fresh.optString("sessionId",c.id)==c.id);fresh
 }
 ensureActive();return agentUnreadIdentities(history,rows,System.currentTimeMillis())
}
