package nl.tader.humanchat

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import nl.tader.chat.*
import nl.tader.handoff.HumanChatProtocol
import nl.tader.handoff.HumanChatProtocol.Operation
import nl.tader.toolkit.*
import java.util.concurrent.Executors

/** Owns the sole human UI/outbox lifecycle. Core never starts this pipeline. */
class MainActivity:EpocActivity() {
 private val handler=Handler(Looper.getMainLooper())
 private val worker=Executors.newSingleThreadExecutor()
 private var epoch=0
 private val poll=object:Runnable{override fun run(){refreshState();handler.postDelayed(this,15000)}}
 private fun backToList():Boolean {
  val root=window.decorView
  if(root.findViewWithTag<android.view.View>("menu-panel")?.isShown==true){super.dispatchKeyEvent(android.view.KeyEvent(0,android.view.KeyEvent.KEYCODE_BACK));super.dispatchKeyEvent(android.view.KeyEvent(1,android.view.KeyEvent.KEYCODE_BACK));return true}
  if(android.os.Build.VERSION.SDK_INT>=30&&root.rootWindowInsets?.isVisible(android.view.WindowInsets.Type.ime())==true){window.insetsController?.hide(android.view.WindowInsets.Type.ime());return true}
  fun views(v:android.view.View):List<android.view.View> = listOf(v)+if(v is android.view.ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList()
  val command=views(root).filter{it.isShown}.filterIsInstance<EpocCommandProvider>().flatMap{it.menuCommands()}.firstOrNull{it.id=="chat.back.list"&&it.enabled&&(it.enabledNow?.invoke()!=false)}?:return false
  command.action();return true
 }
 @Deprecated("Legacy Back bridge") override fun onBackPressed(){if(!backToList())super.onBackPressed()}
 override fun dispatchKeyEvent(event:android.view.KeyEvent):Boolean {if(event.keyCode==android.view.KeyEvent.KEYCODE_BACK&&event.action==android.view.KeyEvent.ACTION_UP&&backToList())return true;return super.dispatchKeyEvent(event)}

 override fun onCreate(state:Bundle?){super.onCreate(state);if(android.os.Build.VERSION.SDK_INT>=33)onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT){onBackPressed()};GlobalSettings.server={ChatSetup.show(this)};val chat=ChatApp();apps.add(chat);open(chat)}
 override fun onResume(){super.onResume();epoch++;LiveUpdates.active=true;ChatTransport(this).bootstrap({ChatConnection.error=null;liveChanged("all");refreshState()},{error->ChatConnection.error=error;LiveUpdates.ready=false;liveChanged("connection")});handler.post(poll)}
 override fun onPause(){epoch++;LiveUpdates.active=false;LiveUpdates.ready=false;handler.removeCallbacks(poll);liveChanged("activity");super.onPause()}
 override fun onDestroy(){handler.removeCallbacksAndMessages(null);worker.shutdown();super.onDestroy()}
 private fun refreshState(){val g=epoch;val binding=ChatTransport(this).let{if(!it.configured())return else it.captureBinding()};worker.execute{try{
  // BOOTSTRAP is read-only and fences the authenticated dataset on every active scan.
  val info=HumanChatProtocol.call(this,Operation.BOOTSTRAP)
  check(ChatTransport(this).matchesBinding(info.getString("binding"))){"chat_binding_changed"}
  val state=HumanChatProtocol.call(this,Operation.STATE,binding=info.getString("binding"))
  ChatTransport(this).receiveSourceState(info.getString("binding"),state)
  handler.post{if(g==epoch&&LiveUpdates.active&&binding==ChatTransport(this).captureBinding()){ChatConnection.error=null;LiveUpdates.state=state;LiveUpdates.ready=true;LiveUpdates.authenticationBlocked=false;liveChanged("connection");liveChanged("all")}}
 }catch(_:Exception){handler.post{if(g==epoch){LiveUpdates.ready=false;if(ChatConnection.error==null)ChatConnection.error=UiStyle.label("Chat is offline or needs Core authorization. Open Chat setup to review the connection.","Chat is offline of vereist Core-toestemming. Open Chat instellen om de verbinding te controleren.");liveChanged("connection")}}}}}
}
