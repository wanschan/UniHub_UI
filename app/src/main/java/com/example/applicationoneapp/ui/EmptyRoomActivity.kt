package com.example.applicationoneapp.ui

import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.widget.AppCompatTextView
import com.example.applicationoneapp.R
import com.example.applicationoneapp.common.Pal
import com.example.applicationoneapp.common.Ui
import com.example.applicationoneapp.common.Ui.mono
import com.example.applicationoneapp.ui.widget.pressFeedback
import com.example.applicationoneapp.ui.widget.sdpI

/**
 * 空闲教室：选教学楼 + 选节次，列出可用教室。
 *
 * 数据按「楼栋 + 房号 + 节次」做确定性散列生成，不联网也能演示；
 * 接真实排课接口时把 [rooms] 换成服务端返回即可，界面不用动。
 */
class EmptyRoomActivity : BasePageActivity() {

    private data class Room(val name: String, val capacity: Int, val free: Boolean)

    private val buildings = listOf("A 座" to "A", "B 座" to "B", "C 座" to "C", "图书馆" to "L")
    private val slots = listOf("1–2 节", "3–4 节", "5–6 节", "7–8 节")

    private var building = 0
    private var slot = 0

    private lateinit var listBox: LinearLayout
    private lateinit var summaryTitle: TextView
    private lateinit var summarySub: TextView
    private val buildingPills = mutableListOf<Pair<AppCompatTextView, Int>>()
    private val slotPills = mutableListOf<Pair<AppCompatTextView, Int>>()

    override fun pageTitle() = "空闲教室"

    override fun pageSubtitle() = "教务处排课快照 · 每 5 分钟刷新"

    override fun buildContent(container: LinearLayout) {
        container.addView(buildSummary(), LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("教学楼", top = 20f))
        container.addView(buildBuildingRow(), LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("节次", top = 16f))
        container.addView(buildSlotRow(), LinearLayout.LayoutParams(MP, WC))

        container.addView(sectionLabel("教室", top = 20f))
        listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(listBox, LinearLayout.LayoutParams(MP, WC))

        refresh()
    }

