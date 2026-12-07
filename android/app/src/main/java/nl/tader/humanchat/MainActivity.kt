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
 override fun onCreate(state:Bundle?){super.onCreate(state);GlobalSettings.server={ChatSetup.show(this)};val chat=ChatApp();apps.add(chat);open(chat)}
 override fun onResume(){super.onResume();epoch++;LiveUpdates.active=true;ChatTransport(this).bootstrap({liveChanged("all");refreshState()},{liveChanged("connection")});handler.post(poll)}
 override fun onPause(){epoch++;LiveUpdates.active=false;LiveUpdates.ready=false;handler.removeCallbacks(poll);liveChanged("activity");super.onPause()}
 override fun onDestroy(){handler.removeCallbacksAndMessages(null);worker.shutdown();super.onDestroy()}
 private fun refreshState(){val g=epoch;val binding=ChatTransport(this).let{if(!it.configured())return else it.captureBinding()};worker.execute{try{
  // BOOTSTRAP is read-only and fences the authenticated dataset on every active scan.
  val info=HumanChatProtocol.call(this,Operation.BOOTSTRAP)
  check(ChatTransport(this).matchesBinding(info.getString("binding"))){"chat_binding_changed"}
  val state=HumanChatProtocol.call(this,Operation.STATE,binding=info.getString("binding"))
  handler.post{if(g==epoch&&LiveUpdates.active&&binding==ChatTransport(this).captureBinding()){LiveUpdates.state=state;LiveUpdates.ready=true;LiveUpdates.authenticationBlocked=false;liveChanged("connection");liveChanged("all")}}
 }catch(_:Exception){handler.post{if(g==epoch){LiveUpdates.ready=false;liveChanged("connection")}}}}}
}
