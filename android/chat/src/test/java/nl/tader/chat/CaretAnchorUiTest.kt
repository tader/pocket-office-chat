package nl.tader.chat

import android.graphics.Rect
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
class CaretAnchorUiTest {
 @Test fun allVisibilityCombinationsReuseLatestScreenBoundsWithoutMovingTranscriptOrDraft(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get()
  try {
   val transcript=ChatTranscript(activity).apply{addView(TextView(activity).apply{minimumHeight=5000;text="Synthetic selectable transcript";setTextIsSelectable(true)})}
   var unreadClicks=0;var latestClicks=0
   val nav=UnreadNavigationView(activity,{unreadClicks++},{latestClicks++}).apply{bind(UnreadTarget(UnreadLocation.READY,"unread"))}
   val viewport=ConversationViewport(activity,transcript,nav)
   val draft=EditText(activity).apply{setText("Synthetic retained draft");setSelection(6)}
   val density=activity.resources.displayMetrics.density
   val root=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;addView(viewport,LinearLayout.LayoutParams(-1,0,1f));addView(draft,LinearLayout.LayoutParams(-1,(48*density).toInt()))}
   activity.setContentView(root)
   val up=nav.getChildAt(0);val down=nav.getChildAt(1)
   fun bounds(view:View):Rect{val p=IntArray(2);view.getLocationOnScreen(p);return Rect(p[0],p[1],p[0]+view.width,p[1]+view.height)}
   fun layout(width:Int,height:Int){root.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));root.layout(0,0,width,height)}
   // Heights include the composer; 120dp selects the horizontal fallback.
   for(width in listOf(640,1920))for(height in listOf(576,336)){
    nav.viewport(false,true);layout(width,height)
    assertEquals("up-only resize keeps both screen anchors equal",bounds(down),bounds(up))
    nav.viewport(false,false);layout(width,height);transcript.restore(100,false);layout(width,height)
    assertEquals(if(height==336)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL,nav.orientation)
    val anchor=bounds(down);val originalUp=bounds(up);val gutter=bounds(nav);val content=bounds(transcript);val y=transcript.scrollY
    assertEquals((48*density+.5f).toInt(),anchor.width());assertEquals(anchor.width(),anchor.height())
    if(nav.orientation==LinearLayout.VERTICAL)assertEquals(originalUp.bottom,anchor.top)else assertEquals(originalUp.right,anchor.left)
    for((firstVisible,latest) in listOf(false to true,false to false,true to false,true to true,false to false)){
     nav.viewport(firstVisible,latest);layout(width,height)
     assertEquals(content,bounds(transcript));assertEquals(gutter,bounds(nav));assertEquals(y,transcript.scrollY);assertFalse(transcript.followsLatest())
     assertEquals("Synthetic retained draft",draft.text.toString());assertEquals(6,draft.selectionStart)
     assertEquals(if(firstVisible)View.INVISIBLE else View.VISIBLE,up.visibility);assertEquals(if(latest)View.INVISIBLE else View.VISIBLE,down.visibility)
     if(!firstVisible)assertEquals(if(latest)anchor else originalUp,bounds(up))
     if(!latest)assertEquals(anchor,bounds(down))
     val focusable=ArrayList<View>();nav.addFocusables(focusable,View.FOCUS_FORWARD,View.FOCUSABLES_ALL)
     val accessible=ArrayList<View>();nav.addChildrenForAccessibility(accessible)
     if(firstVisible){assertFalse(focusable.contains(up));assertFalse(accessible.contains(up))}
     if(latest){assertFalse(focusable.contains(down));assertFalse(accessible.contains(down))}
    }
    nav.viewport(false,true);layout(width,height)
    val local=bounds(nav);val x=anchor.centerX()-local.left;val yTap=anchor.centerY()-local.top
    val clicksBefore=unreadClicks
    for(action in listOf(MotionEvent.ACTION_DOWN,MotionEvent.ACTION_UP)){
     val event=MotionEvent.obtain(0,0,action,x.toFloat(),yTap.toFloat(),0)
     try{assertTrue(nav.dispatchTouchEvent(event))}finally{event.recycle()}
    }
    Shadows.shadowOf(android.os.Looper.getMainLooper()).idle()
    assertEquals(clicksBefore+1,unreadClicks);assertEquals(0,latestClicks)
    nav.viewport(false,false);layout(width,height);assertTrue(down.requestFocusFromTouch())
    nav.viewport(false,true);layout(width,height);assertTrue(up.hasFocus());assertEquals(anchor,bounds(up))
    nav.viewport(true,true);layout(width,height);assertTrue(viewport.isFocused);assertFalse(up.hasFocus());assertFalse(down.hasFocus())
    nav.viewport(false,true);layout(width,height)
   }
  } finally {activity.finish()}
 }
}
