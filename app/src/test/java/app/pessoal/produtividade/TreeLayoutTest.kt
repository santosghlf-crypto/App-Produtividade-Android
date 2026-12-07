package app.pessoal.produtividade
import org.junit.Test
import org.junit.Assert.*
import java.time.*
class TreeLayoutTest {
    private fun item(id:String,parent:String="",kind:String="project")=Item(id=id,parent=parent,title=id,kind=kind)
    @Test fun singleRoot(){val p=layoutTree(listOf(item("r",kind="goal")),"r");assertEquals(1,p.size);assertEquals(0,p[0].depth);assertEquals(0f,p[0].x,0.001f)}
    @Test fun branchesAndDepth(){val rows=listOf(item("r",kind="goal"),item("a","r"),item("b","r"),item("c","a","task"),item("d","a","task"),item("e","b","task"));val m=layoutTree(rows,"r").associateBy{it.item.id};assertEquals(6,m.size);assertEquals(2,m.getValue("e").depth);assertTrue(m.getValue("c").x<m.getValue("d").x);assertTrue(m.getValue("d").x<m.getValue("e").x);assertEquals(0.5f,m.getValue("a").x,0.001f)}
    @Test fun isolatesTrees(){val rows=listOf(item("r"),item("a","r"),item("z"),item("b","z"));assertEquals(setOf("r","a"),layoutTree(rows,"r").map{it.item.id}.toSet())}
    @Test fun missingRoot(){assertTrue(layoutTree(emptyList(),"r").isEmpty())}
    @Test fun deepTreeDoesNotOverflow(){val rows=(0..4999).map{item("$it",if(it==0)"" else "${it-1}")};val p=layoutTree(rows,"0");assertEquals(5000,p.size);assertEquals(4999,p.last().depth)}
    @Test fun wideTree(){val rows=listOf(item("r"))+(1..1000).map{item("$it","r","task")};val p=layoutTree(rows,"r");assertEquals(1001,p.size);assertEquals(1000,p.drop(1).map{it.x}.toSet().size)}
    @Test fun cycleIsFinite(){val rows=listOf(item("r","b"),item("b","r"));assertEquals(2,layoutTree(rows,"r").size)}
    @Test fun recurringAndSubtree(){val z=ZoneId.of("America/Sao_Paulo");val t=LocalDateTime.of(2026,11,27,8,0).atZone(z).toInstant().toEpochMilli();assertEquals(t+86400000,nextOccurrence(t,"daily",t+1000,z));assertEquals(setOf("r","a"),subtree(listOf(item("r"),item("a","r")),"r"))}

    @Test fun monthlyKeepsOriginalDay(){val zone=ZoneId.of("America/Sao_Paulo");fun t(s:String)=LocalDateTime.parse(s).atZone(zone).toInstant().toEpochMilli()
        val a=item("r").copy(time=t("2027-02-28T08:00"),repeat="monthly",repeatAnchor=t("2027-01-31T08:00"))
        assertEquals(t("2027-03-31T08:00"),nextReminder(a,t("2027-02-28T08:01"),zone))
        assertEquals(t("2027-04-30T08:00"),nextReminder(a,t("2027-04-01T08:00"),zone))
    }
    @Test fun validatesDeepTreeAndRejectsCycle(){val rows=(0..9999).map{item("$it",if(it==0)"" else "${it-1}")};assertTrue(validTreeLinks(rows));assertFalse(validTreeLinks(listOf(item("a","b"),item("b","a"))));assertFalse(validTreeLinks(listOf(item("a","missing"))))}

    @Test fun movesWholeBranchWithoutAffectingSibling(){
        val rows=listOf(item("r"),item("a","r").copy(mapX=25f,mapY=-30f),item("b","r"),item("leaf","a").copy(mapX=3f,mapY=5f))
        val offsets=mapOffsets(layoutTree(rows,"r"))
        assertEquals(MapOffset(25f,-30f),offsets["a"]);assertEquals(MapOffset(28f,-25f),offsets["leaf"]);assertEquals(MapOffset(),offsets["b"])
    }
    @Test fun movedRootAffectsAll(){val rows=listOf(item("r").copy(mapX=-100f,mapY=20f),item("a","r"),item("b","a"));assertTrue(mapOffsets(layoutTree(rows,"r")).values.all{it==MapOffset(-100f,20f)})}
    @Test fun resetOffsets(){val rows=listOf(item("r"),item("a","r").copy(mapX=60f,mapY=80f));assertTrue(mapOffsets(layoutTree(rows.map{it.copy(mapX=0f,mapY=0f)},"r")).values.all{it==MapOffset()})}
    @Test fun rejectInvalidOffset(){assertFalse(validMapOffset(Float.NaN,0f));assertFalse(validMapOffset(Float.POSITIVE_INFINITY,0f));assertFalse(validMapOffset(0f,MAP_OFFSET_LIMIT+1));assertTrue(validMapOffset(-10f,25f))}

    @Test fun dragRespectsZoom(){assertEquals(MapOffset(20f,-10f),boundedMapDelta(0f,0f,40f,-20f,2f));assertEquals(MapOffset(80f,-40f),boundedMapDelta(0f,0f,40f,-20f,0.5f))}
    @Test fun dragClampsAndRejectsInvalidScale(){assertEquals(MapOffset(5f,0f),boundedMapDelta(MAP_OFFSET_LIMIT-5f,0f,100f,0f,1f));assertEquals(MapOffset(),boundedMapDelta(0f,0f,50f,10f,0f))}

    @Test fun nestedBranchesRemainIndependent(){
        val rows=listOf(item("r",kind="goal"),item("a","r"),item("b","a"),item("c","b"),item("d","c","task"),item("s","r","task"))
        val all=layoutTree(rows,"r");assertEquals(4,all.first{it.item.id=="d"}.depth)
        val folded=visibleTreePositions(all,setOf("a"))
        assertEquals(listOf("r","a","s"),folded.map{it.item.id});assertEquals(all.first{it.item.id=="s"},folded.last())
        assertEquals(all,visibleTreePositions(all,emptySet()))
    }
    @Test fun nestedCollapseAndExpand(){
        val all=layoutTree(listOf(item("r"),item("a","r"),item("b","a"),item("c","b")),"r")
        assertEquals(listOf("r","a"),visibleTreePositions(all,setOf("a","b")).map{it.item.id})
        assertEquals(listOf("r","a","b"),visibleTreePositions(all,setOf("b")).map{it.item.id})
    }
    @Test fun hiddenDescendantsInheritMovedBranch(){
        val rows=listOf(item("r"),item("a","r").copy(mapX=30f,mapY=10f),item("b","a"),item("c","b"))
        val all=layoutTree(rows,"r");val folded=visibleTreePositions(all,setOf("a"))
        assertEquals(MapOffset(30f,10f),mapOffsets(folded)["a"]);assertEquals(MapOffset(30f,10f),mapOffsets(all)["c"])
    }

    @Test fun mcpReparentRejectsCyclesAndOtherTrees(){
        val rows=listOf(item("r",kind="goal"),item("a","r"),item("b","a"),item("c","r"),item("t","c","task"),item("z",kind="goal"))
        assertTrue(canMoveTreeItem(rows,"b","c"));assertFalse(canMoveTreeItem(rows,"a","b"));assertFalse(canMoveTreeItem(rows,"a","z"));assertFalse(canMoveTreeItem(rows,"a","t"));assertFalse(canMoveTreeItem(rows,"r","c"));assertFalse(canMoveTreeItem(rows,"b","missing"))
    }
}
