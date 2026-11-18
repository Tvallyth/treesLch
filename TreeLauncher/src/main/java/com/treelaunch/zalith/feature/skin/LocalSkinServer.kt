package com.treelaunch.zalith.feature.skin

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.treelaunch.zalith.InfoDistributor
import com.treelaunch.zalith.feature.log.Logging
import com.treelaunch.zalith.utils.ZHTools
import com.treelaunch.zalith.utils.path.PathManager
import net.kdt.pojavlaunch.value.MinecraftAccount
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.Base64
import java.util.Locale
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * A tiny Yggdrasil compatible server that serves the skin the user picked for an offline account.
 *
 * Minecraft only knows about the skin it downloads from the session server. An offline account
 * has no session server, which is why a custom skin never showed up in the game before.
 *
 * The launcher starts this server on the loopback interface, points the bundled
 * `authlib-injector` java agent at it and the game then asks *us* for the profile of the player,
 * exactly like it would ask Mojang. The profile carries the skin as a signed texture property and
 * the PNG is served from the same local HTTP server.
 *
 * Everything here is fail-safe: [start] returns false whenever anything goes wrong, and the caller
 * then simply launches the game without the agent.
 */
object LocalSkinServer {

    private const val TAG = "LocalSkinServer"
    private const val CONNECT_TIMEOUT = 4_000
    private const val READ_TIMEOUT = 5_000

    private val gson = Gson()
    private val lock = Any()

    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    private var acceptThread: Thread? = null

    private val running = AtomicBoolean(false)

    /** The base URL the game has to be pointed at, or null while the server is stopped. */
    @Volatile
    var baseUrl: String? = null
        private set

    /** The account served by this instance. */
    @Volatile
    private var character: Character? = null

    /** RSA key pair that signs the texture property. */
    @Volatile
    private var keyPair: KeyPair? = null

    private class Character(
        val uuid: String,
        val name: String,
        val skin: ByteArray,
        val skinHash: String,
        val model: String,
        /** The cape of the account, or null when it has none. */
        val cape: ByteArray? = null,
        val capeHash: String? = null
    )

    // --- Lifecycle --------------------------------------------------------------------

    /**
     * Generates the signature key ahead of time so that starting the server during a launch
     * does not have to wait for it.
     */
    fun warmUp() {
        if (keyPair != null) return
        Thread({ keyPair() }, "LocalSkinServerKey").apply {
            isDaemon = true
            start()
        }
    }

    /** True while the server is up and reachable. */
    fun isRunning(): Boolean = running.get() && baseUrl != null

    /**
     * Starts the server for [account], using the skin applied to it in the library.
     *
     * @return true when the server is up and answered a self test request, false otherwise.
     */
    fun start(account: MinecraftAccount): Boolean {
        // A custom skin is not required: an account can have only a cape, and the cape still has
        // to reach the game. The profile needs a skin texture though, so fall back to the skin
        // the account already has on disk.
        val skinFile = SkinLibrary.appliedSkinFile(account)
            ?: File(PathManager.DIR_USER_SKIN, "${account.uniqueUUID}.png").takeIf { it.exists() }
            ?: return false
        val model = SkinLibrary.skinOf(account)
            ?.let { SkinLibrary.modelOf(it) }
            ?: SkinTexture.MODEL_CLASSIC
        return start(
            skinFile,
            account.profileId,
            account.username,
            model,
            CapeLibrary.capeFile(account).takeIf { it.exists() }
        )
    }

