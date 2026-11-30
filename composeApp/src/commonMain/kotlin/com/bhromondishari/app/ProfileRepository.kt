package com.bhromondishari.app

import com.bhromondishari.app.db.ProfileDatabase
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

interface PasswordSecurity {
    fun normalizeUsername(username: String): String
    fun randomSalt(): ByteArray
    fun newProfileId(): String
    fun passwordVerifier(password: String, salt: ByteArray, iterations: Int): ByteArray
    fun currentTimeMillis(): Long
}

interface CourseKeyStore {
    fun load(profileId: String): String?
    fun save(profileId: String, key: String)
    fun remove(profileId: String)
}

interface LocalProfiles {
    suspend fun register(username: String, password: String): ProfileRegistration
    suspend fun signIn(username: String, password: String): String?
}

enum class ProfileRegistration {
    Created,
    UsernameTaken,
}

class ProfileRepository(
    database: ProfileDatabase,
    private val security: PasswordSecurity,
    private val dispatcher: CoroutineDispatcher = Dispatchers.Default,
) : LocalProfiles {
    private val profiles = database.deviceProfileQueries

    override suspend fun register(username: String, password: String): ProfileRegistration =
        withContext(dispatcher) {
            val name = security.normalizeUsername(username.trim())
            require(name.isNotBlank() && password.isNotBlank())
            val id = security.newProfileId()
            val salt = security.randomSalt()
            check(salt.size == SaltBytes)
            val verifier = security.passwordVerifier(password, salt, Iterations)
            try {
                check(verifier.size == VerifierBytes)
                profiles.transactionWithResult {
                    profiles.insertProfile(
                        id, name, Kdf, Iterations.toLong(), salt, verifier, security.currentTimeMillis()
                    )
                    val account = checkNotNull(profiles.findByUsername(name).executeAsOneOrNull())
                    if (account.id == id) ProfileRegistration.Created else ProfileRegistration.UsernameTaken
                }
            } finally {
                verifier.fill(0)
            }
        }

    override suspend fun signIn(username: String, password: String): String? =
        withContext(dispatcher) {
            val name = security.normalizeUsername(username.trim())
            if (name.isBlank() || password.isBlank()) return@withContext null
            val account = profiles.findByUsername(name).executeAsOneOrNull()
            val compatible = account?.takeIf {
                it.kdf == Kdf && it.iterations in 1L..Int.MAX_VALUE.toLong() &&
                    it.salt.size == SaltBytes && it.verifier.size == VerifierBytes
            }

            val candidate = security.passwordVerifier(
                password,
                compatible?.salt ?: ByteArray(SaltBytes),
                compatible?.iterations?.toInt() ?: Iterations,
            )
            try {
                val matches = constantTimeMatch(candidate, compatible?.verifier ?: ByteArray(VerifierBytes))
                compatible?.id?.takeIf { matches }
            } finally {
                candidate.fill(0)
            }
        }

    private fun constantTimeMatch(first: ByteArray, second: ByteArray): Boolean {
        if (first.size != VerifierBytes || second.size != VerifierBytes) return false
        var difference = 0
        for (index in 0 until VerifierBytes) {
            difference = difference or (first[index].toInt() xor second[index].toInt())
        }
        return difference == 0
    }

    private companion object {
        const val Kdf = "PBKDF2-HMAC-SHA256"
        const val Iterations = 600_000
        const val SaltBytes = 16
        const val VerifierBytes = 32
    }
}
