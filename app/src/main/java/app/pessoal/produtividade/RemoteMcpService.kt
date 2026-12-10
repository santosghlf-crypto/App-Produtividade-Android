package app.pessoal.produtividade

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** User-controlled persistent authorization; reconnecting foreground bridge. */
class RemoteMcpService:Service(){
    companion object{
        const val BASE="https://produtividade-mcp.santosghlf.workers.dev"
        const val ENDPOINT="$BASE/mcp"
        private const val CHANNEL="mcp_remote_session"
        private const val NOTIFICATION=4182
        const val STOP="app.pessoal.produtividade.STOP_MCP"
        const val WRITE="write"
        internal class Session(identity:RemoteMcpIdentity.Identity,write:Boolean){
            val room=identity.room;val device=identity.device
            @Volatile var pair=RemoteMcpIdentity.random(32)
            fun currentPairingCode(now:Long=SystemClock.elapsedRealtime()):String?{
                val candidate=confirmedPair?:return null
                if(!active.get()||paired||renewPair.get()||revoke.get()||now>=candidate.until)return null
                return candidate.value
            }
            data class ConfirmedPair(val value:String,val until:Long)
            @Volatile var confirmedPair:ConfirmedPair?=null
            val revoke=AtomicBoolean(false)
            val renewPair=AtomicBoolean(false)
            @Volatile var paired=false
            val active=AtomicBoolean(true)
            @Volatile var allowWrite=write
            @Volatile var status="Conectando..."
        }
        @Volatile internal var session:Session?=null;private set
    }
    private lateinit var store:Store
    private val main=Handler(Looper.getMainLooper())
    private var owned:Session?=null
    private var worker:Thread?=null
    private val prefs by lazy{getSharedPreferences("mcp_remote_control",MODE_PRIVATE)}
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){super.onCreate();store=Store(this)}
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==STOP){stopSession();return START_NOT_STICKY}
        if(owned!=null)return START_STICKY
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){stopSelf();return START_NOT_STICKY}
        if(intent==null&&!prefs.getBoolean("enabled",false)){stopSelf();return START_NOT_STICKY}
        val identity=try{RemoteMcpIdentity.load(this)}catch(_:Exception){prefs.edit().putBoolean("enabled",false).apply();stopSelf();return START_NOT_STICKY}
        val s=Session(identity,intent?.getBooleanExtra(WRITE,false)?:false)
        prefs.edit().putBoolean("enabled",true).apply()
        owned=s;session=s
        val nm=getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CHANNEL,"Agente MCP remoto",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,0,Intent(this,RemoteMcpService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Agente MCP remoto ativo").setContentText("Conexão autorizada • toque para abrir o app")
            .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null,"Desconectar",stop).build()).build()
        startForeground(NOTIFICATION,notification)
        val actions=McpActions(this,store){}
        worker=Thread({runSession(s,actions)},"remote-mcp").apply{isDaemon=true;start()}
        return START_STICKY
    }
    private fun stopSession(){prefs.edit().putBoolean("enabled",false).apply();owned?.active?.set(false);owned?.confirmedPair=null;stopSelf()}
    private fun request(s:Session,path:String,extra:JSONObject=JSONObject()):JSONObject{
        val payload=extra.put("room",s.room).put("device",s.device).toString().toByteArray(Charsets.UTF_8)
        val c=URL("$BASE/device/$path").openConnection() as HttpsURLConnection
        try{
            c.requestMethod="POST";c.connectTimeout=10000;c.readTimeout=23000;c.instanceFollowRedirects=false;c.doOutput=true
            c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(payload.size)
            c.outputStream.use{it.write(payload)}
            val status=c.responseCode
            if(status !in 200..299)throw HttpFailure(status)
            val bytes=c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(4096);while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=1048576);out.write(buf,0,n)};out.toByteArray()}
            return JSONObject(String(bytes,Charsets.UTF_8))
        }finally{c.disconnect()}
    }
    private class HttpFailure(val status:Int):Exception("HTTP $status")
    private fun runSession(s:Session,actions:McpActions){
        var delay=1000L
        try{
            while(s.active.get()){
                try{
                    if(s.revoke.get()){
                        request(s,"revoke")
                        s.paired=false;s.confirmedPair=null;s.revoke.set(false)
                        s.pair=RemoteMcpIdentity.random(32);s.status="Autorização revogada; novo pareamento disponível"
                    }
                    s.confirmedPair=null
                    val pair=s.pair
                    val startedAt=SystemClock.elapsedRealtime()
                    val started=request(s,"start",JSONObject().put("pair",pair))
                    s.paired=started.optBoolean("paired")
                    val supported=started.has("pair_accepted")
                    if(!s.paired&&started.optBoolean("pair_accepted"))s.confirmedPair=Session.ConfirmedPair("${s.room}.$pair",startedAt+600000L)
                    val retryAt=startedAt+15000L
                    delay=1000L
                    while(s.active.get()&&!s.revoke.get()){
                        if(s.renewPair.get()){
                            s.confirmedPair=null
                            s.renewPair.set(false)
                            if(!s.paired){s.pair=RemoteMcpIdentity.random(32);break}
                        }
                        if(!s.paired&&supported&&s.confirmedPair==null&&SystemClock.elapsedRealtime()>=retryAt)break
                        s.status=when{
                            s.paired->"Autorizado • conectado"
                            !supported->"O servidor ainda não confirma os códigos"
                            s.confirmedPair==null->"Aguardando o servidor confirmar o código"
                            s.currentPairingCode()==null->"Código expirado • gere outro"
                            else->"Conectado • autorize o plugin"
                        }
                        val response=request(s,"poll")
                        s.paired=response.optBoolean("paired",s.paired)
                        if(s.paired)s.confirmedPair=null
                        val command=response.optJSONObject("command")?:continue
                        if(!s.active.get()||s.revoke.get())break
                        val id=command.getString("id")
                        val task=FutureTask<JSONObject>{
                            if(!s.active.get()||s.revoke.get())JSONObject().put("error","Conexão desativada")
                            else try{actions.call(command.getString("tool"),command.optJSONObject("arguments")?:JSONObject(),s.allowWrite)}
                            catch(e:IllegalArgumentException){JSONObject().put("error",e.message?:"Argumentos inválidos")}
                            catch(_:Exception){JSONObject().put("error","Falha ao executar operação")}
                        }
                        main.post(task)
                        val value=try{task.get(10,TimeUnit.SECONDS)}catch(_:Exception){task.cancel(false);JSONObject().put("error","Operação interrompida; consulte o estado antes de repetir")}
                        if(!s.active.get()||s.revoke.get())break
                        try{request(s,"result",JSONObject().put("id",id).put("value",value))}
                        catch(e:HttpFailure){if(e.status!=409)throw e}
                    }
                }catch(_:Exception){
                    s.confirmedPair=null;s.status=if(s.revoke.get())"Revogação pendente • aguardando internet" else "Reconectando..."
                    if(s.active.get())try{Thread.sleep(delay)}catch(_:InterruptedException){}
                    delay=(delay*2).coerceAtMost(30000)
                }
            }
        }finally{
            s.active.set(false);s.confirmedPair=null
            runCatching{request(s,"stop")}
            main.post{if(owned===s)stopSelf()}
        }
    }
    override fun onDestroy(){
        owned?.active?.set(false);owned?.confirmedPair=null
        if(session===owned)session=null
        stopForeground(STOP_FOREGROUND_REMOVE)
        store.close()
        super.onDestroy()
    }
}
