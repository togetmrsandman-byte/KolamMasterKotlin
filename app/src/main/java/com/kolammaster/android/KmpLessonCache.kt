package com.kolammaster.android

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

internal class KmpLessonCache(private val cacheRoot: File) {
    private fun lockFor(destinationName: String): Mutex = synchronized(packageLocks) {
        packageLocks.getOrPut(destinationName) { Mutex() }
    }

    suspend fun prepare(
        packageUrl: String,
        lessonType: String,
        sharedSecret: String,
        downloadPackage: suspend () -> ByteArray
    ): File {
        val destinationName = packageUrl.toByteArray(Charsets.UTF_8).sha256Hex()
        val destination = File(cacheRoot, destinationName)

        return lockFor(destinationName).withLock {
            if (isValid(destination, lessonType)) return@withLock destination

            cacheRoot.mkdirs()
            if (!cacheRoot.isDirectory) {
                throw IOException("Could not create lesson cache directory: $cacheRoot")
            }

            val temporary = File(cacheRoot, ".$destinationName.tmp-${UUID.randomUUID()}")
            try {
                KmpLessonExtractor.extractPackage(
                    encryptedPackage = downloadPackage(),
                    sharedSecret = sharedSecret,
                    destination = temporary
                )
                if (!isValid(temporary, lessonType)) {
                    throw IOException("Downloaded lesson package is incomplete")
                }
                replaceCache(destination, temporary)
                destination
            } finally {
                if (temporary.exists()) temporary.deleteRecursively()
            }
        }
    }

    internal fun isValid(directory: File, lessonType: String): Boolean {
        if (!directory.isDirectory) return false
        val pathFile = File(directory, "path.json")
        if (!pathFile.isFile) return false

        return try {
            val root = JSONObject(pathFile.readText(Charsets.UTF_8))
            val coordinateSpace = root.optJSONObject("coordinateSpace") ?: return false
            val width = coordinateSpace.optDouble("width", 0.0)
            val height = coordinateSpace.optDouble("height", 0.0)
            if (width <= 0.0 || height <= 0.0 || !width.isFinite() || !height.isFinite()) {
                return false
            }

            val steps = root.optJSONArray("steps") ?: root.optJSONArray("lessons") ?: return false
            if (steps.length() == 0) return false

            when (lessonType) {
                "Rangoli" -> isValidRangoli(directory)
                "Sikku", "Pulli" -> isValidSikku(directory)
                else -> false
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun isValidSikku(directory: File): Boolean {
        val reveal = File(directory, "reveal.webp")
        val preview = File(directory, "preview.webp")
        return (reveal.isFile || preview.isFile) && File(directory, "dots.webp").isFile
    }

    private fun isValidRangoli(directory: File): Boolean {
        if (!File(directory, "reveal.webp").isFile) return false

        val manifests = directory.listFiles()
            ?.filter { it.isFile && it.extension.equals("json", ignoreCase = true) &&
                !it.name.equals("path.json", ignoreCase = true) }
            .orEmpty()
            .mapNotNull { file ->
                try {
                    val json = JSONObject(file.readText(Charsets.UTF_8))
                    if (json.has("totalSteps") && json.has("fillSteps")) json else null
                } catch (_: Exception) {
                    null
                }
            }
        if (manifests.size != 1) return false

        val manifest = manifests.single()
        val totalSteps = manifest.optInt("totalSteps", 0)
        if (totalSteps <= 0) return false

        val previewName = manifest.optString("previewImage", "preview.webp")
        if (previewName.isBlank() || !File(directory, previewName).isFile) return false

        val fillSteps = manifest.optJSONArray("fillSteps")
        if (fillSteps != null) {
            for (index in 0 until fillSteps.length()) {
                val step = fillSteps.optInt(index, 0)
                if (step <= 0 || step > totalSteps) return false
                if (!File(directory, "step${step}.webp").isFile) {
                    if (!directory.listFiles().orEmpty().any {
                            it.isFile && it.name.matches(Regex("""step0*$step\.webp""", RegexOption.IGNORE_CASE))
                        }) return false
                }
            }
        }

        return true
    }

    private fun replaceCache(destination: File, temporary: File) {
        val backup = File(cacheRoot, ".${destination.name}.backup-${UUID.randomUUID()}")
        var movedPrevious = false

        try {
            if (destination.exists()) {
                if (!destination.renameTo(backup)) {
                    throw IOException("Could not preserve previous lesson cache")
                }
                movedPrevious = true
            }

            if (!temporary.renameTo(destination)) {
                throw IOException("Could not replace lesson cache")
            }
        } catch (exception: Exception) {
            if (movedPrevious && backup.exists() && !destination.exists()) {
                backup.renameTo(destination)
            }
            throw exception
        } finally {
            if (!backup.exists()) {
                // Nothing else to clean.
            } else if (destination.exists()) {
                backup.deleteRecursively()
            }
        }
    }

    private companion object {
        val packageLocks = mutableMapOf<String, Mutex>()
    }
}
