package com.example.phonebook

import android.content.Context
import android.net.Uri
import com.example.data.model.ImportantDocumentEntity
import com.example.data.repository.EblRepository
import com.example.util.AttachmentHelper
import com.example.util.ExcelWorkbookParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Isolated repository for the universal Phone Book feature.
 * - Strictly ZERO demo/sample data (returns empty until a Mentor uploads a real sheet).
 * - Mentor uploads Excel (.xlsx / .xls / .csv) -> uploaded to Google Drive + synced via Google Sheets
 *   so every RM, Admin, and Mentor sees the exact same directory.
 * - Local atomic JSON cache lives inside filesDir (no Room schema migration needed).
 */
class PhoneBookRepository(private val context: Context) {

  companion object {
    const val DOC_ID_MASTER = "DOC_PHONE_BOOK_MASTER"
    const val CATEGORY_PHONE_BOOK = "Phone Book"
    private const val MAX_FILE_BYTES = 25 * 1024 * 1024 // 25 MB safety limit
    private const val CACHE_FILE_NAME = "phone_book_sheet.json"
  }

  private val cacheFile: File by lazy { File(context.filesDir, CACHE_FILE_NAME) }
  private val lock = Any()

  private val _phoneBook = MutableStateFlow(PhoneBookData())
  val phoneBook: StateFlow<PhoneBookData> = _phoneBook.asStateFlow()

  init {
    loadFromCache()
  }

  private fun loadFromCache() {
    synchronized(lock) {
      if (!cacheFile.exists()) return
      try {
        val parsed = fromJson(cacheFile.readText(Charsets.UTF_8))
        if (parsed != null && parsed.uploadedAt > 0L && parsed.sheets.isNotEmpty()) {
          _phoneBook.value = parsed
        }
      } catch (_: Exception) {
        // Keep empty state cleanly if cache is corrupted
      }
    }
  }

  private fun saveToCache(data: PhoneBookData) {
    synchronized(lock) {
      if (data.isEmpty) {
        if (cacheFile.exists()) cacheFile.delete()
        return
      }
      val tmp = File(cacheFile.parentFile, "$CACHE_FILE_NAME.tmp")
      tmp.writeText(toJson(data), Charsets.UTF_8)
      tmp.renameTo(cacheFile)
    }
  }

  /**
   * Parses an uploaded Excel (.xlsx/.xls) or CSV/TSV file strictly with ZERO sample/demo fallback.
   */
  private fun parseStrict(
    bytes: ByteArray,
    fileName: String,
    uploadedBy: String,
    uploadedByCode: String
  ): PhoneBookData? {
    if (bytes.isEmpty()) return null
    val parsed = ExcelWorkbookParser.parseWorkbookFromBytes(
      bytes = bytes,
      fileName = fileName,
      uploadedBy = uploadedBy
    )
    // ExcelWorkbookParser returns uploadedAt == 0L when it falls back to getDefaultSampleWorkbook().
    // Reject that immediately so demo data NEVER leaks into the Phone Book.
    if (parsed.uploadedAt == 0L || parsed.sheets.isEmpty()) return null

    val cleanSheets = parsed.sheets.mapNotNull { sheet ->
      val maxCols = maxOf(sheet.headers.size, sheet.rows.maxOfOrNull { it.size } ?: 0)
      if (maxCols == 0) return@mapNotNull null

      val normalizedHeaders = (0 until maxCols).map { colIdx ->
        val raw = sheet.headers.getOrNull(colIdx)?.trim().orEmpty()
        if (raw.isBlank()) "Column ${colIdx + 1}" else raw
      }

      val normalizedRows = sheet.rows
        .map { row ->
          (0 until maxCols).map { colIdx -> row.getOrNull(colIdx)?.trim().orEmpty() }
        }
        .filter { row -> row.any { it.isNotBlank() } }

      // Drop trailing all-blank columns across both headers (auto-generated) and rows
      var lastUsedCol = -1
      for (c in 0 until maxCols) {
        val hasRowVal = normalizedRows.any { it.getOrNull(c)?.isNotBlank() == true }
        val hasRealHeader = sheet.headers.getOrNull(c)?.trim().orEmpty().isNotBlank()
        if (hasRowVal || hasRealHeader) lastUsedCol = c
      }
      if (lastUsedCol < 0 || normalizedRows.isEmpty()) return@mapNotNull null

      PhoneBookSheetData(
        sheetName = sheet.sheetName.ifBlank { "Sheet 1" },
        headers = normalizedHeaders.take(lastUsedCol + 1),
        rows = normalizedRows.map { it.take(lastUsedCol + 1) }
      )
    }

    if (cleanSheets.isEmpty()) return null

    return PhoneBookData(
      fileName = fileName,
      uploadedBy = uploadedBy,
      uploadedByCode = uploadedByCode,
      uploadedAt = System.currentTimeMillis(),
      driveUrl = "",
      sheets = cleanSheets
    )
  }

