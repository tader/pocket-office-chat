package nl.tader.chat

/** Display priority must not hide an independent unread response behind an agent approval. */
internal data class ConversationReadState(val badge:Int,val unread:Boolean?,val attention:Boolean=false)
internal fun conversationReadState(human:Int?,knownHistory:Boolean,agent:Boolean=false,agentBadge:Int?=null,pending:Set<String>?=null):ConversationReadState {
 if(human==null||human==UNREAD_UNKNOWN)return ConversationReadState(UNREAD_UNKNOWN,null)
 val forcedOrMessages=human>0||human == -1
 if(!agent)return ConversationReadState(human,if(forcedOrMessages)true else if(knownHistory)false else null)
 val attention=agentBadge == -2
 val reply=agentBadge == -1||pending?.any{it.startsWith("message:")}==true
 val unread=when {forcedOrMessages||reply->true;agentBadge==null||attention&&pending==null->null;else->false}
 val badge=if(attention)-2 else if(human!=0)human else agentBadge?:UNREAD_UNKNOWN
 return ConversationReadState(badge,unread,attention)
}

/** Shared predicates for snapshots; unknown is never treated as read or unread. */
internal enum class ConversationFilter {
 ALL, UNREAD, ATTENTION, READ;
 fun includes(state:ConversationReadState):Boolean=when(this){ALL->true;UNREAD->state.unread==true;ATTENTION->state.attention;READ->state.unread==false&&!state.attention}
 fun includes(count:Int?):Boolean=includes(ConversationReadState(count?:UNREAD_UNKNOWN,when(count){null,UNREAD_UNKNOWN->null;-2,0->false;else->count>0||count == -1},count == -2))
}

/** Stable published directory order, includes unopened chats and never reads the database. */
internal fun nextUnreadConversation(rows:List<Conversation>,active:String,state:(Conversation)->ConversationReadState):String? {
 if(rows.isEmpty())return null
 val start=rows.indexOfFirst{it.id==active}
 for(step in 1..rows.size){val c=rows[(start+step)%rows.size];if(c.id!=active&&ConversationFilter.UNREAD.includes(state(c)))return c.id}
 return null
}
