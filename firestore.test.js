import { createRequire } from "node:module";
import { test, before, after, beforeEach } from "node:test";
import fs from "node:fs";

const require = createRequire(import.meta.url);
const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ADMIN_UID = "admin_uid_001";
const ADMIN_EMAIL = "mda800039@gmail.com";
const ALICE_UID = "alice_uid_002";
const ALICE_EMAIL = "alice@gmail.com";
const BOB_UID = "bob_uid_003";
const BOB_EMAIL = "bob@gmail.com";

const DEVICE_ALICE = "a1b2c3d4e5f678901234567890abcdef";
const DEVICE_BOB = "f0e1d2c3b4a5968778695a4b3c2d1e0f";
const PRESET_1D_KEY = "MB1D-A7K2-9X4M";
const PRESET_7D_KEY = "MB7D-L4Q8-2M9C";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function adminDb() {
  return testEnv
    .authenticatedContext(ADMIN_UID, {
      email: ADMIN_EMAIL,
      email_verified: true,
    })
    .firestore();
}

function spoofedAdminDb() {
  return testEnv
    .authenticatedContext("spoof_uid", {
      email: ADMIN_EMAIL,
      email_verified: false,
    })
    .firestore();
}

function userDb(uid, email) {
  return testEnv
    .authenticatedContext(uid, {
      email,
      email_verified: true,
    })
    .firestore();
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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write users or license_keys", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(unauthDb.collection("license_keys").doc(PRESET_1D_KEY).get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      blocked: false,
      deviceId: DEVICE_ALICE,
      activeLicenseKey: "",
      licenseDurationDays: 0,
      lastSeenServerAt: new Date(Date.now() - 1000),
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Email spoofing test: unverified admin email cannot access admin privileges", async () => {
  const spoofDb = spoofedAdminDb();
  await assertFails(spoofDb.collection("users").get());
  await assertFails(spoofDb.collection("license_keys").get());
  await assertFails(
    spoofDb.collection("license_keys").doc("CUSTOM-KEY-1").set({
      durationDays: 30,
      used: false,
      createdAt: new Date(Date.now() - 1000),
    })
  );
});

test("User profile creation, heartbeat, and cross-user PII isolation", async () => {
  const aliceDb = userDb(ALICE_UID, ALICE_EMAIL);
  const bobDb = userDb(BOB_UID, BOB_EMAIL);
  const now = new Date(Date.now() - 1000);

  // Alice creates her own initial profile
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      blocked: false,
      deviceId: DEVICE_ALICE,
      activeLicenseKey: "",
      licenseDurationDays: 0,
      lastSeenServerAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Alice can heartbeat her own profile
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      lastSeenServerAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Bob cannot read Alice's profile or list users
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").get());
  await assertFails(aliceDb.collection("license_keys").get());

  // Alice cannot forge her own license without atomic key redemption or set blocked=true/false
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      licenseDurationDays: 30,
      activeLicenseKey: "FAKE-KEY-9999",
      licenseActivatedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Atomic single-use preset key redemption succeeds once and blocks reuse", async () => {
  const aliceDb = userDb(ALICE_UID, ALICE_EMAIL);
  const bobDb = userDb(BOB_UID, BOB_EMAIL);
  const t0 = new Date(Date.now() - 5000);

  // Create Alice & Bob profiles
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      blocked: false,
      deviceId: DEVICE_ALICE,
      activeLicenseKey: "",
      licenseDurationDays: 0,
      lastSeenServerAt: t0,
      createdAt: t0,
      updatedAt: t0,
    })
  );
  await assertSucceeds(
    bobDb.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      email: BOB_EMAIL,
      displayName: "Bob",
      blocked: false,
      deviceId: DEVICE_BOB,
      activeLicenseKey: "",
      licenseDurationDays: 0,
      lastSeenServerAt: t0,
      createdAt: t0,
      updatedAt: t0,
    })
  );

  // Alice atomically claims unseeded preset 1-day key in a batch
  const t1 = new Date(Date.now() - 1000);
  const batchAlice = aliceDb.batch();
  batchAlice.set(aliceDb.collection("license_keys").doc(PRESET_1D_KEY), {
    durationDays: 1,
    used: true,
    createdAt: t1,
    redeemedByUid: ALICE_UID,
    redeemedByEmail: ALICE_EMAIL,
    redeemedDeviceId: DEVICE_ALICE,
    redeemedAt: t1,
  });
  batchAlice.update(aliceDb.collection("users").doc(ALICE_UID), {
    activeLicenseKey: PRESET_1D_KEY,
    licenseDurationDays: 1,
    licenseActivatedAt: t1,
    deviceId: DEVICE_ALICE,
    lastSeenServerAt: t1,
    updatedAt: t1,
    email: ALICE_EMAIL,
    displayName: "Alice",
  });
  await assertSucceeds(batchAlice.commit());

  // Bob CANNOT reuse the same key!
  const t2 = new Date(Date.now() - 500);
  const batchBob = bobDb.batch();
  batchBob.update(bobDb.collection("license_keys").doc(PRESET_1D_KEY), {
    used: true,
    redeemedByUid: BOB_UID,
    redeemedByEmail: BOB_EMAIL,
    redeemedDeviceId: DEVICE_BOB,
    redeemedAt: t2,
  });
  batchBob.update(bobDb.collection("users").doc(BOB_UID), {
    activeLicenseKey: PRESET_1D_KEY,
    licenseDurationDays: 1,
    licenseActivatedAt: t2,
    deviceId: DEVICE_BOB,
    lastSeenServerAt: t2,
    updatedAt: t2,
    email: BOB_EMAIL,
    displayName: "Bob",
  });
  await assertFails(batchBob.commit());

  // Alice CANNOT overwrite her active unexpired license or swap deviceId before expiry
  const t3 = new Date(Date.now() - 300);
  const batchAliceSecondDevice = aliceDb.batch();
  batchAliceSecondDevice.set(aliceDb.collection("license_keys").doc(PRESET_7D_KEY), {
    durationDays: 7,
    used: true,
    createdAt: t3,
    redeemedByUid: ALICE_UID,
    redeemedByEmail: ALICE_EMAIL,
    redeemedDeviceId: DEVICE_BOB,
    redeemedAt: t3,
  });
  batchAliceSecondDevice.update(aliceDb.collection("users").doc(ALICE_UID), {
    activeLicenseKey: PRESET_7D_KEY,
    licenseDurationDays: 7,
    licenseActivatedAt: t3,
    deviceId: DEVICE_BOB,
    lastSeenServerAt: t3,
    updatedAt: t3,
    email: ALICE_EMAIL,
    displayName: "Alice",
  });
  await assertFails(batchAliceSecondDevice.commit());
});

