package dev.obdscan.data

import java.util.Calendar

/** What the 17 characters of a VIN say by themselves, without any online lookup. */
data class VinInfo(
    val vin: String,
    val valid: Boolean,
    val problem: String? = null,
    val manufacturer: String? = null,
    val country: String? = null,
    val region: String? = null,
    /** Model-year code (10th character) – most likely year; makers outside North America don't always fill it. */
    val modelYear: Int? = null,
    /** Mandatory only in North America; elsewhere a mismatch is normal. */
    val checkDigitOk: Boolean = false,
    /** VW-group platform code (7th–8th character), e.g. "Golf VII (5G)". */
    val platform: String? = null,
)

object VinDecoder {

    fun clean(raw: String): String = raw.uppercase().filter { it.isLetterOrDigit() }

    fun decode(raw: String, currentYear: Int = Calendar.getInstance().get(Calendar.YEAR)): VinInfo {
        val vin = clean(raw)
        if (vin.length != 17) return VinInfo(vin, false, "A VIN has 17 characters (this has ${vin.length})")
        if (vin.any { it in "IOQ" }) return VinInfo(vin, false, "A VIN never contains I, O or Q – check for 1 and 0")
        val wmi = vin.substring(0, 3)
        val (make, country) = WMI[wmi] ?: WMI2[wmi.substring(0, 2)] ?: (null to null)
        return VinInfo(
            vin = vin, valid = true,
            manufacturer = make,
            country = country ?: countryOf(vin[0], vin[1]),
            region = regionOf(vin[0]),
            modelYear = modelYear(vin[9], currentYear),
            checkDigitOk = checkDigit(vin) == vin[8],
            platform = if (wmi in VW_GROUP) VW_PLATFORMS[vin.substring(6, 8)] else null,
        )
    }

    /** ISO 3779 / FMVSS 115 check digit (position 9). */
    fun checkDigit(vin: String): Char {
        val weights = intArrayOf(8, 7, 6, 5, 4, 3, 2, 10, 0, 9, 8, 7, 6, 5, 4, 3, 2)
        val sum = vin.mapIndexed { i, ch -> translit(ch) * weights[i] }.sum()
        return (sum % 11).let { if (it == 10) 'X' else '0' + it }
    }

    private fun translit(c: Char): Int = when (c) {
        in '0'..'9' -> c - '0'
        'A', 'J' -> 1; 'B', 'K', 'S' -> 2; 'C', 'L', 'T' -> 3; 'D', 'M', 'U' -> 4
        'E', 'N', 'V' -> 5; 'F', 'W' -> 6; 'G', 'P', 'X' -> 7; 'H', 'Y' -> 8; 'R', 'Z' -> 9
        else -> 0
    }

    /** The code repeats every 30 years: pick the latest year that isn't in the future. */
    fun modelYear(c: Char, currentYear: Int): Int? {
        val codes = "ABCDEFGHJKLMNPRSTVWXY123456789"
        val i = codes.indexOf(c)
        if (i < 0) return null
        var y = 1980 + i
        while (y + 30 <= currentYear + 1) y += 30
        return y
    }

    fun regionOf(c: Char): String = when (c) {
        in 'A'..'H' -> "Africa"
        in 'J'..'R' -> "Asia"
        in 'S'..'Z' -> "Europe"
        in '1'..'5' -> "North America"
        '6', '7' -> "Oceania"
        else -> "South America"
    }

    private fun countryOf(a: Char, b: Char): String? = when (a) {
        'J' -> "Japan"; 'K' -> if (b in 'L'..'R') "South Korea" else null; 'L' -> "China"
        'S' -> if (b in 'A'..'M') "United Kingdom" else if (b in 'N'..'T') "Germany" else "Poland"
        'T' -> when (b) { in 'A'..'H' -> "Switzerland"; in 'J'..'P' -> "Czechia"; in 'R'..'V' -> "Hungary"; else -> "Portugal" }
        'U' -> if (b in 'U'..'Z') "Romania" else null
        'V' -> if (b in 'A'..'E') "Austria" else if (b in 'F'..'R') "France" else if (b in 'S'..'W') "Spain" else null
        'W' -> "Germany"; 'X' -> "Russia"; 'Y' -> if (b in 'S'..'W') "Sweden" else "Finland"; 'Z' -> "Italy"
        '1', '4', '5' -> "United States"; '2' -> "Canada"; '3' -> "Mexico"
        else -> null
    }

