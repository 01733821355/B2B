package com.example.phonebook

import androidx.compose.runtime.Immutable

@Immutable
data class PhoneBookSheetData(
  val sheetName: String,
  val headers: List<String>,
  val rows: List<List<String>>
)

@Immutable
data class PhoneBookData(
  val fileName: String = "",
  val uploadedBy: String = "",
  val uploadedByCode: String = "",
  val uploadedAt: Long = 0L,
  val driveUrl: String = "",
  val sheets: List<PhoneBookSheetData> = emptyList()
) {
  val totalRows: Int
    get() = sheets.sumOf { it.rows.size }

  val isEmpty: Boolean
    get() = sheets.isEmpty() || totalRows == 0
}

@Immutable
data class PhoneBookRowItem(
  val sheetName: String,
  val rowNumber: Int,
  val headers: List<String>,
  val cells: List<String>
)
