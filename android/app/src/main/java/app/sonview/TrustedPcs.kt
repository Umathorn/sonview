package app.sonview

import android.content.Context

/** Computers the user chose to "Always allow". They connect without asking. */
object TrustedPcs {
    private const val KEY = "trustedPcs"
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("sonview", Context.MODE_PRIVATE)

    fun contains(ctx: Context, id: String): Boolean =
        id.isNotEmpty() && prefs(ctx).getStringSet(KEY, emptySet())!!.contains(id)

    fun add(ctx: Context, id: String) {
        if (id.isEmpty()) return
        val set = prefs(ctx).getStringSet(KEY, emptySet())!!.toMutableSet().apply { add(id) }
        prefs(ctx).edit().putStringSet(KEY, set).apply()
    }

    fun clear(ctx: Context) = prefs(ctx).edit().remove(KEY).apply()
}
