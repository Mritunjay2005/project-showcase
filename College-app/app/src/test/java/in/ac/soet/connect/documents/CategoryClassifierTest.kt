package `in`.ac.soet.connect.documents

import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryClassifierTest {

    private fun classifyDownload(
        sourceUrl: String,
        sourcePageUrl: String? = null,
        sourcePageTitle: String? = null,
        fileName: String,
        mimeType: String? = null,
        sourceHost: String? = null,
    ): DocumentCategory = CategoryClassifier.classify(
        origin = DocumentOrigin.DOWNLOAD,
        sourceHost = sourceHost ?: sourceUrl.substringAfter("://").substringBefore('/'),
        sourceUrl = sourceUrl,
        sourcePageUrl = sourcePageUrl,
        sourcePageTitle = sourcePageTitle,
        fileName = fileName,
        mimeType = mimeType,
    )

    private fun classifyImport(
        fileName: String,
        mimeType: String? = "application/pdf",
        sourcePageTitle: String? = null,
    ): DocumentCategory = CategoryClassifier.classify(
        origin = DocumentOrigin.IMPORT,
        sourceHost = "soet.ac.in",
        sourceUrl = "https://soet.ac.in/syllabus",
        sourcePageUrl = "https://soet.ac.in/syllabus",
        sourcePageTitle = sourcePageTitle,
        fileName = fileName,
        mimeType = mimeType,
    )

    @Test
    fun importsAreClassifiedFromFileNameAndIgnoreWebsiteMetadata() {
        assertEquals(
            DocumentCategory.RESULTS,
            classifyImport(fileName = "results-2026.pdf", sourcePageTitle = "Syllabus"),
        )
        assertEquals(
            DocumentCategory.FEE_RECEIPTS,
            classifyImport(fileName = "fee-receipt-oct.pdf"),
        )
        assertEquals(
            DocumentCategory.ADMIT_CARDS,
            classifyImport(fileName = "admit_card_2026.pdf"),
        )
        assertEquals(
            DocumentCategory.OTHER,
            classifyImport(fileName = "scan-0001.pdf"),
        )
    }

    @Test
    fun syllabusDownloadsAreClassifiedFromPagePathTitleOrFileName() {
        assertEquals(
            DocumentCategory.SYLLABUS,
            classifyDownload(
                sourceUrl = "https://drive.google.com/file/d/1AbCDefGhIjKlMnOpQrStUvWxYz123456/view",
                sourcePageUrl = "https://soet.ac.in/syllabus",
                sourcePageTitle = "SOET",
                fileName = "drive-1AbCDefGhIjKlMnOpQrStUvWxYz123456.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.SYLLABUS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/ce-iii-scheme.pdf",
                sourcePageUrl = "https://soet.ac.in/",
                sourcePageTitle = "Syllabus & Scheme",
                fileName = "ce-iii-scheme.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.SYLLABUS,
            classifyDownload(
                sourceUrl = "https://drive.google.com/file/d/1AbCDefGhIjKlMnOpQrStUvWxYz123456/view",
                sourcePageUrl = "https://soet.ac.in/",
                sourcePageTitle = "SOET",
                fileName = "B.Tech Sem 3 Syllabus.pdf",
            ),
        )
    }

    @Test
    fun resultsAreClassifiedFromHostAndFileNames() {
        assertEquals(
            DocumentCategory.RESULTS,
            classifyDownload(
                sourceUrl = "https://btechresults.vikramuniv.ac.in/public/index.php",
                sourcePageUrl = "https://btechresults.vikramuniv.ac.in/public/index.php",
                fileName = "mark-sheet.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.RESULTS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/result-2026.pdf",
                fileName = "result-2026.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.RESULTS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/grade-card.pdf",
                fileName = "grade card.pdf",
            ),
        )
    }

    @Test
    fun feeReceiptsAndAdmitCardsAreClassified() {
        assertEquals(
            DocumentCategory.FEE_RECEIPTS,
            classifyDownload(
                sourceUrl = "https://api.soet.ac.in/uploads/fee-receipt.pdf",
                sourcePageTitle = "Fee Payment Receipt",
                fileName = "fee-receipt.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.FEE_RECEIPTS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/payment-challan.pdf",
                fileName = "payment-challan.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.ADMIT_CARDS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/admit-card-2026.pdf",
                fileName = "admit-card-2026.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.ADMIT_CARDS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/hallticket.pdf",
                fileName = "hallticket.pdf",
            ),
        )
    }

    @Test
    fun timetablesAssignmentsAndNoticesAreClassified() {
        assertEquals(
            DocumentCategory.TIMETABLES,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/exam-timetable-2026.pdf",
                sourcePageUrl = "https://soet.ac.in/syllabus",
                fileName = "exam timetable 2026.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.TIMETABLES,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/date-sheet.pdf",
                fileName = "date-sheet.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.ASSIGNMENTS,
            classifyDownload(
                sourceUrl = "https://api.soet.ac.in/uploads/assignment-1.pdf",
                sourcePageUrl = "https://soet.ac.in/student-dashboard",
                fileName = "assignment-1.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.NOTICES,
            classifyDownload(
                sourceUrl = "https://api.soet.ac.in/uploads/circular.pdf",
                sourcePageUrl = "https://soet.ac.in/announcements",
                fileName = "circular.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.NOTICES,
            classifyDownload(
                sourceUrl = "https://api.soet.ac.in/uploads/notice.pdf",
                fileName = "notice.pdf",
            ),
        )
    }

    @Test
    fun portalAndAcademicDocumentsAreClassified() {
        assertEquals(
            DocumentCategory.ACADEMIC_DOCUMENTS,
            classifyDownload(
                sourceUrl = "https://api.soet.ac.in/uploads/notes.pdf",
                sourcePageUrl = "https://soet.ac.in/student-dashboard",
                sourcePageTitle = "Student Dashboard",
                fileName = "notes.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.ACADEMIC_DOCUMENTS,
            classifyDownload(
                sourceUrl = "https://api.soet.ac.in/uploads/id-card.pdf",
                fileName = "id-card.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.ACADEMIC_DOCUMENTS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/resume.pdf",
                sourcePageUrl = "https://soet.ac.in/student/resume",
                fileName = "resume.pdf",
            ),
        )
        assertEquals(
            DocumentCategory.ACADEMIC_DOCUMENTS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/question-paper.pdf",
                fileName = "question-paper.pdf",
            ),
        )
    }

    @Test
    fun unrelatedDownloadsFallBackToOther() {
        assertEquals(
            DocumentCategory.OTHER,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/images/logo.png",
                sourcePageUrl = "https://soet.ac.in/about",
                sourcePageTitle = "About SOET",
                fileName = "logo.png",
                mimeType = "image/png",
            ),
        )
        assertEquals(
            DocumentCategory.OTHER,
            classifyDownload(
                sourceUrl = "https://example.edu/docs/archive.zip",
                sourcePageUrl = null,
                sourcePageTitle = null,
                fileName = "archive.zip",
                mimeType = "application/zip",
            ),
        )
    }

    @Test
    fun syllabusTakesPrecedenceOverLessSpecificSignals() {
        assertEquals(
            DocumentCategory.SYLLABUS,
            classifyDownload(
                sourceUrl = "https://soet.ac.in/files/syllabus-2026.pdf",
                sourcePageUrl = "https://soet.ac.in/student-dashboard",
                sourcePageTitle = "Fee Payment",
                fileName = "syllabus-2026.pdf",
            ),
        )
    }
}