    private val VW_GROUP = setOf("WVW", "WV1", "WV2", "WAU", "TRU", "TMB", "VSS", "WUA", "3VW")

    /** Common VW-group platform codes at positions 7–8. */
    private val VW_PLATFORMS = mapOf(
        "1J" to "Golf IV / Bora", "1K" to "Golf V/VI or Jetta (1K)", "5K" to "Golf VI (5K)", "AU" to "Golf VII (AU/5G)",
        "5G" to "Golf VII (5G)", "CD" to "Golf VIII (CD)", "3C" to "Passat B6/B7 (3C)", "3G" to "Passat B8 (3G)",
        "6R" to "Polo V (6R)", "6C" to "Polo V facelift (6C)", "AW" to "Polo VI (AW)", "1T" to "Touran (1T)",
        "5T" to "Touran II (5T)", "5N" to "Tiguan (5N)", "AD" to "Tiguan II (AD)", "7N" to "Sharan (7N)",
        "2K" to "Caddy (2K)", "7H" to "Transporter T5 (7H)", "7E" to "Transporter T5 (7E)", "SG" to "Transporter T6 (SG)",
        "7P" to "Touareg II (7P)", "13" to "Scirocco (13)", "AX" to "T-Roc (A1)", "A1" to "T-Roc (A1)",
        "8L" to "Audi A3 (8L)", "8P" to "Audi A3 (8P)", "8V" to "Audi A3 (8V)", "8E" to "Audi A4 B6/B7 (8E)",
        "8K" to "Audi A4 B8 (8K)", "8W" to "Audi A4 B9 (8W)", "4F" to "Audi A6 C6 (4F)", "4G" to "Audi A6 C7 (4G)",
        "8U" to "Audi Q3 (8U)", "8R" to "Audi Q5 (8R)", "FY" to "Audi Q5 II (FY)", "8J" to "Audi TT (8J)",
        "1U" to "Škoda Octavia I (1U)", "1Z" to "Škoda Octavia II (1Z)", "5E" to "Škoda Octavia III (5E)", "NE" to "Škoda Octavia III (5E)", "NX" to "Škoda Octavia IV (NX)",
        "3T" to "Škoda Superb II (3T)", "3V" to "Škoda Superb III (3V)", "5J" to "Škoda Fabia II / Roomster (5J)",
        "NJ" to "Škoda Fabia III (NJ)", "5L" to "Škoda Yeti (5L)", "NS" to "Škoda Kodiaq (NS)", "NU" to "Škoda Karoq (NU)",
        "1P" to "SEAT Leon II (1P)", "5F" to "SEAT Leon III (5F)", "6J" to "SEAT Ibiza IV (6J)", "KJ" to "SEAT Ibiza V (KJ)",
    )

