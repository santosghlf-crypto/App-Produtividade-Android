package app.pessoal.produtividade

import android.content.Context
import android.graphics.*
import android.text.TextPaint
import android.text.TextUtils
import android.view.*

/** One bounded viewport. Coordinates are world units, independent of device pixels. */
internal class TreeMapView(
    context:Context, nodes:List<TreePosition>, saved:Camera?,
    private val onCamera:(Camera)->Unit, private val onNode:(Item)->Unit
):View(context){
    data class Camera(val scale:Float,val x:Float,val y:Float)
    private val density=resources.displayMetrics.density
    private val unitW=184f;private val unitH=76f;private val stepX=220f;private val stepY=124f
    private data class Node(val item:Item,val rect:RectF,val title:String,val subtitle:String)
    private val paint=Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink=Color.rgb(26,37,54);private val accent=Color.rgb(44,95,189);private val muted=Color.rgb(91,106,128)
    private val textPaint=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{textSize=15f;typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)}
    private val data=nodes.map{p->
        val left=p.x*stepX+20f;val top=p.depth*stepY+20f
        val title=TextUtils.ellipsize(p.item.title,textPaint,unitW-24f,TextUtils.TruncateAt.END).toString()
        Node(p.item,RectF(left,top,left+unitW,top+unitH),title,when(p.item.kind){"goal"->"META";"area"->"ÁREA";"project"->"PROJETO";else->if(p.item.done)"CONCLUÍDA" else "TAREFA"})
    }
    private val index=data.associateBy{it.item.id}
    private val bounds=RectF(0f,0f,(data.maxOfOrNull{it.rect.right}?:200f)+20f,(data.maxOfOrNull{it.rect.bottom}?:100f)+20f)
    private var scale=saved?.scale?:density
    private var tx=saved?.x?:0f;private var ty=saved?.y?:0f
    private var initialized=false;private var initial=saved
    private var multi=false
    private val visible=RectF()
    private val titleFace=Typeface.create("sans-serif-medium",Typeface.NORMAL)
    private val pinch=ScaleGestureDetector(context,object:ScaleGestureDetector.SimpleOnScaleGestureListener(){
        override fun onScaleBegin(detector:ScaleGestureDetector):Boolean{multi=true;return true}
        override fun onScale(detector:ScaleGestureDetector):Boolean{zoom(detector.scaleFactor,detector.focusX,detector.focusY);return true}
    })
    private val gesture=GestureDetector(context,object:GestureDetector.SimpleOnGestureListener(){
        override fun onDown(e:MotionEvent):Boolean=true
        override fun onScroll(e1:MotionEvent?,e2:MotionEvent,distanceX:Float,distanceY:Float):Boolean{
            if(!pinch.isInProgress&&!multi){tx-=distanceX;ty-=distanceY;changed()};return true
        }
        override fun onSingleTapConfirmed(e:MotionEvent):Boolean{
            if(multi)return false
            val x=(e.x-tx)/scale;val y=(e.y-ty)/scale
            val hit=data.firstOrNull{it.rect.contains(x,y)}?:return false
            performClick();onNode(hit.item);return true
        }
        override fun onDoubleTap(e:MotionEvent):Boolean{zoom(1.5f,e.x,e.y);return true}
    })
    init{isClickable=true;isFocusable=true;contentDescription="Mapa de metas interativo. Use o botão Lista para navegar por leitor de tela.";background=android.graphics.drawable.GradientDrawable().apply{setColor(Color.rgb(248,250,253));cornerRadius=16*density;setStroke(density.toInt().coerceAtLeast(1),Color.rgb(219,227,238))};clipToOutline=true}
    override fun onSizeChanged(w:Int,h:Int,oldw:Int,oldh:Int){
        super.onSizeChanged(w,h,oldw,oldh)
        if(w<=0||h<=0)return
        if(!initialized){initialized=true;if(initial==null){if(data.size<=12)fit()else centerRoot()}else changed();initial=null}
        else changed()
    }
    private fun fitScale():Float=minOf(width/bounds.width(),height/bounds.height(),density*1.3f).coerceAtLeast(0.0001f)
    fun fit(){if(width<=0||height<=0)return;scale=fitScale();tx=(width-bounds.width()*scale)/2;ty=(height-bounds.height()*scale)/2;changed()}
    fun centerRoot(){if(width<=0||height<=0)return;scale=density.coerceAtLeast(fitScale());val r=data.firstOrNull()?.rect?:return;tx=width/2f-r.centerX()*scale;ty=24*density-r.top*scale;changed()}
    fun zoomBy(factor:Float)=zoom(factor,width/2f,height/2f)
    private fun zoom(factor:Float,x:Float,y:Float){val old=scale;scale=(scale*factor).coerceIn(minOf(fitScale(),density*0.3f),density*3f);val ratio=scale/old;tx=x-(x-tx)*ratio;ty=y-(y-ty)*ratio;changed()}
    private fun changed(){
        val margin=48*density
        fun clamp(v:Float,content:Float,viewport:Int):Float{
            val low=minOf(margin-content,viewport-content-margin,(viewport-content)/2f)
            val high=maxOf(viewport-margin,margin,(viewport-content)/2f)
            return v.coerceIn(low,high)
        }
        tx=clamp(tx,bounds.width()*scale,width);ty=clamp(ty,bounds.height()*scale,height)
        onCamera(Camera(scale,tx,ty));invalidate()
    }
    override fun onTouchEvent(event:MotionEvent):Boolean{
        if(event.actionMasked==MotionEvent.ACTION_DOWN){multi=false;parent?.requestDisallowInterceptTouchEvent(true)}
        if(event.pointerCount>1)multi=true
        pinch.onTouchEvent(event);gesture.onTouchEvent(event)
        if(event.actionMasked in listOf(MotionEvent.ACTION_UP,MotionEvent.ACTION_CANCEL))parent?.requestDisallowInterceptTouchEvent(false)
        return true
    }
    override fun performClick():Boolean{super.performClick();return true}
    override fun onDraw(c:Canvas){
        super.onDraw(c);if(data.isEmpty()||scale<=0)return
        c.save();c.translate(tx,ty);c.scale(scale,scale)
        visible.set(-tx/scale,-ty/scale,(width-tx)/scale,(height-ty)/scale)
        paint.style=Paint.Style.STROKE;paint.strokeWidth=2.3f;paint.color=Color.rgb(166,184,211)
        for(n in data){
            val p=index[n.item.parent]?:continue
            val a=p.rect;val b=n.rect
            if(maxOf(a.right,b.right)<visible.left||minOf(a.left,b.left)>visible.right||b.top<visible.top||a.bottom>visible.bottom)continue
            val mid=(a.bottom+b.top)/2f
            c.drawLine(a.centerX(),a.bottom,a.centerX(),mid,paint);c.drawLine(a.centerX(),mid,b.centerX(),mid,paint);c.drawLine(b.centerX(),mid,b.centerX(),b.top,paint)
        }
        paint.style=Paint.Style.FILL
        for(n in data){
            val r=n.rect;if(!RectF.intersects(r,visible))continue
            val root=n.item.kind=="goal";val done=n.item.done
            paint.color=if(root)accent else if(done)Color.rgb(231,245,237)else Color.WHITE
            c.drawRoundRect(r,13f,13f,paint)
            if(!root){paint.style=Paint.Style.STROKE;paint.strokeWidth=1.3f;paint.color=if(done)Color.rgb(128,191,155)else Color.rgb(199,212,230);c.drawRoundRect(r,13f,13f,paint);paint.style=Paint.Style.FILL}
            if(scale>=density*0.22f){
                paint.color=if(root)Color.WHITE else ink;paint.textSize=15f;paint.typeface=titleFace
                c.drawText(n.title,r.left+12f,r.top+32f,paint)
                paint.color=if(root)Color.rgb(220,231,255)else if(done)Color.rgb(35,115,76)else muted;paint.textSize=11f;paint.typeface=Typeface.DEFAULT
                c.drawText(n.subtitle,r.left+12f,r.top+54f,paint)
            }
        }
        c.restore()
    }
}
