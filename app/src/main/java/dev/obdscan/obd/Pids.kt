package dev.obdscan.obd

/** A SAE J1979 Mode 01 parameter with its decoding formula (A, B, ... = data bytes). */
data class Pid(
    val id: Int,
    val name: String,
    val short: String,
    val unit: String,
    val min: Double,
    val max: Double,
    val bytes: Int,
    /** Read by the ELM327 itself (an AT command), not asked from the car's ECU. Always available. */
    val viaAdapter: Boolean = false,
    val decode: (IntArray) -> Double,
) {
    val hex: String get() = if (viaAdapter) "ATRV" else "%02X".format(id)
}

// Small helpers so the table below reads like the SAE J1979 formulas.
private fun u16(d: IntArray, i: Int = 0): Double = (d[i] * 256 + d[i + 1]).toDouble()
private fun s16(d: IntArray, i: Int = 0): Double = (d[i] * 256 + d[i + 1]).let { if (it >= 0x8000) it - 0x10000 else it }.toDouble()
private fun pct(a: Int): Double = a * 100.0 / 255
private fun trim(a: Int): Double = a / 1.28 - 100
private fun lambda(d: IntArray): Double = u16(d) * 2 / 65536

object Pids {
    /**
     * Mode 01 PIDs that decode to a single number. Bitfield / enum PIDs (01, 03, 12, 13, 1C, 1D, 1E, 51 …)
     * are read elsewhere or not useful as a live value, so they are not listed here.
     * Ordered by PID, like the sensor picker shows them.
     */
    /** 12 V battery at the OBD socket (pin 16), measured by the adapter with ATRV. Id is outside the Mode 01 range. */
    const val BATTERY_ID = 0x100
    val battery = Pid(BATTERY_ID, "Battery voltage (12 V, measured by adapter)", "Battery", "V", 10.0, 16.0, 0,
        viaAdapter = true) { error("read with ATRV, see ObdSession.readPid") }

