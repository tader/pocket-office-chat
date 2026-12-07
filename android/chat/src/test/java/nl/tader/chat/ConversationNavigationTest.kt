package nl.tader.chat

import org.junit.Assert.*
import org.junit.Test

class ConversationNavigationTest {
 private fun c(id:String)=Conversation(id,id,"Source","human",false,"")
 @Test fun unreadCyclingIncludesUnopenedChatsWrapsAndSkipsUnknownAttentionAndCurrent(){
  val rows=listOf("read","unopened","attention","unknown","forced").map(::c)
  val counts=mapOf("read" to 0,"unopened" to 3,"attention" to -2,"unknown" to UNREAD_UNKNOWN,"forced" to -1)
  fun next(active:String)=nextUnreadConversation(rows,active){conversationReadState(counts.getValue(it.id),true,counts.getValue(it.id)== -2,counts.getValue(it.id),emptySet())}
  assertEquals("unopened",next("read"));assertEquals("forced",next("unopened"));assertEquals("unopened",next("forced"))
  assertEquals("unopened",next("absent"))
  assertNull(nextUnreadConversation(listOf(c("only")),"only"){conversationReadState(1,true)})
  assertNull(nextUnreadConversation(emptyList(),""){error("No lookup")})
 }
 @Test fun filtersDistinguishUnknownForcedUnreadAndAttention(){
  assertFalse(ConversationFilter.UNREAD.includes(UNREAD_UNKNOWN));assertFalse(ConversationFilter.READ.includes(null))
  assertTrue(ConversationFilter.UNREAD.includes(-1));assertTrue(ConversationFilter.UNREAD.includes(9))
  assertFalse(ConversationFilter.UNREAD.includes(-2));assertTrue(ConversationFilter.ATTENTION.includes(-2))
  assertFalse(ConversationFilter.READ.includes(UNREAD_UNKNOWN));assertTrue(ConversationFilter.READ.includes(0))
 }
 @Test fun agentAttentionAndUnreadAreIndependentAndFirstScanStaysUnknown(){
  val mixed=conversationReadState(0,false,true,-2,setOf("message:reply","control:approval"))
  val forced=conversationReadState(-1,true,true,-2,setOf("control:approval"))
  val attentionOnly=conversationReadState(0,false,true,-2,setOf("control:approval"))
  for(state in listOf(mixed,forced)){assertTrue(ConversationFilter.UNREAD.includes(state));assertTrue(ConversationFilter.ATTENTION.includes(state));assertEquals(-2,state.badge)}
  assertFalse(ConversationFilter.UNREAD.includes(attentionOnly));assertTrue(ConversationFilter.ATTENTION.includes(attentionOnly))
  assertNull(conversationReadState(0,false,true,null,null).unread)
  assertNull(conversationReadState(0,false).unread)
  assertFalse(conversationReadState(0,true).unread!!)
  assertNull(conversationReadState(null,false,true,-2,setOf("message:reply")).unread)
  val row=c("mixed");assertEquals("mixed",nextUnreadConversation(listOf(row),"other"){mixed})
 }

}
