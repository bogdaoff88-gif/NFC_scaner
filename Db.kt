package com.route.nfcscanner

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

object Db {
    const val CP_START = "СТАРТ"
    const val CP_FINISH = "ФИНИШ"
    val GROUPS = listOf(
        "М8", "Ж8", "М10", "Ж10", "М12", "Ж12",
        "М14", "Ж14", "М16", "Ж16", "М18", "Ж18"
    )

    class TagRec(
        val uid: String,
        var name: String,
        var kind: String,      // "chip" — чип участника, "cp" — метка КП
        var chipNo: String,
        var grp: String,
        var distId: Long
    )

    class Dist(
        val id: Long,
        var name: String,
        val cps: MutableList<Int>,
        var active: Boolean
    )

    class Visit(val chipUid: String, val distId: Long, val cp: String, val ts: Long)

    val tags = mutableListOf<TagRec>()
    val dists = mutableListOf<Dist>()
    val visits = mutableListOf<Visit>()

    var currentDist: Long = -1
    var currentChip: String = ""
    val currentCp = mutableMapOf<Long, String>() // distId -> ключ КП ("СТАРТ"|"ФИНИШ"|"12")

    private var ctx: Context? = null

    fun init(c: Context) {
        ctx = c.applicationContext
        load()
    }

    private fun file(): File = File(ctx!!.getExternalFilesDir(null), "db.json")

    fun save() {
        try {
            val root = JSONObject()
            root.put("currentDist", currentDist)
            root.put("currentChip", currentChip)
            val cj = JSONObject()
            for ((k, v) in currentCp) cj.put(k.toString(), v)
            root.put("currentCp", cj)

            val dt = JSONArray()
            for (d in dists) {
                dt.put(
                    JSONObject()
                        .put("id", d.id)
                        .put("name", d.name)
                        .put("cps", JSONArray(d.cps))
                        .put("active", d.active)
                )
            }
            root.put("dists", dt)

            val tt = JSONArray()
            for (t in tags) {
                tt.put(
                    JSONObject()
                        .put("uid", t.uid)
                        .put("name", t.name)
                        .put("kind", t.kind)
                        .put("chipNo", t.chipNo)
                        .put("grp", t.grp)
                        .put("distId", t.distId)
                )
            }
            root.put("tags", tt)

            val vt = JSONArray()
            for (v in visits) {
                vt.put(
                    JSONObject()
                        .put("uid", v.chipUid)
                        .put("distId", v.distId)
                        .put("cp", v.cp)
                        .put("ts", v.ts)
                )
            }
            root.put("visits", vt)

            file().writeText(root.toString(), Charsets.UTF_8)
        } catch (_: Exception) {
        }
    }

    private fun load() {
        try {
            val f = file()
            if (!f.exists()) return
            val root = JSONObject(f.readText())
            currentDist = root.optLong("currentDist", -1L)
            currentChip = root.optString("currentChip", "")
            val cj = root.optJSONObject("currentCp")
            if (cj != null) for (k in cj.keys()) currentCp[k.toLong()] = cj.getString(k)

            val dt = root.optJSONArray("dists")
            if (dt != null) for (i in 0 until dt.length()) {
                val o = dt.getJSONObject(i)
                val cps = mutableListOf<Int>()
                val ca = o.optJSONArray("cps")
                if (ca != null) for (j in 0 until ca.length()) cps.add(ca.getInt(j))
                dists.add(Dist(o.getLong("id"), o.getString("name"), cps, o.optBoolean("active", true)))
            }

            val tt = root.optJSONArray("tags")
            if (tt != null) for (i in 0 until tt.length()) {
                val o = tt.getJSONObject(i)
                tags.add(
                    TagRec(
                        o.getString("uid"),
                        o.getString("name"),
                        o.optString("kind", "chip"),
                        o.optString("chipNo", ""),
                        o.optString("grp", ""),
                        o.optLong("distId", -1L)
                    )
                )
            }

            val vt = root.optJSONArray("visits")
            if (vt != null) for (i in 0 until vt.length()) {
                val o = vt.getJSONObject(i)
                visits.add(Visit(o.getString("uid"), o.getLong("distId"), o.getString("cp"), o.getLong("ts")))
            }
        } catch (_: Exception) {
        }
    }

    fun cpLabel(key: String): String = when (key) {
        CP_START -> CP_START
        CP_FINISH -> CP_FINISH
        else -> "КП-$key"
    }

    fun cpKeyOfName(name: String): String? {
        val n = name.trim()
        if (n.equals(CP_START, true)) return CP_START
        if (n.equals(CP_FINISH, true)) return CP_FINISH
        if (n.length > 3 && n.substring(0, 3).equals("КП-", true)) {
            val num = n.substring(3).trim()
            if (num.isNotEmpty() && num.all { it.isDigit() }) return num.toInt().toString()
        }
        return null
    }

    fun chipLabel(t: TagRec): String {
        val parts = mutableListOf<String>()
        if (t.chipNo.isNotEmpty()) parts.add("№" + t.chipNo)
        parts.add(t.name)
        if (t.grp.isNotEmpty()) parts.add("(" + t.grp + ")")
        return parts.joinToString(" ")
    }

    fun chainOf(d: Dist): List<String> =
        listOf(CP_START) + d.cps.map { it.toString() } + listOf(CP_FINISH)

    fun nextId(): Long = (dists.maxOfOrNull { it.id } ?: 0L) + 1L

    fun distName(id: Long): String = dists.find { it.id == id }?.name ?: "—"
}
