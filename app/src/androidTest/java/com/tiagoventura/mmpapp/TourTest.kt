package com.tiagoventura.mmpapp

import android.content.Context
import android.content.Intent
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.Assert.*
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** O emulator.sh deixa dois players falsos na máquina anfitriã (10.0.2.2): porta 8080, e 8082 com a chave "abc". */
@RunWith(AndroidJUnit4::class)
class TourTest {
    private val ins = InstrumentationRegistry.getInstrumentation()
    private val dev = UiDevice.getInstance(ins)
    private val ctx: Context = ins.targetContext

    private fun shot(n: String) { Thread.sleep(900); dev.executeShellCommand("mkdir -p /sdcard/shots"); dev.executeShellCommand("screencap -p /sdcard/shots/$n.png"); Log.i("TOUR", n) }
    private fun text(s: String, t: Long = 15000): UiObject2? = dev.wait(Until.findObject(By.textContains(s)), t)
    private fun need(s: String, t: Long = 15000): UiObject2 { val o = text(s, t); if (o == null) shot("falha"); assertNotNull("falta «$s»", o); return o!! }
    /** Pede ao player falso para parar ou voltar, através do pequeno comando do emulator.sh. */
    private fun host(cmd: String) { Socket("10.0.2.2", 8099).use { it.getOutputStream().write(cmd.toByteArray()) }; Thread.sleep(1000) }

    @Before fun launch() {
        dev.wakeUp(); dev.executeShellCommand("wm dismiss-keyguard")
        ctx.startActivity(ctx.packageManager.getLaunchIntentForPackage(ctx.packageName)!!.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK or Intent.FLAG_ACTIVITY_NEW_TASK))
        dev.wait(Until.hasObject(By.pkg(ctx.packageName)), 20000)
    }

    @Test fun a_encontrarEAbrir() {
        need("10.0.2.2:8080", 30000); need("Beta V0.121"); need("2 outputs"); shot("lista")
        need("10.0.2.2:8080").click(); need("Player de teste", 30000); need("ligado"); shot("pagina")
        // Recuar: fecha primeiro o menu, depois a página DMX, e só então volta à lista.
        need("Abrir menu").click(); need("Menu aberto"); dev.pressBack(); assertTrue("o menu não fechou", dev.wait(Until.gone(By.textContains("Menu aberto")), 8000)); need("Player de teste")
        need("DMX").click(); need("Janela DMX"); dev.pressBack(); need("Player de teste")
        // Enviar ficheiros abre o seletor do Android.
        need("Enviar ficheiros").click(); assertTrue("o seletor não abriu", dev.wait(Until.hasObject(By.pkg(java.util.regex.Pattern.compile(".*documentsui.*"))), 15000)); shot("ficheiros"); dev.pressBack(); need("Player de teste")
        dev.setOrientationLeft(); Thread.sleep(1500); shot("deitado"); need("Player de teste"); dev.setOrientationNatural(); Thread.sleep(1500); dev.unfreezeRotation()
        // O computador desaparece e volta: a página reabre sozinha.
        host("para"); dev.findObject(By.desc("Recarregar")).click(); need("Sem ligação"); shot("sem-ligacao"); host("volta"); need("Player de teste", 30000)
        dev.pressBack(); need("Computadores na rede")
        host("para"); assertTrue("não saiu da lista", dev.wait(Until.gone(By.text("10.0.2.2:8080")), 25000)); shot("vazia"); host("volta"); need("10.0.2.2:8080", 40000)
    }

    @Test fun b_enderecoEChave() {
        fun escreve(s: String) { val e = dev.wait(Until.findObject(By.clazz("android.widget.EditText")), 8000); assertNotNull(e); e.text = s; need("Abrir").let { dev.findObject(By.text(java.util.regex.Pattern.compile("(?i)abrir"))).click() } }
        need("Introduzir endereço").click(); escreve("10.0.2.2:8082")
        need("Chave do servidor"); shot("chave"); escreve("errada"); need("8082"); need("pede chave")
        need("10.0.2.2:8082").click(); need("Chave do servidor"); escreve("abc"); need("Player de teste", 30000); need("ligado")
        dev.pressBack(); need("Computadores na rede")
    }

    /** Um player numa porta que o varrimento não vê: só o anúncio mDNS o pode encontrar. */
    @Test fun c_mdns() {
        val s = ServerSocket(9190)
        thread(isDaemon = true) { while (true) { val c = s.accept(); thread { c.use {
            val l = it.getInputStream().bufferedReader().readLine() ?: ""; val b = if (l.startsWith("GET / ")) "<title>Multi-Monitor Player</title>" else """{"release":"Beta mDNS","outputs":[{}]}"""
            it.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: ${b.length}\r\nConnection: close\r\n\r\n$b".toByteArray()); it.getOutputStream().flush(); Thread.sleep(50) } } } }
        val n = ctx.getSystemService(NsdManager::class.java)
        n.registerService(NsdServiceInfo().apply { serviceName = "Multi-Monitor Player regie"; serviceType = "_http._tcp"; port = 9190 }, NsdManager.PROTOCOL_DNS_SD, object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { Log.i("RESULT", "registado ${i.serviceName}") }
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { Log.i("RESULT", "registo falhou $e") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        })
        need(":9190", 40000); need("Beta mDNS"); shot("mdns")
    }
}
