package nl.tader.agent
import nl.tader.chat.*

import android.app.AlertDialog
import android.content.Context
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import nl.tader.toolkit.*
import org.json.JSONObject

/** Feature-owned labels: no changes to t4's shared catalog; never translate provider content. */
internal enum class AgentWord(val en:String,val nl:String){
 WORKING("Working","Bezig"),ACTIVITY("Activity","Activiteit"),TOOL_ACTIVITY("Tool activity","Toolactiviteit"),REASONING("Reasoning","Redenering"),EXPAND("Expand activity","Activiteit uitklappen"),COLLAPSE("Collapse activity","Activiteit inklappen"),ALL_ACTIVITY("All retained activity","Alle bewaarde activiteit"),RUN_FAILED("Run failed","Uitvoering mislukt"),RUNS("Runs","Uitvoeringen"),AGENTS("Agents","Agents"),SOURCES("Sources / profiles","Bronnen / profielen"),SESSIONS("Sessions","Sessies"),NEW("New session","Nieuwe sessie"),SEND("Send","Stuur"),STOP("Stop run","Stop uitvoering"),REFRESH("Refresh","Vernieuwen"),OLDER("Older","Ouder"),NEWER("Newer","Nieuwer"),RECEIPTS("Action receipts","Actiebewijzen"),RECONCILE("Check receipt","Bewijs controleren"),ERROR("Agent unavailable","Agent niet beschikbaar"),OFFLINE("Offline cached view","Offline cache"),UNCERTAIN("Outcome uncertain — never resent","Uitkomst onzeker — nooit opnieuw verzonden"),READ_ONLY("Read-only source","Alleen-lezenbron"),GAP("Activity incomplete; transcript recovered separately","Activiteit onvolledig; transcript apart hersteld"),UNAVAILABLE("Source/profile unavailable","Bron/profiel niet beschikbaar"),ANSWER("Answer","Antwoorden"),ALLOW("Allow once","Eenmaal toestaan"),DENY("Deny","Weigeren"),CANCEL("Cancel","Annuleren"),TITLE("Session title","Sessietitel"),INPUT("Message to agent…","Bericht aan agent…"),NO_SESSION("Choose an actual configured source and session","Kies een ingestelde bron en sessie"),QUESTION("Agent question","Agentvraag"),APPROVAL("Review approval","Toestemming beoordelen"),DETAILS("Details","Details"),PREVIEW("Preview; hold for full text","Voorbeeld; ingedrukt houden voor volledige tekst"),TOOL_RUNNING("Tool running","Tool bezig"),TOOL_DONE("Tool completed","Tool gereed"),TOOL_ERROR("Tool failed","Tool mislukt"),FAILED("failed","mislukt"),NEXT("Next page","Volgende pagina"),PREVIOUS("Previous page","Vorige pagina"),REVIEW("Review refreshed state before answering","Beoordeel de vernieuwde toestand voor je antwoordt"),UNSUPPORTED("Agent protocol unavailable","Agentprotocol niet beschikbaar"),ACCEPTED("Accepted; completion is separate","Geaccepteerd; voltooiing volgt apart"),REJECTED("Rejected","Afgewezen")
}
fun agentStateLabel(value:String):String {val labels=mapOf("queued" to ("Queued" to "In wachtrij"),"running" to ("Running" to "Bezig"),"completed" to ("Completed" to "Voltooid"),"failed" to ("Failed" to "Mislukt"),"cancelled" to ("Cancelled" to "Geannuleerd"),"interrupted" to ("Interrupted" to "Onderbroken"),"unknown" to ("Unknown" to "Onbekend"),"pending" to ("Pending" to "In afwachting"),"observing" to ("Observing" to "Volgen"),"settled" to ("Settled" to "Afgerond"),"retired" to ("Archived activity" to "Gearchiveerde activiteit"),"paused" to ("Paused" to "Gepauzeerd"),"auth_required" to ("Sign in required" to "Aanmelden vereist"),"accepted" to ("Accepted" to "Geaccepteerd"),"rejected" to ("Rejected" to "Afgewezen"),"uncertain" to ("Uncertain" to "Onzeker"),"session.create" to ("Create session" to "Sessie maken"),"run.create" to ("Start run" to "Uitvoering starten"),"approval" to ("Approval" to "Toestemming"),"clarify" to ("Answer question" to "Vraag beantwoorden"),"stop" to ("Stop" to "Stoppen"));return labels[value]?.let{if(Ui.locale().language=="nl")it.second else it.first}?:value}
internal object AgentUi{
 fun state(value:String)=agentStateLabel(value)
 fun word(key:AgentWord)=if(Ui.locale().language=="nl")key.nl else key.en
 fun label(view:TextView,key:AgentWord){Ui.watch(view,"agent-label"){view.text=word(key);view.contentDescription=word(key)}}
 fun detail(context:Context,text:String):AlertDialog{val field=PocketEmoji.view(context).apply{UiStyle.bindText(this);PocketEmoji.bind(this,text);setTextIsSelectable(true);setPadding(12,12,12,12)};return EpocDialogBuilder(context).titleUi{word(AgentWord.DETAILS)}.setView(ScrollView(context).apply{addView(field)}).negativeUi("Sluiten",null).showUi()}
 fun prompt(context:Context,control:AgentControl,draft:Pair<String,Int>,available:()->Boolean,save:(String,Int)->Unit,submit:(AgentControl,String,String)->Unit):AlertDialog{
  val clarify=control.kind=="clarify";val content=control.raw
  val text=content.optString("question").ifBlank{content.optString("prompt").ifBlank{content.optString("command").ifBlank{content.optJSONObject("detail")?.optString("command").orEmpty().ifBlank{content.toString(2)}}}}
  val box=LinearLayout(context).apply{orientation=LinearLayout.VERTICAL;setPadding(12,8,12,8)}
  box.addView(PocketEmoji.view(context).apply{UiStyle.bindText(this);PocketEmoji.bind(this,text);setTextIsSelectable(true)})
  val field=EditText(context).apply{UiStyle.bindText(this);inputType=android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE;maxLines=5;setText(draft.first);setSelection(draft.second.coerceIn(0,draft.first.length))}
  if(clarify){
   box.addView(field);val choices=content.optJSONArray("choices")?:content.optJSONArray("choices_offered")
   if(choices!=null)for(i in 0 until choices.length()){val choice=choices.opt(i);if(choice is String)box.addView(Button(context).apply{this.text=choice;isAllCaps=false;setOnClickListener{field.setText(choice);field.setSelection(choice.length);save(choice,choice.length)}})}
  }
  val stale=TextView(context).apply{UiStyle.bindText(this)};box.addView(stale)
  val dialog=EpocDialogBuilder(context).setView(ScrollView(context).apply{addView(box)}).setPositiveButton(word(if(clarify)AgentWord.ANSWER else AgentWord.ALLOW),null).setNegativeButton(word(AgentWord.CANCEL),null).apply{if(!clarify)setNeutralButton(word(AgentWord.DENY),null)}.create()
  fun title(){dialog.setTitle(word(if(clarify)AgentWord.QUESTION else AgentWord.APPROVAL));dialog.getButton(-1)?.text=word(if(clarify)AgentWord.ANSWER else AgentWord.ALLOW)+" (Ctrl+Enter)";dialog.getButton(-2)?.text=word(AgentWord.CANCEL)+" (Esc)";dialog.getButton(-3)?.text=word(AgentWord.DENY)}
  fun send(choice:String){if(clarify)save(field.text.toString(),field.selectionStart.coerceAtLeast(0));if(!available()){label(stale,AgentWord.REVIEW);dialog.getButton(-1).isEnabled=false;dialog.getButton(-3)?.isEnabled=false;return};if(clarify&&field.text.isBlank()){field.requestFocus();return};dialog.getButton(-1).isEnabled=false;dialog.getButton(-3)?.isEnabled=false;val answer=if(clarify)field.text.toString()else "";dialog.dismiss();submit(control,answer,choice)}
  dialog.setOnShowListener{title();if(clarify)field.requestFocus();dialog.getButton(-1).setOnClickListener{send(if(clarify)""else "once")};dialog.getButton(-3)?.setOnClickListener{send("deny")};dialog.getButton(-2).setOnClickListener{dialog.dismiss()};Ui.watch(dialog.window!!.decorView,"agent-prompt"){title()}}
  dialog.setOnDismissListener{if(clarify)save(field.text.toString(),field.selectionStart.coerceAtLeast(0))}
  field.addTextChangedListener(object:android.text.TextWatcher{override fun beforeTextChanged(s:CharSequence?,start:Int,count:Int,after:Int){};override fun onTextChanged(s:CharSequence?,start:Int,before:Int,count:Int){if(clarify)save(field.text.toString(),field.selectionStart.coerceAtLeast(0))};override fun afterTextChanged(s:android.text.Editable?){} })
  dialog.setOnKeyListener{_,key,event->if(event.action!=KeyEvent.ACTION_DOWN)false else when{
   key==KeyEvent.KEYCODE_ESCAPE->{dialog.dismiss();true}
   key==KeyEvent.KEYCODE_ENTER&&event.isCtrlPressed->{if(event.repeatCount==0)send(if(clarify)""else "once");true}
   key==KeyEvent.KEYCODE_ENTER&&!clarify->true
   else->false
  }}
  dialog.show();return dialog
 }
}
internal enum class AgentCoverage { COMPLETE, INCOMPLETE, UNKNOWN }
internal data class AgentActivityRecord(val key:String,val raw:String)
/** [error] holds the bounded failure text when this call failed; [failures] counts distinct failed records. */
internal data class AgentActivityItem(val key:String,val name:String,val reasoning:Boolean,val records:List<AgentActivityRecord>,val error:String?=null,val failures:Int=0)
internal data class AgentActivity(val calls:Int,val uncertainCount:Boolean,val coverage:AgentCoverage,val busy:Boolean,val items:List<AgentActivityItem>,val failed:Int=0){
 fun summary():String{
  val nl=Ui.locale().language=="nl"
  val count=when{busy&&items.isEmpty()->AgentUi.word(AgentWord.WORKING);calls>0->(if(uncertainCount||coverage!=AgentCoverage.COMPLETE)"≥ "else "")+calls+if(nl){if(calls==1)" toolaanroep"else " toolaanroepen"}else{if(calls==1)" tool call"else " tool calls"}
   items.any{!it.reasoning}->if(nl)"Toolactiviteit · aantal onbekend"else "Tool activity · count unknown"
   else->AgentUi.word(AgentWord.ACTIVITY)}
  return count+(if(failed>0)" · $failed "+AgentUi.word(AgentWord.FAILED)else "")+when(coverage){AgentCoverage.INCOMPLETE->if(nl)" · onvolledig"else " · incomplete";AgentCoverage.UNKNOWN->if(nl)" · dekking onbekend"else " · coverage unknown";else->""}
 }
}
internal data class AgentRow(val key:String,val text:String,val word:AgentWord?=null,val role:String?=null,val body:String?=null,val activity:AgentActivity?=null)

