package com.friday.ai

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Path
import android.graphics.Rect
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.BatteryManager
import android.os.Bundle
import android.os.Environment
import android.os.StatFs
import android.provider.AlarmClock
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.util.Base64
import android.view.Display
import android.view.WindowManager
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.URLEncoder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.coroutines.resume

class ToolResult(val text: String, val imageB64: String? = null)

/** Everything EVA can physically do on the phone. */
class PhoneTools(private val svc: EvaService) {
    private val nodes = HashMap<Int, AccessibilityNodeInfo>()
    private var shotScale = 1f

    private val screenTools = setOf("read_screen", "look_at_screen", "tap", "tap_xy", "long_press", "type_text", "scroll", "swipe")

    /** Buttons that need the user's OK before EVA taps them. */
    private val sensitive = Regex(
        "(?i)\\b(send|post|share|publish|delete|remove|uninstall|install|pay|payment|buy|order|purchase|checkout|call|transfer|bhej|bhejo|submit|upload|confirm|unfollow|block|report|log ?out|sign ?out|allow|erase|reset|format)\\b"
    )

    /** Tools that work without touching the screen (also fine while the phone is locked). */
    private val passive = setOf(
        "remember", "forget", "device_status", "read_notifications", "set_alarm", "set_timer",
        "set_volume", "flashlight", "find_contact", "list_apps", "confirm_with_user", "wait"
    )

