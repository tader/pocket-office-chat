package nl.tader.chat

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import nl.tader.toolkit.*
import org.json.JSONObject

/** Restore after layout, rather than posting before the new text has been measured. */
internal class ChatTranscript(context:Context):ScrollView(context){
 private data class Position(val y:Int,val follow:Boolean)
 private var pending:Position?=null
 private var prepend:Pair<Int,Int>?=null
 private var anchor:View?=null
 fun jumpTo(view:View){anchor=view;pending=Position(0,false);prepend=null;requestLayout()}
 fun jumpLatest(){anchor=null;prepend=null;restore(0,true)}
 override fun onViewRemoved(child:View){super.onViewRemoved(child);anchor=null;prepend=null}
 fun preservePrepend(y:Int,height:Int){prepend=y to height}
 var onLatest:(()->Unit)?=null
 private var following=true
 private var layingOut=false
 init{descriptionUi("Chat berichten");isFillViewport=true}
 private fun end()=((getChildAt(0)?.height?:0)-height+paddingTop+paddingBottom).coerceAtLeast(0)
 fun position()=pending?.y?:scrollY
 fun followsLatest()=pending?.follow?:following
 /** Actual settled bottom, deliberately independent of the 24dp follow-intent tolerance. */
 fun atBottom()=pending==null&&prepend==null&&anchor==null&&scrollY>=end()
 fun restore(y:Int,follow:Boolean){pending=Position(y,follow);requestLayout()}
 override fun onScrollChanged(l:Int,t:Int,oldl:Int,oldt:Int){
  super.onScrollChanged(l,t,oldl,oldt)
  if(!layingOut&&pending==null){following=end()-t<=(24*resources.displayMetrics.density).toInt();if(following)onLatest?.invoke()}
 }
 override fun onLayout(changed:Boolean,l:Int,t:Int,r:Int,b:Int){
  val target=pending?:Position(scrollY,following)
  layingOut=true
  try{super.onLayout(changed,l,t,r,b);val older=prepend;val destination=anchor;scrollTo(0,if(destination!=null)destination.top else if(older!=null)older.first+((getChildAt(0)?.height?:0)-older.second).coerceAtLeast(0)else if(target.follow)end()else target.y);prepend=null;anchor=null;following=if(older!=null||destination!=null)false else target.follow;pending=null;if(following)onLatest?.invoke()}finally{layingOut=false}
 }
}

