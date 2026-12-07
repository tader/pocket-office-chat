package nl.tader.agent
import nl.tader.chat.*

import android.os.Looper
import android.view.*
import android.widget.*
import nl.tader.toolkit.*
import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.*
import org.robolectric.annotation.Config
import org.robolectric.annotation.LooperMode
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
@LooperMode(LooperMode.Mode.PAUSED)
class AgentActivityTest{
 private lateinit var activity:EpocActivity
 @Before fun setup(){activity=Robolectric.buildActivity(EpocActivity::class.java).setup().visible().get();Ui.setLanguage(activity,"en");LiveUpdates.active=true;LiveUpdates.authenticationBlocked=false}
 @After fun cleanup(){PopupRegistry.active().reversed().forEach{it.dismiss()};LiveUpdates.active=false;activity.finish();Shadows.shadowOf(Looper.getMainLooper()).idle()}
 private fun all(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{all(v.getChildAt(it))}else emptyList())
 private fun run(status:String="completed")=JSONObject().put("id","r").put("remoteRunId","native").put("status",status).put("streamState",if(status=="completed")"settled"else "observing").put("coverage",JSONObject().put("complete",true))
 private fun event(seq:Int,type:String,call:String="")=JSONObject().put("run_id","native").put("seq",seq).put("event",type).apply{if(call.isNotEmpty())put("tool_call_id",call).put("tool","Opaque tool")}
 @Test fun historyEventsAndSnapshotCallsDeduplicateIntoOneRowWithoutProminentReasoning(){
  val calls=JSONArray((1..10).map{JSONObject().put("id","c$it").put("function",JSONObject().put("name","tool $it").put("arguments","retained arguments $it"))})
  val user=JSONObject().put("id",1).put("role","user").put("content","User asks about thinking; keep literal content")
  val answer=JSONObject().put("id",2).put("role","assistant").put("content","Visible answer").put("tool_calls",calls).put("reasoning_content","Private retained reasoning")
  val history=listOf(user,answer)+(1..10).map{JSONObject().put("id",it+2).put("role","tool").put("tool_call_id","c$it").put("content","result $it")}
  val events=(0 until 10).flatMap{listOf(event(it*2,"tool.started","c${it+1}"),event(it*2+1,"tool.completed","c${it+1}").put("preview","result ${it+1}"))}+event(20,"reasoning.delta").put("delta","Private event reasoning")
  val snapshot=JSONObject();(1..10).forEach{snapshot.put("c$it",event(it*2-1,"tool.completed","c$it"))};val r=run().put("tools",snapshot)
  val before=agentCanonical(JSONArray(history));val rows=AgentProjection.rows(history,listOf(r),mapOf("r" to (events+events.first())))
  assertEquals(1,rows.count{it.activity!=null});val grouped=rows.single{it.activity!=null}.activity!!;assertEquals(10,grouped.calls);assertEquals(10,grouped.items.count{!it.reasoning});assertEquals(1,grouped.items.count{it.reasoning});assertTrue(grouped.summary().contains("10"));assertEquals(AgentCoverage.UNKNOWN,grouped.coverage)
  assertEquals(listOf("user","assistant"),rows.mapNotNull{it.role});assertFalse(rows.filter{it.activity==null}.any{it.text.contains("Private retained reasoning")||it.text.contains("Private event reasoning")||it.text.startsWith("tool\n")})
  assertTrue(grouped.items.flatMap{it.records}.any{it.raw.contains("retained arguments 10")});assertTrue(grouped.items.flatMap{it.records}.any{it.raw.contains("Private event reasoning")});assertEquals(before,agentCanonical(JSONArray(history)))
 }
 @Test fun structuredReasoningIsHiddenButVisibleAssistantAndUserTextSurvive(){val history=listOf(JSONObject().put("id",1).put("role","assistant").put("content",JSONArray().put(JSONObject().put("type","thinking").put("thinking","Internal typed reasoning")).put(JSONObject().put("type","text").put("text","Dominant assistant answer"))),JSONObject().put("id",2).put("role","user").put("content","thinking is a literal user word"));val events=listOf(event(0,"message.delta").put("channel","analysis").put("delta","Invisible internal channel"),event(1,"message.delta").put("delta","Visible partial"));val rows=AgentProjection.rows(history,listOf(run("running")),mapOf("r" to events));assertTrue(rows.any{it.body=="Dominant assistant answer"});assertTrue(rows.any{it.body=="thinking is a literal user word"});assertEquals("Visible partial",rows.single{it.key=="partial:r"}.body);assertTrue(rows.none{it.body?.contains("Invisible internal channel")==true});assertTrue(rows.filter{it.activity!=null}.all{it.activity!!.items.any{i->i.reasoning}||it.activity!!.busy});assertTrue(rows.indexOfFirst{it.activity!=null}<rows.indexOfFirst{it.body=="Dominant assistant answer"})}
 @Test fun missingIdsAndGapsNeverInventExactCountsAndErrorsRemainInline(){val events=listOf(event(3,"tool.completed").put("tool","same name").put("error",true).put("preview","first failure"),event(5,"tool.completed").put("tool","same name").put("error",true).put("preview","second failure"));val rows=AgentProjection.rows(emptyList(),listOf(run("failed").put("gap",true).put("partialAssistant","Partial retained answer").put("error","native failed")),mapOf("r" to events));val grouped=rows.single{it.activity!=null}.activity!!;assertEquals(0,grouped.calls);assertTrue(grouped.uncertainCount);assertEquals(AgentCoverage.INCOMPLETE,grouped.coverage);assertTrue(grouped.summary().contains("count unknown"));assertTrue(rows.none{it.word==AgentWord.TOOL_ERROR});assertEquals(2,grouped.failed);assertTrue(grouped.summary().contains("2 failed"));assertTrue(grouped.items.single().error!!.contains("first failure")&&grouped.items.single().error!!.contains("second failure"));assertEquals(1,rows.count{it.word==AgentWord.RUN_FAILED});assertTrue(rows.any{it.word==AgentWord.GAP});assertTrue(rows.any{it.body=="Partial retained answer"})}
 private fun user(id:Int,text:String,run:String="")=JSONObject().put("id",id).put("role","user").put("content",text).apply{if(run.isNotEmpty())put("run_id",run)}
 private fun answer(id:Int,text:String,run:String="",vararg calls:String)=JSONObject().put("id",id).put("role","assistant").put("content",text).apply{if(run.isNotEmpty())put("run_id",run);if(calls.isNotEmpty())put("tool_calls",JSONArray(calls.map{JSONObject().put("id",it).put("function",JSONObject().put("name","tool-$it"))}))}
 private fun result(id:Int,call:String,run:String="",error:String?=null)=JSONObject().put("id",id).put("role","tool").put("tool_call_id",call).put("content",error?:"ok $call").apply{if(run.isNotEmpty())put("run_id",run);if(error!=null)put("is_error",true)}
 private fun shape(rows:List<AgentRow>)=rows.map{it.activity?.let{a->"activity(${a.calls})"}?:it.word?.name?:"${it.role}:${it.body}"}
 @Test fun eachTurnGetsItsOwnActivityRowBeforeItsFinalAnswerInTimeOrder(){
  val history=listOf(user(1,"first"),answer(2,"",calls=*arrayOf("a1","a2")),result(3,"a1"),result(4,"a2"),answer(5,"first answer"),user(6,"second"),answer(7,"",calls=*arrayOf("b1")),result(8,"b1"),answer(9,"second answer"))
  val rows=AgentProjection.rows(history,emptyList(),emptyMap())
  assertEquals(listOf("user:first","activity(2)","assistant:first answer","user:second","activity(1)","assistant:second answer"),shape(rows))
  assertEquals(listOf("tool-a1","tool-a2"),rows[1].activity!!.items.map{it.name});assertEquals(listOf("tool-b1"),rows[4].activity!!.items.map{it.name})
  assertEquals(rows.size,rows.map{it.key}.distinct().size)
 }
 @Test fun failedCallsFoldIntoTheirRunRowAndRunFailureStaysOneCompactBanner(){
  val history=listOf(user(1,"go"),answer(2,"",calls=*arrayOf("c1","c2","c3","c4","c5")))+(1..5).map{result(it+2,"c$it",error=if(it==3)"disk full" else null)}+answer(8,"done")
  val rows=AgentProjection.rows(history,emptyList(),emptyMap());val a=rows.single{it.activity!=null}.activity!!
  assertEquals(5,a.calls);assertEquals(1,a.failed);assertTrue(a.summary(),a.summary().endsWith("5 tool calls · 1 failed · coverage unknown"))
  assertTrue(rows.none{it.word==AgentWord.TOOL_ERROR});val failed=a.items.single{it.error!=null};assertEquals("c3",failed.key.substringAfterLast(":"));assertTrue(failed.error!!.contains("disk full"))
  Ui.setLanguage(activity,"nl");assertTrue(a.summary(),a.summary().contains("5 toolaanroepen · 1 mislukt"));Ui.setLanguage(activity,"en")
  val r=run("failed").put("error","native stop");val ev=listOf(event(0,"tool.completed","x1").put("error","boom"),event(1,"run.failed").put("error","native stop"))
  val failedRun=AgentProjection.rows(listOf(user(1,"retry")),listOf(r),mapOf("r" to ev))
  assertEquals(listOf("user:retry","activity(1)","RUN_FAILED"),shape(failedRun));assertEquals(1,failedRun[1].activity!!.failed);assertEquals("native stop",failedRun.last().text)
 }
 @Test fun runEventsJoinTheirHistoryTurnOrOpenANewTurnWhileActive(){
  val history=listOf(user(1,"old",run="native"),answer(2,"old answer",run="native"),user(3,"new"),answer(4,"new answer"))
  val settled=AgentProjection.rows(history,listOf(run()),mapOf("r" to listOf(event(0,"tool.started","t1"),event(1,"tool.completed","t1"))))
  assertEquals(listOf("user:old","activity(1)","assistant:old answer","user:new","assistant:new answer"),shape(settled));assertEquals(AgentCoverage.COMPLETE,settled[1].activity!!.coverage)
  val answered=listOf(user(1,"q"),answer(2,"a"))
  val live=AgentProjection.rows(answered,listOf(run("running").put("partialAssistant","typing")),mapOf("r" to listOf(event(1,"tool.started","t2"))))
  assertEquals(listOf("user:q","assistant:a","activity(1)","assistant:typing"),shape(live.filter{it.word!=AgentWord.GAP}));assertTrue(live.single{it.activity!=null}.activity!!.busy)
 }
 @Test fun pendingAdmissionAnimatesOnlyTheLatestActivityRow(){val adapter=AgentRows(activity);val history=listOf(user(1,"a"),answer(2,"",calls=*arrayOf("x")),result(3,"x"),answer(4,"A"),user(5,"b"),answer(6,"",calls=*arrayOf("y")),result(7,"y"),answer(8,"B"));adapter.update(AgentProjection.rows(history,emptyList(),emptyMap()));adapter.setAdmissionPending(true);val busy=(0 until adapter.count).map{adapter.getItem(it)}.filter{it.activity!=null}.map{it.activity!!.busy};assertEquals(listOf(false,true),busy)}
 @Test fun startedAndPendingAdmissionShowWorkingWithoutFakeCallCountsButApprovalsDoNotAnimate(){val started=AgentProjection.rows(emptyList(),listOf(run("started").put("streamState","pending")),emptyMap()).single().activity!!;assertTrue(started.busy);assertEquals(0,started.calls);assertEquals("Working",started.summary().substringBefore(" ·"));val waiting=run("started").put("controls",JSONArray().put(JSONObject().put("kind","approval").put("requestId","real-question").put("available",true)));assertTrue(AgentProjection.rows(emptyList(),listOf(waiting),emptyMap()).none{it.activity?.busy==true});for(state in listOf("auth_required","paused","retired")){assertTrue(AgentProjection.rows(emptyList(),listOf(run("started").put("streamState",state)),emptyMap()).none{it.activity?.busy==true})};val adapter=AgentRows(activity);adapter.setAdmissionPending(true);assertEquals(1,adapter.count);assertEquals(0,adapter.getItem(0).activity!!.calls);assertTrue(adapter.getItem(0).activity!!.busy);adapter.setAdmissionPending(false);assertEquals(0,adapter.count)}
 @Test fun dotsTickOnlyEvery450msAndStopForOffscreenPauseAndDetach(){var visible=true;val dots=AgentBusyDots(activity){visible};activity.setContentView(dots);dots.update(true,true);val looper=Shadows.shadowOf(Looper.getMainLooper());looper.idleFor(449,TimeUnit.MILLISECONDS);assertEquals(0,dots.ticks);looper.idleFor(1,TimeUnit.MILLISECONDS);assertEquals(1,dots.ticks);visible=false;dots.sync();assertFalse(dots.scheduled());looper.idleFor(1800,TimeUnit.MILLISECONDS);assertEquals(1,dots.ticks);visible=true;dots.sync();looper.idleFor(450,TimeUnit.MILLISECONDS);assertEquals(2,dots.ticks);dots.update(true,false);looper.idleFor(900,TimeUnit.MILLISECONDS);assertEquals(2,dots.ticks);dots.update(true,true);LiveUpdates.active=false;looper.idleFor(450,TimeUnit.MILLISECONDS);assertFalse(dots.scheduled());assertEquals(2,dots.ticks);LiveUpdates.active=true;dots.update(true,true);activity.setContentView(View(activity));assertFalse(dots.scheduled())}
 @Test fun keyboardExpansionShowsExactRetainedDetailsAndThemesKeepBubbleAndExpansion(){val raw=JSONObject().put("run_id","native").put("seq",0).put("event","tool.completed").put("tool_call_id","call").put("tool","Opaque tool").put("preview","Exact retained detail").toString();
val model=AgentActivity(1,false,AgentCoverage.COMPLETE,false,listOf(AgentActivityItem("call","Opaque tool",false,listOf(AgentActivityRecord("event:native:0",raw)))));
val adapter=AgentRows(activity);
adapter.update(listOf(AgentRow("history:1","user\nOpaque user body",role="user",body="Opaque user body"),AgentRow("activity","",activity=model)));
val root=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL};
val bubble=adapter.getView(0,null,root);
val grouped=adapter.getView(1,null,root);
root.addView(bubble);
root.addView(grouped);
activity.setContentView(root);
root.measure(View.MeasureSpec.makeMeasureSpec(1280,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(480,View.MeasureSpec.EXACTLY));
root.layout(0,0,1280,480);
val header=all(grouped).first{it.tag===adapter.activityCommand};
assertTrue("keyboard navigation leaves touch mode",header.requestFocusFromTouch());
header.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER));
assertTrue(adapter.activityExpanded);
for(style in listOf("light","dark")){UiStyle.set(activity,style);
assertTrue(adapter.activityExpanded);
assertSame(bubble,root.getChildAt(0));
assertTrue(all(bubble).filterIsInstance<TextView>().any{it.text.toString()=="Opaque user body"})};
all(grouped).filterIsInstance<Button>().single().performClick();
var dialog=PopupRegistry.active().last() as android.app.AlertDialog;
dialog.listView.performItemClick(null,0,0);
dialog=PopupRegistry.active().last() as android.app.AlertDialog;
assertTrue(all(dialog.window!!.decorView).filterIsInstance<TextView>().any{it.text.toString()==raw});
dialog.dismiss();
header.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ESCAPE));
assertFalse(adapter.activityExpanded);
adapter.dismissDetails();
UiStyle.set(activity,"light")}
 @Test fun sharedSummaryIncludesFailureAndDoesNotInventToolCount(){
  val failed=JSONObject().put("id","r").put("status","failed").put("streamState","settled").put("error","fixture failure")
  val summary=agentActivitySummary(emptyList(),failed,emptyList())
  assertTrue(summary.contains("fixture failure"));assertFalse(summary.contains("1 tool"))
 }

 @Test fun sharedAssistantTextMatchesChatVisibilityForStructuredContent(){
  val message=JSONObject().put("role","assistant").put("content",JSONArray().put(JSONObject().put("type","thinking").put("thinking","private")).put(JSONObject().put("type","output_text").put("text","Visible answer")))
  assertEquals("Visible answer",agentVisibleAssistantText(message))
  message.put("display_kind","reasoning");assertEquals("",agentVisibleAssistantText(message))
  message.put("role","user");assertEquals("",agentVisibleAssistantText(message))
 }

 @Test fun popupPartialUsesVisibleDeltasAndStopsAtCompletion(){
  val run=JSONObject().put("id","r").put("status","running").put("streamState","observing")
  val events=listOf(JSONObject().put("seq",0).put("event","message.delta").put("channel","analysis").put("delta","hidden"),JSONObject().put("seq",1).put("event","message.delta").put("delta","Visible"))
  assertEquals("Visible",agentPartialResponse(run,events));run.put("status","completed");assertEquals("",agentPartialResponse(run,events))
 }

}
