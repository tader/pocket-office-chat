package nl.tader.handoff

import org.json.JSONObject
import org.junit.Test
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class HumanChatProtocolTest {
 private fun denied(action:()->Unit){try{action();fail("Accepted invalid IPC input")}catch(_:IllegalArgumentException){}}
 @Test fun noGenericRouteTokenOrProviderArguments(){for(op in HumanChatProtocol.Operation.entries)for(key in listOf("url","path","method","token","authorization","provider","command"))denied{HumanChatProtocol.validate(op,JSONObject().put(key,"private"))}}
 @Test fun rejectsMissingAndUnboundedSendInput(){denied{HumanChatProtocol.validate(HumanChatProtocol.Operation.SEND,JSONObject())};denied{HumanChatProtocol.validate(HumanChatProtocol.Operation.SEND,JSONObject().put("opId",java.util.UUID.randomUUID().toString()).put("conversationId","c").put("text","x".repeat(65537)))}}
 @Test fun rejectsWrongTypesAndUnboundThread(){denied{HumanChatProtocol.validate(HumanChatProtocol.Operation.ACTIVE,JSONObject().put("clientId","c").put("sequence",1.5))};denied{HumanChatProtocol.validate(HumanChatProtocol.Operation.ACTIVE,JSONObject().put("clientId","c").put("sequence",1).put("threadId","t"))}}
 @Test fun acceptsStableTypedHumanSend(){val op=java.util.UUID.randomUUID().toString();HumanChatProtocol.validate(HumanChatProtocol.Operation.SEND,JSONObject().put("opId",op).put("conversationId","opaque").put("threadId","thread").put("replyToId","message").put("text","Fixture message"))}
 @Test fun excludesOfficeSyncAndAgentOperations(){assertFalse(HumanChatProtocol.Operation.entries.any{it.name.contains("OFFICE")||it.name.contains("AGENT")||it.name.contains("SYNC")})}
}
