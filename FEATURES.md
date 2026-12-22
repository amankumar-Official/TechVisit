# TechVisit Features & Workflow Guide

This guide describes the complete end-to-end features implemented across the **Spring Boot 4.1.3** backend and **Angular 21** frontend, including customer self-service, field repair operations, inventory and billing, public reviews, problem photos, and persistent authentication sessions.

---

## 1. Customer Booking, Multi-Problem Reporting & Photos

### Multi-Problem Device Intake
- From the Home page (`/`), customers can pick a device (`Mobile phone`, `Laptop`, `Tablet`, `Other electronics`) and quick-select common problems, or open **Book Repair** (`/book`) directly when signed in.
- Each repair booking supports **1 to 20 separate problems** on a single device, categorized (e.g., Display & Screen, Battery & Power, Charging Port, Software & OS, Speaker / Mic, Camera, Overheating / Fan, Keyboard / Touchpad, General Checkup) with its own description and optional private notes.

### Problem Photos & Live Camera Capture
- Each reported problem accepts up to **3 JPEG, PNG, or WebP photos** (up to **5 MB** per image).
- On Step 1 of **Book Repair** (`/book`), customers can:
  - Drag and drop images into the upload zone or click **Choose photos**.
  - Click **Camera** to open an in-page live camera capture dialog (`navigator.mediaDevices.getUserMedia`) with front/rear camera switching (`Switch Camera`), capture preview, **Retake**, and **Use photo** controls (with automatic fallback to `<input capture="environment">` on browsers without live camera streams).
  - Click any photo thumbnail to open the enlarged full-screen preview modal (`PhotoViewerComponent`).
  - Click **Replace** (`swap_horiz`) or **Remove** (`delete_outline`) on individual thumbnails before submitting the booking.
- Backend storage (`RepairPhotoService`) validates decoded image headers and resolution (up to 50 MP / 16,384 px longest edge), re-encodes sanitized JPEG copies (display max `2560 px`, thumbnail max `360 px`) under `TECHVISIT_PHOTO_DIR` (`~/.techvisit/repair-photos` by default), stores per-problem `photoIds` inside `job_cards.reported_issues`, and rolls back newly saved files if booking creation fails.
- Access to `/api/repair-photos/{jobNumber}/{id}` is restricted to the owning customer, administrators, technicians inspecting open requests (or the technician assigned after acceptance).

---

## 2. Scheduling, Capacity, Missed Windows & Rescheduling

### Visit Slots & Shop Capacity
- Visits operate in 4 daily two-hour **Asia/Kolkata (IST)** windows: `10:00–12:00`, `12:00–14:00`, `14:00–16:00`, and `16:00–18:00`.
- Both public slot lookup (`/api/public/slots`) and booking/rescheduling transactions check total capacity against currently active technicians under database pessimistic locks (`lockActiveTechnicians`).

### Technician Self-Assignment & Concurrency Control
- **Workbench → Available Requests (`/workbench`):** Technicians view open, non-expired requests (private customer name, phone, email, and street address remain hidden before acceptance) along with per-problem photos and descriptions.
- Clicking **Accept Visit** verifies optimistic lock `version`, shop capacity, and ensures the technician has no overlapping active visit; competing technicians receive `409 Conflict` with no private data exposure.

### Missed Visit Windows & Customer Rescheduling
- If a visit stays `OPEN` with no assigned technician past its scheduled `visitStart` time, TechVisit marks it **expired** (`Visit Window Missed`).
- Expired requests automatically drop out of the technician queue so technicians never accept stale windows.
- **My Repair Requests (`/my-requests`):** Displays an amber **Visit Window Missed** badge and banner stating that no technician accepted the request before the scheduled start time, shows **Visit Window Missed** under **Assigned Technician** (`Awaiting Technician` when future/open, `Not Assigned` when cancelled), and provides **Reschedule Visit** and **Cancel Request** actions.
- **Reschedule Dialog:** Shows the missed window, a Material calendar date picker (`Asia/Kolkata`), live available future slots, loading/error states, and saves via `PATCH /api/customer/bookings/{jobNumber}/reschedule`. Rescheduling preserves the original `jobNumber`, customer, device, problems, and uploaded photos, logs both windows in `job_status_history`, and returns the request to the open queue.
- **Public Tracking (`/track`) & Admin Dashboard (`/dashboard`):** Public lookup shows the **Visit Window Missed** banner stating that no technician accepted the request before the scheduled start time, aligns **Assigned Technician** (`Awaiting Technician` / `Visit Window Missed` / `Not Assigned`), and directs signed-in customers to **My Repair Requests** (or guests to sign in). Admin Dashboard highlights a clickable amber **Expired Requests** KPI card (`expiredOpenJobs`) that filters `GET /api/job-cards?expired=true` with a clear empty state.

---

## 3. Technician Field Workflow & Early Departure Control

### Configurable Pre-Departure Threshold (`techvisit.visit.early-start-minutes=60`)
- Technicians can accept future appointments or schedule return visits (`revisits`) well ahead of time.
- Both **Workbench → My Visits** cards and **Job Card Details → Step 1** enforce `earliestDepartureTime = visitStart - earlyStartMinutes` (60 minutes before scheduled start by default, including scheduled revisits).
- While current time is before `earliestDepartureTime`, **Start Travel / On The Way** is disabled and displays a clock icon, scheduled appointment time, the earliest departure rule (e.g., *"You can start travelling at 1:00 PM, 60 minutes before your scheduled visit."*), and a live reactive countdown (*"Available in 2 hours 15 minutes"*) that automatically unlocks the button when the threshold arrives.
- Backend `JobCardService.updateJobStatus` independently rejects any premature `ACCEPTED → ON_THE_WAY` transition with **HTTP `409 Conflict`** naming the earliest permitted departure time, while continuing to allow delayed accepted visits and enforcing concurrent in-field visit limits (`ON_THE_WAY` / `ON_SITE` / `IN_REPAIR`).