/** Projection only: no history mutation, network, authority inference, or lifetime decoding. */
internal object AgentProjection{
 private val toolTypes=setOf("tool_use","tool_call","function_call","tool_result")
 private val internalTypes=setOf("reasoning","thinking","analysis","redacted_thinking","internal_reasoning")
 private fun string(value:JSONObject,key:String)=value.opt(key) as? String?:""
 private fun present(value:Any?)=value!=null&&value!=JSONObject.NULL&&when(value){is String->value.isNotBlank();is org.json.JSONArray->value.length()>0;else->true}
 private fun internalEvent(e:JSONObject):Boolean{val kind=string(e,"event");return kind in internalTypes||listOf("reasoning.","thinking.","thought.","message.reasoning.").any{kind.startsWith(it)}||string(e,"channel") in internalTypes||string(e,"content_type") in internalTypes}
 private fun reasoningFields(v:JSONObject)=listOf("reasoning","reasoning_content").any{present(v.opt(it))}
 fun content(value:Any?):String=when(value){is String->value;is org.json.JSONArray->(0 until value.length()).joinToString("\n"){n->val b=value.opt(n);if(b is JSONObject&&b.optString("type") in listOf("text","input_text","output_text"))b.optString("text")else "[${(b as?JSONObject)?.optString("type","attachment")?:"attachment"}]"};null,JSONObject.NULL->"";else->value.toString()}
 internal fun visibleContent(message:JSONObject):String{
  val value=message.opt("content");if(value !is org.json.JSONArray)return content(value)
  val shown=org.json.JSONArray();for(i in 0 until value.length()){val b=value.opt(i);if(b !is JSONObject||(string(b,"type") !in toolTypes&&(string(message,"role")!="assistant"||string(b,"type") !in internalTypes)))shown.put(b)};return content(shown)
 }
 /** Activity is attached per turn (one user prompt and the run answering it) and emitted once, in time order,
  *  just before that turn's final assistant text. Failed tool calls fold into that row; RUN_FAILED and gaps stay
  *  compact banners closing their own turn. A run without history identity joins the latest turn, or opens a
  *  new trailing turn while it is still active and that turn already has an answer. */
 fun rows(history:List<JSONObject>,runs:List<JSONObject>,events:Map<String,List<JSONObject>>):List<AgentRow>{
  data class Evidence(val call:String,val run:String,val name:String,val record:AgentActivityRecord,val error:String?,val turn:Int)
  class Turn{val rows=mutableListOf<AgentRow>();val warnings=linkedMapOf<String,AgentRow>();val reasoning=linkedMapOf<String,AgentActivityRecord>();var history=false;var gap=false;var conflict=false;var runs=0;var runsComplete=true;var busy=false}
  val evidence=mutableListOf<Evidence>();val records=linkedMapOf<String,String>();val turns=mutableListOf<Turn>();val runTurn=mutableMapOf<String,Int>()
  fun turn(n:Int):Turn{while(turns.size<=n)turns+=Turn();return turns[n]}
  fun record(key:String,value:JSONObject,at:Int):AgentActivityRecord?{
   val raw=value.toString();val old=records[key]
   if(old==raw)return null
   val actual=if(old!=null){turn(at).conflict=true;"$key:conflict:${agentHash(raw)}"}else key
   if(records[actual]==raw)return null;records[actual]=raw;return AgentActivityRecord(actual,raw)
  }
  fun errorText(value:JSONObject):String?{val error=value.opt("error");val failed=value.optBoolean("is_error")||error==true||error is String&&error.isNotBlank()||error is JSONObject||string(value,"event") in setOf("tool.failed","tool.error");if(!failed)return null;return (if(error is Boolean||error==null||error==JSONObject.NULL)""else content(error)).ifBlank{content(value.opt("preview")).ifBlank{content(value.opt("content")).ifBlank{string(value,"message")}}}}
  fun addTools(m:JSONObject,r:AgentActivityRecord,run:String,at:Int){
   val calls=m.optJSONArray("tool_calls");var added=false
   if(calls!=null)for(i in 0 until calls.length()){val c=calls.optJSONObject(i)?:continue;val id=string(c,"id").ifBlank{string(c,"tool_call_id")};val name=c.optJSONObject("function")?.let{string(it,"name")}.orEmpty().ifBlank{string(c,"name")};evidence+=Evidence(id,run,name,r,errorText(c),at);added=true}
   val id=string(m,"tool_call_id");if(id.isNotEmpty()||string(m,"role")=="tool"||string(m,"tool_name").isNotEmpty()){evidence+=Evidence(id,run,string(m,"tool_name"),r,errorText(m),at);added=true}
   m.optJSONArray("content")?.let{blocks->for(i in 0 until blocks.length()){val b=blocks.optJSONObject(i)?:continue;if(string(b,"type") !in toolTypes)continue;val call=string(b,"tool_call_id").ifBlank{string(b,"tool_use_id").ifBlank{string(b,"id")}};evidence+=Evidence(call,run,string(b,"name"),r,errorText(b),at);added=true}}
   if(!added)evidence+=Evidence("",run,"",r,errorText(m),at)
  }
  var current=-1
  for(m in history){
   val role=string(m,"role");val value=m.opt("content");val blocks=value as? org.json.JSONArray
   if(role=="user"||current<0)current++
   val t=turn(current);val runId=string(m,"run_id");if(runId.isNotEmpty())runTurn.putIfAbsent(runId,current)
   val internal=role in internalTypes||role=="assistant"&&string(m,"display_kind") in internalTypes
   val hasReasoning=internal||reasoningFields(m)||(role=="assistant"&&blocks!=null&&(0 until blocks.length()).any{blocks.optJSONObject(it)?.let{b->string(b,"type") in internalTypes}==true})
   val hasTool=(blocks!=null&&(0 until blocks.length()).any{blocks.optJSONObject(it)?.let{b->string(b,"type") in toolTypes}==true})||role=="tool"||string(m,"tool_call_id").isNotEmpty()||string(m,"tool_name").isNotEmpty()||(m.optJSONArray("tool_calls")?.length()?:0)>0
   val r=if(hasTool||hasReasoning)record("history:${m.get("id")}",m,current)else null
   if(r!=null){t.history=true;if(hasReasoning)t.reasoning[r.key]=r;if(hasTool)addTools(m,r,runId,current)}
   val text=visibleContent(m)
   val metadataOnly=role=="session_meta"&&text.isBlank()&&!hasTool
   if(!internal&&role!="tool"&&!metadataOnly&&(text.isNotBlank()||!hasTool&&role!="assistant"))t.rows+=AgentRow("history:${m.get("id")}",role+(string(m,"tool_name").takeIf{it.isNotBlank()}?.let{" · $it"}?:"")+"\n"+text,role=role.takeIf{it in setOf("user","assistant")},body=text)
  }
  val latest=current.coerceAtLeast(0)
  for(run in runs){
   val id=run.getString("id");val native=string(run,"remoteRunId").ifBlank{id};val ev=events[id].orEmpty()
   val status=string(run,"status");val activeRun=status in setOf("queued","started","running")
   val at=runTurn[native]?:runTurn[id]?:if(activeRun&&turns.getOrNull(latest)?.rows?.any{it.role=="assistant"}==true)turns.size else latest
   runTurn.putIfAbsent(native,at);val t=turn(at);t.runs++
   val seqs=ev.mapNotNull{(it.opt("seq") as? Number)?.toLong()}.distinct().sorted()
   val completePrefix=seqs.firstOrNull()==0L&&!run.optBoolean("clientGap")&&seqs.zipWithNext().all{(a,b)->b==a+1}
   val coverage=run.optJSONObject("coverage");if(run.optBoolean("gap")||run.optBoolean("clientGap")||run.optBoolean("payloadRetired")||coverage?.opt("complete")==false||(seqs.isNotEmpty()&&!completePrefix))t.gap=true
   t.runsComplete=t.runsComplete&&coverage?.opt("complete")==true&&ev.all{it.opt("seq") is Number}
   val controls=run.optJSONArray("controls");val waiting=controls!=null&&(0 until controls.length()).any{controls.optJSONObject(it)?.let{c->string(c,"kind") in setOf("approval","clarify")}==true}
   if(status in setOf("queued","started","running")&&string(run,"streamState") in setOf("observing","pending")&&!waiting)t.busy=true
   val visibleDeltas=ev.filter{string(it,"event")=="message.delta"&&!internalEvent(it)}.distinctBy{if(it.has("seq"))it.get("seq").toString()else agentCanonical(it)}.joinToString(""){string(it,"delta")}.take(262144)
   val partial=if(completePrefix||ev.any{string(it,"event")=="message.delta"&&internalEvent(it)})visibleDeltas else string(run,"partialAssistant")
   if(partial.isNotEmpty()&&(status!="completed"||run.optBoolean("clientGap")))t.rows+=AgentRow("partial:$id",partial,role="assistant",body=partial)
   for(e in ev){val kind=string(e,"event");val tool=kind.startsWith("tool.");val reason=internalEvent(e)||reasoningFields(e)
    if(tool||reason){val r=record("event:$native:"+(if(e.has("seq"))e.get("seq")else agentHash(agentCanonical(e))),e,at)?:continue
     if(tool)evidence+=Evidence(string(e,"tool_call_id"),native,string(e,"tool"),r,errorText(e),at);if(reason)t.reasoning[r.key]=r
    }
   }
   run.optJSONObject("tools")?.let{tools->tools.keys().asSequence().toList().sorted().forEach{key->val e=tools.optJSONObject(key)?:return@forEach;val r=record("snapshot:$native:$key",e,at)?:return@forEach;evidence+=Evidence(string(e,"tool_call_id"),native,string(e,"tool"),r,errorText(e),at)}}
   if(status=="failed"||ev.any{string(it,"event")=="run.failed"}){
    val terminal=ev.lastOrNull{string(it,"event")=="run.failed"};val detail=content(terminal?.opt("error")).ifBlank{content(run.opt("error"))}.take(2048);t.warnings["failure:$id"]=AgentRow("failure:$id",detail,AgentWord.RUN_FAILED)
   }
   if(run.optBoolean("gap")||run.optBoolean("clientGap")||run.optBoolean("payloadRetired"))t.warnings["gap:$id"]=AgentRow("gap:$id","",AgentWord.GAP)
  }
  if(turns.isEmpty())return emptyList()
  val knownRuns=evidence.filter{it.call.isNotEmpty()&&it.run.isNotEmpty()}.groupBy{it.call}.mapValues{it.value.map{e->e.run}.toSet()}
  val ambiguous=mutableSetOf<Int>();val grouped=linkedMapOf<String,MutableList<Evidence>>()
  for(e in evidence){val scope=if(e.run.isNotEmpty())e.run else knownRuns[e.call]?.singleOrNull().orEmpty();if(e.call.isNotEmpty()&&e.run.isEmpty()&&(knownRuns[e.call]?.size?:0)>1)ambiguous+=e.turn
   val key=if(e.call.isEmpty())"unidentified:${e.turn}"else "call:$scope:${e.call}";grouped.getOrPut(key){mutableListOf()}+=e
  }
  // History without run identity can overlap one or several known runs: never add an invented extra call.
  for(call in knownRuns.keys){val unknown="call::$call";if(grouped.containsKey(unknown)&&knownRuns[call]!!.size>1){val first="call:${knownRuns[call]!!.sorted().first()}:$call";grouped.getOrPut(first){mutableListOf()}.addAll(grouped.remove(unknown)!!)}}
  data class Placed(val turn:Int,val item:AgentActivityItem,val calls:Int,val failed:Int,val uncertain:Boolean)
  val placed=grouped.map{(key,values)->
   val unidentified=key.startsWith("unidentified")
   // A call seen in history and in run events belongs to the run's turn; history alone keeps its position.
   val at=(values.firstOrNull{it.run.isNotEmpty()&&runTurn[it.run]!=null}?.let{runTurn[it.run]}?:values.first().turn)
   val name=values.lastOrNull{it.name.isNotBlank()}?.name.orEmpty()
   val failures=if(unidentified)values.filter{it.error!=null}.distinctBy{it.record.key}else listOfNotNull(values.lastOrNull{it.error!=null})
   val error=failures.takeIf{it.isNotEmpty()}?.joinToString("\n\n"){it.error.orEmpty()}?.let{(name+"\n"+it).trim().take(2048)}
   Placed(at,AgentActivityItem(key,name,false,values.map{it.record}.distinctBy{it.key},error,failures.size),if(unidentified)0 else 1,failures.size,unidentified)
  }
  val rows=mutableListOf<AgentRow>()
  turns.forEachIndexed{n,t->
   val mine=placed.filter{it.turn==n};val items=mine.map{it.item}.toMutableList()
   if(t.reasoning.isNotEmpty())items+=AgentActivityItem("reasoning:$n","",true,t.reasoning.values.toList())
   val coverage=if(t.gap||t.conflict)AgentCoverage.INCOMPLETE else if(t.runs==0||!t.runsComplete||t.history)AgentCoverage.UNKNOWN else AgentCoverage.COMPLETE
   val out=t.rows.toMutableList()
   if(items.isNotEmpty()||t.busy){val activity=AgentRow("activity:$n","",activity=AgentActivity(mine.sumOf{it.calls},mine.any{it.uncertain}||n in ambiguous,coverage,t.busy,items,mine.sumOf{it.failed}));val answer=out.indexOfLast{it.role=="assistant"};out.add(if(answer<0)out.size else answer,activity)}
   rows+=out
   if(coverage==AgentCoverage.INCOMPLETE&&items.isNotEmpty()&&t.warnings.values.none{it.word==AgentWord.GAP})t.warnings["gap:activity:$n"]=AgentRow("gap:activity:$n","",AgentWord.GAP)
   rows+=t.warnings.values
  }
  return rows
 }
}

