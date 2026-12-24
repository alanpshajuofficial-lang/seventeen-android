package app.seventeen

/** The app itself, for the few places that need it outside a screen. */
object InkOff {
    private var app: android.content.Context? = null
    fun init(c: android.content.Context) { app = c.applicationContext }
    fun ctx(): android.content.Context? = app
}

class InknotesApp : android.app.Application() {
    override fun onCreate() {
        super.onCreate()
        InkOff.init(this)
        NoteBox.init(java.io.File(filesDir, "inknotes"))
        InkKeys.init(this)
    }
}
