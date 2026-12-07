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

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class ChatLocaleTest {
 private lateinit var activity:EpocActivity
 private lateinit var store:ChatStore
 private val id="locale-conversation"
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl");LiveUpdates.active=false;LiveUpdates.ready=false;activity.getSharedPreferences("chat-server",0).edit().clear().commit();activity.deleteDatabase("chat.sqlite");store=ChatStore(activity);store.put(JSONObject().put("id",id).put("title","Bewaren").put("sourceLabel","Recent").put("kind","human"));store.saveDraft(id,"Bewaren draft",3);activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put(id).toString()).putString("active",id).commit()}
 @After fun cleanup(){PopupRegistry.active().reversed().forEach{it.dismiss()};val workspaces=all(activity.window.decorView).filter{it.javaClass.simpleName=="ChatWorkspace"};activity.finish();Shadows.shadowOf(Looper.getMainLooper()).idle();workspaces.forEach{v->(v.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(v) as ChatStore).close()};store.close()}
 @Test fun retainedChatSwitchesComposerAndDestinationButKeepsProviderNamesAndDraft(){activity.open(ChatApp());Shadows.shadowOf(Looper.getMainLooper()).idle();val input=all(activity.window.decorView).filterIsInstance<EditText>().single{it.contentDescription==Ui.text("Chat invoer")};input.setSelection(2,7);Ui.setLanguage(activity,"en");assertEquals("Bewaren draft",input.text.toString());assertEquals(2,input.selectionStart);assertEquals(7,input.selectionEnd);assertEquals("Message…",input.hint.toString());assertEquals("Chat input",input.contentDescription.toString());assertTrue(all(activity.window.decorView).filterIsInstance<TextView>().any{it.text.toString()=="To: Bewaren · Recent"});assertEquals("Bewaren",store.conversation(id)!!.title);assertTrue(store.pending().isEmpty())}
 @Test fun generatedPlaceholderIsLocalizedButIdenticalProviderTextIsOpaque(){store.receive(id,JSONArray().put(JSONObject().put("id","raw").put("text","[Bericht verwijderd]").put("author","Bewaren").put("contentState","available")).put(JSONObject().put("id","deleted").put("contentState","deleted")));val rows=store.messages(id);val raw=chatBubble(activity,rows.first{it.optString("remoteId")=="raw"});val placeholder=chatBubble(activity,rows.first{it.optString("remoteId")=="deleted"});Ui.setLanguage(activity,"en");assertTrue(all(raw).filterIsInstance<TextView>().any{it.text.toString()=="[Bericht verwijderd]"});assertTrue(all(raw).filterIsInstance<TextView>().any{it.text.toString().matches(Regex("(.+ · )?From: Bewaren"))});assertTrue(all(placeholder).filterIsInstance<TextView>().any{it.text.toString()=="[Message deleted]"});assertTrue(all(placeholder).filterIsInstance<TextView>().none{it.text.toString().contains("unknown")});assertTrue(all(chatBubble(activity,rows.first{it.optString("remoteId")=="raw"},direct=true)).filterIsInstance<TextView>().none{it.text.toString().contains("From:")})}
 @Test fun bubbleMetaIsOneMutedLineWithTimeAndState(){val now=System.currentTimeMillis();val time=java.text.SimpleDateFormat("HH:mm",Ui.locale()).format(java.util.Date(now));assertEquals("$time · Wacht op verbinding".let{if(Ui.locale().language=="nl")it else "$time · "+Ui.text("Wacht op verbinding")},bubbleMeta(JSONObject().put("state","queued").put("created",now),false));assertEquals(time,bubbleMeta(JSONObject().put("state","Van: Sam").put("created",now),true));assertEquals("",bubbleMeta(JSONObject().put("state","Van: onbekend").put("uiStatus","from_unknown"),false))}
}
