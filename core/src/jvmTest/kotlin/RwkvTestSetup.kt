import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.Instant
import kotlinx.datetime.LocalTime
import kotlinx.datetime.TimeZone
import kotlinx.io.files.Path
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.koin.core.context.startKoin
import org.koin.core.context.stopKoin
import org.koin.dsl.module
import ua.syt0r.kanji.core.logger.LoggerConfiguration
import ua.syt0r.kanji.core.srs.SrsCardKey
import ua.syt0r.kanji.core.srs.StudyCalendar
import ua.syt0r.kanji.core.srs.fsrs.Fsrs7
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfiguration
import ua.syt0r.kanji.core.srs.fsrs.FsrsConfigurationRepository
import ua.syt0r.kanji.core.srs.rwkv.RWKV_FEATURES_COUNT
import ua.syt0r.kanji.core.srs.rwkv.RwkvDirectory
import ua.syt0r.kanji.core.srs.rwkv.RwkvEngine
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelFile
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelStore
import ua.syt0r.kanji.core.srs.rwkv.RwkvReviewSource
import ua.syt0r.kanji.core.srs.rwkv.RwkvStatus
import ua.syt0r.kanji.core.srs.rwkv.RwkvStream
import ua.syt0r.kanji.core.user_data.database.ReviewHistoryItem
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt
import kotlin.random.Random
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.seconds

/** Poids aléatoires, mais toujours les mêmes, dans le format et l'architecture des vrais modèles. */
fun syntheticModel(): ByteArray {
    val width = 8
    val heads = 2
    val rank = 2
    val hidden = 12
    val random = java.util.Random(7)
    val tensors = LinkedHashMap<String, Pair<IntArray, FloatArray>>()

    fun add(name: String, vararg dims: Int, value: () -> Double) {
        tensors[name] = dims to FloatArray(dims.fold(1, Int::times)) { value().toFloat() }
    }

    fun linear(name: String, inputs: Int, outputs: Int, separator: String = ".") {
        add("$name${separator}weight", outputs, inputs) { random.nextGaussian() / sqrt(inputs.toDouble()) }
        add("$name${separator}bias", outputs) { random.nextGaussian() / 10 }
    }

    fun norm(name: String, size: Int) {
        add("$name.weight", size) { 1.0 }
        add("$name.bias", size) { 0.0 }
    }

    linear("features2card.0", RWKV_FEATURES_COUNT, hidden)
    norm("features2card.2", hidden)
    linear("features2card.3", hidden, width)
    for (stream in 0 until RwkvStream.Count) {
        // Des nombres de couches différents, avec et sans second mélangeur
        val layers = if (stream == RwkvStream.Card) 2 else 1
        for (layer in 0 until layers) {
            val time = "rwkv_modules.$stream.blocks.$layer.time_mixer"
            val channel = "rwkv_modules.$stream.blocks.$layer.channel_mixer"
            norm("$time.layer_norm", width)
            norm("$time.out_group_norm", width)
            add("$time.rkvdag_lerp", 8, width) { random.nextDouble() }
            add("$time.bonus", 1, 1, heads, width / heads) { random.nextGaussian() }
            listOf("W_r", "W_k", "W_v", "W_o").forEach { linear("$time.$it", width, width) }
            listOf("k_scale_linear", "v_scale_linear").forEach { linear("$time.$it", width, heads) }
            val adapters = mutableListOf(
                "a_lora_simple.A" to "a_lora_simple.B_and_lamb",
                "d_lora_mlp.A" to "d_lora_mlp.B_and_lamb",
                "lora_A_g" to "lora_B_g"
            )
            if (layer > 0) adapters += "v_lora_simple.A" to "v_lora_simple.B_and_lamb"
            adapters.forEach { (down, up) ->
                linear("$time.$down", width, rank)
                linear("$time.$up", rank, width)
            }
            if (stream % 2 == 0) {
                norm("$channel.layer_norm", width)
                add("$channel.lerp_k", width) { random.nextDouble() }
                linear("$channel.W_k", width, hidden)
                linear("$channel.W_v", hidden, width)
            } else {
                add("$channel.W_k.weight", 1, 1) { 0.0 }
            }
        }
    }
    norm("prehead_norm", width)
    linear("head_w.0", width, hidden)
    norm("head_w.2", hidden)
    linear("head_w.4", hidden, width)
    listOf("gru_w", "gru_s", "gru_d").forEach { linear(it, width, 3, separator = "_") }
    linear("head_p.0", width, hidden)
    linear("p_linear", hidden, 4)

    val names = tensors.keys.sumOf { it.length }
    val values = tensors.values.sumOf { it.second.size }
    val buffer = ByteBuffer.allocate(17 + tensors.size * 32 + names + values * 4)
        .order(ByteOrder.LITTLE_ENDIAN)
    buffer.put("ARWKVWEIGHTS1".encodeToByteArray()).putInt(tensors.size)
    tensors.forEach { (name, tensor) ->
        val (dims, data) = tensor
        buffer.putShort(name.length.toShort()).put(name.encodeToByteArray()).put(dims.size.toByte())
        dims.forEach { buffer.putInt(it) }
        data.forEach { buffer.putFloat(it) }
    }
    return buffer.array().copyOf(buffer.position())
}

