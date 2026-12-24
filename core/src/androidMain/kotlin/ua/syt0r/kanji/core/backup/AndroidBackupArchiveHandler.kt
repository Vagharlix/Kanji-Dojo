package ua.syt0r.kanji.core.backup

import android.content.ContentResolver
import ua.syt0r.kanji.core.file.PlatformFile
import java.io.InputStream
import java.io.OutputStream

class AndroidBackupArchiveHandler(
    private val contentResolver: ContentResolver
) : ZipBackupArchiveHandler() {

    override fun PlatformFile.openInput(): InputStream = contentResolver.openInputStream(uri)!!
    override fun PlatformFile.openOutput(): OutputStream = contentResolver.openOutputStream(uri)!!

}
