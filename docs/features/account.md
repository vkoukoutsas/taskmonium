# Feature: Account (Google sign-in), Phase 2

- **Module:** `core:auth` (client), backend (TBD)
- **Backlog epic:** ACCT (ACCT-01..06), only together with SYNC or a hosted WEB feature
- **Status:** not planned for 1.0. Nothing here changes the offline app.

## Goal
Give a hosted feature (automatic cross-device sync, a web dashboard with server-side storage) a secure identity,
**without** making an account necessary for anything that works today.

## Principles
1. **Optional.** Tracking, categories, goals and limits, and file export/restore keep working offline and signed out.
   Signing out never deletes local data.
2. **Sign-in is identity, not data.** It doesn't restore anything by itself. Data comes back from a backup file
   (DATA epic) or from the sync service. Direct Google Drive access is a separate authorization (ACCT-06).
3. **The server decides access.** The client is never trusted about who the user is.

## Flow
```mermaid
sequenceDiagram
    participant App as Taskmonium
    participant CM as Credential Manager
    participant G as Google
    participant BE as Backend
    App->>CM: getCredential(GetGoogleIdOption / Sign in with Google button)
    CM->>G: account chooser + consent
    G-->>App: Google ID token (JWT)
    App->>BE: request + ID token
    BE->>BE: verify signature (Google certs), aud = our web client id, iss, exp
    BE->>BE: find/create internal account by `sub`
    BE-->>App: session / access to THIS account's records only
```

## Requirements
| ID | Requirement |
|----|-------------|
| ACCT-01 | **Android Credential Manager** with the Google ID option (and the "Sign in with Google" button flow as a fallback). No legacy Google Sign-In SDK |
| ACCT-02 | Backend verifies every Google ID token **server-side** (Google client library or JWKS): signature, `aud`, `iss`, expiry |
| ACCT-03 | Internal account keyed by Google's stable **`sub`**; email is display data only (it can change) |
| ACCT-04 | **Every** request is authorized against the authenticated account; every stored record carries the account id. Negative tests: account A can't read or write B's data |
| ACCT-05 | Account deletion in-app and on the web, deleting server data (Play requirement for apps with accounts) |
| ACCT-06 | Optional Drive backup = separate Drive scope via the Authorization API, with its own consent |

## Impact on existing decisions
- Adds the **INTERNET** permission, which revisits ADR-0004 and the Play Data safety answers ("data collected:
  account email/id, usage data if synced"). That needs a new ADR when the SYNC epic starts.
- The export format's `device_id` and the stable `uid`s for categories and rules (DATA-06) are already
  the identifiers a sync backend needs.

## Open questions
- Backend choice (Firebase Auth + Firestore like tastymonium, or own service). Firebase Auth also verifies Google
  tokens and exposes `sub`-based uids.
- End-to-end encryption of synced usage data (the server stores ciphertext only)?
