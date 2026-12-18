package app.seventeen

import android.app.Application
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions

/** Same Firebase project as the website, so the login and the days are shared. These are public app identifiers, not secrets. */
class SeventeenApp : Application() {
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
    }
}
