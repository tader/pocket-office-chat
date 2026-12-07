package nl.tader.agent
import nl.tader.chat.*

import android.app.AlertDialog
import android.os.Looper
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.io.StringReader
import java.util.UUID
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class AgentRecoveryTest {
 private lateinit var activity:EpocActivity
 private lateinit var store:AgentStore
 private lateinit var io:FakeIo
 private var view:AgentWorkspace?=null
 private val sourceJson get()=JSONObject().put("id","hermes").put("label","Bewaren").put("kind","agent").put("transport","hermes-rest-v1").put("connectionId","peer/core").put("backendId","one").put("profile","pda").put("enabled",true).put("canSend",true)
 private val source get()=AgentSource.parse(io.source)!!
 private val scope get()=source.scope(io.binding())
 private fun body()=JSONObject().put("opId",UUID.randomUUID().toString()).put("input","X")
 private fun receipt(b:JSONObject)=JSONObject().put("opId",b.getString("opId")).put("status","accepted").put("sessionId","A").put("runId","r").put("remoteRunId","native")
 private fun run(id:String="r",revision:Long=1)=JSONObject().put("id",id).put("sessionId","A").put("remoteRunId","native-$id").put("projectionRevision",revision).put("status","completed").put("streamState","settled")
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun field(name:String):Any?=AgentWorkspace::class.java.getDeclaredField(name).apply{isAccessible=true}.get(view)
 private fun set(name:String,value:Any?){AgentWorkspace::class.java.getDeclaredField(name).apply{isAccessible=true}.set(view,value)}
 private fun call(name:String){AgentWorkspace::class.java.getDeclaredMethod(name).apply{isAccessible=true}.invoke(view)}
 private fun drain(){repeat(6){(AgentWorkspace::class.java.getDeclaredField("drafts").apply{isAccessible=true}.get(null) as ExecutorService).submit{}.get(5,TimeUnit.SECONDS);(AgentWorkspace::class.java.getDeclaredField("work").apply{isAccessible=true}.get(null) as ExecutorService).submit{}.get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()}}
 private fun <T> background(block:()->T):T {val task=FutureTask<T>{block()};Thread(task).start();return task.get(5,TimeUnit.SECONDS)}
 private fun workspace(providers:AgentProviderRegistry=AgentProviderRegistry.DEFAULT):AgentWorkspace {val v=AgentWorkspace(activity,{}, {},io,store,providers=providers);view=v;activity.setContentView(v);v.visibility=View.VISIBLE;val root=View::class.java.getDeclaredMethod("getViewRootImpl").apply{isAccessible=true}.invoke(activity.window.decorView);org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowViewRootImpl>(root).callWindowFocusChanged(true);org.robolectric.util.ReflectionHelpers.setField(org.robolectric.util.ReflectionHelpers.getField<Any>(v,"mAttachInfo"),"mWindowVisibility",View.VISIBLE);AgentWorkspace::class.java.getDeclaredMethod("onWindowVisibilityChanged",Int::class.javaPrimitiveType).apply{isAccessible=true}.invoke(v,View.VISIBLE);drain();v.activate(Conversation("A","Opaque","Bewaren","agent",false,"",sourceId="hermes"));drain();return v}
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en");LiveUpdates.active=true;LiveUpdates.authenticationBlocked=false;store=AgentStore(activity,"agent-test-${UUID.randomUUID()}.sqlite");io=FakeIo();io.source=sourceJson}
 @After fun cleanup(){view?.visibility=View.GONE;PopupRegistry.active().reversed().forEach{it.dismiss()};drain();activity.finish();drain();store.close();LiveUpdates.active=false}
 inner class FakeIo:AgentIo {
  @Volatile var requestHook:((String,String,JSONObject?,AgentCancellation)->JSONObject?)?=null
  @Volatile var streamHook:((AgentCancellation,(AgentFrame)->Unit)->Unit)?=null
  var source=JSONObject();var binding="server-one";var lose=false;var postCount=0;var protocol=1;var gap=false;var resyncAgain=false;var pagedRuns=false;var sessionRuns=JSONArray();val acknowledgements=CopyOnWriteArrayList<String?>()
  val paths=CopyOnWriteArrayList<String>();var blocked:CountDownLatch?=null;var release:CountDownLatch?=null;var blockedCancel:AgentCancellation?=null
  override fun binding()=binding
  override fun configured()=true
  override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject {
   assertNotEquals("Network on UI thread",Looper.getMainLooper().thread,Thread.currentThread());paths+=path
   requestHook?.invoke(binding,path,body,cancel)?.let{return it}
   if(path=="/v1/agents/sessions/A"&&blocked!=null){blockedCancel=cancel;blocked!!.countDown();assertTrue(release!!.await(5,TimeUnit.SECONDS));blocked=null}
   if(cancel.cancelled)throw AgentFailure(code="agent_cancelled")
   if(body!=null){postCount++;if(lose)throw AgentFailure(code="lost_ack");return receipt(body)}
   return when {
    path=="/v1/capabilities"->JSONObject().put("hermesProtocol",protocol)
    path=="/v1/chat/sources"->JSONObject().put("sources",JSONArray().put(source))
    path.startsWith("/v1/agents/actions/")->receipt(JSONObject().put("opId",path.substringAfter("/actions/").substringBefore('?')))
    path.contains("/history?")->JSONObject().put("sessionId",path.substringAfter("/sessions/").substringBefore('/')).put("page",JSONObject().put("data",JSONArray().put(JSONObject().put("id",42).put("role","assistant").put("content","Bewaren native history"))).put("pagination",JSONObject().put("offset",0).put("returned",1)))
    path.contains("/events?")->JSONObject().put("events",JSONArray()).put("cursor",0).put("projectionRevision",1).put("gap",gap).put("gapAck",if(gap)"opaque-token" else JSONObject.NULL)
    path.contains("/runs?")->JSONObject().put("sessionId","A").put("runs",JSONArray().put(run(if(pagedRuns&&path.contains("offset=0"))"newest"else "old"))).put("nextOffset",if(pagedRuns&&path.contains("offset=0"))50 else JSONObject.NULL)
    path.startsWith("/v1/agents/runs/")->run(path.substringAfter("/runs/").substringBefore('?')).apply{if(gap){put("gap",true);put("gapAck","opaque-token");put("status","running");put("streamState","observing")}}
    else->JSONObject().put("id",path.substringAfterLast('/')).put("history",JSONObject()).put("runs",sessionRuns)
   }
  }
  override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}
  override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,gapAck:String?,frame:(AgentFrame)->Unit){acknowledgements+=gapAck;streamHook?.let{it(cancel,frame);return};if(resyncAgain)frame(AgentFrame("resync",null,JSONObject().put("gapAck","opaque-token")))}
 }
 @Test fun changingProviderDisablesOldSendAndKeepsItsDraft(){
  val secondJson=JSONObject(sourceJson.toString()).put("transport","fixture-reader")
  val second=AgentSource.parse(secondJson)!!
  val queries=CopyOnWriteArrayList<AgentQuery>()
  val capabilities=java.util.concurrent.atomic.AtomicReference(setOf(AgentCapability.SESSIONS,AgentCapability.HISTORY))
  val unsupported=java.util.concurrent.atomic.AtomicInteger()
  val loseEvents=java.util.concurrent.atomic.AtomicBoolean(false)
  fun unsupportedCall():Nothing { unsupported.incrementAndGet();error("Unsupported adapter call") }
  val reader=object:AgentProvider {
   override val id="fixture-reader"
   override val transport=id
   override fun capabilities(server:JSONObject,source:AgentSource)=capabilities.get()
   override fun read(io:AgentIo,binding:String,source:AgentSource,query:AgentQuery,cancel:AgentCancellation):JSONObject {
    queries+=query
    val required=when(query){
     is AgentQuery.Session->AgentCapability.SESSIONS
     is AgentQuery.History->AgentCapability.HISTORY
     is AgentQuery.Events,is AgentQuery.Run->AgentCapability.EVENTS
     else->unsupportedCall()
    }
    if(required !in capabilities.get())unsupportedCall()
    return when(query){
     is AgentQuery.Session->JSONObject().put("id",query.id).put("sourceId",source.id)
     is AgentQuery.History->JSONObject().put("sessionId",query.session).put("page",JSONObject().put("data",JSONArray()))
     is AgentQuery.Events->{if(loseEvents.get())capabilities.set(setOf(AgentCapability.HISTORY));JSONObject().put("gap",true).put("gapAck","fixture-gap")}
     is AgentQuery.Run->run(query.id).also { capabilities.set(setOf(AgentCapability.EVENTS)) }
     else->unsupportedCall()
    }
   }
   override fun action(io:AgentIo,binding:String,source:AgentSource,kind:String,target:String,body:JSONObject):JSONObject=unsupportedCall()
   override fun unread(io:AgentIo,binding:String,source:AgentSource,sessionId:String,cancel:AgentCancellation):Set<String>?=unsupportedCall()
   override fun reconcile(io:AgentIo,binding:String,source:AgentSource,operation:String):JSONObject=unsupportedCall()
   override fun stream(io:AgentIo,binding:String,source:AgentSource,run:String,after:Long,cancel:AgentCancellation,gapAck:String?,receive:(AgentFrame)->Unit)=unsupportedCall()
  }
  val registry=AgentProviderRegistry(listOf(HermesProvider(),reader))
  io.requestHook={_,path,_,_->if(path=="/v1/chat/sources")JSONObject().put("sources",JSONArray().put(sourceJson).put(secondJson))else null}
  val v=workspace(registry)
  val editor=field("input") as EditText
  assertTrue(editor.isEnabled)
  editor.setText("Hermes draft")
  val c=Conversation("A","Opaque","Reader","agent",false,"",sourceId=second.id,provider=second.providerId)
  v.activate(c.copy(provider="missing"))
  call("send")
  assertFalse(editor.isEnabled)
  assertEquals("",editor.text.toString())
  drain()
  assertEquals("Hermes draft",store.draft(scope,"A").first)
  val hermesReads=io.paths.toList()
  v.activate(c)
  drain()
  assertFalse(editor.isEnabled)
  assertTrue(queries.any{it is AgentQuery.History})
  capabilities.set(setOf(AgentCapability.HISTORY))
  val beforeRefresh=queries.size
  v.refresh()
  drain()
  assertTrue(queries.drop(beforeRefresh).any{it is AgentQuery.History})
  assertFalse(queries.drop(beforeRefresh).any{it is AgentQuery.Session})

  capabilities.set(setOf(AgentCapability.EVENTS,AgentCapability.HISTORY))
  val secondScope=second.scope(io.binding())
  store.putRun(secondScope,c.id,run().put("status","running").put("streamState","observing"))
  val beforeRecovery=queries.size
  call("snapshot")
  drainStreams()
  val recoveryQueries=queries.drop(beforeRecovery)
  assertTrue(recoveryQueries.any{it is AgentQuery.Events})
  assertTrue(recoveryQueries.any{it is AgentQuery.Run})
  assertFalse(recoveryQueries.any{it is AgentQuery.History})
  assertTrue(store.run(secondScope,"r")!!.optBoolean("clientGap"))
  assertTrue(store.run(secondScope,"r")!!.isNull("clientGapAck"))

  set("observationPaused",false);set("retryAt",0L)
  loseEvents.set(true);capabilities.set(setOf(AgentCapability.EVENTS,AgentCapability.HISTORY))
  store.putRun(secondScope,c.id,run("inverse").put("status","running").put("streamState","observing"));set("selectedRun","inverse")
  val beforeInverse=queries.size;call("snapshot");drainStreams()
  val inverse=queries.drop(beforeInverse);assertTrue(inverse.any{it is AgentQuery.Events});assertFalse(inverse.any{it is AgentQuery.Run});assertFalse(inverse.any{it is AgentQuery.History})
  assertTrue(store.run(secondScope,"inverse")!!.optBoolean("clientGap"));assertTrue(store.run(secondScope,"inverse")!!.isNull("clientGapAck"))
  val monitor = AgentUnreadMonitor
  AgentStore(activity).use { shared ->
   shared.putSource(io.binding(),second)
   shared.putSession(second.scope(io.binding()),JSONObject().put("id",c.id))
  }
  var unread: Map<String,Set<String>>? = null
  val listener: (Map<String,Int>,Map<String,Set<String>>)->Unit = {_, identities->unread=identities }
  try {
   monitor.observe(listener)
   monitor.start(activity,registry,io)
   monitor.scan()
   val worker=monitor.javaClass.getDeclaredField("worker").apply{isAccessible=true}.get(monitor) as ExecutorService
   worker.submit{}.get(5,TimeUnit.SECONDS)
   Shadows.shadowOf(Looper.getMainLooper()).idle()
   assertNotNull(unread)
   assertFalse(unread!!.containsKey(agentConversationKey(c)))
  } finally { monitor.remove(listener);monitor.stop() }
  v.executeCommand("chat.agent.receipts")
  call("send")
  assertTrue(io.paths.drop(hermesReads.size).all{it=="/v1/capabilities"})
  assertEquals(0,io.postCount)
  assertEquals(0,unsupported.get())
  assertEquals("",store.draft(second.scope(io.binding()),"A").first)
 }
 @Test fun handoffLoadsNewerDraftForTheSessionAlreadyOpen() {
  val v=workspace()
  val editor=field("input") as EditText
  AgentStore(activity,store.databaseName).use { other ->
   other.saveDraft(scope,"A","Popup draft",4,10)
   other.retireSessionDraft(scope,"A",9)
  }
  v.reloadSharedDraft()
  drain()
  assertEquals("Popup draft",editor.text.toString())
  assertEquals(4,editor.selectionStart)
  store.retireSessionDraft(scope,"A",10)
  assertEquals("",store.sessionDraft(scope,"A").text)
 }
 @Test fun lostReplyReconcilesSameUuidAndRetiresComposerAcrossRestart(){workspace();val input=field("input") as EditText;input.setText("X");io.lose=true;call("send");drain();assertEquals(1,io.postCount);val op=store.actions(scope).single().opId;assertTrue(store.unresolved(scope,"run.create","A"));io.lose=false;val result=background{AgentActions(store,io).reconcile(io.binding(),source,op)};AgentWorkspace::class.java.getDeclaredMethod("accepted",AgentAction::class.java).apply{isAccessible=true}.invoke(view,result.action);call("snapshot");drain();assertEquals("",input.text.toString());call("send");drain();assertEquals(1,io.postCount);val reopened=AgentStore(activity,store.databaseName);assertEquals("",reopened.draft(scope,"A").first);assertEquals("r",reopened.run(scope,"r")!!.getString("id"));reopened.close()}
 @Test fun retirementTombstoneRejectsSaveCapturedBeforeAcceptanceEvenIfItNeverReachedDatabase(){val b=body();val a=store.reserve(scope,source.id,"run.create","A","/runs",b,draftTarget="A",draftRevision=10).action;val started=CountDownLatch(1);val release=CountDownLatch(1);val thread=Thread{started.countDown();release.await();store.saveDraft(scope,"A","X",1,10)};thread.start();assertTrue(started.await(2,TimeUnit.SECONDS));store.receipt(scope,a.opId,receipt(b));release.countDown();thread.join(2000);assertFalse(thread.isAlive);val reopen=AgentStore(activity,store.databaseName);assertEquals("",reopen.draft(scope,"A").first);assertEquals(10,reopen.draftRevision(scope,"A"));reopen.close()}
 @Test fun typingAwayAndBackIsANewRevisionAndSurvivesDelayedAcceptance(){store.saveDraft(scope,"A","X",1,10);val b=body();store.reserve(scope,source.id,"run.create","A","/runs",b,draftTarget="A",draftRevision=10);store.saveDraft(scope,"A","Y",1,11);store.saveDraft(scope,"A","X",1,12);store.receipt(scope,b.getString("opId"),receipt(b));assertEquals("X",store.draft(scope,"A").first);assertEquals(12,store.draftRevision(scope,"A"))}
 @Test fun questionRevisionRetirementAlsoRejectsLateSaveAndPreservesNewAnswer(){val b=body();store.reserve(scope,source.id,"clarify","r","/actions",b,draftTarget="question:p",draftRevision=5);store.saveDraft(scope,"question:p","A",1,5);store.receipt(scope,b.getString("opId"),JSONObject().put("opId",b.getString("opId")).put("status","accepted").put("runId","r"));store.saveDraft(scope,"question:p","A",1,5);assertEquals("",store.draft(scope,"question:p").first);store.saveDraft(scope,"question:p","B",1,6);assertEquals("B",store.draft(scope,"question:p").first)}
 @Test fun acceptedProjectionRepairsOfflineAfterReceiptCommitAndProcessReopen(){val b=body();store.reserve(scope,source.id,"run.create","A","/runs",b);store.receipt(scope,b.getString("opId"),receipt(b));assertNull(store.run(scope,"r"));val reopened=AgentStore(activity,store.databaseName);val result=AgentActions(reopened,io).reconcile(io.binding(),source,b.getString("opId"));assertEquals("accepted",result.action.status);assertNotNull(reopened.run(scope,"r"));assertEquals(0,io.postCount);assertTrue(io.paths.isEmpty());reopened.close()}
 @Test fun acceptedSessionProjectionReplaysWithoutPost(){val b=JSONObject().put("opId",UUID.randomUUID().toString()).put("title","Bewaren");store.reserve(scope,source.id,"session.create","","/sessions",b);store.receipt(scope,b.getString("opId"),JSONObject().put("opId",b.getString("opId")).put("status","accepted").put("sessionId","session").put("remoteSessionId","native-session"));AgentActions(store,io).dispatch(io.binding(),source,"session.create","","/sessions",b);assertEquals("Bewaren",store.session(scope,"session")!!.getString("title"));assertEquals(0,io.postCount)}
 @Test fun immutableUuidAndUncertainAdmissionCannotBeResubmitted(){val b=body();io.lose=true;val actions=AgentActions(store,io);background{actions.dispatch(io.binding(),source,"run.create","A","/runs",b)};background{actions.dispatch(io.binding(),source,"run.create","A","/runs",b)};assertEquals(1,io.postCount);try{actions.dispatch(io.binding(),source,"run.create","A","/runs",body());fail()}catch(_:IllegalArgumentException){};try{actions.dispatch(io.binding(),source,"run.create","A","/runs",JSONObject(b.toString()).put("input","changed"));fail()}catch(_:IllegalArgumentException){};assertEquals(1,io.postCount)}
 @Test fun initialNativeHistoryIsFetchedWithoutObservedRuns(){workspace();assertTrue(io.paths.contains("/v1/agents/sessions/A/history?offset=0&limit=100"));assertTrue(all(view!!).filterIsInstance<ListView>().any{l->(0 until l.adapter.count).any{(l.adapter.getItem(it) as? AgentRow)?.text?.contains("Bewaren native history")==true}})}
 @Test fun switchDuringBlockedRefreshCancelsOldOwnerAndNewSessionCanRefreshAgain(){workspace();io.paths.clear();io.blocked=CountDownLatch(1);io.release=CountDownLatch(1);view!!.refresh();assertTrue(io.blocked!!.await(2,TimeUnit.SECONDS));view!!.activate(Conversation("B","B","Opaque","agent",false,"",sourceId="hermes"));assertTrue(io.blockedCancel!!.cancelled);io.release!!.countDown();drain();assertEquals("B",field("session"));assertNull(field("refreshOwner"));val before=io.paths.count{it=="/v1/agents/sessions/B"};view!!.refresh();drain();assertTrue(io.paths.count{it=="/v1/agents/sessions/B"}>before)}
 @Test fun sameSourceChangedBackendProfileOrConnectionIsolatesDraftAndInvalidatesCallbacks(){workspace();val old=scope;(field("input") as EditText).setText("old private draft");val oldEpoch=field("epoch") as Long;io.source=JSONObject(io.source.toString()).put("backendId","two").put("profile","other").put("connectionId","peer/other");view!!.refreshSources();drain();assertTrue((field("epoch") as Long)>oldEpoch);assertEquals("",field("session"));assertEquals("",(field("input") as EditText).text.toString());assertEquals("old private draft",store.draft(old,"A").first);assertEquals("",store.draft(scope,"A").first);assertEquals(0,io.postCount)}
 @Test fun hidingCancelsBlockedReadsAndDoesNotRestartObservation(){workspace();io.blocked=CountDownLatch(1);io.release=CountDownLatch(1);view!!.refresh();assertTrue(io.blocked!!.await(2,TimeUnit.SECONDS));view!!.visibility=View.GONE;assertTrue(io.blockedCancel!!.cancelled);io.release!!.countDown();drain();val count=io.paths.size;view!!.refresh();drain();assertEquals(count,io.paths.size);assertNull(field("observation"))}
 @Test fun oldUncertainReceiptRemainsReachableThroughUiAfterMoreThan100Actions(){workspace();val old=body();store.reserve(scope,source.id,"run.create","A","/runs",old);repeat(121){val b=body();store.reserve(scope,source.id,"run.create","other-$it","/runs",b);store.receipt(scope,b.getString("opId"),receipt(b).put("sessionId","other-$it"))};view!!.executeCommand("chat.agent.receipts");drain();repeat(2){val d=PopupRegistry.active().last() as AlertDialog;val n=(0 until d.listView.adapter.count).first{d.listView.adapter.getItem(it).toString()=="Next page"};d.listView.performItemClick(d.listView.getChildAt(n),n,n.toLong());d.dismiss();drain()};val d=PopupRegistry.active().last() as AlertDialog;assertTrue((0 until d.listView.adapter.count).any{d.listView.adapter.getItem(it).toString().contains(old.getString("opId"))});assertEquals(0,io.postCount)}
 @Test fun thousandsOfRunsKeepBoundedHotPageAndOlderSelectionSurvivesRefresh(){val db=store.writableDatabase;db.beginTransaction();try{repeat(4097){store.putRun(scope,"A",run("r$it"))};db.setTransactionSuccessful()}finally{db.endTransaction()};assertEquals(50,store.runs(scope,"A").size);assertEquals("r4096",store.runs(scope,"A").first().getString("id"));assertEquals(47,store.runs(scope,"A",4050).size);workspace();set("selectedRun","r0");set("selectedExplicit",true);view!!.refresh();drain();assertEquals("r0",field("selectedRun"));assertTrue(io.paths.contains("/v1/agents/runs/r0"));assertTrue(io.paths.none{it.contains("/runs?offset=")});assertEquals(4097,db.rawQuery("SELECT COUNT(*) FROM runs",null).use{it.moveToFirst();it.getInt(0)})}
 @Test fun outOfOrderRunSnapshotDoesNotRegressProjectionOrCrossScopeIdentity(){store.putRun(scope,"A",run(revision=9));store.putRun(scope,"A",run(revision=2));assertEquals(9,store.run(scope,"r")!!.getLong("projectionRevision"));val other=AgentSource.parse(JSONObject(io.source.toString()).put("backendId","restored"))!!.scope(io.binding());store.putRun(other,"A",run(revision=1));assertEquals(1,store.run(other,"r")!!.getLong("projectionRevision"));try{store.putRun(scope,"B",run().put("sessionId","B"));fail()}catch(_:IllegalArgumentException){} }
 @Test fun eventsCommitCursorAtomicallyRejectConflictsAndSseDoesNotAckPartialEof(){store.putRun(scope,"A",run());val event=JSONObject().put("run_id","native-r").put("seq",0).put("event","message.delta").put("delta","opaque");val envelope=JSONObject().put("cursor",12).put("seq",0).put("event",event);store.events(scope,"r",JSONObject().put("cursor",12).put("events",JSONArray().put(envelope)));assertEquals(12,store.run(scope,"r")!!.getLong("clientCursor"));try{store.events(scope,"r",JSONObject().put("cursor",13).put("events",JSONArray().put(JSONObject(envelope.toString()).put("cursor",13).put("event",JSONObject(event.toString()).put("delta","conflict")))));fail()}catch(_:IllegalArgumentException){};assertEquals(12,store.run(scope,"r")!!.getLong("clientCursor"));val frames=mutableListOf<AgentFrame>();val wire="id: 12\r\nevent: agent.event\r\ndata: $envelope\r\n\r\n";AgentSse.read(StringReader(wire+"id: 13\nevent: agent.event\ndata: {}"),receive={frames+=it});assertEquals(1,frames.size);assertEquals(12L,frames.single().id)}
 @Test fun controlsRequireFreshNativeFeatureAndExactGeneration(){val r=run().put("status","running").put("streamState","observing").put("capabilities",JSONObject().put("features",JSONObject().put("run_unknown_resolution",true))).put("controls",JSONArray().put(JSONObject().put("kind","clarify").put("requestId","p").put("executionGeneration",7).put("available",true)));val now=System.currentTimeMillis();assertEquals(1,AgentControl.current(r,now,now).size);assertTrue(AgentControl.current(r,now,now-10001).isEmpty());r.getJSONObject("capabilities").getJSONObject("features").put("run_unknown_resolution",false);assertTrue(AgentControl.current(r,now,now).isEmpty())}
 @Test fun liveLocaleChangesOnlyLabelsAndPreservesProviderDraftAndCursor(){workspace();val input=field("input") as EditText;input.setText("Bewaren provider content");input.setSelection(3,8);Ui.setLanguage(activity,"nl");assertEquals("Bewaren provider content",input.text.toString());assertEquals(3,input.selectionStart);assertEquals(8,input.selectionEnd);assertEquals("Bericht aan agent…",input.hint.toString());assertTrue(all(view!!).filterIsInstance<TextView>().any{it.text.toString()=="Bewaren · pda"});assertEquals(0,io.postCount)}
 @Test fun backgroundFlushDoesNotBlockRapidTypingAndStoresFinalRevision(){workspace();val locked=CountDownLatch(1);val release=CountDownLatch(1);val blocker=Thread{synchronized(store){locked.countDown();release.await()}};blocker.start();assertTrue(locked.await(2,TimeUnit.SECONDS));val input=field("input") as EditText;repeat(30){input.setText("draft-$it")};view!!.visibility=View.GONE;release.countDown();blocker.join(2000);drain();assertEquals("draft-29",store.draft(scope,"A").first)}
 @Test fun explicitGapRecoveryResetsProjectionGenerationButLateOldResponsesCannotReappear(){store.putRun(scope,"A",run(revision=50));val old=store.run(scope,"r")!!;val fresh=run(revision=2).put("gap",true).put("resumeAfter",0);store.putRun(scope,"A",fresh,expectedGeneration=old.getLong("clientGeneration"),allowReset=true);assertEquals(2,store.run(scope,"r")!!.getLong("projectionRevision"));assertEquals(1,store.run(scope,"r")!!.getLong("clientGeneration"));store.putRun(scope,"A",run(revision=60),expectedGeneration=0);assertEquals(2,store.run(scope,"r")!!.getLong("projectionRevision"));store.events(scope,"r",JSONObject().put("cursor",999),expectedGeneration=0);assertEquals(0,store.run(scope,"r")!!.getLong("clientCursor"))}
 @Test fun stickyGapAcknowledgedAfterHistoryAndRepeatedSameResyncPausesInsteadOfLooping(){workspace();io.gap=true;store.putRun(scope,"A",run().put("status","running").put("streamState","observing").put("gap",true).put("gapAck","opaque-token"));set("selectedRun","r");call("snapshot");drainStreams();assertEquals("opaque-token",store.run(scope,"r")!!.getString("clientGapAck"));set("retryAt",0L);call("snapshot");drainStreams();assertEquals("opaque-token",io.acknowledgements.last());io.resyncAgain=true;set("retryAt",0L);call("snapshot");drainStreams();assertEquals(true,field("observationPaused"));val count=io.acknowledgements.size;set("retryAt",0L);repeat(3){call("snapshot");drainStreams()};assertEquals(count,io.acknowledgements.size);assertEquals(0,io.postCount)}
 private fun drainStreams(){repeat(4){drain();val ready=CountDownLatch(2);val release=CountDownLatch(1);val fences=(0..1).map{executor("streams").submit{ready.countDown();release.await(5,TimeUnit.SECONDS)}};try{assertTrue(ready.await(5,TimeUnit.SECONDS))}finally{release.countDown()};fences.forEach{it.get(2,TimeUnit.SECONDS)};Shadows.shadowOf(Looper.getMainLooper()).idle()}}

 @Test fun newestServerRunIsFirstAndExplicitOlderRunPagingKeepsSelectedIdentity(){io.sessionRuns=JSONArray().put(run("newest")).put(run("older"));workspace();assertEquals("newest",field("selectedRun"));io.pagedRuns=true;view!!.executeCommand("chat.agent.runs");drain();var d=PopupRegistry.active().last() as AlertDialog;val next=(0 until d.listView.adapter.count).first{d.listView.adapter.getItem(it)=="Next page"};d.listView.performItemClick(null,next,next.toLong());d.dismiss();drain();assertTrue(io.paths.contains("/v1/agents/sessions/A/runs?offset=50&limit=50"));d=PopupRegistry.active().last() as AlertDialog;d.listView.performItemClick(null,0,0);d.dismiss();drain();assertEquals("old",field("selectedRun"));view!!.refresh();drain();assertEquals("old",field("selectedRun"));assertEquals(0,io.postCount)}
 @Test fun manualRefreshRequestsOneNativeRecoveryAndRoutineRefreshDoesNot(){workspace();store.putRun(scope,"A",run());set("selectedRun","r");set("selectedExplicit",true);view!!.refreshManual();drain();assertTrue(io.paths.contains("/v1/agents/runs/r?refresh=true"));io.paths.clear();view!!.refresh();drain();assertTrue(io.paths.contains("/v1/agents/runs/r"));assertTrue(io.paths.none{it.contains("refresh=true")});assertEquals(0,io.postCount)}
 @Test fun cursorOnlyDraftSaveCannotResurrectRetiredText(){store.saveDraft(scope,"A","draft",5,10);store.saveDraft(scope,"A","draft",2,10);assertEquals(2,store.draft(scope,"A").second);val b=body();store.reserve(scope,source.id,"run.create","A","/runs",b,draftTarget="A",draftRevision=10);store.receipt(scope,b.getString("opId"),receipt(b));store.saveDraft(scope,"A","draft",5,10);assertEquals("",store.draft(scope,"A").first)}
 @Test fun sameScopePermissionRefreshUpdatesComposerWithoutReplacingDraft(){workspace();val input=field("input") as EditText;input.setText("keep opaque");io.source.put("canSend",false);view!!.refreshSources();drain();assertFalse(input.isEnabled);io.source.put("canSend",true);view!!.refreshSources();drain();assertTrue(input.isEnabled);assertEquals("keep opaque",input.text.toString());assertEquals(0,io.postCount)}
 @Test fun loadingOlderPagesCannotReplaceHotNewestWindow(){store.putRecentRuns(scope,"A",JSONArray().put(run("newest")).put(run("second")));repeat(120){store.putRun(scope,"A",run("old-$it"))};assertEquals(listOf("newest","second"),store.recentRuns(scope,"A").map{it.getString("id")});assertNotNull(store.run(scope,"old-119"))}
 private fun executor(name:String)=AgentWorkspace::class.java.getDeclaredField(name).apply{isAccessible=true}.get(null) as ExecutorService
 private fun eventually(condition:()->Boolean){val deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);while(!condition()&&System.nanoTime()<deadline){Shadows.shadowOf(Looper.getMainLooper()).idle();Thread.yield()};assertTrue("Condition did not settle",condition())}
 @Test fun pendingSaveCannotOverwriteUnloadedDestinationDraft(){workspace();store.saveDraft(scope,"B","B saved draft",4,100);val entered=CountDownLatch(1);val release=CountDownLatch(1);val blocked=executor("work").submit{entered.countDown();release.await(5,TimeUnit.SECONDS)};assertTrue(entered.await(2,TimeUnit.SECONDS));try{(field("input") as EditText).setText("new A draft");view!!.activate(Conversation("B","B","Opaque","agent",false,"",sourceId="hermes"));Shadows.shadowOf(Looper.getMainLooper()).idleFor(250,TimeUnit.MILLISECONDS);executor("drafts").submit{}.get(2,TimeUnit.SECONDS);assertEquals("B saved draft",store.draft(scope,"B").first);assertEquals(100L,store.draftRevision(scope,"B"));assertEquals(false,field("draftLoaded"))}finally{release.countDown();blocked.get(2,TimeUnit.SECONDS)};drain();assertEquals("B saved draft",(field("input") as EditText).text.toString());assertEquals(4,(field("input") as EditText).selectionStart);view!!.suspendWork();view!!.activate(Conversation("B","B","Opaque","agent",false,"",sourceId="hermes"));drain();assertEquals("B saved draft",(field("input") as EditText).text.toString());assertEquals(100L,store.draftRevision(scope,"B"))}
 @Test fun retainedCreateDialogCannotCrossOwnServerPrincipal(){workspace();view!!.executeCommand("chat.new");val retained=field("creationDialog") as AlertDialog;all(retained.window!!.decorView).filterIsInstance<EditText>().single().setText("Title entered under A");io.binding="server-two";view!!.refreshSources();drain();assertFalse(retained.isShowing);retained.getButton(-1).performClick();drain();assertEquals(0,io.postCount);assertTrue(store.actions(source.scope("server-two")).isEmpty());assertTrue(store.actions(source.scope("server-one")).isEmpty())}
 @Test fun queuedCreateRechecksPrincipalBeforeReservation(){workspace();view!!.executeCommand("chat.new");val retained=field("creationDialog") as AlertDialog;val entered=CountDownLatch(1);val release=CountDownLatch(1);val blocked=executor("work").submit{entered.countDown();release.await(5,TimeUnit.SECONDS)};assertTrue(entered.await(2,TimeUnit.SECONDS));try{retained.getButton(-1).performClick();io.binding="server-two";view!!.refreshSources()}finally{release.countDown();blocked.get(2,TimeUnit.SECONDS)};drain();assertEquals(0,io.postCount);assertTrue(store.actions(source.scope("server-one")).isEmpty());assertTrue(store.actions(source.scope("server-two")).isEmpty())}
 @Test fun generationResetCancelsHeldStreamAndStartsReplacementBeforeOldStreamReturns(){workspace();val oldEntered=CountDownLatch(1);val newEntered=CountDownLatch(1);val oldRelease=CountDownLatch(1);val newRelease=CountDownLatch(1);val calls=java.util.concurrent.atomic.AtomicInteger();var oldCancel:AgentCancellation?=null
  io.streamHook={cancel,frame->if(calls.getAndIncrement()==0){oldCancel=cancel;oldEntered.countDown();assertTrue(oldRelease.await(5,TimeUnit.SECONDS));frame(AgentFrame("agent.event",999,JSONObject().put("cursor",999).put("seq",0).put("event",JSONObject().put("run_id","native-r").put("seq",0).put("event","message.delta").put("delta","stale"))))}else{newEntered.countDown();assertTrue(newRelease.await(5,TimeUnit.SECONDS))}}
  store.putRun(scope,"A",run(revision=50).put("status","running").put("streamState","observing"));set("selectedRun","r");set("selectedExplicit",true);call("snapshot");drain();assertTrue(oldEntered.await(2,TimeUnit.SECONDS))
  try{io.requestHook={_,path,_,_->if(path.startsWith("/v1/agents/runs/r")&&!path.contains("/events"))run(revision=2).put("gap",true).put("gapAck","new-token").put("status","running").put("streamState","observing")else null};view!!.refreshManual();drain();assertTrue(newEntered.await(2,TimeUnit.SECONDS));assertTrue(oldCancel!!.cancelled);assertEquals(1L,field("observationGeneration"));assertEquals(1L,store.run(scope,"r")!!.getLong("clientGeneration"));oldRelease.countDown();eventually{executor("streams").submit{}.get(2,TimeUnit.SECONDS);store.run(scope,"r")!!.getLong("clientCursor")==0L};assertEquals(0,store.eventRows(scope,"r").size)}finally{oldRelease.countDown();newRelease.countDown();io.streamHook=null};drainStreams()
 }
 @Test fun heldOldRecoveryCannotCommitCursorAckOrHistoryAfterNewGeneration(){workspace();val entered=CountDownLatch(1);val release=CountDownLatch(1);val recoveryCalls=java.util.concurrent.atomic.AtomicInteger();io.gap=true
  io.requestHook={_,path,_,_->when{path.startsWith("/v1/agents/runs/r")&&!path.contains("/events")->if(recoveryCalls.getAndIncrement()==0){entered.countDown();assertTrue(release.await(5,TimeUnit.SECONDS));run(revision=40).put("gap",true).put("gapAck","old-token").put("resumeAfter",123)}else run(revision=2).put("gap",true).put("gapAck","new-token").put("status","running").put("streamState","observing");else->null}}
  store.putRun(scope,"A",run(revision=50).put("status","running").put("streamState","observing"));set("selectedRun","r");set("selectedExplicit",true);call("snapshot");drain();assertTrue(entered.await(2,TimeUnit.SECONDS))
  try{view!!.refreshManual();drain();assertEquals(1L,store.run(scope,"r")!!.getLong("clientGeneration"));release.countDown();drainStreams();assertNotEquals("old-token",store.run(scope,"r")!!.opt("clientGapAck"));assertNotEquals(123L,store.run(scope,"r")!!.getLong("clientCursor"));assertEquals(2L,store.run(scope,"r")!!.getLong("projectionRevision"))}finally{release.countDown()};drainStreams()
 }
 @Test fun recoveryAuthenticationFailureStopsImmediatelyWithoutOrdinaryRefresh(){for(status in listOf(401,403)){if(view==null)workspace();val entered=CountDownLatch(1);val release=CountDownLatch(1);val blockedWork=CountDownLatch(1);val releaseWork=CountDownLatch(1);val historyCalls=java.util.concurrent.atomic.AtomicInteger();io.gap=true;set("authPaused",false);set("observationPaused",false);set("retryAt",0L)
   io.requestHook={_,path,_,_->if(path.contains("/history?")){historyCalls.incrementAndGet();entered.countDown();assertTrue(release.await(5,TimeUnit.SECONDS));throw AgentFailure(status,"recovery_auth_$status",45000)}else null}
   store.putRun(scope,"A",run().put("status","running").put("streamState","observing"));set("selectedRun","r");call("snapshot");drain();assertTrue(entered.await(2,TimeUnit.SECONDS));val blocker=executor("work").submit{blockedWork.countDown();releaseWork.await(5,TimeUnit.SECONDS)};assertTrue(blockedWork.await(2,TimeUnit.SECONDS))
   try{val before=System.currentTimeMillis();release.countDown();eventually{field("authPaused")==true};assertEquals(status,(field("lastError") as AgentFailure).status);assertEquals("recovery_auth_$status",(field("lastError") as AgentFailure).code);assertTrue((field("retryAt") as Long)>=before+45000);assertTrue(store.run(scope,"r")!!.opt("clientGapAck") !is String);set("retryAt",0L);val method=AgentWorkspace::class.java.getDeclaredMethod("observe",JSONObject::class.java).apply{isAccessible=true};repeat(3){method.invoke(view,store.run(scope,"r"));view!!.refresh()};assertEquals(1,historyCalls.get())}finally{release.countDown();releaseWork.countDown();blocker.get(2,TimeUnit.SECONDS);io.requestHook=null};drainStreams()
  }}
 @Test fun recoveryTransactionRejectsStaleGenerationWithoutPartialHistoryOrCursorAck(){store.putRun(scope,"A",run(revision=50));val history=JSONObject().put("sessionId","A").put("page",JSONObject().put("data",JSONArray().put(JSONObject().put("id","old").put("content","old recovered"))));store.putRun(scope,"A",run(revision=2).put("gap",true).put("gapAck","current"),expectedGeneration=0,allowReset=true);assertNull(store.recover(scope,"A",run(revision=40).put("gap",true).put("gapAck","old").put("resumeAfter",123),history,0,true));assertEquals(0,store.historyCount(scope,"A"));assertEquals(0L,store.run(scope,"r")!!.getLong("clientCursor"));assertTrue(store.run(scope,"r")!!.opt("clientGapAck") !is String)}
 @Test fun nativeNullHistoryLabelsHideOnlyEmptySessionMetadataAndKeepStoredHistoryAndTools(){
  val native=JSONArray("""[
   {"id":8005,"role":"user","content":"Provider text with literal null · null","tool_name":null,"tool_call_id":null,"tool_calls":null},
   {"id":8006,"role":"assistant","content":"Hermes verbinding werkt.","tool_name":null,"tool_call_id":null,"tool_calls":null},
   {"id":8007,"role":"session_meta","content":null,"tool_name":null,"tool_call_id":null,"tool_calls":null},
   {"id":8008,"role":"session_meta","content":"  ","tool_name":null,"tool_call_id":null,"tool_calls":[]},
   {"id":8009,"role":"tool","content":"tool result null","tool_name":null,"tool_call_id":"call-1"},
   {"id":8010,"role":"tool","content":null,"tool_name":"search","tool_call_id":"call-2"},
   {"id":8011,"role":"session_meta","content":null,"tool_name":null,"tool_call_id":"call-3"},
   {"id":8012,"role":"session_meta","content":null,"tool_name":null,"tool_calls":[{"id":"call-4","function":{"name":"search"}}]},
   {"id":8013,"role":"session_meta","content":"Meaningful native metadata content","tool_name":null},
   {"id":8014,"role":null,"content":"No nullable label","tool_name":null},
   {"id":8015,"role":"tool","content":"Opaque tool name","tool_name":"null"}
  ]""")
  store.putHistory(scope,"A",JSONObject().put("sessionId","A").put("page",JSONObject().put("data",native)))
  val stored=store.history(scope,"A");val before=agentCanonical(JSONArray(stored));val rows=AgentProjection.rows(stored,emptyList(),emptyMap())
  assertEquals(5,rows.size);assertEquals("user\nProvider text with literal null · null",rows.first().text);assertEquals("assistant\nHermes verbinding werkt.",rows.filter{it.activity==null}[1].text);assertNotNull("activity precedes the turn's final answer",rows[1].activity)
  assertTrue(rows.none{it.key in listOf("history:8007","history:8008")})
  val groupedActivity=rows.single{it.activity!=null}.activity!!;val retained=groupedActivity.items.flatMap{it.records}.map{JSONObject(it.raw)}
  assertTrue(listOf(8009,8010,8011,8012,8015).all{id->retained.any{it.optInt("id")==id}})
  assertTrue(retained.any{it.optInt("id")==8015&&it.getString("tool_name")=="null"})
  assertTrue(rows.any{it.key=="history:8013"});assertEquals("\nNo nullable label",rows.single{it.key=="history:8014"}.text)
  val adapter=AgentRows(this.activity);adapter.update(rows);val rendered=adapter.getView(0,null,LinearLayout(this.activity));assertTrue(all(rendered).filterIsInstance<TextView>().any{it.text.toString()=="Provider text with literal null · null"});Ui.setLanguage(this.activity,"nl");assertTrue(all(rendered).filterIsInstance<TextView>().any{it.text.toString()=="Provider text with literal null · null"})
  val reopened=AgentStore(activity,store.databaseName);assertEquals(11,reopened.historyCount(scope,"A"));assertEquals(before,agentCanonical(JSONArray(reopened.history(scope,"A"))));assertTrue(reopened.history(scope,"A").any{it.getInt("id")==8007&&it.isNull("content")});reopened.close()
 }
 @Test fun inlinePromptsShareExactAuthorityCommandsAndCannotReenableAcrossThemesOrClaims(){
  workspace()
  fun pending():JSONObject=run().put("status","running").put("streamState","observing")
   .put("capabilities",JSONObject().put("features",JSONObject().put("run_approval_response",true)))
   .put("controls",JSONArray((1..2).map{JSONObject().put("kind","approval").put("requestId","prompt-$it").put("executionGeneration",7).put("available",true).put("prompt","Opaque approval $it")}))
  val posts=CopyOnWriteArrayList<JSONObject>()
  io.requestHook={_,path,body,_->when{
   body!=null->{posts+=JSONObject(body.toString());JSONObject().put("opId",body.getString("opId")).put("status","accepted").put("runId","r")}
   path.startsWith("/v1/agents/runs/r")&&!path.contains("/events")->pending()
   else->null
  }}
  store.putRun(scope,"A",pending());set("selectedRun","r");set("selectedExplicit",true);call("snapshot");drain()
  val box=field("controls") as LinearLayout
  fun buttons()=all(box).filterIsInstance<Button>()
  fun commands()=view!!.menuCommands().filter{it.id.startsWith("chat.agent.control.")}
  fun assertState(stage:String,enabled:List<Boolean>){
   val shown=buttons();val menu=commands()
   assertEquals("$stage: visible authority controls",2,shown.size)
   assertEquals("$stage: distinct menu authorities",2,menu.map{it.id}.distinct().size)
   shown.forEachIndexed{index,button->
    val tagged=button.tag as EpocCommand
    assertSame("$stage: inline and menu use same authority object",tagged,menu.first{it.id==tagged.id})
    assertEquals("$stage: group","Bericht",tagged.group)
    assertEquals("$stage: menu path",listOf("Agent"),tagged.menuPath)
    assertEquals("$stage: inline enabled ${tagged.id}",enabled[index],button.isEnabled)
    assertEquals("$stage: predicate enabled ${tagged.id}",enabled[index],tagged.enabledNow!!.invoke())
   }
   assertTrue("$stage: no generic duplicate commands",view!!.menuCommands().none{it.id.startsWith("chat.agent.prompt.")})
  }
  assertState("fresh two prompts",listOf(true,true))
  val originalFirstButton=buttons().first()
  // Model the production auth callback: state mutation followed by its normal presentation refresh.
  // Setting an already-current style deliberately emits no preference change event.
  set("authPaused",true);call("renderStatus");assertState("auth callback",listOf(false,false))
  for(style in listOf("light","dark")){UiStyle.set(activity,style);assertState("auth after $style",listOf(false,false))}
  set("authPaused",false);io.source.put("canSend",false);view!!.refreshSources();drain()
  assertState("read-only inventory callback",listOf(false,false))
  for(style in listOf("light","dark")){UiStyle.set(activity,style);assertState("read-only after $style",listOf(false,false))}
  io.source.put("canSend",true);view!!.refreshSources();drain();assertState("writable inventory callback",listOf(true,true))
  set("protocol",false);call("renderStatus");assertState("unsupported protocol callback",listOf(false,false));set("protocol",true)
  val state=(field("runStates") as Map<*,*>)["r"] as JSONObject
  state.put("clientFetchedAt",System.currentTimeMillis()-10001);call("renderStatus");assertState("expired capability",listOf(false,false))
  state.put("clientFetchedAt",System.currentTimeMillis());call("renderStatus");assertState("fresh capability",listOf(true,true))
  buttons().first().performClick();drain();val prompt=field("dialog") as AlertDialog;prompt.getButton(-1).performClick();drain()
  assertEquals("one explicit approval dispatch",1,posts.size)
  assertEquals("prompt-1",posts.single().getString("requestId"));assertEquals(7,posts.single().getInt("executionGeneration"));assertEquals("once",posts.single().getString("choice"))
  call("snapshot");drain();assertState("durable claim with native prompts still available",listOf(false,true))
  for(style in listOf("light","dark")){UiStyle.set(activity,style);assertState("durable claim after $style",listOf(false,true))}
  originalFirstButton.performClick();NativeToolbar.refresh(box);assertEquals("obsolete button cannot dispatch again",1,posts.size)
  UiStyle.set(activity,"light")
 }
 @Test fun acceptedRunNativeFailureStaysInlineWithBoundedDiagnosticAndPartialDespiteSuccessfulHttp(){workspace();var failed=true;io.requestHook={_,path,body,_->when{body!=null->receipt(body).put("remoteRunId","native-r");path.startsWith("/v1/agents/runs/r")&&!path.contains("/events")->run(revision=if(failed)2 else 3).put("status",if(failed)"failed"else "completed").put("partialAssistant","Partial provider output").put("error",if(failed)"native diagnostic "+"x".repeat(5000)else JSONObject.NULL);else->null}};(field("input") as EditText).setText("Accepted request");call("send");drain();assertEquals("accepted",store.actions(scope).single().status);assertNull(field("lastError"));val adapter=field("rows") as AgentRows;val projected=(0 until adapter.count).map{adapter.getItem(it)};val warning=projected.single{it.word==AgentWord.RUN_FAILED};assertEquals(2048,warning.text.length);assertTrue(projected.any{it.key=="partial:r"&&it.text=="Partial provider output"});assertTrue(store.run(scope,"r")!!.getString("error").length>2048);val shown=adapter.getView(projected.indexOf(warning),null,LinearLayout(activity)) as TextView;assertTrue(shown.text.toString().startsWith("Run failed"));failed=false;view!!.refresh();drain();assertTrue((0 until adapter.count).none{adapter.getItem(it).word==AgentWord.RUN_FAILED});assertEquals(View.GONE,(field("status") as TextView).visibility);assertTrue(view!!.statusText().toString().contains("Completed"))}
 @Test fun pendingAdmissionShowsWorkingBeforeRunAndStopsForUncertainty(){workspace();val entered=CountDownLatch(1);val release=CountDownLatch(1);io.lose=true;io.requestHook={_,_,body,_->if(body!=null){entered.countDown();assertTrue(release.await(5,TimeUnit.SECONDS))};null};(field("input") as EditText).setText("Explicit pending input");call("send");assertTrue(entered.await(2,TimeUnit.SECONDS));try{val adapter=field("rows") as AgentRows;val busy=(0 until adapter.count).map{adapter.getItem(it)}.single{it.activity!=null}.activity!!;assertTrue(busy.busy);assertEquals(0,busy.calls);assertTrue(busy.items.isEmpty());assertTrue(busy.summary().startsWith("Working"));set("authPaused",true);call("renderStatus");assertTrue((0 until adapter.count).none{adapter.getItem(it).activity?.busy==true});set("authPaused",false)}finally{release.countDown()};drain();val adapter=field("rows") as AgentRows;assertTrue((0 until adapter.count).none{adapter.getItem(it).activity?.busy==true});assertEquals(1,io.postCount);assertTrue((field("status") as TextView).text.toString().contains("uncertain"))}
 @Test fun unsupportedProtocolPreventsMutation(){io.protocol=0;workspace();(field("input") as EditText).setText("X");call("send");drain();assertEquals(0,io.postCount);assertFalse((field("sendButton") as Button).isEnabled)}
}
