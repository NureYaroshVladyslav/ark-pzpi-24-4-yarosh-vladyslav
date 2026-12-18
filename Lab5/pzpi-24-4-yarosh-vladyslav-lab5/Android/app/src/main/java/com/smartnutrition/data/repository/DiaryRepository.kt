package com.smartnutrition.data.repository

import com.smartnutrition.data.local.dao.DiaryCacheDao
import com.smartnutrition.data.local.entity.CachedDiaryEntryEntity
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.data.remote.ServerDiaryEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.LocalDate

data class DiaryLoadResult(val entries: List<ServerDiaryEntry>, val cachedAtMillis: Long? = null,
    val cacheWriteFailed: Boolean = false)
class NoSavedDiaryException : IOException("No saved diary for this date")

class DiaryRepository(private val dao: DiaryCacheDao) {
    suspend fun load(session: NutritionApi.CatalogSession, date: String): DiaryLoadResult {
        require(LocalDate.parse(date).toString() == date)
        checkSession(session)
        if (session.offlineOnly) return readCache(session, date)
        val entries = try {
            NutritionApi.getDiaryEntriesForSession(session, date)
        } catch (e: IOException) {
            if (e !is SocketException && e !is SocketTimeoutException && e !is UnknownHostException) throw e
            return readCache(session, date)
        }
        checkSession(session)
        require(entries.all { it.date == date && it.id.isNotBlank() })
        require(entries.map { it.id }.distinct().size == entries.size)
        val saved = try {
            dao.replaceSnapshot(session.ownerId, date, entries.mapIndexed { index, entry ->
                CachedDiaryEntryEntity.fromEntry(session.ownerId, entry, index)
            }, System.currentTimeMillis())
            true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { false }
        checkSession(session)
        return DiaryLoadResult(entries, cacheWriteFailed = !saved)
    }

    private suspend fun readCache(session: NutritionApi.CatalogSession, date: String): DiaryLoadResult {
        checkSession(session)
        val snapshot = dao.readSnapshot(session.ownerId, date)
        checkSession(session)
        if (snapshot == null) throw NoSavedDiaryException()
        return DiaryLoadResult(snapshot.entries.map { it.toEntry() }, snapshot.fetchedAtMillis)
    }

    private suspend fun checkSession(session: NutritionApi.CatalogSession) {
        currentCoroutineContext().ensureActive()
        if (!NutritionApi.isCatalogSessionCurrent(session)) throw IOException("Session changed")
    }
}
