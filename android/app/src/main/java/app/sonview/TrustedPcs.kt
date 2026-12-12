package app.sonview

import android.content.Context

/**
 * PCs the user chose to remember. They connect without being asked.
 * A PC is identified by the random id its browser keeps; the name is only for display.
 */
object TrustedPcs {
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("trusted_pcs", Context.MODE_PRIVATE)

    /** pcId -> name, sorted by name. */
    fun all(ctx: Context): List<Pair<String, String>> =
        prefs(ctx).all.mapNotNull { (id, name) -> (name as? String)?.let { id to it } }.sortedBy { it.second }

    fun contains(ctx: Context, pcId: String) = pcId.isNotEmpty() && prefs(ctx).contains(pcId)
    fun add(ctx: Context, pcId: String, name: String) = prefs(ctx).edit().putString(pcId, name).apply()
    fun remove(ctx: Context, pcId: String) = prefs(ctx).edit().remove(pcId).apply()
    fun clear(ctx: Context) = prefs(ctx).edit().clear().apply()
}
