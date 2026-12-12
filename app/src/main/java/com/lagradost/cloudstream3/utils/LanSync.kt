package com.lagradost.cloudstream3.utils

import android.app.Activity
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.util.Base64
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.fragment.app.FragmentActivity
import com.lagradost.cloudstream3.APIHolder
import com.lagradost.cloudstream3.BuildConfig
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKey
import com.lagradost.cloudstream3.CloudStreamApp.Companion.getKeys
import com.lagradost.cloudstream3.CloudStreamApp.Companion.setKey
import com.lagradost.cloudstream3.CommonActivity.showToast
import com.lagradost.cloudstream3.MainActivity
import com.lagradost.cloudstream3.R
import com.lagradost.cloudstream3.mvvm.Resource
import com.lagradost.cloudstream3.mvvm.logError
import com.lagradost.cloudstream3.amap
import com.lagradost.cloudstream3.mvvm.safe
import com.lagradost.cloudstream3.plugins.PluginManager
import com.lagradost.cloudstream3.plugins.RepositoryManager
import com.lagradost.cloudstream3.ui.settings.extensions.REPOSITORIES_KEY
import com.lagradost.cloudstream3.ui.settings.extensions.RepositoryData
import com.lagradost.cloudstream3.ui.APIRepository
import com.lagradost.cloudstream3.ui.player.CSPlayerEvent
import com.lagradost.cloudstream3.ui.player.IPlayer
import com.lagradost.cloudstream3.ui.player.PlayerEventSource
import com.lagradost.cloudstream3.ui.player.PlayerView
import com.lagradost.cloudstream3.utils.AppContextUtils.loadResult
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.AppUtils.toJson
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.lang.ref.WeakReference
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.UUID
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

const val LAN_SYNC_PORT = 8899
const val LAN_PEER_IP_KEY = "lan_peer_ip"
const val LAN_DEVICE_ID_KEY = "lan_device_id"
const val LAN_DEVICES_MENU_ID = 889901

/**
 * Same-network device linking between BigBullApp installs (e.g. phone <-> TV box).
 *
 * Each device runs a tiny HTTP server on [LAN_SYNC_PORT]:
 *  - GET  /ping     device info (discovery + pairing check)
 *  - GET  /library  export bookmarks / resume watching / watch positions
 *  - POST /library  merge an exported library into this device
 *  - POST /play     open the given title (url + apiName) on this device
 *
 * Intended for trusted home networks only; there is no authentication.
 */
object LanSync {
    fun deviceId(): String {
        getKey<String>(LAN_DEVICE_ID_KEY)?.let { return it }
        val id = UUID.randomUUID().toString()
        setKey(LAN_DEVICE_ID_KEY, id)
        return id
    }

    fun deviceName(): String =
        listOf(Build.MANUFACTURER, Build.MODEL).filter { !it.isNullOrBlank() }
            .distinct().joinToString(" ").ifBlank { "BigBullApp" }

    fun localIpAddress(): String? {
        try {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return null
            for (iface in interfaces) {
                if (!iface.isUp || iface.isLoopback || iface.isVirtual) continue
                for (addr in iface.inetAddresses) {
                    val host = addr.hostAddress ?: continue
                    if (host.contains(":") || host == "0.0.0.0") continue
                    return host
                }
            }
        } catch (e: Throwable) {
            logError(e)
        }
        return null
    }

    fun peerIp(): String? = getKey<String>(LAN_PEER_IP_KEY)?.trim()?.takeIf { it.isNotBlank() }

    fun savePeerIp(ip: String) = setKey(LAN_PEER_IP_KEY, ip.trim())

    // ---------- library export / import ----------

