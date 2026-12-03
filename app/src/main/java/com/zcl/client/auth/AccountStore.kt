package com.zcl.client.auth

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/** Offline accounts have no token; online accounts carry a refreshable MSA profile. */
data class Account(
    val id: String,
    val name: String,
    val uuid: String,
    val type: String,
    val accessToken: String = "",
    val refreshToken: String = "",
    val expiresAt: Long = 0L,
) {
    val online: Boolean get() = type == "online"
}

data class AccountSnapshot(
    val accounts: List<Account>,
    val activeId: String,
) {
    val active: Account?
        get() = accounts.firstOrNull { it.id == activeId } ?: accounts.firstOrNull()
}

/**
 * Multiple-account store. Payloads are encrypted through [TokenStore]; the
 * legacy single Microsoft profile is migrated into the list on first load.
 */
internal interface AccountPayloads {
    fun load(): StoredProfile?
    fun loadJson(key: String): String?
    fun saveJson(key: String, json: String)
    fun removeJson(key: String)
}

internal class AccountStore(private val tokens: AccountPayloads) {
    constructor(context: Context) : this(TokenStore(context))

    @Synchronized
    fun load(): AccountSnapshot {
        val raw = tokens.loadJson(KEY_ACCOUNTS)
        if (raw != null) {
            try {
                return normalize(parse(raw))
            } catch (error: org.json.JSONException) {
                throw AccountStorageException("账户列表格式无效", error)
            }
        }
        val legacy = tokens.load()
        if (legacy != null) {
            val account = Account(
                id = legacy.uuid,
                name = legacy.name,
                uuid = legacy.uuid,
                type = "online",
                accessToken = legacy.accessToken,
                refreshToken = legacy.refreshToken,
                expiresAt = legacy.expiresAt,
            )
            val migrated = AccountSnapshot(listOf(account), account.id)
            save(migrated)
            tokens.removeJson("profile")
            return migrated
        }
        return AccountSnapshot(emptyList(), "")
    }

    @Synchronized
    fun save(snapshot: AccountSnapshot) {
        val array = JSONArray()
        snapshot.accounts.forEach { account ->
            array.put(JSONObject().apply {
                put("id", account.id)
                put("name", account.name)
                put("uuid", account.uuid)
                put("type", account.type)
                put("accessToken", account.accessToken)
                put("refreshToken", account.refreshToken)
                put("expiresAt", account.expiresAt)
            })
        }
        tokens.saveJson(KEY_ACCOUNTS, JSONObject().apply {
            put("schema", 1)
            put("activeId", snapshot.activeId)
            put("accounts", array)
        }.toString())
    }

    @Synchronized
    fun addOffline(name: String): AccountSnapshot {
        val clean = name.trim()
        require(clean.isNotEmpty()) { "账户名不能为空" }
        require(clean.length <= 16) { "账户名最多 16 个字符" }
        val snapshot = load()
        val uuid = offlineUuid(clean)
        require(snapshot.accounts.none { it.uuid.equals(uuid, ignoreCase = true) }) { "该离线账户已存在" }
        val account = Account(id = uuid, name = clean, uuid = uuid, type = "offline")
        val updated = AccountSnapshot(snapshot.accounts + account, account.id)
        save(updated)
        return updated
    }

    @Synchronized
    fun addOnline(profile: MicrosoftAuth.Profile): AccountSnapshot {
        val snapshot = load()
        val account = Account(
            id = profile.uuid,
            name = profile.name,
            uuid = profile.uuid,
            type = "online",
            accessToken = profile.accessToken,
            refreshToken = profile.refreshToken,
            expiresAt = profile.expiresAt,
        )
        val accounts = snapshot.accounts.filterNot { it.uuid.equals(account.uuid, ignoreCase = true) } + account
        val updated = AccountSnapshot(accounts, account.id)
        save(updated)
        return updated
    }

    @Synchronized
    fun update(account: Account, expected: Account): AccountSnapshot {
        val snapshot = load()
        if (snapshot.accounts.none { it == expected }) return snapshot
        val accounts = snapshot.accounts.map { if (it.id == account.id) account else it }
        val updated = snapshot.copy(accounts = accounts)
        save(updated)
        return updated
    }

    @Synchronized
    fun setActive(id: String): AccountSnapshot {
        val snapshot = load()
        if (snapshot.accounts.none { it.id == id }) return snapshot
        val updated = snapshot.copy(activeId = id)
        save(updated)
        return updated
    }

    @Synchronized
    fun remove(id: String): AccountSnapshot {
        val snapshot = load()
        val remaining = snapshot.accounts.filterNot { it.id == id }
        val active = if (snapshot.activeId == id) remaining.firstOrNull()?.id.orEmpty() else snapshot.activeId
        val updated = AccountSnapshot(remaining, active)
        save(updated)
        return updated
    }

    private fun normalize(snapshot: AccountSnapshot): AccountSnapshot {
        if (snapshot.accounts.isEmpty()) return snapshot
        if (snapshot.accounts.any { it.id == snapshot.activeId }) return snapshot
        val fixed = snapshot.copy(activeId = snapshot.accounts.first().id)
        save(fixed)
        return fixed
    }

    private fun parse(raw: String): AccountSnapshot {
        val root = JSONObject(raw)
        val array = root.getJSONArray("accounts")
        val accounts = ArrayList<Account>(array.length())
        for (i in 0 until array.length()) {
            val item = array.getJSONObject(i)
            accounts += Account(
                id = item.getString("id"),
                name = item.optString("name"),
                uuid = item.optString("uuid"),
                type = item.optString("type", "offline"),
                accessToken = item.optString("accessToken"),
                refreshToken = item.optString("refreshToken"),
                expiresAt = item.optLong("expiresAt"),
            )
        }
        return AccountSnapshot(accounts, root.optString("activeId"))
    }

    companion object {
        private const val KEY_ACCOUNTS = "accounts"

        fun offlineUuid(name: String): String =
            UUID.nameUUIDFromBytes(("OfflinePlayer:$name").toByteArray(Charsets.UTF_8))
                .toString()
                .replace("-", "")
    }
}