    suspend fun execute(name: String, a: JSONObject): ToolResult {
        if (name !in passive) {
            if (svc.isLocked()) {
                return ToolResult("PHONE LOCKED hai. Android lock bypass nahi hota. User ko bolo 'phone unlock karo, phir dobara bolo' aur yahin ruk jao.")
            }
            svc.panel.closeNow()
        }
        if (name in screenTools) leaveFriday()
        return when (name) {
            "read_screen" -> ToolResult(readScreen())
            "look_at_screen" -> lookAtScreen()
            "tap" -> ToolResult(tap(a.optInt("element_id", -1)))
            "tap_xy" -> ToolResult(tapXY(a.optDouble("x", -1.0).toFloat(), a.optDouble("y", -1.0).toFloat(), a.optString("what")))
            "long_press" -> ToolResult(longPress(a.optInt("element_id", -1)))
            "type_text" -> ToolResult(typeText(a.optInt("element_id", 0), a.optString("text"), a.optBoolean("submit", false)))
            "scroll" -> ToolResult(scroll(a.optString("direction", "down"), a.optInt("element_id", 0)))
            "swipe" -> ToolResult(swipeDir(a.optString("finger_direction", "up")))
            "global_action" -> ToolResult(globalAction(a.optString("action")))
            "open_app" -> ToolResult(openApp(a.optString("name")))
            "list_apps" -> ToolResult(listApps(a.optString("filter", "")))
            "open_url" -> ToolResult(view(a.optString("url"), null))
            "browser_search" -> ToolResult(view("https://www.google.com/search?q=" + enc(a.optString("query")), null))
            "youtube_search" -> ToolResult(view("https://www.youtube.com/results?search_query=" + enc(a.optString("query")), null))
            "find_contact" -> ToolResult(findContact(a.optString("name")))
            "dial" -> ToolResult(start(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(a.optString("number")))), "Dialer khul gaya number ke saath. Call karne ke liye Call button tap karna hoga (user approve karega)."))
            "whatsapp_message" -> ToolResult(whatsapp(a.optString("phone"), a.optString("text")))
            "uninstall_app" -> ToolResult(uninstall(a.optString("name")))
            "set_volume" -> ToolResult(setVolume(a.optInt("level", 50), a.optString("stream", "media")))
            "flashlight" -> ToolResult(flashlight(a.optBoolean("on", true)))
            "open_settings" -> ToolResult(openSettings(a.optString("page", "main")))
            "open_camera" -> ToolResult(
                start(
                    Intent(if (a.optString("mode") == "video") MediaStore.INTENT_ACTION_VIDEO_CAMERA else MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
                    "Camera khul gaya."
                )
            )
            "set_alarm" -> ToolResult(
                start(
                    Intent(AlarmClock.ACTION_SET_ALARM)
                        .putExtra(AlarmClock.EXTRA_HOUR, a.optInt("hour"))
                        .putExtra(AlarmClock.EXTRA_MINUTES, a.optInt("minute"))
                        .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "EVA"))
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
                    "Alarm set: ${a.optInt("hour")}:${a.optInt("minute").toString().padStart(2, '0')}"
                )
            )
            "set_timer" -> ToolResult(
                start(
                    Intent(AlarmClock.ACTION_SET_TIMER)
                        .putExtra(AlarmClock.EXTRA_LENGTH, a.optInt("seconds", 60))
                        .putExtra(AlarmClock.EXTRA_MESSAGE, a.optString("label", "EVA"))
                        .putExtra(AlarmClock.EXTRA_SKIP_UI, true),
                    "Timer start: ${a.optInt("seconds", 60)} sec"
                )
            )
            "device_status" -> ToolResult(deviceStatus())
            "read_notifications" -> ToolResult(NotifService.recent(a.optInt("limit", 10)))
            "remember" -> {
                val f = a.optString("fact").trim()
                if (f.isNotEmpty()) Prefs.setMemories(svc, (Prefs.memories(svc) + f).distinct().takeLast(60))
                ToolResult("Yaad rakh liya: $f")
            }
            "forget" -> {
                val t = a.optString("text").lowercase()
                val before = Prefs.memories(svc)
                val after = before.filterNot { t.isNotEmpty() && it.lowercase().contains(t) }
                Prefs.setMemories(svc, after)
                ToolResult("${before.size - after.size} memory item hata diye.")
            }
            "confirm_with_user" -> ToolResult(if (svc.overlay.confirm(a.optString("question"))) "User said YES" else "User said NO")
            "wait" -> {
                delay(a.optInt("seconds", 2).coerceIn(1, 10) * 1000L)
                ToolResult("Waited.")
            }
            else -> ToolResult("Unknown tool: $name")
        }
    }

    // ------------------------------------------------------------ helpers

    fun screenSize(): Pair<Int, Int> = try {
        val b = (svc.getSystemService(Context.WINDOW_SERVICE) as WindowManager).maximumWindowMetrics.bounds
        b.width() to b.height()
    } catch (e: Exception) {
        val m = svc.resources.displayMetrics
        m.widthPixels to m.heightPixels
    }

    private suspend fun leaveFriday() {
        val act = MainActivity.current?.get() ?: return
        if (act.isResumedNow) {
            act.moveTaskToBack(true)
            delay(900)
        }
    }

    private suspend fun settle(ms: Long = 900) = delay(ms)

    private fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun clean(cs: CharSequence?): String = cs?.toString()?.replace('\n', ' ')?.trim()?.take(100) ?: ""

    private fun label(n: AccessibilityNodeInfo): String {
        val own = listOf(clean(n.text), clean(n.contentDescription), clean(n.hintText))
            .firstOrNull { it.isNotEmpty() }
        if (own != null) return own
        for (i in 0 until minOf(n.childCount, 5)) {
            val c = n.getChild(i) ?: continue
            val t = clean(c.text).ifEmpty { clean(c.contentDescription) }
            if (t.isNotEmpty()) return t
        }
        return n.viewIdResourceName?.substringAfter(":id/") ?: ""
    }

    /** Ask the user before anything risky. Returns true if allowed. */
    private suspend fun guard(what: String, pkg: String?): Boolean {
        val l = what.replace('_', ' ')
        val systemDialog = pkg != null && (pkg.contains("packageinstaller") || pkg.contains("permissioncontroller"))
        if (!systemDialog && !sensitive.containsMatchIn(l)) return true
        return svc.overlay.confirm("'${what.take(40)}' dabaun?")
    }

    private fun start(i: Intent, ok: String): String = try {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        svc.startActivity(i)
        ok
    } catch (e: Exception) {
        "Nahi khula: ${e.message}"
    }

    private suspend fun view(url: String, pkg: String?): String {
        val i = Intent(Intent.ACTION_VIEW, Uri.parse(url))
        if (pkg != null) i.setPackage(pkg)
        val r = start(i, "Opened $url")
        settle(1800)
        return r
    }

    // ------------------------------------------------------------ screen reading

    private fun readScreen(): String {
        nodes.clear()
        val roots = ArrayList<AccessibilityNodeInfo>()
        var skippedOwn = false
        try {
            for (w in svc.windows) {
                if (w.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD || w.type == AccessibilityWindowInfo.TYPE_ACCESSIBILITY_OVERLAY) continue
                val r = w.root ?: continue
                if (r.packageName?.toString() == svc.packageName) { skippedOwn = true; continue }
                roots.add(r)
            }
        } catch (_: Exception) {
        }
        if (roots.isEmpty()) {
            svc.rootInActiveWindow?.let { if (it.packageName?.toString() != svc.packageName) roots.add(it) }
        }
        if (roots.isEmpty()) {
            return if (skippedOwn) "Abhi EVA app hi screen par hai. Pehle open_app se zaroori app kholo."
            else "Screen read nahi hui. wait karke dobara try karo ya look_at_screen use karo."
        }
        val sb = StringBuilder()
        for (r in roots) {
            sb.append("== app: ").append(r.packageName).append(" ==\n")
            walk(r, sb, 0)
        }
        if (nodes.isEmpty()) sb.append("(koi readable element nahi — look_at_screen use karo)\n")
        return sb.toString().take(14000)
    }

    private fun walk(n: AccessibilityNodeInfo, sb: StringBuilder, depth: Int) {
        if (nodes.size >= 300 || depth > 45) return
        if (!n.isVisibleToUser) return
        val text = clean(n.text)
        val desc = clean(n.contentDescription)
        val hint = clean(n.hintText)
        val click = n.isClickable || n.isLongClickable
        if (text.isNotEmpty() || desc.isNotEmpty() || click || n.isEditable || n.isScrollable || n.isCheckable) {
            val id = nodes.size + 1
            nodes[id] = n
            sb.append('[').append(id).append("] ").append(n.className?.toString()?.substringAfterLast('.') ?: "View")
            if (n.isPassword) sb.append(" \"(password field)\"")
            else if (text.isNotEmpty()) sb.append(" \"").append(text).append('"')
            if (desc.isNotEmpty() && desc != text) sb.append(" desc=\"").append(desc).append('"')
            if (hint.isNotEmpty() && hint != text) sb.append(" hint=\"").append(hint).append('"')
            n.viewIdResourceName?.substringAfter(":id/")?.let { if (it.isNotEmpty() && it.length < 40) sb.append(" #").append(it) }
            val f = ArrayList<String>()
            if (click) f.add("click")
            if (n.isEditable) f.add("input")
            if (n.isScrollable) f.add("scroll")
            if (n.isCheckable) f.add(if (n.isChecked) "ON" else "OFF")
            if (n.isSelected) f.add("selected")
            if (n.isFocused) f.add("focused")
            if (f.isNotEmpty()) sb.append(" {").append(f.joinToString(",")).append('}')
            sb.append('\n')
        }
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            walk(c, sb, depth + 1)
        }
    }

    private suspend fun lookAtScreen(): ToolResult {
        val bmp = screenshot() ?: return ToolResult("Screenshot nahi mila (1 sec baad dobara try karo).")
        val targetW = 768
        val small = if (bmp.width > targetW) {
            Bitmap.createScaledBitmap(bmp, targetW, (bmp.height * targetW.toFloat() / bmp.width).toInt(), true)
        } else bmp
        shotScale = bmp.width.toFloat() / small.width
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, 70, out)
        val b64 = Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        return ToolResult("Screenshot attached (${small.width}x${small.height}). tap_xy me isi image ke pixel coordinates do.", b64)
    }

    private suspend fun screenshot(): Bitmap? = suspendCancellableCoroutine { cont ->
        try {
            svc.takeScreenshot(Display.DEFAULT_DISPLAY, svc.mainExecutor, object : AccessibilityService.TakeScreenshotCallback {
                override fun onSuccess(result: AccessibilityService.ScreenshotResult) {
                    val hb = result.hardwareBuffer
                    val bmp = try {
                        Bitmap.wrapHardwareBuffer(hb, result.colorSpace)?.copy(Bitmap.Config.ARGB_8888, false)
                    } catch (e: Exception) {
                        null
                    }
                    hb.close()
                    if (cont.isActive) cont.resume(bmp)
                }

                override fun onFailure(errorCode: Int) {
                    if (cont.isActive) cont.resume(null)
                }
            })
        } catch (e: Exception) {
            if (cont.isActive) cont.resume(null)
        }
    }

    // ------------------------------------------------------------ touch

    private suspend fun gesture(path: Path, duration: Long): Boolean = suspendCancellableCoroutine { cont ->
        val g = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(path, 0, duration)).build()
        val sent = svc.dispatchGesture(g, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                if (cont.isActive) cont.resume(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                if (cont.isActive) cont.resume(false)
            }
        }, null)
        if (!sent && cont.isActive) cont.resume(false)
    }

    private suspend fun gestureTap(x: Float, y: Float, ms: Long = 60): Boolean =
        gesture(Path().apply { moveTo(x, y) }, ms)

    private suspend fun swipe(x1: Float, y1: Float, x2: Float, y2: Float): Boolean =
        gesture(Path().apply { moveTo(x1, y1); lineTo(x2, y2) }, 350)

    private suspend fun tap(id: Int): String {
        val n = nodes[id] ?: return "Element [$id] nahi mila. Pehle read_screen karo."
        val lbl = label(n)
        if (!guard(lbl, n.packageName?.toString())) return "User ne mana kar diya ('$lbl'). Ye action nahi kiya."
        var t: AccessibilityNodeInfo? = n
        var hops = 0
        while (t != null && !t.isClickable && hops < 6) {
            t = t.parent
            hops++
        }
        if (t != null && t.isClickable && t.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            settle()
            return "Tapped [$id] '$lbl'"
        }
        val r = Rect()
        n.getBoundsInScreen(r)
        if (r.isEmpty) return "Tap fail: element ki position nahi mili."
        val ok = gestureTap(r.exactCenterX(), r.exactCenterY())
        settle()
        return if (ok) "Tapped [$id] '$lbl' (gesture)" else "Tap fail [$id]"
    }

    private suspend fun tapXY(x: Float, y: Float, what: String): String {
        if (x < 0 || y < 0 || x.isNaN() || y.isNaN()) return "x,y galat hain."
        if (!guard(what, null)) return "User ne mana kar diya ('$what')."
        val ok = gestureTap(x * shotScale, y * shotScale)
        settle()
        return if (ok) "Tapped '$what' at ($x,$y)" else "Tap fail"
    }

    private suspend fun longPress(id: Int): String {
        val n = nodes[id] ?: return "Element [$id] nahi mila. Pehle read_screen karo."
        if (n.isLongClickable && n.performAction(AccessibilityNodeInfo.ACTION_LONG_CLICK)) {
            settle(); return "Long-pressed [$id]"
        }
        val r = Rect()
        n.getBoundsInScreen(r)
        val ok = gestureTap(r.exactCenterX(), r.exactCenterY(), 800)
        settle()
        return if (ok) "Long-pressed [$id] (gesture)" else "Long press fail"
    }

    private fun findEditable(n: AccessibilityNodeInfo, depth: Int = 0): AccessibilityNodeInfo? {
        if (n.isEditable) return n
        if (depth > 8) return null
        for (i in 0 until n.childCount) {
            val c = n.getChild(i) ?: continue
            findEditable(c, depth + 1)?.let { return it }
        }
        return null
    }

    private suspend fun typeText(id: Int, text: String, submit: Boolean): String {
        var n: AccessibilityNodeInfo? = if (id > 0) nodes[id] else svc.findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        if (n == null) return "Koi text field nahi mila. Pehle field pe tap karo ya uska element_id do."
        if (!n.isEditable) n = findEditable(n) ?: n
        if (n.isPassword) return "Ye password field hai. Security ke liye ise user khud bhare."
        n.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        if (!n.isFocused) n.performAction(AccessibilityNodeInfo.ACTION_CLICK)
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text) }
        if (!n.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return "Text type nahi hua (field ne accept nahi kiya)."
        delay(300)
        if (submit) n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
        settle()
        return "Typed \"${text.take(60)}\"" + if (submit) " + Enter" else ""
    }

    private suspend fun scroll(dir: String, id: Int): String {
        if (dir == "down" || dir == "up") {
            var target: AccessibilityNodeInfo? = if (id > 0) nodes[id] else null
            while (target != null && !target.isScrollable) target = target.parent
            if (target == null) target = nodes.keys.sorted().mapNotNull { nodes[it] }.firstOrNull { it.isScrollable }
            if (target != null) {
                val act = if (dir == "down") AccessibilityNodeInfo.ACTION_SCROLL_FORWARD else AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD
                if (target.performAction(act)) {
                    settle(); return "Scrolled $dir"
                }
            }
        }
        // content "down" = finger moves up
        val finger = when (dir) { "down" -> "up"; "up" -> "down"; "right" -> "left"; else -> "right" }
        return swipeDir(finger).replace("Swiped", "Scrolled $dir via swipe")
    }

    private suspend fun swipeDir(finger: String): String {
        val (w, h) = screenSize()
        val ok = when (finger) {
            "up" -> swipe(w / 2f, h * 0.75f, w / 2f, h * 0.25f)
            "down" -> swipe(w / 2f, h * 0.25f, w / 2f, h * 0.75f)
            "left" -> swipe(w * 0.85f, h / 2f, w * 0.15f, h / 2f)
            "right" -> swipe(w * 0.15f, h / 2f, w * 0.85f, h / 2f)
            else -> false
        }
        settle()
        return if (ok) "Swiped $finger" else "Swipe fail"
    }

    private suspend fun globalAction(action: String): String {
        val code = when (action) {
            "back" -> AccessibilityService.GLOBAL_ACTION_BACK
            "home" -> AccessibilityService.GLOBAL_ACTION_HOME
            "recents" -> AccessibilityService.GLOBAL_ACTION_RECENTS
            "notifications" -> AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS
            "quick_settings" -> AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS
            "lock_screen" -> AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN
            "screenshot" -> AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT
            else -> return "Unknown action $action"
        }
        val ok = svc.performGlobalAction(code)
        settle()
        return if (ok) "Done: $action" else "Fail: $action"
    }

    // ------------------------------------------------------------ apps

    private fun launcherApps(): List<Pair<String, String>> {
        val pm = svc.packageManager
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        @Suppress("DEPRECATION")
        return pm.queryIntentActivities(i, 0)
            .map { it.loadLabel(pm).toString() to it.activityInfo.packageName }
            .distinctBy { it.second }
    }

    private fun findApp(name: String): Pair<String, String>? {
        val q = name.lowercase().trim()
        if (q.isEmpty()) return null
        val apps = launcherApps()
        return apps.firstOrNull { it.first.lowercase() == q }
            ?: apps.firstOrNull { it.first.lowercase().startsWith(q) }
            ?: apps.firstOrNull { it.first.lowercase().contains(q) }
            ?: apps.firstOrNull { it.second.lowercase().contains(q.replace(" ", "")) }
            ?: apps.firstOrNull { it.first.length > 2 && q.contains(it.first.lowercase()) }
    }

    private suspend fun openApp(name: String): String {
        val app = findApp(name) ?: return "'$name' naam ka app nahi mila. list_apps se check karo."
        val i = svc.packageManager.getLaunchIntentForPackage(app.second) ?: return "${app.first} launch nahi ho sakta."
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        svc.startActivity(i)
        settle(2000)
        return "Opened ${app.first} (${app.second})"
    }

    private fun listApps(filter: String): String {
        val f = filter.lowercase()
        val l = launcherApps().map { it.first }.filter { f.isEmpty() || it.lowercase().contains(f) }.sorted()
        return if (l.isEmpty()) "Koi app nahi mila." else l.joinToString(", ")
    }

    private suspend fun uninstall(name: String): String {
        val app = findApp(name) ?: return "'$name' app nahi mila."
        if (!svc.overlay.confirm("${app.first} uninstall karun?")) return "User ne mana kar diya."
        start(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.second}")), "")
        return "System uninstall dialog khul gaya. Final OK user khud dabayega — tum OK mat dabana."
    }

    // ------------------------------------------------------------ communication

    private fun findContact(name: String): String {
        if (svc.checkSelfPermission(Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return "Contacts permission nahi hai. EVA app khol ke permission do."
        }
        val out = ArrayList<String>()
        svc.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME, ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?",
            arrayOf("%$name%"),
            null
        )?.use { c ->
            while (c.moveToNext() && out.size < 10) out.add("${c.getString(0)}: ${c.getString(1)}")
        }
        return if (out.isEmpty()) "'$name' naam ka contact nahi mila." else out.distinct().joinToString("\n")
    }

    private suspend fun whatsapp(phone: String, text: String): String {
        var d = phone.filter { it.isDigit() }
        if (d.length == 11 && d.startsWith("0")) d = d.drop(1)
        if (d.length == 10) d = "91$d"
        if (d.length < 10) return "Number sahi nahi hai. Pehle find_contact use karo."
        val uri = "https://wa.me/$d?text=${Uri.encode(text)}"
        var r = view(uri, "com.whatsapp")
        if (r.startsWith("Nahi")) r = view(uri, "com.whatsapp.w4b")
        if (r.startsWith("Nahi")) r = view(uri, null)
        settle(1200)
        return if (r.startsWith("Nahi")) r else "WhatsApp chat khul gaya, message box me text bhar diya. Ab read_screen karke Send tap karo."
    }

    // ------------------------------------------------------------ device

    private fun setVolume(level: Int, stream: String): String {
        val am = svc.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val st = when (stream) {
            "ring" -> AudioManager.STREAM_RING
            "alarm" -> AudioManager.STREAM_ALARM
            "call" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val max = am.getStreamMaxVolume(st)
        val v = (level.coerceIn(0, 100) * max + 50) / 100
        return try {
            am.setStreamVolume(st, v, AudioManager.FLAG_SHOW_UI)
            "Volume $stream = ${level.coerceIn(0, 100)}%"
        } catch (e: SecurityException) {
            "Ye volume abhi change nahi ho sakta (Do Not Disturb on hai)."
        }
    }

    private fun flashlight(on: Boolean): String = try {
        val cm = svc.getSystemService(Context.CAMERA_SERVICE) as CameraManager
        val id = cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        if (id == null) "Flash nahi mila." else {
            cm.setTorchMode(id, on)
            "Flashlight ${if (on) "ON" else "OFF"}"
        }
    } catch (e: Exception) {
        "Flashlight fail: ${e.message}"
    }

    private suspend fun openSettings(page: String): String {
        val action = when (page) {
            "wifi" -> Settings.Panel.ACTION_WIFI
            "internet" -> Settings.Panel.ACTION_INTERNET_CONNECTIVITY
            "volume" -> Settings.Panel.ACTION_VOLUME
            "bluetooth" -> Settings.ACTION_BLUETOOTH_SETTINGS
            "display" -> Settings.ACTION_DISPLAY_SETTINGS
            "sound" -> Settings.ACTION_SOUND_SETTINGS
            "battery" -> Intent.ACTION_POWER_USAGE_SUMMARY
            "location" -> Settings.ACTION_LOCATION_SOURCE_SETTINGS
            "apps" -> Settings.ACTION_APPLICATION_SETTINGS
            "storage" -> Settings.ACTION_INTERNAL_STORAGE_SETTINGS
            "hotspot" -> Settings.ACTION_WIRELESS_SETTINGS
            "date" -> Settings.ACTION_DATE_SETTINGS
            else -> Settings.ACTION_SETTINGS
        }
        val r = start(Intent(action), "Opened settings: $page")
        settle(1500)
        return r
    }

    private fun deviceStatus(): String {
        val bm = svc.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
        val pct = bm.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
        val st = StatFs(Environment.getDataDirectory().path)
        val free = st.availableBytes / 1e9
        val total = st.totalBytes / 1e9
        val cm = svc.getSystemService(ConnectivityManager::class.java)
        val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
        val net = when {
            caps == null -> "offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WiFi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Mobile data"
            else -> "connected"
        }
        val time = SimpleDateFormat("EEE d MMM, h:mm a", Locale.ENGLISH).format(Date())
        return String.format(
            Locale.US, "Battery %d%%%s | Storage free %.1f GB of %.1f GB | Network: %s | Time: %s",
            pct, if (bm.isCharging) " (charging)" else "", free, total, net, time
        )
    }
}
