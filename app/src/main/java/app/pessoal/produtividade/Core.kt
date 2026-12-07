package app.pessoal.produtividade

import java.util.UUID
import java.time.*
import java.time.temporal.ChronoUnit

internal data class Item(val id:String=UUID.randomUUID().toString(), val parent:String="", val title:String, val kind:String, val done:Boolean=false, val due:String="", val notes:String="", val time:Long=0, val repeat:String="none", val alarm:Boolean=false, val snooze:Long=0, val lastFire:Long=0, val repeatAnchor:Long=0, val mapX:Float=0f, val mapY:Float=0f)
internal fun subtree(rows:List<Item>,id:String):Set<String>{ val children=rows.groupBy{it.parent};val seen=linkedSetOf<String>();val queue=ArrayDeque<String>();queue.add(id);while(queue.isNotEmpty()){val n=queue.removeFirst();if(seen.add(n))children[n].orEmpty().forEach{queue.add(it.id)}};return seen }

internal fun nextOccurrence(time:Long, repeat:String, now:Long, zone:ZoneId=ZoneId.systemDefault()):Long {
    if(repeat=="none")return 0
    val base=Instant.ofEpochMilli(time).atZone(zone);val today=Instant.ofEpochMilli(now).atZone(zone)
    if(base.isAfter(today))return time
    val gap=ChronoUnit.DAYS.between(base.toLocalDate(),today.toLocalDate())
    var count=when(repeat){"daily"->maxOf(1L,gap);"weekly"->maxOf(1L,gap/7);"monthly"->maxOf(1L,ChronoUnit.MONTHS.between(YearMonth.from(base),YearMonth.from(today)));else->return 0}
    fun candidate(n:Long)=when(repeat){"daily"->base.plusDays(n);"weekly"->base.plusWeeks(n);else->base.plusMonths(n)}
    while(!candidate(count).isAfter(today))count++
    return candidate(count).toInstant().toEpochMilli()
}

/** Logical positions: horizontal leaf order, vertical depth. No recursion. */
internal data class TreePosition(val item:Item,val x:Float,val depth:Int)
internal fun layoutTree(rows:List<Item>,root:String):List<TreePosition>{
    val byId=rows.associateBy{it.id}
    val children=rows.groupBy{it.parent}
    val top=byId[root]?:return emptyList()
    val visited=HashSet<String>()
    val ordered=ArrayList<Pair<Item,Int>>()
    val stack=ArrayDeque<Pair<Item,Int>>()
    stack.add(top to 0)
    while(stack.isNotEmpty()){
        val (node,depth)=stack.removeLast()
        if(!visited.add(node.id))continue
        ordered.add(node to depth)
        children[node.id].orEmpty().asReversed().forEach{if(it.id !in visited)stack.add(it to depth+1)}
    }
    val placed=HashMap<String,Float>()
    // Leaves must be assigned in left-to-right DFS order, not reversed postorder.
    var leaf=0f
    ordered.forEach{(node,_)->if(children[node.id].orEmpty().none{it.id in visited}){placed[node.id]=leaf;leaf+=1f}}
    ordered.asReversed().forEach{(node,_)->
        if(node.id !in placed){
            val xs=children[node.id].orEmpty().mapNotNull{placed[it.id]}
            placed[node.id]=if(xs.isEmpty()){val x=leaf;leaf+=1f;x}else (xs.first()+xs.last())/2f
        }
    }
    return ordered.map{(node,depth)->TreePosition(node,placed.getValue(node.id),depth)}
}

/** Keep the first scheduled day as the reference, avoiding 31 -> 28 -> 28 drift. */
internal fun nextReminder(item:Item,now:Long,zone:ZoneId=ZoneId.systemDefault()):Long =
    nextOccurrence(if(item.repeatAnchor>0)item.repeatAnchor else item.time,item.repeat,now,zone)

/** Validate parent links in linear time, including deep imported trees. */
internal fun validTreeLinks(rows:List<Item>):Boolean{
    val index=rows.associateBy{it.id}
    if(index.size!=rows.size)return false
    val complete=HashSet<String>()
    for(row in rows){
        var next:Item?=row
        val chain=LinkedHashSet<String>()
        while(next!=null&&next.id !in complete){
            if(!chain.add(next.id))return false
            if(next.parent.isEmpty())break
            next=index[next.parent]?:return false
        }
        complete.addAll(chain)
    }
    return true
}

/** Each node stores a relative offset; descendants inherit their ancestors' offsets. */
internal const val MAP_OFFSET_LIMIT=1_000_000f
internal data class MapOffset(val x:Float=0f,val y:Float=0f)
internal fun mapOffsets(nodes:List<TreePosition>):Map<String,MapOffset>{
    val result=HashMap<String,MapOffset>(nodes.size)
    for(position in nodes){
        val item=position.item
        val parent=result[item.parent]?:MapOffset()
        result[item.id]=MapOffset(parent.x+item.mapX,parent.y+item.mapY)
    }
    return result
}
internal fun validMapOffset(x:Float,y:Float)=x.isFinite()&&y.isFinite()&&kotlin.math.abs(x)<=MAP_OFFSET_LIMIT&&kotlin.math.abs(y)<=MAP_OFFSET_LIMIT

/** Convert touch displacement in screen pixels to map units, preserving limits. */
internal fun boundedMapDelta(x:Float,y:Float,dx:Float,dy:Float,scale:Float):MapOffset{
    if(!scale.isFinite()||scale<=0f||!dx.isFinite()||!dy.isFinite()||!validMapOffset(x,y))return MapOffset()
    return MapOffset((dx/scale).coerceIn(-MAP_OFFSET_LIMIT-x,MAP_OFFSET_LIMIT-x),(dy/scale).coerceIn(-MAP_OFFSET_LIMIT-y,MAP_OFFSET_LIMIT-y))
}

/** Preserve the original layout and hide only descendants of collapsed nodes. */
internal fun visibleTreePositions(nodes:List<TreePosition>,collapsed:Set<String>):List<TreePosition>{
    if(collapsed.isEmpty())return nodes
    val hidden=HashSet<String>()
    val visible=ArrayList<TreePosition>(nodes.size)
    for(n in nodes){
        if(n.item.parent in hidden||n.item.parent in collapsed)hidden.add(n.item.id)
        else visible.add(n)
    }
    return visible
}

/** Reparent only tree items, within the same tree, without cycles. */
internal fun canMoveTreeItem(rows:List<Item>,id:String,parent:String):Boolean{
    val index=rows.associateBy{it.id};val x=index[id]?:return false;val p=index[parent]?:return false
    if(x.kind !in setOf("area","project","task")||p.kind !in setOf("goal","area","project")||parent in subtree(rows,id))return false
    fun rootOf(start:Item):String?{var n=start;val seen=HashSet<String>();while(seen.add(n.id)){if(n.parent.isEmpty())return if(n.kind=="goal")n.id else null;n=index[n.parent]?:return null};return null}
    val root=rootOf(x)?:return false
    return rootOf(p)==root
}
