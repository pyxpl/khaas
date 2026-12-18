package com.khaas.player.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** One festival occurrence. [days] > 1 for a festival that runs several days (Navratri / Garba = 9). */
class FestEvent(val id: String, val date: LocalDate, val days: Int = 1) {
    val end: LocalDate get() = date.plusDays((days - 1).toLong())
}

/** What the home card says. Every picture in assets/greetings/fest_<id>.webp belongs to one of these ids. */
class FestInfo(val name: String, val greeting: String, val wish: String)

/**
 * Festival calendar for the home greeting.
 *
 * Where the dates come from, in order of trust:
 *  1. The calendar fetched from the web (Google's public "Holidays in India" calendar), refreshed at most once a week and kept in
 *     filesDir so it works offline afterwards. It replaces the bundled date for the same festival in the same year.
 *  2. assets/festivals.json: bundled dates for 2026-2032 (lunar festivals computed from real sun and moon positions, Holi and
 *     Janmashtami taken from the published holiday tables). Used on a first start, offline, or when the web gives nothing.
 * If neither knows the day, there is no festival and Home just shows a normal picture.
 */
object Festivals {
    private const val ICS_URL = "https://calendar.google.com/calendar/ical/en.indian%23holiday%40group.v.calendar.google.com/public/basic.ics"
    private const val CACHE_FILE = "festivals_online.json"
    private const val MAX_AGE_MS = 7L * 24 * 3600 * 1000

    @Volatile private var bundled: List<FestEvent> = emptyList()
    @Volatile private var all: List<FestEvent> = emptyList()

    val INFO: Map<String, FestInfo> = mapOf(
        "new_year" to FestInfo("New Year", "Happy New Year", "Another year of us. Here's to every page we haven't written yet."),
        "makar_sankranti" to FestInfo("Makar Sankranti", "Happy Makar Sankranti", "Let our hearts fly higher than every kite in the sky."),
        "saraswati_pooja" to FestInfo("Saraswati Puja", "Happy Saraswati Puja", "May every day with you teach me something new about love."),
        "shivratri" to FestInfo("Maha Shivratri", "Happy Maha Shivratri", "Steady as devotion, together through the quiet night."),
        "holika_dahan" to FestInfo("Holika Dahan", "Happy Holika Dahan", "Let the fire take what's old. I'm keeping the warmth between us."),
        "holi" to FestInfo("Holi", "Happy Holi", "Colour my world the way you always do."),
        "gudi_padwa" to FestInfo("Gudi Padwa", "Happy Gudi Padwa", "A fresh beginning, and you're in every plan I make."),
        "teej" to FestInfo("Teej", "Happy Teej", "Monsoon swings, green bangles and you. That's the whole wish."),
        "janmasthami" to FestInfo("Janmashtami", "Happy Janmashtami", "Like Radha and Krishna, may our love always find its way back."),
        "ganesh_chaturthi" to FestInfo("Ganesh Chaturthi", "Happy Ganesh Chaturthi", "May every beginning of ours be blessed and every hurdle small."),
        "onam" to FestInfo("Onam", "Happy Onam", "A feast, a flower carpet and the sweetest company."),
        "ganesh_visarjan" to FestInfo("Ganesh Visarjan", "Ganpati Bappa Morya", "Till next year, Bappa. Thank you for keeping us close."),
        "garba" to FestInfo("Navratri", "Happy Navratri", "Nine nights of dancing, and my favourite partner is you."),
        "karwa_chauth" to FestInfo("Karwa Chauth", "Happy Karwa Chauth", "A moonlit promise that grows stronger every year."),
        "diwali" to FestInfo("Diwali", "Happy Diwali", "Every diya is lit for you. You are my brightest light.")
    )

