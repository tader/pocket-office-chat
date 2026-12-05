package nl.tader.chat

import org.json.JSONObject
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class DatasetBindingLeaseTest {
 private val context get()=RuntimeEnvironment.getApplication() as android.content.Context
 private fun configureFixture(server:String){context.getSharedPreferences("chat-server",0).edit().putString("url",server).putString("token","encrypted-fixture").putString("iv","iv-fixture").commit()}
 @Test fun queuedNativeVerificationPreventsConfigurationChangeUntilReleased(){
  configureFixture("https://one.example");val transport=ChatTransport(context);val binding=transport.captureBinding();var release:(()->Unit)?=null
  transport.verifyDatasetBinding(binding.first,{release=it},{fail(it)})
  try{transport.configure("https://one.example","");fail("Configuration changed during native verification")}catch(_:IllegalStateException){}
  assertEquals(binding,transport.captureBinding());release!!.invoke();release!!.invoke()
  transport.configure("https://one.example","");assertEquals(binding,transport.captureBinding())
 }
 @Test fun staleRequestCannotStartNativeVerification(){
  configureFixture("https://one.example");val transport=ChatTransport(context);val old=transport.bindingKey();configureFixture("https://two.example")
  var started=false;var failure="";transport.verifyDatasetBinding(old,{started=true;it()},{failure=it})
  assertFalse(started);assertEquals("Server changed",failure)
 }
 @Test fun delayedSuccessAndFailureAreDiscardedAfterReconfiguration(){
  configureFixture("https://one.example");val transport=ChatTransport(context);val old=transport.bindingKey();configureFixture("https://two.example")
  var applied=0;val errors=mutableListOf<String>()
  transport.dispatchBoundResult(old,JSONObject().put("dataset","old"),null,{applied++},{errors.add(it)})
  transport.dispatchBoundResult(old,null,"Serverfout 401",{applied++},{errors.add(it)})
  assertEquals(0,applied);assertEquals(listOf("Server changed","Server changed"),errors)
 }
 @Test fun exceptionReleasesVerificationLease(){
  configureFixture("https://one.example");val transport=ChatTransport(context);var failed=false
  transport.verifyDatasetBinding(transport.bindingKey(),{throw IllegalStateException("fixture")},{failed=true})
  assertTrue(failed);transport.configure("https://one.example","")
 }
 @Test fun initialConfigurationOwnsOnlyAnEmptyChatStore(){
  configureFixture("https://one.example");val transport=ChatTransport(context);transport.configure("https://one.example","")
  ChatStore(context).use{store->assertEquals(transport.bindingKey(),store.unreadOwner()?.owner);store.receive("new",org.json.JSONArray().put(JSONObject().put("id","row").put("text","New").put("created",1)));assertEquals(1,UnreadDatabaseBinding.read(context,transport.activeBinding(),store)["new"])}
 }
 @Test fun configuringAnExistingUnownedStoreDoesNotAdoptItsHistory(){
  ChatStore(context).use{it.receive("old",org.json.JSONArray().put(JSONObject().put("id","row").put("text","Private").put("created",1)))}
  configureFixture("https://one.example");ChatTransport(context).configure("https://one.example","")
  ChatStore(context).use{assertNull(it.unreadOwner());assertTrue(it.hasStoredChatData())}
 }

}
