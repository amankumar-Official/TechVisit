# TechVisit — At-Home Device Repair & Technician Booking

**TechVisit** is a single-service-center at-home device repair booking, dispatch, and field workflow platform. It replaces phone-tag scheduling and paper job sheets with structured customer bookings, real-time slot capacity management, technician self-assignment, OTP-verified quotes and completions, spare-part inventory tracking, itemized billing, public customer reviews, and persistent cookie-backed session restoration.

---

## 1. Project Overview

### Real-World Problem
Home appliance and electronics repair centers commonly face double-booked technicians, unclear pricing approvals at the customer's doorstep, untracked spare-part usage, missed appointment windows with no self-service recovery, and lost browser sessions across page reloads.

### Objectives
- Enable customers to register with email OTP verification, report multiple problems per device with problem photos, pick valid 2-hour service windows, track repairs live, reschedule missed unassigned windows, record bill payment, and leave public ratings/reviews.
- Let technicians self-assign open requests within shop capacity limits, respect pre-departure travel thresholds, follow a locked step-by-step visit workflow with quote/completion OTP verification, deduct spare parts idempotently, schedule revisits, and close jobs cleanly.
- Equip administrators with an operational KPI dashboard (including clickable **Expired Requests** filtering), technician account & performance profile views, spare-parts inventory controls, and walk-in/phone desk booking intake.

### Technology Stack (Installed Versions)

| Layer | Technologies & Exact Versions |
| --- | --- |
| **Backend Runtime & Framework** | Java `21` target (`--release 21`), Spring Boot `4.1.3` (WebMVC, Data JPA / Hibernate `ddl-auto=update`, Security, Validation, Mail), Lombok |
| **Database** | MySQL `8.4+` (`mysql-connector-j`), automatic database creation via JDBC URL |
| **Security & Documents** | JJWT `0.12.7` (HMAC-SHA JWT access tokens), `HttpOnly` rotated refresh tokens + CSRF cookies, OpenPDF `3.0.5`, TwelveMonkeys `imageio-webp` `3.12.0` |
| **Frontend** | Angular `21.2.27` (standalone components, signals, RxJS `7.8.2`), Angular Material / CDK `21.2.14`, Material Icons `1.13.14`, TypeScript `5.9.3` |
| **Build & Test Tooling** | Maven `3.10.2`, Angular CLI `21.2.33`, Node.js `v24.18.0`, npm `11.16.0`, Vitest `4.1.12`, JSDOM `28.1.0`, Spring Boot Test / JUnit |

---

## 2. Architecture

### Application Architecture & Repository Layout

TechVisit uses a separated REST backend (`backend/`) and Single-Page Application frontend (`frontend/`). In local development, the Angular dev server proxies `/api/**` requests to `http://localhost:8080` via `frontend/proxy.conf.json`.

```text
TechVisit/
├── .env.example                            # Environment variable template (DB, JWT, SMTP, CORS, Cookies)
├── FEATURES.md                             # Detailed feature & workflow guide
├── README.md                               # Project documentation & setup guide
├── backend/
│   ├── pom.xml                             # Spring Boot 4.1.3 Maven build & dependencies
│   └── src/
│       ├── main/java/com/techvisit/
│       │   ├── config/                     # TechVisitProperties, Clock, dot-env loader, bootstrap admin runner
│       │   ├── controller/                 # Auth, PublicBooking, CustomerPortal, JobCard, RepairPhoto, Review, SparePart, Technician, Dashboard, Customer
│       │   ├── dto/                        # Typed request/response records (auth, publicapi, customer, job, review, admin, inventory)
│       │   ├── entity/                     # JPA entities mapping to MySQL tables
│       │   ├── enums/                      # Role, JobStatus, DeviceType, IssueCategory, IssueOutcome, QuoteDecision, PaymentMethod, etc.
│       │   ├── exception/                  # GlobalExceptionHandler + domain exceptions (400, 401, 403, 404, 409, 413)
│       │   ├── repository/                 # Spring Data JPA repositories & pessimistic lock queries
│       │   ├── security/                   # SecurityConfig (JWT, CORS, CSRF, rate limiting), JwtService, JwtAuthenticationFilter, TrackingCodeCipher
│       │   ├── service/                    # Business services (Booking, JobCard, CustomerPortal, Auth, Review, SparePart, RepairPhoto, InvoicePdf, EmailOtp, etc.)
│       │   └── util/                       # ShopWindowUtils, PricingCalculator, PhoneNormalizer, TrackingCodeUtils, SensitiveTextValidator
│       ├── main/resources/
│       │   └── application.properties      # Unified backend configuration (DB, Hibernate, JWT, Auth Cookies, Visit, Mail, Upload limits)
│       └── test/java/com/techvisit/        # Context & MySQL integration/unit tests
└── frontend/
    ├── angular.json                        # Angular build/test configuration & style budgets
    ├── package.json                        # Angular 21, Material UI & Vitest dependencies
    ├── proxy.conf.json                     # Dev proxy forwarding /api -> http://localhost:8080
    └── src/app/
        ├── core/                           # Guards, HTTP interceptors (loading, error, auth 401 refresh), models, API & auth services
        ├── features/                       # Home, Auth (Login/Register), Booking, My Requests, Track Repair, Workbench, Job Card Detail, Dashboard, Technician Profile, Inventory
        └── shared/                         # Reusable UI components (status badge, timeline card, departure notice, photos, reviews, rating, pipes, validators)
```

