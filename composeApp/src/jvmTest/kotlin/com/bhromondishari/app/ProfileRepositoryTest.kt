package com.bhromondishari.app

import app.cash.sqldelight.driver.jdbc.sqlite.JdbcSqliteDriver
import com.bhromondishari.app.db.ProfileDatabase
import java.security.SecureRandom
import java.text.Normalizer
import java.util.UUID
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull

class ProfileRepositoryTest {
    @Test
    fun normalizedDuplicatesPreserveOriginalPasswordAndCaseRemainsDistinct() = runTest {
        val driver = JdbcSqliteDriver(JdbcSqliteDriver.IN_MEMORY)
        try {
            ProfileDatabase.Schema.create(driver)
            val database = ProfileDatabase(driver)
            val repository = ProfileRepository(database, JvmPasswordSecurity)
            val password = "  secret  "
            assertEquals(ProfileRegistration.Created, repository.register(" Cafe\u0301 ", password))
            val stored = assertNotNull(database.deviceProfileQueries.findByUsername("Café").executeAsOneOrNull())
            assertEquals("PBKDF2-HMAC-SHA256", stored.kdf)
            assertEquals(600_000L, stored.iterations)
            assertEquals(16, stored.salt.size)
            assertEquals(32, stored.verifier.size)
            assertFalse(stored.verifier.all { it == 0.toByte() })

            assertEquals(ProfileRegistration.UsernameTaken, repository.register("Café", "different"))
            assertEquals(ProfileRegistration.Created, repository.register("café", "different"))
            val reinstalledControllerRepository = ProfileRepository(database, JvmPasswordSecurity)
            assertEquals(stored.id, reinstalledControllerRepository.signIn("  Cafe\u0301", password))
            assertNull(reinstalledControllerRepository.signIn("Café", password.trim()))
            assertNull(reinstalledControllerRepository.signIn("Café", "different"))
            assertNotNull(reinstalledControllerRepository.signIn("café", "different"))
        } finally {
            driver.close()
        }
    }

    private object JvmPasswordSecurity : PasswordSecurity {
        override fun normalizeUsername(username: String): String =
            Normalizer.normalize(username, Normalizer.Form.NFC)

        override fun randomSalt(): ByteArray = ByteArray(16).also(SecureRandom()::nextBytes)

        override fun newProfileId(): String = UUID.randomUUID().toString()

        override fun passwordVerifier(password: String, salt: ByteArray, iterations: Int): ByteArray {
            val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
            return try {
                SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            } finally {
                spec.clearPassword()
            }
        }

        override fun currentTimeMillis(): Long = System.currentTimeMillis()
    }
}
