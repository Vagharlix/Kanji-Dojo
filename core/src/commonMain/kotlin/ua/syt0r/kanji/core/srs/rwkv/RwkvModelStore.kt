package ua.syt0r.kanji.core.srs.rwkv

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import okio.ByteString.Companion.toByteString

/** Private folder of the app for the model files and what is computed from them. */
class RwkvDirectory(val path: Path) {

    fun file(name: String): Path {
        SystemFileSystem.createDirectories(path)
        return Path(path, name)
    }

    fun list(): List<Path> = when {
        SystemFileSystem.exists(path) -> SystemFileSystem.list(path).toList()
        else -> emptyList()
    }

    fun delete(file: Path) = SystemFileSystem.delete(file, mustExist = false)

    /** Replaces the file at once, so that it's never left half written. */
    fun write(name: String, block: (kotlinx.io.Sink) -> Unit) {
        val temporary = file("$name.tmp")
        SystemFileSystem.sink(temporary).buffered().use(block)
        SystemFileSystem.atomicMove(temporary, file(name))
    }

}

/** Models released by the author, the best one first. */
enum class RwkvModelKind(
    val title: String,
    val hasCurve: Boolean,
    val sha256: String?
) {
    SmallInstant(
        title = "Small · Instant",
        hasCurve = false,
        sha256 = "cc87f080eb5f25405aa2afc85fe532b9f59888aa6bbf1464e1a445cb92c42388"
    ),
    SmallTwoHead(
        title = "Small · Instant + Curve",
        hasCurve = true,
        sha256 = "379168c80e8d546ebac892adda49e9a012b71c92b44cf8c9f94d4202f2530c3c"
    ),
    TinyInstant(
        title = "Tiny · Instant",
        hasCurve = false,
        sha256 = "89703de0a195426905e59a0abd428a52a09b0eab1ba653b5a902e5f849018f82"
    ),
    TinyTwoHead(
        title = "Tiny · Instant + Curve",
        hasCurve = true,
        sha256 = "4d64bc9c1dc2432e016596ade4d3575933ad74bbbad3cc4672977bc871c7c232"
    ),
    /** Valid file that isn't one of the above: its forgetting curves can't be trusted */
    Unknown(title = "RWKV", hasCurve = false, sha256 = null);

    companion object {
        fun of(sha256: String) = entries.firstOrNull { it.sha256 == sha256 } ?: Unknown
    }
}

/** What a model is needed for. */
enum class RwkvRole { Instant, Curve }

data class RwkvModelFile(val sha256: String, val kind: RwkvModelKind)

/**
 * Model files imported by the user. They come from the author of the models and may only be
 * used personally: they must never be shipped with the app.
 */
class RwkvModelStore(private val directory: RwkvDirectory) {

    private val _models = MutableStateFlow(list())
    val models: StateFlow<List<RwkvModelFile>> = _models.asStateFlow()

    fun modelFor(role: RwkvRole): RwkvModelFile? = models.value.firstOrNull {
        role == RwkvRole.Instant || it.kind.hasCurve
    }

    /** @throws RwkvInvalidModelException when the file can't be used */
    suspend fun import(bytes: ByteArray): RwkvModelFile = withContext(Dispatchers.IO) {
        RwkvModel.load(bytes)
        val sha256 = sha256Hex(bytes)
        directory.write(fileName(sha256)) { it.write(bytes) }
        _models.value = list()
        RwkvModelFile(sha256, RwkvModelKind.of(sha256))
    }

    suspend fun delete(model: RwkvModelFile) = withContext(Dispatchers.IO) {
        directory.delete(directory.file(fileName(model.sha256)))
        _models.value = list()
    }

    /** @throws RwkvInvalidModelException when the file was damaged since its import */
    suspend fun load(model: RwkvModelFile): RwkvModel = withContext(Dispatchers.IO) {
        val bytes = SystemFileSystem.source(directory.file(fileName(model.sha256)))
            .buffered()
            .use { it.readByteArray() }
        if (sha256Hex(bytes) != model.sha256) throw RwkvInvalidModelException("Damaged model file")
        RwkvModel.load(bytes)
    }

    private fun list(): List<RwkvModelFile> = directory.list()
        .mapNotNull { FILE_NAME.matchEntire(it.name)?.groupValues?.get(1) }
        .map { RwkvModelFile(it, RwkvModelKind.of(it)) }
        .sortedBy { it.kind }

    private fun fileName(sha256: String) = "model-$sha256.bin"

    companion object {
        /** Larger files are refused before being read */
        const val MAX_FILE_SIZE = 64L * 1024 * 1024
        private val FILE_NAME = Regex("""model-([0-9a-f]{64})\.bin""")
    }

}

internal fun sha256Hex(bytes: ByteArray): String = bytes.toByteString().sha256().hex()
