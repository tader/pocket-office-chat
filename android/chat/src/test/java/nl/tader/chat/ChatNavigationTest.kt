package nl.tader.chat

import android.app.AlertDialog
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="w960dp-h480dp-land-xhdpi")
class ChatNavigationTest{
 private lateinit var activity:EpocActivity
 private lateinit var store:ChatStore
 private val ids=(0 until 2000).map{"conversation-$it"}
 @Before fun setup(){
  LiveUpdates.active=false;LiveUpdates.ready=false
  activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"nl")
  store=ChatStore(activity)
  // Fast fixture creation must not hide the cost of the production navigation path.
  val db=store.writableDatabase;db.beginTransaction()
  try{ids.forEachIndexed{n,id->store.put(id,"Planning %04d".format(n),if(n%2==0)"Teams/Werk" else "Signal/Privé","human")};db.setTransactionSuccessful()}finally{db.endTransaction()}
  ids.take(8).forEach{id->store.receive(id,JSONArray().apply{for(n in 0 until 100)put(JSONObject().put("id","message-$n").put("text","Bericht $n "+"Leesbare berichttekst. ".repeat(8)).put("created",n).put("isOwn",n%2==0))})}
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray(ids.take(8)).toString()).putString("active",ids[0]).commit()
  activity.open(ChatApp());layout()
 }
 @After fun cleanup(){PopupRegistry.active().forEach{it.dismiss()};store.close();activity.finish();shadowOf(Looper.getMainLooper()).idle();all(activity.window.decorView).filter{it.javaClass.simpleName=="ChatWorkspace"}.forEach{v->(v.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(v) as ChatStore).close()}}
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun layout(){shadowOf(Looper.getMainLooper()).idle();val v=activity.window.decorView;val width=activity.resources.displayMetrics.widthPixels;val height=activity.resources.displayMetrics.heightPixels;v.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));v.layout(0,0,width,height);shadowOf(Looper.getMainLooper()).idle()}
 private fun key(code:Int,ctrl:Boolean=false){val meta=if(ctrl)KeyEvent.META_CTRL_ON else 0;activity.dispatchKeyShortcutEvent(KeyEvent(0,0,KeyEvent.ACTION_DOWN,code,0,meta))}
 @Test fun openConversationHeadingIsDistinctFromClickableItems(){
  activity.getSharedPreferences("chat-ui",0).edit().putString("position","left").commit()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  workspace.javaClass.getDeclaredMethod("render",Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(workspace,false);layout()
  val side=all(activity.window.decorView).first{it.contentDescription=="Chat zijpaneel"}
  val list=all(side).filterIsInstance<android.widget.ListView>().single()
  val heading=list.adapter.getView(0,null,list) as android.widget.TextView
  val item=all(list.adapter.getView(1,null,list)).filterIsInstance<android.widget.TextView>().first{it.tag=="chat.row.title"}
  assertEquals("OPEN GESPREKKEN",heading.text.toString())
  assertFalse("heading is not an action",heading.isClickable);assertTrue("conversation is selectable",all(side).filterIsInstance<android.widget.ListView>().single().adapter.isEnabled(1));assertTrue("heading is smaller",heading.textSize<item.textSize)
 }
 @Test fun navigatorSupportsKeyboardFocusAndActivation(){
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  val search=all(workspace).first{it.tag=="chat.sidebar.search"} as EditText
  search.setText("Planning 0001");search.requestFocus();layout()
  search.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_DPAD_DOWN));search.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_DPAD_DOWN))
  search.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER));search.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ENTER));layout()
  assertEquals(ids[1],workspace.javaClass.getDeclaredField("active").apply{isAccessible=true}.get(workspace))
  val rows=all(workspace).filterIsInstance<ConversationRowView>()
  assertTrue(rows.any{it.contentDescription.toString().contains("Planning 0001")&&it.contentDescription.toString().contains("huidig gesprek")})
 }
 @Test fun overviewAndOptionalSplitKeepConversationAvailable(){
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  key(KeyEvent.KEYCODE_K,true);layout()
  val table=all(workspace).first{it.tag=="chat.conversations.table"}
  assertTrue(table.isShown)
  workspace.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ESCAPE));workspace.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,KeyEvent.KEYCODE_ESCAPE));layout()
  assertTrue(all(workspace).none{it.tag=="chat.conversations.table"})
  (workspace as EpocCommandProvider).menuCommands().single{it.id=="chat.table.split"}.action();layout()
  assertTrue(all(workspace).first{it.tag=="chat.conversations.table"}.isShown)
  assertTrue(all(workspace).first{it.contentDescription=="Chat invoer"}.isShown)
 }
 @Test fun benchmarkNavigation(){
  var start=System.nanoTime();key(KeyEvent.KEYCODE_K,true);layout()
  val field=all(activity.window.decorView).first{it.tag=="chat.table.search"} as EditText
  val openMs=(System.nanoTime()-start)/1e6
  start=System.nanoTime();repeat(15){field.setText("Planning ${it%10}")};val searchMs=(System.nanoTime()-start)/1e6/15
  field.setText("");start=System.nanoTime();repeat(12){key(KeyEvent.KEYCODE_TAB,true)};val tabsMs=(System.nanoTime()-start)/1e6/12
  println("CHAT_BENCH conversations=2000 openMs=$openMs searchPerKeyMs=$searchMs tabMs=$tabsMs")
  assertTrue(all(activity.window.decorView).any{it.contentDescription=="Chat invoer"})
 }
 private var directPicker:ConversationPicker?=null
 private fun picker():android.app.Dialog{val choice=directPicker?:ConversationPicker(activity,store.conversations(),{id->val w=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};w.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true}.invoke(w,id)},{ }).also{directPicker=it};choice.show();return choice.dialog}
 private fun dialogKey(dialog:android.app.Dialog,key:Int){dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,key));dialog.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_UP,key));shadowOf(Looper.getMainLooper()).idle()}
 @Test fun arrowsAndEnterWorkWithoutLeavingSearchField(){
  val dialog=picker();val field=all(dialog.window!!.decorView).filterIsInstance<EditText>().first();val list=all(dialog.window!!.decorView).filterIsInstance<android.widget.ListView>().first()
  field.setText("Planning 000");shadowOf(Looper.getMainLooper()).idle();assertEquals(10,list.adapter.count);assertTrue(field.hasFocus())
  dialogKey(dialog,KeyEvent.KEYCODE_DPAD_DOWN);assertTrue(field.hasFocus());assertEquals(1,list.checkedItemPosition)
  dialogKey(dialog,KeyEvent.KEYCODE_DPAD_UP);assertEquals(0,list.checkedItemPosition)
  field.setText("Planning 0001");assertEquals(1,list.adapter.count)
  dialogKey(dialog,KeyEvent.KEYCODE_ENTER);assertFalse(dialog.isShowing);layout()
  assertTrue(all(activity.window.decorView).filterIsInstance<android.widget.TextView>().any{it.text.toString()=="Aan: Planning 0001 · Signal/Privé"})
 }
 @Test fun noResultsDoesNotOpenSomethingElseAndEscapePreservesDraft(){
  val input=all(activity.window.decorView).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")};input.setText("Concept behouden");input.setSelection(4)
  val dialog=picker();val field=all(dialog.window!!.decorView).filterIsInstance<EditText>().first();field.setText("not present")
  dialogKey(dialog,KeyEvent.KEYCODE_DPAD_UP);dialogKey(dialog,KeyEvent.KEYCODE_DPAD_DOWN);dialogKey(dialog,KeyEvent.KEYCODE_ENTER)
  assertTrue(dialog.isShowing);assertFalse(all(dialog.window!!.decorView).first{it.tag=="chat.picker.open"}.isEnabled)
  dialogKey(dialog,KeyEvent.KEYCODE_ESCAPE);assertFalse(dialog.isShowing);assertEquals("Concept behouden",input.text.toString());assertEquals(4,input.selectionStart)
 }
 @Test fun cachedTabsAndUnchangedBubblesAreReusedAfterIncomingUpdate(){
  fun transcript()=(all(activity.window.decorView).first{it.contentDescription=="Chat berichten"} as android.widget.ScrollView).getChildAt(0) as ViewGroup
  val original=transcript();val retained=original.getChildAt(1)
  repeat(8){key(KeyEvent.KEYCODE_TAB,true)};layout();assertSame(original,transcript())
  store.receive(ids[0],JSONArray().put(JSONObject().put("id","new-arrival").put("text","Nieuw bericht").put("created",5000)))
  all(activity.window.decorView).filterIsInstance<LiveRefreshProvider>().first().refreshFromLive("connection");layout()
  assertSame(original,transcript());assertSame(retained,transcript().getChildAt(0));assertEquals(100,transcript().childCount)
 }

 @Test fun pickerReopensFromCachedDirectoryAndResetsSearch(){
  val first=picker();val field=all(first.window!!.decorView).filterIsInstance<EditText>().first();field.setText("Planning 0001");first.dismiss()
  val second=picker();assertSame(first,second);assertEquals("",field.text.toString())
  val list=all(second.window!!.decorView).filterIsInstance<android.widget.ListView>().first();assertEquals(2000,list.adapter.count)
 }

 @Test fun enterOpensTheArrowSelectedResult(){
  val dialog=picker();val field=all(dialog.window!!.decorView).filterIsInstance<EditText>().first();val list=all(dialog.window!!.decorView).filterIsInstance<android.widget.ListView>().first();field.setText("Planning 000");shadowOf(Looper.getMainLooper()).idle()
  val expected=list.adapter.getItem(1) as Conversation
  dialogKey(dialog,KeyEvent.KEYCODE_DPAD_DOWN);assertTrue(field.hasFocus());dialogKey(dialog,KeyEvent.KEYCODE_ENTER);layout()
  assertTrue(all(activity.window.decorView).filterIsInstance<android.widget.TextView>().any{it.text.toString()=="Aan: ${expected.title} · ${expected.source}"})
 }
 @Test fun newRowsFollowAtBottomButDoNotInterruptBackreading(){
  val scroll=all(activity.window.decorView).first{it.contentDescription=="Chat berichten"} as android.widget.ScrollView
  fun end()=(scroll.getChildAt(0).height-scroll.height).coerceAtLeast(0)
  assertTrue(end()>0);assertEquals(end(),scroll.scrollY)
  fun receive(n:Int){store.receive(ids[0],JSONArray().put(JSONObject().put("id","arrival-$n").put("text","Nieuw $n").put("created",5000+n)));all(activity.window.decorView).filterIsInstance<LiveRefreshProvider>().first().refreshFromLive("connection");layout()}
  scroll.scrollTo(0,0);receive(1);assertEquals(0,scroll.scrollY)
  scroll.scrollTo(0,end());receive(2);assertEquals(end(),scroll.scrollY)
  val composer=all(activity.window.decorView).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")};assertTrue(composer.hasFocus())
 }
 @Test fun liveDirectoryUpdateKeepsTypedQueryAndSelection(){
  var opened="";val first=store.conversations();val picker=ConversationPicker(activity,first,{opened=it},{})
  picker.show();val field=all(picker.dialog.window!!.decorView).filterIsInstance<EditText>().first();val list=all(picker.dialog.window!!.decorView).filterIsInstance<android.widget.ListView>().first()
  field.setText("Planning 0001");val selected=list.adapter.getItem(0) as Conversation
  store.put("new","Planning 0001 extra","Teams","human");picker.update(store.conversations());assertEquals("Planning 0001",field.text.toString());assertTrue(field.hasFocus())
  dialogKey(picker.dialog,KeyEvent.KEYCODE_ENTER);assertEquals(selected.id,opened)
 }

 @Test fun directoryRefreshDoesNotCloseThePickerAndSourceSelectionFiltersItsResults(){
  val context=activity;var refreshed=0
  val rows=listOf(Conversation("wa","Brandon","WhatsApp","human",false,"",sourceId="wa"),Conversation("teams","Brandon","Teams","human",false,"",sourceId="teams"))
  val choice=ConversationPicker(context,rows,{},{},{refreshed++});choice.show("wa","WhatsApp")
  val field=all(choice.dialog.window!!.decorView).filterIsInstance<EditText>().first();field.setText("Brandon")
  val list=all(choice.dialog.window!!.decorView).filterIsInstance<android.widget.ListView>().first();assertEquals(1,list.adapter.count)
  all(choice.dialog.window!!.decorView).first{it.tag=="chat.picker.refresh"}.performClick();assertEquals(1,refreshed);assertTrue(choice.dialog.isShowing);assertEquals("Brandon",field.text.toString())
  choice.update(rows+Conversation("next","Brandon second page","WhatsApp","human",false,"",sourceId="wa"));assertEquals(2,list.adapter.count);assertEquals("Brandon",field.text.toString());assertTrue(field.hasFocus());choice.dialog.dismiss()
 }

 @Test fun pickerUnreadRefreshKeepsQueryAndExposesAccessibleState(){
  var count=0
  val rows=listOf(Conversation("one","Planning","Teams","human",false,""))
  val picker=ConversationPicker(activity,rows,{},{},{},{count});picker.show()
  val field=all(picker.dialog.window!!.decorView).filterIsInstance<EditText>().first();field.setText("Plan")
  val list=all(picker.dialog.window!!.decorView).filterIsInstance<android.widget.ListView>().first()
  count=3;picker.refreshUnread()
  val row=list.adapter.getView(0,null,list)
  assertTrue(all(row).filterIsInstance<android.widget.TextView>().any{it.text.toString().startsWith("● 3")});assertTrue(row.contentDescription.toString().contains("3"));assertEquals("Plan",field.text.toString());assertTrue(field.hasFocus())
  picker.dialog.dismiss()
 }

 @Test fun activeTabIsRevealedWithoutTakingComposerFocus(){
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  workspace.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true}.invoke(workspace,ids[7]);repeat(3){layout()}
  val tab=all(activity.window.decorView).first{it.tag=="chat.open.tab.${ids[7]}"}
  val rect=android.graphics.Rect();assertTrue(tab.getGlobalVisibleRect(rect));assertEquals(tab.width,rect.width())
  assertTrue(all(workspace).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")}.hasFocus())
 }

 @Test fun collectionDoesNotHideUnrelatedOpenTabsOnTheLeft(){
  store.addCollection("Subset");store.assign(ids[0],"Subset",true)
  activity.getSharedPreferences("chat-ui",0).edit().putString("position","left").commit()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};workspace.javaClass.getDeclaredField("collection").apply{isAccessible=true}.set(workspace,"Subset")
  workspace.javaClass.getDeclaredMethod("render",Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(workspace,false);layout()
  val list=all(workspace).first{it.tag=="chat.sidebar.list"} as android.widget.ListView
  val shown=(0 until list.count).mapNotNull{list.adapter.getItem(it) as? Conversation}.map{it.id}
  assertTrue(shown.containsAll(ids.take(8)));assertFalse(shown.contains(ids[9]))
 }
 @Test fun badgeRefreshKeepsTheManuallyBrowsedTabPosition(){
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  val tabs=workspace.javaClass.getDeclaredField("tabsScroll").apply{isAccessible=true}
  val before=tabs.get(workspace) as android.widget.HorizontalScrollView;before.scrollTo(400,0);val offset=before.scrollX
  val version=workspace.javaClass.getDeclaredField("agentBadgeRevision").apply{isAccessible=true};version.setLong(workspace,version.getLong(workspace)+1)
  workspace.javaClass.getDeclaredMethod("render",Boolean::class.javaPrimitiveType).apply{isAccessible=true}.invoke(workspace,false);repeat(2){layout()}
  assertSame("badge refresh keeps scroller",before,tabs.get(workspace));assertEquals("width ${before.width}, child ${before.getChildAt(0).width}",offset,(tabs.get(workspace) as android.widget.HorizontalScrollView).scrollX)
 }
 @Test fun cachedSourcePickerDoesNotMakeSubsequentTabSwitchesScanItsRows(){
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  workspace.javaClass.getDeclaredMethod("choose",JSONObject::class.java).apply{isAccessible=true}.invoke(workspace,JSONObject().put("id","").put("label","Synthetic source"));layout()
  val picker=workspace.javaClass.getDeclaredField("picker").apply{isAccessible=true}.get(workspace) as ConversationPicker;picker.dialog.dismiss();layout()
  val start=System.nanoTime();repeat(12){key(KeyEvent.KEYCODE_TAB,true)};layout()
  println("CHAT_BENCH sourcePickerClosedTabMs="+(System.nanoTime()-start)/1e6/12);assertFalse(picker.dialog.isShowing)
 }

 @Test fun switchingBackFromLeftTabsRevealsTheNewActiveConversation(){
  val w=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};val render=w.javaClass.getDeclaredMethod("render",Boolean::class.javaPrimitiveType).apply{isAccessible=true}
  activity.getSharedPreferences("chat-ui",0).edit().putString("position","left").commit();render.invoke(w,false);layout()
  w.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true}.invoke(w,ids[7]);layout()
  activity.getSharedPreferences("chat-ui",0).edit().putString("position","top").commit();render.invoke(w,false);repeat(3){layout()}
  val tab=all(activity.window.decorView).first{it.tag=="chat.open.tab.${ids[7]}"};val rect=android.graphics.Rect();assertTrue(tab.getGlobalVisibleRect(rect));assertEquals(tab.width,rect.width())
 }

 @Test fun compactFiltersCloseWhenOverviewDetachesAndWorkAfterReopening(){
  val w=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};key(KeyEvent.KEYCODE_K,true);layout();val table=all(w).filterIsInstance<ConversationTable>().single();val show=table.javaClass.getDeclaredMethod("showFilters").apply{isAccessible=true}
  show.invoke(table);val first=PopupRegistry.active().last();assertTrue(first.isShowing)
  w.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true}.invoke(w,ids[0]);layout();assertFalse(first.isShowing)
  key(KeyEvent.KEYCODE_K,true);layout();show.invoke(table);val second=PopupRegistry.active().last();assertTrue(second.isShowing);second.dismiss();layout();assertTrue(all(table).any{it.tag=="chat.table.source"})
 }

}
