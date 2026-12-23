package ua.syt0r.kanji.presentation.common.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.koinInject
import ua.syt0r.kanji.Res
import ua.syt0r.kanji.core.srs.rwkv.RwkvService
import ua.syt0r.kanji.core.srs.rwkv.RwkvStatus
import ua.syt0r.kanji.rwkv_banner_building
import ua.syt0r.kanji.rwkv_banner_failed
import ua.syt0r.kanji.rwkv_banner_no_model

/** Tells that FSRS-7 is used for now although the user chose RWKV. */
@Composable
fun RwkvStatusBanner(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null
) {

    val status by koinInject<RwkvService>().status.collectAsState()

    val isVisible = when (status) {
        RwkvStatus.Idle, RwkvStatus.Ready -> false
        is RwkvStatus.Building, is RwkvStatus.Failed, RwkvStatus.NoModel -> true
    }

    AnimatedVisibility(visible = isVisible, modifier = modifier) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            shape = MaterialTheme.shapes.medium,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(
                    text = stringResource(
                        when (status) {
                            RwkvStatus.NoModel -> Res.string.rwkv_banner_no_model
                            is RwkvStatus.Failed -> Res.string.rwkv_banner_failed
                            else -> Res.string.rwkv_banner_building
                        }
                    ),
                    style = MaterialTheme.typography.bodySmall
                )
                (status as? RwkvStatus.Building)?.let { building ->
                    LinearProgressIndicator(
                        progress = { building.progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }

}
