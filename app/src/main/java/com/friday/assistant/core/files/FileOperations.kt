package com.friday.assistant.core.files

import com.friday.assistant.core.security.SecurityApprovalManager
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Sandboxed project file operations, directory tree listing, ZIP export,
 * and CodeAssist-compatible Android project packaging.
 */
class FileOperations(private val security: SecurityApprovalManager) {

    fun createProjectDir(name: String): File {
        val safeName = name.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "project_${System.currentTimeMillis()}" }
        return File(security.projectsRoot(), safeName).apply { mkdirs() }
    }

    fun writeProjectFile(projectRoot: File, relativePath: String, content: String): Result<File> {
        val target = File(projectRoot, relativePath.trimStart('/'))
        if (!security.isPathAuthorized(target)) {
            return Result.failure(SecurityException("Path outside authorized FRIDAY workspace: ${target.path}"))
        }
        return runCatching {
            target.parentFile?.mkdirs()
            target.writeText(content, Charsets.UTF_8)
            target
        }
    }

    fun readProjectFile(projectRoot: File, relativePath: String): Result<String> {
        val target = File(projectRoot, relativePath.trimStart('/'))
        if (!security.isPathAuthorized(target)) {
            return Result.failure(SecurityException("Unauthorized file access: ${target.path}"))
        }
        return runCatching {
            if (!target.exists()) throw IllegalArgumentException("File does not exist: $relativePath")
            target.readText(Charsets.UTF_8)
        }
    }

    fun listRelativeFiles(projectRoot: File): List<String> {
        if (!security.isPathAuthorized(projectRoot) || !projectRoot.exists()) return emptyList()
        return projectRoot.walkTopDown()
            .filter { it.isFile }
            .map { it.relativeTo(projectRoot).path.replace('\\', '/') }
            .sorted()
            .toList()
    }

    fun deleteRelativeFile(projectRoot: File, relativePath: String): Result<Boolean> {
        val target = File(projectRoot, relativePath.trimStart('/'))
        if (!security.isPathAuthorized(target)) {
            return Result.failure(SecurityException("Unauthorized delete target: ${target.path}"))
        }
        return runCatching { target.deleteRecursively() }
    }

    fun exportProjectAsZip(projectRoot: File, zipName: String, codeAssistCompatible: Boolean = false): Result<File> {
        if (!security.isPathAuthorized(projectRoot) || !projectRoot.exists()) {
            return Result.failure(IllegalArgumentException("Project root does not exist or is unauthorized."))
        }
        return runCatching {
            val cleanName = zipName.replace(Regex("[^a-zA-Z0-9_.-]"), "_").removeSuffix(".zip")
            val suffix = if (codeAssistCompatible) "_CodeAssist.zip" else ".zip"
            val outZip = File(security.exportsRoot(), "$cleanName$suffix")

            if (codeAssistCompatible) {
                ensureCodeAssistMetadata(projectRoot)
            }

            ZipOutputStream(BufferedOutputStream(FileOutputStream(outZip))).use { zos ->
                projectRoot.walkTopDown()
                    .filter { it.isFile }
                    .forEach { file ->
                        val entryName = file.relativeTo(projectRoot).path.replace('\\', '/')
                        zos.putNextEntry(ZipEntry(entryName))
                        FileInputStream(file).use { fis -> fis.copyTo(zos) }
                        zos.closeEntry()
                    }
            }
            outZip
        }
    }

    private fun ensureCodeAssistMetadata(projectRoot: File) {
        val settingsGradle = File(projectRoot, "settings.gradle")
        val settingsGradleKts = File(projectRoot, "settings.gradle.kts")
        if (!settingsGradle.exists() && !settingsGradleKts.exists()) {
            settingsGradle.writeText("rootProject.name = \"${projectRoot.name}\"\ninclude ':app'\n")
        }
        val gradleProps = File(projectRoot, "gradle.properties")
        if (!gradleProps.exists()) {
            gradleProps.writeText("android.useAndroidX=true\norg.gradle.jvmargs=-Xmx1024m\n")
        }
        val codeAssistDir = File(projectRoot, ".codeassist")
        if (!codeAssistDir.exists()) {
            codeAssistDir.mkdirs()
            File(codeAssistDir, "project.json").writeText(
                """{"name":"${projectRoot.name}","minSdk":26,"targetSdk":34,"template":"friday-codeassist"}"""
            )
        }
    }
}