    fun exportLibrary(): JSONObject {
        val root = JSONObject()
        root.put("deviceId", deviceId())
        root.put("deviceName", deviceName())

        val bookmarks = JSONArray()
        safe {
            for (data in DataStoreHelper.getAllBookmarkedData()) {
                val id = data.id ?: continue
                val entry = JSONObject()
                entry.put("state", DataStoreHelper.getResultWatchState(id).internalId)
                entry.put("data", JSONObject(data.toJson()))
                bookmarks.put(entry)
            }
        }
        root.put("bookmarks", bookmarks)

        val resume = JSONArray()
        safe {
            DataStoreHelper.getAllResumeStateIds()?.forEach { parentId ->
                val item = DataStoreHelper.getLastWatched(parentId) ?: return@forEach
                resume.put(
                    JSONObject()
                        .put("parentId", item.parentId)
                        .put("episodeId", item.episodeId ?: JSONObject.NULL)
                        .put("episode", item.episode ?: JSONObject.NULL)
                        .put("season", item.season ?: JSONObject.NULL)
                        .put("updateTime", item.updateTime)
                        .put("isFromDownload", item.isFromDownload)
                )
            }
        }
        root.put("resume", resume)

        val positions = JSONArray()
        safe {
            val folder = "${DataStoreHelper.currentAccount}/$VIDEO_POS_DUR"
            getKeys(folder)?.forEach { key ->
                val id = key.removePrefix("$folder/").toIntOrNull() ?: return@forEach
                val pos = DataStoreHelper.getViewPos(id) ?: return@forEach
                positions.put(
                    JSONObject()
                        .put("id", id)
                        .put("position", pos.position)
                        .put("duration", pos.duration)
                )
            }
        }
        root.put("positions", positions)

        // Installed online extensions (matched by internalName on the peer,
        // downloaded from its repositories when missing there)
        val extensions = JSONArray()
        safe {
            for (plugin in PluginManager.getPluginsOnline()) {
                extensions.put(
                    JSONObject()
                        .put("internalName", plugin.internalName)
                        .put("url", plugin.url ?: "")
                        .put("version", plugin.version)
                )
            }
        }
        root.put("extensions", extensions)

        // Local plugin files, transferred as base64 (capped per file)
        val localExtensions = JSONArray()
        safe {
            val dir = localPluginsDir()
            dir.listFiles()
                ?.filter { it.isFile && it.name.endsWith(".cs3") && it.length() in 1..2_000_000 }
                ?.forEach { file ->
                    localExtensions.put(
                        JSONObject()
                            .put("fileName", file.name)
                            .put("data", Base64.encodeToString(file.readBytes(), Base64.NO_WRAP))
                    )
                }
        }
        root.put("localExtensions", localExtensions)
        return root
    }

    private fun localPluginsDir(): File =
        File(Environment.getExternalStorageDirectory().absolutePath + "/Cloudstream3/plugins")

    /**
     * Installs extensions exported by the peer that are missing here:
     * online plugins are downloaded from this device's repositories
     * (matched by internalName), local plugin files are written to the
     * local plugins folder and hot-reloaded. Returns installed count.
     */
    suspend fun importExtensions(root: JSONObject, activity: FragmentActivity?): Int {
        var count = 0

        val extensions = root.optJSONArray("extensions") ?: JSONArray()
        if (activity != null && extensions.length() > 0) {
            val installed = PluginManager.getPluginsOnline().map { it.internalName }.toSet()
            val missing = (0 until extensions.length())
                .mapNotNull { extensions.optJSONObject(it) }
                .filter { it.optString("internalName").isNotBlank() && it.optString("internalName") !in installed }
            if (missing.isNotEmpty()) {
                val urls = (getKey<Array<RepositoryData>>(REPOSITORIES_KEY) ?: emptyArray()) +
                    RepositoryManager.PREBUILT_REPOSITORIES
                val online = urls.toList().amap {
                    RepositoryManager.getRepoPlugins(it) ?: emptyList()
                }.flatten()
                for (ext in missing) {
                    val internalName = ext.optString("internalName")
                    val wrapper = online.firstOrNull {
                        it.plugin.internalName == internalName
                    } ?: continue
                    val ok = PluginManager.downloadPlugin(
                        activity,
                        wrapper.plugin.url,
                        wrapper.plugin.fileHash,
                        internalName,
                        wrapper.repositoryData.url,
                        true
                    )
                    if (ok) count++
                }
            }
        }

        val locals = root.optJSONArray("localExtensions") ?: JSONArray()
        if (locals.length() > 0) {
            val dir = localPluginsDir()
            var wroteAny = false
            try {
                dir.mkdirs()
            } catch (e: Throwable) {
                logError(e)
            }
            for (i in 0 until locals.length()) {
                val item = locals.optJSONObject(i) ?: continue
                val fileName = item.optString("fileName")
                if (!fileName.endsWith(".cs3")) continue
                val data = safe { Base64.decode(item.optString("data"), Base64.NO_WRAP) }
                    ?: continue
                try {
                    File(dir, fileName).writeBytes(data)
                    wroteAny = true
                    count++
                } catch (e: Throwable) {
                    logError(e)
                }
            }
            if (wroteAny && activity != null) {
                try {
                    PluginManager.___DO_NOT_CALL_FROM_A_PLUGIN_hotReloadAllLocalPlugins(activity)
                } catch (e: Throwable) {
                    logError(e)
                }
            }
        }

        if (count > 0) {
            safe { MainActivity.afterPluginsLoadedEvent.invoke(false) }
        }
        return count
    }

