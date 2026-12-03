package com.dublajmibu.tv

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread

/** Telefonla PlayStation girişi: TV bir QR kod gösterir, telefon aynı Wi-Fi'dan TV'nin küçük sayfasını açar.
 *  Giriş telefonun kendi tarayıcısında Sony'nin sayfasında yapılır; sonunda çıkan adres telefondan TV'ye gönderilir. */
class QrGirisActivity : AppCompatActivity()
{
	companion object
	{
		private const val PORT = 8790
		private const val YONLENDIRME = "https://remoteplay.dl.playstation.net/remoteplay/redirect"
		private const val JETON_URL = "https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/token"
		private val GIRIS_URL = "https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/authorize?service_entity=urn:service-entity:psn" +
			"&response_type=code&client_id=${PsnSabit.ISTEMCI}&redirect_uri=$YONLENDIRME&scope=psn:clientapp&request_locale=tr_TR&ui=pr" +
			"&service_logo=ps&layout_type=popup&smcid=remoteplay&prompt=always&PlatformPrivacyWs1=minimal&"
	}

	private lateinit var durum: TextView
	@Volatile private var sunucu: ServerSocket? = null
	@Volatile private var bitti = false

	private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		val kok = LinearLayout(this).apply {
			orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER
			setBackgroundColor(Color.rgb(11, 15, 26)); setPadding(dp(48), dp(32), dp(48), dp(32))
		}
		val qr = ImageView(this)
		kok.addView(qr, LinearLayout.LayoutParams(dp(300), dp(300)))
		val sag = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(40), 0, 0, 0) }
		sag.addView(TextView(this).apply { text = "Telefonla PlayStation girişi"; textSize = 30f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD })
		sag.addView(TextView(this).apply {
			textSize = 18f; setTextColor(Color.rgb(200, 206, 222)); setPadding(0, dp(16), 0, 0)
			text = "1) Telefonun TV ile aynı Wi-Fi'da olsun.\n" +
				"2) Telefonun kamerasıyla QR kodu okut.\n" +
				"3) Açılan sayfada 'PlayStation'a giriş yap'a bas, ana hesabınla giriş yap.\n" +
				"4) Giriş bitince sayfa boş ya da hata gibi görünür; bu normal. Telefonda geri dön ve 'TV'ye gönder'e bas."
		})
		durum = TextView(this).apply { textSize = 18f; setTextColor(Color.rgb(56, 217, 255)); setPadding(0, dp(20), 0, 0) }
		sag.addView(durum)
		kok.addView(sag, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
		setContentView(kok)

		val ip = yerelIp()
		if(ip == null)
		{
			durum.text = "TV'nin ağ adresi bulunamadı. TV'nin internete bağlı olduğundan emin ol."
			return
		}
		val adres = "http://$ip:$PORT/"
		qr.setImageBitmap(qrCiz(adres))
		durum.text = "QR okutulamıyorsa telefonda şu adresi aç: $adres"
		sunucuBaslat()
	}

	override fun onDestroy()
	{
		super.onDestroy()
		try { sunucu?.close() } catch(e: Exception) { }
	}

	private fun qrCiz(metin: String): Bitmap
	{
		val b = 360
		val m = QRCodeWriter().encode(metin, BarcodeFormat.QR_CODE, b, b, mapOf(EncodeHintType.MARGIN to 2))
		val bmp = Bitmap.createBitmap(b, b, Bitmap.Config.RGB_565)
		for(x in 0 until b) for(y in 0 until b) bmp.setPixel(x, y, if(m[x, y]) Color.BLACK else Color.WHITE)
		return bmp
	}

	private fun yerelIp(): String?
	{
		try
		{
			for(ag in NetworkInterface.getNetworkInterfaces().toList())
			{
				if(!ag.isUp || ag.isLoopback) continue
				for(a in ag.inetAddresses.toList())
					if(a is Inet4Address && a.isSiteLocalAddress) return a.hostAddress
			}
		}
		catch(e: Exception) { }
		return null
	}

	private fun sunucuBaslat()
	{
		thread(isDaemon = true) {
			try
			{
				val s = ServerSocket(PORT)
				sunucu = s
				while(!s.isClosed)
				{
					val baglanti = try { s.accept() } catch(e: Exception) { break }
					thread(isDaemon = true) { try { istekIsle(baglanti) } catch(e: Exception) { } finally { try { baglanti.close() } catch(e: Exception) { } } }
				}
			}
			catch(e: Exception)
			{
				runOnUiThread { durum.text = "Giriş sayfası açılamadı: ${e.message}" }
			}
		}
	}

	private fun istekIsle(b: Socket)
	{
		b.soTimeout = 15000
		val girdi = BufferedReader(InputStreamReader(b.getInputStream(), Charsets.UTF_8))
		val ilk = girdi.readLine() ?: return
		var uzunluk = 0
		while(true)
		{
			val satir = girdi.readLine() ?: break
			if(satir.isEmpty()) break
			if(satir.lowercase().startsWith("content-length:")) uzunluk = satir.substringAfter(':').trim().toIntOrNull() ?: 0
		}
		val govde = if(uzunluk > 0) { val c = CharArray(uzunluk); var o = 0; while(o < uzunluk) { val n = girdi.read(c, o, uzunluk - o); if(n < 0) break; o += n }; String(c, 0, o) } else ""

		val sayfa = if(ilk.startsWith("POST"))
		{
			val adres = govde.split('&').firstOrNull { it.startsWith("adres=") }?.substringAfter('=')?.let { URLDecoder.decode(it, "UTF-8") } ?: ""
			val kod = try { Uri.parse(adres.trim()).getQueryParameter("code") } catch(e: Exception) { null }
			if(kod.isNullOrBlank()) html("Adreste giriş kodu bulunamadı", "Giriş bitince adres çubuğundaki adresin <b>tamamını</b> kopyalayıp yapıştır. <a href='/'>Geri dön</a>")
			else
			{
				val sonuc = try { hesapAl(kod) } catch(e: Exception) { null }
				if(sonuc == null) html("Olmadı", "Kodun süresi dolmuş olabilir (birkaç dakika geçerli). <a href='/'>Baştan dene</a>")
				else
				{
					val a = Ayarlar(this)
					a.psnHesapId = sonuc.first
					a.psnHesapAdi = sonuc.second
					bitti = true
					runOnUiThread {
						durum.text = "Giriş tamam: ${sonuc.second ?: ""}"
						setResult(Activity.RESULT_OK)
						durum.postDelayed({ finish() }, 1200)
					}
					html("Tamam! ✔", "Hesap: <b>${sonuc.second ?: ""}</b><br>TV'ye dönebilirsin.")
				}
			}
		}
		else html("Dublaj Mı Bu? – PlayStation girişi", """
			<p><a class='d' href='$GIRIS_URL' target='_blank'>1) PlayStation'a giriş yap</a></p>
			<p>Ana hesabınla giriş yap. Giriş bitince sayfa boş ya da hata gibi görünebilir, bu normal.
			O sayfanın <b>adres çubuğundaki adresi</b> kopyala (remoteplay.dl.playstation.net ile başlar), bu sekmeye dön.</p>
			<form method='post'><textarea name='adres' placeholder='Kopyaladığın adresi buraya yapıştır'></textarea>
			<button type='submit'>2) TV'ye gönder</button></form>""")
		val bayt = sayfa.toByteArray(Charsets.UTF_8)
		val cikti = b.getOutputStream()
		cikti.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bayt.size}\r\nConnection: close\r\n\r\n").toByteArray())
		cikti.write(bayt)
		cikti.flush()
	}

	private fun html(baslik: String, icerik: String) = """<!doctype html><html lang='tr'><head><meta charset='utf-8'>
		<meta name='viewport' content='width=device-width,initial-scale=1'><title>Dublaj Mı Bu?</title>
		<style>body{font-family:sans-serif;background:#0B0F1A;color:#fff;padding:20px;line-height:1.5}
		a.d,button{display:block;background:#FF3FA4;color:#fff;text-align:center;padding:16px;border-radius:12px;font-size:18px;text-decoration:none;border:0;width:100%;font-weight:bold}
		textarea{width:100%;height:110px;border-radius:10px;padding:10px;font-size:14px;box-sizing:border-box;margin:10px 0}
		a{color:#38D9FF}</style></head><body><h2>$baslik</h2>$icerik</body></html>"""

	/** (hesap kimliği base64, PSN adı) */
	private fun hesapAl(kod: String): Pair<String, String?>
	{
		val yetki = "Basic " + Base64.encodeToString("${PsnSabit.ISTEMCI}:${PsnSabit.SIR}".toByteArray(), Base64.NO_WRAP)
		val govde = "grant_type=authorization_code&code=" + URLEncoder.encode(kod, "UTF-8") + "&redirect_uri=" + URLEncoder.encode(YONLENDIRME, "UTF-8") + "&"
		val c = URL(JETON_URL).openConnection() as HttpURLConnection
		c.requestMethod = "POST"; c.doOutput = true; c.connectTimeout = 15000; c.readTimeout = 15000
		c.setRequestProperty("Authorization", yetki)
		c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
		c.outputStream.use { it.write(govde.toByteArray()) }
		if(c.responseCode != 200) throw Exception("jeton ${c.responseCode}")
		val jeton = JSONObject(c.inputStream.bufferedReader().readText()).getString("access_token")
		c.disconnect()
		val c2 = URL(JETON_URL + "/" + URLEncoder.encode(jeton, "UTF-8")).openConnection() as HttpURLConnection
		c2.setRequestProperty("Authorization", yetki); c2.connectTimeout = 15000; c2.readTimeout = 15000
		if(c2.responseCode != 200) throw Exception("hesap ${c2.responseCode}")
		val j = JSONObject(c2.inputStream.bufferedReader().readText())
		c2.disconnect()
		val bayt = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(j.getString("user_id").toULong().toLong()).array()
		return Base64.encodeToString(bayt, Base64.NO_WRAP) to j.optString("online_id", "").ifBlank { null }
	}
}
