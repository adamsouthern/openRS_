package com.openrs.dash.can

/**
 * Shared OBD polling constants for all CAN adapter implementations.
 *
 * Contains ISO-TP query frames (SLCAN-formatted), ECU response CAN IDs,
 * polling intervals, and UDS extended-session open commands.
 */
object ObdConstants {

    // ── Body Control Module (BCM 0x726 → 0x72E) ─────────────────────────────
    // Polled in its own background loop at BCM_POLL_INTERVAL_MS.
    const val BCM_REQUEST_ID  = 0x726
    const val BCM_RESPONSE_ID = 0x72E

    // TPMS PIDs (UDS Mode 22)
    const val BCM_QUERY_TPMS_ID_LF = "t72680322281300000000\r"
    const val BCM_QUERY_TPMS_ID_RF = "t72680322281400000000\r"
    const val BCM_QUERY_TPMS_ID_LR = "t72680322281600000000\r"
    const val BCM_QUERY_TPMS_ID_RR = "t72680322281500000000\r"

    const val BCM_QUERY_TPMS_PSI_LF = "t72680322281300000000\r"
    const val BCM_QUERY_TPMS_PSI_RF = "t72680322281400000000\r"
    const val BCM_QUERY_TPMS_PSI_LR = "t72680322281600000000\r"
    const val BCM_QUERY_TPMS_PSI_RR = "t72680322281500000000\r"

    val BCM_TPMS_ID_QUERIES = listOf(
        BCM_QUERY_TPMS_ID_LF, BCM_QUERY_TPMS_ID_RF,
        BCM_QUERY_TPMS_ID_LR, BCM_QUERY_TPMS_ID_RR
    )

    // Interior / Misc BCM
    const val BCM_QUERY_ODOMETER    = "t72680322DD0100000000\r"
    const val BCM_QUERY_BATT_SOC    = "t72680322402800000000\r"
    const val BCM_QUERY_BATT_TEMP   = "t72680322402900000000\r"
    const val BCM_QUERY_CABIN_TEMP  = "t72680322DD0400000000\r"

    val BCM_QUERIES = listOf(
        BCM_QUERY_TPMS_PSI_LF, BCM_QUERY_TPMS_PSI_RF,
        BCM_QUERY_TPMS_PSI_LR, BCM_QUERY_TPMS_PSI_RR,
        BCM_QUERY_ODOMETER, BCM_QUERY_BATT_SOC, BCM_QUERY_BATT_TEMP,
        BCM_QUERY_CABIN_TEMP
    )

    const val BCM_POLL_INTERVAL_MS = 30_000L
    const val BCM_QUERY_GAP_MS     =    300L
    const val BCM_INITIAL_DELAY_MS =  5_000L


    // ── All-Wheel Drive Module (AWD 0x760 → 0x768) ──────────────────────────
    // Polled in its own background loop at AWD_POLL_INTERVAL_MS.
    const val AWD_REQUEST_ID  = 0x760
    const val AWD_RESPONSE_ID = 0x768

    const val AWD_QUERY_CLUTCH_TEMP_L = "t760803221ED100000000\r"
    const val AWD_QUERY_CLUTCH_TEMP_R = "t760803221ED200000000\r"
    const val AWD_QUERY_REAR_TEMP     = "t760803221E0100000000\r"

    val AWD_QUERIES = listOf(
        AWD_QUERY_CLUTCH_TEMP_L, AWD_QUERY_CLUTCH_TEMP_R,
        AWD_QUERY_REAR_TEMP
    )

    const val AWD_POLL_INTERVAL_MS = 30_000L
    const val AWD_QUERY_GAP_MS     =    100L
    const val AWD_INITIAL_DELAY_MS = 10_000L


    // ── Powertrain Control Module (PCM 0x7E0 → 0x7E8) ───────────────────────
    // Polled in its own background loop at PCM_POLL_INTERVAL_MS.
    const val PCM_REQUEST_ID  = 0x7E0
    const val PCM_RESPONSE_ID = 0x7E8

    const val PCM_QUERY_ETC_ACTUAL   = "t7E080322093C00000000\r"
    const val PCM_QUERY_ETC_DESIRED  = "t7E080322091A00000000\r"
    const val PCM_QUERY_WGDC         = "t7E080322046200000000\r"
    const val PCM_QUERY_KR_CYL1      = "t7E08032203EC00000000\r"
    const val PCM_QUERY_KR_CYL4      = "t7E08032203EF00000000\r"
    const val PCM_QUERY_KNOCK_COUNT  = "t7E080322040400000000\r"
    const val PCM_QUERY_OAR          = "t7E08032203E800000000\r"
    const val PCM_QUERY_CHARGE_AIR   = "t7E080322046100000000\r"
    const val PCM_QUERY_CAT_TEMP     = "t7E080322F43C00000000\r"
    const val PCM_QUERY_AFR_ACTUAL   = "t7E080322F43400000000\r"
    const val PCM_QUERY_AFR_DESIRED  = "t7E080322F44400000000\r"
    const val PCM_QUERY_TIP_ACTUAL   = "t7E080322033E00000000\r"
    const val PCM_QUERY_TIP_DESIRED  = "t7E080322046600000000\r"
    const val PCM_QUERY_VCT_INTAKE   = "t7E080322031800000000\r"
    const val PCM_QUERY_VCT_EXHAUST  = "t7E080322031900000000\r"
    const val PCM_QUERY_OIL_LIFE     = "t7E080322054B00000000\r"
    const val PCM_QUERY_HP_FUEL_RAIL = "t7E08032201F800000000\r"
    const val PCM_QUERY_FUEL_LEVEL   = "t7E080322F42F00000000\r"
    const val PCM_QUERY_BATTERY      = "t7E080322030400000000\r"
    const val PCM_QUERY_CALC_LOAD     = "t7E080322F40400000000\r"
    const val PCM_QUERY_TIMING_ADV   = "t7E080322F40E00000000\r"
    const val PCM_QUERY_SPARK_ADV    = "t7E080322116B00000000\r"

