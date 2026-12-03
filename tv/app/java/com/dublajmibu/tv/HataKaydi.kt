package com.dublajmibu.tv

import android.content.Context
import android.util.Log
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter

/** Uygulama çökerse hatanın ayrıntısını kaydeder; bir sonraki açılışta panel bunu ekranda gösterir. */
object HataKaydi
{
	@Volatile private var kuruldu = false

	private fun dosya(c: Context) = File(c.applicationContext.filesDir, "son_hata.txt")

	fun kur(c: Context)
	{
		if(kuruldu) return
		kuruldu = true
		val uygulama = c.applicationContext
		val onceki = Thread.getDefaultUncaughtExceptionHandler()
		Thread.setDefaultUncaughtExceptionHandler { is_, hata ->
			try
			{
				val sw = StringWriter()
				hata.printStackTrace(PrintWriter(sw))
				val satirlar = sw.toString().lines()
				val ozet = (satirlar.take(14) + satirlar.filter { it.startsWith("Caused by") }.take(4)).joinToString("\n")
				dosya(uygulama).writeText("Sürüm ${Guncelleyici.mevcutAd}\n$ozet")
			}
			catch(e: Throwable) { Log.e("DmbHata", "hata yazılamadı", e) }
			onceki?.uncaughtException(is_, hata)
		}
	}

	fun oku(c: Context): String?
	{
		val f = dosya(c)
		if(!f.isFile) return null
		val m = try { f.readText() } catch(e: Exception) { null }
		f.delete()
		return m
	}
}
