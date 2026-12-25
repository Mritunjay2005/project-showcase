# Phase 2 — Website Inspection Report (soet.ac.in)

Inspection time: 2026-12-24, ~11:30–11:40 UTC
Method: live HTTP requests (GET/HEAD, redirects observed manually) + inspection of the JavaScript/CSS bundles the live site serves.
Scope: publicly accessible navigation and resources only.

**Not done:** No login attempted, no credentials used, no registration submitted, no protected data requested beyond confirming that unauthenticated API calls return `401`, and no student/examination data accessed. No APIs, selectors, or endpoints were guessed; everything below is either a live HTTP observation or explicitly marked as *observed in the shipped frontend bundle*.

---

## 1. Hosting & Front-end Facts

- `https://soet.ac.in/` is an SPA shell: React + Vite/Rolldown, `<div id="root">`, bundle `/assets/index-DaL4Sinq.js` (~270 KB) + `/assets/index-DLqK-djG.css` (~276 KB).
- HTML is ~8.7 KB uncompressed, served via **Cloudflare** (`Server: cloudflare`, `CF-Cache-Status: HIT`); no `Strict-Transport-Security` header observed.
- Inline JSON-LD identifies the organisation, address (University Road, Ujjain 456010), geo coordinates, and FAQ; `<meta name="theme-color" content="#081A33">`.
- Third-party assets loaded by the shell:
  - Google Fonts: `fonts.googleapis.com`, `fonts.gstatic.com` (Source Sans 3, Source Serif 4, Noto Sans Devanagari)
  - `cdnjs.cloudflare.com` — Font Awesome 6.0.0 CSS
  - `static.cloudflareinsights.com` — Cloudflare browser analytics beacon
- The website's application backend is a **different host**: `https://api.soet.ac.in` (see §7). `https://soet.ac.in/api/...` returns the HTML shell, not JSON.

---

## 2. Main Pages & Navigation

### 2.1 Primary navigation (header) — observed in bundle
Home `/` · About `/about` · Programmes `/programs` · Departments `/departments` · Admissions `/admissions` · Faculty `/faculty` · Facilities `/facilities` · Activities `/activities` · Placements `/placement-cell` · Contact `/contact`

### 2.2 Utility bar / "Student links"
- Search (client-side dialog)
- **Announcements** `/announcements`
- **Syllabus** `/syllabus`
- **Portal login** `/login`
- Phone `+91 98932 95134` (`tel:`), email `contact@soet.ac.in`
- **Apply now** → external DTE MPOnline counselling portal (`https://dte.mponline.gov.in/portal/services/onlinecounselling/counshomepage/home.aspx`, new tab)
- "Call us" → `tel:+919893295134`

### 2.3 Footer
- **On this site:** About SoET, Programmes, Departments, Admissions, Faculty, Facilities, Placement cell, Syllabus, Announcements, **Alumni stories `/success-stories`**, Contact.
- **External links:** University website `https://vikramuniv.ac.in/` · Fees and enrolment (MPOnline) `https://vikram.mponline.gov.in/` · Exam results `https://btechresults.vikramuniv.ac.in/public/index.php` · Admission notices `https://vikramuniv.ac.in/page/admission` · AICTE `https://www.aicte.gov.in/`.
- **Policies:** `/privacy-policy`, `/terms-and-conditions`, `/refund-and-payment-policy`, `/sitemap`.
- **Social:** Instagram (`instagram.com/soet.vikram/`), YouTube (`youtube.com/@SoETVikramUniversity`), Facebook (`facebook.com/share/12J7Pi4TL3T/`), X (`x.com/vuujjain`), LinkedIn (`linkedin.com/company/vikramuniversity/`).
- **Emails shown:** `contact@soet.ac.in` (general), `tpo@soet.ac.in` (placements), `admin@soet.ac.in` (results/verification), `soetvikramujn@gmail.com` (other support).
- **Phones shown:** `+91 98932 95134`, `+91 87701 22362`.

### 2.4 Complete public route table (from router config in bundle)
`/` · `/about` · `/faculty` · `/academics` · `/programs` · `/courses` · `/admissions` · `/departments` · `/departments/:slug` · `/activities` · `/placement-cell` · `/announcements` · `/contact` · `/facilities` · `/syllabus` · `/privacy-policy` · `/terms-and-conditions` · `/refund-and-payment-policy` · `/sitemap` · `/success-stories` · `/unauthorized` · `*` → NotFound.

