package app.pessoal.produtividade

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal class McpActions(private val context:Context,private val store:Store,private val changed:()->Unit){
    private fun encode(x:Item)=JSONObject().put("id",x.id).put("parent_id",x.parent).put("title",x.title).put("kind",x.kind).put("done",x.done).put("due",x.due).put("notes",x.notes).put("reminder_at",if(x.time>0)Instant.ofEpochMilli(x.time).toString()else JSONObject.NULL).put("repeat",x.repeat).put("alarm",x.alarm)
    private fun text(a:JSONObject,k:String,limit:Int,required:Boolean=false):String{
        val v=if(a.has(k)){require(a.opt(k) is String){"$k deve ser texto"};a.getString(k).trim()}else ""
        require(v.length<=limit&&(!required||v.isNotBlank())){"$k inválido"};return v
    }
    private fun item(a:JSONObject)=store.get(text(a,"id",180,true))?:throw IllegalArgumentException("Item não encontrado")
    private fun due(a:JSONObject,k:String="due"):String{val v=text(a,k,10);if(v.isNotEmpty())require(runCatching{LocalDate.parse(v)}.isSuccess){"Data inválida. Use AAAA-MM-DD"};return v}
    private fun time(a:JSONObject):Long{
        val value=text(a,"reminder_at",50)
        if(value.isEmpty())return 0
        val t=runCatching{Instant.parse(value).toEpochMilli()}.getOrElse{throw IllegalArgumentException("Use data e hora ISO 8601 com fuso, por exemplo 2026-12-08T14:00:00-03:00")}
        require(t>System.currentTimeMillis()){"Escolha um horário futuro"};return t
    }
    private fun flag(a:JSONObject,k:String,default:Boolean=false):Boolean{if(!a.has(k))return default;require(a.opt(k) is Boolean){"$k deve ser verdadeiro ou falso"};return a.getBoolean(k)}
    private fun result(x:Item,alarms:Boolean=false):JSONObject{
        store.save(x)
        if(alarms){Alerts.cancel(context,x.id);Alerts.schedule(context,x)}
        changed()
        return JSONObject().put("item",encode(x)).put("exact_alarms_allowed",Alerts.exact(context))
    }
    fun call(tool:String,a:JSONObject,write:Boolean):JSONObject{
        if(tool=="status")return JSONObject().put("mode",if(write)"read_write"else "read_only").put("timezone",ZoneId.systemDefault().id).put("now",Instant.now().toString()).put("exact_alarms_allowed",Alerts.exact(context))
        if(tool=="list_items"){
            val kind=text(a,"kind",20);val parent=text(a,"parent_id",180);val search=text(a,"query",120)
            val rows=store.all().filter{(kind.isEmpty()||it.kind==kind)&&(!a.has("parent_id")||it.parent==parent)&&(search.isEmpty()||it.title.contains(search,true))&&(it.kind!="focus")}
            val offset=a.optInt("offset",0).coerceIn(0,rows.size);val limit=a.optInt("limit",50).coerceIn(1,100)
            return JSONObject().put("items",JSONArray(rows.drop(offset).take(limit).map{encode(it)})).put("total",rows.size).put("next_offset",if(offset+limit<rows.size)offset+limit else JSONObject.NULL)
        }
        if(tool=="get_item")return JSONObject().put("item",encode(item(a)))
        require(write){"Edição bloqueada. Autorize no celular."}
        when(tool){
            "create_item"->{
                val kind=text(a,"kind",20,true);val parent=text(a,"parent_id",180);val p=store.get(parent)
                require(when(kind){"goal","list","reminder"->parent.isEmpty();"area","project","task"->p?.kind in setOf("goal","area","project");"check"->p?.kind=="list";else->false}){"Tipo ou ramo pai inválido"}
                val title=text(a,"title",120,true);val notes=text(a,"notes",1500);val at=time(a)
                require(at==0L||kind in setOf("task","reminder")){"Apenas tarefas e lembretes têm alarmes"}
                require(kind!="reminder"||at>0L){"Informe o horário do lembrete"}
                val repeat=text(a,"repeat",20).ifBlank{"none"}
                require(repeat in setOf("none","daily","weekly","monthly")&&(repeat=="none"||kind=="reminder")){"Repetição inválida"}
                val date=if(kind=="reminder")Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toString()else due(a)
                return result(Item(parent=parent,title=title,kind=kind,notes=notes,due=date,time=at,repeat=repeat,alarm=flag(a,"alarm"),repeatAnchor=if(repeat=="none")0 else at),at>0)
            }
            "edit_item"->{
                val x=item(a);require(x.kind!="focus"){"Sessão de foco não editável"}
                val title=if(a.has("title"))text(a,"title",120,true)else x.title
                val notes=if(a.has("notes"))text(a,"notes",1500)else x.notes
                val changeTime=a.has("reminder_at");val at=if(changeTime)time(a)else x.time
                require(!changeTime||x.kind in setOf("task","reminder")){"Tipo sem horário"}
                require(!changeTime||x.kind!="reminder"||at>0L){"Lembrete precisa de horário"}
                val repeat=if(a.has("repeat"))text(a,"repeat",20,true)else x.repeat
                require(repeat in setOf("none","daily","weekly","monthly")&&(repeat=="none"||x.kind=="reminder")){"Repetição inválida"}
                val date=if(x.kind=="reminder"&&at>0)Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault()).toLocalDate().toString()else if(a.has("due"))due(a)else x.due
                val reschedule=changeTime||a.has("alarm")||a.has("repeat")
                require(!reschedule||x.kind in setOf("task","reminder")){"Tipo sem alarme"}
                return result(x.copy(title=title,notes=notes,due=date,time=at,repeat=repeat,alarm=flag(a,"alarm",x.alarm),repeatAnchor=if(repeat=="none")0 else if(changeTime||repeat!=x.repeat)at else x.repeatAnchor,snooze=if(reschedule)0 else x.snooze,lastFire=if(reschedule)0 else x.lastFire),reschedule)
            }
            "set_done"->{
                val x=item(a);require(x.kind in setOf("task","check","reminder")){"Tipo não concluível"};require(a.has("done")){"Informe done"}
                val done=flag(a,"done");return result(x.copy(done=done,snooze=if(done)0 else x.snooze,lastFire=0,time=if(!done&&x.time<=System.currentTimeMillis())0 else x.time),x.kind!="check")
            }
            "move_item"->{
                val x=item(a);val parent=text(a,"parent_id",180,true)
                require(canMoveTreeItem(store.all(),x.id,parent)){"Ramo inválido ou criaria um ciclo"}
                return result(x.copy(parent=parent,mapX=0f,mapY=0f))
            }
            else->throw IllegalArgumentException("Ferramenta desconhecida")
        }
    }
}