### User Roles & Responsibilities

| Role | Capabilities |
| --- | --- |
| **Guest (Unauthenticated)** | View public Home page (`/`), available time slots (`/api/public/slots`), public customer reviews (`/api/public/reviews`), and look up/cancel a specific visit by Job Number + Tracking Code (`/track`). |
| **CUSTOMER** | Register via email OTP (optionally link an existing walk-in booking using its tracking code), book at-home visits with pre-filled profile & problem photos (`/book`), monitor visits, OTPs, timelines, reschedule missed windows, settle bills, and rate/review completed visits (`/my-requests`), vote helpful/not-helpful on homepage reviews. |
| **TECHNICIAN** | Browse unassigned future requests without private contact details (`/workbench`), self-assign visits respecting capacity and overlap rules, track travel departure thresholds, step through on-site workflow (`/job-cards/:id`), record OTP-verified quotes, deduct spare parts, update per-issue outcomes, schedule revisits, and close visits with OTP verification on completion. |
| **ADMIN** | Monitor KPI cards including clickable **Expired Requests** filter (`/dashboard`), create/activate/deactivate technician accounts, view detailed technician profiles & reviews (`/technicians/:id`), manage spare-part catalog and restocking (`/inventory`), register phone/walk-in bookings (`/job-cards/new`), reschedule/cancel open visits, rotate tracking codes, and download backend invoice PDFs via API. |

### Database Tables & Entity Relationships

Hibernate manages schema creation/updates automatically (`spring.jpa.hibernate.ddl-auto=update`) across 8 relational tables:

1. **`users`** (`User`) — Stores staff (`ADMIN`, `TECHNICIAN`) and `CUSTOMER` accounts (`email`, BCrypt `password`, `full_name`, `role`, `specialty`, `active`, `created_at`).
2. **`customers`** (`Customer`) — Stores customer contact records (`name`, unique `phone`, `email`) with optional 1:1 link to `users.id` (supporting both walk-in desk bookings and self-registered customers).
3. **`job_cards`** (`JobCard`) — Central repair entity referencing `customer_id -> customers(id)` and optional `technician_id -> users(id)`. Stores `job_number`, encrypted/hashed tracking codes, OTP fields, device metadata, `reported_issues` (JSON array with per-issue `photoIds`), `status`, schedule (`visit_start`, `visit_end`), quote/billing fields, `closing_summary`, and `@Version` optimistic lock.
4. **`job_status_history`** (`JobStatusHistory`) — Ordered audit trail belonging to `job_card_id -> job_cards(id)` and optional `updated_by -> users(id)` (`event_type`, `status`, `note`, `internal_only`, `actor_type`, `changed_at`).
5. **`spare_parts`** (`SparePart`) — Service-center inventory items (`sku`, `part_name`, `unit_price`, `stock_quantity`, `low_stock_threshold`, `@Version`).
6. **`job_card_parts`** (`JobCardPart`) — Parts consumed by a visit (`job_card_id -> job_cards(id)`, `spare_part_id -> spare_parts(id)`), enforcing uniqueness on `(job_card_id, idempotency_key)` for retry safety.
7. **`repair_reviews`** (`RepairReview`) — One-to-one with `job_card_id -> job_cards(id)` (`rating` 1–5, `review_text`, `helpful_count`, `not_helpful_count`, per-user `voter_votes` JSON, `@Version`).
8. **`refresh_tokens`** (`RefreshTokenSession`) — Persistent rotated refresh sessions (`user_id -> users(id)`, SHA-256 `token_hash`, session `family_id`, `created_at`, `expires_at`, `revoked_at`, `replaced_by_hash`).

