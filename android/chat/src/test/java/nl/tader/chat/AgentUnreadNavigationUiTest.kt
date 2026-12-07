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
@Config(sdk=[27],qualifiers="w960dp-h480dp-land-xhdpi")
class AgentUnreadNavigationUiTest {
 private lateinit var activity:EpocActivity
 private lateinit var store:AgentStore
 private lateinit var workspace:AgentWorkspace
 private lateinit var conversation:Conversation
 private lateinit var source:AgentSource
 private val historyRequests=CopyOnWriteArrayList<String>()
 private var failHistory=true
 private var historyGate:CountDownLatch?=null
 private var historyStarted:CountDownLatch?=null
 private fun drain(){repeat(5){for(name in listOf("work","drafts"))(AgentWorkspace::class.java.getDeclaredField(name).apply{isAccessible=true}.get(null) as ExecutorService).submit{}.get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()}}
 private fun field(name:String)=AgentWorkspace::class.java.getDeclaredField(name).apply{isAccessible=true}
 private fun snapshot(){AgentWorkspace::class.java.getDeclaredMethod("snapshot").apply{isAccessible=true}.invoke(workspace);drain()}
 @Before fun setup(){
  LiveUpdates.active=false;LiveUpdates.ready=false;activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en")
  store=AgentStore(activity,"unread-agent.sqlite");source=AgentSource.parse(JSONObject().put("id","source").put("kind","agent").put("transport","hermes-rest-v1").put("label","Synthetic agent").put("connectionId","core").put("backendId","one").put("profile","fixture").put("enabled",true).put("canSend",true))!!
  store.putSource("binding",source)
  fun page(offset:Int,ids:List<String>):JSONObject=JSONObject().put("page",JSONObject().put("pagination",JSONObject().put("offset",offset)).put("data",JSONArray().apply{ids.forEach{put(JSONObject().put("id",it).put("role","assistant").put("content","Synthetic response $it"))}}))
  for(id in listOf("session","other")){store.bindSession("binding",id,source.scope("binding"));store.putSession(source.scope("binding"),JSONObject().put("id",id));store.putHistory(source.scope("binding"),id,page(0,listOf("newer")));store.putHistory(source.scope("binding"),id,page(100,listOf("older")))}
  val io=object:AgentIo {override fun binding()="binding";override fun configured()=false;override fun request(binding:String,path:String,body:JSONObject?,cancel:AgentCancellation):JSONObject{historyRequests+=path;historyStarted?.countDown();historyGate?.await(5,TimeUnit.SECONDS);if(failHistory)throw AgentFailure(code="agent_history_unavailable");return page(100,listOf("older"))};override fun stream(binding:String,run:String,after:Long,cancel:AgentCancellation,frame:(AgentFrame)->Unit){}}
  workspace=AgentWorkspace(activity,{},io=io,store=store);drain();activity.setContentView(workspace);workspace.visibility=View.VISIBLE
  conversation=Conversation("session","Session","Synthetic agent","agent",false,"",sourceId="source")
  workspace.captureUnread(conversation,setOf("message:older","message:newer","control:question"),false,true,"dataset-one");workspace.activate(conversation);drain()
 }
 @After fun cleanup(){historyGate?.countDown();LiveUpdates.active=false;activity.finish();drain();store.close()}
 @Test fun missingResponseStaysOutsideAndOlderPageFindsTheExactDestinationAfterAcknowledgement(){
  assertEquals(UnreadLocation.OUTSIDE,(field("unreadTarget").get(workspace) as UnreadTarget).location)
  workspace.captureUnread(conversation,emptySet(),false,true,"dataset-one")
  field("historyOffset").setInt(workspace,100);snapshot()
  val target=field("unreadTarget").get(workspace) as UnreadTarget;assertEquals("older",target.id)
  val rows=field("rows").get(workspace) as AgentRows;assertEquals("unread-divider",rows.getItem(0).key);assertEquals("history:older",rows.getItem(1).key)
  workspace.firstUnread();assertFalse(field("followLatest").getBoolean(workspace))
  workspace.captureUnread(conversation,setOf("control:question"),true,true,"dataset-one");snapshot();assertEquals(UnreadLocation.FORCED,(field("unreadTarget").get(workspace) as UnreadTarget).location)
 }
 @Test fun sessionSwitchRestoresHistoryFollowDraftAndCursorWithoutLendingTheBoundary(){
  val input=field("input").get(workspace) as EditText;assertTrue(input.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI!=0);input.setText("Keep agent draft");input.setSelection(4);field("historyOffset").setInt(workspace,100);field("followLatest").setBoolean(workspace,false);snapshot();workspace.suspendWork();drain()
  val other=conversation.copy(id="other");workspace.captureUnread(other,emptySet(),false,true,"dataset-one");workspace.activate(other);drain();assertEquals(UnreadLocation.NONE,(field("unreadTarget").get(workspace) as UnreadTarget).location)
  workspace.captureUnread(conversation,emptySet(),false,true,"dataset-one");workspace.activate(conversation);drain()
  assertEquals(100,field("historyOffset").getInt(workspace));assertFalse(field("followLatest").getBoolean(workspace));assertEquals("Keep agent draft",input.text.toString());assertEquals(4,input.selectionStart)
 }
 @Test fun compactTypingKeepsMultilineDraftCursorAndCriticalStatusWhileGivingMessagesSpace(){
  val input=field("input").get(workspace) as EditText;input.setText("Synthetic draft\nsecond line\nthird line");input.setSelection(6)
  workspace.compactTyping(true);assertEquals(1,input.maxLines);assertEquals(6,input.selectionStart);assertTrue(input.text.contains("third line"))
  val composer=field("composer").get(workspace) as ComposerView;assertEquals(View.GONE,composer.destination.visibility)
  field("admissionUncertain").setBoolean(workspace,true);AgentWorkspace::class.java.getDeclaredMethod("renderStatus").apply{isAccessible=true}.invoke(workspace);assertEquals(View.VISIBLE,(field("status").get(workspace) as TextView).visibility)
  workspace.compactTyping(false);assertEquals(4,input.maxLines);assertEquals(6,input.selectionStart);assertEquals(View.VISIBLE,composer.destination.visibility)
 }
 private fun makeVisible(){
  LiveUpdates.active=true
  val attach=org.robolectric.util.ReflectionHelpers.getField<Any>(workspace,"mAttachInfo")
  org.robolectric.util.ReflectionHelpers.setField(attach,"mWindowVisibility",View.VISIBLE)
  org.robolectric.util.ReflectionHelpers.setField(attach,"mHasWindowFocus",true)
  workspace.visibility=View.VISIBLE;workspace.onWindowFocusChanged(true)
 }
 @Test fun retryLoadsTheFailedOffsetWithoutSkippingAnotherPage(){
  makeVisible()
  field("historyOffset").setInt(workspace,100);field("historyFailed").setBoolean(workspace,true)
  assertTrue("visible attached=${workspace.isAttachedToWindow} shown=${workspace.isShown} window=${workspace.windowVisibility} active=${LiveUpdates.active} focus=${workspace.hasWindowFocus()} known=${field("unreadKnown").getBoolean(workspace)}",AgentWorkspace::class.java.getDeclaredMethod("visible").apply{isAccessible=true}.invoke(workspace) as Boolean)
  workspace.firstUnread();assertTrue("loading after retry",field("historyLoading").getBoolean(workspace));drain()
  assertTrue(historyRequests.last().contains("offset=100"));assertEquals(100,field("historyOffset").getInt(workspace));assertTrue(field("historyFailed").getBoolean(workspace))
  failHistory=false;workspace.firstUnread();drain();assertTrue(historyRequests.last().contains("offset=100"));assertFalse(field("historyFailed").getBoolean(workspace));assertFalse(field("historyLoading").getBoolean(workspace))
 }
 @Test fun interruptedOlderLoadClearsLoadingAndRetriesTheSameRequestedPage(){
  makeVisible();failHistory=false;historyGate=CountDownLatch(1);historyStarted=CountDownLatch(1)
  workspace.older();assertTrue(historyStarted!!.await(2,TimeUnit.SECONDS));assertTrue(field("historyLoading").getBoolean(workspace));assertEquals(0,field("historyOffset").getInt(workspace))
  workspace.visibility=View.GONE;assertFalse(field("historyLoading").getBoolean(workspace));assertEquals(100,field("failedHistoryOffset").get(workspace))
  historyGate!!.countDown();drain();assertEquals(0,field("historyOffset").getInt(workspace));historyGate=null;makeVisible();workspace.older();drain()
  assertTrue(historyRequests.last().contains("offset=100"));assertEquals(100,field("historyOffset").getInt(workspace));assertFalse(field("historyLoading").getBoolean(workspace))
 }
 @Test fun repeatingOlderAfterFailureDoesNotSkipTheFailedOffset(){
  makeVisible();workspace.older();drain();assertEquals(0,field("historyOffset").getInt(workspace));assertEquals(100,field("failedHistoryOffset").get(workspace))
  failHistory=false;workspace.older();drain();assertEquals(100,field("historyOffset").getInt(workspace));assertEquals(2,historyRequests.size);assertTrue(historyRequests.all{it.contains("offset=100")})
 }
 @Test fun olderAfterFailedLatestMovesFromDisplayedPageTowardOlderHistory(){
  makeVisible();field("historyOffset").setInt(workspace,100);snapshot();workspace.jumpLatest();drain()
  assertEquals(100,field("historyOffset").getInt(workspace));assertTrue(historyRequests.last().contains("offset=0"))
  workspace.older();drain();assertTrue(historyRequests.last().contains("offset=200"));assertEquals(100,field("historyOffset").getInt(workspace))
 }
 @Test fun olderAfterFailedNewerDoesNotRepeatTheNewerDirection(){
  makeVisible();field("historyOffset").setInt(workspace,200);snapshot();workspace.executeCommand("chat.agent.newer");drain()
  assertEquals(200,field("historyOffset").getInt(workspace));assertTrue(historyRequests.last().contains("offset=100"))
  workspace.older();drain();assertTrue(historyRequests.last().contains("offset=300"))
 }
 @Test fun nativeLayoutCannotResumeFollowAfterExplicitFirstUnreadNearTheTail(){
  workspace.captureUnread(conversation,setOf("message:newer"),false,true,"tail-dataset");snapshot()
  workspace.firstUnread();assertFalse(field("followLatest").getBoolean(workspace))
  val root=activity.window.decorView;root.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY));root.layout(0,0,1920,1080);drain();snapshot()
  assertFalse(field("followLatest").getBoolean(workspace))
  val list=field("list").get(workspace) as ListView;list.requestFocus();list.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_UP));list.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_UP));snapshot()
  assertFalse("A no-op direction key must not lend intent to the next layout",field("followLatest").getBoolean(workspace));workspace.jumpLatest();assertTrue(field("followLatest").getBoolean(workspace))
 }
 @Test fun latestAfterHistoryRefreshMovesToTheFinalRowAfterNativeLayout(){
  val messages=JSONArray();for(n in 1..40)messages.put(JSONObject().put("id",if(n==2)"newer"else "row-$n").put("role","assistant").put("content","Synthetic response $n"))
  store.putHistory(source.scope("binding"),"session",JSONObject().put("page",JSONObject().put("pagination",JSONObject().put("offset",0)).put("data",messages)))
  workspace.captureUnread(conversation,setOf("message:newer"),false,true,"layout-dataset");snapshot()
  val root=activity.window.decorView
  fun layout(){root.measure(View.MeasureSpec.makeMeasureSpec(1920,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(1080,View.MeasureSpec.EXACTLY));root.layout(0,0,1920,1080);drain()}
  layout();workspace.firstUnread();layout()
  val list=field("list").get(workspace) as ListView;assertTrue(list.lastVisiblePosition<list.count-1)
  makeVisible();failHistory=false;workspace.jumpLatest();drain();layout();layout()
  assertEquals(list.count-1,list.lastVisiblePosition);assertTrue(field("followLatest").getBoolean(workspace))
 }
 @Test fun responseNoLongerProjectedAsVisibleCannotBecomeTheUnreadDestination(){
  store.putHistory(source.scope("binding"),"session",JSONObject().put("page",JSONObject().put("pagination",JSONObject().put("offset",0)).put("data",JSONArray().put(JSONObject().put("id","newer").put("role","assistant").put("display_kind","reasoning").put("content","Hidden reasoning")))))
  workspace.captureUnread(conversation,setOf("message:newer"),false,true,"redacted-dataset");snapshot()
  assertEquals(UnreadLocation.OUTSIDE,(field("unreadTarget").get(workspace) as UnreadTarget).location)
  val rows=field("rows").get(workspace) as AgentRows;assertTrue((0 until rows.count).none{rows.getItem(it).key=="unread-divider"})
 }
 @Test fun unknownAndNewDatasetEvidenceCannotReuseThePreviousDivider(){
  field("historyOffset").setInt(workspace,100);snapshot();assertEquals("older",(field("unreadTarget").get(workspace) as UnreadTarget).id)
  workspace.captureUnread(conversation,null,false,false,"dataset-one");snapshot();assertEquals(UnreadLocation.UNKNOWN,(field("unreadTarget").get(workspace) as UnreadTarget).location)
  workspace.captureUnread(conversation,emptySet(),false,true,"dataset-two");snapshot();assertEquals(UnreadLocation.NONE,(field("unreadTarget").get(workspace) as UnreadTarget).location)
 }
}
