const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_wanderer";
const BOB_UID = "bob_rival";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validCreatePayload(uid, now = new Date(Date.now() - 1000)) {
  return {
    userId: uid,
    heroName: "Kaelen",
    currentZoneId: "TOWN_HAVEN",
    aetherShards: 0,
    vitalRank: 0,
    hasteRank: 0,
    powerRank: 0,
    unlockedSigils: [],
    defeatedBosses: [],
    discoveredZones: ["TOWN_HAVEN"],
    discoveredLore: [],
    campaignCompleted: false,
    defeatsCount: 0,
    createdAt: now,
    updatedAt: now,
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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user: cannot read, list, or write campaign saves", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("campaigns").get());
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("campaigns").doc("primary").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("campaigns").doc("primary").set(validCreatePayload(ALICE_UID))
  );
});

test("Authenticated owner: valid Kotlin campaign create, progress update, upgrade update, and list succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const campaignRef = aliceDb.collection("users").doc(ALICE_UID).collection("campaigns").doc("primary");

  await assertSucceeds(campaignRef.set(validCreatePayload(ALICE_UID, created)));
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).collection("campaigns").get());

  // Progress update action
  await assertSucceeds(
    campaignRef.update({
      currentZoneId: "NORTH_4",
      aetherShards: 45,
      unlockedSigils: ["AIR"],
      defeatedBosses: ["MINI_NORTH_AIR", "NORTH_GUARDIAN"],
      discoveredZones: ["TOWN_HAVEN", "NORTH_1", "NORTH_2", "NORTH_3", "NORTH_4"],
      discoveredLore: ["LORE_CASTLE_STILLNESS"],
      campaignCompleted: false,
      defeatsCount: 0,
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Shrine upgrade update action
  await assertSucceeds(
    campaignRef.update({
      aetherShards: 20,
      vitalRank: 1,
      hasteRank: 1,
      powerRank: 0,
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Authenticated owner: rejects shadow fields, @DocumentId id key, future timestamps, and immutable createdAt tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const campaignsCol = aliceDb.collection("users").doc(ALICE_UID).collection("campaigns");

  // Reject extra `id` field
  await assertFails(
    campaignsCol.doc("extra_id").set({
      id: "extra_id",
      ...validCreatePayload(ALICE_UID, created),
    })
  );

  // Reject future timestamp
  await assertFails(
    campaignsCol.doc("future_ts").set(validCreatePayload(ALICE_UID, new Date(Date.now() + 60000)))
  );

  // Reject rank > 10
  await assertFails(
    campaignsCol.doc("invalid_rank").set({
      ...validCreatePayload(ALICE_UID, created),
      powerRank: 99,
    })
  );

  await assertSucceeds(campaignsCol.doc("primary").set(validCreatePayload(ALICE_UID, created)));

  // Reject createdAt mutation
  await assertFails(
    campaignsCol.doc("primary").update({
      createdAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});

test("Cross-user isolation: user cannot read, list, or write another user's campaign", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .collection("campaigns")
      .doc("primary")
      .set(validCreatePayload(BOB_UID, new Date(Date.now() - 10000)));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("campaigns").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("campaigns").doc("primary").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("campaigns").doc("primary").update({
      aetherShards: 999,
      updatedAt: new Date(Date.now() - 1000),
    })
  );
});
