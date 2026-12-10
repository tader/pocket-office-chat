package nl.tader.agent

import android.app.Dialog
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.LruCache
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import nl.tader.toolkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.Executors

/** Markdown tables and images inside agent messages, shared by the Agent app and the Core context popup.
 *  Provider text is never interpreted beyond pipe tables and `![alt](src)` images; everything else stays plain text.
 *  data: images decode locally. https images load only after an explicit tap, directly and without credentials. */
object AgentRichText {
 sealed class Block {
  data class Text(val text:String):Block()
  /** [align]: -1 left, 0 centre, 1 right per column. */
  data class Table(val header:List<String>,val rows:List<List<String>>,val align:List<Int>):Block()
  data class Image(val src:String,val alt:String):Block()
 }
 const val MAX_COLUMNS=24
 const val MAX_ROWS=400
 private const val MAX_CELL=600
 private const val MAX_DATA_URL=12*1024*1024
 private const val MAX_REMOTE_BYTES=8*1024*1024
 private val imagePattern=Regex("!\\[([^\\]\\n]{0,200})\\]\\(\\s*(data:image/[a-zA-Z0-9.+-]+;base64,[A-Za-z0-9+/=\\s]+|https?://[^\\s)]+)(?:\\s+\"[^\"\\n]*\")?\\s*\\)")
 private val separatorCell=Regex("^\\s*:?-+:?\\s*$")

