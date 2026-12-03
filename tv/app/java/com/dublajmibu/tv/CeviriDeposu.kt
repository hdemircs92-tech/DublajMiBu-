package com.dublajmibu.tv

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import android.util.LruCache
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.Translator
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** PC sürümündeki liste_norm ile birebir aynı: küçük harf, noktalama / sayaç (0/2) / ~yer tutucu~ atılır. */
object Normal
{
	private val ton = Regex("~[^~\\s]{1,40}~")
	private val sayac = Regex("\\(?\\b\\d+\\s*/\\s*\\d+\\b\\)?")
	private val isaret = Regex("[^\\p{L}\\p{N}_' ]+")
	private val bosluk = Regex("\\s+")

	fun norm(s: String): String
	{
		var t = s.replace('’', '\'').replace('‘', '\'').replace('“', '"').replace('”', '"')
		t = ton.replace(t, " ")
		t = sayac.replace(t, " ")
		t = isaret.replace(t.lowercase(), " ")
		return bosluk.replace(t, " ").trim().trim('\'', ' ')
	}

	/** 0..1 benzerlik (Levenshtein). */
	fun benzerlik(a: String, b: String): Double
	{
		if(a == b) return 1.0
		val n = a.length
		val m = b.length
		if(n == 0 || m == 0) return 0.0
		if(Math.abs(n - m).toDouble() / Math.max(n, m) > 0.25) return 0.0
		var onceki = IntArray(m + 1) { it }
		var simdi = IntArray(m + 1)
		for(i in 1..n)
		{
			simdi[0] = i
			val ca = a[i - 1]
			for(j in 1..m)
			{
				val maliyet = if(ca == b[j - 1]) 0 else 1
				simdi[j] = minOf(simdi[j - 1] + 1, onceki[j] + 1, onceki[j - 1] + maliyet)
			}
			val t = onceki; onceki = simdi; simdi = t
		}
		return 1.0 - onceki[m].toDouble() / Math.max(n, m)
	}
}

/** Bir oyunun hazır çeviri veritabanı + bu cihazda öğrenilenler + cihazın kendi çevirmeni (internetsiz, ücretsiz). */
class CeviriDeposu(private val context: Context, oyunId: String)
{
	companion object { private const val TAG = "DmbCeviri" }

	private val db: SQLiteDatabase? = OyunKatalogu.veriDosyasi(context, oyunId).let { f ->
		if(f.isFile) try { SQLiteDatabase.openDatabase(f.absolutePath, null, SQLiteDatabase.OPEN_READONLY) } catch(e: Exception) { Log.e(TAG, "veri açılamadı", e); null }
		else null
	}
	private val ogrenilen: SQLiteDatabase = SQLiteDatabase.openOrCreateDatabase(File(context.filesDir, "ogrenilen_$oyunId.db"), null).also {
		it.execSQL("CREATE TABLE IF NOT EXISTS ogren(n TEXT PRIMARY KEY, tr TEXT)")
	}
	private val kaliplar: List<Pair<Regex, String>> = kaliplariYukle()
	private val onbellek = LruCache<String, Sonuc>(4000)
	private val olmayan = LruCache<String, Boolean>(4000)

	private var cevirmen: Translator? = null
	@Volatile var cevirmenHazir = false
		private set

	data class Sonuc(val tr: String, val kaynak: Int)   // kaynak: 0 hazır veri, 1 öğrenilen, 2 cihaz çevirmeni

	val hazirVeriVar: Boolean get() = db != null
	val hazirVeriSayisi: Long by lazy {
		try { db?.rawQuery("SELECT count(*) FROM metin", null)?.use { if(it.moveToFirst()) it.getLong(0) else 0L } ?: 0L } catch(e: Exception) { 0L }
	}

	private fun kaliplariYukle(): List<Pair<Regex, String>>
	{
		val d = db ?: return emptyList()
		val liste = ArrayList<Pair<Regex, String>>()
		try
		{
			d.rawQuery("SELECT en, tr FROM kalip", null).use { c ->
				while(c.moveToNext())
				{
					val en = c.getString(0) ?: continue
					val tr = c.getString(1) ?: continue
					val parcalar = en.split(Regex("~[^~\\s]{1,40}~")).map { Normal.norm(it) }
					val desen = parcalar.joinToString("(.+?)") { Regex.escape(it) }
					liste.add(Regex("^\\s*" + desen.trim() + "\\s*$") to tr)
				}
			}
		}
		catch(e: Exception) { }
		return liste
	}

	fun cevirmeniHazirla(izinli: Boolean)
	{
		if(!izinli || cevirmen != null) return
		val c = Translation.getClient(TranslatorOptions.Builder()
			.setSourceLanguage(TranslateLanguage.ENGLISH)
			.setTargetLanguage(TranslateLanguage.TURKISH)
			.build())
		cevirmen = c
		c.downloadModelIfNeeded(DownloadConditions.Builder().build())
			.addOnSuccessListener { cevirmenHazir = true }
			.addOnFailureListener { Log.w(TAG, "çevirmen modeli inmedi", it) }
	}

