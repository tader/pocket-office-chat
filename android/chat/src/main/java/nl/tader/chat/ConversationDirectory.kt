package nl.tader.chat

import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject
import nl.tader.toolkit.Ui

/** Main-thread coordinator. Discovery never runs in the search/typing path.
 * Pages are committed independently, sources alternate fairly, and suspended or
 * blocked sources do not prevent the other sources from completing.
 */
internal class ConversationDirectory(
 private val request:(String,(JSONObject)->Unit,(String)->Unit)->Unit,
 private val save:(JSONArray,()->Unit,(String)->Unit)->Unit,
 private val active:()->Boolean,
 private val readable:(String)->Boolean,
 private val binding:()->String,
 private val completed:(String)->Long,
 private val complete:(String,Long)->Unit,
 private val updated:()->Unit,
 private val status:(String)->Unit,
 private val finished:()->Unit={},
 private val now:()->Long=System::currentTimeMillis
){
 private data class Scan(val source:JSONObject,var cursor:String?=null,val seen:MutableSet<String> = mutableSetOf(),var pages:Int=0)
 private var generation=0
 private var running=false
 private var sourceBinding=""
 private var sources=listOf<JSONObject>()
 private var sourcesAt=0L
 private val retry=mutableMapOf<String,Long>()
 private val queue=java.util.ArrayDeque<Scan>()
 private var count=0
 private var hadErrors=false
 private var lastStatus:()->String={""}
 val message get()=lastStatus()
 private fun report(text:String){lastStatus={Ui.text(text)};status(message)}
 private fun report(render:()->String){lastStatus=render;status(message)}
 private fun key(s:JSONObject)="${binding()}|${s.getString("id")}|${s.optString("connectionId")}"
 private fun eligible(s:JSONObject)=s.optBoolean("enabled",true)&&readable(s.optString("connectionId"))
 private fun valid(run:Int,server:String)=run==generation&&server==binding()&&active()
 fun cancel(){generation++;running=false;queue.clear();report("Bijwerken gepauzeerd; opgeslagen gesprekken blijven beschikbaar.")}
 fun invalidate(){cancel();sourcesAt=0;sources=emptyList()}
 fun refresh(force:Boolean=false,sourceId:String?=null){
  if(!active()||running)return
  val server=binding();if(server!=sourceBinding){sources=emptyList();sourcesAt=0;retry.clear();sourceBinding=server}
  val run=++generation;running=true;count=0;hadErrors=false
  fun start(rows:List<JSONObject>){
   if(!valid(run,server)){if(run==generation)cancel();return}
   queue.clear()
   rows.filter{sourceId==null||it.optString("id")==sourceId}.filter{eligible(it)}.forEach{s->
    val k=key(s);if((retry[k]?:0)<=now()&&(force||completed(k)==0L||now()-completed(k)>=15*60*1000L))queue.add(Scan(s))
   }
   if(queue.isEmpty()){running=false;report("");return}
   report("Gesprekslijst bijwerken…");next(run,server)
  }
  if(!force&&sources.isNotEmpty()&&now()-sourcesAt<60*1000){start(sources);return}
  request("/v1/chat/sources",{v->
   if(!valid(run,server)){if(run==generation)cancel();return@request}
   try{val rows=v.getJSONArray("sources");sources=(0 until rows.length()).map{rows.getJSONObject(it)};sourcesAt=now();start(sources)}catch(e:Exception){running=false;report("Gesprekslijst onvolledig: ongeldig serverantwoord.")}
  },{error->if(run==generation){running=false;report{Ui.format("Gesprekslijst niet bijgewerkt: %1\$s",Ui.errorText(error))}}})
 }
 private fun next(run:Int,server:String){
  if(!valid(run,server)){if(run==generation)cancel();return}
  val scan=queue.pollFirst()
  if(scan==null){running=false;report(if(hadErrors)"Een bron kon niet volledig worden bijgewerkt; opgeslagen gesprekken blijven beschikbaar." else "");finished();return}
  if(!eligible(scan.source)){next(run,server);return}
  val source=scan.source;val id=source.getString("id");val label=source.optString("label",id)
  report{Ui.format("%1\$s bijwerken… (%2\$s)",label,Ui.count("chat_directory",count))}
  val path="/v1/chat/sources/${Uri.encode(id)}/conversations"+(scan.cursor?.let{"?cursor=${Uri.encode(it)}"}?:"")
  fun failed(error:String){if(run!=generation)return;hadErrors=true;retry[key(source)]=now()+60*1000;report{label+": "+Ui.errorText(error)};next(run,server)}
  request(path,{v->
   if(!valid(run,server)){if(run==generation)cancel();return@request}
   if(!eligible(source)){next(run,server);return@request}
   try{
    val rows=v.getJSONArray("conversations")
    for(n in 0 until rows.length()){val c=rows.getJSONObject(n);require(c.optString("sourceId")==id&&c.optString("connectionId")==source.optString("connectionId")){"Gesprek hoort bij een andere bron"}}
    val raw=v.opt("nextCursor");require(raw==null||raw==JSONObject.NULL||raw is String){"Ongeldige vervolgpaginacursor"}
    val cursor=(raw as? String)?.takeIf{it.isNotEmpty()}
    require(cursor==null||cursor.length<=16384&&cursor!=scan.cursor&&cursor !in scan.seen){"Herhaalde of ongeldige vervolgpaginacursor"}
    require(++scan.pages<=1000){"Te veel gesprekspagina’s; lijst is nog onvolledig"}
    save(rows,{
     if(!valid(run,server)){if(run==generation)cancel();return@save}
     count+=rows.length();updated()
     if(cursor==null){complete(key(source),now());retry.remove(key(source))}else{scan.seen.add(cursor);scan.cursor=cursor;queue.addLast(scan)}
     next(run,server)
    },{error->failed(error)})
   }catch(e:Exception){failed(e.message?:"Ongeldige gesprekspagina")}
  },{error->failed(error)})
 }
}
