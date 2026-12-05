package nl.tader.chat

/** Main-thread coordinator. Only immutable published counts are read by the UI. */
internal class UnreadSnapshots(
 private val revision: () -> Long,
 private val load: (String) -> Map<String, Int>,
 private val execute: (() -> Unit) -> Unit,
 private val post: (() -> Unit) -> Unit,
 private val changed: () -> Unit,
 private val liveBinding: (() -> String)? = null
) {
 private data class Snapshot(val binding: String, val revision: Long, val counts: Map<String, Int>)
 private var snapshot: Snapshot? = null
 private var binding = ""
 private var generation = 0L
 private var running = false
 private var ticket: java.util.concurrent.atomic.AtomicBoolean? = null
 private var enabled = true
 private var failed: Long? = null
 var version = 0L
  private set
 fun count(id: String, expectedBinding: String = binding): Int? = snapshot?.takeIf { it.binding == expectedBinding }?.counts?.get(id) ?: if (snapshot?.binding == expectedBinding) 0 else null
 fun refresh(nextBinding: String) {
  if (!enabled) return
  if (binding != nextBinding) { val redraw=snapshot!=null||running; ticket?.set(true); binding = nextBinding; generation++; snapshot = null; failed = null; version++; if(redraw)post{if(enabled)changed()} }
  val wanted = revision()
  if (wanted < 0 || running || snapshot?.revision == wanted || failed == wanted) return
  running = true
  val epoch = generation; val target = binding
  val cancelled = java.util.concurrent.atomic.AtomicBoolean(); ticket = cancelled
  execute {
   val counts = try { if (cancelled.get()) null else load(target).toMap() } catch (_: Exception) { null }
   post {
    running = false
    if (!enabled) return@post
    val actualBinding=liveBinding?.invoke()?:binding
    if(actualBinding!=binding){refresh(actualBinding);return@post}
    if (generation != epoch || binding != target || revision() != wanted) { refresh(binding); return@post }
    if (counts == null) failed = wanted
    else { snapshot = Snapshot(target, wanted, java.util.Collections.unmodifiableMap(counts)); version++ }
    changed()
   }
  }
 }
 fun start(nextBinding: String) { enabled = true; refresh(nextBinding) }
 fun stop() { enabled = false; ticket?.set(true); generation++; snapshot = null; failed = null; version++ }
 fun retry(nextBinding: String) { failed = null; refresh(nextBinding) }
}
