package com.friday.ai

import org.json.JSONArray
import org.json.JSONObject

/** Tool (function) definitions the AI brain can call. Shared by Claude and Gemini. */
object Tools {
    private class P(val name: String, val type: String, val desc: String, val enum: List<String>? = null)

    private fun fn(name: String, desc: String, params: List<P> = emptyList(), required: List<String> = params.map { it.name }): JSONObject {
        val o = JSONObject().put("name", name).put("description", desc)
        if (params.isNotEmpty()) {
            val props = JSONObject()
            for (p in params) {
                val s = JSONObject().put("type", p.type).put("description", p.desc)
                if (p.enum != null) s.put("enum", JSONArray(p.enum))
                props.put(p.name, s)
            }
            o.put("parameters", JSONObject().put("type", "object").put("properties", props).put("required", JSONArray(required)))
        }
        return o
    }

    val declarations: JSONArray by lazy {
        JSONArray(
            listOf(
                fn("read_screen", "Read what is currently on the phone screen as a numbered list of elements ([id] type \"text\" flags). Element ids change after every action, so read again before tapping."),
                fn("look_at_screen", "Take a screenshot and look at it. Use when read_screen shows few or unlabeled elements (images, games, camera, video, some Instagram screens)."),
                fn("tap", "Tap an element from the latest read_screen.", listOf(P("element_id", "integer", "id from read_screen"))),
                fn(
                    "tap_xy", "Tap a point on the latest screenshot from look_at_screen, in that image's pixel coordinates.",
                    listOf(P("x", "integer", "x pixel in screenshot"), P("y", "integer", "y pixel in screenshot"), P("what", "string", "short label of what you are tapping, e.g. 'Send button'"))
                ),
                fn("long_press", "Long-press an element from the latest read_screen.", listOf(P("element_id", "integer", "id from read_screen"))),
                fn(
                    "type_text", "Type text into an input field (replaces its content). element_id 0 = currently focused field.",
                    listOf(P("element_id", "integer", "id of the input field, or 0"), P("text", "string", "text to type"), P("submit", "boolean", "press keyboard Enter/Search after typing")),
                    listOf("element_id", "text")
                ),
                fn(
                    "scroll", "Scroll the content.",
                    listOf(P("direction", "string", "which way to move through content", listOf("down", "up", "left", "right")), P("element_id", "integer", "optional scrollable element id, 0 = auto")),
                    listOf("direction")
                ),
                fn("swipe", "Swipe the finger across the screen (e.g. 'up' for next reel/short, 'left' for next photo/page).", listOf(P("finger_direction", "string", "direction the finger moves", listOf("up", "down", "left", "right")))),
                fn("global_action", "System navigation button.", listOf(P("action", "string", "which action", listOf("back", "home", "recents", "notifications", "quick_settings", "lock_screen", "screenshot")))),
                fn("open_app", "Open an installed app by its name (e.g. 'WhatsApp', 'Instagram', 'YouTube', 'Camera', 'Settings').", listOf(P("name", "string", "app name"))),
                fn("list_apps", "List installed apps, optionally filtered by text.", listOf(P("filter", "string", "optional text filter, '' for all"))),
                fn("open_url", "Open a website or deep link.", listOf(P("url", "string", "full URL"))),
                fn("browser_search", "Google search shown in the phone browser (visible on screen).", listOf(P("query", "string", "search text"))),
                fn("youtube_search", "Search YouTube (opens results in the YouTube app).", listOf(P("query", "string", "search text"))),
                fn("find_contact", "Find phone numbers in the user's contacts by name.", listOf(P("name", "string", "contact name or part of it"))),
                fn("dial", "Open the phone dialer with a number filled in (does not place the call by itself).", listOf(P("number", "string", "phone number"))),
                fn("whatsapp_message", "Open a WhatsApp chat with a message pre-filled. After this, read_screen and tap Send (the user will be asked to approve).", listOf(P("phone", "string", "phone number with or without country code"), P("text", "string", "message text"))),
                fn("uninstall_app", "Start uninstalling an app. Asks user, then opens the system dialog which the USER must confirm.", listOf(P("name", "string", "app name"))),
                fn("set_volume", "Set volume level.", listOf(P("level", "integer", "0 to 100"), P("stream", "string", "which volume", listOf("media", "ring", "alarm", "call")))),
                fn("flashlight", "Turn the torch on or off.", listOf(P("on", "boolean", "true = on"))),
                fn("open_settings", "Open a settings page or quick panel.", listOf(P("page", "string", "page", listOf("main", "wifi", "internet", "bluetooth", "volume", "display", "sound", "battery", "location", "apps", "storage", "hotspot", "date")))),
                fn("open_camera", "Open the camera app.", listOf(P("mode", "string", "photo or video", listOf("photo", "video")))),
                fn("set_alarm", "Set an alarm.", listOf(P("hour", "integer", "0-23"), P("minute", "integer", "0-59"), P("label", "string", "label")), listOf("hour", "minute")),
                fn("set_timer", "Start a countdown timer.", listOf(P("seconds", "integer", "duration in seconds"), P("label", "string", "label")), listOf("seconds")),
                fn("device_status", "Battery, charging, storage, network and time."),
                fn("read_notifications", "Read recent notifications (needs notification access).", listOf(P("limit", "integer", "how many, 1-30"))),
                fn("remember", "Save a lasting fact or preference about the user to memory.", listOf(P("fact", "string", "the fact"))),
                fn("forget", "Delete memory items containing this text.", listOf(P("text", "string", "text to match"))),
                fn("confirm_with_user", "Ask the user a yes/no question with a popup and wait for the answer.", listOf(P("question", "string", "question in Hinglish"))),
                fn("wait", "Wait for something to load.", listOf(P("seconds", "integer", "1-10")))
            )
        )
    }
}
