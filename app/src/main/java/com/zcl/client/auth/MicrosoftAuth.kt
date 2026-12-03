package com.zcl.client.auth

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class AuthException(message: String) : Exception(message)

/**
 * Microsoft device-code login for Minecraft: live.com device code -> Xbox Live
 * -> XSTS -> Minecraft services -> profile. Uses the public Xbox Live client id
 * and the classic oauth20 endpoints (verified to accept device_code).
 */
object MicrosoftAuth {
    private const val CLIENT_ID = "00000000402b5328"
    private const val SCOPE = "XboxLive.signin offline_access"
    private const val DEVICE_CODE_URL = "https://login.live.com/oauth20_connect.srf"
    private const val TOKEN_URL = "https://login.live.com/oauth20_token.srf"
    private const val XBL_URL = "https://user.auth.xboxlive.com/user/authenticate"
    private const val XSTS_URL = "https://xsts.auth.xboxlive.com/xsts/authorize"
    private const val MC_LOGIN_URL = "https://api.minecraftservices.com/authentication/login_with_xbox"
    private const val MC_PROFILE_URL = "https://api.minecraftservices.com/minecraft/profile"

    data class DeviceCode(
        val userCode: String,
        val deviceCode: String,
        val verificationUri: String,
        val intervalSeconds: Int,
        val expiresInSeconds: Int,
    )

    data class Profile(
        val name: String,
        val uuid: String,
        val accessToken: String,
        val refreshToken: String,
        val expiresAt: Long,
    )

    suspend fun beginDeviceCode(): DeviceCode = withContext(Dispatchers.IO) {
        val response = postForm(
            DEVICE_CODE_URL,
            mapOf(
                "client_id" to CLIENT_ID,
                "scope" to SCOPE,
                "response_type" to "device_code",
            )
        )
        if (response.code != 200) {
            throw AuthException("设备码请求失败（${response.code}）：${response.errorText()}")
        }
        val json = JSONObject(response.body)
        val userCode = json.optString("user_code")
        val deviceCode = json.optString("device_code")
        if (userCode.isBlank() || deviceCode.isBlank()) {
            throw AuthException("设备码响应缺少字段：${response.body.take(200)}")
        }
        DeviceCode(
            userCode = userCode,
            deviceCode = deviceCode,
            verificationUri = json.optString("verification_uri", "https://www.microsoft.com/link"),
            intervalSeconds = json.optInt("interval", 5).coerceAtLeast(2),
            expiresInSeconds = json.optInt("expires_in", 900),
        )
    }

    suspend fun completeDeviceCode(
        device: DeviceCode,
        onStatus: (String) -> Unit = {},
    ): Profile {
        val deadline = System.currentTimeMillis() + device.expiresInSeconds * 1000L
        var interval = device.intervalSeconds
        while (System.currentTimeMillis() < deadline) {
            delay(interval * 1000L)
            onStatus("正在等待授权…")
            val response = withContext(Dispatchers.IO) {
                postForm(
                    TOKEN_URL,
                    mapOf(
                        "client_id" to CLIENT_ID,
                        "grant_type" to "urn:ietf:params:oauth:grant-type:device_code",
                        "device_code" to device.deviceCode,
                    )
                )
            }
            if (response.code == 200) {
                val json = JSONObject(response.body)
                val accessToken = json.optString("access_token")
                val refreshToken = json.optString("refresh_token")
                if (accessToken.isBlank()) {
                    throw AuthException("令牌响应缺少 access_token")
                }
                return exchange(accessToken, refreshToken, onStatus)
            }
            val error = runCatching { JSONObject(response.body).optString("error") }.getOrDefault("")
            when (error) {
                "authorization_pending" -> Unit
                "slow_down" -> interval += 5
                "expired_token" -> throw AuthException("设备码已过期，请重新开始。")
                "authorization_declined" -> throw AuthException("登录已被拒绝。")
                else -> throw AuthException("令牌轮询失败（${response.code}）：${response.errorText()}")
            }
        }
        throw AuthException("设备码已过期，请重新开始。")
    }

    suspend fun refresh(refreshToken: String): Profile {
        if (refreshToken.isBlank()) {
            throw AuthException("未存储刷新令牌")
        }
        val response = withContext(Dispatchers.IO) {
            postForm(
                TOKEN_URL,
                mapOf(
                    "client_id" to CLIENT_ID,
                    "grant_type" to "refresh_token",
                    "refresh_token" to refreshToken,
                    "scope" to SCOPE,
                )
            )
        }
        if (response.code != 200) {
            throw AuthException("令牌刷新失败（${response.code}）：${response.errorText()}")
        }
        val json = JSONObject(response.body)
        val accessToken = json.optString("access_token")
        if (accessToken.isBlank()) {
            throw AuthException("刷新响应缺少 access_token")
        }
        return exchange(accessToken, json.optString("refresh_token", refreshToken)) {}
    }

