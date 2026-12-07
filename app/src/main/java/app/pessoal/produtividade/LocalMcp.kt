package app.pessoal.produtividade

import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit

/** Private, loopback-only bridge. No LAN listener, cloud or arbitrary command execution. */
internal class LocalMcp(private val execute:(String,JSONObject,Boolean)->JSONObject):AutoCloseable{
    companion object { const val PORT=18765;const val LIMIT=65536 }
    private val main=Handler(Looper.getMainLooper())
    private val secret=ByteArray(32).also{SecureRandom().nextBytes(it)}
    val token=secret.joinToString(""){"%02x".format(it.toInt() and 255)}
    private val server=ServerSocket(PORT,8,InetAddress.getByName("127.0.0.1"))
    @Volatile var active=true;private set
    @Volatile var allowWrite=false
    @Volatile private var connection:Socket?=null
    init{Thread({serve()},"produtividade-mcp").apply{isDaemon=true;start()}}
    private fun serve(){
        try{while(active){
            val socket=server.accept()
            connection=socket
            socket.use{client->
                try{
                    client.soTimeout=5000
                    val bytes=ByteArrayOutputStream()
                    val input=client.getInputStream()
                    while(bytes.size()<LIMIT){val c=input.read();if(c<0||c==10)break;bytes.write(c)}
                    require(bytes.size()<LIMIT){"Pedido muito grande"}
                    val request=JSONObject(bytes.toString("UTF-8"))
                    val supplied=request.optString("token").toByteArray(Charsets.UTF_8)
                    val expected=token.toByteArray(Charsets.UTF_8)
                    val result=if(!MessageDigest.isEqual(supplied,expected))JSONObject().put("error","Chave inválida")
                    else{
                        val tool=request.getString("tool");val args=request.optJSONObject("arguments")?:JSONObject()
                        val task=FutureTask<JSONObject>{
                            if(!active)JSONObject().put("error","Sessão encerrada")else try{execute(tool,args,allowWrite)}catch(e:IllegalArgumentException){JSONObject().put("error",e.message?:"Argumentos inválidos")}catch(_:Exception){JSONObject().put("error","Falha ao executar operação")}
                        }
                        main.post(task)
                        try{task.get(10,TimeUnit.SECONDS)}catch(_:Exception){task.cancel(false);JSONObject().put("error","Operação interrompida ou sem resposta; consulte o estado antes de repetir")}
                    }
                    client.getOutputStream().apply{write((result.toString()+"\n").toByteArray(Charsets.UTF_8));flush()}
                }catch(_:Exception){/* Invalid or abandoned connection: no secrets in logs. */}
            }
            connection=null
        }}catch(_:Exception){}finally{active=false;runCatching{server.close()}}
    }
    override fun close(){active=false;runCatching{server.close()};runCatching{connection?.close()}}
}
