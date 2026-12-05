package nl.tader.chat

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ConversationDirectoryTest {
 @org.junit.Before fun languageFixture(){nl.tader.toolkit.Ui.setLanguage(org.robolectric.RuntimeEnvironment.getApplication(),"nl")}
 private class Fixture {
  data class Request(val path:String,val ok:(JSONObject)->Unit,val fail:(String)->Unit)
  var active=true;var server="https://fixture.test";var time=1000000L
  val blocked=mutableSetOf<String>();val calls=java.util.ArrayDeque<Request>();val paths=mutableListOf<String>()
  val committed=mutableListOf<String>();val completions=mutableMapOf<String,Long>();val statuses=mutableListOf<String>();var updates=0
  var saving=false;var commit:(()->Unit)?=null;var failSave:((String)->Unit)?=null
  val directory=ConversationDirectory(
   request={path,ok,fail->paths+=path;calls.add(Request(path,ok,fail))},
   save={rows,done,fail->val apply={for(n in 0 until rows.length())committed+=rows.getJSONObject(n).getString("id");done()};if(saving){commit=apply;failSave=fail}else apply()},
   active={active},readable={it !in blocked},binding={server},completed={completions[it]?:0},complete={k,t->completions[k]=t},updated={updates++},status={statuses+=it},now={time}
  )
  fun source(id:String,enabled:Boolean=true)=JSONObject().put("id",id).put("connectionId","conn-$id").put("label",id).put("enabled",enabled)
  fun sources(vararg values:JSONObject){calls.removeFirst().ok(JSONObject().put("sources",JSONArray(values.toList())))}
  fun row(source:String,id:String)=JSONObject().put("id",id).put("sourceId",source).put("connectionId","conn-$source")
  fun page(vararg rows:JSONObject,cursor:String?=null){calls.removeFirst().ok(JSONObject().put("conversations",JSONArray(rows.toList())).apply{if(cursor!=null)put("nextCursor",cursor)})}
 }
 @Test fun allPagesAreStoredAndSourcesAlternateWithoutLosingOpaqueCursors(){
  val f=Fixture();f.directory.refresh();f.sources(f.source("wa"),f.source("teams"))
  f.page(f.row("wa","wa1"),cursor="opaque+/=one");assertEquals("/v1/chat/sources/teams/conversations",f.calls.first.path);assertTrue(f.completions.isEmpty())
  f.page(f.row("teams","t1"));assertEquals("/v1/chat/sources/wa/conversations?cursor=opaque%2B%2F%3Done",f.calls.first.path)
  f.page(f.row("wa","Brandon"));assertEquals(listOf("wa1","t1","Brandon"),f.committed);assertEquals(2,f.completions.size);assertEquals(3,f.updates);assertEquals("",f.directory.message)
 }
 @Test fun freshnessIsPersistedOnlyAfterLastPageAndForceRefreshDoesNotDuplicateAnActiveScan(){
  val f=Fixture();f.directory.refresh();f.sources(f.source("wa"));f.page(f.row("wa","first"),cursor="next")
  f.directory.refresh(force=true);assertEquals(1,f.calls.size);assertEquals(3,f.paths.size);assertTrue(f.completions.isEmpty())
  f.page(f.row("wa","second"));val requests=f.paths.size;f.directory.refresh();assertEquals(requests,f.paths.size)
  f.directory.refresh(force=true);assertEquals("/v1/chat/sources",f.calls.first.path);f.sources(f.source("wa"));f.page(f.row("wa","third"));assertEquals(3,f.committed.size)
 }
 @Test fun repeatedCursorOrWrongAccountNeverCommitsTheInvalidPageAndOtherSourcesContinue(){
  val f=Fixture();f.directory.refresh();f.sources(f.source("wa"),f.source("ok"));f.page(f.row("wa","first"),cursor="loop");f.page(f.row("ok","safe"));f.page(f.row("wa","must-not-commit"),cursor="loop")
  assertEquals(listOf("first","safe"),f.committed);assertEquals(1,f.completions.size);assertTrue(f.directory.message.contains("niet volledig"))
  val g=Fixture();g.directory.refresh();g.sources(g.source("wrong"),g.source("ok"));g.page(g.row("foreign","bad"));g.page(g.row("ok","good"));assertEquals(listOf("good"),g.committed)
 }
 @Test fun authenticationFailureAndDisabledSourcesDoNotBlockOtherSourcesOrRetryInATightLoop(){
  val f=Fixture();f.blocked+="conn-auth";f.directory.refresh();f.sources(f.source("auth"),f.source("disabled",false),f.source("broken"),f.source("ok"))
  assertEquals("/v1/chat/sources/broken/conversations",f.calls.first.path);f.calls.removeFirst().fail("Serverfout 403");f.page(f.row("ok","good"));assertEquals(listOf("good"),f.committed)
  val requests=f.paths.size;f.directory.refresh(force=false);assertEquals(requests,f.paths.size)
  f.time+=61000;f.blocked.clear();f.directory.refresh();assertEquals("/v1/chat/sources",f.calls.first.path)
 }
 @Test fun suspensionDiscardsLatePagesAndResumeStartsFromASafeBoundary(){
  val f=Fixture();f.directory.refresh();f.sources(f.source("wa"));val pending=f.calls.removeFirst();f.active=false;f.directory.cancel();pending.ok(JSONObject().put("conversations",JSONArray().put(f.row("wa","late"))))
  assertTrue(f.committed.isEmpty());assertTrue(f.calls.isEmpty());assertTrue(f.completions.isEmpty())
  f.active=true;f.directory.refresh();assertEquals("/v1/chat/sources/wa/conversations",f.calls.first.path)
 }
 @Test fun serverChangesDiscardOldCallbacksAndCompletionMarks(){
  val f=Fixture();f.directory.refresh();val pending=f.calls.removeFirst();f.server="https://other.test";pending.ok(JSONObject().put("sources",JSONArray().put(f.source("old"))));assertTrue(f.calls.isEmpty());assertTrue(f.completions.isEmpty());f.directory.refresh();f.sources(f.source("new"));f.page(f.row("new","new"));assertTrue(f.completions.keys.single().startsWith("https://other.test|"))
 }
 @Test fun eachPageWaitsForItsDurableCommitBeforeRequestingTheNextPage(){
  val f=Fixture();f.directory.refresh();f.sources(f.source("wa"));f.saving=true;f.page(f.row("wa","one"),cursor="next");assertTrue(f.calls.isEmpty());assertTrue(f.committed.isEmpty());assertTrue(f.completions.isEmpty());f.saving=false;f.commit!!();assertEquals(listOf("one"),f.committed);assertEquals(1,f.calls.size);f.page(f.row("wa","two"));assertEquals(listOf("one","two"),f.committed)
 }
 @Test fun sourceFilterAndCacheRefreshStillAllowExplicitlyUpdatingAnotherSource(){
  val f=Fixture();f.directory.refresh(sourceId="wa");f.sources(f.source("wa"),f.source("slack"));f.page(f.row("wa","one"));assertEquals(1,f.completions.size);f.directory.refresh();assertEquals("/v1/chat/sources/slack/conversations",f.calls.first.path);f.page(f.row("slack","two"));assertEquals(listOf("one","two"),f.committed)
 }
 @Test fun blockedSourceIsRecheckedBeforeEveryPage(){
  val f=Fixture();f.directory.refresh();f.sources(f.source("wa"),f.source("ok"));f.page(f.row("wa","one"),cursor="next");f.blocked+="conn-wa";f.page(f.row("ok","good"));assertTrue(f.calls.isEmpty());assertEquals(listOf("one","good"),f.committed);assertFalse(f.completions.keys.any{it.endsWith("conn-wa")})
 }
}