    /** Merges [root] (see [exportLibrary]) into this device. Returns imported bookmark count. */
    fun importLibrary(root: JSONObject): Int {
        var imported = 0
        safe {
            val bookmarks = root.optJSONArray("bookmarks") ?: JSONArray()
            for (i in 0 until bookmarks.length()) {
                val entry = bookmarks.optJSONObject(i) ?: continue
                val dataJson = entry.optJSONObject("data") ?: continue
                val data = safe { parseJson<DataStoreHelper.BookmarkedData>(dataJson.toString()) }
                    ?: continue
                val id = data.id ?: continue
                DataStoreHelper.setBookmarkedData(id, data)
                val state = entry.optInt("state", -1)
                if (state >= 0) {
                    DataStoreHelper.setResultWatchState(id, state)
                }
                imported++
            }
        }
        safe {
            val resume = root.optJSONArray("resume") ?: JSONArray()
            for (i in 0 until resume.length()) {
                val item = resume.optJSONObject(i) ?: continue
                val parentId = item.optInt("parentId", -1).takeIf { it > 0 } ?: continue
                val updateTime = item.optLong("updateTime", 0L)
                val existing = DataStoreHelper.getLastWatched(parentId)
                if (existing != null && existing.updateTime >= updateTime) continue
                DataStoreHelper.setLastWatched(
                    parentId = parentId,
                    episodeId = item.optInt("episodeId").takeIf { item.has("episodeId") && !item.isNull("episodeId") },
                    episode = item.optInt("episode").takeIf { item.has("episode") && !item.isNull("episode") },
                    season = item.optInt("season").takeIf { item.has("season") && !item.isNull("season") },
                    isFromDownload = item.optBoolean("isFromDownload", false),
                    updateTime = updateTime,
                )
            }
        }
        safe {
            val positions = root.optJSONArray("positions") ?: JSONArray()
            for (i in 0 until positions.length()) {
                val item = positions.optJSONObject(i) ?: continue
                val id = item.optInt("id", -1).takeIf { it > 0 } ?: continue
                DataStoreHelper.setViewPos(id, item.optLong("position"), item.optLong("duration"))
            }
        }
        safe { MainActivity.bookmarksUpdatedEvent.invoke(true) }
        return imported
    }

    // ---------- client ----------

    private fun httpRequest(
        method: String,
        ip: String,
        path: String,
        body: String? = null,
        timeoutMs: Int = 5000,
    ): String? {
        return try {
            val conn = (URL("http://$ip:$LAN_SYNC_PORT$path").openConnection() as HttpURLConnection).apply {
                requestMethod = method
                connectTimeout = timeoutMs
                readTimeout = timeoutMs
                useCaches = false
                if (body != null) {
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
            }
            if (body != null) {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.readText()
            conn.disconnect()
            if (conn.responseCode in 200..299) text else null
        } catch (e: Throwable) {
            null
        }
    }

    fun ping(ip: String, timeoutMs: Int = 3000): JSONObject? {
        val text = httpRequest("GET", ip.trim(), "/ping", timeoutMs = timeoutMs) ?: return null
        return safe { JSONObject(text) }
    }

    /** Scans the local /24 subnet for another BigBullApp device. Returns ip to peer name. */
    fun discoverPeer(): Pair<String, String>? {
        val ownIp = localIpAddress() ?: return null
        val prefix = ownIp.substringBeforeLast(".")
        val ownLast = ownIp.substringAfterLast(".")
        val ownId = deviceId()
        val executor = Executors.newFixedThreadPool(48)
        try {
            val futures = (1..254).filter { it.toString() != ownLast }.map { last ->
                executor.submit<Pair<String, String>?> {
                    val ip = "$prefix.$last"
                    val info = ping(ip, timeoutMs = 600) ?: return@submit null
                    if (info.optString("deviceId") == ownId) return@submit null
                    ip to info.optString("name").ifBlank { ip }
                }
            }
            for (future in futures) {
                val result = try {
                    future.get(3, TimeUnit.SECONDS)
                } catch (e: Exception) {
                    null
                }
                if (result != null) return result
            }
        } finally {
            executor.shutdownNow()
        }
        return null
    }

    /** Pulls the peer library into this device, then pushes the merged library back. */
    suspend fun syncWithPeer(peerIp: String, activity: FragmentActivity? = null): String {
        val remoteText = httpRequest("GET", peerIp, "/library", timeoutMs = 8000)
            ?: return "Bağlantı kurulamadı"
        val remoteJson = JSONObject(remoteText)
        val imported = safe { importLibrary(remoteJson) } ?: 0
        val extImported = importExtensions(remoteJson, activity)
        val pushed = httpRequest("POST", peerIp, "/library", exportLibrary().toString(), timeoutMs = 8000)
            ?: return "Alındı ($imported kayıt, $extImported eklenti) ama karşıya gönderilemedi"
        val pushedObj = safe { JSONObject(pushed) }
        val pushedCount = pushedObj?.optInt("bookmarks", 0) ?: 0
        val pushedExt = pushedObj?.optInt("extensions", 0) ?: 0
        return "Senkron tamam: $imported kayıt + $extImported eklenti alındı, " +
            "$pushedCount kayıt + $pushedExt eklenti karşıya aktarıldı"
    }

    fun sendPlay(peerIp: String, url: String, apiName: String, name: String = ""): Boolean {
        val body = JSONObject().put("url", url).put("apiName", apiName).put("name", name).toString()
        return httpRequest("POST", peerIp, "/play", body, timeoutMs = 5000) != null
    }

    /** Sends a playback command (play/pause/toggle/seek_forward/seek_backward/next/prev/seek_to). */
    fun sendControl(peerIp: String, command: String, positionMs: Long? = null): JSONObject? {
        val body = JSONObject().put("command", command)
        if (positionMs != null) body.put("positionMs", positionMs)
        val text = httpRequest("POST", peerIp, "/control", body.toString(), timeoutMs = 5000)
            ?: return null
        return safe { JSONObject(text) }
    }

    fun playbackStatus(peerIp: String): JSONObject? {
        val text = httpRequest("GET", peerIp, "/playback", timeoutMs = 5000) ?: return null
        return safe { JSONObject(text) }
    }

    fun formatPlaybackTime(ms: Long?): String {
        if (ms == null || ms < 0) return "--:--"
        val totalSeconds = ms / 1000
        val hours = totalSeconds / 3600
        val minutes = (totalSeconds % 3600) / 60
        val seconds = totalSeconds % 60
        return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, seconds)
        else "%d:%02d".format(minutes, seconds)
    }

    fun statusText(status: JSONObject?): String {
        if (status == null || !status.optBoolean("ok", false)) return "Cihaza ulaşılamadı"
        if (status.optBoolean("started", false)) return "TV'de başlatılıyor…"
        val state = if (status.optBoolean("isPlaying")) "Oynuyor" else "Duraklatıldı"
        val pos = if (status.has("positionMs") && !status.isNull("positionMs")) status.optLong("positionMs") else null
        val dur = if (status.has("durationMs") && !status.isNull("durationMs")) status.optLong("durationMs") else null
        return "$state: ${formatPlaybackTime(pos)} / ${formatPlaybackTime(dur)}"
    }

    /** Sends the currently shown title (result screen) to the linked peer device. */
    fun sendTitleToPeer(context: android.content.Context, url: String, apiName: String, name: String = "") {
        val peer = peerIp()
        if (peer == null) {
            showToast(context.getString(R.string.lan_devices_title), Toast.LENGTH_LONG)
            (context as? Activity)?.let { showDeviceLinkDialog(it) }
            return
        }
        CoroutineScope(Dispatchers.IO).launch {
            val ok = sendPlay(peer, url, apiName, name)
            val msg = if (ok) "TV'ye gönderildi" else "TV'ye ulaşılamadı (aynı ağda mı?)"
            val act = context as? Activity
            if (act != null) {
                act.runOnUiThread {
                    showToast(msg, Toast.LENGTH_LONG)
                    if (ok) showRemoteDialog(act, peer)
                }
            } else {
                context.mainLooper?.let { android.os.Handler(it).post { showToast(msg, Toast.LENGTH_LONG) } }
            }
        }
    }
}

/** Tiny HTTP server exposing [LanSync] endpoints on the local network. */
object LanSyncServer {
    @Volatile
    private var started = false
    private var activityRef = WeakReference<Activity>(null)
    private var appContextRef = WeakReference<Context>(null)

