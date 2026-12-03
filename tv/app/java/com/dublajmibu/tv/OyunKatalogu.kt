package com.dublajmibu.tv

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipInputStream

/** Oyun listesi ve oyun veritabanları. Liste GitHub'daki oyunlar.json'dan gelir: yeni oyun eklemek ya da okuma ayarlarını
 *  düzeltmek için uygulamayı güncellemek gerekmez. İnternet yoksa uygulamanın içindeki kopya kullanılır. */
object OyunKatalogu
{
	private const val TAG = "DmbKatalog"
	const val DEPO = "hdemircs92-tech/DublajMiBu-"
	const val KATALOG_URL = "https://raw.githubusercontent.com/$DEPO/main/tv/oyunlar.json"

	data class Bolge(val sol: Float, val ust: Float, val sag: Float, val alt: Float)

	data class Oyun(
		val id: String,
		val ad: String,
		val kisaAd: String,
		val aciklama: String,
		val renk: String,
		val kapakUrl: String?,
		val veriUrl: String?,
		val veriSurum: String,
		val veriBoyutMb: Int,
		val altyaziBolgesi: Bolge,
		val ekranAraligiMs: Long,
		val altyaziAraligiMs: Long)

	data class Marka(val ad: String, val logoUrl: String?, val youtubeUrl: String, val aboneUrl: String)

	data class Katalog(val marka: Marka, val oyunlar: List<Oyun>)

	@Volatile private var son: Katalog? = null

	private fun cozumle(s: String): Katalog
	{
		val j = JSONObject(s)
		val m = j.optJSONObject("marka") ?: JSONObject()
		val marka = Marka(
			m.optString("ad", "Dublaj Mı Bu?"),
			m.optString("logo", "").ifBlank { null },
			m.optString("youtube", "https://www.youtube.com/@dublajmibu"),
			m.optString("abone", "https://www.youtube.com/@dublajmibu?sub_confirmation=1"))
		val dizi = j.optJSONArray("oyunlar")
		val oyunlar = ArrayList<Oyun>()
		if(dizi != null) for(i in 0 until dizi.length())
		{
			val o = dizi.getJSONObject(i)
			val ok = o.optJSONObject("okuma") ?: JSONObject()
			val b = ok.optJSONArray("altyazi_bolgesi")
			val bolge = if(b != null && b.length() == 4)
				Bolge(b.getDouble(0).toFloat(), b.getDouble(1).toFloat(), b.getDouble(2).toFloat(), b.getDouble(3).toFloat())
			else Bolge(0.10f, 0.72f, 0.90f, 0.97f)
			oyunlar.add(Oyun(
				o.getString("id"),
				o.optString("ad", o.getString("id")),
				o.optString("kisa", o.optString("ad", "")),
				o.optString("aciklama", ""),
				o.optString("renk", "#FF3FA4"),
				o.optString("kapak", "").ifBlank { null },
				o.optString("veri_url", "").ifBlank { null },
				o.optString("veri_surum", "0"),
				o.optInt("veri_boyut_mb", 0),
				bolge,
				ok.optLong("ekran_araligi_ms", 350L),
				ok.optLong("altyazi_araligi_ms", 110L)))
		}
		return Katalog(marka, oyunlar)
	}

	/** Önce önbellekteki / uygulamadaki liste döner (anında); yenisi arka planda indirilir. */
	fun yerel(context: Context): Katalog
	{
		son?.let { return it }
		val onbellek = File(context.filesDir, "oyunlar.json")
		val k = try
		{
			if(onbellek.isFile) cozumle(onbellek.readText())
			else cozumle(context.assets.open("oyunlar.json").bufferedReader().readText())
		}
		catch(e: Exception)
		{
			cozumle(context.assets.open("oyunlar.json").bufferedReader().readText())
		}
		son = k
		return k
	}

	suspend fun yenile(context: Context): Katalog = withContext(Dispatchers.IO) {
		try
		{
			val metin = metinIndir(KATALOG_URL)
			val k = cozumle(metin)
			if(k.oyunlar.isNotEmpty())
			{
				File(context.filesDir, "oyunlar.json").writeText(metin)
				son = k
			}
		}
		catch(e: Exception) { Log.w(TAG, "liste yenilenemedi: $e") }
		yerel(context)
	}

	fun oyun(context: Context, id: String): Oyun? = yerel(context).oyunlar.firstOrNull { it.id == id } ?: yerel(context).oyunlar.firstOrNull()

