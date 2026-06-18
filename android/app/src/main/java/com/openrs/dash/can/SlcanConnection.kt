package com.openrs.dash.can

import com.openrs.dash.OpenRSDashApp
import com.openrs.dash.data.DtcModuleSpec
import com.openrs.dash.data.ModuleScanStatus
import com.openrs.dash.data.VehicleState
import com.openrs.dash.diagnostics.DiagnosticLogger
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.ByteArrayOutputStream

/**
 * Transport-agnostic SLCAN connection.
 */
class SlcanConnection(
    private val transportFactory: () -> SlcanTransport,
    private val maxRetries: Int = 3,
    private val reconnectDelayMs: Long = 5_000L
) {
    private fun addDebugLine(line: String) = OpenRSDashApp.instance.pushDebugLine(line)

    private val _state = MutableStateFlow<AdapterState>(AdapterState.Disconnected)
    val state: StateFlow<AdapterState> = _state.asStateFlow()

    private var frameCount  = 0
    private var lastFpsTime = System.currentTimeMillis()
    private var _fps        = 0.0
    val fps: Double get() = _fps

    @Volatile var firmwareVersion: String = ""
        private set

    val transport: SlcanTransport? get() = _transport

    val commandResponseChannel = Channel<String>(16)

    @Volatile private var _transport: SlcanTransport? = null
    private val _dtcChannel    = Channel<Pair<Int, ByteArray>>(128)
    private val _dtcMutex      = Mutex()
    @Volatile private var _dtcWatchIds: Set<Int> = emptySet()
    @Volatile private var _dtcScanActive: Boolean = false

    suspend fun sendRawQuery(
        responseId: Int,
        frame: String,
        timeoutMs: Long = 1_500L
    ): ByteArray? = _dtcMutex.withLock {
        val transport = _transport ?: return null
        _dtcWatchIds = setOf(responseId)
        _dtcScanActive = true
        while (_dtcChannel.tryReceive().isSuccess) { /* drain stale */ }
        try {
            transport.writeLine(frame)
            val deadline = System.currentTimeMillis() + timeoutMs
            while (System.currentTimeMillis() < deadline) {
                val remaining = deadline - System.currentTimeMillis()
                if (remaining <= 0) break
                val resp = withTimeoutOrNull(remaining) { _dtcChannel.receive() } ?: break
                if (resp.first == responseId) return@withLock resp.second
            }
            null
        } finally {
            _dtcScanActive = false
            _dtcWatchIds = emptySet()
        }
    }

    fun connectHybrid(
        onObdUpdate: (VehicleState) -> Unit,
        getCurrentState: () -> VehicleState
    ): Flow<Pair<Int, ByteArray>> = channelFlow {

        var failedAttempts = 0
        var consecutiveDrops = 0

        while (currentCoroutineContext().isActive && failedAttempts < maxRetries) {
            var connectionSucceeded = false
            var connectedAtMs = 0L
            val transport = transportFactory()
            try {
                _state.value = AdapterState.Connecting
                addDebugLine("--- ${transport.label} ---")
                transport.open()

                transport.writeLine(ObdConstants.SLCAN_INIT)
                transport.writeLine("OPENRS?\r")

                val HANDSHAKE_TIMEOUT_MS = 3_000L
                val handshakeDeadline = System.currentTimeMillis() + HANDSHAKE_TIMEOUT_MS
                var handshakeOk = false
                var firstLine: String? = null
                while (System.currentTimeMillis() < handshakeDeadline) {
                    val remaining = handshakeDeadline - System.currentTimeMillis()
                    if (remaining <= 0) break
                    val line = withTimeoutOrNull(remaining) {
                        try { transport.readLine() } catch (_: Exception) { null }
                    }
                    if (line == null) break
                    if (line.startsWith("OPENRS:") || SlcanParser.parse(line) != null) {
                        handshakeOk = true
                        firstLine = line
                        break
                    }
                }
                if (!handshakeOk) {
                    throw RuntimeException("Device did not respond to SLCAN init")
                }

                _state.value = AdapterState.Connected
                _transport = transport
                connectionSucceeded = true
                connectedAtMs = System.currentTimeMillis()
                failedAttempts = 0
                firmwareVersion = transport.stockFirmwareLabel
                val bcmIsoTp = IsoTpBuffer()
                val nrcTracker = NrcTracker()
                var lastSentPcmDid = -1

                // ── BCM OBD poller ────────────────────────────────────────
                val obdJob = launch {
                    delay(ObdConstants.BCM_INITIAL_DELAY_MS)
                    ObdConstants.BCM_TPMS_ID_QUERIES.forEach { q ->
                        try { transport.writeLine(q) } catch (_: Exception) { }
                        delay(ObdConstants.BCM_QUERY_GAP_MS)
                    }
                    while (isActive) {
                        val activePage = OpenRSDashApp.instance.activePage.value
                        val bcmQueries = mutableListOf(
                            ObdConstants.BCM_QUERY_TPMS_PSI_LF,
                            ObdConstants.BCM_QUERY_TPMS_PSI_RF,
                            ObdConstants.BCM_QUERY_TPMS_PSI_LR,
                            ObdConstants.BCM_QUERY_TPMS_PSI_RR
                        )

                        if (activePage == 3 || activePage == 4) { // Trip, Garage
                            bcmQueries.add(ObdConstants.BCM_QUERY_ODOMETER)
                            bcmQueries.add(ObdConstants.BCM_QUERY_BATT_SOC)
                            bcmQueries.add(ObdConstants.BCM_QUERY_BATT_TEMP)
                            bcmQueries.add(ObdConstants.BCM_QUERY_CABIN_TEMP)
                        }

                        bcmQueries.forEach { q ->
                            try { transport.writeLine(q) } catch (_: Exception) { }
                            delay(ObdConstants.BCM_QUERY_GAP_MS)
                        }

                        if (activePage == 0 || activePage == 2) { // Drive, Temps
                            ObdConstants.AWD_QUERIES.forEach { q ->
                                try { transport.writeLine(q) } catch (_: Exception) { }
                                delay(ObdConstants.BCM_QUERY_GAP_MS)
                            }
                        }
                        delay(ObdConstants.BCM_POLL_INTERVAL_MS)
                    }
                }

                // ── PCM Fast OBD poller ───────────────────────────────────
                val pcmFastJob = launch {
                    delay(ObdConstants.PCM_INITIAL_DELAY_MS)
                    while (isActive) {
                        val activePage = OpenRSDashApp.instance.activePage.value
                        val fastQueries = mutableListOf(
                            ObdConstants.PCM_QUERY_KNOCK_COUNT,
                            ObdConstants.PCM_QUERY_KR_CYL1,
                            ObdConstants.PCM_QUERY_KR_CYL4
                        )

                        if (activePage == 1) { // Perf Page
                            fastQueries.apply {
                                add(ObdConstants.PCM_QUERY_CALC_LOAD)
                                add(ObdConstants.PCM_QUERY_TIMING_ADV)
                                add(ObdConstants.PCM_QUERY_ETC_ACTUAL)
                                add(ObdConstants.PCM_QUERY_ETC_DESIRED)
                                add(ObdConstants.PCM_QUERY_WGDC)
                                add(ObdConstants.PCM_QUERY_AFR_ACTUAL)
                                add(ObdConstants.PCM_QUERY_AFR_DESIRED)
                                add(ObdConstants.PCM_QUERY_TIP_ACTUAL)
                                add(ObdConstants.PCM_QUERY_TIP_DESIRED)
                                add(ObdConstants.PCM_QUERY_VCT_INTAKE)
                                add(ObdConstants.PCM_QUERY_VCT_EXHAUST)
                                add(ObdConstants.PCM_QUERY_SPARK_ADV)
                                add(ObdConstants.PCM_QUERY_STFT)
                                add(ObdConstants.PCM_QUERY_LTFT)
                            }
                        }

                        fastQueries.forEach { q ->
                            val did = ObdConstants.extractDid(q)
                            if (did != null && nrcTracker.isSuppressed(did)) return@forEach
                            lastSentPcmDid = did ?: -1
                            try { transport.writeLine(q) } catch (_: Exception) { }
                            delay(ObdConstants.PCM_QUERY_GAP_MS)
                        }
                        delay(ObdConstants.PCM_FAST_POLL_INTERVAL_MS)
                    }
                }

                // ── PCM Slow OBD poller ───────────────────────────────────
                val pcmSlowJob = launch {
                    delay(ObdConstants.PCM_INITIAL_DELAY_MS + 10_000L)
                    while (isActive) {
                        val activePage = OpenRSDashApp.instance.activePage.value
                        val slowQueries = mutableListOf<String>()

                        when (activePage) {
                            1 -> { // Perf
                                slowQueries.add(ObdConstants.PCM_QUERY_HP_FUEL_RAIL)
                                slowQueries.add(ObdConstants.PCM_QUERY_OAR)
                            }
                            2 -> { // Temps
                                slowQueries.add(ObdConstants.PCM_QUERY_CHARGE_AIR)
                                slowQueries.add(ObdConstants.PCM_QUERY_CAT_TEMP)
                            }
                            0, 3, 4 -> { // Drive, Trip, Garage
                                slowQueries.add(ObdConstants.PCM_QUERY_FUEL_LEVEL)
                                slowQueries.add(ObdConstants.PCM_QUERY_BATTERY)
                                if (activePage == 4) slowQueries.add(ObdConstants.PCM_QUERY_OIL_LIFE)
                            }
                        }

                        slowQueries.distinct().forEach { q ->
                            val did = ObdConstants.extractDid(q)
                            if (did != null && nrcTracker.isSuppressed(did)) return@forEach
                            lastSentPcmDid = did ?: -1
                            try { transport.writeLine(q) } catch (_: Exception) { }
                            delay(ObdConstants.PCM_QUERY_GAP_MS)
                        }
                        delay(ObdConstants.PCM_SLOW_POLL_INTERVAL_MS)
                    }
                }

                val fengMisses   = java.util.concurrent.atomic.AtomicInteger(0)
                val rsprotMisses = java.util.concurrent.atomic.AtomicInteger(0)
                val PROBE_TIMEOUT_CYCLES = 3

                // ── Extended session poller ───────────────────────────────
                val extJob = launch {
                    delay(ObdConstants.EXT_INITIAL_DELAY_MS)
                    
                    // Enter extended sessions ONCE to prevent resetting ECUs and flashing dash lights
                    try { transport.writeLine(ObdConstants.EXT_SESSION_AWD);   delay(ObdConstants.EXT_SESSION_GAP_MS) } catch (_: Exception) { }
                    try { transport.writeLine(ObdConstants.EXT_SESSION_PSCM);  delay(ObdConstants.EXT_SESSION_GAP_MS) } catch (_: Exception) { }
                    if (fengMisses.get() < PROBE_TIMEOUT_CYCLES) {
                        try { transport.writeLine(ObdConstants.EXT_SESSION_FENG);  delay(ObdConstants.EXT_SESSION_GAP_MS) } catch (_: Exception) { }
                    }
                    if (rsprotMisses.get() < PROBE_TIMEOUT_CYCLES) {
                        try { transport.writeLine(ObdConstants.EXT_SESSION_RSPROT); delay(ObdConstants.EXT_SESSION_GAP_MS) } catch (_: Exception) { }
                    }

                    var odometerPolled = false
                    while (isActive) {
                        if (!odometerPolled) {
                            try { transport.writeLine(ObdConstants.EXT_SESSION_BCM);   delay(ObdConstants.EXT_SESSION_GAP_MS)
                                  transport.writeLine(ObdConstants.BCM_QUERY_ODOMETER); delay(ObdConstants.EXT_QUERY_GAP_MS)
                                  odometerPolled = true } catch (_: Exception) { }
                        }
                        try { transport.writeLine(ObdConstants.AWD_QUERY_RDU_STATUS); delay(ObdConstants.EXT_QUERY_GAP_MS) } catch (_: Exception) { }
                        try { transport.writeLine(ObdConstants.PSCM_QUERY_PDC);    delay(ObdConstants.EXT_QUERY_GAP_MS) } catch (_: Exception) { }
                        
                        if (fengMisses.get() < PROBE_TIMEOUT_CYCLES) {
                            try { transport.writeLine(ObdConstants.FENG_QUERY_STATUS); delay(ObdConstants.EXT_QUERY_GAP_MS) } catch (_: Exception) { }
                            if (fengMisses.incrementAndGet() >= PROBE_TIMEOUT_CYCLES) {
                                onObdUpdate(getCurrentState().copy(fengTimedOut = true))
                            }
                        }
                        if (rsprotMisses.get() < PROBE_TIMEOUT_CYCLES) {
                            ObdConstants.RSPROT_PROBE_QUERIES.forEach { q ->
                                try { transport.writeLine(q);                               delay(ObdConstants.EXT_QUERY_GAP_MS) } catch (_: Exception) { }
                            }
                            if (rsprotMisses.incrementAndGet() >= PROBE_TIMEOUT_CYCLES) {
                                onObdUpdate(getCurrentState().copy(rsprotTimedOut = true))
                            }
                        }
                        delay(ObdConstants.EXT_POLL_INTERVAL_MS)
                    }
                }

                var firmwareKnown = false
                val probeStartMs  = System.currentTimeMillis()
                val PROBE_GRACE_MS = 3_000L

                if (firstLine != null && firstLine.startsWith("OPENRS:")) {
                    firmwareKnown = true
                    val version = firstLine.removePrefix("OPENRS:").trim()
                    firmwareVersion = "openRS_ $version"
                    OpenRSDashApp.instance.isOpenRsFirmware.value = true
                    OpenRSDashApp.instance.firmwareVersionLabel.value = firmwareVersion
                    DiagnosticLogger.isOpenRsFirmware = true
                    DiagnosticLogger.firmwareVersion = firmwareVersion
                    addDebugLine("Firmware: openRS_ $version \u2713")
                }

                try {
                    while (currentCoroutineContext().isActive) {
                        val line = try { transport.readLine() } catch (e: Exception) { null } ?: break

                        if (!firmwareKnown) {
                            if (line.startsWith("OPENRS:")) {
                                firmwareKnown = true
                                val version = line.removePrefix("OPENRS:").trim()
                                firmwareVersion = "openRS_ $version"
                                OpenRSDashApp.instance.isOpenRsFirmware.value = true
                                OpenRSDashApp.instance.firmwareVersionLabel.value = firmwareVersion
                                continue
                            } else if (System.currentTimeMillis() - probeStartMs >= PROBE_GRACE_MS) {
                                firmwareKnown = true
                                firmwareVersion = transport.stockFirmwareLabel
                                OpenRSDashApp.instance.isOpenRsFirmware.value = false
                            }
                        }

                        if (line.startsWith("+FRS:")) {
                            commandResponseChannel.trySend(line)
                            continue
                        }

                        val frame = SlcanParser.parse(line) ?: continue
                        
                        com.openrs.dash.diagnostics.EngineeringLogger.logFrame(frame.first, frame.second)

                        if (_dtcScanActive && frame.first in _dtcWatchIds) {
                            _dtcChannel.trySend(frame)
                            continue
                        }

                        if (frame.first in ObdConstants.OBD_RESPONSE_IDS) {
                            DiagnosticLogger.logObdFrame(frame.first, frame.second)
                        }

                        if (frame.first == ObdConstants.BCM_RESPONSE_ID) {
                            val (reassembled, isFF, isSF) = bcmIsoTp.feed(frame.second)
                            if (isFF) {
                                try { transport.writeLine(ObdConstants.BCM_FLOW_CONTROL) } catch (_: Exception) {}
                            }
                            if (reassembled != null) {
                                if (isSF) ObdResponseParser.parseBcmResponse(frame.second, getCurrentState(), onObdUpdate)
                                else      ObdResponseParser.parseBcmReassembled(reassembled, getCurrentState(), onObdUpdate)
                            }
                            continue
                        }
                        if (frame.first == ObdConstants.AWD_RESPONSE_ID) {
                            ObdResponseParser.parseAwdResponse(frame.second, getCurrentState(), onObdUpdate)
                            continue
                        }
                        if (frame.first == ObdConstants.PCM_RESPONSE_ID) {
                            if (frame.second.size >= 4 && (frame.second[1].toInt() and 0xFF) == 0x7F) {
                                val nrcCode = frame.second[3].toInt() and 0xFF
                                if (nrcTracker.recordNrc(lastSentPcmDid, nrcCode, System.currentTimeMillis())) {
                                    DiagnosticLogger.snapshotNrc(nrcTracker)
                                }
                                continue
                            }
                            ObdResponseParser.parsePcmResponse(frame.second, getCurrentState(), onObdUpdate)
                            continue
                        }
                        if (frame.first == ObdConstants.PSCM_RESPONSE_ID) {
                            ObdResponseParser.parsePscmResponse(frame.second, getCurrentState(), onObdUpdate)
                            continue
                        }
                        if (frame.first == ObdConstants.FENG_RESPONSE_ID) {
                            fengMisses.set(0)
                            ObdResponseParser.parseFengResponse(frame.second, getCurrentState(), onObdUpdate)
                            continue
                        }
                        if (frame.first == ObdConstants.RSPROT_RESPONSE_ID) {
                            rsprotMisses.set(0)
                            ObdResponseParser.parseRsprotResponse(frame.second, getCurrentState(), onObdUpdate) { addDebugLine(it) }
                            continue
                        }

                        send(frame)
                        trackFps()
                    }
                } finally {
                    obdJob.cancel()
                    pcmFastJob.cancel()
                    pcmSlowJob.cancel()
                    extJob.cancel()
                }
            } catch (e: CancellationException) {
                _state.value = AdapterState.Disconnected
                throw e
            } catch (e: Exception) {
                if (!connectionSucceeded) failedAttempts++
                _state.value = AdapterState.Error(e.message ?: "Connection failed")
            } finally {
                _transport = null
                _dtcScanActive = false
                transport.close()
            }

            if (!currentCoroutineContext().isActive) break
            if (failedAttempts >= maxRetries) {
                _state.value = AdapterState.Idle
                break
            }

            _state.value = AdapterState.Disconnected
            delay(reconnectDelayMs)
        }
    }.flowOn(Dispatchers.IO)

    private fun trackFps() {
        frameCount++
        val now = System.currentTimeMillis()
        if (now - lastFpsTime >= 1_000) {
            _fps = frameCount * 1_000.0 / (now - lastFpsTime)
            frameCount  = 0
            lastFpsTime = now
        }
    }

    suspend fun performDtcScan(
        modules: List<DtcModuleSpec>,
        onModuleProgress: ((String, ModuleScanStatus?) -> Unit)? = null
    ): Map<String, ByteArray> =
        _dtcMutex.withLock {
            val transport = _transport ?: return emptyMap()
            val results = mutableMapOf<String, ByteArray>()

            _dtcWatchIds = modules.map { it.responseId }.toSet()
            _dtcScanActive = true
            while (_dtcChannel.tryReceive().isSuccess) { /* drain stale */ }

            try {
                val extModules = modules.filter { it.needsExtSession && it.extSessionFrame != null }
                for (m in extModules) {
                    try { transport.writeLine(m.extSessionFrame!!) } catch (_: Exception) { }
                    delay(ObdConstants.EXT_SESSION_GAP_MS)
                }
                if (extModules.isNotEmpty()) delay(200L)

                val buffers = mutableMapOf<Int, IsoTpBuffer>()
                val fcSent = mutableSetOf<Int>()
                val moduleByResp = modules.associateBy { it.responseId }

                modules.forEach { m ->
                    onModuleProgress?.invoke(m.name, null)
                    buffers[m.responseId] = IsoTpBuffer()
                }

                for (module in modules) {
                    val reqFrame = "t%03X8031902FF00000000\r".format(module.requestId)
                    try { transport.writeLine(reqFrame) } catch (_: Exception) {
                        onModuleProgress?.invoke(module.name, ModuleScanStatus.ERROR)
                    }
                    delay(50L)
                }

                val deadline = System.currentTimeMillis() + 3_500L
                while (results.size < modules.size && System.currentTimeMillis() < deadline) {
                    val remaining = deadline - System.currentTimeMillis()
                    if (remaining <= 0) break
                    val frame = withTimeoutOrNull(remaining) { _dtcChannel.receive() } ?: break

                    val buf = buffers[frame.first] ?: continue
                    val (payload, isFF, isSF) = buf.feed(frame.second)

                    if (isFF && frame.first !in fcSent) {
                        val mod = moduleByResp[frame.first] ?: continue
                        val fcFrame = "t%03X83000000000000000\r".format(mod.requestId)
                        try { transport.writeLine(fcFrame) } catch (_: Exception) { }
                        fcSent += frame.first
                    }

                    if (payload != null || isSF) {
                        val completedPayload = payload ?: continue
                        val mod = moduleByResp[frame.first] ?: continue
                        results[mod.name] = completedPayload
                        onModuleProgress?.invoke(mod.name, ModuleScanStatus.OK)
                    }
                }

                for (module in modules) {
                    if (module.name !in results) {
                        onModuleProgress?.invoke(module.name, ModuleScanStatus.TIMEOUT)
                    }
                }
            } finally {
                _dtcScanActive = false
                _dtcWatchIds   = emptySet()
            }
            results
        }

    suspend fun performDtcClear(modules: List<DtcModuleSpec>): Map<String, Boolean> =
        _dtcMutex.withLock {
            val transport = _transport ?: return emptyMap()
            val results = mutableMapOf<String, Boolean>()
            _dtcWatchIds = modules.map { it.responseId }.toSet()
            _dtcScanActive = true
            while (_dtcChannel.tryReceive().isSuccess) { /* drain stale */ }
            try {
                for (module in modules) {
                    val reqFrame = "t%03X80414FFFFFF000000\r".format(module.requestId)
                    try { transport.writeLine(reqFrame) } catch (_: Exception) { continue }
                    val payload = assembleIsotpResponse(transport, module.responseId, module.requestId, 2_000L)
                    results[module.name] = payload != null &&
                        payload.isNotEmpty() &&
                        (payload[0].toInt() and 0xFF) == 0x54
                    delay(300L)
                }
            } finally {
                _dtcScanActive = false
                _dtcWatchIds   = emptySet()
            }
            results
        }

    private suspend fun assembleIsotpResponse(
        transport: SlcanTransport,
        responseId: Int,
        requestId: Int,
        timeoutMs: Long
    ): ByteArray? {
        val deadline = System.currentTimeMillis() + timeoutMs
        var totalLen = 0; var received = 0
        val buf = ByteArrayOutputStream(); var seqNext = 1

        while (System.currentTimeMillis() < deadline) {
            val remaining = deadline - System.currentTimeMillis()
            if (remaining <= 0) break
            val frame = withTimeoutOrNull(remaining) { _dtcChannel.receive() } ?: break
            if (frame.first != responseId) continue
            val data = frame.second; if (data.isEmpty()) continue
            when ((data[0].toInt() and 0xF0) shr 4) {
                0 -> {
                    val len = data[0].toInt() and 0x0F
                    if (len <= 0 || data.size < len + 1) return null
                    return data.copyOfRange(1, 1 + len)
                }
                1 -> {
                    totalLen = ((data[0].toInt() and 0x0F) shl 8) or (data[1].toInt() and 0xFF)
                    val fb = minOf(6, totalLen, data.size - 2); if (fb > 0) buf.write(data, 2, fb); received = fb
                    val fcFrame = "t%03X83000000000000000\r".format(requestId)
                    try { transport.writeLine(fcFrame) } catch (_: Exception) { }
                }
                2 -> {
                    val seq = data[0].toInt() and 0x0F; if (seq != seqNext) break
                    seqNext = (seqNext + 1) and 0x0F
                    val take = minOf(7, data.size - 1, totalLen - received)
                    if (take <= 0) break; buf.write(data, 1, take); received += take
                    if (received >= totalLen) return buf.toByteArray()
                }
            }
        }
        return if (buf.size() > 0) buf.toByteArray() else null
    }

    suspend fun performFreezeFrameIdentification(
        module: DtcModuleSpec
    ): ByteArray? = _dtcMutex.withLock {
        val transport = _transport ?: return null
        _dtcWatchIds = setOf(module.responseId)
        _dtcScanActive = true
        while (_dtcChannel.tryReceive().isSuccess) { /* drain */ }
        try {
            val req = "t%03X8031904FF00000000\r".format(module.requestId)
            try { transport.writeLine(req) } catch (_: Exception) { return null }
            assembleIsotpResponse(transport, module.responseId, module.requestId, 3_000L)
        } finally {
            _dtcScanActive = false
            _dtcWatchIds = emptySet()
        }
    }

    suspend fun performFreezeFrameRead(
        module: DtcModuleSpec,
        dtcBytes: ByteArray,
        recordNumber: Int
    ): ByteArray? = _dtcMutex.withLock {
        val transport = _transport ?: return null
        _dtcWatchIds = setOf(module.responseId)
        _dtcScanActive = true
        while (_dtcChannel.tryReceive().isSuccess) { /* drain */ }
        try {
            val req = "t%03X8061905%02X%02X%02X%02X00\r".format(
                module.requestId,
                dtcBytes[0].toInt() and 0xFF,
                dtcBytes[1].toInt() and 0xFF,
                dtcBytes[2].toInt() and 0xFF,
                recordNumber
            )
            try { transport.writeLine(req) } catch (_: Exception) { return null }
            assembleIsotpResponse(transport, module.responseId, module.requestId, 3_000L)
        } finally {
            _dtcScanActive = false
            _dtcWatchIds = emptySet()
        }
    }

    private fun nrcLabel(code: Int): String = when (code) {
        0x31 -> "requestOutOfRange"
        0x22 -> "conditionsNotCorrect"
        0x33 -> "securityAccessDenied"
        else -> "0x%02X".format(code)
    }
}
