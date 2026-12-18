# SettleGuard local demo runbook

## Prerequisites

Use Windows, JDK 21, Maven 3.9.11, PostgreSQL 17, Node 24, and npm 11. The release checks used Java 21.0.6, PostgreSQL 17.4, Node 24.8.0 and npm 11.6.0. Use synthetic records and a dedicated local PostgreSQL cluster. The walkthrough uses backend port 8080 and frontend port 5173.

## Prepare and start

1. Connect `psql` to the dedicated cluster using its administrator account. Create the local application owner and database on that cluster. Use the existing owner and database when continuing an earlier demo.

   ```sql
   CREATE ROLE settleguard_dev LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
   \password settleguard_dev
   CREATE DATABASE settleguard OWNER settleguard_dev;
   ```

2. From the repository root, set `JAVA_HOME` and use `mvn.cmd` from PATH or the Maven 3.9.11 cache. Set the database port to your dedicated PostgreSQL port. Enter the database password without echo and keep the generated signing key in the same PowerShell session across application restarts.

   ```powershell
   $env:JAVA_HOME = 'C:\Program Files\Java\jdk-21'
   $java = Join-Path $env:JAVA_HOME 'bin\java.exe'
   $maven = (Get-Command mvn.cmd -ErrorAction SilentlyContinue).Source
   if (!$maven) {
       $cache = Join-Path $env:USERPROFILE '.m2\wrapper\dists\apache-maven-3.9.11'
       $maven = Get-ChildItem -LiteralPath $cache -Filter mvn.cmd -Recurse |
           Select-Object -First 1 -ExpandProperty FullName
   }
   $env:SETTLEGUARD_DB_PORT = '5432'
   $env:SETTLEGUARD_DB_USER = 'settleguard_dev'
   $env:SETTLEGUARD_DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Dedicated database password' -AsSecureString)).Password
   $env:SETTLEGUARD_CORS_ORIGINS = 'http://localhost:5173'
   $secret = New-Object byte[] 32
   $rng = [System.Security.Cryptography.RandomNumberGenerator]::Create()
   try { $rng.GetBytes($secret) } finally { $rng.Dispose() }
   $env:SETTLEGUARD_JWT_KEY = [Convert]::ToBase64String($secret)
   [Array]::Clear($secret, 0, $secret.Length)
   ```

3. Create a separate, empty `settleguard_test` database on the dedicated local cluster. Enter its role password interactively in `psql`. Set its environment variables in the backend shell. Run verification to build the JAR, then create the ADMIN in the demo database from an interactive console. Use an initial password of 12–72 UTF-8 bytes. The prompt hides input. A second bootstrap preserves the existing ADMIN.

   ```sql
   CREATE ROLE settleguard_test LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE;
   \password settleguard_test
   CREATE DATABASE settleguard_test OWNER settleguard_test;
   ```

   ```powershell
   $env:SETTLEGUARD_TEST_DB_PORT = $env:SETTLEGUARD_DB_PORT
   $env:SETTLEGUARD_TEST_DB_USER = 'settleguard_test'
   $env:SETTLEGUARD_TEST_DB_PASSWORD = [System.Net.NetworkCredential]::new('', (Read-Host 'Test database password' -AsSecureString)).Password
   & $maven -B -ntp -f backend/pom.xml clean verify
   if ($LASTEXITCODE -ne 0) { throw 'Maven verification failed' }
   $jar = 'backend/target/settleguard-backend-0.1.0-SNAPSHOT.jar'
   & $java -jar $jar --bootstrap-admin demo_admin
   if ($LASTEXITCODE -ne 0) { throw 'Bootstrap failed' }
   & $java -jar $jar
   ```

4. In another shell, check health and start the production preview. The health response should be `{"status":"UP"}`. To run the full backend suite, use the separate fresh `settleguard_test` setup in the README and the `clean verify` command documented there.

   ```powershell
   curl.exe -fsS http://127.0.0.1:8080/actuator/health
   Set-Location frontend
   npm.cmd ci
   npm.cmd run build
   npm.cmd run preview
   ```

5. Open `http://localhost:5173`. Sign in as `demo_admin`, create two synthetic operators in **User management**, and sign out. Use separate Chrome profiles or browser contexts for independent sessions.

## Financial demonstration

1. As the first operator, upload `backend/src/test/resources/imports/internal-payments.csv` and `provider-settlements.csv` through **Data imports**. Repeat one upload and confirm it reuses the batch.
2. In **Start reconciliation**, choose both batches. Set the UTC start to `2026-12-14T00:00` and exclusive end to `2026-12-15T00:00`. Submit, then repeat the exact run to see the same run ID.
3. Compare the four results and expand the corresponding evidence. The selected run should have one count in each listed category.

   | Reference | Category | Difference |
   | --- | --- | --- |
   | PAY101 | MATCHED | 0.00 INR |
   | PAY102 | AMOUNT_MISMATCH | −100.00 INR |
   | PAY103 | MISSING_EXTERNAL | Empty comparison |
   | PAY104 | DUPLICATE_REFERENCE | Empty comparison, two provider candidates |

4. Open the PAY102 investigation. Assign an operator, move it to review, add a note, resolve it with a reason, then reopen it with a reason. Review the audit versions and verify the original difference still reads −100.00 INR.
5. Open the same case in both sessions and confirm they display the same version. In the second session, draft a note. Save a valid change in the first session, then submit the second session's stale note. Review the conflict, refresh the case, acknowledge the new version, then explicitly submit the preserved draft. Compare the audit entries to the committed actions.
6. Download the CSV from **Reports** or the run. The filename is `reconciliation-<run-uuid>.csv`. The four rows include the same PAY102 difference and empty PAY103/PAY104 comparison cells.
7. Stop the backend with Ctrl+C and start it again using the same database configuration and key. Sign in and reopen the prior run and case from the history pages. Download the same report again. Use Ctrl+C to stop local processes and close the credential-bearing shell when done.

## Troubleshooting

| Symptom | Check |
| --- | --- |
| Wrong Java version | Inspect `$java -version` and `& $maven -version`. Set `JAVA_HOME` to the JDK 21 installation. |
| Flyway or connection errors | Check the dedicated database name, owner, port, and local role credentials. Confirm the exact database before applying migrations. |
| Bootstrap requires a console | Launch the JAR from an interactive local PowerShell terminal. |
| Login cannot reach the API | Check Actuator health and use the exact `http://localhost:5173` origin. Verify `VITE_API_BASE_URL` before rebuilding if you changed the API address. |
| The run has no matches | Check that you selected the correct two batches and entered the demo UTC window. |
| A mutation reaches its deadline | Check current persisted state. Replay an identical file or run when appropriate. Reload case state before making a new explicit case edit. |

## Automated local verification

With the packaged JAR and production frontend built, run the Windows release harness from the repository root. It creates a separate SCRAM-authenticated cluster and random credentials, operates only on loopback, and stops its temporary processes. Chrome must be installed. Set `SETTLEGUARD_RELEASE_CHROME` if Chrome uses a different path.

```powershell
npm.cmd install --prefix .cache/frontend-browser-tools --save-exact playwright-core@1.66.0 csv-parse@7.0.3 axe-core@4.14.1 node-pty@1.1.0
powershell.exe -NoProfile -File tests/system/Run-Release.ps1 -DatabasePort 55453
```

Browser screenshots and cluster files are in the ignored `.cache` directory. The application lockfile controls the frontend build. The separate tools installation supports release verification.
