package nl.tader.chat

import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ChatReactionUiTest {
 private fun labels(view:View):List<String> = (if(view is TextView) listOf(view.text.toString()) else emptyList()) + (if(view is ViewGroup) (0 until view.childCount).flatMap{labels(view.getChildAt(it))} else emptyList())
 @Test fun changingOnlyReactionsRefreshesTheVisibleMessage(){
  val views=ChatMessageViews(RuntimeEnvironment.getApplication())
  val row=JSONObject().put("id","m").put("text","Hallo").put("created",1)
  val first=views.content("conversation",listOf(row),"")
  assertTrue(labels(first).contains("Hallo"))
  val reactions=JSONArray().put(JSONObject().put("emoji","👍").put("count",2).put("me",true)).put(JSONObject().put("emoji","❤️").put("count",JSONObject.NULL).put("me",JSONObject.NULL))
  val updated=JSONObject(row.toString()).put("reactions",reactions.toString())
  val after=views.content("conversation",listOf(updated),"")
  assertSame(first,after)
  assertTrue(labels(after).any{it.contains("👍 2 ✓") && it.contains("❤️")})
  views.content("conversation",listOf(row),"")
  assertFalse(labels(first).any{it.contains("👍")})
 }
 @Test fun longPressUsesTheExactRemoteMessage(){
  var selected:String?=null
  val views=ChatMessageViews(RuntimeEnvironment.getApplication(),onReact={selected=it.optString("remoteId")})
  val row=JSONObject().put("id","local").put("remoteId","remote-exact").put("text","Hallo").put("created",1)
  val transcript=views.content("conversation",listOf(row),"")
  assertTrue(transcript.getChildAt(0).performLongClick())
  assertEquals("remote-exact",selected)
 }
 @Test fun reactionPillOpensDetailsAndPreservesTheSourceEmoji(){
  var selected:JSONArray?=null
  val views=ChatMessageViews(RuntimeEnvironment.getApplication(),onReactionDetails={selected=it})
  val reactions=JSONArray().put(JSONObject().put("emoji",":mendingheart:").put("count",2).put("me",false))
  val row=JSONObject().put("id","m").put("text","Hallo").put("reactions",reactions.toString())
  val transcript=views.content("conversation",listOf(row),"")
  fun find(v:View):View?=if(v.contentDescription=="Reacties bekijken")v else if(v is ViewGroup)(0 until v.childCount).firstNotNullOfOrNull{find(v.getChildAt(it))}else null
  val pill=find(transcript)!!;assertTrue((pill as TextView).text.toString().contains("❤️‍🩹"));assertTrue(pill.performClick())
  assertEquals(":mendingheart:",selected!!.getJSONObject(0).getString("emoji"))
  assertTrue(reactionDetails(selected!!).contains("Namen niet beschikbaar"))
 }
 @Test fun detailsPreserveSameNamesAndExplainIncompleteCoverage(){
  val users=JSONArray().put(JSONObject().put("id","one").put("displayName","Alex")).put(JSONObject().put("id","two").put("displayName","Alex"))
  val reaction=JSONObject().put("emoji","👍").put("count",3).put("users",users).put("usersComplete",false)
  val details=reactionDetails(JSONArray().put(reaction))
  assertTrue(details.contains("Alex, Alex"));assertTrue(details.contains("Niet alle namen zijn beschikbaar"))
 }
}
