package nl.tader.chat

import android.os.Looper
import android.view.*
import nl.tader.toolkit.*
import org.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import java.util.concurrent.*

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class ChatNavigationWorkspaceTest {
 private fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList()
 @Test fun shellLiftsACompactChatToolbarAndKeepsIndependentChromePreferences(){
  LiveUpdates.active=false;LiveUpdates.ready=false
  val a=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(a,"en")
  a.getSharedPreferences("chrome",0).edit().putBoolean("Chat.top",true).putBoolean("Chat.right",true).putBoolean("Email.top",false).commit()
  a.open(ChatApp());Shadows.shadowOf(Looper.getMainLooper()).idle()
  val shell=all(a.window.decorView).filterIsInstance<EpocShell>().first{it.app=="Chat"}
  val toolbar=all(shell).filterIsInstance<CommandToolbar>().first()
  val d=a.resources.displayMetrics.density
  val config=android.content.res.Configuration(a.resources.configuration).apply{fontScale=2f}
  a.resources.updateConfiguration(config,a.resources.displayMetrics)
  shell.measure(View.MeasureSpec.makeMeasureSpec((960*d).toInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((480*d).toInt(),View.MeasureSpec.EXACTLY));shell.layout(0,0,shell.measuredWidth,shell.measuredHeight)
  assertEquals((36*d+.5f).toInt(),toolbar.height)
  val find=all(toolbar).filterIsInstance<android.widget.Button>().first{it.tag=="chat.navigation.back"}
  assertTrue(find.text.isEmpty());assertTrue(find.contentDescription.contains("Ctrl+K"))
  shell.toggleTop();assertFalse(shell.topVisible());assertTrue(shell.rightVisible());shell.toggleTop();shell.toggleRight();assertTrue(shell.topVisible());assertFalse(shell.rightVisible())
  assertFalse(a.getSharedPreferences("chrome",0).getBoolean("Email.top",true))
  a.finish();Shadows.shadowOf(Looper.getMainLooper()).idle()
 }
 @Test fun restoredWorkspaceLoadsReadEvidenceBeforeNavigatorIsOpened(){
  LiveUpdates.active=false;LiveUpdates.ready=false
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl")
  activity.getSharedPreferences("chat-server",0).edit().clear().commit();activity.deleteDatabase("chat.sqlite")
  val store=ChatStore(activity)
  store.put("read-one","Already read","Signal","human")
  store.receive("read-one",JSONArray().put(JSONObject().put("id","received").put("text","Read history").put("created",1)))
  store.markRead("read-one")
  store.saveUnreadOwner(ChatStore.UnreadOwner(UnreadDatabaseBinding.key("")))
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs","[\"read-one\"]").putString("active","read-one").putBoolean("tableSplit",false).commit()
  activity.open(ChatApp());Shadows.shadowOf(Looper.getMainLooper()).idle()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  val storage=workspace.javaClass.getDeclaredField("storage").apply{isAccessible=true}.get(null) as ExecutorService
  val worker=workspace.javaClass.getDeclaredField("unreadWorker").apply{isAccessible=true}.get(null) as ExecutorService
  try{
   repeat(6){storage.submit{}.get(5,TimeUnit.SECONDS);worker.submit{}.get(5,TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()}
   assertFalse(workspace.javaClass.getDeclaredField("tableOpen").apply{isAccessible=true}.getBoolean(workspace))
   val state=workspace.javaClass.getDeclaredMethod("navigationState",Conversation::class.java).apply{isAccessible=true}.invoke(workspace,store.conversation("read-one")) as ConversationReadState
   assertEquals(false,state.unread)
   assertTrue((workspace.javaClass.getDeclaredField("navigationHistory").apply{isAccessible=true}.get(workspace) as Set<*>).contains("read-one"))
   assertTrue(all(workspace).none{it is ConversationTable})
  }finally{activity.finish();Shadows.shadowOf(Looper.getMainLooper()).idle();(workspace.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(workspace) as ChatStore).close();store.close()}
 }
}