Notes:
- `/academics`, `/programs`, `/courses` all render the same component.
- `/sitemap` lists public pages only (About, Programmes, Departments, Admissions, Activities, Placement Cell, Announcements, Contact, Facilities, Syllabus, policies).
- `/admin-login` redirects client-side to `/login`; `/alumni-dashboard` redirects client-side to `/alumni`.
- Legacy aliases `/about.html`, `/pages/about.html` exist in the client router but currently return **404 at the server** before the SPA loads; `/index.html` returns **307 → `/`**.

### 2.5 Home page content observed
Hero/intro, numbers (founded 1957, SoET established 2011, AICTE-approved programmes, placements), quick-link tiles (Admissions, Pay fees and enrol, Exam results, Syllabus, Faculty directory, Portal login), programmes, departments, placements, campus/facilities photos (`/assets/photos/*.webp`), activities/Code_D_Code society, admissions/contact prompt with WhatsApp link.

---

## 3. Announcements & Notices

- Page `/announcements` calls **`GET https://api.soet.ac.in/api/announcements`** (public, no credentials; verified 200).
- Live data at inspection time: **1 published announcement**:
  - Title: "…SOET's New Official Website Is Now Live!" (title contains emoji), category `General`, branch `All`, `isImportant: true`, `publishAt: 2026-11-05T13:29:07.484Z`, HTML body, `coverImage: null`, **`attachments: []`**.
- Response object fields observed: `_id, title, body, coverImage, coverImageKey, attachments, category, branch, isImportant, status, publishAt, expiresAt, createdBy, createdAt, updatedAt, __v`.
- UI features observed in bundle: client-side search, category filter tabs (`all, academic, events, admissions, results, placement`), important-first sorting, cover image, attachment list rendered as `Download <name || attachment>` links opening in a new tab.
- Attachment URL resolution rule observed: if the URL is not `http(s):`/`data:`/`blob:`/`#`, the site prefixes `https://api.soet.ac.in` (adding a leading `/` if missing). With no live attachments, no real attachment URL could be inspected.
- **Newsletter box** on the page: `POST https://api.soet.ac.in/api/newsletter` with email + Cloudflare Turnstile token; Turnstile widget loaded client-side.
- **Contact page** (`/contact`): enquiry form calls `https://api.soet.ac.in//api/enquiries` (double slash as written in the bundle); shows address, office hours, department contacts, `mailto:`/`tel:` links, WhatsApp admissions chat (`wa.me/919685583102?text=...`), Open in Google Maps link, and an embedded Google Map iframe.
- Operational observation: the announcements API timed out once (cold start) and succeeded on retry; the site's own UI explains that the server "may be starting up".

---

## 4. Syllabus & Academic Resources

- `/syllabus` content is a **static dataset embedded in the shipped JS bundle** (`syllabus-*.js`), not fetched from an API for anonymous visitors.
- **27 programmes in 4 groups:** B.Tech (9), M.Tech (10), M.Tech for Working Professionals (3), Diploma (5).
- **Files available publicly:** only **9 B.Tech programmes**, **29 semester entries with links**, **21 unique Google Drive file IDs**:
  - Civil, Mechanical, Electrical, Electronics & Communication, Electronics & Computer Science: 1st Year (common) + 3rd–6th semester links.
  - Agricultural, CSBS, AIML, Dairy Technology: only the common 1st Year link.
  - All M.Tech, Working Professionals, and Diploma entries show **no files online yet**.
