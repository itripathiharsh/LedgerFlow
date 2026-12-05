package com.ledgerflow.app.ui

import android.content.Context
import com.ledgerflow.app.domain.HomeLayout

/** Keeps the user's Home arrangement on this phone (it is a view preference, so it is not synced). */
class HomeLayoutStore(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("ledgerflow_home_layout", Context.MODE_PRIVATE)

    fun load(): HomeLayout = HomeLayout.decode(prefs.getString(KEY, null))

    fun save(layout: HomeLayout) {
        prefs.edit().putString(KEY, layout.encode()).apply()
    }

    private companion object {
        const val KEY = "layout"
    }
}
