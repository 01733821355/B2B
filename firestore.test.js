import { describe, it, before, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} from "@firebase/rules-unit-testing";

const PROJECT_ID = "gen-lang-client-0246999405";
const DATABASE_ID = "ai-studio-android-eblrmfil-7b845611-a010-4c62-9cba-974e75be4a24";
const ADMIN_EMAIL = "mdbappyhossain018@gmail.com";

let testEnv;

function validBusiness(createdBy) {
  const now = new Date();
  return {
    companyName: "Dhaka Tech Distributors",
    fullAddress: "House 12, Road 4, Banani, Dhaka",
    division: "Dhaka",
    district: "Dhaka",
    upazila: "Gulshan",
    area: "Banani",
    postcode: "1213",
    businessCategory: "Distributor",
    industry: "Electronics",
    businessType: "B2B",
    dealerDistributorStatus: "Authorized Distributor",
    entityStatus: "Corporate",
    contactPerson: "Public Desk",
    phoneNumber: "+8801700000000",
    emailAddress: "info@example.com",
    website: "https://example.com",
    facebookPage: "",
    linkedinPage: "",
    googleMapsUrl: "https://maps.google.com/?q=23.7937,90.4066",
    latitude: 23.7937,
    longitude: 90.4066,
    sourceLink: "https://example.com/directory",
    lastVerifiedDate: "2026-12-01",
    verificationStatus: "VERIFIED",
    createdBy,
    createdAt: now,
    updatedAt: now,
  };
}

function validOffer(createdBy) {
  const now = new Date();
  return {
    title: "10% Cashback on Dining",
    description: "Valid on weekends across partner outlets.",
    merchantName: "Example Bistro",
    bankName: "Example Bank",
    cardType: "Credit Card",
    offerType: "Cashback",
    category: "Restaurant",
    discountText: "10% Cashback",
    cashbackPercent: 10,
    promoCode: "DINE10",
    division: "Dhaka",
    district: "Dhaka",
    area: "Gulshan",
    validFrom: "2026-12-01",
    validUntil: "2026-12-31",
    terms: "Max cashback BDT 500.",
    sourceName: "Official Bank Portal",
    sourceLink: "https://example.com/offers/dine10",
    verificationStatus: "VERIFIED",
    offerStatus: "ACTIVE",
    duplicateHash: "hash_dine10_2026",
    lastVerifiedDate: "2026-12-01",
    createdBy,
    createdAt: now,
    updatedAt: now,
  };
}

before(async () => {
  const rulesPath = path.resolve(process.cwd(), "firestore.rules");
  const rules = fs.readFileSync(rulesPath, "utf8");
  const hostPort = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      host: hostPort[0],
      port: Number(hostPort[1]),
      rules,
    },
  });
});

after(async () => {
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  await testEnv.clearFirestore();
});

