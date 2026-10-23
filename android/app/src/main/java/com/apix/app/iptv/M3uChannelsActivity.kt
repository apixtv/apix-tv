package com.apix.app.iptv

import android.graphics.Color
import android.os.Bundle
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity

/**
 * TV remote-friendly M3U channel browser:
 * Categories / Groups on the left, channels on the right.
 */
class M3uChannelsActivity : AppCompatActivity() {

    private val categories = mutableListOf<String>()
    private val displayChannels = mutableListOf<M3uItem>()
    private lateinit var catAdapter: ArrayAdapter<String>
    private lateinit var channelAdapter: ArrayAdapter<M3uItem>
    private lateinit var status: TextView

    private var selectedCategory: String = "الكل"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val items = M3uPlaylistEngine.items
        if (items.isEmpty()) {
            Toast.makeText(this, "قائمة القنوات فارغة", Toast.LENGTH_SHORT).show()
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#050505"))
            setPadding(24, 24, 24, 24)
        }

        val search = EditText(this).apply {
            hint = "ابحث في قنوات القائمة..."
            setTextColor(Color.WHITE)
            setHintTextColor(Color.parseColor("#7C6B50"))
            isSingleLine = true
        }
        root.addView(search, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        status = TextView(this).apply {
            setTextColor(Color.parseColor("#FFD700"))
            gravity = Gravity.CENTER
            text = "${M3uPlaylistEngine.playlistTitle} (${items.size} قناة)"
        }
        root.addView(status)

        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        root.addView(row, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))

        val catList = ListView(this).apply {
            setBackgroundColor(Color.parseColor("#15100B"))
        }
        val streamList = ListView(this)
        row.addView(catList, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        row.addView(streamList, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 2f))

        setContentView(root)

        // Setup categories
        categories.add("الكل")
        val groups = items.map { it.group }.distinct().sorted()
        categories.addAll(groups)

        catAdapter = object : ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, categories) {
            override fun getView(pos: Int, cv: View?, parent: ViewGroup): View {
                val v = super.getView(pos, cv, parent)
                val t = v.findViewById<TextView>(android.R.id.text1)
                t.setTextColor(if (categories[pos] == selectedCategory) Color.parseColor("#FFD700") else Color.WHITE)
                t.textSize = 15f
                return v
            }
        }
        catList.adapter = catAdapter

        channelAdapter = object : ArrayAdapter<M3uItem>(this, android.R.layout.simple_list_item_1, displayChannels) {
            override fun getView(pos: Int, cv: View?, parent: ViewGroup): View {
                val v = super.getView(pos, cv, parent)
                val t = v.findViewById<TextView>(android.R.id.text1)
                t.setTextColor(Color.WHITE)
                t.textSize = 16f
                t.text = displayChannels[pos].name
                return v
            }
        }
        streamList.adapter = channelAdapter

        filterChannels(selectedCategory, "")

        catList.setOnItemClickListener { _, _, pos, _ ->
            selectedCategory = categories[pos]
            catAdapter.notifyDataSetChanged()
            filterChannels(selectedCategory, search.text.toString())
        }

        streamList.setOnItemClickListener { _, _, pos, _ ->
            val item = displayChannels[pos]
            M3uPlaylistEngine.playItem(this, item)
        }

        search.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(e: Editable?) {
                filterChannels(selectedCategory, e?.toString() ?: "")
            }
        })
    }

    private fun filterChannels(category: String, query: String) {
        val q = query.trim().lowercase()
        val all = M3uPlaylistEngine.items

        displayChannels.clear()
        val filtered = all.filter { item ->
            val matchesCat = (category == "الكل" || item.group == category)
            val matchesQuery = q.isEmpty() || item.name.lowercase().contains(q) || item.group.lowercase().contains(q)
            matchesCat && matchesQuery
        }
        displayChannels.addAll(filtered)
        channelAdapter.notifyDataSetChanged()
        status.text = "$category — ${displayChannels.size} قناة"
    }
}
