package com.kolammaster.android

import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

class KmpLessonCacheTest {
    @get:Rule
    val temporaryFolder = TemporaryFolder()

    private val secret = "cache-test-secret"

    @Test
    fun validCachedPackageIsReusedWithoutDownload() = runBlocking {
        val root = temporaryFolder.newFolder("cache")
        val packageUrl = "https://example.com/valid.kmp"
        val destination = destination(root, packageUrl)
        writeValidSikkuPackage(destination)

        val downloads = AtomicInteger(0)
        val cache = KmpLessonCache(root)
        val result = cache.prepare(
            packageUrl = packageUrl,
            lessonType = "Sikku",
            sharedSecret = secret,
            downloadPackage = {
                downloads.incrementAndGet()
                error("Valid cache should not download")
            }
        )

        assertEquals(destination, result)
        assertEquals(0, downloads.get())
    }

    @Test
    fun missingOrCorruptPathJsonTriggersReplacement() {
        val root = temporaryFolder.newFolder("cache")
        val packageUrl = "https://example.com/recover.kmp"
        val destination = destination(root, packageUrl)
        destination.mkdirs()
        File(destination, "dots.webp").writeText("dots")
        File(destination, "preview.webp").writeText("preview")
        File(destination, "path.json").writeText("{not json")

        val cache = KmpLessonCache(root)
        assertFalse(cache.isValid(destination, "Sikku"))

        runBlocking {
            val result = cache.prepare(
                packageUrl = packageUrl,
                lessonType = "Sikku",
                sharedSecret = secret,
                downloadPackage = { encryptedSikkuPackage(secret) }
            )
            assertTrue(cache.isValid(result, "Sikku"))
        }
    }

    @Test
    fun missingRequiredLessonAssetTriggersReplacement() {
        val root = temporaryFolder.newFolder("cache")
        val packageUrl = "https://example.com/missing-asset.kmp"
        val destination = destination(root, packageUrl)
        writePath(destination)
        File(destination, "preview.webp").writeText("preview")

        val cache = KmpLessonCache(root)
        assertFalse(cache.isValid(destination, "Sikku"))

        runBlocking {
            val result = cache.prepare(
                packageUrl = packageUrl,
                lessonType = "Sikku",
                sharedSecret = secret,
                downloadPackage = { encryptedSikkuPackage(secret) }
            )
            assertTrue(cache.isValid(result, "Sikku"))
        }
    }

    @Test
    fun failedExtractionLeavesPreviousCacheIntact() = runBlocking {
        val root = temporaryFolder.newFolder("cache")
        val packageUrl = "https://example.com/failed.kmp"
        val destination = destination(root, packageUrl)
        destination.mkdirs()
        File(destination, "previous.txt").writeText("keep")
        writePath(destination)

        val cache = KmpLessonCache(root)
        try {
            cache.prepare(
                packageUrl = packageUrl,
                lessonType = "Sikku",
                sharedSecret = secret,
                downloadPackage = { ByteArray(1) }
            )
            throw AssertionError("Extraction should fail")
        } catch (_: IllegalArgumentException) {
            // KMP package validation failure is expected.
        }

        assertTrue(File(destination, "previous.txt").isFile)
        assertEquals("keep", File(destination, "previous.txt").readText())
        assertTrue(root.listFiles().orEmpty().none { it.name.contains(".tmp-") })
    }

    @Test
    fun invalidCacheRecoversOnNextDownload() = runBlocking {
        val root = temporaryFolder.newFolder("cache")
        val packageUrl = "https://example.com/retry.kmp"
        val destination = destination(root, packageUrl)
        destination.mkdirs()
        File(destination, "path.json").writeText("{bad")

        val cache = KmpLessonCache(root)
        try {
            cache.prepare(
                packageUrl = packageUrl,
                lessonType = "Sikku",
                sharedSecret = secret,
                downloadPackage = { ByteArray(1) }
            )
        } catch (_: IllegalArgumentException) {
            // First attempt fails.
        }

        val recovered = cache.prepare(
            packageUrl = packageUrl,
            lessonType = "Sikku",
            sharedSecret = secret,
            downloadPackage = { encryptedSikkuPackage(secret) }
        )
        assertTrue(cache.isValid(recovered, "Sikku"))
    }

