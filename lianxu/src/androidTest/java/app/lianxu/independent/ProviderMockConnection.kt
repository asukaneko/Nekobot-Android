package app.lianxu.independent

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.net.URL
import java.security.Principal
import java.security.cert.Certificate
import javax.net.ssl.HttpsURLConnection

/** In-memory HTTPS transport: runs the real encoder/parser without DNS, sockets, credentials or billable requests. */
internal open class ProviderMockConnection(url:URL,private val response:String,private val mime:String="application/json",private val code:Int=200):HttpsURLConnection(url){
 val sent=ByteArrayOutputStream()
 override fun connect(){};override fun disconnect(){};override fun usingProxy()=false
 override fun getCipherSuite()="synthetic"
 override fun getLocalCertificates():Array<Certificate>?=null
 override fun getServerCertificates():Array<Certificate> = emptyArray()
 override fun getPeerPrincipal():Principal?=null
 override fun getLocalPrincipal():Principal?=null
 override fun getOutputStream()=sent
 override fun getInputStream():java.io.InputStream=ByteArrayInputStream(response.toByteArray())
 override fun getResponseCode()=code
 override fun getHeaderField(name:String?)=if(name.equals("Content-Type",true))mime else null
}
