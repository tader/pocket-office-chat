package nl.tader.agent

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.widget.*
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject

/** Card state as stored in the per-control draft slot. Older drafts were plain answer text: that becomes [other]. */
data class AgentQuestionState(val selected:Int=-1,val other:String="",val comment:String=""){
 fun encode():String=JSONObject().put("v",1).put("selected",selected).put("other",other).put("comment",comment).toString()
 companion object{
  fun decode(draft:String):AgentQuestionState{
   if(draft.isBlank())return AgentQuestionState()
   return try{val v=JSONObject(draft);if(v.optInt("v")!=1)AgentQuestionState(other=draft)else AgentQuestionState(v.optInt("selected",-1),v.optString("other"),v.optString("comment"))}catch(_:Exception){AgentQuestionState(other=draft)}
  }
 }
}

/** A clarify question with offered choices, "Other…" free text and an optional comment, or an approval.
 *  The answer stays one text value: Hermes `clarify` accepts a single string. */
object AgentQuestion {
 const val MAX_CHOICES=9
 fun question(raw:JSONObject):String=raw.optString("question").ifBlank{raw.optString("prompt").ifBlank{raw.optString("command").ifBlank{raw.optJSONObject("detail")?.optString("command").orEmpty().ifBlank{raw.toString(2)}}}}
 /** Strings, or objects with label/text/value; blanks and duplicates dropped, at most [MAX_CHOICES]. */
 fun choices(raw:JSONObject):List<String>{
  val list=raw.optJSONArray("choices")?:raw.optJSONArray("choices_offered")?:raw.optJSONArray("options")?:return emptyList()
  return (0 until list.length()).mapNotNull{n->when(val v=list.opt(n)){is String->v;is JSONObject->v.optString("label").ifBlank{v.optString("text").ifBlank{v.optString("value")}};else->null}?.trim()?.takeIf{it.isNotEmpty()}}.distinct().take(MAX_CHOICES)
 }
 /** Index [choices].size means "Other". Null when nothing usable is chosen yet. */
 fun answer(choices:List<String>,state:AgentQuestionState):String?{
  val picked=when{
   choices.isEmpty()->state.other.trim()
   state.selected in choices.indices->choices[state.selected]
   state.selected==choices.size->state.other.trim()
   else->""
  }
  if(picked.isEmpty())return null
  val comment=state.comment.trim()
  return if(comment.isEmpty()||choices.isEmpty())picked else "$picked\n\n$comment"
 }
}

