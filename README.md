# VyapaarFlow

**VyapaarFlow** is a centralized, multi-tenant Business Management SaaS platform built for small and medium-sized businesses (SMEs) using **HTML5, CSS3, Vanilla JavaScript, Java, Spring Boot, MySQL**, and controlled **Generative AI / Agentic AI**.

## Technology Stack

- **Frontend:** HTML5, CSS3, Vanilla JavaScript (Modern Minimalism + Bento Grid + Selective Glassfrost UI)
- **Backend:** Java 25, Spring Boot 3.5.7 (Web, Data JPA, Security, Validation)
- **Database:** MySQL 8.0 (InnoDB) + Flyway Migrations
- **AI (Later Phases):** Deterministic Java analytics + local LLM via Ollama / Spring AI

## Project Structure

```text
VyapaarFlow/
├── vyapaarflow-backend/     # Spring Boot REST API & business logic
└── vyapaarflow-frontend/    # Vanilla HTML/CSS/JS business SaaS UI
```

## Local Development Setup

1. Ensure **MySQL Server 8.0** is running locally.
2. Create local configuration file (gitignored — **never** commit to Git):
   - Copy `vyapaarflow-backend/src/main/resources/application-local.properties.example` to `vyapaarflow-backend/application-local.properties`
   - Set your local MySQL username/password (`spring.datasource.username`, `spring.datasource.password`)
   - Set a strong random local JWT signing key (`app.security.jwt.secret`)
3. Run the backend (from `vyapaarflow-backend/`):
   ```powershell
   & "C:\Users\vijay\.m2\wrapper\dists\apache-maven-3.10.2\029671b4cede4cdd1ecdf50317a87c5a891b68e78ab1d012b4086b815835387d\bin\mvn.cmd" spring-boot:run
   ```
4. Open `http://localhost:8080/` in your browser (the frontend is served directly by Spring Boot).

## Production Environment Variables

In production, do not use `application-local.properties` or commit secrets. Configure these environment variables explicitly:

- `JWT_SECRET` (**required**): strong, randomly generated secret key (application fails to start if missing, blank, or set to a placeholder)
- `JWT_EXPIRATION_MS` (optional, default `86400000`)
- `DB_URL`, `DB_USERNAME`, `DB_PASSWORD` (MySQL datasource connection)
