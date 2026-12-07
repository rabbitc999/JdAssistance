package com.rabbitc.jdassistance.app

import android.app.Application
import com.rabbitc.jdassistance.data.repo.AppRepository
import com.rabbitc.jdassistance.data.repo.TemplateStore

class JdApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppRepository.get(this)
        // 用户改过的解析规则 / 提示词在进程启动时生效；没有配置文件时走内置默认
        TemplateStore.load(this)
    }
}
