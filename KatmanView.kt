package com.dublajmibu.tv

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

/** GitHub'daki beta yayınına bakar; yeni sürüm varsa indirip kurulum ekranını açar (tek tık). */
object Guncelleyici
{
	data class Yeni(val kod: Int, val ad: String, val apkUrl: String)

	val mevcutKod: Int get() = com.metallic.chiaki.BuildConfig.VERSION_CODE
	val mevcutAd: String get() = com.metallic.chiaki.BuildConfig.VERSION_NAME

	suspend fun denetle(): Yeni? = withContext(Dispatchers.IO) {
		try
		{
			val j = JSONObject(OyunKatalogu.metinIndir("https://api.github.com/repos/${OyunKatalogu.DEPO}/releases/tags/tv-beta"))
			val govde = j.optString("body", "")
			val kod = Regex("surumKodu=(\\d+)").find(govde)?.groupValues?.get(1)?.toIntOrNull() ?: return@withContext null
			val varliklar = j.optJSONArray("assets") ?: return@withContext null
			var url: String? = null
			for(i in 0 until varliklar.length())
			{
				val a = varliklar.getJSONObject(i)
				if(a.optString("name").endsWith(".apk")) url = a.optString("browser_download_url")
			}
			if(url == null || kod <= mevcutKod) null else Yeni(kod, j.optString("name", ""), url)
		}
		catch(e: Exception) { null }
	}

	/** İndirir ve Android'in kurulum ekranını açar. false: bilinmeyen kaynak izni gerekiyor (ayar ekranı açıldı). */
	suspend fun indirVeKur(etkinlik: Activity, yeni: Yeni, ilerleme: (Int) -> Unit): Boolean
	{
		if(Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !etkinlik.packageManager.canRequestPackageInstalls())
		{
			try
			{
				etkinlik.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + etkinlik.packageName)))
			}
			catch(e: Exception) { }
			return false
		}
		val dosya = withContext(Dispatchers.IO) {
			val klasor = File(etkinlik.cacheDir, "guncelleme").also { it.mkdirs() }
			val f = File(klasor, "DublajMiBu-TV.apk")
			val c = OyunKatalogu.baglanti(yeni.apkUrl)
			val toplam = c.contentLengthLong
			try
			{
				c.inputStream.use { g ->
					f.outputStream().use { o ->
						val t = ByteArray(64 * 1024)
						var okunan = 0L
						while(true)
						{
							val n = g.read(t)
							if(n < 0) break
							o.write(t, 0, n)
							okunan += n
							if(toplam > 0) ilerleme((okunan * 100 / toplam).toInt())
						}
					}
				}
			}
			finally { c.disconnect() }
			f
		}
		val uri = FileProvider.getUriForFile(etkinlik, "com.dublajmibu.tv.fileprovider", dosya)
		val niyet = Intent(Intent.ACTION_VIEW).apply {
			setDataAndType(uri, "application/vnd.android.package-archive")
			addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
		}
		etkinlik.startActivity(niyet)
		return true
	}
}
