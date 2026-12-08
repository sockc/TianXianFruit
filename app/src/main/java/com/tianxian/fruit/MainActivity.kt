package com.tianxian.fruit

import android.graphics.Color
import android.os.Bundle
import androidx.fragment.app.FragmentActivity
import androidx.activity.compose.setContent
import androidx.core.view.WindowCompat
import com.tianxian.fruit.data.AppDatabase
import com.tianxian.fruit.sync.CloudSyncManager
import com.tianxian.fruit.sync.SharedImportRecoveryRuntime
import com.tianxian.fruit.sync.LedgerBook
import com.tianxian.fruit.sync.LedgerManager
import com.tianxian.fruit.sync.V69ReadOnlyPolicy
import com.tianxian.fruit.ui.V69ReadOnlyScreen
import com.tianxian.fruit.ui.SyncUiRefreshBus
import com.tianxian.fruit.ui.TianXianApp
import com.tianxian.fruit.weather.WeatherNotificationScheduler

class MainActivity : FragmentActivity() {
    private lateinit var db: AppDatabase
    private lateinit var ledgerManager:
        LedgerManager
    private lateinit var cloudSyncManager:
        CloudSyncManager
    private lateinit var currentBook:
        LedgerBook
    private val syncListener: (String, Set<String>?) -> Unit = { bookId, tables ->
        runOnUiThread {
            if (!isDestroyed && ::currentBook.isInitialized && bookId == currentBook.id)
                SyncUiRefreshBus.publish(bookId, tables)
        }
    }

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {
        super.onCreate(savedInstanceState)

        WindowCompat
            .setDecorFitsSystemWindows(
                window,
                true
            )
        window.statusBarColor =
            Color.WHITE
        WindowCompat
            .getInsetsController(
                window,
                window.decorView
            )
            .isAppearanceLightStatusBars =
            true

        val runtime = SharedImportRecoveryRuntime.get(applicationContext)
        ledgerManager = runtime.ledgerManager

        currentBook =
            ledgerManager.currentBook()

        cloudSyncManager = runtime.cloud

        cloudSyncManager.setAutoSyncListener(syncListener)

        if (V69ReadOnlyPolicy.isDedicated(currentBook.name)) {
            // Do not open the legacy local ledger or start background pushes.
            setContent {
                V69ReadOnlyScreen(
                    book = currentBook,
                    books = ledgerManager.books(),
                    cloud = cloudSyncManager,
                    onSwitch = { id ->
                        if (id != currentBook.id && ledgerManager.setCurrentBook(id)) recreate()
                    }
                )
            }
            return
        }

        db =
            AppDatabase(
                context =
                    applicationContext,
                dbFileName =
                    currentBook.databaseName,
                ledgerId =
                    currentBook.id,
                ledgerName =
                    currentBook.name,
                deviceId =
                    ledgerManager.deviceId,
                deviceName =
                    ledgerManager.deviceName
            )

        WeatherNotificationScheduler
            .refresh(
                applicationContext
            )

        setContent {
            TianXianApp(
                db = db,
                ledgerManager =
                    ledgerManager,
                cloudSyncManager =
                    cloudSyncManager,
                currentBook =
                    currentBook,
                onSwitchBook = {
                    bookId ->
                    if (
                        bookId !=
                        currentBook.id &&
                        ledgerManager
                            .setCurrentBook(
                                bookId
                            )
                    ) {
                        recreate()
                    }
                }
            )
        }
    }

    override fun onResume() {
        super.onResume()

        if (::currentBook.isInitialized && V69ReadOnlyPolicy.isDedicated(currentBook.name)) return

        if (
            ::cloudSyncManager.isInitialized &&
            ::currentBook.isInitialized
        ) {
            Thread {
                val downloaded = runCatching {
                    cloudSyncManager.refreshAuthorizedBooks()
                }.getOrDefault(0)

                val liveBook = ledgerManager.getBook(currentBook.id)
                if (liveBook?.permission == "REVOKED") {
                    val fallback = ledgerManager.books()
                        .firstOrNull { it.permission != "REVOKED" }
                    if (fallback != null) {
                        ledgerManager.setCurrentBook(fallback.id)
                    }
                    runOnUiThread { recreate() }
                } else if (liveBook != null && V69ReadOnlyPolicy.isDedicated(liveBook.name)) {
                    // A cloud rename into the dedicated test scope must not
                    // leave the normal business editor visible.
                    runOnUiThread { recreate() }
                } else if (downloaded > 0 || liveBook != currentBook) {
                    runOnUiThread {
                        if (!isDestroyed) SyncUiRefreshBus.publish(currentBook.id)
                    }
                }
            }.start()

            cloudSyncManager
                .scheduleAutoSync(
                    currentBook
                )
        }
    }

    override fun onDestroy() {
        if (
            ::cloudSyncManager.isInitialized
        ) {
            cloudSyncManager.clearAutoSyncListener(syncListener)
            // Process-owned sync runtime is also used by WorkManager.
            // Do not cancel admitted background tasks on Activity destruction.
        }

        if (::db.isInitialized) {
            db.close()
        }

        super.onDestroy()
    }
}
