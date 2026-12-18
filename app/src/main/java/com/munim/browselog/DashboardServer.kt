package com.munim.browselog

import android.content.Context
import android.provider.MediaStore
import android.util.Log
import java.io.BufferedOutputStream
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.ServerSocket
import java.net.Socket
import java.nio.charset.StandardCharsets

/**
 * A tiny HTTP server for the LAN dashboard. No library: a plain ServerSocket loop is enough
 * for one or two browsers on the same WiFi reading a handful of JSON endpoints, and it keeps
 * this project dependency-free like the rest of Browse Log.
 *
 * Binds to all interfaces (0.0.0.0) so a PC or another phone on the same WiFi can open
 * http://<this phone's LAN IP>:8090/ and see the dashboard. Nothing here is reachable from
 * outside that network (no port forwarding, no internet exposure).
 */
class DashboardServer(private val ctx: Context, private val port: Int = 8090) {

    @Volatile private var running = false
    private var server: ServerSocket? = null
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread {
            try {
                val s = ServerSocket(port)
                server = s
                while (running) {
                    try {
                        val client = s.accept()
                        Thread { handle(client) }.start()
                    } catch (e: Exception) {
                        if (running) Log.w("DashboardServer", "accept failed", e)
                    }
                }
            } catch (e: Exception) {
                Log.e("DashboardServer", "could not start on port $port", e)
                running = false
            }
        }
        thread?.isDaemon = true
        thread?.start()
    }

    fun stop() {
        running = false
        try {
            server?.close()
        } catch (e: Exception) {
        }
        server = null
    }

    fun isRunning() = running

    private fun handle(client: Socket) {
        client.use { sock ->
            try {
                sock.soTimeout = 10000
                val reader = BufferedReader(InputStreamReader(sock.getInputStream(), StandardCharsets.UTF_8))
                val requestLine = reader.readLine() ?: return
                // Drain the rest of the request headers; we don't need them.
                while (true) {
                    val line = reader.readLine() ?: break
                    if (line.isEmpty()) break
                }
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val fullPath = parts[1]
                val path = fullPath.substringBefore('?')
                val query = if (fullPath.contains('?')) fullPath.substringAfter('?') else ""
                val out = BufferedOutputStream(sock.getOutputStream())
                route(path, query, out)
                out.flush()
            } catch (e: Exception) {
                Log.w("DashboardServer", "request failed", e)
            }
        }
    }

    private fun route(path: String, query: String, out: BufferedOutputStream) {
        when {
            path == "/" -> writeHtml(out, Dashboard.PAGE)
            path == "/api/notifications" -> writeJson(out, wrap(EventsDb.get(ctx).notifications()) { n ->
                val o = org.json.JSONObject()
                o.put("id", n.id); o.put("time", n.time); o.put("app", n.app)
                o.put("title", n.title ?: ""); o.put("text", n.text ?: "")
                o
            })
            path == "/api/screentext" -> writeJson(out, wrap(EventsDb.get(ctx).screenText()) { s ->
                val o = org.json.JSONObject()
                o.put("id", s.id); o.put("time", s.time); o.put("app", s.app); o.put("text", s.text)
                o
            })
            path == "/api/calls" -> writeJson(out, SystemLogs.callLog(ctx).toString())
            path == "/api/sms" -> writeJson(out, SystemLogs.sms(ctx).toString())
            path == "/api/contacts" -> writeJson(out, SystemLogs.contacts(ctx).toString())
            path == "/api/photos" -> writeJson(out, SystemLogs.photos(ctx).toString())
            path == "/api/location" -> writeJson(out, SystemLogs.location(ctx).toString())
            path.startsWith("/api/photo/") -> servePhoto(path.removePrefix("/api/photo/"), query, out)
            else -> writeNotFound(out)
        }
    }

    /** Wraps a plain list into the same { "items": [...], "error": null } shape SystemLogs uses. */
    private fun <T> wrap(list: List<T>, toJson: (T) -> org.json.JSONObject): String {
        val a = org.json.JSONArray()
        for (item in list) a.put(toJson(item))
        val o = org.json.JSONObject()
        o.put("items", a)
        o.put("error", null as Any?)
        return o.toString()
    }

    private fun servePhoto(idStr: String, query: String, out: BufferedOutputStream) {
        val id = idStr.toLongOrNull()
        if (id == null) {
            writeNotFound(out)
            return
        }
        val download = query.split('&').any { it == "dl=1" }
        try {
            val uri = android.content.ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
            val name = ctx.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media.DISPLAY_NAME), "${MediaStore.Images.Media._ID} = ?",
                arrayOf(id.toString()), null
            )?.use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: "$id.jpg"
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                val bytes = input.readBytes()
                val disposition = if (download) "Content-Disposition: attachment; filename=\"$name\"\r\n" else ""
                val header = "HTTP/1.1 200 OK\r\nContent-Type: image/jpeg\r\n$disposition" +
                    "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
                out.write(header.toByteArray(StandardCharsets.UTF_8))
                out.write(bytes)
            } ?: writeNotFound(out)
        } catch (e: Exception) {
            writeNotFound(out)
        }
    }

    private fun writeJson(out: BufferedOutputStream, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 200 OK\r\nContent-Type: application/json; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
    }

    private fun writeHtml(out: BufferedOutputStream, body: String) {
        val bytes = body.toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(bytes)
    }

    private fun writeNotFound(out: BufferedOutputStream) {
        val body = "not found".toByteArray(StandardCharsets.UTF_8)
        val header = "HTTP/1.1 404 Not Found\r\nContent-Type: text/plain\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
        out.write(header.toByteArray(StandardCharsets.UTF_8))
        out.write(body)
    }
}
