package app.pessoal.produtividade

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

internal class Store(context:Context): SQLiteOpenHelper(context.applicationContext,"produtividade.db",null,2) {
    override fun onCreate(db:SQLiteDatabase) {
        db.execSQL("CREATE TABLE items(id TEXT PRIMARY KEY,parent TEXT NOT NULL,title TEXT NOT NULL,kind TEXT NOT NULL,done INTEGER NOT NULL,due TEXT NOT NULL,notes TEXT NOT NULL,time INTEGER NOT NULL,recurrence TEXT NOT NULL,alarm INTEGER NOT NULL,snooze INTEGER NOT NULL,lastFire INTEGER NOT NULL,repeatAnchor INTEGER NOT NULL DEFAULT 0)")
        db.execSQL("CREATE INDEX item_parent ON items(parent)")
        db.execSQL("CREATE INDEX item_kind_time ON items(kind,time)")
        val root=Item(id="raiz",title="Minhas metas",kind="goal",notes="Organize seus objetivos pessoais.")
        insert(db,root)
    }
    override fun onUpgrade(db:SQLiteDatabase,oldVersion:Int,newVersion:Int) { if(oldVersion<2){db.execSQL("ALTER TABLE items ADD COLUMN repeatAnchor INTEGER NOT NULL DEFAULT 0");db.execSQL("UPDATE items SET repeatAnchor=time WHERE recurrence<>\'none\' AND time>0")} }
    private fun insert(db:SQLiteDatabase,x:Item) {
        val v=ContentValues().apply { put("id",x.id);put("parent",x.parent);put("title",x.title);put("kind",x.kind);put("done",if(x.done)1 else 0);put("due",x.due);put("notes",x.notes);put("time",x.time);put("recurrence",x.repeat);put("alarm",if(x.alarm)1 else 0);put("snooze",x.snooze);put("lastFire",x.lastFire);put("repeatAnchor",x.repeatAnchor) }
        if(db.update("items",v,"id=?",arrayOf(x.id))==0)db.insertOrThrow("items",null,v)
    }
    fun save(x:Item)=insert(writableDatabase,x)
    private fun query(where:String?=null,args:Array<String>?=null):List<Item> = readableDatabase.query("items",null,where,args,null,null,"rowid ASC").use { c -> buildList { while(c.moveToNext()) add(Item(c.getString(0),c.getString(1),c.getString(2),c.getString(3),c.getInt(4)!=0,c.getString(5),c.getString(6),c.getLong(7),c.getString(8),c.getInt(9)!=0,c.getLong(10),c.getLong(11),c.getLong(12))) } }
    fun all()=query()
    fun get(id:String)=query("id=?",arrayOf(id)).firstOrNull()
    fun timed()=query("(time>0 OR snooze>0) AND done=0")
    fun delete(ids:Set<String>) { writableDatabase.apply { beginTransaction();try { ids.forEach{delete("items","id=?",arrayOf(it))};setTransactionSuccessful() } finally{endTransaction()} } }
    fun replaceChecklist(list:Item,items:List<Item>){writableDatabase.apply{beginTransaction();try{insert(this,list);delete("items","parent=? AND kind=?",arrayOf(list.id,"check"));items.forEach{insert(this,it)};setTransactionSuccessful()}finally{endTransaction()}}}
    fun export():String=JSONArray().apply{all().forEach{x->put(JSONObject().apply{put("id",x.id);put("parent",x.parent);put("title",x.title);put("kind",x.kind);put("done",x.done);put("due",x.due);put("notes",x.notes);put("time",x.time);put("repeat",x.repeat);put("alarm",x.alarm);put("snooze",x.snooze);put("lastFire",x.lastFire);put("repeatAnchor",x.repeatAnchor)})}}.toString(2)
    fun restore(raw:String) {
        val a=JSONArray(raw); require(a.length() in 1..10000)
        val rows=(0 until a.length()).map{i->a.getJSONObject(i).let{j->Item(j.getString("id"),j.getString("parent"),j.getString("title"),j.getString("kind"),j.getBoolean("done"),j.getString("due"),j.getString("notes"),j.getLong("time"),j.getString("repeat"),j.getBoolean("alarm"),j.optLong("snooze",0),j.optLong("lastFire",0),j.optLong("repeatAnchor",if(j.getString("repeat")=="none")0L else j.getLong("time")))}}
        val index=rows.associateBy{it.id};require(index.size==rows.size && rows.any{it.kind=="goal"} && validTreeLinks(rows))
        rows.forEach{x->require(x.id.isNotBlank() && x.title.isNotBlank() && x.title.length<=180 && x.notes.length<=3000 && x.time>=0 && x.snooze>=0 && x.lastFire>=0 && x.repeatAnchor>=0 && x.repeat in setOf("none","daily","weekly","monthly")); val p=index[x.parent];require(when(x.kind){"goal","list","reminder","focus"->x.parent.isEmpty();"area","project","task"->p?.kind in setOf("goal","area","project");"check"->p?.kind=="list";else->false}) }
        writableDatabase.apply{beginTransaction();try{delete("items",null,null);rows.forEach{insert(this,it)};setTransactionSuccessful()}finally{endTransaction()}}
    }
}
