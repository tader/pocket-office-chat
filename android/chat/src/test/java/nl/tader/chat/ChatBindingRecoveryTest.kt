package nl.tader.chat

import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ChatBindingRecoveryTest {
 private val context get()=RuntimeEnvironment.getApplication() as android.content.Context
 private val dataset="b106ad1c-f756-4cc7-937b-1ecb7ea80873"
 private val generation="d579e407-01f7-44b9-848e-4e16ddf0c95d"
 private fun binding(value:String){context.getSharedPreferences("chat-server",0).edit().putString("binding",value).commit()}
 @Test fun explicitSameDatasetReauthorizationRetainsDraftAndFencesOldQueuedOperations(){
  ChatStore(context,"binding-recovery.sqlite").use{store->store.bindVerified("first",dataset,generation);binding("first");store.put("c","Conversation","Fixture","human");val old=store.queue("c","Old queued text");store.saveDraft("c","New local draft",4);assertEquals(old,store.pending().single().getString("opId"))
   store.bindVerified("rotated",dataset,generation);binding("rotated");assertTrue(store.pending().isEmpty());assertEquals("blocked",store.messages("c").single().getString("state"));assertEquals("New local draft" to 4,store.draft("c"));val next=store.queue("c","New authorized operation");assertEquals(next,store.pending().single().getString("opId"));assertNotEquals(old,next)
  }
 }
 @Test fun interruptedPreferenceCommitIsRestartableWithoutReplayingOldQueue(){
  val name="interrupted-binding.sqlite";var op=""
  ChatStore(context,name).use{it.bindVerified("old",dataset,generation);binding("old");it.put("c","Conversation","Fixture","human");op=it.queue("c","Retain this operation");it.bindVerified("new",dataset,generation)}
  ChatStore(context,name).use{it.bindVerified("new",dataset,generation);binding("new");assertTrue(it.pending().isEmpty());assertEquals(op,it.messages("c").single().getString("id"));assertEquals(UnreadDatabaseBinding.key("new"),it.unreadOwner()?.owner)}
 }
 @Test fun restoredDatasetCannotRelabelOwnedHumanHistory(){ChatStore(context,"restore-fence.sqlite").use{store->store.bindVerified("one",dataset,generation);binding("one");store.put("c","Conversation","Fixture","human");store.saveDraft("c","Retained",2);try{store.bindVerified("two",dataset,"e7368e08-c7bd-46f8-b1ef-43f3a90f60e2");fail()}catch(_:IllegalArgumentException){};assertEquals(UnreadDatabaseBinding.key("one"),store.unreadOwner()?.owner);assertEquals("Retained" to 2,store.draft("c"))}}
 @Test fun unknownPopulatedStoreIsNotAdopted(){ChatStore(context,"unknown-owner.sqlite").use{it.put("c","Conversation","Fixture","human");try{it.bindVerified("new",dataset,generation);fail()}catch(_:IllegalArgumentException){};assertNull(it.unreadOwner())}}
 @Test fun refusedOrUncertainSendDoesNotBlockLaterQueuedMessages(){ChatStore(context,"refused-outbox.sqlite").use{store->binding("fixture");store.put("c","Conversation","Fixture","human");val refused=store.queue("c","Out of window","thread","old-reply");val next=store.queue("c","Independent message");store.state(refused,"rejected",uiStatus="chat_thread_target_mismatch");assertEquals(next,store.pending().single().getString("opId"));store.state(refused,"uncertain");assertEquals(next,store.pending().single().getString("opId"))}}
 @Test fun invalidReceiptBecomesUncertainInsteadOfCrashingTheUi(){var outcome:ChatTransport.SendFailure?=null;ChatTransport(context).dispatchSendResult(org.json.JSONObject(),{require(it.has("opId"))},{outcome=it});assertEquals(nl.tader.handoff.HumanDelivery.UNKNOWN,outcome?.delivery);assertFalse(outcome!!.permanent)}
 @Test fun dequeuedOperationKeepsItsBindingWhenReauthorizationWinsBeforeIpc(){
  val name="dequeue-binding-race.sqlite";var snapshot=org.json.JSONObject()
  ChatStore(context,name).use{store->store.bindVerified("old",dataset,generation);binding("old");store.put("c","Conversation","Fixture","human");store.queue("c","Old authority");snapshot=store.pending().single();store.bindVerified("new",dataset,generation);binding("new")}
  val called=java.util.concurrent.CountDownLatch(1);var actual="";var accepted=0
  val transport=ChatTransport(context){_,_,payload,expected->actual=expected;if(expected=="new")accepted++;assertFalse(payload.has("dispatchBinding"));called.countDown();throw nl.tader.handoff.HumanChatFailure("chat_binding_changed",nl.tader.handoff.HumanDelivery.NOT_DISPATCHED)}
  transport.send(snapshot,{fail("Accepted old queued authority")},{})
  assertTrue(called.await(5,java.util.concurrent.TimeUnit.SECONDS));assertEquals("old",actual);assertEquals(0,accepted)
 }

 @Test fun onlyPredispatchClientRefusalsArePermanent(){
  val refusal=ChatTransport.SendFailure("server_http_400",nl.tader.handoff.HumanDelivery.NOT_DISPATCHED,"Refused");assertTrue(refusal.permanent)
  assertFalse(refusal.copy(delivery=nl.tader.handoff.HumanDelivery.UNKNOWN).permanent)
  assertFalse(refusal.copy(code="server_http_429").permanent)
 }

 @Test fun processLossAfterPossibleDispatchNeverRevalidatesAnAgedReplyAsANewQueuedSend(){
  val name="possible-dispatch.sqlite";var sent="";var later=""
  ChatStore(context,name).use{store->store.bindVerified("same",dataset,generation);binding("same");store.put("c","Conversation","Fixture","human");sent=store.queue("c","Possibly accepted reply","old-thread","old-parent");later=store.queue("c","Later independent send");assertTrue(store.reserveDispatch(sent,"same"));assertFalse(store.reserveDispatch(sent,"same"))}
  ChatStore(context,name).use{store->store.recoverDispatches();assertEquals(later,store.pending().single().getString("opId"));assertEquals("uncertain",store.messages("c").single{it.getString("id")==sent}.getString("state"))}
 }

}
