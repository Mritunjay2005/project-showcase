package `in`.ac.soet.connect.documents

import java.net.URI
import java.net.URLDecoder
import java.util.Locale

/**
 * One-time classification of a new document from available metadata only: file name, MIME type,
 * source URL/page and page title. No document content is read, no extra attributes (semester,
 * academic year, subject, etc.) are inferred, and a manual category override is never overwritten.
 */
object CategoryClassifier {

    private val syllabusTokens = setOf(
        "syllabus", "syllabi", "scheme", "schemes", "curriculum",
    )
    private val resultTokens = setOf(
        "result", "results", "marksheet", "scorecard", "transcript", "gradecard", "gradesheet",
        "marks",
    )
    private val feeReceiptTokens = setOf(
        "fee", "fees", "receipt", "receipts", "payment", "payments", "challan", "invoice",
        "invoices", "transaction",
    )
    private val admitCardTokens = setOf(
        "admit", "admitcard", "admitcards", "hallticket", "halltickets", "callletter",
    )
    private val timetableTokens = setOf(
        "timetable", "timetables", "schedule", "schedules", "routine", "routines",
        "datesheet", "datesheets", "calendar", "calendars",
    )
    private val assignmentTokens = setOf(
        "assignment", "assignments", "homework", "submission", "submissions",
    )
    private val noticeTokens = setOf(
        "notice", "notices", "circular", "circulars", "announcement", "announcements",
        "memo", "memorandum",
    )
    private val academicDocumentTokens = setOf(
        "academic", "academics", "note", "notes", "paper", "papers", "question", "questionpaper",
        "questionpapers", "pyq", "pyqs", "study", "material", "materials", "book", "books",
        "chapter", "manual", "manuals", "practical", "practicals", "project", "projects",
        "report", "reports", "thesis", "dissertation", "certificate", "certificates", "resume",
        "cv", "portfolio", "idcard", "bonafide", "migration", "transfer", "character", "degree",
        "diploma", "handout", "handouts", "worksheet", "worksheets", "lab", "labs", "answer",
        "answers", "solution", "solutions",
    )

    private val portalPathPrefixes = listOf(
        "/student/",
        "/student-dashboard",
        "/teacher",
        "/hod",
        "/tpo",
        "/admin",
        "/manage-syllabus",
        "/manage-announcements",
        "/alumni",
        "/chat",
        "/notifications",
    )

    private val nonAlphanumeric = Regex("[^a-z0-9]+")
    private val idCardRegex = Regex("(?i)(?<![a-z0-9])id[\\s_-]*card(?![a-z0-9])")
    private val admitCardPhrase = Regex("(?i)(?<![a-z0-9])admit[\\s_-]*card(?![a-z0-9])")
    private val hallTicketPhrase = Regex("(?i)(?<![a-z0-9])hall[\\s_-]*ticket(?![a-z0-9])")
    private val gradeCardPhrase = Regex("(?i)(?<![a-z0-9])grade[\\s_-]*card(?![a-z0-9])")
    private val markSheetPhrase = Regex("(?i)(?<![a-z0-9])mark[\\s_-]*sheet(?![a-z0-9])")
    private val timeTablePhrase = Regex("(?i)(?<![a-z0-9])time[\\s_-]*table(?![a-z0-9])")
    private val dateSheetPhrase = Regex("(?i)(?<![a-z0-9])date[\\s_-]*sheet(?![a-z0-9])")

