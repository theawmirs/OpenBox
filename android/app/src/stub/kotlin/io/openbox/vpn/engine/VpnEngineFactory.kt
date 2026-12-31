package io.openbox.vpn.engine

import android.net.VpnService

/**
 * Compile-safe fallback used only when android/app/libs/libbox.aar has not been built yet.
 * Never fakes a tunnel connection — reports clearly how to bundle libbox.aar.
 */
object VpnEngineFactory {
    fun create(): VpnEngine = StubVpnEngine()
}

private class StubVpnEngine : VpnEngine {
    override val isRealCore: Boolean = false

    override fun start(service: VpnService, singBoxJson: String, callbacks: VpnEngineCallbacks) {
        callbacks.onLog("sing-box 1.14 config prepared (${singBoxJson.length} bytes).")
        callbacks.onLog("libbox.aar is not bundled in android/app/libs/libbox.aar yet.")
        callbacks.onStopped(
            "Core missing: build libbox.aar via GitHub Actions (.github/workflows/build-libbox.yml) " +
                "or scripts/build-libbox and place it in android/app/libs/libbox.aar."
        )
    }

    override fun stop() = Unit
}
