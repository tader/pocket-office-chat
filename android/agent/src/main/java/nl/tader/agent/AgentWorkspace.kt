package nl.tader.agent
import nl.tader.chat.*

import android.app.AlertDialog
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.*
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID
import java.util.concurrent.Executors

/** Combined Chat child. Human views/drafts remain owned by ChatWorkspace and are only hidden. */
class AgentWorkspace(
 private val host:EpocHost,
 private val onOpenSession:(JSONObject)->Unit,
 private val onSourcesChanged:()->Unit={},
 private val io:AgentIo=AgentTransport(host.activity),
 private val store:AgentStore=AgentStore(host.activity),
 private val onReadPositionChanged:()->Unit={},
 private val providers:AgentProviderRegistry=AgentProviderRegistry.DEFAULT
):LinearLayout(host.activity),FeedbackContextProvider,EpocCommandProvider,EpocStatusProvider{
 private val main=Handler(Looper.getMainLooper())
 @Volatile private var serverCapabilities=JSONObject()
 private fun provider(s:AgentSource)=providers.require(s)
 private fun supports(capability:AgentCapability, selected:AgentSource?=source)=selected?.let{s->providers.find(s)?.capabilities(serverCapabilities,s)?.contains(capability)}==true
 private fun supportsRuns()=listOf(AgentCapability.EVENTS,AgentCapability.CANCEL,AgentCapability.APPROVALS,AgentCapability.QUESTIONS).any{supports(it)}
 private val actions=AgentActions(store,io,providers)
 @Volatile private var server=io.binding()
 @Volatile private var sources=emptyList<AgentSource>()
 private var source:AgentSource?=null
 private var session=""
 private var activationTarget=""
 private var selectedRun=""
 private var snapshotVersion=0L
 private var displayedUnreadIdentities=emptySet<String>()
 private data class ReadingPosition(val offset:Int,val first:Int,val top:Int,val follow:Boolean)
 private val readingPositions=mutableMapOf<String,ReadingPosition>()
 private val unreadVisits=mutableMapOf<String,Set<String>>()
 private var unreadEvidence=""
 private var unreadKnown=false
 private var unreadForced=false
 private var unreadPending:Set<String>?=null
 private var unreadTarget=UnreadTarget(UnreadLocation.UNKNOWN)
 private val unreadPages=mutableMapOf<String,MutableMap<Int,List<String>>>()
 private var unreadDestinationOffset:Int?=null
 private var followLatest=true
 private var restoringPosition:ReadingPosition?=null
 private var seekingFirst=false
 private var historyLoading=false
 private var historyFailed=false
 private var requestedHistoryOffset:Int?=null
 private var failedHistoryOffset:Int?=null
 private var userScrolling=false
 private var keyboardOrigin:Pair<Int,Int>?=null
 private data class LatestLayout(val epoch:Long,val snapshot:Long)
 private var latestAfterLayout:LatestLayout?=null
 private fun unreadScope(conversation:Conversation)=sources.find{it.id==conversation.sourceId&&it.providerId==conversation.provider.ifEmpty{"hermes"}}?.scope(io.binding()).orEmpty()+"\u0000"+conversation.id
 fun captureUnread(conversation:Conversation,pending:Set<String>?,forced:Boolean,known:Boolean,evidence:String){
  val key=evidence+"\u0000"+unreadScope(conversation)
  val captured=if(known&&pending!=null)unreadVisits[key].orEmpty().filter{it.startsWith("message:")}.toSet()+pending else null
  val changed=unreadEvidence!=key||unreadKnown!=known||unreadForced!=forced||unreadPending!=captured
  if(captured!=null)unreadVisits[key]=captured
  unreadEvidence=key;unreadKnown=known;unreadForced=forced;unreadPending=captured
  if(!known||forced){unreadTarget=UnreadTarget(if(forced&&known)UnreadLocation.FORCED else UnreadLocation.UNKNOWN);rows.setUnread(null)}
  if(changed&&session==conversation.id)snapshot()
 }

 private fun saveReadingPosition(){if(activationTarget.isNotEmpty()&&session.isNotEmpty())readingPositions[activationTarget]=ReadingPosition(historyOffset,list.firstVisiblePosition,list.getChildAt(0)?.top?:0,followLatest)}
 fun firstUnread(){
  hideNavigationKeyboard();latestAfterLayout=null;userScrolling=false;keyboardOrigin=null
  if(!unreadKnown||historyLoading)return
  if(unreadTarget.location==UnreadLocation.UNKNOWN){AgentUnreadMonitor.scan();refreshManual();return}
  if(historyFailed||lastError!=null&&unreadTarget.location==UnreadLocation.OUTSIDE){seekingFirst=true;followLatest=false;loadHistory(failedHistoryOffset?:historyOffset);return}
  if(unreadTarget.location==UnreadLocation.READY){
   val destination=unreadDestinationOffset
   if(destination!=null&&destination!=historyOffset){followLatest=false;seekingFirst=true;loadHistory(destination);return}
   val key="history:"+unreadTarget.id
   val index=(0 until rows.count).firstOrNull{rows.getItem(it).key==key}?:return
   followLatest=false;list.setSelectionFromTop(if(index>0&&rows.getItem(index-1).key=="unread-divider")index-1 else index,0);return
  }
  if(unreadTarget.location in setOf(UnreadLocation.OUTSIDE,UnreadLocation.RETRY,UnreadLocation.UNKNOWN)&&!historyLoading){
   seekingFirst=true;followLatest=false
   if(unreadTarget.location==UnreadLocation.RETRY)loadHistory(failedHistoryOffset?:historyOffset)else if(historyMore)older()else {seekingFirst=false;renderUnreadNavigation()}
  }
 }
 private fun hideNavigationKeyboard(){(context.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(windowToken,0)}
 fun jumpLatest(){hideNavigationKeyboard();latestAfterLayout=null;userScrolling=false;keyboardOrigin=null;seekingFirst=false;followLatest=true;restoringPosition=null;if(historyOffset==0){latestAfterLayout=LatestLayout(epoch,snapshotVersion);list.requestLayout()};loadHistory(0)}
 private val unreadNavigation by lazy{UnreadNavigationView(context,{firstUnread()},{jumpLatest()})}
 private val transcriptGeometry by lazy{TranscriptGeometry(list)}
 private fun updateUnreadViewport(){
  val key=unreadTarget.takeIf{it.location==UnreadLocation.READY&&unreadDestinationOffset==historyOffset}?.id?.let{"history:$it"}
  val first=(0 until list.childCount).firstOrNull{n->val index=list.firstVisiblePosition+n;index in 0 until rows.count&&rows.getItem(index).key==key}?.let{list.getChildAt(it)}
  val finalRow=list.getChildAt(list.childCount-1)
  val bottom=historyOffset==0&&latestAfterLayout==null&&(rows.count==0||list.lastVisiblePosition==rows.count-1&&!list.canScrollVertically(1))&&transcriptGeometry.bottomReached(finalRow)
  unreadNavigation.viewport(transcriptGeometry.topVisible(first),bottom)
 }
 private var compactConversationTyping=false
 fun compactTyping(value:Boolean){if(compactConversationTyping==value)return;compactConversationTyping=value;renderStatus()}
 private fun renderUnreadNavigation(){
  val value=if(!unreadKnown)UnreadTarget(UnreadLocation.UNKNOWN)else if(historyLoading)UnreadTarget(UnreadLocation.LOADING)else if(historyFailed||lastError!=null&&unreadTarget.location==UnreadLocation.OUTSIDE)UnreadTarget(UnreadLocation.RETRY)else unreadTarget
  unreadNavigation.bind(value,unreadKnown&&!historyLoading&&(historyMore||value.location==UnreadLocation.RETRY))
 }
 @Volatile private var epoch=0L
 private var changing=false
 private var draftLoaded=false
 private var editing=0L
 private var refreshOwner:Any?=null
 private var refreshCancel:AgentCancellation?=null
 private var historyCancel:AgentCancellation?=null
 private var selectedExplicit=false
 @Volatile private var protocol=false
 private var draftRevision=0L
 private fun nextDraftRevision():Long {draftRevision=maxOf(draftRevision+1,System.currentTimeMillis()*1000);return draftRevision}
 private var sendInFlight=false
 private var admissionUncertain=false
 private var observationPaused=false
 @Volatile private var authPaused=false
 private var retryAt=0L
 private var refreshNative=false
 private var historyOffset=0
 private var historyMore=true
 private var currentControls=emptyList<AgentControl>()
 private var claimedControls=emptySet<String>()
 private val respondingControls=mutableSetOf<String>()
 private val controlCommands=mutableMapOf<String,EpocCommand>()
 private var controlLocale=""
 private var runStates=emptyMap<String,JSONObject>()
 private var latestRun:JSONObject?=null
 private var dialog:AlertDialog?=null
 private var creationDialog:AlertDialog?=null
 private var observation:AgentCancellation?=null
 private var observationRun=""
 private var observationGeneration=-1L
 var inventoryReady=false;private set
 private var loadingSources=false
 private var lastError:AgentFailure?=null
 private val status=TextView(context)
 private val composer:ComposerView=ComposerView(context,EpocCommand(AgentWord.SEND.nl,id="chat.send",enabledNow={canSend()&&input.text.isNotBlank()}){send()})
 private val input:EditText=composer.input
 private val sendButton:Button=composer.sendButton
 private val controls=LinearLayout(context).apply{orientation=VERTICAL}
 private val rows:AgentRows=AgentRows(context){index->list.setSelection(index)}
 private val list:ListView=object:ListView(context){
  override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
   super.onLayout(changed,l,t,r,b)
   val target=latestAfterLayout?:return
   post{
    if(latestAfterLayout!==target)return@post
    if(epoch!=target.epoch||snapshotVersion!=target.snapshot||!followLatest||historyOffset!=0){latestAfterLayout=null;return@post}
    val last=getChildAt(childCount-1)?.takeIf{lastVisiblePosition==count-1}
    if(last==null&&count>0){setSelection(count-1);return@post}
    latestAfterLayout=null
    if(last!=null)setSelectionFromTop(count-1,height-paddingBottom-paddingTop-last.height)
   }
  }
  override fun dispatchKeyEvent(event:KeyEvent):Boolean {
   val navigation=event.action==KeyEvent.ACTION_DOWN&&event.keyCode in setOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_PAGE_UP,KeyEvent.KEYCODE_PAGE_DOWN,KeyEvent.KEYCODE_MOVE_HOME,KeyEvent.KEYCODE_MOVE_END)
   if(navigation){latestAfterLayout=null;keyboardOrigin=firstVisiblePosition to (getChildAt(0)?.top?:0)}
   return try{super.dispatchKeyEvent(event)}finally{keyboardOrigin=null}
  }
 }.apply{
  adapter=rows;dividerHeight=0
  setOnScrollListener(object:AbsListView.OnScrollListener{
   override fun onScrollStateChanged(view:AbsListView?,state:Int){rows.viewport();userScrolling=state!=AbsListView.OnScrollListener.SCROLL_STATE_IDLE;if(userScrolling){restoringPosition=null;latestAfterLayout=null}}
   override fun onScroll(view:AbsListView?,first:Int,visible:Int,total:Int){
    rows.viewport()
    val movedByKey=keyboardOrigin?.let{it!=(first to (view?.getChildAt(0)?.top?:0))}==true
    if((userScrolling||movedByKey)&&restoringPosition==null&&(view?.childCount?:0)>0)followLatest=historyOffset==0&&total>0&&first+visible>=total&&view!!.getChildAt(view.childCount-1).bottom<=view.height-view.paddingBottom
    if(total>0&&first+visible>=total)post{onReadPositionChanged()}
   }
  });setBackgroundColor(EpocTheme().paper)
 }

 private val renderTask=Runnable{snapshot()}
 private val saveDraft=Runnable{persistDraft(false)}
 private val poll=object:Runnable{override fun run(){if(visible()){refresh();main.postDelayed(this,5000)}}}
 private companion object{
  val work=Executors.newSingleThreadExecutor()
  val drafts=Executors.newSingleThreadExecutor()
  val streams=Executors.newFixedThreadPool(2)
 }
 init{
  orientation=VERTICAL;visibility=GONE
  status.textSize=12f;status.setPadding(dp(10),dp(5),dp(10),dp(5));status.visibility=GONE;addView(status)
  addView(ConversationViewport(context,ContentZoom(context,"Agent",list),unreadNavigation,::updateUnreadViewport),LayoutParams(-1,0,1f));addView(controls)
  input.apply{imeOptions=imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;Ui.watch(this,"agent-hint"){hint=AgentUi.word(AgentWord.INPUT);contentDescription=hint};setOnKeyListener{_,key,e->if(key==KeyEvent.KEYCODE_ENTER&&!e.isShiftPressed){if(e.action==KeyEvent.ACTION_DOWN&&e.repeatCount==0)send();true}else false};addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){if(!changing){editing++;nextDraftRevision();renderStatus();main.removeCallbacks(saveDraft);main.postDelayed(saveDraft,200)}};override fun afterTextChanged(s:Editable?){} })}
  addView(composer,LayoutParams(-1,-2).apply{setMargins(dp(6),dp(2),dp(6),dp(6))})
  Ui.watch(this,"agent-localization"){renderStatus();renderControls()}
  UiStyle.watch(this,"agent-theme"){setBackgroundColor(UiStyle.current().paper);status.setTextColor(UiStyle.current().ink);status.setBackgroundColor(UiStyle.current().surface);list.setBackgroundColor(UiStyle.current().paper)}
  refreshSources()
 }
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private fun canSend()=source?.let{it.enabled&&it.canSend}==true&&supports(AgentCapability.SEND)&&io.binding()==server&&protocol&&draftLoaded&&session.isNotEmpty()&&!authPaused&&!sendInFlight&&!admissionUncertain
 override fun menuCommands():List<EpocCommand>{
  fun command(id:String,key:AgentWord,group:String="Beeld",path:List<String> = emptyList(),enabled:()->Boolean={true},action:()->Unit)=EpocCommand(AgentUi.word(key),id=id,shortcutKey=when(id){"chat.new"->KeyEvent.KEYCODE_N;"chat.choose"->KeyEvent.KEYCODE_K;"chat.older"->KeyEvent.KEYCODE_PAGE_UP;"chat.send"->KeyEvent.KEYCODE_ENTER;else->0},shortcutLabel=when(id){"chat.new"->"Ctrl+N";"chat.choose"->"Ctrl+K";"chat.older"->"Ctrl+PageUp";"chat.send"->"Ctrl+Enter";"chat.interrupt"->"Esc";else->null},group=group,menuPath=path,enabledNow=enabled,action=action)
  return listOf(
   command("chat.choose",AgentWord.SESSIONS,enabled={sources.isNotEmpty()}){source?.let{openSource(it.raw)}?:chooseSources()},
   command("chat.new",AgentWord.NEW,"Bestand",enabled={protocol&&sources.any{it.enabled&&it.canSend&&supports(AgentCapability.SEND,it)}&&!authPaused}){newSession()},
   command("chat.sources",AgentWord.SOURCES,"Extra",enabled={io.configured()}){chooseSources()},
   command("chat.refresh",AgentWord.REFRESH,enabled={io.configured()}){refreshManual()},
   command("chat.send",AgentWord.SEND,"Bericht",enabled={canSend()&&input.text.isNotBlank()}){send()},
   command("chat.older",AgentWord.OLDER,path=listOf("Geschiedenis"),enabled={supports(AgentCapability.HISTORY)&&session.isNotEmpty()&&historyMore&&!historyLoading}){older()},
   command("chat.agent.newer",AgentWord.NEWER,path=listOf("Geschiedenis"),enabled={supports(AgentCapability.HISTORY)&&historyOffset>0&&!historyLoading}){followLatest=false;loadHistory((historyOffset-100).coerceAtLeast(0))},
   command("chat.agent.runs",AgentWord.RUNS,path=listOf("Agent"),enabled={session.isNotEmpty()&&supportsRuns()}){runPicker(0)},
   command("chat.interrupt",AgentWord.STOP,"Bericht",enabled={supports(AgentCapability.CANCEL)&&protocol&&source?.canSend==true&&!authPaused&&selectedRun.isNotEmpty()}){interrupt()},
   command("chat.agent.receipts",AgentWord.RECEIPTS,path=listOf("Agent"),enabled={supports(AgentCapability.RECEIPTS)}){receipts()}
  )+profileCommands()+currentControls.map{controlCommand(it)}+rows.activityCommand
 }
 /** Bestand › New session with › one entry per writable Hermes profile; labels are provider data, not catalog text. */
 private fun profileCommands():List<EpocCommand>{val path=listOf(UiStyle.label("New session with","Nieuwe sessie met"));return writableSources().map{s->EpocCommand(s.label+(if(s.profile.isNotBlank()&&s.profile!=s.label)" · "+s.profile else ""),id="chat.new.profile."+agentHash(s.providerId+"\u0000"+s.id).take(12),group="Bestand",menuPath=path,enabledNow={protocol&&!authPaused&&writableSources().any{it.id==s.id&&it.providerId==s.providerId}}){writableSources().firstOrNull{it.id==s.id&&it.providerId==s.providerId}?.let{newSession(it)}}}}
 /** Esc stops the selected run once focused children (activity rows, editor) leave the key unhandled. */
 override fun dispatchKeyEvent(event:KeyEvent):Boolean{if(super.dispatchKeyEvent(event))return true;if(event.keyCode!=KeyEvent.KEYCODE_ESCAPE)return false;val stop=menuCommands().firstOrNull{it.id=="chat.interrupt"}?:return false;if(stop.enabledNow?.invoke()!=true)return false;if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0)stop.action();return true}
 fun focusComposer(){input.requestFocus()}
 fun executeCommand(id:String){menuCommands().firstOrNull{it.id==id}?.let{if(it.enabled&&(it.enabledNow?.invoke()!=false))it.action()}}
 override fun statusText():CharSequence= listOfNotNull(source?.let{"${it.label} · ${it.profile}"},source?.let{if(!it.enabled)AgentUi.word(AgentWord.UNAVAILABLE)else if(!it.canSend)AgentUi.word(AgentWord.READ_ONLY)else null},latestRun?.optString("status")?.takeIf{it.isNotEmpty()}?.let{AgentUi.state(it)},latestRun?.optString("streamState")?.takeIf{it.isNotEmpty()}?.let{AgentUi.state(it)},lastError?.let{agentFailureLabel(it)},if(observationPaused)AgentUi.word(AgentWord.REVIEW)else null).joinToString("\n")
 override fun feedbackContext()=JSONObject().put("agentSourceId",source?.id).put("agentSessionId",session).put("agentRunId",selectedRun).put("agentStreamState",latestRun?.optString("streamState"))
 fun handles(sourceId:String)=sources.any{it.id==sourceId}
 /** UI captures the latest editor; callers may await the returned storage fence off the UI thread. */
 fun flushDrafts():java.util.concurrent.Future<*> {persistDraft(true);return drafts.submit{}}
 fun suspendWork(){dialog?.dismiss();creationDialog?.dismiss();creationDialog=null;saveReadingPosition();displayedUnreadIdentities=emptySet();rows.setActive(false);rows.dismissDetails();persistDraft(true);stopObservation();cancelReads();epoch++;activationTarget="";session="";draftLoaded=false;draftRevision=0;sendInFlight=false;admissionUncertain=false;currentControls=emptyList()}
 fun refreshManual(){authPaused=false;observationPaused=false;retryAt=0;refreshNative=true;refreshSources();refresh()}
 fun refreshBinding(){rows.setActive(visible()&&!authPaused);refreshSources();if(visible())refresh()}
 fun refreshSources(){
  val bound=io.binding();if(loadingSources&&server==bound)return;loadingSources=true
  if(server!=bound){serverCapabilities=JSONObject();protocol=false;persistDraft(true);stopObservation();cancelReads();creationDialog?.dismiss();creationDialog=null;server=bound;source=null;activationTarget="";draftLoaded=false;draftRevision=0;session="";selectedRun="";epoch++;refreshOwner=null;sendInFlight=false;changing=true;input.setText("");changing=false;authPaused=false;sources=emptyList()}
  work.execute{
   var failure:AgentFailure?=null
   try{if(io.configured()){val capabilities=io.request(bound,"/v1/capabilities");main.post{if(server==bound){serverCapabilities=capabilities;protocol=true}};val v=io.request(bound,"/v1/chat/sources");store.putSources(bound,v.optJSONArray("sources")?:JSONArray())}}catch(e:Exception){failure=e as?AgentFailure?:AgentFailure(code="agent_invalid_sources")}
   val cached=store.sources(bound);main.post{if(server!=bound)return@post;loadingSources=false;inventoryReady=true;sources=cached;val replacement=source?.let{old->cached.find{it.id==old.id&&it.providerId==old.providerId}}
    if(source!=null&&replacement?.scope(server)!=source?.scope(server)){persistDraft(true);stopObservation();cancelReads();epoch++;refreshOwner=null;sendInFlight=false;creationDialog?.dismiss();creationDialog=null;source=replacement;activationTarget="";session="";draftRevision=0;selectedRun="";currentControls=emptyList();claimedControls=emptySet();respondingControls.clear();controlCommands.clear();runStates=emptyMap();latestRun=null;changing=true;input.setText("");changing=false;draftLoaded=false;input.isEnabled=false;rows.update(emptyList())}else source=replacement;if(failure!=null){lastError=failure;if(failure!!.status in listOf(401,403))authPaused=true};onSourcesChanged();renderStatus()}
  }
 }
 fun activate(conversation:Conversation){
  val s=sources.find{it.id==conversation.sourceId&&it.providerId==conversation.provider.ifEmpty{"hermes"}}
  if(s==null||providers.find(s)==null){
   suspendWork()
   source=null;selectedRun="";latestRun=null;runStates=emptyMap()
   unreadTarget=UnreadTarget(UnreadLocation.UNKNOWN)
   changing=true;input.setText("");changing=false
   rows.setScope("");rows.update(emptyList())
   lastError=AgentFailure(code=if(s==null)"agent_source_unavailable" else "agent_provider_unsupported")
   renderControls();renderStatus();return
  }
  val binding=server;val scope=s.scope(binding);val target="$scope/${conversation.id}"
  if(activationTarget==target){source=s;renderStatus();return}
  saveReadingPosition();persistDraft(true);stopObservation();cancelReads();epoch++;refreshOwner=null;sendInFlight=false
  rows.setScope(target);source=s;activationTarget=target;session="";selectedRun="";selectedExplicit=false;historyOffset=readingPositions[target]?.offset?:0;restoringPosition=readingPositions[target];followLatest=restoringPosition?.follow?:true;historyMore=true;historyLoading=false;historyFailed=false;requestedHistoryOffset=null;failedHistoryOffset=null;userScrolling=false;keyboardOrigin=null;seekingFirst=false;unreadTarget=UnreadTarget(UnreadLocation.UNKNOWN);observationPaused=false;authPaused=false;lastError=null;currentControls=emptyList();claimedControls=emptySet();respondingControls.clear();controlCommands.clear();latestRun=null
  draftLoaded=false;draftRevision=0;changing=true;input.setText("");changing=false;input.isEnabled=false;rows.update(emptyList());val g=epoch
  val draftFence=drafts.submit{}
  work.execute{
   draftFence.get()
   if(epoch!=g)return@execute
   val bound=store.bindSession(binding,conversation.id,scope)
   val draft=if(bound)store.sessionDraft(scope,conversation.id)else null
   main.post{
    if(epoch!=g||activationTarget!=target)return@post
    if(draft==null){lastError=AgentFailure(code="agent_session_binding_changed");renderStatus();return@post}
    session=conversation.id;draftRevision=draft.revision;changing=true;input.setText(draft.text);input.setSelection(draft.cursor.coerceIn(0,draft.text.length));changing=false;draftLoaded=true
    renderStatus();snapshot();refresh();input.requestFocus()
   }
  }
 }
 /** A popup handoff can update the draft of the session already on screen. */
 fun reloadSharedDraft() {
  val selected = source ?: return
  val id = session.ifEmpty { return }
  val scope = selected.scope(server)
  val generation = epoch
  work.execute {
   val draft = store.sessionDraft(scope,id)
   main.post {
    if (epoch!=generation || !draftLoaded || draft.revision<=draftRevision) return@post
    draftRevision=draft.revision
    changing=true
    input.setText(draft.text)
    input.setSelection(draft.cursor.coerceIn(0,draft.text.length))
    changing=false
    renderStatus()
   }
  }
 }
 fun readingLatest(id:String)=session==id&&visible()&&hasWindowFocus()&&historyOffset==0&&followLatest&&!seekingFirst&&!historyLoading&&rows.count>0&&list.lastVisiblePosition>=rows.count-1
 fun displayedIdentities()=displayedUnreadIdentities.toSet()
 private fun visible()=isAttachedToWindow&&isShown&&windowVisibility==VISIBLE&&LiveUpdates.active&&!LiveUpdates.authenticationBlocked&&(hasWindowFocus()||dialog?.isShowing==true)
 private fun visibilityChanged(){rows.setActive(visible()&&!authPaused);main.removeCallbacks(poll);if(visible()){main.post(poll)}else{stopObservation();cancelReads();persistDraft(true)}}
 override fun onAttachedToWindow(){super.onAttachedToWindow();visibilityChanged()}
 override fun onDetachedFromWindow(){rows.setActive(false);rows.dismissDetails();main.removeCallbacks(poll);main.removeCallbacks(renderTask);main.removeCallbacks(saveDraft);persistDraft(true);stopObservation();cancelReads();dialog?.dismiss();dialog=null;creationDialog?.dismiss();creationDialog=null;super.onDetachedFromWindow()}
 override fun onWindowFocusChanged(hasWindowFocus:Boolean){super.onWindowFocusChanged(hasWindowFocus);visibilityChanged()}
 override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);if(isAttachedToWindow)visibilityChanged()}
 override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(isAttachedToWindow)visibilityChanged()}
 private fun persistDraft(sync:Boolean){main.removeCallbacks(saveDraft);if(changing||!draftLoaded||session.isEmpty())return;val s=source?:return;val scope=s.scope(server);val id=session;val text=input.text.toString();val cursor=input.selectionStart.coerceAtLeast(0);val rev=draftRevision;drafts.execute{store.saveDraft(scope,id,text,cursor,rev)}}
 private fun accepted(action:AgentAction){
  val s=source?:return;if(action.scope!=s.scope(server)||action.status!="accepted")return
  if(action.kind=="run.create"&&action.target==session){stopObservation();selectedRun=action.receipt?.optString("runId").orEmpty();selectedExplicit=true;val revision=action.draftRevision;if(revision==draftRevision){changing=true;input.setText("");changing=false}}
 }
 private fun stopObservation(){observation?.cancel();observation=null;observationRun="";observationGeneration=-1}
 private fun cancelReads(){
  refreshCancel?.cancel();historyCancel?.cancel();refreshOwner=null;historyCancel=null
  if(historyLoading){failedHistoryOffset=requestedHistoryOffset;historyFailed=true;seekingFirst=false}
  requestedHistoryOffset=null;historyLoading=false;renderUnreadNavigation()
 }
 private fun laterSnapshot(){main.removeCallbacks(renderTask);main.postDelayed(renderTask,120)}
 private fun renderStatus(){
  renderUnreadNavigation()
  Ui.watch(status,"agent-state"){
   val error=lastError
   val actionable=error!=null&&(error.status in listOf(401,403,409,507)||error.code in listOf("agent_session_binding_changed","agent_local_storage_error","agent_recovery_failed","agent_source_unavailable","agent_provider_unsupported"))
   status.text=when {
    admissionUncertain->AgentUi.word(AgentWord.UNCERTAIN)
    actionable->agentFailureLabel(error!!)
    currentControls.any{it.identity !in claimedControls && it.identity !in respondingControls}->UiStyle.label("Agent needs your attention", "Agent vraagt je aandacht")
    sendInFlight || latestRun?.optString("status") in listOf("queued","started","running")->AgentUi.word(AgentWord.WORKING)
    draftLoaded&&!supports(AgentCapability.SEND)->AgentUi.word(AgentWord.READ_ONLY)
    else->""
   }
   // Approval actions remain visible below the transcript. In a short IME viewport their
   // duplicate attention banner and the working summary yield space; uncertainty/errors do not.
   status.visibility=if(status.text.isEmpty()||compactConversationTyping&&!admissionUncertain&&!actionable)GONE else VISIBLE
  }
  composer.destination(source?.let{"${it.label} · ${it.profile}"}?:AgentUi.word(AgentWord.NO_SESSION))
  composer.destination.visibility=if(compactConversationTyping)GONE else VISIBLE
  input.maxLines=if(compactConversationTyping)1 else 4
  input.isEnabled=draftLoaded&&supports(AgentCapability.SEND)&&source?.let{it.enabled&&it.canSend}==true
  rows.setAdmissionPending(sendInFlight&&protocol&&!authPaused&&!admissionUncertain&&currentControls.isEmpty()&&source?.let{it.enabled&&it.canSend}==true);composer.refresh();NativeToolbar.refresh(controls);rows.setActive(visible()&&!authPaused&&source?.let{it.enabled&&it.canSend}==true)
 }
 private fun controlAvailable(control:AgentControl,scope:String):Boolean = supports(if(control.kind=="approval")AgentCapability.APPROVALS else AgentCapability.QUESTIONS)&&protocol&&io.binding()==server&&session.isNotEmpty()&&source?.let{it.scope(server)==scope&&it.enabled&&it.canSend}==true&&!authPaused&&lastError==null&&control.identity !in claimedControls&&control.identity !in respondingControls&&currentControls.any{it.identity==control.identity}&&runStates[control.runId]?.let{AgentControl.current(it,System.currentTimeMillis(),it.optLong("clientFetchedAt")).any{p->p.identity==control.identity}}==true
 private fun controlCommand(control:AgentControl):EpocCommand{
  val locale=Ui.locale().toLanguageTag();if(controlLocale!=locale){controlLocale=locale;controlCommands.clear()}
  val scope=source?.scope(server).orEmpty();val key="$scope/${control.identity}"
  return controlCommands.getOrPut(key){EpocCommand(AgentUi.word(if(control.kind=="clarify")AgentWord.QUESTION else AgentWord.APPROVAL),id="chat.agent.control.${agentHash(control.identity)}",group="Bericht",menuPath=listOf("Agent"),enabledNow={controlAvailable(control,scope)}){if(controlAvailable(control,scope))currentControls.firstOrNull{it.identity==control.identity}?.let{prompt(it)}}}
 }
 private fun renderControls(){
  controls.removeAllViews();val scope=source?.scope(server)?:return
  controlCommands.keys.retainAll(currentControls.map{"$scope/${it.identity}"}.toSet())
  for(control in currentControls){val command=controlCommand(control);controls.addView(NativeToolbar.selector(context,command){AgentUi.word(if(control.kind=="clarify")AgentWord.QUESTION else AgentWord.APPROVAL)}.apply{minimumHeight=dp(48);minHeight=dp(48)},LayoutParams(-1,-2))}
 }
 private fun snapshot(){val s=source?:return;val scope=s.scope(server);val id=session;if(id.isEmpty())return;val g=epoch;val version=++snapshotVersion;val selected=selectedRun;val offset=historyOffset
  work.execute{try{
   val runs=store.recentRuns(scope,id);val run=selected.takeIf{it.isNotEmpty()}?.let{store.run(scope,it)}?:runs.firstOrNull()
   val ev=run?.let{store.eventRows(scope,it.getString("id"))}.orEmpty();val page=store.history(scope,id,offset);val nextRows=AgentProjection.rows(page,listOfNotNull(run),if(run==null)emptyMap()else mapOf(run.getString("id") to ev));val unresolved=store.unresolved(scope,"run.create",id)
   val pending=(runs+listOfNotNull(run)).distinctBy{it.getString("id")}.flatMap{AgentControl.current(it,System.currentTimeMillis(),it.optLong("clientFetchedAt"))}
   val claimed=pending.filter{store.claimed(scope,it.identity)}.map{it.identity}.toSet()
   main.post{if(epoch!=g||session!=id||snapshotVersion!=version)return@post;val restore=restoringPosition;val follow=restore?.follow?:followLatest;val first=restore?.first?:list.firstVisiblePosition;val y=restore?.top?:list.getChildAt(0)?.top?:0
    val ordered=nextRows.filter{it.role=="assistant"&&it.key.startsWith("history:")}.map{it.key.removePrefix("history:")}
    val pages=unreadPages.getOrPut(unreadEvidence){mutableMapOf()};pages[offset]=ordered
    val destination=agentUnreadDestination(if(unreadKnown)unreadPending else null,pages,unreadForced)
    unreadDestinationOffset=destination.offset;unreadTarget=destination.target
    val divider=unreadTarget.id?.takeIf{unreadDestinationOffset==offset}?.let{"history:$it"};rows.setUnread(divider)
    rows.update(nextRows);displayedUnreadIdentities=agentUnreadIdentities(page,runs,System.currentTimeMillis());rows.setActive(visible()&&!authPaused&&source?.let{it.enabled&&it.canSend}==true);if(seekingFirst&&!historyLoading&&unreadTarget.location==UnreadLocation.READY){seekingFirst=false;firstUnread()}else if(seekingFirst&&!historyLoading){seekingFirst=false;list.setSelectionFromTop(first,y)}else if(follow&&offset==0){latestAfterLayout=LatestLayout(g,version);list.setSelection(rows.count-1)}else list.setSelectionFromTop(first,y);restoringPosition=null;latestRun=run;selectedRun=run?.optString("id").orEmpty();runStates=(runs+listOfNotNull(run)).associateBy{it.getString("id")};admissionUncertain=unresolved;claimedControls=claimed;currentControls=pending.filter{supports(if(it.kind=="approval")AgentCapability.APPROVALS else AgentCapability.QUESTIONS)};renderControls();renderStatus();list.post{onReadPositionChanged()};if(run!=null&&visible()&&!authPaused)observe(run)}
  }catch(e:Exception){main.post{if(epoch==g){lastError=AgentFailure(code="agent_local_storage_error");renderStatus()}}}}
 }
 fun refresh(){val s=source?:return;if(!s.enabled||!visible()||!protocol||session.isEmpty()||refreshOwner!=null||historyLoading||authPaused||System.currentTimeMillis()<retryAt||!io.configured())return;val owner=Any();val cancellation=AgentCancellation();refreshCancel=cancellation;refreshOwner=owner;val selected=selectedRun;val offset=historyOffset;val binding=server;val id=session;val g=epoch;val force=refreshNative;refreshNative=false;val explicitlySelected=selectedExplicit;val scope=s.scope(binding);val readRuns=supportsRuns()
  work.execute{var failure:AgentFailure?=null;try{
   val adapter=provider(s)
   val details=if(supports(AgentCapability.SESSIONS,s)) {
    adapter.read(io,binding,s,AgentQuery.Session(id),cancellation).also {
     require(it.getString("id")==id && it.optString("sourceId",s.id)==s.id)
    }
   } else null
   if(cancellation.cancelled)return@execute
   val history=if(supports(AgentCapability.HISTORY,s))adapter.read(io,binding,s,AgentQuery.History(id,offset),cancellation) else null
   if(cancellation.cancelled)return@execute
   if(details!=null) {
    store.putSession(scope,details)
    if(supports(AgentCapability.HISTORY,s))store.putHistory(scope,id,details)
   }
   history?.let{store.putHistory(scope,id,it)}
   val runs=details?.let { it.optJSONArray("runs") ?: JSONArray() }
   if(runs!=null) {
    store.putRecentRuns(scope,id,runs)
    if(!explicitlySelected&&runs.length()>0)main.post{if(epoch==g&&!selectedExplicit)selectedRun=runs.getJSONObject(0).getString("id")}
   }
   val run=if(explicitlySelected&&selected.isNotEmpty())store.run(scope,selected)
    else runs?.optJSONObject(0)?.let{store.run(scope,it.getString("id"))}?:store.recentRuns(scope,id).firstOrNull()
   if(readRuns&&run!=null) {
    val rid=run.getString("id")
    val fresh=adapter.read(io,binding,s,AgentQuery.Run(rid,force),cancellation)
    require(fresh.getString("id")==rid)
    store.putRun(scope,id,fresh,expectedGeneration=run.optLong("clientGeneration"),allowReset=true)
    if(fresh.optBoolean("payloadRetired")&&supports(AgentCapability.HISTORY,s)) {
     store.gap(scope,rid)
     adapter.read(io,binding,s,AgentQuery.History(id),cancellation).let{store.putHistory(scope,id,it)}
    }
   }
  }catch(e:Exception){failure=e as?AgentFailure?:AgentFailure(code="agent_invalid_session")}
   main.post{if(refreshOwner===owner)refreshOwner=null;if(epoch!=g||cancellation.cancelled)return@post;if(!authPaused||failure?.status in listOf(401,403))lastError=failure;if(failure!=null){authPaused=authPaused||failure!!.status in listOf(401,403);retryAt=System.currentTimeMillis()+maxOf(failure!!.retryMillis,5000)};snapshot()}
  }
 }
 private fun observe(run:JSONObject){
  if(source?.enabled!=true||!supports(AgentCapability.EVENTS)||observationPaused||authPaused||System.currentTimeMillis()<retryAt)return
  if(run.optBoolean("payloadRetired")||run.optString("streamState")=="retired")return
  val rid=run.getString("id");val generation=run.optLong("clientGeneration")
  if(observationRun==rid&&observationGeneration==generation&&observation?.cancelled==false)return
  // An old generation must relinquish ownership even when the replacement is settled.
  stopObservation()
  val settled=run.optString("status") in listOf("completed","failed","cancelled","interrupted","unknown")&&run.optString("streamState")=="settled"
  if(settled&&run.optLong("clientEventRevision",-1)>=run.optLong("projectionRevision",0)&&(!run.optBoolean("gap")||run.opt("gapAck") is String&&run.opt("clientGapAck")==run.opt("gapAck")))return
  val cancellation=AgentCancellation();observation=cancellation;observationRun=rid;observationGeneration=generation
  val s=source?:return;val scope=s.scope(server);val binding=server;val id=session;val g=epoch
  streams.execute{
   fun currentGeneration()=!cancellation.cancelled&&store.run(scope,rid)?.optLong("clientGeneration")==generation
   try{
    val initial=store.run(scope,rid)?:return@execute;if(!currentGeneration())return@execute
    val after=initial.optLong("clientCursor")
    val page=provider(s).read(io,binding,s,AgentQuery.Events(rid,after),cancellation)
    if(!currentGeneration())return@execute
    if(page.optBoolean("gap")&&(page.opt("gapAck") !is String||initial.opt("clientGapAck")!=page.opt("gapAck")))throw AgentFailure(409,"agent_gap")
    store.events(scope,rid,page,generation);main.post{if(epoch==g&&!cancellation.cancelled)laterSnapshot()}
    if(page.optBoolean("hasMore")||settled||!currentGeneration())return@execute
    val cursor=store.run(scope,rid)!!.getLong("clientCursor")
    if(!supports(AgentCapability.STREAM))return@execute
    provider(s).stream(io,binding,s,rid,cursor,cancellation,initial.opt("clientGapAck") as? String){frame->
     if(!currentGeneration())return@stream
     when(frame.type){
      "agent.event"->store.events(scope,rid,JSONObject().put("events",JSONArray().put(frame.value)).put("cursor",frame.id),generation)
      "resync"->throw AgentFailure(409,(frame.value.opt("reason") as? String)?.takeIf{it in listOf("cursor_gap","cursor_ahead")}?:"agent_gap")
     }
     if(frame.type=="agent.event")main.post{if(epoch==g&&!cancellation.cancelled)laterSnapshot()}
    }
   }catch(e:Exception){
    if(!currentGeneration())return@execute
    var failure=e as?AgentFailure?:AgentFailure(code="agent_invalid_stream")
    var recoveredGeneration=generation
    var pause=false
    if(failure.status==409){
     try{
      if(!supports(AgentCapability.HISTORY,s)||!supports(AgentCapability.EVENTS,s))throw AgentFailure(code="agent_recovery_failed")
      val fresh=provider(s).read(io,binding,s,AgentQuery.Run(rid),cancellation);require(fresh.getString("id")==rid)
      if(!currentGeneration())return@execute
      if(!supports(AgentCapability.HISTORY,s)||!supports(AgentCapability.EVENTS,s))throw AgentFailure(code="agent_recovery_failed")
      val history=provider(s).read(io,binding,s,AgentQuery.History(id),cancellation)
      if(!currentGeneration())return@execute
      if(!supports(AgentCapability.HISTORY,s)||!supports(AgentCapability.EVENTS,s))throw AgentFailure(code="agent_recovery_failed")
      val recovered=store.recover(scope,id,fresh,history,generation,failure.code in listOf("cursor_gap","cursor_ahead"))?:return@execute
      recoveredGeneration=recovered.optLong("clientGeneration")
      pause=recovered.optBoolean("clientRepeatedAck")||recovered.opt("clientGapAck") !is String
     }catch(recovery:Exception){
      if(!currentGeneration())return@execute
      failure=recovery as?AgentFailure?:AgentFailure(code="agent_recovery_failed")
      store.gap(scope,rid,expectedGeneration=generation)
     }
    }
    val result=failure;val resultGeneration=recoveredGeneration
    main.post{
     if(epoch!=g||cancellation.cancelled||observation!==cancellation)return@post
     observationGeneration=resultGeneration;lastError=result;authPaused=result.status in listOf(401,403)
     observationPaused=pause;retryAt=System.currentTimeMillis()+maxOf(result.retryMillis,2000);renderStatus();laterSnapshot()
    }
   }finally{main.post{if(observation===cancellation){observation=null;observationRun="";observationGeneration=-1}}}
  }
 }
 fun older(){
  if(session.isEmpty()||!historyMore||historyLoading)return
  followLatest=false;loadHistory(historyOffset+100)
 }
 private fun loadHistory(offset:Int=historyOffset){
  if(source?.enabled!=true||!supports(AgentCapability.HISTORY))return
  if(!visible()||session.isEmpty())return
  val s=source?:return;val scope=s.scope(server);val binding=server;val id=session;val g=epoch
  historyCancel?.cancel();val cancellation=AgentCancellation();historyCancel=cancellation
  requestedHistoryOffset=offset;historyLoading=true;renderUnreadNavigation()
  work.execute{try{
   val page=provider(s).read(io,binding,s,AgentQuery.History(id,offset),cancellation)
   if(cancellation.cancelled)return@execute
   store.putHistory(scope,id,page)
   main.post{
    if(epoch!=g||cancellation.cancelled||historyCancel!==cancellation)return@post
    historyCancel=null;requestedHistoryOffset=null;failedHistoryOffset=null;historyLoading=false;historyFailed=false;historyOffset=offset
    historyMore=(page.optJSONObject("page")?.optJSONObject("pagination")?.optInt("returned",0)?:0)>=100
    lastError=null;snapshot()
   }
  }catch(e:Exception){main.post{
   if(epoch!=g||cancellation.cancelled||historyCancel!==cancellation)return@post
   historyCancel=null;requestedHistoryOffset=null;failedHistoryOffset=offset;historyLoading=false;historyFailed=true;seekingFirst=false
   lastError=e as?AgentFailure?:AgentFailure(code="agent_history_unavailable");snapshot()
  }}}
 }

 private fun sourceRow(s:AgentSource,v:JSONObject)=JSONObject(v.toString()).put("sourceId",s.id).put("providerId",s.providerId).put("sourceLabel",s.label).put("connectionId",s.connection).put("kind","agent").put("enabled",s.enabled).put("canSend",s.canSend).put("contract",false)
 fun openSource(value:JSONObject){refreshSources();val s=AgentSource.parse(value)?:return;if(providers.find(s)==null){host.error(UiStyle.label("This agent provider is not supported by this version.","Deze agentprovider wordt niet ondersteund door deze versie."));return};val binding=io.binding();if(server!=binding){persistDraft(true);stopObservation();cancelReads();server=binding;epoch++;session="";source=null};work.execute{store.putSource(binding,s);val cached=store.sources(binding);main.post{if(server==binding){sources=cached;onSourcesChanged();sessionPage(s,0)}}}}
 private fun chooseSources(){refreshSources();if(sources.isEmpty()){host.error(AgentUi.word(AgentWord.UNAVAILABLE));return};EpocDialogBuilder(context).titleUi{AgentUi.word(AgentWord.SOURCES)}.setItems(sources.map{"${it.label} · ${it.profile}"}.toTypedArray()){_,n->openSource(sources[n].raw)}.negativeUi("Annuleren",null).showUi()}
 private fun sessionPage(s:AgentSource,offset:Int){if(!supports(AgentCapability.SESSIONS,s))return;val binding=server;val scope=s.scope(binding);val g=epoch
  work.execute{var next:Int?=null;var failure:AgentFailure?=null;var items:List<JSONObject>
   try{if(AgentCapability.PROFILES in provider(s).capabilities(serverCapabilities,s)){val profiles=provider(s).read(io,binding,s,AgentQuery.Profiles).getJSONArray("profiles");require((0 until profiles.length()).any{profiles.getJSONObject(it).optString("id")==s.profile&&profiles.getJSONObject(it).optBoolean("available")})};val page=provider(s).read(io,binding,s,AgentQuery.Sessions(offset));val a=page.getJSONArray("sessions");items=(0 until a.length()).map{a.getJSONObject(it)};items.forEach{store.putSession(scope,it)};if(page.opt("nextOffset")is Number)next=page.getInt("nextOffset")}
   catch(e:Exception){failure=e as?AgentFailure?:AgentFailure(code="agent_profile_unavailable");items=store.sessions(scope).drop(offset).take(50)}
   val rows=items;main.post{if(epoch!=g||server!=binding||sources.none{it.scope(server)==scope})return@post;val builder=EpocDialogBuilder(context).titleUi{"${s.label} · ${s.profile}"+(if(failure!=null)" · "+AgentUi.word(AgentWord.OFFLINE)else "")}.itemsUi({(rows.map{it.optString("title",it.getString("id"))}+if(offset>0)listOf(AgentUi.word(AgentWord.PREVIOUS))else emptyList()).toTypedArray()}){_,n->if(n==rows.size)sessionPage(s,(offset-50).coerceAtLeast(0))else onOpenSession(sourceRow(s,rows[n]))}.negativeUi("Annuleren",null);if(s.canSend&&supports(AgentCapability.SEND,s))builder.neutralUi({AgentUi.word(AgentWord.NEW)}){_,_->newSession(s)};next?.let{n->builder.positiveUi({AgentUi.word(AgentWord.NEXT)}){_,_->sessionPage(s,n)}};if(offset>0)builder.messageUi{AgentUi.word(AgentWord.PREVIOUS)+": ${offset-50}"};builder.showUi()}
  }
 }
 private fun canCreate(binding:String,scope:String)=server==binding&&io.binding()==binding&&protocol&&!authPaused&&sources.any{it.scope(binding)==scope&&it.enabled&&it.canSend&&supports(AgentCapability.SEND,it)}
 private fun writableSources()=sources.filter{it.enabled&&it.canSend&&supports(AgentCapability.SEND,it)}
 /** Ctrl+N: pick a Hermes profile (1–9 or arrows + Enter), optional title. A [selected] profile starts at once. */
 private fun newSession(selected:AgentSource?=null){
  val writable=writableSources()
  if(!protocol||writable.isEmpty()){host.error(AgentUi.word(AgentWord.READ_ONLY));return}
  if(selected!=null){createSession(selected,"");return}
  val field=EditText(context).apply{UiStyle.bindText(this);setSingleLine(true);tag="agent-new-title"}
  Ui.watch(field,"agent-title-hint"){field.hint=UiStyle.label("Title (optional)","Titel (optioneel)")}
  val list=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL}
  lateinit var opened:AlertDialog
  fun start(s:AgentSource){opened.dismiss();createSession(s,field.text.toString())}
  val rows=writable.mapIndexed{n,s->TextView(context).apply{
   text=(if(n<9)"${n+1}  " else "    ")+s.label+(if(s.profile.isNotBlank()&&s.profile!=s.label)" · "+s.profile else "");tag="agent-new-profile-${n+1}";textSize=15f;minHeight=dp(40);gravity=android.view.Gravity.CENTER_VERTICAL;setPadding(dp(8),0,dp(8),0)
   isFocusable=true;isClickable=true;setOnClickListener{start(s)}
   setOnFocusChangeListener{v,f->val t=UiStyle.current();v.setBackgroundColor(if(f)t.selection else t.paper);(v as TextView).setTextColor(if(f)t.selectionInk else t.ink)}
   UiStyle.watch(this,"agent-new-profile"){val t=UiStyle.current();setBackgroundColor(if(isFocused)t.selection else t.paper);setTextColor(if(isFocused)t.selectionInk else t.ink)}
   list.addView(this,LinearLayout.LayoutParams(-1,-2))
  }}
  val box=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(8),dp(4),dp(8),dp(4));addView(ScrollView(context).apply{addView(list)},LinearLayout.LayoutParams(-1,0,1f));addView(field)}
  opened=EpocDialogBuilder(context).titleUi{AgentUi.word(AgentWord.NEW)}.setView(box).negativeUi("Annuleren",null).createUi()
  opened.setOnKeyListener{_,key,e->
   val digit=key-KeyEvent.KEYCODE_1
   if(e.action==KeyEvent.ACTION_DOWN&&digit in 0..8&&!field.hasFocus()&&!e.isCtrlPressed){writable.getOrNull(digit)?.let{if(e.repeatCount==0)start(it)};true}
   else if(e.action==KeyEvent.ACTION_DOWN&&key==KeyEvent.KEYCODE_ENTER&&field.hasFocus()){if(e.repeatCount==0)(writable.getOrNull(rows.indexOfFirst{it.isFocused}.takeIf{it>=0}?:writable.indexOf(source).coerceAtLeast(0))?:writable.first()).let{start(it)};true}
   else false
  }
  opened.setOnShowListener{(rows.getOrNull(writable.indexOf(source))?:rows.first()).requestFocus()}
  creationDialog=opened;opened.showUi()
 }
 private fun createSession(s:AgentSource,title:String){if(!protocol||AgentCapability.SEND !in provider(s).capabilities(serverCapabilities,s)||!s.enabled||!s.canSend){host.error(AgentUi.word(AgentWord.READ_ONLY));return};val binding=server;val scope=s.scope(binding);val g=epoch
  if(!canCreate(binding,scope))return
  work.execute{try{require(epoch==g&&canCreate(binding,scope)){"agent_binding_changed"};require(!store.unresolved(scope,"session.create","")){"agent_uncertain_session"};val body=JSONObject().put("opId",UUID.randomUUID().toString());if(title.isNotBlank())body.put("title",title);val result=actions.dispatch(binding,s,"session.create","",body);val projected=result.action.receipt?.optString("sessionId")?.let{store.session(scope,it)};main.post{if(epoch==g&&server==binding&&sources.any{it.scope(server)==scope}){lastError=result.failure;if(result.action.status=="accepted"){projected?.let{onOpenSession(sourceRow(s,it))}}else receipts(s);snapshot()}}}catch(e:Exception){main.post{host.error(e.message?:AgentUi.word(AgentWord.ERROR))}}}
 }
 private fun send(){val s=source?:return;val id=session;if(!canSend()||input.text.isBlank())return;val revision=draftRevision;val text=input.text.toString();if(text.toByteArray(Charsets.UTF_8).size>65536){host.error(AgentUi.word(AgentWord.ERROR));return};persistDraft(true);sendInFlight=true;renderStatus();val binding=server;val scope=s.scope(binding);val g=epoch
  work.execute{try{if(epoch!=g||io.binding()!=binding)return@execute;require(!store.unresolved(scope,"run.create",id)){"agent_uncertain_admission"};if(epoch!=g)return@execute;val result=actions.dispatch(binding,s,"run.create",id,JSONObject().put("opId",UUID.randomUUID().toString()).put("input",text),draftTarget=id,draftRevision=revision);main.post{if(epoch==g){sendInFlight=false;accepted(result.action)};if(epoch==g){lastError=result.failure;if(result.action.status=="accepted"){stopObservation();selectedRun=result.action.receipt?.optString("runId").orEmpty();};snapshot();refresh()}}}catch(e:Exception){main.post{if(epoch==g){sendInFlight=false;host.error(e.message?:AgentUi.word(AgentWord.ERROR));snapshot()}}}}
 }
 fun interrupt(){if(!protocol||!supports(AgentCapability.CANCEL)||!visible()||authPaused)return;val s=source?:return;val run=selectedRun;if(run.isEmpty()||!s.canSend||!s.enabled)return;val binding=server;val g=epoch;work.execute{try{if(epoch!=g||io.binding()!=binding)return@execute;val result=actions.dispatch(binding,s,"stop",run,JSONObject().put("opId",UUID.randomUUID().toString()).put("kind","stop"));main.post{if(epoch==g){lastError=result.failure;refresh()}}}catch(e:Exception){main.post{host.error(e.message?:AgentUi.word(AgentWord.ERROR))}}}}
 private fun prompt(control:AgentControl){val s=source?:return;val binding=server;val scope=s.scope(binding);val g=epoch;val target="question:${control.identity}";work.execute{val draft=store.draft(scope,target);var revision=maxOf(store.draftRevision(scope,target),System.currentTimeMillis()*1000);main.post{if(epoch!=g||!visible())return@post
  dialog=AgentUi.prompt(context,control,draft,{controlCommand(control).enabledNow?.invoke()==true},{text,cursor->val rev=++revision;drafts.execute{store.saveDraft(scope,target,text,cursor,rev)}},{p,answer,choice->respondingControls+=p.identity;NativeToolbar.refresh(controls);val rev=revision;work.execute{try{if(epoch!=g||io.binding()!=binding)return@execute;val result=actions.answer(binding,s,p,answer,choice,rev);main.post{if(epoch!=g)return@post;respondingControls-=p.identity;lastError=result.failure;currentControls=currentControls.filterNot{it.identity==p.identity};renderControls();refresh()}}catch(e:Exception){main.post{respondingControls-=p.identity;host.error(e.message?:AgentUi.word(AgentWord.ERROR));refresh()}}}})
 }}}
 private fun runPicker(offset:Int){if(!supportsRuns())return;val s=source?:return;val scope=s.scope(server);val binding=server;val id=session;val g=epoch
  work.execute{var next:Int?=null;val runs=try{val page=provider(s).read(io,binding,s,AgentQuery.Runs(id,offset));require(page.getString("sessionId")==id);val a=page.getJSONArray("runs");require(a.length()<=50);val items=(0 until a.length()).map{a.getJSONObject(it)};items.asReversed().forEach{store.putRun(scope,id,it)};next=(page.opt("nextOffset") as? Number)?.toInt();items}catch(_:Exception){store.runs(scope,id,offset,51.coerceAtMost(100)).also{if(it.size>50)next=offset+50}.take(50)}
   main.post{if(epoch!=g)return@post;fun labels():Array<String>{val labels=runs.map{AgentUi.state(it.optString("status"))+" · "+it.getString("id")}.toMutableList();if(offset>0)labels+=AgentUi.word(AgentWord.PREVIOUS);if(next!=null)labels+=AgentUi.word(AgentWord.NEXT);return labels.toTypedArray()}
    EpocDialogBuilder(context).titleUi{AgentUi.word(AgentWord.RUNS)}.itemsUi({labels()}){_,n->if(n<runs.size){stopObservation();selectedRun=runs[n].getString("id");selectedExplicit=true;snapshot();refresh()}else if(offset>0&&n==runs.size)runPicker((offset-50).coerceAtLeast(0))else next?.let{runPicker(it)}}.negativeUi("Sluiten",null).showUi()
   }
  }
 }
 private fun receipts(s:AgentSource?=source,offset:Int=0){s?:return;if(!supports(AgentCapability.RECEIPTS,s))return;val scope=s.scope(server);val binding=server;val g=epoch;work.execute{val items=store.actions(scope,offset=offset,limit=51);main.post{if(epoch!=g||server!=binding||sources.none{it.scope(server)==scope})return@post
  val page=items.take(50);fun labels():Array<String>{val labels=page.map{"${AgentUi.state(it.kind)} · ${AgentUi.state(it.status)} · ${it.opId}"}.toMutableList();if(offset>0)labels+=AgentUi.word(AgentWord.PREVIOUS);if(items.size>50)labels+=AgentUi.word(AgentWord.NEXT);return labels.toTypedArray()}
  EpocDialogBuilder(context).titleUi{AgentUi.word(AgentWord.RECEIPTS)}.itemsUi({labels()}){_,n->if(n>=page.size){if(offset>0&&n==page.size)receipts(s,(offset-50).coerceAtLeast(0))else receipts(s,offset+50)}else{val a=page[n];work.execute{if(epoch!=g||io.binding()!=binding)return@execute;val result=actions.reconcile(binding,s,a.opId);val projected=result.action.receipt?.optString("sessionId")?.let{store.session(scope,it)};main.post{if(epoch!=g||server!=binding||sources.none{it.scope(server)==scope})return@post;lastError=result.failure;accepted(result.action);if(result.action.status=="accepted"&&a.kind=="session.create")projected?.let{onOpenSession(sourceRow(s,it))};AgentUi.detail(context,result.action.receipt?.toString(2)?:result.action.body.toString(2));snapshot();refresh()}}}}.negativeUi("Sluiten",null).showUi()}}}
}