    /**
     * Starts the server for an explicit skin.
     *
     * @param capeFile the cape to serve with the profile, or null for an account without one
     * @return true when the server is up and answered a self test request, false otherwise.
     */
    fun start(
        skinFile: File,
        profileId: String,
        username: String,
        model: String,
        capeFile: File? = null
    ): Boolean {
        stop()

        val skinBytes = try {
            skinFile.readBytes()
        } catch (e: Exception) {
            Logging.e(TAG, "Unable to read the skin file", e)
            return false
        }
        if (skinBytes.isEmpty()) return false

        if (keyPair() == null) return false

        val safeModel = if (model == SkinTexture.MODEL_SLIM) SkinTexture.MODEL_SLIM else SkinTexture.MODEL_CLASSIC

        // The cape is optional: a broken or missing file simply means the account is served
        // without one, exactly like an account that never had a cape.
        val capeBytes = capeFile?.let { file ->
            runCatching { file.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
        }

        val socket = try {
            ServerSocket(0, 8, InetAddress.getByName("127.0.0.1")).apply {
                reuseAddress = true
            }
        } catch (e: Exception) {
            Logging.e(TAG, "Unable to open the local skin server socket", e)
            return false
        }

        val url = "http://127.0.0.1:${socket.localPort}"
        character = Character(
            uuid = profileId.replace("-", "").lowercase(Locale.ROOT),
            name = username,
            skin = skinBytes,
            skinHash = sha256(skinBytes).take(32),
            model = safeModel,
            cape = capeBytes,
            capeHash = capeBytes?.let { sha256(it).take(32) }
        )

        val pool = Executors.newFixedThreadPool(4)
        serverSocket = socket
        executor = pool
        // Set before the accept loop starts: a profile served in the meantime needs the URL.
        baseUrl = url
        running.set(true)

        acceptThread = Thread({ acceptLoop(socket, pool) }, "LocalSkinServer").apply {
            isDaemon = true
            start()
        }

        if (!selfTest(url)) {
            Logging.e(TAG, "The local skin server did not pass its self test, disabling it")
            stop()
            return false
        }

        Logging.i(TAG, "Serving the custom skin of $username on $url")
        return true
    }

    /** Stops the server and drops the current account. */
    fun stop() {
        running.set(false)
        character = null
        baseUrl = null
        try {
            serverSocket?.close()
        } catch (_: Exception) {
        }
        serverSocket = null
        try {
            executor?.shutdownNow()
        } catch (_: Exception) {
        }
        executor = null
        acceptThread = null
    }

    private fun keyPair(): KeyPair? {
        keyPair?.let { return it }
        synchronized(lock) {
            keyPair?.let { return it }
            return try {
                val generator = KeyPairGenerator.getInstance("RSA")
                generator.initialize(2048)
                generator.generateKeyPair().also { keyPair = it }
            } catch (e: Exception) {
                Logging.e(TAG, "Unable to generate the signature key", e)
                null
            }
        }
    }

    // --- Networking -------------------------------------------------------------------

    private fun acceptLoop(socket: ServerSocket, pool: ExecutorService) {
        while (running.get() && !socket.isClosed) {
            val client = try {
                socket.accept()
            } catch (e: Exception) {
                if (running.get()) Logging.d(TAG, "The local skin server socket stopped: ${e.message}")
                return
            }
            try {
                pool.execute { handle(client) }
            } catch (_: Exception) {
                try {
                    client.close()
                } catch (_: Exception) {
                }
            }
        }
    }

    private fun handle(client: Socket) {
        try {
            client.use { socket ->
                socket.soTimeout = READ_TIMEOUT
                val input = BufferedInputStream(socket.getInputStream())
                val output = BufferedOutputStream(socket.getOutputStream())

                val requestLine = readLine(input) ?: return
                val parts = requestLine.split(' ')
                if (parts.size < 2) return
                val method = parts[0].uppercase(Locale.ROOT)
                val target = parts[1]

                var contentLength = 0
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                    val separator = line.indexOf(':')
                    if (separator > 0 && line.substring(0, separator).trim().equals("Content-Length", true)) {
                        contentLength = line.substring(separator + 1).trim().toIntOrNull() ?: 0
                    }
                }

                val body = if (contentLength in 1..1_048_576) readFully(input, contentLength) else ByteArray(0)

                val reply = route(method, target, body)
                respond(output, reply)
            }
        } catch (_: Exception) {
            // A dropped connection is not worth a stack trace.
        }
    }

    private class Reply(val status: Int, val contentType: String?, val body: ByteArray)

