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

/** Two native, wrapping touch/keyboard actions; feedback never replaces the transcript. */
internal class UnreadNavigationView(context:Context,first:()->Unit,latest:()->Unit):LinearLayout(context) {
 private val firstButton=Button(context).apply{tag="chat.firstUnread";isAllCaps=false;setOnClickListener{first()}}
 private val latestButton=Button(context).apply{tag="chat.latest";isAllCaps=false;setOnClickListener{latest()}}
 private val status=TextView(context).apply{textSize=12f;setPadding(8,0,8,4);tag="chat.unread.status"}
 private var target=UnreadTarget(UnreadLocation.UNKNOWN)
 private var canLoad=true
 init {
  orientation=VERTICAL
  addView(LinearLayout(context).apply{isBaselineAligned=false;addView(firstButton,LayoutParams(0,-1,1f));addView(latestButton,LayoutParams(0,-1,1f))},LayoutParams(-1,-2))
  addView(status,LayoutParams(-1,-2))
  val min=(48*resources.displayMetrics.density).toInt();firstButton.minimumHeight=min;latestButton.minimumHeight=min
  Ui.watch(this,"unread-navigation-copy"){copy()}
  UiStyle.watch(this,"unread-navigation-theme"){status.setTextColor(UiStyle.current().ink);setBackgroundColor(UiStyle.current().paper)
   val colors=android.content.res.ColorStateList(arrayOf(intArrayOf(-android.R.attr.state_enabled),intArrayOf()),intArrayOf(UiStyle.current().disabled,UiStyle.current().ink))
   listOf(firstButton,latestButton).forEach{it.setTextColor(colors);it.backgroundTintList=android.content.res.ColorStateList.valueOf(UiStyle.current().surface)}
  }
 }
 fun bind(value:UnreadTarget,load:Boolean=true){target=value;canLoad=load;copy()}
 private fun copy(){
  firstButton.text=when(target.location){UnreadLocation.RETRY->unreadWords("Retry unread","Ongelezen opnieuw");UnreadLocation.OUTSIDE->if(canLoad)unreadWords("Load first unread","Eerste ongelezen laden")else unreadWords("First unread","Eerste ongelezen");else->unreadWords("First unread","Eerste ongelezen")}
  latestButton.text=unreadWords("Jump to latest","Naar nieuwste")
  firstButton.isEnabled=target.location==UnreadLocation.READY||canLoad&&target.location in setOf(UnreadLocation.OUTSIDE,UnreadLocation.RETRY,UnreadLocation.UNKNOWN)
  status.text=when(target.location){
   UnreadLocation.READY->""
   UnreadLocation.NONE->unreadWords("No unread messages in this conversation or thread.","Geen ongelezen berichten in dit gesprek of deze thread.")
   UnreadLocation.UNKNOWN->unreadWords("Unread position unknown. Refresh to verify the read state.","Ongelezen positie onbekend. Vernieuw om de leesstatus te controleren.")
   UnreadLocation.FORCED->unreadWords("Marked unread manually; no first unread message is known.","Handmatig ongelezen gemarkeerd; geen berichtgrens bekend.")
   UnreadLocation.OUTSIDE->if(canLoad)unreadWords("First unread is outside verified history. Load an older page to continue.","Eerste ongelezen valt buiten gecontroleerde geschiedenis. Laad een oudere pagina.")else unreadWords("First unread is unavailable in this source's history.","Eerste ongelezen is niet beschikbaar in de geschiedenis van deze bron.")
   UnreadLocation.LOADING->unreadWords("Loading unread history…","Ongelezen geschiedenis laden…")
   UnreadLocation.RETRY->unreadWords("History could not be loaded. Retry to find first unread.","Geschiedenis laden mislukt. Probeer opnieuw om eerste ongelezen te vinden.")
   UnreadLocation.ATTENTION->unreadWords("Agent needs attention; no unread response.","Agent vraagt aandacht; geen ongelezen antwoordgrens.")
  };status.visibility=if(status.text.isEmpty())View.GONE else View.VISIBLE
 }
}
