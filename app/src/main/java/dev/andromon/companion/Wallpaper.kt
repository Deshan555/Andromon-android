// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 The Andromon authors

package dev.andromon.companion

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.util.Base64
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.FileInputStream

/**
 * The phone's wallpaper, for Andromon's Wallpapers & tones page: read the home and lock screen
 * pictures (to show and save them on the computer), and set a picture from the computer.
 * Reading needs "All files access" on Android 13 and newer (READ_EXTERNAL_STORAGE before), which
 * Andromon grants over adb; setting needs SET_WALLPAPER, an ordinary permission.
 * Pictures travel as base64; the PC keeps them under 15 MB.
 */
internal class Wallpaper(private val ctx: Context) {

    private val wm = WallpaperManager.getInstance(ctx)

    fun call(method: String, p: JSONObject): Any = when (method) {
        "wallpaper.info" -> info()
        "wallpaper.get" -> get(p.optString("which", "home"))
        "wallpaper.set" -> set(p.getString("data"), p.optString("which", "both"))
        else -> throw IllegalArgumentException("Unknown method: $method")
    }

    private fun flagOf(which: String) = when (which) {
        "home" -> WallpaperManager.FLAG_SYSTEM
        "lock" -> WallpaperManager.FLAG_LOCK
        "both" -> WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK
        else -> throw IllegalArgumentException("which must be home, lock or both")
    }

    /** {canSet, live, liveName, lockSeparate}: what the page can offer before it reads any picture. */
    private fun info(): JSONObject {
        val live = try { wm.wallpaperInfo } catch (_: Exception) { null }
        val lockId = try { wm.getWallpaperId(WallpaperManager.FLAG_LOCK) } catch (_: Exception) { -1 }
        return JSONObject()
            .put("canSet", wm.isWallpaperSupported && wm.isSetWallpaperAllowed)
            .put("live", live != null)
            .put("liveName", live?.loadLabel(ctx.packageManager)?.toString() ?: "")
            .put("lockSeparate", lockId >= 0)
    }

    /**
     * {data, mime, sameAsHome, live}: the picture on the home or lock screen as it is stored. A lock screen
     * with no picture of its own shows the home one (sameAsHome). A live wallpaper has no picture (live).
     */
    private fun get(which: String): JSONObject {
        val flag = flagOf(which)
        val out = JSONObject().put("sameAsHome", false).put("live", false)
        try {
            if (which == "home" && wm.wallpaperInfo != null) {
                return out.put("live", true).put("liveName", wm.wallpaperInfo?.loadLabel(ctx.packageManager)?.toString() ?: "")
            }
            var pfd = wm.getWallpaperFile(flag)
            if (pfd == null && which == "lock") {
                out.put("sameAsHome", true)
                if (wm.wallpaperInfo != null) return out.put("live", true)
                pfd = wm.getWallpaperFile(WallpaperManager.FLAG_SYSTEM)
            }
            val bytes = pfd?.use { FileInputStream(it.fileDescriptor).use { s -> s.readBytes() } }
            if (bytes != null && bytes.isNotEmpty()) return out.put("data", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("mime", mimeOf(bytes))
            // No stored file: the phone's built-in wallpaper. Draw it into a picture.
            val d = wm.getBuiltInDrawable(if (out.getBoolean("sameAsHome")) WallpaperManager.FLAG_SYSTEM else flag)
                ?: wm.drawable ?: throw IllegalStateException("The phone didn't give out its wallpaper")
            val png = ByteArrayOutputStream().also { toBitmap(d).compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
            return out.put("data", Base64.encodeToString(png, Base64.NO_WRAP)).put("mime", "image/png").put("builtIn", true)
        } catch (e: SecurityException) {
            throw IllegalStateException("Android only shows the wallpaper to apps with “All files access”. Allow it for Andromon Companion in the phone's Settings › Apps › Special app access › All files access.")
        }
    }

    /** Sets a picture (base64 JPEG, PNG or WebP) as the home screen, lock screen or both. */
    private fun set(data: String, which: String): Boolean {
        val flags = flagOf(which)
        if (!wm.isWallpaperSupported || !wm.isSetWallpaperAllowed) throw IllegalStateException("This phone doesn't let apps change the wallpaper (a work profile or a setting may block it)")
        val bytes = try { Base64.decode(data, Base64.DEFAULT) } catch (_: IllegalArgumentException) { throw IllegalArgumentException("That picture can't be read") }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalArgumentException("That file isn't a picture the phone can show")
        ByteArrayInputStream(bytes).use { wm.setStream(it, null, true, flags) }
        return true
    }

    private fun mimeOf(b: ByteArray): String = when {
        b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "image/jpeg"
        b.size > 8 && b[0] == 0x89.toByte() && b[1] == 'P'.code.toByte() -> "image/png"
        b.size > 12 && String(b, 0, 4, Charsets.US_ASCII) == "RIFF" && String(b, 8, 4, Charsets.US_ASCII) == "WEBP" -> "image/webp"
        else -> "image/png"
    }

    private fun toBitmap(d: Drawable): Bitmap {
        if (d is BitmapDrawable && d.bitmap != null) return d.bitmap
        val w = d.intrinsicWidth.takeIf { it > 0 } ?: 1080
        val h = d.intrinsicHeight.takeIf { it > 0 } ?: 1920
        return Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).also { val c = Canvas(it); d.setBounds(0, 0, w, h); d.draw(c) }
    }
}
