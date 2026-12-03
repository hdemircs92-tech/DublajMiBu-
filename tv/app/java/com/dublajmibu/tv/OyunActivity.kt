package com.dublajmibu.tv

import android.content.Context
import android.graphics.Color
import android.graphics.SurfaceTexture
import android.media.tv.TvContract
import android.media.tv.TvInputInfo
import android.media.tv.TvInputManager
import android.media.tv.TvView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.IntentCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Observer
import androidx.lifecycle.ViewModelProvider
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.metallic.chiaki.common.ext.viewModelFactory
import com.metallic.chiaki.lib.ConnectInfo
import com.metallic.chiaki.session.*
import com.metallic.chiaki.stream.StreamActivity
import com.metallic.chiaki.stream.StreamViewModel

/** Oyun ekranı. PS5'e Remote Play ile bağlanır. Görüntü mümkünse TV'nin HDMI girişinden (PS5'in kendi kalitesi) gösterilir;
 *  Remote Play görüntüsü yalnız okumak için kullanılır. TV HDMI'ı uygulamaya vermezse Remote Play görüntüsüyle oynanır. */
open class OyunActivity : AppCompatActivity()
{
	companion object { private const val TAG = "DmbOyun" }

	/** Şeffaf katman kipi: TV'nin kendi HDMI ekranının üstünde, arkası görünen pencere (SeffafOyunActivity). */
	protected open val seffaf: Boolean = false

	private lateinit var ayarlar: Ayarlar
	private lateinit var viewModel: StreamViewModel
	private lateinit var kok: FrameLayout
	private lateinit var akis: TextureView
	private lateinit var katman: KatmanView
	private lateinit var durum: TextView
	private var tvView: TvView? = null
	private var okuyucu: GoruntuOkuyucu? = null
	private var depo: CeviriDeposu? = null
	private val el = Handler(Looper.getMainLooper())

	@Volatile private var kareGeldi = false
	private var hdmiKipi = false
	private var hdmiAdaylar: List<String> = emptyList()
	private var hdmiSira = 0
	private var diyalog: androidx.appcompat.app.AlertDialog? = null

