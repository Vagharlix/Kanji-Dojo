package ua.syt0r.kanji.presentation.screen.main.screen.sponsor

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalUriHandler
import ua.syt0r.kanji.presentation.common.ProjectLinks
import ua.syt0r.kanji.presentation.screen.main.MainNavigationState

@Composable
fun SponsorScreen(mainNavigationState: MainNavigationState) {

    val uriHandler = LocalUriHandler.current

    SponsorScreenUI(
        onUpClick = { mainNavigationState.navigateBack() },
        onDonateClick = { uriHandler.openUri(ProjectLinks.ORIGINAL_AUTHOR_DONATIONS) }
    )

}
