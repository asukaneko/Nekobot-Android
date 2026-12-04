package app.lianxu.independent

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import java.io.OutputStream
import java.security.MessageDigest

internal object BackupJson {
    private val gson=GsonBuilder().disableHtmlEscaping().serializeNulls().create()

    /** Write without taking ownership of the ZIP stream. */
    fun write(value:JsonElement,output:OutputStream) {
        val writer=output.bufferedWriter(Charsets.UTF_8)
        gson.toJson(value,writer)
        writer.flush()
    }

    fun measure(value:JsonElement,valid:()->Unit={}):Pair<Long,String> {
        val digest=MessageDigest.getInstance("SHA-256")
        val size=updateDigest(value,digest,valid)
        return size to digest.digest().joinToString(""){"%02x".format(it)}
    }

    fun updateDigest(value:JsonElement,digest:MessageDigest,valid:()->Unit={}):Long {
        var size=0L
        val sink=object:OutputStream(){
            override fun write(b:Int){digest.update(b.toByte());size++}
            override fun write(b:ByteArray,off:Int,len:Int){valid();digest.update(b,off,len);size=Math.addExact(size,len.toLong())}
        }
        write(value,sink)
        return size
    }
}
