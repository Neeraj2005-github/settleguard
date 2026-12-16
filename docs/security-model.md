# Security model

## Identity and account lifecycle

The MVP has one configured demo organization and one role per account. The server derives organization and actor from the authenticated account. Request bodies, headers, and query strings cannot select an organization. Every resource lookup scopes by organization, including nested case, run, batch and export lookups. Return 404 for an out-of-scope or missing ID after the role check. The server enforces permissions independently of the React UI.

- **ADMIN** provisions, lists and deactivates OPERATOR accounts. ADMIN does not inherit OPERATOR rights. No public registration or HTTP endpoint for creating ADMIN.
- **OPERATOR** imports data, executes and reads runs, exports reports, and opens, assigns and updates investigations within the demo organization. Any active OPERATOR in the organization may update a case. Assignment records responsibility rather than granting access.
- Provision the first ADMIN with an offline, explicitly invoked bootstrap command against the demo database. Require a trusted host operator and read the password through a hidden terminal prompt. Under a transaction holding the organization row lock, require zero existing ADMIN accounts, insert the BCrypt hash, and exit. No default account/password, public route, automatic startup seeding, or plaintext persistence.
- ADMIN sets an initial password for an OPERATOR through the protected user API and shares it privately. Only the account owner can change it through the authenticated password endpoint, which requires the current password. No public recovery workflow. Deactivate accounts instead of deleting them. Usernames are lowercase ASCII matching `[a-z][a-z0-9._-]{2,63}`; normalize ASCII uppercase during login and creation. Passwords must be 12–72 UTF-8 bytes, untrimmed. Use BCrypt cost 12 and reject oversized inputs before hashing.

## Sessions and failure behavior

Use Spring Security with Bearer JWT access tokens in the Authorization header. Issue HS256 tokens for 15 minutes with an externally supplied random key of at least 32 bytes. Validate the pinned algorithm, signature, issuer, audience, expiration and issue time (up to 30 seconds clock skew), and require UUID subject and organization claims. Require `exp > iat` and lifetime at most 15 minutes. Resolve the active account on each protected request and verify organization and `credentialVersion`; derive the role from the database. Increment credential version when changing a password or deactivating an account, revoking previous tokens. Token refresh is outside scope. Keep browser tokens in memory and clear them on logout, password change, or expiry. Rate limit login by client IP and normalized username in a bounded local limiter (five failed attempts per minute per key, 429 with Retry-After). Return the same 401 for invalid credentials and inactive accounts and perform a BCrypt comparison for unknown users.

Missing or invalid bearer tokens get 401 with `WWW-Authenticate: Bearer` on protected routes. Authenticated accounts without the required role get 403. Apply deny by default. Require TLS for any non-loopback use. Allow only explicitly configured CORS origins (local development example `http://localhost:5173`), GET/POST/PATCH and preflight OPTIONS, and Authorization and Content-Type headers. Expose Location, Content-Disposition, WWW-Authenticate and Retry-After as needed. Disable CORS credentials. This API accepts no cookie-based authentication.

| Method and path under /api/v1 | Access |
| --- | --- |
| POST /auth/login | Public with throttling |
| POST /auth/password | Active ADMIN or OPERATOR |
| GET /auth/me | Active ADMIN or OPERATOR |
| POST /users | ADMIN |
| GET /users | ADMIN |
| GET /users/{id} | ADMIN |
| PATCH /users/{id} | ADMIN, OPERATOR target only |
| POST /imports/internal | OPERATOR |
| POST /imports/provider | OPERATOR |
| GET /imports/{id} | OPERATOR |
| GET /imports | OPERATOR |
| POST /reconciliations | OPERATOR |
| GET /reconciliations/{id} | OPERATOR |
| GET /reconciliations | OPERATOR |
| GET /reconciliations/{id}/results | OPERATOR |
| POST /investigations | OPERATOR |
| GET /investigations | OPERATOR |
| GET /investigations/assignees | OPERATOR |
| GET /investigations/{id} | OPERATOR |
| PATCH /investigations/{id} | OPERATOR |
| POST /investigations/{id}/notes | OPERATOR |
| GET /investigations/{id}/notes | OPERATOR |
| GET /investigations/{id}/audit | OPERATOR |
| GET /reports/reconciliations/{id}.csv | OPERATOR |

## Temporary Gate 1 access

If JWT is unavailable, use a separate launcher in test sources against a dedicated synthetic test database. Bind its HTTP server to 127.0.0.1, keep CORS off, and require a per-launch random bearer token provided out of band to local test clients. Inject a server-chosen demo actor and organization, and allow only the import and reconciliation endpoints. The launcher and auth configuration must be absent from the packaged application. The normal application denies those routes until JWT protection is installed. A packaged-artifact check and unauthenticated request check are release gates. Remove the temporary launcher once authenticated API integration tests cover the same paths.

## Secrets, files and output

The authenticated profile exposes account ID, username, role and organization ID. The browser derives navigation from this response. The assignment directory exposes active operator IDs and usernames within the authenticated organization. The assignment transaction rechecks eligibility. Historical actors remain identifiable by UUID in notes and audit history.

- Supply database credentials and the JWT key outside source control, for example through local process configuration. Fail startup when required secrets are missing. Rotate the signing key by replacing it and requiring a new login. Use a dedicated database role with only the grants needed for each runtime operation.
- Accept exactly one multipart CSV file. Enforce request/file limits before buffering full input, then validate actual text, structure and fields. Reject archives and binary content regardless of filename or media type. Strip paths and control characters from display filenames, cap at 255 characters and fall back to `upload.csv` if empty. Never use the client filename as a filesystem path. Delete framework spool files after handling the request.
- Emit CSV through a CSV writer with correct quoting. For untrusted text cells, prefix an apostrophe when the first non-whitespace character is `=`, `+`, `-`, or `@`, or when the cell begins with a tab, CR or LF. Apply before escaping. Server-generated validated numeric cells can retain a negative sign. Return an attachment with a server-generated filename.
- Redact Authorization headers, passwords and hashes, signing keys, database credentials, raw CSV rows and note/reason text from logs and errors. Use opaque trace IDs. Return sanitized Problem Details for security and validation failures. Audit authorized case changes using actor IDs and the minimum state needed to explain them.
