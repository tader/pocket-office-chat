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
internal class ConversationTable(context:Context, private val nextUnread:()->Unit={},private val open:(String)->Unit):LinearLayout(context){
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private fun label(en:String,nl:String)=UiStyle.label(en,nl)
 private data class Row(val conversation:Conversation,val unread:Int?,val recent:Long,val state:ConversationReadState)
 private var rows=emptyList<Row>()
 private var shown=emptyList<Row>()
 private var candidates=emptyList<Row>()
 private var selectedId=""
 private var compact=false
 private val sourceIds=mutableListOf("")
 private fun integration(c:Conversation)=c.source.substringBefore(" · ").trim()
 private val controls=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
 private val moreControls=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;visibility=GONE}
 private val search=EditText(context).apply{setSingleLine(true);textSize=13f;hint=label("Search conversations","Zoek gesprekken");contentDescription=hint;tag="chat.table.search";setPadding(dp(8),0,dp(8),0);UiStyle.bindText(this)}
 private val source=Spinner(context).apply{tag="chat.table.source";contentDescription=label("Filter by integration","Filter op integratie")}
 private var readFilter=ConversationFilter.ALL
 private var highlightedId=""
 private val filters=LinearLayout(context).apply{orientation=HORIZONTAL}
 private val filterButtons=ConversationFilter.values().associateWith{mode->
  Button(context).apply{
   tag="chat.table.filter.${mode.name.lowercase(Locale.ROOT)}";isAllCaps=false;textSize=11f;minWidth=0;minimumWidth=0;setPadding(dp(2),0,dp(2),0)
   setOnClickListener{setReadFilter(mode)}
  }
 }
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
  override fun getDropDownView(position:Int,convertView:View?,parent:ViewGroup):View=(super.getDropDownView(position,convertView,parent) as TextView).apply{setTextColor(UiStyle.current().ink);setBackgroundColor(UiStyle.current().surface);textSize=13f;minimumHeight=dp(48)}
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
    orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(48);setPadding(dp(10),0,dp(10),0)
    repeat(3){addView(TextView(context).apply{gravity=Gravity.CENTER_VERTICAL;isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END;textSize=13f},LayoutParams(0,-1,when(it){0->4f;1->2f;else->2f}))}
   }
   val title=panel.getChildAt(0) as TextView;val provider=panel.getChildAt(1) as TextView;val date=panel.getChildAt(2) as TextView
   title.text=if(row.unread==null)"?  ${c.title}" else unreadLabel(c.title,row.unread);title.setTypeface(null,if(row.unread!=null&&row.unread!=0)Typeface.BOLD else Typeface.NORMAL);provider.text=c.source
   date.visibility=if(compact)GONE else VISIBLE;date.text=if(row.recent>0)DateFormat.getDateInstance(DateFormat.SHORT,Ui.locale()).format(Date(row.recent))else "—"
   val t=UiStyle.current();val selected=c.id==selectedId;val focused=(list.hasFocus()||search.hasFocus())&&c.id==highlightedId;panel.active=selected||focused;panel.focusedRow=focused;panel.isSelected=selected;title.setTextColor(if(panel.active)t.selectionInk else t.ink);provider.setTextColor(if(panel.active)t.selectionInk else t.muted);date.setTextColor(if(panel.active)t.selectionInk else t.muted)
   panel.setBackgroundColor(if(panel.active)t.selection else t.paper);date.gravity=Gravity.CENTER_VERTICAL or Gravity.END;panel.invalidate()
   panel.contentDescription=if(row.unread==null)"${c.title} · ${c.source}, "+label("read status unknown","leesstatus onbekend") else unreadDescription("${c.title} · ${c.source}",row.unread);return panel
  }
 }
 init{
  orientation=VERTICAL
  fun options(spinner:Spinner,values:List<String>){spinner.adapter=spinnerAdapter(values)}
  options(source,listOf(label("All integrations","Alle integraties")))
  options(sort,listOf(label("Recent","Recent"),label("Name","Naam")))
  val find=LinearLayout(context)
  find.addView(search,LayoutParams(0,dp(48),1f))
  val next=Button(context).apply{tag="chat.table.nextUnread";isAllCaps=false;textSize=11f;minWidth=0;minimumWidth=0;setPadding(dp(4),0,dp(4),0);setOnClickListener{nextUnread()}}
  find.addView(next,LayoutParams(dp(104),dp(48)));addView(find,LayoutParams(-1,dp(48)))
  Ui.watch(next,"chat-next-unread"){next.text=label("Next unread","Volgend ongelezen");next.contentDescription=label("Next unread conversation, Ctrl+Shift+U","Volgend ongelezen gesprek, Ctrl+Shift+U")}
  UiStyle.watch(next,"chat-next-unread-theme"){next.setTextColor(UiStyle.current().ink);next.backgroundTintList=android.content.res.ColorStateList.valueOf(UiStyle.current().surface)}
  filterButtons.values.forEach{filters.addView(it,LayoutParams(0,dp(48),1f))};addView(filters,LayoutParams(-1,dp(48)))
  controls.addView(source,LayoutParams(0,dp(48),1.2f));controls.addView(sort,LayoutParams(0,dp(48),1f));addView(controls,LayoutParams(-1,dp(48)));addView(moreControls,LayoutParams(-1,dp(48)))
  heading.addView(cell(label("Conversation","Gesprek"),4f));heading.addView(cell(label("Integration","Integratie"),2f));heading.addView(cell(label("Latest","Laatste"),2f).apply{gravity=Gravity.CENTER_VERTICAL or Gravity.END});addView(heading,LayoutParams(-1,dp(26)))
  list.adapter=adapter;addView(list,LayoutParams(-1,0,1f));addView(empty,LayoutParams(-1,-2));addView(count,LayoutParams(-1,-2))
  val change=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){filter()}}
  source.onItemSelectedListener=change;sort.onItemSelectedListener=change
  search.addTextChangedListener(object:android.text.TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){filter()};override fun afterTextChanged(s:android.text.Editable?) {}})
  search.setOnKeyListener{_,key,event->
   val plain=!event.isCtrlPressed&&!event.isAltPressed&&!event.isMetaPressed&&!event.isShiftPressed
   if(plain&&key in listOf(android.view.KeyEvent.KEYCODE_DPAD_DOWN,android.view.KeyEvent.KEYCODE_DPAD_UP,android.view.KeyEvent.KEYCODE_ENTER)){
    if(event.action==android.view.KeyEvent.ACTION_DOWN){
     if(key==android.view.KeyEvent.KEYCODE_ENTER){if(event.repeatCount==0)openHighlighted()}
     else {val at=shown.indexOfFirst{it.conversation.id==highlightedId};highlight((at+(if(key==android.view.KeyEvent.KEYCODE_DPAD_DOWN)1 else -1)).coerceIn(0,(shown.size-1).coerceAtLeast(0)))}
    };true
   }else false
  }
  list.setOnKeyListener{_,key,event->if(key==android.view.KeyEvent.KEYCODE_ENTER&&!event.isCtrlPressed&&!event.isAltPressed&&!event.isMetaPressed&&!event.isShiftPressed){if(event.action==android.view.KeyEvent.ACTION_DOWN&&event.repeatCount==0)openHighlighted();true}else false}
  list.onItemClickListener=AdapterView.OnItemClickListener{_,_,position,_->shown.getOrNull(position)?.let{highlightedId=it.conversation.id;open(highlightedId)}}
  list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){adapter.notifyDataSetChanged()};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){highlightedId=shown.getOrNull(position)?.conversation?.id.orEmpty();adapter.notifyDataSetChanged()}}
  list.setOnFocusChangeListener{_,_->adapter.notifyDataSetChanged()}
  UiStyle.watch(this,"conversation-table-theme"){val t=UiStyle.current();setBackgroundColor(t.paper);heading.setBackgroundColor(t.surface);for(i in 0 until heading.childCount)(heading.getChildAt(i) as TextView).setTextColor(t.muted);count.setTextColor(t.muted);empty.setTextColor(t.muted);list.cacheColorHint=t.paper;list.selector=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT);listOf(source,sort).forEach{it.backgroundTintList=android.content.res.ColorStateList.valueOf(t.muted);(it.adapter as? BaseAdapter)?.notifyDataSetChanged()};updateFilterButtons();adapter.notifyDataSetChanged()}
  Ui.watch(this,"conversation-table-locale"){
   val oldSource=source.selectedItemPosition.coerceAtLeast(0);val oldSort=sort.selectedItemPosition.coerceAtLeast(0)
   search.hint=label("Search conversations","Zoek gesprekken");search.contentDescription=search.hint
   source.contentDescription=label("Filter by integration","Filter op integratie");sort.contentDescription=label("Sort conversations","Gesprekken sorteren");list.contentDescription=label("Conversations","Gesprekken")
   (heading.getChildAt(0) as TextView).text=label("Conversation","Gesprek");(heading.getChildAt(1) as TextView).text=label("Integration","Integratie");(heading.getChildAt(2) as TextView).text=label("Latest","Laatste")
   source.adapter=spinnerAdapter(listOf(label("All integrations","Alle integraties"))+sourceIds.drop(1));source.setSelection(oldSource.coerceAtMost(sourceIds.lastIndex.coerceAtLeast(0)))
   sort.adapter=spinnerAdapter(listOf(label("Recent","Recent"),label("Name","Naam")));sort.setSelection(oldSort.coerceIn(0,1));filter()
  }
 }
 fun update(items:List<Conversation>,selected:String,unread:(Conversation)->Int,recent:Map<String,Long>,known:Set<String>,state:((Conversation)->ConversationReadState)?=null){
  val oldSource=sourceIds.getOrNull(source.selectedItemPosition).orEmpty()
  rows=items.map{val value=state?.invoke(it)?:conversationReadState(unread(it),it.id in known,agent=false).let{s->if(s.badge == -2)s.copy(unread=false,attention=true)else s};Row(it,if(value.badge==UNREAD_UNKNOWN||value.unread==null&&!value.attention)null else value.badge,recent[it.id]?:0,value)};selectedId=selected
  val groups=items.map(::integration).filter{it.isNotEmpty()}.distinct().sortedBy{it.lowercase(Locale.ROOT)}
  sourceIds.clear();sourceIds.add("");sourceIds.addAll(groups)
  source.adapter=spinnerAdapter(listOf(label("All integrations","Alle integraties"))+groups)
  source.setSelection(sourceIds.indexOf(oldSource).coerceAtLeast(0));filter()
 }
 private fun filter(){
  val previous=highlightedId
  val provider=sourceIds.getOrNull(source.selectedItemPosition).orEmpty();val byName=sort.selectedItemPosition==1
  val query=search.text.toString().trim().lowercase(Locale.ROOT)
  candidates=rows.filter{query.isEmpty()||it.conversation.title.lowercase(Locale.ROOT).contains(query)||it.conversation.source.lowercase(Locale.ROOT).contains(query)}.filter{provider.isEmpty()||integration(it.conversation)==provider}
  shown=candidates.filter{readFilter.includes(it.state)}.sortedWith(if(byName)compareBy<Row>{it.conversation.title.lowercase(Locale.ROOT)}.thenBy{it.conversation.id}else compareByDescending<Row>{it.recent}.thenBy{it.conversation.title.lowercase(Locale.ROOT)}).toList()
  adapter.notifyDataSetChanged();empty.visibility=if(shown.isEmpty())VISIBLE else GONE;empty.text=if(rows.isEmpty())label("No conversations yet.","Nog geen gesprekken.")else label("No conversations match these filters.","Geen gesprekken met deze filters.")
  val unknown=candidates.count{it.state.unread==null}
  count.text=label("${shown.size} conversations · $unknown unknown","${shown.size} gesprekken · $unknown onbekend")
  val index=shown.indexOfFirst{it.conversation.id==previous}.takeIf{it>=0}?:0
  highlight(index);updateFilterButtons()
 }
 private fun highlight(index:Int){
  highlightedId=shown.getOrNull(index)?.conversation?.id.orEmpty();list.clearChoices()
  if(highlightedId.isNotEmpty()){list.setItemChecked(index,true);list.setSelection(index)}
  adapter.notifyDataSetChanged()
 }
 private fun openHighlighted(){shown.firstOrNull{it.conversation.id==highlightedId}?.let{open(it.conversation.id)}}
 private fun updateFilterButtons(){filterButtons.forEach{(mode,button)->
  val name=when(mode){ConversationFilter.ALL->label("All","Alles");ConversationFilter.UNREAD->label("Unread","Ongelezen");ConversationFilter.ATTENTION->label("Attention","Aandacht");ConversationFilter.READ->label("Read","Gelezen")}
  val total=candidates.count{mode.includes(it.state)}
  button.text="$name\n$total";button.contentDescription=(if(mode==ConversationFilter.ATTENTION)label("Needs attention","Vraagt aandacht")else name)+", $total "+label("conversations","gesprekken")
  button.isSelected=readFilter==mode;button.isActivated=readFilter==mode
  val theme=UiStyle.current();button.setTextColor(if(readFilter==mode)theme.selectionInk else theme.ink)
  button.backgroundTintList=android.content.res.ColorStateList.valueOf(if(readFilter==mode)theme.selection else theme.surface)
 }}
 fun setReadFilter(mode:ConversationFilter){readFilter=mode;filter()}
 fun beginSearch(mode:ConversationFilter=ConversationFilter.ALL){
  search.setText("");source.setSelection(0);setReadFilter(mode);search.requestFocus();search.selectAll()
 }
 fun focusList(){list.requestFocus()}
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);val next=w<dp(400);if(next!=compact){compact=next;heading.getChildAt(2).visibility=if(compact)GONE else VISIBLE;(sort.parent as? ViewGroup)?.removeView(sort);if(compact){moreControls.addView(sort,LayoutParams(-1,dp(48)));moreControls.visibility=VISIBLE}else{moreControls.visibility=GONE;controls.addView(sort,LayoutParams(0,dp(48),1f))};adapter.notifyDataSetChanged()};val inner=(w-dp(20)).coerceAtLeast(0);val widths=if(compact)intArrayOf(inner*4/6,inner-inner*4/6,0)else intArrayOf(inner*4/8,inner*2/8,inner-inner*6/8);for(i in widths.indices)heading.getChildAt(i).layoutParams=(heading.getChildAt(i).layoutParams as LayoutParams).apply{width=widths[i];weight=0f}}
}
