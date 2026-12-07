package nl.tader.chat

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import nl.tader.toolkit.*

internal fun unreadWords(en:String,nl:String)=UiStyle.label(en,nl)
internal fun unreadDivider(context:Context)=TextView(context).apply {
 tag="chat.unread.divider";gravity=Gravity.CENTER;textSize=13f
 val pad=(8*resources.displayMetrics.density).toInt();setPadding(pad,pad,pad,pad)
 Ui.watch(this,"unread-divider-copy"){text=unreadWords("Unread messages","Ongelezen berichten");contentDescription=text}
 UiStyle.watch(this,"unread-divider-theme"){setTextColor(UiStyle.current().ink);setBackgroundColor(UiStyle.current().selection)}
}

/** Small circles in 48dp native buttons; state stays visible and has a full accessible name/tooltip. */
internal class UnreadNavigationView(context:Context,first:()->Unit,latest:()->Unit):LinearLayout(context) {
 private val firstButton=UnreadCaret(context,false).apply{tag="chat.firstUnread";setOnClickListener{first()}}
 private val latestButton=UnreadCaret(context,true).apply{tag="chat.latest";setOnClickListener{latest()}}
 private var target=UnreadTarget(UnreadLocation.UNKNOWN)
 private var canLoad=true
 private var firstTopVisible=false
 private var atLatest=false
 var focusFallback:(()->Unit)?=null
 init {
  orientation=VERTICAL
  addView(firstButton,LayoutParams(dp(48),dp(48)));addView(latestButton,LayoutParams(dp(48),dp(48)))
  Ui.watch(this,"unread-navigation-copy"){copy()}
  UiStyle.watch(this,"unread-navigation-theme"){firstButton.invalidate();latestButton.invalidate()}
 }
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 fun bind(value:UnreadTarget,load:Boolean=true){if(target!=value)firstTopVisible=false;target=value;canLoad=load;copy();updateVisibility();invalidate()}
 fun viewport(firstTopVisible:Boolean,atLatest:Boolean){this.firstTopVisible=firstTopVisible;this.atLatest=atLatest;updateVisibility()}
 private fun updateVisibility(){
  val up=when(target.location){
   UnreadLocation.READY->!firstTopVisible
   UnreadLocation.UNKNOWN,UnreadLocation.OUTSIDE,UnreadLocation.RETRY->canLoad
   UnreadLocation.LOADING->true
   // Forced unread and agent attention do not identify a message boundary.
   UnreadLocation.NONE,UnreadLocation.FORCED,UnreadLocation.ATTENTION->false
  }
  val focused=firstButton.hasFocus()&&!up||latestButton.hasFocus()&&atLatest
  if(up)firstButton.visibility=VISIBLE
  if(!atLatest)latestButton.visibility=VISIBLE
  if(focused){val next=when{up&&firstButton.isEnabled->firstButton;!atLatest&&latestButton.isEnabled->latestButton;else->null};if(next==null||!next.requestFocus())focusFallback?.invoke()}
  // Keep measurement stable, including native ListView layout/selection. Reposition
  // only the unread target inside the reserved gutter when latest is hidden.
  firstButton.visibility=if(up)VISIBLE else INVISIBLE;latestButton.visibility=if(atLatest)INVISIBLE else VISIBLE
  positionFirstCaret()
 }
 override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){super.onLayout(changed,l,t,r,b);positionFirstCaret()}
 private fun positionFirstCaret(){
  firstButton.translationX=if(atLatest&&orientation==HORIZONTAL)(latestButton.left-firstButton.left).toFloat()else 0f
  firstButton.translationY=if(atLatest&&orientation==VERTICAL)(latestButton.top-firstButton.top).toFloat()else 0f
 }
 private fun copy(){
  val action=when(target.location){UnreadLocation.RETRY->unreadWords("Retry unread","Ongelezen opnieuw");UnreadLocation.OUTSIDE->if(canLoad)unreadWords("Load first unread","Eerste ongelezen laden")else unreadWords("First unread","Eerste ongelezen");else->unreadWords("First unread","Eerste ongelezen")}
  val state=when(target.location){
   UnreadLocation.READY->""
   UnreadLocation.NONE->unreadWords("No unread messages in this conversation or thread.","Geen ongelezen berichten in dit gesprek of deze thread.")
   UnreadLocation.UNKNOWN->unreadWords("Unread position unknown. Refresh to verify the read state.","Ongelezen positie onbekend. Vernieuw om de leesstatus te controleren.")
   UnreadLocation.FORCED->unreadWords("Marked unread manually; no first unread message is known.","Handmatig ongelezen gemarkeerd; geen berichtgrens bekend.")
   UnreadLocation.OUTSIDE->if(canLoad)unreadWords("First unread is outside verified history. Load an older page to continue.","Eerste ongelezen valt buiten gecontroleerde geschiedenis. Laad een oudere pagina.")else unreadWords("First unread is unavailable in this source's history.","Eerste ongelezen is niet beschikbaar in de geschiedenis van deze bron.")
   UnreadLocation.LOADING->unreadWords("Loading unread history…","Ongelezen geschiedenis laden…")
   UnreadLocation.RETRY->unreadWords("History could not be loaded. Retry to find first unread.","Geschiedenis laden mislukt. Probeer opnieuw om eerste ongelezen te vinden.")
   UnreadLocation.ATTENTION->unreadWords("Agent needs attention; no unread response.","Agent vraagt aandacht; geen ongelezen antwoordgrens.")
  }
  firstButton.contentDescription=listOf(action,"Ctrl+U",state).filter{it.isNotEmpty()}.joinToString(". ")
  firstButton.tooltipText=firstButton.contentDescription
  latestButton.contentDescription=unreadWords("Jump to latest, Ctrl+End","Naar nieuwste, Ctrl+End")
  latestButton.tooltipText=latestButton.contentDescription
  firstButton.symbol=when(target.location){UnreadLocation.UNKNOWN->"?";UnreadLocation.LOADING->"…";UnreadLocation.RETRY,UnreadLocation.ATTENTION,UnreadLocation.FORCED->"!";UnreadLocation.NONE->"−";else->""}
  firstButton.isEnabled=target.location==UnreadLocation.READY||canLoad&&target.location in setOf(UnreadLocation.OUTSIDE,UnreadLocation.RETRY,UnreadLocation.UNKNOWN)
  firstButton.invalidate()
 }
}