class AgentQuestionCard(
 context:Context,
 val control:AgentControl,
 draft:String,
 private val save:(String)->Unit,
 private val submit:(answer:String,choice:String)->Unit,
 private val compact:Boolean=false,
 /** False when a host dialog supplies the Answer/Allow/Deny buttons and calls [trySubmit]. */
 private val showActions:Boolean=true
):LinearLayout(context){
 private val clarify=control.kind=="clarify"
 private val choices=if(clarify)AgentQuestion.choices(control.raw)else emptyList()
 private var state=AgentQuestionState.decode(draft).let{s->if(choices.isNotEmpty()&&s.selected !in -1..choices.size)s.copy(selected=-1)else s}
 private val rows=mutableListOf<TextView>()
 private val labels=mutableListOf<String>()
 private val other=field(UiStyle.label("Your answer","Je antwoord"),state.other).apply{tag="agent-question-other"}
 private val comment=field(UiStyle.label("Comment (optional)","Opmerking (optioneel)"),state.comment).apply{tag="agent-question-comment"}
 private val actions=LinearLayout(context).apply{gravity=Gravity.END or Gravity.CENTER_VERTICAL}
 private val hint=TextView(context).apply{textSize=11f}
 private var claimed=false

 init{
  orientation=VERTICAL;tag="agent-question-card"
  setPadding(dp(8),dp(6),dp(8),dp(6))
  addView(TextView(context).apply{text=if(clarify)UiStyle.label("Question","Vraag")else UiStyle.label("Approval needed","Toestemming nodig");textSize=11f;tag="agent-question-kind"})
  addView(AgentRichText.view(context,AgentQuestion.question(control.raw),compact=true,limit=4000))
  if(clarify){
   choices.forEachIndexed{n,choice->addView(row(n,choice))}
   if(choices.isNotEmpty())addView(row(choices.size,UiStyle.label("Other…","Anders…")))
   addView(other);if(choices.isNotEmpty())addView(comment)
   other.addTextChangedListener(watcher{state=state.copy(other=it).let{s->if(choices.isNotEmpty()&&it.isNotBlank())s.copy(selected=choices.size)else s};save(state.encode());refresh()})
   comment.addTextChangedListener(watcher{state=state.copy(comment=it);save(state.encode())})
   actions.addView(hint,LayoutParams(0,-2,1f))
   actions.addView(button(UiStyle.label("Answer","Antwoord")+" (Ctrl+Enter)"){send("")})
  }else{
   actions.addView(hint,LayoutParams(0,-2,1f))
   actions.addView(button(UiStyle.label("Deny","Weigeren")+" (2)"){send("deny")})
   actions.addView(button(UiStyle.label("Allow once","Eenmaal toestaan")+" (1)"){send("once")})
  }
  if(!showActions)for(i in actions.childCount-1 downTo 0)if(actions.getChildAt(i) is Button)actions.removeViewAt(i)
  addView(actions)
  listOf(other,comment).forEach{f->f.setOnKeyListener{_,k,e->if(k==KeyEvent.KEYCODE_ENTER&&e.isCtrlPressed){if(e.action==KeyEvent.ACTION_DOWN&&e.repeatCount==0)send("");true}else false}}
  refresh()
  UiStyle.watch(this,"agent-question-theme"){theme()}
 }
 fun focusFirst(){(if(!clarify)actions.getChildAt(actions.childCount-1)else rows.getOrNull(state.selected.coerceAtLeast(0))?:other).requestFocus()}
 /** Claimed or stale controls stay readable but can no longer be answered. */
 fun setClaimed(value:Boolean,message:String=""){claimed=value;hint.text=message;refresh()}

 private fun select(n:Int){if(claimed)return;state=state.copy(selected=n);save(state.encode());refresh();if(n==choices.size)other.requestFocus()}
 /** Host dialogs call this from their own buttons: "" answers a question, "once"/"deny" an approval. */
 fun trySubmit(choice:String)=send(choice)
 private fun send(choice:String){
  if(claimed)return
  if(clarify){val answer=AgentQuestion.answer(choices,state)?:run{hint.text=if(choices.isEmpty())UiStyle.label("Type an answer first.","Typ eerst een antwoord.")else UiStyle.label("Choose an option first.","Kies eerst een optie.");(if(state.selected==choices.size||choices.isEmpty())other else rows.firstOrNull())?.requestFocus();return};submit(answer,"")}
  else submit("",choice)
 }
 private fun refresh(){
  rows.forEachIndexed{n,r->val on=n==state.selected;r.text=(if(on)"◉ " else "○ ")+(n+1)+"  "+labels[n];r.isSelected=on;r.isEnabled=!claimed;paintRow(r,on)}
  other.visibility=if(choices.isEmpty()||state.selected==choices.size)VISIBLE else GONE
  other.isEnabled=!claimed;comment.isEnabled=!claimed
  for(i in 0 until actions.childCount)(actions.getChildAt(i) as? Button)?.isEnabled=!claimed
 }
 private fun theme(){val t=UiStyle.current();background=GradientDrawable().apply{setColor(t.paper);setStroke(dp(1),t.ink);cornerRadius=dp(t.cornerRadiusDp.coerceAtLeast(3)).toFloat()};hint.setTextColor(t.muted);(getChildAt(0) as? TextView)?.setTextColor(t.muted);listOf(other,comment).forEach{it.setTextColor(t.ink);it.setHintTextColor(t.muted)};rows.forEachIndexed{n,r->paintRow(r,n==state.selected)}}
 private fun paintRow(r:TextView,on:Boolean){val t=UiStyle.current();r.setTextColor(if(on)t.selectionInk else t.ink);r.background=GradientDrawable().apply{setColor(if(on)t.selection else t.paper);cornerRadius=dp(3).toFloat()}}
 private fun row(n:Int,label:String)=TextView(context).apply{
  tag="agent-question-choice-${n+1}";textSize=if(compact)13f else 14f;minHeight=dp(if(compact)32 else 40);gravity=Gravity.CENTER_VERTICAL
  setPadding(dp(6),dp(2),dp(6),dp(2));isFocusable=true;isClickable=true;contentDescription=label
  setOnClickListener{select(n)}
  setOnKeyListener{_,k,e->if(e.action==KeyEvent.ACTION_UP&&(k==KeyEvent.KEYCODE_ENTER||k==KeyEvent.KEYCODE_SPACE)&&!e.isCtrlPressed){select(n);true}else false}
  rows+=this;labels+=label
 }
 private fun field(hintText:String,value:String)=EditText(context).apply{hint=hintText;textSize=if(compact)13f else 14f;inputType=InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;maxLines=4;setText(value);setSelection(value.length)}
 private fun button(label:String,action:()->Unit)=Button(context).apply{text=label;isAllCaps=false;textSize=12f;minHeight=dp(48);minimumHeight=dp(48);minWidth=dp(48);minimumWidth=dp(48);setOnClickListener{action()}}
 private fun watcher(changed:(String)->Unit)=object:TextWatcher{override fun beforeTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){};override fun onTextChanged(s:CharSequence?,a:Int,b:Int,c:Int){};override fun afterTextChanged(s:Editable?){changed(s?.toString().orEmpty())}}

 /** 1–9 pick an option (or approve/deny) unless typing in a field; Ctrl+Enter answers. */
 override fun dispatchKeyEvent(e:KeyEvent):Boolean{
  if(e.action==KeyEvent.ACTION_DOWN&&e.keyCode==KeyEvent.KEYCODE_ENTER&&e.isCtrlPressed){if(e.repeatCount==0)send(if(clarify)"" else "once");return true}
  val typing=findFocus() is EditText
  val digit=e.keyCode-KeyEvent.KEYCODE_1
  if(!typing&&!e.isCtrlPressed&&!e.isAltPressed&&digit in 0..8){
   if(e.action==KeyEvent.ACTION_DOWN&&e.repeatCount==0){if(clarify){if(digit<=choices.size&&choices.isNotEmpty())select(digit)}else if(digit==0)send("once")else if(digit==1)send("deny")}
   return true
  }
  return super.dispatchKeyEvent(e)
 }
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
}
