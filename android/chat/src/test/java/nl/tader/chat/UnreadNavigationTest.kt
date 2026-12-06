package nl.tader.chat

import org.junit.Assert.*
import org.junit.Test

class UnreadNavigationTest {
 @Test fun acknowledgementDoesNotEraseBoundaryButExternalMetadataDoes(){
  val visits=UnreadBoundaries();val initial=ReadCheckpoint(10,false)
  assertEquals(initial,visits.capture("source/chat/thread",initial))
  visits.acknowledged(listOf("source/chat/thread"),ReadCheckpoint(30,false))
  assertEquals(initial,visits.capture("source/chat/thread",ReadCheckpoint(30,false)))
  assertEquals(ReadCheckpoint(40,false),visits.capture("source/chat/thread",ReadCheckpoint(40,false)))
 }
 @Test fun enteringThreadAfterConversationAcknowledgementInheritsTheVisitBoundary(){
  val visits=UnreadBoundaries();visits.capture("chat",ReadCheckpoint(10,false));visits.acknowledged(listOf("chat"),ReadCheckpoint(30,false))
  assertEquals(ReadCheckpoint(10,false),visits.capture("chat/thread",ReadCheckpoint(30,false),"chat"))
  assertEquals(ReadCheckpoint(40,false),visits.capture("chat/other-thread",ReadCheckpoint(40,false),"chat"))
 }
 @Test fun threadSourceAndRestoredDatasetHaveSeparateBoundaries(){
  val visits=UnreadBoundaries();val keys=listOf("server/source/chat", "server/source/chat/thread", "server/other/chat", "restored/source/chat")
  keys.forEachIndexed{n,key->assertEquals(n.toLong(),visits.capture(key,ReadCheckpoint(n.toLong(),false)).through)}
  visits.acknowledged(listOf(keys[0]),ReadCheckpoint(99,false))
  assertEquals(0,visits.capture(keys[0],ReadCheckpoint(99,false)).through)
  assertEquals(1,visits.capture(keys[1],ReadCheckpoint(1,false)).through)
  visits.clear();assertEquals(99,visits.capture(keys[0],ReadCheckpoint(99,false)).through)
 }
 @Test fun manualUnreadNeverBecomesAMessageAndNewMetadataCanClearIt(){
  val visits=UnreadBoundaries();visits.capture("chat",ReadCheckpoint(1,false))
  val forced=visits.capture("chat",ReadCheckpoint(4,true))
  assertEquals(UnreadLocation.FORCED,humanUnreadTarget(forced,"message",true).location)
  assertNull(humanUnreadTarget(forced,"message",true).id)
  assertEquals(ReadCheckpoint(4,false),visits.capture("chat",ReadCheckpoint(4,false)))
 }
 @Test fun partialLocalPageAndFailedLoadsCannotClaimFirstUnread(){
  val cp=ReadCheckpoint(10,false)
  assertEquals(UnreadLocation.OUTSIDE,humanUnreadTarget(cp,"newest",false).location)
  assertEquals(UnreadLocation.LOADING,humanUnreadTarget(cp,"newest",false,true).location)
  assertEquals(UnreadLocation.RETRY,humanUnreadTarget(cp,"newest",false,false,true).location)
  assertEquals(UnreadTarget(UnreadLocation.READY,"oldest-unread"),humanUnreadTarget(cp,"oldest-unread",true))
  assertEquals(UnreadLocation.UNKNOWN,humanUnreadTarget(null,"message",true).location)
 }
 @Test fun overlappingIncomingAndOlderPagesKeepContiguousCoverageButGapsResetIt(){
  val latest=UnreadHistory(100,false,setOf("b","c"))
  val older=latest.merge(UnreadHistory(10,false,setOf("a","b")),true)
  val incoming=older.merge(UnreadHistory(110,false,setOf("c","d")),false)
  assertEquals(10,incoming.floor);assertEquals(setOf("a","b","c","d"),incoming.ids)
  val complete=incoming.merge(UnreadHistory(1,true,setOf("zero","a")),true)
  assertTrue(complete.complete)
  assertTrue(complete.merge(UnreadHistory(120,false,setOf("d","e")),false).complete)
  val gap=complete.merge(UnreadHistory(1000,false,setOf("far-away")),false)
  assertEquals(1000,gap.floor);assertFalse(gap.complete);assertEquals(setOf("far-away"),gap.ids)
 }
 @Test fun agentMixedAttentionAndOutputUsesResponseIdentityAndNativeOrder(){
  val pending=setOf("control:question","message:two","message:one")
  assertEquals(UnreadTarget(UnreadLocation.READY,"one"),agentUnreadTarget(pending,listOf("zero","one","two")))
  assertEquals(UnreadLocation.OUTSIDE,agentUnreadTarget(pending,listOf("two")).location)
  assertEquals(UnreadLocation.ATTENTION,agentUnreadTarget(setOf("control:question"),emptyList()).location)
  assertEquals(UnreadLocation.UNKNOWN,agentUnreadTarget(null,listOf("one")).location)
  assertEquals(UnreadLocation.FORCED,agentUnreadTarget(pending,listOf("one","two"),true).location)
 }
 @Test fun agentOlderPagesLocateTheEarliestPendingIdentityAndRetainItsPage(){
  val pending=setOf("message:older","message:newer")
  assertEquals(UnreadLocation.OUTSIDE,agentUnreadDestination(pending,mapOf(0 to listOf("newer"))).target.location)
  val destination=agentUnreadDestination(pending,mapOf(0 to listOf("newer"),100 to listOf("read","older")))
  assertEquals("older",destination.target.id);assertEquals(100,destination.offset)
  assertEquals(UnreadLocation.NONE,agentUnreadDestination(emptySet(),emptyMap()).target.location)
 }
}
