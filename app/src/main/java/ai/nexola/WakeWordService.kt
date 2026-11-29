package ai.nexola

import android.app.Service
import android.content.Intent
import android.os.IBinder

class WakeWordService : Service() {

    override fun onBind(intent: Intent?): IBinder? {
        return null
    }
}