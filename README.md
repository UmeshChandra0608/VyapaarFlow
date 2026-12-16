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

## Phase 1 Quick Start (Local Development)

1. Ensure **MySQL Server 8.0** is running locally.
2. Create local database credentials file (never committed to Git):
   - Copy `vyapaarflow-backend/src/main/resources/application-local.properties.example` to `vyapaarflow-backend/application-local.properties`
   - Enter your local MySQL username and password.
3. Run the backend (from `vyapaarflow-backend/`):
   ```powershell
   & "C:\Users\vijay\.m2\wrapper\dists\apache-maven-3.10.2\029671b4cede4cdd1ecdf50317a87c5a891b68e78ab1d012b4086b815835387d\bin\mvn.cmd" spring-boot:run
   ```
4. Open `http://localhost:8080/` in your browser (the frontend is served directly by Spring Boot).