describe("BD Business & Offers Firestore Security Rules", () => {
  it("denies all unauthenticated access", async () => {
    const anonDb = testEnv.unauthenticatedContext().firestore(DATABASE_ID);
    await assertFails(anonDb.collection("businesses").get());
    await assertFails(anonDb.collection("offers").get());
    await assertFails(anonDb.collection("savedBusinesses").get());
    await assertFails(anonDb.collection("userReports").get());
    await assertFails(anonDb.collection("adminLogs").get());
  });

  it("allows verified admin to CRUD businesses, offers, sources, and append adminLogs", async () => {
    const adminCtx = testEnv.authenticatedContext("admin-1", {
      email: ADMIN_EMAIL,
      email_verified: true,
    });
    const db = adminCtx.firestore(DATABASE_ID);
    const biz = validBusiness("admin-1");
    await assertSucceeds(db.collection("businesses").doc("biz-1").set(biz));
    await assertSucceeds(db.collection("businesses").doc("biz-1").update({
      companyName: "Updated Tech Distributors",
      updatedAt: new Date(),
    }));
    const offer = validOffer("admin-1");
    await assertSucceeds(db.collection("offers").doc("off-1").set(offer));

    await assertSucceeds(db.collection("sources").doc("src-1").set({
      name: "Official Portal RSS",
      sourceType: "RSS_FEED",
      category: "Bank",
      url: "https://example.com/rss",
      enabledState: "ENABLED",
      lastRunAt: "",
      lastStatus: "NEVER",
      lastError: "",
      itemsCollected: 0,
      createdAt: new Date(),
      updatedAt: new Date(),
    }));

    await assertSucceeds(db.collection("adminLogs").doc("log-1").set({
      adminUid: "admin-1",
      adminEmail: ADMIN_EMAIL,
      action: "CREATE_BUSINESS",
      targetType: "BUSINESS",
      targetId: "biz-1",
      summary: "Created Dhaka Tech Distributors",
      createdAt: new Date(),
    }));

    // Audit logs are immutable
    await assertFails(db.collection("adminLogs").doc("log-1").update({ summary: "tampered" }));
    await assertFails(db.collection("adminLogs").doc("log-1").delete());
  });

  it("prevents non-verified admin email spoofing and blocks regular user writes to catalogs", async () => {
    const spoofCtx = testEnv.authenticatedContext("spoof-1", {
      email: ADMIN_EMAIL,
      email_verified: false,
    });
    const spoofDb = spoofCtx.firestore(DATABASE_ID);
    await assertFails(spoofDb.collection("businesses").doc("biz-spoof").set(validBusiness("spoof-1")));
    await assertFails(spoofDb.collection("offers").doc("off-spoof").set(validOffer("spoof-1")));
    await assertFails(spoofDb.collection("adminLogs").get());

    const userCtx = testEnv.authenticatedContext("user-a", {
      email: "usera@example.com",
      email_verified: true,
    });
    const userDb = userCtx.firestore(DATABASE_ID);
    await assertSucceeds(userDb.collection("businesses").get());
    await assertSucceeds(userDb.collection("offers").get());
    await assertFails(userDb.collection("businesses").doc("biz-user").set(validBusiness("user-a")));
    await assertFails(userDb.collection("offers").doc("off-user").set(validOffer("user-a")));
    await assertFails(userDb.collection("sources").doc("src-user").set({
      name: "Bad",
      sourceType: "MANUAL",
      category: "Bank",
      url: "https://example.com",
      enabledState: "ENABLED",
      lastRunAt: "",
      lastStatus: "NEVER",
      lastError: "",
      itemsCollected: 0,
      createdAt: new Date(),
      updatedAt: new Date(),
    }));
  });

  it("enforces owner-only isolation on savedBusinesses, savedOffers, and searchHistory", async () => {
    const userADb = testEnv.authenticatedContext("user-a").firestore(DATABASE_ID);
    const userBDb = testEnv.authenticatedContext("user-b").firestore(DATABASE_ID);

    await assertSucceeds(userADb.collection("savedBusinesses").doc("user-a_biz-1").set({
      userId: "user-a",
      businessId: "biz-1",
      companyName: "Dhaka Tech",
      district: "Dhaka",
      businessCategory: "Distributor",
      savedAt: new Date(),
    }));

    // Owner filtered query succeeds
    await assertSucceeds(userADb.collection("savedBusinesses").where("userId", "==", "user-a").get());
    // Unfiltered list fails because rules are not filters
    await assertFails(userBDb.collection("savedBusinesses").get());
    // Cross-user read/delete fails
    await assertFails(userBDb.collection("savedBusinesses").doc("user-a_biz-1").get());
    await assertFails(userBDb.collection("savedBusinesses").doc("user-a_biz-1").delete());
    // Forged userId fails
    await assertFails(userBDb.collection("savedOffers").doc("forged").set({
      userId: "user-a",
      offerId: "off-1",
      title: "Fake",
      merchantName: "X",
      validUntil: "2026-12-31",
      savedAt: new Date(),
    }));

    await assertSucceeds(userADb.collection("searchHistory").doc("sh-1").set({
      userId: "user-a",
      queryText: "Banani dealer",
      moduleType: "BUSINESS",
      district: "Dhaka",
      category: "Dealer",
      createdAt: new Date(),
    }));
    await assertFails(userBDb.collection("searchHistory").doc("sh-1").get());
  });

  it("enforces notification readState updates and user report status locking", async () => {
    const userADb = testEnv.authenticatedContext("user-a").firestore(DATABASE_ID);
    const userBDb = testEnv.authenticatedContext("user-b").firestore(DATABASE_ID);
    const adminDb = testEnv.authenticatedContext("admin-1", {
      email: ADMIN_EMAIL,
      email_verified: true,
    }).firestore(DATABASE_ID);

    await assertSucceeds(userADb.collection("notifications").doc("n-1").set({
      userId: "user-a",
      title: "Expiring Offer",
      body: "Dining offer expires in 2 days.",
      notifType: "EXPIRING_SOON",
      targetId: "off-1",
      readState: "UNREAD",
      createdAt: new Date(),
    }));
    await assertSucceeds(userADb.collection("notifications").doc("n-1").update({ readState: "READ" }));
    await assertFails(userADb.collection("notifications").doc("n-1").update({ title: "Tampered" }));
    await assertFails(userBDb.collection("notifications").doc("n-1").get());

    // User report must start OPEN with blank adminNote
    await assertSucceeds(userADb.collection("userReports").doc("rep-1").set({
      userId: "user-a",
      userEmail: "usera@example.com",
      targetType: "OFFER",
      targetId: "off-1",
      targetTitle: "10% Cashback",
      reason: "EXPIRED",
      details: "Merchant confirmed it ended.",
      status: "OPEN",
      adminNote: "",
      createdAt: new Date(),
      updatedAt: new Date(),
    }));
    await assertFails(userADb.collection("userReports").doc("rep-2").set({
      userId: "user-a",
      userEmail: "usera@example.com",
      targetType: "OFFER",
      targetId: "off-1",
      targetTitle: "Fake Resolved",
      reason: "EXPIRED",
      details: "",
      status: "RESOLVED",
      adminNote: "",
      createdAt: new Date(),
      updatedAt: new Date(),
    }));
    // Regular user cannot update report status
    await assertFails(userADb.collection("userReports").doc("rep-1").update({ status: "RESOLVED" }));
    // Admin can review & resolve
    await assertSucceeds(adminDb.collection("userReports").doc("rep-1").update({
      status: "RESOLVED",
      adminNote: "Offer archived.",
      updatedAt: new Date(),
    }));
    // Owner can no longer delete once RESOLVED
    await assertFails(userADb.collection("userReports").doc("rep-1").delete());
  });

  it("rejects schema tampering, invalid coords, and forbidden id fields", async () => {
    const adminDb = testEnv.authenticatedContext("admin-1", {
      email: ADMIN_EMAIL,
      email_verified: true,
    }).firestore(DATABASE_ID);

    const badLat = validBusiness("admin-1");
    badLat.latitude = 999;
    await assertFails(adminDb.collection("businesses").doc("biz-bad-lat").set(badLat));

    const withId = validBusiness("admin-1");
    withId.id = "biz-with-id";
    await assertFails(adminDb.collection("businesses").doc("biz-with-id").set(withId));

    const badOffer = validOffer("admin-1");
    badOffer.cashbackPercent = 150;
    await assertFails(adminDb.collection("offers").doc("off-bad").set(badOffer));

    await assertFails(adminDb.collection("unknownCollection").doc("x").set({ hello: "world" }));
  });
});
