package nl.tader.agent

import android.view.*
import android.widget.EditText
import nl.tader.toolkit.*
import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class AgentIsolationTest {
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 @Test fun agentRuntimeDoesNotLoadHumanPipelineOrTouchItsRetiredDatabase(){
  val ctx=RuntimeEnvironment.getApplication();ctx.openOrCreateDatabase("chat.sqlite",0,null).use{it.execSQL("CREATE TABLE retained_human_records(id TEXT,state TEXT)");it.execSQL("INSERT INTO retained_human_records VALUES('old-operation','uncertain')")}
  val before=ctx.getDatabasePath("chat.sqlite").readBytes()
  try{Class.forName("nl.tader.chat.ChatStore");fail("Human store bundled with Agent")}catch(_:ClassNotFoundException){}
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();LiveUpdates.active=false;activity.open(AgentApp());Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
  assertArrayEquals(before,ctx.getDatabasePath("chat.sqlite").readBytes());activity.finish()
 }
 @Test fun sessionBrowserKeepsAttentionAndUnreadIndependentAndNeverAcknowledges(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en");LiveUpdates.active=false
  val binding=AgentTransport(activity).binding();val source=AgentSource.parse(JSONObject().put("id","fixture").put("kind","agent").put("transport","hermes-rest-v1").put("profile","p").put("connectionId","c").put("backendId","b").put("enabled",true).put("canSend",true))!!
  AgentStore(activity).use{it.putSource(binding,source);it.putSession(source.scope(binding),JSONObject().put("id","session").put("title","Fixture session"))}
  val unread=AgentUnread(activity);unread.observe(source.scope(binding),"session",setOf("message:old"));unread.observe(source.scope(binding),"session",setOf("message:old","message:new","control:approval"));val before=activity.getSharedPreferences("agent-unread",0).all
  activity.open(AgentApp());Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
  val home=all(activity.window.decorView).filterIsInstance<AgentHome>().single();val commands=home.menuCommands().associateBy{it.id}
  assertTrue(commands.keys.containsAll(listOf("chat.choose","chat.firstUnread","chat.latest","agent.attention")));assertFalse(commands.keys.any{it in setOf("chat.reply","chat.reaction","chat.collections")})
  commands.getValue("chat.choose").action();Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();all(home).filterIsInstance<EditText>().first{it.tag=="chat.table.search"}.setText("Fixture")
  assertEquals(before,activity.getSharedPreferences("agent-unread",0).all);activity.finish()
 }
 @Test @Config(qualifiers="w960dp-h480dp-land-mdpi") fun wideSessionKeepsNavigatorBeforeTranscript(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();LiveUpdates.active=false
  val binding=AgentTransport(activity).binding();val source=AgentSource.parse(JSONObject().put("id","wide").put("kind","agent").put("transport","hermes-rest-v1").put("profile","p").put("connectionId","c").put("backendId","b").put("enabled",true).put("canSend",true))!!
  AgentStore(activity).use{it.putSource(binding,source);it.putSession(source.scope(binding),JSONObject().put("id","session").put("title","Wide fixture"))}
  activity.getSharedPreferences("agent-ui",0).edit().putString("source",source.id).putString("provider",source.providerId).putString("session","session").commit()
  activity.open(AgentApp());val home=all(activity.window.decorView).filterIsInstance<AgentHome>().single()
  val width=(960*activity.resources.displayMetrics.density).toInt();val height=(480*activity.resources.displayMetrics.density).toInt()
  repeat(2){activity.window.decorView.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));activity.window.decorView.layout(0,0,width,height);Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()}
  val table=all(home).filterIsInstance<nl.tader.chat.ConversationTable>().single();val body=table.parent as ViewGroup
  assertSame(table,body.getChildAt(0));assertTrue((0 until body.childCount).any{body.getChildAt(it) is AgentWorkspace});activity.finish()
 }

}