 /** Message content (string or provider content blocks) as text; image blocks become `![image](src)` lines. */
 fun markdown(value:Any?):String=when(value){
  is String->value
  is JSONArray->(0 until value.length()).mapNotNull{n->val b=value.opt(n);when{
   b is String->b
   b is JSONObject&&b.optString("type") in setOf("text","input_text","output_text")->b.optString("text")
   b is JSONObject->imageSource(b)?.let{"![${b.optString("alt","image").take(80).replace("]","")}]($it)"}?:"[${b.optString("type","attachment")}]"
   else->null
  }}.joinToString("\n")
  null,JSONObject.NULL->""
  else->value.toString()
 }
 /** OpenAI (image_url/input_image), Anthropic (image + source) and plain {type:image,url} blocks. */
 fun imageSource(b:JSONObject):String?{
  val type=b.optString("type");if(type !in setOf("image","image_url","input_image","output_image"))return null
  val url=(b.opt("image_url") as? JSONObject)?.optString("url")?:(b.opt("image_url") as? String)?:b.optString("url").takeIf{it.isNotBlank()}
  val source=b.optJSONObject("source")
  val candidate=url?:when(source?.optString("type")){
   "base64"->source.optString("media_type").takeIf{it.startsWith("image/")}?.let{"data:$it;base64,"+source.optString("data")}
   "url"->source.optString("url")
   else->null
  }
  return candidate?.trim()?.takeIf{it.startsWith("data:image/")||it.startsWith("https://")||it.startsWith("http://")}
 }

 fun parse(text:String):List<Block>{
  val out=mutableListOf<Block>();val buffer=StringBuilder();var fence:String?=null
  fun flush(){if(buffer.isNotEmpty()){val t=buffer.toString().trimEnd();if(t.isNotBlank())out+=Block.Text(t);buffer.setLength(0)}}
  fun appendText(line:String){
   var at=0
   for(m in imagePattern.findAll(line)){
    buffer.append(line,at,m.range.first);if(buffer.isNotBlank())flush()else buffer.setLength(0)
    out+=Block.Image(m.groupValues[2].replace(Regex("\\s"),""),m.groupValues[1].trim());at=m.range.last+1
   }
   buffer.append(line,at,line.length).append('\n')
  }
  val lines=text.replace("\r\n","\n").split('\n');var i=0
  while(i<lines.size){
   val line=lines[i];val trimmed=line.trimStart()
   if(trimmed.startsWith("```")||trimmed.startsWith("~~~")){val mark=trimmed.take(3);fence=if(fence==null)mark else if(fence==mark)null else fence;buffer.append(line).append('\n');i++;continue}
   if(fence==null&&i+1<lines.size&&line.contains('|')){
    val header=cells(line);val sep=cells(lines[i+1])
    if(header.size>=2&&sep.size==header.size&&sep.all{separatorCell.matches(it)}){
     flush()
     val align=sep.map{val l=it.trim().startsWith(':');val r=it.trim().endsWith(':');if(l&&r)0 else if(r)1 else -1}
     val rows=mutableListOf<List<String>>();var j=i+2
     while(j<lines.size&&lines[j].contains('|')&&lines[j].isNotBlank()){if(rows.size<MAX_ROWS)rows+=cells(lines[j]).let{c->List(header.size){n->c.getOrElse(n){""}}};j++}
     out+=Block.Table(header.take(MAX_COLUMNS),rows.map{it.take(MAX_COLUMNS)},align.take(MAX_COLUMNS));i=j;continue
    }
   }
   if(fence==null)appendText(line)else buffer.append(line).append('\n')
   i++
  }
  flush();return out
 }
 internal fun cells(line:String):List<String>{
  var s=line.trim();if(s.startsWith("|"))s=s.drop(1);if(s.endsWith("|")&&!s.endsWith("\\|"))s=s.dropLast(1)
  val out=mutableListOf<String>();val cell=StringBuilder();var n=0
  while(n<s.length){val c=s[n];if(c=='\\'&&n+1<s.length&&s[n+1]=='|'){cell.append('|');n+=2;continue};if(c=='|'){out+=clean(cell.toString());cell.setLength(0)}else cell.append(c);n++}
  out+=clean(cell.toString());return out
 }
 private fun clean(cell:String)=cell.trim().replace(Regex("(\\*\\*|__)(.+?)\\1"),"$2").replace(Regex("`([^`]*)`"),"$1").replace("<br>","\n").replace("<br/>","\n").take(MAX_CELL)

 /** Keeps the newest [limit] characters of text; tables and images always survive whole. */
 fun bounded(blocks:List<Block>,limit:Int):Pair<List<Block>,Boolean>{
  var total=0;val kept=ArrayDeque<Block>();var cut=false
  for(b in blocks.asReversed()){
   val size=when(b){is Block.Text->b.text.length;is Block.Table->(b.header+b.rows.flatten()).sumOf{it.length};is Block.Image->0}
   if(total+size<=limit){kept.addFirst(b);total+=size}
   else{cut=true;if(b is Block.Text&&total<limit)kept.addFirst(Block.Text(b.text.takeLast(limit-total)));break}
  }
  return kept.toList() to cut
 }

 /** One vertical view per message. [compact] uses the popup's smaller type. */
 fun view(context:Context,text:String,compact:Boolean=false,limit:Int=24000):LinearLayout{
  val (blocks,cut)=bounded(parse(text),limit)
  return LinearLayout(context).apply{
   orientation=LinearLayout.VERTICAL
   if(cut)addView(textView(context,AgentUi.word(AgentWord.PREVIEW),compact).apply{setTypeface(typeface,Typeface.ITALIC)})
   for(b in blocks)when(b){
    is Block.Text->addView(textView(context,b.text,compact))
    is Block.Table->addView(table(context,b,compact),LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(context,3);bottomMargin=dp(context,3)})
    is Block.Image->addView(image(context,b,compact),LinearLayout.LayoutParams(-2,-2).apply{topMargin=dp(context,3);bottomMargin=dp(context,3)})
   }
  }
 }
 /** Same flat bubble as human chat, but wide enough for tables (92%, at most 720dp). */
 fun bubble(context:Context,text:String,own:Boolean,compact:Boolean=false):View{
  val content=view(context,text,compact)
  val bubble=object:LinearLayout(context){
   override fun onMeasure(widthSpec:Int,heightSpec:Int){val cap=(MeasureSpec.getSize(widthSpec)*.92f).toInt().coerceAtMost(dp(context,720));super.onMeasure(MeasureSpec.makeMeasureSpec(cap,MeasureSpec.AT_MOST),heightSpec)}
  }.apply{
   orientation=LinearLayout.VERTICAL;tag=if(own)"agent-message-user" else "agent-message-agent"
   contentDescription=if(own)UiStyle.label("Your message","Jouw bericht")else UiStyle.label("Agent message","Agentbericht")
   if(compact)setPadding(dp(context,8),dp(context,5),dp(context,8),dp(context,5))else setPadding(dp(context,12),dp(context,8),dp(context,12),dp(context,6))
   UiStyle.watch(this,"agent-bubble-theme"){val t=UiStyle.current();background=GradientDrawable().apply{setColor(if(own)t.selection else t.surface);cornerRadius=dp(context,t.cornerRadiusDp).toFloat()}}
   addView(content)
  }
  return FrameLayout(context).apply{setPadding(dp(context,if(compact)2 else 8),dp(context,2),dp(context,if(compact)2 else 8),dp(context,2));addView(bubble,FrameLayout.LayoutParams(-2,-2,if(own)Gravity.END else Gravity.START))}
 }
 private fun dp(context:Context,n:Int)=(n*context.resources.displayMetrics.density+.5f).toInt()
 private fun textView(context:Context,text:String,compact:Boolean)=PocketEmoji.view(context).apply{
  PocketEmoji.bind(this,text);textSize=if(compact)14f else 15f;setTextIsSelectable(true)
  UiStyle.watch(this,"agent-rich-text"){setTextColor(UiStyle.current().ink)}
 }
 private fun table(context:Context,t:Block.Table,compact:Boolean):View{
  val grid=TableLayout(context).apply{tag="agent-table";isStretchAllColumns=false}
  fun row(values:List<String>,header:Boolean){
   val r=TableRow(context)
   values.forEachIndexed{n,v->r.addView(TextView(context).apply{
    text=v;textSize=if(compact)12f else 13f;setTextIsSelectable(true);maxWidth=dp(context,280)
    setPadding(dp(context,6),dp(context,2),dp(context,6),dp(context,2))
    gravity=when(t.align.getOrElse(n){-1}){1->Gravity.END;0->Gravity.CENTER_HORIZONTAL;else->Gravity.START}
    if(header)setTypeface(typeface,Typeface.BOLD)
    UiStyle.watch(this,"agent-table-cell"){val s=UiStyle.current();setTextColor(s.ink);background=GradientDrawable().apply{setColor(if(header)s.surface else s.paper);setStroke(1,s.border)}}
   })}
   grid.addView(r)
  }
  row(t.header,true);t.rows.forEach{row(it,false)}
  grid.contentDescription=UiStyle.label("Table, ${t.rows.size} rows","Tabel, ${t.rows.size} rijen")
  return HorizontalScrollView(context).apply{isHorizontalScrollBarEnabled=true;isFillViewport=false;addView(grid)}
 }

 // Image loading: bounded, sampled, off the UI thread, and cached so re-rendered transcripts do not decode again.
 private val main=Handler(Looper.getMainLooper())
 private val loader=Executors.newFixedThreadPool(2){r->Thread(r,"agent-images").apply{isDaemon=true}}
 private val cache=object:LruCache<String,Bitmap>(24*1024*1024){override fun sizeOf(key:String,value:Bitmap)=value.byteCount}
 /** https sources the user chose to load in this process; later renders show them without asking again. */
 private val approved=java.util.Collections.synchronizedSet(mutableSetOf<String>())
 private fun key(src:String)=agentHash(src)

 private fun image(context:Context,b:Block.Image,compact:Boolean):View{
  val maxHeight=dp(context,if(compact)160 else 240)
  val holder=FrameLayout(context).apply{tag="agent-image"}
  val picture=ImageView(context).apply{adjustViewBounds=true;this.maxHeight=maxHeight;maxWidth=dp(context,480);scaleType=ImageView.ScaleType.FIT_START;contentDescription=b.alt.ifBlank{UiStyle.label("Image","Afbeelding")};isFocusable=true;visibility=View.GONE}
  val label=Button(context).apply{isAllCaps=false;textSize=12f;minHeight=dp(context,36);minimumHeight=minHeight}
  holder.addView(picture);holder.addView(label)
  fun show(bitmap:Bitmap){picture.setImageBitmap(bitmap);picture.visibility=View.VISIBLE;label.visibility=View.GONE;picture.setOnClickListener{enlarge(context,bitmap,b.alt)};picture.setOnKeyListener{_,k,e->if(e.action==KeyEvent.ACTION_UP&&k in setOf(KeyEvent.KEYCODE_ENTER,KeyEvent.KEYCODE_SPACE)){enlarge(context,bitmap,b.alt);true}else false}}
  fun failed(){label.text=UiStyle.label("Image unavailable","Afbeelding niet beschikbaar");label.isEnabled=false}
  fun load(){
   label.text=UiStyle.label("Loading image…","Afbeelding laden…");label.isEnabled=false
   val src=b.src;loader.execute{val bitmap=try{decode(src)}catch(_:Throwable){null};main.post{if(bitmap!=null){cache.put(key(src),bitmap);show(bitmap)}else failed()}}
  }
  cache.get(key(b.src))?.let{show(it);return holder}
  when{
   b.src.startsWith("data:image/")->load()
   b.src.startsWith("https://")&&b.src in approved->load()
   b.src.startsWith("https://")->{val host=runCatching{java.net.URI(b.src).host}.getOrNull().orEmpty()
    label.text=UiStyle.label("Load image · $host","Afbeelding laden · $host");label.setOnClickListener{approved+=b.src;load()}}
   else->{label.text=UiStyle.label("Image not loaded (insecure link)","Afbeelding niet geladen (onveilige link)");label.isEnabled=false}
  }
  return holder
 }
 private fun enlarge(context:Context,bitmap:Bitmap,alt:String){
  val dialog=Dialog(context)
  val view=ImageView(context).apply{setImageBitmap(bitmap);adjustViewBounds=true;scaleType=ImageView.ScaleType.FIT_CENTER;contentDescription=alt;setBackgroundColor(UiStyle.current().paper);setOnClickListener{dialog.dismiss()}}
  dialog.setContentView(view);dialog.window?.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT)
  context.applicationContext.let{if(context !is android.app.Activity)dialog.window?.setType(android.view.WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY)}
  dialog.setOnKeyListener{d,k,e->if(e.action==KeyEvent.ACTION_UP&&k in setOf(KeyEvent.KEYCODE_ESCAPE,KeyEvent.KEYCODE_BACK,KeyEvent.KEYCODE_ENTER)){d.dismiss();true}else false}
  runCatching{dialog.show()}
 }
 internal fun decode(src:String):Bitmap?{
  val bytes=if(src.startsWith("data:image/")){
   val comma=src.indexOf(',');if(comma<0||src.length>MAX_DATA_URL)return null
   Base64.decode(src.substring(comma+1),Base64.DEFAULT)
  }else fetch(src)?:return null
  return sampled(bytes)
 }
 private fun sampled(bytes:ByteArray,maxSide:Int=1600):Bitmap?{
  val bounds=BitmapFactory.Options().apply{inJustDecodeBounds=true};BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
  if(bounds.outWidth<=0||bounds.outHeight<=0)return null
  var sample=1;while(maxOf(bounds.outWidth,bounds.outHeight)/sample>maxSide)sample*=2
  return BitmapFactory.decodeByteArray(bytes,0,bytes.size,BitmapFactory.Options().apply{inSampleSize=sample})
 }
 /** https only, at most three https redirects, image content types, bounded size, no cookies or Pocket credentials. */
 private fun fetch(start:String):ByteArray?{
  var url=java.net.URL(start)
  repeat(4){
   if(url.protocol!="https")return null
   val c=url.openConnection() as javax.net.ssl.HttpsURLConnection
   try{
    c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=15000;c.useCaches=false;c.setRequestProperty("Accept","image/*")
    val code=c.responseCode
    if(code in 300..399){val next=c.getHeaderField("Location")?:return null;url=java.net.URL(url,next);return@repeat}
    if(code!=200||c.contentType?.lowercase()?.startsWith("image/")!=true||c.contentLengthLong>MAX_REMOTE_BYTES)return null
    c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(16384);while(true){val n=input.read(buf);if(n<0)break;out.write(buf,0,n);if(out.size()>MAX_REMOTE_BYTES)return null};return out.toByteArray()}
   }finally{c.disconnect()}
  }
  return null
 }
}