- Link format: `https://drive.google.com/file/d/<FILE_ID>/view?usp=drive_link`, opened with `target="_blank" rel="noopener noreferrer"`. No `download` attribute and no direct PDF URL is used anywhere on the site.
- All **21 unique Drive IDs** were checked with a header-only request to Google's direct-download endpoint: all returned **HTTP 200**, `Content-Type: application/octet-stream`, and a `Content-Disposition: attachment; filename="…pdf"` header. Files are **PDFs** (`.pdf`), sizes ~0.62 MB to ~11.3 MB, covering CE/ME/EE/ECE/ECS schemes & syllabi, e.g. `B Tech I Year 2022-23 (NEW).pdf` (11.3 MB).
- The Drive `/view` link itself returns an HTML viewer page (HTTP 200, Google Drive domain), not a file.
- **Signed-in addition (observed in bundle, not exercised):** `/syllabus` calls `GET https://api.soet.ac.in/api/syllabus` with credentials and shows the user's branch files (`subjectName, subjectCode, semester, file`), linking via the `assetUrl` helper (prefixes `https://api.soet.ac.in`). Anonymous request returns **401**. Backend upload of syllabus PDFs is in `/manage-syllabus` (accept `.pdf`, multipart field `file`) for admin/HOD roles.
- Related external resources shown on the page:
  - Exam results → `https://btechresults.vikramuniv.ac.in/public/index.php`
  - Ordinances → `https://vikramuniv.ac.in/page/ordinance` (site describes these as PDFs on the university site)
  - University syllabus page → `https://vikramuniv.ac.in/page/syllabus`
- Academic pages `/academics`, `/programs`, `/courses`, `/departments`, `/departments/:slug`, `/faculty` are informational and contain no public document downloads.
- **File types observed publicly:** PDF only (via Google Drive). The bundle also has `.pdf`-restricted upload inputs and image accepts (`image/jpeg,image/png,image/gif`) for authenticated portal forms.

---

## 5. Results & Examination Links

- **Exam results:** `https://btechresults.vikramuniv.ac.in/public/index.php` — separate subdomain; live **HTTP 200**, page title *"View Result - Samrat Vikramaditya Vishwavidyalaya"*. Linked from home quick links, footer, and syllabus page. No result data was queried.
- **Ordinances / examination rules:** `https://vikramuniv.ac.in/page/ordinance` — parent university site, live 200 (title "Ordinance").
- **University syllabus:** `https://vikramuniv.ac.in/page/syllabus` — live 200 (title "Syllabus").
- **University admission notices:** `https://vikramuniv.ac.in/page/admission` — live 200 (title "Admission").
- Announcement category filter includes **`results`** (notices category).
- In the authenticated portal (bundle only, not accessed): `/student/docs` states that semester grade cards and provisional degrees appear once published by the examination branch.

---

## 6. Login & Portal Links

### 6.1 Entry points (public)
- **`/login`** — portal login card:
  - Tabs: **Student** | **Faculty, HOD or alumni**
  - Email + password form, "Forgot your password?" help panel: passwords are reset by the school office; email `soetvikramujn@gmail.com` with roll number / employee ID. No self-service reset.
  - **Google sign-in for students only** (Google Identity Services, script from `accounts.google.com/gsi/client`); may be subject to Google's embedded-WebView restrictions.
  - Registration links: **Student** `/register/student`; staff tab: **faculty** `/register/teacher`, **HOD** `/register/hod`, **alumni** `/register/alumni`.
- **`/register/:role`** — allowed roles in code: `student`, `teacher`, `hod`, `alumni` (no admin/TPO registration route observed). Fetches branches from public `GET https://api.soet.ac.in/api/branches` (30 branches returned live).
- **`/awaiting-approval`** — page reached after registration/login for non-approved staff/alumni.
- Portal API calls observed in bundle: `POST /api/auth/login`, `POST /api/auth/google`, `POST /api/auth/google/register`, `POST /api/auth/register`, `POST /api/auth/logout`, `GET /api/auth/me`; `withCredentials: true`, JWT in memory sent as `Authorization: Bearer <token>`.

### 6.2 Protected portal routes (from router config)
| Role(s) | Routes |
|---|---|
| student | `/student-dashboard`, `/student/profile-completion`, `/student/verification-pending`, `/student/docs`, `/student/portfolio` |
| teacher | `/teacher-dashboard` |
| hod | `/hod-dashboard` |
| tpo | `/tpo-dashboard` |
| admin | `/admin-dashboard`, `/admin/chat-moderation`, `/audit-logs` |
| alumni | `/alumni/*`, `/alumni/profile-completion` (`/alumni-dashboard` → `/alumni`) |
| admin, hod, tpo | `/manage-announcements`, `/notifications/send` |
| admin, hod | `/manage-syllabus` |
| all roles | `/notifications`, `/chat` |
| admin, hod, tpo, student, alumni | `/alumni-directory` |
| admin, hod, student, tpo, alumni | `/job-referrals` |
| student, alumni | `/mentorship-requests` |