    private fun route(method: String, target: String, body: ByteArray): Reply {
        val path = target.substringBefore('?')
        val query = parseQuery(target)
        val current = character ?: return Reply(404, null, ByteArray(0))

        if (method == "GET" || method == "HEAD") {
            when {
                path == "/" || path.isEmpty() -> return json(rootJson())

                path == "/status" -> return json(JsonObject().apply {
                    addProperty("user.count", 1)
                    addProperty("token.count", 0)
                })

                path == "/sessionserver/session/minecraft/hasJoined" -> {
                    val name = query["username"]
                    return if (name != null && name.equals(current.name, true)) {
                        json(profileJson(current))
                    } else {
                        Reply(204, null, ByteArray(0))
                    }
                }

                path.startsWith("/sessionserver/session/minecraft/profile/") -> {
                    val uuid = path.removePrefix("/sessionserver/session/minecraft/profile/")
                        .replace("-", "").lowercase(Locale.ROOT)
                    return if (uuid == current.uuid) {
                        json(profileJson(current))
                    } else {
                        // Someone else's profile, most likely another player on a server. Asking
                        // Mojang keeps their skins working instead of replacing them with Steve.
                        proxyProfile(uuid, target)
                    }
                }

                path.startsWith("/textures/") || path.startsWith("/skins/") ->
                    return Reply(200, "image/png", current.skin)

                path.startsWith("/capes/") -> {
                    val cape = current.cape ?: return Reply(404, null, ByteArray(0))
                    return Reply(200, "image/png", cape)
                }
            }
        }

        if (method == "POST") {
            when {
                path == "/sessionserver/session/minecraft/join" -> return Reply(204, null, ByteArray(0))

                path == "/api/profiles/minecraft" -> {
                    val matches = try {
                        gson.fromJson(String(body, Charsets.UTF_8), JsonArray::class.java)
                            ?.any { it.isJsonPrimitive && it.asString.equals(current.name, true) } == true
                    } catch (_: Exception) {
                        false
                    }
                    val array = JsonArray()
                    if (matches) {
                        array.add(JsonObject().apply {
                            addProperty("id", current.uuid)
                            addProperty("name", current.name)
                        })
                    }
                    return json(array)
                }
            }
        }

        return Reply(404, null, ByteArray(0))
    }

    private fun json(value: Any): Reply =
        Reply(200, "application/json; charset=utf-8", gson.toJson(value).toByteArray(Charsets.UTF_8))

