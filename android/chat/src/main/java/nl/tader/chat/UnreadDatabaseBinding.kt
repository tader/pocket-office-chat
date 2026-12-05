package nl.tader.chat

import android.content.Context
import java.security.MessageDigest

/** Never re-label a populated legacy database as a different credential/server binding. */
internal object UnreadDatabaseBinding {
 private val guard=Any()
 fun read(context:Context,binding:String,reader:ChatStore,fence:((()->Unit)->Unit)={it()}):Map<String,Int> {
  val key=MessageDigest.getInstance("SHA-256").digest(binding.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt()and 255)}
  val prefs=context.getSharedPreferences("chat-unread-binding",Context.MODE_PRIVATE)
  fence { synchronized(guard) {
   val previous=prefs.getString("owner",null)
   val metadataServer=context.getSharedPreferences("chat-ui",Context.MODE_PRIVATE).getString("metadataServer",null)
   require(metadataServer==null||metadataServer==binding.substringBefore('\u0000')){"Local chat data needs migration"}
   require(previous==key||binding.isNotEmpty()&&!reader.hasStoredChatData()){"Local chat data needs migration"}
   if(previous!=key)check(prefs.edit().putString("owner",key).commit())
  } }
  return reader.unreadCounts()
 }
}
