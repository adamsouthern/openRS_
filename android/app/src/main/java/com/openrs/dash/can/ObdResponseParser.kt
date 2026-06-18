package com.openrs.dash.can

import android.util.Log
import com.openrs.dash.data.VehicleState

/**
 * Stateless OBD-II Mode 22 response parsers shared by all adapter implementations.
 *
 * Each function decodes an ISO-TP single or multi-frame payload into a
 * [VehicleState] delta, which is then merged by the caller.
 */
object ObdResponseParser {

    private const val TAG = "ObdParser"

    fun parseBcmResponse(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit) {
        if (payload.size < 4) return
        val did = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
        val b4  = if (payload.size >= 5) payload[4].toInt() and 0xFF else 0
        val b5  = if (payload.size >= 6) payload[5].toInt() and 0xFF else 0
        val b6  = if (payload.size >= 7) payload[6].toInt() and 0xFF else 0
        val b7  = if (payload.size >= 8) payload[7].toInt() and 0xFF else 0

        when (did) {
            // TPMS Pressures: A * 4.0 / 255.0 (Bar?) -> PSI conversion TBD
            // standard Ford BCM TPMS: raw byte = PSI
            0x2813 -> onObdUpdate(currentState.copy(tirePressLF = b4.toDouble()).markFresh("tirePressLF"))
            0x2814 -> onObdUpdate(currentState.copy(tirePressRF = b4.toDouble()).markFresh("tirePressRF"))
            0x2816 -> onObdUpdate(currentState.copy(tirePressLR = b4.toDouble()).markFresh("tirePressLR"))
            0x2815 -> onObdUpdate(currentState.copy(tirePressRR = b4.toDouble()).markFresh("tirePressRR"))

            // Odometer: (A*16777216 + B*65536 + C*256 + D) / 10.0
            0xDD01 -> {
                val km = (b4.toLong() shl 24 or (b5.toLong() shl 16) or (b6.toLong() shl 8) or b7.toLong()) / 10.0
                onObdUpdate(currentState.copy(odometerKm = km).markFresh("odometerKm"))
            }

            0x4028 -> onObdUpdate(currentState.copy(batterySoc = b4.toDouble()).markFresh("batterySoc"))
            0x4029 -> onObdUpdate(currentState.copy(batteryTempC = b4.toDouble() - 40.0).markFresh("batteryTempC"))
            0xDD04 -> onObdUpdate(currentState.copy(cabinTempC = b4.toDouble() - 40.0).markFresh("cabinTempC"))
        }
    }

    fun parseBcmReassembled(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit) {
        if (payload.size < 3) return
        val did = ((payload[1].toInt() and 0xFF) shl 8) or (payload[2].toInt() and 0xFF)
        // reassembled payload starts with [SID+40] [DID_HI] [DID_LO]
        val b3  = if (payload.size >= 4) payload[3].toInt() and 0xFF else 0
        val b4  = if (payload.size >= 5) payload[4].toInt() and 0xFF else 0
        val b5  = if (payload.size >= 6) payload[5].toInt() and 0xFF else 0
        val b6  = if (payload.size >= 7) payload[6].toInt() and 0xFF else 0

        when (did) {
            // TPMS Sensor Temps (from reassembled 0x19/04 or similar, TBD)
            // Some modules pack data in reassembled frames.
        }
    }

    fun parseAwdResponse(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit) {
        if (payload.size < 4) return
        val did = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
        val b4  = if (payload.size >= 5) payload[4].toInt() and 0xFF else 0
        val b5  = if (payload.size >= 6) payload[5].toInt() and 0xFF else 0
        val b4s = if (payload.size >= 5) payload[4].toInt() else 0

        when (did) {
            // Clutch temps: signed(A*256+B)/32.0 °C
            0x1ED1 -> onObdUpdate(currentState.copy(
                awdClutchCurL = ((b4s.toByte().toInt() shl 8) or b5) / 32.0
            ).markFresh("awdClutchCurL"))
            0x1ED2 -> onObdUpdate(currentState.copy(
                awdClutchCurR = ((b4s.toByte().toInt() shl 8) or b5) / 32.0
            ).markFresh("awdClutchCurR"))
            // RDU Temperature (different DID): signed(A*256+B)/64.0 °C
            0x1E01 -> onObdUpdate(currentState.copy(
                rduTempC = ((b4s.toByte().toInt() shl 8) or b5) / 64.0
            ).markFresh("rduTempC"))
        }
    }