    /**
     * Forwards the profile request of another player to the real Mojang session server.
     *
     * Without this every other player would lose their skin while the agent is active.
     */
    private fun proxyProfile(uuid: String, target: String): Reply {
        return try {
            val unsigned = target.substringAfter('?', "").contains("unsigned=false")
            val url = "https://sessionserver.mojang.com/session/minecraft/profile/$uuid" +
                if (unsigned) "?unsigned=false" else ""
            val connection = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                requestMethod = "GET"
            }
            val code = connection.responseCode
            if (code == 200) {
                val text = connection.inputStream.bufferedReader().use { it.readText() }
                Reply(200, "application/json; charset=utf-8", text.toByteArray(Charsets.UTF_8))
            } else {
                Reply(204, null, ByteArray(0))
            }
        } catch (e: Exception) {
            Logging.d(TAG, "Unable to proxy the profile of $uuid: ${e.message}")
            Reply(204, null, ByteArray(0))
        }
    }

    private fun rootJson(): JsonObject {
        val obj = JsonObject()
        keyPair?.let { obj.addProperty("signaturePublickey", publicKeyPem(it)) }

        val domains = JsonArray()
        domains.add("127.0.0.1")
        domains.add("localhost")
        obj.add("skinDomains", domains)

        obj.add("meta", JsonObject().apply {
            addProperty("serverName", InfoDistributor.APP_NAME)
            addProperty("implementationName", InfoDistributor.APP_NAME)
            addProperty("implementationVersion", ZHTools.getVersionName())
            addProperty("feature.non_email_login", true)
        })
        return obj
    }

    private fun profileJson(current: Character): JsonObject {
        val skin = JsonObject()
        skin.addProperty("url", "${baseUrl}/textures/${current.skinHash}")
        if (current.model == SkinTexture.MODEL_SLIM) {
            skin.add("metadata", JsonObject().apply { addProperty("model", SkinTexture.MODEL_SLIM) })
        }

        val textures = JsonObject()
        textures.add("SKIN", skin)
        // The cape is what the game draws on the back of the player. It is optional: a profile
        // without a CAPE entry is simply an account without a cape.
        current.capeHash?.let { hash ->
            textures.add("CAPE", JsonObject().apply {
                addProperty("url", "${baseUrl}/capes/$hash")
            })
        }

        val payload = JsonObject().apply {
            addProperty("timestamp", System.currentTimeMillis())
            addProperty("profileId", current.uuid)
            addProperty("profileName", current.name)
            add("textures", textures)
        }
        val value = Base64.getEncoder().encodeToString(
            gson.toJson(payload).toByteArray(Charsets.UTF_8)
        )

        val property = JsonObject().apply {
            addProperty("name", "textures")
            addProperty("value", value)
            sign(value)?.let { addProperty("signature", it) }
        }

        return JsonObject().apply {
            addProperty("id", current.uuid)
            addProperty("name", current.name)
            add("properties", JsonArray().apply { add(property) })
        }
    }

    private fun sign(data: String): String? {
        val pair = keyPair ?: return null
        return try {
            val signature = Signature.getInstance("SHA1withRSA")
            signature.initSign(pair.private)
            signature.update(data.toByteArray(Charsets.UTF_8))
            Base64.getEncoder().encodeToString(signature.sign())
        } catch (e: Exception) {
            Logging.e(TAG, "Unable to sign the texture property", e)
            null
        }
    }

    private fun publicKeyPem(pair: KeyPair): String {
        val encoded = Base64.getEncoder().encodeToString(pair.public.encoded)
        val wrapped = encoded.chunked(64).joinToString("\n")
        return "-----BEGIN PUBLIC KEY-----\n$wrapped\n-----END PUBLIC KEY-----"
    }

    private fun respond(output: BufferedOutputStream, reply: Reply) {
        val header = buildString {
            append("HTTP/1.1 ").append(reply.status).append(' ').append(statusText(reply.status)).append("\r\n")
            reply.contentType?.let { append("Content-Type: ").append(it).append("\r\n") }
            append("Content-Length: ").append(reply.body.size).append("\r\n")
            append("Connection: close\r\n")
            append("\r\n")
        }
        output.write(header.toByteArray(Charsets.US_ASCII))
        output.write(reply.body)
        output.flush()
    }

    private fun statusText(status: Int): String = when (status) {
        200 -> "OK"
        204 -> "No Content"
        400 -> "Bad Request"
        404 -> "Not Found"
        else -> "OK"
    }

    /**
     * Talks to the freshly started server exactly like the java agent will, so a broken server can
     * never take the game down. authlib-injector exits the JVM when the metadata cannot be fetched
     * or parsed, so this check is not optional.
     */
    private fun selfTest(url: String): Boolean {
        return try {
            val connection = (URL("$url/").openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT
                readTimeout = READ_TIMEOUT
                requestMethod = "GET"
            }
            val text = connection.inputStream.bufferedReader().use { it.readText() }
            val json = gson.fromJson(text, JsonObject::class.java) ?: return false
            val pem = json.get("signaturePublickey")?.takeIf { it.isJsonPrimitive }?.asString ?: return false
            val encoded = pem
                .replace("-----BEGIN PUBLIC KEY-----", "")
                .replace("-----END PUBLIC KEY-----", "")
                .replace(Regex("\\s"), "")
            KeyFactory.getInstance("RSA")
                .generatePublic(X509EncodedKeySpec(Base64.getDecoder().decode(encoded)))
            json.getAsJsonArray("skinDomains") != null
        } catch (e: Exception) {
            Logging.e(TAG, "The local skin server self test failed", e)
            false
        }
    }

    // --- Helpers ----------------------------------------------------------------------

    private fun readLine(input: InputStream): String? {
        val builder = StringBuilder()
        // A loopback client could send an endless line with no newline and OOM the launcher.
        val maxLineLength = 8 * 1024
        while (builder.length < maxLineLength) {
            val value = input.read()
            if (value == -1) return if (builder.isEmpty()) null else builder.toString()
            if (value == '\n'.code) return builder.toString()
            if (value != '\r'.code) builder.append(value.toChar())
        }
        return null
    }

    private fun readFully(input: InputStream, length: Int): ByteArray {
        val data = ByteArray(length)
        var read = 0
        while (read < length) {
            val count = input.read(data, read, length - read)
            if (count == -1) break
            read += count
        }
        return if (read == length) data else data.copyOf(read)
    }

    private fun parseQuery(target: String): Map<String, String> {
        val query = target.substringAfter('?', "")
        if (query.isEmpty()) return emptyMap()
        val result = HashMap<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val key = pair.substringBefore('=')
            val value = pair.substringAfter('=', "")
            result[decode(key)] = decode(value)
        }
        return result
    }

    private fun decode(value: String): String =
        try {
            URLDecoder.decode(value, "UTF-8")
        } catch (_: Exception) {
            value
        }

    private fun sha256(data: ByteArray): String {
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(data)
        return digest.joinToString("") { "%02x".format(it) }
    }
}
