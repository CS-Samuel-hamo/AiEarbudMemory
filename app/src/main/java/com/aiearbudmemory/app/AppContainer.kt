package com.aiearbudmemory.app

import android.content.Context
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.aiearbudmemory.audio.AndroidTtsPlayer
import com.aiearbudmemory.audio.AudioDiagnosticsRepository
import com.aiearbudmemory.audio.HeadsetButtonController
import com.aiearbudmemory.audio.PushToTalkRecorder
import com.aiearbudmemory.audio.VoiceSessionController
import com.aiearbudmemory.conversation.ConversationRepository
import com.aiearbudmemory.data.AiEarbudMemoryDatabase
import com.aiearbudmemory.data.LocalDataExporter
import com.aiearbudmemory.data.LocalDataImporter
import com.aiearbudmemory.diagnostics.LocalCrashReporter
import com.aiearbudmemory.export.MarkdownZipExporter
import com.aiearbudmemory.external.NotionExporter
import com.aiearbudmemory.materials.DocumentMaterialReader
import com.aiearbudmemory.materials.ImportedMaterialDocument
import com.aiearbudmemory.memory.MemoryRepository
import com.aiearbudmemory.providers.ConfiguredEmbeddingProvider
import com.aiearbudmemory.providers.ConfiguredLlmProvider
import com.aiearbudmemory.providers.ConfiguredSttProvider
import com.aiearbudmemory.providers.ConfiguredTtsProvider
import com.aiearbudmemory.providers.AndroidTextToSpeechProvider
import com.aiearbudmemory.providers.InterruptibleTtsProvider
import com.aiearbudmemory.providers.LocalBgeEmbeddingProvider
import com.aiearbudmemory.providers.LocalPiperTtsProvider
import com.aiearbudmemory.providers.LocalSenseVoiceSttProvider
import com.aiearbudmemory.providers.effectiveLlmModel
import com.aiearbudmemory.rag.RagRetriever
import com.aiearbudmemory.settings.SettingsRepository
import com.aiearbudmemory.websearch.ConfiguredWebSearchProvider
import java.io.File
import java.io.ByteArrayOutputStream
import java.io.InputStream
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    init {
        DocumentMaterialReader.initializePdf(appContext)
    }

    val database: AiEarbudMemoryDatabase = AiEarbudMemoryDatabase.create(context)
    val crashReporter = LocalCrashReporter(appContext)
    val localDataExporter = LocalDataExporter(database)
    val localDataImporter = LocalDataImporter(database)
    val settingsRepository = SettingsRepository(appContext)
    val notionExporter = NotionExporter()

    val localSttProvider = LocalSenseVoiceSttProvider(appContext)
    val sttProvider = ConfiguredSttProvider(
        settingsRepository = settingsRepository,
        localProvider = localSttProvider
    )
    val llmProvider = ConfiguredLlmProvider(settingsRepository)
    val androidTtsPlayer = AndroidTtsPlayer(appContext)
    val androidTtsProvider = AndroidTextToSpeechProvider(androidTtsPlayer)
    val localTtsProvider = LocalPiperTtsProvider(appContext)
    val ttsProvider: InterruptibleTtsProvider = ConfiguredTtsProvider(
        settingsRepository = settingsRepository,
        androidSystemProvider = androidTtsProvider,
        localPiperProvider = localTtsProvider
    )
    val localEmbeddingProvider = LocalBgeEmbeddingProvider(appContext)
    val embeddingProvider = ConfiguredEmbeddingProvider(
        settingsRepository = settingsRepository,
        localProvider = localEmbeddingProvider
    )
    val webSearchProvider = ConfiguredWebSearchProvider(settingsRepository)
    val memoryRepository = MemoryRepository(
        memoryDao = database.memoryDao(),
        embeddingDao = database.embeddingDao(),
        embeddingProvider = embeddingProvider,
        embeddingModelProvider = { settingsRepository.snapshot().embeddingModel.ifBlank { "bge-small-zh-v1.5" } }
    )
    val ragRetriever = RagRetriever(memoryRepository, database.ragEventDao())

    val conversationRepository = ConversationRepository(
        sessionDao = database.sessionDao(),
        turnDao = database.turnDao(),
        memoryRepository = memoryRepository,
        ragRetriever = ragRetriever,
        llmProvider = llmProvider,
        domainDao = database.domainDao(),
        sessionSummaryDao = database.sessionSummaryDao(),
        openQuestionDao = database.openQuestionDao(),
        outputArtifactDao = database.outputArtifactDao(),
        webSearchProvider = webSearchProvider,
        ragEventDao = database.ragEventDao(),
        llmModelProvider = { settingsRepository.snapshot().effectiveLlmModel() },
        systemPromptProvider = {
            val settings = settingsRepository.snapshot()
            buildString {
                append(settings.promptPresetInstruction())
                if (settings.customSystemPrompt.isNotBlank()) {
                    appendLine()
                    appendLine()
                    append(settings.customSystemPrompt.trim())
                }
            }
        }
    )
    val pushToTalkRecorder = PushToTalkRecorder(appContext, appScope)
    val voiceSessionController = VoiceSessionController(
        context = appContext,
        recorder = pushToTalkRecorder,
        scope = appScope
    )
    val audioDiagnosticsRepository = AudioDiagnosticsRepository(voiceSessionController)
    val headsetButtonController = HeadsetButtonController(appContext)

    fun openAsset(path: String): InputStream =
        appContext.assets.open(path)

    fun readMaterialDocument(uri: Uri, maxBytes: Int = MAX_TEXT_IMPORT_BYTES): ImportedMaterialDocument {
        val displayName = displayNameForUri(uri)
        val mimeType = appContext.contentResolver.getType(uri)
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open selected import file.")
        val output = ByteArrayOutputStream()
        var truncated = false
        input.use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                val remaining = maxBytes - output.size()
                if (remaining <= 0) {
                    truncated = true
                    break
                }
                if (read > remaining) {
                    output.write(buffer, 0, remaining)
                    truncated = true
                    break
                }
                output.write(buffer, 0, read)
            }
        }
        return DocumentMaterialReader.read(
            displayName = displayName,
            mimeType = mimeType,
            bytes = output.toByteArray(),
            truncated = truncated
        )
    }

    fun writeExportFile(fileName: String, content: String): File {
        val dir = File(appContext.filesDir, "exports").apply { mkdirs() }
        return File(dir, fileName).apply { writeText(content, Charsets.UTF_8) }
    }

    fun writeExportDirectory(directoryName: String, files: Map<String, String>): File {
        val exportsDir = File(appContext.filesDir, "exports").apply { mkdirs() }
        val safeDirName = directoryName.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "-").trim('-').ifBlank { "export" }
        val dir = File(exportsDir, safeDirName).apply { mkdirs() }
        val canonicalDir = dir.canonicalFile
        files.forEach { (relativePath, content) ->
            require(relativePath.isNotBlank()) { "Export path is blank" }
            require(!relativePath.contains("..")) { "Export path cannot contain parent traversal" }
            require(!relativePath.startsWith("/") && !relativePath.startsWith("\\")) { "Export path must be relative" }
            val file = File(dir, relativePath.replace('\\', '/')).canonicalFile
            require(file.path.startsWith(canonicalDir.path)) { "Export path escapes directory" }
            file.parentFile?.mkdirs()
            file.writeText(content, Charsets.UTF_8)
        }
        return dir
    }

    fun writeExportZip(fileName: String, files: Map<String, String>): File {
        val dir = File(appContext.filesDir, "exports").apply { mkdirs() }
        val safeFileName = MarkdownZipExporter.safeZipFileName(fileName)
        val file = File(dir, safeFileName)
        file.writeBytes(MarkdownZipExporter.buildZip(files))
        return file
    }

    fun shareExportFile(file: File, title: String, mimeType: String = "application/zip") {
        val uri = FileProvider.getUriForFile(appContext, "${appContext.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, title).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        appContext.startActivity(chooser)
    }

    fun writeBytesToUri(uri: Uri, bytes: ByteArray) {
        val output = appContext.contentResolver.openOutputStream(uri)
            ?: throw IllegalStateException("Unable to open selected export destination.")
        output.use { it.write(bytes) }
    }

    fun readTextFromUri(uri: Uri, maxBytes: Int = MAX_JSON_IMPORT_BYTES): String {
        val input = appContext.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("Unable to open selected import file.")
        val output = ByteArrayOutputStream()
        input.use { stream ->
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
            while (true) {
                val read = stream.read(buffer)
                if (read <= 0) break
                if (output.size() + read > maxBytes) {
                    throw IllegalStateException("Selected JSON backup is too large.")
                }
                output.write(buffer, 0, read)
            }
        }
        return output.toString(Charsets.UTF_8.name())
    }

    fun writeTextFilesToDocumentTree(
        treeUri: Uri,
        directoryName: String,
        files: Map<String, String>
    ): Uri {
        require(files.isNotEmpty()) { "No files to export." }
        persistTreeWritePermission(treeUri)
        val rootDocumentUri = DocumentsContract.buildDocumentUriUsingTree(
            treeUri,
            DocumentsContract.getTreeDocumentId(treeUri)
        )
        val exportDir = findOrCreateDirectory(rootDocumentUri, safeDocumentName(directoryName).ifBlank { "aiearbudmemory-export" })
        files.forEach { (relativePath, content) ->
            val parts = safeRelativeDocumentPath(relativePath)
            val fileName = parts.last()
            val parent = parts.dropLast(1).fold(exportDir) { current, segment ->
                findOrCreateDirectory(current, segment)
            }
            val fileUri = findChildDocument(parent, fileName)?.takeIf { !it.isDirectory }?.uri
                ?: DocumentsContract.createDocument(
                    appContext.contentResolver,
                    parent,
                    "text/markdown",
                    fileName
                )
                ?: throw IllegalStateException("Unable to create export file: $relativePath")
            val output = appContext.contentResolver.openOutputStream(fileUri, "wt")
                ?: throw IllegalStateException("Unable to write export file: $relativePath")
            output.use { it.write(content.toByteArray(Charsets.UTF_8)) }
        }
        return exportDir
    }

    fun copyTextToClipboard(label: String, content: String) {
        val clipboard = appContext.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText(label, content))
    }

    private fun displayNameForUri(uri: Uri): String {
        appContext.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
            if (index >= 0 && cursor.moveToFirst()) {
                cursor.getString(index)?.takeIf { it.isNotBlank() }?.let { return it }
            }
        }
        return uri.lastPathSegment?.substringAfterLast('/')?.ifBlank { null } ?: "imported-material.txt"
    }

    private fun persistTreeWritePermission(uri: Uri) {
        runCatching {
            appContext.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        }
    }

    private fun findOrCreateDirectory(parentUri: Uri, name: String): Uri {
        val existing = findChildDocument(parentUri, name)
        if (existing != null && existing.isDirectory) return existing.uri
        return DocumentsContract.createDocument(
            appContext.contentResolver,
            parentUri,
            DocumentsContract.Document.MIME_TYPE_DIR,
            name
        ) ?: throw IllegalStateException("Unable to create export directory: $name")
    }

    private fun findChildDocument(parentUri: Uri, name: String): TreeDocument? {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            parentUri,
            DocumentsContract.getDocumentId(parentUri)
        )
        appContext.contentResolver.query(
            childrenUri,
            arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_MIME_TYPE
            ),
            null,
            null,
            null
        )?.use { cursor ->
            val idIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
            val nameIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
            val mimeIndex = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
            while (cursor.moveToNext()) {
                val displayName = cursor.getString(nameIndex)
                if (displayName == name) {
                    val documentId = cursor.getString(idIndex)
                    val mimeType = cursor.getString(mimeIndex)
                    return TreeDocument(
                        uri = DocumentsContract.buildDocumentUriUsingTree(parentUri, documentId),
                        isDirectory = mimeType == DocumentsContract.Document.MIME_TYPE_DIR
                    )
                }
            }
        }
        return null
    }

    private fun safeRelativeDocumentPath(path: String): List<String> {
        require(path.isNotBlank()) { "Export path is blank" }
        require(!path.contains("..")) { "Export path cannot contain parent traversal" }
        require(!path.startsWith("/") && !path.startsWith("\\")) { "Export path must be relative" }
        return path.replace('\\', '/')
            .split('/')
            .filter { it.isNotBlank() }
            .map(::safeDocumentName)
            .also { require(it.isNotEmpty()) { "Export path is blank" } }
    }

    private fun safeDocumentName(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]+"), "-")
            .replace(Regex("\\s+"), " ")
            .trim()
            .trim('.')
            .ifBlank { "item" }

    private data class TreeDocument(
        val uri: Uri,
        val isDirectory: Boolean
    )

    companion object {
        private const val MAX_TEXT_IMPORT_BYTES = 512 * 1024
        private const val MAX_JSON_IMPORT_BYTES = 4 * 1024 * 1024
    }
}
