package com.openrs.dash.diagnostics

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.openrs.dash.OpenRSDashApp
import com.openrs.dash.data.VehicleState
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import java.io.BufferedWriter
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * A dedicated, high-frequency logging system designed explicitly for reverse engineering.
 * 
 * Records:
 * 1. Raw CAN traffic (candump format)
 * 2. High-frequency (50Hz) CSV dump of the parsed VehicleState
 */
object EngineeringLogger {

    private val _isRecording = MutableStateFlow(false)
    val isRecording = _isRecording.asStateFlow()

    private val _framesLogged = MutableStateFlow(0L)
    val framesLogged = _framesLogged.asStateFlow()

    private val _csvLinesLogged = MutableStateFlow(0L)
    val csvLinesLogged = _csvLinesLogged.asStateFlow()

    private var canWriter: BufferedWriter? = null
    private var csvWriter: BufferedWriter? = null
    private var job: Job? = null
    private var startTime = 0L
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    // Pre-allocated hex lookup
    private val HEX = Array(256) { "%02X".format(it) }

    private fun ByteArray.toCompactHex(): String {
        val sb = StringBuilder(size * 2)
        for (b in this) sb.append(HEX[b.toInt() and 0xFF])
        return sb.toString()
    }

    fun toggle(ctx: Context) {
        if (_isRecording.value) stop(ctx) else start(ctx)
    }

    private fun start(ctx: Context) {
        if (_isRecording.value) return

        val dir = File(ctx.cacheDir, "eng_logs").apply { mkdirs() }
        
        // Clean up old files
        dir.listFiles()?.forEach { it.delete() }

        val canFile = File(dir, "raw_can.log")
        val csvFile = File(dir, "vehicle_state.csv")

        canWriter = canFile.bufferedWriter(Charsets.UTF_8)
        csvWriter = csvFile.bufferedWriter(Charsets.UTF_8)

        canWriter?.write("# Reverse Engineering CAN Log\n")
        canWriter?.write("# Started: ${System.currentTimeMillis()} ms epoch\n")
        
        // Comprehensive CSV header for reverse engineering correlation
        csvWriter?.write("TimeMs,RPM,SpeedKph,BoostPsi,ThrottlePct,ClutchPct,BrakePressure,SteeringAngle,LatG,LonG,OilTempC,CoolantTempC,PTUTempC,RDUTempC,AwdLeftNm,AwdRightNm,Gear,OdometerKm,FuelPct,CalcLoad,STFT,LTFT,TimingAdv,FuelRailKpa,CommandedAfr,ActualAfr,TipActualKpa,TipDesiredKpa,VctIntake,VctExhaust,IgnCorrCyl1,IgnCorrCyl4,KnockSensorCount\n")

        startTime = System.currentTimeMillis()
        _framesLogged.value = 0L
        _csvLinesLogged.value = 0L
        _isRecording.value = true

        // 50Hz (20ms) polling of the parsed VehicleState
        job = scope.launch {
            // Wait for app initialization to finish if needed
            OpenRSDashApp.instance.vehicleState.first()
            
            while (isActive) {
                val vs = OpenRSDashApp.instance.vehicleState.value
                val ms = System.currentTimeMillis() - startTime
                
                val line = buildString {
                    append(ms).append(',')
                    append(vs.rpm).append(',')
                    append(String.format("%.2f", vs.speedKph)).append(',')
                    append(String.format("%.2f", vs.boostPsi)).append(',')
                    append(String.format("%.1f", vs.throttlePct)).append(',')
                    append(String.format("%.1f", vs.clutchPedalPct)).append(',')
                    append(String.format("%.1f", vs.brakePressure)).append(',')
                    append(String.format("%.1f", vs.steeringAngle)).append(',')
                    append(String.format("%.3f", vs.lateralG)).append(',')
                    append(String.format("%.3f", vs.longitudinalG)).append(',')
                    append(String.format("%.1f", vs.oilTempC)).append(',')
                    append(String.format("%.1f", vs.coolantTempC)).append(',')
                    append(String.format("%.1f", vs.ptuTempC)).append(',')
                    append(String.format("%.1f", vs.rduTempC)).append(',')
                    append(String.format("%.1f", vs.awdLeftTorque)).append(',')
                    append(String.format("%.1f", vs.awdRightTorque)).append(',')
                    append(vs.gearDisplay).append(',')
                    append(String.format("%.1f", vs.odometerKm)).append(',')
                    append(String.format("%.1f", vs.fuelLevelPct)).append(',')
                    append(String.format("%.1f", vs.calcLoad)).append(',')
                    append(String.format("%.1f", vs.shortFuelTrim)).append(',')
                    append(String.format("%.1f", vs.longFuelTrim)).append(',')
                    append(String.format("%.2f", vs.timingAdvance)).append(',')
                    append(String.format("%.1f", vs.fuelRailPressure)).append(',')
                    append(String.format("%.2f", vs.commandedAfr)).append(',')
                    append(String.format("%.2f", vs.afrActual)).append(',')
                    append(String.format("%.1f", vs.tipActualKpa)).append(',')
                    append(String.format("%.1f", vs.tipDesiredKpa)).append(',')
                    append(String.format("%.1f", vs.vctIntakeAngle)).append(',')
                    append(String.format("%.1f", vs.vctExhaustAngle)).append(',')
                    append(String.format("%.2f", vs.ignCorrCyl1)).append(',')
                    append(String.format("%.2f", vs.ignCorrCyl4)).append(',')
                    append(vs.knockSensorCount).append('\n')
                }
                
                csvWriter?.write(line)
                val csvCount = _csvLinesLogged.value + 1
                _csvLinesLogged.value = csvCount
                
                if (csvCount % 100L == 0L) {
                    csvWriter?.flush()
                }
                
                delay(20) // 50 Hz
            }
        }
    }

