package nl.tader.agent

import android.graphics.Rect
import android.view.*
import android.widget.*
import nl.tader.chat.*
import nl.tader.toolkit.*
import org.json.JSONObject

class AgentApp:EpocApp,EpocTargetApp {
 private var home:AgentHome?=null
 override fun openTarget(target:String){try{home?.openKnownSession(JSONObject(target))}catch(_:Exception){}}
 override val name="Agent"
 override fun create(host:EpocHost):View {val view=AgentHome(host);home=view;host.commands(emptyList());return host.shell(name,view,view.railCommands(),view)}
}

/** Agent-only list/detail navigation. No human store, discovery, metadata sync or outbox. */
internal class AgentHome(private val host:EpocHost):LinearLayout(host.activity),EpocCommandProvider,EpocStatusProvider,LiveRefreshProvider,FeedbackContextProvider,AgentContextProvider {
 private val io=AgentTransport(context)
 private val store=AgentStore(context)
 private val prefs=context.getSharedPreferences("agent-ui",0)
 private val body=LinearLayout(context)
 private var current:Conversation?=null
 private var browsing=true
 private var compactTyping=false
 private var badges=emptyMap<String,Int>()
 private var identities=emptyMap<String,Set<String>>()
 private var directory=emptyMap<String,Conversation>()
 private val agent=AgentWorkspace(host,::openSession,onSourcesChanged={refreshDirectory()},onReadPositionChanged={checkRead()})
 private val table=ConversationTable(context,includeAttention=true,open={key->directory[key]?.let(::activate)},nextUnread={nextUnread()})
 private val navigation=listOf(
  EpocCommand(AgentUi.word(AgentWord.SESSIONS),id="chat.choose"){showSessions(ConversationFilter.ALL)},
  EpocCommand(UiStyle.label("Search sessions","Zoek sessies"),id="agent.sessions.search",group="Beeld",shortcutKey=KeyEvent.KEYCODE_K,shortcutLabel="Ctrl+K"){showSessions(ConversationFilter.ALL,true)},
  EpocCommand(AgentUi.word(AgentWord.SESSIONS),id="agent.back.list",group="Beeld",enabledNow={!browsing&&current!=null}){showSessions(ConversationFilter.ALL)},
  EpocCommand(UiStyle.label("Next unread session","Volgende ongelezen sessie"),id="chat.nextUnread",group="Beeld",shortcutKey=KeyEvent.KEYCODE_U,shortcutShift=true,shortcutLabel="Ctrl+Shift+U"){nextUnread()},
  EpocCommand(UiStyle.label("Unread sessions","Ongelezen sessies"),id="chat.choose.unread",group="Beeld",shortcutKey=KeyEvent.KEYCODE_K,shortcutShift=true,shortcutLabel="Ctrl+Shift+K"){showSessions(ConversationFilter.UNREAD,true)},
  EpocCommand(UiStyle.label("Needs attention","Vraagt aandacht"),id="agent.attention",group="Beeld"){showSessions(ConversationFilter.ATTENTION,true)},
  EpocCommand(UiStyle.label("Back to session","Terug naar sessie"),id="agent.back",group="Beeld",enabledNow={browsing&&current!=null}){browsing=false;renderLayout()},
  EpocCommand(UiStyle.label("First unread","Eerste ongelezen"),id="chat.firstUnread",group="Beeld",shortcutKey=KeyEvent.KEYCODE_U,shortcutLabel="Ctrl+U",enabledNow={current!=null&&!browsing}){agent.firstUnread()},
  EpocCommand(UiStyle.label("Jump to latest","Naar nieuwste"),id="chat.latest",group="Beeld",shortcutKey=KeyEvent.KEYCODE_MOVE_END,shortcutLabel="Ctrl+End",enabledNow={current!=null&&!browsing}){agent.jumpLatest()},
  EpocCommand(UiStyle.label("Server setup…","Server instellen…"),id="agent.server",group="Extra"){GlobalSettings.server?.invoke(context)},
  EpocCommand(AgentUi.word(AgentWord.REFRESH),id="chat.refresh",group="Beeld"){agent.refreshManual();AgentUnreadMonitor.scan();refreshDirectory()}
 )
 private val header by lazy{NativeToolbar.row(context,listOf(navigation.first()))}
 private val listener:(Map<String,Int>,Map<String,Set<String>>)->Unit={counts,pending->badges=counts;identities=pending;captureUnread();updateTable()}
 init{orientation=VERTICAL;addView(header,LayoutParams(-1,-2));addView(body,LayoutParams(-1,0,1f));agent.refreshSources();UiStyle.watch(this,"agent-home"){setBackgroundColor(UiStyle.current().paper)}}
 override fun menuOrder()=AppMenus.order("Chat")
 override fun menuCommands()=navigation+agent.menuCommands().filter{it.id !in navigation.map{n->n.id}}
 fun railCommands()=listOf(navigation.first(),EpocCommand(AgentUi.word(AgentWord.NEW),id="chat.new"){agent.executeCommand("chat.new")},EpocCommand(AgentUi.word(AgentWord.STOP),id="chat.interrupt"){agent.interrupt()},EpocCommand(AgentUi.word(AgentWord.ACTIVITY),id="chat.agent.activity"){agent.executeCommand("chat.agent.activity")})
 fun openKnownSession(target:JSONObject){refreshDirectory();directory.values.firstOrNull{it.id==target.optString("sessionId")&&it.sourceId==target.optString("sourceId")&&it.provider==target.optString("providerId")}?.let{activate(it);agent.reloadSharedDraft()}}
 private fun openSession(row:JSONObject){
  val source=store.sources(io.binding()).firstOrNull{it.id==row.optString("sourceId")&&it.providerId==row.optString("providerId",it.providerId)}?:return
  activate(agentConversation(source,row))
 }
 private fun activate(c:Conversation){
  agent.activate(c);current=c;browsing=false;prefs.edit().putString("source",c.sourceId).putString("provider",c.provider).putString("session",c.id).apply()
  renderLayout();captureUnread();agent.focusComposer();refreshDirectory()
 }
 private fun captureUnread(){val c=current?:return;val key=agentConversationKey(c);agent.captureUnread(c,identities[key],false,key in identities,io.binding())}
 private fun checkRead(){val c=current?:return;if(browsing||!agent.readingLatest(c.id))return;val displayed=identities[agentConversationKey(c)].orEmpty().intersect(agent.displayedIdentities()).filter{it.startsWith("message:")}.toSet();if(displayed.isNotEmpty())AgentUnreadMonitor.markRead(c,displayed)}
 private fun state(key:String):ConversationReadState {val pending=identities[key];val attention=badges[key] == -2;val unread=pending?.any{it.startsWith("message:")};return ConversationReadState(if(attention)-2 else if(unread==true)-1 else if(unread==false)0 else UNREAD_UNKNOWN,unread,attention)}
 private fun updateTable(){  val rows=directory.map{(key,c)->c.copy(id=key)};table.update(rows,current?.let(::agentConversationKey).orEmpty(),{state(it.id).badge},store.activityTimes(io.binding()),identities.keys){state(it.id)}}
 private fun refreshDirectory(){
  directory=store.conversations(io.binding()).associateBy(::agentConversationKey)
  if(current==null){val source=prefs.getString("source",null);val provider=prefs.getString("provider",null);val id=prefs.getString("session",null);directory.values.firstOrNull{it.sourceId==source&&it.id==id&&(provider==null||it.provider==provider)}?.let{current=it;browsing=false}}
  updateTable();renderLayout();current?.let{agent.activate(it)}
 }
 private fun showSessions(mode:ConversationFilter,search:Boolean=false){browsing=true;renderLayout();if(search)table.beginSearch(mode)else table.restoreNavigation()}
 private fun nextUnread(){val keys=directory.keys.toList();val active=current?.let(::agentConversationKey);val start=keys.indexOf(active);for(step in 1..keys.size){val key=keys[(start+step)%keys.size];if(key!=active&&state(key).unread==true){activate(directory.getValue(key));return}}}
 private fun renderLayout(){
  val wide=width/resources.displayMetrics.density>=720&&!compactTyping
  val listVisible=browsing||wide||current==null
  val sessionVisible=current!=null&&(!browsing||wide)
  fun attach(view:View,visible:Boolean,params:LayoutParams){if(visible){if(view.parent==null){if(view===table)body.addView(view,0,params)else body.addView(view,params)};else view.layoutParams=params;view.visibility=VISIBLE}else if(view.parent===body)body.removeView(view)}
  attach(table,listVisible,LayoutParams(if(sessionVisible)dp(280)else 0,-1,if(sessionVisible)0f else 1f))
  attach(agent,sessionVisible,LayoutParams(0,-1,1f))
  header.visibility=if(compactTyping)GONE else VISIBLE;agent.compactTyping(compactTyping)
 }
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);post{val frame=Rect();getWindowVisibleDisplayFrame(frame);val ime=if(android.os.Build.VERSION.SDK_INT>=30)rootWindowInsets?.isVisible(WindowInsets.Type.ime())==true else conversationLegacyImeVisible(resources.displayMetrics.heightPixels,frame.height(),resources.displayMetrics.density);compactTyping=ime&&h<dp(320)&&!browsing;renderLayout()}}
 override fun onAttachedToWindow(){super.onAttachedToWindow();AgentUnreadMonitor.observe(listener);refreshDirectory()}
 override fun onDetachedFromWindow(){AgentUnreadMonitor.remove(listener);super.onDetachedFromWindow()}
 override fun refreshFromLive(resource:String){agent.refreshBinding();refreshDirectory()}
 override fun statusText()=agent.statusText()
 override fun feedbackContext()=agent.feedbackContext()
 override fun agentContext()=JSONObject().put("kind","agent").put("label",current?.title?:"Agent").put("refs",agent.feedbackContext())
 override fun dispatchKeyEvent(event:KeyEvent):Boolean{if(event.keyCode==KeyEvent.KEYCODE_ESCAPE&&current!=null){if(event.action==KeyEvent.ACTION_DOWN){browsing=!browsing;renderLayout()};return true};return super.dispatchKeyEvent(event)}
 private fun dp(value:Int)=(value*resources.displayMetrics.density+.5f).toInt()
}
