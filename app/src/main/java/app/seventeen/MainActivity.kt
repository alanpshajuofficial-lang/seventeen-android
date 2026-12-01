package app.seventeen

import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val t = TextView(this)
        t.text = "Seventeen"
        t.textSize = 32f
        t.setTextColor(Color.WHITE)
        t.setBackgroundColor(Color.BLACK)
        t.gravity = Gravity.CENTER
        setContentView(t)
    }
}
