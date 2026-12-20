# TechVisit — At-Home Device Repair & Technician Booking

**TechVisit** is a single-service-center field repair booking and dispatch application built with **Spring Boot 4.1.3 (Java 21)**, **Angular 21**, and **MySQL 8.4**. Customers create an account and sign in to book home repair visits, automatically track all their repair requests in **My Repair Requests** (and via tracking-code backup for shop phone/walk-in bookings), and technicians self-assign open requests, record diagnoses/quotes with customer consent, track per-issue outcomes, deduct spare parts idempotently, and generate itemized PDF invoices.

---

See [FEATURES.md](FEATURES.md) for setup, photo storage and a walkthrough of customer ratings, reviews and problem photos.

## Architecture & Repository Layout

```text
TechVisit/
├── backend/                # Spring Boot 4.1.3 REST API, Hibernate JPA, MySQL, OpenPDF, Spring Security + JWT
├── frontend/               # Angular 21 standalone + Material UI + Vitest
├── .env.example            # Safe environment configuration template
├── FEATURES.md             # Reviews and photos walkthrough
└── README.md               # Setup, run, test, and smoke-test guide
```

---

## Prerequisites

- **Java:** JDK 21+ (project targets `--release 21`)
- **Maven:** 3.9+
- **MySQL 8.4+:** Local MySQL Server running on `localhost:3306`
- **Node.js & npm:** Node.js 24 LTS (`24.18.0`), npm `11.16.0`

---

## 1. Local MySQL & Environment Setup

Start your local MySQL Server on port `3306` (for example via macOS **System Settings -> MySQL**).

All backend settings live in a single file: [application.properties](backend/src/main/resources/application.properties). Because `createDatabaseIfNotExist=true` is enabled in the local JDBC URL, Spring Boot creates `techvisit_db` automatically on startup with zero manual SQL (and tests automatically create and use a separate `techvisit_test_db` database).

*(Optional — if you prefer a dedicated non-root user instead of `root`, run once in MySQL:)*
```sql
CREATE DATABASE IF NOT EXISTS techvisit_db CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE USER IF NOT EXISTS 'techvisit_app'@'localhost' IDENTIFIED BY 'techvisit_local_pass';
GRANT ALL PRIVILEGES ON techvisit_db.* TO 'techvisit_app'@'localhost';
FLUSH PRIVILEGES;
```

### Required Environment Variables
All configuration properties bind from [application.properties](backend/src/main/resources/application.properties) with **no** default passwords, secrets, or bootstrap admin credentials committed in source control. Supply database credentials and a JWT signing key via OS environment variables or a local, gitignored `.env` file (either in `TechVisit/.env` or `TechVisit/backend/.env`, which `DotEnvEnvironmentPostProcessor` detects automatically at lowest precedence for IntelliJ and `mvn spring-boot:run`; see [.env.example](.env.example)):

```bash
export DB_USERNAME=root
export DB_PASSWORD=<your-local-mysql-password>
export TECHVISIT_JWT_SECRET=$(openssl rand -base64 64 | tr -d '\n')
```

---

## 2. Running the Application Locally

### Backend
Hibernate (`spring.jpa.hibernate.ddl-auto=update`) creates and updates all 7 MySQL tables automatically on startup. There is **no** hardcoded demo data, and first-admin creation stays disabled unless explicitly configured.

Before your very first startup (so you can sign in as the initial Admin), pass your chosen Admin email and password alongside the required environment variables:

```bash
cd backend
DB_USERNAME=root \
DB_PASSWORD=<your-local-mysql-password> \
TECHVISIT_JWT_SECRET=$(openssl rand -base64 64 | tr -d '\n') \
TECHVISIT_BOOTSTRAP_ADMIN_EMAIL=owner@yourshop.com \
TECHVISIT_BOOTSTRAP_ADMIN_PASSWORD=your-strong-password \
  mvn spring-boot:run
```
`BootstrapAdminRunner` creates that Admin account once if absent. On subsequent launches, omit the bootstrap variables and manage technicians (`/dashboard` -> **Add Technician**) and spare parts (`/inventory` -> **Add Spare Part**) directly in the UI.