/** The same assistant-visible content used by the full Chat transcript. */
fun agentVisibleAssistantText(message:JSONObject):String {
 if(message.optString("role")!="assistant" || message.optString("display_kind") in setOf("reasoning","thinking","analysis","redacted_thinking","internal_reasoning")) return ""
 return AgentProjection.visibleContent(message)
}

/** Visible in-progress assistant text, using the same internal-event filtering as Chat. */
fun agentPartialResponse(run:JSONObject,events:List<JSONObject>):String {
 val id=run.optString("id");if(id.isBlank()||run.optString("status") !in setOf("queued","started","running"))return ""
 return AgentProjection.rows(emptyList(),listOf(run),mapOf(id to events)).firstOrNull{it.key=="partial:$id"}?.body.orEmpty()
}

/** Shared compact projection for secondary surfaces. Event coverage remains explicit. */
fun agentActivitySummary(history:List<JSONObject>,run:JSONObject,events:List<JSONObject>):String {
 val id=run.optString("id");if(id.isBlank())return ""
 return AgentProjection.rows(history,listOf(run),mapOf(id to events)).mapNotNull{row ->
  row.activity?.summary() ?: if(row.word==AgentWord.RUN_FAILED) AgentUi.word(AgentWord.RUN_FAILED)+if(row.text.isNotBlank()) ": "+row.text else "" else null
 }.distinct().joinToString(" · ")
}