/** The entire hit rectangle is transparent outside the 28dp circle. */
private class UnreadCaret(context:Context,private val down:Boolean):Button(context){
 var symbol=""
 private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
 init{background=null;minWidth=0;minimumWidth=0;minHeight=0;minimumHeight=0;setPadding(0,0,0,0);isFocusable=true;isFocusableInTouchMode=false;stateListAnimator=null}
 override fun onDraw(canvas:android.graphics.Canvas){
  val d=resources.displayMetrics.density;val t=UiStyle.current();val x=width/2f;val y=height/2f
  paint.style=android.graphics.Paint.Style.FILL;paint.color=if(isPressed||isFocused)t.selection else t.surface
  canvas.drawCircle(x,y,14*d,paint)
  paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=if(isFocused)2*d else d;paint.color=if(isFocused)t.accent else t.border;canvas.drawCircle(x,y,14*d,paint)
  paint.color=if(isEnabled)t.ink else t.disabled;paint.strokeWidth=2*d;paint.strokeCap=android.graphics.Paint.Cap.ROUND;paint.strokeJoin=android.graphics.Paint.Join.ROUND
  if(symbol.isEmpty()){
   val sign=if(down)1 else -1;val path=android.graphics.Path();path.moveTo(x-5*d,y-sign*2*d);path.lineTo(x,y+sign*3*d);path.lineTo(x+5*d,y-sign*2*d);canvas.drawPath(path,paint)
  }else{paint.style=android.graphics.Paint.Style.FILL;paint.textSize=16*d;paint.textAlign=android.graphics.Paint.Align.CENTER;canvas.drawText(symbol,x,y-(paint.ascent()+paint.descent())/2,paint)}
 }
 override fun drawableStateChanged(){super.drawableStateChanged();invalidate()}
}

