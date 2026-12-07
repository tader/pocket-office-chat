package nl.tader.chat

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import nl.tader.handoff.HumanChatFailure
import nl.tader.handoff.HumanDelivery
import nl.tader.handoff.HumanChatProtocol
import nl.tader.handoff.HumanChatProtocol.Operation
import org.json.JSONObject
import java.util.concurrent.Executors

/** Human-only client. Credentials and all Office/Agent routes stay in Core. */
class ChatTransport(context:Context,private val sendBroker:(Context,Operation,JSONObject,String)->JSONObject={ctx,op,args,binding->HumanChatProtocol.call(ctx,op,args,binding)}) {
 private val context=context.applicationContext
 private val prefs=this.context.getSharedPreferences("chat-server",0)
 private val main=Handler(Looper.getMainLooper())
 private companion object{val worker=Executors.newSingleThreadExecutor();val directoryWorker=Executors.newSingleThreadExecutor();val activeWorker=Executors.newSingleThreadExecutor();val lock=Any()}
 fun url()=prefs.getString("url","").orEmpty()
 fun configured()=activeBinding().isNotEmpty()
 internal fun activeBinding()=prefs.getString("binding","").orEmpty()
 fun matchesBinding(value:String)=activeBinding()==value
 fun bindingKey()=UnreadDatabaseBinding.key(activeBinding())
 fun captureBinding()=bindingKey() to url()
 internal fun withBinding(expected:String,action:()->Unit)=synchronized(lock){check(activeBinding()==expected){"Server changed"};action()}
 fun bootstrap(success:()->Unit,failure:(String)->Unit) {worker.execute{
  try{
   val info=HumanChatProtocol.call(context,Operation.BOOTSTRAP)
   val binding=info.getString("binding");val identity=info.getJSONObject("dataset")
   val dataset=identity.getString("datasetId");val generation=identity.getString("generation")
   java.util.UUID.fromString(dataset);java.util.UUID.fromString(generation)
   synchronized(lock){
    ChatStore(context).use{store->store.bindVerified(binding,dataset,generation)}
    // A crash before this cache commit is recovered by repeating the verified SQLite binding.
    check(prefs.edit().putString("binding",binding).putString("url",info.getString("server")).putString("dataset",dataset).putString("generation",generation).commit())
    ChatStore(context).use{store->UnreadDatabaseBinding.read(context,binding,store)}
   }
   main.post{success()}
  }catch(e:Exception){main.post{failure(message(e))}}
 }}
 private fun message(e:Exception)=when(e.message){
  "chat_core_missing_or_old"->nl.tader.toolkit.UiStyle.label("Install or update Pocket Office Core to connect Chat.","Installeer of werk Pocket Office Core bij om Chat te verbinden.")
  "chat_setup_required"->nl.tader.toolkit.UiStyle.label("Connect Chat through Chat setup.","Verbind Chat via Chat instellen.")
  "chat_signature_mismatch"->nl.tader.toolkit.UiStyle.label("Chat and Core must come from the same trusted publisher.","Chat en Core moeten van dezelfde vertrouwde uitgever zijn.")
  "chat_binding_changed"->nl.tader.toolkit.UiStyle.label("The server binding changed. Open Chat setup.","De serverbinding is gewijzigd. Open Chat instellen.")
  "chat_core_not_configured"->nl.tader.toolkit.UiStyle.label("Configure your server in Pocket Office Core first.","Stel eerst je server in Pocket Office Core in.")
  "chat_local_dataset_conflict"->nl.tader.toolkit.UiStyle.label("Chat data belongs to another dataset. Restore the original Core server, or clear Chat app storage in Android to start fresh.","De Chat-gegevens horen bij een andere dataset. Herstel de oorspronkelijke Core-server of wis de Chat-appopslag in Android om opnieuw te beginnen.")
  "chat_server_update_required"->nl.tader.toolkit.UiStyle.label("Update your Pocket Office server, then reconnect Chat through Core.","Werk je Pocket Office-server bij en verbind Chat daarna opnieuw via Core.")
  "chat_protocol_mismatch"->nl.tader.toolkit.UiStyle.label("Update Chat and Pocket Office Core.","Werk Chat en Pocket Office Core bij.")
  "chat_dataset_needs_review"->nl.tader.toolkit.UiStyle.label("Review the restored or changed server in Core before connecting.","Controleer de herstelde of gewijzigde server in Core voordat je verbindt.")
  "chat_target_not_in_recent_history","chat_thread_target_mismatch"->nl.tader.toolkit.UiStyle.label("This message or thread is outside recent history. Refresh and select it again.","Dit bericht of deze thread staat buiten de recente geschiedenis. Vernieuw en selecteer opnieuw.")
  else->nl.tader.toolkit.UiStyle.label("Chat could not connect. Check the Core server and your source access, then try again.","Chat kon niet verbinden. Controleer de Core-server en je toegang tot de bron en probeer opnieuw.")
 }
 internal fun dispatchBoundResult(expectedKey:String?,value:JSONObject?,error:String?,success:(JSONObject)->Unit,failure:(String)->Unit){if(expectedKey!=null&&expectedKey!=bindingKey())failure("Server changed")else if(value!=null)success(value)else failure(error?:"Verbinding mislukt")}
 data class SendFailure(val code:String,val delivery:HumanDelivery,val display:String){
  val permanent get()=delivery==HumanDelivery.REJECTED||delivery==HumanDelivery.NOT_DISPATCHED&&(code.matches(Regex("server_http_4[0-9]{2}"))&&code !in setOf("server_http_408","server_http_425","server_http_429")||code in setOf("chat_target_not_in_recent_history","chat_thread_target_mismatch","chat_conversation_denied","chat_source_denied","chat_conversation_read_only","chat_source_unavailable","chat_access_revoked","chat_binding_changed","chat_setup_required","chat_invalid_request","chat_request_too_large","chat_missing_field","chat_unknown_field"))
 }
 fun send(body:JSONObject,success:(JSONObject)->Unit,failure:(SendFailure)->Unit){val binding=body.getString("dispatchBinding");val payload=JSONObject(body.toString()).apply{remove("dispatchBinding")};worker.execute{try{val result=sendBroker(context,Operation.SEND,payload,binding);main.post{dispatchSendResult(result,success,failure)}}catch(e:Exception){val known=e as? HumanChatFailure;val outcome=known?.delivery?:HumanDelivery.UNKNOWN;main.post{failure(SendFailure(known?.code?:"chat_connection_failed",outcome,message(e)))}}}}
 internal fun dispatchSendResult(value:JSONObject,success:(JSONObject)->Unit,failure:(SendFailure)->Unit){try{success(value)}catch(e:Exception){failure(SendFailure("chat_receipt_invalid",HumanDelivery.UNKNOWN,message(e)))}}
 fun receiveSourceState(binding:String,state:JSONObject)=synchronized(lock){check(activeBinding()==binding){"chat_binding_changed"};ChatStore(context).use{it.applySources(state.optJSONArray("sources")?:org.json.JSONArray())}}
 fun requestBound(expectedKey:String,path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit)=requestOn(worker,path,body,success,failure,expectedKey)
 fun request(path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit)=requestOn(worker,path,body,success,failure)
 internal fun directory(path:String,success:(JSONObject)->Unit,failure:(String)->Unit)=requestOn(directoryWorker,path,null,success,failure)
 internal fun activeInterest(body:JSONObject,done:(Int,Long)->Unit){activeWorker.execute{try{HumanChatProtocol.call(context,Operation.ACTIVE,body,activeBinding());main.post{done(200,0)}}catch(_:Exception){main.post{done(503,0)}}}}
 private fun requestOn(executor:java.util.concurrent.Executor,path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit,expected:String?=null){
  val binding=activeBinding()
  executor.execute{try{
   check(binding.isNotEmpty()&&(expected==null||expected==bindingKey())){"chat_binding_changed"}
   val (op,args)=humanRequest(path,body)
   val result=HumanChatProtocol.call(context,op,args,binding)
   main.post{if(activeBinding()!=binding)failure("Server changed")else dispatchBoundResult(expected,result,null,success,failure)}
  }catch(e:Exception){main.post{dispatchBoundResult(expected,null,message(e),success,failure)}}}
 }
}

