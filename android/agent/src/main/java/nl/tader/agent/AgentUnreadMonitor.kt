package nl.tader.agent
import nl.tader.chat.*

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import nl.tader.toolkit.LiveUpdates
import java.util.concurrent.Executors

/** Scans only while the suite is foregrounded; a failed read never clears a badge. */
object AgentUnreadMonitor {
 private val main=Handler(Looper.getMainLooper())
 private val worker=Executors.newSingleThreadExecutor()
 private var scanIo:AgentIo?=null
 private var providers=AgentProviderRegistry.DEFAULT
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
 fun start(context:Context,providers:AgentProviderRegistry=AgentProviderRegistry.DEFAULT){
  start(context,providers,AgentTransport(context.applicationContext))
 }
 internal fun start(context:Context,providers:AgentProviderRegistry,io:AgentIo){
  if(active)return
  this.context=context.applicationContext;this.providers=providers;scanIo=io
  currentBinding="";active=true;generation++;main.post(timer)
 }
 fun stop(){active=false;generation++;scanCancellation?.cancel();scanCancellation=null;pendingReads.clear();failedReads.clear();scanIo=null;main.removeCallbacks(timer)}
 fun observe(listener:(Map<String,Int>,Map<String,Set<String>>)->Unit){listeners.add(listener);listener(badges,identities)}
 fun remove(listener:(Map<String,Int>,Map<String,Set<String>>)->Unit){listeners.remove(listener)}
 fun observeReadErrors(listener:()->Unit){readErrors.add(listener)}
 fun removeReadErrors(listener:()->Unit){readErrors.remove(listener)}
 fun scan(){
  val ctx=context?:return;if(!active||busy||LiveUpdates.authenticationBlocked)return
  val transport=scanIo?:AgentTransport(ctx);if(!transport.configured())return
  val binding=transport.binding();if(binding!=currentBinding){generation++;pendingReads.clear();failedReads.clear();currentBinding=binding;badges=emptyMap();identities=emptyMap();listeners.toList().forEach{it(badges,identities)}}
  val registry=providers;val epoch=generation;val cancellation=AgentCancellation();scanCancellation=cancellation;busy=true
  worker.execute{
   val unknown=mutableSetOf<String>();val results=mutableMapOf<String,Int>();val observed=mutableMapOf<String,Set<String>>()
   try{AgentStore(ctx).use{agents->
    val (conversations,unavailable)=agents.conversations(binding).partition{it.enabled}
    unknown.addAll(unavailable.map(::agentConversationKey))
    if(conversations.isEmpty())return@execute
    val capabilities=try{transport.request(binding,"/v1/capabilities",cancel=cancellation)}catch(_:Exception){return@execute}
    val sources=unreadSources(transport,binding,conversations,agents,cancellation){active&&epoch==generation&&transport.binding()==binding};val checkpoint=AgentUnread(ctx)
    for(c in conversations){
     if(!active||epoch!=generation||transport.binding()!=binding)break
     val source=sources[c.provider.ifEmpty{"hermes"}+"\u0000"+c.sourceId]?:run{unknown.add(agentConversationKey(c));null}
     if(source==null)continue
     val scope=source.scope(binding);if(!agents.bindSession(binding,c.id,scope)){unknown.add(agentConversationKey(c));continue}
     try{
      val ids=readAgentUnreadIdentities(transport,binding,c,source,cancellation,registry,capabilities)
      if(ids==null){unknown.add(agentConversationKey(c));continue}
      if(!active||epoch!=generation||transport.binding()!=binding)break
      checkpoint.observe(scope,c.id,ids);observed[agentConversationKey(c)]=checkpoint.pending(scope,c.id);results[agentConversationKey(c)]=if(ids.any{it.startsWith("control:")})-2 else checkpoint.badge(scope,c.id)
     }catch(_:Exception){}
    }
   }}finally{main.post{busy=false;if(scanCancellation===cancellation)scanCancellation=null;if(active&&epoch==generation&&binding==transport.binding()){failedReads.removeAll(observed.keys);badges=badges-unknown+results;identities=identities-unknown+observed;listeners.toList().forEach{it(badges,identities)}}}}
  }
 }
 fun markRead(c:Conversation,displayed:Set<String>){
  val ctx=context?:return;val transport=scanIo?:AgentTransport(ctx);val binding=transport.binding();if(!active||binding!=currentBinding||agentConversationKey(c) in failedReads||!pendingReads.add(agentConversationKey(c)))return
  val epoch=generation;val snapshot=displayed.toSet();val previous=badges[agentConversationKey(c)]?:0
  badges=badges+(agentConversationKey(c) to 0)
  // Post so the caller can finish its current layout/render before observers update.
  main.post{if(active&&epoch==generation&&binding==currentBinding)listeners.toList().forEach{it(badges,identities)}}
  worker.execute{
   var remaining:Int?=null;var remainingIds:Set<String>?=null
   try {
    if(active&&epoch==generation&&transport.binding()==binding){
     AgentStore(ctx).use{agents->agents.sources(binding).firstOrNull{it.id==c.sourceId&&(it.providerId==c.provider.ifEmpty{"hermes"})}?.let{source->val checkpoint=AgentUnread(ctx);val scope=source.scope(binding);if(agents.bindSession(binding,c.id,scope)){checkpoint.markRead(scope,c.id,snapshot);remaining=checkpoint.badge(scope,c.id);remainingIds=checkpoint.pending(scope,c.id)}}}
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

/** Null means the provider cannot establish unread state. */
internal fun readAgentUnreadIdentities(
 io:AgentIo,binding:String,c:Conversation,source:AgentSource,
 cancel:AgentCancellation=AgentCancellation(),providers:AgentProviderRegistry,capabilities:JSONObject
):Set<String>? {
 val provider=providers.find(source)?:return null
 if(AgentCapability.UNREAD !in provider.capabilities(capabilities,source))return null
 if(source.id!=c.sourceId||source.providerId!=c.provider.ifEmpty{"hermes"})return null
 return provider.unread(io,binding,source,c.id,cancel)
}
