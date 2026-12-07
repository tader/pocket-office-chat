package nl.tader.chat

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.*
import android.widget.*
import nl.tader.toolkit.*

/** Shared keyboard selection is an identity, never an adapter position. */
internal class ConversationSelection {
 var id="";private set
 fun reconcile(ids:List<String>,preferred:String=""){if(id !in ids)id=preferred.takeIf{it in ids}?:ids.firstOrNull().orEmpty()}
 fun select(id:String){this.id=id}
 fun move(ids:List<String>,delta:Int){if(ids.isEmpty()){id="";return};val start=ids.indexOf(id);id=ids[(start+delta).coerceIn(0,ids.lastIndex)]}
}
internal fun conversationSearchKey(key:Int,event:KeyEvent,move:(Int)->Unit,accept:()->Unit):Boolean {
 if(event.isCtrlPressed||event.isAltPressed||event.isMetaPressed||event.isShiftPressed)return false
 if(key !in listOf(KeyEvent.KEYCODE_DPAD_UP,KeyEvent.KEYCODE_DPAD_DOWN,KeyEvent.KEYCODE_ENTER))return false
 if(event.action==KeyEvent.ACTION_DOWN){if(key==KeyEvent.KEYCODE_ENTER){if(event.repeatCount==0)accept()}else move(if(key==KeyEvent.KEYCODE_DPAD_UP)-1 else 1)}
 return true
}
internal fun conversationMatches(c:Conversation,text:String,sourceId:String?=null):Boolean {
 if(sourceId!=null&&c.sourceId!=sourceId)return false
 val query=text.trim()
 return query.isEmpty()||"${c.title} · ${c.source}".contains(query,true)
}
internal fun conversationStateDescription(title:String,state:ConversationReadState):String {
 val parts=mutableListOf(title)
 if(state.attention)parts+=UiStyle.label("agent needs attention","agent vraagt aandacht")
 if(state.unread==true)parts+=if(state.badge>0)"${state.badge} "+UiStyle.label("unread messages","ongelezen berichten")else UiStyle.label("unread","ongelezen")
 if(state.unread==null)parts+=UiStyle.label("read status unknown","leesstatus onbekend")
 return parts.joinToString(", ")
}

internal fun conversationStateLabel(title:String,state:ConversationReadState):String=when{
 state.attention&&state.unread==true->"! ● $title"
 state.attention&&state.unread==null->"! ? $title"
 state.unread==null->"? $title"
 else->unreadLabel(title,state.badge)
}

/** One touch target, title above opaque source; active and keyboard focus are independent. */
internal class ConversationRowView(context:Context):LinearLayout(context){
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private val title=TextView(context).apply{tag="chat.row.title";textSize=13f;isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END;includeFontPadding=false}
 private val source=TextView(context).apply{tag="chat.row.source";textSize=11f;isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END;includeFontPadding=false}
 private val latest=TextView(context).apply{tag="chat.row.latest";textSize=11f;gravity=Gravity.END or Gravity.CENTER_VERTICAL;isSingleLine=true;includeFontPadding=false}
 private val paint=Paint()
 private var conversation:Conversation?=null
 private var state=ConversationReadState(UNREAD_UNKNOWN,null)
 private var active=false
 private var highlighted=false
 private var condensed=false
 init{
  orientation=HORIZONTAL;gravity=Gravity.CENTER_VERTICAL;minimumHeight=dp(48);setPadding(dp(10),dp(6),dp(10),dp(6));descendantFocusability=FOCUS_BLOCK_DESCENDANTS
  addView(LinearLayout(context).apply{orientation=VERTICAL;addView(title);addView(source)},LayoutParams(0,-2,1f));addView(latest,LayoutParams(dp(96),-1))
  UiStyle.watch(this,"conversation-row-theme"){present()};Ui.watch(this,"conversation-row-language"){present()}
  setOnFocusChangeListener{_,_->present()}
 }
 fun bind(c:Conversation,state:ConversationReadState,active:Boolean,highlighted:Boolean,date:String?=null,condensed:Boolean=false){
  conversation=c;this.state=state;this.active=active;this.highlighted=highlighted;this.condensed=condensed;latest.visibility=if(date==null)GONE else VISIBLE;latest.text=date;present()
 }
 private fun present(){
  val c=conversation?:return;val theme=UiStyle.current();val focus=highlighted||hasFocus()
  title.text=conversationStateLabel(c.title,state);source.text=c.source;source.visibility=if(condensed)GONE else VISIBLE;title.setTypeface(null,if(state.unread==true||state.attention)android.graphics.Typeface.BOLD else android.graphics.Typeface.NORMAL)
  setBackgroundColor(if(active)theme.selection else theme.paper);title.setTextColor(if(active)theme.selectionInk else theme.ink);source.setTextColor(if(active)theme.selectionInk else theme.muted);latest.setTextColor(if(active)theme.selectionInk else theme.muted)
  isSelected=active;isActivated=focus
  contentDescription=conversationStateDescription("${c.title} · ${c.source}",state)+(if(active)", "+UiStyle.label("current conversation","huidig gesprek")else "")
  invalidate()
 }
 override fun dispatchDraw(canvas:Canvas){
  super.dispatchDraw(canvas);val theme=UiStyle.current();paint.style=Paint.Style.FILL;paint.color=theme.border;canvas.drawRect(0f,(height-dp(1)).toFloat(),width.toFloat(),height.toFloat(),paint)
  if(active){paint.color=theme.accent;canvas.drawRect(0f,0f,dp(3).toFloat(),height.toFloat(),paint)}
  if(highlighted||hasFocus()){paint.style=Paint.Style.STROKE;paint.strokeWidth=dp(2).toFloat();paint.color=theme.accent;val edge=paint.strokeWidth/2;canvas.drawRect(edge,edge,width-edge,height-edge,paint);paint.style=Paint.Style.FILL}
 }
}

