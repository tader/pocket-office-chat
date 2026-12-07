package nl.tader.humanchat

import android.app.Instrumentation
import android.content.Intent
import android.os.Bundle
import nl.tader.chat.ChatStore
import nl.tader.handoff.HumanChatProtocol
import nl.tader.handoff.HumanChatProtocol.Operation
import org.json.JSONObject

/** Exact-package, synthetic native IPC/isolation checks; no provider credentials or live data. */
class ChatNativeChecks:Instrumentation() {
 private var phase="before-consent"
 override fun onCreate(arguments:Bundle?){super.onCreate(arguments);phase=arguments?.getString("phase")?:phase;start()}
 override fun onStart(){val result=Bundle();try{
  val ctx=targetContext;check(ctx.packageName==HumanChatProtocol.CHAT)
  if(phase in setOf("before-consent","show-setup")){
   if(phase=="before-consent")try{HumanChatProtocol.call(ctx,Operation.BOOTSTRAP);error("Consent was bypassed")}catch(e:IllegalStateException){check(e.message=="chat_setup_required")}
   val activity=startActivitySync(Intent(ctx,MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
   runOnMainSync{activity.startActivityForResult(HumanChatProtocol.setupIntent(),7142)}
   result.putString("result","Consent required; Core consent surface opened");finish(-1,result);return
  }
  if(phase=="fault-seed"){
   check(HumanChatProtocol.call(ctx,Operation.BOOTSTRAP).getString("server")=="http://127.0.0.1:18881")
   ChatStore(ctx).use{store->check(store.conversation("human-one")!=null);store.queue("human-one","Native crash-window reply",reply="1",op="8f0fc3fa-24ef-428e-8255-c68b30a8da15");store.queue("human-one","Native later independent send",op="c5838391-9a75-41d9-b2a4-467c06c0e0b0")}
   result.putString("result","Queued two fresh synthetic operations for the controlled receipt-window check");finish(-1,result);return
  }
  if(phase in setOf("outbox-before-restart","outbox-after-restart")){
   val queued="e4802918-cbaf-47f6-a6f1-b688ef705277";val uncertain="f460d11c-d5db-4ab7-9c3e-10700aba6a81"
   if(phase=="outbox-before-restart")ctx.deleteDatabase("native-restart-outbox.sqlite")
   ChatStore(ctx,"native-restart-outbox.sqlite").use{store->
    if(phase=="outbox-after-restart")store.recoverDispatches()
    if(phase=="outbox-before-restart"){store.put("restart-fixture","Synthetic restart","Fixture","human");store.queue("restart-fixture","Queued across process death",op=queued);store.queue("restart-fixture","Uncertain across process death",op=uncertain);check(store.reserveDispatch(uncertain,ctx.getSharedPreferences("chat-server",0).getString("binding","").orEmpty()))}
    check(store.pending().single().getString("opId")==queued)
    check(store.messages("restart-fixture").single{it.getString("id")==uncertain}.getString("state")==if(phase=="outbox-before-restart")"sending"else"uncertain")
   }
   result.putString("result","PASS: durable operation identity and uncertain exclusion across a fresh instrumentation process");finish(-1,result);return
  }
  if(phase=="after-update"){ChatStore(ctx).use{check(it.draft("human-one")==("A new local draft" to 7));check(it.messages("human-one").isNotEmpty())};result.putString("result","PASS: independent Chat update retained its new draft, cursor and history while Core stayed fixed");finish(-1,result);return}
  val ready=java.util.concurrent.CountDownLatch(1);var setupError:String?=null
  nl.tader.chat.ChatTransport(ctx).bootstrap({ready.countDown()},{setupError=it;ready.countDown()})
  check(ready.await(15,java.util.concurrent.TimeUnit.SECONDS)&&setupError==null){setupError?:"Bootstrap timed out"}
  val info=HumanChatProtocol.call(ctx,Operation.BOOTSTRAP);val binding=info.getString("binding")
  check(info.getString("server")=="http://127.0.0.1:18881"){"Native write checks require the isolated synthetic server"}
  check(!info.toString().contains("synthetic-chat-fixture-token"))
  val sources=HumanChatProtocol.call(ctx,Operation.SOURCES,binding=binding).getJSONArray("sources")
  check(sources.length()==1&&sources.getJSONObject(0).getString("kind")=="human")
  val conversations=HumanChatProtocol.call(ctx,Operation.CONVERSATIONS,binding=binding).getJSONArray("conversations")
  check(conversations.length()==2&&(0 until conversations.length()).all{conversations.getJSONObject(it).getString("kind")=="human"})
  try{HumanChatProtocol.call(ctx,Operation.HISTORY,JSONObject().put("conversationId","agent-session"),binding);error("Agent was exposed")}catch(e:IllegalStateException){check(e.message=="chat_conversation_denied")}
  try{HumanChatProtocol.call(ctx,Operation.HISTORY,JSONObject().put("conversationId","human-one").put("threadId","foreign-thread"),binding);error("Foreign thread accepted")}catch(e:IllegalStateException){check(e.message=="chat_target_not_in_recent_history")}
  val op="b704227b-7f64-4840-947a-ad7f26ad08f3";val send=JSONObject().put("opId",op).put("conversationId","human-one").put("text","Synthetic native send")
  repeat(2){val receipt=HumanChatProtocol.call(ctx,Operation.SEND,send,binding);check(receipt.getString("opId")==op&&receipt.getString("status")=="accepted")}
  try{HumanChatProtocol.call(ctx,Operation.CONVERSATIONS,binding="stale-binding");error("Stale binding accepted")}catch(e:IllegalStateException){check(e.message=="chat_binding_changed")}
  val history=HumanChatProtocol.call(ctx,Operation.HISTORY,JSONObject().put("conversationId","human-one"),binding).getJSONArray("messages")
  ChatStore(ctx).use{store->store.putAll(conversations);store.receive("human-one",history);store.saveDraft("human-one","A new local draft",7)}
  check(!ctx.getSharedPreferences("chat-server",0).contains("token"))
  ctx.getSharedPreferences("chat-ui",0).edit().putString("tabs","[\"human-one\",\"human-two\"]").putString("active","human-one").commit()
  result.putString("result","PASS: exact package, consent, human isolation, thread validation, stable send receipt, binding fence and no broad credential");finish(-1,result)
 }catch(e:Exception){result.putString("error",e.toString());finish(1,result)}}
}
