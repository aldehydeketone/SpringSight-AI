# 🚀 SpringSight AI

<p align="center">
  <img src="https://img.shields.io/badge/Spring%20Boot-3.5+-6DB33F?style=for-the-badge&logo=springboot&logoColor=white" alt="Spring Boot" />
  <img src="https://img.shields.io/badge/Java-17-ED8B00?style=for-the-badge&logo=openjdk&logoColor=white" alt="Java 17" />
  <img src="https://img.shields.io/badge/Google%20Gemini-2.5%20Flash-8E75C2?style=for-the-badge&logo=google&logoColor=white" alt="Gemini AI" />
  <img src="https://img.shields.io/badge/Redis-7-DC382D?style=for-the-badge&logo=redis&logoColor=white" alt="Redis" />
  <img src="https://img.shields.io/badge/MySQL-8.0-4479A1?style=for-the-badge&logo=mysql&logoColor=white" alt="MySQL" />
  <img src="https://img.shields.io/badge/License-MIT-blue.svg?style=for-the-badge" alt="License" />
</p>

<h3 align="center">
  ⚡ Production-Grade Spring Boot Log Diagnostic &amp; AI Root-Cause Analysis Platform
</h3>

<p align="center">
  <b>SpringSight AI</b> is an intelligent diagnostic engine built specifically for Spring Boot and Java backend engineers. It eliminates the frustration of manually scanning thousands of raw production log lines by combining deterministic framework classification with cutting-edge Gemini LLM insights.
</p>

---

## 🏛️ SpringSight AI 2.0 — UML Architecture

The class diagram follows the main log-analysis path from upload and parsing through deterministic analysis, Gemini diagnosis, and report persistence. It shows the key Spring controllers, services, repositories, and JPA entities with source-backed relationships.

<p align="center">
  <a href="docs/uml/springsight-ai-2-0-uml.html">
    <img src="docs/uml/springsight-ai-2-0-uml.svg" alt="SpringSight AI 2.0 UML class diagram generated with Archify" width="100%" />
  </a>
</p>
<p align="center">
  <sub>Generated with <a href="https://github.com/tt-a1i/archify">Archify</a>. <a href="docs/uml/springsight-ai-2-0-uml.html">Open the interactive UML diagram</a> or inspect its <a href="docs/springsight-2.0-uml.json">source specification</a>.</sub>
</p>

---

## 🎯 The Problem

Debugging distributed Spring Boot microservices and monolithic applications in production is tedious and expensive:

* 🔍 **Complex Stacktraces:** Startup failures like `BeanCreationException` or circular dependencies span hundreds of irrelevant lines.
* 🛑 **Database & ORM Roadblocks:** Subtle Hibernate dialect mismatches, transaction rollbacks, and N+1 query exceptions are hard to isolate.
* 🔐 **Security Friction:** JWT signature failures, filter chain misconfigurations, and silent CORS / 403 blocks.
* 💸 **LLM Token Inefficiency:** Dumping entire production log files directly into an LLM wastes API tokens and exposes sensitive environment credentials.

---

## 💡 The SpringSight AI Solution

SpringSight AI uses a **two-tier diagnostic pipeline**:

1. **Deterministic Rule-Based Ingestion:**
   - Validates multi-part log streams (up to 10MB).
   - Validates log-file type and size, then stores the upload under the configured directory.
   - Extracts exact metrics (`INFO`, `WARN`, `ERROR` frequency counters).
   - Instantly categorizes known Spring exceptions via pattern matching.

2. **AI-Powered Root Cause Diagnostics (Gemini 2.5 Flash):**
   - Receives only isolated stacktrace context, framework metadata, and relevant error sections.
   - Generates an evidence-based root-cause summary, plain-English impact, and actionable remediation suggestions.
   - Outputs downloadable, developer-ready PDF reports.

---

## ✨ Key Features