	override fun onCreate(savedInstanceState: Bundle?)
	{
		super.onCreate(savedInstanceState)
		ayarlar = Ayarlar(this)
		val baglanti = IntentCompat.getParcelableExtra(intent, StreamActivity.EXTRA_CONNECT_INFO, ConnectInfo::class.java)
		if(baglanti == null) { finish(); return }

		window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
		WindowCompat.setDecorFitsSystemWindows(window, false)
		WindowCompat.getInsetsController(window, window.decorView).let {
			it.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
			it.hide(WindowInsetsCompat.Type.systemBars())
		}

		kok = FrameLayout(this).apply { setBackgroundColor(if(seffaf) Color.TRANSPARENT else Color.BLACK) }
		if(seffaf) window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(Color.TRANSPARENT))
		akis = TextureView(this)
		katman = KatmanView(this)
		durum = TextView(this).apply {
			setTextColor(Color.WHITE); textSize = 22f; gravity = Gravity.CENTER
			setShadowLayer(6f, 0f, 0f, Color.BLACK)
			setPadding(40, 20, 40, 20)
			text = "PS5'e bağlanılıyor..."
		}
		kok.addView(akis, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		kok.addView(katman, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		kok.addView(durum, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
		setContentView(kok)

		// Remote Play oturumu (chiaki-ng)
		viewModel = ViewModelProvider(this, viewModelFactory { StreamViewModel(application, baglanti) })[StreamViewModel::class.java]
		viewModel.input.observe(this)
		viewModel.session.attachToTextureView(akis)
		val chiakiDinleyici = akis.surfaceTextureListener
		akis.surfaceTextureListener = object : TextureView.SurfaceTextureListener
		{
			override fun onSurfaceTextureAvailable(st: SurfaceTexture, w: Int, h: Int)
			{
				st.setDefaultBufferSize(1920, 1080)
				chiakiDinleyici?.onSurfaceTextureAvailable(st, w, h)
			}
			override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, w: Int, h: Int) { chiakiDinleyici?.onSurfaceTextureSizeChanged(st, w, h) }
			override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean = chiakiDinleyici?.onSurfaceTextureDestroyed(st) ?: true
			override fun onSurfaceTextureUpdated(st: SurfaceTexture)
			{
				if(!kareGeldi)
				{
					kareGeldi = true
					el.post { ilkKare() }
				}
			}
		}
		viewModel.session.state.observe(this, Observer { durumDegisti(it) })

		// Okuyucu
		val oyun = OyunKatalogu.oyun(this, ayarlar.seciliOyun)
		if(oyun != null)
		{
			val d = CeviriDeposu(this, oyun.id)
			d.cevirmeniHazirla(ayarlar.cihazCevirmeni)
			depo = d
			okuyucu = GoruntuOkuyucu(oyun, d, katman, ayarlar) { bmp ->
				if(kareGeldi && akis.isAvailable) { akis.getBitmap(bmp); true } else false
			}
			if(!d.hazirVeriVar) Log.w(TAG, "hazır veri yok: ${oyun.id}")
		}

		// Görüntü kipi
		when(ayarlar.gorunumKipi)
		{
			2 -> akisKipi(null)
			else -> if(seffaf) seffafKip() else hdmiDene()
		}
	}

	// ------------------------------------------------------------------ HDMI

	private fun hdmiDene()
	{
		val yonetici = getSystemService(Context.TV_INPUT_SERVICE) as? TvInputManager
		val girisler = try { yonetici?.tvInputList ?: emptyList() } catch(e: Exception) { emptyList<TvInputInfo>() }
		val hdmiler = girisler.filter { it.type == TvInputInfo.TYPE_HDMI }.map { it.id }
		if(hdmiler.isEmpty())
		{
			akisKipi(if(ayarlar.gorunumKipi == 1) "Bu cihazda uygulamaya açık bir HDMI girişi bulunamadı. Remote Play görüntüsüyle oynuyorsun." else null)
			return
		}
		val kayitli = ayarlar.hdmiGirisi
		hdmiAdaylar = if(kayitli != null && kayitli in hdmiler) listOf(kayitli) + (hdmiler - kayitli) else hdmiler
		hdmiSira = 0
		val tv = TvView(this)
		tvView = tv
		kok.addView(tv, 0, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
		// Remote Play görüntüsü yalnız okunur: köşede 2 piksel (çizilmeye devam etsin diye görünür kalır)
		gizliAkis()
		hdmiKipi = true
		sesAyarla()
		tv.setCallback(object : TvView.TvInputCallback()
		{
			override fun onVideoAvailable(inputId: String)
			{
				if(!hdmiKipi) return
				el.removeCallbacks(hdmiZamanAsimi)
				ayarlar.hdmiGirisi = inputId
				Log.i(TAG, "HDMI görüntüsü geldi: $inputId")
			}
			override fun onVideoUnavailable(inputId: String, reason: Int)
			{
				Log.i(TAG, "HDMI görüntüsü yok: $inputId ($reason)")
				if(reason != TvInputManager.VIDEO_UNAVAILABLE_REASON_TUNING) sonrakiHdmi()
			}
			override fun onConnectionFailed(inputId: String) { sonrakiHdmi() }
			override fun onDisconnected(inputId: String) { sonrakiHdmi() }
		})
		hdmiAc()
	}

	private val hdmiZamanAsimi = Runnable { sonrakiHdmi() }

	/** Remote Play görüntüsü tam boy ama neredeyse görünmez çizilir: küçücük bir görünüm bazı TV'lerde hiç güncellenmiyor. */
	private fun gizliAkis()
	{
		akis.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
		akis.alpha = 0.004f
	}

	private fun seffafKip()
	{
		hdmiKipi = true
		gizliAkis()
		sesAyarla()
	}

	/** HDMI kipinde Remote Play görüntüsü belli sürede gelmezse takılı kalınmaz: Remote Play görüntüsüne geçilir. */
	private val kareZamanAsimi = Runnable {
		if(!kareGeldi && hdmiKipi)
		{
			if(seffaf)
			{
				durum.text = "Remote Play görüntüsü gelmedi. Panelde Görüntü: 'Remote Play görüntüsü' seçeneğini kullan."
				durum.visibility = View.VISIBLE
			}
			else akisKipi("HDMI ile birlikte Remote Play görüntüsü alınamadı. Remote Play görüntüsüyle oynuyorsun.")
		}
	}

	private fun hdmiAc()
	{
		val tv = tvView ?: return
		val id = hdmiAdaylar.getOrNull(hdmiSira) ?: run { hdmiBasarisiz(); return }
		try
		{
			tv.tune(id, TvContract.buildChannelUriForPassthroughInput(id))
			el.removeCallbacks(hdmiZamanAsimi)
			el.postDelayed(hdmiZamanAsimi, 4500)
		}
		catch(e: Exception)
		{
			Log.w(TAG, "HDMI açılamadı: $id", e)
			sonrakiHdmi()
		}
	}

	private fun sonrakiHdmi()
	{
		if(!hdmiKipi) return
		el.removeCallbacks(hdmiZamanAsimi)
		hdmiSira++
		if(hdmiSira < hdmiAdaylar.size) hdmiAc() else hdmiBasarisiz()
	}

	private fun hdmiBasarisiz()
	{
		ayarlar.hdmiGirisi = null
		akisKipi("TV, HDMI görüntüsünü uygulamaya vermedi. Remote Play görüntüsüyle oynuyorsun (ayarlardan değiştirilebilir).")
	}

	private fun akisKipi(mesaj: String?)
	{
		hdmiKipi = false
		el.removeCallbacks(hdmiZamanAsimi)
		tvView?.let { try { it.reset() } catch(e: Exception) { }; kok.removeView(it) }
		tvView = null
		akis.layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER)
		akis.alpha = 1f
		sesAyarla()
		if(mesaj != null) bilgi(mesaj, 6000)
	}

	private fun sesAyarla()
	{
		if(hdmiKipi && ayarlar.hdmiSesKaynagi == 0)
		{
			DmbSes.ayarla(0f)
			try { tvView?.setStreamVolume(1f) } catch(e: Exception) { }
		}
		else if(hdmiKipi)
		{
			DmbSes.ayarla(1f)
			try { tvView?.setStreamVolume(0f) } catch(e: Exception) { }
		}
		else DmbSes.ayarla(1f)
	}

	// ------------------------------------------------------------------ oturum

	private fun ilkKare()
	{
		durum.visibility = View.GONE
		okuyucu?.baslat()
	}

	private fun bilgi(metin: String, sureMs: Long)
	{
		durum.text = metin
		durum.visibility = View.VISIBLE
		el.removeCallbacks(bilgiGizle)
		el.postDelayed(bilgiGizle, sureMs)
	}

	private val bilgiGizle = Runnable { if(kareGeldi) durum.visibility = View.GONE }

	private fun durumDegisti(s: StreamState)
	{
		when(s)
		{
			is StreamStateConnecting -> if(!kareGeldi) { durum.text = "PS5'e bağlanılıyor..."; durum.visibility = View.VISIBLE }
			is StreamStateConnected -> if(!kareGeldi)
			{
				durum.text = "Bağlandı, görüntü bekleniyor..."
				el.removeCallbacks(kareZamanAsimi)
				el.postDelayed(kareZamanAsimi, 8000)
			}
			is StreamStateQuit ->
			{
				okuyucu?.durdur()
				kareGeldi = false
				if(s.reason.isError)
				{
					diyalog?.dismiss()
					diyalog = MaterialAlertDialogBuilder(this)
						.setTitle("Bağlantı koptu")
						.setMessage("PS5 ile bağlantı kesildi." + (s.reasonString?.let { "\n$it" } ?: "") +
							"\n\nPS5 açık mı ve TV ile aynı ağda mı?")
						.setPositiveButton("Yeniden bağlan") { _, _ -> viewModel.session.shutdown(); viewModel.session.resume() }
						.setNegativeButton("Panele dön") { _, _ -> finish() }
						.setOnCancelListener { finish() }
						.show()
				}
				else finish()
			}
			is StreamStateCreateError ->
			{
				diyalog?.dismiss()
				diyalog = MaterialAlertDialogBuilder(this)
					.setTitle("Bağlanılamadı")
					.setMessage("Remote Play oturumu başlatılamadı (kod ${s.error.errorCode}).")
					.setPositiveButton("Panele dön") { _, _ -> finish() }
					.setOnCancelListener { finish() }
					.show()
			}
			is StreamStateLoginPinRequest ->
			{
				val kutu = EditText(this).apply { inputType = InputType.TYPE_CLASS_NUMBER; hint = "PIN" }
				diyalog?.dismiss()
				diyalog = MaterialAlertDialogBuilder(this)
					.setTitle(if(s.pinIncorrect) "PIN yanlış, yeniden gir" else "PS5 giriş PIN'i")
					.setView(kutu)
					.setPositiveButton("Bağlan") { _, _ -> viewModel.session.setLoginPin(kutu.text.toString()) }
					.setNegativeButton("Vazgeç") { _, _ -> finish() }
					.show()
			}
			else -> {}
		}
	}

	override fun onResume()
	{
		super.onResume()
		sesAyarla()
		viewModel.session.resume()
		katman.stilDegisti()
	}

	override fun onPause()
	{
		super.onPause()
		okuyucu?.durdur()
		kareGeldi = false
		viewModel.session.pause()
	}

	override fun onDestroy()
	{
		super.onDestroy()
		el.removeCallbacksAndMessages(null)
		okuyucu?.kapat()
		depo?.kapat()
		DmbSes.ayarla(1f)
		try { tvView?.reset() } catch(e: Exception) { }
	}

	// ------------------------------------------------------------------ tuşlar

	private fun kumandaMi(e: KeyEvent): Boolean
	{
		val k = e.source
		return (k and android.view.InputDevice.SOURCE_GAMEPAD) == android.view.InputDevice.SOURCE_GAMEPAD ||
			(k and android.view.InputDevice.SOURCE_JOYSTICK) == android.view.InputDevice.SOURCE_JOYSTICK
	}

	override fun dispatchKeyEvent(event: KeyEvent): Boolean
	{
		// HDMI kipinde kol PS5'e doğrudan bağlı; TV kumandasının tuşları yalnız bu uygulamanın menüsü içindir
		if(!hdmiKipi && kumandaMi(event) && viewModel.input.dispatchKeyEvent(event)) return true
		if(event.keyCode == KeyEvent.KEYCODE_BACK || event.keyCode == KeyEvent.KEYCODE_MENU)
		{
			if(event.action == KeyEvent.ACTION_UP) menuAc()
			return true
		}
		return super.dispatchKeyEvent(event)
	}

	override fun onGenericMotionEvent(event: MotionEvent): Boolean =
		(!hdmiKipi && viewModel.input.onGenericMotionEvent(event)) || super.onGenericMotionEvent(event)

	private fun menuAc()
	{
		val secenekler = arrayOf(
			"Oyuna dön",
			if(ayarlar.altyaziCevirisi) "Altyazı çevirisini kapat" else "Altyazı çevirisini aç",
			if(ayarlar.ekranCevirisi) "Ekran çevirisini kapat" else "Ekran çevirisini aç",
			"Altyazı: biraz yukarı", "Altyazı: biraz aşağı", "Altyazı: büyüt", "Altyazı: küçült",
			if(ayarlar.tanilamaAcik) "Tanılama bilgisini gizle" else "Tanılama bilgisini göster",
			"Panele dön")
		diyalog?.dismiss()
		diyalog = MaterialAlertDialogBuilder(this)
			.setTitle("Dublaj Mı Bu?")
			.setItems(secenekler) { _, i ->
				when(i)
				{
					1 -> { ayarlar.altyaziCevirisi = !ayarlar.altyaziCevirisi; if(!ayarlar.altyaziCevirisi) katman.altyaziGoster(emptyList(), null) }
					2 -> ayarlar.ekranCevirisi = !ayarlar.ekranCevirisi
					3 -> ayarlar.altyaziKonum = ayarlar.altyaziKonum - 3
					4 -> ayarlar.altyaziKonum = ayarlar.altyaziKonum + 3
					5 -> ayarlar.altyaziBoyut = ayarlar.altyaziBoyut + 3
					6 -> ayarlar.altyaziBoyut = ayarlar.altyaziBoyut - 3
					7 -> ayarlar.tanilamaAcik = !ayarlar.tanilamaAcik
					8 -> finish()
				}
				katman.stilDegisti()
			}
			.show()
	}
}