/** Dossier des vrais modèles, qui ne peuvent pas être distribués. Voir le README de ces tests. */
private val rwkvDirectory = System.getenv("KANJI_DOJO_RWKV_DIR")?.let { File(it) }

/** Le test est annoncé comme sauté quand le fichier manque, pas comme réussi. */
fun rwkvFile(name: String): File {
    assumeTrue(rwkvDirectory != null, "KANJI_DOJO_RWKV_DIR is not set")
    return File(rwkvDirectory, name)
}

class FakeSource(var reviews: List<ReviewHistoryItem>) : RwkvReviewSource {
    var resets = mapOf<SrsCardKey, Instant>()
    var fullReads = 0
    var isBroken = false

    override suspend fun count(): Long {
        if (isBroken) error("Broken")
        return reviews.size.toLong()
    }

    override suspend fun all() = reviews.also { fullReads++ }
    override suspend fun after(time: Instant) = reviews.filter { it.timestamp > time }
    override suspend fun resets() = resets
    override suspend fun calendar() = StudyCalendar(LocalTime(4, 0), TimeZone.UTC)
}

val rwkvStart = Instant.parse("2025-01-01T10:00:00Z")

fun rwkvReviews(days: Int): List<ReviewHistoryItem> {
    val random = Random(1)
    return (0 until days).flatMap { day ->
        (0 until 12).map { index ->
            ReviewHistoryItem(
                key = "k${random.nextInt(40)}",
                practiceType = if (index % 3 == 0) 1 else 0,
                timestamp = rwkvStart + day.days + (index * 90).seconds,
                duration = (3 + random.nextInt(20)).seconds,
                grade = if (random.nextInt(6) == 0) 1 else 3,
                mistakes = 0,
                deckId = random.nextLong(3)
            )
        }
    }
}

val rwkvKeys = (0 until 40).map { SrsCardKey("k$it", 0) } + SrsCardKey("unknown", 0)

class RwkvTestSetup(directory: File, val source: FakeSource) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val rwkvDirectory = RwkvDirectory(Path(directory.path))
    val store = RwkvModelStore(rwkvDirectory)

    fun engine(model: RwkvModelFile = store.models.value.first()) =
        RwkvEngine(model, store, rwkvDirectory, source, scope)
}

fun rwkvTest(models: List<ByteArray>, block: suspend RwkvTestSetup.() -> Unit) {
    val directory = kotlin.io.path.createTempDirectory("rwkv").toFile()
    val setup = RwkvTestSetup(directory, FakeSource(rwkvReviews(60)))
    // Needed by the logger
    startKoin { modules(module { single { LoggerConfiguration(false) } }) }
    try {
        runBlocking {
            withTimeout(60.seconds) {
                models.forEach { setup.store.import(it) }
                setup.block()
            }
        }
    } finally {
        setup.scope.cancel()
        stopKoin()
        directory.deleteRecursively()
    }
}

suspend fun RwkvEngine.awaitReady() {
    start()
    status.first { it == RwkvStatus.Ready || it is RwkvStatus.Failed }
        .let { assertEquals(RwkvStatus.Ready, it) }
}

suspend fun RwkvTestSetup.evaluate(): RwkvEvaluation.Result {
    val configuration = FsrsConfiguration(
        fsrs = Fsrs7(),
        parameters = Fsrs7.DEFAULT_PARAMETERS.toList(),
        desiredRetention = 0.9,
        maxInterval = 36500.days,
        passFailMode = false,
        learningSteps = emptyList(),
        relearningSteps = emptyList()
    )
    val repository = object : FsrsConfigurationRepository {
        override val changes = emptyFlow<Unit>()
        override suspend fun get() = configuration
    }
    return RwkvEvaluation(store, source, repository).evaluate { }!!
}