| Capability | Description |
| :--- | :--- |
| 🔐 **Stateless Security** | Robust User registration & login with Stateless JWT and BCrypt encrypted credentials. |
| ⚡ **Multi-Tier Redis Caching** | **Dashboard Summary Cache:** 10m TTL (auto-evicted on upload/delete).<br>**AI Analysis Cache:** 24h TTL indexed by `logFileId` to eliminate redundant Gemini API calls. |
| 🛡️ **API Rate Limiting** | Fixed one-hour request window (20 requests/hour per user) on `/api/ai/**`; Redis counters use an in-memory fallback when Redis is unavailable. |
| 📑 **Dynamic PDF Export** | Integrated OpenPDF generator allowing developers to download clean, offline bug diagnostic reports. |
| 📊 **Interactive Analytics** | Real-time dashboards visualizing severity distributions, historical trends, and error categorization. |
| ✉️ **Notification Dispatch** | Email delivery through the Resend HTTP API, configured with environment variables. |

---

## 🛠️ Tech Stack & Dependencies

### **Core Backend**
* **Language & Framework:** Java 17 | Spring Boot 3.5.x
* **Security & Auth:** Spring Security (Stateless JWT via `jjwt` 0.12.6)
* **Data Access:** Spring Data JPA | Hibernate ORM
* **Reactive Client:** Spring WebFlux (`WebClient`) for non-blocking Gemini API calls
* **Document Engine:** OpenPDF 2.0.3
* **API Documentation:** SpringDoc OpenAPI 3 / Swagger UI (`/swagger-ui.html`)

### **Data & Performance**
* **Primary Database:** MySQL 8.0 (Persistent source of truth)
* **In-Memory Cache & Limiter:** Redis 7 (Spring Data Redis & Cache abstraction)
* **Testing:** H2 In-Memory Database & Spring Security Test Suite

---

## 📂 Project Structure

```text
SpringSight-AI
├── .agents/
│   └── skills/                   # Project-local Archify skills
├── docs/
│   ├── diagnostics/              # Captured command output and error notes
│   │   ├── error.txt
│   │   └── output.txt
│   ├── project-notes/
│   │   ├── codebase_memory.md
│   │   ├── springsight_interview_questions.md
│   │   ├── springsight_project_summary.md
│   │   ├── summary.md
│   │   └── Codebase Intelligence & Memory Generation Protocol.docx
│   ├── uml/
│   │   ├── springsight-ai-2-0-uml.svg
│   │   ├── springsight-ai-2-0-uml.html
│   │   └── springsight-ai-2-0-uml.delivery.json
│   ├── springsight-2.0-uml.json  # UML source specification
│   ├── architecture.svg          # Earlier system overview
│   ├── architecture.html
│   └── SpringSight_AI_*.docx     # PRD, architecture & technical docs
├── database/
│   └── migrations/
│       ├── migration_phase3.sql
│       └── migration_phase6.sql
├── frontend/
│   ├── e2e/                      # Playwright end-to-end specs
│   ├── public/
│   └── src/
│       ├── components/
│       ├── layouts/
│       ├── lib/
│       ├── pages/
│       ├── services/
│       └── types/
├── samples/                      # Sample Spring Boot log input
├── src/
│   ├── main/
│   │   ├── java/com/mihir/springsightai/
│   │   │   ├── ai/               # Gemini analysis, context & chat
│   │   │   ├── auth/             # Registration, login & user persistence
│   │   │   ├── common/
│   │   │   ├── config/
│   │   │   ├── controller/
│   │   │   ├── exception/
│   │   │   ├── log/              # Upload, parsing, analysis & persistence
│   │   │   ├── report/           # Report APIs, storage & PDF generation
│   │   │   └── security/         # JWT, filters & rate limiting
│   │   └── resources/
│   │       ├── application.properties
│   │       └── application-prod.properties
│   └── test/java/com/mihir/springsightai/
├── Dockerfile
├── docker-compose.yml
├── pom.xml                       # Spring Boot backend
├── package.json                  # Shared Node.js dependencies
├── package-lock.json
├── skills-lock.json
├── frontend/package.json         # React + Vite app
├── mvnw / mvnw.cmd
└── README.md
```

