import * as admin from "firebase-admin";
import { getFirestore, FieldValue } from "firebase-admin/firestore";
import { onSchedule } from "firebase-functions/v2/scheduler";
import { logger } from "firebase-functions";

admin.initializeApp();

const DATABASE_ID =
  "ai-studio-android-eblrmfil-7b845611-a010-4c62-9cba-974e75be4a24";

function db() {
  return getFirestore(DATABASE_ID);
}

function computeDuplicateHash(
  merchant: string,
  title: string,
  bank: string,
  validUntil: string
): string {
  const norm = `${merchant.toLowerCase().trim()}|${title
    .toLowerCase()
    .trim()}|${bank.toLowerCase().trim()}|${validUntil.trim()}`;
  let hash = 0;
  for (let i = 0; i < norm.length; i++) {
    hash = (hash * 31 + norm.charCodeAt(i)) >>> 0;
  }
  return hash.toString(16);
}

/**
 * Scheduled job: runs every 6 hours to fetch enabled HTTPS authorized JSON feeds
 * registered in the `sources` collection, deduplicates against existing `duplicateHash`
 * values, and stores newly discovered offers as UNVERIFIED for admin review.
 */
export const syncAuthorizedOfferSources = onSchedule(
  {
    schedule: "every 6 hours",
    timeZone: "Asia/Dhaka",
    retryCount: 1,
    memory: "256MiB",
  },
  async () => {
    const firestore = db();
    const nowIso = new Date().toISOString().slice(0, 16).replace("T", " ");
    const sourcesSnap = await firestore
      .collection("sources")
      .where("enabledState", "==", "ENABLED")
      .get();

    if (sourcesSnap.empty) {
      logger.info("No enabled data sources configured.");
      return;
    }

    const existingSnap = await firestore.collection("offers").select("duplicateHash").get();
    const knownHashes = new Set<string>();
    existingSnap.forEach((doc) => {
      const h = doc.get("duplicateHash");
      if (typeof h === "string" && h.length > 0) knownHashes.add(h);
    });

    for (const sourceDoc of sourcesSnap.docs) {
      const src = sourceDoc.data();
      const url = String(src.url || "").trim();
      const sourceType = String(src.sourceType || "MANUAL");
      if (sourceType !== "PUBLIC_JSON" && sourceType !== "OFFICIAL_API") continue;

      if (!url.startsWith("https://")) {
        await sourceDoc.ref.update({
          lastRunAt: nowIso,
          lastStatus: "FAILED",
          lastError: "Only HTTPS authorized URLs are allowed.",
          updatedAt: FieldValue.serverTimestamp(),
        });
        continue;
      }

      try {
        const controller = new AbortController();
        const timeout = setTimeout(() => controller.abort(), 12000);
        const resp = await fetch(url, {
          headers: { "User-Agent": "BDBusinessOffersBot/1.0 (+authorized-feed-sync)" },
          signal: controller.signal,
        });
        clearTimeout(timeout);

        if (!resp.ok) {
          throw new Error(`HTTP ${resp.status}`);
        }
        const json = await resp.json();
        const items: Record<string, unknown>[] = Array.isArray(json)
          ? json
          : Array.isArray(json?.offers)
          ? json.offers
          : Array.isArray(json?.items)
          ? json.items
          : Array.isArray(json?.data)
          ? json.data
          : [];

        let added = 0;
        const batch = firestore.batch();
        for (const item of items.slice(0, 30)) {
          const title = String(item.title || "").trim().slice(0, 220);
          const merchant = String(item.merchantName || item.merchant || "")
            .trim()
            .slice(0, 150);
          if (!title || !merchant) continue;

          const bankName = String(item.bankName || item.bank || "").trim().slice(0, 120);
          const validUntil = String(item.validUntil || "").trim().slice(0, 30);
          const dupHash = computeDuplicateHash(merchant, title, bankName, validUntil);
          if (knownHashes.has(dupHash)) continue;
          knownHashes.add(dupHash);

          const ref = firestore.collection("offers").doc();
          batch.set(ref, {
            title,
            description: String(item.description || "").trim().slice(0, 1200),
            merchantName: merchant,
            bankName,
            cardType: String(item.cardType || "").trim().slice(0, 120),
            offerType: String(item.offerType || "Other").trim().slice(0, 80),
            category: String(item.category || src.category || "Other").trim().slice(0, 60),
            discountText: String(item.discountText || item.discount || "").trim().slice(0, 100),
            cashbackPercent: Number(item.cashbackPercent || 0) || 0,
            promoCode: String(item.promoCode || "").trim().slice(0, 60),
            division: String(item.division || "Dhaka").trim().slice(0, 80),
            district: String(item.district || "Dhaka").trim().slice(0, 80),
            area: String(item.area || "").trim().slice(0, 120),
            validFrom: String(item.validFrom || "").trim().slice(0, 30),
            validUntil,
            terms: String(item.terms || "").trim().slice(0, 1000),
            sourceName: String(src.name || "Authorized Feed").slice(0, 150),
            sourceLink: String(item.sourceLink || url).trim().slice(0, 400),
            verificationStatus: "UNVERIFIED",
            offerStatus: "ACTIVE",
            duplicateHash: dupHash,
            lastVerifiedDate: "",
            createdBy: "system_scheduler",
            createdAt: FieldValue.serverTimestamp(),
            updatedAt: FieldValue.serverTimestamp(),
          });
          added++;
        }

        if (added > 0) {
          await batch.commit();
        }
        await sourceDoc.ref.update({
          lastRunAt: nowIso,
          lastStatus: "OK",
          lastError: "",
          itemsCollected: added,
          updatedAt: FieldValue.serverTimestamp(),
        });
        await firestore.collection("adminLogs").add({
          adminUid: "system_scheduler",
          adminEmail: "scheduler@bd-business-offers.local",
          action: "AUTO_SYNC_SOURCE",
          targetType: "SOURCE",
          targetId: sourceDoc.id,
          summary: `Auto-synced ${added} offer(s) from ${src.name}`,
          createdAt: FieldValue.serverTimestamp(),
        });
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        logger.error("Source sync failed", { sourceId: sourceDoc.id, msg });
        await sourceDoc.ref.update({
          lastRunAt: nowIso,
          lastStatus: "FAILED",
          lastError: msg.slice(0, 500),
          updatedAt: FieldValue.serverTimestamp(),
        });
      }
    }
  }
);