- API base URL: `http://localhost:8080/api` (test endpoints directly via Postman or curl)

### Frontend (Angular 21 with `/api` proxy)
```bash
cd frontend
npm install
npm start
```
- Open `http://localhost:4200` (automatically proxies `/api/*` to `http://localhost:8080`).

---

## 3. Multi-Session Walkthrough (With Your Real Staff & Inventory)

1. **Admin Setup (`/login` → `/dashboard`, `/inventory`):** Sign in with your bootstrapped Admin credentials, create technician accounts (`Add Technician`), and add your spare parts catalog (`Add Spare Part`).
2. **Customer Registration & Booking (`/` → `/login` / `/register` → `/book` → `/my-requests`):** Open `http://localhost:4200` (lands on the shared **TechVisit** Home Page), click **Book a repair** or select a device (`Mobile phone`, `Laptop`, `Tablet`, `Other electronics`) to pre-select symptoms and sign in or create an account. Clicking **TechVisit** in the top bar returns to `/` for any role. Once signed in, open **Book Repair** (`/book`) where your contact profile is pre-filled, complete the 3-step booking flow (`Device` → `Visit time` → `Address`), optionally inspect **What technicians see** (shows device, area, and problems only), and track all submitted jobs live under **My Requests** (`/my-requests`) or via tracking-code lookup (`/track`).
3. **Technician Acceptance (`/login` → `/workbench`):** Open `/workbench` in two technician sessions. Both technicians see shared symptoms in **Available Requests** (no private contact details). The first technician clicks **Accept Visit** → job moves to **My Visits** and private address/contact fields unlock in `/job-cards/:id`. A competing technician clicking **Accept Visit** receives `409 Conflict` with no private data, and both tabs refresh automatically.
4. **Technician Field Visit (`/job-cards/:id`):** Mark **Start Travel (On The Way)** → **Mark Arrived (On Site)** → record diagnosis & customer's in-person quote approval → add spare parts (idempotent UUID `Idempotency-Key` reused on retry) & labor charge → record per-issue outcomes (`FIXED` / `UNRESOLVED`) → close the job cleanly (private contact/address fields mask immediately on closure).
5. **Customer (`/my-requests` or `/track`) & Admin (`/dashboard`, `/inventory`, `/job-cards/:id`):** Customer sees live status, per-issue outcomes, and final INR totals. Admin monitors KPIs, low-stock alerts in `/inventory`, creates phone bookings on `/job-cards/new` (which require verifying an existing Job Number and Tracking Code before linking during customer self-registration), and downloads `invoice-TV-YYYY-NNNN.pdf`.

---

## 4. Curl Smoke Test

