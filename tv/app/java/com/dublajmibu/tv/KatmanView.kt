package com.dublajmibu.tv

import android.content.Context
import android.graphics.*
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.View

/** Oyun görüntüsünün üstüne çizilen Türkçe katman: altyazı, İngilizce altyazıyı kapatan şerit ve ekran yazılarının çevirisi.
 *  Bütün konumlar oyun karesine göre 0..1 oranıyla gelir; PS5 görüntüsü ekranı tam kapladığı için doğrudan ölçeklenir. */
class KatmanView(context: Context) : View(context)
{
	data class AltyaziSatiri(val ad: String?, val metin: String)
	data class EkranYazisi(val kutu: RectF, val metin: String, val arka: Int, val yazi: Int, val ortali: Boolean, val yama: Bitmap? = null, val satir: Int = 1)

	private val ayarlar = Ayarlar(context)

	@Volatile var altyazi: List<AltyaziSatiri> = emptyList()
		private set
	@Volatile var kapatma: RectF? = null
		private set
	@Volatile var ekran: List<EkranYazisi> = emptyList()
		private set
	@Volatile var tani: String? = null

	private val yaziBoya = TextPaint(Paint.ANTI_ALIAS_FLAG)
	private val konturBoya = TextPaint(Paint.ANTI_ALIAS_FLAG)
	private val kutuBoya = Paint(Paint.ANTI_ALIAS_FLAG)
	private val taniBoya = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.YELLOW; textSize = 22f; setShadowLayer(3f, 1f, 1f, Color.BLACK) }
	private val geciciKutu = RectF()

	init { setWillNotDraw(false) }

	fun altyaziGoster(satirlar: List<AltyaziSatiri>, kapatmaKutusu: RectF?)
	{
		altyazi = satirlar
		kapatma = kapatmaKutusu
		postInvalidateOnAnimation()
	}

	fun ekranGoster(yazilar: List<EkranYazisi>)
	{
		ekran = yazilar
		postInvalidateOnAnimation()
	}

	fun temizle()
	{
		altyazi = emptyList(); kapatma = null; ekran = emptyList()
		postInvalidateOnAnimation()
	}

	fun stilDegisti() = postInvalidateOnAnimation()

	private fun yaziTipi(kalin: Boolean): Typeface = when(ayarlar.yaziTipi)
	{
		0 -> Typeface.create(Typeface.SANS_SERIF, if(kalin) Typeface.BOLD else Typeface.NORMAL)
		2 -> Typeface.create("sans-serif-condensed", Typeface.BOLD)
		3 -> Typeface.create(Typeface.SERIF, Typeface.BOLD)
		4 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
		else -> Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
	}

	override fun onDraw(canvas: Canvas)
	{
		super.onDraw(canvas)
		val w = width.toFloat()
		val h = height.toFloat()
		if(w <= 0 || h <= 0) return

		// 1) Ekran yazılarının çevirisi (yerinde)
		for(e in ekran) ekranYazisiCiz(canvas, e, w, h)

		// 2) Türkçe altyazı (İngilizcenin tam üstünde, tek kutu)
		val satirlar = altyazi
		if(satirlar.isNotEmpty()) altyaziCiz(canvas, satirlar, w, h)

		tani?.let { canvas.drawText(it, 16f, h - 16f, taniBoya) }
	}

	private fun altyaziCiz(canvas: Canvas, satirlar: List<AltyaziSatiri>, w: Float, h: Float)
	{
		val boyut = h * ayarlar.altyaziBoyut / 1000f
		yaziBoya.typeface = yaziTipi(true)
		yaziBoya.textSize = boyut
		yaziBoya.color = ayarlar.yaziRengi
		val metin = SpannableStringBuilder()
		for((i, s) in satirlar.withIndex())
		{
			if(i > 0) metin.append("\n")
			if(!s.ad.isNullOrBlank() && ayarlar.konusanGoster)
			{
				val bas = metin.length
				metin.append(s.ad).append(": ")
				metin.setSpan(ForegroundColorSpan(ayarlar.isimRengi), bas, metin.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
				metin.setSpan(StyleSpan(Typeface.BOLD), bas, metin.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
			}
			metin.append(s.metin)
		}
		val enGenis = (w * 0.72f).toInt()
		var genislik = 0f
		val gecici = StaticLayout.Builder.obtain(metin, 0, metin.length, yaziBoya, enGenis).setAlignment(Layout.Alignment.ALIGN_CENTER).build()
		for(i in 0 until gecici.lineCount) genislik = maxOf(genislik, gecici.getLineWidth(i))
		val katman = StaticLayout.Builder.obtain(metin, 0, metin.length, yaziBoya, Math.ceil(genislik.toDouble()).toInt().coerceAtLeast(1))
			.setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.05f).build()
		val pad = boyut * 0.55f
		var kutuG = katman.width + pad * 2
		var kutuY = katman.height + pad * 1.1f
		val k = kapatma
		val kapat = k != null && ayarlar.ingilizceyiKapat
		var opak = ayarlar.arkaOpaklik
		val sol: Float
		val ust: Float
		if(kapat && k != null)
		{
			// Tek katman: Türkçe kutu İngilizce altyazının yerine oturur ve onu tamamen örter
			kutuG = maxOf(kutuG, k.width() * w + h * 0.03f)
			kutuY = maxOf(kutuY, k.height() * h + h * 0.02f)
			sol = (k.centerX() * w - kutuG / 2f).coerceIn(0f, maxOf(0f, w - kutuG))
			ust = (k.centerY() * h - kutuY / 2f).coerceIn(0f, maxOf(0f, h - kutuY))
			opak = maxOf(opak, 92)
		}
		else
		{
			val altKenar = h * ayarlar.altyaziKonum / 100f
			sol = (w - kutuG) / 2f
			ust = (altKenar - kutuY).coerceAtLeast(0f)
		}
		if(opak > 0)
		{
			kutuBoya.color = (ayarlar.arkaRengi and 0x00FFFFFF) or ((opak * 255 / 100) shl 24)
			geciciKutu.set(sol, ust, sol + kutuG, ust + kutuY)
			canvas.drawRoundRect(geciciKutu, boyut * 0.4f, boyut * 0.4f, kutuBoya)
		}
		val metinX = sol + (kutuG - katman.width) / 2f
		val metinY = ust + (kutuY - katman.height) / 2f
		canvas.save()
		canvas.translate(metinX, metinY)
		if(opak < 35)
		{
			// arka fon yoksa okunsun diye siyah kontur
			konturBoya.set(yaziBoya)
			konturBoya.style = Paint.Style.STROKE
			konturBoya.strokeWidth = boyut * 0.14f
			konturBoya.strokeJoin = Paint.Join.ROUND
			konturBoya.color = Color.BLACK
			val siyahMetin = SpannableStringBuilder(metin.toString())
			StaticLayout.Builder.obtain(siyahMetin, 0, siyahMetin.length, konturBoya, katman.width)
				.setAlignment(Layout.Alignment.ALIGN_CENTER).setLineSpacing(0f, 1.05f).build().draw(canvas)
		}
		katman.draw(canvas)
		canvas.restore()
	}

	private val yamaBoya = Paint(Paint.FILTER_BITMAP_FLAG)
	private val dogalTip: Typeface = Typeface.create("sans-serif-condensed", Typeface.BOLD)

	/** Doğal görünüm: İngilizce yazının yeri arka planla doldurulur, Türkçesi aynı renk ve boyda, aynı yere yazılır. */
	private fun ekranYazisiCiz(canvas: Canvas, e: EkranYazisi, w: Float, h: Float)
	{
		val r = RectF(e.kutu.left * w, e.kutu.top * h, e.kutu.right * w, e.kutu.bottom * h)
		if(r.width() < 4 || r.height() < 4) return
		val satir = e.satir.coerceAtLeast(1)
		val satirY = r.height() / satir
		yaziBoya.typeface = dogalTip
		yaziBoya.color = e.yazi
		yaziBoya.clearShadowLayer()
		var boyut = satirY * 0.92f
		yaziBoya.textSize = boyut
		// tek satırlık yazı: önce aynı boy, sığmazsa en çok %22 küçülür, yine sığmazsa yazı sağa doğru uzar
		var genislik = r.width()
		val katman: StaticLayout
		if(satir == 1)
		{
			var olcu = yaziBoya.measureText(e.metin)
			if(olcu > r.width())
			{
				boyut = maxOf(boyut * 0.78f, boyut * r.width() / olcu)
				yaziBoya.textSize = boyut
				olcu = yaziBoya.measureText(e.metin)
			}
			genislik = maxOf(r.width(), olcu + boyut * 0.1f)
			katman = StaticLayout.Builder.obtain(e.metin, 0, e.metin.length, yaziBoya, Math.ceil(genislik.toDouble()).toInt())
				.setAlignment(if(e.ortali) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
				.setIncludePad(false).setMaxLines(1).build()
		}
		else
		{
			var k: StaticLayout
			var d = 0
			while(true)
			{
				yaziBoya.textSize = boyut
				k = StaticLayout.Builder.obtain(e.metin, 0, e.metin.length, yaziBoya, r.width().toInt().coerceAtLeast(1))
					.setAlignment(if(e.ortali) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
					.setIncludePad(false).build()
				if(k.height <= r.height() * 1.08f || d > 10) break
				boyut *= 0.92f; d++
			}
			katman = k
		}
		// arka plan yaması (İngilizceyi siler); Türkçe daha uzunsa yama da o kadar uzar
		val pay = GoruntuOkuyucu.YAMA_PAYI * w / GoruntuOkuyucu.KARE_G
		val hedef = RectF(r.left - pay, r.top - pay, r.left + genislik + pay, maxOf(r.bottom, r.top + katman.height) + pay)
		val yama = e.yama
		if(yama != null && !yama.isRecycled) canvas.drawBitmap(yama, null, hedef, yamaBoya)
		else
		{
			kutuBoya.color = e.arka
			canvas.drawRect(hedef, kutuBoya)
		}
		canvas.save()
		canvas.translate(r.left, r.top + (r.height() - katman.height) / 2f)
		katman.draw(canvas)
		canvas.restore()
	}

	private fun enUzunSatir(l: StaticLayout): Float
	{
		var m = 0f
		for(i in 0 until l.lineCount) m = maxOf(m, l.getLineWidth(i))
		return m
	}
}
