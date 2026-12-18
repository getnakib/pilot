package host.nakib.pilot

import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.URLEncoder
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit

class ApiException(
    val status: Int,
    val code: String,
    message: String,
    val retryAfterSeconds: Long? = null,
) : Exception(message)

data class Machine(
    val id: String,
    val name: String,
    val state: String,
    val runStartedAtMs: Long?,
    val cooldownUntilMs: Long?,
    val maxRunMinutes: Int?,
    val autoSuspendSeconds: Int?,
    val free: Boolean,
    val vcpus: Int,
    val memMiB: Int,
    val diskGiB: Int,
    val updatedAtMs: Long?,
    val autoSuspendedAtMs: Long? = null,
)

data class Usage(
    val machines: Int,
    val maxMachines: Int,
    val snapshots: Int,
    val maxSnapshots: Int,
    val allocatedDiskGiB: Int,
    val egressGiB: Double,
    val runningHours: Double,
    val periodStartMs: Long?,
    val periodEndMs: Long?,
    val startsUsed: Int,
    val startsMax: Int,
    val tier: String,
)

data class MetricSample(
    val tsMs: Long,
    val cpuPct: Double,
    val memUsed: Long,
    val memTotal: Long,
    val diskUsed: Long?,
    val diskTotal: Long,
)

data class Metrics(
    val samples: List<MetricSample>,
    val diskUsedBytes: Long?,
    val diskSizeBytes: Long?,
)

data class ContainerInfo(
    val id: String,
    val name: String,
    val image: String,
    val state: String,
    val status: String,
    val ports: String,
)

data class PortInfo(
    val port: Int,
    val name: String,
    val url: String,
    val access: String,
    val protocol: String,
)

data class FileEntryInfo(
    val name: String,
    val type: String,
    val size: Long,
    val modTimeMs: Long?,
)

data class ProcessInfo(
    val pid: Int,
    val cpuPercent: Double,
    val memPercent: Double,
    val elapsedSeconds: Long,
    val command: String,
)

data class SnapshotInfo(
    val id: String,
    val name: String,
    val status: String,
    val createdAtMs: Long?,
    val dataSizeBytes: Long?,
)

data class ExecResult(val stdout: String, val stderr: String, val exitCode: Int)

fun parseTimeMs(value: String?): Long? {
    if (value.isNullOrBlank() || value == "null") return null
    return try {
        Instant.parse(value).toEpochMilli()
    } catch (e: Exception) {
        try {
            // Fractional seconds with >3 digits or offsets.
            java.time.OffsetDateTime.parse(value).toInstant().toEpochMilli()
        } catch (e2: Exception) {
            null
        }
    }
}

private fun JSONObject.optStringOrNull(key: String): String? =
    if (has(key) && !isNull(key)) optString(key).ifBlank { null } else null

private fun JSONObject.optLongOrNull(key: String): Long? =
    if (has(key) && !isNull(key)) optLong(key) else null

private fun JSONObject.optIntOrNull(key: String): Int? =
    if (has(key) && !isNull(key)) optInt(key) else null

class Api(private val apiKey: String) {
    private val client = sharedClient

