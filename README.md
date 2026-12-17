# VyapaarFlow

**VyapaarFlow** is a centralized, multi-tenant Business Management SaaS platform built for small and medium-sized businesses (SMEs) using **HTML5, CSS3, Vanilla JavaScript, Java, Spring Boot, MySQL**, deterministic financial analytics, and controlled **Generative AI / Agentic AI** workflows.

> **Deployment Note:** This repository hosts the **source code** for VyapaarFlow. GitHub stores and versions the codebase and does **not** automatically host the running Spring Boot API or MySQL database—to preview or evaluate the platform, build and run it locally (or deploy it to your own Java/MySQL server) using your own configuration.

## Technology Stack & Prerequisites

- **Frontend:** HTML5, CSS3, Vanilla JavaScript (`vyapaarflow-frontend/`)
- **Backend:** **Java 21** (compiled with `<java.version>21</java.version>`), **Spring Boot 3.5.7** (Web, Data JPA, Security, Validation)
- **Build Tool:** **Apache Maven 3.9+**
- **Database:** **MySQL 8.0** (InnoDB) + **Flyway** (`V1`–`V5` schema migrations)
- **AI & Automation (Optional LLM):** Deterministic Java analytics (`BigDecimal`) + optional local **Ollama** (`llama3.2:latest`) with automatic offline deterministic fallback

## Project Structure

```text
VyapaarFlow/
├── vyapaarflow-backend/     # Spring Boot REST API, Flyway migrations, business logic & tests
├── vyapaarflow-frontend/    # Vanilla HTML/CSS/JS SaaS UI (served directly by Spring Boot)
├── README.md
└── .gitignore
```

## Database Setup (`vyapaarflow_db` & `vyapaarflow_test_db`)

1. Ensure **MySQL Server 8.0** is running locally.
2. Create the main development/application database `vyapaarflow_db` by running `vyapaarflow-backend/sql/00_create_database.sql` (or letting `createDatabaseIfNotExist=true` create it on startup):
   ```sql
   CREATE DATABASE IF NOT EXISTS vyapaarflow_db
     CHARACTER SET utf8mb4
     COLLATE utf8mb4_unicode_ci;
   ```
3. **Separate Automated Test Database (`vyapaarflow_test_db`):**
   - Integration tests run under the `test` Spring profile (`vyapaarflow-backend/src/test/resources/application-test.properties`), which connects to `vyapaarflow_test_db` (with `createDatabaseIfNotExist=true`, Flyway `V1`–`V5`, and automatic transaction rollback) so automated tests never modify `vyapaarflow_db` business records.

## Local Development Setup

1. Copy the example local configuration file (which is gitignored via `.gitignore`—never commit real secrets):
   - Source template: `vyapaarflow-backend/src/main/resources/application-local.properties.example`
   - Target file: `vyapaarflow-backend/application-local.properties`
2. Edit `vyapaarflow-backend/application-local.properties` with your own local settings:
   - `spring.datasource.username` and `spring.datasource.password` for your local MySQL 8.0 instance
   - `app.security.jwt.secret` set to a strong random signing secret (minimum 32 characters; startup fails fast if `JWT_SECRET` / `app.security.jwt.secret` is missing or blank)
3. Run the application from `vyapaarflow-backend/`:
   ```bash
   cd vyapaarflow-backend
   mvn spring-boot:run
   ```
4. Build an executable JAR (optional):
   ```bash
   cd vyapaarflow-backend
   mvn package
   ```
5. Open `http://localhost:8080/` in your browser (Spring Boot serves `vyapaarflow-frontend/` directly and connects to `/api/health`).

## Running Automated Tests (`mvn test`)

From `vyapaarflow-backend/`, run the full unit + integration suite against `vyapaarflow_test_db` (make sure MySQL 8.0 is running and local credentials are available via `application-local.properties` or `DB_USERNAME` / `DB_PASSWORD`):

```bash
cd vyapaarflow-backend
mvn test
```

You can also override the test database JDBC URL with `TEST_DB_URL` if your MySQL host/port differs from `localhost:3306`.

## Seven Controlled AI Agents & Owner-Approval Workflow

VyapaarFlow includes seven tenant-isolated automation agents orchestrated by `AgentService` / `AgentType`:

