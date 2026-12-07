package nl.tader.chat
import android.app.AlertDialog
import android.content.Context
import android.os.*
import android.text.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import org.json.*

class ChatApp:EpocApp{override val name="Chat"
 override fun create(host:EpocHost):View{val chat=ChatWorkspace(host);host.commands(emptyList());return host.shell(name,chat,chat.rightCommands(),chat)}
}

private class ChatWorkspace(val host:EpocHost):LinearLayout(host.activity),FeedbackContextProvider,AgentContextProvider,LiveRefreshProvider,EpocCommandProvider,EpocStatusProvider{
 override fun agentContext():JSONObject {val c=current();val refs=JSONObject().put("conversationId",active).put("sourceId",c?.sourceId?:"").put("threadId",thread).put("replyToId",replyTo);val excerpt=if(agentMode())""else store.messages(active,thread,20).joinToString("\n"){it.optString("text")}.takeLast(16000);return JSONObject().put("kind",if(agentMode())"agent"else"chat").put("label",c?.title?:"Chat").put("refs",refs).put("excerpt",excerpt)}
 override fun feedbackContext():JSONObject {if(agentMode())return agents!!.feedbackContext().put("conversationId",active).put("openTabs",JSONArray(open));return JSONObject().put("conversationId",active).put("openTabs",JSONArray(open)).put("collection",collection).put("transcriptScroll",scroll.position())}

 private val baseCommands:List<EpocCommand> by lazy {listOf(
  EpocCommand("Nieuw gesprek",id="chat.new",shortcutKey=KeyEvent.KEYCODE_N,shortcutLabel="Ctrl+N"){newConversation()},
  EpocCommand("Exacte ontvanger / sessie…",id="chat.exact"){newConversation(exact=true)},
  EpocCommand("Gesprekken",id="chat.choose",group="Beeld",shortcutKey=KeyEvent.KEYCODE_K,shortcutLabel="Ctrl+K"){choose()},
  EpocCommand("Ongelezen gesprekken",id="chat.choose.unread",group="Beeld",shortcutKey=KeyEvent.KEYCODE_K,shortcutShift=true,shortcutLabel="Ctrl+Shift+K"){chooseUnread()},
  EpocCommand("Volgend ongelezen gesprek",id="chat.nextUnread",group="Beeld",shortcutKey=KeyEvent.KEYCODE_U,shortcutShift=true,shortcutLabel="Ctrl+Shift+U"){nextUnread()},
  EpocCommand("Eerste ongelezen",id="chat.firstUnread",group="Beeld",shortcutKey=KeyEvent.KEYCODE_U,shortcutLabel="Ctrl+U",enabledNow={active.isNotEmpty()}){firstUnread()},
  EpocCommand("Naar nieuwste",id="chat.latest",group="Beeld",shortcutKey=KeyEvent.KEYCODE_MOVE_END,shortcutLabel="Ctrl+End",enabledNow={active.isNotEmpty()}){jumpLatest()},
  EpocCommand("Gesprekstabel links",id="chat.table.split",group="Beeld",checkedNow={prefs.getBoolean("tableSplit",false)}){prefs.edit().putBoolean("tableSplit",!prefs.getBoolean("tableSplit",false)).apply();render()},
  EpocCommand("Terug naar gesprek",id="chat.table.back",group="Beeld",shortcutLabel="Esc",enabledNow={tableOpen&&active.isNotEmpty()}){tableOpen=false;render();focusComposer()},
  EpocCommand("Oudere berichten laden",id="chat.older",group="Beeld",menuPath=listOf("Geschiedenis"),shortcutKey=KeyEvent.KEYCODE_PAGE_UP,shortcutLabel="Ctrl+PageUp",enabledNow={active.isNotEmpty()}){older()},
  EpocCommand("Stuur",id="chat.send",group="Bericht",shortcutKey=KeyEvent.KEYCODE_ENTER,shortcutLabel="Ctrl+Enter",enabledNow={if(agentMode())agents!!.menuCommands().first{it.id=="chat.send"}.enabledNow?.invoke()==true else current()?.let{it.enabled&&it.canSend}==true&&input.text.isNotBlank()}){send()},
  EpocCommand("Thread beantwoorden…",id="chat.reply",group="Bericht",enabledNow={!agentMode()&&current()?.let{it.contract&&it.canSend}==true}){reply()},
  EpocCommand("Reageren…",id="chat.reaction",group="Bericht",enabledNow={!agentMode()&&current()?.let{it.enabled&&it.contract&&it.canSend}==true}){chooseReaction()},
  EpocCommand("Terug naar gesprek",id="chat.thread.leave",group="Beeld",enabledNow={thread.isNotEmpty()}){leaveThread()},
  EpocCommand("Markeer ongelezen",id="chat.unread",group="Bericht",enabledNow={active.isNotEmpty()}){markUnread()},
  EpocCommand("Zoeken",id="chat.search",group="Beeld",shortcutKey=KeyEvent.KEYCODE_F,shortcutLabel="Ctrl+F",enabledNow={!agentMode()&&active.isNotEmpty()}){search()},
  EpocCommand("Plakken",id="chat.paste",group="Bericht",shortcutKey=KeyEvent.KEYCODE_V,shortcutShift=true,shortcutLabel="Ctrl+Shift+V",enabledNow={!agentMode()&&input.isEnabled&&clipboardText().isNotEmpty()}){paste()},
  EpocCommand("Tab sluiten",id="chat.tab.close",group="Beeld",menuPath=listOf("Tabs"),shortcutKey=KeyEvent.KEYCODE_W,shortcutLabel="Ctrl+W",enabledNow={active.isNotEmpty()}){closeTab()},
  EpocCommand("Volgende tab",id="chat.tab.next",group="Beeld",menuPath=listOf("Tabs"),shortcutKey=KeyEvent.KEYCODE_TAB,shortcutLabel="Ctrl+Tab",enabledNow={open.size>1}){cycle(false)},
  EpocCommand("Vorige tab",id="chat.tab.previous",group="Beeld",menuPath=listOf("Tabs"),shortcutKey=KeyEvent.KEYCODE_TAB,shortcutLabel="Ctrl+Shift+Tab",shortcutShift=true,enabledNow={open.size>1}){cycle(true)},
  EpocCommand("Indeling…",id="chat.layout",group="Beeld"){layoutSettings()},
  EpocCommand("Vastzetten / losmaken",id="chat.pin",group="Bericht",enabledNow={active.isNotEmpty()},checkedNow={current()?.pinned==true}){pin()},
  EpocCommand("Collecties…",id="chat.collections",group="Bericht",enabledNow={active.isNotEmpty()}){collections()},
  EpocCommand("Alle gesprekken",id="chat.collection.filter",group="Beeld",menuPath=listOf("Collecties")){chooseCollection()},
  EpocCommand("Server instellen…",id="chat.server",group="Extra"){configure()},
  EpocCommand("Stop agent",id="chat.interrupt",group="Bericht",enabledNow={current()?.kind=="agent"}){interrupt()},
  EpocCommand("Vernieuwen",id="chat.refresh",group="Beeld",enabledNow={transport.configured()}){refresh()},
  EpocCommand("Bronnen",id="chat.sources",group="Extra"){sources()},
  EpocCommand("Details",id="chat.details",group="Extra",enabledNow={current()!=null}){details()}
 )}
 /** Rail slots 3-4 differ per mode (human: Zoeken, Plakken; agent: Stop, Activiteit). The other mode's slots stay
  *  registered as static placeholders (enabled=false), which the rail hides; their shortcuts stay inert. */
 private val activityPlaceholder by lazy{EpocCommand(AgentUi.word(AgentWord.ACTIVITY),id="chat.agent.activity",group="Beeld",menuPath=listOf("Hermes")){agents?.executeCommand("chat.agent.activity")}}
 override fun menuOrder()=AppMenus.order("Chat")
 override fun menuCommands():List<EpocCommand>{val agentOn=agentMode();val agent=if(agentOn)agents!!.menuCommands()else emptyList();val overrides=agent.map{it.id}.toSet()
  val modal=if(agentOn)setOf("chat.search","chat.paste")else setOf("chat.interrupt").filter{current()?.kind!="agent"}.toSet()
  val base=baseCommands.filter{it.id !in overrides||it.id=="chat.choose"}.map{if(it.id in modal)it.copy(enabled=false)else it}+if(agentOn)emptyList()else listOf(activityPlaceholder.copy(enabled=false))
  return base.map(::navigationCommand)+agent.filterNot{it.id=="chat.choose"}+open.mapNotNull{id->store.conversation(id)?.let{c->EpocCommand(label(c),id="chat.tab.$id",group="Beeld",menuPath=listOf("Tabs","Open gesprekken"),checkedNow={active==id}){activate(id)}}}}
 private fun navigationCommand(command:EpocCommand)=when(command.id){
  "chat.choose.unread"->command.copy(label=UiStyle.label("Unread conversations","Ongelezen gesprekken"))
  "chat.firstUnread"->command.copy(label=unreadWords("First unread","Eerste ongelezen"))
  "chat.latest"->command.copy(label=unreadWords("Jump to latest","Naar nieuwste"))
  "chat.nextUnread"->command.copy(label=UiStyle.label("Next unread conversation","Volgend ongelezen gesprek"))
  else->command
 }
 fun rightCommands()=listOf("chat.choose","chat.new","chat.search","chat.paste","chat.interrupt").map{id->baseCommands.first{it.id==id}.let{if(id=="chat.new")it.copy(label="Nieuw")else it}}+activityPlaceholder
 override fun statusText():CharSequence {if(agentMode())return agents!!.statusText();return listOfNotNull(directory.message.takeIf{it.isNotEmpty()},current()?.let{LiveUpdates.sourceStatus(it.connection)}?.takeIf{it.isNotEmpty()},lastError.takeIf{it.isNotEmpty()},if(reactionPending.any{it.first==active})Ui.text("Reactie versturen…")else if(reactionCapabilityChecking)Ui.text("Reactiemogelijkheden controleren…")else null,if(refreshing)Ui.text("Vernieuwen")else null).joinToString("\n")}
 private fun chooseCollection(){val choices=listOf("")+store.collections();EpocDialogBuilder(context).itemsUi({(listOf(Ui.text("Alle gesprekken"))+choices.drop(1)).toTypedArray()}){_,n->collection=choices[n];render()}.showUi()}
 private val store=ChatStore(context)
 private val reactionPending=mutableSetOf<Pair<String,String>>()
 private val prefs=context.getSharedPreferences("chat-ui",Context.MODE_PRIVATE)
 private val transport=ChatTransport(context)
 private var agentBadges=emptyMap<String,Int>()
 private var agentIdentities=emptyMap<String,Set<String>>()
 private var agentBadgeRevision=0L
 private val agentReadError:()->Unit={EpocNotifications.show(context,UiStyle.label("Could not save the agent read state.", "Leesstatus van agent kon niet worden opgeslagen."),key="agent-read-state",app="Chat")}
 private val agentListener:(Map<String,Int>,Map<String,Set<String>>)->Unit={badges,identities->
  if(agentBadges!=badges || agentIdentities!=identities){agentBadges=badges;agentIdentities=identities;agentBadgeRevision++;if(isAttachedToWindow)render()}
 }
 private fun unread(c:Conversation):Int {if(UnreadDatabaseBinding.isBlocked(context))return UNREAD_UNKNOWN;val human=unreadSnapshots.count(c.id,transport.activeBinding())?:UNREAD_UNKNOWN;val agent=if(c.kind=="agent")agentBadges[c.id]?:0 else 0;return if(agent == -2) agent else if(human!=0)human else agent}
 private fun markAgentRead(c:Conversation,displayed:Set<String>)=AgentUnreadMonitor.markRead(c,displayed)

