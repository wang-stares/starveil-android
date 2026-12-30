package cn.wangstares.starveil

import android.app.Application
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.updater.UpdateManager

class StarVeilApplication : Application() {
    lateinit var store: ProjectStore
        private set
    lateinit var updates: UpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        store = ProjectStore(this)
        updates = UpdateManager(this)
    }
}
