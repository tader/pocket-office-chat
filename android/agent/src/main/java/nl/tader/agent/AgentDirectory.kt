package nl.tader.agent

import nl.tader.chat.Conversation
import org.json.JSONObject

/** Session discovery belongs to the Agent store; the retired human database is never opened. */
internal fun AgentStore.conversations(binding:String):List<Conversation> = sources(binding).flatMap{s->sessions(s.scope(binding)).map{agentConversation(s,it)}}
internal fun agentConversation(source:AgentSource,row:JSONObject)=Conversation(row.getString("id"),row.optString("title",row.getString("id")),source.label,"agent",false,"",source.connection,source.id,source.enabled,source.canSend,false,"agent",source.providerId)
internal fun agentConversationKey(c:Conversation)=c.provider+"\u0000"+c.sourceId+"\u0000"+c.id