Generated folders such as `target/`, `node_modules/`, `uploads/` and local logs are omitted from this tree.

---

## 🚀 Quick Start Guide

### 1️⃣ Prerequisites
* **Java 17+** installed & configured on your PATH (`java -version`)
* **Maven 3.9+** (or use the included `./mvnw`)
* **MySQL 8.0+** running locally or in Docker
* **Redis 7+** running locally on port 6379
* **Google Gemini API Key** ([Get one from Google AI Studio](https://aistudio.google.com/))

### 2️⃣ Clone the Repository
```bash
git clone https://github.com/aldehydeketone/SpringSight-AI.git
cd SpringSight-AI
```

### 3️⃣ Configure Environment Variables
You can create an `.env` file or export the following variables in your terminal:

```bash
# Database Configuration
export SPRING_DATASOURCE_URL="jdbc:mysql://localhost:3306/springsight_ai?createDatabaseIfNotExist=true&useSSL=false&serverTimezone=UTC&allowPublicKeyRetrieval=true"
export SPRING_DATASOURCE_USERNAME="root"
export SPRING_DATASOURCE_PASSWORD="your_mysql_password"

# Redis Configuration
export SPRING_DATA_REDIS_HOST="localhost"
export SPRING_DATA_REDIS_PORT=6379

# JWT Security
export JWT_SECRET="your_very_secure_and_long_jwt_secret_key_at_least_256_bits"

# Google Gemini AI Key
export GEMINI_API_KEY="AIzaSyYourGeminiApiKeyHere"
```

### 4️⃣ Build and Run
```bash
# Build the application
./mvnw clean package -DskipTests

# Run the Spring Boot application
./mvnw spring-boot:run
```

Once started, the backend will be available at **`http://localhost:8080`**.
Interactive Swagger documentation is accessible at **`http://localhost:8080/swagger-ui.html`**.

---

## 🧠 Supported Exception Classifications

SpringSight AI deterministically detects and tags the following common framework exceptions prior to AI enhancement:

* 🔴 `BeanCreationException` & `NoSuchBeanDefinitionException`
* 🟠 `HibernateException` & `SQLSyntaxErrorException`
* 🟡 `JWTException` & `ExpiredJwtException`
* 🟣 `AccessDeniedException` & Security Filter Chain blocks
* 🔵 `PortInUseException` & WebServer initialization errors
* ⚪ `NullPointerException` & `OutOfMemoryError`

---

## 📈 Development Roadmap

- [x] **Phase 1:** Stateless JWT Authentication & User Management
- [x] **Phase 2:** Log Upload & Multi-part File Validation
- [x] **Phase 3:** High-Performance Regex Parsing Engine
- [x] **Phase 4:** Deterministic Spring Error Classifier
- [x] **Phase 5:** Redis 7 Caching Layer & Sliding-Window Rate Limiting
- [x] **Phase 6:** Gemini 2.5 Flash Root-Cause Diagnostics & OpenPDF Exporter
- [x] **Phase 7:** React + Vite Dashboard Integration
- [x] **Phase 8:** Exception-chain reconstruction and verified evidence
- [x] **Phase 9:** Gemini-backed support chatbot

---

## 👨‍💻 Author

**Mihir Singh**<br>
Java Backend Developer | Spring Boot & Distributed Systems Enthusiast<br>
* GitHub: [@aldehydeketone](https://github.com/aldehydeketone)

---

## 📄 License

This project is licensed under the MIT License - see the [LICENSE](LICENSE) file for details.

<p align="center">
  <sub>"Debug smarter, not harder." 🚀</sub>
</p>
