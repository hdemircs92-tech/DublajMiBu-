package com.dublajmibu.tv

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RectF
import android.os.SystemClock
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.*
import kotlinx.coroutines.tasks.await
import java.util.concurrent.ConcurrentHashMap

/** Remote Play'den gelen kareleri okur: altyazıyı ve ekrandaki oyun yazılarını bulur, Türkçesini katmana verir.
 *  kareAl: ana iş parçacığında güncel kareyi verilen bitmap'e çizer (TextureView.getBitmap). */
class GoruntuOkuyucu(
	private val oyun: OyunKatalogu.Oyun,
	private val depo: CeviriDeposu,
	private val katman: KatmanView,
	private val ayarlar: Ayarlar,
	private val kareAl: (Bitmap) -> Boolean)
{
	companion object
	{
		private const val TAG = "DmbOkuyucu"
		const val KARE_G = 1600
		const val KARE_Y = 900
		const val YAMA_PAYI = 3
		private val AD_DESENI = Regex("^\\s*([A-Z][A-Za-z'.\\-]{1,20}(?: [A-Z][A-Za-z'.\\-]{1,20}){0,2})\\s*:\\s*(.+)$")
	}

	private val tanima = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
	private val kapsam = CoroutineScope(SupervisorJob() + Dispatchers.Default)
	private var is_: Job? = null
	private val kare: Bitmap = Bitmap.createBitmap(KARE_G, KARE_Y, Bitmap.Config.ARGB_8888)

	// ---- altyazı durumu ----
	@Volatile private var gosterilenAnahtar: String? = null
	private var bosSayac = 0
	@Volatile private var bekleyenAnahtar: String? = null

	// ---- ekran yazıları durumu ----
	private class Ogeler(var kutu: RectF, val kaynak: String, var tr: String?, var arka: Int, var yazi: Int, var kayip: Int, val ortali: Boolean, var yama: Bitmap?, var satir: Int)
	private val ogeler = LinkedHashMap<String, Ogeler>()
	private val cevriliyor = ConcurrentHashMap.newKeySet<String>()
	private var sonKucuk: IntArray? = null
	private var sonEkran = 0L

	// ---- tanılama ----
	@Volatile private var olcum = ""

	fun baslat()
	{
		if(is_ != null) return
		is_ = kapsam.launch { dongu() }
	}

	fun durdur()
	{
		is_?.cancel()
		is_ = null
		katman.temizle()
	}

	fun kapat()
	{
		durdur()
		kapsam.cancel()
		try { tanima.close() } catch(e: Exception) { }
	}

	private suspend fun dongu()
	{
		while(currentCoroutineContext().isActive)
		{
			val bas = SystemClock.elapsedRealtime()
			val alindi = withContext(Dispatchers.Main) { try { kareAl(kare) } catch(e: Exception) { false } }
			val tKare = SystemClock.elapsedRealtime() - bas
			if(!alindi)
			{
				delay(200)
				continue
			}
			var tAlt = 0L
			var tEkran = 0L
			try
			{
				if(ayarlar.altyaziCevirisi)
				{
					val t0 = SystemClock.elapsedRealtime()
					altyaziOku()
					tAlt = SystemClock.elapsedRealtime() - t0
				}
				val simdi = SystemClock.elapsedRealtime()
				if(ayarlar.ekranCevirisi && simdi - sonEkran >= oyun.ekranAraligiMs)
				{
					sonEkran = simdi
					ekranOku()
					tEkran = SystemClock.elapsedRealtime() - simdi
				}
				else if(!ayarlar.ekranCevirisi && ogeler.isNotEmpty())
				{
					synchronized(ogeler) { ogeler.clear() }
					katman.ekranGoster(emptyList())
				}
			}
			catch(e: CancellationException) { throw e }
			catch(e: Exception) { Log.w(TAG, "okuma hatası", e) }

			if(ayarlar.tanilamaAcik)
			{
				olcum = "kare ${tKare}ms  altyazı ${tAlt}ms  ekran ${tEkran}ms  hazır veri: ${depo.hazirVeriSayisi}  çevirmen: ${if(depo.cevirmenHazir) "hazır" else "iniyor"}"
				katman.tani = olcum
			}
			else katman.tani = null
			val gecen = SystemClock.elapsedRealtime() - bas
			val bekle = oyun.altyaziAraligiMs - gecen
			if(bekle > 0) delay(bekle)
		}
	}

	// ======================= ALTYAZI =======================

	private suspend fun altyaziOku()
	{
		val b = oyun.altyaziBolgesi
		val sol = (b.sol * KARE_G).toInt().coerceIn(0, KARE_G - 2)
		val ust = (b.ust * KARE_Y).toInt().coerceIn(0, KARE_Y - 2)
		val sag = (b.sag * KARE_G).toInt().coerceIn(sol + 1, KARE_G)
		val alt = (b.alt * KARE_Y).toInt().coerceIn(ust + 1, KARE_Y)
		val parca = Bitmap.createBitmap(kare, sol, ust, sag - sol, alt - ust)
		val sonuc = tanima.process(InputImage.fromBitmap(parca, 0)).await()

		data class S(val metin: String, val kutu: Rect)
		val satirlar = ArrayList<S>()
		for(blok in sonuc.textBlocks) for(satir in blok.lines)
		{
			val t = satir.text.trim()
			val kutu = satir.boundingBox ?: continue
			if(t.count { it.isLetter() } < 3) continue
			if(!altyaziRengiMi(parca, kutu)) continue
			satirlar.add(S(t, kutu))
		}
		parca.recycle()
		if(satirlar.isEmpty())
		{
			if(gosterilenAnahtar != null && ++bosSayac >= 2)
			{
				gosterilenAnahtar = null
				bekleyenAnahtar = null
				katman.altyaziGoster(emptyList(), null)
			}
			return
		}
		bosSayac = 0
		satirlar.sortBy { it.kutu.top }

		// "Ad: cümle" ile başlayan satır yeni konuşmacıdır; diğerleri öncekinin devamı
		data class G(var ad: String?, val en: StringBuilder)
		val gruplar = ArrayList<G>()
		for(s in satirlar)
		{
			val m = AD_DESENI.find(s.metin)
			if(m != null) gruplar.add(G(m.groupValues[1], StringBuilder(m.groupValues[2])))
			else if(gruplar.isEmpty()) gruplar.add(G(null, StringBuilder(s.metin)))
			else gruplar.last().en.append(' ').append(s.metin)
		}
		val anahtar = gruplar.joinToString("|") { Normal.norm(it.en.toString()) }
		val oncekiAnahtar = gosterilenAnahtar
		if(oncekiAnahtar != null && (anahtar == oncekiAnahtar || Normal.benzerlik(anahtar, oncekiAnahtar) >= 0.9)) return
		if(anahtar == bekleyenAnahtar) return

		var kapsayan: RectF? = null
		for(s in satirlar)
		{
			val r = RectF((s.kutu.left + sol).toFloat() / KARE_G, (s.kutu.top + ust).toFloat() / KARE_Y,
				(s.kutu.right + sol).toFloat() / KARE_G, (s.kutu.bottom + ust).toFloat() / KARE_Y)
			if(kapsayan == null) kapsayan = r else kapsayan.union(r)
		}

		// Önce hazır veri (anında). Eksik satır varsa cihaz çevirmeni (yaklaşık 0,1-0,4 sn).
		val hemen = gruplar.map { g -> depo.hemenBul(g.en.toString())?.tr }
		if(hemen.all { it != null })
		{
			gosterilenAnahtar = anahtar
			bekleyenAnahtar = null
			katman.altyaziGoster(gruplar.mapIndexed { i, g -> KatmanView.AltyaziSatiri(g.ad, hemen[i]!!) }, kapsayan)
			return
		}
		bekleyenAnahtar = anahtar
		val kapsayanSon = kapsayan
		kapsam.launch {
			val sonuclar = gruplar.mapIndexed { i, g -> hemen[i] ?: depo.cevir(g.en.toString())?.tr }
			if(bekleyenAnahtar != anahtar) return@launch      // bu arada altyazı değişti
			if(sonuclar.any { it == null }) { bekleyenAnahtar = null; return@launch }
			gosterilenAnahtar = anahtar
			bekleyenAnahtar = null
			katman.altyaziGoster(gruplar.mapIndexed { i, g -> KatmanView.AltyaziSatiri(g.ad, sonuclar[i]!!) }, kapsayanSon)
		}
	}

	/** Altyazı satırı açık renkli (beyaz / sarı) yazıdır: kutunun içinde parlak piksel oranı yeterli olmalı. */
	private fun altyaziRengiMi(b: Bitmap, k: Rect): Boolean
	{
		val x0 = k.left.coerceIn(0, b.width - 1)
		val x1 = k.right.coerceIn(x0 + 1, b.width)
		val y0 = k.top.coerceIn(0, b.height - 1)
		val y1 = k.bottom.coerceIn(y0 + 1, b.height)
		var parlak = 0
		var toplam = 0
		val adimX = maxOf(1, (x1 - x0) / 40)
		val adimY = maxOf(1, (y1 - y0) / 8)
		var y = y0
		while(y < y1)
		{
			var x = x0
			while(x < x1)
			{
				val p = b.getPixel(x, y)
				if(Color.red(p) + Color.green(p) + Color.blue(p) > 560) parlak++
				toplam++
				x += adimX
			}
			y += adimY
		}
		return toplam > 0 && parlak * 100 / toplam >= 4
	}

	// ======================= EKRAN YAZILARI =======================

	private suspend fun ekranOku()
	{
		// sahne kesmesi: küçük resim çok değiştiyse eski çeviriler hemen kalkar
		val kucuk = kucukResim(kare)
		val onceki = sonKucuk
		sonKucuk = kucuk
		if(onceki != null && fark(onceki, kucuk) > 28 && ogeler.isNotEmpty())
		{
			synchronized(ogeler) { ogeler.clear() }
			katman.ekranGoster(emptyList())
		}

		val sonuc: Text = tanima.process(InputImage.fromBitmap(kare, 0)).await()
		val b = oyun.altyaziBolgesi
		val gorulen = HashSet<String>()
		synchronized(ogeler) {
		for(blok in sonuc.textBlocks)
		{
			val satirlar = blok.lines.filter { it.boundingBox != null && it.text.count { c -> c.isLetter() } >= 3 }
			if(satirlar.isEmpty()) continue
			val bk = blok.boundingBox ?: continue
			val mx = bk.exactCenterX() / KARE_G
			val my = bk.exactCenterY() / KARE_Y
			if(mx in b.sol..b.sag && my in b.ust..b.alt) continue      // altyazı bölgesi ayrı okunuyor
			if(paragrafMi(satirlar))
				ogeIsle(satirlar.joinToString(" ") { it.text.trim() }, bk, gorulen, false, satirlar.size)
			else for(s in satirlar)
				ogeIsle(s.text.trim(), s.boundingBox!!, gorulen, false, 1)
		}
		val it_ = ogeler.entries.iterator()
		while(it_.hasNext())
		{
			val e = it_.next()
			if(e.key !in gorulen && ++e.value.kayip >= 2) it_.remove()
		}
		}
		yayinla()
		eksikleriCevir()
	}

	private fun paragrafMi(s: List<Text.Line>): Boolean
	{
		if(s.size < 2) return false
		val genislikler = s.map { it.boundingBox!!.width() }
		val enGenis = genislikler.maxOrNull() ?: return false
		val solKenarlar = s.map { it.boundingBox!!.left }
		val hizali = (solKenarlar.maxOrNull()!! - solKenarlar.minOrNull()!!) < enGenis * 0.08
		val dolu = genislikler.dropLast(1).all { it >= enGenis * 0.6 }
		val uzun = s.sumOf { it.text.length } / s.size >= 18
		return hizali && dolu && uzun
	}

	/** Oyun simgeleri OCR'da harf gibi okunur ("S Sokak yarışı", "BH Halifax", "Marker o"): baştaki ve sondaki bu kırıntılar atılır. */
	private val izinliKisa = setOf("A", "I", "OK", "TV", "UP", "GO", "NO", "VI", "X")
	private fun simgeTemizle(m: String): String
	{
		val k = m.trim().split(Regex("\\s+")).toMutableList()
		while(k.size >= 2 && k[0].length <= 2 && k[0] !in izinliKisa && (k[1].firstOrNull()?.isUpperCase() == true || k[0].none { it.isLetter() }))
			k.removeAt(0)
		while(k.size >= 3 && k.last().length <= 2 && k.last().uppercase() !in izinliKisa)
			k.removeAt(k.size - 1)
		return k.joinToString(" ")
	}

	private fun ogeIsle(metin_: String, kutu: Rect, gorulen: HashSet<String>, ortali: Boolean, satir: Int)
	{
		val metin = simgeTemizle(metin_)
		val n = Normal.norm(metin)
		if(n.length < 3 || n.count { it.isLetter() } < 3) return
		if(sayiAgirlikli(metin)) return
		gorulen.add(n)
		val r = RectF(kutu.left.toFloat() / KARE_G, kutu.top.toFloat() / KARE_Y, kutu.right.toFloat() / KARE_G, kutu.bottom.toFloat() / KARE_Y)
		val var_ = ogeler[n]
		if(var_ != null)
		{
			var_.kutu = r
			var_.kayip = 0
			var_.yama = yamaYap(kutu)      // arkadaki görüntü değişirse yama da tazelenir
			return
		}
		val (arka, yazi) = renkler(kutu)
		val hazir = depo.hemenBul(metin)?.tr
		val oge = Ogeler(r, metin, hazir, arka, yazi, 0, ortali, yamaYap(kutu), satir)
		ogeler[n] = oge
	}

	/** Hazır veride olmayan bütün yazılar tek seferde çevrilir (tek tek sıraya girip 20 sn beklemesin). */
	private fun eksikleriCevir()
	{
		if(!ayarlar.cihazCevirmeni) return
		val eksik = synchronized(ogeler) {
			ogeler.entries.filter { it.value.tr == null && it.key !in cevriliyor }.map { it.key to it.value.kaynak }
		}
		if(eksik.isEmpty()) return
		eksik.forEach { cevriliyor.add(it.first) }
		kapsam.launch {
			val sonuc = depo.cevirToplu(eksik.map { it.second })
			synchronized(ogeler) { eksik.forEachIndexed { i, (n, _) -> sonuc.getOrNull(i)?.let { ogeler[n]?.tr = it } } }
			eksik.forEach { cevriliyor.remove(it.first) }
			yayinla()
		}
	}

	/** PC'deki gibi doğal görünüm: İngilizce yazının yeri, çevresindeki renklerden yumuşakça doldurulur (yazı silinmiş gibi).
	 *  Her iç nokta, aynı satırdaki sol/sağ kenar ile aynı sütundaki üst/alt kenar renklerinin ağırlıklı karışımıdır. */
	private fun yamaYap(k: Rect): Bitmap?
	{
		val pay = YAMA_PAYI
		val x0 = (k.left - pay).coerceIn(0, KARE_G - 2)
		val y0 = (k.top - pay).coerceIn(0, KARE_Y - 2)
		val x1 = (k.right + pay).coerceIn(x0 + 2, KARE_G - 1)
		val y1 = (k.bottom + pay).coerceIn(y0 + 2, KARE_Y - 1)
		val w = x1 - x0 + 1
		val h = y1 - y0 + 1
		if(w < 4 || h < 4 || w * h > 600_000) return null
		val p = IntArray(w * h)
		try { kare.getPixels(p, 0, w, x0, y0, w, h) } catch(e: Exception) { return null }
		val o = IntArray(w * h)
		for(y in 0 until h)
		{
			val sol = p[y * w]; val sag = p[y * w + w - 1]
			val fy = y.toFloat() / (h - 1)
			for(x in 0 until w)
			{
				val ust = p[x]; val alt = p[(h - 1) * w + x]
				val fx = x.toFloat() / (w - 1)
				// yatay ve dikey ara değer; kenara yakın olan yön daha ağır basar
				val dx = minOf(fx, 1f - fx); val dy = minOf(fy, 1f - fy)
				val ay = if(dx + dy <= 0f) 0.5f else dy / (dx + dy)   // ay: yatay ağırlığı
				var renk = 0xFF shl 24
				var sh = 16
				while(sh >= 0)
				{
					val yatay = ((sol shr sh) and 0xFF) * (1f - fx) + ((sag shr sh) and 0xFF) * fx
					val dikey = ((ust shr sh) and 0xFF) * (1f - fy) + ((alt shr sh) and 0xFF) * fy
					renk = renk or ((yatay * ay + dikey * (1f - ay)).toInt().coerceIn(0, 255) shl sh)
					sh -= 8
				}
				o[y * w + x] = renk
			}
		}
		return Bitmap.createBitmap(o, w, h, Bitmap.Config.ARGB_8888)
	}

	private fun sayiAgirlikli(s: String): Boolean
	{
		val harf = s.count { it.isLetter() }
		val rakam = s.count { it.isDigit() || it == '$' }
		return rakam > harf
	}

	private fun yayinla()
	{
		val liste = synchronized(ogeler) {
			ogeler.values.filter { it.tr != null && Normal.norm(it.tr!!) != Normal.norm(it.kaynak) }
				.map { KatmanView.EkranYazisi(it.kutu, it.tr!!, it.arka, it.yazi, it.ortali, it.yama, it.satir) }
		}
		katman.ekranGoster(liste)
	}

	/** Yazının arka fon rengi (kutunun hemen dışı) ve yazı rengi (içindeki arka fona en uzak pikseller). */
	private fun renkler(k: Rect): Pair<Int, Int>
	{
		val pay = 3
		val x0 = (k.left - pay).coerceIn(0, KARE_G - 1)
		val x1 = (k.right + pay).coerceIn(0, KARE_G - 1)
		val y0 = (k.top - pay).coerceIn(0, KARE_Y - 1)
		val y1 = (k.bottom + pay).coerceIn(0, KARE_Y - 1)
		var r = 0L; var g = 0L; var bl = 0L; var n = 0
		val adim = maxOf(1, (x1 - x0) / 24)
		var x = x0
		while(x <= x1)
		{
			for(y in intArrayOf(y0, y1)) { val p = kare.getPixel(x, y); r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++ }
			x += adim
		}
		for(y in y0..y1 step maxOf(1, (y1 - y0) / 6))
			for(xx in intArrayOf(x0, x1)) { val p = kare.getPixel(xx, y); r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++ }
		val arka = Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt())

		val ic = ArrayList<Pair<Int, Int>>()
		val ix0 = k.left.coerceIn(0, KARE_G - 1); val ix1 = k.right.coerceIn(ix0, KARE_G - 1)
		val iy0 = k.top.coerceIn(0, KARE_Y - 1); val iy1 = k.bottom.coerceIn(iy0, KARE_Y - 1)
		val ax = maxOf(1, (ix1 - ix0) / 30); val ay = maxOf(1, (iy1 - iy0) / 6)
		var yy = iy0
		while(yy <= iy1)
		{
			var xx = ix0
			while(xx <= ix1)
			{
				val p = kare.getPixel(xx, yy)
				val d = Math.abs(Color.red(p) - Color.red(arka)) + Math.abs(Color.green(p) - Color.green(arka)) + Math.abs(Color.blue(p) - Color.blue(arka))
				ic.add(d to p)
				xx += ax
			}
			yy += ay
		}
		ic.sortByDescending { it.first }
		val ust = ic.take(maxOf(1, ic.size / 6))
		var yazi = if(ust.isEmpty() || ust[0].first < 90)
			(if(Color.red(arka) + Color.green(arka) + Color.blue(arka) > 380) Color.BLACK else Color.WHITE)
		else Color.rgb(ust.sumOf { Color.red(it.second) } / ust.size, ust.sumOf { Color.green(it.second) } / ust.size, ust.sumOf { Color.blue(it.second) } / ust.size)
		// okunurluk güvencesi
		val la = Color.red(arka) * 0.3 + Color.green(arka) * 0.59 + Color.blue(arka) * 0.11
		val ly = Color.red(yazi) * 0.3 + Color.green(yazi) * 0.59 + Color.blue(yazi) * 0.11
		if(Math.abs(la - ly) < 90) yazi = if(la > 128) Color.BLACK else Color.WHITE
		return (arka or 0xFF000000.toInt()) to yazi
	}

	private fun kucukResim(b: Bitmap): IntArray
	{
		val k = Bitmap.createScaledBitmap(b, 32, 18, true)
		val d = IntArray(32 * 18)
		for(y in 0 until 18) for(x in 0 until 32)
		{
			val p = k.getPixel(x, y)
			d[y * 32 + x] = (Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100
		}
		k.recycle()
		return d
	}

	private fun fark(a: IntArray, b: IntArray): Int
	{
		var t = 0L
		for(i in a.indices) t += Math.abs(a[i] - b[i])
		return (t / a.size).toInt()
	}
}
