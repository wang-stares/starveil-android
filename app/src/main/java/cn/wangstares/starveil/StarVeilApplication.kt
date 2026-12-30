package cn.wangstares.starveil

import android.app.Application
import cn.wangstares.starveil.core.LibraryStore
import cn.wangstares.starveil.core.ProjectStore
import cn.wangstares.starveil.updater.UpdateManager

class StarVeilApplication : Application() {
    lateinit var store: ProjectStore
        private set
    lateinit var library: LibraryStore
        private set
    lateinit var updates: UpdateManager
        private set

    override fun onCreate() {
        super.onCreate()
        store = ProjectStore(this)
        library = LibraryStore(this)
        updates = UpdateManager(this)
    }
}
