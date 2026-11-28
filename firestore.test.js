const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_storyteller_1";
const BOB_UID = "bob_storyteller_2";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validStoryPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    title: "The Golden Astrolabe",
    introduction: "Under a starlit sky, Aria held the brass instrument up to the horizon.",
    plotSummary: "Aria follows an ancient star map to uncover a hidden floating library.",
    scenes: [
      {
        sceneNumber: 1,
        title: "The Brass Compass",
        durationSeconds: 180,
        narrativeText: "The needle trembled toward the northern ridge as night settled over the bay.",
      },
      {
        sceneNumber: 2,
        title: "The Sky Archive",
        durationSeconds: 200,
        narrativeText: "Lanterns flickered across obsidian arches high above the silver mist.",
      },
    ],
    ending: "Aria opened the first ledger and found her own name written in gold ink.",
    category: "FANTASY_ADVENTURE",
    mood: "CINEMATIC",
    language: "ENGLISH",
    lengthLabel: "MEDIUM",
    mainCharacter: "Aria Vance",
    topic: "A star-mapped floating library",
    durationMinutes: 7,
    savedToLibrary: true,
    favorite: false,
    createdAt: now,
    updatedAt: now,
    ...overrides,
  };
}

function validPrefsPayload(uid, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    userId: uid,
    storytellerName: "Alice Vance",
    preferredLanguage: "ENGLISH",
    preferredVoiceId: "Sulafat",
    autoPlayNextScene: true,
    highQualityAudio: true,
    ambientSoundscape: true,
    cinemaLockMode: false,
    savedSampleIds: ["story_obsidian_citadel"],
    favoriteSampleIds: ["story_velvet_balcony"],
    recentStoryIds: ["story_obsidian_citadel"],
    listeningHistory: ["story_obsidian_citadel|1|45000|260000"],
    profileImageUrl: "https://firebasestorage.googleapis.com/v0/b/demo/o/avatar.jpg?alt=media",
    profileStoragePath: `users/${uid}/profile/avatar.jpg`,
    accountEmail: "alice@example.com",
    authProvider: "Google Sign-In",
    lastSyncedAtMillis: Date.now() - 2000,
    createdAt: now,
    updatedAt: now,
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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write stories or preferences", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).collection("stories").get());
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("stories").doc("story_1").set(validStoryPayload(ALICE_UID))
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("preferences").doc("profile").get()
  );
});

test("Owner can create, read, edit, sync audioRefs/mediaRefs, toggle flags, paginate, and delete own story", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const storiesCol = aliceDb.collection("users").doc(ALICE_UID).collection("stories");
  const storyRef = storiesCol.doc("story_1");

  await assertSucceeds(storyRef.set(validStoryPayload(ALICE_UID)));
  await assertSucceeds(storiesCol.orderBy("createdAt", "desc").limit(15).get());

  // Sync audioRefs and mediaRefs metadata
  await assertSucceeds(
    storyRef.update({
      audioRefs: {
        scene_0: {
          voiceId: "Sulafat",
          storagePath: `users/${ALICE_UID}/stories/story_1/audio/ch_1_Sulafat.wav`,
          downloadUrl: "https://firebasestorage.googleapis.com/v0/b/demo/o/ch1.wav?alt=media",
          durationMs: 14500,
        },
      },
      mediaRefs: {
        scene_0_img: {
          storagePath: `users/${ALICE_UID}/stories/story_1/images/scene_1.png`,
          downloadUrl: "https://firebasestorage.googleapis.com/v0/b/demo/o/scene1.png?alt=media",
        },
        scene_0_vid: {
          storagePath: `users/${ALICE_UID}/stories/story_1/videos/scene_1.mp4`,
          downloadUrl: "https://firebasestorage.googleapis.com/v0/b/demo/o/scene1.mp4?alt=media",
        },
      },
      updatedAt: new Date(Date.now() - 800),
    })
  );

  // Edit story content
  await assertSucceeds(
    storyRef.update({
      title: "The Golden Astrolabe (Edited)",
      ending: "She closed the ledger with a quiet smile as dawn broke.",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Toggle saved/favorite flags
  await assertSucceeds(
    storyRef.update({
      savedToLibrary: true,
      favorite: true,
      updatedAt: new Date(Date.now() - 200),
    })
  );

  await assertSucceeds(storyRef.delete());
});

test("Rejects ghost fields, @DocumentId id field, invalid audioRefs type, future timestamps, and immutable field tampering", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const storiesCol = aliceDb.collection("users").doc(ALICE_UID).collection("stories");

  // Extra id field rejected
  await assertFails(
    storiesCol.doc("story_bad_id").set(validStoryPayload(ALICE_UID, { id: "story_bad_id" }))
  );

  // Ghost field rejected
  await assertFails(
    storiesCol.doc("story_ghost").set(validStoryPayload(ALICE_UID, { isAdmin: true }))
  );

  // Invalid audioRefs type rejected
  await assertFails(
    storiesCol.doc("story_bad_audio").set(validStoryPayload(ALICE_UID, { audioRefs: "not_a_map" }))
  );

  // Future timestamp rejected
  await assertFails(
    storiesCol.doc("story_future").set(
      validStoryPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) })
    )
  );

  // Create valid story then try mutating createdAt or userId
  await assertSucceeds(storiesCol.doc("story_valid").set(validStoryPayload(ALICE_UID)));
  await assertFails(
    storiesCol.doc("story_valid").update({
      createdAt: new Date(Date.now() - 100),
      updatedAt: new Date(Date.now() - 100),
    })
  );
  await assertFails(
    storiesCol.doc("story_valid").update({
      userId: BOB_UID,
      updatedAt: new Date(Date.now() - 100),
    })
  );
});

test("Cross-user access to stories and preferences is denied", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).collection("stories").doc("bob_story").set(validStoryPayload(BOB_UID));
    await db.collection("users").doc(BOB_UID).collection("preferences").doc("profile").set(validPrefsPayload(BOB_UID));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("stories").get());
  await assertFails(aliceDb.collection("users").doc(BOB_UID).collection("stories").doc("bob_story").get());
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("stories").doc("bob_story").update({
      title: "Hijacked",
      updatedAt: new Date(Date.now() - 500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("stories").doc("bob_story").delete()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("preferences").doc("profile").get()
  );
});

test("Owner can create and update preferences profile doc with avatar & sync metadata", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const prefRef = aliceDb.collection("users").doc(ALICE_UID).collection("preferences").doc("profile");

  await assertSucceeds(prefRef.set(validPrefsPayload(ALICE_UID)));
  await assertSucceeds(
    prefRef.update({
      preferredLanguage: "HINDI",
      storytellerName: "Aarav",
      profileImageUrl: "https://firebasestorage.googleapis.com/v0/b/demo/o/new_avatar.jpg?alt=media",
      lastSyncedAtMillis: Date.now(),
      updatedAt: new Date(Date.now() - 300),
    })
  );

  // Oversized profileImageUrl rejected
  await assertFails(
    prefRef.update({
      profileImageUrl: "x".repeat(900),
      updatedAt: new Date(Date.now() - 200),
    })
  );
});
