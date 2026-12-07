package nl.tader.chat

import android.os.Looper
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="w960dp-h480dp-land-xhdpi")
class ConversationSwitchingTest {
 private fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList()
 @Test fun pickerFiltersKeepSourceScopeAndMixedStateThroughRefresh(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl")
  fun c(id:String,source:String)=Conversation(id,"Same title $id",source,"agent",false,"",sourceId=source)
  val rows=listOf(c("mixed","one"),c("attention","one"),c("unknown","one"),c("other","two"))
  val states=mapOf("mixed" to ConversationReadState(-2,true,true),"attention" to ConversationReadState(-2,false,true),"unknown" to ConversationReadState(UNREAD_UNKNOWN,null),"other" to ConversationReadState(4,true))
  var opened="";val picker=ConversationPicker(activity,rows,{opened=it},{},state={states[it]?:ConversationReadState(1,true)})
  try{
   picker.show("one","Scoped source");val root=picker.dialog.window!!.decorView;val list=all(root).filterIsInstance<ListView>().single();val search=all(root).filterIsInstance<EditText>().single()
   fun ids()=(0 until list.count).map{(list.adapter.getItem(it) as Conversation).id}
   all(root).first{it.tag=="chat.table.filter.unread"}.performClick();assertEquals(listOf("mixed"),ids())
   search.setText("Same");picker.update(listOf(c("new","one"))+rows);picker.refreshUnread();assertTrue(search.hasFocus());assertEquals(listOf("new","mixed"),ids())
   picker.dialog.dispatchKeyEvent(KeyEvent(0,KeyEvent.KEYCODE_ENTER));picker.dialog.dispatchKeyEvent(KeyEvent(1,KeyEvent.KEYCODE_ENTER));assertEquals("mixed",opened)
   picker.show("one","Scoped source");all(root).first{it.tag=="chat.table.filter.attention"}.performClick();assertEquals(setOf("mixed","attention"),ids().toSet());assertFalse("other" in ids())
  }finally{picker.dialog.dismiss();activity.finish()}
 }
 @Test fun rowKeepsOpaqueTitleAndSourceAndSeparatesActiveFromKeyboardFocus(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().get();Ui.setLanguage(activity,"nl")
  val c=Conversation("one","Keep this exact name","Opaque profile · Work","human",false,"")
  val row=ConversationRowView(activity);row.bind(c,ConversationReadState(2,true),false,true)
  assertFalse(row.isSelected);assertTrue(row.isActivated)
  assertTrue(row.contentDescription.toString().contains("2"));assertTrue(row.contentDescription.toString().contains(c.source))
  val source=all(row).first{it.tag=="chat.row.source"} as TextView;assertEquals(c.source,source.text.toString())
  row.bind(c,ConversationReadState(-2,true,true),true,false)
  assertTrue(row.isSelected);assertFalse(row.isActivated);assertTrue(row.contentDescription.toString().contains("aandacht"));assertTrue(row.contentDescription.toString().contains("ongelezen"))
  assertTrue(row.minimumHeight>=48*activity.resources.displayMetrics.density)
  activity.finish()
 }
 @Test fun matchingKeepsCombinedDisplayLabelsAndSourceRestriction(){
  val c=Conversation("one","Planning 0001","Signal/Privé","human",false,"",sourceId="private")
  assertTrue(conversationMatches(c,"Planning 0001 · Signal/Privé","private"));assertFalse(conversationMatches(c,"Planning 0001 · Signal/Privé","work"))
  assertEquals("! ● Name",conversationStateLabel("Name",ConversationReadState(-2,true,true)))
  assertEquals("! Name",conversationStateLabel("Name",ConversationReadState(-2,false,true)))
  assertEquals("● Name",conversationStateLabel("Name",ConversationReadState(-1,true)))
  assertEquals("? Name",conversationStateLabel("Name",ConversationReadState(0,null)))
 }
 @Test fun pickerReadsEachMatchingStateOnceAndDoesNoRefreshAfterDismissal(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl")
  val rows=(0 until 2000).map{Conversation("id-$it","Chat $it","Signal","human",false,"",sourceId="source")}
  var reads=0;val picker=ConversationPicker(activity,rows,{},{},state={reads++;ConversationReadState(1,true)})
  try{picker.show("source","Source");Shadows.shadowOf(Looper.getMainLooper()).idle();reads=0;picker.refreshUnread();assertEquals(2000,reads);picker.dialog.dismiss();reads=0;picker.refreshUnread();picker.update(rows);assertEquals(0,reads)}finally{picker.dialog.dismiss();activity.finish()}
 }

