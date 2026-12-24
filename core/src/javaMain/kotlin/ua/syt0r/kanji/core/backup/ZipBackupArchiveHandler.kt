package ua.syt0r.kanji.core.backup

import io.ktor.utils.io.copyTo
import io.ktor.utils.io.jvm.javaio.toByteReadChannel
import io.ktor.utils.io.streams.asByteWriteChannel
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import ua.syt0r.kanji.core.file.PlatformFile
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Archive commune à Android et au desktop, qui n'ouvrent pas les fichiers de la même façon. */
abstract class ZipBackupArchiveHandler : BackupArchiveHandler {

    protected abstract fun PlatformFile.openInput(): InputStream
    protected abstract fun PlatformFile.openOutput(): OutputStream

    private val json = Json { prettyPrint = true }

    override suspend fun writeBackupZip(
        backupInfo: BackupInfo,
        preferences: JsonObject,
        database: PlatformFile,
        output: PlatformFile
    ) {
        output.openOutput().use {
            ZipOutputStream(it).use {
                it.writeJsonFile(BackupArchiveSchema.BACKUP_INFO_FILENAME, backupInfo)
                it.writeJsonFile(BackupArchiveSchema.PREFERENCES_FILENAME, preferences)
                it.writeFile(backupInfo.userDatabaseFileName, database)
            }
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    override suspend fun readZipBackupInfo(file: PlatformFile): BackupInfo {
        return file.withZipEntry(BackupArchiveSchema.BACKUP_INFO_FILENAME) {
            json.decodeFromStream<BackupInfo>(this)
        }
    }

    override suspend fun readBackupZip(
        file: PlatformFile,
        action: suspend (BackupArchiveData) -> Unit
    ) {
        val backupInfo = readZipBackupInfo(file)

        val preferences: JsonObject = file.withZipEntry(BackupArchiveSchema.PREFERENCES_FILENAME) {
            json.decodeFromStream(this)
        }

        // Lecture complète avant de remplacer quoi que ce soit : ByteReadChannel prend un fichier
        // coupé pour un fichier terminé, ZipInputStream lève une erreur et contrôle la somme
        file.withZipEntry(backupInfo.userDatabaseFileName) { skip(Long.MAX_VALUE) }

        file.withZipEntry(backupInfo.userDatabaseFileName) {
            val backupArchiveData = BackupArchiveData(
                backupInfo,
                preferences,
                toByteReadChannel()
            )
            action(backupArchiveData)
        }
    }

    @OptIn(ExperimentalSerializationApi::class)
    private inline fun <reified T> ZipOutputStream.writeJsonFile(fileName: String, data: T) {
        putNextEntry(ZipEntry(fileName))
        Json.encodeToStream(data, this)
        flush()
        closeEntry()
    }

    private suspend fun ZipOutputStream.writeFile(name: String, file: PlatformFile) {
        putNextEntry(ZipEntry(name))
        val readChannel = file.openInput().toByteReadChannel()
        val writeChannel = asByteWriteChannel()
        readChannel.copyTo(writeChannel)
        writeChannel.flush()
        closeEntry()
    }

    private inline fun <T> PlatformFile.withZipEntry(
        name: String,
        action: InputStream.(ZipEntry) -> T
    ): T {
        return openInput().use {
            ZipInputStream(it).use {
                var currentEntry = it.nextEntry

                while (currentEntry != null && currentEntry.name != name) {
                    currentEntry = it.nextEntry
                }

                currentEntry ?: error("No zip entry with name[$name] found")
                action(it, currentEntry)
            }
        }
    }

}
