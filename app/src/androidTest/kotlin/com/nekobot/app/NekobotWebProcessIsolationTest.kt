package com.nekobot.app

import android.app.ActivityManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.IBinder
import android.webkit.CookieManager
import androidx.test.platform.app.InstrumentationRegistry
import app.lianxu.independent.BrowserRenderService
import app.lianxu.independent.LianxuModule
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * P0-2 host regression. Fully self-contained: stages and removes its own synthetic probe plugin,
 * storage keys, plugin grant record and Wenku8 cookie inside the test; no external staging step.
 */
class NekobotWebProcessIsolationTest {
    @Test fun isolatedWebProcessSkipsHostOnCreateAndLeavesWenku8CookieAlone() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val mainPid = android.os.Process.myPid()
        val probeId = "com.nekobot.startprobe"
        val storageKey = "$probeId:start_count"
        val storage = context.getSharedPreferences("nekobot_plugin_storage", Context.MODE_PRIVATE)
        val grants = context.getSharedPreferences("nekobot_plugin_grants", Context.MODE_PRIVATE)
        val pluginDir = File(context.filesDir, "plugins/$probeId")
        val storageFile = File(context.applicationInfo.dataDir, "shared_prefs/nekobot_plugin_storage.xml")
        val origin = "https://www.wenku8.net/"
        val cookieName = "p0_probe"
        val cookieValue = "host-main-keep"
        val cookies = CookieManager.getInstance()
        val originalAccept = cookies.acceptCookie()

