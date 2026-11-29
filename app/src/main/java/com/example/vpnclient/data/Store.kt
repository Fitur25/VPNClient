package com.example.vpnclient.data

import android.content.Context
import org.json.JSONArray

class Store(ctx: Context) {
    private val sp = ctx.getSharedPreferences("ftr", Context.MODE_PRIVATE)

    fun saveRaws(list: List<String>) {
        sp.edit().putString("raws", JSONArray(list).toString()).apply()
    }

    fun loadRaws(): List<String> {
        val s = sp.getString("raws", null) ?: return emptyList()
        val a = JSONArray(s)
        return List(a.length()) { a.getString(it) }
    }

    var selected: Int
        get() = sp.getInt("sel", 0)
        set(v) { sp.edit().putInt("sel", v).apply() }

    var subUrl: String
        get() = sp.getString("sub", "") ?: ""
        set(v) { sp.edit().putString("sub", v).apply() }
}
