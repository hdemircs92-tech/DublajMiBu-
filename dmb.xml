package com.dublajmibu.tv

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.net.Uri
import android.os.Bundle
import android.util.Base64
import android.view.Gravity
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** PlayStation hesabıyla giriş: Remote Play eşleştirmesi için gereken hesap kimliğini kendiliğinden alır.
 *  (Remote Play'in resmi giriş sayfası kullanılır; şifre bu uygulamaya hiç gelmez, yalnız Sony'nin sayfasına yazılır.) */
class PsnGirisActivity : AppCompatActivity()
{
	companion object
	{
		// Remote Play'in herkese açık istemci kimliği: derleme sırasında chiaki-ng kaynağından alınır (PsnSabit.kt)
		private const val ISTEMCI = PsnSabit.ISTEMCI
		private const val ISTEMCI_SIR = PsnSabit.SIR
		private const val YONLENDIRME = "https://remoteplay.dl.playstation.net/remoteplay/redirect"
		private const val JETON_URL = "https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/token"
		private const val GIRIS_URL = "https://auth.api.sonyentertainmentnetwork.com/2.0/oauth/authorize?service_entity=urn:service-entity:psn" +
			"&response_type=code&client_id=$ISTEMCI&redirect_uri=$YONLENDIRME&scope=psn:clientapp&request_locale=tr_TR&ui=pr" +
			"&service_logo=ps&layout_type=popup&smcid=remoteplay&prompt=always&PlatformPrivacyWs1=minimal&"
	}

	private lateinit var durum: TextView
	private var bitti = false

	@SuppressLint("SetJavaScriptEnabled")
	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		val kok = FrameLayout(this).apply { setBackgroundColor(Color.rgb(11, 15, 26)) }
		val web = WebView(this)
		durum = TextView(this).apply {
			setTextColor(Color.WHITE); textSize = 20f; gravity = Gravity.CENTER
			text = "PlayStation girişi açılıyor..."
			setBackgroundColor(Color.argb(200, 11, 15, 26))
		}
		kok.addView(web, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		kok.addView(durum, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM))
		setContentView(kok)

		CookieManager.getInstance().removeAllCookies(null)
		CookieManager.getInstance().setAcceptCookie(true)
		CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
		web.settings.javaScriptEnabled = true
		web.settings.domStorageEnabled = true
		web.settings.loadWithOverviewMode = true
		web.settings.useWideViewPort = true
		// Bazı TV'lerin eski tarayıcı kimliğini Sony'nin giriş sayfası reddediyor: masaüstü Chrome gibi görün
		web.settings.userAgentString = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
		web.webViewClient = object : WebViewClient()
		{
			override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = yakala(request.url.toString())
			@Deprecated("eski Android sürümleri için")
			override fun shouldOverrideUrlLoading(view: WebView, url: String): Boolean = yakala(url)
			override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) { yakala(url) }
			override fun onReceivedError(view: WebView, request: android.webkit.WebResourceRequest, error: android.webkit.WebResourceError)
			{
				if(request.isForMainFrame && !bitti && !request.url.toString().startsWith(YONLENDIRME))
					durum.text = "Sayfa açılamadı (${error.description}). Geri tuşuyla çıkıp 'Kimliği elle gir' yolunu kullanabilirsin."
			}
			override fun onPageFinished(view: WebView, url: String)
			{
				if(!bitti) durum.text = "PlayStation hesabınla giriş yap (kumandayla yazabilirsin). Şifren yalnız Sony'nin sayfasına gider."
			}
		}
		web.requestFocus()
		web.loadUrl(GIRIS_URL)
	}

	private fun yakala(url: String): Boolean
	{
		if(!url.startsWith(YONLENDIRME)) return false
		if(bitti) return true
		val kod = Uri.parse(url).getQueryParameter("code")
		if(kod.isNullOrBlank())
		{
			durum.text = "Giriş tamamlanamadı. Geri tuşuyla çıkıp yeniden dene."
			return true
		}
		bitti = true
		durum.text = "Hesap bilgisi alınıyor..."
		lifecycleScope.launch {
			val sonuc = withContext(Dispatchers.IO) { try { hesapAl(kod) } catch(e: Exception) { null } }
			if(sonuc == null)
			{
				durum.text = "Hesap bilgisi alınamadı. İnternet bağlantını kontrol edip yeniden dene."
				bitti = false
				return@launch
			}
			val a = Ayarlar(this@PsnGirisActivity)
			a.psnHesapId = sonuc.first
			a.psnHesapAdi = sonuc.second
			durum.text = "Giriş tamam: ${sonuc.second ?: ""}"
			setResult(Activity.RESULT_OK)
			finish()
		}
		return true
	}

	/** (hesap kimliği base64, PSN adı) */
	private fun hesapAl(kod: String): Pair<String, String?>
	{
		val yetki = "Basic " + Base64.encodeToString("$ISTEMCI:$ISTEMCI_SIR".toByteArray(), Base64.NO_WRAP)
		val govde = "grant_type=authorization_code&code=" + URLEncoder.encode(kod, "UTF-8") + "&redirect_uri=" + URLEncoder.encode(YONLENDIRME, "UTF-8") + "&"
		val c = URL(JETON_URL).openConnection() as HttpURLConnection
		c.requestMethod = "POST"
		c.doOutput = true
		c.connectTimeout = 15000; c.readTimeout = 15000
		c.setRequestProperty("Authorization", yetki)
		c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
		c.outputStream.use { it.write(govde.toByteArray()) }
		if(c.responseCode != 200) throw Exception("jeton ${c.responseCode}")
		val jeton = JSONObject(c.inputStream.bufferedReader().readText()).getString("access_token")
		c.disconnect()

		val c2 = URL(JETON_URL + "/" + URLEncoder.encode(jeton, "UTF-8")).openConnection() as HttpURLConnection
		c2.setRequestProperty("Authorization", yetki)
		c2.connectTimeout = 15000; c2.readTimeout = 15000
		if(c2.responseCode != 200) throw Exception("hesap ${c2.responseCode}")
		val j = JSONObject(c2.inputStream.bufferedReader().readText())
		c2.disconnect()
		val kimlik = j.getString("user_id").toULong()
		val bayt = ByteBuffer.allocate(8).order(ByteOrder.LITTLE_ENDIAN).putLong(kimlik.toLong()).array()
		return Base64.encodeToString(bayt, Base64.NO_WRAP) to j.optString("online_id", "").ifBlank { null }
	}
}
