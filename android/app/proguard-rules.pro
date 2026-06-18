# ═══════════════════════════════════════════════════════
# openRS ProGuard Rules
# ═══════════════════════════════════════════════════════

# Keep VehicleState data class (used with StateFlow reflection)
-keep class com.openrs.dash.data.VehicleState { *; }
-keep class com.openrs.dash.data.DriveMode { *; }
-keep class com.openrs.dash.data.EscStatus { *; }


# Room entities (drive history database)
-keep class com.openrs.dash.data.SessionEntity { *; }
-keep class com.openrs.dash.data.SnapshotEntity { *; }
-keep class com.openrs.dash.data.DriveEntity { *; }
-keep class com.openrs.dash.data.DrivePointEntity { *; }
-keep class com.openrs.dash.data.DtcScanEntity { *; }
-keep class com.openrs.dash.data.DtcCodeEntity { *; }
-keep class com.openrs.dash.data.LapSessionEntity { *; }
-keep class com.openrs.dash.data.LapEntity { *; }
-keep class com.openrs.dash.data.PerfRunEntity { *; }
-keep class com.openrs.dash.data.DriveBookmarkEntity { *; }
-keep class com.openrs.dash.data.DriveDatabase { *; }

# Kotlin coroutines
-dontwarn kotlinx.coroutines.**
-keep class kotlinx.coroutines.** { *; }

# Prevent merging of FlowCollectors to isolate Dalvik VerifyErrors
-keepnames class * implements kotlinx.coroutines.flow.FlowCollector

# Compose
-dontwarn androidx.compose.**
