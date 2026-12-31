package io.github.pureshop.core

import android.annotation.SuppressLint
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import io.github.pureshop.host.taobao.PhotoOriginExtractor
import io.github.pureshop.host.taobao.PopLayerGuard
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.charset.StandardCharsets

/**
 * Token-guarded local diagnostic & preference channel for ADB verification.
 * Strictly read-only / local preference control — no arbitrary network request replay.
 */
object CommandReceiver {
    const val ACTION_CMD = "io.github.pureshop.CMD"

    @Volatile private var registered = false
    @Volatile private var receiverRef: BroadcastReceiver? = null

    @JvmStatic
    fun unregister(ctx: Context?) {
        val r = receiverRef
        receiverRef = null
        registered = false
        if (ctx != null && r != null) {
            runCatching {
                ctx.unregisterReceiver(r)
                State.log("cmd receiver unregistered")
            }
        }
    }

    @JvmStatic
    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    fun register(ctx: Context?) {
        if (ctx == null || registered) return
        registered = true
        val app = ctx.applicationContext ?: ctx
        State.appContext = app
        State.loadConfig(app)

        val filter = IntentFilter(ACTION_CMD)
        val rcv = object : BroadcastReceiver() {
            override fun onReceive(c: Context, intent: Intent?) {
                if (intent == null) return
                val token = intent.getStringExtra("token")
                if (token == null || State.cmdToken.isEmpty() || State.cmdToken != token) {
                    State.log("cmd rejected: invalid token")
                    return
                }
                val cmd = intent.getStringExtra("cmd") ?: return
                val copy = Intent(intent)
                Thread({ handle(app, cmd, copy) }, "PureShop-Cmd").start()
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                app.registerReceiver(rcv, filter, Context.RECEIVER_EXPORTED)
            } else {
                app.registerReceiver(rcv, filter)
            }
            receiverRef = rcv
            State.log("cmd receiver registered")
        } catch (t: Throwable) {
            registered = false
            State.log("cmd receiver register failed: $t")
        }
    }

    private fun handle(app: Context, cmd: String, intent: Intent) {
        val out = JSONObject()
        try {
            out.put("cmd", cmd)
            out.put("host", State.currentHost.name)
            out.put("pkg", State.currentHost.pkg)
            out.put("ts", System.currentTimeMillis())
            when (cmd) {
                "STATUS", "HEALTH" -> {
                    out.put("version", BuildInfo.VERSION_NAME)
                    out.put("build", BuildInfo.BUILD_STAMP)
                    out.put("process", State.processName)
                    out.put("reloadCount", State.reloadCount.get())
                    out.put("hooks", State.hookCount.get())
                    out.put("broken", HookState.brokenSummary())
                    out.put("health", JSONArray(HookState.reportLines()))
                    out.put("tabs", JSONArray(State.tabBarAdapter.discoveredTabs()))
                    out.put("hiddenTabs", JSONArray(State.tabBarAdapter.hiddenTabs()))
                    if (State.currentHost == HostApp.TAOBAO) {
                        out.put("mtopReady", State.mtopInstance != null)
                        out.put("reqCount", State.reqTapCount.get())
                        out.put("respCount", State.respTapCount.get())
                        out.put("wvCount", State.wvTapCount.get())
                        out.put("captureEnabled", State.captureEnabled.get())
                        out.put("captureAll", State.captureAll.get())
                        out.put("photoItems", PhotoOriginExtractor.itemCount())
                    }
                }
                "TABS" -> {
                    out.put("discovered", JSONArray(State.tabBarAdapter.discoveredTabs()))
                    out.put("hidden", JSONArray(State.tabBarAdapter.hiddenTabs()))
                }
                "HIDE_TAB" -> {
                    val title = intent.getStringExtra("title")
                    val hide = intent.getBooleanExtra("hide", true)
                    State.tabBarAdapter.setHidden(title, hide)
                    out.put("hidden", JSONArray(State.tabBarAdapter.hiddenTabs()))
                }
                "POP_RECENT" -> {
                    val list = if (State.currentHost == HostApp.TAOBAO) {
                        PopLayerGuard.recentPopups()
                    } else {
                        PopupLog.recent()
                    }
                    out.put("popups", JSONArray(list))
                }
                "PHOTO_LATEST" -> {
                    val latest = if (State.currentHost == HostApp.TAOBAO) PhotoOriginExtractor.getLatest() else null
                    if (latest != null) {
                        out.put("itemId", latest.itemId)
                        out.put("urls", JSONArray(latest.urls))
                    } else {
                        out.put("itemId", "")
                        out.put("urls", JSONArray())
                    }
                }
                "SET_PREF" -> {
                    val key = intent.getStringExtra("key")
                    if (!key.isNullOrEmpty()) {
                        when {
                            intent.hasExtra("boolVal") -> {
                                val bv = intent.getBooleanExtra("boolVal", false)
                                PrefsStore.putBool(app, key, bv)
                                if (State.KEY_CAPTURE_ENABLED == key) State.captureEnabled.set(bv)
                                if (State.KEY_CAPTURE_ALL == key) State.captureAll.set(bv)
                                out.put(key, bv)
                            }
                            intent.hasExtra("strVal") -> {
                                val sv = intent.getStringExtra("strVal").orEmpty()
                                PrefsStore.putString(app, key, sv)
                                out.put(key, sv)
                            }
                            intent.hasExtra("intVal") -> {
                                val iv = intent.getIntExtra("intVal", 0)
                                PrefsStore.putInt(app, key, iv)
                                out.put(key, iv)
                            }
                        }
                    }
                }
                "CLEAR_CAPTURE" -> {
                    State.clearCapture(app)
                    out.put("ok", true)
                }
                else -> out.put("error", "unknown cmd")
            }
        } catch (t: Throwable) {
            runCatching { out.put("error", "${t.javaClass.simpleName}: ${t.message}") }
        }
        writeResult(app, out.toString())
    }

    private fun writeResult(app: Context, json: String) {
        runCatching {
            val f = File(PrefsStore.dir(app), "last_cmd_result.json")
            FileOutputStream(f, false).use {
                it.write(json.toByteArray(StandardCharsets.UTF_8))
                it.flush()
            }
            State.log("cmd result saved (${json.length} chars)")
        }
    }
}
