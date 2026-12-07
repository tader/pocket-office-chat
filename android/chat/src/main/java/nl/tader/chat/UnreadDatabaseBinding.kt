package nl.tader.chat

import android.content.Context
import java.security.MessageDigest

/** The human package starts fresh. Only authenticated Core bootstrap may bind its local store. */
internal object UnreadDatabaseBinding {
 private val guard=Any()
 private val blocked=java.util.concurrent.ConcurrentHashMap<String,Boolean>()
 private fun scope(context:Context)=context.getDatabasePath("chat.sqlite").absolutePath
 fun isBlocked(context:Context)=blocked[scope(context)]==true
 fun readsReady(context:Context)=blocked.containsKey(scope(context))
 fun block(context:Context,reader:ChatStore){synchronized(guard){blocked[scope(context)]=true;try{val old=reader.unreadOwner()?:ChatStore.UnreadOwner("");reader.saveUnreadOwner(old.copy(blocked=true),false)}finally{reader.unreadBindingChanged()}}}
 fun key(binding:String)=MessageDigest.getInstance("SHA-256").digest(binding.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt()and 255)}
 fun read(context:Context,binding:String,reader:ChatStore,fence:((()->Unit)->Unit)={it()}):Map<String,Int> {
  fence{synchronized(guard){
   val record=reader.unreadOwner()
   if(blocked.putIfAbsent(scope(context),record?.blocked==true)==null)reader.notifyUnreadReady()
   require(!isBlocked(context)&&record?.blocked!=true){"Chat dataset needs review"}
   require(record?.owner==key(binding)||binding.isNotEmpty()&&!reader.hasStoredChatData()){"Chat dataset needs review"}
   if(record?.owner!=key(binding))reader.saveUnreadOwner(ChatStore.UnreadOwner(key(binding)))
  }}
  return reader.unreadCounts()
 }
}