    fun start(activity: Activity) {
        activityRef = WeakReference(activity)
        startWithContext(activity)
    }

    fun startWithContext(context: Context) {
        appContextRef = WeakReference(context.applicationContext)
        if (started) return
        started = true
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val server = ServerSocket()
                server.reuseAddress = true
                server.bind(InetSocketAddress(LAN_SYNC_PORT))
                while (true) {
                    val client = server.accept()
                    CoroutineScope(Dispatchers.IO).launch {
                        try {
                            handle(client)
                        } catch (e: Throwable) {
                            logError(e)
                            try { client.close() } catch (_: Throwable) { }
                        }
                    }
                }
            } catch (e: Throwable) {
                logError(e)
                started = false
            }
        }
    }

    private fun handle(socket: Socket) {
        socket.soTimeout = 8000
        val input = socket.getInputStream()
        val headerEnd = findHeaderEnd(input)
        val headerText = String(headerEnd.first, Charsets.ISO_8859_1)
        val lines = headerText.split("\r\n")
        val requestLine = lines.firstOrNull() ?: ""
        val parts = requestLine.split(" ")
        val method = parts.getOrNull(0) ?: ""
        val path = parts.getOrNull(1) ?: "/"
        val contentLength = lines.firstOrNull { it.startsWith("Content-Length:", true) }
            ?.substringAfter(":")?.trim()?.toIntOrNull() ?: 0
        var bodyBytes = headerEnd.second
        while (bodyBytes.size < contentLength) {
            val chunk = ByteArray(8192)
            val read = input.read(chunk)
            if (read < 0) break
            bodyBytes += chunk.copyOf(read)
        }
        val body = if (contentLength > 0) String(bodyBytes.copyOf(contentLength), Charsets.UTF_8) else ""

        val (code, response) = route(method, path, body)
        val out = socket.getOutputStream()
        val responseBytes = response.toByteArray(Charsets.UTF_8)
        val statusText = if (code == 200) "OK" else "Not Found"
        val head = "HTTP/1.1 $code $statusText\r\n" +
            "Content-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${responseBytes.size}\r\n" +
            "Connection: close\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        out.write(responseBytes)
        out.flush()
        socket.close()
    }

    /** Reads until the header terminator; returns (header bytes, already-read body bytes). */
    private fun findHeaderEnd(input: java.io.InputStream): Pair<ByteArray, ByteArray> {
        val header = ByteArrayOutputStream()
        val tail = mutableListOf<Byte>()
        var b: Int
        var readBody = ByteArray(0)
        while (input.read().also { b = it } >= 0) {
            header.write(b)
            tail.add(b.toByte())
            if (tail.size > 4) tail.removeAt(0)
            if (tail == listOf<Byte>(13, 10, 13, 10)) {
                val extra = ByteArray(8192)
                val available = input.available()
                if (available > 0) {
                    val n = input.read(extra, 0, minOf(available, extra.size))
                    if (n > 0) readBody = extra.copyOf(n)
                }
                break
            }
        }
        return header.toByteArray() to readBody
    }

    private fun route(method: String, path: String, body: String): Pair<Int, String> {
        return try {
            when {
                method == "GET" && path == "/ping" -> 200 to JSONObject()
                    .put("ok", true)
                    .put("deviceId", LanSync.deviceId())
                    .put("name", LanSync.deviceName())
                    .put("version", BuildConfig.VERSION_NAME)
                    .put("ip", LanSync.localIpAddress() ?: "")
                    .toString()

                method == "GET" && path == "/library" ->
                    200 to LanSync.exportLibrary().toString()

                method == "POST" && path == "/library" -> {
                    val json = JSONObject(body)
                    val count = LanSync.importLibrary(json)
                    val extCount = runBlocking {
                        LanSync.importExtensions(json, activityRef.get() as? FragmentActivity)
                    }
                    200 to JSONObject().put("ok", true).put("bookmarks", count)
                        .put("extensions", extCount).toString()
                }

                method == "POST" && path == "/play" -> {
                    val json = JSONObject(body)
                    val url = json.optString("url")
                    val apiName = json.optString("apiName")
                    val name = json.optString("name")
                    if (url.isNotBlank() && apiName.isNotBlank()) {
                        openOnThisDevice(url, apiName, name)
                    }
                    200 to JSONObject().put("ok", true).toString()
                }

                method == "POST" && path == "/control" -> handleControl(body)

                method == "GET" && path == "/playback" -> {
                    val status = queryPlaybackStatus()
                    if (status == null) 404 to JSONObject().put("ok", false).toString()
                    else 200 to status.toString()
                }

                else -> 404 to JSONObject().put("ok", false).toString()
            }
        } catch (e: Throwable) {
            logError(e)
            500 to JSONObject().put("ok", false).toString()
        }
    }

    private fun <T> onMainSync(block: () -> T): T? {
        val latch = CountDownLatch(1)
        var result: T? = null
        Handler(Looper.getMainLooper()).post {
            try {
                result = block()
            } catch (e: Throwable) {
                logError(e)
            } finally {
                latch.countDown()
            }
        }
        latch.await(3000, TimeUnit.MILLISECONDS)
        return result
    }

    private fun findActivePlayer(activity: Activity): IPlayer? {
        val root = activity.window?.decorView ?: return null
        val queue = ArrayDeque<View>()
        queue.add(root)
        var fallback: PlayerView? = null
        while (queue.isNotEmpty()) {
            val view = queue.removeFirst()
            if (view is PlayerView) {
                if (view.player.isActive()) return view.player
                if (fallback == null) fallback = view
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
            }
        }
        return fallback?.player
    }

    private fun playerStatusJson(player: IPlayer): JSONObject {
        val playing = runCatching { player.getIsPlaying() }.getOrNull() ?: false
        val position = runCatching { player.getPosition() }.getOrNull()
        val duration = runCatching { player.getDuration() }.getOrNull()
        return JSONObject()
            .put("ok", true)
            .put("isPlaying", playing)
            .put("positionMs", position ?: JSONObject.NULL)
            .put("durationMs", duration ?: JSONObject.NULL)
    }

    private fun findMediaPlayer(activity: Activity): androidx.media3.common.Player? {
        val root = activity.window?.decorView ?: return null
        val queue = ArrayDeque<View>()
        queue.add(root)
        val candidates = mutableListOf<androidx.media3.common.Player>()
        while (queue.isNotEmpty()) {
            val view = queue.removeFirst()
            if (view is androidx.media3.ui.PlayerView) {
                view.player?.let { candidates.add(it) }
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) queue.add(view.getChildAt(i))
            }
        }
        return candidates.firstOrNull { runCatching { it.isPlaying }.getOrDefault(false) }
            ?: candidates.firstOrNull {
                runCatching { it.playbackState != androidx.media3.common.Player.STATE_IDLE }
                    .getOrDefault(false)
            }
            ?: candidates.firstOrNull()
    }

    private fun mediaPlayerStatusJson(player: androidx.media3.common.Player): JSONObject {
        val duration = runCatching { player.duration }.getOrNull()
        return JSONObject()
            .put("ok", true)
            .put("isPlaying", runCatching { player.isPlaying }.getOrDefault(false))
            .put("positionMs", runCatching { player.currentPosition }.getOrNull() ?: JSONObject.NULL)
            .put(
                "durationMs",
                if (duration == null || duration == androidx.media3.common.C.TIME_UNSET) {
                    JSONObject.NULL
                } else {
                    duration
                }
            )
    }

    private fun queryPlaybackStatus(): JSONObject? {
        val activity = activityRef.get() ?: return null
        return onMainSync {
            val mediaPlayer = findMediaPlayer(activity)
            if (mediaPlayer != null) return@onMainSync mediaPlayerStatusJson(mediaPlayer)
            val player = findActivePlayer(activity) ?: return@onMainSync null
            playerStatusJson(player)
        }
    }

    private fun handleControl(body: String): Pair<Int, String> {
        val json = try {
            JSONObject(body)
        } catch (e: Throwable) {
            return 400 to JSONObject().put("ok", false).toString()
        }
        val command = json.optString("command")
        val known = setOf(
            "play", "pause", "toggle", "seek_forward", "seek_backward", "next", "prev", "seek_to"
        )
        if (command !in known) {
            return 400 to JSONObject().put("ok", false).put("error", "unknown_command").toString()
        }
        val activity = activityRef.get()
            ?: return 404 to JSONObject().put("ok", false).put("error", "no_activity").toString()
        val status = onMainSync {
            val iPlayer = findActivePlayer(activity)
            val mediaPlayer = findMediaPlayer(activity)
            if (iPlayer == null && mediaPlayer == null) {
                // No active player yet (e.g. title was just sent here and
                // its result page is showing): pressing play/pause should
                // start playback by activating the focused play button.
                if (command == "play" || command == "toggle") {
                    activity.dispatchKeyEvent(
                        KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DPAD_CENTER)
                    )
                    activity.dispatchKeyEvent(
                        KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DPAD_CENTER)
                    )
                    return@onMainSync JSONObject().put("ok", true).put("started", true)
                        .put("isPlaying", false)
                }
                return@onMainSync null
            }
            // Episode skip needs the app player; transport/seek goes
            // through the Media3 player when available.
            if (mediaPlayer != null && command != "next" && command != "prev") {
                when (command) {
                    "play" -> mediaPlayer.play()
                    "pause" -> mediaPlayer.pause()
                    "toggle" -> if (mediaPlayer.isPlaying) mediaPlayer.pause() else mediaPlayer.play()
                    "seek_forward" -> mediaPlayer.seekTo(
                        mediaPlayer.currentPosition + 10_000
                    )
                    "seek_backward" -> mediaPlayer.seekTo(
                        (mediaPlayer.currentPosition - 10_000).coerceAtLeast(0)
                    )
                    "seek_to" -> mediaPlayer.seekTo(json.optLong("positionMs"))
                }
                return@onMainSync mediaPlayerStatusJson(mediaPlayer)
            }
            val player = iPlayer ?: return@onMainSync null
            when (command) {
                "play" -> player.handleEvent(CSPlayerEvent.Play, PlayerEventSource.Sync)
                "pause" -> player.handleEvent(CSPlayerEvent.Pause, PlayerEventSource.Sync)
                "toggle" -> player.handleEvent(CSPlayerEvent.PlayPauseToggle, PlayerEventSource.Sync)
                "seek_forward" -> player.handleEvent(CSPlayerEvent.SeekForward, PlayerEventSource.Sync)
                "seek_backward" -> player.handleEvent(CSPlayerEvent.SeekBack, PlayerEventSource.Sync)
                "next" -> player.handleEvent(CSPlayerEvent.NextEpisode, PlayerEventSource.Sync)
                "prev" -> player.handleEvent(CSPlayerEvent.PrevEpisode, PlayerEventSource.Sync)
                "seek_to" -> player.seekTo(json.optLong("positionMs"), PlayerEventSource.Sync)
            }
            playerStatusJson(player)
        }
        return if (status == null) {
            404 to JSONObject().put("ok", false).put("error", "no_player").toString()
        } else {
            200 to status.toString()
        }
    }

    private fun openOnThisDevice(url: String, apiName: String, name: String) {
        val activity = activityRef.get()
        if (activity != null && !activity.isDestroyed && !activity.isFinishing) {
            (activity as? androidx.fragment.app.FragmentActivity)?.loadResult(url, apiName, name)
            return
        }
        // UI is closed (e.g. TV launcher): bring the app to the front first,
        // then open the title once MainActivity has registered itself.
        val ctx = appContextRef.get() ?: return
        try {
            ctx.startActivity(
                Intent(ctx, MainActivity::class.java).addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                )
            )
            Handler(Looper.getMainLooper()).postDelayed({
                (activityRef.get() as? androidx.fragment.app.FragmentActivity)
                    ?.loadResult(url, apiName, name)
            }, 1500)
        } catch (e: Throwable) {
            logError(e)
        }
    }
}

