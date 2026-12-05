package nl.tader.chat

import org.junit.Assert.*
import org.junit.Test

class UnreadSnapshotsTest {
 private class Fixture {
  var revision=0L;var rows=mapOf("a" to 2);var publications=0
  val work=java.util.ArrayDeque<()->Unit>();val main=java.util.ArrayDeque<()->Unit>()
  val cache=UnreadSnapshots({revision},{rows},{work.add(it)},{main.add(it)},{publications++})
  fun complete(){work.removeFirst().invoke();while(main.isNotEmpty())main.removeFirst().invoke()}
 }
 @Test fun initialLoadingIsNotZeroAndUiReadsDoNotStartOrWaitForSql(){
  val f=Fixture();f.cache.refresh("one");assertNull(f.cache.count("a"));repeat(100){assertNull(f.cache.count("a"));f.cache.refresh("one")};assertEquals(1,f.work.size)
  f.complete();assertEquals(2,f.cache.count("a"));assertEquals(0,f.cache.count("missing"));assertEquals(1,f.publications)
 }
 @Test fun lastKnownSnapshotRemainsAvailableWhileRefreshIsBlocked(){
  val f=Fixture();f.cache.refresh("one");f.complete();f.revision++;f.rows=mapOf("a" to -1);f.cache.refresh("one")
  repeat(100){assertEquals(2,f.cache.count("a"))};f.complete();assertEquals(-1,f.cache.count("a"))
 }
 @Test fun committedChangeDuringScanGetsTrailingRefreshAndCannotPublishOldResult(){
  val f=Fixture();f.cache.refresh("one");f.work.removeFirst().invoke();f.revision++;f.rows=mapOf("a" to 9)
  repeat(10){f.cache.refresh("one")};f.main.removeFirst().invoke();assertNull(f.cache.count("a"));assertEquals(0,f.publications);assertEquals(1,f.work.size)
  f.complete();assertEquals(9,f.cache.count("a"));assertEquals(1,f.publications)
 }
 @Test fun oldBindingCompletionCannotOverwriteNewAccount(){
  val f=Fixture();f.cache.refresh("one");f.work.removeFirst().invoke();f.cache.refresh("two");f.rows=mapOf("b" to 7)
  assertNull(f.cache.count("a"));f.main.removeFirst().invoke();assertNull(f.cache.count("a"));f.complete();assertEquals(0,f.cache.count("a"));assertEquals(7,f.cache.count("b"))
 }
 @Test fun detachRejectsPendingWorkAndReattachReloads(){
  val f=Fixture();f.cache.refresh("one");f.cache.stop();f.complete();assertEquals(0,f.publications);assertNull(f.cache.count("a"))
  f.cache.start("one");f.complete();assertEquals(2,f.cache.count("a"))
 }
 @Test fun failuresKeepPreviousCountsAndCanBeRetriedWithoutRenderLoop(){
  val work=java.util.ArrayDeque<()->Unit>();val main=java.util.ArrayDeque<()->Unit>();var fail=true
  val c=UnreadSnapshots({0},{if(fail)throw IllegalStateException("busy")else mapOf("a" to 3)},{work.add(it)},{main.add(it)},{})
  c.refresh("one");work.removeFirst().invoke();main.removeFirst().invoke();repeat(10){c.refresh("one")};assertTrue(work.isEmpty());assertNull(c.count("a"))
  fail=false;c.retry("one");work.removeFirst().invoke();main.removeFirst().invoke();assertEquals(3,c.count("a"))
 }
 @Test fun liveBindingIsCheckedBeforePublicationWithoutAnInterveningRefresh(){
  val work=java.util.ArrayDeque<()->Unit>();val main=java.util.ArrayDeque<()->Unit>();var live="one"
  val cache=UnreadSnapshots({0},{mapOf("a" to 4)},{work.add(it)},{main.add(it)},{},liveBinding={live})
  cache.refresh("one");work.removeFirst().invoke();live="two";main.removeFirst().invoke();assertNull(cache.count("a","two"));assertEquals(1,work.size)
 }
 @Test fun inFlightCommitCannotBePublishedAndWriterCompletionResumesLoading(){
  val f=Fixture();f.cache.refresh("one");f.work.removeFirst().invoke();f.revision=-1;f.main.removeFirst().invoke()
  assertNull(f.cache.count("a"));assertTrue(f.work.isEmpty());f.revision=1;f.rows=mapOf("a" to 5);f.cache.refresh("one");f.complete();assertEquals(5,f.cache.count("a"))
 }

}
