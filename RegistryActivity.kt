package com.route.nfcscanner

import android.content.DialogInterface
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.ForegroundColorSpan
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class RegistryActivity : AppCompatActivity() {
    private val tf = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
    private val df = SimpleDateFormat("dd.MM.yyyy HH:mm:ss", Locale.getDefault())

    private var selected: Long = -1L
    private lateinit var out: TextView
    private lateinit var spDist: Spinner

    private class Prepared(
        val chain: List<String>,
        val sorted: List<Db.TagRec>,
        val firstBy: Map<String, Map<String, Long>>
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Db.init(this)
        selected = if (Db.currentDist != -1L) Db.currentDist
        else Db.dists.firstOrNull()?.id ?: -1L

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }

        spDist = Spinner(this)
        root.addView(spDist)

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        fun hbtn(text: String, onClick: () -> Unit) {
            row.addView(Button(this).apply {
                this.text = text
                setOnClickListener { onClick() }
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        }
        hbtn("Экспорт CSV") { exportCsv() }
        hbtn("Очистить") { confirmClear() }
        root.addView(row)

        out = TextView(this).apply {
            textSize = 15f
            setPadding(0, dp(10), 0, dp(10))
        }
        val sc = ScrollView(this)
        sc.addView(out)
        root.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(Button(this).apply {
            text = "Назад"
            setOnClickListener { finish() }
        })

        setContentView(root)
        rebuildSpinner()
    }

    override fun onResume() {
        super.onResume()
        rebuildSpinner()
    }

    private fun rebuildSpinner() {
        val names = Db.dists.map { if (it.active) it.name else it.name + " (выкл)" }
        spDist.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, names)
        val pos = Db.dists.indexOfFirst { it.id == selected }
        if (pos >= 0) spDist.setSelection(pos, false)
        spDist.onItemSelectedListener = object : android.widget.AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: android.widget.AdapterView<*>, view: android.view.View?, position: Int, id: Long) {
                if (position in Db.dists.indices) {
                    selected = Db.dists[position].id
                    render()
                }
            }
            override fun onNothingSelected(parent: android.widget.AdapterView<*>) {}
        }
        render()
    }

    private fun prepare(dist: Db.Dist): Prepared {
        val chain = Db.chainOf(dist)
        val chips = Db.tags.filter {
            it.kind == "chip" &&
                    (it.distId == dist.id || Db.visits.any { v -> v.chipUid == it.uid && v.distId == dist.id })
        }
        val rank = fun(grp: String): Int {
            val i = Db.GROUPS.indexOf(grp)
            return if (i < 0) Int.MAX_VALUE else i
        }
        val nat = fun(no: String): String {
            if (no.isNotEmpty() && no.all { it.isDigit() }) return "%010d".format(no.toInt())
            return no
        }
        val sorted = chips.sortedWith(compareBy({ rank(it.grp) }, { nat(it.chipNo) }, { it.name }))
        val firstBy = mutableMapOf<String, MutableMap<String, Long>>()
        for (v in Db.visits) {
            if (v.distId != dist.id) continue
            val m = firstBy.getOrPut(v.chipUid) { mutableMapOf() }
            if (!m.containsKey(v.cp)) m[v.cp] = v.ts
        }
        return Prepared(chain, sorted, firstBy)
    }

    private fun render() {
        val dist = Db.dists.find { it.id == selected }
        out.text = buildText(dist)
        title = if (dist != null) "Реестр — " + dist.name else "Реестр"
    }

    private fun buildText(dist: Db.Dist?): SpannableStringBuilder {
        val sb = SpannableStringBuilder()
        if (dist == null) {
            sb.append("Нет дистанций — создайте их в разделе «Дистанции».")
            return sb
        }
        val p = prepare(dist)
        if (p.sorted.isEmpty()) sb.append("В этой дистанции пока нет участников.\n\n")

        for (t in p.sorted) {
            val m = p.firstBy[t.uid] ?: emptyMap()
            val allDone = p.chain.all { m.containsKey(it) }
            val color = when {
                allDone -> Color.rgb(27, 126, 60)
                m.isNotEmpty() -> Color.rgb(178, 106, 0)
                else -> Color.rgb(136, 136, 136)
            }
            val titleLine = Db.chipLabel(t) + when {
                allDone -> " — все КП пройдены ✓"
                m.isNotEmpty() -> " — Пропущено: " +
                        p.chain.filter { !m.containsKey(it) }.joinToString(", ") { Db.cpLabel(it) }
                else -> " — отметок нет"
            }
            val start = sb.length
            sb.append(titleLine).append("\n")
            sb.setSpan(ForegroundColorSpan(color), start, sb.length, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)

            var prev: Long? = null
            for (cp in p.chain) {
                val ts = m[cp]
                if (ts == null) {
                    sb.append("   • ").append(Db.cpLabel(cp)).append(" — не пройден\n")
                } else {
                    val delta = if (prev == null) "(старт)" else "(+" + fmtDelta(ts - prev!!) + ")"
                    sb.append("   • ").append(Db.cpLabel(cp))
                        .append(" ").append(tf.format(Date(ts)))
                        .append(" ").append(delta).append("\n")
                    prev = ts
                }
            }
            val s = m[Db.CP_START]
            val f = m[Db.CP_FINISH]
            val total = if (s != null && f != null) fmtDelta(f - s) else null
            sb.append("   Итого (старт→финиш): ").append(total ?: "—").append("\n\n")
        }

        if (p.sorted.isNotEmpty()) {
            sb.append("ПО ГРУППАМ\n")
            val rank = fun(grp: String): Int {
                val i = Db.GROUPS.indexOf(grp)
                return if (i < 0) Int.MAX_VALUE else i
            }
            val groups = p.sorted.map { it.grp }.distinct().sortedBy { rank(it) }
            for (gr in groups) {
                val inGrp = p.sorted.filter { it.grp == gr }
                val finished = inGrp.count { c -> p.chain.all { p.firstBy[c.uid]?.containsKey(it) == true } }
                val times = inGrp.mapNotNull { c ->
                    val m = p.firstBy[c.uid]
                    if (m == null) null else {
                        val s = m[Db.CP_START]
                        val f = m[Db.CP_FINISH]
                        if (s != null && f != null) f - s else null
                    }
                }
                val avg = if (times.isEmpty()) "—" else fmtDelta(times.average().toLong())
                sb.append("   ").append(if (gr.isEmpty()) "Без группы" else gr)
                    .append(": участников ").append(inGrp.size)
                    .append(", финишировали ").append(finished)
                    .append(", среднее время ").append(avg).append("\n")
            }
            sb.append("\n")
        }
        return sb
    }

    private fun esc(s: String): String =
        s.replace(";", " ").replace("\n", " ").replace("\r", " ")

    private fun exportCsv() {
        val dist = Db.dists.find { it.id == selected } ?: run {
            toast("Нет выбранной дистанции")
            return
        }
        val p = prepare(dist)
        val sb = StringBuilder()

        sb.append("Дистанция;${esc(dist.name)}\r\n\r\n")

        sb.append("ОТМЕТКИ\r\nУчастник;КП;Время;Дата и время\r\n")
        for (v in Db.visits.filter { it.distId == dist.id }.sortedBy { it.ts }) {
            val t = Db.tags.find { it.uid == v.chipUid }
            sb.append("${esc(t?.let { Db.chipLabel(it) } ?: v.chipUid)};")
            sb.append("${esc(Db.cpLabel(v.cp))};${tf.format(Date(v.ts))};${df.format(Date(v.ts))}\r\n")
        }

        sb.append("\r\nТАЙМИНГ ПО КП\r\n№;Группа;Участник;Тайминг КП;Итого;Пропущено\r\n")
        for (t in p.sorted) {
            val m = p.firstBy[t.uid] ?: emptyMap()
            var prev: Long? = null
            val cells = StringBuilder()
            for (cp in p.chain) {
                val ts = m[cp]
                if (ts != null) {
                    val delta = if (prev == null) "старт" else "+" + fmtDelta(ts - prev)
                    cells.append(Db.cpLabel(cp) + " " + tf.format(Date(ts)) + " (" + delta + "); ")
                    prev = ts
                } else {
                    cells.append(Db.cpLabel(cp) + " — не пройден; ")
                }
            }
            val s = m[Db.CP_START]
            val f = m[Db.CP_FINISH]
            val total = if (s != null && f != null) fmtDelta(f - s) else "—"
            val miss = p.chain.filter { !m.containsKey(it) }.joinToString(", ") { Db.cpLabel(it) }
            sb.append("${esc(t.chipNo)};${esc(t.grp)};${esc(t.name)};${esc(cells.toString())};$total;${esc(miss)}\r\n")
        }

        sb.append("\r\nПО ГРУППАМ\r\nГруппа;Участников;Финишировали;Среднее время\r\n")
        val rank = fun(grp: String): Int {
            val i = Db.GROUPS.indexOf(grp)
            return if (i < 0) Int.MAX_VALUE else i
        }
        val groups = p.sorted.map { it.grp }.ifEmpty { listOf("") }.distinct().sortedBy { rank(it) }
        for (gr in groups) {
            val namesIn = p.sorted.filter { it.grp == gr }
            val finished = namesIn.count { c -> p.chain.all { p.firstBy[c.uid]?.containsKey(it) == true } }
            val times = namesIn.mapNotNull { c ->
                val m = p.firstBy[c.uid]
                if (m == null) null else {
                    val s = m[Db.CP_START]
                    val f = m[Db.CP_FINISH]
                    if (s != null && f != null) f - s else null
                }
            }
            val avg = if (times.isEmpty()) "—" else fmtDelta(times.average().toLong())
            sb.append("${esc(gr.ifEmpty { "Без группы" })};${namesIn.size};$finished;$avg\r\n")
        }

        val safeName = dist.name.replace(Regex("[^А-Яа-яЁёA-Za-z0-9 №\\-]"), "_")
        val f = File(getExternalFilesDir(null),
            "registry_${safeName}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.csv")
        f.writeText(sb.toString(), Charsets.UTF_8)

        val uri = FileProvider.getUriForFile(this, "com.route.nfcscanner.fileprovider", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/csv"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Реестр: " + dist.name)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        startActivity(Intent.createChooser(send, "Отправить реестр"))
        toast("Сохранено: " + f.name)
    }

    private fun confirmClear() {
        val dist = Db.dists.find { it.id == selected } ?: return
        AlertDialog.Builder(this)
            .setTitle("Очистить реестр")
            .setMessage("Удалить все отметки дистанции \"" + dist.name + "\"?")
            .setPositiveButton("Очистить") { _: DialogInterface, _: Int ->
                Db.visits.removeAll { it.distId == selected }
                Db.save()
                render()
                toast("Реестр дистанции очищен")
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
