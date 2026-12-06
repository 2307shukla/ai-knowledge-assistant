# AI Knowledge Assistant

![CI](https://github.com/2307shukla/ai-knowledge-assistant/actions/workflows/ci.yml/badge.svg)

- AI chat that answers from your own PDFs and web pages, with page citations.
- **Live demo:** https://ai-knowledge-assistant-378a.onrender.com (sign in: `demo` / `demo123`)
- Free hosting sleeps after ~15 minutes; the first visit can take a minute.

## Features

- **Document Q&A (RAG):** answers cite file and page; says "not found" instead of guessing.
- **Hybrid search:** meaning (vector) + exact words (keyword), re-ranked, with a confidence level.
- **Study tools:** summary, flashcards, quiz, key points, study notes.
- **Research tools:** compare two documents; cited report on a topic.
- **Collections and filters:** group documents; limit questions to chosen documents, a collection or a type.
- **Web page import:** add a public page by URL.
- **Chat:** streamed answers, saved history, memory, voice input, export (Markdown, CSV, PDF).
- **Accounts:** password or Google sign-in, admin role, guest trial, bring your own API key.

## Tech stack

- Java 21, Spring Boot 4, Spring AI, Spring Security
- Google Gemini (OpenAI-compatible API)
- PostgreSQL + pgvector (or built-in HSQLDB and a file vector store)
- Docker, GitHub Actions, Render

## Run locally

- `./mvnw spring-boot:run` (Windows: `mvnw.cmd spring-boot:run`), then open http://localhost:8080
- Or `docker compose up --build`
- Add a free Gemini key: in the app (sidebar → Your API key) or `AI_API_KEY`.
- All settings are optional; see `.env.example`.

## Main settings

- `AI_API_KEY`: shared Gemini key
- `DATABASE_URL`: PostgreSQL + pgvector (keeps data across restarts)
- `APP_ENCRYPTION_KEY`: encrypts saved user keys
- `APP_ADMIN_PASSWORD`: creates the admin account
- `DEMO_ACCOUNT_ENABLED`: controls whether a shared demo account is seeded (default `true`)
- `GOOGLE_CLIENT_ID`, `GOOGLE_CLIENT_SECRET`: Google sign-in

## Main API

- `POST /api/rag/upload`: upload a PDF
- `POST /api/rag/import-url`: import a web page
- `POST /api/rag/ask`: answer with citations and confidence (JSON body: `question`, optional `documents`, `collection`, `type`)
- `GET /api/rag/ask`: deprecated compatibility endpoint; avoid sending private questions in URL query strings
- `GET /api/rag/search`: search passages (no AI call)
- `POST /api/rag/documents/{id}/flashcards`, `/quiz`, `/keypoints`, `/notes`: study tools
- `POST /api/rag/compare`, `/api/rag/report`: research tools
- `PUT /api/rag/documents/{id}/collection`, `GET /api/rag/collections`: collections
- `POST /api/conversations/{id}/messages/stream`: chat (streamed)

## Security notes

- Each user sees only their own documents and chats.
- Rate limit: 20 AI requests per minute per user or IP per application instance. The current Bucket4j store is in memory; multi-instance deployments need a shared rate-limit store such as Redis.
- AI output is sanitised before display (DOMPurify).
- Web import rejects known private and internal addresses and validates redirect targets. DNS rebinding remains a residual risk; production deployments should enforce outbound network restrictions.
- User API keys are encrypted (AES-GCM); no secrets in the repository.
- CI: Maven tests, PMD lint, Gitleaks secret scan, Trivy vulnerability scan, SBOM generation and licence gate. CodeQL is not currently part of this workflow.
- Old embeddings with no owner (PostgreSQL): check with `SELECT COUNT(*) FROM vector_store WHERE metadata->>'owner' IS NULL;`, then remove with the same query as `DELETE`.

## Architecture and engineering notes

- [Architecture, RAG flow and trust boundaries](docs/architecture.md)
- [Security policy](SECURITY.md) and [privacy notes](PRIVACY.md)

The `/api/rag/ask` POST endpoint is the recommended interface. The legacy GET endpoint remains temporarily for older integrations and sends `Cache-Control: no-store`; remove it after all clients have migrated.

## Screenshots

- Answer with sources and a confidence level:

  ![Chat answer with source chips and confidence](docs/screenshots/chat-with-sources.jpg)

- Quiz made from a document:

  ![Quiz](docs/screenshots/quiz.jpg)

- Search without an AI call:

  ![Search results with confidence](docs/screenshots/search.jpg)

## Limitations

- Without `DATABASE_URL`, data is lost on restart.
- The demo account (`demo` / `demo123`) is shared: other visitors using it can access data saved in that account. Never upload private information. Set `DEMO_ACCOUNT_ENABLED=false` to stop creating the shared account on new deployments; remove any already-existing demo account separately.
- Scanned (image-only) PDFs are not supported.
- Re-ranking is a simple scoring rule, not a separate AI model.

## Licence

- All rights reserved; source is for viewing only. See [LICENSE](LICENSE).
