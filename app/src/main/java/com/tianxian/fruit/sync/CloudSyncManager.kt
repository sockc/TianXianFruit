package com.tianxian.fruit.sync

import android.content.Context
import com.tianxian.fruit.BuildConfig
import com.tianxian.fruit.data.AppDatabase
import com.tianxian.fruit.data.MasterRecordIdentity
import com.tianxian.fruit.data.SyncChangeRecord
import com.tianxian.fruit.data.SyncConflictRecord
import com.tianxian.fruit.data.StoreDailyRecoveryPolicy
import com.tianxian.fruit.data.SyncDeletePolicy
import com.tianxian.fruit.data.SyncTablePolicy
import com.tianxian.fruit.data.V64FinanceCorrection
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

data class CloudSession(
    val baseUrl: String,
    val username: String,
    val displayName: String,
    val systemRole: String,
    val token: String
)

data class CloudBookInfo(
    val id: String,
    val name: String,
    val role: String,
    val ownerUserId: String,
    val ownerUsername: String,
    val deleted: Boolean,
    val purged: Boolean = false,
    val createdAt: String = "",
    val updatedAt: String = "",
    val deletedAt: String = "",
    val recordCount: Int = 0,
    val memberCount: Int = 0,
    val permissionTemplate: String = "LEGACY",
    val permissions: Set<String> = emptySet()
)

data class CloudAdminUserInfo(
    val id: String,
    val username: String,
    val displayName: String,
    val systemRole: String,
    val active: Boolean,
    val ownedBookCount: Int,
    val memberBookCount: Int,
    val deviceCount: Int,
    val createdAt: String
)

data class CloudAdminDeviceInfo(
    val deviceId: String,
    val username: String,
    val displayName: String,
    val name: String,
    val platform: String,
    val appVersion: String,
    val revoked: Boolean,
    val createdAt: String,
    val lastSeenAt: String
)

data class CloudAdminBookAccessInfo(
    val bookId: String,
    val bookName: String,
    val ownerUserId: String,
    val ownerUsername: String,
    val ownerDisplayName: String,
    val accessMode: String
)

data class CloudSystemAuditInfo(
    val id: Long,
    val actorUsername: String,
    val action: String,
    val targetType: String,
    val targetId: String,
    val createdAt: String
)

data class CloudMemberInfo(
    val userId: String,
    val username: String,
    val displayName: String,
    val role: String,
    val systemRole: String = "USER",
    val permissionTemplate: String = "LEGACY",
    val permissions: Set<String> = emptySet(),
    val visibleUserIds: Set<String> = emptySet()
)

data class CloudAuditInfo(
    val id: Long,
    val username: String,
    val displayName: String,
    val deviceName: String,
    val action: String,
    val tableName: String,
    val syncId: String,
    val beforePayload: JSONObject?,
    val afterPayload: JSONObject?,
    val createdAt: String
)

data class CloudSyncResult(
    val uploaded: Int,
    val downloaded: Int,
    val conflicts: Int,
    val serverCursor: Long,
    val message: String,
    // null = conservative full refresh; empty = status only.
    val changedTables: Set<String>? = null
)

class CloudApiException(
    val statusCode: Int,
    message: String
) : Exception(message)

