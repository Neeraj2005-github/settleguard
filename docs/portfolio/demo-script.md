# Five-to-seven-minute SettleGuard demo

Use the [local demo runbook](../demo-runbook.md) to prepare the packaged backend, production frontend preview, ADMIN, two OPERATOR accounts and only the supplied synthetic CSVs. Keep two separate operator browser contexts ready. The expected figures below come from the verified fixture.

| Time | Exact action | Expected result and short explanation |
| --- | --- | --- |
| 0:00–0:35 | Introduce the two synthetic datasets and show the architecture diagram in the README. | Explain that the app classifies settlement discrepancies and retains evidence for operators. The Spring Boot monolith and PostgreSQL own the business state. |
| 0:35–1:10 | Sign in as ADMIN and open **User management**. Show two OPERATOR accounts, then sign out and sign in as operator one. | ADMIN manages users. OPERATOR sees financial navigation. Mention server-side role checks and the single demo organization. |
| 1:10–1:55 | In **Data imports**, upload `backend/src/test/resources/imports/internal-payments.csv` and `provider-settlements.csv`. Upload the internal file again. | The first uploads create batches. Exact byte replay reuses the internal batch ID. SHA-256 and a PostgreSQL unique constraint enforce this under concurrent requests. |
| 1:55–2:35 | Open **Start reconciliation**, select both batches, set start `2026-12-14T00:00` UTC and exclusive end `2026-12-15T00:00` UTC, then run. Repeat the same request if time permits. | Four canonical references appear. The repeated request reuses the run. Explain deterministic rule version and unique run identity. |
| 2:35–3:15 | Open PAY102 and PAY104 in the result view. | PAY102 shows expected 2,500.00 INR, provider 2,400.00 INR and difference −100.00 INR. PAY104 shows two provider candidates and no arbitrary match. PAY101 matches and PAY103 has no provider record in the window. |
| 3:15–4:05 | Open a PAY102 investigation, assign an operator, move to review, add a note, resolve with a reason, and reopen. | Case version and audit history advance. The original PAY102 finding remains −100.00 INR. |
| 4:05–5:00 | In operator two's context, open the same case and draft a note. Save a valid change in operator one's context. Submit operator two's stale note, review the conflict, acknowledge the latest version and submit deliberately. | The stale submission returns `409 STALE_VERSION`; the draft is preserved. The winner commits first, and the explicit retry advances the next case version with an audit entry. |
| 5:00–5:35 | Open **Audit history** and download the run CSV from **Reports**. | Events show actor, case version and before/after state. The four ordered CSV rows retain the same PAY102 delta and blank comparisons for missing or duplicate findings. |
| 5:35–6:30 | Show the Feature 15 benchmark table. | Three local fresh runs per size produced a 10,000-row median of 4,720 → 3,365 ms and a 20,000-reference median of 8,730 → 5,907 ms. Hibernate traced 22 batches of 50 result inserts. Explain that these are synthetic local measurements. |

The sequence lasts about six and a half minutes with normal navigation. Use [the saved screenshots](../screenshots/) if the live environment cannot be started. They show the same verified workflow and synthetic identifiers. [Performance methods](../performance/benchmark-report.md)