/**
 * Foreground service that keeps the LanSync HTTP server reachable while
 * the UI is closed (started from MainActivity). Without it, closing the
 * app on the TV box killed the listening socket and the phone could find
 * the device once, then fail to connect afterwards.
 */
class LanSyncService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        LanSyncServer.startWithContext(applicationContext)
        val channelId = "lan_sync_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(channelId, "Bağlı cihazlar", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val notif = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("BigBullApp")
            .setContentText("Aynı ağdaki cihaz bağlantısı açık (${LanSync.localIpAddress() ?: ""}:$LAN_SYNC_PORT)")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notif)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    companion object {
        const val NOTIFICATION_ID = 8899
    }
}

/** Playback remote row: prev-episode, seek back, play/pause toggle, seek forward, next-episode. */
private fun remoteControlsRow(
    activity: Activity,
    peerProvider: () -> String?,
    onStatus: (String) -> Unit,
): LinearLayout {
    val row = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER
    }
    fun addButton(icon: Int, description: String, command: String) {
        val button = ImageButton(activity).apply {
            setImageResource(icon)
            contentDescription = description
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            setOnClickListener {
                val peer = peerProvider()
                if (peer.isNullOrBlank()) {
                    onStatus("Önce cihaz bağla")
                    return@setOnClickListener
                }
                onStatus("Gönderiliyor…")
                CoroutineScope(Dispatchers.IO).launch {
                    val status = LanSync.sendControl(peer, command)
                    val text = LanSync.statusText(status)
                    activity.runOnUiThread { onStatus(text) }
                }
            }
        }
        row.addView(button)
    }
    addButton(android.R.drawable.ic_media_previous, "Önceki bölüm", "prev")
    addButton(android.R.drawable.ic_media_play, "Başlat / Duraklat", "toggle")
    addButton(android.R.drawable.ic_media_next, "Sonraki bölüm", "next")
    return row
}

