package app.seventeen

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

/** Same Firebase project as the website, so the login and the days are shared. These are public app identifiers, not secrets. */
class SeventeenApp : Application() {
    private var emu = false
    override fun onCreate() {
        super.onCreate()
        InkOff.init(this)
        InkKeys.init(this)
        val o = FirebaseOptions.Builder()
            .setApiKey("AIzaSyCACn9H7cAb6FBIz-_bYvd6chcqjOROT7I")
            .setApplicationId("1:857127582100:web:50b2faef9b8eb709553781")
            .setProjectId("seventeen-progress")
            .setStorageBucket("seventeen-progress.firebasestorage.app")
            .build()
        if (FirebaseApp.getApps(this).isEmpty()) FirebaseApp.initializeApp(this, o)
        // test builds only: a process that Android starts again by itself stays on the pretend database
        if ((applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) getSharedPreferences("emu", 0).getString("h", null)?.let { useEmu(it) }
    }
    fun useEmu(h: String) {
        if (emu) return
        emu = true
        try { com.google.firebase.firestore.FirebaseFirestore.getInstance().useEmulator(h, 8080); com.google.firebase.auth.FirebaseAuth.getInstance().useEmulator(h, 9099) } catch (e: Exception) { android.util.Log.e("app.seventeen", "emulator", e) }
    }
}
