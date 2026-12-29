package cn.wangstares.starveil

import android.app.Application
import cn.wangstares.starveil.core.ProjectStore

class StarVeilApplication : Application() {
    lateinit var store: ProjectStore
        private set

    override fun onCreate() {
        super.onCreate()
        store = ProjectStore(this)
    }
}
