package com.bhromondishari.app

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.io.FileNotFoundException
import java.security.KeyStore
import java.security.SecureRandom
import java.text.Normalizer
import java.util.UUID
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

internal object AndroidPasswordSecurity : PasswordSecurity {
    private val random = SecureRandom()

    override fun normalizeUsername(username: String): String =
        Normalizer.normalize(username, Normalizer.Form.NFC)

    override fun randomSalt(): ByteArray = ByteArray(16).also(random::nextBytes)

    override fun newProfileId(): String = UUID.randomUUID().toString()

    override fun passwordVerifier(password: String, salt: ByteArray, iterations: Int): ByteArray {
        val characters = password.toCharArray()
        val spec = PBEKeySpec(characters, salt, iterations, 256)
        characters.fill('\u0000')
        return try {
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    override fun currentTimeMillis(): Long = System.currentTimeMillis()
}

internal class AndroidCourseKeyStore(context: Context) : CourseKeyStore {
    private val directory = File(context.noBackupFilesDir, "course_key")
    private val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    @Synchronized
    override fun load(profileId: String): String? {
        val file = fileFor(profileId)
        val bytes = try {
            file.readFully()
        } catch (failure: FileNotFoundException) {
            if (file.baseFile.exists()) throw failure
            return null
        }
        val key = storedKey()
        if (key == null || bytes.size <= GcmIvBytes + GcmTagBits / 8) {
            file.delete()
            return null
        }

        val cipher = Cipher.getInstance(Transformation)
        val iv = GCMParameterSpec(GcmTagBits, bytes, 0, GcmIvBytes)
        cipher.init(Cipher.DECRYPT_MODE, key, iv)
        cipher.updateAAD(profileId.encodeToByteArray())
        return try {
            val plaintext = cipher.doFinal(bytes, GcmIvBytes, bytes.size - GcmIvBytes)
            try {
                plaintext.decodeToString()
            } finally {
                plaintext.fill(0)
            }
        } catch (_: AEADBadTagException) {
            file.delete()
            null
        }
    }

    @Synchronized
    override fun save(profileId: String, key: String) {
        val cipher = Cipher.getInstance(Transformation)
        cipher.init(Cipher.ENCRYPT_MODE, storedKey() ?: createKey())
        cipher.updateAAD(profileId.encodeToByteArray())
        check(cipher.iv.size == GcmIvBytes)

        val plaintext = key.encodeToByteArray()
        val ciphertext = try {
            cipher.doFinal(plaintext)
        } finally {
            plaintext.fill(0)
        }
        val file = fileFor(profileId)
        val output = file.startWrite()
        try {
            output.write(cipher.iv)
            output.write(ciphertext)
            file.finishWrite(output)
        } catch (failure: Exception) {
            file.failWrite(output)
            throw failure
        }
    }

    @Synchronized
    override fun remove(profileId: String) {
        val file = fileFor(profileId)
        file.delete()
        check(!file.baseFile.exists()) { "Could not remove the stored course key" }
    }

    private fun fileFor(profileId: String): AtomicFile =
        AtomicFile(File(directory, UUID.fromString(profileId).toString()))

    private fun storedKey(): SecretKey? = keyStore.getKey(Alias, null) as? SecretKey

    private fun createKey(): SecretKey {
        val parameters = KeyGenParameterSpec.Builder(
            Alias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .build()
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(parameters)
            generateKey()
        }
    }

    private companion object {
        const val Alias = "bhromondishari.course_key.v1"
        const val Transformation = "AES/GCM/NoPadding"
        const val GcmIvBytes = 12
        const val GcmTagBits = 128
    }
}