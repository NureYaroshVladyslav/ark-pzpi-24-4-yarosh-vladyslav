package com.smartnutrition.data.remote

import com.smartnutrition.domain.model.Nutrients
import com.smartnutrition.domain.model.Product
import com.smartnutrition.domain.model.ProductCategories
import com.smartnutrition.domain.model.ProductCategoryOption
import com.smartnutrition.domain.model.ValueSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.SocketException
import java.net.UnknownHostException
import java.util.Base64
import java.util.UUID
import java.net.HttpURLConnection
import java.net.URL
import android.net.Uri
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileNotFoundException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** Local development API for Android Emulator only. */
object NutritionApi {
    const val SOURCE = "SmartNutrition API"
    private const val BASE_URL = "http://10.0.2.2:8000"
    private const val AVATAR_MAX_BYTES = 5 * 1024 * 1024
    private const val OCR_MAX_BYTES = 10 * 1024 * 1024

    @Volatile
    private var accessToken: String? = null
    private var sessionStorage: SessionStorage? = null

    // An opaque lease ties catalog requests and cache reads to a verified login.
    class CatalogSession internal constructor(
        val ownerId: String,
        val expiresAtMillis: Long?,
        val offlineOnly: Boolean = false
    )
    private var catalogSession: CatalogSession? = null
    // Background leases never replace the UI's session. Only encrypted storage
    // supplies credentials; WorkManager receives an owner ID, not a token.
    private val backgroundTokens = mutableMapOf<CatalogSession, String>()
    private var backgroundReadAllowed = true

    @Synchronized
    internal fun openBackgroundSession(context: Context, ownerId: String): CatalogSession? {
        if (!backgroundReadAllowed || ownerId.isBlank()) return null
        val storage = sessionStorage ?: SessionStorage(context.applicationContext).also { sessionStorage = it }
        val stored = storage.read() ?: return null
        if (stored.user?.id != ownerId) return null
        if (catalogSession?.ownerId?.let { it != ownerId } == true) return null
        if (accessToken?.let { it != stored.token } == true) return null
        val expiry = verifiedJwtExpiry(stored.token, ownerId) ?: return null
        val now = System.currentTimeMillis()
        if (now < stored.verifiedAtMillis || now >= expiry) return null
        return CatalogSession(ownerId, expiry).also { backgroundTokens[it] = stored.token }
    }

    internal suspend fun verifyBackgroundSession(session: CatalogSession): Unit = withContext(Dispatchers.IO) {
        val token = catalogToken(session)
        val user = parseUser(JSONObject(request("GET", "/api/auth/me", bearerToken = token)))
        if (user.id != session.ownerId || !isCatalogSessionCurrent(session)) throw IOException("Session changed")
    }

    @Synchronized
    internal fun closeBackgroundSession(session: CatalogSession) {
        backgroundTokens.remove(session)
    }

    @Synchronized
    fun requireCatalogSession(ownerId: String): CatalogSession {
        val session = catalogSession
        if (session == null || session.ownerId != ownerId || !isCatalogSessionCurrent(session)) {
            throw IOException("Session changed")
        }
        return session
    }

    @Synchronized
    fun isCatalogSessionCurrent(session: CatalogSession): Boolean {
        if (backgroundTokens.containsKey(session)) {
            return backgroundReadAllowed && !session.offlineOnly &&
                session.expiresAtMillis?.let { System.currentTimeMillis() < it } == true
        }
        return catalogSession === session && _sessionActive.value &&
            (session.offlineOnly || hasSession()) &&
            (session.expiresAtMillis?.let { System.currentTimeMillis() < it } ?: !session.offlineOnly)
    }

    @Synchronized
    private fun catalogToken(session: CatalogSession): String {
        if (!isCatalogSessionCurrent(session) || session.offlineOnly) throw IOException("Session changed")
        return backgroundTokens[session] ?: accessToken ?: throw IOException("No active session")
    }

    private val _sessionActive = MutableStateFlow(false)
    val sessionActive = _sessionActive.asStateFlow()

    fun hasSession(): Boolean = !accessToken.isNullOrBlank()

    @Synchronized
    fun isOfflineSession(): Boolean = catalogSession?.offlineOnly == true

    @Synchronized
    fun sessionExpiresAtMillis(): Long? = catalogSession?.expiresAtMillis

    // Always attempt server validation first. Only transport errors may use
    // a previously verified profile authenticated by the local AES-GCM key.
    suspend fun restoreSession(context: Context): ServerUser? = withContext(Dispatchers.IO) {
        val stored = loadSession(context.applicationContext) ?: return@withContext null
        val token = stored.token
        val user = try {
            parseUser(JSONObject(request("GET", "/api/auth/me", bearerToken = token)))
        } catch (e: IOException) {
            if (e !is SocketException && e !is SocketTimeoutException && e !is UnknownHostException) throw e
            val savedUser = stored.user ?: throw e // legacy token: must verify online first
            val expiry = verifiedJwtExpiry(token, savedUser.id) ?: throw e
            val now = System.currentTimeMillis()
            if (now < stored.verifiedAtMillis || now >= expiry) {
                invalidateSession(token)
                return@withContext null
            }
            bindOfflineSession(token, savedUser, expiry)
            return@withContext savedUser
        }
        bindRestoredSession(token, user)
        user
    }

    @Synchronized
    private fun loadSession(context: Context): StoredSession? {
        backgroundTokens.clear()
        val storage = SessionStorage(context)
        sessionStorage = storage
        catalogSession = null
        accessToken = null
        _sessionActive.value = false
        val stored = storage.read()
        accessToken = stored?.token
        return stored
    }

    @Synchronized
    private fun bindRestoredSession(token: String, user: ServerUser) {
        if (accessToken != token) throw IOException("Session changed")
        saveSession(token, user)
    }

    @Synchronized
    private fun bindOfflineSession(token: String, user: ServerUser, expiry: Long) {
        if (accessToken != token || System.currentTimeMillis() >= expiry) throw IOException("Session changed")
        // Offline mode has a cache lease, not a usable UI network credential.
        backgroundReadAllowed = true
        accessToken = null
        catalogSession = CatalogSession(user.id, expiry, offlineOnly = true)
        _sessionActive.value = true
    }

    @Synchronized
    private fun saveSession(token: String, user: ServerUser) {
        val storage = checkNotNull(sessionStorage) { "Session storage not initialized" }
        require(user.id.isNotBlank())
        val expiry = verifiedJwtExpiry(token, user.id) ?: throw IOException("Invalid verified JWT claims")
        storage.write(StoredSession(token, user, System.currentTimeMillis()))
        backgroundTokens.clear()
        backgroundReadAllowed = true
        accessToken = token
        catalogSession = CatalogSession(user.id, expiry)
        _sessionActive.value = true
    }

    @Synchronized
    fun logout() {
        backgroundReadAllowed = false
        backgroundTokens.clear()
        catalogSession = null
        accessToken = null
        _sessionActive.value = false
        sessionStorage?.clear()
    }

    @Synchronized
    private fun invalidateSession(token: String) {
        // Ignore a late 401 response from a previous account's request.
        if (accessToken == token || (accessToken == null && backgroundTokens.containsValue(token))) logout()
    }

    suspend fun register(name: String, email: String, password: String): Unit = withContext(Dispatchers.IO) {
        val body = JSONObject()
            .put("name", name)
            .put("email", email)
            .put("password", password)
        request("POST", "/api/auth/register", body)
        Unit
    }

