package com.atube

import android.car.Car
import android.car.drivingstate.CarUxRestrictions
import android.car.drivingstate.CarUxRestrictionsManager
import android.content.Context

/**
 * Android Automotive only: App starts this after checking FEATURE_AUTOMOTIVE, as android.car exists only there.
 * The car turns on its UX restrictions whenever it isn't parked (speed, gear, parking brake), and that is what
 * "driving" means here. Until the car service answers, Atube assumes driving, so it fails safe.
 */
object CarState {
    private var car: Car? = null

    fun start(ctx: Context) {
        Playback.onDriving(true)
        car = Car.createCar(ctx, null, Car.CAR_WAIT_TIMEOUT_WAIT_FOREVER) { c, ready ->
            if (!ready) {
                Playback.onDriving(true)
                return@createCar
            }
            val ux = c.getCarManager(Car.CAR_UX_RESTRICTION_SERVICE) as CarUxRestrictionsManager
            fun apply(r: CarUxRestrictions?) = Playback.onDriving(r?.isRequiresDistractionOptimization ?: true)
            apply(ux.currentCarUxRestrictions)
            ux.registerListener { apply(it) }
        }
    }
}
