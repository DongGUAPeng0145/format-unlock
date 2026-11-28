package com.formatunlock.app

import android.app.Application

/**
 * 应用入口：只做一件事 —— 装好崩溃自留证据。
 *
 * 这个界面里所有自绘都已经被移除，如果仍有问题，多半是运行期异常，
 * 用户把 crash-last.txt 截个图就能定位。
 */
class App : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashGuard.install(this)
    }
}
