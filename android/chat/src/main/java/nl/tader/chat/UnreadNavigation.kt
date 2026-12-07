package nl.tader.chat

/** A message boundary is evidence, not a badge count or a manual unread flag. */
internal data class HumanHistoryRequest(val older:Boolean,val cursor:String?)
internal data class ReadCheckpoint(val through:Long,val forced:Boolean)
internal enum class UnreadLocation { READY, NONE, UNKNOWN, FORCED, OUTSIDE, LOADING, RETRY, ATTENTION }
internal data class UnreadTarget(val location:UnreadLocation,val id:String?=null)

internal data class UnreadHistory(val floor:Long,val complete:Boolean,val ids:Set<String>) {
 fun merge(next:UnreadHistory,older:Boolean):UnreadHistory =
  if(older||ids.any{it in next.ids})UnreadHistory(minOf(floor,next.floor),if(older)next.complete else complete||next.complete,ids+next.ids)else next
}

internal data class AgentUnreadDestination(val target:UnreadTarget,val offset:Int?=null)
internal fun agentUnreadDestination(pending:Set<String>?,pages:Map<Int,List<String>>,forced:Boolean=false):AgentUnreadDestination {
 // The native API exposes chronological rows in pages reached by Older/Newer.
 val ordered=pages.toSortedMap(compareByDescending{it}).values.flatten().distinct()
 val target=agentUnreadTarget(pending,ordered,forced)
 return AgentUnreadDestination(target,target.id?.let{id->pages.keys.sortedDescending().firstOrNull{id in pages.getValue(it)}})
}

/** Visit boundaries survive our own acknowledgements, but not a changed source checkpoint. */
internal class UnreadBoundaries {
 private data class Visit(val boundary:Long,var observed:ReadCheckpoint)
 private val visits=mutableMapOf<String,Visit>()
 fun capture(scope:String,checkpoint:ReadCheckpoint,inheritFrom:String?=null):ReadCheckpoint {
  val old=visits[scope]
  val inherited=inheritFrom?.let{visits[it]}?.takeIf{it.observed==checkpoint}?.boundary
  val visit=if(old==null||old.observed!=checkpoint)Visit(if(old==null)inherited?:checkpoint.through else checkpoint.through,checkpoint).also{visits[scope]=it}else old
  return ReadCheckpoint(visit.boundary,checkpoint.forced)
 }
 fun acknowledged(scopes:Collection<String>,checkpoint:ReadCheckpoint){scopes.forEach{visits[it]?.observed=checkpoint}}
 fun clear(){visits.clear()}
}

/** A contiguous fetched page must reach the watermark before a local candidate is called first. */
internal fun humanUnreadTarget(checkpoint:ReadCheckpoint?,candidate:String?,covered:Boolean,loading:Boolean=false,failed:Boolean=false):UnreadTarget = when {
 checkpoint==null->UnreadTarget(UnreadLocation.UNKNOWN)
 checkpoint.forced->UnreadTarget(UnreadLocation.FORCED)
 loading->UnreadTarget(UnreadLocation.LOADING)
 failed->UnreadTarget(UnreadLocation.RETRY)
 !covered->UnreadTarget(if(candidate==null)UnreadLocation.UNKNOWN else UnreadLocation.OUTSIDE)
 candidate==null->UnreadTarget(UnreadLocation.NONE)
 else->UnreadTarget(UnreadLocation.READY,candidate)
}

/** All pending responses must be ordered in history; attention controls are independent. */
internal fun agentUnreadTarget(pending:Set<String>?,ordered:List<String>,forced:Boolean=false):UnreadTarget {
 if(pending==null)return UnreadTarget(UnreadLocation.UNKNOWN)
 if(forced)return UnreadTarget(UnreadLocation.FORCED)
 val messages=pending.filter{it.startsWith("message:")}.map{it.removePrefix("message:")}.toSet()
 if(messages.isEmpty())return UnreadTarget(if(pending.any{it.startsWith("control:")})UnreadLocation.ATTENTION else UnreadLocation.NONE)
 if(!ordered.containsAll(messages))return UnreadTarget(UnreadLocation.OUTSIDE)
 return UnreadTarget(UnreadLocation.READY,ordered.first{it in messages})
}