/**
 * Seek bar with position polling for the linked device. Scrubbing sends a
 * seek_to command on release; polling updates position/duration and the
 * status text (skipped while the user is scrubbing). Cancel the returned
 * Job when the hosting dialog is dismissed.
 */
private fun createSeekBarWithPolling(
    activity: Activity,
    peerProvider: () -> String?,
    statusView: TextView,
): Pair<SeekBar, Job> {
    var scrubbing = false
    val seekBar = SeekBar(activity).apply {
        max = 1000
        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onStartTrackingTouch(bar: SeekBar) {
                scrubbing = true
            }

            override fun onStopTrackingTouch(bar: SeekBar) {
                scrubbing = false
                val peer = peerProvider()
                if (peer.isNullOrBlank()) return
                CoroutineScope(Dispatchers.IO).launch {
                    val status = LanSync.sendControl(peer, "seek_to", bar.progress.toLong())
                    activity.runOnUiThread { statusView.text = LanSync.statusText(status) }
                }
            }

            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    statusView.text = "Konum: ${LanSync.formatPlaybackTime(progress.toLong())}"
                }
            }
        })
    }
    val job = CoroutineScope(Dispatchers.IO).launch {
        while (isActive) {
            val peer = peerProvider()
            if (!peer.isNullOrBlank()) {
                val status = LanSync.playbackStatus(peer)
                activity.runOnUiThread {
                    if (!scrubbing && status != null && status.optBoolean("ok", false)) {
                        val duration = if (!status.isNull("durationMs") && status.has("durationMs")) {
                            status.optLong("durationMs")
                        } else 0L
                        val position = if (!status.isNull("positionMs") && status.has("positionMs")) {
                            status.optLong("positionMs")
                        } else 0L
                        if (duration > 0) {
                            seekBar.max = duration.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                            seekBar.progress = position.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                        }
                        statusView.text = LanSync.statusText(status)
                    }
                }
            }
            delay(2000)
        }
    }
    return seekBar to job
}

