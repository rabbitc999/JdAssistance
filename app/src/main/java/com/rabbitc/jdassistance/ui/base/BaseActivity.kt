package com.rabbitc.jdassistance.ui.base

import android.os.Bundle
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updatePadding
import com.rabbitc.jdassistance.R
import com.rabbitc.jdassistance.app.ThemeStyle

/**
 * 所有页面的基类：
 * 1) 在 super.onCreate 之前套上当前配色 overlay（布局里只引用 ?attr/mc*）；
 * 2) 统一处理系统栏 insets：顶栏背景延伸到状态栏后面，底部内容让出手势导航条。
 *
 * 注意：targetSdk 35 强制 edge-to-edge，不处理 insets 的话标题会被状态栏压住。
 */
open class BaseActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeStyle.applyTo(this)
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
    }

    override fun setContentView(view: View?) {
        super.setContentView(view)
        view ?: return
        applyBarInsets(view)
    }

    private fun applyBarInsets(root: View) {
        val head = root.findViewById<View>(R.id.headBar)
        val headTop = head?.paddingTop ?: 0
        val rootBottom = root.paddingBottom
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            head?.updatePadding(top = headTop + bars.top)
            v.updatePadding(bottom = rootBottom + bars.bottom)
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }
}
