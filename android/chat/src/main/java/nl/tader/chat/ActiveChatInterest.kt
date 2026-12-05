package nl.tader.chat

import org.json.JSONObject
import java.util.UUID

/** One visible target per client; the server owns capabilities, read cost and leases.
 * All calls and callbacks run on the owner/UI thread. Network work is injected and
 * must have a finite timeout. This controller never reads or sends provider data.
 */
internal class ActiveChatInterest(
 private val schedule:(Long,()->Unit)->(()->Unit),
 private val request:(JSONObject,(Int,Long)->Unit)->Unit,
 private val clientId:String=UUID.randomUUID().toString()
){
 data class Target(val conversationId:String,val threadId:String="")
 private var target:Target?=null
 private var binding=""
 private var sequence=0L
 private var epoch=0L
 private var busy=false
 private var dirty=false
 private var blocked=false
 private var retrying=false
 private var failures=0
 private var cancelTimer:(()->Unit)?=null

 /** A binding change invalidates callbacks and auth pauses. Hiding a tab does not. */
 fun update(next:Target?,serverBinding:String){
  if(binding!=serverBinding){binding=serverBinding;epoch++;blocked=false;retrying=false;failures=0;busy=false;cancelTimer?.invoke();cancelTimer=null;target=null;dirty=false}
  val safe=next?.takeIf{binding.isNotEmpty()}
  if(target==safe)return
  target=safe;dirty=true;cancelTimer?.invoke();cancelTimer=null
  // Explicit release/replacement is sent even during a retry deadline. A release
  // never renews provider activity; the server preserves its own read deadlines.
  retrying=false;pump()
 }
 private fun later(delay:Long){
  cancelTimer?.invoke();cancelTimer=schedule(delay){cancelTimer=null;retrying=false;if(target!=null){dirty=true;pump()}}
 }
 private fun pump(){
  if(busy||blocked||retrying||!dirty||binding.isEmpty())return
  busy=true;dirty=false
  val current=epoch;val sent=target
  val body=JSONObject().put("clientId",clientId).put("sequence",++sequence)
  sent?.let{body.put("conversationId",it.conversationId);if(it.threadId.isNotEmpty())body.put("threadId",it.threadId)}
  request(body){status,retryAfter->
   if(epoch==current){
    busy=false
    when{
     status==401||status==403||status==404||status==501->{blocked=true;cancelTimer?.invoke();cancelTimer=null}
     status in 200..299->{failures=0;if(dirty)pump()else if(target!=null)later(10_000)}
     else->{failures=(failures+1).coerceAtMost(6);if(dirty)pump()else if(target!=null){retrying=true;later(maxOf(retryAfter.coerceIn(0,86_400_000),(1000L shl failures).coerceAtMost(60_000)))}}
    }
   }
  }
 }
}