1. **Customer Due Reminder Agent (`OVERDUE_RECEIVABLE_DETECTOR`)** — Detects overdue customer balances using deterministic ledger/invoice records, drafts personalized payment reminders bundled with the shop owner's saved payment QR (when configured), and places tasks in `PENDING_APPROVAL` before any external delivery or manual share.
2. **Inventory Monitoring Agent (`LOW_STOCK_MONITOR`)** — Detects products at or below minimum stock thresholds and suggests reorder actions.
3. **Sales Analysis Agent (`SALES_ANALYSIS`)** — Summarizes daily/monthly sales trends and top/slow-moving products.
4. **Customer Insights Agent (`CUSTOMER_INSIGHTS`)** — Identifies repeat buyers, purchase patterns, and overdue/opt-out trends.
5. **Expense Monitoring Agent (`EXPENSE_MONITOR`)** — Highlights month-over-month expense changes across operating categories.
6. **Supplier Payment Agent (`SUPPLIER_PAYMENT`)** — Tracks open supplier payables and unpaid purchase invoices.
7. **Business Report Agent (`DAILY_BUSINESS_SUMMARY`)** — Generates daily, weekly, and monthly sales, profit, and collection summaries.

All agents support pause/resume controls, duplicate-run prevention, tenant isolation, and `AuditLog` tracking. Sensitive external actions (`OVERDUE_RECEIVABLE_DETECTOR`) require explicit **owner approval** (`APPROVED` / `DISMISSED`); messages are never sent automatically or falsely marked `SENT`.

## Optional Environment Variables (Placeholders Only)

Never commit credentials or secrets. Configure these environment variables (or gitignored `application-local.properties`) only when needed:

### Core Backend & Production Security
- `SERVER_PORT` (default `8080`)
- `DB_URL` (default `jdbc:mysql://localhost:3306/vyapaarflow_db?createDatabaseIfNotExist=true&useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Kolkata`)
- `DB_USERNAME`, `DB_PASSWORD`
- `TEST_DB_URL` (used by `@ActiveProfiles("test")`, default `jdbc:mysql://localhost:3306/vyapaarflow_test_db?...`)
- `JWT_SECRET` (**required** in production; no hardcoded fallback exists)
- `JWT_EXPIRATION_MS` (default `86400000`)
- `CORS_ALLOWED_ORIGINS` (default `http://localhost:*,http://127.0.0.1:*,null`)

### Optional Local LLM via Ollama (`OllamaAiProvider`)
- `AI_ENABLED` (default `true`; set to `false` in `application-test.properties`)
- `OLLAMA_BASE_URL` (default `http://localhost:11434`)
- `OLLAMA_MODEL` (default `llama3.2:latest`)
- `OLLAMA_TIMEOUT_MS` (default `45000`)

If Ollama is stopped or unreachable, deterministic `BigDecimal` calculations, analytics graphs, and offline AI explanations continue operating reliably without fabricated figures.

### Optional SMTP Email Delivery (`SmtpEmailClient` & Password Reset)
- `PASSWORD_RESET_TTL_MINUTES` (default `15`)
- `MAIL_ENABLED` (default `false`)
- `SMTP_HOST`, `SMTP_PORT` (default `587`), `SMTP_USERNAME`, `SMTP_PASSWORD`, `MAIL_FROM`
- `MAIL_TLS_MODE` (default `STARTTLS`; supported values: `STARTTLS`, `SSL`, `NONE` — fails closed when `STARTTLS` is required but unadvertised, and enforces TLS hostname verification)
- `MAIL_TIMEOUT_MS` (default `10000`)

When `MAIL_ENABLED=false` or SMTP values are unset, Forgot Password and Email Reminders honestly report `NOT_CONFIGURED` and never falsely claim an email was sent.

### Optional WhatsApp Cloud API (`MetaWhatsAppCloudProvider`)
- `WHATSAPP_ENABLED` (default `false`)
- `WHATSAPP_API_VERSION` (default `v21.0`)
- `WHATSAPP_BASE_URL` (default `https://graph.facebook.com`)
- `WHATSAPP_PHONE_NUMBER_ID`, `WHATSAPP_ACCESS_TOKEN`
- `WHATSAPP_DEFAULT_COUNTRY_CODE` (default `91`)
- `WHATSAPP_TIMEOUT_MS` (default `10000`)

### Optional SMS Gateway (`ConfigurableSmsProvider`)
- `SMS_ENABLED` (default `false`)
- `SMS_PROVIDER_NAME` (default `UNCONFIGURED`; supported values: `TWILIO` or `WEBHOOK`)
- `SMS_ACCOUNT_SID`, `SMS_AUTH_TOKEN`, `SMS_FROM_NUMBER`, `SMS_TWILIO_BASE_URL` (default `https://api.twilio.com`)
- `SMS_WEBHOOK_URL`, `SMS_API_KEY`
- `SMS_DEFAULT_COUNTRY_CODE` (default `91`), `SMS_TIMEOUT_MS` (default `10000`)
- `APP_PUBLIC_BASE_URL` (optional; enables time-limited HMAC-SHA256 signed QR links `/api/public/qr/{businessId}` inside SMS messages)

When external messaging providers are not configured, **Manual Share & QR Download** (`MANUAL_SHARE`) remains available to copy reminder text, download the shop owner's QR image, and mark reminders as manually shared.