/** Internal compatibility with the existing discovery/history coordinators; paths never cross IPC. */
internal fun humanRequest(path:String,body:JSONObject?):Pair<Operation,JSONObject> {
 val uri=Uri.parse(path);require(uri.scheme==null&&uri.authority==null&&uri.fragment==null)
 val parts=uri.pathSegments
 val args=body?.let{JSONObject(it.toString())}?:JSONObject()
 val op=when {
  parts==listOf("v1","chat","sources")->Operation.SOURCES
  parts==listOf("v1","chat","conversations")->if(body==null)Operation.CONVERSATIONS else Operation.OPEN
  parts==listOf("v1","chat","messages")&&body!=null->Operation.SEND
  parts==listOf("v1","chat","reactions")&&body!=null->Operation.REACT
  parts.size==5&&parts.take(3)==listOf("v1","chat","sources")&&parts[4]=="conversations"->{args.put("sourceId",parts[3]);Operation.DISCOVER}
  parts.size==5&&parts.take(3)==listOf("v1","chat","conversations")&&parts[4] in listOf("messages","reaction-capability")->{args.put("conversationId",parts[3]);if(parts[4]=="messages")Operation.HISTORY else Operation.REACTION_CAPABILITY}
  else->error("chat_operation_not_allowed")
 }
 for(key in uri.queryParameterNames){require(uri.getQueryParameters(key).size==1);args.put(key,uri.getQueryParameter(key))}
 HumanChatProtocol.validate(op,args);return op to args
}