    // ------------------------------------------------------------------ loading
    private fun parseJson(text: String): List<FestEvent> {
        val arr: JSONArray = JSONObject(text).getJSONArray("events")
        val out = ArrayList<FestEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.optString("id")
            if (id !in INFO) continue
            val d = runCatching { LocalDate.parse(o.getString("date")) }.getOrNull() ?: continue
            out.add(FestEvent(id, d, o.optInt("days", 1).coerceIn(1, 14)))
        }
        return out
    }

    /** Reads the bundled calendar and the last web copy. Cheap; call off the main thread. */
    fun load(ctx: Context) {
        bundled = runCatching { parseJson(ctx.assets.open("festivals.json").bufferedReader().use { it.readText() }) }.getOrDefault(emptyList())
        val online = runCatching {
            val f = File(ctx.filesDir, CACHE_FILE)
            if (f.exists()) parseJson(f.readText()) else emptyList()
        }.getOrDefault(emptyList())
        all = merge(bundled, online)
    }

    private fun merge(base: List<FestEvent>, online: List<FestEvent>): List<FestEvent> {
        val replaced = online.map { it.id to it.date.year }.toSet()
        return (base.filter { (it.id to it.date.year) !in replaced } + online).sortedBy { it.date }
    }

    // ------------------------------------------------------------------ queries
    fun today(d: LocalDate): FestEvent? = all.firstOrNull { !d.isBefore(it.date) && !d.isAfter(it.end) }

    /** The next [n] festivals after [d] with how many days away each one is. */
    fun upcoming(d: LocalDate, n: Int): List<Pair<FestEvent, Long>> =
        all.filter { it.date.isAfter(d) }.take(n).map { it to ChronoUnit.DAYS.between(d, it.date) }

    // ------------------------------------------------------------------ web refresh
    /** Fetches the web calendar when the saved copy is older than a week. True when the calendar changed. Network errors are ignored. */
    suspend fun refreshIfStale(ctx: Context, http: OkHttpClient): Boolean = withContext(Dispatchers.IO) {
        val f = File(ctx.filesDir, CACHE_FILE)
        val age = if (f.exists()) System.currentTimeMillis() - f.lastModified() else Long.MAX_VALUE
        if (age < MAX_AGE_MS) return@withContext false
        val text = runCatching { http.fetchStringOrNull(ICS_URL) }.getOrNull() ?: return@withContext false
        val ev = parseIcs(text, LocalDate.now())
        runCatching {
            val arr = JSONArray()
            ev.forEach { arr.put(JSONObject().put("id", it.id).put("date", it.date.toString()).put("days", it.days)) }
            f.writeText(JSONObject().put("version", 1).put("events", arr).toString())
        }
        all = merge(bundled, ev)
        ev.isNotEmpty()
    }

    /** Minimal iCalendar reader: only DTSTART and SUMMARY of each VEVENT, only the festivals we have a picture for. */
    internal fun parseIcs(raw: String, today: LocalDate): List<FestEvent> {
        val text = raw.replace("\r\n", "\n").replace("\n ", "").replace("\n\t", "")
        val from = today.minusDays(1); val to = today.plusDays(900)
        val out = ArrayList<FestEvent>()
        var inEv = false; var start: LocalDate? = null; var summary = ""
        for (line in text.split('\n')) {
            when {
                line.startsWith("BEGIN:VEVENT") -> { inEv = true; start = null; summary = "" }
                line.startsWith("END:VEVENT") -> {
                    val s = start
                    if (inEv && s != null && !s.isBefore(from) && !s.isAfter(to)) idFor(summary)?.let { out.add(FestEvent(it, s, if (it == "garba") 9 else 1)) }
                    inEv = false
                }
                inEv && line.startsWith("DTSTART") -> start = icsDate(line.substringAfterLast(':'))
                inEv && line.startsWith("SUMMARY") -> summary = line.substringAfter(':').trim()
            }
        }
        return out.distinctBy { it.id to it.date }
    }

    private fun icsDate(v: String): LocalDate? {
        val s = v.trim()
        if (s.length < 8) return null
        return runCatching { LocalDate.of(s.substring(0, 4).toInt(), s.substring(4, 6).toInt(), s.substring(6, 8).toInt()) }.getOrNull()
    }

    private val HOLI = Regex("\\bholi\\b")

    /** Maps a calendar entry's title to one of our festival ids; null for everything we have no picture for. */
    internal fun idFor(title: String): String? {
        val s = title.lowercase()
        if (listOf("choti", "chhoti", "naraka", "govardhan", "dhanteras", "bhai dooj", "lakshmi").any { it in s }) return null
        return when {
            "holika" in s -> "holika_dahan"
            HOLI.containsMatchIn(s) -> "holi"
            "diwali" in s || "deepavali" in s -> "diwali"
            "shivaratri" in s || "shivratri" in s -> "shivratri"
            "anant chaturdashi" in s -> "ganesh_visarjan"
            "ganesh chaturthi" in s || "ganesh chathurthi" in s || "vinayaka chaturthi" in s -> "ganesh_chaturthi"
            "janmashtami" in s -> "janmasthami"
            "onam" in s -> "onam"
            "karva" in s || "karwa" in s -> "karwa_chauth"
            "makar sankranti" in s -> "makar_sankranti"
            "gudi padwa" in s -> "gudi_padwa"
            "vasant panchami" in s || "basant panchami" in s || "saraswati puja" in s || "saraswati pooja" in s -> "saraswati_pooja"
            "hariyali teej" in s || "sawan teej" in s -> "teej"
            else -> null
        }
    }
}
