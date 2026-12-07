package nl.tader.chat

import android.content.Context
import android.app.AlertDialog
import nl.tader.toolkit.EpocDialogBuilder
import nl.tader.toolkit.*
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
internal class ConversationTable(context:Context,includeAttention:Boolean=false, private val nextUnread:()->Unit={},private val open:(String)->Unit):LinearLayout(context){
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private val sessionMode=includeAttention
 private fun label(en:String,nl:String)=UiStyle.label(if(sessionMode)en.replace("conversations","sessions").replace("Conversation","Session").replace("Conversations","Sessions")else en,if(sessionMode)nl.replace("gesprekken","sessies").replace("Gesprekken","Sessies").replace("Gesprek","Sessie")else nl)
 private data class Row(val conversation:Conversation,val unread:Int?,val recent:Long,val state:ConversationReadState)
 private var rows=emptyList<Row>()
 private var shown=emptyList<Row>()
 private var candidates=emptyList<Row>()
 private var selectedId=""
 private data class ReturnPosition(val first:Int,val top:Int,val id:String,val searchFocused:Boolean,val cursor:Int)
 private var returnPosition:ReturnPosition?=null
 private var compact=false
 private var compactTyping=false
 private var condensedRows=false
 private val sourceIds=mutableListOf("")
 private fun integration(c:Conversation)=c.source.substringBefore(" · ").trim()
 private var filtersDialog:AlertDialog?=null
 private var detaching=false
 private val filterOptions=Button(context).apply{tag="chat.table.options";isAllCaps=false;textSize=11f;minWidth=0;minimumWidth=0;setPadding(0,0,0,0);setOnClickListener{showFilters()};visibility=GONE}
 private val controls=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL}
 private val search=EditText(context).apply{imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;setSingleLine(true);textSize=13f;hint=label("Search conversations","Zoek gesprekken");contentDescription=hint;tag="chat.table.search";setPadding(dp(8),0,dp(8),0);UiStyle.bindText(this)}
 private val source=Spinner(context).apply{tag="chat.table.source";contentDescription=label("Filter by integration","Filter op integratie")}
 private var readFilter=ConversationFilter.ALL
 private val selection=ConversationSelection()
 private val filters=ConversationFilterBar(context,includeAttention=includeAttention){setReadFilter(it)}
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
 private val adapter=object:BaseAdapter(){
  override fun getCount()=shown.size
  override fun getItem(position:Int)=shown[position]
  override fun getItemId(position:Int)=shown[position].conversation.id.hashCode().toLong()
  override fun getView(position:Int,convertView:View?,parent:ViewGroup):View{
   val row=shown[position];val c=row.conversation
   return (convertView as? ConversationRowView?:ConversationRowView(context)).apply{
    bind(c,row.state,c.id==selectedId,(list.hasFocus()||search.hasFocus())&&c.id==selection.id,if(compact)null else if(row.recent>0)DateFormat.getDateInstance(DateFormat.SHORT,Ui.locale()).format(Date(row.recent))else "—",condensed=condensedRows)
   }
  }
 }
 init{
  orientation=VERTICAL
  fun options(spinner:Spinner,values:List<String>){spinner.adapter=spinnerAdapter(values)}
  options(source,listOf(label("All integrations","Alle integraties")))
  options(sort,listOf(label("Recent","Recent"),label("Name","Naam")))
  val find=LinearLayout(context).apply{tag="chat.table.find"}
  find.addView(search,LayoutParams(0,dp(48),1f))
  val next=Button(context).apply{tag="chat.table.nextUnread";isAllCaps=false;textSize=11f;minWidth=0;minimumWidth=0;setPadding(dp(4),0,dp(4),0);setOnClickListener{nextUnread()}}
  find.addView(next,LayoutParams(dp(104),dp(48)));find.addView(filterOptions,LayoutParams(dp(72),dp(48)));addView(find,LayoutParams(-1,dp(48)))
  Ui.watch(filterOptions,"chat-filter-options"){filterOptions.text=label("Filters","Filters")};UiStyle.watch(filterOptions,"chat-filter-options-theme"){filterOptions.setTextColor(UiStyle.current().ink);filterOptions.backgroundTintList=android.content.res.ColorStateList.valueOf(UiStyle.current().surface)}
  Ui.watch(next,"chat-next-unread"){next.text=label("Next unread","Volgend ongelezen");next.contentDescription=label("Next unread conversation, Ctrl+Shift+U","Volgend ongelezen gesprek, Ctrl+Shift+U")}
  UiStyle.watch(next,"chat-next-unread-theme"){next.setTextColor(UiStyle.current().ink);next.backgroundTintList=android.content.res.ColorStateList.valueOf(UiStyle.current().surface)}
  addView(filters,LayoutParams(-1,-2))
  controls.addView(source,LayoutParams(0,dp(48),1.2f));controls.addView(sort,LayoutParams(0,dp(48),1f));addView(controls,LayoutParams(-1,dp(48)))
  heading.addView(cell(label("Conversation","Gesprek"),1f));heading.addView(cell(label("Latest","Laatste"),0f).apply{gravity=Gravity.CENTER_VERTICAL or Gravity.END});addView(heading,LayoutParams(-1,dp(26)))
  list.adapter=adapter;addView(list,LayoutParams(-1,0,1f));addView(empty,LayoutParams(-1,-2));addView(count,LayoutParams(-1,-2))
  val change=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){filter()}}
  source.onItemSelectedListener=change;sort.onItemSelectedListener=change
  search.addTextChangedListener(object:android.text.TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){filter()};override fun afterTextChanged(s:android.text.Editable?) {}})
  search.setOnEditorActionListener{_,action,_->if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){openHighlighted();true}else false}
  search.setOnKeyListener{_,key,event->conversationSearchKey(key,event,{delta->selection.move(shown.map{it.conversation.id},delta);highlightSelection()},::openHighlighted)}
  list.setOnKeyListener{_,key,event->if(key==android.view.KeyEvent.KEYCODE_ENTER)conversationSearchKey(key,event,{},::openHighlighted)else false}
  list.onItemClickListener=AdapterView.OnItemClickListener{_,_,position,_->shown.getOrNull(position)?.let{selection.select(it.conversation.id);openRemembered(selection.id)}}
  list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){adapter.notifyDataSetChanged()};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){selection.select(shown.getOrNull(position)?.conversation?.id.orEmpty());adapter.notifyDataSetChanged()}}
  search.setOnFocusChangeListener{_,_->adapter.notifyDataSetChanged()}
  list.setOnFocusChangeListener{_,_->adapter.notifyDataSetChanged()}
  UiStyle.watch(this,"conversation-table-theme"){val t=UiStyle.current();setBackgroundColor(t.paper);heading.setBackgroundColor(t.surface);for(i in 0 until heading.childCount)(heading.getChildAt(i) as TextView).setTextColor(t.muted);count.setTextColor(t.muted);empty.setTextColor(t.muted);list.cacheColorHint=t.paper;list.selector=android.graphics.drawable.ColorDrawable(Color.TRANSPARENT);listOf(source,sort).forEach{it.backgroundTintList=android.content.res.ColorStateList.valueOf(t.muted);(it.adapter as? BaseAdapter)?.notifyDataSetChanged()};updateFilterButtons();adapter.notifyDataSetChanged()}
  observeConversationLayout{
   if(height>0&&(context as?android.app.Activity)?.isFinishing!=true&&(context as?android.app.Activity)?.isDestroyed!=true){val frame=android.graphics.Rect();getWindowVisibleDisplayFrame(frame);val ime=if(android.os.Build.VERSION.SDK_INT>=30)rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime())==true else conversationLegacyImeVisible(resources.displayMetrics.heightPixels,frame.height(),resources.displayMetrics.density)
    val typing=ime&&height<dp(320)
    if(typing!=compactTyping){compactTyping=typing;filters.visibility=if(typing)GONE else VISIBLE;count.visibility=if(typing)GONE else VISIBLE;next.visibility=if(typing)GONE else VISIBLE;filterOptions.visibility=if(!typing&&compact)VISIBLE else GONE;heading.visibility=if(typing||height<dp(360))GONE else VISIBLE;if(controls.parent===this)controls.visibility=if(typing||compact)GONE else VISIBLE
     val size=if(typing)maxOf(dp(32),(13*resources.displayMetrics.scaledDensity*1.25f).toInt())else dp(48);find.layoutParams.height=size;search.layoutParams.height=size;search.minimumHeight=size;search.minHeight=size;search.includeFontPadding=!typing;search.setPadding(dp(4),0,dp(4),0)
    }
    val condensed=typing&&height<dp(150);if(condensedRows!=condensed){condensedRows=condensed;adapter.notifyDataSetChanged()}
   }
  }
  Ui.watch(this,"conversation-table-locale"){
   val oldSource=source.selectedItemPosition.coerceAtLeast(0);val oldSort=sort.selectedItemPosition.coerceAtLeast(0)
   search.hint=label("Search conversations","Zoek gesprekken");search.contentDescription=search.hint
   source.contentDescription=label("Filter by integration","Filter op integratie");sort.contentDescription=label("Sort conversations","Gesprekken sorteren");list.contentDescription=label("Conversations","Gesprekken")
   (heading.getChildAt(0) as TextView).text=label("Conversation","Gesprek");(heading.getChildAt(1) as TextView).text=label("Latest","Laatste")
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
  val provider=sourceIds.getOrNull(source.selectedItemPosition).orEmpty();val byName=sort.selectedItemPosition==1
  val query=search.text.toString().trim().lowercase(Locale.ROOT)
  candidates=rows.filter{conversationMatches(it.conversation,query)}.filter{provider.isEmpty()||integration(it.conversation)==provider}
  shown=candidates.filter{readFilter.includes(it.state)}.sortedWith(if(byName)compareBy<Row>{it.conversation.title.lowercase(Locale.ROOT)}.thenBy{it.conversation.id}else compareByDescending<Row>{it.recent}.thenBy{it.conversation.title.lowercase(Locale.ROOT)}).toList()
  adapter.notifyDataSetChanged();empty.visibility=if(shown.isEmpty())VISIBLE else GONE;empty.text=if(rows.isEmpty())label("No conversations yet.","Nog geen gesprekken.")else label("No conversations match these filters.","Geen gesprekken met deze filters.")
  val unknown=candidates.count{it.state.unread==null}
  count.text=label("${shown.size} conversations · $unknown unknown","${shown.size} gesprekken · $unknown onbekend")
  selection.reconcile(shown.map{it.conversation.id});highlightSelection();updateFilterButtons()
 }
 private fun highlightSelection(){
  val index=shown.indexOfFirst{it.conversation.id==selection.id};list.clearChoices()
  if(index>=0){list.setItemChecked(index,true);list.setSelection(index)}
  adapter.notifyDataSetChanged()
 }
 private fun openRemembered(id:String){returnPosition=ReturnPosition(list.firstVisiblePosition,list.getChildAt(0)?.top?:0,id,search.hasFocus(),search.selectionStart);open(id)}
 private fun openHighlighted(){shown.firstOrNull{it.conversation.id==selection.id}?.let{openRemembered(it.conversation.id)}}
 private fun updateFilterButtons(){filters.update(readFilter,candidates.map{it.state})}
 private fun showFilters(){
  if(filtersDialog?.isShowing==true)return
  (controls.parent as? ViewGroup)?.removeView(controls);controls.visibility=VISIBLE
  val dialog=EpocDialogBuilder(context).titleUi("Filters").setView(controls).negativeUi("Sluiten",null).createUi();filtersDialog=dialog
  dialog.setOnDismissListener{restoreFilters(dialog)};dialog.showUi()
 }
 private fun restoreFilters(dialog:AlertDialog){
  if(filtersDialog!==dialog)return
  (controls.parent as?ViewGroup)?.removeView(controls);addView(controls,2,LayoutParams(-1,dp(48)));controls.visibility=if(compact||compactTyping)GONE else VISIBLE;filtersDialog=null
  if(!detaching&&isShown)search.requestFocus()
 }
 override fun onAttachedToWindow(){super.onAttachedToWindow();detaching=false}
 override fun onDetachedFromWindow(){detaching=true;filtersDialog?.let{it.dismiss();restoreFilters(it)};super.onDetachedFromWindow()}
 fun setReadFilter(mode:ConversationFilter){readFilter=mode;filter()}
 fun beginSearch(mode:ConversationFilter=ConversationFilter.ALL){
  returnPosition=null;search.setText("");source.setSelection(0);setReadFilter(mode);search.requestFocus();search.selectAll()
 }
 /** Return from detail without changing the user’s query, source or acknowledgement state. */
 fun restoreNavigation(){val saved=returnPosition;if(saved==null){focusList();return};selection.select(saved.id);adapter.notifyDataSetChanged();post{list.setSelectionFromTop(saved.first,saved.top);if(saved.searchFocused){search.requestFocus();search.setSelection(saved.cursor.coerceIn(0,search.length()))}else list.requestFocus()}}
 fun focusList(){if(returnPosition!=null)restoreNavigation()else list.requestFocus()}
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
  super.onSizeChanged(w,h,oldw,oldh)
  val next=w<dp(400)||h<dp(360)
  heading.visibility=if(compactTyping||h<dp(360))GONE else VISIBLE
  filterOptions.visibility=if(next&&!compactTyping)VISIBLE else GONE;if(controls.parent===this)controls.visibility=if(next||compactTyping)GONE else VISIBLE
  if(next!=compact){compact=next;heading.getChildAt(1).visibility=if(compact)GONE else VISIBLE;adapter.notifyDataSetChanged()}
  (heading.getChildAt(0).layoutParams as LayoutParams).apply{width=0;weight=1f}
  heading.getChildAt(1).layoutParams=(heading.getChildAt(1).layoutParams as LayoutParams).apply{width=dp(96);weight=0f}

 }
}
