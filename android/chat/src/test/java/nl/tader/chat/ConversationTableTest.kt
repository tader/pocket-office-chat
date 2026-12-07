package nl.tader.chat

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import nl.tader.toolkit.EpocActivity
import nl.tader.toolkit.Ui
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class ConversationTableTest {
 private fun all(v:View):List<View> = listOf(v)+if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList()
 @Test fun filtersAndSortUseRealSnapshotsAndKeepUnknownReadStateOutOfReadFilter(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().get();Ui.setLanguage(activity,"en")
  var opened="";val table=ConversationTable(activity){opened=it};activity.setContentView(table)
  val a=Conversation("a","Alpha","WhatsApp","human",false,"",sourceId="wa")
  val b=Conversation("b","Beta","Signal","human",false,"",sourceId="signal")
  val c=Conversation("c","Gamma","WhatsApp","human",false,"",sourceId="wa")
  table.update(listOf(a,b,c),"",{if(it.id=="a")2 else 0},mapOf("a" to 5L,"b" to 20L,"c" to 10L),setOf("a","b"))
  val list=all(table).filterIsInstance<ListView>().single();val sort=all(table).first{it.tag=="chat.table.sort"} as Spinner
  val source=all(table).first{it.tag=="chat.table.source"} as Spinner
  fun names()=(0 until list.count).map{list.adapter.getItem(it).toString()}
  shadowOf(Looper.getMainLooper()).idle();assertTrue(names()[0].contains("Beta"))
  sort.setSelection(1);shadowOf(Looper.getMainLooper()).idle();assertTrue(names()[0].contains("Alpha"))
  table.setReadFilter(ConversationFilter.READ);shadowOf(Looper.getMainLooper()).idle();assertEquals(1,list.count);assertTrue(names()[0].contains("Beta"))
  table.setReadFilter(ConversationFilter.UNREAD);shadowOf(Looper.getMainLooper()).idle();assertEquals(1,list.count);assertTrue(names()[0].contains("Alpha"))
  table.setReadFilter(ConversationFilter.ALL);source.setSelection(2);shadowOf(Looper.getMainLooper()).idle();assertEquals(2,list.count)
  val search=all(table).first{it.tag=="chat.table.search"} as EditText;search.setText("gamma");assertEquals(1,list.count)
  list.performItemClick(null,0,list.getItemIdAtPosition(0));assertEquals("c",opened)
  activity.finish()
 }
 @Test fun compactRowsPreserveSelectionAndUnknownStatus(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().get();Ui.setLanguage(activity,"en")
  val table=ConversationTable(activity){};activity.setContentView(table)
  val conversation=Conversation("a","A very long conversation name","Signal · Account","human",false,"",sourceId="signal")
  table.update(listOf(conversation),"a",{0},emptyMap(),emptySet())
  val density=activity.resources.displayMetrics.density
  table.measure(View.MeasureSpec.makeMeasureSpec((320*density).toInt(),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec((500*density).toInt(),View.MeasureSpec.EXACTLY))
  table.layout(0,0,table.measuredWidth,table.measuredHeight)
  val list=all(table).filterIsInstance<ListView>().single()
  val row=list.adapter.getView(0,null,list) as ViewGroup
  assertTrue(row.isSelected);assertTrue(row.contentDescription.toString().contains("read status unknown"))
  assertEquals(View.GONE,all(row).first{it.tag=="chat.row.latest"}.visibility)
  val options=all(table).first{it.tag=="chat.table.options"};assertEquals(View.VISIBLE,options.visibility)
  activity.finish()
 }

 @Test fun searchKeyboardKeepsHighlightedIdentityAcrossRefreshAndOpensOnce(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en")
  val opened=mutableListOf<String>();val table=ConversationTable(activity){opened+=it};activity.setContentView(table)
  val rows=listOf("a","b","c").map{Conversation(it,"Chat $it","Signal","human",false,"")}
  table.update(rows,"a",{1},mapOf("a" to 30L,"b" to 20L,"c" to 10L),rows.map{it.id}.toSet())
  table.beginSearch();shadowOf(Looper.getMainLooper()).idle()
  val search=all(table).first{it.tag=="chat.table.search"} as EditText
  assertTrue(search.hasFocus())
  fun key(code:Int){search.dispatchKeyEvent(android.view.KeyEvent(0,code));search.dispatchKeyEvent(android.view.KeyEvent(1,code));shadowOf(Looper.getMainLooper()).idle()}
  key(android.view.KeyEvent.KEYCODE_DPAD_DOWN)
  table.update(rows,"a",{2},mapOf("a" to 30L,"c" to 20L,"b" to 10L),rows.map{it.id}.toSet());shadowOf(Looper.getMainLooper()).idle()
  assertTrue(search.hasFocus());key(android.view.KeyEvent.KEYCODE_ENTER);assertEquals(listOf("b"),opened)
  search.setText("no such chat");key(android.view.KeyEvent.KEYCODE_ENTER);assertEquals(1,opened.size)
  activity.finish()
 }
 @Test fun visibleFiltersSeparateAttentionUnknownAndForcedUnreadAndResetOldSearchScope(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en")
  var next=0;val table=ConversationTable(activity,nextUnread={next++}){};activity.setContentView(table)
  val rows=listOf("new","forced","attention","unknown","read").map{Conversation(it,it,"Signal","human",false,"")}
  val counts=mapOf("new" to 3,"forced" to -1,"attention" to -2,"unknown" to UNREAD_UNKNOWN,"read" to 0)
  table.update(rows,"",{counts.getValue(it.id)},emptyMap(),rows.map{it.id}.toSet());shadowOf(Looper.getMainLooper()).idle()
  val list=all(table).filterIsInstance<ListView>().single()
  fun filter(name:String){all(table).first{it.tag=="chat.table.filter.$name"}.performClick();shadowOf(Looper.getMainLooper()).idle()}
  filter("unread");assertEquals(2,list.count)
  assertTrue(all(table).none{it.tag=="chat.table.filter.attention"})
  filter("read");assertEquals(1,list.count)
  val search=all(table).first{it.tag=="chat.table.search"} as EditText;search.setText("missing")
  table.beginSearch(ConversationFilter.UNREAD);shadowOf(Looper.getMainLooper()).idle();assertEquals("",search.text.toString());assertEquals(2,list.count)
  all(table).first{it.tag=="chat.table.nextUnread"}.performClick();assertEquals(1,next)
  Ui.setLanguage(activity,"nl");assertTrue((all(table).first{it.tag=="chat.table.filter.unread"} as TextView).text.toString().startsWith("Ongelezen"))
  activity.finish()
 }

 @Test fun returnToListKeepsQuerySourceReadFilterAndKeyboardPosition(){
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en")
  var opened="";val table=ConversationTable(activity){opened=it};activity.setContentView(table)
  val rows=listOf(Conversation("a","Alpha","Signal","human",false,""),Conversation("b","Beta","Mail","human",false,""))
  table.update(rows,"",{1},emptyMap(),setOf("a","b"));table.beginSearch(ConversationFilter.UNREAD);shadowOf(Looper.getMainLooper()).idle()
  val search=all(table).first{it.tag=="chat.table.search"} as EditText
  val source=all(table).first{it.tag=="chat.table.source"} as Spinner
  source.setSelection(2);search.setText("Alpha");search.setSelection(2);shadowOf(Looper.getMainLooper()).idle()
  val list=all(table).filterIsInstance<ListView>().single();list.performItemClick(null,0,list.getItemIdAtPosition(0));assertEquals("a",opened)
  table.restoreNavigation();shadowOf(Looper.getMainLooper()).idle()
  assertEquals("Alpha",search.text.toString());assertEquals(2,source.selectedItemPosition);assertEquals(2,search.selectionStart);assertEquals(1,list.count);assertTrue(search.hasFocus())
  table.update(rows,"a",{0},emptyMap(),setOf("a","b"));shadowOf(Looper.getMainLooper()).idle();assertEquals(0,list.count)
  activity.finish()
 }

}
