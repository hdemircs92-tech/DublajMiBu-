package com.dublajmibu.tv

import android.content.Intent
import android.graphics.*
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.TextUtils
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.metallic.chiaki.common.Preferences
import com.metallic.chiaki.common.RegisteredHost
import com.metallic.chiaki.common.getDatabase
import com.metallic.chiaki.discovery.DiscoveryManager
import com.metallic.chiaki.discovery.serverMac
import com.metallic.chiaki.lib.ConnectInfo
import com.metallic.chiaki.main.MainActivity
import com.metallic.chiaki.stream.StreamActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

/** Ana panel: marka, abone ol, oyun seçimi, PS5 bağlantısı, altyazı görünümü ve diğer ayarlar. Kumandayla kullanılır. */
class PanelActivity : AppCompatActivity()
{
	companion object
	{
		val ZEMIN = Color.rgb(11, 15, 26)
		val KART = Color.rgb(22, 28, 44)
		val VURGU = Color.rgb(255, 63, 164)
		val MAVI = Color.rgb(56, 217, 255)
		val SOLUK = Color.rgb(150, 160, 185)

		val RENKLER = listOf(
			"Beyaz" to Color.WHITE, "Sarı" to Color.rgb(255, 212, 0), "Camgöbeği" to Color.rgb(56, 217, 255),
			"Pembe" to Color.rgb(255, 63, 164), "Yeşil" to Color.rgb(80, 230, 120), "Turuncu" to Color.rgb(255, 165, 61),
			"Açık gri" to Color.rgb(210, 214, 222), "Siyah" to Color.BLACK)
		val ARKA_RENKLER = listOf(
			"Lacivert" to Color.rgb(11, 15, 26), "Siyah" to Color.BLACK, "Koyu gri" to Color.rgb(40, 40, 40),
			"Gri" to Color.rgb(64, 64, 64), "Koyu mor" to Color.rgb(40, 16, 56), "Koyu yeşil" to Color.rgb(10, 40, 24))
		val YAZI_TIPLERI = listOf("Sade", "Kalın", "Dar (oyun gibi)", "Tırnaklı", "Orta kalın")
	}

	private lateinit var ayarlar: Ayarlar
	private lateinit var onizleme: KatmanView
	private lateinit var konsolYazisi: TextView
	private lateinit var oynaDugmesi: Button
	private lateinit var oyunlarSatiri: LinearLayout
	private lateinit var logo: ImageView
	private lateinit var qr: ImageView
	private lateinit var guncellemeYazisi: TextView
	private var oyunKartlari = ArrayList<View>()