        val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val childName = context.packageName + ":lianxu_web"
        fun childPid(): Int? = manager.runningAppProcesses.orEmpty().firstOrNull { it.processName == childName }?.pid
        fun await(timeoutMs: Long, predicate: () -> Boolean): Boolean {
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                if (predicate()) return true
                Thread.sleep(50)
            }
            return predicate()
        }
        fun clearProbeStorage() {
            val editor = storage.edit()
            storage.all.keys.filter { it.startsWith("$probeId:") }.forEach(editor::remove)
            assertTrue("unable to clear synthetic probe storage", editor.commit())
        }
        fun clearProbeGrant() {
            grants.edit()
                .remove("granted:$probeId")
                .remove("granted_at:$probeId")
                .commit()
        }
        fun storedCount(): Int {
            val xml = runCatching { storageFile.readText() }.getOrDefault("")
            val match = Regex("name=\"${Regex.escape(storageKey)}\"[^>]*>([^<]*)<").find(xml) ?: return -1
            return match.groupValues[1].toIntOrNull() ?: -1
        }

        var connection: ServiceConnection? = null
        try {
            // A previously warmed :lianxu_web process will not run Application.onCreate again; remove it so binding creates a fresh process.
            val previousChildPid = childPid()
            if (previousChildPid != null) {
                android.os.Process.killProcess(previousChildPid)
                assertTrue("stale :lianxu_web process $previousChildPid must exit before binding", await(5_000) { childPid() != previousChildPid })
            }
            pluginDir.deleteRecursively()
            clearProbeStorage()
            clearProbeGrant()
            assertTrue("unable to create synthetic plugin directory", pluginDir.mkdirs())
            File(pluginDir, "plugin.json").writeText(
                """
                {
                  "api_version": 2,
                  "id": "$probeId",
                  "name": "Start Probe",
                  "version": "1.0.0",
                  "author": "synthetic",
                  "description": "synthetic host process isolation probe",
                  "entry": "main.js",
                  "permissions": ["storage"],
                  "hooks": ["app.lifecycle"]
                }
                """.trimIndent()
            )
            File(pluginDir, "main.js").writeText(
                """
                NekoPlugin.on("app.lifecycle", async function (ctx) {
                  if (!ctx.payload || ctx.payload.event !== "app.start") return true;
                  try { NekoAndroid.log("PROBE_APP_START", "plugin=" + ctx.pluginId); } catch (e) {}
                  var current = 0;
                  try { current = Number(await ctx.api.storage.get("start_count")) || 0; } catch (e) {}
                  try { await ctx.api.storage.set("start_count", current + 1); } catch (e) {}
                  return true;
                });
                """.trimIndent()
            )

            ServiceContainer.pluginManager.reload()
            val plugin = ServiceContainer.pluginManager.installed.value.firstOrNull { it.id == probeId }
            assertNotNull("synthetic probe plugin must load in the host process", plugin)
            assertTrue("synthetic probe plugin must be enabled with app.lifecycle hook", plugin!!.enabled && "app.lifecycle" in plugin.hooks)
            assertFalse("test must run in the host main process", LianxuModule.isIsolatedWebProcess(context))

            // Host process executes app.start once: count must go 0 -> 1.
            assertTrue("probe storage must start empty/zero", storedCount() <= 0)
            runBlocking { ServiceContainer.pluginManager.runLifecycleHook("app.start") }
            assertTrue("host app.start hook must persist start_count=1", await(5_000) { storedCount() == 1 })

            // Set a synthetic Wenku8 cookie in the host process before spawning the isolated renderer.
            cookies.setAcceptCookie(true)
            cookies.setCookie(origin, "$cookieName=$cookieValue; Path=/")
            runCatching { cookies.flush() }
            val acceptBefore = cookies.acceptCookie()
            val cookieBefore = cookies.getCookie(origin)
            assertTrue(acceptBefore)
            assertTrue(cookieBefore.orEmpty().contains("$cookieName=$cookieValue"))

            // Bind BrowserRenderService to spawn a fresh :lianxu_web process while the probe plugin is on disk.
            val latch = CountDownLatch(1)
            val connected = AtomicBoolean(false)
            val conn = object : ServiceConnection {
                override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                    connected.set(service != null)
                    latch.countDown()
                }
                override fun onServiceDisconnected(name: ComponentName?) {}
                override fun onNullBinding(name: ComponentName?) { latch.countDown() }
            }
            connection = conn
            val bound = context.bindService(Intent(context, BrowserRenderService::class.java), conn, Context.BIND_AUTO_CREATE)
            assertTrue("host must be able to bind BrowserRenderService", bound)
            assertTrue(":lianxu_web service must connect", latch.await(10, TimeUnit.SECONDS))
            assertTrue(connected.get())
            assertTrue("fresh :lianxu_web process must exist", await(10_000) { childPid()?.let { it != mainPid } == true })
            val childPid = childPid()
            assertNotNull("bound :lianxu_web process PID must be observable", childPid)
            assertNotEquals("binding must target a fresh :lianxu_web process", previousChildPid, childPid)
            // With the onCreate guard, the child never scans the staged plugin; without it, child app.start increments to 2.
            val reranInChild = await(6_000) { storedCount() != 1 }
            assertFalse(":lianxu_web must not run host app.start again (count=${storedCount()})", reranInChild)
            assertEquals("app.start must remain at one execution in the host process", 1, storedCount())
            assertEquals("host CookieManager acceptance must stay untouched", acceptBefore, cookies.acceptCookie())
            assertEquals("host wenku8 cookie must stay untouched", cookieBefore, cookies.getCookie(origin))
        } finally {
            connection?.let { runCatching { context.unbindService(it) } }
            runCatching { cookies.setCookie(origin, "$cookieName=; Max-Age=0; Path=/") }
            runCatching { cookies.setAcceptCookie(originalAccept) }
            runCatching { cookies.flush() }
            runCatching { pluginDir.deleteRecursively() }
            runCatching { clearProbeStorage() }
            runCatching { clearProbeGrant() }
            runCatching { ServiceContainer.pluginManager.reload() }
        }
        assertNull("synthetic probe plugin must be removed after test", ServiceContainer.pluginManager.installed.value.firstOrNull { it.id == probeId })
        assertFalse("synthetic Wenku8 probe cookie must be cleaned", cookies.getCookie(origin).orEmpty().contains("$cookieName="))
    }
}
