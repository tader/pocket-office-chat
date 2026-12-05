package nl.tader.chat

import org.json.*
import org.junit.*
import org.junit.Assert.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class UnreadDatasetMigrationTest {
 private val context get()=RuntimeEnvironment.getApplication() as android.content.Context
 private lateinit var store:ChatStore
 private val server="https://office.example"
 private val binding=server+"\u0000encrypted-fixture\u0000iv-fixture"
 private val dataset="6ed9ba27-51a4-4f4f-aae6-a719e53576ce"
 private val generation="49230b4f-024d-4c55-83f4-a5f53bd6a568"
 private fun identity(id:String=dataset,gen:String=generation)=JSONObject().put("datasetId",id).put("generation",gen)
 private fun review(id:JSONObject=identity(),prior:String=server,required:Boolean=false)=JSONObject().put("identity",id).put("previousServer",prior).put("reviewRequired",required).put("previousIdentityVerified",true)
 @Before fun setup(){
  store=ChatStore(context);store.put("legacy","Legacy","Offline","human")
  store.receive("legacy",JSONArray().put(JSONObject().put("id","received").put("text","Retained history").put("created",1)))
  store.queue("legacy","Retained outbox",op="retained-op");store.saveDraft("legacy","Retained draft",3);store.markRead("legacy",true)
  context.getSharedPreferences("chat-ui",0).edit().putString("metadataServer",server).commit()
 }
 @After fun close(){store.close()}
 @Test fun verifiedSameServerUpgradePreservesAllChatDataAndUnblocksCounts(){
  val revision=store.unreadRevision()
  assertTrue(UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store))
  assertTrue(store.unreadRevision()>revision);assertEquals(-1,UnreadDatabaseBinding.read(context,binding,store)["legacy"])
  assertEquals("Retained draft",store.draft("legacy").first);assertTrue(store.messages("legacy").any{it.optString("text")=="Retained history"})
  assertTrue(store.pending().any{it.optString("opId")=="retained-op"})
  val current=store.unreadRevision();assertFalse(UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store));assertEquals(current,store.unreadRevision())
 }
 @Test fun rejectedDatasetReviewCannotClaimLegacyHistory(){
  try{UnreadDatabaseBinding.authorize(context,binding,identity(),review(required=true),store);fail("Unreviewed dataset accepted")}catch(_:IllegalArgumentException){}
  assertNull(store.unreadOwner()?.owner)
 }
 @Test fun changedIdentityCannotUseAnOldProof(){
  try{UnreadDatabaseBinding.authorize(context,binding,identity(gen="a4e7a3d8-6de2-448a-8be3-06f7482c4e84"),review(),store);fail("Changed identity accepted")}catch(_:IllegalArgumentException){}
 }
 @Test fun missingLegacyServerEvidenceDoesNotAdoptPopulatedHistory(){
  context.getSharedPreferences("chat-ui",0).edit().remove("metadataServer").commit()
  try{UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store);fail("Unproven legacy server accepted")}catch(_:IllegalArgumentException){}
 }
 @Test fun differentServerCannotAdoptLegacyHistory(){
  try{UnreadDatabaseBinding.authorize(context,"https://other.example\u0000encrypted\u0000iv",identity(),review(prior="https://other.example"),store);fail("Foreign server accepted")}catch(_:IllegalArgumentException){}
 }
 @Test fun tokenRotationForVerifiedSameDatasetKeepsLegacyData(){
  UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store)
  val rotated=server+"\u0000rotated-fixture\u0000rotated-iv"
  assertTrue(UnreadDatabaseBinding.authorize(context,rotated,identity(),review(),store));assertEquals(-1,UnreadDatabaseBinding.read(context,rotated,store)["legacy"])
 }
 @Test fun anotherDatasetOrRestoreCannotOverwriteVerifiedOwner(){
  UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store)
  val owner=store.unreadOwner()?.owner
  for(next in listOf(identity(id="894dc03e-d826-42b9-af60-60a088f85556"),identity(gen="a4e7a3d8-6de2-448a-8be3-06f7482c4e84"))){
   try{UnreadDatabaseBinding.authorize(context,binding,next,review(next),store);fail("Changed dataset accepted")}catch(_:IllegalArgumentException){}
  }
  assertEquals(owner,store.unreadOwner()?.owner)
 }
 @Test fun staleCredentialsAreRejectedBeforeMigrationWork(){
  val prefs=context.getSharedPreferences("chat-server",0)
  prefs.edit().putString("url",server).putString("token","new-encrypted-fixture").putString("iv","new-iv-fixture").commit()
  val transport=ChatTransport(context);var applied=false
  try{transport.withBinding(binding){applied=true};fail("Old credentials accepted")}catch(_:IllegalArgumentException){}
  assertFalse(applied);assertNull(store.unreadOwner()?.owner)
 }
 @Test fun peerOnlyFirstEnrollmentCannotAdoptLegacyUnreadData(){
  val peerOnly=review().put("previousIdentityVerified",false)
  repeat(2){try{UnreadDatabaseBinding.authorize(context,binding,identity(),peerOnly,store);fail("Peer URL used as dataset proof")}catch(_:IllegalArgumentException){}}
  assertNull(store.unreadOwner())
 }
 @Test fun failedSqliteOwnerWriteCannotExposeOrSuppressRetry(){
  val before=store.unreadRevision()
  store.writableDatabase.execSQL("CREATE TRIGGER fail_owner BEFORE INSERT ON chat_unread_binding BEGIN SELECT RAISE(ABORT,'owner write failure'); END")
  try{UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store);fail("Write failure accepted")}catch(_:android.database.SQLException){}
  assertNull(store.unreadOwner());assertEquals(before,store.unreadRevision())
  try{UnreadDatabaseBinding.read(context,binding,store);fail("Failed owner exposed")}catch(_:IllegalArgumentException){}
  store.writableDatabase.execSQL("DROP TRIGGER fail_owner")
  assertTrue(UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store));assertTrue(store.unreadRevision()>before)
  assertEquals(-1,UnreadDatabaseBinding.read(context,binding,store)["legacy"])
 }
 @Test fun schemaNineUpgradeRetainsHistoryDraftOutboxAndReadState(){
  store.writableDatabase.execSQL("DROP TABLE chat_unread_binding");store.writableDatabase.version=9;store.close()
  store=ChatStore(context)
  assertEquals(10,store.readableDatabase.version);assertTrue(store.unreadOwner()?.owner.isNullOrEmpty())
  assertEquals("Retained draft",store.draft("legacy").first);assertTrue(store.pending().any{it.optString("opId")=="retained-op"})
  assertTrue(store.isForcedUnread("legacy"));assertTrue(UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store))
 }

 @Test fun upgradeRetainsUnknownLegacyServerEvenAfterLiveMetadataChanges(){
  context.getSharedPreferences("chat-ui",0).edit().remove("metadataServer").commit()
  store.writableDatabase.execSQL("DROP TABLE chat_unread_binding");store.writableDatabase.version=9;store.close();store=ChatStore(context)
  assertTrue(store.unreadOwner()!!.legacyData);assertNull(store.unreadOwner()!!.legacyServer)
  context.getSharedPreferences("chat-ui",0).edit().putString("metadataServer",server).commit()
  try{UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store);fail("Later server metadata manufactured legacy provenance")}catch(_:IllegalArgumentException){}
  assertTrue(store.unreadOwner()?.owner.isNullOrEmpty())
 }

 @Test fun confirmedRestoreBlocksAndInvalidatesCountsWithoutChangingOwnerEvidence(){
  UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store)
  val original=store.unreadOwner()!!;val before=store.unreadRevision()
  UnreadDatabaseBinding.block(context,store)
  assertTrue(UnreadDatabaseBinding.isBlocked(context));assertTrue(store.unreadRevision()>before)
  assertEquals(original.owner,store.unreadOwner()!!.owner);assertEquals(original.dataset,store.unreadOwner()!!.dataset);assertTrue(store.unreadOwner()!!.blocked)
  try{UnreadDatabaseBinding.read(context,binding,store);fail("Restored counts remained visible")}catch(_:IllegalArgumentException){}
  val restored=identity(gen="a4e7a3d8-6de2-448a-8be3-06f7482c4e84")
  try{UnreadDatabaseBinding.authorize(context,binding,restored,review(restored),store);fail("New generation adopted")}catch(_:IllegalArgumentException){}
  assertTrue(UnreadDatabaseBinding.isBlocked(context));assertEquals("Retained draft",store.draft("legacy").first)
  UnreadDatabaseBinding.authorize(context,binding,identity(),review(),store)
  assertFalse(UnreadDatabaseBinding.isBlocked(context));assertFalse(store.unreadOwner()!!.blocked);assertEquals(-1,UnreadDatabaseBinding.read(context,binding,store)["legacy"])
 }

}
