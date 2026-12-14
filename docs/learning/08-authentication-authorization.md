# Authentication and authorization study notes

## Follow a login

1. Flyway V4 creates the user schema. The operator of the local installation runs the separate bootstrap command once. It reads a hidden password, hashes it with BCrypt, locks the demo organization row in PostgreSQL, and inserts the first ADMIN only when no ADMIN exists.
2. `AuthController.login` checks the JSON shape, normalizes the ASCII username and reserves space in the IP and username throttle. `UserService.authenticate` fetches the account in the demo organization, compares BCrypt hashes, and requires an active account. An unknown valid username and password shape still incurs a dummy BCrypt check.
3. `JwtTokens.issue` uses Spring Security's Nimbus encoder to sign an HS256 token for 15 minutes. It contains subject, organization, credential version, issuer, audience, and time claims. The response carries a token, Bearer token type and expiry duration with `Cache-Control: no-store`.

## Follow an authenticated request

1. The CORS filter checks exact configured browser origins. The resource server filter reads only the Authorization bearer header. Spring Security's JWT authentication provider calls the Nimbus decoder, which pins HS256 and verifies the signature. The application validates claims and time bounds.
2. The converter reloads the scoped user with the matching credential version and checks account activity. Spring Security places the resulting authentication in the request's SecurityContext. The principal contains the account ID, organization, role and credential version.
3. The authorization rule checks the live database role. Controllers use `@AuthenticationPrincipal` and pass its organization to the existing scoped import and reconciliation services. Invalid authentication returns 401. Incorrect permissions return 403. Role-authorized resource requests with no matching scoped record return 404.
4. Each request carries its own token. No HTTP session stores authentication. Since cookies do not authenticate the API and the browser does not automatically attach an Authorization bearer header, CSRF tokens are disabled for this chain. CORS remains a separate browser-origin rule.
5. Password changes compare the current password, then update the hash only if the credential version still matches. A simultaneous change gets a conflict. Deactivation and password changes increment the version and invalidate older tokens on their next request. Already-authorized in-flight work can finish. The public API has no role mutation endpoint. Authorization reads the current role on the next request.

## File walkthrough

| File | Role |
| --- | --- |
| [V4__create_users.sql](../../backend/src/main/resources/db/migration/V4__create_users.sql) | Defines users, the organization FK, normalized usernames, role checks, credential version, and one ADMIN per organization. |
| [SettleGuardApplication.java](../../backend/src/main/java/com/settleguard/SettleGuardApplication.java), [AdminBootstrap.java](../../backend/src/main/java/com/settleguard/auth/AdminBootstrap.java) | Run explicit offline provisioning before the HTTP application starts. Serialize concurrent bootstrap via a PostgreSQL row lock. |
| [UserAccount.java](../../backend/src/main/java/com/settleguard/auth/UserAccount.java), [UserRepository.java](../../backend/src/main/java/com/settleguard/auth/UserRepository.java) | Map identity and account state to PostgreSQL and perform scoped reads and conditional updates. |
| [Role.java](../../backend/src/main/java/com/settleguard/auth/Role.java), [AccountPrincipal.java](../../backend/src/main/java/com/settleguard/auth/AccountPrincipal.java), [UserView.java](../../backend/src/main/java/com/settleguard/auth/UserView.java) | Keep allowed roles, trusted request identity, and DTO fields explicit. Neither principal nor DTO carries a password hash. |
| [Passwords.java](../../backend/src/main/java/com/settleguard/auth/Passwords.java), [UserService.java](../../backend/src/main/java/com/settleguard/auth/UserService.java) | Validate credentials, configure BCrypt cost 12, check current accounts, provision operators, and update password or account state. |
| [AuthController.java](../../backend/src/main/java/com/settleguard/auth/AuthController.java), [LoginThrottle.java](../../backend/src/main/java/com/settleguard/auth/LoginThrottle.java) | Handle login and password changes. Limit attempts by client IP and normalized username in local memory. |
| [UserController.java](../../backend/src/main/java/com/settleguard/auth/UserController.java), [AuthRequests.java](../../backend/src/main/java/com/settleguard/auth/AuthRequests.java) | Expose approved ADMIN operations and reject unknown or incorrectly typed input fields. |
| [ApiSecurity.java](../../backend/src/main/java/com/settleguard/security/ApiSecurity.java), [JwtTokens.java](../../backend/src/main/java/com/settleguard/security/JwtTokens.java) | Configure filter ordering, RBAC, CORS, stateless Bearer authentication, token signing and validation. |
| [ApiProblems.java](../../backend/src/main/java/com/settleguard/common/ApiProblems.java), [ApiFailure.java](../../backend/src/main/java/com/settleguard/common/ApiFailure.java) | Share a safe Problem Details response shape between HTTP adapters and filter-level errors. |
| [ImportController.java](../../backend/src/main/java/com/settleguard/imports/ImportController.java), [ReconciliationController.java](../../backend/src/main/java/com/settleguard/reconciliation/ReconciliationController.java) | Promote the former test adapters and obtain organization identity from authenticated accounts. |
| [AuthenticationIntegrationTests.java](../../backend/src/test/java/com/settleguard/auth/AuthenticationIntegrationTests.java), [PasswordPolicyTests.java](../../backend/src/test/java/com/settleguard/auth/PasswordPolicyTests.java), [AuthenticatedTestApp.java](../../backend/src/test/java/com/settleguard/auth/AuthenticatedTestApp.java) | Verify the real filter chain and PostgreSQL-backed lifecycle, auth and demo. Existing regression tests now use real tokens. |

