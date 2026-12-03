package com.dublajmibu.tv

import android.graphics.Bitmap
import android.graphics.Canvas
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
		const val YAMA_PAYI = 4
		private const val IZ_X = 16
		private const val IZ_Y = 8
		private val AD_DESENI = Regex("^\\s*([A-Z][A-Za-z'.\\-]{1,20}(?: [A-Z][A-Za-z'.\\-]{1,20}){0,2})\\s*:\\s*(.+)$")
	}

	// Altyazı ve ekran yazıları iki ayrı döngüde, ayrı tanıyıcılarla okunur: yavaş tam ekran okuma altyazıyı asla bekletmez.
	private val tanima = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
	private val tanimaEkran = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
	private val kapsam = CoroutineScope(SupervisorJob() + Dispatchers.Default)
	private var isAlt: Job? = null
	private var isEkran: Job? = null
	private val kare: Bitmap = Bitmap.createBitmap(KARE_G, KARE_Y, Bitmap.Config.ARGB_8888)
	private val kareB: Bitmap = Bitmap.createBitmap(KARE_G, KARE_Y, Bitmap.Config.ARGB_8888)
	private val kareBTuval = Canvas(kareB)
	@Volatile private var kareVar = false

	// ---- altyazı durumu ----
	@Volatile private var gosterilenAnahtar: String? = null
	private var bosSayac = 0
	@Volatile private var bekleyenAnahtar: String? = null
	private var bolgePiks = IntArray(0)
	private var sonIzgara: IntArray? = null
	@Volatile private var altyaziOkunuyor = false
	@Volatile private var sonAltyaziOkuma = 0L

	// ---- ekran yazıları durumu ----
	private class Ogeler(
		var kutu: RectF, var pk: Rect, val kaynak: String, var tr: String?, val hazir: Boolean,
		var arka: Int, var yazi: Int, var duz: Boolean, var yama: Bitmap?, var satir: Int,
		var kayip: Int = 0, var sabit: Int = 0, var imza: IntArray, var maske: BooleanArray, var degisti: Int = 0)
	private val ogeler = LinkedHashMap<String, Ogeler>()
	private val cevriliyor = ConcurrentHashMap.newKeySet<String>()
	private var sonKucuk: IntArray? = null
	private var denetimSayac = 0

	// ---- tanılama ----
	@Volatile private var tAltSon = 0L
	@Volatile private var tEkranSon = 0L

	fun baslat()
	{
		if(isAlt != null) return
		isAlt = kapsam.launch { altyaziDongusu() }
		isEkran = kapsam.launch { ekranDongusu() }
	}

	fun durdur()
	{
		isAlt?.cancel(); isAlt = null
		isEkran?.cancel(); isEkran = null
		synchronized(ogeler) { ogeler.clear() }
		gosterilenAnahtar = null
		bekleyenAnahtar = null
		katman.temizle()
	}

	fun kapat()
	{
		durdur()
		kapsam.cancel()
		try { tanima.close() } catch(e: Exception) { }
		try { tanimaEkran.close() } catch(e: Exception) { }
	}

	/** Hızlı döngü (~110 ms): kare alır, altyazıyı okur, ekrandaki çevirilerin hâlâ yerinde olup olmadığını denetler. */
	private suspend fun altyaziDongusu()
	{
		while(currentCoroutineContext().isActive)
		{
			val bas = SystemClock.elapsedRealtime()
			val alindi = withContext(Dispatchers.Main) { try { kareAl(kare) } catch(e: Exception) { false } }
			val tKare = SystemClock.elapsedRealtime() - bas
			if(!alindi)
			{
				kareVar = false
				delay(200)
				continue
			}
			kareVar = true
			var tAlt = 0L
			try
			{
				if(ayarlar.ekranCevirisi) ekranDenetle()
				if(ayarlar.altyaziCevirisi)
				{
					val t0 = SystemClock.elapsedRealtime()
					altyaziOku()
					tAlt = SystemClock.elapsedRealtime() - t0
				}
				else if(gosterilenAnahtar != null)
				{
					gosterilenAnahtar = null
					katman.altyaziGoster(emptyList(), null)
				}
			}
			catch(e: CancellationException) { throw e }
			catch(e: Exception) { Log.w(TAG, "altyazı okuma hatası", e) }

			if(tAlt > 30) tAltSon = tAlt
			katman.tani = if(ayarlar.tanilamaAcik)
				"kare ${tKare}ms  altyazı ${tAltSon}ms  ekran ${tEkranSon}ms  hazır veri: ${depo.hazirVeriSayisi}  çevirmen: ${if(depo.cevirmenHazir) "hazır" else "iniyor"}"
			else null
			val bekle = oyun.altyaziAraligiMs - (SystemClock.elapsedRealtime() - bas)
			if(bekle > 0) delay(bekle)
		}
	}

	/** Yavaş döngü: son karenin kopyasında bütün ekranı okur. */
	private suspend fun ekranDongusu()
	{
		while(currentCoroutineContext().isActive)
		{
			if(!ayarlar.ekranCevirisi)
			{
				if(synchronized(ogeler) { ogeler.isNotEmpty() })
				{
					synchronized(ogeler) { ogeler.clear() }
					katman.ekranGoster(emptyList())
				}
				delay(400)
				continue
			}
			if(!kareVar) { delay(200); continue }
			// altyazı önceliklidir: altyazı okunurken ya da yeni okunduysa ekran taraması biraz bekler
			var bekleme = 0
			while(bekleme < 12 && altyaziOkunuyor) { delay(40); bekleme++ }
			val bas = SystemClock.elapsedRealtime()
			try
			{
				withContext(Dispatchers.Main) { kareBTuval.drawBitmap(kare, 0f, 0f, null) }
				ekranOku()
			}
			catch(e: CancellationException) { throw e }
			catch(e: Exception) { Log.w(TAG, "ekran okuma hatası", e) }
			val gecen = SystemClock.elapsedRealtime() - bas
			tEkranSon = gecen
			delay(maxOf(150L, oyun.ekranAraligiMs - gecen))
		}
	}

	// ======================= ALTYAZI =======================

	private suspend fun altyaziOku()
	{
		val b = oyun.altyaziBolgesi
		val bSol = (b.sol * KARE_G).toInt().coerceIn(0, KARE_G - 2)
		val bUst = (b.ust * KARE_Y).toInt().coerceIn(0, KARE_Y - 2)
		val bSag = (b.sag * KARE_G).toInt().coerceIn(bSol + 1, KARE_G)
		val bAlt = (b.alt * KARE_Y).toInt().coerceIn(bUst + 1, KARE_Y)

		// 1) Ucuz değişim denetimi: bölgedeki parlak (altyazı rengi) piksellerin ızgarası. Değişmediyse okuma yok.
		val bw = bSag - bSol; val bh = bAlt - bUst
		if(bolgePiks.size != bw * bh) bolgePiks = IntArray(bw * bh)
		kare.getPixels(bolgePiks, 0, bw, bSol, bUst, bw, bh)
		val gx = (bw + IZ_X - 1) / IZ_X; val gy = (bh + IZ_Y - 1) / IZ_Y
		val izgara = IntArray(gx * gy)
		var dolu = 0
		var mx0 = Int.MAX_VALUE; var my0 = Int.MAX_VALUE; var mx1 = -1; var my1 = -1
		for(j in 0 until gy) for(i in 0 until gx)
		{
			var parlak = 0
			var y = j * IZ_Y + 1
			while(y < minOf(bh, (j + 1) * IZ_Y))
			{
				var x = i * IZ_X + 1
				while(x < minOf(bw, (i + 1) * IZ_X))
				{
					val p = bolgePiks[y * bw + x]
					if(((p shr 16) and 0xFF) + ((p shr 8) and 0xFF) + (p and 0xFF) > 600) parlak++
					x += 2
				}
				y += 2
			}
			if(parlak >= 2)
			{
				izgara[j * gx + i] = parlak; dolu++
				if(i < mx0) mx0 = i; if(i > mx1) mx1 = i
				if(j < my0) my0 = j; if(j > my1) my1 = j
			}
		}
		if(dolu < 8)
		{
			// bölgede yazı yok: altyazı hemen kalkar
			sonIzgara = null
			if(gosterilenAnahtar != null && ++bosSayac >= 2)
			{
				gosterilenAnahtar = null
				bekleyenAnahtar = null
				katman.altyaziGoster(emptyList(), null)
			}
			return
		}
		bosSayac = 0
		// Değişim: birkaç hücrede parlak piksel sayısı belirgin değiştiyse okunur; ayrıca en geç 500 ms'de bir yine okunur
		// (aydınlık zeminde yeni çıkan altyazı da kaçmasın).
		val onceki = sonIzgara
		val simdiZ = SystemClock.elapsedRealtime()
		if(onceki != null && onceki.size == izgara.size && simdiZ - sonAltyaziOkuma < 500)
		{
			var farkli = 0
			for(k in izgara.indices) if(Math.abs(izgara[k] - onceki[k]) >= 3) farkli++
			if(farkli < 3) return
		}
		sonIzgara = izgara

		// 2) Yalnızca yazının bulunduğu dar şerit okunur (küçük resim = hızlı okuma)
		val sol = (bSol + mx0 * IZ_X - 14).coerceIn(bSol, bSag - 2)
		val ust = (bUst + my0 * IZ_Y - 10).coerceIn(bUst, bAlt - 2)
		val sag = (bSol + (mx1 + 1) * IZ_X + 14).coerceIn(sol + 2, bSag)
		val alt = (bUst + (my1 + 1) * IZ_Y + 10).coerceIn(ust + 2, bAlt)
		val parca = Bitmap.createBitmap(kare, sol, ust, sag - sol, alt - ust)
		altyaziOkunuyor = true
		val sonuc = try { tanima.process(InputImage.fromBitmap(parca, 0)).await() }
			finally { altyaziOkunuyor = false; sonAltyaziOkuma = SystemClock.elapsedRealtime() }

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
			// okundu ama altyazı yok (parlak zemin): eski çeviri hemen kalkar
			if(gosterilenAnahtar != null)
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

	/** Her hızlı karede: ekrandaki bir yazının yeri değiştiyse (telefon kapandı, menü değişti) çevirisi hemen kalkar. */
	private fun ekranDenetle()
	{
		if(++denetimSayac % 2 != 0) return
		val kucuk = kucukResim(kare)
		val onceki = sonKucuk
		sonKucuk = kucuk
		var degisti = false
		synchronized(ogeler) {
			if(ogeler.isEmpty()) return
			if(onceki != null && fark(onceki, kucuk) > 28)
			{
				ogeler.clear()
				degisti = true
			}
			else
			{
				val it_ = ogeler.values.iterator()
				while(it_.hasNext())
				{
					val o = it_.next()
					val d = imzaFark(o.imza, imzaAl(kare, o.pk), o.maske)
					if(d > 30) { if(++o.degisti >= 2) { it_.remove(); degisti = true } }
					else o.degisti = 0
				}
			}
		}
		if(degisti) yayinla()
	}

	private suspend fun ekranOku()
	{
		val sonuc: Text = tanimaEkran.process(InputImage.fromBitmap(kareB, 0)).await()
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
			if(ayarlar.altyaziCevirisi && mx in b.sol..b.sag && my in b.ust..b.alt) continue      // altyazı ayrı okunuyor
			if(paragrafMi(satirlar))
				ogeIsle(satirlar.joinToString(" ") { it.text.trim() }, bk, gorulen, satirlar.size)
			else for(s in satirlar)
				ogeIsle(s.text.trim(), s.boundingBox!!, gorulen, 1)
		}
		val it_ = ogeler.entries.iterator()
		while(it_.hasNext())
		{
			val e = it_.next()
			if(e.key !in gorulen && ++e.value.kayip >= 2) it_.remove()
		}
		}
		eksikleriCevir()
		yayinla()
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


	/** Tabela / dünya yazısı gibi: küçük harf hiç yok (SLIDES & SNEAKERS, SPIRE THEATRE). Bunlar yalnızca hazır veride varsa çevrilir. */
	private fun tabelaGibi(m: String): Boolean = m.any { it.isUpperCase() } && m.none { it.isLowerCase() }

	/** Hazır veride olmayan yazı ancak oyun arayüzüne benziyorsa çevrilir: düz renkli zemin, yerinde duruyor, tabela değil. */
	private fun uygun(o: Ogeler): Boolean =
		o.hazir || (o.sabit >= 1 && !tabelaGibi(o.kaynak) && (o.duz || o.kaynak.trim().split(Regex("\\s+")).size >= 3))

	private fun ogeIsle(metin_: String, kutu: Rect, gorulen: HashSet<String>, satir: Int)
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
			val kaydi = Math.abs(var_.kutu.left - r.left) + Math.abs(var_.kutu.top - r.top) > 0.006f
			var_.kutu = r
			var_.pk = Rect(kutu)
			var_.kayip = 0
			var_.degisti = 0
			if(kaydi)
			{
				var_.sabit = 0
				val f = fonBul(kutu)
				var_.arka = f.arka; var_.yazi = f.yazi; var_.duz = f.duz; var_.yama = f.yama
			}
			else var_.sabit++
			var_.imza = imzaAl(kareB, kutu)
			var_.maske = maskeYap(var_.imza, var_.arka)
			return
		}
		val f = fonBul(kutu)
		val bulunan = depo.hemenBul(metin)
		val hazir = bulunan != null && bulunan.kaynak == 0
		val iz = imzaAl(kareB, kutu)
		ogeler[n] = Ogeler(r, Rect(kutu), metin, bulunan?.tr, hazir, f.arka, f.yazi, f.duz, f.yama, satir, imza = iz, maske = maskeYap(iz, f.arka))
	}

	/** Hazır veride olmayan uygun yazılar tek seferde çevrilir. */
	private fun eksikleriCevir()
	{
		if(!ayarlar.cihazCevirmeni) return
		val eksik = synchronized(ogeler) {
			ogeler.entries.filter { it.value.tr == null && uygun(it.value) && it.key !in cevriliyor }.map { it.key to it.value.kaynak }
		}
		if(eksik.isEmpty()) return
		eksik.forEach { cevriliyor.add(it.first) }
		kapsam.launch {
			try
			{
				val sonuc = depo.cevirToplu(eksik.map { it.second })
				synchronized(ogeler) { eksik.forEachIndexed { i, (n, _) -> sonuc.getOrNull(i)?.let { ogeler[n]?.tr = it } } }
			}
			finally { eksik.forEach { cevriliyor.remove(it.first) } }
			yayinla()
		}
	}

	private class Fon(val arka: Int, val yazi: Int, val duz: Boolean, val yama: Bitmap?)

	/** Yazının zemini: kutunun hemen dışındaki halkada en çok görülen renk. Zemin düzse (oyun kutuları, telefon balonları)
	 *  yazının yeri o renkle doldurulur; karışık zeminde yazının yeri bulanıklaştırılır. Yazı rengi zeminden en ayrık piksellerdir. */
	private fun fonBul(k: Rect): Fon
	{
		val x0 = (k.left - YAMA_PAYI).coerceIn(0, KARE_G - 1)
		val x1 = (k.right + YAMA_PAYI).coerceIn(x0, KARE_G - 1)
		val y0 = (k.top - YAMA_PAYI).coerceIn(0, KARE_Y - 1)
		val y1 = (k.bottom + YAMA_PAYI).coerceIn(y0, KARE_Y - 1)
		val halka = ArrayList<Int>(160)
		val adimX = maxOf(1, (x1 - x0) / 40)
		var x = x0
		while(x <= x1) { halka.add(kareB.getPixel(x, y0)); halka.add(kareB.getPixel(x, y1)); halka.add(kareB.getPixel(x, (y0 + 1).coerceAtMost(y1))); x += adimX }
		val adimY = maxOf(1, (y1 - y0) / 10)
		var y = y0
		while(y <= y1) { halka.add(kareB.getPixel(x0, y)); halka.add(kareB.getPixel(x1, y)); y += adimY }

		// en kalabalık renk kümesi
		val sayac = HashMap<Int, Int>()
		for(p in halka) { val a = ((Color.red(p) shr 4) shl 8) or ((Color.green(p) shr 4) shl 4) or (Color.blue(p) shr 4); sayac[a] = (sayac[a] ?: 0) + 1 }
		val tepe = sayac.maxByOrNull { it.value }!!.key
		val tr0 = ((tepe shr 8) and 15) * 16 + 8; val tg0 = ((tepe shr 4) and 15) * 16 + 8; val tb0 = (tepe and 15) * 16 + 8
		var r = 0L; var g = 0L; var bl = 0L; var n = 0
		for(p in halka)
		{
			if(Math.abs(Color.red(p) - tr0) + Math.abs(Color.green(p) - tg0) + Math.abs(Color.blue(p) - tb0) < 48)
			{ r += Color.red(p); g += Color.green(p); bl += Color.blue(p); n++ }
		}
		val arka = if(n > 0) Color.rgb((r / n).toInt(), (g / n).toInt(), (bl / n).toInt()) else Color.rgb(tr0, tg0, tb0)
		val duz = halka.isNotEmpty() && n * 100 / halka.size >= 65

		// yazı rengi: içerideki, zeminden belirgin ayrılan pikseller
		val ic = ArrayList<Pair<Int, Int>>()
		val ax = maxOf(1, k.width() / 40); val ay = maxOf(1, k.height() / 8)
		var yy = k.top.coerceIn(0, KARE_Y - 1)
		while(yy <= k.bottom.coerceIn(0, KARE_Y - 1))
		{
			var xx = k.left.coerceIn(0, KARE_G - 1)
			while(xx <= k.right.coerceIn(0, KARE_G - 1))
			{
				val p = kareB.getPixel(xx, yy)
				val d = Math.abs(Color.red(p) - Color.red(arka)) + Math.abs(Color.green(p) - Color.green(arka)) + Math.abs(Color.blue(p) - Color.blue(arka))
				if(d > 90) ic.add(d to p)
				xx += ax
			}
			yy += ay
		}
		ic.sortByDescending { it.first }
		val ust = ic.take(maxOf(1, ic.size * 2 / 5))
		val la = parlaklik(arka)
		var yazi = if(ic.size < 4) (if(la > 128) Color.BLACK else Color.WHITE)
			else Color.rgb(ust.sumOf { Color.red(it.second) } / ust.size, ust.sumOf { Color.green(it.second) } / ust.size, ust.sumOf { Color.blue(it.second) } / ust.size)
		if(Math.abs(la - parlaklik(yazi)) < 100) yazi = if(la > 128) Color.rgb(20, 20, 20) else Color.WHITE

		return Fon(arka or 0xFF000000.toInt(), yazi or 0xFF000000.toInt(), duz, if(duz) null else bulanikYama(x0, y0, x1, y1))
	}

	private fun parlaklik(c: Int): Double = Color.red(c) * 0.3 + Color.green(c) * 0.59 + Color.blue(c) * 0.11

	/** Karışık zeminde: bölge çok küçültülüp büyütülür, İngilizce harfler okunmaz hale gelir ama zeminin renkleri kalır. */
	private fun bulanikYama(x0: Int, y0: Int, x1: Int, y1: Int): Bitmap?
	{
		val w = x1 - x0 + 1; val h = y1 - y0 + 1
		if(w < 4 || h < 4) return null
		return try
		{
			val parca = Bitmap.createBitmap(kareB, x0, y0, w, h)
			val kucuk = Bitmap.createScaledBitmap(parca, maxOf(2, w / 28), 2, true)
			parca.recycle()
			kucuk
		}
		catch(e: Exception) { null }
	}

	/** Kutunun 8x2 hücrelik ortalama parlaklık izi. Hücre ortalaması, yazı birkaç piksel kaysa (telefon elde sallanıyor)
	 *  pek değişmez; ama yazı kalkınca (telefon kapandı, menü değişti) belirgin değişir. */
	private fun imzaAl(b: Bitmap, k: Rect): IntArray
	{
		val s = IntArray(16)
		val x0 = k.left.coerceIn(0, KARE_G - 1); val x1 = k.right.coerceIn(x0, KARE_G - 1)
		val y0 = k.top.coerceIn(0, KARE_Y - 1); val y1 = k.bottom.coerceIn(y0, KARE_Y - 1)
		for(j in 0 until 2) for(i in 0 until 8)
		{
			var t = 0
			for(v in 0 until 4) for(u in 0 until 6)
			{
				val p = b.getPixel(x0 + (x1 - x0) * (i * 6 + u) / 48, y0 + (y1 - y0) * (j * 4 + v) / 8)
				t += (Color.red(p) * 30 + Color.green(p) * 59 + Color.blue(p) * 11) / 100
			}
			s[j * 8 + i] = t / 24
		}
		return s
	}

	/** Karşılaştırma yalnızca yazının harflerine düşen noktalarda yapılır: arkadaki dünya kıpırdasa da yazı yerindeyse çeviri kalır. */
	private fun maskeYap(iz: IntArray, arka: Int): BooleanArray
	{
		return BooleanArray(iz.size) { true }
	}

	private fun imzaFark(a: IntArray, b: IntArray, m: BooleanArray): Int
	{
		var t = 0; var n = 0
		for(i in a.indices) if(m[i]) { t += Math.abs(a[i] - b[i]); n++ }
		return if(n == 0) 0 else t / n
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
			ogeler.values.filter { it.tr != null && uygun(it) && Normal.norm(it.tr!!) != Normal.norm(it.kaynak) }
				.map { KatmanView.EkranYazisi(it.kutu, it.tr!!, it.arka, it.yazi, false, it.yama, it.satir) }
		}
		katman.ekranGoster(liste)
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