    suspend fun login(email: String, password: String): ServerUser = withContext(Dispatchers.IO) {
        val body = JSONObject().put("email", email).put("password", password)
        val response = JSONObject(request("POST", "/api/auth/login", body))
        val token = response.getString("access_token")
        if (token.isBlank() || !response.optString("token_type").equals("bearer", ignoreCase = true)) {
            throw IOException("Invalid authentication response")
        }
        val user = parseUser(JSONObject(request("GET", "/api/auth/me", bearerToken = token)))
        saveSession(token, user)
        user
    }

    suspend fun getCurrentUser(): ServerUser = withContext(Dispatchers.IO) {
        parseUser(JSONObject(get("/api/auth/me")))
    }

    private fun parseUser(json: JSONObject): ServerUser = ServerUser(
        id = json.getString("id"),
        email = json.getString("email"),
        name = json.getString("name"),
        avatarVersion = (json.opt("avatar_version") as? String)?.takeIf { it.isNotBlank() }
    )

    // Avatar requests use a verified account lease and a fixed, private API route.
    suspend fun getAvatarProfile(ownerId: String): ServerUser {
        val session = requireCatalogSession(ownerId)
        val token = catalogToken(session)
        return withContext(Dispatchers.IO) {
            val user = parseUser(JSONObject(request("GET", "/api/auth/me", bearerToken = token)))
            if (user.id != ownerId || !isCatalogSessionCurrent(session)) throw IOException("Session changed")
            user
        }
    }

    suspend fun getAvatar(ownerId: String): ByteArray? {
        val session = requireCatalogSession(ownerId)
        val token = catalogToken(session)
        return withContext(Dispatchers.IO) {
            val connection = avatarConnection("GET", token, "image/jpeg")
            try {
                val status = connection.responseCode
                if (status == 401) invalidateSession(token)
                if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
                if (status == 404) return@withContext null
                if (status != 200) throw HttpStatusException(status)
                if (connection.contentType?.substringBefore(';')?.trim()?.lowercase() != "image/jpeg") {
                    throw IOException("Unexpected avatar content type")
                }
                val bytes = connection.inputStream.use { readAvatarBytes(it) }
                if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
                bytes
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun uploadAvatar(context: Context, ownerId: String, uri: Uri): ServerUser {
        val session = requireCatalogSession(ownerId)
        val token = catalogToken(session)
        return withContext(Dispatchers.IO) {
            val resolver = context.applicationContext.contentResolver
            val mime = when (resolver.getType(uri)?.lowercase()) {
                "image/jpeg", "image/jpg" -> "image/jpeg"
                "image/png" -> "image/png"
                "image/webp" -> "image/webp"
                else -> "application/octet-stream" // Server validates image bytes.
            }
            val filename = when (mime) {
                "image/jpeg" -> "avatar.jpg"
                "image/png" -> "avatar.png"
                "image/webp" -> "avatar.webp"
                else -> "avatar.bin"
            }
            val bytes = resolver.openInputStream(uri)?.use { readAvatarBytes(it) }
                ?: throw AvatarRequestException("Не вдалося відкрити фото.")
            if (bytes.isEmpty()) throw AvatarRequestException("Файл порожній.")
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
            val boundary = "SmartNutrition-${UUID.randomUUID()}"
            val head = ("--$boundary\r\n" +
                "Content-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n" +
                "Content-Type: $mime\r\n\r\n").toByteArray(Charsets.UTF_8)
            val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            val connection = avatarConnection("PUT", token, "application/json")
            try {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                connection.setFixedLengthStreamingMode(head.size + bytes.size + tail.size)
                connection.outputStream.use { out ->
                    out.write(head)
                    out.write(bytes)
                    out.write(tail)
                }
                val status = connection.responseCode
                if (status == 401) invalidateSession(token)
                if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
                if (status != 200) throw HttpStatusException(status)
                val user = parseUser(JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }))
                if (user.id != ownerId || !isCatalogSessionCurrent(session)) throw IOException("Session changed")
                user
            } finally {
                connection.disconnect()
            }
        }
    }

    suspend fun deleteAvatar(ownerId: String) {
        val session = requireCatalogSession(ownerId)
        val token = catalogToken(session)
        withContext(Dispatchers.IO) {
            request("DELETE", "/api/auth/me/avatar", bearerToken = token)
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        }
    }

    private fun avatarConnection(method: String, token: String, accept: String): HttpURLConnection =
        (URL(BASE_URL + "/api/auth/me/avatar").openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 5000
            readTimeout = 30000
            instanceFollowRedirects = false
            useCaches = false
            setRequestProperty("Cache-Control", "no-cache")
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", accept)
        }

    private fun readAvatarBytes(input: java.io.InputStream): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        while (true) {
            val count = input.read(buffer)
            if (count == -1) break
            if (count == 0) continue
            if (output.size() + count > AVATAR_MAX_BYTES) {
                throw AvatarRequestException("Розмір фото не може перевищувати 5 МіБ.")
            }
            output.write(buffer, 0, count)
        }
        return output.toByteArray()
    }

    suspend fun checkHealth(): Boolean = withContext(Dispatchers.IO) {
        JSONObject(get("/health")).optString("status") == "ok"
    }

    // Existing profile connection check uses the same settings parser.
    suspend fun checkSettings() {
        getSettings()
    }

    suspend fun getSettings(): ServerSettings {
        val token = accessToken ?: throw IOException("No active session")
        return withContext(Dispatchers.IO) {
            parseSettings(JSONObject(request("GET", "/api/settings", bearerToken = token)))
        }
    }

