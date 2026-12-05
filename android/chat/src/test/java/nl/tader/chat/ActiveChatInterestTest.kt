package nl.tader.chat

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ActiveChatInterestTest{
 private class Harness{
  var time=0L
  data class Timer(val at:Long,val action:()->Unit,var cancelled:Boolean=false)
  val timers=mutableListOf<Timer>()
  val sent=mutableListOf<JSONObject>()
  val replies=mutableListOf<(Int,Long)->Unit>()
  val controller=ActiveChatInterest({delay,action->val t=Timer(time+delay,action);timers+=t;{t.cancelled=true}}, {body,reply->sent+=body;replies+=reply},"00000000-0000-4000-a000-000000000001")
  fun reply(code:Int=200,retry:Long=0){replies.removeAt(0)(code,retry)}
  fun advance(ms:Long){val end=time+ms;while(true){val t=timers.filter{!it.cancelled&&it.at<=end}.minByOrNull{it.at}?:break;timers.remove(t);time=t.at;t.action()};time=end}
  fun show(id:String="one",thread:String="")=controller.update(ActiveChatInterest.Target(id,thread),"server/credential-revision")
  fun hide()=controller.update(null,"server/credential-revision")
 }
 @Test fun visibleTargetRenewsAndHidingStopsAllFutureRenewals(){
  val h=Harness();h.show();assertEquals(1,h.sent.size);h.reply();h.advance(9999);assertEquals(1,h.sent.size);h.advance(1);assertEquals(2,h.sent.size);h.reply()
  h.hide();assertFalse(h.sent.last().has("conversationId"));h.reply();h.advance(60_000);assertEquals(3,h.sent.size)
 }
 @Test fun rapidTabThreadChangesReplaceThePendingIntentWithoutOverlappingRequests(){
  val h=Harness();h.show();h.show("two");h.show("two","exact/thread");assertEquals(1,h.sent.size);h.reply()
  assertEquals(2,h.sent.size);assertEquals("two",h.sent.last().getString("conversationId"));assertEquals("exact/thread",h.sent.last().getString("threadId"));assertEquals(2,h.sent.last().getLong("sequence"))
  h.hide();h.reply();assertEquals(3,h.sent.size);assertFalse(h.sent.last().has("conversationId"));h.reply();h.advance(60_000);assertEquals(3,h.sent.size)
 }
 @Test fun authAndUnsupportedServersPauseUntilCredentialsOrServerChange(){
  for(code in listOf(401,403,404,501)){
   val h=Harness();h.show();h.reply(code);h.advance(120_000);h.hide();h.show();assertEquals(1,h.sent.size)
   h.controller.update(ActiveChatInterest.Target("one"),"new server/credentials");assertEquals(2,h.sent.size)
  }
 }
 @Test fun errorsBackOffWithoutCatchupOrOverlapAndReleasesStillGoOut(){
  val h=Harness();h.show();h.reply(429,120_000);h.advance(119_999);assertEquals(1,h.sent.size);h.advance(1);assertEquals(2,h.sent.size)
  h.advance(300_000);assertEquals(2,h.sent.size);h.hide();assertEquals(2,h.sent.size);h.reply(503);assertEquals(3,h.sent.size);h.reply();h.advance(300_000);assertEquals(3,h.sent.size)
 }
 @Test fun oldBindingCallbacksCannotRenewNewServerOrBlockIt(){
  val h=Harness();h.show();h.controller.update(ActiveChatInterest.Target("new"),"new server");assertEquals(2,h.sent.size)
  h.reply(401);h.reply();h.advance(10_000);assertEquals(3,h.sent.size);assertEquals("new",h.sent.last().getString("conversationId"))
 }
 @Test fun repeatedRenderDoesNotSendMoreInterestsOrUseProviderLabels(){
  val h=Harness();repeat(100){h.show()};assertEquals(1,h.sent.size);h.reply();repeat(100){h.show()};h.advance(10_000);assertEquals(2,h.sent.size)
  assertEquals(setOf("clientId","sequence","conversationId"),h.sent.first().keys().asSequence().toSet())
 }
}
