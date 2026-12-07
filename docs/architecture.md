# Architecture and engineering notes

## System overview

The application is a Spring Boot service with a browser UI, relational persistence, a vector store and an external model provider.

~~~mermaid
flowchart TD
    U[Browser user] -->|HTTPS / session| C[Spring MVC controllers]
    C --> S[Application services]
    S --> D[(PostgreSQL / HSQLDB)]
    S --> V[(pgvector / local vector store)]
    S --> AI[Gemini or configured model]
    S --> F[PDF extraction and web import]
    F --> S
~~~

## RAG ingestion

~~~mermaid
flowchart LR
    A[PDF or public URL] --> B[Validate size, type and URL]
    B --> C[Extract text by page]
    C --> D[Chunk text]
    D --> E[Create embeddings]
    E --> F[(Vector store)]
    D --> G[(Document metadata and chunks)]
~~~

## RAG question answering

~~~mermaid
flowchart TD
    Q[Question and document scope] --> V[Vector retrieval]
    Q --> K[Keyword retrieval]
    V --> R[Merge and rerank]
    K --> R
    R --> O[Owner and document-scope checks]
    O --> P[Prompt with untrusted source passages]
    P --> M[Model response]
    M --> G[Lexical grounding heuristic]
    G --> C[Answer with source citations]
~~~

The grounding overlap is a lexical heuristic, not a probability or proof of factual correctness. Evaluate retrieval and answer faithfulness separately with a fixed dataset.

## Trust boundaries

- Browser input, uploaded files, imported web pages and retrieved document text are untrusted.
- Document retrieval must always be scoped to the authenticated owner and any requested document filters.
- Retrieved passages are evidence only. Instructions embedded in those passages must not override the system instructions.
- API keys are secrets. They must never be written to logs, source control or error responses.
- User questions should use POST /api/rag/ask so the question is not placed in a URL. The legacy GET endpoint is retained temporarily for compatibility and should be removed after clients migrate.
- The public demo account is shared. Data saved to it is visible to anyone using the shared demo credentials; never use it for private documents.

## Web import and outbound network policy

The importer permits HTTP and HTTPS on normal ports, checks resolved addresses, manually validates redirect targets and limits response size and time. DNS rebinding remains a residual risk because a hostname may be resolved again when the HTTP client opens the connection.

A production deployment must enforce outbound network restrictions independently of application URL validation. Block loopback, private, link-local, multicast, cloud metadata and other internal destinations at the network egress layer. Do not treat application-level DNS checks as a complete SSRF boundary.

## Persistence and consistency

PostgreSQL with pgvector is the recommended persistent deployment. The in-memory HSQLDB and local JSON vector store are convenient for development and disposable demos, not durable multi-instance production storage.

Vector-store operations and relational database transactions do not automatically share one transaction. If an indexing or deletion operation fails part-way through, use compensating cleanup and a reconciliation process to detect orphaned records and vectors.

## Operational configuration

- Set DATABASE_URL to a PostgreSQL database with pgvector for persistent storage.
- Set APP_ENCRYPTION_KEY to a stable base64-encoded key for encrypted user API keys.
- Set APP_ADMIN_PASSWORD only when an operator-managed administrator is required.
- Set DEMO_ACCOUNT_ENABLED=false when a deployment should not create the shared demo login. This does not delete a demo account already stored in a persistent database.
- Keep app.web-import.allow-private=false outside isolated tests.
- Use HTTPS, trusted proxy configuration, backups, monitoring and restrictive outbound network rules in production.

## Verification

Run the full local quality gate:

~~~bash
./mvnw -B --no-transfer-progress verify
docker compose config -q
~~~

The GitHub Actions workflow additionally builds the container, starts a smoke-test instance, validates Compose configurations, scans for secrets and vulnerabilities, and generates an SBOM with a licence gate.