internal class ConversationFilterBar(context:Context,includeAttention:Boolean=true,change:(ConversationFilter)->Unit):LinearLayout(context){
 private var selected=ConversationFilter.ALL
 private var states=emptyList<ConversationReadState>()
 private val compactFilter=Spinner(context).apply{tag="chat.read.filter";visibility=GONE;minimumHeight=(48*resources.displayMetrics.density).toInt()}
 private val modes=ConversationFilter.entries.filter{includeAttention||it!=ConversationFilter.ATTENTION}
 private val buttons=modes.associateWith{mode->Button(context).apply{
  tag="chat.table.filter.${mode.name.lowercase(java.util.Locale.ROOT)}";isAllCaps=false;textSize=11f;minWidth=0;minimumWidth=0;minimumHeight=(48*resources.displayMetrics.density).toInt();setPadding(0,0,0,0);setOnClickListener{change(mode)}
 }}
 init{orientation=HORIZONTAL;buttons.values.forEach{addView(it,LayoutParams(0,-2,1f))};addView(compactFilter,LayoutParams(0,-2,1f))
  compactFilter.onItemSelectedListener=object:AdapterView.OnItemSelectedListener{override fun onNothingSelected(parent:AdapterView<*>?){};override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long){modes.getOrNull(position)?.let{if(it!=selected)change(it)}}}
  Ui.watch(this,"conversation-filter-language"){present()};UiStyle.watch(this,"conversation-filter-theme"){present()}}
 fun update(selected:ConversationFilter,states:List<ConversationReadState>){this.selected=selected;this.states=states;present()}
 private fun present(){val labels=mutableListOf<String>();buttons.forEach{(mode,button)->
  val name=when(mode){ConversationFilter.ALL->UiStyle.label("All","Alles");ConversationFilter.UNREAD->UiStyle.label("Unread","Ongelezen");ConversationFilter.ATTENTION->UiStyle.label("Attention","Aandacht");ConversationFilter.READ->UiStyle.label("Read","Gelezen")}
  val count=states.count{mode.includes(it)};labels+="$name ($count)";button.text="$name\n$count";button.contentDescription=(if(mode==ConversationFilter.ATTENTION)UiStyle.label("Needs attention","Vraagt aandacht")else name)+", $count "+UiStyle.label("conversations","gesprekken");button.isSelected=mode==selected
  val theme=UiStyle.current();button.setTextColor(if(mode==selected)theme.selectionInk else theme.ink);button.backgroundTintList=android.content.res.ColorStateList.valueOf(if(mode==selected)theme.selection else theme.surface)
 }
  compactFilter.adapter=object:ArrayAdapter<String>(context,android.R.layout.simple_spinner_dropdown_item,labels){
   override fun getView(position:Int,convert:View?,parent:ViewGroup):View=(super.getView(position,convert,parent) as TextView).apply{setTextColor(UiStyle.current().ink);isSingleLine=true;ellipsize=android.text.TextUtils.TruncateAt.END;textSize=13f}
   override fun getDropDownView(position:Int,convert:View?,parent:ViewGroup):View=(super.getDropDownView(position,convert,parent) as TextView).apply{setTextColor(UiStyle.current().ink);setBackgroundColor(UiStyle.current().surface);minimumHeight=(48*resources.displayMetrics.density).toInt()}
  };compactFilter.setSelection(modes.indexOf(selected).coerceAtLeast(0));compactFilter.contentDescription=UiStyle.label("Filter conversations by read state","Gesprekken filteren op leesstatus")
 }
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);val compact=resources.configuration.fontScale>1.3f&&w<420*resources.displayMetrics.density;buttons.values.forEach{it.visibility=if(compact)GONE else VISIBLE};compactFilter.visibility=if(compact)VISIBLE else GONE}
}

/** A cached navigator must not retain an old window observer or miss its next attachment. */
internal fun View.observeConversationLayout(action:()->Unit){
 var observed:ViewTreeObserver?=null
 val listener=ViewTreeObserver.OnGlobalLayoutListener{if(isAttachedToWindow)action()}
 fun attach(){if(observed!=null)return;observed=viewTreeObserver;observed?.addOnGlobalLayoutListener(listener)}
 fun detach(){observed?.takeIf{it.isAlive}?.removeOnGlobalLayoutListener(listener);observed=null}
 addOnAttachStateChangeListener(object:View.OnAttachStateChangeListener{override fun onViewAttachedToWindow(v:View){attach()};override fun onViewDetachedFromWindow(v:View){detach()}})
 if(isAttachedToWindow)attach()
}
internal fun conversationLegacyImeVisible(fullHeight:Int,visibleHeight:Int,density:Float)=fullHeight-visibleHeight>120*density
