package nl.tader.chat

import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.ListView
import android.widget.Spinner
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
  val read=all(table).first{it.tag=="chat.table.read"} as Spinner;val source=all(table).first{it.tag=="chat.table.source"} as Spinner
  fun names()=(0 until list.count).map{list.adapter.getItem(it).toString()}
  shadowOf(Looper.getMainLooper()).idle();assertTrue(names()[0].contains("Beta"))
  sort.setSelection(1);shadowOf(Looper.getMainLooper()).idle();assertTrue(names()[0].contains("Alpha"))
  read.setSelection(2);shadowOf(Looper.getMainLooper()).idle();assertEquals(1,list.count);assertTrue(names()[0].contains("Beta"))
  read.setSelection(1);shadowOf(Looper.getMainLooper()).idle();assertEquals(1,list.count);assertTrue(names()[0].contains("Alpha"))
  read.setSelection(0);source.setSelection(2);shadowOf(Looper.getMainLooper()).idle();assertEquals(2,list.count)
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
  assertEquals(View.GONE,row.getChildAt(2).visibility)
  val sort=all(table).first{it.tag=="chat.table.sort"};assertEquals(View.VISIBLE,(sort.parent as View).visibility)
  activity.finish()
 }

}
