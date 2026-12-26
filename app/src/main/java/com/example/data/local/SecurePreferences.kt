package com.example.data.local

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.model.OwnerSession
import com.example.data.model.PricingConfig
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.security.MessageDigest
import java.security.SecureRandom

private val Context.shyamPrintDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "shyamprint_settings"
)

data class AppPreferencesState(
    val hasOwnerAccount: Boolean = false,
    val isLoggedIn: Boolean = false,
    val ownerName: String = "",
    val ownerEmail: String = "",
    val shopName: String = "ShyamPrint Main Studio",
    val activeShopId: String = "SP-SHOP-001",
    val backendBaseUrl: String = "",
    val customerWebUrl: String = "https://shyamprint.app",
    val authToken: String = "",
    val isServerAuthenticated: Boolean = false,
    val autoRefreshEnabled: Boolean = true,
    val pricing: PricingConfig = PricingConfig()
)

class SecurePreferences(private val context: Context) {

    private object Keys {
        val OWNER_NAME = stringPreferencesKey("owner_name")
        val OWNER_EMAIL = stringPreferencesKey("owner_email")
        val OWNER_PASSWORD_HASH = stringPreferencesKey("owner_password_hash")
        val OWNER_PASSWORD_SALT = stringPreferencesKey("owner_password_salt")
        val SHOP_NAME = stringPreferencesKey("shop_name")
        val ACTIVE_SHOP_ID = stringPreferencesKey("active_shop_id")
        val IS_LOGGED_IN = booleanPreferencesKey("is_logged_in")
        val BACKEND_BASE_URL = stringPreferencesKey("backend_base_url")
        val CUSTOMER_WEB_URL = stringPreferencesKey("customer_web_url")
        val AUTH_TOKEN = stringPreferencesKey("auth_token")
        val IS_SERVER_AUTH = booleanPreferencesKey("is_server_auth")
        val AUTO_REFRESH = booleanPreferencesKey("auto_refresh")
        val BW_PRICE = doublePreferencesKey("bw_price")
        val COLOR_PRICE = doublePreferencesKey("color_price")
        val DUPLEX_DISCOUNT = doublePreferencesKey("duplex_discount")
    }

    val stateFlow: Flow<AppPreferencesState> = context.shyamPrintDataStore.data.map { prefs ->
        val hash = prefs[Keys.OWNER_PASSWORD_HASH].orEmpty()
        AppPreferencesState(
            hasOwnerAccount = hash.isNotBlank(),
            isLoggedIn = prefs[Keys.IS_LOGGED_IN] ?: false,
            ownerName = prefs[Keys.OWNER_NAME].orEmpty(),
            ownerEmail = prefs[Keys.OWNER_EMAIL].orEmpty(),
            shopName = prefs[Keys.SHOP_NAME] ?: "ShyamPrint Main Studio",
            activeShopId = prefs[Keys.ACTIVE_SHOP_ID] ?: "SP-SHOP-001",
            backendBaseUrl = prefs[Keys.BACKEND_BASE_URL].orEmpty(),
            customerWebUrl = prefs[Keys.CUSTOMER_WEB_URL] ?: "https://shyamprint.app",
            authToken = prefs[Keys.AUTH_TOKEN].orEmpty(),
            isServerAuthenticated = prefs[Keys.IS_SERVER_AUTH] ?: false,
            autoRefreshEnabled = prefs[Keys.AUTO_REFRESH] ?: true,
            pricing = PricingConfig(
                bwPerPage = prefs[Keys.BW_PRICE] ?: 2.0,
                colorPerPage = prefs[Keys.COLOR_PRICE] ?: 10.0,
                duplexDiscountPercent = prefs[Keys.DUPLEX_DISCOUNT] ?: 10.0
            )
        )
    }

    suspend fun getSnapshot(): AppPreferencesState = stateFlow.first()

    suspend fun registerLocalOwner(
        name: String,
        email: String,
        shopName: String,
        password: String
    ): OwnerSession {
        val saltBytes = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val saltB64 = Base64.encodeToString(saltBytes, Base64.NO_WRAP)
        val hashB64 = hashPassword(password, saltBytes)

        context.shyamPrintDataStore.edit { prefs ->
            prefs[Keys.OWNER_NAME] = name.trim()
            prefs[Keys.OWNER_EMAIL] = email.trim().lowercase()
            prefs[Keys.OWNER_PASSWORD_SALT] = saltB64
            prefs[Keys.OWNER_PASSWORD_HASH] = hashB64
            prefs[Keys.SHOP_NAME] = shopName.trim().ifBlank { "ShyamPrint Main Studio" }
            prefs[Keys.IS_LOGGED_IN] = true
            prefs[Keys.IS_SERVER_AUTH] = false
            prefs[Keys.AUTH_TOKEN] = ""
        }
        return OwnerSession(
            ownerName = name.trim(),
            ownerEmail = email.trim().lowercase(),
            shopName = shopName.trim().ifBlank { "ShyamPrint Main Studio" },
            isServerAuthenticated = false
        )
    }

