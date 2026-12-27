const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_owner_123";
const BOB_UID = "bob_owner_456";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validOrderPayload(uid, orderId, created) {
  return {
    userId: uid,
    orderId,
    shopId: "SP-SHOP-001",
    customerName: "Ravi Kumar",
    customerPhone: "+919876543210",
    documentName: "resume.pdf",
    mimeType: "application/pdf",
    fileSizeBytes: 124500,
    fileSha256: "abc123def456",
    totalDocumentPages: 3,
    copies: 2,
    quantity: 1,
    pageSelectionMode: "ALL",
    customPageRange: "",
    colorMode: "BW",
    paperSize: "A4",
    duplexMode: "SINGLE",
    orientation: "PORTRAIT",
    specialInstructions: "Staple top-left",
    estimatedAmount: 12.0,
    status: "PENDING_APPROVAL",
    rejectionReason: "",
    approvedBy: "",
    createdAt: created,
    updatedAt: created,
  };
}

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: { rules, host: emulatorHost, port: emulatorPort },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test("Unauthenticated users cannot read or write owner data", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("orders").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("orders").doc("SP-1").set(
      validOrderPayload(ALICE_UID, "SP-1", new Date(Date.now() - 1000))
    )
  );
});

test("Owner profile & shop CRUD isolated per owner", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = new Date(Date.now() - 2000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Shyam Owner",
      email: "owner@shyamprint.app",
      shopName: "ShyamPrint Main Studio",
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("shops").doc("SP-SHOP-001").set({
      userId: ALICE_UID,
      shopId: "SP-SHOP-001",
      name: "ShyamPrint Main Studio",
      address: "Main Road",
      phone: "9876543210",
      createdAt: now,
      updatedAt: now,
    })
  );

  // Cross-owner denial
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("shops").get());
});

test("Orders MUST start in PENDING_APPROVAL and cannot bypass approval", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 5000);
  const orderRef = aliceDb.collection("users").doc(ALICE_UID).collection("orders").doc("SP-261226-ABCDE");

  // Bypassing approval on creation must fail
  await assertFails(
    orderRef.set({
      ...validOrderPayload(ALICE_UID, "SP-261226-ABCDE", now),
      status: "APPROVED",
      approvedBy: "Hacker",
      approvedAt: now,
    })
  );

  // Valid PENDING_APPROVAL creation succeeds
  await assertSucceeds(orderRef.set(validOrderPayload(ALICE_UID, "SP-261226-ABCDE", now)));

  // Jumping straight to PRINTING or COMPLETED without approval must fail
  await assertFails(
    orderRef.update({
      status: "PRINTING",
      printedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );
  await assertFails(
    orderRef.update({
      status: "COMPLETED",
      completedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Extra ghost field rejected
  await assertFails(
    orderRef.update({
      status: "APPROVED",
      approvedBy: "Shyam Owner",
      approvedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
      isAdmin: true,
    })
  );

  // Tampered future timestamp rejected
  await assertFails(
    orderRef.update({
      status: "APPROVED",
      approvedBy: "Shyam Owner",
      approvedAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );
});

test("Valid workflow PENDING_APPROVAL -> APPROVED -> PRINTING -> COMPLETED & terminal lock", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = new Date(Date.now() - 10000);
  const orderRef = aliceDb.collection("users").doc(ALICE_UID).collection("orders").doc("SP-261226-FLOW1");

  await assertSucceeds(orderRef.set(validOrderPayload(ALICE_UID, "SP-261226-FLOW1", created)));
  await assertSucceeds(
    orderRef.update({
      status: "APPROVED",
      approvedBy: "Shyam Owner",
      approvedAt: new Date(Date.now() - 5000),
      updatedAt: new Date(Date.now() - 5000),
    })
  );
  await assertSucceeds(
    orderRef.update({
      status: "PRINTING",
      printedAt: new Date(Date.now() - 3000),
      updatedAt: new Date(Date.now() - 3000),
    })
  );
  await assertSucceeds(
    orderRef.update({
      status: "COMPLETED",
      completedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Terminal state lock: COMPLETED cannot revert to PENDING_APPROVAL
  await assertFails(
    orderRef.update({
      status: "PRINTING",
      printedAt: new Date(Date.now() - 500),
      updatedAt: new Date(Date.now() - 500),
    })
  );
});

test("Rejected orders are permanently locked and audit events are append-only", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = new Date(Date.now() - 8000);
  const orderRef = aliceDb.collection("users").doc(ALICE_UID).collection("orders").doc("SP-261226-REJ01");

  await assertSucceeds(orderRef.set(validOrderPayload(ALICE_UID, "SP-261226-REJ01", created)));
  await assertSucceeds(
    orderRef.update({
      status: "REJECTED",
      rejectionReason: "Blurry document",
      approvedBy: "",
      updatedAt: new Date(Date.now() - 2000),
    })
  );

  // Cannot approve a rejected order
  await assertFails(
    orderRef.update({
      status: "APPROVED",
      approvedBy: "Shyam Owner",
      approvedAt: new Date(Date.now() - 1000),
      updatedAt: new Date(Date.now() - 1000),
    })
  );

  // Cross-owner cannot list or read Alice's orders
  await assertFails(bobDb.collection("users").doc(ALICE_UID).collection("orders").get());

  // Append-only audit events
  const auditRef = aliceDb.collection("users").doc(ALICE_UID).collection("audit_events").doc("EVT-1");
  await assertSucceeds(
    auditRef.set({
      userId: ALICE_UID,
      orderId: "SP-261226-REJ01",
      action: "ORDER_REJECTED",
      actor: "Owner: Shyam",
      details: "Blurry document",
      createdAt: created,
    })
  );
  await assertFails(auditRef.update({ details: "Tampered" }));
  await assertFails(auditRef.delete());
});