/**
 * Scheduled job: runs daily at 01:00 Asia/Dhaka to mark offers expiring within 3 days
 * as EXPIRING_SOON and archive offers past their `validUntil` date as EXPIRED.
 */
export const archiveExpiredOffers = onSchedule(
  {
    schedule: "0 1 * * *",
    timeZone: "Asia/Dhaka",
    memory: "256MiB",
  },
  async () => {
    const firestore = db();
    const today = new Date();
    const todayStr = today.toISOString().slice(0, 10);
    const soonDate = new Date(today.getTime() + 3 * 24 * 60 * 60 * 1000);
    const soonStr = soonDate.toISOString().slice(0, 10);

    const snap = await firestore
      .collection("offers")
      .where("offerStatus", "in", ["ACTIVE", "EXPIRING_SOON"])
      .get();

    let updated = 0;
    const batch = firestore.batch();
    snap.forEach((doc) => {
      const validUntil = String(doc.get("validUntil") || "").trim();
      if (!/^\d{4}-\d{2}-\d{2}$/.test(validUntil)) return;

      const currentStatus = String(doc.get("offerStatus"));
      if (validUntil < todayStr) {
        batch.update(doc.ref, {
          offerStatus: "EXPIRED",
          updatedAt: FieldValue.serverTimestamp(),
        });
        updated++;
      } else if (validUntil <= soonStr && currentStatus !== "EXPIRING_SOON") {
        batch.update(doc.ref, {
          offerStatus: "EXPIRING_SOON",
          updatedAt: FieldValue.serverTimestamp(),
        });
        updated++;
      }
    });

    if (updated > 0) {
      await batch.commit();
      await firestore.collection("adminLogs").add({
        adminUid: "system_scheduler",
        adminEmail: "scheduler@bd-business-offers.local",
        action: "AUTO_ARCHIVE_OFFERS",
        targetType: "OFFER",
        targetId: "batch",
        summary: `Updated status of ${updated} expiring/expired offer(s).`,
        createdAt: FieldValue.serverTimestamp(),
      });
    }
    logger.info(`archiveExpiredOffers updated ${updated} offer(s).`);
  }
);
