package com.rahulgorai.navbike

import android.app.Application
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.maps.IconClassifier
import com.rahulgorai.navbike.phone.RideActions

class NavBikeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppState.initLogFile(this)
        AppState.log("App start, version ${packageManager.getPackageInfo(packageName, 0).versionName}")
        Settings.init(this)
        ClusterLink.init(this)
        IconClassifier.init(this)
        RideActions.init(this)
        // Keep launcher shortcuts in step with the home address / share contact.
        MainScope().launch {
            Settings.state.map { it.homeAddress to it.shareContact }.distinctUntilChanged().collect {
                Shortcuts.update(this@NavBikeApplication, Settings.now)
            }
        }
    }
}