    suspend fun verifyLocalOwnerLogin(email: String, password: String): Result<OwnerSession> {
        val prefs = context.shyamPrintDataStore.data.first()
        val storedEmail = prefs[Keys.OWNER_EMAIL].orEmpty()
        val storedSalt = prefs[Keys.OWNER_PASSWORD_SALT].orEmpty()
        val storedHash = prefs[Keys.OWNER_PASSWORD_HASH].orEmpty()

        if (storedHash.isBlank() || storedSalt.isBlank()) {
            return Result.failure(IllegalStateException("No owner account exists yet. Please create an owner account first."))
        }
        if (!storedEmail.equals(email.trim(), ignoreCase = true)) {
            return Result.failure(IllegalArgumentException("Email does not match the registered owner account."))
        }
        val saltBytes = Base64.decode(storedSalt, Base64.NO_WRAP)
        val computedHash = hashPassword(password, saltBytes)
        if (!MessageDigest.isEqual(computedHash.toByteArray(), storedHash.toByteArray())) {
            return Result.failure(IllegalArgumentException("Incorrect password. Please try again."))
        }
        context.shyamPrintDataStore.edit { editable ->
            editable[Keys.IS_LOGGED_IN] = true
        }
        return Result.success(
            OwnerSession(
                ownerName = prefs[Keys.OWNER_NAME].orEmpty(),
                ownerEmail = storedEmail,
                shopName = prefs[Keys.SHOP_NAME] ?: "ShyamPrint Main Studio",
                authToken = prefs[Keys.AUTH_TOKEN].orEmpty(),
                isServerAuthenticated = prefs[Keys.IS_SERVER_AUTH] ?: false
            )
        )
    }

    suspend fun saveServerSession(
        ownerName: String,
        ownerEmail: String,
        shopName: String,
        token: String,
        backendUrl: String
    ) {
        context.shyamPrintDataStore.edit { prefs ->
            prefs[Keys.OWNER_NAME] = ownerName
            prefs[Keys.OWNER_EMAIL] = ownerEmail
            prefs[Keys.SHOP_NAME] = shopName
            prefs[Keys.AUTH_TOKEN] = token
            prefs[Keys.BACKEND_BASE_URL] = backendUrl.trimEnd('/')
            prefs[Keys.IS_SERVER_AUTH] = true
            prefs[Keys.IS_LOGGED_IN] = true
        }
    }

    suspend fun signOut() {
        context.shyamPrintDataStore.edit { prefs ->
            prefs[Keys.IS_LOGGED_IN] = false
            prefs[Keys.AUTH_TOKEN] = ""
            prefs[Keys.IS_SERVER_AUTH] = false
        }
    }

    suspend fun updateActiveShop(shopId: String, shopName: String) {
        context.shyamPrintDataStore.edit { prefs ->
            prefs[Keys.ACTIVE_SHOP_ID] = shopId
            prefs[Keys.SHOP_NAME] = shopName
        }
    }

    suspend fun updateUrls(backendUrl: String, customerWebUrl: String) {
        context.shyamPrintDataStore.edit { prefs ->
            prefs[Keys.BACKEND_BASE_URL] = backendUrl.trim().trimEnd('/')
            prefs[Keys.CUSTOMER_WEB_URL] = customerWebUrl.trim().trimEnd('/')
                .ifBlank { "https://shyamprint.app" }
        }
    }

    suspend fun updateAutoRefresh(enabled: Boolean) {
        context.shyamPrintDataStore.edit { prefs ->
            prefs[Keys.AUTO_REFRESH] = enabled
        }
    }

    suspend fun updatePricing(pricing: PricingConfig) {
        context.shyamPrintDataStore.edit { prefs ->
            prefs[Keys.BW_PRICE] = pricing.bwPerPage.coerceAtLeast(0.5)
            prefs[Keys.COLOR_PRICE] = pricing.colorPerPage.coerceAtLeast(1.0)
            prefs[Keys.DUPLEX_DISCOUNT] = pricing.duplexDiscountPercent.coerceIn(0.0, 50.0)
        }
    }

    private fun hashPassword(password: String, salt: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256")
        // Multi-round salted stretching so passwords are never stored weakly
        var current = salt + password.toByteArray(Charsets.UTF_8)
        repeat(10_000) {
            digest.reset()
            digest.update(salt)
            current = digest.digest(current)
        }
        return Base64.encodeToString(current, Base64.NO_WRAP)
    }
}