---

## 3. Visit Workflow

1. **Scheduling Windows (`ShopWindowUtils`):** Daily 2-hour windows run in the configured shop timezone (`Asia/Kolkata` by default): `10:00–12:00`, `12:00–14:00`, `14:00–16:00`, and `16:00–18:00`. Slot availability enforces shop capacity based on active technician count under database locks (`lockActiveTechnicians`).
2. **Customer Booking (`/book`):** Signed-in customers pick a device type (`MOBILE`, `LAPTOP`, `TABLET`, `OTHER`), describe 1–20 problems with optional JPEG/PNG/WebP photos (up to 3 per problem), select a future date/slot, and provide the visit address.
3. **Missed Windows & Customer Rescheduling (Problem 03):**
   - A booking becomes **expired** when `status == OPEN`, `technician == null`, and `visitStart < now` (evaluated with injected `Clock`).
   - **Customer Portal (`/my-requests`):** Displays a **Visit Window Missed** badge, **Visit Window Missed** in **Assigned Technician** (`Awaiting Technician` when future/open, `Not Assigned` when cancelled), and an amber warning banner stating that no technician accepted before the scheduled start time, offering **Reschedule Visit** (Material date picker + live `/api/public/slots` selection) and **Cancel Request**.
   - **Backend (`PATCH /api/customer/bookings/{jobNumber}/reschedule`):** Re-validates ownership, `OPEN`/unassigned/expired criteria, optimistic `version`, future shop hours, and active capacity under pessimistic locks; preserves job number, device, issues, and photos; records both prior and rescheduled windows in `job_status_history`.
   - **Public Tracking (`/track`) & Admin (`/dashboard`):** Public tracking surfaces the missed window state (`No technician accepted your request before the scheduled start time`), updates **Assigned Technician** (`Visit Window Missed` / `Awaiting Technician` / `Not Assigned`), and directs signed-in customers to `/my-requests` or guests to sign in. Admin Dashboard exposes a clickable amber **Expired Requests** card (`expiredOpenJobs`) filtering `GET /api/job-cards?expired=true`.
4. **Technician Acceptance & Pre-Departure Control (Problem 04):**
   - Technicians view non-expired open requests in **Workbench → Available Requests** (with masked private contact info) and claim a job (`POST /api/job-cards/{id}/accept`), locking overlapping time checks.
   - Configured departure lead threshold: `techvisit.visit.early-start-minutes=60` in `application.properties` (applied automatically to scheduled revisits as well).
   - `earliestDepartureTime = visitStart - earlyStartMinutes`. While `now < earliestDepartureTime`, both **Workbench → My Visits** and **Job Details → Step 1** disable **Start Travel / On The Way**, display a clock icon, scheduled time, earliest permitted departure message, and a live countdown (`RxJS` interval cleaned up on destroy) that automatically enables departure once the threshold arrives. The server independently rejects premature `ACCEPTED → ON_THE_WAY` attempts with **HTTP `409 Conflict`**.
