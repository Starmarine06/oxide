package oxide

/** What the phone provides. Implemented in Swift. */
interface Device {
    /** Two-letter country code, for YouTube's recommendations. */
    fun region(): String
    fun sha1(text: String): String
    /** The account cookies, kept in the Keychain. Null clears them. */
    fun secret(): String?
    fun setSecret(value: String?)
    /** Opens the share sheet. */
    fun share(text: String)
    /** Shows Google's sign-in page. */
    fun signIn(callback: SignInCallback)
    fun read(name: String): String?
    fun write(name: String, text: String)
    fun download(id: String, url: String, userAgent: String, callback: DownloadCallback)
    /** The file URL of a downloaded song, or null. */
    fun downloaded(id: String): String?
    fun deleteDownload(id: String)
    /** The file URL of a song kept while listening, or null. The system may empty this folder. */
    fun cached(id: String): String?
    fun deleteCached(id: String)
    /** Like [download], but into the cache. */
    fun cache(id: String, url: String, userAgent: String, callback: DownloadCallback)
}

interface SignInCallback {
    fun finished(cookie: String)
}

interface DownloadCallback {
    /** [error] is null when the file was saved. */
    fun finished(error: String?)
}