## Interview questions

1. **What is authentication versus authorization?** Authentication establishes who the caller is. Authorization determines which action that caller may perform.
2. **What does a security filter chain do?** It authenticates and authorizes requests before control reaches an endpoint.
3. **Where does SecurityContext come in?** It holds the authenticated principal for the current request, which Spring injects into controllers.
4. **Does this login use Spring UserDetails?** No. Login uses scoped account lookup and PasswordEncoder directly. Spring's resource-server authentication manager and JWT provider handle subsequent bearer requests.
5. **Why BCrypt instead of SHA-256?** BCrypt is deliberately expensive and uses a random salt. It makes bulk offline guessing costlier after a database leak.
6. **What is embedded in a BCrypt hash?** Its version, work factor, salt, and hash. PasswordEncoder can verify a password using that stored representation.
7. **Why check UTF-8 bytes rather than characters?** BCrypt has a 72-byte input limit and non-ASCII text may occupy several bytes per character.
8. **What are the three JWT parts?** The header describes the format and algorithm. The payload contains claims. The signature protects the header and payload against tampering.
9. **Does a JWT encrypt its payload?** No. A signed bearer token can be decoded by its holder, so the payload omits credentials and financial data.
10. **Why pin HS256?** The decoder has to enforce the expected algorithm. An untrusted header cannot choose how its own signature is verified.
11. **What is the difference between issuer and audience?** The issuer identifies who signed it. The audience identifies which API should accept it.
12. **How can a stateless API revoke an existing JWT?** This implementation rechecks account state and credential version in PostgreSQL per request rather than storing HTTP sessions.
13. **Why return 401 versus 403?** A missing or invalid token means identity is unverified. A verified caller with the wrong role is forbidden.
14. **Why are CORS and CSRF different?** CORS governs browser cross-origin access. CSRF protection addresses requests that exploit automatically attached credentials such as cookies.
15. **Why scope database reads after checking roles?** Roles grant categories of actions. Scoped reads ensure those actions target only records owned by the caller's organization.
16. **How do tests exercise expiry without sleeping?** They use signed tokens whose issued and expiration times are explicitly in the past or future.
17. **How do bootstrap races resolve?** A transaction locks the organization row, checks for an ADMIN, and inserts. The second transaction sees the committed account and skips creation. The database also enforces a single administrator.
18. **What does the login limiter protect against?** It bounds attempts per source IP and username on this process. It does not aggregate across servers or survive a restart.