	private val psnGiris = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
		konsolDurumunuYaz()
		if(ayarlar.psnHesapId != null) konsolListesiniAc()
	}

	private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		ayarlar = Ayarlar(this)
		HataKaydi.kur(this)
		// Remote Play varsayılanları: 1080p/60, H.264 (TV'lerde en uyumlu)
		try
		{
			val p = Preferences(this)
			p.resolution = if(ayarlar.cozunurluk == 1) Preferences.Resolution.RES_1080P else Preferences.Resolution.RES_720P
			p.fps = Preferences.FPS.FPS_60
			p.codec = Preferences.Codec.CODEC_H264
			p.onScreenControlsEnabled = false
			p.touchpadOnlyEnabled = false
		}
		catch(e: Exception) { }

		val kaydirma = ScrollView(this).apply { setBackgroundColor(ZEMIN); isFillViewport = true }
		val govde = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(40), dp(24), dp(40), dp(40)) }
		kaydirma.addView(govde)
		setContentView(kaydirma)

		govde.addView(ustBolum())
		govde.addView(baslik("Oyun seç"))
		oyunlarSatiri = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
		govde.addView(HorizontalScrollView(this).apply { addView(oyunlarSatiri); isHorizontalScrollBarEnabled = false })
		govde.addView(konsolBolumu())
		govde.addView(baslik("Altyazı görünümü (önizleme)"))
		govde.addView(onizlemeBolumu())
		govde.addView(ayarBolumu())
		govde.addView(altBolum())

		oyunlariCiz()
		konsolDurumunuYaz()
		lifecycleScope.launch {
			OyunKatalogu.yenile(this@PanelActivity)
			oyunlariCiz()
			markayiYukle()
			guncellemeDenetle(false)
		}
		oynaDugmesi.post { oynaDugmesi.requestFocus() }
		HataKaydi.oku(this)?.let { iz ->
			MaterialAlertDialogBuilder(this)
				.setTitle("Uygulama az önce kapandı")
				.setMessage("Bu ekranın fotoğrafını çekip gönderirsen sorunu düzeltirim:\n\n$iz")
				.setPositiveButton("Tamam", null)
				.show()
		}
	}

	override fun onResume()
	{
		super.onResume()
		konsolDurumunuYaz()
		onizleme.stilDegisti()
	}

	// ============================================================ bölümler

	private fun kartArka(renk: Int = KART, yaricap: Int = 16) = GradientDrawable().apply { setColor(renk); cornerRadius = dp(yaricap).toFloat() }

	private fun odakCercevesi(v: View, normal: Int = KART)
	{
		v.isFocusable = true
		v.background = kartArka(normal)
		v.setOnFocusChangeListener { g, odak ->
			g.background = GradientDrawable().apply {
				setColor(normal); cornerRadius = dp(16).toFloat()
				if(odak) setStroke(dp(3), VURGU)
			}
			g.animate().scaleX(if(odak) 1.03f else 1f).scaleY(if(odak) 1.03f else 1f).setDuration(120).start()
		}
	}

	private fun yazi(metin: String, boyut: Float, renk: Int = Color.WHITE, kalin: Boolean = false) = TextView(this).apply {
		text = metin; textSize = boyut; setTextColor(renk)
		if(kalin) typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
	}

	private fun baslik(metin: String) = yazi(metin, 20f, Color.WHITE, true).apply { setPadding(0, dp(22), 0, dp(10)) }

	private fun ustBolum(): View
	{
		val satir = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
		logo = ImageView(this).apply { setImageResource(com.metallic.chiaki.R.drawable.dmb_logo); scaleType = ImageView.ScaleType.FIT_CENTER }
		satir.addView(logo, LinearLayout.LayoutParams(dp(96), dp(96)))
		val metinler = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), 0, dp(20), 0) }
		metinler.addView(yazi("Dublaj Mı Bu?", 34f, Color.WHITE, true))
		metinler.addView(yazi("PS5 oyunlarına canlı Türkçe altyazı ve ekran çevirisi", 16f, SOLUK))
		satir.addView(metinler, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

		val abone = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(16), dp(12), dp(16), dp(12)) }
		odakCercevesi(abone, Color.rgb(40, 12, 18))
		qr = ImageView(this)
		abone.addView(qr, LinearLayout.LayoutParams(dp(84), dp(84)))
		val aboneMetin = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, 0, 0) }
		aboneMetin.addView(yazi("▶ YouTube'da abone ol", 18f, Color.WHITE, true))
		aboneMetin.addView(yazi("@dublajmibu", 15f, Color.rgb(255, 120, 120)))
		aboneMetin.addView(yazi("Telefonla kodu okut ya da OK'a bas", 12f, SOLUK))
		abone.addView(aboneMetin)
		abone.setOnClickListener { youtubeAc() }
		satir.addView(abone)
		qrCiz(OyunKatalogu.yerel(this).marka.aboneUrl)
		return satir
	}

	private fun qrCiz(url: String)
	{
		try
		{
			val boyut = 256
			val m = QRCodeWriter().encode(url, BarcodeFormat.QR_CODE, boyut, boyut, mapOf(EncodeHintType.MARGIN to 1))
			val b = Bitmap.createBitmap(boyut, boyut, Bitmap.Config.RGB_565)
			for(x in 0 until boyut) for(y in 0 until boyut) b.setPixel(x, y, if(m[x, y]) Color.BLACK else Color.WHITE)
			qr.setImageBitmap(b)
		}
		catch(e: Exception) { }
	}

	private fun youtubeAc()
	{
		val m = OyunKatalogu.yerel(this).marka
		val niyetler = listOf(
			Intent(Intent.ACTION_VIEW, Uri.parse(m.aboneUrl)).setPackage("com.google.android.youtube.tv"),
			Intent(Intent.ACTION_VIEW, Uri.parse(m.aboneUrl)))
		for(n in niyetler)
		{
			try { startActivity(n); return } catch(e: Exception) { }
		}
		Toast.makeText(this, "QR kodu telefonla okutarak abone olabilirsin.", Toast.LENGTH_LONG).show()
	}

	private suspend fun markayiYukle()
	{
		val m = OyunKatalogu.yerel(this).marka
		qrCiz(m.aboneUrl)
		val url = m.logoUrl ?: return
		OyunKatalogu.resimIndir(this, url, "logo")?.let { logo.setImageBitmap(it) }
	}

	// ---------------------------------------------------------------- oyunlar

	private fun oyunlariCiz()
	{
		oyunlarSatiri.removeAllViews()
		oyunKartlari.clear()
		val katalog = OyunKatalogu.yerel(this)
		for(oyun in katalog.oyunlar)
		{
			val secili = oyun.id == ayarlar.seciliOyun
			val renk = try { Color.parseColor(oyun.renk) } catch(e: Exception) { VURGU }
			val kart = FrameLayout(this).apply { setPadding(dp(18), dp(14), dp(18), dp(14)) }
			odakCercevesi(kart, if(secili) Color.argb(255, Color.red(renk) / 3, Color.green(renk) / 3, Color.blue(renk) / 3) else KART)
			val kapak = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; alpha = 0.55f }
			kart.addView(kapak, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
			val ic = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
			ic.addView(yazi(oyun.kisaAd, 30f, renk, true))
			ic.addView(yazi(oyun.ad, 14f, Color.WHITE))
			val veriDurumu = when
			{
				OyunKatalogu.veriGuncelMi(this, oyun) -> "✓ Hazır çeviri yüklü"
				oyun.veriUrl == null -> "Canlı çeviri"
				OyunKatalogu.veriVarMi(this, oyun.id) -> "Hazır çeviri güncellenecek"
				else -> "Hazır çeviri ilk oyunda iner" + if(oyun.veriBoyutMb > 0) " (${oyun.veriBoyutMb} MB)" else ""
			}
			ic.addView(yazi(veriDurumu, 12f, SOLUK))
			if(secili) ic.addView(yazi("SEÇİLİ", 12f, renk, true))
			kart.addView(ic)
			kart.setOnClickListener {
				ayarlar.seciliOyun = oyun.id
				oyunlariCiz()
				oynaDugmesi.requestFocus()
			}
			oyunlarSatiri.addView(kart, LinearLayout.LayoutParams(dp(300), dp(150)).apply { rightMargin = dp(16) })
			oyunKartlari.add(kart)
			oyun.kapakUrl?.let { u -> lifecycleScope.launch { OyunKatalogu.resimIndir(this@PanelActivity, u, "kapak_${oyun.id}")?.let { kapak.setImageBitmap(it) } } }
		}
	}

	// ---------------------------------------------------------------- konsol

	private fun konsolBolumu(): View
	{
		val satir = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(24), 0, 0) }
		oynaDugmesi = Button(this).apply {
			text = "▶  OYNA"
			textSize = 24f
			setTextColor(Color.WHITE)
			typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
			setPadding(dp(40), dp(16), dp(40), dp(16))
			isAllCaps = false
		}
		odakCercevesi(oynaDugmesi, VURGU)
		oynaDugmesi.setOnClickListener { oyna() }
		satir.addView(oynaDugmesi)

		val ps5 = Button(this).apply { text = "PS5 bağlantısı"; setTextColor(Color.WHITE); textSize = 16f; isAllCaps = false; setPadding(dp(24), dp(12), dp(24), dp(12)) }
		odakCercevesi(ps5)
		ps5.setOnClickListener { if(ayarlar.psnHesapId == null) psnGirisAc() else konsolListesiniAc() }
		satir.addView(ps5, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(20) })

		konsolYazisi = yazi("", 15f, SOLUK).apply { setPadding(dp(24), 0, 0, 0) }
		satir.addView(konsolYazisi, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
		return satir
	}

	private fun konsolDurumunuYaz()
	{
		lifecycleScope.launch {
			val kayitli = try { withContext(Dispatchers.IO) { getDatabase(this@PanelActivity).registeredHostDao().getAll().first() } } catch(e: Exception) { emptyList() }
			konsolYazisi.text = when
			{
				ayarlar.psnHesapId == null -> "İlk kurulum: önce PlayStation hesabınla giriş, sonra PS5 eşleştirmesi (bir kez, 1 dakika)."
				kayitli.isEmpty() -> "PlayStation girişi tamam${ayarlar.psnHesapAdi?.let { " ($it)" } ?: ""}. Sırada PS5 eşleştirmesi var."
				else -> "Eşleşmiş PS5: ${kayitli.first().serverNickname ?: "PS5"}  •  Hesap: ${ayarlar.psnHesapAdi ?: "-"}"
			}
		}
	}

	private fun psnGirisAc()
	{
		MaterialAlertDialogBuilder(this)
			.setTitle("1. adım: PlayStation girişi")
			.setMessage("Remote Play için PlayStation hesabınla bir kez giriş yapman gerekiyor. En kolayı telefonla: TV'de çıkan QR kodu okut, girişi telefonda yap. Giriş Sony'nin kendi sayfasında olur; şifren bu uygulamaya gelmez.")
			.setPositiveButton("Telefonla giriş (QR)") { _, _ -> psnGiris.launch(Intent(this, QrGirisActivity::class.java)) }
			.setNeutralButton("TV'de giriş") { _, _ -> psnGiris.launch(Intent(this, PsnGirisActivity::class.java)) }
			.setNegativeButton("Vazgeç", null)
			.show()
	}

	/** Giriş sayfası TV'de açılmazsa: PC'deki PSN_HESAP_KIMLIGI.bat'ın verdiği 12 karakterlik kimlik elle yazılır. */
	private fun kimlikElleGir()
	{
		val kutu = EditText(this).apply { hint = "Örnek: AbCdEfGhIjk="; setSingleLine(true) }
		MaterialAlertDialogBuilder(this)
			.setTitle("PlayStation hesap kimliği")
			.setMessage("PC'de DublajMiBu klasöründeki PSN_HESAP_KIMLIGI.bat dosyasını çalıştır; ekranda çıkan 12 karakterlik kimliği buraya yaz (büyük/küçük harf önemli).")
			.setView(kutu)
			.setPositiveButton("Kaydet") { _, _ ->
				val k = kutu.text.toString().trim()
				val gecerli = try { android.util.Base64.decode(k, android.util.Base64.DEFAULT).size == 8 } catch(e: Exception) { false }
				if(!gecerli) Toast.makeText(this, "Kimlik geçersiz görünüyor, yeniden dene.", Toast.LENGTH_LONG).show()
				else
				{
					ayarlar.psnHesapId = k
					konsolDurumunuYaz()
					konsolListesiniAc()
				}
			}
			.setNegativeButton("Vazgeç", null)
			.show()
	}

	private fun konsolListesiniAc()
	{
		MaterialAlertDialogBuilder(this)
			.setTitle("2. adım: PS5'i eşleştir")
			.setMessage("1) PS5'te: Ayarlar → Sistem → Remote Play → Cihazı Bağla. Ekranda 8 haneli kod çıkacak.\n" +
				"2) Açılacak listede PS5'ini seç (TV ile aynı ağda olmalı), PS5 seçili kalsın, kodu yaz ve onayla.\n\n" +
				"Bundan sonra yalnız OYNA'ya basman yeter.")
			.setPositiveButton("Devam") { _, _ -> lifecycleScope.launch { eslestirmeyiAc() } }
			.setNegativeButton("Vazgeç", null)
			.show()
	}

	/** PS5'i ağda bulur ve doğrudan eşleştirme ekranını açar (konsol listesi ekranı atlanır). */
	private suspend fun eslestirmeyiAc()
	{
		val bekle = MaterialAlertDialogBuilder(this).setMessage("PS5 ağda aranıyor...").setCancelable(false).show()
		val kesif = DiscoveryManager()
		var adres: String? = null
		try
		{
			kesif.active = true
			kesif.resume()
			adres = withTimeoutOrNull(5000) {
				var a: String? = null
				while(a == null)
				{
					a = kesif.discoveredHosts.value.firstOrNull { it.hostAddr != null && it.isPS5 }?.hostAddr
						?: kesif.discoveredHosts.value.firstOrNull { it.hostAddr != null }?.hostAddr
					if(a == null) delay(200)
				}
				a
			}
		}
		catch(e: Exception) { }
		finally
		{
			try { kesif.dispose() } catch(e: Exception) { }
			bekle.dismiss()
		}
		val niyet = Intent(this, com.metallic.chiaki.regist.RegistActivity::class.java)
		if(adres != null)
		{
			ayarlar.sonKonsolKaydet(adres, true, ayarlar.sonKonsolKayitId)
			niyet.putExtra(com.metallic.chiaki.regist.RegistActivity.EXTRA_HOST, adres)
			niyet.putExtra(com.metallic.chiaki.regist.RegistActivity.EXTRA_BROADCAST, false)
		}
		else Toast.makeText(this, "PS5 ağda bulunamadı; eşleştirme ekranı tüm ağda arayacak.", Toast.LENGTH_LONG).show()
		startActivity(niyet)
	}

	private fun oyna()
	{
		val oyun = OyunKatalogu.oyun(this, ayarlar.seciliOyun)
		if(oyun == null) { Toast.makeText(this, "Önce bir oyun seç.", Toast.LENGTH_SHORT).show(); return }
		if(ayarlar.psnHesapId == null) { psnGirisAc(); return }
		lifecycleScope.launch {
			// Hazır çeviri yoksa / eskiyse önce indir
			if(oyun.veriUrl != null && !OyunKatalogu.veriGuncelMi(this@PanelActivity, oyun))
			{
				if(!veriIndir(oyun) && !OyunKatalogu.veriVarMi(this@PanelActivity, oyun.id))
					Toast.makeText(this@PanelActivity, "Hazır çeviri inmedi; canlı çeviriyle devam ediliyor.", Toast.LENGTH_LONG).show()
			}
			val kayitlilar = try { withContext(Dispatchers.IO) { getDatabase(this@PanelActivity).registeredHostDao().getAll().first() } } catch(e: Exception) { emptyList() }
			if(kayitlilar.isEmpty()) { konsolListesiniAc(); return@launch }
			val kayit = kayitlilar.firstOrNull { it.id == ayarlar.sonKonsolKayitId } ?: kayitlilar.first()
			baglan(kayit)
		}
	}

	private suspend fun veriIndir(oyun: OyunKatalogu.Oyun): Boolean
	{
		val ilerleme = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply { max = 100; isIndeterminate = true; setPadding(dp(24), dp(12), dp(24), dp(12)) }
		val d = MaterialAlertDialogBuilder(this)
			.setTitle("${oyun.kisaAd} hazır çevirisi iniyor")
			.setMessage("Bir kez iner; sonra altyazılar beklemeden gelir.")
			.setView(ilerleme)
			.setCancelable(false)
			.show()
		val sonuc = OyunKatalogu.veriIndir(this, oyun) { y -> runOnUiThread { if(y >= 0) { ilerleme.isIndeterminate = false; ilerleme.progress = y } } }
		d.dismiss()
		oyunlariCiz()
		return sonuc
	}

	private suspend fun baglan(kayit: RegisteredHost)
	{
		val bekle = MaterialAlertDialogBuilder(this).setMessage("PS5 aranıyor...").setCancelable(false).show()
		val kesif = DiscoveryManager()
		var adres: String? = null
		var uyuyor = false
		try
		{
			kesif.active = true
			kesif.resume()
			adres = withTimeoutOrNull(3500) {
				var bulunan: String? = null
				while(bulunan == null)
				{
					val h = kesif.discoveredHosts.value.firstOrNull { it.serverMac == kayit.serverMac }
					if(h?.hostAddr != null)
					{
						uyuyor = h.state == com.metallic.chiaki.lib.DiscoveryHost.State.STANDBY
						bulunan = h.hostAddr
					}
					else delay(150)
				}
				bulunan
			}
			val hedef = adres ?: ayarlar.sonKonsolAdres
			if(hedef == null)
			{
				bekle.dismiss()
				kesif.dispose()
				MaterialAlertDialogBuilder(this)
					.setTitle("PS5 bulunamadı")
					.setMessage("PS5 açık (ya da dinlenme modunda) ve TV ile aynı ağda olmalı. Konsol listesinden elle seçebilirsin.")
					.setPositiveButton("Konsol listesi") { _, _ -> startActivity(Intent(this, MainActivity::class.java)) }
					.setNegativeButton("Tamam", null)
					.show()
				return
			}
			if(uyuyor || adres == null)
			{
				bekle.setMessage("PS5 uyandırılıyor...")
				kesif.sendWakeup(hedef, kayit.rpRegistKey, kayit.target.isPS5)
				if(uyuyor) delay(9000)
			}
			bekle.dismiss()
			kesif.dispose()
			ayarlar.sonKonsolKaydet(hedef, kayit.target.isPS5, kayit.id)
			val bilgi = ConnectInfo(kayit.target.isPS5, hedef, kayit.rpRegistKey, kayit.rpKey, Preferences(this).videoProfile)
			if(ayarlar.gorunumKipi == 3) seffafBaslat(bilgi)
			else startActivity(Intent(this, OyunActivity::class.java).putExtra(StreamActivity.EXTRA_CONNECT_INFO, bilgi))
		}
		catch(e: Exception)
		{
			bekle.dismiss()
			kesif.dispose()
			Toast.makeText(this, "Bağlanılamadı: ${e.message}", Toast.LENGTH_LONG).show()
		}
	}

	/** TV'nin kendi HDMI ekranını (PS5) açar, üstüne arkası görünen oyun penceremizi koyar. */
	private fun seffafBaslat(bilgi: ConnectInfo)
	{
		val oyunNiyeti = Intent(this, SeffafOyunActivity::class.java)
			.putExtra(StreamActivity.EXTRA_CONNECT_INFO, bilgi)
			.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
		val yonetici = getSystemService(TV_INPUT_SERVICE) as? android.media.tv.TvInputManager
		val girisler = try { yonetici?.tvInputList ?: emptyList() } catch(e: Exception) { emptyList<android.media.tv.TvInputInfo>() }
		val hdmi = girisler.firstOrNull { it.id == ayarlar.hdmiGirisi } ?: girisler.firstOrNull { it.type == android.media.tv.TvInputInfo.TYPE_HDMI }
		if(hdmi != null)
		{
			val hdmiNiyeti = Intent(Intent.ACTION_VIEW, android.media.tv.TvContract.buildChannelUriForPassthroughInput(hdmi.id))
				.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
			try
			{
				startActivities(arrayOf(hdmiNiyeti, oyunNiyeti))
				return
			}
			catch(e: Exception) { }
		}
		Toast.makeText(this, "TV'nin HDMI ekranı açılamadı. Kumandadan PS5'in bağlı olduğu kaynağa geç.", Toast.LENGTH_LONG).show()
		startActivity(oyunNiyeti)
	}

	// ---------------------------------------------------------------- önizleme

	private fun onizlemeBolumu(): View
	{
		val cerceve = FrameLayout(this)
		val arka = View(this).apply {
			background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(Color.rgb(255, 120, 80), Color.rgb(180, 40, 140), Color.rgb(20, 30, 70))).apply { cornerRadius = dp(12).toFloat() }
		}
		cerceve.addView(arka, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		onizleme = KatmanView(this)
		cerceve.addView(onizleme, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		onizleme.altyaziGoster(listOf(
			KatmanView.AltyaziSatiri("Lucia", "Bu iş bitince gerçekten her şeyi geride bırakacağız, söz ver bana."),
			KatmanView.AltyaziSatiri("Jason", "Söz veriyorum. Son bir iş, sonra Leonida'dan gidiyoruz.")),
			RectF(0.2f, 0.80f, 0.8f, 0.9f))
		onizleme.ekranGoster(listOf(
			KatmanView.EkranYazisi(RectF(0.05f, 0.08f, 0.30f, 0.13f), "Banka soygununa hazırlan", Color.rgb(20, 22, 30), Color.WHITE, false),
			KatmanView.EkranYazisi(RectF(0.05f, 0.15f, 0.26f, 0.19f), "Raul'un ekibiyle buluş", Color.rgb(20, 22, 30), Color.rgb(255, 212, 0), false)))
		val sar = LinearLayout(this).apply { gravity = Gravity.CENTER_HORIZONTAL }
		sar.addView(cerceve, LinearLayout.LayoutParams(dp(720), dp(405)))
		return sar
	}

	// ---------------------------------------------------------------- ayarlar

	/** Kumandayla değiştirilen satır: sol/sağ değeri değiştirir, OK bir sonrakine geçer. */
	private inner class Satir(etiket: String, private val degerler: () -> List<String>, private val al: () -> Int, private val ver: (Int) -> Unit) : LinearLayout(this@PanelActivity)
	{
		private val deger = yazi("", 17f, MAVI, true).apply { gravity = Gravity.END }

		init
		{
			orientation = HORIZONTAL
			gravity = Gravity.CENTER_VERTICAL
			setPadding(dp(20), dp(14), dp(20), dp(14))
			odakCercevesi(this)
			addView(yazi(etiket, 17f), LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
			addView(deger)
			yenile()
			setOnClickListener { degistir(1) }
			setOnKeyListener { _, kod, e ->
				if(e.action != KeyEvent.ACTION_DOWN) return@setOnKeyListener false
				when(kod)
				{
					KeyEvent.KEYCODE_DPAD_LEFT -> { degistir(-1); true }
					KeyEvent.KEYCODE_DPAD_RIGHT -> { degistir(1); true }
					else -> false
				}
			}
		}

		fun yenile()
		{
			val d = degerler()
			deger.text = "◀  " + (d.getOrNull(al()) ?: "?") + "  ▶"
		}

		private fun degistir(yon: Int)
		{
			val n = degerler().size
			ver(((al() + yon) % n + n) % n)
			yenile()
			onizleme.stilDegisti()
		}
	}

	private fun ayarBolumu(): View
	{
		val k = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
		fun ekle(v: View) = k.addView(v, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(8) })
		val evetHayir = { listOf("Kapalı", "Açık") }

		k.addView(baslik("Altyazı"))
		val konumlar = (60..96 step 2).toList()
		ekle(Satir("Altyazının yeri (aşağı / yukarı)", { konumlar.map { "%${it}" } },
			{ konumlar.indexOfFirst { it >= ayarlar.altyaziKonum }.coerceAtLeast(0) }, { ayarlar.altyaziKonum = konumlar[it] }))
		val boyutlar = (20..64 step 2).toList()
		ekle(Satir("Yazı boyutu", { boyutlar.map { it.toString() } },
			{ boyutlar.indexOfFirst { it >= ayarlar.altyaziBoyut }.coerceAtLeast(0) }, { ayarlar.altyaziBoyut = boyutlar[it] }))
		ekle(Satir("Yazı tipi", { YAZI_TIPLERI }, { ayarlar.yaziTipi.coerceIn(0, YAZI_TIPLERI.size - 1) }, { ayarlar.yaziTipi = it }))
		ekle(Satir("Yazı rengi", { RENKLER.map { it.first } }, { RENKLER.indexOfFirst { it.second == ayarlar.yaziRengi }.coerceAtLeast(0) }, { ayarlar.yaziRengi = RENKLER[it].second }))
		ekle(Satir("Konuşan adının rengi", { RENKLER.map { it.first } }, { RENKLER.indexOfFirst { it.second == ayarlar.isimRengi }.coerceAtLeast(0) }, { ayarlar.isimRengi = RENKLER[it].second }))
		ekle(Satir("Arka fon rengi", { ARKA_RENKLER.map { it.first } }, { ARKA_RENKLER.indexOfFirst { it.second == ayarlar.arkaRengi }.coerceAtLeast(0) }, { ayarlar.arkaRengi = ARKA_RENKLER[it].second }))
		val opaklar = (0..100 step 10).toList()
		ekle(Satir("Arka fon koyuluğu", { opaklar.map { if(it == 0) "Yok (konturlu yazı)" else "%$it" } },
			{ opaklar.indexOfFirst { it >= ayarlar.arkaOpaklik }.coerceAtLeast(0) }, { ayarlar.arkaOpaklik = opaklar[it] }))
		ekle(Satir("İngilizce altyazıyı kapat", evetHayir, { if(ayarlar.ingilizceyiKapat) 1 else 0 }, { ayarlar.ingilizceyiKapat = it == 1 }))
		ekle(Satir("Konuşanın adını göster", evetHayir, { if(ayarlar.konusanGoster) 1 else 0 }, { ayarlar.konusanGoster = it == 1 }))
		ekle(Satir("Altyazı çevirisi", evetHayir, { if(ayarlar.altyaziCevirisi) 1 else 0 }, { ayarlar.altyaziCevirisi = it == 1 }))

		k.addView(baslik("Ekran çevirisi"))
		ekle(Satir("Menü, görev ve telefon yazıları", evetHayir, { if(ayarlar.ekranCevirisi) 1 else 0 }, { ayarlar.ekranCevirisi = it == 1 }))
		ekle(Satir("Hazır çeviride olmayanları cihaz çevirsin", evetHayir, { if(ayarlar.cihazCevirmeni) 1 else 0 }, { ayarlar.cihazCevirmeni = it == 1 }))

		k.addView(baslik("Görüntü ve ses"))
		ekle(Satir("Görüntü", { listOf("Otomatik (önce HDMI)", "HDMI (uygulamanın içinde)", "Remote Play görüntüsü", "HDMI üstüne şeffaf katman (deneysel)") },
			{ ayarlar.gorunumKipi }, { ayarlar.gorunumKipi = it }))
		ekle(Satir("HDMI kipinde ses", { listOf("TV'nin HDMI sesi (önerilen)", "Remote Play sesi") }, { ayarlar.hdmiSesKaynagi }, { ayarlar.hdmiSesKaynagi = it }))
		ekle(Satir("Remote Play kalitesi", { listOf("720p (zayıf Wi-Fi)", "1080p (daha net okuma)") }, { ayarlar.cozunurluk }, {
			ayarlar.cozunurluk = it
			try { Preferences(this).resolution = if(it == 1) Preferences.Resolution.RES_1080P else Preferences.Resolution.RES_720P } catch(e: Exception) { }
		}))
		ekle(Satir("Tanılama bilgisi (ekranın altında)", evetHayir, { if(ayarlar.tanilamaAcik) 1 else 0 }, { ayarlar.tanilamaAcik = it == 1 }))

		val sifirla = Button(this).apply { text = "Altyazı görünümünü varsayılana döndür"; isAllCaps = false; setTextColor(Color.WHITE) }
		odakCercevesi(sifirla)
		sifirla.setOnClickListener {
			ayarlar.altyaziStiliniSifirla()
			for(i in 0 until k.childCount) (k.getChildAt(i) as? Satir)?.yenile()
			onizleme.stilDegisti()
		}
		ekle(sifirla)
		return k
	}

	// ---------------------------------------------------------------- alt bölüm

	private fun altBolum(): View
	{
		val k = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(0, dp(24), 0, 0) }
		guncellemeYazisi = yazi("Sürüm ${Guncelleyici.mevcutAd}", 14f, SOLUK)
		k.addView(guncellemeYazisi)
		val satir = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(0, dp(10), 0, 0) }
		val guncelle = Button(this).apply { text = "Güncellemeleri denetle"; isAllCaps = false; setTextColor(Color.WHITE) }
		odakCercevesi(guncelle)
		guncelle.setOnClickListener { lifecycleScope.launch { guncellemeDenetle(true) } }
		satir.addView(guncelle)
		val cikis = Button(this).apply { text = "PlayStation hesabını değiştir"; isAllCaps = false; setTextColor(Color.WHITE) }
		odakCercevesi(cikis)
		cikis.setOnClickListener { psnGirisAc() }
		satir.addView(cikis, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { leftMargin = dp(16) })
		k.addView(satir)
		k.addView(yazi("Dublaj Mı Bu? bağımsız bir hayran projesidir; Sony, Rockstar Games veya Take-Two ile bağlantısı yoktur. " +
			"Remote Play altyapısı açık kaynak chiaki-ng projesine dayanır (AGPL-3.0); kaynak kodu: github.com/${OyunKatalogu.DEPO}", 12f, SOLUK).apply { setPadding(0, dp(16), 0, 0) })
		return k
	}

	private suspend fun guncellemeDenetle(elle: Boolean)
	{
		if(elle) guncellemeYazisi.text = "Denetleniyor..."
		val yeni = Guncelleyici.denetle()
		if(yeni == null)
		{
			guncellemeYazisi.text = "Sürüm ${Guncelleyici.mevcutAd}" + if(elle) "  •  En güncel sürümü kullanıyorsun." else ""
			return
		}
		guncellemeYazisi.text = "Sürüm ${Guncelleyici.mevcutAd}  •  Yeni sürüm var: ${yeni.ad}"
		MaterialAlertDialogBuilder(this)
			.setTitle("Yeni sürüm hazır")
			.setMessage("${yeni.ad}\nİndirip kurmak ister misin? Ayarların ve eşleşmen korunur.")
			.setPositiveButton("Güncelle") { _, _ ->
				lifecycleScope.launch {
					try
					{
						val ok = Guncelleyici.indirVeKur(this@PanelActivity, yeni) { y -> runOnUiThread { guncellemeYazisi.text = "Güncelleme iniyor: %$y" } }
						if(!ok) Toast.makeText(this@PanelActivity, "Açılan ekranda bu uygulamaya izin ver, sonra yeniden 'Güncelle'ye bas.", Toast.LENGTH_LONG).show()
					}
					catch(e: Exception) { guncellemeYazisi.text = "Güncelleme inmedi: ${e.message}" }
				}
			}
			.setNegativeButton("Sonra", null)
			.show()
	}
}
