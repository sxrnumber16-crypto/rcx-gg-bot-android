package com.salman.rcxggbot

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Owns the engine's JSON state files inside app-private storage.
 * The bundled copies (the JSON files in the python source folder) are Chaquopy *source* assets;
 * the engine writes to the writable copies managed here (seeded on first run
 * from the same content, so a fresh install starts from the zip's state).
 */
object StateFiles {

    val STATE_JSONS = listOf(
        "accounts.json", "token_cache.json", "devices.json",
        "clan_history.json", "clan_state.json", "glory.json"
    )

    private val DEFAULTS: Map<String, String> = mapOf(
        "accounts.json" to "[]",
        "token_cache.json" to "{}",
        "devices.json" to "{}",
        "clan_history.json" to "{}",
        "clan_state.json" to "[]",
        "glory.json" to "{\"glory\": 0}"
    )

    /** First run: copy any bundled state JSON shipped inside the Python
     *  package (extracted by Chaquopy next to the .py files) into the
     *  writable state dir; fall back to empty defaults. Never overwrites. */
    fun seedIfNeeded(context: Context, dir: File) {
        dir.mkdirs()
        File(dir, "teams").mkdirs()
        File(dir, "templates").mkdirs()
        File(dir, "assets").mkdirs()
        val bundled = findBundledStateDir(context)
        for (name in STATE_JSONS) {
            val target = File(dir, name)
            if (target.exists()) continue
            val src = bundled?.let { File(it, name) }
            try {
                if (src != null && src.exists()) src.copyTo(target)
                else target.writeText(DEFAULTS[name] ?: "{}")
            } catch (t: Throwable) {
                try { target.writeText(DEFAULTS[name] ?: "{}") } catch (_: Throwable) {}
            }
        }
    }

    /** Chaquopy extracts python sources under filesDir/chaquopy/... — walk a
     *  shallow tree looking for the folder that contains accounts.json. */
    private fun findBundledStateDir(context: Context): File? {
        val roots = listOf(
            File(context.filesDir, "chaquopy"),
            context.filesDir
        )
        for (root in roots) {
            if (!root.exists()) continue
            val found = root.walkTopDown().maxDepth(6)
                .firstOrNull { it.isDirectory && File(it, "rcx_runner.py").exists() }
            if (found != null) return found
        }
        return null
    }

    /** Export every state file (6 JSONs + the teams folder JSONs) as one ZIP. */
    fun exportZip(context: Context, out: OutputStream): Result<Int> = runCatching {
        val dir = PythonBridge.stateDir(context)
        var count = 0
        ZipOutputStream(out.buffered()).use { zip ->
            fun add(file: File, entryName: String) {
                if (!file.exists()) return
                zip.putNextEntry(ZipEntry(entryName))
                file.inputStream().use { it.copyTo(zip) }
                zip.closeEntry()
                count++
            }
            for (name in STATE_JSONS) add(File(dir, name), name)
            File(dir, "teams").listFiles()?.forEach { add(it, "teams/${it.name}") }
        }
        count
    }

    /** Import a ZIP produced by exportZip. Only whitelisted entries are
     *  written, with path traversal stripped. Returns files restored. */
    fun importZip(context: Context, input: InputStream): Result<Int> = runCatching {
        val dir = PythonBridge.stateDir(context)
        var count = 0
        ZipInputStream(input.buffered()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val name = entry.name.replace("\\", "/").substringAfterLast("../")
                val target: File? = when {
                    name in STATE_JSONS -> File(dir, name)
                    name.startsWith("teams/") && name.endsWith(".json") ->
                        File(File(dir, "teams").apply { mkdirs() }, File(name).name)
                    else -> null
                }
                if (target != null && !entry.isDirectory) {
                    target.outputStream().use { zip.copyTo(it) }
                    count++
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        count
    }

    /** Parse the first guild id found in saved accounts/teams, for defaults. */
    fun savedClanId(context: Context): String {
        val dir = PythonBridge.stateDir(context)
        try {
            val acc = File(dir, "accounts.json")
            if (acc.exists()) {
                val arr = JSONArray(acc.readText())
                for (i in 0 until arr.length()) {
                    val cid = arr.optJSONObject(i)?.optString("clan_id")?.trim().orEmpty()
                    if (cid.isNotEmpty() && cid != "0") return cid
                }
            }
            File(dir, "teams").listFiles()?.forEach { f ->
                val cid = JSONObject(f.readText()).optString("clan_id").trim()
                if (cid.isNotEmpty() && cid != "0") return cid
            }
        } catch (_: Throwable) { }
        return ""
    }
}
