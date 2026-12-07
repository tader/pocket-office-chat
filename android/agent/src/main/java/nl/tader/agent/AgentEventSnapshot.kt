package nl.tader.agent
import nl.tader.chat.*

import org.json.JSONObject

/** Bounded, read-only event snapshot. A partial window is never represented as complete. */
data class AgentEventSnapshot(val events:List<JSONObject>,val cursor:Long,val incomplete:Boolean)
fun readAgentEventSnapshot(io:AgentIo,binding:String,run:JSONObject):AgentEventSnapshot {
 val id=run.getString("id");val native=run.optString("remoteRunId");var cursor=run.optLong("resumeAfter",0).coerceAtLeast(0)
 var incomplete=cursor>0||run.optBoolean("gap");val events=mutableListOf<JSONObject>();var bytes=0;var more=true
 while(more&&events.size<2000&&bytes<2*1024*1024){
  val page=io.request(binding,"/v1/agents/runs/${agentSegment(id)}/events?after=$cursor&limit=100")
  val rows=page.getJSONArray("events");val next=page.getLong("cursor");more=page.optBoolean("hasMore");incomplete=incomplete||page.optBoolean("gap")
  require(next>=cursor&&(!more||next>cursor)){"invalid_event_cursor"}
  var last=cursor
  for(i in 0 until rows.length()){
   val envelope=rows.getJSONObject(i);val delivered=envelope.getLong("cursor");val event=envelope.getJSONObject("event")
   require(delivered>last&&event.getLong("seq")==envelope.getLong("seq")){"invalid_event_sequence"}
   if(native.isNotBlank())require(event.optString("run_id")==native){"invalid_event_run"}
   val size=event.toString().toByteArray(Charsets.UTF_8).size
   if(events.size>=2000||bytes+size>2*1024*1024){incomplete=true;return AgentEventSnapshot(events,cursor,true)}
   events.add(event);bytes+=size;last=delivered
  }
  require(if(rows.length()==0)next==cursor else next==last){"uncommitted_event_cursor"}
  cursor=next
 }
 return AgentEventSnapshot(events,cursor,incomplete||more)
}