/** Detail text shares Chat's projection and never hides incomplete coverage. */
fun agentActivityDetails(history:List<JSONObject>,run:JSONObject,events:List<JSONObject>):String {
 val id=run.optString("id");if(id.isBlank())return ""
 return AgentProjection.rows(history,listOf(run),mapOf(id to events)).mapNotNull{row ->
  row.activity?.let{activity->
   val details=activity.items.map{item->
    val name=if(item.reasoning)AgentUi.word(AgentWord.REASONING)else item.name.ifBlank{AgentUi.word(AgentWord.TOOL_ACTIVITY)}
    name+"\n"+(item.error ?: item.records.joinToString("\n\n"){it.raw})
   }
   (listOf(activity.summary())+details).joinToString("\n\n")
  }
 }.joinToString("\n\n")
}

/** Only this 24dp view animates. No text/layout/list invalidation per tick. */
internal class AgentBusyDots(context:Context,private val visibilityCheck:((View)->Boolean)?=null):View(context){
 private val main=android.os.Handler(android.os.Looper.getMainLooper());private val paint=android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);private val rect=android.graphics.Rect()
 private var busy=false;private var host=false;private var scheduled=false;private var phase=0
 internal var ticks=0;private set
 private val tick=object:Runnable{override fun run(){scheduled=false;if(allowed()){phase=(phase+1)%3;ticks++;invalidate();sync()}}}
 private fun allowed()=busy&&host&&LiveUpdates.active&&!LiveUpdates.authenticationBlocked&&(visibilityCheck?.invoke(this)?: (isAttachedToWindow&&isShown&&windowVisibility==VISIBLE&&getGlobalVisibleRect(rect)&&!rect.isEmpty))
 fun update(value:Boolean,active:Boolean){busy=value;host=active;visibility=if(value)VISIBLE else GONE;sync()}
 fun sync(){if(allowed()){if(!scheduled){scheduled=true;main.postDelayed(tick,450)}}else{main.removeCallbacks(tick);scheduled=false}}
 internal fun scheduled()=scheduled
 override fun onAttachedToWindow(){super.onAttachedToWindow();sync()}
 override fun onDetachedFromWindow(){main.removeCallbacks(tick);scheduled=false;super.onDetachedFromWindow()}
 override fun onVisibilityChanged(changedView:View,visibility:Int){super.onVisibilityChanged(changedView,visibility);if(isAttachedToWindow)sync()}
 override fun onWindowVisibilityChanged(visibility:Int){super.onWindowVisibilityChanged(visibility);sync()}
 override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){super.onSizeChanged(w,h,oldw,oldh);sync()}
 override fun onDraw(canvas:android.graphics.Canvas){super.onDraw(canvas);paint.color=UiStyle.current().muted;val radius=resources.displayMetrics.density*1.6f;for(i in 0..2){paint.alpha=if(i==phase)255 else 65;canvas.drawCircle(width*(i+1)/4f,height/2f,radius,paint)}}
}
internal class AgentActivityView(context:Context,private val command:EpocCommand,private val details:(AgentActivityItem)->Unit,private val allDetails:(AgentActivity)->Unit,private val failure:(AgentActivityItem)->Unit={details(it)}):LinearLayout(context){
 private val header=LinearLayout(context).apply{orientation=HORIZONTAL;gravity=android.view.Gravity.CENTER_VERTICAL;isFocusable=true;isClickable=true;tag=command;minimumHeight=dp(32)}
 private val label=TextView(context).apply{textSize=12f;maxLines=2}
 private val arrow=TextView(context).apply{textSize=13f}
 /** Small ink-inverted "!" shown while any call in this run failed. */
 private val failedMark=TextView(context).apply{text="!";textSize=10f;includeFontPadding=false;gravity=android.view.Gravity.CENTER;setTypeface(null,android.graphics.Typeface.BOLD);visibility=GONE}
 internal val dots=AgentBusyDots(context)
 private val expandedBox=LinearLayout(context).apply{orientation=VERTICAL}
 private var activity:AgentActivity?=null;private var expanded=false;private var active=false
 private fun dp(n:Int)=(n*resources.displayMetrics.density+.5f).toInt()
 init{orientation=VERTICAL;setPadding(dp(10),dp(2),dp(10),dp(2));header.addView(arrow,LayoutParams(dp(20),-2));header.addView(failedMark,LayoutParams(dp(14),dp(14)).apply{marginEnd=dp(6)});header.addView(label,LayoutParams(0,-2,1f));header.addView(dots,LayoutParams(dp(24),dp(14)));addView(header);addView(expandedBox)
  header.setOnClickListener{if(command.enabledNow?.invoke()!=false)command.action()}
  header.setOnKeyListener{_,key,event->when{key in setOf(KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_DPAD_CENTER,KeyEvent.KEYCODE_SPACE)->{if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0)header.performClick();true};key==KeyEvent.KEYCODE_ESCAPE&&expanded->{if(event.action==KeyEvent.ACTION_DOWN&&event.repeatCount==0)header.performClick();true};else->false}}
  header.accessibilityDelegate=object:View.AccessibilityDelegate(){override fun onInitializeAccessibilityNodeInfo(host:View,info:android.view.accessibility.AccessibilityNodeInfo){super.onInitializeAccessibilityNodeInfo(host,info);info.className=Button::class.java.name;info.isCheckable=true;info.isChecked=expanded;info.addAction(if(expanded)android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_COLLAPSE else android.view.accessibility.AccessibilityNodeInfo.AccessibilityAction.ACTION_EXPAND)};override fun performAccessibilityAction(host:View,action:Int,args:android.os.Bundle?):Boolean{if(action in setOf(android.view.accessibility.AccessibilityNodeInfo.ACTION_EXPAND,android.view.accessibility.AccessibilityNodeInfo.ACTION_COLLAPSE)){val target=action==android.view.accessibility.AccessibilityNodeInfo.ACTION_EXPAND;if(target!=expanded)header.performClick();return true};return super.performAccessibilityAction(host,action,args)}}
  Ui.watch(this,"activity-label"){presentation()};UiStyle.watch(this,"activity-theme"){label.setTextColor(UiStyle.current().muted);arrow.setTextColor(UiStyle.current().muted);failedMark.setTextColor(UiStyle.current().paper);failedMark.background=android.graphics.drawable.GradientDrawable().apply{setColor(UiStyle.current().ink);cornerRadius=UiStyle.current().cornerRadiusDp*resources.displayMetrics.density};setBackgroundColor(UiStyle.current().paper);dots.invalidate()}
 }
 fun bind(value:AgentActivity?,open:Boolean,hostActive:Boolean){val changed=activity!=value||expanded!=open;activity=value;expanded=open;active=hostActive;presentation();if(changed)expandedContent();dots.update(value?.busy==true&&active,active)}
 fun active(value:Boolean){active=value;presentation();dots.update(activity?.busy==true&&active,active)}
 fun expanded(value:Boolean){if(expanded!=value){expanded=value;presentation();expandedContent();requestLayout()}}
 private fun presentation(){val value=activity?:return;val displayed=value.copy(busy=value.busy&&active);label.text=displayed.summary();failedMark.visibility=if(value.failed>0)VISIBLE else GONE;arrow.text=if(expanded)"▾"else "▸";header.contentDescription=displayed.summary()+" · "+AgentUi.word(if(expanded)AgentWord.COLLAPSE else AgentWord.EXPAND);header.isSelected=expanded}
 private fun itemLabel(item:AgentActivityItem)=if(item.reasoning)AgentUi.word(AgentWord.REASONING)else item.name.ifBlank{AgentUi.word(AgentWord.TOOL_ACTIVITY)}
 private fun expandedContent(){expandedBox.removeAllViews();expandedBox.visibility=if(expanded)VISIBLE else GONE;val value=activity?:return;if(!expanded)return
  // Failed calls are listed first so they stay visible within the first three; they open their error.
  val shown=(value.items.filter{it.error!=null}+value.items.filter{it.error==null}).take(3)
  for(item in shown)expandedBox.addView(NativeToolbar.selector(context,EpocCommand(AgentUi.word(AgentWord.DETAILS),id="chat.agent.activity.detail.${agentHash(item.key)}"){if(item.error!=null)failure(item)else details(item)}){itemLabel(item)+" · "+(if(item.error!=null)AgentUi.word(AgentWord.FAILED)else item.records.size.toString())})
  if(value.items.size>3)expandedBox.addView(NativeToolbar.button(context,EpocCommand(AgentUi.word(AgentWord.ALL_ACTIVITY),id="chat.agent.activity.all"){allDetails(value)}))
 }
}
internal class AgentMessageView(context:Context):android.widget.FrameLayout(context){
 private var role="";private var body:String?=null
 fun bind(row:AgentRow){val next=row.body.orEmpty();if(role==row.role&&body==next)return;role=row.role.orEmpty();body=next;removeAllViews();val shown=if(next.length>24000)AgentUi.word(AgentWord.PREVIEW)+"\n"+next.takeLast(24000)else next;addView(chatBubble(context,JSONObject().put("text",shown).put("isOwn",role=="user").put("state","")));setOnLongClickListener{AgentUi.detail(context,next);true}}
}
internal class AgentRows(private val context:Context,private val onToggle:(Int)->Unit={}):BaseAdapter(){
 private var unreadKey:String?=null;private var rows=emptyList<AgentRow>();private var projected=emptyList<AgentRow>();private var admissionPending=false;private var scope="";private var active=false;private val views=mutableListOf<java.lang.ref.WeakReference<AgentActivityView>>();private var detailDialog:AlertDialog?=null
 internal var activityExpanded=false;private set
 val activityCommand=EpocCommand(AgentWord.ACTIVITY.nl,id="chat.agent.activity",group="Beeld",menuPath=listOf("Hermes"),enabledNow={rows.any{it.activity!=null}},checkedNow={activityExpanded}){toggleActivity()}
 fun setScope(value:String){if(scope!=value){scope=value;activityExpanded=false;dismissDetails();setActive(false)}}
 fun update(next:List<AgentRow>){projected=next;applyRows()}
 fun setUnread(key:String?){if(unreadKey!=key){unreadKey=key;applyRows()}}
 fun setAdmissionPending(value:Boolean){if(admissionPending!=value){admissionPending=value;applyRows()}}
 private fun applyRows(){
  val marked=projected.flatMap{if(it.key==unreadKey)listOf(AgentRow("unread-divider",""),it)else listOf(it)}
  val next=if(!admissionPending)marked else if(marked.any{it.activity!=null}){
   val last=marked.indexOfLast{it.activity!=null};marked.mapIndexed{n,r->if(n==last)r.copy(activity=r.activity!!.copy(busy=true))else r}
  }else marked+AgentRow("activity","",activity=AgentActivity(0,false,AgentCoverage.UNKNOWN,true,emptyList()))
  if(rows==next)return
  rows=next;if(rows.none{it.activity!=null})views.mapNotNull{it.get()}.forEach{it.bind(null,false,false)}
  notifyDataSetChanged()
 }

