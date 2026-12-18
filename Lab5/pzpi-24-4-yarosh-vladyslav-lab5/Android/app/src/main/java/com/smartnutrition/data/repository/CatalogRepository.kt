package com.smartnutrition.data.repository

import com.smartnutrition.data.local.dao.CatalogCacheDao
import com.smartnutrition.data.local.entity.CachedProductEntity
import com.smartnutrition.data.remote.NutritionApi
import com.smartnutrition.domain.model.Product
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** The timestamp is present only when displaying a previously saved snapshot. */
data class CatalogLoadResult(
    val products: List<Product>,
    val cachedAtMillis: Long? = null,
    val cacheWriteFailed: Boolean = false
)

data class CatalogProductResult(
    val product: Product,
    val cachedAtMillis: Long? = null
)

class CatalogRepository(private val dao: CatalogCacheDao) {
    suspend fun loadProduct(ownerId: String, productId: String): CatalogProductResult {
        require(productId.isNotBlank())
        val session = NutritionApi.requireCatalogSession(ownerId)
        if (session.offlineOnly) {
            val snapshot = dao.readSnapshot(session.ownerId) ?: throw IOException("No saved catalog")
            val cached = snapshot.products.firstOrNull { it.productId == productId }
                ?: throw IOException("No saved product")
            checkSession(session)
            return CatalogProductResult(cached.toProduct(), snapshot.fetchedAtMillis)
        }
        val product = try {
            NutritionApi.getProductForCatalog(session, productId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // Only transport failures allow access to an existing, account-specific snapshot.
            if (e !is SocketException && e !is SocketTimeoutException && e !is UnknownHostException) throw e
            checkSession(session)
            val snapshot = dao.readSnapshot(session.ownerId) ?: throw e
            val cached = snapshot.products.firstOrNull { it.productId == productId } ?: throw e
            checkSession(session)
            return CatalogProductResult(cached.toProduct(), snapshot.fetchedAtMillis)
        }
        checkSession(session)
        // A single detail response must not replace or re-date a complete catalog snapshot.
        return CatalogProductResult(product)
    }

    suspend fun load(ownerId: String): CatalogLoadResult {
        val session = NutritionApi.requireCatalogSession(ownerId)
        if (session.offlineOnly) {
            val snapshot = dao.readSnapshot(session.ownerId) ?: throw IOException("No saved catalog")
            checkSession(session)
            return CatalogLoadResult(snapshot.products.map { it.toProduct() }, snapshot.fetchedAtMillis)
        }
        val products = try {
            NutritionApi.getProductsForCatalog(session)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            // HTTP 401/403/404/500, parse errors and session changes are not
            // connectivity errors and must never unlock a stored snapshot.
            if (e !is SocketException && e !is SocketTimeoutException && e !is UnknownHostException) throw e
            checkSession(session)
            val snapshot = dao.readSnapshot(session.ownerId) ?: throw e
            checkSession(session)
            return CatalogLoadResult(snapshot.products.map { it.toProduct() }, snapshot.fetchedAtMillis)
        }
        checkSession(session)
        val saved = try {
            dao.replaceSnapshot(
                session.ownerId,
                products.mapIndexed { index, product ->
                    CachedProductEntity.fromProduct(session.ownerId, product, index)
                },
                System.currentTimeMillis()
            )
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Preserve the valid online result; Room's transaction rolls back on failure.
            false
        }
        checkSession(session)
        return CatalogLoadResult(products, cacheWriteFailed = !saved)
    }

    private suspend fun checkSession(session: NutritionApi.CatalogSession) {
        currentCoroutineContext().ensureActive()
        if (!NutritionApi.isCatalogSessionCurrent(session)) throw IOException("Session changed")
    }
}
