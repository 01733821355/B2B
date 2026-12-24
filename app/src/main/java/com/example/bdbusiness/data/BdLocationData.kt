package com.example.bdbusiness.data

import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Complete Bangladesh administrative hierarchy (8 Divisions -> 64 Districts -> representative Upazilas/Areas)
 * and geodesic distance calculation helpers.
 */
object BdLocationData {
  val divisionsToDistricts: Map<String, List<String>> = linkedMapOf(
    "Dhaka" to listOf(
      "Dhaka", "Faridpur", "Gazipur", "Gopalganj", "Kishoreganj", "Madaripur",
      "Manikganj", "Munshiganj", "Narayanganj", "Narsingdi", "Rajbari", "Shariatpur", "Tangail"
    ),
    "Chattogram" to listOf(
      "Bandarban", "Brahmanbaria", "Chandpur", "Chattogram", "Cox's Bazar",
      "Cumilla", "Feni", "Khagrachhari", "Lakshmipur", "Noakhali", "Rangamati"
    ),
    "Rajshahi" to listOf(
      "Bogura", "Chapainawabganj", "Joypurhat", "Naogaon",
      "Natore", "Pabna", "Rajshahi", "Sirajganj"
    ),
    "Khulna" to listOf(
      "Bagerhat", "Chuadanga", "Jashore", "Jhenaidah", "Khulna",
      "Kushtia", "Magura", "Meherpur", "Narail", "Satkhira"
    ),
    "Barishal" to listOf(
      "Barguna", "Barishal", "Bhola", "Jhalokati", "Patuakhali", "Pirojpur"
    ),
    "Sylhet" to listOf(
      "Habiganj", "Moulvibazar", "Sunamganj", "Sylhet"
    ),
    "Rangpur" to listOf(
      "Dinajpur", "Gaibandha", "Kurigram", "Lalmonirhat",
      "Nilphamari", "Panchagarh", "Rangpur", "Thakurgaon"
    ),
    "Mymensingh" to listOf(
      "Jamalpur", "Mymensingh", "Netrokona", "Sherpur"
    )
  )

  val divisions: List<String> = divisionsToDistricts.keys.toList()

  val allDistricts: List<String> = divisionsToDistricts.values.flatten().sorted()

  val majorUpazilasByDistrict: Map<String, List<String>> = mapOf(
    "Dhaka" to listOf("Gulshan", "Banani", "Dhanmondi", "Mirpur", "Uttara", "Motijheel", "Tejgaon", "Mohammadpur", "Badda", "Savar", "Keraniganj", "Dhamrai"),
    "Gazipur" to listOf("Gazipur Sadar", "Tongi", "Kaliakair", "Sreepur", "Kapasia"),
    "Narayanganj" to listOf("Narayanganj Sadar", "Fatullah", "Rupganj", "Siddhirganj", "Sonargaon"),
    "Chattogram" to listOf("Agrabad", "GEC Circle", "Nasirabad", "Panchlaish", "Halishahar", "Kotwali", "Patenga", "Pahartali", "Sitakunda", "Patiya"),
    "Cox's Bazar" to listOf("Cox's Bazar Sadar", "Teknaf", "Ukhiya", "Chakaria", "Ramu"),
    "Cumilla" to listOf("Cumilla Sadar", "Laksam", "Daudkandi", "Chandina", "Muradnagar"),
    "Sylhet" to listOf("Sylhet Sadar", "Zindabazar", "Amberkhana", "Beanibazar", "Golapganj", "Moulvibazar Road"),
    "Rajshahi" to listOf("Boalia", "Rajpara", "Motihar", "Shah Makhdum", "Paba", "Godagari"),
    "Bogura" to listOf("Bogura Sadar", "Sherpur", "Shajahanpur", "Adamdighi"),
    "Khulna" to listOf("Khulna Sadar", "Sonadanga", "Khalishpur", "Daulatpur", "Dumuria"),
    "Jashore" to listOf("Jashore Sadar", "Benapole", "Jhikargachha", "Abhaynagar"),
    "Barishal" to listOf("Barishal Sadar", "Bakerganj", "Babuganj", "Wazirpur"),
    "Rangpur" to listOf("Rangpur Sadar", "Mithapukur", "Pirganj", "Badarganj"),
    "Mymensingh" to listOf("Mymensingh Sadar", "Valuka", "Trishal", "Muktagachha")
  )

  // Center coordinates for fallback map centering when GPS is unavailable
  val divisionCenters: Map<String, Pair<Double, Double>> = mapOf(
    "Dhaka" to (23.8103 to 90.4125),
    "Chattogram" to (22.3569 to 91.7832),
    "Rajshahi" to (24.3745 to 88.6042),
    "Khulna" to (22.8456 to 89.5403),
    "Barishal" to (22.7010 to 90.3535),
    "Sylhet" to (24.8949 to 91.8687),
    "Rangpur" to (25.7439 to 89.2752),
    "Mymensingh" to (24.7471 to 90.4203)
  )

  fun districtsForDivision(division: String): List<String> =
    if (division.isBlank() || division == "ALL") allDistricts else divisionsToDistricts[division].orEmpty()

  fun upazilasForDistrict(district: String): List<String> =
    majorUpazilasByDistrict[district].orEmpty()

  /**
   * Computes Haversine distance in kilometers between two WGS84 coordinates.
   */
  fun distanceKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
    val earthRadiusKm = 6371.0
    val dLat = Math.toRadians(lat2 - lat1)
    val dLon = Math.toRadians(lon2 - lon1)
    val a = sin(dLat / 2).pow(2) +
      cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
    val c = 2 * asin(sqrt(a.coerceIn(0.0, 1.0)))
    return earthRadiusKm * c
  }

  fun formatDistance(km: Double): String = when {
    km < 1.0 -> "${(km * 1000).toInt()} m"
    km < 10.0 -> String.format("%.1f km", km)
    else -> "${km.toInt()} km"
  }
}