/** Remote-control dialog shown after sending a title to the peer device. */
fun showRemoteDialog(activity: Activity, peerIp: String) {
    val padding = (16 * activity.resources.displayMetrics.density).toInt()
    val layout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding, padding, 0)
    }
    val status = TextView(activity).apply {
        text = "Durum alınıyor…"
        gravity = Gravity.CENTER
    }
    layout.addView(status)
    val (seekBar, pollingJob) = createSeekBarWithPolling(activity, { peerIp }, status)
    layout.addView(seekBar)
    layout.addView(remoteControlsRow(activity, { peerIp }) { status.text = it })

    val dialog = AlertDialog.Builder(activity)
        .setTitle(activity.getString(R.string.lan_devices_title))
        .setView(layout)
        .setNegativeButton(android.R.string.cancel, null)
        .show()
    dialog.setOnDismissListener { pollingJob.cancel() }
}

/** Connection dialog shown from the top-left settings menu. */
fun showDeviceLinkDialog(activity: Activity) {
    val padding = (16 * activity.resources.displayMetrics.density).toInt()
    val layout = LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(padding, padding, padding, 0)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }

    val ownText = TextView(activity).apply {
        text = "${activity.getString(R.string.lan_this_device)}: ${LanSync.deviceName()}" +
            "\n${LanSync.localIpAddress() ?: "-"}:$LAN_SYNC_PORT"
    }
    layout.addView(ownText)

    val ipEdit = EditText(activity).apply {
        hint = "192.168.1.x"
        setText(LanSync.peerIp() ?: "")
        setSingleLine(true)
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
    }
    layout.addView(ipEdit)

    val status = TextView(activity)
    layout.addView(status)

    fun setStatus(text: String) {
        activity.runOnUiThread { status.text = text }
    }

    // Time bar for the linked device's playback (polling + scrub to seek)
    val (seekBar, pollingJob) = createSeekBarWithPolling(activity, {
        ipEdit.text?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: LanSync.peerIp()
    }, status)
    layout.addView(seekBar)

    val buttons = LinearLayout(activity).apply {
        orientation = LinearLayout.HORIZONTAL
    }
    val findButton = Button(activity).apply { text = activity.getString(R.string.lan_find_device) }
    val connectButton = Button(activity).apply { text = activity.getString(R.string.lan_connect) }
    // Icon-only sync button (label kept as content description)
    val syncButton = ImageButton(activity).apply {
        setImageResource(R.drawable.ic_baseline_autorenew_24)
        contentDescription = activity.getString(R.string.lan_sync_library)
    }
    buttons.addView(findButton)
    buttons.addView(connectButton)
    buttons.addView(syncButton)
    layout.addView(buttons)

    // Remote playback controls for the linked device
    layout.addView(
        remoteControlsRow(activity, {
            ipEdit.text?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: LanSync.peerIp()
        }) { status.text = it }
    )

    findButton.setOnClickListener {
        setStatus("Cihaz aranıyor…")
        CoroutineScope(Dispatchers.IO).launch {
            val found = LanSync.discoverPeer()
            activity.runOnUiThread {
                if (found != null) {
                    ipEdit.setText(found.first)
                    status.text = "Bulundu: ${found.second} (${found.first})"
                } else {
                    status.text = "Cihaz bulunamadı (aynı ağda olmalılar)"
                }
            }
        }
    }
    connectButton.setOnClickListener {
        val ip = ipEdit.text?.toString()?.trim().orEmpty()
        if (ip.isBlank()) {
            status.text = "Önce IP gir ya da Cihazı Bul'a dokun"
            return@setOnClickListener
        }
        setStatus("Bağlanılıyor…")
        CoroutineScope(Dispatchers.IO).launch {
            val info = LanSync.ping(ip)
            if (info != null && info.optBoolean("ok", false)) {
                LanSync.savePeerIp(ip)
                activity.runOnUiThread {
                    status.text = "Bağlandı: ${info.optString("name")} ($ip)"
                }
                return@launch
            }
            // Saved/typed IP did not answer (e.g. DHCP changed it): rediscover once
            val found = LanSync.discoverPeer()
            val retryInfo = found?.let { LanSync.ping(it.first) }
            activity.runOnUiThread {
                if (found != null && retryInfo != null && retryInfo.optBoolean("ok", false)) {
                    ipEdit.setText(found.first)
                    LanSync.savePeerIp(found.first)
                    status.text = "Bağlandı (otomatik bulundu): ${retryInfo.optString("name")} (${found.first})"
                } else {
                    status.text = "Bağlanılamadı — box'ta uygulamayı açıp tekrar dene"
                }
            }
        }
    }
    syncButton.setOnClickListener {
        val ip = ipEdit.text?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: LanSync.peerIp()
        if (ip == null) {
            status.text = "Önce bir cihaz bağla"
            return@setOnClickListener
        }
        setStatus("Senkronize ediliyor…")
        CoroutineScope(Dispatchers.IO).launch {
            val result = LanSync.syncWithPeer(ip, activity as? FragmentActivity)
            activity.runOnUiThread {
                status.text = result
                showToast(activity, result, Toast.LENGTH_LONG)
            }
        }
    }

    val dialog = AlertDialog.Builder(activity)
        .setTitle(activity.getString(R.string.lan_devices_title))
        .setView(layout)
        .setNegativeButton(android.R.string.cancel, null)
        .show()
    dialog.setOnDismissListener { pollingJob.cancel() }
}
