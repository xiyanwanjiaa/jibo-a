package com.haodaer.cinema.a

import android.content.Context

/** GpuBoost 适配层：ROOT 调度开关与原值账本落 jibo_a prefs。 */
object Prefs {
    private fun p(c: Context) = c.getSharedPreferences("jibo_a", 0)
    fun gpuBoost(c: Context): Boolean = p(c).getBoolean("root_sched_on", false)
    fun gpuMax(c: Context): Boolean = false
    fun gpuTopSaved(c: Context): String? = p(c).getString("gpu_top_saved", null)
    fun setGpuTopSaved(c: Context, v: String?) { p(c).edit().apply { if (v == null) remove("gpu_top_saved") else putString("gpu_top_saved", v) }.apply() }
    fun gpuBoostSaved(c: Context): String? = p(c).getString("gpu_boost_saved", null)
    fun setGpuBoostSaved(c: Context, v: String?) { p(c).edit().apply { if (v == null) remove("gpu_boost_saved") else putString("gpu_boost_saved", v) }.apply() }
    fun gpuMaxSaved(c: Context): String? = p(c).getString("gpu_max_saved", null)
    fun setGpuMaxSaved(c: Context, v: String?) { p(c).edit().apply { if (v == null) remove("gpu_max_saved") else putString("gpu_max_saved", v) }.apply() }
    fun gpuSmartSaved(c: Context): String? = p(c).getString("gpu_smart_saved", null)
    fun setGpuSmartSaved(c: Context, v: String?) { p(c).edit().apply { if (v == null) remove("gpu_smart_saved") else putString("gpu_smart_saved", v) }.apply() }
    fun gpuSmartQcSaved(c: Context): String? = p(c).getString("gpu_smart_qc_saved", null)
    fun setGpuSmartQcSaved(c: Context, v: String?) { p(c).edit().apply { if (v == null) remove("gpu_smart_qc_saved") else putString("gpu_smart_qc_saved", v) }.apply() }
    fun gpuMaxQcSaved(c: Context): String? = p(c).getString("gpu_max_qc_saved", null)
    fun setGpuMaxQcSaved(c: Context, v: String?) { p(c).edit().apply { if (v == null) remove("gpu_max_qc_saved") else putString("gpu_max_qc_saved", v) }.apply() }
}
