package nl.tader.chat

data class Conversation(val id:String,val title:String,val source:String,val kind:String,val pinned:Boolean,val collection:String,val connection:String="",val sourceId:String="",val enabled:Boolean=true,val canSend:Boolean=true,val contract:Boolean=false,val conversationKind:String="",val provider:String="")
