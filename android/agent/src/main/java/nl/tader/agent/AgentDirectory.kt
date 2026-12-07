package nl.tader.agent

import nl.tader.chat.Conversation
import org.json.JSONObject

/** Session discovery belongs to the Agent store; the retired human database is never opened. */
internal fun AgentStore.conversations(binding:String):List<Conversation> = sources(binding).flatMap{s->sessions(s.scope(binding)).map{agentConversation(s,it)}}
internal fun agentConversation(source:AgentSource,row:JSONObject)=Conversation(row.getString("id"),row.optString("title",row.getString("id")),source.label,"agent",false,"",source.connection,source.id,source.enabled,source.canSend,false,"agent",source.providerId)
internal fun agentConversationKey(c:Conversation)=c.provider+"\u0000"+c.sourceId+"\u0000"+c.id

/** Authoritative normalized time only: never substitute fetch time or database row order. */
internal fun agentActivityMillis(session:JSONObject,messages:List<JSONObject>):Long {
 val sessionTime=(session.opt("activityAtMillis") as? Number)?.toLong()?.takeIf{it>0}?:0
 val historyTime=messages.mapNotNull{(it.opt("timestamp") as? Number)?.toDouble()?.takeIf{n->n.isFinite()&&n>0}?.let{n->(n*1000).toLong()}}.maxOrNull()?:0
 return maxOf(sessionTime,historyTime)
}
internal fun AgentStore.activityTimes(binding:String):Map<String,Long> = sources(binding).flatMap{s->sessions(s.scope(binding)).map{row->agentConversationKey(agentConversation(s,row)) to agentActivityMillis(row,history(s.scope(binding),row.getString("id")))}}.toMap()
