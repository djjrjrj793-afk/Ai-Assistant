package com.jarvis.assistant.connectors

import android.content.Context
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

interface SecretStorage {
    fun get(key: String): String?
    /** A null value removes the key. */
    fun put(key: String, value: String?)
}

class MemorySecretStorage : SecretStorage {
    private val map = HashMap<String, String>()
    @Synchronized override fun get(key: String): String? = map[key]
    @Synchronized override fun put(key: String, value: String?) { if (value == null) map.remove(key) else map[key] = value }
}

/** AES-256 encrypted storage. Creation can fail on broken keystores; callers must then refuse to store secrets. */
class EncryptedSecretStorage private constructor(private val prefs: android.content.SharedPreferences) : SecretStorage {
    override fun get(key: String): String? = prefs.getString(key, null)
    override fun put(key: String, value: String?) {
        prefs.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    }

    companion object {
        fun create(context: Context): EncryptedSecretStorage? = try {
            val master = MasterKey.Builder(context.applicationContext).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
            EncryptedSecretStorage(
                EncryptedSharedPreferences.create(
                    context.applicationContext, "jarvis_connector_secrets", master,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            )
        } catch (_: Exception) { null }
    }
}

sealed class ConnectorStatus {
    object NotConfigured : ConnectorStatus()
    /** A credential is stored but has not passed a real check (or cannot be checked). */
    object SavedUnverified : ConnectorStatus()
    data class Connected(val verifiedAtMs: Long) : ConnectorStatus()
    data class Failed(val reason: String, val atMs: Long) : ConnectorStatus()
    object OAuthRequired : ConnectorStatus()

    val isConnected: Boolean get() = this is Connected
}

/**
 * Holds connector credentials and their verification state. A connector is [ConnectorStatus.Connected] ONLY after
 * [recordVerified] was called for the currently stored credential; saving a new credential clears that proof.
 */
class ConnectorStore(
    private val storage: SecretStorage,
    private val clock: () -> Long = System::currentTimeMillis
) {
    private fun k(id: String, field: String) = "connector.$id.$field"

    /** Validates and stores the credential. Returns an error message, or null on success. */
    @Synchronized
    fun save(spec: ConnectorSpec, secret: String, baseUrl: String? = null): String? {
        if (spec.auth == AuthKind.OAUTH_REQUIRED) return "${spec.name} needs an OAuth sign-in that is not built into this app."
        val trimmed = secret.trim()
        ConnectorInput.validateSecret(trimmed)?.let { return it }
        var normalizedUrl: String? = null
        if (spec.auth == AuthKind.SECRET_AND_URL) {
            normalizedUrl = baseUrl?.let { ConnectorInput.normalizeBaseUrl(it) } ?: return "Enter a valid http(s) address, e.g. https://homeassistant.local:8123"
        }
        storage.put(k(spec.id, "secret"), trimmed)
        storage.put(k(spec.id, "url"), normalizedUrl)
        storage.put(k(spec.id, "verified_at"), null)
        storage.put(k(spec.id, "error"), null)
        storage.put(k(spec.id, "error_at"), null)
        return null
    }

    @Synchronized fun secret(id: String): String? = storage.get(k(id, "secret"))
    @Synchronized fun baseUrl(id: String): String? = storage.get(k(id, "url"))

    @Synchronized
    fun recordVerified(id: String) {
        if (secret(id) == null) return
        storage.put(k(id, "verified_at"), clock().toString())
        storage.put(k(id, "error"), null)
        storage.put(k(id, "error_at"), null)
    }

    @Synchronized
    fun recordFailure(id: String, reason: String) {
        if (secret(id) == null) return
        storage.put(k(id, "verified_at"), null)
        storage.put(k(id, "error"), reason.take(200))
        storage.put(k(id, "error_at"), clock().toString())
    }

    @Synchronized
    fun remove(id: String) {
        for (f in listOf("secret", "url", "verified_at", "error", "error_at")) storage.put(k(id, f), null)
    }

    @Synchronized
    fun status(spec: ConnectorSpec): ConnectorStatus {
        if (spec.auth == AuthKind.OAUTH_REQUIRED) return ConnectorStatus.OAuthRequired
        if (secret(spec.id) == null) return ConnectorStatus.NotConfigured
        // Connectors that cannot be verified must never report Connected, whatever is stored.
        if (!spec.canVerify) return ConnectorStatus.SavedUnverified
        storage.get(k(spec.id, "verified_at"))?.toLongOrNull()?.let { return ConnectorStatus.Connected(it) }
        val reason = storage.get(k(spec.id, "error"))
        if (reason != null) return ConnectorStatus.Failed(reason, storage.get(k(spec.id, "error_at"))?.toLongOrNull() ?: 0L)
        return ConnectorStatus.SavedUnverified
    }

    @Synchronized
    fun connectedCount(specs: List<ConnectorSpec>): Int = specs.count { status(it).isConnected }
}

/** Applies a [VerifyResult] to the store and returns a user-facing message. */
object ConnectorFlow {
    fun apply(store: ConnectorStore, spec: ConnectorSpec, result: VerifyResult): String = when (result) {
        is VerifyResult.Success -> { store.recordVerified(spec.id); "${spec.name} connected. The service accepted this credential." }
        is VerifyResult.Rejected -> { store.recordFailure(spec.id, result.reason); "${spec.name}: ${result.reason}" }
        is VerifyResult.Failed -> { store.recordFailure(spec.id, result.reason); "${spec.name} could not be verified: ${result.reason}" }
        VerifyResult.NotVerifiable -> "Saved. ${spec.name} cannot be verified automatically, so it is not shown as connected."
    }
}
