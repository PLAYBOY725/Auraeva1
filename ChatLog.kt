package com.friday.ai

import android.content.Context
import android.os.Handler
import android.os.Looper

/** Shared chat log between the service (agent) and the UI. */
object ChatLog {
    data class Msg(val role: String, val text: String) // roles: user, friday, action, system

    val items = mutableListOf<Msg>()
    var listener: ((Msg) -> Unit)? = null
    var busyListener: ((Boolean) -> Unit)? = null
    var busy = false
        private set

    private val main = Handler(Looper.getMainLooper())
    private var appCtx: Context? = null
    private var loaded = false

    fun init(c: Context) {
        appCtx = c.applicationContext
        if (loaded) return
        loaded = true
        for (s in Prefs.chat(c)) {
            val i = s.indexOf('|')
            if (i > 0) items.add(Msg(s.substring(0, i), s.substring(i + 1)))
        }
    }

    fun add(role: String, text: String) {
        main.post {
            val m = Msg(role, text)
            items.add(m)
            while (items.size > 200) items.removeAt(0)
            listener?.invoke(m)
            if (role == "user" || role == "friday") save()
        }
    }

    fun clear() {
        main.post { items.clear(); save() }
    }

    fun setBusy(b: Boolean) {
        main.post { busy = b; busyListener?.invoke(b) }
    }

    private fun save() {
        val c = appCtx ?: return
        Prefs.setChat(c, items.filter { it.role == "user" || it.role == "friday" }.map { "${it.role}|${it.text}" })
    }
}
