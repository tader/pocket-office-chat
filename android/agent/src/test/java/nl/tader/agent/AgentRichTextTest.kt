package nl.tader.agent

import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.TableLayout
import android.widget.TextView
import nl.tader.agent.AgentRichText.Block
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class AgentRichTextTest {
 private val context get()=RuntimeEnvironment.getApplication()
 private fun views(v:View):List<View> = listOf(v)+(if(v is ViewGroup)(0 until v.childCount).flatMap{views(v.getChildAt(it))}else emptyList())

 @Test fun pipeTableBecomesTableBlockWithAlignmentAndPadding(){
  val blocks=AgentRichText.parse("Q3:\n| Regio | Omzet | Δ |\n|:---|---:|:-:|\n| Noord | € 412k | +8% |\n| Zuid | **€ 288k** |\nAfter")
  assertEquals(3,blocks.size)
  assertEquals(Block.Text("Q3:"),blocks[0])
  val table=blocks[1] as Block.Table
  assertEquals(listOf("Regio","Omzet","Δ"),table.header)
  assertEquals(listOf(-1,1,0),table.align)
  assertEquals(listOf(listOf("Noord","€ 412k","+8%"),listOf("Zuid","€ 288k","")),table.rows)
  assertEquals(Block.Text("After"),blocks[2])
 }
 @Test fun tablesInsideCodeFencesStayText(){
  val text="```\n| a | b |\n|---|---|\n| 1 | 2 |\n```"
  assertEquals(listOf(Block.Text(text)),AgentRichText.parse(text))
 }
 @Test fun pipesWithoutSeparatorAreNotTables(){
  assertTrue(AgentRichText.parse("a | b\nc | d").single() is Block.Text)
 }
 @Test fun escapedPipesStayInsideCells(){
  assertEquals(listOf("a|b","c"),AgentRichText.cells("| a\\|b | c |"))
 }
 @Test fun markdownImagesSplitTextAndOnlyAllowDataOrHttp(){
  val blocks=AgentRichText.parse("Look ![chart](data:image/png;base64,AAAA) then ![x](javascript:alert(1)) end\n![web](https://example.org/a.png)")
  assertEquals(Block.Text("Look"),blocks[0])
  assertEquals(Block.Image("data:image/png;base64,AAAA","chart"),blocks[1])
  assertEquals(Block.Text(" then ![x](javascript:alert(1)) end"),blocks[2])
  assertEquals(Block.Image("https://example.org/a.png","web"),blocks[3])
 }
 @Test fun contentBlocksKeepImagesAsMarkdown(){
  val content=JSONArray()
   .put(JSONObject().put("type","text").put("text","Here"))
   .put(JSONObject().put("type","image_url").put("image_url",JSONObject().put("url","data:image/png;base64,QUJD")))
   .put(JSONObject().put("type","image").put("source",JSONObject().put("type","base64").put("media_type","image/jpeg").put("data","REVG")))
   .put(JSONObject().put("type","image").put("source",JSONObject().put("type","file").put("path","/etc/passwd")))
   .put(JSONObject().put("type","tool_result"))
  assertEquals("Here\n![image](data:image/png;base64,QUJD)\n![image](data:image/jpeg;base64,REVG)\n[image]\n[tool_result]",AgentRichText.markdown(content))
  assertEquals("[image]",AgentProjection.content(JSONArray().put(JSONObject().put("type","image"))))
 }
 @Test fun boundingKeepsNewestTextAndWholeTables(){
  val table=Block.Table(listOf("a","b"),listOf(listOf("1","2")),listOf(-1,-1))
  val (kept,cut)=AgentRichText.bounded(listOf(Block.Text("x".repeat(50)),table,Block.Text("tail")),10)
  assertTrue(cut)
  assertEquals(listOf(Block.Text("xx"),table,Block.Text("tail")),kept)
 }
 @Test fun viewRendersGridAndConsentButtonForRemoteImages(){
  val root=AgentRichText.view(context,"| a | b |\n|---|---|\n| 1 | 2 |\n![w](https://example.org/i.png)")
  val all=views(root)
  assertEquals(1,all.filterIsInstance<TableLayout>().size)
  assertTrue(all.any{it is HorizontalScrollView})
  assertEquals(listOf("a","b","1","2"),all.filterIsInstance<TableLayout>().single().let{views(it).filterIsInstance<TextView>().map{v->v.text.toString()}})
  val load=all.filterIsInstance<Button>().single()
  assertTrue(load.text.toString().contains("example.org"))
  assertTrue(load.isEnabled)
 }
 @Test fun insecureImageLinksNeverLoad(){
  val button=views(AgentRichText.view(context,"![w](http://example.org/i.png)")).filterIsInstance<Button>().single()
  assertFalse(button.isEnabled)
 }

 // Question card
 private fun clarify(vararg choices:String)=AgentControl("run","clarify","q",1,JSONObject().put("question","Which tone?").apply{if(choices.isNotEmpty())put("choices",JSONArray(choices.toList()))})
 @Test fun answerCompositionCoversChoiceOtherAndComment(){
  val c=listOf("Formal","Casual")
  assertNull(AgentQuestion.answer(c,AgentQuestionState()))
  assertEquals("Casual",AgentQuestion.answer(c,AgentQuestionState(selected=1)))
  assertEquals("Casual\n\nKeep it short",AgentQuestion.answer(c,AgentQuestionState(selected=1,comment=" Keep it short ")))
  assertNull(AgentQuestion.answer(c,AgentQuestionState(selected=2,other="  ")))
  assertEquals("Pirate",AgentQuestion.answer(c,AgentQuestionState(selected=2,other="Pirate")))
  assertEquals("Free text",AgentQuestion.answer(emptyList(),AgentQuestionState(other="Free text",comment="ignored")))
 }
 @Test fun legacyPlainDraftBecomesOtherText(){
  assertEquals(AgentQuestionState(other="old answer"),AgentQuestionState.decode("old answer"))
  val state=AgentQuestionState(1,"o","c");assertEquals(state,AgentQuestionState.decode(state.encode()))
 }
 @Test fun choicesAcceptObjectsAndDropDuplicates(){
  val raw=JSONObject().put("choices",JSONArray().put("A").put(JSONObject().put("label","B")).put("A").put("  ").put(3))
  assertEquals(listOf("A","B"),AgentQuestion.choices(raw))
 }
 @Test fun digitsSelectOtherRevealsFieldAndCtrlEnterSubmits(){
  var saved="";val sent=mutableListOf<Pair<String,String>>()
  val card=AgentQuestionCard(context,clarify("Formal","Casual"),"",{saved=it},{a,c->sent+=a to c})
  val other=views(card).filterIsInstance<EditText>().first{it.tag=="agent-question-other"}
  assertEquals(View.GONE,other.visibility)
  card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_2))
  assertEquals(1,AgentQuestionState.decode(saved).selected)
  card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_3))
  assertEquals(View.VISIBLE,other.visibility)
  other.setText("Dry")
  card.dispatchKeyEvent(KeyEvent(0,0,KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_ENTER,0,KeyEvent.META_CTRL_ON))
  assertEquals(listOf("Dry" to ""),sent)
 }
 @Test fun blankAnswerIsRefusedAndClaimedCardsCannotSubmit(){
  val sent=mutableListOf<String>()
  val card=AgentQuestionCard(context,clarify("Formal"),"",{},{a,_->sent+=a})
  card.trySubmit("");assertTrue(sent.isEmpty())
  card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_1))
  card.setClaimed(true);card.trySubmit("");assertTrue(sent.isEmpty())
  card.setClaimed(false);card.trySubmit("");assertEquals(listOf("Formal"),sent)
 }
 @Test fun approvalCardMapsDigitsToOnceAndDeny(){
  val sent=mutableListOf<String>()
  val card=AgentQuestionCard(context,AgentControl("run","approval","a",null,JSONObject().put("command","rm -rf build")),"",{},{_,c->sent+=c})
  assertEquals(2,views(card).filterIsInstance<Button>().size)
  card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_2))
  card.dispatchKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN,KeyEvent.KEYCODE_1))
  assertEquals(listOf("deny","once"),sent)
 }
}
