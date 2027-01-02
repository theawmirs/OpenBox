package io.openbox.vpn

import android.app.Application
import io.openbox.vpn.core.DnsScanner
import io.openbox.vpn.data.ProfileStore
import io.openbox.vpn.data.SettingsRepository

class OpenBoxApp : Application() {
    lateinit var profileStore: ProfileStore
        private set
    lateinit var settingsRepository: SettingsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        profileStore = ProfileStore(this)
        settingsRepository = SettingsRepository(this)
        runCatching {
            assets.open("resolvers/default_resolvers.txt").bufferedReader(Charsets.UTF_8).use {
                DnsScanner.registerBundledPoolFromText(it.readText())
            }
        }
    }
}
