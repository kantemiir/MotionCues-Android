package app.motioncues

object BuildInfo {
    val VERSION_LABEL: String = "v" + BuildConfig.VERSION_NAME + if (BuildConfig.DEBUG) " · debug" else ""
}
