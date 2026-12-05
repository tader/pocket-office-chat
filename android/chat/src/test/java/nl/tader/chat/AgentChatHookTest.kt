package nl.tader.chat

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
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class AgentChatHookTest {
 private lateinit var activity:EpocActivity
 private lateinit var chatStore:ChatStore
 private lateinit var agentStore:AgentStore
 private lateinit var chat:ViewGroup
 private lateinit var agent:AgentWorkspace
 private lateinit var source:JSONObject
 private var inventoryGate:CountDownLatch?=null
 private var inventoryRelease:CountDownLatch?=null
 private val agentPaths=CopyOnWriteArrayList<String>()
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun get(name:String)=chat.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(chat)
 private fun activate(id:String){chat.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true}.invoke(chat,id);drain()}
 private fun drain(){repeat(5){(AgentWorkspace::class.java.getDeclaredField("drafts").apply{isAccessible=true}.get(null) as ExecutorService).submit{}.get(5,TimeUnit.SECONDS);(AgentWorkspace::class.java.getDeclaredField("work").apply{isAccessible=true}.get(null) as ExecutorService).submit{}.get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()}}
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en");LiveUpdates.active=false;LiveUpdates.ready=false;activity.getSharedPreferences("chat-server",0).edit().clear().commit();chatStore=ChatStore(activity);chatStore.put("human","Human opaque title","Teams","human");chatStore.saveDraft("human","human draft",4);chatStore.put("A","Agent opaque title","Opaque source","agent",sourceId="hermes");activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put("human").put("A").toString()).putString("active","human").commit();activity.open(ChatApp());chat=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"} as ViewGroup;agentStore=AgentStore(activity,"hook-agent.sqlite");source=JSONObject().put("id","hermes").put("kind","agent").put("transport","hermes-rest-v1").put("label","Opaque source").put("connectionId","core").put("backendId","one").put("profile","pda").put("enabled",true).put("canSend",true)
  val io=object:AgentIo {
   override fun binding()="hook-server"
   override fun configured()=true
   override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject{
    check(body==null){"Unexpected mutation"};agentPaths+=path
    return when{
     path=="/v1/capabilities"->JSONObject().put("hermesProtocol",1)
     path=="/v1/chat/sources"->{inventoryGate?.countDown();inventoryRelease?.let{check(it.await(5,TimeUnit.SECONDS))};JSONObject().put("sources",JSONArray().put(source))}
     path.contains("/history?")->{if(source.optString("backendId")!="one")throw AgentFailure(409,"agent_backend_revision_changed");JSONObject().put("sessionId","A").put("page",JSONObject().put("data",JSONArray().put(JSONObject().put("id",42).put("content","old private history"))))}
     else->{val cached=JSONArray().put(JSONObject().put("id",42).put("content","old private history"));JSONObject().put("id","A").put("sourceId","hermes").put("runs",JSONArray()).put("history",JSONObject().put("data",cached))}
    }
   }
   override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}
  }

  agent=AgentWorkspace(activity,{}, {chat.javaClass.getDeclaredMethod("agentSourcesChanged").apply{isAccessible=true}.invoke(chat)},io,agentStore);drain();chat.javaClass.getDeclaredField("agents").apply{isAccessible=true}.set(chat,agent);(get("centre") as LinearLayout).addView(agent,LinearLayout.LayoutParams(-1,0,1f));drain()
 }
 @After fun cleanup(){activity.finish();drain();(get("store") as ChatStore).close();chatStore.close();agentStore.close();LiveUpdates.active=false}
 @Test fun switchingHumanAgentAndBackPreservesBothDraftsAndHumanToolbar(){val human=get("input") as EditText;human.setText("new human draft");human.setSelection(5);activate("A");assertEquals(View.VISIBLE,agent.visibility);assertFalse(human.isShown);assertEquals("A",(chat as FeedbackContextProvider).feedbackContext().getString("agentSessionId"));val composer=all(agent).filterIsInstance<EditText>().single();composer.setText("new agent draft");composer.setSelection(3);activate("human");assertEquals(View.GONE,agent.visibility);assertEquals("new human draft",human.text.toString());assertEquals(5,human.selectionStart);activate("A");assertEquals("new agent draft",composer.text.toString());assertEquals(3,composer.selectionStart);assertTrue(chatStore.pending().isEmpty());assertEquals("new human draft",chatStore.draft("human").first);assertEquals(10,chatStore.readableDatabase.version);assertTrue(all(activity.window.decorView).any{it.tag is TopToolbar})}
 @Test fun parentInventoryCallbackCannotReactivateOldTabUnderReplacementScope(){activate("A");val old=AgentSource.parse(source)!!.scope("hook-server");agentStore.putSession(old,JSONObject().put("id","A"));agentStore.putHistory(old,"A",JSONObject().put("page",JSONObject().put("data",JSONArray().put(JSONObject().put("id",42).put("content","old private history")))));LiveUpdates.active=true;val root=View::class.java.getDeclaredMethod("getViewRootImpl").apply{isAccessible=true}.invoke(activity.window.decorView);org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowViewRootImpl>(root).callWindowFocusChanged(true);org.robolectric.util.ReflectionHelpers.setField(org.robolectric.util.ReflectionHelpers.getField<Any>(agent,"mAttachInfo"),"mWindowVisibility",View.VISIBLE);agent.onWindowFocusChanged(true);drain();source.put("backendId","two").put("profile","other").put("connectionId","other-core");val changed=AgentSource.parse(source)!!.scope("hook-server");agentPaths.clear();inventoryGate=CountDownLatch(1);inventoryRelease=CountDownLatch(1);agent.refreshSources();assertTrue(inventoryGate!!.await(2,TimeUnit.SECONDS));assertEquals("A",agent.feedbackContext().getString("agentSessionId"));inventoryRelease!!.countDown();drain();assertEquals("",agent.feedbackContext().getString("agentSessionId"));assertNull(agentStore.session(changed,"A"));assertTrue(agentStore.history(changed,"A").isEmpty());assertTrue(agentPaths.none{it.startsWith("/v1/agents/sessions/A")});assertFalse(all(agent).filterIsInstance<EditText>().single().isEnabled);chat.javaClass.getDeclaredMethod("render",Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(chat,false);drain();assertEquals("",agent.feedbackContext().getString("agentSessionId"));val reopened=AgentStore(activity,"hook-agent.sqlite");assertFalse(reopened.bindSession("hook-server","A",changed));reopened.close()}
 @Test fun legacyCachedSessionBindingIsPreservedWhenNewInventoryReplacesOldScope(){val oldSource=AgentSource.parse(source)!!;agentStore.putSource("hook-server",oldSource);agentStore.putSession(oldSource.scope("hook-server"),JSONObject().put("id","cached-before-upgrade"));source.put("backendId","changed-before-open");agentStore.putSources("hook-server",JSONArray().put(source));assertFalse(agentStore.bindSession("hook-server","cached-before-upgrade",AgentSource.parse(source)!!.scope("hook-server")))}
 private fun agentField(name:String)=AgentWorkspace::class.java.getDeclaredField(name).apply{isAccessible=true}.get(agent)
 private fun setAgent(name:String,value:Any?){AgentWorkspace::class.java.getDeclaredField(name).apply{isAccessible=true}.set(agent,value)}
 @Test fun sharedCommandRegistryContainsEveryFormerAgentStripActionAndContextState(){activate("A");val commands=(chat as EpocCommandProvider).menuCommands();val ids=commands.map{it.id};assertTrue(ids.containsAll(listOf("chat.choose","chat.new","chat.sources","chat.refresh","chat.send","chat.older","chat.agent.newer","chat.agent.runs","chat.interrupt","chat.agent.receipts","chat.details")));assertEquals(ids.distinct().size,ids.size);assertTrue(all(agent).none{it is CommandToolbar});assertFalse(commands.first{it.id=="chat.send"}.enabledNow!!.invoke());all(agent).filterIsInstance<EditText>().single().setText("pending agent message");assertTrue(commands.first{it.id=="chat.send"}.enabledNow!!.invoke());assertEquals(listOf("chat.choose","chat.new","chat.search","chat.paste","chat.interrupt","chat.agent.activity"),(chat.javaClass.getDeclaredMethod("rightCommands").apply{isAccessible=true}.invoke(chat) as List<*>).map{(it as EpocCommand).id});val byId=commands.associateBy{it.id};assertTrue(byId.getValue("chat.interrupt").enabled&&byId.getValue("chat.agent.activity").enabled);assertFalse(byId.getValue("chat.search").enabled||byId.getValue("chat.paste").enabled);assertEquals("Extra",byId.getValue("chat.details").group);assertEquals("Extra",byId.getValue("chat.sources").group);activate("human");val human=(chat as EpocCommandProvider).menuCommands().associateBy{it.id};assertTrue(human.getValue("chat.search").enabled&&human.getValue("chat.paste").enabled);assertFalse(human.getValue("chat.interrupt").enabled||human.getValue("chat.agent.activity").enabled);assertTrue(commands.filter{it.id.startsWith("chat.agent.")}.all{it.menuPath.isNotEmpty()})}
 @Test fun agentTechnicalStateExistsOnlyInLocalStatusWhileAuthAndUncertaintyRemainInline(){activate("A");setAgent("latestRun",JSONObject().put("status","completed").put("streamState","settled"));AgentWorkspace::class.java.getDeclaredMethod("renderStatus").apply{isAccessible=true}.invoke(agent);val status=agentField("status") as TextView;assertEquals(View.GONE,status.visibility);val before=agentPaths.size;assertTrue(agent.statusText().toString().contains("Completed"));assertTrue(agent.statusText().toString().contains("Settled"));assertEquals(before,agentPaths.size);setAgent("lastError",AgentFailure(code="agent_connection_failed"));AgentWorkspace::class.java.getDeclaredMethod("renderStatus").apply{isAccessible=true}.invoke(agent);assertEquals(View.GONE,status.visibility);assertTrue(agent.statusText().toString().contains("agent_connection_failed"));setAgent("lastError",AgentFailure(401,"agent_auth_required"));AgentWorkspace::class.java.getDeclaredMethod("renderStatus").apply{isAccessible=true}.invoke(agent);assertEquals(View.VISIBLE,status.visibility);assertTrue(status.text.toString().contains("agent_auth_required"));setAgent("admissionUncertain",true);AgentWorkspace::class.java.getDeclaredMethod("renderStatus").apply{isAccessible=true}.invoke(agent);assertTrue(status.text.toString().contains("uncertain"))}
 @Test fun allThreeStylesPreserveHumanAndAgentEditorsTabsScrollAndDoNotReadNetwork(){val human=get("input") as EditText;human.setText("Opaque human style draft");human.setSelection(2,8);val scroll=get("scroll") as ChatTranscript;scroll.restore(0,false);val beforePaths=agentPaths.size;val open=(get("open") as List<*>).toList();for(style in listOf("light","dark")){UiStyle.set(activity,style);assertSame(human,get("input"));assertEquals("Opaque human style draft",human.text.toString());assertEquals(2,human.selectionStart);assertEquals(8,human.selectionEnd);assertFalse(scroll.followsLatest());assertEquals(open,(get("open") as List<*>).toList());assertEquals("human",get("active"));assertEquals(UiStyle.current().ink,human.currentTextColor)};assertEquals(beforePaths,agentPaths.size);activate("A");val input=all(agent).filterIsInstance<EditText>().single();input.setText("Opaque agent style draft");input.setSelection(1,6);setAgent("selectedRun","stable-run");setAgent("historyOffset",100);val paths=agentPaths.size;for(style in listOf("light","dark")){UiStyle.set(activity,style);assertSame(input,all(agent).filterIsInstance<EditText>().single());assertEquals("Opaque agent style draft",input.text.toString());assertEquals(1,input.selectionStart);assertEquals(6,input.selectionEnd);assertEquals("stable-run",agentField("selectedRun"));assertEquals(100,agentField("historyOffset"));assertEquals(UiStyle.current().ink,input.currentTextColor)};assertEquals(paths,agentPaths.size);assertTrue(chatStore.pending().isEmpty());UiStyle.set(activity,"light")}
 @Test fun closingAgentTabRestoresHumanViewAndDoesNotChangeCollectionsOrPins(){chatStore.pin(chatStore.conversation("human")!!);chatStore.addCollection("Opaque collection");chatStore.assign("human","Opaque collection",true);activate("A");chat.javaClass.getDeclaredMethod("closeTab").invoke(chat);drain();assertEquals("human",get("active"));assertEquals(View.GONE,agent.visibility);assertTrue(chatStore.conversation("human")!!.pinned);assertTrue(chatStore.belongs("human","Opaque collection"));assertTrue(chatStore.pending().isEmpty())}
 @Test fun explicitlyUnreadAgentStaysUnreadWhenLatestIsNotVisible(){
  LiveUpdates.active=true;activity.window.decorView.dispatchWindowFocusChanged(true);activate("A");drain()
  fun layout(){val root=activity.window.decorView;root.measure(View.MeasureSpec.makeMeasureSpec(2160,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1037,View.MeasureSpec.EXACTLY));root.layout(0,0,2160,1037);Shadows.shadowOf(Looper.getMainLooper()).idle();drain()}
  layout();chat.javaClass.getDeclaredMethod("markUnread").invoke(chat);assertEquals(-1,chatStore.unread("A"));layout();assertEquals(-1,chatStore.unread("A"))
  activate("human");activate("A");layout();chat.javaClass.getDeclaredMethod("checkAgentRead").apply{isAccessible=true}.invoke(chat);drain()
  assertFalse(agent.readingLatest("A"))
  assertEquals(-1,chatStore.unread("A"))
 }

 @Test fun runningAgentHasPersistentWorkingStatusWithoutInventingProgress(){
  activate("A");setAgent("latestRun",JSONObject().put("status","running"));AgentWorkspace::class.java.getDeclaredMethod("renderStatus").apply{isAccessible=true}.invoke(agent)
  val status=agentField("status") as TextView;assertEquals(View.VISIBLE,status.visibility);assertEquals("Working",status.text.toString());assertFalse(status.text.toString().contains("%"))
  setAgent("latestRun",JSONObject().put("status","completed"));AgentWorkspace::class.java.getDeclaredMethod("renderStatus").apply{isAccessible=true}.invoke(agent);assertEquals(View.GONE,status.visibility)
 }

 @Test fun navigatorEscapeRestoresHumanAndAgentComposersAndDrafts(){
  for(id in listOf("human","A")){
   activate(id);drain()
   val composer=if(id=="human")get("input") as EditText else all(agent).filterIsInstance<EditText>().single()
   composer.setText("draft for $id");composer.requestFocus()
   val provider=chat as EpocCommandProvider
   provider.menuCommands().first{it.id=="chat.choose"}.action();drain()
   val search=all(chat).first{it.tag=="chat.table.search"} as EditText
   assertTrue(search.hasFocus())
   chat.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ESCAPE));chat.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ESCAPE));drain()
   assertTrue("Visible $id composer is focused",composer.hasFocus());assertEquals("draft for $id",composer.text.toString())
   assertTrue(provider.menuCommands().any{it.id=="chat.choose.unread"&&it.shortcutShift})
   assertTrue(provider.menuCommands().any{it.id=="chat.nextUnread"&&it.shortcutShift})
  }
 }

}
