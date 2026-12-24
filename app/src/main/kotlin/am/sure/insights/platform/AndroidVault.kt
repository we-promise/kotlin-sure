package am.sure.insights.platform

import am.sure.core.api.Failure
import am.sure.core.api.Problem
import am.sure.core.session.PrivateStorage
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.File
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The key is non-exportable. A file name never contains a server name, search term or record ID. */
class AndroidVault(context: Context) : PrivateStorage {
    private val root = File(context.noBackupFilesDir, "private-v1")
    private val downloads = File(root, "downloads")
    private val index = DownloadIndex(downloads)
    private val key by lazy {
        val alias = "am.sure.private.v1"
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        store.getKey(alias, null) as? SecretKey ?: KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        ).run {
            init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256).build())
            generateKey()
        }
    }

    private inline fun <T> stored(action: () -> T): T = try {
        action()
    } catch (_: Exception) {
        throw Failure(Problem.Storage)
    }

    private fun file(name: String): File {
        val digest = MessageDigest.getInstance("SHA-256").digest(name.toByteArray())
        val leaf = Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
        val directory = if (name.startsWith("cache/")) {
            val area = name.split('/', limit = 4)[2]
            require(area.matches(Regex("[a-z_]+")))
            File(downloads, area)
        } else root
        return File(directory, leaf)
    }

    @Synchronized
    override fun read(key: String): ByteArray? = stored {
        val source = AtomicFile(file(key))
        val raw = try { source.readFully() } catch (_: java.io.FileNotFoundException) { return@stored null }
        require(raw.size >= 28)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, this.key, GCMParameterSpec(128, raw, 0, 12))
        cipher.updateAAD(key.toByteArray())
        cipher.doFinal(raw, 12, raw.size - 12)
    }

    @Synchronized
    override fun replace(key: String, bytes: ByteArray?) = stored {
        val path = file(key)
        val target = AtomicFile(path)
        val cached = key.startsWith("cache/")
        if (bytes == null) {
            if (cached) index.reset()
            target.delete()
            check(!path.exists())
            return@stored
        }
        fun commit() {
            path.parentFile?.mkdirs()
            encrypt(key, bytes, target)
        }
        // Twelve bytes of IV and a sixteen-byte authentication tag are stored with the ciphertext.
        if (cached) index.replace(path, bytes.size + 28L, ::commit) else commit()
    }

    private fun encrypt(key: String, bytes: ByteArray, target: AtomicFile) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, this.key)
        cipher.updateAAD(key.toByteArray())
        require(cipher.iv.size == 12)
        val encrypted = cipher.doFinal(bytes)
        val output = target.startWrite()
        try {
            output.write(cipher.iv)
            output.write(encrypted)
            target.finishWrite(output)
        } catch (error: Exception) {
            target.failWrite(output)
            throw error
        }
    }

    @Synchronized
    override fun clearDownloads(groups: Set<String>, keeping: Set<String>) = stored {
        index.reset()
        val protected = keeping.mapTo(mutableSetOf(), ::file)
        if (groups.isEmpty()) check(!downloads.exists() || downloads.deleteRecursively())
        else groups.forEach { group ->
            require(group.matches(Regex("[a-z_]+")))
            val folder = File(downloads, group)
            if (protected.isEmpty()) check(!folder.exists() || folder.deleteRecursively())
            else if (folder.exists()) {
                val files = checkNotNull(folder.listFiles())
                files.filterNot { it in protected }.forEach { check(it.deleteRecursively()) }
            }
        }
    }
}