/** Kinds that name a 1:1 conversation, where the sender line is noise. */
internal val directKinds=setOf("direct","dm","private","user","1:1")
/** One muted meta line: time, then state or sender. "Van: onbekend" is dropped, and so is any sender in 1:1 chats. */
internal fun bubbleMeta(message:JSONObject,direct:Boolean):String{
 val state=message.optString("state")
 val status=when{state.startsWith("Van: ")->if(direct||message.optString("uiStatus")=="from_unknown")""else Ui.format("Van: %1\$s",state.removePrefix("Van: "));state=="sending"->UiStyle.label("Sending…","Versturen…");state=="queued"->Ui.text("Wacht op verbinding");state=="blocked"->UiStyle.label("Connection changed; check the original outcome before sending again.","Verbinding gewijzigd; controleer de oorspronkelijke uitkomst voordat je opnieuw verstuurt.");state=="accepted"->Ui.text("Door dienst geaccepteerd");state=="uncertain"->Ui.text("Verzending onzeker — controleer de bron; wordt niet opnieuw verzonden");state=="rejected"&&message.optString("uiStatus")=="local_save_failed"->Ui.text("Niet verstuurd: lokaal opslaan mislukt") ;state=="rejected"&&message.optString("uiStatus") in setOf("chat_target_not_in_recent_history","chat_thread_target_mismatch")->UiStyle.label("Not sent: refresh the thread and select the reply again.","Niet verstuurd: vernieuw de thread en selecteer het antwoord opnieuw.");state=="rejected"->Ui.text("Niet verstuurd; controleer de bron en schrijfrechten");else->Ui.text(state)}
 val created=message.optLong("created",0L)
 val time=if(created<=0L)""else{val now=java.util.Calendar.getInstance();val then=java.util.Calendar.getInstance().apply{timeInMillis=created};java.text.SimpleDateFormat(if(now.get(java.util.Calendar.YEAR)==then.get(java.util.Calendar.YEAR)&&now.get(java.util.Calendar.DAY_OF_YEAR)==then.get(java.util.Calendar.DAY_OF_YEAR))"HH:mm"else "d MMM HH:mm",Ui.locale()).format(java.util.Date(created))}
 return listOf(time,status).filter{it.isNotEmpty()}.joinToString(" · ")
}
/** Flat, bounded-width bubbles: no shadows, images or animation work per message. */
internal fun chatBubble(context:Context,message:JSONObject,direct:Boolean=false,onReactions:((org.json.JSONArray)->Unit)?=null):View{
 fun dp(n:Int)=(n*context.resources.displayMetrics.density+.5f).toInt()
 val own=message.optBoolean("isOwn")
 val reactions=try{org.json.JSONArray(message.optString("reactions","[]"))}catch(_:Exception){org.json.JSONArray()}
 val reactionText=(0 until reactions.length()).mapNotNull{n->reactions.optJSONObject(n)?.let{r->val emoji=r.optString("emoji");if(emoji.isEmpty())null else reactionEmojiLabel(emoji)+(if(r.isNull("count"))"" else " "+r.optInt("count"))+(if(r.optBoolean("me",false))" ✓" else "")}}.joinToString("  ")
 val bubble=object:LinearLayout(context){
  override fun onMeasure(widthSpec:Int,heightSpec:Int){
   val cap=(MeasureSpec.getSize(widthSpec)*.8f).toInt().coerceAtMost(dp(600))
   super.onMeasure(MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST),heightSpec)
  }
 }.apply{
  orientation=LinearLayout.VERTICAL;descriptionUi(if(own)"Uitgaand bericht" else "Inkomend bericht")
  setPadding(dp(12),dp(8),dp(12),dp(6))
  UiStyle.watch(this,"bubble-theme"){val t=UiStyle.current();background=GradientDrawable().apply{setColor(if(own)t.selection else t.surface);cornerRadius=dp(t.cornerRadiusDp).toFloat()}}
  addView(PocketEmoji.view(context).apply{if(message.optString("uiPlaceholder").isNotEmpty())textUi{Ui.text(message.getString("uiPlaceholder"))}else PocketEmoji.bind(this,message.optString("text"));textSize=15f;setTextColor(EpocTheme().ink);setTextIsSelectable(true);UiStyle.watch(this,"message-theme"){setTextColor(UiStyle.current().ink)}})
  if(bubbleMeta(message,direct).isNotEmpty())addView(TextView(context).apply{textUi{bubbleMeta(message,direct)};gravity=Gravity.END;textSize=10f;setTextColor(UiStyle.current().muted);UiStyle.watch(this,"message-state-theme"){setTextColor(UiStyle.current().muted)};setPadding(0,dp(3),0,0)},LinearLayout.LayoutParams(-1,-2))
 }
 val pill=if(reactionText.isEmpty())null else PocketEmoji.view(context).apply{
  textSize=13f;PocketEmoji.bind(this,reactionText);maxWidth=dp(300);setPadding(dp(8),dp(2),dp(8),dp(2))
  if(onReactions!=null){descriptionUi("Reacties bekijken");isFocusable=true;setOnClickListener{onReactions(reactions)}}
  UiStyle.watch(this,"reaction-theme"){val t=UiStyle.current();setTextColor(t.ink);background=GradientDrawable().apply{setColor(t.surface);setStroke(dp(1),t.border);cornerRadius=dp(18).toFloat()}}
 }
 val holder=object:FrameLayout(context){
  override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
   if(pill!=null){measureChild(pill,widthMeasureSpec,heightMeasureSpec);val half=(pill.measuredHeight+1)/2;val params=bubble.layoutParams as LayoutParams;params.bottomMargin=half;if(bubble.paddingBottom!=half+dp(4))bubble.setPadding(dp(12),dp(8),dp(12),half+dp(4))}
   super.onMeasure(widthMeasureSpec,heightMeasureSpec)
  }
 }.apply{
  addView(bubble,FrameLayout.LayoutParams(-2,-2,Gravity.TOP or Gravity.START))
  if(pill!=null)addView(pill,FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM or Gravity.START).apply{marginStart=dp(8)})
 }
 return FrameLayout(context).apply{
  setPadding(dp(8),dp(2),dp(8),dp(2))
  addView(holder,FrameLayout.LayoutParams(-2,-2,if(own)Gravity.END else Gravity.START))
 }
}
