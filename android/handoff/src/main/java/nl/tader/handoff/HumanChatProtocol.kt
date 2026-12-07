package nl.tader.handoff

import android.content.Context
import android.content.Intent
import android.content.ComponentName
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject

enum class HumanDelivery { NOT_DISPATCHED, REJECTED, UNKNOWN }
class HumanChatFailure(val code:String,val delivery:HumanDelivery):IllegalStateException(code)

/** The entire cross-package surface. No URL, HTTP method, bearer token or provider command. */
object HumanChatProtocol {
 const val VERSION=1
 const val CORE="nl.tader.pocketoffice"
 const val CHAT="nl.tader.pocketoffice.chat"
 const val PERMISSION="nl.tader.pocketoffice.permission.HUMAN_CHAT"
 const val AUTHORITY="nl.tader.pocketoffice.human-chat"
 val URI:Uri=Uri.parse("content://$AUTHORITY")
 const val MAX_BYTES=384*1024
 enum class Operation(val fields:Set<String>) {
  BOOTSTRAP(emptySet()), SOURCES(emptySet()), CONVERSATIONS(setOf("cursor")),
  DISCOVER(setOf("sourceId","cursor")), OPEN(setOf("sourceId","target")),
  HISTORY(setOf("conversationId","threadId","cursor")),
  SEND(setOf("opId","conversationId","text","threadId","replyToId")),
  REACTION_CAPABILITY(setOf("conversationId")),
  REACT(setOf("opId","conversationId","messageId","emoji","remove","threadId")),
  ACTIVE(setOf("clientId","sequence","conversationId","threadId")), STATE(emptySet())
 }
 fun validate(op:Operation,args:JSONObject) {
  require(args.toString().toByteArray(Charsets.UTF_8).size<=MAX_BYTES){"chat_request_too_large"}
  require(args.keys().asSequence().all{it in op.fields}){"chat_unknown_field"}
  for(key in op.fields)if(args.has(key)) {
   val v=args.get(key)
   when(key){
    "sequence"->require(v is Number&&v.toLong()>=0&&v.toDouble()==v.toLong().toDouble())
    "remove"->require(v is Boolean)
    else->require(v is String&&v.length<=when(key){"text"->65536;"cursor"->8192;"target"->1024;else->512}&&!v.contains('\u0000'))
   }
  }
  val required=when(op){
   Operation.DISCOVER->setOf("sourceId");Operation.OPEN->setOf("sourceId","target")
   Operation.HISTORY,Operation.REACTION_CAPABILITY->setOf("conversationId")
   Operation.SEND->setOf("opId","conversationId","text")
   Operation.REACT->setOf("opId","conversationId","messageId","emoji","remove")
   Operation.ACTIVE->setOf("clientId","sequence");else->emptySet()
  }
  require(required.all{args.has(it)&&args.opt(it)!=JSONObject.NULL&&args.opt(it).toString().isNotBlank()}){"chat_missing_field"}
  if(op==Operation.SEND||op==Operation.REACT)java.util.UUID.fromString(args.getString("opId"))
  require(!args.has("threadId")||args.has("conversationId")){"chat_thread_without_conversation"}
 }
 fun verifyCore(context:Context) {
  val pm=context.packageManager
  val info=pm.resolveContentProvider(AUTHORITY,0)?:error("chat_core_missing_or_old")
  require(info.packageName==CORE&&info.exported&&info.readPermission==PERMISSION&&info.writePermission==PERMISSION){"chat_core_invalid"}
  require(pm.checkSignatures(context.packageName,CORE)==PackageManager.SIGNATURE_MATCH){"chat_signature_mismatch"}
 }
 fun call(context:Context,op:Operation,args:JSONObject=JSONObject(),binding:String=""):JSONObject {
  try{verifyCore(context);validate(op,args)}catch(e:Exception){throw HumanChatFailure(e.message?.takeIf{it.startsWith("chat_")}?:"chat_invalid_request",HumanDelivery.NOT_DISPATCHED)}
  val reply=context.contentResolver.call(URI,op.name,null,Bundle().apply{putInt("protocol",VERSION);putString("binding",binding);putString("payload",args.toString())})?:error("chat_core_unavailable")
  check(reply.getInt("protocol")==VERSION){"chat_protocol_mismatch"}
  reply.getString("error")?.let{throw HumanChatFailure(it,runCatching{HumanDelivery.valueOf(reply.getString("delivery").orEmpty())}.getOrDefault(HumanDelivery.UNKNOWN))}
  val raw=reply.getString("payload")?:error("chat_core_invalid_reply")
  check(raw.toByteArray(Charsets.UTF_8).size<=MAX_BYTES){"chat_reply_too_large"}
  return JSONObject(raw)
 }
 fun setupIntent()=Intent().setComponent(ComponentName(CORE,"nl.tader.suite.HumanChatSetupActivity"))
}
