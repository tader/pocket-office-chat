package nl.tader.chat

import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import org.json.JSONObject

/** Bound retained transcripts; update only changed rows instead of rebuilding 100 bubbles. */
internal class ChatMessageViews(private val context:Context,private val onReact:((JSONObject)->Unit)?=null,private val onReactionDetails:((org.json.JSONArray)->Unit)?=null){
 private data class Row(val value:JSONObject,val view:View)
 private class Transcript(val view:LinearLayout,var messages:List<JSONObject>?,var query:String,var direct:Boolean=false){var rows=mapOf<String,Row>();var unread:String?=null;val divider=unreadDivider(view.context)}
 private val cache=object:LinkedHashMap<String,Transcript>(8,.75f,true){override fun removeEldestEntry(entry:MutableMap.MutableEntry<String,Transcript>?)=size>8}
 fun content(id:String,messages:List<JSONObject>,query:String,direct:Boolean=false,unread:String?=null):LinearLayout{
  val t=cache.getOrPut(id){Transcript(LinearLayout(context).apply{orientation=LinearLayout.VERTICAL},null,query,direct)}
  if(t.messages===messages&&t.query==query&&t.direct==direct&&t.unread==unread)return t.view
  if(t.direct!=direct){t.rows=emptyMap();t.direct=direct}
  val next=mutableMapOf<String,Row>()
  var position=0
  (t.divider.parent as? ViewGroup)?.removeView(t.divider)
  messages.filter{query.isEmpty()||it.optString("text").contains(query,true)}.forEach{m->
   if(m.optString("id")==unread&&query.isEmpty()){t.view.addView(t.divider,position);position++}
   val n=position++
   val key=m.getString("id");val old=t.rows[key]
   val row=if(old!=null&&same(old.value,m))old else Row(m,chatBubble(context,m,direct,onReactionDetails))
   if(onReact!=null&&m.optString("remoteId").isNotEmpty())row.view.setOnLongClickListener{onReact.invoke(m);true}
   if(t.view.getChildAt(n)!==row.view){(row.view.parent as? ViewGroup)?.removeView(row.view);t.view.addView(row.view,n)}
   next[key]=row
  }
  while(t.view.childCount>position)t.view.removeViewAt(t.view.childCount-1)
  t.rows=next;t.messages=messages;t.query=query;t.unread=unread;return t.view
 }
 fun unreadMarker(scope:String,id:String):View?=cache[scope]?.takeIf{it.unread==id&&it.query.isEmpty()}?.divider
 fun message(scope:String,id:String):View?=cache[scope]?.rows?.get(id)?.view
 private fun same(a:JSONObject,b:JSONObject)=a.opt("id")==b.opt("id")&&a.opt("text")==b.opt("text")&&a.opt("state")==b.opt("state")&&a.opt("isOwn")==b.opt("isOwn")&&a.opt("uiPlaceholder")==b.opt("uiPlaceholder")&&a.opt("uiStatus")==b.opt("uiStatus")&&a.opt("created")==b.opt("created")&&a.opt("reactions")==b.opt("reactions")
}
