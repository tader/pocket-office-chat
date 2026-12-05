package nl.tader.chat

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.Canvas
import android.graphics.Paint
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.*
import nl.tader.toolkit.UiStyle
import nl.tader.toolkit.Ui
import java.text.DateFormat
import java.util.Date
import java.util.Locale

/** Recycled rows and an in-memory snapshot keep filtering off the database and network. */
internal class ConversationTable(context:Context, private val open:(String)->Unit):LinearLayout(context){
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private fun label(en:String,nl:String)=UiStyle.label(en,nl)
 private data class Row(val conversation:Conversation,val unread:Int?,val recent:Long)
 private var rows=emptyList<Row>()
 private var shown=emptyList<Row>()
 private var selectedId=""
 private var compact=false
 private val sourceIds=mutableListOf("")
 private fun integration(c:Conversation)=c.source.substringBefore(" · ").trim()
 private val controls=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
 private val moreControls=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;visibility=GONE}
 private val search=EditText(context).apply{setSingleLine(true);textSize=13f;hint=label("Search conversations","Zoek gesprekken");contentDescription=hint;tag="chat.table.search";setPadding(dp(8),0,dp(8),0);UiStyle.bindText(this)}
 private val source=Spinner(context).apply{tag="chat.table.source";contentDescription=label("Filter by integration","Filter op integratie")}
 private val read=Spinner(context).apply{tag="chat.table.read";contentDescription=label("Filter by read state","Filter op leesstatus")}
 private val sort=Spinner(context).apply{tag="chat.table.sort";contentDescription=label("Sort conversations","Gesprekken sorteren")}
 private val heading=object:LinearLayout(context){
  private val line=Paint()
  override fun dispatchDraw(canvas:Canvas){super.dispatchDraw(canvas);line.color=UiStyle.current().border;canvas.drawRect(0f,(height-dp(1)).toFloat(),width.toFloat(),height.toFloat(),line)}
 }.apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;setPadding(dp(10),0,dp(10),0)}
 private val list=ListView(context).apply{tag="chat.conversations.table";contentDescription=label("Conversations","Gesprekken");divider=null;dividerHeight=0;choiceMode=ListView.CHOICE_MODE_SINGLE}
 private val empty=TextView(context).apply{gravity=Gravity.CENTER;setPadding(dp(16),dp(12),dp(16),dp(12));textSize=14f}
 private val count=TextView(context).apply{textSize=11f;setPadding(dp(10),dp(4),dp(10),dp(4))}
 private fun spinnerAdapter(values:List<String>)=object:ArrayAdapter<String>(context,android.R.layout.simple_spinner_dropdown_item,values){
  override fun getView(position:Int,convertView:View?,parent:ViewGroup):View=(super.getView(position,convertView,parent) as TextView).apply{setTextColor(UiStyle.current().ink);setBackgroundColor(UiStyle.current().paper);textSize=13f;isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END}
  override fun getDropDownView(position:Int,convertView:View?,parent:ViewGroup):View=(super.getDropDownView(position,convertView,parent) as TextView).apply{setTextColor(UiStyle.current().ink);setBackgroundColor(UiStyle.current().surface);textSize=13f;minimumHeight=dp(40)}
 }
 private fun cell(text:String,weight:Float)=TextView(context).apply{this.text=text;textSize=11f;setTypeface(null,Typeface.NORMAL);ellipsize=android.text.TextUtils.TruncateAt.END;layoutParams=LayoutParams(0,-1,weight);gravity=Gravity.CENTER_VERTICAL;isSingleLine=true}
 private inner class ConversationRow:LinearLayout(context){
  var active=false
  var focusedRow=false
  private val paint=Paint()
  override fun dispatchDraw(canvas:Canvas){
   super.dispatchDraw(canvas)
   val t=UiStyle.current();paint.color=t.border;canvas.drawRect(0f,(height-dp(1)).toFloat(),width.toFloat(),height.toFloat(),paint)
   if(focusedRow){paint.color=t.ink;canvas.drawRect(0f,0f,dp(2).toFloat(),height.toFloat(),paint)}
  }
 }
 private val adapter=object:BaseAdapter(){
  override fun getCount()=shown.size
  override fun getItem(position:Int)=shown[position]
  override fun getItemId(position:Int)=shown[position].conversation.id.hashCode().toLong()
  override fun getView(position:Int,convertView:View?,parent:ViewGroup):View{
   val row=shown[position]; val c=row.conversation
   val panel=(convertView as? ConversationRow)?:ConversationRow().apply{
    orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(32);setPadding(dp(10),0,dp(10),0)
    repeat(3){addView(TextView(context).apply{gravity=Gravity.CENTER_VERTICAL;isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END;textSize=13f},LayoutParams(0,-1,when(it){0->4f;1->2f;else->2f}))}
   }
   val title=panel.getChildAt(0) as TextView;val provider=panel.getChildAt(1) as TextView;val date=panel.getChildAt(2) as TextView
   title.text=if(row.unread==null)"?  ${c.title}" else unreadLabel(c.title,row.unread);title.setTypeface(null,if(row.unread!=null&&row.unread!=0)Typeface.BOLD else Typeface.NORMAL);provider.text=c.source
   date.visibility=if(compact)GONE else VISIBLE;date.text=if(row.recent>0)DateFormat.getDateInstance(DateFormat.SHORT,Ui.locale()).format(Date(row.recent))else "—"
   val t=UiStyle.current();val selected=c.id==selectedId;val focused=list.hasFocus()&&list.selectedItemPosition==position;panel.active=selected||focused;panel.focusedRow=focused;panel.isSelected=selected;title.setTextColor(if(panel.active)t.selectionInk else t.ink);provider.setTextColor(if(panel.active)t.selectionInk else t.muted);date.setTextColor(if(panel.active)t.selectionInk else t.muted)
   panel.setBackgroundColor(if(panel.active)t.selection else t.paper);date.gravity=Gravity.CENTER_VERTICAL or Gravity.END;panel.invalidate()
   panel.contentDescription=if(row.unread==null)"${c.title} · ${c.source}, "+label("read status unknown","leesstatus onbekend") else unreadDescription("${c.title} · ${c.source}",row.unread);return panel
  }
 }
 init{
  orientation=VERTICAL
  fun options(spinner:Spinner,values:List<String>){spinner.adapter=spinnerAdapter(values)}
  options(source,listOf(label("All integrations","Alle integraties")))
  options(read,listOf(label("All","Alles"),label("Unread","Ongelezen"),label("Read","Gelezen")))
  options(sort,listOf(label("Recent","Recent"),label("Name","Naam")))
  addView(search,LayoutParams(-1,dp(38)));controls.addView(source,LayoutParams(0,dp(40),1.2f));controls.addView(read,LayoutParams(0,dp(40),1f));controls.addView(sort,LayoutParams(0,dp(40),1f));addView(controls,LayoutParams(-1,dp(40)));addView(moreControls,LayoutParams(-1,dp(40)))
  heading.addView(cell(label("Conversation","Gesprek"),4f));heading.addView(cell(label("Integration","Integratie"),2f));heading.addView(cell(label("Latest","Laatste"),2f).apply{gravity=Gravity.CENTER_VERTICAL or Gravity.END});addView(heading,LayoutParams(-1,dp(26)))
  list.adapter=adapter;addView(list,LayoutParams(-1,0,1f));addView(empty,LayoutParams(-1,-2));addView(count,LayoutParams(-1,-2))
  val change=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){filter()}}
  read.onItemSelectedListener=change;source.onItemSelectedListener=change;sort.onItemSelectedListener=change
  search.addTextChangedListener(object:android.text.TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){filter()};override fun afterTextChanged(s:android.text.Editable?) {}})
  search.setOnKeyListener{_,key,event->if(event.action==android.view.KeyEvent.ACTION_DOWN&&key==android.view.KeyEvent.KEYCODE_DPAD_DOWN){list.requestFocus();if(shown.isNotEmpty())list.setSelection(0);true}else false}
  list.onItemClickListener=AdapterView.OnItemClickListener{_,_,position,_->shown.getOrNull(position)?.let{selectedId=it.conversation.id;adapter.notifyDataSetChanged();open(selectedId)}}
  list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){adapter.notifyDataSetChanged()};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){adapter.notifyDataSetChanged()}}
  list.setOnFocusChangeListener{_,_->adapter.notifyDataSetChanged()}
  UiStyle.watch(this,"conversation-table-theme"){val t=UiStyle.current();setBackgroundColor(t.paper);heading.setBackgroundColor(t.surface);for(i in 0 until heading.childCount)(heading.getChildAt(i) as TextView).setTextColor(t.muted);count.setTextColor(t.muted);empty.setTextColor(t.muted);list.cacheColorHint=t.paper;list.selector=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT);listOf(source,read,sort).forEach{it.backgroundTintList=android.content.res.ColorStateList.valueOf(t.muted);(it.adapter as? BaseAdapter)?.notifyDataSetChanged()};adapter.notifyDataSetChanged()}
  Ui.watch(this,"conversation-table-locale"){
   val oldSource=source.selectedItemPosition.coerceAtLeast(0);val oldRead=read.selectedItemPosition.coerceAtLeast(0);val oldSort=sort.selectedItemPosition.coerceAtLeast(0)
   search.hint=label("Search conversations","Zoek gesprekken");search.contentDescription=search.hint
   source.contentDescription=label("Filter by integration","Filter op integratie");read.contentDescription=label("Filter by read state","Filter op leesstatus");sort.contentDescription=label("Sort conversations","Gesprekken sorteren");list.contentDescription=label("Conversations","Gesprekken")
   (heading.getChildAt(0) as TextView).text=label("Conversation","Gesprek");(heading.getChildAt(1) as TextView).text=label("Integration","Integratie");(heading.getChildAt(2) as TextView).text=label("Latest","Laatste")
   source.adapter=spinnerAdapter(listOf(label("All integrations","Alle integraties"))+sourceIds.drop(1));source.setSelection(oldSource.coerceAtMost(sourceIds.lastIndex.coerceAtLeast(0)))
   read.adapter=spinnerAdapter(listOf(label("All","Alles"),label("Unread","Ongelezen"),label("Read","Gelezen")));read.setSelection(oldRead.coerceIn(0,2))
   sort.adapter=spinnerAdapter(listOf(label("Recent","Recent"),label("Name","Naam")));sort.setSelection(oldSort.coerceIn(0,1));filter()
  }
 }
 fun update(items:List<Conversation>,selected:String,unread:(Conversation)->Int,recent:Map<String,Long>,known:Set<String>){
  val oldSource=sourceIds.getOrNull(source.selectedItemPosition).orEmpty()
  rows=items.map{val n=unread(it);Row(it,if(n==UNREAD_UNKNOWN)null else if(n!=0||it.id in known)n else null,recent[it.id]?:0)};selectedId=selected
  val groups=items.map(::integration).filter{it.isNotEmpty()}.distinct().sortedBy{it.lowercase(Locale.ROOT)}
  sourceIds.clear();sourceIds.add("");sourceIds.addAll(groups)
  source.adapter=spinnerAdapter(listOf(label("All integrations","Alle integraties"))+groups)
  source.setSelection(sourceIds.indexOf(oldSource).coerceAtLeast(0));filter()
 }
 private fun filter(){
  val provider=sourceIds.getOrNull(source.selectedItemPosition).orEmpty();val readState=read.selectedItemPosition;val byName=sort.selectedItemPosition==1
  val query=search.text.toString().trim().lowercase(Locale.ROOT)
  shown=rows.asSequence().filter{query.isEmpty()||it.conversation.title.lowercase(Locale.ROOT).contains(query)||it.conversation.source.lowercase(Locale.ROOT).contains(query)}.filter{provider.isEmpty()||integration(it.conversation)==provider}.filter{when(readState){1->it.unread!=null&&it.unread!=0;2->it.unread==0;else->true}}.sortedWith(if(byName)compareBy<Row>{it.conversation.title.lowercase(Locale.ROOT)}.thenBy{it.conversation.id}else compareByDescending<Row>{it.recent}.thenBy{it.conversation.title.lowercase(Locale.ROOT)}).toList()
  adapter.notifyDataSetChanged();empty.visibility=if(shown.isEmpty())VISIBLE else GONE;empty.text=if(rows.isEmpty())label("No conversations yet.","Nog geen gesprekken.")else label("No conversations match these filters.","Geen gesprekken met deze filters.")
  count.text=label("${shown.size} conversations · ? read status unknown","${shown.size} gesprekken · ? leesstatus onbekend")
  val index=shown.indexOfFirst{it.conversation.id==selectedId};list.clearChoices();if(index>=0)list.setItemChecked(index,true)
 }
 fun focusList(){list.requestFocus()}
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);val next=w<dp(400);if(next!=compact){compact=next;heading.getChildAt(2).visibility=if(compact)GONE else VISIBLE;(sort.parent as? ViewGroup)?.removeView(sort);if(compact){moreControls.addView(sort,LayoutParams(-1,dp(40)));moreControls.visibility=VISIBLE}else{moreControls.visibility=GONE;controls.addView(sort,LayoutParams(0,dp(40),1f))};adapter.notifyDataSetChanged()};val inner=(w-dp(20)).coerceAtLeast(0);val widths=if(compact)intArrayOf(inner*4/6,inner-inner*4/6,0)else intArrayOf(inner*4/8,inner*2/8,inner-inner*6/8);for(i in widths.indices)heading.getChildAt(i).layoutParams=(heading.getChildAt(i).layoutParams as LayoutParams).apply{width=widths[i];weight=0f}}
}