	/** Hazır veri ve öğrenilenlerde arar (anında). */
	fun hemenBul(metin: String): Sonuc?
	{
		val n = Normal.norm(metin)
		if(n.length < 2) return null
		onbellek.get(n)?.let { return it }
		if(olmayan.get(n) != null) return null
		val s = ara(n)
		if(s != null) onbellek.put(n, s) else olmayan.put(n, true)
		return s
	}

	private fun ara(n: String): Sonuc?
	{
		val d = db
		if(d != null)
		{
			d.rawQuery("SELECT tr FROM metin WHERE n = ?", arrayOf(n)).use { if(it.moveToFirst() && !it.isNull(0)) return Sonuc(it.getString(0), 0) }
		}
		ogrenilen.rawQuery("SELECT tr FROM ogren WHERE n = ?", arrayOf(n)).use { if(it.moveToFirst() && !it.isNull(0)) return Sonuc(it.getString(0), 1) }
		for((desen, tr) in kaliplar)
		{
			val m = desen.find(n) ?: continue
			var sonuc = tr
			val tonlar = Regex("~[^~\\s]{1,40}~").findAll(tr).toList()
			for((i, t) in tonlar.withIndex())
				sonuc = sonuc.replace(t.value, (m.groupValues.getOrNull(i + 1) ?: "").trim())
			return Sonuc(sonuc, 0)
		}
		// OCR hatalı okuduysa: aynı başlangıçlı satırlar arasında en benzeri
		if(d != null && n.length >= 20)
		{
			var enIyi: String? = null
			var puan = 0.0
			d.rawQuery("SELECT n, tr FROM metin WHERE bas = ? LIMIT 300", arrayOf(n.take(12))).use { c ->
				while(c.moveToNext())
				{
					val p = Normal.benzerlik(n, c.getString(0))
					if(p > puan) { puan = p; enIyi = c.getString(1) }
				}
			}
			if(puan >= 0.86 && enIyi != null) return Sonuc(enIyi!!, 0)
		}
		return null
	}

	/** Hazır veride yoksa cihaz çevirmeniyle çevirir ve bir daha sormamak için öğrenir. */
	suspend fun cevir(metin: String, zamanAsimiMs: Long = 2500): Sonuc?
	{
		hemenBul(metin)?.let { return it }
		val c = cevirmen ?: return null
		if(!cevirmenHazir) return null
		val n = Normal.norm(metin)
		val tr = withTimeoutOrNull(zamanAsimiMs) { try { c.translate(metin.trim()).await() } catch(e: Exception) { null } } ?: return null
		if(tr.isBlank()) return null
		try
		{
			ogrenilen.insertWithOnConflict("ogren", null, ContentValues().apply { put("n", n); put("tr", tr) }, SQLiteDatabase.CONFLICT_REPLACE)
		}
		catch(e: Exception) { }
		val s = Sonuc(tr, 2)
		onbellek.put(n, s)
		olmayan.remove(n)
		return s
	}

	/** Birçok yazıyı tek çağrıda çevirir: satır satır birleştirilir, çeviri yine satırlara bölünür. Tutmazsa tek tek. */
	suspend fun cevirToplu(metinler: List<String>): List<String?>
	{
		val sonuc = MutableList<String?>(metinler.size) { hemenBul(metinler[it])?.tr }
		val c = cevirmen ?: return sonuc
		if(!cevirmenHazir) return sonuc
		val eksik = sonuc.indices.filter { sonuc[it] == null }
		if(eksik.isEmpty()) return sonuc
		for(parca in eksik.chunked(20))
		{
			val girdi = parca.joinToString("\n") { metinler[it].replace('\n', ' ').trim() }
			val cikti = withTimeoutOrNull(4000) { try { c.translate(girdi).await() } catch(e: Exception) { null } }
			val satirlar = cikti?.split('\n')?.map { it.trim() }
			if(satirlar != null && satirlar.size == parca.size)
			{
				parca.forEachIndexed { j, i ->
					val tr = satirlar[j]
					if(tr.isNotBlank())
					{
						sonuc[i] = tr
						ogren(metinler[i], tr)
					}
				}
			}
			else for(i in parca.take(8)) sonuc[i] = cevir(metinler[i], 1500)?.tr
		}
		return sonuc
	}

	private fun ogren(metin: String, tr: String)
	{
		val n = Normal.norm(metin)
		try { ogrenilen.insertWithOnConflict("ogren", null, ContentValues().apply { put("n", n); put("tr", tr) }, SQLiteDatabase.CONFLICT_REPLACE) } catch(e: Exception) { }
		onbellek.put(n, Sonuc(tr, 2))
		olmayan.remove(n)
	}

	fun kapat()
	{
		try { cevirmen?.close() } catch(e: Exception) { }
		try { db?.close() } catch(e: Exception) { }
		try { ogrenilen.close() } catch(e: Exception) { }
	}
}
