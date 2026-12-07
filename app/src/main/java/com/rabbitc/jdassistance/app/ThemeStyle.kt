package com.rabbitc.jdassistance.app

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.util.TypedValue
import androidx.annotation.AttrRes
import androidx.annotation.ColorInt
import androidx.annotation.ColorRes
import androidx.annotation.StyleRes
import androidx.core.content.ContextCompat
import com.rabbitc.jdassistance.R

/**
 * 配色方案标识。名字沿用参考项目的「按气质选配色」口径，
 * 但求职陪跑只借用视觉令牌，不引入陪伴 / 恋爱设定。
 */
enum class PaletteId(
    val id: String,
    val label: String,
    @StyleRes val overlay: Int,
    @ColorRes val swatch: Int,
) {
    SKY("sky", "天青", R.style.ThemeOverlay_Job_Sky, R.color.pal_sky_accent),
    MINT("mint", "薄荷", R.style.ThemeOverlay_Job_Mint, R.color.pal_mint_accent),
    AMBER("amber", "暖阳", R.style.ThemeOverlay_Job_Amber, R.color.pal_amber_accent),
    TARO("taro", "香芋", R.style.ThemeOverlay_Job_Taro, R.color.pal_taro_accent),
    SAKURA("sakura", "樱粉", R.style.ThemeOverlay_Job_Sakura, R.color.pal_sakura_accent);

    companion object {
        fun from(value: String?): PaletteId = values().firstOrNull { it.id == value } ?: SKY
    }
}

/**
 * 轻量配色偏好。用 SharedPreferences 而不是 Room：
 * 这是纯 UI 设置，不值得为它做数据库迁移。
 *
 * 实现方式是主题覆盖：布局里全部引用 ?attr/mc* 语义属性（见 values/attrs.xml），
 * 每个配色只写在 theme_palettes.xml 的一个 ThemeOverlay 里。
 * 切配色 = 换一个 overlay 再重建界面，不需要任何布局代码分支。
 */
object ThemeStyle {
    private const val PREFS = "job_companion_ui"
    private const val KEY_PALETTE = "palette"

    private var cached: PaletteId? = null

    fun current(context: Context): PaletteId {
        cached?.let { return it }
        val saved = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_PALETTE, PaletteId.SKY.id)
        return PaletteId.from(saved).also { cached = it }
    }

    fun set(context: Context, id: PaletteId) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PALETTE, id.id)
            .apply()
        cached = id
    }

    /**
     * 必须在 super.onCreate() 之前调用：布局一旦 inflate，?attr/ 就解析完了，
     * 事后再套 overlay 界面不会变。
     */
    fun applyTo(activity: Activity) {
        activity.theme.applyStyle(current(activity).overlay, true)
        runCatching {
            @Suppress("DEPRECATION")
            activity.window.statusBarColor = color(activity, R.attr.mcHead)
        }
    }

    /** 解析当前主题里的语义色，给代码里需要动态取色的地方用。 */
    @ColorInt
    fun color(context: Context, @AttrRes attr: Int): Int {
        val value = TypedValue()
        if (!context.theme.resolveAttribute(attr, value, true)) return 0
        return if (value.resourceId != 0) {
            ContextCompat.getColor(context, value.resourceId)
        } else {
            value.data
        }
    }

    /** 切换配色后清栈重进首页，保证每个页面都用同一套 overlay。 */
    fun restartHome(context: Context, homeActivity: Class<*>) {
        val intent = Intent(context, homeActivity).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
        }
        context.startActivity(intent)
    }
}
