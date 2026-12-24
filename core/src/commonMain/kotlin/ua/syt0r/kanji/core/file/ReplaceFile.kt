package ua.syt0r.kanji.core.file

import kotlinx.io.Sink
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem

/** Remplace le fichier d'un coup : si l'écriture échoue, l'ancien contenu est toujours là. */
inline fun replaceFile(file: Path, write: (Sink) -> Unit) {
    val temporary = Path("$file.tmp")
    SystemFileSystem.sink(temporary).buffered().use(write)
    SystemFileSystem.atomicMove(temporary, file)
}
