# AI Knowledge Assistant

![CI](https://github.com/2307shukla/ai-knowledge-assistant/actions/workflows/ci.yml/badge.svg)

AI chat that answers questions from your own documents, with page-level citations.

- **Live demo:** https://ai-knowledge-assistant-378a.onrender.com
- **Demo login:** `demo` / `demo123` (shared account: do not upload private files)
- Free hosting: the first visit after an idle period can take up to a minute.

![Chat answer with sources](docs/screenshots/chat-with-sources.jpg)

## Key features

- **Document Q&A (RAG):** answers cite file and page, and say "not found" instead of guessing.
- **Hybrid search:** vector + keyword search, re-ranked, with a confidence level.
- **Study tools:** summaries, flashcards, quizzes, key points and notes.
- **Research tools:** compare two documents or build a cited report.
- **Collections and web import:** group documents, filter questions, import pages by URL.
- **Chat:** streamed answers, saved history, voice input, export to Markdown, CSV or PDF.
- **Accounts:** password or Google sign-in, admin role, bring-your-own API key.
- **Security:** per-user data isolation, rate limiting, encrypted keys, sanitised AI output.

## Tech stack

- **Backend:** Java 21, Spring Boot 4, Spring AI, Spring Security
- **AI:** Google Gemini (`gemini-3.5-flash-lite`, embeddings `gemini-embedding-001`)
- **Data:** PostgreSQL + pgvector on Neon
- **DevOps:** Docker, GitHub Actions (tests, lint, secret and vulnerability scans), Render

## Run locally

- `./mvnw spring-boot:run`, then open http://localhost:8080 (or `docker compose up --build`)
- Set `AI_API_KEY` to a free Gemini key; other settings are optional (see `.env.example`).

## More

- Full features, API, settings and security notes: [docs/DETAILS.md](docs/DETAILS.md)
- Architecture: [docs/architecture.md](docs/architecture.md)

## Licence

All rights reserved; source is for viewing only. See [LICENSE](LICENSE).