/** Controls are outside zoom and scroll; only transcript space is reserved, never composer/approvals.
 * In a short keyboard viewport the pair turns sideways. Below 96dp the transcript takes priority;
 * menu actions and Ctrl+U/Ctrl+End remain available instead of clipping the targets or messages. */
internal class ConversationViewport(context:Context,private val content:View,private val navigation:UnreadNavigationView,private val updateNavigation:()->Unit={}):android.widget.FrameLayout(context){
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 private val beforeDraw=android.view.ViewTreeObserver.OnPreDrawListener{if(isShown)updateNavigation();true}
 init{tag="chat.conversation.viewport";descendantFocusability=FOCUS_BEFORE_DESCENDANTS;navigation.focusFallback={isFocusable=true;requestFocus()};setOnFocusChangeListener{_,focused->if(!focused)isFocusable=false};addView(content,LayoutParams(-1,-1));addView(navigation,LayoutParams(dp(48),dp(96),Gravity.RIGHT or Gravity.BOTTOM))}
 override fun onAttachedToWindow(){super.onAttachedToWindow();viewTreeObserver.addOnPreDrawListener(beforeDraw)}
 override fun onDetachedFromWindow(){if(viewTreeObserver.isAlive)viewTreeObserver.removeOnPreDrawListener(beforeDraw);super.onDetachedFromWindow()}
 override fun onMeasure(w:Int,h:Int){
  val viewportHeight=MeasureSpec.getSize(h);val short=viewportHeight<dp(144);val tiny=viewportHeight<dp(96)
  val available=navigation.visibility!=GONE;val visible=available&&!tiny
  navigation.visibility=if(!available)GONE else if(tiny)INVISIBLE else VISIBLE
  navigation.orientation=if(short)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
  (navigation.layoutParams as LayoutParams).apply{width=dp(if(short)96 else 48);height=dp(if(short)48 else 96)}
  (content.layoutParams as LayoutParams).apply{rightMargin=if(visible&&!short)dp(52)else 0;bottomMargin=if(visible&&short)dp(48)else 0}
  super.onMeasure(w,h)
 }
}

/** Compact toolbar affordance with the old action name retained for accessibility. */
internal class ConversationNavigationButton(context:Context,private val back:Boolean,action:()->Unit):Button(context){
 private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
 init{tag="chat.navigation.back";background=null;minWidth=0;minimumWidth=0;minHeight=0;minimumHeight=0;setPadding(0,0,0,0);setOnClickListener{action()}
  Ui.watch(this,"chat-navigation-name"){contentDescription=if(back)unreadWords("Return to conversation, Esc","Terug naar gesprek, Esc")else unreadWords("Find conversations, Ctrl+K","Gesprekken zoeken, Ctrl+K");tooltipText=contentDescription}
  UiStyle.watch(this,"chat-navigation-theme"){invalidate()}
 }
 override fun onDraw(canvas:android.graphics.Canvas){
  val d=resources.displayMetrics.density;val x=width/2f;val y=height/2f;val t=UiStyle.current()
  paint.style=android.graphics.Paint.Style.FILL;paint.color=if(isPressed||isFocused)t.selection else t.surface;canvas.drawRect(0f,0f,width.toFloat(),height.toFloat(),paint)
  if(isFocused){paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=2*d;paint.color=t.accent;canvas.drawRect(d,d,width-d,height-d,paint)}
  paint.style=android.graphics.Paint.Style.STROKE;paint.strokeWidth=2*d;paint.color=t.ink
  if(back){val p=android.graphics.Path();p.moveTo(x+3*d,y-6*d);p.lineTo(x-3*d,y);p.lineTo(x+3*d,y+6*d);canvas.drawPath(p,paint)}
  else{canvas.drawCircle(x-2*d,y-2*d,5*d,paint);canvas.drawLine(x+2*d,y+2*d,x+7*d,y+7*d,paint)}
 }
 override fun drawableStateChanged(){super.drawableStateChanged();invalidate()}
}