 @Test fun listFocusedPickerMovesItsOutlineAndOpensTheSameIdentity(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl")
  val rows=listOf("one","two","three").map{Conversation(it,it,"Signal","human",false,"")};var opened="";val picker=ConversationPicker(activity,rows,{opened=it},{})
  try{picker.show();val list=all(picker.dialog.window!!.decorView).filterIsInstance<ListView>().single();list.requestFocus();list.setSelection(1);Shadows.shadowOf(Looper.getMainLooper()).idle()
   val row=list.adapter.getView(1,null,list);assertTrue(row.isActivated);assertFalse(list.adapter.getView(0,null,list).isActivated)
   picker.dialog.dispatchKeyEvent(KeyEvent(0,KeyEvent.KEYCODE_ENTER));picker.dialog.dispatchKeyEvent(KeyEvent(1,KeyEvent.KEYCODE_ENTER));assertEquals("two",opened)
  }finally{picker.dialog.dismiss();activity.finish()}
 }

 @Test fun softwareDoneOpensHighlightedResultWithoutFullscreenExtraction(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl");var opened=""
  val c=Conversation("one","Chat","Signal · Opaque profile","human",false,"");val picker=ConversationPicker(activity,listOf(c),{opened=it},{})
  try{picker.show();val field=all(picker.dialog.window!!.decorView).filterIsInstance<EditText>().single();assertTrue(field.imeOptions and android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI!=0);field.onEditorAction(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);assertEquals("one",opened);assertFalse(picker.dialog.isShowing)}finally{picker.dialog.dismiss();activity.finish()}
 }
 @Test fun condensedTypingRowRetainsItsFullAccessibleSourceAndTouchHeight(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().get();val c=Conversation("one","Chat","Signal · Opaque profile","human",false,"")
  val row=ConversationRowView(activity);row.bind(c,ConversationReadState(1,true),false,true,condensed=true)
  assertEquals(View.GONE,all(row).first{it.tag=="chat.row.source"}.visibility);assertTrue(row.contentDescription.toString().contains(c.source));assertTrue(row.minimumHeight>=48*activity.resources.displayMetrics.density)
  row.bind(c,ConversationReadState(1,true),false,false);assertEquals(View.VISIBLE,all(row).first{it.tag=="chat.row.source"}.visibility);activity.finish()
 }

 @Test fun layoutObservationFollowsAttachmentAndLegacyImeDoesNotNeedAWarmFrame(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();val root=FrameLayout(activity);activity.setContentView(root);val child=View(activity);var calls=0;child.observeConversationLayout{calls++};root.addView(child)
  root.viewTreeObserver.dispatchOnGlobalLayout();assertTrue(calls>0);root.removeView(child);val detached=calls;root.viewTreeObserver.dispatchOnGlobalLayout();assertEquals(detached,calls)
  root.addView(child);root.viewTreeObserver.dispatchOnGlobalLayout();assertTrue(calls>detached)
  assertTrue(conversationLegacyImeVisible(1080,760,2f));assertTrue(conversationLegacyImeVisible(640,320,2f));assertFalse(conversationLegacyImeVisible(640,592,2f));activity.finish()
 }
 @Test fun emptyPickerHasVisibleRecoveryText(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl");val picker=ConversationPicker(activity,listOf(Conversation("one","Chat","Signal","human",false,"")),{},{})
  try{picker.show();val root=picker.dialog.window!!.decorView;all(root).filterIsInstance<EditText>().single().setText("not found");Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue(all(root).filterIsInstance<TextView>().any{it.text.toString()=="Geen gesprekken gevonden"&&it.visibility==View.VISIBLE});assertFalse(all(root).first{it.tag=="chat.picker.open"}.isEnabled)}finally{picker.dialog.dismiss();activity.finish()}
 }

}
