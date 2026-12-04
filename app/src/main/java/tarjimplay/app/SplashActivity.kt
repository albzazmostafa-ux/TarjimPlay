package tarjimplay.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import tarjimplay.app.ui.ConnectActivity

class SplashActivity : Activity() {
    private val handler = Handler(Looper.getMainLooper())
    private val go = Runnable {
        startActivity(Intent(this, ConnectActivity::class.java))
        finish()
    }
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        setContentView(R.layout.activity_splash)
        handler.postDelayed(go, 2500)
    }
    override fun onDestroy() { handler.removeCallbacks(go); super.onDestroy() }
}
