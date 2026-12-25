package `in`.ac.soet.connect.ui

import `in`.ac.soet.connect.R
import `in`.ac.soet.connect.documents.DocumentCategory

/** Maps a document category to its localized display label resource. */
fun categoryLabelRes(category: DocumentCategory): Int = when (category) {
    DocumentCategory.SYLLABUS -> R.string.category_syllabus
    DocumentCategory.RESULTS -> R.string.category_results
    DocumentCategory.FEE_RECEIPTS -> R.string.category_fee_receipts
    DocumentCategory.ADMIT_CARDS -> R.string.category_admit_cards
    DocumentCategory.ACADEMIC_DOCUMENTS -> R.string.category_academic_documents
    DocumentCategory.NOTICES -> R.string.category_notices
    DocumentCategory.TIMETABLES -> R.string.category_timetables
    DocumentCategory.ASSIGNMENTS -> R.string.category_assignments
    DocumentCategory.OTHER -> R.string.category_other
}
