package ua.syt0r.kanji.presentation.common

/** Pages web ouvertes dans le navigateur : l'app ne se connecte elle-même à aucun serveur. */
object ProjectLinks {

    const val REPOSITORY = "https://github.com/Vagharlix/Kanji-Dojo"

    const val LATEST_VERSION = "$REPOSITORY/releases/latest"

    /** Une issue écrite sans ce modèle est fermée automatiquement. */
    const val NEW_ISSUE = "$REPOSITORY/issues/new?template=issue.md"

    /** L'app d'origine, dont celle-ci est une version modifiée. */
    const val ORIGINAL_APP = "https://github.com/syt0r/Kanji-Dojo"

    const val ORIGINAL_AUTHOR_DONATIONS = "https://buymeacoffee.com/syt0r"

}