5. **On-Site Repair Steps (`/job-cards/:id`):**
   - **Step 1 → Step 2 (`ON_THE_WAY → ON_SITE`):** Generates a 6-digit Quote Approval OTP visible to the customer.
   - **Step 3 (Quote & OTP):** Technician enters diagnosis and maximum estimate cap; customer approval requires the 6-digit approval OTP (skipped only when resuming an unchanged approved quote after parts wait or revisit).
   - **Step 4 (Parts & Labor):** Deduct spare parts idempotently (reusing client `Idempotency-Key` UUID on retry), adjust labor charge within the approved cap, or mark `WAITING_FOR_PARTS` / schedule a revisit (`POST /api/job-cards/{id}/revisit`).
   - **Step 5 & Step 6 (`FIXED` / `UNRESOLVED` & Close):** Mark all reported issues, then close as `COMPLETED` (requires customer's 6-digit completion OTP) or `UNRESOLVED` (allowing early closure from field stages if needed). Private contact/address fields automatically mask upon closure or cancellation.

---

## 4. Service Features

- **Ratings & Public Customer Reviews:** After a visit reaches `COMPLETED`, the owning customer can submit and edit a 1–5 star rating and optional written feedback (`PUT /api/customer/bookings/{jobNumber}/review`). Before saving, the review dialog explicitly informs customers that their **name**, rating, and written feedback appear publicly on TechVisit and the technician's profile. Recent written reviews render publicly on `/` (`What customers say` with customer names) and on technician profiles; authenticated users may toggle **Helpful** / **Not helpful** votes once per user (`POST /api/reviews/{id}/vote`).
- **Repair Photos & Live Camera Capture:** Each issue accepts up to 3 JPEG, PNG, or WebP photos (`<= 5 MB` each; backend validates decoded dimensions up to `50 MP` and `16,384 px` max edge, stores re-encoded JPEG display copies and `360 px` thumbnails under `TECHVISIT_PHOTO_DIR`). Frontend offers drag/drop upload, live camera capture modal (`getUserMedia` with front/rear camera toggle + retake + mobile `<input capture="environment">` fallback), fullscreen preview, replace, and remove controls.
- **Technician Profiles (`/technicians/:id`):** Admins click any technician name on `/dashboard` or job tables to view their specialty, staff reference, active status, average rating, 5-star to 1-star breakdown, visit counts, public written reviews, and recent jobs.
- **Spare-Parts Inventory (`/inventory`):** Admins add and update parts (`sku`, `partName`, `unitPrice`, `stockQuantity`, `lowStockThreshold`). Low-stock parts highlight in red on Inventory and Admin Dashboard; deductions use optimistic locking + `Idempotency-Key` deduplication.
- **Billing, Itemized PDF Invoices & Payment Workflow:**
  - Billing equals `(partsSubtotal + laborCharge)` plus GST (`taxPercent`, default `18.00%`) minus `advancePaid`, yielding `balanceDue`. Total cost cannot exceed an approved estimate cap.
  - **Itemized PDF Invoices:** Generated cleanly via OpenPDF (`GET /api/job-cards/{id}/invoice`, Admin-authorized endpoint returning `application/pdf`). Note: the Admin job-detail UI intentionally omits the PDF download button per streamlined desk requirements while keeping the API endpoint available.
  - **Current Payment Workflow & Limitations:** Once a repair is closed (`COMPLETED` or `UNRESOLVED`) with an approved quote and positive `balanceDue`, the customer opens **My Repair Requests** and selects **UPI**, **Debit / Credit Card**, **Net Banking**, or **Cash to Technician** with an optional payment reference (`POST /api/customer/bookings/{jobNumber}/pay`). **Limitations:** this records full remaining balance settlement inside TechVisit (`advancePaid += balanceDue`, appends `PAYMENT_RECORDED` to timeline) as a self-reported/desk-confirmed payment record; there is **no** live payment gateway SDK, card processing, UPI callback, or webhook verification implemented yet, and partial customer online installments are not supported.

---

## 5. API and Sessions

### REST Endpoint Summary

| Group | Method & Path | Access | Purpose |
| --- | --- | --- | --- |
| **Auth & Sessions** | `POST /api/auth/register/email-otp`, `POST /api/auth/register` | Public | Email OTP dispatch & customer registration |
| | `GET /api/auth/csrf` | Public | Ensure `XSRF-TOKEN` cookie is present for cookie-backed session actions |
| | `POST /api/auth/login` | Public | Authenticate credentials, issue access JWT + `HttpOnly` refresh cookie + `XSRF-TOKEN` |
| | `POST /api/auth/refresh` | Public (Cookie + CSRF) | Validate & rotate refresh cookie, renew short-lived access JWT |
| | `GET /api/auth/me` | Authenticated | Return active signed-in user's `email`, `fullName`, and `role` |
| | `POST /api/auth/logout` | Public (CSRF if cookie) | Revoke refresh token family server-side & clear cookies |
| **Public & Tracking** | `GET /api/public/slots?date=YYYY-MM-DD` | Public | List available 2-hour future shop windows |
| | `GET /api/public/track/{jobNumber}` / `POST .../cancel` | `X-Tracking-Code` | Track or cancel booking before departure |
| | `POST /api/public/requests` (JSON / Multipart) | `CUSTOMER` | Submit new repair request with optional photos |
| **Customer Portal** | `GET /api/customer/profile`, `GET /api/customer/bookings`, `GET /api/customer/bookings/{jobNumber}` | `CUSTOMER` | Customer profile & own bookings (including OTPs & `expired` flags) |
| | `POST /api/customer/bookings` (JSON / Multipart) | `CUSTOMER` | Create customer repair request |
| | `PATCH /api/customer/bookings/{jobNumber}/reschedule` | `CUSTOMER` | Reschedule expired unassigned request to future slot |
| | `POST /api/customer/bookings/{jobNumber}/cancel`, `POST .../pay` | `CUSTOMER` | Cancel before departure or record full balance settlement |
| **Reviews & Photos** | `GET /api/public/reviews` / `GET /api/reviews` | Public / Auth | Latest public reviews (with current user's vote when signed in) |
| | `POST /api/reviews/{id}/vote` | Authenticated | Toggle helpful / not-helpful review vote |
| | `PUT /api/customer/bookings/{jobNumber}/review` | `CUSTOMER` | Create/update rating & written review for completed visit |
| | `GET /api/repair-photos/{jobNumber}/{id}` | Customer / Staff | Fetch authorized display or `?size=thumb` photo |
| **Technician & Staff** | `GET /api/job-cards/available`, `POST /api/job-cards/{id}/accept` | `TECHNICIAN` | List open unexpired requests & self-assign |
| | `GET /api/job-cards?status=&search=&expired=&page=&size=` | `ADMIN`, `TECHNICIAN` | List visits (filtered for expired open jobs when `expired=true`) |
| | `GET /api/job-cards/{id}`, `POST /api/job-cards/{id}/release` | `ADMIN`, `TECHNICIAN` | Detailed job card & release prior to departure |
| | `PATCH /api/job-cards/{id}/status`, `POST .../quote`, `PATCH .../issues/{issueId}`, `POST .../parts`, `POST .../revisit`, `POST .../close` | `TECHNICIAN` | Execute step-by-step field repair lifecycle |
| **Admin Operations** | `GET /api/dashboard/summary` | `ADMIN` | Service overview KPIs including `expiredOpenJobs` |
| | `GET /api/users/technicians`, `GET .../{id}/profile`, `POST ...`, `PATCH .../{id}/active` | `ADMIN` | Manage technicians & view individual performance profiles |
| | `GET /api/spare-parts`, `POST /api/spare-parts`, `PUT /api/spare-parts/{id}` | Staff (`GET`) / `ADMIN` | Spare-part catalog & restocking |
| | `POST /api/customers/lookup`, `POST /api/job-cards`, `POST .../cancel`, `PATCH .../schedule`, `POST .../tracking-code`, `GET .../invoice` | `ADMIN` | Phone booking intake, admin cancel/reschedule, tracking code rotation, PDF invoice |

### Authentication, Cookie Security & Session Restoration (Problem 05)
- **Token Storage:** Access JWTs (`techvisit.jwt.expiration-minutes=120`) live strictly in Angular signal memory — **no tokens are stored in `localStorage` or `sessionStorage`**.
- **Refresh Cookie Rotation:** Successful login issues an opaque 256-bit `HttpOnly` refresh cookie (`tv_refresh_token`, `Path=/api/auth`, SHA-256 hashed in `refresh_tokens`). Each `POST /api/auth/refresh` atomically locks the token row, verifies it is unrevoked, unexpired, and the user account is still `active`, rotates to a new token in the same `familyId`, and immediately revokes the entire session family if token reuse is detected.
- **Account Deactivation & Confirmed Logout:** Deactivating a technician immediately revokes active refresh sessions in DB; `POST /api/auth/logout` validates `X-XSRF-TOKEN`, revokes the token family server-side, and clears both `tv_refresh_token` and `XSRF-TOKEN` (`Max-Age=0`). `AuthService.logout()` waits for the backend response before clearing in-memory credentials, closing the drawer, displaying `"Signed out of TechVisit."`, and redirecting to `/login`, surfacing any backend error cleanly without dropping the active session.
- **CSRF & CORS:** Spring Security configures `allowCredentials=true` (`X-XSRF-TOKEN` allowed header), enforces `CookieCsrfTokenRepository.withHttpOnlyFalse()` (`Max-Age` aligned to `TECHVISIT_REFRESH_EXPIRATION_DAYS`, preserving `Max-Age=0` removal on logout), and binds `NullAuthenticatedSessionStrategy` so ordinary stateless Bearer-JWT requests never wipe the `XSRF-TOKEN` cookie. Cookie `Secure` (`TECHVISIT_COOKIE_SECURE`), `SameSite` (`TECHVISIT_REFRESH_COOKIE_SAME_SITE`), and expiry days (`TECHVISIT_REFRESH_EXPIRATION_DAYS`) are configurable per environment.
- **Angular Initialization & Single-Flight Retry:** `provideAppInitializer` calls `AuthService.restoreSession()` while showing the top progress bar and `"Checking session..."` header indicator without sign-in screen flicker. Route guards await any in-flight initialization, preserving deep links (`/my-requests`, `/workbench`, `/dashboard`, `/job-cards/:id`) across repeated reloads and new tabs while allowing guests onto public routes (`/`, `/track`). Simultaneous HTTP `401` responses share one in-flight `/api/auth/refresh` via `shareReplay` (recovering a missing XSRF cookie via `GET /api/auth/csrf` if needed) and retry each protected request at most once (`AUTH_RETRIED` context token).

---

## 6. Run and Verify

### Prerequisites
- **Java JDK 21+** (`mvn` / project compiles with `--release 21`)
- **Maven 3.9+** (`3.10.2` tested)
- **MySQL 8.4+** running locally on `localhost:3306`
- **Node.js `24.18.0` & npm `11.16.0`**

### Local Installation & Configuration
1. Copy `.env.example` to `.env` (gitignored) or export variables in your shell (`DotEnvEnvironmentPostProcessor` reads `TechVisit/.env` or `TechVisit/backend/.env` automatically):
   ```bash
   export DB_USERNAME=root
   export DB_PASSWORD=<your-local-mysql-password>
   export TECHVISIT_JWT_SECRET=$(openssl rand -base64 64 | tr -d '\n')
   ```
   Optional mail & photo variables (see [application.properties](backend/src/main/resources/application.properties)):
   - `MAIL_HOST`, `MAIL_PORT`, `MAIL_USERNAME`, `MAIL_PASSWORD`, `MAIL_FROM` (needed for real email OTP delivery during customer signup)
   - `TECHVISIT_PHOTO_DIR` (defaults to `${user.home}/.techvisit/repair-photos`)
   - `TECHVISIT_COOKIE_SECURE=true` (enable in HTTPS production)
   - `TECHVISIT_VISIT_EARLY_START_MINUTES=60` (set via `techvisit.visit.early-start-minutes`)

2. **Start the Backend (first launch includes initial Admin bootstrap variables):**
   ```bash
   cd backend
   TECHVISIT_BOOTSTRAP_ADMIN_EMAIL=owner@yourshop.com \
   TECHVISIT_BOOTSTRAP_ADMIN_PASSWORD=<strong-password> \
     mvn spring-boot:run
   ```
   MySQL creates `techvisit_db` automatically (`createDatabaseIfNotExist=true`), and Hibernate creates/updates all 8 tables (`ddl-auto=update`). Omit the two `TECHVISIT_BOOTSTRAP_ADMIN_*` variables on subsequent runs.

3. **Start the Frontend:**
   ```bash
   cd frontend
   npm install
   npm start
   ```
   Open `http://localhost:4200`.

### Automated Tests & Production Build
- **Backend tests (against local MySQL `techvisit_test_db`):**
  ```bash
  cd backend
  DB_USERNAME=root DB_PASSWORD=<your-local-mysql-password> mvn test
  ```
- **Frontend type-check, production build & Vitest unit tests:**
  ```bash
  cd frontend
  npx tsc --noEmit --noUnusedLocals --noUnusedParameters
  npm run build
  npm test -- --watch=false
  ```

### Known Limitations & Future Improvements
- **Known Limitations:** Customer payment recording tracks self-reported / desk-verified full balance settlements without live gateway webhooks; customer signup OTP emails require valid SMTP credentials (`MAIL_USERNAME` / `MAIL_PASSWORD`); uploaded repair photos live on the backend host filesystem (`TECHVISIT_PHOTO_DIR`) rather than object storage.
- **Future Improvements:** Integrate Stripe/Razorpay payment orders & signature verification webhooks, store repair photos in S3-compatible object storage, add WebSocket/SSE live push updates for in-flight dispatch timelines, and offer SMS notifications alongside email OTP.