    suspend fun updateSettings(settings: ServerSettings): ServerSettings {
        val token = accessToken ?: throw IOException("No active session")
        return withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("calories", settings.calories)
                .put("protein", settings.protein)
                .put("carbs", settings.carbs)
                .put("fat", settings.fat)
            parseSettings(JSONObject(request("PUT", "/api/settings", body, bearerToken = token)))
        }
    }

    private fun parseSettings(json: JSONObject): ServerSettings {
        val result = ServerSettings(
            calories = json.getDouble("calories"),
            protein = json.getDouble("protein"),
            carbs = json.getDouble("carbs"),
            fat = json.getDouble("fat")
        )
        if (!listOf(result.calories, result.protein, result.carbs, result.fat).all { it.isFinite() }) {
            throw IOException("Invalid settings response")
        }
        return result
    }

    // Server generates the export; keep its UTF-8 content, including the CSV BOM.
    suspend fun exportData(format: String, startDate: String?, endDate: String?): ByteArray = withContext(Dispatchers.IO) {
        require(format == "csv" || format == "json")
        val path = buildString {
            append("/api/export?format=").append(format)
            startDate?.let { append("&start_date=").append(Uri.encode(it)) }
            endDate?.let { append("&end_date=").append(Uri.encode(it)) }
        }
        request("GET", path, accept = if (format == "csv") "text/csv" else "application/json")
            .toByteArray(Charsets.UTF_8)
    }

    /** Load the diary overview quickly; call Gemini only on explicit generation. */
    suspend fun getAdvisor(date: String, generate: Boolean = false): ServerAdvisor {
        val token = accessToken ?: throw IOException("No active session")
        return withContext(Dispatchers.IO) {
            val json = JSONObject(request(
                method = "GET",
                path = "/api/advisor?date=${Uri.encode(date)}&generate=$generate",
                bearerToken = token,
                readTimeoutMillis = if (generate) 120000 else 10000
            ))
            val entries = json.getJSONArray("entries")
            val ideas = json.getJSONArray("ideas")
            val result = ServerAdvisor(
                date = json.getString("date"),
                entryCount = json.getInt("entry_count"),
                mealCount = json.getInt("meal_count"),
                entries = List(entries.length()) { index ->
                    val item = entries.getJSONObject(index)
                    AdvisorDiaryEntry(item.getString("name"), item.getString("meal"))
                },
                ideas = List(ideas.length()) { index ->
                    val item = ideas.getJSONObject(index)
                    AdvisorMealIdea(item.getString("title"), item.getString("description"))
                },
                source = json.getString("source")
            )
            if (accessToken != token) throw IOException("Session changed")
            result
        }
    }

    /** Generate ideas from explicit product selection, never from a whole profile. */
    suspend fun getAdvisorContext(session: CatalogSession, selection: com.smartnutrition.feature.advisor.AdvisorContextSelection): ServerAdvisorContext {
        require(selection.isValid())
        val token = catalogToken(session)
        return withContext(Dispatchers.IO) {
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
            val ids = JSONArray()
            selection.productIds.forEach { ids.put(it) }
            val body = JSONObject().put("date", selection.date)
                .put("product_ids", ids).put("cuisine", selection.cuisine)
                .put("share_with_ai", selection.consent)
            val json = JSONObject(request("POST", "/api/advisor/context", body,
                bearerToken = token, readTimeoutMillis = 120000))
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
            val entries = json.getInt("entry_count")
            val meals = json.getInt("meal_count")
            val source = json.getString("source")
            val array = json.getJSONArray("ideas")
            val summary = json.getString("summary")
            if (json.getString("date") != selection.date || json.getString("cuisine") != selection.cuisine ||
                entries < 0 || meals < 0 || meals > entries || summary.isBlank() ||
                source !in setOf("gemini", "local") ||
                (source == "local" && array.length() != 0) ||
                (source == "gemini" && array.length() != 3)) throw IOException("Invalid advisor context")
            val result = ServerAdvisorContext(selection.date, entries, meals, selection.cuisine, summary, source,
                List(array.length()) { index ->
                    val item = array.getJSONObject(index)
                    val ingredients = item.getJSONArray("ingredients")
                    val idea = AdvisorContextIdea(item.getString("title"), item.getString("description"),
                        List(ingredients.length()) { ingredients.getString(it) })
                    if (idea.title.isBlank() || idea.description.isBlank() || idea.ingredients.any { it.isBlank() })
                        throw IOException("Invalid advisor idea")
                    idea
                })
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
            result
        }
    }

    /** Send the latest complete conversation turns to the authenticated culinary chat. */
    suspend fun chatWithAdvisor(messages: List<AdvisorChatMessage>, session: CatalogSession? = null): ServerAdvisorChat {
        val token = if (session != null) catalogToken(session) else
            accessToken ?: throw AdvisorChatException("Сеанс завершено. Увійдіть повторно.")
        val recent = recentAdvisorMessages(messages)
        return withContext(Dispatchers.IO) {
            if (accessToken != token || (session != null && !isCatalogSessionCurrent(session))) throw AdvisorChatException("Сеанс змінився. Увійдіть повторно.")
            val array = JSONArray()
            recent.forEach { message ->
                array.put(JSONObject().put("role", message.role).put("content", message.content))
            }
            val json = try {
                JSONObject(request(
                    method = "POST",
                    path = "/api/advisor/chat",
                    body = JSONObject().put("messages", array),
                    bearerToken = token,
                    readTimeoutMillis = 120000
                ))
            } catch (e: HttpStatusException) {
                throw AdvisorChatException(when (e.statusCode) {
                    401 -> "Сеанс завершено. Увійдіть повторно."
                    422 -> "Перевірте довжину повідомлення або почніть новий чат."
                    429 -> "Забагато запитів. Спробуйте пізніше."
                    502 -> "ШІ повернув незавершену або некоректну відповідь. Спробуйте ще раз."
                    503 -> "ШІ-порадник тимчасово недоступний. Спробуйте ще раз трохи пізніше."
                    504 -> "ШІ не встиг відповісти. Спробуйте ще раз."
                    else -> "Не вдалося отримати відповідь (HTTP ${e.statusCode})."
                })
            } catch (e: SocketTimeoutException) {
                throw AdvisorChatException("Сервер не відповів вчасно. Спробуйте ще раз.")
            }
            if (accessToken != token || (session != null && !isCatalogSessionCurrent(session))) throw AdvisorChatException("Сеанс змінився. Увійдіть повторно.")
            val reply = (json.opt("reply") as? String)?.trim().orEmpty()
            val model = (json.opt("model") as? String)?.trim().orEmpty()
            if (reply.isBlank() || reply.length > 3000 || model.isBlank() ||
                json.optString("source") !in setOf("gemini", "local") || reply.contains("<think", ignoreCase = true) ||
                reply.contains("</think", ignoreCase = true)) {
                throw AdvisorChatException("Отримано некоректну відповідь від ШІ. Спробуйте ще раз.")
            }
            ServerAdvisorChat(reply = reply, source = json.optString("source"), model = model)
        }
    }

    /** Read only confirmed measurements for this authenticated UI session. */
    suspend fun getMeasurementsForSession(session: CatalogSession): List<ServerWeightMeasurement> =
        withContext(Dispatchers.IO) {
            val token = catalogToken(session)
            val array = JSONArray(request("GET", "/api/measurements?limit=20&offset=0", bearerToken = token))
            val measurements = List(array.length()) { index ->
                val json = array.getJSONObject(index)
                val grams = json.getDouble("mass_grams")
                val unit = json.getString("unit")
                val source = json.getString("source")
                if (!grams.isFinite() || grams <= 0.0 || grams > 100000.0 ||
                    unit != "g" || source !in setOf("simulation", "esp32")) {
                    throw IOException("Invalid measurement response")
                }
                ServerWeightMeasurement(
                    id = json.getString("id"),
                    measurementId = json.getString("measurement_id"),
                    deviceId = json.getString("device_id"),
                    grams = grams,
                    source = source,
                    createdAt = java.time.Instant.parse(json.getString("created_at"))
                )
            }
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
            measurements
        }

    /** Explicit QA capture from Android BLE; never a physical ESP32 measurement. */
    internal suspend fun saveBleQaMeasurementForSession(
        session: CatalogSession, capture: BleQaServerCapture
    ): ServerWeightMeasurement = withContext(Dispatchers.IO) {
        val token = catalogToken(session)
        val json = JSONObject(request("POST", "/api/measurements",
            JSONObject().put("measurement_id", capture.eventId)
                .put("device_id", capture.deviceId)
                .put("mass_grams", capture.grams)
                .put("unit", "g").put("source", "simulation"), bearerToken = token))
        val record = ServerWeightMeasurement(
            id = json.getString("id"), measurementId = json.getString("measurement_id"),
            deviceId = json.getString("device_id"), grams = json.getDouble("mass_grams"),
            source = json.getString("source"),
            createdAt = java.time.Instant.parse(json.getString("created_at"))
        )
        capture.verify(record.id, record.measurementId, record.deviceId, record.grams,
            json.getString("unit"), record.source)
        if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        record
    }

    /** A simulation link is separate from diary entries and never queued offline. */
    suspend fun getMeasurementTestLinkForSession(
        session: CatalogSession, measurementId: String, expectedGrams: Double
    ): ServerMeasurementTestLink? = withContext(Dispatchers.IO) {
        require(isMeasurementLinkUuid(measurementId))
        val token = catalogToken(session)
        val link = try {
            parseMeasurementTestLink(JSONObject(request("GET",
                "/api/measurements/$measurementId/test-link", bearerToken = token)),
                measurementId, expectedGrams)
        } catch (e: HttpStatusException) {
            if (e.statusCode == 404) null else throw e
        }
        if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        link
    }

    suspend fun createMeasurementTestLinkForSession(
        session: CatalogSession, measurementId: String, productId: String, expectedGrams: Double
    ): ServerMeasurementTestLink = withContext(Dispatchers.IO) {
        require(isMeasurementLinkUuid(measurementId) && isMeasurementLinkUuid(productId))
        val token = catalogToken(session)
        val link = parseMeasurementTestLink(JSONObject(request("POST",
            "/api/measurements/$measurementId/test-link",
            JSONObject().put("product_id", productId), bearerToken = token)),
            measurementId, expectedGrams, productId)
        if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        link
    }

    private fun parseMeasurementTestLink(
        json: JSONObject, measurementId: String, expectedGrams: Double, expectedProductId: String? = null
    ): ServerMeasurementTestLink = ServerMeasurementTestLink.checked(
        measurementId = json.getString("measurement_id"),
        productId = json.getString("product_id"),
        productName = json.getString("product_name"),
        grams = json.getDouble("mass_grams"),
        source = json.getString("source"),
        createdAt = json.getString("created_at"),
        expectedMeasurementId = measurementId,
        expectedGrams = expectedGrams,
        expectedProductId = expectedProductId
    )

    /** Catalog caching uses this explicit lease, never a later account's token. */
    suspend fun getProductsForCatalog(session: CatalogSession): List<Product> = withContext(Dispatchers.IO) {
        val token = catalogToken(session)
        val array = JSONArray(request("GET", "/api/products", bearerToken = token))
        val products = List(array.length()) { index -> parseProduct(array.getJSONObject(index)) }
        if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        products
    }

    /** The category dictionary is protected by the same authenticated session. */
    suspend fun getProductCategories(): List<ProductCategoryOption> {
        val token = accessToken ?: throw IOException("No active session")
        return withContext(Dispatchers.IO) {
            val array = JSONArray(request("GET", "/api/products/categories", bearerToken = token))
            val options = List(array.length()) { index ->
                val item = array.getJSONObject(index)
                ProductCategoryOption(item.getString("code"), item.getString("label"))
            }
            if (accessToken != token) throw IOException("Session changed")
            // Do not expose codes this client cannot safely submit or cache.
            if (options.map { it.code }.toSet() != ProductCategories.options.map { it.code }.toSet() ||
                options.size != ProductCategories.options.size || options.any { it.label.isBlank() }) {
                throw IOException("Unexpected category dictionary")
            }
            options
        }
    }

    suspend fun getProducts(): List<Product> = withContext(Dispatchers.IO) {
        val array = JSONArray(get("/api/products"))
        List(array.length()) { index -> parseProduct(array.getJSONObject(index)) }
    }

    suspend fun getProduct(id: String): Product = withContext(Dispatchers.IO) {
        parseProduct(JSONObject(get("/api/products/${Uri.encode(id)}")))
    }

    /** Read details with the token of the verified catalog session. */
    suspend fun getProductForCatalog(session: CatalogSession, id: String): Product = withContext(Dispatchers.IO) {
        val token = catalogToken(session)
        val product = parseProduct(JSONObject(request("GET", "/api/products/${Uri.encode(id)}", bearerToken = token)))
        if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        if (product.id != id) throw IOException("Unexpected product ID")
        product
    }

    /** Find a product in the current user's catalog. Only HTTP 404 means not found. */
    suspend fun getProductByBarcode(barcode: String): Product? {
        require(barcode.matches(Regex("(?:[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})"))) {
            "Некоректний формат штрихкоду"
        }
        val token = accessToken ?: throw IOException("No active session")
        return withContext(Dispatchers.IO) {
            val result = try {
                parseProduct(JSONObject(request("GET", "/api/products/barcode/${Uri.encode(barcode)}", bearerToken = token)))
            } catch (e: HttpStatusException) {
                if (e.statusCode == 404) null else throw e
            }
            if (accessToken != token) throw IOException("Session changed")
            result
        }
    }

    /** Upload a single label image for manual review. No catalog entry is created. */
    suspend fun recognizeLabel(context: Context, uri: Uri): ServerLabelOcr {
        val token = accessToken ?: throw OcrRequestException("Сеанс завершено. Увійдіть повторно.")
        return withContext(Dispatchers.IO) {
            val resolver = context.applicationContext.contentResolver
            val mime = when (if (uri.scheme == "file") "image/jpeg" else resolver.getType(uri)?.lowercase()) {
                "image/jpeg", "image/jpg" -> "image/jpeg"
                "image/png" -> "image/png"
                "image/webp" -> "image/webp"
                else -> "application/octet-stream" // Backend verifies the actual image format.
            }
            val filename = when (mime) {
                "image/jpeg" -> "label.jpg"
                "image/png" -> "label.png"
                "image/webp" -> "label.webp"
                else -> "label.bin"
            }
            val bytes = resolver.openInputStream(uri)?.use { input ->
                val output = ByteArrayOutputStream()
                val buffer = ByteArray(8192)
                var total = 0
                while (true) {
                    val count = input.read(buffer)
                    if (count == -1) break
                    if (count == 0) continue
                    total += count
                    if (total > OCR_MAX_BYTES) {
                        throw OcrRequestException("Розмір фото не може перевищувати 10 МБ.")
                    }
                    output.write(buffer, 0, count)
                }
                output.toByteArray()
            } ?: throw OcrRequestException("Не вдалося відкрити фото.")
            if (bytes.isEmpty()) throw OcrRequestException("Файл порожній.")
            if (accessToken != token) throw IOException("Session changed")

            val boundary = "SmartNutrition-${UUID.randomUUID()}"
            val head = ("--$boundary\r\n" +
                    "Content-Disposition: form-data; name=\"file\"; filename=\"$filename\"\r\n" +
                    "Content-Type: $mime\r\n\r\n").toByteArray(Charsets.UTF_8)
            val tail = "\r\n--$boundary--\r\n".toByteArray(Charsets.UTF_8)
            val connection = URL(BASE_URL + "/api/ocr/label").openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "POST"
                connection.connectTimeout = 5000
                connection.readTimeout = 90000
                connection.instanceFollowRedirects = false
                connection.useCaches = false
                connection.doOutput = true
                connection.setRequestProperty("Authorization", "Bearer $token")
                connection.setRequestProperty("Accept", "application/json")
                connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
                connection.setFixedLengthStreamingMode(head.size + bytes.size + tail.size)
                connection.outputStream.use { stream ->
                    stream.write(head)
                    stream.write(bytes)
                    stream.write(tail)
                }
                val status = connection.responseCode
                if (status == 401) {
                    invalidateSession(token)
                    throw OcrRequestException("Сеанс завершено. Увійдіть повторно.")
                }
                if (accessToken != token) throw IOException("Session changed")
                if (status !in 200..299) {
                    val detail = if (status in listOf(413, 415, 422)) {
                        runCatching {
                            val raw = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                            val value = raw?.let { JSONObject(it).opt("detail") }
                            (value as? String)?.takeIf { it.isNotBlank() && it.length <= 500 }
                        }.getOrNull()
                    } else null
                    throw OcrRequestException(detail ?: when (status) {
                        413 -> "Фото завелике. Виберіть менше зображення."
                        415 -> "Підтримуються JPEG, PNG та WebP."
                        422 -> "Не вдалося надійно розпізнати текст. Спробуйте чіткіше фото етикетки."
                        429 -> "Забагато запитів. Спробуйте пізніше."
                        503 -> "Сервіс OCR недоступний. Спробуйте пізніше."
                        504 -> "Перевищено час розпізнавання. Спробуйте інше фото."
                        else -> "Не вдалося розпізнати текст (HTTP $status)."
                    })
                }
                val json = JSONObject(connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() })
                val text = json.getString("text")
                if (text.isBlank()) throw OcrRequestException("Текст не знайдено. Спробуйте чіткіше фото.")
                val languages = json.getJSONArray("languages")
                val result = ServerLabelOcr(
                    text = text,
                    languages = List(languages.length()) { languages.getString(it) },
                    requiresReview = json.getBoolean("requires_review")
                )
                if (accessToken != token) throw IOException("Session changed")
                result
            } catch (e: SocketTimeoutException) {
                throw OcrRequestException("Сервер не відповів вчасно. Спробуйте інше фото або перевірте підключення.")
            } finally {
                connection.disconnect()
            }
        }
    }

    /** Parse a temporary OCR draft; null means the label did not provide a reliable value. */
    suspend fun parseLabel(text: String): ServerLabelDraft {
        val token = accessToken ?: throw OcrRequestException("Сеанс завершено. Увійдіть повторно.")
        return withContext(Dispatchers.IO) {
            val json = try {
                JSONObject(request("POST", "/api/ocr/parse", JSONObject().put("text", text), bearerToken = token))
            } catch (e: HttpStatusException) {
                throw OcrRequestException(when (e.statusCode) {
                    401 -> "Сеанс завершено. Увійдіть повторно."
                    422 -> "Перевірте текст етикетки (від 1 до 20000 символів)."
                    else -> "Не вдалося обробити текст (HTTP ${e.statusCode})."
                })
            }
            if (accessToken != token) throw IOException("Session changed")
            fun field(key: String): String = if (json.isNull(key)) "" else json.getString(key)
            ServerLabelDraft(
                name = field("name"), brand = field("brand"), barcode = field("barcode"),
                calories = field("calories_per_100g"), protein = field("protein_per_100g"),
                fat = field("fat_per_100g"), carbs = field("carbs_per_100g"),
                hasParsedValues = listOf("calories_per_100g", "protein_per_100g", "fat_per_100g", "carbs_per_100g")
                    .any { field(it).toLabelNumber() != null }
            )
        }
    }

    /** Manual entry or a label draft explicitly reviewed by the user. */
    suspend fun createLabelProduct(draft: ServerLabelDraft, valueSource: ValueSource): Product {
        val token = accessToken ?: throw OcrRequestException("Сеанс завершено. Увійдіть повторно.")
        draft.validationError()?.let { throw OcrRequestException(it) }
        return withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("name", draft.name.trim())
                .put("brand", draft.brand.trim().takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                .put("barcode", draft.barcode.trim().takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                .put("calories_per_100g", draft.calories.toLabelNumber()!!)
                .put("protein_per_100g", draft.protein.toLabelNumber()!!)
                .put("fat_per_100g", draft.fat.toLabelNumber()!!)
                .put("carbs_per_100g", draft.carbs.toLabelNumber()!!)
                .put("category", draft.category)
                .put("value_source", valueSource.wire)
            val result = try {
                parseProduct(JSONObject(request("POST", "/api/products", body, bearerToken = token)))
            } catch (e: HttpStatusException) {
                throw OcrRequestException(when (e.statusCode) {
                    401 -> "Сеанс завершено. Увійдіть повторно."
                    409 -> "Продукт із таким штрихкодом уже існує у вашому каталозі."
                    422 -> "Перевірте заповнені поля продукту."
                    else -> "Не вдалося зберегти продукт (HTTP ${e.statusCode})."
                })
            }
            if (accessToken != token) throw IOException("Session changed")
            result
        }
    }

    /** Edit the current account's product; explicit null clears optional fields. */
    suspend fun updateProduct(original: Product, draft: ServerLabelDraft): Product {
        val token = accessToken ?: throw ProductMutationException("Сеанс завершено. Увійдіть повторно.")
        draft.editValidationError()?.let { throw ProductMutationException(it) }
        return withContext(Dispatchers.IO) {
            val body = JSONObject()
                .put("name", draft.name.trim())
                .put("brand", draft.brand.trim().takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
                .put("barcode", draft.barcode.trim().takeIf { it.isNotEmpty() } ?: JSONObject.NULL)
            if (draft.category != ProductCategories.normalize(original.category)) body.put("category", draft.category)
            // Do not resend unchanged values or overwrite their provenance on a metadata-only edit.
            val changedValues = draft.changedValues(original.nutrientsPer100g)
            changedValues.forEach { (key, value) -> body.put(key, value) }
            if (changedValues.isNotEmpty()) body.put("value_source", ValueSource.MANUAL.wire)
            val result = try {
                parseProduct(JSONObject(request("PATCH", "/api/products/${Uri.encode(original.id)}", body, bearerToken = token)))
            } catch (e: HttpStatusException) {
                throw ProductMutationException(productMutationMessage(e.statusCode))
            }
            if (accessToken != token) throw IOException("Session changed")
            result
        }
    }

    /** A successful DELETE removes the catalog item, not saved diary snapshots. */
    suspend fun deleteProduct(id: String) {
        val token = accessToken ?: throw ProductMutationException("Сеанс завершено. Увійдіть повторно.")
        withContext(Dispatchers.IO) {
            try {
                request("DELETE", "/api/products/${Uri.encode(id)}", bearerToken = token)
            } catch (e: HttpStatusException) {
                throw ProductMutationException(productMutationMessage(e.statusCode))
            }
            if (accessToken != token) throw IOException("Session changed")
        }
    }

    private fun productMutationMessage(status: Int): String = when (status) {
        401, 403 -> "Сеанс завершено або доступ заборонено. Увійдіть повторно."
        404 -> "Продукт більше не доступний. Поверніться до каталогу та оновіть його."
        409 -> "Продукт із таким штрихкодом уже існує у вашому каталозі."
        422 -> "Перевірте заповнені поля продукту."
        else -> "Не вдалося виконати дію (HTTP $status). Оновіть каталог."
    }

    // The queue keeps the original operation UUID and request bytes across retries.
    // Capture the verified account's bearer token, never the next account's token.
    internal suspend fun sendQueuedDiaryMutation(
        session: CatalogSession, method: String, entryId: String?,
        operationId: String, bodyJson: String?, expectedVersion: Int? = null
    ): ServerDiaryEntry? = withContext(Dispatchers.IO) {
        val token = catalogToken(session)
        require(UUID.fromString(operationId).toString() == operationId)
        val path = when (method) {
            "POST" -> { require(entryId == null && bodyJson != null && expectedVersion == null); "/api/diary/entries" }
            "PATCH", "DELETE" -> {
                require(!entryId.isNullOrBlank() && expectedVersion != null && expectedVersion > 0)
                require((method == "PATCH") == (bodyJson != null))
                "/api/diary/entries/${Uri.encode(entryId)}"
            }
            else -> throw IllegalArgumentException("Unsupported diary method")
        }
        val response = request(method, path, bearerToken = token,
            idempotencyKey = operationId, rawJsonBody = bodyJson, expectedVersion = expectedVersion)
        if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        if (method == "DELETE") {
            if (response.isNotEmpty()) throw IOException("Unexpected DELETE response")
            null
        } else {
            val entry = parseEntry(JSONObject(response))
            if (entry.id.isBlank() || (entryId != null && entry.id != entryId)) {
                throw IOException("Unexpected diary response")
            }
            if (method == "POST" && bodyJson != null) {
                val body = JSONObject(bodyJson)
                if (body.has("measurement_id") && !matchesDiaryMeasurement(
                        body.getString("measurement_id"), body.getDouble("grams"),
                        entry.measurementId, entry.measurementSource, entry.grams)) {
                    throw IOException("Unexpected diary measurement response")
                }
            }
            entry
        }
    }

    // Bind diary operations to the same verified owner lease as the catalog.
    suspend fun getDiaryEntriesForSession(session: CatalogSession, date: String): List<ServerDiaryEntry> =
        withContext(Dispatchers.IO) {
            val token = catalogToken(session)
            val array = JSONArray(request("GET", "/api/diary/entries?date=${Uri.encode(date)}", bearerToken = token))
            val entries = List(array.length()) { parseEntry(array.getJSONObject(it)) }
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
            entries
        }

    internal suspend fun getDiaryEntryForSession(session: CatalogSession, id: String): ServerDiaryEntry? =
        withContext(Dispatchers.IO) {
            val token = catalogToken(session)
            val entry = try {
                parseEntry(JSONObject(request("GET", "/api/diary/entries/${Uri.encode(id)}", bearerToken = token)))
            } catch (e: HttpStatusException) {
                if (e.statusCode == 404) null else throw e
            }
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
            if (entry != null && entry.id != id) throw IOException("Unexpected diary response")
            entry
        }

    suspend fun getDiarySettingsForSession(session: CatalogSession): ServerSettings = withContext(Dispatchers.IO) {
        val token = catalogToken(session)
        val settings = parseSettings(JSONObject(request("GET", "/api/settings", bearerToken = token)))
        if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        settings
    }

    suspend fun updateDiaryEntryForSession(session: CatalogSession, id: String, meal: String, grams: Double, expectedVersion: Int): Unit =
        withContext(Dispatchers.IO) {
            val token = catalogToken(session)
            val body = JSONObject().put("meal", meal).put("grams", grams)
            request("PATCH", "/api/diary/entries/${Uri.encode(id)}", body, bearerToken = token, expectedVersion = expectedVersion)
            if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
        }

    suspend fun deleteDiaryEntryForSession(session: CatalogSession, id: String, expectedVersion: Int): Unit = withContext(Dispatchers.IO) {
        val token = catalogToken(session)
        request("DELETE", "/api/diary/entries/${Uri.encode(id)}", bearerToken = token, expectedVersion = expectedVersion)
        if (!isCatalogSessionCurrent(session)) throw IOException("Session changed")
    }

    suspend fun getDiaryEntries(date: String): List<ServerDiaryEntry> = withContext(Dispatchers.IO) {
        val array = JSONArray(get("/api/diary/entries?date=${Uri.encode(date)}"))
        List(array.length()) { index -> parseEntry(array.getJSONObject(index)) }
    }

    suspend fun addDiaryEntry(productId: String, date: String, meal: String, grams: Double): ServerDiaryEntry = withContext(Dispatchers.IO) {
        val body = JSONObject().put("product_id", productId).put("date", date).put("meal", meal).put("grams", grams)
        parseEntry(JSONObject(request("POST", "/api/diary/entries", body)))
    }

    suspend fun updateDiaryEntry(id: String, meal: String, grams: Double): ServerDiaryEntry = withContext(Dispatchers.IO) {
        val body = JSONObject().put("meal", meal).put("grams", grams)
        parseEntry(JSONObject(request("PATCH", "/api/diary/entries/${Uri.encode(id)}", body)))
    }

    suspend fun deleteDiaryEntry(id: String): Unit = withContext(Dispatchers.IO) {
        request("DELETE", "/api/diary/entries/${Uri.encode(id)}")
        Unit
    }

    // Read-only analytics of saved diary snapshots for an inclusive date range.
    suspend fun getHistory(startDate: String, endDate: String): ServerHistory = withContext(Dispatchers.IO) {
        val json = JSONObject(get("/api/analytics/history?start_date=${Uri.encode(startDate)}&end_date=${Uri.encode(endDate)}"))
        val days = json.getJSONArray("days")
        ServerHistory(
            startDate = json.getString("start_date"),
            endDate = json.getString("end_date"),
            entryCount = json.getInt("entry_count"),
            activeDays = json.getInt("active_days"),
            nutrients = parseAnalyticsTotals(json.getJSONObject("totals")),
            days = List(days.length()) { index ->
                val day = days.getJSONObject(index)
                ServerHistoryDay(
                    date = day.getString("date"),
                    entryCount = day.getInt("entry_count"),
                    mealCount = day.getInt("meal_count"),
                    nutrients = parseAnalyticsTotals(day.getJSONObject("totals"))
                )
            }
        )
    }

    private fun parseAnalyticsTotals(json: JSONObject): Nutrients = Nutrients(
        caloriesKcal = json.getDouble("calories"),
        proteinGrams = json.getDouble("protein"),
        fatGrams = json.getDouble("fat"),
        carbsGrams = json.getDouble("carbs")
    )

    suspend fun getRecipes(): List<ServerRecipe> = withContext(Dispatchers.IO) {
        val array = JSONArray(get("/api/recipes"))
        List(array.length()) { parseRecipe(array.getJSONObject(it)) }
    }

    suspend fun getRecipe(id: String): ServerRecipe = withContext(Dispatchers.IO) {
        parseRecipe(JSONObject(get("/api/recipes/${Uri.encode(id)}")))
    }

    suspend fun saveRecipe(id: String?, name: String, description: String, prepMinutes: Int,
                           servings: Int, ingredients: List<ServerRecipeIngredient>?): ServerRecipe = withContext(Dispatchers.IO) {
        val body = JSONObject().put("name", name).put("description", description)
            .put("prep_minutes", prepMinutes).put("servings", servings)
        if (ingredients != null) {
            val array = JSONArray()
            ingredients.forEach { ingredient ->
                array.put(JSONObject().put("product_id", requireNotNull(ingredient.productId)).put("grams", ingredient.grams))
            }
            body.put("ingredients", array)
        }
        val result = if (id == null) {
            require(ingredients != null)
            request("POST", "/api/recipes", body)
        } else request("PATCH", "/api/recipes/${Uri.encode(id)}", body)
        parseRecipe(JSONObject(result))
    }

    suspend fun deleteRecipe(id: String): Unit = withContext(Dispatchers.IO) {
        request("DELETE", "/api/recipes/${Uri.encode(id)}")
        Unit
    }

    // Same snapshot representation as the existing web client; one diary entry per recipe portion.
    suspend fun addRecipeToDiary(recipe: ServerRecipe, date: String, meal: String): ServerDiaryEntry = withContext(Dispatchers.IO) {
        require(recipe.grams.isFinite() && recipe.grams > 0.0 && recipe.grams <= 10000.0)
        val factor = 100.0 / recipe.grams
        val product = JSONObject().put("name", recipe.name).put("brand", JSONObject.NULL)
            .put("calories_per_100g", recipe.nutrients.caloriesKcal * factor)
            .put("protein_per_100g", recipe.nutrients.proteinGrams * factor)
            .put("fat_per_100g", recipe.nutrients.fatGrams * factor)
            .put("carbs_per_100g", recipe.nutrients.carbsGrams * factor)
        val body = JSONObject().put("date", date).put("meal", meal).put("grams", recipe.grams)
            .put("custom_product", product)
        parseEntry(JSONObject(request("POST", "/api/diary/entries", body)))
    }

    private fun parseRecipe(json: JSONObject): ServerRecipe {
        val array = json.getJSONArray("ingredients")
        return ServerRecipe(
            id = json.getString("id"), name = json.getString("name"),
            description = json.getString("description"), prepMinutes = json.getInt("prep_minutes"),
            servings = json.getInt("servings"), grams = json.getDouble("grams"),
            nutrients = Nutrients(json.getDouble("calories"), json.getDouble("protein"),
                json.getDouble("fat"), json.getDouble("carbs")),
            ingredients = List(array.length()) { index ->
                val item = array.getJSONObject(index)
                ServerRecipeIngredient(if (item.isNull("product_id")) null else item.getString("product_id"),
                    item.getString("name"), item.getDouble("grams"))
            }
        )
    }

    private fun parseEntry(json: JSONObject): ServerDiaryEntry = ServerDiaryEntry(
        id = json.getString("id"),
        productId = if (json.isNull("product_id")) null else json.getString("product_id"),
        name = json.getString("name"), date = json.getString("date"),
        meal = json.getString("meal"), grams = json.getDouble("grams"),
        nutrients = Nutrients(json.getDouble("calories"), json.getDouble("protein"),
            json.getDouble("fat"), json.getDouble("carbs")),
        version = json.getInt("version").also { require(it > 0) },
        measurementId = if (json.isNull("measurement_id")) null else json.getString("measurement_id"),
        measurementSource = if (json.isNull("measurement_source")) null else json.getString("measurement_source")
    )

    internal class HttpStatusException(val statusCode: Int, val diaryVersionConflict: Boolean = false) : IOException("HTTP $statusCode")

    private fun get(path: String): String = request("GET", path)

    private fun request(
        method: String,
        path: String,
        body: JSONObject? = null,
        accept: String = "application/json",
        bearerToken: String? = accessToken,
        readTimeoutMillis: Int = 10000,
        idempotencyKey: String? = null,
        rawJsonBody: String? = null,
        expectedVersion: Int? = null
    ): String {
        require(body == null || rawJsonBody == null)
        val connection = URL(BASE_URL + path).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5000
            connection.readTimeout = readTimeoutMillis
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("Accept", accept)
            val publicEndpoint = path == "/health" || path == "/api/auth/login" || path == "/api/auth/register"
            if (!publicEndpoint && !bearerToken.isNullOrBlank()) {
                connection.setRequestProperty("Authorization", "Bearer $bearerToken")
            }
            if (idempotencyKey != null) connection.setRequestProperty("Idempotency-Key", idempotencyKey)
            if (expectedVersion != null) connection.setRequestProperty("X-Expected-Version", expectedVersion.toString())
            val jsonBody = rawJsonBody ?: body?.toString()
            if (jsonBody != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                connection.outputStream.use { it.write(jsonBody.toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            if (code == 401 && !publicEndpoint && !bearerToken.isNullOrBlank()) {
                invalidateSession(bearerToken)
            }
            if (code !in 200..299) {
                val versionConflict = if (code == 409 && path.startsWith("/api/diary/entries/")) {
                    try {
                        val error = connection.errorStream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                        error != null && JSONObject(error).optJSONObject("detail")?.optString("code") == "DIARY_VERSION_CONFLICT"
                    } catch (_: Exception) { false }
                } else false
                throw HttpStatusException(code, versionConflict)
            }
            if (code == 204) return ""
            return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun parseProduct(json: JSONObject): Product {
        val brand = if (json.isNull("brand")) "" else json.optString("brand")
        return Product(
            id = json.getString("id"),
            name = json.getString("name"),
            category = ProductCategories.normalize(json.optString("category", ProductCategories.OTHER)),
            nutrientsPer100g = Nutrients(
                caloriesKcal = json.getDouble("calories_per_100g"),
                proteinGrams = json.getDouble("protein_per_100g"),
                fatGrams = json.getDouble("fat_per_100g"),
                carbsGrams = json.getDouble("carbs_per_100g")
            ),
            source = SOURCE,
            verified = false,
            barcode = if (json.isNull("barcode")) null else json.getString("barcode"),
            brand = brand.takeIf { it.isNotBlank() },
            valueSource = ValueSource.fromWire(json.optString("value_source", "unknown"))
        )
    }
}

/** Read claims only from a token already verified by the server and stored
 * with its verified owner in authenticated local storage. Not JWT signature verification.
 */
private fun verifiedJwtExpiry(token: String, ownerId: String): Long? = try {
    val parts = token.split('.')
    require(parts.size == 3 && parts.all { it.isNotBlank() })
    val claims = JSONObject(String(Base64.getUrlDecoder().decode(parts[1]), Charsets.UTF_8))
    require(ownerId.isNotBlank() && claims.getString("sub") == ownerId)
    val seconds = claims.getLong("exp")
    require(seconds > 0 && seconds <= Long.MAX_VALUE / 1000L)
    seconds * 1000L
} catch (_: Exception) { null }

private data class StoredSession(
    val token: String,
    val user: ServerUser? = null,
    val verifiedAtMillis: Long = 0L
)

/** The token is encrypted with a non-exportable Android Keystore key.
 * Only ciphertext is stored in private storage excluded from Android backup.
 */
private class SessionStorage(context: Context) {
    private val file = AtomicFile(File(context.noBackupFilesDir, "smartnutrition-session.bin"))
    private val alias = "smartnutrition.session.aes.v1"

    private fun key(create: Boolean): SecretKey? {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val existing = store.getKey(alias, null) as? SecretKey
        if (existing != null || !create) return existing
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build())
            generateKey()
        }
    }

    fun read(): StoredSession? {
        val bytes = try {
            file.openRead().use { it.readBytes() }
        } catch (e: FileNotFoundException) {
            if (file.baseFile.exists()) throw e
            return null
        }
        return try {
            val ivSize = bytes.firstOrNull()?.toInt()?.and(0xff) ?: 0
            if (ivSize != 12 || bytes.size < 1 + ivSize + 16) {
                throw GeneralSecurityException("Invalid stored session")
            }
            val secret = key(create = false) ?: throw GeneralSecurityException("Session key missing")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, secret, GCMParameterSpec(128, bytes.copyOfRange(1, 1 + ivSize)))
            val payload = cipher.doFinal(bytes.copyOfRange(1 + ivSize, bytes.size)).toString(Charsets.UTF_8)
            if (payload.isBlank()) throw GeneralSecurityException("Empty stored session")
            if (!payload.startsWith("{")) {
                // Old encrypted files contain only a JWT; online migration required.
                StoredSession(payload)
            } else {
                val record = JSONObject(payload)
                require(record.getInt("version") == 2)
                val token = record.getString("token")
                val user = ServerUser(record.getString("id"), record.getString("email"), record.getString("name"))
                val verifiedAt = record.getLong("verified_at")
                require(token.isNotBlank() && user.id.isNotBlank() && verifiedAt > 0L)
                StoredSession(token, user, verifiedAt)
            }
        } catch (e: Exception) {
            if (e !is GeneralSecurityException && e !is org.json.JSONException && e !is IllegalArgumentException) throw e
            // Corrupt or no longer decryptable: require a fresh login.
            clear()
            null
        }
    }

    fun write(session: StoredSession) {
        val user = requireNotNull(session.user)
        val payload = JSONObject().put("version", 2).put("token", session.token)
            .put("id", user.id).put("email", user.email).put("name", user.name)
            .put("verified_at", session.verifiedAtMillis).toString()
        val secret = checkNotNull(key(create = true))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, secret)
        val iv = cipher.iv
        check(iv.size == 12)
        val encrypted = cipher.doFinal(payload.toByteArray(Charsets.UTF_8))
        val stream = file.startWrite()
        try {
            stream.write(byteArrayOf(iv.size.toByte()))
            stream.write(iv)
            stream.write(encrypted)
            file.finishWrite(stream)
        } catch (e: Exception) {
            file.failWrite(stream)
            throw e
        }
    }

    fun clear() {
        file.delete()
        if (file.baseFile.exists() || File(file.baseFile.path + ".bak").exists() ||
            File(file.baseFile.path + ".new").exists()) {
            throw IOException("Could not remove saved session")
        }
    }
}

data class ServerWeightMeasurement(
    val id: String,
    val measurementId: String,
    val deviceId: String,
    val grams: Double,
    val source: String,
    val createdAt: java.time.Instant
)

data class ServerUser(
    val id: String,
    val email: String,
    val name: String,
    val avatarVersion: String? = null
)

class AvatarRequestException(message: String) : IOException(message)

/** Server-owned account settings, shared by Web and Android. */
data class ServerSettings(
    val calories: Double,
    val protein: Double,
    val carbs: Double,
    val fat: Double
)

/** Values are the saved server snapshot, not a calculation from today's catalog. */
data class ServerDiaryEntry(
    val id: String, val productId: String?, val name: String, val date: String,
    val meal: String, val grams: Double, val nutrients: Nutrients, val version: Int? = null,
    val measurementId: String? = null, val measurementSource: String? = null
)

val serverMeals = listOf("Сніданок", "Обід", "Вечеря", "Перекус")

/** Recipe totals and mass are for one serving, according to the server. */
data class ServerRecipe(
    val id: String, val name: String, val description: String, val prepMinutes: Int,
    val servings: Int, val grams: Double, val nutrients: Nutrients,
    val ingredients: List<ServerRecipeIngredient>
)

data class ServerRecipeIngredient(val productId: String?, val name: String, val grams: Double)

/** The backend supplies every calendar day, including days without records. */
data class ServerHistory(
    val startDate: String, val endDate: String, val entryCount: Int,
    val activeDays: Int, val nutrients: Nutrients, val days: List<ServerHistoryDay>
)

data class ServerHistoryDay(
    val date: String, val entryCount: Int, val mealCount: Int, val nutrients: Nutrients
)

/** Advisor reads the server diary and identifies the source of meal ideas. */
data class ServerAdvisor(
    val date: String, val entryCount: Int, val mealCount: Int,
    val entries: List<AdvisorDiaryEntry>, val ideas: List<AdvisorMealIdea>, val source: String
)
data class AdvisorDiaryEntry(val name: String, val meal: String)
data class AdvisorMealIdea(val title: String, val description: String)
data class AdvisorContextIdea(val title: String, val description: String, val ingredients: List<String>)
data class ServerAdvisorContext(
    val date: String, val entryCount: Int, val mealCount: Int, val cuisine: String,
    val summary: String, val source: String, val ideas: List<AdvisorContextIdea>
)

/** Temporary chat messages; no chat history is written to disk. */
data class AdvisorChatMessage(val role: String, val content: String)
data class ServerAdvisorChat(val reply: String, val source: String, val model: String)
class AdvisorChatException(message: String) : IOException(message)

/** Respect backend limits without breaking user/assistant alternation. */
private fun recentAdvisorMessages(messages: List<AdvisorChatMessage>): List<AdvisorChatMessage> {
    require(messages.isNotEmpty() && messages.size % 2 == 1)
    require(messages.withIndex().all { (index, message) ->
        message.role == (if (index % 2 == 0) "user" else "assistant") &&
                message.content.isNotBlank() && message.content.length <= 3000
    })
    var recent = messages.takeLast(13)
    while (recent.sumOf { it.content.length } > 8000 && recent.size > 1) {
        recent = recent.drop(2)
    }
    return recent
}

/** OCR is a draft only; the user must verify the extracted text. */
data class ServerLabelOcr(val text: String, val languages: List<String>, val requiresReview: Boolean)
class OcrRequestException(message: String) : IOException(message)
class ProductMutationException(message: String) : IOException(message)

/** Editable values; missing numbers remain empty rather than becoming zero. */
data class ServerLabelDraft(
    val name: String = "", val brand: String = "", val barcode: String = "",
    val calories: String = "", val protein: String = "", val fat: String = "", val carbs: String = "",
    // Set only by a successful label parser response containing numeric values.
    val hasParsedValues: Boolean = false,
    val category: String = ProductCategories.OTHER
) {
    /** Only changed numeric values; call after edit validation. */
    fun changedValues(original: Nutrients): Map<String, Double> = buildMap {
        if (calories.toLabelNumber()!! != original.caloriesKcal) put("calories_per_100g", calories.toLabelNumber()!!)
        if (protein.toLabelNumber()!! != original.proteinGrams) put("protein_per_100g", protein.toLabelNumber()!!)
        if (fat.toLabelNumber()!! != original.fatGrams) put("fat_per_100g", fat.toLabelNumber()!!)
        if (carbs.toLabelNumber()!! != original.carbsGrams) put("carbs_per_100g", carbs.toLabelNumber()!!)
    }

    // Existing Web products may contain values accepted by the server but not by
    // the stricter OCR/new-product form. Editing uses the server's own contract.
    fun editValidationError(): String? {
        if (!ProductCategories.isKnown(category)) return "Оберіть коректну категорію."
        if (name.isBlank() || name.trim().length > 160) return "Вкажіть назву продукту (до 160 символів)."
        if (brand.trim().length > 160) return "Назва бренду надто довга."
        val code = barcode.trim()
        if (code.isNotEmpty() && !Regex("(?:[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})").matches(code))
            return "Штрихкод має містити 8, 12, 13 або 14 цифр."
        if (listOf(calories, protein, fat, carbs).any { raw ->
                raw.toLabelNumber()?.let { it < 0.0 } ?: true
            }) return "Вкажіть коректні невід’ємні числові значення."
        return null
    }

    fun validationError(): String? {
        if (!ProductCategories.isKnown(category)) return "Оберіть коректну категорію."
        if (name.isBlank() || name.trim().length > 160) return "Вкажіть назву продукту (до 160 символів)."
        if (brand.trim().length > 160) return "Назва бренду надто довга."
        val code = barcode.trim()
        if (code.isNotEmpty()) {
            if (!Regex("(?:[0-9]{8}|[0-9]{12}|[0-9]{13}|[0-9]{14})").matches(code))
                return "Перевірте формат штрихкоду."
            val sum = code.dropLast(1).reversed().mapIndexed { i, c -> (c - '0') * if (i % 2 == 0) 3 else 1 }.sum()
            if ((10 - sum % 10) % 10 != code.last() - '0') return "Перевірте контрольну цифру штрихкоду."
        }
        val fields = listOf(calories to 900.0, protein to 100.0, fat to 100.0, carbs to 100.0)
        if (fields.any { (raw, max) -> raw.toLabelNumber()?.let { it < 0 || it > max } ?: true })
            return "Заповніть усі числові поля коректними значеннями на 100 г."
        return null
    }
}

private fun String.toLabelNumber(): Double? = trim().replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
