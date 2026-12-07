package nl.tader.network
import android.content.Context
import android.os.*
import android.security.keystore.*
import android.util.Base64
import org.json.JSONObject
import java.net.*
import java.security.KeyStore
import java.util.concurrent.Executors
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
/** Only expose known, bounded server error codes; never display arbitrary response bodies. */
internal fun serverFailure(status:Int,body:String):String {
 val details=setOf("email_account_disabled","Email operation not available for this account","permission_denied","authentication_required","switchboard_auth_required","access_revoked","rate_limited")
 val code=body.trim().takeIf{it in details}?:if(status==403&&body.contains("error code: 1010",ignoreCase=true))"cloudflare_1010" else null
 return "Serverfout $status"+(code?.let{" ($it)"}?:"")
}
class OfficeTransport(context:Context){
 private data class Settings(val url:String,val token:String,val iv:String)
 private fun settings():Settings?=synchronized(settingsLock){if(!configured())null else Settings(url(),prefs.getString("token","")?:"",prefs.getString("iv","")?:"")}
 private fun credentials(s:Settings?):Pair<String,String>?{if(s==null)return null;val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,Base64.decode(s.iv,2)));return s.url to String(cipher.doFinal(Base64.decode(s.token,2)),Charsets.UTF_8)}
 fun liveConnection(listener:LiveConnection.Listener)=LiveConnection(prefs,{credentials(settings())},listener)
 private val appContext=context.applicationContext
 private val prefs=context.getSharedPreferences("chat-server",0)
 private val main=Handler(Looper.getMainLooper())
 private companion object { val worker=Executors.newSingleThreadExecutor();val directoryWorker=Executors.newSingleThreadExecutor();val activeWorker=Executors.newSingleThreadExecutor();val settingsLock=Any();val bindingWorker=Executors.newSingleThreadExecutor();var datasetChecks=0 }
 internal fun withBinding(expected:String,action:()->Unit)=synchronized(settingsLock){require(activeBinding()==expected){"Binding changed"};action()}
 internal fun activeBinding():String{val values=prefs.all;val url=values["url"] as? String?:"";val token=values["token"] as? String?:return "";return if(url.isEmpty())""else url+"\u0000"+token+"\u0000"+(values["iv"] as? String?:"")}
 /** Opaque credential-generation key; does not expose the device token. */
 fun bindingKey()=bindingHash(activeBinding())
 fun captureBinding():Pair<String,String> = synchronized(settingsLock){bindingKey() to url()}
 /** Configuration cannot change while the native verifier/enrollment is queued. */
 fun verifyDatasetBinding(expectedKey:String,operation:((()->Unit)->Unit),failure:(String)->Unit){
  val acquired=synchronized(settingsLock){if(bindingKey()!=expectedKey)false else{datasetChecks++;true}}
  if(!acquired){failure("Server changed");return}
  val finished=java.util.concurrent.atomic.AtomicBoolean()
  val release:()->Unit={if(finished.compareAndSet(false,true))synchronized(settingsLock){datasetChecks--}}
  try{operation(release)}catch(_:Exception){release();failure("Dataset verification failed")}
 }
 internal fun dispatchBoundResult(expectedKey:String?,value:JSONObject?,error:String?,success:(JSONObject)->Unit,failure:(String)->Unit){
  if(expectedKey!=null&&bindingKey()!=expectedKey)failure("Server changed")
  else if(value!=null)success(value)else failure(error?:"Verbinding mislukt")
 }
 fun requestBound(expectedKey:String,path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit)=requestOn(worker,path,body,success,failure,expectedKey)
 /** Separate, bounded control IO: history/discovery cannot delay a tab release. */
 internal fun activeInterest(body:JSONObject,done:(Int,Long)->Unit){val snapshot=settings();activeWorker.execute{
  var status=0;var retry=0L
  try{val pair=credentials(snapshot);if(pair!=null){val c=URL(pair.first+"/v1/chat/active").openConnection()as HttpURLConnection;try{
   c.instanceFollowRedirects=false;c.connectTimeout=3000;c.readTimeout=3000;c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Authorization","Bearer ${pair.second}");c.setRequestProperty("Content-Type","application/json");c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}
   status=c.responseCode;retry=c.getHeaderField("Retry-After")?.toLongOrNull()?.coerceIn(1,86400)?.times(1000)?:0
  }finally{c.disconnect()}}}catch(_:java.security.GeneralSecurityException){status=401}catch(_:Exception){}
  val result=status;val delay=retry;main.post{done(result,delay)}
 }}
 private fun key():SecretKey{val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)};return (ks.getKey("pocket-server",null) as? SecretKey)?:KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{init(KeyGenParameterSpec.Builder("pocket-server",KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())}.generateKey()}
 fun url()=prefs.getString("url","")?:""
 fun configured()=url().isNotEmpty()&&prefs.contains("token")
 fun configure(url:String,token:String){val normalized=url.trim().trimEnd('/');val parsed=URL(normalized);require(parsed.protocol=="https"||parsed.protocol=="http"&&parsed.host in listOf("localhost","127.0.0.1")){"Gebruik HTTPS (HTTP alleen lokaal)."};require(parsed.userInfo==null&&parsed.query==null&&parsed.ref==null){"Ongeldige URL"};require(token.isNotBlank()||normalized==this.url()&&configured()){"Vul het apparaattoken in"};synchronized(settingsLock){check(datasetChecks==0){"Servercontrole bezig; probeer opnieuw"};val edit=prefs.edit().putString("url",normalized);if(token.isNotBlank()){val cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key());edit.putString("token",Base64.encodeToString(cipher.doFinal(token.toByteArray(Charsets.UTF_8)),2)).putString("iv",Base64.encodeToString(cipher.iv,2))};check(edit.commit()){"Serverinstelling kon niet worden opgeslagen"}}}

 fun probe(url:String,token:String,success:(JSONObject)->Unit,failure:(String)->Unit){
  val normalized=url.trim().trimEnd('/');try{val parsed=URL(normalized);require((parsed.protocol=="https"||parsed.protocol=="http"&&parsed.host in listOf("localhost","127.0.0.1"))&&parsed.userInfo==null&&parsed.query==null&&parsed.ref==null){"Gebruik een geldige HTTPS-server"};if(normalized==this.url()&&token.isBlank()){request("/v1/capabilities",null,success,failure);return};require(token.isNotBlank()){"Vul het apparaattoken in"}}catch(e:Exception){failure(e.message?:"Ongeldige server");return}
  worker.execute{try{val c=URL(normalized+"/v1/capabilities").openConnection()as HttpURLConnection;try{c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=15000;c.setRequestProperty("Authorization","Bearer $token");check(c.responseCode==200){"Serverfout ${c.responseCode}"};val result=JSONObject(c.inputStream.bufferedReader().use{it.readText()});main.post{success(result)}}finally{c.disconnect()}}catch(e:Exception){main.post{failure(e.message?:"Verbinding mislukt")}}}
 }
 fun <T> withBindingKey(expected:String,action:()->T):T=synchronized(settingsLock){check(bindingKey()==expected){"chat_binding_changed"};action()}
 /** Blocking, bounded IO for a Core-owned IPC worker. Never call on the UI thread. */
 fun exchangeBound(expectedKey:String,path:String,body:JSONObject?=null,admit:()->Unit={},headers:Map<String,String> = emptyMap()):JSONObject {
  require(android.os.Looper.myLooper()!=android.os.Looper.getMainLooper())
  val snapshot=synchronized(settingsLock){check(bindingKey()==expectedKey){"server_changed"};settings()}
  val pair=credentials(snapshot)?:error("server_not_configured")
  val c=URL(pair.first+path).openConnection() as HttpURLConnection
  try {
   c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=30000
   c.setRequestProperty("Authorization","Bearer ${pair.second}");headers.forEach{(name,value)->c.setRequestProperty(name,value)}
   if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json");admit();c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}}
   if(body==null)admit()
   check(c.responseCode in 200..299){"server_http_${c.responseCode}"}
   val bytes=c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buffer=ByteArray(8192);while(true){val n=input.read(buffer);if(n<0)break;check(out.size()+n<=384*1024){"server_reply_too_large"};out.write(buffer,0,n)};out.toByteArray()}
   check(bindingKey()==expectedKey){"server_changed"}
   return JSONObject(String(bytes,Charsets.UTF_8))
  }finally{c.disconnect()}
 }

 fun request(path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit)=requestOn(worker,path,body,success,failure)
 internal fun directory(path:String,success:(JSONObject)->Unit,failure:(String)->Unit)=requestOn(directoryWorker,path,null,success,failure)
 private fun requestOn(executor:java.util.concurrent.Executor,path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit,expectedKey:String?=null){
  val snapshot=synchronized(settingsLock){if(expectedKey==null||bindingKey()==expectedKey)settings()else null}
  if(expectedKey!=null&&snapshot==null){main.post{failure("Server changed")};return}
  val accept:(JSONObject)->Unit={value->dispatchBoundResult(expectedKey,value,null,success,failure)}
  val reject:(String)->Unit={error->dispatchBoundResult(expectedKey,null,error,success,failure)}
  executor.execute{try{val pair=credentials(snapshot)?:throw IllegalStateException("Server niet ingesteld");val c=URL(pair.first+path).openConnection() as HttpURLConnection;try{c.instanceFollowRedirects=false;c.connectTimeout=10000;c.readTimeout=30000;c.setRequestProperty("Authorization","Bearer ${pair.second}");if(body!=null){c.requestMethod="POST";c.doOutput=true;c.setRequestProperty("Content-Type","application/json");c.outputStream.use{it.write(body.toString().toByteArray(Charsets.UTF_8))}};val status=c.responseCode;if(status !in 200..299){val detail=try{c.errorStream?.use{run{val bytes=ByteArray(512);var used=0;while(used<bytes.size){val n=it.read(bytes,used,bytes.size-used);if(n<=0)break;used+=n};String(bytes,0,used,Charsets.UTF_8)}}?:""}catch(_:Exception){""};throw IllegalStateException(serverFailure(status,detail))};val value=c.inputStream.bufferedReader().use{JSONObject(it.readText())};main.post{try{accept(value)}catch(e:Exception){reject("Ongeldig serverantwoord: ${e.message}")}}}finally{c.disconnect()}}catch(e:Exception){main.post{reject(e.message?:"Verbinding mislukt")}}}}
}

private fun bindingHash(value:String)=java.security.MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.UTF_8)).joinToString(""){"%02x".format(it.toInt()and 255)}