test("Expired license allows activating a new unused key, and Admin can block/unblock users", async () => {
  const admDb = adminDb();
  const aliceDb = userDb(ALICE_UID, ALICE_EMAIL);
  const twoDaysAgo = new Date(Date.now() - 2 * 24 * 60 * 60 * 1000);

  // Seed Alice with an expired 1-day license and seed a 7-day unused key
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      email: ALICE_EMAIL,
      displayName: "Alice",
      blocked: false,
      deviceId: DEVICE_ALICE,
      activeLicenseKey: PRESET_1D_KEY,
      licenseDurationDays: 1,
      licenseActivatedAt: twoDaysAgo,
      lastSeenServerAt: twoDaysAgo,
      createdAt: twoDaysAgo,
      updatedAt: twoDaysAgo,
    });
  });

  await assertSucceeds(
    admDb.collection("license_keys").doc(PRESET_7D_KEY).set({
      durationDays: 7,
      used: false,
      createdAt: twoDaysAgo,
    })
  );

  // Admin blocks Alice
  await assertSucceeds(
    admDb.collection("users").doc(ALICE_UID).update({
      blocked: true,
      blockedReason: "Policy violation",
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Blocked Alice CANNOT unblock herself
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      blocked: false,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Blocked Alice CANNOT redeem the 7-day key even though her old key expired
  const tNow = new Date(Date.now() - 500);
  const blockedBatch = aliceDb.batch();
  blockedBatch.update(aliceDb.collection("license_keys").doc(PRESET_7D_KEY), {
    used: true,
    redeemedByUid: ALICE_UID,
    redeemedByEmail: ALICE_EMAIL,
    redeemedDeviceId: DEVICE_ALICE,
    redeemedAt: tNow,
  });
  blockedBatch.update(aliceDb.collection("users").doc(ALICE_UID), {
    activeLicenseKey: PRESET_7D_KEY,
    licenseDurationDays: 7,
    licenseActivatedAt: tNow,
    deviceId: DEVICE_ALICE,
    lastSeenServerAt: tNow,
    updatedAt: tNow,
    email: ALICE_EMAIL,
    displayName: "Alice",
  });
  await assertFails(blockedBatch.commit());

  // Admin unblocks Alice
  await assertSucceeds(
    admDb.collection("users").doc(ALICE_UID).update({
      blocked: false,
      updatedAt: new Date(Date.now() - 400),
    })
  );

  // Now unblocked Alice CAN redeem the 7-day key after 1-day expiry!
  const tUnblocked = new Date(Date.now() - 200);
  const okBatch = aliceDb.batch();
  okBatch.update(aliceDb.collection("license_keys").doc(PRESET_7D_KEY), {
    used: true,
    redeemedByUid: ALICE_UID,
    redeemedByEmail: ALICE_EMAIL,
    redeemedDeviceId: DEVICE_ALICE,
    redeemedAt: tUnblocked,
  });
  okBatch.update(aliceDb.collection("users").doc(ALICE_UID), {
    activeLicenseKey: PRESET_7D_KEY,
    licenseDurationDays: 7,
    licenseActivatedAt: tUnblocked,
    deviceId: DEVICE_ALICE,
    lastSeenServerAt: tUnblocked,
    updatedAt: tUnblocked,
    email: ALICE_EMAIL,
    displayName: "Alice",
  });
  await assertSucceeds(okBatch.commit());
});
