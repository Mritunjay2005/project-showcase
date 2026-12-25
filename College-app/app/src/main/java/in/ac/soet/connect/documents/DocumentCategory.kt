package `in`.ac.soet.connect.documents

/**
 * Fixed document categories. Documents are classified once on creation from available metadata
 * (file name, MIME type, source URL/page) and can be recategorized manually later. The manual
 * choice persists and is never overwritten by automatic classification.
 */
enum class DocumentCategory {
    SYLLABUS,
    RESULTS,
    FEE_RECEIPTS,
    ADMIT_CARDS,
    ACADEMIC_DOCUMENTS,
    NOTICES,
    TIMETABLES,
    ASSIGNMENTS,
    OTHER,
}
