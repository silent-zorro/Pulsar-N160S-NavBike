package com.rahulgorai.navbike

import android.app.Application
import com.rahulgorai.navbike.ble.ClusterLink
import com.rahulgorai.navbike.data.Settings
import com.rahulgorai.navbike.maps.IconClassifier
import com.rahulgorai.navbike.phone.RideActions

class NavBikeApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        Settings.init(this)
        ClusterLink.init(this)
        IconClassifier.init(this)
        RideActions.init(this)
    }
}