	fun klasor(context: Context, id: String) = File(context.filesDir, "oyunlar/$id").also { it.mkdirs() }
	fun veriDosyasi(context: Context, id: String) = File(klasor(context, id), "veri.db")
	private fun surumDosyasi(context: Context, id: String) = File(klasor(context, id), "surum.txt")

	fun veriGuncelMi(context: Context, oyun: Oyun): Boolean =
		veriDosyasi(context, oyun.id).isFile && surumDosyasi(context, oyun.id).let { it.isFile && it.readText().trim() == oyun.veriSurum }

	fun veriVarMi(context: Context, id: String) = veriDosyasi(context, id).isFile

	fun baglanti(url: String): HttpURLConnection
	{
		var adres = url
		repeat(6) {
			val c = URL(adres).openConnection() as HttpURLConnection
			c.connectTimeout = 15000
			c.readTimeout = 30000
			c.instanceFollowRedirects = false
			c.setRequestProperty("User-Agent", "DublajMiBu-TV")
			val kod = c.responseCode
			if(kod in 300..399)
			{
				adres = c.getHeaderField("Location") ?: throw Exception("yönlendirme adresi yok")
				c.disconnect()
			}
			else if(kod != 200)
			{
				c.disconnect()
				throw Exception("HTTP $kod")
			}
			else return c
		}
		throw Exception("çok fazla yönlendirme")
	}

	fun metinIndir(url: String): String
	{
		val c = baglanti(url)
		try { return c.inputStream.bufferedReader().readText() } finally { c.disconnect() }
	}

	suspend fun resimIndir(context: Context, url: String, ad: String): Bitmap? = withContext(Dispatchers.IO) {
		val f = File(context.cacheDir, "resim_$ad")
		try
		{
			val c = baglanti(url)
			try { f.outputStream().use { o -> c.inputStream.copyTo(o) } } finally { c.disconnect() }
		}
		catch(e: Exception) { }
		if(f.isFile) BitmapFactory.decodeFile(f.absolutePath) else null
	}

	/** Oyun veritabanını indirir (zip ya da db). ilerleme: 0..100, bilinmiyorsa -1. */
	suspend fun veriIndir(context: Context, oyun: Oyun, ilerleme: (Int) -> Unit): Boolean = withContext(Dispatchers.IO) {
		val url = oyun.veriUrl ?: return@withContext false
		val klasor = klasor(context, oyun.id)
		val gecici = File(klasor, "indirilen.tmp")
		try
		{
			val c = baglanti(url)
			val toplam = c.contentLengthLong
			try
			{
				c.inputStream.use { girdi ->
					gecici.outputStream().use { cikti ->
						val tampon = ByteArray(64 * 1024)
						var okunan = 0L
						var sonYuzde = -2
						while(true)
						{
							val n = girdi.read(tampon)
							if(n < 0) break
							cikti.write(tampon, 0, n)
							okunan += n
							val y = if(toplam > 0) (okunan * 100 / toplam).toInt() else -1
							if(y != sonYuzde) { sonYuzde = y; ilerleme(y) }
						}
					}
				}
			}
			finally { c.disconnect() }

			val hedef = veriDosyasi(context, oyun.id)
			val yeni = File(klasor, "veri.db.yeni")
			val zipMi = gecici.inputStream().use { val b = ByteArray(2); it.read(b) == 2 && b[0] == 'P'.code.toByte() && b[1] == 'K'.code.toByte() }
			if(zipMi)
			{
				var bulundu = false
				ZipInputStream(gecici.inputStream()).use { z ->
					while(true)
					{
						val g = z.nextEntry ?: break
						if(!g.isDirectory && g.name.endsWith(".db"))
						{
							yeni.outputStream().use { z.copyTo(it) }
							bulundu = true
							break
						}
					}
				}
				if(!bulundu) throw Exception("zip içinde .db yok")
			}
			else gecici.renameTo(yeni)
			if(hedef.exists()) hedef.delete()
			if(!yeni.renameTo(hedef)) throw Exception("veri yerine konamadı")
			surumDosyasi(context, oyun.id).writeText(oyun.veriSurum)
			true
		}
		catch(e: Exception)
		{
			Log.e(TAG, "veri indirilemedi", e)
			false
		}
		finally { gecici.delete() }
	}
}
