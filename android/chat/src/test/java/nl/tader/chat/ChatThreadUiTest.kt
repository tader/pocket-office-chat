package nl.tader.chat

import android.app.AlertDialog
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.*
import nl.tader.toolkit.*
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27],qualifiers="land-xhdpi")
class ChatThreadUiTest{
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 @Test fun channelReplyUsesItsRootAndKeepsTheMainDraft(){
  LiveUpdates.active=false;LiveUpdates.ready=false
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get()
  val store=ChatStore(activity);val id="b4d6df60-d802-4edb-8532-a8824bb0d953"
  store.put(JSONObject().put("id",id).put("title","Channel").put("sourceLabel","Messaging").put("kind","human").put("contract",true).put("conversationKind","channel"))
  store.receive(id,JSONArray().put(JSONObject().put("id","12345").put("text","Root message").put("created",1)))
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put(id).toString()).putString("active",id).commit()
  activity.open(ChatApp());Shadows.shadowOf(Looper.getMainLooper()).idle()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  fun invoke(name:String){workspace.javaClass.getDeclaredMethod(name).apply{isAccessible=true}.invoke(workspace)}
  val input=all(activity.window.decorView).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")};input.setText("Main draft")
  invoke("reply");val dialog=PopupRegistry.active().last() as AlertDialog
  dialog.listView.performItemClick(dialog.listView.getChildAt(0),0,0)
  assertEquals("",input.text.toString());input.setText("Thread reply");invoke("send")
  assertTrue(all(activity.window.decorView).filterIsInstance<TextView>().any{it.text.toString().contains("Thread reply")})
  val storage=workspace.javaClass.getDeclaredField("storage").apply{isAccessible=true}.get(null) as java.util.concurrent.ExecutorService;storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()
  val pending=store.pending().single();assertEquals("12345",pending.getString("threadId"));assertEquals("12345",pending.getString("replyToId"));assertEquals("Thread reply",pending.getString("text"))
  invoke("leaveThread");assertEquals("Main draft",input.text.toString())
  PopupRegistry.active().forEach{it.dismiss()};activity.finish();Shadows.shadowOf(Looper.getMainLooper()).idle();(workspace.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(workspace) as ChatStore).close();store.close()
 }
 @Test fun outboxScanDoesNotBlockTheComposerOrStartDuplicateScans(){
  LiveUpdates.active=false;LiveUpdates.ready=false;val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();val store=ChatStore(activity);val id="scan-fixture";store.put(id,"Fixture","Local","human");activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put(id).toString()).putString("active",id).commit();activity.open(ChatApp());Shadows.shadowOf(Looper.getMainLooper()).idle()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};val storage=workspace.javaClass.getDeclaredField("storage").apply{isAccessible=true}.get(null) as java.util.concurrent.ExecutorService;val flush=workspace.javaClass.getDeclaredMethod("flush").apply{isAccessible=true};val loading=workspace.javaClass.getDeclaredField("outboxLoading").apply{isAccessible=true};val gate=java.util.concurrent.CountDownLatch(1);storage.execute{gate.await()}
  try{activity.getSharedPreferences("chat-server",0).edit().putString("url","https://fixture.invalid").putString("binding","fixture-binding").putString("iv","fixture").commit();LiveUpdates.active=true;LiveUpdates.ready=true
   flush.invoke(workspace);assertEquals(true,loading.get(workspace));flush.invoke(workspace);assertEquals(true,loading.get(workspace));val input=all(activity.window.decorView).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")};input.setText("Usable while scanning");assertEquals("Usable while scanning",input.text.toString());gate.countDown();storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals(false,loading.get(workspace))
  }finally{gate.countDown();LiveUpdates.active=false;LiveUpdates.ready=false;activity.getSharedPreferences("chat-server",0).edit().clear().commit();PopupRegistry.active().forEach{it.dismiss()};activity.finish();Shadows.shadowOf(Looper.getMainLooper()).idle();storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);(workspace.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(workspace) as ChatStore).close();store.close()}
 }
 @Test fun receiptStorageRunsInBackgroundAndRetriesWithoutResending(){
  LiveUpdates.active=false;LiveUpdates.ready=false;val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();val store=ChatStore(activity);val id="receipt-fixture";store.put(id,"Fixture","Local","human");val op=store.queue(id,"Queued message")
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put(id).toString()).putString("active",id).commit();activity.open(ChatApp());Shadows.shadowOf(Looper.getMainLooper()).idle()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};val storage=workspace.javaClass.getDeclaredField("storage").apply{isAccessible=true}.get(null) as java.util.concurrent.ExecutorService;val record=workspace.javaClass.getDeclaredMethod("recordReceipt",String::class.java,String::class.java,String::class.java).apply{isAccessible=true};val retry=workspace.javaClass.getDeclaredMethod("persistReceipt",String::class.java).apply{isAccessible=true}
  val gate=java.util.concurrent.CountDownLatch(1);storage.execute{gate.await()};try{
   store.writableDatabase.execSQL("CREATE TRIGGER fail_receipt BEFORE UPDATE OF state ON messages WHEN NEW.state='accepted' BEGIN SELECT RAISE(ABORT,'temporary failure'); END")
   record.invoke(workspace,op,"accepted","remote-id");val input=all(activity.window.decorView).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")};input.setText("Still responsive");assertEquals("Still responsive",input.text.toString());assertEquals(op,store.pending().single().getString("opId"))
   gate.countDown();storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()
   @Suppress("UNCHECKED_CAST") val inFlight=workspace.javaClass.getDeclaredField("inFlight").apply{isAccessible=true}.get(workspace) as Set<String>;assertTrue("An unpersisted receipt must block resending",op in inFlight);assertEquals(op,store.pending().single().getString("opId"))
   store.writableDatabase.execSQL("DROP TRIGGER fail_receipt");retry.invoke(workspace,op);storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue(store.pending().isEmpty());assertEquals("accepted",store.messages(id).single().getString("state"));assertFalse(op in inFlight)
  }finally{gate.countDown();PopupRegistry.active().forEach{it.dismiss()};activity.finish();Shadows.shadowOf(Looper.getMainLooper()).idle();storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);(workspace.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(workspace) as ChatStore).close();store.close()}
 }
 @Test fun failedDraftSaveCanRetryAfterSwitchingConversationsWithoutEditingAgain(){
  LiveUpdates.active=false;LiveUpdates.ready=false;val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();val store=ChatStore(activity);val a="retry-a";val b="retry-b"
  store.put(a,"A","Fixture","human");store.put(b,"B","Fixture","human");activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put(a).put(b).toString()).putString("active",a).commit();activity.open(ChatApp());Shadows.shadowOf(Looper.getMainLooper()).idle()
  val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};val storage=workspace.javaClass.getDeclaredField("storage").apply{isAccessible=true}.get(null) as java.util.concurrent.ExecutorService;val persist=workspace.javaClass.getDeclaredMethod("persistDraft").apply{isAccessible=true};val activate=workspace.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true}
  val gate=java.util.concurrent.CountDownLatch(1);storage.execute{gate.await()};try{
   store.writableDatabase.execSQL("CREATE TRIGGER fail_retry_a BEFORE INSERT ON drafts WHEN NEW.conversation='retry-a' BEGIN SELECT RAISE(ABORT,'temporary failure'); END")
   all(activity.window.decorView).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")}.setText("Keep this draft");persist.invoke(workspace);activate.invoke(workspace,b);gate.countDown();storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()
   assertEquals("",store.draft(a).first);store.writableDatabase.execSQL("DROP TRIGGER fail_retry_a");activate.invoke(workspace,a);assertEquals("Keep this draft",all(activity.window.decorView).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")}.text.toString());persist.invoke(workspace);storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals("Keep this draft",store.draft(a).first)
  }finally{gate.countDown();PopupRegistry.active().forEach{it.dismiss()};activity.finish();Shadows.shadowOf(Looper.getMainLooper()).idle();storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);(workspace.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(workspace) as ChatStore).close();store.close()}
 }
 @Test fun prependingOlderRowsPreservesTheVisibleMessage(){
  val activity=Robolectric.buildActivity(android.app.Activity::class.java).setup().get();val scroll=ChatTranscript(activity);val rows=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL};scroll.addView(rows)
  repeat(20){rows.addView(TextView(activity).apply{text="Row $it"},LinearLayout.LayoutParams(-1,50))}
  fun layout(){scroll.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(300,View.MeasureSpec.EXACTLY));scroll.layout(0,0,600,300)}
  layout();scroll.scrollTo(0,150);scroll.preservePrepend(scroll.position(),rows.height)
  repeat(5){rows.addView(TextView(activity).apply{text="Older $it"},0,LinearLayout.LayoutParams(-1,50))}
  scroll.restore(150,false);layout();assertEquals(400,scroll.scrollY);assertFalse(scroll.followsLatest());activity.finish()
 }
 @Test fun delayedMetadataCompletionCannotClearRemoteForcedUnread(){
  LiveUpdates.active=false;LiveUpdates.ready=false
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get()
  val store=ChatStore(activity);store.put("remote-force","Forced","Offline","human")
  store.receive("remote-force",JSONArray().put(JSONObject().put("id","r1").put("text","Hello").put("created",1)))
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put("remote-force").toString()).putString("active","remote-force").commit()
  activity.open(ChatApp());val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  val busy=workspace.javaClass.getDeclaredField("metadataBusy").apply{isAccessible=true};busy.setBoolean(workspace,true)
  try{
   store.markRead("remote-force",true);Shadows.shadowOf(Looper.getMainLooper()).idle()
   val transcript=all(workspace).filterIsInstance<ChatTranscript>().single();transcript.onLatest?.invoke();Shadows.shadowOf(Looper.getMainLooper()).idle()
   assertTrue(store.isForcedUnread("remote-force"))
   workspace.javaClass.getDeclaredField("suppressRead").apply{isAccessible=true}.set(workspace,"remote-force");busy.setBoolean(workspace,false)
   transcript.onLatest?.invoke();Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue(store.isForcedUnread("remote-force"))
  }finally{activity.finish();store.close()}
 }

 @Test fun ordinaryReadResumesAfterMetadataWithoutAnotherScroll(){
  LiveUpdates.active=false;LiveUpdates.ready=false
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get()
  val store=ChatStore(activity);store.put("resume-read","Resume","Offline","human")
  store.receive("resume-read",JSONArray().put(JSONObject().put("id","r1").put("text","Hello").put("created",1)))
  store.saveUnreadOwner(ChatStore.UnreadOwner(UnreadDatabaseBinding.key("")))
  UnreadDatabaseBinding.read(activity,"",store)
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put("resume-read").toString()).putString("active","resume-read").commit()
  activity.open(ChatApp());val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
  val busy=workspace.javaClass.getDeclaredField("metadataBusy").apply{isAccessible=true};busy.setBoolean(workspace,true)
  val root=View::class.java.getDeclaredMethod("getViewRootImpl").apply{isAccessible=true}.invoke(activity.window.decorView)
  org.robolectric.shadow.api.Shadow.extract<org.robolectric.shadows.ShadowViewRootImpl>(root).callWindowFocusChanged(true)
  try{
   Shadows.shadowOf(Looper.getMainLooper()).idle();assertTrue(workspace.hasWindowFocus());all(workspace).filterIsInstance<ChatTranscript>().single().onLatest?.invoke();Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals(1,store.unread("resume-read"))
   val complete=workspace.javaClass.getDeclaredMethod("metadataReadComplete").apply{isAccessible=true}
   complete.invoke(workspace);busy.setBoolean(workspace,true)
   Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals(1,store.unread("resume-read"))
   assertNotNull(workspace.javaClass.getDeclaredField("deferredRead").apply{isAccessible=true}.get(workspace))
   complete.invoke(workspace);Shadows.shadowOf(Looper.getMainLooper()).idle();assertEquals(0,store.unread("resume-read"))
  }finally{activity.finish();store.close()}
 }

 @Test fun persistedBlockedBindingPreventsAutomaticReadsBeforeWorkerLoadsIt(){
  LiveUpdates.active=false;LiveUpdates.ready=false
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();val store=ChatStore(activity)
  store.put("blocked-restart","Blocked","Offline","human");store.receive("blocked-restart",JSONArray().put(JSONObject().put("id","row").put("text","Retained").put("created",1)));store.markRead("blocked-restart",true)
  UnreadDatabaseBinding.block(activity,store)
  val field=UnreadDatabaseBinding::class.java.getDeclaredField("blocked").apply{isAccessible=true}
  @Suppress("UNCHECKED_CAST") val memory=field.get(null) as MutableMap<String,Boolean>;memory.remove(activity.getDatabasePath("chat.sqlite").absolutePath)
  assertFalse(UnreadDatabaseBinding.readsReady(activity))
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs",JSONArray().put("blocked-restart").toString()).putString("active","blocked-restart").commit()
  val workspaceClass=Class.forName("nl.tader.chat.ChatWorkspace")
  val executor=workspaceClass.getDeclaredField("unreadWorker").apply{isAccessible=true}.get(null) as java.util.concurrent.ExecutorService
  val entered=java.util.concurrent.CountDownLatch(1);val gate=java.util.concurrent.CountDownLatch(1)
  executor.execute{entered.countDown();gate.await(5,java.util.concurrent.TimeUnit.SECONDS)};assertTrue(entered.await(5,java.util.concurrent.TimeUnit.SECONDS))
  try{
   activity.open(ChatApp());val workspace=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"}
   all(workspace).filterIsInstance<ChatTranscript>().single().onLatest?.invoke();Shadows.shadowOf(Looper.getMainLooper()).idle()
   assertTrue(store.isForcedUnread("blocked-restart"));assertFalse(UnreadDatabaseBinding.readsReady(activity))
  }finally{activity.finish();gate.countDown();executor.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();store.close()}
 }

 @Test fun switchingBackRestoresThreadDraftAndSelectingCurrentKeepsIt(){
  LiveUpdates.active=false;LiveUpdates.ready=false
  val activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();val store=ChatStore(activity)
  store.put(JSONObject().put("id","thread-home").put("title","Channel").put("sourceLabel","Messaging").put("kind","human").put("contract",true).put("conversationKind","channel"));store.put("other-home","Other","Signal","human")
  store.receive("thread-home",JSONArray().put(JSONObject().put("id","thread-root").put("text","Root message").put("created",1)))
  activity.getSharedPreferences("chat-ui",0).edit().putString("tabs","[\"thread-home\",\"other-home\"]").putString("active","thread-home").commit();activity.open(ChatApp());Shadows.shadowOf(Looper.getMainLooper()).idle()
  val w=all(activity.window.decorView).first{it.javaClass.simpleName=="ChatWorkspace"};val input=all(w).filterIsInstance<EditText>().first{it.contentDescription==Ui.text("Chat invoer")}
  val storage=w.javaClass.getDeclaredField("storage").apply{isAccessible=true}.get(null) as java.util.concurrent.ExecutorService
  fun activate(id:String){w.javaClass.getDeclaredMethod("activate",String::class.java).apply{isAccessible=true}.invoke(w,id);storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle()}
  try{
   w.javaClass.getDeclaredMethod("reply").apply{isAccessible=true}.invoke(w);val dialog=PopupRegistry.active().last() as AlertDialog;dialog.listView.performItemClick(null,0,0)
   input.setText("Thread draft");input.setSelection(4);activate("other-home");activate("thread-home")
   assertEquals("thread-root",w.javaClass.getDeclaredField("thread").apply{isAccessible=true}.get(w));assertEquals("Thread draft",input.text.toString());assertEquals(4,input.selectionStart)
   activate("thread-home");assertEquals("Thread draft",input.text.toString());assertEquals("thread-root",w.javaClass.getDeclaredField("thread").apply{isAccessible=true}.get(w))
  }finally{PopupRegistry.active().forEach{it.dismiss()};activity.finish();storage.submit{}.get(5,java.util.concurrent.TimeUnit.SECONDS);Shadows.shadowOf(Looper.getMainLooper()).idle();(w.javaClass.getDeclaredField("store").apply{isAccessible=true}.get(w) as ChatStore).close();store.close()}
 }

}