 fun setActive(value:Boolean){active=value;views.removeAll{it.get()==null};views.mapNotNull{it.get()}.forEach{it.active(value)}}
 fun viewport(){views.mapNotNull{it.get()}.forEach{it.dots.sync()}}
 fun dismissDetails(){detailDialog?.dismiss();detailDialog=null}
 private fun toggleActivity(){val index=rows.indexOfLast{it.activity!=null};if(index<0)return;activityExpanded=!activityExpanded;views.mapNotNull{it.get()}.forEach{it.expanded(activityExpanded)};onToggle(index)}
 private fun itemName(item:AgentActivityItem)=if(item.reasoning)AgentUi.word(AgentWord.REASONING)else item.name.ifBlank{AgentUi.word(AgentWord.TOOL_ACTIVITY)}
 private fun itemDetails(item:AgentActivityItem,offset:Int=0){val page=item.records.drop(offset).take(50);val labels=page.map{it.key}.toMutableList();if(offset>0)labels+=AgentUi.word(AgentWord.PREVIOUS);if(offset+page.size<item.records.size)labels+=AgentUi.word(AgentWord.NEXT)
  detailDialog=EpocDialogBuilder(context).titleUi{itemName(item)}.setItems(labels.toTypedArray()){_,n->if(n<page.size)detailDialog=AgentUi.detail(context,page[n].raw)else if(offset>0&&n==page.size)itemDetails(item,(offset-50).coerceAtLeast(0))else itemDetails(item,offset+50)}.negativeUi("Sluiten",null).showUi()
 }
 private fun showFailure(item:AgentActivityItem){dismissDetails();detailDialog=AgentUi.detail(context,item.error.orEmpty())}
 private fun allDetails(value:AgentActivity,offset:Int=0){val page=value.items.drop(offset).take(50);val labels=page.map{itemName(it)+" · "+(if(it.error!=null)AgentUi.word(AgentWord.FAILED)else it.records.size.toString())}.toMutableList();if(offset>0)labels+=AgentUi.word(AgentWord.PREVIOUS);if(offset+page.size<value.items.size)labels+=AgentUi.word(AgentWord.NEXT)
  detailDialog=EpocDialogBuilder(context).titleUi{AgentUi.word(AgentWord.ACTIVITY)}.setItems(labels.toTypedArray()){_,n->if(n<page.size){if(page[n].error!=null)showFailure(page[n])else itemDetails(page[n])}else if(offset>0&&n==page.size)allDetails(value,(offset-50).coerceAtLeast(0))else allDetails(value,offset+50)}.negativeUi("Sluiten",null).showUi()
 }
 override fun getCount()=rows.size
 override fun getItem(position:Int)=rows[position]
 override fun getItemId(position:Int)=position.toLong()
 override fun getViewTypeCount()=4
 override fun getItemViewType(position:Int)=if(rows[position].key=="unread-divider")3 else if(rows[position].activity!=null)2 else if(rows[position].role!=null)1 else 0
 override fun getView(position:Int,convertView:View?,parent:ViewGroup):View{
  val row=rows[position]
  if(row.key=="unread-divider")return unreadDivider(context)
  if(row.activity!=null){val view=convertView as?AgentActivityView?:AgentActivityView(context,activityCommand,{itemDetails(it)},{allDetails(it)},{showFailure(it)}).also{views+=java.lang.ref.WeakReference(it)};view.bind(row.activity,activityExpanded,active);return view}
  if(row.role!=null)return(convertView as?AgentMessageView?:AgentMessageView(context)).apply{bind(row)}
  return(convertView as?TextView?:PocketEmoji.view(context).apply{setPadding(12,8,12,8);textSize=14f;setTextIsSelectable(true);UiStyle.watch(this,"agent-row-theme"){setTextColor(UiStyle.current().ink);setBackgroundColor(UiStyle.current().paper)}}).apply{Ui.watch(this,"agent-row"){PocketEmoji.bind(this,(row.word?.let{AgentUi.word(it)+"\n"}?:"")+(if(row.text.length>24000)AgentUi.word(AgentWord.PREVIEW)+"\n"+row.text.takeLast(24000)else row.text))};setOnLongClickListener{AgentUi.detail(context,row.text);true}}
 }
}

internal fun agentFailureLabel(error:AgentFailure)=when {
 error.code=="agent_provider_unsupported"->UiStyle.label("This provider needs a supported adapter. Choose another source.","Deze provider vereist een ondersteunde adapter. Kies een andere bron.")
 error.code=="agent_session_binding_changed"->UiStyle.label("This session belongs to a different source binding. Check the source before opening it.","Deze sessie hoort bij een andere bronbinding. Controleer de bron voordat je opent.")
 error.status in listOf(401,403)->UiStyle.label("Agent access is unavailable. Check your Core server and source access.","Agenttoegang is niet beschikbaar. Controleer je Core-server en toegang tot de bron.")
 error.code=="agent_local_storage_error"->UiStyle.label("The session could not be saved locally. Keep this view open and try again.","De sessie kon niet lokaal worden opgeslagen. Houd deze weergave open en probeer opnieuw.")
 else->UiStyle.label("Agent unavailable. Your cached session is retained; try Refresh.","Agent niet beschikbaar. Je opgeslagen sessie blijft bewaard; kies Vernieuwen.")
}