**Guard behaviour (observed in bundle):**
- No user → redirect to `/login` (with return location).
- Role not allowed → `/unauthorized`.
- Not approved and not admin → `/awaiting-approval`, except students on profile-completion / verification-pending / student-dashboard, and alumni under `/alumni*`.

### 6.3 Authentication requirements observed live
- **Page URLs are not server-protected:** all portal paths (e.g. `/student-dashboard`, `/student/docs`, `/admin-dashboard`) return the same **200 HTML shell** to anonymous clients; access control happens client-side in the SPA and server-side in the API.
- Unauthenticated API calls to `/api/auth/me`, `/api/syllabus`, `/api/notifications`, `/api/student/profile`, `/api/admin/users`, `/api/tpo/students` all returned **401** with body `{"error":"Unauthorized: Missing token"}`.
- Public APIs verified 200 without credentials: `/api/announcements`, `/api/branches`.

---

## 7. External Domains (services not hosted on `soet.ac.in`)

| Domain | Role on the site | Live check (2026-12-24) |
|---|---|---|
| `api.soet.ac.in` | Website's JSON backend (`/api/*`, Socket.IO) | 200 on `/`, `/health`, `/api/announcements`, `/api/branches`; 401 on protected; HTTP → 301 HTTPS |
| `drive.google.com` | Syllabus PDF viewer links (21 unique file IDs) | 200 HTML viewer |
| `drive.usercontent.google.com` | Google's direct-download host for those Drive IDs (not linked by the site; checked to characterise the files) | 200, `Content-Disposition` PDF filenames |
| `vikramuniv.ac.in` | Parent university site: Home, Ordinance, Syllabus, Admission, SoET page | All 200; paths `/page/ordinance`, `/page/syllabus`, `/page/admission`, `/page/school-of-engineering-and-technology` |
| `btechresults.vikramuniv.ac.in` | Results portal | 200, title "View Result - Samrat Vikramaditya Vishwavidyalaya" |
| `vikram.mponline.gov.in` | Fees and enrolment (MPOnline) | 200, title "Vikram university" |
| `dte.mponline.gov.in` | DTE online counselling ("Apply now") | 200, title "Directorate of Technical Education" |
| `www.codedcode.tech` → `codedcode.tech` | Code_D_Code society link (Activities) | **Redirect loop** www ↔ apex (301 repeatedly); link does not resolve in tests |
| `www.aicte.gov.in` | AICTE | 200 |
| `wa.me` | Admissions WhatsApp chat | 200 → `api.whatsapp.com/send?...` |
| `maps.google.com` / `www.google.com` | Contact map link / embedded map iframe | 200 → `www.google.com/maps?q=Vikram+University+Ujjain` |
| `instagram.com`, `youtube.com`, `facebook.com`, `x.com`, `linkedin.com` | Social links in footer / structured data | Instagram 200; YouTube 200 → `m.youtube.com`; X 200; LinkedIn 200; Facebook share link returned 400 to non-browser client (may be bot protection, not confirmed dead) |
| `accounts.google.com` | Google Identity Services script for student sign-in | Loaded by login page |
| `fonts.googleapis.com`, `fonts.gstatic.com`, `cdnjs.cloudflare.com`, `static.cloudflareinsights.com` | Fonts, icons, analytics | Loaded by HTML shell |

Non-user-facing references also present in code (libraries/docs): `quilljs.com`, `github.com`, `reactjs.org`, `socket.io`, `schema.org`.

---

## 8. Document Download Mechanisms

