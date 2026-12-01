package app.pessoal.produtividade

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.view.*
import android.view.animation.DecelerateInterpolator

/** A native map: local branch offsets, a bounded viewport and explicit move mode. */
internal class TreeMapView(
    context:Context,nodes:List<TreePosition>,saved:Camera?,private val dark:Boolean,private val collapsed:Set<String>,
    private val onCamera:(Camera)->Unit,private val onNode:(Item)->Unit,
    private val onMove:(String,Float,Float)->Unit
):View(context){
    data class Camera(val scale:Float,val x:Float,val y:Float)
    private data class Node(val item:Item,val rect:RectF,val title:String,var offsetX:Float,var offsetY:Float)
    private val density=resources.displayMetrics.density
    private val ink=if(dark)0xffF1F3F7.toInt() else 0xff21252B.toInt()
    private val accent=if(dark)0xffA0B6FF.toInt() else 0xff3660AA.toInt()
    private val muted=if(dark)0xffA6B0C0.toInt() else 0xff6B7380.toInt()
    private val surface=if(dark)0xff1C2330.toInt() else Color.WHITE
    private val canvasColor=if(dark)0xff10141B.toInt() else 0xffF9FAFC.toInt()
    private val border=if(dark)0xff3B485E.toInt() else 0xffD3D9E3.toInt()
    private val rootFill=if(dark)0xffA0B6FF.toInt() else 0xff21252B.toInt()
    private val rootText=if(dark)0xff111A32.toInt() else Color.WHITE
    private val gridColor=if(dark)0xff293240.toInt() else 0xffE2E6ED.toInt()
    private val linkColor=if(dark)0xff66758D.toInt() else 0xffADB6C6.toInt()
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val titleFace=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val textPaint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{textSize=13f;typeface=titleFace}
    private val offsets=mapOffsets(nodes)
    private val data=nodes.map{p->
        val root=p.item.kind=="goal"
        val display=if(p.item.id in collapsed)"▸ "+p.item.title else p.item.title
        val w=(textPaint.measureText(display)+42f).coerceIn(if(root)104f else 76f,if(root)154f else 126f)
        val h=if(root)42f else 36f
        val offset=offsets[p.item.id]?:MapOffset()
        val x=p.x*156f+100f+offset.x;val y=p.depth*86f+38f+offset.y
        Node(p.item,RectF(x-w/2,y-h/2,x+w/2,y+h/2),TextUtils.ellipsize(display,textPaint,w-32f,TextUtils.TruncateAt.END).toString(),p.item.mapX,p.item.mapY)
    }
    private val index=data.associateBy{it.item.id}
    private val children=data.groupBy{it.item.parent}
    private val bounds=RectF()
    private val visible=RectF()
    private val path=Path()
    private var scale=saved?.scale?:density
    private var tx=saved?.x?:0f;private var ty=saved?.y?:0f
    private var initialized=false;private var initial=saved
    private var multi=false
    private var pointer=-1
    private var downX=0f;private var downY=0f;private var lastX=0f;private var lastY=0f
    private var panning=false
    private var selectedId:String?=null
    private val slop=ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private val hold=Runnable{if(pointer!=-1&&!multi&&!panning&&candidate!=null){beginDrag(candidate!!);invalidate()}}
    private var moveMode=false
    private var candidate:Node?=null
    private var dragged:Node?=null
    private var branch:List<Node> = emptyList()
    private var movedX=0f;private var movedY=0f
    private var animation:ValueAnimator?=null
    private fun hit(x:Float,y:Float):Node?{val wx=(x-tx)/scale;val wy=(y-ty)/scale;val padding=(6*density/scale).coerceAtMost(16f);return data.asReversed().firstOrNull{it.rect.contains(wx,wy)}?:data.asReversed().firstOrNull{wx>=it.rect.left-padding&&wx<=it.rect.right+padding&&wy>=it.rect.top-padding&&wy<=it.rect.bottom+padding}}
    private fun descendants(node:Node):List<Node>{val out=ArrayList<Node>();val seen=HashSet<String>();val queue=ArrayDeque<Node>();queue.add(node);while(queue.isNotEmpty()){val n=queue.removeFirst();if(!seen.add(n.item.id))continue;out.add(n);children[n.item.id].orEmpty().forEach{queue.add(it)}};return out}
    private fun recalcBounds(){if(data.isEmpty()){bounds.set(0f,0f,200f,100f);return};bounds.set(data.first().rect);data.forEach{bounds.union(it.rect)};bounds.inset(-24f,-24f)}
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScaleBegin(detector:ScaleGestureDetector):Boolean{multi=true;removeCallbacks(hold);cancelDrag();return true}
        override fun onScale(detector:ScaleGestureDetector):Boolean{zoom(detector.scaleFactor,detector.focusX,detector.focusY);return true}
    })
    private fun beginDrag(node:Node){
        if(dragged!=null)return
        dragged=node;selectedId=node.item.id;branch=descendants(node)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
    private fun dragBy(dxScreen:Float,dyScreen:Float){
        val n=dragged?:return
        val delta=boundedMapDelta(n.offsetX+movedX,n.offsetY+movedY,dxScreen,dyScreen,scale)
        movedX+=delta.x;movedY+=delta.y;branch.forEach{it.rect.offset(delta.x,delta.y)};invalidate()
    }
    init{isClickable=true;isFocusable=true;contentDescription="Mapa de metas. Use a lista para navegar com leitor de tela.";background=android.graphics.drawable.GradientDrawable().apply{setColor(canvasColor);cornerRadius=20*density;setStroke(density.toInt().coerceAtLeast(1),border)};clipToOutline=true;recalcBounds()}
    fun setMoveMode(value:Boolean){removeCallbacks(hold);cancelDrag();moveMode=value;selectedId=null;invalidate()}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh);if(w<=0||h<=0)return
        if(!initialized){initialized=true;if(initial==null){if(data.size<=9)fit(false)else centerRoot(false)}else changed();initial=null}else changed()
    }
    private fun fitScale()=minOf(width/bounds.width(),height/bounds.height(),density*1.4f).coerceAtLeast(0.000001f)
    fun fit(animate:Boolean=true){if(width<=0||height<=0)return;val s=fitScale();cameraTo(s,width/2f-bounds.centerX()*s,height/2f-bounds.centerY()*s,animate)}
    fun centerRoot(animate:Boolean=true){if(width<=0||height<=0)return;val r=data.firstOrNull()?.rect?:return;val s=density.coerceAtLeast(fitScale());cameraTo(s,width/2f-r.centerX()*s,42*density-r.top*s,animate)}
    fun centerNode(id:String){if(width<=0||height<=0)return;val r=index[id]?.rect?:return;val s=maxOf(scale,density);cameraTo(s,width/2f-r.centerX()*s,height/2f-r.centerY()*s,true)}
    fun zoomBy(factor:Float,x:Float=width/2f,y:Float=height/2f){val s=zoomScale(factor);val ratio=s/scale;cameraTo(s,x-(x-tx)*ratio,y-(y-ty)*ratio,true)}
    private fun zoomScale(factor:Float)=(scale*factor).coerceIn(minOf(fitScale(),density*0.25f),density*3.2f)
    private fun zoom(factor:Float,x:Float,y:Float){val s=zoomScale(factor);val ratio=s/scale;tx=x-(x-tx)*ratio;ty=y-(y-ty)*ratio;scale=s;changed()}
    private fun cameraTo(s:Float,x:Float,y:Float,animate:Boolean){
        animation?.cancel()
        if(!animate||!ValueAnimator.areAnimatorsEnabled()){scale=s;tx=x;ty=y;changed();return}
        val fromS=scale;val fromX=tx;val fromY=ty
        animation=ValueAnimator.ofFloat(0f,1f).apply{duration=220;interpolator=DecelerateInterpolator();addUpdateListener{a->val f=a.animatedValue as Float;scale=fromS+(s-fromS)*f;tx=fromX+(x-fromX)*f;ty=fromY+(y-fromY)*f;changed()};start()}
    }
    private fun changed(){
        val margin=42*density
        fun clamp(v:Float,start:Float,end:Float,viewport:Int):Float{
            val low=minOf(margin-end*scale,viewport-margin-end*scale)
            val high=maxOf(viewport-margin-start*scale,margin-start*scale)
            return v.coerceIn(low,high)
        }
        tx=clamp(tx,bounds.left,bounds.right,width);ty=clamp(ty,bounds.top,bounds.bottom,height)
        onCamera(Camera(scale,tx,ty));invalidate()
    }
    private fun cancelDrag(){
        if(dragged!=null){branch.forEach{it.rect.offset(-movedX,-movedY)};invalidate()}
        dragged=null;candidate=null;branch=emptyList();movedX=0f;movedY=0f
    }
    private fun commitDrag(){
        val n=dragged
        if(n!=null){
            val x=n.offsetX+movedX;val y=n.offsetY+movedY
            if(validMapOffset(x,y)){
                if(movedX!=0f||movedY!=0f)onMove(n.item.id,x,y);n.offsetX=x;n.offsetY=y
                dragged=null;branch=emptyList();movedX=0f;movedY=0f;candidate=null;recalcBounds();changed()
            }else cancelDrag()
        }else candidate=null
    }
    override fun onTouchEvent(event:MotionEvent):Boolean{
        when(event.actionMasked){
            MotionEvent.ACTION_DOWN->{
                animation?.cancel();removeCallbacks(hold);cancelDrag()
                pointer=event.getPointerId(0);multi=false;panning=false
                downX=event.x;downY=event.y;lastX=downX;lastY=downY
                candidate=hit(downX,downY);selectedId=candidate?.item?.id
                if(candidate!=null&&!moveMode)postDelayed(hold,ViewConfiguration.getLongPressTimeout().toLong())
                parent?.requestDisallowInterceptTouchEvent(true);invalidate()
            }
            MotionEvent.ACTION_POINTER_DOWN->{multi=true;removeCallbacks(hold);cancelDrag()}
        }
        pinch.onTouchEvent(event)
        when(event.actionMasked){
            MotionEvent.ACTION_MOVE->{
                if(!multi&&!pinch.isInProgress&&pointer!=-1){
                    val i=event.findPointerIndex(pointer)
                    if(i>=0){
                        val x=event.getX(i);val y=event.getY(i)
                        val travelled=kotlin.math.hypot(x-downX,y-downY)
                        if(dragged==null&&!panning&&travelled>slop){
                            removeCallbacks(hold)
                            val node=candidate
                            if(moveMode&&node!=null)beginDrag(node)else{panning=true;candidate=null;selectedId=null}
                            lastX=downX;lastY=downY
                        }
                        if(dragged!=null)dragBy(x-lastX,y-lastY)
                        else if(panning){tx+=x-lastX;ty+=y-lastY;changed()}
                        lastX=x;lastY=y
                    }
                }
            }
            MotionEvent.ACTION_UP->{
                removeCallbacks(hold)
                val tap=if(!multi&&!panning&&dragged==null)candidate else null
                if(!multi)commitDrag()else cancelDrag()
                pointer=-1;parent?.requestDisallowInterceptTouchEvent(false)
                if(tap!=null){performClick();if(moveMode){selectedId=tap.item.id;invalidate()}else onNode(tap.item)}
            }
            MotionEvent.ACTION_CANCEL->{removeCallbacks(hold);cancelDrag();pointer=-1;parent?.requestDisallowInterceptTouchEvent(false)}
        }
        return true
    }
    override fun onDetachedFromWindow(){removeCallbacks(hold);animation?.cancel();cancelDrag();super.onDetachedFromWindow()}
    override fun performClick():Boolean{super.performClick();return true}
    override fun onDraw(c:Canvas){
        super.onDraw(c);if(data.isEmpty()||scale<=0)return
        // Quiet dotted grid, fixed screen density, without a giant bitmap.
        paint.style=Paint.Style.FILL;paint.color=gridColor
        val spacing=22*density
        var gy=(ty%spacing+spacing)%spacing
        while(gy<height){var gx=(tx%spacing+spacing)%spacing;while(gx<width){c.drawCircle(gx,gy,0.85f*density,paint);gx+=spacing};gy+=spacing}
        c.save();c.translate(tx,ty);c.scale(scale,scale)
        visible.set(-tx/scale,-ty/scale,(width-tx)/scale,(height-ty)/scale)
        paint.style=Paint.Style.STROKE;paint.strokeWidth=1.6f;paint.strokeCap=Paint.Cap.ROUND;paint.color=linkColor
        for(n in data){
            val parent=index[n.item.parent]?:continue
            val a=parent.rect;val b=n.rect
            if(maxOf(a.right,b.right)<visible.left||minOf(a.left,b.left)>visible.right||maxOf(a.bottom,b.bottom)<visible.top||minOf(a.top,b.top)>visible.bottom)continue
            val down=b.centerY()>=a.centerY();val start=if(down)a.bottom else a.top;val end=if(down)b.top else b.bottom
            val mid=(start+end)/2f
            path.reset();path.moveTo(a.centerX(),start);path.cubicTo(a.centerX(),mid,b.centerX(),mid,b.centerX(),end);c.drawPath(path,paint)
        }
        paint.style=Paint.Style.FILL
        for(n in data){
            val r=n.rect;if(!RectF.intersects(r,visible))continue
            val root=n.item.kind=="goal";val done=n.item.done;val selected=dragged?.item?.id==n.item.id||(moveMode&&selectedId==n.item.id)
            val radius=r.height()/2f
            paint.color=if(root)rootFill else if(done){if(dark)0xff22392E.toInt() else 0xffE9F3EC.toInt()}else surface
            c.drawRoundRect(r,radius,radius,paint)
            if(!root||selected){paint.style=Paint.Style.STROKE;paint.strokeWidth=if(selected)2.4f else 1.1f;paint.color=if(selected)accent else if(done){if(dark)0xff426B54.toInt() else 0xffAACDB5.toInt()}else border;c.drawRoundRect(r,radius,radius,paint);paint.style=Paint.Style.FILL}
            if(scale>=density*0.22f){
                paint.color=if(root)rootText else if(done){if(dark)0xff8DD6A3.toInt() else 0xff3E7551.toInt()}else accent
                c.drawCircle(r.left+12f,r.centerY(),3.2f,paint)
                paint.color=if(root)rootText else if(done)muted else ink;paint.textSize=13f;paint.typeface=titleFace
                c.drawText(n.title,r.left+22f,r.centerY()-(paint.ascent()+paint.descent())/2f,paint)
                if(moveMode&&!root){paint.color=muted;for(i in -1..1)c.drawCircle(r.right-7f,r.centerY()+i*3.5f,1f,paint)}
            }
        }
        c.restore()
    }
}
