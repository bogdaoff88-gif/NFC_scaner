package com.route.nfcscanner

import android.app.PendingIntent
import android.content.Intent
import android.content.IntentFilter
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.os.Build
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    private var nfc: NfcAdapter? = null
    private var pending: PendingIntent? = null
    private var filters: Array<IntentFilter>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Db.init(this)
        nfc = NfcAdapter.getDefaultAdapter(this)

        val scroll = ScrollView(this)
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(30), dp(20), dp(20))
        }
        fun label(text: String) {
            box.addView(TextView(this).apply {
                this.text = text
                textSize = 15f
                setPadding(0, dp(10), 0, dp(10))
            })
        }
        fun btn(text: String, onClick: () -> Unit) {
            box.addView(Button(this).apply {
                this.text = text
                setOnClickListener { onClick() }
            })
        }
        label(if (nfc == null) "NFC на этом устройстве недоступен" else "Приложите метку к задней панели телефона")
        btn("Реестр") { startActivity(Intent(this, RegistryActivity::class.java)) }
        btn("Дистанции") { startActivity(Intent(this, DistancesActivity::class.java)) }
        btn("Метки") { startActivity(Intent(this, TagsActivity::class.java)) }
        btn("Контекст") { showContextDialog() }
        btn("Выход") { finish() }
        scroll.addView(box)
        setContentView(scroll)

        if (nfc != null) {
            pending = PendingIntent.getActivity(
                this, 0,
                Intent(this, javaClass).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            filters = arrayOf(IntentFilter(NfcAdapter.ACTION_TAG_DISCOVERED))
        }
        handleTagIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        try {
            nfc?.enableForegroundDispatch(this, pending, filters, null)
        } catch (_: Exception) {
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            nfc?.disableForegroundDispatch(this)
        } catch (_: Exception) {
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleTagIntent(intent)
    }

    private fun handleTagIntent(i: Intent?) {
        if (i == null) return
        val tag: Tag? = if (Build.VERSION.SDK_INT >= 33)
            i.getParcelableExtra(NfcAdapter.EXTRA_TAG, Tag::class.java)
        else
            @Suppress("DEPRECATION") i.getParcelableExtra(NfcAdapter.EXTRA_TAG)
        if (tag == null) return
        handleTag(tag)
    }

    private fun handleTag(tag: Tag) {
        val uid = tag.id.joinToString("") { "%02X".format(it) }
        val rec = Db.tags.find { it.uid == uid }
        if (rec == null) {
            askRegister(uid)
            return
        }
        if (rec.kind == "chip") {
            var dist = Db.dists.find { it.id == rec.distId }
            if (dist == null) {
                dist = Db.dists.find { it.id == Db.currentDist }
                if (dist != null) {
                    rec.distId = dist.id
                    Db.save()
                }
            }
            if (dist == null) {
                toast("Сначала создайте дистанцию («Дистанции»)")
                return
            }
            val cpKey = Db.currentCp[dist.id]
            if (cpKey == null) {
                toast("Задайте текущий КП для дистанции \"" + dist.name + "\" («Контекст»)")
                return
            }
            recordVisit(dist, rec, cpKey)
        } else {
            val chip = Db.tags.find { it.uid == Db.currentChip && it.kind == "chip" }
            if (chip == null) {
                toast("Сначала выберите текущего участника («Контекст»)")
                return
            }
            var dist = Db.dists.find { it.id == chip.distId }
            if (dist == null) dist = Db.dists.find { it.id == Db.currentDist }
            if (dist == null) {
                toast("Не выбрана дистанция")
                return
            }
            val cpKey = Db.cpKeyOfName(rec.name)
            if (cpKey == null) {
                toast("Неизвестный КП: " + rec.name)
                return
            }
            recordVisit(dist, chip, cpKey)
        }
    }

    private fun recordVisit(dist: Db.Dist, chip: Db.TagRec, cpKey: String) {
        if (!dist.active) {
            toast("Дистанция \"" + dist.name + "\" выключена — отметка не записана")
            return
        }
        val chain = Db.chainOf(dist)
        if (cpKey != Db.CP_START && cpKey != Db.CP_FINISH && !chain.contains(cpKey)) {
            toast(Db.cpLabel(cpKey) + " не входит в дистанцию \"" + dist.name + "\" — отметка не записана")
            return
        }
        if (Db.visits.any { it.chipUid == chip.uid && it.distId == dist.id && it.cp == cpKey }) {
            toast("✓ " + Db.chipLabel(chip) + " — " + Db.cpLabel(cpKey) + ": уже отмечен (повтор не записан)")
            return
        }
        Db.visits.add(Db.Visit(chip.uid, dist.id, cpKey, System.currentTimeMillis()))
        Db.save()

        val done = Db.visits.filter { it.chipUid == chip.uid && it.distId == dist.id }.map { it.cp }.toSet()
        val idx = chain.indexOf(cpKey)
        val missed = if (idx >= 0) chain.subList(0, idx).filter { !done.contains(it) } else emptyList()
        val base = "✓ Отметка: " + Db.chipLabel(chip) + " @ " + Db.cpLabel(cpKey)
        toast(if (missed.isEmpty()) base else base + "\n⚠ Пропущено: " + missed.joinToString(", ") { Db.cpLabel(it) })
    }

    // ---------- Регистрация новой метки ----------

    private fun askRegister(uid: String) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(0))
        }
        val rg = RadioGroup(this)
        val rbChip = RadioButton(this).apply { text = "Чип участника"; isChecked = true }
        val rbCp = RadioButton(this).apply { text = "Метка КП" }
        rg.addView(rbChip)
        rg.addView(rbCp)
        box.addView(rg)

        val etName = EditText(this).apply { hint = "Имя участника" }
        val etNo = EditText(this).apply { hint = "Номер чипа (например, 12)" }
        val spGrp = Spinner(this)
        val grpItems = mutableListOf("— без группы") + Db.GROUPS
        spGrp.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, grpItems)

        val distIds = mutableListOf(-1L)
        val distNames = mutableListOf("— без дистанции")
        for (d in Db.dists) {
            distIds.add(d.id)
            distNames.add(d.name)
        }
        val spDist = Spinner(this)
        spDist.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, distNames)

        box.addView(etName)
        box.addView(etNo)
        box.addView(spGrp)
        box.addView(spDist)

        fun applyMode(chip: Boolean) {
            etName.hint = if (chip) "Имя участника" else "Номер КП (или СТАРТ / ФИНИШ)"
            val vis = if (chip) LinearLayout.VISIBLE else LinearLayout.GONE
            etNo.visibility = vis
            spGrp.visibility = vis
            spDist.visibility = vis
        }
        applyMode(true)
        rg.setOnCheckedChangeListener { _, _ -> applyMode(rbChip.isChecked) }

        AlertDialog.Builder(this)
            .setTitle("Новая метка")
            .setView(box)
            .setPositiveButton("Сохранить") { _, _ ->
                if (rbChip.isChecked) {
                    val name = etName.text.toString().trim()
                    if (name.isEmpty()) {
                        toast("Имя не должно быть пустым")
                        return@setPositiveButton
                    }
                    val grp = grpItems[spGrp.selectedItemPosition].takeIf { it != grpItems[0] } ?: ""
                    var distId = distIds[spDist.selectedItemPosition]
                    if (distId == -1L) distId = Db.currentDist
                    val rec = Db.TagRec(uid, name, "chip", etNo.text.toString().trim(), grp, distId)
                    Db.tags.add(rec)
                    Db.currentChip = uid
                    Db.save()
                    toast("✓ Зарегистрирован: " + Db.chipLabel(rec) +
                            "\nКонтекст: выберите текущий КП для отметок")
                } else {
                    val raw = etName.text.toString().trim()
                    val key = Db.cpKeyOfName(raw)
                    if (key == null) {
                        toast("Введите номер КП (например, 7) или СТАРТ / ФИНИШ")
                    } else {
                        Db.tags.add(Db.TagRec(uid, Db.cpLabel(key), "cp", "", "", -1L))
                        Db.save()
                        toast("✓ Зарегистрирован КП: " + Db.cpLabel(key))
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    // ---------- Контекст ----------

    private fun showContextDialog() {
        val act = Db.dists.filter { it.active }
        if (act.isEmpty()) {
            toast("Нет активных дистанций («Дистанции»)")
            return
        }
        val names = act.map { it.name }.toTypedArray()
        val idx = act.indexOfFirst { it.id == Db.currentDist }
        AlertDialog.Builder(this)
            .setTitle("Дистанция")
            .setSingleChoiceItems(names, idx) { d, w ->
                val dist = act[w]
                Db.currentDist = dist.id
                Db.save()
                d.dismiss()
                showCpDialog(dist)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showCpDialog(dist: Db.Dist) {
        val chain = Db.chainOf(dist)
        val labels = chain.map { Db.cpLabel(it) }.toTypedArray()
        val cur = Db.currentCp[dist.id]
        val idx = cur?.let { chain.indexOf(it) } ?: -1
        AlertDialog.Builder(this)
            .setTitle("Текущий КП — " + dist.name)
            .setSingleChoiceItems(labels, idx) { d, w ->
                Db.currentCp[dist.id] = chain[w]
                Db.save()
                d.dismiss()
                showChipDialog(dist)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun showChipDialog(dist: Db.Dist) {
        val chips = Db.tags.filter { it.kind == "chip" && it.distId == dist.id }
        val names = mutableListOf("— без текущего участника")
        for (c in chips) names.add(Db.chipLabel(c))
        val idx = chips.indexOfFirst { it.uid == Db.currentChip } + 1
        AlertDialog.Builder(this)
            .setTitle("Текущий участник — " + dist.name)
            .setSingleChoiceItems(names.toTypedArray(), idx) { d, w ->
                Db.currentChip = if (w == 0) "" else chips[w - 1].uid
                Db.save()
                val cp = Db.currentCp[dist.id]
                toast("Контекст: " + dist.name +
                        (if (cp != null) " / " + Db.cpLabel(cp) else ""))
                d.dismiss()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
