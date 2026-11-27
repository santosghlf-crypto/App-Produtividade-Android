package app.pessoal.produtividade

import java.util.UUID
import java.time.*
import java.time.temporal.ChronoUnit

internal data class Item(val id:String=UUID.randomUUID().toString(), val parent:String="", val title:String, val kind:String, val done:Boolean=false, val due:String="", val notes:String="", val time:Long=0, val repeat:String="none", val alarm:Boolean=false, val snooze:Long=0, val lastFire:Long=0)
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
