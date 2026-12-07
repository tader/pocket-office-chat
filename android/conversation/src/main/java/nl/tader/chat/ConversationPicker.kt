package nl.tader.chat

import android.app.Dialog
import android.content.Context
import android.text.*
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import java.util.Locale

internal const val UNREAD_UNKNOWN=Int.MIN_VALUE
internal fun unreadLabel(title:String,count:Int):String = when {
 count == UNREAD_UNKNOWN -> "… $title"
 count == 0 -> title
 count == -2 -> "! $title"
 count < 0 -> "● $title"
 else -> "● $count  $title"
}
internal fun unreadDescription(title:String,count:Int):String = when {
 count == UNREAD_UNKNOWN -> title + ", " + UiStyle.label("read status unknown", "leesstatus onbekend")
 count == 0 -> title
 count == -2 -> title + ", " + UiStyle.label("agent needs attention", "agent vraagt aandacht")
 count < 0 -> title + ", " + UiStyle.label("unread", "ongelezen")
 else -> title + ", " + count + " " + UiStyle.label("unread messages", "ongelezen berichten")
}

/** One indexed local snapshot; keystrokes never query SQLite or the network. */
internal class ConversationIndex(rows:List<Conversation>){
 private val entries=rows.map{it to "${it.title} · ${it.source}".lowercase(Locale.ROOT)}
 fun search(text:String):List<Conversation>{val query=text.lowercase(Locale.ROOT);return entries.filter{query.isEmpty()||it.second.contains(query)}.map{it.first}}
}
internal class ConversationPicker(context:Context,rows:List<Conversation>,open:(String)->Unit,onClosed:()->Unit,private val refresh:()->Unit={},private val unread:(String)->Int={0},private val state:((String)->ConversationReadState)?=null,private val active:()->String={""}){
 private var directory=rows
 private var choices=rows
 private var sourceFilter:String?=null
 private var readStates=emptyMap<String,ConversationReadState>()
 private var readFilter=ConversationFilter.ALL
 private var condensedRows=false
 private val selection=ConversationSelection()
 private fun readState(id:String)=state?.invoke(id)?:unread(id).let{n->ConversationReadState(n,if(n==UNREAD_UNKNOWN)null else n>0||n == -1,n == -2)}
 fun directoryStatus(text:String){/* Exposed by Chat's local Status provider. */}
 private val field=EditText(context).apply{imeOptions=android.view.inputmethod.EditorInfo.IME_ACTION_DONE or android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI;UiStyle.bindText(this);hintUi("Naam, bron of profiel…");descriptionUi("Zoek gesprekken");setSingleLine(true);minimumHeight=(48*resources.displayMetrics.density).toInt()}
 private val list=ListView(context).apply{descriptionUi("Gespreksresultaten");choiceMode=ListView.CHOICE_MODE_SINGLE}
 private val filters=ConversationFilterBar(context){readFilter=it;filter()}
 private val adapter=object:BaseAdapter(){
  override fun getCount()=choices.size
  override fun getItem(position:Int)=choices[position]
  override fun getItemId(position:Int)=position.toLong()
  override fun getView(position:Int,convert:View?,parent:ViewGroup):View=(convert as? ConversationRowView?:ConversationRowView(context)).apply{
   val c=choices[position];bind(c,readStates[c.id]?:ConversationReadState(UNREAD_UNKNOWN,null),c.id==active(),c.id==selection.id,condensed=condensedRows)
  }
 }
 private val caption=TextView(context).apply{textSize=13f;isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END;setPadding((8*resources.displayMetrics.density).toInt(),0,0,0);UiStyle.bindText(this)}
 private val refreshButton=Button(context).apply{tag="chat.picker.refresh";isAllCaps=false;textSize=11f;minWidth=0;minimumWidth=0;text="↻";textSize=18f;includeFontPadding=false;setPadding(0,0,0,0);setOnClickListener{refresh()}}
 private val closeButton=Button(context).apply{tag="chat.picker.close";isAllCaps=false;textSize=11f;minWidth=0;minimumWidth=0;text="×";textSize=18f;includeFontPadding=false;setPadding(0,0,0,0)}
 private val openButton=FrameLayout(context).apply{tag="chat.picker.open";isFocusable=true;isClickable=true;accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className=Button::class.java.name}};contentDescription=UiStyle.label("Open conversation, Enter or Ctrl+Enter","Gesprek openen, Enter of Ctrl+Enter");addView(TextView(context).apply{importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO;text="↵";textSize=16f;gravity=android.view.Gravity.CENTER;UiStyle.bindText(this)},FrameLayout.LayoutParams(-1,-1))}
 private val heading=LinearLayout(context).apply{gravity=android.view.Gravity.CENTER_VERTICAL;val d=resources.displayMetrics.density;addView(caption,LinearLayout.LayoutParams(0,-1,1f));addView(refreshButton,LinearLayout.LayoutParams((72*d).toInt(),-1));addView(closeButton,LinearLayout.LayoutParams((64*d).toInt(),-1));addView(openButton,LinearLayout.LayoutParams((48*d).toInt(),-1))}
 private val empty=TextView(context).apply{gravity=Gravity.CENTER;textSize=13f;setPadding((8*resources.displayMetrics.density).toInt(),0,(8*resources.displayMetrics.density).toInt(),0);accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE;Ui.watch(this,"picker-empty-label"){text=UiStyle.label("No conversations found","Geen gesprekken gevonden")};UiStyle.bindText(this)}
 private val panel=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;val d=resources.displayMetrics.density;addView(heading,LinearLayout.LayoutParams(-1,(48*d).toInt()));addView(field,LinearLayout.LayoutParams(-1,-2));addView(filters,LinearLayout.LayoutParams(-1,-2));addView(list,LinearLayout.LayoutParams(-1,0,1f));addView(empty,LinearLayout.LayoutParams(-1,0,1f));UiStyle.bindSurface(this)}
 val dialog:Dialog=Dialog(context).apply{requestWindowFeature(Window.FEATURE_NO_TITLE);setContentView(panel,ViewGroup.LayoutParams(-1,-1));window?.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(UiStyle.current().paper));window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);window?.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);window?.setDimAmount(.35f);PopupRegistry.install(this)}
 private val accept={choices.firstOrNull{it.id==selection.id}?.let{dialog.dismiss();open(it.id)};Unit}
 init{
  UiStyle.watch(list,"picker-theme"){list.setBackgroundColor(UiStyle.current().paper);list.selector=android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT);adapter.notifyDataSetChanged()}
  list.adapter=adapter;list.emptyView=empty
  field.addTextChangedListener(object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun afterTextChanged(s:Editable?){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){filter()}})
  list.onItemClickListener=AdapterView.OnItemClickListener{_,_,n,_->selection.select(choices[n].id);accept()}
  list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(p:AdapterView<*>?){};override fun onItemSelected(p:AdapterView<*>?,v:View?,n:Int,id:Long){choices.getOrNull(n)?.let{if(selection.id!=it.id){selection.select(it.id);adapter.notifyDataSetChanged()}}}}
  dialog.setOnKeyListener{_,key,event->
   when{
    key==KeyEvent.KEYCODE_ESCAPE->{if(event.action==KeyEvent.ACTION_DOWN)dialog.cancel();true}
    dialog.currentFocus===field->conversationSearchKey(key,event,{delta->selection.move(choices.map{it.id},delta);highlight()},accept)
    dialog.currentFocus===list&&key==KeyEvent.KEYCODE_ENTER->conversationSearchKey(key,event,{},accept)
    else->false
   }
  }
  openButton.setOnClickListener{accept()};closeButton.setOnClickListener{dialog.dismiss()};PopupRegistry.primary(dialog,openButton)
  field.setOnEditorActionListener{_,action,_->if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){accept();true}else false}
  Ui.watch(refreshButton,"picker-refresh-label"){refreshButton.contentDescription=Ui.text("Lijst bijwerken")};Ui.watch(closeButton,"picker-close-label"){closeButton.contentDescription=Ui.text("Sluiten")+" (Esc)"}
  Ui.watch(openButton,"picker-open-label"){openButton.contentDescription=UiStyle.label("Open conversation, Enter or Ctrl+Enter","Gesprek openen, Enter of Ctrl+Enter")}
  listOf(refreshButton,closeButton).forEach{button->UiStyle.watch(button,"picker-header-theme"){button.setTextColor(UiStyle.current().ink);button.backgroundTintList=android.content.res.ColorStateList.valueOf(UiStyle.current().surface)}}
  UiStyle.watch(openButton,"picker-open-theme"){
   fun shape(focus:Boolean)=android.graphics.drawable.GradientDrawable().apply{setColor(if(focus)UiStyle.current().selection else UiStyle.current().surface);if(focus)setStroke((2*panel.resources.displayMetrics.density).toInt(),UiStyle.current().accent)}
   openButton.background=android.graphics.drawable.StateListDrawable().apply{addState(intArrayOf(android.R.attr.state_focused),shape(true));addState(intArrayOf(android.R.attr.state_pressed),shape(true));addState(intArrayOf(),shape(false))}
  }
  panel.observeConversationLayout{
   if(dialog.isShowing&&panel.height>0&&(field.context as?android.app.Activity)?.isFinishing!=true){val frame=android.graphics.Rect();panel.getWindowVisibleDisplayFrame(frame)
    val ime=if(android.os.Build.VERSION.SDK_INT>=30)panel.rootWindowInsets?.isVisible(WindowInsets.Type.ime())==true else conversationLegacyImeVisible(panel.resources.displayMetrics.heightPixels,frame.height(),panel.resources.displayMetrics.density)
    val compact=ime&&panel.height<320*panel.resources.displayMetrics.density
    val show=if(compact)View.GONE else View.VISIBLE
    if(heading.visibility!=show){heading.visibility=show;filters.visibility=show;val height=if(compact)maxOf((32*panel.resources.displayMetrics.density).toInt(),(13*panel.resources.displayMetrics.scaledDensity*1.25f).toInt())else(48*panel.resources.displayMetrics.density).toInt();field.minimumHeight=height;field.minHeight=height;field.includeFontPadding=!compact;field.setPadding((4*panel.resources.displayMetrics.density).toInt(),0,(4*panel.resources.displayMetrics.density).toInt(),0);field.layoutParams.height=height}
    val condensed=compact&&panel.height<150*panel.resources.displayMetrics.density;if(condensedRows!=condensed){condensedRows=condensed;adapter.notifyDataSetChanged()}
   }
  }
  dialog.setOnDismissListener{onClosed()}
 }
 private fun highlight(){val at=choices.indexOfFirst{it.id==selection.id};list.clearChoices();if(at>=0){list.setItemChecked(at,true);list.setSelection(at)};adapter.notifyDataSetChanged();openButton.isEnabled=at>=0;openButton.alpha=if(at>=0)1f else .4f}
 private fun filter(){val scoped=directory.filter{conversationMatches(it,field.text.toString(),sourceFilter)};readStates=scoped.associate{it.id to readState(it.id)};choices=scoped.filter{readFilter.includes(readStates.getValue(it.id))};selection.reconcile(choices.map{it.id});filters.update(readFilter,readStates.values.toList());highlight()}
 fun refreshUnread(){if(dialog.isShowing)filter()}
 fun update(rows:List<Conversation>){directory=rows;if(dialog.isShowing)filter()}
 fun show(sourceId:String?=null,label:String=""){
  sourceFilter=sourceId;readFilter=ConversationFilter.ALL;caption.text=label.ifEmpty{Ui.text("Gesprekken")};caption.contentDescription=caption.text;dialog.setTitle(caption.text)
  field.setText("");filter();dialog.show();val d=field.resources.displayMetrics.density
  dialog.window?.setLayout(minOf((560*d).toInt(),field.resources.displayMetrics.widthPixels),ViewGroup.LayoutParams.MATCH_PARENT)
  highlight();field.requestFocus()
 }

}
