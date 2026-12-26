# ShyamPrint — Complete QR-Based Printing Management System

ShyamPrint enforces a strict owner-approval workflow across every layer:

```
CUSTOMER SUBMITS ORDER -> PENDING APPROVAL -> OWNER REVIEWS IN ANDROID APP
    -> OWNER APPROVES -> OWNER PRINTS (Android Print Framework) -> COMPLETED
```

Printing is **strictly blocked** for pending, rejected, or unapproved orders both in the Android app (`PrintServiceHelper` + `ShyamPrintRepository`) and on the backend API (`GET /api/orders/:orderId/print-payload` returns `403 Forbidden`).

---

## Project Structure

- `/app` — Native Android Owner App (Kotlin, Jetpack Compose, Material 3 Lavender & White, Room SQLite, DataStore, Retrofit/OkHttp, ZXing QR, native `PrintManager`)
- `/backend` — Node.js + Express.js + PostgreSQL REST API (`src/server.js`, `schema.sql`, `Dockerfile`, `.env.example`)
- `/web` — Responsive Customer Website (`index.html`, `styles.css`, `app.js`) designed for Android, iPhone, and Desktop QR scans

---

## 1. Android Owner App (Android Studio)

1. Open the repository root in Android Studio.
2. Sync Gradle and run the `:app` configuration on an Android device/emulator (API 24+).
3. Build a debug APK locally:
   ```bash
   ./gradlew :app:assembleDebug
   ```
   Output APK: `app/build/outputs/apk/debug/app-debug.apk`.
4. First launch:
   - **Local Shop Vault Mode (no server needed):** Create your Owner Account directly in the app (stored with multi-round salted SHA-256 hashing in DataStore). Use **Open Customer Order Portal** (or deep link `shyamprint://order?shop=SP-SHOP-001`) to submit real PDF/JPG/PNG orders and test the full Approve -> Preview -> Download -> Print -> Complete workflow right away.
   - **Connected Backend Mode:** Enter your deployed Node.js backend URL on Sign In or in **Settings -> Backend API & Website** to sync customer website orders in real time with automatic polling and local notifications.

### Printer Support
Uses the native **Android Print Framework (`PrintManager`)** with a custom `PrintDocumentAdapter` that renders selected pages (`All`, `Odd`, `Even`, or custom page range), copies, quantity, paper size (`A4`, `A3`, `Letter`, `Legal`), orientation (`Portrait`, `Landscape`), duplex preference, and B&W grayscale conversion. Compatible with Epson, Canon, HP, Brother, and Mopria print services. Android always presents the system print preview before printing; silent bypass is not claimed or performed.

---

## 2. Backend API Deployment (Node.js + Express + PostgreSQL)

1. Create a PostgreSQL 14+ database and apply the schema:
   ```bash
   psql "$DATABASE_URL" -f backend/schema.sql
   ```
2. Configure environment variables (copy `backend/.env.example` to `backend/.env`):
   - `DATABASE_URL` — PostgreSQL connection string
   - `JWT_SECRET` — Strong 64-character random hex secret
   - `ALLOWED_ORIGINS` — Comma-separated Customer Website origins
   - `CUSTOMER_WEB_BASE_URL` — Deployed URL encoded inside Shop QR codes
3. Install dependencies and start:
   ```bash
   cd backend
   npm ci --omit=dev
   npm start
   ```
4. Docker deployment:
   ```bash
   cd backend
   docker build -t shyamprint-api .
   docker run -p 4000:4000 --env-file .env -v shyamprint_uploads:/app/secure_uploads shyamprint-api
   ```
5. Put the API behind HTTPS (Nginx, Caddy, Cloud Run, Render, or Railway) in production.

### Key API Endpoints
- `GET  /api/health` — Service health check
- `POST /api/auth/register-owner` — Create authenticated owner account + default shop
- `POST /api/auth/login` — Authenticate owner and return signed JWT (`role: OWNER`)
- `GET  /api/public/shops/:shopId` — Public shop name and pricing for QR landing page
- `POST /api/orders` — Customer multipart upload (`PDF`/`JPG`/`PNG`, magic-byte validated, always forced to `PENDING_APPROVAL`)
- `GET  /api/public/orders/:orderId/status` — Read-only customer status tracker (no document bytes or phone numbers)
- `GET  /api/orders` — Owner-authenticated list/filter/search
- `POST /api/orders/:orderId/approve` — Owner-only transition `PENDING_APPROVAL -> APPROVED`
- `POST /api/orders/:orderId/reject` — Owner-only transition `PENDING_APPROVAL -> REJECTED`
- `POST /api/orders/:orderId/status` — Owner-only transition `APPROVED -> PRINTING -> COMPLETED`
- `GET  /api/orders/:orderId/print-payload` — Strict server gate returning `403` unless `APPROVED` or `PRINTING`
- `GET  /api/orders/:orderId/document` — Owner-only document download with path traversal defense

---

## 3. Customer Website Deployment

1. Host `/web` statically on any HTTPS host (Vercel, Netlify, Cloudflare Pages, Nginx, or Express static middleware).
2. If hosted on a different origin from the backend API, set `window.SHYAMPRINT_CONFIG.API_BASE_URL` in `web/index.html` to your HTTPS backend API URL.
3. In the Android Owner App -> **Settings -> Customer Website URL**, save the deployed website URL. Every QR code generated in the **Shop QR** tab will automatically encode:
   ```
   https://your-domain/?shop=<SHOP_ID>
   ```
4. Download the printable PNG poster from the **Shop QR** tab and display it at your shop counter.

---

## Security Highlights
- Strict owner approval enforced in Android UI, Repository, Print Framework adapter, Backend API, and PostgreSQL CHECK constraints.
- Magic-byte file validation (`%PDF-`, JPEG `FF D8 FF`, PNG `89 50 4E 47`) + 25 MB limit + SHA-256 checksums.
- Zero broad Android storage permissions (uses Storage Access Framework `OpenDocument` / `CreateDocument`).
- Salted multi-round SHA-256 local password hashing + bcrypt/JWT on the Node.js backend.
- Zero hardcoded API keys or secret credentials.
