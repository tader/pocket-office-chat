package nl.tader.chat

import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.RectF
import android.view.View

/** Read-only geometry, in screen coordinates. In particular, a clipped row's visible top is
 * not its original top. Map the original edge through zoom, then compare it with the padded,
 * ancestor-clipped viewport. No read acknowledgements or history queries belong here. */
internal class TranscriptGeometry(private val viewport:View){
 private val clip=Rect()
 private val usable=RectF()
 private val edge=RectF()
 private val transform=Matrix()
 private val origin=IntArray(2)
 private fun map(view:View,rect:RectF){
  transform.reset();var child=view;val root=view.rootView
  while(child!==root){
   transform.postConcat(child.matrix)
   val parent=child.parent as? View?:break
   transform.postTranslate((child.left-parent.scrollX).toFloat(),(child.top-parent.scrollY).toFloat());child=parent
  }
  root.getLocationOnScreen(origin);transform.postTranslate(origin[0].toFloat(),origin[1].toFloat());transform.mapRect(rect)
 }
 private fun viewportBounds():Boolean{
  if(!viewport.isShown||viewport.width<=0||viewport.height<=0||!viewport.getGlobalVisibleRect(clip))return false
  usable.set(viewport.paddingLeft.toFloat(),viewport.paddingTop.toFloat(),(viewport.width-viewport.paddingRight).toFloat(),(viewport.height-viewport.paddingBottom).toFloat())
  map(viewport,usable)
  return usable.intersect(clip.left.toFloat(),clip.top.toFloat(),clip.right.toFloat(),clip.bottom.toFloat())&&!usable.isEmpty
 }
 private fun descendant(view:View):Boolean{var node:View?=view;while(node!=null){if(node===viewport)return true;node=node.parent as? View};return false}
 fun topVisible(message:View?):Boolean{
  if(message==null||!descendant(message)||!message.isShown||message.height<=0||!viewportBounds())return false
  edge.set(0f,0f,message.width.toFloat(),message.height.toFloat());map(message,edge)
  return edge.top>=usable.top&&edge.top<usable.bottom&&edge.right>usable.left&&edge.left<usable.right
 }
 fun bottomReached(last:View?):Boolean{
  if(!viewportBounds())return false
  if(last==null)return true
  if(!descendant(last)||!last.isShown)return false
  edge.set(0f,0f,last.width.toFloat(),last.height.toFloat());map(last,edge)
  return edge.bottom<=usable.bottom+.01f
 }
}
