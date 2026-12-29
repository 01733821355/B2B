package com.example.data.repository

import android.content.Context
import com.example.data.database.AppDatabase
import com.example.data.model.AppSettingEntity
import com.example.data.model.AuditLogEntity
import com.example.data.model.CustomerFileEntity
import com.example.data.model.FileAttachmentEntity
import com.example.data.model.RmTargetEntity
import com.example.data.model.SmsNotificationEntity
import com.example.data.model.SyncStatusEntity
import com.example.data.model.UserEntity
import com.example.util.DateUtils
import com.example.util.NotificationHelper
import com.example.util.SecurityUtils
import com.example.util.SmsService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.TimeUnit

class EblRepository(
  private val database: AppDatabase,
  private val authRepository: AuthRepository,
  private val context: Context? = null
) {
  companion object {
    fun normalizeCriteria(name: String): String {
      val clean = name.trim()
      val low = clean.lowercase().replace("[^a-z0-9]".toRegex(), "")
      return when (low) {
        "cc", "creditcard" -> "Credit Card"
        "corp", "corporate", "corporatecard", "corpcard" -> "Corporate Card"
        "b2b" -> "B2B"
        "casa" -> "CASA"
        "sme" -> "SME"
        "deposit" -> "Deposit"
        "company" -> "Company"
        "loan" -> "Loan"
        else -> {
          if (clean.isBlank()) return ""
          clean.split("\\s+".toRegex()).joinToString(" ") { word ->
            word.lowercase().replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
          }
        }
      }
    }
  }

  private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val httpClient = OkHttpClient.Builder()
    .connectionPool(okhttp3.ConnectionPool(10, 5, TimeUnit.MINUTES))
    .retryOnConnectionFailure(true)
    .followRedirects(true)
    .followSslRedirects(true)
    .connectTimeout(30, TimeUnit.SECONDS)
    .readTimeout(30, TimeUnit.SECONDS)
    .writeTimeout(30, TimeUnit.SECONDS)
    .build()

  private fun parseAppsScriptResponse(respStr: String, actionName: String = "Sync"): JSONObject {
    val trimmed = respStr.trim()
    if (trimmed.startsWith("<") || trimmed.contains("<!DOCTYPE", ignoreCase = true) || trimmed.contains("<html", ignoreCase = true)) {
      val userActionAdvice = when {
        trimmed.contains("Script function not found: doPost", ignoreCase = true) ->
          "গুগল স্ক্রিপ্ট এরর: 'doPost' ফাংশনটি পাওয়া যায়নি। অনুগ্রহ করে গুগল শিটে Extensions > Apps Script-এ গিয়ে সম্পূর্ণ কোডটি পেস্ট করে Deploy > Manage deployments > Edit > Version: New version নির্বাচন করে আবার Deploy করুন।"
        trimmed.contains("extractAllSheetFiles is not defined", ignoreCase = true) ->
          "গুগল স্ক্রিপ্ট এরর: শিটের স্ক্রিপ্ট কোডটি অসম্পূর্ণ ছিল। অনুগ্রহ করে Apps Script-এ সম্পূর্ণ কোডটি পেস্ট করে New version নির্বাচন করে আবার Deploy করুন।"
        trimmed.contains("Drive", ignoreCase = true) || trimmed.contains("permission", ignoreCase = true) || trimmed.contains("authorization", ignoreCase = true) ->
          "গুগল ড্রাইভ পারমিশন এরর: Apps Script-এ 'authorizedDrivePermissions' রান করে পারমিশন Allow করুন এবং Web App এক্সেস 'Anyone' দিয়ে Deploy করুন।"
        else -> {
          val cleanText = trimmed.replace(Regex("<style[\\s\\S]*?</style>"), "")
            .replace(Regex("<script[\\s\\S]*?</script>"), "")
            .replace(Regex("<[^>]+>"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
          "Google Apps Script HTML Error: ${cleanText.take(150)}"
        }
      }
      throw Exception(userActionAdvice)
    }

    val json = try {
      JSONObject(trimmed)
    } catch (e: Exception) {
      throw Exception("Invalid JSON response from Google Apps Script: ${trimmed.take(100)}")
    }

    if (json.optString("status").equals("error", ignoreCase = true)) {
      val errMsg = json.optString("message", "Unknown error from Google Apps Script")
      throw Exception("Google Sheets Error: $errMsg")
    }

    return json
  }

  // In-memory persistent tombstone caches to guarantee instant deletion without resurrection
  val deletedDocIdsCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
  val deletedEventIdsCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
  val deletedFileIdsCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
  val deletedSmsIdsCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
  val deletedChatIdsCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
  val localDeletedChatIdsCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
  val deletedRmCodesCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
  val deletedPresetKeysCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()
  val deletedAttachmentIdsCache: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

  private val _companyWorkbookFlow = kotlinx.coroutines.flow.MutableStateFlow<com.example.data.model.CompanyWorkbookData>(
    com.example.util.ExcelWorkbookParser.getDefaultSampleWorkbook()
  )

  init {
    applicationScope.launch {
      try {
        // Purge oversize COMPANY_PROFILE_WORKBOOK_DATA blob from SQLite to avoid CursorWindow crashes
        try {
          database.openHelper.writableDatabase.execSQL("DELETE FROM app_settings WHERE settingKey = 'COMPANY_PROFILE_WORKBOOK_DATA'")
        } catch (_: Exception) {}
        loadCompanyWorkbookFromFile()

        val delDocs = database.appSettingDao().getSetting("deleted_doc_ids")?.settingValue ?: ""
        delDocs.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedDocIdsCache.add(it)
          deletedDocIdsCache.add(it.uppercase())
          deletedDocIdsCache.add(it.lowercase())
        }
        val delEvents = database.appSettingDao().getSetting("deleted_event_ids")?.settingValue ?: ""
        delEvents.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedEventIdsCache.add(it)
          deletedEventIdsCache.add(it.uppercase())
          deletedEventIdsCache.add(it.lowercase())
        }
        val delFiles = database.appSettingDao().getSetting("deleted_file_ids")?.settingValue ?: ""
        delFiles.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }.forEach {
          deletedFileIdsCache.add(it)
        }
        val delSms = database.appSettingDao().getSetting("deleted_sms_ids")?.settingValue ?: ""
        delSms.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedSmsIdsCache.add(it)
        }
        val delChats = database.appSettingDao().getSetting("deleted_chat_ids")?.settingValue ?: ""
        delChats.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedChatIdsCache.add(it)
          deletedChatIdsCache.add(it.uppercase())
        }
        val localDelChats = database.appSettingDao().getSetting("local_deleted_chat_ids")?.settingValue ?: ""
        localDelChats.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          localDeletedChatIdsCache.add(it)
          localDeletedChatIdsCache.add(it.uppercase())
          localDeletedChatIdsCache.add(it.lowercase())
        }
        val delRms = database.appSettingDao().getSetting("deleted_rm_codes")?.settingValue ?: ""
        delRms.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }.forEach {
          deletedRmCodesCache.add(it)
        }
        val delPresets = database.appSettingDao().getSetting("deleted_preset_keys")?.settingValue ?: ""
        delPresets.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedPresetKeysCache.add(it)
          deletedPresetKeysCache.add(it.uppercase())
        }
        val delAtts = database.appSettingDao().getSetting("deleted_attachment_ids")?.settingValue ?: ""
        delAtts.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedAttachmentIdsCache.add(it)
          deletedAttachmentIdsCache.add(it.uppercase())
        }

        // Auto-restore customer files that were mistakenly soft-deleted by previous GoogleSheets_Delete bug
        val allDeleted = database.customerFileDao().getAllDeletedFiles()
        val explicitDelFiles = database.appSettingDao().getSetting("deleted_file_ids")?.settingValue.orEmpty()
        val explicitDelSet = (explicitDelFiles.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() } + deletedFileIdsCache.map { it.lowercase() }).toSet()
        for (delFile in allDeleted) {
          if (delFile.updatedBy == "GoogleSheets_Delete") {
            val fIdLower = delFile.fileId.trim().lowercase()
            val ccLower = delFile.ccNumber.trim().lowercase()
            if (fIdLower !in explicitDelSet && (ccLower.isBlank() || ccLower !in explicitDelSet)) {
              database.customerFileDao().restoreFile(delFile.fileId, "Recovery_AutoRestore", DateUtils.currentDhakaMillis())
            }
          }
        }

        // Clean up any bogus CHECKLIST_PRESET_ entities created from general universal settings
        val knownNonPresetKeywords = listOf(
          "OFFICE", "LAT", "LNG", "RADIUS", "ADDRESS", "BANK", "APP_NAME", "APPLICATION_NAME",
          "COMPANY", "SUPPORT", "PHONE", "EMAIL", "URL", "TERMS", "POLICY", "PASSWORD", "SECRET",
          "TOMBSTONE", "DELETED", "SYNC", "MAINTENANCE", "VERSION", "PORT", "IP", "HOURS", "STATUS",
          "THEME", "SCALE", "FONT", "COLOR", "STYLE", "TEXT_SCALE", "COLOR_THEME", "ACTIVE_THEME", "CUSTOM_NAME"
        )
        val delPresetsSetting = database.appSettingDao().getSetting("deleted_preset_keys")?.settingValue ?: ""
        val delPresetSet = delPresetsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }.toSet()
        deletedPresetKeysCache.addAll(delPresetSet)

        val customPresetSetting = database.appSettingDao().getSetting("CHECKLIST_CUSTOM_PRESETS_LIST")
        if (customPresetSetting != null && customPresetSetting.settingValue.isNotBlank()) {
          try {
            val raw = customPresetSetting.settingValue
            val arr = if (raw.startsWith("[")) org.json.JSONArray(raw) else org.json.JSONArray(raw.split(",").map { it.trim().trim('"', '[', ']') })
            val cleanedList = mutableListOf<String>()
            for (i in 0 until arr.length()) {
              val item = arr.getString(i).trim().trim('"', '[', ']')
              val itemUpper = item.uppercase()
              val cleanKey = "CHECKLIST_CUSTOM_" + item.replace("\\s+".toRegex(), "_").uppercase()
              val legacyKey = "CHECKLIST_PRESET_" + item.replace("\\s+".toRegex(), "_").uppercase()
              val isBogus = knownNonPresetKeywords.any { kw -> itemUpper.contains(kw) }
              val isDeleted = itemUpper in delPresetSet || cleanKey in delPresetSet || legacyKey in delPresetSet

              if (!isBogus && !isDeleted && item.isNotBlank()) {
                cleanedList.add(item)
              } else {
                database.appSettingDao().deleteSetting(cleanKey)
                database.appSettingDao().deleteSetting(legacyKey)
                if (isBogus) {
                  // Only delete raw setting if it's not a legitimate app setting (like APP_ACTIVE_THEME)
                  if (!item.equals("APP_ACTIVE_THEME", true) && !item.equals("UI_TEXT_SCALE", true) && !item.equals("UI_COLOR_THEME", true)) {
                    database.appSettingDao().deleteSetting(item)
                  }
                }
              }
            }
            database.appSettingDao().insertOrUpdateSetting(
              AppSettingEntity("CHECKLIST_CUSTOM_PRESETS_LIST", org.json.JSONArray(cleanedList.distinct()).toString(), "Sanitization", DateUtils.currentDhakaMillis())
            )
          } catch (_: Exception) {}
        }

        // Explicitly purge rogue checklist keys from app_settings
        listOf(
          "CHECKLIST_CUSTOM_UI_COLOR_THEME", "CHECKLIST_PRESET_UI_COLOR_THEME",
          "CHECKLIST_CUSTOM_UI_TEXT_SCALE", "CHECKLIST_PRESET_UI_TEXT_SCALE",
          "CHECKLIST_CUSTOM_APP_ACTIVE_THEME", "CHECKLIST_PRESET_APP_ACTIVE_THEME"
        ).forEach { rogueKey ->
          database.appSettingDao().deleteSetting(rogueKey)
        }
      } catch (_: Exception) {}
    }
  }

  // 1. Customer Files Access Control
  @OptIn(ExperimentalCoroutinesApi::class)
  fun getAuthorizedFilesFlow(): Flow<List<CustomerFileEntity>> {
    return authRepository.currentUser.flatMapLatest { currentUser ->
      if (currentUser == null) {
        database.customerFileDao().getAllActiveFilesFlow()
      } else if (currentUser.role == "RM") {
        database.customerFileDao().getFilesForRmFlow(currentUser.rmCode)
      } else {
        database.customerFileDao().getAllActiveFilesFlow()
      }
    }
  }

  @OptIn(ExperimentalCoroutinesApi::class)
  fun getAllFilesIncludingDeletedFlow(): Flow<List<CustomerFileEntity>> {
    return authRepository.currentUser.flatMapLatest { currentUser ->
      if (currentUser == null) {
        database.customerFileDao().getAllFilesIncludingDeletedFlow()
      } else if (currentUser.role == "MENTOR") {
        database.customerFileDao().getAllFilesIncludingDeletedFlow()
      } else if (currentUser.role == "RM") {
        database.customerFileDao().getFilesForRmFlow(currentUser.rmCode)
      } else {
        database.customerFileDao().getAllActiveFilesFlow()
      }
    }
  }

  // RM Target vs Achievement
  fun getTargetForRmFlow(rmCode: String): Flow<RmTargetEntity?> {
    return database.rmTargetDao().getTargetForRmFlow(rmCode)
  }

  suspend fun getTargetForRm(rmCode: String): RmTargetEntity = withContext(Dispatchers.IO) {
    database.rmTargetDao().getTargetForRm(rmCode) ?: RmTargetEntity(rmCode = rmCode)
  }

  suspend fun setRmTargets(
    rmCode: String,
    creditCardTarget: Int,
    corporateCardTarget: Int,
    b2bTarget: Int
  ): Result<Unit> {
    val q = DateUtils.getCurrentQuarter()
    return setRmQuarterTargets(rmCode, q, 2026, creditCardTarget, corporateCardTarget, b2bTarget)
  }

  suspend fun setRmAllQuarterTargets(
    rmCode: String,
    year: Int = 2026,
    q1Cc: Int, q1Corp: Int, q1B2b: Int,
    q2Cc: Int, q2Corp: Int, q2B2b: Int,
    q3Cc: Int, q3Corp: Int, q3B2b: Int,
    q4Cc: Int, q4Corp: Int, q4B2b: Int,
    allQuarterCustomTargets: Map<String, Map<String, Int>>? = null,
    assignedCriteria: List<String>? = null,
    syncToSheets: Boolean = true
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val now = DateUtils.currentDhakaMillis()
    val cleanRm = rmCode.trim().uppercase()
    val curQ = DateUtils.getCurrentQuarter()
    val (curCc, curCorp, curB2b) = when (curQ) {
      "Q1" -> Triple(q1Cc, q1Corp, q1B2b)
      "Q2" -> Triple(q2Cc, q2Corp, q2B2b)
      "Q3" -> Triple(q3Cc, q3Corp, q3B2b)
      else -> Triple(q4Cc, q4Corp, q4B2b)
    }
    val updated = RmTargetEntity(
      rmCode = cleanRm,
      creditCardTarget = curCc,
      corporateCardTarget = curCorp,
      b2bTarget = curB2b,
      targetYear = year,
      activeQuarter = curQ,
      q1CreditCardTarget = q1Cc,
      q1CorporateCardTarget = q1Corp,
      q1B2bTarget = q1B2b,
      q2CreditCardTarget = q2Cc,
      q2CorporateCardTarget = q2Corp,
      q2B2bTarget = q2B2b,
      q3CreditCardTarget = q3Cc,
      q3CorporateCardTarget = q3Corp,
      q3B2bTarget = q3B2b,
      q4CreditCardTarget = q4Cc,
      q4CorporateCardTarget = q4Corp,
      q4B2bTarget = q4B2b,
      updatedAt = now
    )
    database.rmTargetDao().insertOrUpdateTarget(updated)
    try {
      database.appSettingDao().insertOrUpdateSetting(
        com.example.data.model.AppSettingEntity(
          settingKey = "RM_TARGET_UPDATED_AT_$cleanRm",
          settingValue = now.toString(),
          updatedBy = "SYSTEM",
          updatedAt = now
        )
      )
    } catch (_: Exception) {}

    // Live sync to Google Sheets for all quarters in a single atomic payload if enabled
    if (syncToSheets) {
      try {
        syncTargetUpsertToGoogleSheets(cleanRm, curQ, year, curCc, curCorp, curB2b, allQuarterCustomTargets, assignedCriteria)
      } catch (_: Exception) {}
    }

    Result.success(Unit)
  }

  suspend fun setRmQuarterTargets(
    rmCode: String,
    quarter: String,
    year: Int = 2026,
    creditCardTarget: Int,
    corporateCardTarget: Int,
    b2bTarget: Int
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val now = DateUtils.currentDhakaMillis()
    val existing = database.rmTargetDao().getTargetForRm(rmCode) ?: RmTargetEntity(rmCode = rmCode)
    val cleanQ = quarter.trim().uppercase()
    val updated = when (cleanQ) {
      "Q1" -> existing.copy(
        targetYear = year,
        activeQuarter = "Q1",
        creditCardTarget = creditCardTarget,
        corporateCardTarget = corporateCardTarget,
        b2bTarget = b2bTarget,
        q1CreditCardTarget = creditCardTarget,
        q1CorporateCardTarget = corporateCardTarget,
        q1B2bTarget = b2bTarget,
        updatedAt = now
      )
      "Q2" -> existing.copy(
        targetYear = year,
        activeQuarter = "Q2",
        creditCardTarget = creditCardTarget,
        corporateCardTarget = corporateCardTarget,
        b2bTarget = b2bTarget,
        q2CreditCardTarget = creditCardTarget,
        q2CorporateCardTarget = corporateCardTarget,
        q2B2bTarget = b2bTarget,
        updatedAt = now
      )
      "Q3" -> existing.copy(
        targetYear = year,
        activeQuarter = "Q3",
        creditCardTarget = creditCardTarget,
        corporateCardTarget = corporateCardTarget,
        b2bTarget = b2bTarget,
        q3CreditCardTarget = creditCardTarget,
        q3CorporateCardTarget = corporateCardTarget,
        q3B2bTarget = b2bTarget,
        updatedAt = now
      )
      "Q4" -> existing.copy(
        targetYear = year,
        activeQuarter = "Q4",
        creditCardTarget = creditCardTarget,
        corporateCardTarget = corporateCardTarget,
        b2bTarget = b2bTarget,
        q4CreditCardTarget = creditCardTarget,
        q4CorporateCardTarget = corporateCardTarget,
        q4B2bTarget = b2bTarget,
        updatedAt = now
      )
      "ALL", "ANNUAL", "YEAR" -> {
        val qCc = if (creditCardTarget >= 40) (creditCardTarget / 4) else creditCardTarget
        val qCorp = if (corporateCardTarget >= 20) (corporateCardTarget / 4) else corporateCardTarget
        val qB2b = if (b2bTarget >= 20) (b2bTarget / 4) else b2bTarget
        existing.copy(
          targetYear = year,
          activeQuarter = DateUtils.getCurrentQuarter(),
          creditCardTarget = qCc,
          corporateCardTarget = qCorp,
          b2bTarget = qB2b,
          q1CreditCardTarget = qCc,
          q1CorporateCardTarget = qCorp,
          q1B2bTarget = qB2b,
          q2CreditCardTarget = qCc,
          q2CorporateCardTarget = qCorp,
          q2B2bTarget = qB2b,
          q3CreditCardTarget = qCc,
          q3CorporateCardTarget = qCorp,
          q3B2bTarget = qB2b,
          q4CreditCardTarget = qCc,
          q4CorporateCardTarget = qCorp,
          q4B2bTarget = qB2b,
          updatedAt = now
        )
      }
      else -> existing.copy(
        targetYear = year,
        activeQuarter = cleanQ.ifBlank { "Q4" },
        creditCardTarget = creditCardTarget,
        corporateCardTarget = corporateCardTarget,
        b2bTarget = b2bTarget,
        q1CreditCardTarget = creditCardTarget,
        q1CorporateCardTarget = corporateCardTarget,
        q1B2bTarget = b2bTarget,
        q2CreditCardTarget = creditCardTarget,
        q2CorporateCardTarget = corporateCardTarget,
        q2B2bTarget = b2bTarget,
        q3CreditCardTarget = creditCardTarget,
        q3CorporateCardTarget = corporateCardTarget,
        q3B2bTarget = b2bTarget,
        q4CreditCardTarget = creditCardTarget,
        q4CorporateCardTarget = corporateCardTarget,
        q4B2bTarget = b2bTarget,
        updatedAt = now
      )
    }
    database.rmTargetDao().insertOrUpdateTarget(updated)

    // Store target update timestamp so sheet sync does NOT overwrite it
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("RM_TARGET_UPDATED_AT_$rmCode", now.toString(), "APP", now)
    )

    val currentUser = authRepository.currentUser.value
    if (currentUser != null && (currentUser.role == "ADMIN" || currentUser.role == "MENTOR")) {
      val targetRmUser = database.userDao().getUser(rmCode)
      val rmMobile = targetRmUser?.mobile ?: ""
      val rmName = targetRmUser?.name ?: rmCode
      val formattedTime = DateUtils.formatDateTime(now)
      val qLabel = if (cleanQ in listOf("Q1", "Q2", "Q3", "Q4")) "$cleanQ $year" else "All Quarters $year"
      val smsMessage = "[Alert] Dear $rmName ($rmCode), your $qLabel sales target was set by ${currentUser.role} (${currentUser.rmCode}). Targets -> CC: $creditCardTarget, Corp: $corporateCardTarget, B2B: $b2bTarget. Timestamp: $formattedTime. Sales Suite."

      var smsStatus = "DELIVERED"
      if (context != null && rmMobile.isNotBlank()) {
        val sentHardware = SmsService.sendSms(context, rmMobile, smsMessage)
        smsStatus = if (sentHardware) "DELIVERED" else "SENT_IN_APP"
      }

      database.smsNotificationDao().insertSms(
        SmsNotificationEntity(
          recipientRmCode = rmCode,
          recipientMobile = rmMobile,
          recipientName = rmName,
          triggeredByRole = currentUser.role,
          triggeredByCode = currentUser.rmCode,
          actionType = "TARGET",
          targetType = "RM_TARGET",
          fileId = null,
          customerName = null,
          messageText = smsMessage,
          sentTimestamp = now,
          status = smsStatus,
          isRead = false
        )
      )
    }

    applicationScope.launch {
      syncTargetUpsertToGoogleSheets(rmCode, cleanQ, year, creditCardTarget, corporateCardTarget, b2bTarget)
    }
    Result.success(Unit)
  }

  // SMS Notifications
  fun getSmsForRmFlow(rmCode: String): Flow<List<SmsNotificationEntity>> {
    return database.smsNotificationDao().getSmsForRmFlow(rmCode)
  }

  fun getAllSmsFlow(): Flow<List<SmsNotificationEntity>> {
    return database.smsNotificationDao().getAllSmsFlow()
  }

  fun getUnreadSmsCountFlow(rmCode: String): Flow<Int> {
    return database.smsNotificationDao().getUnreadSmsCountFlow(rmCode)
  }

  suspend fun markSmsAsRead(id: Long) = withContext(Dispatchers.IO) {
    database.smsNotificationDao().markAsRead(id)
  }

  suspend fun markAllSmsAsReadForRm(rmCode: String) = withContext(Dispatchers.IO) {
    database.smsNotificationDao().markAllAsReadForRm(rmCode)
  }

  suspend fun deleteSms(id: Long) = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val now = DateUtils.currentDhakaMillis()
    val allSms = database.smsNotificationDao().getAllSms()
    val targetSms = allSms.find { it.id == id }
    database.smsNotificationDao().deleteSms(id)

    // Store in persistent deleted_sms_ids setting (use timestamp, not local autoincrement integer ID)
    val currentDel = database.appSettingDao().getSetting("deleted_sms_ids")?.settingValue ?: ""
    val toAdd = mutableListOf<String>()
    if (targetSms != null && targetSms.sentTimestamp > 0L) {
      toAdd.add(targetSms.sentTimestamp.toString())
    }
    val updatedDel = (currentDel.split(",").filter { it.isNotBlank() && it.length >= 10 } + toAdd).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_sms_ids", updatedDel, currentUser?.rmCode ?: "SYSTEM", now)
    )
    deletedSmsIdsCache.addAll(toAdd)

    // Track signature so it never regenerates on Google Sheets sync
    if (targetSms != null && !targetSms.fileId.isNullOrBlank()) {
      val currentSigs = database.appSettingDao().getSetting("deleted_sms_signatures")?.settingValue ?: ""
      val sig = "${targetSms.fileId}_${targetSms.recipientRmCode}_${targetSms.actionType}"
      val updatedSigs = (currentSigs.split(",").filter { it.isNotBlank() } + sig).distinct().joinToString(",")
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity("deleted_sms_signatures", updatedSigs, currentUser?.rmCode ?: "SYSTEM", now)
      )
    }

    try {
      val prefs = context?.getSharedPreferences("notification_prefs", Context.MODE_PRIVATE)
      val deletedSet = (prefs?.getStringSet("permanently_deleted_sms_keys", emptySet()) ?: emptySet()).toMutableSet()
      targetSms?.let {
        deletedSet.add("${it.recipientRmCode}_${it.fileId ?: ""}_${it.messageText.take(20).hashCode()}")
        if (it.sentTimestamp > 0L) deletedSet.add(it.sentTimestamp.toString())
      }
      prefs?.edit()?.putStringSet("permanently_deleted_sms_keys", deletedSet)?.apply()
    } catch (_: Exception) {}

    // Synchronize SMS deletion directly to Google Sheets permanently
    targetSms?.let {
      syncSmsDeletionToGoogleSheets(it.id.toString(), it.sentTimestamp.toString(), it.messageText)
    } ?: syncSmsDeletionToGoogleSheets(id.toString())
  }

  suspend fun notifySmsDispatchedToAll(
    customerName: String,
    customerMobile: String,
    messageText: String
  ) = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val now = DateUtils.currentDhakaMillis()
    val allUsers = database.userDao().getAllUsers()
    val alertMsg = "[SMS Notice] Checklist SMS dispatched to '$customerName' ($customerMobile) by ${currentUser?.name ?: "User"} (${currentUser?.role ?: "RM"}). Message: ${messageText.take(80)}..."

    for (u in allUsers) {
      database.smsNotificationDao().insertSms(
        SmsNotificationEntity(
          recipientRmCode = u.rmCode,
          recipientMobile = u.mobile,
          recipientName = u.name,
          triggeredByRole = currentUser?.role ?: "SYSTEM",
          triggeredByCode = currentUser?.rmCode ?: "SYSTEM",
          actionType = "CHECKLIST_SMS",
          targetType = "CUSTOMER_FILE",
          fileId = null,
          customerName = customerName,
          messageText = alertMsg,
          sentTimestamp = now,
          status = "SENT_IN_APP",
          isRead = false
        )
      )
    }
    context?.let { ctx ->
      NotificationHelper.sendIncomingSmsNotification(
        context = ctx,
        senderTitle = "Notice: $customerName",
        messageText = alertMsg
      )
    }
  }

  suspend fun clearSmsForRm(rmCode: String) = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val now = DateUtils.currentDhakaMillis()
    val cleanRm = rmCode.trim().uppercase()
    val allSms = database.smsNotificationDao().getAllSms().filter { it.recipientRmCode.equals(cleanRm, ignoreCase = true) }
    val currentDel = database.appSettingDao().getSetting("deleted_sms_ids")?.settingValue ?: ""
    val newDelIds = allSms.map { it.id.toString() }
    newDelIds.forEach { deletedSmsIdsCache.add(it) }
    val updatedDel = (currentDel.split(",").filter { it.isNotBlank() } + newDelIds).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_sms_ids", updatedDel, currentUser?.rmCode ?: "SYSTEM", now)
    )

    // Track last cleared timestamp so historical rows in Google Sheet never re-appear
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("last_cleared_sms_timestamp_$cleanRm", now.toString(), currentUser?.rmCode ?: "SYSTEM", now)
    )

    val currentSigs = database.appSettingDao().getSetting("deleted_sms_signatures")?.settingValue ?: ""
    val newSigs = allSms.filter { !it.fileId.isNullOrBlank() }.map { "${it.fileId}_${it.recipientRmCode}_${it.actionType}" }
    val updatedSigs = (currentSigs.split(",").filter { it.isNotBlank() } + newSigs).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_sms_signatures", updatedSigs, currentUser?.rmCode ?: "SYSTEM", now)
    )

    database.smsNotificationDao().clearSmsForRm(cleanRm)
    database.smsNotificationDao().pruneOldSms()
    syncClearSmsToGoogleSheets(cleanRm)
  }

  suspend fun clearAllSms() = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val userRm = currentUser?.rmCode?.trim()?.uppercase() ?: "ALL"
    val now = DateUtils.currentDhakaMillis()
    val allSms = database.smsNotificationDao().getAllSms()
    val currentDel = database.appSettingDao().getSetting("deleted_sms_ids")?.settingValue ?: ""
    val newDelIds = allSms.mapNotNull { if (it.sentTimestamp > 0L) it.sentTimestamp.toString() else null }
    newDelIds.forEach { deletedSmsIdsCache.add(it) }
    val updatedDel = (currentDel.split(",").filter { it.isNotBlank() && it.length >= 10 } + newDelIds).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_sms_ids", updatedDel, userRm, now)
    )

    // Store clear timestamp per-user so other users' notifications are NOT deleted or suppressed
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("last_cleared_sms_timestamp_$userRm", now.toString(), userRm, now)
    )
    database.appSettingDao().deleteSetting("last_cleared_sms_timestamp")

    val currentSigs = database.appSettingDao().getSetting("deleted_sms_signatures")?.settingValue ?: ""
    val newSigs = allSms.filter { !it.fileId.isNullOrBlank() }.map { "${it.fileId}_${it.recipientRmCode}_${it.actionType}" }
    val updatedSigs = (currentSigs.split(",").filter { it.isNotBlank() } + newSigs).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_sms_signatures", updatedSigs, userRm, now)
    )

    database.smsNotificationDao().clearAllSms()
    syncClearSmsToGoogleSheets(userRm)
  }

  fun getFileByIdFlow(fileId: String): Flow<CustomerFileEntity?> {
    return database.customerFileDao().getFileByIdFlow(fileId)
  }

  suspend fun getFileById(fileId: String): CustomerFileEntity? = withContext(Dispatchers.IO) {
    database.customerFileDao().getFileById(fileId) ?: database.customerFileDao().getFileByAnyId(fileId)
  }

  suspend fun getFileByAnyId(id: String): CustomerFileEntity? = withContext(Dispatchers.IO) {
    database.customerFileDao().getFileByAnyId(id) ?: database.customerFileDao().getFileById(id)
  }

  suspend fun saveCustomerFile(
    fileId: String?,
    customerName: String,
    companyName: String,
    officeAddress: String,
    mobile: String,
    altMobile: String,
    email: String,
    productType: String,
    applicationStatus: String,
    activeStatus: String,
    assignedRmCode: String,
    ccNumber: String = "",
    pendingDocuments: List<String>,
    remarks: String,
    cpvStatus: String,
    cpvDate: String,
    cpvAddress: String,
    cpvRemarks: String,
    cpvPhotoUri: String = "",
    cpvSupportingDocUri: String = "",
    submissionLatitude: Double? = null,
    submissionLongitude: Double? = null,
    submissionAddress: String? = null,
    serialNumber: String? = null,
    limit: String = "",
    analyst: String = ""
  ): Result<CustomerFileEntity> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized operation."))

    // RM can only save their own RM code
    val resolvedRmCode = (if (currentUser.role == "RM") {
      currentUser.rmCode
    } else {
      assignedRmCode.ifBlank { currentUser.rmCode }
    }).trim().uppercase()

    val now = DateUtils.currentDhakaMillis()
    val cleanId = fileId?.trim().orEmpty()
    val cleanCc = ccNumber.trim()

    // Robust resolution: find existing file by fileId, secondary lookup by ccNumber, or any alternate ID
    val existing = if (cleanId.isNotBlank()) {
      database.customerFileDao().getFileById(cleanId)
        ?: database.customerFileDao().getFileByAnyId(cleanId)
        ?: (if (cleanCc.isNotBlank()) database.customerFileDao().getFileByAnyId(cleanCc) else null)
    } else if (cleanCc.isNotBlank()) {
      database.customerFileDao().getFileByAnyId(cleanCc)
    } else null

    // Always keep consistent primary key fileId so Room's @Update updates the exact database row!
    val targetFileId = existing?.fileId ?: (if (cleanId.isNotBlank()) cleanId else SecurityUtils.generateFileId(resolvedRmCode))
    val isNew = existing == null

    // CRITICAL REQUIREMENT: Mobile number MUST be strictly unique across all active files
    val cleanMobile = mobile.trim()
    val normalizedMobile = cleanMobile.replace(Regex("[^0-9]"), "").removePrefix("88").trimStart('0')
    if (normalizedMobile.length >= 6) {
      val allActive = database.customerFileDao().getAllActiveFiles()
      val duplicate = allActive.firstOrNull { f ->
        !f.isDeleted && f.fileId != targetFileId && (
          f.mobile.trim().equals(cleanMobile, ignoreCase = true) ||
          f.mobile.replace(Regex("[^0-9]"), "").removePrefix("88").trimStart('0') == normalizedMobile ||
          (f.altMobile.isNotBlank() && f.altMobile.replace(Regex("[^0-9]"), "").removePrefix("88").trimStart('0') == normalizedMobile)
        )
      }
      if (duplicate != null) {
        val dupIdentifier = duplicate.ccNumber.ifBlank { duplicate.fileId }
        return@withContext Result.failure(
          Exception("This number already exists! Mobile '$cleanMobile' is already registered with Customer '${duplicate.customerName}' ($dupIdentifier). Duplicate mobile numbers are strictly prohibited.")
        )
      }
    }

    // Resolve Serial Number (SL / SL Wise): sequential by default, customizable later
    val allActiveFiles = database.customerFileDao().getAllActiveFiles()
    val resolvedSl = if (!serialNumber.isNullOrBlank()) {
      serialNumber.trim()
    } else if (existing != null && existing.serialNumber.isNotBlank()) {
      existing.serialNumber
    } else {
      val maxSl = allActiveFiles.mapNotNull { it.serialNumber.toIntOrNull() }.maxOrNull() ?: allActiveFiles.size
      (maxSl + 1).toString()
    }

    // Check authorization for edit
    if (existing != null && currentUser.role == "RM" && !existing.assignedRmCode.trim().equals(currentUser.rmCode.trim(), ignoreCase = true)) {
      return@withContext Result.failure(Exception("You do not have permission to modify this record."))
    }

    val createdTimestamp = existing?.createdAt ?: now
    val createdBy = if (existing == null || existing.createdBy == "SYSTEM") currentUser.rmCode else existing.createdBy
    val submittedAt = if (applicationStatus.equals("Submitted", ignoreCase = true)) {
      existing?.submittedAt ?: now
    } else existing?.submittedAt

    val approvedAt = if (applicationStatus.equals("Approved", ignoreCase = true)) {
      existing?.approvedAt ?: now
    } else existing?.approvedAt

    val pendingDocsJoined = pendingDocuments.joinToString(",")

    val resolvedSubmissionLat = submissionLatitude ?: existing?.submissionLatitude
    val resolvedSubmissionLng = submissionLongitude ?: existing?.submissionLongitude
    val resolvedSubmissionAddr = submissionAddress ?: existing?.submissionAddress

    val entity = CustomerFileEntity(
      fileId = targetFileId,
      customerName = customerName.trim(),
      companyName = companyName.trim(),
      officeAddress = officeAddress.trim(),
      mobile = mobile.trim(),
      altMobile = altMobile.trim(),
      email = email.trim(),
      productType = productType,
      applicationStatus = applicationStatus,
      activeStatus = activeStatus,
      assignedRmCode = resolvedRmCode,
      ccNumber = ccNumber.trim(),
      limit = limit.trim().ifBlank { existing?.limit ?: "" },
      analyst = analyst.trim().ifBlank { existing?.analyst ?: "" },
      pendingDocuments = pendingDocsJoined,
      remarks = remarks.trim(),
      cpvStatus = cpvStatus,
      cpvDate = cpvDate,
      cpvAddress = cpvAddress.trim(),
      cpvRemarks = cpvRemarks.trim(),
      cpvPhotoUri = cpvPhotoUri.ifBlank { existing?.cpvPhotoUri ?: "" },
      cpvSupportingDocUri = cpvSupportingDocUri.ifBlank { existing?.cpvSupportingDocUri ?: "" },
      cpvLastUpdatedBy = currentUser.rmCode,
      submissionLatitude = resolvedSubmissionLat,
      submissionLongitude = resolvedSubmissionLng,
      submissionAddress = resolvedSubmissionAddr,
      serialNumber = resolvedSl,
      createdAt = createdTimestamp,
      updatedAt = now,
      submittedAt = submittedAt,
      approvedAt = approvedAt,
      createdBy = createdBy,
      updatedBy = currentUser.rmCode,
      isDeleted = false,
      isSynced = false
    )

    if (isNew || existing == null) {
      database.customerFileDao().insertFile(entity)

      // Requirement 5: Data add korle admin abong mentor notifiaction pabe.
      val adminAndMentorUsers = database.userDao().getAllUsers().filter { it.role == "ADMIN" || it.role == "MENTOR" }
      val formattedTime = DateUtils.formatDateTime(now)
      for (mgr in adminAndMentorUsers) {
        val alertMsg = "[Alert] 📢 New Customer Data Added: '${entity.customerName}' (${entity.productType}) entered by ${currentUser.name} (${currentUser.role}, RM: ${currentUser.rmCode}). Assigned RM: ${entity.assignedRmCode}. Time: $formattedTime."
        var mgrSmsStatus = "DELIVERED"
        if (context != null && mgr.mobile.isNotBlank()) {
          val sent = SmsService.sendSms(context, mgr.mobile, alertMsg)
          mgrSmsStatus = if (sent) "DELIVERED" else "SENT_IN_APP"
        }
        database.smsNotificationDao().insertSms(
          SmsNotificationEntity(
            recipientRmCode = mgr.rmCode,
            recipientMobile = mgr.mobile,
            recipientName = mgr.name,
            triggeredByRole = currentUser.role,
            triggeredByCode = currentUser.rmCode,
            actionType = "NEW_FILE",
            targetType = "CUSTOMER_FILE",
            fileId = targetFileId,
            customerName = customerName,
            messageText = alertMsg,
            sentTimestamp = now,
            status = mgrSmsStatus,
            isRead = false
          )
        )
      }
      context?.let { ctx ->
        for (mgr in adminAndMentorUsers) {
          NotificationHelper.sendRmFileUpdateNotification(
            context = ctx,
            targetRmCode = mgr.rmCode,
            ccNumber = ccNumber.ifBlank { targetFileId },
            customerName = customerName,
            changeDetails = "New customer file created by ${currentUser.name} (${currentUser.role})",
            updatedByRole = currentUser.role
          )
        }
      }

      // Dispatch Instant Push to Admin and Mentor roles
      applicationScope.launch {
        try {
          com.example.fcm.FcmTokenManager.sendInstantPush(
            title = "New Customer File: $customerName",
            body = "Registered by ${currentUser.name} (${currentUser.role}). Product: $productType, RM: $resolvedRmCode.",
            targetType = "ROLE",
            targetValue = "ADMIN",
            targetScreen = "CustomerList",
            targetFileId = targetFileId
          )
          com.example.fcm.FcmTokenManager.sendInstantPush(
            title = "New Customer File: $customerName",
            body = "Registered by ${currentUser.name} (${currentUser.role}). Product: $productType, RM: $resolvedRmCode.",
            targetType = "ROLE",
            targetValue = "MENTOR",
            targetScreen = "CustomerList",
            targetFileId = targetFileId
          )
          if (!resolvedRmCode.equals(currentUser.rmCode, ignoreCase = true)) {
            com.example.fcm.FcmTokenManager.sendInstantPush(
              title = "New File Assigned: $customerName",
              body = "Assigned to your code by ${currentUser.name} (${currentUser.role}). Product: $productType.",
              targetType = "USER",
              targetValue = resolvedRmCode,
              targetScreen = "CustomerList",
              targetFileId = targetFileId
            )
          }
        } catch (_: Exception) {}
      }
    } else {
      database.customerFileDao().updateFile(entity)

      // Requirement 6: Kono rm er data update korle sei rm notifiaction pabe
      val targetRmUser = database.userDao().getUser(resolvedRmCode)
      val rmMobile = targetRmUser?.mobile ?: ""
      val rmName = targetRmUser?.name ?: resolvedRmCode
      val formattedTime = DateUtils.formatDateTime(now)

      val hasRmChanged = !existing.assignedRmCode.equals(resolvedRmCode, ignoreCase = true)
      val prevStatus = when {
        existing.applicationStatus != applicationStatus && existing.cpvStatus != cpvStatus ->
          "${existing.applicationStatus} (CPV: ${existing.cpvStatus})"
        existing.cpvStatus != cpvStatus -> existing.cpvStatus
        else -> existing.applicationStatus
      }
      val presStatus = when {
        existing.applicationStatus != applicationStatus && existing.cpvStatus != cpvStatus ->
          "$applicationStatus (CPV: $cpvStatus)"
        existing.cpvStatus != cpvStatus -> cpvStatus
        else -> applicationStatus
      }
      val changePerson = "${currentUser.name.ifBlank { currentUser.rmCode }} (${currentUser.role})"
      val fileType = entity.productType.ifBlank { "Credit Card" }

      val smsMessage = if (hasRmChanged) {
        "Dear $rmName, your $fileType file customer name '$customerName' is reassigned to $resolvedRmCode by $changePerson. Time: $formattedTime"
      } else {
        "Dear $rmName, your $fileType file customer name '$customerName' is updated to '$presStatus' by $changePerson. Time: $formattedTime"
      }

      var smsStatus = "DELIVERED"
      if (context != null && rmMobile.isNotBlank()) {
        val sentHardware = SmsService.sendSms(context, rmMobile, smsMessage)
        smsStatus = if (sentHardware) "DELIVERED" else "SENT_IN_APP"
      }

      database.smsNotificationDao().insertSms(
        SmsNotificationEntity(
          recipientRmCode = resolvedRmCode,
          recipientMobile = rmMobile,
          recipientName = rmName,
          triggeredByRole = currentUser.role,
          triggeredByCode = currentUser.rmCode,
          actionType = if (hasRmChanged) "TRANSFER" else "UPDATE",
          targetType = "CUSTOMER_FILE",
          fileId = targetFileId,
          customerName = customerName,
          messageText = smsMessage,
          sentTimestamp = now,
          status = smsStatus,
          isRead = false
        )
      )

      // If RM code changed, notify old RM that the file has moved to new RM
      if (hasRmChanged) {
        val oldRmUser = database.userDao().getUser(existing.assignedRmCode)
        val oldRmMobile = oldRmUser?.mobile ?: ""
        val oldRmName = oldRmUser?.name ?: existing.assignedRmCode
        val oldMsg = "Dear $oldRmName your $fileType file customer name '$customerName' is change by $changePerson from 'Under your code' to 'Transferred to $resolvedRmCode' time is $formattedTime"

        var oldSmsStatus = "DELIVERED"
        if (context != null && oldRmMobile.isNotBlank()) {
          val sent = SmsService.sendSms(context, oldRmMobile, oldMsg)
          oldSmsStatus = if (sent) "DELIVERED" else "SENT_IN_APP"
        }

        database.smsNotificationDao().insertSms(
          SmsNotificationEntity(
            recipientRmCode = existing.assignedRmCode,
            recipientMobile = oldRmMobile,
            recipientName = oldRmName,
            triggeredByRole = currentUser.role,
            triggeredByCode = currentUser.rmCode,
            actionType = "TRANSFER",
            targetType = "CUSTOMER_FILE",
            fileId = targetFileId,
            customerName = customerName,
            messageText = oldMsg,
            sentTimestamp = now,
            status = oldSmsStatus,
            isRead = false
          )
        )
      }

      context?.let { ctx ->
        NotificationHelper.sendRmFileUpdateNotification(
          context = ctx,
          targetRmCode = resolvedRmCode,
          ccNumber = ccNumber.ifBlank { existing.ccNumber.ifBlank { targetFileId } },
          customerName = customerName,
          changeDetails = "Status: $presStatus",
          updatedByRole = currentUser.role,
          customMessage = smsMessage,
          dedupeKey = "rm_update_${targetFileId}_${presStatus}_${now / 15000}"
        )
      }

      // Dispatch Instant Push Notifications & Alerts based on user roles:
      // 1. When an RM updates a file: Admin and Mentor receive instant push notifications with sound!
      // 2. When Admin or Mentor updates an RM's file: The assigned RM receives instant push notification with sound!
      applicationScope.launch {
        try {
          if (currentUser.role == "RM") {
            // RM updated customer file: notify Admin & Mentor
            com.example.fcm.FcmTokenManager.sendInstantPush(
              title = "RM File Updated: $customerName",
              body = "${currentUser.name} (RM: ${currentUser.rmCode}) updated file to '$presStatus'.",
              targetType = "ROLE",
              targetValue = "ADMIN",
              targetScreen = "CustomerList",
              targetFileId = targetFileId
            )
            com.example.fcm.FcmTokenManager.sendInstantPush(
              title = "RM File Updated: $customerName",
              body = "${currentUser.name} (RM: ${currentUser.rmCode}) updated file to '$presStatus'.",
              targetType = "ROLE",
              targetValue = "MENTOR",
              targetScreen = "CustomerList",
              targetFileId = targetFileId
            )
            // Save in-app notification for Admin & Mentor
            val managers = database.userDao().getAllUsers().filter { it.role == "ADMIN" || it.role == "MENTOR" }
            for (mgr in managers) {
              database.smsNotificationDao().insertSms(
                SmsNotificationEntity(
                  recipientRmCode = mgr.rmCode,
                  recipientMobile = mgr.mobile,
                  recipientName = mgr.name,
                  triggeredByRole = currentUser.role,
                  triggeredByCode = currentUser.rmCode,
                  actionType = "UPDATE",
                  targetType = "CUSTOMER_FILE",
                  fileId = targetFileId,
                  customerName = customerName,
                  messageText = "RM ${currentUser.name} (${currentUser.rmCode}) updated file '$customerName' to '$presStatus'. Time: $formattedTime",
                  sentTimestamp = now,
                  status = "DELIVERED",
                  isRead = false
                )
              )
            }
          } else {
            // Admin or Mentor updated RM file: notify assigned RM
            com.example.fcm.FcmTokenManager.sendInstantPush(
              title = if (hasRmChanged) "File Reassigned: $customerName" else "File Update: $customerName",
              body = smsMessage,
              targetType = "USER",
              targetValue = resolvedRmCode,
              targetScreen = "CustomerList",
              targetFileId = targetFileId
            )
            if (hasRmChanged && existing.assignedRmCode.isNotBlank() && !existing.assignedRmCode.equals(resolvedRmCode, ignoreCase = true)) {
              com.example.fcm.FcmTokenManager.sendInstantPush(
                title = "File Transferred: $customerName",
                body = "Your file '$customerName' was transferred to $resolvedRmCode by ${currentUser.name} (${currentUser.role}).",
                targetType = "USER",
                targetValue = existing.assignedRmCode,
                targetScreen = "CustomerList",
                targetFileId = targetFileId
              )
            }
          }
        } catch (_: Exception) {}
      }
    }

    // Auto-record location log if GPS coordinates are captured
    if (resolvedSubmissionLat != null && resolvedSubmissionLng != null) {
      database.userLocationLogDao().insertLocationLog(
        com.example.data.model.UserLocationLogEntity(
          rmCode = resolvedRmCode,
          userName = currentUser.name,
          latitude = resolvedSubmissionLat,
          longitude = resolvedSubmissionLng,
          address = resolvedSubmissionAddr ?: "Auto-Captured via File Entry",
          sourceAction = "CUSTOMER_FILE_ENTRY",
          timestamp = now
        )
      )
      database.userDao().updateLocation(
        rmCode = resolvedRmCode,
        lat = resolvedSubmissionLat,
        lng = resolvedSubmissionLng,
        address = resolvedSubmissionAddr ?: "Auto-Captured via File Entry",
        time = now
      )
    }

    updatePendingSyncCount()

    // Synchronize this specific customer file entry with Google Sheets
    applicationScope.launch {
      try {
        syncCustomerFileUpsertToGoogleSheets(entity)
      } catch (_: Exception) {}
    }

    Result.success(entity)
  }

  suspend fun syncCustomerFileUpsertToGoogleSheets(file: CustomerFileEntity): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: com.example.data.model.SyncStatusEntity()
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val fObj = org.json.JSONObject().apply {
        put("serialNumber", file.serialNumber.ifBlank { "1" })
        put("sl", file.serialNumber.ifBlank { "1" })
        put("ccNumber", file.ccNumber.ifBlank { file.fileId })
        put("fileId", file.fileId)
        put("customerName", file.customerName)
        put("companyName", file.companyName)
        put("officeAddress", file.officeAddress)
        put("mobile", file.mobile)
        put("email", file.email)
        put("productType", file.productType)
        put("applicationStatus", file.applicationStatus)
        put("activeStatus", file.activeStatus)
        put("assignedRmCode", file.assignedRmCode)
        put("limit", file.limit)
        put("loanAmount", file.limit)
        put("analyst", file.analyst)
        put("analystName", file.analyst)
        put("pendingDocuments", file.pendingDocuments)
        put("remarks", file.remarks)
        put("cpvRemarks", file.cpvRemarks)
        put("cpvStatus", file.cpvStatus)
        put("cpvDate", file.cpvDate)
        put("cpvAddress", file.cpvAddress)
        put("cpvLastUpdatedBy", file.cpvLastUpdatedBy)
        put("submissionAddress", file.submissionAddress ?: "")
        put("submissionLat", file.submissionLatitude ?: 0.0)
        put("submissionLng", file.submissionLongitude ?: 0.0)
        put("updatedAt", DateUtils.formatDateTimeWithSeconds(file.updatedAt))
        put("updatedBy", file.updatedBy)
      }

      val filesArr = org.json.JSONArray().apply { put(fObj) }

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_CUSTOMER_FILE")
        put("isExplicitCommand", true)
        put("file", fObj)
        put("files", filesArr)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }

      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp ->
        if (resp.isSuccessful) {
          database.customerFileDao().markFileSynced(file.fileId)
          updatePendingSyncCount()
          database.appSettingDao().insertOrUpdateSyncStatus(
            currentStatus.copy(
              appsScriptUrl = activeWebAppUrl,
              lastSyncTimestamp = DateUtils.currentDhakaMillis(),
              lastSyncStatus = "SUCCESS",
              lastSyncMessage = "Customer file '${file.customerName}' synchronized with Google Sheets."
            )
          )
          // Synced successfully; local edit is now marked synced without triggering immediate race condition pull
        }
      }
    } catch (_: Exception) {}
  }

  suspend fun syncFileDeletionToGoogleSheets(fileId: String, ccNumber: String?): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val delArray = org.json.JSONArray().apply {
        put(fileId)
        if (!ccNumber.isNullOrBlank()) put(ccNumber)
      }

      val payload = org.json.JSONObject().apply {
        put("action", "DELETE_FILE")
        put("fileId", fileId)
        put("ccNumber", ccNumber ?: "")
        put("deletedFileIds", delArray)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp ->
        resp.body?.string()
      }
    } catch (_: Exception) {}
  }

  suspend fun syncEventDeletionToGoogleSheets(eventId: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val payload = org.json.JSONObject().apply {
        put("action", "DELETE_EVENT")
        put("eventId", eventId)
        put("deletedEventIds", org.json.JSONArray().apply { put(eventId) })
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncSettingDeletionToGoogleSheets(key: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val payload = org.json.JSONObject().apply {
        put("action", "DELETE_SETTING")
        put("settingKey", key)
        put("presetName", key)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncSmsDeletionToGoogleSheets(smsId: String, timestamp: String = "", messageText: String = ""): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val delArray = org.json.JSONArray().apply {
        put(smsId)
        if (timestamp.isNotBlank() && timestamp != smsId) put(timestamp)
      }
      val payload = org.json.JSONObject().apply {
        put("action", "DELETE_SMS")
        put("smsId", smsId)
        put("timestamp", timestamp)
        put("messageText", messageText)
        put("deletedSmsIds", delArray)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncClearSmsToGoogleSheets(rmCode: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val payload = org.json.JSONObject().apply {
        put("action", "CLEAR_SMS_FOR_RM")
        put("rmCode", rmCode)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncDocumentDeletionToGoogleSheets(docId: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val payload = org.json.JSONObject().apply {
        put("action", "DELETE_DOC")
        put("docId", docId)
        put("deletedDocIds", org.json.JSONArray().apply { put(docId) })
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncAttachmentDeletionToGoogleSheets(attachmentId: String, fileId: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val payload = org.json.JSONObject().apply {
        put("action", "DELETE_ATTACHMENT")
        put("attachmentId", attachmentId)
        put("fileId", fileId)
        put("deletedAttachmentIds", org.json.JSONArray().apply { put(attachmentId) })
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncPresetDeletionToGoogleSheets(presetName: String, presetKey: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val payload = org.json.JSONObject().apply {
        put("action", "DELETE_SETTING")
        put("settingKey", presetKey)
        put("presetName", presetName)
        put("deletedPresetKeys", org.json.JSONArray().apply {
          put(presetKey)
          put(presetName)
        })
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun uploadFileToGoogleDrive(
    file: java.io.File,
    fileName: String,
    fileType: String
  ): Result<String> = withContext(Dispatchers.IO) {
    try {
      val base64 = com.example.util.AttachmentHelper.fileToBase64(file)
        ?: return@withContext Result.failure(Exception("Failed to encode file for upload."))

      val currentStatus = database.appSettingDao().getSyncStatus() ?: com.example.data.model.SyncStatusEntity()
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) {
        return@withContext Result.failure(Exception("Google Apps Script URL is invalid."))
      }

      val payload = org.json.JSONObject().apply {
        put("action", "UPLOAD_FILE_TO_DRIVE")
        put("fileBase64", base64)
        put("fileName", fileName)
        put("fileType", fileType)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }

      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      val respStr = httpClient.newCall(request).execute().use { resp ->
        resp.body?.string().orEmpty()
      }

      val respJson = org.json.JSONObject(respStr)
      if (respJson.optString("status").equals("SUCCESS", ignoreCase = true)) {
        val fileUrl = respJson.optString("fileUrl").ifBlank { respJson.optString("driveUrl") }
        if (fileUrl.isNotBlank()) {
          return@withContext Result.success(fileUrl)
        }
      }
      var err = respJson.optString("message", "Unknown error uploading to Drive")
      if (err.contains("permission to call DriveApp", ignoreCase = true) || err.contains("DriveApp", ignoreCase = true)) {
        err = "Google Apps Script-এ DriveApp পারমিশন Allow করা নেই। Apps Script Editor-এ 'authorizeDrivePermissions' রান করে পারমিশন দিন।"
      }
      Result.failure(Exception(err))
    } catch (e: Exception) {
      Result.failure(e)
    }
  }

  suspend fun syncDocumentUpsertToGoogleSheets(doc: com.example.data.model.ImportantDocumentEntity): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val docJson = org.json.JSONObject().apply {
        put("docId", doc.docId)
        put("title", doc.title)
        put("category", doc.category)
        put("description", doc.description)
        put("fileName", doc.fileName)
        put("fileType", doc.fileType)
        put("fileSizeBytes", doc.fileSizeBytes)
        put("fileUri", doc.fileUri)
        put("storagePath", doc.storagePath)
        put("uploadedBy", doc.uploadedBy)
        put("uploaderName", doc.uploaderName)
        put("uploaderRole", doc.uploaderRole)
        put("createdAt", DateUtils.formatDateTime(doc.createdAt))
        put("updatedAt", DateUtils.formatDateTime(doc.updatedAt))

        val localDocFile = (if (doc.storagePath.isNotBlank() && !doc.storagePath.startsWith("http")) java.io.File(doc.storagePath) else null)
          ?: (if (doc.fileUri.isNotBlank() && !doc.fileUri.startsWith("http")) java.io.File(doc.fileUri) else null)
        if (localDocFile != null && localDocFile.exists() && localDocFile.length() > 0) {
          val b64 = com.example.util.AttachmentHelper.fileToBase64(localDocFile)
          if (b64 != null) {
            put("fileBase64", b64)
          }
        }
      }

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_DOC")
        put("document", docJson)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      val respStr = httpClient.newCall(request).execute().use { resp -> resp.body?.string().orEmpty() }
      if (respStr.isNotBlank()) {
        try {
          val rj = org.json.JSONObject(respStr)
          val returnedUri = rj.optString("fileUri")
          val returnedStorage = rj.optString("storagePath")
          if (returnedUri.startsWith("http")) {
            database.importantDocumentDao().updateDocument(
              doc.copy(fileUri = returnedUri, storagePath = returnedStorage.ifBlank { returnedUri }, isSynced = true)
            )
          } else {
            database.importantDocumentDao().updateDocument(
              doc.copy(isSynced = true)
            )
          }
        } catch (_: Exception) {}
      }
    } catch (_: Exception) {}
  }

  suspend fun syncAttachmentUpsertToGoogleSheets(
    att: com.example.data.model.FileAttachmentEntity,
    fileBase64: String? = null
  ): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val attJson = org.json.JSONObject().apply {
        put("attachmentId", att.attachmentId)
        put("fileId", att.fileId)
        put("category", att.category)
        put("fileName", att.fileName)
        put("fileType", att.fileType)
        put("fileSize", att.fileSizeBytes)
        put("fileUri", att.fileUri)
        put("storagePath", att.storagePath)
        put("uploadedBy", att.uploadedBy)
        put("uploadedAt", DateUtils.formatDateTime(att.uploadedAt))
        val effectiveB64 = fileBase64 ?: run {
          val f = (if (att.storagePath.isNotBlank() && !att.storagePath.startsWith("http")) java.io.File(att.storagePath) else null)
            ?: (if (att.fileUri.isNotBlank() && !att.fileUri.startsWith("http")) java.io.File(att.fileUri) else null)
          if (f != null && f.exists() && f.length() > 0) com.example.util.AttachmentHelper.fileToBase64(f) else null
        }
        if (!effectiveB64.isNullOrBlank()) {
          put("fileBase64", effectiveB64)
        }
      }

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_ATTACHMENT")
        put("attachment", attJson)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      val respStr = httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
      if (!respStr.isNullOrBlank()) {
        try {
          val resJson = org.json.JSONObject(respStr)
          val driveUrl = resJson.optString("fileUrl", resJson.optString("driveUrl", ""))
          if (driveUrl.isNotBlank() && driveUrl.startsWith("http")) {
            val updatedAtt = att.copy(fileUri = driveUrl)
            database.fileAttachmentDao().insertAttachment(updatedAtt)
          }
        } catch (_: Exception) {}
      }
    } catch (_: Exception) {}
  }

  suspend fun syncEventUpsertToGoogleSheets(event: com.example.data.model.TeamEventEntity): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val evJson = org.json.JSONObject().apply {
        put("eventId", event.eventId)
        put("title", event.title)
        put("description", event.description)
        put("creatorRmCode", event.creatorRmCode)
        put("creatorName", event.creatorName)
        put("targetDate", event.targetDate)
        put("allowedFields", event.allowedFields)
        put("status", event.status)
        put("createdAt", DateUtils.formatDateTime(event.createdAt))
        put("closeTime", event.closeTime)
      }

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_EVENT")
        put("event", evJson)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncEventResponseUpsertToGoogleSheets(respEntity: com.example.data.model.EventResponseEntity): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val rJson = org.json.JSONObject().apply {
        put("responseId", respEntity.responseId)
        put("eventId", respEntity.eventId)
        put("rmCode", respEntity.rmCode)
        put("rmName", respEntity.rmName)
        put("filesCount", respEntity.filesCount)
        put("requestedDate", respEntity.requestedDate)
        put("location", respEntity.location)
        put("remarks", respEntity.remarks)
        put("customerEntriesJson", respEntity.customerEntriesJson)
        put("submittedAt", DateUtils.formatDateTime(respEntity.submittedAt))
      }

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_EVENT_RESPONSE")
        put("eventResponse", rJson)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncChatUpsertToGoogleSheets(msg: com.example.data.model.ChatMessageEntity): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val mJson = org.json.JSONObject().apply {
        put("id", msg.id)
        put("senderRmCode", msg.senderRmCode)
        put("senderName", msg.senderName)
        put("senderRole", msg.senderRole)
        put("recipientRmCode", msg.recipientRmCode ?: "")
        put("messageText", msg.messageText)
        put("timestamp", DateUtils.formatDateTime(msg.timestamp))
        put("messageType", msg.messageType)
        put("eventId", msg.eventId ?: "")
        put("attachmentUrl", msg.attachmentUrl ?: "")
        put("replyToMessageId", msg.replyToMessageId ?: "")
        put("replyToSenderName", msg.replyToSenderName ?: "")
        put("replyToText", msg.replyToText ?: "")
      }

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_CHAT")
        put("chatMessage", mJson)
        put("message", mJson)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncSmsUpsertToGoogleSheets(sms: com.example.data.model.SmsNotificationEntity): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val sJson = org.json.JSONObject().apply {
        put("id", sms.id)
        put("recipientRmCode", sms.recipientRmCode)
        put("recipientName", sms.recipientName)
        put("recipientMobile", sms.recipientMobile)
        put("triggeredByRole", sms.triggeredByRole)
        put("triggeredByCode", sms.triggeredByCode)
        put("actionType", sms.actionType)
        put("targetType", sms.targetType)
        put("fileId", sms.fileId ?: "")
        put("customerName", sms.customerName ?: "")
        put("messageText", sms.messageText)
        put("sentTimestamp", DateUtils.formatDateTime(sms.sentTimestamp))
        put("status", sms.status)
      }

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_SMS")
        put("sms", sJson)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncSettingUpsertToGoogleSheets(key: String, value: String): Unit = withContext(Dispatchers.IO) {
    if (key.startsWith("RM_TARGET_") || key.startsWith("RM_CUSTOM_TARGETS_") || key.startsWith("RM_ASSIGNED_CRITERIA_")) {
      return@withContext
    }
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: com.example.data.model.SyncStatusEntity()
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_SETTING")
        put("settingKey", key)
        put("settingValue", value)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun syncTargetUpsertToGoogleSheets(
    rmCode: String,
    quarter: String,
    year: Int,
    ccTarget: Int,
    corpTarget: Int,
    b2bTarget: Int,
    allQuarterTargets: Map<String, Map<String, Int>>? = null,
    assignedCriteria: List<String>? = null
  ): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val cleanRm = rmCode.trim().uppercase()
      val fullTarget = database.rmTargetDao().getTargetForRm(cleanRm)

      // Resolve effective allQuarterTargets
      val effectiveQuarterTargets = if (allQuarterTargets != null) {
        allQuarterTargets
      } else {
        val rawAll = database.appSettingDao().getSetting("RM_CUSTOM_TARGETS_ALL_QUARTERS_$cleanRm")?.settingValue
        if (!rawAll.isNullOrBlank()) {
          try {
            val rootObj = org.json.JSONObject(rawAll)
            val parsed = mutableMapOf<String, MutableMap<String, Int>>()
            val keys = rootObj.keys()
            while (keys.hasNext()) {
              val qk = keys.next().uppercase()
              val inner = rootObj.optJSONObject(qk)
              if (inner != null) {
                val im = mutableMapOf<String, Int>()
                val ik = inner.keys()
                while (ik.hasNext()) {
                  val k = ik.next()
                  val normK = normalizeCriteria(k)
                  val v = inner.optInt(k, 0)
                  val cur = im[normK] ?: 0
                  im[normK] = if (v > 0) v else cur
                }
                parsed[qk] = im
              }
            }
            parsed
          } catch (_: Exception) { null }
        } else null
      }

      val allQuartersJsonObj = org.json.JSONObject()
      effectiveQuarterTargets?.forEach { (qKey, map) ->
        val innerJson = org.json.JSONObject()
        map.forEach { (ck, cv) ->
          innerJson.put(normalizeCriteria(ck), cv)
        }
        allQuartersJsonObj.put(qKey.uppercase(), innerJson)
      }

      val payload = org.json.JSONObject().apply {
        put("action", "UPSERT_RM_TARGET")
        put("rmCode", cleanRm)
        put("quarter", quarter)
        put("year", year)
        put("creditCardTarget", ccTarget)
        put("corporateCardTarget", corpTarget)
        put("b2bTarget", b2bTarget)
        if (allQuartersJsonObj.length() > 0) {
          put("allQuarterTargets", allQuartersJsonObj)
        }
        if (assignedCriteria != null) {
          val normAssigned = assignedCriteria.map { normalizeCriteria(it.trim()) }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
          put("assignedCriteria", org.json.JSONArray(normAssigned))
        }
        if (fullTarget != null) {
          put("activeQuarter", fullTarget.activeQuarter)
          put("q1CreditCardTarget", fullTarget.q1CreditCardTarget)
          put("q1CorporateCardTarget", fullTarget.q1CorporateCardTarget)
          put("q1B2bTarget", fullTarget.q1B2bTarget)
          put("q2CreditCardTarget", fullTarget.q2CreditCardTarget)
          put("q2CorporateCardTarget", fullTarget.q2CorporateCardTarget)
          put("q2B2bTarget", fullTarget.q2B2bTarget)
          put("q3CreditCardTarget", fullTarget.q3CreditCardTarget)
          put("q3CorporateCardTarget", fullTarget.q3CorporateCardTarget)
          put("q3B2bTarget", fullTarget.q3B2bTarget)
          put("q4CreditCardTarget", fullTarget.q4CreditCardTarget)
          put("q4CorporateCardTarget", fullTarget.q4CorporateCardTarget)
          put("q4B2bTarget", fullTarget.q4B2bTarget)
          put("annualCreditCardTarget", fullTarget.annualCreditCardTarget)
          put("annualCorporateCardTarget", fullTarget.annualCorporateCardTarget)
          put("annualB2bTarget", fullTarget.annualB2bTarget)
        }
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }

      // Target data is synchronized directly to RM_Details / RM Mapping sheet
    } catch (_: Exception) {}
  }

  suspend fun syncChatDeletionToGoogleSheets(chatId: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val delArr = org.json.JSONArray().apply {
        put(chatId)
        put(chatId.uppercase())
        put(chatId.lowercase())
      }

      val payload = org.json.JSONObject().apply {
        put("action", "DELETE_CHAT")
        put("chatId", chatId)
        put("messageId", chatId)
        put("deletedChatIds", delArr)
        put("deletedMessageIds", delArr)
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  suspend fun softDeleteCustomerFile(fileId: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    val file = database.customerFileDao().getFileById(fileId)
      ?: return@withContext Result.failure(Exception("File not found."))

    if (currentUser.role == "RM" && file.assignedRmCode != currentUser.rmCode) {
      return@withContext Result.failure(Exception("Unauthorized to delete this record."))
    }

    val now = DateUtils.currentDhakaMillis()
    database.customerFileDao().softDeleteFile(fileId, currentUser.rmCode, now)
    deletedFileIdsCache.add(fileId.lowercase())
    deletedFileIdsCache.add(fileId.uppercase())
    if (file.ccNumber.isNotBlank()) {
      deletedFileIdsCache.add(file.ccNumber.lowercase())
      deletedFileIdsCache.add(file.ccNumber.uppercase())
    }

    // Also delete any local photo attachments linked to this file
    try {
      val fileAtts = database.fileAttachmentDao().getAttachmentsForFile(fileId)
      for (att in fileAtts) {
        database.fileAttachmentDao().deleteAttachment(att.attachmentId)
        if (att.storagePath.isNotBlank()) {
          try {
            val f = java.io.File(att.storagePath)
            if (f.exists()) f.delete()
          } catch (_: Exception) {}
        }
      }
    } catch (_: Exception) {}

    // Store in persistent deleted_file_ids setting
    val currentDel = database.appSettingDao().getSetting("deleted_file_ids")?.settingValue ?: ""
    val toAdd = listOfNotNull(file.fileId.ifBlank { null }, file.ccNumber.ifBlank { null }).joinToString(",")
    val updatedDel = if (currentDel.isBlank()) toAdd else "$currentDel,$toAdd"
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_file_ids", updatedDel, currentUser.rmCode, now)
    )

    // Immediately synchronize deletion with Google Sheets
    syncFileDeletionToGoogleSheets(fileId, file.ccNumber)

    // Requirement 6: Kono rm er data update korle ba delet korle sei rm notifiaction pabe!
    val targetRmUser = database.userDao().getUser(file.assignedRmCode)
    val rmMobile = targetRmUser?.mobile ?: ""
    val rmName = targetRmUser?.name ?: file.assignedRmCode
    val formattedTime = DateUtils.formatDateTime(now)

    val smsMessage = "[Alert] ATTENTION: Dear $rmName (${file.assignedRmCode}), your customer file $fileId ('${file.customerName}') was DELETED by ${currentUser.name} (${currentUser.role}). Timestamp: $formattedTime. Sales Suite."

    var smsStatus = "DELIVERED"
    if (context != null && rmMobile.isNotBlank()) {
      val sentHardware = SmsService.sendSms(context, rmMobile, smsMessage)
      smsStatus = if (sentHardware) "DELIVERED" else "SENT_IN_APP"
    }

    database.smsNotificationDao().insertSms(
      SmsNotificationEntity(
        recipientRmCode = file.assignedRmCode,
        recipientMobile = rmMobile,
        recipientName = rmName,
        triggeredByRole = currentUser.role,
        triggeredByCode = currentUser.rmCode,
        actionType = "DELETE",
        targetType = "CUSTOMER_FILE",
        fileId = fileId,
        customerName = file.customerName,
        messageText = smsMessage,
        sentTimestamp = now,
        status = smsStatus,
        isRead = false
      )
    )

    context?.let { ctx ->
      NotificationHelper.sendRmFileUpdateNotification(
        context = ctx,
        targetRmCode = file.assignedRmCode,
        ccNumber = file.ccNumber.ifBlank { fileId },
        customerName = file.customerName,
        changeDetails = "File DELETED by ${currentUser.name} (${currentUser.role})",
        updatedByRole = currentUser.role
      )
    }

    applicationScope.launch {
      try {
        com.example.fcm.FcmTokenManager.sendInstantPush(
          title = "File Deleted: ${file.customerName}",
          body = "File $fileId was deleted by ${currentUser.name} (${currentUser.role}).",
          targetType = "USER",
          targetValue = file.assignedRmCode,
          targetScreen = "CustomerList"
        )
      } catch (_: Exception) {}
    }

    updatePendingSyncCount()
    Result.success(Unit)
  }

  suspend fun restoreCustomerFile(fileId: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Only Admin or Mentor can restore deleted files."))
    }

    val file = database.customerFileDao().getFileById(fileId)
    val now = DateUtils.currentDhakaMillis()
    database.customerFileDao().restoreFile(fileId, currentUser.rmCode, now)

    // Remove from persistent deleted_file_ids setting so it pushes back to active sheet!
    val currentDel = database.appSettingDao().getSetting("deleted_file_ids")?.settingValue ?: ""
    val toRemove = setOf(fileId, file?.ccNumber ?: "").filter { it.isNotBlank() }
    val updatedDel = currentDel.split(",").map { it.trim() }.filter { it.isNotBlank() && it !in toRemove }.joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_file_ids", updatedDel, currentUser.rmCode, now)
    )

    if (file != null && (currentUser.role == "MENTOR" || currentUser.role == "ADMIN") && file.assignedRmCode != currentUser.rmCode) {
      val targetRmUser = database.userDao().getUser(file.assignedRmCode)
      val rmMobile = targetRmUser?.mobile ?: ""
      val rmName = targetRmUser?.name ?: file.assignedRmCode
      val formattedTime = DateUtils.formatDateTime(now)

      val smsMessage = "[Alert] Dear $rmName (${file.assignedRmCode}), your customer file $fileId ('${file.customerName}') was RESTORED by ${currentUser.role} (${currentUser.name.ifBlank { currentUser.rmCode }}). Timestamp: $formattedTime. Sales Suite."

      var smsStatus = "DELIVERED"
      if (context != null && rmMobile.isNotBlank()) {
        val sentHardware = SmsService.sendSms(context, rmMobile, smsMessage)
        smsStatus = if (sentHardware) "DELIVERED" else "SENT_IN_APP"
      }

      database.smsNotificationDao().insertSms(
        SmsNotificationEntity(
          recipientRmCode = file.assignedRmCode,
          recipientMobile = rmMobile,
          recipientName = rmName,
          triggeredByRole = currentUser.role,
          triggeredByCode = currentUser.rmCode,
          actionType = "RESTORE",
          targetType = "CUSTOMER_FILE",
          fileId = fileId,
          customerName = file.customerName,
          messageText = smsMessage,
          sentTimestamp = now,
          status = smsStatus,
          isRead = false
        )
      )
    }

    updatePendingSyncCount()
    Result.success(Unit)
  }

  suspend fun permanentDeleteCustomerFile(fileId: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Permanent deletion restricted strictly to Mentor role."))
    }

    val file = database.customerFileDao().getFileById(fileId)
    val now = DateUtils.currentDhakaMillis()
    database.customerFileDao().permanentDeleteFile(fileId)
    deletedFileIdsCache.add(fileId.lowercase())
    if (!file?.ccNumber.isNullOrBlank()) deletedFileIdsCache.add(file.ccNumber.lowercase())

    val currentDel = database.appSettingDao().getSetting("deleted_file_ids")?.settingValue ?: ""
    val toAdd = listOfNotNull(fileId, file?.ccNumber?.ifBlank { null }).joinToString(",")
    val updatedDel = if (currentDel.isBlank()) toAdd else "$currentDel,$toAdd"
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_file_ids", updatedDel, currentUser.rmCode, now)
    )

    // Immediately synchronize permanent deletion with Google Sheets
    syncFileDeletionToGoogleSheets(fileId, file?.ccNumber)

    if (file != null && file.assignedRmCode != currentUser.rmCode) {
      val targetRmUser = database.userDao().getUser(file.assignedRmCode)
      val rmMobile = targetRmUser?.mobile ?: ""
      val rmName = targetRmUser?.name ?: file.assignedRmCode
      val formattedTime = DateUtils.formatDateTime(now)

      val smsMessage = "[Alert] ATTENTION: Dear $rmName (${file.assignedRmCode}), customer file $fileId ('${file.customerName}') was PERMANENTLY REMOVED by Mentor (${currentUser.name.ifBlank { currentUser.rmCode }}). Timestamp: $formattedTime. Sales Suite."

      var smsStatus = "DELIVERED"
      if (context != null && rmMobile.isNotBlank()) {
        val sentHardware = SmsService.sendSms(context, rmMobile, smsMessage)
        smsStatus = if (sentHardware) "DELIVERED" else "SENT_IN_APP"
      }

      database.smsNotificationDao().insertSms(
        SmsNotificationEntity(
          recipientRmCode = file.assignedRmCode,
          recipientMobile = rmMobile,
          recipientName = rmName,
          triggeredByRole = currentUser.role,
          triggeredByCode = currentUser.rmCode,
          actionType = "PERMANENT_DELETE",
          targetType = "CUSTOMER_FILE",
          fileId = fileId,
          customerName = file.customerName,
          messageText = smsMessage,
          sentTimestamp = now,
          status = smsStatus,
          isRead = false
        )
      )
    }

    updatePendingSyncCount()
    Result.success(Unit)
  }

  // 2. Attachments
  fun getAttachmentsForFileFlow(fileId: String): Flow<List<FileAttachmentEntity>> {
    return database.fileAttachmentDao().getAttachmentsForFileFlow(fileId)
  }

  suspend fun addAttachment(
    fileId: String,
    category: String,
    fileName: String,
    fileType: String,
    fileSizeBytes: Long,
    fileUri: String,
    localFile: java.io.File? = null
  ): Result<FileAttachmentEntity> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    val attachmentId = "ATT-${SecurityUtils.generateUniqueId().take(8)}"
    val now = DateUtils.currentDhakaMillis()

    var finalFileUri = fileUri
    var finalStoragePath = if (localFile != null && localFile.exists()) localFile.absolutePath else "files/${currentUser.rmCode}/$fileId/$fileName"

    // If a physical file is provided, upload directly to Google Drive so ALL users on other devices can see it!
    val targetFile = localFile
      ?: (if (fileUri.isNotBlank() && !fileUri.startsWith("http")) java.io.File(fileUri) else null)
      ?: (if (finalStoragePath.isNotBlank() && !finalStoragePath.startsWith("http")) java.io.File(finalStoragePath) else null)
    if (targetFile != null && targetFile.exists() && targetFile.length() > 0) {
      try {
        val driveRes = uploadFileToGoogleDrive(targetFile, fileName, fileType)
        if (driveRes.isSuccess) {
          val driveUrl = driveRes.getOrNull()
          if (!driveUrl.isNullOrBlank()) {
            finalFileUri = driveUrl
            finalStoragePath = driveUrl
          }
        }
      } catch (_: Exception) {}
    }

    val attachment = FileAttachmentEntity(
      attachmentId = attachmentId,
      fileId = fileId,
      category = category,
      fileName = fileName,
      fileType = fileType,
      storagePath = finalStoragePath,
      fileUri = finalFileUri,
      fileSizeBytes = fileSizeBytes,
      uploadedBy = currentUser.rmCode,
      uploadedAt = now
    )

    database.fileAttachmentDao().insertAttachment(attachment)
    applicationScope.launch {
      val b64 = if (targetFile != null && targetFile.exists() && !finalFileUri.startsWith("http")) {
        com.example.util.AttachmentHelper.fileToBase64(targetFile)
      } else null
      syncAttachmentUpsertToGoogleSheets(attachment, b64)
    }
    Result.success(attachment)
  }

  suspend fun deleteAttachment(attachmentId: String, fileId: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    val existing = database.fileAttachmentDao().getAttachmentById(attachmentId)
    if (existing != null && existing.storagePath.isNotBlank()) {
      try {
        val f = java.io.File(existing.storagePath)
        if (f.exists()) f.delete()
      } catch (_: Exception) {}
    }

    database.fileAttachmentDao().deleteAttachment(attachmentId)
    database.fileAttachmentDao().deleteAttachment(attachmentId.uppercase())
    database.fileAttachmentDao().deleteAttachment(attachmentId.lowercase())

    val now = DateUtils.currentDhakaMillis()
    deletedAttachmentIdsCache.add(attachmentId)
    deletedAttachmentIdsCache.add(attachmentId.uppercase())
    deletedAttachmentIdsCache.add(attachmentId.lowercase())

    val currentDel = database.appSettingDao().getSetting("deleted_attachment_ids")?.settingValue ?: ""
    val updatedDel = (currentDel.split(",").map { it.trim() }.filter { it.isNotBlank() } + attachmentId + attachmentId.uppercase() + attachmentId.lowercase()).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_attachment_ids", updatedDel, currentUser.rmCode, now)
    )

    applicationScope.launch {
      syncAttachmentDeletionToGoogleSheets(attachmentId, fileId)
    }
    Result.success(Unit)
  }

  // 3. RM & Mentor Management (Admin / Mentor)
  fun getAllRmsFlow(): Flow<List<UserEntity>> {
    return database.userDao().getAllRmsFlow()
  }

  fun getAllOfficersFlow(): Flow<List<UserEntity>> {
    return database.userDao().getAllOfficersFlow()
  }

  fun getAllMentorsFlow(): Flow<List<UserEntity>> {
    return database.userDao().getAllMentorsFlow()
  }

  suspend fun createRm(
    rmCode: String,
    name: String,
    mobile: String,
    email: String,
    officeAddress: String,
    initialPassword: String,
    role: String = "RM"
  ): Result<UserEntity> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Only Admin or Mentor can assign new RM or Mentor accounts."))
    }

    val cleanRmCode = rmCode.trim().uppercase()
    val cleanRole = when {
      role.trim().equals("ADMIN", ignoreCase = true) -> "ADMIN"
      role.trim().equals("MENTOR", ignoreCase = true) -> "MENTOR"
      else -> "RM"
    }
    if (cleanRmCode.isBlank() || name.trim().isBlank()) {
      return@withContext Result.failure(Exception("RM Code and Name are mandatory."))
    }

    if (database.userDao().getUser(cleanRmCode) != null) {
      return@withContext Result.failure(Exception("Code '$cleanRmCode' is already assigned to an existing account."))
    }

    val effectivePassword = if (initialPassword.trim().isBlank()) SecurityUtils.generateTemporaryPassword() else initialPassword.trim()
    val now = DateUtils.currentDhakaMillis()
    val salt = SecurityUtils.generateSalt()
    val hash = SecurityUtils.hashPassword(effectivePassword, salt)

    val newUser = UserEntity(
      rmCode = cleanRmCode,
      name = name.trim(),
      role = cleanRole,
      passwordHash = hash,
      salt = salt,
      mobile = mobile.trim(),
      email = email.trim(),
      officeAddress = officeAddress.trim(),
      accountStatus = "ACTIVE",
      mustChangePassword = false,
      createdAt = now,
      authUid = "AUTH_${cleanRole}_$cleanRmCode"
    )

    database.userDao().insertUser(newUser)
    if (cleanRole == "RM") {
      database.rmTargetDao().insertOrUpdateTarget(
        RmTargetEntity(
          rmCode = cleanRmCode,
          creditCardTarget = 15,
          corporateCardTarget = 5,
          b2bTarget = 2,
          updatedAt = now
        )
      )
    }

    // Remove from deleted_rm_codes setting and in-memory cache in case previously deleted
    try {
      val currentDel = database.appSettingDao().getSetting("deleted_rm_codes")?.settingValue ?: ""
      if (currentDel.isNotBlank()) {
        val updatedDel = currentDel.split(",")
          .map { it.trim().uppercase() }
          .filter { it.isNotBlank() && it != cleanRmCode }
          .joinToString(",")
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_rm_codes", updatedDel, currentUser.rmCode, now)
        )
      }
      deletedRmCodesCache.remove(cleanRmCode)

      // Set password immunity window so background sync does not overwrite newly set password
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity("RM_PASS_UPDATED_AT_$cleanRmCode", now.toString(), currentUser.rmCode, now)
      )
    } catch (_: Exception) {}

    // Security Audit Log
    database.auditLogDao().insertLog(
      AuditLogEntity(
        logId = "LOG-${SecurityUtils.generateUniqueId().take(8)}",
        userId = currentUser.rmCode,
        role = currentUser.role,
        action = if (cleanRole == "MENTOR") "MENTOR_CREATE" else "RM_CREATE",
        details = "Assigned & created new $cleanRole account ${newUser.name} ($cleanRmCode) by ${currentUser.role} (${currentUser.name.ifBlank { currentUser.rmCode }})",
        timestamp = now,
        rmCode = cleanRmCode
      )
    )

    applicationScope.launch {
      syncRmPasswordToGoogleSheets(cleanRmCode, hash, salt)
    }

    Result.success(newUser)
  }

  suspend fun updateRm(
    rmCode: String,
    name: String,
    mobile: String,
    email: String,
    officeAddress: String,
    newPassword: String? = null,
    role: String? = null
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Access denied."))
    }

    val existing = database.userDao().getUser(rmCode)
      ?: return@withContext Result.failure(Exception("User not found."))

    val targetStatus = existing.accountStatus
    val targetRole = if (role != null && (role.equals("MENTOR", true) || role.equals("RM", true) || role.equals("ADMIN", true))) role.uppercase() else existing.role

    val updated = if (!newPassword.isNullOrBlank()) {
      val salt = SecurityUtils.generateSalt()
      val hash = SecurityUtils.hashPassword(newPassword.trim(), salt)
      existing.copy(
        name = name.trim(),
        mobile = mobile.trim(),
        email = email.trim(),
        officeAddress = officeAddress.trim(),
        role = targetRole,
        passwordHash = hash,
        salt = salt,
        mustChangePassword = false
      )
    } else {
      existing.copy(
        name = name.trim(),
        mobile = mobile.trim(),
        email = email.trim(),
        officeAddress = officeAddress.trim(),
        role = targetRole,
        accountStatus = targetStatus
      )
    }

    database.userDao().updateUser(updated)

    if (currentUser.role == "ADMIN") {
      context?.let { ctx ->
        NotificationHelper.sendNewRmApprovalNotification(ctx, name.trim(), rmCode)
      }
    }

    // Only the RM whose data was updated receives the notification with unique sound
    context?.let { ctx ->
      NotificationHelper.sendRmProfileUpdateNotification(
        context = ctx,
        targetRmCode = rmCode,
        rmName = name.trim(),
        updatedByRole = currentUser.role,
        details = "Profile details updated by ${currentUser.role}"
      )
    }

    // Send SMS to the RM whose data was updated
    val rmUpdateMobile = mobile.trim().ifBlank { existing.mobile }
    val now = DateUtils.currentDhakaMillis()
    val formattedTime = DateUtils.formatDateTime(now)
    val passNote = if (!newPassword.isNullOrBlank()) " Password was updated." else ""
    val smsMessage = "[Alert] Dear ${name.trim()} ($rmCode), your RM profile details were updated by ${currentUser.role} (${currentUser.name.ifBlank { currentUser.rmCode }}).$passNote Timestamp: $formattedTime. Sales Suite."

    var smsStatus = "DELIVERED"
    if (context != null && rmUpdateMobile.isNotBlank()) {
      val sentHardware = SmsService.sendSms(context, rmUpdateMobile, smsMessage)
      smsStatus = if (sentHardware) "DELIVERED" else "SENT_IN_APP"
    }

    database.smsNotificationDao().insertSms(
      SmsNotificationEntity(
        recipientRmCode = rmCode,
        recipientMobile = rmUpdateMobile,
        recipientName = name.trim(),
        triggeredByRole = currentUser.role,
        triggeredByCode = currentUser.rmCode,
        actionType = "PROFILE",
        targetType = "RM_PROFILE",
        fileId = null,
        customerName = null,
        messageText = smsMessage,
        sentTimestamp = now,
        status = smsStatus,
        isRead = false
      )
    )

    val uSalt = updated.salt
    val uHash = updated.passwordHash
    if (!newPassword.isNullOrBlank()) {
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity("RM_PASS_UPDATED_AT_${rmCode.trim().uppercase()}", now.toString(), currentUser.rmCode, now)
      )
    }
    applicationScope.launch {
      syncRmPasswordToGoogleSheets(rmCode, uHash, uSalt)
    }

    Result.success(Unit)
  }

  suspend fun approveRm(rmCode: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))
    if (currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Only Mentor can approve RM accounts."))
    }
    val existing = database.userDao().getUser(rmCode)
      ?: return@withContext Result.failure(Exception("RM not found."))
    database.userDao().updateStatus(rmCode, "ACTIVE")
    applicationScope.launch {
      syncRmPasswordToGoogleSheets(rmCode, existing.passwordHash, existing.salt)
    }

    // Notify approved RM that they can now log in
    context?.let { ctx ->
      NotificationHelper.sendRmProfileUpdateNotification(
        context = ctx,
        targetRmCode = rmCode,
        rmName = existing.name,
        updatedByRole = "Mentor",
        details = "Your RM account has been approved! You can now log in."
      )
    }

    Result.success(Unit)
  }

  suspend fun rejectRm(rmCode: String, reason: String = ""): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))
    if (currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Only Mentor can reject RM accounts."))
    }
    val existing = database.userDao().getUser(rmCode)
    database.userDao().updateStatus(rmCode, "INACTIVE")
    if (existing != null) {
      applicationScope.launch {
        syncRmPasswordToGoogleSheets(rmCode, existing.passwordHash, existing.salt)
      }
    }
    Result.success(Unit)
  }

  suspend fun syncRmPasswordToGoogleSheets(rmCode: String, passwordHash: String, salt: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val targetUser = database.userDao().getUser(rmCode.trim())
      val targetTarget = database.rmTargetDao().getTargetForRm(rmCode.trim())
      val payload = org.json.JSONObject().apply {
        put("action", "UPDATE_RM_PASSWORD")
        put("rmCode", rmCode.trim().uppercase())
        put("passwordHash", passwordHash)
        put("salt", salt)
        put("name", targetUser?.name ?: "")
        put("mobile", targetUser?.mobile ?: "")
        put("email", targetUser?.email ?: "")
        put("officeAddress", targetUser?.officeAddress ?: "")
        put("role", targetUser?.role ?: "RM")
        put("accountStatus", targetUser?.accountStatus ?: "ACTIVE")
        put("creditCardTarget", targetTarget?.creditCardTarget ?: 15)
        put("corporateCardTarget", targetTarget?.corporateCardTarget ?: 5)
        put("b2bTarget", targetTarget?.b2bTarget ?: 2)
        put("updatedAt", DateUtils.formatDateTime(DateUtils.currentDhakaMillis()))
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp ->
        resp.body?.string()
      }
    } catch (_: Exception) {}
  }

  suspend fun resetRmPassword(rmCode: String, newPassword: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))
    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Access denied."))
    }
    val existing = database.userDao().getUser(rmCode)
      ?: return@withContext Result.failure(Exception("RM not found."))
    val now = DateUtils.currentDhakaMillis()
    val salt = SecurityUtils.generateSalt()
    val hash = SecurityUtils.hashPassword(newPassword, salt)
    database.userDao().updatePassword(rmCode, hash, salt, mustChange = false)
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("RM_PASS_UPDATED_AT_${rmCode.trim().uppercase()}", now.toString(), currentUser.rmCode, now)
    )

    val formattedTime = DateUtils.formatDateTime(now)
    val editorName = currentUser.name.ifBlank { currentUser.rmCode }
    val smsMessage = "[Alert] Dear ${existing.name} ($rmCode), your RM password was reset by ${currentUser.role} ($editorName). New Temporary Password: $newPassword. Timestamp: $formattedTime."
    var smsStatus = "DELIVERED"
    if (context != null && existing.mobile.isNotBlank()) {
      val sent = SmsService.sendSms(context, existing.mobile, smsMessage)
      smsStatus = if (sent) "DELIVERED" else "SENT_IN_APP"
    }
    database.smsNotificationDao().insertSms(
      SmsNotificationEntity(
        recipientRmCode = rmCode,
        recipientMobile = existing.mobile,
        recipientName = existing.name,
        triggeredByRole = currentUser.role,
        triggeredByCode = currentUser.rmCode,
        actionType = "PROFILE",
        targetType = "RM_PROFILE",
        fileId = null,
        customerName = null,
        messageText = smsMessage,
        sentTimestamp = now,
        status = smsStatus,
        isRead = false
      )
    )

    applicationScope.launch {
      syncRmPasswordToGoogleSheets(rmCode, hash, salt)
    }
    Result.success(Unit)
  }

  suspend fun saveUniversalChecklistSettings(
    headerTemplate: String,
    regardsTemplate: String,
    corporateDocsJson: String = "",
    enhancementDocsJson: String = ""
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized. Please log in first."))
    val now = DateUtils.currentDhakaMillis()
    // 1st column: "Checklist Header", 2nd column: header text
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("Checklist Header", headerTemplate, currentUser.rmCode, now)
    )
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("CHECKLIST_HEADER_TEMPLATE", headerTemplate, currentUser.rmCode, now)
    )
    // 1st column: "Checklist Footer", 2nd column: footer text
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("Checklist Footer", regardsTemplate, currentUser.rmCode, now)
    )
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("CHECKLIST_REGARDS_TEMPLATE", regardsTemplate, currentUser.rmCode, now)
    )
    if (corporateDocsJson.isNotBlank()) {
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity("CHECKLIST_CORP_DOCS", corporateDocsJson, currentUser.rmCode, now)
      )
    }
    if (enhancementDocsJson.isNotBlank()) {
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity("CHECKLIST_ENHANCE_DOCS", enhancementDocsJson, currentUser.rmCode, now)
      )
    }
    applicationScope.launch {
      syncSettingUpsertToGoogleSheets("Checklist Header", headerTemplate)
      syncSettingUpsertToGoogleSheets("CHECKLIST_HEADER_TEMPLATE", headerTemplate)
      syncSettingUpsertToGoogleSheets("Checklist Footer", regardsTemplate)
      syncSettingUpsertToGoogleSheets("CHECKLIST_REGARDS_TEMPLATE", regardsTemplate)
      if (corporateDocsJson.isNotBlank()) syncSettingUpsertToGoogleSheets("CHECKLIST_CORP_DOCS", corporateDocsJson)
      if (enhancementDocsJson.isNotBlank()) syncSettingUpsertToGoogleSheets("CHECKLIST_ENHANCE_DOCS", enhancementDocsJson)
    }
    Result.success(Unit)
  }

  suspend fun savePresetRow(presetName: String, itemsText: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized. Please log in first."))
    val cleanName = presetName.trim()
    if (cleanName.isBlank()) return@withContext Result.failure(Exception("Preset name cannot be blank."))
    val now = DateUtils.currentDhakaMillis()

    // 1st column: cleanName (e.g. Preset Name), 2nd column: itemsText
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity(cleanName, itemsText.trim(), currentUser.rmCode, now)
    )
    val keySuffix = cleanName.replace(" ", "_").replace("(", "").replace(")", "").replace("/", "_").uppercase()
    val customKey = "CHECKLIST_CUSTOM_" + keySuffix
    val legacyKey = "CHECKLIST_PRESET_" + keySuffix
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity(customKey, itemsText.trim(), currentUser.rmCode, now)
    )
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity(legacyKey, itemsText.trim(), currentUser.rmCode, now)
    )

    // Un-tombstone if was previously deleted
    val currentDel = database.appSettingDao().getSetting("deleted_preset_keys")?.settingValue ?: ""
    if (currentDel.isNotBlank()) {
      val updatedDel = currentDel.split(",").map { it.trim() }.filter {
        it.isNotBlank() && !it.equals(cleanName, true) && !it.equals(customKey, true) && !it.equals(legacyKey, true)
      }.joinToString(",")
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity("deleted_preset_keys", updatedDel, currentUser.rmCode, now)
      )
    }
    deletedPresetKeysCache.remove(cleanName.uppercase())
    deletedPresetKeysCache.remove(customKey.uppercase())
    deletedPresetKeysCache.remove(legacyKey.uppercase())

    val existingCustom = database.appSettingDao().getSetting("CHECKLIST_CUSTOM_PRESETS_LIST")?.settingValue ?: ""
    val customList = try {
      val arr = org.json.JSONArray(existingCustom)
      (0 until arr.length()).map { arr.getString(it).trim() }
    } catch (_: Exception) {
      existingCustom.split(",").map { it.trim() }
    }.filter { it.isNotBlank() }
    val updatedList = (customList + cleanName).distinct()
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("CHECKLIST_CUSTOM_PRESETS_LIST", org.json.JSONArray(updatedList).toString(), currentUser.rmCode, now)
    )
    applicationScope.launch {
      syncSettingUpsertToGoogleSheets(cleanName, itemsText.trim())
      syncSettingUpsertToGoogleSheets(legacyKey, itemsText.trim())
      syncSettingUpsertToGoogleSheets("CHECKLIST_CUSTOM_PRESETS_LIST", org.json.JSONArray(updatedList).toString())
    }
    Result.success(Unit)
  }

  suspend fun deletePresetRow(presetName: String, presetKey: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized. Please log in first."))
    val cleanName = presetName.trim()
    val cleanKey = presetKey.trim().uppercase()
    val keySuffix = cleanName.replace(" ", "_").replace("(", "").replace(")", "").replace("/", "_").uppercase()
    val legacyKey = "CHECKLIST_PRESET_" + keySuffix
    val customKey = "CHECKLIST_CUSTOM_" + keySuffix

    database.appSettingDao().deleteSetting(cleanName)
    database.appSettingDao().deleteSetting(cleanKey)
    database.appSettingDao().deleteSetting(legacyKey)
    database.appSettingDao().deleteSetting(customKey)

    val currentCustom = database.appSettingDao().getSetting("CHECKLIST_CUSTOM_PRESETS_LIST")?.settingValue ?: ""
    val customList = if (currentCustom.startsWith("[")) {
      try {
        val arr = org.json.JSONArray(currentCustom)
        (0 until arr.length()).map { arr.getString(it).trim().trim('"', '[', ']') }
      } catch (_: Exception) {
        currentCustom.split(",").map { it.trim().trim('"', '[', ']') }
      }
    } else {
      currentCustom.split(",").map { it.trim().trim('"', '[', ']') }
    }.filter { it.isNotBlank() }

    val updatedCustomList = customList.filter { item ->
      !item.equals(cleanName, true) && !item.equals(cleanKey, true) &&
      !item.equals(legacyKey, true) && !item.equals(customKey, true) &&
      !item.replace(" ", "_").equals(keySuffix, true)
    }
    val updatedCustomJson = org.json.JSONArray(updatedCustomList.distinct()).toString()
    val now = DateUtils.currentDhakaMillis()
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("CHECKLIST_CUSTOM_PRESETS_LIST", updatedCustomJson, currentUser.rmCode, now)
    )

    val currentDel = database.appSettingDao().getSetting("deleted_preset_keys")?.settingValue ?: ""
    val toAdd = listOf(cleanName, cleanKey, legacyKey, customKey, keySuffix).filter { it.isNotBlank() }
    val updatedDel = (currentDel.split(",").map { it.trim() }.filter { it.isNotBlank() } + toAdd).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_preset_keys", updatedDel, currentUser.rmCode, now)
    )
    toAdd.forEach {
      deletedPresetKeysCache.add(it)
      deletedPresetKeysCache.add(it.uppercase())
    }

    // Clean from CHECKLIST_PRESETS_VISIBILITY
    val currentVis = database.appSettingDao().getSetting("CHECKLIST_PRESETS_VISIBILITY")?.settingValue ?: ""
    var updatedVisJson: String? = null
    if (currentVis.startsWith("{")) {
      try {
        val vJson = org.json.JSONObject(currentVis)
        toAdd.forEach {
          vJson.remove(it)
          vJson.remove(it.uppercase())
        }
        updatedVisJson = vJson.toString()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("CHECKLIST_PRESETS_VISIBILITY", updatedVisJson, currentUser.rmCode, now)
        )
      } catch (_: Exception) {}
    }

    applicationScope.launch {
      syncSettingUpsertToGoogleSheets("CHECKLIST_CUSTOM_PRESETS_LIST", updatedCustomJson)
      syncSettingUpsertToGoogleSheets("deleted_preset_keys", updatedDel)
      if (updatedVisJson != null) {
        syncSettingUpsertToGoogleSheets("CHECKLIST_PRESETS_VISIBILITY", updatedVisJson)
      }
      syncPresetDeletionToGoogleSheets(cleanName, cleanKey)
      syncPresetDeletionToGoogleSheets(legacyKey, customKey)
    }
    Result.success(Unit)
  }

  fun getAppCustomNameFlow(): Flow<String> {
    return database.appSettingDao().getAllSettingsFlow().map { settings ->
      settings.find {
        it.settingKey == "app_custom_name" || it.settingKey.equals("App Name", ignoreCase = true) || it.settingKey.equals("app_name", ignoreCase = true)
      }?.settingValue?.ifBlank { null } ?: "RM File Management Suite"
    }
  }

  suspend fun setAppCustomName(name: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))
    if (currentUser.role != "MENTOR" && currentUser.role != "ADMIN") {
      return@withContext Result.failure(Exception("Only Admin or Mentor can configure the universal app name."))
    }
    val cleanName = name.trim().ifBlank { "RM File Management Suite" }
    val now = DateUtils.currentDhakaMillis()
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("app_custom_name", cleanName, currentUser.rmCode, now)
    )
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("App Name", cleanName, currentUser.rmCode, now)
    )
    applicationScope.launch {
      syncSettingUpsertToGoogleSheets("app_custom_name", cleanName)
      syncSettingUpsertToGoogleSheets("App Name", cleanName)
    }
    Result.success(Unit)
  }

  suspend fun setRmStatus(rmCode: String, newStatus: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Access denied."))
    }

    val user = database.userDao().getUser(rmCode)
    val now = DateUtils.currentDhakaMillis()
    val formattedTime = DateUtils.formatDateTime(now)
    val editorName = currentUser.name.ifBlank { currentUser.rmCode }
    val smsMessage = "[Alert] Dear ${user?.name ?: rmCode} ($rmCode), your RM account status was changed to '$newStatus' by ${currentUser.role} ($editorName). Timestamp: $formattedTime."
    var smsStatus = "DELIVERED"
    if (context != null && user != null && user.mobile.isNotBlank()) {
      val sent = SmsService.sendSms(context, user.mobile, smsMessage)
      smsStatus = if (sent) "DELIVERED" else "SENT_IN_APP"
    }
    database.smsNotificationDao().insertSms(
      SmsNotificationEntity(
        recipientRmCode = rmCode,
        recipientMobile = user?.mobile ?: "",
        recipientName = user?.name ?: rmCode,
        triggeredByRole = currentUser.role,
        triggeredByCode = currentUser.rmCode,
        actionType = "PROFILE",
        targetType = "RM_PROFILE",
        fileId = null,
        customerName = null,
        messageText = smsMessage,
        sentTimestamp = now,
        status = smsStatus,
        isRead = false
      )
    )

    database.userDao().updateStatus(rmCode, newStatus)
    val updatedUser = database.userDao().getUser(rmCode)
    if (updatedUser != null) {
      applicationScope.launch {
        syncRmPasswordToGoogleSheets(rmCode, updatedUser.passwordHash, updatedUser.salt)
      }
    }
    Result.success(Unit)
  }

  suspend fun deleteRmProfile(rmCode: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Only Admin or Mentor can delete RM profiles."))
    }

    val user = database.userDao().getUser(rmCode)
      ?: return@withContext Result.failure(Exception("RM $rmCode not found."))

    val now = DateUtils.currentDhakaMillis()
    // Remove user and target records from local database
    database.userDao().deleteUser(rmCode)
    database.rmTargetDao().deleteTargetForRm(rmCode)

    // Store in persistent deleted_rm_codes setting
    val currentDel = database.appSettingDao().getSetting("deleted_rm_codes")?.settingValue ?: ""
    val updatedDel = if (currentDel.isBlank()) rmCode else "$currentDel,$rmCode"
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_rm_codes", updatedDel, currentUser.rmCode, now)
    )

    // Security Audit Log
    database.auditLogDao().insertLog(
      AuditLogEntity(
        logId = "LOG-${SecurityUtils.generateUniqueId().take(8)}",
        userId = currentUser.rmCode,
        role = currentUser.role,
        action = "DELETE_RM_PROFILE",
        details = "Deleted RM Profile ${user.name} ($rmCode) by ${currentUser.role} (${currentUser.rmCode})",
        timestamp = now,
        rmCode = rmCode
      )
    )

    deletedRmCodesCache.add(rmCode.uppercase())

    // Synchronize RM deletion with Google Sheets
    applicationScope.launch {
      syncRmDeletionToGoogleSheets(rmCode)
    }

    Result.success(Unit)
  }

  suspend fun syncRmDeletionToGoogleSheets(rmCode: String): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val payload = JSONObject().apply {
        put("action", "DELETE_RM")
        put("rmCode", rmCode)
        put("deletedRmCodes", org.json.JSONArray().apply { put(rmCode) })
        put("spreadsheetId", currentStatus.spreadsheetId)
        put("secretKey", currentStatus.syncSecretKey)
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().close()
    } catch (_: Exception) {}
  }

  suspend fun reassignCustomerFileRm(fileId: String, newRmCode: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Only Admin or Mentor can change RM assignment."))
    }

    val file = database.customerFileDao().getFileByAnyId(fileId)
      ?: return@withContext Result.failure(Exception("Customer file not found."))

    val oldRmCode = file.assignedRmCode
    if (oldRmCode.equals(newRmCode, ignoreCase = true)) {
      return@withContext Result.success(Unit)
    }

    val targetRmUser = database.userDao().getUser(newRmCode)
    val oldRmUser = database.userDao().getUser(oldRmCode)

    val now = DateUtils.currentDhakaMillis()
    val updated = file.copy(
      assignedRmCode = newRmCode.trim().uppercase(),
      updatedAt = now,
      updatedBy = "${currentUser.role}_${currentUser.rmCode}",
      isSynced = false
    )
    database.customerFileDao().updateFile(updated)

    // Security Audit Log
    database.auditLogDao().insertLog(
      AuditLogEntity(
        logId = "LOG-${SecurityUtils.generateUniqueId().take(8)}",
        userId = currentUser.rmCode,
        role = currentUser.role,
        action = "REASSIGN_RM",
        fileId = file.fileId,
        details = "Reassigned file ${file.fileId} ('${file.customerName}') from RM $oldRmCode to RM $newRmCode by ${currentUser.role}",
        timestamp = now,
        rmCode = newRmCode
      )
    )

    // Send SMS alerts to BOTH new RM and old RM
    val formattedTime = DateUtils.formatDateTime(now)

    // 1. Alert New RM
    val newRmName = targetRmUser?.name ?: newRmCode
    val newRmMobile = targetRmUser?.mobile ?: ""
    val msgForNewRm = "[Alert] Dear $newRmName ($newRmCode), customer file ${file.fileId} ('${file.customerName}') has been REASSIGNED to you by ${currentUser.role} (${currentUser.name.ifBlank { currentUser.rmCode }}). Please follow up. Timestamp: $formattedTime."

    var newSmsStatus = "DELIVERED"
    if (context != null && newRmMobile.isNotBlank()) {
      val sent = SmsService.sendSms(context, newRmMobile, msgForNewRm)
      newSmsStatus = if (sent) "DELIVERED" else "SENT_IN_APP"
    }

    database.smsNotificationDao().insertSms(
      SmsNotificationEntity(
        recipientRmCode = newRmCode,
        recipientMobile = newRmMobile,
        recipientName = newRmName,
        triggeredByRole = currentUser.role,
        triggeredByCode = currentUser.rmCode,
        actionType = "TRANSFER",
        targetType = "CUSTOMER_FILE",
        fileId = file.fileId,
        customerName = file.customerName,
        messageText = msgForNewRm,
        sentTimestamp = now,
        status = newSmsStatus,
        isRead = false
      )
    )

    // 2. Alert Old RM
    val oldRmName = oldRmUser?.name ?: oldRmCode
    val oldRmMobile = oldRmUser?.mobile ?: ""
    val msgForOldRm = "[Alert] Notice: Dear $oldRmName ($oldRmCode), customer file ${file.fileId} ('${file.customerName}') previously assigned to you was reassigned to RM $newRmCode by ${currentUser.role}. Timestamp: $formattedTime."

    var oldSmsStatus = "DELIVERED"
    if (context != null && oldRmMobile.isNotBlank()) {
      val sent = SmsService.sendSms(context, oldRmMobile, msgForOldRm)
      oldSmsStatus = if (sent) "DELIVERED" else "SENT_IN_APP"
    }

    database.smsNotificationDao().insertSms(
      SmsNotificationEntity(
        recipientRmCode = oldRmCode,
        recipientMobile = oldRmMobile,
        recipientName = oldRmName,
        triggeredByRole = currentUser.role,
        triggeredByCode = currentUser.rmCode,
        actionType = "TRANSFER",
        targetType = "CUSTOMER_FILE",
        fileId = file.fileId,
        customerName = file.customerName,
        messageText = msgForOldRm,
        sentTimestamp = now,
        status = oldSmsStatus,
        isRead = false
      )
    )

    updatePendingSyncCount()
    applicationScope.launch {
      try {
        syncCustomerFileUpsertToGoogleSheets(updated)
      } catch (_: Exception) {}
    }

    Result.success(Unit)
  }

  // 4. Audit Logs
  fun getAuditLogsFlow(): Flow<List<AuditLogEntity>> {
    val currentUser = authRepository.currentUser.value ?: return emptyFlow()
    return if (currentUser.role == "RM") {
      database.auditLogDao().getLogsForRmFlow(currentUser.rmCode)
    } else {
      database.auditLogDao().getAllLogsFlow()
    }
  }

  // 5. Settings
  fun getAppSettingsFlow(): Flow<List<AppSettingEntity>> {
    return database.appSettingDao().getAllSettingsFlow()
  }

  suspend fun updateAppSetting(key: String, value: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Access denied: settings can only be altered by Admin or Mentor."))
    }

    val setting = AppSettingEntity(
      settingKey = key,
      settingValue = value,
      updatedBy = currentUser.rmCode,
      updatedAt = DateUtils.currentDhakaMillis()
    )
    database.appSettingDao().insertOrUpdateSetting(setting)
    if (key.equals("APP_ACTIVE_THEME", true) ||
        key.equals("UI_FONT_STYLE", true) ||
        key.equals("UI_FONT_COLOR", true) ||
        key.equals("UI_TEXT_SCALE", true)) {
      val prefKey = if (key.equals("APP_ACTIVE_THEME", true)) "app_active_theme" else key.lowercase()
      try {
        context?.getSharedPreferences("theme_prefs", Context.MODE_PRIVATE)
          ?.edit()?.putString(prefKey, value)?.apply()
      } catch (_: Exception) {}
    }
    applicationScope.launch {
      syncSettingUpsertToGoogleSheets(key, value)
      try {
        val friendlyTitle = when (key) {
          "PRODUCT_TYPES" -> "Product Types Updated"
          "PENDING_DOCS_LIST" -> "Pending Documents List Updated"
          "FILE_STATUSES_LIST" -> "Application Status Categories Updated"
          "TARGET_CRITERIA_LIST" -> "Target Criteria Updated"
          else -> "App Settings Updated: $key"
        }
        com.example.fcm.FcmTokenManager.sendInstantPush(
          title = friendlyTitle,
          body = "Updated by ${currentUser.name} (${currentUser.role}). Changes applied universally.",
          targetType = "ALL",
          targetScreen = "AppSettings"
        )
      } catch (_: Exception) {}
    }
    Result.success(Unit)
  }

  suspend fun deleteSetting(key: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Access denied: settings can only be deleted by Admin or Mentor."))
    }

    database.appSettingDao().deleteSetting(key)
    deletedPresetKeysCache.add(key)
    deletedPresetKeysCache.add(key.uppercase())
    val curDel = database.appSettingDao().getSetting("deleted_preset_keys")?.settingValue ?: ""
    val updatedDel = if (curDel.isBlank()) key else "$curDel,$key"
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_preset_keys", updatedDel, currentUser.rmCode, DateUtils.currentDhakaMillis())
    )
    syncSettingDeletionToGoogleSheets(key)
    Result.success(Unit)
  }

  // 6. Google Sheets Synchronization
  fun getSyncStatusFlow(): Flow<SyncStatusEntity?> {
    return database.appSettingDao().getSyncStatusFlow()
  }

  private suspend fun updatePendingSyncCount() {
    val unsynced = database.customerFileDao().getUnsyncedFiles().size
    val current = database.appSettingDao().getSyncStatus() ?: SyncStatusEntity()
    database.appSettingDao().insertOrUpdateSyncStatus(current.copy(pendingRecordsCount = unsynced))
  }

  suspend fun setGoogleSheetUrl(urlOrId: String): Result<String> = withContext(Dispatchers.IO) {
    val clean = urlOrId.trim()
    val match = Regex("/spreadsheets/d/([a-zA-Z0-9-_]+)").find(clean)
    val extractedId = match?.groupValues?.get(1) ?: clean

    val current = database.appSettingDao().getSyncStatus() ?: SyncStatusEntity()
    val updated = current.copy(
      spreadsheetId = extractedId,
      lastSyncMessage = "Linked to Google Sheet ($extractedId). Real-time auto-sync active."
    )
    database.appSettingDao().insertOrUpdateSyncStatus(updated)
    applicationScope.launch { pullDataFromGoogleSheets() }
    Result.success(extractedId)
  }

  suspend fun updateAppsScriptConfig(url: String, secretKey: String): Result<Unit> = withContext(Dispatchers.IO) {
    val current = database.appSettingDao().getSyncStatus() ?: SyncStatusEntity()
    val updated = current.copy(
      appsScriptUrl = url.trim(),
      syncSecretKey = secretKey.trim()
    )
    database.appSettingDao().insertOrUpdateSyncStatus(updated)
    Result.success(Unit)
  }

  // -------------------------------------------------------------
  // File & Application Statuses Management (Admin customizable, visible to all RMs)
  // -------------------------------------------------------------
  fun getFileStatusOptionsFlow(): Flow<List<String>> {
    return database.appSettingDao().getSettingFlow("FILE_STATUSES_LIST").map { setting: AppSettingEntity? ->
      val raw = setting?.settingValue
      if (!raw.isNullOrBlank()) {
        raw.split(",").map { it.trim() }.filter { it.isNotBlank() }
      } else {
        listOf("Collected", "Submitted", "Analyst Receive", "Approved", "Declined", "Query", "Return to Source", "Condition", "STC")
      }
    }
  }

  suspend fun getFileStatusOptions(): List<String> = withContext(Dispatchers.IO) {
    val setting = database.appSettingDao().getSetting("FILE_STATUSES_LIST")
    val raw = setting?.settingValue
    if (!raw.isNullOrBlank()) {
      raw.split(",").map { it.trim() }.filter { it.isNotBlank() }
    } else {
      listOf("Collected", "Submitted", "Analyst Receive", "Approved", "Declined", "Query", "Return to Source", "Condition", "STC")
    }
  }

  suspend fun updateFileStatusOptions(newStatuses: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    if (currentUser?.role != "ADMIN") {
      return@withContext Result.failure(Exception("Only Central Administrators can modify application status categories."))
    }
    val clean = newStatuses.split(",")
      .map { it.trim() }
      .filter { it.isNotBlank() }
      .joinToString(", ")
    val now = DateUtils.currentDhakaMillis()
    val finalVal = clean.ifBlank {
      "Collected, Submitted, Analyst Receive, Approved, Declined, Query, Return to Source, Condition, STC"
    }
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity(
        settingKey = "FILE_STATUSES_LIST",
        settingValue = finalVal,
        updatedBy = currentUser.rmCode,
        updatedAt = now
      )
    )
    applicationScope.launch {
      syncSettingUpsertToGoogleSheets("FILE_STATUSES_LIST", finalVal)
      try {
        com.example.fcm.FcmTokenManager.sendInstantPush(
          title = "Application Statuses Updated",
          body = "Status categories updated universally by ${currentUser.name} (${currentUser.role}).",
          targetType = "ALL",
          targetScreen = "AppSettings"
        )
      } catch (_: Exception) {}
    }
    Result.success(Unit)
  }

  // -------------------------------------------------------------
  // Target Criteria Management (Admin add/delete, visible to all RMs)
  // -------------------------------------------------------------
  fun getTargetCriteriaOptionsFlow(): Flow<List<String>> {
    return database.appSettingDao().getSettingFlow("TARGET_CRITERIA_LIST").map { setting: AppSettingEntity? ->
      val raw = setting?.settingValue
      if (!raw.isNullOrBlank()) {
        val list = raw.split(",").map { it.trim() }.filter { it.isNotBlank() }
        if (list.isEmpty()) listOf("Credit Card", "Corporate Card", "B2B") else list
      } else {
        listOf("Credit Card", "Corporate Card", "B2B")
      }
    }
  }

  suspend fun getTargetCriteriaOptions(): List<String> = withContext(Dispatchers.IO) {
    val setting = database.appSettingDao().getSetting("TARGET_CRITERIA_LIST")
    val raw = setting?.settingValue
    if (!raw.isNullOrBlank()) {
      val list = raw.split(",").map { it.trim() }.filter { it.isNotBlank() }
      if (list.isEmpty()) listOf("Credit Card", "Corporate Card", "B2B") else list
    } else {
      listOf("Credit Card", "Corporate Card", "B2B")
    }
  }

  suspend fun addTargetCriterion(newCriterion: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    if (currentUser?.role != "ADMIN" && currentUser?.role != "MENTOR") {
      return@withContext Result.failure(Exception("Only Administrator or Mentor can add target criteria."))
    }
    val clean = newCriterion.trim()
    if (clean.isBlank()) return@withContext Result.failure(Exception("Criterion name cannot be blank."))
    val current = getTargetCriteriaOptions().toMutableList()
    if (!current.any { it.equals(clean, ignoreCase = true) }) {
      current.add(clean)
      val joined = current.joinToString(", ")
      val now = DateUtils.currentDhakaMillis()
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity(
          settingKey = "TARGET_CRITERIA_LIST",
          settingValue = joined,
          updatedBy = currentUser.rmCode,
          updatedAt = now
        )
      )
      applicationScope.launch { syncSettingUpsertToGoogleSheets("TARGET_CRITERIA_LIST", joined) }
    }
    Result.success(Unit)
  }

  suspend fun deleteTargetCriterion(criterion: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    if (currentUser?.role != "ADMIN" && currentUser?.role != "MENTOR") {
      return@withContext Result.failure(Exception("Only Administrator or Mentor can delete target criteria."))
    }
    val current = getTargetCriteriaOptions().toMutableList()
    val removed = current.removeAll { it.equals(criterion.trim(), ignoreCase = true) }
    if (removed) {
      val joined = if (current.isEmpty()) "Credit Card, Corporate Card, B2B" else current.joinToString(", ")
      val now = DateUtils.currentDhakaMillis()
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity(
          settingKey = "TARGET_CRITERIA_LIST",
          settingValue = joined,
          updatedBy = currentUser.rmCode,
          updatedAt = now
        )
      )
      applicationScope.launch { syncSettingUpsertToGoogleSheets("TARGET_CRITERIA_LIST", joined) }
    }
    Result.success(Unit)
  }

  fun getRmCustomTargetsFlow(rmCode: String, quarter: String? = null): Flow<Map<String, Int>> {
    val cleanRm = rmCode.trim().uppercase()
    val normQuarter = quarter?.trim()?.uppercase()
    val baseKey = "RM_CUSTOM_TARGETS_$cleanRm"
    val allQuartersKey = "RM_CUSTOM_TARGETS_ALL_QUARTERS_$cleanRm"

    return combine(
      database.appSettingDao().getSettingFlow(allQuartersKey),
      database.appSettingDao().getSettingFlow(if (normQuarter.isNullOrBlank() || normQuarter == "ALL") baseKey else "${baseKey}_$normQuarter")
    ) { allSetting: AppSettingEntity?, specificSetting: AppSettingEntity? ->
      if (!normQuarter.isNullOrBlank() && normQuarter != "ALL" && !allSetting?.settingValue.isNullOrBlank()) {
        try {
          val obj = org.json.JSONObject(allSetting!!.settingValue)
          val qObj = obj.optJSONObject(normQuarter)
          if (qObj != null) {
            val map = mutableMapOf<String, Int>()
            val keys = qObj.keys()
            while (keys.hasNext()) {
              val k = keys.next()
              val norm = normalizeCriteria(k)
              val v = qObj.optInt(k, 0)
              val cur = map[norm] ?: 0
              map[norm] = if (v > 0) v else cur
            }
            return@combine map
          }
        } catch (_: Exception) {}
      }

      val raw = specificSetting?.settingValue
      if (!raw.isNullOrBlank()) {
        parseTargetsJsonMap(raw)
      } else {
        emptyMap()
      }
    }
  }

  fun getRmAllQuarterCustomTargetsFlow(rmCode: String): Flow<Map<String, Map<String, Int>>> {
    val cleanRm = rmCode.trim().uppercase()
    val baseKey = "RM_CUSTOM_TARGETS_$cleanRm"
    val allQuartersKey = "RM_CUSTOM_TARGETS_ALL_QUARTERS_$cleanRm"

    return combine(
      listOf(
        database.appSettingDao().getSettingFlow(allQuartersKey),
        database.appSettingDao().getSettingFlow("${baseKey}_Q1"),
        database.appSettingDao().getSettingFlow("${baseKey}_Q2"),
        database.appSettingDao().getSettingFlow("${baseKey}_Q3"),
        database.appSettingDao().getSettingFlow("${baseKey}_Q4"),
        database.appSettingDao().getSettingFlow(baseKey)
      )
    ) { array: Array<AppSettingEntity?> ->
      val allSetting = array[0]
      val q1Setting = array[1]
      val q2Setting = array[2]
      val q3Setting = array[3]
      val q4Setting = array[4]
      val baseSetting = array[5]

      val res = mutableMapOf<String, MutableMap<String, Int>>()
      listOf("Q1", "Q2", "Q3", "Q4", "ALL").forEach { q -> res[q] = mutableMapOf() }

      val allRaw = allSetting?.settingValue
      if (!allRaw.isNullOrBlank()) {
        try {
          val obj = org.json.JSONObject(allRaw)
          val keys = obj.keys()
          while (keys.hasNext()) {
            val qKey = keys.next().uppercase()
            val innerObj = obj.optJSONObject(qKey)
            if (innerObj != null) {
              val map = mutableMapOf<String, Int>()
              val iKeys = innerObj.keys()
              while (iKeys.hasNext()) {
                val k = iKeys.next()
                val norm = normalizeCriteria(k)
                val v = innerObj.optInt(k, 0)
                val cur = map[norm] ?: 0
                map[norm] = if (v > 0) v else cur
              }
              res[qKey] = map
            }
          }
        } catch (_: Exception) {}
      }

      val baseMap = parseTargetsJsonMap(baseSetting?.settingValue ?: "")
      listOf("Q1", "Q2", "Q3", "Q4", "ALL").forEach { q ->
        val specificRaw = when (q) {
          "Q1" -> q1Setting?.settingValue
          "Q2" -> q2Setting?.settingValue
          "Q3" -> q3Setting?.settingValue
          "Q4" -> q4Setting?.settingValue
          else -> baseSetting?.settingValue
        }
        val specificMap = if (!specificRaw.isNullOrBlank()) parseTargetsJsonMap(specificRaw) else if (q == "ALL") baseMap else emptyMap()
        val curMap = (res[q] ?: mutableMapOf()).toMutableMap()
        specificMap.forEach { (crit, v) ->
          val normCrit = normalizeCriteria(crit)
          val existingKey = curMap.keys.firstOrNull { it.trim().equals(normCrit, ignoreCase = true) }
          if (existingKey == null) {
            curMap[normCrit] = v
          } else if ((curMap[existingKey] ?: 0) == 0 && v > 0) {
            curMap[existingKey] = v
          }
        }
        res[q] = curMap
      }
      // Calculate ALL as exact sum of Q1 + Q2 + Q3 + Q4 for each criterion
      val allMap = (res["ALL"] ?: mutableMapOf()).toMutableMap()
      val allKeys = res.values.flatMap { it.keys }.map { normalizeCriteria(it) }.distinctBy { it.lowercase() }
      allKeys.forEach { crit ->
        val sumQ = (res["Q1"]?.entries?.firstOrNull { it.key.trim().equals(crit, ignoreCase = true) }?.value ?: 0) +
          (res["Q2"]?.entries?.firstOrNull { it.key.trim().equals(crit, ignoreCase = true) }?.value ?: 0) +
          (res["Q3"]?.entries?.firstOrNull { it.key.trim().equals(crit, ignoreCase = true) }?.value ?: 0) +
          (res["Q4"]?.entries?.firstOrNull { it.key.trim().equals(crit, ignoreCase = true) }?.value ?: 0)
        val existingAllKey = allMap.keys.firstOrNull { it.trim().equals(crit, ignoreCase = true) }
        if (sumQ > 0 || existingAllKey == null) {
          allMap[existingAllKey ?: crit] = sumQ
        }
      }
      res["ALL"] = allMap
      res.mapValues { it.value.toMap() }
    }
  }

  private fun parseTargetsJsonMap(raw: String): Map<String, Int> {
    return try {
      val obj = org.json.JSONObject(raw)
      val map = mutableMapOf<String, Int>()
      val keys = obj.keys()
      while (keys.hasNext()) {
        val k = keys.next()
        val norm = normalizeCriteria(k)
        val v = obj.optInt(k, 0)
        val cur = map[norm] ?: 0
        map[norm] = if (v > 0) v else cur
      }
      map
    } catch (_: Exception) {
      emptyMap()
    }
  }

  suspend fun saveRmCustomTargets(rmCode: String, targets: Map<String, Int>, quarter: String? = null) = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val normalizedTargets = mutableMapOf<String, Int>()
    targets.forEach { (k, v) ->
      val norm = normalizeCriteria(k)
      val cur = normalizedTargets[norm] ?: 0
      normalizedTargets[norm] = if (v > 0) v else cur
    }
    val json = org.json.JSONObject(normalizedTargets).toString()
    val now = DateUtils.currentDhakaMillis()
    val cleanRm = rmCode.trim().uppercase()
    val normQuarter = quarter?.trim()?.uppercase()
    val baseKey = "RM_CUSTOM_TARGETS_$cleanRm"
    val allQuartersKey = "RM_CUSTOM_TARGETS_ALL_QUARTERS_$cleanRm"
    val targetKey = if (normQuarter.isNullOrBlank() || normQuarter == "ALL") baseKey else "${baseKey}_$normQuarter"

    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity(
        settingKey = targetKey,
        settingValue = json,
        updatedBy = currentUser?.rmCode ?: "ADMIN",
        updatedAt = now
      )
    )

    // Update allQuarters JSON structure
    val existingAllSetting = database.appSettingDao().getSetting(allQuartersKey)
    val rootObj = try {
      if (!existingAllSetting?.settingValue.isNullOrBlank()) org.json.JSONObject(existingAllSetting!!.settingValue)
      else org.json.JSONObject()
    } catch (_: Exception) {
      org.json.JSONObject()
    }
    val activeQ = if (normQuarter.isNullOrBlank()) "ALL" else normQuarter
    rootObj.put(activeQ, org.json.JSONObject(normalizedTargets))
    val updatedAllJson = rootObj.toString()
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity(
        settingKey = allQuartersKey,
        settingValue = updatedAllJson,
        updatedBy = currentUser?.rmCode ?: "ADMIN",
        updatedAt = now
      )
    )

    // Live sync directly to RM Mapping / RM Details sheet via syncTargetUpsertToGoogleSheets
    val existingTarget = database.rmTargetDao().getTargetForRm(cleanRm) ?: RmTargetEntity(rmCode = cleanRm)
    val quarterlyTargets = mutableMapOf<String, MutableMap<String, Int>>()
    listOf("Q1", "Q2", "Q3", "Q4", "ALL").forEach { q -> quarterlyTargets[q] = mutableMapOf() }
    val allKeys = rootObj.keys()
    while (allKeys.hasNext()) {
      val qk = allKeys.next().uppercase()
      val inner = rootObj.optJSONObject(qk)
      if (inner != null) {
        val qm = mutableMapOf<String, Int>()
        val ik = inner.keys()
        while (ik.hasNext()) {
          val ck = ik.next()
          qm[normalizeCriteria(ck)] = inner.optInt(ck, 0)
        }
        quarterlyTargets[qk] = qm
      }
    }
    quarterlyTargets[activeQ] = normalizedTargets.toMutableMap()

    val curQ = DateUtils.getCurrentQuarter()
    val cc = quarterlyTargets[curQ]?.get("Credit Card") ?: existingTarget.creditCardTarget
    val corp = quarterlyTargets[curQ]?.get("Corporate Card") ?: existingTarget.corporateCardTarget
    val b2b = quarterlyTargets[curQ]?.get("B2B") ?: existingTarget.b2bTarget

    applicationScope.launch {
      syncTargetUpsertToGoogleSheets(
        cleanRm,
        curQ,
        existingTarget.targetYear,
        cc,
        corp,
        b2b,
        quarterlyTargets.mapValues { it.value.toMap() },
        null
      )
    }
  }

  suspend fun saveRmCustomTargetsAllQuarters(
    rmCode: String,
    quarterlyTargets: Map<String, Map<String, Int>>,
    assignedCriteria: List<String>? = null
  ) = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val cleanRm = rmCode.trim().uppercase()
    val now = DateUtils.currentDhakaMillis()
    val allQuartersKey = "RM_CUSTOM_TARGETS_ALL_QUARTERS_$cleanRm"
    val baseKey = "RM_CUSTOM_TARGETS_$cleanRm"

    val normalizedQuarterlyTargets = mutableMapOf<String, MutableMap<String, Int>>()
    listOf("Q1", "Q2", "Q3", "Q4", "ALL").forEach { q -> normalizedQuarterlyTargets[q] = mutableMapOf() }

    val rootObj = org.json.JSONObject()
    quarterlyTargets.forEach { (q, map) ->
      val normMap = mutableMapOf<String, Int>()
      map.forEach { (ck, cv) ->
        val norm = normalizeCriteria(ck)
        val cur = normMap[norm] ?: 0
        normMap[norm] = if (cv > 0) cv else cur
      }
      val qUpper = q.uppercase()
      normalizedQuarterlyTargets[qUpper] = normMap
      rootObj.put(qUpper, org.json.JSONObject(normMap))
      val qKey = if (qUpper == "ALL") baseKey else "${baseKey}_$qUpper"
      val qJson = org.json.JSONObject(normMap).toString()
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity(
          settingKey = qKey,
          settingValue = qJson,
          updatedBy = currentUser?.rmCode ?: "ADMIN",
          updatedAt = now
        )
      )
    }

    val fullJson = rootObj.toString()
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity(
        settingKey = allQuartersKey,
        settingValue = fullJson,
        updatedBy = currentUser?.rmCode ?: "ADMIN",
        updatedAt = now
      )
    )

    val normAssigned = assignedCriteria?.map { normalizeCriteria(it.trim()) }?.filter { it.isNotBlank() }?.distinctBy { it.lowercase() }
    if (normAssigned != null) {
      val assignedKey = "RM_ASSIGNED_CRITERIA_$cleanRm"
      val joined = normAssigned.joinToString(", ")
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity(
          settingKey = assignedKey,
          settingValue = joined,
          updatedBy = currentUser?.rmCode ?: "ADMIN",
          updatedAt = now
        )
      )
    }

    // Update RmTargetEntity with all 4 quarters targets in Room
    val existingTarget = database.rmTargetDao().getTargetForRm(cleanRm) ?: RmTargetEntity(rmCode = cleanRm)
    val q1Map = normalizedQuarterlyTargets["Q1"] ?: emptyMap()
    val q2Map = normalizedQuarterlyTargets["Q2"] ?: emptyMap()
    val q3Map = normalizedQuarterlyTargets["Q3"] ?: emptyMap()
    val q4Map = normalizedQuarterlyTargets["Q4"] ?: emptyMap()

    val q1Cc = q1Map["Credit Card"] ?: existingTarget.q1CreditCardTarget
    val q1Corp = q1Map["Corporate Card"] ?: existingTarget.q1CorporateCardTarget
    val q1B2b = q1Map["B2B"] ?: existingTarget.q1B2bTarget

    val q2Cc = q2Map["Credit Card"] ?: existingTarget.q2CreditCardTarget
    val q2Corp = q2Map["Corporate Card"] ?: existingTarget.q2CorporateCardTarget
    val q2B2b = q2Map["B2B"] ?: existingTarget.q2B2bTarget

    val q3Cc = q3Map["Credit Card"] ?: existingTarget.q3CreditCardTarget
    val q3Corp = q3Map["Corporate Card"] ?: existingTarget.q3CorporateCardTarget
    val q3B2b = q3Map["B2B"] ?: existingTarget.q3B2bTarget

    val q4Cc = q4Map["Credit Card"] ?: existingTarget.q4CreditCardTarget
    val q4Corp = q4Map["Corporate Card"] ?: existingTarget.q4CorporateCardTarget
    val q4B2b = q4Map["B2B"] ?: existingTarget.q4B2bTarget

    val curQ = DateUtils.getCurrentQuarter()
    val curCc = when (curQ) { "Q1" -> q1Cc; "Q2" -> q2Cc; "Q3" -> q3Cc; else -> q4Cc }
    val curCorp = when (curQ) { "Q1" -> q1Corp; "Q2" -> q2Corp; "Q3" -> q3Corp; else -> q4Corp }
    val curB2b = when (curQ) { "Q1" -> q1B2b; "Q2" -> q2B2b; "Q3" -> q3B2b; else -> q4B2b }

    val updatedTarget = existingTarget.copy(
      activeQuarter = curQ,
      creditCardTarget = curCc,
      corporateCardTarget = curCorp,
      b2bTarget = curB2b,
      q1CreditCardTarget = q1Cc,
      q1CorporateCardTarget = q1Corp,
      q1B2bTarget = q1B2b,
      q2CreditCardTarget = q2Cc,
      q2CorporateCardTarget = q2Corp,
      q2B2bTarget = q2B2b,
      q3CreditCardTarget = q3Cc,
      q3CorporateCardTarget = q3Corp,
      q3B2bTarget = q3B2b,
      q4CreditCardTarget = q4Cc,
      q4CorporateCardTarget = q4Corp,
      q4B2bTarget = q4B2b,
      updatedAt = now
    )
    database.rmTargetDao().insertOrUpdateTarget(updatedTarget)
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("RM_TARGET_UPDATED_AT_$cleanRm", now.toString(), "APP", now)
    )

    // Live sync to Google Sheets: atomic UPSERT_RM_TARGET with all 4 quarters and criteria directly to RM_Details / RM Mapping
    applicationScope.launch {
      syncTargetUpsertToGoogleSheets(cleanRm, curQ, updatedTarget.targetYear, curCc, curCorp, curB2b, normalizedQuarterlyTargets, normAssigned)
    }
  }

  fun getRmAssignedCriteriaFlow(rmCode: String): Flow<List<String>> {
    val cleanRm = rmCode.trim().uppercase()
    val assignedKey = "RM_ASSIGNED_CRITERIA_$cleanRm"
    return kotlinx.coroutines.flow.combine(
      database.appSettingDao().getSettingFlow(assignedKey),
      getTargetCriteriaOptionsFlow(),
      getTargetForRmFlow(cleanRm),
      getRmCustomTargetsFlow(cleanRm)
    ) { setting, allCriteria, rmTarget, customTargets ->
      val raw = setting?.settingValue
      if (!raw.isNullOrBlank()) {
        val assigned = raw.split(",").map { normalizeCriteria(it.trim()) }.filter { it.isNotBlank() }
        val filtered = assigned.distinctBy { it.lowercase() }
        filtered
      } else {
        val list = mutableListOf<String>()
        val cc = rmTarget?.creditCardTarget ?: 0
        val corp = rmTarget?.corporateCardTarget ?: 0
        val b2b = rmTarget?.b2bTarget ?: 0
        if (cc > 0) list.add("Credit Card")
        if (corp > 0) list.add("Corporate Card")
        if (b2b > 0) list.add("B2B")
        customTargets.forEach { (k, v) ->
          val normK = normalizeCriteria(k)
          if (v > 0 && list.none { it.equals(normK, ignoreCase = true) }) {
            list.add(normK)
          }
        }
        list.distinctBy { it.lowercase() }
      }
    }
  }

  suspend fun saveRmAssignedCriteria(rmCode: String, criteria: List<String>) = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val cleanRm = rmCode.trim().uppercase()
    val assignedKey = "RM_ASSIGNED_CRITERIA_$cleanRm"
    val normList = criteria.map { normalizeCriteria(it.trim()) }.filter { it.isNotBlank() }.distinctBy { it.lowercase() }
    val joined = normList.joinToString(", ")
    val now = DateUtils.currentDhakaMillis()
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity(
        settingKey = assignedKey,
        settingValue = joined,
        updatedBy = currentUser?.rmCode ?: "ADMIN",
        updatedAt = now
      )
    )
    val existingTarget = database.rmTargetDao().getTargetForRm(cleanRm) ?: RmTargetEntity(rmCode = cleanRm)
    val curQ = DateUtils.getCurrentQuarter()
    applicationScope.launch {
      syncTargetUpsertToGoogleSheets(
        cleanRm,
        curQ,
        existingTarget.targetYear,
        existingTarget.creditCardTarget,
        existingTarget.corporateCardTarget,
        existingTarget.b2bTarget,
        null,
        normList
      )
    }
  }


  suspend fun updateFileStatus(
    fileId: String,
    newStatus: String,
    newRemarks: String? = null,
    newCpvStatus: String? = null,
    newCpvRemarks: String? = null,
    newCpvDate: String? = null,
    newCpvAddress: String? = null
  ): Result<CustomerFileEntity> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized operation."))

    val existing = database.customerFileDao().getFileById(fileId)
      ?: database.customerFileDao().getFileByAnyId(fileId)
      ?: return@withContext Result.failure(Exception("Customer file not found."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR" && !existing.assignedRmCode.equals(currentUser.rmCode, ignoreCase = true)) {
      return@withContext Result.failure(Exception("Access Denied: Only Administrator, Mentor or assigned RM can update file status."))
    }

    val now = DateUtils.currentDhakaMillis()
    val updatedAppStatus = if (newStatus.isNotBlank()) newStatus.trim() else existing.applicationStatus
    val updatedRemarks = if (!newRemarks.isNullOrBlank()) newRemarks.trim() else existing.remarks
    val updatedCpvStatus = if (!newCpvStatus.isNullOrBlank()) newCpvStatus.trim() else existing.cpvStatus
    val updatedCpvRemarks = if (!newCpvRemarks.isNullOrBlank()) newCpvRemarks.trim() else existing.cpvRemarks
    val updatedCpvDate = if (!newCpvDate.isNullOrBlank()) newCpvDate.trim() else existing.cpvDate
    val updatedCpvAddress = if (!newCpvAddress.isNullOrBlank()) newCpvAddress.trim() else existing.cpvAddress

    val updated = existing.copy(
      applicationStatus = updatedAppStatus,
      remarks = updatedRemarks,
      cpvStatus = updatedCpvStatus,
      cpvRemarks = updatedCpvRemarks,
      cpvDate = updatedCpvDate,
      cpvAddress = updatedCpvAddress,
      cpvLastUpdatedBy = currentUser.rmCode,
      updatedAt = now,
      updatedBy = currentUser.rmCode,
      isSynced = false
    )

    database.customerFileDao().updateFile(updated)

    // Audit log
    database.auditLogDao().insertLog(
      AuditLogEntity(
        logId = "LOG-${SecurityUtils.generateUniqueId().take(8)}",
        userId = currentUser.rmCode,
        role = currentUser.role,
        action = "UPDATE_STATUS",
        fileId = existing.fileId,
        details = "Status updated: AppStatus='${existing.applicationStatus}'->'$updatedAppStatus', CPV='${existing.cpvStatus}'->'$updatedCpvStatus' by ${currentUser.role} (${currentUser.name})",
        timestamp = now
      )
    )

    // Send SMS Notification to assigned RM so RM is immediately informed!
    val targetRmUser = database.userDao().getUser(updated.assignedRmCode)
    val rmMobile = targetRmUser?.mobile ?: ""
    val rmName = targetRmUser?.name ?: updated.assignedRmCode
    val formattedTime = DateUtils.formatDateTime(now)
    val prevStatus = when {
      existing.applicationStatus != updatedAppStatus && existing.cpvStatus != updatedCpvStatus ->
        "${existing.applicationStatus} (CPV: ${existing.cpvStatus})"
      existing.cpvStatus != updatedCpvStatus -> "CPV: ${existing.cpvStatus}"
      else -> existing.applicationStatus
    }
    val presStatus = when {
      existing.applicationStatus != updatedAppStatus && existing.cpvStatus != updatedCpvStatus ->
        "$updatedAppStatus (CPV: $updatedCpvStatus)"
      existing.cpvStatus != updatedCpvStatus -> "CPV: $updatedCpvStatus"
      else -> updatedAppStatus
    }
    val changePerson = "${currentUser.name.ifBlank { currentUser.rmCode }} (${currentUser.role})"
    val fileType = updated.productType.ifBlank { "Credit Card" }
    val smsMessage = "Dear $rmName, your $fileType file customer name '${updated.customerName}' is updated to '$presStatus' by $changePerson. Time: $formattedTime"

    var smsStatus = "DELIVERED"
    if (context != null && rmMobile.isNotBlank()) {
      val sent = SmsService.sendSms(context, rmMobile, smsMessage)
      smsStatus = if (sent) "DELIVERED" else "SENT_IN_APP"
    }

    database.smsNotificationDao().insertSms(
      SmsNotificationEntity(
        recipientRmCode = updated.assignedRmCode,
        recipientMobile = rmMobile,
        recipientName = rmName,
        triggeredByRole = currentUser.role,
        triggeredByCode = currentUser.rmCode,
        actionType = "STATUS_UPDATE",
        targetType = "CUSTOMER_FILE",
        fileId = updated.fileId,
        customerName = updated.customerName,
        messageText = smsMessage,
        sentTimestamp = now,
        status = smsStatus,
        isRead = false
      )
    )

    context?.let { ctx ->
      NotificationHelper.sendRmFileUpdateNotification(
        context = ctx,
        targetRmCode = updated.assignedRmCode,
        ccNumber = updated.ccNumber.ifBlank { updated.fileId },
        customerName = updated.customerName,
        changeDetails = "Status updated to: $newStatus",
        updatedByRole = currentUser.role,
        customMessage = smsMessage,
        dedupeKey = "status_change_${updated.fileId}_${newStatus}_${now / 15000}"
      )
    }

    // Sync only this updated customer file to Google Sheets, without dumping all local records
    applicationScope.launch {
      try {
        syncCustomerFileUpsertToGoogleSheets(updated)
      } catch (_: Exception) {}
      try {
        com.example.fcm.FcmTokenManager.sendInstantPush(
          title = "File Update: ${updated.customerName}",
          body = smsMessage,
          targetType = "USER",
          targetValue = updated.assignedRmCode,
          targetScreen = "CustomerList",
          targetFileId = updated.fileId
        )
      } catch (_: Exception) {}
    }

    Result.success(updated)
  }

  suspend fun triggerGoogleSheetsSync(isExplicitPushCommand: Boolean = false): Result<String> = withContext(Dispatchers.IO) {
    // User requirement: "App thaka sheet a auto sync bondho koro without command komo data sheet ajabe na but sheet thaka data auto app acole ashbe"
    // Without explicit push command, NO app data is pushed to Google Sheets.
    // Automatically pull latest data from Google Sheets into the app instead.
    if (!isExplicitPushCommand) {
      return@withContext pullDataFromGoogleSheets()
    }

    // 1. Pull latest sheet data first so that we have the latest records and timestamps from Google Sheets
    try {
      pullDataFromGoogleSheets()
    } catch (_: Exception) {}

    val currentUser = authRepository.currentUser.value
    val syncedBy = currentUser?.rmCode ?: "APP_MANUAL_PUSH"

    val currentStatus = database.appSettingDao().getSyncStatus() ?: SyncStatusEntity()
    val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
      "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
    }

    database.appSettingDao().insertOrUpdateSyncStatus(
      currentStatus.copy(
        appsScriptUrl = activeWebAppUrl,
        lastSyncStatus = "IN_PROGRESS",
      )
    )

    try {
      // User requirement: Only actively edited unsynced records should load to sheet.
      // Existing data must NEVER load/push to sheet without explicit local edit, preventing multi-device overwrites.
      val unsyncedFiles = database.customerFileDao().getUnsyncedFiles()
      val candidateFiles = unsyncedFiles
      val filesToPush = candidateFiles.filter {
        !it.isDeleted &&
        !it.fileId.startsWith("demo_", ignoreCase = true) &&
        !(it.fileId.startsWith("cust-00", ignoreCase = true) && it.customerName.contains("Sample Customer", ignoreCase = true)) &&
        !(it.customerName.contains("Demo Customer", ignoreCase = true))
      }.sortedWith(
        compareBy<CustomerFileEntity> { it.serialNumber.toIntOrNull() ?: Int.MAX_VALUE }
          .thenBy { it.createdAt }
      )

      val allUsers = database.userDao().getAllUsers()
      val allRms = allUsers.filter { it.role == "RM" }
      val allTargets = database.rmTargetDao().getAllTargets()
      val allSettings = database.appSettingDao().getAllSettings()
      val recentLogs = database.auditLogDao().getAllLogs().take(50)
      val allAttachments = database.fileAttachmentDao().getAllAttachments()
      val recentLocations = database.userLocationLogDao().getRecentLocationLogs(50)

      // If an Apps Script Web App URL is provided, send real HTTP request
      if (activeWebAppUrl.isNotBlank() && activeWebAppUrl.startsWith("http")) {
        val filesArray = org.json.JSONArray()
        for ((idx, f) in filesToPush.withIndex()) {
          val fObj = JSONObject().apply {
            put("serialNumber", f.serialNumber.ifBlank { (idx + 1).toString() })
            put("sl", f.serialNumber.ifBlank { (idx + 1).toString() })
            put("ccNumber", f.ccNumber.ifBlank { f.fileId })
            put("fileId", f.fileId)
            put("customerName", f.customerName)
            put("companyName", f.companyName)
            put("officeAddress", f.officeAddress)
            put("mobile", f.mobile)
            put("email", f.email)
            put("productType", f.productType)
            put("applicationStatus", f.applicationStatus)
            put("activeStatus", f.activeStatus)
            put("assignedRmCode", f.assignedRmCode)
            put("limit", f.limit)
            put("loanAmount", f.limit)
            put("analyst", f.analyst)
            put("analystName", f.analyst)
            put("pendingDocuments", f.pendingDocuments)
            put("remarks", f.remarks)
            put("cpvRemarks", f.cpvRemarks)
            put("cpvStatus", f.cpvStatus)
            put("submissionAddress", f.submissionAddress ?: "")
            put("submissionLat", f.submissionLatitude ?: 0.0)
            put("submissionLng", f.submissionLongitude ?: 0.0)
            put("updatedAt", DateUtils.formatDateTime(f.updatedAt))
            put("updatedBy", f.updatedBy)
          }
          filesArray.put(fObj)
        }

        val rmsArray = org.json.JSONArray()
        for (rm in allRms) {
          val target = allTargets.find { it.rmCode == rm.rmCode }
          rmsArray.put(JSONObject().apply {
            put("rmCode", rm.rmCode)
            put("name", rm.name)
            put("mobile", rm.mobile)
            put("email", rm.email)
            put("officeAddress", rm.officeAddress)
            put("role", rm.role)
            put("accountStatus", rm.accountStatus)
            put("creditCardTarget", target?.creditCardTarget ?: 15)
            put("corporateCardTarget", target?.corporateCardTarget ?: 5)
            put("b2bTarget", target?.b2bTarget ?: 2)
            put("passwordHash", rm.passwordHash)
            put("salt", rm.salt)
            put("createdAt", DateUtils.formatDateTime(rm.createdAt))
            put("updatedAt", DateUtils.formatDateTime(target?.updatedAt ?: rm.createdAt))
            put("lastLatitude", rm.lastLatitude ?: 0.0)
            put("lastLongitude", rm.lastLongitude ?: 0.0)
            put("lastLocationAddress", rm.lastLocationAddress ?: "")
            put("lastLocationTime", if (rm.lastLocationTime != null) DateUtils.formatDateTime(rm.lastLocationTime) else "")
            put("isOnline", rm.isOnline)
          })
        }

        val delPresetsSetting = database.appSettingDao().getSetting("deleted_preset_keys")?.settingValue ?: ""
        val delPresetSet = (delPresetsSetting.split(",").map { it.trim().uppercase() } + deletedPresetKeysCache.map { it.uppercase() }).toSet()

        val settingsArray = org.json.JSONArray()
        val hasHdrKey = allSettings.any { it.settingKey == "Checklist Header" }
        val hasFtrKey = allSettings.any { it.settingKey == "Checklist Footer" }

        for (s in allSettings) {
          // Essential settings (product types, pending docs, file statuses, target criteria) must always be synced to Universal_Settings
          val isEssentialUniversalSetting = s.settingKey in listOf(
            "PRODUCT_TYPES", "PENDING_DOCS_LIST", "FILE_STATUSES_LIST", "TARGET_CRITERIA_LIST",
            "Checklist Header", "Checklist Footer", "CHECKLIST_CUSTOM_PRESETS_LIST"
          )
          if (!isEssentialUniversalSetting && (s.updatedBy == "SYSTEM" || s.updatedBy == "GoogleSheets_Universal")) continue
          if (s.settingKey.uppercase() in delPresetSet) continue
          // Filter internal password update sync state and duplicate legacy template keys
          if (s.settingKey.startsWith("RM_PASS_UPDATED_AT_")) continue
          if (s.settingKey.startsWith("RM_TARGET_", ignoreCase = true)) continue
          if (s.settingKey.startsWith("RM_CUSTOM_TARGETS_", ignoreCase = true)) continue
          if (s.settingKey.startsWith("RM_ASSIGNED_CRITERIA_", ignoreCase = true)) continue
          if (s.settingKey == "CHECKLIST_HEADER_TEMPLATE" && hasHdrKey) continue
          if (s.settingKey == "CHECKLIST_REGARDS_TEMPLATE" && hasFtrKey) continue
          // If a clean preset name exists, omit the uppercase underscore legacy alias
          if (s.settingKey.startsWith("CHECKLIST_PRESET_")) {
            val friendly = s.settingKey.removePrefix("CHECKLIST_PRESET_").replace("_", " ")
            if (allSettings.any { it.settingKey.equals(friendly, ignoreCase = true) }) continue
          }

          settingsArray.put(JSONObject().apply {
            put("settingKey", s.settingKey)
            put("settingValue", s.settingValue)
            put("description", "Universal Setting - Auto-synced across all mobile apps")
            put("updatedBy", s.updatedBy)
            put("updatedAt", DateUtils.formatDateTime(s.updatedAt))
          })
        }

        // Guarantee Checklist Header row exists
        if (!hasHdrKey) {
          val hdr = allSettings.find { it.settingKey == "CHECKLIST_HEADER_TEMPLATE" }?.settingValue
            ?: "Dear {CUSTOMER_NAME},\nGreetings from B2B Banking Suite.\nTo process your application for {PRESET_NAME}, please provide the following required documents:"
          settingsArray.put(JSONObject().apply {
            put("settingKey", "Checklist Header")
            put("settingValue", hdr)
            put("description", "Universal Checklist Header Greeting")
            put("updatedBy", "App")
            put("updatedAt", DateUtils.formatDateTime(DateUtils.currentDhakaMillis()))
          })
        }
        // Guarantee Checklist Footer row exists
        if (!hasFtrKey) {
          val ftr = allSettings.find { it.settingKey == "CHECKLIST_REGARDS_TEMPLATE" }?.settingValue
            ?: "For any query or assistance, please contact:\n{RM_NAME}\nRM Code: {RM_CODE}\nMobile: {RM_PHONE}\nB2B Banking & Operations"
          settingsArray.put(JSONObject().apply {
            put("settingKey", "Checklist Footer")
            put("settingValue", ftr)
            put("description", "Universal Checklist Footer / Regards")
            put("updatedBy", "App")
            put("updatedAt", DateUtils.formatDateTime(DateUtils.currentDhakaMillis()))
          })
        }

        val auditLogsArray = org.json.JSONArray()
        for (l in recentLogs) {
          auditLogsArray.put(JSONObject().apply {
            put("logId", l.logId)
            put("userId", l.userId)
            put("role", l.role)
            put("action", l.action)
            put("targetId", l.fileId ?: l.rmCode ?: "")
            put("details", l.details)
            put("timestamp", DateUtils.formatDateTime(l.timestamp))
          })
        }

        val attachmentsArray = org.json.JSONArray()
        for (att in allAttachments) {
          val aObj = JSONObject().apply {
            put("attachmentId", att.attachmentId)
            put("fileId", att.fileId)
            put("fileName", att.fileName)
            put("category", att.category)
            put("fileSize", att.fileSizeBytes)
            put("uploadedBy", att.uploadedBy)
            put("uploadedAt", DateUtils.formatDateTime(att.uploadedAt))
            put("fileUri", att.fileUri)
            put("storagePath", att.storagePath)
          }
          attachmentsArray.put(aObj)
        }

        val locationsArray = org.json.JSONArray()
        for (loc in recentLocations) {
          locationsArray.put(JSONObject().apply {
            put("rmCode", loc.rmCode)
            put("userName", loc.userName)
            put("latitude", loc.latitude)
            put("longitude", loc.longitude)
            put("address", loc.address)
            put("timestamp", DateUtils.formatDateTime(loc.timestamp))
            put("sourceAction", loc.sourceAction)
          })
        }

        val currentUserCode = authRepository.currentUser.value?.rmCode ?: ""
        val now = DateUtils.currentDhakaMillis()
        val freshSms = database.smsNotificationDao().getAllSms().filter { s ->
          (now - s.sentTimestamp) < 15_000L && s.triggeredByCode == currentUserCode
        }
        val smsArray = org.json.JSONArray()
        for (s in freshSms) {
          smsArray.put(JSONObject().apply {
            put("id", s.id)
            put("recipientRmCode", s.recipientRmCode)
            put("recipientName", s.recipientName)
            put("recipientMobile", s.recipientMobile)
            put("triggeredByRole", s.triggeredByRole)
            put("triggeredByCode", s.triggeredByCode)
            put("actionType", s.actionType)
            put("targetType", s.targetType)
            put("fileId", s.fileId ?: "")
            put("customerName", s.customerName ?: "")
            put("messageText", s.messageText)
            put("sentTimestamp", DateUtils.formatDateTime(s.sentTimestamp))
            put("status", s.status)
          })
        }

        // Gather all deleted file IDs so Google Sheets deletes them from spreadsheet
        val allDeletedFiles = database.customerFileDao().getAllDeletedFiles()
        val deletedFileIds = org.json.JSONArray()
        for (df in allDeletedFiles) {
          deletedFileIds.put(df.fileId)
          if (df.ccNumber.isNotBlank()) deletedFileIds.put(df.ccNumber)
        }
        val delFilesSetting = database.appSettingDao().getSetting("deleted_file_ids")?.settingValue ?: ""
        delFilesSetting.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedFileIds.put(it)
        }

        // Gather all deleted RM codes so Google Sheets deletes them from RM sheet
        val delRmsSetting = database.appSettingDao().getSetting("deleted_rm_codes")?.settingValue ?: ""
        val deletedRmCodes = org.json.JSONArray()
        delRmsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }.forEach {
          deletedRmCodes.put(it)
        }

        // Gather all deleted event IDs so Google Sheets deletes them from Team_Events sheet
        val delEventsSetting = database.appSettingDao().getSetting("deleted_event_ids")?.settingValue ?: ""
        val deletedEventIds = org.json.JSONArray()
        delEventsSetting.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedEventIds.put(it)
        }

        // Gather all deleted SMS IDs so Google Sheets deletes them from SMS_Notifications sheet
        val delSmsSetting = database.appSettingDao().getSetting("deleted_sms_ids")?.settingValue ?: ""
        val deletedSmsIds = org.json.JSONArray()
        delSmsSetting.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedSmsIds.put(it)
        }

        // Gather all deleted Important Document IDs so Google Sheets deletes them from Important_Documents sheet
        val delDocsSetting = database.appSettingDao().getSetting("deleted_doc_ids")?.settingValue ?: ""
        val deletedDocIds = org.json.JSONArray()
        delDocsSetting.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedDocIds.put(it)
        }

        // Gather all deleted Chat IDs so Google Sheets deletes them from Chat_And_Calls sheet
        val delChatsSetting = database.appSettingDao().getSetting("deleted_chat_ids")?.settingValue ?: ""
        val deletedChatIds = org.json.JSONArray()
        delChatsSetting.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedChatIds.put(it)
        }

        // Gather all deleted preset keys so Google Sheets deletes them from Universal_Settings
        val deletedPresetKeys = org.json.JSONArray()
        delPresetsSetting.split(",").map { it.trim() }.filter { it.isNotBlank() }.forEach {
          deletedPresetKeys.put(it)
        }

        // Gather all deleted attachment IDs so Google Sheets removes them from Attachments sheet
        val delAttsSetting = database.appSettingDao().getSetting("deleted_attachment_ids")?.settingValue ?: ""
        val deletedAttachmentIds = org.json.JSONArray()
        (delAttsSetting.split(",").map { it.trim() }.filter { it.isNotBlank() } + deletedAttachmentIdsCache).distinct().forEach {
          deletedAttachmentIds.put(it)
        }

        // Gather all Important Documents so they are synced to Google Sheets for all RMs to view!
        val allImportantDocs = database.importantDocumentDao().getAllActiveDocuments()
        val docsArray = org.json.JSONArray()
        for (doc in allImportantDocs) {
          val dObj = JSONObject().apply {
            put("docId", doc.docId)
            put("title", doc.title)
            put("category", doc.category)
            put("description", doc.description)
            put("fileName", doc.fileName)
            put("fileType", doc.fileType)
            put("fileSizeBytes", doc.fileSizeBytes)
            put("fileUri", doc.fileUri)
            put("storagePath", doc.storagePath)
            put("uploadedBy", doc.uploadedBy)
            put("uploaderName", doc.uploaderName)
            put("uploaderRole", doc.uploaderRole)
            put("createdAt", DateUtils.formatDateTime(doc.createdAt))
            put("updatedAt", DateUtils.formatDateTime(doc.updatedAt))
          }
          docsArray.put(dObj)
        }

        // Gather chat and communication messages
        val allMessages = database.communicationDao().getAllMessages()
        val chatMessagesArray = org.json.JSONArray()
        for (m in allMessages) {
          chatMessagesArray.put(JSONObject().apply {
            put("id", m.id)
            put("senderRmCode", m.senderRmCode)
            put("senderName", m.senderName)
            put("senderRole", m.senderRole)
            put("recipientRmCode", m.recipientRmCode ?: "")
            put("messageText", m.messageText)
            put("timestamp", DateUtils.formatDateTime(m.timestamp))
            put("messageType", m.messageType)
            put("eventId", m.eventId ?: "")
            put("attachmentUrl", m.attachmentUrl ?: "")
            put("replyToMessageId", m.replyToMessageId ?: "")
            put("replyToSenderName", m.replyToSenderName ?: "")
            put("replyToText", m.replyToText ?: "")
          })
        }

        // Gather Team Events
        val allEvents = database.communicationDao().getAllEventsList()
        val eventsArray = org.json.JSONArray()
        for (ev in allEvents) {
          eventsArray.put(JSONObject().apply {
            put("eventId", ev.eventId)
            put("title", ev.title)
            put("description", ev.description)
            put("creatorRmCode", ev.creatorRmCode)
            put("creatorName", ev.creatorName)
            put("targetDate", ev.targetDate)
            put("createdAt", DateUtils.formatDateTime(ev.createdAt))
            put("status", ev.status)
            put("allowedFields", ev.allowedFields)
            put("closeTime", ev.closeTime)
          })
        }

        // Gather Event Responses
        val allResponses = database.communicationDao().getAllResponsesList()
        val responsesArray = org.json.JSONArray()
        for (r in allResponses) {
          responsesArray.put(JSONObject().apply {
            put("responseId", r.responseId)
            put("eventId", r.eventId)
            put("rmCode", r.rmCode)
            put("rmName", r.rmName)
            put("filesCount", r.filesCount)
            put("requestedDate", r.requestedDate)
            put("location", r.location)
            put("remarks", r.remarks)
            put("customerEntriesJson", r.customerEntriesJson)
            put("submittedAt", DateUtils.formatDateTime(r.submittedAt))
          })
        }

        val payload = JSONObject().apply {
          put("action", "SYNC_ALL_DATA")
          put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
          put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
          put("timestamp", DateUtils.currentDhakaMillis())
          put("syncedBy", syncedBy)
          put("filesCount", filesArray.length())
          put("files", filesArray)
          put("deletedFileIds", deletedFileIds)
          put("deletedRmCodes", deletedRmCodes)
          put("deletedEventIds", deletedEventIds)
          put("deletedSmsIds", deletedSmsIds)
          put("deletedDocIds", deletedDocIds)
          put("deletedChatIds", deletedChatIds)
          put("deletedPresetKeys", deletedPresetKeys)
          put("rms", rmsArray)
          put("settings", settingsArray)
          put("auditLogs", auditLogsArray)
          put("attachments", attachmentsArray)
          put("sms", smsArray)
          put("locations", locationsArray)
          put("importantDocuments", docsArray)
          put("chatMessages", chatMessagesArray)
          put("events", eventsArray)
          put("eventResponses", responsesArray)
        }

        val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder()
          .url(activeWebAppUrl)
          .post(requestBody)
          .build()

        try {
          httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
              throw Exception("HTTP ${response.code}: ${response.message}")
            }
            val respBodyStr = response.body?.string() ?: ""
            if (respBodyStr.isNotBlank()) {
              try {
                val respJson = parseAppsScriptResponse(respBodyStr, "Push/Sync")
                val sheetFiles = respJson.optJSONArray("latestFiles") ?: respJson.optJSONArray("files")
                if (sheetFiles != null && sheetFiles.length() > 0) {
                  processSheetFiles(sheetFiles)
                }
                val sheetRms = respJson.optJSONArray("rms")
                if (sheetRms != null && sheetRms.length() > 0) {
                  processSheetRms(sheetRms)
                }
                val sheetSettings = respJson.optJSONArray("settings")
                if (sheetSettings != null && sheetSettings.length() > 0) {
                  processSheetSettings(sheetSettings)
                }
                val sheetDocs = respJson.optJSONArray("importantDocuments") ?: respJson.optJSONArray("documents")
                if (sheetDocs != null && sheetDocs.length() > 0) {
                  processSheetDocuments(sheetDocs)
                }
                val sheetChat = respJson.optJSONArray("chatMessages") ?: respJson.optJSONArray("messages")
                if (sheetChat != null && sheetChat.length() > 0) {
                  processSheetChatMessages(sheetChat)
                }
                val sheetEvents = respJson.optJSONArray("events") ?: respJson.optJSONArray("teamEvents")
                if (sheetEvents != null && sheetEvents.length() > 0) {
                  processSheetEvents(sheetEvents)
                }
                val sheetResponses = respJson.optJSONArray("eventResponses") ?: respJson.optJSONArray("responses")
                if (sheetResponses != null && sheetResponses.length() > 0) {
                  processSheetEventResponses(sheetResponses)
                }
                val sheetAtts = respJson.optJSONArray("attachments")
                if (sheetAtts != null && sheetAtts.length() > 0) {
                  processSheetAttachments(sheetAtts)
                }
                val sheetSms = respJson.optJSONArray("smsNotifications") ?: respJson.optJSONArray("sms")
                if (sheetSms != null && sheetSms.length() > 0) {
                  processSheetSmsNotifications(sheetSms)
                }
                val sheetLocations = respJson.optJSONArray("locations") ?: respJson.optJSONArray("locationLogs")
                if (sheetLocations != null && sheetLocations.length() > 0) {
                  processSheetLocations(sheetLocations)
                }
              } catch (_: Exception) {}
            }
          }
        } catch (e: Exception) {
          val errorMsg = "Remote sync error: ${e.message ?: "Failed to reach Apps Script endpoint"}"
          database.appSettingDao().insertOrUpdateSyncStatus(
            currentStatus.copy(
              lastSyncTimestamp = DateUtils.currentDhakaMillis(),
              lastSyncStatus = "FAILED",
              lastSyncMessage = errorMsg,
              pendingRecordsCount = filesToPush.size
            )
          )
          return@withContext Result.failure(Exception(errorMsg))
        }
      }

      // Mark pushed files as synced locally
      val pushedIds = filesToPush.map { it.fileId }
      if (pushedIds.isNotEmpty()) {
        database.customerFileDao().markFilesSynced(pushedIds)
      }

      val now = DateUtils.currentDhakaMillis()
      val successMsg = "Synchronized ${pushedIds.size} file records, ${allRms.size} RMs & Universal Settings to Spreadsheet."

      database.appSettingDao().insertOrUpdateSyncStatus(
        currentStatus.copy(
          appsScriptUrl = activeWebAppUrl,
          lastSyncTimestamp = now,
          lastSyncStatus = "SUCCESS",
          lastSyncMessage = successMsg,
          pendingRecordsCount = 0
        )
      )

      Result.success(successMsg)
    } catch (e: Exception) {
      val failureMsg = "Synchronization failed: ${e.message ?: "Unknown error"}"
      database.appSettingDao().insertOrUpdateSyncStatus(
        currentStatus.copy(
          lastSyncTimestamp = DateUtils.currentDhakaMillis(),
          lastSyncStatus = "FAILED",
          lastSyncMessage = failureMsg
        )
      )
      Result.failure(e)
    }
  }

  private val pullDataMutex = kotlinx.coroutines.sync.Mutex()
  private var lastPullTimestamp = 0L

  suspend fun pullDataFromGoogleSheets(force: Boolean = false): Result<String> = withContext(Dispatchers.IO) {
    val nowMillis = System.currentTimeMillis()
    if (!force && (nowMillis - lastPullTimestamp) < 10_000L) {
      return@withContext Result.success("Sync recently completed")
    }
    if (!pullDataMutex.tryLock()) {
      return@withContext Result.success("Sync already in progress")
    }
    try {
      lastPullTimestamp = nowMillis
      val currentStatus = database.appSettingDao().getSyncStatus() ?: SyncStatusEntity()
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }

      var respStr = ""
      var fetchException: Exception? = null

      // 1. Try GET request first (doGet natively streams handleFetchAllData without body redirects)
      try {
        val getRequest = Request.Builder()
          .url(activeWebAppUrl)
          .get()
          .build()
        httpClient.newCall(getRequest).execute().use { response ->
          if (response.isSuccessful) {
            val body = response.body?.string().orEmpty()
            if (body.isNotBlank() && !body.trim().startsWith("<")) {
              respStr = body
            }
          }
        }
      } catch (ge: Exception) {
        fetchException = ge
      }

      // 2. If GET did not return JSON, attempt POST with FETCH_SHEET_DATA
      if (respStr.isBlank()) {
        val payload = JSONObject().apply {
          put("action", "FETCH_SHEET_DATA")
          put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
          put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
        }
        val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
        val postRequest = Request.Builder()
          .url(activeWebAppUrl)
          .post(requestBody)
          .build()

        httpClient.newCall(postRequest).execute().use { response ->
          if (!response.isSuccessful) {
            throw fetchException ?: Exception("HTTP ${response.code}: ${response.message}")
          }
          respStr = response.body?.string() ?: ""
        }
      }

      val json = parseAppsScriptResponse(respStr, "Pull")
      // Process settings FIRST so all deletion tombstones (deleted_doc_ids, deleted_event_ids, deleted_file_ids, deleted_sms_ids, deleted_preset_keys)
      // are applied to the local DB and cache BEFORE processing files, docs, events, and SMS notifications!
      val settingsArray = json.optJSONArray("settings") ?: JSONArray()
      val updatedSettingsCount = processSheetSettings(settingsArray)

      val rmsArray = json.optJSONArray("rms") ?: JSONArray()
      val updatedRmsCount = processSheetRms(rmsArray)

      val filesArray = json.optJSONArray("files") ?: json.optJSONArray("latestFiles") ?: JSONArray()
      val updatedFilesCount = processSheetFiles(filesArray)

      val docsArray = json.optJSONArray("importantDocuments") ?: json.optJSONArray("documents") ?: JSONArray()
      val updatedDocsCount = processSheetDocuments(docsArray)

      val chatArray = json.optJSONArray("chatMessages") ?: json.optJSONArray("messages") ?: JSONArray()
      processSheetChatMessages(chatArray)

      val eventsArray = json.optJSONArray("events") ?: json.optJSONArray("teamEvents") ?: JSONArray()
      processSheetEvents(eventsArray)

      val responsesArray = json.optJSONArray("eventResponses") ?: json.optJSONArray("responses") ?: JSONArray()
      processSheetEventResponses(responsesArray)

      val attachmentsArray = json.optJSONArray("attachments") ?: JSONArray()
      val updatedAttsCount = processSheetAttachments(attachmentsArray)

      val smsArray = json.optJSONArray("smsNotifications") ?: json.optJSONArray("sms") ?: JSONArray()
      val updatedSmsCount = processSheetSmsNotifications(smsArray)

      val now = DateUtils.currentDhakaMillis()
      val msg = "Pulled from Google Sheets: $updatedFilesCount file(s), $updatedRmsCount RM(s), $updatedSettingsCount setting(s), $updatedDocsCount document(s), $updatedAttsCount attachment(s), $updatedSmsCount notification(s) updated."
      database.appSettingDao().insertOrUpdateSyncStatus(
        currentStatus.copy(
          appsScriptUrl = activeWebAppUrl,
          lastSyncTimestamp = now,
          lastSyncStatus = "SUCCESS",
          lastSyncMessage = msg
        )
      )
      database.appSettingDao().insertOrUpdateSetting(
        com.example.data.model.AppSettingEntity(
          settingKey = "is_initial_sync_done",
          settingValue = "true",
          updatedBy = "SYSTEM",
          updatedAt = now
        )
      )

      Result.success(msg)
    } catch (e: Exception) {
      Result.failure(e)
    } finally {
      pullDataMutex.unlock()
    }
  }

  private suspend fun processSheetRms(sheetRmsJson: JSONArray): Int {
    var updatedCount = 0
    val now = DateUtils.currentDhakaMillis()

    // 1. Gather all RM codes from sheet
    val sheetRmCodes = HashSet<String>()
    for (idx in 0 until sheetRmsJson.length()) {
      val o = sheetRmsJson.optJSONObject(idx) ?: continue
      val c = o.optString("rmCode").trim().uppercase()
      if (c.isNotBlank()) sheetRmCodes.add(c)
    }

    // 2. Enforce persistent tombstone deletion ONLY for RMs explicitly deleted by Admin or Mentor
    val delRmsSetting = database.appSettingDao().getSetting("deleted_rm_codes")?.settingValue ?: ""
    val deletedCodes = (delRmsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() } + deletedRmCodesCache).toSet()

    for (delCode in deletedCodes) {
      if (delCode != "104393" && delCode != "ADMIN" && delCode != "MENTOR") {
        database.userDao().deleteUser(delCode)
        database.rmTargetDao().deleteTargetForRm(delCode)
      }
    }

    val existingUsersMap = database.userDao().getAllUsers().associateBy { it.rmCode.uppercase() }

    for (i in 0 until sheetRmsJson.length()) {
      val obj = sheetRmsJson.optJSONObject(i) ?: continue
      val code = obj.optString("rmCode").trim().uppercase()
      if (code.isBlank() || code in deletedCodes) continue

      val name = obj.optString("name", "Relationship Manager").trim()
      val mobile = obj.optString("mobile", "").trim()
      val email = obj.optString("email", "").trim()
      val office = obj.optString("officeAddress", "Dhaka Branch").trim()
      val rawRole = obj.optString("role", "").trim()
      val role = when {
        rawRole.equals("ADMIN", true) || code.startsWith("ADMIN") -> "ADMIN"
        rawRole.equals("MENTOR", true) || code.startsWith("MENTOR") || code == "12345" -> "MENTOR"
        rawRole.equals("RM", true) -> "RM"
        rawRole.isNotBlank() -> rawRole.uppercase()
        else -> "RM"
      }
      val status = obj.optString("accountStatus", "ACTIVE").trim()
      val ccTarget = obj.optInt("creditCardTarget", 15)
      val corpTarget = obj.optInt("corporateCardTarget", 5)
      val b2bTarget = obj.optInt("b2bTarget", 2)

      val sheetHash = obj.optString("passwordHash", "").trim()
      val sheetSalt = obj.optString("salt", "").trim()

      val existing = existingUsersMap[code] ?: database.userDao().getUser(code)
      if (existing != null) {
        val lastLocalPassChangeTime = database.appSettingDao().getSetting("RM_PASS_UPDATED_AT_$code")?.updatedAt ?: 0L
        val isRecentLocalPassChange = (now - lastLocalPassChangeTime) < 300_000L // 5 minutes immunity window

        val isBogusSheetHash = sheetHash.isBlank() || sheetHash.matches(Regex("^[0-9]{1,3}$")) || sheetHash == ccTarget.toString() || sheetHash == corpTarget.toString() || sheetHash == b2bTarget.toString()
        val hashToUse = if (isRecentLocalPassChange || isBogusSheetHash) existing.passwordHash
                        else if (sheetHash.isNotBlank() && sheetSalt.isNotBlank()) sheetHash
                        else if (sheetHash.isNotBlank()) SecurityUtils.hashPassword(sheetHash, existing.salt.ifBlank { "salt_$code" })
                        else existing.passwordHash

        val saltToUse = if (isRecentLocalPassChange || isBogusSheetHash) existing.salt
                        else if (sheetSalt.isNotBlank() && !sheetSalt.matches(Regex("^[0-9]{1,3}$"))) sheetSalt
                        else existing.salt

        val sheetLat = if (obj.has("lastLatitude")) obj.optDouble("lastLatitude", 0.0) else obj.optDouble("latitude", 0.0)
        val sheetLng = if (obj.has("lastLongitude")) obj.optDouble("lastLongitude", 0.0) else obj.optDouble("longitude", 0.0)
        val sheetAddress = obj.optString("lastLocationAddress", obj.optString("address", "")).trim()
        val sheetLocTimeRaw = obj.optString("lastLocationTime", obj.optString("locationTime", "")).trim()
        val sheetLocTime = if (sheetLocTimeRaw.isNotBlank()) DateUtils.parseDateTime(sheetLocTimeRaw) else null
        val sheetIsOnline = obj.optBoolean("isOnline", false)

        val hasLocationUpdate = (sheetLat != 0.0 && sheetLat != existing.lastLatitude) ||
                                (sheetLng != 0.0 && sheetLng != existing.lastLongitude) ||
                                (sheetAddress.isNotBlank() && sheetAddress != existing.lastLocationAddress) ||
                                (sheetLocTime != null && sheetLocTime != existing.lastLocationTime)

        val hasChanges = existing.name != name || existing.mobile != mobile ||
                         existing.email != email || existing.officeAddress != office ||
                         existing.role != role ||
                         existing.accountStatus != status || hasLocationUpdate ||
                         (obj.has("isOnline") && existing.isOnline != sheetIsOnline) ||
                         (!isRecentLocalPassChange && sheetHash.isNotBlank() && existing.passwordHash != hashToUse)
        if (hasChanges) {
          database.userDao().updateUser(
            existing.copy(
              name = name,
              mobile = mobile,
              email = email,
              officeAddress = office,
              role = role,
              accountStatus = status,
              passwordHash = hashToUse,
              salt = saltToUse,
              lastLatitude = if (sheetLat != 0.0) sheetLat else existing.lastLatitude,
              lastLongitude = if (sheetLng != 0.0) sheetLng else existing.lastLongitude,
              lastLocationAddress = if (sheetAddress.isNotBlank()) sheetAddress else existing.lastLocationAddress,
              lastLocationTime = sheetLocTime ?: existing.lastLocationTime,
              isOnline = if (obj.has("isOnline")) sheetIsOnline else existing.isOnline
            )
          )
          updatedCount++
        }
      } else {
        val sheetLat = if (obj.has("lastLatitude")) obj.optDouble("lastLatitude", 0.0) else obj.optDouble("latitude", 0.0)
        val sheetLng = if (obj.has("lastLongitude")) obj.optDouble("lastLongitude", 0.0) else obj.optDouble("longitude", 0.0)
        val sheetAddress = obj.optString("lastLocationAddress", obj.optString("address", "")).trim()
        val sheetLocTimeRaw = obj.optString("lastLocationTime", obj.optString("locationTime", "")).trim()
        val sheetLocTime = if (sheetLocTimeRaw.isNotBlank()) DateUtils.parseDateTime(sheetLocTimeRaw) else null
        val sheetIsOnline = obj.optBoolean("isOnline", false)

        val (finalHash, finalSalt) = if (sheetHash.isNotBlank() && sheetSalt.isNotBlank()) {
          Pair(sheetHash, sheetSalt)
        } else if (sheetHash.isNotBlank()) {
          // If password was entered directly in plain text in Google Sheet
          val salt = SecurityUtils.generateSalt()
          Pair(SecurityUtils.hashPassword(sheetHash, salt), salt)
        } else {
          val salt = SecurityUtils.generateSalt()
          Pair(SecurityUtils.hashPassword("#123456A", salt), salt)
        }
        val newUser = UserEntity(
          rmCode = code,
          name = name,
          role = role,
          passwordHash = finalHash,
          salt = finalSalt,
          mobile = mobile,
          email = email,
          officeAddress = office,
          accountStatus = status,
          mustChangePassword = false,
          createdAt = now,
          authUid = "AUTH_RM_$code",
          lastLatitude = if (sheetLat != 0.0) sheetLat else null,
          lastLongitude = if (sheetLng != 0.0) sheetLng else null,
          lastLocationAddress = if (sheetAddress.isNotBlank()) sheetAddress else null,
          lastLocationTime = sheetLocTime,
          isOnline = sheetIsOnline
        )
        database.userDao().insertUser(newUser)
        updatedCount++
      }

      val lastLocalTargetChangeTime = database.appSettingDao().getSetting("RM_TARGET_UPDATED_AT_$code")?.updatedAt ?: 0L
      val isRecentLocalTargetChange = (now - lastLocalTargetChangeTime) < 300_000L // 5 minutes immunity window

      val q1Cc = if (obj.has("q1CreditCardTarget")) obj.optInt("q1CreditCardTarget", ccTarget) else ccTarget
      val q1Corp = if (obj.has("q1CorporateCardTarget")) obj.optInt("q1CorporateCardTarget", corpTarget) else corpTarget
      val q1B2b = if (obj.has("q1B2bTarget")) obj.optInt("q1B2bTarget", b2bTarget) else b2bTarget

      val q2Cc = if (obj.has("q2CreditCardTarget")) obj.optInt("q2CreditCardTarget", ccTarget) else ccTarget
      val q2Corp = if (obj.has("q2CorporateCardTarget")) obj.optInt("q2CorporateCardTarget", corpTarget) else corpTarget
      val q2B2b = if (obj.has("q2B2bTarget")) obj.optInt("q2B2bTarget", b2bTarget) else b2bTarget

      val q3Cc = if (obj.has("q3CreditCardTarget")) obj.optInt("q3CreditCardTarget", ccTarget) else ccTarget
      val q3Corp = if (obj.has("q3CorporateCardTarget")) obj.optInt("q3CorporateCardTarget", corpTarget) else corpTarget
      val q3B2b = if (obj.has("q3B2bTarget")) obj.optInt("q3B2bTarget", b2bTarget) else b2bTarget

      val q4Cc = if (obj.has("q4CreditCardTarget")) obj.optInt("q4CreditCardTarget", ccTarget) else ccTarget
      val q4Corp = if (obj.has("q4CorporateCardTarget")) obj.optInt("q4CorporateCardTarget", corpTarget) else corpTarget
      val q4B2b = if (obj.has("q4B2bTarget")) obj.optInt("q4B2bTarget", b2bTarget) else b2bTarget

      val existingTarget = database.rmTargetDao().getTargetForRm(code)
      if (existingTarget == null) {
        database.rmTargetDao().insertOrUpdateTarget(
          RmTargetEntity(
            rmCode = code,
            creditCardTarget = ccTarget,
            corporateCardTarget = corpTarget,
            b2bTarget = b2bTarget,
            q1CreditCardTarget = q1Cc,
            q1CorporateCardTarget = q1Corp,
            q1B2bTarget = q1B2b,
            q2CreditCardTarget = q2Cc,
            q2CorporateCardTarget = q2Corp,
            q2B2bTarget = q2B2b,
            q3CreditCardTarget = q3Cc,
            q3CorporateCardTarget = q3Corp,
            q3B2bTarget = q3B2b,
            q4CreditCardTarget = q4Cc,
            q4CorporateCardTarget = q4Corp,
            q4B2bTarget = q4B2b,
            updatedAt = now
          )
        )
      } else if (!isRecentLocalTargetChange && (obj.has("creditCardTarget") || obj.has("q1CreditCardTarget") || obj.has("corporateCardTarget"))) {
        if (existingTarget.creditCardTarget != ccTarget ||
            existingTarget.corporateCardTarget != corpTarget ||
            existingTarget.b2bTarget != b2bTarget ||
            (obj.has("q1CreditCardTarget") && existingTarget.q1CreditCardTarget != q1Cc) ||
            (obj.has("q2CreditCardTarget") && existingTarget.q2CreditCardTarget != q2Cc) ||
            (obj.has("q3CreditCardTarget") && existingTarget.q3CreditCardTarget != q3Cc) ||
            (obj.has("q4CreditCardTarget") && existingTarget.q4CreditCardTarget != q4Cc)) {
          database.rmTargetDao().insertOrUpdateTarget(
            existingTarget.copy(
              creditCardTarget = ccTarget,
              corporateCardTarget = corpTarget,
              b2bTarget = b2bTarget,
              q1CreditCardTarget = q1Cc,
              q1CorporateCardTarget = q1Corp,
              q1B2bTarget = q1B2b,
              q2CreditCardTarget = q2Cc,
              q2CorporateCardTarget = q2Corp,
              q2B2bTarget = q2B2b,
              q3CreditCardTarget = q3Cc,
              q3CorporateCardTarget = q3Corp,
              q3B2bTarget = q3B2b,
              q4CreditCardTarget = q4Cc,
              q4CorporateCardTarget = q4Corp,
              q4B2bTarget = q4B2b,
              updatedAt = now
            )
          )
          updatedCount++
        }
      }

      // Parse customQuarterTargets from RM object returned from Google Sheets
      if (obj.has("customQuarterTargets") && !isRecentLocalTargetChange) {
        val cqtObj = obj.optJSONObject("customQuarterTargets")
        if (cqtObj != null) {
          val parsedMap = mutableMapOf<String, MutableMap<String, Int>>()
          val qkIter = cqtObj.keys()
          while (qkIter.hasNext()) {
            val qk = qkIter.next().uppercase()
            val inner = cqtObj.optJSONObject(qk)
            if (inner != null) {
              val im = mutableMapOf<String, Int>()
              val ikIter = inner.keys()
              while (ikIter.hasNext()) {
                val crit = ikIter.next()
                val normCrit = normalizeCriteria(crit)
                val targetVal = inner.optInt(crit, 0)
                val curVal = im[normCrit] ?: 0
                im[normCrit] = if (targetVal > 0) targetVal else curVal
              }
              parsedMap[qk] = im
            }
          }
          if (parsedMap.isNotEmpty()) {
            val allQKey = "RM_CUSTOM_TARGETS_ALL_QUARTERS_$code"
            val rootObj = org.json.JSONObject()
            parsedMap.forEach { (q, m) ->
              rootObj.put(q, org.json.JSONObject(m))
              val qKey = if (q.equals("ALL", true)) "RM_CUSTOM_TARGETS_$code" else "RM_CUSTOM_TARGETS_${code}_$q"
              database.appSettingDao().insertOrUpdateSetting(
                AppSettingEntity(qKey, org.json.JSONObject(m).toString(), "GoogleSheets_Universal", now)
              )
            }
            database.appSettingDao().insertOrUpdateSetting(
              AppSettingEntity(allQKey, rootObj.toString(), "GoogleSheets_Universal", now)
            )
          }
        }
      }

      // Update universal TARGET_CRITERIA_LIST if new criteria were found in sheet headers
      if (obj.has("allCriteria")) {
        val arr = obj.optJSONArray("allCriteria")
        if (arr != null && arr.length() > 0) {
          val critList = mutableListOf<String>()
          for (ci in 0 until arr.length()) {
            val cName = normalizeCriteria(arr.optString(ci).trim())
            if (cName.isNotBlank()) critList.add(cName)
          }
          if (critList.isNotEmpty()) {
            val existingCritStr = database.appSettingDao().getSetting("TARGET_CRITERIA_LIST")?.settingValue ?: ""
            val existingCrits = existingCritStr.split(",").map { normalizeCriteria(it.trim()) }.filter { it.isNotBlank() }
            val mergedCrits = (existingCrits + critList).distinctBy { it.lowercase() }
            if (mergedCrits.size > existingCrits.distinctBy { it.lowercase() }.size) {
              database.appSettingDao().insertOrUpdateSetting(
                AppSettingEntity("TARGET_CRITERIA_LIST", mergedCrits.joinToString(","), "GoogleSheets_Universal", now)
              )
            }
          }
        }
      }
    }
    return updatedCount
  }

  private suspend fun processSheetSettings(sheetSettingsJson: JSONArray): Int {
    var updatedCount = 0
    val now = DateUtils.currentDhakaMillis()
    for (i in 0 until sheetSettingsJson.length()) {
      val obj = sheetSettingsJson.optJSONObject(i) ?: continue
      val key = obj.optString("settingKey").trim()
      val value = obj.optString("settingValue").trim()
      if (key.isBlank()) continue

      // RM targets and assigned criteria must NEVER be read from Universal_Settings
      if (key.startsWith("RM_CUSTOM_TARGETS") || key.startsWith("RM_ASSIGNED_CRITERIA") || key.startsWith("RM_TARGET_")) {
        continue
      }

      val existing = database.appSettingDao().getSetting(key)
      val wasRecentlyEditedLocally = existing != null && (now - existing.updatedAt < 60_000L) && (existing.updatedBy != "GoogleSheets_Universal")
      if (wasRecentlyEditedLocally && !key.startsWith("deleted_")) {
        continue
      }

      if (key.equals("deleted_file_ids", true)) {
        val delList = value.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
        val currentDel = existing?.settingValue ?: ""
        val currentList = currentDel.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() }
        val merged = (currentList + delList + deletedFileIdsCache).distinct()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_file_ids", merged.joinToString(","), "GoogleSheets_Universal", now)
        )
        deletedFileIdsCache.addAll(merged)
        for (delId in merged) {
          val f = database.customerFileDao().getFileById(delId) ?: database.customerFileDao().getFileByAnyId(delId)
          if (f != null && !f.isDeleted) {
            database.customerFileDao().softDeleteFile(f.fileId, "GoogleSheets_Universal_Sync", now)
          }
        }
      } else if (key.equals("deleted_doc_ids", true)) {
        val delList = value.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val currentDel = existing?.settingValue ?: ""
        val currentList = currentDel.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val merged = (currentList + delList + deletedDocIdsCache.map { it.uppercase() }).distinct()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_doc_ids", merged.joinToString(","), "GoogleSheets_Universal", now)
        )
        deletedDocIdsCache.addAll(merged)
        for (docId in merged) {
          val d = database.importantDocumentDao().getDocumentById(docId)
          if (d != null) {
            database.importantDocumentDao().softDeleteDocument(d.docId, now)
            database.importantDocumentDao().permanentDeleteDocument(d.docId)
          }
        }
      } else if (key.equals("deleted_event_ids", true)) {
        val delList = value.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val currentDel = existing?.settingValue ?: ""
        val currentList = currentDel.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val merged = (currentList + delList + deletedEventIdsCache.map { it.uppercase() }).distinct()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_event_ids", merged.joinToString(","), "GoogleSheets_Universal", now)
        )
        deletedEventIdsCache.addAll(merged)
        for (evtId in merged) {
          database.communicationDao().deleteEvent(evtId)
          database.communicationDao().deleteResponsesForEvent(evtId)
          database.communicationDao().deleteMessagesByEventId(evtId)
        }
      } else if (key.equals("deleted_chat_ids", true)) {
        val delList = value.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val currentDel = existing?.settingValue ?: ""
        val currentList = currentDel.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val merged = (currentList + delList + deletedChatIdsCache.map { it.uppercase() }).distinct()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_chat_ids", merged.joinToString(","), "GoogleSheets_Universal", now)
        )
        deletedChatIdsCache.addAll(merged)
        for (chatId in merged) {
          database.communicationDao().deleteMessage(chatId)
        }
      } else if (key.equals("deleted_sms_ids", true)) {
        val delList = value.split(",").map { it.trim() }.filter { it.isNotBlank() && it.length >= 10 }
        val currentDel = existing?.settingValue ?: ""
        val currentList = currentDel.split(",").map { it.trim() }.filter { it.isNotBlank() && it.length >= 10 }
        val merged = (currentList + delList + deletedSmsIdsCache).distinct()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_sms_ids", merged.joinToString(","), "GoogleSheets_Universal", now)
        )
        deletedSmsIdsCache.addAll(merged)
        // Local notifications must never be deleted by arbitrary foreign autoincrement ID
      } else if (key.equals("deleted_rm_codes", true)) {
        val delList = value.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val currentDel = existing?.settingValue ?: ""
        val currentList = currentDel.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val merged = (currentList + delList + deletedRmCodesCache).distinct()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_rm_codes", merged.joinToString(","), "GoogleSheets_Universal", now)
        )
        deletedRmCodesCache.addAll(merged)
        for (rm in merged) {
          database.userDao().deleteUser(rm)
          database.rmTargetDao().deleteTargetForRm(rm)
        }
      } else if (key.equals("deleted_preset_keys", true)) {
        val delList = value.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val currentDel = existing?.settingValue ?: ""
        val currentList = currentDel.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }
        val merged = (currentList + delList + deletedPresetKeysCache.map { it.uppercase() }).distinct()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_preset_keys", merged.joinToString(","), "GoogleSheets_Universal", now)
        )
        deletedPresetKeysCache.addAll(merged)
        for (pKey in merged) {
          database.appSettingDao().deleteSetting(pKey)
          val friendly = pKey.removePrefix("CHECKLIST_CUSTOM_").replace("_", " ")
          database.appSettingDao().deleteSetting(friendly)
        }
      } else if (key.equals("deleted_attachment_ids", true)) {
        val delList = value.split(",").map { it.trim() }.filter { it.isNotBlank() }
        val currentDel = existing?.settingValue ?: ""
        val currentList = currentDel.split(",").map { it.trim() }.filter { it.isNotBlank() }
        val merged = (currentList + delList + deletedAttachmentIdsCache).distinct()
        database.appSettingDao().insertOrUpdateSetting(
          AppSettingEntity("deleted_attachment_ids", merged.joinToString(","), "GoogleSheets_Universal", now)
        )
        deletedAttachmentIdsCache.addAll(merged)
        deletedAttachmentIdsCache.addAll(merged.map { it.uppercase() })
        for (attId in merged) {
          database.fileAttachmentDao().deleteAttachment(attId)
          database.fileAttachmentDao().deleteAttachment(attId.uppercase())
          database.fileAttachmentDao().deleteAttachment(attId.lowercase())
        }
      } else {
        val delPresetsSetting = database.appSettingDao().getSetting("deleted_preset_keys")?.settingValue ?: ""
        val delPresetSet = (delPresetsSetting.split(",").map { it.trim().uppercase() } + deletedPresetKeysCache.map { it.uppercase() }).filter { it.isNotBlank() }.toSet()
        val keyUpper = key.uppercase()
        val friendlyName = key.removePrefix("CHECKLIST_CUSTOM_").removePrefix("CHECKLIST_PRESET_").replace("_", " ").trim()

        if (keyUpper in delPresetSet || friendlyName.uppercase() in delPresetSet) {
          database.appSettingDao().deleteSetting(key)
          database.appSettingDao().deleteSetting(friendlyName)
          continue
        }

        if (key.equals("APP_ACTIVE_THEME", true) ||
            key.equals("UI_FONT_STYLE", true) ||
            key.equals("UI_FONT_COLOR", true) ||
            key.equals("UI_TEXT_SCALE", true)) {
          val prefKey = if (key.equals("APP_ACTIVE_THEME", true)) "app_active_theme" else key.lowercase()
          try {
            context?.getSharedPreferences("theme_prefs", Context.MODE_PRIVATE)
              ?.edit()?.putString(prefKey, value)?.apply()
          } catch (_: Exception) {}
        }

        // Sanitize incoming CHECKLIST_CUSTOM_PRESETS_LIST to strip out deleted presets and rogue settings
        val valueToSave = if (key == "CHECKLIST_CUSTOM_PRESETS_LIST") {
          try {
            val raw = value.trim()
            val arr = if (raw.startsWith("[")) org.json.JSONArray(raw) else org.json.JSONArray(raw.split(",").map { it.trim().trim('"', '[', ']') })
            val clean = mutableListOf<String>()
            for (ci in 0 until arr.length()) {
              val itm = arr.getString(ci).trim().trim('"', '[', ']')
              val itmUpper = itm.uppercase()
              val itmKey1 = "CHECKLIST_CUSTOM_" + itm.replace("\\s+".toRegex(), "_").uppercase()
              val itmKey2 = "CHECKLIST_PRESET_" + itm.replace("\\s+".toRegex(), "_").uppercase()
              val isBogus = listOf("THEME", "SCALE", "FONT", "COLOR", "STYLE", "STATUS", "PASSWORD", "APP_NAME").any { itmUpper.contains(it) }
              val isDeleted = itmUpper in delPresetSet || itmKey1 in delPresetSet || itmKey2 in delPresetSet
              if (!isBogus && !isDeleted && itm.isNotBlank()) {
                clean.add(itm)
              }
            }
            org.json.JSONArray(clean.distinct()).toString()
          } catch (_: Exception) { value }
        } else value

        val isIconOrBannerKey = key.equals("app_custom_icon_url", true) ||
          key.equals("App Icon", true) || key.equals("app_icon", true) || key.equals("App Logo", true) ||
          key.equals("dashboard_banner_background_url", true)
        if (isIconOrBannerKey) {
          val trimmedMediaVal = valueToSave.trim()
          val isForeignLocalPath = trimmedMediaVal.startsWith("/data/", true) ||
            trimmedMediaVal.startsWith("/storage/", true) ||
            trimmedMediaVal.startsWith("content://", true) ||
            trimmedMediaVal.startsWith("file://", true)
          if (isForeignLocalPath) {
            continue
          }
        }

        val normalizedValueToSave = if (isIconOrBannerKey && valueToSave.trim().startsWith("http", true)) {
          val trimmedMediaVal = valueToSave.trim()
          when {
            trimmedMediaVal.contains("lh3.googleusercontent.com", true) -> trimmedMediaVal
            trimmedMediaVal.contains("drive.google.com", true) || trimmedMediaVal.contains("docs.google.com", true) ->
              com.example.util.AttachmentHelper.getGoogleDriveDirectCdnUrl(trimmedMediaVal)
            else -> trimmedMediaVal
          }
        } else {
          valueToSave
        }

        if (existing == null || existing.settingValue != normalizedValueToSave) {
          database.appSettingDao().insertOrUpdateSetting(
            AppSettingEntity(
              settingKey = key,
              settingValue = normalizedValueToSave,
              updatedBy = "GoogleSheets_Universal",
              updatedAt = now
            )
          )

          // Keep Checklist Header & Footer synchronized between friendly and legacy keys
          if (key.equals("Checklist Header", true)) {
            database.appSettingDao().insertOrUpdateSetting(
              AppSettingEntity("CHECKLIST_HEADER_TEMPLATE", value, "GoogleSheets_Universal", now)
            )
          } else if (key.equals("CHECKLIST_HEADER_TEMPLATE", true)) {
            database.appSettingDao().insertOrUpdateSetting(
              AppSettingEntity("Checklist Header", value, "GoogleSheets_Universal", now)
            )
          } else if (key.equals("Checklist Footer", true)) {
            database.appSettingDao().insertOrUpdateSetting(
              AppSettingEntity("CHECKLIST_REGARDS_TEMPLATE", value, "GoogleSheets_Universal", now)
            )
          } else if (key.equals("CHECKLIST_REGARDS_TEMPLATE", true)) {
            database.appSettingDao().insertOrUpdateSetting(
              AppSettingEntity("Checklist Footer", value, "GoogleSheets_Universal", now)
            )
          } else if (key.equals("App Name", true) || key.equals("app_name", true) || key.equals("Application Name", true) || key.equals("app_custom_name", true)) {
            database.appSettingDao().insertOrUpdateSetting(
              AppSettingEntity("app_custom_name", value, "GoogleSheets_Universal", now)
            )
          } else if (key.equals("App Icon", true) || key.equals("app_icon", true) || key.equals("App Logo", true) || key.equals("app_custom_icon_url", true)) {
            if (!key.equals("app_custom_icon_url", false)) {
              database.appSettingDao().insertOrUpdateSetting(
                AppSettingEntity("app_custom_icon_url", normalizedValueToSave, "GoogleSheets_Universal", now)
              )
            }
          } else if (key.startsWith("CHECKLIST_PRESET_") || key.startsWith("CHECKLIST_CUSTOM_")) {
            val nonKeywords = listOf("THEME", "SCALE", "FONT", "COLOR", "STYLE", "STATUS", "PASSWORD", "APP_NAME")
            val isRogue = nonKeywords.any { friendlyName.uppercase().contains(it) || keyUpper.contains(it) }
            if (!isRogue &&
                key != "CHECKLIST_CUSTOM_PRESETS_LIST" && key != "CHECKLIST_PRESETS_VISIBILITY" &&
                key != "CHECKLIST_CORP_COMPANY_DOCS" && key != "CHECKLIST_CORP_EMPLOYEE_DOCS" &&
                key != "CHECKLIST_SALARIED_DOCS" && key != "CHECKLIST_BUSINESS_DOCS" &&
                key != "CHECKLIST_LOAN_DOCS" && key != "CHECKLIST_ENHANCE_DOCS" &&
                key != "CHECKLIST_HEADER_TEMPLATE" && key != "CHECKLIST_REGARDS_TEMPLATE") {
              if (friendlyName.uppercase() !in delPresetSet && keyUpper !in delPresetSet) {
                val existingCustom = database.appSettingDao().getSetting("CHECKLIST_CUSTOM_PRESETS_LIST")?.settingValue ?: ""
                val customList = try {
                  val arr = org.json.JSONArray(existingCustom)
                  (0 until arr.length()).map { arr.getString(it).trim().trim('"', '[', ']') }
                } catch (_: Exception) {
                  existingCustom.split(",").map { it.trim().trim('"', '[', ']') }
                }.filter { it.isNotBlank() }
                if (friendlyName !in customList) {
                  val updatedList = (customList + friendlyName).filter { it.uppercase() !in delPresetSet }.distinct()
                  database.appSettingDao().insertOrUpdateSetting(
                    AppSettingEntity("CHECKLIST_CUSTOM_PRESETS_LIST", org.json.JSONArray(updatedList).toString(), "GoogleSheets_Universal", now)
                  )
                }
              }
            }
          }
          updatedCount++
        }
      }
    }
    return updatedCount
  }

  private suspend fun processSheetAttachments(sheetAttsJson: JSONArray): Int {
    var count = 0
    val delAttsSetting = database.appSettingDao().getSetting("deleted_attachment_ids")?.settingValue ?: ""
    val deletedAttIds = (delAttsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() } + deletedAttachmentIdsCache.map { it.uppercase() }).toSet()
    for (delId in deletedAttIds) {
      database.fileAttachmentDao().deleteAttachment(delId)
      database.fileAttachmentDao().deleteAttachment(delId.lowercase())
    }

    for (i in 0 until sheetAttsJson.length()) {
      val obj = sheetAttsJson.optJSONObject(i) ?: continue
      val attId = obj.optString("attachmentId").trim()
      val fileId = obj.optString("fileId").trim()
      if (attId.isBlank() || fileId.isBlank() || attId.uppercase() in deletedAttIds || attId in deletedAttachmentIdsCache) {
        if (attId.isNotBlank()) {
          database.fileAttachmentDao().deleteAttachment(attId)
          database.fileAttachmentDao().deleteAttachment(attId.uppercase())
        }
        continue
      }

      val fileName = obj.optString("fileName", "photo.jpg").trim()
      val category = obj.optString("category", "General").trim()
      val fileSize = obj.optLong("fileSize", obj.optLong("fileSizeBytes", 1024L))
      val uploadedBy = obj.optString("uploadedBy", "RM").trim()
      val uploadedAt = DateUtils.parseDateTime(obj.optString("uploadedAt")) ?: DateUtils.currentDhakaMillis()
      val fileUri = obj.optString("fileUri", obj.optString("driveLink", "")).trim()
      val storagePath = obj.optString("storagePath", fileUri).trim()

      val existing = database.fileAttachmentDao().getAttachmentById(attId)
      if (existing == null) {
        val entity = FileAttachmentEntity(
          attachmentId = attId,
          fileId = fileId,
          category = category,
          fileName = fileName,
          fileType = if (fileName.endsWith(".pdf", ignoreCase = true)) "application/pdf" else "image/jpeg",
          storagePath = if (storagePath.isNotBlank()) storagePath else fileUri,
          fileUri = fileUri,
          fileSizeBytes = fileSize,
          uploadedBy = uploadedBy,
          uploadedAt = uploadedAt
        )
        database.fileAttachmentDao().insertAttachment(entity)
        count++
      } else if (fileUri.startsWith("http") && !existing.fileUri.startsWith("http")) {
        database.fileAttachmentDao().insertAttachment(
          existing.copy(
            fileUri = fileUri,
            storagePath = if (storagePath.isNotBlank()) storagePath else fileUri
          )
        )
        count++
      }
    }
    return count
  }

  private suspend fun processSheetDocuments(sheetDocsJson: JSONArray): Int {
    var count = 0
    val now = DateUtils.currentDhakaMillis()
    val delDocsSetting = database.appSettingDao().getSetting("deleted_doc_ids")?.settingValue ?: ""
    val deletedDocIds = (delDocsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() } + deletedDocIdsCache.map { it.uppercase() }).toSet()

    // 1. Immediately delete any local documents in deletedDocIds
    for (delId in deletedDocIds) {
      val d = database.importantDocumentDao().getDocumentById(delId)
      if (d != null) {
        database.importantDocumentDao().softDeleteDocument(d.docId, now)
        database.importantDocumentDao().permanentDeleteDocument(d.docId)
      }
    }

    // 2. Gather active sheet doc IDs
    val activeSheetDocIds = HashSet<String>()
    for (i in 0 until sheetDocsJson.length()) {
      val obj = sheetDocsJson.optJSONObject(i) ?: continue
      val did = obj.optString("docId").trim().uppercase()
      if (did.isNotBlank() && did !in deletedDocIds && did !in deletedDocIdsCache) activeSheetDocIds.add(did)
    }

    // 3. Reconcile with local database: If sheet returned active documents, any local document marked isSynced that is no longer in sheetDocsJson should be removed!
    if (sheetDocsJson.length() > 0) {
      val localDocs = database.importantDocumentDao().getAllActiveDocuments()
      for (ld in localDocs) {
        if (ld.isSynced && ld.docId.trim().uppercase() !in activeSheetDocIds) {
          database.importantDocumentDao().softDeleteDocument(ld.docId, now)
          database.importantDocumentDao().permanentDeleteDocument(ld.docId)
        }
      }
    }

    // 4. Upsert valid active documents from Google Sheets
    for (i in 0 until sheetDocsJson.length()) {
      val obj = sheetDocsJson.optJSONObject(i) ?: continue
      val docId = obj.optString("docId").trim()
      if (docId.isBlank() || docId.uppercase() in deletedDocIds || docId in deletedDocIdsCache || docId.lowercase() in deletedDocIdsCache) continue

      val existingDoc = database.importantDocumentDao().getDocumentById(docId)
      if (existingDoc != null && existingDoc.isDeleted) continue

      val title = obj.optString("title", "Document").trim()
      val category = obj.optString("category", "Policies & Circulars").trim()
      val description = obj.optString("description", "").trim()
      val fileName = obj.optString("fileName", "$title.pdf").trim()
      val fileType = obj.optString("fileType", "application/pdf").trim()
      val fileSizeBytes = obj.optLong("fileSizeBytes", 1024L)
      val fileUri = obj.optString("fileUri", "").trim().ifBlank { existingDoc?.fileUri ?: "" }
      val storagePath = obj.optString("storagePath", "").trim().ifBlank { existingDoc?.storagePath ?: "" }
      val uploadedBy = obj.optString("uploadedBy", "ADMIN").trim()
      val uploaderName = obj.optString("uploaderName", "Bank Official").trim()
      val uploaderRole = obj.optString("uploaderRole", "ADMIN").trim()
      val createdAt = DateUtils.parseDateTime(obj.optString("createdAt")) ?: (existingDoc?.createdAt ?: now)
      val updatedAt = DateUtils.parseDateTime(obj.optString("updatedAt")) ?: now

      val entity = com.example.data.model.ImportantDocumentEntity(
        docId = docId,
        title = title,
        category = category,
        description = description,
        fileName = fileName,
        fileType = fileType,
        fileSizeBytes = fileSizeBytes,
        fileUri = fileUri,
        storagePath = storagePath,
        uploadedBy = uploadedBy,
        uploaderName = uploaderName,
        uploaderRole = uploaderRole,
        createdAt = createdAt,
        updatedAt = updatedAt,
        isDeleted = false,
        isSynced = true
      )
      database.importantDocumentDao().insertDocument(entity)
      count++

      // Universal Company Profile Workbook Sync: If cloud has an updated master workbook, download and apply
      val isCompanyDoc = docId.equals("DOC_COMPANY_PROFILE_MASTER", ignoreCase = true) ||
        category.contains("Company", ignoreCase = true) ||
        category.contains("Profile", ignoreCase = true) ||
        category.contains("কোম্পানি", ignoreCase = true) ||
        title.contains("Company", ignoreCase = true) ||
        title.contains("Profile", ignoreCase = true) ||
        title.contains("কোম্পানি", ignoreCase = true) ||
        title.contains("Payroll", ignoreCase = true) ||
        fileName.contains("Company", ignoreCase = true) ||
        fileName.contains("Profile", ignoreCase = true) ||
        fileName.contains("কোম্পানি", ignoreCase = true) ||
        (fileName.endsWith(".xlsx", ignoreCase = true) || fileName.endsWith(".xls", ignoreCase = true) || fileName.endsWith(".csv", ignoreCase = true))

      if (isCompanyDoc) {
        val currentUploadedAt = _companyWorkbookFlow.value.uploadedAt
        if (currentUploadedAt == 0L || updatedAt > currentUploadedAt || _companyWorkbookFlow.value.fileName.startsWith("Sample_")) {
          applicationScope.launch(Dispatchers.IO) {
            downloadAndUpdateCompanyWorkbook(
              fileUri = fileUri,
              storagePath = storagePath,
              fileName = fileName,
              uploaderName = uploaderName,
              updatedAt = updatedAt
            )
          }
        }
      }
    }
    return count
  }

  private suspend fun processSheetSmsNotifications(sheetSmsJson: JSONArray): Int {
    var count = 0
    val currentUser = authRepository.currentUser.value
    val dbLastRm = database.appSettingDao().getSetting("last_logged_rm_code")?.settingValue?.trim()?.uppercase() ?: ""
    val userRmCode = (currentUser?.rmCode?.trim()?.uppercase() ?: "").ifBlank { dbLastRm }
    val effectiveUser = if (currentUser != null) currentUser else if (userRmCode.isNotBlank()) database.userDao().getUser(userRmCode) else null
    val isPrivileged = effectiveUser?.role == "ADMIN" || effectiveUser?.role == "MENTOR"
    val now = DateUtils.currentDhakaMillis()

    val delSmsSetting = database.appSettingDao().getSetting("deleted_sms_ids")?.settingValue ?: ""
    val deletedSmsIdSet = (delSmsSetting.split(",").map { it.trim() }.filter { it.isNotBlank() } + deletedSmsIdsCache).toSet()
    val lastClearedTimeStr = if (userRmCode.isNotBlank()) {
      database.appSettingDao().getSetting("last_cleared_sms_timestamp_$userRmCode")?.settingValue ?: "0"
    } else {
      "0"
    }
    val lastClearedTime = lastClearedTimeStr.toLongOrNull() ?: 0L

    val notifPrefs = context?.getSharedPreferences("notification_prefs", Context.MODE_PRIVATE)
    val permDeletedKeys = (notifPrefs?.getStringSet("permanently_deleted_sms_keys", emptySet()) ?: emptySet()) + deletedSmsIdSet
    val seenSmsKeys = (notifPrefs?.getStringSet("seen_sms_signatures", emptySet()) ?: emptySet()).toMutableSet()

    for (i in 0 until sheetSmsJson.length()) {
      val obj = sheetSmsJson.optJSONObject(i) ?: continue
      val smsId = obj.optString("id", "").trim()
      val recipientRm = obj.optString("recipientRmCode").trim().uppercase()
      val messageText = obj.optString("messageText", "").trim()
      val rawSentTime = obj.optString("sentTimestamp", "").trim()
      val sentTime = DateUtils.parseDateTime(rawSentTime) ?: 0L
      val targetId = obj.optString("targetId", "").trim()

      val dedupeSignature = "${recipientRm}_${targetId}_${messageText.take(25).hashCode()}"

      if (smsId.isNotBlank() && smsId in permDeletedKeys) continue
      if (dedupeSignature in permDeletedKeys || rawSentTime in permDeletedKeys) continue

      if (recipientRm.isBlank() || messageText.isBlank()) continue

      // If user previously cleared SMS at or after this time, do NOT resurrect or notify
      if (lastClearedTime > 0L && sentTime > 0L && sentTime <= lastClearedTime) {
        continue
      }

      // Check if duplicate in local database within recent window (prevent duplicate notifications)
      val dedupeAfter = if (sentTime > 0L) (sentTime - 15 * 60 * 1000L) else (now - 30 * 60 * 1000L)
      val matchCount = database.smsNotificationDao().countRecentMatchingSms(recipientRm, messageText, dedupeAfter)
      val globalMatch = database.smsNotificationDao().countRecentGlobalMatchingSms(messageText, dedupeAfter)
      val recipientName = obj.optString("recipientName", "").trim()
      val recipientMobile = obj.optString("recipientMobile", "").trim()
      val triggeredRole = obj.optString("triggeredByRole", "SYSTEM").trim()
      val triggeredCode = obj.optString("triggeredByCode", "").trim()
      val actionType = obj.optString("actionType", "UPDATE").trim()
      val status = obj.optString("status", "DELIVERED").trim()

      if (matchCount == 0 && globalMatch == 0) {
        val entity = SmsNotificationEntity(
          recipientRmCode = recipientRm,
          recipientMobile = recipientMobile,
          recipientName = recipientName,
          triggeredByRole = triggeredRole,
          triggeredByCode = triggeredCode,
          actionType = actionType,
          targetType = "SYNC_ALERT",
          fileId = targetId.ifBlank { null },
          customerName = obj.optString("customerName").ifBlank { null },
          messageText = messageText,
          sentTimestamp = if (sentTime > 0L) sentTime else now,
          status = status,
          isRead = false
        )
        database.smsNotificationDao().insertSms(entity)
        count++

        if (smsId.isNotBlank()) seenSmsKeys.add(smsId)
        seenSmsKeys.add(dedupeSignature)
        if (rawSentTime.isNotBlank()) seenSmsKeys.add(rawSentTime)
      }

      // DEVICE NOTIFICATION RULES:
      // 1. Initial sync seeds historical records as shown so old items don't buzz the phone.
      // 2. Any SMS arriving within 24 hours that hasn't been shown alerts the device with high priority.
      // 3. Delivers reliably even when the app was closed or off.
      val isInitialSyncDone = database.appSettingDao().getSetting("is_initial_sync_done")?.settingValue == "true"
      val isRecent = sentTime <= 0L || (now - sentTime) < 24 * 60 * 60 * 1000L
      val notifKey = "sms_notif_${smsId.ifBlank { "${recipientRm}_${rawSentTime}_${actionType}_${messageText.take(20).hashCode()}" }}"
      val cleanTitle = "$triggeredRole $triggeredCode".removePrefix("SMS / Team Hub: ").removePrefix("SMS: ").trim()
      val contentDedupeKey = "notif_${cleanTitle.take(30)}_${messageText.trim().take(40).hashCode()}"

      val shouldNotifyAdmin = isPrivileged && (actionType == "NEW_FILE" || recipientRm == userRmCode || recipientRm == "ADMIN" || recipientRm == "MENTOR" || recipientRm == "ALL") && triggeredCode != userRmCode && isRecent
      val shouldNotifyRm = !isPrivileged && (recipientRm == userRmCode || recipientRm == "ALL") && triggeredCode != userRmCode && isRecent

      if ((shouldNotifyAdmin || shouldNotifyRm) && isRecent) {
        context?.let { ctx ->
          if (!isInitialSyncDone) {
            NotificationHelper.markNotificationShown(ctx, notifKey)
            NotificationHelper.markNotificationShown(ctx, contentDedupeKey)
          } else if (NotificationHelper.hasNotificationBeenShown(ctx, notifKey) || NotificationHelper.hasNotificationBeenShown(ctx, contentDedupeKey)) {
            // Already notified via FCM or previous sync
            NotificationHelper.markNotificationShown(ctx, notifKey)
            NotificationHelper.markNotificationShown(ctx, contentDedupeKey)
          } else {
            NotificationHelper.markNotificationShown(ctx, notifKey)
            NotificationHelper.markNotificationShown(ctx, contentDedupeKey)
            if (shouldNotifyAdmin) {
              if (actionType == "NEW_FILE") {
                val rmUser = database.userDao().getUser(triggeredCode)
                val rmDisplayName = rmUser?.name ?: recipientName.ifBlank { triggeredCode }
                NotificationHelper.sendAdminNewFileNotification(
                  context = ctx,
                  rmCode = triggeredCode,
                  rmName = rmDisplayName,
                  fileId = targetId,
                  customerName = obj.optString("customerName", "Customer File"),
                  productType = obj.optString("productType", "Loan/Card")
                )
              } else {
                NotificationHelper.sendIncomingSmsNotification(
                  context = ctx,
                  senderTitle = cleanTitle,
                  messageText = messageText,
                  dedupeKey = contentDedupeKey
                )
              }
            } else {
              // Recipient is RM
              if (actionType == "EVENT") {
                NotificationHelper.sendNewEventNotification(
                  context = ctx,
                  eventTitle = targetId.ifBlank { "Team Event" },
                  creatorName = triggeredRole,
                  targetDate = DateUtils.formatDateOnly(sentTime)
                )
              } else if (actionType == "TRANSFER" || actionType == "UPDATE") {
                NotificationHelper.sendRmFileUpdateNotification(
                  context = ctx,
                  targetRmCode = recipientRm,
                  ccNumber = targetId,
                  customerName = recipientName,
                  changeDetails = messageText,
                  updatedByRole = triggeredRole
                )
              } else {
                NotificationHelper.sendIncomingSmsNotification(
                  context = ctx,
                  senderTitle = "$triggeredRole $triggeredCode",
                  messageText = messageText
                )
              }
            }
          }
        }
      }
    }
    try {
      notifPrefs?.edit()?.putStringSet("seen_sms_signatures", seenSmsKeys.toList().takeLast(1000).toSet())?.apply()
    } catch (_: Exception) {}
    return count
  }

  private suspend fun processSheetLocations(sheetLocationsJson: JSONArray): Int {
    var count = 0
    val now = DateUtils.currentDhakaMillis()
    for (i in 0 until sheetLocationsJson.length()) {
      val obj = sheetLocationsJson.optJSONObject(i) ?: continue
      val rmCode = obj.optString("rmCode").trim().uppercase()
      if (rmCode.isBlank()) continue
      val userName = obj.optString("userName", rmCode).trim()
      val lat = obj.optDouble("latitude", 0.0)
      val lng = obj.optDouble("longitude", 0.0)
      val address = obj.optString("address", "").trim()
      val timeStr = obj.optString("timestamp").trim()
      val timestamp = if (timeStr.isNotBlank()) DateUtils.parseDateTime(timeStr) ?: now else now
      val source = obj.optString("sourceAction", "GPS").trim()

      if (lat != 0.0 || lng != 0.0 || address.isNotBlank()) {
        database.userLocationLogDao().insertLocationLog(
          com.example.data.model.UserLocationLogEntity(
            rmCode = rmCode,
            userName = userName,
            latitude = lat,
            longitude = lng,
            address = address,
            sourceAction = source,
            timestamp = timestamp
          )
        )
        val user = database.userDao().getUser(rmCode)
        if (user != null && (user.lastLocationTime == null || timestamp >= user.lastLocationTime)) {
          database.userDao().updateUserLocation(rmCode, lat, lng, address, timestamp)
        }
        count++
      }
    }
    return count
  }

  private suspend fun processSheetChatMessages(sheetChatJson: JSONArray): Int {
    var count = 0
    val now = DateUtils.currentDhakaMillis()
    val delEventsSetting = database.appSettingDao().getSetting("deleted_event_ids")?.settingValue ?: ""
    val deletedEventIds = delEventsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }.toSet()
    val delChatsSetting = database.appSettingDao().getSetting("deleted_chat_ids")?.settingValue ?: ""
    val deletedChatIds = delChatsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }.toSet()

    val currentUser = authRepository.currentUser.value
    val dbLastRm = database.appSettingDao().getSetting("last_logged_rm_code")?.settingValue?.trim()?.uppercase() ?: ""
    val userRmCode = (currentUser?.rmCode?.trim()?.uppercase() ?: "").ifBlank { dbLastRm }

    for (i in 0 until sheetChatJson.length()) {
      val obj = sheetChatJson.optJSONObject(i) ?: continue
      val id = obj.optString("id").trim()
      if (id.isBlank() || id in deletedChatIds || id.uppercase() in deletedChatIds || id in localDeletedChatIdsCache || id.uppercase() in localDeletedChatIdsCache) continue
      val eventId = obj.optString("eventId").trim().ifBlank { null }
      if (eventId != null && (eventId in deletedEventIds || eventId.uppercase() in deletedEventIds || "EVENT_$eventId" in deletedChatIds || "EVENT_${eventId.uppercase()}" in deletedChatIds)) continue

      val senderRmCode = obj.optString("senderRmCode").trim()
      val senderName = obj.optString("senderName", "Officer").trim()
      val senderRole = obj.optString("senderRole", "RM").trim()
      val recipientRmCode = obj.optString("recipientRmCode").trim().ifBlank { null }
      val messageText = obj.optString("messageText").trim()
      val timestamp = DateUtils.parseDateTime(obj.optString("timestamp")) ?: now
      val messageType = obj.optString("messageType", "TEXT").trim()
      val attachmentUrl = obj.optString("attachmentUrl").trim().ifBlank { null }
      val replyToMessageId = obj.optString("replyToMessageId").trim().ifBlank { null }
      val replyToSenderName = obj.optString("replyToSenderName").trim().ifBlank { null }
      val replyToText = obj.optString("replyToText").trim().ifBlank { null }

      if (messageType == "EVENT" && deletedEventIds.any { dEvt -> messageText.contains(dEvt, ignoreCase = true) }) continue

      val isExisting = database.communicationDao().getMessageById(id) != null
      val entity = com.example.data.model.ChatMessageEntity(
        id = id,
        senderRmCode = senderRmCode,
        senderName = senderName,
        senderRole = senderRole,
        recipientRmCode = recipientRmCode,
        messageText = messageText,
        timestamp = timestamp,
        messageType = messageType,
        eventId = eventId,
        attachmentUrl = attachmentUrl,
        replyToMessageId = replyToMessageId,
        replyToSenderName = replyToSenderName,
        replyToText = replyToText
      )
      database.communicationDao().insertMessage(entity)
      count++

      // High-priority device notification for incoming chat messages & photos
      val isInitialSyncDone = database.appSettingDao().getSetting("is_initial_sync_done")?.settingValue == "true"
      val isRecent = (now - timestamp) < 24 * 60 * 60 * 1000L
      val notifKey = "chat_msg_$id"
      val isForMe = recipientRmCode.isNullOrBlank() || recipientRmCode.equals(userRmCode, ignoreCase = true)
      if (!isExisting && isRecent && senderRmCode != userRmCode && isForMe) {
        context?.let { ctx ->
          val rawTitle = if (recipientRmCode.isNullOrBlank()) "Team Hub: $senderName ($senderRole)" else "$senderName ($senderRole)"
          val cleanTitle = rawTitle.removePrefix("SMS / Team Hub: ").removePrefix("SMS: ").trim()
          val body = when {
            messageType == "PHOTO" -> "📷 [Photo] ${messageText.ifBlank { "Sent a photo" }}"
            messageType == "EVENT" -> "📅 [Event Alert] $messageText"
            else -> messageText
          }
          val contentDedupeKey = "notif_${cleanTitle.take(30)}_${body.trim().take(40).hashCode()}"

          if (!isInitialSyncDone) {
            NotificationHelper.markNotificationShown(ctx, notifKey)
            NotificationHelper.markNotificationShown(ctx, contentDedupeKey)
          } else if (NotificationHelper.hasNotificationBeenShown(ctx, notifKey) || NotificationHelper.hasNotificationBeenShown(ctx, contentDedupeKey)) {
            // Already notified via FCM or previous sync
            NotificationHelper.markNotificationShown(ctx, notifKey)
            NotificationHelper.markNotificationShown(ctx, contentDedupeKey)
          } else {
            NotificationHelper.markNotificationShown(ctx, notifKey)
            NotificationHelper.markNotificationShown(ctx, contentDedupeKey)
            NotificationHelper.sendIncomingSmsNotification(
              context = ctx,
              senderTitle = cleanTitle,
              messageText = body,
              dedupeKey = contentDedupeKey
            )
          }
        }
      }
    }
    return count
  }

  private suspend fun processSheetEvents(sheetEventsJson: JSONArray): Int {
    var count = 0
    val now = DateUtils.currentDhakaMillis()
    val delEventsSetting = database.appSettingDao().getSetting("deleted_event_ids")?.settingValue ?: ""
    val deletedEventIds = (delEventsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() } + deletedEventIdsCache.map { it.uppercase() }).toSet()

    // 1. Immediately delete any local events that are in deletedEventIds
    for (delId in deletedEventIds) {
      database.communicationDao().deleteEvent(delId)
      database.communicationDao().deleteResponsesForEvent(delId)
      database.communicationDao().deleteMessagesByEventId(delId)
    }

    val currentUser = authRepository.currentUser.value
    val userRmCode = currentUser?.rmCode?.trim()?.uppercase() ?: ""

    for (i in 0 until sheetEventsJson.length()) {
      val obj = sheetEventsJson.optJSONObject(i) ?: continue
      val eventId = obj.optString("eventId").trim()
      if (eventId.isBlank() || eventId.uppercase() in deletedEventIds || eventId in deletedEventIdsCache || eventId.lowercase() in deletedEventIdsCache) continue
      val title = obj.optString("title").trim()
      val description = obj.optString("description").trim()
      val creatorRmCode = obj.optString("creatorRmCode").trim()
      val creatorName = obj.optString("creatorName").trim()
      val targetDate = obj.optString("targetDate").trim()
      val createdAt = DateUtils.parseDateTime(obj.optString("createdAt")) ?: now
      val status = obj.optString("status", "ACTIVE").trim()
      val allowedFields = obj.optString("allowedFields", "CUSTOMERS,COUNT,DATE,LOCATION,REMARKS").trim()
      val closeTime = obj.optString("closeTime", "").trim()

      val existingEvent = database.communicationDao().getEventById(eventId)
      val entity = com.example.data.model.TeamEventEntity(
        eventId = eventId,
        title = title,
        description = description,
        creatorRmCode = creatorRmCode,
        creatorName = creatorName,
        targetDate = targetDate,
        createdAt = createdAt,
        status = status,
        allowedFields = allowedFields,
        closeTime = closeTime
      )
      database.communicationDao().insertEvent(entity)
      count++

      // If new event created recently and user is RM, trigger event notification!
      val isInitialSyncDone = database.appSettingDao().getSetting("is_initial_sync_done")?.settingValue == "true"
      val isEventRecent = (now - createdAt) < 24 * 60 * 60 * 1000L
      if (existingEvent == null && isEventRecent && creatorRmCode != userRmCode) {
        context?.let { ctx ->
          val notifKey = "event_$eventId"
          if (!isInitialSyncDone) {
            NotificationHelper.markNotificationShown(ctx, notifKey)
          } else if (!NotificationHelper.hasNotificationBeenShown(ctx, notifKey)) {
            NotificationHelper.markNotificationShown(ctx, notifKey)
            NotificationHelper.sendNewEventNotification(
              context = ctx,
              eventTitle = title,
              creatorName = creatorName.ifBlank { "Management" },
              targetDate = targetDate
            )
          }
        }
      }
    }
    return count
  }

  private suspend fun processSheetEventResponses(sheetResponsesJson: JSONArray): Int {
    var count = 0
    val now = DateUtils.currentDhakaMillis()
    val delEventsSetting = database.appSettingDao().getSetting("deleted_event_ids")?.settingValue ?: ""
    val deletedEventIds = delEventsSetting.split(",").map { it.trim().uppercase() }.filter { it.isNotBlank() }.toSet()

    for (i in 0 until sheetResponsesJson.length()) {
      val obj = sheetResponsesJson.optJSONObject(i) ?: continue
      val respId = obj.optString("responseId").trim()
      if (respId.isBlank()) continue
      val eventId = obj.optString("eventId").trim()
      if (eventId.isBlank() || eventId.uppercase() in deletedEventIds) continue
      val rmCode = obj.optString("rmCode").trim()
      val rmName = obj.optString("rmName").trim()
      val filesCount = obj.optInt("filesCount", 1)
      val requestedDate = obj.optString("requestedDate").trim()
      val location = obj.optString("location").trim()
      val remarks = obj.optString("remarks").trim()
      val customerEntriesJson = obj.optString("customerEntriesJson").trim()
      val submittedAt = DateUtils.parseDateTime(obj.optString("submittedAt")) ?: now

      val entity = com.example.data.model.EventResponseEntity(
        responseId = respId,
        eventId = eventId,
        rmCode = rmCode,
        rmName = rmName,
        filesCount = filesCount,
        requestedDate = requestedDate,
        location = location,
        remarks = remarks,
        customerEntriesJson = customerEntriesJson,
        submittedAt = submittedAt
      )
      database.communicationDao().insertOrUpdateResponse(entity)
      count++
    }
    return count
  }

  private suspend fun processSheetFiles(sheetFilesJson: JSONArray): Int {
    var updatedCount = 0
    val now = DateUtils.currentDhakaMillis()

    // 1. Gather all file identifiers present in the Google Sheet
    val sheetIds = HashSet<String>()
    for (idx in 0 until sheetFilesJson.length()) {
      val o = sheetFilesJson.optJSONObject(idx) ?: continue
      val fId = o.optString("fileId").trim().lowercase()
      val cc = o.optString("ccNumber").trim().lowercase()
      if (fId.isNotBlank()) sheetIds.add(fId)
      if (cc.isNotBlank()) sheetIds.add(cc)
    }

    // 2. Protect local customer files & detect genuine deletions:
    // NEVER delete an unsynced file (!localFile.isSynced), as it was recently created/edited in-app and is waiting to sync.
    // NEVER delete a file created or updated recently.
    // A file missing from Google Sheet is ONLY considered deleted if:
    // - It was previously confirmed synced (isSynced == true)
    // - Created > 24 hours ago AND updated > 2 hours ago
    // - The sheet returned a healthy set of records (>= 3 rows) so network partial responses don't wipe local files
    if (sheetFilesJson.length() >= 3) {
      val allLocalActive = database.customerFileDao().getAllActiveFiles()
      for (localFile in allLocalActive) {
        // Strict protection for unsynced and recently modified local customer records!
        if (!localFile.isSynced) continue
        if (now - localFile.createdAt < 24 * 60 * 60 * 1000L) continue
        if (now - localFile.updatedAt < 2 * 60 * 60 * 1000L) continue

        val fMatch = localFile.fileId.trim().lowercase() in sheetIds
        val ccMatch = localFile.ccNumber.isNotBlank() && localFile.ccNumber.trim().lowercase() in sheetIds
        if (!fMatch && !ccMatch) {
          database.customerFileDao().softDeleteFile(localFile.fileId, "GoogleSheets_Delete", now)
          database.customerFileDao().markFileSynced(localFile.fileId)
          updatedCount++
        }
      }
    }

    // 3. Upsert / update files present in Google Sheets
    val delFilesSetting = database.appSettingDao().getSetting("deleted_file_ids")?.settingValue ?: ""
    val deletedIdsSet = (delFilesSetting.split(",").map { it.trim().lowercase() }.filter { it.isNotBlank() } + deletedFileIdsCache.map { it.lowercase() }).toSet()

    for (i in 0 until sheetFilesJson.length()) {
      val obj = sheetFilesJson.optJSONObject(i) ?: continue
      val fileId = obj.optString("fileId").trim()
      val ccNumber = obj.optString("ccNumber").trim()
      val targetId = if (fileId.isNotBlank()) fileId else ccNumber
      if (targetId.isBlank()) continue

      val existing = database.customerFileDao().getFileByAnyId(targetId)
        ?: (if (ccNumber.isNotBlank()) database.customerFileDao().getFileByAnyId(ccNumber) else null)

      val isTombstoneDeleted = targetId.lowercase() in deletedIdsSet ||
                               (ccNumber.isNotBlank() && ccNumber.lowercase() in deletedIdsSet) ||
                               (fileId.isNotBlank() && fileId.lowercase() in deletedIdsSet) ||
                               targetId.lowercase() in deletedFileIdsCache ||
                               (fileId.isNotBlank() && fileId.lowercase() in deletedFileIdsCache)

      if (isTombstoneDeleted) {
        if (existing != null && !existing.isDeleted) {
          database.customerFileDao().softDeleteFile(existing.fileId, "Local_Delete", now)
          updatedCount++
        }
        continue
      }

      val appStatus = obj.optString("applicationStatus", existing?.applicationStatus ?: "Submitted")
      val activeStatus = obj.optString("activeStatus", existing?.activeStatus ?: "Y")
      val isExplicitlyDeleted = obj.optBoolean("isDeleted", false) ||
                                appStatus.equals("DELETED", ignoreCase = true) ||
                                activeStatus.equals("DELETED", ignoreCase = true)

      if (isExplicitlyDeleted) {
        if (existing != null && !existing.isDeleted) {
          database.customerFileDao().softDeleteFile(existing.fileId, "GoogleSheets_Sync", now)
          updatedCount++
        }
        continue
      }

      if (existing != null && existing.isDeleted) {
        // Record was deleted in app or marked deleted; preserve deletion!
        continue
      }

      val remarks = obj.optString("remarks", existing?.remarks ?: "")
      val pendingDocs = obj.optString("pendingDocuments", existing?.pendingDocuments ?: "")
      val rmCode = obj.optString("assignedRmCode", existing?.assignedRmCode ?: "104393").trim().uppercase()
      val custName = obj.optString("customerName", existing?.customerName ?: "Customer")
      val sheetSubAddress = obj.optString("submissionAddress", "").trim()
      val sheetLat = if (obj.has("submissionLat")) obj.optDouble("submissionLat", 0.0) else 0.0
      val sheetLng = if (obj.has("submissionLng")) obj.optDouble("submissionLng", 0.0) else 0.0

      if (existing != null) {

        val sheetUpdatedBy = obj.optString("updatedBy", "")
        val isManualSheetEdit = sheetUpdatedBy.equals("Manual_Sheet_Edit", ignoreCase = true) ||
                                sheetUpdatedBy.equals("Manual", ignoreCase = true) ||
                                sheetUpdatedBy.equals("Sheet_Manual", ignoreCase = true)

        // Parse sheet's updatedAt timestamp
        val sheetUpdatedAtStr = obj.optString("updatedAt", "").trim()
        val sheetUpdatedAtMillis = DateUtils.parseDateTime(sheetUpdatedAtStr)

        // Protection 1: If record was modified locally and has unsynced changes, preserve local edits!
        if (!existing.isSynced && !isManualSheetEdit) {
          continue
        }

        // Protection 2: If this customer record was edited locally in the app within the last 60 seconds,
        // protect it from being overwritten by lagging or stale sheet pulls, unless it's an explicit manual sheet edit.
        val isRecentLocalEdit = (now - existing.updatedAt < 60_000L) && !isManualSheetEdit
        if (isRecentLocalEdit) {
          continue
        }

        // Protection 3: If sheet timestamp is older than local record's updatedAt, don't overwrite!
        if (sheetUpdatedAtMillis != null && sheetUpdatedAtMillis > 0L && sheetUpdatedAtMillis < existing.updatedAt && !isManualSheetEdit) {
          continue
        }

        val compName = obj.optString("companyName", existing.companyName)
        val offAddr = obj.optString("officeAddress", existing.officeAddress)
        val mob = obj.optString("mobile", existing.mobile)
        val em = obj.optString("email", existing.email)
        val prodType = obj.optString("productType", existing.productType)
        val sheetLimit = (obj.optString("limit", "").ifBlank {
          obj.optString("loanAmount", "").ifBlank {
            obj.optString("cardLimit", "").ifBlank {
              obj.optString("creditLimit", "").ifBlank {
                obj.optString("sanctionLimit", "")
              }
            }
          }
        }).trim().ifBlank { existing.limit }

        val sheetAnalyst = (obj.optString("analyst", "").ifBlank {
          obj.optString("analystName", "").ifBlank {
            obj.optString("creditAnalyst", "").ifBlank {
              obj.optString("underwriter", "")
            }
          }
        }).trim().ifBlank { existing.analyst }

        val sheetCpvRaw = listOf("cpvStatus", "cpv_status", "cpv", "CPV Status", "CPV", "verificationStatus", "cpv_stat", "cpvStat")
          .firstNotNullOfOrNull { key ->
            val v = obj.optString(key, "").trim()
            if (v.isNotBlank()) v else null
          } ?: ""

        val normalizedSheetCpv = if (sheetCpvRaw.isNotBlank()) {
          when (sheetCpvRaw.lowercase()) {
            "completed", "complete", "done", "passed", "verified", "positive" -> "Completed"
            "failed", "fail", "rejected", "negative" -> "Failed"
            "not required", "not_required", "notrequired", "waived", "n/a", "na" -> "Not Required"
            "pending", "in progress", "processing", "waiting" -> "Pending"
            else -> sheetCpvRaw.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
          }
        } else ""

        // If local status is already Completed / Failed / Not Required, never revert back to "Pending" from automated sync
        val cpvStatus = when {
          normalizedSheetCpv.isNotBlank() && !isManualSheetEdit &&
            normalizedSheetCpv.equals("Pending", ignoreCase = true) &&
            (existing.cpvStatus.equals("Completed", ignoreCase = true) ||
             existing.cpvStatus.equals("Failed", ignoreCase = true) ||
             existing.cpvStatus.equals("Not Required", ignoreCase = true)) -> {
            existing.cpvStatus
          }
          normalizedSheetCpv.isNotBlank() -> normalizedSheetCpv
          else -> existing.cpvStatus
        }

        val sheetCpvRemarks = listOf("cpvRemarks", "cpv_remarks", "cpvNotes", "cpv_notes")
          .firstNotNullOfOrNull { key ->
            if (obj.has(key)) obj.optString(key, "").trim() else null
          }
        val cpvRemarks = if (!sheetCpvRemarks.isNullOrBlank()) sheetCpvRemarks else existing.cpvRemarks
        val remarksVal = if (obj.has("remarks")) obj.optString("remarks", existing.remarks) else existing.remarks
        val sheetSl = obj.optString("serialNumber", obj.optString("sl", existing.serialNumber))

        val sheetCpvDate = obj.optString("cpvDate", "").trim()
        val sheetCpvAddress = obj.optString("cpvAddress", "").trim()
        val sheetCpvLastUpdatedBy = obj.optString("cpvLastUpdatedBy", "").trim()

        val hasCpvChanged = normalizedSheetCpv.isNotBlank() &&
                            !existing.cpvStatus.trim().equals(normalizedSheetCpv.trim(), ignoreCase = true)
        val hasCpvRemarksChanged = !sheetCpvRemarks.isNullOrBlank() &&
                                   existing.cpvRemarks.trim() != sheetCpvRemarks.trim()
        val hasStatusChanged = !existing.applicationStatus.trim().equals(appStatus.trim(), ignoreCase = true)
        val isBothActive = (existing.activeStatus.equals("Y", true) || existing.activeStatus.equals("ACTIVE", true)) &&
                           (activeStatus.equals("Y", true) || activeStatus.equals("ACTIVE", true))
        val isBothInactive = (existing.activeStatus.equals("N", true) || existing.activeStatus.equals("INACTIVE", true)) &&
                             (activeStatus.equals("N", true) || activeStatus.equals("INACTIVE", true))
        val hasActiveChanged = !isBothActive && !isBothInactive && !existing.activeStatus.trim().equals(activeStatus.trim(), ignoreCase = true)
        val hasRemarksChanged = existing.remarks.trim() != remarksVal.trim() || hasCpvRemarksChanged
        val hasDocsChanged = existing.pendingDocuments.trim() != pendingDocs.trim()
        val hasCcChanged = ccNumber.isNotBlank() && existing.ccNumber.trim() != ccNumber.trim()
        val hasRmChanged = rmCode.isNotBlank() && !existing.assignedRmCode.trim().equals(rmCode.trim(), ignoreCase = true)
        val hasSlChanged = sheetSl.isNotBlank() && existing.serialNumber.trim() != sheetSl.trim()
        val hasLimitOrAnalystChanged = (sheetLimit.isNotBlank() && existing.limit.trim() != sheetLimit) ||
                                       (sheetAnalyst.isNotBlank() && existing.analyst.trim() != sheetAnalyst)
        val hasDetailsChanged = existing.customerName.trim() != custName.trim() || existing.companyName.trim() != compName.trim() ||
                                existing.mobile.trim() != mob.trim() || existing.email.trim() != em.trim() || existing.officeAddress.trim() != offAddr.trim() ||
                                existing.productType.trim() != prodType.trim() || hasCpvChanged || hasLimitOrAnalystChanged


        if (hasStatusChanged || hasActiveChanged || hasRemarksChanged || hasDocsChanged || hasCcChanged || hasRmChanged || hasDetailsChanged || hasSlChanged || hasCpvChanged) {
          val updated = existing.copy(
            customerName = custName,
            companyName = compName,
            officeAddress = offAddr,
            mobile = mob,
            email = em,
            productType = prodType,
            applicationStatus = appStatus,
            activeStatus = activeStatus,
            limit = if (sheetLimit.isNotBlank()) sheetLimit else existing.limit,
            analyst = if (sheetAnalyst.isNotBlank()) sheetAnalyst else existing.analyst,
            remarks = remarksVal,
            cpvRemarks = cpvRemarks,
            cpvStatus = cpvStatus,
            cpvDate = if (sheetCpvDate.isNotBlank()) sheetCpvDate else existing.cpvDate,
            cpvAddress = if (sheetCpvAddress.isNotBlank()) sheetCpvAddress else existing.cpvAddress,
            cpvLastUpdatedBy = if (sheetCpvLastUpdatedBy.isNotBlank()) sheetCpvLastUpdatedBy else existing.cpvLastUpdatedBy,
            pendingDocuments = pendingDocs,
            ccNumber = if (ccNumber.isNotBlank()) ccNumber else existing.ccNumber,
            assignedRmCode = if (rmCode.isNotBlank()) rmCode else existing.assignedRmCode,
            serialNumber = if (sheetSl.isNotBlank()) sheetSl else existing.serialNumber,
            submissionAddress = if (sheetSubAddress.isNotBlank()) sheetSubAddress else existing.submissionAddress,
            submissionLatitude = if (sheetLat != 0.0) sheetLat else existing.submissionLatitude,
            submissionLongitude = if (sheetLng != 0.0) sheetLng else existing.submissionLongitude,
            updatedAt = now,
            updatedBy = "GoogleSheets_Sync",
            isSynced = true
          )
          database.customerFileDao().updateFile(updated)
          updatedCount++

          // Save Google Sheet update notification to Room local storage so it persists
          val changeDesc = buildString {
            if (hasStatusChanged) append("স্ট্যাটাস: '${updated.applicationStatus}'")
            if (hasCpvChanged) {
              if (isNotEmpty()) append(" | ")
              append("CPV: '${updated.cpvStatus}'")
            }
            if (hasRemarksChanged && remarksVal.isNotBlank()) {
              if (isNotEmpty()) append(" | ")
              append("রিমার্কস: '$remarksVal'")
            }
            if (hasDocsChanged && pendingDocs.isNotBlank()) {
              if (isNotEmpty()) append(" | ")
              append("ডকুমেন্টস: '$pendingDocs'")
            }
            if (hasRmChanged) {
              if (isNotEmpty()) append(" | ")
              append("RM: '$rmCode'")
            }
            if (isEmpty()) append("ফাইল তথ্য আপডেট")
          }

          val alertMsg = "Google Sheet আপডেট: '${updated.customerName}' (CC: ${updated.ccNumber.ifBlank { updated.fileId }}) - $changeDesc"

          // Deduplication: prevent duplicate notifications within 30 minutes for the same RM, file, and message
          val recentDedupeWindow = now - (30 * 60 * 1000L)
          val alreadyNotified = database.smsNotificationDao().countRecentGlobalMatchingSms(
            messageText = alertMsg,
            afterTimestamp = recentDedupeWindow
          ) > 0 || (updated.fileId.isNotBlank() && database.smsNotificationDao().countRecentGlobalFileActionSms(
            fileId = updated.fileId,
            actionType = "SHEET_UPDATE",
            afterTimestamp = recentDedupeWindow
          ) > 0)

          if (!alreadyNotified) {
            val notifEntity = SmsNotificationEntity(
              recipientRmCode = updated.assignedRmCode,
              recipientMobile = updated.mobile,
              recipientName = updated.customerName,
              triggeredByRole = "Google Sheets",
              triggeredByCode = "SHEET_SYNC",
              actionType = "SHEET_UPDATE",
              targetType = "CUSTOMER_FILE",
              fileId = updated.fileId,
              customerName = updated.customerName,
              messageText = alertMsg,
              sentTimestamp = now,
              status = "DELIVERED",
              isRead = false
            )
            database.smsNotificationDao().insertSms(notifEntity)

            context?.let { ctx ->
              NotificationHelper.sendRmFileUpdateNotification(
                context = ctx,
                targetRmCode = updated.assignedRmCode,
                ccNumber = updated.ccNumber.ifBlank { updated.fileId },
                customerName = updated.customerName,
                changeDetails = changeDesc,
                updatedByRole = "Google Sheets",
                dedupeKey = "sheet_update_${updated.fileId}_${now / 60000}"
              )
            }
          }
        }
      } else {
        val sheetSl = obj.optString("serialNumber", obj.optString("sl", ""))
        val sheetMobile = obj.optString("mobile", "").trim()

        val sheetCpvRaw = listOf("cpvStatus", "cpv_status", "cpv", "CPV Status", "CPV", "verificationStatus", "cpv_stat", "cpvStat")
          .firstNotNullOfOrNull { key ->
            val v = obj.optString(key, "").trim()
            if (v.isNotBlank()) v else null
          } ?: ""

        val normalizedSheetCpv = if (sheetCpvRaw.isNotBlank()) {
          when (sheetCpvRaw.lowercase()) {
            "completed", "complete", "done", "passed", "verified", "positive" -> "Completed"
            "failed", "fail", "rejected", "negative" -> "Failed"
            "not required", "not_required", "notrequired", "waived", "n/a", "na" -> "Not Required"
            "pending", "in progress", "processing", "waiting" -> "Pending"
            else -> sheetCpvRaw.replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
          }
        } else "Pending"

        val sheetCpvRemarks = listOf("cpvRemarks", "cpv_remarks", "cpvNotes", "cpv_notes")
          .firstNotNullOfOrNull { key ->
            if (obj.has(key)) obj.optString(key, "").trim() else null
          } ?: ""

        val sheetCpvDate = obj.optString("cpvDate", "").trim()
        val sheetCpvAddress = obj.optString("cpvAddress", "").trim()
        val sheetCpvLastUpdatedBy = obj.optString("cpvLastUpdatedBy", "").trim()

        val newFile = CustomerFileEntity(
          fileId = targetId,
          customerName = custName,
          companyName = obj.optString("companyName", "N/A"),
          officeAddress = obj.optString("officeAddress", ""),
          mobile = sheetMobile,
          altMobile = "",
          email = obj.optString("email", ""),
          productType = obj.optString("productType", "Credit Card"),
          applicationStatus = appStatus,
          activeStatus = activeStatus,
          assignedRmCode = rmCode,
          ccNumber = ccNumber,
          limit = (obj.optString("limit", "").ifBlank {
            obj.optString("loanAmount", "").ifBlank {
              obj.optString("cardLimit", "").ifBlank {
                obj.optString("creditLimit", "")
              }
            }
          }).trim(),
          analyst = (obj.optString("analyst", "").ifBlank {
            obj.optString("analystName", "").ifBlank {
              obj.optString("creditAnalyst", "")
            }
          }).trim(),
          pendingDocuments = pendingDocs,
          remarks = remarks,
          cpvStatus = normalizedSheetCpv,
          cpvRemarks = sheetCpvRemarks,
          cpvDate = sheetCpvDate,
          cpvAddress = sheetCpvAddress,
          cpvLastUpdatedBy = sheetCpvLastUpdatedBy,
          serialNumber = sheetSl,
          submissionAddress = if (sheetSubAddress.isNotBlank()) sheetSubAddress else null,
          submissionLatitude = if (sheetLat != 0.0) sheetLat else null,
          submissionLongitude = if (sheetLng != 0.0) sheetLng else null,
          createdAt = DateUtils.parseDateTime(obj.optString("createdAt")) ?: now,
          updatedAt = DateUtils.parseDateTime(obj.optString("updatedAt")) ?: now,
          createdBy = "GoogleSheets",
          updatedBy = "GoogleSheets_Sync",
          isSynced = true
        )
        database.customerFileDao().insertFile(newFile)
        updatedCount++

        // Save persistent notification in local database so RM & Admin have it in local storage
        val newFileNotif = SmsNotificationEntity(
          recipientRmCode = newFile.assignedRmCode,
          recipientMobile = newFile.mobile,
          recipientName = newFile.customerName,
          triggeredByRole = "Google Sheets",
          triggeredByCode = "SHEET_SYNC",
          actionType = "NEW_FILE",
          targetType = "CUSTOMER_FILE",
          fileId = newFile.fileId,
          customerName = newFile.customerName,
          messageText = "Google Sheet থেকে নতুন ফাইল: '${newFile.customerName}' (${newFile.productType}, CC: ${newFile.ccNumber.ifBlank { newFile.fileId }})",
          sentTimestamp = now,
          status = "DELIVERED",
          isRead = false
        )
        database.smsNotificationDao().insertSms(newFileNotif)

        // Requirement 2: When RM enters new customer file, Admin and Mentor receive SMS/notification even when app is closed
        val currentUser = authRepository.currentUser.value
        val isPrivileged = currentUser?.role == "ADMIN" || currentUser?.role == "MENTOR"
        val isInitialSyncDone = database.appSettingDao().getSetting("is_initial_sync_done")?.settingValue == "true"
        val isRecent = (now - newFile.createdAt) < 24 * 60 * 60 * 1000L
        if (isPrivileged && isRecent && newFile.assignedRmCode != currentUser?.rmCode) {
          context?.let { ctx ->
            val notifKey = "new_file_notif_${newFile.fileId}"
            if (!isInitialSyncDone) {
              NotificationHelper.markNotificationShown(ctx, notifKey)
            } else if (!NotificationHelper.hasNotificationBeenShown(ctx, notifKey)) {
              NotificationHelper.markNotificationShown(ctx, notifKey)
              val rmUser = database.userDao().getUser(newFile.assignedRmCode)
              val rmDisplayName = rmUser?.name ?: newFile.assignedRmCode
              NotificationHelper.sendAdminNewFileNotification(
                context = ctx,
                rmCode = newFile.assignedRmCode,
                rmName = rmDisplayName,
                fileId = newFile.fileId,
                customerName = newFile.customerName,
                productType = newFile.productType
              )
            }
          }
        }
      }
    }
    return updatedCount
  }

  // 7. CSV Export Utility
  fun generateCustomerFilesCsv(files: List<CustomerFileEntity>, isRmUser: Boolean): String {
    val sb = StringBuilder()
    val headers = if (isRmUser) {
      listOf(
        "SL", "CC-Number", "File ID", "Customer Name", "Company", "Mobile", "Email",
        "Product Type", "Status", "Active", "Pending Docs", "Remarks",
        "CPV Status", "Created Date", "Last Updated"
      )
    } else {
      listOf(
        "SL", "CC-Number", "File ID", "Customer Name", "Company", "Mobile", "Email",
        "Product Type", "Status", "Active", "RM Code", "Pending Docs", "Remarks",
        "CPV Status", "Created Date", "Last Updated"
      )
    }
    sb.append(headers.joinToString(",")).append("\n")

    for (f in files) {
      val ccDisplay = if (f.ccNumber.isNotBlank()) f.ccNumber else f.fileId
      val row = if (isRmUser) {
        listOf(
          escapeCsv(f.serialNumber),
          escapeCsv(ccDisplay),
          escapeCsv(f.fileId),
          escapeCsv(f.customerName),
          escapeCsv(f.companyName),
          escapeCsv(f.mobile),
          escapeCsv(f.email),
          escapeCsv(f.productType),
          escapeCsv(f.applicationStatus),
          escapeCsv(f.activeStatus),
          escapeCsv(f.pendingDocuments),
          escapeCsv(f.remarks),
          escapeCsv(f.cpvStatus),
          escapeCsv(DateUtils.formatDateTime(f.createdAt)),
          escapeCsv(DateUtils.formatDateTime(f.updatedAt))
        )
      } else {
        listOf(
          escapeCsv(f.serialNumber),
          escapeCsv(ccDisplay),
          escapeCsv(f.fileId),
          escapeCsv(f.customerName),
          escapeCsv(f.companyName),
          escapeCsv(f.mobile),
          escapeCsv(f.email),
          escapeCsv(f.productType),
          escapeCsv(f.applicationStatus),
          escapeCsv(f.activeStatus),
          escapeCsv(f.assignedRmCode),
          escapeCsv(f.pendingDocuments),
          escapeCsv(f.remarks),
          escapeCsv(f.cpvStatus),
          escapeCsv(DateUtils.formatDateTime(f.createdAt)),
          escapeCsv(DateUtils.formatDateTime(f.updatedAt))
        )
      }
      sb.append(row.joinToString(",")).append("\n")
    }
    return sb.toString()
  }

  fun generateRmMappingsCsv(rms: List<UserEntity>): String {
    val sb = StringBuilder()
    val headers = listOf("RM Code", "RM Name", "Mobile", "Email", "Office Branch", "Account Status", "Created Date", "Last Login")
    sb.append(headers.joinToString(",")).append("\n")
    for (r in rms) {
      val row = listOf(
        escapeCsv(r.rmCode),
        escapeCsv(r.name),
        escapeCsv(r.mobile),
        escapeCsv(r.email),
        escapeCsv(r.officeAddress),
        escapeCsv(r.accountStatus),
        escapeCsv(DateUtils.formatDateTime(r.createdAt)),
        escapeCsv(DateUtils.formatDateTime(r.lastLogin))
      )
      sb.append(row.joinToString(",")).append("\n")
    }
    return sb.toString()
  }

  private fun escapeCsv(value: String?): String {
    val safe = value ?: ""
    val escaped = safe.replace("\"", "\"\"")
    return if (escaped.contains(",") || escaped.contains("\n") || escaped.contains("\"")) {
      "\"$escaped\""
    } else {
      escaped
    }
  }

  // 7. Location Tracking & Monitoring (Mentor Access)
  suspend fun updateUserLocation(
    rmCode: String,
    latitude: Double,
    longitude: Double,
    address: String,
    sourceAction: String,
    fileId: String? = null
  ) = withContext(Dispatchers.IO) {
    val now = DateUtils.currentDhakaMillis()
    database.userDao().updateUserLocation(rmCode, latitude, longitude, address, now)

    val user = database.userDao().getUser(rmCode)
    val userName = user?.name ?: rmCode
    database.userLocationLogDao().insertLocationLog(
      com.example.data.model.UserLocationLogEntity(
        rmCode = rmCode,
        userName = userName,
        latitude = latitude,
        longitude = longitude,
        address = address,
        sourceAction = sourceAction,
        relatedFileId = fileId,
        timestamp = now
      )
    )

    // Synchronize live GPS location ping with Google Sheets (RM_Details and RM_Location_Logs)
    applicationScope.launch {
      syncLocationPingToGoogleSheets(rmCode, latitude, longitude, address, sourceAction)
    }
  }

  suspend fun syncLocationPingToGoogleSheets(
    rmCode: String,
    lat: Double,
    lng: Double,
    address: String,
    sourceAction: String
  ): Unit = withContext(Dispatchers.IO) {
    try {
      val currentStatus = database.appSettingDao().getSyncStatus() ?: return@withContext
      val activeWebAppUrl = currentStatus.appsScriptUrl.ifBlank {
        "https://script.google.com/macros/s/AKfycbzxQ2GtKwhT8UjUdvqPTWielndlsMu9d_rVFf2ro4sI5-uCRrvj8uQXFKpVnBF7g9r0NQ/exec"
      }
      if (activeWebAppUrl.isBlank() || !activeWebAppUrl.startsWith("http")) return@withContext

      val user = database.userDao().getUser(rmCode)
      val payload = org.json.JSONObject().apply {
        put("action", "SYNC_LOCATION")
        put("rmCode", rmCode.trim().uppercase())
        put("userName", user?.name ?: rmCode)
        put("latitude", lat)
        put("longitude", lng)
        put("address", address)
        put("sourceAction", sourceAction)
        put("timestamp", DateUtils.formatDateTimeWithSeconds(DateUtils.currentDhakaMillis()))
        put("spreadsheetId", currentStatus.spreadsheetId.ifBlank { "1lb9Wou10ecl28EUgaXD2cA3YCNY7nNHp1BOFrrLezqI" })
        put("secretKey", currentStatus.syncSecretKey.ifBlank { "ebl_secure_sync_token_2026" })
      }
      val requestBody = payload.toString().toRequestBody("application/json".toMediaType())
      val request = Request.Builder().url(activeWebAppUrl).post(requestBody).build()
      httpClient.newCall(request).execute().use { resp -> resp.body?.string() }
    } catch (_: Exception) {}
  }

  fun getAllUsersFlow(): Flow<List<UserEntity>> {
    return database.userDao().getAllUsersFlow()
  }

  fun getRecentLocationLogsFlow(limit: Int = 100): Flow<List<com.example.data.model.UserLocationLogEntity>> {
    return database.userLocationLogDao().getRecentLocationLogsFlow(limit)
  }

  fun getLocationLogsForRmFlow(rmCode: String, limit: Int = 50): Flow<List<com.example.data.model.UserLocationLogEntity>> {
    return database.userLocationLogDao().getLocationLogsForRmFlow(rmCode, limit)
  }

  // 8. Communication: Messages, Team Events & Submissions
  fun getTeamHubMessagesFlow(): Flow<List<com.example.data.model.ChatMessageEntity>> {
    return database.communicationDao().getTeamHubMessagesFlow()
  }

  fun getVisibleMessagesFlow(myRmCode: String): Flow<List<com.example.data.model.ChatMessageEntity>> {
    return database.communicationDao().getVisibleMessagesFlow(myRmCode)
  }

  suspend fun sendChatMessage(
    messageText: String,
    recipientRmCode: String? = null,
    messageType: String = "TEXT",
    eventId: String? = null,
    attachmentUrl: String? = null,
    replyToMessageId: String? = null,
    replyToSenderName: String? = null,
    replyToText: String? = null
  ): Result<com.example.data.model.ChatMessageEntity> = withContext(Dispatchers.IO) {
    val user = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))
    val now = DateUtils.currentDhakaMillis()

    var finalAttachmentUrl = attachmentUrl
    // If an attachment is a local file path, upload to Google Drive so all users can see it
    if (!finalAttachmentUrl.isNullOrBlank() && !finalAttachmentUrl.startsWith("http")) {
      try {
        val localF = java.io.File(finalAttachmentUrl)
        if (localF.exists()) {
          val fName = localF.name.ifBlank { "chat_photo_${System.currentTimeMillis()}.jpg" }
          val driveRes = uploadFileToGoogleDrive(localF, fName, "image/jpeg")
          if (driveRes.isSuccess && !driveRes.getOrNull().isNullOrBlank()) {
            finalAttachmentUrl = driveRes.getOrNull()
          }
        }
      } catch (_: Exception) {}
    }

    val finalType = if (!finalAttachmentUrl.isNullOrBlank() && messageType == "TEXT") "IMAGE" else messageType

    val msg = com.example.data.model.ChatMessageEntity(
      id = "MSG-${System.currentTimeMillis()}-${SecurityUtils.generateUniqueId().take(4)}",
      senderRmCode = user.rmCode,
      senderName = user.name,
      senderRole = user.role,
      recipientRmCode = recipientRmCode,
      messageText = messageText.trim(),
      timestamp = now,
      messageType = finalType,
      eventId = eventId,
      attachmentUrl = finalAttachmentUrl,
      replyToMessageId = replyToMessageId,
      replyToSenderName = replyToSenderName,
      replyToText = replyToText
    )
    database.communicationDao().insertMessage(msg)
    applicationScope.launch {
      syncChatUpsertToGoogleSheets(msg)
      try {
        val targetType = if (recipientRmCode.isNullOrBlank()) "ALL" else "USER"
        val targetVal = recipientRmCode ?: ""
        com.example.fcm.FcmTokenManager.sendInstantPush(
          title = if (recipientRmCode.isNullOrBlank()) "Team Hub: ${user.name}" else "${user.name} (${user.role})",
          body = if (finalType == "PHOTO") "📷 Sent a photo" else messageText.trim(),
          targetType = targetType,
          targetValue = targetVal,
          targetScreen = "CommunicationHub"
        )
      } catch (_: Exception) {}
    }
    Result.success(msg)
  }

  suspend fun setAppCustomIcon(iconUrl: String): Unit = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val now = DateUtils.currentDhakaMillis()
    val trimmed = iconUrl.trim()
    val normalizedUrl = when {
      trimmed.isBlank() -> ""
      trimmed.contains("lh3.googleusercontent.com", ignoreCase = true) -> trimmed
      trimmed.contains("drive.google.com", ignoreCase = true) || trimmed.contains("docs.google.com", ignoreCase = true) ->
        com.example.util.AttachmentHelper.getGoogleDriveDirectCdnUrl(trimmed)
      else -> trimmed
    }
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("app_custom_icon_url", normalizedUrl, currentUser?.rmCode ?: "MENTOR", now)
    )
    if (normalizedUrl.isBlank() || normalizedUrl.startsWith("http", ignoreCase = true)) {
      syncSettingUpsertToGoogleSheets("app_custom_icon_url", normalizedUrl)
    }
  }

  suspend fun setDashboardBannerBackground(bannerUrl: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val now = DateUtils.currentDhakaMillis()
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("dashboard_banner_background_url", bannerUrl, currentUser?.rmCode ?: "MENTOR", now)
    )
    applicationScope.launch {
      syncSettingUpsertToGoogleSheets("dashboard_banner_background_url", bannerUrl)
    }
    Result.success(Unit)
  }

  suspend fun setUniversalExecutiveUiMode(enabled: Boolean): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val now = DateUtils.currentDhakaMillis()
    val valueStr = if (enabled) "true" else "false"
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("universal_executive_ui_mode", valueStr, currentUser?.rmCode ?: "MENTOR", now)
    )
    applicationScope.launch {
      syncSettingUpsertToGoogleSheets("universal_executive_ui_mode", valueStr)
    }
    Result.success(Unit)
  }

  suspend fun deleteChatMessage(id: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val now = DateUtils.currentDhakaMillis()
    database.communicationDao().deleteMessage(id)
    deletedChatIdsCache.add(id)
    deletedChatIdsCache.add(id.uppercase())
    deletedChatIdsCache.add(id.lowercase())

    val currentDelChats = database.appSettingDao().getSetting("deleted_chat_ids")?.settingValue ?: ""
    val updatedDelChats = (currentDelChats.split(",").map { it.trim() }.filter { it.isNotBlank() } + id + id.uppercase() + id.lowercase()).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_chat_ids", updatedDelChats, currentUser?.rmCode ?: "RM", now)
    )

    applicationScope.launch {
      syncChatDeletionToGoogleSheets(id)
    }
    Result.success(Unit)
  }

  suspend fun deleteChatMessageForMe(id: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
    val now = DateUtils.currentDhakaMillis()
    database.communicationDao().deleteMessage(id)
    localDeletedChatIdsCache.add(id)
    localDeletedChatIdsCache.add(id.uppercase())
    localDeletedChatIdsCache.add(id.lowercase())

    val currentLocalDelChats = database.appSettingDao().getSetting("local_deleted_chat_ids")?.settingValue ?: ""
    val updatedLocalDelChats = (currentLocalDelChats.split(",").map { it.trim() }.filter { it.isNotBlank() } + id + id.uppercase() + id.lowercase()).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("local_deleted_chat_ids", updatedLocalDelChats, currentUser?.rmCode ?: "RM", now)
    )
    // Local device only deletion: does not sync to Google Sheets, keeping the message intact for other users
    Result.success(Unit)
  }

  fun getAllTeamEventsFlow(): Flow<List<com.example.data.model.TeamEventEntity>> {
    return database.communicationDao().getAllEventsFlow()
  }

  suspend fun createTeamEvent(
    title: String,
    description: String,
    targetDate: String,
    allowedFields: String = "CUSTOMERS,COUNT,DATE,LOCATION,REMARKS",
    closeTime: String = ""
  ): Result<com.example.data.model.TeamEventEntity> = withContext(Dispatchers.IO) {
    val user = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))
    val now = DateUtils.currentDhakaMillis()
    val eventId = "EVT-${System.currentTimeMillis()}"
    val event = com.example.data.model.TeamEventEntity(
      eventId = eventId,
      title = title.trim(),
      description = description.trim(),
      creatorRmCode = user.rmCode,
      creatorName = user.name,
      targetDate = targetDate.trim(),
      createdAt = now,
      status = "ACTIVE",
      allowedFields = allowedFields,
      closeTime = closeTime.trim()
    )
    database.communicationDao().insertEvent(event)

    // Automatically post announcement message into General Team Chat so everyone gets notified!
    val closeTimeText = if (event.closeTime.isNotBlank()) "\nClose Time: ${event.closeTime}" else ""
    val broadcastText = "📢 NEW EVENT: '${event.title}'\nTarget Date: ${event.targetDate}$closeTimeText\n${event.description}\n(Tap this event below to submit your details)"
    sendChatMessage(
      messageText = broadcastText,
      recipientRmCode = null,
      messageType = "EVENT",
      eventId = eventId
    )
    applicationScope.launch {
      syncEventUpsertToGoogleSheets(event)
      try {
        com.example.fcm.FcmTokenManager.sendInstantPush(
          title = "New Team Event: ${event.title}",
          body = "${event.description.take(120)}. Target: ${event.targetDate}.",
          targetType = "ALL",
          targetScreen = "CommunicationHub"
        )
      } catch (_: Exception) {}
    }
    context?.let { ctx ->
      NotificationHelper.sendNewEventNotification(
        context = ctx,
        eventTitle = event.title,
        creatorName = event.creatorName,
        targetDate = if (event.closeTime.isNotBlank()) "Deadline: ${event.closeTime}" else event.targetDate
      )
    }
    Result.success(event)
  }

  fun isEventExpired(event: com.example.data.model.TeamEventEntity): Boolean {
    if (event.status.equals("CLOSED", ignoreCase = true) || event.status.equals("COMPLETED", ignoreCase = true) || event.status.equals("EXPIRED", ignoreCase = true)) {
      return true
    }
    return DateUtils.isEventExpired(event.closeTime, event.targetDate)
  }

  suspend fun closeTeamEvent(eventId: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized operation."))
    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Access Denied: Only Admin or Mentor can close events."))
    }
    val existing = database.communicationDao().getEventById(eventId)
      ?: return@withContext Result.failure(Exception("Event not found."))
    val updated = existing.copy(status = "CLOSED")
    database.communicationDao().insertEvent(updated)
    applicationScope.launch {
      syncEventUpsertToGoogleSheets(updated)
    }
    Result.success(Unit)
  }

  suspend fun updateEventSettings(
    eventId: String,
    title: String,
    description: String,
    targetDate: String,
    status: String,
    allowedFields: String,
    closeTime: String = ""
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized operation."))

    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Access Denied: Only authorized Admins can manage event settings."))
    }

    val existing = database.communicationDao().getEventById(eventId)
      ?: return@withContext Result.failure(Exception("Event not found."))

    val updated = existing.copy(
      title = title.trim(),
      description = description.trim(),
      targetDate = targetDate.trim(),
      status = status.trim(),
      allowedFields = allowedFields.trim(),
      closeTime = if (closeTime.isNotBlank()) closeTime.trim() else existing.closeTime
    )
    database.communicationDao().insertEvent(updated)
    applicationScope.launch {
      syncEventUpsertToGoogleSheets(updated)
    }
    Result.success(Unit)
  }

  suspend fun submitEventResponse(
    eventId: String,
    filesCount: Int,
    requestedDate: String,
    location: String,
    remarks: String,
    customerEntriesJson: String = ""
  ): Result<Unit> = withContext(Dispatchers.IO) {
    val user = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))

    val event = database.communicationDao().getEventById(eventId)
    if (event != null && isEventExpired(event)) {
      return@withContext Result.failure(Exception("এই ইভেন্টের সময়সীমা শেষ হয়েছে। ডাটা এন্ট্রি বন্ধ রয়েছে।"))
    }

    val now = DateUtils.currentDhakaMillis()
    val respId = "RESP-$eventId-${user.rmCode.trim().uppercase()}"
    val resp = com.example.data.model.EventResponseEntity(
      responseId = respId,
      eventId = eventId,
      rmCode = user.rmCode,
      rmName = user.name,
      filesCount = filesCount,
      requestedDate = requestedDate.trim(),
      location = location.trim(),
      remarks = remarks.trim(),
      customerEntriesJson = customerEntriesJson.trim(),
      submittedAt = now
    )
    database.communicationDao().insertOrUpdateResponse(resp)
    applicationScope.launch {
      syncEventResponseUpsertToGoogleSheets(resp)
      try {
        com.example.fcm.FcmTokenManager.sendInstantPush(
          title = "Event Submission: ${user.name}",
          body = "${user.name} submitted for Event $eventId: ${resp.filesCount} files.",
          targetType = "ROLE",
          targetValue = "ADMIN",
          targetScreen = "CommunicationHub"
        )
      } catch (_: Exception) {}
    }
    Result.success(Unit)
  }

  fun getResponsesForEventFlow(eventId: String): Flow<List<com.example.data.model.EventResponseEntity>> {
    return database.communicationDao().getResponsesForEventFlow(eventId)
  }

  suspend fun getResponsesForEvent(eventId: String): List<com.example.data.model.EventResponseEntity> = withContext(Dispatchers.IO) {
    database.communicationDao().getResponsesForEvent(eventId)
  }

  suspend fun getUserResponseForEvent(eventId: String, rmCode: String): com.example.data.model.EventResponseEntity? = withContext(Dispatchers.IO) {
    database.communicationDao().getUserResponseForEvent(eventId, rmCode)
  }

  suspend fun deleteTeamEvent(eventId: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized."))
    val event = database.communicationDao().getEventById(eventId)

    // User requirement: Admin and Mentor have permission to create and delete events
    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR" && event != null && !event.creatorRmCode.equals(currentUser.rmCode, ignoreCase = true)) {
      return@withContext Result.failure(Exception("Access Denied: Only Admin or Mentor can delete team events."))
    }

    val now = DateUtils.currentDhakaMillis()
    val allMsgs = database.communicationDao().getAllMessages()
    val relatedMsgIds = allMsgs.filter {
      it.eventId == eventId || (it.messageType == "EVENT" && it.messageText.contains(eventId)) || (event != null && it.messageText.contains(event.title))
    }.map { it.id }

    database.communicationDao().deleteEvent(eventId)
    database.communicationDao().deleteResponsesForEvent(eventId)
    database.communicationDao().deleteMessagesByEventId(eventId)
    relatedMsgIds.forEach { mId ->
      database.communicationDao().deleteMessage(mId)
      syncChatDeletionToGoogleSheets(mId)
    }

    // Store in persistent deleted_event_ids setting so it never gets restored
    val currentDel = database.appSettingDao().getSetting("deleted_event_ids")?.settingValue ?: ""
    val updatedDel = (currentDel.split(",").map { it.trim() }.filter { it.isNotBlank() } + eventId + eventId.uppercase() + eventId.lowercase()).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_event_ids", updatedDel, currentUser.rmCode, now)
    )

    // Also track in deleted_chat_ids so event announcement message is never restored from sheet
    val currentDelChats = database.appSettingDao().getSetting("deleted_chat_ids")?.settingValue ?: ""
    val updatedDelChats = (currentDelChats.split(",").map { it.trim() }.filter { it.isNotBlank() } + "EVENT_$eventId" + relatedMsgIds).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_chat_ids", updatedDelChats, currentUser.rmCode, now)
    )

    deletedEventIdsCache.add(eventId)
    deletedEventIdsCache.add(eventId.uppercase())
    deletedEventIdsCache.add(eventId.lowercase())

    // Synchronize Event deletion directly to Google Sheets
    applicationScope.launch {
      syncEventDeletionToGoogleSheets(eventId)
    }
    Result.success(Unit)
  }

  // Important Documents Repository Methods (Admin & Mentor upload/edit/delete, everyone can view/download)
  fun getAllImportantDocumentsFlow(): Flow<List<com.example.data.model.ImportantDocumentEntity>> {
    return database.importantDocumentDao().getAllDocumentsFlow()
  }

  suspend fun getAllImportantDocuments(): List<com.example.data.model.ImportantDocumentEntity> = withContext(Dispatchers.IO) {
    database.importantDocumentDao().getAllActiveDocuments()
  }

  suspend fun saveImportantDocument(
    docId: String?,
    title: String,
    category: String,
    description: String,
    fileName: String,
    fileType: String,
    fileSizeBytes: Long,
    fileUri: String,
    storagePath: String,
    docDate: String? = null
  ): Result<com.example.data.model.ImportantDocumentEntity> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized operation."))

    // User requirement: Admin, Mentor, and RM can all upload important documents & circulars
    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR" && currentUser.role != "RM") {
      return@withContext Result.failure(Exception("Access Denied: Only bank personnel can upload documents."))
    }

    val now = DateUtils.currentDhakaMillis()
    val cleanId = docId?.trim().orEmpty()
    val existing = if (cleanId.isNotBlank()) database.importantDocumentDao().getDocumentById(cleanId) else null
    val targetDocId = existing?.docId ?: (if (cleanId.isNotBlank()) cleanId else "DOC_${System.currentTimeMillis()}")

    var finalFileUri = fileUri.ifBlank { existing?.fileUri ?: "" }
    var finalStoragePath = storagePath.ifBlank { existing?.storagePath ?: "" }

    // If file is on local device, upload to Google Drive so ALL users across all devices can view it!
    if (!finalFileUri.startsWith("http") && finalStoragePath.isNotBlank()) {
      val localF = java.io.File(finalStoragePath)
      if (localF.exists() && localF.length() > 0) {
        try {
          val driveRes = uploadFileToGoogleDrive(localF, fileName.ifBlank { existing?.fileName ?: "doc.pdf" }, fileType)
          if (driveRes.isSuccess) {
            val link = driveRes.getOrNull()
            if (!link.isNullOrBlank()) {
              finalFileUri = link
              finalStoragePath = link
            }
          }
        } catch (_: Exception) {}
      }
    }

    val customDateMillis = if (!docDate.isNullOrBlank()) DateUtils.parseDateTime(docDate) else null
    val docCreationTimestamp = customDateMillis ?: (existing?.createdAt ?: now)

    val entity = com.example.data.model.ImportantDocumentEntity(
      docId = targetDocId,
      title = title.trim(),
      category = category.trim().ifBlank { "Policies & Circulars" },
      description = description.trim(),
      fileName = fileName.trim().ifBlank { existing?.fileName ?: "Document_$targetDocId.pdf" },
      fileType = fileType.ifBlank { existing?.fileType ?: "application/pdf" },
      fileSizeBytes = if (fileSizeBytes > 0) fileSizeBytes else (existing?.fileSizeBytes ?: 1024L),
      fileUri = finalFileUri,
      storagePath = finalStoragePath,
      uploadedBy = existing?.uploadedBy ?: currentUser.rmCode,
      uploaderName = existing?.uploaderName ?: currentUser.name,
      uploaderRole = existing?.uploaderRole ?: currentUser.role,
      createdAt = docCreationTimestamp,
      updatedAt = now,
      isDeleted = false,
      isSynced = false
    )

    if (existing == null) {
      database.importantDocumentDao().insertDocument(entity)
    } else {
      database.importantDocumentDao().updateDocument(entity)
    }

    database.auditLogDao().insertLog(
      AuditLogEntity(
        logId = "LOG-${SecurityUtils.generateUniqueId().take(8)}",
        userId = currentUser.rmCode,
        role = currentUser.role,
        action = if (existing == null) "CREATE_DOC" else "UPDATE_DOC",
        fileId = entity.docId,
        details = "Important Document '${entity.title}' saved by ${currentUser.role} (${currentUser.name})",
        timestamp = now
      )
    )

    // Remove from deleted_doc_ids if previously deleted
    val currentDelDocs = database.appSettingDao().getSetting("deleted_doc_ids")?.settingValue ?: ""
    if (currentDelDocs.isNotBlank()) {
      val remaining = currentDelDocs.split(",").map { it.trim() }.filter {
        it.isNotBlank() && !it.equals(targetDocId, ignoreCase = true)
      }.joinToString(",")
      database.appSettingDao().insertOrUpdateSetting(
        AppSettingEntity("deleted_doc_ids", remaining, currentUser.rmCode, now)
      )
    }

    // Direct synchronization of Document upsert to Google Sheets
    syncDocumentUpsertToGoogleSheets(entity)

    applicationScope.launch {
      try {
        com.example.fcm.FcmTokenManager.sendInstantPush(
          title = "New Document: ${entity.title}",
          body = "Uploaded by ${currentUser.name} (${currentUser.role}). Category: ${entity.category}.",
          targetType = "ALL",
          targetScreen = "ImportantDocuments"
        )
      } catch (_: Exception) {}
    }

    Result.success(entity)
  }

  suspend fun deleteImportantDocument(docId: String): Result<Unit> = withContext(Dispatchers.IO) {
    val currentUser = authRepository.currentUser.value
      ?: return@withContext Result.failure(Exception("Unauthorized operation."))

    // User prompt constraint: ONLY Admin or Mentor can delete
    if (currentUser.role != "ADMIN" && currentUser.role != "MENTOR") {
      return@withContext Result.failure(Exception("Access Denied: Only Admin or Mentor can delete important documents."))
    }

    val doc = database.importantDocumentDao().getDocumentById(docId)
    if (doc != null && doc.storagePath.isNotBlank()) {
      try {
        val f = java.io.File(doc.storagePath)
        if (f.exists()) f.delete()
      } catch (_: Exception) {}
    }

    val now = DateUtils.currentDhakaMillis()
    database.importantDocumentDao().softDeleteDocument(docId, now)
    database.importantDocumentDao().permanentDeleteDocument(docId)

    // Store in persistent deleted_doc_ids setting so it never gets restored from sheet
    val currentDel = database.appSettingDao().getSetting("deleted_doc_ids")?.settingValue ?: ""
    val updatedDel = (currentDel.split(",").map { it.trim() }.filter { it.isNotBlank() } + docId + docId.uppercase() + docId.lowercase()).distinct().joinToString(",")
    database.appSettingDao().insertOrUpdateSetting(
      AppSettingEntity("deleted_doc_ids", updatedDel, currentUser.rmCode, now)
    )

    database.auditLogDao().insertLog(
      AuditLogEntity(
        logId = "LOG-${SecurityUtils.generateUniqueId().take(8)}",
        userId = currentUser.rmCode,
        role = currentUser.role,
        action = "DELETE_DOC",
        fileId = docId,
        timestamp = System.currentTimeMillis(),
        details = "Important Document '$docId' deleted by ${currentUser.role} (${currentUser.name})",
      )
    )

    deletedDocIdsCache.add(docId)
    deletedDocIdsCache.add(docId.uppercase())
    deletedDocIdsCache.add(docId.lowercase())

    // Synchronize Document deletion directly to Google Sheets
    applicationScope.launch {
      syncDocumentDeletionToGoogleSheets(docId)
    }
    Result.success(Unit)
  }

  // -----------------------------------------------------------------------------------------------
  // COMPANY PROFILE EXCEL WORKBOOK PERSISTENCE (Multi-Tab Excel / CSV - Stored in Internal File Storage)
  // -----------------------------------------------------------------------------------------------
  private fun loadCompanyWorkbookFromFile() {
    try {
      val file = context?.filesDir?.let { java.io.File(it, "ebl_company_profiles_workbook.json") }
      if (file != null && file.exists()) {
        val jsonStr = file.readText(Charsets.UTF_8)
        val loaded = com.example.util.ExcelWorkbookParser.fromJson(jsonStr)
        if (loaded != null && loaded.sheets.isNotEmpty()) {
          _companyWorkbookFlow.value = loaded
          return
        }
      }
    } catch (e: Exception) {
      e.printStackTrace()
    }
  }

  fun getCompanyWorkbookFlow(): Flow<com.example.data.model.CompanyWorkbookData> {
    return _companyWorkbookFlow
  }

  suspend fun getCompanyWorkbook(): com.example.data.model.CompanyWorkbookData = withContext(Dispatchers.IO) {
    _companyWorkbookFlow.value
  }

  suspend fun saveCompanyWorkbook(
    workbook: com.example.data.model.CompanyWorkbookData,
    rawFileBytes: ByteArray? = null
  ) = withContext(Dispatchers.IO) {
    _companyWorkbookFlow.value = workbook
    val masterFile = context?.filesDir?.let { java.io.File(it, "ebl_company_profiles_master.xlsx") }
    try {
      context?.filesDir?.let { dir ->
        val file = java.io.File(dir, "ebl_company_profiles_workbook.json")
        val json = com.example.util.ExcelWorkbookParser.toJson(workbook)
        file.writeText(json, Charsets.UTF_8)
        if (rawFileBytes != null && masterFile != null) {
          masterFile.writeBytes(rawFileBytes)
        }
      }
    } catch (e: Exception) {
      e.printStackTrace()
    }
    // Safeguard: Ensure no large blob is left in SQLite table
    try {
      database.appSettingDao().deleteSetting("COMPANY_PROFILE_WORKBOOK_DATA")
    } catch (_: Exception) {}

    // Synchronize to Google Sheets & Drive as universal company profile master document
    try {
      val now = workbook.uploadedAt
      val fileSize = if (masterFile != null && masterFile.exists()) masterFile.length() else (rawFileBytes?.size?.toLong() ?: 0L)
      val docEntity = com.example.data.model.ImportantDocumentEntity(
        docId = "DOC_COMPANY_PROFILE_MASTER",
        title = "Company Profile Corporate Directory",
        category = "Company Profile",
        description = "Universal multi-tab corporate & payroll client directory",
        fileName = workbook.fileName,
        fileType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        fileSizeBytes = fileSize,
        fileUri = "",
        storagePath = masterFile?.absolutePath ?: "",
        uploadedBy = workbook.uploadedBy,
        uploaderName = workbook.uploadedBy,
        uploaderRole = "ADMIN",
        createdAt = now,
        updatedAt = now,
        isDeleted = false,
        isSynced = false
      )
      database.importantDocumentDao().insertDocument(docEntity)
      applicationScope.launch {
        syncDocumentUpsertToGoogleSheets(docEntity)
      }
    } catch (e: Exception) {
      e.printStackTrace()
    }
  }

  suspend fun downloadAndUpdateCompanyWorkbook(
    fileUri: String,
    storagePath: String,
    fileName: String,
    uploaderName: String,
    updatedAt: Long
  ) = withContext(Dispatchers.IO) {
    try {
      var bytes: ByteArray? = null
      val localFile = if (storagePath.isNotBlank()) java.io.File(storagePath) else null
      if (localFile != null && localFile.exists() && localFile.length() > 0) {
        bytes = localFile.readBytes()
      }
      if (bytes == null && fileUri.startsWith("http")) {
        val ext = if (fileName.contains('.')) fileName.substringAfterLast('.').lowercase() else "xlsx"
        val tempFile = context?.filesDir?.let { java.io.File(it, "temp_remote_company_workbook.$ext") }
        if (tempFile != null) {
          val success = com.example.util.AttachmentHelper.downloadRemoteFileSync(fileUri, tempFile)
          if (success && tempFile.exists() && tempFile.length() > 0) {
            bytes = tempFile.readBytes()
            val masterFile = java.io.File(context.filesDir, "ebl_company_profiles_master.$ext")
            tempFile.copyTo(masterFile, overwrite = true)
            tempFile.delete()
          }
        }
      }
      if (bytes != null && bytes.isNotEmpty()) {
        val parsed = com.example.util.ExcelWorkbookParser.parseWorkbookFromBytes(
          bytes = bytes,
          fileName = fileName,
          uploadedBy = uploaderName
        )
        if (parsed.sheets.isNotEmpty() && parsed.totalRows > 0) {
          val finalWb = parsed.copy(uploadedAt = updatedAt)
          _companyWorkbookFlow.value = finalWb
          context?.filesDir?.let { dir ->
            val jsonFile = java.io.File(dir, "ebl_company_profiles_workbook.json")
            jsonFile.writeText(com.example.util.ExcelWorkbookParser.toJson(finalWb), Charsets.UTF_8)
          }
        }
      }
    } catch (e: Exception) {
      e.printStackTrace()
    }
  }

  suspend fun syncCompanyWorkbookFromCloud() = withContext(Dispatchers.IO) {
    try {
      // 1. Pull latest documents and settings from Google Sheets
      pullDataFromGoogleSheets()

      // 2. Locate latest company profile / master workbook from active documents
      val allDocs = database.importantDocumentDao().getAllActiveDocuments()
      val matchingDoc = allDocs.firstOrNull { doc ->
        !doc.docId.equals("DOC_PHONE_BOOK_MASTER", ignoreCase = true) &&
          !doc.category.equals("Phone Book", ignoreCase = true) && (
          doc.docId.equals("DOC_COMPANY_PROFILE_MASTER", ignoreCase = true) ||
          doc.category.contains("Company", ignoreCase = true) ||
          doc.category.contains("Profile", ignoreCase = true) ||
          doc.category.contains("কোম্পানি", ignoreCase = true) ||
          doc.title.contains("Company", ignoreCase = true) ||
          doc.title.contains("Profile", ignoreCase = true) ||
          doc.title.contains("কোম্পানি", ignoreCase = true) ||
          doc.title.contains("Payroll", ignoreCase = true) ||
          doc.fileName.contains("Company", ignoreCase = true) ||
          doc.fileName.contains("Profile", ignoreCase = true) ||
          doc.fileName.contains("কোম্পানি", ignoreCase = true) ||
          (doc.fileName.endsWith(".xlsx", ignoreCase = true) || doc.fileName.endsWith(".xls", ignoreCase = true) || doc.fileName.endsWith(".csv", ignoreCase = true))
        )
      }

      if (matchingDoc != null) {
        val currentUploadedAt = _companyWorkbookFlow.value.uploadedAt
        if (currentUploadedAt == 0L || matchingDoc.updatedAt > currentUploadedAt || _companyWorkbookFlow.value.fileName.startsWith("Sample_")) {
          downloadAndUpdateCompanyWorkbook(
            fileUri = matchingDoc.fileUri,
            storagePath = matchingDoc.storagePath,
            fileName = matchingDoc.fileName,
            uploaderName = matchingDoc.uploaderName,
            updatedAt = matchingDoc.updatedAt
          )
        }
      }
    } catch (e: Exception) {
      e.printStackTrace()
    }
  }

  suspend fun resetCompanyWorkbook(uploadedBy: String = "Admin") = withContext(Dispatchers.IO) {
    val defaultWb = com.example.util.ExcelWorkbookParser.getDefaultSampleWorkbook(uploadedBy = uploadedBy)
    saveCompanyWorkbook(defaultWb)
  }

  // -----------------------------------------------------------------------------------------------
  // UNIVERSAL PHONE BOOK MASTER DOCUMENT (Mentor Upload -> Google Drive -> All Users)
  // -----------------------------------------------------------------------------------------------
  suspend fun getPhoneBookMasterDocument(): com.example.data.model.ImportantDocumentEntity? = withContext(Dispatchers.IO) {
    database.importantDocumentDao().getAllActiveDocuments().firstOrNull { doc ->
      doc.docId.equals("DOC_PHONE_BOOK_MASTER", ignoreCase = true) ||
        doc.category.equals("Phone Book", ignoreCase = true)
    }
  }

  suspend fun savePhoneBookMasterDocument(doc: com.example.data.model.ImportantDocumentEntity) = withContext(Dispatchers.IO) {
    database.importantDocumentDao().insertDocument(doc)
    applicationScope.launch {
      syncDocumentUpsertToGoogleSheets(doc)
    }
  }

  suspend fun markPhoneBookMasterDeleted(mentorCode: String, mentorName: String) = withContext(Dispatchers.IO) {
    val existing = database.importantDocumentDao().getDocumentById("DOC_PHONE_BOOK_MASTER")
    val now = System.currentTimeMillis()
    if (existing != null) {
      val deleted = existing.copy(
        isDeleted = true,
        updatedAt = now,
        uploadedBy = mentorCode,
        uploaderName = mentorName
      )
      database.importantDocumentDao().insertDocument(deleted)
      applicationScope.launch {
        syncDocumentUpsertToGoogleSheets(deleted)
      }
    }
  }
}