  /**
   * Mentor-only upload: parses strictly, saves Excel file to Google Drive,
   * publishes DOC_PHONE_BOOK_MASTER to Google Sheets for all users, and updates local cache.
   */
  suspend fun uploadAndPublishToDrive(
    uri: Uri,
    fileName: String,
    mentorName: String,
    mentorCode: String,
    eblRepository: EblRepository
  ): Result<String> = withContext(Dispatchers.IO) {
    try {
      val bytes = context.contentResolver.openInputStream(uri)?.use { stream ->
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8192)
        var total = 0
        var n = stream.read(buf)
        while (n != -1) {
          total += n
          if (total > MAX_FILE_BYTES) {
            return@withContext Result.failure(IllegalArgumentException("File exceeds 25 MB limit."))
          }
          out.write(buf, 0, n)
          n = stream.read(buf)
        }
        out.toByteArray()
      } ?: return@withContext Result.failure(IllegalStateException("Could not read selected file."))

      val parsed = parseStrict(bytes, fileName, mentorName, mentorCode)
        ?: return@withContext Result.failure(
          IllegalArgumentException("No readable rows found. Please upload a valid .xlsx, .xls, or .csv sheet with header row and data.")
        )

      val ext = fileName.substringAfterLast('.', "xlsx").lowercase().ifBlank { "xlsx" }
      val mimeType = when (ext) {
        "csv" -> "text/csv"
        "tsv" -> "text/tab-separated-values"
        "xls" -> "application/vnd.ms-excel"
        else -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
      }

      val localExcel = File(context.filesDir, "phone_book_master.$ext")
      localExcel.writeBytes(bytes)

      // Upload actual Excel file to Google Drive
      val driveFileName = "phone_book_${System.currentTimeMillis()}.$ext"
      val driveResult = eblRepository.uploadFileToGoogleDrive(localExcel, driveFileName, mimeType)
      val driveUrl = driveResult.getOrNull().orEmpty()

      val finalData = parsed.copy(driveUrl = driveUrl)
      _phoneBook.value = finalData
      saveToCache(finalData)

      // Publish universal metadata doc to Room + Google Sheets
      val now = finalData.uploadedAt
      val doc = ImportantDocumentEntity(
        docId = DOC_ID_MASTER,
        title = "Phone Book Directory",
        category = CATEGORY_PHONE_BOOK,
        description = "Universal Phone Book uploaded by Mentor (${finalData.totalRows} contacts)",
        fileName = fileName,
        fileType = mimeType,
        fileSizeBytes = bytes.size.toLong(),
        fileUri = driveUrl,
        storagePath = localExcel.absolutePath,
        uploadedBy = mentorCode,
        uploaderName = mentorName,
        uploaderRole = "MENTOR",
        createdAt = now,
        updatedAt = now,
        isDeleted = false,
        isSynced = driveUrl.isNotBlank()
      )
      eblRepository.savePhoneBookMasterDocument(doc)

      if (driveUrl.isNotBlank()) {
        Result.success(
          "Uploaded ${finalData.totalRows} contact(s) across ${finalData.sheets.size} sheet(s) & saved to Google Drive for all users."
        )
      } else {
        val reason = driveResult.exceptionOrNull()?.message ?: "Drive upload unavailable"
        Result.success(
          "Loaded ${finalData.totalRows} contact(s) on this device, but Google Drive sync failed: $reason"
        )
      }
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  /**
   * Pulls the latest universal Phone Book sheet published to Google Drive by a Mentor.
   * Safe to call for RM, Admin, and Mentor accounts.
   */
  suspend fun syncFromDrive(eblRepository: EblRepository): Result<String> = withContext(Dispatchers.IO) {
    try {
      eblRepository.pullDataFromGoogleSheets()
      val masterDoc = eblRepository.getPhoneBookMasterDocument()
      if (masterDoc == null) {
        return@withContext Result.success(
          if (_phoneBook.value.isEmpty) "No Phone Book sheet uploaded to Google Drive yet."
          else "Showing local sheet (${_phoneBook.value.totalRows} contacts)."
        )
      }

      val current = _phoneBook.value
      val needsDownload = current.isEmpty ||
        masterDoc.updatedAt > current.uploadedAt ||
        (masterDoc.fileUri.startsWith("http") && current.driveUrl != masterDoc.fileUri)

      if (!needsDownload) {
        return@withContext Result.success("Phone Book is up to date (${current.totalRows} contacts).")
      }

      var bytes: ByteArray? = null
      val ext = masterDoc.fileName.substringAfterLast('.', "xlsx").lowercase().ifBlank { "xlsx" }

      // Try local storagePath first if on the uploader's device
      if (masterDoc.storagePath.isNotBlank()) {
        val f = File(masterDoc.storagePath)
        if (f.exists() && f.length() > 0L) {
          bytes = f.readBytes()
        }
      }

      // Download universally from Google Drive URL
      if ((bytes == null || bytes.isEmpty()) && masterDoc.fileUri.startsWith("http")) {
        val tempFile = File(context.filesDir, "temp_phone_book_download.$ext")
        val ok = AttachmentHelper.downloadRemoteFileSync(masterDoc.fileUri, tempFile)
        if (ok && tempFile.exists() && tempFile.length() > 0L) {
          bytes = tempFile.readBytes()
          val savedLocal = File(context.filesDir, "phone_book_master.$ext")
          tempFile.copyTo(savedLocal, overwrite = true)
          tempFile.delete()
        }
      }

      if (bytes == null || bytes.isEmpty()) {
        return@withContext Result.failure(
          IllegalStateException("Found Phone Book record, but could not download the file from Google Drive.")
        )
      }

      val parsed = parseStrict(
        bytes = bytes,
        fileName = masterDoc.fileName.ifBlank { "phone_book.$ext" },
        uploadedBy = masterDoc.uploaderName.ifBlank { "Mentor" },
        uploadedByCode = masterDoc.uploadedBy
      ) ?: return@withContext Result.failure(
        IllegalStateException("Downloaded file did not contain valid rows.")
      )

      val updated = parsed.copy(
        uploadedAt = masterDoc.updatedAt,
        driveUrl = masterDoc.fileUri
      )
      _phoneBook.value = updated
      saveToCache(updated)

      Result.success("Synced ${updated.totalRows} contact(s) from Google Drive.")
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  /**
   * Mentor-only clear: removes local Phone Book cache and soft-deletes the Drive master entry.
   */
  suspend fun clearPhoneBook(
    mentorCode: String,
    mentorName: String,
    eblRepository: EblRepository
  ): Result<String> = withContext(Dispatchers.IO) {
    try {
      _phoneBook.value = PhoneBookData()
      saveToCache(PhoneBookData())
      eblRepository.markPhoneBookMasterDeleted(mentorCode, mentorName)
      Result.success("Phone Book sheet cleared.")
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  private fun toJson(data: PhoneBookData): String {
    val root = JSONObject()
    root.put("fileName", data.fileName)
    root.put("uploadedBy", data.uploadedBy)
    root.put("uploadedByCode", data.uploadedByCode)
    root.put("uploadedAt", data.uploadedAt)
    root.put("driveUrl", data.driveUrl)
    val sheetsArr = JSONArray()
    data.sheets.forEach { sheet ->
      val sObj = JSONObject()
      sObj.put("sheetName", sheet.sheetName)
      sObj.put("headers", JSONArray().apply { sheet.headers.forEach { put(it) } })
      sObj.put("rows", JSONArray().apply {
        sheet.rows.forEach { r ->
          put(JSONArray().apply { r.forEach { put(it) } })
        }
      })
      sheetsArr.put(sObj)
    }
    root.put("sheets", sheetsArr)
    return root.toString()
  }

  private fun fromJson(raw: String): PhoneBookData? {
    if (raw.isBlank()) return null
    return try {
      val root = JSONObject(raw)
      val sheetsArr = root.optJSONArray("sheets") ?: return null
      val sheets = mutableListOf<PhoneBookSheetData>()
      for (i in 0 until sheetsArr.length()) {
        val sObj = sheetsArr.optJSONObject(i) ?: continue
        val hArr = sObj.optJSONArray("headers") ?: continue
        val headers = (0 until hArr.length()).map { hArr.optString(it) }
        val rArr = sObj.optJSONArray("rows") ?: JSONArray()
        val rows = mutableListOf<List<String>>()
        for (k in 0 until rArr.length()) {
          val rowArr = rArr.optJSONArray(k) ?: continue
          rows.add((0 until rowArr.length()).map { rowArr.optString(it) })
        }
        sheets.add(PhoneBookSheetData(sObj.optString("sheetName", "Sheet ${i + 1}"), headers, rows))
      }
      PhoneBookData(
        fileName = root.optString("fileName"),
        uploadedBy = root.optString("uploadedBy"),
        uploadedByCode = root.optString("uploadedByCode"),
        uploadedAt = root.optLong("uploadedAt", 0L),
        driveUrl = root.optString("driveUrl"),
        sheets = sheets
      )
    } catch (_: Exception) {
      null
    }
  }
}
