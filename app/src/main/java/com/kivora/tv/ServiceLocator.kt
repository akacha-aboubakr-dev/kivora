package com.kivora.tv

import android.app.Application
import com.kivora.tv.data.db.AppDatabase
import com.kivora.tv.data.repo.EpgImporter
import com.kivora.tv.data.repo.Importer
import com.kivora.tv.data.repo.Repo
import com.kivora.tv.util.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Hand-rolled DI: no reflection, no codegen, fastest possible cold start. */
object ServiceLocator {
    lateinit var app: Application; private set
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val prefs by lazy { Prefs(app) }
    val db by lazy { AppDatabase.create(app) }
    val repo by lazy { Repo(app, db, prefs, Importer(app, db, prefs), EpgImporter(app, db, prefs), appScope) }
    fun init(a: Application) { app = a }
}
