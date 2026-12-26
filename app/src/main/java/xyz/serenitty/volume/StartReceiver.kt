package xyz.serenitty.volume

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class StartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED && ConfigStore.startAfterRestart(context)) {
            FloatingVolumeService.launch(context, afterBoot = true)
        }
    }
}
