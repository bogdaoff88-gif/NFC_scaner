package com.route.nfcscanner

import android.content.DialogInterface
import android.os.Bundle
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

class TagsActivity : AppCompatActivity() {
    private lateinit var list: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Db.init(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        root.addView(TextView(this).apply {
            text = "Метки"
            textSize = 20f
            setPadding(0, 0, 0, dp(10))
        })

        val sc = ScrollView(this)
        list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sc.addView(list)
        root.addView(sc, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f))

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
        if (Db.tags.isEmpty()) {
            list.addView(TextView(this).apply {
                text = "Меток пока нет.\nПриложите метку к телефону на главном экране, чтобы зарегистрировать."
                setPadding(0, dp(10), 0, dp(10))
            })
            return
        }
        for (t in Db.tags) {
            val desc = if (t.kind == "chip")
                "чип участника · дистанция: " + Db.distName(t.distId)
            else
                "метка КП"
            list.addView(Button(this).apply {
                text = (if (t.kind == "chip") Db.chipLabel(t) else t.name) + "\n" + desc
                setOnClickListener { editDialog(t) { rebuild() } }
            })
        }
    }

    private fun editDialog(t: Db.TagRec, after: () -> Unit) {
        val isChip = t.kind == "chip"
        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), dp(0))
        }

        val etName = EditText(this).apply {
            hint = if (isChip) "Имя участника" else "Номер КП (или СТАРТ / ФИНИШ)"
            setText(if (isChip) t.name else (Db.cpKeyOfName(t.name) ?: t.name))
        }
        wrap.addView(etName)

        val etNo = EditText(this).apply {
            hint = "Номер чипа"
            setText(t.chipNo)
        }
        wrap.addView(etNo)

        val grpItems = mutableListOf("— без группы") + Db.GROUPS
        val spGrp = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, grpItems)
        }
        val grIdx = grpItems.indexOf(t.grp.ifEmpty { grpItems[0] })
        if (grIdx >= 0) spGrp.setSelection(grIdx)
        wrap.addView(spGrp)

        val distIds = mutableListOf(-1L)
        val distNames = mutableListOf("— без дистанции")
        for (d in Db.dists) {
            distIds.add(d.id)
            distNames.add(if (d.active) d.name else d.name + " (выкл)")
        }
        val spDist = Spinner(this).apply {
            adapter = ArrayAdapter(context, android.R.layout.simple_spinner_dropdown_item, distNames)
        }
        val diIdx = distIds.indexOf(t.distId)
        if (diIdx >= 0) spDist.setSelection(diIdx)
        wrap.addView(spDist)

        if (!isChip) {
            etNo.visibility = android.view.View.GONE
            spGrp.visibility = android.view.View.GONE
            spDist.visibility = android.view.View.GONE
        }

        AlertDialog.Builder(this)
            .setTitle(if (isChip) "Редактировать чип" else "Редактировать метку КП")
            .setView(wrap)
            .setPositiveButton("Сохранить") { _, _ ->
                if (isChip) {
                    val name = etName.text.toString().trim()
                    if (name.isEmpty()) {
                        toast("Имя не должно быть пустым")
                        return@setPositiveButton
                    }
                    t.name = name
                    t.chipNo = etNo.text.toString().trim()
                    t.grp = grpItems[spGrp.selectedItemPosition].takeIf { it != grpItems[0] } ?: ""
                    val dIdx = spDist.selectedItemPosition
                    if (dIdx in distIds.indices) t.distId = distIds[dIdx]
                    Db.save()
                    toast("Сохранено: " + Db.chipLabel(t))
                } else {
                    val key = Db.cpKeyOfName(etName.text.toString())
                    if (key == null) {
                        toast("Введите номер КП (например, 7) или СТАРТ / ФИНИШ")
                    } else {
                        t.name = Db.cpLabel(key)
                        Db.save()
                        toast("Сохранено: " + t.name)
                    }
                }
                after()
            }
            .setNeutralButton("Удалить") { _: DialogInterface, _: Int ->
                AlertDialog.Builder(this)
                    .setTitle("Удалить метку")
                    .setMessage("Удалить \"" + (if (isChip) Db.chipLabel(t) else t.name) + "\" и все её отметки?")
                    .setPositiveButton("Удалить") { _: DialogInterface, _: Int ->
                        Db.tags.remove(t)
                        Db.visits.removeAll { it.chipUid == t.uid }
                        if (Db.currentChip == t.uid) Db.currentChip = ""
                        Db.save()
                        toast("Удалено")
                        after()
                    }
                    .setNegativeButton("Отмена", null)
                    .show()
            }
            .setNegativeButton("Отмена", null)
            .show()
    }
}
