package app.pessoal.produtividade

import android.Manifest
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import java.security.SecureRandom
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/** Foreground, explicitly enabled, one-hour bridge. Database remains on the device. */
class RemoteMcpService:Service(){
    companion object{
        const val BASE="https://produtividade-mcp.santosghlf.workers.dev"
        const val ENDPOINT="$BASE/mcp"
        private const val CHANNEL="mcp_remote_session"
        private const val NOTIFICATION=4182
        const val STOP="app.pessoal.produtividade.STOP_MCP"
        const val WRITE="write"
        private fun secret(n:Int)=ByteArray(n).also{SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it.toInt() and 255)}
        internal class Session(write:Boolean){
            val room=secret(16);val device=secret(32);val pair=secret(32)
            val pairingCode="$room.$pair"
            val expires=SystemClock.elapsedRealtime()+3600000L
            val active=AtomicBoolean(true)
            @Volatile var allowWrite=write
            @Volatile var status="Conectando..."
            @Volatile var ready=false
        }
        @Volatile internal var session:Session?=null;private set
    }
    private lateinit var store:Store
    private val main=Handler(Looper.getMainLooper())
    private var owned:Session?=null
    private var worker:Thread?=null
    private val timeout=Runnable{stopSession()}
    override fun onBind(intent:Intent?)=null
    override fun onCreate(){super.onCreate();store=Store(this)}
    override fun onStartCommand(intent:Intent?,flags:Int,startId:Int):Int{
        if(intent?.action==STOP){stopSession();return START_NOT_STICKY}
        if(owned!=null)return START_NOT_STICKY
        if(Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){stopSelf();return START_NOT_STICKY}
        val s=Session(intent?.getBooleanExtra(WRITE,false)?:false)
        owned=s;session=s
        val nm=getSystemService(NotificationManager::class.java)
        nm?.createNotificationChannel(NotificationChannel(CHANNEL,"Agente MCP remoto",NotificationManager.IMPORTANCE_LOW))
        val stop=PendingIntent.getService(this,0,Intent(this,RemoteMcpService::class.java).setAction(STOP),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val open=PendingIntent.getActivity(this,0,Intent(this,MainActivity::class.java),PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val notification=Notification.Builder(this,CHANNEL).setSmallIcon(android.R.drawable.ic_lock_lock)
            .setContentTitle("Agente MCP remoto ativo").setContentText("Sessão temporária • toque para abrir o app")
            .setContentIntent(open).setOngoing(true).addAction(Notification.Action.Builder(null,"Desconectar",stop).build()).build()
        startForeground(NOTIFICATION,notification)
        main.postDelayed(timeout,3600000L)
        val actions=McpActions(this,store){}
        worker=Thread({runSession(s,actions)},"remote-mcp").apply{isDaemon=true;start()}
        return START_NOT_STICKY
    }
    private fun stopSession(){owned?.active?.set(false);owned?.ready=false;stopSelf()}
    private fun request(s:Session,path:String,extra:JSONObject=JSONObject()):JSONObject{
        val payload=extra.put("room",s.room).put("device",s.device).toString().toByteArray(Charsets.UTF_8)
        val c=URL("$BASE/device/$path").openConnection() as HttpsURLConnection
        try{
            c.requestMethod="POST";c.connectTimeout=10000;c.readTimeout=23000;c.instanceFollowRedirects=false;c.doOutput=true
            c.setRequestProperty("Content-Type","application/json");c.setFixedLengthStreamingMode(payload.size)
            c.outputStream.use{it.write(payload)}
            val status=c.responseCode
            if(status !in 200..299)throw IllegalStateException("HTTP $status")
            val bytes=c.inputStream.use{input->val out=java.io.ByteArrayOutputStream();val buf=ByteArray(4096);while(true){val n=input.read(buf);if(n<0)break;require(out.size()+n<=1048576);out.write(buf,0,n)};out.toByteArray()}
            return JSONObject(String(bytes,Charsets.UTF_8))
        }finally{c.disconnect()}
    }
    private fun runSession(s:Session,actions:McpActions){
        try{
            request(s,"start",JSONObject().put("pair",s.pair))
            if(!s.active.get())return
            s.status="Conectado • aguardando agente";s.ready=true
            while(s.active.get()&&SystemClock.elapsedRealtime()<s.expires){
                val response=request(s,"poll")
                val command=response.optJSONObject("command")?:continue
                if(!s.active.get())break
                val id=command.getString("id")
                val task=FutureTask<JSONObject>{
                    if(!s.active.get()||SystemClock.elapsedRealtime()>=s.expires)JSONObject().put("error","Sessão encerrada")
                    else try{actions.call(command.getString("tool"),command.optJSONObject("arguments")?:JSONObject(),s.allowWrite)}
                    catch(e:IllegalArgumentException){JSONObject().put("error",e.message?:"Argumentos inválidos")}
                    catch(_:Exception){JSONObject().put("error","Falha ao executar operação")}
                }
                main.post(task)
                val result=try{task.get(10,TimeUnit.SECONDS)}catch(_:Exception){task.cancel(false);JSONObject().put("error","Operação interrompida; consulte o estado antes de repetir")}
                if(!s.active.get())break
                request(s,"result",JSONObject().put("id",id).put("value",result))
            }
        }catch(_:Exception){s.status="Conexão encerrada por falha de rede ou sessão expirada"}
        finally{
            s.active.set(false);s.ready=false
            runCatching{request(s,"stop")}
            main.post{if(owned===s)stopSelf()}
        }
    }
    override fun onDestroy(){
        owned?.active?.set(false);owned?.ready=false
        if(session===owned)session=null
        main.removeCallbacks(timeout)
        stopForeground(STOP_FOREGROUND_REMOVE)
        store.close()
        super.onDestroy()
    }
}