    @Test
    fun concurrentAttemptsForSamePackageDownloadOnlyOnce() = runBlocking {
        val root = temporaryFolder.newFolder("cache")
        val packageUrl = "https://example.com/concurrent.kmp"
        val downloads = AtomicInteger(0)

        val first = async {
            KmpLessonCache(root).prepare(
                packageUrl = packageUrl,
                lessonType = "Sikku",
                sharedSecret = secret,
                downloadPackage = {
                    downloads.incrementAndGet()
                    delay(20)
                    encryptedSikkuPackage(secret)
                }
            )
        }
        val second = async {
            KmpLessonCache(root).prepare(
                packageUrl = packageUrl,
                lessonType = "Sikku",
                sharedSecret = secret,
                downloadPackage = {
                    downloads.incrementAndGet()
                    encryptedSikkuPackage(secret)
                }
            )
        }

        first.await()
        second.await()
        assertEquals(1, downloads.get())
    }

    @Test
    fun cancellationAndTimeoutCleanTemporaryDirectories() = runBlocking {
        val root = temporaryFolder.newFolder("cache")
        val packageUrl = "https://example.com/cancel.kmp"
        val cache = KmpLessonCache(root)

        var timedOut = false
        try {
            withTimeout(50) {
                cache.prepare(
                    packageUrl = packageUrl,
                    lessonType = "Sikku",
                    sharedSecret = secret,
                    downloadPackage = {
                        delay(1_000)
                        encryptedSikkuPackage(secret)
                    }
                )
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            timedOut = true
        }

        assertTrue(timedOut)
        assertTrue(root.listFiles().orEmpty().none {
            it.name.contains(".tmp-") || it.name.contains(".backup-")
        })
    }

    private fun destination(root: File, packageUrl: String): File {
        val name = packageUrl.toByteArray(Charsets.UTF_8).sha256Hex()
        return File(root, name)
    }

    private fun writeValidSikkuPackage(destination: File) {
        destination.mkdirs()
        writePath(destination)
        File(destination, "preview.webp").writeText("preview")
        File(destination, "dots.webp").writeText("dots")
    }

    private fun writePath(destination: File) {
        destination.mkdirs()
        File(destination, "path.json").writeText(
            """{"coordinateSpace":{"width":100.0,"height":100.0},"steps":[{"step":1,"paths":[]}]}"""
        )
    }

    private fun encryptedSikkuPackage(sharedSecret: String): ByteArray {
        val zipBytes = ByteArrayOutputStream().use { zipOutput ->
            ZipOutputStream(zipOutput).use { zip ->
                zip.putNextEntry(ZipEntry("path.json"))
                zip.write(
                    """{"coordinateSpace":{"width":100.0,"height":100.0},"steps":[{"step":1,"paths":[]}]}"""
                        .toByteArray(Charsets.UTF_8)
                )
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("preview.webp"))
                zip.write("preview".toByteArray(Charsets.UTF_8))
                zip.closeEntry()
                zip.putNextEntry(ZipEntry("dots.webp"))
                zip.write("dots".toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
            zipOutput.toByteArray()
        }

        val iv = ByteArray(12) { 7 }
        val key = MessageDigest.getInstance("SHA-256")
            .digest(sharedSecret.toByteArray(Charsets.UTF_8))
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(
            Cipher.ENCRYPT_MODE,
            SecretKeySpec(key, "AES"),
            GCMParameterSpec(128, iv)
        )
        val ciphertext = cipher.doFinal(zipBytes)

        return "KMP1".toByteArray(Charsets.US_ASCII) + iv + ciphertext
    }
}