    /** World manufacturer identifiers (first three characters). */
    private val WMI: Map<String, Pair<String, String>> = mapOf(
        "WVW" to ("Volkswagen" to "Germany"), "WV1" to ("Volkswagen Commercial" to "Germany"),
        "WV2" to ("Volkswagen Commercial" to "Germany"), "3VW" to ("Volkswagen" to "Mexico"),
        "WAU" to ("Audi" to "Germany"), "WUA" to ("Audi Sport" to "Germany"), "TRU" to ("Audi" to "Hungary"),
        "WBA" to ("BMW" to "Germany"), "WBS" to ("BMW M" to "Germany"), "WBY" to ("BMW i" to "Germany"),
        "WMW" to ("MINI" to "United Kingdom"), "WDB" to ("Mercedes-Benz" to "Germany"), "WDD" to ("Mercedes-Benz" to "Germany"),
        "WDC" to ("Mercedes-Benz (SUV)" to "Germany"), "W1K" to ("Mercedes-Benz" to "Germany"), "W1N" to ("Mercedes-Benz (SUV)" to "Germany"),
        "W1V" to ("Mercedes-Benz Vans" to "Germany"), "WDF" to ("Mercedes-Benz Vans" to "Germany"), "WME" to ("smart" to "Germany"),
        "WP0" to ("Porsche" to "Germany"), "WP1" to ("Porsche (SUV)" to "Germany"),
        "WF0" to ("Ford" to "Germany"), "W0L" to ("Opel / Vauxhall" to "Germany"), "W0V" to ("Opel / Vauxhall" to "Germany"),
        "VF1" to ("Renault" to "France"), "VF3" to ("Peugeot" to "France"), "VF7" to ("Citroën" to "France"),
        "VR3" to ("Peugeot" to "France"), "VR7" to ("Citroën" to "France"), "VR1" to ("DS" to "France"),
        "VNK" to ("Toyota" to "France"), "VSS" to ("SEAT / Cupra" to "Spain"), "VSK" to ("Nissan" to "Spain"),
        "TMB" to ("Škoda" to "Czechia"), "TMA" to ("Hyundai" to "Czechia"), "TSM" to ("Suzuki" to "Hungary"),
        "UU1" to ("Dacia" to "Romania"), "U5Y" to ("Kia" to "Slovakia"), "U6Y" to ("Kia" to "Slovakia"),
        "ZFA" to ("Fiat" to "Italy"), "ZAR" to ("Alfa Romeo" to "Italy"), "ZFF" to ("Ferrari" to "Italy"),
        "ZHW" to ("Lamborghini" to "Italy"), "ZLA" to ("Lancia" to "Italy"), "ZCF" to ("Iveco" to "Italy"),
        "YV1" to ("Volvo" to "Sweden"), "YV4" to ("Volvo (SUV)" to "Sweden"), "YS3" to ("Saab" to "Sweden"),
        "SAL" to ("Land Rover" to "United Kingdom"), "SAJ" to ("Jaguar" to "United Kingdom"), "SCC" to ("Lotus" to "United Kingdom"),
        "SJN" to ("Nissan" to "United Kingdom"), "SB1" to ("Toyota" to "United Kingdom"), "SHH" to ("Honda" to "United Kingdom"),
        "NMT" to ("Toyota" to "Turkey"), "NM0" to ("Ford" to "Turkey"),
        "JTD" to ("Toyota" to "Japan"), "JTE" to ("Toyota" to "Japan"), "JTN" to ("Toyota" to "Japan"),
        "JTM" to ("Toyota" to "Japan"), "JTH" to ("Lexus" to "Japan"), "JHM" to ("Honda" to "Japan"),
        "JN1" to ("Nissan" to "Japan"), "JMZ" to ("Mazda" to "Japan"), "JM1" to ("Mazda" to "Japan"),
        "JF1" to ("Subaru" to "Japan"), "JS2" to ("Suzuki" to "Japan"), "JSA" to ("Suzuki" to "Japan"),
        "JMB" to ("Mitsubishi" to "Japan"), "JMY" to ("Mitsubishi" to "Japan"),
        "KMH" to ("Hyundai" to "South Korea"), "KNA" to ("Kia" to "South Korea"), "KNM" to ("Renault Samsung" to "South Korea"),
        "MAL" to ("Hyundai" to "India"), "MA3" to ("Suzuki" to "India"),
        "5YJ" to ("Tesla" to "United States"), "7SA" to ("Tesla" to "United States"), "LRW" to ("Tesla" to "China"),
        "XP7" to ("Tesla" to "Germany"), "1FA" to ("Ford" to "United States"), "1FT" to ("Ford (truck)" to "United States"),
        "1G1" to ("Chevrolet" to "United States"), "1GC" to ("Chevrolet (truck)" to "United States"),
        "1HG" to ("Honda" to "United States"), "1C4" to ("Chrysler / Jeep" to "United States"), "2T1" to ("Toyota" to "Canada"),
        "4T1" to ("Toyota" to "United States"), "LVS" to ("Ford" to "China"), "LSV" to ("Volkswagen" to "China"),
    )

    /** Fallback by the first two characters. */
    private val WMI2: Map<String, Pair<String, String>> = mapOf(
        "JT" to ("Toyota" to "Japan"), "VF" to ("PSA / Renault" to "France"), "WD" to ("Mercedes-Benz" to "Germany"),
        "W1" to ("Mercedes-Benz" to "Germany"), "KN" to ("Kia" to "South Korea"), "KM" to ("Hyundai" to "South Korea"),
    )
}
