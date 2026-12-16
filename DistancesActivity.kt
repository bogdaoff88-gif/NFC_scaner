package com.route.nfcscanner

import android.os.Bundle
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class DistancesActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Db.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(TextView(this).apply {
            text = "Дистанции"
            textSize = 20f
            setPadding(0, 0, 0, dp(10))
        })

        val sc = ScrollView(this)
        list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        sc.addView(list)
        root.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

        root.addView(Button(this).apply {
            text = "Добавить дистанцию"
            setOnClickListener { addDialog { rebuild() } }
        })
        root.addView(Button(this).apply {
            text = "Назад"
            setOnClickListener { finish() }
        })

        setContentView(root)
        rebuild()
    }

    override fun onResume() {
        super.onResume()
        rebuild()
    }

    private fun rebuild() {
        list.removeAllViews()
        if (Db.dists.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Дистанций пока нет.\nНажмите «Добавить дистанцию»."
                setPadding(0, dp(10), 0, dp(10))
            })
            return
        }
        for (d in Db.dists) {
            val chain = Db.chainOf(d)
            val preview = if (chain.size <= 6) chain.joinToString(" → ") { Db.cpLabel(it) }
            else chain.take(3).joinToString(" → ") { Db.cpLabel(it) } + " → … → " + Db.cpLabel(Db.CP_FINISH)
            list.addView(Button(this).apply {
                text = d.name + (if (d.active) " — АКТИВНА" else " — выключена") +
                        (if (Db.currentDist == d.id) " ★" else "") + "\n" + preview
                setOnClickListener { menu(d) { rebuild() } }
            })
        }
    }

    private fun menu(d: Db.Dist, after: () -> Unit) {
        val items = mutableListOf<String>()
        items.add(if (d.active) "Выключить" else "Включить")
        items.add("КП дистанции")
        items.add(if (Db.currentDist == d.id) "★ Текущая дистанция" else "Сделать текущей")
        items.add("Переименовать")
        items.add("Удалить")
        AlertDialog.Builder(this)
            .setTitle(d.name)
            .setItems(items.toTypedArray()) { _, w ->
                when (w) {
                    0 -> {
                        d.active = !d.active
                        Db.save()
                        toast(if (d.active) "Дистанция включена" else "Дистанция выключена — отметки не принимаются")
                    }
                    1 -> editCps(d)
                    2 -> {
                        Db.currentDist = d.id
                        Db.save()
                        toast("Текущая дистанция: " + d.name)
                    }
                    3 -> renameDialog(d)
                    4 -> deleteDialog(d)
                }
                after()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun addDialog(after: () -> Unit) {
        val et = EditText(this).apply { hint = "Название (кириллица, например «Маршрут №30»)" }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(0))
        }
        wrap.addView(et)
        AlertDialog.Builder(this)
            .setTitle("Новая дистанция")
            .setView(wrap)
            .setPositiveButton("Добавить") { _, _ ->
                val name = et.text.toString().trim()
                if (name.isEmpty()) {
                    toast("Название не должно быть пустым")
                    return@setPositiveButton
                }
                if (Db.dists.any { it.name.equals(name, true) }) {
                    toast("Дистанция с таким названием уже есть")
                    return@setPositiveButton
                }
                val d = Db.Dist(Db.nextId(), name, mutableListOf(), true)
                Db.dists.add(d)
                if (Db.currentDist == -1L) Db.currentDist = d.id
                Db.save()
                toast("Добавлена: " + d.name)
                after()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun editCps(d: Db.Dist) {
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(0))
        }
        val et = EditText(this).apply {
            hint = "По одному номеру КП в строке"
            setSingleLine(false)
            minHeight = dp(200)
            setText(d.cps.joinToString("\n"))
        }
        wrap.addView(et)
        AlertDialog.Builder(this)
            .setTitle("КП дистанции \"" + d.name + "\"")
            .setMessage("Максимум 30 КП. Метки СТАРТ и ФИНИШ добавляются в цепочку автоматически.")
            .setView(wrap)
            .setPositiveButton("Сохранить") { _, _ ->
                val lines = et.text.toString().split("\n").map { it.trim() }.filter { it.isNotEmpty() }
                val nums = mutableListOf<Int>()
                var bad = false
                for (l in lines) {
                    val n = l.toIntOrNull()
                    if (n == null || n <= 0 || nums.contains(n)) {
                        bad = true
                        break
                    }
                    nums.add(n)
                }
                when {
                    bad -> toast("Ошибка: нужны уникальные целые положительные числа, по одному в строке")
                    nums.size > 30 -> toast("Указано " + nums.size + " КП. Максимум — 30")
                    else -> {
                        d.cps.clear()
                        d.cps.addAll(nums)
                        Db.save()
                        toast("Сохранено: " + Db.chainOf(d).joinToString(" → ") { Db.cpLabel(it) })
                    }
                }
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun renameDialog(d: Db.Dist) {
        val et = EditText(this).apply { setText(d.name) }
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(0))
        }
        wrap.addView(et)
        AlertDialog.Builder(this)
            .setTitle("Переименовать дистанцию")
            .setView(wrap)
            .setPositiveButton("Сохранить") { _, _ ->
                val name = et.text.toString().trim()
                if (name.isEmpty()) {
                    toast("Название не должно быть пустым")
                    return@setPositiveButton
                }
                if (Db.dists.any { it.id != d.id && it.name.equals(name, true) }) {
                    toast("Дистанция с таким названием уже есть")
                    return@setPositiveButton
                }
                d.name = name
                Db.save()
                toast("Переименована: " + d.name)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }

    private fun deleteDialog(d: Db.Dist) {
        AlertDialog.Builder(this)
            .setTitle("Удалить дистанцию")
            .setMessage("Удалить \"" + d.name + "\"? Отметки этой дистанции тоже будут удалены. Участники при следующем сканировании перейдут на текущую дистанцию.")
            .setPositiveButton("Удалить") { _, _ ->
                Db.dists.remove(d)
                Db.visits.removeAll { it.distId == d.id }
                Db.currentCp.remove(d.id)
                if (Db.currentDist == d.id) Db.currentDist = Db.dists.firstOrNull()?.id ?: -1L
                Db.save()
                toast("Удалена: " + d.name)
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