    private fun buildSummary(): View {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(sdpI(20f), sdpI(18f), sdpI(20f), sdpI(18f))
            background = Ui.rounded(this@EmptyRoomActivity, 0xFF15171C.toInt(), 20f)
        }
        summaryTitle = TextView(this).apply {
            text = "—"
            textSize = 30f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(0xFFFFFFFF.toInt())
            includeFontPadding = false
        }
        card.addView(TextView(this).apply {
            text = "NOW FREE"
            mono(10f, 0x99FFFFFF.toInt())
            letterSpacing = 0.14f
        })
        card.addView(summaryTitle)
        summarySub = TextView(this).apply {
            text = ""
            mono(11f, 0x99FFFFFF.toInt())
            setPadding(0, sdpI(8f), 0, 0)
        }
        card.addView(summarySub)
        return card
    }

    private fun buildBuildingRow(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buildings.forEachIndexed { index, (label, _) ->
            val pill = pill(label) { building = index; refresh() }
            row.addView(pill, LinearLayout.LayoutParams(0, WC, 1f).apply {
                if (index > 0) leftMargin = sdpI(8f)
            })
            buildingPills.add(pill to index)
        }
        return row
    }

    private fun buildSlotRow(): View {
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        slots.forEachIndexed { index, label ->
            val pill = pill(label) { slot = index; refresh() }
            row.addView(pill, LinearLayout.LayoutParams(0, WC, 1f).apply {
                if (index > 0) leftMargin = sdpI(8f)
            })
            slotPills.add(pill to index)
        }
        return row
    }

    private fun pill(label: String, onClick: () -> Unit): AppCompatTextView =
        AppCompatTextView(this).apply {
            text = label
            textSize = 13f
            gravity = Gravity.CENTER
            setPadding(0, sdpI(9f), 0, sdpI(9f))
            isClickable = true
            setOnClickListener { onClick() }
            pressFeedback(0.96f)
        }

    // ------------------------------------------------------------ 数据

    private fun rooms(): List<Room> {
        val prefix = listOf("101", "102", "103", "104", "201", "202", "203", "301", "302", "401", "402", "503")[building]
        val list = ArrayList<Room>()
        for (i in 0 until 12) {
            val no = (prefix.toInt() + i).toString()
            val seed = (no.toInt() * 31 + slot * 17 + building * 7) % 10
            val free = seed < 6
            val capacity = listOf(40, 60, 80, 120)[(no.toInt() + i) % 4]
            list.add(Room("${buildings[building].second}-$no", capacity, free))
        }
        return list.sortedWith(compareBy({ if (it.free) 0 else 1 }, { it.name }))
    }

    private fun refresh() {
        buildingPills.forEach { (pill, index) ->
            val on = index == building
            pill.setTextColor(if (on) Pal.onInk(this) else Pal.ink2(this))
            pill.typeface = Typeface.create("sans-serif", if (on) Typeface.BOLD else Typeface.NORMAL)
            pill.background = if (on) Ui.rounded(this, Pal.ink(this), 11f) else {
                Ui.rounded(this, androidx.core.content.ContextCompat.getColor(this, R.color.seg_track), 11f)
            }
        }
        slotPills.forEach { (pill, index) ->
            val on = index == slot
            pill.setTextColor(if (on) Pal.ink(this) else Pal.ink3(this))
            pill.background = if (on) {
                Ui.rounded(this, android.graphics.Color.TRANSPARENT, 11f, 1.4f, Pal.ink(this), withStroke = true)
            } else {
                Ui.rounded(this, android.graphics.Color.TRANSPARENT, 11f, 1.2f, Pal.line(this), withStroke = true)
            }
        }

        val data = rooms()
        val freeCount = data.count { it.free }
        summaryTitle.text = "$freeCount 间空闲"
        summarySub.text = "${buildings[building].first} · ${slots[slot]} · 共 ${data.size} 间"

        listBox.removeAllViews()
        val box = card().apply { setPadding(sdpI(16f), sdpI(4f), sdpI(16f), sdpI(4f)) }
        data.forEachIndexed { index, room ->
            if (index > 0) box.addView(hairline())
            box.addView(roomRow(room), LinearLayout.LayoutParams(MP, WC))
        }
        listBox.addView(box, LinearLayout.LayoutParams(MP, WC))
    }

    private fun roomRow(room: Room): View {
        val statusColor = if (room.free) 0xFF2F7D4F.toInt() else Pal.ink4(this)
        val statusBg = if (room.free) 0xFFDCECDF.toInt() else Ui.color(this, R.color.card_2)

        return LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, sdpI(12f), 0, sdpI(12f))

            addView(LinearLayout(this@EmptyRoomActivity).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(this@EmptyRoomActivity).apply {
                    text = room.name
                    mono(14f, Pal.ink(this@EmptyRoomActivity), bold = true)
                })
                addView(TextView(this@EmptyRoomActivity).apply {
                    text = "可容纳 ${room.capacity} 人"
                    mono(10.5f, Pal.ink3(this@EmptyRoomActivity))
                    setPadding(0, sdpI(4f), 0, 0)
                })
            }, LinearLayout.LayoutParams(0, WC, 1f))

            addView(TextView(this@EmptyRoomActivity).apply {
                text = if (room.free) "空闲" else "上课中"
                textSize = 11f
                gravity = Gravity.CENTER
                setTextColor(statusColor)
                background = Ui.rounded(this@EmptyRoomActivity, statusBg, 999f)
                setPadding(sdpI(10f), sdpI(4f), sdpI(10f), sdpI(4f))
            })

            if (room.free) {
                addView(View(this@EmptyRoomActivity), LinearLayout.LayoutParams(sdpI(6f), 1))
            }
        }
    }
}

private const val MP = -1
private const val WC = -2