    fun parsePcmResponse(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit) {
        if (payload.size < 4) return
        val did = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
        val b4  = if (payload.size >= 5) payload[4].toInt() and 0xFF else 0
        val b5  = if (payload.size >= 6) payload[5].toInt() and 0xFF else 0
        val b4s = if (payload.size >= 5) payload[4].toInt() else 0

        when (did) {
            0x093C -> onObdUpdate(currentState.copy(throttlePct = b4 * 100.0 / 255.0).markFresh("throttlePct"))
            0x091A -> onObdUpdate(currentState.copy(accelPedalPct = b4 * 100.0 / 255.0).markFresh("accelPedalPct"))
            0x0462 -> onObdUpdate(currentState.copy(wgdcDesired = b4 * 100.0 / 128.0).markFresh("wgdcDesired"))

            0x03EC -> onObdUpdate(currentState.copy(
                ignCorrCyl1 = ((b4s.toByte().toInt() shl 8) or b5) / -512.0
            ).markFresh("ignCorrCyl1"))
            0x03EF -> onObdUpdate(currentState.copy(
                ignCorrCyl4 = ((b4s.toByte().toInt() shl 8) or b5) / -512.0
            ).markFresh("ignCorrCyl4"))
            0x0404 -> onObdUpdate(currentState.copy(
                knockSensorCount = b4
            ).markFresh("knockSensorCount"))

            0x03E8 -> onObdUpdate(currentState.copy(
                octaneAdjustRatio = ((b4s.toByte().toInt() shl 8) or b5) / 16384.0
            ).markFresh("octaneAdjustRatio"))
            0x0461 -> onObdUpdate(currentState.copy(
                chargeAirTempC = ((b4s.toByte().toInt() shl 8) or b5) / 64.0
            ).markFresh("chargeAirTempC"))
            0xF43C -> onObdUpdate(currentState.copy(
                catalyticTempC = ((b4 shl 8) or b5) / 10.0 - 40.0
            ).markFresh("catalyticTempC"))
            0xF434 -> {
                val afr = ((b4 shl 8) or b5) * 0.0004486
                onObdUpdate(currentState.copy(afrActual = afr, lambdaActual = afr / 14.7)
                    .markFresh("afrActual", "lambdaActual"))
            }
            0xF444 -> onObdUpdate(currentState.copy(afrDesired = b4 * 0.1144).markFresh("afrDesired"))
            0x033E -> onObdUpdate(currentState.copy(tipActualKpa  = ((b4 shl 8) or b5) / 903.81).markFresh("tipActualKpa"))
            0x0466 -> onObdUpdate(currentState.copy(tipDesiredKpa = ((b4 shl 8) or b5) / 903.81).markFresh("tipDesiredKpa"))
            0x0318 -> onObdUpdate(currentState.copy(
                vctIntakeAngle = ((b4s.toByte().toInt() shl 8) or b5) / 16.0
            ).markFresh("vctIntakeAngle"))
            0x0319 -> onObdUpdate(currentState.copy(
                vctExhaustAngle = ((b4s.toByte().toInt() shl 8) or b5) / 16.0
            ).markFresh("vctExhaustAngle"))
            0x054B -> onObdUpdate(currentState.copy(oilLifePct = b4.toDouble().coerceIn(0.0, 100.0)).markFresh("oilLifePct"))
            0x01F8 -> onObdUpdate(currentState.copy(
                hpFuelRailPsi = ((b4 shl 8) or b5) * 0.04 * 145.038
            ).markFresh("hpFuelRailPsi"))
            0xF42F -> onObdUpdate(currentState.putGeneric(
                "FuelLevel_OBD", (b4 * 100.0 / 255.0).coerceIn(0.0, 100.0)
            ))
            0x0304 -> onObdUpdate(currentState.copy(
                batteryVoltage = ((b4 shl 8) or b5) / 2048.0
            ).markFresh("batteryVoltage"))

            // Calculated engine load: A * 100/255 (%)
            0xF404 -> onObdUpdate(currentState.copy(calcLoad = b4 * 100.0 / 255.0).markFresh("calcLoad"))
            // Timing advance: (A/2) - 64 (deg)
            0xF40E -> onObdUpdate(currentState.copy(timingAdvance = b4 / 2.0 - 64.0).markFresh("timingAdvance"))
            // Spark advance: B4 × 0.25 deg
            // TODO: verify single-byte vs two-byte on real car
            0x116B -> onObdUpdate(currentState.copy(sparkAdvance = b4 * 0.25).markFresh("sparkAdvance"))

            // Fuel trims via Ford fast-path 22F4xx: A * 100/128 - 100 (%)
            0xF406 -> onObdUpdate(currentState.copy(shortFuelTrim = b4 * 100.0 / 128.0 - 100.0).markFresh("shortFuelTrim"))
            0xF407 -> onObdUpdate(currentState.copy(longFuelTrim = b4 * 100.0 / 128.0 - 100.0).markFresh("longFuelTrim"))
        }
    }