    private fun request(
        method: String,
        path: String,
        body: RequestBody? = null,
        idempotency: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
    ): Request {
        val builder = Request.Builder()
            .url(BASE + path)
            .header("X-API-Key", apiKey)
            .header("Accept", "application/json")
            .header("User-Agent", "Pilot/0.1.3")
        if (idempotency) builder.header("Idempotency-Key", "pilot-" + UUID.randomUUID())
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }
        when (method) {
            "GET" -> builder.get()
            "DELETE" -> if (body != null) builder.delete(body) else builder.delete()
            else -> builder.method(method, body ?: EMPTY_JSON)
        }
        return builder.build()
    }

    private fun executeJson(req: Request): JSONObject {
        client.newCall(req).execute().use { resp ->
            val text = resp.body?.string() ?: ""
            if (!resp.isSuccessful) throw errorFrom(resp.code, text, resp.header("Retry-After"))
            if (text.isBlank()) return JSONObject()
            return try {
                JSONObject(text)
            } catch (e: Exception) {
                JSONObject().put("raw", text)
            }
        }
    }

    private fun errorFrom(status: Int, text: String, retryAfterHeader: String? = null): ApiException {
        var code = "http_$status"
        var message = "HTTP $status"
        var retryAfter = retryAfterHeader?.toLongOrNull()
        try {
            val root = JSONObject(text)
            val err = root.optJSONObject("error")
            if (err != null) {
                code = err.optString("code", code)
                message = err.optString("message", message)
                if (err.has("retryAfterSeconds") && !err.isNull("retryAfterSeconds")) {
                    retryAfter = err.optLong("retryAfterSeconds")
                }
            }
            if (root.has("retryAfterSeconds") && !root.isNull("retryAfterSeconds")) {
                retryAfter = root.optLong("retryAfterSeconds")
            }
        } catch (e: Exception) {
            if (text.isNotBlank()) message = text.take(200)
        }
        return ApiException(status, code, message, retryAfter)
    }

    private fun jsonBody(obj: JSONObject): RequestBody =
        obj.toString().toRequestBody(JSON_MEDIA)

    // ---- Machines ----
    fun listMachines(): List<Machine> {
        val root = executeJson(request("GET", "/v1/machines"))
        val arr = root.optJSONArray("machines") ?: JSONArray()
        return (0 until arr.length()).map { parseMachine(arr.getJSONObject(it)) }
    }

    fun getMachine(id: String): Machine =
        parseMachine(executeJson(request("GET", "/v1/machines/$id")))

    private fun parseMachine(o: JSONObject): Machine {
        val spec = o.optJSONObject("spec") ?: JSONObject()
        return Machine(
            id = o.optString("id"),
            name = o.optString("name"),
            state = o.optString("state"),
            runStartedAtMs = parseTimeMs(o.optStringOrNull("runStartedAt")),
            cooldownUntilMs = parseTimeMs(o.optStringOrNull("cooldownUntil")),
            maxRunMinutes = o.optIntOrNull("maxRunMinutes"),
            autoSuspendSeconds = o.optIntOrNull("autoSuspendAfterSeconds"),
            free = o.optBoolean("free", false),
            vcpus = spec.optInt("vcpus", o.optInt("vcpus", 0)),
            memMiB = spec.optInt("memMiB", o.optInt("memMiB", 0)),
            diskGiB = spec.optInt("persistentDiskGiB", 0),
            updatedAtMs = parseTimeMs(o.optStringOrNull("updatedAt")),
            autoSuspendedAtMs = parseTimeMs(o.optStringOrNull("autoSuspendedAt")),
        )
    }

    fun lifecycle(id: String, action: String, body: JSONObject = JSONObject()) {
        // start | stop | suspend | resume
        executeJson(request("POST", "/v1/machines/$id/$action", jsonBody(body), idempotency = true))
    }

    fun patchAutoSuspend(id: String, seconds: Int) {
        val body = JSONObject().put("autoSuspendAfterSeconds", seconds)
        executeJson(request("PATCH", "/v1/machines/$id", jsonBody(body), idempotency = true))
    }

    fun renewActivityLease(id: String, leaseId: String = "pilot-schedule") {
        val body = JSONObject().put("ttlSeconds", 3600)
        executeJson(request("PUT", "/v1/machines/$id/activity-leases/$leaseId", jsonBody(body)))
    }

    // ---- Usage / metrics / logs ----
    fun usage(): Usage {
        val root = executeJson(request("GET", "/v1/usage"))
        val limits = root.optJSONObject("limits") ?: JSONObject()
        val cost = root.optJSONObject("cost") ?: JSONObject()
        var startsUsed = 0
        var startsMax = 100
        val windows = cost.optJSONObject("starts")?.optJSONArray("windows")
        if (windows != null) {
            for (i in 0 until windows.length()) {
                val w = windows.getJSONObject(i)
                if (w.optString("window") == "day") {
                    startsUsed = w.optInt("used", 0)
                    startsMax = w.optInt("max", w.optInt("included", 100))
                }
            }
        }
        return Usage(
            machines = root.optInt("machines", 0),
            maxMachines = limits.optInt("maxMachines", 1),
            snapshots = root.optInt("snapshots", 0),
            maxSnapshots = limits.optInt("maxSnapshots", 5),
            allocatedDiskGiB = root.optInt("allocatedDiskGiB", cost.optInt("allocatedDiskGiB", 0)),
            egressGiB = cost.optDouble("egressGiB", 0.0),
            runningHours = cost.optDouble("freeSandboxHours", 0.0),
            periodStartMs = parseTimeMs(cost.optStringOrNull("periodStart")),
            periodEndMs = parseTimeMs(cost.optStringOrNull("periodEnd")),
            startsUsed = startsUsed,
            startsMax = startsMax,
            tier = root.optJSONObject("org")?.optString("tier", "") ?: "",
        )
    }

    fun metrics(id: String, sinceMs: Long): Metrics {
        val since = Instant.ofEpochMilli(sinceMs).toString()
        val root = executeJson(
            request("GET", "/v1/machines/$id/metrics?since=" + URLEncoder.encode(since, "UTF-8"))
        )
        val arr = root.optJSONArray("metrics") ?: JSONArray()
        val samples = (0 until arr.length()).map { i ->
            val s = arr.getJSONObject(i)
            MetricSample(
                tsMs = parseTimeMs(s.optStringOrNull("timestamp")) ?: 0L,
                cpuPct = s.optDouble("cpuUsedPct", 0.0),
                memUsed = s.optLong("memUsed", 0),
                memTotal = s.optLong("memTotal", 0),
                diskUsed = s.optLongOrNull("diskUsed"),
                diskTotal = s.optLong("diskTotal", 0),
            )
        }
        var diskUsed: Long? = samples.lastOrNull()?.diskUsed
        var diskSize: Long? = samples.lastOrNull()?.diskTotal?.takeIf { it > 0 }
        val disk = root.optJSONObject("disk")
        val filesystems = disk?.optJSONArray("filesystems")
        if (filesystems != null) {
            for (i in 0 until filesystems.length()) {
                val fs = filesystems.getJSONObject(i)
                if (fs.optString("mount") == "/data") {
                    diskUsed = fs.optLongOrNull("usedBytes") ?: diskUsed
                    diskSize = fs.optLongOrNull("sizeBytes") ?: diskSize
                }
            }
        }
        return Metrics(samples, diskUsed, diskSize)
    }

    fun logs(id: String, tail: Int = 300): Pair<String, List<String>> {
        val root = executeJson(request("GET", "/v1/machines/$id/logs?tail=$tail"))
        val console = root.optString("console", "")
        val ops = root.optJSONArray("operations") ?: JSONArray()
        val opLines = (0 until ops.length()).map { i ->
            val op = ops.getJSONObject(i)
            val kind = op.optString("kind", op.optString("type", "operation"))
            val state = op.optString("state", "")
            val at = op.optString("createdAt", op.optString("startedAt", ""))
            val err = op.optJSONObject("error")?.optString("message", "") ?: ""
            listOf(at, kind, state, err).filter { it.isNotBlank() }.joinToString(" · ")
        }
        return console to opLines
    }

    // ---- Exec / containers / processes ----
    fun exec(id: String, cmd: String, timeoutSeconds: Int = 60): ExecResult {
        val body = JSONObject().put("cmd", cmd).put("timeoutSeconds", timeoutSeconds)
        val root = executeJson(request("POST", "/v1/machines/$id/exec", jsonBody(body)))
        return ExecResult(
            stdout = root.optString("stdout", ""),
            stderr = root.optString("stderr", ""),
            exitCode = root.optInt("exitCode", -1),
        )
    }

    fun containers(id: String): List<ContainerInfo> {
        val cmd = "docker ps -a --format '{{.ID}}\\t{{.Names}}\\t{{.Image}}\\t{{.State}}\\t{{.Status}}\\t{{.Ports}}' 2>/dev/null || true"
        val result = exec(id, cmd, 30)
        return result.stdout.lines().filter { it.isNotBlank() }.map { line ->
            val p = line.split("\t")
            ContainerInfo(
                id = p.getOrElse(0) { "" },
                name = p.getOrElse(1) { "" },
                image = p.getOrElse(2) { "" },
                state = p.getOrElse(3) { "" },
                status = p.getOrElse(4) { "" },
                ports = p.getOrElse(5) { "" },
            )
        }
    }

    fun processes(id: String): List<ProcessInfo> {
        val root = executeJson(request("GET", "/v1/machines/$id/processes"))
        val arr = root.optJSONArray("processes") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val p = arr.getJSONObject(i)
            ProcessInfo(
                pid = p.optInt("pid", 0),
                cpuPercent = p.optDouble("cpuPercent", 0.0),
                memPercent = p.optDouble("memPercent", 0.0),
                elapsedSeconds = p.optLong("elapsedSeconds", 0),
                command = p.optString("command", ""),
            )
        }.sortedByDescending { it.cpuPercent }
    }

    // ---- Ports ----
    fun ports(id: String): List<PortInfo> {
        val root = executeJson(request("GET", "/v1/machines/$id/ports"))
        val arr = root.optJSONArray("ports") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val p = arr.getJSONObject(i)
            PortInfo(
                port = p.optInt("port", 0),
                name = p.optString("name", ""),
                url = p.optString("url", ""),
                access = p.optString("access", "public"),
                protocol = p.optString("protocol", "http"),
            )
        }
    }

    fun publishPort(id: String, port: Int, name: String, privateAccess: Boolean): PortInfo {
        val body = JSONObject().put("port", port)
            .put("access", if (privateAccess) "private" else "public")
        if (name.isNotBlank()) body.put("name", name)
        val p = executeJson(request("POST", "/v1/machines/$id/ports", jsonBody(body)))
        return PortInfo(
            port = p.optInt("port", port),
            name = p.optString("name", ""),
            url = p.optString("tokenUrl", p.optString("url", "")),
            access = p.optString("access", "public"),
            protocol = p.optString("protocol", "http"),
        )
    }

    fun unpublishPort(id: String, port: Int) {
        executeJson(request("DELETE", "/v1/machines/$id/ports/$port"))
    }

    // ---- Files ----
    fun listFiles(id: String, path: String): List<FileEntryInfo> {
        val root = executeJson(
            request("GET", "/v1/machines/$id/files?path=" + URLEncoder.encode(path, "UTF-8"))
        )
        val arr = root.optJSONArray("entries") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val e = arr.getJSONObject(i)
            FileEntryInfo(
                name = e.optString("name", ""),
                type = e.optString("type", "file"),
                size = e.optLong("size", 0),
                modTimeMs = parseTimeMs(e.optStringOrNull("modTime")),
            )
        }
    }

    fun readTextFile(id: String, path: String): Pair<String, Boolean> {
        val root = executeJson(
            request("GET", "/v1/machines/$id/files?path=" + URLEncoder.encode(path, "UTF-8"))
        )
        return root.optString("content", "") to root.optBoolean("binary", false)
    }

    fun uploadFile(id: String, path: String, input: InputStream, length: Long) {
        val body = object : RequestBody() {
            override fun contentType() = "application/octet-stream".toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: okio.BufferedSink) {
                input.use { stream ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        sink.write(buffer, 0, read)
                    }
                }
            }
        }
        executeJson(
            request(
                "PUT",
                "/v1/machines/$id/files?path=" + URLEncoder.encode(path, "UTF-8") + "&parents=true",
                body,
            )
        )
    }

    fun downloadFile(id: String, path: String, dest: File) {
        val req = request(
            "GET",
            "/v1/machines/$id/files/content?path=" + URLEncoder.encode(path, "UTF-8"),
        )
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw errorFrom(resp.code, resp.body?.string() ?: "", resp.header("Retry-After"))
            }
            val body = resp.body ?: throw ApiException(resp.code, "empty", "Empty response")
            dest.outputStream().use { out -> body.byteStream().copyTo(out) }
        }
    }

    // ---- Snapshots ----
    fun snapshots(): List<SnapshotInfo> {
        val root = executeJson(request("GET", "/v1/snapshots"))
        val arr = root.optJSONArray("snapshots") ?: JSONArray()
        return (0 until arr.length()).map { i ->
            val s = arr.getJSONObject(i)
            SnapshotInfo(
                id = s.optString("id", ""),
                name = s.optString("name", ""),
                status = s.optString("status", ""),
                createdAtMs = parseTimeMs(s.optStringOrNull("createdAt")),
                dataSizeBytes = s.optLongOrNull("dataSizeBytes"),
            )
        }
    }

    fun createSnapshot(machineId: String, name: String) {
        val body = JSONObject().put("name", name)
        executeJson(
            request("POST", "/v1/machines/$machineId/snapshots", jsonBody(body), idempotency = true)
        )
    }

    fun deleteSnapshot(snapshotId: String) {
        executeJson(
            request(
                "DELETE", "/v1/snapshots/$snapshotId",
                idempotency = true,
                extraHeaders = mapOf("X-Confirm-Delete" to snapshotId),
            )
        )
    }

    fun restoreSnapshot(machineId: String, snapshotId: String) {
        val body = JSONObject().put("snapshotId", snapshotId)
        executeJson(
            request("POST", "/v1/machines/$machineId/restore", jsonBody(body), idempotency = true)
        )
    }

    companion object {
        private val sharedClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .writeTimeout(120, TimeUnit.SECONDS)
            .build()
        private const val BASE = "https://api.instabox.sh"
        private val JSON_MEDIA = "application/json; charset=utf-8".toMediaType()
        private val EMPTY_JSON = "{}".toRequestBody(JSON_MEDIA)
    }
}
