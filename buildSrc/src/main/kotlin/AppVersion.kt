object AppVersion {

    const val versionName = "2.2.1"

    // 3.1.2 donne 30102 : Android refuse une mise à jour dont le numéro diminue
    val versionCode: Int = versionName.split(".").map(String::toInt)
        .let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }

    // Requires 3 numbers
    const val desktopAppVersion = versionName

}