    fun parsePscmResponse(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit) {
        if (payload.size < 4) return
        val did = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
        val b4  = if (payload.size >= 5) payload[4].toInt() and 0xFF else 0
        val b4s = if (payload.size >= 5) payload[4].toInt() else 0
        val b5  = if (payload.size >= 6) payload[5].toInt() and 0xFF else 0

        when (did) {
            0x3306 -> onObdUpdate(currentState.copy(pdcEnabled = b4 == 0x01).markFresh("pdcEnabled"))
            0x3302 -> onObdUpdate(currentState.copy(
                steeringAngle = ((b4s.toByte().toInt() shl 8) or b5) * 0.1
            ).markFresh("steeringAngle"))
        }
    }

    fun parseHvacResponse(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit) {
        // HVAC parsing TBD
    }

    fun parseIpcResponse(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit) {
        // IPC parsing TBD
    }

    fun parseFengResponse(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit) {
        if (payload.size < 4) return
        val did = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
        val b4  = if (payload.size >= 5) payload[4].toInt() and 0xFF else 0
        when (did) {
            0xF014 -> onObdUpdate(currentState.copy(fengEnabled = b4 == 0x01).markFresh("fengEnabled"))
        }
    }

    fun parseRsprotResponse(payload: ByteArray, currentState: VehicleState, onObdUpdate: (VehicleState) -> Unit, onDebug: ((String) -> Unit)? = null) {
        if (payload.size < 4) return
        val did = ((payload[2].toInt() and 0xFF) shl 8) or (payload[3].toInt() and 0xFF)
        val b4  = if (payload.size >= 5) payload[4].toInt() and 0xFF else 0
        val b5  = if (payload.size >= 6) payload[5].toInt() and 0xFF else 0
        val b4s = if (payload.size >= 5) payload[4].toInt() else 0

        when (did) {
            0xDE01 -> onObdUpdate(currentState.copy(assEnabled = b4 == 0x01).markFresh("assEnabled"))
            0xEE01 -> onDebug?.invoke("RSProt 0xEE01 → $b4 (candidate)")
            0xFD01 -> onDebug?.invoke("RSProt 0xFD01 → $b4 (candidate)")
            // 0xF00D: Lat G
            0xF00D -> onObdUpdate(currentState.copy(
                lateralG = ((b4s.toByte().toInt() shl 8) or b5) / 256.0
            ).markFresh("lateralG"))
            // 0xF00E: Lon G
            0xF00E -> onObdUpdate(currentState.copy(
                longitudinalG = ((b4s.toByte().toInt() shl 8) or b5) / 256.0
            ).markFresh("longitudinalG"))
            // 0xF00F: Yaw Rate
            0xF00F -> onObdUpdate(currentState.copy(
                yawRate = ((b4s.toByte().toInt() shl 8) or b5) / 128.0
            ).markFresh("yawRate"))
        }
    }
}