    /**
     * Called from CanDataService / SlcanConnection for every raw frame received.
     */
    fun logFrame(canId: Int, data: ByteArray) {
        if (!_isRecording.value) return
        
        val ms = System.currentTimeMillis() - startTime
        val hex = data.toCompactHex()
        val seconds = ms / 1000.0
        val line = "(%10.3f) can0 %03X#%s\n".format(seconds, canId, hex)
        
        canWriter?.write(line)
        
        val frameCount = _framesLogged.value + 1
        _framesLogged.value = frameCount
        
        if (frameCount % 500L == 0L) {
            canWriter?.flush()
        }
    }

    private fun stop(ctx: Context) {
        if (!_isRecording.value) return
        _isRecording.value = false
        job?.cancel()
        job = null
        
        try {
            canWriter?.flush(); canWriter?.close()
            csvWriter?.flush(); csvWriter?.close()
        } catch (_: Exception) {}
        
        canWriter = null
        csvWriter = null

        // Zip and share automatically
        scope.launch(Dispatchers.IO) {
            try {
                val dir = File(ctx.cacheDir, "eng_logs")
                val zipFile = File(dir, "eng_data_${System.currentTimeMillis()}.zip")
                
                ZipOutputStream(zipFile.outputStream()).use { zos ->
                    listOf("raw_can.log", "vehicle_state.csv").forEach { name ->
                        val f = File(dir, name)
                        if (f.exists()) {
                            zos.putNextEntry(ZipEntry(name))
                            f.inputStream().copyTo(zos)
                            zos.closeEntry()
                        }
                    }
                }
                
                // Trigger Android share sheet
                withContext(Dispatchers.Main) {
                    val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.provider", zipFile)
                    val intent = Intent(Intent.ACTION_SEND).apply {
                        type = "application/zip"
                        putExtra(Intent.EXTRA_STREAM, uri)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val chooser = Intent.createChooser(intent, "Share Engineering Logs").apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    ctx.startActivity(chooser)
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }
}