    val all: List<Pid> = listOf(
        battery,
        Pid(0x04, "Calculated engine load", "Load", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x05, "Coolant temperature", "Coolant", "°C", -40.0, 130.0, 1) { it[0] - 40.0 },
        Pid(0x06, "Short term fuel trim B1", "STFT B1", "%", -25.0, 25.0, 1) { trim(it[0]) },
        Pid(0x07, "Long term fuel trim B1", "LTFT B1", "%", -25.0, 25.0, 1) { trim(it[0]) },
        Pid(0x08, "Short term fuel trim B2", "STFT B2", "%", -25.0, 25.0, 1) { trim(it[0]) },
        Pid(0x09, "Long term fuel trim B2", "LTFT B2", "%", -25.0, 25.0, 1) { trim(it[0]) },
        Pid(0x0A, "Fuel pressure (gauge)", "Fuel press.", "kPa", 0.0, 765.0, 1) { it[0] * 3.0 },
        Pid(0x0B, "Intake manifold pressure", "MAP", "kPa", 0.0, 255.0, 1) { it[0].toDouble() },
        Pid(0x0C, "Engine speed", "RPM", "rpm", 0.0, 7000.0, 2) { u16(it) / 4 },
        Pid(0x0D, "Vehicle speed", "Speed", "km/h", 0.0, 200.0, 1) { it[0].toDouble() },
        Pid(0x0E, "Timing advance", "Timing", "°", -64.0, 63.5, 1) { it[0] / 2.0 - 64 },
        Pid(0x0F, "Intake air temperature", "IAT", "°C", -40.0, 100.0, 1) { it[0] - 40.0 },
        Pid(0x10, "MAF air flow rate", "MAF", "g/s", 0.0, 150.0, 2) { u16(it) / 100 },
        Pid(0x11, "Throttle position", "Throttle", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x14, "O2 sensor B1S1 voltage", "O2 B1S1", "V", 0.0, 1.275, 1) { it[0] / 200.0 },
        Pid(0x15, "O2 sensor B1S2 voltage", "O2 B1S2", "V", 0.0, 1.275, 1) { it[0] / 200.0 },
        Pid(0x16, "O2 sensor B1S3 voltage", "O2 B1S3", "V", 0.0, 1.275, 1) { it[0] / 200.0 },
        Pid(0x17, "O2 sensor B1S4 voltage", "O2 B1S4", "V", 0.0, 1.275, 1) { it[0] / 200.0 },
        Pid(0x18, "O2 sensor B2S1 voltage", "O2 B2S1", "V", 0.0, 1.275, 1) { it[0] / 200.0 },
        Pid(0x19, "O2 sensor B2S2 voltage", "O2 B2S2", "V", 0.0, 1.275, 1) { it[0] / 200.0 },
        Pid(0x1A, "O2 sensor B2S3 voltage", "O2 B2S3", "V", 0.0, 1.275, 1) { it[0] / 200.0 },
        Pid(0x1B, "O2 sensor B2S4 voltage", "O2 B2S4", "V", 0.0, 1.275, 1) { it[0] / 200.0 },
        Pid(0x1F, "Run time since engine start", "Run time", "s", 0.0, 65535.0, 2) { u16(it) },
        Pid(0x21, "Distance travelled with MIL on", "MIL dist.", "km", 0.0, 65535.0, 2) { u16(it) },
        Pid(0x22, "Fuel rail pressure (relative to manifold)", "Rail press. rel", "kPa", 0.0, 5177.0, 2) { u16(it) * 0.079 },
        Pid(0x23, "Fuel rail gauge pressure (diesel / GDI)", "Rail press.", "kPa", 0.0, 200_000.0, 2) { u16(it) * 10 },
    ) + (0..7).map { n ->
        // Wide-range O2 sensors, voltage type: λ = 2/65536·(256A+B). Sensor numbering follows PID 13/1D.
        Pid(0x24 + n, "O2 sensor ${n + 1} lambda (wide range, voltage)", "Lambda S${n + 1}", "λ", 0.0, 2.0, 2) { lambda(it) }
    } + listOf(
        Pid(0x2C, "Commanded EGR", "EGR cmd", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x2D, "EGR error", "EGR error", "%", -100.0, 100.0, 1) { trim(it[0]) },
        Pid(0x2E, "Commanded evaporative purge", "Evap purge", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x2F, "Fuel tank level", "Fuel", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x30, "Warm-ups since codes cleared", "Warm-ups", "", 0.0, 255.0, 1) { it[0].toDouble() },
        Pid(0x31, "Distance since codes cleared", "Dist. cleared", "km", 0.0, 65535.0, 2) { u16(it) },
        Pid(0x32, "Evap system vapour pressure", "Evap press.", "Pa", -8192.0, 8192.0, 2) { s16(it) / 4 },
        Pid(0x33, "Barometric pressure", "Baro", "kPa", 0.0, 255.0, 1) { it[0].toDouble() },
    ) + (0..7).map { n ->
        // Wide-range O2 sensors, current type (most modern cars): same λ formula in bytes A,B.
        Pid(0x34 + n, "O2 sensor ${n + 1} lambda (wide range, current)", "Lambda S${n + 1} (I)", "λ", 0.0, 2.0, 2) { lambda(it) }
    } + listOf(
        Pid(0x3C, "Catalyst temperature B1S1", "Cat B1S1", "°C", -40.0, 1000.0, 2) { u16(it) / 10 - 40 },
        Pid(0x3D, "Catalyst temperature B2S1", "Cat B2S1", "°C", -40.0, 1000.0, 2) { u16(it) / 10 - 40 },
        Pid(0x3E, "Catalyst temperature B1S2", "Cat B1S2", "°C", -40.0, 1000.0, 2) { u16(it) / 10 - 40 },
        Pid(0x3F, "Catalyst temperature B2S2", "Cat B2S2", "°C", -40.0, 1000.0, 2) { u16(it) / 10 - 40 },
        Pid(0x42, "Control module voltage", "Voltage", "V", 0.0, 16.0, 2) { u16(it) / 1000 },
        Pid(0x43, "Absolute load value", "Abs. load", "%", 0.0, 200.0, 2) { u16(it) * 100 / 255 },
        Pid(0x44, "Commanded air-fuel equivalence ratio", "Lambda cmd", "λ", 0.0, 2.0, 2) { lambda(it) },
        Pid(0x45, "Relative throttle position", "Rel. throttle", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x46, "Ambient air temperature", "Ambient", "°C", -40.0, 60.0, 1) { it[0] - 40.0 },
        Pid(0x47, "Absolute throttle position B", "Throttle B", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x48, "Absolute throttle position C", "Throttle C", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x49, "Accelerator pedal position D", "Pedal D", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x4A, "Accelerator pedal position E", "Pedal E", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x4B, "Accelerator pedal position F", "Pedal F", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x4C, "Commanded throttle actuator", "Throttle cmd", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x4D, "Time run with MIL on", "MIL time", "min", 0.0, 65535.0, 2) { u16(it) },
        Pid(0x4E, "Time since codes cleared", "Time cleared", "min", 0.0, 65535.0, 2) { u16(it) },
        Pid(0x52, "Ethanol fuel percentage", "Ethanol", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x53, "Absolute evap system vapour pressure", "Evap abs.", "kPa", 0.0, 327.675, 2) { u16(it) / 200 },
        Pid(0x54, "Evap system vapour pressure (wide)", "Evap press. W", "Pa", -32767.0, 32768.0, 2) { u16(it) - 32767 },
        Pid(0x55, "Short term secondary O2 trim B1", "STFT2 B1", "%", -25.0, 25.0, 1) { trim(it[0]) },
        Pid(0x56, "Long term secondary O2 trim B1", "LTFT2 B1", "%", -25.0, 25.0, 1) { trim(it[0]) },
        Pid(0x57, "Short term secondary O2 trim B2", "STFT2 B2", "%", -25.0, 25.0, 1) { trim(it[0]) },
        Pid(0x58, "Long term secondary O2 trim B2", "LTFT2 B2", "%", -25.0, 25.0, 1) { trim(it[0]) },
        Pid(0x59, "Fuel rail absolute pressure", "Rail abs.", "kPa", 0.0, 200_000.0, 2) { u16(it) * 10 },
        Pid(0x5A, "Relative accelerator pedal position", "Rel. pedal", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x5B, "Hybrid battery pack remaining life", "Hybrid batt.", "%", 0.0, 100.0, 1) { pct(it[0]) },
        Pid(0x5C, "Engine oil temperature", "Oil temp", "°C", -40.0, 150.0, 1) { it[0] - 40.0 },
        Pid(0x5D, "Fuel injection timing", "Inj. timing", "°", -210.0, 302.0, 2) { u16(it) / 128 - 210 },
        Pid(0x5E, "Engine fuel rate", "Fuel rate", "L/h", 0.0, 30.0, 2) { u16(it) / 20 },
        Pid(0x61, "Driver's demand engine torque", "Torque dem.", "%", -125.0, 130.0, 1) { it[0] - 125.0 },
        Pid(0x62, "Actual engine torque", "Torque", "%", -125.0, 130.0, 1) { it[0] - 125.0 },
        Pid(0x63, "Engine reference torque", "Ref. torque", "Nm", 0.0, 65535.0, 2) { u16(it) },
        // 67/68: byte A says which sensors exist, B is sensor 1.
        Pid(0x67, "Coolant temperature sensor 1", "Coolant S1", "°C", -40.0, 130.0, 2) { it[1] - 40.0 },
        Pid(0x68, "Intake air temperature sensor 1", "IAT S1", "°C", -40.0, 100.0, 2) { it[1] - 40.0 },
        Pid(0x8E, "Engine friction torque", "Friction", "%", -125.0, 130.0, 1) { it[0] - 125.0 },
        Pid(0xA2, "Cylinder fuel rate", "Cyl. fuel", "mg/stroke", 0.0, 2048.0, 2) { u16(it) / 32 },
        Pid(0xA6, "Odometer", "Odometer", "km", 0.0, 1_000_000.0, 4) {
            ((it[0].toLong() shl 24) or (it[1].toLong() shl 16) or (it[2].toLong() shl 8) or it[3].toLong()) / 10.0
        },
    )

    val byId: Map<Int, Pid> = all.associateBy { it.id }

    /** Sensible defaults for the Live / Dashboard screens. */
    val defaultSelection = listOf(0x0C, 0x0D, 0x05, 0x04)
}
