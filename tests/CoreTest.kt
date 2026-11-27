package app.pessoal.produtividade
import java.time.*
fun main(){
    val z=ZoneId.of("America/Sao_Paulo")
    fun t(s:String)=LocalDateTime.parse(s).atZone(z).toInstant().toEpochMilli()
    check(nextOccurrence(t("2026-11-27T08:00"),"none",t("2026-11-27T09:00"),z)==0L)
    check(nextOccurrence(t("2026-11-27T08:00"),"daily",t("2026-11-27T09:00"),z)==t("2026-11-28T08:00"))
    check(nextOccurrence(t("2026-11-27T08:00"),"weekly",t("2026-12-12T10:00"),z)==t("2026-12-18T08:00"))
    check(nextOccurrence(t("2026-01-31T08:00"),"monthly",t("2026-02-01T10:00"),z)==t("2026-02-28T08:00"))
    check(nextOccurrence(t("2026-01-31T08:00"),"monthly",t("2026-03-01T10:00"),z)==t("2026-03-31T08:00"))
    check(nextOccurrence(t("2026-11-27T08:00"),"daily",t("2026-11-26T09:00"),z)==t("2026-11-27T08:00"))
    val rows=listOf(Item(id="r",title="Meta",kind="goal"),Item(id="a",parent="r",title="Área",kind="area"),Item(id="t",parent="a",title="Tarefa",kind="task"),Item(id="other",title="Outra",kind="goal"))
    check(subtree(rows,"r")==setOf("r","a","t"));check(subtree(rows,"a")==setOf("a","t"));check(subtree(rows,"other")==setOf("other"))
    val cycle=listOf(Item(id="1",parent="2",title="A",kind="area"),Item(id="2",parent="1",title="B",kind="area"));check(subtree(cycle,"1")==setOf("1","2"))
    println("10 verificações de lógica aprovadas")
}