    // Fuel trims via Ford fast-path 22F4xx (maps to OBD Mode 01 PIDs at Mode 22 rates)
    const val PCM_QUERY_STFT         = "t7E080322F40600000000\r"
    const val PCM_QUERY_LTFT         = "t7E080322F40700000000\r"

    val PCM_FAST_QUERIES = listOf(
        PCM_QUERY_CALC_LOAD, PCM_QUERY_TIMING_ADV,
        PCM_QUERY_KR_CYL1, PCM_QUERY_KR_CYL4, PCM_QUERY_KNOCK_COUNT,
        PCM_QUERY_ETC_ACTUAL, PCM_QUERY_ETC_DESIRED,
        PCM_QUERY_WGDC,
        PCM_QUERY_AFR_ACTUAL, PCM_QUERY_AFR_DESIRED,
        PCM_QUERY_TIP_ACTUAL, PCM_QUERY_TIP_DESIRED,
        PCM_QUERY_VCT_INTAKE, PCM_QUERY_VCT_EXHAUST,
        PCM_QUERY_SPARK_ADV,
        PCM_QUERY_STFT, PCM_QUERY_LTFT
    )
    val PCM_SLOW_QUERIES = listOf(
        PCM_QUERY_OAR,
        PCM_QUERY_CHARGE_AIR, PCM_QUERY_CAT_TEMP,
        PCM_QUERY_OIL_LIFE, PCM_QUERY_HP_FUEL_RAIL, PCM_QUERY_FUEL_LEVEL,
        PCM_QUERY_BATTERY
    )

    const val PCM_FAST_POLL_INTERVAL_MS = 2_000L
    const val PCM_SLOW_POLL_INTERVAL_MS = 30_000L
    const val PCM_QUERY_GAP_MS      =    100L
    const val PCM_INITIAL_DELAY_MS  =  5_000L


    // ── IPC module (candidate 0x720 → 0x728, DIDs TBD) ───────────────────────
    // Address unconfirmed — common Ford IPC addresses: 0x720, 0x760.
    // Use the DID prober to discover the correct address and valid DIDs.
    const val IPC_REQUEST_ID  = 0x720
    const val IPC_RESPONSE_ID = 0x728

    // ── HVAC module (candidate 0x733 → 0x73B, DIDs TBD) ──────────────────────
    // Address unconfirmed — common Ford HVAC addresses: 0x733, 0x764.
    // Use the DID prober to discover the correct address and valid DIDs.
    const val HVAC_REQUEST_ID  = 0x733
    const val HVAC_RESPONSE_ID = 0x73B


    // ── Extended diagnostic session (UDS 10 03 + Mode 22) ────────────────────
    const val PSCM_RESPONSE_ID   = 0x738
    const val FENG_RESPONSE_ID   = 0x72F
    const val RSPROT_RESPONSE_ID = 0x739

    const val EXT_SESSION_BCM    = "t72680210030000000000\r"
    const val EXT_SESSION_PSCM   = "t73080210030000000000\r"
    const val EXT_SESSION_FENG   = "t72780210030000000000\r"
    const val EXT_SESSION_RSPROT = "t73180210030000000000\r"

    const val EXT_QUERY_STEER_ANGLE = "t73080322330200000000\r"
    const val EXT_QUERY_YAW_RATE    = "t73180322F00F00000000\r"
    const val EXT_QUERY_LAT_G       = "t73180322F00D00000000\r"
    const val EXT_QUERY_LON_G       = "t73180322F00E00000000\r"

    const val EXT_POLL_INTERVAL_MS =  200L
    const val EXT_SESSION_GAP_MS   = 1000L
    const val EXT_INITIAL_DELAY_MS = 15_000L

    val EXT_RESPONSE_IDS = listOf(
        BCM_RESPONSE_ID, AWD_RESPONSE_ID, PCM_RESPONSE_ID,
        PSCM_RESPONSE_ID, FENG_RESPONSE_ID, RSPROT_RESPONSE_ID
    )

    const val SLCAN_INIT           = "C\rS6\rO\r"
    const val BCM_FLOW_CONTROL     = "t72683000000000000000\r"
    const val EXT_SESSION_AWD      = "t76080210030000000000\r"
    const val AWD_QUERY_RDU_STATUS = "t760803221E0000000000\r"
    const val PSCM_QUERY_PDC       = "t73080322330600000000\r"
    const val FENG_QUERY_STATUS    = "t72780322F01400000000\r"
    val RSPROT_PROBE_QUERIES = listOf(
        "t73180322EE0100000000\r",
        "t73180322FD0100000000\r"
    )
    val OBD_RESPONSE_IDS = listOf(
        PCM_RESPONSE_ID, BCM_RESPONSE_ID, AWD_RESPONSE_ID,
        PSCM_RESPONSE_ID, FENG_RESPONSE_ID, RSPROT_RESPONSE_ID,
        IPC_RESPONSE_ID, HVAC_RESPONSE_ID
    )
    val BACKOFF_MS = listOf(1000L, 5000L, 10000L)
    const val EXT_QUERY_GAP_MS = 50L

    /**
     * Extracts the 4-digit hex DID from an SLCAN Mode 22 query string.
     * e.g. "t7E08032203ED00000000\r" → 0x03ED
     */
    fun extractDid(query: String): Int? {
        if (query.length < 13) return null
        return query.substring(9, 13).toIntOrNull(16)
    }
}
