package io.openbox.vpn.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import io.openbox.vpn.MainActivity
import io.openbox.vpn.R
import java.io.File

/**
 * Quick Settings Tile for 1-tap OpenBox connect/disconnect from the notification shade.
 */
class OpenBoxTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        qsTile?.apply {
            label = getString(R.string.app_name)
            state = Tile.STATE_INACTIVE
            updateTile()
        }
    }

    override fun onClick() {
        super.onClick()
        val cfgFile = File(filesDir, OpenBoxVpnService.CONFIG_FILE_NAME)
        if (!cfgFile.exists()) {
            val launch = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pi = PendingIntent.getActivity(
                    this,
                    0,
                    launch,
                    PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                )
                startActivityAndCollapse(pi)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launch)
            }
            return
        }
        val active = qsTile?.state == Tile.STATE_ACTIVE
        val svc = Intent(this, OpenBoxVpnService::class.java).apply {
            action = if (active) OpenBoxVpnService.ACTION_STOP else OpenBoxVpnService.ACTION_START
        }
        if (active) {
            startService(svc)
            qsTile?.state = Tile.STATE_INACTIVE
        } else {
            startForegroundService(svc)
            qsTile?.state = Tile.STATE_ACTIVE
        }
        qsTile?.updateTile()
    }
}