    fun classify(
        origin: DocumentOrigin,
        sourceHost: String?,
        sourceUrl: String?,
        sourcePageUrl: String?,
        sourcePageTitle: String?,
        fileName: String?,
        mimeType: String?,
    ): DocumentCategory {
        // Imported files have no website metadata; classify them from file name and MIME type only.
        val isDownload = origin == DocumentOrigin.DOWNLOAD
        val host = if (isDownload) {
            sourceHost?.trim()?.trimEnd('.')?.lowercase(Locale.ROOT).orEmpty()
        } else {
            ""
        }
        val page = if (isDownload) parseUri(sourcePageUrl) else null
        val source = if (isDownload) parseUri(sourceUrl) else null
        val pagePath = decodedPath(page)?.lowercase(Locale.ROOT).orEmpty()
        val sourcePath = decodedPath(source)?.lowercase(Locale.ROOT).orEmpty()
        val sourceHostName = source?.host?.lowercase(Locale.ROOT)?.trimEnd('.') ?: host

        val fileText = listOfNotNull(fileName, mimeType).joinToString(" ")
        val metadataText = listOfNotNull(
            sourcePageTitle.takeIf { isDownload },
            sourcePageUrl.takeIf { isDownload },
            sourceUrl.takeIf { isDownload },
        ).joinToString(" ")

        // Explicit file-name signals are the strongest evidence. Page path/title metadata is
        // consulted next (e.g. Drive downloads named drive-<id>.pdf from the /syllabus page).
        val fileTokens = tokenize(fileName) + tokenize(mimeType)
        classifySignals(
            tokens = fileTokens,
            text = fileText,
            pagePath = "",
            sourceHostName = null,
        )?.let { return it }

        val pageTokens = if (isDownload) {
            tokenize(sourcePageUrl) + tokenize(sourcePageTitle)
        } else {
            emptySet()
        }
        classifySignals(
            tokens = pageTokens,
            text = metadataText,
            pagePath = pagePath,
            sourceHostName = sourceHostName,
        )?.let { return it }

        // Remaining portal and API upload contexts are treated as academic documents.
        val portalSignal = portalPathPrefixes.any { pagePath.startsWith(it) } ||
            isDownload && (
                containsIdCard(sourcePageUrl) ||
                    containsIdCard(sourcePageTitle) ||
                    containsIdCard(fileName)
                )
        if (portalSignal) return DocumentCategory.ACADEMIC_DOCUMENTS

        val apiUploadSignal = sourceHostName == "api.soet.ac.in" &&
            (sourcePath.startsWith("/uploads") || sourcePath.startsWith("/files"))
        if (apiUploadSignal) return DocumentCategory.ACADEMIC_DOCUMENTS

        return DocumentCategory.OTHER
    }

    /**
     * Applies category rules in specificity order to a set of tokens/text. Returns null when no
     * rule matches so the caller can fall back to broader metadata.
     */
    private fun classifySignals(
        tokens: Set<String>,
        text: String,
        pagePath: String,
        sourceHostName: String?,
    ): DocumentCategory? {
        // 1. Syllabus/scheme content.
        if (pagePath.startsWith("/syllabus") || tokens.any { it in syllabusTokens }) {
            return DocumentCategory.SYLLABUS
        }

        // 2. Admit cards / hall tickets.
        if (tokens.any { it in admitCardTokens } ||
            admitCardPhrase.containsMatchIn(text) ||
            hallTicketPhrase.containsMatchIn(text)
        ) {
            return DocumentCategory.ADMIT_CARDS
        }

        // 3. Fee receipts / payment confirmations.
        if (tokens.any { it in feeReceiptTokens }) {
            return DocumentCategory.FEE_RECEIPTS
        }

        // 4. Results / marksheets (including the university results host).
        if (sourceHostName == "btechresults.vikramuniv.ac.in" ||
            tokens.any { it in resultTokens } ||
            gradeCardPhrase.containsMatchIn(text) ||
            markSheetPhrase.containsMatchIn(text)
        ) {
            return DocumentCategory.RESULTS
        }

        // 5. Timetables / schedules / date sheets.
        if (tokens.any { it in timetableTokens } ||
            timeTablePhrase.containsMatchIn(text) ||
            dateSheetPhrase.containsMatchIn(text)
        ) {
            return DocumentCategory.TIMETABLES
        }

        // 6. Assignments / homework / submissions.
        if (tokens.any { it in assignmentTokens }) {
            return DocumentCategory.ASSIGNMENTS
        }

        // 7. Notices / circulars / announcements.
        if (pagePath.startsWith("/announcements") || tokens.any { it in noticeTokens }) {
            return DocumentCategory.NOTICES
        }

        // 8. Academic documents (notes, certificates, resumes, id cards).
        if (tokens.any { it in academicDocumentTokens } || containsIdCard(text)) {
            return DocumentCategory.ACADEMIC_DOCUMENTS
        }
        return null
    }

    private fun parseUri(value: String?): URI? {
        if (value.isNullOrBlank()) return null
        return try {
            URI(value.trim())
        } catch (_: Exception) {
            null
        }
    }

    private fun decodedPath(uri: URI?): String? {
        val raw = uri?.rawPath ?: return null
        return try {
            URLDecoder.decode(raw.replace("+", "%2B"), Charsets.UTF_8.name())
        } catch (_: Exception) {
            raw
        }
    }

    private fun tokenize(value: String?): Set<String> {
        if (value.isNullOrBlank()) return emptySet()
        return value.lowercase(Locale.ROOT)
            .split(nonAlphanumeric)
            .filter { it.isNotEmpty() }
            .toSet()
    }

    private fun containsIdCard(value: String?): Boolean {
        if (value.isNullOrBlank()) return false
        return idCardRegex.containsMatchIn(value)
    }
}
