package com.example.bdbusiness.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Exports Businesses and Offers to CSV or Excel-compatible SpreadsheetML (.xls) using FileProvider.
 * Requires zero storage permissions.
 */
object BdExportHelper {

  private fun reportsDir(context: Context): File {
    val dir = File(context.cacheDir, "reports")
    if (!dir.exists()) dir.mkdirs()
    return dir
  }

  private fun csvCell(raw: String): String {
    val escaped = raw.replace("\"", "\"\"")
    return "\"$escaped\""
  }

  private fun xmlEscape(raw: String): String = raw
    .replace("&", "&amp;")
    .replace("<", "&lt;")
    .replace(">", "&gt;")
    .replace("\"", "&quot;")

  fun exportBusinessesCsv(context: Context, businesses: List<BdBusiness>): Result<Intent> = runCatching {
    val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    val file = File(reportsDir(context), "bd_businesses_$ts.csv")
    val sb = StringBuilder()
    sb.appendLine("Company Name,Category,Industry,Division,District,Upazila,Area,Address,Phone,Email,Website,Verification,Last Verified,Lat,Lng,Source")
    businesses.forEach { b ->
      sb.appendLine(
        listOf(
          b.companyName, b.businessCategory, b.industry, b.division, b.district, b.upazila,
          b.area, b.fullAddress, b.phoneNumber, b.emailAddress, b.website,
          b.verificationStatus, b.lastVerifiedDate, b.latitude.toString(), b.longitude.toString(), b.sourceLink
        ).joinToString(",") { csvCell(it) }
      )
    }
    file.writeText(sb.toString(), Charsets.UTF_8)
    buildShareIntent(context, file, "text/csv", "Share Businesses CSV")
  }

  fun exportBusinessesExcel(context: Context, businesses: List<BdBusiness>): Result<Intent> = runCatching {
    val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    val file = File(reportsDir(context), "bd_businesses_$ts.xls")
    val headers = listOf("Company Name", "Category", "Industry", "Division", "District", "Upazila", "Phone", "Email", "Website", "Verification", "Last Verified")
    val rows = businesses.map { b ->
      listOf(b.companyName, b.businessCategory, b.industry, b.division, b.district, b.upazila, b.phoneNumber, b.emailAddress, b.website, b.verificationStatus, b.lastVerifiedDate)
    }
    file.writeText(buildSpreadsheetMl("BD Businesses", headers, rows), Charsets.UTF_8)
    buildShareIntent(context, file, "application/vnd.ms-excel", "Share Businesses Excel")
  }

  fun exportOffersCsv(context: Context, offers: List<BdOffer>): Result<Intent> = runCatching {
    val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    val file = File(reportsDir(context), "bd_offers_$ts.csv")
    val sb = StringBuilder()
    sb.appendLine("Title,Merchant,Bank,Card Type,Offer Type,Category,Discount,Cashback %,Promo Code,District,Valid Until,Status,Verification,Source")
    offers.forEach { o ->
      sb.appendLine(
        listOf(
          o.title, o.merchantName, o.bankName, o.cardType, o.offerType, o.category,
          o.discountText, o.cashbackPercent.toString(), o.promoCode, o.district,
          o.validUntil, o.offerStatus, o.verificationStatus, o.sourceLink
        ).joinToString(",") { csvCell(it) }
      )
    }
    file.writeText(sb.toString(), Charsets.UTF_8)
    buildShareIntent(context, file, "text/csv", "Share Offers CSV")
  }

  fun exportOffersExcel(context: Context, offers: List<BdOffer>): Result<Intent> = runCatching {
    val ts = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
    val file = File(reportsDir(context), "bd_offers_$ts.xls")
    val headers = listOf("Title", "Merchant", "Bank", "Offer Type", "Category", "Discount", "Promo Code", "District", "Valid Until", "Status", "Verification")
    val rows = offers.map { o ->
      listOf(o.title, o.merchantName, o.bankName, o.offerType, o.category, o.discountText, o.promoCode, o.district, o.validUntil, o.offerStatus, o.verificationStatus)
    }
    file.writeText(buildSpreadsheetMl("BD Offers", headers, rows), Charsets.UTF_8)
    buildShareIntent(context, file, "application/vnd.ms-excel", "Share Offers Excel")
  }

  private fun buildSpreadsheetMl(sheetName: String, headers: List<String>, rows: List<List<String>>): String {
    val sb = StringBuilder()
    sb.appendLine("""<?xml version="1.0"?>""")
    sb.appendLine("""<?mso-application progid="Excel.Sheet"?>""")
    sb.appendLine("""<Workbook xmlns="urn:schemas-microsoft-com:office:spreadsheet" xmlns:ss="urn:schemas-microsoft-com:office:spreadsheet">""")
    sb.appendLine("""<Worksheet ss:Name="${xmlEscape(sheetName)}"><Table>""")
    sb.append("<Row>")
    headers.forEach { sb.append("""<Cell><Data ss:Type="String">${xmlEscape(it)}</Data></Cell>""") }
    sb.appendLine("</Row>")
    rows.forEach { r ->
      sb.append("<Row>")
      r.forEach { sb.append("""<Cell><Data ss:Type="String">${xmlEscape(it)}</Data></Cell>""") }
      sb.appendLine("</Row>")
    }
    sb.appendLine("</Table></Worksheet></Workbook>")
    return sb.toString()
  }

  private fun buildShareIntent(context: Context, file: File, mimeType: String, chooserTitle: String): Intent {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val share = Intent(Intent.ACTION_SEND).apply {
      type = mimeType
      putExtra(Intent.EXTRA_STREAM, uri)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    return Intent.createChooser(share, chooserTitle)
  }
}
