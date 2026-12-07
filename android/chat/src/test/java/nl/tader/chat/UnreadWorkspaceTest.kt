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
class UnreadWorkspaceTest {
 private lateinit var activity:EpocActivity
 private lateinit var store:ChatStore
 private lateinit var workspace:View
 private fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList()
 private fun get(name:String)=workspace.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(workspace)
 private fun invoke(name:String)=workspace.javaClass.getDeclaredMethod(name).apply{isAccessible=true}.invoke(workspace)
 private fun render(){workspace.javaClass.getDeclaredMethod("render",Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(workspace,false)}
 private fun drain(){repeat(4){for(name in listOf("storage","unreadWorker"))(workspace.javaClass.getDeclaredField(name).apply{isAccessible=true}.get(null) as ExecutorService).submit{}.get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()}}
 @Before fun setup(){
  LiveUpdates.active=false;LiveUpdates.ready=false;activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en")
  activity.getSharedPreferences("chat-server",0).edit().clear().commit();activity.getSharedPreferences("chat-ui",0).edit().clear().putString("tabs","[\"chat\",\"other\"]").putString("active","chat").commit();activity.deleteDatabase("chat.sqlite")
  store=ChatStore(activity);store.put("chat","Channel","Synthetic","human",sourceId="one");store.put("other","Other","Synthetic","human",sourceId="two")
  fun row(id:String,time:Long,thread:String="")=JSONObject().put("id",id).put("text",id).put("created",time).put("threadId",thread)
  store.receive("chat",JSONArray().put(row("read",10)));store.markRead("chat")
  store.receive("chat",JSONArray().put(row("root",20)).put(row("reply",30,"root")))
  store.saveUnreadOwner(ChatStore.UnreadOwner(UnreadDatabaseBinding.key("")));UnreadDatabaseBinding.read(activity,"",store)
  activity.open(ChatApp());workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};drain()
  val key=invoke("boundaryKey") as String
  @Suppress("UNCHECKED_CAST") val coverage=get("historyCoverage") as MutableMap<String,UnreadHistory>
  coverage[key]=UnreadHistory(10,true,setOf("remote:chat:read","remote:chat:root","remote:chat:reply"));render()
 }
 @After fun cleanup(){LiveUpdates.active=false;LiveUpdates.ready=false;activity.finish();drain();(get("store") as ChatStore).close();store.close()}
 @Test fun ownReadAndMetadataRefreshKeepPreAckBoundaryAndManualUnreadRemovesDivider(){
  assertEquals("remote:chat:root",(invoke("unreadTarget") as UnreadTarget).id)
  workspace.javaClass.getDeclaredMethod("acknowledge",String::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(workspace,"chat",false)
  assertEquals(0,store.unread("chat"));invoke("metadataReadComplete");drain()
  assertEquals("remote:chat:root",(invoke("unreadTarget") as UnreadTarget).id)
  assertTrue(all(workspace).any{it.tag=="chat.unread.divider"})
  invoke("firstUnread");assertFalse((get("scroll") as ChatTranscript).followsLatest())
  invoke("markUnread");assertEquals(UnreadLocation.FORCED,(invoke("unreadTarget") as UnreadTarget).location);assertTrue(all(workspace).none{it.tag=="chat.unread.divider"})
 }
 @Test fun humanCaretGeometrySurvivesAppendAndScopeSwitchWithoutReadingOrChangingDraft(){
  workspace.javaClass.getDeclaredField("suppressRead").apply{isAccessible=true}.set(workspace,"chat")
  val scroll=get("scroll") as ChatTranscript;val input=get("input") as EditText
  fun layout(){val root=activity.window.decorView;repeat(2){root.measure(View.MeasureSpec.makeMeasureSpec(1200,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY));root.layout(0,0,1200,800);drain();root.viewTreeObserver.dispatchOnPreDraw()}}
  fun caret(id:String)=all(workspace).first{it.tag==id}
  layout();assertEquals(View.INVISIBLE,caret("chat.latest").visibility);assertEquals(View.INVISIBLE,caret("chat.firstUnread").visibility)
  input.setText("Synthetic retained draft");input.setSelection(6);scroll.jumpLatest();layout()
  fun append(id:String,time:Long){(get("store") as ChatStore).receive("chat",JSONArray().put(JSONObject().put("id",id).put("text","Long synthetic incoming message.\n".repeat(100)).put("created",time)));render();layout()}
  append("long-last",40);assertEquals(View.INVISIBLE,caret("chat.latest").visibility);assertEquals("target=${get("renderedUnreadTarget")} y=${scroll.scrollY} height=${scroll.height} content=${scroll.getChildAt(0).height} follow=${scroll.followsLatest()}",View.VISIBLE,caret("chat.firstUnread").visibility)
  fun bounds(v:View)=android.graphics.Rect().also{val xy=IntArray(2);v.getLocationOnScreen(xy);it.set(xy[0],xy[1],xy[0]+v.width,xy[1]+v.height)}
  val upOnly=bounds(caret("chat.firstUnread"));val width=scroll.width
  scroll.restore(scroll.scrollY-1,false);layout();assertEquals(View.VISIBLE,caret("chat.latest").visibility);assertEquals(upOnly,bounds(caret("chat.latest")))
  scroll.jumpLatest();layout();assertEquals(upOnly,bounds(caret("chat.firstUnread")));assertEquals(width,scroll.width)
  scroll.restore(0,false);layout();val y=scroll.scrollY;val checkpoint=store.readCheckpoint("chat")
  append("another",50);assertEquals(y,scroll.scrollY);assertFalse(scroll.followsLatest());assertEquals(View.VISIBLE,caret("chat.latest").visibility);assertEquals(checkpoint,store.readCheckpoint("chat"))
  val activate=workspace.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true};activate.invoke(workspace,"other");drain();layout();assertEquals(View.INVISIBLE,caret("chat.latest").visibility);assertEquals(View.INVISIBLE,caret("chat.firstUnread").visibility)
  activate.invoke(workspace,"chat");drain();layout();assertEquals(View.VISIBLE,caret("chat.latest").visibility);assertEquals("Synthetic retained draft",input.text.toString());assertEquals(6,input.selectionStart);assertEquals(y,scroll.scrollY)
 }
 @Test fun navigatorHighlightDoesNotAcknowledgeAndDraftCursorAndFollowSurviveSwitch(){
  val input=get("input") as EditText;assertTrue(input.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI!=0);input.setText("Retain this draft");input.setSelection(4);val scroll=get("scroll") as ChatTranscript;scroll.getChildAt(0).minimumHeight=5000;scroll.restore(100,false)
  workspace.javaClass.getDeclaredMethod("choose",JSONObject::class.java).apply{isAccessible=true}.invoke(workspace,null);drain();val table=all(workspace).filterIsInstance<ConversationTable>().single();val search=all(table).filterIsInstance<EditText>().first();search.setText("Other");drain()
  assertEquals(2,store.unread("chat"));assertEquals("chat",get("active"))
  val activate=workspace.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true};activate.invoke(workspace,"other");drain();activate.invoke(workspace,"chat");drain()
  assertEquals("Retain this draft",input.text.toString());assertEquals(4,input.selectionStart);assertFalse(scroll.followsLatest());assertEquals(100,scroll.position())
  invoke("jumpLatest");assertTrue(scroll.followsLatest())
 }
 @Test fun closingOrLeavingASeekingScopeDoesNotBlockAnotherConversationsRead(){
  val seek=workspace.javaClass.getDeclaredField("seekingUnread").apply{isAccessible=true}
  seek.set(workspace,invoke("boundaryKey"));invoke("closeTab");assertNull(seek.get(workspace));assertEquals("other",get("active"))
  store.receive("other",JSONArray().put(JSONObject().put("id","other-message").put("text","Other unread").put("created",50)))
  seek.set(workspace,"a-different-scope")
  assertEquals(true,workspace.javaClass.getDeclaredMethod("acknowledge",String::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(workspace,"other",false));assertEquals(0,store.unread("other"))
  workspace.javaClass.getDeclaredField("thread").apply{isAccessible=true}.set(workspace,"root");seek.set(workspace,invoke("boundaryKey"));invoke("leaveThread");assertNull(seek.get(workspace))
 }
 private fun configureHistoryFixture(){
  activity.getSharedPreferences("chat-server",0).edit().putString("url","https://fixture.invalid").putString("binding","fixture-binding").putString("iv","synthetic").commit()
  val binding=(get("transport") as ChatTransport).activeBinding();store.saveUnreadOwner(ChatStore.UnreadOwner(UnreadDatabaseBinding.key(binding)));UnreadDatabaseBinding.read(activity,binding,store)
  LiveUpdates.active=true;LiveUpdates.ready=true
 }
 @Test fun delayedOlderCompletionAfterTabCloseCannotSuppressAnotherScopeRead(){
  configureHistoryFixture()
  @Suppress("UNCHECKED_CAST") val cursors=get("cursors") as MutableMap<String,String?>;cursors["chat"]="older-cursor"
  var completed:((JSONObject)->Unit)?=null
  val request:(String,(JSONObject)->Unit,(String)->Unit)->Unit={_,ok,_->completed=ok}
  workspace.javaClass.getDeclaredField("requestHistory").apply{isAccessible=true}.set(workspace,request)
  invoke("firstUnread");assertNotNull(get("seekingUnread"));invoke("closeTab");assertNull(get("seekingUnread"));assertEquals("other",get("active"))
  completed!!(JSONObject().put("messages",JSONArray().put(JSONObject().put("id","older").put("text","Older page").put("created",5))))
  drain();assertNull(get("seekingUnread"));LiveUpdates.active=false
  store.receive("other",JSONArray().put(JSONObject().put("id","other-unread").put("text","Other unread").put("created",60)))
  assertEquals(true,workspace.javaClass.getDeclaredMethod("acknowledge",String::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(workspace,"other",false));assertEquals(0,store.unread("other"))
 }
 @Test fun humanRetryReusesFailedDirectionAndCursorEvenAfterTerminalOrChangedCursor(){
  configureHistoryFixture()
  @Suppress("UNCHECKED_CAST") val failures=get("historyFailures") as MutableMap<String,HumanHistoryRequest>
  @Suppress("UNCHECKED_CAST") val errors=get("historyErrors") as MutableMap<String,String>
  @Suppress("UNCHECKED_CAST") val cursors=get("cursors") as MutableMap<String,String?>
  val paths=mutableListOf<String>();val request:(String,(JSONObject)->Unit,(String)->Unit)->Unit={path,_,fail->paths+=path;fail("synthetic_failure")}
  workspace.javaClass.getDeclaredField("requestHistory").apply{isAccessible=true}.set(workspace,request)
  LiveUpdates.active=true;LiveUpdates.ready=true;val key=invoke("boundaryKey") as String;failures[key]=HumanHistoryRequest(false,null);errors["chat"]="synthetic_failure";cursors["chat"]=null;render()
  val button=all(workspace).first{it.tag=="chat.firstUnread"};assertTrue(button.isEnabled);invoke("firstUnread");assertFalse(paths.last().contains("cursor="))
  failures[key]=HumanHistoryRequest(true,"failed-cursor");cursors["chat"]="a-newer-cursor";invoke("firstUnread");assertTrue(paths.last().contains("cursor=failed-cursor"));assertFalse(paths.last().contains("a-newer-cursor"))
 }
 @Test fun blockedRestoreRemovesBoundaryAndPreventsAcknowledgement(){
  UnreadDatabaseBinding.block(activity,store);drain();assertEquals(UnreadLocation.UNKNOWN,(invoke("unreadTarget") as UnreadTarget).location)
  workspace.javaClass.getDeclaredMethod("acknowledge",String::class.java,Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(workspace,"chat",false)
  assertEquals(2,store.unread("chat"));assertTrue(all(workspace).none{it.tag=="chat.unread.divider"})
 }
}
