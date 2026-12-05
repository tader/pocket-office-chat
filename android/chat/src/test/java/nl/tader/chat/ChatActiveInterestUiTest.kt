package nl.tader.chat

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class ChatActiveInterestUiTest{
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 @Test fun becomingConnectedRetriesHistorySkippedWhileOffline(){
  LiveUpdates.active=true;LiveUpdates.ready=false;LiveUpdates.authenticationBlocked=false;LiveUpdates.state=JSONObject()
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get()
  val store=ChatStore(activity)
  val server=activity.getSharedPreferences("chat-server",0)
  store.putAll(JSONArray().put(JSONObject().put("id","retry-conversation").put("title","Retry fixture").put("sourceLabel","WhatsApp fixture").put("kind","human").put("connectionId","retry-source").put("sourceId","retry-source").put("contract",true).put("enabled",true)))
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs","[\"retry-conversation\"]").putString("active","retry-conversation").commit()
  server.edit().putString("url","https://retry.invalid").putString("token","invalid-fixture").putString("iv","invalid-fixture").commit()
  activity.open(ChatApp());shadowOf(Looper.getMainLooper()).idle()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  @Suppress("UNCHECKED_CAST") val retry=workspace.javaClass.getDeclaredField("readAfter").apply{isAccessible=true}.get(workspace) as MutableMap<String,Long>
  try{
   assertTrue(workspace.isAttachedToWindow);assertTrue(retry.isEmpty())
   val current=workspace.javaClass.getDeclaredMethod("current").apply{isAccessible=true}.invoke(workspace) as Conversation?
   assertEquals("retry-conversation",current?.id)
   assertTrue(ChatTransport(activity).configured())
   LiveUpdates.ready=true
   (workspace as LiveRefreshProvider).refreshFromLive("connection")
   @Suppress("UNCHECKED_CAST") val fetching=workspace.javaClass.getDeclaredField("fetching").apply{isAccessible=true}.get(workspace) as Set<String>
   assertTrue("history was requested after connection became ready",fetching.isNotEmpty())
  }finally{
   LiveUpdates.active=false;LiveUpdates.ready=false;LiveUpdates.state=JSONObject();server.edit().clear().commit()
   (workspace.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(workspace)as ChatStore).close()
   store.close();activity.finish();shadowOf(Looper.getMainLooper()).idle()
  }
 }
 @Test fun actualWorkspaceReplacesTabThreadInterestAndReleasesOnHideScreenAndDetach(){
  LiveUpdates.active=false;LiveUpdates.ready=false;LiveUpdates.authenticationBlocked=false;LiveUpdates.state=JSONObject()
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get()
  val store=ChatStore(activity)
  fun conversation(id:String)=JSONObject().put("id",id).put("title",id).put("sourceLabel","Capability fixture").put("kind","human").put("connectionId","fixture").put("sourceId","fixture").put("contract",true).put("enabled",true)
  store.putAll(JSONArray().put(conversation("one")).put(conversation("two")))
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs","[\"one\",\"two\"]").putString("active","one").commit()
  activity.open(ChatApp());shadowOf(Looper.getMainLooper()).idle()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  val sent=mutableListOf<JSONObject>()
  // Inject only the interest sender. No real network or provider calls are used.
  val interest=ActiveChatInterest({_,_->{}},{body,done->sent+=body;done(200,0)})
  workspace.javaClass.getDeclaredField("activeInterest").apply{isAccessible=true}.set(workspace,interest)
  val server=activity.getSharedPreferences("chat-server",0)
  // A non-empty binding without working credentials: normal transport cannot
  // decrypt this fixture, so it cannot send HTTP while this view is exercised.
  server.edit().putString("url","https://active-chat.invalid").putString("token","invalid-fixture-ciphertext").putString("iv","invalid-fixture-iv").commit()
  val update=workspace.javaClass.getDeclaredMethod("visibleInterest").apply{isAccessible=true}
  val render=workspace.javaClass.getDeclaredMethod("render",java.lang.Boolean.TYPE).apply{isAccessible=true}
  val root=View::class.java.getDeclaredMethod("getViewRootImpl").apply{isAccessible=true}.invoke(activity.window.decorView)
  val window=Shadow.extract<ShadowViewRootImpl>(root)
  // API-27 Robolectric attaches/focuses the root without a real window manager's
  // visibility traversal. Drive the same AttachInfo + dispatch pair used by
  // ViewRootImpl; merely calling onWindowVisibilityChanged leaves it GONE.
  val info=View::class.java.getDeclaredField("mAttachInfo").apply{isAccessible=true}.get(activity.window.decorView)
  val windowVisibility=info.javaClass.getDeclaredField("mWindowVisibility").apply{isAccessible=true}
  fun visible(value:Int){windowVisibility.setInt(info,value);activity.window.decorView.dispatchWindowVisibilityChanged(value)}
  fun focus(value:Boolean){window.callWindowFocusChanged(value);shadowOf(Looper.getMainLooper()).idle();visible(View.VISIBLE)}
  focus(true)
  try{
   assertTrue("workspace attached",workspace.isAttachedToWindow);assertTrue("window focused",workspace.hasWindowFocus())
   LiveUpdates.active=true;LiveUpdates.ready=true
   assertTrue("workspace shown",workspace.isShown)
   assertEquals("window visible",View.VISIBLE,workspace.windowVisibility)
   assertTrue("source readable",LiveUpdates.canRead("fixture"))
   assertTrue("server configured",ChatTransport(activity).configured())
   val current=workspace.javaClass.getDeclaredMethod("current").apply{isAccessible=true}.invoke(workspace)as Conversation
   assertTrue("common conversation",current.contract);assertTrue("source enabled",current.enabled)
   update.invoke(workspace)
   assertEquals("one",sent.last().getString("conversationId"))
   workspace.javaClass.getDeclaredField("active").apply{isAccessible=true}.set(workspace,"two");render.invoke(workspace,false)
   assertEquals("two",sent.last().getString("conversationId"))
   workspace.javaClass.getDeclaredField("thread").apply{isAccessible=true}.set(workspace,"opaque/thread");render.invoke(workspace,false)
   assertEquals("opaque/thread",sent.last().getString("threadId"))
   workspace.visibility=View.GONE;assertFalse(sent.last().has("conversationId"))
   workspace.visibility=View.VISIBLE;assertEquals("two",sent.last().getString("conversationId"))
   visible(View.GONE);assertFalse(sent.last().has("conversationId"))
   visible(View.VISIBLE);assertEquals("two",sent.last().getString("conversationId"))
   focus(false);assertFalse(sent.last().has("conversationId"))
   focus(true);assertEquals("two",sent.last().getString("conversationId"))
   LiveUpdates.active=false;update.invoke(workspace);assertFalse(sent.last().has("conversationId"))
   LiveUpdates.active=true;update.invoke(workspace);assertEquals("two",sent.last().getString("conversationId"))
   activity.setContentView(View(activity));assertFalse(sent.last().has("conversationId"))
  }finally{
   LiveUpdates.active=false;LiveUpdates.ready=false;LiveUpdates.authenticationBlocked=false;server.edit().clear().commit()
   (workspace.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(workspace)as ChatStore).close()
   store.close();activity.finish();shadowOf(Looper.getMainLooper()).idle()
  }
 }
}
