# Feature 14 defect register

## SG-14-01 — Keyboard focus after opening deactivation confirmation

| Field | Finding |
| --- | --- |
| Severity | Medium, accessibility |
| Reproduce | Sign in as an ADMIN, open an active operator's account details, focus **Deactivate operator**, and press Enter. |
| Expected | The confirmation group has an accessible name. Focus enters the group on **Cancel**, returns to the trigger on cancel, and moves to the account heading after successful confirmation. |
| Observed on `7018d68` | The confirmation appeared but focus moved to `<body>`. The keyboard user lost their place. |
| Root cause | Rendering the confirmation unmounted the focused trigger without selecting a replacement. |
| Correction | Added labeled confirmation grouping and explicit focus handoffs on open, cancel and successful deactivation. |
| Regression | `workflow.test.tsx` initially failed because `<body>` held focus, then passed after the correction. The packaged Chrome scenario also asserts the focus sequence. |
| Status | FIXED |

## SG-14-02 — Login layout overflows at tablet width

| Field | Finding |
| --- | --- |
| Severity | Medium, responsive layout |
| Reproduce | Open `/login` in the production preview and set the viewport to 768 px. |
| Expected | The form and branding fit within the viewport. |
| Observed on `7018d68` | The page scrolls horizontally. |
| Root cause | The two columns need 810 px. The single-column layout previously began at 760 px. |
| Correction | Switch the login layout to one column at 810 px. Retain the workspace navigation breakpoint. |
| Regression | The packaged browser scenario checks page width at 1440, 1280, 768 and 390 px. |
| Status | FIXED, all four viewport assertions passed in Chrome. |
