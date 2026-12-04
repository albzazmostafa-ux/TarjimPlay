package tarjimplay.app

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import tarjimplay.app.ui.ConnectActivity

class MainActivity : Activity() {
    override fun onCreate(s: Bundle?) {
        super.onCreate(s)
        startActivity(Intent(this, ConnectActivity::class.java))
        finish()
    }
}
