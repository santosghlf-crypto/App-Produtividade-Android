package app.pessoal.produtividade

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Stable device identity, encrypted with the non-exportable Android Keystore key. */
internal object RemoteMcpIdentity{
    private const val ALIAS="produtividade_mcp_identity_v1"
    internal data class Identity(val room:String,val device:String)
    fun random(n:Int)=ByteArray(n).also{SecureRandom().nextBytes(it)}.joinToString(""){"%02x".format(it.toInt() and 255)}
    private fun key():SecretKey{
        val ks=KeyStore.getInstance("AndroidKeyStore").apply{load(null)}
        (ks.getKey(ALIAS,null) as? SecretKey)?.let{return it}
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore").apply{
            init(KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).setKeySize(256).build())
        }.generateKey()
    }
    @Synchronized fun load(context:Context):Identity{
        val prefs=context.getSharedPreferences("mcp_remote_identity",Context.MODE_PRIVATE)
        val cipher=Cipher.getInstance("AES/GCM/NoPadding")
        val saved=prefs.getString("identity",null)
        if(saved!=null){
            val bytes=Base64.decode(saved,Base64.NO_WRAP);require(bytes.size>12)
            cipher.init(Cipher.DECRYPT_MODE,key(),GCMParameterSpec(128,bytes.copyOfRange(0,12)))
            val value=String(cipher.doFinal(bytes.copyOfRange(12,bytes.size)),Charsets.UTF_8).split(".")
            require(value.size==2&&value[0].matches(Regex("[0-9a-f]{32}"))&&value[1].matches(Regex("[0-9a-f]{64}")))
            return Identity(value[0],value[1])
        }
        val identity=Identity(random(16),random(32))
        cipher.init(Cipher.ENCRYPT_MODE,key())
        require(cipher.iv.size==12)
        val bytes=cipher.iv+cipher.doFinal((identity.room+"."+identity.device).toByteArray(Charsets.UTF_8))
        check(prefs.edit().putString("identity",Base64.encodeToString(bytes,Base64.NO_WRAP)).commit())
        return identity
    }
}
