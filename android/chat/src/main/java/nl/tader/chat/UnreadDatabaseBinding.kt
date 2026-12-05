package nl.tader.chat

import android.content.Context
import java.security.MessageDigest

/** Never re-label a populated legacy database as a different credential/server binding. */
internal object UnreadDatabaseBinding {
 private val guard=Any()
 private val blocked=java.util.concurrent.ConcurrentHashMap<String,Boolean>()
 private fun scope(context:Context)=context.getDatabasePath("chat.sqlite").absolutePath
 fun isBlocked(context:Context)=blocked[scope(context)]==true
 fun readsReady(context:Context)=blocked.containsKey(scope(context))
 fun block(context:Context,reader:ChatStore){synchronized(guard){
  blocked[scope(context)]=true
  try{val previous=reader.unreadOwner()?:ChatStore.UnreadOwner("");if(!previous.blocked)reader.saveUnreadOwner(previous.copy(blocked=true),false)}finally{reader.unreadBindingChanged()}
 }}
 fun claimEmpty(context:Context,binding:String,reader:ChatStore){synchronized(guard){
  require(binding.isNotEmpty());require(!reader.hasStoredChatData())
  val owner=key(binding);val previous=reader.unreadOwner()
  if(previous?.owner!=owner||previous?.blocked==true||isBlocked(context)){reader.saveUnreadOwner(ChatStore.UnreadOwner(owner),false);blocked[scope(context)]=false;reader.unreadBindingChanged()}
 }}
 fun key(binding:String)=MessageDigest.getInstance("SHA-256").digest(binding.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt()and 255)}
 /** Called only after authenticated capabilities and the local dataset verifier agree. */
 fun authorize(context:Context,binding:String,identity:org.json.JSONObject,review:org.json.JSONObject,reader:ChatStore):Boolean=synchronized(guard){
  require(binding.isNotEmpty()){"Server binding unavailable"}
  val server=binding.substringBefore('\u0000')
  val dataset=identity.getString("datasetId");val generation=identity.getString("generation")
  java.util.UUID.fromString(dataset);java.util.UUID.fromString(generation)
  require(review.has("reviewRequired")&&!review.getBoolean("reviewRequired")){"Dataset requires review"}
  val verified=review.getJSONObject("identity")
  require(verified.getString("datasetId")==dataset&&verified.getString("generation")==generation){"Dataset proof changed"}
  val previous=reader.unreadOwner()
  val meta=context.getSharedPreferences("chat-ui",Context.MODE_PRIVATE).getString("metadataServer",null)
  require(meta==null||meta==server){"Local chat data needs migration"}
  val previousDataset=previous?.dataset;val previousGeneration=previous?.generation
  require(previousDataset==null||previousDataset==dataset){"Different chat dataset"}
  require(previousGeneration==null||previousGeneration==generation){"Restored chat data needs migration"}
  val owner=key(binding)
  if(previous?.owner!=owner&&reader.hasStoredChatData()) {
   require((if(previous?.legacyData==true)previous.legacyServer else meta)==server&&review.optString("previousServer")==server&&(review.optBoolean("previousIdentityVerified")||previousDataset==dataset&&previousGeneration==generation)){"Legacy chat server is not verified"}
  }
  val changed=previous?.owner!=owner||previousDataset!=dataset||previousGeneration!=generation||previous?.blocked==true||isBlocked(context)
  if(changed){reader.saveUnreadOwner(ChatStore.UnreadOwner(owner,dataset,generation),false);blocked[scope(context)]=false;reader.unreadBindingChanged()}
  changed
 }
 fun read(context:Context,binding:String,reader:ChatStore,fence:((()->Unit)->Unit)={it()}):Map<String,Int> {
  val key=key(binding)
  fence { synchronized(guard) {
   val record=reader.unreadOwner()
   if(blocked.putIfAbsent(scope(context),record?.blocked==true)==null)reader.notifyUnreadReady()
   if(record?.blocked==true){if(blocked.put(scope(context),true)!=true)reader.unreadBindingChanged()}
   require(!isBlocked(context)){"Chat dataset needs review"}
   val previous=record?.owner
   val metadataServer=context.getSharedPreferences("chat-ui",Context.MODE_PRIVATE).getString("metadataServer",null)
   require(metadataServer==null||metadataServer==binding.substringBefore('\u0000')){"Local chat data needs migration"}
   require(previous==key||binding.isNotEmpty()&&!reader.hasStoredChatData()){"Local chat data needs migration"}
   if(previous!=key)reader.saveUnreadOwner(ChatStore.UnreadOwner(key))
  } }
  return reader.unreadCounts()
 }
}
