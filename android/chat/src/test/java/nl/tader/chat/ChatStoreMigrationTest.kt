package nl.tader.chat

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk=[27])
class ChatStoreMigrationTest {
 @Test fun existingVersionSixKeepsUserDataAndAddsPresentationColumns(){
  val context=RuntimeEnvironment.getApplication() as Context
  val name="chat-version-six.sqlite"
  context.deleteDatabase(name)
  val path=context.getDatabasePath(name);path.parentFile!!.mkdirs()
  SQLiteDatabase.openOrCreateDatabase(path,null).use { db ->
   db.execSQL("CREATE TABLE conversations(id TEXT PRIMARY KEY,title TEXT NOT NULL,source TEXT NOT NULL,kind TEXT NOT NULL,pinned INTEGER NOT NULL DEFAULT 0,collection TEXT NOT NULL DEFAULT '',updated INTEGER NOT NULL)")
   db.execSQL("CREATE TABLE messages(id TEXT PRIMARY KEY,conversation TEXT NOT NULL,text TEXT NOT NULL,state TEXT NOT NULL,created INTEGER NOT NULL,thread_id TEXT NOT NULL DEFAULT '',reply_to TEXT NOT NULL DEFAULT '',remote_id TEXT)")
   db.execSQL("CREATE TABLE drafts(conversation TEXT PRIMARY KEY,text TEXT NOT NULL,cursor INTEGER NOT NULL)")
   db.execSQL("CREATE TABLE collections(name TEXT PRIMARY KEY)")
   db.execSQL("CREATE TABLE membership(conversation TEXT NOT NULL,collection TEXT NOT NULL,PRIMARY KEY(conversation,collection))")
   db.execSQL("INSERT INTO conversations VALUES('conversation','Private title','Provider','human',1,'Work',1)")
   db.execSQL("INSERT INTO messages(id,conversation,text,state,created,remote_id) VALUES('remote:conversation:one','conversation','[Bericht verwijderd]','Van: Author',1,'one')")
   db.execSQL("INSERT INTO messages(id,conversation,text,state,created) VALUES('immutable-send','conversation','Unsent text','queued',2)")
   db.execSQL("INSERT INTO drafts VALUES('conversation','Draft with cursor',5)")
   db.version=6
  }
  try { ChatStore(context,name).use { store ->
   assertEquals(11,store.readableDatabase.version)
   val rows=store.messages("conversation")
   assertEquals(2,rows.size)
   assertEquals("[Bericht verwijderd]",rows[0].getString("text"))
   assertEquals("",rows[0].getString("uiPlaceholder"))
   assertEquals("",rows[0].getString("uiStatus"))
   assertEquals("immutable-send",store.pending().single().getString("opId"))
   assertEquals("Unsent text",store.pending().single().getString("text"))
   assertEquals("Draft with cursor" to 5,store.draft("conversation"))
   assertTrue(store.conversation("conversation")!!.pinned)
   assertEquals(0,store.metadataOperations().length())
  }
  ChatStore(context,name).use { store -> assertEquals(2,store.messages("conversation").size);assertEquals("Draft with cursor" to 5,store.draft("conversation")) }
  } finally { context.deleteDatabase(name) }
 }
}
