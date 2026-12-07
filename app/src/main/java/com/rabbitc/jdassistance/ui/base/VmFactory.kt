package com.rabbitc.jdassistance.ui.base

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

/** 用 lambda 构造 ViewModel 的通用工厂，避免为每个带参 ViewModel 写样板类。 */
inline fun <reified VM : ViewModel> vmFactory(crossinline create: () -> VM): ViewModelProvider.Factory =
    object : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = create() as T
    }
