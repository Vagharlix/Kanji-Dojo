package ua.syt0r.kanji.presentation.screen.main.screen.scheduler

import io.ktor.utils.io.readRemaining
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import org.koin.dsl.module
import ua.syt0r.kanji.core.file.PlatformFile
import ua.syt0r.kanji.core.file.PlatformFileHandler
import ua.syt0r.kanji.core.logger.Logger
import ua.syt0r.kanji.core.srs.rwkv.RwkvEvaluation
import ua.syt0r.kanji.core.srs.rwkv.RwkvInvalidModelException
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelFile
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelKind
import ua.syt0r.kanji.core.srs.rwkv.RwkvModelStore
import ua.syt0r.kanji.core.srs.rwkv.RwkvService
import ua.syt0r.kanji.core.srs.rwkv.RwkvStatus
import ua.syt0r.kanji.core.srs.use_case.RescheduleWithCurveUseCase
import ua.syt0r.kanji.presentation.multiplatformViewModel

val schedulerScreenModule = module {

    factory {
        RwkvEvaluation(store = get(), source = get(), fsrsConfigurationRepository = get())
    }

    multiplatformViewModel {
        SchedulerScreenViewModel(
            viewModelScope = it.component1(),
            store = get(),
            service = get(),
            evaluation = get(),
            rescheduleWithCurveUseCase = get(),
            fileHandler = get()
        )
    }

}

sealed interface ImportState {
    data object Idle : ImportState
    data object Importing : ImportState
    data class Imported(val kind: RwkvModelKind) : ImportState
    data object InvalidFile : ImportState
}

sealed interface EvaluationState {
    data object Idle : EvaluationState
    data class Running(val progress: Float) : EvaluationState
    data class Done(val result: RwkvEvaluation.Result) : EvaluationState
    data object NothingToMeasure : EvaluationState
    data class Failed(val message: String) : EvaluationState
}

sealed interface RescheduleState {
    data object Idle : RescheduleState
    data object Running : RescheduleState
    data class Done(val movedCards: Int) : RescheduleState
    data object Unavailable : RescheduleState
}

class SchedulerScreenViewModel(
    private val viewModelScope: CoroutineScope,
    private val store: RwkvModelStore,
    private val service: RwkvService,
    private val evaluation: RwkvEvaluation,
    private val rescheduleWithCurveUseCase: RescheduleWithCurveUseCase,
    private val fileHandler: PlatformFileHandler
) {

    val models: StateFlow<List<RwkvModelFile>> = store.models
    val status: StateFlow<RwkvStatus> = service.status

    val importState = MutableStateFlow<ImportState>(ImportState.Idle)
    val evaluationState = MutableStateFlow<EvaluationState>(EvaluationState.Idle)
    val rescheduleState = MutableStateFlow<RescheduleState>(RescheduleState.Idle)

    private var evaluationJob: Job? = null

    fun import(file: PlatformFile) {
        importState.value = ImportState.Importing
        viewModelScope.launch {
            importState.value = try {
                val bytes = withContext(Dispatchers.IO) {
                    fileHandler.read(file)
                        .readRemaining(RwkvModelStore.MAX_FILE_SIZE + 1)
                        .readByteArray()
                }
                if (bytes.size > RwkvModelStore.MAX_FILE_SIZE) ImportState.InvalidFile
                else ImportState.Imported(store.import(bytes).kind)
            } catch (e: CancellationException) {
                throw e
            } catch (e: RwkvInvalidModelException) {
                ImportState.InvalidFile
            } catch (e: Exception) {
                Logger.d("Can't import model: $e")
                ImportState.InvalidFile
            }
        }
    }

    fun delete(model: RwkvModelFile) {
        importState.value = ImportState.Idle
        viewModelScope.launch { store.delete(model) }
    }

    fun rebuild() = service.rebuild()

    fun reschedule() {
        rescheduleState.value = RescheduleState.Running
        viewModelScope.launch {
            rescheduleState.value = rescheduleWithCurveUseCase()
                ?.let { RescheduleState.Done(it) }
                ?: RescheduleState.Unavailable
        }
    }

    fun evaluate() {
        evaluationJob?.cancel()
        evaluationState.value = EvaluationState.Running(0f)
        evaluationJob = viewModelScope.launch {
            evaluationState.value = try {
                evaluation.evaluate { evaluationState.value = EvaluationState.Running(it) }
                    ?.let { EvaluationState.Done(it) }
                    ?: EvaluationState.NothingToMeasure
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                EvaluationState.Failed(e.message ?: e.toString())
            }
        }
    }

    fun cancelEvaluation() {
        evaluationJob?.cancel()
        evaluationState.value = EvaluationState.Idle
    }

}
