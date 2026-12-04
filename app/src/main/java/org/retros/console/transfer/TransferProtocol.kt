package org.retros.console.transfer

import java.io.InputStream
import java.security.MessageDigest
import java.util.Base64

/** One request per TLS connection. Deliberately no proxying, chunked input or redirects. */
object TransferProtocol {
    val extensions: Set<String> = requireNotNull(javaClass.getResourceAsStream("/transfer-extensions.txt"))
        .bufferedReader(Charsets.UTF_8).use { it.readLines().filter(String::isNotBlank).toSet() }
    fun allowed(parts: List<String>): Boolean {
        if(org.retros.console.library.WiiUTitle.transferFile(parts))return true
        val index=parts.dropLast(1).indexOfFirst {it.lowercase() in org.retros.console.library.GameMedia.folders}
        return if(index>=0) org.retros.console.library.GameMedia.candidate("",parts[index],parts.drop(index+1).joinToString("/"),"")!=null
        else parts.last().substringAfterLast('.',"").lowercase() in extensions
    }
    fun useSystemAlias(name: String) = org.retros.console.library.RomFolderCatalog.names.none { org.retros.console.library.RomFolderCatalog.sameName(it,name) }
    const val VERSION=1
    const val DISCOVERY_PORT=43821
    const val TLS_PORT=43822
    const val MAX_FILE_BYTES=64L*1024*1024*1024
    data class Request(val method: String,val path: String,val headers: Map<String,String>,val length: Long)
    fun request(input: InputStream): Request {
        var used=0
        fun line(): String {
            val bytes=ArrayList<Byte>()
            while(true) {
                val value=input.read();require(value>=0) {"Incomplete request"}
                require(++used<=16384) {"Headers too large"}
                if(value==10) break
                require(value==13 || value in 32..126) {"Invalid header"}
                bytes.add(value.toByte())
            }
            require(bytes.lastOrNull()==13.toByte()) {"Expected CRLF"}
            require(bytes.dropLast(1).none {it==13.toByte()}) {"Embedded carriage return"}
            return bytes.dropLast(1).toByteArray().toString(Charsets.US_ASCII)
        }
        val start=line().split(' ')
        require(start.size==3 && start[2]=="HTTP/1.1") {"Unsupported request"}
        val headers=linkedMapOf<String,String>()
        while(true) {val text=line();if(text.isEmpty()) break;val split=text.indexOf(':');require(split>0);val key=text.substring(0,split).lowercase();require(Regex("[a-z0-9-]+").matches(key) && key !in headers);headers[key]=text.substring(split+1).trim()}
        require("transfer-encoding" !in headers && "expect" !in headers) {"Streaming length required"}
        val length=if("content-length" in headers) {val value=headers.getValue("content-length");require(Regex("[0-9]+").matches(value));value.toLongOrNull() ?: -1L} else if(start[0]=="GET") 0L else -1L
        require(length in 0..MAX_FILE_BYTES) {"Invalid length"}
        return Request(start[0],start[1],headers,length)
    }
    fun path(encoded: String): List<String> {
        require(encoded.length<=2048)
        val bytes=Base64.getUrlDecoder().decode(encoded)
        val path=Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT).onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString()
        require(!path.startsWith('/') && '\\' !in path && ':' !in path && path.length<=512)
        val parts=path.split('/')
        require(parts.size in 1..12 && parts.all {it.isNotBlank() && it!="." && it!=".." && !it.endsWith('.') && !it.endsWith(' ') && it.length<=180 && it.toByteArray(Charsets.UTF_8).size<=255 && it.none {c->c.code<32 || c.code==127 || c in "<>\"|?*"}}) {"Invalid relative path"}
        require(parts.none {it.startsWith(".retros-part-")})
        return parts
    }
    fun digest(bytes: ByteArray)=MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") {"%02x".format(it)}
    fun same(a: String,b: String)=MessageDigest.isEqual(a.toByteArray(Charsets.UTF_8),b.toByteArray(Charsets.UTF_8))
}
