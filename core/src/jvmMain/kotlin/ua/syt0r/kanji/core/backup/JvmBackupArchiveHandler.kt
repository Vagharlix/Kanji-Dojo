package ua.syt0r.kanji.core.backup

import ua.syt0r.kanji.core.file.PlatformFile
import java.io.InputStream
import java.io.OutputStream

class JvmBackupArchiveHandler : ZipBackupArchiveHandler() {

    override fun PlatformFile.openInput(): InputStream = javaFile.inputStream()
    override fun PlatformFile.openOutput(): OutputStream = javaFile.outputStream()

}