```bash
# 1. Register a customer account (returns created account summary without auto-login)
curl -s -X POST http://localhost:8080/api/auth/register \
  -H "Content-Type: application/json" \
  -d '{"fullName":"Riya Kapoor","phone":"9876543219","email":"riya@example.com","password":"Password123"}'

# 2. Sign in as the registered customer to get a JWT access token
CUST_TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"riya@example.com","password":"Password123"}' \
  | python3 -c "import sys,json; print(json.load(sys.stdin)['token'])")

# 2. Fetch available slots for tomorrow (example date)
TOMORROW=$(date -v+1d +%Y-%m-%d 2>/dev/null || date -d '+1 day' +%Y-%m-%d)
SLOTS=$(curl -s "http://localhost:8080/api/public/slots?date=$TOMORROW")
SLOT_START=$(echo "$SLOTS" | python3 -c "import sys,json; print(json.load(sys.stdin)[2]['visitStart'])")

# 3. Submit authenticated 3-issue repair request
BOOKING=$(curl -s -X POST http://localhost:8080/api/public/requests \
  -H "Authorization: Bearer $CUST_TOKEN" \
  -H "Content-Type: application/json" \
  -d "{
    \"name\": \"Riya Kapoor\",
    \"phone\": \"9876543219\",
    \"deviceType\": \"LAPTOP\",
    \"deviceBrandModel\": \"Dell XPS 13 9310\",
    \"reportedIssues\": [
      {\"category\": \"POWER_BATTERY\", \"symptom\": \"Runs only on charger\"},
      {\"category\": \"THERMAL_COOLING\", \"symptom\": \"Overheats on video calls\"},
      {\"category\": \"KEYBOARD_INPUT\", \"symptom\": \"Two keys unresponsive\"}
    ],
    \"area\": \"Indiranagar\",
    \"city\": \"Bengaluru\",
    \"postalCode\": \"560038\",
    \"addressLine\": \"18, 100 Feet Road\",
    \"visitStart\": \"$SLOT_START\"
  }")
echo "$BOOKING"
JOB_NUM=$(echo "$BOOKING" | python3 -c "import sys,json; print(json.load(sys.stdin)['jobNumber'])")
TRACK_CODE=$(echo "$BOOKING" | python3 -c "import sys,json; print(json.load(sys.stdin)['trackingCode'])")

# 4. List signed-in customer's repair requests or track via X-Tracking-Code
curl -s http://localhost:8080/api/customer/bookings -H "Authorization: Bearer $CUST_TOKEN"
curl -s "http://localhost:8080/api/public/track/$JOB_NUM" -H "X-Tracking-Code: $TRACK_CODE"

# 5. Login as Admin (created via bootstrap or UI) and view dashboard summary
ADMIN_TOKEN=$(curl -s -X POST http://localhost:8080/api/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"<your-admin-email>","password":"<your-admin-password>"}' | python3 -c "import sys,json; print(json.load(sys.stdin)['token'])")
curl -s http://localhost:8080/api/dashboard/summary -H "Authorization: Bearer $ADMIN_TOKEN"
```

---

## 5. Automated Test & Build Commands

### Backend (Maven + Local MySQL `techvisit_test_db`)
```bash
cd backend
DB_USERNAME=root DB_PASSWORD=<your-local-mysql-password> mvn test
```

### Frontend (Angular 21 Build & Vitest)
```bash
cd frontend
npm run build
npm test -- --watch=false
```

### Clean Archive / Handover Preparation
Before creating a ZIP archive for submission or handover, strip generated build artifacts and dependencies (`rm -rf backend/target frontend/node_modules frontend/dist frontend/.angular .env`) and rotate any local DB password, JWT key, or admin password you used on your machine.

---

## 6. Verification Status

### Verified Locally
- Backend compilation and **26** Maven JUnit 6 + Spring Security integration tests (`PersistenceFoundationIntegrationTest`, `SecurityAndPublicApiIntegrationTest`, `BookingConcurrencyAndWorkflowIntegrationTest`, `InventoryBillingPdfAndAdminIntegrationTest`, `TechVisitApplicationContextTest`, and unit tests) against local MySQL (`techvisit_test_db`) using Hibernate `ddl-auto=update`.
- Frontend build (`ng build`, AOT + lazy feature chunks) and **46** Vitest specs across **14** test files covering problem photo selection, upload and preview, reviews, the shared Home page, interactive device/problem picker (`repair-picker`), navbar `TechVisit` routing across roles, customer signup/login with query-param selection preservation, customer profile pre-fill & `/my-requests`, guards, HTTP interceptors, app shell & mobile drawer toggle, 3-step booking & tracking handoff, `canCancel` revisit tracking gating, `switchMap` slot-date cancellation & out-of-order response guards across all booking/reschedule forms, preserved sibling/labor edits on `job-card-detail`, technician workbench accept & `409` conflict recovery, repair workflow + `Idempotency-Key` retry + PDF Blob download, inventory `LOW STOCK` + restock `409` reload, and admin phone intake.
