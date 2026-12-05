package nl.tader.chat

import android.app.AlertDialog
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
internal class ConversationPicker(context:Context,rows:List<Conversation>,open:(String)->Unit,onClosed:()->Unit,private val refresh:()->Unit={},private val unread:(String)->Int={0}){
 private var directory=rows
 private var index=ConversationIndex(rows)
 private var choices=rows
 private var sourceFilter:String?=null
 private var selected=0
 fun directoryStatus(text:String){/* Directory progress is exposed by Chat's local Status provider. */}
 private val field=EditText(context).apply{UiStyle.bindText(this);hintUi("Naam, bron of profiel…");descriptionUi("Zoek gesprekken");setSingleLine(true)}
 private val list=ListView(context).apply{descriptionUi("Gespreksresultaten");choiceMode=ListView.CHOICE_MODE_SINGLE}
 private val adapter=object:BaseAdapter(){
  override fun getCount()=choices.size
  override fun getItem(position:Int)=choices[position]
  override fun getItemId(position:Int)=position.toLong()
  override fun getView(position:Int,convert:View?,parent:ViewGroup):View{
   val view=convert as? TextView?:LayoutInflater.from(context).inflate(android.R.layout.simple_list_item_activated_1,parent,false) as TextView
   UiStyle.watch(view,"picker-row-theme"){view.setTextColor(UiStyle.current().ink)};val c=choices[position];val count=unread(c.id);val title="${c.title} · ${c.source}";view.text=unreadLabel(title,count);view.contentDescription=unreadDescription(title,count);view.setTypeface(null,if(count!=0)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL);return view
  }
 }
 private val panel=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;addView(field);addView(list,LinearLayout.LayoutParams(-1,(250*context.resources.displayMetrics.density).toInt()));addView(TextView(context).apply{textUi("↑/↓ kiezen · Enter openen");textSize=11f})}
 val dialog:AlertDialog=EpocDialogBuilder(context).titleUi("Gesprekken").setView(panel).positiveUi("Openen",null).negativeUi("Sluiten",null).neutralUi("Lijst bijwerken",null).createUi()
 private val accept={choices.getOrNull(selected)?.let{dialog.dismiss();open(it.id)};Unit}
 init{
  UiStyle.watch(list,"picker-theme"){list.setBackgroundColor(UiStyle.current().paper);list.selector=android.graphics.drawable.ColorDrawable(UiStyle.current().selection)}
  list.adapter=adapter
  field.addTextChangedListener(object:TextWatcher{
   override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){}
   override fun afterTextChanged(s:Editable?){}
   override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){filter(false)}
  })
  list.onItemClickListener=AdapterView.OnItemClickListener{_,_,n,_->selected=n;accept()}
  list.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(p:AdapterView<*>?){};override fun onItemSelected(p:AdapterView<*>?,v:View?,n:Int,id:Long){selected=n}}
  // Dialog's single-line Enter handler runs before EditText's key listener.
  dialog.setOnKeyListener{_,key,event->
   val plain=!event.isCtrlPressed&&!event.isAltPressed&&!event.isMetaPressed&&!event.isShiftPressed
   when{
    key==KeyEvent.KEYCODE_ESCAPE->{if(event.action==KeyEvent.ACTION_DOWN)dialog.cancel();true}
    plain&&dialog.currentFocus===field&&key in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN)->{if(event.action==KeyEvent.ACTION_DOWN){selected=(selected+if(key==KeyEvent.KEYCODE_DPAD_UP)-1 else 1).coerceIn(0,(choices.size-1).coerceAtLeast(0));highlight()};true}
    plain&&key==KeyEvent.KEYCODE_ENTER&&(dialog.currentFocus===field||dialog.currentFocus===list)->{if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0)accept();true}
    else->false
   }
  }
  dialog.setOnDismissListener{onClosed()}
 }
 private fun highlight(){if(choices.isNotEmpty()){list.setItemChecked(selected,true);list.setSelection(selected)};dialog.getButton(-1)?.isEnabled=choices.isNotEmpty()}
 private fun filter(keepSelection:Boolean){val id=if(keepSelection)choices.getOrNull(selected)?.id else null;choices=index.search(field.text.toString()).filter{sourceFilter==null||it.sourceId==sourceFilter};selected=choices.indexOfFirst{it.id==id}.coerceAtLeast(0);adapter.notifyDataSetChanged();highlight()}
 fun refreshUnread(){adapter.notifyDataSetChanged()}
 fun update(rows:List<Conversation>){if(rows===directory){adapter.notifyDataSetChanged();return};directory=rows;index=ConversationIndex(rows);filter(true)}
 fun show(sourceId:String?=null,label:String=""){sourceFilter=sourceId;dialog.titleUi{if(label.isEmpty())Ui.text("Gesprekken")else label};field.setText("");filter(false);dialog.showUi();dialog.getButton(-1).setOnClickListener{accept()};dialog.getButton(-3).setOnClickListener{refresh()};highlight();field.requestFocus()}
}
