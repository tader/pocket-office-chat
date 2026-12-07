package nl.tader.chat

import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="w960dp-h600dp-land-xhdpi")
class CaretVisibilityUiTest {
 private lateinit var activity:EpocActivity
 private lateinit var scroll:ChatTranscript
 private lateinit var content:LinearLayout
 private lateinit var unread:TextView
 private lateinit var nav:UnreadNavigationView
 private lateinit var viewport:ConversationViewport
 private lateinit var zoom:ContentZoom
 private lateinit var geometry:TranscriptGeometry
 private fun button(tag:String)=(0 until nav.childCount).map{nav.getChildAt(it)}.first{it.tag==tag}
 private fun row(height:Int)=TextView(activity).apply{text="Synthetic selectable message";setTextIsSelectable(true);layoutParams=LinearLayout.LayoutParams(-1,height)}
 private fun layout(width:Int=800,height:Int=400){viewport.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));viewport.layout(0,0,width,height);viewport.viewTreeObserver.dispatchOnPreDraw()}
 @Before fun setup(){
  LiveUpdates.active=false;activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get()
  activity.getSharedPreferences("content-zoom",0).edit().clear().commit()
  content=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
  unread=row(600);content.addView(row(500));content.addView(unreadDivider(activity),LinearLayout.LayoutParams(-1,40));content.addView(unread);content.addView(row(500))
  scroll=ChatTranscript(activity).apply{setPadding(0,10,0,10);addView(content)};geometry=TranscriptGeometry(scroll)
  nav=UnreadNavigationView(activity,{scroll.jumpTo(unread)},{scroll.jumpLatest()}).apply{bind(UnreadTarget(UnreadLocation.READY,"unread"))}
  zoom=ContentZoom(activity,"Caret fixture",scroll)
  viewport=ConversationViewport(activity,zoom,nav){nav.viewport(geometry.topVisible(unread),scroll.atBottom()&&geometry.bottomReached(content))}
  activity.setContentView(viewport);layout()
 }
 @After fun cleanup(){activity.finish()}
 @Test fun authoritativeMessageTopNotItsDividerOrVisibleBodyControlsUp(){
  scroll.restore(0,false);layout();assertEquals(View.VISIBLE,button("chat.firstUnread").visibility)
  scroll.restore(200,false);layout();assertEquals(View.INVISIBLE,button("chat.firstUnread").visibility)
  scroll.restore(unread.top,false);layout();assertEquals(View.INVISIBLE,button("chat.firstUnread").visibility)
  scroll.restore(unread.top+1,false);layout();assertEquals(View.VISIBLE,button("chat.firstUnread").visibility)
  assertTrue("long unread body is still visible",unread.getGlobalVisibleRect(android.graphics.Rect()))
  scroll.restore(150,false);layout();assertTrue(geometry.topVisible(content.getChildAt(1)));assertFalse(geometry.topVisible(unread));assertEquals(View.VISIBLE,button("chat.firstUnread").visibility)
 }
 @Test fun longLastRowMustReachItsBottomRegardlessOfFollowTolerance(){
  scroll.jumpLatest();layout();assertEquals(View.INVISIBLE,button("chat.latest").visibility)
  val end=scroll.scrollY;scroll.restore(end-1,false);layout();assertEquals(View.VISIBLE,button("chat.latest").visibility)
  scroll.restore(end-100,false);layout();assertTrue(content.getChildAt(3).getGlobalVisibleRect(android.graphics.Rect()));assertEquals(View.VISIBLE,button("chat.latest").visibility)
  scroll.jumpLatest();layout();assertEquals(View.INVISIBLE,button("chat.latest").visibility)
 }
 @Test fun appendsWhileReadingOlderContentAndFollowingLatestUseSettledLayout(){
  scroll.restore(200,false);layout();val y=scroll.scrollY;content.addView(row(400));layout();assertEquals(y,scroll.scrollY);assertFalse(scroll.followsLatest());assertEquals(View.VISIBLE,button("chat.latest").visibility)
  scroll.jumpLatest();layout();content.addView(row(400));layout();assertTrue(scroll.followsLatest());assertEquals(View.INVISIBLE,button("chat.latest").visibility)
 }
 @Test fun clippedParentsZoomAndResizeDoNotTreatAClippedEdgeAsVisible(){
  scroll.restore(unread.top,false);layout();assertTrue(geometry.topVisible(unread))
  zoom.setZoom(1.25f);layout();assertTrue(geometry.topVisible(unread))
  scroll.restore(unread.top+1,false);layout();assertFalse(geometry.topVisible(unread))
  scroll.restore(unread.top,false);layout(1100,300);assertTrue(geometry.topVisible(unread))
  scroll.jumpLatest();layout(600,180);assertEquals(View.INVISIBLE,button("chat.latest").visibility)
  (viewport.parent as ViewGroup).removeView(viewport)
  val clip=FrameLayout(activity).apply{clipChildren=true;addView(viewport,FrameLayout.LayoutParams(-1,400))};activity.setContentView(clip)
  clip.measure(View.MeasureSpec.makeMeasureSpec(800,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(220,View.MeasureSpec.EXACTLY));clip.layout(0,0,800,220);clip.viewTreeObserver.dispatchOnPreDraw()
  assertFalse("zoomed/clipped last content is not at usable bottom",geometry.bottomReached(content))
 }
 @Test fun hiddenTargetsRetainGeometryAndTransferKeyboardFocusWithoutChangingScroll(){
  scroll.restore(200,false);layout();nav.viewport(false,false);val up=button("chat.firstUnread");assertTrue(up.requestFocusFromTouch());val y=scroll.scrollY;val width=scroll.width
  nav.viewport(true,false);assertEquals(View.INVISIBLE,up.visibility);assertTrue(button("chat.latest").hasFocus());assertEquals(y,scroll.scrollY)
  nav.viewport(true,true);assertTrue(viewport.hasFocus());assertFalse(up.hasFocus());assertEquals(width,scroll.width);assertEquals(y,scroll.scrollY)
 }
 @Test fun offsetWindowUsesRootCoordinatesForBothUnreadAndLatestEdges(){
  val info=org.robolectric.util.ReflectionHelpers.getField<Any>(viewport,"mAttachInfo")
  val left=org.robolectric.util.ReflectionHelpers.getField<Int>(info,"mWindowLeft");val top=org.robolectric.util.ReflectionHelpers.getField<Int>(info,"mWindowTop")
  try{
   // Model a split-screen/window-manager origin without moving any views inside that window.
   org.robolectric.util.ReflectionHelpers.setField(info,"mWindowLeft",180);org.robolectric.util.ReflectionHelpers.setField(info,"mWindowTop",220)
   val location=IntArray(2);viewport.rootView.getLocationOnScreen(location);assertTrue(location[1]>=220)
   scroll.restore(unread.top,false);layout();assertEquals(View.INVISIBLE,button("chat.firstUnread").visibility)
   scroll.restore(unread.top+1,false);layout();assertEquals(View.VISIBLE,button("chat.firstUnread").visibility)
   scroll.jumpLatest();layout();assertEquals(View.INVISIBLE,button("chat.latest").visibility)
   scroll.restore(scroll.scrollY-1,false);layout();assertEquals(View.VISIBLE,button("chat.latest").visibility)
  }finally{org.robolectric.util.ReflectionHelpers.setField(info,"mWindowLeft",left);org.robolectric.util.ReflectionHelpers.setField(info,"mWindowTop",top)}
 }
 @Test fun allFitAndNoBoundaryStatesAvoidRedundantControlsButRetainRecovery(){
  content.removeAllViews();content.addView(unread,LinearLayout.LayoutParams(-1,80));nav.bind(UnreadTarget(UnreadLocation.READY,"short"));scroll.jumpLatest();layout()
  assertEquals(View.INVISIBLE,button("chat.firstUnread").visibility);assertEquals(View.INVISIBLE,button("chat.latest").visibility)
  for(state in listOf(UnreadLocation.NONE,UnreadLocation.FORCED,UnreadLocation.ATTENTION)){nav.bind(UnreadTarget(state));nav.viewport(false,true);assertEquals(View.INVISIBLE,button("chat.firstUnread").visibility)}
  for(state in listOf(UnreadLocation.UNKNOWN,UnreadLocation.OUTSIDE,UnreadLocation.RETRY,UnreadLocation.LOADING)){nav.bind(UnreadTarget(state));nav.viewport(false,true);assertEquals(View.VISIBLE,button("chat.firstUnread").visibility)}
  nav.bind(UnreadTarget(UnreadLocation.UNKNOWN),false);nav.viewport(false,true);assertEquals(View.INVISIBLE,button("chat.firstUnread").visibility)
  val detached=row(80);assertFalse(geometry.topVisible(detached))
 }
}