class CloudSyncManager(
    context: Context,
    private val ledgerManager: LedgerManager
) {
    private val appContext =
        context.applicationContext

    private val prefs =
        appContext.getSharedPreferences(
            PREFS_NAME,
            Context.MODE_PRIVATE
        )

    // Separate durable journal: ordinary logout/cache cleanup never erases an
    // unknown financial operation. No credentials are persisted in it.
    private val v69DailyPrefs = appContext.getSharedPreferences("v69_daily_operations_rc12", Context.MODE_PRIVATE)

    private val atomicPurchaseJournal = AtomicPurchaseV92Journal(appContext)

    private val autoExecutor =
        Executors.newSingleThreadExecutor()
    private val refreshTokenStore = SecureRefreshTokenStore(appContext)
    private val renewalLock = Any()
    // Only tokens actually replaced by this same manager are eligible for
    // the new token; explicit logout/account switching clears these aliases.
    private val replacedAccessTokens = linkedSetOf<String>()

    // WorkManager persists only a wakeup. Admission is held in memory and
    // invalidated by every newer ordinary sync. All map access uses this monitor.
    private data class SharedImportAdmission(
        val bookId: String, val cloudBookId: String, val session: CloudSession,
        val cursor: Long, val scope: String
    )
    private val sharedImportAdmissions = mutableMapOf<String, SharedImportAdmission>()
    private val sharedImportScheduled = mutableSetOf<String>()
    private val sharedImportReadbackLimiter = SharedImportReadbackLimiter()
    // In-memory negative capability cache; no independent job or recurring request.
    private val referenceDispatchCooldown = linkedMapOf<String, Long>()
    private val referenceAutoNotesV109=java.util.concurrent.ConcurrentHashMap<String,String>()
    // Separate durable edit-protection metadata; no amount or settlement data.
    private val referenceEditorPrefs = appContext.getSharedPreferences("business_reference_edit_fence_v108", Context.MODE_PRIVATE)
    // Readback-only journal. Never contains credentials, a replayable request or a writable ledger payload.
    private val adjacentReadbackPrefs = appContext.getSharedPreferences("business_adjacent_readback_v110", Context.MODE_PRIVATE)
    private fun importRecoveryScope(current: CloudSession, bookId: String) =
        SharedImportRecoveryPolicy.scope(current.baseUrl, current.username,
            prefs.getString("shared_import_login_epoch_v212", null) ?: "legacy", bookId)
    @Synchronized
    private fun clearSharedImportAdmissions() {
        sharedImportAdmissions.clear()
        sharedImportScheduled.clear()
        sharedImportReadbackLimiter.clear()
        referenceDispatchCooldown.clear()
        referenceAutoNotesV109.clear()
    }

    private val autoRunning =
        AtomicBoolean(false)

    private val autoQueueLock = Any()
    private val autoQueue = AutoSyncBookQueue<LedgerBook>()

    @Volatile
    private var closed = false

    @Volatile
    private var autoSyncListener:
        ((String, Set<String>?) -> Unit)? =
        null

    private val listenerLock = Any()
    fun setAutoSyncListener(
        listener:
            ((String, Set<String>?) -> Unit)?
    ) {
        synchronized(listenerLock) { autoSyncListener = listener }
    }

    fun clearAutoSyncListener(listener: (String, Set<String>?) -> Unit) {
        synchronized(listenerLock) {
            if (autoSyncListener === listener) autoSyncListener = null
        }
    }

    fun isSyncRunning(): Boolean =
        autoRunning.get()

    fun getTableSyncError(
        bookId: String,
        tableName: String
    ): String =
        prefs.getString(
            tableErrorKey(bookId, tableName),
            ""
        ).orEmpty()

    private fun setTableSyncError(
        bookId: String,
        tableName: String,
        message: String
    ) {
        prefs.edit()
            .putString(
                tableErrorKey(bookId, tableName),
                message
            )
            .apply()
    }

    private fun clearTableSyncError(
        bookId: String,
        tableName: String
    ) {
        prefs.edit()
            .remove(
                tableErrorKey(bookId, tableName)
            )
            .apply()
    }

    private fun tableErrorKey(
        bookId: String,
        tableName: String
    ): String =
        "table_sync_error_${bookId}_${tableName}"

    private fun isUnsupportedBusinessTableError(
        error: Throwable
    ): Boolean {
        val message =
            error.message.orEmpty()

        return message.contains(
            "不允许同步未知业务表"
        ) ||
            (
                message.contains(
                    "unknown",
                    ignoreCase = true
                ) &&
                message.contains(
                    "table",
                    ignoreCase = true
                )
            )
    }

    fun defaultBaseUrl(): String =
        prefs.getString(
            KEY_BASE_URL,
            DEFAULT_BASE_URL
        )
            ?.trim()
            ?.trimEnd('/')
            .orEmpty()
            .ifBlank {
                DEFAULT_BASE_URL
            }

    fun session(): CloudSession? {
        val token =
            prefs.getString(
                KEY_TOKEN,
                null
            )
                ?: return null

        val username =
            prefs.getString(
                KEY_USERNAME,
                ""
            ).orEmpty()

        val displayName =
            prefs.getString(
                KEY_DISPLAY_NAME,
                username
            ).orEmpty()

        return CloudSession(
            baseUrl =
                defaultBaseUrl(),
            username = username,
            displayName = displayName,
            systemRole =
                prefs.getString(
                    KEY_SYSTEM_ROLE,
                    "USER"
                ).orEmpty(),
            token = token
        )
    }

    fun login(
        baseUrl: String,
        username: String,
        password: String
    ): CloudSession {
        sharedInventoryReadCache.invalidate()
        val cleanBase =
            normalizeBaseUrl(baseUrl)

        val loginJson =
            requestJson(
                baseUrl = cleanBase,
                method = "POST",
                path =
                    "/api/v1/auth/login",
                body =
                    JSONObject().apply {
                        put(
                            "username",
                            username.trim()
                        )
                        put(
                            "password",
                            password
                        )
                        put(
                            "device_id",
                            serverDeviceId(
                                username
                            )
                        )
                        put(
                            "device_name",
                            ledgerManager.deviceName
                        )
                        put(
                            "platform",
                            "android"
                        )
                        put(
                            "app_version",
                            APP_VERSION
                        )
                    },
                token = null
            ) as JSONObject

        val token =
            loginJson.getString(
                "access_token"
            )

        val me =
            requestJson(
                baseUrl = cleanBase,
                method = "GET",
                path =
                    "/api/v1/auth/me",
                body = null,
                token = token
            ) as JSONObject

        val result =
            CloudSession(
                baseUrl =
                    cleanBase,
                username =
                    me.getString(
                        "username"
                    ),
                displayName =
                    me.getString(
                        "display_name"
                    ),
                systemRole =
                    me.optString(
                        "system_role",
                        "USER"
                    ),
                token = token
            )

        // First register the account-scoped device ID.
        // If registration fails, do not overwrite the old local login.
        registerDevice(result)

        synchronized(this) {
            synchronized(autoQueueLock) { autoQueue.clear() }
            clearSharedImportAdmissions()
            // Never let a newly logged-in account inherit cached
            // OWNER/EDITOR permissions from the previously used account.
            // listCloudBooks() below restores only books this account can access.
            ledgerManager
                .revokeCloudBooksForAccountSwitch()

            synchronized(renewalLock) {
                replacedAccessTokens.clear()
                runCatching { refreshTokenStore.put(loginJson.optString("refresh_token")) }
                    .onFailure { refreshTokenStore.clear() }
            }
            prefs.edit()
                .putString(
                    KEY_BASE_URL,
                    cleanBase
                )
                .putString(
                    KEY_TOKEN,
                    result.token
                )
                .putString(
                    KEY_USERNAME,
                    result.username
                )
                .putString(
                    KEY_DISPLAY_NAME,
                    result.displayName
                )
                .putString(
                    KEY_SYSTEM_ROLE,
                    result.systemRole
                )
                .putString("shared_import_login_epoch_v212", java.util.UUID.randomUUID().toString())
                .apply()
        }

        // Refresh local permissions immediately. V1.4.7.58 also materializes
        // every cloud book the account is explicitly allowed to access, because
        // normal members no longer see a manual “cloud shared books” screen.
        runCatching {
            refreshAuthorizedBooks()
        }

        return result
    }

    fun verifyCurrentAccountPassword(password: String): Boolean {
        if (password.isBlank()) return false
        // The server may replace the previous device token on a successful
        // password check. Persist that NEW token rather than leaving sync
        // bound to the old, now invalid, token.
        reauthenticate(password)
        return true
    }

    /**
     * Re-login as the SAME account without revoking local book permissions
     * and without deleting queued edits. No password is persisted on disk.
     */
    fun reauthenticate(password: String): CloudSession {
        require(password.isNotBlank()) { "请输入当前云端账号密码" }
        val previous = requireSession()
        val response = requestJsonOnce(
            baseUrl = previous.baseUrl,
            method = "POST",
            path = "/api/v1/auth/login",
            body = JSONObject().apply {
                put("username", previous.username)
                put("password", password)
                put("device_id", serverDeviceId(previous.username))
                put("device_name", ledgerManager.deviceName)
                put("platform", "android")
                put("app_version", APP_VERSION)
            },
            token = null
        ) as JSONObject
        val token = response.optString("access_token")
            .takeIf { it.isNotBlank() }
            ?: throw CloudApiException(401, "服务器未返回有效登录令牌")
        val me = requestJsonOnce(
            baseUrl = previous.baseUrl,
            method = "GET",
            path = "/api/v1/auth/me",
            body = null,
            token = token
        ) as JSONObject
        if (!CloudAuthRecoveryPolicy.sameAccount(previous.username, me.optString("username"))) {
            throw CloudApiException(403, "重新验证得到的账号与当前账号不同，已拒绝切换以保护未上传记录")
        }
        val renewed = previous.copy(
            displayName = me.optString("display_name", previous.displayName),
            systemRole = me.optString("system_role", previous.systemRole),
            token = token
        )
        registerDevice(renewed)
        synchronized(renewalLock) {
            replacedAccessTokens.clear()
            // Existing in-flight requests from this same account can finish
            // using the newly verified token, not the superseded device token.
            replacedAccessTokens.add(previous.token)
            runCatching { refreshTokenStore.put(response.optString("refresh_token")) }
                .onFailure { refreshTokenStore.clear() }
            prefs.edit().putString(KEY_TOKEN, token)
                .putString(KEY_DISPLAY_NAME, renewed.displayName)
                .putString(KEY_SYSTEM_ROLE, renewed.systemRole)
                .apply()
        }
        return renewed
    }

    @Synchronized
    fun logout() {
        sharedInventoryReadCache.invalidate()
        synchronized(autoQueueLock) { autoQueue.clear() }
        clearSharedImportAdmissions()
        synchronized(renewalLock) {
            replacedAccessTokens.clear()
            refreshTokenStore.clear()
        }
        ledgerManager
            .revokeCloudBooksForAccountSwitch()

        prefs.edit()
            .remove(KEY_TOKEN)
            .remove(KEY_USERNAME)
            .remove(KEY_DISPLAY_NAME)
            .remove(KEY_SYSTEM_ROLE)
            .remove("shared_import_login_epoch_v212")
            .apply()
        // Received share caches are disposable. Never remove durable pending-write journals on logout.
        runCatching { java.io.File(appContext.noBackupFilesDir,"shared-business-v107-visibility").deleteRecursively() }
        runCatching { java.io.File(appContext.noBackupFilesDir,"shared-business-v2").deleteRecursively() }
    }

    fun verifyLogin(): CloudSession {
        val current =
            requireSession()

        val me =
            requestJson(
                baseUrl =
                    current.baseUrl,
                method = "GET",
                path =
                    "/api/v1/auth/me",
                body = null,
                token = current.token
            ) as JSONObject

        val refreshed =
            current.copy(
                token = session()?.token ?: current.token,
                username =
                    me.getString(
                        "username"
                    ),
                displayName =
                    me.getString(
                        "display_name"
                    ),
                systemRole =
                    me.optString(
                        "system_role",
                        "USER"
                    )
            )

        prefs.edit()
            .putString(
                KEY_USERNAME,
                refreshed.username
            )
            .putString(
                KEY_DISPLAY_NAME,
                refreshed.displayName
            )
            .putString(
                KEY_SYSTEM_ROLE,
                refreshed.systemRole
            )
            .apply()

        return refreshed
    }

    private fun parseStringSet(
        array: JSONArray?
    ): Set<String> =
        if (array == null) {
            emptySet()
        } else {
            buildSet {
                for (
                    index in 0 until
                        array.length()
                ) {
                    add(array.getString(index))
                }
            }
        }

    private fun parseCloudBook(
        item: JSONObject
    ): CloudBookInfo =
        CloudBookInfo(
            id = item.getString("id"),
            name = item.getString("name"),
            role = item.getString("role"),
            ownerUserId =
                item.getString("owner_user_id"),
            ownerUsername =
                item.optString("owner_username", ""),
            deleted =
                item.optBoolean("deleted", false),
            purged =
                item.optBoolean("purged", false),
            createdAt =
                item.optString("created_at", ""),
            updatedAt =
                item.optString("updated_at", ""),
            deletedAt =
                item.optString("deleted_at", ""),
            recordCount =
                item.optInt("record_count", 0),
            memberCount =
                item.optInt("member_count", 0),
            permissionTemplate =
                item.optString(
                    "permission_template",
                    "LEGACY"
                ),
            permissions =
                if (item.has("permissions")) {
                    parseStringSet(item.optJSONArray("permissions"))
                } else {
                    BookPermissions.fallbackForRole(item.getString("role"))
                }
        )

    fun listCloudBooks(): List<CloudBookInfo> {
        val current = requireSession()
        val array = requestJson(
            baseUrl = current.baseUrl,
            method = "GET",
            path = "/api/v1/books",
            body = null,
            token = current.token
        ) as JSONArray

        val result = buildList {
            for (i in 0 until array.length()) {
                add(parseCloudBook(array.getJSONObject(i)))
            }
        }.filterNot { it.deleted || it.purged }

        result.forEach { info ->
            if (ledgerManager.getBook(info.id) != null) {
                ledgerManager.updateCloudMetadata(
                    bookId = info.id,
                    name = info.name,
                    ownerUsername = info.ownerUsername,
                    permission = info.role,
                    permissionTemplate =
                        info.permissionTemplate,
                    permissions =
                        info.permissions
                )
            }
        }
        ledgerManager.reconcileCloudAccess(result.map { it.id }.toSet())
        return result
    }

    fun refreshAuthorizedBooks(): Int {
        val current = session() ?: return 0
        val cloudBooks = listCloudBooks()
        if (current.systemRole == "SUPERADMIN") return 0

        var downloaded = 0
        cloudBooks.forEach { info ->
            if (ledgerManager.getBook(info.id) == null) {
                downloadCloudBook(info)
                downloaded++
            }
        }
        return downloaded
    }

    fun listDeletedCloudBooks(): List<CloudBookInfo> {
        val current = requireSession()
        val array = requestJson(
            baseUrl = current.baseUrl,
            method = "GET",
            path = "/api/v1/books/trash",
            body = null,
            token = current.token
        ) as JSONArray
        return buildList {
            for (i in 0 until array.length()) {
                add(parseCloudBook(array.getJSONObject(i)))
            }
        }
    }

    private fun parseMember(
        item: JSONObject
    ): CloudMemberInfo =
        CloudMemberInfo(
            userId =
                item.getString("user_id"),
            username =
                item.getString("username"),
            displayName =
                item.getString("display_name"),
            role =
                item.getString("role"),
            systemRole =
                item.optString(
                    "system_role",
                    "USER"
                ),
            permissionTemplate =
                item.optString(
                    "permission_template",
                    "LEGACY"
                ),
            permissions =
                if (item.has("permissions")) {
                    parseStringSet(item.optJSONArray("permissions"))
                } else {
                    BookPermissions.fallbackForRole(item.getString("role"))
                },
            visibleUserIds =
                parseStringSet(
                    item.optJSONArray("visible_user_ids")
                )
        )

    fun listMembers(
        bookId: String
    ): List<CloudMemberInfo> {
        val current =
            requireSession()

        val encoded =
            URLEncoder.encode(
                bookId,
                "UTF-8"
            )

        val array =
            requestJson(
                baseUrl =
                    current.baseUrl,
                method = "GET",
                path =
                    "/api/v1/books/" +
                        "$encoded/members",
                body = null,
                token = current.token
            ) as JSONArray

        return buildList {
            for (
                index in 0 until
                    array.length()
            ) {
                add(
                    parseMember(
                        array.getJSONObject(index)
                    )
                )
            }
        }
    }

    fun listAudit(
        bookId: String,
        limit: Int = 100
    ): List<CloudAuditInfo> {
        val current =
            requireSession()

        val encoded =
            URLEncoder.encode(
                bookId,
                "UTF-8"
            )

        val array =
            requestJson(
                baseUrl =
                    current.baseUrl,
                method = "GET",
                path =
                    "/api/v1/books/" +
                        "$encoded/audit" +
                        "?limit=$limit",
                body = null,
                token = current.token
            ) as JSONArray

        return buildList {
            for (
                i in 0 until
                    array.length()
            ) {
                val item =
                    array.getJSONObject(i)

                add(
                    CloudAuditInfo(
                        id =
                            item.getLong(
                                "id"
                            ),
                        username =
                            item.optString(
                                "username",
                                ""
                            ),
                        displayName =
                            item.optString(
                                "display_name",
                                ""
                            ),
                        deviceName =
                            item.optString(
                                "device_name",
                                ""
                            ),
                        action =
                            item.optString(
                                "action",
                                ""
                            ),
                        tableName =
                            item.optString(
                                "table_name",
                                ""
                            ),
                        syncId =
                            item.optString(
                                "sync_id",
                                ""
                            ),
                        beforePayload =
                            item.optJSONObject(
                                "before_payload"
                            ),
                        afterPayload =
                            item.optJSONObject(
                                "after_payload"
                            ),
                        createdAt =
                            item.optString(
                                "created_at",
                                ""
                            )
                    )
                )
            }
        }
    }

    fun listAdminBookAccess(userId: String): List<CloudAdminBookAccessInfo> {
        val current = requireSession()
        val encodedUser = URLEncoder.encode(userId, "UTF-8")
        val array = requestJson(
            baseUrl = current.baseUrl,
            method = "GET",
            path = "/api/v1/admin/users/$encodedUser/book-access",
            body = null,
            token = current.token
        ) as JSONArray

        return buildList {
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                add(
                    CloudAdminBookAccessInfo(
                        bookId = item.getString("book_id"),
                        bookName = item.getString("book_name"),
                        ownerUserId = item.getString("owner_user_id"),
                        ownerUsername = item.getString("owner_username"),
                        ownerDisplayName = item.getString("owner_display_name"),
                        accessMode = item.optString("access_mode", "NONE")
                    )
                )
            }
        }
    }

    fun setAdminBookAccess(
        userId: String,
        bookId: String,
        accessMode: String
    ): CloudAdminBookAccessInfo {
        val current = requireSession()
        val encodedUser = URLEncoder.encode(userId, "UTF-8")
        val encodedBook = URLEncoder.encode(bookId, "UTF-8")
        val item = requestJson(
            baseUrl = current.baseUrl,
            method = "PUT",
            path = "/api/v1/admin/users/$encodedUser/book-access/$encodedBook",
            body = JSONObject().apply {
                put("access_mode", accessMode.uppercase())
            },
            token = current.token
        ) as JSONObject

        return CloudAdminBookAccessInfo(
            bookId = item.getString("book_id"),
            bookName = item.getString("book_name"),
            ownerUserId = item.getString("owner_user_id"),
            ownerUsername = item.getString("owner_username"),
            ownerDisplayName = item.getString("owner_display_name"),
            accessMode = item.optString("access_mode", "NONE")
        )
    }

    fun addOrUpdateMember(
        bookId: String,
        username: String,
        permissionTemplate: String,
        permissions: Set<String>
    ): CloudMemberInfo {
        val current =
            requireSession()

        val encoded =
            URLEncoder.encode(
                bookId,
                "UTF-8"
            )

        val item =
            requestJson(
                baseUrl =
                    current.baseUrl,
                method = "POST",
                path =
                    "/api/v1/books/" +
                        "$encoded/members",
                body =
                    JSONObject().apply {
                        put(
                            "username",
                            username.trim()
                        )
                        put(
                            "permission_template",
                            permissionTemplate
                        )
                        put(
                            "permissions",
                            JSONArray().apply {
                                permissions.sorted()
                                    .forEach {
                                        put(it)
                                    }
                            }
                        )
                    },
                token = current.token
            ) as JSONObject

        return parseMember(item)
    }

    fun updateMemberPermissions(
        bookId: String,
        userId: String,
        permissionTemplate: String,
        permissions: Set<String>
    ): CloudMemberInfo {
        val current =
            requireSession()

        val encodedBook =
            URLEncoder.encode(
                bookId,
                "UTF-8"
            )
        val encodedUser =
            URLEncoder.encode(
                userId,
                "UTF-8"
            )

        val item =
            requestJson(
                baseUrl =
                    current.baseUrl,
                method = "PATCH",
                path =
                    "/api/v1/books/" +
                        "$encodedBook/members/" +
                        "$encodedUser/permissions",
                body =
                    JSONObject().apply {
                        put(
                            "permission_template",
                            permissionTemplate
                        )
                        put(
                            "permissions",
                            JSONArray().apply {
                                permissions.sorted()
                                    .forEach {
                                        put(it)
                                    }
                            }
                        )
                    },
                token = current.token
            ) as JSONObject

        return parseMember(item)
    }

    fun updateMemberVisibility(
        bookId: String,
        userId: String,
        visibleUserIds: Set<String>
    ): CloudMemberInfo {
        val current = requireSession()
        val encodedBook =
            URLEncoder.encode(bookId, "UTF-8")
        val encodedUser =
            URLEncoder.encode(userId, "UTF-8")

        val item =
            requestJson(
                baseUrl = current.baseUrl,
                method = "PATCH",
                path =
                    "/api/v1/books/" +
                        "$encodedBook/members/" +
                        "$encodedUser/visibility",
                body =
                    JSONObject().apply {
                        put(
                            "visible_user_ids",
                            JSONArray().apply {
                                visibleUserIds
                                    .sorted()
                                    .forEach { put(it) }
                            }
                        )
                    },
                token = current.token
            ) as JSONObject

        return parseMember(item)
    }

    fun removeMember(
        bookId: String,
        userId: String
    ) {
        val current =
            requireSession()

        val encodedBook =
            URLEncoder.encode(
                bookId,
                "UTF-8"
            )
        val encodedUser =
            URLEncoder.encode(
                userId,
                "UTF-8"
            )

        requestJson(
            baseUrl =
                current.baseUrl,
            method = "DELETE",
            path =
                "/api/v1/books/" +
                    "$encodedBook/members/" +
                    encodedUser,
            body = null,
            token = current.token
        )
    }

    fun renameCloudBook(bookId: String, name: String): CloudBookInfo {
        val current = requireSession()
        val encoded = URLEncoder.encode(bookId, "UTF-8")
        val item = requestJson(
            baseUrl = current.baseUrl, method = "PATCH",
            path = "/api/v1/books/$encoded",
            body = JSONObject().apply { put("name", name.trim()) },
            token = current.token
        ) as JSONObject
        val result = parseCloudBook(item)
        ledgerManager.updateCloudMetadata(
            result.id,
            result.name,
            result.ownerUsername,
            result.role,
            result.permissionTemplate,
            result.permissions
        )
        return result
    }

    fun deleteCloudBook(bookId: String) {
        val current = requireSession()
        val encoded = URLEncoder.encode(bookId, "UTF-8")
        requestJson(current.baseUrl, "DELETE", "/api/v1/books/$encoded", null, current.token)
        ledgerManager.markCloudAccessRevoked(bookId)
    }

    fun restoreCloudBook(bookId: String): CloudBookInfo {
        val current = requireSession()
        val encoded = URLEncoder.encode(bookId, "UTF-8")
        val item = requestJson(
            current.baseUrl, "POST", "/api/v1/books/$encoded/restore",
            JSONObject(), current.token
        ) as JSONObject
        return parseCloudBook(item)
    }

    fun purgeCloudBook(bookId: String) {
        val current = requireSession()
        val encoded = URLEncoder.encode(bookId, "UTF-8")
        requestJson(current.baseUrl, "DELETE", "/api/v1/books/$encoded/purge", null, current.token)
    }

    fun transferCloudBookOwner(bookId: String, username: String): CloudBookInfo {
        val current = requireSession()
        val encoded = URLEncoder.encode(bookId, "UTF-8")
        val item = requestJson(
            current.baseUrl, "POST", "/api/v1/books/$encoded/transfer-owner",
            JSONObject().apply { put("username", username.trim()) }, current.token
        ) as JSONObject
        return parseCloudBook(item)
    }

    fun createAdminUser(
        username: String,
        displayName: String,
        password: String
    ) {
        val current =
            requireSession()

        requestJson(
            baseUrl =
                current.baseUrl,
            method = "POST",
            path =
                "/api/v1/admin/users",
            body =
                JSONObject().apply {
                    put("username", username.trim())
                    put("display_name", displayName.trim())
                    put("password", password)
                },
            token = current.token
        )
    }

    fun listAdminUsers(): List<CloudAdminUserInfo> {
        val current = requireSession()
        val array = requestJson(current.baseUrl, "GET", "/api/v1/admin/users", null, current.token) as JSONArray
        return buildList {
            for (i in 0 until array.length()) {
                val x = array.getJSONObject(i)
                add(CloudAdminUserInfo(
                    id=x.getString("id"), username=x.getString("username"),
                    displayName=x.optString("display_name", ""), systemRole=x.optString("system_role", "USER"),
                    active=x.optBoolean("is_active", true), ownedBookCount=x.optInt("owned_book_count",0),
                    memberBookCount=x.optInt("member_book_count",0), deviceCount=x.optInt("device_count",0),
                    createdAt=x.optString("created_at","")
                ))
            }
        }
    }

    fun setAdminUserActive(userId: String, active: Boolean) {
        val current=requireSession()
        requestJson(current.baseUrl,"PATCH","/api/v1/admin/users/${URLEncoder.encode(userId,"UTF-8")}",
            JSONObject().apply{put("is_active",active)},current.token)
    }

    fun updateAdminUserDisplayName(
        userId: String,
        displayName: String
    ) {
        val current = requireSession()
        requestJson(
            current.baseUrl,
            "PATCH",
            "/api/v1/admin/users/${URLEncoder.encode(userId, "UTF-8")}",
            JSONObject().apply { put("display_name", displayName.trim()) },
            current.token
        )
    }

    fun deleteAdminUser(userId: String) {
        val current = requireSession()
        requestJson(
            current.baseUrl,
            "DELETE",
            "/api/v1/admin/users/${URLEncoder.encode(userId, "UTF-8")}",
            null,
            current.token
        )
    }

    fun resetAdminUserPassword(
        userId: String,
        newPassword: String
    ) {
        val current = requireSession()
        requestJson(
            current.baseUrl,
            "POST",
            "/api/v1/admin/users/${URLEncoder.encode(userId, "UTF-8")}/reset-password",
            JSONObject().apply { put("new_password", newPassword) },
            current.token
        )
    }

    fun forceLogoutAllDevices(userId: String) {
        val current=requireSession()
        requestJson(current.baseUrl,"POST","/api/v1/admin/users/${URLEncoder.encode(userId,"UTF-8")}/logout-all",JSONObject(),current.token)
    }

    fun listAdminDevices(): List<CloudAdminDeviceInfo> {
        val current=requireSession()
        val array=requestJson(current.baseUrl,"GET","/api/v1/admin/devices",null,current.token) as JSONArray
        return buildList {
            for(i in 0 until array.length()){
                val x=array.getJSONObject(i)
                add(CloudAdminDeviceInfo(
                    deviceId=x.getString("device_id"), username=x.getString("username"), displayName=x.optString("display_name",""),
                    name=x.optString("name",""), platform=x.optString("platform",""), appVersion=x.optString("app_version",""),
                    revoked=x.optBoolean("revoked",false), createdAt=x.optString("created_at",""), lastSeenAt=x.optString("last_seen_at","")
                ))
            }
        }
    }

    fun revokeAdminDevice(deviceId: String) {
        val current=requireSession()
        requestJson(current.baseUrl,"DELETE","/api/v1/admin/devices/${URLEncoder.encode(deviceId,"UTF-8")}",null,current.token)
    }

    fun listSystemAudit(limit: Int = 100): List<CloudSystemAuditInfo> {
        val current=requireSession()
        val array=requestJson(current.baseUrl,"GET","/api/v1/admin/audit?limit=$limit",null,current.token) as JSONArray
        return buildList {
            for(i in 0 until array.length()){
                val x=array.getJSONObject(i)
                add(CloudSystemAuditInfo(
                    id=x.getLong("id"), actorUsername=x.optString("actor_username",""), action=x.optString("action",""),
                    targetType=x.optString("target_type",""), targetId=x.optString("target_id",""), createdAt=x.optString("created_at","")
                ))
            }
        }
    }

    private fun hasCloudPermission(
        book: CloudBookInfo,
        permission: String
    ): Boolean {
        if (
            book.role == "SUPERADMIN" ||
            book.role == "OWNER"
        ) {
            return true
        }

        return permission in book.permissions
    }

    private fun canPushChange(
        book: CloudBookInfo,
        change: SyncChangeRecord
    ): Boolean {
        // V69 candidate has a dedicated read-only shell. Never send its
        // changes through legacy generic push or conflict resolution.
        if (V69ReadOnlyPolicy.isDedicated(book.name)) return false
        val permissions =
            when (change.tableName) {
                "purchase_order",
                "purchase_item",
                "purchase_activity" ->
                    if (
                        change.operation ==
                        "DELETE"
                    ) {
                        setOf(
                            BookPermissions
                                .PURCHASE_DELETE
                        )
                    } else {
                        setOf(
                            BookPermissions
                                .PURCHASE_CREATE,
                            BookPermissions
                                .PURCHASE_EDIT
                        )
                    }

                "purchase_plan",
                "purchase_plan_item",
                "purchase_collaboration" ->
                    setOf(
                        BookPermissions
                            .PURCHASE_PLAN_EDIT
                    )

                "store_daily_record" ->
                    setOf(
                        BookPermissions
                            .BUSINESS_EDIT
                    )

                "inventory_snapshot",
                "product_cost_reference",
                "daily_retail_price" ->
                    setOf(
                        BookPermissions.PURCHASE_EDIT,
                        BookPermissions.BUSINESS_EDIT
                    )

                "business_weather_history" ->
                    setOf(
                        BookPermissions.BUSINESS_EDIT
                    )

                "profit_rule",
                "profit_distribution" ->
                    setOf(
                        BookPermissions
                            .PROFIT_EDIT
                    )

                "daily_cash_settlement",
                "settlement_partner",
                "settlement_transfer",
                "profit_settlement_batch",
                "profit_settlement_item" ->
                    setOf(
                        BookPermissions
                            .SETTLEMENT_EDIT
                    )

                "fruit",
                "store",
                "partner",
                "fruit_season_catalog",
                "fruit_alias",
                "fruit_season_region",
                "fruit_profile" ->
                    setOf(
                        BookPermissions
                            .BASIC_EDIT
                    )

                else ->
                    emptySet()
            }

        return permissions.any {
            hasCloudPermission(
                book,
                it
            )
        }
    }

    private fun canWriteCloudBook(
        role: String
    ): Boolean =
        role == "SUPERADMIN" ||
            role == "OWNER" ||
            role == "EDITOR"

    private fun hasOwnerLevelCloudAccess(
        role: String
    ): Boolean =
        role == "SUPERADMIN" ||
            role == "OWNER"

    fun scheduleAutoSync(book: LedgerBook, purchasePriority: Boolean = false) {
        if (V69ReadOnlyPolicy.isDedicated(book.name)) return
        val current = session() ?: return
        val key = AutoSyncBookKey(current.baseUrl, current.username, book.id)
        synchronized(autoQueueLock) {
            if (closed) return
            autoQueue.offer(key, book, android.os.SystemClock.elapsedRealtime() +
                (if (purchasePriority) 0L else AUTO_SYNC_DEBOUNCE_MS), purchasePriority = purchasePriority)
            startAutoWorkerLocked()
        }
    }

    private fun startAutoWorkerLocked() {
        if (closed || autoQueue.isEmpty() || !autoRunning.compareAndSet(false, true)) return
        autoExecutor.execute {
            val processedBookIds = linkedSetOf<String>()
            try {
                while (!closed) {
                    val now = android.os.SystemClock.elapsedRealtime()
                    val next = synchronized(autoQueueLock) { autoQueue.pollReady(now) }
                    if (next == null) {
                        val delay = synchronized(autoQueueLock) { autoQueue.delayUntilNext(now) }
                        if (delay == null) break
                        Thread.sleep(delay.coerceIn(1L, 200L))
                        continue
                    }
                    processedBookIds += next.key.bookId
                    val active = session()
                    if (active == null || active.username != next.key.username ||
                        active.baseUrl != next.key.baseUrl) continue
                    val liveBook = ledgerManager.getBook(next.key.bookId) ?: continue
                    if (V69ReadOnlyPolicy.isDedicated(liveBook.name) || liveBook.permission == "REVOKED") continue

                    var retryDelay: Long? = null
                    var changedTables: Set<String>? = null
                    var localDb: AppDatabase? = null
                    try {
                        val opened = AppDatabase(
                            context = appContext,
                            dbFileName = liveBook.databaseName,
                            ledgerId = liveBook.id,
                            ledgerName = liveBook.name,
                            deviceId = ledgerManager.deviceId,
                            deviceName = ledgerManager.deviceName,
                            seedDefaults = false
                        )
                        localDb = opened
                        changedTables = syncCurrentBook(db = opened, book = liveBook, expectedAutoKey = next.key,
                            purchasePriority = next.purchasePriority).changedTables
                    } catch (error: Throwable) {
                        retryDelay = AutoSyncRetryPolicy.delayMillis(error, next.retryAttempt)
                        runCatching {
                            localDb?.let { it.setLastCloudSync(it.getLastCloudSyncAt(), error.message ?: error.javaClass.simpleName) }
                        }
                    } finally {
                        runCatching { localDb?.close() }
                        runCatching { autoSyncListener?.invoke(liveBook.id, changedTables) }
                    }
                    if (retryDelay != null && !closed) {
                        val current = session()
                        val retryAt = android.os.SystemClock.elapsedRealtime() + retryDelay
                        if (current != null && current.username == next.key.username && current.baseUrl == next.key.baseUrl) {
                            synchronized(autoQueueLock) {
                                if (!closed) autoQueue.retry(next, retryAt)
                            }
                        }
                    }
                }
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            } finally {
                synchronized(autoQueueLock) {
                    autoRunning.set(false)
                    startAutoWorkerLocked()
                }
                processedBookIds.forEach { id -> runCatching { autoSyncListener?.invoke(id, emptySet()) } }
            }
        }
    }

    fun shutdown() {
        sharedInventoryReadCache.invalidate()
        synchronized(autoQueueLock) {
            closed = true
            autoQueue.clear()
            autoExecutor.shutdownNow()
        }
        clearSharedImportAdmissions()
    }

    @Synchronized
    fun resolveConflictUseCloud(
        db: AppDatabase,
        book: LedgerBook,
        conflict: SyncConflictRecord
    ): CloudSyncResult {
        check(!atomicPurchaseJournal.has(book.id)) { "原子采购回执待核对，请先同步；暂不处理普通冲突" }
        db.resolveConflictUseCloud(
            conflict
        )

        return syncCurrentBook(
            db,
            book
        )
    }

    @Synchronized
    fun resolveConflictsUseCloud(
        db: AppDatabase,
        book: LedgerBook,
        conflicts: List<SyncConflictRecord>
    ): CloudSyncResult {
        check(!atomicPurchaseJournal.has(book.id)) { "原子采购回执待核对，请先同步；暂不处理普通冲突" }
        conflicts.forEach {
            db.resolveConflictUseCloud(it)
        }

        return syncCurrentBook(
            db,
            book
        )
    }

    @Synchronized
    fun resolveConflictUseLocal(
        db: AppDatabase,
        book: LedgerBook,
        conflict: SyncConflictRecord
    ): CloudSyncResult {
        check(!atomicPurchaseJournal.has(book.id)) { "原子采购回执待核对，请先同步；暂不处理普通冲突" }
        val current =
            requireSession()

        verifyLogin()
        registerDevice(current)

        val cloudBook =
            resolveCloudBook(
                current,
                book
            )

        pushLocalConflictResolution(
            current = current,
            db = db,
            book = book,
            cloudBook = cloudBook,
            conflict = conflict,
            explicitFruitRestore = true
        )

        return syncCurrentBook(
            db,
            book
        )
    }

    @Synchronized
    fun resolveConflictsUseLocal(
        db: AppDatabase,
        book: LedgerBook,
        conflicts: List<SyncConflictRecord>
    ): CloudSyncResult {
        check(!atomicPurchaseJournal.has(book.id)) { "原子采购回执待核对，请先同步；暂不处理普通冲突" }
        val current =
            requireSession()

        verifyLogin()
        registerDevice(current)

        val cloudBook =
            resolveCloudBook(
                current,
                book
            )

        conflicts.forEach { conflict ->
            pushLocalConflictResolution(
                current = current,
                db = db,
                book = book,
                cloudBook = cloudBook,
                conflict = conflict,
                explicitFruitRestore = conflicts.size == 1
            )
        }

        return syncCurrentBook(
            db,
            book
        )
    }

    private fun pushLocalConflictResolution(
        current: CloudSession,
        db: AppDatabase,
        book: LedgerBook,
        cloudBook: CloudBookInfo,
        conflict: SyncConflictRecord,
        explicitFruitRestore: Boolean = false
    ) {
        val conflictChange =
            SyncChangeRecord(
                id = -1L,
                tableName =
                    conflict.tableName,
                recordSyncId =
                    conflict.recordSyncId,
                operation =
                    "UPSERT",
                rowVersion =
                    conflict.localVersion,
                deviceId = "",
                changedAt = 0L
            )

        if (
            !canPushChange(
                cloudBook,
                conflictChange
            )
        ) {
            throw CloudApiException(
                403,
                "当前账号没有修改该业务数据的权限"
            )
        }

        check(conflict.tableName!="store_daily_record" || db.initialBusinessShare(conflict.recordSyncId)==null) { "初始共享上传待核对，禁止普通冲突覆盖" }
        val snapshot = db.getSyncUploadSnapshot(conflictChange)
            ?: throw IllegalStateException("本机记录已经不存在")
        val localPayload = snapshot.payload
        val nextVersion = conflict.serverVersion + 1
        val operation = snapshot.change.operation
        if (!canPushChange(cloudBook, snapshot.change)) {
            throw CloudApiException(403, "当前账号没有修改该业务数据的权限")
        }
        val cloudPayload = conflictPayload(conflict.serverPayload)
        if (conflict.tableName == "fruit" && operation == "UPSERT" &&
            localPayload.optInt("deleted", -1) == 0 && localPayload.optInt("enabled", -1) == 1 &&
            (conflict.serverDeleted || cloudPayload.optInt("enabled", -1) == 0)) {
            check(explicitFruitRestore && conflict.manualRequired) { "商品恢复需单独确认" }
            val pk = MasterRecordIdentity.exactWireId(localPayload.opt("id"))
            val name = localPayload.optString("name")
            check(pk != null && pk > 0 && pk == MasterRecordIdentity.exactWireId(cloudPayload.opt("id")) &&
                name.isNotBlank() && name == cloudPayload.optString("name") &&
                name != "总价" && conflict.recordSyncId == localPayload.optString("sync_id") &&
                conflict.recordSyncId == cloudPayload.optString("sync_id")) { "商品恢复身份不一致，请核对" }
            val device = serverDeviceId(current)
            val operationId = java.util.UUID.nameUUIDFromBytes(
                ("fruit-restore-v94|" + book.id + "|" + device + "|" + conflict.recordSyncId +
                    "|" + conflict.serverVersion).toByteArray(Charsets.UTF_8)).toString()
            val result = try {
                requestJson(current.baseUrl, "POST", "/api/v1/sync/fruit-restore-v94",
                    JSONObject().apply {
                        put("book_id",book.id); put("device_id",device); put("operation_id",operationId)
                        put("sync_id",conflict.recordSyncId); put("fruit_id",pk); put("name",name)
                        put("expected_row_version",conflict.serverVersion)
                    }, current.token) as JSONObject
            } catch (error: CloudApiException) {
                if (error.statusCode == 404 || error.statusCode == 405)
                    throw CloudApiException(error.statusCode, "服务器尚不支持商品恢复 V94；本机资料及队列已保留")
                throw error
            }
            val accepted = result.getJSONObject("payload")
            check(result.optString("status") in setOf("committed","already_committed") &&
                result.optString("feature") == "fruit_restore_v94" &&
                result.optString("operation_id") == operationId && result.optString("book_id") == book.id &&
                result.optString("sync_id") == conflict.recordSyncId &&
                result.optLong("row_version") == nextVersion && accepted.optLong("row_version") == nextVersion &&
                accepted.optString("sync_id") == conflict.recordSyncId &&
                MasterRecordIdentity.exactWireId(accepted.opt("id")) == pk && accepted.optString("name") == name &&
                accepted.optInt("enabled",-1) == 1 && accepted.optInt("deleted",-1) == 0) {
                "云端恢复回执不完整，本机资料及队列保留"
            }
            db.completeFruitRestore(conflict,nextVersion,accepted,snapshot)
            return
        }
        // The envelope and payload must represent the same server version.
        localPayload.put("row_version", nextVersion)

        val change =
            JSONObject().apply {
                put(
                    "table_name",
                    conflict.tableName
                )
                put(
                    "sync_id",
                    conflict.recordSyncId
                )
                put(
                    "row_version",
                    nextVersion
                )
                put(
                    "operation",
                    operation
                )
                put(
                    "payload",
                    localPayload
                )
            }

        val response = try {
            requestJson(
                baseUrl =
                    current.baseUrl,
                method = "POST",
                path =
                    "/api/v1/sync/push",
                body =
                    JSONObject().apply {
                        put(
                            "book_id",
                            book.id
                        )
                        put(
                            "device_id",
                            serverDeviceId(
                                current
                            )
                        )
                        put(
                            "changes",
                            JSONArray().apply {
                                put(change)
                            }
                        )
                    },
                token = current.token
            ) as JSONObject
        } catch (error: CloudApiException) {
            val protected = lifecycleConflict(error, listOf(snapshot.change.copy(rowVersion = nextVersion))) ?: throw error
            db.saveSyncConflict(protected.tableName, protected.syncId, protected.incomingVersion,
                protected.serverVersion, protected.serverDeleted, protected.serverPayload, manualRequired = true)
            throw CloudApiException(409, "该资料的删除或启停受云端保护，请核对后选择使用云端资料；本机未上传修改仍保留")
        }

        val conflicts =
            response.getJSONArray(
                "conflicts"
            )

        if (conflicts.length() > 0) {
            val item =
                conflicts.getJSONObject(0)

            db.saveSyncConflict(
                tableName =
                    item.getString(
                        "table_name"
                    ),
                syncId =
                    item.getString(
                        "sync_id"
                    ),
                localVersion =
                    item.getLong(
                        "incoming_version"
                    ),
                serverVersion =
                    item.getLong(
                        "server_version"
                    ),
                serverDeleted =
                    item.optBoolean(
                        "server_deleted",
                        false
                    ),
                serverPayload =
                    item.optJSONObject(
                        "server_payload"
                    )
                        ?: JSONObject(),
                manualRequired =
                    conflict.manualRequired
            )

            throw CloudApiException(
                409,
                "云端在处理冲突期间又发生了变化"
            )
        }

        db.completeLocalConflictResolution(
            conflict =
                conflict,
            acceptedVersion = nextVersion,
            snapshot = snapshot
        )
    }

    private fun conflictPayload(
        raw: String
    ): JSONObject =
        runCatching {
            JSONObject(raw)
        }.getOrDefault(
            JSONObject()
        )

    private fun payloadUpdatedAt(
        payload: JSONObject?
    ): Long =
        payload?.optLong(
            "updated_at",
            0L
        ) ?: 0L

    private fun shouldKeepLocalConflict(
        db: AppDatabase,
        conflict: SyncConflictRecord
    ): Boolean {
        val localPayload =
            db.getSyncPayload(
                conflict.tableName,
                conflict.recordSyncId
            ) ?: return false

        val serverPayload =
            conflictPayload(
                conflict.serverPayload
            )

        val localUpdatedAt =
            payloadUpdatedAt(
                localPayload
            )
        val serverUpdatedAt =
            payloadUpdatedAt(
                serverPayload
            )

        if (
            localUpdatedAt !=
            serverUpdatedAt
        ) {
            return localUpdatedAt >
                serverUpdatedAt
        }

        if (
            conflict.localVersion !=
            conflict.serverVersion
        ) {
            return conflict.localVersion >
                conflict.serverVersion
        }

        // 时间和版本完全相同仍然内容不同，云端作为稳定的最终仲裁者。
        return false
    }

    private fun autoResolveStoredConflicts(
        current: CloudSession,
        db: AppDatabase,
        book: LedgerBook,
        cloudBook: CloudBookInfo
    ) {
        repeat(4) {
            val automatic =
                db.getSyncConflicts()
                    .filterNot {
                        it.manualRequired
                    }

            if (automatic.isEmpty()) {
                return
            }

            var madeProgress = false

            automatic.forEach { conflict ->
                if (
                    shouldKeepLocalConflict(
                        db,
                        conflict
                    )
                ) {
                    try {
                        pushLocalConflictResolution(
                            current = current,
                            db = db,
                            book = book,
                            cloudBook = cloudBook,
                            conflict = conflict
                        )
                        madeProgress = true
                    } catch (
                        error: CloudApiException
                    ) {
                        if (error.statusCode == 403) {
                            // 权限已收紧时，本机无权继续覆盖，直接采用云端。
                            db.resolveConflictUseCloud(
                                conflict
                            )
                            madeProgress = true
                        } else if (
                            error.statusCode == 409
                        ) {
                            // 冲突快照已刷新，下一轮立即按最新快照重新仲裁。
                            madeProgress = true
                        } else {
                            throw error
                        }
                    }
                } else {
                    db.resolveConflictUseCloud(
                        conflict
                    )
                    madeProgress = true
                }
            }

            if (!madeProgress) {
                return
            }
        }

        // 极端情况下云端连续变化超过重试窗口，为避免普通冲突残留并继续弹窗，
        // 使用当前最新云端快照收敛；批量删除保护不在此范围内。
        db.getSyncConflicts()
            .filterNot { it.manualRequired }
            .forEach {
                db.resolveConflictUseCloud(it)
            }
    }

    /**
     * Online-only, read-only view of the same V69 projections used by iOS.
     * The separate daily transaction below is the only new write path.
     */
    @Synchronized
    fun readV69DatedBook(book: LedgerBook, date: String, kind: V69ReadOnlyPolicy.Kind): V69ReadOnlyPolicy.Readout {
        check(V69ReadOnlyPolicy.isDedicated(book.name) && book.cloudEnabled &&
            book.cloudBookId == book.id && V69ReadOnlyPolicy.validBook(book.id) &&
            V69ReadOnlyPolicy.validDay(date)) { "非专用云端测试账本或营业日期无效" }
        check(ledgerManager.currentBook().id == book.id) { "当前账本已切换" }
        val original = requireSession()
        val current = verifyLogin()
        check(current.username == original.username && current.baseUrl == original.baseUrl) { "账号已切换" }
        val live = listCloudBooks().singleOrNull { it.id == book.id }
        check(live != null && V69ReadOnlyPolicy.isDedicated(live.name) &&
            live.role == "OWNER" && live.ownerUsername.equals(current.username, ignoreCase = true)) {
            "仅专用测试账本所有者可核对日期规则"
        }
        registerDevice(current)
        fun sameScope() {
            check(!closed && session()?.username == current.username && session()?.baseUrl == current.baseUrl &&
                ledgerManager.currentBook().id == book.id &&
                ledgerManager.getBook(book.id)?.let { V69ReadOnlyPolicy.isDedicated(it.name) && it.permission == "OWNER" } == true) {
                "账本或账号已切换，已丢弃查询结果"
            }
        }
        val prefix = "/api/v1/profit-rules-v69/test/"
        fun scope() = JSONObject().apply {
            put("book_id", book.id); put("account", current.username); put("device_id", serverDeviceId(current))
        }
        fun readSource(): V69ReadOnlyPolicy.Source {
            sameScope()
            val raw = requestJson(current.baseUrl, "POST", prefix + "source", scope(), current.token) as JSONObject
            sameScope()
            return V69ReadOnlyWire.source(raw, book.id)
        }
        val before = readSource()
        check(date <= before.serverDay) { "营业日期不能晚于服务器日期" }
        var daily: V69ReadOnlyPolicy.Daily? = null
        var balances: V69ReadOnlyPolicy.Balance? = null
        if (kind == V69ReadOnlyPolicy.Kind.DAILY) {
            val raw = requestJson(current.baseUrl, "POST", prefix + "daily/amount-preview",
                scope().put("date", date), current.token) as JSONObject
            daily = V69ReadOnlyWire.daily(raw, before, date)
        } else if (kind == V69ReadOnlyPolicy.Kind.BALANCE) {
            val query = "?book_id=" + URLEncoder.encode(book.id, "UTF-8") + "&date=" + date
            val raw = requestJson(current.baseUrl, "GET", "/api/v1/ledger-v33/funds/balance" + query,
                null, current.token) as JSONObject
            balances = V69ReadOnlyWire.balance(raw, before, date)
        }
        // Separate read requests are not one server transaction. Reject a
        // changed source fence rather than combining two observed revisions.
        val after = if (kind == V69ReadOnlyPolicy.Kind.RULES) before else readSource()
        check(before == after) { "规则或业务来源在核对期间发生变化，请重新读取" }
        sameScope()
        return V69ReadOnlyPolicy.Readout(date, before, daily, balances)
    }

    private fun v69DailyScope(book: LedgerBook, current: CloudSession): V69DailyRequest.Scope {
        check(V69ReadOnlyPolicy.isDedicated(book.name) && book.cloudEnabled && book.cloudBookId == book.id &&
            V69ReadOnlyPolicy.validBook(book.id)) { "非专用云端测试账本" }
        return V69DailyRequest.Scope(current.baseUrl, current.username, book.id, serverDeviceId(current))
    }

    private fun v69DailySameScope(book: LedgerBook, scope: V69DailyRequest.Scope) {
        val current = requireSession()
        check(!closed && ledgerManager.currentBook().id == book.id && v69DailyScope(book, current) == scope &&
            ledgerManager.getBook(book.id)?.let { V69ReadOnlyPolicy.isDedicated(it.name) && it.permission == "OWNER" } == true) {
            "账号、设备或账本已切换，保留原日结操作"
        }
    }

    // Only the exact scoped journal slot is read. No lookup by name/date alone.
    fun v69DailyPending(book: LedgerBook): String? {
        val current = session() ?: return null
        val scope = v69DailyScope(book, current)
        val raw = v69DailyPrefs.getString(scope.key, null) ?: return null
        return V69DailyEvidence.decode(raw, scope).request.date
    }

    @Synchronized
    fun submitV69Daily(book: LedgerBook, consent: V69ReadOnlyPolicy.Readout): String {
        val current = requireSession()
        val scope = v69DailyScope(book, current)
        v69DailySameScope(book, scope)
        check(v69DailyPrefs.getString(scope.key, null) == null &&
            v69DailyPrefs.getString(scope.key + ".workflow", null) == null) { "存在原业务操作待核对，禁止创建新日结" }
        // Repeat the full amount projection, not just the ratio or digest.
        val fresh = readV69DatedBook(book, consent.date, V69ReadOnlyPolicy.Kind.DAILY)
        v69DailySameScope(book, scope)
        check(fresh == consent && fresh.daily != null) { "金额、来源或规则已变化，请重新确认" }
        val proof = V69DailyEvidence.create(scope, fresh)
        val raw = proof.encode()
        check(v69DailyPrefs.edit().putString(scope.key, raw).commit()) { "本机原请求未可靠保存，已取消提交" }
        check(v69DailyPrefs.getString(scope.key, null) == raw) { "原请求保存核对失败" }
        // The journal is durable before the first network write.
        return dispatchV69Daily(book, scope, proof, allowSend = true, alreadyFresh = true)
    }

    @Synchronized
    fun recoverV69Daily(book: LedgerBook, resend: Boolean = false): String {
        val before = requireSession()
        val scope = v69DailyScope(book, before)
        val raw = v69DailyPrefs.getString(scope.key, null) ?: return "没有待核对日结操作"
        val proof = V69DailyEvidence.decode(raw, scope)
        val current = verifyLogin()
        check(v69DailyScope(book, current) == scope) { "账号已切换" }
        val live = listCloudBooks().singleOrNull { it.id == book.id }
        check(live != null && V69ReadOnlyPolicy.isDedicated(live.name) &&
            live.role == "OWNER" && live.ownerUsername.equals(scope.account, ignoreCase = true)) { "测试账本所有者权限已变化" }
        registerDevice(current)
        v69DailySameScope(book, scope)
        return dispatchV69Daily(book, scope, proof, allowSend = resend, alreadyFresh = false)
    }

    private fun dispatchV69Daily(book: LedgerBook, scope: V69DailyRequest.Scope, proof: V69DailyEvidence,
                                 allowSend: Boolean, alreadyFresh: Boolean): String {
        v69DailySameScope(book, scope)
        val raw = proof.encode()
        check(v69DailyPrefs.getString(scope.key, null) == raw) { "原请求锁已改变" }
        val path = "/api/v1/profit-rules-v69/test/daily/"
        fun call(suffix: String): JSONObject {
            v69DailySameScope(book, scope)
            return requestJson(scope.server, "POST", path + suffix, JSONObject(proof.request.body), requireSession().token) as JSONObject
        }
        fun lookup(): JSONObject? = try { call("operations/lookup") }
        catch (e: CloudApiException) { if (e.statusCode == 404) null else throw e }
        var receipt = lookup()
        if (receipt == null) {
            if (!allowSend) return "未查到原操作，原请求已保留；可明确选择按原请求重试"
            if (!alreadyFresh) {
                val fresh = readV69DatedBook(book, proof.request.date, V69ReadOnlyPolicy.Kind.DAILY)
                check(proof.matches(fresh)) { "原预览已变化，禁止重试；保留原请求供人工核对" }
            }
            // Never replace the original operation ID or recompute its body.
            call("commit")
            receipt = lookup() ?: error("提交结果尚未核对，原请求已保留")
        }
        val checked = proof.receipt(receipt)
        val events = mutableMapOf<Pair<String, String>, JSONObject>()
        var cursor = proof.request.cursor
        var reached = false
        // Read exact original UPSERT events, without opening the legacy DB
        // or overwriting newer records. Later transfers may have advanced.
        for (pageIndex in 0 until 40) {
            v69DailySameScope(book, scope)
            val query = "?book_id=" + URLEncoder.encode(book.id, "UTF-8") + "&since=" + cursor + "&limit=500"
            val page = requestJson(scope.server, "GET", "/api/v1/sync/pull" + query, null, requireSession().token) as JSONObject
            check(page.getString("book_id") == book.id) { "回读账本不一致" }
            val list = page.getJSONArray("events")
            check(list.length() <= 500)
            var previous = cursor
            for (i in 0 until list.length()) {
                val event = list.getJSONObject(i)
                val eventCursor = V69DailyEvidence.exactLong(event.get("cursor"))
                check(eventCursor > previous) { "回读游标异常" }
                previous = eventCursor
                if (eventCursor > checked.cursor) continue
                val key = event.getString("table_name") to event.getString("sync_id")
                if (key in checked.keys) {
                    check(events.put(key, event) == null) { "原回执身份重复" }
                }
            }
            val next = V69DailyEvidence.exactLong(page.get("next_cursor"))
            check(next == previous) { "回读页面不完整" }
            if (next >= checked.cursor) { reached = true; break }
            check(next > cursor && page.getBoolean("has_more")) { "尚未完整回读原日结" }
            cursor = next
        }
        check(reached) { "回读超过安全页数，保留原请求" }
        proof.verifyReadback(checked, events)
        v69DailySameScope(book, scope)
        check(v69DailyPrefs.getString(scope.key, null) == raw) { "原请求锁已改变" }
        // Store the verified evidence and release the pending slot in a single
        // synchronous preference transaction. This is not a new business write.
        check(v69DailyPrefs.edit().putString(scope.key + ".verified." + proof.request.operationId,
            JSONObject().put("proof", raw).put("receipt", receipt).toString()).remove(scope.key).commit()) {
            "云端原记录已核对，但本机锁未可靠清除；请查询原操作"
        }
        return "日结已生成，原财务记录逐项回读一致；实际转账仍需另行登记"
    }

    private fun v69WorkAuthorize(book: LedgerBook): V69DailyRequest.Scope {
        val original = v69DailyScope(book, requireSession())
        val current = verifyLogin()
        check(v69DailyScope(book, current) == original) { "账号已切换" }
        val live = listCloudBooks().singleOrNull { it.id == book.id }
        check(live != null && V69ReadOnlyPolicy.isDedicated(live.name) &&
            live.role == "OWNER" && live.ownerUsername.equals(original.account, ignoreCase = true)) { "专用账本所有者权限不足" }
        registerDevice(current)
        v69DailySameScope(book, original)
        return original
    }

    private fun v69WorkCall(book: LedgerBook, scope: V69DailyRequest.Scope, path: String, body: JSONObject): JSONObject {
        v69DailySameScope(book, scope)
        val result = requestJson(scope.server, "POST", "/api/v1/profit-rules-v69/test/" + path,
            body, requireSession().token) as JSONObject
        v69DailySameScope(book, scope)
        return result
    }

    private fun v69WorkBody(scope: V69DailyRequest.Scope, date: String) = JSONObject()
        .put("book_id", scope.book).put("account", scope.account).put("device_id", scope.device).put("date", date)

    private fun v69WorkContext(book: LedgerBook, scope: V69DailyRequest.Scope, date: String): JSONObject {
        check(V69ReadOnlyPolicy.validDay(date))
        val r = v69WorkCall(book, scope, "android/context", v69WorkBody(scope,date))
        check(r.getString("book_id") == scope.book && r.getString("date") == date &&
            V69ReadOnlyPolicy.hash(r.getString("context_hash")) && V69ReadOnlyPolicy.hash(r.getString("schedule_digest"))) { "业务资料作用域不一致" }
        return r
    }

    @Synchronized
    fun readV69WorkContext(book: LedgerBook, date: String): JSONObject {
        return v69WorkContext(book, v69WorkAuthorize(book), date)
    }

    fun v69WorkPending(book: LedgerBook): String? {
        val scope = v69DailyScope(book, requireSession())
        val raw = v69DailyPrefs.getString(scope.key + ".workflow", null) ?: return null
        val proof = V69PreparedWorkflow.decode(raw,scope)
        return proof.date + " · " + proof.label
    }

    @Synchronized
    fun prepareV69Work(book: LedgerBook, date: String, contextHash: String, intent: JSONObject): V69PreparedWorkflow {
        val scope = v69WorkAuthorize(book)
        check(v69DailyPrefs.getString(scope.key,null) == null && v69DailyPrefs.getString(scope.key+".workflow",null) == null) {
            "原业务操作尚待核对"
        }
        check(V69ReadOnlyPolicy.validDay(date) && V69ReadOnlyPolicy.hash(contextHash))
        val operation = java.util.UUID.randomUUID().toString()
        val raw = v69WorkCall(book,scope,"android/prepare",v69WorkBody(scope,date)
            .put("operation_id",operation).put("expected_context_hash",contextHash).put("intent",intent))
        val p = V69PreparedWorkflow.create(raw,scope)
        check(p.date == date && p.operationId == operation && p.contextHash == contextHash &&
            p.kind == (if (intent.getString("kind") == "complete_plan") "purchase" else intent.getString("kind"))) {
            "准备请求与原录入不一致"
        }
        return p
    }

    @Synchronized
    fun submitV69Work(book: LedgerBook, prepared: V69PreparedWorkflow): String {
        val scope = v69WorkAuthorize(book)
        val key = scope.key + ".workflow"
        check(prepared.scope == scope && v69DailyPrefs.getString(scope.key,null) == null &&
            v69DailyPrefs.getString(key,null) == null) { "原操作待核对，禁止创建新请求" }
        val ctx = v69WorkContext(book,scope,prepared.date)
        check(ctx.getBoolean("write_enabled") && ctx.getString("context_hash") == prepared.contextHash) {
            "原预览来源已变化，请重新核对"
        }
        val raw = prepared.encode()
        check(v69DailyPrefs.edit().putString(key,raw).commit() && v69DailyPrefs.getString(key,null) == raw) {
            "原业务请求未可靠保存，已取消"
        }
        return dispatchV69Work(book,scope,prepared,true)
    }

    @Synchronized
    fun recoverV69Work(book: LedgerBook, resend: Boolean = false): String {
        val scope = v69WorkAuthorize(book)
        val raw = v69DailyPrefs.getString(scope.key + ".workflow",null) ?: return "没有待核对业务操作"
        val proof = V69PreparedWorkflow.decode(raw,scope)
        return dispatchV69Work(book,scope,proof,resend)
    }

    private fun dispatchV69Work(book: LedgerBook, scope: V69DailyRequest.Scope, proof: V69PreparedWorkflow, send: Boolean): String {
        val key = scope.key + ".workflow"
        val raw = proof.encode()
        check(v69DailyPrefs.getString(key,null) == raw) { "原业务请求锁已改变" }
        fun lookup(): JSONObject? = try {
            v69WorkCall(book,scope,proof.kind + "/operations/lookup",proof.wire())
        } catch (e: CloudApiException) { if (e.statusCode == 404) null else throw e }
        var receipt = lookup()
        if (receipt == null) {
            if (!send) return "原回执尚未查到；已保留原请求，禁止创建新操作"
            val ctx = v69WorkContext(book,scope,proof.date)
            check(ctx.getBoolean("write_enabled") && ctx.getString("context_hash") == proof.contextHash) {
                "原录入来源已变化，禁止重试；保留原操作供核对"
            }
            // All writes go through the existing exact original V69 protocol.
            // Never regenerate the UUID, calculate a new digest, or use sync/push.
            v69WorkCall(book,scope,proof.kind + "/commit",proof.wire())
            receipt = lookup() ?: error("原回执尚未核对，已保留原操作")
        }
        val checked = v69WorkCall(book,scope,"android/verify",JSONObject().put("kind",proof.kind).put("wire",proof.wire()))
        val expected = proof.validateReceipt(receipt,checked)
        // Independently read the precise original ledger events (not current
        // mutable records). The server has also checked the customer stream.
        var cursor = proof.cursor
        var reached = false
        val found = mutableSetOf<Triple<String,String,Long>>()
        for (pageIndex in 0 until 40) {
            v69DailySameScope(book,scope)
            val query = "?book_id=" + URLEncoder.encode(book.id,"UTF-8") + "&since=" + cursor + "&limit=500"
            val page = requestJson(scope.server,"GET","/api/v1/sync/pull"+query,null,requireSession().token) as JSONObject
            check(page.getString("book_id") == scope.book)
            val list = page.getJSONArray("events")
            check(list.length() <= 500)
            var previous = cursor
            for (i in 0 until list.length()) {
                val e = list.getJSONObject(i)
                val c = V69DailyEvidence.exactLong(e.get("cursor"))
                check(c > previous); previous = c
                val id = Triple(e.getString("table_name"),e.getString("sync_id"),V69DailyEvidence.exactLong(e.get("row_version")))
                if (id in expected.events && c <= expected.cursor) {
                    check(e.getString("operation") == "UPSERT" && expected.events[id] == c && found.add(id)) { "原事件版本或游标不一致" }
                }
            }
            val next = V69DailyEvidence.exactLong(page.get("next_cursor"))
            check(next == previous)
            if (next >= expected.cursor) { reached = true; break }
            check(next > cursor && page.getBoolean("has_more"))
            cursor = next
        }
        check(reached && found == expected.events.keys) { "原业务事件尚未完整回读；保留原操作" }
        v69DailySameScope(book,scope)
        check(v69DailyPrefs.getString(key,null) == raw)
        check(v69DailyPrefs.edit().putString(key+".verified."+proof.operationId,
            JSONObject().put("proof",raw).put("verified",checked).toString()).remove(key).commit()) {
            "原业务已核对，但本机锁未可靠清除"
        }
        return proof.label + "已提交，原回执及事件核对一致"
    }

    fun downloadCloudBook(
        info: CloudBookInfo
    ): CloudSyncResult {
        val current =
            requireSession()

        verifyLogin()
        registerDevice(current)

        val book =
            ledgerManager
                .upsertCloudBook(
                    bookId = info.id,
                    name = info.name,
                    ownerUsername =
                        info.ownerUsername,
                    permission = info.role,
                    permissionTemplate =
                        info.permissionTemplate,
                    permissions =
                        info.permissions
                )

        // For this dedicated ledger, download only the account/book metadata.
        // No legacy database seeding, pull materialization or ID allocation.
        if (V69ReadOnlyPolicy.isDedicated(info.name)) {
            return CloudSyncResult(0, 0, 0, 0L, "已加入日期规则测试账本，只读核对")
        }

        val db =
            AppDatabase(
                context =
                    appContext,
                dbFileName =
                    book.databaseName,
                ledgerId =
                    book.id,
                ledgerName =
                    book.name,
                deviceId =
                    ledgerManager.deviceId,
                deviceName =
                    ledgerManager.deviceName,
                seedDefaults = false
            )

        return try {
            val pullResult =
                pullAll(
                    session = current,
                    db = db,
                    book = book,
                    startCursor =
                        db.getServerCursor()
                )

            markPurchaseActivityBackfillDone(
                book.id
            )

            if (
                info.role == "SUPERADMIN" ||
                info.role == "OWNER" ||
                info.permissions.any {
                    it in
                        BookPermissions
                            .editPermissions
                }
            ) {
                db.prepareCloudIdRanges()
            }

            val now =
                System.currentTimeMillis()

            db.setLastCloudSync(
                now,
                ""
            )

            ledgerManager
                .updateCloudState(
                    bookId = book.id,
                    cloudBookId =
                        info.id,
                    enabled = true,
                    lastSyncAt = now
                )

            CloudSyncResult(
                uploaded = 0,
                downloaded =
                    pullResult.first,
                conflicts = 0,
                serverCursor =
                    pullResult.second,
                message =
                    "已下载“${info.name}”：${pullResult.first} 条云端变化"
            )
        } finally {
            db.close()
        }
    }

    private fun refreshV64FinanceCorrection(current: CloudSession, db: AppDatabase, book: LedgerBook): V64FinanceCorrection {
        val prior = db.v64FinanceCorrection()
        val path = "/api/v1/ledger-v33/purchase/android-rebuild-status-v64?book_id=" + URLEncoder.encode(book.id, "UTF-8")
        val response = try {
            requestJson(current.baseUrl, "GET", path, null, current.token) as JSONObject
        } catch (error: CloudApiException) {
            // V63 has no endpoint. Never erase previously observed correction identities.
            if (error.statusCode in setOf(403, 404) && prior.dates.isEmpty()) return prior
            throw error
        }
        check(db.ledgerId == book.id && session()?.username == current.username &&
            session()?.baseUrl == current.baseUrl) { "账本或账号已切换" }
        return db.rememberV64FinanceCorrection(response)
    }

    // Rebuild uses a durable scoped operation ID. A lost response is recovered
    // by GET, never by creating a second operation or by ordinary sync push.
    @Synchronized
    fun rebuildV64Finance(db: AppDatabase, book: LedgerBook, date: String): String {
        val current = requireSession()
        check(db.ledgerId == book.id && V64FinanceCorrection.validDate(date)) { "账本或日期不符" }
        val scope = current.baseUrl + "|" + current.username + "|" + book.id
        val digest = MessageDigest.getInstance("SHA-256").digest(scope.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val key = "v64-rebuild-" + digest
        val base = "/api/v1/ledger-v33/purchase/"
        val query = "?book_id=" + URLEncoder.encode(book.id, "UTF-8")
        fun sameScope() {
            check(session()?.username == current.username && session()?.baseUrl == current.baseUrl &&
                db.ledgerId == book.id) { "账号或账本已切换，保留原操作" }
        }
        fun clean() {
            check(db.getPendingSyncChangeCount() == 0 && db.getSyncConflicts().isEmpty()) {
                "本机存在未同步修改或冲突，请保留记录并核对，不执行重建"
            }
            db.requireV64FinanceSyncSafe()
        }
        fun get(path: String): JSONObject = requestJson(current.baseUrl, "GET", base + path, null, current.token) as JSONObject
        val previous = prefs.getString(key, null)
        val body: JSONObject
        val receipt: JSONObject
        if (previous != null) {
            body = JSONObject(previous)
            check(body.getString("book_id") == book.id && body.getString("account") == current.username &&
                body.getString("date") == date) { "有其他日期的原重建操作待核对" }
            sameScope()
            receipt = try {
                get("android-rebuild-operation-v64/" + body.getString("operation_id") + query)
            } catch (error: CloudApiException) {
                if (error.statusCode == 404) return "原重建操作尚未查到；保留原请求，禁止重新提交"
                throw error
            }
        } else {
            // Do not upload existing local drafts as part of a financial rebuild.
            clean()
            syncCurrentBook(db, book)
            sameScope()
            clean()
            val state = refreshV64FinanceCorrection(current, db, book)
            check(state.rebuildEnabled && date in state.dates) { "此日期尚未获得云端重建权限" }
            check(db.getCashSettlement(date) == null && db.getProfitDistribution(date).isEmpty()) {
                "仍有本机有效结算或利润分配，请先核对"
            }
            val preview = get("android-rebuild-preview-v64" + query + "&date=" + date)
            sameScope()
            clean()
            check(preview.getInt("version") == 1 && preview.getString("book_id") == book.id &&
                preview.getString("date") == date && preview.getLong("expected_cursor") == db.getServerCursor()) {
                "云端数据已变化，请完整同步后再试"
            }
            val allocations = preview.getJSONArray("allocations")
            check(allocations.length() in 1..100)
            body = JSONObject().apply {
                put("protocol_version", 1)
                put("book_id", book.id)
                put("account", current.username)
                put("operation_id", java.util.UUID.randomUUID().toString())
                put("device_id", serverDeviceId(current))
                put("date", date)
                put("expected_cursor", preview.getLong("expected_cursor"))
                put("allocations", allocations)
            }
            check(prefs.edit().putString(key, body.toString()).commit()) { "无法保存原重建操作，已取消" }
            sameScope()
            clean()
            receipt = requestJson(current.baseUrl, "POST", base + "android-rebuild-v64", body, current.token) as JSONObject
        }
        sameScope()
        check(receipt.getString("feature") == "purchase_finance_rebuild_v64" &&
            receipt.getString("status") in setOf("committed", "already_committed") &&
            receipt.getString("book_id") == book.id && receipt.getString("date") == date &&
            receipt.getString("operation_id") == body.getString("operation_id") &&
            receipt.getLong("sync_cursor") > body.getLong("expected_cursor") &&
            receipt.getString("request_hash").matches(Regex("[0-9a-f]{64}"))) { "回执不符，保留原请求" }
        val changes = receipt.getJSONArray("changes")
        check(changes.length() in 1..500)
        val rows = (0 until changes.length()).map { changes.getJSONObject(it) }
        check(rows.count { it.getString("table_name") == "daily_cash_settlement" } == 1 &&
            rows.map { it.getString("table_name") to it.getString("sync_id") }.distinct().size == rows.size &&
            rows.all { it.getString("table_name") in V64FinanceCorrection.tables &&
                it.getString("operation") == "UPSERT" && it.getLong("row_version") == 1L &&
                it.getString("sync_id").isNotBlank() }) { "回执财务变更不符，保留原请求" }
        clean()
        syncCurrentBook(db, book)
        sameScope()
        check(db.getServerCursor() >= receipt.getLong("sync_cursor") &&
            rows.all { change ->
                val row = db.getSyncPayload(change.getString("table_name"), change.getString("sync_id"))
                row != null && row.optString("date") == date && row.optInt("deleted") == 0 &&
                    row.optLong("row_version") == change.getLong("row_version")
            } && db.getSyncConflicts().isEmpty()) { "云端已提交，等待完整同步回读；禁止重复重建" }
        check(prefs.edit().remove(key).commit()) { "回执已核对，但本机操作锁未清除，请重新核对" }
        return "已按原利润比例重新生成，云端及本机财务记录核对一致"
    }

    // A bounded upload lane for uncompleted purchase plans only. Keep the
    // existing session, finance guard, conflict handling and push receipts.
    private fun isPendingPurchaseSnapshot(snapshot: AppDatabase.SyncUploadSnapshot): Boolean {
        val p = snapshot.payload
        return PendingPurchasePriorityPolicy.eligible(snapshot.change.tableName, snapshot.change.operation,
            p.optInt("deleted", -1), p.optInt("status", -1),
            p.optString("plan_item_sync_id"), p.optString("purchase_order_sync_id"),
            p.optLong("completed_at", -1L), p.optDouble("actual_quantity", -1.0),
            p.optDouble("actual_amount", -1.0))
    }

    private fun pendingPurchasePriorityBatch(
        db: AppDatabase,
        blockedTables: Set<String>,
        allowedOperations: Set<Pair<String, String>>
    ): List<SyncChangeRecord> {
        val tables = PendingPurchasePriorityPolicy.tables.toSet()
        if (db.getPendingSyncChangeCount(tables) == 0 ||
            !PendingPurchasePriorityPolicy.canStart(allowedOperations, blockedTables,
                db.getPendingSyncChangeCount(PendingPurchasePriorityPolicy.dependencies),
                db.getSyncConflicts().map { it.tableName }.toSet())
        ) return emptyList()
        // Inspect DELETE as well as UPSERT, even when the regular queue would
        // filter an operation by permission. Never split a mixed lifecycle.
        val operations = tables.flatMap { listOf(it to "UPSERT", it to "DELETE") }.toSet()
        val candidates = db.getPendingSyncChangesExcludingTables(emptySet(), 101, operations)
        if (candidates.isEmpty() || candidates.size > 100) return emptyList()
        val snapshots = candidates.map { db.getSyncUploadSnapshot(it) ?: return emptyList() }
        if (snapshots.any { !isPendingPurchaseSnapshot(it) }) return emptyList()
        val table = PendingPurchasePriorityPolicy.nextTable(candidates.map { it.tableName }) ?: return emptyList()
        return candidates.filter { it.tableName == table }.take(50)
    }

    private fun independentPendingPlanBatch(
        db: AppDatabase, heldDates: Set<String>, blockedTables: Set<String>,
        allowedOperations: Set<Pair<String, String>>
    ): List<SyncChangeRecord> {
        val policy = SharedPurchaseIsolationPolicy
        if (heldDates.isEmpty() || blockedTables.any { it in policy.inspectedTables } ||
            policy.planTables.any { (it to "UPSERT") !in allowedOperations } ||
            db.getPendingSyncChangeCount(policy.masterTables) != 0 ||
            db.getManualSyncConflictCount() != 0) return emptyList()
        val operations = policy.inspectedTables.flatMap { listOf(it to "UPSERT",it to "DELETE") }.toSet()
        val pending = db.getPendingSyncChangesExcludingTables(emptySet(),101,operations)
        if (pending.size > 100) return emptyList()
        val snapshots = pending.map { db.getSyncUploadSnapshot(it) ?: return emptyList() }
        val rows = snapshots.map { s ->
            val c = s.change
            SharedPurchaseIsolationPolicy.Row(c.tableName,c.recordSyncId,
                db.sharedIsolationDate(c.tableName,c.recordSyncId),
                (c.tableName to c.operation) in allowedOperations && isPendingPurchaseSnapshot(s))
        }
        val safe = policy.select(rows,heldDates,
            db.getPendingSyncChangeCount(policy.masterTables) != 0,db.getManualSyncConflictCount() != 0)
        return safe.mapNotNull { r -> snapshots.singleOrNull {
            it.change.tableName==r.table && it.change.recordSyncId==r.id
        }?.change }
    }

    private data class MasterPlanIsolation(val detail: String, val candidates: List<SyncChangeRecord>)

    /** Known invalid master references are held by exact plan-item identity.
     * Only proven independent, still-pending plan writes enter this lane.
     * The original rejected rows, all ordinary pulls and formal writes stay held.
     */
    private fun masterPlanIsolation(db: AppDatabase, blockedTables: Set<String>,
                                    allowed: Set<Pair<String,String>>): MasterPlanIsolation? {
        val policy = PendingMasterIsolationPolicy
        val inspected = SharedPurchaseIsolationPolicy.inspectedTables
        if (db.getPendingSyncChangeCount(setOf("purchase_plan_item","purchase_collaboration")) == 0) return null
        val operations = inspected.flatMap { listOf(it to "UPSERT",it to "DELETE") }.toSet()
        val pending = db.getPendingSyncChangesExcludingTables(emptySet(),101,operations)
        val refs = pending.associate { c ->
            (c.tableName to c.recordSyncId) to db.pendingPlanMasterReference(c.tableName,c.recordSyncId)
        }
        val problems = refs.values.mapNotNull { it?.problem?.let { p -> "${it.date} $p" } }.distinct()
        if (problems.isEmpty()) return null
        val detail = "基础资料：" + problems.take(3).joinToString("；") +
            (if (problems.size > 3) " 等${problems.size}项" else "") +
            "，请修改商品或取消待采购；异常原记录保留"
        if (pending.size > 100 || blockedTables.any { it in inspected } ||
            db.getPendingSyncChangeCount(SharedPurchaseIsolationPolicy.masterTables) != 0 ||
            db.getSyncConflictCount() != 0) return MasterPlanIsolation(detail,emptyList())
        val snapshots = pending.map { db.getSyncUploadSnapshot(it) ?: return MasterPlanIsolation(detail,emptyList()) }
        val rows = snapshots.map { s ->
            val c = s.change
            val reference = refs[c.tableName to c.recordSyncId]
            PendingMasterIsolationPolicy.Row(c.tableName,c.recordSyncId,db.sharedIsolationDate(c.tableName,c.recordSyncId),
                reference?.group,reference?.problem != null,
                (c.tableName to c.operation) in allowed && isPendingPurchaseSnapshot(s) &&
                    (c.tableName == "purchase_plan" || reference != null))
        }
        val chosen = policy.select(rows)
        return MasterPlanIsolation(detail,chosen.mapNotNull { r -> snapshots.singleOrNull {
            it.change.tableName==r.table && it.change.recordSyncId==r.id
        }?.change })
    }

    /** Exact reference rejection only; read-only bounded scan, no partial apply. */
    private fun cloudPendingMasterProblem(current: CloudSession,db: AppDatabase,book: LedgerBook,
                                         error: CloudApiException,batch: List<SyncChangeRecord>): String? {
        if (error.statusCode != 409 ||
            !error.message.orEmpty().contains("新增业务不能引用已删除或停用的资料，请核对商品或营业位置") ||
            batch.isEmpty() || batch.any { it.tableName != "purchase_plan_item" || it.operation != "UPSERT" })
            return null
        return runCatching {
            val refs = batch.mapNotNull { db.pendingPlanMasterReference(it.tableName,it.recordSyncId) }
                .filter { it.fruitId > 0 && it.fruitSyncId.isNotBlank() && it.fruitVersion > 0 }
            if (refs.isEmpty()) return@runCatching null
            val ids = refs.map { it.fruitSyncId }.toSet()
            val latest = mutableMapOf<String,PullEvent>()
            var cursor = db.getServerCursor()
            var complete = false
            for (page in 0 until 4) {
                if (session() != current) return@runCatching null
                val pull = pullBatch(current,book,cursor)
                for (event in pull.events) {
                    if (event.tableName != "fruit" || event.syncId !in ids) continue
                    val prior = latest[event.syncId]
                    if (prior == null || prior.rowVersion < event.rowVersion) latest[event.syncId] = event
                }
                if (!pull.hasMore) { complete = true; break }
                if (pull.nextCursor <= cursor) return@runCatching null
                cursor = pull.nextCursor
            }
            if (!complete || session() != current) return@runCatching null
            val problems = refs.mapNotNull { ref ->
                val event = latest[ref.fruitSyncId] ?: return@mapNotNull null
                if (event.rowVersion <= ref.fruitVersion || event.payload.optLong("id",-1L) != ref.fruitId)
                    return@mapNotNull null
                val status = when {
                    event.operation == "DELETE" -> "已删除"
                    event.operation == "UPSERT" && event.payload.optInt("deleted",-1) == 1 -> "已删除"
                    event.operation == "UPSERT" && event.payload.optInt("deleted",-1) == 0 &&
                        event.payload.optInt("enabled",-1) == 0 -> "已停用"
                    else -> null
                } ?: return@mapNotNull null
                "${ref.date} ${ref.fruitName} 云端$status"
            }.distinct()
            if (problems.isEmpty()) null else "基础资料：" + problems.take(3).joinToString("；") +
                "，本机状态落后，请更换有效商品或取消待采购；未改动云端资料"
        }.getOrNull()
    }

    // The rejected link and existing order tombstone are retained as one
    // proof; each recovery is re-read before dispatch, never synthesized.
    private data class SharedDeleteProof(
        val reset: SyncChangeRecord,
        val order: SyncChangeRecord,
        val date: String
    ) {
        fun identity() = SharedRecoveryOrderPolicy.Identity(
            reset.recordSyncId, reset.rowVersion, order.recordSyncId, order.rowVersion, date)
    }

    private fun sharedDeletePrerequisites(
        current: CloudSession, db: AppDatabase, book: LedgerBook, rejected: List<SyncChangeRecord>,
        blockedTables: Set<String>, allowedOperations: Set<Pair<String, String>>
    ): List<SharedDeleteProof> {
        val deleteOperation = "purchase_order" to "DELETE"
        if (deleteOperation !in allowedOperations || "purchase_order" in blockedTables ||
            db.getManualSyncConflictCount() > 0) return emptyList()
        val pending = db.getPendingSyncChangesExcludingTables(blockedTables, 101, setOf(deleteOperation))
        if (pending.isEmpty() || pending.size > 100) return emptyList()
        val result = linkedMapOf<String, SharedDeleteProof>()
        // Do not infer identity from date, name, or amount. Older V85 servers
        // lack the read-only identity endpoint; leave the queue untouched.
        for (change in rejected.take(8)) {
            val snapshot = db.getSyncUploadSnapshot(change) ?: continue
            val p = snapshot.payload
            if (change.tableName != "purchase_collaboration" ||
                !SharedPurchaseCollisionPolicy.isReset(snapshot.change.operation,
                    p.optInt("deleted", -1), p.optString("purchase_order_sync_id"),
                    p.optLong("completed_at", -1L), p.optDouble("actual_quantity", -1.0),
                    p.optDouble("actual_amount", -1.0))) continue
            val day = db.sharedPurchaseResetDate(change.recordSyncId) ?: continue
            val scope = session()
            if (scope?.baseUrl != current.baseUrl || scope.username != current.username ||
                scope.token != current.token) return emptyList()
            val cloud = try {
                requestJson(current.baseUrl, "GET",
                    "/api/v1/purchase-collab/simple/delete-recovery/" + URLEncoder.encode(book.id,"UTF-8") +
                    "?collaboration_sync_id=" + URLEncoder.encode(change.recordSyncId,"UTF-8"),
                    null,current.token) as JSONObject
            } catch (_: Exception) { return emptyList() }
            if (!cloud.optBoolean("eligible") || cloud.optString("book_id") != book.id ||
                cloud.optString("collaboration_sync_id") != change.recordSyncId ||
                cloud.optString("purchase_date") != day ||
                !SharedPurchaseCollisionPolicy.nextVersion(cloud.optLong("collaboration_version",-1),
                    snapshot.change.rowVersion)) continue
            val sid = cloud.optString("order_sync_id")
            val local = pending.singleOrNull { it.recordSyncId == sid } ?: continue
            val deletion = db.getSyncUploadSnapshot(local) ?: continue
            val c = deletion.change
            if (SharedPurchaseCollisionPolicy.isCanonicalDelete(c.tableName,c.operation,
                    c.recordSyncId,deletion.payload.optInt("deleted",-1)) &&
                deletion.payload.optString("date") == day &&
                SharedPurchaseCollisionPolicy.nextVersion(cloud.optLong("order_version",-1),c.rowVersion))
                result.putIfAbsent(sid, SharedDeleteProof(snapshot.change, c, day))
        }
        return result.values.toList()
    }

    private data class AtomicPurchaseRound(val uploaded: Int, val held: Int, val more: Boolean)

    private fun atomicPurchaseCapability(current: CloudSession): Boolean {
        val result = try {
            requestJson(current.baseUrl,"GET","/api/v1/sync/purchase-order-atomic-v92/capabilities",
                null,current.token) as JSONObject
        } catch (e: CloudApiException) {
            if (e.statusCode == 404) return false
            throw e
        }
        if (!result.getBoolean("standalone_new_temporary")) return false
        check(result.getInt("version") == 1 && result.getInt("max_items") == AtomicPurchaseV92Policy.maxItems) {
            "原子采购接口契约变化，保留本机订单"
        }
        return true
    }

    /** Replay frozen originals before new work. A definite V92 rollback can
     * isolate one order; all other failures keep the journal and stop legacy
     * push, conflict resolution, pull, and financial admission.
     */
    private fun atomicPurchaseRound(
        current: CloudSession, db: AppDatabase, book: LedgerBook, cloudBook: CloudBookInfo,
        enabled: Boolean, attempted: MutableSet<String>, preferred: List<SyncChangeRecord> = emptyList()
    ): AtomicPurchaseRound {
        val policy = AtomicPurchaseV92Policy
        val device = serverDeviceId(current)
        val scope = SharedImportRecoveryPolicy.scope(current.baseUrl,current.username,device,cloudBook.id)
        val entries = atomicPurchaseJournal.read(book.id).toMutableList()
        var uploaded = 0
        if (entries.isNotEmpty()) {
            check(enabled && cloudBook.id == book.id && cloudBook.ownerUsername == current.username &&
                entries.all { it.scope == scope && it.request().getString("book_id") == cloudBook.id &&
                    it.request().getString("device_id") == device }) {
                "原子采购待核对，原账号、设备、账本或接口已变化；禁止普通同步"
            }
        }
        if (!enabled) return AtomicPurchaseRound(0,0,false)
        if (db.getSyncConflictCount() != 0) return AtomicPurchaseRound(0,entries.size,false)

        fun checkSession() {
            val live = session()
            check(live != null && live.baseUrl == current.baseUrl && live.username == current.username &&
                !closed && serverDeviceId(live) == device) { "原子采购账号或设备已变化，本机记录保留" }
        }
        fun finish(entry: AtomicPurchaseV92Journal.Entry) {
            // A confirmed journal survives a crash between response and local acknowledgement.
            db.acknowledgeAtomicPurchaseV92(entry.keys(),entry.localIds)
            uploaded += entry.localIds.size
            entries.removeAll { it.orderId == entry.orderId }
            atomicPurchaseJournal.write(book.id,entries)
            SharedPurchaseRefreshBus.publish(current,cloudBook.id)
        }
        fun send(entry: AtomicPurchaseV92Journal.Entry) {
            if (entry.confirmed) {
                finish(entry)
                return
            }
            checkSession()
            check(db.getSyncConflictCount() == 0) { "原子采购遇到人工冲突，原记录保留" }
            // Recommit before every POST: a failed disk commit must never be bypassed.
            atomicPurchaseJournal.write(book.id,entries)
            val response = try {
                requestJson(current.baseUrl,"POST","/api/v1/sync/purchase-order-atomic-v92",
                    entry.request(),current.token) as JSONObject
            } catch (e: CloudApiException) {
                // Only this exact rollback code is isolatable. In particular,
                // permission, other 409, or lost response may be ambiguous.
                if (e.statusCode == 409 && e.message == "V92_ATOMIC_ORDER_REJECTED") {
                    // Keep every original request, including a prior unknown outcome.
                    // Rotate exact refusals to the tail for fair subsequent retries.
                    entries.removeAll { it.orderId == entry.orderId }
                    entries += entry.copy(rejected=true)
                    atomicPurchaseJournal.write(book.id,entries)
                    return
                }
                throw e
            }
            val accepted = response.getJSONArray("accepted")
            val receipts = (0 until accepted.length()).map { i ->
                val r = accepted.getJSONObject(i)
                AtomicPurchaseV92Policy.Receipt(
                    AtomicPurchaseV92Policy.Key(r.getString("table_name"),r.getString("sync_id"),
                        policy.integer(r.get("row_version")) ?: error("原子采购回执版本异常")),
                    r.getString("status"))
            }
            check(policy.exactReceipt(entry.keys(),receipts,response.getJSONArray("conflicts").length())) {
                "原子采购整单回执未核对，保留原请求"
            }
            val confirmed = entry.copy(confirmed=true,rejected=false)
            val index = entries.indexOfFirst { it.orderId == entry.orderId }
            check(index >= 0)
            entries[index] = confirmed
            atomicPurchaseJournal.write(book.id,entries)
            finish(confirmed)
        }
        // Finish durable confirmations first without a network slot.
        for (e in entries.filter { it.confirmed }) finish(e)
        val existing = entries.filterNot { it.orderId in attempted }
        val retries = policy.retryIds(existing.filterNot { it.rejected }.map { it.orderId },
            existing.filter { it.rejected }.map { it.orderId }, policy.maxDispatches-attempted.size)
        for (id in retries) {
            val e = entries.single { it.orderId == id }
            if (attempted.add(id)) send(e)
        }
        val heads = db.getPendingSyncChangesExcludingTables(emptySet(),101,setOf("purchase_order" to "UPSERT"))
        val candidates = (preferred.mapNotNull { db.atomicPurchaseParentSyncId(it.tableName,it.recordSyncId) } +
            heads.map { it.recordSyncId }).distinct()
        var more = false
        for (sid in candidates) {
            if (sid in attempted || entries.any { it.orderId == sid }) continue
            val group = db.standaloneAtomicPurchaseSnapshot(sid,current.username) ?: continue
            if (group.any { !canPushChange(cloudBook,it.change) }) continue
            if (attempted.size >= policy.maxDispatches || entries.size >= 32) { more = true; break }
            checkSession()
            val changes = JSONArray(group.map { s ->
                JSONObject().put("table_name",s.change.tableName).put("sync_id",s.change.recordSyncId)
                    .put("row_version",s.change.rowVersion).put("operation",s.change.operation).put("payload",s.payload)
            })
            val body = JSONObject().put("book_id",cloudBook.id).put("device_id",device).put("changes",changes)
            val entry = AtomicPurchaseV92Journal.Entry(scope,body.toString(),group.flatMap { it.localChangeIds })
            check(entry.keys().size == entry.localIds.size)
            entries += entry
            attempted += sid
            send(entry)
        }
        return AtomicPurchaseRound(uploaded,entries.size,more)
    }

    @Synchronized
    fun syncCurrentBook(db: AppDatabase, book: LedgerBook): CloudSyncResult =
        syncCurrentBook(db, book, null)

    @Synchronized
    private fun syncCurrentBook(
        db: AppDatabase,
        book: LedgerBook,
        expectedAutoKey: AutoSyncBookKey?,
        purchasePriority: Boolean = false,
        scheduleSharedImport: Boolean = true,
        expectedRecoveryScope: String? = null
    ): CloudSyncResult {
        // Even an unsuccessful newer ordinary sync invalidates older admission.
        sharedImportAdmissions.remove(book.id)
        check(!V69ReadOnlyPolicy.isDedicated(book.name)) { "日期规则测试账本不允许旧版同步写入" }
        val syncStartedMs = android.os.SystemClock.elapsedRealtime()
        val changedTables = linkedSetOf<String>()
        val priorFinance = db.v64FinanceCorrection()
        val hadConflicts = db.getSyncConflictCount() > 0
        var fullRefresh = hadConflicts
        val current = requireSession()
        if (expectedRecoveryScope != null)
            check(importRecoveryScope(current, book.id) == expectedRecoveryScope) { "后台同步账号已切换" }
        if (expectedAutoKey != null) check(expectedAutoKey == AutoSyncBookKey(current.baseUrl, current.username, book.id)) {
            "自动同步账号或账本已切换，本机修改保留"
        }
        val verifiedSession = verifyLogin()
        if (current.systemRole != verifiedSession.systemRole) fullRefresh = true
        if (expectedAutoKey != null) check(session()?.let { AutoSyncBookKey(it.baseUrl, it.username, book.id) } == expectedAutoKey) {
            "自动同步账号已切换，本机修改保留"
        }
        registerDevice(current)

        val cloudBook =
            resolveCloudBook(
                current,
                book
            )

        check(!V69ReadOnlyPolicy.isDedicated(cloudBook.name)) { "云端已识别为日期规则测试账本，请重新打开；未提交旧版记录" }
        val permissionChanged =
            book.permission !=
                cloudBook.role ||
            book.permissionTemplate !=
                cloudBook.permissionTemplate ||
            book.permissions !=
                cloudBook.permissions

        ledgerManager
            .updateCloudMetadata(
                bookId =
                    cloudBook.id,
                name =
                    cloudBook.name,
                ownerUsername =
                    cloudBook.ownerUsername,
                permission =
                    cloudBook.role,
                permissionTemplate =
                    cloudBook.permissionTemplate,
                permissions =
                    cloudBook.permissions
            )

        if (permissionChanged) {
            db.setServerCursor(0L)
        }
        if (permissionChanged || book.name != cloudBook.name ||
            !book.cloudEnabled || book.cloudBookId != cloudBook.id) fullRefresh = true

        val canEdit =
            cloudBook.role ==
                "SUPERADMIN" ||
            cloudBook.role ==
                "OWNER" ||
            cloudBook.permissions.any {
                it in
                    BookPermissions
                        .editPermissions
            }

        if (canEdit) {
            db.prepareCloudIdRanges()
        }

        // V64 must be checked before either generic conflict resolution or push.
        if (cloudBook.role in setOf("OWNER", "SUPERADMIN") ||
            cloudBook.permissions.any { it in setOf("profit.view", "settlement.view", "report.view", "profit.edit", "settlement.edit") } ||
            db.v64FinanceCorrection().dates.isNotEmpty()) {
            db.requireV64FinanceSyncSafe(refreshV64FinanceCorrection(current, db, book))
        }

        // A pending atomic journal must be resolved before ordinary conflict
        // resolution, which can otherwise upload or overwrite individual rows.
        var uploadedCount = 0
        val atomicAttempted = linkedSetOf<String>()
        var atomicCapability: Boolean? = null
        fun atomicEnabled(): Boolean {
            if (!canEdit || cloudBook.id != book.id || cloudBook.ownerUsername != current.username ||
                cloudBook.role !in setOf("OWNER","SUPERADMIN")) return false
            atomicCapability?.let { return it }
            return atomicPurchaseCapability(current).also { atomicCapability = it }
        }
        fun partialAtomic(round: AtomicPurchaseRound): CloudSyncResult {
            val detail = if (round.held > 0)
                "原子采购：${round.held} 笔订单待核对，其他符合条件订单已独立处理；原记录保留，普通同步暂缓"
            else "原子采购：本轮达到处理上限，其余订单保留待同步"
            setTableSyncError(book.id,"purchase_order",detail)
            db.setLastCloudSync(db.getLastCloudSyncAt(),detail)
            if (round.held == 0 && round.more) scheduleAutoSync(book,purchasePriority=true)
            return CloudSyncResult(uploadedCount,0,db.getManualSyncConflictCount(),db.getServerCursor(),detail,null)
        }
        if (atomicPurchaseJournal.has(book.id)) {
            val round = atomicPurchaseRound(current,db,book,cloudBook,atomicEnabled(),atomicAttempted)
            uploadedCount += round.uploaded
            if (round.held > 0 || round.more) return partialAtomic(round)
        }
        if (getTableSyncError(book.id,"purchase_order").startsWith("原子采购："))
            clearTableSyncError(book.id,"purchase_order")

        // V1.4.7.62：普通版本冲突不再打断用户。按记录 updated_at 判定最新内容，
        // 时间相同再比较 row_version；仍相同则云端作为稳定仲裁。
        // 只有“批量删除保护”会保留为人工确认。
        db.markServerDeleteConflictsManual()
        autoResolveStoredConflicts(
            current = current,
            db = db,
            book = book,
            cloudBook = cloudBook
        )

        if (priorFinance != db.v64FinanceCorrection()) fullRefresh = true
        var conflictCount =
            db.getManualSyncConflictCount()
        val blockedTables = linkedSetOf<String>()
        var sharedCollisionDeferred = false
        var masterDeferredDetail: String? = null
        var isolationDatesKnown = true
        val heldSharedDates = linkedSetOf<String>()
        val allowedOperations = db.getSyncableTableNames().flatMap { table ->
            listOf("UPSERT", "DELETE").mapNotNull { operation ->
                val candidate = SyncChangeRecord(0L, table, "", operation, 0L, "", 0L)
                if (canPushChange(cloudBook, candidate)) table to operation else null
            }
        }.toSet()

        if (canEdit && conflictCount == 0) {
            val master = masterPlanIsolation(db,blockedTables,allowedOperations)
            if (master != null) {
                masterDeferredDetail = master.detail
                sharedCollisionDeferred = true
                setTableSyncError(book.id,"purchase_plan_item",master.detail)
                setTableSyncError(book.id,"purchase_collaboration",master.detail)
            } else {
                // Only remove our own stale local diagnostics. Other server errors
                // remain until their normal successful table acknowledgement.
                for (table in listOf("purchase_plan_item","purchase_collaboration")) {
                    if (getTableSyncError(book.id,table).startsWith("基础资料："))
                        clearTableSyncError(book.id,table)
                }
            }
            var priorityRounds = if (purchasePriority) 6 else 0
            val attemptedRecoveryLinks = linkedSetOf<String>()
            var recoveryRounds = 0
            var isolationBatches = 0
            var sharedDeleteRecovery = emptyList<SharedDeleteProof>()
            val attemptedRecoveryOrders = linkedSetOf<String>()
            var recoveryDispatches = 0
            while (true) {
                // Manual conflict protection still blocks all other writes.
                if (db.getManualSyncConflictCount() > 0) break
                val proof = sharedDeleteRecovery.firstOrNull()
                if (proof != null) sharedDeleteRecovery = sharedDeleteRecovery.drop(1)
                val isSharedDeleteRecovery = proof != null
                val masterPlanOnly = masterDeferredDetail != null
                val isolatedPlanOnly = sharedCollisionDeferred && !isSharedDeleteRecovery && !masterPlanOnly
                if ((isolatedPlanOnly || masterPlanOnly) && isolationBatches++ >= SharedPurchaseIsolationPolicy.maxIsolationBatches) break
                val recoveryBatch = if (proof == null) emptyList() else {
                    if (recoveryDispatches >= SharedRecoveryOrderPolicy.maxDispatches) {
                        sharedCollisionDeferred = true
                        isolationDatesKnown = false
                        setTableSyncError(book.id, "purchase_collaboration", SharedPurchaseCollisionPolicy.userMessage)
                        break
                    }
                    // Revalidate the exact original link and tombstone for
                    // EACH order. A stale proof cannot authorize another row.
                    val fresh = sharedDeletePrerequisites(current, db, book, listOf(proof.reset),
                        blockedTables, allowedOperations).singleOrNull()
                    if (!SharedRecoveryOrderPolicy.matches(proof.identity(), fresh?.identity())) {
                        sharedCollisionDeferred = true
                        isolationDatesKnown = false
                        setTableSyncError(book.id, "purchase_collaboration", SharedPurchaseCollisionPolicy.userMessage)
                        continue
                    }
                    if (!attemptedRecoveryOrders.add(proof.order.recordSyncId)) {
                        sharedCollisionDeferred = true
                        isolationDatesKnown = false
                        setTableSyncError(book.id, "purchase_collaboration", SharedPurchaseCollisionPolicy.userMessage)
                        continue
                    }
                    recoveryDispatches++
                    listOf(proof.order)
                }
                val priorityBatch = if (!masterPlanOnly && !isolatedPlanOnly && !isSharedDeleteRecovery && priorityRounds > 0) {
                    priorityRounds--
                    pendingPurchasePriorityBatch(db, blockedTables, allowedOperations)
                } else emptyList()
                val isPriorityBatch = priorityBatch.isNotEmpty()
                if (!isPriorityBatch) priorityRounds = 0
                val pending =
                    if (masterPlanOnly) {
                        masterPlanIsolation(db,blockedTables,allowedOperations)?.candidates.orEmpty()
                    } else if (isolatedPlanOnly) {
                        if (isolationDatesKnown) independentPendingPlanBatch(db,heldSharedDates,blockedTables,allowedOperations)
                        else emptyList()
                    } else if (isSharedDeleteRecovery) recoveryBatch
                    else if (isPriorityBatch) priorityBatch else db.getPendingSyncChangesExcludingTables(
                        excludedTables =
                            blockedTables,
                        limit = 100,
                        allowedOperations = allowedOperations
                    )

                if (pending.isEmpty()) {
                    break
                }

                val allowedPending =
                    pending.filter {
                        change ->
                        canPushChange(
                            cloudBook,
                            change
                        )
                    }

                if (
                    allowedPending.isEmpty()
                ) {
                    break
                }

                // Before legacy purchase writes, look for complete independent
                // orders (including other eligible orders beyond the current row).
                val tryAtomic = !masterPlanOnly && !isolatedPlanOnly && !isSharedDeleteRecovery &&
                    (allowedPending.any { it.tableName in AtomicPurchaseV92Policy.tables } ||
                        db.getPendingSyncChangeCount(setOf("purchase_order")) > 0) && atomicEnabled()
                if (tryAtomic) {
                    val round = atomicPurchaseRound(current,db,book,cloudBook,true,atomicAttempted,allowedPending)
                    uploadedCount += round.uploaded
                    if (round.held > 0 || round.more) return partialAtomic(round)
                    if (round.uploaded > 0) continue
                }

                // 同一业务表单独推送，避免新版业务表暂未被服务器接受时
                // 把采购、营业、结算等旧表的同步一起阻塞。
                val tableName =
                    allowedPending.first()
                        .tableName
                val tableBatch =
                    allowedPending
                        .takeWhile {
                            it.tableName ==
                                tableName
                        }
                        .take(50)

                val pushResult =
                    try {
                        pushBatch(
                            current,
                            db,
                            book,
                            tableBatch,
                            cloudBook,
                            pendingPlanOnly = isPriorityBatch,
                            sharedDeleteOnly = isSharedDeleteRecovery,
                            independentHeldDates = if (isolatedPlanOnly) heldSharedDates.toSet() else null,
                            masterPlanOnly = masterPlanOnly,
                            atomicUsername = current.username.takeIf { tryAtomic }
                        ).also {
                            if (!sharedCollisionDeferred) clearTableSyncError(
                                book.id,
                                tableName
                            )
                        }
                    } catch (
                        error: Throwable
                    ) {
                        if (!masterPlanOnly && !isolatedPlanOnly && !isSharedDeleteRecovery &&
                            error is CloudApiException && tableName == "purchase_plan_item") {
                            val cloudProblem = cloudPendingMasterProblem(current,db,book,error,tableBatch)
                            if (cloudProblem != null) {
                                masterDeferredDetail = cloudProblem
                                sharedCollisionDeferred = true
                                setTableSyncError(book.id,"purchase_plan_item",cloudProblem)
                                setTableSyncError(book.id,"purchase_collaboration",cloudProblem)
                                break
                            }
                        }
                        if (masterPlanOnly && error is CloudApiException && error.statusCode == 409) {
                            // Cloud-only identity differences cannot be safely attributed
                            // to another local group. Do not guess or bypass the server.
                            val detail = masterDeferredDetail.orEmpty() + "；另有云端校验拒绝，请核对"
                            masterDeferredDetail = detail
                            setTableSyncError(book.id,tableName,detail)
                            break
                        }
                        if (error is CloudApiException &&
                            SharedPurchaseCollisionPolicy.matches(error.statusCode, tableName, error.message.orEmpty())
                        ) {
                            if (isSharedDeleteRecovery) {
                                // This singleton request was explicitly rejected by
                                // the exact legacy shared-order guard. Keep its
                                // local queue intact; other independently proven
                                // tombstones may proceed, but no ordinary pull or
                                // financial writes are allowed this sync round.
                                sharedCollisionDeferred = true
                                isolationDatesKnown = false
                                priorityRounds = 0
                                val detail = SharedPurchaseCollisionPolicy.userMessage
                                setTableSyncError(book.id, tableName, detail)
                                db.setLastCloudSync(db.getLastCloudSyncAt(), detail)
                                continue
                            }
                            if (!isolatedPlanOnly &&
                                SharedPurchaseCollisionPolicy.canRecoverReset(error.statusCode,tableName,error.message.orEmpty())) {
                                while (recoveryRounds < 4 && sharedDeleteRecovery.isEmpty()) {
                                    val newRecoveryLinks = tableBatch.filter { it.recordSyncId !in attemptedRecoveryLinks }.take(8)
                                    if (newRecoveryLinks.isEmpty()) break
                                    recoveryRounds++
                                    attemptedRecoveryLinks += newRecoveryLinks.map { it.recordSyncId }
                                    sharedDeleteRecovery = sharedDeletePrerequisites(current,db,book,newRecoveryLinks,blockedTables,allowedOperations)
                                        .filter { it.order.recordSyncId !in attemptedRecoveryOrders }
                                }
                                if (sharedDeleteRecovery.isNotEmpty()) {
                                    priorityRounds = 0
                                    // The rejected link batch remains pending. Retry only existing
                                    // exact source-order tombstones via ordinary versioned push.
                                    continue
                                }
                            }
                            // Rejected rows are never acknowledged. Allow only clearly
                            // independent pending plan dates, not formal orders or finance.
                            val dates = tableBatch.map { db.sharedIsolationDate(it.tableName,it.recordSyncId) }
                            if (!SharedPurchaseIsolationPolicy.canIsolate(error.statusCode,tableName,error.message.orEmpty()) ||
                                dates.any { !SharedPurchaseIsolationPolicy.validDate(it) } ||
                                tableBatch.any { change ->
                                    val s = db.getSyncUploadSnapshot(change)
                                    s == null || !SharedPurchaseCollisionPolicy.isReset(s.change.operation,
                                        s.payload.optInt("deleted",-1),s.payload.optString("purchase_order_sync_id"),
                                        s.payload.optLong("completed_at",-1L),s.payload.optDouble("actual_quantity",-1.0),
                                        s.payload.optDouble("actual_amount",-1.0))
                                }) isolationDatesKnown = false
                            heldSharedDates += dates.filterNotNull()
                            sharedCollisionDeferred = true
                            priorityRounds = 0
                            val detail = SharedPurchaseCollisionPolicy.userMessage
                            setTableSyncError(book.id, tableName, detail)
                            db.setLastCloudSync(db.getLastCloudSyncAt(), detail)
                            continue
                        }
                        if (
                            isUnsupportedBusinessTableError(
                                error
                            )
                        ) {
                            blockedTables +=
                                tableName
                            setTableSyncError(
                                book.id,
                                tableName,
                                error.message
                                    ?: "服务器暂不支持该业务表"
                            )
                            continue
                        }
                        throw error
                    }

                if (
                    pushResult.acceptedLocalIds
                        .isNotEmpty()
                ) {
                    db.markSyncChangesUploaded(
                        pushResult
                            .acceptedLocalIds
                    )
                    uploadedCount +=
                        pushResult
                            .acceptedLocalIds
                            .size
                    if (tableName in PendingPurchasePriorityPolicy.tables)
                        SharedPurchaseRefreshBus.publish(current, cloudBook.id)
                }

                pushResult.conflicts
                    .forEach {
                        conflict ->
                        db.saveSyncConflict(
                            tableName =
                                conflict.tableName,
                            syncId =
                                conflict.syncId,
                            localVersion =
                                conflict.incomingVersion,
                            serverVersion =
                                conflict.serverVersion,
                            serverDeleted =
                                conflict.serverDeleted,
                            serverPayload =
                                conflict.serverPayload,
                            manualRequired = conflict.manualRequired || isSharedDeleteRecovery || isolatedPlanOnly
                        )
                    }

                if (
                    pushResult.conflicts.any { it.serverDeleted }
                ) {
                    db.markServerDeleteConflictsManual()
                }

                if (
                    pushResult.conflicts
                        .isNotEmpty()
                ) {
                    db.requireV64FinanceSyncSafe(refreshV64FinanceCorrection(current, db, book))
                    if (!isolatedPlanOnly && !masterPlanOnly) autoResolveStoredConflicts(
                        current = current,
                        db = db,
                        book = book,
                        cloudBook = cloudBook
                    )
                }

                conflictCount =
                    db.getManualSyncConflictCount()

                if (isSharedDeleteRecovery && pushResult.selectionChanged) {
                    sharedCollisionDeferred = true
                    isolationDatesKnown = false
                    setTableSyncError(book.id, tableName, SharedPurchaseCollisionPolicy.userMessage)
                    continue
                }
                if ((isolatedPlanOnly || masterPlanOnly) && pushResult.selectionChanged) break
                if (conflictCount > 0) {
                    break
                }

                if (
                    pushResult
                        .acceptedLocalIds
                        .isEmpty() &&
                    pushResult.conflicts
                        .isEmpty() && !pushResult.selectionChanged
                ) {
                    if (isSharedDeleteRecovery) {
                        // Empty/unknown acknowledgement is not a verified
                        // success. Do not send another order on this response.
                        sharedCollisionDeferred = true
                        isolationDatesKnown = false
                        setTableSyncError(book.id, tableName, SharedPurchaseCollisionPolicy.userMessage)
                        break
                    }
                    if (isPriorityBatch) {
                        priorityRounds = 0
                        continue
                    }
                    break
                }
            }
        }

        var downloadedCount = 0
        var cursor =
            db.getServerCursor()

        var storeDailyBackfill =
            StoreDailyBackfillResult()

        // Never advance the ordinary pull cursor across a retained financial
        // dependency chain. Existing queue and conflict protections stay intact.
        if (conflictCount == 0 && !sharedCollisionDeferred) {
            val needsStoreDailyBackfill =
                !isStoreDailyBackfillDone(
                    book.id
                )

            if (needsStoreDailyBackfill) {
                fullRefresh = true
                storeDailyBackfill =
                    backfillStoreDailyRecords(
                        session = current,
                        db = db,
                        book = book
                    )
                if (
                    storeDailyBackfill.unresolved ==
                    0
                ) {
                    markStoreDailyBackfillDone(
                        book.id
                    )
                }
            }

            val needsActivityBackfill =
                !isPurchaseActivityBackfillDone(
                    book.id
                )
            if (needsActivityBackfill) fullRefresh = true

            val pulled =
                pullAll(
                    session = current,
                    db = db,
                    book = book,
                    startCursor =
                        if (
                            needsActivityBackfill
                        ) {
                            0L
                        } else {
                            cursor
                        },
                    changedTables = changedTables
                )

            downloadedCount =
                pulled.first
            cursor =
                pulled.second

            if (
                needsActivityBackfill
            ) {
                markPurchaseActivityBackfillDone(
                    book.id
                )
            }

            conflictCount =
                db.getManualSyncConflictCount()
        }

        val now =
            System.currentTimeMillis()

        if (
            conflictCount ==
            0 && !sharedCollisionDeferred &&
            storeDailyBackfill.unresolved ==
            0
        ) {
            db.setLastCloudSync(
                now,
                ""
            )

            ledgerManager
                .updateCloudState(
                    bookId = book.id,
                    cloudBookId =
                        cloudBook.id,
                    enabled = true,
                    lastSyncAt = now
                )
        } else if (sharedCollisionDeferred) {
            db.setLastCloudSync(db.getLastCloudSyncAt(), masterDeferredDetail ?: SharedPurchaseCollisionPolicy.userMessage)
        } else if (
            storeDailyBackfill.unresolved >
            0
        ) {
            db.setLastCloudSync(
                db.getLastCloudSyncAt(),
                "营业历史校验仍有 ${storeDailyBackfill.unresolved} 条云端有效记录未恢复"
            )
        } else {
            db.setLastCloudSync(
                db.getLastCloudSyncAt(),
                "检测到 $conflictCount 条批量删除待确认"
            )
        }

        val pendingReadOnly =
            if (!canEdit) {
                db.getPendingSyncChanges(
                    1
                ).isNotEmpty()
            } else {
                false
            }

        val message =
            when {
                masterDeferredDetail != null ->
                    "部分同步：上传 ${uploadedCount} 条；$masterDeferredDetail；正式采购、库存、营业及结算写入保留本机。"

                sharedCollisionDeferred ->
                    "部分同步：上传 ${uploadedCount} 条；共享采购仍待核对，关联采购、库存、营业及结算写入保留本机。"

                conflictCount > 0 ->
                    "检测到 $conflictCount 条记录待人工确认；常规账本同步暂缓，未上传修改保留在本机"

                storeDailyBackfill.unresolved > 0 ->
                    "营业历史重新校验后仍有 ${storeDailyBackfill.unresolved} 条有效记录未恢复；不会标记为完整同步，下次继续重试"

                !canEdit &&
                    pendingReadOnly ->
                    "当前权限仅同步允许查看的数据；本机存在无权上传的修改"

                !canEdit ->
                    "权限同步完成：下载 $downloadedCount 条"

                blockedTables.isNotEmpty() ->
                    "同步完成：上传 $uploadedCount 条，下载 $downloadedCount 条；" +
                        "${blockedTables.size} 个业务表等待服务器支持"

                storeDailyBackfill.scanned > 0 ->
                    "同步完成：上传 $uploadedCount 条，下载 $downloadedCount 条；" +
                        "已重新校验 ${storeDailyBackfill.scanned} 条云端营业记录"

                else ->
                    "同步完成：上传 $uploadedCount 条，下载 $downloadedCount 条"
            }

        val ledgerElapsedMs = android.os.SystemClock.elapsedRealtime() - syncStartedMs
        android.util.Log.i("TianXianSync", "ledgerMs=$ledgerElapsedMs uploads=$uploadedCount downloads=$downloadedCount " +
            "conflicts=$conflictCount sharedDeferred=$sharedCollisionDeferred")
        // Customer receipts use an isolated, server-versioned API. Errors do
        // not masquerade as full success and never roll back ledger accounting.
        var customerSyncNote = ""
        var customerSyncConfirmed = false
        var referenceCopyNote = ""
        val canViewCustomer = cloudBook.role in setOf("OWNER", "SUPERADMIN") ||
            "stats.view" in cloudBook.permissions
        if (canViewCustomer && !sharedCollisionDeferred) {
            // This bridge can reconcile local overnight provenance even on an empty pull.
            // Treat it as a customer/business UI invalidation, not an inventory/plan change.
            changedTables += SyncRefreshPolicy.CUSTOMER_SOURCE
            val customer = runCatching {
                CustomerCloudBridge.sync(
                    context = appContext,
                    db = db,
                    bookId = book.id,
                    identity = current.baseUrl + "|" + current.username,
                    canWrite = cloudBook.role in setOf("OWNER", "SUPERADMIN") ||
                        cloudBook.permissions.any { it in setOf("basic.edit", "business.edit") },
                    request = { method, path, body ->
                        requestJson(
                            baseUrl = current.baseUrl,
                            method = method,
                            path = path,
                            body = body,
                            token = current.token
                        ) as JSONObject
                    }
                )
            }
            if (customer.isSuccess) {
                customerSyncConfirmed = true
                val count = customer.getOrThrow()
                customerSyncNote = "客流：上传 ${count.uploaded} 条，下载 ${count.downloaded} 条，耗时${count.elapsedMs / 1000}秒" +
                    (if (count.existingBatchMetadata > 0)
                        "；${count.existingBatchMetadata}份历史账单的批次统计沿用云端旧版本，新增交易照常同步"
                    else "")
                android.util.Log.i("TianXianSync",
                    "ledgerMs=$ledgerElapsedMs customerMs=${count.elapsedMs} " +
                        "customerPushBatches=${count.pushBatches} customerPullPages=${count.pullPages} " +
                        "existingBatchMetadata=${count.existingBatchMetadata}")
            } else {
                val problem = customer.exceptionOrNull()?.message.orEmpty()
                val status = if (problem.contains("404") ||
                    problem.contains("Not Found", ignoreCase = true)) {
                    "服务器尚未提供客流同步接口"
                } else problem.take(90).ifBlank { "暂时失败" }
                appContext.getSharedPreferences(
                    "customer_cloud_sync_status_v1",
                    Context.MODE_PRIVATE
                ).edit().putString("error_${book.id}", status).apply()
                customerSyncNote = "客流未同步：$status（本机数据仍保留）"
                // Generic business tables may have synced, but the whole
                // operation must not be labelled fully successful.
                db.setLastCloudSync(db.getLastCloudSyncAt(), customerSyncNote)
                android.util.Log.w("TianXianSync",
                    "Customer sync failed; ledgerMs=$ledgerElapsedMs", customer.exceptionOrNull())
            }
        }
        // Recover only after the existing native and customer readback has completed.
        // No financial request is ever replayed here.
        val adjacentNightNote = if(customerSyncConfirmed && conflictCount==0 &&
            blockedTables.isEmpty() && storeDailyBackfill.unresolved==0 &&
            db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0)
            recoverAdjacentNightReadback(current,book,db) else ""
        // Expose local prerequisites separately from authoritative per-source
        // status. Keep the established automatic safety admission unchanged.
        val referenceAutoScope=sharedBusinessSessionKey(current)?.let { it+"\n"+book.id }
        val referenceAutoBlock=when {
            cloudBook.role!="OWNER" || cloudBook.id!=book.id -> "当前账号不是接收账本所有者"
            sharedCollisionDeferred -> "关联共享采购冲突待核对"
            conflictCount>0 || db.getManualSyncConflictCount()>0 -> "本机同步冲突待处理"
            blockedTables.isNotEmpty() -> "部分业务表同步待完成"
            storeDailyBackfill.unresolved>0 -> "历史营业回填待完成"
            db.getPendingSyncChangeCount()>0 -> "本机待上传数据尚未同步"
            !customerSyncConfirmed -> "客流同步未完成，自动引用暂缓"
            else -> ""
        }
        if(scheduleSharedImport && referenceAutoScope!=null) {
            if(referenceAutoNotesV109.size>=128)referenceAutoNotesV109.clear()
            referenceAutoNotesV109[referenceAutoScope]=referenceAutoBlock
        }
        // V108: one server-side reconciliation wakeup within the existing ordinary
        // sync, after local uploads, ordinary downloads and customer sync succeeded.
        // Nothing is calculated or inserted into the local ledger by this request.
        if (scheduleSharedImport && customerSyncConfirmed && cloudBook.role == "OWNER" &&
            cloudBook.id == book.id && !sharedCollisionDeferred && conflictCount == 0 &&
            blockedTables.isEmpty() && storeDailyBackfill.unresolved == 0 &&
            db.getPendingSyncChangeCount() == 0 && db.getManualSyncConflictCount() == 0) {
            try {
                val report = dispatchBusinessReferenceV108(current, cloudBook.id)
                if(report==null && referenceAutoScope!=null)referenceAutoNotesV109[referenceAutoScope]="自动引用接口暂不可用或正在退避"
                if (report != null) {
                    val changed = report.getInt("changed_count")
                    val held = report.getInt("held_source_count") + report.getInt("held_target_count")
                    if (changed > 0) {
                        // Existing native sync event readback, not a separate posting
                        // table or local amount calculation. Do not pull over fresh edits.
                        check(db.getPendingSyncChangeCount() == 0 &&
                            db.getManualSyncConflictCount() == 0) { "本机新增修改保留，引用结果下次同步" }
                        val live = requireSession()
                        check(sharedBusinessSessionKey(live) == sharedBusinessSessionKey(current)) { "账号已切换" }
                        val pulled = pullAll(live, db, book, db.getServerCursor(), changedTables)
                        downloadedCount += pulled.first
                        cursor = pulled.second
                        conflictCount = db.getManualSyncConflictCount()
                        check(conflictCount == 0) { "引用结果需核对普通同步冲突" }
                    }
                    if (held > 0) referenceCopyNote = "共享营业部分待映射或核对（来源 ${report.getInt("held_source_count")}，位置 ${report.getInt("held_target_count")}）"
                }
            } catch (e: Exception) {
                referenceCopyNote = "共享营业引用未确认，下次正常同步重新核对"
                if(referenceAutoScope!=null)referenceAutoNotesV109[referenceAutoScope]=referenceCopyNote
                db.setLastCloudSync(db.getLastCloudSyncAt(), referenceCopyNote)
                android.util.Log.w("TianXianSync", "V108 reference reconciliation/readback incomplete", e)
            }
        }
        // Only a successful normal push/pull can admit auxiliary work. The
        // scan opens its own DB and does not hold the ordinary sync monitor.
        if (cloudBook.role == "OWNER" && !sharedCollisionDeferred && conflictCount == 0 && blockedTables.isEmpty() &&
            storeDailyBackfill.unresolved == 0 && db.getPendingSyncChangeCount() == 0 &&
            db.getManualSyncConflictCount() == 0) {
            enqueueSharedImport(book, current, cloudBook.id, db.getServerCursor(), scheduleSharedImport, expectedRecoveryScope)
        }
        return CloudSyncResult(
            uploaded =
                uploadedCount,
            downloaded =
                downloadedCount,
            conflicts =
                conflictCount,
            serverCursor =
                cursor,
            message = (listOf(message, customerSyncNote, referenceCopyNote) + adjacentNightNote).filter { it.isNotBlank() }.joinToString("；"),
            changedTables = if (fullRefresh || uploadedCount > 0 || conflictCount > 0 ||
                sharedCollisionDeferred || blockedTables.isNotEmpty() || priorFinance != db.v64FinanceCorrection()) null
                else changedTables.toSet()
        )
    }

    // UI receives only a narrow read/submit facade. No shared display cache may
    // write the native ledger. Ordinary push/pull remains the sole local writer.
    internal fun referenceNativeAccess(expected:CloudSession,book:LedgerBook,db:AppDatabase):SharedBusinessReferenceV109.NativeAccess =
        object:SharedBusinessReferenceV109.NativeAccess {
            override fun submit(body:JSONObject)=submitReferenceManualV109(expected,book,db,body)
            override fun cancel(body:JSONObject)=submitReferenceCancelV112(expected,book,db,body)
            override fun cancelled(day:String,proof:SharedBusinessReferenceV109.Cancellation)=
                confirmReferenceCancelledV112(expected,book,db,day,proof)
            override fun confirmed(day:String,receipt:SharedBusinessReferenceV109.Receipt)=
                confirmReferenceLocalV109(expected,book,db,day,receipt)
            override fun cachedConfirmed(day:String,receipt:SharedBusinessReferenceV109.Receipt)=
                confirmCachedReferenceV129(expected,book,db,day,receipt)
            override fun scheduleReadback()=scheduleReferenceReadbackV109(expected,book,db)
            override fun automaticBlock():String = if(referenceScopeMatchesV109(expected,book,db))
                referenceAutoNotesV109[sharedBusinessSessionKey(expected)+"\n"+book.id].orEmpty() else "账本身份待核对"
        }

    // Read-only cache scope does not grant network mutation authority.
    private fun cachedReferenceScopeV129(expected:CloudSession,book:LedgerBook,db:AppDatabase):Boolean {
        val live=session() ?: return false
        val actual=ledgerManager.getBook(book.id) ?: return false
        return !closed && sharedBusinessSessionKey(live)!=null &&
            sharedBusinessSessionKey(live)==sharedBusinessSessionKey(expected) &&
            book.permission=="OWNER" && actual.permission=="OWNER" &&
            actual.cloudEnabled && actual.cloudBookId==book.id &&
            book.cloudEnabled && book.cloudBookId==book.id && db.ledgerId==book.id
    }

    @Synchronized
    private fun confirmCachedReferenceV129(expected:CloudSession,book:LedgerBook,db:AppDatabase,
        day:String,receipt:SharedBusinessReferenceV109.Receipt):Boolean = runCatching {
        check(cachedReferenceScopeV129(expected,book,db))
        check(java.time.LocalDate.parse(day).toString()==day && day<=com.tianxian.fruit.ui.BusinessDayClock.currentDay())
        check(referenceOwnEditProtected(book.id,receipt.target))
        check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0)
        check(SharedBusinessReferenceV109.matchesLocal(day,receipt,db.getSyncPayload("store_daily_record",receipt.target)))
        check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0 &&
            SharedBusinessReferenceV109.matchesLocal(day,receipt,db.getSyncPayload("store_daily_record",receipt.target)))
        check(cachedReferenceScopeV129(expected,book,db))
        true
    }.getOrDefault(false)

    private fun referenceScopeMatchesV109(expected:CloudSession,book:LedgerBook,db:AppDatabase):Boolean {
        val live=session() ?: return false
        val actual=ledgerManager.getBook(book.id) ?: return false
        return !closed && sharedBusinessSessionKey(live)!=null &&
            sharedBusinessSessionKey(live)==sharedBusinessSessionKey(expected) &&
            sharedBusinessSessionUnexpired(live) && book.permission=="OWNER" &&
            actual.permission=="OWNER" && actual.cloudEnabled && actual.cloudBookId==book.id &&
            book.cloudEnabled && book.cloudBookId==book.id && db.ledgerId==book.id
    }

    private fun scheduleReferenceReadbackV109(expected:CloudSession,book:LedgerBook,db:AppDatabase) {
        if(!referenceScopeMatchesV109(expected,book,db))return
        val current=session() ?: return
        val actual=ledgerManager.getBook(book.id) ?: return
        val key=AutoSyncBookKey(current.baseUrl,current.username,book.id)
        synchronized(autoQueueLock) {
            if(closed || sharedBusinessSessionKey(session() ?: return)!=sharedBusinessSessionKey(expected))return
            autoQueue.offer(key,actual,android.os.SystemClock.elapsedRealtime(),purchasePriority=false)
            startAutoWorkerLocked()
        }
    }

    @Synchronized
    private fun submitReferenceManualV109(expected:CloudSession,book:LedgerBook,db:AppDatabase,body:JSONObject):JSONObject {
        check(referenceScopeMatchesV109(expected,book,db) &&
            body.getString("recipient")==book.id && body.getString("day")==com.tianxian.fruit.ui.BusinessDayClock.currentDay() &&
            body.getString("device_id")==sharedBusinessResetDeviceId(expected)) {"账本、设备或营业日已变化"}
        try {
            // Same monitor as the ordinary sync. Never use a cached admission.
            check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0) {
                "本机存在未上传数据或同步冲突，已请求原同步，请处理后重新引用"
            }
            check(referenceScopeMatchesV109(expected,book,db)) {"账号已切换"}
            return sharedBusinessResetRequest(expected,"POST","/reference-manual",body)
        } finally {
            // Also recover a possible committed response lost to a timeout.
            // No automatic replay of the mutation; refresh authoritative status.
            scheduleReferenceReadbackV109(expected,book,db)
        }
    }

    @Synchronized
    private fun submitReferenceCancelV112(expected:CloudSession,book:LedgerBook,db:AppDatabase,body:JSONObject):JSONObject {
        check(referenceScopeMatchesV109(expected,book,db) &&
            body.getString("recipient")==book.id && body.getString("day")==com.tianxian.fruit.ui.BusinessDayClock.currentDay() &&
            body.getString("device_id")==sharedBusinessResetDeviceId(expected)) {"账本、设备或营业日已变化"}
        try {
            check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0) {
                "本机存在未上传数据或同步冲突，请同步后重新核对"
            }
            check(referenceScopeMatchesV109(expected,book,db))
            return sharedBusinessResetRequest(expected,"POST","/reference-cancel",body)
        } finally { scheduleReferenceReadbackV109(expected,book,db) }
    }

    @Synchronized
    private fun confirmReferenceCancelledV112(expected:CloudSession,book:LedgerBook,db:AppDatabase,
        day:String,proof:SharedBusinessReferenceV109.Cancellation):Boolean = runCatching {
        check(referenceScopeMatchesV109(expected,book,db) && day==com.tianxian.fruit.ui.BusinessDayClock.currentDay())
        repeat(2) {
            check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0)
            check(SharedBusinessReferenceV109.matchesCancellationLocal(day,proof,db.getSyncPayload("store_daily_record",proof.target)))
        }
        check(referenceScopeMatchesV109(expected,book,db))
        true
    }.getOrDefault(false)

    @Synchronized
    private fun confirmReferenceLocalV109(expected:CloudSession,book:LedgerBook,db:AppDatabase,
        day:String,receipt:SharedBusinessReferenceV109.Receipt):Boolean = runCatching {
        check(referenceScopeMatchesV109(expected,book,db))
        check(day==com.tianxian.fruit.ui.BusinessDayClock.currentDay())
        check(referenceOwnEditProtected(book.id,receipt.target))
        check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0)
        check(SharedBusinessReferenceV109.matchesLocal(day,receipt,db.getSyncPayload("store_daily_record",receipt.target)))
        // Recheck the native row and queue after reading; never certify a new local edit.
        check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0 &&
            SharedBusinessReferenceV109.matchesLocal(day,receipt,db.getSyncPayload("store_daily_record",receipt.target)))
        check(referenceScopeMatchesV109(expected,book,db))
        true
    }.getOrDefault(false)

    private fun referenceFenceKey(bookId:String)="records:"+bookId

    // Thread-safe SharedPreferences read; never wait on the network sync monitor from UI.
    internal fun referenceOwnEditProtected(bookId:String,recordId:String?):Boolean =
        recordId!=null && referenceEditorPrefs.getStringSet(referenceFenceKey(bookId),emptySet()).orEmpty().contains(recordId)

    @Synchronized
    private fun rememberReferenceFences(bookId:String,protectedIds:Set<String>) {
        if(protectedIds.isEmpty())return
        val key=referenceFenceKey(bookId)
        val prior=referenceEditorPrefs.getStringSet(key,emptySet()).orEmpty().toSet()
        if(!prior.containsAll(protectedIds)) check(referenceEditorPrefs.edit().putStringSet(key,prior+protectedIds).commit()) {
            "共享营业编辑保护未可靠保存，暂缓营业同步"
        }
    }

    @Synchronized
    internal fun clearOrdinaryReferenceFence(db:AppDatabase,bookId:String,recordId:String,version:Long):Boolean {
        val local=db.getSyncPayload("store_daily_record",recordId) ?: return false
        if(local.optLong("row_version",-1L)!=version || db.getPendingSyncChangeCount(setOf("store_daily_record"))!=0 ||
            db.getManualSyncConflictCount()!=0)return false
        val key=referenceFenceKey(bookId)
        val prior=referenceEditorPrefs.getStringSet(key,emptySet()).orEmpty().toSet()
        return recordId !in prior || referenceEditorPrefs.edit().putStringSet(key,prior-recordId).commit()
    }

    internal fun previewReferenceOwn(expected:CloudSession,book:LedgerBook,day:String,recordId:String):SharedBusinessOwnEditorV108.Preview {
        check(book.permission=="OWNER" && book.cloudEnabled && book.cloudBookId==book.id) {"仅账本所有者可核对引用营业"}
        val scope=SharedBusinessOwnEditorV108.Scope(book.id,day,recordId,sharedBusinessResetDeviceId(expected))
        val raw=sharedBusinessResetRequest(expected,"POST","/reference-own-preview",scope.body())
        return SharedBusinessOwnEditorV108.parse(raw,scope)
    }

    @Synchronized
    internal fun commitReferenceOwn(expected:CloudSession,book:LedgerBook,db:AppDatabase,
        proof:SharedBusinessOwnEditorV108.Preview,action:String,form:SharedBusinessOwnEditorV108.Form?):String {
        check(book.permission=="OWNER" && book.cloudEnabled && book.cloudBookId==book.id &&
            proof.scope.book==book.id && proof.scope.device==sharedBusinessResetDeviceId(expected) &&
            proof.scope.day==com.tianxian.fruit.ui.BusinessDayClock.currentDay() &&
            referenceOwnEditProtected(book.id,proof.scope.record)) {"引用营业身份已变化，请重新核对"}
        val local=db.getSyncPayload("store_daily_record",proof.scope.record)
        check(local?.optLong("row_version",-1L)==proof.version &&
            db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0) {"本机存在新修改或未同步营业，请先同步"}
        val raw=sharedBusinessResetRequest(expected,"POST","/reference-own-commit",proof.commit(action,form))
        return SharedBusinessOwnEditorV108.result(raw,proof.scope)
    }

    @Synchronized
    internal fun previewReferenceNight(expected:CloudSession,book:LedgerBook,db:AppDatabase,
        day:String,recordId:String,partner:String):SharedBusinessOwnNightV108.Preview {
        check(book.permission=="OWNER" && book.cloudEnabled && book.cloudBookId==book.id &&
            referenceOwnEditProtected(book.id,recordId)) {"仅账本所有者可修改已引用营业的本人凌晨收款"}
        val scope=SharedBusinessOwnNightV108.Scope(SharedBusinessOwnEditorV108.Scope(
            book.id,day,recordId,sharedBusinessResetDeviceId(expected)),partner)
        check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0) {"请先完成本机营业同步"}
        val p=SharedBusinessOwnNightV108.parse(sharedBusinessResetRequest(expected,"POST",
            "/reference-own-night-preview",scope.body()),scope)
        check(db.getSyncPayload("store_daily_record",recordId)?.optLong("row_version",-1L)==p.version) {
            "本机营业版本未同步，请先同步"
        }
        return p
    }

    @Synchronized
    internal fun commitReferenceNight(expected:CloudSession,book:LedgerBook,db:AppDatabase,
        proof:SharedBusinessOwnNightV108.Preview,value:SharedBusinessOwnNightV108.Value):String {
        val s=proof.scope.native
        check(book.permission=="OWNER" && book.cloudEnabled && book.cloudBookId==book.id &&
            s.book==book.id && s.device==sharedBusinessResetDeviceId(expected) &&
            referenceOwnEditProtected(book.id,s.record)) {"引用营业身份已变化"}
        check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0 &&
            db.getSyncPayload("store_daily_record",s.record)?.optLong("row_version",-1L)==proof.version) {
            "本机营业已变化，请同步后重新核对"
        }
        // Server checks operating-day window, customer revisions and native proof.
        // Never write local customer snapshots or substitute aggregate receipts here.
        val raw=sharedBusinessResetRequest(expected,"POST","/reference-own-night-commit",proof.commit(value))
        return SharedBusinessOwnNightV108.result(raw,proof.scope)
    }

    private fun adjacentReadbackKey(expected:CloudSession,bookId:String,day:String):String? =
        sharedBusinessSessionKey(expected)?.let { identity ->
            MessageDigest.getInstance("SHA-256").digest((identity+"\\n"+bookId+"\\n"+day).toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }

    internal fun adjacentNightReadbackStatus(book:LedgerBook,day:String):String {
        val current=session() ?: return ""
        val key=adjacentReadbackKey(current,book.id,day) ?: return ""
        if(book.permission!="OWNER" || !book.cloudEnabled || book.cloudBookId!=book.id)return ""
        val status=adjacentReadbackPrefs.getString(key+"_status","").orEmpty()
        if(adjacentReadbackPrefs.getString(key,null)!=null &&
            day<java.time.LocalDate.parse(com.tianxian.fruit.ui.BusinessDayClock.currentDay()).minusDays(1).toString())
            return "凌晨联动核对时段已结束，请查看两日营业历史"
        return status
    }

    private fun recoverAdjacentNightReadback(current:CloudSession,book:LedgerBook,db:AppDatabase):String {
        val operating=com.tianxian.fruit.ui.BusinessDayClock.currentDay()
        val calendar=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).toString()
        val day=java.time.LocalDate.parse(operating).minusDays(1).toString()
        val key=adjacentReadbackKey(current,book.id,day) ?: return ""
        val saved=adjacentReadbackPrefs.getString(key,null) ?: return ""
        if(!referenceScopeMatchesV109(current,book,db))return ""
        val status=try {
            val pending=JSONObject(saved)
            check(pending.getString("day")==day) {"凌晨联动标记日期异常"}
            if(!SharedBusinessAdjacentNightV110.isAdjacentDay(day,operating,calendar)) {
                // No requests after the permitted server window. Keep the unresolved marker.
                "凌晨联动核对时段已结束，请查看两日营业历史"
            } else {
                val partner=pending.getString("partner")
                val preview=previewReferenceAdjacentNight(current,book,db,day,pending.getString("record"),partner)
                val localId= db.getCustomerCollectorPartnerIds()[partner] ?: error("本机收款人尚未同步")
                val storage=com.tianxian.fruit.ui.OvernightReceiptDraftStore(appContext,book.id)
                val matches=storage.snapshots().filter { it.calendarDate==preview.calendarDay && it.partnerId==localId }
                check(matches.size<=1) {"本机凌晨凭据重复"}
                val snapshot=matches.singleOrNull()
                val revision=db.readableDatabase.rawQuery(
                    "SELECT remote_revision FROM customer_cloud_ack WHERE kind='OVERNIGHT' AND entity_key=?",
                    arrayOf(preview.calendarDay+"|"+partner)).use { if(it.moveToFirst())it.getLong(0) else 0L }
                check(SharedBusinessAdjacentNightV110.matchesLocalMorning(preview,revision,
                    snapshot?.let { listOf(it.amount("WECHAT"),it.amount("ALIPAY"),it.amount("CASH")) })) {
                    "本机凌晨凭据尚未完整回读"
                }
                requireAdjacentVersions(db,preview)
                check(referenceScopeMatchesV109(current,book,db)) {"账号或账本已变化"}
                val desired=SharedBusinessAdjacentNightV110.fingerprint(preview.following)==pending.getString("value_hash")
                // This proves current server/local state, not causal success of an unknown request.
                val result=if(desired) "" else "已同步服务器凌晨当前值，与上次输入不同；如需修改请重新打开"
                check(adjacentReadbackPrefs.edit().remove(key).putString(key+"_status",result).commit()) {"保存核对状态失败"}
                return result
            }
        } catch(e:Exception) {
            "凌晨联动结果待同步核对："+(e.message?.take(80) ?: "网络或凭据异常")
        }
        adjacentReadbackPrefs.edit().putString(key+"_status",status).apply()
        return status
    }

    // V110 adjacent managed-own corrections never fall back to V108 single-day writes.
    private fun requireAdjacentVersions(db:AppDatabase, proof:SharedBusinessAdjacentNightV110.Preview) {
        check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0 &&
            proof.days.all { d ->
                db.getSyncPayload("store_daily_record",d.record)?.optLong("row_version",-1L)==d.version
            }) {"相邻营业记录尚未同步，请完成同步后重试"}
    }

    @Synchronized
    internal fun previewReferenceAdjacentNight(expected:CloudSession,book:LedgerBook,db:AppDatabase,
        day:String,recordId:String,partner:String):SharedBusinessAdjacentNightV110.Preview {
        check(referenceScopeMatchesV109(expected,book,db) &&
            referenceOwnEditProtected(book.id,recordId)) {"仅账本所有者可修改已引用营业的本人凌晨收款"}
        check(db.getPendingSyncChangeCount()==0 && db.getManualSyncConflictCount()==0) {"请先完成本机营业同步"}
        val scope=SharedBusinessOwnNightV108.Scope(SharedBusinessOwnEditorV108.Scope(
            book.id,day,recordId,sharedBusinessResetDeviceId(expected)),partner)
        val proof=SharedBusinessAdjacentNightV110.parse(sharedBusinessResetRequest(expected,"POST",
            SharedBusinessAdjacentNightV110.PREVIEW,scope.body()),scope)
        requireAdjacentVersions(db,proof)
        return proof
    }

    @Synchronized
    internal fun commitReferenceAdjacentNight(expected:CloudSession,book:LedgerBook,db:AppDatabase,
        proof:SharedBusinessAdjacentNightV110.Preview,value:SharedBusinessOwnNightV108.Value):String {
        val s=proof.scope.native
        check(referenceScopeMatchesV109(expected,book,db) &&
            s.book==book.id && s.device==sharedBusinessResetDeviceId(expected) &&
            referenceOwnEditProtected(book.id,s.record)) {"引用营业身份已变化"}
        val key=checkNotNull(adjacentReadbackKey(expected,book.id,s.day))
        try {
            requireAdjacentVersions(db,proof)
            check(adjacentReadbackPrefs.getString(key,null)==null) {"上次凌晨联动结果待同步核对"}
            val body=proof.commit(value)
            val marker=JSONObject().put("day",s.day).put("record",s.record)
                .put("partner",proof.scope.partner).put("value_hash",SharedBusinessAdjacentNightV110.fingerprint(value))
            // Persist before the network write so process death cannot trigger a blind replay.
            check(adjacentReadbackPrefs.edit().putString(key,marker.toString())
                .putString(key+"_status","凌晨联动待同步核对").commit()) {"保存本机核对标记失败"}
            val raw=sharedBusinessResetRequest(expected,"POST",SharedBusinessAdjacentNightV110.COMMIT,body)
            return SharedBusinessAdjacentNightV110.result(raw,proof,value)
        } finally {
            // A successful response and a lost response have the same readback path.
            scheduleReferenceReadbackV109(expected,book,db)
        }
    }

    private fun dispatchBusinessReferenceV108(expected: CloudSession, bookId: String): JSONObject? {
        val live = requireSession()
        val identity = sharedBusinessSessionKey(live) ?: return null
        if (closed || sharedBusinessSessionKey(expected) != identity || !sharedBusinessSessionUnexpired(live)) return null
        val scope = identity + "\\n" + bookId
        val now = android.os.SystemClock.elapsedRealtime()
        if ((referenceDispatchCooldown[scope] ?: 0L) > now) return null
        val day = com.tianxian.fruit.ui.BusinessDayClock.currentDay()
        val device = sharedBusinessResetDeviceId(live)
        val raw = try {
            sharedBusinessResetRequest(live, "POST", "/reference-reconcile", JSONObject()
                .put("recipient", bookId).put("day", day).put("day_clock", "0500").put("device_id", device))
        } catch (e: CloudApiException) {
            if (e.statusCode in setOf(404, 405)) {
                if (referenceDispatchCooldown.size >= 64) referenceDispatchCooldown.clear()
                referenceDispatchCooldown[scope] = now + 600_000L
                return null
            }
            throw e
        }
        check(raw.getInt("protocol") == 1 && raw.getString("recipient_book_id") == bookId &&
            raw.getString("business_day") == day)
        check(listOf("changed_count", "unchanged_count", "held_source_count", "held_target_count").all { raw.getInt(it) >= 0 })
        referenceDispatchCooldown.remove(scope)
        return raw
    }

    private fun enqueueSharedImport(book: LedgerBook, current: CloudSession, cloudBookId: String,
        admittedCursor: Long, schedule: Boolean, expectedScope: String?) {
        // Called from the synchronized ordinary sync only.
        val live = session() ?: return
        val scope = importRecoveryScope(live, book.id)
        if (closed || live != current || (expectedScope != null && scope != expectedScope)) return
        sharedImportAdmissions[book.id] = SharedImportAdmission(book.id, cloudBookId, current, admittedCursor, scope)
        if (!schedule) return
        // APPEND only on a new in-process admission chain, including the race
        // where the preceding Worker is about to report completion. Repeated
        // ordinary syncs during a pending chain use KEEP, not new work chains.
        val first = sharedImportScheduled.add(scope)
        try {
            SharedImportRecoveryWorker.enqueue(appContext, book.id, scope, first)
        } catch (e: Exception) {
            if (first) sharedImportScheduled.remove(scope)
            android.util.Log.w("TianXianSync", "Shared import wakeup could not be scheduled", e)
        }
    }

    private fun recoveryBook(bookId: String): LedgerBook? =
        ledgerManager.getBook(bookId)?.takeIf {
            it.permission == "OWNER" && it.cloudEnabled && it.cloudBookId == bookId &&
                !V69ReadOnlyPolicy.isDedicated(it.name)
        }

    private fun openRecoveryDb(book: LedgerBook) = AppDatabase(appContext,
        dbFileName = book.databaseName, ledgerId = book.id, ledgerName = book.name,
        deviceId = ledgerManager.deviceId, deviceName = ledgerManager.deviceName, seedDefaults = false)

    private fun recoveryScopeActive(bookId: String, scope: String): Boolean =
        !closed && session()?.let { importRecoveryScope(it, bookId) == scope } == true

    /** Worker starts from a fresh ordinary admission after process death.
     * Read-only network scanning is outside the ordinary monitor. Every
     * financial POST rechecks the process-local admission under that monitor. */
    internal fun runSharedImportRecovery(bookId: String, scope: String, attempt: Int,
        stopped: () -> Boolean): SharedImportRecoveryPolicy.Decision {
        val retry = SharedImportRecoveryPolicy.Decision.RETRY
        val done = SharedImportRecoveryPolicy.Decision.DONE
        val exhausted = SharedImportRecoveryPolicy.Decision.EXHAUSTED
        fun finishLocked(decision: SharedImportRecoveryPolicy.Decision): SharedImportRecoveryPolicy.Decision {
            if (decision != retry) {
                sharedImportScheduled.remove(scope)
                if (sharedImportAdmissions[bookId]?.scope == scope) sharedImportAdmissions.remove(bookId)
            }
            return decision
        }
        fun retryLocked(): SharedImportRecoveryPolicy.Decision =
            finishLocked(if (SharedImportRecoveryPolicy.canRetry(attempt)) retry else exhausted)
        val admission = try {
            synchronized(this) {
                if (!recoveryScopeActive(bookId, scope) || recoveryBook(bookId) == null)
                    return finishLocked(done)
                if (stopped()) return retryLocked()
                sharedImportScheduled.add(scope)
                val live = session() ?: return finishLocked(done)
                val old = sharedImportAdmissions[bookId]
                if (old == null || old.scope != scope || old.session != live) {
                    val book = recoveryBook(bookId) ?: return finishLocked(done)
                    val local = openRecoveryDb(book)
                    try {
                        val result = syncCurrentBook(local, book, AutoSyncBookKey(live.baseUrl, live.username, bookId),
                            purchasePriority = true, scheduleSharedImport = false, expectedRecoveryScope = scope)
                        runCatching { autoSyncListener?.invoke(bookId, result.changedTables) }
                    } finally { local.close() }
                }
                // Conflicts, unsupported tables and revoked permission do not
                // grant admission. Stop until a new normal sync resolves them.
                sharedImportAdmissions[bookId]?.takeIf { it.scope == scope }
                    ?: return finishLocked(done)
            }
        } catch (e: Exception) {
            android.util.Log.w("TianXianSync", "Shared import recovery sync deferred", e)
            return synchronized(this) {
                if (!recoveryScopeActive(bookId, scope) ||
                    (e is CloudApiException && e.statusCode in setOf(401,403,404,410,422))) finishLocked(done)
                else retryLocked()
            }
        }
        val outcome = try {
            val book = synchronized(this) { recoveryBook(bookId) }
                ?: return synchronized(this) { finishLocked(done) }
            val local = openRecoveryDb(book)
            try {
                fun active(): Boolean = synchronized(this) {
                    !stopped() && recoveryScopeActive(bookId, scope) &&
                        sharedImportAdmissions[bookId] === admission &&
                        session() == admission.session && recoveryBook(bookId)?.cloudBookId == admission.cloudBookId
                }
                fun clean(): Boolean = active() && local.getServerCursor() == admission.cursor &&
                    local.getPendingSyncChangeCount() == 0 && local.getManualSyncConflictCount() == 0
                if (!clean()) SharedPurchaseImportBridge.Outcome.RETRY
                else SharedPurchaseImportBridge.run(appContext, local, admission.session,
                    admission.cloudBookId, serverDeviceId(admission.session), active = { clean() },
                    write = { operation ->
                        synchronized(this@CloudSyncManager) {
                            if (!clean()) null else operation()
                        }
                    })
            } finally { local.close() }
        } catch (e: Exception) {
            android.util.Log.w("TianXianSync", "Shared import recovery deferred", e)
            SharedPurchaseImportBridge.Outcome.RETRY
        }
        return synchronized(this) {
            if (!recoveryScopeActive(bookId, scope) || recoveryBook(bookId) == null)
                return@synchronized finishLocked(done)
            if (sharedImportAdmissions[bookId] !== admission)
                return@synchronized retryLocked()
            when (outcome) {
                SharedPurchaseImportBridge.Outcome.NONE ->
                    if (stopped()) retryLocked() else finishLocked(done)
                SharedPurchaseImportBridge.Outcome.MORE_WORK -> retryLocked()
                SharedPurchaseImportBridge.Outcome.RETRY -> {
                    sharedImportAdmissions.remove(bookId)
                    retryLocked()
                }
                SharedPurchaseImportBridge.Outcome.IMPORTED,
                SharedPurchaseImportBridge.Outcome.NEEDS_READBACK -> {
                    sharedImportAdmissions.remove(bookId)
                    val readback = outcome == SharedPurchaseImportBridge.Outcome.IMPORTED ||
                        sharedImportReadbackLimiter.allow(bookId, android.os.SystemClock.elapsedRealtime())
                    if (readback) {
                        SharedPurchaseRefreshBus.publish(admission.session, admission.cloudBookId)
                        recoveryBook(bookId)?.let { scheduleAutoSync(it, purchasePriority = true) }
                    }
                    retryLocked()
                }
            }
        }
    }

    private fun resolveCloudBook(
        session: CloudSession,
        book: LedgerBook
    ): CloudBookInfo {
        val cloudBooks = listCloudBooks()
        val existing = cloudBooks.firstOrNull { it.id == book.id }
        if (existing != null) return existing

        if (book.cloudEnabled || book.cloudBookId.isNotBlank() || book.permission != "OWNER") {
            ledgerManager.markCloudAccessRevoked(book.id)
            throw CloudApiException(403, "该账本的云端访问权限已被移除；本机副本仍保留为只读查看")
        }

        val ownedCloudBooks = cloudBooks.filter {
            it.ownerUsername.equals(session.username, ignoreCase = true)
        }
        if (book.isDefault && ownedCloudBooks.isNotEmpty()) {
            throw CloudApiException(409, "该账号云端已经有 ${ownedCloudBooks.size} 个自有账本。为防止换手机自动生成重复“我的账本”，本机默认账本不会自动上传；请先下载已有云端账本，或在账本管理中手动创建独立云端账本。")
        }
        return createCloudBook(session, book)
    }

    fun createIndependentCloudBook(
        book: LedgerBook
    ): CloudBookInfo {
        val current =
            requireSession()

        verifyLogin()
        registerDevice(current)

        val existing =
            listCloudBooks()
                .firstOrNull {
                    it.id == book.id
                }

        if (existing != null) {
            return existing
        }

        if (
            book.cloudBookId
                .isNotBlank() &&
            !hasOwnerLevelCloudAccess(
                book.permission
            )
        ) {
            throw CloudApiException(
                403,
                "只有账本所有者或系统管理员可以重新创建该云端账本"
            )
        }

        val created =
            createCloudBook(
                current,
                book
            )

        ledgerManager
            .updateCloudMetadata(
                created.id,
                created.name,
                created.ownerUsername,
                created.role,
                created.permissionTemplate,
                created.permissions
            )

        return created
    }

    private fun createCloudBook(session: CloudSession, book: LedgerBook): CloudBookInfo {
        val item = requestJson(
            baseUrl=session.baseUrl, method="POST", path="/api/v1/books",
            body=JSONObject().apply { put("id",book.id); put("name",book.name) }, token=session.token
        ) as JSONObject
        return parseCloudBook(item)
    }

    private fun pullAll(
        session: CloudSession,
        db: AppDatabase,
        book: LedgerBook,
        startCursor: Long,
        changedTables: MutableSet<String>? = null
    ): Pair<Int, Long> {
        var count = 0
        var cursor =
            startCursor

        // 远端批量删除先缓冲；只有确认本次同步最终仍会删除 2 条及以上
        // 本机有效业务数据时，才进入人工保护。普通更新和单条删除无感同步。
        val pendingRemoteDeletes =
            linkedMapOf<String, PullEvent>()

        do {
            val pull =
                pullBatch(
                    session,
                    book,
                    cursor,
                    referenceBootstrap=count==0
                )

            // A correction may race with the preceding status fetch. Read
            // authenticated identities again before applying any finance delete.
            if (pull.events.any { it.tableName in V64FinanceCorrection.tables && it.operation == "DELETE" }) {
                db.requireV64FinanceSyncSafe(refreshV64FinanceCorrection(session, db, book))
            }
            pull.events.forEach {
                event ->
                if (!SyncTablePolicy.isLocalOnly(event.tableName)) changedTables?.add(event.tableName)
                if (event.operation == "DELETE" && event.tableName in V64FinanceCorrection.tables &&
                    db.applyV64FinanceTombstone(event.tableName, event.syncId, event.rowVersion, event.payload, event.modifiedBy)) {
                    pendingRemoteDeletes.remove(event.tableName + "|" + event.syncId)
                    return@forEach
                }
                if (SyncTablePolicy.isLocalOnly(event.tableName)) {
                    // Old server rows may still exist from earlier app versions.
                    // Advance the cursor but do not let derived/cache data
                    // overwrite this device's local calculation.
                    return@forEach
                }

                val key =
                    event.tableName +
                        "|" +
                        event.syncId

                if (
                    event.operation ==
                    "DELETE" &&
                    remoteDeleteWouldRemoveActiveLocal(
                        db,
                        event
                    )
                ) {
                    pendingRemoteDeletes[key] =
                        event
                } else {
                    // 同一条记录后续若又出现恢复/更新事件，旧删除不再需要保护。
                    pendingRemoteDeletes.remove(
                        key
                    )
                    db.applyRemoteSyncEvent(
                        tableName =
                            event.tableName,
                        syncId =
                            event.syncId,
                        rowVersion =
                            event.rowVersion,
                        operation =
                            event.operation,
                        payload =
                            event.payload,
                        modifiedBy =
                            event.modifiedBy
                    )
                }
            }

            // A prior fence is cleared only after an exact ordinary native row is applied.
            pull.referenceOrdinary.forEach { (sid,version) ->
                if(referenceOwnEditProtected(book.id,sid)) clearOrdinaryReferenceFence(db,book.id,sid,version)
            }
            count +=
                pull.events.size

            cursor =
                pull.nextCursor
        } while (pull.hasMore)

        val finalDeletes =
            pendingRemoteDeletes.values
                .filter {
                    remoteDeleteWouldRemoveActiveLocal(
                        db,
                        it
                    )
                }

        if (SyncDeletePolicy.requiresConfirmation(finalDeletes.map {
                db.getDeleteBusinessKey(it.tableName, it.syncId, it.payload)
            })) {
            finalDeletes.forEach { event ->
                val localPayload =
                    db.getSyncPayload(
                        event.tableName,
                        event.syncId
                    )
                        ?: JSONObject()

                db.saveSyncConflict(
                    tableName =
                        event.tableName,
                    syncId =
                        event.syncId,
                    localVersion =
                        localPayload.optLong(
                            "row_version",
                            1L
                        ),
                    serverVersion =
                        event.rowVersion,
                    serverDeleted = true,
                    serverPayload =
                        event.payload,
                    manualRequired = true
                )
            }
        } else {
            finalDeletes.forEach { event ->
                db.applyRemoteSyncEvent(
                    tableName =
                        event.tableName,
                    syncId =
                        event.syncId,
                    rowVersion =
                        event.rowVersion,
                    operation =
                        event.operation,
                    payload =
                        event.payload,
                    modifiedBy =
                        event.modifiedBy
                )
            }
        }

        db.setServerCursor(
            cursor
        )

        // V1.4.7.59: source rows and old settlement snapshots can arrive in
        // different cloud-event order. Reconcile after the complete pull so an
        // obsolete, not-yet-paid cash settlement cannot survive silently.
        if (db.invalidateStaleUnsettledCashSettlements() > 0) {
            changedTables?.add("daily_cash_settlement")
        }

        return count to cursor
    }

    private data class StoreDailyBackfillEvent(
        val event: PullEvent,
        val sequence: Long
    )

    private data class StoreDailyBackfillResult(
        val scanned: Int = 0,
        val active: Int = 0,
        val unresolved: Int = 0
    )

    private fun storeDailyLogicalKey(
        event: PullEvent
    ): String =
        StoreDailyRecoveryPolicy
            .logicalKey(
                date =
                    event.payload
                        .optString(
                            "date",
                            ""
                        ),
                storeName =
                    event.payload
                        .optString(
                            "store_name",
                            ""
                        ),
                storeSyncId =
                    event.payload
                        .optString(
                            "store_sync_id",
                            ""
                        ),
                syncId =
                    event.syncId
            )

    private fun newerStoreDailyBackfillEvent(
        current: StoreDailyBackfillEvent?,
        candidate: StoreDailyBackfillEvent
    ): StoreDailyBackfillEvent {
        if (current == null) {
            return candidate
        }

        val currentUpdatedAt =
            current.event.payload
                .optLong(
                    "updated_at",
                    0L
                )
        val candidateUpdatedAt =
            candidate.event.payload
                .optLong(
                    "updated_at",
                    0L
                )

        return if (
            StoreDailyRecoveryPolicy
                .preferCandidate(
                    currentOperation =
                        current.event.operation,
                    currentUpdatedAt =
                        currentUpdatedAt,
                    currentSequence =
                        current.sequence,
                    candidateOperation =
                        candidate.event.operation,
                    candidateUpdatedAt =
                        candidateUpdatedAt,
                    candidateSequence =
                        candidate.sequence
                )
        ) {
            candidate
        } else {
            current
        }
    }

    private fun backfillStoreDailyRecords(
        session: CloudSession,
        db: AppDatabase,
        book: LedgerBook
    ): StoreDailyBackfillResult {
        var cursor = 0L
        var sequence = 0L
        val ordinaryReferenceVersions=linkedMapOf<String,Long>()
        val latestBySyncId =
            linkedMapOf<
                String,
                StoreDailyBackfillEvent
            >()

        do {
            val pull =
                pullBatch(
                    session = session,
                    book = book,
                    since = cursor
                )

            ordinaryReferenceVersions.putAll(pull.referenceOrdinary)
            pull.events
                .filter {
                    it.tableName ==
                        "store_daily_record"
                }
                .forEach {
                    event ->
                    sequence += 1L
                    latestBySyncId[
                        event.syncId
                    ] =
                        StoreDailyBackfillEvent(
                            event = event,
                            sequence = sequence
                        )
                }

            cursor =
                pull.nextCursor
        } while (pull.hasMore)

        val latestByLogicalKey =
            linkedMapOf<
                String,
                StoreDailyBackfillEvent
            >()

        latestBySyncId
            .values
            .forEach {
                indexed ->
                val key =
                    storeDailyLogicalKey(
                        indexed.event
                    )
                latestByLogicalKey[
                    key
                ] =
                    newerStoreDailyBackfillEvent(
                        current =
                            latestByLogicalKey[
                                key
                            ],
                        candidate =
                            indexed
                    )
            }

        var active = 0
        var unresolved = 0

        latestByLogicalKey
            .values
            .sortedBy {
                it.sequence
            }
            .forEach {
                indexed ->
                val event =
                    indexed.event

                db.applyRemoteStoreDailyBackfillEvent(
                    syncId =
                        event.syncId,
                    rowVersion =
                        event.rowVersion,
                    operation =
                        event.operation,
                    payload =
                        event.payload,
                    modifiedBy =
                        event.modifiedBy
                )

                if(ordinaryReferenceVersions[event.syncId]==event.rowVersion && referenceOwnEditProtected(book.id,event.syncId)) {
                    clearOrdinaryReferenceFence(db,book.id,event.syncId,event.rowVersion)
                }
                if (
                    event.operation !=
                    "DELETE"
                ) {
                    active += 1
                    if (
                        !db.hasActiveStoreDailyForRemotePayload(
                            syncId =
                                event.syncId,
                            payload =
                                event.payload
                        )
                    ) {
                        unresolved += 1
                    }
                }
            }

        return StoreDailyBackfillResult(
            scanned =
                latestByLogicalKey.size,
            active = active,
            unresolved = unresolved
        )
    }

    private fun remoteDeleteWouldRemoveActiveLocal(
        db: AppDatabase,
        event: PullEvent
    ): Boolean {
        val local =
            db.getSyncPayload(
                event.tableName,
                event.syncId
            ) ?: return false

        if (
            local.optInt(
                "deleted",
                0
            ) == 1
        ) {
            return false
        }

        val localVersion =
            local.optLong(
                "row_version",
                0L
            )

        return event.rowVersion >
            localVersion
    }

    private fun storeDailyBackfillKey(
        bookId: String
    ): String =
        KEY_STORE_DAILY_BACKFILL_PREFIX +
            bookId

    private fun isStoreDailyBackfillDone(
        bookId: String
    ): Boolean =
        prefs.getBoolean(
            storeDailyBackfillKey(
                bookId
            ),
            false
        )

    private fun markStoreDailyBackfillDone(
        bookId: String
    ) {
        prefs.edit()
            .putBoolean(
                storeDailyBackfillKey(
                    bookId
                ),
                true
            )
            .apply()
    }

    private fun purchaseActivityBackfillKey(
        bookId: String
    ): String =
        KEY_PURCHASE_ACTIVITY_BACKFILL_PREFIX +
            bookId

    private fun isPurchaseActivityBackfillDone(
        bookId: String
    ): Boolean =
        prefs.getBoolean(
            purchaseActivityBackfillKey(
                bookId
            ),
            false
        )

    private fun markPurchaseActivityBackfillDone(
        bookId: String
    ) {
        prefs.edit()
            .putBoolean(
                purchaseActivityBackfillKey(
                    bookId
                ),
                true
            )
            .apply()
    }

    /** Serialize remote cancellation with normal push/pull. Never modify
     * local financial rows optimistically; the next ordinary pull applies events.
     */
    @Synchronized
    internal fun cancelCompletedSharedPurchase(
        db: AppDatabase, current: CloudSession, viewer: String,
        row: SimpleSharedPurchaseClient.DailyRow, date: String,
        preview: SimpleSharedPurchaseClient.CompletedPreview, action: String
    ) {
        check(session()==current && !closed) { "当前登录已变化" }
        check(!atomicPurchaseJournal.has(db.ledgerId)) { "有原子采购待核对，请先同步" }
        check(db.getPendingSyncChangeCount()==0 && db.getSyncConflictCount()==0) { "本账本有待同步记录，请先同步" }
        check(db.getServerCursor()==preview.targetCursor) { "本账本云端数据已变化，请先同步再操作" }
        check(SimplePurchaseJournal(appContext).forCurrentAccount(current).isEmpty()) { "仍有共享采购待同步，请先核对" }
        SimpleSharedPurchaseClient(current).cancelCompleted(row,date,viewer,serverDeviceId(current),preview,action)
    }

    /** V95 edit uses the same local clean-state and session fences as cancellation.
     * Only authoritative ordinary pull can change the local mirror. */
    @Synchronized
    internal fun editCompletedSharedPurchase(
        db: AppDatabase, current: CloudSession, viewer: String,
        row: SimpleSharedPurchaseClient.DailyRow, date: String,
        preview: SimpleSharedPurchaseClient.CompletedPreview, quantity: String, amount: String
    ) {
        check(session()==current && !closed) { "当前登录已变化" }
        check(!atomicPurchaseJournal.has(db.ledgerId)) { "有原子采购待核对，请先同步" }
        check(db.getPendingSyncChangeCount()==0 && db.getSyncConflictCount()==0) { "本账本有待同步记录，请先同步" }
        check(db.getServerCursor()==preview.targetCursor) { "本账本云端数据已变化，请先同步再操作" }
        check(SimplePurchaseJournal(appContext).forCurrentAccount(current).isEmpty()) { "仍有共享采购待同步，请先核对" }
        val api=SimpleSharedPurchaseClient(current)
        check(api.capabilities().completedEdit) { "服务器尚未开放共享采购修改" }
        api.editCompleted(row,date,viewer,serverDeviceId(current),preview,quantity,amount)
    }

    /** Reuse this account's registered cloud device identity for scoped buys. */
    internal fun simplePurchaseDeviceId(): String? =
        session()?.let { serverDeviceId(it) }

    private fun serverDeviceId(
        session: CloudSession
    ): String =
        serverDeviceId(session.username)

    private fun serverDeviceId(
        username: String
    ): String {
        val source =
            ledgerManager.deviceId +
                "|" +
                username
                    .trim()
                    .lowercase()

        val digest =
            MessageDigest
                .getInstance(
                    "SHA-256"
                )
                .digest(
                    source.toByteArray(
                        Charsets.UTF_8
                    )
                )

        return digest.joinToString(
            separator = ""
        ) {
            byte ->
            "%02x".format(
                byte.toInt() and 0xff
            )
        }
    }

    private fun registerDevice(
        session: CloudSession
    ) {
        requestJson(
            baseUrl =
                session.baseUrl,
            method = "POST",
            path =
                "/api/v1/devices/register",
            body =
                JSONObject().apply {
                    put(
                        "device_id",
                        serverDeviceId(
                            session
                        )
                    )
                    put(
                        "name",
                        ledgerManager.deviceName
                    )
                    put(
                        "platform",
                        "android"
                    )
                    put(
                        "app_version",
                        APP_VERSION
                    )
                },
            token = session.token
        )
    }

    private data class ServerConflictInfo(
        val tableName: String,
        val syncId: String,
        val incomingVersion: Long,
        val serverVersion: Long,
        val serverDeleted: Boolean,
        val serverPayload: JSONObject,
        val manualRequired: Boolean = false
    )

    // Only an exact, same-identity protected-master 409 may enter the existing
    // conflict review. No fake cloud row for alias or new downstream changes.
    private fun lifecycleConflict(error: CloudApiException, sent: List<SyncChangeRecord>): ServerConflictInfo? {
        if (error.statusCode != 409) return null
        return runCatching {
            val d = JSONObject(error.message.orEmpty())
            val table = d.getString("table_name")
            val id = d.getString("sync_id")
            val incoming = d.getLong("incoming_version")
            val server = d.getLong("server_version")
            if (!MasterLifecycleConflictPolicy.matches(d.optString("code"), table, id, incoming, server,
                    sent.any { it.tableName == table && it.recordSyncId == id && it.rowVersion == incoming })) {
                return@runCatching null
            }
            ServerConflictInfo(table, id, incoming, server, d.getBoolean("server_deleted"),
                d.getJSONObject("server_payload"), manualRequired = true)
        }.getOrNull()
    }

    private data class PushBatchResult(
        val acceptedLocalIds:
            List<Long>,
        val conflicts: List<ServerConflictInfo>,
        val selectionChanged: Boolean = false
    )

    /** Read-only evidence lookup. Do not advance the normal pull cursor or apply any event here.
     * A proof confirms the business write only. The owner must review the current sharing state. */
    private fun proveInitialBusinessWrite(session:CloudSession,book:LedgerBook,
        request:JSONObject,proofCursor:Long):Boolean {
        val identity=sharedBusinessSessionKey(session) ?: return false
        check(request.getString("book_id")==book.id && request.getString("device_id")==sharedBusinessResetDeviceId(session))
        var cursor=proofCursor
        val encoded=URLEncoder.encode(book.id,"UTF-8")
        repeat(12) {
            check(sharedBusinessSessionKey(requireSession())==identity)
            val page=requestJson(session.baseUrl,"GET","/api/v1/sync/pull?book_id=$encoded&since=$cursor&limit=500",null,session.token) as JSONObject
            check(page.getString("book_id")==book.id && sharedBusinessSessionKey(requireSession())==identity)
            val events=page.getJSONArray("events")
            check(events.length()<=500)
            var last=cursor
            for(i in 0 until events.length()) {
                val e=events.getJSONObject(i)
                val eventCursor=e.getLong("cursor")
                check(eventCursor>last)
                last=eventCursor
                if(InitialBusinessShareUploadPolicy.exactEvent(request,e.getString("table_name"),
                    e.getString("sync_id"),e.getLong("row_version"),e.getString("operation"),
                    e.getJSONObject("payload"),e.getString("modified_by_device_id"))) return true
            }
            if(!page.getBoolean("has_more")) return false
            check(last>cursor && page.getLong("next_cursor")==last)
            cursor=last
        }
        return false
    }

    private fun pushBatch(
        session: CloudSession,
        db: AppDatabase,
        book: LedgerBook,
        pending: List<SyncChangeRecord>,
        cloudBook: CloudBookInfo,
        pendingPlanOnly: Boolean = false,
        sharedDeleteOnly: Boolean = false,
        independentHeldDates: Set<String>? = null,
        masterPlanOnly: Boolean = false,
        atomicUsername: String? = null
    ): PushBatchResult {
        check(!atomicPurchaseJournal.has(book.id)) { "原子采购回执未确认，禁止普通分表上传" }
        val changes = JSONArray()
        val candidates = pending.map { change ->
            db.getSyncUploadSnapshot(change)
                ?: throw IllegalStateException("待同步记录不存在：${change.tableName}")
        }.filter { canPushChange(cloudBook, it.change) }
        val initialIndex=candidates.indexOfFirst { s -> s.change.tableName=="store_daily_record" && db.initialBusinessShare(s.change.recordSyncId)!=null }
        if(initialIndex==0) {
            check(book.permission=="OWNER" && cloudBook.id==book.id && book.cloudBookId==book.id) { "初始共享账本权限变化，原请求保留" }
            val s=candidates.first()
            val identity=sharedBusinessSessionKey(session) ?: throw CloudApiException(401,"初始共享身份需重新核对")
            val actual=requireSession()
            check(sharedBusinessSessionKey(actual)==identity) { "初始共享账号已切换" }
            val device=sharedBusinessResetDeviceId(session)
            val intent=db.sealInitialBusinessShare(s,book.id,identity,device)
                ?: return PushBatchResult(emptyList(),emptyList(),selectionChanged=true)
            val request=JSONObject(requireNotNull(intent.request))
            // No ordinary UPSERT fallback. A never-sent deletion can only upload its sealed tombstone.
            val path=InitialBusinessShareUploadPolicy.route(request,intent.recordId,intent.choice.enabled)
            val safeToReplay=InitialBusinessShareUploadPolicy.mayReplay(s.change.operation=="DELETE",
                path==InitialBusinessShareUploadPolicy.ATOMIC_PATH,intent.choice.enabled)
            var recovered=false
            if(!safeToReplay) {
                // An enabled request may have committed before a local deletion. Never replay it.
                recovered=proveInitialBusinessWrite(session,book,request,intent.proofCursor)
                check(recovered) { "已删除营业的初始共享结果未知，未找到确切回执，禁止重放开启共享" }
            } else {
                try {
                    val result=requestJson(session.baseUrl,"POST",path,request,session.token) as JSONObject
                    check(InitialBusinessShareUploadPolicy.exactReceipt(request,result)) { "初始共享回执未确认，保留原请求" }
                } catch(error:CloudApiException) {
                    if(error.statusCode!=409 || !proveInitialBusinessWrite(session,book,request,intent.proofCursor)) throw error
                    recovered=true
                }
            }
            check(sharedBusinessSessionKey(requireSession())==identity) { "账号已切换，初始共享原请求仍保留" }
            // Recovered event acknowledges only the original business, never asserts the current share flag.
            db.finishInitialBusinessShare(intent,review=recovered)
            return PushBatchResult(intent.localIds,emptyList(),selectionChanged=candidates.size!=1)
        }
        // Preserve queue order. Unmarked records before a marked row may use ordinary upload.
        val snapshots=if(initialIndex>0) candidates.take(initialIndex) else candidates
        if (snapshots.isEmpty()) return PushBatchResult(emptyList(), emptyList(), selectionChanged = true)
        // Recheck actual membership at the legacy dispatch boundary. A newly
        // complete order must be reconsidered in the atomic selection loop.
        if (atomicUsername != null && snapshots.any { s ->
                db.atomicPurchaseParentSyncId(s.change.tableName,s.change.recordSyncId)?.let { sid ->
                    db.standaloneAtomicPurchaseSnapshot(sid,atomicUsername) != null
                } == true
            }) return PushBatchResult(emptyList(),emptyList(),selectionChanged=true)
        // The UI can edit a plan between queue selection and snapshot creation.
        // Fall back to the original queue rather than priority-send a completion.
        if (pendingPlanOnly && (snapshots.size != pending.size ||
            snapshots.any { !isPendingPurchaseSnapshot(it) } ||
            db.getPendingSyncChangeCount(PendingPurchasePriorityPolicy.dependencies) > 0 ||
            db.getManualSyncConflictCount() > 0)
        ) return PushBatchResult(emptyList(), emptyList(), selectionChanged = true)

        if (independentHeldDates != null) {
            val allowed = SharedPurchaseIsolationPolicy.planTables.mapNotNull { table ->
                val candidate = SyncChangeRecord(0L,table,"","UPSERT",0L,"",0L)
                if (canPushChange(cloudBook,candidate)) table to "UPSERT" else null
            }.toSet()
            val rechecked = independentPendingPlanBatch(db,independentHeldDates,emptySet(),allowed)
            val identities = rechecked.map { Triple(it.tableName,it.recordSyncId,it.rowVersion) }.toSet()
            if (snapshots.size != pending.size || snapshots.any { s ->
                val c = s.change
                !isPendingPurchaseSnapshot(s) ||
                    Triple(c.tableName,c.recordSyncId,c.rowVersion) !in identities ||
                    pending.none { it.recordSyncId == c.recordSyncId && it.rowVersion == c.rowVersion }
            }) return PushBatchResult(emptyList(),emptyList(),selectionChanged = true)
        }

        if (masterPlanOnly) {
            val allowed = PendingMasterIsolationPolicy.planTables.mapNotNull { table ->
                val candidate = SyncChangeRecord(0L,table,"","UPSERT",0L,"",0L)
                if (canPushChange(cloudBook,candidate)) table to "UPSERT" else null
            }.toSet()
            val current = masterPlanIsolation(db,emptySet(),allowed)?.candidates.orEmpty()
            val exact = current.map { Triple(it.tableName,it.recordSyncId,it.rowVersion) }.toSet()
            if (snapshots.size != pending.size || snapshots.any { s ->
                val c = s.change
                !isPendingPurchaseSnapshot(s) ||
                    Triple(c.tableName,c.recordSyncId,c.rowVersion) !in exact ||
                    pending.none { it.tableName==c.tableName && it.recordSyncId==c.recordSyncId && it.rowVersion==c.rowVersion }
            }) return PushBatchResult(emptyList(),emptyList(),selectionChanged=true)
        }

        // Recheck the latest snapshot; a concurrent local undo must never
        // turn this narrowly scoped recovery into an UPSERT or another deletion.
        if (sharedDeleteOnly && (pending.size != 1 || snapshots.size != pending.size ||
            snapshots.any { s ->
                val c = s.change
                !SharedPurchaseCollisionPolicy.isCanonicalDelete(c.tableName, c.operation,
                    c.recordSyncId, s.payload.optInt("deleted", -1)) ||
                    pending.none { it.recordSyncId == c.recordSyncId && it.rowVersion == c.rowVersion }
            } || db.getManualSyncConflictCount() > 0))
            return PushBatchResult(emptyList(), emptyList(), selectionChanged = true)

        snapshots.forEach { snapshot ->
            val change = snapshot.change
            val payload = snapshot.payload

            changes.put(
                JSONObject().apply {
                    put(
                        "table_name",
                        change.tableName
                    )
                    put(
                        "sync_id",
                        change.recordSyncId
                    )
                    put(
                        "row_version",
                        change.rowVersion
                    )
                    put(
                        "operation",
                        change.operation
                    )
                    put(
                        "payload",
                        payload
                    )
                }
            )
        }

        val response = try {
            requestJson(
                baseUrl =
                    session.baseUrl,
                method = "POST",
                path =
                    "/api/v1/sync/push",
                body =
                    JSONObject().apply {
                        put(
                            "book_id",
                            book.id
                        )
                        put(
                            "device_id",
                            serverDeviceId(
                                session
                            )
                        )
                        put(
                            "changes",
                            changes
                        )
                    },
                token = session.token
            ) as JSONObject
        } catch (error: CloudApiException) {
            val protected = lifecycleConflict(error, snapshots.map { it.change }) ?: throw error
            // HTTP 409 rolls back the entire server batch. Acknowledge NONE.
            return PushBatchResult(emptyList(), listOf(protected))
        }

        val acceptedArray =
            response.getJSONArray(
                "accepted"
            )

        val acceptedKeys =
            mutableSetOf<String>()

        for (
            i in 0 until
                acceptedArray.length()
        ) {
            val item =
                acceptedArray
                    .getJSONObject(i)

            acceptedKeys +=
                changeKey(
                    item.getString(
                        "table_name"
                    ),
                    item.getString(
                        "sync_id"
                    ),
                    item.getLong(
                        "row_version"
                    )
                )
        }

        val acceptedLocalIds = snapshots.filter { snapshot ->
            val change = snapshot.change
            changeKey(change.tableName, change.recordSyncId, change.rowVersion) in acceptedKeys
        }.flatMap { it.localChangeIds }

        val conflictArray =
            response.getJSONArray(
                "conflicts"
            )

        val conflicts =
            buildList {
                for (
                    i in 0 until
                        conflictArray.length()
                ) {
                    val item =
                        conflictArray
                            .getJSONObject(i)

                    add(
                        ServerConflictInfo(
                            tableName =
                                item.getString(
                                    "table_name"
                                ),
                            syncId =
                                item.getString(
                                    "sync_id"
                                ),
                            incomingVersion =
                                item.getLong(
                                    "incoming_version"
                                ),
                            serverVersion =
                                item.getLong(
                                    "server_version"
                                ),
                            serverDeleted =
                                item.optBoolean(
                                    "server_deleted",
                                    false
                                ),
                            serverPayload =
                                item.optJSONObject(
                                    "server_payload"
                                )
                                    ?: JSONObject()
                        )
                    )
                }
            }

        return PushBatchResult(
            acceptedLocalIds =
                acceptedLocalIds,
            conflicts = conflicts,
            selectionChanged = snapshots.size != pending.size
        )
    }

    private data class PullEvent(
        val tableName: String,
        val syncId: String,
        val rowVersion: Long,
        val operation: String,
        val payload: JSONObject,
        val modifiedBy: String
    )

    private data class PullBatch(
        val events:
            List<PullEvent>,
        val nextCursor: Long,
        val hasMore: Boolean,
        val referenceOrdinary:Map<String,Long> = emptyMap()
    )

    private fun pullBatch(
        session: CloudSession,
        book: LedgerBook,
        since: Long,
        referenceBootstrap:Boolean=false
    ): PullBatch {
        val encodedBook =
            URLEncoder.encode(
                book.id,
                "UTF-8"
            )

        val response =
            requestJson(
                baseUrl =
                    session.baseUrl,
                method = "GET",
                path =
                    "/api/v1/sync/pull" +
                        "?book_id=$encodedBook" +
                        "&since=$since" +
                        "&limit=200&reference_edit_fence_v108=true&reference_edit_bootstrap_v108=$referenceBootstrap",
                body = null,
                token = session.token
            ) as JSONObject

        check(response.getString("book_id")==book.id) {"同步账本身份异常"}
        val referenceFences=SharedBusinessOwnEditorV108.fences(response)
        referenceFences?.let { rememberReferenceFences(book.id,it.protectedIds) }
        val array =
            response.getJSONArray(
                "events"
            )

        val events =
            buildList {
                for (
                    i in 0 until
                        array.length()
                ) {
                    val item =
                        array.getJSONObject(i)

                    add(
                        PullEvent(
                            tableName =
                                item.getString(
                                    "table_name"
                                ),
                            syncId =
                                item.getString(
                                    "sync_id"
                                ),
                            rowVersion =
                                item.getLong(
                                    "row_version"
                                ),
                            operation =
                                item.getString(
                                    "operation"
                                ),
                            payload =
                                item.optJSONObject(
                                    "payload"
                                )
                                    ?: JSONObject(),
                            modifiedBy =
                                item.optString(
                                    "modified_by_device_id",
                                    ""
                                )
                        )
                    )
                }
            }

        return PullBatch(
            events = events,
            nextCursor =
                response.getLong(
                    "next_cursor"
                ),
            hasMore =
                response.getBoolean(
                    "has_more"
                ),
            referenceOrdinary=referenceFences?.ordinary.orEmpty()
        )
    }

    // Independent cross-ledger business protocol. Never calls the ordinary sync writer.
    internal fun sharedBusinessResetDeviceId(expected: CloudSession): String {
        val actual = requireSession()
        val key = sharedBusinessSessionKey(actual)
        if (key == null || key != sharedBusinessSessionKey(expected))
            throw CloudApiException(401, "账号已切换，请重新打开营业表")
        // Match login, registration, refresh and ordinary sync. Never use the raw local device UUID.
        val device = serverDeviceId(actual)
        if (sharedBusinessTokenDeviceId(actual) != device)
            throw CloudApiException(403, "当前登录设备身份不匹配，请重新验证云端账号")
        return device
    }
    internal val sharedInventoryReadCache = SharedInventoryReadCache<SharedInventorySnapshot.Snapshot>()

    /** Shared inventory uses the existing authenticated transport but a separate endpoint allowlist. */
    internal fun sharedInventoryRequest(expected: CloudSession, method: String,
        endpoint: String, body: JSONObject? = null): JSONObject {
        fun checked(): CloudSession {
            val actual = requireSession()
            val identity = sharedBusinessSessionKey(actual)
            if (closed || identity == null || identity != sharedBusinessSessionKey(expected))
                throw CloudApiException(401, "账号已切换")
            return actual
        }
        require((method == "GET" && body == null &&
            endpoint.substringBefore('?') in setOf("/snapshot", "/grants")) ||
            (method == "POST" && endpoint == "/grant" && body != null))
        val actual = checked()
        if (method == "POST") sharedInventoryReadCache.invalidate()
        try {
            val path = "/api/v1/shared-inventory" + endpoint
            // Grant actions are never replayed automatically. A lost response
            // requires rereading the authoritative grant state, not resending.
            val result = if (method == "POST")
                requestJsonOnce(actual.baseUrl, method, path, body, actual.token)
            else requestJson(actual.baseUrl, method, path, body, actual.token)
            checked()
            return result as JSONObject
        } finally {
            // A failed response can still mean the mutation committed.
            if (method == "POST") sharedInventoryReadCache.invalidate()
        }
    }

    internal fun sharedBusinessResetRequest(expected: CloudSession, method: String,
        endpoint: String, body: JSONObject? = null): JSONObject {
        fun checked(): CloudSession {
            val actual = requireSession()
            if (sharedBusinessSessionKey(actual) == null ||
                sharedBusinessSessionKey(actual) != sharedBusinessSessionKey(expected))
                throw CloudApiException(401, "账号已切换")
            return actual
        }
        require((method == "GET" && endpoint.substringBefore('?') in setOf("/grants", "/targets", "/today", "/history-snapshot", "/visibility", "/reference-mappings")) ||
            (method == "POST" && endpoint in setOf("/invite", "/decision", "/edit-consent", "/edit-preview", "/edit-commit", "/edit-result", "/overnight-options", "/overnight-preview", "/overnight-commit", "/visibility-default", "/visibility-record", "/history-delta", "/reference-mappings", "/reference-reconcile", "/reference-status", "/reference-manual", "/reference-cancel", "/reference-history-status", "/reference-own-preview", "/reference-own-commit", "/reference-own-night-preview", "/reference-own-night-commit", "/reference-adjacent-night-preview", "/reference-adjacent-night-commit")))
        val actual = checked()
        if (endpoint in setOf("/edit-preview", "/edit-commit", "/edit-result", "/overnight-options", "/overnight-preview", "/overnight-commit", "/reference-reconcile", "/reference-status", "/reference-manual", "/reference-cancel", "/reference-history-status", "/reference-own-preview", "/reference-own-commit", "/reference-own-night-preview", "/reference-own-night-commit", "/reference-adjacent-night-preview", "/reference-adjacent-night-commit")) {
            val device = sharedBusinessResetDeviceId(expected)
            if (body?.optString("device_id") != device)
                throw CloudApiException(403, "原请求设备身份不匹配，禁止改写或重放原操作")
        }
        val result = requestJson(actual.baseUrl, method, "/api/v1/shared-business-reset" + endpoint, body, actual.token)
        checked()
        return result as JSONObject
    }

    /** RC14 invitations have their own non-replaying mutation transport. */
    internal fun sharedBusinessBilateralRequest(expected: CloudSession, method: String,
        endpoint: String, body: JSONObject? = null): JSONObject {
        fun checked(): CloudSession {
            val actual = requireSession()
            val identity = sharedBusinessSessionKey(actual)
            if (closed || identity == null || identity != sharedBusinessSessionKey(expected))
                throw CloudApiException(401, "账号已切换")
            return actual
        }
        require((method == "GET" && endpoint.substringBefore('?') == "/bilateral-options" && body == null) ||
            (method == "POST" && endpoint in setOf("/bilateral-invite", "/bilateral-accept") && body != null))
        val actual = checked()
        val path = "/api/v1/shared-business-reset" + endpoint
        val result = if (method == "POST")
            requestJsonOnce(actual.baseUrl, method, path, body, actual.token)
        else requestJson(actual.baseUrl, method, path, null, actual.token)
        checked()
        return result as JSONObject
    }

    /** Owner-level RC13 switches. Never replay a write after a lost response. */
    internal fun sharedManagementRequest(expected: CloudSession, method: String,
        bookId: String, body: JSONObject? = null): JSONObject {
        val book = java.util.UUID.fromString(bookId).toString()
        fun checked(): CloudSession {
            val actual = requireSession()
            val identity = sharedBusinessSessionKey(actual)
            if (closed || identity == null || identity != sharedBusinessSessionKey(expected))
                throw CloudApiException(401, "账号已切换")
            return actual
        }
        require((method == "GET" && body == null) ||
            (method == "POST" && body != null && body.getString("book_id") == book))
        val actual = checked()
        if (method == "POST") sharedInventoryReadCache.invalidate()
        try {
            val path = "/api/v1/shared-management/settings" + if (method == "GET") "?book_id=$book" else ""
            val result = if (method == "POST")
                requestJsonOnce(actual.baseUrl, method, path, body, actual.token)
            else requestJson(actual.baseUrl, method, path, body, actual.token)
            checked()
            return result as JSONObject
        } finally {
            if (method == "POST") sharedInventoryReadCache.invalidate()
        }
    }

    /** Only a fresh, owner-scoped decision may select a shared import. */
    internal fun sharedManagementInventoryImportRequest(expected: CloudSession,
        bookId: String, day: String): JSONObject {
        val book = java.util.UUID.fromString(bookId).toString()
        require(java.time.LocalDate.parse(day).toString() == day)
        fun checked(): CloudSession {
            val actual = requireSession()
            val identity = sharedBusinessSessionKey(actual)
            if (closed || identity == null || identity != sharedBusinessSessionKey(expected))
                throw CloudApiException(401, "账号已切换")
            return actual
        }
        val actual = checked()
        val result = requestJson(actual.baseUrl, "GET",
            "/api/v1/shared-management/inventory-import?book_id=$book&day=$day", null, actual.token)
        checked()
        return result as JSONObject
    }

    private fun requireSession():
        CloudSession =
        session()
            ?: throw CloudApiException(
                401,
                "请先登录云端账号"
            )

    private fun normalizeBaseUrl(
        raw: String
    ): String {
        val value =
            raw.trim()
                .trimEnd('/')

        if (value.isBlank()) {
            throw IllegalArgumentException(
                "服务器地址不能为空"
            )
        }

        if (
            !value.startsWith(
                "https://"
            ) &&
            !value.startsWith(
                "http://"
            )
        ) {
            return "https://$value"
        }

        return value
    }

    private fun changeKey(
        tableName: String,
        syncId: String,
        rowVersion: Long
    ): String =
        "$tableName|$syncId|$rowVersion"

    /**
     * Retry exactly the rejected request, never an already accepted push.
     * The queue is untouched until the server confirms success.
     *
     * Refresh tokens are optional: old servers do not issue them and may not
     * implement /auth/refresh. In that case fail with a precise re-login
     * instruction rather than silently signing out or storing a password.
     */
    private fun requestJson(
        baseUrl: String,
        method: String,
        path: String,
        body: JSONObject?,
        token: String?
    ): Any {
        val effectiveToken = synchronized(renewalLock) {
            if (token != null && token in replacedAccessTokens) {
                session()?.token ?: token
            } else token
        }
        return try {
            requestJsonOnce(baseUrl, method, path, body, effectiveToken)
        } catch (error: CloudApiException) {
            if (!CloudAuthRecoveryPolicy.mayRefresh(
                    error.statusCode, path, effectiveToken != null
                )
            ) throw error
            val newToken = renewAccessToken(effectiveToken ?: throw error)
                ?: throw CloudApiException(
                    401,
                    "登录已失效，自动续期不可用。请到更多 → 云端账号 → 重新验证登录；未上传账本记录已保留"
                )
            requestJsonOnce(baseUrl, method, path, body, newToken)
        }
    }

    private fun renewAccessToken(expiredAccessToken: String): String? =
        synchronized(renewalLock) {
            val oldSession = session() ?: return@synchronized null
            if (expiredAccessToken != oldSession.token) {
                return@synchronized if (expiredAccessToken in replacedAccessTokens) {
                    oldSession.token
                } else null
            }
            val refreshToken = refreshTokenStore.get() ?: return@synchronized null
            val response = try {
                requestJsonOnce(
                    baseUrl = oldSession.baseUrl,
                    method = "POST",
                    path = "/api/v1/auth/refresh",
                    body = JSONObject().apply { put("refresh_token", refreshToken) },
                    token = null
                ) as JSONObject
            } catch (error: CloudApiException) {
                if (error.statusCode !in setOf(400, 401, 403, 404, 405)) throw error
                // Credentials denied or old server has no refresh endpoint.
                // Never erase pending changes or use a saved password.
                return@synchronized null
            }
            val freshToken = response.optString("access_token")
                .takeIf { it.isNotBlank() }
                ?: return@synchronized null
            val me = try {
                requestJsonOnce(
                    baseUrl = oldSession.baseUrl,
                    method = "GET",
                    path = "/api/v1/auth/me",
                    body = null,
                    token = freshToken
                ) as JSONObject
            } catch (_: Exception) {
                return@synchronized null
            }
            if (!CloudAuthRecoveryPolicy.sameAccount(oldSession.username, me.optString("username"))) {
                return@synchronized null
            }
            val rotated = response.optString("refresh_token")
            if (rotated.isNotBlank() && rotated != refreshToken) {
                // Refresh-token rotation must be persisted before moving the
                // access token; otherwise a crash could strand the session.
                if (runCatching { refreshTokenStore.put(rotated) }.isFailure) {
                    return@synchronized null
                }
            }
            replacedAccessTokens.add(expiredAccessToken)
            while (replacedAccessTokens.size > 8) {
                replacedAccessTokens.remove(replacedAccessTokens.first())
            }
            prefs.edit()
                .putString(KEY_TOKEN, freshToken)
                .putString(KEY_DISPLAY_NAME, me.optString("display_name", oldSession.displayName))
                .putString(KEY_SYSTEM_ROLE, me.optString("system_role", oldSession.systemRole))
                .apply()
            freshToken
        }

    private fun requestJsonOnce(
        baseUrl: String,
        method: String,
        path: String,
        body: JSONObject?,
        token: String?
    ): Any {
        val connection =
            URL(
                baseUrl.trimEnd('/') +
                    path
            ).openConnection()
                as HttpURLConnection

        connection.requestMethod =
            method
        connection.connectTimeout =
            15_000
        connection.readTimeout =
            30_000
        connection.setRequestProperty(
            "Accept",
            "application/json"
        )

        if (
            !token.isNullOrBlank()
        ) {
            connection.setRequestProperty(
                "Authorization",
                "Bearer $token"
            )
        }

        if (body != null) {
            connection.doOutput = true
            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=utf-8"
            )

            connection.outputStream
                .bufferedWriter(
                    Charsets.UTF_8
                )
                .use {
                    it.write(
                        body.toString()
                    )
                }
        }

        val code =
            connection.responseCode

        val input =
            if (
                code in 200..299
            ) {
                connection.inputStream
            } else {
                connection.errorStream
            }

        val text =
            input?.let {
                stream ->
                BufferedReader(
                    InputStreamReader(
                        stream,
                        Charsets.UTF_8
                    )
                ).use {
                    reader ->
                    reader.readText()
                }
            }.orEmpty()

        connection.disconnect()

        if (
            code !in 200..299
        ) {
            val detail =
                runCatching {
                    JSONObject(text)
                        .optString(
                            "detail",
                            text
                        )
                }.getOrDefault(text)

            throw CloudApiException(
                code,
                detail.ifBlank {
                    "服务器返回 $code"
                }
            )
        }

        if (text.isBlank()) {
            return JSONObject()
        }

        return JSONTokener(text)
            .nextValue()
    }

    companion object {
        private const val PREFS_NAME =
            "tianxian_cloud_account"
        private const val KEY_BASE_URL =
            "base_url"
        private const val KEY_TOKEN =
            "jwt_token"
        private const val KEY_USERNAME =
            "username"
        private const val KEY_DISPLAY_NAME =
            "display_name"
        private const val KEY_SYSTEM_ROLE =
            "system_role"

        const val DEFAULT_BASE_URL =
            "https://sync.830888.xyz"

        private const val APP_VERSION = BuildConfig.VERSION_NAME

        private const val KEY_PURCHASE_ACTIVITY_BACKFILL_PREFIX =
            "purchase_activity_backfill_v1_4_"

        private const val KEY_STORE_DAILY_BACKFILL_PREFIX =
            "store_daily_backfill_v1_4_7_72_"

        private const val AUTO_SYNC_DEBOUNCE_MS =
            800L
    }
}