    private suspend fun exchange(
        msAccessToken: String,
        refreshToken: String,
        onStatus: (String) -> Unit,
    ): Profile = withContext(Dispatchers.IO) {
        onStatus("正在通过 Xbox Live 验证…")
        val xblBody = JSONObject()
            .put("Properties", JSONObject()
                .put("AuthMethod", "RPS")
                .put("SiteName", "user.auth.xboxlive.com")
                .put("RpsTicket", "d=$msAccessToken"))
            .put("RelyingParty", "http://auth.xboxlive.com")
            .put("TokenType", "JWT")
            .toString()
        val xbl = postJson(XBL_URL, xblBody)
        if (xbl.code != 200) {
            throw AuthException("Xbox Live 验证失败（${xbl.code}）：${xbl.errorText()}")
        }
        val xblJson = JSONObject(xbl.body)
        val xblToken = xblJson.optString("Token")
        val uhs = xblJson.optJSONObject("DisplayClaims")
            ?.optJSONArray("xui")
            ?.optJSONObject(0)
            ?.optString("uhs")
            .orEmpty()
        if (xblToken.isBlank() || uhs.isBlank()) {
            throw AuthException("Xbox Live 响应缺少 token/uhs")
        }

        onStatus("正在请求 XSTS 令牌…")
        val xstsBody = JSONObject()
            .put("Properties", JSONObject()
                .put("SandboxId", "RETAIL")
                .put("UserTokens", org.json.JSONArray().put(xblToken)))
            .put("RelyingParty", "rp://api.minecraftservices.com/")
            .put("TokenType", "JWT")
            .toString()
        val xsts = postJson(XSTS_URL, xstsBody)
        if (xsts.code != 200) {
            val xerr = runCatching { JSONObject(xsts.body).optLong("XErr") }.getOrDefault(0L)
            val message = when (xerr) {
                2148916233L -> "此 Microsoft 账户没有 Xbox 账户，请先在 xbox.com 创建。"
                2148916235L -> "此账户所在地区不支持 Xbox Live。"
                2148916238L -> "儿童账户需先加入 Microsoft 家庭组。"
                else -> "XSTS 验证失败（${xsts.code}, XErr=$xerr）：${xsts.errorText()}"
            }
            throw AuthException(message)
        }
        val xstsJson = JSONObject(xsts.body)
        val xstsToken = xstsJson.optString("Token")
        val xstsUhs = xstsJson.optJSONObject("DisplayClaims")
            ?.optJSONArray("xui")
            ?.optJSONObject(0)
            ?.optString("uhs")
            .orEmpty()
        if (xstsToken.isBlank()) {
            throw AuthException("XSTS 响应缺少令牌")
        }

        onStatus("正在登录 Minecraft…")
        val mcBody = JSONObject()
            .put("identityToken", "XBL3.0 x=${xstsUhs.ifBlank { uhs }};$xstsToken")
            .toString()
        val mc = postJson(MC_LOGIN_URL, mcBody)
        if (mc.code != 200) {
            throw AuthException("Minecraft 登录失败（${mc.code}）：${mc.errorText()}")
        }
        val mcJson = JSONObject(mc.body)
        val accessToken = mcJson.optString("access_token")
        val expiresIn = mcJson.optLong("expires_in", 86_400L)
        if (accessToken.isBlank()) {
            throw AuthException("Minecraft 登录响应缺少 access_token")
        }

        onStatus("正在加载档案…")
        val profile = getJson(MC_PROFILE_URL, accessToken)
        if (profile.code == 404) {
            throw AuthException("此账户未拥有 Minecraft: Java Edition。")
        }
        if (profile.code != 200) {
            throw AuthException("档案请求失败（${profile.code}）：${profile.errorText()}")
        }
        val profileJson = JSONObject(profile.body)
        val name = profileJson.optString("name")
        val uuid = profileJson.optString("id")
        if (name.isBlank() || uuid.isBlank()) {
            throw AuthException("档案响应缺少 name/id")
        }
        Profile(
            name = name,
            uuid = uuid,
            accessToken = accessToken,
            refreshToken = refreshToken,
            expiresAt = System.currentTimeMillis() + (expiresIn - 60L) * 1000L,
        )
    }

    private data class Response(val code: Int, val body: String) {
        fun errorText(): String {
            val fromJson = runCatching {
                val json = JSONObject(body)
                json.optString("error_description").ifBlank {
                    json.optString("errorMessage").ifBlank { json.optString("error") }
                }
            }.getOrDefault("")
            return fromJson.ifBlank { body.take(300) }
        }
    }

    private fun postForm(url: String, fields: Map<String, String>): Response {
        val body = fields.entries.joinToString("&") {
            "${encode(it.key)}=${encode(it.value)}"
        }
        return request(url, "POST", "application/x-www-form-urlencoded", body.toByteArray(Charsets.UTF_8), null)
    }

    private fun postJson(url: String, body: String): Response =
        request(url, "POST", "application/json", body.toByteArray(Charsets.UTF_8), null)

    private fun getJson(url: String, bearer: String): Response =
        request(url, "GET", null, null, bearer)

    private fun request(
        url: String,
        method: String,
        contentType: String?,
        body: ByteArray?,
        bearer: String?,
    ): Response {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = (TimeUnit.SECONDS.toMillis(15)).toInt()
            readTimeout = (TimeUnit.SECONDS.toMillis(30)).toInt()
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "ZCL/0.1 (Android; Minecraft 26.3)")
            setRequestProperty("Accept", "application/json")
            if (contentType != null) setRequestProperty("Content-Type", contentType)
            if (bearer != null) setRequestProperty("Authorization", "Bearer $bearer")
        }
        try {
            if (body != null) {
                connection.doOutput = true
                connection.setFixedLengthStreamingMode(body.size)
                connection.outputStream.use { it.write(body) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader()?.use { it.readText() }.orEmpty()
            return Response(code, text)
        } finally {
            connection.disconnect()
        }
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
