package app.sonview

/** The web page the PC opens: same host as the signaling WebSocket, e.g. wss://x.com/ws → https://x.com */
object ServerUrls {
    val web: String = BuildConfig.SERVER_URL
        .replaceFirst(Regex("^ws"), "http")
        .removeSuffix("/ws")
}
