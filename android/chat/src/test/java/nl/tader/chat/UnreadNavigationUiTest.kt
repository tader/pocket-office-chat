package nl.tader.chat

import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import org.json.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="w360dp-h640dp-xhdpi")
class UnreadNavigationUiTest {
 private fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList()
 @Test fun dividerTracksIncomingAndOlderRowsWithoutChangingIdentityOrSearchResults(){
  val a=Robolectric.buildActivity(EpocActivity::class.java).setup().get();Ui.setLanguage(a,"en")
  fun row(id:String,time:Long)=JSONObject().put("id",id).put("text",id).put("created",time)
  val views=ChatMessageViews(a);val initial=listOf(row("read",1),row("unread",2))
  val transcript=views.content("scope",initial,"",unread="unread");val unread=views.message("scope","unread")
  assertEquals("chat.unread.divider",transcript.getChildAt(1).tag);assertSame(unread,transcript.getChildAt(2))
  views.content("scope",listOf(row("older",0))+initial+row("incoming",3),"",unread="unread")
  assertEquals(5,transcript.childCount);assertEquals("chat.unread.divider",transcript.getChildAt(2).tag);assertSame(unread,transcript.getChildAt(3))
  views.content("scope",initial,"read",unread="unread");assertTrue(all(transcript).none{it.tag=="chat.unread.divider"})
  views.content("scope",initial,"",unread=null);assertEquals(2,transcript.childCount);assertSame(unread,transcript.getChildAt(1))
  a.finish()
 }
 @Test fun storeBoundaryUsesTimestampPredicateAndExactThreadWithoutAcknowledging(){
  val a=Robolectric.buildActivity(EpocActivity::class.java).setup().get();val store=ChatStore(a,"first-unread.sqlite")
  fun row(id:String,time:Long,thread:String="",own:Boolean=false)=JSONObject().put("id",id).put("text",id).put("created",time).put("threadId",thread).put("isOwn",own)
  try{
   store.put("chat","Chat","Synthetic","human")
   store.receive("chat",JSONArray().put(row("read",10)));store.markRead("chat")
   val before=store.readCheckpoint("chat")
   store.receive("chat",JSONArray().put(row("other-thread",11,"other")).put(row("own",12,"root",true)).put(row("root",13)).put(row("reply",14,"root")))
   assertEquals("remote:chat:other-thread",store.firstUnread("chat","",before.through))
   assertEquals("remote:chat:root",store.firstUnread("chat","root",before.through))
   assertNull(store.firstUnread("chat","missing",before.through));assertEquals(before,store.readCheckpoint("chat"))
   store.receive("chat",JSONArray().put(row("older",9,"root")));assertEquals("remote:chat:root",store.firstUnread("chat","root",before.through))
  }finally{store.close();a.finish()}
 }
 @Test fun replacingTranscriptDiscardsQueuedUnreadAnchorAndPrependAdjustment(){
  val a=Robolectric.buildActivity(EpocActivity::class.java).setup().get();val scroll=ChatTranscript(a)
  val old=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL};val marker=TextView(a).apply{text="Unread"};old.addView(TextView(a).apply{minimumHeight=800});old.addView(marker);scroll.addView(old)
  fun layout(){scroll.measure(View.MeasureSpec.makeMeasureSpec(720,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(400,View.MeasureSpec.EXACTLY));scroll.layout(0,0,720,400)}
  layout();scroll.jumpTo(marker);scroll.preservePrepend(300,old.height)
  scroll.removeView(old);scroll.addView(TextView(a).apply{minimumHeight=2000});scroll.restore(180,false);layout();assertEquals(180,scroll.position());assertFalse(scroll.followsLatest())
  scroll.removeAllViews();scroll.addView(TextView(a).apply{minimumHeight=2200});scroll.restore(0,true);layout();assertTrue(scroll.followsLatest());assertEquals(1800,scroll.scrollY)
  a.finish()
 }
 @Test fun actionsAreNativeKeyboardTargetsAndUnknownForcedLoadingAreTruthful(){
  val a=Robolectric.buildActivity(EpocActivity::class.java).setup().get();Ui.setLanguage(a,"en");var first=0;var latest=0
  val bar=UnreadNavigationView(a,{first++},{latest++});val buttons=all(bar).filterIsInstance<Button>();val status=all(bar).filterIsInstance<TextView>().first{it.tag=="chat.unread.status"}
  bar.bind(UnreadTarget(UnreadLocation.READY,"message"));buttons[0].performClick();buttons[1].performClick();assertEquals(1,first);assertEquals(1,latest);assertEquals(View.GONE,status.visibility)
  bar.bind(UnreadTarget(UnreadLocation.FORCED));assertFalse(buttons[0].isEnabled);assertTrue(status.text.toString().contains("manually"))
  bar.bind(UnreadTarget(UnreadLocation.LOADING));assertFalse(buttons[0].isEnabled);assertTrue(status.text.toString().contains("Loading"))
  bar.bind(UnreadTarget(UnreadLocation.UNKNOWN),false);assertFalse(buttons[0].isEnabled);assertTrue(buttons[1].isEnabled)
  bar.bind(UnreadTarget(UnreadLocation.RETRY));assertTrue(buttons[0].isEnabled);assertTrue(buttons[0].isFocusable)
  a.finish()
 }
 @Test fun firstUnreadLayoutStopsFollowUntilExplicitLatestAndPreservesAcrossResize(){
  val a=Robolectric.buildActivity(EpocActivity::class.java).setup().get();val scroll=ChatTranscript(a);val content=LinearLayout(a).apply{orientation=LinearLayout.VERTICAL}
  val messages=(0 until 20).map{TextView(a).apply{text="Synthetic message $it";minimumHeight=100;content.addView(this)}};scroll.addView(content)
  fun layout(width:Int,height:Int){scroll.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));scroll.layout(0,0,width,height)}
  layout(720,500);scroll.jumpTo(messages[5]);layout(720,500);assertEquals(messages[5].top,scroll.scrollY);assertFalse(scroll.followsLatest())
  val y=scroll.position();scroll.restore(y,false);layout(1100,400);assertEquals(y,scroll.position());assertFalse(scroll.followsLatest())
  scroll.jumpLatest();layout(1100,400);assertTrue(scroll.followsLatest());assertTrue(scroll.scrollY>y)
  a.finish()
 }
}
