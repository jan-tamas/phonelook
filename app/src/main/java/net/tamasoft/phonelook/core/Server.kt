package net.tamasoft.phonelook.core

import org.json.JSONObject
import java.net.URI
import java.util.Base64

/**
 * The owner's own server, as its pairing page hands it over: where it is, and
 * the token that lets this phone collect questions there and answer them.
 * Nothing about any server is in the app itself.
 */
data class Server(val url: String, val token: String) {
    val host: String get() = URI(url).host ?: url

    /** Held open by the server until a question comes. */
    val waitUrl get() = "$url/phonelook/$token/wait"
    fun resultUrl(question: String) = "$url/phonelook/$token/result/$question"

    fun toJson(): String = JSONObject().put("v", 1).put("url", url).put("token", token).toString()

    companion object {
        /** A pairing link (phonelook://pair?c=…), the code inside it, or the JSON itself. */
        fun parse(input: String): Server {
            var s = input.trim()
            if (s.startsWith("phonelook://", ignoreCase = true)) s = s.substringAfter("c=", "").substringBefore("&")
            val json = if (s.startsWith("{")) s else String(Base64.getUrlDecoder().decode(s.trimEnd('=')), Charsets.UTF_8)
            val o = JSONObject(json)
            require(o.optInt("v") == 1) { "not a Phone Look pairing code" }
            val url = o.getString("url").trimEnd('/')
            require(url.startsWith("https://")) { "the server's address must be https" }
            val token = o.getString("token")
            require(token.length >= 16 && token.all { it.isLetterOrDigit() || it == '-' || it == '_' }) { "the token is not one" }
            return Server(url, token)
        }
    }
}
