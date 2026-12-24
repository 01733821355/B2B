# BD Business & Offers — Cloud Functions

These scheduled Firebase Cloud Functions run against the named Firestore database:
`ai-studio-android-eblrmfil-7b845611-a010-4c62-9cba-974e75be4a24`

## Functions
- `syncAuthorizedOfferSources` — Runs every 6 hours (`Asia/Dhaka`). Fetches enabled `HTTPS` authorized `PUBLIC_JSON` / `OFFICIAL_API` sources registered in Firestore `sources`, computes `duplicateHash` to skip duplicates, imports new items labeled `UNVERIFIED` for manual admin verification, and records run status & `adminLogs`.
- `archiveExpiredOffers` — Runs daily at `01:00 Asia/Dhaka`. Marks offers expiring within 3 days as `EXPIRING_SOON` and past-date offers as `EXPIRED`.

## Deploy
```bash
cd functions
npm install
npm run build
cd ..
firebase deploy --only functions:bd-business-offers --project gen-lang-client-0246999405
```

> Note: Scheduled Cloud Functions require the Firebase Blaze (pay-as-you-go) plan.
