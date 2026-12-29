const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_001";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validOfferPayload(uid, overrides = {}) {
  const past = new Date(Date.now() - 5000);
  return {
    titleEn: "Buy 1 Get 1 Artisan Pizza",
    titleBn: "বাই ১ গেট ১ আর্টিসান পিজ্জা",
    merchant: "Pizza Lab Dhaka",
    descriptionEn: "Order any large pizza and get a second classic pizza free.",
    descriptionBn: "যেকোনো লার্জ পিজ্জা অর্ডার করলে আরেকটি ফ্রি।",
    discountLabel: "B1G1 FREE",
    discountPercent: 50,
    category: "RESTAURANT",
    dealType: "B1G1",
    bankName: "",
    city: "Dhaka",
    area: "Banani",
    termsEn: "Valid dine-in only. Demo data for preview.",
    termsBn: "শুধুমাত্র ডাইন-ইন। ডেমো ডেটা।",
    promoCode: "DEMO-B1G1",
    sourceName: "Offer World Demo Catalog",
    sourceUrl: "https://example.com/offer",
    sourceStatus: "DEMO",
    bannerKey: "dining",
    imageUrl: "",
    expiresAtMillis: Date.now() + 7 * 86400000,
    featured: true,
    trending: true,
    active: true,
    createdBy: uid,
    createdAt: past,
    updatedAt: past,
    ...overrides,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("offers").get());
  await assertFails(unauth.collection("banners").get());
  await assertFails(unauth.collection("notifications").get());
  await assertFails(unauth.collection("users").doc(ALICE_UID).get());
  await assertFails(unauth.collection("offers").doc("offer_1").set(validOfferPayload(ALICE_UID)));
});

test("Regular signed-in user can read offers but cannot create/update/delete offers", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().collection("offers").doc("offer_1").set(validOfferPayload(ADMIN_UID));
  });
  const alice = testEnv.authenticatedContext(ALICE_UID, { email: "alice@example.com", email_verified: true }).firestore();
  await assertSucceeds(alice.collection("offers").get());
  await assertSucceeds(alice.collection("offers").doc("offer_1").get());
  await assertFails(alice.collection("offers").doc("offer_2").set(validOfferPayload(ALICE_UID)));
  await assertFails(alice.collection("offers").doc("offer_1").update({ titleEn: "Hacked", updatedAt: new Date(Date.now() - 1000) }));
  await assertFails(alice.collection("offers").doc("offer_1").delete());
});

test("Unverified spoofed admin email cannot write offers", async () => {
  const spoof = testEnv.authenticatedContext("spoof_uid", {
    email: "arshakil47@gmail.com",
    email_verified: false,
  }).firestore();
  await assertFails(spoof.collection("offers").doc("offer_spoof").set(validOfferPayload("spoof_uid")));
});

test("Verified admin can create, partial-update, and delete offers", async () => {
  const admin = testEnv.authenticatedContext(ADMIN_UID, {
    email: "arshakil47@gmail.com",
    email_verified: true,
  }).firestore();

  await assertSucceeds(admin.collection("offers").doc("offer_1").set(validOfferPayload(ADMIN_UID)));
  await assertSucceeds(
    admin.collection("offers").doc("offer_1").update({
      discountLabel: "40% OFF",
      discountPercent: 40,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  // Reject future timestamp
  await assertFails(
    admin.collection("offers").doc("offer_1").update({
      discountLabel: "45% OFF",
      updatedAt: new Date(Date.now() + 60000),
    })
  );
  // Reject ghost field
  await assertFails(
    admin.collection("offers").doc("offer_1").update({
      isVerifiedHack: true,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  // Reject immutable createdAt change
  await assertFails(
    admin.collection("offers").doc("offer_1").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  // Reject extra `id` field when @DocumentId is used
  await assertFails(
    admin.collection("offers").doc("offer_2").set({
      ...validOfferPayload(ADMIN_UID),
      id: "offer_2",
    })
  );
  await assertSucceeds(admin.collection("offers").doc("offer_1").delete());
});

test("User profile and saved_offers enforce strict owner isolation", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Alice",
      email: "alice@example.com",
      preferredCity: "Dhaka",
      preferredLanguage: "en",
      notificationsEnabled: true,
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(bob.collection("users").doc(ALICE_UID).get());
  await assertFails(
    alice.collection("users").doc(ALICE_UID).update({
      role: "admin",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(
    alice.collection("users").doc(ALICE_UID).collection("saved_offers").doc("offer_1").set({
      offerId: "offer_1",
      titleEn: "Test Offer",
      titleBn: "টেস্ট অফার",
      merchant: "Shop",
      discountLabel: "25% OFF",
      category: "SHOPPING",
      sourceStatus: "DEMO",
      savedAt: now,
    })
  );
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).collection("saved_offers").get());
  await assertFails(bob.collection("users").doc(ALICE_UID).collection("saved_offers").get());
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).collection("saved_offers").doc("offer_1").delete());
});

test("Feed sources are strictly admin-only and HTTPS-only", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const admin = testEnv.authenticatedContext(ADMIN_UID, {
    email: "arshakil47@gmail.com",
    email_verified: true,
  }).firestore();
  const now = new Date(Date.now() - 2000);
  const feedPayload = {
    name: "Official Deals Feed",
    url: "https://example.com/deals.json",
    format: "JSON",
    defaultCategory: "ONLINE",
    enabled: true,
    lastSyncedAtMillis: 0,
    lastCount: 0,
    createdBy: ADMIN_UID,
    createdAt: now,
    updatedAt: now,
  };

  await assertFails(alice.collection("feed_sources").get());
  await assertSucceeds(admin.collection("feed_sources").doc("src_1").set(feedPayload));
  await assertFails(
    admin.collection("feed_sources").doc("src_http").set({
      ...feedPayload,
      url: "http://insecure.example.com/deals.json",
    })
  );
});

test("Admins collection prevents client writes and cross-user reads", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bob = testEnv.authenticatedContext(BOB_UID).firestore();
  await assertFails(alice.collection("admins").doc(ALICE_UID).set({ grantedAt: new Date(Date.now() - 1000) }));
  await assertFails(bob.collection("admins").doc(ALICE_UID).get());
  await assertFails(alice.collection("admins").get());
});
