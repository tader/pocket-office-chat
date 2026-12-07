package nl.tader.agent
import nl.tader.chat.*

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Separate from human Chat/drafts. No lifetime action/run/session quota or resend queue. */
class AgentStore(context:Context,name:String="chat-agents.sqlite"):SQLiteOpenHelper(context,name,null,3),java.io.Closeable{
 init{setWriteAheadLoggingEnabled(true)}
 override fun onCreate(db:SQLiteDatabase){db.execSQL("CREATE TABLE sources(server TEXT,id TEXT,raw TEXT,PRIMARY KEY(server,id))");db.execSQL("CREATE TABLE sessions(scope TEXT,id TEXT,raw TEXT,PRIMARY KEY(scope,id))");db.execSQL("CREATE TABLE runs(scope TEXT,id TEXT,session TEXT,raw TEXT,fetched INTEGER,cursor INTEGER DEFAULT 0,gap INTEGER DEFAULT 0,PRIMARY KEY(scope,id))");db.execSQL("CREATE TABLE history(scope TEXT,session TEXT,id TEXT,stamp REAL,raw TEXT,PRIMARY KEY(scope,session,id))");db.execSQL("CREATE TABLE events(scope TEXT,run TEXT,seq INTEGER,cursor INTEGER,raw TEXT,PRIMARY KEY(scope,run,seq))");db.execSQL("CREATE TABLE drafts(scope TEXT,target TEXT,text TEXT,cursor INTEGER,PRIMARY KEY(scope,target))");db.execSQL("CREATE TABLE actions(scope TEXT,op TEXT,source TEXT,kind TEXT,target TEXT,path TEXT,body TEXT,fingerprint TEXT,status TEXT,receipt TEXT,created INTEGER,PRIMARY KEY(scope,op))");db.execSQL("CREATE TABLE claims(scope TEXT,identity TEXT,op TEXT,PRIMARY KEY(scope,identity))");db.execSQL("CREATE INDEX action_target ON actions(scope,kind,target,status)");db.execSQL("CREATE INDEX event_delivery ON events(scope,run,cursor)");db.execSQL("CREATE INDEX session_history ON history(scope,session,stamp,id)");db.execSQL("CREATE INDEX session_runs ON runs(scope,session)")}
 override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int){}
 override fun onOpen(db:SQLiteDatabase){super.onOpen(db);val columns=mutableSetOf<String>();db.rawQuery("PRAGMA table_info(runs)",null).use{while(it.moveToNext())columns+=it.getString(1)};if("event_revision" !in columns)db.execSQL("ALTER TABLE runs ADD COLUMN event_revision INTEGER NOT NULL DEFAULT -1");if("generation" !in columns)db.execSQL("ALTER TABLE runs ADD COLUMN generation INTEGER NOT NULL DEFAULT 0");if("recovered_revision" !in columns)db.execSQL("ALTER TABLE runs ADD COLUMN recovered_revision INTEGER NOT NULL DEFAULT -1");if("gap_ack" !in columns)db.execSQL("ALTER TABLE runs ADD COLUMN gap_ack TEXT");val draftCols=mutableSetOf<String>();db.rawQuery("PRAGMA table_info(drafts)",null).use{while(it.moveToNext())draftCols+=it.getString(1)};if("revision" !in draftCols)db.execSQL("ALTER TABLE drafts ADD COLUMN revision INTEGER NOT NULL DEFAULT 0");db.execSQL("CREATE TABLE IF NOT EXISTS source_providers(server TEXT,scope TEXT,provider TEXT,PRIMARY KEY(server,scope))");db.execSQL("CREATE TABLE IF NOT EXISTS source_scopes(server TEXT,scope TEXT,PRIMARY KEY(server,scope))");db.execSQL("CREATE TABLE IF NOT EXISTS session_bindings(server TEXT,id TEXT,scope TEXT,PRIMARY KEY(server,id))");db.execSQL("CREATE TABLE IF NOT EXISTS action_drafts(scope TEXT,op TEXT,target TEXT,revision INTEGER,PRIMARY KEY(scope,op))");val legacySources=mutableListOf<Triple<String,String,String>>();db.rawQuery("SELECT server,id,raw FROM sources",null).use{while(it.moveToNext())legacySources+=Triple(it.getString(0),it.getString(1),it.getString(2))};for((server,id,raw)in legacySources){val source=AgentSource.parse(JSONObject(raw))?:continue;val qualified=source.providerId+"\u0000"+source.id;if(id!=qualified){db.beginTransaction();try{db.execSQL("INSERT OR IGNORE INTO sources VALUES(?,?,?)",arrayOf(server,qualified,raw));db.delete("sources","server=? AND id=?",arrayOf(server,id));db.execSQL("INSERT OR REPLACE INTO source_providers VALUES(?,?,?)",arrayOf(server,source.scope(server),source.providerId));db.setTransactionSuccessful()}finally{db.endTransaction()}}};db.execSQL("CREATE TABLE IF NOT EXISTS recent_runs(scope TEXT,session TEXT,position INTEGER,id TEXT,PRIMARY KEY(scope,session,position))");db.execSQL("CREATE TABLE IF NOT EXISTS history_pages(scope TEXT,session TEXT,offset INTEGER,raw TEXT,PRIMARY KEY(scope,session,offset))")}
 private inline fun <T> tx(block:(SQLiteDatabase)->T):T{val db=writableDatabase;db.beginTransaction();try{val out=block(db);db.setTransactionSuccessful();return out}finally{db.endTransaction()}}
 @Synchronized fun sources(server:String):List<AgentSource>{val rows=mutableListOf<AgentSource>();readableDatabase.rawQuery("SELECT raw FROM sources WHERE server=? ORDER BY id",arrayOf(server)).use{while(it.moveToNext())AgentSource.parse(JSONObject(it.getString(0)))?.let(rows::add)};return rows}
 @Synchronized fun putSource(server:String,source:AgentSource){writableDatabase.execSQL("INSERT OR REPLACE INTO source_providers VALUES(?,?,?)",arrayOf(server,source.scope(server),source.providerId));writableDatabase.execSQL("INSERT OR IGNORE INTO source_scopes VALUES(?,?)",arrayOf(server,source.scope(server)));writableDatabase.execSQL("INSERT OR REPLACE INTO sources VALUES(?,?,?)",arrayOf(server,source.providerId+"\u0000"+source.id,source.raw.toString()))}
 @Synchronized fun putSources(server:String,rows:JSONArray){tx{db->
  sources(server).forEach{old->db.execSQL("INSERT OR REPLACE INTO source_providers VALUES(?,?,?)",arrayOf(server,old.scope(server),old.providerId));db.execSQL("INSERT OR IGNORE INTO source_scopes VALUES(?,?)",arrayOf(server,old.scope(server)));val disabled=JSONObject(old.raw.toString()).put("enabled",false).put("canSend",false);db.execSQL("UPDATE sources SET raw=? WHERE server=? AND id=?",arrayOf(disabled.toString(),server,old.providerId+"\u0000"+old.id))}
  for(i in 0 until rows.length())AgentSource.parse(rows.getJSONObject(i))?.let{s->db.execSQL("INSERT OR REPLACE INTO source_providers VALUES(?,?,?)",arrayOf(server,s.scope(server),s.providerId));db.execSQL("INSERT OR IGNORE INTO source_scopes VALUES(?,?)",arrayOf(server,s.scope(server)));db.execSQL("INSERT OR REPLACE INTO sources VALUES(?,?,?)",arrayOf(server,s.providerId+"\u0000"+s.id,s.raw.toString()))}
 }}
 /** A Pocket tab cannot acquire a different source scope when discovery changes. */
 @Synchronized fun bindSession(server:String,id:String,scope:String):Boolean=tx{db->
  val provider=db.rawQuery("SELECT provider FROM source_providers WHERE server=? AND scope=?",arrayOf(server,scope)).use{if(it.moveToFirst())it.getString(0)else "hermes"}
  val namespace=if(provider=="hermes")server else server+"\u0000"+provider

  if(db.rawQuery("SELECT 1 FROM sessions s JOIN source_scopes b ON b.scope=s.scope WHERE b.server=? AND s.id=? AND s.scope<>? AND COALESCE((SELECT provider FROM source_providers p WHERE p.server=b.server AND p.scope=s.scope),'hermes')=? LIMIT 1",arrayOf(server,id,scope,provider)).use{it.moveToFirst()})return@tx false
  db.execSQL("INSERT OR IGNORE INTO session_bindings VALUES(?,?,?)",arrayOf(namespace,id,scope))
  db.rawQuery("SELECT scope FROM session_bindings WHERE server=? AND id=?",arrayOf(namespace,id)).use{it.moveToFirst()&&it.getString(0)==scope}
 }
 @Synchronized fun putSession(scope:String,v:JSONObject){require(v.optString("id").isNotBlank());writableDatabase.execSQL("INSERT OR REPLACE INTO sessions VALUES(?,?,?)",arrayOf(scope,v.getString("id"),v.toString()))}
 @Synchronized fun sessions(scope:String):List<JSONObject>{val out=mutableListOf<JSONObject>();readableDatabase.rawQuery("SELECT raw FROM sessions WHERE scope=? ORDER BY rowid DESC",arrayOf(scope)).use{while(it.moveToNext())out+=JSONObject(it.getString(0))};return out}
 @Synchronized fun session(scope:String,id:String):JSONObject?=readableDatabase.rawQuery("SELECT raw FROM sessions WHERE scope=? AND id=?",arrayOf(scope,id)).use{if(it.moveToFirst())JSONObject(it.getString(0))else null}
 @Synchronized fun putHistory(scope:String,session:String,value:JSONObject){require(value.optString("sessionId",session)==session);val page=value.optJSONObject("page")?:value.optJSONObject("history")?:return;val rows=page.optJSONArray("data")?:return;require(rows.length()<=500);tx{db->for(i in 0 until rows.length()){val m=rows.getJSONObject(i);require(m.has("id"));db.execSQL("INSERT OR REPLACE INTO history VALUES(?,?,?,?,?)",arrayOf(scope,session,m.get("id").toString(),m.optDouble("timestamp",i.toDouble()),m.toString()))};db.execSQL("INSERT OR REPLACE INTO history_pages VALUES(?,?,?,?)",arrayOf(scope,session,page.optJSONObject("pagination")?.optInt("offset",0)?:0,page.toString()));val old=this.session(scope,session)?:JSONObject().put("id",session);if(value.has("canonicalSessionId"))old.put("canonicalSessionId",value.get("canonicalSessionId"));putSession(scope,old)}}
 @Synchronized fun history(scope:String,session:String,offset:Int=0,limit:Int=100):List<JSONObject>{val page=readableDatabase.rawQuery("SELECT raw FROM history_pages WHERE scope=? AND session=? AND offset=?",arrayOf(scope,session,offset.toString())).use{if(it.moveToFirst())JSONObject(it.getString(0)).optJSONArray("data")else null}?:return emptyList();return (0 until minOf(page.length(),limit)).map{page.getJSONObject(it)}}
 @Synchronized fun historyCount(scope:String,session:String)=readableDatabase.rawQuery("SELECT COUNT(*) FROM history WHERE scope=? AND session=?",arrayOf(scope,session)).use{it.moveToFirst();it.getInt(0)}
 @Synchronized fun putRun(scope:String,session:String,value:JSONObject,at:Long=System.currentTimeMillis(),expectedGeneration:Long?=null,allowReset:Boolean=false){
  val id=value.getString("id");require(value.optString("sessionId",session)==session);val old=run(scope,id)
  if(old!=null){require(old.optString("sessionId")==session);if(old.has("remoteRunId")&&value.has("remoteRunId"))require(old.getString("remoteRunId")==value.getString("remoteRunId"))}
  if(expectedGeneration!=null&&old?.optLong("clientGeneration",0)!=expectedGeneration)return
  val reset=old!=null&&value.optLong("projectionRevision",0)<old.optLong("projectionRevision",0)
  if(reset&&(!allowReset||!value.optBoolean("gap")))return
  tx{db->if(reset){db.delete("events","scope=? AND run=?",arrayOf(scope,id));db.execSQL("UPDATE runs SET cursor=?,event_revision=-1,recovered_revision=-1,gap_ack=NULL,gap=1,generation=generation+1 WHERE scope=? AND id=?",arrayOf(value.optLong("resumeAfter",0),scope,id))};db.execSQL("INSERT OR IGNORE INTO runs(scope,id,session,raw,fetched) VALUES(?,?,?,?,?)",arrayOf(scope,id,session,value.toString(),at));db.execSQL("UPDATE runs SET raw=?,fetched=?,gap=MAX(gap,?) WHERE scope=? AND id=?",arrayOf(value.toString(),at,if(value.optBoolean("gap"))1 else 0,scope,id))}
 }
 @Synchronized fun run(scope:String,id:String):JSONObject?=readableDatabase.rawQuery("SELECT raw,cursor,fetched,gap,event_revision,generation,recovered_revision,gap_ack FROM runs WHERE scope=? AND id=?",arrayOf(scope,id)).use{if(!it.moveToFirst())null else JSONObject(it.getString(0)).put("clientCursor",it.getLong(1)).put("clientFetchedAt",it.getLong(2)).put("clientGap",it.getInt(3)!=0).put("clientEventRevision",it.getLong(4)).put("clientGeneration",it.getLong(5)).put("clientRecoveryRevision",it.getLong(6)).put("clientGapAck",if(it.isNull(7))JSONObject.NULL else it.getString(7))}
 /** One bounded query, newest admission first. Older payloads remain reachable by page/ID. */
 @Synchronized fun runs(scope:String,session:String,offset:Int=0,limit:Int=50):List<JSONObject>{require(offset>=0&&limit in 1..100);val out=mutableListOf<JSONObject>();readableDatabase.rawQuery("SELECT raw,cursor,fetched,gap,event_revision,generation,recovered_revision,gap_ack FROM runs WHERE scope=? AND session=? ORDER BY rowid DESC LIMIT ? OFFSET ?",arrayOf(scope,session,limit.toString(),offset.toString())).use{while(it.moveToNext())out+=JSONObject(it.getString(0)).put("clientCursor",it.getLong(1)).put("clientFetchedAt",it.getLong(2)).put("clientGap",it.getInt(3)!=0).put("clientEventRevision",it.getLong(4)).put("clientGeneration",it.getLong(5)).put("clientRecoveryRevision",it.getLong(6)).put("clientGapAck",if(it.isNull(7))JSONObject.NULL else it.getString(7))};return out}
 /** Server order is independent of when an older page was first cached locally. */
 @Synchronized fun putRecentRuns(scope:String,session:String,rows:JSONArray){require(rows.length()<=50);tx{db->db.delete("recent_runs","scope=? AND session=?",arrayOf(scope,session));for(i in rows.length()-1 downTo 0){val v=rows.getJSONObject(i);putRun(scope,session,v);db.execSQL("INSERT INTO recent_runs VALUES(?,?,?,?)",arrayOf(scope,session,i,v.getString("id")))}}}
 @Synchronized fun recentRuns(scope:String,session:String):List<JSONObject>{val out=mutableListOf<JSONObject>();readableDatabase.rawQuery("SELECT r.raw,r.cursor,r.fetched,r.gap,r.event_revision,r.generation,r.recovered_revision,r.gap_ack FROM recent_runs p JOIN runs r ON r.scope=p.scope AND r.id=p.id WHERE p.scope=? AND p.session=? ORDER BY p.position LIMIT 50",arrayOf(scope,session)).use{while(it.moveToNext())out+=JSONObject(it.getString(0)).put("clientCursor",it.getLong(1)).put("clientFetchedAt",it.getLong(2)).put("clientGap",it.getInt(3)!=0).put("clientEventRevision",it.getLong(4)).put("clientGeneration",it.getLong(5)).put("clientRecoveryRevision",it.getLong(6)).put("clientGapAck",if(it.isNull(7))JSONObject.NULL else it.getString(7))};return if(out.isEmpty())runs(scope,session)else out}
 @Synchronized fun gap(scope:String,run:String,resumeAfter:Long?=null,expectedGeneration:Long?=null){tx{db->if(expectedGeneration!=null&&this.run(scope,run)?.optLong("clientGeneration")!=expectedGeneration)return@tx;db.execSQL("UPDATE runs SET gap=1 WHERE scope=? AND id=?",arrayOf(scope,run));if(resumeAfter!=null){require(resumeAfter>=0);db.execSQL("UPDATE runs SET cursor=? WHERE scope=? AND id=?",arrayOf(resumeAfter,scope,run))}}}
 /** Native seq identifies an event; downstream cursor is committed only with its row. */
 @Synchronized fun events(scope:String,run:String,page:JSONObject,expectedGeneration:Long?=null){if(expectedGeneration!=null&&this.run(scope,run)?.optLong("clientGeneration")!=expectedGeneration)return;val rows=page.optJSONArray("events")?:JSONArray();require(rows.length()<=100);tx{db->
  val state=this.run(scope,run)?:error("unknown_agent_run");var cursor=state.getLong("clientCursor");var deliveredMax=0L
  for(i in 0 until rows.length()){
   val envelope=rows.getJSONObject(i);val delivered=envelope.getLong("cursor");val seq=envelope.getLong("seq");val event=envelope.getJSONObject("event");require(delivered>0&&seq>=0);require(event.getLong("seq")==seq&&event.getString("run_id")==state.getString("remoteRunId"));require(event.toString().toByteArray(Charsets.UTF_8).size<=65536)
   val previous=db.rawQuery("SELECT raw FROM events WHERE scope=? AND run=? AND seq=?",arrayOf(scope,run,seq.toString())).use{if(it.moveToFirst())it.getString(0)else null}
   if(previous!=null)require(agentCanonical(JSONObject(previous))==agentCanonical(event)){"event_sequence_conflict"}
   else{require(delivered>state.getLong("clientCursor")){"unknown_old_delivery"};db.execSQL("INSERT INTO events VALUES(?,?,?,?,?)",arrayOf(scope,run,seq,delivered,event.toString()))}
   deliveredMax=maxOf(deliveredMax,delivered)
   cursor=maxOf(cursor,delivered)
  }
  val end=page.optLong("cursor",cursor);require(if(rows.length()>0)end==deliveredMax else end==cursor){"uncommitted_delivery_cursor"}
  db.execSQL("UPDATE runs SET cursor=?,gap=MAX(gap,?) WHERE scope=? AND id=?",arrayOf(maxOf(cursor,end),if(page.optBoolean("gap"))1 else 0,scope,run))
  if(page.has("projectionRevision"))db.execSQL("UPDATE runs SET event_revision=MAX(event_revision,?) WHERE scope=? AND id=?",arrayOf(page.getLong("projectionRevision"),scope,run))
  // Bounded hot activity per run; durable identities/actions/drafts are never counted away.
  while(db.rawQuery("SELECT COUNT(*),COALESCE(SUM(length(CAST(raw AS BLOB))),0) FROM events WHERE scope=? AND run=?",arrayOf(scope,run)).use{it.moveToFirst();it.getLong(0)>2000||it.getLong(1)>2*1024*1024}){db.execSQL("DELETE FROM events WHERE scope=? AND run=? AND seq=(SELECT MIN(seq) FROM events WHERE scope=? AND run=?)",arrayOf(scope,run,scope,run));db.execSQL("UPDATE runs SET gap=1 WHERE scope=? AND id=?",arrayOf(scope,run))}
 }}
 /** Snapshot/history/cursor/ack share one generation check and one commit. No partial recovery. */
 @Synchronized fun recover(scope:String,session:String,fresh:JSONObject,history:JSONObject,generation:Long,resetCursor:Boolean):JSONObject?=tx{
  val id=fresh.getString("id");val before=run(scope,id)?:return@tx null
  if(before.optLong("clientGeneration")!=generation)return@tx null
  require(history.has("page")&&!history.optBoolean("offline")){"agent_history_not_authoritative"}
  putRun(scope,session,fresh,expectedGeneration=generation,allowReset=true)
  val current=run(scope,id)?:return@tx null
  if(current.optLong("projectionRevision")!=fresh.optLong("projectionRevision")||current.opt("gapAck")!=fresh.opt("gapAck"))return@tx null
  putHistory(scope,session,history)
  gap(scope,id,if(resetCursor)fresh.optLong("resumeAfter",0)else null)
  val ack=fresh.opt("gapAck") as? String
  recovered(scope,id,current.optLong("projectionRevision"),current.optLong("clientGeneration"),ack)
  run(scope,id)!!.put("clientRepeatedAck",ack!=null&&before.opt("clientGapAck")==ack)
 }
 @Synchronized fun recovered(scope:String,run:String,revision:Long,generation:Long,gapAck:String?=null){writableDatabase.execSQL("UPDATE runs SET recovered_revision=?,gap_ack=? WHERE scope=? AND id=? AND generation=?",arrayOf(revision,gapAck,scope,run,generation))}
 @Synchronized fun eventRows(scope:String,run:String):List<JSONObject>{val out=mutableListOf<JSONObject>();readableDatabase.rawQuery("SELECT raw FROM events WHERE scope=? AND run=? ORDER BY seq",arrayOf(scope,run)).use{while(it.moveToNext())out+=JSONObject(it.getString(0))};return out}
 data class SessionDraft(val text:String,val cursor:Int,val revision:Long)
 @Synchronized fun sessionDraft(scope:String,target:String):SessionDraft = readableDatabase.rawQuery(
  "SELECT text,cursor,revision FROM drafts WHERE scope=? AND target=?",arrayOf(scope,target)
 ).use{if(it.moveToFirst())SessionDraft(it.getString(0),it.getInt(1),it.getLong(2))else SessionDraft("",0,0)}
 @Synchronized fun draft(scope:String,target:String):Pair<String,Int> = sessionDraft(scope,target).let{it.text to it.cursor}
 @Synchronized fun draftRevision(scope:String,target:String):Long = sessionDraft(scope,target).revision
 @Synchronized fun saveDraft(scope:String,target:String,text:String,cursor:Int,revision:Long=draftRevision(scope,target)+1){
  val position=cursor.coerceIn(0,text.length)
  tx{db->
   db.execSQL("INSERT OR IGNORE INTO drafts(scope,target,text,cursor,revision) VALUES(?,?,?,?,?)",arrayOf(scope,target,text,position,revision))
   db.execSQL("UPDATE drafts SET text=?,cursor=?,revision=? WHERE scope=? AND target=? AND revision<?",arrayOf(text,position,revision,scope,target,revision))
   db.execSQL("UPDATE drafts SET cursor=? WHERE scope=? AND target=? AND revision=? AND text=?",arrayOf(position,scope,target,revision,text))
  }
 }
 /** Retire an admitted draft only if another editor has not saved a newer revision. */
 @Synchronized fun retireSessionDraft(scope:String,target:String,revision:Long) {
  writableDatabase.execSQL("UPDATE drafts SET text='',cursor=0 WHERE scope=? AND target=? AND revision=?", arrayOf(scope,target,revision))
 }
 @Synchronized fun bindDraft(scope:String,op:String,target:String,revision:Long){writableDatabase.execSQL("INSERT OR IGNORE INTO action_drafts VALUES(?,?,?,?)",arrayOf(scope,op,target,revision))}
 @Synchronized fun retiredRevision(scope:String,op:String):Long?=readableDatabase.rawQuery("SELECT revision FROM action_drafts WHERE scope=? AND op=?",arrayOf(scope,op)).use{if(it.moveToFirst())it.getLong(0)else null}
 private fun retireDraft(scope:String,op:String){readableDatabase.rawQuery("SELECT target,revision FROM action_drafts WHERE scope=? AND op=?",arrayOf(scope,op)).use{if(it.moveToFirst()){val target=it.getString(0);val rev=it.getLong(1);if(draftRevision(scope,target)<=rev)writableDatabase.execSQL("INSERT OR REPLACE INTO drafts(scope,target,text,cursor,revision) VALUES(?,?,'',0,?)",arrayOf(scope,target,rev))}}}
 @Synchronized fun reserve(scope:String,source:String,kind:String,target:String,path:String,body:JSONObject,claim:String?=null,draftTarget:String?=null,draftRevision:Long?=null):AgentReservation{
  val op=body.getString("opId");UUID.fromString(op);val frozen=JSONObject(body.toString());val fp=agentHash(agentCanonical(JSONObject().put("source",source).put("kind",kind).put("target",target).put("path",path).put("body",frozen)))
  var fresh=false;tx{db->val old=db.rawQuery("SELECT fingerprint FROM actions WHERE scope=? AND op=?",arrayOf(scope,op)).use{if(it.moveToFirst())it.getString(0)else null};if(old!=null){require(old==fp){"operation_identity_conflict"};return@tx}
   if(kind in listOf("session.create","run.create","stop"))require(!unresolved(scope,kind,target)){"agent_uncertain_action"}
   if(claim!=null){require(!db.rawQuery("SELECT 1 FROM claims WHERE scope=? AND identity=?",arrayOf(scope,claim)).use{it.moveToFirst()}){"prompt_already_attempted"};db.execSQL("INSERT INTO claims VALUES(?,?,?)",arrayOf(scope,claim,op))}
   db.execSQL("INSERT INTO actions VALUES(?,?,?,?,?,?,?,?,?,?,?)",arrayOf(scope,op,source,kind,target,path,frozen.toString(),fp,"uncertain",null,System.currentTimeMillis()))
   if(draftTarget!=null&&draftRevision!=null)bindDraft(scope,op,draftTarget,draftRevision)
   fresh=true
  };return AgentReservation(action(scope,op)!!,fresh)
 }
 @Synchronized fun action(scope:String,op:String):AgentAction?=readableDatabase.rawQuery("SELECT source,kind,target,path,body,status,receipt FROM actions WHERE scope=? AND op=?",arrayOf(scope,op)).use{if(!it.moveToFirst())null else AgentAction(op,scope,it.getString(0),it.getString(1),it.getString(2),it.getString(3),JSONObject(it.getString(4)),it.getString(5),if(it.isNull(6))null else JSONObject(it.getString(6)),retiredRevision(scope,op))}
 @Synchronized fun actions(scope:String,target:String?=null,offset:Int=0,limit:Int=101):List<AgentAction>{val out=mutableListOf<AgentAction>();val sql="SELECT op FROM actions WHERE scope=?"+(if(target==null)""else " AND target=?")+" ORDER BY created DESC,rowid DESC LIMIT ? OFFSET ?";readableDatabase.rawQuery(sql,if(target==null)arrayOf(scope,limit.toString(),offset.toString())else arrayOf(scope,target,limit.toString(),offset.toString())).use{while(it.moveToNext())action(scope,it.getString(0))?.let(out::add)};return out}
 @Synchronized fun claimed(scope:String,identity:String)=readableDatabase.rawQuery("SELECT 1 FROM claims WHERE scope=? AND identity=? LIMIT 1",arrayOf(scope,identity)).use{it.moveToFirst()}
 @Synchronized fun unresolved(scope:String,kind:String,target:String)=readableDatabase.rawQuery("SELECT 1 FROM actions WHERE scope=? AND kind=? AND target=? AND status='uncertain' LIMIT 1",arrayOf(scope,kind,target)).use{it.moveToFirst()}
 @Synchronized fun receipt(scope:String,op:String,value:JSONObject){val a=action(scope,op)?:error("unknown_action");require(value.getString("opId")==op);val status=value.getString("status");require(status in listOf("accepted","rejected","uncertain"));if(value.has("sourceId"))require(value.getString("sourceId")==a.sourceId)
  if(a.kind=="run.create"&&value.opt("sessionId") is String)require(value.getString("sessionId")==a.target)
  if(a.kind in listOf("approval","clarify","stop")&&value.opt("runId") is String)require(value.getString("runId")==a.target)
  require(a.status=="uncertain"||a.receipt?.let{agentCanonical(it)==agentCanonical(value)}==true){"immutable_action_receipt"}
  tx{db->db.execSQL("UPDATE actions SET status=?,receipt=? WHERE scope=? AND op=?",arrayOf(status,value.toString(),scope,op));if(status=="rejected")db.delete("claims","scope=? AND op=?",arrayOf(scope,op));if(status=="accepted")retireDraft(scope,op)}
 }
}
