package nl.tader.chat

import android.app.Activity
import android.content.Intent
import android.net.Uri
import nl.tader.handoff.HumanChatProtocol
import nl.tader.toolkit.*

object ChatSetup {
 fun show(activity:Activity,ready:()->Unit={}) {
  EpocDialogBuilder(activity).titleUi{UiStyle.label("Chat setup","Chat instellen")}.messageUi{UiStyle.label(
   "Chat uses your Pocket Office Core server. Core grants access only to human conversations and keeps the device token. Chat starts with fresh local storage. Old local drafts and pending messages remain in Core and are not sent here.",
   "Chat gebruikt de server van Pocket Office Core. Core geeft alleen toegang tot menselijke gesprekken en bewaart het apparaattoken. Chat begint met een nieuwe lokale opslag. Oude lokale concepten en wachtende berichten blijven in Core en worden hier niet verstuurd.")}
   .positiveUi({UiStyle.label("Connect through Core","Verbinden via Core")}){_,_->try{HumanChatProtocol.verifyCore(activity);activity.startActivityForResult(HumanChatProtocol.setupIntent(),7142)}catch(_:Exception){missingCore(activity)}}
   .neutralUi({UiStyle.label("Check connection","Verbinding controleren")}){_,_->ChatTransport(activity).bootstrap(ready){error->EpocDialogBuilder(activity).titleUi{UiStyle.label("Chat not connected","Chat niet verbonden")}.setMessage(error).positiveUi("OK",null).showUi()}}
   .negativeUi("Annuleren",null).showUi()
 }
 private fun missingCore(activity:Activity){EpocDialogBuilder(activity).titleUi{UiStyle.label("Core required","Core vereist")}.messageUi{UiStyle.label(
  "Install compatible Pocket Office Core from the same publisher and configure its server. Then return to Chat setup.","Installeer een compatibele Pocket Office Core van dezelfde uitgever en stel daar de server in. Keer daarna terug naar Chat instellen.")}
  .positiveUi({UiStyle.label("Core releases","Core-releases")}){_,_->try{activity.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse("https://github.com/tader/pocket-office-launcher/releases/latest")))}catch(_:Exception){}}
  .negativeUi("Sluiten",null).showUi()}
}