### Locked Field Progression, OTP Verification & Issue Outcomes
- **Step 1 (`ON_THE_WAY`) → Step 2 (`ON_SITE`):** Marking arrival generates a customer-visible **6-digit Quote Approval OTP**.
- **Step 3 (Quote Approval):** Recording an approved maximum estimate requires verifying the customer's 6-digit Quote Approval OTP and unlocks repairs (`IN_REPAIR`).
- **Step 4 (Spare Parts & Labor):** Technicians deduct spare parts using live catalog inventory with client `Idempotency-Key` protection (safe double-click and network retry deduplication) and update labor charges within the approved estimate cap.
- **Revisits & Waiting for Parts:** If replacement parts or follow-up work are needed, technicians can transition to `WAITING_FOR_PARTS` or schedule a future revisit (`ACCEPTED` with new visit window, subject to departure rules and overlap checks).
- **Step 5 & Step 6 (Per-Issue Outcomes & Closure):** Each reported problem is resolved independently as **Fixed** (`FIXED`) or **Unresolved** (`UNRESOLVED`). Closing a fully fixed job as **Completed** requires entering the customer's **6-digit Work Completion OTP**; unresolved or early closures close as `UNRESOLVED`. Customer private details automatically mask once closed.

---

## 4. Inventory, Billing, Payments & Session Restoration

### Spare-Parts Inventory Management
- Admins manage stock levels, pricing, SKUs, and `lowStockThreshold` alerts on `/inventory`.
- Low-stock parts surface both on Inventory and Admin Dashboard; stock decrements atomically check optimistic version and prevent negative inventory.

### GST Billing, Invoices & Payment Recording
- Totals calculate `(partsSubtotal + laborCharge)` plus GST (`taxPercent`, default `18.00%`) minus `advancePaid` = `balanceDue`, capped within any approved quote estimate.
- Admin PDF invoice generation is served via `GET /api/job-cards/{id}/invoice` (OpenPDF `application/pdf`).
- Customers with completed/unresolved quoted jobs carrying a positive `balanceDue` can record full balance payment under **My Repair Requests** via **UPI**, **Debit / Credit Card**, **Net Banking**, or **Cash to Technician** (with optional payment reference). *(Recorded internally as full balance settlement; no external payment gateway or webhook integration is active.)*

### Session Restoration & Confirmed Logout Across Roles (Refresh & Multi-Tab)
- On browser refresh or direct protected URL entry (`/my-requests`, `/book`, `/workbench`, `/dashboard`, `/technicians/:id`, `/inventory`, `/job-cards/:id`), Angular runs `AuthService.restoreSession()` via `provideAppInitializer`, displays a top progress indicator without flashing the sign-in page, and keeps route guards waiting until the session check finishes.
- Refresh tokens live in `HttpOnly` rotated cookies (`tv_refresh_token`, `Path=/api/auth`) backed by the `refresh_tokens` table, verified via `POST /api/auth/refresh`, user verification via `GET /api/auth/me`, and invalidated on `POST /api/auth/logout` or technician deactivation — with **zero** tokens persisted in `localStorage` or `sessionStorage`.
- `SecurityConfig` preserves `XSRF-TOKEN` across stateless Bearer-JWT API calls via `NullAuthenticatedSessionStrategy` and retains its configured cookie lifetime across refreshes while clearing both `tv_refresh_token` and `XSRF-TOKEN` on logout.
- `AuthService.logout()` sends `POST /api/auth/logout` with `X-XSRF-TOKEN` protection and waits for server confirmation before clearing the in-memory session, closing the navigation drawer, showing confirmation, and redirecting to `/login`; failed logout requests surface an error message and leave the current session intact.
- Protected HTTP requests expiring with `401` share one in-flight refresh request across concurrent calls (falling back to `GET /api/auth/csrf` if the XSRF cookie is missing) and retry each original request at most once with CSRF protection (`X-XSRF-TOKEN`).

---

## 5. Customer Ratings, Public Written Reviews & Technician Profiles

- **Editable Customer Ratings & Public Written Feedback:** Customers with a `COMPLETED` repair can click **Rate visit** (or **Edit review**) in **My Repair Requests** to submit a 1–5 star score and optional written feedback up to 1,000 characters (`PUT /api/customer/bookings/{jobNumber}/review`). Each booking has one updatable review.
- **Public Visibility Notice:** Before submission, the review editor clearly informs customers that their **name**, rating, and written feedback appear publicly on TechVisit and on the technician's profile.
- **Homepage Feedback & Voting (`What customers say`):** Recent written reviews display publicly on the TechVisit homepage with the star rating label, comment, **customer's name**, and vote counts. Guests view reviews in read-only mode; authenticated users (`CUSTOMER`, `TECHNICIAN`, `ADMIN`) can click **Helpful** or **Not helpful** once per review (toggling/changing their vote via `POST /api/reviews/{id}/vote`).
- **Admin Technician Profiles (`/technicians/:id`):** Clicking any technician's name from the Admin Dashboard or job tables opens their profile, showing account metadata, average score, 5-star to 1-star rating breakdown, active/completed/unresolved job counts, all public reviews for that technician with customer names, and recent job history.
