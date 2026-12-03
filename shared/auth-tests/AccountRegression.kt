package com.zcl.client.auth

private class MemoryPayloads : AccountPayloads {
    var legacy: StoredProfile? = null
    var credentials: String? = null
    var saveFails = false
    var unavailable = false

    override fun load(): StoredProfile? = legacy
    override fun loadJson(key: String): String? {
        if (unavailable) throw AccountStorageException("locked")
        return credentials
    }
    override fun saveJson(key: String, json: String) {
        check(!saveFails)
        credentials = json
    }
    override fun removeJson(key: String) {
        check(key == "profile")
        check(credentials != null)
        legacy = null
    }
}

fun main() {
    val payloads = MemoryPayloads()
    val accounts = AccountStore(payloads)
    check(accounts.load().accounts.isEmpty())
    val old = StoredProfile("Player", "uid", "token", "refresh", 9L)
    payloads.legacy = old
    payloads.saveFails = true
    check(runCatching { accounts.load() }.isFailure && payloads.legacy == old)
    payloads.saveFails = false
    val saved = checkNotNull(accounts.load().active)
    check(saved.name == old.name && payloads.legacy == null)
    val encryptedSnapshot = payloads.credentials
    payloads.unavailable = true
    check(runCatching { accounts.load() }.exceptionOrNull() is AccountStorageException)
    check(payloads.credentials == encryptedSnapshot)
    payloads.unavailable = false
    accounts.remove(saved.id)
    check(accounts.update(saved.copy(accessToken = "refreshed"), saved).accounts.isEmpty())
    payloads.credentials = "{"
    check(runCatching { accounts.addOffline("Other") }.isFailure)
    check(payloads.credentials == "{")
    println("ZCL account migration and storage failure regression passed")
}
