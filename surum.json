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
	data class EkranYazisi(val kutu: RectF, val metin: String, val arka: Int, val yazi: Int, val ortali: Boolean)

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

		// 1) İngilizce altyazının üstünü kapatan şerit
		val k = kapatma
		if(k != null && ayarlar.ingilizceyiKapat && altyazi.isNotEmpty())
		{
			kutuBoya.color = ayarlar.arkaRengi or 0xFF000000.toInt()
			geciciKutu.set(k.left * w - h * 0.012f, k.top * h - h * 0.008f, k.right * w + h * 0.012f, k.bottom * h + h * 0.008f)
			canvas.drawRoundRect(geciciKutu, h * 0.01f, h * 0.01f, kutuBoya)
		}

		// 2) Ekran yazılarının çevirisi (yerinde)
		for(e in ekran) ekranYazisiCiz(canvas, e, w, h)

		// 3) Türkçe altyazı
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
		val kutuG = katman.width + pad * 2
		val kutuY = katman.height + pad * 1.1f
		val altKenar = h * ayarlar.altyaziKonum / 100f
		val sol = (w - kutuG) / 2f
		val ust = (altKenar - kutuY).coerceAtLeast(0f)
		val opak = ayarlar.arkaOpaklik
		if(opak > 0)
		{
			kutuBoya.color = (ayarlar.arkaRengi and 0x00FFFFFF) or ((opak * 255 / 100) shl 24)
			geciciKutu.set(sol, ust, sol + kutuG, ust + kutuY)
			canvas.drawRoundRect(geciciKutu, boyut * 0.4f, boyut * 0.4f, kutuBoya)
		}
		canvas.save()
		canvas.translate(sol + pad, ust + pad * 0.55f)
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

	private fun ekranYazisiCiz(canvas: Canvas, e: EkranYazisi, w: Float, h: Float)
	{
		val r = RectF(e.kutu.left * w, e.kutu.top * h, e.kutu.right * w, e.kutu.bottom * h)
		if(r.width() < 4 || r.height() < 4) return
		val pay = r.height() * 0.08f
		r.inset(-pay, -pay)
		kutuBoya.color = e.arka
		canvas.drawRoundRect(r, pay * 1.5f, pay * 1.5f, kutuBoya)

		yaziBoya.typeface = yaziTipi(true)
		yaziBoya.color = e.yazi
		var boyut = (r.height() * 0.72f).coerceAtMost(h * 0.06f)
		val genislik = r.width().toInt().coerceAtLeast(1)
		var katman: StaticLayout
		var deneme = 0
		while(true)
		{
			yaziBoya.textSize = boyut
			katman = StaticLayout.Builder.obtain(e.metin, 0, e.metin.length, yaziBoya, genislik)
				.setAlignment(if(e.ortali) Layout.Alignment.ALIGN_CENTER else Layout.Alignment.ALIGN_NORMAL)
				.setLineSpacing(0f, 0.95f).setIncludePad(false).build()
			if((katman.height <= r.height() * 1.05f && enUzunSatir(katman) <= genislik + 1) || boyut < h * 0.012f || deneme > 14) break
			boyut *= 0.9f
			deneme++
		}
		canvas.save()
		canvas.clipRect(r.left - pay, r.top - pay * 2, r.right + pay, r.bottom + pay * 2)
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