 private var navigationDirectory=emptyList<Conversation>()
 private var navigationById=emptyMap<String,Conversation>()
 private var navigationHistory=emptySet<String>()
 private var navigationRecent=emptyMap<String,Long>()
 private var navigationMetadataVersion:List<Any?>?=null
 private fun navigationState(c:Conversation):ConversationReadState {
  if(UnreadDatabaseBinding.isBlocked(context))return ConversationReadState(UNREAD_UNKNOWN,null)
  return conversationReadState(unreadSnapshots.count(c.id,transport.activeBinding()),c.id in navigationHistory,c.kind=="agent",agentBadges[c.id],agentIdentities[c.id])
 }
 private val open=mutableListOf<String>()
 private var active=""
 private var collection=""
 private var suppressRead=""
 private var thread=""
 private var replyTo=""
 private fun scope()=store.scope(active,thread)
 private val cursors=mutableMapOf<String,String?>()
 private val limits=mutableMapOf<String,Int>()
 private val unreadBoundaries=UnreadBoundaries()
 private val boundaryScopes=mutableMapOf<String,MutableSet<String>>()
 private val historyCoverage=mutableMapOf<String,UnreadHistory>()
 private val historyFailures=mutableMapOf<String,HumanHistoryRequest>()
 private var requestHistory:(String,(JSONObject)->Unit,(String)->Unit)->Unit={path,ok,fail->transport.request(path,null,ok,fail)}
 private var seekingUnread:String?=null
 private fun boundaryKey()=evidenceKey(scope())
 private fun evidenceKey(selectedScope:String,sourceId:String=current()?.sourceId.orEmpty()):String {
  val owner=store.unreadOwner()
  return listOf(transport.activeBinding(),owner?.dataset,owner?.generation,sourceId,selectedScope).joinToString("\u0000")
 }
 private fun checkpoint():ReadCheckpoint? {
  if(active.isEmpty()||metadataBusy||!UnreadDatabaseBinding.readsReady(context)||UnreadDatabaseBinding.isBlocked(context))return null
  val owner=store.unreadOwner()?:return null
  if(owner.blocked||owner.owner!=UnreadDatabaseBinding.key(transport.activeBinding()))return null
  val key=boundaryKey();boundaryScopes.getOrPut(active){mutableSetOf()}.add(key)
  return unreadBoundaries.capture(key,store.readCheckpoint(active),if(thread.isNotEmpty())evidenceKey(active)else null)
 }
 private fun unreadTarget():UnreadTarget {
  val cp=checkpoint();val coverage=historyCoverage[boundaryKey()]
  val candidate=cp?.let{store.firstUnread(active,thread,it.through)}
  val covered=coverage!=null&&(coverage.complete||cp!=null&&coverage.floor<=cp.through)&&(candidate==null||candidate in coverage.ids)
  return humanUnreadTarget(cp,candidate,covered,scope() in fetching,boundaryKey() in historyFailures)
 }
 private fun acknowledge(id:String,onlyUnread:Boolean=false):Boolean {
  // Capture before every automatic transition, including delayed metadata replay.
  if(id!=active||checkpoint()==null||thread.isNotEmpty()||seekingUnread==boundaryKey())return false
  val changed=if(onlyUnread)store.markReadIfUnread(id)else store.markRead(id)
  unreadBoundaries.acknowledged(boundaryScopes[id].orEmpty(),store.readCheckpoint(id))
  return changed
 }
 private val unreadNavigation by lazy{UnreadNavigationView(context,{firstUnread()},{jumpLatest()})}
 private var renderedUnreadTarget=UnreadTarget(UnreadLocation.UNKNOWN)
 private val transcriptGeometry by lazy{TranscriptGeometry(scroll)}
 private fun updateUnreadViewport(){
  if(renderedConversation!=scope()||unreadNavigation.visibility==GONE)return
  val first=renderedUnreadTarget.takeIf{it.location==UnreadLocation.READY}?.id?.let{messageViews.message(renderedConversation,it)}
  unreadNavigation.viewport(transcriptGeometry.topVisible(first),renderedQuery.isEmpty()&&scroll.atBottom()&&transcriptGeometry.bottomReached(scroll.getChildAt(0)))
 }
 fun firstUnread(){
  hideNavigationKeyboard()
  if(agentMode()){agents!!.firstUnread();return}
  val target=unreadTarget()
  if(target.location==UnreadLocation.READY){
   val id=target.id!!;query="";limits[scope()]=maxOf(limits[scope()]?:100,store.messageWindowSize(active,thread,id))
   render();(messageViews.unreadMarker(scope(),id)?:messageViews.message(scope(),id))?.let{scroll.jumpTo(it)};return
  }
  if(target.location in setOf(UnreadLocation.OUTSIDE,UnreadLocation.RETRY,UnreadLocation.UNKNOWN)){
   if(UnreadDatabaseBinding.isBlocked(context)){render();return}
   seekingUnread=boundaryKey();readAfter.remove(scope())
   if(target.location==UnreadLocation.UNKNOWN){seekingUnread=null;refresh();return}
   val failed=historyFailures[boundaryKey()]
   if(failed==null&&scope() in cursors&&cursors[scope()]==null){seekingUnread=null;render();return}
   fetchMessages(active,scope() in cursors,failed)
   if(scope() !in fetching)seekingUnread=null
   render()
  }
 }
 private fun hideNavigationKeyboard(){(context.getSystemService(Context.INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)?.hideSoftInputFromWindow(windowToken,0)}
 fun jumpLatest(){
  hideNavigationKeyboard()
  seekingUnread=null;suppressRead=""
  if(agentMode()){agents!!.jumpLatest();return}
  query="";render(forceFollow=true);scroll.jumpLatest()
 }
 private var metadataBusy=false
 private var deferredRead:Triple<String,String,String>?=null
 private fun deferRead():Boolean {if(!metadataBusy&&UnreadDatabaseBinding.readsReady(context))return false;deferredRead=Triple(active,thread,transport.activeBinding());return true}
 private fun syncMetadata(){if(metadataBusy||!transport.configured()||!LiveUpdates.active)return;val bound=prefs.getString("metadataServer",null);if(bound!=null&&bound!=transport.url()){lastError="Chatvoorkeuren horen bij een andere server; migratie vereist.";return};prefs.edit().putString("metadataServer",transport.url()).apply();metadataBusy=true;storage.execute{val body=JSONObject().put("cursor",prefs.getLong("metadataCursor",0)).put("kinds",JSONArray().put("chat-state")).put("operations",store.metadataOperations());handler.post{transport.request("/v1/sync",body,{v->storage.execute{try{store.applyMetadata(v);prefs.edit().putLong("metadataCursor",v.getLong("cursor")).commit();handler.post{metadataPageComplete(v.optBoolean("hasMore"))}}catch(e:Exception){handler.post{lastError=e.message?:"Metadata sync";metadataReadComplete()}}}},{lastError=it;metadataReadComplete()})}}}

 private fun metadataPageComplete(more:Boolean){
  if(!more){metadataReadComplete();return}
  metadataBusy=false;syncMetadata()
  if(!metadataBusy)metadataReadComplete()
 }

 private fun metadataReadComplete(){
  metadataBusy=false
  if(active.isNotEmpty())suppressRead=if(store.isForcedUnread(active))active else ""
  if(isAttachedToWindow)render()
  replayDeferredRead()
 }
 private fun replayDeferredRead(){
  if(metadataBusy||!UnreadDatabaseBinding.readsReady(context))return
  val pending=deferredRead?:return;deferredRead=null
  val(id,selectedThread,binding)=pending
  handler.post{
   if(UnreadDatabaseBinding.isBlocked(context)||!isAttachedToWindow||!hasWindowFocus()||tableOpen||active!=id||thread!=selectedThread||transport.activeBinding()!=binding||suppressRead==id)return@post
   if(metadataBusy||!UnreadDatabaseBinding.readsReady(context)){if(deferredRead==null)deferredRead=pending;return@post}
   if(agentMode())checkAgentRead()
   else if(id.isNotEmpty()&&scroll.followsLatest()&&acknowledge(id)){render();syncMetadata()}
  }
 }

 private var changing=false
 private var query=""
 private val inFlight=mutableSetOf<String>()
 private data class PendingReceipt(val status:String,val remote:String?)
 private val pendingReceipts=mutableMapOf<String,PendingReceipt>()
 private val receiptWrites=mutableSetOf<String>()
 private val receiptErrors=mutableSetOf<String>()
 private var outboxLoading=false
 private val fetching=mutableSetOf<String>()
 private var refreshing=false
 private var sendFailures=0
 private var retryAt=0L
 private val composer:ComposerView=ComposerView(context,baseCommands.first{it.id=="chat.send"})
 private val input:EditText=composer.input
 private val destination:TextView=composer.destination
 private val warning=TextView(context).apply{visibility=GONE;textSize=11f}
 private var transcript=LinearLayout(context).apply{orientation=VERTICAL}
 private val messageViews=ChatMessageViews(context,onReact={message->val c=current();if(!agentMode()&&c?.let{it.enabled&&it.contract&&it.canSend}==true)withReactionCapability(c.id){reactionEmoji(c.id,message)}else host.error("Reageren is niet beschikbaar voor dit gesprek.")},onReactionDetails={reactions->val details=PocketEmoji.view(context).apply{UiStyle.bindText(this);setPadding(24,16,24,16);PocketEmoji.bind(this,reactionDetails(reactions))};EpocDialogBuilder(context).titleUi("Reacties").setView(ScrollView(context).apply{addView(details)}).positiveUi("Sluiten",null).showUi()})
 private var choosingSource:String?=null
 private var picker:ConversationPicker?=null
 private var savedDraft:Triple<String,String,Int>?=null
 private val draftCache=mutableMapOf<String,Pair<String,Int>>()
 private val draftVersions=mutableMapOf<String,Long>()
 private val failedDrafts=mutableSetOf<String>()
 private val localMessages=mutableMapOf<String,MutableList<JSONObject>>()
 private var headerState:List<Any?>?=null
 private var sidebarState:List<Any?>?=null
 private var sidebarRows=emptyList<Pair<Conversation,String>>()
 private var sidebarShown=emptyList<Conversation>()
 private val sidebarSelection=ConversationSelection()
 private var sidebarElements=emptyList<Pair<Conversation?,String>>()
 private var sidebarMode=ConversationFilter.ALL
 private var sidebarRenderedActive=""
 private var wideNavigation=resources.configuration.screenWidthDp>=600
 private var compactConversationTyping=false
 private var tabRevealGeneration=0
 private var tabsScroll:HorizontalScrollView?=null
 private var lastHeaderActive=""
 private val activeTabViews=mutableMapOf<String,View>()
 private var toolbarAvailable:Boolean?=null
 private var renderedMessages:List<JSONObject>?=null
 private var renderedQuery=""
 private companion object{val storage=java.util.concurrent.Executors.newSingleThreadExecutor();val unreadWorker=java.util.concurrent.Executors.newSingleThreadExecutor()}
 private val scroll=ChatTranscript(context).apply{addView(transcript)}
 private val header=NativeToolbar.row(context,emptyList(),available={true})
 private val sidebarSearch=EditText(context).apply{imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;tag="chat.sidebar.search";UiStyle.bindText(this);setSingleLine(true);textSize=13f;minimumHeight=dp(48);hintUi("Zoek gesprekken");descriptionUi("Zoek gesprekken")}
 private val sidebarFilters=ConversationFilterBar(context){sidebarMode=it;updateSidebar()}
 private val sidebarList=ListView(context).apply{tag="chat.sidebar.list";divider=null;dividerHeight=0;choiceMode=ListView.CHOICE_MODE_SINGLE}
 private val sidebarAdapter=object:BaseAdapter(){
  override fun getCount()=sidebarElements.size
  override fun getItem(position:Int)=sidebarElements[position].first
  override fun getItemId(position:Int)=position.toLong()
  override fun getViewTypeCount()=2
  override fun getItemViewType(position:Int)=if(sidebarElements[position].first==null)0 else 1
  override fun isEnabled(position:Int)=sidebarElements[position].first!=null
  override fun areAllItemsEnabled()=false
  override fun getView(position:Int,convert:View?,parent:ViewGroup):View{
   val(c,section)=sidebarElements[position]
   if(c==null)return (convert as? TextView?:TextView(context)).apply{textUi{if(section=="chat-empty")UiStyle.label("No conversations match these filters.","Geen gesprekken met deze filters.")else Ui.text(section).uppercase(Ui.locale())};textSize=11f;setTypeface(null,android.graphics.Typeface.BOLD);setPadding(dp(8),dp(8),dp(8),dp(4));UiStyle.watch(this,"chat-section-theme"){setTextColor(UiStyle.current().muted)}}
   return (convert as? ConversationRowView?:ConversationRowView(context)).apply{bind(c,navigationState(c),c.id==active,(sidebarSearch.hasFocus()||sidebarList.hasFocus())&&c.id==sidebarSelection.id)}
  }
 }
 private val sideScroll=LinearLayout(context).apply{orientation=VERTICAL;addView(sidebarSearch,LayoutParams(-1,-2));addView(sidebarFilters,LayoutParams(-1,-2));addView(sidebarList,LayoutParams(-1,0,1f))}
 private val sidebarCollection by lazy{NativeToolbar.selector(context,baseCommands.first{it.id=="chat.collection.filter"}){if(collection.isEmpty())Ui.text("Alle gesprekken")+" ▾"else "$collection ▾"}}
 private var tableOpen=false
 private var tableVersion:List<Any?>?=null
 private val table by lazy { ConversationTable(context,open={activate(it)},nextUnread={nextUnread()}) }
 /** Hairline between the side tabs and the conversation; follows the side pane's visibility. */
 private val sideDivider=View(context).apply{UiStyle.watch(this,"chat-side-divider"){setBackgroundColor(UiStyle.current().border)}}
 private val centre=LinearLayout(context).apply{orientation=VERTICAL}
 private var agents:AgentWorkspace?=null
 private fun agentMode()=current()?.let{it.kind=="agent"&&agents?.handles(it.sourceId)==true}==true
 private fun agentSourcesChanged(){if(isAttachedToWindow){render();if(!agentMode()&&active.isNotEmpty())fetchMessages(active)}}
 private fun agentView():AgentWorkspace=agents?:AgentWorkspace(host,{openRemote(it)},::agentSourcesChanged,onReadPositionChanged={checkAgentRead()}).also{agents=it;centre.addView(it,LayoutParams(-1,0,1f))}
 private fun checkAgentRead(){
  val c=current()?:return;val workspace=agents?:return
  if(UnreadDatabaseBinding.isBlocked(context)||tableOpen||!agentMode()||suppressRead==c.id||!workspace.readingLatest(c.id))return
  if(deferRead()||checkpoint()==null)return
  if(acknowledge(c.id,true)){render();syncMetadata()}
  if((agentBadges[c.id]?:0)!=0){val displayed=agentIdentities[c.id].orEmpty().intersect(workspace.displayedIdentities());if(displayed.isNotEmpty())markAgentRead(c,displayed)}
 }
 private val area=LinearLayout(context)
 private val handler=Handler(Looper.getMainLooper())
 private val unreadSnapshots=UnreadSnapshots(
  revision={store.unreadSnapshotRevision()},
  // A separate helper avoids contending on the UI ChatStore monitor during a scan.
  load={binding->ChatStore(context.applicationContext).use{reader->UnreadDatabaseBinding.read(context.applicationContext,binding,reader){claim->transport.withBinding(binding,claim)}}},
  liveBinding={transport.activeBinding()},
  execute={task->unreadWorker.execute(task)},post={task->handler.post(task)},
  changed={if(isAttachedToWindow)render()}
 )
 private val unreadObserver:()->Unit={handler.post{if(isAttachedToWindow){if(UnreadDatabaseBinding.isBlocked(context)){unreadBoundaries.clear();boundaryScopes.clear();historyCoverage.clear();historyFailures.clear();seekingUnread=null;deferredRead=null;unreadSnapshots.stop();render()}else{unreadSnapshots.start(transport.activeBinding());replayDeferredRead()}}}}

 private val activeInterest=ActiveChatInterest(
  schedule={delay,action->val task=Runnable{action()};handler.postDelayed(task,delay);{handler.removeCallbacks(task)}},
  request={body,done->transport.activeInterest(body,done)}
 )
 private fun visibleInterest(){
  val c=current()
  val visible=!tableOpen&&isAttachedToWindow&&isShown&&windowVisibility==VISIBLE&&hasWindowFocus()&&LiveUpdates.active&&!LiveUpdates.authenticationBlocked
  activeInterest.update(if(visible&&c?.contract==true&&c.enabled&&LiveUpdates.canRead(c.connection))ActiveChatInterest.Target(c.id,thread)else null,transport.activeBinding())
 }
 private val saveDraft=Runnable{persistDraft()}
 private var renderedConversation=""
 private var lastError=""
 private val historyErrors=mutableMapOf<String,String>()
 private val directory=ConversationDirectory(
  request={path,ok,fail->transport.directory(path,ok,fail)},
  save={rows,done,fail->storage.execute{try{store.putAll(rows);handler.post{done()}}catch(e:Exception){handler.post{fail(e.message?:"Lokale opslag")}}}},
  active={isAttachedToWindow&&LiveUpdates.active&&!LiveUpdates.authenticationBlocked&&transport.configured()},
  readable={LiveUpdates.canRead(it)},binding={transport.url()},
  completed={prefs.getLong("directory:$it",0)},complete={key,time->prefs.edit().putLong("directory:$key",time).apply()},
  updated={picker?.update(store.conversations());if(isAttachedToWindow)render()},
  status={picker?.directoryStatus(it)},finished={if(isAttachedToWindow)render()}
 )

 private val poll=object:Runnable{override fun run(){if(isAttachedToWindow&&windowVisibility==VISIBLE&&LiveUpdates.active&&transport.configured()){flush();syncMetadata();directory.refresh();if(!LiveUpdates.available||current()?.contract!=true)if(active.isNotEmpty())fetchMessages(active)};if(LiveUpdates.active)handler.postDelayed(this,15000)}}
 override fun onAttachedToWindow(){super.onAttachedToWindow();store.observeUnread(unreadObserver);unreadSnapshots.start(transport.activeBinding());AgentUnreadMonitor.observeReadErrors(agentReadError);AgentUnreadMonitor.observe(agentListener);render();post{if(active.isNotEmpty())focusComposer()else{isFocusableInTouchMode=true;requestFocus()}};if(LiveUpdates.active)handler.postDelayed(poll,15000);if(transport.configured()&&LiveUpdates.active)refresh(false)}

 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private fun current()=store.conversation(active)
 private fun label(c:Conversation)="${c.title} · ${c.source}"
 private fun listLabel(c:Conversation)=conversationStateLabel(label(c),navigationState(c))
 init{
  orientation=VERTICAL;setBackgroundColor(EpocTheme().paper)
  val tabs=JSONArray(prefs.getString("tabs","[]"));for(i in 0 until tabs.length())if(store.conversation(tabs.optString(i))!=null)open+=tabs.getString(i)
  active=prefs.getString("active","")?:"";if(active !in open)active=open.firstOrNull()?:"";tableOpen=active.isEmpty();restoreThread()
  addView(header,LayoutParams(-1,dp(36)))
  sidebarList.adapter=sidebarAdapter
  sidebarList.onItemClickListener=AdapterView.OnItemClickListener{_,_,position,_->sidebarElements.getOrNull(position)?.first?.let{activate(it.id)}}
  sidebarList.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){sidebarElements.getOrNull(position)?.first?.let{sidebarSelection.select(it.id)};sidebarAdapter.notifyDataSetChanged()}}
  sidebarSearch.setOnFocusChangeListener{_,_->highlightSidebar()}
  sidebarList.setOnFocusChangeListener{_,_->sidebarAdapter.notifyDataSetChanged()}
  UiStyle.watch(sidebarList,"sidebar-list-theme"){sidebarList.setBackgroundColor(UiStyle.current().paper);sidebarList.selector=android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT);sidebarAdapter.notifyDataSetChanged()}
  sidebarSearch.addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,st:Int,c:Int,a:Int){};override fun onTextChanged(s:CharSequence?,st:Int,b:Int,c:Int){updateSidebar()};override fun afterTextChanged(s:Editable?){} })
  sidebarSearch.setOnEditorActionListener{_,action,_->if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){sidebarShown.firstOrNull{it.id==sidebarSelection.id}?.let{activate(it.id)};true}else false}
  sidebarSearch.setOnKeyListener{_,key,event->conversationSearchKey(key,event,{delta->sidebarSelection.move(sidebarShown.map{it.id},delta);highlightSidebar()}, {sidebarShown.firstOrNull{it.id==sidebarSelection.id}?.let{activate(it.id)}})}
  area.addView(sideScroll,LayoutParams(dp(prefs.getInt("sideWidth",230)),-1));area.addOnLayoutChangeListener { _, left, _, right, _, _, _, _, _ ->
   handler.post{if(isAttachedToWindow)updateNavigationChrome()}
   val width=(right-left).coerceAtLeast(0);val wide=width>=dp(600);if(width>0&&wide!=wideNavigation){wideNavigation=wide;handler.post{if(isAttachedToWindow)render()}}; val desired=minOf(dp(prefs.getInt("sideWidth",230)), (width*.36f).toInt()).coerceAtLeast(0)
   if(width>0 && sideScroll.layoutParams.width!=desired){sideScroll.layoutParams=sideScroll.layoutParams.apply{this.width=desired}}
  };area.addView(sideDivider,LayoutParams(dp(1).coerceAtLeast(1),-1));centre.addView(ConversationViewport(context,ContentZoom(context,"Chat",scroll),unreadNavigation,::updateUnreadViewport),LayoutParams(-1,0,1f))
  centre.addView(warning)
  input.apply{imeOptions=imeOptions or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;hintUi("Bericht…");descriptionUi("Chat invoer");filters=arrayOf(InputFilter.LengthFilter(16000));setOnKeyListener{_,code,event->if(code==KeyEvent.KEYCODE_ENTER&&!event.isShiftPressed){if(event.action==KeyEvent.ACTION_DOWN)send();true}else false};addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,st:Int,c:Int,a:Int){};override fun onTextChanged(s:CharSequence?,st:Int,b:Int,c:Int){if(!changing){composer.refresh();handler.removeCallbacks(saveDraft);handler.postDelayed(saveDraft,200)}};override fun afterTextChanged(s:Editable?){} })}
  centre.addView(composer,LayoutParams(-1,-2).apply{setMargins(dp(6),dp(2),dp(6),dp(6))})
  scroll.onLatest={val selectedScope=scope();val selectedBinding=transport.activeBinding();handler.post{if(scope()==selectedScope&&transport.activeBinding()==selectedBinding&&!tableOpen&&isAttachedToWindow&&hasWindowFocus()&&active.isNotEmpty()&&!agentMode()&&suppressRead!=active&&!UnreadDatabaseBinding.isBlocked(context)&&!deferRead()&&acknowledge(active)){render();syncMetadata()}}};area.addView(centre,LayoutParams(0,-1,1f));addView(area,LayoutParams(-1,0,1f));loadDraft();render();UiStyle.watch(this,"chat-theme"){setBackgroundColor(UiStyle.current().paper);warning.setTextColor(UiStyle.current().ink)}
 }
 override fun onDetachedFromWindow(){picker?.dialog?.dismiss();store.removeUnreadObserver(unreadObserver);unreadSnapshots.stop();AgentUnreadMonitor.remove(agentListener);AgentUnreadMonitor.removeReadErrors(agentReadError);activeInterest.update(null,transport.activeBinding());directory.cancel();handler.removeCallbacks(saveDraft);handler.removeCallbacks(poll);persistDraft();super.onDetachedFromWindow()}
 fun cycle(back:Boolean){if(open.isNotEmpty()){val p=open.indexOf(active).coerceAtLeast(0);activate(open[(p+(if(back)open.size-1 else 1))%open.size])}}
 private fun persistDraft(){if(agentMode())return;saveThread();if(active.isNotEmpty()&&!changing){val draft=Triple(scope(),input.text.toString(),input.selectionStart.coerceAtLeast(0));if(draft!=savedDraft||draft.first in failedDrafts){draftCache[draft.first]=draft.second to draft.third;savedDraft=draft;val version=(draftVersions[draft.first]?:0L)+1;draftVersions[draft.first]=version;storage.execute{try{store.saveDraft(draft.first,draft.second,draft.third);handler.post{if(draftVersions[draft.first]==version)failedDrafts.remove(draft.first)}}catch(e:Exception){handler.post{if(draftVersions[draft.first]==version){failedDrafts.add(draft.first);if(savedDraft==draft)savedDraft=null};host.error(e.message?:"Concept kon niet worden opgeslagen")}}}};if(renderedConversation==scope())prefs.edit().putInt("scroll:${scope()}",scroll.position()).putBoolean("follow:${scope()}",scroll.followsLatest()).apply()}}
 override fun onWindowFocusChanged(focused:Boolean){if(!focused){handler.removeCallbacks(saveDraft);persistDraft()};super.onWindowFocusChanged(focused);visibleInterest()}
 private var tableBackUp=false
 override fun dispatchKeyEvent(event:KeyEvent):Boolean {if(event.keyCode in listOf(KeyEvent.KEYCODE_ESCAPE,KeyEvent.KEYCODE_BACK)){if(event.action==KeyEvent.ACTION_DOWN&&(tableOpen||sidebarSearch.hasFocus())&&active.isNotEmpty()){tableOpen=false;tableBackUp=true;render();focusComposer();return true};if(event.action==KeyEvent.ACTION_UP&&tableBackUp){tableBackUp=false;return true}};return super.dispatchKeyEvent(event)}
 override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);if(isAttachedToWindow)visibleInterest()}
 override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(isAttachedToWindow)visibleInterest()}
 private fun restoreThread(){
  val c=store.conversation(active)
  thread=if(c?.kind!="agent"&&c?.contract==true)prefs.getString("thread:$active","").orEmpty()else ""
  replyTo=if(thread.isNotEmpty())prefs.getString("replyTo:$active","").orEmpty()else ""
 }
 private fun saveThread(){if(active.isNotEmpty()&&!agentMode())prefs.edit().putString("thread:$active",thread).putString("replyTo:$active",replyTo).apply()}
 private fun persistTabs(){prefs.edit().putString("tabs",JSONArray(open).toString()).putString("active",active).apply()}
 private fun loadDraft(){if(agentMode())return;changing=true;val(text,cursor)=draftCache.getOrPut(scope()){store.draft(scope())};input.setText(text);input.setSelection(cursor.coerceIn(0,text.length));savedDraft=Triple(scope(),text,input.selectionStart);changing=false}
 private fun focusComposer(){if(agentMode())agents?.focusComposer()else input.requestFocus()}
 private fun activate(id:String){seekingUnread=null;if(id==active){persistDraft();tableOpen=false;render();focusComposer();return};agents?.suspendWork();persistDraft();if(id !in open)open+=id;active=id;tableOpen=false;suppressRead="";restoreThread();loadDraft();query="";persistTabs();render();fetchMessages(id);focusComposer()}
 fun closeTab(){seekingUnread=null;agents?.suspendWork();persistDraft();val p=open.indexOf(active);open.remove(active);active=open.getOrNull(p.coerceAtMost(open.size-1))?:"";restoreThread();loadDraft();persistTabs();render()}
 private fun textButtonUi(source:String,action:()->Unit)=textButton(Ui.text(source),action).apply{textUi(source)}
 private fun textButton(text:String,action:()->Unit)=TextView(context).apply{
  this.text=text;textSize=13f;setPadding(dp(8),dp(6),dp(8),dp(6));minHeight=dp(32);gravity=Gravity.CENTER_VERTICAL
  isFocusable=true;isClickable=true
  UiStyle.watch(this,"chat-label-theme"){
   val t=UiStyle.current();setTextColor(t.ink)
   fun shape(fill:Int,outline:Boolean)=android.graphics.drawable.GradientDrawable().apply{setColor(fill);if(outline)setStroke(dp(2).coerceAtLeast(1),t.accent)}
   background=android.graphics.drawable.StateListDrawable().apply{
    addState(intArrayOf(android.R.attr.state_focused),shape(t.selection,true))
    addState(intArrayOf(android.R.attr.state_pressed),shape(t.selection,true))
    addState(intArrayOf(android.R.attr.state_selected),shape(t.selection,false))
    addState(intArrayOf(),shape(android.graphics.Color.TRANSPARENT,false))
   }
  };setOnClickListener{action()}
 }
 private fun updateSidebar(){
  val candidates=sidebarRows.filter{conversationMatches(it.first,sidebarSearch.text.toString())}
  val shown=candidates.filter{sidebarMode.includes(navigationState(it.first))}
  sidebarShown=shown.map{it.first};sidebarSelection.reconcile(sidebarShown.map{it.id},active)
  val activeChanged=sidebarRenderedActive!=active;if(activeChanged&&sidebarShown.any{it.id==active})sidebarSelection.select(active);sidebarRenderedActive=active
  sidebarFilters.update(sidebarMode,candidates.map{navigationState(it.first)})
  val elements=mutableListOf<Pair<Conversation?,String>>();var group=""
  shown.forEach{(c,section)->if(section!=group){group=section;elements+=null to section};elements+=c to section}
  if(shown.isEmpty())elements+=null to "chat-empty"
  sidebarElements=elements;sidebarAdapter.notifyDataSetChanged();highlightSidebar(activeChanged)
 }
 private fun highlightSidebar(reveal:Boolean=false){
  val at=sidebarElements.indexOfFirst{it.first?.id==sidebarSelection.id}
  if(at>=0){sidebarList.setItemChecked(at,true);if(reveal||sidebarSearch.hasFocus()||sidebarList.hasFocus())sidebarList.setSelection(at)}
  sidebarAdapter.notifyDataSetChanged()
 }
 private fun updateNavigationChrome(){
  if(!isAttachedToWindow||host.activity.isFinishing||host.activity.isDestroyed)return
  var ancestor:android.view.ViewParent?=parent
  while(ancestor!=null){if(ancestor is EpocShell){val frame=android.graphics.Rect();getWindowVisibleDisplayFrame(frame)
   val ime=if(android.os.Build.VERSION.SDK_INT>=30)rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime())==true else conversationLegacyImeVisible(resources.displayMetrics.heightPixels,frame.height(),resources.displayMetrics.density)
   val shortKeyboard=ime&&ancestor.height<dp(320)
   val compact=shortKeyboard&&!tableOpen
   if(compactConversationTyping!=compact){compactConversationTyping=compact;handler.post{if(isAttachedToWindow)render()}}
   ancestor.focusContent(shortKeyboard);return
  };ancestor=ancestor.parent}
 }
 private fun render(forceFollow:Boolean=false){
  updateNavigationChrome()
  unreadSnapshots.refresh(transport.activeBinding())
  val oldScroll=if(renderedConversation==scope())scroll.position() else prefs.getInt("scroll:${scope()}",0)
  val follow=forceFollow||if(renderedConversation==scope())scroll.followsLatest() else prefs.getBoolean("follow:${scope()}",true)
  val directory=store.conversations();if(navigationDirectory!==directory){navigationDirectory=directory;navigationById=directory.associateBy{it.id}};val position=prefs.getString("position","top");val list=prefs.getBoolean("list",true)
  val split=prefs.getBoolean("tableSplit",false)&&!tableOpen&&wideNavigation&&!compactConversationTyping
  val needsRecent=tableOpen||split
  val metadataVersion=listOf(directory,unreadSnapshots.version,needsRecent)
  if(navigationMetadataVersion!=metadataVersion){
   navigationMetadataVersion=metadataVersion
   storage.execute{ChatStore(context.applicationContext).use{reader->
    val known=reader.knownHistory();val recent=if(needsRecent)reader.lastActivity()else null
    handler.post{if(isAttachedToWindow&&navigationMetadataVersion==metadataVersion){navigationHistory=known;if(recent!=null)navigationRecent=recent;tableVersion=null;render()}}
   }}
  }
  if(tableOpen||split){if(table.parent==null)area.addView(table,0,LayoutParams(dp(280),-1));table.layoutParams=(table.layoutParams as LinearLayout.LayoutParams).apply{width=if(tableOpen)0 else dp(280);weight=if(tableOpen)1f else 0f};val version=listOf(directory,active,unreadSnapshots.version,agentBadgeRevision);if(version!=tableVersion){tableVersion=version;table.update(directory,active,::unread,navigationRecent,navigationHistory,::navigationState)}}else if(area.childCount>0&&area.getChildAt(0) is ConversationTable)area.removeViewAt(0)
  centre.visibility=if(tableOpen)GONE else VISIBLE;header.visibility=if(compactConversationTyping)GONE else VISIBLE
  val nextHeader=listOf(directory,open.toList(),active,position,tableOpen)
  if(nextHeader!=headerState){
   val previousScroll=tabsScroll?.scrollX?:0;val previousWidth=tabsScroll?.width?:0;val activeChanged=lastHeaderActive!=active;lastHeaderActive=active
   headerState=nextHeader;header.removeAllViews();activeTabViews.clear();val reveal=++tabRevealGeneration
   Ui.watch(header,"tabs-description"){header.contentDescription=Ui.format("Chat tabs %1\$s",Ui.text(when(position){"left"->"Links";"hidden"->"Tabs verborgen";else->"Tabs boven"}))}
   header.addView(ConversationNavigationButton(context,tableOpen&&active.isNotEmpty()){if(tableOpen&&active.isNotEmpty()){tableOpen=false;render();focusComposer()}else choose()},LayoutParams(dp(36),-1))
   if(position=="top"){
    val row=LinearLayout(context)
    open.forEach{id->store.conversation(id)?.let{c->val cmd=menuCommands().first{it.id=="chat.tab.$id"}.copy(label=unreadDescription(label(c),unread(c)));val tab=NativeToolbar.selector(context,cmd){listLabel(c)}.apply{setSingleLine(true);ellipsize=android.text.TextUtils.TruncateAt.END;tag="chat.open.tab.$id"};activeTabViews[id]=tab;row.addView(tab,LayoutParams(dp(185),-1))}}
    val tabs=HorizontalScrollView(context).apply{isHorizontalScrollBarEnabled=true;addView(row)};tabsScroll=tabs;header.addView(tabs,LayoutParams(0,-1,1f))
    var initial=true;var measuredWidth=previousWidth
    fun revealActive(){if(reveal!=tabRevealGeneration||tabs.width<=0)return;val resized=tabs.width!=measuredWidth
     if(resized||initial&&activeChanged)activeTabViews[active]?.let{tabs.scrollTo((it.left-(tabs.width-it.width)/2).coerceAtLeast(0),0)}else if(initial)tabs.scrollTo(previousScroll,0)
     measuredWidth=tabs.width;initial=false
    }
    tabs.addOnLayoutChangeListener{_,_,_,_,_,_,_,_,_->revealActive()};tabs.post{revealActive()}
   }else{tabsScroll=null;lastHeaderActive="";header.addView(textButton(current()?.let{label(it)}?:"Chat"){choose()},LayoutParams(0,-1,1f))}
  }
  sideScroll.descriptionUi("Chat zijpaneel");sideScroll.visibility=if(!compactConversationTyping&&!tableOpen&&!split&&wideNavigation&&(position=="left"||list))VISIBLE else GONE;sideDivider.visibility=if(split||sideScroll.visibility==VISIBLE)VISIBLE else GONE
  val nextSidebar=listOf(directory,open.toList(),position,list,collection,store.membershipVersion(),active,unreadSnapshots.version,agentBadgeRevision,navigationHistory)
  if(sideScroll.visibility==VISIBLE&&nextSidebar!=sidebarState){
   sidebarState=nextSidebar
   val members=if(collection.isEmpty())null else store.collectionMembers(collection)
   val allowed=directory.filter{members==null||it.id in members};val opened=if(position=="left")open.mapNotNull{id->navigationById[id]}else emptyList()
   sidebarRows=opened.map{it to "Open gesprekken"}+(if(list)allowed.filter{c->opened.none{it.id==c.id}}.map{it to if(it.pinned)"★ Vast"else "Recent"}else emptyList())
   if(sidebarCollection.parent==null)sideScroll.addView(sidebarCollection,2,LayoutParams(-1,dp(48)))
   sidebarCollection.visibility=if(list)VISIBLE else GONE
   updateSidebar()
  }

  picker?.takeIf{it.dialog.isShowing}?.refreshUnread()
  val c=current();if(c?.kind=="agent")agentView()
  val agent=agentMode();for(i in 0 until centre.childCount){val child=centre.getChildAt(i);child.visibility=if((child===agents)==agent)VISIBLE else GONE};if(agent&&c!=null){agents!!.captureUnread(c,agentIdentities[c.id],store.isForcedUnread(c.id),checkpoint()!=null,boundaryKey());agents!!.activate(c);checkAgentRead()}
  agents?.compactTyping(compactConversationTyping)
  unreadNavigation.visibility=if(!agent&&c!=null&&!tableOpen)VISIBLE else GONE
  if(!agent&&c!=null){renderedUnreadTarget=unreadTarget();unreadNavigation.bind(renderedUnreadTarget,transport.configured()&&(boundaryKey() in historyFailures||!cursors.containsKey(scope())||cursors[scope()]!=null)&&!UnreadDatabaseBinding.isBlocked(context))}
  destination.textUi{c?.let{Ui.format("Aan: %1\$s",label(it))+(if(thread.isEmpty())""else Ui.format(" · Thread %1\$s",thread))}?:Ui.text("Kies een gesprek via Ctrl+K")};input.isEnabled=c!=null&&(c.kind!="agent"||agents?.inventoryReady==true)
  destination.visibility=if(compactConversationTyping)GONE else VISIBLE
  input.maxLines=if(compactConversationTyping)1 else 4
  warning.textUi{historyErrors[scope()]?.let{Ui.errorText(it)}?:if(lastError.contains("401")||lastError.contains("403")||lastError.contains("migratie vereist"))Ui.errorText(lastError)else ""};warning.visibility=if(!agent&&warning.text.isNotEmpty())VISIBLE else GONE
  if(!agent){
  val messages=if(c!=null){val rows=store.messages(active,thread,limits[scope()]?:100);val pending=localMessages[scope()].orEmpty();if(pending.isEmpty())rows else rows+pending.filter{p->rows.none{it.optString("id")==p.optString("id")}}}else null
  val restore=forceFollow||scope()!=renderedConversation||messages!==renderedMessages||query!=renderedQuery
  if(c!=null){val content=messageViews.content(scope(),messages!!,query,c.conversationKind in directKinds,renderedUnreadTarget.takeIf{it.location==UnreadLocation.READY}?.id);if(content!==transcript){scroll.removeView(transcript);transcript=content;scroll.addView(transcript)}}
  else{scroll.removeView(transcript);transcript=LinearLayout(context).apply{orientation=VERTICAL};scroll.addView(transcript);transcript.addView(textButtonUi(if(transport.configured())"Open een gesprek via Nieuw, of kies een gesprek met Ctrl+K. Gesprekken van alle bronnen verschijnen hier." else "Verbind met je eigen server via Extra → Server instellen. Gesprekken van alle bronnen verschijnen hier."){if(transport.configured())newConversation()else configure()})}
  renderedConversation=scope();renderedMessages=messages;renderedQuery=query;if(restore)scroll.restore(oldScroll,follow)
  }
  val available=true;if(toolbarAvailable!=available){toolbarAvailable=available;var ancestor:android.view.ViewParent?=header.parent;while(ancestor!=null){if(ancestor is EpocShell){ancestor.update();break};ancestor=ancestor.parent}}
  NativeToolbar.refresh(header);activeTabViews.forEach{(id,view)->navigationById[id]?.let{c->(view as?TextView)?.apply{text=listLabel(c);contentDescription=conversationStateDescription(label(c),navigationState(c))}}};composer.refresh();visibleInterest()
 }
 private fun send(){if(agentMode()){agents!!.executeCommand("chat.send");return};if(current()?.kind=="agent"&&agents?.inventoryReady!=true)return;val c=current()?:return;if(!c.enabled||!c.canSend){host.error("Versturen is niet toegestaan voor deze bron.");return};val text=input.text.toString();if(text.isBlank())return;handler.removeCallbacks(saveDraft);val conversation=c.id;val selectedThread=thread;val selectedReply=replyTo;val key=scope();val op=java.util.UUID.randomUUID().toString();val row=JSONObject().put("id",op).put("text",text).put("state","queued").put("isOwn",true).put("created",System.currentTimeMillis());localMessages.getOrPut(key){mutableListOf()}.add(row);changing=true;input.setText("");changing=false;draftCache[key]="" to 0;savedDraft=Triple(key,"",0);render(forceFollow=true);storage.execute{try{store.queue(conversation,text,selectedThread,selectedReply,op);handler.post{localMessages[key]?.remove(row);if(isAttachedToWindow){render();flush()}}}catch(e:Exception){handler.post{localMessages[key]?.remove(row);val previous=if(scope()==key&&!agentMode())input.text.toString() else draftCache[key]?.first.orEmpty();if(previous.isEmpty()){draftCache[key]=text to text.length;if(scope()==key&&!agentMode()&&input.text.isEmpty()){changing=true;input.setText(text);input.setSelection(text.length);changing=false;savedDraft=null;persistDraft()}else{storage.execute{try{store.saveDraft(key,text,text.length)}catch(failure:Exception){handler.post{host.error(failure.message?:"Concept kon niet worden opgeslagen")}}}}}else{val failed=JSONObject().put("id",op).put("text",text).put("state","rejected").put("uiStatus","local_save_failed").put("isOwn",true).put("created",row.optLong("created"));localMessages.getOrPut(key){mutableListOf()}.add(failed);storage.execute{try{store.saveFailed(conversation,text,selectedThread,selectedReply,op,row.optLong("created"));handler.post{localMessages[key]?.remove(failed);if(isAttachedToWindow)render()}}catch(_:Exception){/* Keep the selectable text visible while storage is unavailable. */}}};if(isAttachedToWindow)render();host.error(e.message?:"Bericht kon niet lokaal worden opgeslagen")}}}}
 private fun recordReceipt(id:String,status:String,remote:String?){inFlight.add(id);pendingReceipts[id]=PendingReceipt(status,remote);persistReceipt(id)}
 private fun persistReceipt(id:String){val receipt=pendingReceipts[id]?:return;if(!receiptWrites.add(id))return
  storage.execute{try{store.state(id,receipt.status,receipt.remote);handler.post{receiptWrites.remove(id);if(pendingReceipts[id]===receipt){pendingReceipts.remove(id);receiptErrors.remove(id);inFlight.remove(id);sendFailures=0;retryAt=0;if(isAttachedToWindow)render();flush()}}}catch(e:Exception){handler.post{receiptWrites.remove(id);lastError=e.message?:"Lokale opslag";if(receiptErrors.add(id))host.error(lastError)}}}
 }
 private fun canFlush()=isAttachedToWindow&&LiveUpdates.active&&LiveUpdates.ready&&transport.configured()&&SystemClock.uptimeMillis()>=retryAt
 private fun flush(){
  if(!canFlush())return
  if(pendingReceipts.isNotEmpty()){pendingReceipts.keys.toList().forEach{persistReceipt(it)};return}
  if(inFlight.isNotEmpty()||outboxLoading)return
  outboxLoading=true;val binding=transport.activeBinding()
  storage.execute{try{val message=store.pending().firstOrNull();handler.post{
   outboxLoading=false;if(!canFlush()||binding!=transport.activeBinding()||inFlight.isNotEmpty()||message==null)return@post
   val conversation=store.conversation(message.optString("conversationId"));if(conversation!=null&&(!conversation.enabled||!LiveUpdates.canRead(conversation.connection)))return@post
   val id=message.getString("opId");inFlight.add(id)
   transport.request("/v1/chat/messages",message,{response->
    require(response.optString("opId")==id){"Verzendbewijs hoort bij een ander bericht"}
    val status=response.getString("status");require(status in listOf("accepted","uncertain","rejected")){"Onbekende verzendstatus"}
    recordReceipt(id,status,response.optString("resourceId").takeIf{it.isNotEmpty()})
   },{
    if(it=="Serverfout 401")LiveUpdates.authenticationBlocked=true
    inFlight.remove(id);sendFailures=(sendFailures+1).coerceAtMost(4);retryAt=SystemClock.uptimeMillis()+(5000L shl sendFailures);lastError=it
   })
  }}catch(e:Exception){handler.post{outboxLoading=false;lastError=e.message?:"Lokale opslag";host.error(lastError)}}}
 }
 override fun refreshFromLive(resource:String,connection:String?){if(agentMode()){agents?.refreshBinding();return};visibleInterest();if(connection!=null&&current()?.connection!=connection)return;if(resource=="chat"&&connection!=null){if(active.isNotEmpty())fetchMessages(active);flush();return};refreshFromLive(resource)}
 private var previouslyAllowed=false
 override fun refreshFromLive(resource:String){if(resource in listOf("source","connection","all","activity","manual"))agents?.refreshBinding();if(agentMode())return;visibleInterest();if(resource=="source")directory.invalidate();val c=current();val allowed=c!=null&&LiveUpdates.canRead(c.connection);val becameReadable=allowed&&!previouslyAllowed;if(becameReadable)readAfter.remove(store.scope(c!!.id,thread));previouslyAllowed=allowed;if(resource=="connection"){render();directory.refresh();if(becameReadable&&c!=null)fetchMessages(c.id);return};if(resource=="manual"){if(c?.contract!=true)refresh(false);return};if(resource=="activity"){handler.removeCallbacks(poll);if(LiveUpdates.active&&isAttachedToWindow)handler.postDelayed(poll,15000)};if(resource in listOf("all","chat","source","activity")&&LiveUpdates.active&&isAttachedToWindow)refresh(false)}
 fun refresh(manual:Boolean=true){if(manual){unreadSnapshots.retry(transport.activeBinding());agents?.refreshManual();readAfter.remove(scope())}else agents?.refreshBinding();if(refreshing||!LiveUpdates.active||LiveUpdates.authenticationBlocked)return;if(!transport.configured()){if(manual)configure();return};refreshing=true;directory.refresh(force=manual);syncMetadata();transport.request("/v1/chat/conversations",null,{value->val a=value.optJSONArray("conversations")?:JSONArray();storage.execute{try{store.putAll(a);handler.post{refreshing=false;picker?.update(store.conversations());if(isAttachedToWindow){render();flush();if(active.isNotEmpty())fetchMessages(active)}}}catch(e:Exception){handler.post{refreshing=false;lastError=e.message?:"Lokale opslag";if(manual)host.error(lastError)}}}},{refreshing=false;lastError=it;if(manual)host.error(it)})}
 private val readAfter=mutableMapOf<String,Long>()
 private fun fetchMessages(id:String,olderPage:Boolean=false,retry:HumanHistoryRequest?=null){
  val c=store.conversation(id)?:return
  if(c.kind=="agent"&&(agents==null||agents?.inventoryReady!=true||agents?.handles(c.sourceId)==true))return
  val selectedThread=if(id==active)thread else "";val key=store.scope(id,selectedThread)
  if(!isAttachedToWindow||!LiveUpdates.active||!c.enabled||!LiveUpdates.canRead(c.connection)||SystemClock.elapsedRealtime()<(readAfter[key]?:0L))return
  if(!transport.configured()||!fetching.add(key))return
  val evidenceKey=evidenceKey(key,c.sourceId);val binding=transport.activeBinding()
  val request=retry?:HumanHistoryRequest(olderPage,if(olderPage)cursors[key]else null)
  val older=request.older;val cursor=request.cursor
  val path="/v1/chat/conversations/$id/messages"+listOfNotNull(selectedThread.takeIf{it.isNotEmpty()}?.let{"threadId="+android.net.Uri.encode(it)},cursor?.let{"cursor="+android.net.Uri.encode(it)}).joinToString("&").let{if(it.isEmpty())""else "?$it"}
  fun failed(error:String){
   fetching.remove(key);if(seekingUnread==evidenceKey)seekingUnread=null
   readAfter[key]=SystemClock.elapsedRealtime()+60000;historyErrors[key]=error;historyFailures[evidenceKey]=request;lastError=error
   if(active==id)render()
  }
  requestHistory(path,{v->storage.execute{try{
   val rows=v.optJSONArray("messages")?:JSONArray()
   transport.withBinding(binding){store.receive(id,rows)}
   handler.post{
    fetching.remove(key)
    val sought=seekingUnread==evidenceKey;if(sought)seekingUnread=null
    if(transport.activeBinding()!=binding)return@post
    readAfter.remove(key);historyErrors.remove(key);historyFailures.remove(evidenceKey)
    val next=v.optString("nextCursor").takeUnless{it.isEmpty()||it=="null"}
    if(older||key !in cursors)cursors[key]=next
    val floor=(0 until rows.length()).map{rows.getJSONObject(it).optLong("created",Long.MAX_VALUE)}.minOrNull()?:Long.MAX_VALUE
    val previous=historyCoverage[evidenceKey]
    val page=UnreadHistory(floor,next==null,(0 until rows.length()).map{"remote:$id:"+rows.getJSONObject(it).getString("id")}.toSet())
    historyCoverage[evidenceKey]=previous?.merge(page,older)?:page
    if(!older&&previous!=null&&previous.ids.none{it in page.ids})cursors[key]=next
    if(older)limits[key]=(limits[key]?:100)+rows.length()
    if(active==id&&thread==selectedThread&&boundaryKey()==evidenceKey&&isAttachedToWindow){
     val y=scroll.position();val height=transcript.height
     if(older)scroll.preservePrepend(y,height)
     render()
     if(sought&&unreadTarget().location==UnreadLocation.READY)firstUnread()
     if(!older&&!tableOpen&&scroll.followsLatest()&&hasWindowFocus()&&suppressRead!=id&&!UnreadDatabaseBinding.isBlocked(context)&&!deferRead()){
      if(acknowledge(id))syncMetadata()
     }
    }
   }
  }catch(e:Exception){handler.post{failed(e.message?:"Lokale opslag")}}}},{failed(it)})
 }

 fun older(){if(agentMode()){agents!!.older();return};val key=scope();if(active.isEmpty())return;if(key !in cursors){fetchMessages(active);return};if(cursors[key]==null){host.error("Geen oudere berichten beschikbaar bij deze bron.");return};fetchMessages(active,true)}
 fun reply(){val c=current()?:return;if(!c.contract||!c.canSend){host.error("Threads zijn niet beschikbaar voor dit gesprek.");return};val messages=store.messages(active,thread,limits[scope()]?:100).filter{it.optString("remoteId").isNotEmpty()&&(c.conversationKind=="channel"||it.optString("threadId").isNotEmpty())};if(messages.isEmpty()){host.error("Deze bron biedt voor de geladen berichten geen threads aan.");return};EpocDialogBuilder(context).titleUi("Antwoord in thread").setItems(messages.map{it.optString("text").take(100)}.toTypedArray()){_,n->val m=messages[n];seekingUnread=null;persistDraft();replyTo=m.getString("remoteId");thread=m.optString("threadId").ifEmpty{replyTo};saveThread();loadDraft();render();fetchMessages(c.id);input.requestFocus()}.negativeUi("Annuleren",null).showUi()}
 private fun chooseReaction(){
  val conversation=current()?:return
  withReactionCapability(conversation.id){chooseReactionMessage(conversation.id)}
 }
 private var reactionCapabilityChecking=false
 private fun withReactionCapability(conversation:String,ready:()->Unit){
  if(reactionCapabilityChecking)return
  reactionCapabilityChecking=true;render()
  transport.request("/v1/chat/conversations/"+android.net.Uri.encode(conversation)+"/reaction-capability",null,{result->
   reactionCapabilityChecking=false;if(isAttachedToWindow)render()
   if(result.optBoolean("available")){if(active==conversation&&!agentMode())ready()}
   else host.error("Deze chatbron ondersteunt geen reacties of geeft daarvoor geen toestemming.")
  },{error->reactionCapabilityChecking=false;if(isAttachedToWindow)render();host.error(if(error=="Serverfout 404")"De server ondersteunt reacties nog niet. Werk de Pocket Office-server bij." else "Reactiemogelijkheden konden niet worden gecontroleerd: $error")})
 }
 private fun chooseReactionMessage(conversation:String){
  val rows=store.messages(conversation,thread,limits[scope()]?:100).filter{it.optString("remoteId").isNotEmpty()}
  if(rows.isEmpty()){host.error("Geen geladen berichten om op te reageren.");return}
  EpocDialogBuilder(context).titleUi("Kies een bericht").setItems(rows.map{it.optString("text").replace('\n',' ').take(100).ifBlank{Ui.text("Bericht")}}.toTypedArray()){_,n->reactionEmoji(conversation,rows[n])}.negativeUi("Annuleren",null).showUi()
 }
 private fun reactionEmoji(conversation:String,message:JSONObject){
  val reactions=try{org.json.JSONArray(message.optString("reactions","[]"))}catch(_:Exception){org.json.JSONArray()}
  val emojis=(listOf("👍","❤️","😂","😮","😢","🙏","😡")+(0 until reactions.length()).mapNotNull{reactions.optJSONObject(it)?.optString("emoji")?.takeIf(String::isNotBlank)}).distinct()
  val labels=emojis.map{emoji->val item=(0 until reactions.length()).mapNotNull{reactions.optJSONObject(it)}.firstOrNull{it.optString("emoji")==emoji};reactionEmojiLabel(emoji)+if(item?.optBoolean("me")==true)" ✓" else ""}
  EpocDialogBuilder(context).titleUi("Kies een reactie").setItems((labels+Ui.text("Andere emoji…")).toTypedArray()){_,n->
   if(n==emojis.size){
    val field=EditText(context).apply{UiStyle.bindText(this);hintUi("Emoji of :naam:");filters=arrayOf(InputFilter.LengthFilter(64))}
    EpocDialogBuilder(context).titleUi("Andere reactie").setView(field).positiveUi("Kiezen"){_,_->val emoji=field.text.toString().trim();if(emoji.isEmpty())host.error("Vul een reactie in.")else applyReactionChoice(conversation,message,reactions,emoji)}.negativeUi("Annuleren",null).showUi()
   }else applyReactionChoice(conversation,message,reactions,emojis[n])
  }.negativeUi("Annuleren",null).showUi()
 }
 private fun applyReactionChoice(conversation:String,message:JSONObject,reactions:JSONArray,emoji:String){
  val existing=(0 until reactions.length()).mapNotNull{reactions.optJSONObject(it)}.firstOrNull{it.optString("emoji")==emoji}
  val known=existing?.has("me")==true&&!existing.isNull("me")
  if(existing!=null&&!known){EpocDialogBuilder(context).titleUi("Reactie wijzigen").setItems(arrayOf(Ui.text("Toevoegen"),Ui.text("Verwijderen"))){_,which->submitReaction(conversation,message,emoji,which==1)}.negativeUi("Annuleren",null).showUi()}
  else submitReaction(conversation,message,emoji,existing?.optBoolean("me")==true)
 }
 private fun submitReaction(conversation:String,message:JSONObject,emoji:String,remove:Boolean){
  val target=conversation to message.getString("remoteId")
  if(!reactionPending.add(target)){host.error("Er wordt al een reactie voor dit bericht verwerkt.");return}
  render()
  val request=JSONObject().put("opId",java.util.UUID.randomUUID().toString()).put("conversationId",conversation).put("messageId",message.getString("remoteId")).put("emoji",emoji).put("remove",remove)
  transport.request("/v1/chat/reactions",request,{r->reactionPending.remove(target);if(isAttachedToWindow)render();when(r.optString("status")){"accepted"->fetchMessages(conversation);"rejected"->host.error(when(r.optString("code")){"unsupported","not_found"->"De chatdienst ondersteunt deze reactie op dit bericht niet.";"permission_denied"->"Geen toestemming om hier te reageren.";"invalid_request"->"Deze reactie wordt niet ondersteund door de chatdienst.";else->"Reactie geweigerd door de dienst."});else->host.error("Reactie onzeker; controleer de chatdienst voordat je opnieuw reageert.")}},{reactionPending.remove(target);if(isAttachedToWindow)render();host.error("Reactie niet bevestigd; controleer de chatdienst voordat je opnieuw reageert.")})
 }
 fun leaveThread(){if(thread.isEmpty())return;seekingUnread=null;persistDraft();thread="";replyTo="";saveThread();loadDraft();render();fetchMessages(active)}
 fun markUnread(){if(active.isNotEmpty()){seekingUnread=null;suppressRead=active;store.markRead(active,true);render();syncMetadata()}}

 private fun clipboardText():String=(context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)?.primaryClip?.takeIf{it.itemCount>0}?.getItemAt(0)?.let{it.text?.toString()?:it.uri?.toString()}.orEmpty()
 /** Bijlage/Plak: the transport carries text only, so a clipboard item (text or a shared link/URI) is pasted at the cursor. */
 fun paste(){val text=clipboardText();if(text.isEmpty()||!input.isEnabled)return;val a=input.selectionStart.coerceAtLeast(0);val b=input.selectionEnd.coerceAtLeast(0);input.text.replace(minOf(a,b),maxOf(a,b),text);input.requestFocus()}
 fun search(){val field=EditText(context).apply{UiStyle.bindText(this);hintUi("Zoek tekst in geladen berichten");setText(query)};EpocDialogBuilder(context).titleUi("Zoeken in gesprek").setView(field).positiveUi("Zoek"){_,_->query=field.text.toString();render()}.neutralUi("Alles tonen"){_,_->query="";render()}.negativeUi("Annuleren",null).showUi()}
 private fun showNavigator(mode:ConversationFilter){tableOpen=true;render();table.beginSearch(mode);directory.refresh()}
 fun chooseUnread(){showNavigator(ConversationFilter.UNREAD)}
 fun nextUnread(){
  val rows=navigationDirectory
  val next=nextUnreadConversation(rows,active,::navigationState)
  if(next!=null){activate(next);return}
  val checking=rows.any{navigationState(it).unread==null}
  EpocNotifications.show(context,UiStyle.label(if(checking)"No other known unread conversations. Some read states are unknown." else "No other unread conversations.",if(checking)"Geen andere bekende ongelezen gesprekken. Sommige leesstatussen zijn onbekend." else "Geen andere ongelezen gesprekken."),key="chat-unread-navigation",app="Chat")
 }
 fun choose(source:JSONObject?=null){if(source==null){showNavigator(ConversationFilter.ALL);return};if(source.optString("transport")=="hermes-rest-v1"){agentView().openSource(source);return};if(picker?.dialog?.isShowing==true)return;choosingSource=source.getString("id");val choice=picker?:ConversationPicker(context,store.conversations(),{activate(it)},{choosingSource=null;focusComposer()},{directory.refresh(force=true,sourceId=choosingSource)},{id->navigationById[id]?.let{unread(it)}?:UNREAD_UNKNOWN},{id->navigationById[id]?.let{navigationState(it)}?:ConversationReadState(UNREAD_UNKNOWN,null)},{active}).also{picker=it};choice.update(store.conversations());choice.directoryStatus(directory.message);Ui.watch(choice.dialog.window!!.decorView,"directory-status"){choice.directoryStatus(directory.message)};choice.show(choosingSource,source.optString("label"));directory.refresh(sourceId=choosingSource)}


 private fun openRemote(c:JSONObject){store.put(c);activate(c.getString("id"))}
 fun newConversation(exact:Boolean=false){
  if(agentMode()&&!exact){agents!!.executeCommand("chat.new");return}
  if(!transport.configured()){configure();return}
  transport.request("/v1/chat/sources",null,{v->
   val sources=v.optJSONArray("sources")?:JSONArray()
   if(sources.length()==0){host.error("Er zijn nog geen bronnen ingesteld op de server.");return@request}
   EpocDialogBuilder(context).titleUi("Bron of profiel kiezen").setItems((0 until sources.length()).map{sources.getJSONObject(it).getString("label")}.toTypedArray()){_,n->
    val source=sources.getJSONObject(n);if(source.optString("transport")=="hermes-rest-v1"){agentView().openSource(source);return@setItems};if(exact)exactDestination(source)else choose(source)

   }.negativeUi("Annuleren",null).showUi()
  },{host.error(it)})
 }
 private fun exactDestination(source:JSONObject){
  val field=EditText(context).apply{UiStyle.bindText(this);hintUi(if(source.optString("kind")=="agent")"Bestaande sessie-ID" else "Exacte ontvanger of kanaal-ID")}
  EpocDialogBuilder(context).setTitle(source.getString("label")).setView(field).positiveUi("Openen"){_,_->
   transport.request("/v1/chat/conversations",JSONObject().put("sourceId",source.getString("id")).put("target",field.text.toString()),{openRemote(it)},{host.error(it)})
  }.negativeUi("Annuleren",null).showUi()
 }
 fun interrupt(){if(agentMode()){agents!!.interrupt();return};val c=current()?:return;if(c.kind!="agent"){host.error("Dit gesprek is geen agentsessie.");return};transport.request("/v1/chat/conversations/${c.id}/interrupt",JSONObject(),{fetchMessages(c.id)},{host.error(it)})}
 fun configure(){val url=EditText(context).apply{UiStyle.bindText(this);hintUi("https://pocket.example.org");setText(transport.url())};val token=EditText(context).apply{UiStyle.bindText(this);hintUi("Apparaattoken");inputType=129};val panel=LinearLayout(context).apply{orientation=VERTICAL;addView(url);addView(token)};EpocDialogBuilder(context).titleUi("Eigen server").setView(panel).positiveUi("Bewaren"){_,_->try{transport.configure(url.text.toString(),token.text.toString());agents?.refreshBinding();refresh()}catch(e:Exception){host.error(e.message?:"Ongeldige server")}}.negativeUi("Annuleren",null).showUi()}
 fun layoutSettings(){val labels=arrayOf("Tabs boven","Tabs links","Tabs verborgen");EpocDialogBuilder(context).titleUi("Tabpositie").singleChoiceUi(labels,listOf("top","left","hidden").indexOf(prefs.getString("position","top"))){d,n->prefs.edit().putString("position",listOf("top","left","hidden")[n]).apply();d.dismiss();EpocDialogBuilder(context).titleUi("Gesprekslijst links").itemsUi(arrayOf("Oproepbaar","Altijd zichtbaar")){_,choice->prefs.edit().putBoolean("list",choice==1).apply();render()}.showUi()}.neutralUi("Breedte zijpaneel"){_,_->EpocDialogBuilder(context).itemsUi(arrayOf("180 dp","230 dp","300 dp")){_,n->val width=intArrayOf(180,230,300)[n];prefs.edit().putInt("sideWidth",width).apply();sideScroll.layoutParams=sideScroll.layoutParams.apply{this.width=dp(width)}}.showUi()}.showUi()}
 fun pin(){current()?.let{store.pin(it);render();syncMetadata()}}
 fun collections(){val c=current()?:return;val names=store.collections();val checked=names.map{store.belongs(c.id,it)}.toBooleanArray();EpocDialogBuilder(context).titleUi("Collecties").setMultiChoiceItems(names.toTypedArray(),checked){_,n,on->store.assign(c.id,names[n],on);syncMetadata()}.positiveUi("Gereed"){_,_->render()}.neutralUi("Nieuwe collectie"){_,_->val field=EditText(context);EpocDialogBuilder(context).titleUi("Naam collectie").setView(field).positiveUi("Maken"){_,_->val name=field.text.toString().trim();if(name.isNotEmpty()){store.addCollection(name);store.assign(c.id,name,true);render();syncMetadata()}}.showUi()}.showUi()}
 fun sources(){if(agentMode()){agents!!.executeCommand("chat.sources");return};if(!transport.configured()){configure();return};transport.request("/v1/chat/sources",null,{v->val a=v.optJSONArray("sources")?:JSONArray();EpocDialogBuilder(context).titleUi("Bronnen").setItems((0 until a.length()).map{a.getJSONObject(it).optString("label")}.toTypedArray()){_,n->choose(a.getJSONObject(n))}.showUi()},{host.error(it)})}
 fun details(){current()?.let{EpocDialogBuilder(context).setTitle(it.title).messageUi{it.source+"\n"+it.kind+"\n"+Ui.format("Gespreks-ID: %1\$s",it.id)}.positiveUi("OK",null).showUi()}}
}
