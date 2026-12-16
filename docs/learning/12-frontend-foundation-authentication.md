# Feature 12 — Frontend foundation and authentication

## Frontend structure

`main.tsx` mounts React, the TanStack `QueryClientProvider`, and the router. Route components and the layout compose shared fields, buttons, alerts, and headings. Props carry values such as a field label or route role from parent to child. State holds values that affect rendering, including account identity and password visibility. TypeScript checks the shapes of these interfaces before Vite packages the assets.

`AuthContext` exposes account identity and auth actions to route and form components. The token lives in a ref inside `AuthProvider`, outside browser storage and outside the public context value. The provider clears TanStack Query state on session changes. Financial data queries are pending, so this feature exercises cache clearing with test fixture entries. Vite loads local configuration from `VITE_API_BASE_URL`. Every browser bundle value beginning with `VITE_` is public. Keep backend secrets in backend process configuration.

## Sign-in and password-change flow

~~~mermaid
sequenceDiagram
    actor User
    participant Page as React form and auth provider
    participant API as Axios and Spring Boot
    participant DB as PostgreSQL
    User->>Page: Enter provisioned username and password
    Page->>API: POST /api/v1/auth/login
    API->>DB: Validate credentials and active account
    API-->>Page: 200 Bearer JWT and lifetime
    Page->>API: GET /api/v1/users/{subject} with bearer token
    API->>DB: Validate current account and role
    alt ADMIN
        API-->>Page: 200 administrator profile
    else OPERATOR
        API-->>Page: 403 FORBIDDEN from the ADMIN route
    end
    Page-->>User: Show the authorized workspace
    User->>Page: Change password
    Page->>API: POST /api/v1/auth/password
    API->>DB: Update password hash and credential version
    API-->>Page: 204
    Page-->>User: Clear session and ask for fresh sign-in
~~~

The login DTO contains `accessToken`, `tokenType` and `expiresIn`. Its JWT subject identifies which resource to request, and the expiry claim helps expire the UI promptly. Decoding is a local operation. The server signature and live account check determine authorization. This backend has two roles. ADMIN gets an account profile from the protected user route. An authenticated `403 FORBIDDEN` from that role gate identifies the OPERATOR case. The OPERATOR display name uses the normalized username that Spring accepted. Network errors, 401, and CORS failures prevent the shell from opening. A shared account-profile endpoint would make this flow simpler in a later milestone.

An Axios request interceptor attaches the current bearer only to application API paths. The response interceptor reduces API failures to status, a safe Problem Details code and optional Retry-After. A late protected 401 clears the session only if it carried the active token. A 403 can be displayed while the session stays open. Form requests receive an `AbortSignal` and abort when the form unmounts. Form components use React Hook Form with Zod rules and report field errors beside their labels. Password validation counts UTF-8 bytes and exchanges only `currentPassword` and `newPassword` with the backend.

True authorization takes place on Spring Boot endpoints. React Router guards decide which route renders and where to redirect. Navigation uses the same role map. Vite stays on `localhost:5173`, and Spring Boot stays on `127.0.0.1:8080`. These origins are different even on the same machine, so Spring's CORS allowlist must contain the exact Vite origin. An Authorization header can trigger a preflight. The browser sends no authentication cookies.

Memory storage ends the session on reload. Local sign-out clears the token and account cache while an issued JWT remains valid on the backend until it expires or the backend invalidates it. A protected 401 handles deactivated or otherwise invalid accounts. The app schedules expiry and rechecks the wall clock when a tab becomes visible. There is no token refresh endpoint. [OWASP browser storage guidance](https://cheatsheetseries.owasp.org/cheatsheets/Session_Management_Cheat_Sheet.html)

## File walkthrough

| File | Purpose |
| --- | --- |
| `frontend/package.json`, `package-lock.json` | Commands, exact direct versions and reproducible npm resolution. |
| `frontend/vite.config.ts`, `tsconfig.json`, `eslint.config.js` | Loopback dev server, Tailwind, Vitest, TypeScript and lint. |
| `frontend/src/main.tsx` | React root, query client, router and auth provider. |
| `frontend/src/app/AppRoutes.tsx`, `workspace.ts` | Route guards, role-specific landing paths and shared navigation definitions. |
| `frontend/src/api/client.ts` | Axios configuration, request/response interceptors, safe errors. |
| `frontend/src/auth/AuthProvider.tsx`, `context.ts` | In-memory session, server role resolution, logout and expiry. |
| `frontend/src/auth/contracts.ts`, `useFormRequest.ts` | Zod request/response contracts and form-request cancellation. |
| `frontend/src/pages/LoginPage.tsx`, `AccountPage.tsx` | Real login and password change. |
| `frontend/src/pages/WorkspacePages.tsx`, `layouts/AppShell.tsx` | Responsive navigation, role identity, pending route foundations and route errors. |
| `frontend/src/components/FormControls.tsx`, `PageElements.tsx`, `styles/app.css` | Accessible form, layout and feedback patterns with shared styles. |
| `frontend/src/test/client.test.ts`, `authentication.test.tsx` | Axios adapter tests and React Testing Library tests for auth and routing. |

## Verification evidence

The frontend passed 26 Vitest and React Testing Library tests with simulated API responses. They cover required fields, server and network errors, bearer headers, role routing, expiry, cache cleanup, and password changes. Chrome separately used real JWTs with the packaged Spring Boot app on isolated PostgreSQL. It tested both roles, password invalidation, a fresh login, approved CORS, and a deactivated session. The unchanged backend passed all 137 tests.

## Interview questions

1. **Why use TypeScript with React?** It checks props, events, API shapes and state at build time. Zod checks network data at runtime.
2. **What is the difference between props and state?** Props are supplied by the parent. State belongs to a component and can change while the app runs.
3. **Why is auth state in React Context?** Several unrelated route and form components need the same identity and actions.
4. **Why keep tokens in a ref?** The interceptor reads the active token immediately when making a request. Account state independently updates what the UI renders.
5. **What happens when the page reloads?** A new app instance starts without a token. It redirects protected routes to sign-in.
6. **What is a protected route?** A client-side gate that renders a route only when the local session and role permit it. Backend checks still decide access to data.
7. **Why use Axios interceptors?** They centralize bearer attachment and session handling across API calls.
8. **How do 401 and 403 differ?** A protected 401 means authentication failed. A 403 means the requests for that role or origin are forbidden. Only the 401 for the active bearer expires the session.
9. **Why clear TanStack Query on sign-out?** Cached server data may belong to the old account. Cancellation and clearing prevent those entries from being reused.
10. **What does CORS do here?** It lets the browser call Spring Boot from the approved Vite origin and blocks other origins. Server-side authorization still applies independently.
11. **Why count password bytes?** BCrypt's approved limit uses bytes. Some Unicode characters take multiple UTF-8 bytes.
12. **What do mock component tests establish?** They show how forms and routes react to known responses. A real browser with Spring Boot and PostgreSQL verifies the deployed API behavior in local development.