1. **Public syllabus documents:** anchor to Google Drive `/file/d/<id>/view?usp=drive_link`, opened in a new tab. No `download` attribute; no college-hosted PDF URL. The file download is handled entirely by Google Drive's viewer (different domain).
2. **Announcements:** attachments (if present) render as `Download <name>` anchors, resolved against `https://api.soet.ac.in` when relative and opened in a new tab. Currently no public announcement has attachments, so no live attachment URL was observed.
3. **No direct document downloads from `soet.ac.in`:** no `.pdf` or other document URLs on the site's own host were found in public pages/bundles; no `<a download>` usage observed.
4. **Authenticated uploads (from shipped frontend code only; not exercised):**
   - Profile photo (`photo`, image/jpeg|png|gif) and portfolio documents (`resumeFile` PDF, `certificateFile`, etc.) → multipart to student APIs.
   - Syllabus PDF (`file`, `.pdf` accept) → multipart at `/api/syllabus`.
   - Announcement attachments/cover image → multipart for admin/HOD/TPO.
   - Chat attachment upload at `/api/chat/upload`.
   - Uploaded file paths are resolved by the site's helper against `https://api.soet.ac.in`.
5. **Contact/newsletter forms** are form POSTs, not document downloads.

---

## 9. Redirects, Transport & Auth Gate Summary

| Check | Observed |
|---|---|
| `http://soet.ac.in/` | **200 directly** — no HTTP→HTTPS redirect observed; no HSTS header |
| `https://www.soet.ac.in/` | **200 directly** — no redirect to apex; canonical link is `https://soet.ac.in/` |
| `https://soet.ac.in` (no slash) | 200 |
| `/about/` (trailing slash) | 200 |
| `/index.html` | 307 → `/` |
| `/about.html`, `/pages/about.html`, `/favicon.ico` | 404 (server) |
| Unknown path (e.g. `/definitely-not-a-real-route-xyz`) | 200 SPA shell; NotFound rendered client-side |
| `/api/announcements` on `soet.ac.in` | 200 HTML SPA shell (not the API) |
| `http://api.soet.ac.in/...` | 301 → HTTPS |
| `/api/announcements/`, `?limit=1` on API | 200 |
| `/api/syllabus`, `/api/auth/me`, `/api/notifications`, `/api/student/profile`, `/api/admin/users`, `/api/tpo/students` | 401 `{"error":"Unauthorized: Missing token"}` |
| Portal page URLs | 200 shell regardless of auth; no server redirects; client-side role/approval guards |
| Drive view link | 200 HTML (no redirect) |
| Drive direct-download endpoint | 200 `application/octet-stream`, `Content-Disposition: attachment; filename="…pdf"` |
| YouTube / wa.me / maps | 301/302 to mobile/alternate hosts |
| `www.codedcode.tech/society` | 301 loop with `codedcode.tech` |

---

## 10. Implications for the App (links back to Batch 1 plan)

- Load the canonical **`https://soet.ac.in/`** origin. Because `www` and plain `http` serve 200 instead of redirecting, the app must enforce HTTPS itself and be deliberate about host handling (session cookies are likely host-scoped; keep the canonical host).
- Because any path returns a 200 HTML shell, the WebView cannot use HTTP status to detect "logged out" — it must rely on the website's own UI/behaviour; never treat a 200 shell as authenticated.
- Keep the WebView's JS, DOM storage, cookies, and `withCredentials` flow intact; login/registration/approval are entirely website-driven.
- Public document downloads are currently **all Google Drive PDFs**; the Drive direct host returns `application/octet-stream` with the real name/extension in `Content-Disposition`. Announcement attachments are a second (currently unused) path resolved against `api.soet.ac.in`.
- `/api/announcements` can be slow/cold-start (observed one timeout) and currently returns a single important notice with no attachments; any native UI depending on it must degrade gracefully.
- External services are spread across `vikramuniv.ac.in`, `btechresults.vikramuniv.ac.in`, `vikram.mponline.gov.in`, `dte.mponline.gov.in`, Google Drive, WhatsApp, Maps, and social domains — none should be assumed to be part of `soet.ac.in`; the broken `codedcode.tech` redirect loop shows why external navigation needs graceful failure.
- No public results data, marks, or restricted student information was accessed or is exposed without authentication.

---

## 11. Limitations of This Inspection

- Authenticated areas were not entered (no test account). Everything about portal forms/upload fields is read from the shipped frontend bundle plus unauthenticated `401` confirmations.
- Public announcement `attachments` is empty, so attachment download behavior could not be observed with real data.
- External sites were only checked for status/title/redirects, not audited internally.
- Website behaviour may change without notice, since it is maintained independently.
